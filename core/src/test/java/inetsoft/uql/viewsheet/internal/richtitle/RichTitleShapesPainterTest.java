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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.ShapeFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The painter fills an icon's and a trend's paths where the resolved title has them on an image,
 * and never with text.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleShapesPainterTest {
   private static final int ZOOM = 4;

   @Test
   void anImageHasEveryShapeInItsPlace() {
      ResolvedRichTitle title = title(false, 0);
      assertImage(title, title);
      ResolvedRichTitle moved = title(false, 1);
      assertThrows(AssertionError.class, () -> assertImage(title, moved),
                   "control: a pixel off is seen");
   }

   @Test
   void aLaidOutTitleIsPaintedInItsPlace() {
      ResolvedRichTitle title = resolved(false);
      BufferedImage img = RichTitlePainter.toImage(title, 520, 60, ZOOM);
      Path2D all = new Path2D.Double(Path2D.WIND_NON_ZERO);
      shapes(title).forEach(shape -> all.append(shape.shape(), false));
      assertInk("title", all, (x, y) -> {
         int px = (int) Math.floor(x * ZOOM);
         int py = (int) Math.floor(y * ZOOM);
         return px >= 0 && py >= 0 && px < img.getWidth() && py < img.getHeight() &&
            img.getRGB(px, py) >>> 24 > 0;
      });
   }

   @Test
   void theAreaIsPaintedOnceOverAnyGround() {
      ResolvedRun area = trend(TrendRun.Type.AREA, 0, 20, 20, 20);

      for(Color ground : List.of(Color.WHITE, new Color(0x1E1D21), new Color(0, 0, 0, 0))) {
         BufferedImage img = new BufferedImage(140, 60, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = img.createGraphics();
         g.setColor(ground);
         g.fillRect(0, 0, 140, 60);
         new RichTitlePainter(title(500, area)).paint(g, 0, 0, 140, 60);
         g.dispose();
         // under the line halfway up, inside the box of 100 by 32 at 14, 10
         Set<Integer> colors = new HashSet<>();

         for(int x = 20; x < 105; x++) {
            for(int y = 30; y < 41; y++) {
               colors.add(img.getRGB(x, y));
            }
         }

         assertEquals(1, colors.size(), "one colour over " + ground);
         assertNotEquals(ground.getRGB(), colors.iterator().next(), "premise: it is painted");
      }
   }

   @Test
   void aRunPastItsCellIsCutAtTheCell() {
      ResolvedRun trend = trend(TrendRun.Type.BARS, 0, 1, 1, 1, 1);
      BufferedImage img = RichTitlePainter.toImage(title(50, trend), 140, 60, 1);
      assertNotEquals(0, img.getRGB(20, 30) >>> 24, "premise: the first bar");

      // the cell ends at 60, the run at 114
      for(int x = 60; x < 140; x++) {
         for(int y = 0; y < 60; y++) {
            assertEquals(0, img.getRGB(x, y) >>> 24, x + ", " + y);
         }
      }
   }

   @Test
   void theGraphicsIsLeftAsItWas() {
      BufferedImage img = new BufferedImage(500, 60, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.RED);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                         RenderingHints.VALUE_ANTIALIAS_OFF);
      new RichTitlePainter(title(true, 0)).paint(g, 0, 0, 500, 60);
      assertEquals(Color.RED, g.getColor());
      assertEquals(RenderingHints.VALUE_ANTIALIAS_OFF,
                   g.getRenderingHint(RenderingHints.KEY_ANTIALIASING));
      assertEquals(new AffineTransform(), g.getTransform());
   }

   @Test
   void noIconIsAGlyph() {
      for(IconShape icon : IconShape.values()) {
         assertNoText(title(500, icon(icon)));
      }

      assertNoText(title(false, 0));
      ResolvedRichTitle star =
         title(500, new ResolvedRun("\u2605", FONT, INK, 0, 0, 12, 16, 12));
      assertThrows(AssertionError.class, () -> assertNoText(star), "control: a star is text");
   }

   // the silent default accent on its light tint is below: 2.84
   @Test
   void anIconStandsOutOnItsCircle() {
      Color white = Color.WHITE;
      Color card = new Color(0x1E1D21);

      for(Tone tone : List.of(Tone.GOOD, Tone.BAD)) {
         assertTrue(contrast(tone.ink(false), false, white) >= 3, tone + " light");
         assertTrue(contrast(tone.ink(true), true, card) >= 3, tone + " dark");
      }

      assertTrue(contrast(ProgressRun.defaultFill(true), true, card) >= 3, "the dark accent");
      assertEquals(2.84, contrast(ProgressRun.defaultFill(false), false, white), 0.01);
   }

   private static void assertNoText(ResolvedRichTitle title) {
      TextPen pen = (g, text, x, baseline) -> {
         if(!text.isEmpty()) {
            fail("text: " + text);
         }
      };
      Graphics2D g = new BufferedImage(520, 60, BufferedImage.TYPE_INT_ARGB).createGraphics();
      new RichTitlePainter(title, null, pen).paint(g, 0, 0, 520, 60);
   }

   // each shape painted alone and opaque, so that shapes over one another don't mix
   private static void assertImage(ResolvedRichTitle expected, ResolvedRichTitle painted) {
      List<ResolvedShape> places = shapes(expected);
      int index = 0;

      for(ResolvedRun run : painted.getCells().get(0).getLines().get(0).getRuns()) {
         for(ResolvedShape shape : run.getShapes()) {
            ResolvedRun alone = ResolvedRun.trend(
               FONT, INK, run.getX(), run.getTop(), run.getWidth(), run.getHeight(),
               List.of(new ResolvedShape(shape.shape(), Color.BLACK)));
            BufferedImage img = RichTitlePainter.toImage(title(500, alone), 520, 60, ZOOM);
            assertInk("shape " + index, places.get(index).shape(), (x, y) -> {
               int px = (int) Math.floor(x * ZOOM);
               int py = (int) Math.floor(y * ZOOM);
               return px >= 0 && py >= 0 && px < img.getWidth() && py < img.getHeight() &&
                  img.getRGB(px, py) >>> 24 >= 128;
            });
            index++;
         }
      }

      assertEquals(places.size(), index);
   }

   private static ResolvedRun icon(IconShape icon) {
      return ResolvedRun.icon(FONT, INK, 0, 0, 26,
                              IconGlyph.of(icon, 16, true, INK, false).shapes(INK));
   }

   // of an ink on its own tint over a ground, as WCAG has it
   private static double contrast(Color ink, boolean dark, Color ground) {
      Color tint = IconGlyph.of(IconShape.MAIL, 16, true, ink, dark).tint();
      double a = tint.getAlpha() / 255.0;
      double on = luminance(tint.getRed() * a + ground.getRed() * (1 - a),
                            tint.getGreen() * a + ground.getGreen() * (1 - a),
                            tint.getBlue() * a + ground.getBlue() * (1 - a));
      double of = luminance(ink.getRed(), ink.getGreen(), ink.getBlue());
      return (Math.max(on, of) + 0.05) / (Math.min(on, of) + 0.05);
   }

   private static double luminance(double r, double g, double b) {
      return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b);
   }

   private static double linear(double channel) {
      double c = channel / 255;
      return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
   }
}
