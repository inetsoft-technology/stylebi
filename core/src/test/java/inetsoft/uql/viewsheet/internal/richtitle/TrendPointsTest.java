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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class TrendPointsTest {
   @Test
   void aNumberThatIsNotFiniteIsAGap() {
      TrendPoints points = points(10d, Double.NaN, Double.POSITIVE_INFINITY,
                                  Double.NEGATIVE_INFINITY, null, 20d);

      assertEquals(Arrays.asList(10d, null, null, null, null, 20d), points.values(),
                   "a gap keeps its place");
      assertEquals(points(10d, null, null, null, null, 20d), points);
   }

   @Test
   void twoValuesAreNeededWhateverTheGaps() {
      assertFalse(TrendPoints.NONE.isDrawable());
      assertFalse(new TrendPoints(null, null).isDrawable());
      assertFalse(points(5d).isDrawable());
      assertFalse(points(null, null, null).isDrawable());
      assertFalse(points(null, 5d, null, Double.NaN).isDrawable());
      assertTrue(points(5d, 5d).isDrawable());
      assertTrue(points(null, 5d, null, 0d, null).isDrawable());
   }

   @Test
   void theFirstAndLastValuesSkipGaps() {
      TrendPoints points = points(null, 10d, 20d, null, 30d, Double.NaN);
      assertEquals(10d, points.first());
      assertEquals(30d, points.last());
      assertNull(TrendPoints.NONE.first());
      assertNull(TrendPoints.NONE.last());
      assertNull(points(null, null).last());
   }

   @Test
   void itKeepsNothingOfItsCaller() {
      List<Double> values = new ArrayList<>(List.of(1d, 2d));
      XFormatInfo format = new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0");
      TrendPoints points = new TrendPoints(values, format);

      values.set(0, 9d);
      format.setFormatSpec("0.0");

      assertEquals(List.of(1d, 2d), points.values());
      assertEquals("#,##0", points.format().getFormatSpec());
      assertThrows(UnsupportedOperationException.class, () -> points.values().set(0, 9d));
   }

   @Test
   void valuesAndFormatCountInEquals() {
      XFormatInfo format = new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0");
      TrendPoints a = new TrendPoints(List.of(1d, 2d), format);
      TrendPoints b = new TrendPoints(List.of(1d, 2d), (XFormatInfo) format.clone());

      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
      assertNotEquals(a, new TrendPoints(List.of(2d, 1d), format));
      assertNotEquals(a, new TrendPoints(List.of(1d, 2d), null));
   }

   @Test
   void itSurvivesSerialization() throws Exception {
      TrendPoints points = new TrendPoints(
         Arrays.asList(1d, null, 2d), new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0"));
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(points);
      }

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         assertEquals(points, in.readObject());
      }
   }

   private static TrendPoints points(Double... values) {
      return new TrendPoints(Arrays.asList(values), null);
   }
}
