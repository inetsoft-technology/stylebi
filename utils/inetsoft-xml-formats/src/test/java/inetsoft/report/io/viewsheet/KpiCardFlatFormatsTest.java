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

import inetsoft.report.PdfContent;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static inetsoft.report.io.viewsheet.KpiCardExportFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Every format and the print layout write a KPI card without the modern mark as the normal text of the
 * same words, once.
 * The sheet has a chart beside it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardFlatFormatsTest {
   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void pdf(boolean match) throws Exception {
      sheet.unmarkedCard();
      assertOnce(pdfText(match));
   }

   @Test
   void thePrintLayout() throws Exception {
      sheet.unmarkedCard();
      sheet.print();
      String card = pdfText(true);
      assertOnce(card);

      sheet.remove();
      sheet.twin();
      sheet.print();
      assertEquals(pdfText(true), card);
   }

   @Test
   void powerPoint() throws Exception {
      sheet.unmarkedCard();
      StringBuilder text = new StringBuilder();

      try(XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(
         export(FileFormatInfo.EXPORT_TYPE_POWERPOINT, true, false))))
      {
         for(XSLFSlide slide : show.getSlides()) {
            slide.getShapes().forEach(shape -> text.append(
               shape instanceof XSLFTextShape box ? box.getText() : "").append('\n'));
         }
      }

      assertOnce(text.toString());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void excel(boolean match) throws Exception {
      sheet.unmarkedCard();
      assertOnce(excelText(export(FileFormatInfo.EXPORT_TYPE_EXCEL, match, false)));
   }

   @Test
   void excelWithDataOnly() throws Exception {
      sheet.unmarkedCard();
      String card = excelText(export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, true));
      sheet.remove();
      sheet.twin();
      assertEquals(excelText(export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, true)), card);
   }

   @Test
   void html() throws Exception {
      sheet.unmarkedCard();
      assertOnce(new String(export(FileFormatInfo.EXPORT_TYPE_HTML, true, false),
                            StandardCharsets.UTF_8));
   }

   // the chart beside it included
   @Test
   void theImageIsThatOfTheNormalText() throws Exception {
      byte[] none = export(FileFormatInfo.EXPORT_TYPE_PNG, true, false);
      sheet.unmarkedCard();
      byte[] card = export(FileFormatInfo.EXPORT_TYPE_PNG, true, false);
      sheet.remove();
      sheet.twin();
      byte[] twin = export(FileFormatInfo.EXPORT_TYPE_PNG, true, false);

      assertFalse(java.util.Arrays.equals(pixels(none), pixels(twin)), "premise: it is drawn");
      assertArrayEquals(pixels(twin), pixels(card));
   }

   @Test
   void theSvgIsThatOfTheNormalText() throws Exception {
      sheet.unmarkedCard();
      String card = svg();
      sheet.remove();
      sheet.twin();
      assertEquals(svg(), card);
   }

   @Test
   void theCsvIsThatOfTheNormalText() throws Exception {
      sheet.unmarkedCard();
      byte[] card = export(FileFormatInfo.EXPORT_TYPE_CSV, false, true);
      sheet.remove();
      sheet.twin();
      assertArrayEquals(export(FileFormatInfo.EXPORT_TYPE_CSV, false, true), card);
   }

   private static void assertOnce(String text) {
      for(String word : List.of(LABEL, VALUE)) {
         assertEquals(1, text.split(Pattern.quote(word), -1).length - 1, word + " in " + text);
      }
   }

   // the words of every text box and cell
   private static String excelText(byte[] file) throws Exception {
      StringBuilder text = new StringBuilder();

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            if(entry.getName().startsWith("xl/") && entry.getName().endsWith(".xml")) {
               Matcher words = Pattern.compile("<(?:\\w+:)?t(?: [^>]*)?>([^<]*)<").matcher(
                  new String(zip.readAllBytes(), StandardCharsets.UTF_8));

               while(words.find()) {
                  text.append(words.group(1)).append('\n');
               }
            }
         }
      }

      return text.toString();
   }

   private String pdfText(boolean match) throws Exception {
      String compress = SreeEnv.getProperty("pdf.compress.text");
      SreeEnv.setProperty("pdf.compress.text", "false");

      try {
         return new PdfContent(new String(
            export(FileFormatInfo.EXPORT_TYPE_PDF, match, false), StandardCharsets.ISO_8859_1))
            .text();
      }
      finally {
         SreeEnv.setProperty("pdf.compress.text", compress);
      }
   }

   private String svg() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      write(new SVGVSExporter(out), true, false);
      String svg = out.toString(StandardCharsets.UTF_8);
      assertTrue(svg.contains("<svg"), "premise");
      return svg;
   }

   private static int[] pixels(byte[] png) throws Exception {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
      return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
   }

   private byte[] export(int type, boolean match, boolean dataOnly) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      write((AbstractVSExporter) AbstractVSExporter.getVSExporter(
         type, PortalThemesManager.getColorTheme(), out, false, null), match, dataOnly);
      return out.toByteArray();
   }

   private void write(AbstractVSExporter exporter, boolean match, boolean dataOnly)
      throws Exception
   {
      exporter.setSandbox(chart.box());
      exporter.setAssetEntry(chart.rvs().getEntry());
      exporter.setRuntimeViewsheet(chart.rvs());
      exporter.setMatchLayout(match);
      exporter.setOnlyDataComponents(dataOnly);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
