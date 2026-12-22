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
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The points of a chart are added up only where that gives what the query of whole periods gives.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ChartPeriodPointsTest {
   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   /** Wherever the points are used, they give what the query of whole periods gives. */
   @ParameterizedTest
   @ValueSource(strings = { "Y-all-gM", "Y-all-gW", "Y-qtd-gM-cY", "Y-sameM-gD-cY", "Y-sameM-gD-cQ",
                            "Y-ytd-gW-cY", "Q-all-gM", "Q-all-gW", "Q-all-gD", "Q-mtd-gW-cM",
                            "M-all-gW", "M-all-gD", "M-wtd-gD-cM", "W-all-gD", "W-sameD-gD-cW",
                            "D-all-gD", "custom" })
   void thePointsGiveWhatTheQueryGives(String shape) throws Exception {
      String[] measures = { SUM, "Count(Amount)", "Min(Amount)", "Max(Amount)" };
      int used = 0;

      for(int option : new int[] { DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE,
                                   DateComparisonInfo.PERCENT, DateComparisonInfo.CHANGE_VALUE })
      {
         for(String end : new String[] { "2021-08-17", "2021-07-02", "2021-01-04" }) {
            for(int i = 0; i < 4; i++) {
               boolean toDate = i % 2 == 1;
               boolean region = i > 1;
               DateComparisonInfo dc = "custom".equals(shape) ?
                  custom(option, "2020-08-01..2020-08-17", "2021-06-01..2021-07-31", "2021-08-01.." +
                     (end.startsWith("2021-08") ? end : "2021-08-02")) :
                  standard(shape, end, toDate, true, option, 2);
               ViewsheetSandbox box = fixture.open(dc, XConstants.MONTH_DATE_GROUP, measures);

               if(region) {
                  fixture.chart().getVSChartInfo().addXField(dimension("Region"));
               }

               box.getVGraphPair(CHART);
               DateComparisonPeriodValues points = box.addPeriodPoints(
                  CHART, fixture.chart(), DateComparisonPeriodValues.Request.create(
                     fixture.chart(), fixture.sheet().vs(), new java.util.Date()));
               DateComparisonPeriodValues query = box.queryPeriods(CHART, fixture.chart());

               if(points == null) {
                  continue;
               }

               used++;

               for(String measure : measures) {
                  assertEquals(text(query, measure), text(points, measure),
                               measure + " option " + option + " end " + end + " to date " + toDate +
                                  " region " + region);
               }
            }
         }
      }

      // a day of each week is plotted without its week
      assertEquals(!"W-sameD-gD-cW".equals(shape), used > 0, "the points are used");
   }

   private final PeriodChartFixture fixture = new PeriodChartFixture();
}
