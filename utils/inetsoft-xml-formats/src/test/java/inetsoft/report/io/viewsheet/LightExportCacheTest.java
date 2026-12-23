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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.FormTableLens;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Color;
import java.awt.Dimension;
import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.reflect.Constructor;
import java.util.*;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: a light export draws nothing from the graphs and view tables the viewer has
 * already built dark, and leaves none of its own to the viewer, in the sheet and in an embedded one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
@Tag("integration")
class LightExportCacheTest {
   @BeforeEach
   void openDarkDashboard() throws Exception {
      rvs = vsResource.getRuntimeViewsheet();
      box = rvs.getViewsheetSandbox().orElseThrow();
      vs = box.getViewsheet();

      // without a style, whose text colours outrank the mark's
      ((TableVSAssembly) vs.getAssembly(TABLE)).getTableDataVSAssemblyInfo()
         .setTableStyleValue(null);
      box.resetDataMap(TABLE);
      Viewsheet child = vs.clone();
      child.setEntry(rvs.getEntry());
      child.getVSAssemblyInfo().setName(CHILD);
      addChart(child);
      addChart(vs);
      // before it is embedded, as a mark change skips embedded content
      VizModernizeUtil.applyMark(child, VizMark.MODERN_DARK);
      vs.addAssembly(child);
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);
      // a script-made runtime axis, which the clone of the chart shares with the live one
      VSChartInfo cinfo = ((ChartVSAssembly) vs.getAssembly(CHART)).getVSChartInfo();
      cinfo.setRTAxisDescriptor((AxisDescriptor) cinfo.getAxisDescriptor().clone());

