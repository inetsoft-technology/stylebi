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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.WorksheetService;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The values of a KPI card on a real sandbox, against sums worked out by hand and a normal text
 * beside it.
 */
@Tag("core")
class KpiCardQueryTest extends KpiCardFixture {
   @AfterEach
   void resetClock() {
      KpiCardVSAQuery.clock = LocalDateTime::now;
   }

   // ------------------------------------------------------------------ periods

   @Test
   void june() throws Exception {
      for(String what : new String[] { "calendar", "slider", "list", "tree" }) {
         sheet();
         levels("orders", DateRangeRef.YEAR_INTERVAL, DateRangeRef.MONTH_INTERVAL);
         TextVSAssembly card = card("Card", "orders", withTrend(months()));
         TextVSAssembly twin = text("Twin", "orders");
         SelectionVSAssembly selection = switch(what) {
            case "slider" -> slider("Date", "orders", TimeInfo.MONTH, col("Odate"));
            case "list" -> list("Date", levelCol(DateRangeRef.MONTH_INTERVAL), "orders");
            case "tree" -> tree("Date", "orders", levelCol(DateRangeRef.YEAR_INTERVAL),
                                levelCol(DateRangeRef.MONTH_INTERVAL));
            default -> calendar("Date", "orders", col("Odate"), "m2024-5");
         };
         open();

         if(selection instanceof TimeSliderVSAssembly slider) {
            slider.setUpperInclusiveValue(true);
         }

         if(!(selection instanceof CalendarVSAssembly)) {
            click(selection, v -> v != null && v.contains("2024-06"));
         }

         KpiCardData data = read(card);
         assertEquals(4, reads, what);
         assertValues(126976, 4032, data);
         assertEquals(plain(JUNE), num(data.value()));
         assertEquals(plain(MAY), num(data.previous()));
         assertEquals(num(box.getData("Twin")), num(data.value()), what);
         assertEquals(122944.0, data.change());
         assertEquals(30.492063, data.percentChange().doubleValue(), 1e-6);
         assertEquals("June 2024", data.period());
         assertEquals("vs previous month", data.compareLabel());
         assertEquals(TO_JUNE, points(data), what);
         assertNull(data.error());
         assertFalse(data.limited());
         assertEquals(num(twin.getValue()), num(card.getValue()));
         assertTrue(info(card).getText().endsWith("vs previous month"), info(card).getText());
         box.dispose();
      }
   }

   /** The newest row decides, and the earlier month ends where an unfinished one does. */
   @Test
   void withoutADateFilter() throws Exception {
      Object[][] cases = {
         // rows until, period, like with like, value, earlier value, text of the period
         { "2024-06-30", Period.MONTH, true, 126976, 4032, "June 2024" },
         { "2024-06-14", Period.MONTH, true, 4096, 192, "June 2024" },
         { "2024-06-14", Period.MONTH, false, 4096, 4032, "June 2024" },
         { "2024-05-20", Period.QUARTER, true, 1008, 6, "Q2 2024" },
         { "2024-03-20", Period.QUARTER, true, 14, 262144, "Q1 2024" },
         { "2024-06-14", Period.YEAR, true, 8190, null, "2024" },
         { "2024-06-15", Period.YEAR, true, 16382, 1, "2024" },
         { "2024-06-14", Period.YEAR, false, 8190, 262145, "2024" },
         { "2024-06-20", Period.WEEK, true, 16384, null, "Jun 16, 2024 \u2013 Jun 22, 2024" },
         { "2024-06-19", Period.WEEK, true, 8192, 4096, "Jun 9, 2024 \u2013 Jun 15, 2024" },
         { "2024-05-01", Period.DAY, true, 64, null, "May 1, 2024" } };

      for(Object[] test : cases) {
         createTable("cut", until((String) test[0]));
         sheet("cut");
         KpiCard settings = months();
         settings.setComparisonUnit((Period) test[1]);
         settings.setLikeWithLike((boolean) test[2]);
         TextVSAssembly card = card("Card", "cut", settings);
         open();
         KpiCardData data = read(card);
         String name = Arrays.toString(test);
         assertEquals(test[3] + " " + test[4], num(data.value()) + " " + num(data.previous()), name);
         assertEquals(test[5], data.period(), name);
         // the newest date also is the newest one past the viewer's filters
         assertEquals(2, reads, name);
         box.dispose();
      }
   }

   /** "This" is the newest filtered date's month, finished or not is the table's newest date. */
   @Test
   void aRegionAndNoDateFilter() throws Exception {
      Object[][] cases = {
         { "2024-06-30", "East", 53248, 576, "June 2024", 4 },
         // the newest day of April is no month's end: up to the 20th of May
         { "2024-05-25", "North", 1280, null, "May 2024", 4 },
         { "2024-06-14", "East", 4096, 64, "June 2024", 4 } };

      for(Object[] test : cases) {
         createTable("cut", until((String) test[0]));
         sheet("cut");
         TextVSAssembly card = card("Card", "cut", withTrend(months()));
         SelectionListVSAssembly region = list("Regions", col("Region"), "cut");
         open();
         click(region, test[1]::equals);
         KpiCardData data = read(card);
         assertEquals(test[2] + " " + test[3], num(data.value()) + " " + num(data.previous()),
                      Arrays.toString(test));
         assertEquals(test[4], data.period());
         assertEquals(test[5], reads);
         assertEquals(12, data.trend().size());
         assertEquals(test[2], points(data).get(11));
         box.dispose();
      }
   }

