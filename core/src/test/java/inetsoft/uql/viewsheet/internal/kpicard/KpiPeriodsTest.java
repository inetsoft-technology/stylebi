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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Comparison;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Period;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.ThisPeriod;
import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The dates of a KPI card, against dates worked out by hand. Days in the tables are included.
 */
@Tag("core")
class KpiPeriodsTest {
   // unit, newest date, this, other with like with like, other without
   @ParameterizedTest
   @CsvSource({
      "MONTH, 2024-06-30, 2024-06-01 2024-06-30, 2024-05-01 2024-05-31, 2024-05-01 2024-05-31",
      "MONTH, 2024-06-10, 2024-06-01 2024-06-30, 2024-05-01 2024-05-10, 2024-05-01 2024-05-31",
      "MONTH, 2024-06-29, 2024-06-01 2024-06-30, 2024-05-01 2024-05-29, 2024-05-01 2024-05-31",
      // a finished month is compared with a whole one
      "MONTH, 2024-04-30, 2024-04-01 2024-04-30, 2024-03-01 2024-03-31, 2024-03-01 2024-03-31",
      "MONTH, 2024-03-31, 2024-03-01 2024-03-31, 2024-02-01 2024-02-29, 2024-02-01 2024-02-29",
      "MONTH, 2024-03-30, 2024-03-01 2024-03-31, 2024-02-01 2024-02-29, 2024-02-01 2024-02-29",
      "MONTH, 2023-03-29, 2023-03-01 2023-03-31, 2023-02-01 2023-02-28, 2023-02-01 2023-02-28",
      "MONTH, 2024-02-29, 2024-02-01 2024-02-29, 2024-01-01 2024-01-31, 2024-01-01 2024-01-31",
      "MONTH, 2024-02-28, 2024-02-01 2024-02-29, 2024-01-01 2024-01-28, 2024-01-01 2024-01-31",
      "MONTH, 2023-02-28, 2023-02-01 2023-02-28, 2023-01-01 2023-01-31, 2023-01-01 2023-01-31",
      "MONTH, 2024-01-15, 2024-01-01 2024-01-31, 2023-12-01 2023-12-15, 2023-12-01 2023-12-31",
      "MONTH, 2024-05-01, 2024-05-01 2024-05-31, 2024-04-01 2024-04-01, 2024-04-01 2024-04-30",
      "WEEK, 2024-06-12, 2024-06-09 2024-06-15, 2024-06-02 2024-06-05, 2024-06-02 2024-06-08",
      "WEEK, 2024-06-15, 2024-06-09 2024-06-15, 2024-06-02 2024-06-08, 2024-06-02 2024-06-08",
      "WEEK, 2024-06-09, 2024-06-09 2024-06-15, 2024-06-02 2024-06-02, 2024-06-02 2024-06-08",
      "WEEK, 2025-01-01, 2024-12-29 2025-01-04, 2024-12-22 2024-12-25, 2024-12-22 2024-12-28",
      "QUARTER, 2024-05-15, 2024-04-01 2024-06-30, 2024-01-01 2024-02-15, 2024-01-01 2024-03-31",
      "QUARTER, 2024-05-31, 2024-04-01 2024-06-30, 2024-01-01 2024-02-29, 2024-01-01 2024-03-31",
      "QUARTER, 2024-06-29, 2024-04-01 2024-06-30, 2024-01-01 2024-03-29, 2024-01-01 2024-03-31",
      "QUARTER, 2024-06-30, 2024-04-01 2024-06-30, 2024-01-01 2024-03-31, 2024-01-01 2024-03-31",
      "QUARTER, 2024-03-30, 2024-01-01 2024-03-31, 2023-10-01 2023-12-30, 2023-10-01 2023-12-31",
      "QUARTER, 2023-05-30, 2023-04-01 2023-06-30, 2023-01-01 2023-02-28, 2023-01-01 2023-03-31",
      "YEAR, 2024-06-10, 2024-01-01 2024-12-31, 2023-01-01 2023-06-10, 2023-01-01 2023-12-31",
      "YEAR, 2024-02-29, 2024-01-01 2024-12-31, 2023-01-01 2023-02-28, 2023-01-01 2023-12-31",
      // the end of a month goes back to the end of a month
      "YEAR, 2025-02-28, 2025-01-01 2025-12-31, 2024-01-01 2024-02-29, 2024-01-01 2024-12-31",
      "QUARTER, 2024-04-30, 2024-04-01 2024-06-30, 2024-01-01 2024-01-31, 2024-01-01 2024-03-31",
      "QUARTER, 2025-02-28, 2025-01-01 2025-03-31, 2024-10-01 2024-11-30, 2024-10-01 2024-12-31",
      // not the end of February in a leap year
      "QUARTER, 2024-02-28, 2024-01-01 2024-03-31, 2023-10-01 2023-11-28, 2023-10-01 2023-12-31",
      "YEAR, 2024-12-30, 2024-01-01 2024-12-31, 2023-01-01 2023-12-30, 2023-01-01 2023-12-31",
      "YEAR, 2024-12-31, 2024-01-01 2024-12-31, 2023-01-01 2023-12-31, 2023-01-01 2023-12-31",
      "DAY, 2024-06-10, 2024-06-10 2024-06-10, 2024-06-09 2024-06-09, 2024-06-09 2024-06-09",
      "DAY, 2024-03-01, 2024-03-01 2024-03-01, 2024-02-29 2024-02-29, 2024-02-29 2024-02-29",
      "DAY, 2024-01-01, 2024-01-01 2024-01-01, 2023-12-31 2023-12-31, 2023-12-31 2023-12-31",
   })
   void previousUnitWithoutFilter(Period unit, String newest, String current, String like,
                                  String whole)
   {
      noFilter(Comparison.PREVIOUS_PERIOD, unit, newest, current, like, whole, Label.UNIT);
   }

