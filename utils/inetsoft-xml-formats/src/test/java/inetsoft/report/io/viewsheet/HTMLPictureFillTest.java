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
package inetsoft.report.io.viewsheet;

import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The picture of an assembly in an HTML file holds the assembly's fill, so the page adds none.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class HTMLPictureFillTest {
   @Test
   void aChartsTranslucentFillIsPaintedOnce() throws Exception {
      fill(chart.info());
      assertFilledOnce(TitleRunScriptFixture.CHART);
   }

   @Test
   void aContainersFillIsUnderItsImageOnly() throws Exception {
      BufferedImage image = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
      ByteArrayOutputStream png = new ByteArrayOutputStream();
      ImageIO.write(image, "png", png);
      chart.vs().addUploadedImage("clear.png", png.toByteArray());
      GroupContainerVSAssembly container = new GroupContainerVSAssembly(chart.vs(), "Group1");
      GroupContainerVSAssemblyInfo info =
         (GroupContainerVSAssemblyInfo) container.getVSAssemblyInfo();
      info.setBackgroundImage(ImageVSAssemblyInfo.UPLOADED_IMAGE + "clear.png");
      info.setPixelOffset(new Point(20, 500));
      info.setPixelSize(new Dimension(200, 100));
      fill(info);
      chart.vs().addAssembly(container);
      chart.vs().layout();
      assertFilledOnce("Group1");
   }

   private static void fill(VSAssemblyInfo info) {
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setBackground(new Color(170, 170, 170));
      format.setAlpha(15);
      format.setRoundCorner(8);
      assertEquals(ALPHA, info.getFormat().getBackground().getAlpha(), 1, "premise");
   }

   private void assertFilledOnce(String name) throws Exception {
      Matcher tag = Pattern.compile(
         "<img id='" + name + "' style='([^']*)' src='data:image/png;base64,([^']*)'")
         .matcher(html());
      assertTrue(tag.find(), "premise: the picture of " + name);
      BufferedImage picture = ImageIO.read(
         new ByteArrayInputStream(Base64.getDecoder().decode(tag.group(2))));
      int alpha = picture.getRGB(picture.getWidth() / 2, 3) >>> 24;

      assertEquals(ALPHA, alpha, 1, "premise: the picture holds the fill");
      assertFalse(tag.group(1).contains("background"), tag.group(1));
      assertTrue(tag.group(1).contains("border-radius:8px;"), tag.group(1));
   }

   private String html() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      VSExporter exporter = AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_HTML, PortalThemesManager.getColorTheme(), out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toString(StandardCharsets.UTF_8);
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);

   // 15% of 255
   private static final int ALPHA = 38;
}
