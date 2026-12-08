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

import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82588: the upright texture patterns are only for a modern chart. The classic PATTERN_n
 * singletons keep their diagonal stripes, and a frame hands out the upright counterpart only
 * after its modern flag is set.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class TexturePatternModeTest {
   private static GTexture[] legacy() {
      return new GTexture[] {
         GTexture.PATTERN_0, GTexture.PATTERN_1, GTexture.PATTERN_2, GTexture.PATTERN_3,
         GTexture.PATTERN_4, GTexture.PATTERN_5, GTexture.PATTERN_6, GTexture.PATTERN_7,
         GTexture.PATTERN_8, GTexture.PATTERN_9, GTexture.PATTERN_10, GTexture.PATTERN_11,
         GTexture.PATTERN_12, GTexture.PATTERN_13, GTexture.PATTERN_14, GTexture.PATTERN_15,
         GTexture.PATTERN_16, GTexture.PATTERN_17, GTexture.PATTERN_18, GTexture.PATTERN_19 };
   }

   /** The share of ink pixels whose down-right and up-right neighbours are ink too. */
   private static double[] diagonalShare(GTexture texture) {
      BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.BLACK);
      texture.paint(g, new Rectangle2D.Double(10, 10, 80, 80));
      g.dispose();
      int ink = 0;
      int dr = 0;
      int ur = 0;

      for(int y = 12; y < 88; y++) {
         for(int x = 12; x < 88; x++) {
            if(isInk(img.getRGB(x, y))) {
               ink++;
               dr += isInk(img.getRGB(x + 1, y + 1)) ? 1 : 0;
               ur += isInk(img.getRGB(x + 1, y - 1)) ? 1 : 0;
            }
         }
      }

      assertTrue(ink > 0, "the texture draws nothing");
      return new double[] { (double) dr / ink, (double) ur / ink };
   }

   private static boolean isInk(int rgb) {
      return ((rgb >> 16) & 0xFF) < 0x80 && (rgb >>> 24) != 0;
   }

   @Test
   void theClassicSingletonsAreTheDiagonalStripes() {
      // the 20 classic patterns lean one way: the diagonal neighbours differ a lot
      double sum = 0;

      for(GTexture t : legacy()) {
         double[] d = diagonalShare(t);
         sum += Math.abs(d[0] - d[1]);
      }

      assertTrue(sum / 20 > 0.4, "classic patterns are diagonal stripes, avg " + sum / 20);
      // pattern 3 is the 135 degree thick stripe of the original definition
      double[] p3 = diagonalShare(GTexture.PATTERN_3);
      assertTrue(Math.abs(p3[0] - p3[1]) > 0.5, "pattern 3 " + p3[0] + " " + p3[1]);
   }

   @Test
   void theModernCounterpartsAreUpright() {
      double sum = 0;

      for(GTexture t : legacy()) {
         double[] d = diagonalShare(GTexture.modernOf(t));
         sum += Math.abs(d[0] - d[1]);
      }

      assertTrue(sum / 20 < 0.05, "modern patterns have no diagonal, avg " + sum / 20);
   }

   @Test
   void theMappingIsByReferenceAndOneToOne() {
      GTexture[] all = legacy();

      for(int i = 0; i < all.length; i++) {
         GTexture modern = GTexture.modernOf(all[i]);
         assertNotSame(all[i], modern);
         assertNotEquals(all[i], modern);
         assertSame(modern, GTexture.modernOf(all[i]));
         assertEquals(i, GTexture.getPatternIndex(all[i]));
         assertEquals(i, GTexture.getPatternIndex(modern));
         assertSame(all[i], GTexture.legacyOf(modern));
         // a modern pattern maps to itself
         assertSame(modern, GTexture.modernOf(modern));
      }
   }

   @Test
   void aTextureBuiltFromTheSameLinesIsNotMapped() {
      // the left tilt frame builds a texture that equals the classic PATTERN_12 (gap 3, width 1,
      // 135 degrees); it is not the singleton, so it must stay as it is
      GTexture same = new GTexture(3, 3 * Math.PI / 4, 1);
      assertEquals(GTexture.PATTERN_12, same);
      assertSame(same, GTexture.modernOf(same));
      assertEquals(-1, GTexture.getPatternIndex(same));

      LeftTiltTextureFrame tilt = new LeftTiltTextureFrame();
      tilt.setScale(new LinearScale(0, 100));
      tilt.setModernPatterns(true);
      GTexture t = tilt.getTexture((Object) 85);
      assertEquals(-1, GTexture.getPatternIndex(t));
      // Bug #83518: a tilt frame in a modern chart hands out a generated line tile, which is
      // never one of the built-in textures
      assertEquals(GTexture.Kind.LEFT_TILT, t.getKind());
      assertNotEquals(GTexture.PATTERN_12, t);

      // flag off: the classic texture, equal to PATTERN_12 but not the singleton
      tilt.setModernPatterns(false);
      GTexture classic = tilt.getTexture((Object) 85);
      assertEquals(-1, GTexture.getPatternIndex(classic));
      assertEquals(GTexture.PATTERN_12, classic, "a classic tilt frame keeps its stripes");
   }

   @Test
   void staticFrameIsClassicUntilTheFlagIsSet() {
      StaticTextureFrame frame = new StaticTextureFrame(GTexture.PATTERN_3);
      frame.setNegativeTexture(GTexture.PATTERN_4);

      assertFalse(frame.isModernPatterns());
      assertSame(GTexture.PATTERN_3, frame.getTexture((Object) 1));
      assertSame(GTexture.PATTERN_4, frame.getTexture((Object) (-1)));

      frame.setModernPatterns(true);
      assertSame(GTexture.modernOf(GTexture.PATTERN_3), frame.getTexture((Object) 1));
      assertSame(GTexture.modernOf(GTexture.PATTERN_4), frame.getTexture((Object) (-1)));
      // a clone keeps the mode
      assertTrue(((StaticTextureFrame) frame.clone()).isModernPatterns());
   }

   @Test
   void staticFrameBoundToANumberMapsThePatternByIndex() {
      StaticTextureFrame frame = new StaticTextureFrame("n");
      assertSame(GTexture.PATTERN_5, frame.getTexture((Object) 5));
      frame.setModernPatterns(true);
      assertSame(GTexture.modernOf(GTexture.PATTERN_5), frame.getTexture((Object) 5));
   }

   @Test
   void staticFrameWithNoTextureStaysSolid() {
      StaticTextureFrame frame = new StaticTextureFrame();
      frame.setModernPatterns(true);
      assertNull(frame.getTexture((Object) 1));
   }

   private static DefaultDataSet column(String name, Object... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { name };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      return new DefaultDataSet(rows);
   }

   @Test
   void categoricalFrameMapsEveryWayItHandsOutATexture() {
      CategoricalTextureFrame frame = new CategoricalTextureFrame("g");
      frame.init(column("g", "A", "B", "C"));
      frame.setTexture("B", GTexture.PATTERN_7);
      frame.setDefaultTexture(GTexture.PATTERN_9);

      assertSame(GTexture.PATTERN_0, frame.getTexture((Object) "A"));
      assertSame(GTexture.PATTERN_7, frame.getTexture((Object) "B"));
      assertSame(GTexture.PATTERN_2, frame.getTexture(2));

      frame.setModernPatterns(true);
      assertSame(GTexture.modernOf(GTexture.PATTERN_0), frame.getTexture((Object) "A"));
      assertSame(GTexture.modernOf(GTexture.PATTERN_7), frame.getTexture((Object) "B"));
      assertSame(GTexture.modernOf(GTexture.PATTERN_2), frame.getTexture(2));
      // the data cell path
      assertSame(GTexture.modernOf(GTexture.PATTERN_0),
                 frame.getTexture(column("g", "A"), "g", 0));
   }

   @Test
   void categoricalDefaultTextureIsMappedWhenThereIsNoScale() {
      CategoricalTextureFrame frame = new CategoricalTextureFrame("g");
      frame.setDefaultTexture(GTexture.PATTERN_9);
      assertSame(GTexture.PATTERN_9, frame.getTexture((Object) "x"));
      frame.setModernPatterns(true);
      assertSame(GTexture.modernOf(GTexture.PATTERN_9), frame.getTexture((Object) "x"));
   }

   @Test
   void categoricalFrameKeepsAnUnmappedTextureAsItIs() {
      CategoricalTextureFrame frame = new CategoricalTextureFrame("g");
      frame.init(column("g", "A"));
      GTexture own = new GTexture(4, Math.PI / 3, 1);
      frame.setTexture("A", own);
      frame.setModernPatterns(true);
      assertSame(own, frame.getTexture((Object) "A"));
   }

   @Test
   void stackedFrameSetsEveryFrameItDelegatesTo() {
      DefaultDataSet data = column("g", "A", "B");
      CategoricalTextureFrame f1 = new CategoricalTextureFrame("g");
      CategoricalTextureFrame d = new CategoricalTextureFrame("g");
      f1.setTexture((Object) "A", GTexture.PATTERN_1);
      d.setTexture((Object) "A", GTexture.PATTERN_3);
      StackedMeasuresTextureFrame s = new StackedMeasuresTextureFrame(d);
      s.setFrame("m1", f1);

      assertSame(GTexture.PATTERN_1, s.getTexture(data, "m1", 0));
      assertSame(GTexture.PATTERN_3, s.getTexture(data, "m2", 0));

      s.setModernPatterns(true);
      assertTrue(f1.isModernPatterns());
      assertTrue(d.isModernPatterns());
      assertSame(GTexture.modernOf(GTexture.PATTERN_1), s.getTexture(data, "m1", 0));
      assertSame(GTexture.modernOf(GTexture.PATTERN_3), s.getTexture(data, "m2", 0));

      // a frame added after the flag is set follows it
      CategoricalTextureFrame f2 = new CategoricalTextureFrame("g");
      f2.setTexture((Object) "A", GTexture.PATTERN_2);
      s.setFrame("m3", f2);
      assertTrue(f2.isModernPatterns());
      assertSame(GTexture.modernOf(GTexture.PATTERN_2), s.getTexture(data, "m3", 0));
   }
}
