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
package inetsoft.graph.guide.legend;

import inetsoft.graph.aesthetic.GridTextureFrame;
import inetsoft.graph.aesthetic.LeftTiltTextureFrame;
import inetsoft.graph.aesthetic.LinearTextureFrame;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83518 (A7): the legend item of a Linear texture frame paints the swatch form of the
 * generated tile: k lines per direction, k = 1..4 at r = 0, 1/3, 2/3, 1, in both outline shapes
 * of the legend symbol; the same rule at S = 12 as the picker strip. Offsets are from the issue,
 * section 3.5 (S = 12: d = 5; 3, 7; 2, 5, 8; 1, 4, 6, 9).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TextureLegendItemLinearSwatchTest {
   private static final int SCALE = 2;
   private static final int[][] D = { { 5 }, { 3, 7 }, { 2, 5, 8 }, { 1, 4, 6, 9 } };

   private static LinearTextureFrame frame(LinearTextureFrame frame, boolean round) {
      frame.setScale(new LinearScale(0, 300));
      frame.setModernPatterns(true);
      frame.getLegendSpec().setSymbolRoundCorners(round);
      return frame;
   }

   private static BufferedImage paint(LinearTextureFrame frame, double value) {
      TextureLegendItem item = new TextureLegendItem("v", value, frame);
      item.setSymbolColor(Color.black);
      BufferedImage img = new BufferedImage(60 * SCALE, 60 * SCALE, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.scale(SCALE, SCALE);
      item.paintSymbol(g, 10, 10);
      g.dispose();
      return img;
   }

   private static boolean dark(BufferedImage img, double x, double y) {
      int argb = img.getRGB((int) Math.floor(x * SCALE), (int) Math.floor(y * SCALE));
      return (argb >>> 24) > 200 && (argb & 0xff) < 100;
   }

   private static int countRuns(BufferedImage img, double fixed, boolean horizontalScan) {
      int runs = 0;
      boolean in = false;

      // inside the 1 px outline of the swatch at (10, 10, 12, 12)
      for(int i = 0; i < 10 * SCALE; i++) {
         double t = 11 + i / (double) SCALE;
         boolean d = horizontalScan ? dark(img, t, fixed) : dark(img, fixed, t);

         if(d && !in) {
            runs++;
         }

         in = d;
      }

      return runs;
   }

   @Test
   @DisplayName("A7 the legend of a Grid frame at S = 12 shows k = 1, 2, 3, 4 lines per direction, in both outline shapes")
   void gridLegend() {
      // values 0, 100, 200, 300 on a 0..300 scale: r = 0, 1/3, 2/3, 1
      for(boolean round : new boolean[] { true, false }) {
         GridTextureFrame frame = (GridTextureFrame) frame(new GridTextureFrame(), round);
         // clear of the other direction's lines and of the outline and band
         double[] scan = { 13, 13, 14, 14 };

         for(int i = 0; i < 4; i++) {
            BufferedImage img = paint(frame, 100.0 * i);
            // a vertical scan crosses the horizontal lines; a horizontal scan the vertical ones
            assertEquals(D[i].length, countRuns(img, scan[i], false),
                         "horizontal lines, round " + round + " step " + i);
            assertEquals(D[i].length, countRuns(img, scan[i], true),
                         "vertical lines, round " + round + " step " + i);
         }
      }
   }

   @Test
   @DisplayName("A7 Left Tilt legend: horizontal lines only; the lowest step is not blank")
   void leftTiltLegend() {
      LeftTiltTextureFrame frame = (LeftTiltTextureFrame) frame(new LeftTiltTextureFrame(), true);
      BufferedImage low = paint(frame, 0);

      // k = 1: one horizontal line at d = 5, centred 16 (22 - 1 - 5); no vertical line
      assertTrue(dark(low, 16, 16));
      assertFalse(dark(low, 13, 13));
      assertEquals(1, countRuns(low, 13, false));
      // no vertical line: a horizontal scan between the lines crosses nothing
      assertEquals(0, countRuns(low, 13, true));
   }
}