   @ParameterizedTest
   @CsvSource({
      "MONTH, 2024-06-30, 2024-06-01 2024-06-30, 2023-06-01 2023-06-30, 2023-06-01 2023-06-30",
      "MONTH, 2024-06-10, 2024-06-01 2024-06-30, 2023-06-01 2023-06-10, 2023-06-01 2023-06-30",
      "MONTH, 2024-02-29, 2024-02-01 2024-02-29, 2023-02-01 2023-02-28, 2023-02-01 2023-02-28",
      "MONTH, 2024-02-28, 2024-02-01 2024-02-29, 2023-02-01 2023-02-28, 2023-02-01 2023-02-28",
      "MONTH, 2025-02-28, 2025-02-01 2025-02-28, 2024-02-01 2024-02-29, 2024-02-01 2024-02-29",
      "QUARTER, 2024-05-15, 2024-04-01 2024-06-30, 2023-04-01 2023-05-15, 2023-04-01 2023-06-30",
      "QUARTER, 2025-02-28, 2025-01-01 2025-03-31, 2024-01-01 2024-02-29, 2024-01-01 2024-03-31",
      "YEAR, 2024-06-10, 2024-01-01 2024-12-31, 2023-01-01 2023-06-10, 2023-01-01 2023-12-31",
      "DAY, 2024-06-10, 2024-06-10 2024-06-10, 2023-06-10 2023-06-10, 2023-06-10 2023-06-10",
      "DAY, 2024-02-29, 2024-02-29 2024-02-29, 2023-02-28 2023-02-28, 2023-02-28 2023-02-28",
      // a week keeps its dates, not its weekdays
      "WEEK, 2024-06-12, 2024-06-09 2024-06-15, 2023-06-09 2023-06-12, 2023-06-09 2023-06-15",
   })
   void lastYearWithoutFilter(Period unit, String newest, String current, String like, String whole) {
      noFilter(Comparison.LAST_YEAR, unit, newest, current, like, whole, Label.YEAR_UNIT);
   }

   private static void noFilter(Comparison comparison, Period unit, String newest, String current,
                                String like, String whole, Label label)
   {
      // a time of day in the data changes nothing
      for(String time : new String[] { "T00:00", "T14:30", "T23:59:59" }) {
         LocalDateTime date = LocalDateTime.parse(newest + time);
         Result result = KpiPeriods.of(settings(comparison, unit, true), null, date, date);
         assertEquals(span(current), result.current());
         assertEquals(span(like), result.other(), "newest " + date);
         assertEquals(!like.equals(whole), result.cut());
         assertEquals(label, result.label());

         result = KpiPeriods.of(settings(comparison, unit, false), null, date, date);
         assertEquals(span(current), result.current());
         assertEquals(span(whole), result.other());
         assertFalse(result.cut());
      }
   }

   @ParameterizedTest
   @CsvSource({
      "2024-06-12, 2024-06-10 2024-06-16, 2024-06-03 2024-06-05",
      "2024-06-09, 2024-06-03 2024-06-09, 2024-05-27 2024-06-02",
   })
   void weeksBeginAsConfigured(String newest, String current, String other) {
      Settings settings = new Settings(Comparison.PREVIOUS_PERIOD, Period.WEEK, 0, ThisPeriod.FOLLOW, true,
                                       DayOfWeek.MONDAY);
      Result result = KpiPeriods.of(settings, null, day(newest), day(newest));
      assertEquals(span(current), result.current());
      assertEquals(span(other), result.other());
   }

