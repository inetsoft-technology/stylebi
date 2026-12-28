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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.Margin;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import inetsoft.util.XPortalHelper;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the light PDF of a saved dark dashboard is the same from the Export dialog, the
 * Email dialog and a scheduled email, and it equals the PDF of its twin, which was created and
 * saved in a light organization. The dashboards are read from the repository, so marks and
 * formats come from the stored XML. Each caller exports one bookmark, as a schedule has no
 * current view.
 *
 * <p>Feature #85586: Print and the Composer's print layout preview, which export the current view,
 * equal the light PDF without asking for it, and leave the open sheet and its other exports dark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/report/io/viewsheet/pdf/LightExportCallersTest.zip")
@Tag("slow")
@Tag("integration")
class LightExportCallersTest {
   @ParameterizedTest
   @EnumSource(Caller.class)
   void theLightFileEqualsTheOneOfTheLightTwin(Caller caller) throws Exception {
      String expected = content(Caller.EXPORT_DIALOG.export(bookmarked(light), false));
      RuntimeViewsheet rvs = bookmarked(dark);
      String designed = content(caller.export(rvs, false));
      assertTrue(fills(designed).contains(DARK_PAGE), "premise: the dashboard is dark");

      assertSameContent(expected, content(caller.export(rvs, true)));
      assertSameContent(designed, content(caller.export(rvs, false)));
   }

