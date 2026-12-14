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
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.*;
import inetsoft.graph.visual.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The link element of a modern Gantt: one arrow per link of the joined rows, drawn between the
 * live bars of its two tasks after layout.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttLinkChartTest {
   @Test
   void fifteenLinksProduceFifteenLinkVOs() {
      Plot plot = new Chart().plot();

      assertEquals(11, plot.bars.size(), "premise: a bar per task");
      assertEquals(15, plot.links.size(), "a link VO per link");
      assertEquals(LINKS, plot.links.stream().map(GanttLinkChartTest::pair)
         .collect(Collectors.toSet()));

      for(LinkVO vo : plot.links) {
         assertFalse(vo.getBounds().isEmpty(), pair(vo) + " is drawn");
         assertTrue(vo.getPoints().size() >= 2, pair(vo) + " has a path");
      }
   }

   @Test
   void eachFsPathStartsAtThePredecessorsEndAndEndsAtTheSuccessorsStart() {
      Plot plot = new Chart().plot();
      List<LinkVO> fs = plot.links.stream()
         .filter(vo -> link(vo).type() == GanttLinkType.FS).toList();

      assertEquals(12, fs.size(), "premise: the FS links of the mock data");

      for(LinkVO vo : fs) {
         GanttLink link = link(vo);
         Rectangle2D from = plot.span(link.predecessor());
         Rectangle2D to = plot.span(link.successor());
         List<Point2D> points = vo.getPoints();
         Point2D first = points.get(0);
         Point2D last = points.get(points.size() - 1);

         assertEquals(from.getMaxX(), first.getX(), TOLERANCE, pair(vo) + " leaves the end");
         assertEquals(from.getCenterY(), first.getY(), TOLERANCE, pair(vo) + " on its lane");
         assertEquals(to.getMinX(), last.getX(), TOLERANCE, pair(vo) + " enters the start");
         assertEquals(to.getCenterY(), last.getY(), TOLERANCE, pair(vo) + " on its lane");
      }
   }

   @Test
   void aBackwardLinkStillResolves() {
      // T10's predecessor T11 is listed after it
      Plot plot = new Chart().plot();
      LinkVO vo = plot.link("T11", "T10");
      List<Point2D> points = vo.getPoints();
      Rectangle2D from = plot.span("T11");
      Rectangle2D to = plot.span("T10");

      assertEquals(GanttLinkType.SF, link(vo).type());
      assertFalse(vo.getBounds().isEmpty());
      // start-to-finish: leaves T11's start and enters T10's end
      assertEquals(from.getMinX(), points.get(0).getX(), TOLERANCE);
      assertEquals(from.getCenterY(), points.get(0).getY(), TOLERANCE);
      assertEquals(to.getMaxX(), points.get(points.size() - 1).getX(), TOLERANCE);
      assertEquals(to.getCenterY(), points.get(points.size() - 1).getY(), TOLERANCE);
   }

   @Test
   void aLinkToATaskThatIsNotDrawnDrawsNothing() {
      // without T07's row, T06 -> T07 is not in the data; T07 -> T08 and T07 -> T11 are, but
      // T07 has no bar
      Plot plot = new Chart().drop("T07").plot();

      assertEquals(10, plot.bars.size(), "premise: T07 is not drawn");
      assertEquals(14, plot.links.size(), "a link VO per link of the data");

      for(LinkVO vo : plot.links) {
         boolean t07 = "T07".equals(link(vo).predecessor());

         assertEquals(t07, vo.getBounds().isEmpty(), pair(vo));
         assertEquals(t07, vo.getPoints().isEmpty(), pair(vo));
         assertEquals(t07, paintedPixels(vo) == 0, pair(vo) + " paints");
      }
   }

   @Test
   void unboundPredecessorOrTaskIdCreatesNoLinkElement() {
      for(String unbound : new String[] { "taskId", "predecessor" }) {
         Chart chart = new Chart().unbind(unbound);
         Plot plot = chart.plot();

         assertFalse(Arrays.stream(plot.elements).anyMatch(e -> e instanceof LinkElement),
                     unbound + " unbound");
         assertTrue(plot.links.isEmpty(), unbound + " unbound");
         assertTrue(plot.bars.stream().allMatch(b -> taskId(b) == null),
                    "no task id on the bars, " + unbound + " unbound");
      }

      // no link field bound: the chart is the one with no link columns at all
      Plot unbound = new Chart().unbind("taskId").unbind("predecessor").unbind("linkType")
         .unbind("lag").plot();
      Plot absent = new Chart().unbind("taskId").unbind("predecessor").unbind("linkType")
         .unbind("lag").noLinkColumns().plot();

      assertEquals(1, unbound.elements.length, "the bar element only");
      assertEquals(1, absent.elements.length, "premise: the bar element only");
      assertEquals(16, absent.bars.size(), "premise: no selector, a bar per row");
      assertEquals(absent.bars.size(), unbound.bars.size());

      for(int i = 0; i < absent.bars.size(); i++) {
         assertEquals(absent.bars.get(i).getBounds(), unbound.bars.get(i).getBounds(), "bar " + i);
      }
   }

   @Test
   void theLinkElementIsAddedLast() {
      for(boolean milestone : new boolean[] { false, true }) {
         GraphElement[] elements = new Chart().milestone(milestone).plot().elements;
         String msg = milestone ? "with a milestone" : "without a milestone";

         assertInstanceOf(IntervalElement.class, elements[0], "the bar stays first " + msg);
         assertInstanceOf(LinkElement.class, elements[elements.length - 1], msg);
         assertEquals(1, Arrays.stream(elements).filter(e -> e instanceof LinkElement).count(),
                      msg);
         assertEquals(milestone ? 3 : 2, elements.length, msg);
      }

      // brushed: the all-data pass adds its own bar (and milestone), but the link element is
      // made once, by the brushed pass, last
      GraphElement[] brushed = new Chart().brushed().plot().elements;
      assertInstanceOf(IntervalElement.class, brushed[0], "the bar stays first when brushed");
      assertInstanceOf(LinkElement.class, brushed[brushed.length - 1]);
      assertEquals(1, Arrays.stream(brushed).filter(e -> e instanceof LinkElement).count());
   }

   @Test
   void aZeroWidthTaskIsAnEndpoint() {
      // T11 is a one-day task, Start = End: a thin tick
      Plot plot = new Chart().plot();
      Rectangle2D t11 = plot.span("T11");

      assertTrue(t11.getWidth() < 3, "premise: T11 is a tick, " + t11);

      for(String pred : new String[] { "T07", "T08", "T09" }) {
         List<Point2D> points = plot.link(pred, "T11").getPoints();
         Point2D last = points.get(points.size() - 1);

         assertEquals(t11.getMinX(), last.getX(), TOLERANCE, pred + " -> T11");
         assertEquals(t11.getCenterY(), last.getY(), TOLERANCE, pred + " -> T11");
      }

      Point2D first = plot.link("T11", "T10").getPoints().get(0);
      assertEquals(t11.getMinX(), first.getX(), TOLERANCE, "T11 -> T10");
      assertEquals(t11.getCenterY(), first.getY(), TOLERANCE, "T11 -> T10");
   }

   @Test
   void aMilestoneOnlyTaskIsAnEndpoint() {
      // T12 has no Start or End, only a milestone: the link from T09 enters its diamond
      Plot plot = new Chart().milestone(true).signOff().plot();
      PointVO diamond = plot.milestones.stream().filter(p -> "T12".equals(taskId(p)))
         .findFirst().orElseGet(() -> fail("no diamond for T12"));
      List<Point2D> points = plot.link("T09", "T12").getPoints();
      Point2D last = points.get(points.size() - 1);

      assertTrue(plot.bars.stream().noneMatch(b -> "T12".equals(taskId(b))), "premise: no bar");
      assertEquals(diamond.getBounds().getCenterX(), last.getX(), TOLERANCE);
      assertEquals(diamond.getBounds().getCenterY(), last.getY(), TOLERANCE);
   }

   @Test
   void summaryBarsHaveNoTaskId() {
      // collapsed: the bar element draws the summary rows and no link element is made
      Plot plot = new Chart().phases().level(0).plot();

      assertEquals(2, plot.bars.size(), "premise: a summary bar per phase");
      assertTrue(plot.bars.stream().allMatch(b -> ((IntervalGeometry) b.getGeometry())
         .isSummary()), "premise: summary bars");
      assertTrue(plot.bars.stream().allMatch(b -> taskId(b) == null));
      assertFalse(Arrays.stream(plot.elements).anyMatch(e -> e instanceof LinkElement));
      assertTrue(plot.links.isEmpty());
   }

   @Test
   void theLinkVOStaysOutOfThePlotAndUnderTheBars() {
      Plot plot = new Chart().plot();
      LinkVO vo = plot.links.get(0);

      assertFalse(vo.isInPlot());
      assertFalse(vo.requiresDodge());
      assertEquals(0, vo.getVOTexts().length);
      assertEquals(55, vo.getZIndex());
      assertTrue(vo.getZIndex() < plot.bars.get(0).getZIndex());
      assertEquals(new Color(0x5D6879), ((LinkElement) plot.elements[plot.elements.length - 1])
         .getLinkColor());
   }

   @Test
   void allFifteenMockLinksHaveOrthogonalPathsEndingOnTheCorrectEdges() {
      Plot plot = new Chart().plot();

      assertEquals(15, plot.links.size());

      for(LinkVO vo : plot.links) {
         GanttLink link = link(vo);
         List<Point2D> points = vo.getPoints();
         Rectangle2D from = plot.span(link.predecessor());
         Rectangle2D to = plot.span(link.successor());
         // FS end -> start, SS start -> start, FF end -> end, SF start -> end
         boolean fromEnd = link.type() == GanttLinkType.FS || link.type() == GanttLinkType.FF;
         boolean toStart = link.type() == GanttLinkType.FS || link.type() == GanttLinkType.SS;
         Point2D first = points.get(0);
         Point2D last = points.get(points.size() - 1);

         assertEquals(fromEnd ? from.getMaxX() : from.getMinX(), first.getX(), TOLERANCE,
                      pair(vo) + " " + link.type() + " leaves its edge");
         assertEquals(from.getCenterY(), first.getY(), TOLERANCE, pair(vo));
         assertEquals(toStart ? to.getMinX() : to.getMaxX(), last.getX(), TOLERANCE,
                      pair(vo) + " " + link.type() + " enters its edge");
         assertEquals(to.getCenterY(), last.getY(), TOLERANCE, pair(vo));
         assertOrthogonal(points, pair(vo));
      }
   }

   @Test
   void aSelfLinkAndADuplicateLinkAreNotDrawn() {
      // T03 -> T03 is a self link; a second T02 row repeats T01 -> T02
      Plot plot = new Chart().extra(
         new Object[] { "T03", "Database setup", date(2026, 12, 17), date(2026, 12, 22), "T03",
                        "FS", 0 },
         new Object[] { "T02", "Design", date(2026, 12, 17), date(2026, 12, 23), "T01", "FS", 0 })
         .plot();

      assertEquals(11, plot.bars.size(), "premise: the extra rows add no bar");
      assertEquals(15, plot.links.size());
      assertEquals(LINKS, plot.links.stream().map(GanttLinkChartTest::pair)
         .collect(Collectors.toSet()));
   }

   @Test
   void aCycleIsDrawnAsGiven() {
      // T11 -> T01 closes a cycle T01 -> T02 -> T04 -> T06 -> T07 -> T11 -> T01
      Plot plot = new Chart().extra(
         new Object[] { "T01", "Requirements", date(2026, 12, 14), date(2026, 12, 16), "T11",
                        "FS", 0 }).plot();

      assertEquals(16, plot.links.size());
      assertFalse(plot.link("T11", "T01").getBounds().isEmpty(), "the cycle's link draws");
      assertOrthogonal(plot.link("T11", "T01").getPoints(), "T11->T01");
   }

   @Test
   void noLinkVOsWhenCollapsed() {
      Plot plot = new Chart().phases().level(0).plot();

      assertTrue(plot.bars.stream().allMatch(b -> ((IntervalGeometry) b.getGeometry())
         .isSummary()), "premise: collapsed");
      assertFalse(Arrays.stream(plot.elements).anyMatch(e -> e instanceof LinkElement));
      assertTrue(plot.links.isEmpty());
   }

   @Test
   void noLinkAcrossFacets() {
      // Y = Phase > name: a cell per phase. T04 -> T06, T05 -> T06 and T04 -> T08 cross from
      // Build to Release: built in the Release cell (from the successor's row) but their
      // predecessor's bar is in the other cell, so they draw nothing
      Plot plot = new Chart().phases().plot();
      Set<String> visible = plot.links.stream()
         .filter(vo -> !vo.getPaintBounds().isEmpty() && paintedPixels(vo) > 0)
         .map(GanttLinkChartTest::pair).collect(Collectors.toSet());
      Set<String> expected = new HashSet<>(LINKS);
      expected.removeAll(Set.of("T04->T06", "T05->T06", "T04->T08"));

      assertEquals(11, plot.bars.size(), "premise: every task is drawn");
      assertEquals(expected, visible);
   }

   @Test
   void numericIdsMatch() {
      // Task ID 1 (a number) and a Predecessor "1.0" (text) are the same task
      Plot plot = new Chart().numericIds().plot();

      assertEquals(Set.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"),
                   plot.bars.stream().map(GanttLinkChartTest::taskId).collect(Collectors.toSet()),
                   "premise: the bars' ids are integral text");
      assertEquals(15, plot.links.size());

      for(LinkVO vo : plot.links) {
         assertFalse(vo.getBounds().isEmpty(), pair(vo) + " is drawn");
      }

      assertEquals(Set.of("1->2", "1->3", "2->4", "3->4", "2->5", "4->6", "5->6", "6->7",
                          "4->8", "7->8", "6->9", "11->10", "7->11", "8->11", "9->11"),
                   plot.links.stream().map(GanttLinkChartTest::pair).collect(Collectors.toSet()));
   }

   @Test
   void theLinksDoNotMoveTheBarsOrThePlot() {
      // the same chart with the link element taken out before plotting (with Predecessor
      // unbound the chart is today's, a bar per row, so it is not the same chart)
      Plot links = new Chart().plot();
      Plot without = new Chart().withoutLinkElement().plot();

      assertTrue(without.links.isEmpty(), "premise");
      assertEquals(without.vgraph.getPlotBounds(), links.vgraph.getPlotBounds());
      assertEquals(without.vgraph.getBounds(), links.vgraph.getBounds());
      assertEquals(11, links.bars.size());
      assertEquals(without.bars.size(), links.bars.size());

      for(int i = 0; i < links.bars.size(); i++) {
         assertEquals(without.bars.get(i).getBounds(), links.bars.get(i).getBounds(), "bar " + i);
      }
   }

   @Test
   void showValuesAndAChartAlphaLeaveTheArrowsAlone() {
      Plot plot = new Chart().valuesAndAlpha().plot();
      LinkElement elem = (LinkElement) plot.elements[plot.elements.length - 1];

      assertEquals(0.4, ((Number) plot.elements[0].getHint(GraphElement.HINT_ALPHA))
         .doubleValue(), 1e-9, "premise: the bars take the alpha");
      assertNull(elem.getTextFrame(), "no values on the arrows");
      assertNull(elem.getHint(GraphElement.HINT_ALPHA), "the arrows are not dimmed");
      assertFalse(elem.isInPlot());
      assertEquals(15, plot.links.size());
      assertTrue(plot.links.stream().allMatch(vo -> vo.getVOTexts().length == 0));
   }

   // every segment is horizontal or vertical, none of zero length
   static void assertOrthogonal(List<Point2D> points, String msg) {
      assertTrue(points.size() >= 2, msg);

      for(int i = 1; i < points.size(); i++) {
         Point2D a = points.get(i - 1);
         Point2D b = points.get(i);

         assertTrue(a.getX() == b.getX() || a.getY() == b.getY(), msg + " segment " + i);
         assertFalse(a.equals(b), msg + " repeats point " + i);
      }
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final double TOLERANCE = 1.5;
   private static final VSChartAggregateRef START_REF = agg("start", "Min");
   private static final VSChartAggregateRef END_REF = agg("end", "Max");
   private static final VSChartAggregateRef MILESTONE_REF = agg("Due", "Max");
   private static final String START = GraphUtil.getName(START_REF);
   private static final String END = GraphUtil.getName(END_REF);
   private static final String MILESTONE = GraphUtil.getName(MILESTONE_REF);

   // the 15 links of the mock data, predecessor -> successor
   private static final Set<String> LINKS = Set.of(
      "T01->T02", "T01->T03", "T02->T04", "T03->T04", "T02->T05", "T04->T06", "T05->T06",
      "T06->T07", "T04->T08", "T07->T08", "T06->T09", "T11->T10", "T07->T11", "T08->T11",
      "T09->T11");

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

   static GanttLink link(LinkVO vo) {
      return ((LinkGeometry) vo.getGeometry()).getLink();
   }

   static String pair(LinkVO vo) {
      return link(vo).predecessor() + "->" + link(vo).successor();
   }

   static String taskId(ElementVO vo) {
      return vo.getGeometry() instanceof IntervalGeometry bar ? bar.getTaskId()
         : ((PointGeometry) vo.getGeometry()).getTaskId();
   }

   // the pixels a visual paints on a canvas the size of the chart
   private static int paintedPixels(LinkVO vo) {
      BufferedImage img = new BufferedImage(880, 640, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      vo.paint(g);
      g.dispose();
      int count = 0;

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            if((img.getRGB(x, y) >>> 24) != 0) {
               count++;
            }
         }
      }

      return count;
   }

   static final class Chart {
      Chart milestone(boolean milestone) {
         this.milestone = milestone;
         return this;
      }

      Chart brushed() {
         brushed = true;
         return this;
      }

      // one of taskId, predecessor, linkType, lag is not bound
      Chart unbind(String field) {
         unbound.add(field);
         return this;
      }

      // the data has no link columns
      Chart noLinkColumns() {
         noLinkColumns = true;
         return this;
      }

      // the rows of a task are left out of the data
      Chart drop(String id) {
         dropped.add(id);
         return this;
      }

      // a milestone-only task T12 (no Start or End), a successor of T09
      Chart signOff() {
         signOff = true;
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

      // the dark modern theme
      Chart dark() {
         dark = true;
         return this;
      }

      // the Show Critical Path option is on
      Chart criticalPath() {
         criticalPath = true;
         return this;
      }

      // the bars take a color field, so the chart has a color legend
      Chart colored() {
         colored = true;
         return this;
      }

      // a classic chart: no modern mark
      Chart classic() {
         classic = true;
         return this;
      }

      // the link element is taken out of the graph before it is plotted
      Chart withoutLinkElement() {
         withoutLinkElement = true;
         return this;
      }

      // Show Values on and a chart alpha set
      Chart valuesAndAlpha() {
         valuesAndAlpha = true;
         return this;
      }

      // rows added to the joined rows, { id, name, start, end, predecessor_id, type, lag }
      Chart extra(Object[]... rows) {
         extra.addAll(Arrays.asList(rows));
         return this;
      }

      // the ids are numbers (T01 is 1) and the predecessors the text of a double ("1.0")
      Chart numericIds() {
         numericIds = true;
         return this;
      }

      // a change made to the graph (its elements) after it is generated, before it is plotted
      Chart edit(java.util.function.Consumer<EGraph> edit) {
         edits.add(edit);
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

         if(colored) {
            VSChartAggregateRef start = agg("start", "Min");
            VSChartAggregateRef end = agg("end", "Max");
            start.setColorField(statusColor());
            end.setColorField(statusColor());
            gantt.setStartField(start);
            gantt.setEndField(end);
            gantt.setRTStartField(start);
            gantt.setRTEndField(end);
         }

         if(milestone) {
            gantt.setMilestoneField(MILESTONE_REF);
            gantt.setRTMilestoneField(MILESTONE_REF);
         }

         if(!unbound.contains("taskId")) {
            gantt.setRTTaskIdField(link("id"));
         }

         if(!unbound.contains("predecessor")) {
            gantt.setRTPredecessorField(link("predecessor_id"));
         }

         if(!unbound.contains("linkType")) {
            gantt.setRTLinkTypeField(link("type"));
         }

         if(!unbound.contains("lag")) {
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

         List<Object[]> source = new ArrayList<>(Arrays.asList(joinedRows()));

         if(signOff) {
            source.add(new Object[] { "T12", "Sign-off", null, null, "T09", "FS", 0 });
         }

         source.addAll(extra);

         List<Object[]> table = new ArrayList<>();
         table.add(header.toArray());

         for(Object[] row : source) {
            if(dropped.contains(row[0])) {
               continue;
            }

            List<Object> cells = new ArrayList<>(Arrays.asList(row).subList(0, 4));

            if(numericIds) {
               cells.set(0, Integer.parseInt(((String) row[0]).substring(1)));
               row = row.clone();
               row[4] = row[4] == null ? null
                  : Integer.parseInt(((String) row[4]).substring(1)) + ".0";
            }

            if(!noLinkColumns) {
               cells.addAll(Arrays.asList(row).subList(4, 7));
            }

            if(milestone) {
               cells.add("T12".equals(row[0]) ? date(2027, 1, 8) : null);
            }

            if(phases) {
               cells.add(String.valueOf(row[0]).compareTo("T06") < 0 ? "Build" : "Release");
            }

            table.add(cells.toArray());
         }

         Object[][] rows = table.toArray(new Object[0][]);
         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVSChartInfo(gantt);
         info.setChartDescriptor(new ChartDescriptor());
         info.setVizMark(classic ? null : dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT);
         gantt.setShowCriticalPath(criticalPath);

         if(valuesAndAlpha) {
            info.getChartDescriptor().getPlotDescriptor().setValuesVisible(true);
            info.getChartDescriptor().getPlotDescriptor().setAlpha(0.4);
         }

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

         if(withoutLinkElement) {
            for(int i = graph.getElementCount() - 1; i >= 0; i--) {
               if(graph.getElement(i) instanceof LinkElement) {
                  graph.removeElement(i);
               }
            }
         }

         edits.forEach(edit -> edit.accept(graph));
         VGraph vgraph = Plotter.getPlotter(graph)
            .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
         GraphElement[] elements = new GraphElement[graph.getElementCount()];

         for(int i = 0; i < elements.length; i++) {
            elements[i] = graph.getElement(i);
         }

         Plot plot = new Plot(elements, vgraph);
         plot.egraph = graph;
         plot.data = gen.getData();
         plot.info = gantt;
         plot.collect(vgraph);
         return plot;
      }

      private boolean milestone;
      private boolean brushed;
      private boolean noLinkColumns;
      private boolean signOff;
      private boolean phases;
      private boolean dark;
      private boolean criticalPath;
      private boolean classic;
      private boolean colored;
      private boolean withoutLinkElement;
      private boolean valuesAndAlpha;
      private boolean numericIds;
      private int level = -1;
      private final List<Object[]> extra = new ArrayList<>();
      private final List<java.util.function.Consumer<EGraph>> edits = new ArrayList<>();
      private final Set<String> unbound = new HashSet<>();
      private final Set<Object> dropped = new HashSet<>();
   }

   /**
    * Rows whose Start, End and milestone are measures, as the aggregates of a viewsheet chart
    * are, so a brushed chart makes their __all__ copies and its all-data pass draws.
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

   static final class Plot {
      Plot(GraphElement[] elements, VGraph vgraph) {
         this.elements = elements;
         this.vgraph = vgraph;
      }

      void collect(VGraph vgraph) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            var v = vgraph.getVisual(i);

            if(v instanceof GraphVO gv) {
               collect(gv.getVGraph());
            }
            else if(v instanceof LinkVO link) {
               links.add(link);
            }
            else if(v instanceof BarVO bar && bar.getGeometry() instanceof IntervalGeometry) {
               bars.add(bar);
            }
            else if(v instanceof PointVO point &&
               ((ElementGeometry) point.getGeometry()).getElement() instanceof PointElement elem &&
               "true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE)))
            {
               milestones.add(point);
            }
         }
      }

      // the union of a task's bars
      Rectangle2D span(String id) {
         Rectangle2D span = null;

         for(BarVO bar : bars) {
            if(id.equals(taskId(bar))) {
               Rectangle2D box = bar.getBounds();
               span = span == null ? (Rectangle2D) box.clone() : span.createUnion(box);
            }
         }

         assertNotNull(span, "no bar for " + id);
         return span;
      }

      LinkVO link(String predecessor, String successor) {
         return links.stream().filter(vo -> (predecessor + "->" + successor).equals(pair(vo)))
            .findFirst().orElseGet(() -> fail("no link " + predecessor + "->" + successor));
      }

      final GraphElement[] elements;
      final VGraph vgraph;
      // what a tooltip is read from
      EGraph egraph;
      DataSet data;
      VSChartInfo info;
      final List<BarVO> bars = new ArrayList<>();
      final List<PointVO> milestones = new ArrayList<>();
      final List<LinkVO> links = new ArrayList<>();
   }

   private static Date date(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month - 1, day);
      return cal.getTime();
   }

   private static VSAestheticRef statusColor() {
      VSChartDimensionRef dim = dim("name");
      VSAestheticRef ref = new VSAestheticRef();

      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      return ref;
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
