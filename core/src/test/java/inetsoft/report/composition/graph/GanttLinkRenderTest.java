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

import inetsoft.graph.element.LinkElement;
import inetsoft.graph.visual.*;
import inetsoft.report.composition.graph.GanttLinkChartTest.Chart;
import inetsoft.report.composition.graph.GanttLinkChartTest.Plot;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The Gantt link arrows as painted: the link colour, under the bars, with a head at the
 * successor, and no effect on the plot.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttLinkRenderTest {
   private static final int W = 880;
   private static final int H = 640;
   private static final Color LIGHT = new Color(0x5D6879);
   private static final Color DARK = new Color(0x9AA5B5);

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
   void theArrowIsPaintedInTheLinkColourBelowTheBars() {
      Plot plot = new Chart().plot();
      BufferedImage with = paint(plot);
      BufferedImage without = paint(new Chart().withoutLinkElement().plot());

      // T06 -> T09 is FS-1, a lead: its loop comes down to Release prep at x before its start,
      // through the Documentation bar (Dec 28 to Jan 11)
      LinkVO lead = plot.link("T06", "T09");
      BufferedImage alone = paintAlone(lead);
      List<Point2D> points = lead.getPoints();
      double x = points.get(points.size() - 2).getX();
      Rectangle2D doc = plot.span("T08");

      assertTrue(x > doc.getMinX() + 2 && x < doc.getMaxX() - 2, "premise: crosses T08 " + points);
      Point2D onBar = new Point2D.Double(x, doc.getCenterY());
      assertTrue(alpha(alone, onBar) > 0, "premise: the arrow passes over the bar");
      assertEquals(rgb(without, onBar), rgb(with, onBar), "the bar is drawn over the arrow");

      // out of the bar, along the same vertical run, the arrow shows in the link colour
      Point2D inGap = new Point2D.Double(x, (doc.getMaxY() + plot.span("T07").getMinY()) / 2);
      assertTrue(alpha(alone, inGap) > 0, "premise: the arrow passes the gap " + points);
      assertColour(LIGHT, rgb(alone, inGap), "the link colour");
      assertNotEquals(rgb(without, inGap), rgb(with, inGap), "the arrow shows in the gap");

      // the head at Design's start: pixels beside the line, within 5 px of the bar edge
      LinkVO fs = plot.link("T01", "T02");
      List<Point2D> fsPoints = fs.getPoints();
      Point2D tip = fsPoints.get(fsPoints.size() - 1);
      BufferedImage fsAlone = paintAlone(fs);
      // 2 px off the line's axis: the pixel holding that point is at least 1 px from the axis,
      // out of reach of the 1.25 px line and its antialiasing, but inside the head (its half
      // width is 3 px at its base, 5 px from the tip)
      for(double dy : new double[] { -2, 2 }) {
         int head = 0;

         for(double dx : new double[] { 3.5, 4, 4.5 }) {
            Point2D p = new Point2D.Double(tip.getX() - dx, tip.getY() + dy);

            if(alpha(fsAlone, p) > 0) {
               head++;
            }

            // a pixel the head mostly covers (a faint edge pixel's rgb is not exact)
            if(alpha(fsAlone, p) >= 128) {
               assertColour(LIGHT, rgb(fsAlone, p), "the head");
            }
         }

         assertTrue(head >= 1, "the arrowhead reaches " + dy + " px beside the line");
      }

      // the line alone does not reach there: a point of the line's middle, 2 px off its axis
      Point2D lineMid = new Point2D.Double(fsPoints.get(0).getX() + 4, fsPoints.get(0).getY() + 2);
      assertEquals(0, alpha(fsAlone, lineMid), "premise: the line is thinner than 2 px");
   }

   @Test
   void darkThemeUsesTheDarkColour() {
      Plot plot = new Chart().dark().plot();
      LinkVO vo = plot.link("T01", "T02");
      List<Point2D> points = vo.getPoints();
      // the middle of the vertical run
      Point2D mid = new Point2D.Double(points.get(1).getX(),
                                       (points.get(1).getY() + points.get(2).getY()) / 2);
      BufferedImage alone = paintAlone(vo);

      assertEquals(DARK, ((LinkElement) plot.elements[plot.elements.length - 1]).getLinkColor());
      assertTrue(alpha(alone, mid) > 0, "premise: on the line");
      assertColour(DARK, rgb(alone, mid), "the dark link colour");
   }

   @Test
   void anArrowDoesNotWidenThePlot() {
      Plot with = new Chart().plot();
      Plot without = new Chart().withoutLinkElement().plot();

      assertEquals(without.vgraph.getPlotBounds(), with.vgraph.getPlotBounds());
      assertEquals(without.vgraph.getBounds(), with.vgraph.getBounds());
   }

   @Test
   void thePaintBoundsCoverTheWholeArrow() {
      Plot plot = new Chart().plot();

      for(LinkVO vo : plot.links) {
         Rectangle2D bounds = vo.getPaintBounds();
         BufferedImage alone = paintAlone(vo);

         for(int px = 0; px < W; px++) {
            for(int py = 0; py < H; py++) {
               if((alone.getRGB(px, py) >>> 24) != 0) {
                  // the pixel's area in chart coordinates (y up)
                  Rectangle2D pixel = new Rectangle2D.Double(px, H - py - 1, 1, 1);
                  assertTrue(bounds.intersects(pixel), GanttLinkChartTest.pair(vo) +
                     " paints at " + px + "," + py + " outside " + bounds);
               }
            }
         }
      }
   }

   @Test
   void theSvgGroupCarriesSourceAndTargetIds() {
      Plot plot = new Chart().plot();
      Set<String> rows = new HashSet<>();

      for(LinkVO vo : plot.links) {
         List<Group> groups = svgGroups(vo);

         assertEquals(1, groups.size(), GanttLinkChartTest.pair(vo) + " paints in one group");
         Group group = groups.get(0);
         assertEquals(SVGSupport.ANNOTATION_LINK, group.cssClass());
         assertEquals("inetsoft-link", group.cssClass());
         assertEquals(GanttLinkChartTest.link(vo).predecessor(), group.attrs().get("source"));
         assertEquals(GanttLinkChartTest.link(vo).successor(), group.attrs().get("target"));
         // the row is the link's own id (its region's row), not a data row
         assertEquals(String.valueOf(vo.getLinkId()), group.attrs().get("row"));
         assertTrue(vo.getLinkId() < 0, "a link id is not a data row: " + vo.getLinkId());
         assertEquals(String.valueOf(vo.getColIndex()), group.attrs().get("col"));
         assertTrue(rows.add(group.attrs().get("row") + "-" + group.attrs().get("col")),
                    "the row-col key of " + GanttLinkChartTest.pair(vo) + " is unique");
      }

      assertEquals(15, rows.size());
   }

   @Test
   void barsCarryTheirTaskId() {
      Plot plot = new Chart().milestone(true).signOff().plot();

      for(BarVO bar : plot.bars) {
         List<Group> groups = svgGroups(bar);

         assertEquals(SVGSupport.ANNOTATION_BAR, groups.get(0).cssClass());
         assertEquals(GanttLinkChartTest.taskId(bar), groups.get(0).attrs().get("task"));
         assertNotNull(groups.get(0).attrs().get("task"), "premise: a bar has its task id");
         // the row is still the bar's data row
         assertEquals(String.valueOf(bar.getRowIndex()), groups.get(0).attrs().get("row"));
      }

      // a milestone-only task's diamond carries its id, so a hover there finds its arrows
      PointVO diamond = plot.milestones.stream()
         .filter(p -> "T12".equals(GanttLinkChartTest.taskId(p)))
         .findFirst().orElseGet(() -> fail("no diamond for T12"));
      List<Group> groups = svgGroups(diamond);
      assertEquals(SVGSupport.ANNOTATION_POINT, groups.get(0).cssClass());
      assertEquals("T12", groups.get(0).attrs().get("task"));

      // no Task ID bound: the bars write no task attribute, as before
      Plot plain = new Chart().unbind("taskId").plot();
      assertFalse(plain.bars.isEmpty(), "premise: bars are drawn");

      for(BarVO bar : plain.bars) {
         assertFalse(svgGroups(bar).get(0).attrs().containsKey("task"),
                     "no task attribute without a Task ID");
      }
   }

   @Test
   void idsWithMarkupCharactersGoToTheSvgGroupsAsTheyAre() {
      String a = "A&\"<1";
      String b = "B<&\"2";
      Plot plot = new Chart().extra(
         new Object[] { a, "Amp", day(2027, 1, 13), day(2027, 1, 15), null, null, null },
         new Object[] { b, "Lt", day(2027, 1, 16), day(2027, 1, 18), a, "FS", 0 }).plot();

      // the raw ids: the svg writer escapes attribute values (BatikSVGSupportAnnotationTest
      // parses its output), so escaping here would double-escape them
      Group link = svgGroups(plot.link(a, b)).get(0);
      assertEquals(a, link.attrs().get("source"));
      assertEquals(b, link.attrs().get("target"));

      for(String id : List.of(a, b)) {
         BarVO bar = plot.bars.stream().filter(v -> id.equals(GanttLinkChartTest.taskId(v)))
            .findFirst().orElseGet(() -> fail("no bar for " + id));
         assertEquals(id, svgGroups(bar).get(0).attrs().get("task"));
      }
   }

   @Test
   void theTooltipAnchorIsTheMiddleOfTheLongestSegment() {
      Plot plot = new Chart().plot();
      // painted as paintGraph draws: y up
      AffineTransform yUp = new AffineTransform(1, 0, 0, -1, 0, H);
      int elbows = 0;

      for(LinkVO vo : plot.links) {
         String pair = GanttLinkChartTest.pair(vo);
         List<Point2D> points = vo.getPoints();
         Point2D a = null;
         Point2D b = null;

         for(int i = 1; i < points.size(); i++) {
            if(a == null || points.get(i - 1).distance(points.get(i)) > a.distance(b)) {
               a = points.get(i - 1);
               b = points.get(i);
            }
         }

         Point2D mid = yUp.transform(new Point2D.Double((a.getX() + b.getX()) / 2,
                                                        (a.getY() + b.getY()) / 2), null);

         String anchor = svgGroups(vo, yUp).get(0).attrs().get("anchor");
         assertNotNull(anchor, pair + ": the arrow's group carries an anchor");
         String[] parts = anchor.split(",");
         assertEquals(2, parts.length, anchor);
         double fx = Double.parseDouble(parts[0]);
         double fy = Double.parseDouble(parts[1]);

         // the client reads the fraction against the box of what the group draws: the painted
         // pixels' box, as the browser measures the group
         Rectangle2D box = paintedBox(vo, yUp);
         Point2D at = new Point2D.Double(box.getX() + fx * box.getWidth(),
                                         box.getY() + fy * box.getHeight());

         assertTrue(at.distance(mid) <= 2, pair + ": anchor " + at + " is not the middle " +
                    mid + " of the longest segment (box " + box + ")");

         if(points.size() > 2) {
            elbows++;
         }
      }

      assertTrue(elbows > 0, "premise: some arrows are elbows");
   }

   // ---- harness -----------------------------------------------------------------------------

   private static Date day(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month - 1, day);
      return cal.getTime();
   }

   // the device box of the pixels a visual paints under a transform
   private static Rectangle2D paintedBox(LinkVO vo, AffineTransform at) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.transform(at);
      vo.paint(g);
      g.dispose();
      Rectangle2D box = null;

      for(int px = 0; px < W; px++) {
         for(int py = 0; py < H; py++) {
            if((image.getRGB(px, py) >>> 24) != 0) {
               Rectangle2D pixel = new Rectangle2D.Double(px, py, 1, 1);
               box = box == null ? pixel : box.createUnion(pixel);
            }
         }
      }

      assertNotNull(box, "premise: the arrow paints");
      return box;
   }

   // an annotation group a visual opened while painting into an svg context
   private record Group(String cssClass, Map<String, String> attrs) {
   }

   // the annotation groups a visual opens when painted into an svg context, in order
   private static List<Group> svgGroups(VisualObject vo) {
      return svgGroups(vo, new AffineTransform());
   }

   private static List<Group> svgGroups(VisualObject vo, AffineTransform at) {
      SVGSupport support = mock(SVGSupport.class);
      List<Group> groups = new ArrayList<>();
      doAnswer(inv -> groups.add(new Group(inv.getArgument(1), Map.copyOf(inv.getArgument(2)))))
         .when(support).beginAnnotationGroup(any(), any(), any());

      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);
         BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();
         svgStatic.when(() -> SVGSupport.isSVGContext(g)).thenReturn(true);
         g.transform(at);
         vo.paint(g);
         g.dispose();
      }

      return groups;
   }

   private static BufferedImage paint(Plot plot) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      plot.vgraph.paintGraph(g, false);
      g.dispose();
      return image;
   }

   // one visual on a transparent canvas, in the chart's y-up coordinates as paintGraph draws
   private static BufferedImage paintAlone(LinkVO vo) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.translate(0, H);
      g.scale(1, -1);
      vo.paint(g);
      g.dispose();
      return image;
   }

   private static int argb(BufferedImage image, Point2D p) {
      return image.getRGB((int) Math.floor(p.getX()), (int) Math.floor(H - p.getY()));
   }

   private static int alpha(BufferedImage image, Point2D p) {
      return argb(image, p) >>> 24;
   }

   private static int rgb(BufferedImage image, Point2D p) {
      return argb(image, p);
   }

   // the colour of a pixel the line partly covers, its rgb rounded by the antialiasing
   private static void assertColour(Color expected, int argb, String msg) {
      Color actual = new Color(argb, true);

      assertTrue(Math.abs(expected.getRed() - actual.getRed()) <= 4 &&
                 Math.abs(expected.getGreen() - actual.getGreen()) <= 4 &&
                 Math.abs(expected.getBlue() - actual.getBlue()) <= 4,
                 msg + ": expected " + expected + " but was " + actual);
   }
}
