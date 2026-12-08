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
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.IntervalGeometry;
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
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt bar carries the normalized fraction of its row's Progress value: the value
 * is read as a fraction 0 to 1, clamped.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttProgressElementTest {
   @Test
   void testFractionIsReadAsZeroToOne() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = {
            row("T0", 0, milestone),
            row("T1", 0.4, milestone),
            row("T2", 1, milestone),
            row("T3", 1.5, milestone),
            row("T4", -5, milestone),
            row("T5", null, milestone),
            row("T6", "x", milestone),
         };
         Marks marks = plot(rows, milestone, true, true);
         String at = milestone ? " (milestone)" : " (no milestone)";

         assertEquals(0, marks.progress("T0"), EPS, "0" + at);
         assertEquals(0.4, marks.progress("T1"), EPS, "0.4" + at);
         assertEquals(1, marks.progress("T2"), EPS, "1" + at);
         assertEquals(1, marks.progress("T3"), EPS, "1.5 is full" + at);
         assertEquals(0, marks.progress("T4"), EPS, "negative is empty" + at);
         assertTrue(Double.isNaN(marks.progress("T5")), "null is a plain bar" + at);
         assertTrue(Double.isNaN(marks.progress("T6")), "non-numeric is a plain bar" + at);
      }
   }

   @Test
   void testValueAboveOneIsFull() {
      // a field stored as 0 to 100 is not rescaled: 40 is full, not 40%
      for(boolean milestone : new boolean[] { false, true }) {
         Marks marks = plot(new Object[][] { row("T0", 40, milestone) }, milestone, true, true);

         assertEquals(1.0, marks.progress("T0"), EPS, "40 is full" + (milestone ? " (milestone)" : " (no milestone)"));
      }
   }

   @Test
   void testProgressNotInTimeScale() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] with = { row("T0", 150, milestone), row("T1", -5, milestone) };
         Object[][] without = { strip(with[0]), strip(with[1]) };
         TimeScale a = plot(with, milestone, true, true).timeScale();
         TimeScale b = plot(without, milestone, false, true).timeScale();

         assertEquals(b.getMin(), a.getMin(), EPS);
         assertEquals(b.getMax(), a.getMax(), EPS);
         assertFalse(Arrays.asList(a.getFields()).contains(PROGRESS_COL),
                     "Progress is not a time scale field");
      }
   }

   @Test
   void testNoProgressChartUnchanged() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8) },
         { "Gamma", jan(5), jan(25), jan(12) },
         { "Gamma", jan(5), jan(25), jan(20) },
         { "Alpha", jan(2), jan(10), jan(6) },
      };
      Marks marks = plot(rows, true, false, true);

      assertEquals(1, marks.bars("Gamma"));
      assertEquals(1, marks.bars("Alpha"));
      assertTrue(marks.allNaN());
      assertNull(marks.bar().getProgressVar());

      Object[][] plain = {
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
      };
      Marks marks2 = plot(plain, false, false, true);

      assertEquals(3, marks2.bars("Gamma"), "no milestone: one bar per row, as before");
      assertTrue(marks2.allNaN());
      assertNull(marks2.bar().getProgressVar());
   }

   @Test
   void testClassicIgnoresProgress() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = { row("T0", 0.4, milestone), row("T1", 1, milestone) };
         Marks marks = plot(rows, milestone, true, false);

         assertEquals(1, marks.bars("T0"));
         assertEquals(1, marks.bars("T1"));
         assertTrue(marks.allNaN(), "classic: no progress");
         assertNull(marks.bar().getProgressVar());
      }
   }

   @Test
   void testDifferentProgressMakesSeparateBars() {
      Object[][] differ = {
         { "Gamma", jan(5), jan(25), jan(8), 0.2 },
         { "Gamma", jan(5), jan(25), jan(12), 0.6 },
      };
      assertEquals(2, plot(differ, true, true, true).bars("Gamma"),
                   "rows differing in Progress are separate bars");

      Object[][] same = {
         { "Gamma", jan(5), jan(25), jan(8), 0.5 },
         { "Gamma", jan(5), jan(25), jan(12), 0.5 },
      };
      Marks marks = plot(same, true, true, true);
      assertEquals(1, marks.bars("Gamma"), "rows differing only in the milestone: one bar");
      assertEquals(0.5, marks.progress("Gamma"), EPS);

      Object[][] noMilestone = {
         { "Gamma", jan(5), jan(25), 0.2 },
         { "Gamma", jan(5), jan(25), 0.6 },
      };
      assertEquals(2, plot(noMilestone, false, true, true).bars("Gamma"));
   }

   @Test
   void testProgressWorksWithoutMilestone() {
      Object[][] rows = { row("T0", 0.25, false), row("T1", 0.75, false) };
      Marks marks = plot(rows, false, true, true);

      assertEquals(0.25, marks.progress("T0"), EPS);
      assertEquals(0.75, marks.progress("T1"), EPS);
      assertEquals(PROGRESS_COL, marks.bar().getProgressVar());
      assertEquals(1, marks.bar().getVarCount(), "Progress is not a bar var");
   }

   @Test
   void testMilestonePointDoesNotTakeProgressVar() {
      Object[][] rows = { row("T0", 0.25, true) };
      Marks marks = plot(rows, true, true, true);
      PointElement point = marks.milestonePoint();

      assertNotNull(point);
      assertEquals(1, point.getVarCount());
      assertEquals(DUE_COL, point.getVar(0));
      assertEquals(1, marks.bar().getVarCount(), "Progress is not a bar var");
   }

   @Test
   void testProgressFraction() {
      assertEquals(0, IntervalElement.progressFraction(0), EPS);
      assertEquals(0.4, IntervalElement.progressFraction(0.4), EPS);
      assertEquals(1, IntervalElement.progressFraction(1), EPS);
      assertEquals(1, IntervalElement.progressFraction(1.5), EPS);
      assertEquals(1, IntervalElement.progressFraction(40), EPS);
      assertEquals(0, IntervalElement.progressFraction(-5), EPS);
      assertTrue(Double.isNaN(IntervalElement.progressFraction(null)));
      assertTrue(Double.isNaN(IntervalElement.progressFraction("x")));
      assertTrue(Double.isNaN(IntervalElement.progressFraction(Double.NaN)));
   }

   private record Marks(DataSet data, VGraph vgraph, EGraph egraph) {
      int bars(String task) {
         return geometries(task).size();
      }

      double progress(String task) {
         List<IntervalGeometry> geoms = geometries(task);
         assertEquals(1, geoms.size(), "one bar for " + task);
         return geoms.get(0).getProgress();
      }

      boolean allNaN() {
         for(IntervalGeometry g : geometries(null)) {
            if(!Double.isNaN(g.getProgress())) {
               return false;
            }
         }

         return true;
      }

      IntervalElement bar() {
         for(int i = 0; i < egraph.getElementCount(); i++) {
            if(egraph.getElement(i) instanceof IntervalElement elem) {
               return elem;
            }
         }

         return null;
      }

      PointElement milestonePoint() {
         for(int i = 0; i < egraph.getElementCount(); i++) {
            GraphElement elem = egraph.getElement(i);

            if(elem instanceof PointElement point &&
               "true".equals(point.getHint(PointElement.HINT_GANTT_MILESTONE)))
            {
               return point;
            }
         }

         return null;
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

      private List<IntervalGeometry> geometries(String task) {
         List<IntervalGeometry> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof ElementVO vo &&
               vo.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               (task == null || task.equals(data.getData("Task", g.getSubRowIndex()))))
            {
               list.add(g);
            }
         }

         return list;
      }
   }

   // a row of a distinct task: Task, Start, End, [Due], Progress
   private static Object[] row(String task, Object progress, boolean milestone) {
      return milestone ? new Object[] { task, jan(5), jan(25), jan(10), progress }
         : new Object[] { task, jan(5), jan(25), progress };
   }

   // the row without its Progress (last) value
   private static Object[] strip(Object[] row) {
      return Arrays.copyOf(row, row.length - 1);
   }

   /**
    * Plot a Gantt. The body's columns are Task, Start, End, then Due when milestone, then
    * Progress when progress.
    */
   private static Marks plot(Object[][] body, boolean milestone, boolean progress,
                             boolean modern)
   {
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

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));

      if(due != null) {
         assertEquals(DUE_COL, GraphUtil.getName(due));
         header.add(DUE_COL);
      }

      if(prog != null) {
         assertEquals(PROGRESS_COL, GraphUtil.getName(prog));
         header.add(PROGRESS_COL);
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
   private static final String DUE_COL = "Max(Due)";
   private static final String PROGRESS_COL = "Sum(Progress)";
}
