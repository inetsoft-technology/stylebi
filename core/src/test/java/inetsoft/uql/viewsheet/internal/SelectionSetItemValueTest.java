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
package inetsoft.uql.viewsheet.internal;

import inetsoft.uql.Condition;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83883. The value text of a selection list/tree item for a whole Float outside the int
 * range must parse to the datum that SelectionSet.normalize produces, or the click is dropped.
 * No Spring bean is reached: all methods are static.
 */
@Tag("core")
class SelectionSetItemValueTest {
   @Test
   void wholeFloatOutsideIntRangeIsExactText() {
      assertEquals("2147483648", SelectionSet.getItemValue(2147483648f));
      assertEquals("-2147483648", SelectionSet.getItemValue(-2147483648f));
      assertEquals("10000000000", SelectionSet.getItemValue(1.0E10f));
   }

   @Test
   void itemMatchesDatum() {
      for(float f : new float[] { 2147483648f, 3.0E9f, -4294967296f, 1.0E10f, 3.4E38f }) {
         // what the selection list does with the clicked item and with the data row
         Object selected = Condition.parseDoubleValue(SelectionSet.getItemValue(f));
         SelectionSet set = new SelectionSet();
         set.add(selected);
         assertTrue(set.contains(f), "float " + f);
         assertTrue(SelectionSet.equalsKey(SelectionSet.normalize(selected),
                                           SelectionSet.normalize(f)), "float " + f);
      }
   }

   @Test
   void otherValuesKeepTheDataString() {
      Object[] values = { 0.1f, 0.15f, 123456792f, 16777216f, 5f, -7f, 2147483648d, 1.0E10,
                          0.1d, 42, 7L, "x", Float.NaN, Float.POSITIVE_INFINITY };

      for(Object v : values) {
         assertEquals(Tool.getDataString(v), SelectionSet.getItemValue(v), "" + v);
      }

      assertNull(SelectionSet.getItemValue(null));
   }
}
