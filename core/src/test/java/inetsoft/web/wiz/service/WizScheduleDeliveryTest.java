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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.internal.Util;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.schedule.ScheduleAlert;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.Catalog;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.wiz.service.WizScheduleConditionsTest.Fixture;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
import inetsoft.web.wiz.service.WizScheduleService.AlertSpec;
import inetsoft.web.wiz.service.WizScheduleService.EmailSpec;
import inetsoft.web.wiz.service.WizScheduleService.HighlightSpec;
import inetsoft.web.wiz.service.WizScheduleService.NotificationSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveCsvSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveFileSpec;
import inetsoft.web.wiz.service.WizScheduleService.SaveToDiskSpec;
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
import static org.mockito.Mockito.*;

/**
 * Redmine #82563, the Save to Disk, Notification of Task Status and Alert sections of a
 * dashboard action of the Schedule page's Action tab, through the dashboard schedule tools. Pins
 * that every field is stored or refused naming {@code actions[i].<section>.<field>} (never
 * dropped), that a user without the matching schedule option is told, that a password is never
 * read back, that a read goes back through an update unchanged, and that a dry run never changes
 * the stored task.
 *
 * <p>These tests run behind a stand-in for the Schedule tab's save (see
 * {@link WizScheduleConditionsTest.Fixture}); {@code WizScheduleDeliveryStoredTest} runs the real
 * conversion of the same models.</p>
 */
@Tag("core")
class WizScheduleDeliveryTest {
   private static final String ORG = "org1";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final String FOLDER = "ftp://files.corp.example/reports";
   private static final List<String> PDF_ONLY = List.of("PDF");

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

   // Save to Disk, with server locations

   @Test
   void aFileIsSavedToAServerLocationAndReadBackByItsLabelAndPath() throws Exception {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());

      TaskView view = f.service.create(create("t", saving(
         new SaveFileSpec("pdf", "Reports", "q1/sales.pdf", null, null, null))), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertEquals(FOLDER + "/q1/sales.pdf", action.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
      ServerPathInfo info = action.getFilePathInfo(FileFormatInfo.EXPORT_TYPE_PDF);
      assertTrue(info.isFTP());
      assertEquals("svc", info.getUsername());
      assertEquals(Fixture.LOCATION_PASSWORD, info.getPassword(),
                   "the save resolves the location's stored password");
      SaveFileSpec read = view.actions().get(0).saveToDisk().files().get(0);
      assertEquals("PDF", read.format());
      assertEquals("Reports", read.location());
      assertEquals("q1/sales.pdf", read.path());
      assertNull(read.password(), "a file in a location logs in with the location's own login");
      assertNull(read.username());
      assertEquals(List.of("email", "saveToDisk"), view.actions().get(0).delivers());
   }

   @Test
   void aServerWithLocationsNeedsOneForEveryFile() {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].location"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("Reports"), e.getMessage());
   }

