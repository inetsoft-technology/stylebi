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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Bug #83140, the check that the Schedule tab's editor save did not silently drop what the user
 * asked for. The save resets the notification, email delivery and Save to Disk sections of an
 * action, and the start time of a condition, for a user without the matching schedule option. The
 * Schedule page hides those sections; a tool that sends the whole editor model must refuse them
 * instead, naming the field, as the simple schedule tools do.
 *
 * <p>The request is compared with the task the save built from it, and only for an option the
 * user lacks, so a task sent back as the editor read it (the restricted sections unchanged) passes.
 * The time range is checked by the plugin, not here.
 */
final class WizScheduleEditorOptions {
   private WizScheduleEditorOptions() {
   }

   static void requireKept(ScheduleTaskEditorModel asked, ScheduleTaskEditorModel built,
                           ActionFeatures features, boolean startTime)
   {
      requireKept(asked.conditions(), asked.actions(), built.conditions(), built.actions(),
                  features, startTime);
   }

   static void requireKept(List<ScheduleConditionModel> askedConditions,
                           List<ScheduleActionModel> askedActions,
                           List<ScheduleConditionModel> builtConditions,
                           List<ScheduleActionModel> builtActions,
                           ActionFeatures features, boolean startTime)
   {
      if(startTime && features.notificationEmail() && features.saveToDisk() &&
         features.emailDelivery())
      {
         return;
      }

      if(!startTime) {
         requireTimesKept(askedConditions, builtConditions);
      }

      if(!features.notificationEmail() || !features.saveToDisk() || !features.emailDelivery()) {
         for(int i = 0; i < askedActions.size() && i < builtActions.size(); i++) {
            if(askedActions.get(i) instanceof GeneralActionModel want &&
               builtActions.get(i) instanceof GeneralActionModel got)
            {
               requireActionKept(i, want, got, features);
            }
         }
      }
   }

