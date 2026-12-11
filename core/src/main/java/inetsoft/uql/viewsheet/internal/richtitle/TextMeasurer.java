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

import inetsoft.report.internal.Common;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;

/**
 * Measures text for the rich title layout.
 */
public interface TextMeasurer {
   float width(String text, Font font);

   float height(Font font);

   float ascent(Font font);

   /**
    * @return the height of a capital letter above the baseline.
    */
   float capHeight(Font font);

   /**
    * @return the measurer backed by {@link Common}.
    */
   static TextMeasurer common() {
      return new TextMeasurer() {
         @Override
         public float width(String text, Font font) {
            return Common.stringWidth(text, font);
         }

         @Override
         public float height(Font font) {
            return Common.getHeight(font);
         }

         @Override
         public float ascent(Font font) {
            return Common.getAscent(font);
         }

         @Override
         public float capHeight(Font font) {
            GlyphVector glyphs = font.createGlyphVector(
               new FontRenderContext(null, true, true), "H");
            float cap = (float) glyphs.getVisualBounds().getHeight();
            return cap > 0 ? cap : font.getSize2D() * 0.7f;
         }
      };
   }
}