   @Test
   void anUnknownLocationIsRefusedListingTheLabels() {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", "Elsewhere", "a.pdf", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].location"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("\"Reports\""), e.getMessage());
   }

   @Test
   void aPathThatLeavesTheLocationIsRefused() {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", "Reports", "../other/a.pdf", null, null, null))), f.wiz,
                                "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].path"), e.getMessage());
      assertTrue(e.getMessage().contains(".."), e.getMessage());
   }

   @Test
   void aLoginIsNotTakenForAFileInALocation() {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", "Reports", "a.pdf", "mallory", "x", null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].username"),
                 e.getMessage());
   }

   // Save to Disk, without server locations

   @Test
   void withoutLocationsTheWholePathIsGivenAndAnFtpLoginIsStoredNeverRead() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", saving(
         new SaveFileSpec("Excel", null, "ftp://files.corp.example/out/a.xlsx", "bob", "s3cret",
                          null))), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      ServerPathInfo info = action.getFilePathInfo(FileFormatInfo.EXPORT_TYPE_EXCEL);
      assertEquals("ftp://files.corp.example/out/a.xlsx", info.getPath());
      assertEquals("bob", info.getUsername());
      assertEquals("s3cret", info.getPassword());
      SaveFileSpec read = view.actions().get(0).saveToDisk().files().get(0);
      assertEquals("bob", read.username());
      assertEquals(Util.PLACEHOLDER_PASSWORD, read.password());
      assertFalse(new ObjectMapper().writeValueAsString(view).contains("s3cret"));
   }

   @Test
   void aLoginOnALocalPathIsRefusedNamingTheField() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", null, "/data/a.pdf", "bob", null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].username"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("ftp://"), e.getMessage());
   }

   @Test
   void aLocationLabelOnAServerWithoutLocationsIsRefused() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", "Reports", "a.pdf", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].location"),
                 e.getMessage());
   }

   @Test
   void theTheSchedulePagesPathChecksApply() {
      Fixture f = new Fixture();

      for(String path : new String[] { "/data/dir/", "/data/a?.pdf", "ftp://host", "C:\\out\\" }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> f.service.create(create("t" + path.hashCode(), saving(
               new SaveFileSpec("PDF", null, path, null, null, null))), f.wiz, "u/"), path);

         assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].path"),
                    e.getMessage());
      }
   }

   @Test
   void aSecretIdNeedsAServerThatStoresSecrets() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", null, "ftp://files.corp.example/a.pdf", null, null, "id1"))),
                                f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].secretId"),
                 e.getMessage());
   }

   @Test
   void aPlaceholderPasswordNeedsAStoredOneToKeep() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(new SaveFileSpec(
            "PDF", null, "ftp://files.corp.example/a.pdf", "bob", Util.PLACEHOLDER_PASSWORD,
            null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].password"),
                 e.getMessage());
   }

   @Test
   void theStoredPasswordIsKeptForThePlaceholderAndNeverForAnotherLogin() throws Exception {
      Fixture f = new Fixture();
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF,
                        new ServerPathInfo("ftp://files.corp.example/out/a.pdf", "bob", "s3cret"));
      f.store(taskWith("t", saved));

      // the same login keeps the stored password
      f.service.update("t", update(List.of(saving(new SaveFileSpec(
         "PDF", null, "ftp://files.corp.example/out/b.pdf", "bob", Util.PLACEHOLDER_PASSWORD,
         null)))), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals("s3cret", now.getFilePathInfo(FileFormatInfo.EXPORT_TYPE_PDF).getPassword());
      assertEquals("ftp://files.corp.example/out/b.pdf",
                   now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));

      // another user name never gets it: the save drops the password and the tool says so
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("t", update(List.of(saving(new SaveFileSpec(
            "PDF", null, "ftp://files.corp.example/out/b.pdf", "mallory",
            Util.PLACEHOLDER_PASSWORD, null)))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0]"), e.getMessage());
      assertFalse(e.getMessage().contains("s3cret"), e.getMessage());
   }

   @Test
   void aPlaceholderIsNotCarriedToAnotherServerAndTheMessageSaysSo() {
      ViewsheetAction stored = emailAction("Sales/Overview");
      stored.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF,
                         new ServerPathInfo("sftp://files.corp.example/out/a.pdf", "bob", "pw"));

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", null, "sftp://other-host.invalid/out/a.pdf", "bob",
                                     Util.PLACEHOLDER_PASSWORD, null)),
            0, stored, List.of(), PDF_ONLY, false));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].password"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("not kept for another server or user"),
                 e.getMessage());
      assertFalse(e.getMessage().contains("option"), "the user has the option: " + e.getMessage());
      assertFalse(e.getMessage().contains("pw\""), e.getMessage());
   }

   // Save to Disk, a stored file outside every server location

   @Test
   void aStoredFtpFileOutsideEveryLocationIsReadWithItsLoginAndSentBackUnchanged()
      throws Exception
   {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF,
                        new ServerPathInfo("ftp://other.example/archive/a.pdf", "svc", "pw"));
      f.store(taskWith("t", saved));

      TaskView read = f.service.update("t", describe("kept"), f.wiz, "u/");
      SaveFileSpec file = read.actions().get(0).saveToDisk().files().get(0);
      assertNull(file.location());
      assertEquals("ftp://other.example/archive/a.pdf", file.path());
      assertEquals("svc", file.username());
      assertEquals(Util.PLACEHOLDER_PASSWORD, file.password(), "never the password itself");
      ObjectMapper mapper = new ObjectMapper();
      List<ActionSpec> sentBack = mapper.readValue(
         mapper.writeValueAsString(read.actions()), new TypeReference<>() {
         });

      f.service.update("t", update(sentBack), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      ServerPathInfo info = now.getFilePathInfo(FileFormatInfo.EXPORT_TYPE_PDF);
      assertEquals("ftp://other.example/archive/a.pdf", info.getPath());
      assertEquals("svc", info.getUsername());
      assertEquals("pw", info.getPassword(), "the placeholder kept the stored password");
   }

   @Test
   void aStoredFileOutsideEveryLocationIsKeptOnlyAsItIsStored() {
      ViewsheetAction stored = emailAction("Sales/Overview");
      stored.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF,
                         new ServerPathInfo("ftp://other.example/archive/a.pdf", "svc", "pw"));
      String path = "ftp://other.example/archive/a.pdf";

      // the login a read shows is accepted
      WizScheduleDelivery.files(
         List.of(new SaveFileSpec("PDF", null, path, "svc", Util.PLACEHOLDER_PASSWORD, null)),
         0, stored, List.of(location()), PDF_ONLY, false);

      for(SaveFileSpec changed : List.of(
         new SaveFileSpec("PDF", null, path, "mallory", Util.PLACEHOLDER_PASSWORD, null),
         new SaveFileSpec("PDF", null, path, "svc", "another-password", null),
         new SaveFileSpec("PDF", null, path, "svc", null, "someones-secret-id")))
      {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleDelivery.files(List.of(changed), 0, stored, List.of(location()),
                                            PDF_ONLY, false), changed.toString());

         assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0]."), e.getMessage());
         assertTrue(e.getMessage().contains("kept only as it is stored"), e.getMessage());
         assertFalse(e.getMessage().contains("another-password"), e.getMessage());
      }
   }

   @Test
   void aStoredSecretIdOutsideEveryLocationIsSentBackAndNoOtherOneIsAccepted() {
      ServerPathInfo secret = new ServerPathInfo("sftp://other.example/archive/a.pdf", "svc", "x");
      secret.setUseCredential(true);
      secret.setSecretId("stored-id");
      ViewsheetAction stored = emailAction("Sales/Overview");
      stored.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, secret);
      String path = "sftp://other.example/archive/a.pdf";

      WizScheduleDelivery.files(
         List.of(new SaveFileSpec("PDF", null, path, null, null, "stored-id")),
         0, stored, List.of(location()), PDF_ONLY, true);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", null, path, null, null, "someone-elses-id")),
            0, stored, List.of(location()), PDF_ONLY, true));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].secretId"),
                 e.getMessage());
   }

   @Test
   void aFileWithALoginButNoLocationIsToldALocationIsRequired() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", null, "ftp://files.corp.example/a.pdf", "bob", "pw",
                                     null)),
            0, null, List.of(location()), PDF_ONLY, false));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].location' is required"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("\"Reports\""), e.getMessage());
   }

   // Save to Disk, the location and the path inside it

   @Test
   void twoLocationsWithTheSameLabelAreRefusedNotGuessed() {
      ServerLocation other = ServerLocation.builder()
         .path("ftp://elsewhere.example/other")
         .label("Reports")
         .pathInfoModel(ServerPathInfoModel.builder().path("ftp://elsewhere.example/other")
                           .ftp(true).username("svc2").password(Util.PLACEHOLDER_PASSWORD).build())
         .build();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", "Reports", "a.pdf", null, null, null)),
            0, null, List.of(location(), other), PDF_ONLY, false));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].location"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("2 server locations"), e.getMessage());
   }

   @Test
   void aPathInsideALocationMayNotLeaveItHoweverTheFileSystemSpellsIt() {
      for(String bad : List.of("../x.pdf", ".. /x.pdf", "a/.. /b.pdf", "...", "a/../../b.pdf",
                               "a\\..\\..\\b.pdf", "out.", "dir /a.pdf", "a:b.pdf", "a.pdf:stream",
                               "/abs/a.pdf", "\\abs\\a.pdf", "C:\\abs\\a.pdf", "C:a.pdf",
                               "a\u0001b.pdf"))
      {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleDelivery.files(
               List.of(new SaveFileSpec("PDF", "Reports", bad, null, null, null)),
               0, null, List.of(location()), PDF_ONLY, false), bad);

         assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].path"),
                    bad + ": " + e.getMessage());
      }

      for(String good : List.of("a.pdf", "q1/sales.pdf", "q1\\sales.pdf", "./a.pdf",
                                "dir.v2/a.pdf", ".hidden/a.pdf"))
      {
         WizScheduleDelivery.files(
            List.of(new SaveFileSpec("PDF", "Reports", good, null, null, null)),
            0, null, List.of(location()), PDF_ONLY, false);
      }
   }

   // Save to Disk, a user without the option

   @Test
   void aUserWithoutTheOptionIsToldSoBeforeAnyNameOfTheRequestIsChecked() {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());
      f.saveToDiskOption = false;

      for(SaveFileSpec file : List.of(
         new SaveFileSpec("PDF", "NoSuchLocation", "a.pdf", null, null, null),
         new SaveFileSpec("Docx", "Reports", "a.pdf", null, null, null),
         new SaveFileSpec("PDF", "Reports", "../a.pdf", null, null, null)))
      {
         SecurityException e = assertThrows(SecurityException.class,
            () -> f.service.create(create("t", saving(file)), f.wiz, "u/"), file.toString());

         assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
         assertFalse(e.getMessage().contains("Reports"), "no location label: " + e.getMessage());
         assertFalse(e.getMessage().contains("Excel"), "no format list: " + e.getMessage());
      }
   }

   @Test
   void theReadOfAUserWithoutTheOptionsLeavesOutTheSectionsTheirPageHides() throws Exception {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF,
                        new ServerPathInfo(FOLDER + "/q1/a.pdf", "svc", "pw"));
      saved.setNotifications("ops@x.com");
      ScheduleTask task = taskWith("t", saved);
      f.store(task);
      // a single read answers only for a task the Schedule page lists for the caller
      ScheduleTaskModel listed = mock(ScheduleTaskModel.class);
      when(f.scheduleService.createTaskModel(eq(task), any(), any(), any())).thenReturn(listed);
      when(f.scheduleService.isPortalVisible(eq(listed), any())).thenReturn(true);

      TaskView both = f.service.get("t", "bob", f.wiz);
      assertNotNull(both.actions().get(0).saveToDisk());
      assertNotNull(both.actions().get(0).notification());

      f.saveToDiskOption = false;
      f.notificationOption = false;
      TaskView hidden = f.service.get("t", "bob", f.wiz);

      assertNull(hidden.actions().get(0).saveToDisk());
      assertNull(hidden.actions().get(0).notification());
      assertNotNull(hidden.actions().get(0).email(), "the email section is theirs");
      assertEquals(List.of("email", "saveToDisk", "notification"),
                   hidden.actions().get(0).delivers(), "which kinds the action has is not hidden");

      // an update that leaves the sections out keeps what is stored
      ObjectMapper mapper = new ObjectMapper();
      List<ActionSpec> sentBack = mapper.readValue(
         mapper.writeValueAsString(hidden.actions()), new TypeReference<>() {
         });
      f.service.update("t", update(sentBack), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals(FOLDER + "/q1/a.pdf", now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
      assertEquals("ops@x.com", now.getNotifications());
   }

   // An action that delivers nothing

   @Test
   void turningOffTheLastDeliveryOfAnExistingActionIsAcceptedAsTheSchedulePageDoes()
      throws Exception
   {
      Fixture f = new Fixture();
      f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null, null, null,
         new SaveToDiskSpec(List.of(new SaveFileSpec("PDF", null, "/data/a.pdf", null, null,
                                                     null)), null, null, null, null, null),
         null, null)), f.wiz, "u/");

      f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null, null,
         null, null, new SaveToDiskSpec(List.of(), null, null, null, null, null), null, null))),
                       f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals(0, now.getSaveFormats().length);
      assertTrue(now.getEmails() == null || now.getEmails().isEmpty());
      assertTrue(now.getNotifications() == null || now.getNotifications().isEmpty());
   }

   // Save to Disk, the files and the layout

   @Test
   void severalFormatsAreSavedAndAFormatIsNotSavedTwice() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", saving(
         new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null),
         new SaveFileSpec("Excel", null, "/data/a.xlsx", null, null, null))), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertEquals(2, action.getSaveFormats().length);
      assertEquals("/data/a.pdf", action.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
      assertEquals("/data/a.xlsx", action.getFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL));
      assertEquals(2, view.actions().get(0).saveToDisk().files().size());

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("u", saving(
            new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null),
            new SaveFileSpec("pdf", null, "/data/b.pdf", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[1].format"), e.getMessage());
   }

   @Test
   void aFormatTheServerDoesNotOfferIsRefusedListingTheOnesItDoes() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("Word", null, "/data/a.doc", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.files[0].format"), e.getMessage());
      assertTrue(e.getMessage().contains("PowerPoint"), e.getMessage());
   }

   @Test
   void theLayoutOfTheSavedFilesIsStoredAndAnUpdateOfOnlyItKeepsTheFiles() throws Exception {
      Fixture f = new Fixture();
      f.service.create(create("t", saving(
         new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null))), f.wiz, "u/");
      ViewsheetAction before = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertTrue(before.isSaveToServerMatch());

      f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null, null, null,
         null, new SaveToDiskSpec(null, false, true, null, true, null), null, null))), f.wiz,
                       "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertFalse(now.isSaveToServerMatch());
      assertTrue(now.isSaveToServerExpandSelections());
      assertTrue(now.isSaveExportAllTabbedTables());
      assertEquals("/data/a.pdf", now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF),
                   "a layout-only entry keeps the stored files");
      assertEquals("a@x.com", now.getEmails());
   }

   @Test
   void emptyFilesTurnSaveToDiskOff() throws Exception {
      Fixture f = new Fixture();
      f.service.create(create("t", saving(
         new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null))), f.wiz, "u/");

      TaskView view = f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview",
         null, null, null, email(List.of("a@x.com")),
         new SaveToDiskSpec(List.of(), null, null, null, null, null), null, null))), f.wiz,
                                       "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals(0, now.getSaveFormats().length);
      assertNull(view.actions().get(0).saveToDisk());
   }

   @Test
   void aDryRunNeverChangesTheStoredFiles() throws Exception {
      Fixture f = new Fixture();
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, new ServerPathInfo("/data/a.pdf"));
      ScheduleTask task = taskWith("t", saved);
      f.store(task);

      f.service.validateUpdate("t", update(List.of(saving(
         new SaveFileSpec("PDF", null, "/data/other.pdf", null, null, null),
         new SaveFileSpec("Excel", null, "/data/other.xlsx", null, null, null)))), f.wiz, "u/");

      ViewsheetAction stored = (ViewsheetAction) task.getAction(0);
      assertEquals(1, stored.getSaveFormats().length,
                   "the cached stored action's files are not the dry run's to change");
      assertEquals("/data/a.pdf", stored.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
   }

   @Test
   void anUpdateOfOnlyTheNotificationKeepsTheSavedFilesAndTheEmail() throws Exception {
      Fixture f = new Fixture();
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, new ServerPathInfo("/data/a.pdf"));
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_EXCEL, new ServerPathInfo("/data/a.xlsx"));
      f.store(taskWith("t", saved));

      f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null, null,
         null, null, null, new NotificationSpec(List.of("ops@x.com"), null, null), null))),
                       f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals("ops@x.com", now.getNotifications());
      assertEquals(2, now.getSaveFormats().length);
      assertEquals("/data/a.pdf", now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
      assertEquals("a@x.com", now.getEmails());
   }

   // Save to Disk, CSV

   @Test
   void aCsvFileNeedsTheTablesItExportsAndTheyAreChecked() throws Exception {
      Fixture f = new Fixture();
      SaveFileSpec csv = new SaveFileSpec("CSV", null, "/data/a.csv", null, null, null);

      IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", saving(csv)), f.wiz, "u/"));
      assertTrue(missing.getMessage().contains("actions[0].saveToDisk.csv.tables"),
                 missing.getMessage());

      IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), new SaveToDiskSpec(List.of(csv), null, null, null,
            null, new SaveCsvSpec(null, null, null, null, List.of("Nope"))), null, null)),
                                f.wiz, "u/"));
      assertTrue(unknown.getMessage().contains("actions[0].saveToDisk.csv.tables[0]"),
                 unknown.getMessage());
      assertTrue(unknown.getMessage().contains("Table1"), unknown.getMessage());

      TaskView view = f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null,
         null, null, email(List.of("a@x.com")), new SaveToDiskSpec(List.of(csv), null, null, null,
         null, new SaveCsvSpec(";", "'", false, null, List.of("Table2"))), null, null)),
                                       f.wiz, "u/");

      CSVConfig config = ((ViewsheetAction) f.stored().getAction(0)).getSaveCSVConfig();
      assertEquals(List.of("Table2"), config.getExportAssemblies());
      assertEquals(";", config.getDelimiter());
      assertFalse(config.isKeepHeader());
      SaveCsvSpec read = view.actions().get(0).saveToDisk().csv();
      assertEquals(List.of("Table2"), read.tables());
      assertEquals(";", read.delimiter());
   }

   @Test
   void csvSettingsWithoutACsvFileAreRefusedNotDropped() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), new SaveToDiskSpec(List.of(new SaveFileSpec(
            "PDF", null, "/data/a.pdf", null, null, null)), null, null, null, null,
            new SaveCsvSpec(";", null, null, null, null)), null, null)), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.csv"), e.getMessage());
   }

   @Test
   void aDashboardThatCannotBeReadRefusesTheTablesItCannotCheck() {
      Fixture f = new Fixture();
      f.dashboardUnreadable = true;

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), new SaveToDiskSpec(List.of(new SaveFileSpec(
            "CSV", null, "/data/a.csv", null, null, null)), null, null, null, null,
            new SaveCsvSpec(null, null, null, null, List.of("Table1"))), null, null)), f.wiz,
                                "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk.csv.tables"), e.getMessage());
      assertTrue(e.getMessage().contains("cannot be checked"), e.getMessage());
   }

   // Save to Disk, the schedule option

   @Test
   void aUserWithoutTheSaveToDiskOptionIsToldNotDropped() {
      Fixture f = new Fixture();
      f.saveToDiskOption = false;

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(create("t", saving(
            new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
      assertTrue(e.getMessage().contains("schedule.options.saveToDisk"), e.getMessage());
   }

   @Test
   void aUserWithoutTheOptionMayResendWhatTheActionAlreadySaves() throws Exception {
      Fixture f = new Fixture();
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, new ServerPathInfo("/data/a.pdf"));
      f.store(taskWith("t", saved));
      f.saveToDiskOption = false;

      f.service.update("t", update(List.of(saving(
         new SaveFileSpec("PDF", null, "/data/a.pdf", null, null, null)))), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals("/data/a.pdf", now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.update("t", update(List.of(saving(
            new SaveFileSpec("PDF", null, "/data/changed.pdf", null, null, null)))), f.wiz,
                                "u/"));
      assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
   }

   // Notification of Task Status

   @Test
   void aNotificationIsStoredAndReadBack() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null,
         null, null, email(List.of("a@x.com")), null,
         new NotificationSpec(List.of("ops@x.com", "dev@x.com"), true, true), null)), f.wiz,
                                       "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertEquals("ops@x.com,dev@x.com", action.getNotifications());
      assertTrue(action.isNotifyError());
      assertTrue(action.isLink());
      NotificationSpec read = view.actions().get(0).notification();
      assertEquals(List.of("ops@x.com", "dev@x.com"), read.to());
      assertEquals(true, read.onlyIfFailed());
      assertEquals(true, read.includeLink());
   }

   @Test
   void anActionMayOnlyNotify() throws Exception {
      Fixture f = new Fixture();

      f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null, null, null,
         null, new NotificationSpec(List.of("ops@x.com"), null, null), null)), f.wiz, "u/");

      ViewsheetAction action = (ViewsheetAction) f.stored().getAction(0);
      assertEquals("ops@x.com", action.getNotifications());
      assertTrue(action.getEmails() == null || action.getEmails().isEmpty());
   }

   @Test
   void aNewActionNeedsSomethingToDeliver() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, null)), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].email"), e.getMessage());
      assertTrue(e.getMessage().contains("saveToDisk"), e.getMessage());
      assertTrue(e.getMessage().contains("notification"), e.getMessage());
   }

   @Test
   void emptyRecipientsTurnTheNotificationOffAndFlagsWithoutRecipientsAreRefused()
      throws Exception
   {
      Fixture f = new Fixture();
      f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null, null,
         email(List.of("a@x.com")), null, new NotificationSpec(List.of("ops@x.com"), true, null),
         null)), f.wiz, "u/");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null,
            null, null, null, null, new NotificationSpec(List.of(), true, null), null))), f.wiz,
                                "u/"));
      assertTrue(e.getMessage().contains("actions[0].notification.onlyIfFailed"), e.getMessage());

      f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null, null,
         null, null, null, new NotificationSpec(List.of(), null, null), null))), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertTrue(now.getNotifications() == null || now.getNotifications().isEmpty());
      assertFalse(now.isNotifyError());
   }

   @Test
   void aNotificationWithoutRecipientsOnANewActionIsRefused() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, new NotificationSpec(null, true, null), null)),
                                f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].notification.to"), e.getMessage());
   }

   @Test
   void aUserWithoutTheNotificationOptionIsToldNotDropped() {
      Fixture f = new Fixture();
      f.notificationOption = false;

      SecurityException e = assertThrows(SecurityException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, new NotificationSpec(List.of("ops@x.com"),
            null, null), null)), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].notification"), e.getMessage());
   }

   // Alert

   @Test
   void anAlertNamesHighlightsTheDashboardHasAndIsReadBack() throws Exception {
      Fixture f = new Fixture();

      TaskView view = f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null,
         null, null, email(List.of("a@x.com")), null, null,
         new AlertSpec(List.of(new HighlightSpec("Chart1", "High"),
                               new HighlightSpec("Text1", "Low"))))), f.wiz, "u/");

      ScheduleAlert[] alerts = ((ViewsheetAction) f.stored().getAction(0)).getAlerts();
      assertEquals(2, alerts.length);
      assertEquals("Chart1", alerts[0].getElementId());
      assertEquals("High", alerts[0].getHighlightName());
      AlertSpec read = view.actions().get(0).alert();
      assertEquals(List.of(new HighlightSpec("Chart1", "High"), new HighlightSpec("Text1", "Low")),
                   read.highlights());
      assertEquals(1, f.dashboardReads, "the dashboard is read once for the whole request");
   }

   @Test
   void aHighlightTheDashboardDoesNotHaveIsRefusedListingWhatItHas() {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, null,
            new AlertSpec(List.of(new HighlightSpec("Chart1", "Nope"))))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].alert.highlights[0]"), e.getMessage());
      assertTrue(e.getMessage().contains("High"), e.getMessage());

      e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, null,
            new AlertSpec(List.of(new HighlightSpec("Gone", "High"))))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("Chart1"), e.getMessage());
   }

   @Test
   void anAlertWithoutHighlightsIsRefusedAndAnEmptyListRunsTheActionAlways() throws Exception {
      Fixture f = new Fixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, null, new AlertSpec(null))), f.wiz, "u/"));
      assertTrue(e.getMessage().contains("actions[0].alert.highlights"), e.getMessage());

      f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null, null,
         email(List.of("a@x.com")), null, null,
         new AlertSpec(List.of(new HighlightSpec("Chart1", "High"))))), f.wiz, "u/");
      f.service.update("t", update(List.of(new ActionSpec(null, "Sales/Overview", null, null,
         null, null, null, null, new AlertSpec(List.of())))), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertTrue(now.getAlerts() == null || now.getAlerts().length == 0);
   }

   @Test
   void aDashboardThatCannotBeReadRefusesTheAlertItCannotCheck() {
      Fixture f = new Fixture();
      f.dashboardUnreadable = true;

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null, null,
            null, email(List.of("a@x.com")), null, null,
            new AlertSpec(List.of(new HighlightSpec("Chart1", "High"))))), f.wiz, "u/"));

      assertTrue(e.getMessage().contains("actions[0].alert.highlights"), e.getMessage());
      assertTrue(e.getMessage().contains("cannot be checked"), e.getMessage());
   }

   // A read goes back unchanged

   @Test
   void aReadOfAllThreeSectionsSentBackThroughAnUpdateIsAcceptedAndUnchanged() throws Exception {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());
      TaskView read = f.service.create(create("t", new ActionSpec(null, "Sales/Overview", null,
         null, null, email(List.of("a@x.com")),
         new SaveToDiskSpec(List.of(
            new SaveFileSpec("PDF", "Reports", "q1/sales.pdf", null, null, null),
            new SaveFileSpec("CSV", "Reports", "q1/sales.csv", null, null, null)),
                            false, null, null, null,
                            new SaveCsvSpec(";", null, false, null, List.of("Table1"))),
         new NotificationSpec(List.of("ops@x.com"), true, false),
         new AlertSpec(List.of(new HighlightSpec("Chart1", "High"))))), f.wiz, "u/");
      ViewsheetAction before = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      ObjectMapper mapper = new ObjectMapper();
      List<ActionSpec> sentBack = mapper.readValue(
         mapper.writeValueAsString(read.actions()), new TypeReference<>() {
         });

      TaskView view = f.service.update("t", update(sentBack), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals(before.getFilePathsMap().keySet(), now.getFilePathsMap().keySet());
      before.getFilePathsMap().forEach((format, info) -> assertEquals(
         info.getPath(), now.getFilePath(format)));
      assertEquals(before.getNotifications(), now.getNotifications());
      assertEquals(before.isNotifyError(), now.isNotifyError());
      assertEquals(before.isLink(), now.isLink());
      assertEquals(before.isSaveToServerMatch(), now.isSaveToServerMatch());
      assertEquals(before.getSaveCSVConfig().getExportAssemblies(),
                   now.getSaveCSVConfig().getExportAssemblies());
      assertEquals(read.actions().get(0).saveToDisk(), view.actions().get(0).saveToDisk());
      assertEquals(read.actions().get(0).notification(), view.actions().get(0).notification());
      assertEquals(read.actions().get(0).alert(), view.actions().get(0).alert());
   }

   @Test
   void aTaskMadeInThePortalWithAFileOutsideEveryLocationIsReadAndSentBackUnchanged()
      throws Exception
   {
      Fixture f = new Fixture();
      f.serverLocations = List.of(location());
      ViewsheetAction saved = emailAction("Sales/Overview");
      saved.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, new ServerPathInfo("/archive/a.pdf"));
      f.store(taskWith("t", saved));
      TaskView read = f.service.update("t", describe("kept"), f.wiz, "u/");
      ObjectMapper mapper = new ObjectMapper();
      List<ActionSpec> sentBack = mapper.readValue(
         mapper.writeValueAsString(read.actions()), new TypeReference<>() {
         });
      assertNull(sentBack.get(0).saveToDisk().files().get(0).location());

      f.service.update("t", update(sentBack), f.wiz, "u/");

      ViewsheetAction now = (ViewsheetAction) f.held.values().iterator().next().getAction(0);
      assertEquals("/archive/a.pdf", now.getFilePath(FileFormatInfo.EXPORT_TYPE_PDF));
   }

   @Test
   void theActionSpecJsonRefusesAnUnknownKeyInEverySection() {
      ObjectMapper mapper = new ObjectMapper();

      for(String json : List.of(
         "{\"saveToDisk\":{\"files\":[{\"format\":\"PDF\",\"pth\":\"x\"}]}}",
         "{\"saveToDisk\":{\"filez\":[]}}",
         "{\"saveToDisk\":{\"csv\":{\"table\":[\"a\"]}}}",
         "{\"notification\":{\"recipients\":[\"a@x.com\"]}}",
         "{\"alert\":{\"highlight\":[]}}",
         "{\"alert\":{\"highlights\":[{\"assembly\":\"a\",\"name\":\"h\"}]}}"))
      {
         assertThrows(com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException.class,
                      () -> mapper.readValue(json, ActionSpec.class), json);
      }
   }

   private static ServerLocation location() {
      return ServerLocation.builder()
         .path(FOLDER)
         .label("Reports")
         .pathInfoModel(ServerPathInfoModel.builder().path(FOLDER).ftp(true).username("svc")
                           .password(Util.PLACEHOLDER_PASSWORD).build())
         .build();
   }

   private static ActionSpec saving(SaveFileSpec... files) {
      return new ActionSpec(null, "Sales/Overview", null, null, null, email(List.of("a@x.com")),
                            new SaveToDiskSpec(List.of(files), null, null, null, null, null),
                            null, null);
   }

   private static EmailSpec email(List<String> to) {
      return new EmailSpec(to, null, null, null, null, "PDF", null, null, null, null, null, null,
                           null, null, null, null);
   }

   private static TaskRequest create(String name, ActionSpec... actions) {
      return new TaskRequest(name, null, null, null, null, "daily", "08:30", null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             null, new ArrayList<>(List.of(actions)));
   }

   /** An update that changes only the description: the answer is the full read of the task. */
   private static TaskRequest describe(String description) {
      return new TaskRequest(null, null, null, description, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             null, null);
   }

   private static TaskRequest update(List<ActionSpec> actions) {
      return new TaskRequest(null, null, null, null, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, null, null, null, null,
                             actions);
   }

   private static ViewsheetAction emailAction(String path) {
      ViewsheetAction action = new ViewsheetAction();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        path, null, ORG);
      action.setViewsheet(entry.toIdentifier());
      action.setEmails("a@x.com");
      action.setFileFormat("PDF");
      return action;
   }

   /** A stored daily task of bob's with the given dashboard actions. */
   private static ScheduleTask taskWith(String name, ViewsheetAction... actions) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(BOB);
      task.setEnabled(true);
      task.addCondition(TimeCondition.at(8, 30, 0));

      for(ViewsheetAction action : actions) {
         task.addAction(action);
      }

      return task;
   }
}
