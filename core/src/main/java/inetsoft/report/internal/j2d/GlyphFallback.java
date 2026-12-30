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

import inetsoft.report.pdf.PDFDevice;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.IntPredicate;

/**
 * Draws text that contains characters the font has no glyph for (Bug #82612). Java2D never
 * substitutes glyphs for a physical font, so such a character comes out as the missing-glyph box
 * even when another installed font has it; only a logical font (Dialog) falls back through the
 * platform's font configuration. The characters the font cannot display are therefore drawn in
 * the logical Dialog font of the same style and size, and everything else keeps the original font.
 *
 * <p>A PDF printer cannot draw an attributed string, so there the text is split into runs
 * (Bug #84195): the runs the font displays keep their text operators, the runs it does not are
 * drawn as glyph outlines of the fallback font, and each run advances x by its own width. The
 * outline runs have no text layer. {@link #runs} and {@link #advance(List, FontRenderContext)}
 * give the layout code the same split, so the width it measures is the width that is drawn.</p>
 *
 * <p>At least one installed font must contain the glyphs for the platform's Dialog fallback to
 * find. A character that neither font has comes out as the font's missing glyph, a box or in some
 * fonts an empty gap; a caller rendering an image can learn which ones with
 * {@link #collectMissing}.</p>
 */
public final class GlyphFallback {
   private GlyphFallback() {
   }

   /**
    * A stretch of text drawn in one font. {@code fallback} is true for text the base font cannot
    * display, which is drawn in the fallback font.
    */
   public record Run(String text, Font font, boolean fallback) {
   }

   /**
    * Runs {@code task} and adds to {@code codePoints} every code point drawn on this thread while
    * it runs that neither the text's font nor the fallback font can display. Measuring text
    * collects nothing.
    */
   public static <T> T collectMissing(Set<Integer> codePoints, Callable<T> task) throws Exception {
      Set<Integer> outer = MISSING.get();
      MISSING.set(codePoints);

      try {
         return task.call();
      }
      finally {
         if(outer == null) {
            MISSING.remove();
         }
         else {
            MISSING.set(outer);
         }
      }
   }

   /** True if this thread is inside {@link #collectMissing}. */
   public static boolean isCollecting() {
      return MISSING.get() != null;
   }

   /**
    * Tells the {@link #collectMissing} scope of this thread, if any, that {@code str} is being
    * drawn in {@code font} as glyph vectors, which put a missing glyph (a box or an empty gap) in
    * place of every character neither font has. Code that draws text without going through this
    * class calls this.
    */
   public static void report(String str, Font font) {
      report(str, font, cp -> false);
   }

   /**
    * {@link #report} for text drawn by Swing's HTML views, which paint nothing for some invisible
    * characters. {@code complex} is true if Swing lays the document out as complex text; it then
    * draws through a text layout, which paints nothing for more of them.
    */
   public static void reportSwingText(String str, Font font, boolean complex) {
      IntPredicate blank = GlyphFallback::isBlankInSwingText;
      report(str, font, complex ? blank.or(GlyphFallback::isBlankInTextLayout) : blank);
   }

   private static void report(String str, Font font, IntPredicate blank) {
      Set<Integer> codePoints = MISSING.get();

      if(codePoints == null || str == null || font == null || font.canDisplayUpTo(str) == -1) {
         return;
      }

      IntPredicate own = displays(font);
      IntPredicate fallback = displays(fallbackFont(font));
      str.codePoints()
         // half of a split surrogate pair names no character
         .filter(cp -> cp < Character.MIN_SURROGATE || cp > Character.MAX_SURROGATE)
         .filter(cp -> !own.test(cp) && !fallback.test(cp) && !blank.test(cp))
         .forEach(codePoints::add);
   }

   /**
    * The default-ignorable code points a text layout paints nothing for when no font has them.
    * The Hangul fillers and the other default-ignorable code points left out here get a missing
    * glyph.
    */
   private static boolean isBlankInTextLayout(int cp) {
      return cp == 0x00AD || cp == 0x034F || cp == 0x061C || cp >= 0x17B4 && cp <= 0x17B5 ||
         cp >= 0x180B && cp <= 0x180E || cp >= 0x200B && cp <= 0x200F ||
         cp >= 0x202A && cp <= 0x202E || cp >= 0x2060 && cp <= 0x206F ||
         cp >= 0xFE00 && cp <= 0xFE0F || cp == 0xFEFF || cp >= 0xFFF0 && cp <= 0xFFF8 ||
         cp >= 0x1D173 && cp <= 0x1D17A || cp >= 0xE0000 && cp <= 0xE0FFF;
   }

   /**
    * The code points simple (not complex) Swing text paints nothing for whatever the font. It is
    * not the text layout set: simple Swing text paints a missing glyph for the soft hyphen, the
    * word joiner, the byte order mark and others with some fonts, and nothing for the Hangul
    * choseong and jungseong fillers.
    */
   private static boolean isBlankInSwingText(int cp) {
      return cp == 0x034F || cp == 0x061C || cp >= 0x115F && cp <= 0x1160 ||
         cp >= 0x17B4 && cp <= 0x17B5 || cp >= 0x200B && cp <= 0x200F ||
         cp >= 0x202A && cp <= 0x202E || cp >= 0xFE00 && cp <= 0xFE0F ||
         cp >= 0x1D173 && cp <= 0x1D17A || cp >= 0xE0000 && cp <= 0xE0FFF;
   }

