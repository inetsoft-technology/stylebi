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

import inetsoft.report.StyleFont;
import inetsoft.report.internal.Common;
import inetsoft.util.CoreTool;
import inetsoft.graph.internal.DefaultImpl;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.font.TextAttribute;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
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

   /** Bug #84195: the text split into the runs drawn in the font and in the fallback font. */
   @Test
   void runsKeepTheTextInOrderAndMarkTheFallbackRuns() {
      Font font = new Font("Serif", Font.PLAIN, 12);
      Font fallback = font.deriveFont(24f);
      List<GlyphFallback.Run> runs =
         GlyphFallback.runs("UP ▲▼ DOWN", font, fallback, GlyphFallbackTest::noShapes);

      assertEquals(3, runs.size());
      assertEquals("UP ", runs.get(0).text());
      assertFalse(runs.get(0).fallback());
      assertSame(font, runs.get(0).font());
      assertEquals("▲▼", runs.get(1).text());
      assertTrue(runs.get(1).fallback());
      assertSame(fallback, runs.get(1).font());
      assertEquals(" DOWN", runs.get(2).text());
      assertFalse(runs.get(2).fallback());
   }

   @Test
   void aRunStartingOrEndingTheTextHasNoEmptyNeighbour() {
      Font font = new Font("Serif", Font.PLAIN, 12);
      List<GlyphFallback.Run> runs =
         GlyphFallback.runs("▲a▼", font, font, GlyphFallbackTest::noShapes);

      assertEquals(List.of("▲", "a", "▼"),
                   runs.stream().map(GlyphFallback.Run::text).toList());
   }

   @Test
   void runWidthIsTheSumOfTheRunsInTheirOwnFonts() {
      FontRenderContext frc = new FontRenderContext(null, false, true);
      Font font = new Font("Serif", Font.PLAIN, 12);
      Font big = font.deriveFont(36f);
      List<GlyphFallback.Run> runs = GlyphFallback.runs("aWb", font, big, cp -> cp != 'W');

      float expected = advanceOf("a", font, frc) + advanceOf("W", big, frc) + advanceOf("b", font, frc);

      assertEquals(expected, GlyphFallback.advance(runs, frc), 0.001);
      // measured with the font alone, the fallback run would be narrower
      assertTrue(GlyphFallback.advance(runs, frc) > advanceOf("aWb", font, frc) + 5);
   }

   @Test
   void needsFallbackOnlyForTextTheFontCannotDisplay() {
      Font font = new Font("Serif", Font.PLAIN, 12) {
         @Override
         public int canDisplayUpTo(String str) {
            return str.indexOf('W');
         }

         @Override
         public boolean canDisplay(int cp) {
            return cp != 'W';
         }
      };

      assertTrue(GlyphFallback.needsFallback("aWb", font));
      assertFalse(GlyphFallback.needsFallback("abc", font));
      assertFalse(GlyphFallback.needsFallback("", font));
      assertFalse(GlyphFallback.needsFallback(null, font));
   }

   private static float advanceOf(String text, Font font, FontRenderContext frc) {
      java.awt.font.GlyphVector gv = font.createGlyphVector(frc, text);
      return (float) gv.getGlyphPosition(gv.getNumGlyphs()).getX();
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

   /** Bug #83575: rotated text is drawn as shapes and must not turn a missing glyph into a box. */
   @Test
   void rotatedTextFallsBackForGlyphsTheFontLacks() {
      Font font = null;

      for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment()
         .getAvailableFontFamilyNames())
      {
         Font candidate = new Font(family, Font.PLAIN, 28);

         if(candidate.canDisplay('A') && !candidate.canDisplay(0x25B2)) {
            font = candidate;
            break;
         }
      }

      // the Dialog fallback needs an installed font that has the triangle
      assumeTrue(font != null, "no installed font lacking U+25B2");
      assumeTrue(new Font(Font.DIALOG, Font.PLAIN, 28).canDisplay(0x25B2),
                 "no installed font has U+25B2");

      FontRenderContext frc = new FontRenderContext(new AffineTransform(), false, true);
      String text = "▲";
      Rectangle2D box = font.createGlyphVector(frc, text).getOutline().getBounds2D();
      Rectangle2D drawn = GlyphFallback.outline(text, font, frc).getBounds2D();

      assertFalse(drawn.isEmpty());
      // the plain glyph vector yields the font's missing-glyph box; the fallback must differ from it
      assertTrue(Math.abs(drawn.getHeight() - box.getHeight()) > 0.01
                    || Math.abs(drawn.getWidth() - box.getWidth()) > 0.01,
                 "fallback outline is the same as the missing-glyph box");

      // CoreTool.drawGlyph (the rotated-text path) must draw the fallback, not the box
      BufferedImage viaDrawGlyph = render(font, text, true);
      BufferedImage boxOnly = render(font, text, false);
      boolean differs = false;

      for(int y = 0; y < viaDrawGlyph.getHeight() && !differs; y++) {
         for(int x = 0; x < viaDrawGlyph.getWidth(); x++) {
            if(viaDrawGlyph.getRGB(x, y) != boxOnly.getRGB(x, y)) {
               differs = true;
               break;
            }
         }
      }

      assertTrue(differs, "CoreTool.drawGlyph drew the missing-glyph box");
   }

   private static BufferedImage render(Font font, String text, boolean viaDrawGlyph) {
      BufferedImage img = new BufferedImage(60, 50, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.setFont(font);
         g.setColor(Color.BLACK);

         if(viaDrawGlyph) {
            CoreTool.drawGlyph(g, text, 5, 35);
         }
         else {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(5, 35);
            Shape box = font.createGlyphVector(g.getFontRenderContext(), text).getOutline();
            g.setStroke(new BasicStroke(0.1f));
            g.fill(box);
            g.setColor(g.getColor().brighter().brighter());
            g.draw(box);
         }
      }
      finally {
         g.dispose();
      }

      return img;
   }

   /** Bug #83575: the measured width must cover what is drawn, or rotated labels are clipped. */
   @Test
   void measuredWidthCoversTheFallbackGlyphsThatAreDrawn() {
      Font font = fontLackingTriangle();
      assumeTrue(font != null, "no installed font lacking U+25B2");
      assumeTrue(new Font(Font.DIALOG, Font.PLAIN, 28).canDisplay(0x25B2),
                 "no installed font has U+25B2");

      String text = "▲ 84 pts";
      BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         // the width the chart labels (and so the rotated label's clip region) are sized by
         double measured = new DefaultImpl().stringWidth(text, font);
         FontRenderContext frc = new FontRenderContext(new AffineTransform(), false, true);
         double drawn = GlyphFallback.outline(text, font, frc).getBounds2D().getMaxX();

         assertTrue(measured >= drawn - 0.5,
                    "measured " + measured + " is narrower than the drawn " + drawn);
         // text the font can display keeps the font metrics width
         assertEquals(new DefaultImpl().getFontMetrics(font).stringWidth("pts"),
                      new DefaultImpl().stringWidth("pts", font), 0.01);
      }
      finally {
         g.dispose();
      }
   }

   // an unassigned code point and a supplementary noncharacter, which no installed font should have
   private static final int UNASSIGNED = 0x0378;
   private static final int SUPPLEMENTARY = 0x10FFFF;
   private static final String UNDRAWABLE =
      Character.toString(UNASSIGNED) + Character.toString(SUPPLEMENTARY);

   /** Bug #83569: the code points that come out as boxes can be collected while drawing. */
   @Test
   void collectsWhatNeitherTheFontNorTheFallbackCanDisplay() throws Exception {
      assumeNoFontHasTheSamples();
      Font font = new Font("Serif", Font.PLAIN, 12);
      Set<Integer> missing = new TreeSet<>();

      // ASCII, a line break and a direction mark are not boxes
      GlyphFallback.collectMissing(missing, () -> {
         GlyphFallback.report("a\n\u200E\t" + UNDRAWABLE, font);
         return null;
      });

      assertEquals(Set.of(UNASSIGNED, SUPPLEMENTARY), missing);
   }

   // two variation selectors, which no paint path but glyph vectors boxes
   private static final String SELECTORS =
      Character.toString(0xFE0F) + Character.toString(0xE0100);
   // boxed by Swing text and glyph vectors, not by a text layout; no font has it (unassigned)
   private static final int UNASSIGNED_IGNORABLE = 0x2065;

   @Test
   void invisibleCharactersATextLayoutPaintsNothingForAreNotReported() throws Exception {
      assumeNoFontHasTheSamples();
      Font font = new Font("Serif", Font.PLAIN, 12);
      String text = "a" + SELECTORS + Character.toString(0xFEFF) +
         Character.toString(UNASSIGNED_IGNORABLE) + UNDRAWABLE;
      BufferedImage img = new BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      Set<Integer> drawn = new TreeSet<>();
      Set<Integer> outlined = new TreeSet<>();

      try {
         g.setFont(font);
         GlyphFallback.collectMissing(drawn, () -> {
            GlyphFallback.drawString(g, text, 1f, 20f);
            return null;
         });
         GlyphFallback.collectMissing(outlined, () ->
            GlyphFallback.outline(text, font, new FontRenderContext(null, false, true)));
      }
      finally {
         g.dispose();
      }

      assertEquals(Set.of(UNASSIGNED, SUPPLEMENTARY), drawn);
      assertEquals(Set.of(UNASSIGNED, SUPPLEMENTARY), outlined);
   }

   @Test
   void swingTextKeepsTheIgnorableCharactersItBoxes() throws Exception {
      assumeNoFontHasTheSamples();
      Font font = new Font("Serif", Font.PLAIN, 12);
      assumeTrue(!font.canDisplay(UNASSIGNED_IGNORABLE));
      Set<Integer> missing = new TreeSet<>();

      GlyphFallback.collectMissing(missing, () -> {
         GlyphFallback.reportSwingText(
            SELECTORS + Character.toString(UNASSIGNED_IGNORABLE), font, false);
         return null;
      });

      assertEquals(Set.of(UNASSIGNED_IGNORABLE), missing);
   }

   @Test
   void glyphVectorTextReportsInvisibleCharactersAsBoxes() throws Exception {
      Font font = new Font("Serif", Font.PLAIN, 12);
      assumeTrue(!font.canDisplay(0xE0100) &&
                    !new Font(Font.DIALOG, Font.PLAIN, 12).canDisplay(0xE0100));
      Set<Integer> missing = new TreeSet<>();

      GlyphFallback.collectMissing(missing, () -> {
         GlyphFallback.report(Character.toString(0xE0100), font);
         return null;
      });

      assertEquals(Set.of(0xE0100), missing);
   }

   @Test
   void drawingAndOutliningCollectButMeasuringDoesNot() throws Exception {
      assumeNoFontHasTheSamples();
      Font font = new Font("Serif", Font.PLAIN, 12);
      BufferedImage img = new BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      Set<Integer> measured = new TreeSet<>();
      Set<Integer> drawn = new TreeSet<>();
      Set<Integer> outlined = new TreeSet<>();

      try {
         g.setFont(font);
         GlyphFallback.collectMissing(measured, () -> {
            new DefaultImpl().stringWidth(UNDRAWABLE, font);
            return GlyphFallback.needsFallback(UNDRAWABLE, font);
         });
         GlyphFallback.collectMissing(drawn, () -> {
            GlyphFallback.drawString(g, UNDRAWABLE, 1f, 20f);
            return null;
         });
         GlyphFallback.collectMissing(outlined, () ->
            GlyphFallback.outline(UNDRAWABLE, font, new FontRenderContext(null, false, true)));
      }
      finally {
         g.dispose();
      }

      assertEquals(Set.of(), measured);
      assertEquals(Set.of(UNASSIGNED, SUPPLEMENTARY), drawn);
      assertEquals(Set.of(UNASSIGNED, SUPPLEMENTARY), outlined);
   }

   @Test
   void aNestedCollectionRestoresTheOuterOneAndNothingIsKeptAfterwards() throws Exception {
      assumeNoFontHasTheSamples();
      Font font = new Font("Serif", Font.PLAIN, 12);
      Set<Integer> outer = new TreeSet<>();
      Set<Integer> inner = new TreeSet<>();

      GlyphFallback.collectMissing(outer, () -> {
         GlyphFallback.collectMissing(inner, () -> {
            GlyphFallback.report(Character.toString(SUPPLEMENTARY), font);
            return null;
         });
         GlyphFallback.report(Character.toString(UNASSIGNED), font);
         return null;
      });
      GlyphFallback.report("\uE001", font);

      assertEquals(Set.of(UNASSIGNED), outer);
      assertEquals(Set.of(SUPPLEMENTARY), inner);
   }

   @Test
   void halfOfASurrogatePairIsNotReportedAsACharacter() throws Exception {
      Set<Integer> missing = new TreeSet<>();

      GlyphFallback.collectMissing(missing, () -> {
         GlyphFallback.report("\uDBFF", new Font("Serif", Font.PLAIN, 12));
         return null;
      });

      assertEquals(Set.of(), missing);
   }

   @Test
   void smallCapsDrawsASupplementaryCharacterWhole() throws Exception {
      assumeNoFontHasTheSamples();
      BufferedImage img = new BufferedImage(120, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      Set<Integer> missing = new TreeSet<>();

      try {
         g.setFont(new StyleFont("Serif", StyleFont.SMALLCAPS, 14));
         GlyphFallback.collectMissing(missing, () -> {
            Common.drawString(g, "a" + Character.toString(SUPPLEMENTARY), 2f, 20f);
            return null;
         });
      }
      finally {
         g.dispose();
      }

      assertEquals(Set.of(SUPPLEMENTARY), missing);
   }

   private static void assumeNoFontHasTheSamples() {
      Font dialog = new Font(Font.DIALOG, Font.PLAIN, 12);
      Font serif = new Font("Serif", Font.PLAIN, 12);
      assumeTrue(!dialog.canDisplay(UNASSIGNED) && !serif.canDisplay(UNASSIGNED) &&
                    !dialog.canDisplay(SUPPLEMENTARY) && !serif.canDisplay(SUPPLEMENTARY),
                 "an installed font has the sample code points");
   }

   private static Font fontLackingTriangle() {
      for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment()
         .getAvailableFontFamilyNames())
      {
         Font candidate = new Font(family, Font.PLAIN, 28);

         if(candidate.canDisplay('A') && !candidate.canDisplay(0x25B2)) {
            return candidate;
         }
      }

      return null;
   }
}