   // E2, legacy, embeds MID, light, which has a dark table and embeds DK, dark
   @ParameterizedTest
   @EnumSource(Caller.class)
   void darkContentTwoSheetsDownIsLight(Caller caller) throws Exception {
      RuntimeViewsheet rvs = bookmarked(nested);
      String designed = content(caller.export(rvs, false));
      assertTrue(fills(designed).contains(DARK_LABEL), "premise: dark content is embedded");

      String exported = content(caller.export(rvs, true));
      assertFalse(fills(exported).contains(DARK_LABEL), "dark ink is left");
      assertSameContent(designed, content(caller.export(rvs, false)));
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aPrintEqualsTheLightExport(boolean layout) throws Exception {
      RuntimeViewsheet rvs = dark.getRuntimeViewsheet();

      if(layout) {
         addPrintLayout(rvs.getViewsheet(), VizMark.MODERN_DARK);
      }

      String designed = export(rvs, false);
      // a print layout doesn't paint the default dark page
      assertTrue(fills(designed).contains(layout ? DARK_LABEL : DARK_PAGE), "premise: dark");
      assertEquals(layout, designed.contains(HEADER), "premise: the print layout is used");
      String expected = export(rvs, true);

      String printed = print(rvs, true);

      assertDarkIsGone(printed);
      assertSameContent(expected, printed);
      assertSameContent(designed, export(rvs, false));
      assertSameContent(printed, print(rvs, true));
   }

   @Test
   void aPrintOfDarkContentTwoSheetsDownIsLight() throws Exception {
      RuntimeViewsheet rvs = nested.getRuntimeViewsheet();
      String designed = export(rvs, false);
      assertTrue(fills(designed).contains(DARK_LABEL), "premise: dark content is embedded");
      String expected = export(rvs, true);

      String printed = print(rvs, true);

      assertDarkIsGone(printed);
      assertSameContent(expected, printed);
      assertSameContent(designed, export(rvs, false));
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aPrintOfALightDashboardIsAsDesigned(boolean layout) throws Exception {
      RuntimeViewsheet rvs = light.getRuntimeViewsheet();

      if(layout) {
         addPrintLayout(rvs.getViewsheet(), VizMark.MODERN_LIGHT);
      }

      String designed = export(rvs, false);
      assertEquals(layout, designed.contains(HEADER), "premise: the print layout is used");

      assertSameContent(designed, print(rvs, true));
   }

   // the sheet is being edited, so the preview draws in a runtime sandbox of its own
   @Test
   void aPreviewInTheComposerIsLightAndLeavesTheSheetDark() throws Exception {
      RuntimeViewsheet rvs = previewed();
      String designed = export(rvs, false);
      assertTrue(fills(designed).contains(DARK_LABEL), "premise: dark");
      Viewsheet sheet = rvs.getViewsheet();
      Map<String, String> before = look(sheet);

      String preview = print(rvs, false);

      assertTrue(preview.contains(HEADER), "premise: the print layout is used");
      assertDarkIsGone(preview);
      assertSame(sheet, rvs.getViewsheet());
      assertSame(sheet, rvs.getViewsheetSandbox().orElseThrow().getViewsheet());
      assertEquals(List.of(), LookDump.diff(before, look(sheet)));
      assertSameContent(designed, export(rvs, false));
      assertSameContent(preview, print(rvs, false));
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aFailedPreviewLeavesTheSheetDark(boolean whileWriting) throws Exception {
      RuntimeViewsheet rvs = previewed();
      String designed = export(rvs, false);
      Viewsheet sheet = rvs.getViewsheet();
      Map<String, String> before = look(sheet);
      IOException failure = new IOException("disk full");
      List<Boolean> lights = new ArrayList<>();

      try(MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> new PDFVSExporter(
               libManagerProvider, cluster, fileSystemService, dataSpace, inv.getArgument(2))
            {
               @Override
               public void export(ViewsheetSandbox box, String name, XPortalHelper helper)
                  throws Exception
               {
                  super.export(box, name, helper);
                  lights.add(isLightExport());

                  if(!whileWriting) {
                     throw failure;
                  }
               }

               @Override
               public void write() throws IOException {
                  super.write();
                  throw failure;
               }
            });

         assertSame(failure, assertThrows(IOException.class, () -> print(rvs, false)));
      }

      assertEquals(List.of(true), lights, "premise: it was drawn light");
      assertSame(sheet, rvs.getViewsheet());
      assertSame(sheet, rvs.getViewsheetSandbox().orElseThrow().getViewsheet());
      assertEquals(List.of(), LookDump.diff(before, look(sheet)));
      assertSameContent(designed, export(rvs, false));
   }

   private static Map<String, String> look(Viewsheet sheet) {
      Map<String, String> look = LookDump.of(sheet);
      // the refresh of every export gives a selection list a new swap file, and a preview copies
      // the dark border to or from the values of a selection, as designed too. A light border stays
      look.keySet().removeIf(path -> path.endsWith(".prefix"));
      look.values().removeIf(DARK_BORDER::equals);
      return look;
   }

   private RuntimeViewsheet previewed() {
      RuntimeViewsheet rvs = design.getRuntimeViewsheet();
      assertEquals(AbstractSheet.SHEET_DESIGN_MODE,
                   rvs.getViewsheetSandbox().orElseThrow().getMode(), "premise: being edited");
      addPrintLayout(rvs.getViewsheet(), VizMark.MODERN_DARK);
      return rvs;
   }

   /** What Print (match) and the print layout preview request. */
   private String print(RuntimeViewsheet rvs, boolean match) throws Exception {
      return request(rvs, match, true, false);
   }

   /** What the export dialog requests for a PDF of the current view. */
   private String export(RuntimeViewsheet rvs, boolean light) throws Exception {
      return request(rvs, true, false, light);
   }

   private String request(RuntimeViewsheet rvs, boolean match, boolean print, boolean light)
      throws Exception
   {
      BinaryTransferService transfers = new BinaryTransferService(fileSystemService);
      ExportControllerService.ViewsheetExportResult result =
         new ExportControllerService(viewsheetService, coreLifecycleService, transfers)
            .exportViewsheet(rvs.getID(), FileFormatInfo.EXPORT_TYPE_PDF, null, false, match,
                             false, true, print, false, new String[0], false, false, light, null,
                             rvs.getUser());

      try(InputStream in = transfers.getInputStream(result.getData())) {
         return content(in.readAllBytes());
      }
   }

   private static void addPrintLayout(Viewsheet vs, VizMark mark) {
      TextVSAssembly header = new TextVSAssembly(vs, "Header");
      header.getVSAssemblyInfo().setVizMark(mark);
      header.initDefaultFormat();
      header.setTextValue(HEADER);
      List<VSAssemblyLayout> items = new ArrayList<>();

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof Viewsheet)) {
            Point pos = assembly.getPixelOffset();
            items.add(new VSAssemblyLayout(
               assembly.getName(), new Point(pos.x / 2, pos.y / 2), assembly.getPixelSize()));
         }
      }

      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      page.setMargin(new Margin(1, 0.5, 0.5, 0.5));
      page.setHeaderFromEdge(0.25f);
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(page);
      layout.setHeaderLayouts(new ArrayList<>(List.of(new VSEditableAssemblyLayout(
         header.getVSAssemblyInfo(), "Header", new Point(), new Dimension(200, 20)))));
      layout.setVSAssemblyLayouts(items);
      vs.getLayoutInfo().setPrintLayout(layout);
   }

   private static void assertDarkIsGone(String content) {
      Set<Color> dark = fills(content);
      dark.retainAll(Set.of(DARK_PAGE, DARK_LABEL));
      assertEquals(Set.of(), dark);
   }

   private static RuntimeViewsheet bookmarked(RuntimeViewsheetExtension sheet) throws Exception {
      RuntimeViewsheet rvs = sheet.getRuntimeViewsheet();
      rvs.addBookmark(BOOKMARK, VSBookmarkInfo.PRIVATE,
                      IdentityID.getIdentityIDFromKey(rvs.getUser().getName()), false);
      return rvs;
   }

   private static OpenViewsheetEvent open(String name) {
      return open(name, true);
   }

   private static OpenViewsheetEvent open(String name, boolean viewer) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^lightexport/" + name + "^host-org");
      event.setViewer(viewer);
      return event;
   }

   private static VSExporter exporter(OutputStream out) {
      return AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_PDF, PortalThemesManager.getColorTheme(), out, false, null);
   }

   private static void invoke(Object target, String name, Class<?>[] types, Object... args)
      throws Exception
   {
      Method method = target.getClass().getDeclaredMethod(name, types);
      method.setAccessible(true);
      method.invoke(target, args);
   }

   enum Caller {
      EXPORT_DIALOG {
         @Override
         void export(RuntimeViewsheet rvs, boolean light, OutputStream out) throws Exception {
            VSExporter exporter = exporter(out);
            exporter.setLightExport(light);
            invoke(new ExportControllerService(null, null, null), "writeViewsheetExport",
                   new Class<?>[] { RuntimeViewsheet.class, VSExporter.class, Principal.class,
                                    boolean.class, boolean.class, boolean.class, String[].class,
                                    boolean.class, boolean.class },
                   rvs, exporter, rvs.getUser(), true, false, false,
                   new String[] { BOOKMARK }, false, false);
         }
      },
      EMAIL {
         @Override
         void export(RuntimeViewsheet rvs, boolean light, OutputStream out) throws Exception {
            invoke(new VSEmailService(null), "exportViewsheet",
                   new Class<?>[] { RuntimeViewsheet.class, Principal.class, int.class,
                                    String[].class, OutputStream.class,
                                    inetsoft.report.io.csv.CSVConfig.class, boolean.class,
                                    boolean.class, boolean.class, boolean.class, File.class,
                                    boolean.class, boolean.class },
                   rvs, rvs.getUser(), FileFormatInfo.EXPORT_TYPE_PDF,
                   new String[] { BOOKMARK }, out, null, true, false, false, false, null, false,
                   light);
         }
      },
      SCHEDULE {
         @Override
         void export(RuntimeViewsheet rvs, boolean light, OutputStream out) throws Exception {
            ViewsheetAction action = new ViewsheetAction();
            Field principal = ViewsheetAction.class.getDeclaredField("principal");
            principal.setAccessible(true);
            principal.set(action, rvs.getUser());
            VSBookmarkInfo info = rvs.getBookmarks(
               IdentityID.getIdentityIDFromKey(rvs.getUser().getName())).stream()
               .filter(bookmark -> BOOKMARK.equals(bookmark.getName())).findFirst().orElseThrow();
            VSExporter exporter = exporter(out);
            exporter.setMatchLayout(true);
            exporter.setLightExport(light);
            exporter.setAssetEntry(rvs.getEntry());
            exporter.setSandbox(rvs.getViewsheetSandbox().orElseThrow());
            VariableTable vars = rvs.getViewsheetSandbox().orElseThrow().getVariableTable();
            invoke(action, "exportBookmarksAndWrite",
                   new Class<?>[] { VSExporter.class, RuntimeViewsheet.class, VariableTable.class,
                                    VSBookmarkInfo[].class, List.class },
                   exporter, rvs, vars, new VSBookmarkInfo[] { info }, null);
         }
      };

      abstract void export(RuntimeViewsheet rvs, boolean light, OutputStream out) throws Exception;

      byte[] export(RuntimeViewsheet rvs, boolean light) throws Exception {
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         export(rvs, light, out);
         return out.toByteArray();
      }
   }

   /** The operators of every page and form, in the order they are written. */
   private static String content(byte[] pdf) {
      Matcher stream = STREAM.matcher(new String(pdf, StandardCharsets.ISO_8859_1));
      StringBuilder content = new StringBuilder();

      while(stream.find()) {
         byte[] data = stream.group(1).getBytes(StandardCharsets.ISO_8859_1);

         try(InputStream in = new InflaterInputStream(new ByteArrayInputStream(data))) {
            content.append(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
         }
         catch(IOException notDeflated) {
            content.append(new String(data, StandardCharsets.ISO_8859_1));
         }
      }

      return content.toString();
   }

   /** Names the first difference only, as a page is too long for a message. */
   private static void assertSameContent(String expected, String actual) {
      String[] first = expected.split("\n");
      String[] second = actual.split("\n");

      for(int i = 0; i < Math.max(first.length, second.length); i++) {
         String one = i < first.length ? first[i] : "(end)";
         String two = i < second.length ? second[i] : "(end)";
         assertEquals(one, two, "line " + i);
      }
   }

   /** The fill colours, which text is drawn with too. */
   private static Set<Color> fills(String content) {
      Set<Color> colors = new HashSet<>();
      Matcher fill = FILL.matcher(content);

      while(fill.find()) {
         colors.add(new Color(channel(fill.group(1)), channel(fill.group(2)),
                              channel(fill.group(3))));
      }

      return colors;
   }

   private static int channel(String value) {
      return (int) Math.round(Double.parseDouble(value) * 255);
   }

   @RegisterExtension
   RuntimeViewsheetExtension dark = new RuntimeViewsheetExtension(open("DK"));
   @RegisterExtension
   RuntimeViewsheetExtension light = new RuntimeViewsheetExtension(open("LT"));
   @RegisterExtension
   RuntimeViewsheetExtension nested = new RuntimeViewsheetExtension(open("E2"));

   @RegisterExtension
   RuntimeViewsheetExtension design = new RuntimeViewsheetExtension(open("DK", false));
   @Autowired
   ViewsheetService viewsheetService;
   @Autowired
   CoreLifecycleService coreLifecycleService;
   @Autowired
   FileSystemService fileSystemService;
   @Autowired
   LibManagerProvider libManagerProvider;
   @Autowired
   Cluster cluster;
   @Autowired
   DataSpace dataSpace;

   private static final String BOOKMARK = "State";
   private static final String HEADER = "HEADERTEXT";
   private static final VizContext DARK = VizContext.of(VizMark.MODERN_DARK);
   private static final Color DARK_PAGE = VSObjectChromeDefaults.pageBackground(DARK);
   private static final Color DARK_LABEL = VSChartChromeDefaults.labelColor(DARK);
   private static final String DARK_BORDER =
      Integer.toHexString(VSObjectChromeDefaults.objectBorderColor(DARK).getRGB());
   private static final Pattern FILL = Pattern.compile("([\\d.]+) ([\\d.]+) ([\\d.]+) rg\\b");
   private static final Pattern STREAM =
      Pattern.compile("stream\r?\n(.*?)\r?\n?endstream", Pattern.DOTALL);
}
