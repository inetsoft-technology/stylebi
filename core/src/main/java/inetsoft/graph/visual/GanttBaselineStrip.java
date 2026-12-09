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

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/**
 * The size, fit and color rules of a Gantt baseline strip: the thin bar a Gantt bar paints in
 * the free space under it, spanning the row's Baseline Start and End.
 */
public final class GanttBaselineStrip {
   private GanttBaselineStrip() {
   }

   /**
    * The strip's height as a share of the bar's height.
    */
   public static final double HEIGHT_RATIO = 0.30;
   /**
    * The thinnest a strip draws, in screen pixels.
    */
   public static final double MIN_PX = 3;
   /**
    * The thickest a strip draws, in screen pixels.
    */
   public static final double MAX_PX = 8;
   /**
    * The gap between the bar's bottom edge and the strip, in screen pixels.
    */
   public static final double GAP_PX = 2;
   /**
    * The shortest a strip draws along the time axis (a zero-length baseline), in screen
    * pixels.
    */
   public static final double MIN_LENGTH_PX = 2;
   /**
    * The strip color when none is set: a mid gray that reads on light and dark themes.
    */
   public static final Color DEFAULT_COLOR = new Color(0x99, 0x99, 0x99);

   /**
    * The strip's height for a bar this thick: HEIGHT_RATIO of it, clamped to MIN_PX..MAX_PX.
    * @param barPx the bar's thickness in screen pixels.
    */
   public static double stripHeight(double barPx) {
      return Math.min(MAX_PX, Math.max(MIN_PX, HEIGHT_RATIO * barPx));
   }

   /**
    * The strip's height for a bar centred in its lane, or 0 (hidden) when the gap and the strip
    * do not fit in the free space below the bar.
    * @param barPx the bar's thickness in screen pixels.
    * @param lanePx the lane's thickness in screen pixels.
    */
   public static double fit(double barPx, double lanePx) {
      double height = stripHeight(barPx);
      return GAP_PX + height > (lanePx - barPx) / 2 ? 0 : height;
   }

   /**
    * The strip's color.
    * @param fixed the set color, null for DEFAULT_COLOR.
    * @param followsBar true to take the bar's color, muted.
    * @param barColor the bar's color, null for a row with no bar (which uses the fixed color).
    */
   public static Color color(Color fixed, boolean followsBar, Color barColor) {
      if(!followsBar || barColor == null) {
         return fixed != null ? fixed : DEFAULT_COLOR;
      }

      return BarVO.progressTint(barColor);
   }

   /**
    * The strip's shape: the rectangle with its corners rounded by the bar's corner radius,
    * capped by half the strip's short side.
    * @param strip the strip's rectangle.
    * @param barRadius the bar's corner radius in screen pixels, 0 for square corners.
    */
   public static Shape shape(Rectangle2D strip, double barRadius) {
      double radius = Math.min(barRadius, Math.min(strip.getWidth(), strip.getHeight()) / 2);

      if(radius <= 0) {
         return strip;
      }

      return new RoundRectangle2D.Double(strip.getX(), strip.getY(), strip.getWidth(),
                                         strip.getHeight(), radius * 2, radius * 2);
   }
}
