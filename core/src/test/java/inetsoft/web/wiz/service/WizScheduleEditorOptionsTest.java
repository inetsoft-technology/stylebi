/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.User;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83140, the editor tools refuse a task that uses a schedule option the user lacks, instead
 * of letting the save's sanitizer drop it.
 */
@Tag("core")
class WizScheduleEditorOptionsTest {
   private static final ActionFeatures NONE = new ActionFeatures(false, false, false, true);
   private static final ActionFeatures ALL = new ActionFeatures(true, true, true, true);

   private static GeneralActionModel.Builder action() {
      return GeneralActionModel.builder().label("a").actionType("ViewsheetAction");
   }

   private static TimeConditionModel time(int type, Integer hour, Integer minute) {
      TimeConditionModel.Builder b = TimeConditionModel.builder().type(type);
      return hour == null ? b.build() : b.hour(hour).minute(minute).build();
   }

   private static void check(List<ScheduleConditionModel> askedC, List<ScheduleActionModel> askedA,
                             List<ScheduleConditionModel> builtC, List<ScheduleActionModel> builtA,
                             ActionFeatures features, boolean startTime)
   {
      WizScheduleEditorOptions.requireKept(askedC, askedA, builtC, builtA, features, startTime);
   }

   @Test
   void saveToDiskDroppedIsRefused() {
      ScheduleActionModel asked = action().saveToServerEnabled(true)
         .addServerFilePaths(ServerPathInfoModel.builder().path("/tmp/x").build()).build();
      ScheduleActionModel built = action().saveToServerEnabled(false).build();
      SecurityException e = assertThrows(SecurityException.class, () ->
         check(List.of(), List.of(asked), List.of(), List.of(built), NONE, true));
      assertTrue(e.getMessage().contains("actions[0].saveToDisk"), e.getMessage());
   }

   @Test
   void emailDroppedIsRefused() {
      ScheduleActionModel asked = action().deliverEmailsEnabled(true).to("a@example.com").build();
      ScheduleActionModel built = action().deliverEmailsEnabled(false).to("").build();
      SecurityException e = assertThrows(SecurityException.class, () ->
         check(List.of(), List.of(asked), List.of(), List.of(built), NONE, true));
      assertTrue(e.getMessage().contains("actions[0].email"), e.getMessage());
   }

   @Test
   void notificationDroppedIsRefused() {
      ScheduleActionModel asked = action().notificationEnabled(true)
         .notifications("a@example.com").build();
      ScheduleActionModel built = action().notificationEnabled(false).build();
      SecurityException e = assertThrows(SecurityException.class, () ->
         check(List.of(), List.of(asked), List.of(), List.of(built), NONE, true));
      assertTrue(e.getMessage().contains("actions[0].notification"), e.getMessage());
   }

   @Test
   void unchangedStoredActionPasses() {
      ScheduleActionModel same = action().deliverEmailsEnabled(true).to("a@example.com")
         .subject("s").notificationEnabled(true).notifications("n@example.com")
         .saveToServerEnabled(true)
         .addServerFilePaths(ServerPathInfoModel.builder().path("/tmp/x").build()).build();
      assertDoesNotThrow(() -> check(List.of(), List.of(same), List.of(), List.of(same), NONE,
                                     true));
   }

   @Test
   void actionWithoutRestrictedSectionsPasses() {
      ScheduleActionModel asked = action().deliverEmailsEnabled(false).build();
      assertDoesNotThrow(() -> check(List.of(), List.of(asked), List.of(), List.of(asked), NONE,
                                     true));
   }

   @Test
   void optionsHeldAreNotChecked() {
      ScheduleActionModel asked = action().deliverEmailsEnabled(true).to("a@example.com").build();
      ScheduleActionModel built = action().deliverEmailsEnabled(false).build();
      assertDoesNotThrow(() -> check(List.of(), List.of(asked), List.of(), List.of(built), ALL,
                                     true));
   }

