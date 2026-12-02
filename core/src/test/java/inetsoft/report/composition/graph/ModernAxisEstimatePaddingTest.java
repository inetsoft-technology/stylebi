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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.Scale;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSDensityDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The X axis length a marked chart estimates for its label rule takes off the chart's own
 * padding, the one the chart is laid out with.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernAxisEstimatePaddingTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void theEstimateTakesOffTheChartsOwnPadding() {
      ChartVSAssemblyInfo seeded = seeded(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo custom = seeded(VizMark.MODERN_LIGHT);
      custom.setPadding(WIDE);
      Insets density = VSDensityDefaults.chartPadding(VizContext.of(seeded));

      double estSeeded = estimate(generator(seeded, stores(10), SIZE));
      double estCustom = estimate(generator(custom, stores(10), SIZE));

      assertEquals(WIDE.left + WIDE.right - density.left - density.right,
                   estSeeded - estCustom, 0.01,
                   "seeded " + estSeeded + ", custom " + estCustom);
   }

   @Test
   void theEstimateMissesTheDrawnPlotByTheSameWithACustomPadding() {
      ChartVSAssemblyInfo seeded = seeded(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo custom = seeded(VizMark.MODERN_LIGHT);
      custom.setPadding(WIDE);

      double[] s = estimateAndPlot(seeded, stores(10), SIZE);
      double[] c = estimateAndPlot(custom, stores(10), SIZE);

      assertEquals(s[0] - s[1], c[0] - c[1], 1,
                   "seeded estimate " + s[0] + " plot " + s[1] +
                   "; custom estimate " + c[0] + " plot " + c[1]);
   }

   @Test
   void labelsTheDrawnPlotCannotHoldFlatTurnTo45() {
      String[] labels = stores(10);
      ChartVSAssemblyInfo seeded = seeded(VizMark.MODERN_LIGHT);
      GraphGenerator probe = generator(seeded, labels, SIZE);
      EGraph graph = probe.createEGraph();
      Scale x = xScale(graph);
      // the estimate's fixed part: the density padding, the Y labels and their gap, any title
      double fixed = SIZE.width -
         probe.estimateAxisLength(((RectCoord) graph.getCoordinate()).getYScale());
      double flatSlot = (widest(x, labels) + ModernLabelRule.GAP_PX) / 2;
      Insets density = VSDensityDefaults.chartPadding(VizContext.of(seeded));
      double extra = WIDE.left + WIDE.right - density.left - density.right;
      // a card the density padding would hold flat, but the chart's padding cannot
      int width = (int) Math.round(labels.length * flatSlot + fixed + extra / 2);
      Dimension size = new Dimension(width, SIZE.height);
      ChartVSAssemblyInfo custom = seeded(VizMark.MODERN_LIGHT);
      custom.setPadding(WIDE);

      double densitySlot = (width - fixed) / labels.length;
      double plotSlot = estimateAndPlot(custom, labels, size)[1] / labels.length;
      assertTrue(densitySlot >= flatSlot, "premise: flat " + densitySlot + " vs " + flatSlot);
      assertTrue(plotSlot < flatSlot, "premise: crowded " + plotSlot + " vs " + flatSlot);

      assertEquals(45, rotation(xScale(generator(custom, labels, size).createEGraph())),
                   "card " + width + ", plot slot " + plotSlot + ", flat slot " + flatSlot);
   }

   @Test
   void aSeededPaddingKeepsTheDensityEstimate() {
      for(String mode : new String[] { "dense", "compact", "comfortable" }) {
         SreeEnv.setProperty("viewsheet.density", mode);
         ChartVSAssemblyInfo seeded = seeded(VizMark.MODERN_LIGHT);
         ChartVSAssemblyInfo unset = seeded(VizMark.MODERN_LIGHT);
         unset.setPadding(null);

         assertEquals(VSDensityDefaults.chartPadding(VizContext.of(seeded)), seeded.getPadding(),
                      mode);
         assertEquals(estimate(generator(unset, stores(10), SIZE)),
                      estimate(generator(seeded, stores(10), SIZE)), 0.01, mode);
      }
   }

   @Test
   void aClassicChartsLabelsIgnoreThePadding() {
      for(int count : new int[] { 3, 30 }) {
         ChartVSAssemblyInfo classic = seeded(null);
         ChartVSAssemblyInfo custom = seeded(null);
         custom.setPadding(WIDE);
         int expected = count > 3 ? 90 : 0;

         assertEquals(new Insets(10, 10, 10, 10), classic.getPadding());
         assertEquals(expected,
                      rotation(xScale(generator(classic, stores(count), SIZE).createEGraph())));
         assertEquals(expected,
                      rotation(xScale(generator(custom, stores(count), SIZE).createEGraph())));
      }
   }

   private static final Dimension SIZE = new Dimension(400, 240);
   private static final Insets WIDE = new Insets(12, 60, 12, 60);

   // the estimate for the chart's Y scale, as the label rule asks for it
   private static double estimate(GraphGenerator gen) {
      EGraph graph = gen.createEGraph();
      return gen.estimateAxisLength(((RectCoord) graph.getCoordinate()).getYScale());
   }

   // the estimate, and the plot width laid out inside the chart's padding, as VGraphPair does
   private static double[] estimateAndPlot(ChartVSAssemblyInfo info, String[] labels,
                                           Dimension size)
   {
      GraphGenerator gen = generator(info, labels, size);
      EGraph graph = gen.createEGraph();
      double estimate = gen.estimateAxisLength(((RectCoord) graph.getCoordinate()).getYScale());
      Insets pad = info.getLayoutPadding();
      int width = size.width - pad.left - pad.right;
      int height = size.height - pad.top - pad.bottom;
      graph.getCoordinate().setLayoutSize(new DimensionD(width, height));
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, width, height);
      return new double[] { estimate, vgraph.getPlotBounds().getWidth() };
   }

   // the widest label the rule measures, after the length limit
   private static double widest(Scale x, String[] labels) {
      Font font = x.getAxisSpec().getTextSpec().getFont();
      double limit = ModernLabelRule.limitPx(font);
      double widest = 0;

      for(String label : labels) {
         widest = Math.max(widest, Math.min(limit, GTool.stringWidth(new String[] { label }, font)));
      }

      return widest;
   }

   private static Scale xScale(EGraph graph) {
      return ((RectCoord) graph.getCoordinate()).getXScale();
   }

   private static int rotation(Scale scale) {
      return (int) scale.getAxisSpec().getTextSpec().getRotation();
   }

   // a bar chart info created as a new chart is: stamped, then seeded
   private static ChartVSAssemblyInfo seeded(VizMark mark) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(barInfo());
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(mark);
      info.initDefaultFormat();
      return info;
   }

   private static GraphGenerator generator(ChartVSAssemblyInfo info, String[] labels,
                                           Dimension size)
   {
      VSChartInfo cinfo = info.getVSChartInfo();
      Object[][] rows = new Object[labels.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(cinfo.getXField(0)),
                               GraphUtil.getName(cinfo.getYField(0)) };

      for(int i = 0; i < labels.length; i++) {
         rows[i + 1] = new Object[] { labels[i], 40.0 + i % 3 * 10 };
      }

      return GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, size);
   }

   private static VSChartInfo barInfo() {
      VSChartDimensionRef store = new VSChartDimensionRef(new BaseField("Store"));
      store.setGroupColumnValue("Store");
      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      cinfo.addXField(store);
      cinfo.addYField(total);
      cinfo.updateChartType(false);
      return cinfo;
   }

   private static String[] stores(int count) {
      String[] names = new String[count];

      for(int i = 0; i < count; i++) {
         names[i] = String.format("Store %02d", i + 1);
      }

      return names;
   }
}
