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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.internal.Util;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.Catalog;
import inetsoft.web.wiz.service.WizScheduleConditionsTest.Fixture;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
import inetsoft.web.wiz.service.WizScheduleService.ActionView;
import inetsoft.web.wiz.service.WizScheduleService.CsvSpec;
import inetsoft.web.wiz.service.WizScheduleService.EmailSpec;
import inetsoft.web.wiz.service.WizScheduleService.ParameterSpec;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563, the Action tab of the Schedule page through the dashboard schedule tools: a
 * task with several dashboard actions, each with its dashboard, bookmarks (name and owner),
 * creation parameters and the full email. Pins that every field is stored or refused naming
 * {@code actions[i].<field>} (never dropped), that the zip password is never read back, that a
 * read goes back through an update unchanged, and that the list replaces the task's whole list.
 *
 * <p>These tests run behind a stand-in for the Schedule tab's save (see
 * {@link WizScheduleConditionsTest.Fixture}): the real save is checked on a live instance.</p>
 */
@Tag("core")
class WizScheduleActionsTest {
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
   void severalActionsAreStoredEachWithItsOwnEmail() throws Exception {
      Fixture f = new Fixture();
      EmailSpec first = new EmailSpec(List.of("a@x.com", "b@x.com"), List.of("c@x.com"), null,
                                      "Weekly", "Hello", "PDF", "weekly-report", true, "s3cret",
                                      null, null, null, null, null, null, null);
      EmailSpec second = new EmailSpec(List.of("d@x.com"), null, List.of("e@x.com"), null, null,
                                       "CSV", null, null, null, null, null, null, null, null,
                                       null, new CsvSpec(";", "'", false, false));

      TaskView view = f.service.create(
         create("t", action("Sales/Overview", first), action("Sales/Detail", second)), f.wiz,
         "u/");

      ScheduleTask task = f.stored();
      assertEquals(2, task.getActionCount());
      ViewsheetAction one = (ViewsheetAction) task.getAction(0);
      ViewsheetAction two = (ViewsheetAction) task.getAction(1);
      assertTrue(one.getViewsheet().contains("Sales/Overview"));
      assertEquals("a@x.com,b@x.com", one.getEmails());
      assertEquals("c@x.com", one.getCCAddresses());
      assertEquals("Weekly", one.getSubject());
      assertEquals("Hello", one.getMessage());
      assertEquals("PDF", one.getFileFormat());
      assertEquals("weekly-report", one.getAttachmentName());
      assertTrue(one.isCompressFile());
      assertEquals("s3cret", one.getPassword());
      assertTrue(two.getViewsheet().contains("Sales/Detail"));
      assertEquals("d@x.com", two.getEmails());
      assertEquals("e@x.com", two.getBCCAddresses());
      assertEquals("CSV", two.getFileFormat());
      assertEquals(";", two.getEmailCSVConfig().getDelimiter());
      assertFalse(two.isCompressFile());

      assertEquals(2, view.actions().size());
      assertEquals(List.of("a@x.com", "b@x.com"), view.actions().get(0).email().to());
      assertEquals("CSV", view.actions().get(1).email().format());
      assertEquals(";", view.actions().get(1).email().csv().delimiter());
   }

