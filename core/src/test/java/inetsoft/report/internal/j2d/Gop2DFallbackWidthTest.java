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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #84195: text boxes (title, caption, date) wrap and shrink by Common.stringWidth, which ends
 * in Gop2D.stringWidth. It must measure the text the way it is drawn, with the characters the
 * font lacks taken from the fallback font, or the drawn text is wider than its box.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class Gop2DFallbackWidthTest {
   private static final int HAN = 0x770B;

   @Test
   void stringWidthCoversTheFallbackGlyphsThatAreDrawn() {
      Font font = fontLackingHan();
      assumeTrue(font != null, "no installed font lacks Han while Dialog has it");

      String text = "MV 看板验证 Board";
      FontMetrics fm = metrics(font);
      float notdef = fm.stringWidth(text);
      float drawn = GlyphFallback.advance(text, font, new FontRenderContext(null, false, true));
      assumeTrue(drawn > notdef + 5, "the fallback is not wider than the missing-glyph box");

      assertEquals(drawn, new Gop1_4().stringWidth(text, font, fm), 0.5);
   }

   @Test
   void textTheFontDisplaysKeepsTheFontMetricsWidth() {
      Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
      FontMetrics fm = metrics(font);

      assertEquals(fm.stringWidth("Quantity 1,234"),
                   new Gop1_4().stringWidth("Quantity 1,234", font, fm), 0.01);
   }

   private static FontMetrics metrics(Font font) {
      return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
         .getFontMetrics(font);
   }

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
