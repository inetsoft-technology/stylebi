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
package inetsoft.report.painter;

import inetsoft.report.internal.j2d.GlyphFallback;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.Invocation;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

/**
 * Bug #84195: the board recap and insights are drawn as glyph outlines of one font, so Han and
 * emoji the font has no glyph for came out as the missing-glyph box (glyph code 0). They must be
 * drawn from the fallback font, and the line breaks must be measured with the same fonts.
 */
@Tag("core")
class MarkdownPresenterFallbackTest {
   private static final int HAN = 0x770B;
   private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

   @Test
   void uncoveredCharactersAreNotDrawnAsMissingGlyphBoxes() {
      Font font = fontLackingHan();
      assumeTrue(font != null, "no installed font lacks Han while Dialog has it");

      MarkdownPresenter presenter = presenter(font);
      List<GlyphVector> drawn = paint(presenter, "Board 看板验证 ok", 400);

      assertFalse(drawn.isEmpty());

      for(GlyphVector gv : drawn) {
         for(int i = 0; i < gv.getNumGlyphs(); i++) {
            assertNotEquals(0, gv.getGlyphCode(i), "a missing-glyph box was drawn");
         }
      }
   }

   @Test
   void mixedTextIsDrawnAsContiguousRuns() {
      Font font = fontLackingHan();
      assumeTrue(font != null, "no installed font lacks Han while Dialog has it");

      MarkdownPresenter presenter = presenter(font);
      Graphics2D g = mock(Graphics2D.class);
      presenter.paint(g, "ab看板cd", 10, 0, 400, 100);

      List<Invocation> calls = glyphVectorCalls(g);
      assertEquals(3, calls.size(), "covered, uncovered and covered run");

      float expected = 10;

      for(int i = 0; i < calls.size(); i++) {
         assertEquals(expected, (float) calls.get(i).getArgument(1), 0.01,
                      "run " + i + " starts where the previous ended");
         GlyphVector v = calls.get(i).getArgument(0);
         expected += (float) v.getGlyphPosition(v.getNumGlyphs()).getX();
      }
   }

   @Test
   void lineBreaksAreMeasuredWithTheFallbackFont() {
      Font font = fontLackingHan();
      assumeTrue(font != null, "no installed font lacks Han while Dialog has it");

      MarkdownPresenter presenter = presenter(font);
      String word = "看板看板";
      String text = word + " " + word + " " + word;
      int oneLine = presenter.getPreferredSize("abc", 2000).height;

      float notdef = (float) font.createGlyphVector(FRC, text).getGlyphPosition(
         font.createGlyphVector(FRC, text).getNumGlyphs()).getX();
      float fallback = GlyphFallback.advance(text, font, FRC);
      assumeTrue(fallback > notdef + 20, "the fallback is not wider than the missing-glyph box");

      // fits on one line when measured with the missing-glyph box, not with the glyphs drawn
      int width = (int) ((notdef + fallback) / 2) + 1;
      assertTrue(presenter.getPreferredSize(text, width).height >= 2 * oneLine,
                 "measured with the font that draws the text, it needs more than one line");
   }

   private static MarkdownPresenter presenter(Font font) {
      MarkdownPresenter presenter = new MarkdownPresenter();
      presenter.setFont(font);
      return presenter;
   }

   private static List<GlyphVector> paint(MarkdownPresenter presenter, String md, int width) {
      Graphics2D g = mock(Graphics2D.class);
      presenter.paint(g, md, 0, 0, width, 100);
      return glyphVectorCalls(g).stream().map(c -> (GlyphVector) c.getArgument(0)).toList();
   }

   private static List<Invocation> glyphVectorCalls(Graphics2D g) {
      return mockingDetails(g).getInvocations().stream()
         .filter(c -> c.getMethod().getName().equals("drawGlyphVector"))
         .toList();
   }

   /** An installed font without Han, while the logical Dialog font has it. */
   private static Font fontLackingHan() {
      if(!new Font(Font.DIALOG, Font.PLAIN, 12).canDisplay(HAN)) {
         return null;
      }

      for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment()
         .getAvailableFontFamilyNames())
      {
         Font candidate = new Font(family, Font.PLAIN, 12);

         if(candidate.canDisplay('a') && !candidate.canDisplay(HAN)) {
            return candidate;
         }
      }

      return null;
   }
}
