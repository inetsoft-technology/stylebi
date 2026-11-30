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
package inetsoft.mv.data;

import inetsoft.test.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #82582: a fractional condition value (2.5) reached MVIntColumn as double bits and was
 * truncated by a (long) cast, so '&gt;= 2.5' behaved as '&gt;= 2' and '= 2.5' matched the row
 * holding 2. The result must equal the comparison in double space (as without MV).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVIntColumnFractionalBoundTest {
   // row 0 is null, rows 1..25 hold the values 1..25, row 26 is null
   private static final int N = 27;

   @Test
   void fractionalBoundsInData() {
      MVIntColumn col = column();

      // 2.5 lies between 2 and 3, 1.5 between 1 and 2
      for(int k : new int[] { 2, 1 }) {
         double b = k + 0.5;
         String m = "bound " + b;
         assertEquals(range(k + 1, 25), col.getRows(">", bits(b), false, true), m + " >");
         assertEquals(range(k + 1, 25), col.getRows(">=", bits(b), false, true), m + " >=");
         assertEquals(range(1, k), col.getRows("<", bits(b), false, true), m + " <");
         assertEquals(range(1, k), col.getRows("<=", bits(b), false, true), m + " <=");
         assertEquals(rows(), col.getRows("=", bits(b), false, true), m + " =");
         assertEquals(nonNull(), col.getRows("=", bits(b), true, true), m + " <>");
         assertEquals(range(1, k), col.getRows(">", bits(b), true, true), m + " not >");
         assertEquals(range(1, k), col.getRows(">=", bits(b), true, true), m + " not >=");
         assertEquals(range(k + 1, 25), col.getRows("<", bits(b), true, true), m + " not <");
         assertEquals(range(k + 1, 25), col.getRows("<=", bits(b), true, true), m + " not <=");
      }
   }

   @Test
   void between() {
      MVIntColumn col = column();
      assertEquals(range(2, 4), col.getRows("BETWEEN", new long[] { bits(1.5), bits(4.5) },
                                            false, true));
      assertEquals(range(2, 4), col.getRows("BETWEEN", new long[] { bits(1.5), bits(4) },
                                            false, true));
      assertEquals(range(2, 3), col.getRows("BETWEEN", new long[] { bits(1.2), bits(3.8) },
                                            false, true));
      // no whole number inside the interval
      assertEquals(rows(), col.getRows("BETWEEN", new long[] { bits(2.2), bits(2.8) },
                                       false, true));
      assertEquals(nonNull(), col.getRows("BETWEEN", new long[] { bits(2.2), bits(2.8) },
                                          true, true));
   }

   @Test
   void inAndNotIn() {
      MVIntColumn col = column();
      assertEquals(rows(3), col.getRows("IN", new long[] { bits(2.5), bits(3) }, false, true));
      assertEquals(rows(), col.getRows("IN", new long[] { bits(2.5) }, false, true));
      assertEquals(nonNull(), col.getRows("IN", new long[] { bits(2.5) }, true, true));
      assertEquals(nonNull(), col.getRows("IN", new long[] { bits(2.5), bits(7.25) }, true, true));
      BitSet expect = new BitSet();

      for(int i = 1; i <= 25; i++) {
         if(i != 3) {
            expect.set(i);
         }
      }

      assertEquals(expect, col.getRows("IN", new long[] { bits(2.5), bits(3) }, true, true));
   }

   @Test
   void fractionalBeyondData() {
      MVIntColumn col = column();
      assertEquals(rows(), col.getRows(">", bits(25.5), false, true));
      assertEquals(rows(), col.getRows(">=", bits(25.5), false, true));
      assertEquals(nonNull(), col.getRows("<", bits(25.5), false, true));
      assertEquals(rows(), col.getRows("<", bits(0.5), false, true));
      assertEquals(rows(), col.getRows("<=", bits(0.5), false, true));
      assertEquals(nonNull(), col.getRows(">", bits(0.5), false, true));
      assertEquals(nonNull(), col.getRows(">=", bits(0.5), false, true));
      assertEquals(nonNull(), col.getRows(">", bits(-0.5), false, true));
      assertEquals(rows(), col.getRows("<", bits(-0.5), false, true));
      assertEquals(rows(), col.getRows("=", bits(30.5), false, true));
      assertEquals(nonNull(), col.getRows("=", bits(30.5), true, true));
   }

   @Test
   void negativeFractional() {
      MVIntColumn col = new MVIntColumn(5, -5, 7);
      double[] vals = { Tool.NULL_DOUBLE, -5, 0, 7, -5 };

      for(int i = 0; i < vals.length; i++) {
         col.setValue(i, vals[i]);
      }

      // -1.5: >= -1.5 starts at -1 (not -2), <= -1.5 ends at -2 (not -1)
      assertEquals(rows(2, 3), col.getRows(">=", bits(-1.5), false, true));
      assertEquals(rows(2, 3), col.getRows(">", bits(-1.5), false, true));
      assertEquals(rows(1, 4), col.getRows("<=", bits(-1.5), false, true));
      assertEquals(rows(1, 4), col.getRows("<", bits(-1.5), false, true));
      assertEquals(rows(), col.getRows("=", bits(-1.5), false, true));
      assertEquals(rows(1, 2, 3, 4), col.getRows("=", bits(-1.5), true, true));
      assertEquals(rows(3), col.getRows(">", bits(0.5), false, true));
      assertEquals(rows(1, 2, 4), col.getRows("<", bits(0.5), false, true));
      assertEquals(rows(1, 2, 3, 4), col.getRows("IN", new long[] { bits(-1.5) }, true, true));
   }

   @Test
   void wholeValuesUnchanged() {
      MVIntColumn col = column();
      assertEquals(range(3, 25), col.getRows(">", bits(2), false, true));
      assertEquals(range(2, 25), col.getRows(">=", bits(2), false, true));
      assertEquals(range(1, 2), col.getRows("<=", bits(2), false, true));
      assertEquals(rows(1), col.getRows("<", bits(2), false, true));
      assertEquals(rows(2), col.getRows("=", bits(2), false, true));
      assertEquals(rows(2, 3, 4), col.getRows("BETWEEN", new long[] { bits(2), bits(4) },
                                              false, true));
   }

   @Test
   void infinityKeepsBehavior() {
      MVIntColumn col = column();
      assertEquals(rows(), col.getRows(">", bits(Double.POSITIVE_INFINITY), false, true));
      assertEquals(nonNull(), col.getRows("<", bits(Double.POSITIVE_INFINITY), false, true));
      assertEquals(nonNull(), col.getRows(">", bits(Double.NEGATIVE_INFINITY), false, true));
      assertEquals(rows(), col.getRows("<", bits(Double.NEGATIVE_INFINITY), false, true));
   }

   @Test
   void nanDoesNotFail() {
      // NaN is not a fractional value; it keeps its pre-existing handling (not asserted)
      MVIntColumn col = column();
      col.getRows(">=", bits(Double.NaN), false, true);
      col.getRows("<=", bits(Double.NaN), false, true);
      col.getRows("IN", new long[] { bits(Double.NaN) }, false, true);
   }

   private static MVIntColumn column() {
      MVIntColumn col = new MVIntColumn(N, 1, 25);

      for(int i = 0; i < N; i++) {
         col.setValue(i, (i >= 1 && i <= 25) ? i : Tool.NULL_DOUBLE);
      }

      return col;
   }

   private static long bits(double v) {
      return Double.doubleToLongBits(v);
   }

   private static BitSet nonNull() {
      return range(1, 25);
   }

   private static BitSet range(int from, int to) {
      BitSet set = new BitSet();

      for(int i = from; i <= to; i++) {
         set.set(i);
      }

      return set;
   }

   private static BitSet rows(int... rows) {
      BitSet set = new BitSet();

      for(int row : rows) {
         set.set(row);
      }

      return set;
   }
}