   /**
    * Refuses a From address on an email action while the server does not let a user type one
    * ({@code mail.from.enabled} off). The Schedule page shows the field read-only and the save
    * stores whatever the request carries, so the request is refused instead, naming the field.
    * A value the Schedule page would send anyway passes: blank, one of {@code defaults} (the sender
    * the page shows or the save would store), or what the action at the same position already
    * stores, so a task read back from the editor is accepted unchanged.
    *
    * @param stored   reads the actions of the stored task on an update, null on a create.
    * @param defaults the senders the page would give; both are read only for a custom address.
    */
   static void requireFromKept(List<ScheduleActionModel> asked,
                               StoredActions stored, boolean fromEnabled,
                               Supplier<List<String>> defaults)
      throws Exception
   {
      if(fromEnabled) {
         return;
      }

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel want) || !emailOn(want)) {
            continue;
         }

         String from = normalize(want.fromEmail());

         if(from.isEmpty() || defaults.get().stream().anyMatch(d -> from.equals(normalize(d)))) {
            continue;
         }

         List<ScheduleActionModel> have = stored == null ? null : stored.actions();

         if(have != null && i < have.size() &&
            have.get(i) instanceof GeneralActionModel same &&
            from.equals(normalize(same.fromEmail())))
         {
            continue;
         }

         throw new IllegalArgumentException(
            "'actions[" + i + "].fromEmail' cannot be set: the server setting " +
            "mail.from.enabled is off, so the Schedule page shows the sender read-only and does " +
            "not let a user choose it. Leave 'fromEmail' out to use the default sender.");
      }
   }

   /** Reads the actions of the stored task, in the order of the editor model. */
   @FunctionalInterface
   interface StoredActions {
      List<ScheduleActionModel> actions() throws Exception;
   }

   private static boolean emailOn(GeneralActionModel action) {
      return Boolean.TRUE.equals(action.deliverEmailsEnabled()) ||
         action.to() != null && !action.to().isBlank();
   }

   private static String normalize(String address) {
      return address == null ? "" : address.trim().toLowerCase(java.util.Locale.ROOT);
   }

   private static void requireTimesKept(List<ScheduleConditionModel> asked,
                                        List<ScheduleConditionModel> built)
   {
      List<TimeConditionModel> got = new ArrayList<>();

      for(ScheduleConditionModel model : built) {
         if(model instanceof TimeConditionModel t) {
            got.add(t);
         }
      }

      int k = 0;

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof TimeConditionModel want)) {
            continue;
         }

         boolean restricted = want.type() == TimeCondition.AT ||
            want.type() == TimeCondition.EVERY_HOUR;

         if(k < got.size() && got.get(k).type() == want.type()) {
            TimeConditionModel have = got.get(k++);

            if(differs(want.hour(), have.hour()) || differs(want.minute(), have.minute()) ||
               want.type() == TimeCondition.AT && differs(want.date(), have.date()))
            {
               throw new IllegalArgumentException(
                  "'conditions[" + i + "].time' would not be kept as given: a user without the " +
                  "Start Time schedule option cannot set the time of a condition, the Schedule " +
                  "page stores its own time instead. Send the time the task already has, or " +
                  "leave it out.");
            }
         }
         else if(restricted) {
            throw new IllegalArgumentException(
               "'conditions[" + i + "].type' would not be kept: a once (at) or hourly condition " +
               "needs the Start Time schedule option of the Schedule page, which you do not " +
               "have; use a daily, weekly or monthly schedule.");
         }
      }
   }

   /** A value the request set that the save did not keep; an unset request value never differs. */
   private static boolean differs(Object asked, Object built) {
      return asked != null && !asked.equals(built);
   }

   private static void requireActionKept(int i, GeneralActionModel want, GeneralActionModel got,
                                         ActionFeatures features)
   {
      if(!features.emailDelivery() &&
         (on(want.deliverEmailsEnabled(), want.to()) || on(got.deliverEmailsEnabled(), got.to())))
      {
         requireSame(i, "email", "Email Delivery",
                     on(want.deliverEmailsEnabled(), want.to()) ==
                     on(got.deliverEmailsEnabled(), got.to()));
         requireSame(i, "email.to", "Email Delivery",
                     split(want.to()).equals(split(got.to())));
         requireSame(i, "email.cc", "Email Delivery",
                     split(want.ccAddress()).equals(split(got.ccAddress())));
         requireSame(i, "email.bcc", "Email Delivery",
                     split(want.bccAddress()).equals(split(got.bccAddress())));
         requireSame(i, "email.subject", "Email Delivery",
                     text(want.subject()).equals(text(got.subject())));
         requireSame(i, "email.message", "Email Delivery",
                     text(want.message()).equals(text(got.message())));
         requireSame(i, "email.format", "Email Delivery",
                     text(want.format()).equals(text(got.format())));
      }

      if(!features.notificationEmail() &&
         (on(want.notificationEnabled(), want.notifications()) ||
          on(got.notificationEnabled(), got.notifications())))
      {
         requireSame(i, "notification", "Notification Email",
                     on(want.notificationEnabled(), want.notifications()) ==
                     on(got.notificationEnabled(), got.notifications()) &&
                     split(want.notifications()).equals(split(got.notifications())) &&
                     Boolean.TRUE.equals(want.notifyIfFailed()) ==
                     Boolean.TRUE.equals(got.notifyIfFailed()) &&
                     Boolean.TRUE.equals(want.link()) == Boolean.TRUE.equals(got.link()));
      }

      if(!features.saveToDisk() &&
         (Boolean.TRUE.equals(want.saveToServerEnabled()) || !paths(want).isEmpty() ||
          Boolean.TRUE.equals(got.saveToServerEnabled()) || !paths(got).isEmpty()))
      {
         requireSame(i, "saveToDisk", "Save to Disk",
                     paths(want).equals(paths(got)) &&
                     Boolean.TRUE.equals(want.saveToServerEnabled()) ==
                     Boolean.TRUE.equals(got.saveToServerEnabled()));
      }
   }

   private static void requireSame(int i, String field, String option, boolean same) {
      if(!same) {
         throw new SecurityException(
            "'actions[" + i + "]." + field + "' would not be kept as given: a user without the " +
            option + " schedule option of the Schedule page cannot set it, the save drops it. " +
            "Send the section as the task already has it, or leave it out.");
      }
   }

   private static boolean on(Boolean enabled, String addresses) {
      return Boolean.TRUE.equals(enabled) || !blank(addresses);
   }

   private static List<String> paths(GeneralActionModel model) {
      List<String> paths = new ArrayList<>();

      for(ServerPathInfoModel info : model.serverFilePaths()) {
         paths.add(text(info.path()));
      }

      if(paths.isEmpty() && model.filePaths() != null) {
         for(String path : model.filePaths()) {
            paths.add(text(path));
         }
      }

      return paths;
   }

   private static List<String> split(String text) {
      List<String> list = new ArrayList<>();

      if(text != null) {
         for(String part : text.split("[,;]")) {
            if(!part.isBlank()) {
               list.add(part.trim());
            }
         }
      }

      return list;
   }

   private static String text(String text) {
      return text == null ? "" : text.trim();
   }

   private static boolean blank(String text) {
      return text == null || text.isBlank();
   }
}
