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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import inetsoft.report.internal.Util;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.RepletRequest;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleCondition;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ScheduleTaskMetaData;
import inetsoft.sree.schedule.ServerPathInfo;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskScope;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ScheduleActionModel;
import inetsoft.web.admin.schedule.model.ScheduleConditionModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskDialogModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskList;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.admin.schedule.model.TaskOptionsPaneModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.Vector;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * Creates, lists, updates and deletes the caller's own schedule tasks for the composer-chat
 * plugin (Redmine #82413, #82615), the non-admin counterpart of the admin plugin's schedule task
 * changesets.
 *
 * <p>Every task is built, validated and stored by the Schedule tab's own save
 * ({@link ScheduleTaskService#saveTask}, {@link ScheduleTaskService#createTask},
 * {@link ScheduleTaskService#validateTask}) in the {@link ScheduleTaskScope#OWN} scope, so the
 * same task gets the same checks and the same refusals as from the portal Schedule tab and the
 * Enterprise Manager. The dashboard schedule fields ({@link TaskRequest}) are a shorthand that is
 * turned into the Schedule tab's editor model of the task; the editor model itself can also be
 * read and saved, for anything the Schedule tab offers.</p>
 *
 * <p><b>Permissions.</b> The engine approves every check made for a wiz principal, so the
 * Schedule tab and scheduler access and the read of the dashboard are checked here, and the save
 * runs, on the real user ({@link WizDashboardAccess#realUser}): the schedule options, the task
 * permissions and the folder rights are those of the user. A task belongs to the caller by
 * construction: its owner is the caller's identity, never a request value, and a task is changed
 * or deleted only when its owner is the caller (a task shared with the caller's group is not);
 * a task of another user is reported as not found. Listing and reading show every task the
 * portal Schedule page lists for the caller ({@link ScheduleService#filterPortalVisible}),
 * including those of other owners that page shows.</p>
 */
@Service
public class WizScheduleService {
   @Autowired
   public WizScheduleService(WizDashboardAccess access, ScheduleManager scheduleManager,
                             ScheduleTaskService scheduleTaskService,
                             ScheduleService scheduleService,
                             ScheduleTaskFolderService scheduleTaskFolderService,
                             WizScheduleViews views, WizScheduleConditions conditions,
                             WizScheduleOptionsService options)
   {
      this(access, scheduleManager, scheduleTaskService, scheduleService,
           scheduleTaskFolderService, views, conditions, new Environment() {
         @Override
         public VSBookmarkInfo[] bookmarks(AssetEntry entry, IdentityID caller) {
            return VSUtil.getBookmarks(entry, caller);
         }

         @Override
         public String sender(IdentityID caller) {
            return defaultSender(caller);
         }

         @Override
         public boolean fromEmailEnabled() {
            return "true".equals(SreeEnv.getProperty("mail.from.enabled", "false"));
         }

         @Override
         public List<String> defaultSenders(IdentityID caller) {
            return List.of(Objects.toString(defaultSender(caller), ""),
                           Objects.toString(ScheduleTaskService.defaultFromEmail(caller), ""));
         }

         @Override
         public WizScheduleOptionsService.DashboardLists dashboardLists(
            AssetEntry entry, Principal user) throws Exception
         {
            return options.dashboardLists(entry, user);
         }
      });
   }

   WizScheduleService(WizDashboardAccess access, ScheduleManager scheduleManager,
                      ScheduleTaskService scheduleTaskService, ScheduleService scheduleService,
                      ScheduleTaskFolderService scheduleTaskFolderService,
                      WizScheduleViews views, WizScheduleConditions conditions,
                      Environment environment)
   {
      this.access = access;
      this.scheduleManager = scheduleManager;
      this.scheduleTaskService = scheduleTaskService;
      this.scheduleService = scheduleService;
      this.scheduleTaskFolderService = scheduleTaskFolderService;
      this.views = views;
      this.conditionSpecs = conditions;
      this.environment = environment;
   }

   /** What the Schedule tab reads from the server when it builds a new dashboard action. */
   interface Environment {
      /** The bookmarks of the dashboard the Schedule tab offers the user, Home first. */
      VSBookmarkInfo[] bookmarks(AssetEntry entry, IdentityID caller);

      /** The sender a new email action gets. */
      String sender(IdentityID caller);

      /** Whether the server lets a user type the From address of an email action. */
      boolean fromEmailEnabled();

      /** The From addresses the Schedule tab itself would give an action of {@code caller}. */
      List<String> defaultSenders(IdentityID caller);

      /**
       * The highlights and table assemblies a dashboard offers an alert and a CSV export; the
       * dashboard is opened as the principal the request came with, after the real user's READ
       * right on it was checked. Throws when it cannot be read.
       */
      default WizScheduleOptionsService.DashboardLists dashboardLists(AssetEntry entry,
                                                                      Principal user)
         throws Exception
      {
         throw new UnsupportedOperationException("The dashboard's highlights are not available.");
      }
   }

   /**
    * The sender the Schedule tab gives an action whose From field is not set: the user's own
    * address (unless {@code em.mail.defaultEmailFromSelf} is off), else the server's
    * {@code mail.from.address}.
    */
   static String defaultSender(IdentityID caller) {
      String[] emails = new String[0];

      try {
         emails = SUtil.getEmails(caller);
      }
      catch(Exception e) {
         // the server default is used
      }

      boolean useSelf = !"false".equals(SreeEnv.getProperty("em.mail.defaultEmailFromSelf"));
      String userEmail = useSelf && emails.length > 0 ? emails[0] : null;
      return userEmail != null && !userEmail.isEmpty() ?
         userEmail : SreeEnv.getProperty("mail.from.address");
   }

   /** The formats the schedule email action offers and the default among them. */
   public FormatOptions getFormatOptions(Principal user) {
      access.requireScheduleAccess(user);
      List<String> formats = scheduleTaskService.getVSMailFormatNames();
      return new FormatOptions(formats, defaultFormat(formats), FEATURES);
   }

   /**
    * The tasks the Schedule page lists for the caller: their own, those shared by the group of
    * their owner, and for an administrator the data cycle tasks, whatever their actions are.
    * Optionally only those of one dashboard, of one task folder (not its subfolders) or of one
    * owner.
    *
    * @param folder a task folder path, {@code "/"} for the root; null for every folder the caller
    *               can read.
    * @param owner  an owner's user name; null for every owner.
    */
   public List<TaskView> list(String path, String scope, String folder, String owner,
                              Principal user)
      throws Exception
   {
      access.requireScheduleAccess(user);
      Principal real = WizDashboardAccess.realUser(user);
      AssetEntry filter = path == null || path.isBlank() ?
         null : access.requireReadableDashboard(path, scope, user);
      AssetEntry parent = folder == null || folder.isBlank() ? null : requireReadableFolder(
         folder, real);
      ScheduleTaskList listed = scheduleService.filterPortalVisible(
         scheduleService.getScheduleTaskList("", "", parent, real), real);
      List<TaskView> result = new ArrayList<>();

      for(ScheduleTaskModel model : listed.tasks()) {
         ScheduleTask task = scheduleManager.getScheduleTask(taskIdOf(model));

         if(task == null || (owner != null && !owner.isBlank() && !ownedBy(task, owner))) {
            continue;
         }

         if(filter == null || targets(task, filter)) {
            result.add(views.view(task, user, false));
         }
      }

      return result;
   }

   /**
    * One task the Schedule page lists for the caller, in full.
    *
    * @param owner the owner's user name; null for the caller's own task.
    */
   public TaskView get(String name, String owner, Principal user) {
      access.requireScheduleAccess(user);
      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task = requireVisibleTask(name, owner, user, real);
      return views.view(task, user, true);
   }

   /**
    * The stored task the Schedule page would list for the caller, or the same "not found" for a
    * missing task and one the caller may not see.
    */
   ScheduleTask requireVisibleTask(String name, String owner, Principal user, Principal real)
   {
      String clean = requireName(name);
      IdentityID caller = WizDashboardAccess.caller(user);
      IdentityID ownerId = owner == null || owner.isBlank() ? caller : ownerId(owner, caller);
      ScheduleTask task = scheduleManager.getScheduleTask(
         ScheduleManager.getTaskId(ownerId.convertToKey(), clean));
      String notFound = "No schedule task named \"" + clean + "\"" +
         (ownerId.equals(caller) ? "" : " of " + ownerId.getName()) +
         " that you can see; list_dashboard_schedules returns the tasks you can see.";

      if(task == null) {
         throw new IllegalArgumentException(notFound);
      }

      try {
         ScheduleTaskModel model = scheduleService.createTaskModel(
            task, scheduleService.getActivity(task.getTaskId()), real,
            Catalog.getCatalog(real));

         if(!scheduleService.isPortalVisible(model, real) || !access.hasFolderRight(
            real, ScheduleTaskFolderService.getTaskFolderPath(task), ResourceAction.READ))
         {
            throw new IllegalArgumentException(notFound);
         }
      }
      catch(IllegalArgumentException e) {
         throw e;
      }
      catch(Exception e) {
         // not a permission answer: keep the cause for the log
         LOG.warn("Could not check whether the schedule task {} is visible to {}", clean,
                  caller.convertToKey(), e);
         throw new IllegalArgumentException(notFound, e);
      }

      return task;
   }

   /** The folder entry of a path the caller can read; a missing and an unreadable one agree. */
   private AssetEntry requireReadableFolder(String folder, Principal real) {
      String path = folder.trim().replace('\\', '/');

      while(path.length() > 1 && path.endsWith("/")) {
         path = path.substring(0, path.length() - 1);
      }

      while(path.startsWith("/") && path.length() > 1) {
         path = path.substring(1);
      }

      for(String segment : path.split("/")) {
         if("..".equals(segment)) {
            throw new IllegalArgumentException("'folder' must not contain '..' segments.");
         }
      }

      boolean root = path.isEmpty() || "/".equals(path);
      String checked = root ? "/" : path;

      // a folder that does not exist would otherwise list every task of the server
      if((!root && !scheduleTaskFolderService.checkFolderExists(checked)) ||
         !access.hasFolderRight(real, checked, ResourceAction.READ))
      {
         throw new IllegalArgumentException(
            "No task folder \"" + folder.trim() + "\" that you can read; use \"/\" for the " +
            "root, or omit 'folder' to list every folder.");
      }

      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                            checked, null);
   }

   /** The folder an update moves its task to, with the task as the move takes it. */
   private record FolderMove(AssetEntry target, ScheduleTaskModel model) {
   }

   /**
    * The move an update with a {@code folder} makes, null when the task is already there. The
    * move is the portal's: the caller needs the Write right on the folder, and the task is one the
    * portal lets the caller move (the caller's own or shared with their group, one they may delete,
    * in a folder they can read, and not a data cycle, internal or fixed task). Nothing is skipped
    * quietly as the portal does for a task it cannot move.
    */
   private FolderMove folderMove(String folder, ScheduleTask stored, Principal real)
      throws Exception
   {
      AssetEntry target = requireTaskFolder(folder, real);

      if(Tool.equals(ScheduleTaskFolderService.getTaskFolderPath(stored), target.getPath())) {
         return null;
      }

      if(!scheduleTaskFolderService.checkFolderPermission(
         target.getPath(), real, ResourceAction.WRITE))
      {
         throw new SecurityException(
            "'folder': you may not move a task into \"" + target.getPath() +
            "\" (it needs the Write right).");
      }

      ScheduleTaskModel model = scheduleService.createTaskModel(
         stored, scheduleService.getActivity(stored.getTaskId()), real, Catalog.getCatalog(real));

      if(scheduleTaskFolderService.getMovableTask(model) == null) {
         throw new IllegalArgumentException(
            "'folder': the task is a data cycle, internal or fixed task and cannot be moved.");
      }

      try {
         scheduleTaskFolderService.checkMoveTaskPermission(
            new ScheduleTaskModel[]{ model }, real, scheduleService);
      }
      catch(MessageException e) {
         throw new MessageException("'folder': " + e.getMessage());
      }

      return new FolderMove(target, model);
   }

   /**
    * The view of a dry run with the folder the request puts the task in: nothing is stored, so the
    * task the view reads is still where it was (or in no folder yet).
    */
   private TaskView inFolder(TaskView view, TaskRequest request, Principal user) {
      if(request == null || request.folder() == null) {
         return view;
      }

      return view.withFolder(
         requireTaskFolder(request.folder(), WizDashboardAccess.realUser(user)).getPath());
   }

   /**
    * The folder entry of the {@code folder} of a create or update: an existing task folder the
    * caller can read, {@code "/"} for the root. A missing and an unreadable one agree.
    */
   private AssetEntry requireTaskFolder(String folder, Principal real) {
      String path = WizScheduleFolders.path(folder, "folder", true);
      boolean root = "/".equals(path);

      if((!root && !scheduleTaskFolderService.checkFolderExists(path)) ||
         !access.hasFolderRight(real, path, ResourceAction.READ))
      {
         throw new IllegalArgumentException(
            "'folder': no task folder \"" + path + "\" that you can read; \"/\" is the root, " +
            "and get_dashboard_schedule_options lists the task folders.");
      }

      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                            path, null);
   }

   /** The id of the stored task a list entry stands for, as the portal list filter forms it. */
   private static String taskIdOf(ScheduleTaskModel model) {
      String name = model.name();
      IdentityID owner = model.owner();

      if(owner != null && !name.startsWith(owner.convertToKey() + ":")) {
         name = owner.convertToKey() + ":" + name;
      }

      return name;
   }

   /** An owner given as the user name, or as the full key with the organization. */
   private static IdentityID ownerId(String owner, IdentityID caller) {
      String trimmed = owner.trim();

      if(!trimmed.contains(IdentityID.KEY_DELIMITER)) {
         return new IdentityID(trimmed, caller.orgID);
      }

      IdentityID id = IdentityID.getIdentityIDFromKey(trimmed);

      // the Schedule page lists the caller's organization only; a key must not reach past it
      if(id == null || !Objects.equals(id.orgID, caller.orgID)) {
         throw new IllegalArgumentException(
            "'owner' \"" + trimmed + "\" belongs to another organization; give the owner's user " +
            "name, as the Owner column shows it.");
      }

      return id;
   }

   private static boolean ownedBy(ScheduleTask task, String owner) {
      IdentityID id = task.getOwner();
      String trimmed = owner.trim();

      return id != null && (id.getName().equals(trimmed) || id.convertToKey().equals(trimmed));
   }

   /** Whether any action of the task exports the dashboard. */
   private static boolean targets(ScheduleTask task, AssetEntry dashboard) {
      for(int i = 0; i < task.getActionCount(); i++) {
         if(task.getAction(i) instanceof ViewsheetAction action) {
            AssetEntry entry = AssetEntry.createAssetEntry(action.getViewsheet());

            if(entry != null && entry.getPath().equals(dashboard.getPath()) &&
               scopeName(entry).equals(scopeName(dashboard)))
            {
               return true;
            }
         }
      }

      return false;
   }

   /** Creates a task for the caller; an existing task is never overwritten. */
   public TaskView create(TaskRequest request, Principal user, String linkUri) throws Exception {
      return views.view(prepareCreate(request, user, linkUri, true), user, true);
   }

   /**
    * What {@link #create} would store, refusing what it would refuse; nothing is stored, so a
    * caller can show the user the resolved task before asking for the go-ahead.
    */
   public TaskView validateCreate(TaskRequest request, Principal user, String linkUri)
      throws Exception
   {
      return inFolder(views.view(prepareCreate(request, user, linkUri, false), user, true),
                      request, user);
   }

   /**
    * Builds the editor model of the task the request describes, a time condition and one
    * dashboard email action in the root folder, and creates it through the Schedule tab's own
    * save ({@link ScheduleTaskService#createTask}) for the caller's own tasks.
    *
    * @return the stored task, or the one that would be stored.
    */
   private ScheduleTask prepareCreate(TaskRequest request, Principal user, String linkUri,
                                      boolean store)
      throws Exception
   {
      if(request == null) {
         throw new IllegalArgumentException("The request body is required.");
      }

      request = WizScheduleTaskOptions.withAliases(request);
      access.requireScheduleAccess(user);
      IdentityID caller = WizDashboardAccess.caller(user);
      Principal real = WizDashboardAccess.realUser(user);
      boolean actionList = request.actions() != null;
      // a new task in a folder is stored there by the Schedule tab's own create, which checks
      // that the caller can read the folder
      AssetEntry parent = request.folder() == null ? null : requireTaskFolder(request.folder(), real);

      if(parent != null && "/".equals(parent.getPath())) {
         parent = null;
      }

      AssetEntry folderEntry = parent;

      if(actionList) {
         WizScheduleActions.requireNoFlat(request);
      }

      AssetEntry entry = actionList ? null :
         access.requireReadableDashboard(request.path(), request.scope(), user);
      String name = requireName(request.name());
      String taskId = ScheduleManager.getTaskId(caller.convertToKey(), name);

      if(scheduleManager.getScheduleTask(taskId) != null) {
         throw new IllegalArgumentException(
            "A schedule task named \"" + name + "\" already exists; choose another name, or " +
            "update it.");
      }

      BuiltActions builtActions = actionList ?
         buildActions(request.actions(), null, user, caller, real) : null;
      ViewsheetAction action = null;

      if(!actionList) {
         action = new ViewsheetAction();
         fillAction(action, entry, request, caller, user, true);
      }

      ScheduleTaskEditorModel base =
         scheduleTaskService.getEditorModel(scheduleTaskService.newTask(name, real), real);
      WizScheduleConditions.Built built = null;
      ScheduleCondition flat = null;
      String flatKey = null;

      if(request.conditions() != null) {
         requireNoFlatSchedule(request);
         built = conditionSpecs.build(taskId, request.conditions(), null, user);
      }
      else {
         flat = buildCondition(request);
         flatKey = WizScheduleConditions.timeKey(flat);
      }

      WizScheduleTaskOptions.Applied options = WizScheduleTaskOptions.apply(
         request.options(),
         TaskOptionsPaneModel.builder().from(base.options())
            .enabled(request.enabled() == null || request.enabled())
            .deleteIfNotScheduledToRun(false)
            .description(request.description())
            .build(),
         null, scheduleTaskService, real);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder().from(base)
         .conditions(built != null ? built.models() : List.of(
            scheduleTaskService.getConditionModel(flat, real)))
         .actions(actionList ? builtActions.models() :
                     List.of(requireActionModel(action, real)))
         .options(options.model())
         .build();
      List<String> dashboard = actionList ? builtActions.paths() : List.of(entry.getPath());
      ScheduleTask candidate = WizScheduleTaskOptions.guarded(options, dashboard, () -> refused(
         () -> scheduleTaskService.createTask(
            model, folderEntry, linkUri, real, ScheduleTaskScope.OWN, false)));
      requireUsable(candidate, actionList ? -1 : 0);
      WizScheduleTaskOptions.requireApplied(options, candidate);
      WizScheduleTaskOptions.requireStorable(options, scheduleManager, candidate, real, dashboard);

      if(actionList) {
         WizScheduleActions.requireKept(builtActions.asked(), candidate);
      }

      if(built != null) {
         WizScheduleConditions.requireUnchanged(built.asked(), candidate);
      }
      else {
         WizScheduleConditions.requireScheduleUnchanged(flatKey, candidate, 0);
      }

      return store ? WizScheduleTaskOptions.guarded(options, dashboard, () -> refused(
         () -> scheduleTaskService.createTask(
            model, folderEntry, linkUri, real, ScheduleTaskScope.OWN, true))) : candidate;
   }

   /**
    * Changes one of the caller's own tasks. Only the fields the request carries change. The
    * schedule changes when {@code frequency} is given (it then replaces the task's time
    * condition), or when only some of its fields are given ({@code time}, {@code runAt},
    * {@code weekdays}, {@code dayOfMonth}, {@code interval}, {@code weekdayOnly},
    * {@code timeZone}): those fields change in the stored schedule and the others stay. The
    * email action, the task's first dashboard action, changes when any of its fields is; a task
    * without one gets one when {@code path} is given. The other conditions and actions of the
    * task are kept.
    */
   public TaskView update(String name, TaskRequest request, Principal user, String linkUri)
      throws Exception
   {
      return update(name, null, request, user, linkUri);
   }

   /**
    * {@link #update(String, TaskRequest, Principal, String)} for the task of {@code owner}
    * (Bug #83320): a task shared with the caller's group that the Schedule page lets the caller
    * change. A null or blank owner, or the caller, is the caller's own task.
    */
   public TaskView update(String name, String owner, TaskRequest request, Principal user,
                          String linkUri)
      throws Exception
   {
      return views.view(prepareUpdate(name, owner, request, user, linkUri, true), user, true);
   }

   /**
    * What {@link #update} would store, refusing what it would refuse; nothing is stored and the
    * stored task is only read.
    */
   public TaskView validateUpdate(String name, TaskRequest request, Principal user,
                                  String linkUri)
      throws Exception
   {
      return validateUpdate(name, null, request, user, linkUri);
   }

   /** {@link #validateUpdate(String, TaskRequest, Principal, String)} for the task of an owner. */
   public TaskView validateUpdate(String name, String owner, TaskRequest request, Principal user,
                                  String linkUri)
      throws Exception
   {
      return inFolder(
         views.view(prepareUpdate(name, owner, request, user, linkUri, false), user, true),
         request, user);
   }

   /**
    * Applies the request to the editor model of the stored task, as the Schedule tab's editor
    * would, and saves it through the tab's own save ({@link ScheduleTaskService#saveTask}) for the
    * caller's own tasks.
    *
    * @return the stored task, or the one that would be stored.
    */
   private ScheduleTask prepareUpdate(String name, String owner, TaskRequest request,
                                      Principal user, String linkUri, boolean store)
      throws Exception
   {
      if(request == null) {
         throw new IllegalArgumentException("The request body is required.");
      }

      request = WizScheduleTaskOptions.withAliases(request);
      access.requireScheduleAccess(user);
      ScheduleTask stored = requireWritableTask(name, owner, user);
      ScheduleTaskScope scope = scopeOf(stored, user);
      IdentityID caller = WizDashboardAccess.caller(user);
      Principal real = WizDashboardAccess.realUser(user);
      // the move is checked with the rest, before anything is saved
      FolderMove folderMove = request.folder() == null ?
         null : folderMove(request.folder(), stored, real);
      ScheduleTaskEditorModel base = scheduleTaskService.getEditorModel(stored, real);
      List<ScheduleConditionModel> conditions = new ArrayList<>(base.conditions());
      List<ScheduleActionModel> actions = new ArrayList<>(base.actions());
      ScheduleCondition rebuilt = null;
      WizScheduleConditions.Built built = null;

      if(request.conditions() != null) {
         requireNoFlatSchedule(request);
         built = conditionSpecs.build(stored.getTaskId(), request.conditions(), stored, user);
         conditions = new ArrayList<>(built.models());
      }
      else if(request.frequency() != null && !request.frequency().isBlank()) {
         rebuilt = buildCondition(request);
      }
      else if(hasScheduleField(request)) {
         // a stored day the Schedule page does not offer survives an update that does not
         // name a day
         rebuilt = buildCondition(withStoredSchedule(name, stored, request),
                                  request.dayOfMonth() != null);
      }

      int rebuiltAt = -1;
      String rebuiltKey = null;

      if(rebuilt != null) {
         rebuiltKey = WizScheduleConditions.timeKey(rebuilt);
         rebuiltAt = replaceTimeCondition(conditions, stored, name,
                                          scheduleTaskService.getConditionModel(rebuilt, real));
      }

      int filled = -1;
      int dashboard = dashboardActionIndex(stored);
      AssetEntry entry = null;
      boolean actionList = request.actions() != null;
      BuiltActions builtActions = null;

      if(actionList) {
         WizScheduleActions.requireNoFlat(request);
         builtActions = buildActions(request.actions(), stored, user, caller, real);
         actions = new ArrayList<>(builtActions.models());
      }
      else if(request.path() != null && !request.path().isBlank()) {
         entry = access.requireReadableDashboard(request.path(), request.scope(), user);
      }
      else if(dashboard >= 0) {
         // the dashboard of the task must still be one the caller can read
         AssetEntry current = AssetEntry.createAssetEntry(
            ((ViewsheetAction) stored.getAction(dashboard)).getViewsheet());
         entry = access.requireReadableDashboard(current.getPath(), scopeName(current), user);
      }

      if(!actionList && touchesAction(request)) {
         if(dashboard >= 0) {
            ViewsheetAction action = (ViewsheetAction) ((ViewsheetAction) stored.getAction(dashboard)).clone();
            fillAction(action, entry, request, caller, user, false);
            filled = positionOf(actions, dashboard);
            ScheduleActionModel model = ScheduleTaskService.withOriginalIndex(
               requireActionModel(action, real), dashboard);

            if(filled < 0) {
               actions.add(model);
               filled = actions.size() - 1;
            }
            else {
               actions.set(filled, model);
            }
         }
         else if(entry != null) {
            ViewsheetAction action = new ViewsheetAction();
            fillAction(action, entry, request, caller, user, true);
            actions.add(requireActionModel(action, real));
            filled = actions.size() - 1;
         }
         else {
            throw new IllegalArgumentException(
               "The schedule task \"" + requireName(name) + "\" has no dashboard action; give " +
               "'path' to add one.");
         }
      }

      TaskOptionsPaneModel.Builder options = TaskOptionsPaneModel.builder().from(base.options());

      if(request.description() != null) {
         options.description(request.description());
      }

      if(request.enabled() != null) {
         options.enabled(request.enabled());
      }

      WizScheduleTaskOptions.Applied applied = WizScheduleTaskOptions.apply(
         request.options(), options.build(), stored, scheduleTaskService, real);
      ScheduleTaskEditorModel model = keepOwner(ScheduleTaskEditorModel.builder().from(base)
         .conditions(conditions)
         .actions(actions)
         .options(applied.model())
         .build(), stored, scope);
      List<String> dashboardPath = actionList ? builtActions.paths() :
         entry == null ? List.of() : List.of(entry.getPath());
      ScheduleTask candidate = WizScheduleTaskOptions.guarded(applied, dashboardPath, () -> refused(
         () -> scheduleTaskService.validateTask(model, linkUri, real, false, scope)));
      requireUsable(candidate, filled);
      WizScheduleTaskOptions.requireApplied(applied, candidate);
      WizScheduleTaskOptions.requireStorable(applied, scheduleManager, candidate, real,
                                             dashboardPath);

      if(actionList) {
         WizScheduleActions.requireKept(builtActions.asked(), candidate);
      }

      if(built != null) {
         WizScheduleConditions.requireUnchanged(built.asked(), candidate);
      }
      else if(rebuilt != null) {
         WizScheduleConditions.requireScheduleUnchanged(rebuiltKey, candidate, rebuiltAt);
      }

      if(!store) {
         return candidate;
      }

      ScheduleTaskDialogModel saved = WizScheduleTaskOptions.guarded(applied, dashboardPath, () -> refused(
         () -> scheduleTaskService.saveTask(model, linkUri, real, false, scope)));

      if(folderMove != null) {
         scheduleTaskFolderService.moveScheduleItems(
            new ScheduleTaskModel[]{ folderMove.model() }, new String[0], folderMove.target(),
            real);
      }

      ScheduleTask result = saved == null ? null : scheduleManager.getScheduleTask(saved.name());
      return result != null ? result : candidate;
   }

   /**
    * The editor model the Schedule tab works on for one of the caller's own tasks: every
    * condition, action and option of the task, in the Schedule tab's own vocabulary.
    */
   public ScheduleTaskEditorModel getEditorModel(String name, Principal user) throws Exception {
      return getEditorModel(name, null, user);
   }

   /**
    * {@link #getEditorModel(String, Principal)} for the task of {@code owner} (Bug #83320): a task
    * shared with the caller's group that the Schedule page lets the caller change.
    */
   public ScheduleTaskEditorModel getEditorModel(String name, String owner, Principal user)
      throws Exception
   {
      access.requireScheduleAccess(user);
      ScheduleTask stored = requireWritableTask(name, owner, user);
      return scheduleTaskService.getEditorModel(stored, WizDashboardAccess.realUser(user));
   }

   /**
    * Saves the Schedule tab's editor model for one of the caller's own tasks, or creates a new
    * task from it, through the tab's own save: anything the Schedule tab lets the user set.
    *
    * @param name   the task, null to create one.
    * @param folder the task folder of a new task, null or "/" for the root folder.
    * @param store  false to only build the task that would be stored.
    */
   public TaskView saveEditorModel(String name, String folder, ScheduleTaskEditorModel model,
                                   boolean store, Principal user, String linkUri)
      throws Exception
   {
      return saveEditorModel(name, null, folder, model, store, user, linkUri);
   }

   /**
    * {@link #saveEditorModel(String, String, ScheduleTaskEditorModel, boolean, Principal, String)}
    * over the task of {@code owner} (Bug #83320). A task of another owner keeps its owner: the
    * model's {@code options.owner} must be empty or that owner.
    */
   public TaskView saveEditorModel(String name, String owner, String folder,
                                   ScheduleTaskEditorModel model, boolean store, Principal user,
                                   String linkUri)
      throws Exception
   {
      if(model == null) {
         throw new IllegalArgumentException("The request body is required.");
      }

      access.requireScheduleAccess(user);
      // Bug #83648: before the build, which cannot read a null number back and drops the action
      WizScheduleEditorOptions.requireNumericParameters(model.actions());
      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task;
      List<String> warnings;
      // the folder a create dry run shows: the unstored task has no path to read it from
      String previewFolder = null;

      if(name == null) {
         AssetEntry parent = folder == null || folder.isBlank() ? null :
            requireReadableFolder(folder, real);

         if(parent != null && "/".equals(parent.getPath())) {
            parent = null;
         }

         AssetEntry folderEntry = parent;
         previewFolder = store ? null : folderEntry == null ? "/" : folderEntry.getPath();
         requireExpandKept(model, null, real);
         // Bug #83140: the save's sanitizer drops the parts a user without the matching schedule
         // option may not set, so the task is built without storing, compared with the request,
         // and only then stored
         ScheduleTask built = refused(() -> scheduleTaskService.createTask(
            model, folderEntry, linkUri, real, ScheduleTaskScope.OWN, false));
         requireOptionsKept(model, built, null, real);
         warnings = WizScheduleEditorOptions.requireBookmarksKept(model.actions(), built, null);
         task = !store ? built : refused(() -> scheduleTaskService.createTask(
            model, folderEntry, linkUri, real, ScheduleTaskScope.OWN, true));
      }
      else {
         ScheduleTask stored = requireWritableTask(name, owner, user);
         ScheduleTaskScope scope = scopeOf(stored, user);
         ScheduleTaskEditorModel bound = keepOwner(ScheduleTaskEditorModel.builder().from(model)
            .oldTaskName(stored.getTaskId())
            .orgId(null)
            .build(), stored, scope);

         requireExpandKept(model, stored, real);
         ScheduleTask built = refused(() -> scheduleTaskService.validateTask(
            bound, linkUri, real, false, scope));
         requireOptionsKept(model, built, stored, real);
         warnings = WizScheduleEditorOptions.requireBookmarksKept(model.actions(), built, stored);

         if(store) {
            ScheduleTaskDialogModel saved = refused(() -> scheduleTaskService.saveTask(
               bound, linkUri, real, false, scope));
            task = scheduleManager.getScheduleTask(saved.name());
         }
         else {
            task = built;
         }
      }

      TaskView view = views.view(task, user, false);
      return (previewFolder == null ? view : view.withFolder(previewFolder))
         .withWarnings(warnings);
   }

   /**
    * Refuses a layout other than the match layout from a user without the Expand Components
    * action, naming the field, before the save's build throws its bare text (Bug #83503). It must
    * run before the build: the build is what throws.
    */
   private void requireExpandKept(ScheduleTaskEditorModel asked, ScheduleTask stored,
                                  Principal real)
      throws Exception
   {
      WizScheduleEditorOptions.requireExpandKept(
         asked.actions(), storedActions(stored, real), scheduleTaskService.getActionFeatures(real));
   }

   /** Reads the actions of the stored task in the order of the editor model, null on a create. */
   private WizScheduleEditorOptions.StoredActions storedActions(ScheduleTask stored,
                                                                 Principal real)
   {
      return stored == null ? null :
         () -> scheduleTaskService.getEditorModel(stored, real).actions();
   }

   /**
    * Refuses a request that uses a schedule option the user lacks, naming the field, instead of
    * letting the save's sanitizer drop it (Bug #83140).
    */
   private void requireOptionsKept(ScheduleTaskEditorModel asked, ScheduleTask built,
                                   ScheduleTask stored, Principal real)
      throws Exception
   {
      // the From address and the secrets store are server settings, not user options, so they
      // are checked first and are not skipped when the user holds every option
      IdentityID owner = WizDashboardAccess.caller(real);
      WizScheduleEditorOptions.StoredActions storedActions = storedActions(stored, real);
      WizScheduleEditorOptions.requireFromKept(
         asked.actions(), storedActions,
         environment.fromEmailEnabled(), () -> environment.defaultSenders(owner));
      // Bug #83331: a secret id needs a secrets store, which a server with local secrets lacks
      WizScheduleEditorOptions.requireSecretsKept(
         asked.actions(), storedActions, Tool.isCloudSecrets());
      ScheduleTaskService.ActionFeatures features = scheduleTaskService.getActionFeatures(real);

      // Bug #83523: a user without Save to Disk keeps the option's refusal below
      if(features.saveToDisk()) {
         WizScheduleEditorOptions.requireLocationKept(
            asked.actions(), storedActions, () -> scheduleTaskService.getServerLocations(real));
      }

      boolean startTime = scheduleTaskService.isStartTimeEnabled(real);

      if(startTime && features.notificationEmail() && features.saveToDisk() &&
         features.emailDelivery())
      {
         return;
      }

      WizScheduleEditorOptions.requireKept(
         asked, scheduleTaskService.getEditorModel(built, real), features, startTime);
   }

   /**
    * Runs a call into the Schedule tab's shared save. The save refuses a missing or unknown task
    * name with a plain {@code Exception} that carries the tab's message; that becomes an
    * {@code IllegalArgumentException}, which the wiz advice answers as a 400 with the message,
    * instead of the catch-all's "server bug". Typed exceptions pass through unchanged.
    */
   static <T> T refused(SaveCall<T> call) throws Exception {
      try {
         return call.call();
      }
      catch(Exception e) {
         if(e.getClass() == Exception.class && e.getMessage() != null &&
            !e.getMessage().isBlank())
         {
            throw new IllegalArgumentException(e.getMessage(), e);
         }

         throw e;
      }
   }

   @FunctionalInterface
   interface SaveCall<T> {
      T call() throws Exception;
   }

   /**
    * The tasks a delete of several tasks would remove, refusing what it would refuse for any one
    * of them (naming it); nothing is removed. The tasks are the caller's own, or tasks of another
    * owner that the Schedule page lets the caller remove (Bug #83320), each once. A task that waits
    * on another one of them does not stop that one.
    */
   public List<TaskView> validateDeleteTasks(List<String> names, Principal user) throws Exception {
      return validateDeleteTasks(names, null, user);
   }

   /** {@link #validateDeleteTasks(List, Principal)} with an owner for any of the tasks. */
   public List<TaskView> validateDeleteTasks(List<String> names, List<TaskRef> tasks,
                                             Principal user)
      throws Exception
   {
      List<TaskView> views = new ArrayList<>();

      for(ScheduleTask task : requireDeletableBatch(refs(names, tasks), user, false)) {
         views.add(this.views.view(task, user, false));
      }

      return views;
   }

   /**
    * Deletes several tasks, all or none: every one is checked before any is removed. The tasks
    * that wait on another one of them are removed first.
    *
    * @return the names of the removed tasks, in the order they were given.
    */
   public List<String> deleteTasks(List<String> names, Principal user) throws Exception {
      return deleteTasks(names, null, user);
   }

   /** {@link #deleteTasks(List, Principal)} with an owner for any of the tasks. */
   public List<String> deleteTasks(List<String> names, List<TaskRef> refs, Principal user)
      throws Exception
   {
      List<ScheduleTask> tasks = requireDeletableBatch(refs(names, refs), user, true);
      List<ScheduleTask> pending = new ArrayList<>(tasks);

      while(!pending.isEmpty()) {
         ScheduleTask next = null;

         for(ScheduleTask candidate : pending) {
            if(pending.stream().noneMatch(other -> other != candidate && waitsOn(other, candidate))) {
               next = candidate;
               break;
            }
         }

         // a task cannot wait on itself, so some task is always free
         ScheduleTask removing = next == null ? pending.get(0) : next;
         pending.remove(removing);
         removeAudited(removing, user);
      }

      return tasks.stream().map(ScheduleTask::getName).toList();
   }

   /** The tasks of a batch request: the {@code names} (the caller's own) and the owned ones. */
   private static List<TaskRef> refs(List<String> names, List<TaskRef> tasks) {
      if(names != null && !names.isEmpty() && tasks != null && !tasks.isEmpty()) {
         throw new IllegalArgumentException(
            "Give either 'names' (your own tasks) or 'tasks' ({name, owner} per task), not both.");
      }

      if(tasks != null && !tasks.isEmpty()) {
         return tasks;
      }

      return names == null ? null :
         names.stream().map(n -> new TaskRef(n, null)).toList();
   }

   /** A task named for a delete: its name and, for a task of another owner, the owner. */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record TaskRef(String name, String owner) {
   }

   private static boolean waitsOn(ScheduleTask waiting, ScheduleTask awaited) {
      java.util.Enumeration<String> dependency = waiting.getDependency();

      while(dependency.hasMoreElements()) {
         if(awaited.getTaskId().equals(dependency.nextElement())) {
            return true;
         }
      }

      return false;
   }

   private List<ScheduleTask> requireDeletableBatch(List<TaskRef> refs, Principal user,
                                                    boolean audit)
      throws Exception
   {
      access.requireScheduleAccess(user);

      if(refs == null || refs.isEmpty()) {
         throw new IllegalArgumentException("'names' needs at least one task name.");
      }

      IdentityID caller = WizDashboardAccess.caller(user);
      Set<String> ids = new java.util.LinkedHashSet<>();

      for(int i = 0; i < refs.size(); i++) {
         TaskRef ref = refs.get(i);
         String clean = requireName(ref == null ? null : ref.name());
         IdentityID owner = ref.owner() == null || ref.owner().isBlank() ? caller :
            ownerId(ref.owner(), caller);

         if(!ids.add(ScheduleManager.getTaskId(owner.convertToKey(), clean))) {
            throw new IllegalArgumentException(
               "'names[" + i + "]': the task \"" + clean + "\" is listed twice.");
         }
      }

      List<ScheduleTask> tasks = new ArrayList<>();

      for(TaskRef ref : refs) {
         tasks.add(requireDeletable(ref.name(), ref.owner(), user, ids, audit));
      }

      return tasks;
   }

   /** Deletes one of the caller's own tasks, unless another task waits on it. */
   public void delete(String name, Principal user) throws Exception {
      delete(name, null, user);
   }

   /** {@link #delete(String, Principal)} for the task of {@code owner} (Bug #83320). */
   public void delete(String name, String owner, Principal user) throws Exception {
      ScheduleTask task = requireDeletable(name, owner, user, Set.of(), true);
      // the manager repeats the dependency check as a backstop, but its refusal is an untyped
      // exception that the wiz error handler would report as a server bug
      removeAudited(task, user);
   }

   /**
    * Removes a task and writes the same Modification History record as the Schedule page, which
    * the manager does not write.
    */
   private void removeAudited(ScheduleTask task, Principal user) throws Exception {
      ScheduleService.auditTaskDelete(
         task.getTaskId(), user,
         () -> scheduleManager.removeScheduleTask(task.getTaskId(), user, true));
   }

   /**
    * The task {@link #delete} would remove, refusing what it would refuse (including a task
    * another task waits on); nothing is removed, so a caller can show the user the outcome before
    * asking for the go-ahead.
    */
   public TaskView validateDelete(String name, Principal user) throws Exception {
      return validateDelete(name, null, user);
   }

   /** {@link #validateDelete(String, Principal)} for the task of {@code owner} (Bug #83320). */
   public TaskView validateDelete(String name, String owner, Principal user) throws Exception {
      ScheduleTask task = requireDeletable(name, owner, user, Set.of(), false);
      return views.view(task, user, false);
   }

   /**
    * The task "Run Now" would start, refusing what "Run Now" refuses (a task the caller cannot
    * see, no read right on the task's owner, a scheduler that is not started, a disabled task),
    * with the portal's own text; nothing is started, so a caller can show the user what the run
    * would do (the task's actions) before asking for the go-ahead. A refusal because the
    * scheduler is not started or the task is disabled is audited as the Schedule page audits it:
    * the caller cannot reach {@link #run} after this refusal, so this is the only record of the
    * attempt. A dry run that succeeds, or a refusal for a task that does not resolve or that the
    * caller may not read, writes none.
    *
    * @param owner the owner's user name; null for the caller's own task.
    */
   public TaskView validateRun(String name, String owner, Principal user) throws Exception {
      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task = requireRunTarget(name, owner, user, real);
      portal(() -> scheduleService.checkRunNow(Tool.byteEncode(task.getTaskId()), real, true));
      return views.view(task, user, false);
   }

   /**
    * Asks the Scheduler to run a task now, as the Schedule page's "Run Now" does. The run is
    * asynchronous: the answer is the task as it is a moment after the request (its status shows
    * whether it has started and, later, how it ended), not the outcome.
    *
    * @param owner the owner's user name; null for the caller's own task.
    */
   public RunResult run(String name, String owner, Principal user) throws Exception {
      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task = requireRunTarget(name, owner, user, real);
      String taskId = task.getTaskId();
      // the portal service resolves the task in the caller's organization, checks the read right on
      // the task's owner, the scheduler and the task being enabled, and audits the run
      portal(() -> scheduleService.runScheduledTask(Tool.byteEncode(taskId), real));
      return new RunResult("run", true, views.view(reread(task), user, false));
   }

   /**
    * Asks the Scheduler to cancel the task's current run, as the Schedule page's "Stop Now" does.
    * A task that is not running is left as it is: the portal does not check, and neither does this.
    *
    * @param owner the owner's user name; null for the caller's own task.
    */
   public RunResult stop(String name, String owner, Principal user) throws Exception {
      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task = requireRunTarget(name, owner, user, real);
      String taskId = task.getTaskId();
      portal(() -> scheduleService.stopScheduledTask(Tool.byteEncode(taskId), real));
      return new RunResult("stop", true, views.view(reread(task), user, false));
   }

   /**
    * The task the caller may run or stop: the Schedule tab and scheduler access are held and the
    * task is one the Schedule page lists for the caller (a task of another user that page does
    * not list is reported as not found, like a missing one).
    */
   private ScheduleTask requireRunTarget(String name, String owner, Principal user,
                                         Principal real)
   {
      access.requireScheduleAccess(user);
      return requireVisibleTask(name, owner, user, real);
   }

   /** The task as the manager holds it now, or the one given when it is gone. */
   private ScheduleTask reread(ScheduleTask task) {
      ScheduleTask current = scheduleManager.getScheduleTask(task.getTaskId());
      return current == null ? task : current;
   }

   /**
    * Calls a portal service method that reports its refusals as plain exceptions: the portal's own
    * message and security refusals keep their type, anything else is a refusal of the request (400)
    * that carries the portal's text, not a server fault.
    */
   private static void portal(PortalCall call) throws Exception {
      try {
         call.run();
      }
      catch(RuntimeException | inetsoft.sree.security.SecurityException e) {
         // the controller answers a security refusal with 403 and cuts the caller's principal out
         // of the portal's text itself (WizScheduleController.forbiddenMessage), so the text goes
         // through as it is
         throw e;
      }
      catch(Exception e) {
         throw new IllegalArgumentException(e.getMessage(), e);
      }
   }

   @FunctionalInterface
   private interface PortalCall {
      void run() throws Exception;
   }

   /**
    * The answer to a run or stop request: the Scheduler was asked, and the task as it is a moment
    * later.
    *
    * @param action    {@code run} or {@code stop}.
    * @param requested always true: a refused request is an error, never this answer.
    */
   public record RunResult(String action, boolean requested, TaskView task) {
   }

   /**
    * The one check shared by {@link #delete} and {@link #validateDelete}: the task is the
    * caller's own or one the caller may change (see {@link #requireWritableTask}), the Schedule
    * tab would let them remove it, and no other task is set to run after it or to run it. A task
    * deleted together with the tasks in {@code together} (their ids) does not stop a task that
    * waits on it and is deleted too. With {@code audit} a refusal because another task waits on
    * the task is recorded as a failed delete.
    */
   private ScheduleTask requireDeletable(String name, String owner, Principal user,
                                         Set<String> together, boolean audit)
      throws Exception
   {
      access.requireScheduleAccess(user);
      ScheduleTask task = requireWritableTask(name, owner, user);

      if(!scheduleTaskService.canDeleteTask(task, WizDashboardAccess.realUser(user))) {
         throw new SecurityException(
            "You do not have permission to remove the schedule task \"" + requireName(name) +
            "\".");
      }

      // findDependant removes the task itself from the list it is given, so it gets a copy; the
      // list is the one the manager's own check reads, so a task the caller cannot see is not found
      Vector<ScheduleTask> all = new Vector<>(scheduleManager.getScheduleTasks(user));
      String dependant;

      while((dependant = scheduleManager.findDependant(all, task.getTaskId())) != null) {
         if(!together.contains(dependant)) {
            String refusal = Catalog.getCatalog().getString(
               "em.schedule.task.removeDependencyOn", requireName(name),
               taskLabel(dependant, task));

            // the Schedule page records a delete that a dependency blocks; a validation that
            // removes nothing does not
            if(audit) {
               ScheduleService.auditTaskDeleteRefused(task.getTaskId(), user, refusal);
            }

            throw new IllegalArgumentException(refusal);
         }

         final String waiting = dependant;
         all.removeIf(t -> waiting.equals(t.getTaskId()));
      }

      return task;
   }

   /** A task as the user knows it: its bare name, with its owner only when not the caller's. */
   private static String taskLabel(String taskId, ScheduleTask caller) {
      ScheduleTaskMetaData meta = ScheduleManager.getTaskMetaData(taskId);
      String own = ScheduleManager.getTaskMetaData(caller.getTaskId()).getTaskOwnerId();
      return Objects.equals(own, meta.getTaskOwnerId()) ?
         meta.getTaskName() : SUtil.getTaskNameWithoutOrg(taskId);
   }

   private ScheduleTask requireOwnTask(String name, Principal user) {
      String clean = requireName(name);
      IdentityID caller = WizDashboardAccess.caller(user);
      // the id always starts with the caller's key, so a name cannot address another user's task
      ScheduleTask task = scheduleManager.getScheduleTask(
         ScheduleManager.getTaskId(caller.convertToKey(), clean));

      // a missing task and one of another user are not told apart
      if(task == null || !caller.equals(task.getOwner())) {
         throw new IllegalArgumentException(
            "No schedule task named \"" + clean + "\" of yours; list_dashboard_schedules " +
            "returns your tasks. A task shared with you by its owner's group is addressed with " +
            "its 'owner'.");
      }

      return task;
   }

   /**
    * The task the caller may read for change, update or delete (Bug #83320). Without an owner, or
    * with the caller as owner, it is the caller's own task. A task of another owner must be one the
    * Schedule page lists for the caller ({@link #requireVisibleTask}) and that the page lets them
    * change ({@link ScheduleTaskService#canDeleteTask}, which holds the "Modify By Owner Only"
    * setting); a task the setting keeps from them is refused, naming it.
    */
   private ScheduleTask requireWritableTask(String name, String owner, Principal user) {
      IdentityID caller = WizDashboardAccess.caller(user);

      if(owner == null || owner.isBlank() || ownerId(owner, caller).equals(caller)) {
         return requireOwnTask(name, user);
      }

      Principal real = WizDashboardAccess.realUser(user);
      ScheduleTask task = requireVisibleTask(name, owner, user, real);

      if(!scheduleTaskService.canDeleteTask(task, real)) {
         throw new SecurityException(
            "You do not have permission to change the schedule task \"" + requireName(name) +
            "\" of " + ownerId(owner, caller).getName() + " (it can only be changed by its owner " +
            "or an administrator).");
      }

      return task;
   }

   /** OWN for the caller's own task; PERMITTED for one shared with them (checked by the caller). */
   private static ScheduleTaskScope scopeOf(ScheduleTask stored, Principal user) {
      return WizDashboardAccess.caller(user).equals(stored.getOwner()) ?
         ScheduleTaskScope.OWN : ScheduleTaskScope.PERMITTED;
   }

   /**
    * The model of a save of a task of another owner with the task's real owner in
    * {@code options.owner}. The PERMITTED scope does not hold the owner, and a save without one
    * resolves the task's name in the caller's namespace, which would move the task to the caller.
    * A model that names another owner is refused. A save of the caller's own task is unchanged.
    */
   private ScheduleTaskEditorModel keepOwner(ScheduleTaskEditorModel model, ScheduleTask stored,
                                             ScheduleTaskScope scope)
   {
      if(scope == ScheduleTaskScope.OWN) {
         return model;
      }

      String owner = stored.getOwner().getName();
      TaskOptionsPaneModel options = model.options();

      if(options != null && !Tool.isEmptyString(options.owner()) &&
         !owner.equals(options.owner()) &&
         !stored.getOwner().convertToKey().equals(options.owner()))
      {
         throw new SecurityException(
            "The owner of a task shared with you cannot be changed: options.owner is \"" +
            options.owner() + "\", the task's owner is \"" + owner + "\".");
      }

      TaskOptionsPaneModel.Builder builder = options == null ?
         TaskOptionsPaneModel.builder() : TaskOptionsPaneModel.builder().from(options);
      return ScheduleTaskEditorModel.builder().from(model)
         .options(builder.owner(owner).build())
         .build();
   }

   /** The position of the task's first dashboard action, -1 when it has none. */
   private static int dashboardActionIndex(ScheduleTask task) {
      for(int i = 0; i < task.getActionCount(); i++) {
         if(task.getAction(i) instanceof ViewsheetAction) {
            return i;
         }
      }

      return -1;
   }

   /** Whether the request changes the dashboard email action. */
   private static boolean touchesAction(TaskRequest request) {
      return request.path() != null && !request.path().isBlank() || request.to() != null ||
         request.cc() != null || request.bcc() != null || request.subject() != null ||
         request.message() != null ||
         request.format() != null && !request.format().isBlank() || request.bookmarks() != null;
   }

   /** The position in the editor's list of the stored action at an index, -1 if not listed. */
   private static int positionOf(List<ScheduleActionModel> actions, int storedIndex) {
      for(int i = 0; i < actions.size(); i++) {
         if(Objects.equals(actions.get(i).originalIndex(), storedIndex)) {
            return i;
         }
      }

      return -1;
   }

   /**
    * Puts a rebuilt time condition in place of the task's time condition, keeping its other
    * conditions; a task with several time conditions is changed through its editor model.
    */
   private static int replaceTimeCondition(List<ScheduleConditionModel> conditions,
                                           ScheduleTask stored, String name,
                                           ScheduleConditionModel rebuilt)
   {
      int index = soleTimeConditionIndex(stored, name);

      if(index < 0) {
         conditions.add(rebuilt);
         return conditions.size() - 1;
      }

      ScheduleConditionModel model = ScheduleTaskService.withOriginalIndex(rebuilt, index);

      for(int i = 0; i < conditions.size(); i++) {
         if(Objects.equals(conditions.get(i).originalIndex(), index)) {
            conditions.set(i, model);
            return i;
         }
      }

      conditions.add(model);
      return conditions.size() - 1;
   }

   /** The position of the task's only time condition, -1 when it has none. */
   private static int soleTimeConditionIndex(ScheduleTask task, String name) {
      int found = -1;

      for(int i = 0; i < task.getConditionCount(); i++) {
         if(task.getCondition(i) instanceof TimeCondition) {
            if(found >= 0) {
               throw new IllegalArgumentException(
                  "The schedule task \"" + requireName(name) + "\" has several time " +
                  "conditions; change them through the task's editor model.");
            }

            found = i;
         }
      }

      return found;
   }

   /**
    * The actions of a request as the Schedule tab's editor models: for each entry a dashboard
    * action built from the portal's defaults for a new action (or, when the stored task has a
    * dashboard action for the same dashboard, from that action, so what the entry leaves out
    * stays), with the entry's fields applied and checked by the portal's rules. The list
    * replaces the task's whole list. An entry is paired with the stored action of its dashboard,
    * not with the stored action at its position, so a reordered list keeps what each action
    * also does (saves to disk, notifies, alerts); a stored action of that kind with no entry is
    * refused rather than dropped.
    */
   private BuiltActions buildActions(List<ActionSpec> specs, ScheduleTask stored, Principal user,
                                     IdentityID caller, Principal real)
      throws Exception
   {
      if(specs.isEmpty()) {
         throw new IllegalArgumentException(
            "'actions' needs at least one dashboard action; delete the task to remove them all.");
      }

      int storedCount = stored == null ? 0 : stored.getActionCount();

      for(int i = 0; i < storedCount; i++) {
         if(!(stored.getAction(i) instanceof ViewsheetAction)) {
            throw new IllegalArgumentException(
               "The task also has a " + stored.getAction(i).getClass().getSimpleName() +
               ", which 'actions' cannot write and would drop; change this task through " +
               "its editor model.");
         }
      }

      // the dashboard of each entry: its own path, or the stored action at its position
      List<AssetEntry> entries = new ArrayList<>();

      for(int i = 0; i < specs.size(); i++) {
         ActionSpec spec = specs.get(i);
         WizScheduleActions.requireDashboard(spec, i);

         if(spec.path() != null && !spec.path().isBlank()) {
            entries.add(access.requireReadableDashboard(spec.path(), spec.scope(), user));
         }
         else if(i < storedCount) {
            AssetEntry current = AssetEntry.createAssetEntry(
               ((ViewsheetAction) stored.getAction(i)).getViewsheet());
            entries.add(access.requireReadableDashboard(current.getPath(), scopeName(current),
                                                        user));
         }
         else {
            throw new IllegalArgumentException(
               "'" + WizScheduleActions.field(i, "path") + "' is required: name the dashboard " +
               "the action sends.");
         }
      }

      // pair each entry with the stored action of its dashboard; with several stored actions
      // for one dashboard the one at the entry's position, else the first one not taken
      int[] pair = new int[specs.size()];
      boolean[] ambiguous = new boolean[specs.size()];
      boolean[] taken = new boolean[storedCount];

      for(int i = 0; i < specs.size(); i++) {
         pair[i] = -1;
         List<Integer> same = new ArrayList<>();

         for(int j = 0; j < storedCount; j++) {
            if(Objects.equals(((ViewsheetAction) stored.getAction(j)).getViewsheet(),
                              entries.get(i).toIdentifier()))
            {
               same.add(j);
            }
         }

         ambiguous[i] = same.size() > 1;

         if(same.contains(i) && !taken[i]) {
            pair[i] = i;
         }
         else {
            for(int j : same) {
               if(!taken[j]) {
                  pair[i] = j;
                  break;
               }
            }
         }

         if(pair[i] >= 0) {
            taken[pair[i]] = true;
         }
      }

      for(int j = 0; j < storedCount; j++) {
         ViewsheetAction dropped = (ViewsheetAction) stored.getAction(j);

         if(!taken[j] && deliversElsewhere(dropped)) {
            throw new IllegalArgumentException(
               "'actions' has no entry for the stored action " + (j + 1) + " (" +
               AssetEntry.createAssetEntry(dropped.getViewsheet()).getPath() + "), which also " +
               "saves to disk, notifies or alerts and would lose that; keep an entry for that " +
               "dashboard, or change this task through its editor model.");
         }
      }

      List<ScheduleActionModel> models = new ArrayList<>();
      List<WizScheduleActions.Asked> asked = new ArrayList<>();
      List<String> paths = new ArrayList<>();
      boolean anyDelivery = specs.stream().anyMatch(
         s -> s.saveToDisk() != null || s.notification() != null);
      ScheduleTaskService.ActionFeatures features = anyDelivery ?
         scheduleTaskService.getActionFeatures(real) : null;
      // the server locations and the offered formats are read once, and only for Save to Disk
      Supplier<List<ServerLocation>> locations = new Supplier<>() {
         @Override
         public List<ServerLocation> get() {
            if(read == null) {
               read = scheduleTaskService.getServerLocations(real);
            }

            return read;
         }

         private List<ServerLocation> read;
      };
      List<String> saveNames = specs.stream().anyMatch(s -> s.saveToDisk() != null) ?
         scheduleTaskService.getVSSaveFormatNames() : List.of();
      boolean secrets = Tool.isCloudSecrets();

      for(int i = 0; i < specs.size(); i++) {
         ActionSpec spec = specs.get(i);
         AssetEntry entry = entries.get(i);
         paths.add(entry.getPath());
         ViewsheetAction storedAction = pair[i] >= 0 ? (ViewsheetAction) stored.getAction(pair[i]) :
            null;
         boolean same = storedAction != null;
         ViewsheetAction action;

         if(same) {
            action = (ViewsheetAction) storedAction.clone();
         }
         else {
            action = new ViewsheetAction();
            action.setViewsheet(entry.toIdentifier());
            action.setViewsheetRequest(new RepletRequest());
            applyScheduleTabDefaults(action, entry, caller);
         }

         if(spec.bookmarks() != null || !same) {
            applyBookmarks(action, entry, spec.bookmarks(), caller,
                           WizScheduleActions.field(i, "bookmarks"));
         }

         String password = applyEmail(action, spec.email(), same, ambiguous[i], i, secrets);
         WizScheduleDelivery.Lists lists = new WizScheduleDelivery.Lists(
            () -> environment.dashboardLists(entry, user));
         WizScheduleDelivery.SaveFiles saveFiles = spec.saveToDisk() == null ? null :
            applySaveToDisk(action, spec.saveToDisk(), i, storedAction, features, locations,
                            saveNames, secrets, lists);

         if(spec.notification() != null) {
            WizScheduleDelivery.notification(action, spec.notification(), i);

            if(!features.notificationEmail() &&
               !WizScheduleDelivery.sameNotification(action, storedAction))
            {
               throw new SecurityException(
                  "You do not have permission to notify anyone about a task from a schedule " +
                  "('" + WizScheduleActions.field(i, "notification") + "': the Notification of " +
                  "Task Status schedule option, or the server's " +
                  "schedule.options.notificationEmail setting, does not allow it).");
            }
         }

         if(spec.alert() != null) {
            WizScheduleDelivery.alert(action, spec.alert(), i, lists);
         }

         if(!same && !(action.getEmails() != null && !action.getEmails().isBlank() ||
                       action.getNotifications() != null && !action.getNotifications().isBlank() ||
                       saveFiles != null && !saveFiles.formats().isEmpty()))
         {
            throw new IllegalArgumentException(
               "'" + WizScheduleActions.field(i, "email") + "' is required unless the action " +
               "delivers another way: a dashboard action sends its dashboard by email (with at " +
               "least 'email.to'), saves it to disk ('saveToDisk' with a file) or notifies " +
               "someone ('notification').");
         }

         if((!action.isMatchLayout() || action.isExpandSelections() ||
            action.isOnlyDataComponents()) &&
            !access.hasToolbarAction(real, "ScheduleExpandComponents"))
         {
            throw new SecurityException(
               "You do not have permission to expand components or to export only data " +
               "components in a schedule ('" + WizScheduleActions.field(i, "email.matchLayout") +
               "', 'expandSelections', 'onlyDataComponents': the ScheduleExpandComponents " +
               "action).");
         }

         if(saveFiles != null && !saveFiles.formats().isEmpty() &&
            (!action.isSaveToServerMatch() || action.isSaveToServerExpandSelections() ||
             action.isSaveToServerOnlyDataComponents()) &&
            !access.hasToolbarAction(real, "ScheduleExpandComponents"))
         {
            throw new SecurityException(
               "You do not have permission to expand components or to export only data " +
               "components in a schedule ('" +
               WizScheduleActions.field(i, "saveToDisk.matchLayout") + "', 'expandSelections', " +
               "'onlyDataComponents': the ScheduleExpandComponents action).");
         }

         GeneralActionModel.Builder model = GeneralActionModel.builder()
            .from((GeneralActionModel) requireActionModel(action, real));

         if(spec.parameters() != null) {
            model.parameters(WizScheduleActions.parameters(spec.parameters(), i));
         }

         if(password != null) {
            model.password(password);
         }

         if(saveFiles != null && saveFiles.models() != null) {
            // the files the request names replace the action's: the model's own lists, in the
            // request's order, with the logins as typed (a placeholder stands for a stored
            // password, resolved by the save)
            model.saveToServerEnabled(!saveFiles.formats().isEmpty())
               .saveFormats(saveFiles.formats().stream().map(String::valueOf)
                               .toArray(String[]::new))
               .filePaths(saveFiles.infos().stream().map(ServerPathInfo::getPath).toList())
               .serverFilePaths(saveFiles.models());
         }

         if(same) {
            model.originalIndex(pair[i]);
         }

         models.add(model.build());
         asked.add(new WizScheduleActions.Asked(action, saveFiles, spec.notification() != null,
                                                spec.alert() != null));
      }

      return new BuiltActions(models, asked, paths);
   }

   /**
    * Applies the Save to Disk part of an entry to the action and returns the files it saves (the
    * stored action's own when the entry names none). The files go to the editor model, not to the
    * action: the action of a stored task is cloned shallowly, so a change to its file map would
    * change the stored task.
    */
   private WizScheduleDelivery.SaveFiles applySaveToDisk(
      ViewsheetAction action, SaveToDiskSpec spec, int index, ViewsheetAction stored,
      ScheduleTaskService.ActionFeatures features, Supplier<List<ServerLocation>> locations,
      List<String> formatNames, boolean secrets, WizScheduleDelivery.Lists lists)
   {
      String prefix = WizScheduleActions.field(index, "saveToDisk");
      WizScheduleDelivery.SaveFiles files;

      try {
         if(spec.files() != null) {
            files = WizScheduleDelivery.files(spec.files(), index, stored, locations.get(),
                                              formatNames, secrets);
         }
         else if(stored != null && stored.getSaveFormats().length > 0) {
            files = WizScheduleDelivery.storedFiles(stored);
         }
         else {
            throw new IllegalArgumentException(
               "'" + prefix + ".files' is required: the files Save to Disk writes, one for each " +
               "format.");
         }

         if(spec.matchLayout() != null) {
            action.setSaveToServerMatch(spec.matchLayout());
         }

         if(spec.expandSelections() != null) {
            action.setSaveToServerExpandSelections(spec.expandSelections());
         }

         if(spec.onlyDataComponents() != null) {
            action.setSaveToServerOnlyDataComponents(spec.onlyDataComponents());
         }

         if(spec.exportAllTabbedTables() != null) {
            action.setSaveExportAllTabbedTables(spec.exportAllTabbedTables());
         }

         // a layout-only entry keeps the stored files and their CSV settings as they are
         CSVConfig csv = spec.files() == null && spec.csv() == null ? null :
            WizScheduleDelivery.csv(
               spec.csv(), files.formats().contains(FileFormatInfo.EXPORT_TYPE_CSV), index,
               action.getSaveCSVConfig(), lists);

         if(csv != null) {
            action.setSaveCSVConfig(csv);
         }
      }
      catch(IllegalArgumentException e) {
         // a user who may not use Save to Disk is told so before any name of the request is
         // checked: the labels of the server locations, the formats and the tables are not theirs
         // to learn from a refusal
         if(!features.saveToDisk()) {
            throw saveToDiskDenied(prefix);
         }

         throw e;
      }

      if(!features.saveToDisk() && !WizScheduleDelivery.sameSaved(files, action, stored)) {
         throw saveToDiskDenied(prefix);
      }

      return files;
   }

   private static SecurityException saveToDiskDenied(String prefix) {
      return new SecurityException(
         "You do not have permission to save a dashboard to disk from a schedule ('" + prefix +
         "': the Save to Disk schedule option, or the server's schedule.options.saveToDisk " +
         "setting, does not allow it).");
   }

   /** Whether a dashboard action does more than send an email: it saves to disk, notifies or alerts. */
   private static boolean deliversElsewhere(ViewsheetAction action) {
      return action.getSaveFormats() != null && action.getSaveFormats().length > 0 ||
         action.getNotifications() != null && !action.getNotifications().isBlank() ||
         action.getAlerts() != null && action.getAlerts().length > 0;
   }

   /**
    * Applies the email of an entry to the action and returns the zip password to put in the
    * model, null to keep the model's (the stored one is a placeholder the save resolves).
    */
   private String applyEmail(ViewsheetAction action, EmailSpec email, boolean same,
                             boolean ambiguous, int index, boolean secrets)
   {
      if(email == null) {
         return null;
      }

      String prefix = WizScheduleActions.field(index, "email");

      if(email.to() != null || !same) {
         action.setEmails(WizDashboardDeliveryService.joinAddresses(
            email.to(), prefix + ".to", true));
      }

      if(email.cc() != null || !same) {
         action.setCCAddresses(WizDashboardDeliveryService.joinAddresses(
            email.cc(), prefix + ".cc", false));
      }

      if(email.bcc() != null || !same) {
         action.setBCCAddresses(WizDashboardDeliveryService.joinAddresses(
            email.bcc(), prefix + ".bcc", false));
      }

      if(email.subject() != null) {
         action.setSubject(email.subject());
      }

      if(email.message() != null) {
         writeMessage(action, email.message());
      }

      if(email.format() != null && !email.format().isBlank()) {
         action.setFileFormat(resolveFormat(email.format(), prefix + ".format"));
      }
      else if(!same) {
         action.setFileFormat(resolveFormat(null));
      }

      if(email.attachmentName() != null && !email.attachmentName().isBlank()) {
         action.setAttachmentName(email.attachmentName());
      }

      if(email.deliverLink() != null) {
         action.setDeliverLink(email.deliverLink());
      }

      if(email.matchLayout() != null) {
         action.setMatchLayout(email.matchLayout());
      }

      if(email.expandSelections() != null) {
         action.setExpandSelections(email.expandSelections());
      }

      if(email.onlyDataComponents() != null) {
         action.setOnlyDataComponents(email.onlyDataComponents());
      }

      if(email.exportAllTabbedTables() != null) {
         action.setExportAllTabbedTables(email.exportAllTabbedTables());
      }

      if(email.csv() != null) {
         action.setEmailCSVConfig(WizScheduleActions.csv(email.csv(), action.getFileFormat(),
                                                         index, action.getEmailCSVConfig()));
      }

      if(email.bundledAsZip() != null) {
         action.setCompressFile(email.bundledAsZip());
      }

      return applyZipSecret(action, email, same, ambiguous, prefix, secrets);
   }

   /**
    * The zip password or secret id of an entry, refused when the attachment is not zipped, or when
    * an id is given while the server keeps no secrets store (Bug #83331) unless the stored action
    * already holds that id.
    */
   static String applyZipSecret(ViewsheetAction action, EmailSpec email, boolean same,
                                boolean ambiguous, String prefix, boolean secrets)
   {
      boolean secret = email.secretId() != null && !email.secretId().isBlank();
      boolean password = email.password() != null;

      if(secret && password) {
         throw new IllegalArgumentException(
            "'" + prefix + ".password' and '" + prefix + ".secretId' are both given; use one.");
      }

      if(!secret && !password) {
         return null;
      }

      String given = secret ? "secretId" : "password";

      if(!action.isCompressFile() && !(password && email.password().isEmpty())) {
         throw new IllegalArgumentException(
            "'" + prefix + "." + given + "' needs '" + prefix + ".bundledAsZip' true: only a " +
            "zip attachment has a password.");
      }

      if(secret) {
         String id = email.secretId().trim();

         if(!secrets && !(same && action.isUseCredential() && id.equals(action.getSecretId()))) {
            throw new IllegalArgumentException(
               "'" + prefix + ".secretId' is not available: this server does not store " +
               "secrets; give '" + prefix + ".password'.");
         }

         action.setUseCredential(true);
         action.setSecretId(id);
         return null;
      }

      if(Util.PLACEHOLDER_PASSWORD.equals(email.password())) {
         if(ambiguous) {
            throw new IllegalArgumentException(
               "'" + prefix + ".password' is the placeholder a read gives for a stored " +
               "password, but the task has several actions for this dashboard and the " +
               "placeholder cannot tell which stored password it stands for; give the " +
               "password itself.");
         }

         if(!same || action.isUseCredential() || action.getPassword() == null ||
            action.getPassword().isEmpty())
         {
            throw new IllegalArgumentException(
               "'" + prefix + ".password' is the placeholder a read gives for a stored " +
               "password, but this action has none to keep; give the password itself.");
         }

         return null;
      }

      action.setUseCredential(false);
      action.setSecretId(null);
      action.setPassword(email.password());
      return email.password();
   }

   /** The editor models of the actions a request built, with the actions as asked. */
   private record BuiltActions(List<ScheduleActionModel> models, List<WizScheduleActions.Asked> asked,
                               List<String> paths)
   {
   }

   private ScheduleActionModel requireActionModel(ScheduleAction action, Principal real) {
      ScheduleActionModel model = scheduleTaskService.getActionModel(action, real);

      if(model == null) {
         throw new IllegalStateException("The dashboard action has no Schedule tab model.");
      }

      return model;
   }

   private static String requireName(String name) {
      if(name == null || name.isBlank()) {
         throw new IllegalArgumentException("'name' is required.");
      }

      String clean = name.trim();

      if(clean.indexOf('^') >= 0 || clean.indexOf('/') >= 0 || clean.indexOf('\\') >= 0) {
         throw new IllegalArgumentException(
            "'name' must not contain '^', '/' or '\\' (got \"" + clean + "\").");
      }

      return clean;
   }

   /** The flat schedule fields and {@code conditions} are two ways to say one thing. */
   private static void requireNoFlatSchedule(TaskRequest request) {
      List<String> flat = new ArrayList<>(givenFields(request));

      if(request.frequency() != null && !request.frequency().isBlank()) {
         flat.add(0, "frequency");
      }

      if(!flat.isEmpty()) {
         throw new IllegalArgumentException(
            "'conditions' and the flat schedule fields (" + String.join(", ", flat.stream()
               .map(f -> "'" + f + "'").toList()) + ") are both given; use one.");
      }
   }

   /**
    * Refuses a task the Schedule tab's save would store unusable, with the reason, where the
    * save drops what the user may not set without a word: no condition left (a run-once or
    * hourly schedule needs the start time option), or the email action left without recipients
    * (the email delivery option).
    *
    * @param filled the position of the action the request filled, -1 for none.
    */
   private static void requireUsable(ScheduleTask task, int filled) {
      if(task.getConditionCount() == 0) {
         throw new SecurityException(
            "You do not have permission to use this kind of schedule (a run-once or hourly " +
            "schedule needs the start time option); use a daily, weekly or monthly one.");
      }

      if(filled >= 0 && filled < task.getActionCount() &&
         task.getAction(filled) instanceof ViewsheetAction action &&
         (action.getEmails() == null || action.getEmails().isEmpty()))
      {
         throw new SecurityException(
            "You do not have permission to deliver a dashboard by email from a schedule " +
            "(the email delivery schedule option).");
      }
   }

   private void fillAction(ViewsheetAction action, AssetEntry entry, TaskRequest request,
                           IdentityID caller, Principal user, boolean create)
      throws Exception
   {
      String oldId = action.getViewsheet();
      action.setViewsheet(entry.toIdentifier());

      if(!create && oldId != null && !oldId.equals(entry.toIdentifier())) {
         followDashboardAttachmentName(action, AssetEntry.createAssetEntry(oldId), entry);
      }

      if(create || action.getViewsheetRequest() == null) {
         action.setViewsheetRequest(new RepletRequest());
      }

      boolean emailGiven = request.to() != null || request.cc() != null || request.bcc() != null;

      if(create || emailGiven) {
         action.setEmails(WizDashboardDeliveryService.joinAddresses(request.to(), "to", true));
         action.setCCAddresses(WizDashboardDeliveryService.joinAddresses(
            request.cc(), "cc", false));
         action.setBCCAddresses(WizDashboardDeliveryService.joinAddresses(
            request.bcc(), "bcc", false));
      }

      if(create || request.subject() != null) {
         action.setSubject(request.subject() == null ? "" : request.subject());
      }

      if(create || request.message() != null) {
         writeMessage(action, request.message());
      }

      if(create || (request.format() != null && !request.format().isBlank())) {
         action.setFileFormat(resolveFormat(request.format()));
      }

      if(create || request.bookmarks() != null) {
         applyBookmarks(action, entry, request.bookmarks(), caller);
      }

      if(create) {
         applyScheduleTabDefaults(action, entry, caller);
      }
   }

   /**
    * Stores the plugin's plain-text message in the action, which sends it as HTML, so it is
    * escaped exactly as the email path does (Redmine #83048, sibling of #82498). A message equal
    * to what a read shows for the stored one is left alone, so a list then update with the same
    * text keeps the stored message byte for byte, a portal rich-text message included.
    */
   private static void writeMessage(ViewsheetAction action, String message) {
      if(message != null && action.getMessage() != null &&
         message.equals(WizMessageText.ofStored(action.getMessage(), action.isMessageHtml())))
      {
         return;
      }

      action.setMessage(WizMessageText.toHtml(message));
      action.setMessageHtml(true);
   }

   /**
    * The defaults the Schedule tab gives a new dashboard email action, which a task that is to
    * run needs and the plugin does not ask for: the tab's save path
    * ({@code ScheduleService.getActionFromModel}) keeps Match Layout on and the layout options
    * off, names the attachment after the dashboard, sends from the user's own address, and the
    * tab's editors turn the HTML message on.
    */
   private void applyScheduleTabDefaults(ViewsheetAction action, AssetEntry entry,
                                         IdentityID caller)
   {
      action.setMatchLayout(true);
      action.setExpandSelections(false);
      action.setOnlyDataComponents(false);
      action.setExportAllTabbedTables(false);
      action.setSaveToServerMatch(true);
      action.setSaveToServerExpandSelections(false);
      action.setSaveToServerOnlyDataComponents(false);
      action.setSaveExportAllTabbedTables(false);
      action.setMessageHtml(true);
      action.setDeliverLink(false);
      action.setCompressFile(false);
      action.setAttachmentName(attachmentName(entry));
      action.setFrom(environment.sender(caller));
   }

   /**
    * Redmine #83201: when an update retargets the action to another dashboard, a default (or
    * blank) attachment name follows the new dashboard, as it does on the actions route; a name
    * the caller set explicitly is kept.
    */
   private static void followDashboardAttachmentName(ViewsheetAction action, AssetEntry oldEntry,
                                                     AssetEntry newEntry)
   {
      String name = action.getAttachmentName();

      if(name == null || name.isBlank() || name.equals(attachmentName(oldEntry))) {
         action.setAttachmentName(attachmentName(newEntry));
      }
   }

   /**
    * The attachment name the Schedule tab derives when none is typed: the dashboard path with
    * "/" and " " replaced by "_" ({@code Examples/Sales Summary} gives
    * {@code Examples_Sales_Summary}). Left empty, the delivered attachment is named just
    * {@code .pdf}.
    */
   static String attachmentName(AssetEntry entry) {
      return entry.getPath().replace("/", "_").replace(" ", "_");
   }

   private String resolveFormat(String requested) {
      return resolveFormat(requested, "format");
   }

   /** @param field the name a refusal gives the format ({@code format}, {@code actions[0].email.format}). */
   private String resolveFormat(String requested, String field) {
      List<String> formats = scheduleTaskService.getVSMailFormatNames();

      if(requested == null || requested.isBlank()) {
         return defaultFormat(formats);
      }

      for(String format : formats) {
         if(format.equalsIgnoreCase(requested.trim())) {
            return format;
         }
      }

      throw new IllegalArgumentException(
         "'" + field + "' \"" + requested + "\" is not offered for a schedule email; use one of " +
         String.join(", ", formats) + ".");
   }

   private static String defaultFormat(List<String> formats) {
      if(formats.isEmpty()) {
         throw new IllegalStateException(
            "The server offers no export format for a schedule email (vsexport.menu.options).");
      }

      return formats.contains(FileFormatInfo.EXPORT_NAME_EXCEL) ?
         FileFormatInfo.EXPORT_NAME_EXCEL : formats.get(0);
   }

   /**
    * The bookmarks of the action, resolved from the list the Schedule tab offers
    * ({@code VSUtil.getBookmarks}) and stored with the type and owner of that list's entry: the
    * run matches stored name, type and owner against the same list
    * ({@code ViewsheetAction#runViewsheetAction}), so a type that differs from the list's (the
    * Home bookmark is all-share, not private) never delivers. The default is the Home bookmark.
    */
   private void applyBookmarks(ViewsheetAction action, AssetEntry entry, List<String> requested,
                               IdentityID caller)
   {
      applyBookmarks(action, entry, requested, caller, "bookmarks");
   }

   private void applyBookmarks(ViewsheetAction action, AssetEntry entry, List<String> requested,
                               IdentityID caller, String field)
   {
      List<VSBookmarkInfo> offered = new ArrayList<>(
         java.util.Arrays.asList(environment.bookmarks(entry, caller)));
      VSBookmarkInfo home = null;

      for(VSBookmarkInfo info : offered) {
         if(VSBookmark.HOME_BOOKMARK.equals(info.getName())) {
            home = info;
            break;
         }
      }

      if(home == null) {
         home = new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, caller,
                                   false, System.currentTimeMillis());
         offered.add(0, home);
      }

      List<VSBookmarkInfo> chosen = new ArrayList<>();

      if(requested == null || requested.isEmpty()) {
         chosen.add(home);
      }
      else {
         for(String name : requested) {
            chosen.add(findBookmark(offered, name, field));
         }
      }

      String[] names = new String[chosen.size()];
      IdentityID[] users = new IdentityID[chosen.size()];
      int[] types = new int[chosen.size()];

      for(int i = 0; i < names.length; i++) {
         VSBookmarkInfo info = chosen.get(i);
         names[i] = info.getName();
         users[i] = info.getOwner() == null ? caller : info.getOwner();
         types[i] = info.getType();
      }

      action.setBookmarks(names);
      action.setBookmarkUsers(users);
      action.setBookmarkTypes(types);
   }

   /** The offered bookmark a request names, as {@code name} or {@code name(owner)}. */
   private static VSBookmarkInfo findBookmark(List<VSBookmarkInfo> offered, String requested,
                                              String field)
   {
      List<VSBookmarkInfo> matches = new ArrayList<>();

      for(VSBookmarkInfo info : offered) {
         String owner = info.getOwner() == null ? null : info.getOwner().getName();

         if(requested.equals(info.getName() + (owner == null ? "" : "(" + owner + ")"))) {
            return info;
         }

         if(requested.equals(info.getName())) {
            matches.add(info);
         }
      }

      if(matches.size() == 1) {
         return matches.get(0);
      }

      if(matches.size() > 1) {
         throw new IllegalArgumentException(
            "'" + field + "' \"" + requested + "\" is ambiguous (several owners); use one of " +
            bookmarkLabels(matches) + ".");
      }

      throw new IllegalArgumentException(
         "'" + field + "' has \"" + requested + "\", which this dashboard does not offer you; " +
         "available: " + bookmarkLabels(offered) + ".");
   }

   private static String bookmarkLabels(List<VSBookmarkInfo> bookmarks) {
      List<String> labels = new ArrayList<>();

      for(VSBookmarkInfo info : bookmarks) {
         labels.add(info.getOwner() == null ? info.getName() :
                       info.getName() + "(" + info.getOwner().getName() + ")");
      }

      return String.join(", ", labels);
   }

   /** Whether the request carries any field that belongs to the time condition. */
   private static boolean hasScheduleField(TaskRequest request) {
      return !givenFields(request).isEmpty();
   }

   /** The schedule fields the request carries, in the order the tool documents them. */
   private static List<String> givenFields(TaskRequest request) {
      List<String> given = new ArrayList<>();

      if(request.time() != null && !request.time().isBlank()) {
         given.add("time");
      }

      if(request.runAt() != null && !request.runAt().isBlank()) {
         given.add("runAt");
      }

      if(request.weekdays() != null && !request.weekdays().isEmpty()) {
         given.add("weekdays");
      }

      if(request.dayOfMonth() != null) {
         given.add("dayOfMonth");
      }

      if(request.interval() != null) {
         given.add("interval");
      }

      // false is a value too: it turns weekday-only off on a daily schedule
      if(request.weekdayOnly() != null) {
         given.add("weekdayOnly");
      }

      if(request.timeZone() != null && !request.timeZone().isBlank()) {
         given.add("timeZone");
      }

      return given;
   }

   /** The kinds of schedule each field belongs to. */
   private static String appliesTo(String field) {
      return switch(field) {
      case "time" -> "daily, weekly or monthly";
      case "runAt" -> "once";
      case "weekdays" -> "weekly";
      case "dayOfMonth" -> "monthly";
      case "interval" -> "daily or weekly";
      case "weekdayOnly" -> "daily";
      default -> "every";
      };
   }

   private static boolean applies(String field, String frequency) {
      return switch(field) {
      case "time" -> !"once".equals(frequency);
      case "runAt" -> "once".equals(frequency);
      case "weekdays" -> "weekly".equals(frequency);
      case "dayOfMonth" -> "monthly".equals(frequency);
      case "interval" -> "daily".equals(frequency) || "weekly".equals(frequency);
      case "weekdayOnly" -> "daily".equals(frequency);
      default -> true;
      };
   }

   /**
    * Refuses a schedule field that the kind of schedule it is applied to does not use, instead
    * of dropping it and answering as if it had taken effect.
    */
   private static void requireApplicable(TaskRequest request, String frequency, String task) {
      for(String field : givenFields(request)) {
         // false is what "not weekday only" already is on every other kind of schedule
         boolean tolerated = "weekdayOnly".equals(field) &&
            Boolean.FALSE.equals(request.weekdayOnly());

         if(!tolerated && !applies(field, frequency)) {
            throw new IllegalArgumentException(
               "'" + field + "' does not apply to " + (task == null ? "a " + frequency +
                  " schedule" : "the " + frequency + " schedule of \"" + task + "\"") +
               "; it applies to a " + appliesTo(field) + " one. To change the kind of " +
               "schedule, send 'frequency' together with the fields of the new kind.");
         }
      }
   }

   /**
    * Completes a request that carries schedule fields but no {@code frequency}: the stored
    * condition supplies its frequency and every schedule field the request leaves out, so that
    * only the given fields change. When only {@code timeZone} is given a once schedule keeps its
    * wall-clock time (the run moves to that time in the new zone), as a {@code runAt} is read
    * in the given zone.
    */
   private static TaskRequest withStoredSchedule(String name, ScheduleTask stored,
                                                 TaskRequest request)
   {
      int index = soleTimeConditionIndex(stored, name);

      if(index < 0 || !(stored.getCondition(index) instanceof TimeCondition current) ||
         !supported(current))
      {
         throw new IllegalArgumentException(
            "The schedule of \"" + name + "\" (" + (index >= 0 ?
               describe(stored.getCondition(index)) : "no time condition") +
            ") cannot be changed field by field here; send 'frequency' with the fields of a " +
            "daily, weekly, monthly or once schedule to replace it, or change it through the " +
            "task's editor model.");
      }

      String frequency = frequencyOf(current.getType());
      requireApplicable(request, frequency, name);
      String zone = request.timeZone() != null && !request.timeZone().isBlank() ?
         request.timeZone() : current.getTimeZone().getID();
      String time = request.time();
      String runAt = request.runAt();

      if("once".equals(frequency)) {
         if(runAt == null || runAt.isBlank()) {
            Date date = current.getDate();

            runAt = date == null ? null : LocalDateTime.ofInstant(
               date.toInstant(), current.getTimeZone().toZoneId()).toString();
         }
      }
      else if(time == null || time.isBlank()) {
         time = String.format("%02d:%02d", current.getHour(), current.getMinute());
      }

      List<Integer> weekdays = request.weekdays();

      if("weekly".equals(frequency) && (weekdays == null || weekdays.isEmpty()) &&
         current.getDaysOfWeek() != null)
      {
         weekdays = java.util.Arrays.stream(current.getDaysOfWeek()).boxed().toList();
      }

      Integer dayOfMonth = request.dayOfMonth();

      if("monthly".equals(frequency) && dayOfMonth == null) {
         dayOfMonth = current.getDayOfMonth();
      }

      Integer interval = request.interval();

      // a task made elsewhere may not store an interval (-1), which means every time
      if(interval == null && ("daily".equals(frequency) || "weekly".equals(frequency)) &&
         current.getInterval() > 0)
      {
         interval = current.getInterval();
      }

      Boolean weekdayOnly = request.weekdayOnly();

      if(weekdayOnly == null && "daily".equals(frequency)) {
         weekdayOnly = current.isWeekdayOnly();
      }

      return new TaskRequest(request.name(), request.path(), request.scope(),
                             request.description(), request.enabled(), frequency, time, runAt,
                             weekdays, dayOfMonth, interval, weekdayOnly, zone, request.to(),
                             request.cc(), request.bcc(), request.subject(), request.message(),
                             request.format(), request.bookmarks());
   }

   /**
    * The conditions this tool builds, the only ones it can change field by field. An "nth weekday
    * of the month" condition shares the monthly type, so it is told apart by its week.
    */
   private static boolean supported(TimeCondition condition) {
      return switch(condition.getType()) {
      case TimeCondition.AT, TimeCondition.EVERY_DAY, TimeCondition.EVERY_WEEK -> true;
      case TimeCondition.EVERY_MONTH -> condition.getWeekOfMonth() <= 0;
      default -> false;
      };
   }

   private static String frequencyOf(int type) {
      return switch(type) {
      case TimeCondition.AT -> "once";
      case TimeCondition.EVERY_DAY -> "daily";
      case TimeCondition.EVERY_WEEK -> "weekly";
      default -> "monthly";
      };
   }

   /** Builds the one time condition of a request. */
   static ScheduleCondition buildCondition(TaskRequest request) {
      return buildCondition(request, true);
   }

   private static ScheduleCondition buildCondition(TaskRequest request, boolean checkDay) {
      String frequency = request.frequency() == null ? "" :
         request.frequency().trim().toLowerCase(Locale.ROOT);
      TimeCondition condition;

      if(List.of("once", "daily", "weekly", "monthly").contains(frequency)) {
         requireApplicable(request, frequency, null);
      }

      switch(frequency) {
      case "once" -> {
         condition = TimeCondition.at(runAt(request));
      }
      case "daily" -> {
         LocalTime time = timeOfDay(request);
         condition = TimeCondition.at(time.getHour(), time.getMinute(), 0);
         condition.setInterval(positive(request.interval(), "interval"));
         condition.setWeekdayOnly(Boolean.TRUE.equals(request.weekdayOnly()));
      }
      case "weekly" -> {
         LocalTime time = timeOfDay(request);
         List<Integer> days = request.weekdays();

         if(days == null || days.isEmpty()) {
            throw new IllegalArgumentException(
               "'weekdays' is required for a weekly schedule: day numbers 1 (Sunday) to 7 " +
               "(Saturday).");
         }

         int[] numbers = new int[days.size()];

         for(int i = 0; i < numbers.length; i++) {
            if(days.get(i) == null || days.get(i) < 1 || days.get(i) > 7) {
               throw new IllegalArgumentException(
                  "'weekdays' entries must be 1 (Sunday) to 7 (Saturday); got " + days.get(i) +
                  ".");
            }

            numbers[i] = days.get(i);
         }

         condition = TimeCondition.atDaysOfWeek(numbers, time.getHour(), time.getMinute(), 0);
         condition.setInterval(positive(request.interval(), "interval"));
      }
      case "monthly" -> {
         LocalTime time = timeOfDay(request);
         Integer day = request.dayOfMonth();

         if(day == null) {
            throw new IllegalArgumentException(
               "'dayOfMonth' is required for a monthly schedule: 1-29, -1 (last day) or -2 (day " +
               "before last).");
         }

         // the Schedule page offers 1-29, the day before last and the last day, nothing else
         if(checkDay && !isOfferedDayOfMonth(day)) {
            throw new IllegalArgumentException(
               "'dayOfMonth' " + day + " is not a day the Schedule page offers; use 1-29, -1 " +
               "(last day) or -2 (day before last).");
         }

         condition = TimeCondition.atDayOfMonth(day, time.getHour(), time.getMinute(), 0);
         // Bug #82496, no selected month means the task is never scheduled; run every month as
         // the Viewer Schedule tab's monthly option does
         condition.setMonthsOfYear(IntStream.range(0, 12).toArray());
      }
      default -> throw new IllegalArgumentException(
         "'frequency' must be one of once, daily, weekly, monthly (got \"" +
         request.frequency() + "\").");
      }

      if(request.timeZone() != null && !request.timeZone().isBlank()) {
         condition.setTimeZone(resolveZone(request.timeZone()));
      }

      condition.validateRanges();
      return condition;
   }

   /** The days the Schedule page offers a monthly schedule: 1-29, the day before last, the last. */
   static boolean isOfferedDayOfMonth(int day) {
      return day == TimeCondition.LAST_DAY_OF_MONTH || day == TimeCondition.LAST_DAY_OF_MONTH - 1 ||
         day >= 1 && day <= 29;
   }

   static TimeZone resolveZone(String id) {
      String trimmed = id.trim();
      TimeZone zone = TimeZone.getTimeZone(trimmed);

      // an id the JVM cannot resolve comes back as GMT, which would store a typo as GMT
      if("GMT".equals(zone.getID()) && !"GMT".equalsIgnoreCase(trimmed) &&
         !"UTC".equalsIgnoreCase(trimmed))
      {
         throw new IllegalArgumentException(
            "'timeZone' \"" + id + "\" is not a recognized time zone id (use an IANA id such " +
            "as \"America/New_York\").");
      }

      return zone;
   }

   private static LocalTime timeOfDay(TaskRequest request) {
      if(request.time() == null || request.time().isBlank()) {
         throw new IllegalArgumentException(
            "'time' is required: the time of day as HH:mm (24 hour), e.g. \"08:30\".");
      }

      try {
         return LocalTime.parse(request.time().trim());
      }
      catch(RuntimeException e) {
         throw new IllegalArgumentException(
            "'time' must be HH:mm (24 hour), e.g. \"08:30\"; got \"" + request.time() + "\".", e);
      }
   }

   private static Date runAt(TaskRequest request) {
      if(request.runAt() == null || request.runAt().isBlank()) {
         throw new IllegalArgumentException(
            "'runAt' is required for a once schedule: local date and time as " +
            "yyyy-MM-ddTHH:mm, e.g. \"2026-12-01T08:30\".");
      }

      LocalDateTime local;

      try {
         String text = request.runAt().trim();
         local = text.length() <= 10 ? LocalDate.parse(text).atStartOfDay() :
            LocalDateTime.parse(text);
      }
      catch(RuntimeException e) {
         throw new IllegalArgumentException(
            "'runAt' must be yyyy-MM-ddTHH:mm, e.g. \"2026-12-01T08:30\"; got \"" +
            request.runAt() + "\".", e);
      }

      ZoneId zone = request.timeZone() == null || request.timeZone().isBlank() ?
         ZoneId.systemDefault() : resolveZone(request.timeZone()).toZoneId();
      return Date.from(local.atZone(zone).toInstant());
   }

   private static int positive(Integer value, String field) {
      if(value == null) {
         return 1;
      }

      if(value < 1) {
         throw new IllegalArgumentException("'" + field + "' must be 1 or more (got " + value + ").");
      }

      return value;
   }

   static String scopeName(AssetEntry entry) {
      return entry.getScope() == AssetRepository.USER_SCOPE ? "user" : "global";
   }

   static String describe(ScheduleCondition condition) {
      if(!(condition instanceof TimeCondition time)) {
         return condition == null ? "" : condition.getClass().getSimpleName();
      }

      String at = String.format("%02d:%02d", time.getHour(), time.getMinute());

      return switch(time.getType()) {
      case TimeCondition.AT -> "once at " + time.getDate();
      case TimeCondition.EVERY_DAY -> "every " + (time.getInterval() > 1 ? time.getInterval() + " " : "") +
         (time.isWeekdayOnly() ? "weekday" : "day") + " at " + at;
      case TimeCondition.EVERY_WEEK -> "weekly on days " + java.util.Arrays.toString(
         time.getDaysOfWeek()) + " at " + at;
      case TimeCondition.EVERY_MONTH -> "monthly on " + (time.getWeekOfMonth() > 0 ?
         nthWeekdayText(time) : dayOfMonthText(time.getDayOfMonth())) + " at " + at;
      default -> "time condition type " + time.getType() + " at " + at;
      };
   }

   /** The nth weekday of a monthly condition, with its months when it is not every month. */
   private static String nthWeekdayText(TimeCondition time) {
      String[] ordinals = { "1st", "2nd", "3rd", "4th", "5th" };
      int week = time.getWeekOfMonth();
      // the condition counts the week days from 1 (Sunday), java.time from 1 (Monday)
      String weekday = java.time.DayOfWeek.of((time.getDayOfWeek() + 5) % 7 + 1)
         .getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH);
      StringBuilder text = new StringBuilder("the ").append(
         week <= ordinals.length ? ordinals[week - 1] : week + "th").append(' ').append(weekday);
      int[] months = time.getMonthsOfYear();

      if(months != null && months.length > 0 && months.length < 12) {
         text.append(" of ");

         for(int i = 0; i < months.length; i++) {
            text.append(i > 0 ? ", " : "").append(java.time.Month.of(months[i] + 1)
               .getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH));
         }
      }

      return text.toString();
   }

   private static String dayOfMonthText(int day) {
      return switch(day) {
      case TimeCondition.LAST_DAY_OF_MONTH -> "the last day";
      case TimeCondition.LAST_DAY_OF_MONTH - 1 -> "the day before last";
      default -> "day " + day;
      };
   }

   static List<String> split(String addresses) {
      List<String> list = new ArrayList<>();

      if(addresses != null) {
         for(String address : addresses.split("[,;]")) {
            if(!address.isBlank()) {
               list.add(address.trim());
            }
         }
      }

      return list;
   }

   /**
    * What this server can do for the schedule tools, as tokens a plugin checks before it sends a
    * field an older server would silently ignore: {@code list-v2} (every visible task, folder,
    * owner and status in the list and the single read) and {@code options} (the
    * {@code GET /options} lookups) and {@code conditions} (the {@code conditions} list of a create
    * or update, and the full conditions of the single read) and {@code task-options} (the
    * {@code options} of a create or update) and {@code actions} (the {@code actions} of a create
    * or update, and the full actions of the single read) and {@code actions-delivery} (the
    * {@code saveToDisk}, {@code notification} and {@code alert} of an action) and {@code folders}
    * (the {@code folder} of a create or update, the folder routes and the delete of several
    * tasks) and {@code run} (the routes that run a task now and stop its current run) and
    * {@code task-owner-write} (the {@code owner} of the editor read, update, delete and validate
    * routes, and the {@code tasks} of the delete of several tasks: a task shared with the caller's
    * group, and {@code changeable} on a task view).
    */
   static final List<String> FEATURES =
      List.of("list-v2", "options", "conditions", "task-options", "actions", "actions-delivery",
              "folders", "run", "task-owner-write");

   public record FormatOptions(List<String> formats, String defaultFormat,
                               List<String> features)
   {
   }

   /**
    * A create or update request. On create, {@code path}, {@code name}, {@code frequency} and
    * {@code to} are required; on update only the fields present change. {@code conditions}
    * replaces the whole condition list and excludes {@code frequency} through {@code timeZone},
    * which describe one condition in short. {@code options} sets the Options tab: only the keys it
    * carries change. {@code folder} is the task folder of a new task, or the folder an existing
    * task is moved to.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record TaskRequest(String name, String path, String scope, String description,
                             Boolean enabled, String frequency, String time, String runAt,
                             List<Integer> weekdays, Integer dayOfMonth, Integer interval,
                             Boolean weekdayOnly, String timeZone, List<String> to,
                             List<String> cc, List<String> bcc, String subject, String message,
                             String format, List<String> bookmarks, List<ConditionSpec> conditions,
                             OptionsSpec options, List<ActionSpec> actions, String folder)
   {
      /** This request with {@code description} and {@code enabled} replaced. */
      TaskRequest with(String description, Boolean enabled) {
         return new TaskRequest(name, path, scope, description, enabled, frequency, time, runAt,
                                weekdays, dayOfMonth, interval, weekdayOnly, timeZone, to, cc, bcc,
                                subject, message, format, bookmarks, conditions, options,
                                actions, folder);
      }

      /** A request without {@code folder}. */
      public TaskRequest(String name, String path, String scope, String description,
                         Boolean enabled, String frequency, String time, String runAt,
                         List<Integer> weekdays, Integer dayOfMonth, Integer interval,
                         Boolean weekdayOnly, String timeZone, List<String> to, List<String> cc,
                         List<String> bcc, String subject, String message, String format,
                         List<String> bookmarks, List<ConditionSpec> conditions,
                         OptionsSpec options, List<ActionSpec> actions)
      {
         this(name, path, scope, description, enabled, frequency, time, runAt, weekdays,
              dayOfMonth, interval, weekdayOnly, timeZone, to, cc, bcc, subject, message, format,
              bookmarks, conditions, options, actions, null);
      }

      /** A request without {@code actions}. */
      public TaskRequest(String name, String path, String scope, String description,
                         Boolean enabled, String frequency, String time, String runAt,
                         List<Integer> weekdays, Integer dayOfMonth, Integer interval,
                         Boolean weekdayOnly, String timeZone, List<String> to, List<String> cc,
                         List<String> bcc, String subject, String message, String format,
                         List<String> bookmarks, List<ConditionSpec> conditions,
                         OptionsSpec options)
      {
         this(name, path, scope, description, enabled, frequency, time, runAt, weekdays,
              dayOfMonth, interval, weekdayOnly, timeZone, to, cc, bcc, subject, message, format,
              bookmarks, conditions, options, null);
      }

      /** A request without {@code options}. */
      public TaskRequest(String name, String path, String scope, String description,
                         Boolean enabled, String frequency, String time, String runAt,
                         List<Integer> weekdays, Integer dayOfMonth, Integer interval,
                         Boolean weekdayOnly, String timeZone, List<String> to, List<String> cc,
                         List<String> bcc, String subject, String message, String format,
                         List<String> bookmarks, List<ConditionSpec> conditions)
      {
         this(name, path, scope, description, enabled, frequency, time, runAt, weekdays,
              dayOfMonth, interval, weekdayOnly, timeZone, to, cc, bcc, subject, message, format,
              bookmarks, conditions, null, null);
      }

      /** A request without {@code conditions} and {@code options}. */
      public TaskRequest(String name, String path, String scope, String description,
                         Boolean enabled, String frequency, String time, String runAt,
                         List<Integer> weekdays, Integer dayOfMonth, Integer interval,
                         Boolean weekdayOnly, String timeZone, List<String> to, List<String> cc,
                         List<String> bcc, String subject, String message, String format,
                         List<String> bookmarks)
      {
         this(name, path, scope, description, enabled, frequency, time, runAt, weekdays,
              dayOfMonth, interval, weekdayOnly, timeZone, to, cc, bcc, subject, message, format,
              bookmarks, null, null, null);
      }
   }

   /**
    * One condition of a task, in the shape the Schedule page's Condition tab builds: its
    * {@code type} (once, daily, weekly, monthly, hourly, chained) and the fields that kind uses.
    * Days of the week are 1 (Sunday) to 7 (Saturday), months 1 to 12, times {@code HH:mm}.
    * A condition read from the server is accepted as it is: the two keys a read adds that a write
    * has no use for ({@code summary}, {@code afterSystem}) are ignored, any other unknown key is
    * refused.
    */
   @JsonIgnoreProperties(value = { "summary", "afterSystem" }, ignoreUnknown = false)
   public record ConditionSpec(String type, String runAt, String time, String timeRange,
                               Integer interval, Boolean weekdayOnly, List<Integer> weekdays,
                               Integer dayOfMonth, Integer weekOfMonth, Integer dayOfWeek,
                               List<Integer> months, String startTime, String endTime,
                               Double everyHours, String after, String afterOwner,
                               String timeZone)
   {
   }

   /**
    * The Options tab of a request: {@code startFrom} and {@code stopOn} (yyyy-MM-dd),
    * {@code deleteIfNotScheduled}, {@code timeZone} (the task's own zone, not the zone of a
    * condition), {@code executeAs} ({@code {type: user|group, name}}) and {@code locale}; also
    * {@code enabled} and {@code description}, the same fields the request has at the top. The
    * keys the request carries are kept as they came, because an option that is present and null
    * is cleared, and one that is absent keeps what the task has.
    */
   public record OptionsSpec(Map<String, Object> values) {
      @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
      public OptionsSpec(Map<String, Object> values) {
         this.values = values == null ? Map.of() : new LinkedHashMap<>(values);
      }

      @Override
      @JsonValue
      public Map<String, Object> values() {
         return values;
      }
   }

   /**
    * One dashboard action of a task, in the shape the Schedule page's Action tab builds: the
    * dashboard ({@code path}, {@code scope}), its {@code bookmarks} (each as {@code name} or
    * {@code name(owner)}, the Schedule page's own label), the creation {@code parameters} and the
    * {@code email}. A list of actions replaces the task's whole list. An action read from the
    * server is accepted as it is: the two keys a read adds that a write has no use for
    * ({@code summary}, {@code delivers}) are ignored, any other unknown key is refused.
    */
   @JsonIgnoreProperties(value = { "summary", "delivers" }, ignoreUnknown = false)
   public record ActionSpec(String type, String path, String scope, List<String> bookmarks,
                            List<ParameterSpec> parameters, EmailSpec email,
                            SaveToDiskSpec saveToDisk, NotificationSpec notification,
                            AlertSpec alert)
   {
      /** An action without {@code saveToDisk}, {@code notification} and {@code alert}. */
      public ActionSpec(String type, String path, String scope, List<String> bookmarks,
                        List<ParameterSpec> parameters, EmailSpec email)
      {
         this(type, path, scope, bookmarks, parameters, email, null, null, null);
      }
   }

   /**
    * The Save to Disk part of a dashboard action: one {@code files} entry for each format saved,
    * and the layout and CSV settings of the saved files. {@code files} replaces the action's
    * whole list ({@code []} turns Save to Disk off); the other fields keep what the action has
    * when they are left out.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record SaveToDiskSpec(List<SaveFileSpec> files, Boolean matchLayout,
                                Boolean expandSelections, Boolean onlyDataComponents,
                                Boolean exportAllTabbedTables, SaveCsvSpec csv)
   {
   }

   /**
    * One file Save to Disk writes: its {@code format} (Excel, PowerPoint, PDF, HTML, PNG, CSV),
    * and where. On a server with server locations the file is named by the {@code location}
    * (its label) and the {@code path} inside it; without server locations {@code path} is the
    * whole path ({@code ftp://} and {@code sftp://} paths log in with {@code username} and
    * {@code password}, or with a {@code secretId} where the server offers secrets). A read gives
    * a placeholder for a stored password, which a write keeps.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record SaveFileSpec(String format, String location, String path, String username,
                              String password, String secretId)
   {
   }

   /**
    * The CSV settings of the CSV files Save to Disk writes: the delimiter, quote and header, and
    * the {@code tables} (assemblies of the dashboard) the CSV file exports, which the Schedule
    * page requires for a CSV file.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record SaveCsvSpec(String delimiter, String quote, Boolean keepHeader,
                             Boolean tabDelimited, List<String> tables)
   {
   }

   /**
    * The Notification of Task Status part of a dashboard action: who is told that the task ran
    * ({@code to}; {@code []} turns it off), whether only when it failed, and whether the message
    * links to the dashboard.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record NotificationSpec(List<String> to, Boolean onlyIfFailed, Boolean includeLink)
   {
   }

   /**
    * The Alert part of a dashboard action: the highlights under which the action runs
    * ({@code []} runs it always). A highlight is named as the dashboard lists it
    * ({@code get_dashboard_schedule_options}, section {@code highlights}).
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record AlertSpec(List<HighlightSpec> highlights) {
   }

   /** One highlight of a dashboard: the assembly it is on and its name. */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record HighlightSpec(String assembly, String highlight) {
   }

   /**
    * The email of a dashboard action: who gets it, its subject and text, the export format and
    * the attachment's options. {@code password} is the zip password; a read gives a placeholder
    * for a stored one, which a write keeps.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record EmailSpec(List<String> to, List<String> cc, List<String> bcc, String subject,
                           String message, String format, String attachmentName,
                           Boolean bundledAsZip, String password, String secretId,
                           Boolean deliverLink, Boolean matchLayout, Boolean expandSelections,
                           Boolean onlyDataComponents, Boolean exportAllTabbedTables,
                           CsvSpec csv)
   {
   }

   /** The CSV settings of a CSV email attachment. */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record CsvSpec(String delimiter, String quote, Boolean keepHeader,
                         Boolean tabDelimited)
   {
   }

   /**
    * One creation parameter of a dashboard action: its {@code type} (string, integer, double,
    * date, time, timeInstant, boolean), whether it is an {@code array}, and its {@code value}
    * (a list for an array), which is a plain value, a {@code variable} or an {@code expression}
    * as {@code valueType} says.
    */
   @JsonIgnoreProperties(ignoreUnknown = false)
   public record ParameterSpec(String name, String type, Boolean array, Object value,
                               String valueType)
   {
   }

   /**
    * A task as the Schedule page shows it. {@code path} through {@code bookmarks} are the first
    * dashboard action's fields, as earlier plugin versions read them; they are absent for a task
    * without a dashboard action. {@code options} is set for a single read and for the task a create or
    * update stores or, as a dry run, would store. {@code editable} is what the page itself lets the
    * caller do; {@code changeable} is what the editor, update and delete routes accept for the task
    * (Bug #83320): {@link ScheduleTaskService#canDeleteTask}, which holds the "Modify By Owner
    * Only" setting. {@code warnings} is set only by an editor create or update (a dry run or the
    * save) that removed something the caller asked for without failing (Bug #83408).
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record TaskView(String name, String owner, boolean ownerIsYou, String folder,
                          boolean enabled, String description, boolean editable,
                          boolean changeable, List<ConditionView> conditions, List<ActionView> actions,
                          StatusView status, OptionsView options, String path, String scope,
                          List<String> schedule, List<String> to, List<String> cc,
                          List<String> bcc, String subject, String message, String format,
                          List<String> bookmarks, List<String> warnings)
   {
      /** This view with {@code folder} replaced. */
      TaskView withFolder(String folder) {
         return new TaskView(name, owner, ownerIsYou, folder, enabled, description, editable,
                             changeable, conditions, actions, status, options, path, scope, schedule, to, cc,
                             bcc, subject, message, format, bookmarks, warnings);
      }

      /** This view with {@code warnings} set; none leaves the answer as it was. */
      TaskView withWarnings(List<String> warnings) {
         return new TaskView(name, owner, ownerIsYou, folder, enabled, description, editable,
                             changeable, conditions, actions, status, options, path, scope, schedule, to, cc,
                             bcc, subject, message, format, bookmarks,
                             warnings == null || warnings.isEmpty() ? null : warnings);
      }
   }

   /**
    * One condition: its kind (once, daily, weekly, monthly, hourly, chained, other), the text the
    * Schedule page shows, and for a chained one the task it waits on ({@code afterOwner} is absent
    * for a system task, whose {@code afterSystem} is true). A single read adds the fields of the
    * kind, named as {@link ConditionSpec} names them, so the answer can be edited and sent back.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record ConditionView(String type, String summary, String after, String afterOwner,
                               Boolean afterSystem, String runAt, String time, String timeRange,
                               Integer interval, Boolean weekdayOnly, List<Integer> weekdays,
                               Integer dayOfMonth, Integer weekOfMonth, Integer dayOfWeek,
                               List<Integer> months, String startTime, String endTime,
                               Double everyHours, String timeZone)
   {
      /** A condition without the fields of its kind. */
      public ConditionView(String type, String summary, String after, String afterOwner,
                           Boolean afterSystem)
      {
         this(type, summary, after, afterOwner, afterSystem, null, null, null, null, null, null,
              null, null, null, null, null, null, null, null);
      }
   }

   /**
    * One action: its kind ({@code dashboard} or the action's class name), the dashboard it
    * exports, and what it delivers ({@code email}, {@code saveToDisk}, {@code notification}). A
    * single read adds, for a dashboard action, the fields of {@link ActionSpec} so the answer
    * can be edited and sent back.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record ActionView(String type, String path, String scope, List<String> delivers,
                            String summary, List<String> bookmarks,
                            List<ParameterSpec> parameters, EmailSpec email,
                            SaveToDiskSpec saveToDisk, NotificationSpec notification,
                            AlertSpec alert)
   {
      /** An action without the fields of a single read. */
      public ActionView(String type, String path, String scope, List<String> delivers,
                        String summary)
      {
         this(type, path, scope, delivers, summary, null, null, null, null, null, null);
      }
   }

   /** The last run's outcome, with the text of the error dialog; times are ISO-8601. */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record RunView(String status, String start, String end, String error) {
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record NextRunView(String status, String start) {
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record StatusView(RunView lastRun, NextRunView nextRun) {
   }

   public record ExecuteAsView(String type, String name) {
   }

   /** The Options tab of a task; the dates are yyyy-MM-dd in the task's time zone. */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record OptionsView(String startFrom, String stopOn, boolean deleteIfNotScheduled,
                             String timeZone, ExecuteAsView executeAs, String locale)
   {
   }

   private static final Logger LOG = LoggerFactory.getLogger(WizScheduleService.class);
   private final WizDashboardAccess access;
   private final ScheduleManager scheduleManager;
   private final ScheduleTaskService scheduleTaskService;
   private final ScheduleService scheduleService;
   private final ScheduleTaskFolderService scheduleTaskFolderService;
   private final WizScheduleViews views;
   private final WizScheduleConditions conditionSpecs;
   private final Environment environment;
}
