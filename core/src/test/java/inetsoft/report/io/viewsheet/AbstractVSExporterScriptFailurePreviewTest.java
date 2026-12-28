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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.SectionElementDef;
import inetsoft.report.internal.TextBased;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import inetsoft.util.ThreadContext;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.awt.Point;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #81796: the Composer Preview export (ExportControllerService) re-runs every component
 * script in its design-mode print-layout loop. A failing script there must not fail the export.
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
class AbstractVSExporterScriptFailurePreviewTest {
   @Autowired
   ViewsheetService viewsheetService;
   @Autowired
   CoreLifecycleService coreLifecycleService;

   @Test
   void previewPrintLayoutExportSkipsFailingTextScript() throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      System.out.println("P3-PREVIEW mode=" + box.getMode() + " design=" +
                         (box.getMode() == inetsoft.uql.asset.AbstractSheet.SHEET_DESIGN_MODE));
      Viewsheet vs = box.getViewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text81796");
      text.getVSAssemblyInfo().setScript("noSuchFunction123();");
      text.getVSAssemblyInfo().setScriptEnabled(true);
      vs.addAssembly(text);
      // CSV needs a table, a plain one with no script
      vs.addAssembly(AbstractVSExporterScriptFailureDataTest.createAssembly(vs, "table"));

      ExportControllerService exportService = new ExportControllerService(
         viewsheetService, coreLifecycleService,
         new BinaryTransferService(FileSystemService.getInstance()));

