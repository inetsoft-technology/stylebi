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
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.visual.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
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
import java.sql.Timestamp;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A collapsed Gantt on data shaped as a progress dashboard's: a task's bar and its milestones
 * are separate rows (a bar row has Start, End and the baseline and no milestone; a milestone
 * row has only the milestone), the dates are not aggregated, the bars are colored and labelled
 * by bar-level fields and the milestones by their own status. Each group draws one summary bar
 * spanning its bar rows, also when the chart's script reads the chart's data set.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryRealShapeTest {
   @Test
   void premiseExpandedDrawsATaskBarPerBarRow() {
      Plot plot = plot(2, false);

      assertEquals(5, plot.bars.size(), "one bar per bar row");
      assertTrue(plot.bars.stream().noneMatch(Mark::summary));
      assertEquals(4, plot.milestones.size());
   }

   @Test
   void areaLevelDrawsASummaryBarPerArea() {
      assertAreaSummaries(plot(1, false));
   }

   @Test
   void siteLevelDrawsASummaryBarPerSite() {
      assertSiteSummaries(plot(0, false));
   }

   // a script that reads the data set (a Today line to dataset.getRowCount()) has the chart
   // plot the script's data set: the summary rows must stay in it
   @Test
   void aScriptReadingTheDataSetKeepsTheAreaSummaryBars() {
      assertAreaSummaries(plot(1, true));
   }

   @Test
   void aScriptReadingTheDataSetKeepsTheSiteSummaryBars() {
      assertSiteSummaries(plot(0, true));
   }

   @Test
   void aScriptReadingTheDataSetKeepsTheExpandedBars() {
      Plot plot = plot(2, true);

      assertEquals(5, plot.bars.size());
      assertTrue(plot.bars.stream().noneMatch(Mark::summary));
      assertEquals(4, plot.milestones.size());
   }

   // the summary bars are drawn in a neutral color, so the bars' color legend means nothing at
   // a collapsed level; the milestones keep theirs at every level
   @Test
   void expandedShowsTheBarAndTheMilestoneColorLegends() {
      List<String> legends = plot(2, false).legends;

      assertEquals(Set.of("StatusColor", "MilestoneStatus"), new HashSet<>(legends),
                   "the bars' and the milestones' color legends: " + legends);
      assertEquals(2, legends.size(), "one legend each: " + legends);
   }

   @Test
   void areaLevelShowsOnlyTheMilestoneColorLegend() {
      List<String> legends = plot(1, false).legends;

      assertEquals(List.of("MilestoneStatus"), legends, "only the milestones' color legend");
   }

   @Test
   void siteLevelShowsOnlyTheMilestoneColorLegend() {
      List<String> legends = plot(0, false).legends;

      assertEquals(List.of("MilestoneStatus"), legends, "only the milestones' color legend");
   }

   // bars and milestones colored by one field: at a collapsed level the legend is the
   // milestones', and it keeps the expanded values and colors (no entry from a summary row)
   @Test
   void premiseASharedColorFieldHasOneLegendWhenExpanded() {
      Plot plot = plot(2, false, true);

      assertEquals(List.of("StatusColor"), plot.legends);
      assertEquals(List.of("Complete", "Future", "Overdue"),
                   new ArrayList<>(plot.entries.get("StatusColor").keySet()));
   }

   @Test
   void areaLevelKeepsTheSharedColorLegendAsExpanded() {
      assertSharedLegendAsExpanded(1);
   }

   @Test
   void siteLevelKeepsTheSharedColorLegendAsExpanded() {
      assertSharedLegendAsExpanded(0);
   }

   @Test
   void aScriptReadingTheDataSetKeepsTheSharedColorLegendAsExpanded() {
      assertSharedLegendAsExpanded(1, true);
      assertSharedLegendAsExpanded(0, true);
   }

   private static void assertSharedLegendAsExpanded(int level) {
      assertSharedLegendAsExpanded(level, false);
   }

   private static void assertSharedLegendAsExpanded(int level, boolean script) {
      Map<Object, String> expanded = plot(2, script, true).entries.get("StatusColor");
      Plot plot = plot(level, script, true);

      assertEquals(List.of("StatusColor"), plot.legends, "the milestones' legend");
      assertEquals(expanded, plot.entries.get("StatusColor"),
                   "the expanded values and colors, no blank entry");
   }

   private static void assertAreaSummaries(Plot plot) {
      assertEquals(3, plot.bars.size(), "a summary bar per area: " + plot.bars);
      assertTrue(plot.bars.stream().allMatch(Mark::summary), "only summary bars: " + plot.bars);
      Mark a1 = plot.bar("Area", "Area 1");
      // g1 Jan 9 - Jan 19, g2 Jan 22 - Jan 29; the milestone rows have no Start or End
      assertEquals(day(0, 9).getTime(), ((Date) a1.value(START)).getTime());
      assertEquals(day(0, 29).getTime(), ((Date) a1.value(END)).getTime());
      assertEquals(2, a1.value(GanttSummaryDataSet.COUNT_COLUMN), "two tasks");
      assertEquals(day(0, 8).getTime(), ((Date) a1.value(BASELINE_START)).getTime());
      assertEquals(day(0, 30).getTime(), ((Date) a1.value(BASELINE_END)).getTime());
      assertFalse(Double.isNaN(a1.geometry().getBaselineFrom()), "the baseline strip");
      assertEquals(4, plot.milestones.size(), "the milestones draw on their area's row");

      for(Mark point : plot.milestones) {
         Mark bar = plot.bar("Area", point.value("Area"));
         assertEquals(bar.bounds().getCenterY(), point.bounds().getCenterY(), 1,
                      "milestone on its area's row");
      }
   }

   private static void assertSiteSummaries(Plot plot) {
      assertEquals(2, plot.bars.size(), "a summary bar per site: " + plot.bars);
      assertTrue(plot.bars.stream().allMatch(Mark::summary), "only summary bars: " + plot.bars);
      assertEquals(3, plot.bar("Site", "Site 01").value(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals(2, plot.bar("Site", "Site 02").value(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals(4, plot.milestones.size());
   }

   // ---- harness -----------------------------------------------------------------------------

   // the dashboard's dates are not aggregated
   private static final String FORMULA = "none";
   private static final String START = GraphUtil.getName(agg("startDateTime"));
   private static final String END = GraphUtil.getName(agg("endDateTime"));
   private static final String MILESTONE = GraphUtil.getName(agg("MilestoneDate"));
   private static final String BASELINE_START = GraphUtil.getName(agg("BStart"));
   private static final String BASELINE_END = GraphUtil.getName(agg("BEnd"));

   /**
    * Site > Area > Task. Bar rows: Start, End, baseline, a status and a TC number, no
    * milestone. Milestone rows: only the milestone and its own status. 5 tasks over 3 areas and
    * 2 sites, 4 milestones.
    */
   private static Object[][] rows(boolean shared) {
      Object[][] rows = rows();

      // one status column for both: a milestone row carries its milestone's status in it
      for(int r = 1; shared && r < rows.length; r++) {
         if(rows[r][5] != null) {
            rows[r][3] = rows[r][5];
         }
      }

      return rows;
   }

   private static Object[][] rows() {
      return new Object[][] {
         { "Site", "Area", "Task", "StatusColor", "TCNumber", "MilestoneStatus",
           START, END, MILESTONE, BASELINE_START, BASELINE_END },
         { "Site 01", "Area 1", "g1", "Complete", "TC1", null,
           ts(0, 9), ts(0, 19), null, ts(0, 8), ts(0, 18) },
         { "Site 01", "Area 1", "g2", "Future", "TC2", null,
           ts(0, 22), ts(0, 29), null, ts(0, 20), ts(0, 30) },
         { "Site 01", "Area 1", "g1", null, "TC1", "Future", null, null, ts(0, 12), null, null },
         { "Site 01", "Area 1", "g2", null, "TC2", "Future", null, null, ts(0, 25), null, null },
         { "Site 01", "Area 2", "g3", "Complete", "TC1", null,
           ts(1, 2), ts(1, 12), null, ts(1, 1), ts(1, 10) },
         { "Site 01", "Area 2", "g3", null, "TC1", "Overdue", null, null, ts(1, 5), null, null },
         { "Site 02", "Area 3", "g4", "Future", "TC1", null,
           ts(0, 4), ts(0, 12), null, ts(0, 4), ts(0, 14) },
         { "Site 02", "Area 3", "g5", "Complete", "TC2", null,
           ts(0, 16), ts(0, 22), null, ts(0, 15), ts(0, 21) },
         { "Site 02", "Area 3", "g5", null, "TC2", "Future", null, null, ts(0, 20), null, null },
      };
   }

   /**
    * @param scriptReadsDataset true for a chart with a script that reads the chart's data set.
    */
   private static Plot plot(int level, boolean scriptReadsDataset) {
      return plot(level, scriptReadsDataset, false);
   }

   /**
    * @param shared true to color the bars and the milestones by one field, StatusColor.
    */
   private static Plot plot(int level, boolean scriptReadsDataset, boolean shared) {
      VSChartDimensionRef[] ydims = { dim("Site"), dim("Area"), dim("Task") };
      VSChartAggregateRef start = agg("startDateTime");
      VSChartAggregateRef end = agg("endDateTime");
      VSChartAggregateRef milestone = agg("MilestoneDate");
      VSChartAggregateRef baselineStart = agg("BStart");
      VSChartAggregateRef baselineEnd = agg("BEnd");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);

      for(VSChartDimensionRef y : ydims) {
         gantt.addYField(y);
      }

      gantt.setRTYFields(ydims);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setMilestoneField(milestone);
      gantt.setBaselineStartField(baselineStart);
      gantt.setBaselineEndField(baselineEnd);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setRTMilestoneField(milestone);
      gantt.setRTBaselineStartField(baselineStart);
      gantt.setRTBaselineEndField(baselineEnd);
      // the bars colored and labelled by bar-level fields, the milestones by their own status
      start.setColorField(aesthetic("StatusColor", new CategoricalColorFrameWrapper()));
      end.setColorField(aesthetic("StatusColor", new CategoricalColorFrameWrapper()));
      start.setTextField(aesthetic("TCNumber", new DefaultTextFrameWrapper()));
      milestone.setColorField(aesthetic(shared ? "StatusColor" : "MilestoneStatus",
                                        new CategoricalColorFrameWrapper()));
      gantt.setMultiStyles(true);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);

      // the chart's data as a viewsheet query returns it
      List<VSDataRef> refs = new ArrayList<>(Arrays.asList(ydims));
      refs.addAll(List.of(dim("StatusColor"), dim("TCNumber"), dim("MilestoneStatus"),
                          start, end, milestone, baselineStart, baselineEnd));
      DataSet source = new VSDataSet(new DefaultTableLens(rows(shared)),
                                     refs.toArray(new VSDataRef[0]));

      Dimension size = new Dimension(880, 640);
      info.setGanttDeepestLevel(level);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, source, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      // a script that reads the data set gets the chart's query data (a copy of the source),
      // and the chart is then plotted with it
      DataSet data = scriptReadsDataset ?
         VGraphPair.scriptDataSet(gen.getData(), (DataSet) source.clone()) : gen.getData();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(data, 0, 0, size.width, size.height);
      Plot plot = new Plot();
      plot.collect(vgraph);
      LegendGroup legends = vgraph.getLegendGroup();

      for(int i = 0; legends != null && i < legends.getLegendCount(); i++) {
         VisualFrame frame = legends.getLegend(i).getVisualFrame();
         Map<Object, String> entries = new LinkedHashMap<>();

         for(Object value : frame.getValues()) {
            entries.put(value, frame instanceof ColorFrame color ?
               String.valueOf(color.getColor(value)) : null);
         }

         plot.legends.add(frame.getField());
         plot.entries.put(frame.getField(), entries);
      }

      return plot;
   }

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

      java.awt.geom.Rectangle2D bounds() {
         return vo.getBounds();
      }

      @Override
      public String toString() {
         return value("Site") + "/" + value("Area") + "/" + value("Task") +
            (summary() ? " (summary)" : "");
      }
   }

   private static final class Plot {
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
            .orElseGet(() -> fail("no bar for " + col + " = " + value + " in " + bars));
      }

      private final List<Mark> bars = new ArrayList<>();
      private final List<Mark> milestones = new ArrayList<>();
      // the field of each legend of the chart
      private final List<String> legends = new ArrayList<>();
      // the values of each legend, in order, with their colors (null for a non-color legend)
      private final Map<String, Map<Object, String>> entries = new HashMap<>();
   }

   private static Timestamp ts(int month, int day) {
      return new Timestamp(day(month, day).getTime());
   }

   private static Date day(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month, day);
      return cal.getTime();
   }

   private static VSAestheticRef aesthetic(String column, VisualFrameWrapper wrapper) {
      VSChartDimensionRef dim = dim(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(FORMULA);
      return agg;
   }
}
