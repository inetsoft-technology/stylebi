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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.*;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.*;
import inetsoft.report.internal.*;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.*;
import inetsoft.util.graphics.SVGSupport;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * An export evaluates a table's title again: what a script wrote to the title is drawn as in the
 * same table with a plain title, and a title that fails doesn't take the rows with it.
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
class TableTitleEvaluationExportTest {
   @BeforeEach
   void setUp() {
      savedSvgSupport = SVGSupport._CACHE[0];
      // core has no batik: an SVG support that only gives plain graphics
      SVGSupport svg = mock(SVGSupport.class);
      when(svg.createSVGGraphics()).thenAnswer(
         inv -> new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics());
      SVGSupport._CACHE[0] = svg;
   }

   @AfterEach
   void tearDown() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aWrittenTitleIsDrawnAsInThePlainTwin(RichTitleTable kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, "title = 'Written'");
      info.setRichTitle(RichTitleTestHost.title(new TextRun("title", "='Eval' + 'uated'")));
      String richHtml = html();
      String richPrint = print();

      info.setRichTitle(null);
      info.setTitleValue("='Eval' + 'uated'");
      String plainHtml = html();
      String plainPrint = print();

      assertEquals(plainHtml, richHtml, "HTML");
      assertEquals(plainPrint, richPrint, "print");
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aRunAScriptWroteSurvives(RichTitleTable kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, "titleRun('amount').value = 'Written'");
      info.setRichTitle(RichTitleTestHost.title(
         TitleRunScriptFixture.named(new TextRun("r1", "='Eval' + 'uated'"), "amount")));

      assertEquals("Written", html());
      assertEquals("Written", print());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aFailingRunKeepsTheRowsAndTheOtherRuns(RichTitleTable kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, null);
      info.setRichTitle(RichTitleTestHost.title(
         new TextRun("title", "Sales"), new TextRun("r2", "=nothing.here")));

      // html() and print() check the rows
      assertTrue(html().startsWith("Sales"), "HTML");
      assertTrue(print().startsWith("Sales"), "print");
   }

   private TableDataVSAssemblyInfo add(RichTitleTable kind, String script) throws Exception {
      TableDataVSAssembly table = kind.add(chart.chart(), "Orders1", null);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();

      if(script != null) {
         info.setScript(script);
         info.setScriptEnabled(true);
      }

      return info;
   }

   // the dashboard is open, its scripts have run
   private void view() throws Exception {
      chart.box().executeView("Orders1", true);
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   // the text of the exported title
   private String html() throws Exception {
      view();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      HTMLVSExporter exporter = new HTMLVSExporter(out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      org.jsoup.nodes.Document page = Jsoup.parse(out.toString(StandardCharsets.UTF_8));
      assertTrue(page.select("tr").size() > 1, "the rows are written: " + page);
      return page.select("div[style*=box-sizing: border-box]").first().text();
   }

   // the text of the printed title
   private String print() throws Exception {
      view();
      PrintInfo printInfo = new PrintInfo();
      printInfo.setUnit("inches");
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(printInfo);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(
         new VSAssemblyLayout("Orders1", new Point(20, 30), new Dimension(400, 300)))));
      chart.vs().getLayoutInfo().setPrintLayout(layout);
      ReportSheet[] report = new ReportSheet[1];
      PDFVSExporter exporter = new PDFVSExporter(
         LibManagerProvider.getInstance(), Cluster.getInstance(), FileSystemService.getInstance(),
         DataSpace.getDataSpace(), new ByteArrayOutputStream())
      {
         @Override
         protected VsToReportConverter createReportConverter(ViewsheetSandbox box) {
            VsToReportConverter converter = spy(super.createReportConverter(box));
            doAnswer(inv -> report[0] = (ReportSheet) inv.callRealMethod())
               .when(converter).generateReport();
            return converter;
         }
      };

      try {
         exporter.export(chart.box(), "Current View", 0, null);
      }
      finally {
         chart.vs().getLayoutInfo().setPrintLayout(null);
      }

      List<ReportElement> elements = elements(report[0]);
      TableElementDef table = (TableElementDef) elements.stream()
         .filter(e -> e instanceof TableElementDef).findFirst().orElseThrow();
      assertTrue(table.getTable().moreRows(1), "the rows are printed");

      return elements.stream().filter(e -> e instanceof PainterElementDef).map(e -> {
         Painter painter = ((PainterElementDef) e).getPainter();
         return painter instanceof RichTitlePainter rich ?
            rich.getTitle().getCells().stream().flatMap(c -> c.getLines().stream())
               .flatMap(l -> l.getRuns().stream()).map(ResolvedRun::getText)
               .collect(Collectors.joining(" ")) :
            e instanceof TextBoxElementDef box ? box.getTextLens().getText() : "";
      }).filter(text -> !text.isEmpty()).collect(Collectors.joining("|"));
   }

   private static List<ReportElement> elements(ReportSheet report) {
      List<ReportElement> found = new ArrayList<>();

      for(Object element : report.getAllElements()) {
         if(element instanceof SectionElementDef section) {
            SectionBand band = section.getSection().getSectionContent()[0];

            for(int i = 0; i < band.getElementCount(); i++) {
               found.add(band.getElement(i));
            }
         }
      }

      return found;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private SVGSupport savedSvgSupport;
}
