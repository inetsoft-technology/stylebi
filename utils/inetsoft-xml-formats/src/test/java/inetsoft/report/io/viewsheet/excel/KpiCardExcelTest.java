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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.io.viewsheet.*;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * A KPI card in a workbook: one picture in the place of the normal text, with the sentence as its
 * description, and no other trace of its texts. The card is 220 by 100 at (43, 67).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardExcelTest {
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aCardIsOnePictureInItsPlace(boolean match) throws Exception {
      card();
      byte[] file = export(FileFormatInfo.EXPORT_TYPE_EXCEL, match, false);

      try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
         List<XSSFShape> shapes = shapes(book);
         assertEquals(1, shapes.size(), "no text box under or beside it");
         XSSFPicture picture = (XSSFPicture) shapes.get(0);
         assertEquals(1, book.getAllPictures().size());
         String sentence = picture.getCTPicture().getNvPicPr().getCNvPr().getDescr();
         assertTrue(sentence.startsWith("New MRR, $41,200"), sentence);
         assertNear(new Rectangle(43, 67, 220, 100), bounds(picture));
         BufferedImage image =
            ImageIO.read(new ByteArrayInputStream(picture.getPictureData().getData()));
         assertEquals(440, image.getWidth(), "2 px per px");
         assertEquals(200, image.getHeight());
      }

      // the sentence is the only place with the words
      assertEquals(1, count(file, "New MRR"));
      assertEquals(1, count(file, "$41,200"));
      assertEquals(0, count(file, "41200"));
   }

   @Test
   void aControlCharacterIsLeftOutOfTheSentence() throws Exception {
      sheet.full("Card1", CARD, VizMark.MODERN_LIGHT, card -> card.setLabel("New\u0001 MR\u0002R"));
      byte[] file = export(FileFormatInfo.EXPORT_TYPE_EXCEL, true, false);
      Element drawing = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
         new InputSource(new StringReader(parts(file).get("xl/drawings/drawing1.xml"))))
         .getDocumentElement();
      String sentence =
         ((Element) drawing.getElementsByTagName("xdr:cNvPr").item(0)).getAttribute("descr");

      assertTrue(sentence.startsWith("New MRR, $41,200"), sentence);

      try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
         assertEquals(sentence, ((XSSFPicture) shapes(book).get(0)).getCTPicture().getNvPicPr()
            .getCNvPr().getDescr());
      }
   }

   // the lines that grow with match layout off push both down alike
   @Test
   void aCardBelowATableThatGrowsIsWhereTheTextIs() throws Exception {
      ChartVSAssembly source = this.source;
      TableDataVSAssembly table = RichTitleTable.TABLE.add(
         source, "Orders1", TitleRunScriptFixture.title());
      table.setPixelOffset(new Point(40, 20));
      table.setPixelSize(new Dimension(400, 80));
      Point below = new Point(43, 117);
      sheet.plain("Card1", new Rectangle(below, CARD.getSize()), VizMark.MODERN_LIGHT, "twin");
      sheet.plain("Text1", new Rectangle(43, 250, 220, 40), VizMark.MODERN_LIGHT, "below");
      byte[] twin = export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, false);
      chart.vs().removeAssembly("Card1");
      card().setPixelOffset(below);
      byte[] file = export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, false);

      try(XSSFWorkbook plain = new XSSFWorkbook(new ByteArrayInputStream(twin));
          XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file)))
      {
         Rectangle text = bounds(shapes(plain).stream()
            .filter(s -> s instanceof XSSFSimpleShape t && "twin".equals(t.getText()))
            .findFirst().orElseThrow());
         Rectangle picture = bounds(shapes(book).stream().filter(XSSFPicture.class::isInstance)
            .findFirst().orElseThrow());

         assertTrue(text.y > below.y + 40, "premise: pushed down, " + text);
         assertNear(text, picture);
         assertEquals(grid(plain), grid(book), "it changes no row or column");
      }
   }

   @Test
   void dataOnlyAndCsvLeaveItOutAsAText() throws Exception {
      card();
      byte[] excel = export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, true);
      byte[] csv = export(FileFormatInfo.EXPORT_TYPE_CSV, false, true);
      chart.vs().removeAssembly("Card1");
      sheet.plain("Card1", CARD, VizMark.MODERN_LIGHT, "New MRR $41,200");

      assertEquals(parts(export(FileFormatInfo.EXPORT_TYPE_EXCEL, false, true)), parts(excel));
      assertEquals(parts(export(FileFormatInfo.EXPORT_TYPE_CSV, false, true)), parts(csv));
      assertEquals(0, count(excel, "New MRR"));
      assertEquals(1, count(export(FileFormatInfo.EXPORT_TYPE_EXCEL, true, false), "New MRR"),
                   "control: the words are found");
   }

   @Test
   void aTinyCardIsStillAFile() throws Exception {
      card().setPixelSize(new Dimension(2, 2));

      try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(
         export(FileFormatInfo.EXPORT_TYPE_EXCEL, true, false))))
      {
         assertEquals(1, shapes(book).size());
      }
   }

   // no half of it is left, as the picture is made before it is written
   @Test
   void aCardThatFailsLeavesNothingAndTheOthersWhole() throws Exception {
      sheet.full("Bad", CARD, VizMark.MODERN_LIGHT, card -> card.setLabel("Broken"));
      sheet.full("Good", new Rectangle(300, 67, 220, 100), VizMark.MODERN_LIGHT, card -> {});
      Set<String> failed = new HashSet<>();
      byte[] file;

      try(MockedStatic<KpiCardDrawing> drawing =
             mockStatic(KpiCardDrawing.class, CALLS_REAL_METHODS))
      {
         drawing.when(() -> KpiCardDrawing.opaque(any(), any())).thenAnswer(call -> {
            KpiCardDrawing card = (KpiCardDrawing) call.callRealMethod();

            if(!"Bad".equals(card.info().getAbsoluteName())) {
               return card;
            }

            failed.add("Bad");
            return KpiCardExportFixture.withTitle(
               card, KpiCardExportFixture.broken(card.title(), 1));
         });
         file = export(FileFormatInfo.EXPORT_TYPE_EXCEL, true, false);
      }

      assertEquals(Set.of("Bad"), failed, "premise");

      try(XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(file))) {
         assertEquals(1, shapes(book).size());
         assertNear(new Rectangle(300, 67, 220, 100), bounds(shapes(book).get(0)));
      }

      assertEquals(0, count(file, "Broken"));
      assertEquals(1, count(file, "New MRR"));
   }

   private TextVSAssembly card() throws Exception {
      // a trend of months would name the value again as its end
      return sheet.full("Card1", CARD, VizMark.MODERN_LIGHT,
                        card -> card.setTrendUnit(KpiCard.Period.QUARTER));
   }

   private static List<XSSFShape> shapes(XSSFWorkbook book) {
      XSSFDrawing drawing = book.getSheetAt(0).getDrawingPatriarch();
      return drawing == null ? List.of() : drawing.getShapes();
   }

   // in pixels of the sheet
   private static Rectangle bounds(XSSFShape shape) {
      XSSFClientAnchor anchor = (XSSFClientAnchor) shape.getAnchor();
      XSSFSheet sheet = ((XSSFDrawing) shape.getDrawing()).getSheet();
      double x1 = x(sheet, anchor.getCol1()) + (double) anchor.getDx1() / Units.EMU_PER_PIXEL;
      double y1 = y(sheet, anchor.getRow1()) + (double) anchor.getDy1() / Units.EMU_PER_PIXEL;
      double x2 = x(sheet, anchor.getCol2()) + (double) anchor.getDx2() / Units.EMU_PER_PIXEL;
      double y2 = y(sheet, anchor.getRow2()) + (double) anchor.getDy2() / Units.EMU_PER_PIXEL;
      return new Rectangle((int) Math.round(x1), (int) Math.round(y1), (int) Math.round(x2 - x1),
                           (int) Math.round(y2 - y1));
   }

   private static double x(XSSFSheet sheet, int column) {
      double x = 0;

      for(int i = 0; i < column; i++) {
         x += sheet.getColumnWidthInPixels(i);
      }

      return x;
   }

   private static double y(XSSFSheet sheet, int row) {
      double y = 0;

      for(int i = 0; i < row; i++) {
         XSSFRow r = sheet.getRow(i);
         y += (r == null ? sheet.getDefaultRowHeightInPoints() : r.getHeightInPoints()) * 4 / 3;
      }

      return y;
   }

   private static List<String> grid(XSSFWorkbook book) {
      XSSFSheet sheet = book.getSheetAt(0);
      List<String> grid = new ArrayList<>();

      for(int i = 0; i < 60; i++) {
         grid.add("column " + sheet.getColumnWidth(i));
      }

      sheet.forEach(row -> grid.add("row " + row.getRowNum() + " " + row.getHeight()));
      sheet.getMergedRegions().stream().map(CellRangeAddress::formatAsString).sorted()
         .forEach(grid::add);
      return grid;
   }

   private static void assertNear(Rectangle expected, Rectangle actual) {
      assertTrue(Math.abs(expected.x - actual.x) <= 1 && Math.abs(expected.y - actual.y) <= 1 &&
                    Math.abs(expected.width - actual.width) <= 1 &&
                    Math.abs(expected.height - actual.height) <= 1,
                 expected + " but was " + actual);
   }

   private static int count(byte[] file, String word) throws Exception {
      return parts(file).values().stream()
         .mapToInt(part -> part.split(java.util.regex.Pattern.quote(word), -1).length - 1).sum();
   }

   // without the part that has the date
   private static Map<String, String> parts(byte[] file) throws Exception {
      Map<String, String> parts = new TreeMap<>();

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            if(!entry.getName().startsWith("docProps/")) {
               parts.put(entry.getName(),
                         new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
         }
      }

      return parts;
   }

   private byte[] export(int type, boolean match, boolean dataOnly) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         type, PortalThemesManager.getColorTheme(), out, false, null);
      exporter.setSandbox(chart.box());
      exporter.setAssetEntry(chart.rvs().getEntry());
      exporter.setRuntimeViewsheet(chart.rvs());
      exporter.setMatchLayout(match);
      exporter.setOnlyDataComponents(dataOnly);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toByteArray();
   }

   private static final Rectangle CARD = new Rectangle(43, 67, 220, 100);

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      source = chart.chart();
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
   private ChartVSAssembly source;
}
