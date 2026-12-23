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

import inetsoft.report.ReportElement;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.ReportSheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.PainterElementDef;
import inetsoft.report.internal.SectionElementDef;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.web.viewsheet.service.PrintLayoutHighlightFixture;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The element of a markdown text box must carry the box's font: a box split over two pages hands
 * the element's font to the presenter, so another font would be painted than was measured.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PrintLayoutHighlightFixture.TestConfig.class,
                                  PDFVSExporterPrintLayoutMarkdownFontTest.Policy.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFVSExporterPrintLayoutMarkdownFontTest {
   @Configuration
   static class Policy {
      @Bean
      @Primary
      public MarkdownTextBoxPolicy allMarkdown() {
         return name -> true;
      }
   }

   @Test
   void markdownElementCarriesTheBoxFont() throws Exception {
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());

      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setTextValue("## Insights");
      info.setText("## Insights");
      info.getFormat().getDefaultFormat()
         .setFontValue(VSAssemblyInfo.getDefaultFont(Font.PLAIN, 11));

      PrintInfo printInfo = new PrintInfo();
      printInfo.setUnit("inches");
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(printInfo);
      layout.setScaleFont(1f);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(new VSEditableAssemblyLayout(
         info, "wizMarkdownInsights_0", new Point(0, 0), new Dimension(400, 100)))));
      vs.getLayoutInfo().setPrintLayout(layout);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84883", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box = new ViewsheetSandbox(vs, Viewsheet.SHEET_RUNTIME_MODE, null,
                                                  false, entry);

      try {
         box.processOnInit();
         box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);

         PDFVSExporter exporter = (PDFVSExporter) AbstractVSExporter.getVSExporter(
            FileFormatInfo.EXPORT_TYPE_PDF, null, new ByteArrayOutputStream(), false, null);
         exporter.setAssetEntry(entry);
         exporter.setSandbox(box);
         exporter.export(box, "Current View", 0, null);

         Field field = PDFVSExporter.class.getDeclaredField("reportList");
         field.setAccessible(true);
         List<?> reports = (List<?>) field.get(exporter);
         assertEquals(1, reports.size(), "the sheet should be exported through the print layout");

         List<ReportElement> painters = painters((ReportSheet) reports.get(0));
         assertEquals(1, painters.size());
         assertEquals(11, painters.get(0).getFont().getSize());
      }
      finally {
         box.dispose();
      }
   }

   private static List<ReportElement> painters(ReportSheet report) {
      List<ReportElement> painters = new ArrayList<>();

      for(Object element : report.getAllElements()) {
         if(element instanceof SectionElementDef section) {
            for(var band : section.getSection().getSectionContent()) {
               for(int i = 0; i < band.getElementCount(); i++) {
                  if(band.getElement(i) instanceof PainterElementDef painter) {
                     painters.add(painter);
                  }
               }
            }
         }
         else if(element instanceof PainterElementDef painter) {
            painters.add(painter);
         }
      }

      return painters;
   }
}
