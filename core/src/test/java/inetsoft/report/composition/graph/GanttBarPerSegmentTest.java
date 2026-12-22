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
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalShapeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Rows of one task that share Start and End draw one Gantt bar; the milestone points still
 * draw one per row.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBarPerSegmentTest {
   @Test
   void testDuplicateRowsDrawOneBar() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8) },
         { "Gamma", jan(5), jan(25), jan(12) },
         { "Gamma", jan(5), jan(25), jan(20) },
         { "Alpha", jan(2), jan(10), jan(6) },
      };
      Marks marks = plot(rows, true, true);

      assertEquals(1, marks.bars("Gamma"), "one bar for Gamma's repeated segment");
      assertEquals(3, marks.points("Gamma"), "every Gamma milestone row keeps its point");
      assertEquals(1, marks.bars("Alpha"));
      assertEquals(1, marks.points("Alpha"));
   }

   @Test
   void testDistinctSegmentsKeepOwnBars() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(15), jan(10) },
         { "Gamma", jan(18), jan(28), jan(20) },
         { "Gamma", jan(18), jan(28), jan(25) },
      };
      Marks marks = plot(rows, true, true);

      assertEquals(2, marks.bars("Gamma"), "one bar per distinct Start/End pair");
      assertEquals(3, marks.points("Gamma"));
   }

   @Test
   void testClassicKeepsEveryRowAsItsOwnBar() {
      // classic draws every row, as before: rows of one task and span that differ in a color
      // field stack as separate bars there
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8) },
         { "Gamma", jan(5), jan(25), jan(12) },
         { "Gamma", jan(5), jan(25), jan(20) },
      };
      Marks marks = plot(rows, true, false);

      assertEquals(3, marks.bars("Gamma"), "classic: one bar per row");
      assertEquals(3, marks.points("Gamma"));
   }

   @Test
   void testWithoutMilestoneEveryRowStillDrawsABar() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
      };
      Marks marks = plot(rows, false, true);

      assertEquals(3, marks.bars("Gamma"), "no milestone bound: unchanged, one bar per row");
      assertEquals(0, marks.points("Gamma"));
   }

   @Test
   void testMilestonesThatDifferOnlyInTheirShapeFieldShareOneBar() {
      Object[][] rows = {
         { "Gamma", jan(5), jan(25), jan(8), "Done" },
         { "Gamma", jan(5), jan(25), jan(20), "Late" },
      };

      Marks modern = plot(rows, true, true, "Status");
      assertEquals(1, modern.bars("Gamma"), "the shape field belongs to the milestones");
      assertEquals(2, modern.points("Gamma"));

      Marks classic = plot(rows, true, false, "Status");
      assertEquals(2, classic.bars("Gamma"), "classic: one bar per row");
      assertEquals(2, classic.points("Gamma"));
   }

   @Test
   void theSelectorKeepsTheFirstRowOfEachKeyAndRepeatsItsAnswer() {
      DataSet data = new DefaultDataSet(new Object[][] {
         { "Task", "S", "E" },
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(5), jan(25) },
         { "Gamma", jan(18), jan(28) },
         { "Beta", jan(5), jan(25) },
      });
      GanttSegmentSelector selector = new GanttSegmentSelector(new String[] { "Task", "S", "E" });

      assertTrue(selector.accept(data, 0, null));
      assertFalse(selector.accept(data, 1, null), "same task, Start and End as row 0");
      assertTrue(selector.accept(data, 2, null), "a distinct segment");
      assertTrue(selector.accept(data, 3, null), "another task");
      // a second geometry pass over the same data gives the same answers
      assertTrue(selector.accept(data, 0, null));
      assertFalse(selector.accept(data, 1, null));

      // a new dataset starts over
      DataSet other = new DefaultDataSet(new Object[][] {
         { "Task", "S", "E" },
         { "Gamma", jan(5), jan(25) },
      });
      assertTrue(selector.accept(other, 0, null));
   }

   @Test
   void theSelectorCollapsesRowsThatDifferOnlyInTheMilestone() {
      DataSet data = new DefaultDataSet(new Object[][] {
         { "Task", "S", "E", "Kind", "M", "MName" },
         { "Gamma", jan(5), jan(25), "Plan", jan(8), "Kickoff" },
         { "Gamma", jan(5), jan(25), "Plan", jan(12), "Review" },
         { "Gamma", jan(5), jan(25), "Actual", jan(9), "Kickoff" },
         { "Gamma", jan(5), jan(25), "Actual", jan(13), "Review" },
      });
      // the milestone's date and name belong to the milestone; Kind colors the bars
      GanttSegmentSelector selector =
         new GanttSegmentSelector(() -> Set.of("M", "MName"), "S", "E", "M");

      assertTrue(selector.accept(data, 0, null), "the plan bar");
      assertFalse(selector.accept(data, 1, null), "the plan's second milestone row");
      assertTrue(selector.accept(data, 2, null), "the actual bar is a separate bar");
      assertFalse(selector.accept(data, 3, null), "the actual's second milestone row");
   }

   @Test
   void theSelectorKeepsIdenticalLookingRowsThatDifferInAnotherColumn() {
      DataSet data = new DefaultDataSet(new Object[][] {
         { "Task", "S", "E", "Owner", "M" },
         { "Gamma", jan(5), jan(25), "Ann", jan(8) },
         { "Gamma", jan(5), jan(25), "Bob", jan(8) },
      });
      GanttSegmentSelector selector =
         new GanttSegmentSelector(() -> Set.of("M"), "S", "E", "M");

      assertTrue(selector.accept(data, 0, null));
      assertTrue(selector.accept(data, 1, null), "another owner's span is its own bar");
   }

   private record Marks(DataSet data, VGraph vgraph) {
      int bars(String task) {
         return count(task, true);
      }

      int points(String task) {
         return count(task, false);
      }

      private int count(String task, boolean bars) {
         int n = 0;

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

            if(task.equals(data.getData("Task", row))) {
               n++;
            }
         }

         return n;
      }
   }

   private static Marks plot(Object[][] body, boolean milestone, boolean modern) {
      return plot(body, milestone, modern, null);
   }

   // shapeField is bound to the milestone's shape, its values in the last column
   private static Marks plot(Object[][] body, boolean milestone, boolean modern,
                             String shapeField)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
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

      if(shapeField != null) {
         VSChartDimensionRef dim = dim(shapeField);
         VSAestheticRef shape = new VSAestheticRef();
         shape.setDataRef(dim);
         shape.setRTDataRef(dim);
         shape.setVisualFrameWrapper(new CategoricalShapeFrameWrapper());
         due.setShapeField(shape);
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = due != null
         ? new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end),
                          GraphUtil.getName(due) }
         : new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end) };

      if(shapeField != null) {
         rows[0] = Arrays.copyOf(rows[0], rows[0].length + 1);
         rows[0][rows[0].length - 1] = shapeField;
      }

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
      return new Marks(gen.getData(), vgraph);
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
