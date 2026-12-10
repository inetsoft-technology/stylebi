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
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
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
 * A modern Gantt with several Y dimensions collapsed to a level draws one summary bar per group
 * of that level, keeps the child milestones on the parent's row, and drops the hidden levels from
 * the axis. Brushed, classic and one-Y-dimension charts are drawn fully expanded.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryChartTest {
   private static final String MILESTONES_PROPERTY = "gantt.summary.milestones";

   @AfterEach
   void restoreProperty() {
      SreeEnv.remove(MILESTONES_PROPERTY);
   }

   @Test
   void fullyExpandedDrawsOneBarPerTask() {
      Plot plot = new Chart().level(2).plot();

      assertEquals(7, plot.bars().size());
      assertTrue(plot.bars().stream().noneMatch(Mark::summary), "no summary bar");
   }

   @Test
   void areaLevelDrawsOneSummaryBarPerArea() {
      Plot plot = new Chart().level(1).plot();
      List<Mark> bars = plot.bars();

      assertEquals(5, bars.size());
      assertTrue(bars.stream().allMatch(Mark::summary), "only summary bars: " + bars);
      assertEquals(Set.of("A001", "A012", "A047", "A024", "A064"), keys(bars, "Area"));

      // A001 rolls up TC1 (Jan 9 - Jan 19) and TC2 (Jan 22 - Jan 29)
      Mark a001 = plot.bar("Area", "A001");
      assertEquals(day(0, 9), a001.value(START));
      assertEquals(day(0, 29), a001.value(END));
      assertEquals(2, a001.value(GanttSummaryDataSet.COUNT_COLUMN));

      // the milestones on the first task's Start and the last task's End mark the bar's ends
      Mark first = plot.milestone(day(0, 9));
      Mark last = plot.milestone(day(0, 29));
      assertEquals(first.bounds().getCenterX(), a001.bounds().getMinX(), 1.5, "bar start");
      assertEquals(last.bounds().getCenterX(), a001.bounds().getMaxX(), 1.5, "bar end");
   }

   @Test
   void siteLevelDrawsOneSummaryBarPerSite() {
      Plot plot = new Chart().level(0).plot();
      List<Mark> bars = plot.bars();

      assertEquals(2, bars.size());
      assertTrue(bars.stream().allMatch(Mark::summary));
      assertEquals(day(0, 9), plot.bar("Site", "Site 01").value(START));
      assertEquals(day(1, 21), plot.bar("Site", "Site 01").value(END));
      assertEquals(day(0, 4), plot.bar("Site", "Site 02").value(START));
      assertEquals(day(1, 10), plot.bar("Site", "Site 02").value(END));
   }

   @Test
   void axisHasOnlyTheVisibleLevels() {
      assertEquals(Set.of("Site", "Area", "TC"), new Chart().level(2).plot().dimFields(),
                   "premise: the expanded chart has every level");
      assertEquals(Set.of("Site", "Area"), new Chart().level(1).plot().dimFields());
      assertEquals(Set.of("Site"), new Chart().level(0).plot().dimFields());
   }

   @Test
   void childMilestonesDrawOnTheParentRow() {
      for(int level = 0; level <= 2; level++) {
         Plot plot = new Chart().level(level).plot();

         assertEquals(4, plot.milestones().size(), "milestones at level " + level);

         if(level == 2) {
            continue;
         }

         String parent = level == 0 ? "Site" : "Area";

         for(Mark point : plot.milestones()) {
            Mark bar = plot.bar(parent, point.value(parent));
            assertEquals(bar.bounds().getCenterY(), point.bounds().getCenterY(), 1,
                         "milestone " + point.value(MILESTONE) + " on its " + parent +
                         " row at level " + level);
         }
      }
   }

   @Test
   void milestonesCanBeSwitchedOff() {
      Plot on = new Chart().level(1).plot();
      SreeEnv.setProperty(MILESTONES_PROPERTY, "false");
      Plot off = new Chart().level(1).plot();

      assertEquals(4, on.milestones().size(), "premise");
      assertEquals(0, off.milestones().size());
      assertEquals(on.bars().size(), off.bars().size());

      for(Mark bar : off.bars()) {
         assertTrue(bar.summary());
         assertEquals(on.bar("Area", bar.value("Area")).value(START), bar.value(START));
         assertEquals(on.bar("Area", bar.value("Area")).value(END), bar.value(END));
      }

      // the switch only matters to the summary view
      assertEquals(4, new Chart().level(2).plot().milestones().size());
   }

   @Test
   void aGroupWithOnlyBlankEndChildrenDrawsNoSummaryButItsMilestones() {
      Plot plot = new Chart().blankEndArea().level(1).plot();

      assertEquals(5, plot.bars().size(), "no summary bar for A099");
      assertFalse(keys(plot.bars(), "Area").contains("A099"));
      assertEquals(5, plot.milestones().size());
      assertEquals(1, plot.milestones().stream().filter(m -> "A099".equals(m.value("Area")))
         .count(), "the milestone of A099 still draws");
   }

   @Test
   void aFacetedGanttWithAnXDimCollapses() {
      Plot plot = new Chart().phases().level(1).plot();

      assertEquals(5, plot.bars().size());
      assertTrue(plot.bars().stream().allMatch(Mark::summary));
      assertEquals(4, plot.milestones().size());
   }

   @Test
   void aBrushedChartDrawsFullyExpanded() {
      Plot plot = new Chart().brushed().level(1).plot();
      Plot expanded = new Chart().brushed().level(2).plot();

      // the brushed and the all-data passes draw the task bars, as when expanded
      assertEquals(expanded.bars().size(), plot.bars().size());
      assertEquals(7, plot.bars().stream()
         .map(b -> List.of(b.value("Site"), b.value("Area"), b.value("TC"))).distinct().count(),
         "a bar for each task");
      assertTrue(plot.bars().stream().noneMatch(Mark::summary));
      assertEquals(Set.of("Site", "Area", "TC"), plot.dimFields());
   }

   @Test
   void oneYDimIsNeverCollapsed() {
      Plot plot = new Chart().oneYDim().level(0).plot();

      assertEquals(7, plot.bars().size());
      assertTrue(plot.bars().stream().noneMatch(Mark::summary));
   }

   @Test
   void classicChartIsNeverCollapsed() {
      Plot plot = new Chart().classic().level(1).plot();

      // classic keeps every row, the milestone-only row included
      assertEquals(new Chart().classic().level(2).plot().bars().size(), plot.bars().size());
      assertEquals(8, plot.bars().size());
      assertTrue(plot.bars().stream().noneMatch(Mark::summary));
      assertEquals(Set.of("Site", "Area", "TC"), plot.dimFields());
   }

   @Test
   void aSummaryBarIsLabelledWithItsTaskCountPastItsEnd() {
      Plot plot = new Chart().level(1).plot();
      Mark a001 = plot.bar("Area", "A001");

      assertNotNull(a001.label(), "a count label");
      assertEquals("2 tasks", a001.label().getText());
      assertTrue(a001.label().getBounds().getMinX() >= a001.bounds().getMaxX() - 0.5,
                 "the label is past the bar's end: " + a001.label().getBounds() + " " +
                 a001.bounds());
   }

   @Test
   void aSummaryBarOfOneTaskIsLabelledInTheSingular() {
      Mark a012 = new Chart().level(1).plot().bar("Area", "A012");

      assertEquals(1, a012.value(GanttSummaryDataSet.COUNT_COLUMN), "premise: one task");
      assertEquals("1 task", a012.label().getText());
   }

   @Test
   void aSiteSummaryBarCountsItsTasks() {
      Plot plot = new Chart().level(0).plot();
      Mark site = plot.bar("Site", "Site 01");

      // A001 TC1, A001 TC2, A012 TC1, A047 TC1 (A047 TC2 is a milestone only), over 3 areas
      assertEquals(4, site.value(GanttSummaryDataSet.COUNT_COLUMN));
      assertNotNull(site.label(), "a count label");
      assertEquals("4 tasks", site.label().getText(), "the rows counted are the tasks");
   }

   @Test
   void aTaskWithSeveralMilestoneRowsCountsOnce() {
      // A001 TC1 has three milestones: Jan 9, Jan 12 and Jan 15
      Plot plot = new Chart().moreMilestones().level(1).plot();
      Mark a001 = plot.bar("Area", "A001");

      assertEquals(6, plot.milestones().size(), "premise: the extra milestones draw");
      assertEquals(2, a001.value(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals("2 tasks", a001.label().getText());
      // TC1 100% over 10 days, TC2 50% over 7 days, TC1 weighed once
      assertEquals((1.0 * 10 + 0.5 * 7) / 17, ((Number) a001.value(PROGRESS)).doubleValue(), 1e-9);
      // the Site level counts the task once too
      assertEquals(4, new Chart().moreMilestones().level(0).plot().bar("Site", "Site 01")
         .value(GanttSummaryDataSet.COUNT_COLUMN));
   }

   @Test
   void aSummaryBarCarriesItsGroupsProgressAndBaseline() {
      Plot plot = new Chart().level(1).plot();
      Mark a001 = plot.bar("Area", "A001");

      // TC1 100% over 10 days, TC2 50% over 7 days
      assertEquals((1.0 * 10 + 0.5 * 7) / 17, ((Number) a001.value(PROGRESS)).doubleValue(), 1e-9);
      assertEquals(day(0, 8), a001.value(BASELINE_START));
      assertEquals(day(0, 30), a001.value(BASELINE_END));
      assertFalse(Double.isNaN(a001.geometry().getBaselineFrom()),
                  "the bar carries its baseline strip");
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final VSChartAggregateRef START_REF = agg("Start", "Min");
   private static final VSChartAggregateRef END_REF = agg("End", "Max");
   private static final VSChartAggregateRef MILESTONE_REF = agg("Due", "Max");
   private static final VSChartAggregateRef PROGRESS_REF = agg("Progress", "Sum");
   private static final VSChartAggregateRef BASELINE_START_REF = agg("BStart", "Min");
   private static final VSChartAggregateRef BASELINE_END_REF = agg("BEnd", "Max");
   private static final String START = GraphUtil.getName(START_REF);
   private static final String END = GraphUtil.getName(END_REF);
   private static final String MILESTONE = GraphUtil.getName(MILESTONE_REF);
   private static final String PROGRESS = GraphUtil.getName(PROGRESS_REF);
   private static final String BASELINE_START = GraphUtil.getName(BASELINE_START_REF);
   private static final String BASELINE_END = GraphUtil.getName(BASELINE_END_REF);

   /**
    * Site > Area > TC: 7 task rows over 5 areas and 2 sites, plus a milestone-only row (A047 TC2,
    * Start = End). 4 milestones: A001 TC1 on its Start, A001 TC2 on its End, A047 TC2, A064 TC1.
    */
   private static Object[][] rows() {
      return new Object[][] {
         { "Site 01", "A001", "TC1", day(0, 9), day(0, 19), day(0, 9), 1.0, day(0, 8), day(0, 18) },
         { "Site 01", "A001", "TC2", day(0, 22), day(0, 29), day(0, 29), 0.5, day(0, 20), day(0, 30) },
         { "Site 01", "A012", "TC1", day(0, 14), day(0, 23), null, 0.2, null, null },
         { "Site 01", "A047", "TC1", day(1, 9), day(1, 21), null, null, null, null },
         { "Site 01", "A047", "TC2", day(1, 13), day(1, 13), day(1, 13), null, null, null },
         { "Site 02", "A024", "TC1", day(0, 4), day(0, 12), null, 0.0, null, null },
         { "Site 02", "A024", "TC2", day(0, 16), day(0, 22), null, 0.0, null, null },
         { "Site 02", "A064", "TC1", day(0, 30), day(1, 10), day(1, 5), 0.3, null, null },
      };
   }

   private static final class Chart {
      Chart level(int level) {
         this.level = level;
         return this;
      }

      Chart classic() {
         modern = false;
         return this;
      }

      Chart brushed() {
         brushed = true;
         return this;
      }

      Chart phases() {
         phases = true;
         return this;
      }

      Chart oneYDim() {
         oneYDim = true;
         return this;
      }

      // an area whose only task has no End: no bar, a milestone
      Chart blankEndArea() {
         blankEnd = true;
         return this;
      }

      // two more milestones on A001 TC1, each a row repeating the task's Start, End, Progress
      // and baseline
      Chart moreMilestones() {
         moreMilestones = true;
         return this;
      }

      Plot plot() {
         List<VSChartDimensionRef> ydims = new ArrayList<>();

         if(oneYDim) {
            ydims.add(dim("TC"));
         }
         else {
            ydims.add(dim("Site"));
            ydims.add(dim("Area"));
            ydims.add(dim("TC"));
         }

         VSChartDimensionRef phase = phases ? dim("Phase") : null;
         GanttVSChartInfo gantt = new GanttVSChartInfo();
         gantt.setChartType(GraphTypes.CHART_GANTT);
         gantt.setRTChartType(GraphTypes.CHART_GANTT);

         for(VSChartDimensionRef y : ydims) {
            gantt.addYField(y);
         }

         if(phase != null) {
            gantt.addXField(phase);
            gantt.setRTXFields(new ChartRef[] { phase });
         }

         gantt.setRTYFields(ydims.toArray(new ChartRef[0]));
         gantt.setStartField(START_REF);
         gantt.setEndField(END_REF);
         gantt.setMilestoneField(MILESTONE_REF);
         gantt.setProgressField(PROGRESS_REF);
         gantt.setBaselineStartField(BASELINE_START_REF);
         gantt.setBaselineEndField(BASELINE_END_REF);
         gantt.setRTStartField(START_REF);
         gantt.setRTEndField(END_REF);
         gantt.setRTMilestoneField(MILESTONE_REF);
         gantt.setRTProgressField(PROGRESS_REF);
         gantt.setRTBaselineStartField(BASELINE_START_REF);
         gantt.setRTBaselineEndField(BASELINE_END_REF);

         List<Object[]> table = new ArrayList<>();
         List<Object> header = new ArrayList<>(List.of("Site", "Area", "TC", START, END,
                                                       MILESTONE, PROGRESS, BASELINE_START,
                                                       BASELINE_END));

         if(phases) {
            header.add("Phase");
         }

         table.add(header.toArray());
         List<Object[]> body = new ArrayList<>(Arrays.asList(rows()));

         if(blankEnd) {
            body.add(new Object[] { "Site 02", "A099", "TC1", day(0, 6), null, day(0, 15),
                                    null, null, null });
         }

         if(moreMilestones) {
            for(Date due : new Date[] { day(0, 12), day(0, 15) }) {
               body.add(new Object[] { "Site 01", "A001", "TC1", day(0, 9), day(0, 19), due,
                                       1.0, day(0, 8), day(0, 18) });
            }
         }

         for(Object[] row : body) {
            List<Object> cells = new ArrayList<>(Arrays.asList(row));

            if(phases) {
               cells.add("Site 01".equals(row[0]) ? "P1" : "P2");
            }

            table.add(cells.toArray());
         }

         Object[][] rows = table.toArray(new Object[0][]);
         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVSChartInfo(gantt);
         info.setChartDescriptor(new ChartDescriptor());

         if(modern) {
            info.setVizMark(VizMark.MODERN_LIGHT);
         }

         info.setGanttDeepestLevel(level);

         Dimension size = new Dimension(880, 640);
         DataSet adata = brushed ? new DefaultDataSet(rows) : null;
         GraphGenerator gen = GraphGenerator.getGenerator(info, adata, new DefaultDataSet(rows),
                                                          new VariableTable(), null,
                                                          XSourceInfo.NONE, size);
         EGraph graph = gen.createEGraph();
         VGraph vgraph = Plotter.getPlotter(graph)
            .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
         Plot plot = new Plot(graph);
         plot.collect(vgraph);
         return plot;
      }

      private int level;
      private boolean modern = true;
      private boolean brushed;
      private boolean phases;
      private boolean oneYDim;
      private boolean blankEnd;
      private boolean moreMilestones;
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
      Plot(EGraph graph) {
         this.graph = graph;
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

      List<Mark> bars() {
         return bars;
      }

      List<Mark> milestones() {
         return milestones;
      }

      Mark bar(String col, Object value) {
         return bars.stream().filter(b -> Objects.equals(value, b.value(col))).findFirst()
            .orElseGet(() -> fail("no bar for " + col + " = " + value));
      }

      Mark milestone(Date date) {
         return milestones.stream().filter(m -> date.equals(m.value(MILESTONE))).findFirst()
            .orElseGet(() -> fail("no milestone on " + date));
      }

      // the dimension fields of the coordinate's scales
      Set<String> dimFields() {
         Set<String> fields = new HashSet<>();

         for(Scale scale : graph.getCoordinate().getScales()) {
            for(String field : scale.getFields()) {
               if(Set.of("Site", "Area", "TC").contains(field)) {
                  fields.add(field);
               }
            }
         }

         return fields;
      }

      private final EGraph graph;
      private final List<Mark> bars = new ArrayList<>();
      private final List<Mark> milestones = new ArrayList<>();
   }

   private static Set<Object> keys(List<Mark> marks, String col) {
      Set<Object> keys = new HashSet<>();

      for(Mark mark : marks) {
         keys.add(mark.value(col));
      }

      return keys;
   }

   private static Date day(int month, int day) {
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
}
