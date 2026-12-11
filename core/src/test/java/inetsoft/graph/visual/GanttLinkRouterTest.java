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
package inetsoft.graph.visual;

import inetsoft.graph.element.GanttLinkType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The elbow routes of the Gantt link arrows, in the bars' screen space: x is time, a bar's y
 * extent is its lane (its centre the lane line).
 */
@Tag("core")
class GanttLinkRouterTest {
   // the predecessor: x 0..50 on the lane y 100..110 (line 105)
   private static final Rectangle2D A = rect(0, 100, 50, 10);
   // a successor that starts well after A ends, on the lane y 60..70 (line 65)
   private static final Rectangle2D LATER = rect(80, 60, 40, 10);
   // a successor that starts before A ends (a lead or an overlap)
   private static final Rectangle2D OVERLAP = rect(40, 60, 40, 10);
   private static final double STUB = 8;

   @Test
   void finishToStartWithRoomIsOneElbow() {
      assertPoints(route(A, LATER, GanttLinkType.FS),
                   50, 105, 58, 105, 58, 65, 80, 65);
   }

   @Test
   void finishToStartWithALeadLoopsThroughTheGapBetweenTheLanes() {
      // out of A's end, to the middle of the gap between the lanes (70..100), back to before
      // the successor's start, down to its lane and in
      assertPoints(route(A, OVERLAP, GanttLinkType.FS),
                   50, 105, 58, 105, 58, 85, 32, 85, 32, 65, 40, 65);
   }

   @Test
   void theLeadLoopRunsInTheGapNextToThePredecessorsLane() {
      // rows 10 px apart: the successor is several rows away, the run is half a row gap from
      // the predecessor's bar toward the successor, not half way across the rows between them
      assertPoints(GanttLinkRouter.route(A, OVERLAP, GanttLinkType.FS, STUB, 10, null),
                   50, 105, 58, 105, 58, 95, 32, 95, 32, 65, 40, 65);
      // toward a successor above (larger y)
      Rectangle2D above = rect(40, 140, 40, 10);
      assertPoints(GanttLinkRouter.route(A, above, GanttLinkType.FS, STUB, 10, null),
                   50, 105, 58, 105, 58, 115, 32, 115, 32, 145, 40, 145);
   }

   @Test
   void packedLanesKeepTheLoopOnTheLaneLineForADistantSuccessor() {
      // sub-lanes 1 px apart: too little room beside the bar, even though the successor is
      // 30 px away, so the run stays on the predecessor's lane line
      List<Point2D> points = GanttLinkRouter.route(A, OVERLAP, GanttLinkType.FS, STUB, 1, null);

      assertOrthogonal(points);
      assertTrue(points.stream().filter(p -> p.getY() != 65).allMatch(p -> p.getY() == 105),
                 "the run is on the lane line y=105: " + points);
      assertEquals(new Point2D.Double(40, 65), points.get(points.size() - 1));
   }

   @Test
   void aPlotWithNaNBoundsDoesNotClamp() {
      Rectangle2D nan = new Rectangle2D.Double(Double.NaN, 0, Double.NaN, 200);

      assertPoints(GanttLinkRouter.route(A, OVERLAP, GanttLinkType.FF, STUB, Double.NaN, nan),
                   50, 105, 88, 105, 88, 65, 80, 65);
   }

   @Test
   void aBoxNotLaidOutDoesNotPullTheSpan() {
      // a (0,0,0,0) box (no layout) is skipped, a zero-width box with a height counts
      Rectangle2D span = LinkVO.span(List.of(rect(50, 100, 20, 10), rect(0, 0, 0, 0),
                                             rect(90, 100, 0, 10)), true);
      assertEquals(rect(50, 100, 40, 10), span);
      assertNull(LinkVO.span(List.of(rect(0, 0, 0, 0)), true));
   }

   @Test
   void startToStartLeavesToTheLeftOfTheEarlierStart() {
      assertPoints(route(A, OVERLAP, GanttLinkType.SS),
                   0, 105, -8, 105, -8, 65, 40, 65);
      assertPoints(route(OVERLAP, A, GanttLinkType.SS),
                   40, 65, -8, 65, -8, 105, 0, 105);
   }

   @Test
   void finishToFinishLeavesToTheRightOfTheLaterEnd() {
      assertPoints(route(A, OVERLAP, GanttLinkType.FF),
                   50, 105, 88, 105, 88, 65, 80, 65);
      assertPoints(route(OVERLAP, A, GanttLinkType.FF),
                   80, 65, 88, 65, 88, 105, 50, 105);
   }

   @Test
   void startToFinishBackwardIsOneElbow() {
      // the successor ends (x 80) before the predecessor starts (x 100): out of the start to
      // the left, down, into the successor's end from the right
      Rectangle2D from = rect(100, 100, 30, 10);
      assertPoints(route(from, OVERLAP, GanttLinkType.SF),
                   100, 105, 92, 105, 92, 65, 80, 65);
   }

