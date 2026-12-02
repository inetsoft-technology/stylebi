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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ScheduleTaskMetaData;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.model.EditTaskFolderDialogModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.admin.schedule.model.TaskListModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.regex.Pattern;

/**
 * The task folder operations of the Schedule page for the composer-chat plugin (Redmine #82563):
 * create a folder, rename it, move folders and tasks into a folder, delete folders. Each one is
 * the portal's own operation on the real user, with the portal's own rights (WRITE on the folder
 * a folder is added to or tasks are moved into, DELETE and WRITE to rename, DELETE to move or
 * delete a folder, the move rule of a task). Where the portal skips what it cannot do (a folder
 * moved into itself, a task that cannot be moved) or stops half way, this refuses it before
 * anything changes and names the entry: a batch is all or nothing, and a dry run
 * ({@link #validate}) refuses what the real call ({@link #apply}) would refuse and changes
 * nothing.
 *
 * <p>Deleting a folder removes the tasks in it, as the portal does. The delete is refused when
 * the folder holds a task the caller cannot see or delete, or a task that any other task waits
 * on (a waiting task that goes with the folders counts too: the portal's delete would stop at
 * the awaited task and leave a part of the folders removed), so nothing a caller does not know
 * about is removed and a delete is all or none, and the answer lists the tasks that go with the
 * folders.</p>
 */
@Service
public class WizScheduleFolders {
   @Autowired
   public WizScheduleFolders(WizDashboardAccess access, ScheduleManager scheduleManager,
                             ScheduleService scheduleService,
                             ScheduleTaskFolderService folderService, WizScheduleService schedules)
   {
      this.access = access;
      this.scheduleManager = scheduleManager;
      this.scheduleService = scheduleService;
      this.folderService = folderService;
      this.schedules = schedules;
   }

   /** What the operation would do; nothing changes. */
   public FolderResult validate(FolderRequest request, Principal user) throws Exception {
      return run(request, user, false);
   }

   /** Does the operation, after the same checks as {@link #validate}. */
   public FolderResult apply(FolderRequest request, Principal user) throws Exception {
      return run(request, user, true);
   }

   private FolderResult run(FolderRequest request, Principal user, boolean store)
      throws Exception
   {
      if(request == null) {
         throw new IllegalArgumentException("The request body is required.");
      }

      access.requireScheduleAccess(user);
      Principal real = WizDashboardAccess.realUser(user);
      String operation = operation(request.operation());

      return switch(operation) {
         case "create" -> create(request, real, store);
         case "rename" -> rename(request, real, store);
         case "move" -> move(request, user, real, store);
         default -> delete(request, user, real, store);
      };
   }

   // ---------------------------------------------------------------- create

   private FolderResult create(FolderRequest request, Principal real, boolean store)
      throws Exception
   {
      requireOnly(request, "create", "path");
      String path = path(request.path(), "path", false);
      // the parents exist already: only the last part is a name this call gives
      requireFolderName(leafOf(path), "path");
      String parent = parentOf(path);
      AssetEntry parentEntry = requireFolder(parent, "path", real, "the parent folder");

      if(!folderService.checkFolderPermission(parent, real, ResourceAction.WRITE)) {
         throw new SecurityException(
            "'path': you may not add a folder to \"" + parent + "\" (it needs the Write right).");
      }

      if(folderService.checkAddDuplicate(parentEntry, path, AssetRepository.GLOBAL_SCOPE, real)
         .isDuplicate())
      {
         throw new IllegalArgumentException(
            "'path': a task folder \"" + path + "\" already exists.");
      }

      if(store) {
         folderService.addFolder(parentEntry, path, parent, AssetRepository.GLOBAL_SCOPE, real);
      }

      return new FolderResult("create", store, path, null, null, List.of(path), List.of());
   }

   // ---------------------------------------------------------------- rename

   private FolderResult rename(FolderRequest request, Principal real, boolean store)
      throws Exception
   {
      requireOnly(request, "rename", "path", "newName");
      String path = path(request.path(), "path", false);
      String name = newName(request.newName());
      requireFolder(path, "path", real, "the task folder");

      if(!folderService.checkFolderPermission(path, real, ResourceAction.DELETE) ||
         !folderService.checkFolderPermission(path, real, ResourceAction.WRITE))
      {
         throw new SecurityException(
            "'path': you may not rename the task folder \"" + path +
            "\" (it needs the Delete and Write rights).");
      }

      String renamed = parentOf(path).equals("/") ? name : parentOf(path) + "/" + name;

      if(renamed.equals(path)) {
         throw new IllegalArgumentException(
            "'newName': \"" + name + "\" is already the name of the task folder \"" + path + "\".");
      }

      EditTaskFolderDialogModel model = EditTaskFolderDialogModel.builder()
         .oldPath(path)
         .folderName(name)
         .securityEnabled(false)
         .build();

      if(folderService.checkRenameDuplicate(model).isDuplicate()) {
         throw new IllegalArgumentException(
            "'newName': a task folder \"" + renamed + "\" already exists.");
      }

      if(store) {
         folderService.renameFolder(model, real);
      }

      return new FolderResult("rename", store, path, renamed, null, List.of(renamed),
                              List.of());
   }

