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
package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.composer.ws.LayoutGraphService;
import inetsoft.web.wiz.model.DeleteWorksheetTablesRequest;
import inetsoft.web.wiz.model.WorksheetTableRequest;
import inetsoft.web.wiz.pairing.TestPrincipals;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #83695: the Wiz worksheet writers (createTables, deleteTables, generateWs) wrote no
 * Modification History row, while the Composer worksheet save does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetWriteAudit83695Test {
   private Audit audit;
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<WizUtil> wizStatic;
   private ViewsheetService vs;
   private AssetRepository repo;
   private Principal user;

   @BeforeEach
   void setUp() {
      audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);
      wizStatic = mockStatic(WizUtil.class);
      vs = mock(ViewsheetService.class);
      repo = mock(AssetRepository.class);
      when(vs.getAssetRepository()).thenReturn(repo);
      user = TestPrincipals.user("alice", "host-org");
   }

   @AfterEach
   void tearDown() {
      auditStatic.close();
      wizStatic.close();
   }

   private ActionRecord onlyRecord() throws Exception {
      ArgumentCaptor<ActionRecord> cap = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit, times(1)).auditAction(cap.capture(), any());
      return cap.getValue();
   }

   private AssetEntry existingEntry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                            "Orders WS", null);
   }

   // ─── WsServiceHelper.persistWorksheet = create ────────────────────────────

   @Test
   void persistWorksheetRecordsCreate() throws Exception {
      AssetEntry entry = WsServiceHelper.persistWorksheet(vs, new Worksheet(), user);

      ActionRecord r = onlyRecord();
      assertEquals(ActionRecord.ACTION_NAME_CREATE, r.getActionName());
      assertEquals("worksheet", r.getObjectType());
      assertEquals(entry.getDescription(), r.getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
      assertTrue(r.getUserName().startsWith("alice"), r.getUserName());
   }

   @Test
   void persistWorksheetWriteFailureRecordsFailureAndRethrows() throws Exception {
      doThrow(new IllegalStateException("disk full"))
         .when(vs).setWorksheet(any(), any(), any(), anyBoolean(), anyBoolean());

      assertThrows(IllegalStateException.class,
                   () -> WsServiceHelper.persistWorksheet(vs, new Worksheet(), user));

      ActionRecord r = onlyRecord();
      assertEquals(ActionRecord.ACTION_NAME_CREATE, r.getActionName());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, r.getActionStatus());
      assertEquals("disk full", r.getActionError());
   }

   @Test
   void auditFailureDoesNotFailTheCreate() throws Exception {
      doThrow(new RuntimeException("audit down")).when(audit).auditAction(any(), any());

      AssetEntry entry = assertDoesNotThrow(
         () -> WsServiceHelper.persistWorksheet(vs, new Worksheet(), user));

      assertNotNull(entry);
      verify(vs).setWorksheet(any(), eq(entry), any(), eq(true), eq(true));
   }

   // ─── WsServiceHelper.saveWorksheet = edit ─────────────────────────────────

   @Test
   void saveWorksheetRecordsEdit() throws Exception {
      AssetEntry entry = existingEntry();

      WsServiceHelper.saveWorksheet(repo, entry, new Worksheet(), user);

      ActionRecord r = onlyRecord();
      assertEquals(ActionRecord.ACTION_NAME_EDIT, r.getActionName());
      assertEquals("worksheet", r.getObjectType());
      assertEquals(entry.getDescription(), r.getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
      verify(repo).setSheet(eq(entry), any(), eq(user), eq(true));
   }

   @Test
   void saveWorksheetWriteFailureRecordsFailureAndRethrows() throws Exception {
      doThrow(new IllegalStateException("denied"))
         .when(repo).setSheet(any(), any(), any(), anyBoolean());

      assertThrows(IllegalStateException.class,
                   () -> WsServiceHelper.saveWorksheet(repo, existingEntry(), new Worksheet(), user));

      ActionRecord r = onlyRecord();
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, r.getActionStatus());
      assertEquals("denied", r.getActionError());
   }

   @Test
   void auditFailureDoesNotFailTheEdit() throws Exception {
      doThrow(new RuntimeException("audit down")).when(audit).auditAction(any(), any());

      assertDoesNotThrow(
         () -> WsServiceHelper.saveWorksheet(repo, existingEntry(), new Worksheet(), user));

      verify(repo).setSheet(any(), any(), any(), eq(true));
   }

   // ─── WorksheetTableService call sites ─────────────────────────────────────

   private WorksheetTableService tableService() throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), eq(ResourceType.WORKSHEET), eq("*"),
                                    eq(ResourceAction.ACCESS))).thenReturn(true);
      return new WorksheetTableService(vs, null, null, mock(LayoutGraphService.class), null, null,
                                       null, null, security);
   }

   private AssetEntry stubWorksheet(Worksheet ws) throws Exception {
      AssetEntry entry = existingEntry();
      when(repo.getSheet(any(), any(), anyBoolean(), any())).thenReturn(ws);
      return entry;
   }

   @Test
   void deleteTablesRecordsEditWhenSomethingDeleted() throws Exception {
      Worksheet ws = new Worksheet();
      ws.addAssembly(new PhysicalBoundTableAssembly(ws, "T1"));
      AssetEntry entry = stubWorksheet(ws);

      DeleteWorksheetTablesRequest req = new DeleteWorksheetTablesRequest();
      req.setWorksheetId(entry.toIdentifier());
      req.setTableNames(List.of("T1"));

      tableService().deleteTables(req, user);

      ActionRecord r = onlyRecord();
      assertEquals(ActionRecord.ACTION_NAME_EDIT, r.getActionName());
      assertEquals(entry.getDescription(), r.getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
   }

   @Test
   void deleteTablesRecordsNothingWhenNothingDeleted() throws Exception {
      Worksheet ws = new Worksheet();
      AssetEntry entry = stubWorksheet(ws);

      DeleteWorksheetTablesRequest req = new DeleteWorksheetTablesRequest();
      req.setWorksheetId(entry.toIdentifier());
      req.setTableNames(List.of("MISSING"));

      tableService().deleteTables(req, user);

      verify(audit, never()).auditAction(any(), any());
      verify(repo, never()).setSheet(any(), any(), any(), anyBoolean());
   }

   @Test
   void createTablesOnExistingIdWithNoSuccessfulTableRecordsNothing() throws Exception {
      AssetEntry entry = stubWorksheet(new Worksheet());

      WorksheetTableRequest req = new com.fasterxml.jackson.databind.ObjectMapper()
         .readValue("{ \"worksheetId\": \"" + entry.toIdentifier().replace("\\", "\\\\")
                    + "\", \"tables\": [ {} ] }", WorksheetTableRequest.class);

      tableService().createTables(req, user);

      verify(audit, never()).auditAction(any(), any());
   }

   @Test
   void createTablesWithoutIdRecordsNothingWhenNoTableBuilt() throws Exception {
      WorksheetTableRequest req = new com.fasterxml.jackson.databind.ObjectMapper()
         .readValue("{ \"tables\": [ {} ] }", WorksheetTableRequest.class);

      tableService().createTables(req, user);

      // an empty worksheet is never persisted, so nothing is created or audited
      verify(vs, never()).setWorksheet(any(), any(), any(), anyBoolean(), anyBoolean());
      verify(audit, never()).auditAction(any(), any());
   }
}
