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
package inetsoft.test;

import inetsoft.uql.AbstractCondition;
import inetsoft.uql.Condition;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import inetsoft.util.pojava.datetime.DateTime;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.text.DateFormat;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class DefaultTimeZoneTest {
   @Test
   void sharedDateObjectsFollowTheZoneAndComeBack() {
      TimeZone before = TimeZone.getDefault();
      assertZones(before);
      TimeZone saved = DefaultTimeZone.change("Asia/Kolkata");

      try {
         assertEquals(before, saved);
         assertZones(TimeZone.getTimeZone("Asia/Kolkata"));
      }
      finally {
         DefaultTimeZone.restore(saved);
      }

      assertEquals(before, TimeZone.getDefault());
      assertZones(before);
      assertEquals(before, ReflectionTestUtils.getField(Condition.class, "ZONE"));
   }

   private static void assertZones(TimeZone zone) {
      assertEquals(LocalDateTime.of(2026, 3, 10, 8, 0).atZone(zone.toZoneId()).toInstant().toEpochMilli(),
                   DateTime.parse("2026-03-10T08:00:00").toMillis());

      for(ThreadLocal<DateFormat> format : List.of(
         CoreTool.yearFmt, CoreTool.monthFmt, CoreTool.dayFmt, CoreTool.dateFmt,
         CoreTool.timeFmt_old, CoreTool.timeInstantFmt_old, CoreTool.timeFmt,
         CoreTool.timeInstantFmt, allDateFmt()))
      {
         assertEquals(zone, format.get().getTimeZone());
      }

      assertEquals(zone, CoreTool.calendar.get().getTimeZone());
      assertEquals(zone, CoreTool.calendar2.get().getTimeZone());
      assertEquals(zone, Tool.getTimestampWithMillisFormat().getTimeZone());
   }

   @SuppressWarnings("unchecked")
   private static ThreadLocal<DateFormat> allDateFmt() {
      return (ThreadLocal<DateFormat>)
         ReflectionTestUtils.getField(AbstractCondition.class, "allDateFmt");
   }
}