   @Test
   void theZipPasswordIsNeverReadBack() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", action("Sales/Overview", email(
         List.of("a@x.com"), "PDF", true, "s3cret"))), f.wiz, "u/");

      assertEquals(Util.PLACEHOLDER_PASSWORD, view.actions().get(0).email().password());
      assertFalse(new ObjectMapper().writeValueAsString(view).contains("s3cret"));
   }

   @Test
   void aReadSentBackThroughAnUpdateIsAcceptedAndUnchanged() throws Exception {
      Fixture f = new Fixture();
      TaskView read = f.service.create(create("t", action("Sales/Overview", new EmailSpec(
         List.of("a@x.com"), List.of("c@x.com"), null, "S", "M", "PDF", "att", true, "s3cret",
         null, null, null, null, null, null, null))), f.wiz, "u/");
      ScheduleTask stored = f.held.values().iterator().next();
      ObjectMapper mapper = new ObjectMapper();
      List<ActionSpec> sentBack = mapper.readValue(
         mapper.writeValueAsString(read.actions()), new TypeReference<>() {
         });

      TaskView view = f.service.update("t", update(sentBack), f.wiz, "u/");

      ScheduleTask after = f.held.values().iterator().next();
      ViewsheetAction before = (ViewsheetAction) stored.getAction(0);
      ViewsheetAction now = (ViewsheetAction) after.getAction(0);
      assertEquals(before.getEmails(), now.getEmails());
      assertEquals(before.getCCAddresses(), now.getCCAddresses());
      assertEquals(before.getSubject(), now.getSubject());
      assertEquals(before.getMessage(), now.getMessage());
      assertEquals(before.getFileFormat(), now.getFileFormat());
      assertEquals(before.getAttachmentName(), now.getAttachmentName());
      assertEquals("s3cret", now.getPassword());
      assertTrue(now.isCompressFile());
      assertEquals(read.actions().get(0).email(), view.actions().get(0).email());
   }

   @Test
   void anUpdateKeepsWhatAnEntryLeavesOutAndThePasswordThePlaceholderStandsFor()
      throws Exception
   {
      Fixture f = new Fixture();
      f.service.create(create("t", action("Sales/Overview", new EmailSpec(
         List.of("a@x.com"), null, null, "S", "M", "PDF", null, true, "s3cret", null, null,
         null, null, null, null, null))), f.wiz, "u/");
      EmailSpec change = new EmailSpec(null, null, null, "New subject", null, null, null, null,
                                       Util.PLACEHOLDER_PASSWORD, null, null, null, null, null,
                                       null, null);

      f.service.update("t", update(List.of(action(null, change))), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals("New subject", now.getSubject());
      assertEquals("M", now.getMessage());
      assertEquals("a@x.com", now.getEmails());
      assertEquals("PDF", now.getFileFormat());
      assertEquals("s3cret", now.getPassword());
      assertTrue(now.isCompressFile());
   }

   @Test
   void theListReplacesTheTasksWholeList() throws Exception {
      Fixture f = new Fixture();
      f.service.create(create("t", action("Sales/Overview", email(List.of("a@x.com"), "PDF")),
                              action("Sales/Detail", email(List.of("b@x.com"), "Excel"))),
                       f.wiz, "u/");

      f.service.update("t", update(List.of(action("Sales/Detail",
                                                  email(List.of("z@x.com"), "PDF")))),
                       f.wiz, "u/");

      ScheduleTask now = f.held.values().iterator().next();
      assertEquals(1, now.getActionCount());
      assertEquals("z@x.com", ((ViewsheetAction) now.getAction(0)).getEmails());
   }

   @Test
   void aTaskWithAnActionThisToolCannotWriteIsNotSilentlyChanged() {
      Fixture f = new Fixture();
      ScheduleTask task = stored("t");
      task.addAction(mock(ScheduleAction.class));
      f.store(task);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("t", update(List.of(action("Sales/Overview",
                                                           email(List.of("a@x.com"), "PDF")))),
                                f.wiz, "u/"));

      assertTrue(e.getMessage().contains("cannot write"), e.getMessage());
   }

   @Test
   void aParameterOfTheWrongTypeIsRefusedNamingItsValue() {
      Fixture f = new Fixture();
      ActionSpec spec = new ActionSpec(null, "Sales/Overview", null, null,
         List.of(new ParameterSpec("region", "string", null, "East", null),
                 new ParameterSpec("limit", "integer", null, "many", null)),
         email(List.of("a@x.com"), "PDF"));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", spec), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].parameters[1].value"), e.getMessage());
      assertTrue(e.getMessage().contains("whole number"), e.getMessage());
   }

   @Test
   void aTypedParameterIsStoredOnTheAction() throws Exception {
      Fixture f = new Fixture();
      ActionSpec spec = new ActionSpec(null, "Sales/Overview", null, null,
         List.of(new ParameterSpec("since", "date", null, "2026-01-02", null),
                 new ParameterSpec("limit", "integer", null, "10", null)),
         email(List.of("a@x.com"), "PDF"));

      TaskView view = f.service.create(create("t", spec), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertNotNull(action.getViewsheetRequest().getParameter("since"));
      assertNotNull(action.getViewsheetRequest().getParameter("limit"));
      List<String> names = view.actions().get(0).parameters().stream()
         .map(ParameterSpec::name).toList();
      assertTrue(names.containsAll(List.of("since", "limit")), names.toString());
   }

   @Test
   void aBookmarkTheDashboardDoesNotOfferIsRefusedNamingTheEntry() {
      Fixture f = new Fixture();
      ActionSpec spec = new ActionSpec(null, "Sales/Overview", null, List.of("Nope"), null,
                                       email(List.of("a@x.com"), "PDF"));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", spec), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].bookmarks"), e.getMessage());
      assertTrue(e.getMessage().contains("does not offer you"), e.getMessage());
   }

   @Test
   void aBookmarkIsNamedWithItsOwnerAndReadBackTheSame() throws Exception {
      Fixture f = new Fixture();
      ActionSpec spec = new ActionSpec(null, "Sales/Overview", null, List.of("(Home)(bob)"),
                                       null, email(List.of("a@x.com"), "PDF"));

      TaskView view = f.service.create(create("t", spec), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertArrayEquals(new String[] { "(Home)" }, action.getBookmarks());
      assertEquals(BOB, action.getBookmarkUsers()[0]);
      assertEquals(List.of("(Home)(bob)"), view.actions().get(0).bookmarks());
   }

   @Test
   void aFormatTheServerDoesNotOfferIsRefusedNamingTheEntry() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t",
            action("Sales/Overview", email(List.of("a@x.com"), "PDF")),
            action("Sales/Detail", email(List.of("a@x.com"), "Tiff"))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[1].email.format"), e.getMessage());
   }

   @Test
   void actionsAndTheFlatDashboardFieldsAreNotMixed() {
      Fixture f = new Fixture();
      TaskRequest request = new TaskRequest("t", null, null, null, null, "daily", "08:30", null,
                                            null, null, null, null, null, List.of("a@x.com"),
                                            null, null, null, null, null, null, null, null,
                                            List.of(action("Sales/Overview",
                                                           email(List.of("a@x.com"), "PDF"))));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(request, f.wiz, "u/"));

      assertTrue(e.getMessage().contains("'actions' and the flat dashboard fields ('to')"),
                 e.getMessage());
   }

   @Test
   void anActionThatIsNotADashboardIsRefused() {
      Fixture f = new Fixture();
      ActionSpec spec = new ActionSpec("backup", "Sales/Overview", null, null, null,
                                       email(List.of("a@x.com"), "PDF"));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", spec), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].type"), e.getMessage());
   }

   @Test
   void aNewActionNeedsItsEmailAndTheList_NeedsAnAction() {
      Fixture f = new Fixture();

      IllegalArgumentException noEmail = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", action("Sales/Overview", null)), f.wiz, "u/"));
      IllegalArgumentException empty = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t"), f.wiz, "u/"));

      assertTrue(noEmail.getMessage().contains("actions[0].email"), noEmail.getMessage());
      assertTrue(empty.getMessage().contains("at least one dashboard action"),
                 empty.getMessage());
   }

   @Test
   void aUserWithoutTheEmailDeliveryOptionIsToldNotSilentlyDropped() {
      Fixture f = new Fixture();
      f.emailDeliveryOption = false;

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(create("t",
            action("Sales/Overview", email(List.of("a@x.com"), "PDF"))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].email"), e.getMessage());
   }

   @Test
   void aZipPasswordNeedsAZipAndAPlaceholderNeedsAStoredPassword() {
      Fixture f = new Fixture();

      IllegalArgumentException noZip = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", action("Sales/Overview", email(
            List.of("a@x.com"), "PDF", false, "pw"))), f.wiz, "u/"));
      IllegalArgumentException lonePlaceholder = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", action("Sales/Overview", email(
            List.of("a@x.com"), "PDF", true, Util.PLACEHOLDER_PASSWORD))), f.wiz, "u/"));

      assertTrue(noZip.getMessage().contains("actions[0].email.bundledAsZip"),
                 noZip.getMessage());
      assertTrue(lonePlaceholder.getMessage().contains("actions[0].email.password"),
                 lonePlaceholder.getMessage());
   }

   @Test
   void csvSettingsOnAnotherFormatAreRefusedNotDropped() {
      Fixture f = new Fixture();
      EmailSpec spec = new EmailSpec(List.of("a@x.com"), null, null, null, null, "PDF", null,
                                     null, null, null, null, null, null, null, null,
                                     new CsvSpec(";", null, null, null));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", action("Sales/Overview", spec)), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].email.csv"), e.getMessage());
   }

   @Test
   void expandingComponentsNeedsTheScheduleExpandComponentsAction() throws Exception {
      Fixture f = new Fixture();
      when(f.engine.checkPermission(any(), eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION),
                                    eq("ScheduleExpandComponents"), any(ResourceAction.class)))
         .thenReturn(false);
      EmailSpec spec = new EmailSpec(List.of("a@x.com"), null, null, null, null, "PDF", null,
                                     null, null, null, null, false, null, null, null, null);

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(create("t", action("Sales/Overview", spec)), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].email.matchLayout"), e.getMessage());
   }

   @Test
   void aDryRunStoresNothing() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.validateCreate(create("t", action("Sales/Overview",
         email(List.of("a@x.com"), "PDF"))), f.wiz, "u/");

      verify(f.manager, never()).setScheduleTask(any(), any(), any(), any());
      assertEquals(1, view.actions().size());
      assertEquals(List.of("a@x.com"), view.actions().get(0).email().to());
   }

   @Test
   void anActionReadFromTheServerIsAcceptedAsItIsAndAnyOtherUnknownKeyIsRefused()
      throws Exception
   {
      ObjectMapper mapper = new ObjectMapper();

      ActionSpec read = mapper.readValue(
         "{\"type\":\"dashboard\",\"path\":\"Sales/Overview\",\"summary\":\"x\"," +
            "\"delivers\":[\"email\"],\"email\":{\"to\":[\"a@x.com\"]}}", ActionSpec.class);

      assertEquals("Sales/Overview", read.path());
      assertThrows(JsonProcessingException.class, () -> mapper.readValue(
         "{\"path\":\"Sales/Overview\",\"colour\":\"red\"}", ActionSpec.class));
      assertThrows(JsonProcessingException.class, () -> mapper.readValue(
         "{\"email\":{\"to\":[\"a@x.com\"],\"zipp\":true}}", ActionSpec.class));
   }

   @Test
   void parametersAreTypedLikeTheAddParameterDialogAndRefusedWhenTheValueIsNotOfTheType() {
      assertEquals(2, WizScheduleActions.parameters(List.of(
         new ParameterSpec("when", "timeInstant", null, "2026-01-02T03:04:05", null),
         new ParameterSpec("flags", "boolean", true, List.of("true", "false"), null)), 0).size());
      assertEquals("EXPRESSION", WizScheduleActions.parameters(List.of(
         new ParameterSpec("x", "string", null, "=1+1", "expression")), 0).get(0).value()
         .getType());

      for(Object[] bad : new Object[][] {
         { "date", "2026/01/02" }, { "time", "25:00:00" }, { "boolean", "yes" },
         { "double", "1,5" }, { "integer", "1.5" } })
      {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleActions.parameters(List.of(
               new ParameterSpec("p", (String) bad[0], null, bad[1], null)), 2));

         assertTrue(e.getMessage().contains("actions[2].parameters[0].value"), e.getMessage());
      }

      assertThrows(IllegalArgumentException.class, () -> WizScheduleActions.parameters(List.of(
         new ParameterSpec("p", "color", null, "red", null)), 0));
      assertThrows(IllegalArgumentException.class, () -> WizScheduleActions.parameters(List.of(
         new ParameterSpec("p", "string", null, "a", null),
         new ParameterSpec("p", "string", null, "b", null)), 0));
      assertThrows(IllegalArgumentException.class, () -> WizScheduleActions.parameters(List.of(
         new ParameterSpec("p", "string", null, List.of("a"), null)), 0));
   }

   private static ActionSpec action(String path, EmailSpec email) {
      return new ActionSpec(null, path, null, null, null, email);
   }

   private static EmailSpec email(List<String> to, String format) {
      return email(to, format, null, null);
   }

   private static EmailSpec email(List<String> to, String format, Boolean zip, String password) {
      return new EmailSpec(to, null, null, null, null, format, null, zip, password, null, null,
                           null, null, null, null, null);
   }

   private static TaskRequest create(String name, ActionSpec... actions) {
      return new TaskRequest(name, null, null, null, null, "daily", "08:30", null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             null, new ArrayList<>(List.of(actions)));
   }

   private static TaskRequest update(List<ActionSpec> actions) {
      return new TaskRequest(null, null, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             actions);
   }

   /** A stored daily task of bob's with one dashboard email action. */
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