   // ------------------------------------------------------------------ move

   private FolderResult move(FolderRequest request, Principal user, Principal real, boolean store)
      throws Exception
   {
      requireOnly(request, "move", "target", "folders", "tasks");
      String target = path(request.target(), "target", true);
      List<String> folders = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for(int i = 0; request.folders() != null && i < request.folders().size(); i++) {
         String field = "folders[" + i + "]";
         String path = path(request.folders().get(i), field, false);

         if(!seen.add(path)) {
            throw new IllegalArgumentException("'" + field + "': \"" + path + "\" is listed twice.");
         }

         folders.add(path);
      }

      List<TaskRef> taskRefs = request.tasks() == null ? List.of() : request.tasks();

      if(folders.isEmpty() && taskRefs.isEmpty()) {
         throw new IllegalArgumentException(
            "move needs at least one of 'folders' (paths) and 'tasks' (names) to move.");
      }

      AssetEntry targetEntry = requireFolder(target, "target", real, "the target folder");

      if(!folderService.checkFolderPermission(target, real, ResourceAction.WRITE)) {
         throw new SecurityException(
            "'target': you may not move anything into \"" + target +
            "\" (it needs the Write right).");
      }

      List<String> moved = new ArrayList<>();

      for(int i = 0; i < folders.size(); i++) {
         String field = "folders[" + i + "]";
         String path = folders.get(i);
         requireFolder(path, field, real, "the task folder");

         if(!folderService.checkFolderPermission(path, real, ResourceAction.DELETE)) {
            throw new SecurityException(
               "'" + field + "': you may not move the task folder \"" + path +
               "\" (it needs the Delete right).");
         }

         if(Tool.isSameOrDescendantPath(path, target)) {
            throw new IllegalArgumentException(
               "'target' \"" + target + "\" is the task folder \"" + path + "\" itself or inside " +
               "it ('" + field + "'): a folder cannot be moved into itself.");
         }

         if(parentOf(path).equals(target)) {
            throw new IllegalArgumentException(
               "'" + field + "': \"" + path + "\" is already in \"" + target + "\".");
         }

         moved.add("/".equals(target) ? leafOf(path) : target + "/" + leafOf(path));
      }

      if(!folders.isEmpty() && folderService.checkDuplicateFolderPath(
         folders.toArray(new String[0]), targetEntry))
      {
         throw new IllegalArgumentException(
            "'folders': a task folder of the same name is already in \"" + target +
            "\", or two of the folders have the same name.");
      }

      List<ScheduleTaskModel> models = new ArrayList<>();
      List<String> names = new ArrayList<>();
      Set<String> ids = new HashSet<>();

      for(int i = 0; i < taskRefs.size(); i++) {
         String field = "tasks[" + i + "]";
         TaskRef ref = taskRefs.get(i);

         if(ref == null || ref.name() == null || ref.name().isBlank()) {
            throw new IllegalArgumentException("'" + field + "' needs the task's 'name'.");
         }

         ScheduleTask task;

         try {
            task = schedules.requireVisibleTask(ref.name(), ref.owner(), user, real);
         }
         catch(IllegalArgumentException e) {
            throw new IllegalArgumentException("'" + field + "': " + e.getMessage(), e);
         }

         if(!ids.add(task.getTaskId())) {
            throw new IllegalArgumentException(
               "'" + field + "': the task \"" + ref.name().trim() + "\" is listed twice.");
         }

         ScheduleTaskModel model = scheduleService.createTaskModel(
            task, scheduleService.getActivity(task.getTaskId()), real, Catalog.getCatalog(real));

         if(folderService.getMovableTask(model) == null) {
            throw new IllegalArgumentException(
               "'" + field + "': the task \"" + ref.name().trim() + "\" is a data cycle, " +
               "internal or fixed task and cannot be moved.");
         }

         if(Tool.equals(ScheduleTaskFolderService.getTaskFolderPath(task), target)) {
            throw new IllegalArgumentException(
               "'" + field + "': the task \"" + ref.name().trim() + "\" is already in \"" +
               target + "\".");
         }

         try {
            folderService.checkMoveTaskPermission(new ScheduleTaskModel[]{ model }, real,
                                                  scheduleService);
         }
         catch(MessageException e) {
            throw new MessageException("'" + field + "': " + e.getMessage());
         }

         models.add(model);
         names.add(label(task, WizDashboardAccess.caller(user)));
      }

      if(store) {
         folderService.moveScheduleItems(
            models.isEmpty() ? null : models.toArray(new ScheduleTaskModel[0]),
            folders.toArray(new String[0]), targetEntry, real);
      }

      return new FolderResult("move", store, null, null, target, moved, names);
   }

