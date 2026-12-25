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
package inetsoft.web.wiz.script;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.log.LogLevel;
import inetsoft.web.viewsheet.service.ExportInProgressException;
import inetsoft.web.wiz.pairing.SheetAgentFeature;
import inetsoft.web.wiz.pairing.TestPrincipals;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.WizRenderHoldsExportException;
import inetsoft.web.wiz.viewsheet.ViewsheetAssemblyAgentController;
import inetsoft.web.wiz.viewsheet.ViewsheetSessionService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.security.Principal;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83364 (BUG-153): the plugin's export_viewsheet uses the agent export route, which rethrew
 * ExportInProgressException unchanged, so an export refused by an abandoned whole-viewsheet image
 * render still got the generic "retry after 2 s ... should succeed" text. It must name the render
 * on every export branch (whole-sheet service, single-table Excel, assembly image).
 *
 * <p>Lives in the script package because {@link InFlightViewsheetExport#await} is package-private.
 */
@Tag("core")
class AgentExportHolder83364Test {
   private static final Principal USER = TestPrincipals.user("alice", "host-org");

   private final ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
   private final ScriptImageService imageService = mock(ScriptImageService.class);
   private final inetsoft.web.viewsheet.service.VSExportService exportService =
      mock(inetsoft.web.viewsheet.service.VSExportService.class);
   private final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
   private final Viewsheet vs = mock(Viewsheet.class);
   private final HttpServletResponse response = mock(HttpServletResponse.class);
   private ViewsheetAssemblyAgentController controller;

   @BeforeEach
   void setUp() throws Exception {
      when(rvs.getID()).thenReturn("rt1");
      when(rvs.getViewsheet()).thenReturn(vs);
      when(sessions.resolve("tok", USER)).thenReturn(rvs);
      when(exportService.hasCsvExportableTable(any())).thenReturn(true);
      when(vs.getAssembly("Table1")).thenReturn(mock(TableVSAssembly.class));
      when(vs.getAssembly("Chart1")).thenReturn(mock(ChartVSAssembly.class));

      ExportInProgressException refused =
         new ExportInProgressException("Exporting Dashboard in progress", LogLevel.INFO, false);
      doThrow(refused).when(exportService).exportViewsheet(
         any(RuntimeViewsheet.class), anyInt(), anyBoolean(), anyBoolean(), anyBoolean(),
         anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(), anyBoolean(),
         any(), anyBoolean(), any(), any());
      when(imageService.exportTable(any(), any(), any(), any())).thenThrow(refused);
      when(imageService.getAssemblyImage(any(), any(), any(), any(), any())).thenThrow(refused);
      controller = controller();
   }

   @AfterEach
   void clear() {
      InFlightViewsheetExport.clear();
   }

   private ViewsheetAssemblyAgentController controller() throws Exception {
      Constructor<?> constructor = ViewsheetAssemblyAgentController.class.getConstructors()[0];
      Class<?>[] types = constructor.getParameterTypes();
      Object[] args = new Object[types.length];

      for(int i = 0; i < types.length; i++) {
         if(types[i] == ViewsheetSessionService.class) {
            args[i] = sessions;
         }
         else if(types[i] == ScriptImageService.class) {
            args[i] = imageService;
         }
         else if(types[i] == inetsoft.web.viewsheet.service.VSExportService.class) {
            args[i] = exportService;
         }
         else if(types[i] == SecurityEngine.class) {
            SecurityEngine sec = mock(SecurityEngine.class);
            when(sec.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
            args[i] = sec;
         }
         else {
            args[i] = mock(types[i]);
         }

         if(types[i] == SheetAgentFeature.class) {
            when(((SheetAgentFeature) args[i]).isEnabled()).thenReturn(true);
         }
      }

      return (ViewsheetAssemblyAgentController) constructor.newInstance(args);
   }

   /** Starts a render that outlives its caller's wait budget; returns the latch that ends it. */
   private CountDownLatch abandonedRender() {
      InFlightViewsheetExport.DIGEST = r -> "d";
      InFlightViewsheetExport.XML_DIGEST = r -> "x";
      CountDownLatch release = new CountDownLatch(1);

      assertThrows(RenderNotReadyException.class, () -> InFlightViewsheetExport.await(
         rvs, USER, () -> {
            release.await();
            return new byte[0];
         }, 200L, 1));
      return release;
   }

   private void export(String format, String target) throws Exception {
      controller.export("tok", format, target, null, null, null, null, null, null, USER, response);
   }

   private void assertNamesTheRender(String format, String target) {
      CountDownLatch release = abandonedRender();

      try {
         assertThrows(WizRenderHoldsExportException.class, () -> export(format, target));
      }
      finally {
         release.countDown();
      }
   }

   private void assertKeepsTheGenericException(String format, String target) {
      ExportInProgressException e =
         assertThrows(ExportInProgressException.class, () -> export(format, target));
      assertFalse(e instanceof WizRenderHoldsExportException);
   }

   @Test
   void wholeSheetCsvNamesTheAbandonedRender() {
      assertNamesTheRender("CSV", null);
   }

   @Test
   void singleTableExcelNamesTheAbandonedRender() {
      assertNamesTheRender("Excel", "Table1");
   }

   @Test
   void assemblyPngNamesTheAbandonedRender() {
      assertNamesTheRender("PNG", "Chart1");
   }

   @Test
   void withoutARenderInFlightTheGenericExceptionIsKept() {
      assertKeepsTheGenericException("CSV", null);
      assertKeepsTheGenericException("Excel", "Table1");
      assertKeepsTheGenericException("PNG", "Chart1");
   }

   @Test
   void aRenderOfAnotherViewsheetDoesNotChangeTheException() {
      InFlightViewsheetExport.DIGEST = r -> "d";
      InFlightViewsheetExport.XML_DIGEST = r -> "x";
      RuntimeViewsheet other = mock(RuntimeViewsheet.class);
      when(other.getID()).thenReturn("rt2");
      CountDownLatch release = new CountDownLatch(1);
      assertThrows(RenderNotReadyException.class, () -> InFlightViewsheetExport.await(
         other, USER, () -> {
            release.await();
            return new byte[0];
         }, 200L, 1));

      try {
         assertKeepsTheGenericException("CSV", null);
      }
      finally {
         release.countDown();
      }
   }
}