   @Test
   void rewrittenStartTimeIsRefused() {
      ScheduleConditionModel asked = time(TimeCondition.EVERY_DAY, 7, 0);
      ScheduleConditionModel built = time(TimeCondition.EVERY_DAY, 1, 30);
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         check(List.of(asked), List.of(), List.of(built), List.of(), ALL, false));
      assertTrue(e.getMessage().contains("conditions[0].time"), e.getMessage());
   }

   @Test
   void requestWithoutTimePasses() {
      ScheduleConditionModel asked = time(TimeCondition.EVERY_DAY, null, null);
      ScheduleConditionModel built = time(TimeCondition.EVERY_DAY, 1, 30);
      assertDoesNotThrow(() ->
         check(List.of(asked), List.of(), List.of(built), List.of(), ALL, false));
   }

   @Test
   void unchangedStoredTimePasses() {
      ScheduleConditionModel same = time(TimeCondition.EVERY_DAY, 7, 0);
      assertDoesNotThrow(() ->
         check(List.of(same), List.of(), List.of(same), List.of(), ALL, false));
   }

   @Test
   void removedAtConditionIsRefusedNamingType() {
      ScheduleConditionModel daily = time(TimeCondition.EVERY_DAY, 1, 30);
      ScheduleConditionModel at = time(TimeCondition.AT, 7, 0);
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         check(List.of(daily, at), List.of(), List.of(daily), List.of(), ALL, false));
      assertTrue(e.getMessage().contains("conditions[1].type"), e.getMessage());
   }

   @Test
   void startTimeHeldIsNotChecked() {
      ScheduleConditionModel asked = time(TimeCondition.AT, 7, 0);
      assertDoesNotThrow(() -> check(List.of(asked), List.of(), List.of(), List.of(), ALL, true));
   }

   @Test
   void turningOffARestoredSectionIsRefused() {
      ScheduleActionModel asked = action().deliverEmailsEnabled(false).build();
      ScheduleActionModel built = action().deliverEmailsEnabled(true).to("a@example.com").build();
      SecurityException e = assertThrows(SecurityException.class, () ->
         check(List.of(), List.of(asked), List.of(), List.of(built), NONE, true));
      assertTrue(e.getMessage().contains("actions[0].email"), e.getMessage());
   }

   // the From address is a server setting (mail.from.enabled), not a schedule option

   private static final List<String> DEFAULTS = List.of("bob@example.com", "reports@example.com");

   private static ScheduleActionModel mail(String from) {
      return action().deliverEmailsEnabled(true).to("a@example.com").fromEmail(from).build();
   }

   private static void checkFrom(List<ScheduleActionModel> asked,
                                 List<ScheduleActionModel> stored, boolean fromEnabled)
      throws Exception
   {
      WizScheduleEditorOptions.requireFromKept(
         asked, stored == null ? null : () -> stored, fromEnabled, () -> DEFAULTS);
   }

   @Test
   void customFromIsRefusedWhileTheServerDoesNotAllowIt() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         checkFrom(List.of(mail("sender@example.com")), null, false));
      assertTrue(e.getMessage().contains("actions[0].fromEmail"), e.getMessage());
      assertTrue(e.getMessage().contains("mail.from.enabled"), e.getMessage());
   }

   @Test
   void theSecondActionIsNamedByItsPosition() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         checkFrom(List.of(mail(null), mail("sender@example.com")), null, false));
      assertTrue(e.getMessage().contains("actions[1].fromEmail"), e.getMessage());
   }

   @Test
   void customFromIsAcceptedWhileTheServerAllowsIt() {
      assertDoesNotThrow(() -> checkFrom(List.of(mail("sender@example.com")), null, true));
   }

   @Test
   void blankAndDefaultSendersPassWhetherTypedWithSpacesOrInOtherCase() {
      assertDoesNotThrow(() -> checkFrom(
         List.of(mail(null), mail(""), mail("  "), mail("bob@example.com"),
                 mail(" REPORTS@Example.com ")),
         null, false));
   }

   @Test
   void theFromAnActionAlreadyStoresPassesOnAnUpdate() {
      ScheduleActionModel stored = mail("old@example.com");
      assertDoesNotThrow(() -> checkFrom(List.of(mail("OLD@example.com")), List.of(stored), false));
   }

   @Test
   void aDifferentCustomFromIsRefusedOnAnUpdate() {
      ScheduleActionModel stored = mail("old@example.com");
      assertThrows(IllegalArgumentException.class, () ->
         checkFrom(List.of(mail("new@example.com")), List.of(stored), false));
   }

   @Test
   void theStoredFromIsMatchedByPositionNotByAnyAction() {
      ScheduleActionModel first = mail("one@example.com");
      ScheduleActionModel second = mail("two@example.com");
      assertThrows(IllegalArgumentException.class, () -> checkFrom(
         List.of(mail("two@example.com"), mail("one@example.com")), List.of(first, second),
         false));
   }

   @Test
   void aFromOnAnActionWithoutEmailDeliveryIsIgnored() {
      ScheduleActionModel noMail = action().deliverEmailsEnabled(false).fromEmail("x@example.com")
         .build();
      assertDoesNotThrow(() -> checkFrom(List.of(noMail), null, false));
   }

   @Test
   void theStoredTaskIsOnlyReadForACustomAddress() {
      boolean[] read = {false};
      assertDoesNotThrow(() -> WizScheduleEditorOptions.requireFromKept(
         List.of(mail(null), mail("bob@example.com")), () -> {
            read[0] = true;
            return List.of();
         }, false, () -> DEFAULTS));
      assertFalse(read[0]);
   }

   // Bug #83331, a secret id needs a secrets store; a server with local secrets has none

   private static ScheduleActionModel zip(Boolean useCredential, String secretId, String password) {
      return action().deliverEmailsEnabled(true).to("a@example.com").bundledAsZip(true)
         .useCredential(useCredential).secretId(secretId).password(password).build();
   }

   private static ServerPathInfoModel path(String path, boolean credential, String secretId) {
      ServerPathInfoModel.Builder b = ServerPathInfoModel.builder().path(path)
         .useCredential(credential);
      return secretId == null ? b.build() : b.secretId(secretId).build();
   }

   private static ScheduleActionModel files(ServerPathInfoModel... infos) {
      GeneralActionModel.Builder b = action().saveToServerEnabled(true);

      for(ServerPathInfoModel info : infos) {
         b.addServerFilePaths(info);
      }

      return b.build();
   }

   private static void checkSecrets(List<ScheduleActionModel> asked,
                                    List<ScheduleActionModel> stored, boolean cloud)
      throws Exception
   {
      WizScheduleEditorOptions.requireSecretsKept(
         asked, stored == null ? null : () -> stored, cloud);
   }

   @Test
   void aZipSecretIdIsRefusedWhileTheServerKeepsNoSecrets() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         checkSecrets(List.of(zip(true, "probe-secret-id", null)), null, false));
      assertTrue(e.getMessage().contains("actions[0].secretId"), e.getMessage());
      assertTrue(e.getMessage().contains("password"), e.getMessage());
   }

   @Test
   void aZipSecretIdIsRefusedOnAnUpdateToo() {
      ScheduleActionModel stored = zip(false, null, "pw");
      assertThrows(IllegalArgumentException.class, () ->
         checkSecrets(List.of(zip(true, "probe-secret-id", null)), List.of(stored), false));
   }

   @Test
   void theSecondActionIsNamedByItsPositionForASecretId() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         checkSecrets(List.of(zip(false, null, "pw"), zip(true, "x", null)), null, false));
      assertTrue(e.getMessage().contains("actions[1].secretId"), e.getMessage());
   }

   @Test
   void theFlagIsCheckedWhetherOrNotTheAttachmentIsZipped() {
      ScheduleActionModel notZipped = action().deliverEmailsEnabled(true).to("a@example.com")
         .bundledAsZip(false).useCredential(true).secretId("x").build();
      assertThrows(IllegalArgumentException.class, () ->
         checkSecrets(List.of(notZipped), null, false));
   }

   @Test
   void aZipSecretIdIsAcceptedWhileTheServerHasASecretsStore() {
      assertDoesNotThrow(() -> checkSecrets(
         List.of(zip(true, "probe-secret-id", null),
                 files(path("sftp://h/x", true, "disk-secret"))), null, true));
   }

   @Test
   void aZipPasswordAndNoCredentialPassWhileTheServerKeepsNoSecrets() {
      assertDoesNotThrow(() -> checkSecrets(
         List.of(zip(false, null, "pw"), zip(null, null, "pw"), zip(false, "ignored", "pw"),
                 files(path("sftp://h/x", false, null))), null, false));
   }

   @Test
   void theSecretIdAnActionAlreadyStoresPassesOnAnUpdate() {
      ScheduleActionModel stored = zip(true, " old-id ", null);
      assertDoesNotThrow(() -> checkSecrets(
         List.of(zip(true, "old-id", null)), List.of(stored), false));
   }

   @Test
   void aDifferentSecretIdIsRefusedOnAnUpdate() {
      ScheduleActionModel stored = zip(true, "old-id", null);
      assertThrows(IllegalArgumentException.class, () -> checkSecrets(
         List.of(zip(true, "new-id", null)), List.of(stored), false));
   }

   @Test
   void theStoredZipSecretIsMatchedByPositionNotByAnyAction() {
      ScheduleActionModel first = zip(true, "one", null);
      ScheduleActionModel second = zip(false, null, "pw");
      assertThrows(IllegalArgumentException.class, () -> checkSecrets(
         List.of(zip(false, null, "pw"), zip(true, "one", null)), List.of(first, second), false));
   }

   @Test
   void aSaveToDiskSecretIdIsRefusedNamingTheEntry() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         checkSecrets(List.of(zip(false, null, "pw"),
                              files(path("/tmp/a", false, null),
                                    path("sftp://h/x", true, "disk-secret"))), null, false));
      assertTrue(e.getMessage().contains("actions[1].serverFilePaths[1].secretId"),
                 e.getMessage());
      assertTrue(e.getMessage().contains("username"), e.getMessage());
   }

   @Test
   void aSaveToDiskSecretIdTheActionAlreadyStoresPassesWhateverItsOrder() {
      ScheduleActionModel stored = files(path("sftp://h/y", true, "other"),
                                         path("sftp://h/x", true, "disk-secret"));
      assertDoesNotThrow(() -> checkSecrets(
         List.of(files(path("sftp://h/x", true, "disk-secret"))), List.of(stored), false));
   }

   @Test
   void aSaveToDiskSecretIdForAnotherPathOrIdIsRefusedOnAnUpdate() {
      ScheduleActionModel stored = files(path("sftp://h/x", true, "disk-secret"));
      assertThrows(IllegalArgumentException.class, () -> checkSecrets(
         List.of(files(path("sftp://h/z", true, "disk-secret"))), List.of(stored), false));
      assertThrows(IllegalArgumentException.class, () -> checkSecrets(
         List.of(files(path("sftp://h/x", true, "another"))), List.of(stored), false));
   }

   private static final IdentityID ADMIN = new IdentityID("admin", "org1");
   private static final IdentityID BOB = new IdentityID("bob", "org1");
   private static final VSBookmarkInfoModel HOME =
      mark("(Home)", VSBookmarkInfo.ALLSHARE, ADMIN);
   private static final VSBookmarkInfoModel PRIV =
      mark("priv", VSBookmarkInfo.PRIVATE, ADMIN);

   private static VSBookmarkInfoModel mark(String name, int type, IdentityID owner) {
      return VSBookmarkInfoModel.builder().name(name).type(type).owner(owner).build();
   }

   private static GeneralActionModel asking(VSBookmarkInfoModel... marks) {
      return action().sheet("sheet").addBookmarks(marks).build();
   }

   /** A task run as {@code runAs} (the owner when null), its dashboard action storing the marks. */
   private static ScheduleTask taskOf(IdentityID runAs, VSBookmarkInfoModel... stored) {
      ScheduleTask task = new ScheduleTask();
      task.setOwner(ADMIN);

      if(runAs != null) {
         task.setIdentity(new User(runAs));
      }

      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheet("sheet");
      action.setBookmarks(java.util.Arrays.stream(stored).map(VSBookmarkInfoModel::name)
                             .toArray(String[]::new));
      action.setBookmarkUsers(java.util.Arrays.stream(stored).map(VSBookmarkInfoModel::owner)
                                 .toArray(IdentityID[]::new));
      action.setBookmarkTypes(java.util.Arrays.stream(stored).mapToInt(VSBookmarkInfoModel::type)
                                 .toArray());
      task.addAction(action);
      return task;
   }

   private static List<String> bookmarks(List<ScheduleActionModel> asked, ScheduleTask built,
                                         ScheduleTask stored)
   {
      return WizScheduleEditorOptions.requireBookmarksKept(asked, built, stored);
   }

   /** Bug #83408: a create whose every bookmark the save removes is refused, naming the field. */
   @Test
   void aCreateLeftWithNoBookmarkIsRefused() {
      ScheduleTask built = taskOf(null);
      built.setOwner(BOB);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         bookmarks(List.of(asking(PRIV)), built, null));

      assertTrue(e.getMessage().contains("'actions[0].bookmarks'"), e.getMessage());
      assertTrue(e.getMessage().contains("priv(admin)"), e.getMessage());
      assertTrue(e.getMessage().contains("bob"), e.getMessage());
   }

   @Test
   void aChangedRunAsThatLeavesNoBookmarkIsRefusedAndNamesTheRunAs() {
      ScheduleTask stored = taskOf(null, HOME, PRIV);
      ScheduleTask built = taskOf(BOB);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         bookmarks(List.of(asking(PRIV)), built, stored));

      assertTrue(e.getMessage().contains("'actions[0].bookmarks'"), e.getMessage());
      assertTrue(e.getMessage().contains("runs as bob"), e.getMessage());
   }

   @Test
   void someBookmarksRemovedIsAWarningThatNamesWhatWentAndWhatStayed() {
      ScheduleTask stored = taskOf(null, HOME, PRIV);
      ScheduleTask built = taskOf(BOB, HOME);

      List<String> warnings = bookmarks(List.of(asking(HOME, PRIV)), built, stored);

      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).startsWith("actions[0].bookmarks: priv(admin) will be removed"),
                 warnings.get(0));
      assertTrue(warnings.get(0).contains("runs as bob"), warnings.get(0));
      assertTrue(warnings.get(0).contains("kept: (Home)"), warnings.get(0));
   }

   @Test
   void aChangedBookmarkListThatLeavesNoneIsRefusedWithoutBlamingTheRunAs() {
      ScheduleTask stored = taskOf(BOB, HOME);
      ScheduleTask built = taskOf(BOB);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         bookmarks(List.of(asking(PRIV)), built, stored));

      assertTrue(e.getMessage().contains("the save removes them"), e.getMessage());
      assertFalse(e.getMessage().contains("runs as"), e.getMessage());
   }

   /** Pausing or renaming a task whose bookmarks were already unusable must stay possible. */
   @Test
   void anUpdateThatChangesNeitherTheRunAsNorTheBookmarksOnlyWarns() {
      ScheduleTask stored = taskOf(BOB, PRIV);
      ScheduleTask built = taskOf(BOB);

      List<String> warnings = bookmarks(List.of(asking(PRIV)), built, stored);

      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).contains("priv(admin) will be removed, the save removes them"),
                 warnings.get(0));
      assertTrue(warnings.get(0).contains("kept: none"), warnings.get(0));
   }

   @Test
   void nothingRemovedIsNotReported() {
      ScheduleTask stored = taskOf(null, HOME, PRIV);
      ScheduleTask built = taskOf(BOB, HOME, PRIV);

      assertEquals(List.of(), bookmarks(List.of(asking(HOME, PRIV)), built, stored));
   }

   /** The editor shows the home bookmark owned by the reader; the stored one has its own owner. */
   @Test
   void theHomeBookmarkIsMatchedByNameWhateverItsOwner() {
      ScheduleTask built = taskOf(null, mark("(Home)", VSBookmarkInfo.ALLSHARE, BOB));

      assertEquals(List.of(), bookmarks(
         List.of(asking(mark("(Home)", VSBookmarkInfo.ALLSHARE, ADMIN))), built, null));
   }

   @Test
   void aPrivateBookmarkOfAnotherOwnerWithTheSameNameIsNotTheSameBookmark() {
      ScheduleTask built = taskOf(null, mark("priv", VSBookmarkInfo.PRIVATE, BOB));

      assertThrows(IllegalArgumentException.class,
                   () -> bookmarks(List.of(asking(PRIV)), built, null));
   }

   @Test
   void anActionWithoutBookmarksOrADifferentActionCountIsSkipped() {
      ScheduleTask built = taskOf(BOB);

      assertEquals(List.of(), bookmarks(List.of(asking()), built, null));
      assertEquals(List.of(), bookmarks(List.of(asking(PRIV), asking(PRIV)), built, null));
      assertEquals(List.of(), bookmarks(List.of(), built, null));
   }

   private static final ActionFeatures NO_EXPAND = new ActionFeatures(true, true, true, false);
   private static final ActionFeatures NO_EXPAND_NO_DISK =
      new ActionFeatures(true, false, true, false);

   private static void expand(List<ScheduleActionModel> asked, List<ScheduleActionModel> stored,
                              ActionFeatures features) throws Exception
   {
      WizScheduleEditorOptions.requireExpandKept(
         asked, stored == null ? null : () -> stored, features);
   }

   private static GeneralActionModel.Builder diskAction() {
      return action().saveToServerEnabled(true)
         .addServerFilePaths(ServerPathInfoModel.builder().path("/tmp/x").build());
   }

   private static void refusedEmailLayout(GeneralActionModel.Builder layout, String field) {
      ScheduleActionModel asked = layout.deliverEmailsEnabled(true).build();
      SecurityException e = assertThrows(SecurityException.class,
                                         () -> expand(List.of(asked), null, NO_EXPAND));
      assertTrue(e.getMessage().contains("'actions[0]." + field + "'"), e.getMessage());
      assertTrue(e.getMessage().contains("ScheduleExpandComponents"), e.getMessage());
   }

   @Test
   void anEmailLayoutOtherThanMatchIsRefusedNamingTheFieldAndTheRight() {
      refusedEmailLayout(action().emailMatchLayout(false), "emailMatchLayout");
      refusedEmailLayout(action().emailExpandSelections(true), "emailExpandSelections");
      refusedEmailLayout(action().emailOnlyDataComponents(true), "emailOnlyDataComponents");
   }

   @Test
   void everyOffendingFlagOfAnActionIsNamed() {
      ScheduleActionModel asked = action().emailMatchLayout(false).emailExpandSelections(true)
         .build();
      SecurityException e = assertThrows(SecurityException.class,
                                         () -> expand(List.of(action().build(), asked), null,
                                                      NO_EXPAND));
      assertTrue(e.getMessage().contains("'actions[1].emailMatchLayout'"), e.getMessage());
      assertTrue(e.getMessage().contains("'actions[1].emailExpandSelections'"), e.getMessage());
      assertFalse(e.getMessage().contains("emailOnlyDataComponents"), e.getMessage());
   }

   @Test
   void unsetOrMatchLayoutFlagsAndAUserWithTheRightPass() {
      assertDoesNotThrow(() -> expand(List.of(action().build()), null, NO_EXPAND));
      assertDoesNotThrow(() -> expand(
         List.of(action().emailMatchLayout(true).emailExpandSelections(false)
                    .emailOnlyDataComponents(false).saveMatchLayout(true).build()),
         null, NO_EXPAND));
      assertDoesNotThrow(() -> expand(
         List.of(diskAction().emailMatchLayout(false).saveMatchLayout(false)
                    .emailOnlyDataComponents(true).saveExpandSelections(true).build()),
         null, ALL));
   }

   @Test
   void anEmailLayoutIsRefusedEvenWhenTheStoredActionHasIt() {
      ScheduleActionModel same = action().emailMatchLayout(false).build();
      assertThrows(SecurityException.class,
                   () -> expand(List.of(same), List.of(same), NO_EXPAND));
   }

   @Test
   void onlyDashboardActionsAreChecked() {
      ScheduleActionModel other = GeneralActionModel.builder().label("b")
         .actionType("BackupAction").emailMatchLayout(false).build();
      assertDoesNotThrow(() -> expand(List.of(other), null, NO_EXPAND));
   }

   @Test
   void aSaveToDiskLayoutIsRefusedOnACreateAndWhenChangedFromTheStoredAction() {
      ScheduleActionModel asked = diskAction().saveMatchLayout(false).build();
      SecurityException e = assertThrows(SecurityException.class,
                                         () -> expand(List.of(asked), null, NO_EXPAND));
      assertTrue(e.getMessage().contains("'actions[0].saveMatchLayout'"), e.getMessage());

      ScheduleActionModel storedMatch = diskAction().saveMatchLayout(true).build();
      assertThrows(SecurityException.class,
                   () -> expand(List.of(asked), List.of(storedMatch), NO_EXPAND));

      ScheduleActionModel expandAsked = diskAction().saveExpandSelections(true)
         .saveOnlyDataComponents(true).build();
      SecurityException f = assertThrows(SecurityException.class,
                                         () -> expand(List.of(expandAsked), null, NO_EXPAND));
      assertTrue(f.getMessage().contains("'actions[0].saveExpandSelections'"), f.getMessage());
      assertTrue(f.getMessage().contains("'actions[0].saveOnlyDataComponents'"), f.getMessage());
   }

   @Test
   void aSaveToDiskLayoutTheStoredActionAlreadyHasPasses() {
      ScheduleActionModel same = diskAction().saveMatchLayout(false).saveExpandSelections(true)
         .build();
      assertDoesNotThrow(() -> expand(List.of(same), List.of(same), NO_EXPAND));
   }

   @Test
   void aSaveToDiskLayoutNeedsSaveToDiskInUseAndHeld() {
      ScheduleActionModel noDisk = action().saveMatchLayout(false).build();
      assertDoesNotThrow(() -> expand(List.of(noDisk), null, NO_EXPAND));
      ScheduleActionModel asked = diskAction().saveMatchLayout(false).build();
      assertDoesNotThrow(() -> expand(List.of(asked), null, NO_EXPAND_NO_DISK));
   }

   @Test
   void theStoredTaskIsOnlyReadForASaveToDiskLayout() {
      boolean[] read = {false};
      assertDoesNotThrow(() -> WizScheduleEditorOptions.requireExpandKept(
         List.of(action().deliverEmailsEnabled(true).build()), () -> {
            read[0] = true;
            return List.of();
         }, NO_EXPAND));
      assertFalse(read[0]);
   }

   @Test
   void theStoredTaskIsOnlyReadForASecret() {
      boolean[] read = {false};
      assertDoesNotThrow(() -> WizScheduleEditorOptions.requireSecretsKept(
         List.of(zip(false, null, "pw")), () -> {
            read[0] = true;
            return List.of();
         }, false));
      assertFalse(read[0]);
   }
}
