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
package inetsoft.report.internal.table;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DelayedMergeMap backs CalcCellContext.groups whenever two contexts merge (a cell
 * expanded in both directions, RuntimeCalcTableLens.getCellContext(row, col)), so an
 * oversized merged-table allocation here multiplies directly into heap usage across
 * a crosstab's cells.
 */
@Tag("core")
class DelayedMergeMapTest {
   @Test
   void mergedMapSizedToActualEntryCount() throws Exception {
      Map<String, String> map1 = new Object2ObjectOpenHashMap<>();
      map1.put("a", "1");
      Map<String, String> map2 = new Object2ObjectOpenHashMap<>();
      map2.put("b", "2");

      DelayedMergeMap<String, String> merged = new DelayedMergeMap<>(map1, map2);
      merged.values(); // forces createMergedMap()

      assertTrue(tableSize(merged) <= 4,
                 "merged map should be sized for its actual entry count, not fastutil's default of 16");
   }

   /**
    * Bug #82417: the groups of a merged calc cell context are a DelayedMergeMap, and one runtime
    * calc table lens is read by several threads. The first read that builds the merged map must
    * not let the other readers see it before it holds every entry.
    */
   @Test
   void readersNeverSeeAPartlyFilledMergedMap() throws Exception {
      int entries = 2000;
      Map<String, String> source1 = new Object2ObjectOpenHashMap<>();
      Map<String, String> source2 = new Object2ObjectOpenHashMap<>();

      for(int i = 0; i < entries; i++) {
         source1.put("a" + i, "a" + i);
         source2.put("b" + i, "b" + i);
      }

      AtomicReference<String> wrong = new AtomicReference<>();

      for(int round = 0; round < 300 && wrong.get() == null; round++) {
         DelayedMergeMap<String, String> merged = new DelayedMergeMap<>(source1, source2);
         CyclicBarrier start = new CyclicBarrier(4);
         AtomicBoolean built = new AtomicBoolean();
         Thread[] readers = new Thread[3];
         int r0 = round;

         for(int t = 0; t < readers.length; t++) {
            int id = t;
            readers[t] = new Thread(() -> {
               try {
                  start.await();

                  for(int i = id; !built.get() && wrong.get() == null; i += 7) {
                     int k = i % entries;
                     String a = merged.get("a" + k);
                     String b = merged.get("b" + k);

                     if(!("a" + k).equals(a) || !("b" + k).equals(b)) {
                        wrong.compareAndSet(null, "round " + r0 + " key " + k + " read " + a +
                           " and " + b + " while the merged map was built");
                     }
                  }
               }
               catch(Throwable e) {
                  wrong.compareAndSet(null, "round " + r0 + " reader failed: " + e);
               }
            });
            readers[t].setDaemon(true);
            readers[t].start();
         }

         try {
            start.await();
            merged.size(); // builds the merged map
         }
         finally {
            // the readers stop even if the build throws
            built.set(true);
         }

         for(Thread reader : readers) {
            reader.join(30_000);
            assertFalse(reader.isAlive(), "a reader did not stop");
         }
      }

      assertNull(wrong.get(), "a group read while the merged map was built");
   }

   /**
    * Reflects into DelayedMergeMap's private mergedMap field, then into fastutil's
    * private backing-table size field, since there is no public capacity accessor.
    */
   private static int tableSize(DelayedMergeMap<?, ?> merged) throws Exception {
      Field mergedMapField = DelayedMergeMap.class.getDeclaredField("mergedMap");
      mergedMapField.setAccessible(true);
      Object mergedMap = mergedMapField.get(merged);

      Field n = mergedMap.getClass().getDeclaredField("n");
      n.setAccessible(true);
      return n.getInt(mergedMap);
   }
}
