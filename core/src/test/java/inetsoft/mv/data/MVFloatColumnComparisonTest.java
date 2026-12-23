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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83426: a float MV column (mv.double.precision=false) is read back widened, so the decimal
 * condition value must be narrowed to the stored float before the =, IN, strict range and NOT
 * conditions compare it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVFloatColumnComparisonTest {
   private static final double NULL = Tool.NULL_DOUBLE;
   // rows: 0:0.1 1:0.15 2:0.5 3:null 4:0.1 5:-0.1 6:0.3333333 7:2.718 8:123456792 9:2^31 10:1E10
   private static final double[] VALS = {
      0.1f, 0.15f, 0.5f, NULL, 0.1f, -0.1f, 0.3333333f, 2.718f, 123456792f, 2147483648f, 1E10f
   };

   private MVFloatColumn column() {
      MVFloatColumn col = new MVFloatColumn(null, 0, null, VALS.length, true);

      for(int i = 0; i < VALS.length; i++) {
         col.setValue(i, VALS[i]);
      }

      return col;
   }

   @Test
   void comparisonValueIsNarrowedToFloatAndKeepsNull() {
      MVFloatColumn col = column();
      assertEquals((double) 0.1f, col.getComparisonValue(0.1), 0);
      assertEquals((double) 2.718f, col.getComparisonValue(2.718), 0);
      assertEquals((double) 123456792f, col.getComparisonValue(123456789), 0);
      assertEquals(NULL, col.getComparisonValue(NULL), 0);
      assertEquals(Double.POSITIVE_INFINITY, col.getComparisonValue(1E39), 0);
   }

   @Test
   void equalsAndInUseTheFloatValue() {
      MVFloatColumn col = column();
      assertEquals(List.of(0, 4), rows(col.getRows("=", bits(0.1), false, false)));
      assertEquals(List.of(1), rows(col.getRows("=", bits(0.15), false, false)));
      assertEquals(List.of(5), rows(col.getRows("=", bits(-0.1), false, false)));
      assertEquals(List.of(6), rows(col.getRows("=", bits(0.3333333), false, false)));
      assertEquals(List.of(7), rows(col.getRows("=", bits(2.718), false, false)));
      assertEquals(List.of(8), rows(col.getRows("=", bits(123456792), false, false)));
      assertEquals(List.of(8), rows(col.getRows("=", bits(123456789), false, false)));
      assertEquals(List.of(9), rows(col.getRows("=", bits(2147483648d), false, false)));
      assertEquals(List.of(10), rows(col.getRows("=", bits(1E10), false, false)));
      assertEquals(List.of(0, 4),
                   rows(col.getRows("IN", new long[] { bits(0.1) }, false, false)));
      assertEquals(List.of(0, 1, 4),
                   rows(col.getRows("IN", new long[] { bits(0.1), bits(0.15) }, false, false)));

      // a long IN list goes through the sorted lookup
      long[] many = new long[20];

      for(int i = 0; i < many.length; i++) {
         many[i] = bits(100 + i);
      }

      many[7] = bits(0.1);
      assertEquals(List.of(0, 4), rows(col.getRows("IN", many, false, false)));
   }

   @Test
   void strictRangeAndNotExcludeTheEqualRows() {
      MVFloatColumn col = column();
      assertEquals(List.of(1, 2, 6, 7, 8, 9, 10),
                   rows(col.getRows(">", bits(0.1), false, false)));
      assertEquals(List.of(5), rows(col.getRows("<", bits(0.1), false, false)));
      assertEquals(List.of(1, 2, 5, 6, 7, 8, 9, 10),
                   rows(col.getRows("=", bits(0.1), true, false)));
      assertEquals(List.of(2, 5, 6, 7, 8, 9, 10),
                   rows(col.getRows("IN", new long[] { bits(0.1), bits(0.15) }, true, false)));
      // inclusive ends are unchanged
      assertEquals(List.of(0, 4, 5), rows(col.getRows("<=", bits(0.1), false, false)));
      assertEquals(List.of(0, 1, 2, 4, 6, 7, 8, 9, 10),
                   rows(col.getRows(">=", bits(0.1), false, false)));
   }

   @Test
   void nullStillMatchesNullRowsOnly() {
      MVFloatColumn col = column();
      assertEquals(List.of(3), rows(col.getRows("null", bits(NULL), false, true)));
      assertEquals(List.of(0, 1, 2, 4, 5, 6, 7, 8, 9, 10),
                   rows(col.getRows("null", bits(NULL), true, true)));
   }

   @Test
   void dimValueIsTheShortestDecimalOfTheStoredFloat() {
      MVFloatColumn col = column();
      assertEquals(0.1, Double.longBitsToDouble(col.getDimValue(0)), 0);
      assertEquals(0.15, Double.longBitsToDouble(col.getDimValue(1)), 0);
      assertEquals(-0.1, Double.longBitsToDouble(col.getDimValue(5)), 0);
      assertEquals(0.3333333, Double.longBitsToDouble(col.getDimValue(6)), 0);
      assertEquals(2.718, Double.longBitsToDouble(col.getDimValue(7)), 0);
      assertEquals(1.2345679E8, Double.longBitsToDouble(col.getDimValue(8)), 0);
      assertEquals(NULL, Double.longBitsToDouble(col.getDimValue(3)), 0);
      // the compare path stays widened
      assertEquals((double) 0.1f, col.getValue(0), 0);

      // every item selects exactly the rows holding that item's float
      for(int i = 0; i < VALS.length; i++) {
         if(VALS[i] == NULL) {
            continue;
         }

         double item = Double.longBitsToDouble(col.getDimValue(i));
         List<Integer> expected = new ArrayList<>();

         for(int j = 0; j < VALS.length; j++) {
            if(VALS[j] == VALS[i]) {
               expected.add(j);
            }
         }

         assertEquals(expected, rows(col.getRows("=", bits(item), false, false)), "row " + i);
      }
   }

   private static long bits(double val) {
      return Double.doubleToLongBits(val);
   }

   private static List<Integer> rows(BitSet set) {
      List<Integer> list = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(set.get(i)) {
            list.add(i);
         }
      }

      return list;
   }
}
