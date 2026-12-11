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

import inetsoft.sree.schedule.BatchAction;
import inetsoft.sree.schedule.CompletionCondition;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleCondition;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.User;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskScope;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.AddParameterDialogModel;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ScheduleActionModel;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.admin.schedule.model.ScheduleConditionModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskDialogModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskList;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.admin.schedule.model.TaskOptionsPaneModel;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import inetsoft.uql.util.XSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82413: the non-admin dashboard schedule task service. Pins that a task is owned by the
 * caller only, that another user's task is never listed, changed or deleted, that the Schedule
 * permissions and schedule options are evaluated for the real user, and the time conditions built
 * from the plugin's request.
 */
@Tag("core")
class WizScheduleServiceTest {
   private MockedStatic<XSessionService> sessionStatic;

   /** A principal registers itself with the session service when it is built. */
   @BeforeEach
   void mockSessionService() {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));
   }

   @AfterEach
   void closeSessionService() {
      sessionStatic.close();
   }

   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID ALICE = new IdentityID("alice", ORG);

   @Test
   void createStoresATaskOwnedByTheCallerWithTheEmailActionDefaults() throws Exception {
      Fixture f = new Fixture(BOB);

      TaskView view = f.service.create(daily("Weekly sales"), f.wiz, "http://h/sree/");

      ArgumentCaptor<ScheduleTask> stored = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(eq("bob~;~org1:Weekly sales"), stored.capture(), isNull(),
                                        any());
      ScheduleTask task = stored.getValue();
      assertEquals(BOB, task.getOwner());
      assertTrue(task.isEnabled());
      assertEquals(1, task.getConditionCount());
      ViewsheetAction action = (ViewsheetAction) task.getAction(0);
      assertEquals("a@x.com,b@x.com", action.getEmails());
      assertEquals("Excel", action.getFileFormat());
      assertArrayEquals(new String[] { "(Home)" }, action.getBookmarks());
      assertEquals(AssetEntry.createAssetEntry(action.getViewsheet()).getPath(), "Sales/Overview");
      assertEquals("Weekly sales", view.name());
      assertEquals("Sales/Overview", view.path());
      assertEquals(List.of("a@x.com", "b@x.com"), view.to());
   }

   @Test
   void theScheduleOptionsAreEvaluatedForTheRealUser() throws Exception {
      Fixture f = new Fixture(BOB);

      f.service.create(daily("t"), f.wiz, "u/");

      ArgumentCaptor<Principal> forConditions = ArgumentCaptor.forClass(Principal.class);
      ArgumentCaptor<Principal> forAction = ArgumentCaptor.forClass(Principal.class);
      // the save checks the task before it stores it and again when it stores it
      verify(f.tasks, atLeastOnce()).sanitizeConditions(any(ScheduleTask.class),
                                                        any(ScheduleTask.class),
                                                        forConditions.capture());
      verify(f.tasks, atLeastOnce()).sanitizeAction(any(), any(), forAction.capture());
      assertTrue(forConditions.getAllValues().stream().allMatch(java.util.Objects::nonNull));
      assertTrue(forAction.getAllValues().stream().allMatch(java.util.Objects::nonNull));
      verify(f.tasks, atLeastOnce()).createTask(any(), isNull(), eq("u/"),
         any(), eq(ScheduleTaskScope.OWN), anyBoolean());
      assertNotNull(forConditions.getValue());
      assertNotNull(forAction.getValue());
   }

   @Test
   void aUserWhoMayNotDeliverByEmailGetsAnErrorNotAnEmptyTask() throws Exception {
      Fixture f = new Fixture(BOB);
      // what sanitizeAction does for a user without the emailDelivery option
      doAnswer(inv -> {
         ((ViewsheetAction) inv.getArgument(0)).setEmails(null);
         return null;
      }).when(f.tasks).sanitizeAction(any(), any(), any());

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(daily("t"), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("email"));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void aUserWhoMayNotSetATimeGetsAnErrorWhenTheConditionIsDiscarded() throws Exception {
      Fixture f = new Fixture(BOB);
      // what sanitizeConditions does to a run-once condition without the startTime option
      doAnswer(inv -> {
         ((ScheduleTask) inv.getArgument(0)).removeCondition(0);
         return null;
      }).when(f.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());

      TaskRequest once = new TaskRequest("t", "Sales/Overview", null, null, null, "once", null,
                                         "2030-01-01T08:30", null, null, null, null, null,
                                         List.of("a@x.com"), null, null, null, null, null, null);
      assertThrows(SecurityException.class, () -> f.service.create(once, f.wiz, "u/"));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void noScheduleAccessMeansNothingIsReadOrWritten() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.engine.checkPermission(any(), eq(ResourceType.PORTAL_TAB), eq("Schedule"),
                                    any(ResourceAction.class)))
         .thenReturn(false);

      assertThrows(SecurityException.class, () -> f.service.create(daily("t"), f.wiz, "u/"));
      assertThrows(SecurityException.class, () -> f.service.list(null, null, null, null, f.wiz));
      assertThrows(SecurityException.class, () -> f.service.get("t", null, f.wiz));
      assertThrows(SecurityException.class, () -> f.service.update("t", daily("t"), f.wiz, "u/"));
      assertThrows(SecurityException.class, () -> f.service.delete("t", f.wiz));
      assertThrows(SecurityException.class, () -> f.service.getFormatOptions(f.wiz));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void anExistingTaskIsNeverOverwritten() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("t", BOB));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(daily("t"), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("already exists"));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void listShowsOnlyTheCallersOwnDashboardTasks() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      ScheduleTask noDashboard = new ScheduleTask();
      noDashboard.setName("plain");
      noDashboard.setOwner(BOB);
      when(f.manager.getScheduleTasks(any(Principal.class)))
         .thenReturn(new Vector<>(List.of(mine, theirs, noDashboard)));
      // the portal lists the caller's two tasks; the task of the other user is not listed for them
      f.portalLists(mine, noDashboard);

      List<TaskView> views = f.service.list(null, null, null, null, f.wiz);

      assertEquals(List.of("mine", "plain"), views.stream().map(TaskView::name).toList());
      TaskView plain = views.get(1);
      assertEquals("bob", plain.owner());
      assertTrue(plain.ownerIsYou());
      assertEquals("/", plain.folder());
      // a task without a dashboard action is listed, with no dashboard fields
      assertNull(plain.path());
      assertEquals(List.of(), plain.actions());
   }

   @Test
   void listAsksThePortalAsTheRealUserNotAsTheWizPrincipal() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      f.portalLists(mine);

      f.service.list(null, null, null, null, f.wiz);

      ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
      verify(f.scheduleService).getScheduleTaskList(eq(""), eq(""), isNull(), asked.capture());
      assertNotNull(asked.getValue());
      assertEquals(f.wiz.getName(), asked.getValue().getName());
      // the portal filter sees the same real user
      verify(f.scheduleService).filterPortalVisible(any(ScheduleTaskList.class),
                                                    same(asked.getValue()));
   }

   @Test
   void listShowsTheTasksOfOtherOwnersThePortalListsAndFiltersThemByOwner() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      ScheduleTask shared = task("shared", ALICE);
      f.portalLists(mine, shared);

      List<TaskView> all = f.service.list(null, null, null, null, f.wiz);

      assertEquals(List.of("mine", "shared"), all.stream().map(TaskView::name).toList());
      assertFalse(all.get(1).ownerIsYou());
      assertEquals("alice", all.get(1).owner());

      assertEquals(List.of("shared"), f.service.list(null, null, null, "alice", f.wiz).stream()
         .map(TaskView::name).toList());
      assertEquals(List.of("shared"), f.service.list(null, null, null, "alice~;~org1", f.wiz)
         .stream().map(TaskView::name).toList());
      assertEquals(List.of("mine"), f.service.list(null, null, null, "bob", f.wiz).stream()
         .map(TaskView::name).toList());
   }

   @Test
   void listFiltersByDashboardOnAnyActionOfTheTask() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask sales = task("sales", BOB);
      ScheduleTask other = task("other", BOB);
      ((ViewsheetAction) other.getAction(0)).setViewsheet(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "Other/Board", null, ORG)
                                                             .toIdentifier());
      f.portalLists(sales, other);

      List<TaskView> views = f.service.list("Sales/Overview", null, null, null, f.wiz);

      assertEquals(List.of("sales"), views.stream().map(TaskView::name).toList());
   }

   @Test
   void listOfAFolderAsksThePortalForThatFolderOnly() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.folders.checkFolderExists("Reports/Daily")).thenReturn(true);
      f.portalLists(task("mine", BOB));

      f.service.list(null, null, "/Reports/Daily/", null, f.wiz);

      ArgumentCaptor<AssetEntry> parent = ArgumentCaptor.forClass(AssetEntry.class);
      verify(f.scheduleService).getScheduleTaskList(eq(""), eq(""), parent.capture(), any());
      assertEquals("Reports/Daily", parent.getValue().getPath());
      assertEquals(AssetEntry.Type.SCHEDULE_TASK_FOLDER, parent.getValue().getType());
   }

   @Test
   void listOfTheRootFolderNeedsNoFolderLookup() throws Exception {
      Fixture f = new Fixture(BOB);
      f.portalLists(task("mine", BOB));

      f.service.list(null, null, "/", null, f.wiz);

      ArgumentCaptor<AssetEntry> parent = ArgumentCaptor.forClass(AssetEntry.class);
      verify(f.scheduleService).getScheduleTaskList(eq(""), eq(""), parent.capture(), any());
      assertEquals("/", parent.getValue().getPath());
      verify(f.folders, never()).checkFolderExists(anyString());
   }

   @Test
   void aMissingOrUnreadableFolderIsRefusedTheSameWayAndListsNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      f.portalLists(task("mine", BOB));
      when(f.folders.checkFolderExists("Reports")).thenReturn(true);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER), eq("Reports"),
                                    eq(ResourceAction.READ))).thenReturn(false);

      // a folder that does not exist would make the portal list every task of the server
      for(String folder : new String[] { "Missing", "Reports" }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.list(null, null, folder, null, f.wiz), folder);
         assertTrue(e.getMessage().contains("that you can read"), e.getMessage());
      }

      assertThrows(IllegalArgumentException.class,
                   () -> f.service.list(null, null, "a/../b", null, f.wiz));
      verify(f.scheduleService, never()).getScheduleTaskList(anyString(), anyString(), any(),
                                                              any());
   }

   @Test
   void listNeedsTheScheduleTab() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.engine.checkPermission(any(), eq(ResourceType.PORTAL_TAB), eq("Schedule"),
                                    any(ResourceAction.class))).thenReturn(false);

      assertThrows(SecurityException.class,
                   () -> f.service.list(null, null, null, null, f.wiz));
      assertThrows(SecurityException.class, () -> f.service.get("mine", null, f.wiz));
   }

   @Test
   void getReadsAVisibleTaskOfAnotherOwnerInFull() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      theirs.setTimeZone("Europe/Berlin");
      theirs.setDeleteIfNoMoreRun(true);
      theirs.setStartDate(Date.from(Instant.parse("2026-12-01T10:00:00Z")));
      f.store(theirs);
      f.portalShows(theirs, true);
      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(false);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK),
                                    eq(theirs.getTaskId()), eq(ResourceAction.WRITE)))
         .thenReturn(false);

      TaskView view = f.service.get("theirs", "alice", f.wiz);

      assertEquals("theirs", view.name());
      assertEquals("alice", view.owner());
      assertFalse(view.ownerIsYou());
      assertFalse(view.editable());
      assertNotNull(view.options());
      assertTrue(view.options().deleteIfNotScheduled());
      assertEquals("Europe/Berlin", view.options().timeZone());
      assertEquals("2026-12-01", view.options().startFrom());
      assertNull(view.options().stopOn());
   }

   @Test
   void aTaskOfAnotherOwnerIsEditableWithTheTaskWriteRightOrWhenThePortalLetsThemEditIt() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      f.store(theirs);
      f.portalShows(theirs, true);

      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(true);
      assertTrue(f.service.get("theirs", "alice", f.wiz).editable());

      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(false);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK),
                                    eq(theirs.getTaskId()), eq(ResourceAction.WRITE)))
         .thenReturn(true);
      assertTrue(f.service.get("theirs", "alice", f.wiz).editable());
   }

   @Test
   void aTaskThePortalDoesNotListForTheCallerIsNotFoundOnARead() {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      f.store(theirs);
      f.portalShows(theirs, false);

      IllegalArgumentException hidden = assertThrows(IllegalArgumentException.class,
         () -> f.service.get("theirs", "alice", f.wiz));
      IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
         () -> f.service.get("nothing", "alice", f.wiz));
      // a hidden task and a missing one read alike
      assertEquals(hidden.getMessage().replace("theirs", "x"),
                   missing.getMessage().replace("nothing", "x"));
   }

   @Test
   void anOwnerKeyOfAnotherOrganizationIsRefusedBeforeAnyLookup() {
      Fixture f = new Fixture(BOB);
      IdentityID foreign = new IdentityID("alice", "org2");
      ScheduleTask theirs = task("theirs", foreign);
      f.store(theirs);
      f.portalShows(theirs, true);
      clearInvocations(f.manager);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.get("theirs", foreign.convertToKey(), f.wiz));

      assertTrue(e.getMessage().contains("'owner'") &&
                 e.getMessage().contains("another organization"), e.getMessage());
      verify(f.manager, never()).getScheduleTask(anyString());
      // a key of the caller's own organization and a plain user name still resolve
      ScheduleTask same = task("same", ALICE);
      f.store(same);
      f.portalShows(same, true);
      assertEquals("same", f.service.get("same", ALICE.convertToKey(), f.wiz).name());
      assertEquals("same", f.service.get("same", "alice", f.wiz).name());
   }

   @Test
   void aTaskInAFolderTheCallerCannotReadIsNotFoundOnARead() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      theirs.setPath("Secret");
      f.store(theirs);
      f.portalShows(theirs, true);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER), eq("Secret"),
                                    eq(ResourceAction.READ))).thenReturn(false);

      assertThrows(IllegalArgumentException.class,
                   () -> f.service.get("theirs", "alice", f.wiz));
   }

   @Test
   void getWithoutAnOwnerReadsTheCallersOwnTaskAndReportsItsFolder() {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      mine.setPath("Reports/Daily");
      f.store(mine);
      f.portalShows(mine, true);

      TaskView view = f.service.get("mine", null, f.wiz);

      assertEquals("Reports/Daily", view.folder());
      assertTrue(view.ownerIsYou());
      assertTrue(view.editable());
      assertEquals("Sales/Overview", view.path());
   }

   @Test
   void formatOptionsAnnounceTheListV2Feature() {
      Fixture f = new Fixture(BOB);

      assertTrue(f.service.getFormatOptions(f.wiz).features().contains("list-v2"));
   }

   @Test
   void formatOptionsAnnounceTheOptionsFeature() {
      Fixture f = new Fixture(BOB);

      assertTrue(f.service.getFormatOptions(f.wiz).features().contains("options"));
   }

   @Test
   void anotherUsersTaskIsReportedAsNotFoundWhateverTheOperation() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("theirs", ALICE));
      // a name cannot reach another owner's id: the id is always built from the caller's key
      f.store(task("alice~;~org1:theirs", ALICE));

      for(String name : new String[] { "theirs", "alice~;~org1:theirs", "missing" }) {
         assertThrows(IllegalArgumentException.class, () -> f.service.get(name, null, f.wiz));
         assertThrows(IllegalArgumentException.class,
                      () -> f.service.update(name, daily(name), f.wiz, "u/"));
         assertThrows(IllegalArgumentException.class, () -> f.service.delete(name, f.wiz));
      }

      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void theCallerCanChangeAndDeleteOwnTask() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      TaskRequest change = new TaskRequest(null, null, null, "d", false, null, null, null, null,
                                           null, null, null, null, null, null, null, "new subject",
                                           null, "pdf", null);
      TaskView view = f.service.update("mine", change, f.wiz, "u/");

      assertFalse(view.enabled());
      assertEquals("PDF", view.format());
      assertEquals("new subject", view.subject());
      // the owner and the recipients are not touched by a change that does not carry them
      assertEquals(List.of("a@x.com"), view.to());
      verify(f.manager).setScheduleTask(eq("bob~;~org1:mine"), any(ScheduleTask.class), any(),
                                        any());

      f.service.delete("mine", f.wiz);
      verify(f.manager).removeScheduleTask("bob~;~org1:mine", f.wiz, true);
   }

   /**
    * Redmine #82615: a task the dashboard fields do not describe completely (here a second
    * action, a batch action) is changed through the Schedule tab's save like any other; the
    * actions the request does not name are kept.
    */
   @Test
   void aTaskWithMoreThanOneActionKeepsTheActionsTheRequestDoesNotName() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask two = task("two", BOB);
      BatchAction batch = new BatchAction();
      two.addAction(batch);
      f.store(two);

      TaskRequest change = new TaskRequest(null, null, null, null, null, null, null, null, null,
                                           null, null, null, null, null, null, null, "new subject",
                                           null, null, null);
      f.service.update("two", change, f.wiz, "u/");

      ArgumentCaptor<ScheduleTask> saved = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(eq("bob~;~org1:two"), saved.capture(), any(), any());
      assertEquals(2, saved.getValue().getActionCount());
      assertEquals("new subject", ((ViewsheetAction) saved.getValue().getAction(0)).getSubject());
      assertSame(batch, saved.getValue().getAction(1));

      f.service.delete("two", f.wiz);
      verify(f.manager).removeScheduleTask("bob~;~org1:two", f.wiz, true);
   }

   /** Redmine #82615: a task of the caller without a dashboard action gets one from a path. */
   @Test
   void aTaskWithoutADashboardActionGetsOneOnlyWhenAPathIsGiven() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask batchOnly = new ScheduleTask("batch");
      batchOnly.setOwner(BOB);
      batchOnly.addCondition(TimeCondition.at(8, 30, 0));
      batchOnly.addAction(new BatchAction());
      f.store(batchOnly);

      TaskRequest subjectOnly = new TaskRequest(null, null, null, null, null, null, null, null,
                                                null, null, null, null, null, null, null, null,
                                                "s", null, null, null);
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("batch", subjectOnly, f.wiz, "u/"));
      assertTrue(e.getMessage().contains("'path'"), e.getMessage());

      TaskRequest withPath = new TaskRequest(null, "Sales/Overview", null, null, null, null, null,
                                             null, null, null, null, null, null,
                                             List.of("a@x.com"), null, null, "s", null, null,
                                             null);
      f.service.update("batch", withPath, f.wiz, "u/");

      ArgumentCaptor<ScheduleTask> saved = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(eq("bob~;~org1:batch"), saved.capture(), any(), any());
      assertEquals(2, saved.getValue().getActionCount());
      assertTrue(saved.getValue().getAction(1) instanceof ViewsheetAction);
   }

   /** Redmine #82615: the editor model of another user's task is not found. */
   @Test
   void theEditorModelOfAnotherUsersTaskIsNotFound() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("theirs", ALICE));

      assertThrows(IllegalArgumentException.class,
                   () -> f.service.getEditorModel("theirs", f.wiz));
      verify(f.tasks, never()).getEditorModel(any(ScheduleTask.class), any());
   }

   /**
    * Bug #83320: a task shared with the caller's group is read, saved and removed by name and
    * owner, as the Schedule page allows; a bare name keeps meaning the caller's own task.
    */
   private ScheduleTask sharedWithBob(Fixture f) {
      ScheduleTask theirs = task("theirs", ALICE);
      f.store(theirs);
      f.portalShows(theirs, true);
      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(true);
      return theirs;
   }

   @Test
   void theEditorModelOfASharedTaskIsReadWithItsOwner() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = sharedWithBob(f);

      assertNotNull(f.service.getEditorModel("theirs", "alice", f.wiz));
      verify(f.tasks).getEditorModel(eq(theirs), any());

      IllegalArgumentException bare = assertThrows(IllegalArgumentException.class,
         () -> f.service.getEditorModel("theirs", f.wiz));
      assertTrue(bare.getMessage().contains("'owner'"), bare.getMessage());
   }

   @Test
   void aSharedTaskTheSettingKeepsFromTheCallerIsRefusedAndNamed() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = sharedWithBob(f);
      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(false);
      TaskRequest off = new TaskRequest(null, null, null, null, false, null, null, null, null,
                                        null, null, null, null, null, null, null, null, null,
                                        null, null);

      SecurityException read = assertThrows(SecurityException.class,
         () -> f.service.getEditorModel("theirs", "alice", f.wiz));
      SecurityException update = assertThrows(SecurityException.class,
         () -> f.service.update("theirs", "alice", off, f.wiz, "u/"));
      SecurityException delete = assertThrows(SecurityException.class,
         () -> f.service.delete("theirs", "alice", f.wiz));

      for(SecurityException e : List.of(read, update, delete)) {
         assertTrue(e.getMessage().contains("\"theirs\""), e.getMessage());
      }

      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void aSharedTaskTheCallerCannotSeeIsNotFoundWithItsOwner() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = task("theirs", ALICE);
      f.store(theirs);
      f.portalShows(theirs, false);

      assertThrows(IllegalArgumentException.class,
                   () -> f.service.getEditorModel("theirs", "alice", f.wiz));
      assertThrows(IllegalArgumentException.class,
                   () -> f.service.delete("theirs", "alice", f.wiz));
   }

   @Test
   void aSharedTaskIsSavedInThePermittedScopeAndKeepsItsOwner() throws Exception {
      Fixture f = new Fixture(BOB);
      sharedWithBob(f);
      TaskRequest off = new TaskRequest(null, null, null, null, false, null, null, null, null,
                                        null, null, null, null, null, null, null, null, null,
                                        null, null);

      f.service.update("theirs", "alice", off, f.wiz, "u/");

      ArgumentCaptor<ScheduleTaskEditorModel> sent =
         ArgumentCaptor.forClass(ScheduleTaskEditorModel.class);
      verify(f.tasks).saveTask(sent.capture(), eq("u/"),
                               any(), eq(false),
                               eq(ScheduleTaskScope.PERMITTED));
      assertEquals("alice~;~org1:theirs", sent.getValue().oldTaskName());
      // without it the save would resolve the name in bob's namespace and move the task
      assertEquals("alice", sent.getValue().options().owner());
      assertTrue(f.stored.containsKey("alice~;~org1:theirs"));
      assertFalse(f.stored.containsKey("bob~;~org1:theirs"));
   }

   @Test
   void anEditorSaveOfASharedTaskKeepsItsOwnerAndRefusesAnotherOne() throws Exception {
      Fixture f = new Fixture(BOB);
      sharedWithBob(f);
      ScheduleTaskEditorModel noOwner = ScheduleTaskEditorModel.builder()
         .taskName("theirs").oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .build();
      ScheduleTaskEditorModel stolen = ScheduleTaskEditorModel.builder().from(noOwner)
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).owner("bob").build())
         .build();

      f.service.saveEditorModel("theirs", "alice", null, noOwner, false, f.wiz, "u/");

      ArgumentCaptor<ScheduleTaskEditorModel> sent =
         ArgumentCaptor.forClass(ScheduleTaskEditorModel.class);
      verify(f.tasks).validateTask(sent.capture(), eq("u/"), any(), eq(false),
                                   eq(ScheduleTaskScope.PERMITTED));
      assertEquals("alice", sent.getValue().options().owner());
      assertEquals("alice~;~org1:theirs", sent.getValue().oldTaskName());

      SecurityException e = assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel("theirs", "alice", null, stolen, true, f.wiz, "u/"));
      assertTrue(e.getMessage().contains("cannot be changed"), e.getMessage());
      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   @Test
   void aSharedTaskIsRemovedWithItsOwnerAloneOrInABatch() throws Exception {
      Fixture f = new Fixture(BOB);
      sharedWithBob(f);
      listed(f, task("A", BOB));

      assertEquals("theirs", f.service.validateDelete("theirs", "alice", f.wiz).name());
      f.service.delete("theirs", "alice", f.wiz);
      verify(f.manager).removeScheduleTask("alice~;~org1:theirs", f.wiz, true);

      List<String> removed = f.service.deleteTasks(
         null, List.of(new WizScheduleService.TaskRef("A", null),
                       new WizScheduleService.TaskRef("theirs", "alice")), f.wiz);

      assertEquals(List.of("A", "theirs"), removed);
      verify(f.manager).removeScheduleTask("bob~;~org1:A", f.wiz, true);
      verify(f.manager, times(2)).removeScheduleTask("alice~;~org1:theirs", f.wiz, true);

      IllegalArgumentException both = assertThrows(IllegalArgumentException.class,
         () -> f.service.deleteTasks(List.of("A"),
            List.of(new WizScheduleService.TaskRef("theirs", "alice")), f.wiz));
      assertTrue(both.getMessage().contains("not both"), both.getMessage());
   }

   @Test
   void aBatchNamesTheSharedTaskTheSettingKeepsFromTheCaller() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = sharedWithBob(f);
      listed(f, task("A", BOB));
      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(false);

      SecurityException e = assertThrows(SecurityException.class, () -> f.service.deleteTasks(
         null, List.of(new WizScheduleService.TaskRef("A", null),
                       new WizScheduleService.TaskRef("theirs", "alice")), f.wiz));

      assertTrue(e.getMessage().contains("\"theirs\""), e.getMessage());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void changeableIsWhatTheWriteRoutesAcceptWhileEditableIsThePagesToggle() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask theirs = sharedWithBob(f);

      assertTrue(f.service.get("theirs", "alice", f.wiz).changeable());

      // the task Write right lets the page toggle the task, but the routes check canDeleteTask
      when(f.tasks.canDeleteTask(eq(theirs), any())).thenReturn(false);
      TaskView view = f.service.get("theirs", "alice", f.wiz);
      assertTrue(view.editable());
      assertFalse(view.changeable());
      assertTrue(WizScheduleService.FEATURES.contains("task-owner-write"));
   }

   /**
    * Redmine #82615: an editor model is saved over the caller's own task of that name, whatever
    * task and organization the model names, in the scope of the caller's own tasks.
    */
   @Test
   void anEditorSaveIsBoundToTheCallersOwnTask() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("alice~;~org1:theirs")
         .orgId("org2")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .build();

      f.service.saveEditorModel("mine", null, model, false, f.wiz, "u/");

      ArgumentCaptor<ScheduleTaskEditorModel> sent =
         ArgumentCaptor.forClass(ScheduleTaskEditorModel.class);
      verify(f.tasks).validateTask(sent.capture(), eq("u/"),
                                   any(), eq(false),
                                   eq(ScheduleTaskScope.OWN));
      assertEquals("bob~;~org1:mine", sent.getValue().oldTaskName());
      assertNull(sent.getValue().orgId());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   /**
    * Bug #83140: a user without Save to Disk who asks for it is refused, before anything is
    * stored; the dry run refuses too, and a task sent back as the editor read it passes.
    */
   private ScheduleTaskEditorModel saveToDiskModel(Fixture f, boolean saveToDisk) {
      GeneralActionModel.Builder action = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").saveToServerEnabled(saveToDisk);

      if(saveToDisk) {
         action.addServerFilePaths(ServerPathInfoModel.builder().path("/tmp/x").build());
      }

      GeneralActionModel built = action.build();
      ViewsheetAction sheet = new ViewsheetAction();
      sheet.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG).toIdentifier());
      f.itemOf.put(built, sheet);
      return ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .addActions(built)
         .build();
   }

   private void withoutSaveToDisk(Fixture f, ScheduleTaskEditorModel dropped) throws Exception {
      when(f.tasks.getActionFeatures(any())).thenReturn(
         new ScheduleTaskService.ActionFeatures(true, false, true, true));
      when(f.tasks.getEditorModel(any(ScheduleTask.class), any())).thenReturn(dropped);
   }

   @Test
   void anEditorCreateWithAnOptionTheUserLacksIsRefusedAndNothingIsStored() throws Exception {
      Fixture f = new Fixture(BOB);
      withoutSaveToDisk(f, saveToDiskModel(f, false));

      SecurityException e = assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel(null, null, saveToDiskModel(f, true), true, f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), eq(true));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void anEditorUpdateWithAnOptionTheUserLacksIsRefusedAndTheTaskIsUnchanged() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      f.store(mine);
      String before = mine.toString();
      withoutSaveToDisk(f, saveToDiskModel(f, false));

      assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel("mine", null, saveToDiskModel(f, true), true, f.wiz, "u/"));

      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertSame(mine, f.stored.get(mine.getTaskId()));
      assertEquals(before, mine.toString());
   }

   @Test
   void anEditorDryRunWithAnOptionTheUserLacksIsRefused() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      withoutSaveToDisk(f, saveToDiskModel(f, false));

      assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel(null, null, saveToDiskModel(f, true), false, f.wiz, "u/"));
      assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel("mine", null, saveToDiskModel(f, true), false, f.wiz, "u/"));
   }

   /**
    * Bug #83648: an editor model with one parameter of the given type and value text (null for a
    * missing value) on its ViewsheetAction.
    */
   private ScheduleTaskEditorModel parameterModel(Fixture f, String type, Object value,
                                                  boolean array) {
      GeneralActionModel built = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction")
         .addParameters(AddParameterDialogModel.builder().name("qty").type(type).array(array)
                           .value(new DynamicValueModel(value, DynamicValueModel.VALUE, type))
                           .build())
         .build();
      ViewsheetAction sheet = new ViewsheetAction();
      sheet.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG).toIdentifier());
      f.itemOf.put(built, sheet);
      return ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .addActions(built)
         .build();
   }

   @Test
   void anEditorSaveWithANumberParameterThatCannotBeReadBackIsRefusedNamingIt() throws Exception {
      Object[][] cases = {
         {XSchema.INTEGER, null}, {XSchema.DOUBLE, null}, {XSchema.INTEGER, "abc"},
         {XSchema.INTEGER, ""}, {XSchema.DOUBLE, "x1"}
      };

      for(Object[] c : cases) {
         Fixture f = new Fixture(BOB);
         f.store(task("mine", BOB));
         ScheduleTaskEditorModel model = parameterModel(f, (String) c[0], c[1], false);

         // create (stored and dry run) and update (stored and dry run)
         for(boolean store : new boolean[] {true, false}) {
            IllegalArgumentException create = assertThrows(IllegalArgumentException.class, () ->
               f.service.saveEditorModel(null, null, model, store, f.wiz, "u/"), c[0] + "/" + c[1]);
            assertTrue(create.getMessage().contains("actions[0].parameters[0].value"),
                       create.getMessage());
            assertTrue(create.getMessage().contains("\"qty\""), create.getMessage());

            assertThrows(IllegalArgumentException.class, () ->
               f.service.saveEditorModel("mine", null, model, store, f.wiz, "u/"));
         }

         verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), anyBoolean());
         verify(f.tasks, never()).validateTask(any(), any(), any(), anyBoolean(), any());
         verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
         verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
      }
   }

   @Test
   void anEditorSaveWithAnArrayParameterHoldingAnUnreadableItemIsRefused() throws Exception {
      Fixture f = new Fixture(BOB);

      assertThrows(IllegalArgumentException.class, () -> f.service.saveEditorModel(
         null, null, parameterModel(f, XSchema.INTEGER, "1,two,3", true), true, f.wiz, "u/"));
      assertThrows(IllegalArgumentException.class, () -> f.service.saveEditorModel(
         null, null, parameterModel(f, XSchema.DOUBLE, null, true), true, f.wiz, "u/"));
      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), anyBoolean());
   }

   @Test
   void anEditorSaveWithReadableParametersIsNotRefused() throws Exception {
      Object[][] cases = {
         {XSchema.INTEGER, "42", false}, {XSchema.DOUBLE, "4.5", false},
         {XSchema.INTEGER, "1, 2,3", true}, {XSchema.STRING, null, false},
         {XSchema.BOOLEAN, null, false}
      };

      for(Object[] c : cases) {
         Fixture f = new Fixture(BOB);
         ScheduleTaskEditorModel model = parameterModel(f, (String) c[0], c[1], (Boolean) c[2]);
         when(f.tasks.getActionFeatures(any())).thenReturn(
            new ScheduleTaskService.ActionFeatures(true, true, true, true));
         when(f.tasks.getEditorModel(any(ScheduleTask.class), any())).thenReturn(model);

         f.service.saveEditorModel(null, null, model, true, f.wiz, "u/");

         verify(f.tasks).createTask(eq(model), any(), eq("u/"), any(),
                                    eq(ScheduleTaskScope.OWN), eq(true));
      }
   }

   @Test
   void anEditorSaveSentBackAsReadPassesForAUserWithoutTheOption() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTaskEditorModel unchanged = saveToDiskModel(f, true);
      withoutSaveToDisk(f, unchanged);

      f.service.saveEditorModel(null, null, unchanged, true, f.wiz, "u/");

      verify(f.tasks).createTask(eq(unchanged), any(), eq("u/"), any(),
                                 eq(ScheduleTaskScope.OWN), eq(true));
   }

   /** Bug #83523: a Save to Disk path outside every server location is refused before it is stored. */
   private ScheduleTaskEditorModel pathModel(Fixture f, String path) {
      ScheduleTaskEditorModel base = saveToDiskModel(f, false);
      GeneralActionModel built = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").saveToServerEnabled(true)
         .saveFormats(new String[] {"2"})
         .addServerFilePaths(ServerPathInfoModel.builder().path(path).build()).build();
      f.itemOf.put(built, f.itemOf.get(base.actions().get(0)));
      return ScheduleTaskEditorModel.builder().from(base).actions(List.of(built)).build();
   }

   private void withLocation(Fixture f) {
      when(f.tasks.getServerLocations(any())).thenReturn(List.of(
         inetsoft.web.admin.schedule.model.ServerLocation.builder().label("QA-LOC")
            .path("/tmp/qa-loc").build()));
   }

   @Test
   void anEditorCreateOutsideEveryServerLocationIsRefusedAndNothingIsStored() throws Exception {
      Fixture f = new Fixture(BOB);
      withLocation(f);

      IllegalArgumentException dry = assertThrows(IllegalArgumentException.class, () ->
         f.service.saveEditorModel(null, null, pathModel(f, "/var/tmp/out"), false, f.wiz, "u/"));
      assertTrue(dry.getMessage().contains("actions[0].serverFilePaths[0].path"),
                 dry.getMessage());
      assertThrows(IllegalArgumentException.class, () ->
         f.service.saveEditorModel(null, null, pathModel(f, "qa/out"), true, f.wiz, "u/"));
      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), eq(true));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void anEditorUpdateOutsideEveryServerLocationIsRefusedAndTheTaskIsUnchanged()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      withLocation(f);

      assertThrows(IllegalArgumentException.class, () ->
         f.service.saveEditorModel("mine", null, pathModel(f, "/var/tmp/out"), true, f.wiz, "u/"));
      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   @Test
   void anEditorSaveInsideAServerLocationIsAccepted() throws Exception {
      Fixture f = new Fixture(BOB);
      withLocation(f);

      ScheduleTaskEditorModel inside = pathModel(f, "/tmp/qa-loc/qa/out");
      f.service.saveEditorModel(null, null, inside, true, f.wiz, "u/");

      verify(f.tasks).createTask(eq(inside), any(), eq("u/"), any(),
                                 eq(ScheduleTaskScope.OWN), eq(true));
   }

   @Test
   void aUserWithoutSaveToDiskKeepsTheOptionRefusalForAPathOutsideTheLocations()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      withLocation(f);
      withoutSaveToDisk(f, saveToDiskModel(f, false));

      SecurityException e = assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel(null, null, pathModel(f, "/var/tmp/out"), true, f.wiz, "u/"));
      assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
   }

   private ScheduleTaskEditorModel mailModel(Fixture f, String from) {
      GeneralActionModel built = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").deliverEmailsEnabled(true).to("a@example.com")
         .fromEmail(from).build();
      ViewsheetAction sheet = new ViewsheetAction();
      sheet.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG).toIdentifier());
      f.itemOf.put(built, sheet);
      return ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .addActions(built)
         .build();
   }

   /**
    * Bug #83503: the layout flags need the Expand Components action; the request is refused naming
    * the field before the save's build throws its bare text, on a create and on an update.
    */
   @Test
   void anEditorSaveWithALayoutOtherThanMatchIsRefusedNamingTheFieldWithoutExpandComponents()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      when(f.tasks.getActionFeatures(any())).thenReturn(
         new ScheduleTaskService.ActionFeatures(true, true, true, false));
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addActions(GeneralActionModel.builder().label("a").actionType("ViewsheetAction")
                        .deliverEmailsEnabled(true).to("a@example.com")
                        .emailMatchLayout(false).build())
         .build();

      SecurityException created = assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel(null, null, model, false, f.wiz, "u/"));
      assertTrue(created.getMessage().contains("actions[0].emailMatchLayout"),
                 created.getMessage());
      SecurityException updated = assertThrows(SecurityException.class, () ->
         f.service.saveEditorModel("mine", null, model, true, f.wiz, "u/"));
      assertTrue(updated.getMessage().contains("actions[0].emailMatchLayout"),
                 updated.getMessage());
      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), anyBoolean());
      verify(f.tasks, never()).validateTask(any(), any(), any(), anyBoolean(), any());
      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   /** The From address is a server setting: while mail.from.enabled is off a custom one is refused. */
   @Test
   void anEditorSaveWithACustomFromIsRefusedWhileTheServerDoesNotAllowIt() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         f.service.saveEditorModel(null, null, mailModel(f, "sender@example.com"), false,
                                   f.wiz, "u/"));
      assertTrue(e.getMessage().contains("actions[0].fromEmail"), e.getMessage());
      assertThrows(IllegalArgumentException.class, () ->
         f.service.saveEditorModel("mine", null, mailModel(f, "sender@example.com"), true,
                                   f.wiz, "u/"));
      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), eq(true));
      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   private static final VSBookmarkInfoModel HOME_MARK = VSBookmarkInfoModel.builder()
      .name(VSBookmark.HOME_BOOKMARK).type(VSBookmarkInfo.ALLSHARE).owner(BOB).build();
   private static final VSBookmarkInfoModel PRIV_MARK = VSBookmarkInfoModel.builder()
      .name("priv").type(VSBookmarkInfo.PRIVATE).owner(BOB).build();

   private static void storeBookmarks(ViewsheetAction action, VSBookmarkInfoModel... marks) {
      action.setBookmarks(java.util.Arrays.stream(marks).map(VSBookmarkInfoModel::name)
                             .toArray(String[]::new));
      action.setBookmarkUsers(java.util.Arrays.stream(marks).map(VSBookmarkInfoModel::owner)
                                 .toArray(IdentityID[]::new));
      action.setBookmarkTypes(java.util.Arrays.stream(marks).mapToInt(VSBookmarkInfoModel::type)
                                 .toArray());
   }

   /**
    * An editor model asking for {@code asked} on its dashboard action, whose save keeps only
    * {@code kept}, as the Schedule tab's save does for a run-as identity that cannot use the rest.
    */
   private ScheduleTaskEditorModel bookmarkModel(Fixture f, List<VSBookmarkInfoModel> asked,
                                                 VSBookmarkInfoModel... kept)
   {
      GeneralActionModel model = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").sheet("Sales/Overview").bookmarks(asked).build();
      ViewsheetAction sheet = new ViewsheetAction();
      sheet.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG).toIdentifier());
      storeBookmarks(sheet, kept);
      f.itemOf.put(model, sheet);
      return ScheduleTaskEditorModel.builder()
         .taskName("mine")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .addActions(model)
         .build();
   }

   /** Bug #83408: a save that would leave a dashboard action with no bookmark is refused. */
   @Test
   void anEditorCreateThatLeavesNoBookmarkIsRefusedAndNothingIsStored() throws Exception {
      Fixture f = new Fixture(BOB);

      for(boolean store : new boolean[] { false, true }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
            f.service.saveEditorModel(null, null, bookmarkModel(f, List.of(PRIV_MARK)), store,
                                      f.wiz, "u/"));
         assertTrue(e.getMessage().contains("'actions[0].bookmarks'"), e.getMessage());
      }

      verify(f.tasks, never()).createTask(any(), any(), any(), any(), any(), eq(true));
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void anEditorUpdateThatChangesTheRunAsAndLeavesNoBookmarkIsRefusedAndTheTaskIsUnchanged()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      storeBookmarks((ViewsheetAction) mine.getAction(0), HOME_MARK, PRIV_MARK);
      f.store(mine);
      f.runAs = new User(ALICE);

      for(boolean store : new boolean[] { false, true }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
            f.service.saveEditorModel("mine", null, bookmarkModel(f, List.of(PRIV_MARK)), store,
                                      f.wiz, "u/"));
         assertTrue(e.getMessage().contains("'actions[0].bookmarks'"), e.getMessage());
         assertTrue(e.getMessage().contains("runs as alice"), e.getMessage());
      }

      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertSame(mine, f.stored.get(mine.getTaskId()));
   }

   @Test
   void anEditorUpdateThatRemovesSomeBookmarksReportsThemOnTheDryRunAndTheSave() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      storeBookmarks((ViewsheetAction) mine.getAction(0), HOME_MARK, PRIV_MARK);
      f.store(mine);
      f.runAs = new User(ALICE);
      List<VSBookmarkInfoModel> asked = List.of(HOME_MARK, PRIV_MARK);

      for(boolean store : new boolean[] { false, true }) {
         TaskView view = f.service.saveEditorModel(
            "mine", null, bookmarkModel(f, asked, HOME_MARK), store, f.wiz, "u/");

         assertEquals(1, view.warnings().size());
         assertTrue(view.warnings().get(0).startsWith(
            "actions[0].bookmarks: priv(bob) will be removed"), view.warnings().get(0));
         assertTrue(view.warnings().get(0).contains("kept: (Home)"), view.warnings().get(0));
      }

      verify(f.tasks, times(1)).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   /** A task whose bookmarks were already unusable can still be paused: the save only warns. */
   @Test
   void anEditorUpdateThatChangesNothingAboutTheBookmarksIsStoredWithAWarning() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      storeBookmarks((ViewsheetAction) mine.getAction(0), PRIV_MARK);
      f.store(mine);

      TaskView view = f.service.saveEditorModel(
         "mine", null, bookmarkModel(f, List.of(PRIV_MARK)), true, f.wiz, "u/");

      assertEquals(1, view.warnings().size());
      assertTrue(view.warnings().get(0).contains("kept: none"), view.warnings().get(0));
      verify(f.tasks, times(1)).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   @Test
   void anEditorSaveThatRemovesNoBookmarkHasNoWarnings() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));

      assertNull(f.service.saveEditorModel(
         null, null, bookmarkModel(f, List.of(HOME_MARK), HOME_MARK), true, f.wiz, "u/")
                    .warnings());
      assertNull(f.service.saveEditorModel(
         "mine", null, bookmarkModel(f, List.of(HOME_MARK), HOME_MARK), false, f.wiz, "u/")
                    .warnings());
   }

   @Test
   void anEditorSaveWithACustomFromIsStoredWhileTheServerAllowsIt() throws Exception {
      Fixture f = new Fixture(BOB);
      f.fromEnabled = true;
      ScheduleTaskEditorModel model = mailModel(f, "sender@example.com");

      f.service.saveEditorModel(null, null, model, true, f.wiz, "u/");

      verify(f.tasks).createTask(eq(model), any(), eq("u/"), any(),
                                 eq(ScheduleTaskScope.OWN), eq(true));
   }

   @Test
   void anEditorSaveWithTheDefaultSenderPassesWhileTheServerDoesNotAllowACustomOne()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      ScheduleTaskEditorModel model = mailModel(f, "reports@x.com");

      f.service.saveEditorModel(null, null, model, true, f.wiz, "u/");

      verify(f.tasks).createTask(eq(model), any(), eq("u/"), any(),
                                 eq(ScheduleTaskScope.OWN), eq(true));
   }

   @Test
   void anEditorUpdateSentBackWithItsStoredFromPassesWhileTheServerDoesNotAllowOne()
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      ScheduleTaskEditorModel asRead = mailModel(f, "old@example.com");
      when(f.tasks.getEditorModel(any(ScheduleTask.class), any())).thenReturn(asRead);

      f.service.saveEditorModel("mine", null, asRead, false, f.wiz, "u/");

      verify(f.tasks).validateTask(any(), eq("u/"), any(), eq(false),
                                   eq(ScheduleTaskScope.OWN));
   }

   /** Redmine #82615: a task created from an editor model goes into a folder the user reads. */
   @Test
   void anEditorCreateGoesIntoAFolderTheUserCanRead() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.folders.checkFolderExists("Reports")).thenReturn(true);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .taskName("new")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .build();

      f.service.saveEditorModel(null, "Reports", model, true, f.wiz, "u/");

      ArgumentCaptor<AssetEntry> folder = ArgumentCaptor.forClass(AssetEntry.class);
      verify(f.tasks).createTask(eq(model), folder.capture(), eq("u/"),
                                 any(),
                                 eq(ScheduleTaskScope.OWN), eq(true));
      assertEquals("Reports", folder.getValue().getPath());
   }

   /** Bug #83524: a create dry run shows the folder it was asked for, not the unstored task's. */
   @Test
   void anEditorCreateDryRunShowsTheRequestedFolder() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.folders.checkFolderExists("Reports")).thenReturn(true);
      when(f.folders.checkFolderExists("Reports/Daily")).thenReturn(true);

      assertEquals("Reports", folderOfCreate(f, "Reports", false));
      assertEquals("Reports/Daily", folderOfCreate(f, "Reports/Daily", false));
      assertEquals("/", folderOfCreate(f, null, false));
      assertEquals("/", folderOfCreate(f, "/", false));
   }

   /** Bug #83524: a stored create shows what was stored, whatever the request said. */
   @Test
   void anEditorCreateThatIsStoredShowsTheFolderOfTheStoredTask() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.folders.checkFolderExists("Reports")).thenReturn(true);

      // the stored task carries no path in this fixture, so the view is not overridden
      assertEquals("/", folderOfCreate(f, "Reports", true));
   }

   /** Bug #83524: an update dry run keeps showing the folder the stored task is in. */
   @Test
   void anEditorUpdateDryRunShowsTheFolderOfTheStoredTask() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      mine.setPath("Finance");
      f.store(mine);
      ScheduleTaskEditorModel asRead = mailModel(f, "old@example.com");
      when(f.tasks.getEditorModel(any(ScheduleTask.class), any())).thenReturn(asRead);

      assertEquals("Finance",
                   f.service.saveEditorModel("mine", null, asRead, false, f.wiz, "u/").folder());
   }

   private static String folderOfCreate(Fixture f, String folder, boolean store) throws Exception {
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .taskName("new")
         .oldTaskName("")
         .options(TaskOptionsPaneModel.builder().enabled(true).deleteIfNotScheduledToRun(false)
                     .securityEnabled(true).build())
         .addConditions(f.conditionModelOf(TimeCondition.at(8, 0, 0)))
         .build();
      return f.service.saveEditorModel(null, folder, model, store, f.wiz, "u/").folder();
   }

   /**
    * Redmine #82615: the update is saved in the scope of the caller's own tasks, and through the
    * same save the Schedule tab uses, so a refusal of that save reaches the caller unchanged.
    */
   @Test
   void anUpdateIsSavedThroughTheScheduleTabSaveForTheCallersOwnTasks() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      inetsoft.sree.security.SecurityException refusal =
         new inetsoft.sree.security.SecurityException("refused by the Schedule tab's save");
      doThrow(refusal).when(f.tasks)
         .validateTask(any(), any(), any(), anyBoolean(), eq(ScheduleTaskScope.OWN));

      Exception e = assertThrows(Exception.class,
         () -> f.service.update("mine", daily("mine"), f.wiz, "u/"));

      assertSame(refusal, e);
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void taskNamesCannotCarryOwnerOrPathSeparators() {
      Fixture f = new Fixture(BOB);

      for(String name : new String[] { "", " ", "a^b", "a/b", "a\\b" }) {
         assertThrows(IllegalArgumentException.class,
                      () -> f.service.create(daily(name), f.wiz, "u/"), "name=" + name);
      }
   }

   @Test
   void aDailyConditionRunsAtTheGivenTime() {
      TimeCondition c = (TimeCondition) WizScheduleService.buildCondition(request(
         "daily", "08:30", null, null, null, null));

      assertEquals(TimeCondition.EVERY_DAY, c.getType());
      assertEquals(8, c.getHour());
      assertEquals(30, c.getMinute());
      assertEquals(1, c.getInterval());
   }

   @Test
   void aWeeklyConditionNeedsDaysAndKeepsThem() {
      TimeCondition c = (TimeCondition) WizScheduleService.buildCondition(request(
         "weekly", "09:00", List.of(2, 4), null, null, null));

      assertEquals(TimeCondition.EVERY_WEEK, c.getType());
      assertArrayEquals(new int[] { 2, 4 }, c.getDaysOfWeek());
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("weekly", "09:00", null, null, null, null)));
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("weekly", "09:00", List.of(0), null, null, null)));
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("weekly", "09:00", List.of(8), null, null, null)));
   }

   @Test
   void aMonthlyConditionNeedsADayOfMonth() {
      TimeCondition c = (TimeCondition) WizScheduleService.buildCondition(request(
         "monthly", "06:15", null, 15, null, null));
      assertEquals(TimeCondition.EVERY_MONTH, c.getType());
      assertEquals(15, c.getDayOfMonth());
      // Bug #82496, a monthly task with no months selected is never scheduled
      assertArrayEquals(new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 }, c.getMonthsOfYear());

      assertEquals(-1, ((TimeCondition) WizScheduleService.buildCondition(request(
         "monthly", "06:15", null, -1, null, null))).getDayOfMonth());
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("monthly", "06:15", null, null, null, null)));
      assertEquals(-2, ((TimeCondition) WizScheduleService.buildCondition(request(
         "monthly", "06:15", null, -2, null, null))).getDayOfMonth());
      assertEquals(29, ((TimeCondition) WizScheduleService.buildCondition(request(
         "monthly", "06:15", null, 29, null, null))).getDayOfMonth());

      for(int day : new int[] { 0, 30, 31, 32, -3 }) {
         IllegalArgumentException e = assertThrows(
            IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
               request("monthly", "06:15", null, day, null, null)));
         assertTrue(e.getMessage().contains("'dayOfMonth' " + day), e.getMessage());
      }
   }

   @Test
   void aOnceConditionRunsAtTheGivenLocalTime() {
      TimeCondition c = (TimeCondition) WizScheduleService.buildCondition(request(
         "once", null, null, null, "2030-01-01T08:30", "UTC"));

      assertEquals(TimeCondition.AT, c.getType());
      assertEquals(java.time.Instant.parse("2030-01-01T08:30:00Z"), c.getDate().toInstant());
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("once", null, null, null, null, null)));
      assertThrows(IllegalArgumentException.class, () -> WizScheduleService.buildCondition(
         request("once", null, null, null, "tomorrow", null)));
   }

   @Test
   void badTimesFrequenciesAndZonesAreRefusedWithTheFieldNamed() {
      String[][] cases = {
         { "hourly", "08:30", "frequency" }, { null, "08:30", "frequency" },
         { "daily", null, "time" }, { "daily", "25:00", "time" }, { "daily", "8am", "time" },
         { "daily", "08:61", "time" } };

      for(String[] c : cases) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleService.buildCondition(request(c[0], c[1], null, null, null, null)),
            c[0] + "/" + c[1]);
         assertTrue(e.getMessage().contains(c[2]), e.getMessage());
      }

      IllegalArgumentException zone = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleService.buildCondition(request("daily", "08:30", null, null, null,
                                                         "Mars/Olympus")));
      assertTrue(zone.getMessage().contains("timeZone"));
      assertDoesNotThrow(() -> WizScheduleService.buildCondition(
         request("daily", "08:30", null, null, null, "America/New_York")));
   }


   @Test
   void theDefaultHomeBookmarkIsStoredAsTheScheduleTabStoresIt() throws Exception {
      Fixture f = new Fixture(BOB);

      f.service.create(daily("t"), f.wiz, "u/");

      ViewsheetAction action = storedAction(f);
      // all-share, owned by the caller: a private (0) Home bookmark fails at run time with "No
      // valid bookmark" (ViewsheetAction#runViewsheetAction matches name, type and owner)
      assertArrayEquals(new String[] { "(Home)" }, action.getBookmarks());
      assertArrayEquals(new int[] { VSBookmarkInfo.ALLSHARE }, action.getBookmarkTypes());
      assertArrayEquals(new IdentityID[] { BOB }, action.getBookmarkUsers());
      String xml = xml(action);
      assertTrue(xml.contains("type=\"1\""), xml);
      assertFalse(xml.contains("type=\"0\""), xml);
   }

   @Test
   void aHomeBookmarkTheListLacksIsStillAllShare() throws Exception {
      Fixture f = new Fixture(BOB);
      f.offered.clear();

      f.service.create(daily("t"), f.wiz, "u/");

      assertArrayEquals(new int[] { VSBookmarkInfo.ALLSHARE }, storedAction(f).getBookmarkTypes());
   }

   @Test
   void aNamedBookmarkIsStoredWithTheTypeAndOwnerTheListGives() throws Exception {
      Fixture f = new Fixture(BOB);
      f.offered.add(new VSBookmarkInfo("Q1", VSBookmarkInfo.ALLSHARE, ALICE, false, 2L));
      f.offered.add(new VSBookmarkInfo("Mine", VSBookmarkInfo.PRIVATE, BOB, false, 3L));
      f.offered.add(new VSBookmarkInfo("Team", VSBookmarkInfo.GROUPSHARE, ALICE, false, 4L));

      f.service.create(withBookmarks("Q1(alice)", "Mine", "Team"), f.wiz, "u/");

      ViewsheetAction action = storedAction(f);
      assertArrayEquals(new String[] { "Q1", "Mine", "Team" }, action.getBookmarks());
      assertArrayEquals(new int[] { 1, 0, 2 }, action.getBookmarkTypes());
      assertArrayEquals(new IdentityID[] { ALICE, BOB, ALICE }, action.getBookmarkUsers());
   }

   @Test
   void anUnknownOrAmbiguousBookmarkIsRefusedNamingTheChoices() throws Exception {
      Fixture f = new Fixture(BOB);
      f.offered.add(new VSBookmarkInfo("Q1", VSBookmarkInfo.ALLSHARE, ALICE, false, 2L));
      f.offered.add(new VSBookmarkInfo("Q1", VSBookmarkInfo.ALLSHARE, BOB, false, 3L));

      IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(withBookmarks("Nope"), f.wiz, "u/"));
      assertTrue(missing.getMessage().contains("(Home)"), missing.getMessage());
      IllegalArgumentException ambiguous = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(withBookmarks("Q1"), f.wiz, "u/"));
      assertTrue(ambiguous.getMessage().contains("Q1(alice)") &&
                    ambiguous.getMessage().contains("Q1(bob)"), ambiguous.getMessage());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void theEmailActionGetsTheScheduleTabDefaults() throws Exception {
      Fixture f = new Fixture(BOB);

      f.service.create(daily("t"), f.wiz, "u/");

      ViewsheetAction action = storedAction(f);
      assertTrue(action.isMatchLayout());
      assertFalse(action.isExpandSelections());
      assertFalse(action.isOnlyDataComponents());
      assertTrue(action.isSaveToServerMatch());
      assertTrue(action.isMessageHtml());
      assertFalse(action.isDeliverLink());
      assertFalse(action.isCompressFile());
      // not ".pdf": an empty attachment name delivers a file with no base name
      assertEquals("Sales_Overview", action.getAttachmentName());
      assertEquals("bob@x.com", action.getFrom());
      String xml = xml(action);
      assertTrue(xml.contains("Sales_Overview"), xml);
      assertTrue(xml.contains("bob@x.com"), xml);
   }

   @Test
   void theCreateMessageIsEscapedForTheHtmlBodyLikeTheEmailPath() throws Exception {
      Fixture f = new Fixture(BOB);
      TaskRequest r = new TaskRequest("t", "Sales/Overview", null, null, null, "daily", "08:30",
                                      null, null, null, null, null, null, List.of("a@x.com"), null,
                                      null, "subj", "<b>bold</b> & 5 < 6 <script>x</script>\nnext",
                                      null, null);

      f.service.create(r, f.wiz, "u/");

      ViewsheetAction action = storedAction(f);
      assertTrue(action.isMessageHtml());
      assertEquals("&lt;b&gt;bold&lt;/b&gt; &amp; 5 &lt; 6 &lt;script&gt;x&lt;/script&gt;<br>next",
                   action.getMessage());
   }

   @Test
   void theUpdateMessageIsEscapedAndAnAbsentMessageIsLeftAlone() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask stored = task("mine", BOB);
      ((ViewsheetAction) stored.getAction(0)).setMessage("keep");
      f.store(stored);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      TaskRequest noMessage = new TaskRequest(null, null, null, "d", null, null, null, null, null,
                                              null, null, null, null, null, null, null, "s2",
                                              null, null, null);
      f.service.update("mine", noMessage, f.wiz, "u/");
      assertEquals("keep", ((ViewsheetAction) f.stored.get(stored.getTaskId()).getAction(0))
         .getMessage());

      TaskRequest withMessage = new TaskRequest(null, null, null, null, null, null, null, null,
                                                null, null, null, null, null, null, null, null,
                                                null, "<i>x</i>", null, null);
      f.service.update("mine", withMessage, f.wiz, "u/");
      assertEquals("&lt;i&gt;x&lt;/i&gt;",
                   ((ViewsheetAction) f.stored.get(stored.getTaskId()).getAction(0)).getMessage());
   }

   @Test
   void theFlatMessageRoundTripsThroughListAndUpdateUnchanged() throws Exception {
      Fixture f = new Fixture(BOB);
      String raw = "<b>bold</b> & 5 < 6 \"q\" it's <";
      TaskRequest r = new TaskRequest("t", "Sales/Overview", null, null, null, "daily", "08:30",
                                      null, null, null, null, null, null, List.of("a@x.com"), null,
                                      null, "subj", raw, null, null);
      TaskView listed = f.service.create(r, f.wiz, "u/");
      String stored = storedAction(f).getMessage();
      assertEquals("&lt;b&gt;bold&lt;/b&gt; &amp; 5 &lt; 6 &quot;q&quot; it&#39;s &lt;", stored);
      assertEquals(raw, listed.message());

      TaskRequest same = new TaskRequest(null, null, null, null, null, null, null, null, null,
                                         null, null, null, null, null, null, null, null,
                                         listed.message(), null, null);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);
      f.service.update("t", same, f.wiz, "u/");

      assertEquals(stored, ((ViewsheetAction) f.stored.get(f.stored.keySet().iterator().next())
         .getAction(0)).getMessage());
   }

   @Test
   void theAttachmentNameFollowsTheDashboardPathLikeTheScheduleTab() {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Examples/Sales Summary", null, ORG);

      assertEquals("Examples_Sales_Summary", WizScheduleService.attachmentName(entry));
   }

   @Test
   void anUpdateOfAnotherFieldKeepsTheStoredEmailAction() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));

      f.service.update("mine", new TaskRequest(null, null, null, null, false, null, null, null,
                                               null, null, null, null, null, null, null, null,
                                               null, null, null, null), f.wiz, "u/");

      ArgumentCaptor<ScheduleTask> stored = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(anyString(), stored.capture(), any(), any());
      ViewsheetAction action = (ViewsheetAction) stored.getValue().getAction(0);
      assertEquals("a@x.com", action.getEmails());
      assertEquals("Excel", action.getFileFormat());
   }

   // Redmine #82494: a schedule field given without 'frequency' changes that field of the stored
   // schedule and keeps the rest; one that cannot is refused, never answered as updated.

   @Test
   void aLoneTimeChangesTheTimeAndKeepsIntervalWeekdayOnlyAndZone() throws Exception {
      TimeCondition stored = TimeCondition.at(8, 30, 0);
      stored.setInterval(3);
      stored.setWeekdayOnly(true);
      stored.setTimeZone(TimeZone.getTimeZone("America/New_York"));

      TimeCondition c = updateSchedule(stored, lone("10:45", null, null, null, null, null, null));

      assertEquals(TimeCondition.EVERY_DAY, c.getType());
      assertEquals(10, c.getHour());
      assertEquals(45, c.getMinute());
      assertEquals(3, c.getInterval());
      assertTrue(c.isWeekdayOnly());
      assertEquals("America/New_York", c.getTimeZone().getID());
   }

   @Test
   void aLoneWeekdaysChangesTheDaysAndKeepsTimeAndInterval() throws Exception {
      TimeCondition stored = TimeCondition.atDaysOfWeek(new int[] { 2, 6 }, 9, 15, 0);
      stored.setInterval(2);

      TimeCondition c = updateSchedule(stored, lone(null, null, List.of(3), null, null, null,
                                                    null));

      assertEquals(TimeCondition.EVERY_WEEK, c.getType());
      assertArrayEquals(new int[] { 3 }, c.getDaysOfWeek());
      assertEquals(9, c.getHour());
      assertEquals(15, c.getMinute());
      assertEquals(2, c.getInterval());
   }

   @Test
   void aStoredDayBeforeLastSurvivesAFieldLevelUpdate() throws Exception {
      TimeCondition c = updateSchedule(TimeCondition.atDayOfMonth(-2, 7, 20, 0),
                                       lone("08:00", null, null, null, null, null, null));

      assertEquals(-2, c.getDayOfMonth());
      assertEquals(8, c.getHour());
   }

   @Test
   void aStoredDayThePageDoesNotOfferSurvivesAnUpdateThatDoesNotNameADay() throws Exception {
      TimeCondition c = updateSchedule(TimeCondition.atDayOfMonth(30, 7, 20, 0),
                                       lone("08:00", null, null, null, null, null, null));

      assertEquals(30, c.getDayOfMonth());
      assertEquals(8, c.getHour());
      assertThrows(IllegalArgumentException.class, () -> updateSchedule(
         TimeCondition.atDayOfMonth(30, 7, 20, 0),
         lone(null, null, null, 30, null, null, null)));
   }

   @Test
   void aLoneDayOfMonthChangesTheDayAndKeepsTheTime() throws Exception {
      TimeCondition c = updateSchedule(TimeCondition.atDayOfMonth(5, 7, 20, 0),
                                       lone(null, null, null, 9, null, null, null));

      assertEquals(TimeCondition.EVERY_MONTH, c.getType());
      assertEquals(9, c.getDayOfMonth());
      assertEquals(7, c.getHour());
      assertEquals(20, c.getMinute());
   }

   @Test
   void aLoneIntervalAndAloneWeekdayOnlyChangeOnlyThemselves() throws Exception {
      TimeCondition stored = TimeCondition.at(8, 30, 0);
      stored.setInterval(1);

      TimeCondition every3 = updateSchedule(stored, lone(null, null, null, null, 3, null, null));
      assertEquals(3, every3.getInterval());
      assertFalse(every3.isWeekdayOnly());
      assertEquals(8, every3.getHour());

      TimeCondition weekdays = updateSchedule(
         every3, lone(null, null, null, null, null, true, null));
      assertTrue(weekdays.isWeekdayOnly());
      assertEquals(3, weekdays.getInterval());
   }

   @Test
   void aLoneWeekdayOnlyFalseTurnsWeekdayOnlyOffAndIsToleratedElsewhere() throws Exception {
      TimeCondition stored = TimeCondition.at(8, 30, 0);
      stored.setInterval(2);
      stored.setWeekdayOnly(true);

      TimeCondition off = updateSchedule(stored, lone(null, null, null, null, null, false, null));
      assertEquals(TimeCondition.EVERY_DAY, off.getType());
      assertFalse(off.isWeekdayOnly());
      assertEquals(2, off.getInterval());
      assertEquals(8, off.getHour());

      TimeCondition weekly = TimeCondition.atDaysOfWeek(new int[] { 2, 6 }, 9, 15, 0);
      weekly.setInterval(2);
      TimeCondition kept = updateSchedule(weekly, lone(null, null, null, null, null, false, null));
      assertEquals(TimeCondition.EVERY_WEEK, kept.getType());
      assertArrayEquals(new int[] { 2, 6 }, kept.getDaysOfWeek());
      assertEquals(2, kept.getInterval());
      assertEquals(9, kept.getHour());
   }

   @Test
   void aLoneRunAtMovesAOnceScheduleInItsOwnZone() throws Exception {
      TimeCondition stored = TimeCondition.at(Date.from(Instant.parse("2031-01-01T08:30:00Z")));
      stored.setTimeZone(TimeZone.getTimeZone("UTC"));

      TimeCondition c = updateSchedule(stored, lone(null, "2032-02-02T09:15", null, null, null,
                                                    null, null));

      assertEquals(TimeCondition.AT, c.getType());
      assertEquals(Instant.parse("2032-02-02T09:15:00Z"), c.getDate().toInstant());
   }

   @Test
   void aLoneTimeZoneKeepsTheWallClockAndMovesTheInstant() throws Exception {
      TimeCondition once = TimeCondition.at(Date.from(Instant.parse("2031-01-01T08:30:00Z")));
      once.setTimeZone(TimeZone.getTimeZone("UTC"));

      TimeCondition moved = updateSchedule(
         once, lone(null, null, null, null, null, null, "America/New_York"));
      assertEquals("America/New_York", moved.getTimeZone().getID());
      assertEquals(Instant.parse("2031-01-01T13:30:00Z"), moved.getDate().toInstant());

      TimeCondition daily = updateSchedule(
         TimeCondition.at(8, 30, 0), lone(null, null, null, null, null, null, "Asia/Tokyo"));
      assertEquals("Asia/Tokyo", daily.getTimeZone().getID());
      assertEquals(8, daily.getHour());
      assertEquals(30, daily.getMinute());
   }

   @Test
   void aLoneFieldThatTheStoredScheduleDoesNotUseIsRefusedNamingFieldAndFrequency()
      throws Exception
   {
      Object[][] cases = {
         { TimeCondition.at(8, 30, 0), lone(null, null, List.of(3), null, null, null, null),
           "weekdays" },
         { TimeCondition.at(8, 30, 0), lone(null, null, null, 9, null, null, null), "dayOfMonth" },
         { TimeCondition.at(8, 30, 0), lone(null, "2032-02-02T09:15", null, null, null, null,
                                            null), "runAt" },
         { TimeCondition.atDaysOfWeek(new int[] { 2 }, 8, 30, 0),
           lone(null, null, null, 9, null, null, null), "dayOfMonth" },
         { TimeCondition.atDaysOfWeek(new int[] { 2 }, 8, 30, 0),
           lone(null, null, null, null, null, true, null), "weekdayOnly" },
         { TimeCondition.atDayOfMonth(5, 8, 30, 0), lone(null, null, null, null, 3, null, null),
           "interval" },
         { TimeCondition.at(Date.from(Instant.parse("2031-01-01T08:30:00Z"))),
           lone("10:45", null, null, null, null, null, null), "time" } };

      for(Object[] c : cases) {
         Fixture f = new Fixture(BOB);
         f.store(taskWith("mine", (TimeCondition) c[0]));

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.update("mine", (TaskRequest) c[1], f.wiz, "u/"), "" + c[2]);

         assertTrue(e.getMessage().contains("'" + c[2] + "'"), e.getMessage());
         assertTrue(e.getMessage().contains("'frequency'"), e.getMessage());
         verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class),
                                                    any());
      }
   }

   /** Bug #83038: the nth weekday has no day number, so its text never says "day 0". */
   @Test
   void theTextOfAnNthWeekdayConditionNamesTheWeekday() {
      TimeCondition second = TimeCondition.atWeekOfMonth(2, 3, 6, 30, 0);
      assertEquals("monthly on the 2nd Tuesday at 06:30", WizScheduleService.describe(second));

      TimeCondition quarterly = TimeCondition.atWeekOfMonth(5, 1, 6, 30, 0);
      quarterly.setMonthsOfYear(new int[] { 0, 3, 6, 9 });
      assertEquals("monthly on the 5th Sunday of January, April, July, October at 06:30",
                   WizScheduleService.describe(quarterly));

      assertEquals("monthly on day 15 at 06:30",
                   WizScheduleService.describe(TimeCondition.atDayOfMonth(15, 6, 30, 0)));
   }

   @Test
   void aScheduleThisToolDoesNotBuildIsNotChangedFieldByField() throws Exception {
      TimeCondition nthWeekday = TimeCondition.atWeekOfMonth(2, 3, 8, 30, 0);
      TimeCondition hourly = TimeCondition.atHours(new int[] { 2 }, 8, 30, 0);
      ScheduleTask two = taskWith("mine", TimeCondition.at(8, 30, 0));
      two.addCondition(TimeCondition.at(9, 0, 0));
      ScheduleTask[] tasks = { taskWith("mine", nthWeekday), taskWith("mine", hourly), two };

      for(ScheduleTask stored : tasks) {
         Fixture f = new Fixture(BOB);
         f.store(stored);

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.update("mine", lone("10:45", null, null, null, null, null, null),
                                   f.wiz, "u/"));

         // several time conditions are changed through the task's editor model
         assertTrue(e.getMessage().contains(stored == two ? "editor model" : "'frequency'"),
                    e.getMessage());
         verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class),
                                                    any());
      }
   }

   @Test
   void aFieldTheGivenFrequencyDoesNotUseIsRefusedToo() {
      String[][] cases = { { "monthly", "interval" }, { "once", "time" }, { "daily", "dayOfMonth" },
                           { "weekly", "weekdayOnly" }, { "daily", "runAt" } };

      for(String[] c : cases) {
         TaskRequest request = new TaskRequest(
            "t", "Sales/Overview", null, null, null, c[0],
            "08:30",
            "runAt".equals(c[1]) ? "2030-01-01T08:30" : "once".equals(c[0]) ? "2030-01-01T08:30" :
               null,
            "weekly".equals(c[0]) ? List.of(2) : null,
            "monthly".equals(c[0]) || "dayOfMonth".equals(c[1]) ? 5 : null,
            "interval".equals(c[1]) ? 3 : null, "weekdayOnly".equals(c[1]) ? true : null, null,
            List.of("a@x.com"), null, null, null, null, null, null);

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleService.buildCondition(request), c[0] + "/" + c[1]);

         assertTrue(e.getMessage().contains("'" + c[1] + "'"), e.getMessage());
      }

      // false is what every kind of schedule already is
      assertDoesNotThrow(() -> WizScheduleService.buildCondition(new TaskRequest(
         "t", "Sales/Overview", null, null, null, "weekly", "08:30", null, List.of(2), null, null,
         false, null, List.of("a@x.com"), null, null, null, null, null, null)));
   }

   @Test
   void aChangeWithoutScheduleFieldsLeavesTheStoredScheduleAlone() throws Exception {
      TimeCondition stored = TimeCondition.atDaysOfWeek(new int[] { 2, 6 }, 9, 15, 0);
      Fixture f = new Fixture(BOB);
      f.store(taskWith("mine", stored));

      f.service.update("mine", lone(null, null, null, null, null, null, null), f.wiz, "u/");
      ArgumentCaptor<ScheduleTask> captured = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(anyString(), captured.capture(), any(), any());

      TimeCondition kept = (TimeCondition) captured.getValue().getCondition(0);
      assertArrayEquals(new int[] { 2, 6 }, kept.getDaysOfWeek());
      assertEquals(9, kept.getHour());
      assertEquals(15, kept.getMinute());
   }

   /** A request that carries only the given schedule fields. */
   private static TaskRequest lone(String time, String runAt, List<Integer> weekdays,
                                   Integer dayOfMonth, Integer interval, Boolean weekdayOnly,
                                   String zone)
   {
      return new TaskRequest(null, null, null, null, null, null, time, runAt, weekdays,
                             dayOfMonth, interval, weekdayOnly, zone, null, null, null, null,
                             null, null, null);
   }

   /** Stores a task with {@code condition}, applies {@code change} and returns the new condition. */
   private static TimeCondition updateSchedule(TimeCondition condition, TaskRequest change)
      throws Exception
   {
      Fixture f = new Fixture(BOB);
      f.store(taskWith("mine", condition));
      f.service.update("mine", change, f.wiz, "u/");
      ArgumentCaptor<ScheduleTask> captured = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(anyString(), captured.capture(), any(), any());
      assertEquals(1, captured.getValue().getConditionCount());
      return (TimeCondition) captured.getValue().getCondition(0);
   }

   private static ScheduleTask taskWith(String name, TimeCondition condition) {
      ScheduleTask task = task(name, BOB);
      task.removeCondition(0);
      task.addCondition(condition);
      return task;
   }

   private static TaskRequest withBookmarks(String... names) {
      return new TaskRequest("t", "Sales/Overview", null, null, null, "daily", "08:30", null,
                             null, null, null, null, null, List.of("a@x.com"), null, null, null,
                             null, null, List.of(names));
   }

   private static ViewsheetAction storedAction(Fixture f) throws Exception {
      ArgumentCaptor<ScheduleTask> stored = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(anyString(), stored.capture(), isNull(), any());
      return (ViewsheetAction) stored.getValue().getAction(0);
   }

   /** The action as it is persisted, which is what the scheduler reads back. */
   private static String xml(ViewsheetAction action) {
      java.io.StringWriter out = new java.io.StringWriter();
      java.io.PrintWriter writer = new java.io.PrintWriter(out);
      action.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static TaskRequest request(String frequency, String time, List<Integer> weekdays,
                                      Integer dayOfMonth, String runAt, String zone)
   {
      return new TaskRequest("t", "Sales/Overview", null, null, null, frequency, time, runAt,
                             weekdays, dayOfMonth, null, null, zone, List.of("a@x.com"), null,
                             null, null, null, null, null);
   }

   private static TaskRequest daily(String name) {
      return new TaskRequest(name, "Sales/Overview", null, "desc", null, "daily", "08:30", null,
                             null, null, null, null, null, List.of("a@x.com", "b@x.com"), null,
                             null, "subj", "body", null, null);
   }

   /** A stored task of {@code owner} with one dashboard email action. */
   private static ScheduleTask task(String name, IdentityID owner) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(owner);
      task.setEnabled(true);
      task.addCondition(TimeCondition.at(8, 30, 0));
      ViewsheetAction action = new ViewsheetAction();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG);
      action.setViewsheet(entry.toIdentifier());
      action.setEmails("a@x.com");
      action.setFileFormat("Excel");
      task.addAction(action);
      return task;
   }

   /** B runs after the task with the given id and is not a dashboard email task. */
   private static ScheduleTask chainedAfter(String name, IdentityID owner, String afterId) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(owner);
      task.addCondition(new CompletionCondition(afterId));
      return task;
   }

   /** The manager's real dependency scan over what the caller can list. */
   private static void listed(Fixture f, ScheduleTask... visible) throws Exception {
      for(ScheduleTask task : visible) {
         f.store(task);
      }

      when(f.manager.getScheduleTasks(f.wiz)).thenAnswer(
         invocation -> new Vector<>(List.of(visible)));
      when(f.manager.findDependant(any(), anyString())).thenCallRealMethod();
   }

   @Test
   void deleteRefusesATaskAnotherTaskWaitsOnAndNamesTheWaitingTask() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", BOB, a.getTaskId());
      listed(f, a, b);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> f.service.delete("A", f.wiz));

      // bare names, not the owner-qualified ids, in the wording of the portal's refusal
      assertEquals("Could not remove task A! Task B depends on it.", e.getMessage());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   /**
    * The Modification History records the Schedule page writes for a task delete. Building a real
    * record needs the server's security engine, so the record is a stand-in that keeps what it was
    * built and changed with.
    */
   private static List<ActionRecord> audited(Runnable body) throws Exception {
      Field field = Audit.class.getDeclaredField("INSTANCE");
      field.setAccessible(true);
      Audit original = (Audit) field.get(null);
      List<ActionRecord> records = new ArrayList<>();
      field.set(null, new Audit() {
         @Override
         public void auditAction(ActionRecord record, Principal principal) {
            records.add(record);
         }
      });

      try(MockedConstruction<ActionRecord> ignored = mockConstruction(
         ActionRecord.class, (record, context) -> {
            List<?> args = context.arguments();
            String[] status = { (String) args.get(5) };
            String[] error = { (String) args.get(6) };
            when(record.getActionName()).thenReturn((String) args.get(1));
            when(record.getObjectName()).thenReturn((String) args.get(2));
            when(record.getObjectType()).thenReturn((String) args.get(3));
            when(record.getActionStatus()).thenAnswer(i -> status[0]);
            when(record.getActionError()).thenAnswer(i -> error[0]);
         })) {
         body.run();
      }
      finally {
         field.set(null, original);
      }

      return records;
   }

   @FunctionalInterface
   private interface Call {
      void run() throws Exception;
   }

   private static Runnable unchecked(Call call) {
      return () -> {
         try {
            call.run();
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }
      };
   }

   /** Bug #83596: a delete through the service is recorded like the Schedule page's delete. */
   @Test
   void deleteWritesATaskDeleteRecordForTheRemovedTask() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));

      List<ActionRecord> records = audited(unchecked(() -> f.service.delete("mine", f.wiz)));

      assertEquals(1, records.size());
      ActionRecord record = records.get(0);
      assertEquals(ActionRecord.ACTION_NAME_DELETE, record.getActionName());
      assertEquals(ActionRecord.OBJECT_TYPE_TASK, record.getObjectType());
      assertEquals("bob~;~org1:mine", record.getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, record.getActionStatus());
   }

   @Test
   void deleteTasksWritesOneRecordPerRemovedTask() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("one", BOB));
      f.store(task("two", BOB));

      List<ActionRecord> records = audited(
         unchecked(() -> f.service.deleteTasks(List.of("one", "two"), f.wiz)));

      assertEquals(List.of("bob~;~org1:one", "bob~;~org1:two"),
                   records.stream().map(ActionRecord::getObjectName).sorted().toList());
      assertTrue(records.stream().allMatch(
         r -> ActionRecord.ACTION_NAME_DELETE.equals(r.getActionName()) &&
            ActionRecord.ACTION_STATUS_SUCCESS.equals(r.getActionStatus())));
   }

   /** A removal that fails midway leaves a success record for what went and a failure one. */
   @Test
   void aRemovalThatFailsIsRecordedAsAFailureAndStillThrows() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      doThrow(new java.io.IOException("scheduler down")).when(f.manager)
         .removeScheduleTask("bob~;~org1:mine", f.wiz, true);
      List<ActionRecord> records = new ArrayList<>();
      Exception[] thrown = new Exception[1];

      records.addAll(audited(() -> {
         try {
            f.service.delete("mine", f.wiz);
         }
         catch(Exception e) {
            thrown[0] = e;
         }
      }));

      assertInstanceOf(java.io.IOException.class, thrown[0]);
      assertEquals(1, records.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, records.get(0).getActionStatus());
      assertEquals("scheduler down", records.get(0).getActionError());
   }

   @Test
   void aDeleteBlockedByADependencyIsRecordedAsAFailureForTheBlockedTask() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", BOB, a.getTaskId());
      listed(f, a, b);
      Exception[] thrown = new Exception[1];

      List<ActionRecord> records = audited(() -> {
         try {
            f.service.delete("A", f.wiz);
         }
         catch(Exception e) {
            thrown[0] = e;
         }
      });

      assertInstanceOf(IllegalArgumentException.class, thrown[0]);
      assertEquals(1, records.size());
      assertEquals(ActionRecord.ACTION_NAME_DELETE, records.get(0).getActionName());
      assertEquals("bob~;~org1:A", records.get(0).getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, records.get(0).getActionStatus());
      assertEquals("Could not remove task A! Task B depends on it.",
                   records.get(0).getActionError());
   }

   /** Nothing is removed by a validation, a missing task or a refused user, so nothing is written. */
   @Test
   void aValidationAndAnotherUsersTaskWriteNoRecord() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", BOB, a.getTaskId());
      listed(f, a, b);

      List<ActionRecord> records = audited(() -> {
         assertThrows(IllegalArgumentException.class, () -> f.service.validateDelete("A", f.wiz));
         assertThrows(IllegalArgumentException.class, () -> f.service.delete("missing", f.wiz));
      });

      assertTrue(records.isEmpty(), records.toString());
   }

   @Test
   void deleteRefusesWhenTheCallerOwnTaskIsRunByABatchAction() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = new ScheduleTask();
      b.setName("Batch");
      b.setOwner(BOB);
      BatchAction batch = new BatchAction();
      batch.setTaskId(a.getTaskId());
      b.addAction(batch);
      listed(f, a, b);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> f.service.delete("A", f.wiz));

      assertTrue(e.getMessage().contains("Task Batch depends"), e.getMessage());
   }

   @Test
   void aWaitingTaskOfAnotherOwnerIsNamedWithItsOwner() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", ALICE, a.getTaskId());
      listed(f, a, b);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> f.service.delete("A", f.wiz));

      assertEquals("Could not remove task A! Task alice:B depends on it.", e.getMessage());
   }

   @Test
   void deleteProceedsWhenNoTaskWaitsOnTheTask() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask other = chainedAfter("C", BOB, "bob~;~org1:somethingElse");
      listed(f, a, other);

      f.service.delete("A", f.wiz);

      verify(f.manager).removeScheduleTask("bob~;~org1:A", f.wiz, true);
   }

   @Test
   void aWaitingTaskTheCallerCannotListDoesNotBlockTheDelete() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask hidden = chainedAfter("B", ALICE, a.getTaskId());
      f.store(hidden);
      listed(f, a);

      f.service.delete("A", f.wiz);

      // the manager's own check scans the same list, so it is not stricter than this one
      verify(f.manager).removeScheduleTask("bob~;~org1:A", f.wiz, true);
   }

   @Test
   void validateDeleteReturnsTheTaskAndRemovesNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      listed(f, a);

      TaskView view = f.service.validateDelete("A", f.wiz);

      assertEquals("A", view.name());
      assertEquals("Sales/Overview", view.path());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void validateDeleteRefusesLikeDeleteAndAnotherUsersTaskIsNotFound() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", BOB, a.getTaskId());
      listed(f, a, b);
      f.store(task("theirs", ALICE));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> f.service.validateDelete("A", f.wiz));
      assertEquals("Could not remove task A! Task B depends on it.", e.getMessage());
      assertThrows(IllegalArgumentException.class,
                   () -> f.service.validateDelete("theirs", f.wiz));
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   /** Redmine #83201: a flat path change moves a default attachment name to the new dashboard. */
   @Test
   void aFlatPathChangeMovesTheDefaultAttachmentNameToTheNewDashboard() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask t = task("mine", BOB);
      ((ViewsheetAction) t.getAction(0)).setAttachmentName("Sales_Overview");
      f.store(t);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      f.service.update("mine", pathOnly("Examples/Order List"), f.wiz, "u/");

      assertEquals("Examples_Order_List", pathUpdatedAction(f).getAttachmentName());
   }

   @Test
   void aFlatPathChangeFillsABlankAttachmentName() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask t = task("mine", BOB);
      ((ViewsheetAction) t.getAction(0)).setAttachmentName("");
      f.store(t);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      f.service.update("mine", pathOnly("Examples/OrderList"), f.wiz, "u/");

      assertEquals("Examples_OrderList", pathUpdatedAction(f).getAttachmentName());
   }

   @Test
   void aFlatPathChangeKeepsAnExplicitAttachmentName() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask t = task("mine", BOB);
      ((ViewsheetAction) t.getAction(0)).setAttachmentName("Monthly");
      f.store(t);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      f.service.update("mine", pathOnly("Examples/OrderList"), f.wiz, "u/");

      assertEquals("Monthly", pathUpdatedAction(f).getAttachmentName());
   }

   @Test
   void aFlatUpdateOfTheSameDashboardLeavesTheAttachmentNameAlone() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask t = task("mine", BOB);
      ((ViewsheetAction) t.getAction(0)).setAttachmentName("");
      f.store(t);
      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(true);

      f.service.update("mine", pathOnly("Sales/Overview"), f.wiz, "u/");

      assertEquals("", pathUpdatedAction(f).getAttachmentName());
   }

   private static TaskRequest pathOnly(String path) {
      return new TaskRequest(null, path, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null);
   }

   private static ViewsheetAction pathUpdatedAction(Fixture f) throws Exception {
      ArgumentCaptor<ScheduleTask> saved = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(eq("bob~;~org1:mine"), saved.capture(), any(), any());
      return (ViewsheetAction) saved.getValue().getAction(0);
   }

   private static TaskRequest inFolder(TaskRequest r, String folder) {
      return new TaskRequest(r.name(), r.path(), r.scope(), r.description(), r.enabled(),
                             r.frequency(), r.time(), r.runAt(), r.weekdays(), r.dayOfMonth(),
                             r.interval(), r.weekdayOnly(), r.timeZone(), r.to(), r.cc(), r.bcc(),
                             r.subject(), r.message(), r.format(), r.bookmarks(), r.conditions(),
                             r.options(), r.actions(), folder);
   }

   /** An update that only names the folder. */
   private static TaskRequest toFolder(String folder) {
      return new TaskRequest(null, null, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             null, folder);
   }

   /** The folder service as the portal's rules would answer for a folder that exists. */
   private static void folderExists(Fixture f, String path) throws Exception {
      when(f.folders.checkFolderExists(path)).thenReturn(true);
      when(f.folders.checkFolderPermission(eq(path), any(), any(ResourceAction.class)))
         .thenReturn(true);
   }

   @Test
   void deleteOfSeveralTasksRemovesAllOfThemOnceEachIsChecked() throws Exception {
      Fixture f = new Fixture(BOB);
      listed(f, task("A", BOB), task("B", BOB), task("C", BOB));

      List<String> deleted = f.service.deleteTasks(List.of("A", "B"), f.wiz);

      assertEquals(List.of("A", "B"), deleted);
      verify(f.manager).removeScheduleTask("bob~;~org1:A", f.wiz, true);
      verify(f.manager).removeScheduleTask("bob~;~org1:B", f.wiz, true);
      verify(f.manager, never()).removeScheduleTask(eq("bob~;~org1:C"), any(), anyBoolean());
   }

   @Test
   void deleteOfSeveralTasksRefusesTheWholeBatchWhenOneIsWaitedOn() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = task("B", BOB);
      listed(f, a, b, chainedAfter("C", BOB, b.getTaskId()));

      IllegalArgumentException e = assertThrows(
         IllegalArgumentException.class, () -> f.service.deleteTasks(List.of("A", "B"), f.wiz));

      // the refusal names the task that is waited on and the one that waits, and A, which would
      // have been fine alone, is not removed either
      assertEquals("Could not remove task B! Task C depends on it.", e.getMessage());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
      assertThrows(IllegalArgumentException.class,
                   () -> f.service.validateDeleteTasks(List.of("A", "B"), f.wiz));
   }

   @Test
   void aTaskThatWaitsOnAnotherOfTheBatchDoesNotStopItAndIsRemovedFirst() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask a = task("A", BOB);
      ScheduleTask b = chainedAfter("B", BOB, a.getTaskId());
      listed(f, a, b);

      f.service.deleteTasks(List.of("A", "B"), f.wiz);

      org.mockito.InOrder order = inOrder(f.manager);
      order.verify(f.manager).removeScheduleTask("bob~;~org1:B", f.wiz, true);
      order.verify(f.manager).removeScheduleTask("bob~;~org1:A", f.wiz, true);
   }

   @Test
   void deleteOfSeveralTasksRefusesAnotherUsersTaskADuplicateAndAnEmptyList() throws Exception {
      Fixture f = new Fixture(BOB);
      listed(f, task("A", BOB));
      f.store(task("theirs", ALICE));

      IllegalArgumentException other = assertThrows(IllegalArgumentException.class,
         () -> f.service.deleteTasks(List.of("A", "theirs"), f.wiz));
      IllegalArgumentException twice = assertThrows(IllegalArgumentException.class,
         () -> f.service.deleteTasks(List.of("A", " A "), f.wiz));

      assertTrue(other.getMessage().contains("theirs"), other.getMessage());
      assertTrue(twice.getMessage().contains("'names[1]'"), twice.getMessage());
      assertThrows(IllegalArgumentException.class, () -> f.service.deleteTasks(List.of(), f.wiz));
      assertThrows(IllegalArgumentException.class, () -> f.service.deleteTasks(null, f.wiz));
      assertThrows(IllegalArgumentException.class,
                   () -> f.service.deleteTasks(java.util.Arrays.asList("A", null), f.wiz));
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void validateDeleteOfSeveralTasksListsThemAndRemovesNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      listed(f, task("A", BOB), task("B", BOB));

      List<TaskView> views = f.service.validateDeleteTasks(List.of("A", "B"), f.wiz);

      assertEquals(List.of("A", "B"), views.stream().map(TaskView::name).toList());
      verify(f.manager, never()).removeScheduleTask(anyString(), any(), anyBoolean());
   }

   @Test
   void aNewTaskIsStoredInTheFolderTheRequestNames() throws Exception {
      Fixture f = new Fixture(BOB);
      folderExists(f, "Finance/Reports");

      f.service.create(inFolder(daily("t"), "/Finance/Reports/"), f.wiz, "u/");

      ArgumentCaptor<AssetEntry> parent = ArgumentCaptor.forClass(AssetEntry.class);
      verify(f.manager).setScheduleTask(eq("bob~;~org1:t"), any(), parent.capture(), any());
      assertEquals("Finance/Reports", parent.getValue().getPath());
      assertEquals(AssetEntry.Type.SCHEDULE_TASK_FOLDER, parent.getValue().getType());
   }

   @Test
   void aNewTaskInTheRootFolderHasNoParentEntry() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER), eq("/"),
                                    any(ResourceAction.class))).thenReturn(true);

      f.service.create(inFolder(daily("t"), "/"), f.wiz, "u/");

      verify(f.manager).setScheduleTask(eq("bob~;~org1:t"), any(), isNull(), any());
   }

   @Test
   void aFolderThatDoesNotExistOrCannotBeReadRefusesTheCreateNamingFolder() throws Exception {
      Fixture f = new Fixture(BOB);
      when(f.folders.checkFolderExists("Secret")).thenReturn(true);
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER),
                                    eq("Secret"), eq(ResourceAction.READ))).thenReturn(false);

      for(String folder : new String[] { "Nope", "Secret", "a/../b", "a//b", "." }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.create(inFolder(daily("t"), folder), f.wiz, "u/"));
         assertTrue(e.getMessage().startsWith("'folder'"), e.getMessage());
      }

      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), isNull(), any());
   }

   @Test
   void aValidateCreateShowsTheFolderAndStoresNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      folderExists(f, "Finance");

      TaskView view = f.service.validateCreate(inFolder(daily("t"), "Finance"), f.wiz, "u/");

      assertEquals("Finance", view.folder());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void anUpdateWithAFolderMovesTheTaskAfterItIsSaved() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      f.store(mine);
      folderExists(f, "Finance");
      when(f.folders.getMovableTask(any())).thenReturn(mine);

      f.service.update("mine", toFolder("Finance"), f.wiz, "u/");

      InOrder order = inOrder(f.tasks, f.folders);
      order.verify(f.tasks).saveTask(any(), any(), any(), anyBoolean(), any());
      ArgumentCaptor<AssetEntry> target = ArgumentCaptor.forClass(AssetEntry.class);
      order.verify(f.folders).moveScheduleItems(
         argThat(models -> models != null && models.length == 1), eq(new String[0]),
         target.capture(), any());
      assertEquals("Finance", target.getValue().getPath());
      verify(f.folders).checkMoveTaskPermission(any(), any(),
                                                eq(f.scheduleService));
   }

   @Test
   void aValidateUpdateWithAFolderChecksTheMoveShowsItAndMovesNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      f.store(mine);
      folderExists(f, "Finance");
      when(f.folders.getMovableTask(any())).thenReturn(mine);

      TaskView view = f.service.validateUpdate("mine", toFolder("Finance"), f.wiz, "u/");

      assertEquals("Finance", view.folder());
      verify(f.folders).checkMoveTaskPermission(any(), any(), any());
      verify(f.folders, never()).moveScheduleItems(any(), any(), any(), any());
      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
   }

   @Test
   void anUpdateWithAFolderIsRefusedBeforeAnythingIsSavedWhenTheMoveIsRefused() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      f.store(mine);
      folderExists(f, "Finance");
      // the portal would skip a task it cannot move; here it is refused
      when(f.folders.getMovableTask(any())).thenReturn(null);

      IllegalArgumentException notMovable = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("mine", toFolder("Finance"), f.wiz, "u/"));
      assertTrue(notMovable.getMessage().startsWith("'folder'"), notMovable.getMessage());

      when(f.folders.getMovableTask(any())).thenReturn(mine);
      org.mockito.Mockito.doThrow(new inetsoft.util.MessageException("no write authority"))
         .when(f.folders).checkMoveTaskPermission(any(), any(), any());
      inetsoft.util.MessageException denied = assertThrows(inetsoft.util.MessageException.class,
         () -> f.service.update("mine", toFolder("Finance"), f.wiz, "u/"));
      assertEquals("'folder': no write authority", denied.getMessage());

      when(f.folders.checkFolderPermission(eq("Finance"), any(), eq(ResourceAction.WRITE)))
         .thenReturn(false);
      SecurityException noWrite = assertThrows(SecurityException.class,
         () -> f.service.update("mine", toFolder("Finance"), f.wiz, "u/"));
      assertTrue(noWrite.getMessage().contains("Write right"), noWrite.getMessage());

      verify(f.tasks, never()).saveTask(any(), any(), any(), anyBoolean(), any());
      verify(f.folders, never()).moveScheduleItems(any(), any(), any(), any());
   }

   @Test
   void anUpdateWithTheFolderTheTaskIsAlreadyInMovesNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      when(f.engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER), eq("/"),
                                    any(ResourceAction.class))).thenReturn(true);

      f.service.update("mine", toFolder("/"), f.wiz, "u/");

      verify(f.folders, never()).moveScheduleItems(any(), any(), any(), any());
   }

   @Test
   void theServerReportsTheFoldersFeature() {
      assertTrue(WizScheduleService.FEATURES.contains("folders"));
   }

   @Test
   void aValidateCreateReturnsTheResolvedTaskAndStoresNothing() throws Exception {
      Fixture f = new Fixture(BOB);

      TaskView view = f.service.validateCreate(daily("Weekly sales"), f.wiz, "http://h/sree/");

      assertEquals("Weekly sales", view.name());
      assertEquals("Sales/Overview", view.path());
      assertEquals("Excel", view.format());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void aValidateCreateRefusesWhatCreateRefusesWithTheSameMessage() throws Exception {
      Fixture f = new Fixture(BOB);
      TaskRequest[] bad = {
         scheduled("t", "monthly", "08:30", null, 32, null, null, null),
         scheduled("t", "monthly", "08:30", null, 0, null, null, null),
         scheduled("t", "once", null, "next tuesday", null, null, null, null),
         scheduled("t", "daily", "08:30", null, null, null, "Mars/Olympus", null),
         scheduled("t", "daily", "08:30", null, null, 0, null, null),
         scheduled("t", "daily", "08:30", null, null, -3, null, null),
         scheduled("t", "daily", "08:30", null, null, null, null, List.of("Nope")),
         scheduled("a/b", "daily", "08:30", null, null, null, null, null) };

      for(TaskRequest request : bad) {
         IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
            () -> f.service.create(request, f.wiz, "u/"));
         IllegalArgumentException validated = assertThrows(IllegalArgumentException.class,
            () -> f.service.validateCreate(request, f.wiz, "u/"));
         assertEquals(refused.getMessage(), validated.getMessage());
      }

      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void aValidateCreateRefusesAnExistingNameAndAnUnreadableDashboard() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("t", BOB));

      IllegalArgumentException exists = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(daily("t"), f.wiz, "u/"));
      assertTrue(exists.getMessage().contains("already exists"));

      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(false);
      IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(daily("other"), f.wiz, "u/"));
      IllegalArgumentException validated = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(daily("other"), f.wiz, "u/"));
      assertEquals(refused.getMessage(), validated.getMessage());
   }

   @Test
   void aValidateUpdateReturnsTheResolvedChangeAndStoresNothing() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));

      TaskRequest change = new TaskRequest(null, null, null, "d", false, null, null, null, null,
                                           null, null, null, null, null, null, null, "new subject",
                                           null, "pdf", null);
      TaskView view = f.service.validateUpdate("mine", change, f.wiz, "u/");

      assertFalse(view.enabled());
      assertEquals("PDF", view.format());
      assertEquals("new subject", view.subject());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void aValidateUpdateLeavesTheStoredTasksEmailSettingsAsTheyWere() throws Exception {
      Fixture f = new Fixture(BOB);
      ScheduleTask mine = task("mine", BOB);
      ViewsheetAction before = (ViewsheetAction) mine.getAction(0);
      before.setSubject("stored subject");
      before.setMessage("stored message");
      f.store(mine);

      TaskRequest change = new TaskRequest(null, null, null, null, null, null, null, null, null,
                                           null, null, null, null, List.of("leak@x.com"),
                                           List.of("cc@x.com"), List.of("bcc@x.com"),
                                           "dry run subject", "dry run message", "pdf", null);
      TaskView view = f.service.validateUpdate("mine", change, f.wiz, "u/");

      // the dry run reports the change it would make ...
      assertEquals("dry run subject", view.subject());
      assertEquals(List.of("leak@x.com"), view.to());

      // ... and the task the manager hands out, which the scheduler runs, is untouched
      ViewsheetAction after = (ViewsheetAction) f.manager.getScheduleTask(mine.getTaskId()).getAction(0);
      assertEquals("a@x.com", after.getEmails());
      assertEquals("stored subject", after.getSubject());
      assertEquals("stored message", after.getMessage());
      assertEquals("Excel", after.getFileFormat());
      assertNull(after.getCCAddresses());
      assertNull(after.getBCCAddresses());
   }

   @Test
   void aValidateUpdateRefusesWhatUpdateRefusesWithTheSameMessage() throws Exception {
      Fixture f = new Fixture(BOB);
      f.store(task("mine", BOB));
      TaskRequest[] bad = {
         scheduled(null, "monthly", "08:30", null, 32, null, null, null),
         scheduled(null, "once", null, "next tuesday", null, null, null, null),
         scheduled(null, "daily", "08:30", null, null, null, "Mars/Olympus", null),
         scheduled(null, "daily", "08:30", null, null, 0, null, null),
         scheduled(null, "daily", "08:30", null, null, null, null, List.of("Nope")) };

      for(TaskRequest request : bad) {
         IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
            () -> f.service.update("mine", request, f.wiz, "u/"));
         IllegalArgumentException validated = assertThrows(IllegalArgumentException.class,
            () -> f.service.validateUpdate("mine", request, f.wiz, "u/"));
         assertEquals(refused.getMessage(), validated.getMessage());
      }

      when(f.assets.containsEntry(any(AssetEntry.class))).thenReturn(false);
      TaskRequest elsewhere = new TaskRequest(null, "No/Such Dashboard", null, null, null, null,
                                              null, null, null, null, null, null, null, null, null,
                                              null, null, null, null, null);
      IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("mine", elsewhere, f.wiz, "u/"));
      IllegalArgumentException validated = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", elsewhere, f.wiz, "u/"));
      assertEquals(refused.getMessage(), validated.getMessage());
      assertTrue(validated.getMessage().contains("No/Such Dashboard"), validated.getMessage());
      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   private static TaskRequest scheduled(String name, String frequency, String time, String runAt,
                                        Integer dayOfMonth, Integer interval, String zone,
                                        List<String> bookmarks)
   {
      return new TaskRequest(name, name == null ? null : "Sales/Overview", null, null, null,
                             frequency, time, runAt, null, dayOfMonth, interval, null, zone,
                             name == null ? null : List.of("a@x.com"), null, null, null, null,
                             null, bookmarks);
   }

   private static final class Fixture {
      final SecurityEngine engine = mock(SecurityEngine.class);
      final AssetRepository assets = mock(AssetRepository.class);
      final ScheduleManager manager = mock(ScheduleManager.class);
      final ScheduleTaskService tasks = mock(ScheduleTaskService.class);
      final ScheduleService scheduleService = mock(ScheduleService.class);
      final ScheduleTaskFolderService folders = mock(ScheduleTaskFolderService.class);
      final WizDashboardAccess access = new WizDashboardAccess(assets, engine);
      /** The condition text needs the server environment; a test names the condition's class. */
      final WizScheduleViews views = new WizScheduleViews(
         scheduleService, tasks, access, condition -> condition.getClass().getSimpleName());
      /** What the Schedule tab offers: Home first (all-share, owned by the caller). */
      final List<VSBookmarkInfo> offered = new java.util.ArrayList<>();
      final WizScheduleService service = new WizScheduleService(
         access, manager, tasks, scheduleService, folders, views,
         new WizScheduleConditions(scheduleService, tasks),
         new WizScheduleService.Environment() {
            @Override
            public VSBookmarkInfo[] bookmarks(AssetEntry entry, IdentityID caller) {
               return offered.toArray(new VSBookmarkInfo[0]);
            }

            @Override
            public String sender(IdentityID caller) {
               return "bob@x.com";
            }

            @Override
            public boolean fromEmailEnabled() {
               return fromEnabled;
            }

            @Override
            public List<String> defaultSenders(IdentityID caller) {
               return List.of("bob@x.com", "reports@x.com");
            }
         });
      /** The server setting mail.from.enabled. */
      boolean fromEnabled;
      /** When set, the save's run-as identity, as the Schedule tab's save resolves it. */
      inetsoft.uql.util.Identity runAs;
      final SRPrincipal wiz;

      Fixture(IdentityID caller) {
         offered.add(new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, caller,
                                        false, 1L));
         wiz = new SRPrincipal(caller, new IdentityID[0], new String[0], caller.orgID, 42L);
         wiz.setProperty("wiz", "true");

         try {
            when(engine.checkPermission(any(), any(ResourceType.class), anyString(),
                                        any(ResourceAction.class))).thenReturn(true);
            when(assets.containsEntry(any(AssetEntry.class))).thenReturn(true);
            when(tasks.getVSMailFormatNames()).thenReturn(List.of("Excel", "PDF", "CSV"));
            when(manager.getScheduleTasks(any(Principal.class))).thenReturn(new Vector<>());
            when(manager.getScheduleTask(anyString())).thenAnswer(
               inv -> stored.get((String) inv.getArgument(0)));
            installScheduleTabSave();
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }
      }

      void store(ScheduleTask task) {
         stored.put(task.getTaskId(), task);
      }

      /** The tasks the manager holds, by id. */
      final Map<String, ScheduleTask> stored = new HashMap<>();
      /** The condition or action each editor model handed to the save stands for. */
      final Map<Object, Object> itemOf = new IdentityHashMap<>();

      /**
       * Stands in for the Schedule tab's save ({@link ScheduleTaskService}), which has its own
       * tests: the editor model maps back to the conditions and actions it was made of, the task
       * options are applied, the schedule options are sanitized for the principal the save is
       * made for (the calls the tests stub), and a save stores the task with the manager.
       */
      private void installScheduleTabSave() throws Exception {
         when(tasks.newTask(anyString(), any())).thenAnswer(inv -> {
            ScheduleTask task = new ScheduleTask(((String) inv.getArgument(0)).trim());
            task.addCondition(TimeCondition.at(1, 30, 0));
            task.setOwner(IdentityID.getIdentityIDFromKey(
               ((Principal) inv.getArgument(1)).getName()));
            return task;
         });
         when(tasks.getConditionModel(any(), any())).thenAnswer(
            inv -> conditionModel(inv.getArgument(0), null));
         when(tasks.getActionModel(any(), any())).thenAnswer(
            inv -> actionModel(inv.getArgument(0), null));
         when(tasks.getEditorModel(any(ScheduleTask.class), any())).thenAnswer(
            inv -> editorModel(inv.getArgument(0)));
         when(tasks.canDeleteTask(any(), any())).thenReturn(true);
         when(tasks.getActionFeatures(any())).thenReturn(
            new ScheduleTaskService.ActionFeatures(true, true, true, true));
         when(tasks.isStartTimeEnabled(any())).thenReturn(true);
         when(tasks.validateTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            return candidate(model, stored.get(model.oldTaskName()), inv.getArgument(2));
         });
         when(tasks.saveTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            ScheduleTask task = candidate(model, stored.get(model.oldTaskName()),
                                          inv.getArgument(2));
            manager.setScheduleTask(task.getTaskId(), task, null, inv.getArgument(2));
            stored.put(task.getTaskId(), task);
            String id = task.getTaskId();
            return mock(ScheduleTaskDialogModel.class, withSettings().defaultAnswer(
               call -> "name".equals(call.getMethod().getName()) ? id : null));
         });
         when(tasks.createTask(any(), any(), any(), any(), any(), anyBoolean())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            Principal principal = inv.getArgument(3);
            ScheduleTask fresh = tasks.newTask(model.taskName(), principal);
            ScheduleTask task = candidate(model, fresh, principal);

            if((Boolean) inv.getArgument(5)) {
               manager.setScheduleTask(task.getTaskId(), task, inv.getArgument(1), principal);
               stored.put(task.getTaskId(), task);
            }

            return task;
         });
      }

      ScheduleConditionModel conditionModelOf(ScheduleCondition condition) {
         return conditionModel(condition, null);
      }

      private ScheduleConditionModel conditionModel(Object condition, Integer index) {
         ScheduleConditionModel model = mock(ScheduleConditionModel.class);
         when(model.originalIndex()).thenReturn(index);
         itemOf.put(model, condition);
         return model;
      }

      private ScheduleActionModel actionModel(Object action, Integer index) {
         ScheduleActionModel model = mock(ScheduleActionModel.class);
         when(model.originalIndex()).thenReturn(index);
         itemOf.put(model, action);
         return model;
      }

      private ScheduleTaskEditorModel editorModel(ScheduleTask task) {
         ScheduleTaskEditorModel.Builder builder = ScheduleTaskEditorModel.builder()
            .taskName(task.getName())
            .oldTaskName(task.getTaskId())
            .itemsIdentified(true)
            .options(TaskOptionsPaneModel.builder()
                        .enabled(task.isEnabled())
                        .deleteIfNotScheduledToRun(task.isDeleteIfNoMoreRun())
                        .securityEnabled(true)
                        .description(task.getDescription())
                        .build());

         for(int i = 0; i < task.getConditionCount(); i++) {
            builder.addConditions(conditionModel(task.getCondition(i), i));
         }

         for(int i = 0; i < task.getActionCount(); i++) {
            builder.addActions(actionModel(task.getAction(i), i));
         }

         return builder.build();
      }

      private ScheduleTask candidate(ScheduleTaskEditorModel model, ScheduleTask existing,
                                     Principal principal)
      {
         ScheduleTask task = existing.clone();

         if(runAs != null) {
            task.setIdentity(runAs);
         }

         for(int i = task.getConditionCount() - 1; i >= 0; i--) {
            task.removeCondition(i);
         }

         for(int i = task.getActionCount() - 1; i >= 0; i--) {
            task.removeAction(i);
         }

         model.conditions().forEach(m -> task.addCondition((ScheduleCondition) itemOf.get(m)));
         model.actions().forEach(m -> task.addAction((ScheduleAction) itemOf.get(m)));
         task.setEnabled(model.options().enabled());
         task.setDeleteIfNoMoreRun(model.options().deleteIfNotScheduledToRun());
         task.setDescription(model.options().description());
         tasks.sanitizeConditions(task, existing, principal);

         for(int i = 0; i < task.getActionCount(); i++) {
            tasks.sanitizeAction(task.getAction(i), null, principal);
         }

         return task;
      }

      /**
       * The tasks the portal's own list returns for the caller (after its visibility filter):
       * stored, and listed by the id the portal model carries.
       */
      void portalLists(ScheduleTask... listed) {
         List<ScheduleTaskModel> models = new java.util.ArrayList<>();

         for(ScheduleTask task : listed) {
            store(task);
            ScheduleTaskModel model = mock(ScheduleTaskModel.class);
            when(model.name()).thenReturn(task.getTaskId());
            when(model.owner()).thenReturn(task.getOwner());
            models.add(model);
         }

         ScheduleTaskList list = mock(ScheduleTaskList.class);
         when(list.tasks()).thenReturn(models);

         try {
            when(scheduleService.getScheduleTaskList(anyString(), anyString(), any(), any()))
               .thenReturn(list);
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }

         when(scheduleService.filterPortalVisible(any(), any())).thenAnswer(
            inv -> inv.getArgument(0));
      }

      /** Whether the portal's visibility rule lists this stored task for the caller. */
      void portalShows(ScheduleTask task, boolean visible) {
         ScheduleTaskModel model = mock(ScheduleTaskModel.class);

         try {
            when(scheduleService.createTaskModel(eq(task), any(), any(), any())).thenReturn(model);
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }

         when(scheduleService.isPortalVisible(eq(model), any())).thenReturn(visible);
      }
   }
}
