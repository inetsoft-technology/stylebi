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

import inetsoft.graph.*;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.visual.GraphVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85296: a category axis on y is laid out bottom-up, so a largest-to-smallest sort
 * drew the largest bar at the bottom. A chart marked to read its sorts top-down draws the
 * first value of a value or manual order at the top.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartSortReadingOrderTest {
   @Test
   void valueDescendingReadsLargestFirst() {
      assertEquals(List.of("NJ", "NY", "CT"), topDown(state(XConstants.SORT_VALUE_DESC), true));
      // unmarked charts keep the bottom-up layout
      assertEquals(List.of("CT", "NY", "NJ"), topDown(state(XConstants.SORT_VALUE_DESC), false));
   }

   @Test
   void valueAscendingReadsSmallestFirst() {
      assertEquals(List.of("CT", "NY", "NJ"), topDown(state(XConstants.SORT_VALUE_ASC), true));
      assertEquals(List.of("NJ", "NY", "CT"), topDown(state(XConstants.SORT_VALUE_ASC), false));
   }

   @Test
   void manualOrderReadsAsListed() {
      List<String> listed = List.of("NY", "CT", "NJ");
      VSChartDimensionRef dim = state(XConstants.SORT_SPECIFIC);
      dim.setManualOrderList(new ArrayList<>(listed));

      assertEquals(listed, topDown(dim, true));
      assertEquals(List.of("NJ", "CT", "NY"), topDown(dim, false));
   }

   @ParameterizedTest
   @ValueSource(ints = { XConstants.SORT_NONE, XConstants.SORT_ASC, XConstants.SORT_DESC,
                         XConstants.SORT_ORIGINAL })
   void otherOrdersAreNotChanged(int order) {
      assertEquals(topDown(state(order), false), topDown(state(order), true));
   }

   @Test
   void labelAscendingAndDescendingStillDiffer() {
      assertNotEquals(topDown(state(XConstants.SORT_ASC), true),
                      topDown(state(XConstants.SORT_DESC), true));
   }

   @Test
   void verticalBarIsNotChanged() {
      List<String> marked = leftToRight(state(XConstants.SORT_VALUE_DESC), true);

      assertEquals(List.of("NJ", "NY", "CT"), marked);
      assertEquals(leftToRight(state(XConstants.SORT_VALUE_DESC), false), marked);
   }

   @Test
   void facetRowsReadTopDownAtBothLevels() {
      VSChartDimensionRef region = dim("Region", XConstants.SORT_VALUE_DESC);
      VSChartInfo info = bar(true, region, state(XConstants.SORT_VALUE_DESC));
      Object[][] rows = {
         { "Region", "State", "Sum(Qty)" },
         { "East", "CT", 1.0 }, { "East", "NJ", 2.0 },
         { "West", "CA", 30.0 }, { "West", "WA", 40.0 } };

      List<String> labels = labels(plot(info, rows, true), false);

      assertTrue(labels.indexOf("West") < labels.indexOf("East"), labels.toString());
      assertTrue(labels.indexOf("WA") < labels.indexOf("CA"), labels.toString());
      assertTrue(labels.indexOf("NJ") < labels.indexOf("CT"), labels.toString());
   }

   @Test
   void timeSeriesIsNotChanged() {
      VSChartDimensionRef date = state(XConstants.SORT_VALUE_DESC);
      date.setDataType(XSchema.DATE);
      date.setDateLevel(DateRangeRef.YEAR_INTERVAL);
      date.setTimeSeries(true);
      Object[][] rows = {
         { date.getFullName(), "Sum(Qty)" },
         { java.sql.Date.valueOf("2021-01-01"), 20.0 },
         { java.sql.Date.valueOf("2022-01-01"), 30.0 },
         { java.sql.Date.valueOf("2023-01-01"), 10.0 } };
      VSChartInfo info = bar(true, date);

      List<String> marked = allLabels(plot(info, rows, true), false);

      assertFalse(marked.isEmpty());
      assertEquals(allLabels(plot(info, rows, false), false), marked);
   }

   @Test
   void numericBinIsNotChanged() {
      VSChartDimensionRef bin = dim("Range@State", XConstants.SORT_SPECIFIC);
      bin.setManualOrderList(new ArrayList<>(List.of("CT", "NY", "NJ")));

      assertEquals(topDown(bin, false), topDown(bin, true));
   }

   @Test
   void paretoIsNotChanged() {
      VSChartInfo info = bar(true, state(XConstants.SORT_VALUE_DESC));
      info.setChartType(GraphTypes.CHART_PARETO);
      info.setRTChartType(GraphTypes.CHART_PARETO);

      assertEquals(labels(plot(info, rows("State"), false), false),
                   labels(plot(info, rows("State"), true), false));
   }

   @Test
   void markerSurvivesXml() throws Exception {
      PlotDescriptor plot = new PlotDescriptor();
      assertFalse(plot.isSortReadsTopDown());
      plot.setSortReadsTopDown(true);

      PlotDescriptor parsed = parse(plot);
      assertTrue(parsed.isSortReadsTopDown());
      assertTrue(plot.equalsContent(parsed));
      assertTrue(((PlotDescriptor) plot.clone()).isSortReadsTopDown());
      assertFalse(plot.equalsContent(new PlotDescriptor()));
      assertFalse(parse(new PlotDescriptor()).isSortReadsTopDown());
   }

   private static PlotDescriptor parse(PlotDescriptor plot) throws Exception {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      plot.writeXML(writer);
      writer.flush();
      PlotDescriptor parsed = new PlotDescriptor();
      parsed.parseXML(Tool.parseXML(new StringReader(buffer.toString())).getDocumentElement());
      return parsed;
   }

   private static VSChartDimensionRef dim(String name, int order) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      dim.setOrder(order);
      dim.setSortByColValue("Sum(Qty)");
      return dim;
   }

   private static VSChartDimensionRef state(int order) {
      return dim("State", order);
   }

   private static Object[][] rows(String dim) {
      return new Object[][] {
         { dim, "Sum(Qty)" }, { "NY", 20.0 }, { "NJ", 30.0 }, { "CT", 10.0 } };
   }

   private static VSChartInfo bar(boolean horizontal, VSChartDimensionRef... dims) {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      VSChartAggregateRef qty = new VSChartAggregateRef();
      qty.setColumnValue("Qty");
      qty.setDataRef(new BaseField("Qty"));
      qty.setFormula(AggregateFormula.SUM);

      for(VSChartDimensionRef dim : dims) {
         if(horizontal) {
            info.addYField(dim);
         }
         else {
            info.addXField(dim);
         }
      }

      if(horizontal) {
         info.addXField(qty);
      }
      else {
         info.addYField(qty);
      }

      info.updateChartType(false);
      return info;
   }

   private static VGraph plot(VSChartInfo info, Object[][] rows, boolean marked) {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setSortReadsTopDown(marked);
      // the data set sorts each dimension the way a chart query's result is sorted
      List<VSDataRef> dims = new ArrayList<>();

      for(ChartRef[] refs : new ChartRef[][] { info.getRTXFields(), info.getRTYFields() }) {
         for(ChartRef ref : refs) {
            if(ref instanceof VSChartDimensionRef dim) {
               dims.add(dim);
            }
         }
      }

      VSDataSet data = new VSDataSet(new DefaultTableLens(rows), dims.toArray(new VSDataRef[0]));
      EGraph graph = GraphGenerator.getGenerator(
         info, desc, null, null, data, new VariableTable(), XSourceInfo.NONE, null)
         .createEGraph();
      return Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, 400, 400);
   }

   // axis labels of the dimension values, as read from the top (or from the left)
   private static List<String> labels(VGraph graph, boolean horizontal) {
      return allLabels(graph, horizontal).stream()
         .filter(t -> t.matches("[A-Z]{2}|East|West")).distinct().toList();
   }

   private static List<String> allLabels(VGraph graph, boolean horizontal) {
      List<VLabel> labels = new ArrayList<>();
      collectLabels(graph, labels);
      labels.sort(Comparator.comparingDouble(
         (VLabel l) -> horizontal ? l.getBounds().getCenterX() : -l.getBounds().getCenterY()));
      return labels.stream().map(VLabel::getText).filter(Objects::nonNull).toList();
   }

   private static void collectLabels(VGraph graph, List<VLabel> labels) {
      for(int i = 0; i < graph.getAxisCount(); i++) {
         Axis axis = graph.getAxis(i);

         if(axis instanceof DefaultAxis defaultAxis) {
            labels.addAll(Arrays.asList(defaultAxis.getLabels()));
         }
      }

      for(int i = 0; i < graph.getVisualCount(); i++) {
         if(graph.getVisual(i) instanceof GraphVO vo) {
            collectLabels(vo.getVGraph(), labels);
         }
      }
   }

   private static List<String> topDown(VSChartDimensionRef dim, boolean marked) {
      return labels(plot(bar(true, dim), rows(dim.getFullName()), marked), false);
   }

   private static List<String> leftToRight(VSChartDimensionRef dim, boolean marked) {
      return labels(plot(bar(false, dim), rows(dim.getFullName()), marked), true);
   }
}
