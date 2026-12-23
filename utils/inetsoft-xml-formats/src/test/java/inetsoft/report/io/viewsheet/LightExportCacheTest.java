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

import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DataSet;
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
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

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

   // a bookmark has its own sandbox, but its export also shows its sheet to the viewer's
   @Test
   void aLightBookmarkExportLeavesTheViewerDark() throws Exception {
      Map<String, String> before = LookDump.of(vs);
      ViewsheetSandbox bookmark = new ViewsheetSandbox(
         vs.clone(), Viewsheet.SHEET_RUNTIME_MODE, rvs.getUser(), false, rvs.getEntry());

      try {
         Capture light = new Capture();
         // a request of the viewer in the middle of it
         light.onDraw = () -> assertLook(box, LIGHT);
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

   // R-E: a bookmark starts from a copy of the live sheet, which is the light copy at that moment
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
            assertFalse(VizModernizeUtil.hasDarkContent(rvs.getViewsheet()), "premise");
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

         for(Future<Viewsheet> bookmark : bookmarks) {
            assertThrows(TimeoutException.class, () -> bookmark.get(1, TimeUnit.SECONDS));
         }

         proceed.countDown();
         export.get(60, TimeUnit.SECONDS);
         Map<String, String> live = marks(vs);

         for(Future<Viewsheet> bookmark : bookmarks) {
            assertEquals(live, marks(bookmark.get(60, TimeUnit.SECONDS)));
         }
      }
      finally {
         proceed.countDown();
         threads.shutdownNow();
         assertTrue(threads.awaitTermination(60, TimeUnit.SECONDS));
      }
   }

   private static Map<String, String> marks(Viewsheet sheet) {
      Map<String, String> marks = LookDump.of(sheet);
      marks.keySet().removeIf(path -> !path.endsWith(".vizMark"));
      assertTrue(marks.containsValue(VizMark.MODERN_DARK.toString()));
      return marks;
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

   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private Viewsheet vs;

   private static final String TABLE = "TableView1";
   private static final String CHART = "Chart1";
   private static final String CHILD = "Child";
   private static final Look DARK = new Look(VizMark.MODERN_DARK,
      new Color(Integer.decode(VSObjectChromeDefaults.darkForegroundValue())));
   private static final Look LIGHT = new Look(VizMark.MODERN_LIGHT, Color.BLACK);

   private record Look(Color page, Color label, Color cell) {
      private Look(VizMark mark, Color cell) {
         this(VSObjectChromeDefaults.pageBackground(VizContext.of(mark)),
              VSChartChromeDefaults.labelColor(VizContext.of(mark)), cell);
      }
   }

   private interface Step {
      void run() throws Exception;
   }

   /** The real PDF export up to the drawing. */
   private static final class Capture extends PDFVSExporter {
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
      }

      @Override
      protected void writeText(VSAssembly assembly, String txt) {
      }

      private final Set<Color> chartLabels = new HashSet<>();
      private final Set<Color> cachedLabels = new HashSet<>();
      private final Set<Color> cells = new HashSet<>();
      private int charts;
      private int tables;
      private Step onDraw = () -> {};
      private RuntimeException failure;
   }
}
