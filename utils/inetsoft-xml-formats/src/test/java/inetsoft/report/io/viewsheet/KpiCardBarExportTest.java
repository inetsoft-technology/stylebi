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
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.PdfContent;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import org.apache.poi.xslf.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The bar of a KPI card's target has the card's accent in every file. The card has nothing else in
 * that colour.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardBarExportTest {
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,false", "MODERN_LIGHT,true", "MODERN_DARK,false", "MODERN_DARK,true" })
   void theBarHasTheAccent(VizMark mark, boolean tinted) throws Exception {
      card(mark, tinted, ACCENT);
      assertBar(ACCENT, OWN);
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT", "MODERN_DARK" })
   void aCardWithoutAnAccentAndAnOwnColourAreAsBefore(VizMark mark) throws Exception {
      TextVSAssembly card = card(mark, false, null);
      Color usual = ProgressRun.defaultFill(mark == VizMark.MODERN_DARK);
      assertBar(usual, ACCENT);

      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      info.getKpiCard().setAccent(ACCENT);
      info.getRichTitle().getRun("target").setForeground(RunColor.fixed(OWN));
      assertBar(OWN, ACCENT);
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT", "MODERN_DARK" })
   void anAccentLikeTheTrackLeavesTheBarAsBefore(VizMark mark) throws Exception {
      boolean dark = mark == VizMark.MODERN_DARK;
      Color faint = new Color(dark ? 0x4A4A4E : 0xD8D6D2);
      card(mark, false, faint);
      assertBar(ProgressRun.defaultFill(dark), faint);
   }

   private void assertBar(Color drawn, Color absent) throws Exception {
      for(Output output : Output.values()) {
         assertTrue(output.shows(sheet, drawn), output + " has " + drawn);
         assertFalse(output.shows(sheet, absent), output + " has no " + absent);
      }

      chart.vs().getLayoutInfo().setPrintLayout(null);
   }

   private TextVSAssembly card(VizMark mark, boolean tinted, Color accent) throws Exception {
      return sheet.full("Card1", BOUNDS, mark, card -> {
         card.setIcon(null);
         card.setTrend(KpiCard.Trend.NONE);
         card.setTinted(tinted);
         card.setAccent(accent);
      });
   }

   private enum Output {
      PDF {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            return !new PdfContent(sheet.pdf(false)).fills(color).isEmpty();
         }
      },
      HTML {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            return new String(sheet.export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8)
               .contains("background:" + String.format("#%06x", color.getRGB() & 0xFFFFFF) + ";");
         }
      },
      SVG {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            sheet.write(new SVGVSExporter(out));
            return isPainted(KpiCardSvgTest.draw(out.toString(StandardCharsets.UTF_8), 1), color);
         }
      },
      PNG {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            return isPainted(ImageIO.read(new ByteArrayInputStream(
               sheet.export(FileFormatInfo.EXPORT_TYPE_PNG))), color);
         }
      },
      EXCEL {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(
               sheet.export(FileFormatInfo.EXPORT_TYPE_EXCEL))))
            {
               return isPainted(ImageIO.read(new ByteArrayInputStream(
                  book.getAllPictures().get(0).getData())), color);
            }
         }
      },
      POWERPOINT {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            try(XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(
               sheet.export(FileFormatInfo.EXPORT_TYPE_POWERPOINT))))
            {
               return show.getSlides().get(0).getShapes().stream()
                  .filter(XSLFGroupShape.class::isInstance).map(XSLFGroupShape.class::cast)
                  .flatMap(group -> group.getShapes().stream())
                  .anyMatch(shape -> shape instanceof XSLFSimpleShape part &&
                     color.equals(part.getFillColor()));
            }
         }
      },
      // the last, since the layout then counts for all
      PRINT {
         @Override
         boolean shows(KpiCardExportFixture sheet, Color color) throws Exception {
            sheet.print(1, new VSAssemblyLayout("Card1", BOUNDS.getLocation(), BOUNDS.getSize()));
            return PDF.shows(sheet, color);
         }
      };

      abstract boolean shows(KpiCardExportFixture sheet, Color color) throws Exception;

      // more than the edges of a letter
      private static boolean isPainted(BufferedImage image, Color color) {
         int count = 0;

         for(int y = 0; y < image.getHeight(); y++) {
            for(int x = 0; x < image.getWidth(); x++) {
               count += image.getRGB(x, y) == color.getRGB() ? 1 : 0;
            }
         }

         return count > 500;
      }
   }

   private static final Rectangle BOUNDS = new Rectangle(40, 60, 280, 180);
   private static final Color ACCENT = new Color(0x9A2DDC);
   private static final Color OWN = new Color(0xC02040);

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
