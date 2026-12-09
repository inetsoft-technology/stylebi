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
package inetsoft.mv.data;

import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83426: an MV stores a float as its shortest decimal double, and must hand a Float back for
 * a Float-declared column, so the item equals the value a selection list rebuilds from the
 * declared type (a whole float above 2^24 used to come back as 123456790.0 and never matched).
 */
@Tag("core")
class MVRow2FloatMeasureTest {
   /** the stored form of a float cell (MVCreatorUtil.toMeasureDouble). */
   private static double stored(float f) {
      return Double.parseDouble(Float.toString(f));
   }

   /** a group (dimension) value as MVRow2 keeps it: the double bits. */
   private static Object group(Class<?> type, double stored) {
      MVRow2 row = new MVRow2(new Object[] { Double.doubleToLongBits(stored) }, (Object[]) null);
      return row.getObjects(1, 1, 0, new int[] { -1 }, new Class[] { type },
                            new boolean[] { false }, new boolean[] { false })[0];
   }

   /** a measure value as MVRow2 keeps it. */
   private static Object measure(Class<?> type, double stored) {
      MVRow2 row = new MVRow2(new Object[0], new double[] { stored });
      return row.getObjects(1, 0, 1, new int[] { -1 }, new Class[] { type },
                            new boolean[] { false }, new boolean[] { false })[0];
   }

   @Test
   void floatDeclaredGroupReturnsFloat() {
      float[] values = { 123456792f, 2147483648f, 16777217f, 1.0E10f, Float.MAX_VALUE,
                         Float.MIN_VALUE, 0.1f, 0.3333333f, -0.1f, 1f, 0f, 7.038531E-26f };

      for(float f : values) {
         Object item = group(Float.class, stored(f));
         assertEquals(Float.class, item.getClass(), "float " + f);
         assertEquals(f, (Float) item, 0f);
         assertEquals(Tool.getDataString(f), Tool.getDataString(item));
      }
   }

   @Test
   void specialFloatValues() {
      assertEquals(-0.0f, (Float) group(Float.class, -0.0), 0f);
      assertEquals(1 / -0.0f, 1 / (Float) group(Float.class, -0.0), 0f);
      assertTrue(Float.isNaN((Float) group(Float.class, Double.NaN)));
      assertEquals(Float.POSITIVE_INFINITY, (Float) group(Float.class, stored(Float.POSITIVE_INFINITY)));
      assertEquals(Float.NEGATIVE_INFINITY, (Float) group(Float.class, stored(Float.NEGATIVE_INFINITY)));
      assertNull(group(Float.class, Tool.NULL_DOUBLE));
   }

   @Test
   void wholeFloatAbove2To24StaysSelected() {
      // the selection list rebuilds the clicked item from the declared type: Float
      for(float f : new float[] { 123456792f, 2147483648f, 0.1f }) {
         Object item = group(Float.class, stored(f));
         SelectionSet set = new SelectionSet();
         set.add(f);
         assertTrue(set.contains(item), "float " + f);
         assertTrue(new SelectionSet(Set.of(item)).contains(f), "float " + f);
      }
   }

   @Test
   void integerCellsOfFloatDeclaredColumnStayExactDoubles() {
      // an Integer cell holding 123456789 is not the stored form of a float
      Object item = group(Float.class, 123456789.0);
      assertEquals(Double.class, item.getClass());
      assertEquals(123456789.0, (Double) item, 0);
      assertEquals(Double.class, group(Float.class, 1.0E-5 + 0.123456789).getClass());
   }

   @Test
   void doubleDeclaredColumnIsUnchanged() {
      assertEquals(Double.class, group(Double.class, stored(123456792f)).getClass());
      assertEquals(123456790.0, (Double) group(Double.class, stored(123456792f)), 0);
      assertEquals(0.1, (Double) group(Double.class, stored(0.1f)), 0);
   }

   @Test
   void unstoredDoublePrecisionWideningIsStillAFloat() {
      // mv.double.precision=false stores the exact widening
      assertEquals(0.1f, (Float) group(Float.class, (double) 0.1f), 0f);
      assertEquals(123456792f, (Float) group(Float.class, (double) 123456792f), 0f);
   }

   @Test
   void measurePathAndOtherTypes() {
      assertEquals(Float.class, measure(Float.class, stored(0.1f)).getClass());
      assertEquals(0.1f, (Float) measure(Float.class, stored(0.1f)), 0f);
      // aggregate outputs declared double stay Double
      assertEquals(Double.class, measure(Double.class, 12.5).getClass());
      assertEquals(7, measure(Integer.class, 7.0));
      assertEquals(7L, measure(Long.class, 7.0));
   }
}
