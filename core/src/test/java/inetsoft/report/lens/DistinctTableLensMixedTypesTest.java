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
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.util.Date;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Distinct over a column whose values have different Java types for the same value, as after
 * a union all of columns from different data sources. SQL keeps one row per value, so the
 * expected row counts do not depend on the Java types. {@link DistinctTableLens} has two
 * paths: a sort for two or more columns, a hash for one column or a stable distinct.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DistinctTableLensMixedTypesTest {
   /** Each group holds one value in several Java types. */
   private static final Object[][] EQUAL_NUMBERS = {
      { 1, 1L, 1.0d, new BigDecimal("1"), new BigDecimal("1.00") },
      { 2.5d, new BigDecimal("2.5"), new BigDecimal("2.50") },
      { -1, -1L, -1.0d },
      { 0, 0L, new BigDecimal("0.0") }
   };

   private static final Object[] EQUAL_DATES = {
      java.sql.Date.valueOf("2020-01-01"), Timestamp.valueOf("2020-01-01 00:00:00"),
      new Date(Timestamp.valueOf("2020-01-01 00:00:00").getTime())
   };

   @Test
   void sortDistinctMergesEqualNumbersOfDifferentTypes() {
      for(Object[] group : EQUAL_NUMBERS) {
         assertEquals(1, count(twoColumns(group), new int[] { 0, 1 }, false), describe(group));
      }

      assertEquals(EQUAL_NUMBERS.length, count(twoColumns(all()), new int[] { 0, 1 }, false));
   }

   @Test
   void sortDistinctMergesTheSameInstantOfDifferentDateTypes() {
      assertEquals(1, count(twoColumns(EQUAL_DATES), new int[] { 0, 1 }, false));
   }

   @Test
   void hashDistinctMergesTheSameInstantOfDifferentDateTypes() {
      // java.util.Date.hashCode depends on getTime() only, so the hash path merges them too
      assertEquals(1, count(oneColumn(EQUAL_DATES), new int[] { 0 }, false));
      assertEquals(1, count(twoColumns(EQUAL_DATES), new int[] { 0, 1 }, true));
   }

   /**
    * Bug #82621: the hash path keyed a row by the sum of the values' hashCode(), so values that
    * {@code Tool.equals} calls equal but that hash differently (1 and 1.0, 2.5 and 2.50, -1 and
    * -1L) were never compared and stayed separate rows.
    */
   @Test
   void hashDistinctMergesEqualNumbersOfDifferentTypes() {
      for(Object[] group : EQUAL_NUMBERS) {
         assertEquals(1, count(oneColumn(group), new int[] { 0 }, false), describe(group));
         assertEquals(1, count(twoColumns(group), new int[] { 0, 1 }, true),
                      "stable " + describe(group));
      }

      assertEquals(EQUAL_NUMBERS.length, count(oneColumn(all()), new int[] { 0 }, false));
   }

   /** Bug #82621: the hash follows Tool.equals at the edges of the double range too. */
   @Test
   void hashDistinctMergesEqualExactAndSignedZeroNumbers() {
      long big = (1L << 53) + 1; // not exactly representable as a double

      assertEquals(1, count(oneColumn(0.0d, -0.0d, 0, 0L), new int[] { 0 }, false));
      assertEquals(1, count(oneColumn(big, new BigDecimal(big), BigInteger.valueOf(big),
                                      new BigDecimal(big).setScale(2)), new int[] { 0 }, false));
      // equal as doubles, but exact values that differ
      assertEquals(2, count(oneColumn(big, big - 1, BigInteger.valueOf(big)), new int[] { 0 },
                            false));
   }

   @Test
   void hashDistinctMergesNonNegativeIntegerAndLong() {
      assertEquals(1, count(oneColumn(1, 1L, 1), new int[] { 0 }, false));
      assertEquals(1, count(oneColumn(0, 0L), new int[] { 0 }, false));
   }

   @Test
   void distinctKeepsDifferentNumbersApart() {
      Object[] values = { 2L, 2.5d, new BigDecimal("2.05"), 3 };

      assertEquals(4, count(oneColumn(values), new int[] { 0 }, false));
      assertEquals(4, count(twoColumns(values), new int[] { 0, 1 }, false));
      assertEquals(4, count(twoColumns(values), new int[] { 0, 1 }, true));
   }

   /**
    * Bug #82981: equal values of different types still merge, now through the exact long hash:
    * atomics, the edge of the long range, and the large values where a double is inexact.
    */
   @Test
   void hashDistinctMergesEqualWholeNumbersAcrossTypesAtLargeMagnitudes() {
      long big = 1L << 60;
      Object[][] groups = {
         { new AtomicInteger(1), new AtomicLong(1), 1L, 1, (short) 1, (byte) 1, 1.0f, 1.0d,
           new BigDecimal("1.00"), BigInteger.ONE },
         { Long.MIN_VALUE, -0x1p63, new BigDecimal(Long.MIN_VALUE),
           BigInteger.valueOf(Long.MIN_VALUE), new AtomicLong(Long.MIN_VALUE) },
         { big, (double) big, new BigDecimal(big), new AtomicLong(big) },
         { 2.5f, 2.5d, new BigDecimal("2.50") },
         { 0, 0.0f, -0.0d, new BigDecimal("0E-10") }
      };

      for(Object[] group : groups) {
         assertEquals(1, count(oneColumn(group), new int[] { 0 }, false), describe(group));
         assertEquals(1, count(twoColumns(group), new int[] { 0, 1 }, true),
                      "stable " + describe(group));
      }

      assertEquals(groups.length,
                   count(oneColumn(java.util.Arrays.stream(groups).flatMap(java.util.Arrays::stream)
                                      .toArray()), new int[] { 0 }, false));
   }

   /** Bug #82981: consecutive large longs stay one row each. */
   @Test
   void hashDistinctKeepsConsecutiveLargeLongsApart() {
      for(long start : new long[] { 1L << 53, 1L << 60, 1L << 62 }) {
         Object[] values = new Object[N];

         for(int i = 0; i < N; i++) {
            values[i] = start + i;
         }

         assertEquals(N, count(oneColumn(values), new int[] { 0 }, false), "start " + start);
      }
   }

   /**
    * Bug #82981: above 2^53 the double hash of #82621 gave a few hundred distinct values for
    * consecutive longs, so the hash set probed long chains with Tool.equals and was 100x slower.
    * Guard the cause, not the time: the hashes of consecutive longs must be nearly all distinct.
    */
   @Test
   void tupleHashSpreadsConsecutiveLargeLongs() throws Exception {
      java.lang.reflect.Method hash =
         Class.forName("inetsoft.report.lens.DistinctTableLens$Tuple")
            .getDeclaredMethod("hash", Object.class);
      hash.setAccessible(true);

      for(long start : new long[] { 0L, 1L << 53, 1L << 60, 1L << 62 }) {
         java.util.Set<Integer> hashes = new java.util.HashSet<>();

         for(int i = 0; i < N; i++) {
            hashes.add((Integer) hash.invoke(null, start + i));
         }

         assertTrue(hashes.size() >= N * 99 / 100,
                    "distinct hashes " + hashes.size() + " for start " + start);
      }
   }

   /**
    * Bug #82981: values beyond the long range merge when they are the same exact double, and the
    * huge exponent of a BigDecimal is never expanded.
    */
   @Test
   void hashDistinctMergesExactDoublesBeyondTheLongRange() {
      Object[][] groups = {
         { new BigDecimal("100000000000000000000"), new BigDecimal("1E+20"),
           new BigInteger("100000000000000000000"), 1e20d },
         { new BigDecimal("9223372036854775808"), BigInteger.ONE.shiftLeft(63), 0x1p63 },
         { new BigDecimal("1E+1000000"), new BigDecimal("10E+999999") },
         { new BigDecimal("-1E+1000000"), new BigDecimal("-10E+999999") }
      };

      for(Object[] group : groups) {
         assertEquals(1, count(oneColumn(group), new int[] { 0 }, false), describe(group));
         assertEquals(1, count(twoColumns(group), new int[] { 0, 1 }, true),
                      "stable " + describe(group));
      }

      assertEquals(2, count(oneColumn(new BigDecimal("1E+1000000"), new BigDecimal("-1E+1000000"),
                                      new BigDecimal("10E+999999")), new int[] { 0 }, false));
   }

   /**
    * Bug #82981: a whole BigDecimal/BigInteger beyond the long range, or a wide fraction, hashed
    * by its double, so consecutive values (16384 per double at 1e20) shared a few hashes and the
    * hash set probed long chains. Guard the cause: the hashes must be nearly all distinct.
    */
   @Test
   void tupleHashSpreadsConsecutiveBigNumbers() throws Exception {
      java.lang.reflect.Method hash =
         Class.forName("inetsoft.report.lens.DistinctTableLens$Tuple")
            .getDeclaredMethod("hash", Object.class);
      hash.setAccessible(true);
      BigInteger base = new BigInteger("100000000000000000000");
      BigInteger neg = base.negate();
      BigInteger gap = new BigInteger("9300000000000000000"); // between 2^63 and 1e19
      BigDecimal fraction = new BigDecimal("1000000000000000.01"); // 18 digits
      int n = 20_000;

      java.util.Map<String, java.util.Set<Integer>> hashes = new java.util.LinkedHashMap<>();

      for(String key : new String[] { "BigDecimal 1e20", "BigInteger 1e20", "BigDecimal -1e20",
                                      "BigInteger -1e20", "BigDecimal 9.3e18", "fraction" })
      {
         hashes.put(key, new java.util.HashSet<>());
      }

      for(int i = 0; i < n; i++) {
         BigInteger k = BigInteger.valueOf(i);
         hashes.get("BigDecimal 1e20").add((Integer) hash.invoke(null, new BigDecimal(base.add(k))));
         hashes.get("BigInteger 1e20").add((Integer) hash.invoke(null, base.add(k)));
         hashes.get("BigDecimal -1e20").add((Integer) hash.invoke(null, new BigDecimal(neg.subtract(k))));
         hashes.get("BigInteger -1e20").add((Integer) hash.invoke(null, neg.subtract(k)));
         hashes.get("BigDecimal 9.3e18").add((Integer) hash.invoke(null, new BigDecimal(gap.add(k))));
         hashes.get("fraction").add(
            (Integer) hash.invoke(null, fraction.add(new BigDecimal(i).movePointLeft(2))));
      }

      for(java.util.Map.Entry<String, java.util.Set<Integer>> e : hashes.entrySet()) {
         assertTrue(e.getValue().size() >= n * 99 / 100,
                    "distinct hashes " + e.getValue().size() + " for " + e.getKey());
      }
   }

   /** Bug #82981: consecutive whole DECIMAL(30,0) values stay one row each. */
   @Test
   void hashDistinctKeepsConsecutiveBigDecimalsApart() {
      Object[] values = new Object[20_000];

      for(int i = 0; i < values.length; i++) {
         values[i] = new BigDecimal("100000000000000000000").add(BigDecimal.valueOf(i));
      }

      assertEquals(values.length, count(oneColumn(values), new int[] { 0 }, false));
   }

   private static final int N = 100_000;


   // ----------------------------------------------------------------------------------------
   // helpers

   private static Object[] all() {
      return java.util.Arrays.stream(EQUAL_NUMBERS).flatMap(java.util.Arrays::stream).toArray();
   }

   /** A table with column K holding the values. */
   private static TableLens oneColumn(Object... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "K" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      return new DefaultTableLens(rows);
   }

   /** A table with column K holding the values and a constant column C. */
   private static TableLens twoColumns(Object... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "K", "C" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i], "x" };
      }

      return new DefaultTableLens(rows);
   }

   /** The data rows (the header excluded) of the distinct table. */
   private static int count(TableLens base, int[] cols, boolean stable) {
      DistinctTableLens distinct = new DistinctTableLens(base, cols, stable);
      distinct.moreRows(TableLens.EOT);
      return distinct.getRowCount() - distinct.getHeaderRowCount();
   }

   private static String describe(Object[] values) {
      StringBuilder text = new StringBuilder();

      for(Object value : values) {
         text.append(text.length() == 0 ? "" : ", ").append(value.getClass().getSimpleName())
            .append(' ').append(value);
      }

      return text.toString();
   }
}
