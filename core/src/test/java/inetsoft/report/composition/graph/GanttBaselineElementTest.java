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
import java.lang.reflect.Method;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt bar carries its row's Baseline Start and End, mapped through the bar's own
 * time scale, and the time scale covers the baseline dates.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBaselineElementTest {
   @Test
   void testBaselineReadPerRow() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = {
            row("T0", jan(3), jan(20), milestone),
            row("T1", jan(8), jan(28), milestone),
         };
         Marks marks = plot(rows, milestone, true, true, true);
         TimeScale time = marks.timeScale();
         String at = at(milestone);

         assertEquals(time.map(jan(3)), marks.geometry("T0").getBaselineFrom(), EPS, "T0 from" + at);
         assertEquals(time.map(jan(20)), marks.geometry("T0").getBaselineTo(), EPS, "T0 to" + at);
         assertEquals(time.map(jan(8)), marks.geometry("T1").getBaselineFrom(), EPS, "T1 from" + at);
         assertEquals(time.map(jan(28)), marks.geometry("T1").getBaselineTo(), EPS, "T1 to" + at);
         assertEquals(BL_START_COL, marks.bar().getBaselineStartVar(), at);
         assertEquals(BL_END_COL, marks.bar().getBaselineEndVar(), at);
         assertFalse(marks.geometry("T0").isStripOnly(), at);
      }
   }

   @Test
   void testBaselineColorAndFollowFromInfo() {
      Object[][] rows = { row("T0", jan(3), jan(20), false) };
      Marks marks = plot(rows, false, true, true, true,
                         g -> { g.setBaselineColor(Color.RED); g.setBaselineFollowsBar(true); });

      assertEquals(Color.RED, marks.bar().getBaselineColor());
      assertTrue(marks.bar().isBaselineFollowsBar());

      Marks plain = plot(rows, false, true, true, true);
      assertNull(plain.bar().getBaselineColor(), "null is the default gray");
      assertFalse(plain.bar().isBaselineFollowsBar());
   }

   @Test
   void testBaselineJoinsTimeScale() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         // a baseline that starts before every Start and ends after every End
         Object[][] wide = { row("T0", dec(20), feb(10), milestone) };
         TimeScale time = plot(wide, milestone, true, true, true).timeScale();

         assertTrue(Arrays.asList(time.getFields()).contains(BL_START_COL), at);
         assertTrue(Arrays.asList(time.getFields()).contains(BL_END_COL), at);
         assertTrue(time.getMin() <= time.map(dec(20)) + EPS, "min covers the baseline start" + at);
         assertTrue(time.getMax() >= time.map(feb(10)) - EPS, "max covers the baseline end" + at);

         // a baseline inside the actual range leaves the range unchanged
         Object[][] inside = { row("T0", jan(8), jan(20), milestone) };
         TimeScale a = plot(inside, milestone, true, true, true).timeScale();
         TimeScale b = plot(new Object[][] { strip(inside[0]) }, milestone, false, false, true)
            .timeScale();

         assertEquals(b.getMin(), a.getMin(), EPS, at);
         assertEquals(b.getMax(), a.getMax(), EPS, at);
         assertFalse(Arrays.asList(a.getFields()).contains(PROGRESS_COL), at);
      }
   }

   @Test
   void testTimeTargetStaysOnStart() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = { row("T0", dec(20), feb(10), milestone) };
         Marks marks = plot(rows, milestone, true, true, true);

         assertEquals(START_COL, ((GanttGraphGenerator) marks.gen()).getTimeTargetField(),
                      at(milestone));
      }
   }

   @Test
   void testOneSlotAloneIsNaN() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            startOnly(row("T0", jan(3), jan(20), milestone)),
            startOnly(row("T1", jan(8), jan(28), milestone)),
         };
         Marks marks = plot(rows, milestone, true, false, true);
         Marks none = plot(new Object[][] {
            strip(row("T0", jan(3), jan(20), milestone)),
            strip(row("T1", jan(8), jan(28), milestone)) }, milestone, false, false, true);

         assertTrue(marks.allNaN(), at);
         assertNull(marks.bar().getBaselineStartVar(), at);
         assertNull(marks.bar().getBaselineEndVar(), at);
         assertEquals(none.bars(null), marks.bars(null), "bar count unchanged" + at);
      }
   }

   @Test
   void testOneSlotAloneDoesNotWidenAxis() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         // dates outside the actual range, which would widen the axis if they joined it
         Object[] full = row("T0", dec(20), feb(10), milestone);
         TimeScale none = plot(new Object[][] { strip(full) }, milestone, false, false, true)
            .timeScale();
         TimeScale startAlone = plot(new Object[][] { startOnly(full) }, milestone, true, false,
                                     true).timeScale();
         TimeScale endAlone = plot(new Object[][] { endOnly(full) }, milestone, false, true,
                                   true).timeScale();

         assertEquals(none.getMin(), startAlone.getMin(), EPS, "start alone, min" + at);
         assertEquals(none.getMax(), startAlone.getMax(), EPS, "start alone, max" + at);
         assertEquals(none.getMin(), endAlone.getMin(), EPS, "end alone, min" + at);
         assertEquals(none.getMax(), endAlone.getMax(), EPS, "end alone, max" + at);
      }
   }

   @Test
   void testOneSlotAloneDoesNotSplitBars() {
      // rows of one task, Start and End that differ in the milestone and in a lone Baseline
      // Start: the half-bound baseline draws nothing, so it does not make separate bars
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8), jan(1) },
         { "Gamma", jan(5), jan(25), jan(12), jan(3) },
      };
      Marks marks = plot(rows, true, true, false, true);

      assertEquals(1, marks.bars("Gamma"));
      assertTrue(marks.allNaN());
   }

   @Test
   void testNoBaselineChartUnchanged() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8) },
         { "Gamma", jan(5), jan(25), jan(12) },
         { "Gamma", jan(5), jan(25), jan(20) },
         { "Alpha", jan(2), jan(10), jan(6) },
      };
      Marks marks = plot(rows, true, false, false, true);

      assertEquals(1, marks.bars("Gamma"));
      assertEquals(1, marks.bars("Alpha"));
      assertTrue(marks.allNaN());
      assertNull(marks.bar().getBaselineStartVar());
      assertNull(marks.bar().getBaselineEndVar());
      assertEquals(List.of(START_COL, END_COL, DUE_COL),
                   Arrays.asList(marks.timeScale().getFields()));

      Object[][] plain = {
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
      };
      Marks marks2 = plot(plain, false, false, false, true);

      assertEquals(3, marks2.bars("Gamma"), "no milestone: one bar per row, as before");
      assertTrue(marks2.allNaN());
      assertEquals(List.of(START_COL, END_COL), Arrays.asList(marks2.timeScale().getFields()));
   }

   @Test
   void testClassicIgnoresBaseline() {
      for(boolean milestone : new boolean[] { false, true }) {
         String at = at(milestone);
         Object[][] rows = {
            row("T0", dec(20), feb(10), milestone),
            row("T1", jan(8), jan(28), milestone),
         };
         Marks marks = plot(rows, milestone, true, true, false);
         Marks none = plot(new Object[][] { strip(rows[0]), strip(rows[1]) }, milestone,
                           false, false, false);

         assertEquals(1, marks.bars("T0"), at);
         assertEquals(1, marks.bars("T1"), at);
         assertTrue(marks.allNaN(), "classic: no baseline" + at);
         assertNull(marks.bar().getBaselineStartVar(), at);
         assertNull(marks.bar().getBaselineEndVar(), at);
         assertEquals(none.timeScale().getMin(), marks.timeScale().getMin(), EPS,
                      "classic axis unchanged" + at);
         assertEquals(none.timeScale().getMax(), marks.timeScale().getMax(), EPS,
                      "classic axis unchanged" + at);
      }
   }

   @Test
   void testDifferentBaselineMakesSeparateBars() {
      Object[][] differ = {
         { "Gamma", jan(5), jan(25), jan(8), jan(1), jan(20) },
         { "Gamma", jan(5), jan(25), jan(12), jan(3), jan(22) },
      };
      assertEquals(2, plot(differ, true, true, true, true).bars("Gamma"),
                   "rows differing in a baseline are separate bars");

      Object[][] same = {
         { "Gamma", jan(5), jan(25), jan(8), jan(1), jan(20) },
         { "Gamma", jan(5), jan(25), jan(12), jan(1), jan(20) },
      };
      Marks marks = plot(same, true, true, true, true);
      assertEquals(1, marks.bars("Gamma"), "rows differing only in the milestone: one bar");
      assertEquals(marks.timeScale().map(jan(1)), marks.geometry("Gamma").getBaselineFrom(), EPS);

      Object[][] noMilestone = {
         { "Gamma", jan(5), jan(25), jan(1), jan(20) },
         { "Gamma", jan(5), jan(25), jan(3), jan(22) },
      };
      assertEquals(2, plot(noMilestone, false, true, true, true).bars("Gamma"));
   }

   @Test
   void testBaselineNotAVarAndNotMilestoneColumn() throws Exception {
      Object[][] rows = { row("T0", jan(3), jan(20), true) };
      Marks marks = plot(rows, true, true, true, true);
      PointElement point = marks.milestonePoint();
      IntervalElement bar = marks.bar();

      assertNotNull(point);
      assertEquals(1, point.getVarCount());
      assertEquals(DUE_COL, point.getVar(0));
      assertEquals(1, bar.getVarCount(), "the baseline is not a bar var");
      assertEquals(START_COL, bar.getVar(0));

      Method method = GraphGenerator.class.getDeclaredMethod(
         "getGanttMilestoneColumns", GraphElement.class, PointElement.class, String[].class);
      method.setAccessible(true);
      @SuppressWarnings("unchecked")
      Set<String> cols = (Set<String>) method.invoke(marks.gen(), bar, point, new String[] {
         START_COL, END_COL, DUE_COL, null, BL_START_COL, BL_END_COL });

      assertTrue(cols.contains(DUE_COL));
      assertFalse(cols.contains(BL_START_COL));
      assertFalse(cols.contains(BL_END_COL));
   }

   @Test
   void testReversedBaselineOrdered() {
      for(boolean milestone : new boolean[] { false, true }) {
         Object[][] rows = { row("T0", jan(20), jan(3), milestone) };
         Marks marks = plot(rows, milestone, true, true, true);
         TimeScale time = marks.timeScale();
         IntervalGeometry geom = marks.geometry("T0");

         assertEquals(time.map(jan(3)), geom.getBaselineFrom(), EPS, at(milestone));
         assertEquals(time.map(jan(20)), geom.getBaselineTo(), EPS, at(milestone));
         assertTrue(geom.getBaselineFrom() <= geom.getBaselineTo());
      }
   }

   @Test
   void testBlankBaselineValueIsNaN() {
      Object[][] rows = {
         { "T0", jan(5), jan(25), null, jan(20) },
         { "T1", jan(5), jan(25), jan(3), null },
      };
      Marks marks = plot(rows, false, true, true, true);

      assertTrue(marks.allNaN());
      assertEquals(1, marks.bars("T0"));
      assertEquals(1, marks.bars("T1"));
   }

   private record Marks(DataSet data, VGraph vgraph, EGraph egraph, GraphGenerator gen) {
      int bars(String task) {
         return geometries(task).size();
      }

      IntervalGeometry geometry(String task) {
         List<IntervalGeometry> geoms = geometries(task);
         assertEquals(1, geoms.size(), "one bar for " + task);
         return geoms.get(0);
      }

      boolean allNaN() {
         for(IntervalGeometry g : geometries(null)) {
            if(!Double.isNaN(g.getBaselineFrom()) || !Double.isNaN(g.getBaselineTo())) {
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

   private static String at(boolean milestone) {
      return milestone ? " (milestone)" : " (no milestone)";
   }

   // a row of a distinct task: Task, Start, End, [Due], Baseline Start, Baseline End
   private static Object[] row(String task, Object blStart, Object blEnd, boolean milestone) {
      return milestone ? new Object[] { task, jan(5), jan(25), jan(10), blStart, blEnd }
         : new Object[] { task, jan(5), jan(25), blStart, blEnd };
   }

   // the row without its two baseline (last) values
   private static Object[] strip(Object[] row) {
      return Arrays.copyOf(row, row.length - 2);
   }

   // the row without its Baseline End (last) value
   private static Object[] startOnly(Object[] row) {
      return Arrays.copyOf(row, row.length - 1);
   }

   // the row without its Baseline Start (second to last) value
   private static Object[] endOnly(Object[] row) {
      Object[] copy = Arrays.copyOf(row, row.length - 1);
      copy[copy.length - 1] = row[row.length - 1];
      return copy;
   }

   private static Marks plot(Object[][] body, boolean milestone, boolean blStart,
                             boolean blEnd, boolean modern)
   {
      return plot(body, milestone, blStart, blEnd, modern, g -> {});
   }

   /**
    * Plot a Gantt. The body's columns are Task, Start, End, then Due when milestone, then
    * Baseline Start when blStart, then Baseline End when blEnd.
    */
   private static Marks plot(Object[][] body, boolean milestone, boolean blStart,
                             boolean blEnd, boolean modern,
                             java.util.function.Consumer<GanttVSChartInfo> setup)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      VSChartAggregateRef bls = blStart ? agg("BaselineStart", "Min") : null;
      VSChartAggregateRef ble = blEnd ? agg("BaselineEnd", "Max") : null;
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

      if(bls != null) {
         gantt.setBaselineStartField(bls);
         gantt.setRTBaselineStartField(bls);
      }

      if(ble != null) {
         gantt.setBaselineEndField(ble);
         gantt.setRTBaselineEndField(ble);
      }

      setup.accept(gantt);

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));
      assertEquals(START_COL, header.get(1));
      assertEquals(END_COL, header.get(2));

      if(due != null) {
         assertEquals(DUE_COL, GraphUtil.getName(due));
         header.add(DUE_COL);
      }

      if(bls != null) {
         assertEquals(BL_START_COL, GraphUtil.getName(bls));
         header.add(BL_START_COL);
      }

      if(ble != null) {
         assertEquals(BL_END_COL, GraphUtil.getName(ble));
         header.add(BL_END_COL);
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
      return new Marks(gen.getData(), vgraph, graph, gen);
   }

   private static Date jan(int day) {
      return date(2026, Calendar.JANUARY, day);
   }

   private static Date feb(int day) {
      return date(2026, Calendar.FEBRUARY, day);
   }

   private static Date dec(int day) {
      return date(2025, Calendar.DECEMBER, day);
   }

   private static Date date(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month, day);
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
   private static final String START_COL = "Min(Start)";
   private static final String END_COL = "Max(End)";
   private static final String DUE_COL = "Max(Due)";
   private static final String BL_START_COL = "Min(BaselineStart)";
   private static final String BL_END_COL = "Max(BaselineEnd)";
   private static final String PROGRESS_COL = "Sum(Progress)";
}