   // the filter, then the period compared with for month, quarter, year, last year, week, day.
   // Each ends with r if the text says "previous period"
   @ParameterizedTest
   @CsvSource({
      "2024-06-01 2024-06-30, 2024-05-01 2024-05-31, 2024-03-01 2024-03-31, " +
         "2023-06-01 2023-06-30, 2023-06-01 2023-06-30, 2024-05-01 2024-05-31 r, " +
         "2024-05-01 2024-05-31 r",
      "2024-06-10 2024-06-20, 2024-05-10 2024-05-20, 2024-03-10 2024-03-20, " +
         "2023-06-10 2023-06-20, 2023-06-10 2023-06-20, 2024-05-30 2024-06-09 r, " +
         "2024-05-30 2024-06-09 r",
      "2024-04-01 2024-06-30, 2024-01-01 2024-03-31 r, 2024-01-01 2024-03-31, " +
         "2023-04-01 2023-06-30, 2023-04-01 2023-06-30 r, 2024-01-01 2024-03-31 r, " +
         "2024-01-01 2024-03-31 r",
      "2024-01-01 2024-06-10, 2023-07-23 2023-12-31 r, 2023-07-23 2023-12-31 r, " +
         "2023-01-01 2023-06-10, 2023-01-01 2023-06-10 r, 2023-07-23 2023-12-31 r, " +
         "2023-07-23 2023-12-31 r",
      "2024-03-31 2024-03-31, 2024-02-29 2024-02-29, 2023-12-31 2023-12-31, " +
         "2023-03-31 2023-03-31, 2023-03-31 2023-03-31, 2024-03-24 2024-03-24, " +
         "2024-03-30 2024-03-30",
      "2024-02-29 2024-02-29, 2024-01-29 2024-01-29, 2023-11-29 2023-11-29, " +
         "2023-02-28 2023-02-28, 2023-02-28 2023-02-28, 2024-02-22 2024-02-22, " +
         "2024-02-28 2024-02-28",
      "2024-04-01 2024-04-30, 2024-03-01 2024-03-31, 2024-01-01 2024-01-31, " +
         "2023-04-01 2023-04-30, 2023-04-01 2023-04-30, 2024-03-01 2024-03-31 r, " +
         "2024-03-01 2024-03-31 r",
      "2024-02-01 2024-02-29, 2024-01-01 2024-01-31, 2023-11-01 2023-11-30, " +
         "2023-02-01 2023-02-28, 2023-02-01 2023-02-28, 2024-01-01 2024-01-31 r, " +
         "2024-01-01 2024-01-31 r",
      "2025-02-01 2025-02-28, 2025-01-01 2025-01-31, 2024-11-01 2024-11-30, " +
         "2024-02-01 2024-02-29, 2024-02-01 2024-02-29, 2025-01-01 2025-01-31 r, " +
         "2025-01-01 2025-01-31 r",
      "2024-03-30 2024-03-31, 2024-02-29 2024-02-29, 2023-12-30 2023-12-31, " +
         "2023-03-30 2023-03-31, 2023-03-30 2023-03-31, 2024-03-23 2024-03-24, " +
         "2024-03-28 2024-03-29 r",
      "2024-06-15 2024-06-30, 2024-05-15 2024-05-30, 2024-03-15 2024-03-30, " +
         "2023-06-15 2023-06-30, 2023-06-15 2023-06-30, 2024-05-30 2024-06-14 r, " +
         "2024-05-30 2024-06-14 r",
      // not longer than a month, over the border of one
      "2023-12-20 2024-01-10, 2023-11-20 2023-12-10, 2023-09-20 2023-10-10, " +
         "2022-12-20 2023-01-10, 2022-12-20 2023-01-10, 2023-11-28 2023-12-19 r, " +
         "2023-11-28 2023-12-19 r",
      "2024-05-15 2024-06-14, 2024-04-15 2024-05-14, 2024-02-15 2024-03-14, " +
         "2023-05-15 2023-06-14, 2023-05-15 2023-06-14, 2024-04-14 2024-05-14 r, " +
         "2024-04-14 2024-05-14 r",
      // one day longer than a month
      "2024-05-15 2024-06-15, 2024-04-13 2024-05-14 r, 2024-02-15 2024-03-15, " +
         "2023-05-15 2023-06-15, 2023-05-15 2023-06-15 r, 2024-04-13 2024-05-14 r, " +
         "2024-04-13 2024-05-14 r",
      "2024-01-01 2024-12-31, 2023-01-01 2023-12-31 r, 2023-01-01 2023-12-31 r, " +
         "2023-01-01 2023-12-31, 2023-01-01 2023-12-31 r, 2023-01-01 2023-12-31 r, " +
         "2023-01-01 2023-12-31 r",
      "2023-10-01 2024-02-29, 2023-05-01 2023-09-30 r, 2023-05-01 2023-09-30 r, " +
         "2022-10-01 2023-02-28, 2022-10-01 2023-02-28 r, 2023-05-01 2023-09-30 r, " +
         "2023-05-01 2023-09-30 r",
      // last year overlaps the filtered range
      "2023-01-01 2024-12-31, 2021-01-01 2022-12-31 r, 2021-01-01 2022-12-31 r, " +
         "2021-01-01 2022-12-31 r, 2022-01-01 2023-12-31 r, 2021-01-01 2022-12-31 r, " +
         "2021-01-01 2022-12-31 r",
      "2024-06-09 2024-06-15, 2024-05-09 2024-05-15, 2024-03-09 2024-03-15, " +
         "2023-06-09 2023-06-15, 2023-06-09 2023-06-15, 2024-06-02 2024-06-08, " +
         "2024-06-02 2024-06-08 r",
      "2024-06-02 2024-06-15, 2024-05-02 2024-05-15, 2024-03-02 2024-03-15, " +
         "2023-06-02 2023-06-15, 2023-06-02 2023-06-15, 2024-05-19 2024-06-01 r, " +
         "2024-05-19 2024-06-01 r",
      "2024-06-25 2024-06-30, 2024-05-25 2024-05-30, 2024-03-25 2024-03-30, " +
         "2023-06-25 2023-06-30, 2023-06-25 2023-06-30, 2024-06-18 2024-06-23, " +
         "2024-06-19 2024-06-24 r",
   })
   void filteredDates(String filter, String month, String quarter, String year, String lastYear,
                      String week, String day)
   {
      Period[] units = { Period.MONTH, Period.QUARTER, Period.YEAR, Period.MONTH, Period.WEEK, Period.DAY };
      String[] others = { month, quarter, year, lastYear, week, day };

      for(int i = 0; i < units.length; i++) {
         Comparison comparison = i == 3 ? Comparison.LAST_YEAR : Comparison.PREVIOUS_PERIOD;

         for(boolean like : new boolean[] { true, false }) {
            Result result = KpiPeriods.of(settings(comparison, units[i], like), span(filter), null,
                                          day("2025-12-31"));
            boolean longer = others[i].endsWith(" r");
            assertEquals(span(filter), result.current());
            assertEquals(span(others[i].replace(" r", "")), result.other(), comparison + " " + units[i]);
            assertFalse(result.cut());
            assertEquals(i == 3 ? longer ? Label.YEAR_RANGE : Label.YEAR_UNIT :
                            longer ? Label.RANGE : Label.UNIT,
                         result.label(), comparison + " " + units[i]);
         }
      }
   }

