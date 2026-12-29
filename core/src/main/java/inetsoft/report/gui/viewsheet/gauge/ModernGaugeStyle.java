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

import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.*;

import java.awt.Color;

/**
 * The colours and colour rules shared by the modern gauge faces. The colours come from the modern
 * visualization defaults the product already uses for tables, bullets and charts
 * ({@link VSChartPaletteDefaults}, {@link VSObjectChromeDefaults}), so a modern gauge matches the
 * objects around it. A modern face is modern by choice of face, so the palette is always the modern
 * one; only light or dark follows the assembly's own {@link VizContext}.
 */
final class ModernGaugeStyle {
   /** Whether the assembly renders on a dark surface. */
   final boolean dark;
   /** The first palette colour, the default value colour. */
   final Color accent;
   /** The text colour. */
   final Color ink;
   /** The secondary text colour (scale labels). */
   final Color ink2;
   /** The card colour, used for the pointer dot fill. */
   final Color card;
   /** The unfilled track colour: the ink at low alpha. */
   final Color track;
   /** The measure bar and target colour, as on a modern table bullet. */
   final Color bar;
   /** The default range bands of a bullet, four steps darkest first. */
   final Color[] bands;

   private ModernGaugeStyle(boolean dark, Color accent, Color ink, Color card, Color bar,
                            Color[] bands)
   {
      this.dark = dark;
      this.accent = accent;
      this.ink = ink;
      this.card = card;
      this.bar = bar;
      this.bands = bands;
      this.ink2 = mix(ink, card, 0.45);
      this.track = alpha(ink, dark ? 0.14 : 0.12);
   }

   /**
    * Resolve the style of an assembly. Never null; a null info resolves as light.
    */
   static ModernGaugeStyle of(VSAssemblyInfo info) {
      boolean dark = VizContext.of(info).dark;
      // the modern palette context: the gauge is modern by choice of face, whatever the mark
      VizContext pc = VizContext.of(dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT);
      Color accent = VSChartPaletteDefaults.activePalette(pc)[0];
      Color ink = VSObjectChromeDefaults.inkColor(pc);
      Color card = VSObjectChromeDefaults.cardBackground(pc);
      Color bar = VSObjectChromeDefaults.bulletBarColor(pc);
      Color[] bands = VSObjectChromeDefaults.bulletBandColors(pc);
      return new ModernGaugeStyle(dark, accent, ink, card, bar, bands);
   }

   /**
    * The colour of a range row, or null when the row has none.
    * @param colors the band colours, null entries for rows without a colour.
    */
   static Color bandColor(int band, Color[] colors) {
      return colors != null && band >= 0 && band < colors.length ? colors[band] : null;
   }

   /**
    * The index of the band that contains the value: the first row whose upper bound is not below
    * the value; a value above every bound belongs to the last row that has a bound. -1 when no row
    * has a bound.
    */
   static int activeBand(double value, double[] ranges) {
      int last = -1;

      if(ranges == null) {
         return -1;
      }

      for(int i = 0; i < ranges.length; i++) {
         if(Double.isNaN(ranges[i])) {
            continue;
         }

         last = i;

         if(value <= ranges[i]) {
            return i;
         }
      }

      return last;
   }

   /**
    * The colour of the value mark. Precedence: an explicit value fill colour, then the colour of
    * the band the value is in, then the fallback (the accent).
    */
   static Color resolveValueColor(Color explicit, double value, double[] ranges, Color[] colors,
                                  Color fallback)
   {
      if(explicit != null) {
         return explicit;
      }

      Color band = bandColor(activeBand(value, ranges), colors);
      return band != null ? band : fallback;
   }

   /**
    * The gradient stops of the value mark, from the start of the scale to the value. With ranges
    * the stops are the band colours at the start, the middle and the end, so the mark ends on the
    * active band colour; without ranges the stops run from a light tint of the base colour to the
    * base colour. Returns two or three colours; the last is always the end colour.
    */
   Color[] gradientStops(Color explicit, double min, double value, double[] ranges, Color[] colors,
                         Color fallback)
   {
      Color end = resolveValueColor(explicit, value, ranges, colors, fallback);

      // a default gauge has range rows but no range colours; only coloured bands make a ramp
      if(explicit == null && bandColor(activeBand(value, ranges), colors) != null) {
         Color start = resolveValueColor(null, min, ranges, colors, fallback);
         Color mid = resolveValueColor(null, (min + value) / 2, ranges, colors, fallback);
         return new Color[] { start, mid, end };
      }

      return new Color[] { mix(end, card, 0.5), end };
   }

   /**
    * The text colour an author set, through the Format pane or a format.css rule, or null when only
    * the face default applies (the modern faces then use the palette ink).
    */
   static Color authoredForeground(VSCompositeFormat fmt) {
      if(fmt != null && (fmt.getUserDefinedFormat().isForegroundValueDefined() ||
         fmt.getCSSFormat().isForegroundValueDefined()))
      {
         return fmt.getForeground();
      }

      return null;
   }

   /** Blend {@code a} toward {@code b}: t = 0 gives a, t = 1 gives b. */
   static Color mix(Color a, Color b, double t) {
      return new Color(
         (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
         (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
         (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
   }

   /** The colour with the given alpha (0 to 1). */
   static Color alpha(Color c, double a) {
      return new Color(c.getRed(), c.getGreen(), c.getBlue(),
                       (int) Math.round(Math.max(0, Math.min(1, a)) * 255));
   }
}
