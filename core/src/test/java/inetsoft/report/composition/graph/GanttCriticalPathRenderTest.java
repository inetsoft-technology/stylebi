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
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.*;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.LinkGeometry;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.scale.TimeScale;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.LinkVO;
import inetsoft.report.composition.graph.GanttLinkChartTest.Chart;
import inetsoft.report.composition.graph.GanttLinkChartTest.Plot;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The Gantt critical path as painted, with the view set on the elements through their public
 * setters: critical bars red with a dashed halo, the other bars muted, a hatch after a bar with
 * slack, critical arrows bold and red. With the view off, or when the links have a cycle, the
 * chart is exactly the chart that never had the view.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathRenderTest {
   private static final int W = 880;
   private static final int H = 640;
   // the colours the generator passes, light and dark: critical, muted, muted edge, hatch,
   // critical edge
   static final Color[] LIGHT = { new Color(0xE5383B), new Color(0x9DB2CC),
                                  new Color(0x7890AD), new Color(0x8A97AA),
                                  new Color(0xA61E22) };
   static final Color[] DARK = { new Color(0xFF5C5F), new Color(0x4D5F7D),
                                 new Color(0x7188AB), new Color(0x7488A6),
                                 new Color(0xFFB3B5) };
   private static final Color LINK = new Color(0x5D6879);
   private static final Set<String> CRITICAL =
      Set.of("T01", "T02", "T04", "T06", "T07", "T08", "T11");
   private static final Set<String> CRITICAL_LINKS =
      Set.of("T01->T02", "T02->T04", "T04->T06", "T06->T07", "T04->T08", "T07->T08",
             "T07->T11", "T08->T11");

   // the batik SVG support is not on the test classpath; seed a stub and restore the cache after
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void theBarsPlotStartAsTheirVarAndEndAsTheirBase() {
      Plot plot = new Chart().plot();
      IntervalElement bar = (IntervalElement) plot.elements[0];

      assertEquals(GraphUtil.getName(agg("start", "Min")), bar.getVar(0), "Start is the var");
      assertEquals(GraphUtil.getName(agg("end", "Max")), bar.getBaseVar(0), "End is the base");
   }

   @Test
   void criticalBarsAreRedAndTheOthersMuted() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage image = paint(plot);

      for(BarVO bar : plot.bars) {
         String id = GanttLinkChartTest.taskId(bar);
         IntervalGeometry gobj = (IntervalGeometry) bar.getGeometry();
         boolean critical = CRITICAL.contains(id);

         assertEquals(critical ? IntervalGeometry.CRITICAL : IntervalGeometry.MUTED,
                      gobj.getCriticalState(), id);

         // T11 is a one-day tick, too thin to sample
         if(!"T11".equals(id)) {
            Rectangle2D box = plot.span(id);
            Point2D centre = new Point2D.Double(box.getCenterX(), box.getCenterY());
            assertColour(critical ? LIGHT[0] : LIGHT[1], rgb(image, centre), 3, id + " fill");
         }
      }

      // the slack each bar carries, in working days (0 on the critical path)
      Map<String, Integer> slack = plot.bars.stream().collect(Collectors.toMap(
         GanttLinkChartTest::taskId, b -> ((IntervalGeometry) b.getGeometry()).getSlackDays(),
         (a, b) -> a));
      assertEquals(1, slack.get("T03"));
      assertEquals(1, slack.get("T05"));
      assertEquals(3, slack.get("T09"));
      assertEquals(1, slack.get("T10"));

      for(String id : CRITICAL) {
         assertEquals(0, slack.get(id), id);
      }
   }

   @Test
   void aMutedBarHasTheMutedEdge() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage image = paint(plot);
      // the same view with the edge in the fill colour: the edge is all that differs
      BufferedImage noEdge = paint(on(new Chart(), new Color[] {
         LIGHT[0], LIGHT[1], LIGHT[1], LIGHT[3], LIGHT[4] }).plot());
      Rectangle2D box = plot.span("T03");
      int edge = 0;

      // the column at the bar's middle, across its top edge
      for(int dy = -2; dy <= 2; dy++) {
         Point2D p = new Point2D.Double(box.getCenterX(), box.getMaxY() + dy);

         if(rgb(image, p) != rgb(noEdge, p)) {
            edge++;
         }
      }

      assertTrue(edge > 0, "the muted edge shows at the top of T03");
      Point2D centre = new Point2D.Double(box.getCenterX(), box.getCenterY());
      assertEquals(rgb(noEdge, centre), rgb(image, centre), "the fill is the same");
   }

   @Test
   void aHatchFollowsABarWithSlack() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage with = paint(plot);
      // the same view with a clear hatch: the hatch is all that differs (the arrows are bold)
      BufferedImage without = paint(on(new Chart(), new Color[] {
         LIGHT[0], LIGHT[1], LIGHT[2], new Color(0, 0, 0, 0), LIGHT[4] }).plot());
      // T03 is Dec 17 to Dec 22 (a Tuesday), 5 days; its slack of 1 working day is 1 day
      Rectangle2D box = plot.span("T03");
      double day = box.getWidth() / 5;
      int changed = 0;
      int hatch = 0;

      for(double x = box.getMaxX() + 1; x < box.getMaxX() + day - 1; x++) {
         for(double y = box.getMinY() + 2; y < box.getMaxY() - 2; y++) {
            Point2D p = new Point2D.Double(x, y);

            if(rgb(with, p) != rgb(without, p)) {
               changed++;
            }

            if(close(LIGHT[3], rgb(with, p), 30)) {
               hatch++;
            }
         }
      }

      assertTrue(changed > 10, "the slack span is drawn after T03: " + changed);
      assertTrue(hatch > 3, "in the hatch colour: " + hatch);

      // past the slack the lane is as it was
      for(double x = box.getMaxX() + day + 3; x < box.getMaxX() + day + 10; x++) {
         for(double y = box.getMinY() + 2; y < box.getMaxY() - 2; y++) {
            Point2D p = new Point2D.Double(x, y);
            assertEquals(rgb(without, p), rgb(with, p), "past the slack at " + p);
         }
      }

      // a critical bar and a task with no slack drawn get no hatch: past T04's end
      Rectangle2D t04 = plot.span("T04");

      for(double x = t04.getMaxX() + 6; x < t04.getMaxX() + 12; x++) {
         Point2D p = new Point2D.Double(x, t04.getCenterY() + 3);

         if(insideAnyBar(plot, p)) {
            continue;
         }

         assertFalse(close(LIGHT[3], rgb(with, p), 10) && rgb(with, p) != rgb(without, p),
                     "no hatch after the critical T04 at " + p);
      }
   }

   @Test
   void aCriticalBarHasAHalo() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage with = paint(plot);
      BufferedImage without = paint(new Chart().plot());
      Rectangle2D box = plot.span("T04");

      for(Point2D p : new Point2D[] {
         new Point2D.Double(box.getCenterX(), box.getMaxY() + 3),
         new Point2D.Double(box.getCenterX(), box.getMinY() - 3) })
      {
         assertFalse(insideAnyBar(plot, p), "premise: off the bars " + p);
         assertNotEquals(rgb(without, p), rgb(with, p), "the halo shows 3 px off T04 at " + p);
         // a red tint
         Color c = new Color(rgb(with, p), true);
         assertTrue(c.getRed() > c.getGreen() && c.getRed() > c.getBlue(),
                    "the halo is red at " + p + ": " + c);
      }
   }

   @Test
   void aCriticalBarHasTheCriticalEdge() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage image = paint(plot);
      // the same view with the critical edge in the critical fill: the edge is all that differs
      BufferedImage noEdge = paint(on(new Chart(), new Color[] {
         LIGHT[0], LIGHT[1], LIGHT[2], LIGHT[3], LIGHT[0] }).plot());
      Rectangle2D box = plot.span("T04");
      int edge = 0;

      for(int dy = -2; dy <= 2; dy++) {
         Point2D p = new Point2D.Double(box.getCenterX(), box.getMaxY() + dy);

         if(rgb(image, p) != rgb(noEdge, p)) {
            edge++;
         }
      }

      assertTrue(edge > 0, "the critical edge shows at the top of T04");
      Point2D centre = new Point2D.Double(box.getCenterX(), box.getCenterY());
      assertEquals(rgb(noEdge, centre), rgb(image, centre), "the fill is the same");
      assertEquals(LIGHT[4], ((IntervalElement) plot.elements[0]).getCriticalEdgeColor());
   }

   @Test
   void aTaskOutsideTheNetworkIsMutedWithoutSlack() {
      // T20 has no link
      Object[] lone = { "T20", "Standalone", date(2026, 12, 17), date(2026, 12, 22), null,
                        null, null };
      Plot plot = on(new Chart().extra(lone), LIGHT).plot();
      BufferedImage with = paint(plot);
      BufferedImage clear = paint(on(new Chart().extra(lone), clearHatch(LIGHT)).plot());
      BarVO bar = bar(plot, "T20");
      IntervalGeometry gobj = (IntervalGeometry) bar.getGeometry();

      assertEquals(IntervalGeometry.MUTED, gobj.getCriticalState());
      assertEquals(-1, gobj.getSlackDays());
      assertTrue(Double.isNaN(gobj.getSlackFrom()), "no hatch");

      Rectangle2D box = plot.span("T20");
      assertColour(LIGHT[1], rgb(with, new Point2D.Double(box.getCenterX(), box.getCenterY())),
                   3, "muted");

      // nothing past its end
      for(double x = box.getMaxX() + 1; x < box.getMaxX() + 30; x++) {
         for(double y = box.getMinY() + 2; y < box.getMaxY() - 2; y++) {
            Point2D p = new Point2D.Double(x, y);
            assertEquals(rgb(clear, p), rgb(with, p), "no hatch after T20 at " + p);
         }
      }
   }

   @Test
   void aWeekendEndCountsFromTheNextWorkingDay() {
      // T21 ends on Saturday Jan 9 2027; T22 could start Tuesday Jan 12 (the working day after
      // the Monday it counts as) and starts Wednesday: 1 working day of slack, so the hatch
      // runs from Saturday to Tuesday, 3 calendar days
      Plot plot = on(new Chart().extra(
         new Object[] { "T21", "Weekend end", date(2027, 1, 4), date(2027, 1, 9), null, null,
                        null },
         new Object[] { "T22", "After", date(2027, 1, 13), date(2027, 1, 13), "T21", "FS", 0 }),
         LIGHT).plot();
      IntervalGeometry gobj = (IntervalGeometry) bar(plot, "T21").getGeometry();

      assertEquals(IntervalGeometry.MUTED, gobj.getCriticalState());
      assertEquals(1, gobj.getSlackDays());
      // the bar spans 5 days (Mon to Sat) in the same scale
      double days = (gobj.getSlackTo() - gobj.getSlackFrom()) /
         (Math.abs(gobj.getInterval()) / 5);
      assertEquals(3, days, 0.01, "Saturday to Tuesday");
   }

   @Test
   void aHatchIsClippedAtThePlotEdge() {
      // the axis ends on Jan 8: T09's slack (Jan 6 to Jan 11) runs past it
      Plot plot = on(new Chart(), LIGHT).edit(graph -> axisMax(graph, date(2027, 1, 8))).plot();
      BufferedImage with = paint(plot);
      BufferedImage clear = paint(on(new Chart(), clearHatch(LIGHT))
                                     .edit(graph -> axisMax(graph, date(2027, 1, 8))).plot());
      Rectangle2D t09 = plot.span("T09");
      Rectangle2D plotArea = plot.vgraph.getPlotBounds();
      // T09 is one day, Jan 5 to Jan 6
      double day = t09.getWidth();

      assertTrue(plotArea.getMaxX() < t09.getMaxX() + 5 * day - 2,
                 "premise: the slack passes the plot " + plotArea + " " + t09);
      assertTrue(plotArea.getMaxX() > t09.getMaxX() + day, "premise: the hatch starts inside");
      assertTrue(bar(plot, "T09").getPaintBounds().getMaxX() <= plotArea.getMaxX() + 1.5,
                 "the paint bounds end at the plot " + bar(plot, "T09").getPaintBounds());

      int inside = 0;

      for(double x = t09.getMaxX() + 1; x < W; x++) {
         for(double y = t09.getMinY() + 2; y < t09.getMaxY() - 2; y++) {
            Point2D p = new Point2D.Double(x, y);
            boolean differs = rgb(clear, p) != rgb(with, p);

            if(x > plotArea.getMaxX() + 1.5) {
               assertFalse(differs, "the hatch passes the plot at " + p);
            }
            else if(differs) {
               inside++;
            }
         }
      }

      assertTrue(inside > 10, "the hatch is drawn up to the plot edge: " + inside);
   }

   @Test
   void theHaloOfTheFirstBarPassesThePlotsLeftEdge() {
      Plot plot = on(new Chart(), LIGHT).plot();
      BufferedImage with = paint(plot);
      BufferedImage without = paint(on(new Chart(), noHalo(LIGHT)).plot());
      Rectangle2D t01 = plot.span("T01");
      Rectangle2D plotArea = plot.vgraph.getPlotBounds();

      assertEquals(plotArea.getMinX(), t01.getMinX(), 1.5,
                   "premise: T01 starts at the plot's left edge " + plotArea + " " + t01);

      int outside = 0;
      // the name labels, red too while the view is on
      List<Rectangle2D> labels = new ArrayList<>();

      for(DefaultAxis axis : plot.vgraph.getAxesAt(Coordinate.LEFT_AXIS)) {
         for(VLabel label : axis.getLabels()) {
            if(label != null) {
               Rectangle2D box = label.getBounds();
               labels.add(new Rectangle2D.Double(box.getX() - 2, box.getY() - 2,
                                                 box.getWidth() + 4, box.getHeight() + 4));
            }
         }
      }

      // the halo is 4 px out
      for(double x = plotArea.getMinX() - 6; x < plotArea.getMinX() - 0.5; x++) {
         for(double y = t01.getMinY() - 8; y < t01.getMaxY() + 8; y++) {
            Point2D p = new Point2D.Double(x, y);

            if(labels.stream().noneMatch(box -> box.contains(p)) &&
               rgb(with, p) != rgb(without, p))
            {
               outside++;
            }
         }
      }

      assertTrue(outside > 5, "the halo is drawn left of the plot: " + outside);
      // and no farther than its own reach
      assertTrue(bar(plot, "T01").getPaintBounds().getMinX() > plotArea.getMinX() - 8,
                 bar(plot, "T01").getPaintBounds().toString());
   }

   @Test
   void theHaloAndHatchAreDimmedWithTheirBar() {
      Plot plot = on(new Chart(), LIGHT).plot();
      SVGSupport support = mock(SVGSupport.class);
      List<String> events = new ArrayList<>();
      doAnswer(inv -> events.add("begin " + inv.getArgument(1) + " " + key(inv.getArgument(2))))
         .when(support).beginAnnotationGroup(any(), any(), any());
      doAnswer(inv -> events.add("end")).when(support).endAnnotationGroup(any());

      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);

         // a critical bar (its halo) and a bar with slack (its hatch)
         for(String id : List.of("T04", "T03")) {
            Graphics2D g = recording(new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
                                        .createGraphics(), events);
            svgStatic.when(() -> SVGSupport.isSVGContext(g)).thenReturn(true);
            events.clear();
            bar(plot, id).paint(g);

            int end = events.indexOf("end");
            String barGroup = events.get(end + 1);

            assertTrue(barGroup.startsWith("begin " + SVGSupport.ANNOTATION_BAR + " "), id +
                       ": " + events);
            // the decor in a group of its own, the one the dim pairs with the bar's: a label's
            assertEquals("begin " + SVGSupport.ANNOTATION_LABEL + " " +
                            barGroup.substring(barGroup.lastIndexOf(' ') + 1),
                         events.get(0), id + ": " + events);
            assertTrue(events.subList(1, end).contains("paint"), id + " decor: " + events);

            int depth = 0;

            for(String event : events) {
               depth += event.startsWith("begin") ? 1 : "end".equals(event) ? -1 : 0;
               assertTrue(depth > 0 || !"paint".equals(event), id + " paints outside: " + events);
            }
         }

         // with the view off the bar is its one group, as it was
         Plot off = new Chart().plot();
         Graphics2D g = recording(new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
                                     .createGraphics(), events);
         svgStatic.when(() -> SVGSupport.isSVGContext(g)).thenReturn(true);
         events.clear();
         bar(off, "T04").paint(g);

         assertTrue(events.get(0).startsWith("begin " + SVGSupport.ANNOTATION_BAR + " "),
                    events.toString());
         assertEquals(1, events.stream().filter(e -> e.startsWith("begin")).count(),
                      events.toString());
      }
   }

   // the row and column an annotation group is keyed by
   private static String key(Map<String, String> attrs) {
      return attrs.get(SVGSupport.ATTR_ROW) + "," + attrs.get(SVGSupport.ATTR_COL);
   }

   // a graphics that notes each shape it fills or draws, and those of the graphics it creates
   private static Graphics2D recording(Graphics2D real, List<String> events) {
      Graphics2D g = spy(real);
      doAnswer(inv -> {
         events.add("paint");
         return inv.callRealMethod();
      }).when(g).fill(any());
      doAnswer(inv -> {
         events.add("paint");
         return inv.callRealMethod();
      }).when(g).draw(any());
      doAnswer(inv -> recording((Graphics2D) inv.callRealMethod(), events)).when(g).create();
      return g;
   }

   @Test
   void aHatchFollowsTheBarOnATransposedChart() {
      Plot plot = on(new Chart(), LIGHT).edit(graph -> graph.getCoordinate().transpose())
         .plot();
      BufferedImage with = paint(plot);
      BufferedImage clear = paint(on(new Chart(), clearHatch(LIGHT))
                                     .edit(graph -> graph.getCoordinate().transpose()).plot());
      Rectangle2D box = plot.span("T03");
      Rectangle2D later = plot.span("T04");

      assertTrue(box.getHeight() > box.getWidth(), "premise: the bars run up or down " + box);
      // the time axis runs up when the later task is higher
      boolean up = later.getCenterY() > box.getCenterY();
      double day = box.getHeight() / 5;
      double end = up ? box.getMaxY() : box.getMinY();
      int changed = 0;

      for(double d = 1; d < day - 1; d++) {
         for(double x = box.getMinX() + 2; x < box.getMaxX() - 2; x++) {
            Point2D p = new Point2D.Double(x, up ? end + d : end - d);

            if(rgb(clear, p) != rgb(with, p)) {
               changed++;
            }
         }
      }

      assertTrue(changed > 10, "the hatch follows T03's end along the time axis: " + changed);

      for(double d = day + 3; d < day + 10; d++) {
         for(double x = box.getMinX() + 2; x < box.getMaxX() - 2; x++) {
            Point2D p = new Point2D.Double(x, up ? end + d : end - d);
            assertEquals(rgb(clear, p), rgb(with, p), "past the slack at " + p);
         }
      }
   }

   @Test
   void aBrushedBarDrawsNoCriticalPath() {
      // brushed: the all-data bars and, over them, the bars of the selection (T01..T05)
      Plot plot = on(new Chart().brushed(), LIGHT).plot();
      List<BarVO> brushed = plot.bars.stream()
         .filter(b -> !((IntervalGeometry) b.getGeometry()).getElement().getVar(0)
            .startsWith(ElementVO.ALL_PREFIX))
         .toList();
      List<BarVO> all = plot.bars.stream().filter(b -> !brushed.contains(b)).toList();

      assertFalse(brushed.isEmpty(), "premise: brushed bars");
      assertFalse(all.isEmpty(), "premise: all-data bars");

      for(BarVO bar : brushed) {
         String id = GanttLinkChartTest.taskId(bar);
         BarVO base = all.stream().filter(b -> id.equals(GanttLinkChartTest.taskId(b)))
            .findFirst().orElseGet(() -> fail("no all-data bar for " + id));

         assertNotEquals(IntervalGeometry.NONE,
                         ((IntervalGeometry) bar.getGeometry()).getCriticalState(),
                         "premise: the brushed pass has the view, " + id);
         assertTrue(bar.getBounds().getHeight() < base.getBounds().getHeight(),
                    "premise: " + id + " overlays its all-data bar");
         assertEquals(bar.getBounds(), bar.getPaintBounds(), "no halo or hatch on " + id);

         BufferedImage alone = paintAlone(bar);
         Rectangle2D box = bar.getBounds();
         Color centre = new Color(rgb(alone, new Point2D.Double(box.getCenterX(),
                                                                 box.getCenterY())), true);

         assertFalse(close(LIGHT[0], centre.getRGB(), 6) || close(LIGHT[1], centre.getRGB(), 6),
                     "the brushed bar keeps its colour, " + id + ": " + centre);

         for(int px = 0; px < W; px++) {
            for(int py = 0; py < H; py++) {
               if((alone.getRGB(px, py) >>> 24) != 0) {
                  assertTrue(grow(box, 1).intersects(
                     new Rectangle2D.Double(px, H - py - 1, 1, 1)),
                     id + " paints at " + px + "," + py + " outside " + box);
               }
            }
         }
      }
   }

   @Test
   void theViewMovesNoBarAndNoPlot() {
      Plot with = on(new Chart(), LIGHT).plot();
      Plot without = new Chart().plot();

      assertEquals(without.vgraph.getPlotBounds(), with.vgraph.getPlotBounds());
      assertEquals(without.vgraph.getBounds(), with.vgraph.getBounds());
      assertEquals(without.bars.size(), with.bars.size());

      for(int i = 0; i < with.bars.size(); i++) {
         BarVO a = without.bars.get(i);
         BarVO b = with.bars.get(i);

         assertEquals(a.getBounds(), b.getBounds(), "bar " + i);
         assertEquals(Arrays.stream(a.getShapes()).map(Shape::getBounds2D).toList(),
                      Arrays.stream(b.getShapes()).map(Shape::getBounds2D).toList(),
                      "the hit area of bar " + i);
      }
   }

   @Test
   void criticalArrowsAreRedAndBolder() {
      Plot plot = on(new Chart(), LIGHT).plot();
      LinkVO critical = plot.link("T04", "T06");
      LinkVO other = plot.link("T05", "T06");

      for(LinkVO vo : plot.links) {
         String pair = GanttLinkChartTest.pair(vo);
         assertEquals(CRITICAL_LINKS.contains(pair),
                      ((LinkGeometry) vo.getGeometry()).isCritical(), pair);
      }

      Line red = line(critical);
      Line plain = line(other);

      assertColour(LIGHT[0], red.argb, 4, "the critical arrow");
      assertColour(LINK, plain.argb, 4, "another arrow");
      // 2.4 px and 1.25 px
      assertEquals(2.4, red.width, 0.3, "the critical arrow's width");
      assertEquals(1.25, plain.width, 0.3, "another arrow's width");

      // above the other arrows, below the bars
      assertTrue(critical.getZIndex() > other.getZIndex());
      assertTrue(critical.getZIndex() < plot.bars.get(0).getZIndex());

      // the paint bounds cover the whole bold arrow
      BufferedImage alone = paintAlone(critical);
      Rectangle2D bounds = critical.getPaintBounds();

      for(int px = 0; px < W; px++) {
         for(int py = 0; py < H; py++) {
            if((alone.getRGB(px, py) >>> 24) != 0) {
               assertTrue(bounds.intersects(new Rectangle2D.Double(px, H - py - 1, 1, 1)),
                          "paints at " + px + "," + py + " outside " + bounds);
            }
         }
      }

      // the link slack carried for the tooltips
      assertEquals(0, ((LinkGeometry) critical.getGeometry()).getSlackDays());
      assertEquals(1, ((LinkGeometry) other.getGeometry()).getSlackDays(),
                   "T05 ends Wed Dec 30, T06 could start Thu Dec 31");
      // tight, but into T03, which has slack: not critical, and its total slack is T03's
      assertEquals(1, ((LinkGeometry) plot.link("T01", "T03").getGeometry()).getSlackDays());
      assertFalse(((LinkGeometry) plot.link("T01", "T03").getGeometry()).isCritical());
   }

   @Test
   void theDarkThemeUsesTheDarkColours() {
      Plot plot = on(new Chart().dark(), DARK).plot();
      BufferedImage image = paint(plot);
      Rectangle2D t04 = plot.span("T04");
      Rectangle2D t03 = plot.span("T03");

      assertColour(DARK[0], rgb(image, new Point2D.Double(t04.getCenterX(), t04.getCenterY())),
                   3, "T04");
      assertColour(DARK[1], rgb(image, new Point2D.Double(t03.getCenterX(), t03.getCenterY())),
                   3, "T03");
      assertColour(DARK[0], line(plot.link("T04", "T06")).argb, 4, "the critical arrow");
   }

   @Test
   void aCycleLeavesTheChartAsItIs() {
      // T11 -> T01 closes a cycle T01 -> T02 -> T04 -> T06 -> T07 -> T11 -> T01
      Object[] cycle = { "T01", "Requirements", date(2026, 12, 14), date(2026, 12, 16), "T11",
                         "FS", 0 };
      Plot on = on(new Chart().extra(cycle), LIGHT).plot();
      Plot plain = new Chart().extra(cycle).plot();

      assertImagesEqual(paint(plain), paint(on), "a cycle");
      assertTrue(on.bars.stream().allMatch(b -> ((IntervalGeometry) b.getGeometry())
         .getCriticalState() == IntervalGeometry.NONE));
   }

   // ---- harness -----------------------------------------------------------------------------

   // the view on, with the colours of a theme
   static Chart on(Chart chart, Color[] colours) {
      return chart.edit(graph -> setCriticalPath(graph, "id", colours));
   }

   // sets the view on the bar and link elements of a graph, off when the task column is null
   // (each bar element with the Start and End it plots; the links with those of the bars of the
   // chart's own data, not a brushed chart's all-data pass)
   static void setCriticalPath(EGraph graph, String taskVar, Color[] colours) {
      GanttCriticalPathRows.Columns linkCols = null;
      boolean bars = false;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof IntervalElement elem) {
            GanttCriticalPathRows.Columns cols = columns(taskVar, elem);
            elem.setCriticalPath(cols, colours[0], colours[4], colours[1], colours[2],
                                 colours[3]);
            bars = true;

            if(!elem.getVar(0).startsWith(ElementVO.ALL_PREFIX)) {
               linkCols = cols;
            }
         }
      }

      assertTrue(bars, "premise: a bar element");

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof LinkElement elem) {
            elem.setCriticalPath(linkCols, colours[0]);
         }
      }
   }

   // the colours with a clear hatch: an image with them differs from one with the hatch only
   // in the hatch
   private static Color[] clearHatch(Color[] colours) {
      Color[] clear = colours.clone();
      clear[3] = new Color(0, 0, 0, 0);
      return clear;
   }

   // the critical color clear: no halo (nor critical fill)
   private static Color[] noHalo(Color[] colours) {
      Color[] clear = colours.clone();
      clear[0] = new Color(0, 0, 0, 0);
      return clear;
   }

   private static BarVO bar(Plot plot, String id) {
      return plot.bars.stream().filter(b -> id.equals(GanttLinkChartTest.taskId(b)))
         .findFirst().orElseGet(() -> fail("no bar for " + id));
   }

   // sets the end of the bars' time axis
   private static void axisMax(EGraph graph, Date max) {
      boolean set = false;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof IntervalElement elem) {
            Scale scale = graph.getScale(elem.getVar(0));

            if(scale instanceof TimeScale time) {
               time.setMax(max);
               set = true;
            }
         }
      }

      assertTrue(set, "premise: the bars have a time scale");
   }

   private static Rectangle2D grow(Rectangle2D box, double by) {
      return new Rectangle2D.Double(box.getX() - by, box.getY() - by,
                                    box.getWidth() + by * 2, box.getHeight() + by * 2);
   }

   private static GanttCriticalPathRows.Columns columns(String taskVar, IntervalElement bar) {
      return taskVar == null ? null
         : new GanttCriticalPathRows.Columns(taskVar, "predecessor_id", "type", "lag",
                                             bar.getVar(0), bar.getBaseVar(0));
   }

   static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }

   private static boolean insideAnyBar(Plot plot, Point2D p) {
      return plot.bars.stream().anyMatch(b -> {
         Rectangle2D box = b.getBounds();
         Rectangle2D grown = new Rectangle2D.Double(box.getX() - 1, box.getY() - 1,
                                                    box.getWidth() + 2, box.getHeight() + 2);
         return grown.contains(p);
      });
   }

   // the colour of an arrow's line and its width (its coverage, the alpha summed across it, in
   // pixels), across the middle of its longest segment
   private record Line(int argb, double width) {
   }

   private static Line line(LinkVO vo) {
      List<Point2D> points = vo.getPoints();
      Point2D a = null;
      Point2D b = null;

      for(int i = 1; i < points.size(); i++) {
         if(a == null || points.get(i - 1).distance(points.get(i)) > a.distance(b)) {
            a = points.get(i - 1);
            b = points.get(i);
         }
      }

      BufferedImage alone = paintAlone(vo);
      Point2D mid = new Point2D.Double((a.getX() + b.getX()) / 2, (a.getY() + b.getY()) / 2);
      boolean vertical = a.getX() == b.getX();
      double width = 0;
      int best = 0;
      int argb = 0;

      for(int d = -8; d <= 8; d++) {
         Point2D p = vertical ? new Point2D.Double(mid.getX() + d, mid.getY())
            : new Point2D.Double(mid.getX(), mid.getY() + d);
         int alpha = alpha(alone, p);

         width += alpha / 255.0;

         if(alpha > best) {
            best = alpha;
            argb = rgb(alone, p);
         }
      }

      assertTrue(best >= 128, "premise: on the line of " + GanttLinkChartTest.pair(vo));
      return new Line(argb, width);
   }

   static void assertImagesEqual(BufferedImage expected, BufferedImage actual, String msg) {
      int diff = 0;
      String first = null;

      for(int x = 0; x < expected.getWidth(); x++) {
         for(int y = 0; y < expected.getHeight(); y++) {
            if(expected.getRGB(x, y) != actual.getRGB(x, y)) {
               diff++;

               if(first == null) {
                  first = x + "," + y;
               }
            }
         }
      }

      assertEquals(0, diff, msg + ": pixels differ, first at " + first);
   }

   static BufferedImage paint(Plot plot) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      plot.vgraph.paintGraph(g, false);
      g.dispose();
      return image;
   }

   // one visual on a transparent canvas, in the chart's y-up coordinates as paintGraph draws
   private static BufferedImage paintAlone(inetsoft.graph.Visualizable vo) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.translate(0, H);
      g.scale(1, -1);
      vo.paint(g);
      g.dispose();
      return image;
   }

   private static int rgb(BufferedImage image, Point2D p) {
      return image.getRGB((int) Math.floor(p.getX()), (int) Math.floor(H - p.getY()));
   }

   private static int alpha(BufferedImage image, Point2D p) {
      return rgb(image, p) >>> 24;
   }

   private static boolean close(Color expected, int argb, int tolerance) {
      Color actual = new Color(argb, true);
      return Math.abs(expected.getRed() - actual.getRed()) <= tolerance &&
         Math.abs(expected.getGreen() - actual.getGreen()) <= tolerance &&
         Math.abs(expected.getBlue() - actual.getBlue()) <= tolerance;
   }

   private static void assertColour(Color expected, int argb, int tolerance, String msg) {
      assertTrue(close(expected, argb, tolerance),
                 msg + ": expected " + expected + " but was " + new Color(argb, true));
   }

   private static Date date(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month - 1, day);
      return cal.getTime();
   }
}