      try {
         exportService.exportViewsheet(
            viewsheetResource.getRuntimeId(), FileFormatInfo.EXPORT_TYPE_CSV,
            "CSV", false, false, false, true, true, false, new String[0], false, false,
            new CSVConfig(), ThreadContext.getPrincipal());
      }
      catch(Throwable ex) {
         System.out.println("P3-CAUGHT preview " + ex.getClass().getName() + " <- " +
            String.join(" <- ", AbstractVSExporterScriptFailureDataTest.topFrames(ex, 12)));
         throw ex;
      }
   }

   // Feature #85586: a preview of dark content draws from an export view, which must keep what the
   // scripts of the design-mode loop left: the skipped failure and the values they set
   @ParameterizedTest
   @CsvSource({ "layout,1", "embedded,0", "inherited,0", "emptyLayout,1", "noLayout,1" })
   void aDarkPreviewShowsWhatADesignedOneShows(String kind, int warnings) throws Exception {
      build(kind, VizMark.MODERN_LIGHT);
      List<String> designed = export(true, false, null);
      build(kind, VizMark.MODERN_DARK);
      List<String> dark = export(true, true, null);

      assertTrue(designed.contains("SHARED"), "premise: a script's value is shown " + designed);
      assertEquals(designed, dark);
      assertEquals(warnings, warnings(dark));
      fix();
      assertEquals(0, warnings(export(true, true, null)), "the failure belongs to one preview");
   }

   // an export of the open sheet draws from its own sandbox, or a view of it, which outlives the file
   @ParameterizedTest
   @CsvSource({ "false,false", "false,true", "true,false", "true,true" })
   void anExportForgetsTheFailure(boolean light, boolean failed) throws Exception {
      build("noLayout", VizMark.MODERN_DARK);

      if(failed) {
         IOException failure = new IOException("disk full");
         assertSame(failure, assertThrows(IOException.class, () -> export(false, light, failure)));
      }
      else {
         assertEquals(1, warnings(export(false, light, null)), "premise");
      }

      assertNull(viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow()
                    .getExportSkippedScript());
      fix();
      assertEquals(0, warnings(export(false, light, null)));
      assertEquals(0, warnings(export(true, true, null)));
   }

   private static long warnings(List<String> texts) {
      return texts.stream().filter(text -> text.contains(WARNING)).count();
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(false);
      return event;
   }

   /** Replaces the content by a text that shows a script's value and one whose script fails. */
   private void build(String kind, VizMark mark) {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      Viewsheet vs = rvs.getViewsheet();

      for(Assembly assembly : vs.getAssemblies()) {
         vs.removeAssembly(assembly.getName());
      }

      vs.getLayoutInfo().setPrintLayout(null);
      Viewsheet owner = vs;

      if("embedded".equals(kind) || "inherited".equals(kind)) {
         owner = new Viewsheet();
         owner.setEntry(rvs.getEntry());
         owner.getVSAssemblyInfo().setName("Child");
      }

      addText(owner, "Shown", 0, "text = 'SHARED';");
      addText(owner, "Text81796", 40, "noSuchFunction123();");
      VizModernizeUtil.applyMark(owner, mark);

      if(owner != vs) {
         vs.addAssembly(owner);
      }

      PrintLayout layout = new PrintLayout();
      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      page.setMargin(new Margin(1, 0.5, 0.5, 0.5));
      layout.setPrintInfo(page);
      List<VSAssemblyLayout> items = new ArrayList<>();
      Viewsheet laidOut = "inherited".equals(kind) ? owner : vs;

      for(Assembly assembly : laidOut.getAssemblies()) {
         items.add(new VSAssemblyLayout(assembly.getName(), assembly.getPixelOffset(),
                                        new Dimension(200, 80)));
      }

      if(!"emptyLayout".equals(kind)) {
         layout.setVSAssemblyLayouts(items);
      }

      if(!"noLayout".equals(kind)) {
         laidOut.getLayoutInfo().setPrintLayout(layout);
      }
   }

   private static void addText(Viewsheet vs, String name, int y, String script) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.setTextValue(name);
      text.getVSAssemblyInfo().setScript(script);
      text.getVSAssemblyInfo().setScriptEnabled(true);
      text.getVSAssemblyInfo().setPixelOffset(new Point(0, y));
      vs.addAssembly(text);
   }

   private void fix() {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(assembly.getName().equals("Text81796")) {
            ((VSAssembly) assembly).getVSAssemblyInfo().setScriptEnabled(false);
         }
      }
   }

   /**
    * The texts of a PDF of the current view.
    * @param print   true for the Composer's print layout preview, false for the export dialog.
    * @param light   whether the PDF is to be drawn light, which a preview decides itself.
    * @param failure thrown when the sheet is drawn, or null.
    */
   private List<String> export(boolean print, boolean light, IOException failure)
      throws Exception
   {
      List<String> texts = new ArrayList<>();
      List<Boolean> lights = new ArrayList<>();

      try(MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> new PDFVSExporter(
               libManagerProvider, cluster, fileSystemService, dataSpace, inv.getArgument(2))
            {
               @Override
               protected void writeText(VSAssembly assembly, String txt) {
                  texts.add(txt);
               }

               @Override
               public void prepareSheet(Viewsheet vsheet, String sheet, ViewsheetSandbox box)
                  throws Exception
               {
                  super.prepareSheet(vsheet, sheet, box);

                  if(failure != null) {
                     assertNotNull(box.getExportSkippedScript(), "premise");
                     throw failure;
                  }
               }

               @Override
               public void write() {
                  lights.add(isLightExport());
                  List<?> reports =
                     (List<?>) ReflectionTestUtils.getField(this, PDFVSExporter.class, "reportList");

                  for(Object report : reports) {
                     for(Object element : ((ReportSheet) report).getAllElements()) {
                        addTexts((ReportElement) element, texts);
                     }
                  }
               }
            });
         new ExportControllerService(viewsheetService, coreLifecycleService,
                                     new BinaryTransferService(fileSystemService))
            .exportViewsheet(viewsheetResource.getRuntimeId(), FileFormatInfo.EXPORT_TYPE_PDF, null,
                             false, false, false, true, print, false, new String[0], false, false,
                             !print && light, null, ThreadContext.getPrincipal());
      }

      assertEquals(List.of(light), lights, "premise");
      return texts;
   }

   private static void addTexts(ReportElement element, List<String> texts) {
      if(element instanceof SectionElementDef section) {
         for(ReportElement child : section.getElements()) {
            addTexts(child, texts);
         }
      }
      else if(element instanceof TextBased text && text.getText() != null) {
         texts.add(text.getText());
      }
   }

   private static final String WARNING = "A component script failed";
   @Autowired
   LibManagerProvider libManagerProvider;
   @Autowired
   Cluster cluster;
   @Autowired
   FileSystemService fileSystemService;
   @Autowired
   DataSpace dataSpace;

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());
}
