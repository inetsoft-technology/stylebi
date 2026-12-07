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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
@Timeout(30)
class ExportAdmissionTest {
   static class Probe implements ExportAdmission.HeapProbe {
      final AtomicLong used = new AtomicLong();

      public long usedBytes() { return used.get(); }
      public long maxBytes() { return 1000; }
   }

   private final ExecutorService pool = Executors.newCachedThreadPool();

   /** Holder that acquires on its own thread and releases on request. */
   private class Holder {
      Holder(ExportAdmission a) {
         f = pool.submit(() -> {
            try(ExportAdmission.Permit p = a.acquire()) {
               acquired.countDown();
               release.await();
            }
            return null;
         });
      }
      final CountDownLatch acquired = new CountDownLatch(1);
      final CountDownLatch release = new CountDownLatch(1);
      final Future<Object> f;
   }

   @Test
   void floorAlwaysAdmittedEvenUnderPressure() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(2, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      Holder h2 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      h1.release.countDown();
      h2.release.countDown();
   }

   @Test
   void blockedAboveFloorUnderPressureAndReleasedWhenHolderExits() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(1, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      Holder h2 = new Holder(a);
      assertFalse(h2.acquired.await(300, TimeUnit.MILLISECONDS));
      h1.release.countDown();
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      h2.release.countDown();
   }

   @Test
   void releasedWhenPressureDrops() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(1, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      Holder h2 = new Holder(a);
      assertFalse(h2.acquired.await(200, TimeUnit.MILLISECONDS));
      probe.used.set(100);
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      h1.release.countDown();
      h2.release.countDown();
   }

   @Test
   void admittedAboveFloorWhenHeapIsFine() throws Exception {
      Probe probe = new Probe();
      probe.used.set(100);
      ExportAdmission a = new ExportAdmission(1, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      Holder h2 = new Holder(a);
      Holder h3 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      assertTrue(h3.acquired.await(2, TimeUnit.SECONDS));
      h1.release.countDown();
      h2.release.countDown();
      h3.release.countDown();
   }

   @Test
   void hardCapBoundsConcurrencyEvenWithFreeHeap() throws Exception {
      Probe probe = new Probe();
      ExportAdmission a = new ExportAdmission(1, 2, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      Holder h2 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      Holder h3 = new Holder(a);
      assertFalse(h3.acquired.await(300, TimeUnit.MILLISECONDS));
      h1.release.countDown();
      assertTrue(h3.acquired.await(2, TimeUnit.SECONDS));
      h2.release.countDown();
      h3.release.countDown();
   }

   @Test
   void reentrantOnSameThread() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(1, 1, 0.7, 0, probe, 20);
      Future<Integer> f = pool.submit(() -> {
         try(ExportAdmission.Permit p1 = a.acquire(); ExportAdmission.Permit p2 = a.acquire()) {
            return a.getActiveCount();
         }
      });
      assertEquals(1, f.get(2, TimeUnit.SECONDS));
      assertEquals(0, a.getActiveCount());
   }

   @Test
   void interruptionWhileWaitingLeavesQueueUsable() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(1, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      CountDownLatch started = new CountDownLatch(1);
      Future<Boolean> f = pool.submit(() -> {
         started.countDown();
         try {
            a.acquire();
            return false;
         }
         catch(InterruptedException e) {
            return true;
         }
      });
      started.await();
      Thread.sleep(100);
      f.cancel(true);
      Thread.sleep(100);
      h1.release.countDown();
      Holder h3 = new Holder(a);
      assertTrue(h3.acquired.await(2, TimeUnit.SECONDS));
      h3.release.countDown();
   }

   @Test
   void waitersAreAdmittedInArrivalOrder() throws Exception {
      Probe probe = new Probe();
      probe.used.set(990);
      ExportAdmission a = new ExportAdmission(1, 0, 0.7, 0, probe, 20);
      Holder h1 = new Holder(a);
      assertTrue(h1.acquired.await(2, TimeUnit.SECONDS));
      Holder h2 = new Holder(a);
      Thread.sleep(100);
      Holder h3 = new Holder(a);
      Thread.sleep(100);
      h1.release.countDown();
      assertTrue(h2.acquired.await(2, TimeUnit.SECONDS));
      assertFalse(h3.acquired.await(200, TimeUnit.MILLISECONDS));
      h2.release.countDown();
      assertTrue(h3.acquired.await(2, TimeUnit.SECONDS));
      h3.release.countDown();
   }

   @Test
   void burstAtLowHeapIsBoundedByReserve() throws Exception {
      Probe probe = new Probe();
      probe.used.set(0);
      // max 1000, threshold 0.9, reserve 10% per export: admitted while active * 100 <= 900,
      // so 10 exports in total
      ExportAdmission a = new ExportAdmission(2, 0, 0.9, 0.1, probe, 20);
      Holder[] hs = new Holder[25];

      for(int i = 0; i < hs.length; i++) {
         hs[i] = new Holder(a);
      }

      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);

      while(a.getActiveCount() < 10 && System.nanoTime() < deadline) {
         Thread.onSpinWait();
      }

      assertEquals(10, a.getActiveCount());
      // the heap reading never changes, so nothing beyond the limit may get in
      assertFalse(awaitActiveAbove(a, 10, 300));
      assertEquals(10, a.getActiveCount());
      Holder first = null;

      for(Holder h : hs) {
         if(h.acquired.getCount() == 0) {
            first = h;
            break;
         }
      }

      first.release.countDown();
      assertNull(first.f.get(2, TimeUnit.SECONDS));
      // one slot freed, so exactly one waiter is admitted and the count is back at 10
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      int admitted = 0;

      while(admitted < 11 && System.nanoTime() < end) {
         admitted = 0;

         for(Holder h : hs) {
            if(h.acquired.getCount() == 0) {
               admitted++;
            }
         }

         Thread.onSpinWait();
      }

      assertEquals(11, admitted);
      assertEquals(10, a.getActiveCount());
      assertFalse(awaitActiveAbove(a, 10, 300));

      for(Holder h : hs) {
         h.release.countDown();
      }
   }