   // ---------------------------------------------------------------- delete

   private FolderResult delete(FolderRequest request, Principal user, Principal real,
                               boolean store)
      throws Exception
   {
      requireOnly(request, "delete", "folders");
      List<String> folders = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for(int i = 0; request.folders() != null && i < request.folders().size(); i++) {
         String field = "folders[" + i + "]";
         String path = path(request.folders().get(i), field, false);

         if(!seen.add(path)) {
            throw new IllegalArgumentException("'" + field + "': \"" + path + "\" is listed twice.");
         }

         folders.add(path);
      }

      if(folders.isEmpty()) {
         throw new IllegalArgumentException("delete needs 'folders': the paths to delete.");
      }

      IdentityID caller = WizDashboardAccess.caller(user);
      // the portal resolves the tasks it removes in the caller's organization
      String orgId = OrganizationManager.getInstance().getCurrentOrgID(real);
      Map<String, ScheduleTask> deleting = new LinkedHashMap<>();
      Set<String> removedFolders = new LinkedHashSet<>();

      for(int i = 0; i < folders.size(); i++) {
         String field = "folders[" + i + "]";
         String path = folders.get(i);
         requireFolder(path, field, real, "the task folder");

         if(!folderService.checkFolderPermission(path, real, ResourceAction.DELETE)) {
            throw new SecurityException(
               "'" + field + "': you may not delete the task folder \"" + path +
               "\" (it needs the Delete right).");
         }

         collect(path, field, real, caller, orgId, removedFolders, deleting);
      }

      requireNothingWaitedOn(deleting, caller, orgId);

      if(store && !folders.isEmpty()) {
         TaskListModel.Builder model = TaskListModel.builder();
         folders.forEach(model::addTaskNames);
         scheduleService.removeScheduleFolders(model.build(), real);
      }

      List<String> names = new ArrayList<>();
      deleting.values().forEach(t -> names.add(label(t, caller)));

      return new FolderResult("delete", store, null, null, null, new ArrayList<>(removedFolders),
                              names);
   }

   /**
    * Adds the folder, its subfolders and its tasks to what a delete removes, refusing a task or a
    * subfolder the caller may not remove.
    */
   private void collect(String path, String field, Principal real, IdentityID caller,
                        String orgId, Set<String> removedFolders,
                        Map<String, ScheduleTask> deleting)
      throws Exception
   {
      if(!removedFolders.add(path)) {
         return;
      }

      AssetFolder folder = folderService.getTaskFolder(folderService.getFolderEntry(path)
                                                          .toIdentifier());

      if(folder == null) {
         return;
      }

      for(AssetEntry entry : folder.getEntries()) {
         if(entry.isScheduleTaskFolder()) {
            if(!folderService.checkFolderPermission(entry.getPath(), real,
                                                    ResourceAction.DELETE))
            {
               throw new SecurityException(
                  "'" + field + "': the task folder \"" + path + "\" holds the task folder \"" +
                  entry.getPath() + "\", which you may not delete.");
            }

            collect(entry.getPath(), field, real, caller, orgId, removedFolders, deleting);
            continue;
         }

         // a folder entry can outlive its task; the portal skips it too
         ScheduleTask task = scheduleManager.getScheduleTask(entry.getName(), orgId);

         if(task == null) {
            continue;
         }

         requireRemovable(task, path, field, real, caller);
         deleting.put(task.getTaskId(), task);
      }
   }

