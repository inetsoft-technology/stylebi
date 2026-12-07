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

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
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
 * the floor an export waits, in arrival order, until
 * {@code live + active * reserve <= threshold * max}, or a running export finishes. {@code live}
 * is the heap in use after the last collection, {@code reserve} is the heap an export is
 * assumed to grow to (a fraction of the maximum heap) and {@code active} is the number of
 * exports already admitted. Charging the reserve for exports that were admitted but have not
 * allocated yet is what bounds a burst of actions that all arrive at once while the heap is
 * still low: with the defaults a JVM admits at most about (threshold - baseline) / reserve
 * exports at a time on heaps up to about 5 GB. The reserve per export is
 * {@code min(reserve * max, reserveCap)}: the cap keeps a large heap from charging a
 * disproportionate amount per export (32 GB * 0.05 would be 1.6 GB), so on larger heaps the
 * bound grows with the heap (about 107 exports on 32 GB with a 2 GB baseline) instead of
 * staying near 18. {@code live} already contains what admitted exports have allocated and
 * the reserve is charged for them as well, so the gate is deliberately conservative once
 * exports are running; it only errs towards fewer concurrent exports. An optional hard cap
 * bounds the number of
 * concurrent exports. A thread that already holds a permit is not made to wait again, so
 * nested use cannot deadlock on itself.
 * <p>
 * Properties: {@code schedule.export.min.concurrent} (default 2),
 * {@code schedule.export.heap.threshold} (default 0.9),
 * {@code schedule.export.heap.reserve} (default 0.05, fraction of the maximum heap),
 * {@code schedule.export.heap.reserve.max} (default 268435456, bytes, upper bound of the
 * reserve per export) and
 * {@code schedule.export.max.concurrent} (default 0, unlimited).
 */
public final class ExportAdmission {
   /**
    * Source of the heap figures.
    */
   public interface HeapProbe {
      long usedBytes();

      long maxBytes();
   }

   ExportAdmission(int floor, int hardCap, double threshold, double reserve, HeapProbe probe,
                   long recheckMillis)
   {
      this(floor, hardCap, threshold, reserve, Long.MAX_VALUE, probe, recheckMillis);
   }

   ExportAdmission(int floor, int hardCap, double threshold, double reserve, long reserveCap,
                   HeapProbe probe, long recheckMillis)
   {
      this.reserveCap = Math.max(0, reserveCap);
      this.floor = Math.max(1, floor);
      this.hardCap = hardCap > 0 ? Math.max(hardCap, this.floor) : 0;
      this.threshold = threshold;
      this.reserve = Math.max(0, reserve);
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

      long max = probe.maxBytes();

      if(max <= 0) {
         return true;
      }

      double perExport = Math.min(reserve * max, reserveCap);
      return probe.usedBytes() + active * perExport <= threshold * max;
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
      /**
       * The heap in use after the last collection of each heap pool where the JVM reports
       * it, which is close to live data. Falls back to the current use.
       */
      @Override
      public long usedBytes() {
         long total = 0;
         boolean found = false;

         try {
            for(MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
               if(pool.getType() == MemoryType.HEAP && pool.isCollectionUsageThresholdSupported()) {
                  MemoryUsage usage = pool.getCollectionUsage();

                  if(usage != null) {
                     total += usage.getUsed();
                     found = true;
                  }
               }
            }
         }
         catch(RuntimeException ignore) {
            found = false;
         }

         if(found && total > 0) {
            return total;
         }

         Runtime rt = Runtime.getRuntime();
         return rt.totalMemory() - rt.freeMemory();
      }

      @Override
      public long maxBytes() {
         long max = Runtime.getRuntime().maxMemory();
         return max == Long.MAX_VALUE ? 0 : max;
      }
   }

   private static ExportAdmission create() {
      int floor = intProperty("schedule.export.min.concurrent", 2);
      int cap = intProperty("schedule.export.max.concurrent", 0);
      double threshold = doubleProperty("schedule.export.heap.threshold", 0.9);

      if(threshold <= 0 || threshold > 1) {
         threshold = 0.9;
      }

      double reserve = doubleProperty("schedule.export.heap.reserve", 0.05);

      if(reserve < 0 || reserve > 1) {
         reserve = 0.05;
      }

      long reserveCap = positiveOrDefault(
         longProperty("schedule.export.heap.reserve.max", DEFAULT_RESERVE_CAP), DEFAULT_RESERVE_CAP);
      return new ExportAdmission(floor, cap, threshold, reserve, reserveCap, new RuntimeProbe(),
                                 1000);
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

   /**
    * Returns the value if it is positive, otherwise the default, so that a zero or negative
    * setting cannot silently disable the reserve.
    */
   static long positiveOrDefault(long value, long def) {
      return value > 0 ? value : def;
   }

   private static final long DEFAULT_RESERVE_CAP = 256L * 1024 * 1024;

   private static long longProperty(String name, long def) {
      try {
         return Long.parseLong(property(name, String.valueOf(def)).trim());
      }
      catch(NumberFormatException e) {
         return def;
      }
   }

   private static double doubleProperty(String name, double def) {
      try {
         return Double.parseDouble(property(name, String.valueOf(def)).trim());
      }
      catch(NumberFormatException e) {
         return def;
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ExportAdmission.class);

   private static final class Holder {
      private static final ExportAdmission INSTANCE = create();
   }

   private final int floor;
   private final int hardCap;
   private final double threshold;
   private final double reserve;
   private final long reserveCap;
   private final HeapProbe probe;
   private final long recheckNanos;
   private final ReentrantLock lock = new ReentrantLock(true);
   private final Condition condition = lock.newCondition();
   private final Deque<Object> queue = new ArrayDeque<>();
   private final ThreadLocal<Permit> held = new ThreadLocal<>();
   private final AtomicBoolean throttled = new AtomicBoolean();
   private int active;
}
