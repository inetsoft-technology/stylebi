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

import inetsoft.report.PDFPrinter;
import inetsoft.report.io.ArabicTextUtil;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.util.CoreTool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #84195: a PDF printer cannot draw an AttributedCharacterIterator, so the Bug #82612
 * fallback used to end in the plain string and the characters the font lacks came out as
 * missing-glyph boxes (CJK text, emoji). The characters the font cannot display must be drawn
 * as outlines of the logical Dialog font, and the text the font can display must keep its text
 * operators.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GlyphFallbackPdfTest {
   // the fill operator that ends a glyph outline path
   private static final String FILL = "(?m)^ ?f\\*?$";

   private Object savedArabic;

   @BeforeEach
   void stubArabicTextUtil() throws Exception {
      // ArabicTextUtilImpl is not on core's test classpath
      Field field = ArabicTextUtil.class.getDeclaredField("instance");
      field.setAccessible(true);
      savedArabic = field.get(null);
      field.set(null, new ArabicTextUtil() {
         @Override
         public boolean containsArabic(String text) {
            return false;
         }

         @Override
         public String createSubstituteString(String text) {
            return text;
         }

         @Override
         public char getMirrorCharacter(char c) {
            return c;
         }
      });
   }

   @AfterEach
   void restoreArabicTextUtil() throws Exception {
      Field field = ArabicTextUtil.class.getDeclaredField("instance");
      field.setAccessible(true);
      field.set(null, savedArabic);
   }

   // a font that has no glyph for 'W', standing in for Roboto without Han
   private static Font fontWithoutW() {
      return new Font("SansSerif", Font.PLAIN, 12) {
         @Override
         public int canDisplayUpTo(String str) {
            return str.indexOf('W');
         }

         @Override
         public boolean canDisplay(int cp) {
            return cp != 'W';
         }
      };
   }

   @Test
   void uncoveredRunIsFilledAndCoveredRunsKeepTheirTextOperators() {
      String pdf = draw(fontWithoutW(), "aWb");

      assertEquals(2, count(pdf, "(?m) Tj$|\\] TJ$"), "covered runs 'a' and 'b' stay text\n" + pdf);
      assertTrue(count(pdf, FILL) >= 1, "uncovered run 'W' is a filled outline\n" + pdf);
   }

   @Test
   void fullyCoveredTextStaysOneTextRunWithNoOutline() {
      String pdf = draw(fontWithoutW(), "abc");

      assertEquals(1, count(pdf, "(?m) Tj$|\\] TJ$"), pdf);
      assertEquals(0, count(pdf, FILL), pdf);
   }

   @Test
   void controlCharactersAreNoReasonToLeaveTheFont() {
      // a font without a glyph for the tab: nothing is drawn for a tab, so no outline either
      Font font = new Font("SansSerif", Font.PLAIN, 12) {
         @Override
         public int canDisplayUpTo(String str) {
            return str.indexOf('\t');
         }

         @Override
         public boolean canDisplay(int cp) {
            return cp != '\t';
         }
      };
      String pdf = draw(font, "a\tb");

      assertEquals(1, count(pdf, "(?m) Tj$|\\] TJ$"), pdf);
      assertEquals(0, count(pdf, FILL), pdf);
   }

   @Test
   void coveredRunAfterAnOutlineStartsAfterTheFallbackAdvance() {
      Font font = fontWithoutW();
      String pdf = draw(font, "aWb");
      // x of the text matrix of the run after the outline: x + advance(a) + advance(W in Dialog)
      Matcher m = Pattern.compile("1 0 0 1 ([-0-9.]+) [-0-9.]+ Tm").matcher(pdf);
      double first = Double.NaN;
      double last = Double.NaN;

      while(m.find()) {
         if(Double.isNaN(first)) {
            first = Double.parseDouble(m.group(1));
         }

         last = Double.parseDouble(m.group(1));
      }

      float expected = GlyphFallback.advance("aW", font, new FontRenderContext(null, false, true));
      assertEquals(10.0, first, 0.01);
      assertEquals(10.0 + expected, last, 0.5, pdf);
   }

   @Test
   void rotatedTextPathUsesTheSameFallbackOnAPdfDevice() {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);
      printer.setFont(fontWithoutW());
      CoreTool.drawGlyph(printer, "aWb", 10, -20);
      printer.dispose();
      String pdf = out.toString(StandardCharsets.ISO_8859_1);

      assertTrue(count(pdf, FILL) >= 1, "drawGlyph on a PDF device fills the outline\n" + pdf);
   }

   /** Real fonts: an installed font without Han, while the logical Dialog font has it. */
   @Test
   void hanTextIsFilledOnARealFont() {
      Font font = fontLackingHan();
      assumeTrue(font != null, "no installed font lacks Han while Dialog has it");

      String pdf = draw(font, "MV 看板 Board");

      assertTrue(count(pdf, FILL) >= 1, "Han is drawn as filled outlines " + font + "\n" + pdf);
      assertEquals(2, count(pdf, "(?m) Tj$|\\] TJ$"), "the Latin runs stay text\n" + pdf);
   }

   private static Font fontLackingHan() {
      if(!new Font(Font.DIALOG, Font.PLAIN, 12).canDisplay(0x770B)) {
         return null;
      }

      for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment()
         .getAvailableFontFamilyNames())
      {
         Font candidate = new Font(family, Font.PLAIN, 12);

         if(candidate.canDisplay('a') && !candidate.canDisplay(0x770B)) {
            return candidate;
         }
      }

      return null;
   }

   private static String draw(Font font, String text) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);
      printer.setFont(font);
      GlyphFallback.drawString(printer, text, 10f, 20f);
      printer.dispose();
      return out.toString(StandardCharsets.ISO_8859_1);
   }

   private static int count(String text, String regex) {
      Matcher m = Pattern.compile(regex).matcher(text);
      int n = 0;

      while(m.find()) {
         n++;
      }

      return n;
   }
}
