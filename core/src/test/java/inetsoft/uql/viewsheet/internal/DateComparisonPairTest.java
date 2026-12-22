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

import inetsoft.test.*;
import inetsoft.test.dc.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.DateRangeRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The two periods a comparison compares. The expected dates are written out by hand from the
 * wording of the dialog; the days are found by evaluating the real condition list and are put in
 * a period by the group value the chart's own date grouping gives them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonPairTest {
   @ParameterizedTest(name = "{0} {1} end={3}")
   @CsvSource(delimiter = ';', textBlock = """
      # id; shape;           ws;     end;        ivEnd;      td;  inc; newest;                                                                compared
      Y1;  Y-all-gM;         sunday; 2021-08-17; ;           off; on;  2021-01-01..2021-08-17;                                                2020-01-01..2020-12-31
      Y2;  Y-all-gM;         sunday; 2021-08-17; ;           on;  on;  2021-01-01..2021-08-17;                                                2020-01-01..2020-08-17
      Y3;  Y-all-gM;         sunday; 2021-08-17; ;           off; off; 2020-01-01..2020-12-31;                                                2019-01-01..2019-12-31
      Y4;  Y-ytd-gM-cY;      sunday; 2021-08-17; ;           off; on;  2021-01-01..2021-08-17;                                                2020-01-01..2020-08-17
      Y5;  Y-qtd-gM-cY;      sunday; 2021-08-17; ;           off; on;  2021-07-01..2021-08-17;                                                2020-07-01..2020-08-17
      Y6;  Y-mtd-gD-cY;      sunday; 2021-08-17; ;           off; on;  2021-08-01..2021-08-17;                                                2020-08-01..2020-08-17
      Y7;  Y-sameQ-gM-cY;    sunday; 2021-08-17; ;           off; on;  2021-07-01..2021-08-17;                                                2020-07-01..2020-09-30
      Y8;  Y-sameM-gD-cY;    sunday; 2021-08-17; ;           off; on;  2021-08-01..2021-08-17;                                                2020-08-01..2020-08-31
      Y9;  Y-sameD-gD-cY;    sunday; 2021-08-17; ;           off; on;  2021-08-17..2021-08-17;                                                2020-08-17..2020-08-17
      Y10; Y-sameM-gM-cQ;    sunday; 2021-08-17; ;           off; on;  2021-02-01..2021-02-28 + 2021-05-01..2021-05-31 + 2021-08-01..2021-08-17; 2020-02-01..2020-02-29 + 2020-05-01..2020-05-31 + 2020-08-01..2020-08-31 + 2020-11-01..2020-11-30
      Y11; Y-ytd-gM-cY;      sunday; 2020-02-29; ;           off; on;  2020-01-01..2020-02-29;                                                2019-01-01..2019-02-28
      Y12; Y-mtd-gD-cY;      sunday; 2021-08-17; 2020-08-12; off; off; 2020-08-01..2020-08-12;                                                2019-08-01..2019-08-12
      Q1;  Q-all-gM;         sunday; 2021-08-17; ;           off; on;  2021-07-01..2021-08-17;                                                2021-04-01..2021-06-30
      Q2;  Q-all-gM;         sunday; 2021-08-17; ;           on;  on;  2021-07-01..2021-08-17;                                                2021-04-01..2021-05-17
      Q3;  Q-all-gM;         sunday; 2020-08-17; ;           on;  on;  2020-07-01..2020-08-17;                                                2020-04-01..2020-05-17
      Q4;  Q-all-gM;         sunday; 2021-08-17; ;           off; off; 2021-04-01..2021-06-30;                                                2021-01-01..2021-03-31
      Q5;  Q-all-gM;         sunday; 2021-02-10; ;           off; on;  2021-01-01..2021-02-10;                                                2020-10-01..2020-12-31
      Q6;  Q-sameM-gD-cQ;    sunday; 2021-03-31; ;           off; on;  2021-03-01..2021-03-31;                                                2020-12-01..2020-12-31
      Q7;  Q-all-gW;         sunday; 2021-08-17; ;           off; on;  2021-07-04..2021-08-17;                                                2021-04-04..2021-07-03
      Q8;  Q-all-gW;         sunday; 2021-07-02; ;           off; on;  2021-04-04..2021-07-02;                                                2021-01-03..2021-04-03
      Q9;  Q-all-gM;         sunday; 2021-07-02; ;           off; on;  2021-07-01..2021-07-02;                                                2021-04-01..2021-06-30
      M1;  M-all-gD;         sunday; 2021-08-17; ;           off; on;  2021-08-01..2021-08-17;                                                2021-07-01..2021-07-31
      M2;  M-all-gD;         sunday; 2021-08-17; ;           on;  on;  2021-08-01..2021-08-17;                                                2021-07-01..2021-07-17
      M3;  M-all-gD;         sunday; 2021-08-17; ;           off; off; 2021-07-01..2021-07-31;                                                2021-06-01..2021-06-30
      M4;  M-all-gD;         sunday; 2021-01-20; ;           off; on;  2021-01-01..2021-01-20;                                                2020-12-01..2020-12-31
      M5;  M-all-gD;         sunday; 2021-03-31; ;           on;  on;  2021-03-01..2021-03-31;                                                2021-02-01..2021-02-28
      M6;  M-all-gD;         sunday; 2021-06-30; ;           off; on;  2021-06-01..2021-06-30;                                                2021-05-01..2021-05-31
      M11; M-all-gD;         sunday; 2020-03-31; ;           off; on;  2020-03-01..2020-03-31;                                                2020-02-01..2020-02-29
      M12; M-wtd-gD-cM;      sunday; 2021-08-17; ;           off; on;  2021-08-15..2021-08-17;                                                2021-07-18..2021-07-20
      W1;  W-all-gD;         sunday; 2021-08-17; ;           off; on;  2021-08-15..2021-08-17;                                                2021-08-08..2021-08-14
      W2;  W-all-gD;         sunday; 2021-08-17; ;           on;  on;  2021-08-15..2021-08-17;                                                2021-08-08..2021-08-10
      W3;  W-all-gD;         sunday; 2021-08-17; ;           off; off; 2021-08-08..2021-08-14;                                                2021-08-01..2021-08-07
      W4;  W-all-gD;         monday; 2021-08-17; ;           off; on;  2021-08-16..2021-08-17;                                                2021-08-09..2021-08-15
      W5;  W-all-gD;         sunday; 2021-01-04; ;           off; on;  2021-01-03..2021-01-04;                                                2020-12-27..2021-01-02
      W6;  W-sameD-gD-cW;    sunday; 2021-08-17; ;           off; on;  2021-08-17..2021-08-17;                                                2021-08-10..2021-08-10
      D1;  D-all-gD;         sunday; 2021-08-17; ;           off; on;  2021-08-17..2021-08-17;                                                2021-08-16..2021-08-16
      D2;  D-all-gD;         sunday; 2021-08-17; ;           off; off; 2021-08-16..2021-08-16;                                                2021-08-15..2021-08-15
      D3;  D-all-gD;         sunday; 2020-03-01; ;           off; on;  2020-03-01..2020-03-01;                                                2020-02-29..2020-02-29
      D4;  D-all-gD;         sunday; 2021-01-01; ;           off; on;  2021-01-01..2021-01-01;                                                2020-12-31..2020-12-31
      """)
   void selectsTheNewestPeriodAndTheOneBeforeIt(String id, String shape, String weekStart,
                                                String end, String intervalEnd, String toDate,
                                                String inclusive, String newest, String compared)
   {
      WeekStartUtil.withWeekStart(weekStart, () -> {
         for(int preCount : new int[] { 1, 2, 5 }) {
            for(int option : OPTIONS) {
               DateComparisonInfo dc = DcShape.byId(shape).toInfo(
                  end, intervalEnd, "on".equals(toDate), "on".equals(inclusive), option, preCount,
                  true);
               Map<String, String> days = days(DateComparisonPair.create(dc, NOW));
               String message = id + " " + preCount + " back, option " + option;

               assertEquals(newest, days.get("newest"), message);
               assertEquals(compared, days.get("compared"), message);
               assertNull(days.get("other"), message);
            }
         }
      });
   }

   /** Every shape of the dialog gives two different periods, the compared one just before. */
   @Test
   void everyShapeSelectsTwoNeighbouringPeriods() {
      int checked = 0;

      for(DcShape shape : DcShape.all()) {
         if(shape.isCustom()) {
            continue;
         }

         for(String end : new String[] { "2021-01-02", "2021-07-02", "2021-08-17", "2021-11-30" }) {
            for(boolean inclusive : new boolean[] { false, true }) {
               DateComparisonPair pair = DateComparisonPair.create(
                  shape.toInfo(end, false, inclusive, DateComparisonInfo.VALUE, 2, true), NOW);
               DcPeriods periods = new DcPeriods(shape.periodLevel());
               String message = shape + " end=" + end + " inclusive=" + inclusive;
               long newest = periods.ordinal(DcPeriods.toLocal(pair.getNewestStart()));

               assertEquals(periods.start(newest), DcPeriods.toLocal(pair.getNewestStart()), message);
               assertEquals(periods.start(newest - 1), DcPeriods.toLocal(pair.getComparedStart()),
                            message);
               assertFalse(DateComparisonPair.isPeriod(pair.getNewestKey(), pair.getComparedKey()),
                           message);
               checked++;
            }
         }
      }

      assertEquals(105 * 8, checked);
   }

   @Test
   void theSettingsAreNotChanged() {
      DateComparisonInfo dc = DcShape.byId("M-all-gD")
         .toInfo("2021-08-17", false, false, DateComparisonInfo.VALUE, 3, true);
      ((StandardPeriods) dc.getPeriods()).setToDayAsEndDay(true);
      DateComparisonInfo before = dc.clone();

      assertNotNull(DateComparisonPair.create(dc, NOW));
      assertEquals(before, dc);
      assertEquals(3, ((StandardPeriods) dc.getPeriods()).getPreCount());
      assertEquals(DateComparisonInfo.VALUE, dc.getComparisonOption());
   }

   @Test
   void todayIsTheTimePassedIn() {
      DateComparisonInfo fixed = DcShape.byId("M-all-gD")
         .toInfo("2021-08-17", true, true, DateComparisonInfo.VALUE, 2, true);
      DateComparisonInfo today = fixed.clone();
      ((StandardPeriods) today.getPeriods()).setToDayAsEndDay(true);
      Date now = new Date(date("2021-08-17").getTime() + 15 * 3600000L);

      assertEquals(DateComparisonPair.create(fixed, NOW).getSignature(),
                   DateComparisonPair.create(today, now).getSignature());
      assertEquals(DateComparisonPair.create(today, date("2021-08-17")).getSignature(),
                   DateComparisonPair.create(today, now).getSignature(), "the time of day");
      assertNotEquals(DateComparisonPair.create(today, date("2021-08-18")).getSignature(),
                      DateComparisonPair.create(today, now).getSignature(), "the next day");
   }

   @Test
   void theSignatureTellsWhatIsSelectedAndNotHowItIsShown() {
      DcShape shape = DcShape.byId("Q-all-gM");
      String signature = signature(shape, "2021-08-17", false, true, DateComparisonInfo.VALUE, 2);

      assertEquals(signature,
                   signature(shape, "2021-08-17", false, true, DateComparisonInfo.PERCENT, 5));
      assertNotEquals(signature,
                      signature(shape, "2021-08-17", true, true, DateComparisonInfo.VALUE, 2));
      assertNotEquals(signature,
                      signature(shape, "2021-08-17", false, false, DateComparisonInfo.VALUE, 2));
      assertNotEquals(signature,
                      signature(shape, "2021-08-16", false, true, DateComparisonInfo.VALUE, 2));
      assertNotEquals(signature, signature(DcShape.byId("M-all-gD"), "2021-08-17", false, true,
                                           DateComparisonInfo.VALUE, 2));
      assertNotEquals(signature, signature(DcShape.byId("Q-all-gW"), "2021-08-17", false, true,
                                           DateComparisonInfo.VALUE, 2));
   }

   /** The two latest ranges by their start, however the list is ordered. */
   @Test
   void customRangesAreComparedByDate() {
      String[][] ranges = { { "2021-06-01", "2021-07-31" }, { "2020-01-01", "2020-01-31" },
                            { "2020-12-27", "2021-01-04" } };
      DateComparisonPair pair = DateComparisonPair.create(custom(ranges), NOW);

      assertTrue(pair.isCustom());
      assertEquals(date("2021-06-01"), pair.getNewestStart());
      assertEquals(date("2021-07-31"), pair.getNewestEnd());
      assertEquals(date("2020-12-27"), pair.getComparedStart());
      assertEquals(date("2021-01-04"), pair.getComparedEnd());
      assertEquals(ranges("2020-12-27..2021-01-04 + 2021-06-01..2021-07-31"),
                   DcDays.kept(pair.getComparison()));
      assertEquals(3, ((CustomPeriods) custom(ranges).getPeriods()).getDatePeriods().size());
   }

   @Test
   void thereIsNoPairWithoutAnEarlierPeriod() {
      assertNull(DateComparisonPair.create(null, NOW));
      assertNull(DateComparisonPair.create(new DateComparisonInfo(), NOW), "no periods");
      assertNull(DateComparisonPair.create(
         custom(new String[][] { { "2021-08-01", "2021-08-17" } }), NOW), "one range");
      assertNull(DateComparisonPair.create(custom(new String[0][]), NOW), "no range");
      assertNull(DateComparisonPair.create(
         custom(new String[][] { { "2020-08-17", "2020-08-01" }, { "2021-08-01", "2021-08-17" } }),
         NOW), "a range that ends before it starts");
      assertNull(DateComparisonPair.create(DcShape.byId("M-all-gD").toInfo(
         "2021-08-17", false, true, DateComparisonInfo.CHANGE, 0, true), NOW), "0 periods back");
      assertNull(DateComparisonPair.create(new DcShape(
         XConstants.MONTH_DATE_GROUP, DateComparisonInfo.YEAR_TO_DATE, DateComparisonInfo.DAY,
         XConstants.YEAR_DATE_GROUP).toInfo(
         "2021-08-17", false, true, DateComparisonInfo.CHANGE, 2, true), NOW), "invalid");
   }

   private static String signature(DcShape shape, String end, boolean toDate, boolean inclusive,
                                   int option, int preCount)
   {
      return DateComparisonPair.create(
         shape.toInfo(end, toDate, inclusive, option, preCount, true), NOW).getSignature();
   }

   static DateComparisonInfo custom(String[][] ranges) {
      CustomPeriods periods = new CustomPeriods();
      List<DatePeriod> list = new ArrayList<>();

      for(String[] range : ranges) {
         list.add(new DatePeriod(date(range[0]), date(range[1])));
      }

      periods.setDatePeriods(list);
      DateComparisonInfo dc = new DateComparisonInfo();
      dc.setDateComparisonPeriods(periods);
      dc.getInterval().setLevel(DateComparisonInfo.ALL);
      dc.getInterval().setGranularity(DateComparisonInfo.MONTH);

      return dc;
   }

   static Date date(String day) {
      return DcPeriods.toDate(LocalDate.parse(day));
   }

   /** The kept days by period, as ranges. */
   private static Map<String, String> days(DateComparisonPair pair) {
      Map<String, List<LocalDate>> days = new HashMap<>();

      for(LocalDate day : DcDays.kept(pair.getComparison())) {
         Object key = DateRangeRef.getData(pair.getGroupLevel(), DcPeriods.toDate(day),
                                           pair.getForceWeekOfMonth());
         String period = DateComparisonPair.isPeriod(pair.getNewestKey(), key) ? "newest" :
            DateComparisonPair.isPeriod(pair.getComparedKey(), key) ? "compared" : "other";
         days.computeIfAbsent(period, k -> new ArrayList<>()).add(day);
      }

      Map<String, String> result = new HashMap<>();
      days.forEach((period, list) -> result.put(period, toRanges(list)));

      return result;
   }

   private static String toRanges(List<LocalDate> days) {
      List<String> ranges = new ArrayList<>();
      LocalDate start = days.get(0);

      for(int i = 0; i < days.size(); i++) {
         if(i + 1 == days.size() || !days.get(i + 1).equals(days.get(i).plusDays(1))) {
            ranges.add(start + ".." + days.get(i));
            start = i + 1 == days.size() ? null : days.get(i + 1);
         }
      }

      return String.join(" + ", ranges);
   }

   private static List<LocalDate> ranges(String text) {
      List<LocalDate> days = new ArrayList<>();

      for(String range : text.split(" \\+ ")) {
         String[] ends = range.split("\\.\\.");
         LocalDate.parse(ends[0]).datesUntil(LocalDate.parse(ends[1]).plusDays(1)).forEach(days::add);
      }

      return days;
   }

   private static final Date NOW = date("2026-12-22");
   private static final int[] OPTIONS = {
      DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE, DateComparisonInfo.PERCENT,
      DateComparisonInfo.CHANGE_VALUE, DateComparisonInfo.PERCENT_VALUE };
}
