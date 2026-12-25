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

import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.util.Tool;
import inetsoft.web.admin.ai.PlanChange;
import inetsoft.web.admin.ai.ResolvedPlan;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Covers what is NEW for the folder area relative to {@code ScheduleChangePlanServiceTest}: four
 * verbs instead of two (design §6 restores {@code move}), the root-path guard (§6.2), the
 * segment-boundary-aware self/descendant move guard (§6.1's own load-bearing finding), and the
 * non-empty-delete {@code force} gate (§0.2/§3 decision 3) -- the per-entry {@code risk} varying
 * (LOW for create/rename/move, LOW/HIGH for delete by emptiness) independent of {@code
 * requiresAgentSignoff} being unconditionally {@code true} for the whole plan (§4).
 *
 * <p>Non-root path literals below deliberately carry no leading slash, matching {@code
 * AdminScheduleFolderGateway#normalizePath}'s own canonical, no-leading-slash convention (only
 * {@code "/"} itself means root) -- the same convention {@code ScheduleTaskFolderService}/{@code
 * AssetEntry} already use throughout.
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class ScheduleFolderChangePlanServiceTest {
   @Mock private AdminScheduleFolderGateway folderGateway;
   @Mock private Principal user;
   private ScheduleFolderChangePlanService service;
   private MockedStatic<Tool> tool;

   @BeforeEach void setUp() {
      service = new ScheduleFolderChangePlanService(folderGateway);
      // TaskAuditToken.issue calls Tool.encryptPassword, which needs a live Spring context for its
      // key outside a unit test -- mocked the same way ScheduleChangePlanServiceTest does.
      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString()))
         .thenAnswer(inv -> "TKN:" + inv.getArgument(0));
   }

   @AfterEach void tearDown() {
      tool.close();
   }

   // -------------------------------------------------------------------------
   // basic request validation
   // -------------------------------------------------------------------------

   @Test void resolveThrowsOnBlankTask() {
      ScheduleFolderChangePlanRequest req = request("   ", List.of(deleteChange("A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("task"));
   }

   @Test void resolveThrowsOnEmptyChanges() {
      ScheduleFolderChangePlanRequest req = request("do something", List.of());

      assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
   }

   @Test void resolveThrowsOnUnrecognizedVerb() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb("update");
      change.setPath("A");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("verb"));
   }

   @Test void resolveThrowsOnDuplicateEntry() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());

      ScheduleFolderChangePlanRequest req =
         request("task", List.of(deleteChangeForce("A"), deleteChangeForce("A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("duplicate"));
   }

   // A caller-supplied leading slash is an unambiguous alias for the same canonical path.
   @Test void resolveNormalizesALeadingSlashAwayForDedup() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());

      ScheduleFolderChangePlanRequest req =
         request("task", List.of(deleteChangeForce("A"), deleteChangeForce("/A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("duplicate"));
   }

   // -------------------------------------------------------------------------
   // create
   // -------------------------------------------------------------------------

   @Test void resolveCreateThrowsWhenFolderNameMissing() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_CREATE);
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("folderName"));
   }

   @Test void resolveCreateThrowsWhenFolderNameIsAPath() {
      ScheduleFolderChangeRequest change = createChange(null, "A/B");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("folderName"));
   }

   @Test void resolveCreateThrowsOnCharactersOutsideTheEmWhitelist() {
      for(String name : List.of("QA-FD2\\x", "QA-FD2\"q%<", "a<b", "a%b", "a\"b", "a\\b")) {
         ScheduleFolderChangePlanRequest req = request("task", List.of(createChange(null, name)));

         IllegalArgumentException ex =
            assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user), name);
         assertTrue(ex.getMessage().contains("folderName"), name);
         assertTrue(ex.getMessage().contains("not allowed"), name);
      }
   }

   @Test void resolveCreateAcceptsEveryEmWhitelistedCharacter() throws Exception {
      String name = "Ab 1$&?#!*`;>|~={}()@+_:.,'-[]中";
      ScheduleFolderChangePlanRequest req = request("task", List.of(createChange(null, name)));

      assertEquals(name, service.resolve(req, user).changes().get(0).property());
   }

   @Test void resolveCreateThrowsWhenFolderAlreadyExists() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("task", List.of(createChange(null, "NewFolder")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("already exists"));
   }

   @Test void resolveCreateThrowsWhenUnusedFieldPresent() {
      ScheduleFolderChangeRequest change = createChange(null, "NewFolder");
      change.setNewPath("Elsewhere");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("newPath"));
   }

   @Test void resolveCreateSucceedsAtRootWithNullCurrentAndNonNullProposed() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      when(folderGateway.resolveInheritedOwner("/")).thenReturn(null);
      ScheduleFolderChangePlanRequest req =
         request("create a folder", List.of(createChange(null, "NewFolder")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(1, plan.changes().size());
      PlanChange change = plan.changes().get(0);
      assertEquals("NewFolder", change.property());
      assertNull(change.currentValue());
      assertNotNull(change.proposedValue());
      assertEquals("low", change.risk());
      assertEquals("storage", change.snapshotScope());
      // Bug #80650: a create-only plan makes a new folder with a live undo -- no snapshot needed.
      assertFalse(plan.requiresStorageBackup());
      // Unconditional for the whole area (design §4), independent of this entry's own low risk.
      assertTrue(plan.requiresAgentSignoff());
      assertNotNull(plan.planHash());
   }

   @Test void resolveCreateUnderParentSucceeds() throws Exception {
      when(folderGateway.folderExists("Parent/NewFolder")).thenReturn(false);
      when(folderGateway.resolveInheritedOwner("Parent")).thenReturn(null);
      ScheduleFolderChangePlanRequest req =
         request("create a folder", List.of(createChange("Parent", "NewFolder")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals("Parent/NewFolder", plan.changes().get(0).property());
   }

   // -------------------------------------------------------------------------
   // rename
   // -------------------------------------------------------------------------

   @Test void resolveRenameThrowsWhenNewPathMissing() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_RENAME);
      change.setPath("A");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("newPath"));
   }

   @Test void resolveRenameThrowsOnRootPath() {
      ScheduleFolderChangePlanRequest req = request("task", List.of(renameChange("/", "B")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("root"));
   }

   @Test void resolveRenameThrowsWhenNewPathResolvesToRoot() {
      ScheduleFolderChangePlanRequest req = request("task", List.of(renameChange("A", "/")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("root"));
   }

   @Test void resolveRenameThrowsOnLeafOutsideTheEmWhitelist() {
      for(String newPath : List.of("QA-FD2\\x", "Parent/QA-FD2\"q%<", "B%")) {
         ScheduleFolderChangePlanRequest req = request("task", List.of(renameChange("A", newPath)));

         IllegalArgumentException ex =
            assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user), newPath);
         assertTrue(ex.getMessage().contains("newPath"), newPath);
         assertTrue(ex.getMessage().contains("not allowed"), newPath);
      }
   }

   @Test void resolveRenameThrowsWhenSourceDoesNotExist() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(null);
      ScheduleFolderChangePlanRequest req = request("task", List.of(renameChange("A", "B")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("no schedule-task folder exists"));
   }

   @Test void resolveRenameThrowsWhenNewPathAlreadyExists() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("B")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("task", List.of(renameChange("A", "B")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("already exists"));
   }

   @Test void resolveRenameSucceeds() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("B")).thenReturn(false);
      ScheduleFolderChangePlanRequest req = request("rename a folder", List.of(renameChange("A", "B")));

      ResolvedPlan plan = service.resolve(req, user);

      PlanChange change = plan.changes().get(0);
      assertEquals("A", change.property());
      assertNotNull(change.currentValue());
      assertNotNull(change.proposedValue());
      assertEquals("low", change.risk());
   }

   // -------------------------------------------------------------------------
   // move
   // -------------------------------------------------------------------------

   @Test void resolveMoveThrowsWhenTargetPathMissing() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE);
      change.setPath("A");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("targetPath"));
   }

   @Test void resolveMoveThrowsOnRootSourcePath() {
      ScheduleFolderChangePlanRequest req = request("task", List.of(moveChange("/", "Target")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("root"));
   }

   // §6.2: moving something TO the top level (targetPath="/") is legitimate and must remain
   // allowed -- the root guard applies only to `path`, never to a move's `targetPath`.
   @Test void resolveMoveToRootTargetSucceeds() throws Exception {
      when(folderGateway.findFolder("A/B")).thenReturn(new AssetFolder());
      ScheduleFolderChangePlanRequest req = request("move to root", List.of(moveChange("A/B", "/")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(1, plan.changes().size());
   }

   // §6.1's own load-bearing finding: a folder cannot be moved into itself or a descendant.
   @Test void resolveMoveThrowsWhenTargetIsSelf() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("A")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("task", List.of(moveChange("A", "A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("itself"));
   }

   @Test void resolveMoveThrowsWhenTargetIsDescendant() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("A/B")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("task", List.of(moveChange("A", "A/B")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("descendant"));
   }

   // §6.1's own load-bearing finding: the underlying Java primitive's raw string-prefix guard
   // ALSO false-positives on a true sibling ("A" vs "AB/X") -- this plan service's own guard must
   // NOT reproduce that bug; moving "A" into "AB" (an unrelated sibling) must succeed.
   @Test void resolveMoveToUnrelatedSiblingWithSharedPrefixSucceeds() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("AB")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("move", List.of(moveChange("A", "AB")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(1, plan.changes().size());
   }

   @Test void resolveMoveThrowsWhenTargetDoesNotExist() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("Target")).thenReturn(false);
      ScheduleFolderChangePlanRequest req = request("task", List.of(moveChange("A", "Target")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("targetPath"));
   }

   @Test void resolveMoveSucceeds() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("Target")).thenReturn(true);
      ScheduleFolderChangePlanRequest req = request("move a folder", List.of(moveChange("A", "Target")));

      ResolvedPlan plan = service.resolve(req, user);

      PlanChange change = plan.changes().get(0);
      assertEquals("A", change.property());
      assertEquals("low", change.risk());
   }

   // -------------------------------------------------------------------------
   // moveTask (bug #76841)
   // -------------------------------------------------------------------------

   @Test void resolveMoveTaskThrowsWhenTaskIdMissing() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE_TASK);
      change.setTargetPath("Target");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("taskId"));
   }

   @Test void resolveMoveTaskThrowsWhenTargetPathMissing() {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE_TASK);
      change.setTaskId("task1");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("targetPath"));
   }

   @Test void resolveMoveTaskThrowsWhenPathFieldPresent() {
      ScheduleFolderChangeRequest change = moveTaskChange("task1", "Target");
      change.setPath("SomeFolder");
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("path"));
   }

   @Test void resolveMoveTaskThrowsWhenForcePresent() {
      ScheduleFolderChangeRequest change = moveTaskChange("task1", "Target");
      change.setForce(true);
      ScheduleFolderChangePlanRequest req = request("task", List.of(change));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("force"));
   }

   @Test void resolveMoveTaskThrowsWhenTaskDoesNotExist() throws Exception {
      when(folderGateway.taskExists("missing")).thenReturn(false);
      ScheduleFolderChangePlanRequest req =
         request("task", List.of(moveTaskChange("missing", "Target")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("taskId"));
      assertTrue(ex.getMessage().contains("missing"));
   }

   // The refute's own required addition: the target folder does NOT auto-create for a task move
   // (ScheduleTaskFolderService's own moveTask helper silently updates the task's path even when
   // the folder was never registered) -- this must be refused at plan time, mirroring resolveMove.
   @Test void resolveMoveTaskThrowsWhenTargetDoesNotExist() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(false);
      ScheduleFolderChangePlanRequest req =
         request("task", List.of(moveTaskChange("task1", "Target")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("targetPath"));
   }

   // Moving a task to the top level (targetPath="/") is legitimate and must not require the root
   // folder to "exist" -- mirrors resolveMove's own root-target exception.
   @Test void resolveMoveTaskToRootTargetSucceeds() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      ScheduleFolderChangePlanRequest req =
         request("move task to root", List.of(moveTaskChange("task1", "/")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(1, plan.changes().size());
   }

   @Test void resolveMoveTaskSucceeds() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      ScheduleFolderChangePlanRequest req =
         request("move a task", List.of(moveTaskChange("task1", "Target")));

      ResolvedPlan plan = service.resolve(req, user);

      PlanChange change = plan.changes().get(0);
      assertEquals("task1", change.property());
      assertEquals("low", change.risk());
   }

   // Bug #78958: the destination and the task's live folder are part of the hashed plan.
   @Test void resolveMoveTaskPlanHashDiffersForDifferentTargetPath() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("A")).thenReturn(true);
      when(folderGateway.folderExists("B")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old");

      ResolvedPlan a = service.resolve(request("t", List.of(moveTaskChange("task1", "A"))), user);
      ResolvedPlan b = service.resolve(request("t", List.of(moveTaskChange("task1", "B"))), user);

      assertNotEquals(a.planHash(), b.planHash());
   }

   @Test void resolveMoveTaskPlanHashDiffersWhenTaskCurrentPathChanges() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old", "Elsewhere");

      ResolvedPlan first = service.resolve(request("t", List.of(moveTaskChange("task1", "Target"))), user);
      ResolvedPlan second = service.resolve(request("t", List.of(moveTaskChange("task1", "Target"))), user);

      assertNotEquals(first.planHash(), second.planHash());
   }

   @Test void resolveMoveTaskPlanHashIgnoresTargetPathSpelling() throws Exception {
      when(folderGateway.taskExists("task1")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.getTaskPath("task1")).thenReturn("Old");

      ResolvedPlan plain = service.resolve(request("t", List.of(moveTaskChange("task1", "Target"))), user);
      ResolvedPlan slashed = service.resolve(request("t", List.of(moveTaskChange("task1", " /Target"))), user);

      assertEquals(plain.planHash(), slashed.planHash());
   }

   @Test void resolveMoveTaskAndFolderMoveOfTheSameLiteralIdentifierAreNotTreatedAsDuplicates() throws Exception {
      when(folderGateway.taskExists("A")).thenReturn(true);
      when(folderGateway.folderExists("Target")).thenReturn(true);
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());

      ScheduleFolderChangePlanRequest req = request(
         "task", List.of(moveTaskChange("A", "Target"), moveChange("A", "Target")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(2, plan.changes().size());
   }

   // -------------------------------------------------------------------------
   // delete
   // -------------------------------------------------------------------------

   @Test void resolveDeleteThrowsOnRootPath() {
      ScheduleFolderChangePlanRequest req = request("task", List.of(deleteChange("/")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("root"));
   }

   @Test void resolveDeleteThrowsWhenFolderDoesNotExist() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(null);
      ScheduleFolderChangePlanRequest req = request("task", List.of(deleteChange("A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("no schedule-task folder exists"));
   }

   @Test void resolveDeleteThrowsWhenNonEmptyWithoutForce() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(3);
      ScheduleFolderChangePlanRequest req = request("task", List.of(deleteChange("A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("force"));
      assertTrue(ex.getMessage().contains("3"));
   }

   @Test void resolveDeleteSucceedsWhenNonEmptyWithForceAndReportsHighRisk() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(3);
      ScheduleFolderChangePlanRequest req = request("delete", List.of(deleteChangeForce("A")));

      ResolvedPlan plan = service.resolve(req, user);

      PlanChange change = plan.changes().get(0);
      assertEquals("high", change.risk());
      assertNull(change.proposedValue());
   }

   @Test void resolveDeleteSucceedsWhenEmptyWithoutForceAndReportsLowRisk() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(0);
      ScheduleFolderChangePlanRequest req = request("delete", List.of(deleteChange("A")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals("low", plan.changes().get(0).risk());
      // no stub says the owner is inherited, so this empty folder does not prove an exact undo
      assertTrue(plan.requiresStorageBackup());
   }

   @Test void resolveDeleteThrowsWhenAnOutsideTaskWaitsOnAContainedTask() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(1);
      when(folderGateway.listContainedTaskIds("A")).thenReturn(List.of("admin:T1"));
      when(folderGateway.findWaitingTask(eq(List.of("admin:T1")), any()))
         .thenReturn(new AdminScheduleFolderGateway.WaitingTask("admin:W", "admin:T1"));
      ScheduleFolderChangePlanRequest req = request("delete", List.of(deleteChangeForce("A")));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.resolve(req, user));
      assertTrue(ex.getMessage().contains("changes[0].path"));
      assertTrue(ex.getMessage().contains("admin:W"));
      assertTrue(ex.getMessage().contains("waits on \"admin:T1\""));
   }

   @Test void resolveDeleteIgnoresWaitersTheGatewayDoesNotReport() throws Exception {
      // a waiter inside the same folder is filtered by the gateway (findWaitingTask returns null)
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(2);
      when(folderGateway.listContainedTaskIds("A")).thenReturn(List.of("admin:T1", "admin:W"));

      ResolvedPlan plan = service.resolve(request("delete", List.of(deleteChangeForce("A"))), user);

      assertEquals("high", plan.changes().get(0).risk());
   }

   @Test void resolveDeletePassesTasksDeletedByAnEarlierFolderDeleteAsDeletedEarlier()
      throws Exception
   {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.findFolder("B")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks(any())).thenReturn(1);
      when(folderGateway.listContainedTaskIds("A")).thenReturn(List.of("admin:W"));
      when(folderGateway.listContainedTaskIds("B")).thenReturn(List.of("admin:T1"));

      service.resolve(request("delete", List.of(deleteChangeForce("A"), deleteChangeForce("B"))),
                      user);

      verify(folderGateway).findWaitingTask(eq(List.of("admin:T1")),
                                            argThat(s -> s.contains("admin:W")));
   }

   // -------------------------------------------------------------------------
   // Bug #81072: snapshot decision of a folder delete (exact undo = recreate the leaf)
   // -------------------------------------------------------------------------

   private void stubEmptyFolder(int childEntries, boolean grant, boolean ownerInherited)
      throws Exception
   {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(0);
      when(folderGateway.countChildEntries("A")).thenReturn(childEntries);
      when(folderGateway.hasExplicitFolderPermission("A")).thenReturn(grant);
      when(folderGateway.isOwnerInherited("A")).thenReturn(ownerInherited);
   }

   private ResolvedPlan resolveDelete() throws Exception {
      return service.resolve(request("delete", List.of(deleteChange("A"))), user);
   }

   @Test void emptyFolderDeleteSkipsTheSnapshotWhenAllFourConditionsHold() throws Exception {
      stubEmptyFolder(0, false, true);

      assertFalse(resolveDelete().requiresStorageBackup());
   }

   @Test void emptyFolderDeleteKeepsTheSnapshotWhenAnySubfolderRemains() throws Exception {
      // containedTaskCount is 0 (only an empty subfolder), but the recursive delete removes that
      // subfolder and the rollback recreates only the leaf
      stubEmptyFolder(1, false, true);

      assertTrue(resolveDelete().requiresStorageBackup());
   }

   @Test void emptyFolderDeleteKeepsTheSnapshotWhenTheFolderHasAnExplicitGrant() throws Exception {
      stubEmptyFolder(0, true, true);

      assertTrue(resolveDelete().requiresStorageBackup());
   }

   @Test void emptyFolderDeleteKeepsTheSnapshotWhenTheOwnerIsNotInherited() throws Exception {
      stubEmptyFolder(0, false, false);

      assertTrue(resolveDelete().requiresStorageBackup());
   }

   @Test void nonEmptyFolderDeleteKeepsTheSnapshot() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(2);
      when(folderGateway.countChildEntries("A")).thenReturn(2);
      when(folderGateway.isOwnerInherited("A")).thenReturn(true);

      assertTrue(service.resolve(request("delete", List.of(deleteChangeForce("A"))), user)
                    .requiresStorageBackup());
   }

   @Test void aSkippableDeleteMixedWithAKeepVerbKeepsTheSnapshot() throws Exception {
      stubEmptyFolder(0, false, true);
      when(folderGateway.findFolder("B")).thenReturn(new AssetFolder());
      when(folderGateway.folderExists("C")).thenReturn(false);

      assertTrue(service.resolve(request("mixed",
         List.of(deleteChange("A"), renameChange("B", "C"))), user).requiresStorageBackup());
   }

   /** The delete removes what the same plan creates under it, and the rollback recreates only A. */
   @Test void aCreateUnderTheDeletedFolderInTheSamePlanKeepsTheSnapshot() throws Exception {
      stubEmptyFolder(0, false, true);
      when(folderGateway.folderExists("A/B")).thenReturn(false);

      assertTrue(service.resolve(request("mixed",
         List.of(createChange("A", "B"), deleteChange("A"))), user).requiresStorageBackup());
      assertTrue(service.resolve(request("mixed",
         List.of(deleteChange("A"), createChange("A", "B"))), user).requiresStorageBackup());
   }

   @Test void aSkippableDeleteMixedWithACreateSkipsTheSnapshot() throws Exception {
      stubEmptyFolder(0, false, true);
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);

      assertFalse(service.resolve(request("mixed",
         List.of(createChange(null, "NewFolder"), deleteChange("A"))), user)
                     .requiresStorageBackup());
   }

   @Test void renameMoveAndMoveTaskKeepTheSnapshot() throws Exception {
      lenient().when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      lenient().when(folderGateway.folderExists("B")).thenReturn(false);
      lenient().when(folderGateway.findFolder("T")).thenReturn(new AssetFolder());
      lenient().when(folderGateway.folderExists("T")).thenReturn(true);
      lenient().when(folderGateway.taskExists("task1")).thenReturn(true);
      lenient().when(folderGateway.getTaskPath("task1")).thenReturn("/");

      assertTrue(service.resolve(request("r", List.of(renameChange("A", "B"))), user)
                    .requiresStorageBackup());
      assertTrue(service.resolve(request("m", List.of(moveChange("A", "T"))), user)
                    .requiresStorageBackup());
      assertTrue(service.resolve(request("mt", List.of(moveTaskChange("task1", "T"))), user)
                    .requiresStorageBackup(),
                 "moveTask stays out of this change: setScheduleTask resets the task permission");
   }

   @Test void deleteHashChangesWithEachHiddenSnapshotInput() throws Exception {
      stubEmptyFolder(0, false, true);
      String base = resolveDelete().planHash();

      stubEmptyFolder(0, false, true);
      assertEquals(base, resolveDelete().planHash());

      stubEmptyFolder(1, false, true);
      String childEntries = resolveDelete().planHash();
      stubEmptyFolder(0, true, true);
      String grant = resolveDelete().planHash();
      stubEmptyFolder(0, false, false);
      String owner = resolveDelete().planHash();

      assertEquals(4, new java.util.HashSet<>(List.of(base, childEntries, grant, owner)).size(),
                   "each input of the snapshot decision must be part of the plan hash");
   }

   @Test void resolveMixedCreateAndDeleteKeepsStorageBackup() throws Exception {
      when(folderGateway.folderExists("NewFolder")).thenReturn(false);
      when(folderGateway.resolveInheritedOwner("/")).thenReturn(null);
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(0);
      ScheduleFolderChangePlanRequest req = request(
         "mixed", List.of(createChange(null, "NewFolder"), deleteChange("A")));

      ResolvedPlan plan = service.resolve(req, user);

      assertEquals(2, plan.changes().size());
      assertTrue(plan.requiresStorageBackup());
   }

   // -------------------------------------------------------------------------
   // hash stability
   // -------------------------------------------------------------------------

   @Test void hashIsStableForIdenticalRequests() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(0);

      ResolvedPlan first = service.resolve(request("delete", List.of(deleteChange("A"))), user);
      ResolvedPlan second = service.resolve(request("delete", List.of(deleteChange("A"))), user);

      assertEquals(first.planHash(), second.planHash());
   }

   @Test void hashIsUnaffectedByDifferentTaskStrings() throws Exception {
      when(folderGateway.findFolder("A")).thenReturn(new AssetFolder());
      when(folderGateway.countContainedTasks("A")).thenReturn(0);

      ResolvedPlan first = service.resolve(request("delete folder A", List.of(deleteChange("A"))), user);
      ResolvedPlan second = service.resolve(request("remove folder A", List.of(deleteChange("A"))), user);

      assertEquals(first.planHash(), second.planHash());
   }

   // -------------------------------------------------------------------------
   // helpers
   // -------------------------------------------------------------------------

   private static ScheduleFolderChangePlanRequest request(
      String task, List<ScheduleFolderChangeRequest> changes)
   {
      ScheduleFolderChangePlanRequest req = new ScheduleFolderChangePlanRequest();
      req.setTask(task);
      req.setChanges(changes);
      return req;
   }

   private static ScheduleFolderChangeRequest createChange(String parentPath, String folderName) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_CREATE);
      change.setParentPath(parentPath);
      change.setFolderName(folderName);
      return change;
   }

   private static ScheduleFolderChangeRequest renameChange(String path, String newPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_RENAME);
      change.setPath(path);
      change.setNewPath(newPath);
      return change;
   }

   private static ScheduleFolderChangeRequest moveChange(String path, String targetPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE);
      change.setPath(path);
      change.setTargetPath(targetPath);
      return change;
   }

   private static ScheduleFolderChangeRequest moveTaskChange(String taskId, String targetPath) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_MOVE_TASK);
      change.setTaskId(taskId);
      change.setTargetPath(targetPath);
      return change;
   }

   private static ScheduleFolderChangeRequest deleteChange(String path) {
      ScheduleFolderChangeRequest change = new ScheduleFolderChangeRequest();
      change.setVerb(ScheduleFolderChangeRequest.VERB_DELETE);
      change.setPath(path);
      return change;
   }

   private static ScheduleFolderChangeRequest deleteChangeForce(String path) {
      ScheduleFolderChangeRequest change = deleteChange(path);
      change.setForce(true);
      return change;
   }

   // -------------------------------------------------------------------------
   // bug #80007: a rename/move landing path counts toward the per-submission duplicate rule
   // -------------------------------------------------------------------------

   private void assertDuplicateOfN(List<ScheduleFolderChangeRequest> changes) {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.resolve(request("task", changes), user));
      assertTrue(ex.getMessage().contains("duplicate") && ex.getMessage().contains("\"N\""),
                 ex.getMessage());
   }

   private void stubFolders(String... paths) throws Exception {
      for(String p : paths) {
         lenient().when(folderGateway.findFolder(p)).thenReturn(new AssetFolder());
      }
   }

   @Test void renameThenCreateOfTheSamePathIsRefused() throws Exception {
      stubFolders("A");
      assertDuplicateOfN(List.of(renameChange("A", "N"), createChange("/", "N")));
   }

   @Test void createThenRenameToTheSamePathIsRefused() throws Exception {
      stubFolders("A");
      assertDuplicateOfN(List.of(createChange("/", "N"), renameChange("A", "N")));
   }

   @Test void twoRenamesToTheSamePathAreRefused() throws Exception {
      stubFolders("A", "B");
      assertDuplicateOfN(List.of(renameChange("A", "N"), renameChange("B", "N")));
   }

   @Test void twoMovesLandingOnTheSamePathAreRefused() throws Exception {
      stubFolders("X/N", "Y/N");
      lenient().when(folderGateway.folderExists("T")).thenReturn(true);
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.resolve(request("task",
            List.of(moveChange("X/N", "T"), moveChange("Y/N", "T"))), user));
      assertTrue(ex.getMessage().contains("duplicate") && ex.getMessage().contains("\"T/N\""),
                 ex.getMessage());
   }

   @Test void moveThenCreateOfTheSameLandingPathIsRefused() throws Exception {
      stubFolders("X/N");
      lenient().when(folderGateway.folderExists("T")).thenReturn(true);
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.resolve(request("task",
            List.of(moveChange("X/N", "T"), createChange("T", "N"))), user));
      assertTrue(ex.getMessage().contains("duplicate") && ex.getMessage().contains("\"T/N\""),
                 ex.getMessage());
   }

   @Test void renameAloneAndCreateAloneStillPlan() throws Exception {
      stubFolders("A");
      assertEquals(1, service.resolve(request("task", List.of(renameChange("A", "N"))), user)
         .changes().size());
      assertEquals(1, service.resolve(request("task", List.of(createChange("/", "N"))), user)
         .changes().size());
   }

   @Test void noOpRenameDoesNotClaimTheTargetTwice() throws Exception {
      stubFolders("A");
      assertEquals(1, service.resolve(request("task", List.of(renameChange("A", "A"))), user)
         .changes().size());
   }
}
