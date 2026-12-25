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
package inetsoft.web.admin.ai.schedule;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.audit.Audit;
import inetsoft.util.audit.AdminChangeRecord;
import inetsoft.web.admin.ai.AdminBackupService;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.ApplyResult;
import inetsoft.web.admin.ai.ResolvedPlan;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.EditTaskFolderDialogModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Same mocking shape as {@code ScheduleChangesetApplyServiceTest} (a REAL {@link
 * ScheduleFolderChangePlanService} wired to a mocked {@link AdminScheduleFolderGateway}, {@code
 * Tool}/{@code Audit} statics mocked). Covers the plan-hash/task-token gates, the unconditional
 * reviewOutcome requirement (design §4), and the create/delete rollback pairing this area's own
 * {@code Undo} shape uses (a delete's rollback only restores the folder LABEL, not any task
 * destroyed underneath -- see {@link ScheduleFolderChangesetApplyService}'s own javadoc).
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class ScheduleFolderChangesetApplyServiceTest {
   @Mock private AdminScheduleFolderGateway folderGateway;
   @Mock private AdminBackupService backupService;
   @Mock private Principal user;
   private ScheduleFolderChangePlanService planService;
   private ScheduleFolderChangesetApplyService service;
   private MockedStatic<SreeEnv> sreeEnv;
   private MockedStatic<Tool> tool;
   private MockedStatic<Audit> auditStatic;

   @BeforeEach void setUp() {
      planService = new ScheduleFolderChangePlanService(folderGateway);
      service = new ScheduleFolderChangesetApplyService(planService, folderGateway, backupService);

      sreeEnv = mockStatic(SreeEnv.class, withSettings().strictness(Strictness.LENIENT));
      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString()))
         .thenAnswer(inv -> "TKN:" + inv.getArgument(0));
      tool.when(() -> Tool.decryptPassword(anyString()))
         .thenAnswer(inv -> {
            String s = inv.getArgument(0);

            if(!s.startsWith("TKN:")) {
               throw new IllegalArgumentException("not a token");
            }

            return s.substring(4);
         });

      Audit auditMock = mock(Audit.class);
      auditStatic = mockStatic(Audit.class, withSettings().strictness(Strictness.LENIENT));
      auditStatic.when(Audit::getInstance).thenReturn(auditMock);
   }

   @AfterEach void tearDown() {
      sreeEnv.close();
      tool.close();
      auditStatic.close();
   }

   // -------------------------------------------------------------------------
   // plan hash / task token gates
   // -------------------------------------------------------------------------

   @Test void applyThrowsPlanHashMismatchWhenHashMissing() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      ScheduleFolderApplyRequest req = applyRequest(null, null, createChange(null, "NewFolder"));

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
   }

   @Test void applyThrowsTaskTokenMismatchWhenTokenMissing() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      ResolvedPlan preview = planService.resolve(planRequest(createChange(null, "NewFolder")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), null, createChange(null, "NewFolder"));

      assertThrows(AdminChangesetApplyService.TaskTokenMismatchException.class,
         () -> service.apply(req, user));
   }

   @Test void applyThrowsWhenReviewOutcomeMissing() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      ResolvedPlan preview = planService.resolve(planRequest(createChange(null, "NewFolder")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), createChange(null, "NewFolder"));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("reviewOutcome"));
   }

   // -------------------------------------------------------------------------
   // success
   // -------------------------------------------------------------------------

   @Test void appliesACreateAndReportsApplied() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      when(folderGateway.findFolder("NewFolder")).thenReturn(new AssetFolder());
      lenient().when(backupService.backup(anyString())).thenReturn("snap-ref");

      ResolvedPlan preview = planService.resolve(planRequest(createChange(null, "NewFolder")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), createChange(null, "NewFolder"));
      req.setReviewOutcome("approved");

      ApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      // Bug #80650: a create-only plan takes no whole-storage snapshot.
      assertNull(result.backupRef());
      verify(backupService, never()).backup(anyString());
      verify(folderGateway).createFolder(eq("NewFolder"), eq(user), any(AtomicBoolean.class));
   }

   // A later entry's failure at APPLY time (not preview/resolve time) rolls an earlier, already-
   // applied create back -- its own rollback deletes the folder it created (this area's own
   // Undo.create shape). The later entry fails via a RETURNED, verified-false outcome ("the
   // folder still exists after delete") rather than a thrown exception -- a thrown failure is
   // deliberately treated more severely (STATUS_ROLLBACK_FAILED unconditionally, per {@code
   // AdminChangesetApplyService}'s own "state unknown" precedent this class's apply loop mirrors),
   // so this scenario specifically exercises the cleaner, fully-verified rollback path.
   @Test void rollsBackAnEarlierCreateWhenALaterDeleteFailsVerification() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      // Verified once after create (non-null), then null again after the rollback's own undo-delete.
      when(folderGateway.findFolder("NewFolder")).thenReturn(new AssetFolder(), (AssetFolder) null);
      // "Missing" resolves as existing at both preview and apply's internal re-resolve, and its
      // own applyDelete before-capture -- but the folder is (unrealistically, for this test's own
      // purposes) still reported present immediately after deleteFolder is called, simulating a
      // delete that did not actually take effect.
      when(folderGateway.findFolder("Missing")).thenReturn(new AssetFolder());
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest create = createChange(null, "NewFolder");
      ScheduleFolderChangeRequest badDelete = deleteChangeForce("Missing");

      ResolvedPlan preview = planService.resolve(planRequest(create, badDelete), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), create, badDelete);
      req.setReviewOutcome("approved");

      ApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(folderGateway).createFolder(eq("NewFolder"), eq(user), any(AtomicBoolean.class));
      verify(folderGateway).deleteFolder("Missing", user);
      verify(folderGateway).deleteFolder("NewFolder", user);
   }

   // -------------------------------------------------------------------------
   // Bug #81072: an empty folder delete with an exact undo takes no snapshot
   // -------------------------------------------------------------------------

   private ApplyResult applyEmptyFolderDelete(boolean ownerInherited) throws Exception {
      AtomicBoolean deleted = new AtomicBoolean();
      when(folderGateway.findFolder("A"))
         .thenAnswer(inv -> deleted.get() ? null : new AssetFolder());
      when(folderGateway.countChildEntries("A")).thenReturn(0);
      when(folderGateway.hasExplicitFolderPermission("A")).thenReturn(false);
      when(folderGateway.isOwnerInherited("A")).thenReturn(ownerInherited);
      doAnswer(inv -> {
         deleted.set(true);
         return null;
      }).when(folderGateway).deleteFolder("A", user);

      ScheduleFolderChangeRequest delete = deleteChange("A");
      ResolvedPlan preview = planService.resolve(planRequest(delete), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), delete);
      req.setReviewOutcome("approved");
      return service.apply(req, user);
   }

   @Test void anEmptyInheritedOwnerFolderDeleteTakesNoSnapshot() throws Exception {
      ApplyResult result = applyEmptyFolderDelete(true);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertNull(result.backupRef());
      verify(backupService, never()).backup(anyString());
   }

   @Test void anEmptyFolderDeleteWithoutAProvableUndoStillTakesTheSnapshot() throws Exception {
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ApplyResult result = applyEmptyFolderDelete(false);

      assertEquals("snap-ref", result.backupRef());
      verify(backupService).backup(anyString());
   }

   // -------------------------------------------------------------------------
   // moveTask (bug #76841)
   // -------------------------------------------------------------------------

   @Test void appliesAMoveTaskAndReportsApplied() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Old", "Old", "Target");
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ResolvedPlan preview = planService.resolve(planRequest(moveTaskChange("task1", "Target")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), moveTaskChange("task1", "Target"));
      req.setReviewOutcome("approved");

      ApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(folderGateway).moveTask(eq("task1"), eq("Target"), eq(user), any(AtomicBoolean.class));
   }

   // Bug #78958: the plan hash binds the target, so an apply request that swaps targetPath after
   // the preview must be refused, and nothing may be moved.
   @Test void moveTaskApplyWithDifferentTargetPathThanPreviewIsRefused() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.folderExists("Other")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old");

      ResolvedPlan preview = planService.resolve(planRequest(moveTaskChange("task1", "Target")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), moveTaskChange("task1", "Other"));
      req.setReviewOutcome("approved");

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
      verify(folderGateway, never()).moveTask(anyString(), anyString(), any(), any(AtomicBoolean.class));
   }

   // Bug #78958: a task relocated between preview and apply changes the plan hash.
   @Test void moveTaskApplyAfterTaskWasRelocatedSincePreviewIsRefused() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Elsewhere");

      ResolvedPlan preview = planService.resolve(planRequest(moveTaskChange("task1", "Target")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), moveTaskChange("task1", "Target"));
      req.setReviewOutcome("approved");

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
      verify(folderGateway, never()).moveTask(anyString(), anyString(), any(), any(AtomicBoolean.class));
   }

   // Verification is a live read-back of the task's own folder, not just "did moveTask throw" --
   // a moveTask call that returns normally but does not actually relocate the task must be treated
   // as a failure, not a false "applied". With nothing else in the plan to roll back, a single such
   // entry trivially reports ROLLED_BACK (the same "verified-false with an empty undo list" shape
   // every other verb's own analogous single-entry-failure case reduces to in this apply loop).
   @Test void moveTaskFailsVerificationWhenFolderDoesNotActuallyChange() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      // Reports "Old" both before AND after -- simulating a move that silently did nothing.
      when(folderGateway.getTaskPath("task1")).thenReturn("Old");
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ResolvedPlan preview = planService.resolve(planRequest(moveTaskChange("task1", "Target")), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), moveTaskChange("task1", "Target"));
      req.setReviewOutcome("approved");

      ApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
   }

   @Test void rollsBackAnEarlierMoveTaskWhenALaterEntryFails() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      // Plan-time and apply-time re-resolve read "Old", then apply's before-read "Old". After the
      // apply-time move: "Target". After the rollback's own undo-move (back to "Old"): "Old" again.
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Old", "Old", "Target", "Old");
      when(folderGateway.findFolder("Missing")).thenReturn(new AssetFolder());
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest moveTask = moveTaskChange("task1", "Target");
      ScheduleFolderChangeRequest badDelete = deleteChangeForce("Missing");

      ResolvedPlan preview = planService.resolve(planRequest(moveTask, badDelete), user);
      ScheduleFolderApplyRequest req =
         applyRequest(preview.planHash(), preview.taskToken(), moveTask, badDelete);
      req.setReviewOutcome("approved");

      ApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(folderGateway).moveTask(eq("task1"), eq("Target"), eq(user), any(AtomicBoolean.class));
      verify(folderGateway).moveTask("task1", "Old", user);
   }

   // -------------------------------------------------------------------------
   // permission/removable enforcement lives in the real gateway, not the mocked one used above --
   // wired through the full preview/apply pipeline the same way the rename owner-preservation test
   // below does, so a regression in AdminScheduleFolderGateway#moveTask itself is caught here too.
   // -------------------------------------------------------------------------

   @Test void appliesAMoveTaskThroughTheRealGatewayAndPropagatesItsPermissionRefusal() throws Exception {
      ScheduleTaskFolderService realTaskFolderService = mock(ScheduleTaskFolderService.class);
      ScheduleService realScheduleService = mock(ScheduleService.class);
      ScheduleManager realScheduleManager = mock(ScheduleManager.class);
      SecurityEngine realSecurityEngine = mock(SecurityEngine.class);
      ScheduleTaskService realScheduleTaskService = mock(ScheduleTaskService.class);
      AdminScheduleFolderGateway realGateway = new AdminScheduleFolderGateway(
         realTaskFolderService, realScheduleService, realScheduleManager, realSecurityEngine,
         realScheduleTaskService);
      ScheduleFolderChangePlanService realPlanService = new ScheduleFolderChangePlanService(realGateway);
      ScheduleFolderChangesetApplyService realApplyService =
         new ScheduleFolderChangesetApplyService(realPlanService, realGateway, backupService);

      ScheduleTask task = new ScheduleTask("task1");
      task.setOwner(new IdentityID("admin", "host-org"));
      task.setPath("Old");
      lenient().when(realScheduleManager.getScheduleTask("task1")).thenReturn(task);
      lenient().when(realTaskFolderService.getFolderEntry(anyString())).thenAnswer(inv ->
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                        (String) inv.getArgument(0), null));
      lenient().when(realTaskFolderService.getTaskFolder(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Target", null)
            .toIdentifier()))
         .thenReturn(new AssetFolder());
      when(realSecurityEngine.checkPermission(
         user, ResourceType.SCHEDULE_TASK, "task1", ResourceAction.WRITE)).thenReturn(false);
      when(realScheduleTaskService.canDeleteTask(task, user)).thenReturn(false);
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest moveTask = moveTaskChange("task1", "Target");
      ResolvedPlan preview = realPlanService.resolve(planRequest(moveTask), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), moveTask);
      req.setReviewOutcome("approved");

      ApplyResult result = realApplyService.apply(req, user);

      // The permission refusal fires strictly before moveTask's own mutating call
      // (moveScheduleItems), so nothing was ever mutated -- with an empty undoable list, rollback
      // trivially succeeds and the result is STATUS_ROLLED_BACK, not STATUS_ROLLBACK_FAILED (bug
      // #76856: a throw only forces rollback-failed when the item's own mutating call was actually
      // entered).
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(realTaskFolderService, never()).moveScheduleItems(any(), any(), any(), any());
   }

   // -------------------------------------------------------------------------
   // moveTask's residual, deeper-layered instance of bug #76856 (round 3): moveScheduleItems
   // performs its OWN WRITE-on-target check (ScheduleTaskFolderService.moveScheduleItems), a
   // check moveTask's own task-level pre-checks above never cover. Distinct from the
   // permission-refusal test above, which fails at the TASK-level check; this one passes the
   // task-level check and fails at the newly-duplicated target-folder WRITE check instead.
   // -------------------------------------------------------------------------

   @Test void appliesAMoveTaskThroughTheRealGatewayAndPropagatesTheTargetFolderPermissionRefusal()
      throws Exception
   {
      ScheduleTaskFolderService realTaskFolderService = mock(ScheduleTaskFolderService.class);
      ScheduleService realScheduleService = mock(ScheduleService.class);
      ScheduleManager realScheduleManager = mock(ScheduleManager.class);
      SecurityEngine realSecurityEngine = mock(SecurityEngine.class);
      ScheduleTaskService realScheduleTaskService = mock(ScheduleTaskService.class);
      AdminScheduleFolderGateway realGateway = new AdminScheduleFolderGateway(
         realTaskFolderService, realScheduleService, realScheduleManager, realSecurityEngine,
         realScheduleTaskService);
      ScheduleFolderChangePlanService realPlanService = new ScheduleFolderChangePlanService(realGateway);
      ScheduleFolderChangesetApplyService realApplyService =
         new ScheduleFolderChangesetApplyService(realPlanService, realGateway, backupService);

      ScheduleTask task = new ScheduleTask("task1");
      task.setOwner(new IdentityID("admin", "host-org"));
      task.setPath("Old");
      lenient().when(realScheduleManager.getScheduleTask("task1")).thenReturn(task);
      lenient().when(realTaskFolderService.getFolderEntry(anyString())).thenAnswer(inv ->
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                        (String) inv.getArgument(0), null));
      lenient().when(realTaskFolderService.getTaskFolder(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Target", null)
            .toIdentifier()))
         .thenReturn(new AssetFolder());
      // The task-level check passes -- unlike the permission-refusal test above -- so this reaches
      // moveTask's newly-added target-folder WRITE check instead. checkFolderPermission is left
      // unstubbed, so Mockito's default boolean answer (false) fails it, strictly before
      // moveScheduleItems (moveTask's own mutating call).
      when(realSecurityEngine.checkPermission(
         user, ResourceType.SCHEDULE_TASK, "task1", ResourceAction.WRITE)).thenReturn(true);
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest moveTask = moveTaskChange("task1", "Target");
      ResolvedPlan preview = realPlanService.resolve(planRequest(moveTask), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), moveTask);
      req.setReviewOutcome("approved");

      ApplyResult result;

      // Scoped to this test only: moveTask's own ScheduleTaskModel.builder().fromTask(...) call
      // (strictly between the task-level checkPermission check above and the target-folder
      // checkFolderPermission check this test means to exercise) resolves Catalog.getCatalog()
      // and, via SUtil.getUserAlias(task.getOwner()), the SecurityEngine.getSecurity() static
      // singleton -- neither has a Spring context to resolve against in this plain-Mockito test,
      // and either would throw ShutdownException before ever reaching checkFolderPermission.
      try(MockedStatic<Catalog> catalogStatic =
             mockStatic(Catalog.class, withSettings().strictness(Strictness.LENIENT));
          MockedStatic<SecurityEngine> securityEngineStatic =
             mockStatic(SecurityEngine.class, withSettings().strictness(Strictness.LENIENT)))
      {
         catalogStatic.when(Catalog::getCatalog).thenReturn(mock(Catalog.class));
         SecurityEngine staticSecurityEngine = mock(SecurityEngine.class);
         when(staticSecurityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
         securityEngineStatic.when(SecurityEngine::getSecurity).thenReturn(staticSecurityEngine);
         result = realApplyService.apply(req, user);
      }

      // The target-folder WRITE refusal fires strictly before moveTask's own mutating call
      // (moveScheduleItems), so nothing was ever mutated -- STATUS_ROLLED_BACK, not
      // STATUS_ROLLBACK_FAILED.
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(realTaskFolderService, never()).moveScheduleItems(any(), any(), any(), any());
   }

   // -------------------------------------------------------------------------
   // applyDelete's pre-mutation throw surface (bug #76856): countContainedTasks0's own unguarded
   // getTaskFolder call for a nested schedule-task-folder entry (see AdminScheduleFolderGateway's
   // countContainedTasks0) can throw strictly before deleteFolder's own mutating call. Wired
   // through a REAL AdminScheduleFolderGateway/plan service, same shape as the moveTask test above.
   // -------------------------------------------------------------------------

   @Test void appliesADeleteThroughTheRealGatewayAndPropagatesAPreMutationCountFailure() throws Exception {
      ScheduleTaskFolderService realTaskFolderService = mock(ScheduleTaskFolderService.class);
      ScheduleService realScheduleService = mock(ScheduleService.class);
      AdminScheduleFolderGateway realGateway = new AdminScheduleFolderGateway(
         realTaskFolderService, realScheduleService, mock(ScheduleManager.class),
         mock(SecurityEngine.class), mock(ScheduleTaskService.class));
      ScheduleFolderChangePlanService realPlanService = new ScheduleFolderChangePlanService(realGateway);
      ScheduleFolderChangesetApplyService realApplyService =
         new ScheduleFolderChangesetApplyService(realPlanService, realGateway, backupService);

      AssetEntry childEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Parent/Child", null);
      AssetFolder parentFolder = new AssetFolder();
      parentFolder.addEntry(childEntry);

      lenient().when(realTaskFolderService.getFolderEntry("Parent")).thenAnswer(inv ->
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                        "Parent", null));
      when(realTaskFolderService.getTaskFolder(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Parent",
                        null).toIdentifier()))
         .thenReturn(parentFolder);
      // The first four calls succeed (folder reports empty, so the plan does not require force):
      // each resolve walks the child twice (count, then the waiting-task id collection of bug
      // #82556), once for this test's own explicit preview resolve and once for apply()'s own
      // internal re-resolve of the same plan. The fifth call -- applyDelete's own re-run of the
      // same count preflight, inside the apply loop -- throws, strictly before deleteFolder's own
      // mutating call (scheduleService.removeScheduleFolders).
      when(realTaskFolderService.getTaskFolder(childEntry.toIdentifier()))
         .thenReturn(new AssetFolder(), new AssetFolder(), new AssetFolder(), new AssetFolder())
         .thenThrow(new RuntimeException("storage layer failure"));
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest delete = deleteChangeForce("Parent");
      ResolvedPlan preview = realPlanService.resolve(planRequest(delete), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), delete);
      req.setReviewOutcome("approved");

      ApplyResult result = realApplyService.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(realScheduleService, never()).removeScheduleFolders(any(), any());
   }

   // -------------------------------------------------------------------------
   // owner preservation on rename (reviewer round 1: this file's own mocked folderGateway hides
   // the real AdminScheduleFolderGateway#renameFolder boundary entirely, so it cannot catch a
   // future "simplification" back to passing a null owner directly -- see that method's own
   // javadoc for why null WIPES the owner rather than preserving it. This test wires a REAL
   // AdminScheduleFolderGateway (backed by mocked ScheduleTaskFolderService/ScheduleService)
   // through the full preview/apply pipeline, so it fails if that boundary regresses.
   // -------------------------------------------------------------------------

   @Test void appliesARenameAndSendsAnOwnerPreservingModelToTheRealService() throws Exception {
      ScheduleTaskFolderService realTaskFolderService = mock(ScheduleTaskFolderService.class);
      ScheduleService realScheduleService = mock(ScheduleService.class);
      AdminScheduleFolderGateway realGateway = new AdminScheduleFolderGateway(
         realTaskFolderService, realScheduleService, mock(ScheduleManager.class),
         mock(SecurityEngine.class), mock(ScheduleTaskService.class));
      ScheduleFolderChangePlanService realPlanService = new ScheduleFolderChangePlanService(realGateway);
      ScheduleFolderChangesetApplyService realApplyService =
         new ScheduleFolderChangesetApplyService(realPlanService, realGateway, backupService);

      lenient().when(realTaskFolderService.getFolderEntry(anyString())).thenAnswer(inv ->
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                        (String) inv.getArgument(0), null));
      // Only "A" (the rename's source) exists -- "B" (the newPath) must NOT, or
      // ScheduleFolderChangePlanService#resolveRename's own name-collision guard refuses the plan
      // before ever reaching renameFolder, the same "only stub the identifier the test actually
      // needs to exist" convention every other test in this file already follows.
      lenient().when(realTaskFolderService.getTaskFolder(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, "A", null)
            .toIdentifier()))
         .thenReturn(new AssetFolder());
      // renameFolder's own DELETE/WRITE permission checks (bug #76856, round 2) must pass here, or
      // the real gateway throws before ever reaching taskFolderService.renameFolder at all.
      lenient().when(realTaskFolderService.checkFolderPermission(
         eq("A"), eq(user), any(ResourceAction.class))).thenReturn(true);
      ArgumentCaptor<EditTaskFolderDialogModel> captor = ArgumentCaptor.forClass(EditTaskFolderDialogModel.class);
      when(realTaskFolderService.renameFolder(captor.capture(), eq(user))).thenReturn(null);
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest rename = renameChange("A", "B");
      ResolvedPlan preview = realPlanService.resolve(planRequest(rename), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), rename);
      req.setReviewOutcome("approved");

      realApplyService.apply(req, user);

      EditTaskFolderDialogModel model = captor.getValue();
      assertNotNull(model.owner(), "owner must not be null -- a null owner WIPES the folder's " +
                     "existing owner in ScheduleTaskFolderService#changeFolder, it does not preserve it");
      assertEquals("", model.owner().name);
      assertNull(model.owner().orgID);
   }

   // -------------------------------------------------------------------------
   // bug #76856, fix round 2: renameFolder/moveFolder/createFolder each perform their own
   // permission checks strictly before their own mutating call (see
   // AdminScheduleFolderGateway#renameFolder(String, String, Principal, AtomicBoolean)'s own
   // javadoc) -- the same bug pattern already closed for moveTask one layer deeper. Wired through
   // a REAL AdminScheduleFolderGateway (backed by a mocked ScheduleTaskFolderService), same shape
   // as the moveTask real-gateway test above.
   // -------------------------------------------------------------------------

   @Test void appliesARenameThroughTheRealGatewayAndPropagatesItsPermissionRefusal() throws Exception {
      ScheduleTaskFolderService realTaskFolderService = mock(ScheduleTaskFolderService.class);
      ScheduleService realScheduleService = mock(ScheduleService.class);
      AdminScheduleFolderGateway realGateway = new AdminScheduleFolderGateway(
         realTaskFolderService, realScheduleService, mock(ScheduleManager.class),
         mock(SecurityEngine.class), mock(ScheduleTaskService.class));
      ScheduleFolderChangePlanService realPlanService = new ScheduleFolderChangePlanService(realGateway);
      ScheduleFolderChangesetApplyService realApplyService =
         new ScheduleFolderChangesetApplyService(realPlanService, realGateway, backupService);

      lenient().when(realTaskFolderService.getFolderEntry(anyString())).thenAnswer(inv ->
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                        (String) inv.getArgument(0), null));
      // Only "A" (the rename's source) exists -- "B" must NOT, matching the owner-preservation
      // test's own convention above.
      lenient().when(realTaskFolderService.getTaskFolder(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER, "A", null)
            .toIdentifier()))
         .thenReturn(new AssetFolder());
      // checkFolderPermission left unstubbed -- Mockito's default boolean answer is false, so
      // renameFolder's own DELETE check fails, throwing strictly before
      // taskFolderService.renameFolder (its own mutating call).
      when(backupService.backup(anyString())).thenReturn("snap-ref");

      ScheduleFolderChangeRequest rename = renameChange("A", "B");
      ResolvedPlan preview = realPlanService.resolve(planRequest(rename), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), rename);
      req.setReviewOutcome("approved");

      ApplyResult result = realApplyService.apply(req, user);

      // The permission refusal fires strictly before renameFolder's own mutating call
      // (taskFolderService.renameFolder), so nothing was ever mutated -- with an empty undoable
      // list, rollback trivially succeeds and the result is STATUS_ROLLED_BACK, not
      // STATUS_ROLLBACK_FAILED (bug #76856, round 2: the same gap already closed for moveTask).
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(realTaskFolderService, never()).renameFolder(any(), any());
   }

   // -------------------------------------------------------------------------
   // bug #80085: a verb whose mutating call returned normally but whose post-write check failed
   // must not be reported as rolled back when the observed state differs from the pre-state.
   // -------------------------------------------------------------------------

   private ApplyResult applyOne(ScheduleFolderChangeRequest change) throws Exception {
      lenient().when(backupService.backup(anyString())).thenReturn("snap-ref");
      ResolvedPlan preview = planService.resolve(planRequest(change), user);
      ScheduleFolderApplyRequest req = applyRequest(preview.planHash(), preview.taskToken(), change);
      req.setReviewOutcome("approved");
      return service.apply(req, user);
   }

   private static void assertStillChanged(ApplyResult result, String property) {
      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
      assertNotNull(result.rollbackFailures());
      assertEquals(property, result.rollbackFailures().get(0).property());
   }

   @Test void renameWhoseReadBackFailsButSourceIsGoneReportsRollbackFailed() throws Exception {
      // Preview, apply re-resolve and before-capture see the source; afterwards it is gone and
      // nothing exists at the requested path (the folder really landed elsewhere).
      when(folderGateway.findFolder("SRC")).thenReturn(new AssetFolder(), new AssetFolder(),
                                                       new AssetFolder(), (AssetFolder) null);

      assertStillChanged(applyOne(renameChange("SRC", "PARENT/NEW")), "SRC");
   }

   @Test void renameWhoseReadBackFailsWithSourceStillInPlaceStaysRolledBack() throws Exception {
      when(folderGateway.findFolder("SRC")).thenReturn(new AssetFolder());

      ApplyResult result = applyOne(renameChange("SRC", "PARENT/NEW"));

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertNull(result.rollbackFailures());
   }

   @Test void moveWhoseReadBackFailsButSourceIsGoneReportsRollbackFailed() throws Exception {
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.findFolder("Svc")).thenReturn(new AssetFolder(), new AssetFolder(),
                                                       new AssetFolder(), (AssetFolder) null);

      assertStillChanged(applyOne(moveChange("Svc", "Target")), "Svc");
   }

   @Test void moveWhoseReadBackFailsWithSourceStillInPlaceStaysRolledBack() throws Exception {
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.findFolder("Svc")).thenReturn(new AssetFolder());

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK,
                   applyOne(moveChange("Svc", "Target")).status());
   }

   @Test void createWhoseReadBackFailsAfterTheMutationWasEnteredReportsRollbackFailed()
      throws Exception
   {
      doAnswer(inv -> {
         ((AtomicBoolean) inv.getArgument(2)).set(true);
         return null;
      }).when(folderGateway).createFolder(eq("NewFolder"), eq(user), any(AtomicBoolean.class));

      assertStillChanged(applyOne(createChange(null, "NewFolder")), "NewFolder");
   }

   @Test void createWhoseReadBackFailsBeforeAnyMutationStaysRolledBack() throws Exception {
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK,
                   applyOne(createChange(null, "NewFolder")).status());
   }

   @Test void moveTaskThatLandedInAnotherFolderReportsRollbackFailed() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Old", "Old", "Elsewhere");

      assertStillChanged(applyOne(moveTaskChange("task1", "Target")), "task1");
   }

   @Test void moveTaskToRootWithNullReadBackPathIsVerified() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Old", "Old", (String) null);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED,
                   applyOne(moveTaskChange("task1", "/")).status());
   }

   @Test void deleteThatLeavesTheFolderWithFewerTasksReportsRollbackFailed() throws Exception {
      when(folderGateway.findFolder("Gone")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("Gone")).thenReturn(3, 3, 3, 1);

      assertStillChanged(applyOne(deleteChangeForce("Gone")), "Gone");
   }

   private static ScheduleFolderChangeRequest moveChange(String path, String targetPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE);
      change.setPath(path);
      change.setTargetPath(targetPath);
      return change;
   }

   // -------------------------------------------------------------------------
   // helpers
   // -------------------------------------------------------------------------

   private static ScheduleFolderChangeRequest renameChange(String path, String newPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_RENAME);
      change.setPath(path);
      change.setNewPath(newPath);
      return change;
   }

   private static ScheduleFolderChangeRequest moveTaskChange(String taskId, String targetPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE_TASK);
      change.setTaskId(taskId);
      change.setTargetPath(targetPath);
      return change;
   }

   private static ScheduleFolderChangePlanRequest planRequest(ScheduleFolderChangeRequest... changes) {
      ScheduleFolderChangePlanRequest req = new ScheduleFolderChangePlanRequest();
      req.setTask("a task");
      req.setChanges(List.of(changes));
      return req;
   }

   private static ScheduleFolderApplyRequest applyRequest(
      String planHash, String taskToken, ScheduleFolderChangeRequest... changes)
   {
      ScheduleFolderApplyRequest req = new ScheduleFolderApplyRequest();
      req.setTask("a task");
      req.setChanges(List.of(changes));
      req.setPlanHash(planHash);
      req.setTaskToken(taskToken);
      return req;
   }

   private static ScheduleFolderChangeRequest createChange(String parentPath, String folderName) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_CREATE);
      change.setParentPath(parentPath);
      change.setFolderName(folderName);
      return change;
   }

   private static ScheduleFolderChangeRequest deleteChange(String path) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_DELETE);
      change.setPath(path);
      return change;
   }

   private static ScheduleFolderChangeRequest deleteChangeForce(String path) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_DELETE);
      change.setPath(path);
      change.setForce(true);
      return change;
   }
}
