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
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.uql.util.Identity;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.Catalog;
import inetsoft.web.wiz.service.WizScheduleConditionsTest.Fixture;
import inetsoft.web.wiz.service.WizScheduleService.OptionsSpec;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563, the Options tab of the Schedule page through the dashboard schedule tools:
 * Start From and Stop On, delete if not scheduled to run again, the task's time zone, Execute As
 * and the locale. Pins that only the options a request carries change, that a null clears an
 * option, the rules the page enforces (the stop date after the start date, the Execute As the
 * user may assign, the locales the server offers), that nothing the Schedule tab's save would
 * change is dropped silently, and that the single read returns what a write takes.
 */
@Tag("core")
class WizScheduleTaskOptionsTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);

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
   void aCreateStoresEveryOptionAndTheViewReadsThemBack() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", options(
         "startFrom", "2026-12-01", "stopOn", "2027-06-30", "deleteIfNotScheduled", true,
         "timeZone", "America/New_York", "locale", "en_US",
         "executeAs", Map.of("type", "group", "name", "staff"))), f.wiz, "u/");

      ScheduleTask task = f.stored();
      ZoneId zone = ZoneId.of("America/New_York");
      assertEquals(LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
                   task.getStartDate().getTime());
      assertEquals(LocalDate.of(2027, 6, 30).atStartOfDay(zone).toInstant().toEpochMilli(),
                   task.getEndDate().getTime());
      assertTrue(task.isDeleteIfNoMoreRun());
      assertEquals("America/New_York", task.getTimeZone());
      assertEquals("en_US", task.getLocale());
      assertEquals(Identity.GROUP, task.getIdentity().getType());
      assertEquals("staff", task.getIdentity().getIdentityID().getName());

      assertEquals("2026-12-01", view.options().startFrom());
      assertEquals("2027-06-30", view.options().stopOn());
      assertTrue(view.options().deleteIfNotScheduled());
      assertEquals("America/New_York", view.options().timeZone());
      assertEquals("en_US", view.options().locale());
      assertEquals("group", view.options().executeAs().type());
      assertEquals("staff", view.options().executeAs().name());
   }

   @Test
   void theTasksOwnTimeZoneIsNotTheZoneOfItsCondition() throws Exception {
      Fixture f = new Fixture();
      TaskRequest request = new TaskRequest("t", "Sales/Overview", null, null, null, "daily",
                                            "08:30", null, null, null, null, null,
                                            "Europe/Berlin", List.of("a@x.com"), null, null,
                                            null, null, null, null, null,
                                            options("timeZone", "Asia/Tokyo"));

      f.service.create(request, f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertEquals("Asia/Tokyo", task.getTimeZone());
      assertEquals("Europe/Berlin", ((TimeCondition) task.getCondition(0)).getTimeZone().getID());
   }

   @Test
   void anUpdateChangesOnlyTheOptionsItCarries() throws Exception {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setStartDate(date("2026-01-10", "UTC"));
      stored.setEndDate(date("2026-12-31", "UTC"));
      stored.setDeleteIfNoMoreRun(true);
      stored.setTimeZone("UTC");
      stored.setLocale("de");
      f.store(stored);

      f.service.update("mine", update(options("deleteIfNotScheduled", false)), f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertFalse(task.isDeleteIfNoMoreRun());
      assertEquals(date("2026-01-10", "UTC"), task.getStartDate());
      assertEquals(date("2026-12-31", "UTC"), task.getEndDate());
      assertEquals("UTC", task.getTimeZone());
      assertEquals("de", task.getLocale());
   }

   @Test
   void aNullClearsTheDatesTheZoneTheLocaleAndTheExecuteAs() throws Exception {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setStartDate(date("2026-01-10", "UTC"));
      stored.setEndDate(date("2026-12-31", "UTC"));
      stored.setTimeZone("UTC");
      stored.setLocale("de");
      Identity identity = mock(Identity.class);
      when(identity.getType()).thenReturn(Identity.USER);
      when(identity.getIdentityID()).thenReturn(new IdentityID("alice", ORG));
      stored.setIdentity(identity);
      f.store(stored);

      f.service.update("mine", update(options("startFrom", null, "stopOn", null,
                                              "timeZone", null, "locale", null,
                                              "executeAs", null)), f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertNull(task.getStartDate());
      assertNull(task.getEndDate());
      assertNull(task.getTimeZone());
      assertNull(task.getLocale());
      assertNull(task.getIdentity());
   }

   @Test
   void theStopDateMustBeAfterTheStartDateNamingTheField() {
      Fixture f = new Fixture();

      for(String stop : new String[] { "2026-12-01", "2026-11-30" }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.validateCreate(create("t", options(
               "startFrom", "2026-12-01", "stopOn", stop)), f.wiz, "u/"));
         assertTrue(e.getMessage().contains("options.stopOn"), e.getMessage());
         assertTrue(e.getMessage().contains("after the Start From date"), e.getMessage());
      }
   }

   @Test
   void aStartDateNotBeforeTheStoredStopDateIsRefusedNamingTheStartField() {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setEndDate(date("2026-12-31", "UTC"));
      stored.setTimeZone("UTC");
      f.store(stored);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", update(options("startFrom", "2027-01-01")),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().contains("options.startFrom"), e.getMessage());
   }

   @Test
   void aDateThatIsNotADateAndAnUnknownOptionAreRefusedNamingTheField() {
      Fixture f = new Fixture();

      IllegalArgumentException date = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("startFrom", "12/01/2026")),
                                        f.wiz, "u/"));
      assertTrue(date.getMessage().contains("options.startFrom"), date.getMessage());
      assertTrue(date.getMessage().contains("yyyy-MM-dd"), date.getMessage());

      IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("startDate", "2026-12-01")),
                                        f.wiz, "u/"));
      assertTrue(unknown.getMessage().contains("unknown field \"startDate\""),
                 unknown.getMessage());
      assertTrue(unknown.getMessage().contains("startFrom"), unknown.getMessage());

      IllegalArgumentException flag = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("deleteIfNotScheduled", "yes")),
                                        f.wiz, "u/"));
      assertTrue(flag.getMessage().contains("options.deleteIfNotScheduled"), flag.getMessage());
   }

   @Test
   void aTimeZoneTheServerDoesNotKnowIsRefusedNotStoredAsGmt() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("timeZone", "Mars/Olympus")),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().contains("options.timeZone"), e.getMessage());
   }

   @Test
   void aLocaleIsAcceptedByCodeOrLabelAndAnUnknownOneIsRefusedListingTheOffered()
      throws Exception
   {
      Fixture f = new Fixture();

      f.service.validateCreate(create("t", options("locale", "English (US)")), f.wiz, "u/");
      f.service.validateCreate(create("t", options("locale", "en-US")), f.wiz, "u/");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("locale", "klingon")), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("options.locale"), e.getMessage());
      assertTrue(e.getMessage().contains("default, en_US, de"), e.getMessage());
   }

   @Test
   void executeAsNeedsAKnownTypeAndANameAndNoOtherKey() {
      Fixture f = new Fixture();

      assertExecuteAsRefused(f, Map.of("type", "role", "name", "x"), "options.executeAs.type");
      assertExecuteAsRefused(f, Map.of("type", "user"), "options.executeAs.name");
      assertExecuteAsRefused(f, Map.of("type", "user", "name", "x", "id", "1"),
                             "unknown field \"id\"");
      assertExecuteAsRefused(f, "alice", "options.executeAs");
   }

   @Test
   void executeAsAUserTheSaveRefusesIsRefusedNamingTheField() {
      Fixture f = new Fixture();
      f.executeAsRefused = "alice";

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.validateCreate(create("t", options(
            "executeAs", Map.of("type", "user", "name", "alice"))), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("options.executeAs"), e.getMessage());
      assertTrue(e.getMessage().contains("alice"), e.getMessage());
      assertFalse(e.getMessage().contains("someone"), e.getMessage());
   }

   @Test
   void anExecuteAsTheSaveCannotResolveIsRefusedNotLeftToRunAsTheOwner() {
      Fixture f = new Fixture();
      f.executeAsUnresolvable = "ghost";

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options(
            "executeAs", Map.of("type", "user", "name", "ghost"))), f.wiz, "u/"));
      assertTrue(e.getMessage().startsWith("'options.executeAs' \"ghost\" would not be kept"),
                 e.getMessage());
   }

   /** What the manager says when the task's run identity may not read the dashboard. */
   private static inetsoft.sree.security.SecurityException cannotRead() {
      return new inetsoft.sree.security.SecurityException(
         "Unauthorized access to viewsheet \"1^128^__NULL__^Sales/Overview^org1\" by Principal[bob], " +
         "it isn't readable by the user or the task's run principal alice");
   }

   @Test
   void anExecuteAsThatMayNotReadTheDashboardIsRefusedByTheDryRunAndTheConfirmNamingTheField()
      throws Exception
   {
      Fixture f = new Fixture();
      doThrow(cannotRead()).when(f.manager)
         .checkScheduleTaskSave(anyString(), any(ScheduleTask.class), any());
      TaskRequest request = create("t", options("executeAs", Map.of("type", "user", "name", "alice")));

      for(boolean confirm : new boolean[] { false, true }) {
         SecurityException e = assertThrows(SecurityException.class, () -> {
            if(confirm) {
               f.service.create(request, f.wiz, "u/");
            }
            else {
               f.service.validateCreate(request, f.wiz, "u/");
            }
         });
         assertTrue(e.getMessage().startsWith("'options.executeAs' \"alice\" cannot be used"),
                    e.getMessage());
         assertTrue(e.getMessage().contains("may not read the dashboard \"Sales/Overview\""),
                    e.getMessage());
         assertFalse(e.getMessage().contains("1^128"), e.getMessage());
         assertFalse(e.getMessage().contains("Principal["), e.getMessage());
      }

      verify(f.manager, never()).setScheduleTask(anyString(), any(ScheduleTask.class), any(), any());
   }

   @Test
   void theStoreRefusalIsMappedToo() throws Exception {
      Fixture f = new Fixture();
      doThrow(cannotRead()).when(f.manager)
         .setScheduleTask(anyString(), any(ScheduleTask.class), any(), any());

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(create("t", options(
            "executeAs", Map.of("type", "group", "name", "staff"))), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("'options.executeAs' \"staff\" cannot be used"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("as that group"), e.getMessage());
      assertFalse(e.getMessage().contains("1^128"), e.getMessage());
   }

   @Test
   void anUpdateWithAnExecuteAsThatMayNotReadTheDashboardIsRefusedAtTheDryRun() throws Exception {
      Fixture f = new Fixture();
      f.store(stored("mine"));
      doThrow(cannotRead()).when(f.manager)
         .checkScheduleTaskSave(anyString(), any(ScheduleTask.class), any());

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.validateUpdate("mine", update(options(
            "executeAs", Map.of("type", "user", "name", "alice"))), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("'options.executeAs' \"alice\" cannot be used"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("Sales/Overview"), e.getMessage());
   }

   @Test
   void theStorabilityCheckRunsOnlyForAnExecuteAsThatIsSet() throws Exception {
      Fixture f = new Fixture();
      doThrow(cannotRead()).when(f.manager)
         .checkScheduleTaskSave(anyString(), any(ScheduleTask.class), any());

      // no executeAs, or a clear: the manager is not asked, so nothing is refused here
      f.service.validateCreate(create("t", options("deleteIfNotScheduled", true)), f.wiz, "u/");
      f.service.validateCreate(create("t", null), f.wiz, "u/");
      verify(f.manager, never()).checkScheduleTaskSave(anyString(), any(ScheduleTask.class), any());
   }

   @Test
   void aNullDescriptionInsideOptionsIsRefusedNotIgnored() {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setDescription("keep me");
      f.store(stored);

      IllegalArgumentException create = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("description", null)), f.wiz, "u/"));
      assertTrue(create.getMessage().contains("options.description"), create.getMessage());

      IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", update(options("description", null)), f.wiz, "u/"));
      assertTrue(update.getMessage().contains("options.description"), update.getMessage());
      assertTrue(update.getMessage().contains("empty text"), update.getMessage());
   }

   @Test
   void anEmptyDescriptionInsideOptionsClearsTheDescription() throws Exception {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setDescription("keep me");
      f.store(stored);

      f.service.update("mine", update(options("description", "")), f.wiz, "u/");

      assertEquals("", f.stored().getDescription());
   }

   @Test
   void anExecuteAsThatIsNeitherAUserNorAGroupIsReadAsWhatItIsAndCannotBeSentBack()
      throws Exception
   {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      Identity role = mock(Identity.class);
      when(role.getType()).thenReturn(Identity.ROLE);
      when(role.getIdentityID()).thenReturn(new IdentityID("auditors", ORG));
      stored.setIdentity(role);
      f.store(stored);

      TaskView read = f.views.view(stored, f.wiz, true);
      assertEquals("role", read.options().executeAs().type());
      assertEquals("auditors", read.options().executeAs().name());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateUpdate("mine", update(options(
            "executeAs", Map.of("type", read.options().executeAs().type(),
                                "name", read.options().executeAs().name()))), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("options.executeAs.type"), e.getMessage());
   }

   @Test
   void executeAsIsRefusedWhereThePageDoesNotOfferThePicker() {
      Fixture f = new Fixture();
      f.executeAsOffered = false;

      IllegalArgumentException set = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options(
            "executeAs", Map.of("type", "user", "name", "alice"))), f.wiz, "u/"));
      assertTrue(set.getMessage().contains("options.executeAs"), set.getMessage());
      assertTrue(set.getMessage().contains("security is enabled"), set.getMessage());
   }

   @Test
   void anExecuteAsTheTaskAlreadyHasIsNotAChangeWherePickerIsNotOffered() throws Exception {
      Fixture f = new Fixture();
      f.executeAsOffered = false;
      ScheduleTask stored = stored("mine");
      Identity identity = mock(Identity.class);
      when(identity.getType()).thenReturn(Identity.USER);
      when(identity.getIdentityID()).thenReturn(new IdentityID("alice", ORG));
      stored.setIdentity(identity);
      f.store(stored);

      f.service.validateUpdate("mine", update(options(
         "executeAs", Map.of("type", "user", "name", "alice"), "deleteIfNotScheduled", true)),
                               f.wiz, "u/");
   }

   @Test
   void theOptionsOfASingleReadAreAcceptedBackAsTheyAre() throws Exception {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      // not at midnight of the task's zone: the page stores the browser's midnight
      stored.setStartDate(new Date(date("2026-03-01", "Asia/Tokyo").getTime() + 3_600_000L));
      stored.setEndDate(date("2026-09-01", "UTC"));
      stored.setTimeZone("America/New_York");
      stored.setLocale("en_US");
      Identity identity = mock(Identity.class);
      when(identity.getType()).thenReturn(Identity.GROUP);
      when(identity.getIdentityID()).thenReturn(new IdentityID("staff", ORG));
      stored.setIdentity(identity);
      f.store(stored);
      TaskView read = f.views.view(stored, f.wiz, true);

      // the read as JSON, sent back as the request's options
      ObjectMapper mapper = new ObjectMapper();
      @SuppressWarnings("unchecked")
      Map<String, Object> echoed = mapper.readValue(mapper.writeValueAsString(read.options()),
                                                    LinkedHashMap.class);
      f.service.update("mine", update(new OptionsSpec(echoed)), f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertEquals(stored.getStartDate(), task.getStartDate());
      assertEquals(stored.getEndDate(), task.getEndDate());
      assertEquals("America/New_York", task.getTimeZone());
      assertEquals("en_US", task.getLocale());
      assertEquals("staff", task.getIdentity().getIdentityID().getName());
   }

   @Test
   void enabledAndDescriptionInsideOptionsAreTheSameAsAtTheTop() throws Exception {
      Fixture f = new Fixture();

      f.service.create(create("t", options("enabled", false, "description", "weekly digest")),
                       f.wiz, "u/");
      ScheduleTask task = f.stored();
      assertFalse(task.isEnabled());
      assertEquals("weekly digest", task.getDescription());

      IllegalArgumentException conflict = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(new TaskRequest("t2", "Sales/Overview", null, "other",
            null, "daily", "08:30", null, null, null, null, null, null, List.of("a@x.com"),
            null, null, null, null, null, null, null,
            options("description", "weekly digest")), f.wiz, "u/"));
      assertTrue(conflict.getMessage().contains("options.description"), conflict.getMessage());
   }

   @Test
   void aRequestWithoutOptionsKeepsTheTasksOptionsAndEveryOtherUpdateStillWorks()
      throws Exception
   {
      Fixture f = new Fixture();
      ScheduleTask stored = stored("mine");
      stored.setTimeZone("UTC");
      stored.setLocale("de");
      f.store(stored);

      f.service.update("mine", new TaskRequest(null, null, null, "new text", null, null, null,
                                               null, null, null, null, null, null, null, null,
                                               null, null, null, null, null),
                       f.wiz, "u/");

      ScheduleTask task = f.stored();
      assertEquals("new text", task.getDescription());
      assertEquals("UTC", task.getTimeZone());
      assertEquals("de", task.getLocale());
   }

   @Test
   void theOptionsJsonKeepsWhichKeysWerePresentAndWhichWereNullOrAbsent() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      TaskRequest request = mapper.readValue(
         "{\"name\":\"t\",\"options\":{\"startFrom\":null,\"locale\":\"de\"}}", TaskRequest.class);

      assertTrue(request.options().values().containsKey("startFrom"));
      assertNull(request.options().values().get("startFrom"));
      assertEquals("de", request.options().values().get("locale"));
      assertFalse(request.options().values().containsKey("stopOn"));
      assertNull(mapper.readValue("{\"name\":\"t\"}", TaskRequest.class).options());
      assertThrows(Exception.class, () -> mapper.readValue(
         "{\"name\":\"t\",\"optoins\":{}}", TaskRequest.class));
   }

   @Test
   void theServerAnnouncesTheTaskOptionsFeature() {
      assertTrue(WizScheduleService.FEATURES.contains("task-options"));
   }

   private static void assertExecuteAsRefused(Fixture f, Object executeAs, String expected) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.validateCreate(create("t", options("executeAs", executeAs)),
                                        f.wiz, "u/"));
      assertTrue(e.getMessage().contains(expected), e.getMessage());
   }

   /** An options object from key, value pairs; a null value is a key that is present and null. */
   private static OptionsSpec options(Object... pairs) {
      Map<String, Object> values = new LinkedHashMap<>();

      for(int i = 0; i < pairs.length; i += 2) {
         values.put((String) pairs[i], pairs[i + 1]);
      }

      return new OptionsSpec(values);
   }

   private static TaskRequest create(String name, OptionsSpec options) {
      return new TaskRequest(name, "Sales/Overview", null, null, null, "daily", "08:30", null,
                             null, null, null, null, null, List.of("a@x.com"), null, null, null,
                             null, null, null, null, options);
   }

   private static TaskRequest update(OptionsSpec options) {
      return new TaskRequest(null, null, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null, null,
                             options);
   }

   private static Date date(String day, String zone) {
      return new Date(LocalDate.parse(day).atStartOfDay(ZoneId.of(zone)).toInstant()
                         .toEpochMilli());
   }

   /** A stored daily task of bob's, as the other schedule tests make one. */
   private static ScheduleTask stored(String name) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(BOB);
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
}