   @ParameterizedTest
   @CsvSource({
      "PREVIOUS_PERIOD, MONTH, 2024-06-01 2024-06-30, 2024-06-10, 2024-05-01 2024-05-10",
      "PREVIOUS_PERIOD, MONTH, 2024-06-10 2024-06-20, 2024-06-15, 2024-05-10 2024-05-15",
      "PREVIOUS_PERIOD, MONTH, 2024-06-10 2024-06-20, 2024-06-20, 2024-05-10 2024-05-20",
      "PREVIOUS_PERIOD, MONTH, 2024-04-01 2024-06-30, 2024-05-15, 2024-01-01 2024-02-15",
      "PREVIOUS_PERIOD, QUARTER, 2024-04-01 2024-06-30, 2024-05-15, 2024-01-01 2024-02-15",
      "PREVIOUS_PERIOD, MONTH, 2024-01-01 2024-06-10, 2024-05-01, 2023-07-23 2023-11-21",
      "LAST_YEAR, MONTH, 2024-06-01 2024-06-30, 2024-06-10, 2023-06-01 2023-06-10",
      "PREVIOUS_PERIOD, MONTH, 2023-12-20 2024-01-10, 2023-12-31, 2023-11-20 2023-11-30",
      "PREVIOUS_PERIOD, MONTH, 2024-05-15 2024-06-14, 2024-05-31, 2024-04-15 2024-04-30",
      // whole months, by months and last year; 162 days go back by days
      "PREVIOUS_PERIOD, MONTH, 2024-04-01 2024-06-30, 2024-04-30, 2024-01-01 2024-01-31",
      "LAST_YEAR, MONTH, 2025-01-01 2025-03-31, 2025-02-28, 2024-01-01 2024-02-29",
      "PREVIOUS_PERIOD, MONTH, 2024-01-01 2024-06-10, 2024-04-30, 2023-07-23 2023-11-20",
   })
   void unfinishedFilteredDates(Comparison comparison, Period unit, String filter, String newest,
                                String other)
   {
      Result result = KpiPeriods.of(settings(comparison, unit, true), span(filter), null,
                                    day(newest).plusHours(9));
      assertEquals(span(filter), result.current());
      assertEquals(span(other), result.other());
      assertEquals(!newest.equals("2024-06-20"), result.cut());

      // not asked for
      assertFalse(KpiPeriods.of(settings(comparison, unit, true), span(filter), null, null).cut());
   }

   @Test
   void periodThatHasNotBegun() {
      Settings settings = settings(Comparison.PREVIOUS_PERIOD, Period.MONTH, true);
      Result result = KpiPeriods.of(settings, span("2024-07-01 2024-07-31"), null, day("2024-06-10"));
      assertEquals(span("2024-07-01 2024-07-31"), result.current());
      assertNull(result.other());
   }