   private void requireRemovable(ScheduleTask task, String folder, String field, Principal real,
                                 IdentityID caller)
      throws Exception
   {
      String what = "'" + field + "': the task folder \"" + folder + "\" holds the task \"" +
         label(task, caller) + "\"";
      ScheduleTaskModel model = scheduleService.createTaskModel(
         task, scheduleService.getActivity(task.getTaskId()), real, Catalog.getCatalog(real));

      if(!scheduleService.isPortalVisible(model, real)) {
         throw new IllegalArgumentException(
            "'" + field + "': the task folder \"" + folder + "\" holds a task you cannot see, " +
            "which is not removed with it.");
      }

      if(task.getOwner() == null || !ScheduleManager.hasTaskPermission(
            task.getOwner(), real, ResourceAction.DELETE) ||
         !scheduleService.canDeleteTask(task, real))
      {
         throw new SecurityException(what + ", which you may not delete.");
      }

      if(!task.isRemovable() || task.getType() == ScheduleTask.Type.CYCLE_TASK ||
         task.getType() == ScheduleTask.Type.INTERNAL_TASK ||
         ScheduleManager.isInternalTask(task.getTaskId()))
      {
         throw new IllegalArgumentException(
            what + ", a data cycle, internal or fixed task that is not removed with a folder.");
      }
   }

   /**
    * Refuses a delete while any task waits on a task in it, whether the waiting task is outside
    * the folders or goes with them: the portal's delete removes the tasks one by one and refuses
    * the first one another task still waits on, so with a chain inside the folders it would stop
    * half way, after removing the tasks it reached before that one.
    */
   private void requireNothingWaitedOn(Map<String, ScheduleTask> deleting, IdentityID caller,
                                       String orgId)
      throws Exception
   {
      for(ScheduleTask task : deleting.values()) {
         Vector<ScheduleTask> all = scheduleManager.getScheduleTasks(caller.getOrgID());

         if(all == null) {
            continue;
         }

         String dependant = scheduleManager.findDependant(all, task.getTaskId());

         if(dependant == null) {
            continue;
         }

         ScheduleTask waiting = scheduleManager.getScheduleTask(dependant, orgId);
         boolean together = deleting.containsKey(dependant);
         String who = waiting != null && (together || caller.equals(waiting.getOwner())) ?
            "the task \"" + label(waiting, caller) + "\"" : "another task";

         if(together) {
            throw new IllegalArgumentException(
               "'folders': " + who + " waits on the task \"" + label(task, caller) +
               "\", and both are in the folders to delete. The Schedule page does not remove a " +
               "task another task waits on, even when both go together: change or delete the " +
               "waiting task first.");
         }

         throw new IllegalArgumentException(
            "'folders': " + who + " waits on the task \"" + label(task, caller) +
            "\", which is in a folder to delete. Change or delete that task first.");
      }
   }

   // --------------------------------------------------------------- helpers

   /** The folder at a path the caller can read; a missing and an unreadable one agree. */
   private AssetEntry requireFolder(String path, String field, Principal real, String what)
      throws Exception
   {
      boolean root = "/".equals(path);

      if((!root && !folderService.checkFolderExists(path)) ||
         !access.hasFolderRight(real, path, ResourceAction.READ))
      {
         throw new IllegalArgumentException(
            "'" + field + "': " + what + " \"" + path + "\" does not exist, or you cannot read " +
            "it; the task folders you can see are in get_dashboard_schedule_options' 'folders'.");
      }

      return folderService.getFolderEntry(path);
   }

   private static String operation(String raw) {
      String name = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT);

