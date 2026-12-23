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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.service.VSEmailService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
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

/**
 * Feature #85033: the light PDF of a saved dark dashboard is the same from the Export dialog, the
 * Email dialog and a scheduled email, and it equals the PDF of its twin, which was created and
 * saved in a light organization. The dashboards are read from the repository, so marks and
 * formats come from the stored XML. Each caller exports one bookmark, as a schedule has no
 * current view.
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

   private static RuntimeViewsheet bookmarked(RuntimeViewsheetExtension sheet) throws Exception {
      RuntimeViewsheet rvs = sheet.getRuntimeViewsheet();
      rvs.addBookmark(BOOKMARK, VSBookmarkInfo.PRIVATE,
                      IdentityID.getIdentityIDFromKey(rvs.getUser().getName()), false);
      return rvs;
   }

   private static OpenViewsheetEvent open(String name) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^lightexport/" + name + "^host-org");
      event.setViewer(true);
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

   private static final String BOOKMARK = "State";
   private static final VizContext DARK = VizContext.of(VizMark.MODERN_DARK);
   private static final Color DARK_PAGE = VSObjectChromeDefaults.pageBackground(DARK);
   private static final Color DARK_LABEL = VSChartChromeDefaults.labelColor(DARK);
   private static final Pattern FILL = Pattern.compile("([\\d.]+) ([\\d.]+) ([\\d.]+) rg\\b");
   private static final Pattern STREAM =
      Pattern.compile("stream\r?\n(.*?)\r?\n?endstream", Pattern.DOTALL);
}
