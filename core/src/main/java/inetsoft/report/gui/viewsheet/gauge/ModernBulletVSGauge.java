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
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * The modern bullet graph: range bands as the background (tints of the accent, darkest first, as a
 * modern table bullet), a thin rounded measure bar, a target tick and, when there is room, an
 * axis. Every range row is honoured, not only the first three. The shared bullet presenter used by
 * table cells is left alone.
 */
public class ModernBulletVSGauge extends ModernVSGauge {
   @Override
   protected void paintFace(Graphics2D g, Face f) {
      final double x = 4;
      final double w = designWidth() - 8;
      final double h = f.ladder >= 2 ? 20 : 26;
      final double y = f.ladder == 0 ? 10 : 18;

      if(f.info.isLabelVisible()) {
         drawAnchored(g, f.valueText, x + w, f.ladder == 0 ? 9 : 13, f.ladder == 0 ? 12 : 13,
                      Font.BOLD, f.textColor, true);
      }

      drawCaption(g, f, x, f.ladder == 0 ? 9 : 13, w * 0.6, true, 12);
      drawBands(g, f, x, y, w, h);

      double vw = Math.max(3, w * f.rate);
      Color barColor = f.explicitColor != null ? f.explicitColor : f.style.bar;
      g.setColor(barColor);
      g.fill(new RoundRectangle2D.Double(x, y + h / 2 - 5, vw, 10, 4, 4));

      double target = f.info.getTarget();

      if(f.info.hasTarget() && target >= f.min && target <= f.max) {
         double tx = x + w * (target - f.min) / (f.max - f.min);
         g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
         Color targetColor = f.info.getTargetColor();
         g.setColor(targetColor != null ? targetColor : barColor);
         g.draw(new Line2D.Double(tx, y + 3, tx, y + h - 3));
      }

      if(f.ladder >= 2) {
         drawAxis(g, f, x, y + h, w);
      }
   }

   /**
    * The background bands: one per range row, in the row's colour softened over the card when it
    * has one, else the modern tint for its position (or the authored band background); the remainder up to the maximum, and a single
    * band when there are no ranges, use the lightest tint.
    */
   private void drawBands(Graphics2D g, Face f, double x, double y, double w, double h) {
      // an authored band background replaces the face's tints for bands without a colour
      Color bandBg = f.info.getBandColor();
      Color[] tints = bandBg != null ? new Color[] { bandBg } : f.style.bands;
      double begin = f.min;
      int drawn = 0;

      for(int i = 0; i < f.ranges.length && begin < f.max; i++) {
         if(Double.isNaN(f.ranges[i]) || f.ranges[i] <= begin) {
            continue;
         }

         double bandEnd = Math.min(f.ranges[i], f.max);
         Color own = ModernGaugeStyle.bandColor(i, f.colors);
         Color c = own != null ? ModernGaugeStyle.mix(f.style.card, own, 0.35) :
            tints[Math.min(drawn, tints.length - 1)];
         fillBand(g, f, c, x, y, w, h, begin, bandEnd);
         begin = bandEnd;
         drawn++;
      }

      if(begin < f.max) {
         fillBand(g, f, tints[tints.length - 1], x, y, w, h, begin, f.max);
      }
   }

   private void fillBand(Graphics2D g, Face f, Color c, double x, double y, double w, double h,
                         double from, double to)
   {
      double x0 = x + w * (from - f.min) / (f.max - f.min);
      double x1 = x + w * (to - f.min) / (f.max - f.min);
      g.setColor(c);
      g.fill(new Rectangle2D.Double(x0, y, x1 - x0, h));
   }

   private void drawAxis(Graphics2D g, Face f, double x, double y, double w) {
      g.setStroke(new BasicStroke(1f));

      for(int i = 0; i <= 4; i++) {
         double tx = x + w * i / 4;
         g.setColor(f.scaleColor);
         g.draw(new Line2D.Double(tx, y + 2, tx, y + 5));
         String label = formatValue(f.min + (f.max - f.min) * i / 4, false);
         double base = y + 15;

         // the end labels hang inward so they are not clipped by the panel edge
         if(i == 0) {
            drawAnchored(g, label, x, base, 10, Font.PLAIN, f.scaleColor, false);
         }
         else if(i == 4) {
            drawAnchored(g, label, x + w, base, 10, Font.PLAIN, f.scaleColor, true);
         }
         else {
            drawFitted(g, label, tx, base, 10, Font.PLAIN, f.scaleColor, w / 4 - 6);
         }
      }
   }
}
