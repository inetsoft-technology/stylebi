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

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Bug #83569: the presenters that draw text themselves report what they have no glyph for. */
@Tag("core")
class PresenterMissingGlyphTest {
   private static final String UNDRAWABLE =
      Character.toString(0x0378) + Character.toString(0x10FFFF);

   @Test
   void htmlReportsItsUndrawableCharacters() throws Exception {
      assertEquals(Set.of(0x0378, 0x10FFFF),
                   paint(new HTMLPresenter(), "<html><b>a " + UNDRAWABLE + "</b></html>"));
   }

   @Test
   void htmlReportsNothingForAVariationSelector() throws Exception {
      String text = "a " + Character.toString(0xE0100) + UNDRAWABLE;

      assertEquals(Set.of(0x0378, 0x10FFFF),
                   paint(new HTMLPresenter(), "<html>" + text + "</html>"));
   }

   @Test
   void htmlReportsNothingForIsolatesInComplexText() throws Exception {
      String hebrew = Character.toString(0x05E9) + Character.toString(0x05DC);
      String arabic = Character.toString(0x0633) + Character.toString(0x0644);
      assumeDialogDisplays(hebrew + arabic);
      String isolated = "abc" + Character.toString(0x2069) + " " + Character.toString(0x0378);

      for(String text : new String[] {
         hebrew + " " + Character.toString(0x2066) + isolated,
         Character.toString(0xFEFF) + arabic + " " + Character.toString(0x2067) + isolated })
      {
         assertEquals(Set.of(0x0378),
                      paint(new HTMLPresenter(), "<html>" + text + "</html>"), text);
      }
   }

   @Test
   void htmlReportsIsolatesInSimpleText() throws Exception {
      Font dialog = new Font(Font.DIALOG, Font.PLAIN, 12);
      assumeTrue(!dialog.canDisplay(0x2066) && !dialog.canDisplay(0x2069),
                 "an installed font has the isolates");
      String text = "a " + Character.toString(0x2066) + "abc" + Character.toString(0x2069) +
         " " + Character.toString(0x0378);

      assertEquals(Set.of(0x0378, 0x2066, 0x2069),
                   paint(new HTMLPresenter(), "<html>" + text + "</html>"));
   }

   private static void assumeDialogDisplays(String text) {
      Font dialog = new Font(Font.DIALOG, Font.PLAIN, 12);
      assumeTrue(dialog.canDisplayUpTo(text) == -1, "no installed font has the script");
   }

   @Test
   void markdownReportsItsUndrawableCharacters() throws Exception {
      assertEquals(Set.of(0x0378, 0x10FFFF),
                   paint(new MarkdownPresenter(), "**a** " + UNDRAWABLE));
   }

   private static Set<Integer> paint(inetsoft.report.Presenter presenter, String text)
      throws Exception
   {
      Font dialog = new Font(Font.DIALOG, Font.PLAIN, 12);
      assumeTrue(!dialog.canDisplay(0x0378) && !dialog.canDisplay(0x10FFFF),
                 "an installed font has the sample code points");

      BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      Set<Integer> missing = new TreeSet<>();

      try {
         presenter.setFont(dialog);
         GlyphFallback.collectMissing(missing, () -> {
            presenter.paint(g, text, 0, 0, 200, 100);
            return null;
         });
      }
      finally {
         g.dispose();
      }

      return missing;
   }
}
