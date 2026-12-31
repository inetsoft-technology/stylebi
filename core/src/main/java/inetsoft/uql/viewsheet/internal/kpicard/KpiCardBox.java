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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.PageMarkCheck;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;

import java.awt.*;
import java.util.*;

/**
 * The geometry and colours of a drawn card, in pixels from the card's top left.
 *
 * @param size          the size of the card.
 * @param border        the border widths.
 * @param corner        the corner radius of the card.
 * @param innerCorner   the corner radius inside the border, which cuts the stripes.
 * @param inner         the box inside the border.
 * @param stripes       the stripes by side, unclipped; they overlap in the corners.
 * @param stripeColor   the opaque accent.
 * @param contentInsets the space from the card's edges to the content: border, stripe, padding.
 * @param content       the content box.
 * @param fill          the one colour of the whole box, alpha included, or null for none.
 */
public record KpiCardBox(Dimension size, Insets border, int corner, int innerCorner,
                         Rectangle inner, Map<Side, Rectangle> stripes, Color stripeColor,
                         Insets contentInsets, Rectangle content, Color fill)
{
   /**
    * Lays out a card.
    * @param card    the card's settings.
    * @param size    the size the card is drawn at.
    * @param format  the format of the object, which has the border, the corner and the background.
    * @param padding the object's padding, or null for none.
    * @param accent  the opaque accent of the look.
    * @param dark    true for the dark look.
    */
   public static KpiCardBox of(KpiCard card, Dimension size, VSCompositeFormat format,
                               Insets padding, Color accent, boolean dark)
   {
      Insets border = VSCSSUtil.getBorderWidths(format);
      Insets pad = padding == null ? new Insets(0, 0, 0, 0) : padding;
      int corner = format.getRoundCorner();
      int widest = Math.max(Math.max(border.top, border.bottom),
                            Math.max(border.left, border.right));
      Rectangle inner = inside(size, border);
      Map<Side, Rectangle> stripes = new EnumMap<>(Side.class);
      Set<Side> sides = card.getStripes();
      int width = card.getStripeWidth();

      if(inner.width > 0 && inner.height > 0) {
         for(Side side : sides) {
            stripes.put(side, stripe(side, inner, width));
         }
      }

      Insets insets = new Insets(
         border.top + pad.top + (sides.contains(Side.TOP) ? width : 0),
         border.left + pad.left + (sides.contains(Side.LEFT) ? width : 0),
         border.bottom + pad.bottom + (sides.contains(Side.BOTTOM) ? width : 0),
         border.right + pad.right + (sides.contains(Side.RIGHT) ? width : 0));
      Color background = format.getBackground();

      return new KpiCardBox(
         size, border, corner, Math.max(0, corner - widest), inner,
         Collections.unmodifiableMap(stripes), accent, insets, inside(size, insets),
         card.isTinted() ? tint(accent, dark ? DARK_TINT : LIGHT_TINT, background) : background);
   }

   /**
    * Get the colour nearest to an ink that small text can be read in.
    * @param background the opaque colour behind the text.
    * @return the ink itself if it can be read, else the ink mixed with black or white.
    */
   public static Color readable(Color ink, Color background) {
      Color end = PageMarkCheck.isDark(background) ? Color.WHITE : Color.BLACK;

      for(int percent = 0; percent < 100; percent++) {
         Color shown = VSObjectChromeDefaults.flattenOver(
            new Color(end.getRed(), end.getGreen(), end.getBlue(), percent * 255 / 100), ink);

         if(PageMarkCheck.contrast(shown, background) >= READABLE) {
            return shown;
         }
      }

      return end;
   }

   private static Rectangle inside(Dimension size, Insets insets) {
      return new Rectangle(insets.left, insets.top,
                           Math.max(0, size.width - insets.left - insets.right),
                           Math.max(0, size.height - insets.top - insets.bottom));
   }

   private static Rectangle stripe(Side side, Rectangle inner, int width) {
      int w = Math.min(width, inner.width);
      int h = Math.min(width, inner.height);

      return switch(side) {
         case TOP -> new Rectangle(inner.x, inner.y, inner.width, h);
         case LEFT -> new Rectangle(inner.x, inner.y, w, inner.height);
         case BOTTOM -> new Rectangle(inner.x, inner.y + inner.height - h, inner.width, h);
         case RIGHT -> new Rectangle(inner.x + inner.width - w, inner.y, w, inner.height);
      };
   }

   // the accent at a strength, source-over on the background, as one colour
   private static Color tint(Color accent, double strength, Color background) {
      double under = background == null ? 0 : background.getAlpha() / 255d * (1 - strength);
      double alpha = strength + under;
      Color base = background == null ? accent : background;

      return new Color(mix(accent.getRed(), base.getRed(), strength, under),
                       mix(accent.getGreen(), base.getGreen(), strength, under),
                       mix(accent.getBlue(), base.getBlue(), strength, under),
                       (int) Math.round(alpha * 255));
   }

   private static int mix(int over, int base, double strength, double under) {
      return (int) Math.round((over * strength + base * under) / (strength + under));
   }

   private static final double LIGHT_TINT = 0.12;
   private static final double DARK_TINT = 0.18;
   // 4.5 with a margin, as a browser rounds a translucent fill in its own way
   private static final double READABLE = 4.6;
}