   @Test
   void largeSteadyStateHeapIsNotThrottledBelowReserveLimit() throws Exception {
      Probe probe = new Probe();
      probe.used.set(500); // 50% of max held by unrelated data
      ExportAdmission a = new ExportAdmission(2, 0, 0.9, 0.05, probe, 20);
      Holder[] hs = new Holder[8];

      for(int i = 0; i < hs.length; i++) {
         hs[i] = new Holder(a);
      }

      for(Holder h : hs) {
         assertTrue(h.acquired.await(2, TimeUnit.SECONDS));
      }

      for(Holder h : hs) {
         h.release.countDown();
      }
   }

   @Test
   void reserveCapLetsLargeHeapAdmitManyExports() throws Exception {
      Probe probe = new Probe() {
         public long maxBytes() { return 32L * 1024 * 1024 * 1024; }
      };
      probe.used.set(2L * 1024 * 1024 * 1024);
      // fraction 0.05 alone would charge 1.6 GB per export and admit at most 17; the 256 MB
      // cap allows (0.9 * 32 GB - 2 GB) / 256 MB = 107 exports
      ExportAdmission a = new ExportAdmission(2, 0, 0.9, 0.05, 256L * 1024 * 1024, probe, 20);
      Holder[] hs = new Holder[40];

      for(int i = 0; i < hs.length; i++) {
         hs[i] = new Holder(a);
      }

      for(Holder h : hs) {
         assertTrue(h.acquired.await(5, TimeUnit.SECONDS));
      }

      assertEquals(40, a.getActiveCount());

      for(Holder h : hs) {
         h.release.countDown();
      }
   }

   @Test
   void nonPositiveReserveCapFallsBackToDefault() {
      assertEquals(256L, ExportAdmission.positiveOrDefault(0, 256L));
      assertEquals(256L, ExportAdmission.positiveOrDefault(-5, 256L));
      assertEquals(10L, ExportAdmission.positiveOrDefault(10, 256L));
   }

   private static boolean awaitActiveAbove(ExportAdmission a, int n, long millis) {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);

      while(System.nanoTime() < deadline) {
         if(a.getActiveCount() > n) {
            return true;
         }

         Thread.onSpinWait();
      }

      return false;
   }
}
