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
package inetsoft.web.wiz.worksheet;

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.uql.asset.sync.RenameDependencyInfo;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.worksheet.WorksheetAgentController.SaveRequest;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83314: save_worksheet wrote no Modification History row, while the Composer UI's worksheet
 * save does. One test per row of the record table.
 */
@WizAgentTestSupport
class WorksheetSaveAudit83314Test {
   private Audit audit;
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<inetsoft.mv.MVManager> mvStatic;
   private MockedStatic<DependencyTransformer> depStatic;
   private inetsoft.mv.MVManager mvManager;
   private WorksheetService ws;
   private WorksheetAgentController ctrl;
   private Principal agent;
   private AssetEntry session;

   @BeforeEach
   void setUp() throws Exception {
      audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);
      mvManager = mock(inetsoft.mv.MVManager.class);
      when(mvManager.findSheets(any(), anyBoolean())).thenReturn(new String[0]);
      mvStatic = mockStatic(inetsoft.mv.MVManager.class);
      mvStatic.when(inetsoft.mv.MVManager::getManager).thenReturn(mvManager);
      depStatic = mockStatic(DependencyTransformer.class);
      depStatic.when(() -> DependencyTransformer.createRenameInfo(any(RuntimeWorksheet.class)))
         .thenReturn(new RenameDependencyInfo());
      agent = TestPrincipals.user("alice", "host-org");
      ws = mock(WorksheetService.class);
      when(ws.getRuntimeSheets(any())).thenReturn(new RuntimeSheet[0]);
      session = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                               "Orders WS", null);
      ctrl = controllerFor(session);
   }

   @AfterEach
   void tearDown() {
      depStatic.close();
      mvStatic.close();
      auditStatic.close();
   }

   private WorksheetAgentController controllerFor(AssetEntry entry) throws Exception {
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getEntry()).thenReturn(entry);
      when(rws.getWorksheet()).thenReturn(new Worksheet());
      when(rws.getCurrent()).thenReturn(1);
      WorksheetEditService edit = mock(WorksheetEditService.class);
      when(edit.resolveWithSession(eq("TOK"), eq(agent)))
         .thenReturn(new WorksheetEditService.ResolvedSession(rws, "rt-ws"));
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);
      return new WorksheetAgentController(feature, mock(SheetJoinService.class),
         mock(SheetSessionService.class), mock(WorksheetReadService.class), edit, ws,
         mock(WorksheetPreviewService.class), mock(SheetAgentBroadcastService.class),
         mock(inetsoft.uql.XRepository.class), mock(AssetRepository.class),
         mock(inetsoft.web.wiz.service.MetadataApiService.class),
         mock(inetsoft.web.portal.controller.database.QueryManagerService.class),
         mock(inetsoft.web.composer.ws.LayoutGraphService.class),
         mock(inetsoft.web.portal.controller.database.DataSourceService.class),
         mock(SecurityEngine.class), mock(RenameTransformHandler.class),
         mock(inetsoft.web.wiz.viewsheet.SheetOpenService.class),
         mock(inetsoft.report.composition.execution.AssetDataCache.class),
         mock(inetsoft.web.composer.ws.dialog.AssemblyConditionDialogServiceProxy.class),
         mock(inetsoft.web.composer.ws.dialog.ShowPlanServiceProxy.class),
         mock(inetsoft.web.wiz.service.RawDataService.class));
   }

   private ActionRecord onlyRecord() {
      ArgumentCaptor<ActionRecord> cap = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit, times(1)).auditAction(cap.capture(), same(agent));
      return cap.getValue();
   }

   private void assertRecord(ActionRecord r, String action, String status, String name) {
      assertEquals(action, r.getActionName());
      assertEquals(status, r.getActionStatus());
      assertEquals("Data Worksheet/" + name, r.getObjectName());
      assertEquals("worksheet", r.getObjectType());
      // the UI builds its record from SUtil.getUserName(principal); compare through the same
      // constructor so any identity normalisation ActionRecord applies is shared
      assertEquals(new ActionRecord(inetsoft.sree.internal.SUtil.getUserName(agent), null, null,
                                    null, null, null, null).getUserName(), r.getUserName());
   }

   private void assertNoRecord() {
      verify(audit, never()).auditAction(any(), any());
   }

   @Test
   void inPlaceSaveWritesEditSuccess() throws Exception {
      ctrl.save("TOK", new SaveRequest(null, null), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_EDIT,
                   ActionRecord.ACTION_STATUS_SUCCESS, "Orders WS");
   }

   @Test
   void ownEntryNameConfirmedWritesEdit() throws Exception {
      when(ws.isDuplicatedEntry(any(), any())).thenReturn(true);
      ctrl.save("TOK", new SaveRequest("Orders WS", null, true), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_EDIT,
                   ActionRecord.ACTION_STATUS_SUCCESS, "Orders WS");
   }

   @Test
   void firstSaveOutOfTemporaryScopeWritesCreate() throws Exception {
      ctrl = controllerFor(new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.WORKSHEET, "__TEMPORARY__/ws-1", null));
      ctrl.save("TOK", new SaveRequest("agent_ws_1", null), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_CREATE,
                   ActionRecord.ACTION_STATUS_SUCCESS, "agent_ws_1");
   }

   @Test
   void firstSaveOverwritingConfirmedWritesCreate() throws Exception {
      ctrl = controllerFor(new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.WORKSHEET, "__TEMPORARY__/ws-1", null));
      when(ws.isDuplicatedEntry(any(), any())).thenReturn(true);
      ctrl.save("TOK", new SaveRequest("agent_ws_1", null, true), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_CREATE,
                   ActionRecord.ACTION_STATUS_SUCCESS, "agent_ws_1");
   }

   @Test
   void saveAsWritesCreateOnTheNewName() throws Exception {
      ctrl.save("TOK", new SaveRequest("Orders WS Copy", null), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_CREATE,
                   ActionRecord.ACTION_STATUS_SUCCESS, "Orders WS Copy");
   }

   @Test
   void saveAsOverwritingConfirmedWritesCreate() throws Exception {
      when(ws.isDuplicatedEntry(any(), any())).thenReturn(true);
      ctrl.save("TOK", new SaveRequest("Other WS", null, true), agent);
      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_CREATE,
                   ActionRecord.ACTION_STATUS_SUCCESS, "Other WS");
   }

   @Test
   void unconfirmedDuplicateNameWritesNothing() throws Exception {
      when(ws.isDuplicatedEntry(any(), any())).thenReturn(true);
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest("Other WS", null), agent));
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest("Orders WS", null), agent));
      assertNoRecord();
   }

   @Test
   void mvConfirmPromptWritesNothing() throws Exception {
      when(mvManager.findSheets(any(AssetEntry.class), eq(false)))
         .thenReturn(new String[]{ "Sales Dash" });
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest(null, null), agent));
      assertNoRecord();
   }

   @Test
   void preValidationRefusalsWriteNothing() throws Exception {
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest("a/", null), agent));
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest("a^b", null), agent));
      when(ws.needRenameDep("rt-ws")).thenReturn(true);
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest(null, null), agent));
      ctrl = controllerFor(new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.WORKSHEET, "__TEMPORARY__/ws-1", null));
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest(null, null), agent));
      assertNoRecord();
   }

   @Test
   void permissionDenialOnSaveAsWritesCreateFailure() throws Exception {
      try(MockedStatic<WizUtil> wiz = mockStatic(WizUtil.class, CALLS_REAL_METHODS)) {
         wiz.when(() -> WizUtil.requireSaveWritePermission(any(), any(), any(), any()))
            .thenThrow(new PairingException("no write permission"));
         assertThrows(PairingException.class,
                      () -> ctrl.save("TOK", new SaveRequest("Orders WS Copy", null), agent));
      }

      ActionRecord r = onlyRecord();
      assertRecord(r, ActionRecord.ACTION_NAME_CREATE, ActionRecord.ACTION_STATUS_FAILURE,
                   "Orders WS Copy");
      assertTrue(r.getActionError().contains("no write permission"), r.getActionError());
   }

   @Test
   void permissionDenialInPlaceWritesEditFailure() throws Exception {
      try(MockedStatic<WizUtil> wiz = mockStatic(WizUtil.class, CALLS_REAL_METHODS)) {
         wiz.when(() -> WizUtil.requireSaveWritePermission(any(), any(), any(), any()))
            .thenThrow(new PairingException("no write permission"));
         assertThrows(PairingException.class,
                      () -> ctrl.save("TOK", new SaveRequest(null, null), agent));
      }

      assertRecord(onlyRecord(), ActionRecord.ACTION_NAME_EDIT,
                   ActionRecord.ACTION_STATUS_FAILURE, "Orders WS");
   }

   @Test
   void saveExceptionWritesFailureWithMessage() throws Exception {
      doThrow(new RuntimeException("disk full")).when(ws)
         .setWorksheet(any(), any(), any(), anyBoolean(), anyBoolean());
      assertThrows(PairingException.class,
                   () -> ctrl.save("TOK", new SaveRequest(null, null), agent));

      ActionRecord r = onlyRecord();
      assertRecord(r, ActionRecord.ACTION_NAME_EDIT, ActionRecord.ACTION_STATUS_FAILURE,
                   "Orders WS");
      assertEquals("disk full", r.getActionError());
   }

   @Test
   void auditFailureNeverBreaksTheSave() throws Exception {
      doThrow(new RuntimeException("audit down")).when(audit).auditAction(any(), any());
      assertEquals(Boolean.TRUE,
                   ctrl.save("TOK", new SaveRequest(null, null), agent).get("ok"));
   }
}
