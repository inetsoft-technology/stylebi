/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.admin.ai.recyclebin;

import inetsoft.report.internal.Util;
import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.RecycleBin;
import inetsoft.web.RecycleUtils;
import inetsoft.web.admin.ai.AdminBackupService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A Recycle Bin purge made through the admin plugin writes the same {@code delete} record
 * Enterprise Manager's Recycle Bin delete writes: one row per purged entry, the entry's full path as
 * the object, and the dashboard, worksheet or folder type. A restore writes no such record.
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecycleBinChangesetApplyServicePurgeAuditTest {
   @Mock private RecycleBinService recycleBinService;
   @Mock private RecycleBin recycleBin;
   @Mock private AssetRepository assetRepository;
   @Mock private AdminBackupService backupService;
   @Mock private Principal user;

   private RecycleBinChangesetApplyService service;
   private MockedStatic<Tool> tool;

   @BeforeEach
   void setUp() throws Exception {
      service = new RecycleBinChangesetApplyService(
         new RecycleBinChangePlanService(recycleBinService), recycleBinService, recycleBin,
         assetRepository, backupService);
      when(backupService.backup(anyString())).thenReturn("admin-snapshot/ref");
      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString())).thenAnswer(inv -> "TKN:" + inv.getArgument(0));
   }

   @AfterEach
   void tearDown() {
      tool.close();
   }

   private static RecycleBin.Entry entry(int type, String path, String originalPath) {
      RecycleBin.Entry entry = new RecycleBin.Entry();
      entry.setPath(path);
      entry.setOriginalPath(originalPath);
      entry.setName(originalPath);
      entry.setType(type);
      entry.setOriginalScope(AssetRepository.GLOBAL_SCOPE);
      entry.setOriginalUser(new IdentityID("admin", "host-org"));
      entry.setTimestamp(new Date());
      return entry;
   }

   private static RecycleBinChangeRequest change(String verb, String path) {
      RecycleBinChangeRequest r = new RecycleBinChangeRequest();
      r.setVerb(verb);
      r.setPath(path);
      return r;
   }

   /** Plans the purge of the given entries against a never-throwing service to get the plan hash. */
   private String hashFor(RecycleBinChangeRequest[] changes, RecycleBin.Entry... entries)
      throws Exception
   {
      RecycleBinService hashService = mock(RecycleBinService.class);

      for(RecycleBin.Entry entry : entries) {
         when(hashService.requireEntry(entry.getPath(), user)).thenReturn(entry);
         when(hashService.occupantOf(entry)).thenReturn(RecycleBinService.Occupant.NONE);
      }

      RecycleBinChangePlanRequest req = new RecycleBinChangePlanRequest();
      req.setTask("purge");
      req.setChanges(Arrays.asList(changes));
      return new RecycleBinChangePlanService(hashService).resolve(req, user).planHash();
   }

   private List<ActionRecord> apply(RecycleBinChangeRequest[] changes, RecycleBin.Entry... entries)
      throws Exception
   {
      return apply(changes, true, entries);
   }

   private List<ActionRecord> apply(RecycleBinChangeRequest[] changes, boolean removed,
                                    RecycleBin.Entry... entries)
      throws Exception
   {
      String hash = hashFor(changes, entries);

      for(RecycleBin.Entry entry : entries) {
         when(recycleBinService.requireEntry(entry.getPath(), user)).thenReturn(entry);
         when(recycleBinService.occupantOf(entry)).thenReturn(RecycleBinService.Occupant.NONE);
         if(removed) {
            when(recycleBin.getEntry(entry.getPath())).thenReturn(null);
         }
      }

      RecycleBinApplyRequest req = new RecycleBinApplyRequest();
      req.setTask("purge");
      req.setChanges(Arrays.asList(changes));
      req.setPlanHash(hash);
      req.setAcknowledgeIrreversibleDelete(true);
      req.setReviewOutcome("looks good");
      Audit audit = mock(Audit.class);

      try(MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<SUtil> sutil = mockStatic(SUtil.class);
          MockedStatic<Util> util = mockStatic(Util.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         sutil.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), anyString(),
                                                anyString()))
            .thenAnswer(i -> {
               ActionRecord r = new ActionRecord();
               r.setActionName(i.getArgument(1));
               r.setObjectName(i.getArgument(2));
               r.setObjectType(i.getArgument(3));
               r.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
               return r;
            });
         // EM builds the object name with Util.getObjectFullPath from the entry type and path
         util.when(() -> Util.getObjectFullPath(anyInt(), anyString(), any(), any()))
            .thenAnswer(i -> {
               int type = i.getArgument(0);
               String path = i.getArgument(1);
               return type == RepositoryEntry.WORKSHEET ||
                  type == RepositoryEntry.WORKSHEET_FOLDER ? "Worksheets/" + path : path;
            });

         try {
            service.apply(req, user);
         }
         catch(Exception ignore) {
            // the failure scenarios assert on the written rows
         }
      }

      ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit, atLeast(0)).auditAction(captor.capture(), eq(user));
      return captor.getAllValues();
   }

   private static RecycleBinChangeRequest[] purges(RecycleBin.Entry... entries) {
      return Arrays.stream(entries).map(e -> change(RecycleBinChangeRequest.VERB_PURGE, e.getPath()))
         .toArray(RecycleBinChangeRequest[]::new);
   }

   @Test
   void purgedDashboardWritesDashboardDeleteRecord() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.VIEWSHEET, "Recycle Bin/u1", "f/dash");
      List<ActionRecord> rows = apply(purges(e), e);
      assertEquals(1, rows.size());
      ActionRecord r = rows.get(0);
      assertEquals(ActionRecord.ACTION_NAME_DELETE, r.getActionName());
      assertEquals("Recycle Bin/u1", r.getObjectName());
      assertEquals(ActionRecord.OBJECT_TYPE_DASHBOARD, r.getObjectType());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
   }

   @Test
   void purgedWorksheetWritesWorksheetDeleteRecordWithWorksheetsRoot() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.WORKSHEET, "Recycle Bin/u2", "f/ws");
      ActionRecord r = apply(purges(e), e).get(0);
      assertEquals("Worksheets/Recycle Bin/u2", r.getObjectName());
      assertEquals(ActionRecord.OBJECT_TYPE_WORKSHEET, r.getObjectType());
   }

   @Test
   void purgedWorksheetFolderWritesFolderDeleteRecord() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.WORKSHEET_FOLDER, "Recycle Bin/u3", "wsf");
      ActionRecord r = apply(purges(e), e).get(0);
      assertEquals("Worksheets/Recycle Bin/u3", r.getObjectName());
      assertEquals(ActionRecord.OBJECT_TYPE_FOLDER, r.getObjectType());
   }

   @Test
   void purgedRepositoryFolderWritesFolderDeleteRecord() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.FOLDER, "Recycle Bin/u4", "dash/folder");
      RepletRegistry registry = mock(RepletRegistry.class);

      try(MockedStatic<RecycleUtils> utils = mockStatic(RecycleUtils.class, Answers.CALLS_REAL_METHODS)) {
         utils.when(() -> RecycleUtils.getRegistry(any(), any())).thenReturn(registry);
         ActionRecord r = apply(purges(e), e).get(0);
         assertEquals("Recycle Bin/u4", r.getObjectName());
         assertEquals(ActionRecord.OBJECT_TYPE_FOLDER, r.getObjectType());
      }
   }

   @Test
   void multiEntryPurgeWritesOneRecordPerEntry() throws Exception {
      RecycleBin.Entry a = entry(RepositoryEntry.VIEWSHEET, "Recycle Bin/a", "f/a");
      RecycleBin.Entry b = entry(RepositoryEntry.WORKSHEET, "Recycle Bin/b", "f/b");
      List<ActionRecord> rows = apply(purges(a, b), a, b);
      assertEquals(2, rows.size());
      assertEquals(Arrays.asList("Recycle Bin/a", "Worksheets/Recycle Bin/b"),
                   Arrays.asList(rows.get(0).getObjectName(), rows.get(1).getObjectName()));
   }

   @Test
   void failureAfterRemovalStartedWritesFailureRow() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.VIEWSHEET, "Recycle Bin/u5", "f/d");
      doThrow(new RuntimeException("storage down")).when(assetRepository)
         .removeSheet(any(), any(), eq(true));
      List<ActionRecord> rows = apply(purges(e), e);
      assertEquals(1, rows.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, rows.get(0).getActionStatus());
      assertEquals("storage down", rows.get(0).getActionError());
   }

   @Test
   void entryStillPresentAfterPurgeWritesFailureRow() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.VIEWSHEET, "Recycle Bin/u6", "f/d");
      when(recycleBin.getEntry(e.getPath())).thenReturn(e);
      List<ActionRecord> rows = apply(purges(e), false, e);
      assertEquals(1, rows.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, rows.get(0).getActionStatus());
   }

   @Test
   void failureBeforeAnyMutationWritesNoRecord() throws Exception {
      RecycleBin.Entry e = entry(RepositoryEntry.FOLDER, "Recycle Bin/u7", "dash/folder");
      RecycleBinChangeRequest[] changes = purges(e);
      String hash = hashFor(changes, e);
      when(recycleBinService.requireEntry(e.getPath(), user)).thenReturn(e);
      when(recycleBinService.occupantOf(e)).thenReturn(RecycleBinService.Occupant.NONE);
      RecycleBinApplyRequest req = new RecycleBinApplyRequest();
      req.setTask("purge");
      req.setChanges(Arrays.asList(changes));
      req.setPlanHash(hash);
      req.setAcknowledgeIrreversibleDelete(true);
      req.setReviewOutcome("looks good");
      Audit audit = mock(Audit.class);

      try(MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<RecycleUtils> utils =
             mockStatic(RecycleUtils.class, Answers.CALLS_REAL_METHODS))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         utils.when(() -> RecycleUtils.getRegistry(any(), any()))
            .thenThrow(new Exception("registry load failed"));
         service.apply(req, user);
      }

      verify(audit, never()).auditAction(any(), any());
   }
}
