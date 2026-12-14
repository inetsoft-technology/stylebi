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
package inetsoft.graph.element;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("core")
class GanttWorkCalendarTest {
   private static LocalDate d(String s) {
      return LocalDate.parse(s);
   }

   @Test
   void weekendAdjustsToNextMonday() {
      assertEquals(d("2027-01-04"), GanttWorkCalendar.adjust(d("2027-01-02")));
      assertEquals(d("2027-01-04"), GanttWorkCalendar.adjust(d("2027-01-03")));
      assertEquals(d("2027-01-01"), GanttWorkCalendar.adjust(d("2027-01-01")));
   }

   @Test
   void addWorkingDaysSkipsWeekends() {
      assertEquals(d("2026-12-28"), GanttWorkCalendar.addWorkingDays(d("2026-12-24"), 2));
      assertEquals(d("2027-01-04"), GanttWorkCalendar.addWorkingDays(d("2027-01-01"), 1));
      assertEquals(d("2027-01-01"), GanttWorkCalendar.addWorkingDays(d("2027-01-04"), -1));
      assertEquals(d("2027-01-04"), GanttWorkCalendar.addWorkingDays(d("2027-01-02"), 0));
   }

   @Test
   void workingDaysBetweenCountsSteps() {
      assertEquals(3, GanttWorkCalendar.workingDaysBetween(d("2026-12-30"), d("2027-01-04")));
      assertEquals(4, GanttWorkCalendar.workingDaysBetween(d("2027-01-06"), d("2027-01-12")));
      assertEquals(-4, GanttWorkCalendar.workingDaysBetween(d("2027-01-12"), d("2027-01-06")));
      assertEquals(0, GanttWorkCalendar.workingDaysBetween(d("2027-01-02"), d("2027-01-04")));
   }
}
