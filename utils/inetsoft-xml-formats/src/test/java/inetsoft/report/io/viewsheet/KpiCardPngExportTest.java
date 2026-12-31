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

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A KPI card in a PNG, measured in pixels, and in the CSV files, which have no texts.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardPngExportTest {
   @Test
   void theFrameLiesOnThePageWithItsRoundCorners() throws Exception {
      chart.vs().getVSAssemblyInfo().getFormat().getUserDefinedFormat()
         .setBackgroundValue("#1C1B1F");
      TextVSAssembly card = sheet.full(
         "Card1", new Rectangle(40, 60, 220, 100), VizMark.MODERN_DARK, c -> {
            c.setStripes(EnumSet.allOf(Side.class));
            c.setStripeWidth(4);
         });
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setRoundCornerValue(20);
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(
         sheet.export(FileFormatInfo.EXPORT_TYPE_PNG)));
      Rectangle box = null;

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            if((image.getRGB(x, y) & 0xFFFFFF) == 0x4FA5FF) {
               box = box == null ? new Rectangle(x, y, 1, 1) :
                  box.union(new Rectangle(x, y, 1, 1));
            }
         }
      }

      assertNotNull(box, "premise: the stripes are drawn");
      assertEquals(new Dimension(220, 100), box.getSize());
      assertNear(0x1C1B1F, image.getRGB(box.x, box.y));
      assertNear(0x1C1B1F, image.getRGB(box.x + 219, box.y + 99));
      assertNear(0x4FA5FF, image.getRGB(box.x + 3, box.y + 50));
      // the page under one coat of 15 % of AAAAAA
      assertNear(0x313034, image.getRGB(box.x + 5, box.y + 50));
   }

   @Test
   void theCsvIsThatOfANormalText() throws Exception {
      sheet.twin();
      byte[] twin = sheet.export(FileFormatInfo.EXPORT_TYPE_CSV);
      sheet.remove();
      sheet.card();

      assertArrayEquals(twin, sheet.export(FileFormatInfo.EXPORT_TYPE_CSV));
   }

   private static void assertNear(int expected, int actual) {
      for(int shift = 0; shift < 24; shift += 8) {
         assertTrue(Math.abs((expected >> shift & 0xFF) - (actual >> shift & 0xFF)) <= 2,
                    Integer.toHexString(expected) + " but was " + Integer.toHexString(actual));
      }
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