      // the viewer has drawn everything
      assertLook(box, DARK);
      // what any export leaves, such as the CSS parameters of an embedded sheet
      export(box, rvs, false);
      assertLook(box, DARK);
   }

   @Test
   void aLightExportDrawsLightAndLeavesTheViewerDark() throws Exception {
      VGraphPair viewerPair = box.getVGraphPair(CHART, true, null);
      Map<String, String> before = LookDump.of(vs);

      Capture light = export(box, null, true);

      assertEquals(Set.of(LIGHT.label), light.chartLabels, "drawn charts");
      assertEquals(Set.of(LIGHT.cell), light.cells, "drawn tables");
      assertEquals(Set.of(LIGHT.label), light.cachedLabels, "graphs from the cache");
      assertFalse(viewerPair.isCancelled(), "the viewer may still be drawing it");
      assertSame(vs, box.getViewsheet());
      assertSame(viewerPair, box.getVGraphPair(CHART, true, null), "what the viewer has drawn stays");
      assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
      assertLook(box, DARK);
      assertEquals(DARK.label, runtimeAxisColor(), "the shared runtime axis");
   }

   @Test
   void anExportAsDesignedDrawsDarkFromTheCache() throws Exception {
      VGraphPair viewerPair = box.getVGraphPair(CHART, true, null);
      VSTableLens viewerLens = box.getVSTableLens(TABLE, false);

      Capture designed = export(box, null, false);

      assertEquals(Set.of(DARK.label), designed.chartLabels);
      assertEquals(Set.of(DARK.cell), designed.cells);
      assertSame(viewerPair, box.getVGraphPair(CHART, true, null), "no cache is dropped");
      assertSame(viewerLens, box.getVSTableLens(TABLE, false));
   }

   @Test
   void theChoiceIsPerExport() throws Exception {
      for(boolean light : new boolean[] { true, false, true, false }) {
         Capture capture = export(box, null, light);
         Look look = light ? LIGHT : DARK;
         assertEquals(Set.of(look.label), capture.chartLabels);
         assertEquals(Set.of(look.cell), capture.cells);
      }
   }

   // a bookmark has its own sandbox, but its export also shows its sheet to the viewer's, for the
   // annotations
   @Test
   void aLightBookmarkExportLeavesTheViewerDark() throws Exception {
      // the viewer draws again below, which leaves its own marks in the formats
      LookDump.forgetDrawn(box);
      assertLook(box, DARK);
      Map<String, String> before = LookDump.of(vs);
      ViewsheetSandbox bookmark = new ViewsheetSandbox(
         vs.clone(), Viewsheet.SHEET_RUNTIME_MODE, rvs.getUser(), false, rvs.getEntry());

      try {
         Capture light = new Capture();
         // a request of the viewer in the middle of it
         light.onDraw = () -> assertLook(box, DARK);
         light.setLightExport(true);
         light.setRuntimeViewsheet(rvs);
         light.export(bookmark, "Bookmark", 1, null);

         assertEquals(Set.of(LIGHT.label), light.chartLabels);
         assertEquals(Set.of(LIGHT.cell), light.cells);
         assertSame(vs, rvs.getViewsheet());
         assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
         assertLook(box, DARK);
      }
      finally {
         bookmark.dispose();
      }
   }

   @Test
   void aFailedLightExportLeavesTheViewerDark() {
      Map<String, String> before = LookDump.of(vs);
      Capture failing = new Capture();
      failing.failure = new IllegalStateException("disk full");
      failing.setLightExport(true);
      failing.setRuntimeViewsheet(rvs);

      assertThrows(IllegalStateException.class, () -> failing.export(box, "View", 0, null));

      assertSame(vs, box.getViewsheet());
      assertSame(vs, rvs.getViewsheet());
      assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
      assertDoesNotThrow(() -> assertLook(box, DARK));
      assertDoesNotThrow(
         () -> assertEquals(Set.of(DARK.label), export(box, null, false).chartLabels));
   }

   // R-A: an overlapping export would take the light copy for the original and restore it
   @Test
   void overlappingExportsOfOneDashboardWait() throws Exception {
      CountDownLatch drawing = new CountDownLatch(1);
      CountDownLatch proceed = new CountDownLatch(1);
      ExecutorService threads = Executors.newFixedThreadPool(2);

      try {
         Capture light = new Capture();
         light.onDraw = () -> {
            drawing.countDown();
            proceed.await(30, TimeUnit.SECONDS);
         };
         light.setLightExport(true);
         light.setRuntimeViewsheet(rvs);
         Capture designed = new Capture();
         designed.setRuntimeViewsheet(rvs);

         Future<?> first = threads.submit(() -> run(light));

         if(!drawing.await(60, TimeUnit.SECONDS)) {
            first.get(1, TimeUnit.SECONDS);
            fail("the light export draws no chart");
         }

         CountDownLatch started = new CountDownLatch(1);
         Future<?> second = threads.submit(() -> {
            started.countDown();
            return run(designed);
         });
         assertTrue(started.await(30, TimeUnit.SECONDS));
         assertThrows(TimeoutException.class, () -> second.get(1, TimeUnit.SECONDS));
         assertTrue(designed.chartLabels.isEmpty(), "nothing is drawn while the first one runs");
         proceed.countDown();
         first.get(60, TimeUnit.SECONDS);
         second.get(60, TimeUnit.SECONDS);

         assertEquals(Set.of(LIGHT.label), light.chartLabels);
         assertEquals(Set.of(DARK.label), designed.chartLabels);
         assertSame(vs, rvs.getViewsheet());
         assertLook(box, DARK);
      }
      finally {
         proceed.countDown();
         threads.shutdownNow();
         assertTrue(threads.awaitTermination(60, TimeUnit.SECONDS));
      }
   }

   // R-E: a bookmark starts from a copy of the viewer's sheet, not of the light copy that takes its
   // place at that moment. A refresh asks for one while it holds the sandbox lock, so it must not
   // wait for the export
   @Test
   void aBookmarkRequestedDuringALightExportIsDark() throws Exception {
      IdentityID user = IdentityID.getIdentityIDFromKey(rvs.getUser().getName());
      rvs.addBookmark("Mine", VSBookmarkInfo.PRIVATE, user, false);
      CountDownLatch drawing = new CountDownLatch(1);
      CountDownLatch proceed = new CountDownLatch(1);
      ExecutorService threads = Executors.newFixedThreadPool(4);

      try {
         Capture light = new Capture();
         light.onDraw = () -> {
            assertSame(vs, rvs.getViewsheet(), "the viewer never gets the light copy");
            drawing.countDown();
            proceed.await(30, TimeUnit.SECONDS);
         };
         light.setLightExport(true);
         light.setRuntimeViewsheet(rvs);
         Future<?> export = threads.submit(() -> run(light));

         if(!drawing.await(60, TimeUnit.SECONDS)) {
            export.get(1, TimeUnit.SECONDS);
            fail("the light export draws no chart");
         }

         List<Future<Viewsheet>> bookmarks = new ArrayList<>();

         for(String name : new String[] {
            "Mine", VSBookmark.HOME_BOOKMARK, "Mine(" + user.convertToKey() + ")" })
         {
            bookmarks.add(threads.submit(() -> {
               ThreadContext.setContextPrincipal(rvs.getUser());
               return rvs.getOriginalBookmark(name, rvs.getEntry().getOrgID());
            }));
         }

         Map<String, String> live = marks(vs);

         for(Future<Viewsheet> bookmark : bookmarks) {
            assertEquals(live, marks(bookmark.get(20, TimeUnit.SECONDS)));
         }

         assertFalse(export.isDone(), "the export still runs");
         proceed.countDown();
         export.get(60, TimeUnit.SECONDS);
      }
      finally {
         proceed.countDown();
         threads.shutdownNow();
         assertTrue(threads.awaitTermination(60, TimeUnit.SECONDS));
      }
   }

   // what the cluster keeps, and what undo goes back to
   @Test
   void theSavedStateAndCheckpointsOfALightExportAreDark() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      String before = savedSheet(mapper);
      List<String> during = new ArrayList<>();
      List<Viewsheet> checkpoints = new ArrayList<>();
      int points = rvs.size();
      Capture light = new Capture();
      light.onDraw = () -> {
         Viewsheet live = rvs.getViewsheet();
         during.add(savedSheet(mapper));

         if(checkpoints.isEmpty()) {
            rvs.addCheckpoint(live.prepareCheckpoint());
            rvs.replaceCheckpoint(live.prepareCheckpoint());
            // stored after the export
            checkpoints.add(live.prepareCheckpoint());
         }
      };
      light.setLightExport(true);
      light.setRuntimeViewsheet(rvs);
      light.export(box, "View", 0, null);

      assertEquals(List.of(before, before), during);
      assertEquals(points + 1, rvs.size());
      rvs.addCheckpoint(checkpoints.get(0));
      assertTrue(rvs.undo(null));
      assertEquals(hostMarks(vs), hostMarks(rvs.getViewsheet()));
      assertTrue(rvs.redo(null));
      assertEquals(hostMarks(vs), hostMarks(rvs.getViewsheet()));
   }

   private String savedSheet(ObjectMapper mapper) {
      Object state = ReflectionTestUtils.invokeMethod(rvs, "saveState", mapper);
      byte[] delta = ReflectionTestUtils.invokeMethod(state, "getVsDelta");
      return ReflectionTestUtils.invokeMethod(state, "getVs") + "/" + Arrays.toString(delta);
   }

   // the editor works on a copy of the whole dashboard, which replaces it at the end
   @Test
   void anEditorOpenedDuringALightExportLeavesTheViewerDark() throws Exception {
      addScript();
      Map<String, String> before = colors(vs);
      VSBindingService binding = bindingService();
      List<String> editors = new ArrayList<>();

      duringALightExport(() ->
         editors.add(binding.createRuntimeSheet(rvs.getID(), true, false, rvs.getUser(), CHART)));
      binding.finishEdit(viewsheetService, editors.get(0), CHART, null, null, rvs.getUser());

      assertNotSame(vs, rvs.getViewsheet(), "premise: the editor's sheet is live");
      // the embedded sheet is not stored, so the editor's runtime has no content for it
      List<String> changed = new ArrayList<>(
         LookDump.diff(before, colors(rvs.getViewsheet())));
      changed.removeIf(line -> line.startsWith("/" + CHILD));
      assertEquals(List.of(), changed);
      assertEquals(DARK.label, labelColor(box.getVGraphPair(CHART, true, null)));
      assertEquals(DARK.cell, box.getVSTableLens(TABLE, false).getForeground(1, 0));
   }

   // "(Home)" saves the dashboard itself from the viewer
   @Test
   void theHomeBookmarkSavedDuringALightExportIsDark() throws Exception {
      addScript();
      ViewsheetService engine = mock(ViewsheetService.class);
      List<Map<String, String>> saved = new ArrayList<>();
      doAnswer(inv -> saved.add(colors(inv.getArgument(0)))).when(engine)
         .setViewsheet(any(), any(), any(), anyBoolean(), anyBoolean());
      VSBookmarkService bookmarks = new VSBookmarkService(
         mock(VSObjectService.class), engine, mock(SecurityEngine.class),
         mock(ScheduleManager.class), mock(Cluster.class), mock(XSessionService.class));

      Step save = () -> assertTrue(bookmarks.saveHomeBookmarkAsset(
         rvs, rvs.getUser(), mock(CommandDispatcher.class), null, null));
      // saving drops runtime values, so compare with a save without an export
      save.run();
      Map<String, String> expected = saved.get(0);
      saved.clear();
      duringALightExport(save);

      assertEquals(List.of(), LookDump.diff(expected, saved.get(0)));
      assertLook(box, DARK);
   }

   // the copy the Composer opens a viewer's dashboard with, and a bookmark's state
   @Test
   void whatIsKeptOfTheViewerDuringALightExportIsDark() throws Exception {
      addScript();
      IdentityID user = IdentityID.getIdentityIDFromKey(rvs.getUser().getName());
      Map<String, String> before = colors(vs);
      List<Map<String, String>> opened = new ArrayList<>();
      rvs.addBookmark("Before", VSBookmarkInfo.PRIVATE, user, false);

      duringALightExport(() -> {
         opened.add(colors(rvs.restoreViewsheet()));
         rvs.addBookmark("During", VSBookmarkInfo.PRIVATE, user, false);
      });

      assertEquals(List.of(), LookDump.diff(before, opened.get(0)));
      Map<String, String> expected = colors(rvs.getOriginalBookmark("Before"));
      assertEquals(List.of(), LookDump.diff(expected, colors(rvs.getOriginalBookmark("During"))));
      assertTrue(rvs.gotoBookmark("During", user, null));
      LookDump.forgetDrawn(box);
      assertLook(box, DARK);
   }

   // it makes a runtime axis for each field, whose colours no drawing writes again
   private void addScript() throws Exception {
      VSAssemblyInfo info = (VSAssemblyInfo) vs.getAssembly(CHART).getInfo();
      info.setScript("var x = 1;");
      info.setScriptEnabled(true);
      box.resetAll(new ChangedAssemblyList());
      LookDump.forgetDrawn(box);
      assertLook(box, DARK);
   }

   // all colours, and the marks
   private static Map<String, String> colors(Viewsheet sheet) {
      Map<String, String> colors = LookDump.of(sheet);
      // setFlag only says that CSS was looked up, which a drawing does
      colors.keySet().removeIf(path -> path.endsWith(".setFlag") ||
         !path.toLowerCase().contains("color") && !path.toLowerCase().contains("ground") &&
         !path.endsWith(".vizMark"));
      assertFalse(colors.isEmpty());
      return colors;
   }

   // what is only in the viewer's sandbox: variables of scripts, parameters, edits of a form table
   @Test
   void aLightExportHasTheStateOfTheViewer() throws Exception {
      addText("Marker", "text = marker + ' ' + parameter.region");
      addText("Qualified", "text = '' + viewsheet['Marker'].text");
      ((TableVSAssemblyInfo) vs.getAssembly(TABLE).getInfo()).setFormValue(true);
      box.getScope().putMember("marker", "kept");
      box.getVariableTable().put("region", "East");
      box.resetAll(new ChangedAssemblyList());
      // the light export runs the scripts again, in its own scope
      ((TextVSAssembly) vs.getAssembly("Marker")).setTextValue("unset");
      FormTableLens form = box.getFormTableLens(TABLE);
      assertNotNull(form, "premise");
      form.setObject(1, 0, "EDITED");
      LookDump.forgetDrawn(box);

      Capture designed = export(box, null, false);
      Capture light = export(box, null, true);

      assertTrue(designed.texts.contains("kept East"), "premise: " + designed.texts);
      assertTrue(designed.values.contains("EDITED"), "premise: " + designed.values);
      assertEquals(designed.texts, light.texts);
      assertEquals(designed.values, light.values);
      assertEquals("EDITED", box.getFormTableLens(TABLE).getObject(1, 0));
      assertEquals("kept", box.getScope().getMember("marker"));
   }

   // annotations are placed through the runtime viewsheet, which must read the export's sheet for it
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void annotationsArePlacedOnTheLightCopy(boolean bookmark) throws Exception {
      AnnotationVSAssembly note = new AnnotationVSAssembly(vs, "Note1");
      AnnotationVSAssemblyInfo info = (AnnotationVSAssemblyInfo) note.getVSAssemblyInfo();
      info.setType(AnnotationVSAssemblyInfo.ASSEMBLY);
      info.setLine("Line1");
      info.setVisible(false);
      vs.addAssembly(note);
      AnnotationLineVSAssembly line = new AnnotationLineVSAssembly(vs, "Line1");
      line.getVSAssemblyInfo().setVisible(false);
      vs.addAssembly(line);
      ((BaseAnnotationVSAssemblyInfo) vs.getAssembly(TABLE).getInfo()).addAnnotation("Note1");
      ViewsheetSandbox own = !bookmark ? box : new ViewsheetSandbox(
         vs.clone(), Viewsheet.SHEET_RUNTIME_MODE, rvs.getUser(), false, rvs.getEntry());

      try {
         Capture designed = export(own, rvs, false);
         Capture light = export(own, rvs, true);

         assertEquals(List.of("Note1 with a visible line"), designed.notes, "premise");
         assertEquals(designed.notes, light.notes);
         assertFalse(info.isVisible(), "the viewer's");
         assertSame(vs, rvs.getViewsheet());
         assertSame(box, rvs.getViewsheetSandbox().orElseThrow());
      }
      finally {
         if(bookmark) {
            own.dispose();
         }
      }
   }

   // an embedded sheet copies its host's parameters and follows them until it sets one itself. An
   // export runs the host's onLoad, whose new value goes into the parameters that the viewer uses
   @ParameterizedTest
   @CsvSource({ "email,false", "email,true", "dialog,false", "dialog,true" })
   void embeddedSheetsFollowTheHostAfterAnExport(String kind, boolean light) throws Exception {
      Viewsheet child = (Viewsheet) vs.getAssembly(CHILD);
      Viewsheet inner = vs.clone();
      inner.removeAssembly(CHILD);
      embed(child, inner, "Inner");
      Viewsheet plain = new Viewsheet();
      embed(vs, plain, "Plain");
      List<Viewsheet> embedded = List.of(child, inner, plain);

      for(Viewsheet sheet : embedded) {
         addText(sheet, "Shown", "text = parameter.region + ' ' + parameter.own");
         sheet.getViewsheetInfo().setScriptEnabled(true);
         sheet.getViewsheetInfo().setOnInit("parameter.own = 'mine'");
      }

      hostScript("var choice = 'A';", "parameter.region = choice; parameter.own = choice;");
      assertNotNull(box.getSandbox(CHILD + ".Inner").getAssetQuerySandbox());
      assertNull(box.getSandbox("Plain").getAssetQuerySandbox(), "premise: keeps its own table");
      choose("B");
      refresh();
      assertEquals(Collections.nCopies(3, "B mine"), shown(embedded), "premise");

      choose("C");
      exportCurrentView(kind, light);
      assertEquals("C", box.getVariableTable().get("region"), "premise: shared with the export");

      for(Viewsheet sheet : embedded) {
         VariableTable vars = box.getSandbox(sheet.getAbsoluteName()).getVariableTable();
         assertEquals("C", vars.get("region"), sheet.getAbsoluteName());
         assertEquals("mine", vars.get("own"), sheet.getAbsoluteName());
      }

      refresh();
      assertEquals(Collections.nCopies(3, "C mine"), shown(embedded));

      for(String value : new String[] { "D", "E" }) {
         choose(value);
         refresh();
         assertEquals(Collections.nCopies(3, value + " mine"), shown(embedded));
      }
   }

   // after it the viewer's onLoad finds the parameter as it should be, and drops nothing itself
   @ParameterizedTest
   @CsvSource({ "email,false", "email,true", "dialog,false", "dialog,true" })
   void theViewersDataFollowsAParameterThatAnExportChanged(String kind, boolean light)
      throws Exception
   {
      Viewsheet child = (Viewsheet) vs.getAssembly(CHILD);
      List<String> types = types(box, TABLE);
      assertTrue(types.size() > 1, "premise: " + types);
      String first = types.get(0);
      String second = types.get(1);

      for(Viewsheet sheet : new Viewsheet[] { vs, child }) {
         ((TableVSAssembly) sheet.getAssembly(TABLE)).setPreConditionList(typeIs("region"));
         ((ChartVSAssembly) sheet.getAssembly(CHART)).setPreConditionList(typeIs("region"));
      }

      hostScript("var choice = '" + first + "';", "parameter.region = choice;");
      refresh();

      for(String prefix : new String[] { "", CHILD + "." }) {
         assertEquals(List.of(first), types(box, prefix + TABLE), "premise");
         assertEquals(first, chartType(prefix + CHART), "premise");
      }

      choose(second);
      Capture capture = exportCurrentView(kind, light);

      assertEquals(2, capture.charts);
      // a change of another assembly, which only runs onLoad and resets what depends on it
      box.processChange("Marker", VSAssembly.VIEW_CHANGED, new ChangedAssemblyList());

      for(String prefix : new String[] { "", CHILD + "." }) {
         assertEquals(List.of(second), types(box, prefix + TABLE), prefix + TABLE);
         assertEquals(second, chartType(prefix + CHART), prefix + CHART);
      }
   }

   // the rows a user edited were those of the old parameter, a refresh that changes it drops them too
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void formEditsOfAnOldParameterAreDropped(boolean light) throws Exception {
      ((TableVSAssemblyInfo) vs.getAssembly(TABLE).getInfo()).setFormValue(true);
      hostScript("var choice = 'A';", "parameter.region = choice;");
      box.getFormTableLens(TABLE).setObject(1, 0, "EDITED");

      export(box, null, light);
      assertEquals("EDITED", box.getFormTableLens(TABLE).getObject(1, 0), "nothing changed");

      choose("B");
      export(box, null, light);
      assertNotEquals("EDITED", box.getFormTableLens(TABLE).getObject(1, 0));
   }

   /**
    * The footer of a chart has the light ink, unless the author gave the chart a background that
    * decides. The fixture's data is embedded, so its time is a dash; ChartReadTimeTest has real ones.
    */
   @ParameterizedTest
   @CsvSource({ "'',true,false", "#202020,true,true", "#ffffff,false,false" })
   void footersAreLight(String background, boolean designedDark, boolean lightDark)
      throws Exception
   {
      for(Viewsheet sheet : new Viewsheet[] { vs, (Viewsheet) vs.getAssembly(CHILD) }) {
         ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) sheet.getAssembly(CHART).getInfo();
         RichTitle footer = FooterFixtures.updated();
         TextRun author = new TextRun("a", "AUTHOR");
         author.setForeground(AUTHOR);
         FooterFixtures.add(footer, 0, 0, author);
         info.setFooter(footer);

         if(!background.isEmpty()) {
            info.getFormat().getUserDefinedFormat().setBackgroundValue(
               String.valueOf(Integer.decode(background)));
         }
      }

      LookDump.forgetDrawn(box);
      Map<String, ResolvedRichTitle> viewer = viewerFooters();

      Capture designed = export(box, rvs, false);
      Capture light = export(box, rvs, true);

      assertEquals(Set.of(CHART, CHILD + "." + CHART), light.footers.keySet());

      for(String name : light.footers.keySet()) {
         ResolvedRichTitle drawn = light.footers.get(name);
         ResolvedRichTitle expected = designed.footers.get(name);
         assertEquals("Source: BillingAUTHOR|Updated \u2014", FooterFixtures.drawn(drawn), name);
         assertEquals(FooterFixtures.drawn(expected), FooterFixtures.drawn(drawn), name);
         assertEquals(expected.getLaneHeight(), drawn.getLaneHeight(), name);
         assertEquals(designed.footerBands.get(name), light.footerBands.get(name), name);
         assertTrue(light.footerBands.get(name) > 0, name);
         assertEquals(Set.of(Tone.MUTED.ink(designedDark),
                             AUTHOR.resolve(RunColor.Role.INK, designedDark)),
                      inks(expected), "premise: " + name);
         assertEquals(Set.of(Tone.MUTED.ink(lightDark),
                             AUTHOR.resolve(RunColor.Role.INK, lightDark)), inks(drawn), name);
      }

      assertEquals(viewer, viewerFooters());
      LookDump.forgetDrawn(box);
      assertEquals(viewer, viewerFooters(), "drawn again");
   }

   private Map<String, ResolvedRichTitle> viewerFooters() throws Exception {
      Map<String, ResolvedRichTitle> footers = new HashMap<>();

      for(String name : new String[] { CHART, CHILD + "." + CHART }) {
         assertNotNull(box.getVGraphPair(name, true, null).getEGraph());
         ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) vs.getAssembly(name).getInfo();
         Dimension size = info.getPixelSize();
         footers.put(name, info.resolveFooter(size.width, size.height, false, true));
         assertNotNull(footers.get(name), name);
      }

      return footers;
   }

   private static Set<Color> inks(ResolvedRichTitle title) {
      Set<Color> inks = new HashSet<>();
      title.getCells().forEach(cell -> cell.getLines().forEach(
         line -> line.getRuns().forEach(run -> inks.add(run.getAwtColor()))));
      return inks;
   }

   // a real var is kept by the script engine, not by the scope that is copied. An email as designed
   // isn't here: it has the text as the viewer's last refresh left it
   @ParameterizedTest
   @CsvSource({ "email,true", "dialog,false", "dialog,true" })
   void variablesOfOnInitAndOnLoadAreInTheFile(String kind, boolean light) throws Exception {
      addText(vs, "Reader", "text = state + ' ' + loaded + ' ' + twice(runs)");
      hostScript("var state = 'init'; var runs = 0; function twice(n) { return 2 * n; }",
                 "var loaded = 'from ' + state; runs++;");
      refresh();
      int runs = ((Number) box.getScope().execute("runs", "Marker")).intValue();
      box.getScope().execute("state = 'clicked'", "Marker");

      Capture capture = exportCurrentView(kind, light);

      String text = "clicked from clicked " + 2 * (runs + 1);
      assertTrue(capture.texts.contains(text), () -> text + " in " + capture.texts);
      assertEquals(runs + 1, ((Number) box.getScope().execute("runs", "Marker")).intValue());
   }

   // the scheduled task reads the recipients from its own sandbox after the export
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void recipientsSetByAnExportReachTheTask(boolean light) throws Exception {
      hostScript("var runs = 0;", "runs++; Marker.scheduleAction(true, 'run' + runs + '@test');");
      int runs = ((Number) box.getScope().execute("runs", "Marker")).intValue();
      assertEquals("run" + runs + "@test", box.getScheduleInfo().getEmails(), "premise");

      export(box, null, light);

      assertEquals("run" + (runs + 1) + "@test", box.getScheduleInfo().getEmails());
      assertTrue(box.isScheduleAction());
   }

   private void hostScript(String init, String load) throws Exception {
      addText(vs, "Marker", null);
      vs.getViewsheetInfo().setScriptEnabled(true);
      vs.getViewsheetInfo().setOnInit(init);
      vs.getViewsheetInfo().setOnLoad(load);
      box.resetAll(new ChangedAssemblyList());
   }

   private void choose(String value) throws Exception {
      box.getScope().execute("choice = '" + value + "'", "Marker");
   }

   // the refresh of the product
   private void refresh() throws Exception {
      CommandDispatcher.withDummyDispatcher(rvs.getUser(), dispatcher -> {
         ChangedAssemblyList clist = lifecycle.createList(false, dispatcher, rvs, null);
         lifecycle.refreshViewsheet(rvs, rvs.getID(), null, dispatcher, false, true, true, clist);
         return null;
      });
   }

   private Capture exportCurrentView(String kind, boolean light) {
      Capture capture = new Capture();
      capture.setLightExport(light);

      if("email".equals(kind)) {
         email(capture, light);
      }
      else {
         ReflectionTestUtils.invokeMethod(
            new ExportControllerService(mock(ViewsheetService.class),
                                        mock(CoreLifecycleService.class),
                                        mock(BinaryTransferService.class)),
            "writeViewsheetExport", rvs, capture, rvs.getUser(), true, false, true, new String[0],
            false, false);
      }

      assertEquals(Set.of((light ? LIGHT : DARK).label), capture.chartLabels, "premise");
      return capture;
   }

   private void embed(Viewsheet host, Viewsheet sheet, String name) {
      sheet.setEntry(rvs.getEntry());
      sheet.getVSAssemblyInfo().setName(name);
      host.addAssembly(sheet);
   }

   private static List<String> shown(List<Viewsheet> sheets) {
      return sheets.stream().map(sheet ->
         ((TextVSAssemblyInfo) sheet.getAssembly("Shown").getInfo()).getText()).toList();
   }

   private static ConditionList typeIs(String variable) {
      AssetCondition condition = new AssetCondition("string");
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(new UserVariable(variable));
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "type")), condition, 0));
      return list;
   }

   private static List<String> types(ViewsheetSandbox box, String table) throws Exception {
      VSTableLens lens = box.getVSTableLens(table, false);
      Set<String> types = new LinkedHashSet<>();
      int column = -1;

      for(int c = 0; c < lens.getColCount(); c++) {
         if("type".equals(lens.getObject(0, c))) {
            column = c;
         }
      }

      for(int r = 1; lens.moreRows(r); r++) {
         types.add(String.valueOf(lens.getObject(r, column)));
      }

      return List.copyOf(types);
   }

   private String chartType(String chart) throws Exception {
      DataSet data = box.getVGraphPair(chart, true, null).getData();
      assertEquals(1, data.getRowCount(), chart);
      return String.valueOf(data.getData("type", 0));
   }

   private void addText(String name, String script) {
      addText(vs, name, script);
   }

   private static void addText(Viewsheet vs, String name, String script) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.setTextValue("unset");
      text.getVSAssemblyInfo().setScript(script);
      text.getVSAssemblyInfo().setScriptEnabled(true);
      vs.addAssembly(text);
   }

   private void duringALightExport(Step step) throws Exception {
      boolean[] done = new boolean[1];
      Capture light = new Capture();
      light.onDraw = () -> {
         if(!done[0]) {
            assertSame(vs, rvs.getViewsheet(), "the viewer never gets the light copy");
            assertSame(vs, box.getViewsheet());
            done[0] = true;
            step.run();
         }
      };
      light.setLightExport(true);
      light.setRuntimeViewsheet(rvs);
      light.export(box, "View", 0, null);
      assertTrue(done[0]);
   }

   private VSBindingService bindingService() throws Exception {
      Constructor<?> constructor = VSBindingService.class.getConstructors()[0];
      Object[] args = Arrays.stream(constructor.getParameterTypes())
         .map(type -> type == ViewsheetService.class ? viewsheetService :
            type == List.class ? List.of() : mock(type)).toArray();
      return (VSBindingService) constructor.newInstance(args);
   }

   // a refresh that already has the sandbox lock opens its sheet before the export is any further
   @Test
   void aSheetOpenedWhileABookmarkExportStartsStays() throws Exception {
      IdentityID user = IdentityID.getIdentityIDFromKey(rvs.getUser().getName());
      rvs.addBookmark("Mine", VSBookmarkInfo.PRIVATE, user, false);
      assertTrue(rvs.gotoBookmark("Mine", user, null));
      Viewsheet old = rvs.getViewsheet();
      ViewsheetSandbox own = new ViewsheetSandbox(
         old.clone(), Viewsheet.SHEET_RUNTIME_MODE, rvs.getUser(), false, rvs.getEntry());
      BreakableLock lock = BreakableLock.install(box);
      Capture designed = new Capture();
      designed.setRuntimeViewsheet(rvs);
      Queue<Throwable> errors = new ConcurrentLinkedQueue<>();
      Thread export =
         thread("test-export-85033", errors, () -> designed.export(own, "Mine", 1, null));

      try {
         box.lockWrite();

         try {
            export.start();
            waitFor(() -> lock.isWaitingFor(export, Thread.currentThread()) || !export.isAlive());
            assertNotSame(old, rvs.getViewsheet(), "premise: the copy is shown");
            Viewsheet shown = rvs.getViewsheet();
            rvs.resetRuntime();
            assertNotSame(shown, rvs.getViewsheet(), "premise: the refresh opened the bookmark again");
         }
         finally {
            box.unlockWrite();
         }

         Viewsheet opened = rvs.getViewsheet();
         export.join(TimeUnit.SECONDS.toMillis(60));

         assertEquals(List.of(), List.copyOf(errors));
         assertNotSame(old, opened);
         assertSame(opened, rvs.getViewsheet());
         assertSame(opened, box.getViewsheet());
         assertEquals(DARK.label, labelColor(box.getVGraphPair(CHART, true, null)));
      }
      finally {
         lock.broken = true;
         export.join(TimeUnit.SECONDS.toMillis(30));
         own.dispose();
      }
   }

   // another sheet that goes live during the export, such as a bookmark's, stays
   @Test
   void aSheetSetDuringAnExportStays() throws Exception {
      Viewsheet other = vs.clone();
      Capture light = new Capture();
      light.onTable = () -> rvs.setViewsheet(other);
      light.setLightExport(true);
      light.setRuntimeViewsheet(rvs);
      light.export(box, "View", 0, null);

      assertSame(other, rvs.getViewsheet());
      assertSame(other, box.getViewsheet());
      assertEquals(Set.of(LIGHT.label), light.chartLabels, "drawn after it");
      assertEquals(Set.of(LIGHT.cell), light.cells);
      assertLook(box, DARK);
   }

   /**
    * A refresh of a dashboard that embeds one, with a bookmark open, opens the bookmark again and
    * stores a checkpoint while it holds the sandbox lock. An export that held the monitor of the
    * runtime viewsheet and needed the sandbox lock waited for it forever, and it for the export.
    */
   @ParameterizedTest
   @CsvSource({ "email,false", "email,true", "bookmark,false", "bookmark,true" })
   void aRefreshDuringAnExportEnds(String kind, boolean light) throws Exception {
      IdentityID user = IdentityID.getIdentityIDFromKey(rvs.getUser().getName());
      rvs.addBookmark("Mine", VSBookmarkInfo.PRIVATE, user, false);
      assertTrue(rvs.gotoBookmark("Mine", user, null));
      // its script makes the drawing of the current view take the sandbox lock
      VSAssemblyInfo scripted =
         (VSAssemblyInfo) rvs.getViewsheet().getAssembly(CHART).getInfo();
      scripted.setScript("var x = 1;");
      scripted.setScriptEnabled(true);
      BreakableLock lock = BreakableLock.install(box);

      CountDownLatch drawing = new CountDownLatch(1);
      CountDownLatch proceed = new CountDownLatch(1);
      Capture capture = new Capture();
      capture.setLightExport(light);
      capture.onTable = () -> {
         drawing.countDown();
         assertTrue(proceed.await(90, TimeUnit.SECONDS));
      };
      Queue<Throwable> errors = new ConcurrentLinkedQueue<>();
      Thread export = thread("test-export-85033", errors, () -> {
         if("email".equals(kind)) {
            email(capture, light);
         }
         else {
            exportBookmark(capture, "Mine");
         }
      });
      // as VSRefreshService and CoreLifecycleService do it
      Thread refresh = thread("test-refresh-85033", errors, () -> {
         box.lockWrite();

         try {
            rvs.resetRuntime();
         }
         finally {
            box.unlockWrite();
         }
      });
      boolean stuck;

      try {
         export.start();
         assertTrue(drawing.await(60, TimeUnit.SECONDS), () -> "no table is drawn: " + errors);
         refresh.start();
         // to its end, or until it waits for the export
         waitFor(() -> !refresh.isAlive() || isBlockedBy(refresh, export));
         proceed.countDown();
         waitFor(() -> !refresh.isAlive() && !export.isAlive() ||
            isBlockedBy(refresh, export) && lock.isWaitingFor(export, refresh));
         stuck = refresh.isAlive() || export.isAlive();
      }
      finally {
         // ends a deadlock, so that a failure doesn't hang the JVM
         proceed.countDown();
         lock.broken = true;
         export.join(TimeUnit.SECONDS.toMillis(30));
         refresh.join(TimeUnit.SECONDS.toMillis(30));
      }

      assertFalse(stuck, "the refresh and the export wait for each other");
      assertEquals(List.of(), List.copyOf(errors));
      assertTrue(capture.charts > 0);
      assertNotSame(vs, rvs.getViewsheet(), "the refresh opened the bookmark again");
      assertSame(rvs.getViewsheet(), box.getViewsheet());
      assertEquals(hostMarks(vs), hostMarks(rvs.getViewsheet()));
      assertEquals("Mine", rvs.getOpenedBookmark().getName());
      assertEquals(DARK.label, labelColor(box.getVGraphPair(CHART, true, null)));
      assertEquals(DARK.cell, box.getVSTableLens(TABLE, false).getForeground(1, 0));

      // the refresh put another sheet into the viewer's sandbox, not into what the export draws
      assertEquals(Set.of((light ? LIGHT : DARK).label), capture.chartLabels);
      assertEquals(Set.of((light ? LIGHT : DARK).cell), capture.cells);
   }

   private Thread thread(String name, Queue<Throwable> errors, Step step) {
      Thread thread = new Thread(() -> {
         ThreadContext.setContextPrincipal(rvs.getUser());

         try {
            step.run();
         }
         catch(Throwable ex) {
            errors.add(ex);
         }
      }, name);
      thread.setDaemon(true);
      return thread;
   }

   private void email(Capture capture, boolean light) {
      try(MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(capture);
         ReflectionTestUtils.invokeMethod(
            new VSEmailService(FileSystemService.getInstance()), "exportViewsheet", rvs,
            rvs.getUser(), FileFormatInfo.EXPORT_TYPE_PDF, new String[0],
            new ByteArrayOutputStream(), null, true, false, false, true, null, false, light);
      }
   }

   private void exportBookmark(Capture capture, String bookmark) {
      ExportControllerService service = new ExportControllerService(
         mock(ViewsheetService.class), mock(CoreLifecycleService.class),
         mock(BinaryTransferService.class));
      ReflectionTestUtils.invokeMethod(
         service, "writeViewsheetExport", rvs, capture, rvs.getUser(), true, false, false,
         new String[] { bookmark }, false, false);
   }

   private static boolean isBlockedBy(Thread thread, Thread owner) {
      ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(thread.threadId());
      return info != null && info.getThreadState() == Thread.State.BLOCKED &&
         info.getLockOwnerId() == owner.threadId();
   }

   private static void waitFor(BooleanSupplier condition) {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);

      while(!condition.getAsBoolean() && System.nanoTime() < end) {
         Thread.onSpinWait();
      }
   }

   private static Map<String, String> marks(Viewsheet sheet) {
      Map<String, String> marks = LookDump.of(sheet);
      marks.keySet().removeIf(path -> !path.endsWith(".vizMark"));
      assertTrue(marks.containsValue(VizMark.MODERN_DARK.toString()));
      return marks;
   }

   // the embedded sheet is not stored, so undo and a refresh bring it back without its content
   private static Map<String, String> hostMarks(Viewsheet sheet) {
      Map<String, String> marks = marks(sheet);
      marks.keySet().removeIf(path -> path.startsWith("/" + CHILD + "/"));
      return marks;
   }

   // A5: the charts of a sheet take the colours of a field from a frame that the sheet keeps
   @Test
   void chartsSharingColoursAreLightAndTheViewersStayDark() throws Exception {
      ChartVSAssembly second = ((ChartVSAssembly) vs.getAssembly(CHART)).clone();
      second.getVSAssemblyInfo().setName("Chart2");
      vs.addAssembly(second);

      for(String name : new String[] { CHART, "Chart2" }) {
         VSChartDimensionRef dim =
            new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
         dim.setGroupColumnValue("type");
         CategoricalColorFrame frame = new CategoricalColorFrame();
         frame.setDefaultColors(palette(DARK));
         frame.setShareColors(true);
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(dim);
         color.setVisualFrame(frame);
         ((ChartVSAssembly) vs.getAssembly(name)).getVSChartInfo().setColorField(color);
      }

      box.resetAll(new ChangedAssemblyList());
      LookDump.forgetDrawn(box);
      List<Color> before = palette(CHART);
      assertEquals(before, palette("Chart2"));
      assertTrue(List.of(palette(DARK)).containsAll(before), "premise: " + before);
      assertFalse(vs.getSharedFrames().isEmpty(), "premise: the viewer's charts share a frame");

      Capture light = new Capture();
      List<List<Color>> drawn = new ArrayList<>();
      light.onDraw = () -> {
         drawn.add(palette(light.box, CHART));
         drawn.add(palette(light.box, "Chart2"));
      };
      light.setLightExport(true);
      light.export(box, "View", 0, null);

      assertFalse(drawn.isEmpty());

      for(List<Color> colors : drawn) {
         assertEquals(before.size(), colors.size());
         assertTrue(List.of(palette(LIGHT)).containsAll(colors), "light: " + colors);
         assertEquals(drawn.get(0), colors, "both charts");
      }

      assertEquals(before, palette(CHART));
      assertEquals(before, palette("Chart2"));
   }

   private List<Color> palette(String chart) throws Exception {
      return palette(box, chart);
   }

   private static List<Color> palette(ViewsheetSandbox box, String chart) throws Exception {
      CategoricalColorFrame frame = (CategoricalColorFrame)
         box.getVGraphPair(chart, true, null).getEGraph().getElement(0).getColorFrame();
      return Arrays.stream(frame.getScale().getValues()).map(frame::getColor).toList();
   }

   private static Color[] palette(Look look) {
      return VSChartPaletteDefaults.activePalette(
         VizContext.of(look == DARK ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT));
   }

   // running a script makes a runtime axis for each field, from the axis the viewer has drawn dark
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aChartWithAScriptIsLight(boolean bookmark) throws Exception {
      IdentityID user = IdentityID.getIdentityIDFromKey(rvs.getUser().getName());
      rvs.addBookmark("Mine", VSBookmarkInfo.PRIVATE, user, false);
      addScript();
      Capture light = new Capture();
      light.setLightExport(true);

      if(bookmark) {
         exportBookmark(light, "Mine");
      }
      else {
         light.export(box, "View", 0, null);
      }

      assertEquals(Set.of(LIGHT.label), light.chartLabels);
      assertEquals(Set.of(LIGHT.cell), light.cells);
      assertLook(box, DARK);
   }

   // the viewer asks for the table and is held at the sandbox lock, where it has its assembly
   // already, until the export has put its copy in place
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aRequestThatStartedBeforeALightExportDoesNotDarkenIt(boolean withRvs) throws Exception {
      LookDump.forgetDrawn(box);
      BreakableLock lock = BreakableLock.install(box);
      CountDownLatch inside = new CountDownLatch(1);
      CountDownLatch swapped = new CountDownLatch(1);
      CountDownLatch built = new CountDownLatch(1);
      Queue<Throwable> errors = new ConcurrentLinkedQueue<>();
      Thread viewer = thread("test-viewer-85033", errors, () -> {
         box.getVSTableLens(TABLE, false);
         built.countDown();
      });
      lock.beforeRead = () -> {
         if(Thread.currentThread() == viewer && inside.getCount() > 0) {
            inside.countDown();
            assertTrue(swapped.await(60, TimeUnit.SECONDS));
         }
      };
      viewer.setDaemon(true);
      viewer.start();
      assertTrue(inside.await(60, TimeUnit.SECONDS), () -> "not held: " + errors);
      Capture light = new Capture() {
         @Override
         public void prepareSheet(Viewsheet vsheet, String sheet, ViewsheetSandbox box)
            throws Exception
         {
            swapped.countDown();
            assertTrue(built.await(60, TimeUnit.SECONDS));
            super.prepareSheet(vsheet, sheet, box);
         }
      };
      light.setLightExport(true);
      light.setRuntimeViewsheet(withRvs ? rvs : null);
      light.export(box, "View", 0, null);

      assertEquals(List.of(), List.copyOf(errors));
      assertEquals(Set.of(LIGHT.cell), light.cells);
      assertEquals(Set.of(LIGHT.label), light.chartLabels);
      assertLook(box, DARK);
   }

   // N2
   @Test
   void onlyPdfCanBeLight() {
      List<VSExporter> others = List.of(
         new CSVVSExporter(), new HTMLVSExporter(new ByteArrayOutputStream()),
         new SVGVSExporter(new ByteArrayOutputStream()),
         new PNGVSExporter(new ByteArrayOutputStream()),
         AbstractVSExporter.getVSExporter(FileFormatInfo.EXPORT_TYPE_EXCEL,
            PortalThemesManager.getColorTheme(), new ByteArrayOutputStream(), false, null),
         AbstractVSExporter.getVSExporter(FileFormatInfo.EXPORT_TYPE_POWERPOINT,
            PortalThemesManager.getColorTheme(), new ByteArrayOutputStream(), false, null));

      for(VSExporter exporter : others) {
         exporter.setLightExport(true);
         assertFalse(((AbstractVSExporter) exporter).isLightExport(), exporter.getClass().getSimpleName());
      }

      Capture pdf = new Capture();
      assertFalse(pdf.isLightExport(), "as designed unless asked");
      pdf.setLightExport(true);
      assertTrue(pdf.isLightExport());
   }

   private Object run(Capture capture) throws Exception {
      ThreadContext.setContextPrincipal(rvs.getUser());
      capture.export(box, "View", 0, null);
      return null;
   }

   private Capture export(ViewsheetSandbox box, RuntimeViewsheet rvs, boolean light)
      throws Exception
   {
      Capture capture = new Capture();
      capture.setLightExport(light);
      capture.setRuntimeViewsheet(rvs);
      capture.export(box, "View", 0, null);
      assertEquals(2, capture.charts, "the host's and the embedded chart");
      assertEquals(2, capture.tables);
      return capture;
   }

   private static void assertLook(ViewsheetSandbox box, Look look) throws Exception {
      Viewsheet vs = box.getViewsheet();

      for(Viewsheet sheet : new Viewsheet[] { vs, (Viewsheet) vs.getAssembly(CHILD) }) {
         assertEquals(look.page, sheet.getVSAssemblyInfo().getFormat().getBackground(), "page");
      }

      for(String prefix : new String[] { "", CHILD + "." }) {
         assertEquals(look.label, labelColor(box.getVGraphPair(prefix + CHART, true, null)),
                      prefix + CHART);
         assertEquals(look.cell, box.getVSTableLens(prefix + TABLE, false).getForeground(1, 0),
                      prefix + TABLE);
      }
   }

   private static Color labelColor(VGraphPair pair) {
      return labelColor(pair.getEGraph().getCoordinate());
   }

   private static Color labelColor(Coordinate coordinate) {
      return coordinate.getScales()[0].getAxisSpec().getTextSpec().getColor();
   }

   private Color runtimeAxisColor() {
      return ((ChartVSAssembly) vs.getAssembly(CHART)).getVSChartInfo().getRTAxisDescriptor()
         .getAxisLabelTextFormat().getDefaultFormat().getColor();
   }

   private static void addChart(Viewsheet sheet) {
      ChartVSAssembly chart = new ChartVSAssembly(sheet, CHART);
      chart.setSourceInfo(
         (SourceInfo) ((TableVSAssembly) sheet.getAssembly(TABLE)).getSourceInfo().clone());
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef dim =
         new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "type")));
      dim.setGroupColumnValue("type");
      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      sheet.addAssembly(chart);
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService lifecycle;
   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private Viewsheet vs;

   private static final String TABLE = "TableView1";
   private static final String CHART = "Chart1";
   private static final String CHILD = "Child";
   private static final RunColor AUTHOR = RunColor.parse("#19766d");
   private static final Look DARK = new Look(VizMark.MODERN_DARK,
      new Color(Integer.decode(VSObjectChromeDefaults.darkForegroundValue())));
   private static final Look LIGHT = new Look(VizMark.MODERN_LIGHT, Color.BLACK);

   private record Look(Color page, Color label, Color cell) {
      private Look(VizMark mark, Color cell) {
         this(VSObjectChromeDefaults.pageBackground(VizContext.of(mark)),
              VSChartChromeDefaults.labelColor(VizContext.of(mark)), cell);
      }
   }

   /** The sandbox lock, with waits that the test can end. */
   private static final class BreakableLock extends ReentrantReadWriteLock {
      private static BreakableLock install(ViewsheetSandbox box) {
         BreakableLock lock = new BreakableLock();
         Object sandboxLock = ReflectionTestUtils.getField(box, "thisLock");
         ReflectionTestUtils.setField(sandboxLock, "thisLock", lock);
         return lock;
      }

      private boolean isWaitingFor(Thread waiting, Thread owner) {
         return getOwner() == owner && this.waiting.contains(waiting);
      }

      private void acquire(Lock lock) {
         try {
            beforeRead.run();
         }
         catch(Exception ex) {
            throw new IllegalStateException(ex);
         }

         waiting.add(Thread.currentThread());

         try {
            while(!lock.tryLock(20, TimeUnit.MILLISECONDS)) {
               if(broken) {
                  throw new IllegalStateException("gave up waiting for the sandbox lock");
               }
            }
         }
         catch(InterruptedException ex) {
            throw new IllegalStateException(ex);
         }
         finally {
            waiting.remove(Thread.currentThread());
         }
      }

      @Override
      public WriteLock writeLock() {
         return write;
      }

      @Override
      public ReadLock readLock() {
         return read;
      }

      private final Set<Thread> waiting = ConcurrentHashMap.newKeySet();
      private volatile boolean broken;
      private volatile Step beforeRead = () -> {};
      private final WriteLock write = new WriteLock(this) {
         @Override
         public void lock() {
            acquire(this);
         }
      };
      private final ReadLock read = new ReadLock(this) {
         @Override
         public void lock() {
            acquire(this);
         }
      };
   }

   private interface Step {
      void run() throws Exception;
   }

   /** The real PDF export up to the drawing. */
   private static class Capture extends PDFVSExporter {
      private Capture() {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
      }

      @Override
      protected void writeChart(ChartVSAssembly assembly, VGraph graph, DataSet data,
                                boolean imgOnly)
      {
         charts++;
         chartLabels.add(labelColor(graph.getCoordinate()));

         try {
            onDraw.run();
            // the pair the export reads outside of the drawing
            cachedLabels.add(
               labelColor(box.getVGraphPair(assembly.getAbsoluteName(), true, null)));
         }
         catch(Exception ex) {
            throw new IllegalStateException(ex);
         }

         if(failure != null) {
            throw failure;
         }
      }

      @Override
      protected void writeTable(TableVSAssembly assembly, VSTableLens lens) {
         tables++;
         cells.add(lens.getForeground(1, 0));
         values.add(String.valueOf(lens.getObject(1, 0)));

         try {
            onTable.run();
         }
         catch(Exception ex) {
            throw new IllegalStateException(ex);
         }
      }

      @Override
      public void write() {
      }

      @Override
      protected void writeAnnotation(AnnotationVSAssembly assembly) {
         String line = ((AnnotationVSAssemblyInfo) assembly.getInfo()).getLine();
         notes.add(assembly.getName() + " with " +
            (((VSAssemblyInfo) viewsheet.getAssembly(line).getInfo()).isVisible() ?
               "a visible line" : "a hidden line"));
      }

      @Override
      protected void writeText(VSAssembly assembly, String txt) {
         texts.add(txt);
      }

      @Override
      protected void drawFooter(ChartVSAssemblyInfo info, TextVSAssembly box,
                                ResolvedRichTitle footer, String alt)
      {
         footers.put(info.getAbsoluteName(), footer);
         Dimension size = info.getPixelSize();
         footerBands.put(info.getAbsoluteName(),
                         info.getFooterBand(size.width, size.height, false));
      }

      private final Set<Color> chartLabels = new HashSet<>();
      private final Set<Color> cachedLabels = new HashSet<>();
      private final Set<Color> cells = new HashSet<>();
      private final List<String> texts = new ArrayList<>();
      private final List<String> notes = new ArrayList<>();
      private final List<String> values = new ArrayList<>();
      private final Map<String, ResolvedRichTitle> footers = new HashMap<>();
      private final Map<String, Integer> footerBands = new HashMap<>();
      private int charts;
      private int tables;
      private Step onDraw = () -> {};
      private Step onTable = () -> {};
      private RuntimeException failure;
   }
}
