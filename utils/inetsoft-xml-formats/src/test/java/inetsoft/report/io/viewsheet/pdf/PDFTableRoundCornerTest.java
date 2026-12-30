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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.PdfContent;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cells at the rounded corners of a table without padding are drawn under the round clip, also
 * after the text of the cells before them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class PDFTableRoundCornerTest {
   // the heights end with the last row
   @ParameterizedTest
   @CsvSource({ "TABLE,298", "CROSSTAB,106" })
   void theLastRowIsClippedToTheRoundCorners(RichTitleTable kind, int height) throws Exception {
      TableDataVSAssemblyInfo info =
         kind.add(chart.chart(), "Orders1", null).getTableDataVSAssemblyInfo();
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);

      if(info instanceof TableVSAssemblyInfo table) {
         table.setMaxRows(10);
      }

      info.setPadding(new Insets(0, 0, 0, 0));
      info.setPixelSize(new Dimension(400, height));
      info.getFormat().getUserDefinedFormat().setRoundCorner(RADIUS);
      // the page is larger than the table
      TextVSAssembly text = new TextVSAssembly(chart.vs(), "Text1");
      text.getVSAssemblyInfo().setPixelOffset(new Point(600, 500));
      chart.vs().addAssembly(text);
      chart.vs().layout();

      Rectangle card = new Rectangle(0, 0, 400, height);
      List<PdfContent.Path> lines = new PdfContent(pdf()).strokes().stream()
         .filter(line -> line.bounds().getMinY() > height - 30 &&
            line.bounds().getMaxY() > height - RADIUS / 2.0)
         .toList();
      List<PdfContent.Path> left =
         lines.stream().filter(line -> line.bounds().getMinX() < 1).toList();
      List<PdfContent.Path> right =
         lines.stream().filter(line -> line.bounds().getMaxX() > 399).toList();

      assertFalse(left.isEmpty(), "premise: grid lines at the lower left corner");
      assertFalse(right.isEmpty(), "premise: grid lines at the lower right corner");
      left.forEach(line -> assertEquals(card, line.clip().getBounds(), "left: " + line));
      right.forEach(line -> assertEquals(card, line.clip().getBounds(), "right: " + line));
   }

   private String pdf() throws Exception {
      String compress = SreeEnv.getProperty("pdf.compress.text");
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
         SreeEnv.setProperty("pdf.compress.text", compress);
      }
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);

   private static final int RADIUS = 24;
}
