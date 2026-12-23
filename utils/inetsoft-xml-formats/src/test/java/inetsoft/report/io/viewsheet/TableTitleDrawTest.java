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

import inetsoft.report.LibManagerProvider;
import inetsoft.report.PDFPrinter;
import inetsoft.report.PdfAltTexts;
import inetsoft.report.PdfContent;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.io.viewsheet.pdf.*;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;

import static inetsoft.report.io.viewsheet.TableExportFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A table's rich title is drawn over its empty title cell and the rows start right below it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TableTitleDrawTest {
   static Stream<Arguments> cards() {
      return Stream.of(false, true).flatMap(crosstab -> Stream.of(NONE, COMFORTABLE).flatMap(
         inset -> Stream.of(false, true).flatMap(shrink -> Stream.of(false, true).map(
            match -> Arguments.of(crosstab, inset, shrink, match)))));
   }

   @ParameterizedTest
   @MethodSource("cards")
   void theRowsStartBelowTheTitleAndTheTitleFillsItsCell(boolean crosstab, Insets inset,
                                                        boolean shrink, boolean match)
   {
      TableDataVSAssembly table = table(crosstab, inset, 300, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setShrinkValue(shrink);
      Pdf exporter = new Pdf(false, table);
      exporter.setMatchLayout(match);
      VSTableLens lens = lens(table, 3);

      for(int c = 0; c < 3; c++) {
         info.setColumnWidthValue2(c, 100, lens);
      }

      exporter.write(table, lens);
      int card = shrink ? 3 * 100 + inset.left + inset.right : 400;
      int lane = info.getTitleHeight(card, true);

      assertTrue(lane > 40, "premise: a title of three rows, " + lane);
      assertEquals(1, exporter.boxes.size(), "one title");
      Rectangle box = exporter.boxes.get(0);
      assertEquals(new Rectangle(40 + inset.left, 60 + inset.top,
                                 card - inset.left - inset.right, lane), box);
      assertEquals(box.width, exporter.widths.get(0), "laid out at the cell's width");

      PdfContent pdf = exporter.content();
      Rectangle2D drawn = exporter.output(box);
      List<PdfContent.Text> title = pdf.texts().stream()
         .filter(t -> drawn.contains(t.x(), t.baseline())).toList();
      assertEquals("RevenueRow 1Row 2", text(title), "the runs only, not the one-line title");
      assertEquals("ABC", text(pdf.texts()).substring(text(title).length()).substring(0, 3),
                   "the header follows the title");
      Rectangle2D header = pdf.fills(HEADER).stream().map(PdfContent.Path::bounds)
         .reduce(Rectangle2D::createUnion).orElseThrow();
      assertEquals(drawn.getMaxY(), header.getY(), 1.01, "no gap and no overlap");
      assertEquals(drawn.getX(), header.getX(), 1.01);
      assertEquals(drawn.getMaxX(), header.getMaxX(), 1.01, "as wide as the rows");
   }

   // the cells ask for the height too, and the screen's layout cache holds one entry per width
   @Test
   void theTitleIsMeasuredOncePerTable() {
      TableDataVSAssembly table = table(false, COMFORTABLE, 300, 60);
      Pdf exporter = new Pdf(false, table);
      exporter.write(table, lens(table, 20));

      assertEquals(1, exporter.measured);
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aTallTitleTakesRowsAsATallPlainTitleDoes(boolean crosstab) {
      List<String> texts = new ArrayList<>();

      for(boolean rich : new boolean[] { true, false }) {
         TableDataVSAssembly table = table(crosstab, COMFORTABLE, 250, 120);
         TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
         info.setUserTitleHeight(true);
         info.setTitleHeightValue(90);

         if(!rich) {
            info.setRichTitle(null);
            info.setTitleValue("");
         }

         Pdf exporter = new Pdf(false, table);
         exporter.setMatchLayout(true);
         VSTableLens lens = lens(table, 30);
         texts.add(exporter.getRegionRowCount(table, lens) + " rows, " +
                      rows(exporter, table, lens));
      }

      assertEquals(texts.get(1), texts.get(0));
   }

   // the stored height is that of the card before it shrank, where the title has fewer lines
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aTitleThatWrapsInAShrunkCardMovesTheRowsLikeAPlainTitleOfItsHeight(boolean crosstab) {
      // whatever the height, so some of them are at the edge of a row
      for(int height = 250; height < 280; height += 3) {
         List<String> drawn = new ArrayList<>();

         for(boolean rich : new boolean[] { true, false }) {
            TableDataVSAssembly table = table(crosstab, COMFORTABLE, height, 60);
            TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
            info.setShrinkValue(true);
            info.setRichTitle(wrapping());
            int lane = info.getTitleHeight(120 + 32, true);
            assertTrue(lane > info.getTitleHeight() + 9,
                       "premise: it wraps, " + lane + " " + info.getTitleHeight());

            if(!rich) {
               info.setRichTitle(null);
               info.setTitleValue("");
               info.setUserTitleHeight(true);
               info.setTitleHeightValue(lane);
            }

            Pdf exporter = new Pdf(false, table);
            exporter.setMatchLayout(true);
            VSTableLens lens = lens(table, 30);

            for(int c = 0; c < 3; c++) {
               info.setColumnWidthValue2(c, 40, lens);
            }

            Viewsheet vs = table.getViewsheet();
            VSTableDataHelper helper = crosstab ?
               new PDFCrosstabHelper(exporter.helper, vs, table) :
               new PDFTableHelper(exporter.helper, vs, table);
            helper.setExporter(exporter);
            helper.write(table, lens);
            // the drawing cuts what these let through
            String room = "" + ReflectionTestUtils.invokeMethod(
               helper, "getTableRectangle", info, lens);

            if(crosstab) {
               room += ReflectionTestUtils.invokeMethod(helper, "getDataHeightBudget", info);
            }

            String page = exporter.document();
            page = page.substring(page.indexOf("(B) Tj"), page.indexOf("endstream"));
            // every cell with its box, text and borders; the title brings its own font
            drawn.add(room + page.replaceAll("/F\\d+", "/F"));
         }

         assertTrue(drawn.get(1).split(" Tj").length > 9, "premise: rows");
         assertEquals(drawn.get(1), drawn.get(0), "card height " + height);
      }
   }

   @Test
   void aTitleTallerThanTheCardIsCutAndLeavesNoRows() {
      TableDataVSAssembly table = table(false, COMFORTABLE, 250, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(400);
      Pdf exporter = new Pdf(false, table);
      exporter.setMatchLayout(true);
      VSTableLens lens = lens(table, 30);

      assertTrue(exporter.getRegionRowCount(table, lens) <= 1, "the header at most");
      exporter.write(table, lens);
      assertEquals(new Rectangle(56, 76, 368, 250 - 32), exporter.boxes.get(0));
   }

   @Test
   void aCardWithoutRoomForTheLaneDrawsNoTitle() {
      TableDataVSAssembly table = table(false, new Insets(130, 16, 130, 16), 250, 60);
      VSCompositeFormat format = new VSCompositeFormat();
      format.getUserDefinedFormat().setBackground(BOX);
      table.getTableDataVSAssemblyInfo().getFormatInfo()
         .setFormat(new TableDataPath(-1, TableDataPath.TITLE), format);
      Pdf exporter = new Pdf(false, table);
      exporter.setMatchLayout(true);
      exporter.write(table, lens(table, 3));

      assertEquals(List.of(), exporter.boxes);
      assertEquals(List.of(), exporter.content().fills(BOX), "nor its cell");
   }

   // the round clip is a path, which a clip set on the printer would end
   @Test
   void theTitleStaysInTheRoundCardAndKeepsItsClip() {
      TableDataVSAssembly table = table(false, NONE, 250, 60);
      Pdf exporter = new Pdf(false, table);
      Rectangle card = new Rectangle(40, 60, 400, 250);
      exporter.helper.beginRoundCornerClip(card, 24);
      exporter.writeTitle(table, 400, 50);
      PDFPrinter printer = exporter.helper.getPrinter();
      printer.setColor(BOX);
      printer.fillRect(40, 60, 400, 400);
      exporter.helper.endRoundCornerClip();
      printer.setColor(Color.CYAN);
      printer.fillRect(0, 400, 600, 100);
      String document = exporter.document();
      PdfContent pdf = new PdfContent(document);

      assertBounds(card, pdf.fills(BOX).get(0).clip());
      assertEquals(601, pdf.fills(Color.CYAN).get(0).clip().getWidth(), 1.5, "it ends after");
      Rectangle2D title = pdf.find("Revenue").clip();
      assertTrue(new Rectangle(39, 59, 402, 52).contains(title), "its own lane: " + title);
      // the card's path is set for the card and again for the title's own graphics
      assertEquals(2, document.split("\nW n\n", -1).length - 1);
      assertEquals(1, exporter.boxes.size());
   }

   @Test
   void aTaggedTitleIsOneFigureBeforeTheRows() {
      TableDataVSAssembly table = table(false, NONE, 250, 60);
      table.getTableDataVSAssemblyInfo().getFormat().getUserDefinedFormat()
         .setRoundCornerValue(16);
      Pdf exporter = new Pdf(true, table);
      exporter.write(table, lens(table, 3));
      String pdf = exporter.document();

      new PdfContent(pdf);
      assertEquals(List.of(table.getTableDataVSAssemblyInfo().getSpokenTitle()),
                   PdfAltTexts.altTexts(pdf));
      assertTrue(pdf.indexOf("/Figure <</MCID") < pdf.indexOf("(A) Tj"), "read first");
   }

   @Test
   void aTitleThatFailsLeavesTheRows() {
      TableDataVSAssembly table = table(false, NONE, 250, 60);
      Pdf exporter = new Pdf(false, table);
      exporter.fail = true;
      exporter.write(table, lens(table, 3));

      assertTrue(exporter.content().text().startsWith("ABC"));
   }

   @Test
   void aPngTitleAndTheRowsStayInsideTheRoundCard() {
      TableDataVSAssembly table = table(false, NONE, 250, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.getFormat().getUserDefinedFormat().setRoundCornerValue(24);
      CellBox box = new CellBox();
      box.setBackground(RunColor.fixed(BOX));
      box.setPadding(new Insets(10, 10, 10, 10));
      box.setFill(true);
      info.getRichTitle().getCells().get(0).setBox(box);
      info.setTitlePadding(NONE, CompositeValue.Type.USER);
      // the rows reach the lower corners
      BufferedImage img = png(table, lens(table, 20));

      assertEquals(BOX.getRGB(), img.getRGB(200, 60 + 4), "premise: the box is at the top");
      assertEquals(0, img.getRGB(40 + 1, 60 + 1), "the box ends at the card's round corner");
      int bottom = 60;

      for(int y = 60; y < img.getHeight(); y++) {
         bottom = img.getRGB(200, y) == 0 ? bottom : y;
      }

      assertEquals(0, img.getRGB(40 + 1, bottom - 1), "and so do the rows");
   }

   // squeezed, the box of a title of 150 px would end above the lane's end
   @Test
   void aCappedPngTitleIsCutAndNotSqueezed() {
      TableDataVSAssembly table = table(false, NONE, 250, 60);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setTitlePadding(NONE, CompositeValue.Type.USER);
      BufferedImage whole = png(table, lens(table, 0));
      int lane = info.getTitleHeight(400, true);
      info.setPixelSize(new Dimension(400, lane - 15));
      BufferedImage cut = png(table, lens(table, 0));

      for(int y = 60; y < 60 + lane - 16; y++) {
         for(int x = 40; x < 440; x++) {
            assertEquals(whole.getRGB(x, y), cut.getRGB(x, y), x + "," + y);
         }
      }
   }

   private static String rows(Pdf exporter, TableDataVSAssembly table, VSTableLens lens) {
      exporter.write(table, lens);
      String all = exporter.content().text();
      return all.substring(all.indexOf("ABC"));
   }

   private static BufferedImage png(TableDataVSAssembly table, VSTableLens lens) {
      PNGVSExporter exporter = new PNGVSExporter(new ByteArrayOutputStream());
      exporter.setMatchLayout(true);
      CoordinateHelper helper = ((AbstractVSExporter) exporter).getHelper();
      ReflectionTestUtils.invokeMethod(helper, "init", 500, 400);
      helper.setViewsheet(table.getViewsheet());
      ((AbstractVSExporter) exporter).writeTable((TableVSAssembly) table, lens);
      return (BufferedImage) ReflectionTestUtils.getField(helper, "bufferedImage");
   }

   private static void assertBounds(Rectangle2D expected, Rectangle2D actual) {
      assertEquals(expected.getX(), actual.getX(), 0.1);
      assertEquals(expected.getY(), actual.getY(), 0.1);
      assertEquals(expected.getMaxX(), actual.getMaxX(), 0.1);
      assertEquals(expected.getMaxY(), actual.getMaxY(), 0.1);
   }

   private static String text(List<PdfContent.Text> texts) {
      StringBuilder all = new StringBuilder();
      texts.forEach(t -> all.append(t.text()));
      return all.toString();
   }

   private static TableDataVSAssembly table(boolean crosstab, Insets inset, int height,
                                            int titleHeight)
   {
      Viewsheet vs = new Viewsheet();
      TableDataVSAssembly table = crosstab ? new CrosstabVSAssembly(vs, "Table1") :
         new TableVSAssembly(vs, "Table1");
      vs.addAssembly(table);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      configure(info, inset, new Dimension(400, height), crosstab ? new double[0] :
         new double[] { 100, 100, 100 });
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setUserTitleHeight(false);
      RichTitle title = RichTitleTestHost.title(new TextRun("title", "Revenue"));

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + i, "Row " + i));
         title.getCells().add(cell);
      }

      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise");
      return table;
   }

   private static RichTitle wrapping() {
      RichTitle title = RichTitleTestHost.title(
         new TextRun("title", "At-Risk Subscriptions of every region and segment"));
      title.getCells().get(0).setMaxLines(2);

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + i, "Row " + i));
         title.getCells().add(cell);
      }

      return title;
   }

   private static VSTableLens lens(TableDataVSAssembly table, int rows) {
      VSTableLens lens = TableExportFixtures.lens(table, rows);

      for(int c = 0; c < 3; c++) {
         ((inetsoft.report.lens.DefaultTableLens) lens.getTable()).setBackground(0, c, HEADER);
      }

      return lens;
   }

   /**
    * Writes tables on one uncompressed page and keeps the title boxes.
    */
   private static final class Pdf extends PDFVSExporter {
      Pdf(boolean tagged, TableDataVSAssembly table) {
         this(tagged, table, new ByteArrayOutputStream());
      }

      private Pdf(boolean tagged, TableDataVSAssembly table, ByteArrayOutputStream out) {
         super(mock(LibManagerProvider.class), mock(Cluster.class), mock(FileSystemService.class),
               mock(DataSpace.class), out);
         this.out = out;
         helper = (PDFCoordinateHelper) super.getHelper();
         helper.getPrinter().setCompressText(false);
         helper.getPrinter().setAccessible(tagged);
         helper.createPage(new Dimension(600, 900));
         helper.setViewsheet(table.getViewsheet());
      }

      void write(TableDataVSAssembly table, VSTableLens lens) {
         AbstractVSExporter exporter = this;

         if(table instanceof CrosstabVSAssembly crosstab) {
            exporter.writeCrosstab(crosstab, lens);
         }
         else {
            exporter.writeTable((TableVSAssembly) table, lens);
         }
      }

      void writeTitle(TableDataVSAssembly table, int width, int height) {
         ((AbstractVSExporter) this).writeTableTitle(
            table.getViewsheet(), table.getTableDataVSAssemblyInfo(), width, height, NONE);
      }

      @Override
      public int getRichTitleHeight(TableDataVSAssemblyInfo info, int cardWidth, int gridWidth,
                                    int maxHeight)
      {
         measured++;
         return super.getRichTitleHeight(info, cardWidth, gridWidth, maxHeight);
      }

      @Override
      protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                   ResolvedRichTitle rich, Insets insets, String alt)
      {
         boxes.add(new Rectangle(box.getPixelOffset(), box.getPixelSize()));
         widths.add(rich.getWidth() + insets.left + insets.right);

         if(fail) {
            throw new IllegalStateException("title");
         }

         super.drawRichTitle(info, box, rich, insets, alt);
      }

      Rectangle2D output(Rectangle pixels) {
         return helper.scaleBounds(pixels);
      }

      PdfContent content() {
         return new PdfContent(document());
      }

      String document() {
         PDFPrinter printer = helper.getPrinter();
         printer.dispose();
         printer.close();
         return out.toString(StandardCharsets.ISO_8859_1);
      }

      private final List<Rectangle> boxes = new ArrayList<>();
      private final List<Integer> widths = new ArrayList<>();
      private final PDFCoordinateHelper helper;
      private final ByteArrayOutputStream out;
      private int measured;
      private boolean fail;
   }

   private static final Color HEADER = new Color(0x0A6E5C);
   private static final Color BOX = new Color(0xB45309);
}
