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
package inetsoft.graph.element;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A funnel stage that draws the funnel's own colour is mixed toward the card, one step per
 * stage below the top, never more than the floor.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IntervalStageStepTest {
   @Test
   void noStepByDefault() {
      IntervalElement elem = new IntervalElement("Stage", "Count");

      assertNull(elem.getStageStepBase());
      assertNull(elem.getStageStepCard());
      assertSame(BLUE, elem.getStageColor(BLUE, 3, 5));

      elem.setStageStep(BLUE, null);
      assertSame(BLUE, elem.getStageColor(BLUE, 3, 5));

      elem.setStageStep(null, LIGHT_CARD);
      assertSame(BLUE, elem.getStageColor(BLUE, 3, 5));
      assertNull(elem.getStageColor(null, 3, 5));
   }

   @Test
   void theTopStageKeepsItsColour() {
      assertSame(BLUE, step(LIGHT_CARD).getStageColor(BLUE, 0, 5));
   }

   @Test
   void aSingleStageKeepsItsColour() {
      assertSame(BLUE, step(LIGHT_CARD).getStageColor(BLUE, 0, 1));
   }

   @Test
   void aSmallFunnelSteps13PercentAStage() {
      IntervalElement elem = step(LIGHT_CARD);

      assertColor(new Color(0x3E9DFE), elem.getStageColor(BLUE, 1, 3));
      assertColor(new Color(0x5EAAFC), elem.getStageColor(BLUE, 2, 3));
   }

   @Test
   void fiveStagesEndAtTheFloor() {
      IntervalElement elem = step(LIGHT_CARD);

      assertColor(new Color(0x399CFE), elem.getStageColor(BLUE, 1, 5));
      assertColor(new Color(0x56A7FD), elem.getStageColor(BLUE, 2, 5));
      assertColor(new Color(0x6FB2FB), elem.getStageColor(BLUE, 3, 5));
      assertColor(FLOOR_LIGHT, elem.getStageColor(BLUE, 4, 5));
   }

   @Test
   void eightStagesEndAtTheSameFloor() {
      assertColor(FLOOR_LIGHT, step(LIGHT_CARD).getStageColor(BLUE, 7, 8));
      assertColor(FLOOR_DARK, step(DARK_CARD, BLUE_DARK).getStageColor(BLUE_DARK, 7, 8));
      assertColor(FLOOR_DARK, step(DARK_CARD, BLUE_DARK).getStageColor(BLUE_DARK, 4, 5));
   }

   @Test
   void theLastStageKeepsContrastAgainstTheCard() {
      for(int count : new int[] { 5, 8, 20 }) {
         Color light = step(LIGHT_CARD).getStageColor(BLUE, count - 1, count);
         Color dark = step(DARK_CARD, BLUE_DARK).getStageColor(BLUE_DARK, count - 1, count);

         assertTrue(contrast(light, LIGHT_CARD) >= 1.65, count + " light " + contrast(light, LIGHT_CARD));
         assertTrue(contrast(dark, DARK_CARD) >= 2.45, count + " dark " + contrast(dark, DARK_CARD));
      }
   }

   @Test
   void noTwoStagesShareAColour() {
      IntervalElement elem = step(LIGHT_CARD);
      Set<Integer> seen = new HashSet<>();

      for(int i = 0; i < 12; i++) {
         assertTrue(seen.add(elem.getStageColor(BLUE, i, 12).getRGB()), "stage " + i);
      }
   }

   @Test
   void aStagePastTheLastStaysAtTheFloor() {
      assertColor(FLOOR_LIGHT, step(LIGHT_CARD).getStageColor(BLUE, 9, 5));
   }

   @Test
   void anotherColourDrawsAsIs() {
      IntervalElement elem = step(LIGHT_CARD);
      Color highlight = new Color(0xFF00FF);

      assertSame(highlight, elem.getStageColor(highlight, 3, 5));
   }

   @Test
   void alphaIsKept() {
      Color translucent = new Color(0x04, 0x90, 0xFF, 128);
      Color stepped = step(LIGHT_CARD).getStageColor(translucent, 4, 5);

      assertEquals(128, stepped.getAlpha());
      assertColor(FLOOR_LIGHT, stepped);
   }

   @Test
   void equalsContentAndCloneCoverTheStep() {
      IntervalElement plain = new IntervalElement("Stage", "Count");
      IntervalElement stepped = step(LIGHT_CARD);

      assertTrue(stepped.equalsContent(step(LIGHT_CARD)));
      assertFalse(stepped.equalsContent(plain));
      assertFalse(stepped.equalsContent(step(DARK_CARD)));
      assertFalse(stepped.equalsContent(step(LIGHT_CARD, BLUE_DARK)));

      IntervalElement clone = (IntervalElement) stepped.clone();
      assertEquals(BLUE, clone.getStageStepBase());
      assertEquals(LIGHT_CARD, clone.getStageStepCard());
      assertTrue(stepped.equalsContent(clone));
   }

   private static IntervalElement step(Color card) {
      return step(card, BLUE);
   }

   private static IntervalElement step(Color card, Color base) {
      IntervalElement elem = new IntervalElement("Stage", "Count");
      elem.setStageStep(base, card);
      return elem;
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

   private static double linear(int v) {
      double c = v / 255.0;
      return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
   }

   // each channel within 1 for rounding
   private static void assertColor(Color expected, Color actual) {
      String msg = String.format("expected #%06X, got #%06X", expected.getRGB() & 0xFFFFFF,
                                 actual.getRGB() & 0xFFFFFF);
      assertEquals(expected.getRed(), actual.getRed(), 1, msg);
      assertEquals(expected.getGreen(), actual.getGreen(), 1, msg);
      assertEquals(expected.getBlue(), actual.getBlue(), 1, msg);
   }

   private static final Color BLUE = new Color(0x0490FF);
   private static final Color BLUE_DARK = new Color(0x4FA5FF);
   private static final Color LIGHT_CARD = new Color(0xECEBE9);
   private static final Color DARK_CARD = new Color(0x313034);
   private static final Color FLOOR_LIGHT = new Color(0x85BCF9);
   private static final Color FLOOR_DARK = new Color(0x466E9E);
}
