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
import java.awt.font.TextAttribute;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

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
}
