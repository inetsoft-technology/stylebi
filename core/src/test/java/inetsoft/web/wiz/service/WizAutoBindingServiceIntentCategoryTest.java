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
package inetsoft.web.wiz.service;

import inetsoft.uql.viewsheet.graph.ChartInfo;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.web.vswizard.model.recommender.VSChartRecommendation;
import inetsoft.web.vswizard.model.recommender.VSGaugeRecommendation;
import inetsoft.web.vswizard.model.recommender.VSObjectRecommendation;
import inetsoft.web.vswizard.recommender.chart.ChartCombinationUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

/**
 * With no explicit bindings the recommender leaves prefInfos null, so intentCategory has to steer
 * the best-first chartInfos; otherwise the default pick ignores the intent entirely.
 */
@Tag("core")
class WizAutoBindingServiceIntentCategoryTest {
   private static ChartInfo info(int chartType) {
      ChartInfo ci = mock(ChartInfo.class);
      when(ci.getChartType()).thenReturn(chartType);
      return ci;
   }

   private static VSChartRecommendation chartRec(List<ChartInfo> chartInfos,
                                                 List<ChartCombinationUtil.ScoredInfo> prefInfos)
   {
      VSChartRecommendation rec = mock(VSChartRecommendation.class);
      when(rec.getChartInfos()).thenReturn(chartInfos);
      when(rec.getPrefInfos()).thenReturn(prefInfos);
      return rec;
   }

   @Test
   void noPinsTrendIntentPicksTheFirstTrendChart() {
      VSChartRecommendation rec = chartRec(
         List.of(info(GraphTypes.CHART_BAR), info(GraphTypes.CHART_LINE)), null);

      assertSame(rec, WizAutoBindingService.selectTopRecommendation(List.of(rec), "trend"));
      verify(rec).setSelectedIndex(1);
   }

   @Test
   void emptyPrefInfosAlsoFollowsTheIntent() {
      VSChartRecommendation rec = chartRec(
         List.of(info(GraphTypes.CHART_BAR), info(GraphTypes.CHART_LINE)), List.of());

      WizAutoBindingService.selectTopRecommendation(List.of(rec), "trend");
      verify(rec).setSelectedIndex(1);
   }

   @Test
   void noInCategoryChartKeepsIndexZero() {
      VSChartRecommendation rec = chartRec(
         List.of(info(GraphTypes.CHART_BAR), info(GraphTypes.CHART_PIE)), null);

      WizAutoBindingService.selectTopRecommendation(List.of(rec), "trend");
      verify(rec).setSelectedIndex(0);
   }

   @Test
   void otherNullOrUnknownIntentKeepsIndexZero() {
      for(String intent : new String[] { "other", null, "no-such-intent" }) {
         VSChartRecommendation rec = chartRec(
            List.of(info(GraphTypes.CHART_BAR), info(GraphTypes.CHART_LINE)), null);

         WizAutoBindingService.selectTopRecommendation(List.of(rec), intent);
         verify(rec).setSelectedIndex(0);
      }
   }

   @Test
   void nonEmptyPrefInfosBehaviorIsUnchanged() {
      ChartInfo bar = info(GraphTypes.CHART_BAR);
      ChartInfo line = info(GraphTypes.CHART_LINE);
      VSChartRecommendation rec = chartRec(
         List.of(bar, line),
         List.of(new ChartCombinationUtil.ScoredInfo(info(GraphTypes.CHART_BAR), 90),
                 new ChartCombinationUtil.ScoredInfo(info(GraphTypes.CHART_LINE), 10)));

      WizAutoBindingService.selectTopRecommendation(List.of(rec), "trend");
      // chartInfos size (2) + position of the line entry in prefInfos (1)
      verify(rec).setSelectedIndex(3);
   }

   /** The substitute for an unavailable non-chart type goes through the same method. */
   @Test
   void chartAheadOfANonChartRecommendationFollowsTheIntent() {
      VSChartRecommendation rec = chartRec(
         List.of(info(GraphTypes.CHART_BAR), info(GraphTypes.CHART_LINE)), null);
      VSObjectRecommendation gauge = mock(VSGaugeRecommendation.class);

      assertSame(rec, WizAutoBindingService.selectTopRecommendation(List.of(rec, gauge), "trend"));
      verify(rec).setSelectedIndex(1);
   }
}
