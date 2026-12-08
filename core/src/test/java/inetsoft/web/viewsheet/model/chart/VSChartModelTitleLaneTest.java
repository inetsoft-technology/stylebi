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
package inetsoft.web.viewsheet.model.chart;

import inetsoft.graph.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Insets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #83488: the chart model carries the row flag and its cost for the client, and the padding it
 * sends is the layout padding.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelTitleLaneTest {
   // what GraphBuilder copies to the model comes from the chart area, which reads the graph
   @Test
   void theChartAreaCarriesTheRowAndItsCost() {
      EGraph graph = graph(true);
      VGraph lane = layout(graph);
      ChartArea area = new ChartArea(lane, graph, new DefaultDataSet(rows()), null, cinfo());

      assertTrue(area.isTitleLane());
      assertEquals(lane.getTitleLaneNet(), area.getTitleLaneNet(), 0);
      assertTrue(area.getTitleLaneNet() > 0);
   }

   @Test
   void aClassicChartAreaHasNoRow() {
      EGraph graph = graph(false);
      VGraph classic = layout(graph);
      ChartArea area = new ChartArea(classic, graph, new DefaultDataSet(rows()), null, cinfo());

      assertFalse(area.isTitleLane());
      assertEquals(0, area.getTitleLaneNet(), 0);
   }

   @Test
   void theModelDefaultsToNoRowAndKeepsWhatItIsGiven() {
      VSChartModel model = new VSChartModel(assembly(VizMark.MODERN_LIGHT, true),
                                            mock(RuntimeViewsheet.class));

      assertFalse(model.isTitleLane());
      assertEquals(0, model.getTitleLaneHeight(), 0);
      model.setTitleLane(true);
      model.setTitleLaneHeight(6);
      assertTrue(model.isTitleLane());
      assertEquals(6, model.getTitleLaneHeight(), 0);
   }

   // the padding sent equals getLayoutPadding (a y title row owns the top space: no extra 6)
   @Test
   void theModelPaddingIsTheLayoutPadding() {
      ChartVSAssembly lane = assembly(VizMark.MODERN_LIGHT, true);
      ChartVSAssembly noRow = assembly(VizMark.MODERN_LIGHT, false);

      assertEquals(((ChartVSAssemblyInfo) lane.getVSAssemblyInfo()).getLayoutPadding(),
                   new VSChartModel(lane, mock(RuntimeViewsheet.class)).getPadding());
      assertEquals(((ChartVSAssemblyInfo) noRow.getVSAssemblyInfo()).getLayoutPadding(),
                   new VSChartModel(noRow, mock(RuntimeViewsheet.class)).getPadding());
      assertEquals(new Insets(4, 5, 6, 7),
                   new VSChartModel(lane, mock(RuntimeViewsheet.class)).getPadding());
      assertEquals(new Insets(10, 5, 6, 7),
                   new VSChartModel(noRow, mock(RuntimeViewsheet.class)).getPadding());
   }

   private static VSChartInfo cinfo() {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      return cinfo;
   }

   private static ChartVSAssembly assembly(VizMark mark, boolean ytitle) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.setTitleVisible(false);
      info.setPadding(new Insets(4, 5, 6, 7));
      info.getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setVisible(ytitle);
      info.getChartDescriptor().getTitlesDescriptor().getY2TitleDescriptor().setVisible(false);
      return assembly;
   }

   private static VGraph layout(EGraph graph) {
      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows()), 0, 0, 320, 240);
   }

   private static EGraph graph(boolean lane) {
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("State", "Sales"));
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")));
      graph.setTopInset(12);
      graph.getYTitleSpec().setLabel("Sales");
      graph.getYTitleSpec().setLabelGap(4);
      graph.getYTitleSpec().getTextSpec().setRotation(90);
      graph.setYTitleLane(lane);
      graph.setYTitleLaneGap(8);
      graph.setYTitleLaneTopGap(lane ? VGraph.LANE_TITLE_MIN_GAP : 0);
      return graph;
   }

   private static Object[][] rows() {
      return new Object[][] { { "State", "Sales" }, { "A", 10.0 }, { "B", 20.0 }, { "C", 30.0 } };
   }
}
