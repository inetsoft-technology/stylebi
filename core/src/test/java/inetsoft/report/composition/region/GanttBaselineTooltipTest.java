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
package inetsoft.report.composition.region;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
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
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The modern Gantt tooltip adds a "Baseline: {start} to {end}" line, with the dates formatted
 * like the Start and End, printed only when both baseline dates are present. A row that has only
 * a baseline (no drawable bar) shows its task labels and that line, no Start or End.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBaselineTooltipTest {
   @Test
   void testTooltipShowsBaselineLine() {
      String tip = tip(plot(new Object[][] { row("T0", jan(5), jan(25), jan(3), jan(20)) },
                            false, null), "T0");
      String line = line(tip, "Baseline");

      assertNotNull(line, tip);
      assertTrue(line.contains(" to "), line);
      // after the lines the bar already had
      assertEquals("Baseline", lines(tip).get(lines(tip).size() - 1).split(COLON)[0], tip);
   }

   @Test
   void testBaselineDatesFormattedLikeStart() {
      // the Start and End take Jan 3 and Jan 20 here, so their text is the format to match
      String bar = tip(plot(new Object[][] { row("T0", jan(3), jan(20), jan(1), jan(2)) },
                            false, null), "T0");
      String start = line(bar, "Min(Start)").substring("Min(Start)".length() + COLON.length());
      String end = line(bar, "Max(End)").substring("Max(End)".length() + COLON.length());
      assertFalse(start.isEmpty(), bar);

      String tip = tip(plot(new Object[][] { row("T0", jan(5), jan(25), jan(3), jan(20)) },
                            false, null), "T0");
      assertEquals(BASELINE_LINE + start + " to " + end, line(tip, "Baseline"), tip);
   }

   @Test
   void testNoBaselineLineWhenEitherBlank() {
      Object[][] blanks = {
         row("T0", jan(5), jan(25), null, jan(20)),
         row("T0", jan(5), jan(25), jan(3), null),
         row("T0", jan(5), jan(25), null, null)
      };

      for(Object[] blank : blanks) {
         String tip = tip(plot(new Object[][] { blank }, false, null), "T0");
         assertFalse(tip.contains("Baseline"), tip);
         assertTrue(tip.contains("T0"), tip);
      }
   }

   @Test
   void testNoBaselineBoundHasNoBaselineLine() {
      Object[][] rows = { { "T0", jan(5), jan(25) } };
      String tip = tip(plot(rows, false, null), "T0");
      assertFalse(tip.contains("Baseline"), tip);
      assertTrue(tip.contains("T0"), tip);
   }

   @Test
   void testStripOnlyTooltipHasLabelsAndBaselineOnly() {
      // no Start or End: only the baseline is drawn, as a strip
      String tip = tip(plot(new Object[][] { row("T0", null, null, jan(3), jan(20)) },
                            false, null), "T0");

      assertTrue(tip.contains("T0"), tip);
      assertNotNull(line(tip, "Baseline"), tip);
      assertNull(line(tip, "Min(Start)"), tip);
      assertNull(line(tip, "Max(End)"), tip);
      // the task and the baseline line, nothing else
      assertEquals(2, lines(tip).size(), tip);
   }

   @Test
   void testCustomTooltipIndicesUnchanged() {
      // list order: Task {0}, Start {1}, End {2}, Milestone {3}, then Baseline Start {4} and
      // End {5} (the Progress, when bound, comes before them)
      String tipfmt = "{0}|{3}";
      String with = tip(plot(new Object[][] { row("T0", jan(5), jan(25), jan(10), jan(3), jan(20)) },
                             true, tipfmt), "T0");
      Object[][] noBaseline = { { "T0", jan(5), jan(25), jan(10) } };
      String without = tip(plot(noBaseline, true, tipfmt), "T0");

      assertTrue(with.contains("T0|"), with);
      assertEquals(without, with, "the milestone stays {3}");

      // {4} is the Baseline Start, formatted as {1} formats a Start on the same date
      String last = tip(plot(new Object[][] { row("T0", jan(5), jan(25), jan(10), jan(3), jan(20)) },
                             true, "{0}|{4}"), "T0");
      String start = tip(plot(new Object[][] { row("T0", jan(3), jan(25), jan(10), jan(3), jan(20)) },
                              true, "{0}|{1}"), "T0");
      assertTrue(start.matches("(?s).*T0\\|.+"), start);
      assertEquals(start, last);
   }

   @Test
   void testHoverOnStripShowsBarTooltip() {
      Plot plot = plot(new Object[][] { row("T0", jan(5), jan(25), jan(3), jan(20)),
                                        row("T1", jan(2), jan(28), null, null) }, false, null);
      ElementVO vo = bar(plot, "T0");
      Rectangle2D strip = ((BarVO) vo).getBaselineStripBounds();
      Rectangle2D box = vo.getShapes()[0].getBounds2D();
      // the chart's y runs up, the regions' down
      AffineTransform flip = new AffineTransform(1, 0, 0, -1, 0, 240);
      PlotArea area = area(plot, new IndexedSet<>(), flip);

      assertNotNull(strip, "premise: the bar draws a strip");

      Point onBar = hit(area, flip.transform(new Point2D.Double(box.getCenterX(),
                                                                box.getCenterY()), null));
      Point onStrip = hit(area, flip.transform(new Point2D.Double(strip.getCenterX(),
                                                                  strip.getCenterY()), null));

      assertEquals(new Point(vo.getRowIndex(), vo.getColIndex()), onBar, "premise");
      assertEquals(onBar, onStrip, "the strip is the bar's");
      assertEquals(area.getTooltips().get(onBar), area.getTooltips().get(onStrip));
      assertTrue(area.getTooltips().get(onStrip).contains("T0"));
      assertTrue(area.getTooltips().get(onStrip).contains("Baseline"));
   }

   // the data point whose shapes hold the point, asserting there is exactly one
   private static Point hit(PlotArea area, Point2D at) {
      List<Point> hits = area.getShapes().entrySet().stream()
         .filter(e -> e.getValue().stream().anyMatch(s -> s.contains(at)))
         .map(Map.Entry::getKey).toList();

      assertEquals(1, hits.size(), "one mark at " + at + ": " + hits);
      return hits.get(0);
   }

   // the text of the line labeled name (the card puts each line in a div), or null
   private static String line(String tip, String name) {
      for(String line : lines(tip)) {
         if(line.startsWith(name + COLON)) {
            return line;
         }
      }

      return null;
   }

   private static List<String> lines(String tip) {
      List<String> lines = new ArrayList<>();

      for(String line : tip.split("</div>")) {
         line = line.replaceAll("<[^>]*>", "").trim();

         if(!line.isEmpty()) {
            lines.add(line);
         }
      }

      return lines;
   }

   private static String tip(Plot plot, String task) {
      ElementVO vo = bar(plot, task);
      IndexedSet<String> palette = new IndexedSet<>();
      PlotArea area = area(plot, palette);
      ChartToolTip tooltip = area.getToolTip(vo, -1, plot.vgraph, false, null);
      return tooltip.getTooltip(palette);
   }

   private static ElementVO bar(Plot plot, String task) {
      for(int i = 0; i < plot.vgraph.getVisualCount(); i++) {
         if(plot.vgraph.getVisual(i) instanceof ElementVO vo &&
            vo.getGeometry() instanceof IntervalGeometry g &&
            g.getElement() instanceof IntervalElement &&
            task.equals(plot.data.getData("Task", g.getSubRowIndex())))
         {
            return vo;
         }
      }

      return fail("no bar for " + task);
   }

   private static PlotArea area(Plot plot, IndexedSet<String> palette) {
      return area(plot, palette, new AffineTransform());
   }

   private static PlotArea area(Plot plot, IndexedSet<String> palette, AffineTransform trans) {
      return new PlotArea(plot.vgraph, plot.vgraph, plot.egraph,
                          new Rectangle2D.Double(0, 0, 400, 240), trans, palette,
                          plot.chartInfo, false, "chart");
   }

   private record Plot(DataSet data, VGraph vgraph, EGraph egraph, ChartInfo chartInfo) {
   }

   // Task, Start, End, Baseline Start, Baseline End
   private static Object[] row(String task, Object start, Object end, Object blStart,
                               Object blEnd)
   {
      return new Object[] { task, start, end, blStart, blEnd };
   }

   // Task, Start, End, Due, Baseline Start, Baseline End
   private static Object[] row(String task, Object start, Object end, Object due,
                               Object blStart, Object blEnd)
   {
      return new Object[] { task, start, end, due, blStart, blEnd };
   }

   /**
    * Plot a modern Gantt. The body's columns are Task, Start, End, then Due when milestone, then
    * Baseline Start and End (both bound) when the body has two more columns than that.
    */
   private static Plot plot(Object[][] body, boolean milestone, String tooltip) {
      boolean baseline = body[0].length > (milestone ? 4 : 3);
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      VSChartAggregateRef bls = baseline ? agg("BaselineStart", "Min") : null;
      VSChartAggregateRef ble = baseline ? agg("BaselineEnd", "Max") : null;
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

      if(baseline) {
         gantt.setBaselineStartField(bls);
         gantt.setRTBaselineStartField(bls);
         gantt.setBaselineEndField(ble);
         gantt.setRTBaselineEndField(ble);
      }

      if(tooltip != null) {
         gantt.setToolTip(tooltip);
      }

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));

      if(due != null) {
         header.add(GraphUtil.getName(due));
      }

      if(baseline) {
         header.add(GraphUtil.getName(bls));
         header.add(GraphUtil.getName(ble));
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = header.toArray();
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
      return new Plot(gen.getData(), vgraph, graph, gantt);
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

   private static final String COLON = ChartToolTip.COLON;
   private static final String BASELINE_LINE = "Baseline" + COLON;
}
