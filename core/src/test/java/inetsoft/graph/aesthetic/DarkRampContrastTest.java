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
package inetsoft.graph.aesthetic;

import inetsoft.graph.internal.GTool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.awt.Color;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85036: on a dark card the dark stops of Teal and Amber run from a faint lowest value to
 * a bright highest one.
 */
@Tag("core")
class DarkRampContrastTest {
   static Stream<HouseSequentialColorFrame> ramps() {
      return Stream.of(new TealColorFrame(), new AmberColorFrame());
   }

   @ParameterizedTest
   @MethodSource("ramps")
   void contrastRisesWithTheValue(HouseSequentialColorFrame ramp) {
      assertTrue(contrast(ramp.getColor(1.0), CARD) < contrast(ramp.getColor(0.0), CARD),
                 "premise: the light stops fall on a dark card");
      ramp.setDark(true);

      for(int i = 1; i <= 50; i++) {
         assertTrue(contrast(ramp.getColor(i / 50.0), CARD) >
                       contrast(ramp.getColor((i - 1) / 50.0), CARD), "sample " + i);
      }

      double max = 0;

      for(int i = 0; i <= 1000; i++) {
         double ratio = contrast(ramp.getColor(i / 1000.0), CARD);
         assertTrue(ratio >= max - 0.03, "8-bit rounding only, sample " + i);
         max = Math.max(max, ratio);
      }
   }

   // bars and treemap cells are opaque, points draw at 0.8; Excel has its own card colour
   @ParameterizedTest
   @MethodSource("ramps")
   void bothEndsAreReadable(HouseSequentialColorFrame ramp) {
      ramp.setDark(true);

      for(Color card : new Color[] { CARD, EXCEL_CARD }) {
         Color low = ramp.getColor(0.0);
         Color high = ramp.getColor(1.0);
         assertTrue(contrast(low, card) >= 1.6, "lowest bar " + contrast(low, card));
         assertTrue(contrast(high, card) >= 3, "highest bar " + contrast(high, card));
         assertTrue(contrast(over(low, 0.8, card), card) >= 1.48, "lowest point");
         assertTrue(contrast(over(high, 0.8, card), card) >= 3, "highest point");
      }
   }

   @ParameterizedTest
   @MethodSource("ramps")
   void aLabelOnAMarkIsReadable(HouseSequentialColorFrame ramp) {
      ramp.setDark(true);

      for(int i = 0; i <= 1000; i++) {
         Color fill = ramp.getColor(i / 1000.0);
         double ratio = contrast(GTool.getTextColor(fill, true), fill);
         assertTrue(ratio >= 4.5, "label contrast " + ratio + " at sample " + i);
      }
   }

   private static Color over(Color c, double alpha, Color back) {
      return new Color((int) Math.round(c.getRed() * alpha + back.getRed() * (1 - alpha)),
                       (int) Math.round(c.getGreen() * alpha + back.getGreen() * (1 - alpha)),
                       (int) Math.round(c.getBlue() * alpha + back.getBlue() * (1 - alpha)));
   }

   private static double contrast(Color a, Color b) {
      double la = GTool.getLuminance(a);
      double lb = GTool.getLuminance(b);
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   private static final Color CARD = new Color(0x313034);
   private static final Color EXCEL_CARD = new Color(0x252428);
}