   @Test
   void withoutAnchorNothingIsKnown() {
      assertNull(KpiPeriods.of(settings(Comparison.PREVIOUS_PERIOD, Period.MONTH, true), null, null, null));
      assertNull(KpiPeriods.of(settings(Comparison.LAST_N, Period.DAY, true), null, null, null));
   }

   // rule, unit, date, newest date, this, other
   @ParameterizedTest
   @CsvSource({
      "DATE, MONTH, 2024-05-15T00:00, 2024-06-30T23:30, 2024-05-01 2024-05-31, 2024-04-01 2024-04-30",
      // cut at the newest date, not at the date set
      "DATE, MONTH, 2024-06-03T00:00, 2024-06-05T10:00, 2024-06-01 2024-06-30, 2024-05-01 2024-05-05",
      "DATE, QUARTER, 2024-05-15T00:00, 2025-12-31T00:00, 2024-04-01 2024-06-30, 2024-01-01 2024-03-31",
      "DATE, YEAR, 2024-05-15T00:00, 2025-12-31T00:00, 2024-01-01 2024-12-31, 2023-01-01 2023-12-31",
      "DATE, WEEK, 2024-05-15T00:00, 2025-12-31T00:00, 2024-05-12 2024-05-18, 2024-05-05 2024-05-11",
      "DATE, DAY, 2024-05-15T00:00, 2025-12-31T00:00, 2024-05-15 2024-05-15, 2024-05-14 2024-05-14",
      "DATE, DAY, 2024-05-15T00:00, 2024-05-15T09:00, 2024-05-15 2024-05-15, 2024-05-14 2024-05-14",
   })
   void aSetDate(ThisPeriod rule, Period unit, String date, String newest, String current,
                        String other)
   {
      Settings settings = new Settings(Comparison.PREVIOUS_PERIOD, unit, 0, rule, true,
                                       DayOfWeek.SUNDAY);

      // both ignore the date filter
      for(DateSpan filter : new DateSpan[] { null, span("2024-01-01 2024-01-31") }) {
         Result result = KpiPeriods.of(settings, filter, LocalDateTime.parse(date),
                                       LocalDateTime.parse(newest));
         assertEquals(span(current), result.current());
         assertEquals(span(current), result.whole());
         assertEquals(span(other), result.other());
      }
   }

   @Test
   void onlyTheClockCutsADay() {
      LocalDateTime now = LocalDateTime.parse("2024-03-01T09:30");
      Settings today = new Settings(Comparison.PREVIOUS_PERIOD, Period.DAY, 0, ThisPeriod.TODAY, true,
                                    DayOfWeek.SUNDAY);
      Result result = KpiPeriods.of(today, null, now, now);
      // also the rest of today counts in the value
      assertEquals(span("2024-03-01 2024-03-01"), result.current());
      assertEquals(result.current(), result.whole());
      assertEquals(new DateSpan(LocalDateTime.parse("2024-02-29T00:00"),
                                LocalDateTime.parse("2024-02-29T09:30")), result.other());
      assertTrue(result.cut());

      Settings lastYear = new Settings(Comparison.LAST_YEAR, Period.DAY, 0, ThisPeriod.TODAY, true,
                                       DayOfWeek.SUNDAY);
      assertEquals(new DateSpan(LocalDateTime.parse("2023-03-01T00:00"),
                                LocalDateTime.parse("2023-03-01T09:30")),
                   KpiPeriods.of(lastYear, null, now, now).other());

      Settings off = new Settings(Comparison.PREVIOUS_PERIOD, Period.DAY, 0, ThisPeriod.TODAY, false,
                                  DayOfWeek.SUNDAY);
      assertEquals(span("2024-02-29 2024-02-29"), KpiPeriods.of(off, null, now, now).other());

      // the day has just begun
      LocalDateTime midnight = LocalDateTime.parse("2024-03-01T00:00");
      assertNull(KpiPeriods.of(today, null, midnight, midnight).other());

      // the newest row of a finished day doesn't cut the day before
      assertEquals(span("2024-02-29 2024-02-29"), KpiPeriods.of(
         settings(Comparison.PREVIOUS_PERIOD, Period.DAY, true), null, now, now).other());
   }

