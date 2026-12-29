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
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;

/**
 * The modern needle arc: the arc family's track and value arc with a slim pointer and hub, a
 * ticked scale inside the track at ladder 2 and above, and the range band outside. The pointer is
 * the indicator, so the end marker is not used.
 */
public class ModernNeedleVSGauge extends ModernArcVSGauge {
   @Override
   protected void paintFace(Graphics2D g, Face f) {
      final double w = trackWidth;
      final double cap = Math.toDegrees((w / 2) / radius);
      final double s = start + cap;
      final double e = end - cap;
      final double angle = s + (e - s) * f.rate;

      if(f.ladder >= 2) {
         if(f.info.isRangeBandVisible()) {
            drawRangeBand(g, f);
         }

         drawTicks(g, f, s, e);
      }

      g.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(f.track);
      g.draw(arc(s, e));

      if((e - s) * f.rate >= 0.5) {
         g.setPaint(f.valuePaint(point(s), point(angle)));
         g.draw(arc(s, angle));
      }

      drawTarget(g, f, s, e);

      // the pointer and its hub
      double rad = Math.toRadians(angle);
      double len = radius - w / 2 - 14;
      g.setColor(f.textColor);
      g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(new Line2D.Double(cx, cy, cx + len * Math.sin(rad), cy - len * Math.cos(rad)));
      g.fill(new Ellipse2D.Double(cx - 7, cy - 7, 14, 14));
      g.setColor(f.style.card);
      g.fill(new Ellipse2D.Double(cx - 3, cy - 3, 6, 6));

      boolean wide = (end - start) > 200;
      double baseline = wide ? cy + 56 : cy + 27;
      int size = f.ladder == 0 ? 24 : 20 + (wide ? 2 : 0);

      if(f.info.isLabelVisible()) {
         drawFitted(g, f.valueText, cx, baseline, size, Font.BOLD, f.textColor, radius * 1.2);
      }

      drawCaption(g, f, cx, baseline + (wide ? 16 : 14), radius * 1.4, false, 11);

      if(f.ladder >= 3) {
         Point2D p0 = point(start);
         Point2D p1 = point(end);
         double y = Math.max(p0.getY(), p1.getY()) + w / 2 + 14;
         drawFitted(g, formatValue(f.min, false), p0.getX(), y, 10, Font.PLAIN, f.scaleColor, 60);
         drawFitted(g, formatValue(f.max, false), p1.getX(), y, 10, Font.PLAIN, f.scaleColor, 60);
      }
   }

   /** Eleven ticks just inside the track; the two ends and the middle are longer. */
   private void drawTicks(Graphics2D g, Face f, double s, double e) {
      g.setColor(f.scaleColor);

      for(int i = 0; i <= 10; i++) {
         double rad = Math.toRadians(s + (e - s) * i / 10);
         double r1 = radius - trackWidth / 2 - 4;
         double r0 = r1 - (i % 5 == 0 ? 7 : 4);
         g.setStroke(new BasicStroke(i % 5 == 0 ? 1.6f : 1f));
         g.draw(new Line2D.Double(cx + r0 * Math.sin(rad), cy - r0 * Math.cos(rad),
                                  cx + r1 * Math.sin(rad), cy - r1 * Math.cos(rad)));
      }
   }
}
