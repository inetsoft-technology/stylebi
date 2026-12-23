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
package inetsoft.report.io.viewsheet;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A table with a rich title is exported as the same table with an empty title of the same
 * height, and the title drawn on it: the header starts right below the title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TableRichTitleExportTest {
   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   // an embedded table is written by the table's own helper
   @EnumSource(value = RichTitleTable.class, names = "EMBEDDED", mode = EnumSource.Mode.EXCLUDE)
   void theTitleAndTheRowsStayTogether(RichTitleTable kind) throws Exception {
      TableDataVSAssembly table = kind.add(chart.chart(), "Orders1", title());
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      int lane = info.getTitleHeight();
      int stored = info.getTitleHeightValue();
      String flat = info.getTitle();

      if(info instanceof TableVSAssemblyInfo plain) {
         plain.setMaxRows(20);
      }

      for(int format : FORMATS) {
         byte[] rich = export(format);
         info.setRichTitle(null);
         info.setTitleValue(flat);
         String low = text(format, export(format));
         info.setUserTitleHeight(true);
         info.setTitleHeightValue(lane);
         String twin = text(format, export(format));
         info.setTitleValue("");
         byte[] blank = export(format);
         info.setUserTitleHeight(false);
         info.setTitleHeightValue(stored);
         info.setRichTitle(title());

         // no message with the whole document
         assertFalse(low.equals(twin), "premise: the title's height matters, format " + format);

         if(format == FileFormatInfo.EXPORT_TYPE_HTML) {
            assertTrue(twin.equals(text(format, rich)), "format " + format);
            continue;
         }

         assertFalse(twin.equals(text(format, rich)), "the runs are drawn, format " + format);

         if(format == FileFormatInfo.EXPORT_TYPE_PNG) {
            Rectangle drawn = difference(rich, blank);
            assertTrue(drawn.height > lane / 2, "a title of three rows: " + drawn);
            assertTrue(drawn.height <= lane, "nothing but the lane differs: " + drawn);
         }
      }
   }

   // the lane's own fill is that of the empty title, so what is added are the runs
   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = "EMBEDDED", mode = EnumSource.Mode.EXCLUDE)
   void anSvgTitleIsShapes(RichTitleTable kind) throws Exception {
      RichTitle title = title();
      title.getCells().forEach(
         c -> c.getRuns().forEach(run -> run.setForeground(RunColor.parse("#19766d"))));
      TableDataVSAssembly table = kind.add(chart.chart(), "Orders1", title);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      int lane = info.getTitleHeight();
      String rich = svg();
      info.setRichTitle(null);
      info.setTitleValue("");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(lane);
      String blank = svg();

      assertTrue(rich.contains("rgb(25,118,109)"), "the runs' colour");
      assertFalse(blank.contains("rgb(25,118,109)"), "premise");
      assertEquals(blank.split("<image", -1).length, rich.split("<image", -1).length);
      assertEquals(blank.split("<text", -1).length, rich.split("<text", -1).length,
                   "the rows, and no text for the title");
   }

   private String svg() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      SVGVSExporter exporter = new SVGVSExporter(out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toString(StandardCharsets.UTF_8);
   }

   // the bounds of the pixels that differ
   private static Rectangle difference(byte[] a, byte[] b) throws IOException {
      BufferedImage one = ImageIO.read(new ByteArrayInputStream(a));
      BufferedImage two = ImageIO.read(new ByteArrayInputStream(b));
      assertEquals(two.getWidth(), one.getWidth());
      assertEquals(two.getHeight(), one.getHeight());
      Rectangle bounds = new Rectangle(-1, -1);

      for(int y = 0; y < one.getHeight(); y++) {
         for(int x = 0; x < one.getWidth(); x++) {
            if(one.getRGB(x, y) != two.getRGB(x, y)) {
               bounds.add(new Rectangle(x, y, 1, 1));
            }
         }
      }

      return bounds;
   }

   private byte[] export(int format) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      VSExporter exporter = AbstractVSExporter.getVSExporter(
         format, PortalThemesManager.getColorTheme(), out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      byte[] bytes = out.toByteArray();
      assertTrue(bytes.length > 0, "premise: format " + format);
      return bytes;
   }

   private static String text(int format, byte[] bytes) throws IOException {
      return switch(format) {
         case FileFormatInfo.EXPORT_TYPE_EXCEL, FileFormatInfo.EXPORT_TYPE_POWERPOINT -> unzip(bytes);
         case FileFormatInfo.EXPORT_TYPE_PDF -> undated(bytes);
         case FileFormatInfo.EXPORT_TYPE_PNG -> Arrays.toString(bytes);
         default -> new String(bytes, StandardCharsets.UTF_8);
      };
   }

   // without the dates, plain or hex strings, and the random ID
   private static String undated(byte[] bytes) {
      String pdf = new String(bytes, StandardCharsets.ISO_8859_1)
         .replaceAll("/(CreationDate|ModDate)\\s*(\\([^)]*\\)|<[0-9A-Fa-f\\s]*>)", "")
         .replaceAll("/ID\\s*\\[[^]]*]", "");
      assertFalse(pdf.contains("/CreationDate"), "premise: the date is taken out");
      return pdf;
   }

   // every part but the document's own dates
   private static String unzip(byte[] bytes) throws IOException {
      StringBuilder parts = new StringBuilder();

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            if(!entry.getName().startsWith("docProps")) {
               parts.append(entry.getName()).append('\n')
                  .append(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
            }
         }
      }

      return parts.toString();
   }

   private static RichTitle title() {
      RichTitle title = RichTitleTestHost.title(new TextRun("title", "Sales"));

      for(int i = 1; i < 3; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(i, 0);
         cell.getRuns().add(new TextRun("r" + (i + 1), "Row " + i));
         title.getCells().add(cell);
      }

      return title;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);

   private static final int[] FORMATS = {
      FileFormatInfo.EXPORT_TYPE_POWERPOINT, FileFormatInfo.EXPORT_TYPE_PDF,
      FileFormatInfo.EXPORT_TYPE_HTML, FileFormatInfo.EXPORT_TYPE_PNG };
}