   @Test
   void startToFinishWithoutRoomLoopsThroughTheGap() {
      // the successor ends (x 80) after the predecessor starts (x 0)
      assertPoints(route(A, OVERLAP, GanttLinkType.SF),
                   0, 105, -8, 105, -8, 85, 88, 85, 88, 65, 80, 65);
   }

   @Test
   void aZeroWidthBarIsAnEndpoint() {
      Rectangle2D tick = rect(50, 100, 0, 10);
      Rectangle2D next = rect(80, 60, 0, 10);

      assertPoints(route(tick, next, GanttLinkType.FS),
                   50, 105, 58, 105, 58, 65, 80, 65);
      assertPoints(route(next, tick, GanttLinkType.SF),
                   80, 65, 72, 65, 72, 105, 50, 105);
   }

   @Test
   void aZeroWidthBarSpansItsX() {
      // a task whose only bar has no width (Start = End and no minimum width) still has a span
      Rectangle2D span = LinkVO.span(List.of(rect(50, 100, 0, 10)), true);

      assertNotNull(span);
      assertEquals(50, span.getMinX());
      assertEquals(50, span.getMaxX());
      assertEquals(105, span.getCenterY());
   }

   @Test
   void aSpanIsTheUnionOnTheFirstBarsLane() {
      Rectangle2D span = LinkVO.span(List.of(rect(10, 100, 20, 10), rect(40, 80, 30, 10)), true);
      assertEquals(rect(10, 100, 60, 10), span);

      // diamonds: their centres, on the first one's lane
      Rectangle2D diamonds = LinkVO.span(List.of(rect(10, 100, 8, 8), rect(40, 80, 8, 8)), false);
      assertEquals(rect(14, 100, 30, 8), diamonds);
      assertNull(LinkVO.span(List.of(), true));
   }

   @Test
   void aPackedLaneStillGivesAnOrthogonalPath() {
      // the lanes overlap (gap under 6 px): the loop's run stays on the predecessor's lane line
      Rectangle2D packed = rect(40, 97, 40, 10);
      List<Point2D> points = route(A, packed, GanttLinkType.FS);

      assertOrthogonal(points);
      assertEquals(new Point2D.Double(50, 105), points.get(0));
      assertEquals(new Point2D.Double(40, 102), points.get(points.size() - 1));
      assertTrue(points.stream().noneMatch(p -> p.getY() > 105 || p.getY() < 102),
                 "no run outside the two lane lines: " + points);
   }

   @Test
   void theRunsStayInsideThePlot() {
      // the plot ends at x 84: FF's run beyond the later end (88) is pulled in to the plot edge
      Rectangle2D plot = rect(-100, 0, 184, 200);

      assertPoints(GanttLinkRouter.route(A, OVERLAP, GanttLinkType.FF, STUB, Double.NaN, plot),
                   50, 105, 84, 105, 84, 65, 80, 65);

      // a successor at the plot's right edge: the FF run collapses onto the edge, still a path
      Rectangle2D edge = rect(70, 60, 14, 10);
      List<Point2D> points = GanttLinkRouter.route(A, edge, GanttLinkType.FF, STUB, Double.NaN,
                                                   plot);
      assertOrthogonal(points);
      assertEquals(new Point2D.Double(84, 65), points.get(points.size() - 1));
      assertTrue(points.stream().allMatch(p -> p.getX() <= 84), points.toString());
   }

   @Test
   void everyRouteIsOrthogonal() {
      Rectangle2D[] boxes = { A, LATER, OVERLAP, rect(50, 100, 0, 10), rect(40, 97, 40, 10),
                              rect(0, 100, 50, 10) };

      for(Rectangle2D from : boxes) {
         for(Rectangle2D to : boxes) {
            for(GanttLinkType type : GanttLinkType.values()) {
               assertOrthogonal(route(from, to, type));
            }
         }
      }
   }

   private static List<Point2D> route(Rectangle2D from, Rectangle2D to, GanttLinkType type) {
      return GanttLinkRouter.route(from, to, type, STUB);
   }

   private static void assertPoints(List<Point2D> points, double... xy) {
      assertEquals(xy.length / 2, points.size(), "point count: " + points);

      for(int i = 0; i < points.size(); i++) {
         assertEquals(xy[i * 2], points.get(i).getX(), 1e-9, "x of point " + i + ": " + points);
         assertEquals(xy[i * 2 + 1], points.get(i).getY(), 1e-9, "y of point " + i + ": " + points);
      }

      assertOrthogonal(points);
   }

   // every segment is horizontal or vertical, none of zero length
   private static void assertOrthogonal(List<Point2D> points) {
      assertTrue(points.size() >= 2, points.toString());

      for(int i = 1; i < points.size(); i++) {
         Point2D a = points.get(i - 1);
         Point2D b = points.get(i);

         assertTrue(a.getX() == b.getX() || a.getY() == b.getY(), "segment " + i + ": " + points);
         assertNotEquals(a, b, "repeated point " + i + ": " + points);
      }
   }

   private static Rectangle2D rect(double x, double y, double w, double h) {
      return new Rectangle2D.Double(x, y, w, h);
   }
}
