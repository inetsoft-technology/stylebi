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
package inetsoft.report.gui.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The fill of an exported chart is as large as the chart, so each of its corners is rounded.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartBackgroundTest {
   @ParameterizedTest
   @CsvSource({ "20,1", "0,1", "20,2", "0,2" })
   void theFillEndsAtTheChartsCorners(int radius, int scale) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setPixelSize(new Dimension(200, 120));
      info.getFormat().getUserDefinedFormat().setBackground(Color.RED);
      info.getFormat().getUserDefinedFormat().setRoundCorner(radius);
      VSChart chart = new VSChart(vs);
      chart.setAssemblyInfo(info);
      chart.setDpiScale(scale);
      int right = 200 * scale - 1;
      int bottom = 120 * scale - 1;
      // larger than the chart
      BufferedImage image =
         new BufferedImage(right + 30, bottom + 30, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      chart.drawBackground(g);
      g.dispose();

      int corner = radius == 0 ? RED : 0;
      assertEquals(corner, image.getRGB(0, 0), "top left");
      assertEquals(corner, image.getRGB(right, 0), "top right");
      assertEquals(corner, image.getRGB(0, bottom), "bottom left");
      assertEquals(corner, image.getRGB(right, bottom), "bottom right");
      assertEquals(RED, image.getRGB(right / 2, 0), "top");
      assertEquals(RED, image.getRGB(right / 2, bottom), "bottom");
      assertEquals(RED, image.getRGB(0, bottom / 2), "left");
      assertEquals(RED, image.getRGB(right, bottom / 2), "right");
      assertEquals(0, image.getRGB(right + 5, bottom / 2), "past the right");
      assertEquals(0, image.getRGB(right / 2, bottom + 5), "past the bottom");
   }

   private static final int RED = Color.RED.getRGB();
}
