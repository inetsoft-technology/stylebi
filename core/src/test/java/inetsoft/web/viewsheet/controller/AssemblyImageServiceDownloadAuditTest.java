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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.util.Tool;
import inetsoft.util.audit.Audit;
import inetsoft.util.audit.ExportRecord;
import inetsoft.util.cachefs.BinaryTransfer;
import inetsoft.web.composer.vs.controller.ExportController;
import inetsoft.web.composer.vs.controller.ExportControllerServiceProxy;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.viewsheet.service.VSLifecycleService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85887: the table Export and chart Save Image As downloads are recorded in the export
 * history, while the internal renders that share their methods are not.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssemblyImageServiceDownloadAuditTest {
   private static final String RUNTIME_ID = "vs-1";
   private static final String DESCRIPTION = "Dashboard/Sales/Overview";

   private Principal principal;
   private AssemblyImageService service;
   private RuntimeViewsheet rvs;
   private Audit audit;
   private MockedStatic<Audit> auditStatic;
   private String tableFormat;

   @BeforeEach
   void setUp() throws Exception {
      tableFormat = SreeEnv.getProperty("table.export.format");
      SreeEnv.setProperty("table.export.format", "csv");

      principal = mock(Principal.class);
      when(principal.getName()).thenReturn(new IdentityID("alice", "host-org").convertToKey());

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "Sales/Overview", null);
      entry.setProperty("_description_", DESCRIPTION);

      // a bound table whose export renames the assembly to its source
      TableVSAssembly table = mock(TableVSAssembly.class);
      TableVSAssemblyInfo info = mock(TableVSAssemblyInfo.class);
      when(table.getSourceInfo()).thenReturn(new SourceInfo(SourceInfo.ASSET, null, "Query1"));
      when(table.getTableDataVSAssemblyInfo()).thenReturn(info);
      when(info.getColumnWidth2(anyInt(), any())).thenReturn(Double.NaN);

      Viewsheet viewsheet = mock(Viewsheet.class);
      when(viewsheet.getAssembly("Table1")).thenReturn(table);

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVSTableLens("Table1", false))
         .thenReturn(new VSTableLens(new DefaultTableLens(new Object[][] { { "State" }, { "NJ" } })));

      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getEntry()).thenReturn(entry);

      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(RUNTIME_ID, principal)).thenReturn(rvs);

      service = spy(new AssemblyImageService(viewsheetService, mock(BinaryTransferService.class)));

      audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);
   }

   @AfterEach
   void tearDown() {
      auditStatic.close();
      SreeEnv.setProperty("table.export.format", tableFormat);
   }

   @Test
   void tableDownloadIsRecordedUnderTheComponentName() throws Exception {
      assertNotNull(service.exportViewsheetTableForUser(RUNTIME_ID, "Table1", null, principal));

      assertRecord("csv", DESCRIPTION + " (Table1)");
   }

   @Test
   void unauditedTableExportWritesNoRecord() throws Exception {
      assertNotNull(service.exportViewsheetTable(RUNTIME_ID, "Table1", null, principal));

      verifyNoInteractions(audit);
   }

   @Test
   void tableExportWithNoResultWritesNoRecord() throws Exception {
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());

      assertNull(service.exportViewsheetTableForUser(RUNTIME_ID, "Table1", null, principal));

      verifyNoInteractions(audit);
   }

   @Test
   void chartImageDownloadIsRecordedInTheFormatProduced() throws Exception {
      renderImage(new AssemblyImageService.ImageRenderResult(
         false, mock(BinaryTransfer.class), 100, 100));

      service.downloadAssemblyImageForUser(RUNTIME_ID, "Chart1", 100, 100, 100, 100, true,
                                           principal);

      assertRecord("svg", DESCRIPTION + " (Chart1)");
   }

   @Test
   void unauditedImageRenderWritesNoRecord() throws Exception {
      renderImage(new AssemblyImageService.ImageRenderResult(
         true, mock(BinaryTransfer.class), 100, 100));

      service.downloadAssemblyImage(RUNTIME_ID, "Chart1", 100, 100, 100, 100, false, principal);

      verifyNoInteractions(audit);
   }

   @Test
   void imageThatIsNotReadyWritesNoRecord() throws Exception {
      renderImage(new AssemblyImageService.ImageRenderResult(1));

      service.downloadAssemblyImageForUser(RUNTIME_ID, "Chart1", 100, 100, 100, 100, false,
                                           principal);

      verifyNoInteractions(audit);
   }

   @Test
   void auditFailureDoesNotFailTheDownload() throws Exception {
      doThrow(new IllegalStateException("audit store down"))
         .when(audit).auditExport(any(), any());

      assertNotNull(service.exportViewsheetTableForUser(RUNTIME_ID, "Table1", null, principal));
   }

   @Test
   void saveImageAsEndpointUsesTheAuditedMethod() throws Exception {
      AssemblyImageServiceProxy proxy = mock(AssemblyImageServiceProxy.class);
      GetImageController controller = new GetImageController(
         mock(BinaryTransferService.class), mock(AssemblyImageService.class), proxy,
         mock(GetImageServiceProxy.class));

      controller.processDownloadAssemblyImage(
         RUNTIME_ID, "Chart1", 100, 100, false, principal, mock(HttpServletRequest.class),
         mock(HttpServletResponse.class));

      verify(proxy).downloadAssemblyImageForUser(
         Tool.byteDecode(RUNTIME_ID), "Chart1", 100, 100, 100, 100, false, principal);
   }

   @Test
   void tableExportEndpointUsesTheAuditedMethod() throws Exception {
      AssemblyImageServiceProxy proxy = mock(AssemblyImageServiceProxy.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION),
                                          eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);
      HttpServletRequest request = mock(HttpServletRequest.class);
      when(request.getSession()).thenReturn(mock(HttpSession.class));
      ExportController controller = new ExportController(
         mock(VSLifecycleService.class), mock(BinaryTransferService.class), proxy,
         mock(AssemblyImageService.class), mock(VSExportService.class),
         mock(ExportControllerServiceProxy.class), securityEngine);

      controller.exportViewsheetTable(
         RUNTIME_ID + "/Table1", request, mock(HttpServletResponse.class), principal);

      verify(proxy).exportViewsheetTableForUser(RUNTIME_ID, "Table1", null, principal);
   }

   private void renderImage(AssemblyImageService.ImageRenderResult result) throws Exception {
      doReturn(result).when(service).processGetAssemblyImage(
         eq(RUNTIME_ID), anyString(), anyDouble(), anyDouble(), anyDouble(), anyDouble(),
         isNull(), anyInt(), anyInt(), anyInt(), eq(principal), anyBoolean(), anyBoolean());
   }

   private void assertRecord(String exportType, String objectName) {
      ArgumentCaptor<ExportRecord> captor = ArgumentCaptor.forClass(ExportRecord.class);
      verify(audit).auditExport(captor.capture(), eq(principal));
      ExportRecord record = captor.getValue();

      assertEquals("alice", record.getUserName());
      assertEquals(objectName, record.getObjectName());
      assertEquals(ExportRecord.OBJECT_TYPE_VIEWSHEET, record.getObjectType());
      assertEquals(exportType, record.getExportType());
      assertTrue(record.isValid());
   }
}
