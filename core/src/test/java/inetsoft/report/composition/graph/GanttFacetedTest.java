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
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.PointGeometry;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.VisualObject;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A Gantt with a dimension on X facets the plot by that dimension, one cell per value, each
 * holding the task rows. Every segment keeps its bar in every cell, however many tasks and
 * cells there are.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttFacetedTest {
   @Test
   void testEveryBarDrawnWhenFaceted() {
      for(boolean modern : new boolean[] { true, false }) {
         int[] counts = { 2, 3, 6, 8 };

         for(int tasks : counts) {
            assertEquals(tasks * 2, bars(tasks, modern),
                         "bars, " + tasks + " tasks x 2 months, modern=" + modern);
         }
      }
   }

   @Test
   void testEveryBarDrawnWhenTasksAreSparseAcrossCells() {
      // each task starts in one month only, so the cells hold different tasks; the last tasks
      // in the data share the first month
      String[] month = { "M0", "M0", "M1", "M2", "M3", "M0", "M0" };

      for(boolean modern : new boolean[] { true, false }) {
         Object[][] rows = new Object[month.length][];

         for(int t = 0; t < month.length; t++) {
            int m = Integer.parseInt(month[t].substring(1));
            rows[t] = new Object[] { "T" + t, month[t], day(m, 1 + t), day(m, 20 + t) };
         }

         assertEquals(month.length, bars(rows, modern), "sparse cells, modern=" + modern);
      }
   }

   @Test
   void testBarsStayInsideThePlotWithMilestoneAndMissingDates() {
      // like a project plan: a milestone-only task (no Start/End) and a task with no dates at
      // all sit among tasks starting in different months
      Object[][] rows = {
         { "API", "M0", day(0, 12), day(1, 28), day(1, 28) },
         { "Cloud", "M0", day(0, 1), day(0, 20), null },
         { "Library", "M1", day(1, 2), day(2, 20), day(2, 20) },
         { "Launch", "M3", null, null, day(3, 25) },
         { "Testing", "M2", day(2, 3), day(3, 10), day(3, 10) },
         { "Research", "M0", day(0, 1), day(0, 10), null },
         { "Wireframes", "M0", null, null, null },
      };

      for(boolean modern : new boolean[] { true, false }) {
         List<Rectangle2D> bounds = new ArrayList<>();
         int n = bars(rows, modern, true, bounds);

         assertEquals(5, n, "bars, modern=" + modern);

         // the cells line up: the plot of each cell spans the same rows, so the rows of one task
         // are on the same line across the cells and none is clipped short
         Rectangle2D first = plots.get(0);

         for(Rectangle2D plot : plots) {
            assertEquals(first.getY(), plot.getY(), 0.5, "cell plot top, modern=" + modern);
            assertEquals(first.getHeight(), plot.getHeight(), 0.5,
                         "cell plot height, modern=" + modern);
         }

         assertTrue(outside.isEmpty(), "bars clipped by their cell, modern=" + modern + ": " + outside);

         for(Rectangle2D b : bounds) {
            assertTrue(b.getWidth() > 0 && b.getHeight() > 4, "visible bar " + b);
         }
      }
   }

   @Test
   void testEveryBarDrawnWhenTheFacetIsADateLevel() {
      // Month(Date Range) on X: the cells are the months a task starts in
      Object[][] rows = {
         { "API", day(0, 1), day(0, 12), day(1, 28), day(1, 28) },
         { "Cloud", day(0, 1), day(0, 1), day(0, 20), null },
         { "Library", day(1, 1), day(1, 2), day(2, 20), day(2, 20) },
         { "Launch", day(3, 1), null, null, day(3, 25) },
         { "Testing", day(2, 1), day(2, 3), day(3, 10), day(3, 10) },
         { "Research", day(0, 1), day(0, 1), day(0, 10), null },
         { "Wireframes", day(0, 1), day(0, 2), day(0, 15), null },
      };

      for(boolean modern : new boolean[] { true, false }) {
         List<Rectangle2D> bounds = new ArrayList<>();
         dateFacet = true;

         try {
            assertEquals(6, bars(rows, modern, true, bounds), "bars, modern=" + modern);
            assertTrue(outside.isEmpty(), "bars clipped by their cell: " + outside);
         }
         finally {
            dateFacet = false;
         }
      }
   }

   private static boolean dateFacet;

   private static int bars(int tasks, boolean modern) {
      Object[][] body = new Object[tasks * 2][];
      int n = 0;

      for(int m = 0; m < 2; m++) {
         for(int t = 0; t < tasks; t++) {
            body[n++] = new Object[] { "T" + t, "M" + m, day(m, 1 + t), day(m, 10 + t) };
         }
      }

      return bars(body, modern);
   }

   private static int bars(Object[][] body, boolean modern) {
      return bars(body, modern, false, null);
   }

   private static int bars(Object[][] body, boolean modern, boolean milestone,
                           List<Rectangle2D> bounds)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartDimensionRef month = dim("Month");

      if(dateFacet) {
         month.setDateLevel(XConstants.MONTH_DATE_GROUP);
         month.setDataType(XSchema.TIME_INSTANT);
      }

      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addXField(month);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTXFields(new ChartRef[] { month });
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;

      if(due != null) {
         gantt.setMilestoneField(due);
         gantt.setRTMilestoneField(due);
         start.setColorField(aesthetic("Task"));
         due.setColorField(aesthetic("Task"));
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = due != null
         ? new Object[] { "Task", GraphUtil.getName(month), GraphUtil.getName(start), GraphUtil.getName(end),
                          GraphUtil.getName(due) }
         : new Object[] { "Task", GraphUtil.getName(month), GraphUtil.getName(start), GraphUtil.getName(end) };
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      Dimension size = new Dimension(880, 540);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      int count = 0;
      outside = new ArrayList<>();
      findOutside(vgraph);
      plots = new ArrayList<>();
      collectPlots(vgraph);

      // the facet cells hold their marks in nested graphs
      for(VisualObject v : GTool.getVOs(vgraph)) {
         if(v instanceof ElementVO vo &&
            vo.getGeometry() instanceof IntervalGeometry g &&
            g.getElement() instanceof IntervalElement)
         {
            count++;

            if(bounds != null) {
               bounds.add(vo.getBounds());
            }
         }
      }

      return count;
   }

   // the plot bounds of the facet cells
   private static List<Rectangle2D> plots;

   private static void collectPlots(VGraph g) {
      for(int i = 0; i < g.getVisualCount(); i++) {
         if(g.getVisual(i) instanceof inetsoft.graph.visual.GraphVO gv) {
            plots.add(gv.getVGraph().getPlotBounds());
         }
      }
   }

   // bars drawn outside the plot bounds of their cell are clipped away
   private static List<String> outside;

   private static void findOutside(VGraph g) {
      Rectangle2D plot = g.getPlotBounds();
      Rectangle2D area = new Rectangle2D.Double(plot.getX() - 1, plot.getY() - 1,
                                                plot.getWidth() + 2, plot.getHeight() + 2);

      for(int i = 0; i < g.getVisualCount(); i++) {
         var v = g.getVisual(i);

         if(v instanceof inetsoft.graph.visual.GraphVO gv) {
            findOutside(gv.getVGraph());
         }
         else if(v instanceof inetsoft.graph.visual.BarVO bar && !area.contains(bar.getBounds())) {
            outside.add(bar.getBounds() + " not in " + plot);
         }
      }
   }

   private static VSAestheticRef aesthetic(String column) {
      VSChartDimensionRef dim = dim(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      return ref;
   }

   private static Date day(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
