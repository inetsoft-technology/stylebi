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

/**
 * The modern segmented arc: the semicircle drawn as separate segments, the first ones lit up to
 * the value. A lit segment takes the colour of the range band it is in; with no range colours, or
 * a Value Fill colour, the lit segments share one colour. The Gradient option does not apply,
 * since the segments are discrete, and the end marker is not used.
 */
public class ModernSegmentedVSGauge extends ModernArcVSGauge {
   @Override
   protected void paintFace(Graphics2D g, Face f) {
      final int n = Math.max(2, segments);
      final double gap = 2.2;
      int lit = (int) Math.round(n * f.rate);

      if(f.rate > 0 && lit == 0) {
         lit = 1;
      }

      g.setStroke(new BasicStroke((float) trackWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));

      for(int i = 0; i < n; i++) {
         double a0 = start + (end - start) * i / n + gap / 2;
         double a1 = start + (end - start) * (i + 1) / n - gap / 2;
         double mid = f.min + (f.max - f.min) * (i + 0.5) / n;
         Color band = ModernGaugeStyle.bandColor(ModernGaugeStyle.activeBand(mid, f.ranges),
                                                 f.colors);
         Color c;

         if(i < lit) {
            c = f.explicitColor != null ? f.explicitColor :
               band != null ? band : f.style.accent;
         }
         else {
            // the unlit segments still show the ranges, softly, so the scale reads before the value
            c = band != null && f.explicitColor == null && f.info.isRangeBandVisible() ?
               ModernGaugeStyle.mix(f.style.card, band, 0.28) : f.track;
         }

         g.setColor(c);
         g.draw(arc(a0, a1));
      }

      drawTarget(g, f, start, end);
      drawTexts(g, f);
   }
}
