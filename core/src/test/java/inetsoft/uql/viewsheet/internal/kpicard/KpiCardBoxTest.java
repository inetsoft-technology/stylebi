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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.StyleConstants;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.info;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The stripes, the content box and the colours of a drawn card. Every expected number is worked
 * out by hand.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardBoxTest {
   // the content by sides, and the area the stripes cover, for 1, 4 and 12 pixels
   @ParameterizedTest
   @ValueSource(strings = {
      "none: 13,13 194x74 / 0; 13,13 194x74 / 0; 13,13 194x74 / 0",
      "T: 13,14 194x73 / 218; 13,17 194x70 / 872; 13,25 194x62 / 2616",
      "L: 14,13 193x74 / 98; 17,13 190x74 / 392; 25,13 182x74 / 1176",
      "B: 13,13 194x73 / 218; 13,13 194x70 / 872; 13,13 194x62 / 2616",
      "R: 13,13 193x74 / 98; 13,13 190x74 / 392; 13,13 182x74 / 1176",
      "TL: 14,14 193x73 / 315; 17,17 190x70 / 1248; 25,25 182x62 / 3648",
      "TB: 13,14 194x72 / 436; 13,17 194x66 / 1744; 13,25 194x50 / 5232",
      "TR: 13,14 193x73 / 315; 13,17 190x70 / 1248; 13,25 182x62 / 3648",
      "LB: 14,13 193x73 / 315; 17,13 190x70 / 1248; 25,13 182x62 / 3648",
      "LR: 14,13 192x74 / 196; 17,13 186x74 / 784; 25,13 170x74 / 2352",
      "BR: 13,13 193x73 / 315; 13,13 190x70 / 1248; 13,13 182x62 / 3648",
      "TLB: 14,14 193x72 / 532; 17,17 190x66 / 2104; 25,25 182x50 / 6120",
      "TLR: 14,14 192x73 / 412; 17,17 186x70 / 1624; 25,25 170x62 / 4680",
      "TBR: 13,14 193x72 / 532; 13,17 190x66 / 2104; 13,25 182x50 / 6120",
      "LBR: 14,13 192x73 / 412; 17,13 186x70 / 1624; 25,13 170x62 / 4680",
      "TLBR: 14,14 192x72 / 628; 17,17 186x66 / 2464; 25,25 170x50 / 7008"
   })
   void aCardWithABorder(String row) {
      check(row, 1, 218, 98);
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "none: 12,12 196x76 / 0; 12,12 196x76 / 0; 12,12 196x76 / 0",
      "T: 12,13 196x75 / 220; 12,16 196x72 / 880; 12,24 196x64 / 2640",
      "L: 13,12 195x76 / 100; 16,12 192x76 / 400; 24,12 184x76 / 1200",
      "B: 12,12 196x75 / 220; 12,12 196x72 / 880; 12,12 196x64 / 2640",
      "R: 12,12 195x76 / 100; 12,12 192x76 / 400; 12,12 184x76 / 1200",
      "TL: 13,13 195x75 / 319; 16,16 192x72 / 1264; 24,24 184x64 / 3696",
      "TB: 12,13 196x74 / 440; 12,16 196x68 / 1760; 12,24 196x52 / 5280",
      "TR: 12,13 195x75 / 319; 12,16 192x72 / 1264; 12,24 184x64 / 3696",
      "LB: 13,12 195x75 / 319; 16,12 192x72 / 1264; 24,12 184x64 / 3696",
      "LR: 13,12 194x76 / 200; 16,12 188x76 / 800; 24,12 172x76 / 2400",
      "BR: 12,12 195x75 / 319; 12,12 192x72 / 1264; 12,12 184x64 / 3696",
      "TLB: 13,13 195x74 / 538; 16,16 192x68 / 2128; 24,24 184x52 / 6192",
      "TLR: 13,13 194x75 / 418; 16,16 188x72 / 1648; 24,24 172x64 / 4752",
      "TBR: 12,13 195x74 / 538; 12,16 192x68 / 2128; 12,24 184x52 / 6192",
      "LBR: 13,12 194x75 / 418; 16,12 188x72 / 1648; 24,12 172x64 / 4752",
      "TLBR: 13,13 194x74 / 636; 16,16 188x68 / 2496; 24,24 172x52 / 7104"
   })
   void aCardWithoutABorder(String row) {
      check(row, 0, 220, 100);
   }

   private static void check(String row, int border, int width, int height) {
      String[] parts = row.split("[:;] ");
      int[] thicknesses = { 1, 4, 12 };

      for(int i = 0; i < 3; i++) {
         int t = thicknesses[i];
         KpiCardBox box = box(sides(parts[0]), t, new Dimension(220, 100), border);
         Rectangle c = box.content();
         String name = row + " " + t;
         assertEquals(parts[i + 1], c.x + "," + c.y + " " + c.width + "x" + c.height + " / " +
            area(box), name);
         assertEquals(new Insets(c.y, c.x, 100 - c.y - c.height, 220 - c.x - c.width),
                      box.contentInsets(), name);
         assertEquals(sides(parts[0]), box.stripes().keySet(), name);
         int b = border;
         assertEquals(new Rectangle(b, b, width, height), box.inner());

         for(Side side : box.stripes().keySet()) {
            assertEquals(switch(side) {
               case TOP -> new Rectangle(b, b, width, t);
               case LEFT -> new Rectangle(b, b, t, height);
               case BOTTOM -> new Rectangle(b, 100 - b - t, width, t);
               case RIGHT -> new Rectangle(220 - b - t, b, t, height);
            }, box.stripes().get(side), name + side);
         }
      }
   }

   @Test
   void aSmallBoxClipsItsStripes() {
      Set<Side> all = EnumSet.allOf(Side.class);
      KpiCardBox box = box(sides("T"), 12, new Dimension(60, 20), 1);
      assertEquals(new Rectangle(1, 1, 58, 12), box.stripes().get(Side.TOP));
      assertEquals(0, box.content().height);

      box = box(sides("TB"), 12, new Dimension(60, 20), 1);
      assertEquals(new Rectangle(1, 1, 58, 12), box.stripes().get(Side.TOP));
      assertEquals(new Rectangle(1, 7, 58, 12), box.stripes().get(Side.BOTTOM));

      box = box(all, 12, new Dimension(20, 10), 1);
      assertEquals(new Rectangle(1, 1, 18, 8), box.stripes().get(Side.TOP));
      assertEquals(new Rectangle(1, 1, 18, 8), box.stripes().get(Side.BOTTOM));
      assertEquals(new Rectangle(1, 1, 12, 8), box.stripes().get(Side.LEFT));
      assertEquals(new Rectangle(7, 1, 12, 8), box.stripes().get(Side.RIGHT));

      box = box(sides("T"), 12, new Dimension(8, 8), 1);
      assertEquals(new Rectangle(1, 1, 6, 6), box.stripes().get(Side.TOP));

      for(int size : new int[] { 2, 1, 0 }) {
         box = box(all, 12, new Dimension(size, size), 1);
         assertTrue(box.stripes().isEmpty());
         assertEquals(new Dimension(0, 0), box.inner().getSize());
         assertEquals(new Dimension(0, 0), box.content().getSize());
      }
   }

   @Test
   void eachBorderAndPaddingCountsOnItsSide() {
      KpiCardBox box = box(EnumSet.allOf(Side.class), 12, new Dimension(220, 100), 3);
      assertEquals(new Rectangle(3, 3, 214, 12), box.stripes().get(Side.TOP));
      assertEquals(new Rectangle(3, 85, 214, 12), box.stripes().get(Side.BOTTOM));
      assertEquals(new Rectangle(3, 3, 12, 94), box.stripes().get(Side.LEFT));
      assertEquals(new Rectangle(205, 3, 12, 94), box.stripes().get(Side.RIGHT));
      assertEquals(new Rectangle(27, 27, 166, 46), box.content());

      TextVSAssemblyInfo info = card(sides("TL"), 4, 0);
      border(info, new Insets(0, StyleConstants.THIN_LINE, 0, 0));
      box = info.getCardBox();
      assertEquals(new Rectangle(1, 0, 219, 4), box.stripes().get(Side.TOP));
      assertEquals(new Rectangle(1, 0, 4, 100), box.stripes().get(Side.LEFT));
      assertEquals(new Rectangle(17, 16, 191, 72), box.content());

      info = card(EnumSet.allOf(Side.class), 4, 1);
      info.setPadding(new Insets(0, 0, 0, 0));
      assertEquals(new Rectangle(5, 5, 210, 90), info.getCardBox().content());
      info.setPadding(new Insets(1, 2, 3, 4));
      assertEquals(new Rectangle(7, 6, 204, 86), info.getCardBox().content());
      assertEquals(info.getCardBox().contentInsets(), info.getRichTitleInsets());
      assertEquals(204, info.getRichTitleLaneWidth(220));
      assertEquals(0, info.getRichTitleLaneWidth(3));
   }

   @Test
   void theStripesFollowTheInnerCorner() {
      TextVSAssemblyInfo info = card(sides("T"), 4, 1);
      info.getFormat().getUserDefinedFormat().setRoundCornerValue(20);
      assertEquals(20, info.getCardBox().corner());
      assertEquals(19, info.getCardBox().innerCorner());
      assertEquals(17, info.getCardBox().content().y);
      info.getFormat().getUserDefinedFormat().setRoundCornerValue(0);
      assertEquals(0, info.getCardBox().innerCorner());
   }

   @Test
   void theAccentFollowsTheLook() {
      TextVSAssemblyInfo info = card(sides("T"), 4, 1);
      assertEquals(new Color(0x0490FF), info.getCardBox().stripeColor());
      info.setVizMark(VizMark.MODERN_DARK);
      assertEquals(new Color(0x4FA5FF), info.getCardBox().stripeColor());
      assertNull(info.getKpiCard().getAccent());
      info.getKpiCard().setAccent(Color.RED);
      assertEquals(Color.RED, info.getCardBox().stripeColor());
      assertEquals(Color.RED, info.getRichTitleAccent(false));
      assertNull(new TextVSAssemblyInfo().getRichTitleAccent(false));
   }

   @Test
   void aTintIsOneColourOverTheCardsOwn() {
      assertNear(0xE1F2FF, fill("#ffffff", 100, null, false));
      assertNear(0xF3E6FB, fill("#ffffff", 100, new Color(0x9A2DDC), false));

      // the default dark card is translucent, and is judged by what it shows on the page
      Color page = new Color(0x1C1B1F);
      Color dark = fill("#aaaaaa", 15, null, true);
      assertTrue(dark.getAlpha() < 255);
      assertNear(0x364559, VSObjectChromeDefaults.flattenOver(dark, page));

      // the author's fill, half seen
      Color half = fill("#ff0000", 40, null, false);
      Color shown = VSObjectChromeDefaults.flattenOver(
         new Color(255, 0, 0, 102), Color.WHITE);
      int expected = 0;

      for(int shift : new int[] { 16, 8, 0 }) {
         expected |= (int) Math.round(0.12 * (0x0490FF >> shift & 0xFF) +
                                      0.88 * (shown.getRGB() >> shift & 0xFF)) << shift;
      }

      assertNear(expected, VSObjectChromeDefaults.flattenOver(half, Color.WHITE));

      assertEquals(new Color(0x04, 0x90, 0xFF, 31), fill(null, 100, null, false));
      assertEquals(new Color(0x4F, 0xA5, 0xFF, 46), fill(null, 100, null, true));
   }

   @Test
   void aPlainFillIsTheObjects() {
      TextVSAssemblyInfo info = card(sides(""), 4, 1);
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#102030");
      info.getFormat().getUserDefinedFormat().setAlphaValue(40);
      assertEquals(new Color(16, 32, 48, 102), info.getCardBox().fill());
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#ffffff");
      assertEquals(new Color(255, 255, 255, 102), info.getCardBox().fill(), "read again");
   }

   @Test
   void theCardIsDrawnAtItsScaledSize() {
      TextVSAssemblyInfo info = card(sides(""), 4, 1);
      assertEquals(new Dimension(220, 100), info.getCardSize());
      info.setLayoutSize(new Dimension(0, 0));
      assertEquals(new Dimension(220, 100), info.getCardSize());
      info.setLayoutSize(new Dimension(440, 150));
      assertEquals(new Dimension(440, 150), info.getCardSize());
      assertEquals(new Rectangle(13, 13, 414, 124), info.getCardBox().content());
      assertEquals(150, info.getRichTitleSetHeight());
      ResolvedRichTitle title = info.resolveCardTitle(false, false);
      assertEquals(150, title.getLaneHeight());
      assertFalse(info.isRichTitleAutoHeight());

      info.setLayoutSize(new Dimension(5, 5));
      assertNotNull(info.resolveCardTitle(false, true), "no room at all");
   }

   @Test
   void aNormalTextHasNoBox() {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertNull(info.getCardBox());
      assertNull(info.resolveCardTitle(false, false));
   }

   private static KpiCardBox box(Set<Side> sides, int thickness, Dimension size, int border) {
      return card(sides, thickness, border).getCardBox(size, false);
   }

   private static TextVSAssemblyInfo card(Set<Side> sides, int thickness, int border) {
      KpiCard card = new KpiCard();
      card.setStripes(sides);
      card.setStripeWidth(thickness);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      int line = border == 0 ? StyleConstants.NO_BORDER :
         border == 1 ? StyleConstants.THIN_LINE : StyleConstants.THICK_LINE;
      border(info, new Insets(line, line, line, line));
      return info;
   }

   private static void border(TextVSAssemblyInfo info, Insets lines) {
      info.getFormat().getUserDefinedFormat().setBordersValue(lines);
      info.getFormat().getUserDefinedFormat().setBorderColorsValue(
         new BorderColors(Color.GRAY, Color.GRAY, Color.GRAY, Color.GRAY));
   }

   private static Color fill(String background, int alpha, Color accent, boolean dark) {
      TextVSAssemblyInfo info = card(sides(""), 4, 1);
      info.getKpiCard().setTinted(true);
      info.getKpiCard().setAccent(accent);
      VSCompositeFormat format = info.getFormat();

      if(background != null) {
         format.getUserDefinedFormat().setBackgroundValue(background);
         format.getUserDefinedFormat().setAlphaValue(alpha);
      }

      return info.getCardBox(new Dimension(220, 100), dark).fill();
   }

   private static void assertNear(int expected, Color actual) {
      for(int shift : new int[] { 16, 8, 0 }) {
         assertEquals(expected >> shift & 0xFF, actual.getRGB() >> shift & 0xFF, 2,
                      Integer.toHexString(expected) + " " + actual);
      }

      assertEquals(255, actual.getAlpha());
   }

   private static Set<Side> sides(String letters) {
      EnumSet<Side> sides = EnumSet.noneOf(Side.class);

      for(Side side : Side.values()) {
         if(!"none".equals(letters) && letters.indexOf(side.name().charAt(0)) >= 0) {
            sides.add(side);
         }
      }

      return sides;
   }

   // the pixels some stripe covers
   private static int area(KpiCardBox box) {
      int count = 0;

      for(int x = 0; x < box.size().width; x++) {
         for(int y = 0; y < box.size().height; y++) {
            int px = x;
            int py = y;

            if(box.stripes().values().stream().anyMatch(stripe -> stripe.contains(px, py))) {
               count++;
            }
         }
      }

      return count;
   }
}