   @Test
   void filteredDates() throws Exception {
      // like with like off, so that no newest date is read: V 241 to 244, sums by hand
      Object[][] cases = {
         { new String[] { "d2024-5-10", "d2024-5-11", "d2024-5-12", "d2024-5-13", "d2024-5-14",
                          "d2024-5-15", "d2024-5-16", "d2024-5-17", "d2024-5-18", "d2024-5-19",
                          "d2024-5-20" }, Comparison.PREVIOUS_PERIOD, 24576, 896,
           "vs previous month" },
         { new String[] { "m2024-3", "m2024-4", "m2024-5" }, Comparison.PREVIOUS_PERIOD, 131056, 14,
           "vs previous period" },
         { new String[] { "m2024-3", "m2024-4", "m2024-5" }, Comparison.LAST_YEAR, 131056, 1,
           "vs same period last year" },
         { new String[] { "m2024-5" }, Comparison.LAST_YEAR, 126976, 1, "vs same month last year" },
         { new String[] { "y2024" }, Comparison.PREVIOUS_PERIOD, 131070, 262145,
           "vs previous period" },
         { new String[] { "m2024-5" }, Comparison.LAST_N, 126976, 4032, "vs previous period" },
      };

      for(Object[] test : cases) {
         sheet();
         KpiCard settings = months();
         settings.setComparison((Comparison) test[1]);
         settings.setLikeWithLike(false);
         TextVSAssembly card = card("Card", "orders", settings);
         calendar("Cal", "orders", col("Odate"), (String[]) test[0]);
         open();
         KpiCardData data = read(card);
         assertEquals(2, reads);
         assertEquals(test[2] + " " + test[3], num(data.value()) + " " + num(data.previous()),
                      Arrays.deepToString(test));
         assertEquals(test[4], data.compareLabel(), Arrays.deepToString(test));
         box.dispose();
      }
   }

   /** Rows without a measure count: the newest date is that of row S. */
   @Test
   void unfinishedFilteredMonth() throws Exception {
      createTable("cut", until("2024-06-12"));

      for(boolean like : new boolean[] { true, false }) {
         sheet("cut");
         KpiCard settings = withTrend(months());
         settings.setLikeWithLike(like);
         TextVSAssembly card = card("Card", "cut", settings);
         calendar("Cal", "cut", col("Odate"), "m2024-5");
         open();
         KpiCardData data = read(card);
         assertValues(4096, like ? 192 : 4032, data);
         assertEquals(like ? 4 : 3, reads);
         // the trend ends with whole units
         assertEquals(4032, points(data).get(10));
         box.dispose();
      }
   }

