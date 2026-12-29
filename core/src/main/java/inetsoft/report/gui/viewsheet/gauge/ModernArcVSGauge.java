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
package inetsoft.report.gui.viewsheet.gauge;

import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;

/**
 * The modern arc family: a 180 degree semicircle, a 240 degree arc, or a ring, chosen by the face
 * definition (<code>&lt;modern start end ring/&gt;</code> in gauge.xml). It draws a thin neutral
 * track, a round-capped value arc that ends flush with the track ends, an optional outer band for
 * the ranges, the end marker (the assembly's marker option), the formatted value in the centre
 * and, when there is room, the scale end labels.
 *
 * Angles are in degrees measured clockwise from 12 o'clock.
 */
public class ModernArcVSGauge extends ModernVSGauge {
   @Override
   protected void parseXML(Element node) throws Exception {
      super.parseXML(node);
      Element modern = Tool.getChildNodeByTagName(node, "modern");

      if(modern != null) {
         start = number(modern, "start", start);
         end = number(modern, "end", end);
         cx = number(modern, "cx", cx);
         cy = number(modern, "cy", cy);
         radius = number(modern, "radius", radius);
         trackWidth = number(modern, "trackWidth", trackWidth);
         ring = "true".equals(Tool.getAttribute(modern, "ring"));
         segments = (int) number(modern, "segments", segments);
      }
   }

   private static double number(Element e, String name, double def) {
      String s = Tool.getAttribute(e, name);
      return s == null ? def : Double.parseDouble(s);
   }

   @Override
   protected void paintFace(Graphics2D g, Face f) {
      final double w = trackWidth;
      // a round cap overhangs its end by half the stroke; pull the arc in so the visible end
      // lands exactly on the nominal end
      final double cap = Math.toDegrees((w / 2) / radius);
      final double s = start + cap;
      final double e = end - cap;
      final double valueEnd = s + (e - s) * f.rate;

      if(f.ladder >= 2 && f.info.isRangeBandVisible()) {
         drawRangeBand(g, f);
      }

      g.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(f.track);
      g.draw(arc(s, e));

      if((e - s) * f.rate < 0.5) {
         // at the minimum a round cap still shows as a dot, so zero reads as zero
         Point2D p = point(s);
         g.setColor(f.valueColor);
         g.fill(new Ellipse2D.Double(p.getX() - w / 2, p.getY() - w / 2, w, w));
      }
      else {
         g.setPaint(f.valuePaint(point(s), point(valueEnd)));
         g.draw(arc(s, valueEnd));
      }

      drawTarget(g, f, s, e);

      // at zero the start dot already marks the value; a marker would cover it
      if(f.info.isMarkerVisible() && f.ladder >= 2 && f.rate > 0) {
         Point2D p = point(valueEnd);
         drawMarker(g, f, p.getX(), p.getY(), trackWidth * 1.16);
      }

      drawTexts(g, f);
   }

   /**
    * The target line: a short radial stroke across the track at the target, when a target is
    * defined and inside the scale. Its colour is the authored target colour, else the text
    * colour. {@code s} and {@code e} are the angles of the scale's start and end.
    */
   void drawTarget(Graphics2D g, Face f, double s, double e) {
      if(!f.info.hasTarget()) {
         return;
      }

      double target = f.info.getTarget();

      if(!(target >= f.min && target <= f.max)) {
         return;
      }

      double rad = Math.toRadians(s + (e - s) * (target - f.min) / (f.max - f.min));
      double r0 = radius - trackWidth / 2 - 4;
      double r1 = radius + trackWidth / 2 + 4;
      Color c = f.info.getTargetColor();
      g.setColor(c != null ? c : f.textColor);
      g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(new java.awt.geom.Line2D.Double(cx + r0 * Math.sin(rad), cy - r0 * Math.cos(rad),
                                             cx + r1 * Math.sin(rad), cy - r1 * Math.cos(rad)));
   }

   /** The thin, flat-ended band outside the track that shows the ranges. */
   void drawRangeBand(Graphics2D g, Face f) {
      double[] ranges = f.ranges;
      double begin = f.min;
      double r = radius + trackWidth / 2 + 7;
      g.setStroke(new BasicStroke(4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));

      for(int i = 0; i < ranges.length; i++) {
         if(Double.isNaN(ranges[i]) || ranges[i] <= begin) {
            continue;
         }

         double bandEnd = Math.min(ranges[i], f.max);
         Color c = ModernGaugeStyle.bandColor(i, f.colors);

         if(c != null) {
            double a0 = start + (end - start) * (begin - f.min) / (f.max - f.min) + 0.6;
            double a1 = start + (end - start) * (bandEnd - f.min) / (f.max - f.min) - 0.6;

            if(a1 > a0) {
               g.setColor(c);
               g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, 90 - a0, -(a1 - a0),
                                       Arc2D.OPEN));
            }
         }

         begin = bandEnd;

         if(begin >= f.max) {
            break;
         }
      }
   }

   void drawTexts(Graphics2D g, Face f) {
      boolean labels = f.info.isLabelVisible();
      int size = f.ladder == 0 ? (ring ? 50 : 44) : ring ? 40 : (end - start) > 200 ? 36 : 40;
      double baseline = ring ? cy + 6 : (end - start) > 200 ? cy + 8 : cy - 14;

      if(labels) {
         drawFitted(g, f.valueText, cx, baseline, size, Font.BOLD, f.textColor,
                    radius * 1.5);
      }

      // the caption sits under the number, inside the arc
      drawCaption(g, f, cx, baseline + (ring ? 20 : (end - start) > 200 ? 18 : 18), radius * 1.4,
                  false, 11);

      if(f.ladder >= 3 && !ring && valueVisible) {
         Point2D p0 = point(start);
         Point2D p1 = point(end);
         double y = Math.max(p0.getY(), p1.getY()) + trackWidth / 2 + 14;
         drawFitted(g, formatValue(f.min, false), p0.getX(), y, 10, Font.PLAIN, f.scaleColor, 60);
         drawFitted(g, formatValue(f.max, false), p1.getX(), y, 10, Font.PLAIN, f.scaleColor, 60);
      }
   }

   Arc2D arc(double from, double to) {
      return new Arc2D.Double(cx - radius, cy - radius, 2 * radius, 2 * radius, 90 - from,
                              -(to - from), Arc2D.OPEN);
   }

   /** The point on the track radius at the angle (degrees clockwise from 12 o'clock). */
   Point2D point(double angle) {
      double rad = Math.toRadians(angle);
      return new Point2D.Double(cx + radius * Math.sin(rad), cy - radius * Math.cos(rad));
   }

   double start = -90;
   double end = 90;
   double cx = 100;
   double cy = 102;
   double radius = 80;
   double trackWidth = 14;
   boolean ring = false;
   /** The segment count of the segmented arc. */
   int segments = 20;
}
