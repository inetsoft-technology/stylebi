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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.LineGeometry;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.GraphVO;
import inetsoft.graph.visual.LineVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which charts the generator gives a translucent series fill: marked line charts (not step or
 * jump) and line radars, on the visible layer only, unless bars or areas share the plot or the
 * chart draws more than five series.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernSeriesFillTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedLineChartFillsEachSeries() {
      for(VizMark mark : VizMark.values()) {
         GraphGenerator gen = generator(lineChart(GraphTypes.CHART_LINE, 3), mark, null);
         EGraph graph = gen.createEGraph();
         LineElement line = only(lines(graph));

         assertEquals(0.06, line.getSeriesFillAlpha(), 1e-9, mark.toString());
         assertEquals(LegendEntryCount.CROWDED_ABOVE, line.getSeriesFillMax());

         List<LineVO> vos = lineVOs(plot(gen, graph));
         assertEquals(3, vos.size(), "premise: one line per series");
         vos.forEach(vo -> assertTrue(geometry(vo).isSeriesFill(), mark.toString()));
      }
   }

   @Test
   void aClassicLineChartHasNoFill() {
      GraphGenerator gen = generator(lineChart(GraphTypes.CHART_LINE, 3), null, null);
      EGraph graph = gen.createEGraph();

      assertEquals(0, only(lines(graph)).getSeriesFillAlpha());
      lineVOs(plot(gen, graph)).forEach(vo -> assertFalse(geometry(vo).isSeriesFill()));
   }

   @Test
   void sixSeriesDrawNoFill() {
      for(int series = 5; series <= 6; series++) {
         GraphGenerator gen = generator(lineChart(GraphTypes.CHART_LINE, series),
                                        VizMark.MODERN_LIGHT, null);
         List<LineVO> vos = lineVOs(plot(gen, gen.createEGraph()));

         assertEquals(series, vos.size(), "premise: one line per series");

         for(LineVO vo : vos) {
            assertEquals(series <= LegendEntryCount.CROWDED_ABOVE, geometry(vo).isSeriesFill(),
                         series + " series");
         }
      }
   }

   @Test
   void markedStepAndJumpLinesHaveNoFill() {
      for(int type : new int[] { GraphTypes.CHART_STEP, GraphTypes.CHART_JUMP }) {
         EGraph graph = generator(lineChart(type, 3), VizMark.MODERN_LIGHT, null).createEGraph();

         assertFalse(only(lines(graph)).isSeriesFill(), "chart type " + type);
      }
   }

   @Test
   void aMarkedLineBesideBarsHasNoFill() {
      EGraph graph = generator(multiStyle(GraphTypes.CHART_BAR, GraphTypes.CHART_LINE),
                               VizMark.MODERN_LIGHT, null).createEGraph();

      assertTrue(elements(graph).stream().anyMatch(e -> e instanceof IntervalElement),
                 "premise: the bars");
      assertEquals(0, only(lines(graph)).getSeriesFillAlpha());
   }

   @Test
   void aMarkedLineBesideAnAreaHasNoFill() {
      EGraph graph = generator(multiStyle(GraphTypes.CHART_AREA, GraphTypes.CHART_LINE),
                               VizMark.MODERN_LIGHT, null).createEGraph();

      assertTrue(elements(graph).stream().anyMatch(e -> e instanceof AreaElement),
                 "premise: the area");
      lines(graph).forEach(line -> assertFalse(line.isSeriesFill(), "no fill on " + line));
   }

   @Test
   void twoMarkedLineMeasuresBothFill() {
      EGraph graph = generator(multiStyle(GraphTypes.CHART_LINE, GraphTypes.CHART_LINE),
                               VizMark.MODERN_LIGHT, null).createEGraph();
      List<LineElement> lines = lines(graph);

      assertFalse(lines.isEmpty(), "premise: the lines");
      lines.forEach(line -> assertEquals(0.06, line.getSeriesFillAlpha(), 1e-9));
   }

   @Test
   void theBrushingLayerOfAllDataStaysUnfilled() {
      Chart chart = lineChart(GraphTypes.CHART_LINE, 3);
      Object[][] brushed = { chart.rows()[0], chart.rows()[1], chart.rows()[2] };
      List<LineElement> lines = lines(generator(chart, VizMark.MODERN_LIGHT, brushed)
                                         .createEGraph());

      assertEquals(2, lines.size(), "premise: the all-data and the brushed line");

      for(LineElement line : lines) {
         boolean all = line.getVar(0).startsWith(ElementVO.ALL_PREFIX);
         assertEquals(all ? 0 : 0.06, line.getSeriesFillAlpha(), 1e-9, line.getVar(0));
      }
   }

   @Test
   void aMarkedLineRadarFillsItsPolygons() {
      GraphGenerator gen = generator(radar(GraphTypes.CHART_RADAR), VizMark.MODERN_LIGHT, null);
      EGraph graph = gen.createEGraph();

      assertEquals(0.06, only(lines(graph)).getSeriesFillAlpha(), 1e-9);

      List<LineVO> vos = lineVOs(plot(gen, graph));
      assertFalse(vos.isEmpty(), "premise: the radar lines");

      for(LineVO vo : vos) {
         assertTrue(vo.isClosed(), "premise: a closed polygon");
         assertTrue(geometry(vo).isSeriesFill());
      }
   }

   @Test
   void aFilledRadarAddsNoFill() {
      EGraph graph = generator(radar(GraphTypes.CHART_FILL_RADAR), VizMark.MODERN_LIGHT, null)
         .createEGraph();

      assertTrue(elements(graph).stream().anyMatch(e -> e instanceof AreaElement),
                 "premise: the filled radar's area");

      for(GraphElement elem : elements(graph)) {
         if(elem instanceof LineElement line) {
            assertFalse(line.isSeriesFill(), "nothing added to " + line);
         }
      }
   }

   // ---- harness

   private record Chart(VSChartInfo info, Object[][] rows) {
   }

   // a line of Total by Month, one series per value of Series
   private static Chart lineChart(int chartType, int series) {
      VSChartAggregateRef total = agg("Total");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addXField(dim("Month"));
      cinfo.addYField(total);
      VSAestheticRef color = new VSAestheticRef();
      color.setALLDataRef(dim("Series"));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.updateChartType(false);
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Month", "Series", GraphUtil.getName(total) });

      for(int s = 0; s < series; s++) {
         for(int m = 1; m <= 4; m++) {
            rows.add(new Object[] { "M" + m, "S" + s, 10.0 * (s + 1) + m });
         }
      }

      return new Chart(cinfo, rows.toArray(new Object[0][]));
   }

   // a multi-style chart of two measures by Month
   private static Chart multiStyle(int type1, int type2) {
      VSChartAggregateRef a = styled(agg("A"), type1);
      VSChartAggregateRef b = styled(agg("B"), type2);
      DefaultVSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(dim("Month"));
      cinfo.addYField(a);
      cinfo.addYField(b);
      Object[][] rows = {
         { "Month", GraphUtil.getName(a), GraphUtil.getName(b) },
         { "M1", 5.0, 10.0 },
         { "M2", 7.0, 12.0 },
         { "M3", 6.0, 9.0 },
      };

      return new Chart(cinfo, rows);
   }

   // a radar of three measures, two rows
   private static Chart radar(int chartType) {
      RadarVSChartInfo radar = new RadarVSChartInfo();
      VSChartAggregateRef a = agg("A");
      VSChartAggregateRef b = agg("B");
      VSChartAggregateRef c = agg("C");
      radar.addYField(a);
      radar.addYField(b);
      radar.addYField(c);
      radar.setChartType(chartType);
      radar.setRTChartType(chartType);
      radar.updateChartType(false);
      Object[][] rows = {
         { GraphUtil.getName(a), GraphUtil.getName(b), GraphUtil.getName(c) },
         { 1.0, 2.0, 3.0 },
         { 3.0, 2.0, 1.0 },
      };

      return new Chart(radar, rows);
   }

   // with brushed rows, the chart's rows are the all-data
   private static GraphGenerator generator(Chart chart, VizMark mark, Object[][] brushed) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(chart.info());
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      DefaultDataSet all = new DefaultDataSet(chart.rows());

      return brushed == null
         ? GraphGenerator.getGenerator(assemblyInfo, null, all, new VariableTable(), null,
                                       XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(assemblyInfo, all, new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VGraph plot(GraphGenerator gen, EGraph graph) {
      return Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 240);
   }

   private static List<GraphElement> elements(EGraph graph) {
      List<GraphElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         elems.add(graph.getElement(i));
      }

      return elems;
   }

   // the line elements, areas excluded
   private static List<LineElement> lines(EGraph graph) {
      List<LineElement> lines = new ArrayList<>();

      for(GraphElement elem : elements(graph)) {
         if(elem instanceof LineElement line && !(elem instanceof AreaElement)) {
            lines.add(line);
         }
      }

      return lines;
   }

   private static LineElement only(List<LineElement> lines) {
      assertEquals(1, lines.size(), "premise: one line element");
      return lines.get(0);
   }

   private static List<LineVO> lineVOs(VGraph vgraph) {
      List<LineVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof LineVO vo) {
            vos.add(vo);
         }
         else if(vgraph.getVisual(i) instanceof GraphVO sub) {
            vos.addAll(lineVOs(sub.getVGraph()));
         }
      }

      return vos;
   }

   private static LineGeometry geometry(LineVO vo) {
      return (LineGeometry) vo.getGeometry();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }

   private static VSChartAggregateRef styled(VSChartAggregateRef agg, int type) {
      agg.setChartType(type);
      agg.setRTChartType(type);
      return agg;
   }
}
