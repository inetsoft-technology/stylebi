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

import inetsoft.sree.schedule.TimeCondition;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.model.*;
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
}
