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
import inetsoft.graph.scale.Scale;
import inetsoft.graph.scale.TimeScale;
import inetsoft.graph.visual.ElementVO;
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
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt row with both baseline values but no drawable bar (a blank End, no Start or
 * End, or a Start = End milestone row) keeps one segment for its strip: a geometry positioned
 * as an ordinary bar of its task, flagged strip-only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBaselineStripOnlyTest {
   @Test
   void testBlankEndWithBaselineKeepsSegment() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            row("T0", jan(5), null, jan(10), jan(3), jan(20), milestone),
            row("T1", jan(5), jan(25), null, jan(3), jan(20), milestone),
         };
         Marks marks = plot(rows, milestone, true, true);
         IntervalGeometry t0 = marks.geometry("T0");
         TimeScale time = marks.timeScale();

         assertTrue(t0.isStripOnly(), "a blank End with a baseline is strip-only" + at);
         assertEquals(time.map(jan(3)), t0.getBaselineFrom(), EPS, at);
         assertEquals(time.map(jan(20)), t0.getBaselineTo(), EPS, at);
         assertFalse(marks.geometry("T1").isStripOnly(), "a row with a bar is not" + at);

         // classic keeps today's rules: no strip-only geometry
         Marks classic = plot(rows, milestone, true, false);
         assertTrue(classic.geometries(null).stream().noneMatch(IntervalGeometry::isStripOnly),
                    "classic" + at);
      }
   }

   @Test
   void testBlankEndWithoutBaselineStillDropped() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            row("T0", jan(5), null, jan(10), null, null, milestone),
            row("T1", jan(5), jan(25), null, jan(3), jan(20), milestone),
         };
         Marks marks = plot(rows, milestone, true, true);

         assertTrue(marks.geometries(null).stream().noneMatch(IntervalGeometry::isStripOnly), at);
         assertTrue(marks.bounds("T0").stream().noneMatch(b -> b.getWidth() > 0),
                    "nothing is drawn for a blank End without a baseline" + at);

         if(milestone) {
            assertEquals(0, marks.geometries("T0").size(), "no bar for a blank End" + at);
         }
      }
   }

   @Test
   void testNoStartOrEndWithBaselineKeepsSegment() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            row("Launch", null, null, null, jan(3), jan(20), milestone),
            row("Prep", null, jan(25), null, jan(4), jan(18), milestone),
            row("Build", jan(5), jan(25), null, jan(3), jan(20), milestone),
            row("Idle", null, null, null, null, null, milestone),
         };
         Marks marks = plot(rows, milestone, true, true);
         TimeScale time = marks.timeScale();
         IntervalGeometry launch = marks.geometry("Launch");

         assertTrue(launch.isStripOnly(), "no Start or End" + at);
         assertEquals(time.map(jan(3)), launch.getBaselineFrom(), EPS, at);
         assertEquals(time.map(jan(20)), launch.getBaselineTo(), EPS, at);
         assertTrue(marks.geometry("Prep").isStripOnly(), "no Start" + at);
         assertFalse(marks.geometry("Build").isStripOnly(), at);
         assertEquals(0, marks.geometries("Idle").size(), "no Start, no baseline" + at);
      }
   }

   @Test
   void testMilestoneRowWithBaselineKeepsDiamondAndSegment() {
      Object[][] rows = {
         { "Build", jan(5), jan(20), null, null, null },
         { "Review", jan(12), jan(12), jan(12), jan(3), jan(20) },
         { "Sign-off", jan(15), jan(15), jan(15), null, null },
      };
      Marks marks = plot(rows, true, true, true);

      assertEquals(1, marks.points("Review"), "the diamond still draws");
      assertEquals(1, marks.geometries("Review").size(), "one segment for the strip");
      assertTrue(marks.geometry("Review").isStripOnly());
      assertEquals(marks.timeScale().map(jan(3)), marks.geometry("Review").getBaselineFrom(), EPS);
      // a milestone row without a baseline is still the diamond only
      assertEquals(1, marks.points("Sign-off"));
      assertEquals(0, marks.geometries("Sign-off").size());
      assertFalse(marks.geometry("Build").isStripOnly());
   }

   @Test
   void testStripOnlyTakesNoExtraSubLane() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         // Launch has no bar in one chart and a bar in the other: its lane is the same
         Object[][] stripOnly = {
            row("Alpha", jan(5), jan(25), null, jan(3), jan(20), milestone),
            row("Launch", null, null, null, jan(3), jan(20), milestone),
         };
         Object[][] withBar = {
            row("Alpha", jan(5), jan(25), null, jan(3), jan(20), milestone),
            row("Launch", jan(5), jan(25), null, jan(3), jan(20), milestone),
         };
         Marks a = plot(stripOnly, milestone, true, true);
         Marks b = plot(withBar, milestone, true, true);

         assertEquals(1, a.bounds("Launch").size(), at);
         assertSameLane(b.bounds("Launch").get(0), a.bounds("Launch").get(0), "Launch" + at);
         assertSameLane(b.bounds("Alpha").get(0), a.bounds("Alpha").get(0), "Alpha" + at);
         assertEquals(a.bounds("Alpha").get(0).getHeight(), a.bounds("Launch").get(0).getHeight(),
                      0.5, "same thickness as a bar" + at);

         // a chart of only strip-only rows has the lanes of one of only bar rows
         Object[][] allStrips = {
            row("A", null, null, null, jan(3), jan(20), milestone),
            row("B", null, null, null, jan(3), jan(20), milestone),
         };
         Object[][] allBars = {
            row("A", jan(3), jan(20), null, jan(3), jan(20), milestone),
            row("B", jan(3), jan(20), null, jan(3), jan(20), milestone),
         };
         Marks strips = plot(allStrips, milestone, true, true);
         Marks bars = plot(allBars, milestone, true, true);

         for(String task : new String[] { "A", "B" }) {
            assertEquals(1, strips.bounds(task).size(), task + at);
            assertTrue(strips.geometry(task).isStripOnly(), task + at);
            assertSameLane(bars.bounds(task).get(0), strips.bounds(task).get(0), task + at);
         }
      }
   }

   @Test
   void testSegmentRuleWithStripOnly() {
      // rows of one task with no bar that differ in a baseline are two segments
      Object[][] differ = {
         { "Launch", null, null, jan(8), jan(1), jan(20) },
         { "Launch", null, null, jan(12), jan(3), jan(22) },
      };
      Marks marks = plot(differ, true, true, true);

      assertEquals(2, marks.geometries("Launch").size());
      assertTrue(marks.geometries("Launch").stream().allMatch(IntervalGeometry::isStripOnly));

      // rows that differ only in the milestone: one segment
      Object[][] same = {
         { "Launch", null, null, jan(8), jan(1), jan(20) },
         { "Launch", null, null, jan(12), jan(1), jan(20) },
      };
      assertEquals(1, plot(same, true, true, true).geometries("Launch").size());

      Object[][] noMilestone = {
         { "Launch", null, null, jan(1), jan(20) },
         { "Launch", null, null, jan(3), jan(22) },
      };
      Marks plain = plot(noMilestone, false, true, true);
      assertEquals(2, plain.geometries("Launch").size());
      assertTrue(plain.geometries("Launch").stream().allMatch(IntervalGeometry::isStripOnly));
   }

   @Test
   void testMilestoneRowsWithBarsBaselineAddNoSegment() {
      // the A1 shape: a task's bar row and its milestone rows, each carrying the same baseline
      Object[][] rows = {
         { "Alpha", jan(2), jan(28), null, jan(1), jan(25) },
         { "Alpha", jan(10), jan(10), jan(10), jan(1), jan(25) },
         { "Alpha", jan(20), jan(20), jan(20), jan(1), jan(25) },
         { "Beta", jan(5), jan(25), null, null, null },
      };
      assertBarUnchanged(rows, true);
   }

   @Test
   void testBlankEndRowsWithBarsBaselineAddNoSegment() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = {
            row("Alpha", jan(2), jan(28), null, jan(1), jan(25), milestone),
            row("Alpha", jan(10), null, jan(10), jan(1), jan(25), milestone),
            row("Alpha", null, jan(20), null, jan(1), jan(25), milestone),
            row("Beta", jan(5), jan(25), null, null, null, milestone),
         };
         assertBarUnchanged(rows, milestone);
      }
   }

   @Test
   void testNoBarRowWithOtherBaselineStaysStripOnly() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            row("Alpha", jan(2), jan(28), null, jan(1), jan(25), milestone),
            row("Alpha", jan(10), null, jan(10), jan(3), jan(22), milestone),
         };
         Marks marks = plot(rows, milestone, true, true);
         List<IntervalGeometry> geoms = marks.geometries("Alpha");

         assertEquals(2, geoms.size(), "a different plan is a segment of its own" + at);
         assertEquals(1, geoms.stream().filter(IntervalGeometry::isStripOnly).count(), at);
      }

      Object[][] milestoneRow = {
         { "Alpha", jan(2), jan(28), null, jan(1), jan(25) },
         { "Alpha", jan(10), jan(10), jan(10), jan(3), jan(22) },
      };
      List<IntervalGeometry> geoms = plot(milestoneRow, true, true, true).geometries("Alpha");
      assertEquals(2, geoms.size());
      assertEquals(1, geoms.stream().filter(IntervalGeometry::isStripOnly).count());
   }

   @Test
   void testMilestoneRowWithBlankProgressAddsNoSegment() {
      // the A1 shape with Progress bound only on the bar row: the milestone rows differ from
      // the bar row in Progress, which is not part of the task
      Object[][] rows = {
         { "Alpha", jan(2), jan(28), null, 0.5, jan(1), jan(25) },
         { "Alpha", jan(10), jan(10), jan(10), null, jan(1), jan(25) },
         { "Alpha", jan(20), jan(20), jan(20), null, jan(1), jan(25) },
         { "Beta", jan(5), jan(25), null, 0.2, null, null },
      };
      Object[][] plainRows = Arrays.stream(rows)
         .map(r -> Arrays.copyOf(r, r.length - 2)).toArray(Object[][]::new);
      Marks marks = plot(rows, true, true, true, true);
      Marks plain = plot(plainRows, true, true, false, true);

      assertEquals(1, marks.geometries("Alpha").size(), "the bar alone");
      assertTrue(marks.geometries(null).stream().noneMatch(IntervalGeometry::isStripOnly));

      for(String task : new String[] { "Alpha", "Beta" }) {
         Rectangle2D expected = plain.bounds(task).get(0);
         Rectangle2D drawn = marks.bounds(task).get(0);
         assertEquals(expected.getY(), drawn.getY(), 0.01, task);
         assertEquals(expected.getHeight(), drawn.getHeight(), 0.01, task);
      }
   }

   @Test
   void testMilestoneRowsOfBaselineOnlyTaskAreOneSegment() {
      // a task with no bar and two Start = End milestones on different dates, one baseline
      Object[][] rows = {
         { "Launch", jan(8), jan(8), jan(8), jan(1), jan(20) },
         { "Launch", jan(12), jan(12), jan(12), jan(1), jan(20) },
         { "Build", jan(5), jan(25), null, jan(3), jan(22) },
      };
      Marks marks = plot(rows, true, true, true);
      Marks bars = plot(new Object[][] {
         { "Launch", jan(1), jan(20), null, jan(1), jan(20) },
         { "Build", jan(5), jan(25), null, jan(3), jan(22) },
      }, true, true, true);

      assertEquals(2, marks.points("Launch"), "both diamonds draw");
      assertEquals(1, marks.geometries("Launch").size(), "one strip-only segment");
      assertTrue(marks.geometry("Launch").isStripOnly());
      assertSameLane(bars.bounds("Launch").get(0), marks.bounds("Launch").get(0), "Launch");
   }

   /**
    * A task's no-bar rows that carry its bar's baseline add no segment: the bars draw as in
    * the chart without the baseline bound, and none is strip-only.
    */
   private static void assertBarUnchanged(Object[][] rows, boolean milestone) {
      String at = at(milestone);
      Object[][] plainRows = Arrays.stream(rows)
         .map(r -> Arrays.copyOf(r, r.length - 2)).toArray(Object[][]::new);
      Marks marks = plot(rows, milestone, true, true);
      Marks plain = plot(plainRows, milestone, false, true);

      assertEquals(plain.geometries("Alpha").size(), marks.geometries("Alpha").size(), at);
      assertTrue(marks.geometries(null).stream().noneMatch(IntervalGeometry::isStripOnly), at);

      for(String task : new String[] { "Alpha", "Beta" }) {
         List<Rectangle2D> drawn = marks.bounds(task).stream()
            .filter(b -> b.getWidth() > 0).toList();
         List<Rectangle2D> expected = plain.bounds(task).stream()
            .filter(b -> b.getWidth() > 0).toList();

         assertEquals(1, drawn.size(), task + at);
         assertEquals(1, expected.size(), task + at);
         assertSameLane(expected.get(0), drawn.get(0), task + at);
      }
   }

   // the lane (position and thickness across the time axis) of two marks is the same
   private static void assertSameLane(Rectangle2D expected, Rectangle2D actual, String msg) {
      assertEquals(expected.getY(), actual.getY(), 0.5, msg + ": " + expected + " " + actual);
      assertEquals(expected.getHeight(), actual.getHeight(), 0.5,
                   msg + ": " + expected + " " + actual);
   }

   private record Marks(DataSet data, VGraph vgraph, EGraph egraph) {
      IntervalGeometry geometry(String task) {
         List<IntervalGeometry> geoms = geometries(task);
         assertEquals(1, geoms.size(), "one bar for " + task);
         return geoms.get(0);
      }

      int points(String task) {
         int count = 0;

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof PointGeometry g &&
               g.getElement() instanceof PointElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())))
            {
               count++;
            }
         }

         return count;
      }

      TimeScale timeScale() {
         for(Scale scale : vgraph.getCoordinate().getScales()) {
            if(scale instanceof TimeScale time) {
               return time;
            }
         }

         fail("no time scale");
         return null;
      }

      List<Rectangle2D> bounds(String task) {
         List<Rectangle2D> list = new ArrayList<>();

         for(ElementVO vo : vos(task)) {
            list.add(vo.getBounds());
         }

         return list;
      }

      List<IntervalGeometry> geometries(String task) {
         List<IntervalGeometry> list = new ArrayList<>();

         for(ElementVO vo : vos(task)) {
            list.add((IntervalGeometry) vo.getGeometry());
         }

         return list;
      }

      private List<ElementVO> vos(String task) {
         List<ElementVO> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               (task == null || task.equals(data.getData("Task", g.getSubRowIndex()))))
            {
               list.add(vo);
            }
         }

         return list;
      }
   }

   private static String at(boolean milestone) {
      return milestone ? " (milestone)" : " (no milestone)";
   }

   // a row: Task, Start, End, [Due], Baseline Start, Baseline End
   private static Object[] row(String task, Object start, Object end, Object due, Object blStart,
                               Object blEnd, boolean milestone)
   {
      return milestone ? new Object[] { task, start, end, due, blStart, blEnd }
         : new Object[] { task, start, end, blStart, blEnd };
   }

   /**
    * Plot a Gantt with both baseline slots bound. The body's columns are Task, Start, End, then
    * Due when milestone, then Baseline Start and Baseline End.
    */
   private static Marks plot(Object[][] body, boolean milestone, boolean baseline,
                             boolean modern)
   {
      return plot(body, milestone, false, baseline, modern);
   }

   /**
    * Plot a Gantt. The body's columns are Task, Start, End, then Due when milestone, then
    * Progress when progress, then Baseline Start and Baseline End when baseline.
    */
   private static Marks plot(Object[][] body, boolean milestone, boolean progress,
                             boolean baseline, boolean modern)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      VSChartAggregateRef prog = progress ? agg("Progress", "Sum") : null;
      VSChartAggregateRef bls = baseline ? agg("BaselineStart", "Min") : null;
      VSChartAggregateRef ble = baseline ? agg("BaselineEnd", "Max") : null;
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

      if(baseline) {
         gantt.setBaselineStartField(bls);
         gantt.setRTBaselineStartField(bls);
         gantt.setBaselineEndField(ble);
         gantt.setRTBaselineEndField(ble);
      }

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));

      if(due != null) {
         header.add(GraphUtil.getName(due));
      }

      if(prog != null) {
         header.add(GraphUtil.getName(prog));
      }

      if(baseline) {
         header.add(GraphUtil.getName(bls));
         header.add(GraphUtil.getName(ble));
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = header.toArray();
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      Dimension size = new Dimension(400, 240);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      return new Marks(gen.getData(), vgraph, graph);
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

   private static final double EPS = 1e-9;
}
