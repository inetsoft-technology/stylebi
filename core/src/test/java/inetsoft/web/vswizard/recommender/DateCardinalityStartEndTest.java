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
package inetsoft.web.vswizard.recommender;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.web.vswizard.model.VSWizardData;
import inetsoft.web.vswizard.recommender.execution.IntervalExecutor;
import inetsoft.web.vswizard.recommender.execution.data.IntervalData;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83127: a date dimension's cardinality comes from the entry's startDate/endDate properties,
 * which only {@link WizardRecommenderUtil#refreshStartEndDate} writes. Without them the
 * cardinality reads 0 and the date is never vetoed from color/shape/size or counted in a facet
 * product. The wizard stamped them itself; the autoBinding path did not, so the recommender now
 * stamps them for every caller.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DateCardinalityStartEndTest {
   private static final long START = 1434326400000L; // 2015-06-15
   private static final long END = 1749945600000L;   // 2025-06-15

   private static AssetEntry dateEntry() {
      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.COLUMN,
                                        "tbl/order_date", null);
      entry.setProperty("assembly", "tbl");
      entry.setProperty("attribute", "order_date");
      entry.setProperty("dtype", XSchema.DATE);
      entry.setProperty("refType", "1"); // DIMENSION
      return entry;
   }

   private static VSChartDimensionRef yearRef() {
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setGroupColumnValue("order_date");
      ref.setDateLevel(inetsoft.uql.asset.DateRangeRef.YEAR_INTERVAL);
      return ref;
   }

   @Test
   void dateCardinalityIsZeroWithoutStartEndAndPositiveWith() {
      AssetEntry entry = dateEntry();
      VSChartDimensionRef ref = yearRef();
      assertEquals(0, ChartRecommenderUtil.getCardinality(ref, new AssetEntry[] { entry }));

      entry.setProperty("startDate", String.valueOf(START));
      entry.setProperty("endDate", String.valueOf(END));
      long expected = IntervalExecutor.getTimeRange(
         new Date(START), new Date(END), inetsoft.uql.asset.DateRangeRef.YEAR_INTERVAL);
      assertTrue(expected > 0);
      assertEquals(expected, ChartRecommenderUtil.getCardinality(ref, new AssetEntry[] { entry }));
   }

   @Test
   void recommendStampsStartEndOnDateEntries() throws Exception {
      AssetEntry entry = dateEntry();
      assertNull(entry.getProperty("startDate"));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      // false for the pre-recommend guard, true afterwards so recommend() returns before the
      // heavy recommendation stage, which is not under test
      when(box.isCancelled(anyLong())).thenReturn(false, true);
      VSTemporaryInfo tempInfo = mock(VSTemporaryInfo.class);
      VSWizardTemporaryInfoService tempService = mock(VSWizardTemporaryInfoService.class);
      when(tempService.getVSTemporaryInfo(rvs)).thenReturn(tempInfo);

      VSDefaultRecommendationFactory factory = new VSDefaultRecommendationFactory(
         null, null, null, null, null, null, null, null, tempService);

      try(MockedStatic<IntervalExecutor> interval = mockStatic(IntervalExecutor.class);
          MockedStatic<WizardRecommenderUtil> util =
             mockStatic(WizardRecommenderUtil.class, CALLS_REAL_METHODS))
      {
         interval.when(() -> IntervalExecutor.getData(
                          any(ViewsheetSandbox.class), any(VSTemporaryInfo.class),
                          any(AssetEntry.class), any(), any()))
            .thenReturn(new IntervalData(0, START, END));
         util.when(() -> WizardRecommenderUtil.refreshCardinalityAndHierarchy(any(), any(), any()))
            .thenAnswer(inv -> null);

         factory.recommend(new VSWizardData(new AssetEntry[] { entry }, tempInfo), rvs, null);
      }

      assertEquals(String.valueOf(START), entry.getProperty("startDate"));
      assertEquals(String.valueOf(END), entry.getProperty("endDate"));
      assertTrue(ChartRecommenderUtil.getCardinality(yearRef(), new AssetEntry[] { entry }) > 0);
   }
}
