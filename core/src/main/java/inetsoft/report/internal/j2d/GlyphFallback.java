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
package inetsoft.report.internal.j2d;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * Draws text that contains characters the font has no glyph for (Bug #82612). Java2D never
 * substitutes glyphs for a physical font, so such a character comes out as the missing-glyph box
 * even when another installed font has it; only a logical font (Dialog) falls back through the
 * platform's font configuration. The characters the font cannot display are therefore drawn in
 * the logical Dialog font of the same style and size, and everything else keeps the original font.
 *
 * <p>Text width is still measured with the original font, so a fallback glyph of a different
 * width can overlap or leave a small gap. At least one installed font must contain the glyphs
 * for the platform's Dialog fallback to find.</p>
 */
public final class GlyphFallback {
   private GlyphFallback() {
   }

   /**
    * Draws {@code str}; text the font can fully display takes the plain {@code drawString} path. If
    * the graphics cannot draw attributed text, the plain string is drawn instead.
    */
   static void drawString(Graphics2D g, String str, float x, float y) {
      Font font = g.getFont();

      if(str == null || str.isEmpty() || font == null || font.canDisplayUpTo(str) == -1) {
         g.drawString(str, x, y);
         return;
      }

      try {
         g.drawString(attributed(str, font, font::canDisplay).getIterator(), x, y);
      }
      catch(RuntimeException ex) {
         // some Graphics2D implementations (e.g. the PDF printers) do not support drawing an
         // AttributedCharacterIterator; a degraded glyph box is better than a failed export
         g.drawString(str, x, y);
      }
   }

   /**
    * The outline of {@code str} with the characters {@code font} cannot display taken from the
    * logical fallback font, for text drawn as shapes (rotated text). The text must not be empty and
    * must contain a character the font cannot display; the caller keeps the plain glyph vector
    * for anything else.
    */
   public static Shape outline(String str, Font font, FontRenderContext frc) {
      AttributedString text = attributed(str, font, font::canDisplay);
      return new TextLayout(text.getIterator(), frc).getOutline(null);
   }

   /**
    * The advance width of {@code str} as drawn with the fallback applied, so the measured width
    * matches the width {@link #drawString} and {@link #outline} produce. The text must not be
    * empty.
    */
   public static float advance(String str, Font font, FontRenderContext frc) {
      return new TextLayout(attributed(str, font, font::canDisplay).getIterator(), frc)
         .getAdvance();
   }

   /** The text with the undisplayable runs set in the logical fallback font. */
   static AttributedString attributed(String str, Font font, IntPredicate canDisplay) {
      AttributedString result = new AttributedString(str);
      result.addAttribute(TextAttribute.FONT, font);
      Font fallback = new Font(Font.DIALOG, font.getStyle(), font.getSize());

      for(int[] run : missingRuns(str, canDisplay)) {
         result.addAttribute(TextAttribute.FONT, fallback, run[0], run[1]);
      }

      return result;
   }

   /** The {@code [start, end)} char ranges of the code points {@code canDisplay} rejects. */
   static List<int[]> missingRuns(String str, IntPredicate canDisplay) {
      List<int[]> runs = new ArrayList<>();
      int start = -1;
      int i = 0;

      while(i < str.length()) {
         int cp = str.codePointAt(i);
         int next = i + Character.charCount(cp);
         boolean missing = !canDisplay.test(cp);

         if(missing && start < 0) {
            start = i;
         }
         else if(!missing && start >= 0) {
            runs.add(new int[] { start, i });
            start = -1;
         }

         i = next;
      }

      if(start >= 0) {
         runs.add(new int[] { start, str.length() });
      }

      return runs;
   }
}
