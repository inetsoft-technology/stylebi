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
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import org.apache.poi.sl.usermodel.PaintStyle;
import org.apache.poi.xslf.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The muted label of a card has a contrast of 4.5 to 1 in every file, on a tint and on a fill of
 * the author, both colours read from the file. The tone itself has less in each of these cases.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardReadableTest {
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#FFFFFF", "MODERN_DARK,#1C1B1F", "MODERN_DARK,#505050" })
   void pdf(VizMark mark, String page) throws Exception {
      card(chart.vs(), mark);
      setPage(chart.vs(), page);
      assertPdf(new PdfContent(sheet.pdf(false)), Color.decode(page), mark, 40);
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#FFFFFF", "MODERN_DARK,#1C1B1F", "MODERN_DARK,#505050" })
   void html(VizMark mark, String page) throws Exception {
      card(chart.vs(), mark);
      setPage(chart.vs(), page);
      assertHtml("Card1", Color.decode(page), mark);
   }

   // PNG is drawn by the same code
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#FFFFFF", "MODERN_DARK,#1C1B1F", "MODERN_DARK,#505050" })
   void svg(VizMark mark, String page) throws Exception {
      card(chart.vs(), mark);
      setPage(chart.vs(), page);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      sheet.write(new SVGVSExporter(out));
      // the export starts 8 px above and left of the card
      BufferedImage image =
         KpiCardSvgTest.draw(out.toString(StandardCharsets.UTF_8), SVG_SCALE);
      assertPicture(image.getSubimage(8 * SVG_SCALE, 8 * SVG_SCALE, 220 * SVG_SCALE,
                                      100 * SVG_SCALE), SVG_SCALE, mark);
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#FFFFFF", "MODERN_DARK,#1C1B1F", "MODERN_DARK,#505050" })
   void powerPoint(VizMark mark, String page) throws Exception {
      card(chart.vs(), mark);
      setPage(chart.vs(), page);

      try(XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(
         sheet.export(FileFormatInfo.EXPORT_TYPE_POWERPOINT))))
      {
         List<XSLFShape> group =
            ((XSLFGroupShape) show.getSlides().get(0).getShapes().get(0)).getShapes();
         Color fill = ((XSLFSimpleShape) group.get(0)).getFillColor();
         assertReadable(getLabelColor(show),
                        VSObjectChromeDefaults.flattenOver(fill, Color.decode(page)), mark);
      }
   }

   private static Color getLabelColor(XMLSlideShow show) {
      XSLFTextRun label =
         ((XSLFGroupShape) show.getSlides().get(0).getShapes().get(0)).getShapes().stream()
            .filter(XSLFTextShape.class::isInstance).map(XSLFTextShape.class::cast)
            .filter(t -> "New MRR".equals(t.getText())).findFirst().orElseThrow()
            .getTextParagraphs().get(0).getTextRuns().get(0);
      return ((PaintStyle.SolidPaint) label.getFontColor()).getSolidColor().getColor();
   }

   // the fill is opaque whatever the page is
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#C0C0C0", "MODERN_DARK,#404040" })
   void excel(VizMark mark, String background) throws Exception {
      VSFormat format =
         card(chart.vs(), mark).getVSAssemblyInfo().getFormat().getUserDefinedFormat();
      format.setBackgroundValue(background);
      format.setAlphaValue(100);
      setPage(chart.vs(), "#505050");

      try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(
         sheet.export(FileFormatInfo.EXPORT_TYPE_EXCEL))))
      {
         assertPicture(ImageIO.read(new ByteArrayInputStream(
            book.getAllPictures().get(0).getData())), 2, mark);
      }
   }

   // the label has the browser's colour; a workbook may switch the look on the other fills
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,#A4A4A5,true", "MODERN_DARK,#808080,true",
                "MODERN_LIGHT,#203040,false", "MODERN_DARK,#F0F0F0,false" })
   void anAuthorsFillWithoutATint(VizMark mark, String background, boolean workbook)
      throws Exception
   {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card(chart.vs(), mark).getVSAssemblyInfo();
      info.getKpiCard().setTinted(false);
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setBackgroundValue(background);
      format.setAlphaValue(100);
      Color shown = info.resolveCardTitle(mark == VizMark.MODERN_DARK, false).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .filter(run -> "New MRR".equals(run.getText())).findFirst().orElseThrow().getAwtColor();
      PdfContent pdf = new PdfContent(sheet.pdf(false));

      assertPdf(pdf, Color.WHITE, mark, 40);
      assertEquals(shown, pdf.find("New MRR").color());
      assertHtml("Card1", Color.WHITE, mark);

      try(XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(
         sheet.export(FileFormatInfo.EXPORT_TYPE_POWERPOINT))))
      {
         assertEquals(shown, getLabelColor(show));
      }

      if(workbook) {
         try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(
            sheet.export(FileFormatInfo.EXPORT_TYPE_EXCEL))))
         {
            assertPicture(ImageIO.read(new ByteArrayInputStream(
               book.getAllPictures().get(0).getData())), 2, mark);
         }
      }
   }

   // paper is white unless the author gave the page a colour
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,", "MODERN_DARK,", "MODERN_DARK,#1C1B1F", "MODERN_DARK,#505050" })
   void print(VizMark mark, String page) throws Exception {
      card(chart.vs(), mark);
      // what a new dark dashboard has
      chart.vs().getVSAssemblyInfo().getFormat().getDefaultFormat().setBackgroundValue("#1C1B1F");

      if(page != null) {
         setPage(chart.vs(), page.replace("#1C1B1F", "#1C1B20"));
      }

      sheet.print(1, new VSAssemblyLayout("Card1", new Point(40, 60), new Dimension(220, 100)));
      assertPdf(new PdfContent(sheet.pdf(false)), page == null ? Color.WHITE : Color.decode(page),
                mark, 40);
   }

   // only the outer dashboard's page is painted
   @Test
   void anEmbeddedDashboard() throws Exception {
      Viewsheet inner = new Viewsheet();
      inner.getVSAssemblyInfo().setName("Inner1");
      card(inner, VizMark.MODERN_DARK);
      setPage(inner, "#1C1B1F");
      chart.vs().addAssembly(inner);
      inner.getVSAssemblyInfo().setPixelOffset(new Point(130, 70));
      inner.layout();
      setPage(chart.vs(), "#FFFFFF");

      assertHtml("Inner1.Card1", Color.WHITE, VizMark.MODERN_DARK);
      PdfContent pdf = new PdfContent(sheet.pdf(false));
      assertTrue(pdf.fills(new Color(0x1C1B1F)).isEmpty(), "premise: its own page isn't painted");
      assertPdf(pdf, Color.WHITE, VizMark.MODERN_DARK, 130);
   }

   private TextVSAssembly card(Viewsheet vs, VizMark mark) throws Exception {
      TextVSAssembly card = sheet.full("Card1", new Rectangle(40, 60, 220, 100), mark, c -> {
         c.setIcon(null);
         c.setTargetValue(null);
         c.setTrend(KpiCard.Trend.NONE);
         c.setTinted(true);
      });

      if(mark == VizMark.MODERN_LIGHT) {
         // the light tone can be read on every tint of a white card
         VSFormat format = card.getVSAssemblyInfo().getFormat().getUserDefinedFormat();
         format.setBackgroundValue("#C0C0C0");
         format.setAlphaValue(100);
      }

      if(vs != chart.vs()) {
         chart.vs().removeAssembly(card);
         vs.addAssembly(card);
      }

      return card;
   }

   private static void setPage(Viewsheet vs, String color) {
      vs.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue(color);
   }

   private static void assertPdf(PdfContent pdf, Color page, VizMark mark, int x) {
      PdfContent.Path fill = pdf.fills().stream().filter(f -> {
         Rectangle2D box = f.bounds();
         return Math.abs(box.getX() - x) < 0.1 && Math.abs(box.getWidth() - 220) < 0.1 &&
            Math.abs(box.getHeight() - 100) < 0.1;
      }).findFirst().orElseThrow();
      Color shown = VSObjectChromeDefaults.flattenOver(
         new Color(fill.color().getRed(), fill.color().getGreen(), fill.color().getBlue(),
                   Math.round(fill.alpha() * 255)), page);
      assertReadable(pdf.find("New MRR").color(), shown, mark);
   }

   private void assertHtml(String name, Color page, VizMark mark) throws Exception {
      String html = new String(sheet.export(FileFormatInfo.EXPORT_TYPE_HTML),
                               StandardCharsets.UTF_8);
      Matcher fill = Pattern.compile(
         "background:rgba\\((\\d+),(\\d+),(\\d+),([\\d.]+)\\)").matcher(html);
      assertTrue(fill.find(html.indexOf("<div id='" + name + "'")));
      Color shown = VSObjectChromeDefaults.flattenOver(
         new Color(Integer.parseInt(fill.group(1)), Integer.parseInt(fill.group(2)),
                   Integer.parseInt(fill.group(3)),
                   Math.round(Float.parseFloat(fill.group(4)) * 255)), page);
      Matcher label = Pattern.compile("fill:(#\\w{6})[^>]*>New MRR<").matcher(html);
      assertTrue(label.find(), "premise: the label's colour");
      assertReadable(Color.decode(label.group(1)), shown, mark);
   }

   // the ink is the colour of the label's line that differs most from the fill
   private static void assertPicture(BufferedImage card, int scale, VizMark mark) {
      Color fill = new Color(card.getRGB(200 * scale, 80 * scale));
      Color ink = fill;

      // the label is 12 px high below the padding of 12 or 13
      for(int y = 12 * scale; y < 27 * scale; y++) {
         for(int x = 12 * scale; x < 80 * scale; x++) {
            Color color = new Color(card.getRGB(x, y));
            ink = PageMarkCheck.contrast(color, fill) > PageMarkCheck.contrast(ink, fill) ?
               color : ink;
         }
      }

      assertReadable(ink, fill, mark);
   }

   private static void assertReadable(Color ink, Color fill, VizMark mark) {
      Color tone = Tone.MUTED.ink(mark == VizMark.MODERN_DARK);
      assertTrue(PageMarkCheck.contrast(tone, fill) < 4.45, "premise: the tone on " + fill);
      double contrast = PageMarkCheck.contrast(ink, fill);
      assertTrue(contrast >= 4.5, ink + " on " + fill + ": " + contrast);
      // not the value's ink either
      assertTrue(contrast < 5.2, ink + " on " + fill + ": " + contrast);
   }

   private static final int SVG_SCALE = 6;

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
