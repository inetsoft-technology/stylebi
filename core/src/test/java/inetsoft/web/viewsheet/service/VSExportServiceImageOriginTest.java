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
package inetsoft.web.viewsheet.service;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.vslayout.LayoutInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Point;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85607: the export service hands the origin of an exported PNG to the response, but only
 * when one state is exported, since the images of several states are stacked.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSExportServiceImageOriginTest {
   @Test
   void currentViewPngReportsItsOrigin() throws Exception {
      assertEquals(ORIGIN, export(FileFormatInfo.EXPORT_TYPE_PNG, png(), true));
   }

   @Test
   void singleBookmarkPngReportsItsOrigin() throws Exception {
      assertEquals(ORIGIN, export(FileFormatInfo.EXPORT_TYPE_PNG, png(), false, "b1"));
   }

   @Test
   void stackedPngReportsNoOrigin() throws Exception {
      assertNull(export(FileFormatInfo.EXPORT_TYPE_PNG, png(), true, "b1"));
      assertNull(export(FileFormatInfo.EXPORT_TYPE_PNG, png(), false, "b1", "b2"));
   }

   @Test
   void anotherFormatReportsNoOrigin() throws Exception {
      assertNull(export(FileFormatInfo.EXPORT_TYPE_CSV, mock(CSVVSExporter.class), true));
   }

   private static PNGVSExporter png() {
      PNGVSExporter exporter = mock(PNGVSExporter.class);
      when(exporter.getImageOrigin()).thenReturn(new Point(ORIGIN));
      return exporter;
   }

   /** Runs the in-memory export with the given exporter and returns the response's origin. */
   private static Point export(int format, AbstractVSExporter exporter, boolean current,
                               String... bookmarks)
      throws Exception
   {
      ViewsheetSandbox rbox = mock(ViewsheetSandbox.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet viewsheet = viewsheet();
      when(viewsheet.getRuntimeEntry()).thenReturn(mock(AssetEntry.class));
      when(rvs.getID()).thenReturn("rvs-85607");
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(rbox));
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getEntry()).thenReturn(mock(AssetEntry.class));
      when(rvs.getOriginalBookmark(anyString(), any())).thenAnswer(inv -> viewsheet());
      Principal principal = mock(Principal.class);
      when(principal.getName()).thenReturn("admin" + IdentityID.KEY_DELIMITER + "host-org");

      List<VSBookmarkInfo> infos = new ArrayList<>();

      for(String bookmark : bookmarks) {
         VSBookmarkInfo info = mock(VSBookmarkInfo.class);
         when(info.getName()).thenReturn(bookmark);
         infos.add(info);
      }

      VSExportService service = new VSExportService(
         null, mock(CoreLifecycleService.class), null, null, null, null);
      Method method = VSExportService.class.getDeclaredMethod(
         "doExportViewsheet", RuntimeViewsheet.class, int.class, boolean.class, boolean.class,
         boolean.class, boolean.class, boolean.class, String[].class, boolean.class,
         boolean.class, CSVConfig.class, boolean.class, ExportResponse.class, Principal.class);
      method.setAccessible(true);
      ExportResponse response = new ExportResponse(new ByteArrayOutputStream());

      try(MockedStatic<AbstractVSExporter> factory =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS);
          MockedStatic<VSUtil> vsUtil = mockStatic(VSUtil.class, CALLS_REAL_METHODS);
          MockedConstruction<ViewsheetSandbox> boxes = mockConstruction(
             ViewsheetSandbox.class,
             (box, context) -> when(box.getScope()).thenReturn(mock(ViewsheetScope.class))))
      {
         factory.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(exporter);
         vsUtil.when(() -> VSUtil.getBookmarks(nullable(String.class), any(IdentityID.class)))
            .thenReturn(infos.toArray(new VSBookmarkInfo[0]));
         method.invoke(service, rvs, format, true, false, current, false, false, bookmarks,
                       false, false, null, false, response, principal);
      }

      // a null origin must not just mean that nothing was exported
      verify(exporter).write();
      verify(exporter, times(current ? 1 : 0)).export(any(), anyString(), any());
      verify(exporter, times(bookmarks.length)).export(any(), anyString(), anyInt(), any());
      return response.getImageOrigin();
   }

   private static Viewsheet viewsheet() {
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getVSAssemblyInfo()).thenReturn(mock(VSAssemblyInfo.class));
      when(vs.getLayoutInfo()).thenReturn(mock(LayoutInfo.class));
      when(vs.getAssemblies()).thenReturn(new Assembly[0]);
      when(vs.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);
      when(vs.clone()).thenReturn(vs);
      return vs;
   }

   private static final Point ORIGIN = new Point(16, -8);
}