      return switch(name) {
         case "create", "add", "new", "mkdir" -> "create";
         case "rename" -> "rename";
         case "move", "moveitems" -> "move";
         case "delete", "remove", "rmdir" -> "delete";
         default -> throw new IllegalArgumentException(
            "'operation' must be one of create, rename, move, delete" +
            (name.isEmpty() ? "." : ", got \"" + raw.trim() + "\"."));
      };
   }

   /** Refuses a field the operation does not use instead of ignoring it. */
   private static void requireOnly(FolderRequest request, String operation, String... allowed) {
      Set<String> ok = Set.of(allowed);
      Map<String, Object> given = new LinkedHashMap<>();
      given.put("path", request.path());
      given.put("newName", request.newName());
      given.put("target", request.target());
      given.put("folders", request.folders());
      given.put("tasks", request.tasks());

      for(Map.Entry<String, Object> e : given.entrySet()) {
         if(e.getValue() != null && !ok.contains(e.getKey())) {
            throw new IllegalArgumentException(
               "'" + e.getKey() + "' is not used by " + operation + "; it takes " +
               String.join(", ", allowed) + ".");
         }
      }
   }

   /**
    * A task folder path as the portal stores it: no leading or trailing slash, the parts
    * separated by slashes. {@code "/"} (or an empty path after trimming the slashes) is the root,
    * which is only accepted where {@code rootAllowed}.
    */
   static String path(String raw, String field, boolean rootAllowed) {
      if(raw == null || raw.isBlank()) {
         throw new IllegalArgumentException(
            "'" + field + "' is required" + (rootAllowed ? ": a folder path, \"/\" for the root." :
               ": a folder path such as \"Finance/Reports\"."));
      }

      String path = raw.trim().replace('\\', '/');

      while(path.startsWith("/")) {
         path = path.substring(1);
      }

      while(path.endsWith("/")) {
         path = path.substring(0, path.length() - 1);
      }

      if(path.isEmpty()) {
         if(rootAllowed) {
            return "/";
         }

         throw new IllegalArgumentException(
            "'" + field + "' names the root folder, which cannot be changed here.");
      }

      for(String part : path.split("/", -1)) {
         if(part.isBlank()) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + raw.trim() + "\" has an empty part.");
         }

         if(".".equals(part) || "..".equals(part)) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + raw.trim() + "\" must not contain '.' or '..' parts.");
         }

         if(part.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
               "'" + field + "' \"" + raw.trim() + "\" has a control character.");
         }
      }

      return path;
   }

   /** The new name of a folder: one part, as the portal's Edit Folder dialog takes it. */
   private static String newName(String raw) {
      if(raw == null || raw.isBlank()) {
         throw new IllegalArgumentException("'newName' is required: the folder's new name.");
      }

      String name = raw.trim();

      if(name.contains("/") || name.contains("\\")) {
         throw new IllegalArgumentException(
            "'newName' \"" + name + "\" must be a name, not a path: it cannot contain a slash.");
      }

      if(".".equals(name) || "..".equals(name) || name.chars().anyMatch(Character::isISOControl)) {
         throw new IllegalArgumentException("'newName' \"" + name + "\" is not a valid name.");
      }

      requireFolderName(name, "newName");

      return name;
   }

   /**
    * The characters the Schedule page's folder dialogs accept in a folder name: its
    * {@code FormValidators.invalidTaskName} rule (client side only, the server checks a blank name
    * and a slash). A name outside it can be stored but the page cannot make it, and a
    * {@code ^} breaks the asset identifier {@code scope^type^user^path^org} the folder is stored
    * under.
    */
   static final Pattern FOLDER_NAME = Pattern.compile(
      "^[A-Za-z?0-9$ &?#!*`;>|~={}()@+_:.,'\\-\\[\\]\\u4e00-\\u9fa5\\u00c0-\\u022a\\u00f6-\\u01fe" +
      "\\u00f8-\\u00ff]+$");

   static void requireFolderName(String name, String field) {
      if(!FOLDER_NAME.matcher(name).matches()) {
         throw new IllegalArgumentException(
            "'" + field + "': the folder name \"" + name + "\" has a character the Schedule " +
            "page does not allow in a folder name. It takes letters, digits, spaces and these " +
            "characters: $ & ? # ! * ` ; > | ~ = { } ( ) @ + _ : . , ' - [ ]");
      }
   }

   private static String parentOf(String path) {
      int index = path.lastIndexOf('/');
      return index < 0 ? "/" : path.substring(0, index);
   }

   private static String leafOf(String path) {
      return path.substring(path.lastIndexOf('/') + 1);
   }

   /** A task as the user knows it: its bare name, with its owner only when not the caller's. */
   private static String label(ScheduleTask task, IdentityID caller) {
      ScheduleTaskMetaData meta = ScheduleManager.getTaskMetaData(task.getTaskId());
      return caller.equals(task.getOwner()) || task.getOwner() == null ?
         meta.getTaskName() : meta.getTaskName() + " (" + task.getOwner().getName() + ")";
   }

   /**
    * A folder operation. {@code operation} is create, rename, move or delete. create takes
    * {@code path} (the new folder's path, its parent must exist); rename takes {@code path} and
    * {@code newName}; move takes {@code target} (a folder path, "/" for the root) and
    * {@code folders} and/or {@code tasks}; delete takes {@code folders}.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record FolderRequest(String operation, String path, String newName, String target,
                               List<String> folders, List<TaskRef> tasks)
   {
   }

   /** A task named for a move: its name and, for a task of another owner, the owner. */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record TaskRef(String name, String owner)
   {
   }

   /**
    * What an operation did, or with {@code done} false what it would do. {@code folders} are the
    * folder paths created, renamed to, moved to or deleted, {@code tasks} the tasks moved or
    * removed with the deleted folders.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record FolderResult(String operation, boolean done, String path, String newPath,
                              String target, List<String> folders, List<String> tasks)
   {
   }

   private final WizDashboardAccess access;
   private final ScheduleManager scheduleManager;
   private final ScheduleService scheduleService;
   private final ScheduleTaskFolderService folderService;
   private final WizScheduleService schedules;
}
