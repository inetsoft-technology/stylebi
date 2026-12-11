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

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A {@link CalcCellContext} is allocated per expanded row/column of a calc table
 * (RuntimeCalcTableLens.IndexMap), and each one owns two of these maps via
 * valueidx, so an oversized default backing table here multiplies directly into
 * heap usage on wide row expansions.
 */
@Tag("core")
class DelayedMergeIntMapTest {
   @Test
   void internalMapsStartSmall() throws Exception {
      DelayedMergeIntMap<String> map = new DelayedMergeIntMap<>();

      assertTrue(tableSize(map.getMap1()) <= 4,
                 "map1 should start sized for a couple of entries, not fastutil's default of 16");
      assertTrue(tableSize(map.getMap2()) <= 4,
                 "map2 should start sized for a couple of entries, not fastutil's default of 16");
   }

   /**
    * Merging happens when a row and column context combine (a cell expanded in
    * both directions), RuntimeCalcTableLens.getCellContext(row, col).
    */
   @Test
   void mergedMapSizedToActualEntryCount() throws Exception {
      DelayedMergeIntMap<String> map1 = new DelayedMergeIntMap<>();
      map1.put("a", 1);
      DelayedMergeIntMap<String> map2 = new DelayedMergeIntMap<>();
      map2.put("b", 2);

      DelayedMergeIntMap<String> merged = new DelayedMergeIntMap<>(map1, map2);
      merged.size(); // forces createMergedMap()

      assertTrue(tableSize(mergedMapOf(merged)) <= 4,
                 "merged map should be sized for its actual entry count, not fastutil's default of 16");
   }

   /**
    * Bug #82417: one runtime calc table lens is read by several threads, and the first read of a
    * merged cell context builds the merged map of its value indexes while the others read it. A
    * reader must never see the merged map before it holds every entry.
    */
   @Test
   void readersNeverSeeAPartlyFilledMergedMap() throws Exception {
      int entries = 2000;
      Object2IntOpenHashMap<String> source1 = new Object2IntOpenHashMap<>();
      Object2IntOpenHashMap<String> source2 = new Object2IntOpenHashMap<>();

      for(int i = 0; i < entries; i++) {
         source1.put("a" + i, i + 1);
         source2.put("b" + i, -(i + 1));
      }

      AtomicReference<String> wrong = new AtomicReference<>();

      for(int round = 0; round < 300 && wrong.get() == null; round++) {
         DelayedMergeIntMap<String> merged = new DelayedMergeIntMap<>(source1, source2);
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
                     int a = merged.getInt("a" + k);
                     int b = merged.getInt("b" + k);

                     if(a != k + 1 || b != -(k + 1)) {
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

      assertNull(wrong.get(), "a value index read while the merged map was built");
   }

   /**
    * Reads fastutil's private backing-table size field, since there is no public
    * accessor for a map's capacity.
    */
   private static int tableSize(Object2IntOpenHashMap<?> map) throws Exception {
      Field n = Object2IntOpenHashMap.class.getDeclaredField("n");
      n.setAccessible(true);
      return n.getInt(map);
   }

   private static Object2IntOpenHashMap<?> mergedMapOf(DelayedMergeIntMap<?> map) throws Exception {
      Field mergedMapField = DelayedMergeIntMap.class.getDeclaredField("mergedMap");
      mergedMapField.setAccessible(true);
      return (Object2IntOpenHashMap<?>) mergedMapField.get(map);
   }
}