   /**
    * Draws {@code str}; text the font can fully display takes the plain {@code drawString} path. A
    * PDF printer draws the text the font cannot display as outlines of the fallback font. Other
    * graphics draw an attributed string; if they cannot, the plain string is drawn instead.
    */
   public static void drawString(Graphics2D g, String str, float x, float y) {
      Font font = g.getFont();

      if(str == null || str.isEmpty() || font == null || font.canDisplayUpTo(str) == -1) {
         g.drawString(str, x, y);
         return;
      }

      if(g instanceof PDFDevice) {
         // the runs the font lacks are drawn as glyph vectors
         report(str, font);
         drawString(g, str, x, y, displays(font));
         return;
      }

      report(str, font, GlyphFallback::isBlankInTextLayout);

      try {
         g.drawString(attributed(str, font, font::canDisplay).getIterator(), x, y);
      }
      catch(RuntimeException ex) {
         // some Graphics2D implementations do not support drawing an AttributedCharacterIterator;
         // a degraded glyph box is better than a failed export
         g.drawString(str, x, y);
      }
   }

   /**
    * Draws {@code str} run by run on a graphics that cannot draw attributed text (a PDF printer):
    * the runs {@code canDisplay} accepts as text in {@code g}'s font, the others as outlines of
    * the fallback font.
    */
   static void drawString(Graphics2D g, String str, float x, float y, IntPredicate canDisplay) {
      Font font = g.getFont();
      float cx = x;

      for(Run run : runs(str, font, fallbackFont(font), canDisplay)) {
         if(run.fallback()) {
            g.drawGlyphVector(run.font().createGlyphVector(FRC, run.text()), cx, y);
         }
         else {
            g.drawString(run.text(), cx, y);
         }

         cx += advance(run, FRC);
      }
   }

   /**
    * The outline of {@code str} with the characters {@code font} cannot display taken from the
    * logical fallback font, for text drawn as shapes (rotated text). The text must not be empty and
    * must contain a character the font cannot display; the caller keeps the plain glyph vector
    * for anything else.
    */
   public static Shape outline(String str, Font font, FontRenderContext frc) {
      report(str, font, GlyphFallback::isBlankInTextLayout);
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

   /** True if {@code font} cannot display some of {@code str}, so {@link #runs} splits it. */
   public static boolean needsFallback(String str, Font font) {
      if(str == null || str.isEmpty() || font == null || font.canDisplayUpTo(str) == -1) {
         return false;
      }

      return !missingRuns(str, displays(font)).isEmpty();
   }

   /** The text split into the runs drawn in {@code font} and in its logical fallback font. */
   public static List<Run> runs(String str, Font font) {
      if(font.canDisplayUpTo(str) == -1) {
         return List.of(new Run(str, font, false));
      }

      return runs(str, font, fallbackFont(font), displays(font));
   }

   /** The text split into the runs {@code canDisplay} accepts (in {@code font}) and rejects. */
   public static List<Run> runs(String str, Font font, Font fallback, IntPredicate canDisplay) {
      List<Run> runs = new ArrayList<>();
      int from = 0;

      for(int[] missing : missingRuns(str, canDisplay)) {
         if(missing[0] > from) {
            runs.add(new Run(str.substring(from, missing[0]), font, false));
         }

         runs.add(new Run(str.substring(missing[0], missing[1]), fallback, true));
         from = missing[1];
      }

      if(from < str.length() || runs.isEmpty()) {
         runs.add(new Run(str.substring(from), font, false));
      }

      return runs;
   }

   /** The advance width of the runs as drawn. */
   public static float advance(List<Run> runs, FontRenderContext frc) {
      float width = 0;

      for(Run run : runs) {
         width += advance(run, frc);
      }

      return width;
   }

   private static float advance(Run run, FontRenderContext frc) {
      if(run.text().isEmpty()) {
         return 0;
      }

      GlyphVector gv = run.font().createGlyphVector(frc, run.text());
      return (float) gv.getGlyphPosition(gv.getNumGlyphs()).getX();
   }

   /**
    * The code points {@code font} displays. Control characters and the bidi marks the PDF printer
    * drops are never drawn, so they are no reason to leave the font.
    */
   private static IntPredicate displays(Font font) {
      return cp -> font.canDisplay(cp) || Character.isISOControl(cp) || cp == 0x200E || cp == 0x200F;
   }

   /** The logical Dialog font of the same style and size. */
   private static Font fallbackFont(Font font) {
      return new Font(Font.DIALOG, font.getStyle() & (Font.BOLD | Font.ITALIC), 1)
         .deriveFont(font.getSize2D());
   }

   /** The text with the undisplayable runs set in the logical fallback font. */
   static AttributedString attributed(String str, Font font, IntPredicate canDisplay) {
      AttributedString result = new AttributedString(str);
      result.addAttribute(TextAttribute.FONT, font);
      Font fallback = fallbackFont(font);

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

   private static final ThreadLocal<Set<Integer>> MISSING = new ThreadLocal<>();

   /** The render context text is measured and laid out with: no transform, fractional metrics. */
   private static final FontRenderContext FRC = new FontRenderContext(null, false, true);
}
