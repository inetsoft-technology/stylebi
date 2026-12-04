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
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.PointGeometry;
import inetsoft.graph.scale.TimeScale;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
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
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt makes room for a milestone only when one sits on an end of the time axis, and
 * the room is the marker's own half-size: the diamond is drawn whole and stays on its date.
 * Interior milestones and a Gantt without milestones keep today's range, and an author minimum
 * or maximum is never extended.
 * <p>
 * The bounds are compared in pixels (the plot against the diamonds), not as exact dates, since
 * the generator sizes the room from an estimate of the plot width.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttEdgeMilestoneTest {
   @Test
   void testMilestoneAtAxisStartIsWhole() {
      Plot plot = plot(true, null,
                       row("Build", jan(2), jan(28), jan(2)),
                       row("Test", jan(5), jan(20), jan(12)));
      Rectangle2D bounds = plot.vgraph().getPlotBounds();
      Rectangle2D kickoff = plot.diamond(jan(2));

      assertTrue(plot.time().getStartPadRatio() > 0, "the start makes room for the milestone");
      assertTrue(kickoff.getMinX() >= bounds.getMinX() - 0.5,
                 "the diamond on the first date is not cut off: " + kickoff + " " + bounds);
      // the date stays exact: the diamond is centred on the start of the bar of the same date
      assertEquals(plot.barMinX("Build"), kickoff.getCenterX(), 1,
                   "the diamond stays on its date");
   }

   @Test
   void testMilestoneAtAxisEndIsWhole() {
      // the brief's Gamma milestone on the latest date, 2026-05-01
      Plot plot = plot(true, null,
                       row("Alpha", date(Calendar.MARCH, 2), date(Calendar.MARCH, 20),
                           date(Calendar.MARCH, 10)),
                       row("Beta", date(Calendar.MARCH, 15), date(Calendar.APRIL, 10), null),
                       row("Gamma", date(Calendar.APRIL, 5), date(Calendar.MAY, 1),
                           date(Calendar.MAY, 1)));
      Rectangle2D bounds = plot.vgraph().getPlotBounds();
      Rectangle2D gamma = plot.diamond(date(Calendar.MAY, 1));

      assertEquals(0, plot.time().getStartPadRatio(), 0, "no milestone on the first date");
      assertTrue(gamma.getMaxX() <= bounds.getMaxX() + 0.5,
                 "the diamond on the last date is not cut off: " + gamma + " " + bounds);
      assertEquals(plot.barMaxX("Gamma"), gamma.getCenterX(), 1,
                   "the diamond stays on its date");
   }

   @Test
   void testInteriorMilestonesLeaveRangeUnchanged() {
      Object[][] rows = {
         row("Build", jan(2), jan(28), jan(10)),
         row("Test", jan(5), jan(20), jan(15)),
      };
      Plot interior = plot(true, null, rows);
      // the same rows with no milestone bound: the range as it was before this change
      Plot plain = plot(false, null, rows);

      assertEquals(0, interior.time().getStartPadRatio(), 0);
      assertEquals(plain.time().getEndPadRatio(), interior.time().getEndPadRatio(), 0);
      assertEquals(plain.time().getMin(), interior.time().getMin(), 0,
                   "interior milestones leave the start unchanged");
      assertEquals(plain.time().getMax(), interior.time().getMax(), 0,
                   "interior milestones leave the end unchanged");
   }

   @Test
   void testNoMilestoneFieldUnchanged() {
      // the dates a milestone would sit on, but no milestone bound
      Object[][] rows = {
         row("Build", jan(2), jan(28), jan(2)),
         row("Test", jan(5), jan(20), jan(28)),
      };
      Plot plain = plot(false, null, rows);
      // interior milestones change nothing, so this is the same Gantt as before the change
      Plot interior = plot(true, null,
                           row("Build", jan(2), jan(28), jan(10)),
                           row("Test", jan(5), jan(20), jan(15)));
      Rectangle2D bounds = plain.vgraph().getPlotBounds();

      assertEquals(0, plain.time().getStartPadRatio(), 0, "no room at the start");
      assertEquals(interior.time().getEndPadRatio(), plain.time().getEndPadRatio(), 0,
                   "the end keeps only its pad for the last tick label");
      assertEquals(bounds.getMinX(), plain.barMinX("Build"), 1,
                   "the first bar still starts on the plot's edge");
   }

   @Test
   void testMarkerBiggerThanDefaultStillFits() {
      Object[][] rows = {
         row("Build", jan(2), jan(28), jan(2)),
         row("Test", jan(5), jan(20), jan(28)),
      };
      Plot normal = plot(true, null, rows);
      Plot big = plot(true, g -> ((StaticSizeFrameWrapper) g.due().getSizeFrameWrapper())
         .setSize(12), rows);
      Rectangle2D bounds = big.vgraph().getPlotBounds();
      Rectangle2D first = big.diamond(jan(2));
      Rectangle2D last = big.diamond(jan(28));

      // premise: the configured size reached the marker (the modern default is 10px wide)
      assertTrue(first.getWidth() >= 20, "a bigger marker: " + first);
      assertTrue(big.time().getStartPadRatio() > normal.time().getStartPadRatio(),
                 "the room follows the marker's size");
      assertTrue(first.getMinX() >= bounds.getMinX() - 0.5,
                 "the big first diamond is whole: " + first + " " + bounds);
      assertTrue(last.getMaxX() <= bounds.getMaxX() + 0.5,
                 "the big last diamond is whole: " + last + " " + bounds);
   }

   @Test
   void testEdgeMilestonesWholeWithColorLegend() {
      // long task names make a wide colour legend beside the plot, which the generator's
      // estimate of the plot width does not see
      Object[][] rows = {
         row("Workstream alpha: discovery and planning", jan(2), jan(28), jan(2)),
         row("Workstream beta: build, test and release", jan(5), jan(20), jan(28)),
      };
      Plot plain = plot(true, null, rows);
      Plot colored = plot(true, g -> {
         g.start().setColorField(aesthetic("Task", new CategoricalColorFrameWrapper()));
         g.due().setColorField(aesthetic("Task", new CategoricalColorFrameWrapper()));
      }, rows);

      assertTrue(colored.vgraph().getPlotBounds().getWidth() <
                 plain.vgraph().getPlotBounds().getWidth() - 20,
                 "premise: the legend narrows the plot");
      assertEdgeDiamondsWhole(colored, jan(2), jan(28));
   }

   @Test
   void testEdgeMilestonesWholeWithBoundSize() {
      // a bound Size makes the diamonds up to the frame's largest, and brings a size legend
      Object[][] rows = {
         row("Build", jan(2), jan(28), jan(2)),
         row("Test", jan(5), jan(20), jan(28)),
      };
      Plot sized = plot(true, g ->
         g.due().setSizeField(aesthetic("Task", new CategoricalSizeFrameWrapper())), rows);

      assertEdgeDiamondsWhole(sized, jan(2), jan(28));
   }

   // every diamond on the first or the last date lies inside the plot
   private static void assertEdgeDiamondsWhole(Plot plot, Date first, Date last) {
      Rectangle2D bounds = plot.vgraph().getPlotBounds();
      List<Rectangle2D> edge = new ArrayList<>(plot.diamonds(first));
      edge.addAll(plot.diamonds(last));

      assertFalse(plot.diamonds(first).isEmpty(), "a diamond on the first date");
      assertFalse(plot.diamonds(last).isEmpty(), "a diamond on the last date");

      for(Rectangle2D diamond : edge) {
         assertTrue(diamond.getMinX() >= bounds.getMinX() - 0.5,
                    "not cut off on the left: " + diamond + " " + bounds);
         assertTrue(diamond.getMaxX() <= bounds.getMaxX() + 0.5,
                    "not cut off on the right: " + diamond + " " + bounds);
         assertTrue(diamond.getMinY() >= bounds.getMinY() - 0.5 &&
                    diamond.getMaxY() <= bounds.getMaxY() + 0.5,
                    "inside the plot vertically: " + diamond + " " + bounds);
      }
   }

   @Test
   void testAuthorMinMaxRespected() {
      Object[][] rows = {
         row("Build", jan(2), jan(28), jan(2)),
         row("Test", jan(5), jan(20), jan(28)),
      };
      // the author's bounds sit exactly on the edge milestones: they are still not extended
      long min = jan(2).getTime();
      long max = jan(28).getTime();
      Plot plot = plot(true, g -> {
         g.start().getAxisDescriptor().setMinimum(min);
         g.start().getAxisDescriptor().setMaximum(max);
      }, rows);
      TimeScale time = plot.time();
      time.init(plot.data());

      assertEquals(min, time.getMin(), 0, "the author minimum is kept");
      assertEquals(max, time.getMax(), 0, "the author maximum is kept");
   }

   private record Gantt(GanttVSChartInfo info, VSChartAggregateRef start,
                        VSChartAggregateRef due)
   {
   }

   private record Plot(EGraph graph, VGraph vgraph, DataSet data, String dueName) {
      TimeScale time() {
         return (TimeScale) ((RectCoord) vgraph.getCoordinate()).getYScale();
      }

      // the diamond of the milestone on the date
      Rectangle2D diamond(Date date) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof PointGeometry g &&
               isMilestone(g.getElement()) &&
               date.equals(data.getData(dueName, g.getSubRowIndex())))
            {
               return vo.getBounds();
            }
         }

         return fail("no milestone on " + date);
      }

      // every diamond of a milestone on the date (brushing or several rows can draw more)
      List<Rectangle2D> diamonds(Date date) {
         List<Rectangle2D> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof PointGeometry g &&
               isMilestone(g.getElement()) &&
               date.equals(data.getData(dueName, g.getSubRowIndex())))
            {
               list.add(vo.getBounds());
            }
         }

         return list;
      }

      double barMinX(String task) {
         return bars(task).stream().mapToDouble(Rectangle2D::getMinX).min()
            .orElseThrow(() -> new AssertionError("no bar for " + task));
      }

      double barMaxX(String task) {
         return bars(task).stream().mapToDouble(Rectangle2D::getMaxX).max()
            .orElseThrow(() -> new AssertionError("no bar for " + task));
      }

      private List<Rectangle2D> bars(String task) {
         List<Rectangle2D> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())) &&
               vo.getBounds().getWidth() > 0)
            {
               list.add(vo.getBounds());
            }
         }

         return list;
      }

      private static boolean isMilestone(GraphElement elem) {
         return "true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE));
      }
   }

   private static Plot plot(boolean milestone, Consumer<Gantt> config, Object[]... body) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = agg("Due", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(milestone) {
         gantt.setMilestoneField(due);
         gantt.setRTMilestoneField(due);
      }

      if(config != null) {
         config.accept(new Gantt(gantt, start, due));
      }

      // the Due column is in the data either way, so the two cases plot the same rows
      Object[][] rows = new Object[body.length + 1][];
      rows[0] = new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end),
                               GraphUtil.getName(due) };
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, SIZE);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, SIZE.width, SIZE.height);
      return new Plot(graph, vgraph, gen.getData(), GraphUtil.getName(due));
   }

   private static VSAestheticRef aesthetic(String column, VisualFrameWrapper wrapper) {
      VSChartDimensionRef dim = dim(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   private static Object[] row(String task, Date start, Date end, Date due) {
      return new Object[] { task, start, end, due };
   }

   private static Date jan(int day) {
      return date(Calendar.JANUARY, day);
   }

   private static Date date(int month, int day) {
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

   // short task names: the task column is narrower than the generator's estimate, so the plot
   // is at least as wide as the width the room was sized for
   private static final Dimension SIZE = new Dimension(400, 240);
}
