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

/** Bug #83569: the presenters that draw text themselves report what comes out as boxes. */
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
