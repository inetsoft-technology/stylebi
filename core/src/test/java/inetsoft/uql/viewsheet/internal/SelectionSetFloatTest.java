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
package inetsoft.uql.viewsheet.internal;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83028: an item selected on a float column (converted to Float) was not found among the
 * Double values the database returned (MySQL DOUBLE), so the selection was dropped.
 */
@Tag("core")
class SelectionSetFloatTest {
   @Test
   void floatSelectionMatchesDoubleDataValue() {
      for(double d : new double[] { 0.1, -0.1, 0.15, 0.3333333, 2.718, 0.5, 100.25, 1.0E10 }) {
         SelectionSet set = new SelectionSet();
         set.add((float) d);
         assertTrue(set.contains(d), "Float selection of " + d);
         assertTrue(set.contains((float) d), "Float lookup of " + d);
      }
   }

   @Test
   void doubleSelectionMatchesFloatDataValue() {
      // a REAL column read as Float, selected as Double
      SelectionSet set = new SelectionSet();
      set.add(0.1d);
      assertTrue(set.contains(0.1f));
   }

   @Test
   void differentValuesStayDifferent() {
      SelectionSet set = new SelectionSet();
      set.add(0.1f);
      assertFalse(set.contains(0.2d));
      set.add(Float.NaN);
      assertTrue(set.contains(Float.NaN));
      assertEquals(SelectionSet.normalize(0.5f), SelectionSet.normalize(0.5d));
   }
}