   // comparison, unit, now, the value, its whole unit, other, whole other
   @ParameterizedTest
   @CsvSource({
      "PREVIOUS_PERIOD, MONTH, 2024-06-10T12:00, 2024-06-01 2024-06-10, 2024-06-01 2024-06-30, " +
         "2024-05-01 2024-05-10, 2024-05-01 2024-05-31",
      // the first and the last day of a unit
      "PREVIOUS_PERIOD, MONTH, 2024-06-01T00:00, 2024-06-01 2024-06-01, 2024-06-01 2024-06-30, " +
         "2024-05-01 2024-05-01, 2024-05-01 2024-05-31",
      "PREVIOUS_PERIOD, MONTH, 2024-06-29T23:59, 2024-06-01 2024-06-29, 2024-06-01 2024-06-30, " +
         "2024-05-01 2024-05-29, 2024-05-01 2024-05-31",
      "PREVIOUS_PERIOD, MONTH, 2024-06-30T00:01, 2024-06-01 2024-06-30, 2024-06-01 2024-06-30, " +
         "2024-05-01 2024-05-31, 2024-05-01 2024-05-31",
      // the shorter month before is whole, the value still ends today
      "PREVIOUS_PERIOD, MONTH, 2024-03-30T12:00, 2024-03-01 2024-03-30, 2024-03-01 2024-03-31, " +
         "2024-02-01 2024-02-29, 2024-02-01 2024-02-29",
      "PREVIOUS_PERIOD, MONTH, 2024-02-28T12:00, 2024-02-01 2024-02-28, 2024-02-01 2024-02-29, " +
         "2024-01-01 2024-01-28, 2024-01-01 2024-01-31",
      "PREVIOUS_PERIOD, MONTH, 2024-02-29T12:00, 2024-02-01 2024-02-29, 2024-02-01 2024-02-29, " +
         "2024-01-01 2024-01-31, 2024-01-01 2024-01-31",
      "PREVIOUS_PERIOD, MONTH, 2025-02-28T12:00, 2025-02-01 2025-02-28, 2025-02-01 2025-02-28, " +
         "2025-01-01 2025-01-31, 2025-01-01 2025-01-31",
      "PREVIOUS_PERIOD, WEEK, 2024-06-12T12:00, 2024-06-09 2024-06-12, 2024-06-09 2024-06-15, " +
         "2024-06-02 2024-06-05, 2024-06-02 2024-06-08",
      "PREVIOUS_PERIOD, WEEK, 2024-06-09T12:00, 2024-06-09 2024-06-09, 2024-06-09 2024-06-15, " +
         "2024-06-02 2024-06-02, 2024-06-02 2024-06-08",
      "PREVIOUS_PERIOD, WEEK, 2024-06-15T12:00, 2024-06-09 2024-06-15, 2024-06-09 2024-06-15, " +
         "2024-06-02 2024-06-08, 2024-06-02 2024-06-08",
      "PREVIOUS_PERIOD, WEEK, 2024-12-30T12:00, 2024-12-29 2024-12-30, 2024-12-29 2025-01-04, " +
         "2024-12-22 2024-12-23, 2024-12-22 2024-12-28",
      "PREVIOUS_PERIOD, QUARTER, 2024-04-01T12:00, 2024-04-01 2024-04-01, 2024-04-01 2024-06-30, " +
         "2024-01-01 2024-01-01, 2024-01-01 2024-03-31",
      "PREVIOUS_PERIOD, QUARTER, 2024-04-30T12:00, 2024-04-01 2024-04-30, 2024-04-01 2024-06-30, " +
         "2024-01-01 2024-01-31, 2024-01-01 2024-03-31",
      "PREVIOUS_PERIOD, QUARTER, 2024-05-31T12:00, 2024-04-01 2024-05-31, 2024-04-01 2024-06-30, " +
         "2024-01-01 2024-02-29, 2024-01-01 2024-03-31",
      "PREVIOUS_PERIOD, QUARTER, 2024-06-30T12:00, 2024-04-01 2024-06-30, 2024-04-01 2024-06-30, " +
         "2024-01-01 2024-03-31, 2024-01-01 2024-03-31",
      "PREVIOUS_PERIOD, YEAR, 2024-01-01T12:00, 2024-01-01 2024-01-01, 2024-01-01 2024-12-31, " +
         "2023-01-01 2023-01-01, 2023-01-01 2023-12-31",
      "PREVIOUS_PERIOD, YEAR, 2024-02-29T12:00, 2024-01-01 2024-02-29, 2024-01-01 2024-12-31, " +
         "2023-01-01 2023-02-28, 2023-01-01 2023-12-31",
      "PREVIOUS_PERIOD, YEAR, 2025-02-28T12:00, 2025-01-01 2025-02-28, 2025-01-01 2025-12-31, " +
         "2024-01-01 2024-02-29, 2024-01-01 2024-12-31",
      "PREVIOUS_PERIOD, YEAR, 2024-12-31T12:00, 2024-01-01 2024-12-31, 2024-01-01 2024-12-31, " +
         "2023-01-01 2023-12-31, 2023-01-01 2023-12-31",
      "LAST_YEAR, MONTH, 2024-06-10T12:00, 2024-06-01 2024-06-10, 2024-06-01 2024-06-30, " +
         "2023-06-01 2023-06-10, 2023-06-01 2023-06-30",
      "LAST_YEAR, MONTH, 2024-02-28T12:00, 2024-02-01 2024-02-28, 2024-02-01 2024-02-29, " +
         "2023-02-01 2023-02-28, 2023-02-01 2023-02-28",
      "LAST_YEAR, WEEK, 2024-06-12T12:00, 2024-06-09 2024-06-12, 2024-06-09 2024-06-15, " +
         "2023-06-09 2023-06-12, 2023-06-09 2023-06-15",
      "LAST_YEAR, WEEK, 2024-12-30T12:00, 2024-12-29 2024-12-30, 2024-12-29 2025-01-04, " +
         "2023-12-29 2023-12-30, 2023-12-29 2024-01-04",
      "LAST_YEAR, QUARTER, 2025-02-28T12:00, 2025-01-01 2025-02-28, 2025-01-01 2025-03-31, " +
         "2024-01-01 2024-02-29, 2024-01-01 2024-03-31",
      "LAST_YEAR, YEAR, 2024-06-10T12:00, 2024-01-01 2024-06-10, 2024-01-01 2024-12-31, " +
         "2023-01-01 2023-06-10, 2023-01-01 2023-12-31",
   })
   void todayEndsTheValueToday(Comparison comparison, Period unit, String time, String value,
                               String whole, String other, String wholeOther)
   {
      LocalDateTime now = LocalDateTime.parse(time);
      Label label = comparison == Comparison.LAST_YEAR ? Label.YEAR_UNIT : Label.UNIT;

      // the date filter is ignored
      for(DateSpan filter : new DateSpan[] { null, span("2024-01-01 2024-01-31") }) {
         assertEquals(new Result(span(value), span(whole), span(other), label,
                                 !other.equals(wholeOther)),
                      KpiPeriods.of(today(comparison, unit, true), filter, now, now));
         assertEquals(new Result(span(whole), span(whole), span(wholeOther), label, false),
                      KpiPeriods.of(today(comparison, unit, false), filter, now, now));
      }
   }

