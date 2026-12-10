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

package inetsoft.web.viewsheet.controller;

import inetsoft.report.painter.CCWRotatePresenter;
import inetsoft.report.painter.PresenterPainter;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Viewer asks for the table cell presenter bitmap at the device pixel ratio times the
 * viewsheet zoom so that it is not upscaled (blurred). The default request stays 1x.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PresenterServiceTableScaleTest {
   @Test
   void defaultScaleKeepsLogicalSize() {
      BufferedImage image = paint(1);

      assertEquals(40, image.getWidth());
      assertEquals(120, image.getHeight());
   }

   @Test
   void scaleMultipliesImageSize() {
      BufferedImage image = paint(2);

      assertEquals(80, image.getWidth());
      assertEquals(240, image.getHeight());
   }

   @Test
   void scaleIsLimitedToSupportedRange() {
      assertEquals(40, paint(0).getWidth());
      assertEquals(40, paint(-2).getWidth());
      assertEquals(120, paint(10).getWidth());
   }

   @Test
   void scaleIsLimitedByImageArea() {
      // 1000 x 1000 at 3x would be 9M pixels, 2x is within the limit
      BufferedImage image = PresenterService.paintTableCell(
         null, null, null, null, 0, 100, 1000, 1000, 3);

      assertEquals(2000, image.getWidth());
      assertEquals(2000, image.getHeight());

      image = PresenterService.paintTableCell(
         null, null, null, null, 0, 100, 3000, 3000, 3);

      assertEquals(3000, image.getWidth());
   }

   @Test
   void unsupportedObjectGivesBlankImageOfScaledSize() {
      BufferedImage image = PresenterService.paintTableCell(
         "text", null, null, null, 0, 100, 40, 20, 2);

      assertEquals(80, image.getWidth());
      assertEquals(40, image.getHeight());
      assertEquals(0, inkPixels(image));
   }

   @Test
   void scaledPresenterPaintsTheSameLayoutAtHigherResolution() {
      int ink1 = inkPixels(paint(1));
      int ink2 = inkPixels(paint(2));

      assertTrue(ink1 > 0, "presenter is painted at 1x");
      // same glyphs on four times the pixels, not a smaller drawing in a larger image
      assertTrue(ink2 > ink1 * 2, "ink at 2x (" + ink2 + ") should be about 4x of 1x (" + ink1 + ")");
      assertTrue(ink2 < ink1 * 6, "ink at 2x (" + ink2 + ") should be about 4x of 1x (" + ink1 + ")");
   }

   @Test
   void imageIsDrawnAtTheScaledResolution() {
      BufferedImage source = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = source.createGraphics();
      g.setColor(Color.RED);
      g.fillRect(0, 0, 10, 10);
      g.dispose();

      BufferedImage image1 = PresenterService.paintTableCell(
         source, null, null, null, 0, 100, 20, 20, 1);
      BufferedImage image2 = PresenterService.paintTableCell(
         source, null, null, null, 0, 100, 20, 20, 2);

      assertEquals(100, inkPixels(image1));
      assertEquals(400, inkPixels(image2));
      assertEquals(40, image2.getWidth());
   }

   private BufferedImage paint(int scale) {
      PresenterPainter painter = new PresenterPainter("Net change, $", new CCWRotatePresenter());
      return PresenterService.paintTableCell(
         painter, null, new Font("Dialog", Font.PLAIN, 12), Color.BLACK, 0, 100, 40, 120, scale);
   }

   private int inkPixels(BufferedImage image) {
      int count = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            if((image.getRGB(x, y) >>> 24) != 0) {
               count++;
            }
         }
      }

      return count;
   }
}
