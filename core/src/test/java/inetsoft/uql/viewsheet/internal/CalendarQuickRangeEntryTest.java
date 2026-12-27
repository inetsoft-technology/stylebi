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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.*;

import static inetsoft.uql.viewsheet.internal.CalendarQuickRangeEntry.Bound.fixed;
import static inetsoft.uql.viewsheet.internal.CalendarQuickRangeEntry.Bound.relative;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85489, criteria K1 to K4: the designer quick ranges. The expected dates are those of the
 * issue.
 */
@Tag("core")
class CalendarQuickRangeEntryTest {
   private static String resolve(String anchor, int offset, String unit, String today, int month) {
      CalendarQuickRangeEntry.Bound bound = relative(anchor, offset, unit);
      assertNull(bound.problem());
      return bound.resolve(LocalDate.parse(today), month, 1, () -> DayOfWeek.SUNDAY).toString();
   }

   @ParameterizedTest(name = "K2a {0} {1} {2} on {3}")
   @CsvSource({
      "startOfMonth,-1,month,2024-09-17,2024-08-01",
      "endOfQuarter,0,day,2024-09-17,2024-09-30",
      "endOfMonth,-3,month,2024-09-17,2024-06-30",
      "startOfWeek,0,day,2024-09-17,2024-09-15",
      "startOfWeek,1,week,2024-09-17,2024-09-22",
      "endOfMonth,-1,month,2024-09-17,2024-08-31",
      "today,-1,month,2024-10-31,2024-09-30",
      "today,1,year,2024-02-29,2025-02-28"
   })
   void k2aExamples(String anchor, int offset, String unit, String today, String expected) {
      assertEquals(expected, resolve(anchor, offset, unit, today, 1));
   }

   @ParameterizedTest(name = "K2b {0} {1} {2}")
   @CsvSource({
      "startOfFiscalYear,0,day,2024-04-01",
      "endOfFiscalYear,0,day,2025-03-31",
      "startOfFiscalYear,-1,year,2023-04-01",
      "startOfFiscalQuarter,0,day,2024-07-01",
      "endOfFiscalQuarter,0,day,2024-09-30",
      "startOfFiscalQuarter,1,quarter,2024-10-01"
   })
   void k2bAprilFiscalYear(String anchor, int offset, String unit, String expected) {
      assertEquals(expected, resolve(anchor, offset, unit, "2024-09-17", 4));
   }

   @Test
   void k2dWeekAnchorTakesDayAndWeekOffsetsOnly() {
      for(String unit : new String[] { "month", "quarter", "year" }) {
         assertNotNull(relative("startOfWeek", 1, unit).problem(), unit);
         assertNotNull(relative("endOfWeek", 1, unit).problem(), unit);
      }

      assertNotNull(relative("noSuchAnchor", 0, "day").problem());
      assertNotNull(relative("today", 0, "fortnight").problem());
   }

   private static CalendarQuickRangeEntry entry(String label) {
      return new CalendarQuickRangeEntry(label, relative("today", -90, "day"),
                                         relative("today", -1, "day"));
   }

   @Test
   void k1Last90Days() {
      CalendarQuickRange.DateRange range = entry("Last 90 days")
         .resolve(LocalDate.parse("2024-09-17"), 1, 1, () -> DayOfWeek.SUNDAY);
      assertEquals("2024-06-19", range.from().toString());
      assertEquals("2024-09-16", range.to().toString());
      assertTrue(entry("x").isLive());
      assertFalse(new CalendarQuickRangeEntry("x", fixed(range.from()), fixed(range.to()))
                     .isLive());
   }

   @Test
   void k4aLabels() {
      assertEquals("Enter a label.",
                   CalendarQuickRangeEntry.labelProblem("  ", List.of(), null));
      assertEquals("A quick range with this label already exists.",
                   CalendarQuickRangeEntry.labelProblem(" fy23 ", List.of("FY23"), null));
      assertEquals("The label cannot be the name of a built-in quick range.",
                   CalendarQuickRangeEntry.labelProblem("all time", List.of(), null));
      assertEquals("The label cannot be the name of a built-in quick range.",
                   CalendarQuickRangeEntry.labelProblem("Heute", List.of(),
                      english -> "Today".equals(english) ? "Heute" : english));
      assertNotNull(CalendarQuickRangeEntry.labelProblem("x".repeat(41), List.of(), null));
      assertNull(CalendarQuickRangeEntry.labelProblem("x".repeat(40), List.of(), null));
   }

   @Test
   void k4dBadEntriesAreIgnored() {
      CalendarQuickRangeEntry unknown = new CalendarQuickRangeEntry(
         "bad", relative("sometime", 0, "day"), relative("today", 0, "day"));
      List<CalendarQuickRangeEntry> usable = CalendarQuickRangeEntry.usable(
         Arrays.asList(entry(" A "), unknown, entry("a"), entry("Today")), null);
      assertEquals(List.of("A"), usable.stream().map(CalendarQuickRangeEntry::label).toList());
   }

   @Test
   void k4jMapRoundTrip() {
      CalendarQuickRangeEntry mixed = new CalendarQuickRangeEntry(
         "FY", fixed(LocalDate.parse("2024-09-01")), relative("endOfMonth", -1, "month"));
      assertEquals(mixed, CalendarQuickRangeEntry.fromMap(mixed.toMap()));
      assertEquals("2024-09-01", ((Map<?, ?>) mixed.toMap().get("from")).get("date"));
   }
}
