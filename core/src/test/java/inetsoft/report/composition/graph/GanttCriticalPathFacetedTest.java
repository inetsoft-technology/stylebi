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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.LinkGeometry;
import inetsoft.graph.visual.*;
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
 * Each facet cell of a Gantt is its own project: the critical path is computed from the cell's
 * rows, so two cells with the same task ids but different dates have different critical sets.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathFacetedTest {
   @Test
   void eachCellHasItsOwnCriticalPath() {
      List<Cell> cells = plot(true);

      assertEquals(2, cells.size(), "premise: a cell per month");

      // January: B ends last of A and B, so B -> C is tight; February the other way round
      Cell january = new Cell(
         Map.of("A", IntervalGeometry.MUTED, "B", IntervalGeometry.CRITICAL,
                "C", IntervalGeometry.CRITICAL),
         Map.of("A", 2, "B", 0, "C", 0), Set.of("B->C"));
      Cell february = new Cell(
         Map.of("A", IntervalGeometry.CRITICAL, "B", IntervalGeometry.MUTED,
                "C", IntervalGeometry.CRITICAL),
         Map.of("A", 0, "B", 2, "C", 0), Set.of("A->C"));

      assertEquals(Set.of(january, february), new HashSet<>(cells));
   }

   @Test
   void eachCellIsLeftAloneWithTheViewOff() {
      for(Cell cell : plot(false)) {
         assertTrue(cell.states.values().stream().allMatch(s -> s == IntervalGeometry.NONE));
         assertTrue(cell.criticalLinks.isEmpty());
      }
   }

   // the bars' critical states and slack and the critical links of each facet cell
   private record Cell(Map<String, Integer> states, Map<String, Integer> slack,
                       Set<String> criticalLinks)
   {
   }

   private static List<Cell> plot(boolean on) {
      VSChartDimensionRef month = dim("Month");
      VSChartDimensionRef name = dim("name");
      VSChartAggregateRef start = GanttCriticalPathRenderTest.agg("start", "Min");
      VSChartAggregateRef end = GanttCriticalPathRenderTest.agg("end", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(month);
      gantt.addYField(name);
      gantt.setRTYFields(new ChartRef[] { month, name });
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setRTTaskIdField(link("id"));
      gantt.setRTPredecessorField(link("predecessor_id"));
      gantt.setRTLinkTypeField(link("type"));
      gantt.setRTLagField(link("lag"));

      Object[][] rows = {
         { "id", "name", GraphUtil.getName(start), GraphUtil.getName(end), "predecessor_id",
           "type", "lag", "Month" },
         // Mon Jan 5 2026: A ends Tue, B ends Thu, C is Fri
         { "A", "Task A", day(1, 5), day(1, 6), null, null, null, "M01" },
         { "B", "Task B", day(1, 5), day(1, 8), null, null, null, "M01" },
         { "C", "Task C", day(1, 9), day(1, 9), "A", "FS", 0, "M01" },
         { "C", "Task C", day(1, 9), day(1, 9), "B", "FS", 0, "M01" },
         // Mon Feb 2 2026: A ends Thu, B ends Tue, C is Fri
         { "A", "Task A", day(2, 2), day(2, 5), null, null, null, "M02" },
         { "B", "Task B", day(2, 2), day(2, 3), null, null, null, "M02" },
         { "C", "Task C", day(2, 6), day(2, 6), "A", "FS", 0, "M02" },
         { "C", "Task C", day(2, 6), day(2, 6), "B", "FS", 0, "M02" },
      };

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);
      Dimension size = new Dimension(880, 640);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      GanttCriticalPathRenderTest.setCriticalPath(graph, on ? "id" : null,
                                                  GanttCriticalPathRenderTest.LIGHT);
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      List<Cell> cells = new ArrayList<>();
      collect(vgraph, cells);
      return cells;
   }

   // a cell for each graph that holds bars
   private static void collect(VGraph vgraph, List<Cell> cells) {
      Map<String, Integer> states = new HashMap<>();
      Map<String, Integer> slack = new HashMap<>();
      Set<String> links = new HashSet<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         var v = vgraph.getVisual(i);

         if(v instanceof GraphVO gv) {
            collect(gv.getVGraph(), cells);
         }
         else if(v instanceof BarVO bar && bar.getGeometry() instanceof IntervalGeometry gobj) {
            states.put(gobj.getTaskId(), gobj.getCriticalState());
            slack.put(gobj.getTaskId(), gobj.getSlackDays());
         }
         else if(v instanceof LinkVO link && ((LinkGeometry) link.getGeometry()).isCritical()) {
            links.add(GanttLinkChartTest.pair(link));
         }
      }

      if(!states.isEmpty()) {
         cells.add(new Cell(states, slack, links));
      }
   }

   private static Date day(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month - 1, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   // a link field: a dimension read per row, in the data's own order
   private static VSChartDimensionRef link(String name) {
      VSChartDimensionRef dim = dim(name);
      dim.setOrder(XConstants.SORT_NONE);
      return dim;
   }
}
