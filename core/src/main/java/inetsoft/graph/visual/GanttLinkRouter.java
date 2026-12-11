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

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.*;

/**
 * The elbow route of a Gantt link arrow between the bars of its two tasks, in the screen space
 * of the bars' bounds: x is time, a bar's y extent is its lane and its centre the lane line.
 * <ul>
 * <li>FS leaves the predecessor's end and enters the successor's start, SS start to start, FF
 *     end to end, SF the predecessor's start to the successor's end.</li>
 * <li>A stub leaves the predecessor's edge outward, and a stub enters the successor's edge
 *     from outside, so the arrowhead always points into the bar.</li>
 * <li>FS (and SF, mirrored) with room for both stubs is one elbow: out, along to the
 *     successor's lane, in. Without room (the successor starts at or before the predecessor's
 *     end: a lead or an overlap) it loops: out, to the gap beside the predecessor's lane on the
 *     successor's side, back to before the successor, to its lane, in. When the room there
 *     (the gap to the successor, or to the next lane if less) is under 6 px (packed lanes,
 *     sub-lanes) the loop runs on the predecessor's lane line instead.</li>
 * <li>SS runs to the left of the earlier start, FF to the right of the later end.</li>
 * </ul>
 * Every segment is horizontal or vertical. A repeated point is dropped, so a route whose runs
 * are all clamped onto one edge point, between two tasks at one x on one lane, may collapse
 * to a single point (nothing to draw).
 *
 * @author InetSoft Technology Corp
 */
public final class GanttLinkRouter {
   private GanttLinkRouter() {
   }

   /**
    * Route a link.
    * @param from the predecessor's span (its bars), on its lane.
    * @param to the successor's span, on its lane.
    * @param type the link type.
    * @param stub the length of the stubs out of and into a bar.
    * @return the points, the first on the predecessor's edge and the last on the successor's.
    */
   public static List<Point2D> route(Rectangle2D from, Rectangle2D to, GanttLinkType type,
                                     double stub)
   {
      return route(from, to, type, stub, Double.NaN, null);
   }

   /**
    * Route a link.
    * @param from the predecessor's span (its bars), on its lane.
    * @param to the successor's span, on its lane.
    * @param type the link type.
    * @param stub the length of the stubs out of and into a bar.
    * @param laneGap the space between the bars of two neighbouring lanes, NaN if not known: a
    *                lead loop runs half of it beside the predecessor's lane.
    * @param plot the plot bounds, null for none: the runs between the edges are kept inside it
    *             where they can be (an edge itself never moves).
    * @return the points, the first on the predecessor's edge and the last on the successor's.
    */
   public static List<Point2D> route(Rectangle2D from, Rectangle2D to, GanttLinkType type,
                                     double stub, double laneGap, Rectangle2D plot)
   {
      boolean fromEnd = type == GanttLinkType.FS || type == GanttLinkType.FF;
      boolean toStart = type == GanttLinkType.FS || type == GanttLinkType.SS;
      double x0 = fromEnd ? from.getMaxX() : from.getMinX();
      double x3 = toStart ? to.getMinX() : to.getMaxX();
      double y0 = from.getCenterY();
      double y3 = to.getCenterY();
      // the way the stub out of the predecessor goes, and the way the arrow goes into the
      // successor: right is +1
      double out = fromEnd ? 1 : -1;
      double in = toStart ? 1 : -1;
      double x1 = x0 + out * stub; // the end of the stub out
      double x2 = x3 - in * stub;  // the start of the stub in
      double[][] points;

      // SS or FF: out and back, beyond both edges
      if(out != in) {
         double xv = clamp(out > 0 ? Math.max(x1, x2) : Math.min(x1, x2), plot);
         points = new double[][] { { x0, y0 }, { xv, y0 }, { xv, y3 }, { x3, y3 } };
      }
      // FS or SF with room for both stubs: one elbow, the run right after the stub out
      else if((x2 - x1) * out >= 0) {
         double xv = clamp(x1, plot);
         points = new double[][] { { x0, y0 }, { xv, y0 }, { xv, y3 }, { x3, y3 } };
      }
      // FS or SF without room: the lead loop
      else {
         double y = getLoopY(from, to, laneGap);
         double xa = clamp(x1, plot);
         double xb = clamp(x2, plot);
         points = new double[][] {
            { x0, y0 }, { xa, y0 }, { xa, y }, { xb, y }, { xb, y3 }, { x3, y3 } };
      }

      List<Point2D> list = new ArrayList<>();

      for(double[] point : points) {
         Point2D last = list.isEmpty() ? null : list.get(list.size() - 1);

         // a run clamped onto an edge, or two tasks on one lane, repeats a point
         if(last == null || last.getX() != point[0] || last.getY() != point[1]) {
            list.add(new Point2D.Double(point[0], point[1]));
         }
      }

      return Collections.unmodifiableList(list);
   }

   /**
    * Get the y of a lead loop's run: in the gap beside the predecessor's bar, on the
    * successor's side, half the room from the bar. The room is the lane gap, or the gap to the
    * successor when that is smaller or the lane gap is not known. On the predecessor's lane
    * line when the room is under the minimum.
    */
   private static double getLoopY(Rectangle2D from, Rectangle2D to, double laneGap) {
      boolean up = to.getCenterY() > from.getCenterY();
      double gap = up ? to.getMinY() - from.getMaxY() : from.getMinY() - to.getMaxY();

      // the room beside the bar: the space to the successor, or to the next lane when that is
      // less (packed lanes, sub-lanes)
      double space = Double.isNaN(laneGap) || laneGap <= 0 ? gap : Math.min(gap, laneGap);

      if(space < MIN_LOOP_GAP) {
         return from.getCenterY();
      }

      return up ? from.getMaxY() + space / 2 : from.getMinY() - space / 2;
   }

   // keep a run's x inside the plot, unless the plot has no usable x range
   private static double clamp(double x, Rectangle2D plot) {
      return plot == null || plot.isEmpty() || Double.isNaN(plot.getMinX()) ||
         Double.isNaN(plot.getMaxX()) ? x
         : Math.max(plot.getMinX(), Math.min(plot.getMaxX(), x));
   }

   // the smallest gap between two lanes a loop runs in, else it runs on the lane line
   private static final double MIN_LOOP_GAP = 6;
}
