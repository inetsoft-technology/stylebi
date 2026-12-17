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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ToneTest {
   @Test
   void theTableHoldsTheApprovedValues() {
      assertTone(Tone.GOOD, 0x19766D, 0xE0F5F3, 0x3FBFB2, 0x2A4344);
      assertTone(Tone.BAD, 0x9D5817, 0xFBEEE2, 0xE8954A, 0x463A31);
      assertTone(Tone.WARNING, 0x7D6200, 0xFBF1CC, 0xE8C547, 0x46412F);
      assertTone(Tone.NEUTRAL, 0x555555, 0xDEDCD8, 0xCAC4D0, 0x47454C);
      assertTone(Tone.MUTED, 0x646464, 0xE4E3E0, 0xA8A5AD, 0x3D3B41);
   }

   @Test
   void namesRoundTrip() {
      String[] names = { "good", "bad", "warning", "neutral", "muted" };
      Tone[] tones = { Tone.GOOD, Tone.BAD, Tone.WARNING, Tone.NEUTRAL, Tone.MUTED };

      for(int i = 0; i < tones.length; i++) {
         assertEquals(names[i], tones[i].getName());
         assertSame(tones[i], Tone.of(names[i]));
      }

      assertEquals(5, Tone.values().length);

      assertNull(Tone.of("pink"));
      assertNull(Tone.of(null));
   }

   @Test
   void everyInkReadsOnBothCardsAndItsFill() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         VizContext ctx = VizContext.of(mark);
         boolean dark = mark == VizMark.MODERN_DARK;
         Color card = VSObjectChromeDefaults.cardBackground(ctx);
         Color composite = VSObjectChromeDefaults.cardComposite(ctx);

         for(Tone tone : Tone.values()) {
            Color ink = tone.ink(dark);
            String label = tone + " " + mark;
            assertTrue(contrast(ink, card) >= 4.5, label + " on card " + contrast(ink, card));
            assertTrue(contrast(ink, composite) >= 4.5,
                       label + " on composite " + contrast(ink, composite));
            assertTrue(contrast(ink, tone.fill(dark)) >= 4.5,
                       label + " on fill " + contrast(ink, tone.fill(dark)));
         }
      }
   }

   @Test
   void greyFillsStandApartFromBothCards() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         VizContext ctx = VizContext.of(mark);
         boolean dark = mark == VizMark.MODERN_DARK;

         for(Tone tone : new Tone[] { Tone.NEUTRAL, Tone.MUTED }) {
            Color fill = tone.fill(dark);
            String label = tone + " " + mark;
            assertTrue(contrast(fill, VSObjectChromeDefaults.cardBackground(ctx)) >= 1.07,
                       label + " vs card");
            assertTrue(contrast(fill, VSObjectChromeDefaults.cardComposite(ctx)) >= 1.07,
                       label + " vs composite");
         }
      }
   }

   private static void assertTone(Tone tone, int lightInk, int lightFill, int darkInk,
                                  int darkFill)
   {
      assertEquals(lightInk, tone.ink(false).getRGB() & 0xFFFFFF, tone + " light ink");
      assertEquals(lightFill, tone.fill(false).getRGB() & 0xFFFFFF, tone + " light fill");
      assertEquals(darkInk, tone.ink(true).getRGB() & 0xFFFFFF, tone + " dark ink");
      assertEquals(darkFill, tone.fill(true).getRGB() & 0xFFFFFF, tone + " dark fill");
   }

   private static double contrast(Color a, Color b) {
      double la = luminance(a);
      double lb = luminance(b);
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   private static double luminance(Color c) {
      return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) +
         0.0722 * linear(c.getBlue());
   }

   private static double linear(int channel) {
      double v = channel / 255.0;
      return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
   }
}
