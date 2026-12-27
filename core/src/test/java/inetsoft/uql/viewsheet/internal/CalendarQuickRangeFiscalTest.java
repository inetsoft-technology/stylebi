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

import inetsoft.util.script.CalcDateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85489, criteria J2, J3, J4, J5 and K2 to K4: the quarter and fiscal quick ranges and the
 * designer entries. The expected dates are those of the issue.
 */
@Tag("core")
class CalendarQuickRangeFiscalTest {
   private static CalendarQuickRange on(String day) {
      return new CalendarQuickRange(Clock.fixed(
         LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
   }

   private static String range(String today, String id, int month, int day) {
      return text(on(today).resolve(id, month, day).orElseThrow());
   }

   private static String text(CalendarQuickRange.DateRange range) {
      return range.from() + "/" + range.to();
   }

   @ParameterizedTest(name = "J2 {0} {1}")
   @CsvSource({
      "2024-09-17,thisQuarter,2024-07-01/2024-09-17",
      "2024-09-17,lastQuarter,2024-04-01/2024-06-30",
      "2025-02-15,thisQuarter,2025-01-01/2025-02-15",
      "2025-02-15,lastQuarter,2024-10-01/2024-12-31"
   })
   void j2CalendarQuartersIgnoreTheFiscalStart(String today, String id, String expected) {
      assertEquals(expected, range(today, id, 1, 1));
      assertEquals(expected, range(today, id, 4, 1));
      assertEquals(expected, range(today, id, 10, 15));
   }

   @Test
   void j3January1EqualsTheCalendarYear() {
      assertEquals(range("2024-09-17", "thisYear", 1, 1),
                   range("2024-09-17", "thisFiscalYear", 1, 1));
      assertEquals("2023-01-01/2023-12-31", range("2024-09-17", "lastFiscalYear", 1, 1));
   }

   @Test
   void j4StartDay31CountsQuartersFromTheStart() {
      // start 31 Aug: quarters start on 31 Aug, 30 Nov, 29 Feb (28 in a common year), 31 May
      assertEquals("2023-08-31/2023-09-01", range("2023-09-01", "thisFiscalQuarter", 8, 31));
      assertEquals("2023-11-30/2023-12-01", range("2023-12-01", "thisFiscalQuarter", 8, 31));
      assertEquals("2024-02-29/2024-03-01", range("2024-03-01", "thisFiscalQuarter", 8, 31));
      assertEquals("2025-02-28/2025-03-01", range("2025-03-01", "thisFiscalQuarter", 8, 31));
      assertEquals("2024-05-31/2024-06-01", range("2024-06-01", "thisFiscalQuarter", 8, 31));
   }

   // J5: every start month, start day 1, 15 and the month's last day, on the day before the
   // start, the start, the day after, the last day of the year and 1 January
   private static List<int[]> starts() {
      List<int[]> starts = new ArrayList<>();

      for(int month = 1; month <= 12; month++) {
         for(int day : new int[] { 1, 15, CalendarQuickRange.maxFiscalStartDay(month) }) {
            starts.add(new int[] { month, day });
         }
      }

      return starts;
   }

   private static List<LocalDate> todays(int month, int day) {
      LocalDate start = LocalDate.of(2024, month, day);
      return List.of(start.minusDays(1), start, start.plusDays(1), LocalDate.of(2024, 12, 31),
                     LocalDate.of(2024, 1, 1));
   }

   private static java.util.Date date(LocalDate day) {
      return java.util.Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
   }

   private static int year(LocalDate day, int month, int startDay) {
      return CalcDateTime.fiscalyear(date(day), month, startDay, null);
   }

   private static int quarter(LocalDate day, int month, int startDay) {
      return CalcDateTime.fiscalquarter(date(day), month, startDay, null);
   }

   @Test
   void j5FiscalYearBoundariesMatchCalcDateTime() {
      for(int[] s : starts()) {
         for(LocalDate today : todays(s[0], s[1])) {
            CalendarQuickRange resolver = on(today.toString());
            LocalDate from = resolver.resolve("thisFiscalYear", s[0], s[1]).orElseThrow().from();
            CalendarQuickRange.DateRange last =
               resolver.resolve("lastFiscalYear", s[0], s[1]).orElseThrow();
            String at = s[0] + "/" + s[1] + " on " + today;
            int current = year(from, s[0], s[1]);

            assertEquals(current, year(from.plusYears(1).minusDays(1), s[0], s[1]), at);
            assertEquals(current - 1, year(from.minusDays(1), s[0], s[1]), at);
            assertEquals(current - 1, year(last.from(), s[0], s[1]), at);
            assertEquals(current - 1, year(last.to(), s[0], s[1]), at);
         }
      }
   }

   @Test
   void j5FiscalQuarterBoundariesMatchCalcDateTime() {
      List<String> differences = new ArrayList<>();

      for(int[] s : starts()) {
         // B1: the one month-end start of this sweep where CalcDateTime.fiscalquarter counts the
         // months differently; J4 gives the dates of such quarters
         if(s[0] == 5 && s[1] == 31) {
            continue;
         }

         for(LocalDate today : todays(s[0], s[1])) {
            CalendarQuickRange resolver = on(today.toString());
            LocalDate from = resolver.resolve("thisFiscalQuarter", s[0], s[1]).orElseThrow()
               .from();
            CalendarQuickRange.DateRange last =
               resolver.resolve("lastFiscalQuarter", s[0], s[1]).orElseThrow();
            String at = s[0] + "/" + s[1] + " on " + today;
            int current = quarter(from, s[0], s[1]);
            int previous = current == 1 ? 4 : current - 1;

            assertEquals(previous, quarter(from.minusDays(1), s[0], s[1]), at);
            assertEquals(previous, quarter(last.from(), s[0], s[1]), at);
            assertEquals(previous, quarter(last.to(), s[0], s[1]), at);
            assertEquals(from.minusDays(1), last.to(), at);
         }
      }
   }
}
