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
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleCondition;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.RepletRequest;
import inetsoft.sree.schedule.ScheduleAlert;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ScheduleActionModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.portal.model.CSVConfigModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.admin.schedule.model.ScheduleConditionModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskDialogModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.admin.schedule.model.TaskOptionsPaneModel;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.TimeRange;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.uql.util.Identity;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.schedule.ScheduleConditionService;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.ScheduleTaskNamesModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;
import inetsoft.web.wiz.service.WizScheduleService.ConditionSpec;
import inetsoft.web.wiz.service.WizScheduleService.ConditionView;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563, the Condition tab of the Schedule page through the dashboard schedule tools:
 * hourly, chained, several conditions, a time range, the nth weekday of the month and the months
 * of a monthly condition. Pins the editor rules (end after start, at least one day or month,
 * only the days the page offers), the refusal of what the user's schedule options hide, that the
 * single read returns what a write takes, and that the short fields and {@code conditions} are
 * never both given.
 */
@Tag("core")
class WizScheduleConditionsTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final TimeRange MORNING = new TimeRange("Morning", "06:00", "12:00", false);
   private static final TimeRange NIGHT = new TimeRange("Overnight", "00:00", "06:00", true);

   private MockedStatic<XSessionService> sessionStatic;
   private MockedStatic<Catalog> catalogStatic;

   @BeforeEach
   void mockStatics() {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));
      Catalog catalog = mock(Catalog.class);
      catalogStatic = mockStatic(Catalog.class);
      catalogStatic.when(() -> Catalog.getCatalog(any(Principal.class))).thenReturn(catalog);
      catalogStatic.when(Catalog::getCatalog).thenReturn(catalog);
   }

   @AfterEach
   void closeStatics() {
      catalogStatic.close();
      sessionStatic.close();
   }

   @Test
   void anHourlyConditionTakesTheWindowTheIntervalAndTheDays() throws Exception {
      Fixture f = new Fixture();

      f.service.create(request("t", spec("hourly").startTime("08:00").endTime("18:00")
                                  .everyHours(2.0).weekdays(2, 3, 4, 5, 6).build()),
                       f.wiz, "u/");

      TimeCondition c = (TimeCondition) f.stored().getCondition(0);
      assertEquals(TimeCondition.EVERY_HOUR, c.getType());
      assertEquals(8, c.getHour());
      assertEquals(0, c.getMinute());
      assertEquals(18, c.getHourEnd());
      assertEquals(0, c.getMinuteEnd());
      assertEquals(2.0f, c.getHourlyInterval());
      assertArrayEquals(new int[] { 2, 3, 4, 5, 6 }, c.getDaysOfWeek());
   }

   @Test
   void anHourlyWindowThatDoesNotEndAfterItStartsIsRefusedNamingTheField() {
      Fixture f = new Fixture();

      for(String[] window : new String[][] { { "18:00", "08:00" }, { "08:00", "08:00" } }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.validateCreate(
               request("t", spec("hourly").startTime(window[0]).endTime(window[1]).everyHours(1.0)
                          .weekdays(2).build()), f.wiz, "u/"));
         assertTrue(e.getMessage().contains("conditions[0].endTime"), e.getMessage());
      }
   }

   @Test
   void anHourlyConditionNeedsItsIntervalAndAtLeastOneDay() {
      Fixture f = new Fixture();
      ConditionSpec noInterval = spec("hourly").startTime("08:00").endTime("09:00").weekdays(2)
         .build();
      ConditionSpec noDays = spec("hourly").startTime("08:00").endTime("09:00").everyHours(1.0)
         .build();
      ConditionSpec zero = spec("hourly").startTime("08:00").endTime("09:00").everyHours(0.0)
         .weekdays(2).build();

      assertRefused(f, noInterval, "conditions[0].everyHours");
      assertRefused(f, noDays, "conditions[0].weekdays");
      assertRefused(f, zero, "conditions[0].everyHours");
   }

   @Test
   void severalConditionsAreStoredInOrderWithTheNthWeekdayAndTheChosenMonths() throws Exception {
      Fixture f = new Fixture();

      f.service.create(request("t",
         spec("weekly").time("08:30").weekdays(2, 4).interval(2).build(),
         spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(6).months(1, 7).build()),
         f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertEquals(2, task.getConditionCount());
      TimeCondition weekly = (TimeCondition) task.getCondition(0);
      assertEquals(TimeCondition.EVERY_WEEK, weekly.getType());
      assertEquals(2, weekly.getInterval());
      TimeCondition monthly = (TimeCondition) task.getCondition(1);
      assertEquals(TimeCondition.EVERY_MONTH, monthly.getType());
      assertEquals(1, monthly.getWeekOfMonth());
      assertEquals(6, monthly.getDayOfWeek());
      assertArrayEquals(new int[] { 0, 6 }, monthly.getMonthsOfYear());
   }

   @Test
   void aMonthlyConditionRunsEveryMonthWhenNoneIsNamed() throws Exception {
      Fixture f = new Fixture();

      f.service.create(request("t", spec("monthly").time("09:00").dayOfMonth(-2).build()),
                       f.wiz, "u/");

      TimeCondition monthly = (TimeCondition) f.stored().getCondition(0);
      assertEquals(-2, monthly.getDayOfMonth());
      assertArrayEquals(new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 },
                        monthly.getMonthsOfYear());
   }

   @Test
   void theMonthlyRulesOfThePageAreEnforcedNamingTheField() {
      Fixture f = new Fixture();

      assertRefused(f, spec("monthly").time("09:00").dayOfMonth(30).build(),
                    "conditions[0].dayOfMonth");
      assertRefused(f, spec("monthly").time("09:00").build(), "conditions[0].dayOfMonth");
      assertRefused(f, spec("monthly").time("09:00").dayOfMonth(5).weekOfMonth(1).dayOfWeek(2)
                       .build(), "conditions[0].dayOfMonth");
      assertRefused(f, spec("monthly").time("09:00").weekOfMonth(1).build(),
                    "conditions[0].dayOfWeek");
      assertRefused(f, spec("monthly").time("09:00").weekOfMonth(6).dayOfWeek(2).build(),
                    "conditions[0].weekOfMonth");
      assertRefused(f, spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(8).build(),
                    "conditions[0].dayOfWeek");
      assertRefused(f, spec("monthly").time("09:00").dayOfMonth(5).months().build(),
                    "conditions[0].months");
      assertRefused(f, spec("monthly").time("09:00").dayOfMonth(5).months(13).build(),
                    "conditions[0].months");
   }

   @Test
   void aFieldTheKindOfConditionDoesNotUseIsRefusedNotDropped() {
      Fixture f = new Fixture();

      assertRefused(f, spec("daily").time("08:30").weekdays(2).build(), "conditions[0].weekdays");
      assertRefused(f, spec("weekly").time("08:30").weekdays(2).dayOfMonth(3).build(),
                    "conditions[0].dayOfMonth");
      assertRefused(f, spec("once").runAt("2030-01-01T08:30").time("08:30").build(),
                    "conditions[0].time");
      assertRefused(f, spec("chained").after("Nightly Load").time("08:30").build(),
                    "conditions[0].time");
      assertRefused(f, spec("hourly").startTime("08:00").endTime("09:00").everyHours(1.0)
                       .weekdays(2).interval(2).build(), "conditions[0].interval");
   }

   @Test
   void aKindOfConditionTheServerDoesNotKnowIsRefusedWithTheValidOnes() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("yearly").build()), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("conditions[0].type"), e.getMessage());
      assertTrue(e.getMessage().contains("once, daily, weekly, monthly, hourly, chained"),
                 e.getMessage());
   }

   @Test
   void aChainedConditionWaitsOnATaskTheRunAfterListOffers() throws Exception {
      Fixture f = new Fixture();
      f.runAfter(BOB.convertToKey() + ":Nightly Load", ALICE.convertToKey() + ":Her load",
                 "Backup Cycle");

      f.service.create(request("t", spec("chained").after("Nightly Load").build()), f.wiz, "u/");

      assertEquals(BOB.convertToKey() + ":Nightly Load",
                   ((CompletionCondition) f.stored().getCondition(0)).getTaskName());
   }

   @Test
   void aChainedConditionNamesTheOwnerOfAnotherUsersTaskAndASystemTaskHasNone()
      throws Exception
   {
      Fixture f = new Fixture();
      f.runAfter(BOB.convertToKey() + ":Nightly Load", ALICE.convertToKey() + ":Her load",
                 "Backup Cycle");

      f.service.create(request("a", spec("chained").after("Her load").afterOwner("alice").build()),
                       f.wiz, "u/");
      assertEquals(ALICE.convertToKey() + ":Her load",
                   ((CompletionCondition) f.stored().getCondition(0)).getTaskName());

      Fixture g = new Fixture();
      g.runAfter(BOB.convertToKey() + ":Nightly Load", "Backup Cycle");
      g.service.create(request("b", spec("chained").after("Backup Cycle").build()), g.wiz, "u/");
      assertEquals("Backup Cycle",
                   ((CompletionCondition) g.stored().getCondition(0)).getTaskName());
   }

   @Test
   void aChainedConditionOnATaskTheUserCannotSeeIsRefusedListingWhatIsOffered() {
      Fixture f = new Fixture();
      f.runAfter(BOB.convertToKey() + ":Nightly Load");

      // another user's task that the Run After list does not offer, and a task that is not there
      for(ConditionSpec spec : List.of(spec("chained").after("Her load").afterOwner("alice").build(),
                                       spec("chained").after("Her load").build(),
                                       spec("chained").after("Nope").build()))
      {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.validateCreate(request("t", spec), f.wiz, "u/"));
         assertTrue(e.getMessage().contains("conditions[0].after"), e.getMessage());
         assertTrue(e.getMessage().contains("Nightly Load"), e.getMessage());
      }

      assertRefused(f, spec("chained").build(), "conditions[0].after");
   }

   @Test
   void aChainedConditionCannotWaitOnItsOwnTaskOrFormACycle() {
      Fixture f = new Fixture();
      f.runAfter(BOB.convertToKey() + ":t", BOB.convertToKey() + ":u");
      IllegalArgumentException self = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("chained").after("t").build()),
                                        f.wiz, "u/"));
      assertTrue(self.getMessage().contains("itself"), self.getMessage());

      // the portal's own loop check refuses a cycle with a message
      f.cycleOn(BOB.convertToKey() + ":u");
      IllegalArgumentException cycle = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("chained").after("u").build()),
                                        f.wiz, "u/"));
      assertTrue(cycle.getMessage().startsWith("conditions[0]:"), cycle.getMessage());
      assertTrue(cycle.getMessage().contains("cycle"), cycle.getMessage());
   }

   @Test
   void aTimeRangeIsResolvedByName() throws Exception {
      Fixture f = new Fixture();

      f.service.create(request("t", spec("daily").timeRange("morning").build()), f.wiz, "u/");

      TimeCondition c = (TimeCondition) f.stored().getCondition(0);
      assertEquals(MORNING, c.getTimeRange());
      assertEquals(6, c.getHour());
   }

   @Test
   void aUserWithTheTimeRangeOptionButNotTheStartTimeOptionCanStillScheduleInARange()
      throws Exception
   {
      Fixture f = new Fixture();
      f.startTimeOption = false;
      // what the portal's sanitizeConditions does for that user: a condition that replaces none
      // gets the default 01:30, which the balancer then moves inside the range
      doAnswer(inv -> {
         ScheduleTask task = inv.getArgument(0);

         for(int i = 0; i < task.getConditionCount(); i++) {
            if(task.getCondition(i) instanceof TimeCondition tc &&
               tc.getType() != TimeCondition.AT && tc.getType() != TimeCondition.EVERY_HOUR)
            {
               tc.setHour(1);
               tc.setMinute(30);
               tc.setSecond(0);
            }
         }

         return null;
      }).when(f.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());

      f.service.create(request("t", spec("daily").timeRange("Morning").build()), f.wiz, "u/");

      assertEquals(MORNING, ((TimeCondition) f.stored().getCondition(0)).getTimeRange());

      // the same reset on a plain time is still refused: nothing balances it
      Fixture g = new Fixture();
      doAnswer(inv -> {
         ((TimeCondition) ((ScheduleTask) inv.getArgument(0)).getCondition(0)).setHour(1);
         return null;
      }).when(g.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());
      assertThrows(IllegalArgumentException.class,
                   () -> g.service.create(request("t", spec("daily").time("08:30").build()),
                                          g.wiz, "u/"));
   }

   @Test
   void theLegacyScheduleTextKeepsItsWordingForTheKindsItAlwaysDescribed() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.validateCreate(request("t",
         spec("once").runAt("2030-01-01T08:30").build(),
         spec("daily").time("08:30").interval(2).build(),
         spec("weekly").time("08:30").weekdays(2).build(),
         spec("monthly").time("09:00").dayOfMonth(-1).build()), f.wiz, "u/");

      assertEquals(4, view.schedule().size());
      assertTrue(view.schedule().get(0).startsWith("once at "), view.schedule().toString());
      assertEquals("every 2 day at 08:30", view.schedule().get(1));
      assertEquals("weekly on days [2] at 08:30", view.schedule().get(2));
      assertEquals("monthly on the last day at 09:00", view.schedule().get(3));
   }

   @Test
   void theLegacyScheduleTextOfTheNewKindsIsTheConditionsOwnTextNotAWrongOne() throws Exception {
      Fixture f = new Fixture();
      f.runAfter(BOB.convertToKey() + ":Nightly Load", "Backup Cycle");

      for(ConditionSpec spec : List.of(
         spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(6).months(1, 7).build(),
         spec("hourly").startTime("08:00").endTime("18:00").everyHours(2.0).weekdays(2).build(),
         spec("daily").timeRange("Morning").build(),
         spec("weekly").timeRange("Morning").weekdays(2).build(),
         spec("chained").after("Nightly Load").build(),
         spec("chained").after("Backup Cycle").build()))
      {
         TaskView view = f.service.validateCreate(request("t", spec), f.wiz, "u/");
         String text = view.schedule().get(0);

         assertTrue(text.startsWith("text of "), spec.type() + ": " + text);
         assertFalse(text.contains("day 0") || text.contains("type 8") || text.contains("01:30"),
                     text);
      }
   }

   @Test
   void theLegacyTextIsUsedOnlyWhenItSaysEverythingTheConditionDoes() throws Exception {
      Fixture f = new Fixture();

      // a monthly day in chosen months and a weekly one every N weeks say more than the old wording
      for(ConditionSpec spec : List.of(
         spec("monthly").time("09:00").dayOfMonth(5).months(1, 7).build(),
         spec("weekly").time("08:30").weekdays(2).interval(2).build()))
      {
         assertEquals(List.of("text of TimeCondition"),
                      f.service.validateCreate(request("t", spec), f.wiz, "u/").schedule());
      }

      // every month and every week keep the old wording
      TaskView view = f.service.validateCreate(request("t",
         spec("monthly").time("09:00").dayOfMonth(5).months(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
            .build(),
         spec("monthly").time("09:00").dayOfMonth(5).build(),
         spec("weekly").time("08:30").weekdays(2).interval(1).build(),
         spec("weekly").time("08:30").weekdays(2).build()), f.wiz, "u/");
      assertEquals(List.of("monthly on day 5 at 09:00", "monthly on day 5 at 09:00",
                           "weekly on days [2] at 08:30", "weekly on days [2] at 08:30"),
                   view.schedule());
   }

   @Test
   void severalConditionsEachGetTheirOwnLine() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.validateCreate(request("t",
         spec("daily").time("08:30").build(),
         spec("monthly").time("09:00").weekOfMonth(2).dayOfWeek(3).build(),
         spec("hourly").startTime("08:00").endTime("09:00").everyHours(1.0).weekdays(2).build()),
         f.wiz, "u/");

      assertEquals(List.of("every day at 08:30", "text of TimeCondition", "text of TimeCondition"),
                   view.schedule());
   }

   @Test
   void theTextAfterUpdatingAWeeklyTimeRangeTaskIsNotThePreBalanceTimeOfTheSanitizer()
      throws Exception
   {
      Fixture f = new Fixture();
      f.startTimeOption = false;
      TimeCondition balanced = TimeCondition.atDaysOfWeek(new int[] { 2 }, 6, 0, 0);
      balanced.setTimeRange(MORNING);
      ScheduleTask stored = taskWith("mine", balanced);
      f.store(stored);
      // the portal's sanitizer gives a condition of another type than the stored one 01:30
      doAnswer(inv -> {
         ScheduleTask task = inv.getArgument(0);
         ((TimeCondition) task.getCondition(0)).setHour(1);
         ((TimeCondition) task.getCondition(0)).setMinute(30);
         return null;
      }).when(f.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());

      TaskView view = f.service.update("mine", update(
         spec("weekly").timeRange("Morning").weekdays(2).build()), f.wiz, "u/");

      assertEquals(List.of("text of TimeCondition"), view.schedule());
   }

   @Test
   void aDryRunStoresNothing() throws Exception {
      Fixture f = new Fixture();

      f.service.validateCreate(request("t", spec("daily").timeRange("Morning").build()), f.wiz,
                               "u/");

      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   @Test
   void aTimeRangeTheUserMayNotUseOrDoesNotKnowIsRefusedNamingTheField() {
      Fixture f = new Fixture();
      assertRefused(f, spec("daily").timeRange("Lunch").build(), "conditions[0].timeRange");
      assertRefused(f, spec("daily").timeRange("Morning").time("08:30").build(),
                    "conditions[0].time");
      assertRefused(f, spec("daily").timeRange("Morning").timeZone("Europe/Berlin").build(),
                    "conditions[0].timeZone");

      f.timeRangeOption = false;
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("daily").timeRange("Morning").build()),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().contains("conditions[0].timeRange"), e.getMessage());
      assertTrue(e.getMessage().contains("time range schedule option"), e.getMessage());
   }

   @Test
   void aUserWithoutTheStartTimeOptionIsRefusedOnceHourlyAndAnExplicitTime() {
      Fixture f = new Fixture();
      f.startTimeOption = false;

      IllegalArgumentException once = refusal(f, spec("once").runAt("2030-01-01T08:30").build());
      assertTrue(once.getMessage().contains("conditions[0].type"), once.getMessage());
      assertTrue(once.getMessage().contains("start time schedule option"), once.getMessage());
      IllegalArgumentException hourly = refusal(f, spec("hourly").startTime("08:00")
                                                    .endTime("09:00").everyHours(1.0).weekdays(2)
                                                    .build());
      assertTrue(hourly.getMessage().contains("conditions[0].type"), hourly.getMessage());
      IllegalArgumentException daily = refusal(f, spec("daily").time("08:30").build());
      assertTrue(daily.getMessage().contains("conditions[0].time"), daily.getMessage());
      assertTrue(daily.getMessage().contains("start time schedule option"), daily.getMessage());
   }

   @Test
   void aUserWhoCanSetNeitherATimeNorARangeGetsThePagesDefaultStartTime() throws Exception {
      Fixture f = new Fixture();
      f.startTimeOption = false;
      f.timeRangeOption = false;

      f.service.create(request("t", spec("daily").build()), f.wiz, "u/");

      TimeCondition c = (TimeCondition) f.stored().getCondition(0);
      assertEquals(1, c.getHour());
      assertEquals(30, c.getMinute());
   }

   @Test
   void aUserWhoCanSetATimeMustGiveOneOrARange() {
      Fixture f = new Fixture();

      IllegalArgumentException e = refusal(f, spec("daily").build());
      assertTrue(e.getMessage().contains("conditions[0]"), e.getMessage());
      assertTrue(e.getMessage().contains("'time'"), e.getMessage());
      assertTrue(e.getMessage().contains("'timeRange'"), e.getMessage());
   }

   @Test
   void theRulesRunOnTheRealUserNotTheWizPrincipal() throws Exception {
      Fixture f = new Fixture();

      f.service.validateCreate(request("t", spec("daily").time("08:30").build()), f.wiz, "u/");

      ArgumentCaptor<Principal> startTime = ArgumentCaptor.forClass(Principal.class);
      ArgumentCaptor<Principal> timeRange = ArgumentCaptor.forClass(Principal.class);
      verify(f.tasks).isStartTimeEnabled(startTime.capture());
      verify(f.tasks).isTimeRangeEnabled(timeRange.capture());
      assertFalse(SRPrincipal.isWizPrincipal(startTime.getValue()));
      assertFalse(SRPrincipal.isWizPrincipal(timeRange.getValue()));
   }

   @Test
   void aOnceConditionTakesItsDateInTheGivenTimeZone() throws Exception {
      Fixture f = new Fixture();

      f.service.create(request("t", spec("once").runAt("2030-01-01T08:30")
                                  .timeZone("America/New_York").build()), f.wiz, "u/");

      TimeCondition c = (TimeCondition) f.stored().getCondition(0);
      assertEquals(TimeCondition.AT, c.getType());
      assertEquals("America/New_York", c.getTimeZone().getID());
      assertEquals(java.time.ZonedDateTime.of(2030, 1, 1, 8, 30, 0, 0,
                                              java.time.ZoneId.of("America/New_York"))
                      .toInstant(), c.getDate().toInstant());
   }

   @Test
   void conditionsAndTheShortScheduleFieldsAreNeverBothGiven() {
      Fixture f = new Fixture();
      TaskRequest both = new TaskRequest("t", "Sales/Overview", null, null, null, "daily",
                                         "08:30", null, null, null, null, null, null,
                                         List.of("a@x.com"), null, null, null, null, null, null,
                                         List.of(spec("daily").time("09:00").build()));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(both, f.wiz, "u/"));
      assertTrue(e.getMessage().contains("'conditions' and the flat schedule fields"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("'frequency'") && e.getMessage().contains("'time'"),
                 e.getMessage());
      f.store(taskWith("mine", TimeCondition.at(8, 30, 0)));
      IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", both, f.wiz, "u/"));
      assertTrue(update.getMessage().contains("'conditions' and the flat schedule fields"),
                 update.getMessage());
   }

   @Test
   void anEmptyConditionsListIsRefusedRatherThanKeepingOrClearingTheSchedule() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t"), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("'conditions' needs at least one condition"),
                 e.getMessage());
   }

   @Test
   void theSecondConditionIsNamedByItsPosition() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("daily").time("08:30").build(),
                                                spec("weekly").time("08:30").build()),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().contains("conditions[1].weekdays"), e.getMessage());
   }

   @Test
   void updateReplacesTheWholeConditionListAndKeepsTheBalancedTimeOfASameRange() throws Exception {
      Fixture f = new Fixture();
      TimeCondition balanced = TimeCondition.at(7, 15, 0);
      balanced.setTimeRange(MORNING);
      f.store(taskWith("mine", balanced));

      f.service.update("mine", update(spec("daily").timeRange("Morning").build(),
                                      spec("weekly").time("08:30").weekdays(2).build()),
                       f.wiz, "u/");

      ArgumentCaptor<ScheduleTask> captured = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(f.manager).setScheduleTask(anyString(), captured.capture(), any(), any());
      assertEquals(2, captured.getValue().getConditionCount());
      assertEquals(TimeCondition.EVERY_DAY,
                   ((TimeCondition) captured.getValue().getCondition(0)).getType());
   }

   @Test
   void aTaskOfSeveralConditionsStillRefusesTheShortFieldPatch() {
      Fixture f = new Fixture();
      ScheduleTask task = taskWith("mine", TimeCondition.at(8, 30, 0));
      task.addCondition(TimeCondition.atDaysOfWeek(new int[] { 2 }, 9, 0, 0));
      f.store(task);
      TaskRequest patch = new TaskRequest(null, null, null, null, null, null, "09:30", null, null,
                                          null, null, null, null, null, null, null, null, null,
                                          null, null);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", patch, f.wiz, "u/"));
      assertTrue(e.getMessage().contains("several time conditions"), e.getMessage());
   }

   @Test
   void aChangeTheSaveRulesWouldMakeIsRefusedNotDelivered() {
      Fixture f = new Fixture();
      // what sanitizeConditions does to a user without the start time option
      doAnswer(inv -> {
         ((TimeCondition) ((ScheduleTask) inv.getArgument(0)).getCondition(0)).setHour(1);
         return null;
      }).when(f.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class),
                                          any());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec("daily").time("08:30").build()),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().startsWith("conditions[0] would be changed when saved"),
                 e.getMessage());
   }

   @Test
   void aShortScheduleTheSaveRulesWouldChangeIsRefusedNamingTheSchedule() throws Exception {
      // what sanitizeConditions does to a user without the start time option: 01:30
      Fixture f = new Fixture();
      f.startTimeOption = false;
      doAnswer(inv -> {
         ((TimeCondition) ((ScheduleTask) inv.getArgument(0)).getCondition(0)).setHour(1);
         ((TimeCondition) ((ScheduleTask) inv.getArgument(0)).getCondition(0)).setMinute(30);
         return null;
      }).when(f.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());
      TaskRequest flat = new TaskRequest("t", "Sales/Overview", null, null, null, "daily",
                                         "08:30", null, null, null, null, null, null,
                                         List.of("a@x.com"), null, null, null, null, null, null);

      for(boolean store : new boolean[] { false, true }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> {
            if(store) {
               f.service.create(flat, f.wiz, "u/");
            }
            else {
               f.service.validateCreate(flat, f.wiz, "u/");
            }
         });
         assertTrue(e.getMessage().startsWith("the schedule would be changed when saved"),
                    e.getMessage());
         assertTrue(e.getMessage().contains("01:30"), e.getMessage());
      }

      verify(f.manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());

      // the same refusal when an update names a new time
      f.store(taskWith("mine", TimeCondition.at(8, 30, 0)));
      TaskRequest later = new TaskRequest(null, null, null, null, null, null, "09:15", null, null,
                                          null, null, null, null, null, null, null, null, null,
                                          null, null);
      IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("mine", later, f.wiz, "u/"));
      assertTrue(update.getMessage().startsWith("the schedule would be changed when saved"),
                 update.getMessage());
   }

   @Test
   void aShortScheduleThatTheSaveKeepsIsStoredAndAnUpdateOfOtherFieldsIsNotChecked()
      throws Exception
   {
      Fixture f = new Fixture();
      TaskRequest flat = new TaskRequest("t", "Sales/Overview", null, null, null, "daily",
                                         "08:30", null, null, null, null, null, null,
                                         List.of("a@x.com"), null, null, null, null, null, null);

      f.service.create(flat, f.wiz, "u/");
      assertEquals(8, ((TimeCondition) f.stored().getCondition(0)).getHour());

      // a user without the option who changes only the description keeps the stored time
      Fixture g = new Fixture();
      g.startTimeOption = false;
      doAnswer(inv -> {
         ((TimeCondition) ((ScheduleTask) inv.getArgument(0)).getCondition(0)).setHour(1);
         return null;
      }).when(g.tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class), any());
      g.store(taskWith("mine", TimeCondition.at(8, 30, 0)));
      TaskRequest describe = new TaskRequest(null, null, null, "new text", null, null, null, null,
                                             null, null, null, null, null, null, null, null, null,
                                             null, null, null);

      assertDoesNotThrow(() -> g.service.validateUpdate("mine", describe, g.wiz, "u/"));
   }

   @Test
   void theSingleReadReturnsTheConditionInTheShapeAWriteTakes() throws Exception {
      Fixture f = new Fixture();
      f.service.validateCreate(request("t",
         spec("hourly").startTime("08:00").endTime("18:00").everyHours(2.0).weekdays(2, 6)
            .build(),
         spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(6).months(1, 7).build(),
         spec("daily").timeRange("Morning").build(),
         spec("weekly").time("08:30").weekdays(2, 4).interval(2).timeZone("Europe/Berlin").build(),
         spec("once").runAt("2030-01-01T08:30").timeZone("America/New_York").build()),
         f.wiz, "u/");

      ScheduleTask task = f.lastPrepared();
      assertTrue(f.views.view(task, f.wiz, false).conditions().stream().allMatch(
         c -> c.time() == null && c.startTime() == null),
                 "a list-shaped view carries no condition fields");
      List<ConditionView> read = f.views.view(task, f.wiz, true).conditions();

      assertEquals(spec("hourly").startTime("08:00").endTime("18:00").everyHours(2.0)
                      .weekdays(2, 6).timeZoneOf(read.get(0)).build(), toSpec(read.get(0)));
      assertEquals(spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(6).months(1, 7)
                      .timeZoneOf(read.get(1)).build(), toSpec(read.get(1)));
      assertEquals("Morning", read.get(2).timeRange());
      assertNull(read.get(2).time());
      assertNull(read.get(2).timeZone());
      assertEquals(spec("weekly").time("08:30").weekdays(2, 4).interval(2)
                      .timeZone("Europe/Berlin").build(), toSpec(read.get(3)));
      assertEquals(spec("once").runAt("2030-01-01T08:30").timeZone("America/New_York").build(),
                   toSpec(read.get(4)));

      // and what was read is accepted back as it is
      Fixture again = new Fixture();
      again.service.validateCreate(request("t", read.stream().map(WizScheduleConditionsTest::toSpec)
                                              .toArray(ConditionSpec[]::new)), again.wiz, "u/");
   }

   @Test
   void aChainedConditionIsReadAsTheTaskItWaitsOn() throws Exception {
      Fixture f = new Fixture();
      f.runAfter(ALICE.convertToKey() + ":Her load");
      f.service.validateCreate(request("t", spec("chained").after("Her load").afterOwner("alice")
                                          .build()), f.wiz, "u/");

      ConditionView read = f.views.view(f.lastPrepared(), f.wiz, true).conditions().get(0);

      assertEquals("chained", read.type());
      assertEquals("Her load", read.after());
      assertEquals("alice", read.afterOwner());
      assertEquals(spec("chained").after("Her load").afterOwner("alice").build(), toSpec(read));
   }

   @Test
   void theJsonOfASingleReadIsReadBackAsAConditionByTheServerAlone() throws Exception {
      Fixture f = new Fixture();
      f.runAfter(ALICE.convertToKey() + ":Her load", "Backup Cycle");
      f.service.validateCreate(request("t",
         spec("once").runAt("2030-01-01T08:30").timeZone("America/New_York").build(),
         spec("daily").time("08:30").interval(2).weekdayOnly(true).build(),
         spec("daily").timeRange("Morning").build(),
         spec("weekly").time("08:30").weekdays(2, 4).interval(2).build(),
         spec("monthly").time("09:00").dayOfMonth(-2).build(),
         spec("monthly").time("09:00").weekOfMonth(1).dayOfWeek(6).months(1, 7).build(),
         spec("hourly").startTime("08:00").endTime("18:00").everyHours(2.0).weekdays(2).build(),
         spec("chained").after("Her load").afterOwner("alice").build(),
         spec("chained").after("Backup Cycle").build()), f.wiz, "u/");
      ObjectMapper mapper = new ObjectMapper();

      for(ConditionView read : f.views.view(f.lastPrepared(), f.wiz, true).conditions()) {
         String json = mapper.writeValueAsString(read);

         assertTrue(json.contains("\"summary\""), json);
         assertEquals(toSpec(read), mapper.readValue(json, ConditionSpec.class), json);
      }

      // only those two keys are tolerated
      assertThrows(com.fasterxml.jackson.databind.JsonMappingException.class,
                   () -> mapper.readValue("{\"type\":\"daily\",\"summry\":\"x\"}",
                                          ConditionSpec.class));
   }

   @Test
   void anHourlyIntervalIsReadBackAsItWasGiven() throws Exception {
      Fixture f = new Fixture();
      f.service.validateCreate(request("t", spec("hourly").startTime("08:00").endTime("18:00")
                                          .everyHours(1.1).weekdays(2).build()), f.wiz, "u/");

      ConditionView read = f.views.view(f.lastPrepared(), f.wiz, true).conditions().get(0);

      assertEquals(1.1, read.everyHours());
   }

   @Test
   void theServerAdvertisesTheConditionsFeature() {
      Fixture f = new Fixture();

      assertTrue(f.service.getFormatOptions(f.wiz).features().contains("conditions"));
   }

   @Test
   void aRequestWithAMisspelledKeyFailsToReadInsteadOfBeingIgnored() throws Exception {
      ObjectMapper mapper = new ObjectMapper();

      TaskRequest ok = mapper.readValue(
         "{\"name\":\"t\",\"path\":\"Sales/Overview\",\"conditions\":[{\"type\":\"hourly\"," +
         "\"startTime\":\"08:00\",\"everyHours\":1.5,\"weekdays\":[2,3]}]}", TaskRequest.class);
      assertEquals("hourly", ok.conditions().get(0).type());
      assertEquals(1.5, ok.conditions().get(0).everyHours());
      assertEquals(List.of(2, 3), ok.conditions().get(0).weekdays());

      assertEquals("daily", mapper.readValue("{\"name\":\"t\",\"frequency\":\"daily\"}",
                                             TaskRequest.class).frequency());
      assertThrows(com.fasterxml.jackson.databind.JsonMappingException.class,
                   () -> mapper.readValue("{\"name\":\"t\",\"conditon\":[]}", TaskRequest.class));
      assertThrows(com.fasterxml.jackson.databind.JsonMappingException.class,
                   () -> mapper.readValue("{\"conditions\":[{\"type\":\"daily\",\"hour\":8}]}",
                                          TaskRequest.class));
   }

   private static void assertRefused(Fixture f, ConditionSpec spec, String field) {
      IllegalArgumentException e = refusal(f, spec);
      assertTrue(e.getMessage().contains(field), e.getMessage());
   }

   private static IllegalArgumentException refusal(Fixture f, ConditionSpec spec) {
      return assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(request("t", spec), f.wiz, "u/"));
   }

   private static TaskRequest request(String name, ConditionSpec... conditions) {
      return new TaskRequest(name, "Sales/Overview", null, null, null, null, null, null, null,
                             null, null, null, null, List.of("a@x.com"), null, null, null, null,
                             null, null, Arrays.asList(conditions));
   }

   private static TaskRequest update(ConditionSpec... conditions) {
      return new TaskRequest(null, null, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null,
                             Arrays.asList(conditions));
   }

   private static Spec spec(String type) {
      return new Spec(type);
   }

   /** The condition view as the request that would make it. */
   private static ConditionSpec toSpec(ConditionView v) {
      return new ConditionSpec(v.type(), v.runAt(), v.time(), v.timeRange(), v.interval(),
                               v.weekdayOnly(), v.weekdays(), v.dayOfMonth(), v.weekOfMonth(),
                               v.dayOfWeek(), v.months(), v.startTime(), v.endTime(),
                               v.everyHours(), v.after(), v.afterOwner(), v.timeZone());
   }

   private static ScheduleTask taskWith(String name, TimeCondition condition) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(BOB);
      task.setEnabled(true);
      task.addCondition(condition);
      ViewsheetAction action = new ViewsheetAction();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG);
      action.setViewsheet(entry.toIdentifier());
      action.setEmails("a@x.com");
      action.setFileFormat("Excel");
      task.addAction(action);
      return task;
   }

   /** Builds a {@link ConditionSpec} one field at a time. */
   private static final class Spec {
      private final String type;
      private String runAt, time, timeRange, startTime, endTime, after, afterOwner, timeZone;
      private Integer interval, dayOfMonth, weekOfMonth, dayOfWeek;
      private Boolean weekdayOnly;
      private List<Integer> weekdays, months;
      private Double everyHours;

      Spec(String type) {
         this.type = type;
      }

      Spec runAt(String v) { runAt = v; return this; }
      Spec time(String v) { time = v; return this; }
      Spec timeRange(String v) { timeRange = v; return this; }
      Spec startTime(String v) { startTime = v; return this; }
      Spec endTime(String v) { endTime = v; return this; }
      Spec after(String v) { after = v; return this; }
      Spec afterOwner(String v) { afterOwner = v; return this; }
      Spec timeZone(String v) { timeZone = v; return this; }
      Spec interval(int v) { interval = v; return this; }
      Spec dayOfMonth(int v) { dayOfMonth = v; return this; }
      Spec weekOfMonth(int v) { weekOfMonth = v; return this; }
      Spec dayOfWeek(int v) { dayOfWeek = v; return this; }
      Spec everyHours(double v) { everyHours = v; return this; }
      Spec weekdayOnly(boolean v) { weekdayOnly = v; return this; }
      Spec weekdays(Integer... v) { weekdays = List.of(v); return this; }
      Spec months(Integer... v) { months = List.of(v); return this; }

      /** The zone the view reports, so a read-back is compared with what was asked. */
      Spec timeZoneOf(ConditionView view) {
         timeZone = view.timeZone();
         return this;
      }

      ConditionSpec build() {
         return new ConditionSpec(type, runAt, time, timeRange, interval, weekdayOnly, weekdays,
                                  dayOfMonth, weekOfMonth, dayOfWeek, months, startTime, endTime,
                                  everyHours, after, afterOwner, timeZone);
      }
   }

   /** The service with every collaborator a mock and the portal's condition conversion real. */
   static final class Fixture {
      final SecurityEngine engine = mock(SecurityEngine.class);
      final AssetRepository assets = mock(AssetRepository.class);
      final ScheduleManager manager = mock(ScheduleManager.class);
      final ScheduleTaskService tasks = mock(ScheduleTaskService.class);
      final ScheduleService scheduleService = mock(ScheduleService.class);
      final ScheduleTaskFolderService folders = mock(ScheduleTaskFolderService.class);
      final WizDashboardAccess access = new WizDashboardAccess(assets, engine);
      final WizScheduleViews views = new WizScheduleViews(
         scheduleService, tasks, access, condition -> "text of " + condition.getClass().getSimpleName());
      final WizScheduleService service = new WizScheduleService(
         access, manager, tasks, scheduleService, folders, views,
         new WizScheduleConditions(scheduleService, tasks),
         new WizScheduleService.Environment() {
            @Override
            public VSBookmarkInfo[] bookmarks(AssetEntry entry, IdentityID caller) {
               return new VSBookmarkInfo[] {
                  new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, caller,
                                     false, 1L) };
            }

            @Override
            public String sender(IdentityID caller) {
               return "bob@x.com";
            }

            @Override
            public boolean fromEmailEnabled() {
               return false;
            }

            @Override
            public List<String> defaultSenders(IdentityID caller) {
               return List.of("bob@x.com");
            }

            @Override
            public WizScheduleOptionsService.DashboardLists dashboardLists(
               AssetEntry entry, Principal user) throws Exception
            {
               dashboardReads++;

               if(dashboardUnreadable) {
                  throw new IllegalStateException("cannot be opened");
               }

               return dashboardNames;
            }
         });
      final SRPrincipal wiz;
      final List<ScheduleTask> prepared = new ArrayList<>();
      boolean startTimeOption = true;
      boolean timeRangeOption = true;
      /** Whether the user holds the email delivery option: without it the save drops the email. */
      boolean emailDeliveryOption = true;
      /** Whether the user holds the Save to Disk option, and the server's property allows it. */
      boolean saveToDiskOption = true;
      /** The same for the Notification of Task Status option. */
      boolean notificationOption = true;
      /** The server locations the Save to Disk action offers (none: any path is allowed). */
      List<ServerLocation> serverLocations = List.of();
      /** What the dashboard lists for an alert and a CSV export, and how often it was read. */
      WizScheduleOptionsService.DashboardLists dashboardNames =
         new WizScheduleOptionsService.DashboardLists(
            List.of(new WizScheduleOptionsService.HighlightView("Chart1", "High"),
                    new WizScheduleOptionsService.HighlightView("Text1", "Low")),
            List.of("Table1", "Table2"));
      int dashboardReads;
      boolean dashboardUnreadable;
      /** Whether the Options tab offers the Execute As picker, and to whom. */
      boolean executeAsOffered = true;
      /** An Execute As the save refuses, as the save's own permission check does. */
      String executeAsRefused;
      /** An Execute As the save cannot resolve: it keeps the task's own identity. */
      String executeAsUnresolvable;
      /** A task id whose loop check fails, as the portal's own cycle check does. */
      private String cycleTask;

      Fixture() {
         wiz = new SRPrincipal(BOB, new IdentityID[0], new String[0], ORG, 42L);
         wiz.setProperty("wiz", "true");

         try {
            when(engine.checkPermission(any(), any(ResourceType.class), anyString(),
                                        any(ResourceAction.class))).thenReturn(true);
            when(assets.containsEntry(any(AssetEntry.class))).thenReturn(true);
            when(tasks.getVSMailFormatNames()).thenReturn(List.of("Excel", "PDF", "CSV"));
            when(tasks.getVSSaveFormatNames()).thenReturn(
               List.of("Excel", "PowerPoint", "PDF", "HTML", "PNG", "CSV"));
            when(tasks.getServerLocations(any())).thenAnswer(inv -> serverLocations);
            when(tasks.getActionFeatures(any())).thenAnswer(
               inv -> new ScheduleTaskService.ActionFeatures(
                  notificationOption, saveToDiskOption, emailDeliveryOption, true));
            when(manager.getScheduleTasks(any(Principal.class))).thenReturn(new Vector<>());
            when(manager.getScheduleTask(anyString())).thenAnswer(
               inv -> held.get((String) inv.getArgument(0)));
            installScheduleTabSave();
            when(tasks.isStartTimeEnabled(any())).thenAnswer(inv -> startTimeOption);
            when(tasks.isTimeRangeEnabled(any())).thenAnswer(inv -> timeRangeOption);
            when(tasks.getLocaleOptions()).thenReturn(
               List.of(new ScheduleTaskService.LocaleOption("en_US", "English (US)"),
                       new ScheduleTaskService.LocaleOption("de", "German")));
            when(tasks.getExecuteAsChoices(any())).thenAnswer(inv -> executeAsOffered ?
               Optional.of(new ScheduleTaskService.ExecuteAsChoices(
                  List.of(BOB, ALICE), List.of(new IdentityID("staff", ORG)))) :
               Optional.empty());
            when(tasks.getAllowedTimeRanges(any())).thenReturn(List.of(NIGHT, MORNING));
            when(scheduleService.getScheduleTaskNamesModel(any())).thenReturn(
               ScheduleTaskNamesModel.builder().build());
            // the portal's setTaskCondition: the real model conversion, then the task gets it
            when(scheduleService.setTaskCondition(anyString(), anyInt(), any(), any(),
                                                  any(ScheduleTask.class), any()))
               .thenAnswer(inv -> {
                  Object model = inv.getArgument(2);
                  ScheduleTask task = inv.getArgument(4);
                  Object condition = new ScheduleConditionService().getConditionFromModel(
                     (inetsoft.web.admin.schedule.model.ScheduleConditionModel) model);

                  if(condition instanceof CompletionCondition completion &&
                     completion.getTaskName().equals(cycleTask))
                  {
                     throw new MessageException("The task would depend on itself: dependency " +
                                                "cycle");
                  }

                  task.addCondition((inetsoft.sree.schedule.ScheduleCondition) condition);
                  return condition instanceof TimeCondition time ? time.getTimeRange() : null;
               });
            doAnswer(inv -> {
               prepared.add(inv.getArgument(0));
               return null;
            }).when(tasks).sanitizeConditions(any(ScheduleTask.class), any(ScheduleTask.class),
                                              any());
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }
      }

      /** The Run After list: the ids the portal's names model returns. */
      void runAfter(String... ids) {
         ScheduleTaskNamesModel.Builder builder = ScheduleTaskNamesModel.builder();

         for(String id : ids) {
            builder.addAllTasks(NameLabelTuple.builder().name(id).label(id).build());
         }

         when(scheduleService.getScheduleTaskNamesModel(any())).thenReturn(builder.build());
      }

      void cycleOn(String id) {
         cycleTask = id;
      }

      void store(ScheduleTask task) {
         held.put(task.getTaskId(), task);
      }

      /** The tasks the manager holds, by id. */
      final Map<String, ScheduleTask> held = new HashMap<>();
      /** The condition or action each editor model handed to the save stands for. */
      final Map<Object, Object> itemOf = new IdentityHashMap<>();

      /**
       * Stands in for the Schedule tab's save ({@link ScheduleTaskService}), which has its own
       * tests: the editor model maps back to the conditions it was made of, the schedule options
       * are sanitized for the principal the save is made for (the call the tests stub), and a
       * save stores the task with the manager.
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
            inv -> actionModel(inv.getArgument(0)));
         when(tasks.getEditorModel(any(ScheduleTask.class), any())).thenAnswer(
            inv -> editorModel(inv.getArgument(0)));
         when(tasks.canDeleteTask(any(), any())).thenReturn(true);
         when(tasks.validateTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            return candidate(model, held.get(model.oldTaskName()), inv.getArgument(2));
         });
         when(tasks.saveTask(any(), any(), any(), anyBoolean(), any())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            ScheduleTask task = candidate(model, held.get(model.oldTaskName()),
                                          inv.getArgument(2));
            manager.setScheduleTask(task.getTaskId(), task, null, inv.getArgument(2));
            held.put(task.getTaskId(), task);
            String id = task.getTaskId();
            return mock(ScheduleTaskDialogModel.class, withSettings().defaultAnswer(
               call -> "name".equals(call.getMethod().getName()) ? id : null));
         });
         when(tasks.createTask(any(), any(), any(), any(), any(), anyBoolean())).thenAnswer(inv -> {
            ScheduleTaskEditorModel model = inv.getArgument(0);
            Principal principal = inv.getArgument(3);
            ScheduleTask task = candidate(model, tasks.newTask(model.taskName(), principal),
                                          principal);

            if((Boolean) inv.getArgument(5)) {
               manager.setScheduleTask(task.getTaskId(), task, inv.getArgument(1), principal);
               held.put(task.getTaskId(), task);
            }

            return task;
         });
      }

      private ScheduleConditionModel conditionModel(Object condition, Integer index) {
         ScheduleConditionModel model = mock(ScheduleConditionModel.class);
         when(model.originalIndex()).thenReturn(index);
         itemOf.put(model, condition);
         return model;
      }

      /**
       * The Schedule tab's model of an action: a real model for a dashboard action, with the
       * fields the actions of a request set, and a stand-in for any other kind.
       */
      private ScheduleActionModel actionModel(Object action) {
         ScheduleActionModel model;

         if(action instanceof ViewsheetAction dashboard) {
            List<VSBookmarkInfoModel> bookmarks = new ArrayList<>();
            String[] names = dashboard.getBookmarks();

            for(int i = 0; names != null && i < names.length; i++) {
               bookmarks.add(VSBookmarkInfoModel.builder()
                                .name(names[i])
                                .type(dashboard.getBookmarkTypes()[i])
                                .owner(dashboard.getBookmarkUsers()[i])
                                .build());
            }

            boolean email = dashboard.getEmails() != null && !dashboard.getEmails().isEmpty();
            model = GeneralActionModel.builder()
               .actionType("ViewsheetAction")
               .actionClass("GeneralActionModel")
               .label("Dashboard")
               .sheet(dashboard.getViewsheet())
               .bookmarks(bookmarks)
               .deliverEmailsEnabled(email)
               .to(dashboard.getEmails())
               .ccAddress(dashboard.getCCAddresses())
               .bccAddress(dashboard.getBCCAddresses())
               .subject(dashboard.getSubject())
               .htmlMessage(dashboard.isMessageHtml())
               .message(dashboard.getMessage())
               .format(dashboard.getFileFormat())
               .bundledAsZip(dashboard.isCompressFile())
               .useCredential(dashboard.isUseCredential())
               .secretId(dashboard.isUseCredential() ? dashboard.getSecretId() : null)
               .password(!dashboard.isUseCredential() && dashboard.getPassword() != null &&
                            !dashboard.getPassword().isEmpty() ?
                            inetsoft.report.internal.Util.PLACEHOLDER_PASSWORD : null)
               .attachmentName(dashboard.getAttachmentName())
               .deliverLink(dashboard.isDeliverLink())
               .emailMatchLayout(dashboard.isMatchLayout())
               .emailExpandSelections(dashboard.isExpandSelections())
               .emailOnlyDataComponents(dashboard.isOnlyDataComponents())
               .exportAllTabbedTables(dashboard.isExportAllTabbedTables())
               .csvExportModel(CSVConfigModel.builder().from(dashboard.getEmailCSVConfig())
                                  .build())
               .parameters(new ScheduleConditionService().getParameterModelList(
                  dashboard.getViewsheetRequest()))
               .notificationEnabled(dashboard.getNotifications() != null &&
                                       !dashboard.getNotifications().isEmpty())
               .notifications(dashboard.getNotifications())
               .notifyIfFailed(dashboard.isNotifyError())
               .link(dashboard.isLink())
               .saveToServerEnabled(dashboard.getSaveFormats().length > 0)
               .saveMatchLayout(dashboard.isSaveToServerMatch())
               .saveExpandSelections(dashboard.isSaveToServerExpandSelections())
               .saveOnlyDataComponents(dashboard.isSaveToServerOnlyDataComponents())
               .saveExportAllTabbedTables(dashboard.isSaveExportAllTabbedTables())
               .csvSaveModel(CSVConfigModel.builder().from(dashboard.getSaveCSVConfig()).build())
               .highlightsSelected(dashboard.getAlerts() != null && dashboard.getAlerts().length > 0)
               .highlightAssemblies(alertField(dashboard, true))
               .highlightNames(alertField(dashboard, false))
               .saveFormats(Arrays.stream(dashboard.getSaveFormats()).mapToObj(String::valueOf)
                               .toArray(String[]::new))
               .filePaths(Arrays.stream(dashboard.getSaveFormats())
                             .mapToObj(dashboard::getFilePath).toList())
               .serverFilePaths(Arrays.stream(dashboard.getSaveFormats()).mapToObj(format ->
                  ServerPathInfoModel.builder().from(dashboard.getFilePathInfo(format))
                     .oldFormat(format).build()).toList())
               .build();
         }
         else {
            model = mock(ScheduleActionModel.class);
         }

         itemOf.put(model, action);
         return model;
      }

      /** The password the portal's save finds for a path inside a server location, or null. */
      private String locationPassword(ServerPathInfoModel path) {
         for(ServerLocation location : serverLocations) {
            ServerPathInfoModel info = location.pathInfoModel();

            if(info != null && path.path() != null && path.path().startsWith(location.path() + "/") &&
               java.util.Objects.equals(info.username(), path.username()))
            {
               return LOCATION_PASSWORD;
            }
         }

         return null;
      }

      /** The stored password of every server location of the fixture. */
      static final String LOCATION_PASSWORD = "location-secret";

      private static List<String> alertField(ViewsheetAction dashboard, boolean assembly) {
         List<String> values = new ArrayList<>();

         if(dashboard.getAlerts() != null) {
            for(ScheduleAlert alert : dashboard.getAlerts()) {
               values.add(assembly ? alert.getElementId() : alert.getHighlightName());
            }
         }

         return values;
      }

      /**
       * What the save's {@code getActionFromModel} makes of an action model: the action the model
       * stands for when it came from {@link #actionModel}, else (a model the request built) the
       * action its fields describe; a placeholder password stands for the stored one.
       */
      private ScheduleAction actionFrom(ScheduleActionModel model, ScheduleTask existing) {
         Object known = itemOf.get(model);

         if(known != null) {
            return (ScheduleAction) known;
         }

         GeneralActionModel general = (GeneralActionModel) model;
         ViewsheetAction action = new ViewsheetAction();
         action.setViewsheet(general.sheet());
         List<VSBookmarkInfoModel> bookmarks = general.bookmarks();

         if(bookmarks != null && !bookmarks.isEmpty()) {
            action.setBookmarks(bookmarks.stream().map(VSBookmarkInfoModel::name)
                                   .toArray(String[]::new));
            action.setBookmarkTypes(bookmarks.stream().mapToInt(VSBookmarkInfoModel::type)
                                       .toArray());
            action.setBookmarkUsers(bookmarks.stream().map(VSBookmarkInfoModel::owner)
                                       .toArray(IdentityID[]::new));
         }

         if(Boolean.TRUE.equals(general.deliverEmailsEnabled())) {
            action.setEmails(general.to());
            action.setCCAddresses(general.ccAddress());
            action.setBCCAddresses(general.bccAddress());
            action.setSubject(general.subject());
            action.setMessage(general.message());
            action.setMessageHtml(Boolean.TRUE.equals(general.htmlMessage()));
            action.setFileFormat(general.format());
            action.setCompressFile(Boolean.TRUE.equals(general.bundledAsZip()));
            action.setAttachmentName(general.attachmentName());
            action.setDeliverLink(Boolean.TRUE.equals(general.deliverLink()));
            action.setFrom(general.fromEmail());
            action.setUseCredential(Boolean.TRUE.equals(general.useCredential()));
            action.setSecretId(general.secretId());
            String password = general.password();

            if(inetsoft.report.internal.Util.PLACEHOLDER_PASSWORD.equals(password)) {
               Integer index = general.originalIndex();
               password = index != null && existing != null &&
                  index < existing.getActionCount() &&
                  existing.getAction(index) instanceof ViewsheetAction old ? old.getPassword() :
                  null;
            }

            action.setPassword(password);

            if(general.csvExportModel() != null) {
               action.setEmailCSVConfig(new CSVConfig(general.csvExportModel()));
            }
         }

         if(Boolean.TRUE.equals(general.notificationEnabled())) {
            action.setNotifications(general.notifications());
            action.setNotifyError(Boolean.TRUE.equals(general.notifyIfFailed()));
            action.setLink(Boolean.TRUE.equals(general.link()));
         }

         if(Boolean.TRUE.equals(general.saveToServerEnabled())) {
            Integer index = general.originalIndex();
            ViewsheetAction old = index != null && existing != null &&
               index < existing.getActionCount() &&
               existing.getAction(index) instanceof ViewsheetAction o ? o : null;

            for(int i = 0; i < general.saveFormats().length; i++) {
               int format = Integer.parseInt(general.saveFormats()[i]);
               ServerPathInfoModel path = general.serverFilePaths().get(i);
               String password = path.password();

               if(inetsoft.report.internal.Util.PLACEHOLDER_PASSWORD.equals(password)) {
                  // a path in a server location logs in with the location's stored password
                  password = locationPassword(path);

                  if(password == null) {
                     ServerPathInfo was = old == null ? null :
                        old.getFilePathInfo(path.oldFormat());
                     password = was != null && java.util.Objects.equals(was.getUsername(),
                                                                        path.username()) ?
                        was.getPassword() : null;
                  }
               }

               action.setFilePath(format, path.ftp() ? (path.useCredential() ?
                  new ServerPathInfo(path) : new ServerPathInfo(path.path(), path.username(),
                                                                password)) :
                  new ServerPathInfo(path.path(), null, null));
            }
         }

         if(general.csvSaveModel() != null) {
            action.setSaveCSVConfig(new CSVConfig(general.csvSaveModel()));
         }

         action.setSaveToServerMatch(!Boolean.FALSE.equals(general.saveMatchLayout()));
         action.setSaveToServerExpandSelections(Boolean.TRUE.equals(general.saveExpandSelections()));
         action.setSaveToServerOnlyDataComponents(
            Boolean.TRUE.equals(general.saveOnlyDataComponents()));
         action.setSaveExportAllTabbedTables(
            Boolean.TRUE.equals(general.saveExportAllTabbedTables()));

         if(Boolean.TRUE.equals(general.highlightsSelected()) &&
            general.highlightAssemblies() != null)
         {
            ScheduleAlert[] alerts = new ScheduleAlert[general.highlightAssemblies().size()];

            for(int i = 0; i < alerts.length; i++) {
               alerts[i] = new ScheduleAlert();
               alerts[i].setElementId(general.highlightAssemblies().get(i));
               alerts[i].setHighlightName(general.highlightNames().get(i));
            }

            action.setAlerts(alerts);
         }

         action.setMatchLayout(!Boolean.FALSE.equals(general.emailMatchLayout()));
         action.setExpandSelections(Boolean.TRUE.equals(general.emailExpandSelections()));
         action.setOnlyDataComponents(Boolean.TRUE.equals(general.emailOnlyDataComponents()));
         action.setExportAllTabbedTables(Boolean.TRUE.equals(general.exportAllTabbedTables()));
         RepletRequest request = new RepletRequest();
         general.parameters().forEach(p -> new ScheduleConditionService().setParameter(p, request));
         action.setViewsheetRequest(request);
         return action;
      }

      /**
       * What the save's sanitizer does without the email delivery option: an action that replaces
       * a stored action of the same dashboard with an email gets that email back whatever the
       * request set, any other action gets no email at all.
       */
      private void sanitizeEmail(ScheduleAction action, ScheduleAction stored) {
         if(emailDeliveryOption || !(action instanceof ViewsheetAction dashboard)) {
            return;
         }

         if(stored instanceof ViewsheetAction old &&
            java.util.Objects.equals(old.getViewsheet(), dashboard.getViewsheet()) &&
            old.getEmails() != null && !old.getEmails().isEmpty())
         {
            dashboard.setEmails(old.getEmails());
            dashboard.setCCAddresses(old.getCCAddresses());
            dashboard.setBCCAddresses(old.getBCCAddresses());
            dashboard.setFrom(old.getFrom());
            dashboard.setSubject(old.getSubject());
            dashboard.setMessage(old.getMessage());
            dashboard.setFileFormat(old.getFileFormat());
            dashboard.setDeliverLink(old.isDeliverLink());
            dashboard.setMatchLayout(old.isMatchLayout());
            dashboard.setExpandSelections(old.isExpandSelections());
            dashboard.setOnlyDataComponents(old.isOnlyDataComponents());
            dashboard.setExportAllTabbedTables(old.isExportAllTabbedTables());
            dashboard.setEmailCSVConfig(old.getEmailCSVConfig());
            dashboard.setAttachmentName(old.getAttachmentName());
            dashboard.setCompressFile(old.isCompressFile());
            dashboard.setUseCredential(old.isUseCredential());
            dashboard.setSecretId(old.getSecretId());
            dashboard.setPassword(old.getPassword());
            return;
         }

         dashboard.setEmails(null);
         dashboard.setCCAddresses(null);
         dashboard.setBCCAddresses(null);
         dashboard.setSubject(null);
         dashboard.setMessage(null);
         dashboard.setFileFormat(null);
         dashboard.setCompressFile(false);
         dashboard.setPassword(null);
         dashboard.setMatchLayout(false);
      }

      /**
       * What the save's sanitizer does without the Save to Disk and the Notification of Task
       * Status options: an action that replaces a stored action of the same dashboard gets the
       * stored files, layout and CSV settings (or the stored notification) back, any other action
       * gets none.
       */
      private void sanitizeDelivery(ScheduleAction action, ScheduleAction stored) {
         if(!(action instanceof ViewsheetAction dashboard)) {
            return;
         }

         ViewsheetAction old = stored instanceof ViewsheetAction o &&
            java.util.Objects.equals(o.getViewsheet(), dashboard.getViewsheet()) ? o : null;

         if(!saveToDiskOption) {
            for(int format : dashboard.getSaveFormats()) {
               dashboard.setFilePath(format, (ServerPathInfo) null);
            }

            dashboard.setSaveCSVConfig(null);
            dashboard.setSaveToServerMatch(false);
            dashboard.setSaveToServerExpandSelections(false);
            dashboard.setSaveToServerOnlyDataComponents(false);
            dashboard.setSaveExportAllTabbedTables(false);

            if(old != null && old.getSaveFormats().length > 0) {
               old.getFilePathsMap().forEach(dashboard::setFilePath);
               dashboard.setSaveCSVConfig(old.getSaveCSVConfig());
               dashboard.setSaveToServerMatch(old.isSaveToServerMatch());
               dashboard.setSaveToServerExpandSelections(old.isSaveToServerExpandSelections());
               dashboard.setSaveToServerOnlyDataComponents(old.isSaveToServerOnlyDataComponents());
               dashboard.setSaveExportAllTabbedTables(old.isSaveExportAllTabbedTables());
            }
         }

         if(!notificationOption) {
            if(old != null && old.getNotifications() != null && !old.getNotifications().isEmpty()) {
               dashboard.setNotifications(old.getNotifications());
               dashboard.setNotifyError(old.isNotifyError());
               dashboard.setLink(old.isLink());
            }
            else {
               dashboard.setNotifications(null);
               dashboard.setNotifyError(false);
               dashboard.setLink(false);
            }
         }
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
                        .startFrom(task.getStartDate() == null ? 0L :
                                      task.getStartDate().getTime())
                        .stopOn(task.getEndDate() == null ? 0L : task.getEndDate().getTime())
                        .timeZone(task.getTimeZone())
                        .locale("en_US".equals(task.getLocale()) ? "English (US)" :
                                   "de".equals(task.getLocale()) ? "German" : null)
                        .idName(task.getIdentity() == null ? null :
                                   task.getIdentity().getIdentityID().getName())
                        .idType(task.getIdentity() == null ? 0 : task.getIdentity().getType())
                        .build());

         for(int i = 0; i < task.getConditionCount(); i++) {
            builder.addConditions(conditionModel(task.getCondition(i), i));
         }

         for(int i = 0; i < task.getActionCount(); i++) {
            builder.addActions(actionModel(task.getAction(i)));
         }

         return builder.build();
      }

      private ScheduleTask candidate(ScheduleTaskEditorModel model, ScheduleTask existing,
                                     Principal principal)
         throws Exception
      {
         ScheduleTask task = existing.clone();

         for(int i = task.getConditionCount() - 1; i >= 0; i--) {
            task.removeCondition(i);
         }

         for(int i = task.getActionCount() - 1; i >= 0; i--) {
            task.removeAction(i);
         }

         model.conditions().forEach(m -> task.addCondition((ScheduleCondition) itemOf.get(m)));
         model.actions().forEach(m -> {
            ScheduleAction action = actionFrom(m, existing);
            Integer at = m.originalIndex();
            ScheduleAction was = at == null || at >= existing.getActionCount() ? null :
               existing.getAction(at);
            sanitizeEmail(action, was);
            sanitizeDelivery(action, was);
            task.addAction(action);
         });
         applyOptions(model.options(), task);
         tasks.sanitizeConditions(task, existing, principal);

         for(int i = 0; i < task.getActionCount(); i++) {
            tasks.sanitizeAction(task.getAction(i), null, principal);
         }

         return task;
      }

      /**
       * What the Schedule tab's save does with the Options tab model: the dates, the delete flag,
       * the zone, the locale (by its label) and the Execute As identity, which the save refuses
       * when it is not allowed and leaves unchanged when it cannot be resolved.
       */
      private void applyOptions(TaskOptionsPaneModel options, ScheduleTask task)
         throws Exception
      {
         task.setEnabled(options.enabled());
         task.setDescription(options.description());
         task.setDeleteIfNoMoreRun(options.deleteIfNotScheduledToRun());
         task.setStartDate(options.startFrom() > 0 ? new Date(options.startFrom()) : null);
         task.setEndDate(options.stopOn() > 0 ? new Date(options.stopOn()) : null);
         task.setTimeZone(options.timeZone());
         task.setLocale("English (US)".equals(options.locale()) ? "en_US" :
                           "German".equals(options.locale()) ? "de" : null);

         if(options.idName() != null) {
            if(options.idName().equals(executeAsRefused)) {
               throw new inetsoft.sree.security.SecurityException(
                  "Unauthorized assignment of task run-as identity \"" + options.idName() +
                  "\" by someone");
            }

            if(!options.idName().equals(executeAsUnresolvable)) {
               Identity identity = mock(Identity.class);
               when(identity.getType()).thenReturn(options.idType());
               when(identity.getIdentityID()).thenReturn(
                  new IdentityID(options.idName(), ORG));
               task.setIdentity(identity);
            }
         }
         else if(executeAsOffered) {
            task.setIdentity(null);
         }
      }

      /** The task of the last create or update that reached the store. */
      ScheduleTask stored() throws Exception {
         ArgumentCaptor<ScheduleTask> captured = ArgumentCaptor.forClass(ScheduleTask.class);
         verify(manager).setScheduleTask(anyString(), captured.capture(), any(), any());
         return captured.getValue();
      }

      /** The task the last dry run built (it reached the portal's condition sanitizer). */
      ScheduleTask lastPrepared() {
         return prepared.get(prepared.size() - 1);
      }
   }
}
