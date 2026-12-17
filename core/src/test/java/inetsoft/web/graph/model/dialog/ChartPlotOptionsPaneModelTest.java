/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.graph.model.dialog;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartPlotOptionsPaneModelTest {

   private ChartPlotOptionsPaneModel modelFor(int chartType) {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(chartType);
      PlotDescriptor plotDesc = new PlotDescriptor();
      return new ChartPlotOptionsPaneModel(info, plotDesc);
   }

   @Test
   void aModernParetoShowsTheLinePicker() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_PARETO);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(
         info, new PlotDescriptor(), VizContext.of(VizMark.MODERN_LIGHT));
      assertTrue(model.isParetoLineColorVisible());
   }

   @Test
   void aClassicParetoWithoutAColourFieldHidesIt() {
      assertFalse(modelFor(GraphTypes.CHART_PARETO).isParetoLineColorVisible());
   }

   // --- barCornerRadiusVisible ---

   @Test
   void barCornerRadiusVisible_barChart() {
      assertTrue(modelFor(GraphTypes.CHART_BAR).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_intervalChart() {
      assertTrue(modelFor(GraphTypes.CHART_INTERVAL).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_stackedBarChart() {
      assertTrue(modelFor(GraphTypes.CHART_BAR_STACK).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_lineChart() {
      assertFalse(modelFor(GraphTypes.CHART_LINE).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_paretoChart() {
      assertTrue(modelFor(GraphTypes.CHART_PARETO).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_waterfallChart() {
      assertTrue(modelFor(GraphTypes.CHART_WATERFALL).isBarCornerRadiusVisible());
   }

   @Test
   void barCornerRadiusVisible_ganttChart() {
      assertTrue(modelFor(GraphTypes.CHART_GANTT).isBarCornerRadiusVisible());
   }

   @Test
   void theCornerFieldShowsOnAMarkedBoxPlot() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BOXPLOT);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(
         info, new PlotDescriptor(), VizContext.of(VizMark.MODERN_LIGHT));
      assertTrue(model.isBarCornerRadiusVisible());
   }

   @Test
   void andNotOnAClassicOne() {
      assertFalse(modelFor(GraphTypes.CHART_BOXPLOT).isBarCornerRadiusVisible());
   }

   // --- boxCornerOnly (the field's label names the box) ---

   @Test
   void aMarkedBoxPlotNamesTheCornerAfterTheBox() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BOXPLOT);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(
         info, new PlotDescriptor(), VizContext.of(VizMark.MODERN_LIGHT));
      assertTrue(model.isBoxCornerOnly());
   }

   @Test
   void aMarkedBarKeepsTheBarName() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(
         info, new PlotDescriptor(), VizContext.of(VizMark.MODERN_LIGHT));
      assertTrue(model.isBarCornerRadiusVisible());
      assertFalse(model.isBoxCornerOnly());
   }

   @Test
   void aMarkedBarAndBoxPlotKeepsTheBarName() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setMultiStyles(true);
      VSChartAggregateRef bar = new VSChartAggregateRef();
      bar.setChartType(GraphTypes.CHART_BAR);
      VSChartAggregateRef box = new VSChartAggregateRef();
      box.setChartType(GraphTypes.CHART_BOXPLOT);
      info.addYField(bar);
      info.addYField(box);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(
         info, new PlotDescriptor(), VizContext.of(VizMark.MODERN_LIGHT));
      assertTrue(model.isBarCornerRadiusVisible());
      assertFalse(model.isBoxCornerOnly());
   }

   @Test
   void aClassicBoxPlotHasNoBoxName() {
      assertFalse(modelFor(GraphTypes.CHART_BOXPLOT).isBoxCornerOnly());
   }

   // --- barRoundAllCornersVisible ---

   @Test
   void barRoundAllCornersVisible_barChart() {
      assertTrue(modelFor(GraphTypes.CHART_BAR).isBarRoundAllCornersVisible());
   }

   @Test
   void barRoundAllCornersVisible_intervalChart() {
      // Interval charts always round all corners in the rendering engine;
      // the checkbox must be hidden to avoid giving the impression of user control.
      assertFalse(modelFor(GraphTypes.CHART_INTERVAL).isBarRoundAllCornersVisible());
   }

   @Test
   void barRoundAllCornersVisible_stackedBarChart() {
      assertTrue(modelFor(GraphTypes.CHART_BAR_STACK).isBarRoundAllCornersVisible());
   }

   @Test
   void barRoundAllCornersVisible_paretoChart() {
      assertTrue(modelFor(GraphTypes.CHART_PARETO).isBarRoundAllCornersVisible());
   }

   @Test
   void barRoundAllCornersVisible_waterfallChart() {
      // Waterfall always rounds all corners (each segment floats with no zero baseline);
      // the checkbox is hidden, same pattern as interval.
      assertFalse(modelFor(GraphTypes.CHART_WATERFALL).isBarRoundAllCornersVisible());
   }

   @Test
   void barRoundAllCornersVisible_ganttChart() {
      // Gantt bars span between start/end with no zero baseline; rounding is always all-corners
      // and the checkbox is hidden, same pattern as interval and waterfall.
      assertFalse(modelFor(GraphTypes.CHART_GANTT).isBarRoundAllCornersVisible());
   }

   // --- updateChartPlotOptionsPaneModel: barRoundAllCorners save guard ---

   @Test
   void updateModel_setsBarRoundAllCornersTrueForIntervalChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_INTERVAL);
      PlotDescriptor plotDesc = new PlotDescriptor();
      // Stale descriptor value of false (e.g. created before interval support was added)
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      // Simulate the frontend sending barRoundAllCorners=false (checkbox is hidden)
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be forced true for interval charts to match GraphGenerator");
   }

   @Test
   void updateModel_savesBarRoundAllCornersForBarChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(true);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be persisted for bar charts");
   }

   @Test
   void updateModel_savesBarRoundAllCornersFalseForBarChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(true);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertFalse(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners=false should be persisted for bar charts");
   }

   @Test
   void updateModel_savesBarRoundAllCornersForStackedBarChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR_STACK);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(true);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be persisted for stacked bar charts");
   }

   @Test
   void updateModel_savesBarRoundAllCornersFalseForStackedBarChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR_STACK);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(true);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertFalse(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners=false should be persisted for stacked bar charts");
   }

   @Test
   void updateModel_setsBarRoundAllCornersTrueForWaterfallChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_WATERFALL);
      PlotDescriptor plotDesc = new PlotDescriptor();
      // Stale descriptor value of false (e.g. created before waterfall rounding was added)
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      // Frontend sends barRoundAllCorners=false because the checkbox is hidden
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be forced true for waterfall charts to match GraphGenerator");
   }

   @Test
   void updateModel_setsBarRoundAllCornersTrueForGanttChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      // Frontend sends barRoundAllCorners=false because the checkbox is hidden
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be forced true for gantt charts to match GraphGenerator");
   }

   @Test
   void updateModel_savesBarRoundAllCornersForParetoChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_PARETO);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(true);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be persisted for pareto charts");
   }

   @Test
   void updateModel_savesBarRoundAllCornersFalseForParetoChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_PARETO);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarRoundAllCorners(true);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarRoundAllCorners(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertFalse(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners=false should be persisted for pareto charts");
   }

   @Test
   void updateModel_resetsBarRoundAllCornersFalseForLineChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_LINE);
      PlotDescriptor plotDesc = new PlotDescriptor();
      // Stale descriptor value left from when the chart was a different type
      plotDesc.setBarRoundAllCorners(true);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertFalse(plotDesc.isBarRoundAllCorners(),
         "barRoundAllCorners should be reset to false for chart types where rounding doesn't apply");
   }

   // --- smoothLinesVisible ---

   @Test
   void smoothLinesVisible_areaChart() {
      assertTrue(modelFor(GraphTypes.CHART_AREA).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stackedAreaChart() {
      assertTrue(modelFor(GraphTypes.CHART_AREA_STACK).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_lineChart() {
      assertTrue(modelFor(GraphTypes.CHART_LINE).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stackedLineChart() {
      assertTrue(modelFor(GraphTypes.CHART_LINE_STACK).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stepAreaChartHidden() {
      // Step variants render as discrete rectangles; smooth would conflict with step semantics.
      assertFalse(modelFor(GraphTypes.CHART_STEP_AREA).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stepStackedAreaChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_STEP_AREA_STACK).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stepLineChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_STEP).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_stepStackedLineChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_STEP_STACK).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_jumpLineChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_JUMP).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_barChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_BAR).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_pieChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_PIE).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_circularNetworkChart() {
      // Circular network reuses the smoothLines flag to bend chord edges toward the ring centre.
      assertTrue(modelFor(GraphTypes.CHART_CIRCULAR).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_networkChartHidden() {
      // Organic Network has no fixed centroid the curves can pull toward, so the toggle stays
      // hidden until/unless a separate edge-curving algorithm is added for it.
      assertFalse(modelFor(GraphTypes.CHART_NETWORK).isSmoothLinesVisible());
   }

   @Test
   void smoothLinesVisible_treeChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_TREE).isSmoothLinesVisible());
   }

   @Test
   void updateModel_smoothLinesRoundTripsForCircularChart() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_CIRCULAR);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setSmoothLines(false);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setSmoothLines(true);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertTrue(plotDesc.isSmoothLines(),
         "smoothLines should round-trip through the model for circular charts");
   }

   // --- treeLayoutVisible ---

   @Test
   void treeLayoutVisible_treeChart() {
      assertTrue(modelFor(GraphTypes.CHART_TREE).isTreeLayoutVisible());
   }

   @Test
   void treeLayoutVisible_networkChartHidden() {
      // Network charts use ORGANIC layout; orientation is not a meaningful concept.
      assertFalse(modelFor(GraphTypes.CHART_NETWORK).isTreeLayoutVisible());
   }

   @Test
   void treeLayoutVisible_circularChartHidden() {
      // Circular charts use CIRCLE layout; orientation is not a meaningful concept.
      assertFalse(modelFor(GraphTypes.CHART_CIRCULAR).isTreeLayoutVisible());
   }

   @Test
   void treeLayoutVisible_barChartHidden() {
      assertFalse(modelFor(GraphTypes.CHART_BAR).isTreeLayoutVisible());
   }

   @Test
   void treeLayout_defaultsToAuto() {
      ChartPlotOptionsPaneModel model = modelFor(GraphTypes.CHART_TREE);
      assertEquals(PlotDescriptor.TREE_LAYOUT_AUTO, model.getTreeLayout());
   }

   @Test
   void treeLayout_roundTripsThroughDescriptor() {
      String[] values = {
         PlotDescriptor.TREE_LAYOUT_AUTO,
         PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM,
         PlotDescriptor.TREE_LAYOUT_BOTTOM_TOP,
         PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT,
         PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT
      };

      for(String value : values) {
         VSChartInfo info = new VSChartInfo();
         info.setChartType(GraphTypes.CHART_TREE);
         PlotDescriptor plotDesc = new PlotDescriptor();
         plotDesc.setTreeLayout(value);

         ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
         assertEquals(value, model.getTreeLayout(), "model should reflect descriptor value");

         PlotDescriptor target = new PlotDescriptor();
         model.updateChartPlotOptionsPaneModel(info, target);
         assertEquals(value, target.getTreeLayout(),
            "updateChartPlotOptionsPaneModel should write the model value back");
      }
   }

   @Test
   void treeLayout_missingValueKeepsTheDescriptorChoice() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_TREE);
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, new PlotDescriptor());
      model.setTreeLayout(null);

      PlotDescriptor target = new PlotDescriptor();
      model.updateChartPlotOptionsPaneModel(info, target);
      assertEquals(PlotDescriptor.TREE_LAYOUT_AUTO, target.getTreeLayout());

      target.setTreeLayout(PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT);
      model.updateChartPlotOptionsPaneModel(info, target);
      assertEquals(PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT, target.getTreeLayout());
   }

   private ChartPlotOptionsPaneModel roundTripDialog(VSChartInfo info, PlotDescriptor plotDesc) {
      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);
      return model;
   }

   @Test
   void editedRadiusIsWrittenBack() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarCornerRadius(0.3);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setBarCornerRadius(0.15);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertEquals(0.15, plotDesc.getBarCornerRadius(), 1e-9);
   }

   @Test
   void noOpSaveLeavesTheRadiusAlone() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setBarCornerRadius(0.3);

      roundTripDialog(info, plotDesc);

      assertEquals(0.3, plotDesc.getBarCornerRadius(), 1e-9,
                   "opening the dialog and pressing OK must not change the radius");
   }

   @Test
   void uncheckedSmoothLinesIsWrittenBack() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_LINE);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setSmoothLines(true);

      ChartPlotOptionsPaneModel model = new ChartPlotOptionsPaneModel(info, plotDesc);
      model.setSmoothLines(false);
      model.updateChartPlotOptionsPaneModel(info, plotDesc);

      assertFalse(plotDesc.isSmoothLines());
   }

   @Test
   void noOpSaveLeavesSmoothLinesAlone() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_LINE);
      PlotDescriptor plotDesc = new PlotDescriptor();
      plotDesc.setSmoothLines(true);

      roundTripDialog(info, plotDesc);

      assertTrue(plotDesc.isSmoothLines(),
                 "opening the dialog and pressing OK must not change smooth lines");
   }
}
