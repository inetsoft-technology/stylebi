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
package inetsoft.mv;

import inetsoft.mv.data.MVColumnInfo;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A Float cell of a measure/numeric column used to be widened with {@code Float.doubleValue()}
 * when an MV was built (0.1f became 0.10000000149011612), so a selection list showed the widened
 * value and the condition built from the decimal item (0.1, parsed by
 * {@code SubMV.getCondValue}) never equaled the stored value (Bug #83426). The MV now stores the
 * shortest decimal double of the float, and keeps the block range consistent with it.
 */
@Tag("core")
class MVCreatorUtilFloatMeasureTest {
   private static double convert(Object obj) {
      return MVCreatorUtil.convertMeasureValue(obj, 0, null, true);
   }

   @Test
   void floatIsStoredAsItsDecimalValue() {
      assertEquals(0.1, convert(0.1f), 0.0);
      assertEquals(0.15, convert(0.15f), 0.0);
      assertEquals(-0.1, convert(-0.1f), 0.0);
      assertEquals(2.718, convert(2.718f), 0.0);
      assertEquals(0.3333333, convert(0.3333333f), 0.0);
   }

   @Test
   void storedValueEqualsConditionValueParsedFromTheLabel() {
      // SubMV.getCondValue parses the condition value with Double.parseDouble(val + "")
      for(float f : new float[] { 0.1f, 0.15f, -0.1f, 2.718f, 0.3333333f, 100.25f, 1E10f }) {
         assertEquals(Double.parseDouble(Float.toString(f)), convert(f), 0.0, "float " + f);
         assertEquals(Double.parseDouble(Float.valueOf(f) + ""), convert(Float.valueOf(f)), 0.0);
      }
   }

   @Test
   void exactFloatsAreUnchanged() {
      assertEquals(0.5, convert(0.5f), 0.0);
      assertEquals(0.0, convert(0f), 0.0);
      assertEquals(1.0E10, convert(1E10f), 0.0);
      assertEquals(100.25, convert(100.25f), 0.0);
      assertEquals(Double.doubleToLongBits(-0.0), Double.doubleToLongBits(convert(-0.0f)));
   }

   @Test
   void specialFloatsAreUnchanged() {
      assertEquals((double) Float.NaN, convert(Float.NaN), 0.0);
      assertEquals(Double.POSITIVE_INFINITY, convert(Float.POSITIVE_INFINITY), 0.0);
      assertEquals(Double.NEGATIVE_INFINITY, convert(Float.NEGATIVE_INFINITY), 0.0);
   }

   @Test
   void nullAndOtherTypesAreUnchanged() {
      assertEquals(Tool.NULL_DOUBLE, convert(null), 0.0);
      assertEquals(0.1, convert(0.1d), 0.0);
      assertEquals(7.0, convert(7), 0.0);
      assertEquals(7.0, convert(7L), 0.0);
   }

   @Test
   void blockRangeUsesTheDecimalValue() {
      MVColumnInfo info = new MVColumnInfo();
      MVCreatorUtil.setRange(info, 0.1f);
      MVCreatorUtil.setRange(info, 0.1f);
      MVCreatorUtil.setRange(info, 0.5f);

      // a range condition such as <= 0.1 must not prune a block whose smallest value is 0.1
      assertEquals(0.1, ((Number) info.getMin()).doubleValue(), 0.0);
      assertEquals(0.5, ((Number) info.getMax()).doubleValue(), 0.0);
   }
}