   @Test
   void aMonthThatHasNotBegun() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      // a calendar has no dates past the data
      selection("Slider", between(col("Odate"), "2024-07-01", "2024-08-01"));
      open();
      KpiCardData data = read(card);
      assertValues(null, null, data);
      assertNull(data.compareLabel());
      assertNull(data.error());
      assertEquals("July 2024", data.period());
      assertEquals(126976, points(data).get(10));
      assertNull(data.trend().get(11));
   }

   @Test
   void datesWithGapsHaveNoComparison() throws Exception {
      for(boolean comparing : new boolean[] { false, true }) {
         sheet();
         TextVSAssembly card = card("Card", "orders", withTrend(months()));
         CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));

         if(comparing) {
            calendar.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
            calendar.setPeriod(true);
         }

         calendar.setDates(comparing ? new String[] { "m2024-5", "m2024-4" } :
                              new String[] { "m2024-0", "m2024-2" });
         open();
         KpiCardData data = read(card);
         assertValues(comparing ? 131008 : 10, null, data);
         assertNull(data.change());
         assertNull(data.compareLabel());
         assertNull(data.period());
         assertEquals(2, reads);
         assertEquals(comparing ? 126976 : 8, points(data).get(11));
         box.dispose();
      }
   }

   @Test
   void filtersWithoutACommonDate() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      calendar("Cal2", "orders", col("Odate"), "m2024-4");
      open();
      KpiCardData data = read(card);
      assertEquals(KpiCardData.EMPTY, data);
      assertEquals(1, reads);
   }

   /** A slider at one of its ends has no border there. */
   @Test
   void openDates() throws Exception {
      Object[][] cases = {
         // from, to, comparison, value, earlier value, reads, period
         { "2024-06-10", null, Comparison.PREVIOUS_PERIOD, 122880, 1920, 4,
           "Jun 10, 2024 \u2013 Jun 30, 2024" },
         { "2024-06-01", null, Comparison.LAST_N, 126976, 4032, 4, "June 2024" },
         { null, "2024-05-01", Comparison.PREVIOUS_PERIOD, 262207, null, 3,
           "Jun 15, 2023 \u2013 Apr 30, 2024" },
         { null, "2024-07-01", Comparison.LAST_YEAR, 393215, 1, 4, null } };

      for(Object[] test : cases) {
         sheet();
         KpiCard settings = withTrend(months());
         settings.setComparison((Comparison) test[2]);
         TextVSAssembly card = card("Card", "orders", settings);
         ConditionList dates = test[0] != null ? between(col("Odate"), (String) test[0], null) :
            before((String) test[1]);
         selection("Slider", dates);
         open();
         KpiCardData data = read(card);
         String name = Arrays.toString(test);
         assertEquals(test[3] + " " + test[4], num(data.value()) + " " + num(data.previous()), name);
         assertEquals(test[5], reads, name);
         assertEquals(test[6], data.period(), name);
         assertEquals(test[1] == null || test[1].equals("2024-07-01") ? 126976 : 48,
                      points(data).get(11), name);
         box.dispose();
      }
   }

   /** A slider on the date with these conditions. */
   private void selection(String name, ConditionList conditions) {
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, name) {
         @Override
         public ConditionList getConditionList() {
            return conditions;
         }
      };
      SingleTimeInfo info = new SingleTimeInfo();
      info.setDataRef(col("Odate"));
      slider.setTimeInfo(info);
      slider.setTableName("orders");
      vs.addAssembly(slider);
   }

   private static ConditionList before(String day) {
      ConditionList list = between(col("Odate"), "2000-01-01", day);
      ConditionList last = new ConditionList();
      last.append(list.getItem(2));
      return last;
   }

   @Test
   void todayIsTheClocks() throws Exception {
      Object[][] cases = {
         // now, rows until, like with like, value, earlier value
         { "2024-06-10T09:00", "2024-06-10", true, 4096, 192 },
         { "2024-07-03T09:00", "2024-06-30", true, null, null },
         { "2024-06-30T23:59", "2024-06-30", true, 126976, 4032 },
         // rows after today don't count, unless whole months are compared
         { "2024-06-10T09:00", "2024-06-30", true, 4096, 192 },
         { "2024-06-10T09:00", "2024-06-30", false, 126976, 4032 } };

      for(Object[] test : cases) {
         createTable("cut", until((String) test[1]));
         sheet("cut");
         KpiCard settings = withTrend(months());
         settings.setThisPeriod(ThisPeriod.TODAY);
         settings.setLikeWithLike((boolean) test[2]);
         TextVSAssembly card = card("Card", "cut", settings);
         // the viewer's dates don't count
         calendar("Cal", "cut", col("Odate"), "m2024-2");
         open();
         KpiCardVSAQuery.clock = () -> LocalDateTime.parse((String) test[0]);
         KpiCardData data = read(card);
         String name = Arrays.toString(test);
         assertEquals(test[3] + " " + test[4], num(data.value()) + " " + num(data.previous()), name);
         assertEquals(2, reads, name);
         assertEquals(12, data.trend().size());
         box.dispose();
      }
   }

   /** The value ends with today and keeps the name of its unit. The rows are dated to 30 June. */
   @Test
   void rowsAfterToday() throws Exception {
      Comparison previous = Comparison.PREVIOUS_PERIOD;
      Comparison lastYear = Comparison.LAST_YEAR;
      Object[][] cases = {
         // now, comparison, unit, like with like: value, earlier value; not: the same; texts
         { "2024-06-10T09:00", previous, Period.MONTH, 4096, 192, 126976, 4032, "June 2024",
           "vs previous month" },
         { "2024-06-15T12:00", lastYear, Period.MONTH, 12288, 1, 126976, 1, "June 2024",
           "vs same month last year" },
         // the first day, and the last one with a row later the same day
         { "2024-05-01T08:00", previous, Period.MONTH, 64, null, 4032, 48, "May 2024",
           "vs previous month" },
         { "2024-06-30T00:01", previous, Period.MONTH, 126976, 4032, 126976, 4032, "June 2024",
           "vs previous month" },
         // all rows of the month are later
         { "2024-06-04T09:00", previous, Period.MONTH, null, 64, 126976, 4032, "June 2024",
           "vs previous month" },
         { "2024-05-22T09:00", previous, Period.WEEK, 512, 256, 1536, 256,
           "May 19, 2024 \u2013 May 25, 2024", "vs previous week" },
         { "2024-05-20T12:00", previous, Period.QUARTER, 1008, 6, 131056, 14, "Q2 2024",
           "vs previous quarter" },
         // the end of a month against the end of a month, 30 November
         { "2024-02-29T09:00", previous, Period.QUARTER, 6, 262144, 14, 262144, "Q1 2024",
           "vs previous quarter" },
         { "2024-06-15T09:00", previous, Period.YEAR, 16382, 1, 131070, 262145, "2024",
           "vs previous year" },
         { "2024-06-14T09:00", lastYear, Period.YEAR, 8190, null, 131070, 262145, "2024",
           "vs previous year" },
         // the row at 23:30 is today's
         { "2024-05-20T09:00", previous, Period.DAY, 512, null, 512, null, "May 20, 2024",
           "vs previous day" },
         { "2024-05-11T09:00", previous, Period.DAY, null, 128, null, 128, "May 11, 2024",
           "vs previous day" },
         // three months to today, always
         { "2024-05-31T09:00", Comparison.LAST_N, Period.MONTH, 4088, 6, 4088, 6,
           "Mar 1, 2024 \u2013 May 31, 2024", "vs previous 3 months" } };

      for(Object[] test : cases) {
         for(boolean like : new boolean[] { true, false }) {
            sheet();
            KpiCard settings = months();
            settings.setComparison((Comparison) test[1]);
            settings.setComparisonUnit((Period) test[2]);
            settings.setCount(3);
            settings.setThisPeriod(ThisPeriod.TODAY);
            settings.setLikeWithLike(like);
            settings.setTargetValue("8192");
            TextVSAssembly card = card("Card", "orders", settings);
            open();
            KpiCardVSAQuery.clock = () -> LocalDateTime.parse((String) test[0]);
            KpiCardData data = read(card);
            String name = Arrays.toString(test) + " " + like;
            Integer value = (Integer) test[like ? 3 : 5];
            Integer other = (Integer) test[like ? 4 : 6];
            assertEquals(value + " " + other, num(data.value()) + " " + num(data.previous()), name);
            assertEquals(value == null ? null : (Double) (value - 8192.0), data.targetChange(), name);
            assertEquals(value == null ? null : (Double) (value / 8192.0), data.targetPercent(), name);
            assertEquals(test[7], data.period(), name);
            assertEquals(value == null || other == null ? null : test[8], data.compareLabel(), name);
            // no unit holds each of the three months
            assertEquals(test[1] == Comparison.LAST_N ? 2 : 1, reads, name);
            assertNull(data.error(), name);
            box.dispose();
         }
      }
   }

   /** Without later rows the value, its texts and the statements don't depend on the cut. */
   @Test
   void noRowsAfterToday() throws Exception {
      Object[][] cases = {
         // now, comparison, unit, value, earlier value, statements without and with a trend, period
         { "2024-06-10T09:00", Comparison.PREVIOUS_PERIOD, Period.MONTH, 4096, 192, 1, 2, "June 2024" },
         { "2024-05-22T09:00", Comparison.PREVIOUS_PERIOD, Period.WEEK, 512, 256, 1, 2,
           "May 19, 2024 \u2013 May 25, 2024" },
         { "2024-05-20T12:00", Comparison.PREVIOUS_PERIOD, Period.QUARTER, 1008, 6, 1, 2, "Q2 2024" },
         { "2024-06-15T12:00", Comparison.LAST_YEAR, Period.YEAR, 16382, 1, 1, 2, "2024" },
         // no unit tells a week over the new year from the same dates a year before
         { "2024-01-02T12:00", Comparison.LAST_YEAR, Period.WEEK, null, null, 2, 3,
           "Dec 31, 2023 \u2013 Jan 6, 2024" },
         // nothing in this unit yet
         { "2024-07-10T12:00", Comparison.PREVIOUS_PERIOD, Period.MONTH, null, 4096, 1, 2,
           "July 2024" } };

      for(Object[] test : cases) {
         createTable("cut", until(((String) test[0]).substring(0, 10)));

         for(boolean trend : new boolean[] { false, true }) {
            sheet("cut");
            KpiCard settings = trend ? withTrend(months()) : months();
            settings.setComparison((Comparison) test[1]);
            settings.setComparisonUnit((Period) test[2]);
            settings.setThisPeriod(ThisPeriod.TODAY);
            TextVSAssembly card = card("Card", "cut", settings);
            open();
            KpiCardVSAQuery.clock = () -> LocalDateTime.parse((String) test[0]);
            KpiCardData data = read(card);
            String name = Arrays.toString(test) + " " + trend;
            assertEquals(test[3] + " " + test[4], num(data.value()) + " " + num(data.previous()), name);
            assertEquals(test[trend ? 6 : 5], reads, name);
            assertEquals(test[7], data.period(), name);

            if(trend) {
               // no later rows, so the last point is the value
               assertEquals(test[3], points(data).get(11), name);
            }

            box.dispose();
         }
      }
   }

   /** Without a comparison the card covers all filtered rows, "this" period isn't used. */
   @Test
   void todayWithoutAComparison() throws Exception {
      for(String filter : new String[] { null, "m2024-5" }) {
         sheet();
         KpiCard settings = withTrend(months());
         settings.setComparison(Comparison.NONE);
         settings.setThisPeriod(ThisPeriod.TODAY);
         settings.setLikeWithLike(true);
         settings.setTargetValue("100");
         TextVSAssembly card = card("Card", "orders", settings);
         calendar("Cal", "orders", col("Odate"), filter == null ? new String[0] :
            new String[] { filter });
         open();
         KpiCardVSAQuery.clock = () -> LocalDateTime.parse("2024-06-10T09:00");
         KpiCardData data = read(card);
         assertValues(filter == null ? 524287 : 126976, null, data);
         assertNull(data.period());
         assertNull(data.compareLabel());
         assertEquals(126976, points(data).get(11));
         box.dispose();
      }
   }

   /** A trend has whole units, so its last point holds the later rows that the value leaves out. */
   @Test
   void theTrendOfTodaysUnit() throws Exception {
      for(boolean like : new boolean[] { true, false }) {
         sheet();
         KpiCard settings = withTrend(months());
         settings.setThisPeriod(ThisPeriod.TODAY);
         settings.setLikeWithLike(like);
         TextVSAssembly card = card("Card", "orders", settings);
         // the date filter doesn't count, the region does
         calendar("Cal", "orders", col("Odate"), "m2024-2");
         SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
         open();
         KpiCardVSAQuery.clock = () -> LocalDateTime.parse("2024-06-10T09:00");
         KpiCardData data = read(card);
         assertValues(like ? 4096 : 126976, like ? 192 : 4032, data);
         assertEquals(TO_JUNE, points(data));
         assertEquals(2, reads);
         click(region, "East"::equals);
         assertValues(like ? 4096 : 53248, like ? 64 : 576, read(card));
         box.dispose();
      }
   }

   /** What scripts, the text and the form's preview read is the value that ends with today. */
   @Test
   void scriptsReadTheValueThatEndsToday() throws Exception {
      sheet();
      KpiCard settings = months();
      settings.setThisPeriod(ThisPeriod.TODAY);
      TextVSAssembly card = card("Card", "orders", settings);
      info(card).setScriptEnabled(true);
      info(card).setScript("text = [card.value, card.previous, card.change, card.period, " +
                              "card.compareLabel].join('|')");
      KpiCardVSAQuery.clock = () -> LocalDateTime.parse("2024-06-10T09:00");
      open();
      box.executeView("Card", true);
      assertTrue(info(card).getText().contains("4096|192|3904|June 2024|vs previous month"),
                 info(card).getText());
      assertEquals(data(card), box.readCard((TextVSAssembly) card.clone()));
   }

   @Test
   void aSetDate() throws Exception {
      for(String filter : new String[] { null, "m2024-5" }) {
         sheet();
         KpiCard settings = withTrend(months());
         settings.setThisPeriod(ThisPeriod.DATE);
         settings.setDateValue("2024-05-15");
         TextVSAssembly card = card("Card", "orders", settings);
         calendar("Cal", "orders", col("Odate"), filter == null ? new String[0] :
            new String[] { filter });
         SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
         open();
         KpiCardData data = read(card);
         assertValues(4032, 48, data);
         assertEquals("May 2024", data.period());
         assertEquals(3, reads);
         assertEquals(Arrays.asList(1, null, null, null, null, 262144, null, 2, 4, 8, 48, 4032),
                      points(data));

         // any other filter counts
         click(region, "East"::equals);
         assertValues(576, 16, read(card));
         box.dispose();
      }
   }

   /** Cut at the newest row, not at the date set. */
   @Test
   void aSetDateInAnUnfinishedMonth() throws Exception {
      createTable("cut", until("2024-06-10"));
      sheet("cut");
      KpiCard settings = months();
      settings.setThisPeriod(ThisPeriod.DATE);
      settings.setDateValue("2024-06-03");
      TextVSAssembly card = card("Card", "cut", settings);
      open();
      assertValues(4096, 64, read(card));
   }

   @Test
   void aDateThatIsMissing() throws Exception {
      for(String date : new String[] { null, "$(asof)", "abc", "=null", "='x'", "=nosuch.thing" }) {
         sheet();
         KpiCard settings = withTrend(months());
         settings.setThisPeriod(ThisPeriod.DATE);
         settings.setDateValue(date);
         settings.setTargetValue("100");
         TextVSAssembly card = card("Card", "orders", settings);
         open();
         KpiCardData data = read(card);
         assertEquals(0, reads, date);
         // not the sum of all rows, nor another date
         assertNull(data.value(), date);
         assertNull(data.previous());
         assertNull(data.period());
         assertTrue(data.trend().isEmpty());
         assertNull(data.targetPercent());
         assertNotNull(data.error());
         assertFalse(data.error().contains("kpiCard"), data.error());
         assertTrue(info(card).getText().contains("\u2014"), info(card).getText());
         box.dispose();
      }
   }

   @Test
   void datesOfASetting() {
      LocalDateTime day = LocalDateTime.parse("2024-05-15T00:00");
      assertEquals(day, KpiCardVSAQuery.toDate("2024-05-15"));
      assertEquals(day, KpiCardVSAQuery.toDate(java.sql.Date.valueOf("2024-05-15")));
      assertEquals(day.plusHours(23).plusMinutes(59),
                   KpiCardVSAQuery.toDate(java.sql.Timestamp.valueOf("2024-05-15 23:59:00")));
      assertEquals(day.plusHours(23).plusMinutes(59), KpiCardVSAQuery.toDate("2024-05-15 23:59:00"));
      assertEquals(day, KpiCardVSAQuery.toDate("{d '2024-05-15'}"));
      assertEquals(day, KpiCardVSAQuery.toDate(day.toLocalDate()));

      for(Object none : new Object[] { null, "", " ", "abc", "nn", 5, java.sql.Time.valueOf("10:00:00"),
                                       "2024-13-45" })
      {
         assertNull(KpiCardVSAQuery.toDate(none), "" + none);
      }
   }

   @Test
   void lastUnits() throws Exception {
      Object[][] cases = {
         // units, count, rows until, value, earlier value, label
         { Period.DAY, 7, "2024-06-30", 98304, 16384, "vs previous 7 days" },
         { Period.WEEK, 2, "2024-06-30", 114688, 12288, "vs previous 2 weeks" },
         { Period.MONTH, 1, "2024-06-30", 126976, 4032, "vs previous month" },
         { Period.MONTH, 3, "2024-05-31", 4088, 6, "vs previous 3 months" } };

      for(Object[] test : cases) {
         for(boolean like : new boolean[] { true, false }) {
            createTable("cut", until((String) test[2]));
            sheet("cut");
            KpiCard settings = withTrend(months());
            settings.setComparison(Comparison.LAST_N);
            settings.setComparisonUnit((Period) test[0]);
            settings.setCount((int) test[1]);
            settings.setLikeWithLike(like);
            TextVSAssembly card = card("Card", "cut", settings);
            open();
            KpiCardData data = read(card);
            assertEquals(test[3] + " " + test[4], num(data.value()) + " " + num(data.previous()),
                         Arrays.toString(test));
            assertEquals(test[5], data.compareLabel());
            assertTrue(reads <= 4, reads + " reads");
            box.dispose();
         }
      }
   }

   /** A week over the new year and the same dates a year before lie in the same units. */
   @Test
   void theWeekOfTheNewYear() throws Exception {
      createTable("weeks", new Object[][] {
         { "2023-12-29 00:00:00", "East", "C1", 1 }, { "2024-01-02 10:00:00", "West", "C2", 4 },
         { "2024-01-04 23:59:59", "West", "C2", 2 }, { "2024-12-29 00:00:00", "East", "C1", 16 },
         { "2025-01-04 10:00:00", "West", "C2", 32 }, { "2025-01-02 10:00:00", "North", "C2", 64 },
         { "2025-01-04 23:59:59", "South", "C2", 0 } });

      for(boolean filtered : new boolean[] { false, true }) {
         sheet("weeks");
         KpiCard settings = withTrend(months());
         settings.setComparison(Comparison.LAST_YEAR);
         settings.setComparisonUnit(Period.WEEK);
         TextVSAssembly card = card("Card", "weeks", settings);
         SelectionListVSAssembly region = list("Regions", col("Region"), "weeks");
         open();

         if(filtered) {
            // the week isn't over for these rows, so the table's newest date is read
            click(region, r -> r.equals("East") || r.equals("North"));
         }

         KpiCardData data = read(card);
         assertValues(filtered ? 80 : 112, filtered ? 1 : 7, data);
         assertEquals(4, reads);
         assertEquals("vs same week last year", data.compareLabel());
         box.dispose();
      }
   }

   // ------------------------------------------------------------------ selections

   /** The date filter alone excludes North, which counts before it. */
   @Test
   void picksThatTheDatesExclude() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      TextVSAssembly twin = text("Twin", "orders");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      open();
      click(region, r -> r.equals("East") || r.equals("North"));
      pickDates(calendar, "m2024-5");
      String list = values(region.getSelectionList());
      KpiCardData data = read(card);
      assertValues(53248, 1856, data);
      assertEquals(Arrays.asList(16, 1856, 53248), points(data).subList(9, 12));
      assertEquals(53248, num(box.getData("Twin")));
      assertEquals(list, values(region.getSelectionList()));
      assertEquals(num(twin.getValue()), num(data.value()));
   }

   @Test
   void hiddenDatesOnlyLimitTheData() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      CalendarVSAssembly hidden = calendar("Cal", "orders", col("Odate"), "y2024");
      hidden.getVSAssemblyInfo().setVisibleValue("hide");
      open();
      KpiCardData data = read(card);
      assertValues(126976, 4032, data);
      // 2023 is hidden
      assertEquals(Arrays.asList(null, null, null, null, null, null, 2, 4, 8, 48, 4032, 126976),
                   points(data));
      assertEquals(3, reads);
   }

   /** The dates don't narrow a slider on other columns, so the earlier month has the whole pick. */
   @Test
   void slidersKeepTheirPicks() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      TimeSliderVSAssembly amount = slider("Amount", "orders", TimeInfo.NUMBER, col("Amount"));
      TimeSliderVSAssembly customer =
         slider("Customer", "orders", 0, col("Region"), col("Customer"));
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      open();
      amount.setUpperInclusiveValue(true);
      customer.setUpperInclusiveValue(true);
      click(amount, v -> v.equals("0") || v.equals("5000") || v.equals("10000"));
      pickDates(calendar, "m2024-5");
      assertValues(12288, 4032, read(card));

      click(amount, v -> true);
      pickDates(calendar);
      // from East, C2 to North, C3: North has no rows in June
      click(customer, v -> v.contains("East") && v.contains("C2") || v.contains("North"));
      pickDates(calendar, "m2024-5");
      assertValues(49152, 1792, read(card));
   }

   // ------------------------------------------------------------------ values

   @Test
   void formulas() throws Exception {
      Object[][] cases = {
         { "Amount", "Average", 25395.2, 672.0, 24723.2, 36.790476 },
         { "Customer", "DistinctCount", 2.0, 3.0, -1.0, -0.333333 },
         { "Amount", "Min", 4096.0, 64.0, 4032.0, 63.0 },
         { "Amount", "Count", 5.0, 6.0, -1.0, -0.166667 },
         { "Ratio", "None", 25395.2, 672.0, 24723.2, 36.790476 } };

      for(Object[] test : cases) {
         sheet();
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.SUM));
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.COUNT_ALL));
         calc("orders", "Ratio", false, XSchema.DOUBLE,
              "field['Sum([Amount])'] / field['Count([Amount])']");
         TextVSAssembly card = turn(text("Card", "orders", (String) test[0], (String) test[1]),
                                    withTrend(months()));

         for(boolean filtered : new boolean[] { false, true }) {
            if(filtered) {
               calendar("Cal", "orders", col("Odate"), "m2024-5");
            }

            open();
            KpiCardData data = read(card);
            String name = test[1] + " of " + test[0];
            assertEquals((double) test[2], ((Number) data.value()).doubleValue(), 1e-6, name);
            assertEquals((double) test[3], data.previous().doubleValue(), 1e-6, name);
            assertEquals((double) test[4], data.change().doubleValue(), 1e-6, name);
            assertEquals((double) test[5], data.percentChange().doubleValue(), 1e-6, name);
            // points of their own, never sums
            assertEquals((double) test[3], data.trend().get(10), 1e-6, name);
            assertEquals((double) test[2], data.trend().get(11), 1e-6, name);
            assertEquals(filtered ? 4 : 3, reads, name);
            box.dispose();
         }
      }
   }

   @Test
   void aScale() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      card.getScalarBindingInfo().setScale(1000);
      info(card).getKpiCard().setTargetValue("100");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardData data = read(card);
      assertEquals(126.976, data.value());
      assertEquals(4.032, data.previous());
      assertEquals(122.944, data.change());
      assertEquals(4.032, data.trend().get(10));
      // the target is compared with what is shown
      assertEquals(26.976, data.targetChange());
   }

   @Test
   void measuresThatAreNoNumbers() throws Exception {
      for(String column : new String[] { "Customer", "Odate" }) {
         sheet();
         TextVSAssembly card = turn(text("Card", "orders", column, "Max"), withTrend(months()));
         info(card).getKpiCard().setTargetValue("100");
         calendar("Cal", "orders", col("Odate"), "m2024-5");
         open();
         KpiCardData data = read(card);
         assertEquals(column.equals("Odate") ? "2024-06-30 23:30:00.0" : "C2",
                      String.valueOf(data.value()));
         assertNull(data.previous());
         assertNull(data.change());
         assertNull(data.compareLabel());
         assertNull(data.targetPercent());
         assertTrue(data.trend().isEmpty());
         assertNull(data.error());
         box.dispose();
      }
   }

   @Test
   void withoutAnAggregateThereIsNoComparison() throws Exception {
      sheet();
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "None"), withTrend(months()));
      text("Twin", "orders", "Amount", "None");
      open();
      KpiCardData data = read(card);
      assertEquals(1, reads);
      assertEquals(box.getData("Twin"), data.value());
      assertNull(data.previous());
      assertTrue(data.trend().isEmpty());
   }

   @Test
   void smallChanges() throws Exception {
      Object[][] cases = {
         // before, now, change, percent
         { 0, 50, 50.0, null }, { 0, 0, 0.0, null }, { 100, 0, -100.0, -1.0 },
         { -100, 50, 150.0, -1.5 }, { -100, -150, -50.0, 0.5 }, { 100, 100, 0.0, 0.0 },
         { "null", 50, null, null }, { 100, "null", null, null } };

      for(Object[] test : cases) {
         createTable("small", new Object[][] { { "2024-05-05 10:00:00", "East", "C1", test[0] },
                                               { "2024-06-05 10:00:00", "East", "C1", test[1] },
                                               { "2024-06-30 10:00:00", "East", "C1", "null" } });
         sheet("small");
         TextVSAssembly card = card("Card", "small", months());
         open();
         KpiCardData data = read(card);
         String name = Arrays.toString(test);
         assertEquals(test[2], data.change(), name);
         assertEquals(test[3], data.percentChange(), name);
         assertEquals(test[2] == null ? null : "vs previous month", data.compareLabel(), name);
         assertNull(data.error());
         box.dispose();
      }
   }

   @Test
   void infinityIsMissing() throws Exception {
      sheet();
      vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.SUM));
      calc("orders", "Bad", false, XSchema.DOUBLE, "field['Sum([Amount])'] / 0");
      TextVSAssembly card = turn(text("Card", "orders", "Bad", "None"), withTrend(months()));
      open();
      KpiCardData data = read(card);
      assertNull(data.value());
      assertNull(data.previous());
      assertTrue(data.trend().isEmpty());
      assertFalse(info(card).getText().contains("\u221e"), info(card).getText());
   }

   @Test
   void noRows() throws Exception {
      createTable("nothing", new Object[0][]);

      for(String formula : new String[] { "Sum", "Count" }) {
         sheet("nothing");
         TextVSAssembly card =
            turn(text("Card", "nothing", "Amount", formula), withTrend(months()));
         info(card).getKpiCard().setTargetValue("5");
         open();
         KpiCardData data = read(card);
         assertNull(data.value());
         assertNull(data.previous());
         assertTrue(data.trend().isEmpty());
         assertEquals(5.0, data.target());
         assertNull(data.targetPercent());
         assertNull(data.targetLabel());
         assertNull(data.error());
         assertEquals(1, reads);
         box.dispose();
      }
   }

   /** Brushing, a data tip and a drill filter count in both periods and choose no period. */
   @Test
   void otherFiltersOfTheViewer() throws Exception {
      for(String how : new String[] { "nothing", "brush", "tip", "drill" }) {
         sheet();
         TextVSAssembly card = card("Card", "orders", months());
         ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
         chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "orders"));
         VSChartDimensionRef dim = new VSChartDimensionRef(col("Region"));
         dim.setGroupColumnValue("Region");
         chart.getVSChartInfo().addXField(dim);
         vs.addAssembly(chart);
         open();

         switch(how) {
         case "brush" -> {
            VSPoint point = new VSPoint();
            point.addValue(new VSFieldValue("Region", "East"));
            VSSelection brush = new VSSelection();
            brush.addPoint(point);
            chart.setBrushSelection(brush);
         }
         case "tip" -> card.setTipConditionList(is(col("Region"), "East"));
         case "drill" -> chart.getDrillFilterInfo().setDrillFilterConditionList(
            "Region", is(col("Region"), "East"));
         default -> { }
         }

         KpiCardData data = read(card);
         boolean all = how.equals("nothing");
         assertEquals(all ? "126976 4032" : "53248 576",
                      num(data.value()) + " " + num(data.previous()), how);
         // the newest row of the East isn't the newest one
         assertEquals(all ? 2 : 3, reads, how);
         box.dispose();
      }
   }

   // ------------------------------------------------------------------ target

   @Test
   void targets() throws Exception {
      Object[][] cases = {
         { "253952", -126976.0, 0.5, "50% of target 253952", "vs target 253952" },
         { "=126976 * 2", -126976.0, 0.5, "50% of target 253952", "vs target 253952" },
         { "0", 126976.0, null, null, "vs target 0" },
         { "abc", null, null, null, null }, { "=null", null, null, null, null },
         { "=nosuch.thing", null, null, null, null } };

      for(Object[] test : cases) {
         for(TargetDisplay display : TargetDisplay.values()) {
            sheet();
            KpiCard settings = months();
            settings.setTargetValue((String) test[0]);
            settings.setTargetDisplay(display);
            TextVSAssembly card = card("Card", "orders", settings);
            calendar("Cal", "orders", col("Odate"), "m2024-5");
            open();
            KpiCardData data = read(card);
            String name = Arrays.toString(test);
            assertValues(126976, 4032, data);
            assertEquals(test[1], data.targetChange(), name);
            assertEquals(test[2], data.targetPercent(), name);
            assertEquals(test[display == TargetDisplay.PROGRESS ? 3 : 4], data.targetLabel(), name);
            assertEquals(test[0].equals("=nosuch.thing"), data.error() != null, name);
            box.dispose();
         }
      }
   }

   @Test
   void theTargetHasTheFormatOfTheValue() throws Exception {
      Object[][] cases = { { "DecimalFormat", "$#,##0", "vs target $50,000" },
                           { "MessageFormat", "Total: {0}", "vs target 50000" },
                           { "DateFormat", "yyyy", "vs target 50000" } };

      for(Object[] test : cases) {
         sheet();
         KpiCard settings = new KpiCard();
         settings.setTargetValue("50000");
         settings.setTargetDisplay(TargetDisplay.DIFFERENCE);
         TextVSAssembly card = card("Card", "orders", settings);
         VSFormat format = info(card).getFormat().getUserDefinedFormat();
         format.setFormatValue((String) test[0]);
         format.setFormatExtentValue((String) test[1]);
         open();
         assertEquals(test[2], read(card).targetLabel());
         assertEquals(1, reads);
         box.dispose();
      }
   }

   /** Neither a format nor how the target is shown reads the data again. */
   @Test
   void theTargetFollowsItsLook() throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setTargetValue("1048574");
      TextVSAssembly card = card("Card", "orders", settings);
      open();
      read(card);
      box.executeView("Card", true);
      assertTrue(info(card).getText().endsWith("50% of target 1048574"), info(card).getText());
      int from = SQL.size();

      VSFormat format = info(card).getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0");
      box.executeView("Card", true);
      assertTrue(info(card).getText().endsWith("50% of target $1,048,574"), info(card).getText());

      settings.setTargetDisplay(TargetDisplay.DIFFERENCE);
      box.executeView("Card", true);
      assertEquals("vs target $1,048,574", info(card).getCardValue("targetLabel"));
      KpiCardData data = data(card);
      box.executeView("Card", true);
      assertSame(data, data(card), "nothing new");
      assertEquals(from, SQL.size());
   }

   /** A card has one locale in all its lines: the viewer's, or that of a format of the data. */
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      // server | viewer | format of the data | value | percent | target
      "en-US | de-DE | false | 524.287,0 | 50_% of target 1.048.574,0 | 1.048.574,0",
      "de-DE | en-US | false | 524,287.0 | 50% of target 1,048,574.0 | 1,048,574.0",
      "en-US | de-DE | true | 524,287.0 | 50% of target 1,048,574.0 | 1,048,574.0",
      "de-DE | en-US | true | 524.287,0 | 50_% of target 1.048.574,0 | 1.048.574,0" })
   void theTargetIsInTheLocaleOfTheCard(String server, String viewer, boolean ofData, String value,
                                        String percent, String target)
      throws Exception
   {
      Locale old = Locale.getDefault();
      Locale.setDefault(Locale.forLanguageTag(server));
      ThreadContext.setLocale(Locale.forLanguageTag(viewer));

      try {
         sheet();
         KpiCard settings = new KpiCard();
         settings.setTargetValue("1048574");
         TextVSAssembly card = card("Card", "orders", settings);

         if(ofData) {
            XMetaInfo meta = new XMetaInfo();
            meta.setXFormatInfo(new XFormatInfo("DecimalFormat", "#,##0.0"));
            SQLBoundTableAssembly table = Arrays.stream(ws.getAssemblies())
               .filter(SQLBoundTableAssembly.class::isInstance)
               .map(SQLBoundTableAssembly.class::cast).findFirst().orElseThrow();
            ((SQLBoundTableAssemblyInfo) table.getTableInfo()).getQuery().getSQLDefinition()
               .getSelection().setXMetaInfo(3, meta);
         }
         else {
            VSFormat format = info(card).getFormat().getUserDefinedFormat();
            format.setFormatValue("DecimalFormat");
            format.setFormatExtentValue("#,##0.0");
         }

         open();
         read(card);
         box.executeView("Card", true);
         assertEquals(ofData, info(card).getDefaultFormat() != null, "premise");
         percent = percent.replace('_', '\u00a0');
         assertEquals(percent, info(card).getCardValue("targetLabel"));
         String text = info(card).getText();
         assertTrue(text.contains(value) && text.endsWith(percent), text);

         // the text follows the look without a read
         settings.setTargetDisplay(TargetDisplay.DIFFERENCE);
         box.executeView("Card", true);
         assertEquals("vs target " + target, info(card).getCardValue("targetLabel"));
      }
      finally {
         ThreadContext.setLocale(null);
         Locale.setDefault(old);
      }
   }

   // ------------------------------------------------------------------ trend

   @Test
   void trends() throws Exception {
      // no comparison: the value has all rows, the trend ends with the newest one
      sheet();
      KpiCard settings = withTrend(new KpiCard());
      settings.setDateField("Odate");
      TextVSAssembly card = card("Card", "orders", settings);
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      KpiCardData data = read(card);
      assertEquals(524287, num(data.value()));
      assertEquals(TO_JUNE, points(data));
      assertEquals(3, reads);
      assertNull(data.period());

      click(region, "East"::equals);
      assertEquals(Arrays.asList(null, null, null, null, null, null, 2, null, 8, 16, 576, 53248),
                   points(read(card)));

      settings.setTrendPoints(999);
      settings.setTrendUnit(Period.DAY);
      data = read(card);
      assertEquals(366, data.trend().size());
      assertEquals(32768, points(data).get(365));

      settings.setTrendUnit(Period.QUARTER);
      settings.setTrendPoints(3);
      click(region, r -> true);
      assertEquals(Arrays.asList(262144, 14, 131056), points(read(card)));
   }

   /** Whole units, also for a value that covers a part of one. */
   @Test
   void theTrendPastThePartOfAMonth() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      calendar("Cal", "orders", col("Odate"), "d2024-5-10", "d2024-5-11", "d2024-5-12",
               "d2024-5-13", "d2024-5-14", "d2024-5-15");
      open();
      KpiCardData data = read(card);
      assertValues(8192, 384, data);
      assertEquals(TO_JUNE, points(data));
   }

   // ------------------------------------------------------------------ the date field

   /** Told like a missing date field: to the form, not to the viewer. */
   @Test
   void aValueColumnThatIsMissing() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      open();
      List<Exception> messages = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(messages);

      try {
         for(String column : new String[] { "Lost", "='Lost'" }) {
            card.getScalarBindingInfo().setColumnValue(column);
            reset();
            KpiCardData data = read(card);
            assertValues(null, null, data);
            assertEquals("The card cannot use the column Lost.", data.error(), column);
            assertEquals(data.error(), box.readCard((TextVSAssembly) card.clone()).error());
         }

         // none is chosen yet
         card.getScalarBindingInfo().setColumnValue(null);
         reset();
         assertNull(read(card).error());
         assertEquals(List.of(), messages);
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }
   }

   /** Told like a missing one. The filters on it count as before. */
   @Test
   void aDateFieldThatTheWorksheetHides() throws Exception {
      for(String what : new String[] { "comparing", "trend", "comparing filtered", "trend filtered" }) {
         boolean comparing = what.startsWith("comparing");
         sheet();
         KpiCard settings = withTrend(months());
         settings.setComparison(comparing ? Comparison.PREVIOUS_PERIOD : Comparison.NONE);
         TextVSAssembly card = card("Card", "orders", settings);
         TextVSAssembly twin = text("Twin", "orders");

         // hidden after the objects were made, else the dashboard has no such column
         TableAssembly orders = (TableAssembly) ws.getAssembly("orders");
         ColumnSelection columns = orders.getColumnSelection(false);
         ((ColumnRef) columns.getAttribute("Odate")).setVisible(false);
         orders.setColumnSelection(columns, false);
         orders.resetColumnSelection();

         if(what.endsWith("filtered")) {
            calendar("Cal", "orders", col("Odate"), "m2024-5");
         }

         open();
         KpiCardData data = read(card);
         assertEquals(comparing ? null : num(box.getData("Twin")), num(data.value()));
         assertNull(data.previous());
         assertTrue(data.trend().isEmpty());
         assertEquals("The card cannot use the column Odate.", data.error(), what);
         assertEquals(data.error(), box.readCard((TextVSAssembly) card.clone()).error());
         box.dispose();
      }
   }

   @Test
   void aDateFieldThatIsMissing() throws Exception {
      for(String field : new String[] { "Nowhere", "Region" }) {
         for(boolean comparing : new boolean[] { true, false }) {
            sheet();
            KpiCard settings = withTrend(months());
            settings.setDateField(field);
            settings.setComparison(comparing ? Comparison.PREVIOUS_PERIOD : Comparison.NONE);
            TextVSAssembly card = card("Card", "orders", settings);
            open();
            KpiCardData data = read(card);
            // the whole sum would pass for the month's
            assertEquals(comparing ? null : (Integer) 524287, num(data.value()));
            assertNull(data.previous());
            assertTrue(data.trend().isEmpty());
            assertEquals("The card cannot use the column " + field + ".", data.error());
            assertEquals(comparing ? 0 : 1, reads);
            box.dispose();
         }
      }
   }

   @Test
   void withoutADateFieldTheCardIsAPlainValue() throws Exception {
      sheet();
      KpiCard settings = withTrend(months());
      settings.setDateField(null);
      TextVSAssembly card = card("Card", "orders", settings);
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardData data = read(card);
      assertValues(126976, null, data);
      assertNull(data.error());
      assertEquals(1, reads);
   }

   /** One statement, the same as a normal text's. */
   @Test
   void aPlainCardRunsTheQueryOfAText() throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setTargetValue("5");
      TextVSAssembly card = card("Card", "orders", settings);
      TextVSAssembly twin = text("Twin", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      card.setPreConditionList(is(col("Customer"), "C1", "C2"));
      twin.setPreConditionList(is(col("Customer"), "C1", "C2"));
      open();
      click(region, r -> !r.equals("North"));
      KpiCardData data = read(card);
      assertEquals(1, reads);
      String sql = SQL.get(SQL.size() - 1);
      AssetDataCache.getCache().clearCache();
      box.resetDataMap("Twin");
      assertEquals(num(data.value()), num(box.getData("Twin")));
      assertEquals(SQL.get(SQL.size() - 1), sql);
   }

   private static final List<Integer> TO_JUNE = Arrays.asList(
      null, null, null, null, 262144, null, 2, 4, 8, 48, 4032, 126976);
}
