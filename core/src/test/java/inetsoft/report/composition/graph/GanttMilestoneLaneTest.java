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
 * A milestone sits on its task's line: a Start = End row with a milestone value draws only the
 * diamond, so it takes no sub-lane next to the task's bar. A Start = End row without a
 * milestone draws a thin tick, and a blank End draws nothing without an error.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttMilestoneLaneTest {
   @Test
   void testMilestoneSharesParentBarLane() {
      // the brief's A1 shape: Parent on Y, the bar row and its milestone rows under one parent
      Object[][] rows = {
         { "Alpha", jan(2), jan(28), null },
         { "Alpha", jan(10), jan(10), jan(10) },
         { "Alpha", jan(20), jan(20), jan(20) },
         { "Beta", jan(5), jan(25), null },
         { "Beta", jan(15), jan(15), jan(15) },
      };
      Marks marks = plot("Parent", rows, true);

      assertEquals(1, marks.bars("Alpha").size(),
                   "the milestone rows add no bar, so the line is not split into sub-lanes");
      assertEquals(2, marks.points("Alpha").size());
      Rectangle2D bar = marks.bars("Alpha").get(0);

      for(Rectangle2D diamond : marks.points("Alpha")) {
         assertEquals(bar.getCenterY(), diamond.getCenterY(), 1,
                      "the diamond's centre is on the bar's row line");
      }

      Rectangle2D beta = marks.bars("Beta").get(0);
      assertEquals(beta.getCenterY(), marks.points("Beta").get(0).getCenterY(), 1);
   }

   @Test
   void testZeroDurationRowDrawsTick() {
      Object[][] rows = {
         { "Build", jan(5), jan(20) },
         { "Sign-off", jan(15), jan(15) },
      };
      Marks marks = plot("Task", rows, false);
      List<Rectangle2D> ticks = marks.bars("Sign-off");

      assertEquals(1, ticks.size(), "a zero-duration row draws one mark");
      // the Gantt is transposed: time runs across the screen, so the tick's width is its
      // length along time. 1 logic unit alone is ~0.3px at this size; the floor makes it 2px
      assertTrue(ticks.get(0).getWidth() >= 1.5,
                 "the tick is at least the 2px floor along time: " + ticks.get(0));
      // and it stays a tick, not a bar
      assertTrue(ticks.get(0).getWidth() < 4, "a thin tick: " + ticks.get(0));
      assertEquals(1, marks.bars("Build").size());
   }

   @Test
   void testZeroDurationMilestoneRowDrawsOnlyTheDiamond() {
      Object[][] rows = {
         { "Build", jan(5), jan(20), null },
         { "Review", jan(12), jan(12), jan(12) },
         { "Sign-off", jan(15), jan(15), null },
      };
      Marks marks = plot("Task", rows, true);

      assertEquals(0, marks.bars("Review").size(), "no zero-length bar under the diamond");
      assertEquals(1, marks.points("Review").size());
      // a zero-duration row without a milestone value still draws its tick
      assertEquals(1, marks.bars("Sign-off").size());
      assertTrue(marks.bars("Sign-off").get(0).getWidth() >= 1.5,
                 "the tick is floored along time: " + marks.bars("Sign-off").get(0));
      assertEquals(0, marks.points("Sign-off").size());
   }

   @Test
   void testBlankEndDoesNotThrow() {
      // decision: a blank End draws no bar and raises no error; the other rows still draw
      Object[][] withMilestone = {
         { "Build", jan(5), null, jan(8) },
         { "Test", jan(10), jan(20), null },
      };
      Marks marks = assertDoesNotThrow(() -> plot("Task", withMilestone, true));

      assertEquals(0, marks.bars("Build").size(), "no bar for a blank End");
      assertEquals(1, marks.points("Build").size(), "the row's milestone still draws");
      assertEquals(1, marks.bars("Test").size());

      Object[][] withoutMilestone = {
         { "Build", jan(5), null },
         { "Test", jan(10), jan(20) },
      };
      Marks plain = assertDoesNotThrow(() -> plot("Task", withoutMilestone, false));

      assertTrue(plain.bars("Build").stream().noneMatch(b -> b.getWidth() > 0),
                 "nothing is drawn for a blank End: " + plain.bars("Build"));
      assertEquals(1, plain.bars("Test").size());
   }

   private record Marks(DataSet data, VGraph vgraph, String dim) {
      List<Rectangle2D> bars(String task) {
         return bounds(task, true);
      }

      List<Rectangle2D> points(String task) {
         return bounds(task, false);
      }

      private List<Rectangle2D> bounds(String task, boolean bars) {
         List<Rectangle2D> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(!(vgraph.getVisual(i) instanceof ElementVO vo)) {
               continue;
            }

            int row;

            if(bars && vo.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement)
            {
               row = g.getSubRowIndex();
            }
            else if(!bars && vo.getGeometry() instanceof PointGeometry g &&
               g.getElement() instanceof PointElement)
            {
               row = g.getSubRowIndex();
            }
            else {
               continue;
            }

            if(task.equals(data.getData(dim, row))) {
               list.add(vo.getBounds());
            }
         }

         return list;
      }
   }

   private static Marks plot(String dimName, Object[][] body, boolean milestone) {
      VSChartDimensionRef dim = dim(dimName);
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(dim);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { dim });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(due != null) {
         gantt.setMilestoneField(due);
         gantt.setRTMilestoneField(due);
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = due != null
         ? new Object[] { dimName, GraphUtil.getName(start), GraphUtil.getName(end),
                          GraphUtil.getName(due) }
         : new Object[] { dimName, GraphUtil.getName(start), GraphUtil.getName(end) };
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
      return new Marks(gen.getData(), vgraph, dimName);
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
}
