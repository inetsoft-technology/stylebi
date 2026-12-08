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
package inetsoft.report.internal.j2d;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.font.TextAttribute;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Bug #82612: undisplayable characters are drawn in the logical Dialog font. */
@Tag("core")
class GlyphFallbackTest {
   // stands in for a font that has no glyph for the geometric shapes block
   private static boolean noShapes(int cp) {
      return cp < 0x25A0 || cp > 0x25FF;
   }

   @Test
   void splitsRunsOfMissingCodePoints() {
      List<int[]> runs = GlyphFallback.missingRuns("UP \u25B2 DOWN \u25BC", GlyphFallbackTest::noShapes);
      assertEquals(2, runs.size());
      assertArrayEquals(new int[] { 3, 4 }, runs.get(0));
      assertArrayEquals(new int[] { 10, 11 }, runs.get(1));
   }

   @Test
   void adjacentMissingCharactersFormOneRunAndTrailingRunIsClosed() {
      List<int[]> runs = GlyphFallback.missingRuns("a\u25B2\u25BCb\u25B2", GlyphFallbackTest::noShapes);
      assertEquals(2, runs.size());
      assertArrayEquals(new int[] { 1, 3 }, runs.get(0));
      assertArrayEquals(new int[] { 4, 5 }, runs.get(1));
   }

   @Test
   void fullyDisplayableTextHasNoRuns() {
      assertTrue(GlyphFallback.missingRuns("Quantity 1,234", GlyphFallbackTest::noShapes).isEmpty());
   }

   @Test
   void missingRunsUseTheDialogFontAtTheSameStyleAndSize() {
      Font font = new Font("Serif", Font.BOLD, 28);
      AttributedString text = GlyphFallback.attributed("UP \u25B2", font, GlyphFallbackTest::noShapes);
      AttributedCharacterIterator it = text.getIterator();

      it.setIndex(0);
      assertEquals(font, it.getAttribute(TextAttribute.FONT));

      it.setIndex(3);
      Font used = (Font) it.getAttribute(TextAttribute.FONT);
      assertEquals(Font.DIALOG, used.getFamily());
      assertEquals(Font.BOLD, used.getStyle());
      assertEquals(28, used.getSize());
   }

   @Test
   void plainStringIsDrawnWhenTheGraphicsCannotDrawAttributedText() {
      Graphics2D g = mock(Graphics2D.class);
      // no installed font displays this unassigned code point
      String text = "a";
      Font font = new Font("Serif", Font.PLAIN, 12) {
         @Override
         public int canDisplayUpTo(String str) {
            return 1;
         }

         @Override
         public boolean canDisplay(int cp) {
            return cp < 0x80;
         }
      };
      when(g.getFont()).thenReturn(font);
      doThrow(new RuntimeException("not supported"))
         .when(g).drawString(any(AttributedCharacterIterator.class), anyFloat(), anyFloat());

      assertDoesNotThrow(() -> GlyphFallback.drawString(g, text, 1f, 2f));
      verify(g).drawString(eq(text), eq(1f), eq(2f));
   }

   @Test
   void gop2DDrawsUndisplayableTextOnARealGraphics() {
      BufferedImage img = new BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.setFont(new Font("Serif", Font.PLAIN, 14));
         assertDoesNotThrow(() -> new Gop2D().drawString(g, "a", 2f, 20f));
      }
      finally {
         g.dispose();
      }
   }
}
