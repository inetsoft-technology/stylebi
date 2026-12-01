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

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.aesthetic.GradientColorFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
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

import static inetsoft.graph.guide.legend.LegendTestSupport.graph;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The colour band of a gradient legend is painted as 1px columns from the band's x, which can
 * fall on a half pixel. With antialiasing each pixel then gets two half-covered columns, so an
 * opaque band reads about 0.75 and a 0.8 band about 0.64. With the crisp band flag each column
 * covers whole pixels and the band reads its own alpha; without it the band paints as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ColorLegendBandPixelTest {
   @Test
   void theFlagIsOffByDefault() {
      assertFalse(new EGraph().isLegendCrispBand());
   }

   @Test
   void aCrispOpaqueBandOnAHalfPixelReadsOpaque() {
      Painted band = paint(true, null);

      for(int x = band.first(); x <= band.last(); x++) {
         assertEquals(INK.getRGB(), band.image().getRGB(x, band.row()), "x=" + x);
      }
   }

   @Test
   void aCrispBandCoversAsManyPixelsAsItsWidth() {
      Painted band = paint(true, null);

      assertEquals((int) band.bounds().getWidth(), inkedPixels(band));
   }

   @Test
   void aCrispTranslucentBandReadsItsAlpha() {
      Painted band = paint(true, 0.8);

      for(int x = band.first(); x <= band.last(); x++) {
         assertEquals(0.8, alpha(band, x), 0.01, "x=" + x);
      }
   }

   @Test
   void aClassicOpaqueBandKeepsTodaysBlend() {
      Painted band = paint(false, null);

      for(int x = band.first(); x <= band.last(); x++) {
         assertEquals(0.75, alpha(band, x), 0.03, "x=" + x);
      }

      // the half-covered pixel at each end
      assertEquals((int) band.bounds().getWidth() + 1, inkedPixels(band));
   }

   @Test
   void aClassicTranslucentBandKeepsTodaysBlend() {
      Painted band = paint(false, 0.8);

      for(int x = band.first(); x <= band.last(); x++) {
         assertEquals(0.64, alpha(band, x), 0.03, "x=" + x);
      }
   }

   @Test
   void theFlagKeepsTheBandBounds() {
      assertEquals(paint(false, null).bounds(), paint(true, null).bounds());
   }

   private record Painted(BufferedImage image, Rectangle2D bounds, int row, int first, int last) {
   }

   // the band of a right legend whose x lies on a half pixel, painted with antialiasing on white
   private static Painted paint(boolean crisp, Double elementAlpha) {
      DefaultDataSet data = new DefaultDataSet(new Object[][] { { "m" }, { 1.0 }, { 5.0 } });
      GradientColorFrame frame = new GradientColorFrame("m");
      frame.setFromColor(INK);
      frame.setToColor(INK);
      frame.init(data);
      EGraph graph = graph(GraphConstants.RIGHT);
      graph.setLegendCrispBand(crisp);

      if(elementAlpha != null) {
         PointElement elem = new PointElement("m", "m");
         elem.setColorFrame(frame);
         elem.setHint(GraphElement.HINT_ALPHA, elementAlpha);
         graph.addElement(elem);
      }

      Legend legend = Legend.createLegend(frame, graph);
      legend.setBounds(0.5, 40, 150, 60);
      legend.layout();
      ColorLegendBand band = band(legend);
      Rectangle2D bounds = band.getBounds();
      assertEquals(0.5, bounds.getX() % 1, 1e-9, "premise: the band starts on a half pixel");

      BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = image.createGraphics();
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, 200, 200);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      band.paint(g);
      g.dispose();

      // the band fills from TOP_PADDING below its y
      int row = (int) (bounds.getY() - 5 + bounds.getHeight() / 2);
      int first = (int) Math.ceil(bounds.getX()) + 1;
      int last = (int) Math.floor(bounds.getMaxX()) - 2;
      return new Painted(image, bounds, row, first, last);
   }

   private static ColorLegendBand band(Legend legend) {
      for(int i = 0; i < legend.getVisualCount(); i++) {
         if(legend.getVisual(i) instanceof ColorLegendBand band) {
            return band;
         }
      }

      return fail("premise: the legend has a band");
   }

   // the coverage of the ink over white, read from the red channel
   private static double alpha(Painted band, int x) {
      int red = new Color(band.image().getRGB(x, band.row())).getRed();
      return (255.0 - red) / (255 - INK.getRed());
   }

   private static int inkedPixels(Painted band) {
      int count = 0;

      for(int x = 0; x < band.image().getWidth(); x++) {
         if((band.image().getRGB(x, band.row()) & 0xFFFFFF) != 0xFFFFFF) {
            count++;
         }
      }

      return count;
   }

   private static final Color INK = new Color(50, 76, 74);
}
