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
package inetsoft.report.composition.region;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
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
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The modern Gantt bar tooltip adds a "Progress" line read the same way the bar paints it: the
 * value is a fraction 0 to 1, clamped (0.4 is 40%, above 1 is 100%, below 0 is 0%).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttProgressTooltipTest {
   @Test
   void testTooltipShowsProgressLine() {
      String tip = tip(plot(new Object[][] { row("T0", 0.4) }, null), "T0");
      assertTrue(tip.contains(PROGRESS_LINE + "40%"), tip);
   }

   @Test
   void testTooltipClampsProgress() {
      String over = tip(plot(new Object[][] { row("T0", 1.5) }, null), "T0");
      assertTrue(over.contains(PROGRESS_LINE + "100%"), over);

      String under = tip(plot(new Object[][] { row("T0", -5) }, null), "T0");
      assertTrue(under.contains(PROGRESS_LINE + "0%"), under);
   }

   @Test
   void testNoProgressLineWhenBlank() {
      for(Object blank : new Object[] { null, "x" }) {
         String tip = tip(plot(new Object[][] { row("T0", blank) }, null), "T0");
         assertFalse(tip.contains("Progress"), tip);
      }
   }

   @Test
   void testNoProgressBoundHasNoProgressLine() {
      Object[][] rows = { { "T0", jan(5), jan(25), jan(10) } };
      String tip = tip(plot(rows, null), "T0");
      assertFalse(tip.contains("Progress"), tip);
      assertTrue(tip.contains("T0"), tip);
   }

   @Test
   void testCustomTooltipIndicesUnchanged() {
      // list order: Task {0}, Start {1}, End {2}, Milestone {3}, then Progress {4}
      String tipfmt = "{0}|{3}";
      String with = tip(plot(new Object[][] { row("T0", 0.4) }, tipfmt), "T0");
      Object[][] noProgress = { { "T0", jan(5), jan(25), jan(10) } };
      String without = tip(plot(noProgress, tipfmt), "T0");

      assertTrue(with.contains("T0|"), with);
      assertEquals(without.replaceAll("[^|]*$", ""), with.replaceAll("[^|]*$", ""));

      String last = tip(plot(new Object[][] { row("T0", 0.4) }, "{0}|{4}"), "T0");
      assertTrue(last.contains("T0|0.4"), last);
   }

   private static String tip(Plot plot, String task) {
      for(int i = 0; i < plot.vgraph.getVisualCount(); i++) {
         if(plot.vgraph.getVisual(i) instanceof ElementVO vo &&
            vo.getGeometry() instanceof IntervalGeometry g &&
            g.getElement() instanceof IntervalElement &&
            task.equals(plot.data.getData("Task", g.getSubRowIndex())))
         {
            IndexedSet<String> palette = new IndexedSet<>();
            PlotArea area = new PlotArea(plot.vgraph, plot.vgraph, plot.egraph,
                                         new Rectangle2D.Double(0, 0, 400, 240),
                                         new AffineTransform(), palette, plot.chartInfo, false,
                                         "chart");
            ChartToolTip tooltip = area.getToolTip(vo, -1, plot.vgraph, false, null);
            return tooltip.getTooltip(palette);
         }
      }

      fail("no bar for " + task);
      return null;
   }

   private record Plot(DataSet data, VGraph vgraph, EGraph egraph, ChartInfo chartInfo) {
   }

   // Task, Start, End, Due, Progress
   private static Object[] row(String task, Object progress) {
      return new Object[] { task, jan(5), jan(25), jan(10), progress };
   }

   /**
    * Plot a modern Gantt. The body's columns are Task, Start, End, Due, then Progress when
    * the Progress is bound. The Progress is bound when the body has five columns.
    */
   private static Plot plot(Object[][] body, String tooltip) {
      boolean progress = body[0].length > 4;
      boolean milestone = body[0].length > 3;
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      VSChartAggregateRef prog = progress ? agg("Progress", "Sum") : null;
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(due != null) {
         gantt.setMilestoneField(due);
         gantt.setRTMilestoneField(due);
      }

      if(prog != null) {
         gantt.setProgressField(prog);
         gantt.setRTProgressField(prog);
      }

      if(tooltip != null) {
         gantt.setToolTip(tooltip);
      }

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));

      if(due != null) {
         header.add(GraphUtil.getName(due));
      }

      if(prog != null) {
         header.add(GraphUtil.getName(prog));
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = header.toArray();
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);

      Dimension size = new Dimension(400, 240);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      return new Plot(gen.getData(), vgraph, graph, gantt);
   }

   private static Date jan(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.JANUARY, day);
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

   private static final String PROGRESS_LINE = "Progress" + ChartToolTip.COLON;
}
