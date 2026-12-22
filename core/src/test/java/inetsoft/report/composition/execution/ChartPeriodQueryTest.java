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

import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.test.WeekStartUtil;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The values of the two compared periods, from the query of whole periods and from the points.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ChartPeriodQueryTest {
   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @ParameterizedTest(name = "{0}")
   @CsvSource(delimiter = ';', textBlock = """
      Y1;  Y-all-gM;      sunday; 2021-08-17; off; on;  2370 / 1655;       107.7273 / 87.1053;  6 / 5
      Y2;  Y-all-gM;      sunday; 2021-08-17; on;  on;  2370 / 1160;       107.7273 / 105.4545; 6 / 4
      Y3;  Y-all-gM;      sunday; 2021-08-17; off; off; 1655 / 300;        87.1053 / 75;        5 / 3
      Y5;  Y-qtd-gM-cY;   sunday; 2021-08-17; off; on;  1010 / 500;        84.1667 / 100;       4 / 3
      Y8;  Y-sameM-gD-cY; sunday; 2021-08-17; off; on;  620 / 540;         68.8889 / 135;       4 / 4
      Q1;  Q-all-gM;      sunday; 2021-08-17; off; on;  1010 / 500;        84.1667 / 166.6667;  4 / 4
      Q2;  Q-all-gM;      sunday; 2021-08-17; on;  on;  1010 / missing;    84.1667 / missing;   4 / 1
      Q4;  Q-all-gM;      sunday; 2021-08-17; off; off; 500 / 860;         166.6667 / 122.8571; 4 / 4
      Q8;  Q-all-gW;      sunday; 2021-07-02; off; on;  640 / 825;         160 / 137.5;         4 / 3
      Q9;  Q-all-gM;      sunday; 2021-07-02; off; on;  140 / 500;         140 / 166.6667;      1 / 4
      M2;  M-all-gD;      sunday; 2021-08-17; on;  on;  620 / 300;         68.8889 / 150;       4 / 2
      M3;  M-all-gD;      sunday; 2021-08-17; off; off; 390 / 500;         130 / 166.6667;      3 / 3
      M6;  M-all-gD;      sunday; 2021-06-30; off; on;  500 / missing;     166.6667 / missing;  3 / missing
      M7;  M-all-gD;      sunday; 2021-05-31; off; on;  missing / missing; missing / missing;   missing / 1
      M9;  M-all-gD;      sunday; 2020-11-30; off; on;  95 / 0;            95 / 0;              1 / 1
      M10; M-all-gD;      sunday; 2020-10-31; off; on;  0 / -40;           0 / -20;             1 / 2
      W1;  W-all-gD;      sunday; 2021-08-17; off; on;  305 / 210;         76.25 / 52.5;        2 / 3
      W4;  W-all-gD;      monday; 2021-08-17; off; on;  230 / 240;         76.6667 / 60;        2 / 3
      W5;  W-all-gD;      sunday; 2021-01-04; off; on;  65 / 235;          65 / 78.3333;        1 / 2
      D1;  D-all-gD;      sunday; 2021-08-17; off; on;  120 / 110;         60 / 110;            2 / 1
      """)
   void standardPeriods(String id, String shape, String weekStart, String end, String toDate,
                        String inclusive, String sum, String average, String distinct)
   {
      WeekStartUtil.withWeekStart(weekStart, () -> {
         for(int option : new int[] { DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE }) {
            try {
               check(standard(shape, end, "on".equals(toDate), "on".equals(inclusive), option, 1),
                     sum, average, distinct);
            }
            catch(Exception ex) {
               throw new RuntimeException(ex);
            }
         }
      });
   }

   @ParameterizedTest
   @CsvSource(delimiter = ';', textBlock = """
      2020-08-01..2020-08-17 2021-08-01..2021-08-17; 620 / 300; 68.8889 / 100; 4 / 3
      2021-06-01..2021-07-31 2020-01-01..2020-01-31 2020-12-27..2021-01-04; 890 / 300; 148.3333 / 75; 4 / 3
      2020-08-17..2020-08-17 2021-08-17..2021-08-17; 120 / 100; 60 / 100; 2 / 1
      """)
   void customPeriods(String ranges, String sum, String average, String distinct) throws Exception {
      for(int option : new int[] { DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE }) {
         check(custom(option, ranges.split(" ")), sum, average, distinct);
      }
   }

   private void check(DateComparisonInfo dc, String sum, String average, String distinct)
      throws Exception
   {
      ViewsheetSandbox box = fixture.open(dc, XConstants.MONTH_DATE_GROUP, SUM, AVERAGE, DISTINCT);
      assertNotNull(box.getVGraphPair(CHART));
      DateComparisonPeriodValues values = box.queryPeriods(CHART, fixture.chart());
      String message = "option " + dc.getComparisonOption();

      assertEquals(sum, text(values, SUM), message);
      assertEquals(average, text(values, AVERAGE), message);
      assertEquals(distinct, text(values, DISTINCT), message);
      assertEquals(sum, text(box.getDateComparisonPeriods(CHART), SUM), message);

      // the points alone, where they can be added up
      box = fixture.open(dc.clone(), XConstants.MONTH_DATE_GROUP, SUM);
      assertNotNull(box.getVGraphPair(CHART));
      DateComparisonPeriodValues points = box.addPeriodPoints(
         CHART, fixture.chart(), DateComparisonPeriodValues.Request.create(
            fixture.chart(), fixture.sheet().vs(), new java.util.Date()));

      boolean plotted = dc.getComparisonOption() != DateComparisonInfo.VALUE ||
         !(dc.getPeriods() instanceof StandardPeriods periods) || periods.isInclusive();
      assertEquals(plotted ? sum : "none", text(points, SUM), "points, " + message);
   }

   private final PeriodChartFixture fixture = new PeriodChartFixture();
}
