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
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.log.LogLevel;
import inetsoft.web.composer.vs.controller.ExportControllerServiceProxy;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageServiceProxy;
import inetsoft.web.viewsheet.controller.dialog.ExportDialogServiceProxy;
import inetsoft.web.viewsheet.service.ExportInProgressException;
import inetsoft.web.wiz.controller.WizExportController;
import inetsoft.web.wiz.model.ExportViewsheetRequest;
import inetsoft.web.wiz.pairing.TestPrincipals;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.WizRenderHoldsExportException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83364 (BUG-153): a table CSV export refused while an abandoned whole-viewsheet image render
 * holds the runtime's export claim must say so, not claim a 2 s retry will succeed.
 */
@Tag("core")
class ExportHolder83364Test {
   private static final Principal USER = TestPrincipals.user("alice", "host-org");

   @AfterEach
   void clear() {
      InFlightViewsheetExport.clear();
   }

   private static RuntimeViewsheet rvs(String id) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn(id);
      return rvs;
   }

   /** Starts a render that outlives its caller's wait budget; returns the latch that ends it. */
   private static CountDownLatch abandonedRender(RuntimeViewsheet rvs) {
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

   private static WizExportController controllerRefusing() throws Exception {
      ExportControllerServiceProxy proxy = mock(ExportControllerServiceProxy.class);
      when(proxy.exportViewsheet(
         eq("rt1"), anyInt(), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
         anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(), anyBoolean(),
         any(CSVConfig.class), eq(USER)))
         .thenThrow(new ExportInProgressException("Exporting Dashboard in progress",
                                                  LogLevel.INFO, false));
      SecurityEngine sec = mock(SecurityEngine.class);
      when(sec.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      return new WizExportController(
         mock(ExportDialogServiceProxy.class), proxy, mock(AssemblyImageServiceProxy.class),
         mock(BinaryTransferService.class), sec);
   }

   private static ExportViewsheetRequest csvRequest() {
      ExportViewsheetRequest request = new ExportViewsheetRequest();
      request.setRuntimeId("rt1");
      request.setFormat(FileFormatInfo.EXPORT_TYPE_CSV);
      return request;
   }

   @Test
   void isRunningTracksTheAbandonedRender() {
      assertFalse(InFlightViewsheetExport.isRunning("rt1", USER));
      CountDownLatch release = abandonedRender(rvs("rt1"));

      try {
         assertTrue(InFlightViewsheetExport.isRunning("rt1", USER));
         assertFalse(InFlightViewsheetExport.isRunning("rt2", USER));
         assertFalse(InFlightViewsheetExport.isRunning(
            "rt1", TestPrincipals.user("bob", "host-org")));
      }
      finally {
         release.countDown();
      }
   }

   @Test
   void exportRefusedByAnAbandonedRenderNamesTheRender() throws Exception {
      CountDownLatch release = abandonedRender(rvs("rt1"));

      try {
         assertThrows(WizRenderHoldsExportException.class, () -> controllerRefusing()
            .exportViewsheet(csvRequest(), USER, mock(HttpServletResponse.class)));
      }
      finally {
         release.countDown();
      }
   }

   @Test
   void exportRefusedByAnotherHolderKeepsTheGenericException() throws Exception {
      ExportInProgressException e = assertThrows(ExportInProgressException.class,
         () -> controllerRefusing().exportViewsheet(
            csvRequest(), USER, mock(HttpServletResponse.class)));
      assertFalse(e instanceof WizRenderHoldsExportException);
   }
}
