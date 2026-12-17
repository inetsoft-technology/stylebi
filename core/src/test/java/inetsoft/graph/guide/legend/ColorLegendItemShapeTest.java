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
package inetsoft.graph.guide.legend;

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * A color legend item draws its optional shape instead of the default rectangle.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ColorLegendItemShapeTest {
   // see LegendItemLabelAlignmentTest: GTool.drawString asks SVGSupport whether g is SVG
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void itemWithShape_paintsShapeInsteadOfRectangle() {
      GShape shape = mock(GShape.class);
      ColorLegendItem item = paint(new ColorLegendItem("A", "A", frame(), shape));

      assertSame(shape, item.getSymbolShape());
      int size = item.getSymbolSize();
      // the same box as the default square swatch
      verify(shape).paint(any(Graphics2D.class), anyDouble(), anyDouble(),
                          org.mockito.ArgumentMatchers.eq((double) size),
                          org.mockito.ArgumentMatchers.eq((double) size));
   }

   @Test
   void itemWithoutShape_keepsRectangle() {
      // the 3-arg constructor paints the default rectangle without error
      assertNull(paint(new ColorLegendItem("A", "A", frame())).getSymbolShape());
   }

   private static VisualFrame frame() {
      DefaultDataSet data = new DefaultDataSet(new Object[][]{ { "Status" }, { "A" } });
      VisualFrame frame = new CategoricalColorFrame("Status");
      frame.init(data);
      return frame;
   }

   private static ColorLegendItem paint(ColorLegendItem item) {
      item.setBounds(0, 10, 120, item.getPreferredHeight());
      item.layout();
      BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         item.paint(g);
      }
      finally {
         g.dispose();
      }

      return item;
   }
}
