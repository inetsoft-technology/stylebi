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
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The task rows of a Gantt can read in data order (the dimension's None/Original sort) or by
 * the earliest Start of each task (the dimension sorted by value on the Start field).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttRowOrderTest {
   // data order Zeta, Alpha, Mid, Beta. Mid has a second segment starting late, so its
   // earliest Start (Jan 5) and its latest Start (Feb 20) order it differently; Beta ties
   // Zeta on Feb 1 and comes after it in the data
   private static final Object[][] ROWS = {
      { "Zeta", date(2, 1), date(2, 10) },
      { "Alpha", date(3, 1), date(3, 15) },
      { "Mid", date(1, 5), date(1, 20) },
      { "Beta", date(2, 1), date(2, 5) },
      { "Mid", date(2, 20), date(2, 25) },
   };

   @Test
   void testAsInDataOrderKeepsRowSequence() {
      for(int order : new int[] { XConstants.SORT_ORIGINAL, XConstants.SORT_NONE }) {
         Rows rows = plot(order, true);

         assertEquals(List.of("Zeta", "Alpha", "Mid", "Beta"), rows.order(),
                      "rows in data order stay in that order (sort " + order + ")");
         rows.assertBarsFollowOrder();
      }

      // the harness does sort: the default ascending order is by name
      assertEquals(List.of("Alpha", "Beta", "Mid", "Zeta"),
                   plot(XConstants.SORT_ASC, true).order());
   }

   @Test
   void testSortByStartDate() {
      Rows rows = plot(XConstants.SORT_VALUE_ASC, true);

      // Mid's earliest Start (Jan 5) leads; Zeta and Beta tie on Feb 1 and keep data order
      assertEquals(List.of("Mid", "Zeta", "Beta", "Alpha"), rows.order());
      rows.assertBarsFollowOrder();

      assertEquals(List.of("Alpha", "Zeta", "Beta", "Mid"),
                   plot(XConstants.SORT_VALUE_DESC, true).order(),
                   "descending puts the latest earliest-Start first, ties still in data order");
   }

   @Test
   void testClassicSortByValueKeepsItsOrder() {
      // classic keeps the dimension's own order and is not reordered by earliest Start. The
      // harness plots raw rows (the live query is what aggregates a by-value sort), so the
      // dimension's own order here is by name; the point is that it is NOT the modern
      // earliest-Start order (Mid, Zeta, Beta, Alpha)
      assertEquals(List.of("Alpha", "Beta", "Mid", "Zeta"),
                   plot(XConstants.SORT_VALUE_ASC, false).order());
   }

   @Test
   void testTaskWithoutStartSortsByBaselineStart() {
      // Gamma and Delta have no Start on any row (baseline only); they order by their earliest
      // Baseline Start (Gamma has two rows, its earliest is Jan 1) among the tasks with a Start
      // order: a task with no Start of any kind still goes last
      Object[][] body = {
         { "Early", date(2, 1), date(2, 10), date(4, 1), date(4, 9) },
         { "Delta", null, null, date(1, 20), date(1, 28) },
         { "Gamma", null, null, date(3, 1), date(3, 9) },
         { "Gamma", null, null, date(1, 1), date(1, 9) },
         { "Blank", null, null, null, null },
      };

      Rows asc = plot(XConstants.SORT_VALUE_ASC, true, body, true);
      assertEquals(List.of("Gamma", "Delta", "Early", "Blank"), asc.order(),
                   "baseline-only tasks sort by their earliest Baseline Start, as the others "
                   + "sort by their Start");
   }

   @Test
   void testTaskWithStartIgnoresBaseline() {
      // the Baseline Start never overrides a Start: Late starts Feb 1 though its baseline
      // began Jan 1, Soon starts Jan 15 though its baseline begins Mar 1
      Object[][] body = {
         { "Late", date(2, 1), date(2, 10), date(1, 1), date(1, 9) },
         { "Soon", date(1, 15), date(1, 20), date(3, 1), date(3, 9) },
      };

      assertEquals(List.of("Soon", "Late"),
                   plot(XConstants.SORT_VALUE_ASC, true, body, true).order());
      assertEquals(List.of("Late", "Soon"),
                   plot(XConstants.SORT_VALUE_DESC, true, body, true).order());
   }

   private record Rows(DataSet data, VGraph vgraph, CategoricalScale scale) {
      // the task names from the top row down
      List<String> order() {
         List<String> list = new ArrayList<>();

         for(Object val : scale.getValues()) {
            list.add((String) val);
         }

         // the Gantt's task scale is reversed so its first value is drawn at the top
         if(scale.isReversed()) {
            Collections.reverse(list);
         }

         return list;
      }

      // the bars are placed on their rows in the scale's order (one way or the other)
      void assertBarsFollowOrder() {
         List<String> order = order();
         double[] centers = new double[order.size()];

         for(int i = 0; i < order.size(); i++) {
            centers[i] = barCenter(order.get(i));
         }

         double sign = Math.signum(centers[1] - centers[0]);
         assertNotEquals(0, sign, "rows are on distinct lines: " + Arrays.toString(centers));

         for(int i = 1; i < centers.length; i++) {
            assertEquals(sign, Math.signum(centers[i] - centers[i - 1]),
                         "bars follow the row order " + order + ": " +
                         Arrays.toString(centers));
         }
      }

      private double barCenter(String task) {
         double sum = 0;
         int count = 0;

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())))
            {
               sum += vo.getBounds().getCenterY();
               count++;
            }
         }

         assertTrue(count > 0, "a bar for " + task);
         return sum / count;
      }
   }

   private static Rows plot(int order, boolean modern) {
      return plot(order, modern, ROWS, false);
   }

   // the body's columns are Task, Start, End, then Baseline Start and End when baseline
   private static Rows plot(int order, boolean modern, Object[][] body, boolean baseline) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Task"));
      dim.setGroupColumnValue("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef bls = baseline ? agg("BaselineStart", "Min") : null;
      VSChartAggregateRef ble = baseline ? agg("BaselineEnd", "Max") : null;
      dim.setOrder(order);

      if(order == XConstants.SORT_VALUE_ASC || order == XConstants.SORT_VALUE_DESC) {
         dim.setSortByColValue(GraphUtil.getName(start));
      }

      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(dim);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { dim });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(baseline) {
         gantt.setBaselineStartField(bls);
         gantt.setRTBaselineStartField(bls);
         gantt.setBaselineEndField(ble);
         gantt.setRTBaselineEndField(ble);
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = baseline ?
         new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end),
                        GraphUtil.getName(bls), GraphUtil.getName(ble) } :
         new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end) };
      System.arraycopy(body, 0, rows, 1, body.length);
      DefaultDataSet data = new DefaultDataSet(rows);
      // the column order the dimension gives, as VSDataSet sets it from the binding
      data.setComparator("Task", dim.createComparator(data));

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      Dimension size = new Dimension(400, 300);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, data, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      CategoricalScale scale = null;

      for(Scale s : graph.getCoordinate().getScales()) {
         String[] fields = s.getFields();

         if(s instanceof CategoricalScale && fields.length > 0 &&
            "Task".equals(fields[fields.length - 1]))
         {
            scale = (CategoricalScale) s;
         }
      }

      assertNotNull(scale, "the task scale");
      return new Rows(gen.getData(), vgraph, scale);
   }

   private static Date date(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month - 1, day);
      return cal.getTime();
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
