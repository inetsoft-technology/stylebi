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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.vslayout.LayoutInfo;
import inetsoft.util.FileSystemService;
import inetsoft.web.wiz.pairing.TestPrincipals;
import inetsoft.web.wiz.pairing.WizAgentTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.ByteArrayOutputStream;
import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Whether a whole-viewsheet export writes the execution and Export History audit records is the
 * caller's intent: a requested export keeps them, an internal render that sets
 * {@link ExportResponse#setAuditExport(boolean)} to false leaves none.
 */
@WizAgentTestSupport
class VSExportServiceAuditTest {
   @Test
   void defaultExportKeepsBothAuditFlagsOn() throws Exception {
      VSExporter exporter = exportThroughService(new ExportResponse(new ByteArrayOutputStream()));

      verify(exporter).setLogExecution(true);
      verify(exporter).setLogExport(true);
   }

   @Test
   void internalRenderTurnsBothAuditFlagsOff() throws Exception {
      ExportResponse response = new ExportResponse(new ByteArrayOutputStream());
      response.setAuditExport(false);

      VSExporter exporter = exportThroughService(response);

      verify(exporter).setLogExecution(false);
      verify(exporter).setLogExport(false);
      verify(exporter, never()).setLogExecution(true);
      verify(exporter, never()).setLogExport(true);
   }

   @Test
   void auditExportDefaultsToTrue() {
      assertTrue(new ExportResponse(new ByteArrayOutputStream()).isAuditExport());
   }

   private VSExporter exportThroughService(ExportResponse response) throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      VSExportService service = new VSExportService(
         mock(ViewsheetService.class), mock(CoreLifecycleService.class),
         mock(ParameterService.class), security, mock(XSessionService.class),
         mock(FileSystemService.class));

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getLayoutInfo()).thenReturn(mock(LayoutInfo.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
      when(rvs.getID()).thenReturn("rt1");
      when(rvs.beginExport()).thenReturn(true);

      VSExporter exporter = mock(VSExporter.class);
      Principal principal = TestPrincipals.user("alice", "host-org");

      try(MockedStatic<AbstractVSExporter> factory = mockStatic(AbstractVSExporter.class)) {
         factory.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(exporter);

         try {
            service.exportViewsheet(
               rvs, FileFormatInfo.EXPORT_TYPE_PNG, true, false, true, false, false, null, false,
               response, principal);
         }
         catch(Exception ignored) {
            // the mocked viewsheet cannot be rendered; the flags are set before it is
         }
      }

      return exporter;
   }
}
