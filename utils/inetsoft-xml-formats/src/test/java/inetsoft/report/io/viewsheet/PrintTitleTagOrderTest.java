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

import inetsoft.report.PdfAltTexts;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.vslayout.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A tagged print layout reads a rich title before the chart or table it belongs to.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class PrintTitleTagOrderTest {
   @Test
   void aTitleIsReadBeforeItsChartOrTable() throws Exception {
      chart.use(TitleRunScriptFixture.title(new TextRun("title", "Chart title")));
      RichTitleTable.TABLE.add(chart.chart(), "Orders1",
                               TitleRunScriptFixture.title(new TextRun("title", "Table title")));
      PrintLayout layout = new PrintLayout();
      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      layout.setPrintInfo(page);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(
         new VSAssemblyLayout(TitleRunScriptFixture.CHART, new Point(20, 30),
                              new Dimension(420, 300)),
         new VSAssemblyLayout("Orders1", new Point(20, 350), new Dimension(420, 300)))));
      chart.vs().getLayoutInfo().setPrintLayout(layout);
      String pdf = pdf();
      assertEquals(List.of("Chart title", "Chart1", "Table title"), PdfAltTexts.altTexts(pdf));
      int table = pdf.indexOf("/S /Table");
      assertTrue(table > 0, "premise: a tagged table");
      assertTrue(pdf.indexOf("Table title") < table, "the table's title comes first");
   }

   private String pdf() throws Exception {
      String accessible = SreeEnv.getProperty("accessibility.enabled");
      String compress = SreeEnv.getProperty("pdf.compress.text");
      SreeEnv.setProperty("accessibility.enabled", "true");
      SreeEnv.setProperty("pdf.compress.text", "false");

      try {
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         VSExporter exporter = AbstractVSExporter.getVSExporter(
            FileFormatInfo.EXPORT_TYPE_PDF, PortalThemesManager.getColorTheme(), out);
         exporter.export(chart.box(), "Current View", 0, null);
         exporter.write();
         return out.toString(StandardCharsets.ISO_8859_1);
      }
      finally {
         SreeEnv.setProperty("accessibility.enabled", accessible);
         SreeEnv.setProperty("pdf.compress.text", compress);
      }
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
}
