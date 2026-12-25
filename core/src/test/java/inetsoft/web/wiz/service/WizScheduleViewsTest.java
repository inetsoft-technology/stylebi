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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.schedule.CompletionCondition;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TaskActivity;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.Group;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.User;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.wiz.service.WizScheduleService.ActionView;
import inetsoft.web.wiz.service.WizScheduleService.ConditionView;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563: what a task looks like to the tool, whatever its conditions and actions are:
 * the owner and folder, each condition (including what a chained one waits on), each action and
 * what it delivers, the status of the last and next run, and the Options tab of a single read.
 */
@Tag("core")
class WizScheduleViewsTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID ALICE = new IdentityID("alice", ORG);

   private MockedStatic<XSessionService> sessionStatic;
   private final ScheduleService scheduleService = mock(ScheduleService.class);
   private final ScheduleTaskService tasks = mock(ScheduleTaskService.class);
   private final WizDashboardAccess access = mock(WizDashboardAccess.class);
   /** The condition text needs the server environment; the test names the condition's class. */
   private final WizScheduleViews views = new WizScheduleViews(
      scheduleService, tasks, access, condition -> "text of " + condition.getClass().getSimpleName());
   private SRPrincipal bob;

   @BeforeEach
   void setUp() {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));
      bob = new SRPrincipal(BOB, new IdentityID[0], new String[0], ORG, 42L);
      bob.setProperty("wiz", "true");
   }

   @AfterEach
   void tearDown() {
      sessionStatic.close();
   }

   @Test
   void anHourlyTaskIsReportedAsHourly() {
      ScheduleTask task = task("hourly", BOB);
      task.addCondition(TimeCondition.atHours(new int[] { 2, 3, 4 }, 8, 0, 0));

      TaskView view = views.view(task, bob, false);

      assertEquals("hourly", view.conditions().get(0).type());
      assertEquals("text of TimeCondition", view.conditions().get(0).summary());
      assertNull(view.conditions().get(0).after());
   }

   @Test
   void everyKindOfTimeConditionHasItsName() {
      ScheduleTask task = task("kinds", BOB);
      task.addCondition(TimeCondition.at(new Date(0)));
      task.addCondition(TimeCondition.at(8, 30, 0));
      task.addCondition(TimeCondition.atDaysOfWeek(new int[] { 2 }, 8, 30, 0));
      task.addCondition(TimeCondition.atDayOfMonth(-2, 8, 30, 0));
      task.addCondition(TimeCondition.atWeekOfMonth(1, 6, 8, 30, 0));

      assertEquals(List.of("once", "daily", "weekly", "monthly", "monthly"),
                   views.view(task, bob, false).conditions().stream()
                      .map(ConditionView::type).toList());
   }

   /** Bug #83038: the nth weekday has no day number, so the list never says "day 0". */
   @Test
   void anNthWeekdayTaskIsNotDescribedAsDayZero() {
      ScheduleTask task = task("nth", BOB);
      TimeCondition nth = TimeCondition.atWeekOfMonth(2, 3, 6, 30, 0);
      nth.setMonthsOfYear(new int[] { 0, 3, 6, 9 });
      task.addCondition(nth);
      TimeCondition every = TimeCondition.atWeekOfMonth(1, 6, 8, 30, 0);
      every.setMonthsOfYear(new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 });
      task.addCondition(every);

      List<String> schedule = views.view(task, bob, false).schedule();

      assertEquals(List.of("text of TimeCondition", "text of TimeCondition"), schedule);
   }

   @Test
   void aChainedTaskNamesTheTaskItWaitsOn() {
      ScheduleTask task = task("after", BOB);
      task.addCondition(new CompletionCondition(ALICE.convertToKey() + ":Nightly Load"));

      ConditionView condition = views.view(task, bob, false).conditions().get(0);

      assertEquals("chained", condition.type());
      assertEquals("Nightly Load", condition.after());
      assertEquals("alice", condition.afterOwner());
      assertNull(condition.afterSystem());
   }

   @Test
   void aTaskChainedToASystemTaskNamesItWithoutAnOwner() {
      ScheduleTask task = task("after", BOB);
      task.addCondition(new CompletionCondition("__balance__"));

      ConditionView condition = views.view(task, bob, false).conditions().get(0);

      assertEquals("chained", condition.type());
      assertEquals("__balance__", condition.after());
      assertNull(condition.afterOwner());
      assertEquals(Boolean.TRUE, condition.afterSystem());
   }

   @Test
   void everyConditionOfATaskWithSeveralIsListed() {
      ScheduleTask task = task("several", BOB);
      task.addCondition(TimeCondition.at(8, 30, 0));
      task.addCondition(TimeCondition.atDaysOfWeek(new int[] { 2, 4 }, 17, 0, 0));
      task.addCondition(new CompletionCondition(BOB.convertToKey() + ":Other"));

      TaskView view = views.view(task, bob, false);

      assertEquals(List.of("daily", "weekly", "chained"),
                   view.conditions().stream().map(ConditionView::type).toList());
      assertEquals(3, view.schedule().size());
   }

   @Test
   void aSaveToDiskOnlyTaskShowsWhatItDoes() {
      ScheduleTask task = task("disk", BOB);
      ViewsheetAction action = dashboardAction();
      action.setFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL, "/reports/sales.xlsx");
      task.addAction(action);

      TaskView view = views.view(task, bob, false);

      ActionView shown = view.actions().get(0);
      assertEquals("dashboard", shown.type());
      assertEquals("Sales/Overview", shown.path());
      assertEquals("global", shown.scope());
      assertEquals(List.of("saveToDisk"), shown.delivers());
      // earlier plugin versions read the first dashboard action's fields
      assertEquals("Sales/Overview", view.path());
      assertEquals(List.of(), view.to());
   }

   @Test
   void aNotificationOnlyTaskShowsWhatItDoes() {
      ScheduleTask task = task("notify", BOB);
      ViewsheetAction action = dashboardAction();
      action.setNotifications("ops@x.com");
      task.addAction(action);

      assertEquals(List.of("notification"),
                   views.view(task, bob, false).actions().get(0).delivers());
   }

   @Test
   void anEmailTaskShowsEmailAndEverythingElseItDelivers() {
      ScheduleTask task = task("all", BOB);
      ViewsheetAction action = dashboardAction();
      action.setEmails("a@x.com, b@x.com");
      action.setNotifications("ops@x.com");
      action.setFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL, "/reports/sales.xlsx");
      task.addAction(action);

      TaskView view = views.view(task, bob, false);

      assertEquals(List.of("email", "saveToDisk", "notification"),
                   view.actions().get(0).delivers());
      assertEquals(List.of("a@x.com", "b@x.com"), view.to());
   }

   @Test
   void everyActionOfATaskWithSeveralIsListed() {
      ScheduleTask task = task("two", BOB);
      ViewsheetAction first = dashboardAction();
      first.setEmails("a@x.com");
      ViewsheetAction second = dashboardAction();
      second.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                         "Other/Board", null, ORG).toIdentifier());
      second.setEmails("c@x.com");
      task.addAction(first);
      task.addAction(second);

      TaskView view = views.view(task, bob, false);

      assertEquals(List.of("Sales/Overview", "Other/Board"),
                   view.actions().stream().map(ActionView::path).toList());
      // the compatibility fields come from the first dashboard action
      assertEquals(List.of("a@x.com"), view.to());
   }

   @Test
   void aTaskWithoutActionsHasNoDashboardFields() {
      ScheduleTask task = task("bare", BOB);
      task.addCondition(TimeCondition.at(8, 30, 0));

      TaskView view = views.view(task, bob, false);

      assertEquals(List.of(), view.actions());
      assertNull(view.path());
      assertNull(view.scope());
      assertNull(view.format());
      assertEquals(List.of(), view.to());
   }

   @Test
   void noSecretIsPartOfTheView() throws Exception {
      ScheduleTask task = task("secret", BOB);
      ViewsheetAction action = dashboardAction();
      action.setEmails("a@x.com");
      action.setCompressFile(true);
      action.setPassword("s3cret-zip");
      action.setFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL, "/private/path/sales.xlsx");
      task.addAction(action);

      String json = new ObjectMapper().writeValueAsString(views.view(task, bob, true));

      assertFalse(json.contains("s3cret-zip"), json);
      assertFalse(json.contains("/private/path"), json);
   }

   @Test
   void theOwnerAndFolderAreReported() {
      ScheduleTask task = task("owned", ALICE);
      task.setPath("Reports/Daily");
      when(tasks.canDeleteTask(eq(task), any())).thenReturn(false);
      when(access.hasTaskWrite(any(), anyString())).thenReturn(false);

      TaskView view = views.view(task, bob, false);

      assertEquals("owned", view.name());
      assertEquals("alice", view.owner());
      assertFalse(view.ownerIsYou());
      assertEquals("Reports/Daily", view.folder());
      assertFalse(view.editable());
   }

   /** Bug #83408: no warnings leaves the answer as it was; set warnings are serialized. */
   @Test
   void warningsAreOmittedWhenEmptyAndSerializedWhenSet() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      TaskView view = views.view(task("warned", BOB), bob, false);

      assertNull(view.warnings());
      assertFalse(mapper.writeValueAsString(view).contains("warnings"));
      assertNull(view.withWarnings(List.of()).warnings());
      assertNull(view.withWarnings(null).warnings());

      TaskView warned = view.withWarnings(List.of("actions[0].bookmarks: x will be removed"));
      assertTrue(mapper.writeValueAsString(warned).contains(
         "\"warnings\":[\"actions[0].bookmarks: x will be removed\"]"));
      assertEquals(List.of("actions[0].bookmarks: x will be removed"),
                   warned.withFolder("F").warnings());
   }

   @Test
   void aTaskInTheRootFolderReportsTheRoot() {
      assertEquals("/", views.view(task("rooted", BOB), bob, false).folder());
   }

   @Test
   void theStatusOfTheLastAndNextRunIsReported() {
      ScheduleTask task = task("ran", BOB);
      TaskActivity activity = new TaskActivity(task.getTaskId());
      activity.setLastRunStatus("FAILED");
      activity.setLastRunStart(Instant.parse("2026-11-30T08:00:00Z").toEpochMilli());
      activity.setLastRunEnd(Instant.parse("2026-11-30T08:01:00Z").toEpochMilli());
      activity.setError("SMTP refused the connection");
      activity.setNextRunStatus("SCHEDULED");
      activity.setNextRunStart(Instant.parse("2026-12-01T08:00:00Z").toEpochMilli());
      when(scheduleService.getActivity(task.getTaskId())).thenReturn(activity);

      WizScheduleService.StatusView status = views.view(task, bob, false).status();

      assertEquals("FAILED", status.lastRun().status());
      assertEquals("SMTP refused the connection", status.lastRun().error());
      assertEquals(Instant.parse("2026-11-30T08:00:00Z"),
                   java.time.OffsetDateTime.parse(status.lastRun().start()).toInstant());
      assertEquals(Instant.parse("2026-11-30T08:01:00Z"),
                   java.time.OffsetDateTime.parse(status.lastRun().end()).toInstant());
      assertEquals("SCHEDULED", status.nextRun().status());
      assertEquals(Instant.parse("2026-12-01T08:00:00Z"),
                   java.time.OffsetDateTime.parse(status.nextRun().start()).toInstant());
   }

   @Test
   void aTaskThatNeverRanHasNoRunTimes() {
      ScheduleTask task = task("fresh", BOB);
      when(scheduleService.getActivity(task.getTaskId()))
         .thenReturn(new TaskActivity(task.getTaskId()));

      WizScheduleService.StatusView status = views.view(task, bob, false).status();

      assertNull(status.lastRun().start());
      assertNull(status.lastRun().end());
      assertNull(status.nextRun().start());
   }

   @Test
   void theOptionsAreOnlyPartOfASingleRead() {
      ScheduleTask task = task("opts", BOB);
      task.setTimeZone("America/New_York");
      task.setDeleteIfNoMoreRun(true);
      task.setLocale("en_US");
      task.setStartDate(Date.from(Instant.parse("2026-12-01T12:00:00Z")));
      task.setEndDate(Date.from(Instant.parse("2027-06-30T12:00:00Z")));
      task.setIdentity(new User(ALICE));

      assertNull(views.view(task, bob, false).options());
      WizScheduleService.OptionsView options = views.view(task, bob, true).options();

      assertEquals("2026-12-01", options.startFrom());
      assertEquals("2027-06-30", options.stopOn());
      assertTrue(options.deleteIfNotScheduled());
      assertEquals("America/New_York", options.timeZone());
      assertEquals("en_US", options.locale());
      assertEquals("user", options.executeAs().type());
      assertEquals("alice", options.executeAs().name());
   }

   @Test
   void aGroupExecuteAsIsReportedAsAGroup() {
      ScheduleTask task = task("grouped", BOB);
      task.setIdentity(new Group(new IdentityID("sales", ORG)));

      WizScheduleService.OptionsView options = views.view(task, bob, true).options();

      assertEquals("group", options.executeAs().type());
      assertEquals("sales", options.executeAs().name());
   }

   @Test
   void aTaskWithNoOptionsSetShowsNoneOfThem() {
      WizScheduleService.OptionsView options =
         views.view(task("plain", BOB), bob, true).options();

      assertNull(options.startFrom());
      assertNull(options.stopOn());
      assertFalse(options.deleteIfNotScheduled());
      assertNull(options.executeAs());
   }

   private static ScheduleTask task(String name, IdentityID owner) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(owner);
      task.setEnabled(true);
      return task;
   }

   private static ViewsheetAction dashboardAction() {
      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                         "Sales/Overview", null, ORG).toIdentifier());
      return action;
   }
}
