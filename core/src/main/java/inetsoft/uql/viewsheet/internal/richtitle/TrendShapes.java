/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a trend's points into the filled paths every output draws.
 */
final class TrendShapes {
   private TrendShapes() {
   }

   /**
    * @param width the width the run got, in px.
    * @param ink the colour of the line or the bars.
    * @return the paths in the run's box in drawing order: the area, the line, the end dot, or
    *         the bars; empty for fewer than two values.
    */
   static List<ResolvedShape> of(TrendSpec trend, int width, Color ink) {
      if(!trend.points().isDrawable() || width < 1 || trend.height() < 1) {
         return List.of();
      }

      double[] values = scaled(trend.points().values());
      return trend.type() == TrendRun.Type.BARS ?
         List.of(ResolvedShape.of(bars(values, width, trend.height()), ink)) :
         line(values, trend, width, ink);
   }

   // the values between -1 and 1, so that no difference overflows; a gap is NaN
   private static double[] scaled(List<Double> values) {
      double largest = 0;

      for(Double value : values) {
         largest = value == null ? largest : Math.max(largest, Math.abs(value));
      }

      double[] result = new double[values.size()];

      for(int i = 0; i < result.length; i++) {
         Double value = values.get(i);
         result[i] = value == null ? Double.NaN : largest == 0 ? 0 : value / largest;
      }

      return result;
   }

   private static List<ResolvedShape> line(double[] values, TrendSpec trend, int w, Color ink) {
      int h = trend.height();
      double low = low(values);
      double high = high(values);
      double stroke = STROKE * trend.scale();
      double radius = END_DOT_RADIUS * trend.scale();
      // room for the dot, or for a lone value at the edge
      double pad = Math.min(trend.endDot() ? radius : stroke, Math.min(w, h) / 2.0);
      Path2D line = new Path2D.Double();
      Path2D area = new Path2D.Double();
      Path2D lone = new Path2D.Double();
      Point2D last = null;

      for(int i = 0; i < values.length; i++) {
         if(Double.isNaN(values[i])) {
            continue;
         }

         boolean starts = i == 0 || Double.isNaN(values[i - 1]);
         boolean ends = i == values.length - 1 || Double.isNaN(values[i + 1]);
         double x = pad + i * (w - 2 * pad) / (values.length - 1);
         double y = high == low ? h / 2.0 :
            pad + (h - 2 * pad) * (high - values[i]) / (high - low);
         last = new Point2D.Double(x, y);

         if(starts && ends) {
            lone.append(disc(last, stroke), false);
            continue;
         }

         if(starts) {
            line.moveTo(x, y);
            area.moveTo(x, h);
         }
         else {
            line.lineTo(x, y);
         }

         area.lineTo(x, y);

         if(ends) {
            area.lineTo(x, h);
            area.closePath();
         }
      }

      List<ResolvedShape> shapes = new ArrayList<>();

      if(trend.type() == TrendRun.Type.AREA && area.getCurrentPoint() != null) {
         shapes.add(ResolvedShape.of(area, new Color(
            ink.getRed(), ink.getGreen(), ink.getBlue(), Math.round(255 * AREA_OPACITY))));
      }

      Path2D inked = new Path2D.Double(new BasicStroke(
         (float) stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(line));
      inked.append(lone, false);
      shapes.add(ResolvedShape.of(inked, ink));

      if(trend.endDot()) {
         shapes.add(ResolvedShape.of(disc(last, radius), ink));
      }

      return shapes;
   }

   // from a zero line that is always in the box, up for positive values and down for negative
   private static Path2D bars(double[] values, int w, int h) {
      double low = Math.min(0, low(values));
      double high = Math.max(0, high(values));
      // a pixel is left on each side that has bars, so that the smallest one shows
      double zero = high == low ? h :
         Math.max(high > 0 ? 1 : 0, Math.min(low < 0 ? h - 1 : h,
                                             Math.round(h * high / (high - low))));
      double slot = (double) w / values.length;
      // whole pixels, with a space between the bars, while there is room for both
      boolean crisp = slot >= 2;
      double bar = crisp ? Math.floor(slot) - Math.max(1, Math.round(slot / 4)) : slot;
      Path2D path = new Path2D.Double();

      for(int i = 0; i < values.length; i++) {
         if(Double.isNaN(values[i])) {
            continue;
         }

         double left = i * slot + (slot - bar) / 2;
         left = crisp ? Math.round(left) : left;
         double end = high == low ? zero : h * (high - values[i]) / (high - low);
         boolean up = values[i] > 0 || values[i] == 0 && zero >= 1;
         double top = up ? Math.min(end, zero - 1) : zero;
         double bottom = up ? zero : Math.max(end, zero + 1);
         path.append(new Rectangle2D.Double(left, top, bar, bottom - top), false);
      }

      return path;
   }

   private static Shape disc(Point2D centre, double radius) {
      return new Ellipse2D.Double(centre.getX() - radius, centre.getY() - radius, 2 * radius,
                                  2 * radius);
   }

   private static double low(double[] values) {
      double low = Double.POSITIVE_INFINITY;

      for(double value : values) {
         low = Double.isNaN(value) ? low : Math.min(low, value);
      }

      return low;
   }

   private static double high(double[] values) {
      double high = Double.NEGATIVE_INFINITY;

      for(double value : values) {
         high = Double.isNaN(value) ? high : Math.max(high, value);
      }

      return high;
   }

   // the line's width, and the radius of a value without neighbours
   private static final double STROKE = 1.5;
   private static final double END_DOT_RADIUS = 2.5;
   private static final float AREA_OPACITY = 0.15f;
}
