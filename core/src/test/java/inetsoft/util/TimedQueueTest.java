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
package inetsoft.util;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("core")
class TimedQueueTest {
   /**
    * An entry added right after a far-future entry, while the worker is deciding how long
    * to sleep for that first entry, must still run on time.
    */
   @Test
   void earlierEntryAddedRightAfterLaterEntryRunsOnTime() throws Exception {
      int lost = 0;

      for(int i = 0; i < 2000; i++) {
         CountDownLatch fired = new CountDownLatch(1);
         TimedQueue.TimedRunnable later = new TimedQueue.TimedRunnable(600_000L) {
            @Override
            public void run() {
            }
         };
         TimedQueue.TimedRunnable sooner = new TimedQueue.TimedRunnable(5L) {
            @Override
            public void run() {
               fired.countDown();
            }
         };

         try {
            TimedQueue.add(later);
            TimedQueue.add(sooner);

            if(!fired.await(1, TimeUnit.SECONDS)) {
               lost++;
            }
         }
         finally {
            TimedQueue.remove(later);
            TimedQueue.remove(sooner);
         }
      }

      assertTrue(lost == 0, lost + " of 2000 entries were not run within 1 s of their due time");
   }
}
