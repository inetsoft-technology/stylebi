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

import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.TimeSliderVSAssembly;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Calendar;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82643: an inclusive slider max of 23:59:59.999 on a date-typed column must become the
 * half-open bound (col < next day), not midnight of the last day.
 */
@Tag("core")
class RangeConditionInclusiveDateMaxTest {
   @Test
   void inclusiveMaxOnDateColumnBecomesNextDayExclusive() {
      RangeCondition cond = from(date(2020, Calendar.FEBRUARY, 28, 0, 0, 0, 0),
                                 date(2020, Calendar.FEBRUARY, 29, 23, 59, 59, 999),
                                 true, XSchema.DATE);

      assertFalse(cond.isUpperInclusive());
      assertEquals(new java.sql.Date(date(2020, Calendar.MARCH, 1, 0, 0, 0, 0).getTime()),
                   cond.getMaxes()[0]);
      assertTrue(cond.getMaxes()[0] instanceof java.sql.Date);
   }

   @Test
   void exclusiveMaxIsKept() {
      java.util.Date max = date(2020, Calendar.MARCH, 1, 0, 0, 0, 0);
      RangeCondition cond = from(date(2020, Calendar.FEBRUARY, 29, 0, 0, 0, 0), max, false,
                                 XSchema.DATE);

      assertFalse(cond.isUpperInclusive());
      assertEquals(new java.sql.Date(max.getTime()), cond.getMaxes()[0]);
   }

   @Test
   void timestampColumnKeepsInclusiveBound() {
      java.util.Date max = date(2020, Calendar.FEBRUARY, 29, 23, 59, 59, 999);
      RangeCondition cond = from(date(2020, Calendar.FEBRUARY, 28, 0, 0, 0, 0), max, true,
                                 XSchema.TIME_INSTANT);

      assertTrue(cond.isUpperInclusive());
      assertEquals(max, cond.getMaxes()[0]);
   }

   private static RangeCondition from(java.util.Date min, java.util.Date max, boolean inclusive,
                                      String type)
   {
      TimeSliderVSAssembly assembly = mock(TimeSliderVSAssembly.class);
      AttributeRef ref = new AttributeRef(null, "DT");
      ref.setDataType(type);
      when(assembly.getSplitSelectedMinValues()).thenReturn(new Object[] { min });
      when(assembly.getSplitSelectedMaxValues()).thenReturn(new Object[] { max });
      when(assembly.isUpperInclusive()).thenReturn(inclusive);
      when(assembly.getName()).thenReturn("Slider1");
      return RangeCondition.from(assembly, new DataRef[] { ref });
   }

   private static java.util.Date date(int y, int m, int d, int h, int mi, int s, int ms) {
      Calendar c = Calendar.getInstance();
      c.clear();
      c.set(y, m, d, h, mi, s);
      c.set(Calendar.MILLISECOND, ms);
      return c.getTime();
   }
}
