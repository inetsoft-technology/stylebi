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

import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;

/**
 * The modern progress bar: a fully rounded track with a rounded value bar that grows from the
 * minimum, the formatted value at the right, the end marker (the assembly's marker option) and,
 * when there is room, a thin strip under the track that shows the ranges. It replaces the removed
 * thermometer and sliding-scale forms.
 */
public class ModernProgressBarVSGauge extends ModernVSGauge {
   @Override
   protected void paintFace(Graphics2D g, Face f) {
      final double x = 4;
      final double w = designWidth() - 8;
      final boolean small = f.ladder == 0;
      final double h = small ? 10 : 12;
      // with the scale labels under it the bar rides a little higher to make room
      final boolean labelled = f.ladder >= 3 && valueVisible;
      final double y = small ? 22 : labelled ? 20 : 24;

      if(f.info.isLabelVisible()) {
         drawAnchored(g, f.valueText, x + w, small ? 15 : 17, small ? 13 : 14, Font.BOLD,
                      f.textColor, true);
      }

      // the caption shares the row of the value, at the left
      drawCaption(g, f, x, small ? 15 : 17, w * 0.6, true, 12);

      g.setColor(f.track);
      g.fill(new RoundRectangle2D.Double(x, y, w, h, h, h));

      // a minimum-width bar is a dot, so zero reads as zero
      double vw = Math.max(h, w * f.rate);
      g.setPaint(f.valuePaint(new Point2D.Double(x, y), new Point2D.Double(x + vw, y)));
      g.fill(new RoundRectangle2D.Double(x, y, vw, h, h, h));

      drawTarget(g, f, x, y, w, h);

      // at zero the minimum dot already marks the value; a marker would cover it
      if(f.info.isMarkerVisible() && f.rate > 0) {
         drawMarker(g, f, x + vw - h / 2, y + h / 2, h * 1.3);
      }

      if(f.ladder >= 2 && f.info.isRangeBandVisible()) {
         drawRangeStrip(g, f, x, y + h + (labelled ? 3 : 6), w);
      }

      // the minimum and maximum under the two ends of the bar
      if(labelled) {
         double base = y + h + 16;
         drawAnchored(g, formatValue(f.min, false), x, base, 10, Font.PLAIN, f.scaleColor, false);
         drawAnchored(g, formatValue(f.max, false), x + w, base, 10, Font.PLAIN, f.scaleColor,
                      true);
      }
   }

   /** The target line across the track, when a target is defined and inside the scale. */
   private void drawTarget(Graphics2D g, Face f, double x, double y, double w, double h) {
      double target = f.info.getTarget();

      if(!f.info.hasTarget() || !(target >= f.min && target <= f.max)) {
         return;
      }

      double tx = x + w * (target - f.min) / (f.max - f.min);
      Color c = f.info.getTargetColor();
      g.setColor(c != null ? c : f.textColor);
      g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(new Line2D.Double(tx, y - 4, tx, y + h + 4));
   }

   /** The thin strip of range colours under the track. */
   private void drawRangeStrip(Graphics2D g, Face f, double x, double y, double w) {
      double begin = f.min;

      for(int i = 0; i < f.ranges.length; i++) {
         if(Double.isNaN(f.ranges[i]) || f.ranges[i] <= begin) {
            continue;
         }

         double bandEnd = Math.min(f.ranges[i], f.max);
         Color c = ModernGaugeStyle.bandColor(i, f.colors);

         if(c != null) {
            double x0 = x + w * (begin - f.min) / (f.max - f.min) + 1;
            double x1 = x + w * (bandEnd - f.min) / (f.max - f.min) - 1;

            if(x1 > x0) {
               g.setColor(c);
               g.fill(new RoundRectangle2D.Double(x0, y, x1 - x0, 3, 3, 3));
            }
         }

         begin = bandEnd;

         if(begin >= f.max) {
            break;
         }
      }
   }
}
