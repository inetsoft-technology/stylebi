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
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.guide.VLabel;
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
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt bound to tasks joined to their links has one row per link, so a task repeats.
 * Predecessor, Link Type and Lag are not part of a task's identity (Task ID is): the repeated
 * rows of a task draw one bar, one summary count and one diamond per milestone date.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttLinkIdentityTest {
   @Test
   void fanOutRowsDrawOneBarPerTask() {
      for(boolean milestone : new boolean[] { false, true }) {
         Plot plot = new Chart().milestone(milestone).plot();
         String msg = milestone ? "with a milestone" : "without a milestone";

         assertEquals(16 + (milestone ? 2 : 0), plot.rows, "premise: the joined rows " + msg);
         assertEquals(11, plot.bars.size(), "a bar per task " + msg);
         assertEquals(TASKS.keySet(), plot.bars.stream().map(b -> b.value("name"))
            .collect(Collectors.toSet()), msg);
         // no two bars of one task share a line (the tuples are cleared after layout, so the
         // drawn bounds stand for them)
         assertEquals(11, plot.bars.stream().map(Mark::bounds).distinct().count(),
                      "the bars are distinct " + msg);
         assertEquals(11, plot.bars.stream().map(b -> b.bounds().getCenterY()).distinct().count(),
                      "a bar per line " + msg);

         // each bar spans its task's own Start and End
         for(Mark bar : plot.bars) {
            Date[] span = TASKS.get(bar.value("name"));
            assertEquals(span[0], bar.value(START), bar.value("name") + " " + msg);
            assertEquals(span[1], bar.value(END), bar.value("name") + " " + msg);
         }
      }
   }

   @Test
   void fanOutRowsDrawOneBarPerTaskWhenBrushed() {
      // the selection is the Build tasks, T01..T05. Start, End and the milestone are measures,
      // as in a viewsheet, so the all-data pass draws a grey bar per task (on the __all__
      // columns) and the brushed pass a bar per selected task
      for(boolean milestone : new boolean[] { true, false }) {
         Plot plot = new Chart().brushed().milestone(milestone).plot();
         String msg = milestone ? "with a milestone" : "without a milestone";
         List<Mark> all = plot.bars.stream().filter(Mark::allData).toList();
         List<Mark> brushed = plot.bars.stream().filter(m -> !m.allData()).toList();

         if(milestone) {
            // one diamond per (task, date) in each pass: T04's two dates are selected
            Map<List<Object>, Long> allDiamonds = diamonds(plot, true);
            Map<List<Object>, Long> brushedDiamonds = diamonds(plot, false);
            assertEquals(Map.of(List.of("Documentation", date(2027, 1, 4)), 1L,
                                List.of("Backend dev", date(2026, 12, 27)), 1L,
                                List.of("Backend dev", date(2026, 12, 29)), 1L), allDiamonds);
            assertEquals(Map.of(List.of("Backend dev", date(2026, 12, 27)), 1L,
                                List.of("Backend dev", date(2026, 12, 29)), 1L), brushedDiamonds);
         }

         assertEquals(11, all.size(), "a grey bar per task " + msg);
         assertEquals(TASKS.keySet(), all.stream().map(b -> b.value("name"))
            .collect(Collectors.toSet()), msg);
         assertEquals(5, brushed.size(), "a highlighted bar per selected task " + msg);
         assertEquals(Set.of("Requirements", "Design", "Database setup", "Backend dev",
                             "Frontend dev"),
                      brushed.stream().map(b -> b.value("name")).collect(Collectors.toSet()), msg);
      }
   }

   // the diamonds of a pass, counted per (task, milestone date)
   private static Map<List<Object>, Long> diamonds(Plot plot, boolean allData) {
      return plot.milestones.stream().filter(m -> m.allData() == allData)
         .collect(Collectors.groupingBy(m -> List.of(m.value("name"), m.value(m.var())),
                                        Collectors.counting()));
   }

   @Test
   void aTaskWithNoLinkRowIsStillDrawn() {
      Plot plot = new Chart().plot();
      List<Mark> t01 = plot.bars.stream().filter(b -> "Requirements".equals(b.value("name")))
         .toList();

      assertEquals(1, t01.size(), "T01 has no predecessor and draws one bar");
      assertNull(t01.get(0).value("predecessor_id"), "premise: its row has no link");
      assertEquals(date(2026, 12, 14), t01.get(0).value(START));
      assertEquals(date(2026, 12, 16), t01.get(0).value(END));
   }

   @Test
   void unboundLinkFieldsLeaveTheChartUnchanged() {
      // the joined rows with the link columns in the data but not bound, and the same rows
      // without the columns: every row draws as before, link fields or not
      Plot unbound = new Chart().unbound().plot();
      Plot absent = new Chart().unbound().noLinkColumns().plot();

      assertEquals(16, absent.bars.size(), "premise: no selector, a bar per row");
      assertEquals(absent.bars.size(), unbound.bars.size());

      for(int i = 0; i < absent.bars.size(); i++) {
         assertEquals(absent.bars.get(i).bounds(), unbound.bars.get(i).bounds(), "bar " + i);
      }
   }

   @Test
   void collapsedSummaryCountsATaskOnce() {
      Plot plot = new Chart().phases().level(0).plot();

      assertEquals(2, plot.bars.size());
      assertTrue(plot.bars.stream().allMatch(Mark::summary), "only summary bars");

      // Build: T01..T05 over 6 link rows; Release: T06..T11 over 10 link rows
      Mark build = plot.bar("Phase", "Build");
      Mark release = plot.bar("Phase", "Release");
      assertEquals(5, build.value(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals("5 tasks", build.label().getText());
      assertEquals(6, release.value(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals("6 tasks", release.label().getText());
      assertEquals(date(2026, 12, 14), build.value(START));
      assertEquals(date(2026, 12, 31), build.value(END));
      assertEquals(date(2026, 12, 28), release.value(START));
      assertEquals(date(2027, 1, 12), release.value(END));
   }

   @Test
   void milestoneRowsAreNotDuplicatedByLinkRows() {
      // T08 has two link rows, each with the milestone Jan 4. T04 has two links and two
      // milestones (Dec 27, Dec 29), so four rows. Before the change the milestone element drew
      // a diamond per row: 2 for T08 and 4 for T04
      Plot plot = new Chart().milestone(true).plot();
      Map<List<Object>, Long> diamonds = plot.milestones.stream().collect(Collectors.groupingBy(
         m -> List.of(m.value("name"), m.value(MILESTONE)), Collectors.counting()));

      assertEquals(Map.of(List.of("Documentation", date(2027, 1, 4)), 1L,
                          List.of("Backend dev", date(2026, 12, 27)), 1L,
                          List.of("Backend dev", date(2026, 12, 29)), 1L), diamonds);
      assertEquals(11, plot.bars.size(), "the milestones do not split the bars");

      // collapsed, the task rows' milestones draw once on their parent's row too
      Plot collapsed = new Chart().milestone(true).phases().level(0).plot();
      assertEquals(2, collapsed.bars.size(), "premise: a summary bar per phase");
      assertEquals(3, collapsed.milestones.size());
      assertEquals(3, collapsed.milestones.stream()
         .map(m -> List.of(m.value("name"), m.value(MILESTONE))).distinct().count());
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final VSChartAggregateRef START_REF = agg("start", "Min");
   private static final VSChartAggregateRef END_REF = agg("end", "Max");
   private static final VSChartAggregateRef MILESTONE_REF = agg("Due", "Max");
   private static final String START = GraphUtil.getName(START_REF);
   private static final String END = GraphUtil.getName(END_REF);
   private static final String MILESTONE = GraphUtil.getName(MILESTONE_REF);

   // name -> [start, end] of the 11 mock tasks
   private static final Map<String, Date[]> TASKS = new LinkedHashMap<>();

   /**
    * The spec's mock tasks joined to their links on the successor: one row per link, T01 once
    * with no predecessor. { id, name, start, end, predecessor_id, type, lag }.
    */
   private static Object[][] joinedRows() {
      return new Object[][] {
         { "T01", "Requirements", date(2026, 12, 14), date(2026, 12, 16), null, null, null },
         { "T02", "Design", date(2026, 12, 17), date(2026, 12, 23), "T01", "FS", 0 },
         { "T03", "Database setup", date(2026, 12, 17), date(2026, 12, 22), "T01", "FS", 0 },
         { "T04", "Backend dev", date(2026, 12, 24), date(2026, 12, 31), "T02", "FS", 0 },
         { "T04", "Backend dev", date(2026, 12, 24), date(2026, 12, 31), "T03", "FS", 0 },
         { "T05", "Frontend dev", date(2026, 12, 24), date(2026, 12, 30), "T02", "FS", 0 },
         { "T06", "Integration", date(2027, 1, 1), date(2027, 1, 5), "T04", "FS", 0 },
         { "T06", "Integration", date(2027, 1, 1), date(2027, 1, 5), "T05", "FS", 0 },
         { "T07", "Testing", date(2027, 1, 6), date(2027, 1, 11), "T06", "FS", 0 },
         { "T08", "Documentation", date(2026, 12, 28), date(2027, 1, 11), "T04", "SS", 2 },
         { "T08", "Documentation", date(2026, 12, 28), date(2027, 1, 11), "T07", "FF", 0 },
         { "T09", "Release prep", date(2027, 1, 5), date(2027, 1, 6), "T06", "FS", -1 },
         { "T10", "Legacy support", date(2027, 1, 4), date(2027, 1, 11), "T11", "SF", 0 },
         { "T11", "Release", date(2027, 1, 12), date(2027, 1, 12), "T07", "FS", 0 },
         { "T11", "Release", date(2027, 1, 12), date(2027, 1, 12), "T08", "FS", 0 },
         { "T11", "Release", date(2027, 1, 12), date(2027, 1, 12), "T09", "FS", 0 },
      };
   }

   static {
      for(Object[] row : joinedRows()) {
         TASKS.put((String) row[1], new Date[] { (Date) row[2], (Date) row[3] });
      }
   }

   // the milestone of a joined row, a milestone repeated on each of the task's link rows
   private static Date due(Object[] row) {
      return "T08".equals(row[0]) ? date(2027, 1, 4) : null;
   }

   private static final class Chart {
      Chart milestone(boolean milestone) {
         this.milestone = milestone;
         return this;
      }

      Chart brushed() {
         brushed = true;
         return this;
      }

      // the link columns are in the data but no link field is bound
      Chart unbound() {
         unbound = true;
         return this;
      }

      // the data has no link columns
      Chart noLinkColumns() {
         noLinkColumns = true;
         return this;
      }

      // Y = Phase > name: Build is T01..T05, Release T06..T11
      Chart phases() {
         phases = true;
         return this;
      }

      Chart level(int level) {
         this.level = level;
         return this;
      }

      Plot plot() {
         List<VSChartDimensionRef> ydims = new ArrayList<>();

         if(phases) {
            ydims.add(dim("Phase"));
         }

         ydims.add(dim("name"));

         GanttVSChartInfo gantt = new GanttVSChartInfo();
         gantt.setChartType(GraphTypes.CHART_GANTT);
         gantt.setRTChartType(GraphTypes.CHART_GANTT);

         for(VSChartDimensionRef y : ydims) {
            gantt.addYField(y);
         }

         gantt.setRTYFields(ydims.toArray(new ChartRef[0]));
         gantt.setStartField(START_REF);
         gantt.setEndField(END_REF);
         gantt.setRTStartField(START_REF);
         gantt.setRTEndField(END_REF);

         if(milestone) {
            gantt.setMilestoneField(MILESTONE_REF);
            gantt.setRTMilestoneField(MILESTONE_REF);
         }

         if(!unbound) {
            gantt.setRTTaskIdField(link("id"));
            gantt.setRTPredecessorField(link("predecessor_id"));
            gantt.setRTLinkTypeField(link("type"));
            gantt.setRTLagField(link("lag"));
         }

         List<Object> header = new ArrayList<>(List.of("id", "name", START, END));

         if(!noLinkColumns) {
            header.addAll(List.of("predecessor_id", "type", "lag"));
         }

         if(milestone) {
            header.add(MILESTONE);
         }

         if(phases) {
            header.add("Phase");
         }

         List<Object[]> table = new ArrayList<>();
         table.add(header.toArray());

         for(Object[] row : joinedRows()) {
            List<Object> cells = new ArrayList<>(Arrays.asList(row).subList(0, 4));

            if(!noLinkColumns) {
               cells.addAll(Arrays.asList(row).subList(4, 7));
            }

            String phase = ((String) row[0]).compareTo("T06") < 0 ? "Build" : "Release";
            // T04: each of its two link rows once per milestone, Dec 27 and Dec 29
            Date[] dues = milestone && "T04".equals(row[0])
               ? new Date[] { date(2026, 12, 27), date(2026, 12, 29) }
               : new Date[] { due(row) };

            for(Date due : dues) {
               List<Object> copy = new ArrayList<>(cells);

               if(milestone) {
                  copy.add(due);
               }

               if(phases) {
                  copy.add(phase);
               }

               table.add(copy.toArray());
            }
         }

         Object[][] rows = table.toArray(new Object[0][]);
         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVSChartInfo(gantt);
         info.setChartDescriptor(new ChartDescriptor());
         info.setVizMark(VizMark.MODERN_LIGHT);

         if(level >= 0) {
            info.setGanttDeepestLevel(level);
         }

         Dimension size = new Dimension(880, 640);
         // brushed: the selection is the Build tasks, T01..T05
         DataSet adata = brushed ? new MeasureDataSet(rows) : null;
         Object[][] selected = !brushed ? rows : Arrays.stream(rows)
            .filter(r -> r == rows[0] || ((String) r[0]).compareTo("T06") < 0)
            .toArray(Object[][]::new);
         DataSet data = brushed ? new MeasureDataSet(selected) : new DefaultDataSet(selected);
         GraphGenerator gen = GraphGenerator.getGenerator(info, adata, data,
                                                          new VariableTable(), null,
                                                          XSourceInfo.NONE, size);
         EGraph graph = gen.createEGraph();
         VGraph vgraph = Plotter.getPlotter(graph)
            .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
         Plot plot = new Plot(rows.length - 1);
         plot.collect(vgraph);
         return plot;
      }

      private boolean milestone;
      private boolean brushed;
      private boolean unbound;
      private boolean noLinkColumns;
      private boolean phases;
      private int level = -1;
   }

   /**
    * Rows whose Start, End and milestone are measures, as the aggregates of a viewsheet chart
    * are (a DefaultDataSet takes only a number column as a measure), so a brushed chart makes
    * their __all__ copies and its all-data pass draws.
    */
   private static final class MeasureDataSet extends DefaultDataSet {
      MeasureDataSet(Object[][] rows) {
         super(rows);
      }

      @Override
      protected boolean isMeasure0(String col) {
         return START.equals(col) || END.equals(col) || MILESTONE.equals(col) ||
            super.isMeasure0(col);
      }
   }

   /**
    * A drawn bar or milestone: its visual, the data set of its cell and its row there.
    */
   private record Mark(ElementVO vo, DataSet data, int row) {
      Object value(String col) {
         return data.getData(col, row);
      }

      boolean summary() {
         return geometry().isSummary();
      }

      // the element's first var: the Start of a bar, the milestone of a diamond
      String var() {
         return ((ElementGeometry) vo.getGeometry()).getElement().getVar(0);
      }

      // drawn by the all-data pass of a brushed chart
      boolean allData() {
         return var().startsWith(ElementVO.ALL_PREFIX);
      }

      IntervalGeometry geometry() {
         return (IntervalGeometry) vo.getGeometry();
      }

      Rectangle2D bounds() {
         return vo.getBounds();
      }

      VLabel label() {
         VOText[] texts = ((BarVO) vo).getVOTexts();
         return texts.length > 0 ? texts[0] : null;
      }
   }

   private static final class Plot {
      Plot(int rows) {
         this.rows = rows;
      }

      void collect(VGraph vgraph) {
         DataSet data = vgraph.getCoordinate().getDataSet();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            var v = vgraph.getVisual(i);

            if(v instanceof GraphVO gv) {
               collect(gv.getVGraph());
            }
            else if(v instanceof BarVO bar && bar.getGeometry() instanceof IntervalGeometry) {
               bars.add(new Mark(bar, data, bar.getSubRowIndex()));
            }
            else if(v instanceof PointVO point &&
               ((ElementGeometry) point.getGeometry()).getElement() instanceof PointElement elem &&
               "true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE)))
            {
               milestones.add(new Mark(point, data, point.getSubRowIndex()));
            }
         }
      }

      Mark bar(String col, Object value) {
         return bars.stream().filter(b -> Objects.equals(value, b.value(col))).findFirst()
            .orElseGet(() -> fail("no bar for " + col + " = " + value));
      }

      // the data rows of the chart
      final int rows;
      final List<Mark> bars = new ArrayList<>();
      final List<Mark> milestones = new ArrayList<>();
   }

   private static Date date(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month - 1, day);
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

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
