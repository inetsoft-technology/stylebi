/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.report.lens;

import inetsoft.report.TableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.util.swap.XSwapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * An equal join done in memory over key columns whose values have different Java types, as
 * they do when the two tables come from different data sources (Integer, Long, Double,
 * BigDecimal; java.sql.Date, Timestamp, java.util.Date). Both engines of
 * {@link JoinTableLens} (hash, and merge when memory is low) must join the values SQL calls
 * equal and nothing else. The expected pairs follow SQL equality, not the product output.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class JoinTableMixedKeyTypesTest {
   @BeforeEach
   void saveState() {
      oldForceHash = SreeEnv.getProperty("join.table.forceHash");
   }

   @AfterEach
   void restoreState() {
      SreeEnv.setProperty("join.table.forceHash", oldForceHash);
   }

   @Test
   void numbersOfDifferentTypesJoinWhenEqual() {
      Object[][] left = {
         { 1, "i1" }, { 2L, "l2" }, { 3.0d, "d3" }, { new BigDecimal("4.00"), "b4" },
         { new BigDecimal("2.5"), "b2.5" }
      };
      Object[][] right = {
         { 1L, "L1" }, { new BigDecimal("2"), "B2" }, { 3, "I3" }, { 4.0d, "D4" },
         { 2.5d, "D2.5" }, { new BigDecimal("2.50"), "B2.50" }
      };

      for(boolean hash : HASH_AND_MERGE) {
         // 2 (Long) does not join 2.5 or 2.50; 2.5 joins both 2.5 (Double) and 2.50 (scale 2)
         assertEquals(Arrays.asList("b2.5|B2.50", "b2.5|D2.5", "b4|D4", "d3|I3", "i1|L1",
                                    "l2|B2"),
                      pairs(join(left, right, hash)), engine(hash));
      }
   }

   @Test
   void negativeAndZeroNumbersOfDifferentTypesJoinWhenEqual() {
      Object[][] left = { { -1, "i-1" }, { 0L, "l0" }, { new BigDecimal("-2.0"), "b-2" } };
      Object[][] right = { { -1L, "L-1" }, { 0.0d, "D0" }, { -2, "I-2" } };

      for(boolean hash : HASH_AND_MERGE) {
         assertEquals(Arrays.asList("b-2|I-2", "i-1|L-1", "l0|D0"),
                      pairs(join(left, right, hash)), engine(hash));
      }
   }

   @Test
   void datesOfDifferentTypesJoinOnTheSameInstant() {
      Object[][] left = {
         { java.sql.Date.valueOf("2020-01-01"), "sd1" },
         { Timestamp.valueOf("2020-01-02 00:00:00"), "ts2" },
         { new Date(Timestamp.valueOf("2020-01-03 00:00:00").getTime()), "ud3" }
      };
      Object[][] right = {
         { Timestamp.valueOf("2020-01-01 00:00:00"), "TS1" },
         { Timestamp.valueOf("2020-01-01 12:00:00"), "TS1noon" },
         { new Date(Timestamp.valueOf("2020-01-02 00:00:00").getTime()), "UD2" },
         { java.sql.Date.valueOf("2020-01-03"), "SD3" }
      };

      for(boolean hash : HASH_AND_MERGE) {
         // a date equals a timestamp only at midnight, as in SQL
         assertEquals(Arrays.asList("sd1|TS1", "ts2|UD2", "ud3|SD3"),
                      pairs(join(left, right, hash)), engine(hash));
      }
   }

   @Test
   void timestampsInTheSameSecondJoinWhenEqual() {
      Object[][] left = { { Timestamp.valueOf("2020-01-01 10:00:00.250"), "l250" } };
      Object[][] right = {
         { Timestamp.valueOf("2020-01-01 10:00:00.250"), "R250" },
         { Timestamp.valueOf("2020-01-01 10:00:01.250"), "R1250" }
      };

      for(boolean hash : HASH_AND_MERGE) {
         assertEquals(Collections.singletonList("l250|R250"), pairs(join(left, right, hash)),
                      engine(hash));
      }
   }

   /**
    * Behaviors that are bugs: the tests state the expected result and are disabled until the
    * bug is fixed.
    */
   @Nested
   @Tag("known-bug")
   @DisplayName("Known bugs")
   class KnownBugs {
      /**
       * Bug #82620: the join key of a date is {@code getTime() / 1000}, so timestamps that
       * differ only in milliseconds join each other.
       */
      @Test
      @Disabled("Bug #82620: in-memory equal join compares timestamp keys to the second")
      void timestampsDifferingInMillisecondsDoNotJoin() {
         Object[][] left = {
            { Timestamp.valueOf("2020-01-01 10:00:00.100"), "l100" },
            { Timestamp.valueOf("2020-01-01 10:00:01"), "l1" }
         };
         Object[][] right = {
            { Timestamp.valueOf("2020-01-01 10:00:00.900"), "R900" },
            { Timestamp.valueOf("2020-01-01 10:00:01"), "R1" }
         };

         for(boolean hash : HASH_AND_MERGE) {
            assertEquals(Collections.singletonList("l1|R1"), pairs(join(left, right, hash)),
                         engine(hash));
         }
      }
   }

   // ----------------------------------------------------------------------------------------
   // helpers

   private static final boolean[] HASH_AND_MERGE = { true, false };

   private static String engine(boolean hash) {
      return hash ? "hash engine" : "merge engine";
   }

   /**
    * An inner join of (ID, V) with (ID, W) on ID, on the hash engine (forceHash) or on the
    * merge engine (forceHash off and the swapper reporting low memory while the lens is created).
    * The merge engine is reached through what {@code JoinTableLens.createDelegate} reads, the
    * {@code join.table.forceHash} property and {@code XSwapper.getSwapper().getMemoryState()};
    * if that selection changes, this helper has to follow it.
    */
   private JoinTableLens join(Object[][] left, Object[][] right, boolean hash) {
      TableLens l = new DefaultTableLens(withHeader(left, "ID", "V"));
      TableLens r = new DefaultTableLens(withHeader(right, "ID", "W"));
      int[] key = { 0 };
      SreeEnv.setProperty("join.table.forceHash", Boolean.toString(hash));

      if(hash) {
         return new JoinTableLens(l, r, key, key, JoinTableLens.INNER_JOIN, true);
      }

      XSwapper lowMemory = spy(XSwapper.getSwapper());
      doReturn(XSwapper.LOW_MEM).when(lowMemory).getMemoryState();

      try(MockedStatic<XSwapper> swapper = mockStatic(XSwapper.class, CALLS_REAL_METHODS)) {
         swapper.when(XSwapper::getSwapper).thenReturn(lowMemory);
         return new JoinTableLens(l, r, key, key, JoinTableLens.INNER_JOIN, true);
      }
   }

   private static Object[][] withHeader(Object[][] rows, String... header) {
      Object[][] result = new Object[rows.length + 1][];
      result[0] = header;
      System.arraycopy(rows, 0, result, 1, rows.length);
      return result;
   }

   /** The joined rows as "V|W", sorted. */
   private static List<String> pairs(TableLens table) {
      table.moreRows(TableLens.EOT);
      int v = column(table, "V");
      int w = column(table, "W");
      List<String> rows = new ArrayList<>();

      for(int r = table.getHeaderRowCount(); table.moreRows(r); r++) {
         rows.add(table.getObject(r, v) + "|" + table.getObject(r, w));
      }

      Collections.sort(rows);
      return rows;
   }

   private static int column(TableLens table, String header) {
      for(int c = 0; c < table.getColCount(); c++) {
         if(header.equals(table.getObject(0, c))) {
            return c;
         }
      }

      throw new IllegalStateException("no column " + header);
   }

   private String oldForceHash;
}
