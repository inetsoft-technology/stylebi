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

import inetsoft.sree.schedule.FTPUtil;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.Identity;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.util.Tool;
import inetsoft.web.admin.schedule.ScheduleSecretIdChecker;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    * Refuses a layout other than the match layout on a dashboard action while the user lacks the
    * Expand Components action of the Schedule page (Bug #83503). The save throws the page's bare
    * "You do not have permission to Expand Components." for the email layout flags while it builds
    * the task, before {@link #requireKept} can run, and it does not check the Save to Disk layout
    * flags at all. The request is refused up front instead, naming each field and the missing
    * right, as the simple schedule tools do.
    *
    * <p>Only what the request asks is read, as for {@link #requireFromKept}; an unset flag is the
    * match layout. The email flags are refused whenever they ask for another layout, as the page
    * refuses them. A Save to Disk flag is refused only when it differs from the action at the
    * same position of the stored task, so a task read back from the editor can be sent again, and
    * only for an action that saves to disk, by a user who holds that option (a user without it
    * has the section reset by the save and is refused by {@link #requireKept}).
    *
    * @param stored reads the actions of the stored task on an update, null on a create; read only
    *               when a Save to Disk layout flag is asked for.
    */
   static void requireExpandKept(List<ScheduleActionModel> asked, StoredActions stored,
                                 ActionFeatures features)
      throws Exception
   {
      if(features.expandComponents()) {
         return;
      }

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel want) ||
            !"ViewsheetAction".equals(want.actionType()))
         {
            continue;
         }

         List<String> fields = new ArrayList<>();

         if(Boolean.FALSE.equals(want.emailMatchLayout())) {
            fields.add("emailMatchLayout");
         }

         if(Boolean.TRUE.equals(want.emailExpandSelections())) {
            fields.add("emailExpandSelections");
         }

         if(Boolean.TRUE.equals(want.emailOnlyDataComponents())) {
            fields.add("emailOnlyDataComponents");
         }

         boolean saveFlags = features.saveToDisk() &&
            (Boolean.FALSE.equals(want.saveMatchLayout()) ||
             Boolean.TRUE.equals(want.saveExpandSelections()) ||
             Boolean.TRUE.equals(want.saveOnlyDataComponents())) &&
            (Boolean.TRUE.equals(want.saveToServerEnabled()) || !paths(want).isEmpty());

         if(saveFlags) {
            List<ScheduleActionModel> have = stored == null ? null : stored.actions();
            GeneralActionModel same = have != null && i < have.size() &&
               have.get(i) instanceof GeneralActionModel g ? g : null;

            if(Boolean.FALSE.equals(want.saveMatchLayout()) &&
               (same == null || !Boolean.FALSE.equals(same.saveMatchLayout())))
            {
               fields.add("saveMatchLayout");
            }

            if(Boolean.TRUE.equals(want.saveExpandSelections()) &&
               (same == null || !Boolean.TRUE.equals(same.saveExpandSelections())))
            {
               fields.add("saveExpandSelections");
            }

            if(Boolean.TRUE.equals(want.saveOnlyDataComponents()) &&
               (same == null || !Boolean.TRUE.equals(same.saveOnlyDataComponents())))
            {
               fields.add("saveOnlyDataComponents");
            }
         }

         if(!fields.isEmpty()) {
            final int index = i;
            String names = fields.stream().map(f -> "'actions[" + index + "]." + f + "'")
               .collect(java.util.stream.Collectors.joining(", "));
            throw new SecurityException(
               names + " cannot be set: a user without the Expand Components " +
               "(ScheduleExpandComponents) action of the Schedule page cannot choose a layout " +
               "other than the match layout, expand selection lists and trees, or export only " +
               "the data components. Leave it out to keep the match layout.");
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

   /**
    * Refuses a secret id on an action while the server keeps no secrets store (Bug #83331). Only a
    * cloud secrets store can resolve an id; with local secrets the Schedule page does not offer
    * "Use Secret ID", yet the save stores the flag and the id as sent, so a zip would be stored
    * with no password and a run would fail to load the credential. A tool that sends the whole
    * editor model is refused instead, naming the field, as the simple schedule tools are.
    *
    * <p>The flag is what the save stores, so it is what is checked (the zip's
    * {@code useCredential} whether or not {@code bundledAsZip} is set, and the
    * {@code useCredential} of each Save to Disk entry). A secret the stored task already holds is
    * accepted, so a task read back from the editor can be sent again, and so changed to a password.
    * The zip is compared with the action at the same position, as {@link #requireFromKept} does; a
    * Save to Disk entry with any entry of that action, by id and path.
    *
    * @param stored reads the actions of the stored task on an update, null on a create; read only
    *               when a secret is asked for.
    */
   static void requireSecretsKept(List<ScheduleActionModel> asked, StoredActions stored,
                                  boolean cloudSecrets)
      throws Exception
   {
      if(cloudSecrets) {
         return;
      }

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel want)) {
            continue;
         }

         boolean zip = Boolean.TRUE.equals(want.useCredential());

         if(!zip && !anyCredential(want)) {
            continue;
         }

         List<ScheduleActionModel> have = stored == null ? null : stored.actions();
         GeneralActionModel same = have != null && i < have.size() &&
            have.get(i) instanceof GeneralActionModel g ? g : null;

         if(zip && !(same != null && Boolean.TRUE.equals(same.useCredential()) &&
                     text(want.secretId()).equals(text(same.secretId()))))
         {
            throw new IllegalArgumentException(
               "'actions[" + i + "].secretId' is not available: this server does not store " +
               "secrets, so an id cannot hold the zip password and the Schedule page does not " +
               "offer it. Set 'useCredential' false and give 'password'.");
         }

         for(int j = 0; j < want.serverFilePaths().size(); j++) {
            ServerPathInfoModel info = want.serverFilePaths().get(j);

            if(info.useCredential() && !holds(same, info)) {
               throw new IllegalArgumentException(
                  "'actions[" + i + "].serverFilePaths[" + j + "].secretId' is not available: " +
                  "this server does not store secrets, so an id cannot hold the login and the " +
                  "Schedule page does not offer it. Set 'useCredential' false and give " +
                  "'username' and 'password'.");
            }
         }
      }
   }

   /**
    * Refuses a Save to Disk path that is not inside a server location while the server has
    * locations (Bug #83523). The Schedule page offers a location and a path inside it and cannot
    * make any other path, and the simple schedule tools refuse one naming {@code location}; the
    * editor model carries the whole path, so it is checked here, naming the field.
    *
    * <p>Only what the save stores is checked: the entries of an action that saves to disk, one per
    * save format. A path the stored task already holds is accepted, so a task made before the
    * locations were configured can be read and sent back, and so renamed or enabled. The caller
    * runs it only for a user who holds Save to Disk, whose other refusal is the option's.
    *
    * @param stored    reads the actions of the stored task on an update, null on a create; read
    *                  only when a path outside every location is asked for.
    * @param locations the server's Save to Disk locations, read only when an action saves to
    *                  disk.
    */
   static void requireLocationKept(List<ScheduleActionModel> asked, StoredActions stored,
                                   Supplier<List<ServerLocation>> locations)
      throws Exception
   {
      List<ServerLocation> found = null;

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel want) ||
            !Boolean.TRUE.equals(want.saveToServerEnabled()))
         {
            continue;
         }

         int count = Math.min(want.saveFormats().length, want.serverFilePaths().size());

         for(int j = 0; j < count; j++) {
            ServerPathInfoModel info = want.serverFilePaths().get(j);
            String path = info.path();

            if(path == null || path.isBlank()) {
               continue;
            }

            if(found == null) {
               found = locations.get();
            }

            if(found.isEmpty()) {
               return;
            }

            if(insideLocation(info, found) || stored != null && storedPath(stored, path)) {
               continue;
            }

            throw new IllegalArgumentException(
               "'actions[" + i + "].serverFilePaths[" + j + "].path' \"" + hideLogin(path) +
               "\" is not inside a server location: this server saves files to one of its " +
               "server locations (" + describe(found) + "); give the file's path inside one of " +
               "these folders, such as \"" + hideLogin(found.get(0).path()) + "/<file name>\". " +
               "get_dashboard_schedule_options lists them as 'serverLocationPaths'.");
         }
      }
   }

   /** Whether any action of the stored task holds the path. */
   /**
    * Refuses an integer or double value parameter whose value is missing or is not a number,
    * naming the parameter, before the save builds the task (Bug #83648). The build converts the
    * value with a swallowed parse failure and keeps the raw text; a null is then stored as the
    * text {@code __NULL__}, which the numeric read cannot parse, so the whole action is dropped
    * when the stored task is read back while the save answers success. The Add Parameter dialog
    * refuses such a value in the browser only. An array parameter is checked per item the way the
    * build splits it; a variable or an expression is not a value to convert and is left alone.
    */
   static void requireNumericParameters(List<ScheduleActionModel> asked) {
      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel action)) {
            continue;
         }

         List<AddParameterDialogModel> parameters = action.parameters();

         for(int j = 0; j < parameters.size(); j++) {
            AddParameterDialogModel parameter = parameters.get(j);
            String type = parameter.type();

            if(!XSchema.INTEGER.equals(type) && !XSchema.DOUBLE.equals(type) ||
               parameter.value() == null ||
               !DynamicValueModel.VALUE.equals(parameter.value().getType()))
            {
               continue;
            }

            String field = "actions[" + i + "].parameters[" + j + "].value";
            Object value = parameter.value().getValue();

            if(value == null) {
               throw new IllegalArgumentException(
                  "'" + field + "' of parameter \"" + parameter.name() + "\" is required: " +
                  "a parameter of type " + type + " needs a number, and the task would lose " +
                  "its action when it is read back.");
            }

            String text = value.toString();

            if(parameter.array()) {
               // the same split the build uses for an array parameter
               text = text.replace("\\,", "\n").replaceAll("[\\[\\]]", "");

               for(String item : text.split(",\\s*")) {
                  requireNumber(parameter, type, item, field);
               }
            }
            else {
               requireNumber(parameter, type, text, field);
            }
         }
      }
   }

   private static void requireNumber(AddParameterDialogModel parameter, String type, String text,
                                     String field)
   {
      try {
         WizScheduleActions.requireTyped(type, text, field);
      }
      catch(IllegalArgumentException e) {
         throw new IllegalArgumentException(
            "Parameter \"" + parameter.name() + "\": " + e.getMessage(), e);
      }
   }

   private static boolean storedPath(StoredActions stored, String path) throws Exception {
      for(ScheduleActionModel have : stored.actions()) {
         if(have instanceof GeneralActionModel g &&
            g.serverFilePaths().stream().anyMatch(info -> path.equals(info.path())))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Whether the path is a location's folder or inside it. A file path is compared with the
    * separators of both unified, and a parent reference is never inside; an FTP or SFTP path is
    * compared by server, as the save compares it with a location's login.
    */
   private static boolean insideLocation(ServerPathInfoModel info, List<ServerLocation> locations) {
      // the path as the save stores it: the editor route does not trim, so a leading space makes
      // a relative path outside every location
      String path = info.path();
      boolean remote = info.ftp() || isRemote(path);

      for(ServerLocation location : locations) {
         String folder = location.path();

         if(remote) {
            FTPUtil.Endpoint asked = endpoint(path);
            FTPUtil.Endpoint offered = endpoint(folder);

            if(asked != null && asked.isSameServer(offered) &&
               ScheduleSecretIdChecker.isInFolder(asked.path(), offered.path()))
            {
               return true;
            }
         }
         else if(!isRemote(folder) && ScheduleSecretIdChecker.isInFolder(
            path.replace('\\', '/'), folder.trim().replace('\\', '/')))
         {
            return true;
         }
      }

      return false;
   }

   private static boolean isRemote(String path) {
      String lower = path.toLowerCase(java.util.Locale.ROOT);
      return lower.startsWith("ftp://") || lower.startsWith("sftp://");
   }

   private static FTPUtil.Endpoint endpoint(String path) {
      try {
         return FTPUtil.parseEndpoint(path);
      }
      catch(Exception e) {
         return null;
      }
   }

   private static String describe(List<ServerLocation> locations) {
      return String.join(", ", locations.stream()
         .map(l -> "\"" + l.label() + "\": " + hideLogin(l.path())).toList());
   }

   /** The path of an FTP or SFTP location without the login in front of its host. */
   static String hideLogin(String path) {
      return path == null ? "" : path.replaceFirst("^((?:s?ftp)://)[^/@]*@", "$1");
   }

   private static boolean anyCredential(GeneralActionModel action) {
      return action.serverFilePaths().stream().anyMatch(ServerPathInfoModel::useCredential);
   }

   /** Whether the stored action keeps the same secret id for the same path. */
   private static boolean holds(GeneralActionModel stored, ServerPathInfoModel info) {
      return stored != null && stored.serverFilePaths().stream().anyMatch(
         have -> have.useCredential() && text(have.path()).equals(text(info.path())) &&
            text(have.secretId()).equals(text(info.secretId())));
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

   /**
    * Reports the bookmarks of a dashboard action that the save removed, because the identity the
    * task runs as cannot use them (Bug #83408). The save keeps only the bookmarks the run-as
    * identity owns, the all-shared ones, and the group-shared ones of its own group, and says
    * nothing about the rest, so an action can be stored with no bookmark, which fails every run.
    * The request is compared with the task the save built, action by action, so the answer is the
    * server's own resolution of the run-as identity and its groups.
    *
    * <p>An action left with none is refused, naming the field, when this call caused it: a create,
    * a changed run-as identity, or a changed bookmark list. Any other drop is returned as a
    * warning, so a task whose bookmarks were already unusable can still be paused or renamed.
    * Nothing is compared when the action counts differ (an action without a sheet is not kept).
    *
    * @param stored the task before an update, null on a create.
    * @return the warnings, empty when nothing was removed.
    */
   static List<String> requireBookmarksKept(List<ScheduleActionModel> asked, ScheduleTask built,
                                            ScheduleTask stored)
   {
      List<String> warnings = new ArrayList<>();

      if(asked.size() != built.getActionCount()) {
         return warnings;
      }

      boolean runAsChanged =
         stored != null && !sameRunAs(built.getIdentity(), stored.getIdentity());
      String runAs = stored == null || runAsChanged ? runAsName(built) : null;

      for(int i = 0; i < asked.size(); i++) {
         if(!(asked.get(i) instanceof GeneralActionModel want) ||
            !"ViewsheetAction".equals(want.actionType()) || want.bookmarks() == null ||
            want.bookmarks().isEmpty() || !(built.getAction(i) instanceof ViewsheetAction got))
         {
            continue;
         }

         Set<List<Object>> kept = keys(got);
         List<String> dropped = new ArrayList<>();
         List<String> left = new ArrayList<>();
         Set<List<Object>> askedKeys = new HashSet<>();

         for(VSBookmarkInfoModel bookmark : want.bookmarks()) {
            List<Object> key = key(bookmark.name(), bookmark.owner());
            askedKeys.add(key);
            (kept.contains(key) ? left : dropped).add(label(bookmark.name(), bookmark.owner()));
         }

         if(dropped.isEmpty()) {
            continue;
         }

         String list = String.join(", ", dropped);
         String why = runAs == null ? "the save removes them" :
            "the task runs as " + runAs + ", who cannot use them";
         ScheduleAction before = stored != null && i < stored.getActionCount() ?
            stored.getAction(i) : null;
         boolean listChanged = !(before instanceof ViewsheetAction was) ||
            !askedKeys.equals(keys(was));

         if(left.isEmpty() && (stored == null || runAsChanged || listChanged)) {
            throw new IllegalArgumentException(
               "'actions[" + i + "].bookmarks' would be left empty: " + list + " cannot be " +
               "used (a private bookmark of another user, or a bookmark shared with another " +
               "group), and " + why + ". A dashboard action with no bookmark fails every run. " +
               "Give bookmarks the run-as identity can use, for example \"" +
               VSBookmark.HOME_BOOKMARK + "\", or keep the task's run-as as it is.");
         }

         warnings.add("actions[" + i + "].bookmarks: " + list + " will be removed, " + why +
                      "; kept: " + (left.isEmpty() ? "none" : String.join(", ", left)) + ".");
      }

      return warnings;
   }

   private static boolean sameRunAs(Identity a, Identity b) {
      return a == null || b == null ? a == b :
         a.getType() == b.getType() && Tool.equals(a.getIdentityID(), b.getIdentityID());
   }

   private static String runAsName(ScheduleTask task) {
      IdentityID id = task.getIdentity() != null ? task.getIdentity().getIdentityID() :
         task.getOwner();
      return id == null ? null : id.getName();
   }

   /**
    * The bookmarks an action stores, keyed by name and owner as the save's filter does; the home
    * bookmark by name only, since the editor shows its owner as the reader.
    */
   private static Set<List<Object>> keys(ViewsheetAction action) {
      Set<List<Object>> keys = new HashSet<>();
      String[] names = action.getBookmarks();
      IdentityID[] users = action.getBookmarkUsers();

      for(int i = 0; names != null && i < names.length; i++) {
         keys.add(key(names[i], users != null && i < users.length ? users[i] : null));
      }

      return keys;
   }

   private static List<Object> key(String name, IdentityID owner) {
      return VSBookmark.HOME_BOOKMARK.equals(name) ? Arrays.asList(name) :
         Arrays.asList(name, owner);
   }

   private static String label(String name, IdentityID owner) {
      return owner == null || VSBookmark.HOME_BOOKMARK.equals(name) ? name :
         name + "(" + owner.getName() + ")";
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
