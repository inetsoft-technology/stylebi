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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83488: the generator sets the title row flags for a marked chart only, and the axis length
 * estimate leaves the 16px y title band out for it (the row takes no width).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphGeneratorTitleLaneFlagTest {
   // the width the estimate takes off for a visible y title (issue criterion 20)
   private static final double CLASSIC_Y_TITLE_BAND = 16;

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedChartGetsTheFlagsAndAClassicOneDoesNot() {
      EGraph marked = generator(VizMark.MODERN_LIGHT, true).createEGraph();
      EGraph classic = generator(null, true).createEGraph();

      assertTrue(marked.isYTitleLane());
      assertEquals(8, marked.getYTitleLaneGap(), "compact: the label gap of the density");
      assertFalse(classic.isYTitleLane());
      assertEquals(0, classic.getYTitleLaneGap());
   }

   @Test
   void aClassicChartDrawsTheRotatedStripAsToday() {
      GraphGenerator gen = generator(null, true);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = inetsoft.graph.Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, 400, 240);

      assertFalse(vgraph.isYTitleLane());
      assertEquals(90, vgraph.getYTitle().getTextSpec().getRotation(), 0);
   }

   // a script's clear() resets the flags, so the chart falls back to the legacy layout
   @Test
   void clearResetsTheFlags() {
      EGraph graph = generator(VizMark.MODERN_LIGHT, true).createEGraph();
      graph.setYTitleLaneTopGap(2);
      graph.clear();

      assertFalse(graph.isYTitleLane());
      assertEquals(0, graph.getYTitleLaneGap());
      assertEquals(0, graph.getYTitleLaneTopGap(), 0);
   }

   // criterion 20: the estimate subtracts no y title band in lane mode, 16 for a classic chart
   @Test
   void theEstimateLeavesOutTheBandInLaneMode() {
      double markedShown = estimate(VizMark.MODERN_LIGHT, true);
      double markedHidden = estimate(VizMark.MODERN_LIGHT, false);
      double classicShown = estimate(null, true);
      double classicHidden = estimate(null, false);

      assertEquals(0, markedHidden - markedShown, 0.01);
      assertEquals(CLASSIC_Y_TITLE_BAND, classicHidden - classicShown, 0.01);
   }

   private static double estimate(VizMark mark, boolean ytitle) {
      GraphGenerator gen = generator(mark, ytitle);
      EGraph graph = gen.createEGraph();
      return gen.estimateAxisLength(((RectCoord) graph.getCoordinate()).getYScale());
   }

   private static GraphGenerator generator(VizMark mark, boolean ytitle) {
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

      Object[][] rows = new Object[5][];
      rows[0] = new Object[] { GraphUtil.getName(store), GraphUtil.getName(total) };

      for(int s = 0; s < 4; s++) {
         rows[s + 1] = new Object[] { "Store " + s, 10.0 * (s + 1) };
      }

      ChartDescriptor descriptor = new ChartDescriptor();
      descriptor.getTitlesDescriptor().getYTitleDescriptor().setVisible(ytitle);
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(descriptor);
      info.setVizMark(mark);

      return GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows), new VariableTable(),
                                         null, XSourceInfo.NONE, new Dimension(400, 240));
   }
}
