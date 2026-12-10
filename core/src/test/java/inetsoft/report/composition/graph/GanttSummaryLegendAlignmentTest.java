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

import inetsoft.graph.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.guide.legend.LegendGroup;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.sql.Timestamp;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt with a top legend row: the bars' color legend and the milestones' color legend
 * when expanded, only the milestones' at a collapsed level (the summary bars are neutral). The
 * row left at a collapsed level follows the legend alignment (Start, Center, End) as a single
 * legend does on any chart, and the expanded two-legend row keeps following it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryLegendAlignmentTest {
   @ParameterizedTest
   @ValueSource(ints = { 1, 0 })
   void theRemainingLegendStartsAtThePlotsLeftEdge(int level) {
      VGraph v = plot(level, GraphConstants.LEFT_ALIGNMENT);
      assertEquals(1, v.getLegendGroup().getLegendCount(), "premise: only the milestone legend");
      assertEquals(want(v, GraphConstants.LEFT_ALIGNMENT), rowMinX(v), 0.5, describe(v));
   }

   @ParameterizedTest
   @ValueSource(ints = { 1, 0 })
   void theRemainingLegendCentresOnThePlot(int level) {
      VGraph v = plot(level, GraphConstants.CENTER_ALIGNMENT);
      assertEquals(1, v.getLegendGroup().getLegendCount(), "premise: only the milestone legend");
      assertEquals(want(v, GraphConstants.CENTER_ALIGNMENT), rowMinX(v), 0.5, describe(v));
   }

   @ParameterizedTest
   @ValueSource(ints = { 1, 0 })
   void theRemainingLegendEndsAtThePlotsRightEdge(int level) {
      VGraph v = plot(level, GraphConstants.RIGHT_ALIGNMENT);
      assertEquals(1, v.getLegendGroup().getLegendCount(), "premise: only the milestone legend");
      assertEquals(want(v, GraphConstants.RIGHT_ALIGNMENT), rowMinX(v), 0.5, describe(v));
   }

   // the legend takes its content width, as a single legend on any chart
   @ParameterizedTest
   @ValueSource(ints = { 1, 0 })
   void theRemainingLegendKeepsItsContentWidth(int level) {
      for(int align : ALIGNMENTS) {
         VGraph v = plot(level, align);
         assertEquals(rowNeed(v), rowMaxX(v) - rowMinX(v), 0.5, describe(v));
      }
   }

   // control: the expanded row of two legends follows the alignment
   @ParameterizedTest
   @ValueSource(ints = { GraphConstants.LEFT_ALIGNMENT, GraphConstants.CENTER_ALIGNMENT,
                         GraphConstants.RIGHT_ALIGNMENT })
   void theExpandedRowOfTwoLegendsFollowsTheAlignment(int align) {
      VGraph v = plot(2, align);
      assertEquals(2, v.getLegendGroup().getLegendCount(), "premise: two legends");
      assertEquals(rowNeed(v), rowMaxX(v) - rowMinX(v), 0.5, describe(v));
      assertEquals(want(v, align), rowMinX(v), 0.5, describe(v));
      assertEquals(legend(v, 0).getMaxX(), legend(v, 1).getX(), 0.5, "side by side");
   }

   private static final int[] ALIGNMENTS = { GraphConstants.LEFT_ALIGNMENT,
      GraphConstants.CENTER_ALIGNMENT, GraphConstants.RIGHT_ALIGNMENT };

   // LegendGroup's rule: from the plot's edge (or centre) when the row fits the group from there,
   // else from the group's
   private static double want(VGraph v, int align) {
      Rectangle2D plot = v.getPlotBounds();
      Rectangle2D g = v.getLegendGroup().getBounds();
      double need = rowNeed(v);
      double x;

      switch(align) {
      case GraphConstants.LEFT_ALIGNMENT:
         x = plot.getX() + need <= g.getMaxX() ? plot.getX() : g.getX();
         break;
      case GraphConstants.CENTER_ALIGNMENT:
         x = plot.getCenterX() - need / 2;

         if(x < g.getX() || x + need > g.getMaxX()) {
            x = g.getX() + (g.getWidth() - need) / 2;
         }

         break;
      default:
         x = plot.getMaxX() - need >= g.getX() ? plot.getMaxX() - need : g.getMaxX() - need;
      }

      return Math.max(g.getX(), Math.min(x, g.getMaxX() - need));
   }

   private static String describe(VGraph v) {
      StringBuilder s = new StringBuilder("plot " + v.getPlotBounds() + " group " +
                                          v.getLegendGroup().getBounds() + " need " + rowNeed(v));

      for(int i = 0; i < v.getLegendGroup().getLegendCount(); i++) {
         s.append(" legend").append(i).append(' ').append(legend(v, i))
            .append(" field ").append(v.getLegendGroup().getLegend(i).getVisualFrame().getField());
      }

      return s.toString();
   }

   private static double rowNeed(VGraph v) {
      LegendGroup g = v.getLegendGroup();
      double h = g.getBounds().getHeight();
      double w = g.getBounds().getWidth();
      double t = 0;

      for(int i = 0; i < g.getLegendCount(); i++) {
         t += g.getLegend(i).getPreferredWidth(h, w);
      }

      return t;
   }

   private static double rowMinX(VGraph v) {
      return legend(v, 0).getX();
   }

   private static double rowMaxX(VGraph v) {
      return legend(v, v.getLegendGroup().getLegendCount() - 1).getMaxX();
   }

   private static Rectangle2D legend(VGraph v, int index) {
      return v.getLegendGroup().getLegend(index).getBounds();
   }

   // ---- harness (the progress dashboard's shape, as GanttSummaryRealShapeTest) ---------------

   private static final String FORMULA = "none";
   private static final String START = GraphUtil.getName(agg("startDateTime"));
   private static final String END = GraphUtil.getName(agg("endDateTime"));
   private static final String MILESTONE = GraphUtil.getName(agg("MilestoneDate"));
   private static final String BASELINE_START = GraphUtil.getName(agg("BStart"));
   private static final String BASELINE_END = GraphUtil.getName(agg("BEnd"));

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
    * @param level the deepest visible Y level, 2 expanded (Task), 1 Area, 0 Site.
    * @param alignment the legend row's alignment.
    */
   private static VGraph plot(int level, int alignment) {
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
      start.setColorField(aesthetic("StatusColor", new CategoricalColorFrameWrapper()));
      end.setColorField(aesthetic("StatusColor", new CategoricalColorFrameWrapper()));
      start.setTextField(aesthetic("TCNumber", new DefaultTextFrameWrapper()));
      milestone.setColorField(aesthetic("MilestoneStatus", new CategoricalColorFrameWrapper()));
      gantt.setMultiStyles(true);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getLegendsDescriptor().setLayout(GraphConstants.TOP);
      desc.getLegendsDescriptor().setAlignment(alignment);
      info.setChartDescriptor(desc);
      info.setVizMark(VizMark.MODERN_LIGHT);

      List<VSDataRef> refs = new ArrayList<>(Arrays.asList(ydims));
      refs.addAll(List.of(dim("StatusColor"), dim("TCNumber"), dim("MilestoneStatus"),
                          start, end, milestone, baselineStart, baselineEnd));
      DataSet source = new VSDataSet(new DefaultTableLens(rows()),
                                     refs.toArray(new VSDataRef[0]));

      Dimension size = new Dimension(880, 640);
      info.setGanttDeepestLevel(level);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, source, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      assertEquals(GraphConstants.TOP, graph.getLegendLayout(), "premise: a top row");
      assertEquals(alignment, graph.getLegendAlignment(), "premise: the alignment reaches the graph");
      return Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
   }

   private static Timestamp ts(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month, day);
      return new Timestamp(cal.getTimeInMillis());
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
