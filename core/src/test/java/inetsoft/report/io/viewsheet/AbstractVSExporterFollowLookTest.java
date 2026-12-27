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

import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85409 (criterion 3): an export, print or email of an open dashboard draws a Follow
 * dashboard in the canonical light state, whatever look the viewer shows, in every format that has
 * a look, and draws an Always dark dashboard dark and an Always light one light. It works on a
 * private copy: the open runtime keeps what it shows. Expected values: the issue's criterion 3
 * (canonical light = MODERN_LIGHT, the state a scheduled run draws).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class AbstractVSExporterFollowLookTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);

      if(box != null) {
         box.dispose();
      }
   }

   // theme of the dashboard, mark of its sheet as the viewer shows it, light option, expected mark
   // drawn. 3a, 3b, 3c: Follow always light. 3e: Always dark dark. 3f: Always light light.
   // 3h: the option still lightens an Always dark dashboard.
   @ParameterizedTest
   @CsvSource({
      "follow,dark,false,light",
      "follow,light,false,light",
      "follow,dark,true,light",
      "dark,dark,false,dark",
      "dark,dark,true,light",
      "light,light,false,light",
      "light,dark,false,dark",
      "none,dark,false,dark"
   })
   void anExportDrawsTheLookTheCriterionNames(String theme, String shown, boolean lightOption,
                                              String drawn) throws Exception
   {
      Viewsheet vs = sheet(theme, mark(shown));
      box = sandbox(vs);
      String before = xml(vs);
      List<VizMark> marks = new ArrayList<>();
      // the option is the PDF's only; the Follow rule holds for every format
      AbstractVSExporter exporter = pdfLike(marks, lightOption);

      exporter.export(box, "Current View", 0, null);

      assertEquals(List.of(mark(drawn)), marks, "the mark of the text that was drawn");
      assertEquals(before, xml(vs), "3g: the open runtime's sheet is not changed by the export");
      assertSame(vs, box.getViewsheet());
   }

   // the format that has no look keeps the old path, and so does every dashboard that needs no change
   @Test
   void aDataOnlyFormatAndAnUnchangedSheetDrawFromTheSheetItself() throws Exception {
      Viewsheet dark = sheet("follow", VizMark.MODERN_DARK);
      box = sandbox(dark);

      assertNull(new CSVVSExporter().getExportLook(box), "CSV has no colours to bring back");
      assertNotNull(exporter(new ArrayList<>()).getExportLook(box));

      Viewsheet light = sheet("follow", VizMark.MODERN_LIGHT);
      ViewsheetSandbox lightBox = sandbox(light);

      try {
         assertNull(exporter(new ArrayList<>()).getExportLook(lightBox),
                    "a scheduled run (never stamped) draws as before");
      }
      finally {
         lightBox.dispose();
      }
   }

   // 3d: a bookmark's sandbox is a sheet of its own, and is brought back the same way
   @Test
   void aBookmarkSheetOfAFollowDashboardIsDrawnLight() throws Exception {
      Viewsheet bookmark = sheet("follow", VizMark.MODERN_DARK);
      box = sandbox(bookmark);
      List<VizMark> marks = new ArrayList<>();

      exporter(marks).export(box, "bm1", 1, null);

      assertEquals(List.of(VizMark.MODERN_LIGHT), marks);
   }

   // ---- helpers ----

   private ViewsheetSandbox box;

   private static VizMark mark(String name) {
      return "dark".equals(name) ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
   }

   /** One text assembly that carries the mark, as the viewer shows it. */
   private static Viewsheet sheet(String theme, VizMark shown) {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", new Worksheet());
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.setPixelSize(new java.awt.Dimension(100, 30));
      vs.addAssembly(text);
      text.getVSAssemblyInfo().initDefaultFormat();
      text.getVSAssemblyInfo().setVizMark(shown);
      vs.getVSAssemblyInfo().setVizMark(shown);

      // Always light and Always dark are stored as a mark only: no vizTheme
      vs.getViewsheetInfo().setVizTheme(
         "follow".equals(theme) ? ViewsheetInfo.VIZ_THEME_FOLLOW : null);

      return vs;
   }

   private static ViewsheetSandbox sandbox(Viewsheet vs) {
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Follow85409", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      ReflectionTestUtils.setField(
         box, ViewsheetSandbox.class, "wbox",
         new AssetQuerySandbox(new Worksheet(), null, new VariableTable()),
         AssetQuerySandbox.class);
      return box;
   }

   /** The shared export() of every format, recording the mark of each text it draws. */
   private static AbstractVSExporter exporter(List<VizMark> marks) {
      AbstractVSExporter exporter = mock(
         AbstractVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(inv -> {
         marks.add(((VSAssembly) inv.getArgument(0)).getVSAssemblyInfo().getVizMark());
         return null;
      }).when(exporter).writeText(any(VSAssembly.class), any());
      return exporter;
   }

   /** The same exporter, for a format that honours the light option. */
   private static AbstractVSExporter pdfLike(List<VizMark> marks, boolean light) {
      AbstractVSExporter exporter = mock(
         AbstractVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      doReturn(true).when(exporter).supportsLightExport();
      doAnswer(inv -> {
         marks.add(((VSAssembly) inv.getArgument(0)).getVSAssemblyInfo().getVizMark());
         return null;
      }).when(exporter).writeText(any(VSAssembly.class), any());
      exporter.setLightExport(light);
      return exporter;
   }

   private static String xml(Viewsheet vs) {
      java.io.StringWriter buf = new java.io.StringWriter();
      java.io.PrintWriter writer = new java.io.PrintWriter(buf);
      vs.writeXML(writer);
      writer.flush();
      return buf.toString();
   }
}
