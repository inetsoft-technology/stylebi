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
import inetsoft.report.PdfContent;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.io.viewsheet.pdf.PDFCoordinateHelper;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A dashboard's PDF shows a table's rich title as evaluated for that export, on its own lane.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TableTitleSheetExportTest {
   @BeforeEach
   void setUp() {
      source = chart.chart();
      sheet = chart.vs();
      sheet.removeAssembly(TitleRunScriptFixture.CHART);
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   // the plain twin has no text and the same title height
   @ParameterizedTest
   @CsvSource({ "TABLE,true", "TABLE,false", "EMBEDDED,true", "CROSSTAB,true", "CROSSTAB,false",
                "FREEHAND,true", "FREEHAND,false" })
   void theRestOfTheFileIsThePlainTwins(RichTitleTable kind, boolean match) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, sheet, title("Quarterly", "Revenue"));
      int lane = info.getTitleHeight();
      assertTrue(lane > 30, "premise: a lane of two rows, " + lane);
      PdfContent rich = export(match);

      info.setRichTitle(null);
      info.setTitleValue("");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(lane);
      PdfContent twin = export(match);

      assertTrue(twin.texts().size() > 1, "premise: the twin has rows");
      rich.find("Quarterly");
      double end = rich.find("Revenue").baseline();
      List<PdfContent.Text> rows = rich.texts().stream().filter(t -> t.baseline() > end).toList();
      assertEquals(twin.texts().stream().map(TableTitleSheetExportTest::place).toList(),
                   rows.stream().map(TableTitleSheetExportTest::place).toList());
      assertEquals(twin.fills().stream().map(PdfContent.Path::bounds).toList(),
                   rich.fills().stream().map(PdfContent.Path::bounds).toList());
   }

   @Test
   void aTitleWrittenByAScriptIsExported() throws Exception {
      TableDataVSAssemblyInfo info =
         add(RichTitleTable.TABLE, sheet, title("='Des' + 'ign'", "Revenue"));
      export(true).find("Design");

      info.setScriptEnabled(true);
      info.setScript("title = 'Written'; titleRun('r1').value = 'Second';");
      PdfContent pdf = export(true);

      pdf.find("Written");
      pdf.find("Second");
      assertFalse(pdf.text().contains("Design"), pdf.text());
   }

   @Test
   void aTitleValueThatFailsKeepsTheRows() throws Exception {
      TableDataVSAssemblyInfo info = add(RichTitleTable.TABLE, sheet, title("Quarterly", "Revenue"));
      List<String> rows = rows(export(true));
      info.setRichTitle(title("Quarterly", "=nowhere.to.be.found"));
      PdfContent pdf = export(true);

      pdf.find("Quarterly");
      assertTrue(rows.size() > 10, "premise: " + rows);
      List<String> all = pdf.texts().stream().map(PdfContent.Text::text).toList();
      assertTrue(Collections.indexOfSubList(all, rows) >= 0, rows + " in " + all);
   }

   @Test
   void aTableInAnEmbeddedDashboardHasItsTitleOnItsLane() throws Exception {
      Viewsheet inner = new Viewsheet();
      ReflectionTestUtils.invokeMethod(inner, "setBaseWorksheet", sheet.getBaseWorksheet());
      inner.setEntry(sheet.getRuntimeEntry());
      inner.createVSAssembly("VS1");
      sheet.addAssembly(inner);
      inner.getVSAssemblyInfo().setPixelOffset(new Point(130, 70));
      TableDataVSAssemblyInfo info =
         add(RichTitleTable.TABLE, inner, title("Quarterly", "Revenue"));
      info.setPixelOffset(new Point(25, 45));
      inner.layout();
      sheet.layout();
      Exporter exporter = new Exporter();
      PdfContent pdf = exporter.export(true);
      // the embedded sheet is trimmed to its content
      Rectangle2D lane = ((AbstractVSExporter) exporter).getHelper().scaleBounds(
         new Rectangle(130, 70, 400, info.getTitleHeight()));

      PdfContent.Text title = pdf.find("Quarterly");
      assertTrue(lane.contains(title.x(), title.baseline()), title + " in " + lane);
      PdfContent.Text last = pdf.find("Revenue");
      assertTrue(lane.contains(last.x(), last.baseline()), last + " in " + lane);
   }

   @Test
   void eachSheetOfAFileHasItsOwnTitle() throws Exception {
      TableDataVSAssemblyInfo info =
         add(RichTitleTable.TABLE, sheet, title("=parameter.state", "Revenue"));
      Exporter exporter = new Exporter();
      exporter.setMatchLayout(true);

      for(String state : new String[] { "First", "Later" }) {
         chart.box().getVariableTable().put("state", state);
         exporter.export(chart.box(), state, "First".equals(state) ? 0 : 1, null);
      }

      String text = exporter.content().text();
      assertEquals(2, text.split("Revenue", -1).length - 1, "a title on each page: " + text);
      assertTrue(text.contains("First") && text.indexOf("First") < text.indexOf("Later"), text);
      assertEquals(text.indexOf("Later"), text.lastIndexOf("Later"));
   }

   private static String place(PdfContent.Text text) {
      return text.text() + "@" + Math.round(text.x()) + "," + Math.round(text.baseline());
   }

   // the texts below the title
   private static List<String> rows(PdfContent pdf) {
      double end = pdf.find("Revenue").baseline();
      return pdf.texts().stream().filter(t -> t.baseline() > end).map(PdfContent.Text::text)
         .toList();
   }

   private PdfContent export(boolean match) throws Exception {
      return new Exporter().export(match);
   }

   private TableDataVSAssemblyInfo add(RichTitleTable kind, Viewsheet vs, RichTitle title) {
      SourceInfo data = new SourceInfo(SourceInfo.ASSET, null, source.getTableName());
      ColumnSelection columns = (ColumnSelection) ((TableAssembly) sheet.getBaseWorksheet()
         .getAssembly(source.getTableName())).getColumnSelection(true).clone();
      TableDataVSAssembly table = kind.create(vs, "Orders1", data, columns);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      table.initDefaultFormat();
      info.setPadding(new Insets(0, 0, 0, 0));
      info.setRichTitle(title);

      if(info instanceof TableVSAssemblyInfo plain) {
         plain.setMaxRows(20);
      }

      vs.addAssembly(table);
      return info;
   }

   private static RichTitle title(String first, String second) {
      RichTitle title = RichTitleTestHost.title(new TextRun("title", first));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(1, 0);
      TextRun run = new TextRun("r1", second);
      run.setName("r1");
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   private final class Exporter extends PDFVSExporter {
      private Exporter() {
         this(new ByteArrayOutputStream());
      }

      private Exporter(ByteArrayOutputStream out) {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(), out);
         this.out = out;
         ((PDFCoordinateHelper) super.getHelper()).getPrinter().setCompressText(false);
      }

      private PdfContent export(boolean match) throws Exception {
         setMatchLayout(match);
         export(chart.box(), "Current View", 0, null);
         return content();
      }

      private PdfContent content() throws Exception {
         write();
         return new PdfContent(out.toString(StandardCharsets.ISO_8859_1));
      }

      private final ByteArrayOutputStream out;
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private ChartVSAssembly source;
   private Viewsheet sheet;
}