   @Test
   void todayAlwaysEndsTheLastUnits() {
      LocalDateTime now = LocalDateTime.parse("2024-06-10T12:00");

      for(boolean like : new boolean[] { true, false }) {
         Settings settings = new Settings(Comparison.LAST_N, Period.MONTH, 3, ThisPeriod.TODAY, like,
                                          DayOfWeek.SUNDAY);
         assertEquals(new Result(span("2024-03-11 2024-06-10"), span("2024-03-11 2024-06-10"),
                                 span("2023-12-11 2024-03-10"), Label.COUNT, false),
                      KpiPeriods.of(settings, null, now, now));
      }
   }

   @ParameterizedTest
   @CsvSource({
      "DAY, 7, 2024-06-10, 2024-06-04 2024-06-10, 2024-05-28 2024-06-03",
      "WEEK, 13, 2024-06-10, 2024-03-12 2024-06-10, 2023-12-12 2024-03-11",
      "MONTH, 3, 2024-05-31, 2024-03-01 2024-05-31, 2023-12-01 2024-02-29",
      "MONTH, 3, 2024-06-10, 2024-03-11 2024-06-10, 2023-12-11 2024-03-10",
      "MONTH, 1, 2024-06-30, 2024-06-01 2024-06-30, 2024-05-01 2024-05-31",
      "MONTH, 12, 2024-02-29, 2023-03-01 2024-02-29, 2022-03-01 2023-02-28",
      "MONTH, 3, 2026-05-30, 2026-02-28 2026-05-30, 2025-11-30 2026-02-27",
      "DAY, 1, 2024-06-10, 2024-06-10 2024-06-10, 2024-06-09 2024-06-09",
      "DAY, 999, 2024-06-10, 2021-09-16 2024-06-10, 2018-12-22 2021-09-15",
   })
   void lastUnits(Period unit, int count, String newest, String current, String other) {
      for(boolean like : new boolean[] { true, false }) {
         for(DayOfWeek start : new DayOfWeek[] { DayOfWeek.SUNDAY, DayOfWeek.MONDAY }) {
            LocalDateTime date = day(newest).plusHours(9);
            Result result = KpiPeriods.of(
               new Settings(Comparison.LAST_N, unit, count, ThisPeriod.FOLLOW, like, start), null, date, date);
            assertEquals(new Result(span(current), span(current), span(other), Label.COUNT, false),
                         result);
         }
      }
   }

   @ParameterizedTest
   @CsvSource({
      "WEEK, 13, 2024-06-01 2024-06-30, 2024-05-01 2024-05-31",
      "WEEK, 13, 2024-06-10 2024-06-20, 2024-05-30 2024-06-09",
      "MONTH, 3, 2024-06-10 2024-06-20, 2024-05-30 2024-06-09",
      "DAY, 7, 2024-04-01 2024-06-30, 2024-01-01 2024-03-31",
   })
   void lastUnitsWithFilter(Period unit, int count, String filter, String other) {
      Settings settings = new Settings(Comparison.LAST_N, unit, count, ThisPeriod.FOLLOW, true,
                                       DayOfWeek.SUNDAY);
      // never cut
      assertEquals(new Result(span(filter), span(filter), span(other), Label.RANGE, false),
                   KpiPeriods.of(settings, span(filter), null, day("2024-06-10")));
   }

