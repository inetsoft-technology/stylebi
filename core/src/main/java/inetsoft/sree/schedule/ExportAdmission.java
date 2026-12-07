/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.sree.schedule;

import inetsoft.sree.SreeEnv;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A JVM-wide admission gate for scheduled viewsheet exports (Bug #83251). A task runs all
 * of its actions at once on a pool sized by the CPU count, and each viewsheet export holds
 * a runtime viewsheet, its sandboxes and an in-memory workbook until it finishes, so many
 * actions can exhaust the heap of a small container. The gate lets a new export start only
 * when heap use allows it. The pool itself is not shrunk because other actions, such as a
 * batch action that runs child tasks, share it.
 * <p>
 * Fewer than {@code floor} exports are always admitted, so progress is guaranteed. Above
 * the floor an export waits, in arrival order, until the used heap is at or below
 * {@code threshold} of the maximum heap or a running export finishes. An optional hard cap
 * bounds the number of concurrent exports. A thread that already holds a permit is not made
 * to wait again, so nested use cannot deadlock on itself.
 * <p>
 * Properties: {@code schedule.export.min.concurrent} (default 2),
 * {@code schedule.export.heap.threshold} (default 0.7) and
 * {@code schedule.export.max.concurrent} (default 0, unlimited).
 */
public final class ExportAdmission {
   /**
    * Source of the heap figures.
    */
   public interface HeapProbe {
      long usedBytes();

      long maxBytes();

      /**
       * Ask for a collection so that garbage is not mistaken for live data.
       */
      default void requestGc() {
      }
   }

   ExportAdmission(int floor, int hardCap, double threshold, HeapProbe probe, long recheckMillis) {
      this.floor = Math.max(1, floor);
      this.hardCap = hardCap > 0 ? Math.max(hardCap, this.floor) : 0;
      this.threshold = threshold;
      this.probe = probe;
      this.recheckNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1, recheckMillis));
   }

   public static ExportAdmission getInstance() {
      return Holder.INSTANCE;
   }

   /**
    * Wait until an export may start.
    *
    * @return the permit to close when the export, including its runtime viewsheet, is done.
    * @throws InterruptedException if the thread is interrupted while it waits.
    */
   public Permit acquire() throws InterruptedException {
      if(held.get() != null) {
         return new Permit(false);
      }

      Object ticket = new Object();
      lock.lockInterruptibly();

      try {
         queue.addLast(ticket);
         boolean waited = false;

         try {
            while(queue.peekFirst() != ticket || !canAdmit()) {
               if(!waited) {
                  waited = true;
                  LOG.debug("Viewsheet export waits for heap, active: {}", active);

                  if(throttled.compareAndSet(false, true)) {
                     LOG.info("Throttling concurrent viewsheet exports to protect the heap");
                  }
               }

               condition.awaitNanos(recheckNanos);
            }
         }
         catch(InterruptedException | RuntimeException e) {
            queue.remove(ticket);
            condition.signalAll();
            throw e;
         }

         queue.removeFirst();
         active++;
         condition.signalAll();
      }
      finally {
         lock.unlock();
      }

      Permit permit = new Permit(true);
      held.set(permit);
      return permit;
   }

   int getActiveCount() {
      lock.lock();

      try {
         return active;
      }
      finally {
         lock.unlock();
      }
   }

   private boolean canAdmit() {
      if(hardCap > 0 && active >= hardCap) {
         return false;
      }

      if(active < floor) {
         return true;
      }

      if(overThreshold()) {
         long now = System.nanoTime();

         if(now - lastGc >= GC_INTERVAL_NANOS || lastGc == 0) {
            lastGc = now;
            probe.requestGc();
            return !overThreshold();
         }

         return false;
      }

      return true;
   }

   private boolean overThreshold() {
      long max = probe.maxBytes();
      return max > 0 && probe.usedBytes() > threshold * max;
   }

   private void release() {
      lock.lock();

      try {
         active--;
         condition.signalAll();
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * An admitted export, released when closed.
    */
   public final class Permit implements AutoCloseable {
      private Permit(boolean owner) {
         this.owner = owner;
      }

      @Override
      public void close() {
         if(owner && !closed) {
            closed = true;
            held.remove();
            release();
         }
      }

      private final boolean owner;
      private boolean closed;
   }

   private static final class RuntimeProbe implements HeapProbe {
      @Override
      public long usedBytes() {
         Runtime rt = Runtime.getRuntime();
         return rt.totalMemory() - rt.freeMemory();
      }

      @Override
      public long maxBytes() {
         long max = Runtime.getRuntime().maxMemory();
         return max == Long.MAX_VALUE ? 0 : max;
      }

      @Override
      public void requestGc() {
         System.gc();
      }
   }

   private static ExportAdmission create() {
      int floor = intProperty("schedule.export.min.concurrent", 2);
      int cap = intProperty("schedule.export.max.concurrent", 0);
      double threshold = 0.7;

      try {
         threshold = Double.parseDouble(property("schedule.export.heap.threshold", "0.7").trim());
      }
      catch(NumberFormatException ignore) {
      }

      if(threshold <= 0 || threshold > 1) {
         threshold = 0.7;
      }

      return new ExportAdmission(floor, cap, threshold, new RuntimeProbe(), 1000);
   }

   private static String property(String name, String def) {
      try {
         String value = SreeEnv.getProperty(name, def);
         return value == null ? def : value;
      }
      catch(RuntimeException e) {
         // the environment is not available, e.g. before the server is up
         return def;
      }
   }

   private static int intProperty(String name, int def) {
      try {
         return Integer.parseInt(property(name, String.valueOf(def)).trim());
      }
      catch(NumberFormatException e) {
         return def;
      }
   }

   private static final long GC_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(5);
   private static final Logger LOG = LoggerFactory.getLogger(ExportAdmission.class);

   private static final class Holder {
      private static final ExportAdmission INSTANCE = create();
   }

   private final int floor;
   private final int hardCap;
   private final double threshold;
   private final HeapProbe probe;
   private final long recheckNanos;
   private final ReentrantLock lock = new ReentrantLock(true);
   private final Condition condition = lock.newCondition();
   private final Deque<Object> queue = new ArrayDeque<>();
   private final ThreadLocal<Permit> held = new ThreadLocal<>();
   private final AtomicBoolean throttled = new AtomicBoolean();
   private int active;
   private long lastGc;
}
