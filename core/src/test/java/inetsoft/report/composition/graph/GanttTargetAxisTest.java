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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.scale.TimeScale;
import inetsoft.graph.visual.GraphVO;
import inetsoft.graph.visual.LineFormVO;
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
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A Gantt's time axis (scale range, axis line and labels) covers a constant target date (a fixed
 * date, TODAY) that falls outside the tasks. Without it the target's line is kept in the plot by
 * squeezing the plot, so the time axis stops at the last task end and the line lands in the blank
 * margin to its right. The cause varies along where the target value falls relative to the time
 * scale's domain; targets inside the tasks never changed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttTargetAxisTest {
   @Test
   void todayAfterSameDayTasksIsCoveredByTheAxis() {
      // the reported chart: tasks of one day (09:00-18:00), a TODAY target, 1200x400
      for(boolean modern : new boolean[] { true, false }) {
         Measured m = single(modern, "TODAY", true, null);
         long today = endOfToday();

         assertEquals(1, m.cells.size(), "one plot");
         Cell c = m.cells.get(0);
         assertTrue(c.scale.getMax() >= today, "scale max " + new Date((long) c.scale.getMax()) +
            " covers the TODAY target, modern=" + modern);
         assertCovers(c, modern, "TODAY, modern=" + modern);
      }
   }

   @Test
   void todayStillOnlyCoversTheTasksWithoutATarget() {
      // control: the range is the tasks' own (with the end pad)
      Measured m = single(true, null, true, null);
      Cell c = m.cells.get(0);

      assertEquals(1, m.cells.size());
      assertTrue(c.scale.getMax() < endOfToday(), "no target, no folded range");
      assertTrue(Double.isNaN(c.lineX), "no target line");
   }

   @Test
   void aFixedDateAfterTheTasksIsCovered() {
      for(boolean modern : new boolean[] { true, false }) {
         long target = day(2026, Calendar.MARCH, 1).getTime();
         Measured m = single(modern, "2026-03-01 00:00:00", false, null);
         Cell c = m.cells.get(0);

         assertTrue(c.scale.getMax() >= target, "scale max covers the fixed date, modern=" + modern);
         assertCovers(c, modern, "fixed date after, modern=" + modern);
      }
   }

   @Test
   void aFixedDateBeforeTheTasksIsCovered() {
      for(boolean modern : new boolean[] { true, false }) {
         long target = day(2025, Calendar.NOVEMBER, 1).getTime();
         Measured m = single(modern, "2025-11-01 00:00:00", false, null);
         Cell c = m.cells.get(0);

         // the parsed date keeps the clock's milliseconds
         assertTrue(c.scale.getMin() <= target + 1000, "scale min " + new Date((long) c.scale.getMin()) + " covers the fixed date, modern=" + modern + " " + c);
         assertTrue(c.axisStart <= c.lineX + 1,
                    "axis starts at or before the line: " + c.axisStart + " vs " + c.lineX);
      }
   }

   @Test
   void aTargetInsideTheTasksChangesNothing() {
      Measured with = single(true, "2026-01-10 00:00:00", false, null);
      Measured without = single(true, null, false, null);

      assertEquals(without.cells.get(0).scale.getMin(), with.cells.get(0).scale.getMin(), 0);
      assertEquals(without.cells.get(0).scale.getMax(), with.cells.get(0).scale.getMax(), 0);
      assertEquals(without.cells.get(0).axisEnd, with.cells.get(0).axisEnd, 0.5);
   }

   @Test
   void anAuthorMaximumBeatsTheTarget() {
      long max = day(2026, Calendar.JANUARY, 25).getTime();
      Measured m = single(true, "2026-03-01 00:00:00", false, max);
      Cell c = m.cells.get(0);

      assertEquals(max, c.scale.getMax(), 0, "the author's bound is kept");
   }

   @Test
   void aTargetNotKeptInThePlotDoesNotStretchTheAxis() {
      Measured off = single(true, "2026-03-01 00:00:00", false, null, false);
      Measured none = single(true, null, false, null, false);

      assertEquals(none.cells.get(0).scale.getMax(), off.cells.get(0).scale.getMax(), 0,
                   "keep elements in plot off: the range is the tasks'");
   }

   @Test
   void aFormulaTargetIsLeftAlone() {
      // an average of the dates is within the tasks anyway; it adds no constant to the range
      GraphTarget target = target(null);
      TargetParameterWrapper p = new TargetParameterWrapper(
         new inetsoft.report.filter.AverageFormula());
      p.setDateField(true);
      target.setStrategy(new DynamicLineWrapper(p));
      Measured m = measure(true, target, false, null, true, false);
      Measured none = single(true, null, false, null);

      assertEquals(none.cells.get(0).scale.getMax(), m.cells.get(0).scale.getMax(), 0);
   }

   @Test
   void everyFacetCellAxisCoversTheTarget() {
      Measured m = single(true, "2026-03-01 00:00:00", false, null, true, true);
      long target = day(2026, Calendar.MARCH, 1).getTime();

      assertTrue(m.cells.size() >= 2, "one plot per facet cell: " + m.cells.size());

      for(Cell c : m.cells) {
         assertTrue(c.scale.getMax() >= target, "cell scale max covers the target");
         assertCovers(c, true, "faceted cell");
      }
   }

   // the axis line and its last label reach the target line; a little of the plot is kept for
   // the target's own label, so the line may sit a few percent short of the end of the axis
   private static void assertCovers(Cell c, boolean modern, String msg) {
      assertFalse(Double.isNaN(c.lineX), "premise: the target line is drawn, " + msg);
      assertTrue(c.axisEnd >= c.lineX, msg + ": axis line ends at " + c.axisEnd +
         ", the target line is at " + c.lineX);
      // the last label is a round unit, so it need not sit on the line
      // (classic ticks a one-day range with a single label, so only modern is held to it)
      double reach = (c.lastLabel - c.axisStart) / (c.lineX - c.axisStart);
      assertTrue(!modern || reach >= 0.85, msg + " " + c + ": last label reaches " + reach + " of the way to the line");
   }

   private record Cell(TimeScale scale, double axisStart, double axisEnd, double lastLabel,
                       double lineX)
   {
   }

   private record Measured(List<Cell> cells) {
   }

   private static Measured single(boolean modern, String targetDate, boolean sameDay,
                                  Long max)
   {
      return single(modern, targetDate, sameDay, max, true, false);
   }

   private static Measured single(boolean modern, String targetDate, boolean sameDay,
                                  Long max, boolean inPlot)
   {
      return single(modern, targetDate, sameDay, max, inPlot, false);
   }

   private static Measured single(boolean modern, String targetDate, boolean sameDay,
                                  Long max, boolean inPlot, boolean faceted)
   {
      GraphTarget target = null;

      if(targetDate != null) {
         target = target(targetDate);
      }

      return measure(modern, target, sameDay, max, inPlot, faceted);
   }

   private static GraphTarget target(String date) {
      GraphTarget target = new GraphTarget();
      target.setField(GraphTarget.GANTT_TIME_AXIS);

      if(date != null) {
         TargetParameterWrapper param = new TargetParameterWrapper(date);
         param.setDateField(true);
         target.setStrategy(new DynamicLineWrapper(param));
      }

      return target;
   }

   private static Measured measure(boolean modern, GraphTarget target, boolean sameDay,
                                   Long max, boolean inPlot, boolean faceted)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartDimensionRef month = dim("Month");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(faceted) {
         gantt.addXField(month);
         gantt.setRTXFields(new ChartRef[] { month });
      }

      String[] header = faceted
         ? new String[] { "Task", "Month", GraphUtil.getName(start), GraphUtil.getName(end) }
         : new String[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end) };
      List<Object[]> rows = new ArrayList<>();
      rows.add(header);
      Calendar today = Calendar.getInstance();

      for(int i = 0; i < (faceted ? 4 : 3); i++) {
         Date s;
         Date e;

         if(sameDay) {
            s = at(today.get(Calendar.YEAR), today.get(Calendar.MONTH),
                   today.get(Calendar.DAY_OF_MONTH), 9);
            e = at(today.get(Calendar.YEAR), today.get(Calendar.MONTH),
                   today.get(Calendar.DAY_OF_MONTH), 18);
         }
         else {
            // a faceted chart's cells hold different months
            int m = faceted ? i % 2 : 0;
            s = day(2026, Calendar.JANUARY + m, 4 + i);
            e = day(2026, Calendar.JANUARY + m, 20 + i);
         }

         rows.add(faceted ? new Object[] { "T" + i, "M" + i % 2, s, e }
                          : new Object[] { "T" + i, s, e });
      }

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setInPlot(inPlot);

      if(target != null) {
         desc.addTarget(target);
      }

      info.setChartDescriptor(desc);

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      if(max != null) {
         start.getAxisDescriptor().setMaximum(max);
      }

      Dimension size = new Dimension(1200, 400);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null,
                                                       new DefaultDataSet(rows.toArray(Object[][]::new)),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      List<Cell> cells = new ArrayList<>();
      collect(vgraph, cells);
      return new Measured(cells);
   }

   // the plots that have a time axis (the facet cells have their own)
   private static void collect(VGraph vgraph, List<Cell> cells) {
      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof GraphVO gv) {
            collect(gv.getVGraph(), cells);
         }
      }

      if(!(vgraph.getCoordinate() instanceof RectCoord coord)) {
         return;
      }

      for(Axis axis : coord.getAxes(false)) {
         if(!(axis.getScale() instanceof TimeScale time)) {
            continue;
         }

         Rectangle2D line = axis.getAxisLine().getBounds();
         double lastLabel = Double.NEGATIVE_INFINITY;

         for(VLabel label : axis.getLabels()) {
            if(label.getBounds() != null) {
               lastLabel = Math.max(lastLabel, label.getBounds().getCenterX());
            }
         }

         double lineX = Double.NaN;

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            // the target's line is the one form kept to its own cell (grid lines are not)
            if(vgraph.getVisual(i) instanceof LineFormVO form &&
               "true".equals(form.getForm().getHint(GraphElement.HINT_CLIP)))
            {
               lineX = form.getBounds().getCenterX();
            }
         }

         cells.add(new Cell(time, line.getMinX(), line.getMaxX(), lastLabel, lineX));
         return;
      }
   }

   private static long endOfToday() {
      Calendar cal = new GregorianCalendar();
      cal.set(Calendar.HOUR_OF_DAY, 23);
      cal.set(Calendar.MINUTE, 59);
      cal.set(Calendar.SECOND, 59);
      cal.set(Calendar.MILLISECOND, 999);
      return cal.getTimeInMillis();
   }

   private static Date at(int year, int month, int day, int hour) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month, day, hour, 0, 0);
      return cal.getTime();
   }

   private static Date day(int year, int month, int day) {
      return at(year, month, day, 0);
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