   @Test
   void aCountIsAtLeastOne() {
      for(int count : new int[] { 0, -3 }) {
         Result result = KpiPeriods.of(new Settings(Comparison.LAST_N, Period.DAY, count, ThisPeriod.FOLLOW,
            true, DayOfWeek.SUNDAY), null, day("2024-06-10"), null);
         assertEquals(span("2024-06-10 2024-06-10"), result.current());
         assertEquals(span("2024-06-09 2024-06-09"), result.other());
      }
   }

   @Test
   void partsOfADay() {
      DateSpan hours = new DateSpan(LocalDateTime.parse("2024-06-10T08:00"),
                                    LocalDateTime.parse("2024-06-10T17:00"));
      Result result = KpiPeriods.of(settings(Comparison.PREVIOUS_PERIOD, Period.MONTH, true), hours,
                                    null, day("2024-06-10"));
      // the newest date is before the hours
      assertNull(result.other());
      result = KpiPeriods.of(settings(Comparison.PREVIOUS_PERIOD, Period.MONTH, true), hours, null,
                             LocalDateTime.parse("2024-06-10T09:00"));
      assertEquals(new DateSpan(LocalDateTime.parse("2024-05-10T08:00"),
                                LocalDateTime.parse("2024-05-10T17:00")), result.other());
   }

   @ParameterizedTest
   @CsvSource({
      "MONTH, 3, 2024-06-30, 2024-04-01, 2024-05-01, 2024-06-01",
      "MONTH, 3, 2024-01-10, 2023-11-01, 2023-12-01, 2024-01-01",
      "DAY, 3, 2024-03-01, 2024-02-28, 2024-02-29, 2024-03-01",
      "WEEK, 3, 2024-12-31, 2024-12-15, 2024-12-22, 2024-12-29",
      "QUARTER, 3, 2024-05-31, 2023-10-01, 2024-01-01, 2024-04-01",
      "YEAR, 3, 2024-02-29, 2022-01-01, 2023-01-01, 2024-01-01",
   })
   void trendUnits(Period unit, int count, String last, String unit1, String unit2, String unit3) {
      assertEquals(List.of(day(unit1), day(unit2), day(unit3)), KpiPeriods.trendUnits(
         day(last).plusHours(23), unit, count, DayOfWeek.SUNDAY));
   }

   @Test
   void trendHasAtMostAYearOfDays() {
      List<LocalDateTime> units =
         KpiPeriods.trendUnits(day("2024-12-31"), Period.DAY, 999, DayOfWeek.SUNDAY);
      assertEquals(366, units.size());
      assertEquals(day("2024-01-01"), units.get(0));
      assertEquals(1, KpiPeriods.trendUnits(day("2024-12-31"), Period.DAY, 0, DayOfWeek.SUNDAY).size());
      assertEquals(List.of(day("2024-06-03"), day("2024-06-10")), KpiPeriods.trendUnits(
         day("2024-06-16"), Period.WEEK, 2, DayOfWeek.MONDAY));
   }

   @ParameterizedTest
   @CsvSource({
      "2024-06-01 2024-06-30, 2024-05-01 2024-05-10, MONTH",
      "2024-06-10 2024-06-10, 2024-06-09 2024-06-09, DAY",
      "2024-06-09 2024-06-15, 2024-06-02 2024-06-05, WEEK",
      "2024-04-01 2024-06-30, 2024-01-01 2024-02-15, QUARTER",
      "2024-01-01 2024-12-31, 2023-01-01 2023-06-10, YEAR",
      "2024-06-09 2024-06-15, 2023-06-09 2023-06-15, MONTH",
      // a week over the end of the year against last year
      "2024-12-29 2025-01-04, 2023-12-29 2024-01-04, ",
      "2023-01-01 2024-12-31, 2022-01-01 2023-12-31, ",
   })
   void unitThatTellsThePeriodsApart(String current, String other, Period unit) {
      assertEquals(unit, KpiPeriods.separatingUnit(span(current), span(other), DayOfWeek.SUNDAY));
      assertEquals(unit, KpiPeriods.separatingUnit(span(other), span(current), DayOfWeek.SUNDAY));
   }

   private static Settings settings(Comparison comparison, Period unit, boolean like) {
      return new Settings(comparison, unit, 0, ThisPeriod.FOLLOW, like, DayOfWeek.SUNDAY);
   }

   private static Settings today(Comparison comparison, Period unit, boolean like) {
      return new Settings(comparison, unit, 0, ThisPeriod.TODAY, like, DayOfWeek.SUNDAY);
   }

   private static LocalDateTime day(String date) {
      return LocalDate.parse(date).atStartOfDay();
   }

   private static DateSpan span(String days) {
      String[] parts = days.trim().split(" ");
      return DateSpan.ofDays(LocalDate.parse(parts[0]), LocalDate.parse(parts[1]));
   }
}
