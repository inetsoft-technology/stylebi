/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.admin.schedule;

import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.*;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.*;
import java.time.LocalTime;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.web.security.auth.ResourceExistsException;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.tabular.View;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.dep.*;
import inetsoft.util.log.LogLevel;
import inetsoft.web.admin.content.repository.ContentRepositoryTreeService;
import inetsoft.web.admin.content.repository.ResourcePermissionService;
import inetsoft.web.admin.content.repository.model.SelectedAssetModel;
import inetsoft.web.admin.deploy.DeployService;
import inetsoft.web.admin.deploy.DeployUtil;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.presentation.PresentationFormatsSettingsService;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.admin.security.SSOType;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.portal.model.CSVConfigModel;
import inetsoft.web.viewsheet.controller.dialog.EmailDialogController;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.util.comparator.Comparators;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Singleton used for some reusable scheduled task related methods.
 *
 * @since 12.3
 */
@Service
public class ScheduleService {
   /**
    * Creates a new instance of <tt>ScheduleController</tt>.
    *
    * @param analyticRepository the analytic repository.
    * @param scheduleManager    the schedule manager.
    * @param scheduleClient     the schedule client.
    */
   @Autowired
   public ScheduleService(AnalyticRepository analyticRepository,
                          ScheduleManager scheduleManager,
                          ScheduleClient scheduleClient,
                          ScheduleConditionService scheduleConditionService,
                          SecurityProvider securityProvider,
                          DeployService deployService,
                          ResourcePermissionService resourcePermissionService,
                          PresentationFormatsSettingsService formatsSettingsService,
                          SecurityEngine securityEngine,
                          ScheduleTaskFolderService taskFolderService,
                          IndexedStorage indexedStorage,
                          DataSourceRegistry dataSourceRegistry,
                          RenameTransformHandler renameTransformHandler)
   {
      this.analyticRepository = analyticRepository;
      this.scheduleManager = scheduleManager;
      this.scheduleClient = scheduleClient;
      this.scheduleConditionService = scheduleConditionService;
      this.securityProvider = securityProvider;
      this.deployService = deployService;
      this.resourcePermissionService = resourcePermissionService;
      this.formatsSettingsService = formatsSettingsService;
      this.securityEngine = securityEngine;
      this.taskFolderService = taskFolderService;
      this.indexedStorage = indexedStorage;
      this.dataSourceRegistry = dataSourceRegistry;
      this.renameTransformHandler = renameTransformHandler;
   }

   /**
    * Gets the task name with the user principal prepended if security is enabled.
    *
    * @param taskName  the task name
    * @param principal the user principal
    *
    * @return the taskname with the principal name prepended if security enabled
    */
   public String getTaskName(String taskName, Principal principal) {
      return isSecurityEnabled() && !taskName.startsWith(principal.getName() + ":") &&
         !taskName.contains(IdentityID.KEY_DELIMITER) ?
         principal.getName() + ":" + taskName : taskName;
   }

   /**
    * Update the task name
    *
    * @param oldName  the old task name.
    * @param taskName the current task name.
    *
    * @throws Exception if could not get or update task
    */
   public String updateTaskName(String oldName, String taskName, IdentityID owner,
                                Principal principal)
      throws Exception
   {
      oldName = Tool.byteDecode(oldName);
      taskName = resolveTaskId(taskName, owner, principal);

      if(!taskName.equals(oldName)) {
         // Bug #77856, refuse a blank name before the rename is queued for the dependencies
         if(isBlankTaskName(taskName)) {
            throw new Exception(Catalog.getCatalog(principal).getString(
               "em.scheduler.emptyTaskName"));
         }

         String path = scheduleManager.getScheduleTask(oldName).getPath();
         renameTransformHandler.addTransformTask(
            getDependencyInfo(oldName, taskName, path, path, scheduleManager));

         if(renameTask(oldName, taskName, owner, principal)) {
            return taskName;
         }
      }

      return oldName;
   }

   /**
    * The id a task gets when it is saved with a name: the name prefixed with the owner, or with
    * the caller when no owner is given and security is enabled.
    *
    * @param taskName the name, with or without its owner, URL encoded or not.
    * @param owner    the owner of the task, null for the caller.
    */
   public String resolveTaskId(String taskName, IdentityID owner, Principal principal) {
      taskName = Tool.byteDecode(taskName);

      if(owner != null) {
         return taskName.startsWith(owner.convertToKey() + ":") ?
            taskName : owner.convertToKey() + ":" + taskName;
      }

      return getTaskName(taskName, principal);
   }

   /**
    * Checks if the name part of a task id is empty or made only of whitespace. The owner key of
    * an id ({@code name~;~org:task}) contains the key delimiter, the name follows the first
    * colon after it. An id without an owner (security disabled) is the name itself.
    */
   static boolean isBlankTaskName(String taskId) {
      if(taskId == null) {
         return true;
      }

      int delimiter = taskId.indexOf(IdentityID.KEY_DELIMITER);
      int colon = delimiter < 0 ? -1 :
         taskId.indexOf(':', delimiter + IdentityID.KEY_DELIMITER.length());
      String name = colon < 0 ? taskId : taskId.substring(colon + 1);

      return name.trim().isEmpty();
   }

   public static RenameDependencyInfo getDependencyInfo(String oname, String nname,
                                                        String oldFolder, String newFolder,
                                                        ScheduleManager scheduleManager)
   {
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      List<RenameInfo> rinfos = new ArrayList<>();
      AssetEntry oentry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.SCHEDULE_TASK, "/" + oname, null);
      String oldKey = oentry.toIdentifier();
      List<AssetObject> entries = DependencyTransformer.getDependencies(oldKey);
      if(oldFolder == newFolder && oldFolder == null) {
         String path = scheduleManager.getScheduleTask(oname).getPath();
         oldFolder = path;
         newFolder = path;
      }

      if(entries != null && !entries.isEmpty()) {
         RenameInfo rinfo = new RenameInfo(oname, nname, RenameInfo.TASK);
         rinfo.setOldPath(oldFolder);
         rinfo.setNewPath(newFolder);

         for(AssetObject entry : entries) {
            if(entry instanceof AssetEntry && ((AssetEntry) entry).isScheduleTask()) {
               dinfo.addRenameInfo(entry, rinfo);
            }
         }

         rinfos.add(rinfo);
      }

      dinfo.setRenameInfos(rinfos);
      return dinfo;
   }

   /**
    * Update the task name
    *
    * @param oldName  the old task name.
    * @param taskName the current task name.
    *
    * @throws Exception if could not get or update task
    */
   public String updateTaskName(String oldName, String taskName, Principal principal)
      throws Exception
   {
      return updateTaskName(oldName, taskName, null, principal);
   }

   /**
    * Sets a condition on a task.
    *
    * @param taskName the name of the task.
    * @param index    the index of the condition.
    * @param model    the DTO containing the condition definition.
    * @param catalog  the localization catalog.
    * @param task     the task.
    *
    * @return the time range that needs to be rebalanced or {@code null} if none.
    *
    * @throws Exception if the task could not be saved.
    */
   public TimeRange setTaskCondition(String taskName, int index, ScheduleConditionModel model,
                                     Catalog catalog, ScheduleTask task)
      throws Exception
   {
      ScheduleCondition storedCondition = index < 0 || index >= task.getConditionCount() ?
         null : task.getCondition(index);
      return setTaskCondition(taskName, index, model, catalog, task, storedCondition);
   }

   /**
    * Sets a condition on a task.
    *
    * @param taskName        the name of the task.
    * @param index           the index of the condition.
    * @param model           the DTO containing the condition definition.
    * @param catalog         the localization catalog.
    * @param task            the task.
    * @param storedCondition the stored condition that the condition replaces, or {@code null}
    *                        if none. Its balanced time is kept (Bug #77973, it isn't always the
    *                        condition at the index, an earlier condition may have been removed).
    *
    * @return the time range that needs to be rebalanced or {@code null} if none.
    *
    * @throws Exception if the task could not be saved.
    */
   public TimeRange setTaskCondition(String taskName, int index, ScheduleConditionModel model,
                                     Catalog catalog, ScheduleTask task,
                                     ScheduleCondition storedCondition)
      throws Exception
   {
      ScheduleCondition condition = scheduleConditionService.getConditionFromModel(model);
      ScheduleCondition ocondition = null;

      if(index < 0 || index >= task.getConditionCount()) {
         task.addCondition(condition);
      }
      else {
         ocondition = task.getCondition(index);
         task.setCondition(index, condition);
      }

      if(condition instanceof CompletionCondition) {
         String tname = ((CompletionCondition) condition).getTaskName();

         if(isLoop(tname, taskName)) {
            if(index < 0) {
               task.removeCondition(task.getConditionCount() - 1);
            }
            else {
               task.setCondition(index, ocondition);
            }

            throw new MessageException(catalog.getString("common.dependencyCycle"));
         }
      }
      else if(condition instanceof TimeCondition) {
         TimeCondition timeCondition = (TimeCondition) condition;
         TimeCondition oTimeCondition =
            (storedCondition instanceof TimeCondition) ? ((TimeCondition) storedCondition) : null;

         if(timeCondition.getTimeRange() != null) {
            if(oTimeCondition != null &&
               timeCondition.getTimeRange().equals(oTimeCondition.getTimeRange()) &&
               isTimeInRange(oTimeCondition, timeCondition.getTimeRange()))
            {
               // Preserve the existing balanced time only when it falls within the range.
               // If it is outside the range it is still an unbalanced placeholder, so
               // fall through to the else branch to let the TaskBalancer assign a proper slot.
               timeCondition.setHour(oTimeCondition.getHour());
               timeCondition.setMinute(oTimeCondition.getMinute());
               timeCondition.setSecond(oTimeCondition.getSecond());
            }
            else {
               return timeCondition.getTimeRange();
            }
         }
      }

      return null;
   }

   /**
    * Returns true if the condition's hour/minute/second falls within the given time range.
    * Used to detect unbalanced placeholder times (e.g. 01:30 outside a Morning 06:00-12:00 range)
    * so the TaskBalancer can be invoked to assign a proper slot.
    */
   private boolean isTimeInRange(TimeCondition condition, TimeRange range) {
      int h = Math.max(0, condition.getHour());
      int m = Math.max(0, condition.getMinute());
      int s = Math.max(0, condition.getSecond());
      LocalTime time = LocalTime.of(h, m, s);
      LocalTime start = range.getStartTime();
      LocalTime end = range.getEndTime();

      if(start.isBefore(end)) {
         return !time.isBefore(start) && time.isBefore(end);
      }
      else {
         // overnight range (e.g. 18:00 – 06:00): in-range means ≥ start OR < end
         return !time.isBefore(start) || time.isBefore(end);
      }
   }

   /**
    * Return Dependency cycle found or not.
    */
   private boolean isLoop(String task1, String src) {
      ScheduleTask task = scheduleManager.getScheduleTask(task1);

      if(task == null) {
         return false;
      }

      Enumeration<?> enumeration = task.getDependency();

      while(enumeration.hasMoreElements()) {
         String taskName = (String) enumeration.nextElement();

         if(taskName != null && taskName.equals(src)) {
            return true;
         }

         if(isLoop(taskName, src)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Rename the task.
    */
   private boolean renameTask(String oldId, String newId, IdentityID owner, Principal principal)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      Vector<ScheduleTask> allTasks =
         getScheduleTasks(null, null, false, principal);

      if(oldId == null || "".equals(oldId) || newId == null || "".equals(newId)) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      Vector<ScheduleExt> extensions = scheduleManager.getExtensions();
      boolean contained = false;

      for(ScheduleExt extension : extensions) {
         if(extension.containsTask(newId, orgId)) {
            contained = true;
            break;
         }
      }

      if(scheduleManager.getScheduleTask(newId) != null || contained) {
         // Bug #75342, a duplicate name is a conflict (409), not an unexpected server error
         throw new ResourceExistsException(catalog.getString("em.schedule.task.duplicateName"));
      }

      if(!newId.equals(oldId)) {
         if(scheduleManager.hasDependency(allTasks, newId)) {
            throw new MessageException(catalog.getString(
               "em.schedule.task.renameDependency", oldId));
         }
      }

      ScheduleTask currTask = scheduleManager.getScheduleTask(oldId, orgId);

      if(currTask == null) {
         throw new MessageException(catalog.getString(
            "em.scheduler.taskNotFound", oldId));
      }

      // Bug #77284: act on the task resolved in the caller's organization, the raw name may
      // have been matched by the legacy fallback in getScheduleTask() and name another
      // organization's task (quartz job keys are global)
      oldId = currTask.getTaskId();

      if(scheduleManager.hasDependency(allTasks, oldId)) {
         oldId = SUtil.getTaskNameWithoutOrg(oldId);

         throw new MessageException(catalog.getString(
            "em.schedule.task.renameDependency", oldId));
      }

      // Bug #77972, the stored task, the batch action targets of the renamed task are checked
      // against its targets when it's saved, after it was removed
      ScheduleTask storedTask = currTask;

      // Bug #77359, the task is renamed for an owner change, check and save it with the new
      // owner. Change a copy, the stored task is cached and is kept if the check refuses.
      if(owner != null && !owner.equals(currTask.getOwner())) {
         currTask = currTask.clone();
         currTask.setOwner(owner);
      }

      // Bug #77359, #77549, #77863, every refusal of setScheduleTask() (e.g. an owner or a batch
      // action query or a viewsheet action sheet in another organization) is checked before the
      // task is removed, with the stored actions the renamed task is saved with, a refused
      // renamed task would be lost
      scheduleManager.checkReplaceScheduleTask(oldId, newId, currTask, principal);
      scheduleManager.removeScheduleTask(oldId, principal);
      String newName = newId;

      if(currTask.getOwner() != null && owner != null)
      {
         newName = newId.substring(owner.convertToKey().length() + 1);
      }

      currTask.setName(newName);

      // log rename task action
      String actionName = ActionRecord.ACTION_NAME_RENAME;
      String objectType = ActionRecord.OBJECT_TYPE_TASK;
      Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, oldId,
                                      objectType, actionTimestamp, ActionRecord.ACTION_STATUS_FAILURE,
                                      null);

      try {
         String oldPath = currTask.getPath();
         AssetEntry folderEntry = null;

         if(!StringUtils.isEmpty(oldPath)) {
            folderEntry = new AssetEntry( AssetRepository.GLOBAL_SCOPE,
               AssetEntry.Type.SCHEDULE_TASK_FOLDER, oldPath, null);
         }
         else {
            oldPath = null;
         }

         renameTaskBackupPaths(currTask, oldPath, oldId, newId);
         scheduleManager.setScheduleTask(newId, currTask, folderEntry, principal, storedTask);
         taskFolderService.removeTaskFromFolder(oldId, oldPath);
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
         actionRecord.setActionError("new name: " + SUtil.getTaskName(newId));
      }
      catch(Exception ex) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(ex.getMessage() + ", new name: " + newId);
         throw ex;
      }
      finally {
         Audit.getInstance().auditAction(actionRecord, principal);
      }

      return true;
   }

   private void renameTaskBackupPaths(ScheduleTask task, String path, String oid, String nid) {
      int cnt = task.getActionCount();
      String currentOldTask = "/".equals(path) ? oid : path + "/" + oid;
      String currentNewPath = "/".equals(path) ? nid : path + "/" + nid;

      for(int i = 0; i < cnt; i++) {
         ScheduleAction action = task.getAction(i);

         if(!(action instanceof IndividualAssetBackupAction)) {
            continue;
         }

         IndividualAssetBackupAction bAction = (IndividualAssetBackupAction) action;

         for(XAsset asset : bAction.getAssets()) {
            if(!(asset instanceof ScheduleTaskAsset)) {
               continue;
            }

            ScheduleTaskAsset taskAsset = (ScheduleTaskAsset) asset;

            if(Tool.equals(currentOldTask, taskAsset.getTask())) {
               taskAsset.setTask(currentNewPath);
            }
         }
      }
   }

   public void configureAssetFileBackupTask(ScheduleTask assetFileBackupTask) {
      TimeCondition condition = TimeCondition.at(13, 30, 0);
      condition.setInterval(1);
      condition.setHourEnd(1);
      condition.setMinuteEnd(30);
      condition.setSecondEnd(0);

      if(assetFileBackupTask.getConditionCount() == 0) {
         assetFileBackupTask.addCondition(condition);
      }
      else {
         assetFileBackupTask.setCondition(0, condition);
      }

   }

   protected ScheduleTask handleInternalTaskConfiguration(ScheduleTask task, Principal principal)
      throws SecurityException
   {
      if(ScheduleManager.isInternalTask(task.getTaskId()) &&
         !InternalScheduledTaskService.BALANCE_TASKS.equals(task.getTaskId()) &&
         !InternalScheduledTaskService.UPDATE_ASSETS_DEPENDENCIES.equals(task.getTaskId()))
      {
         task = task.clone(); // Clone to preserve the original state of the internal task.
         task.setEditable(securityEngine.checkPermission(
            principal, ResourceType.SCHEDULE_TASK, task.getTaskId(), ResourceAction.WRITE));
      }

      return task;
   }

   public boolean isGroupShare(ScheduleTaskModel task, Principal principal) {
      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);

      if(engine == null) {
         return false;
      }

      return engine.taskHasShareGroupPermission(task.owner(), principal);
   }

   /**
    * Checks if a stored task is shared with the user by the group of its owner.
    */
   public boolean isGroupShareTask(ScheduleTask task, Principal principal) {
      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);

      if(engine == null || task == null) {
         return false;
      }

      return engine.taskHasShareGroupPermission(task.getOwner(), principal);
   }

   /**
    * Keeps the tasks the portal Schedule page lists for a user: the tasks that are the user's own,
    * the data cycle tasks for an administrator, and the tasks shared by the group of their owner,
    * leaving out the internal tasks and the tasks of a backup or batch action.
    *
    * @param taskList  the tasks the user may read, as {@link #getScheduleTaskList} returns them.
    * @param principal the user the portal list is built for.
    *
    * @return the list without the tasks the portal does not show.
    */
   public ScheduleTaskList filterPortalVisible(ScheduleTaskList taskList, Principal principal) {
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      final boolean isAdmin = isSystemAdministratorRole(pId) || isOrgAdministratorRole(pId);

      List<ScheduleTaskModel> filteredList = taskList.tasks().stream()
         .filter(t -> isPortalVisible(t, pId, isAdmin, principal))
         .map(t -> toPortalModel(t, principal))
         .collect(Collectors.toList());
      return ScheduleTaskList.builder()
         .from(taskList)
         .tasks(filteredList)
         .build();
   }

   /**
    * Replaces the stack trace in the status of a failed task with the message a portal user may
    * see (Bug #85247). The Enterprise Manager keeps the full text.
    *
    * @param task      the task model built for a portal user.
    * @param principal the user the model is built for.
    *
    * @return the task model for the portal.
    */
   public ScheduleTaskModel toPortalModel(ScheduleTaskModel task, Principal principal) {
      ScheduleTaskStatusModel status = task.status();

      if(status == null || status.errorMessage() == null) {
         return task;
      }

      String fallback = Catalog.getCatalog(principal).getString("em.task.runStatus");
      String message = PortalTaskErrorMessage.of(status.errorMessage(), fallback);
      return ImmutableScheduleTaskModel.copyOf(task).withStatus(
         ImmutableScheduleTaskStatusModel.copyOf(status).withErrorMessage(message));
   }

   /**
    * Whether the portal Schedule page lists one task for a user; the rule of
    * {@link #filterPortalVisible} for a single task.
    */
   public boolean isPortalVisible(ScheduleTaskModel task, Principal principal) {
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      boolean isAdmin = isSystemAdministratorRole(pId) || isOrgAdministratorRole(pId);
      return isPortalVisible(task, pId, isAdmin, principal);
   }

   private boolean isPortalVisible(ScheduleTaskModel t, IdentityID pId, boolean isAdmin,
                                   Principal principal)
   {
      return isVisibleInPortal(t) &&
         (Objects.equals(pId, t.owner())
            || !Objects.isNull(t.name()) && t.name().contains(DataCycleManager.TASK_PREFIX) && isAdmin
            || isGroupShare(t, principal));
   }

   private boolean isSystemAdministratorRole(IdentityID userName) {
      AuthenticationProvider authentication = securityProvider.getAuthenticationProvider();

      if(authentication.isVirtual()) {
         User user = authentication.getUser(userName);

         if(user != null && user.getRoles() != null) {
            return Arrays.stream(user.getRoles()).anyMatch(securityProvider::isSystemAdministratorRole);
         }
      }

      for(IdentityID str : authentication.getRoles(userName)) {
         if(authentication.isSystemAdministratorRole(str)) {
            return true;
         }
      }

      return false;
   }

   private boolean isOrgAdministratorRole(IdentityID userName) {
      AuthenticationProvider authentication = securityProvider.getAuthenticationProvider();

      for(IdentityID str : authentication.getRoles(userName)) {
         if(authentication.isOrgAdministratorRole(str)) {
            return true;
         }
      }

      return false;
   }

   /**
    * @param taskModel the task model to check
    *
    * @return true if the task should be visible in the portal, false otherwise
    */
   private boolean isVisibleInPortal(ScheduleTaskModel taskModel) {
      String taskName = taskModel.name();

      if(ScheduleManager.isInternalTask(taskName)) {
         return false;
      }

      final IdentityID owner = taskModel.owner();

      if(owner != null && !taskName.startsWith(owner.convertToKey() + ":")) {
         taskName = owner.convertToKey() + ":" + taskName;
      }

      final ScheduleTask scheduleTask = scheduleManager.getScheduleTask(taskName);

      if(scheduleTask != null) {
         return scheduleTask.getActionStream()
            .noneMatch((action) -> action instanceof IndividualAssetBackupAction ||
               action instanceof BatchAction);
      }

      return true;
   }

   /**
    * Gets the schedule tasks for the specified user.
    */
   public Vector<ScheduleTask> getScheduleTasks(String selectString, String filter, boolean loadInternal,
                                                Principal principal)
           throws Exception
   {
      return getScheduleTasks(selectString, filter, null, true, loadInternal, null, principal);
   }

   /**
    * Gets the schedule tasks by task entries.
    *
    * @param selectString  search string.
    * @param filter        filter.
    * @param taskEntries   task entries.
    * @param loadExtension whether load extension task.
    * @param loadInternal
    * @param parent
    * @param principal     user.
    * @return
    * @throws Exception
    */
   private Vector<ScheduleTask> getScheduleTasks(String selectString, String filter,
                                                 AssetEntry[] taskEntries, boolean loadExtension,
                                                 boolean loadInternal, AssetEntry parent, Principal principal)
      throws Exception
   {
      String curOrgID = OrganizationManager.getInstance().getCurrentOrgID(principal);
      Vector<ScheduleTask> matchTasks = taskEntries == null ? scheduleManager.getScheduleTasks(curOrgID) :
         scheduleManager.getScheduleTasks(taskEntries, loadExtension, loadInternal, curOrgID);
      List<ScheduleTask> matchTasks0 = new ArrayList<>();

      if(parent == null) {
         if(!taskFolderService.checkFolderPermission("/", principal, ResourceAction.READ)) {
            return new Vector<>();
         }

         List<String> pathList = matchTasks.stream()
            .map(task -> "/".equals(task.getPath()) ?
               task.getTaskId() : task.getPath() + "/" + task.getTaskId())
            .collect(Collectors.toList());
         List<String> showTaskList = new ArrayList<>();
         applyPermissionForTask(pathList, showTaskList, "/", principal);

         matchTasks0 = matchTasks.stream().filter(task -> {
            String taskPath = "/".equals(task.getPath()) ?
               task.getTaskId() : task.getPath() + "/" + task.getTaskId();

            return showTaskList.indexOf(taskPath) != -1;
         }).collect(Collectors.toList());
      }

      Vector<ScheduleTask> tasks = selectString == null || selectString.isEmpty() ?
         scheduleManager.getScheduleTasks(principal, parent != null ? matchTasks : matchTasks0, curOrgID) :
         getSelectScheduleTasks(parent, selectString, filter, principal);

      for(int i = 0; i < tasks.size(); i++) {
         tasks.set(i, handleInternalTaskConfiguration(tasks.get(i), principal));
      }

      return tasks;
   }

   private void applyPermissionForTask(List<String> pathList, List<String> showTaskList,
                                       String path, Principal principal)
      throws SecurityException
   {
      Map<String, List<String>> folderContents = new HashMap<>();
      ArrayList<String> rootTasks = new ArrayList<>();

      for(String taskPath : pathList) {
         int idx = taskPath.indexOf("/");

         if(idx == -1) {
            rootTasks.add(taskPath);
            continue;
         }

         String folderName = taskPath.substring(0, idx);

         if(folderContents.containsKey(folderName)) {
            folderContents.get(folderName).add(taskPath.substring(idx + 1));
         }
         else {
            List<String> list = new ArrayList<>();
            list.add(taskPath.substring(idx + 1));
            folderContents.put(folderName, list);
         }
      }

      for(String folderName : folderContents.keySet()) {
         String newPath = "/".equals(path) ? folderName : path + "/" + folderName;

         if(!taskFolderService.checkFolderPermission(newPath, principal, ResourceAction.READ)) {
            continue;
         }

         applyPermissionForTask(folderContents.get(folderName), showTaskList, newPath, principal);
      }

      rootTasks.stream()
         .filter(Objects::nonNull)
         .forEach(taskName -> showTaskList.add("/".equals(path) ? taskName : path + "/" + taskName));
   }

   public ScheduleTaskList getScheduleTaskList(String selectStr, String filter,
                                               Principal principal) throws Exception
   {
      return getScheduleTaskList(selectStr, filter, getRootEntry(), principal);
   }

   public ScheduleTaskList getScheduleTaskList(String selectStr, String filter, AssetEntry parentEntry,
                                               Principal principal)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleTaskList.Builder builder = ScheduleTaskList.builder();
      builder.defaultTimeZone(principal);
      String dtfmt = formatsSettingsService.getModel(false).dateTimeFormat();

      if(dtfmt == null) {
         dtfmt = "yyyy-MM-dd HH:mm:ss";
      }

      builder.timeFormat(dtfmt);
      builder.showOwners(isSecurityEnabled());

      Map<String, TaskActivity> taskActivities = getTaskActivities(false);
      AssetEntry[] entries = null;

      if(parentEntry != null) {
         if(!taskFolderService.checkFolderPermission(parentEntry.getPath(),
            principal, ResourceAction.READ))
         {
            return builder.build();
         }

         AssetFolder parentFolder = (AssetFolder)
            indexedStorage.getXMLSerializable(parentEntry.toIdentifier(), null);

         if(parentFolder != null) {
            entries = parentFolder.getEntries();
         }
      }

      // just root folder to load extension task, because the extension tasks are not been store,
      // and do not support move.
      boolean isRootFolder = parentEntry != null && parentEntry.isRoot();
      Vector<ScheduleTask> tasks =
         getScheduleTasks(selectStr, filter, entries, isRootFolder, isRootFolder, parentEntry, principal);

      for(ScheduleTask task : tasks) {
         builder.addTasks(createTaskModel(
            task, taskActivities.get(task.getTaskId()), principal, catalog));
      }

      return builder.build();
   }

   public ScheduleTaskModel createTaskModel(ScheduleTask task, TaskActivity activity,
                                            Principal principal, Catalog catalog) throws Exception
   {
      return ScheduleTaskModel.builder()
         .fromTask(task, activity, catalog, isSecurityEnabled())
         .canDelete(canDeleteTask(task, principal)).build();
   }

   public boolean canDeleteTask(ScheduleTask task, Principal principal) {
      boolean canNotDelete = principal != null &&
         !Tool.equals(principal.getName(), task.getOwner().convertToKey()) &&
         scheduleManager.isDeleteOnlyByOwner(task, principal);
      boolean adminPermission = true;

      try {
         // Go straight to the SecurityProvider instead of through
         // SecurityEngine.checkPermission(..., IdentityID, ...), which additionally requires the
         // principal to be present in SecurityEngine's live-login cache. That cache is keyed by
         // the principal's current identity, so it is not updated when the principal's owning
         // identity is renamed, causing this check to incorrectly report the caller as not
         // logged in even though it holds an active EM WebSocket subscription (Bug #75830).
         adminPermission = securityEngine.getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_USER, task.getOwner().convertToKey(), ResourceAction.ADMIN);
      }
      catch(Exception e) {
         LOG.error("Failed to check permission for delete action", e);
      }

      return adminPermission || !canNotDelete;
   }

   /**
    * Get the select tasks depends on the access permission.
    */
   private Vector<ScheduleTask> getSelectScheduleTasks(AssetEntry parent, String selectStr,
                                                       String filter, Principal principal)
      throws Exception
   {
      Vector<ScheduleTask> vec = new Vector<>();
      String[] taskNames = analyticRepository.getScheduleTasks(principal);
      Catalog catalog = Catalog.getCatalog(principal);

      for(String taskName : taskNames) {
         if(taskCompare(catalog, selectStr, filter, taskName)) {
            ScheduleTask scheduleTask = analyticRepository.getScheduleTask(taskName);

            if(parent == null && !taskFolderService.checkFolderPermission(
               scheduleTask.getPath(), principal, ResourceAction.READ))
            {
               continue;
            }

            vec.addElement(analyticRepository.getScheduleTask(taskName));
         }
      }

      return vec;
   }

   public UsersModel getUsersModel(Principal principal) {
      return getUsersModel(principal, false);
   }

   public UsersModel getUsersModel(Principal principal, boolean em) {
      Map<IdentityID, User> allUsers = new HashMap<>();
      IdentityIDWithLabel[] allowedUsers;
      String currOrgId = OrganizationManager.getInstance().getCurrentOrgID(principal);

      if(Organization.getSelfOrganizationID().equals(((XPrincipal) principal).getOrgId())) {
         String alias = ((XPrincipal) principal).getAlias();
         alias = !Tool.isEmptyString(alias) ? alias : null;
         allowedUsers = new IdentityIDWithLabel[] {
            new IdentityIDWithLabel(IdentityID.getIdentityIDFromKey(principal.getName()), alias) };
      }
      else {
         Arrays.stream(securityProvider.getUsers())
            .filter(u -> Tool.equals(currOrgId, u.getOrgID()))
            .forEach(u -> allUsers.put(u, securityProvider.getUser(u)));

         allowedUsers = allUsers.values().stream()
            .map(u -> new IdentityIDWithLabel(
               u.getIdentityID(), !Tool.isEmptyString(u.getAlias()) ? u.getAlias() : null))
            .filter(u -> securityProvider.checkPermission(
               principal, ResourceType.SECURITY_USER, u.getIdentityID().convertToKey(), ResourceAction.ADMIN))
            .sorted()
            .toArray(IdentityIDWithLabel[]::new);
      }

      Map<IdentityID, Group> allGroups = new HashMap<>();

      Arrays.stream(securityProvider.getGroups())
         .filter(g -> Tool.equals(currOrgId, g.getOrgID()))
         .forEach(g -> allGroups.put(g, securityProvider.getGroup(g)));

      IdentityID[] allowedGroups = allGroups.values().stream()
         .map(Group::getIdentityID)
         .filter(g -> securityProvider.checkPermission(
            principal, ResourceType.SECURITY_GROUP, g.convertToKey(), ResourceAction.ADMIN))
         .sorted()
         .toArray(IdentityID[]::new);

      List<IdentityID> emailUsers = EmailDialogController.getUsers(principal);
      emailUsers.sort(Comparators.comparable());

      Set<Group> emailGroups = emailUsers.stream()
         .map(allUsers::get)
         .filter(Objects::nonNull)
         .flatMap(u -> Arrays.stream(u.getGroups())
            .map(g -> new IdentityID(g, u.getOrganizationID())))
         .map(allGroups::get)
         .filter(Objects::nonNull)
         .collect(Collectors.toSet());

      Set<IdentityID> parentGroups = new HashSet<>();
      Deque<Group> groupStack = new ArrayDeque<>(emailGroups);

      while(!groupStack.isEmpty()) {
         Group group = groupStack.removeLast();

         if(parentGroups.add(new IdentityID(group.getName(), group.getOrganizationID()))) {
            for(String parentGroupName : group.getGroups()) {
               Group parentGroup =
                  allGroups.get(new IdentityID(parentGroupName, group.getOrganizationID()));

               if(parentGroup != null) {
                  groupStack.addLast(parentGroup);
               }
            }
         }
      }

      List<IdentityID> sortedEmailGroups = parentGroups.stream()
         .sorted()
         .toList();

      UsersModel.Builder model = UsersModel.builder()
         .owners(allowedUsers)
         .groups(allowedGroups)
         .emailUsers(emailUsers)
         .emailGroups(sortedEmailGroups)
         .ssoEnable(SSOType.forName(SreeEnv.getProperty("sso.protocol.type")) != SSOType.NONE);

      if(allowedUsers.length > 0) {
         model.adminName(principal.getName());
      }

      return model.build();
   }

   public TaskActivity getActivity(String taskId) {
      return getActivity(taskId, true);
   }

   public TaskActivity getActivity(String taskId, boolean cachePriority) {
      return getTaskActivities(cachePriority).get(taskId);
   }

   private Map<String, TaskActivity> getTaskActivities() {
      return getTaskActivities(true);
   }

   private synchronized Map<String, TaskActivity> getTaskActivities(boolean cachePriority) {
      long start = System.currentTimeMillis();

      // optimization. this method is called a lot (every task). cache it for 2s.
      if(cachePriority && activities != null && start < activitiesTS + activityTimeout) {
         return activities;
      }

      activities = scheduleManager.getScheduleActivities();

      long end = System.currentTimeMillis();
      activitiesTS = end;
      // if it takes a long time to get the list, should increase the timeout otherwise
      // it's meaningless. (42175)
      activityTimeout = Math.max(activityTimeout, (end - start) * 2);
      return activities;
   }

   /**
    * Through the comparison to obtain corresponding tasks.
    */
   private boolean taskCompare(Catalog catalog, String selectStr, String filter,
                               String taskName)
      throws Exception
   {
      boolean running = scheduleClient.isReady();
      TaskActivity activity = getActivity(taskName);
      ScheduleTask task = analyticRepository.getScheduleTask(taskName);
      String lastRunStatus = catalog.getString(
         activity == null || activity.getLastRunStatus() == null ?
            "" : activity.getLastRunStatus()).toLowerCase();
      String nextRunStatus = catalog.getString(
         activity == null || activity.getNextRunStatus() == null ?
            "" : activity.getNextRunStatus()).toLowerCase();
      String enable =
         task == null ? "disable" : (task.isEnabled() ? "true" : "false");

      if("nameFilter".equalsIgnoreCase(filter) &&
         (taskName.toLowerCase()).contains(selectStr))
      {
         return true;
      }
      else if("enabledFilter".equalsIgnoreCase(filter) &&
         enable.contains(selectStr))
      {
         return true;
      }
      else if("lastRunStatusFilter".equalsIgnoreCase(filter) &&
         lastRunStatus.contains(selectStr))
      {
         return true;
      }
      else {
         return "nextRunStatusFilter".equalsIgnoreCase(filter) &&
            nextRunStatus.contains(selectStr) &&
            ("".equals(selectStr) || !"false".equals(enable) && running);
      }

   }

   /**
    * Saves the task with the new information.
    */
   public void saveTask(String taskId, ScheduleTask task, Principal principal)
      throws Exception
   {
      saveTask(taskId, task, principal, true);
   }

   /**
    * Saves the task with the new information.
    * @param  addRecord if need to add action record, if only load and save the task, don't
    * need to insert action record.
    */
   public void saveTask(String taskId, ScheduleTask task, Principal principal, boolean addRecord)
      throws Exception
   {
      // log edit task action
      String actionName = ActionRecord.ACTION_NAME_EDIT;
      String objectType = ActionRecord.OBJECT_TYPE_TASK;
      Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, taskId,
                                      objectType, actionTimestamp,
                                      ActionRecord.ACTION_STATUS_FAILURE, null);

      try {
         String oldPath = task.getPath();
         AssetEntry folderEntry = null;

         if(!StringUtils.isEmpty(oldPath)) {
            folderEntry = new AssetEntry( AssetRepository.GLOBAL_SCOPE,
               AssetEntry.Type.SCHEDULE_TASK_FOLDER, oldPath, null);
         }

         scheduleManager.setScheduleTask(taskId, task, folderEntry, principal);
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
      }
      catch(Exception ex) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(ex.getMessage());
         throw ex;
      }
      finally {
         if(addRecord) {
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }
   }

   /**
    * Get a list of condition names for specific task.
    */
   public String[] getTaskConditionList(ScheduleTask task) {
      String[] conditions = new String[task.getConditionCount()];
      ScheduleCondition condition;

      for(int i = 0; i < task.getConditionCount(); i++) {
         condition = task.getCondition(i);
         conditions[i] = condition.toString();
      }

      return conditions;
   }

   /**
    * Gets the action model from the schedule action.
    */
   public ScheduleActionModel getActionModel(ScheduleAction action, Principal principal, boolean em) {
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleActionModel model = null;
      GeneralActionModel.Builder actionModel = GeneralActionModel.builder();

      if(action instanceof AbstractAction) {
         AbstractAction abstractAction = (AbstractAction) action;
         boolean deliverEnable = abstractAction.getEmails() != null &&
            !abstractAction.getEmails().isEmpty();
         String fromEmail = deliverEnable ? abstractAction.getFrom() : null;

         actionModel
            .label(getTaskActionLabel(action, catalog, principal))
            .notificationEnabled(abstractAction.getNotifications() != null
                                    && !abstractAction.getNotifications().isEmpty())
            .notifications(abstractAction.getNotifications())
            .notifyIfFailed(abstractAction.isNotifyError())
            .link(abstractAction.isLink())
            .deliverLink(abstractAction.isDeliverLink())
            .deliverEmailsEnabled(deliverEnable)
            .fromEmail(fromEmail)
            .to(abstractAction.getEmails())
            .ccAddress(abstractAction.getCCAddresses())
            .bccAddress(abstractAction.getBCCAddresses())
            .subject(abstractAction.getSubject())
            .format(abstractAction.getFileFormat())
            .bundledAsZip(abstractAction.isCompressFile())
            .useCredential(abstractAction.isUseCredential())
            .secretId(abstractAction.isUseCredential() ? abstractAction.getSecretId() : null)
            .password(!abstractAction.isUseCredential() ? abstractAction.getPassword() == null ? null :
                                                          abstractAction.getPassword().isEmpty() ? "" :
                                                          Util.PLACEHOLDER_PASSWORD : null)
            .attachmentName(abstractAction.getAttachmentName())
            .htmlMessage(abstractAction.isMessageHtml())
            .message(abstractAction.getMessage())
            .actionClass("GeneralActionModel");
      }

      if(action instanceof ViewsheetAction) {
         ViewsheetAction viewsheetAction = (ViewsheetAction) action;

         List<String> highlightAssemblies = new ArrayList<>();
         List<String> highlightNames = new ArrayList<>();

         if(viewsheetAction.getAlerts() != null) {
            Arrays.stream(viewsheetAction.getAlerts())
               .forEach(scheduleAlert -> {
                  highlightAssemblies.add(scheduleAlert.getElementId());
                  highlightNames.add(scheduleAlert.getHighlightName());
               });
         }

         List<String> filePaths = Arrays.stream(viewsheetAction.getSaveFormats())
            .mapToObj(viewsheetAction::getFilePath)
            .collect(Collectors.toList());

         List<ServerPathInfoModel> filePathInfos = Arrays.stream(viewsheetAction.getSaveFormats())
            .mapToObj(format -> {
               ServerPathInfo info = viewsheetAction.getFilePathInfo(format);

               if(info != null) {
                  return ServerPathInfoModel.builder()
                     .from(info)
                     .oldFormat(format)
                     .build();
               }
               return null;
            })
            .filter(Objects::nonNull)
            .collect(Collectors.toList());

         actionModel
            .sheet(viewsheetAction.getViewsheet())
            .bookmarks(getBookmarkModels(viewsheetAction, em, principal))
            .saveFormats(Arrays.stream(viewsheetAction.getSaveFormats())
                            .mapToObj(String::valueOf)
                            .toArray(String[]::new))
            .saveToServerEnabled(viewsheetAction.getSaveFormats() != null
                                    && viewsheetAction.getSaveFormats().length > 0)
            .filePaths(filePaths)
            .serverFilePaths(filePathInfos)
            .parameters(scheduleConditionService
                           .getParameterModelList(viewsheetAction.getViewsheetRequest()))
            .emailMatchLayout(viewsheetAction.isMatchLayout())
            .emailExpandSelections(viewsheetAction.isExpandSelections())
            .emailOnlyDataComponents(viewsheetAction.isOnlyDataComponents())
            .exportAllTabbedTables(viewsheetAction.isExportAllTabbedTables())
            .emailLightExport(viewsheetAction.isEmailLightExport())
            .saveMatchLayout(viewsheetAction.isSaveToServerMatch())
            .saveExpandSelections(viewsheetAction.isSaveToServerExpandSelections())
            .saveOnlyDataComponents(viewsheetAction.isSaveToServerOnlyDataComponents())
            .saveExportAllTabbedTables(viewsheetAction.isSaveExportAllTabbedTables())
            .actionType("ViewsheetAction")
            .highlightsSelected(highlightAssemblies.size() > 0)
            .highlightAssemblies(highlightAssemblies)
            .highlightNames(highlightNames)
            .csvExportModel(CSVConfigModel.builder().from(viewsheetAction.getEmailCSVConfig()).build())
            .csvSaveModel(CSVConfigModel.builder().from(viewsheetAction.getSaveCSVConfig()).build());

         model = actionModel.build();
      }
      else if(action instanceof IndividualAssetBackupAction) {
         IndividualAssetBackupAction backupAction = (IndividualAssetBackupAction) action;
         String path = backupAction.getPath();
         ServerPathInfo pathInfo = backupAction.getServerPath();

         if(pathInfo == null) {
            pathInfo = new ServerPathInfo(path);
         }
         else if(path == null) {
            path = pathInfo.getPath();
         }

         ServerPathInfoModel pathInfoModel =
            ServerPathInfoModel.builder().from(pathInfo).build();

         List<SelectedAssetModel> assetModels = backupAction.getAssets()
            .stream()
            .filter(XAsset::exists)
            .map(a -> createSelectedAssetModel(a, catalog))
            .collect(Collectors.toList());

         model = BackupActionModel.builder()
            .label(getTaskActionLabel(action, catalog, principal))
            .backupPathsEnabled(path != null && !path.isEmpty())
            .assets(assetModels)
            .backupPath(Objects.requireNonNull(path))
            .backupServerPath(pathInfoModel)
            .actionType("BackupAction")
            .actionClass("BackupActionModel")
            .build();
      }
      else if(action instanceof BatchAction) {
         BatchAction batchAction = (BatchAction) action;
         List<AddParameterDialogModel> queryParameterModels = new ArrayList<>();
         Map<String, Object> queryParameters = batchAction.getQueryParameters();

         for(String param : queryParameters.keySet()) {
            queryParameterModels.add(
               AddParameterDialogModel.builder()
                  .name(param)
                  .value(new DynamicValueModel(queryParameters.get(param), DynamicValueModel.VALUE))
                  .build());
         }

         List<Map<String, Object>> embeddedParameters = batchAction.getEmbeddedParameters();
         AddParameterDialogModel[][] embeddedParameterModels = new AddParameterDialogModel[embeddedParameters.size()][];

         for(int i = 0; i < embeddedParameters.size(); i++) {
            Map<String, Object> map = embeddedParameters.get(i);
            RepletRequest repletRequest = new RepletRequest();

            for(String paramName : map.keySet()) {
               repletRequest.setParameter(paramName, map.get(paramName));
            }

            embeddedParameterModels[i] =
               scheduleConditionService.getParameterModelList(repletRequest)
                  .toArray(new AddParameterDialogModel[0]);
         }

         model = BatchActionModel.builder()
            .label(getTaskActionLabel(action, catalog, principal))
            .taskName(batchAction.getTaskId())
            .queryEntry(batchAction.getQueryEntry())
            .queryParameters(queryParameterModels.toArray(new AddParameterDialogModel[0]))
            .embeddedParameters(embeddedParameterModels)
            .queryEnabled(batchAction.getQueryEntry() != null)
            .embeddedEnabled(embeddedParameters.size() > 0)
            .actionType("BatchAction")
            .actionClass("BatchActionModel")
            .build();
      }

      return model;
   }

   private SelectedAssetModel createSelectedAssetModel(XAsset xAsset, Catalog catalog) {
      if(xAsset instanceof XDataSourceAsset) {
         String ds = ((XDataSourceAsset) xAsset).getDatasource();
         XDataSource dataSource = dataSourceRegistry.getDataSource(ds);

         if(dataSource != null) {
            return SelectedAssetModel.builder()
               .label(getAssetLabel(xAsset))
               .path(xAsset.getPath())
               .type(DeployUtil.toRepositoryEntryType(xAsset.getType()))
               .typeName(xAsset.getType())
               .typeLabel(getAssetTypeLabel(xAsset.getType(), catalog))
               .user(xAsset.getUser())
               .icon(ContentRepositoryTreeService.getDataSourceIconClass(dataSource.getType()))
               .build();
         }
      }

      return SelectedAssetModel.builder()
         .label(getAssetLabel(xAsset))
         .path(xAsset.getPath())
         .type(DeployUtil.toRepositoryEntryType(xAsset.getType()))
         .typeName(xAsset.getType())
         .typeLabel(getAssetTypeLabel(xAsset.getType(), catalog))
         .user(xAsset.getUser())
         .build();
   }

   private String getAssetLabel(XAsset xAsset) {
      if(xAsset instanceof TableStyleAsset) {
         return ((TableStyleAsset) xAsset).getLabel();
      }
      else if(xAsset instanceof ScheduleTaskAsset) {
         String path = xAsset.getPath();
         int idx = path.indexOf("/");
         String ppath = idx != -1 ? path.substring(0, idx) : null;
         String taskName = idx != -1 ? path.substring(idx + 1) : path;
         String withoutOrg = SUtil.getTaskNameWithoutOrg(taskName);

         return ppath == null ? withoutOrg : ppath + "/" + withoutOrg;
      }
      else if(xAsset instanceof ViewsheetAsset) {
         ViewsheetAsset sheetAsset = (ViewsheetAsset) xAsset;
         String path = sheetAsset.getPath();

         if(sheetAsset.getUser() != null) {
            path = Tool.MY_DASHBOARD + "/" + path;
         }

         return path;
      }
      else if(xAsset instanceof WorksheetAsset) {
         WorksheetAsset worksheetAsset = (WorksheetAsset) xAsset;
         String path = worksheetAsset.getPath();

         if(worksheetAsset.getUser() != null) {
            path = Tool.MY_DASHBOARD + "/" + Tool.WORKSHEET + "/" + path;
         }

         return path;
      }
      else if(xAsset instanceof DashboardAsset) {
         String path = xAsset.getPath();

         if(xAsset.getUser() != null) {
            path = SUtil.MY_DASHBOARD + "/" + path;
         }

         return path;
      }
      else {
         return xAsset.getPath();
      }
   }

   public String getRepletAlias(String sheet, Principal principal) {
      String localizeSheet = SUtil.localize(sheet, principal);

      if(!Tool.equals(localizeSheet, sheet)) {
         return localizeSheet;
      }

      return null;
   }

   private String getAssetTypeLabel(String type, Catalog catalog) {
      if(StringUtils.hasText(type)) {
         return catalog.getString("asset.type." + type);
      }

      return type;
   }

   /**
    * Gets the ScheduleAction from the model.
    */
   public ScheduleAction getActionFromModel(ScheduleActionModel model, ScheduleAction oldAction,
                                            Principal principal,
                                            String linkURI)
      throws Exception
   {
      return getActionFromModel(model, oldAction,
                                oldAction == null ? List.of() : List.of(oldAction), principal,
                                linkURI);
   }

   /**
    * Gets the ScheduleAction from the model.
    *
    * @param oldAction     the stored action that it replaces, or {@code null} if none.
    * @param storedActions all the actions of the stored task. An asset that one of their backup
    *                      actions already holds may be kept.
    */
   public ScheduleAction getActionFromModel(ScheduleActionModel model, ScheduleAction oldAction,
                                            Collection<ScheduleAction> storedActions,
                                            Principal principal, String linkURI)
      throws Exception
   {
      ScheduleAction action = null;

      if(model instanceof GeneralActionModel actionModel) {
         if(Tool.isEmptyString(actionModel.sheet())) {
            return null;
         }

         AbstractAction abstractAction = null;

         if("ViewsheetAction".equals(actionModel.actionType())) {
            ViewsheetAction viewsheetAction = new ViewsheetAction();
            viewsheetAction.setViewsheet(actionModel.sheet());
            List<VSBookmarkInfoModel> bookmarks = Optional.ofNullable(actionModel.bookmarks())
               .orElse(new ArrayList<>());

            if(bookmarks.size() > 0) {
               String[] names = bookmarks.stream()
                  .map(VSBookmarkInfoModel::name)
                  .toArray(String[]::new);
               int[] types = bookmarks.stream()
                  .mapToInt(VSBookmarkInfoModel::type)
                  .toArray();
               IdentityID[] users = bookmarks.stream()
                  .map(VSBookmarkInfoModel::owner)
                  .toArray(IdentityID[]::new);
               viewsheetAction.setBookmarks(names);
               viewsheetAction.setBookmarkTypes(types);
               viewsheetAction.setBookmarkUsers(users);
            }

            final RepletRequest repRequest = viewsheetAction.getViewsheetRequest();

            Arrays.stream(viewsheetAction.getSaveFormats())
               .forEach(format -> viewsheetAction.setFilePath(format, (String) null));

            Arrays.stream(viewsheetAction.getSaveFormats())
               .forEach(format -> viewsheetAction.setFilePath(format, (ServerPathInfo) null));
            Map<Integer, ServerPathInfo> clone = new HashMap<>();

            if(oldAction instanceof ViewsheetAction oldViewsheetAction) {
               clone.putAll(oldViewsheetAction.getFilePathsMap());
            }

            if(Tool.defaultIfNull(actionModel.saveToServerEnabled(), false)) {
               String[] saveFormats = actionModel.saveFormats();
               List<ServerPathInfoModel> serverFilePaths = actionModel.serverFilePaths();
               List<String> filePaths = actionModel.filePaths();
               ServerPathInfo info;

               for(int i = 0; i < saveFormats.length; i++) {
                  int format = Integer.parseInt(saveFormats[i]);
                  ServerPathInfoModel pModel = serverFilePaths.get(i);
                  String password = pModel.password();
                  int oldFormat = pModel.oldFormat();
                  ServerPathInfo oldInfo = clone.get(oldFormat);

                  // Bug #77953, #77958, the editors only get a placeholder for the password of a
                  // server location, use the stored one for a path in the location's folder that
                  // logs in to the same server as the same user
                  if(Util.PLACEHOLDER_PASSWORD.equals(password)) {
                     password = Tool.defaultIfNull(
                        getServerLocationPassword(pModel.path(), pModel.username()), password);
                  }

                  // Bug #77979, only keep the stored password for the server and the user it
                  // was saved for, the user in the path overrides the user name field
                  if(Util.PLACEHOLDER_PASSWORD.equals(password) && oldInfo != null &&
                     isSameLogin(pModel.path(), pModel.username(), oldInfo.getPath(),
                                 oldInfo.getUsername()))
                  {
                     password = oldInfo.getPassword();
                  }

                  // a placeholder that was not resolved is not a password
                  if(Util.PLACEHOLDER_PASSWORD.equals(password)) {
                     password = null;
                  }

                  if(pModel.ftp()) {
                     if(pModel.useCredential()) {
                        info = new ServerPathInfo(pModel);
                     }
                     else {
                        info = new ServerPathInfo(pModel.path(), pModel.username(), password);
                     }
                  }
                  else {
                     info = new ServerPathInfo(pModel.path(), null, null);
                  }

                  viewsheetAction.setFilePath(format, info);
               }
            }

            actionModel.parameters()
               .forEach((AddParameterDialogModel paramModel) ->
                           scheduleConditionService.setParameter(paramModel, repRequest));

            viewsheetAction.setSaveCSVConfig(new CSVConfig(actionModel.csvSaveModel()));
            viewsheetAction.setMatchLayout(
               Tool.defaultIfNull(actionModel.emailMatchLayout(), true));
            viewsheetAction.setExpandSelections(
               Tool.defaultIfNull(actionModel.emailExpandSelections(), false));
            viewsheetAction.setExportAllTabbedTables(actionModel.exportAllTabbedTables());
            viewsheetAction.setSaveToServerMatch(
               Tool.defaultIfNull(actionModel.saveMatchLayout(), true));
            viewsheetAction.setSaveToServerExpandSelections(
               Tool.defaultIfNull(actionModel.saveExpandSelections(), false));
            viewsheetAction.setSaveToServerOnlyDataComponents(
               Tool.defaultIfNull(actionModel.saveOnlyDataComponents(), false));
            viewsheetAction.setSaveExportAllTabbedTables(
               Tool.defaultIfNull(actionModel.saveExportAllTabbedTables(), false));
            viewsheetAction.setOnlyDataComponents(
               Tool.defaultIfNull(actionModel.emailOnlyDataComponents(), false));

            // a client that doesn't know the option must not turn it off
            boolean storedLightExport = oldAction instanceof ViewsheetAction storedAction &&
               Tool.equals(storedAction.getViewsheet(), actionModel.sheet()) &&
               storedAction.isEmailLightExport();
            viewsheetAction.setEmailLightExport(
               Tool.defaultIfNull(actionModel.emailLightExport(), storedLightExport));

            if(Tool.defaultIfNull(actionModel.highlightsSelected(), false) && actionModel.highlightAssemblies() != null)
            {
               List<String> assemblies = actionModel.highlightAssemblies();
               List<String> names = actionModel.highlightNames();
               ScheduleAlert[] alerts = new ScheduleAlert[assemblies.size()];

               for(int i = 0; i < assemblies.size(); i++) {
                  ScheduleAlert alert = new ScheduleAlert();
                  alert.setElementId(assemblies.get(i));
                  assert names != null;
                  alert.setHighlightName(names.get(i));

                  alerts[i] = alert;
               }

               viewsheetAction.setAlerts(alerts);
            }
            else {
               viewsheetAction.setAlerts(null);
            }

            abstractAction = viewsheetAction;
         }

         if(Tool.defaultIfNull(actionModel.notificationEnabled(), false)) {
            abstractAction.setNotifications(actionModel.notifications());
            abstractAction.setNotifyError(actionModel.notifyIfFailed() != null && actionModel.notifyIfFailed());
            abstractAction.setLink(actionModel.link() != null && actionModel.link());
            abstractAction.setLinkURI(Tool.replaceLocalhost(linkURI));
         }
         else {
            abstractAction.setNotifications(null);
            abstractAction.setNotifyError(false);
            abstractAction.setLink(false);
            abstractAction.setLinkURI(null);
         }

         if(Tool.defaultIfNull(actionModel.deliverEmailsEnabled(), false)) {
            boolean showFrom = "true".equals(SreeEnv.getProperty("mail.from.enabled", "false"));

            if(showFrom || StringUtils.hasText(actionModel.fromEmail())) {
               abstractAction.setFrom(actionModel.fromEmail());
            }
            else {
               String[] emails = new String[0];

               try {
                  emails = SUtil.getEmails(IdentityID.getIdentityIDFromKey(principal.getName()));
               } catch(Exception e) {
                  // Do nothing
               }

               boolean useSelf =
                  !"false".equals(SreeEnv.getProperty("em.mail.defaultEmailFromSelf"));
               String userEmail = useSelf && emails.length > 0 ? emails[0] : null;
               String defaultEmail = userEmail != null && !userEmail.isEmpty() ?
                  userEmail : SreeEnv.getProperty("mail.from.address");
               abstractAction.setFrom(defaultEmail);
            }

            abstractAction.setCCAddresses(trimEmailSpaces(actionModel.ccAddress()));
            abstractAction.setBCCAddresses(trimEmailSpaces(actionModel.bccAddress()));

            String attachmentName = actionModel.attachmentName();

            if(attachmentName == null || "".equals(attachmentName)) {
               attachmentName = actionModel.sheet();

               if(attachmentName != null) {
                  int idx = attachmentName.lastIndexOf("^");
                  attachmentName = attachmentName.substring(0, idx);
                  attachmentName = attachmentName.substring(attachmentName.lastIndexOf("^") + 1);
                  attachmentName = attachmentName.replace("/", "_");
                  attachmentName = attachmentName.replace(" ", "_");
               }
            }

            abstractAction.setEmails(trimEmailSpaces(actionModel.to()));
            abstractAction.setSubject(actionModel.subject());
            abstractAction.setFileFormat(actionModel.format());
            abstractAction.setCompressFile(actionModel.bundledAsZip() != null &&
                                              actionModel.bundledAsZip());
            abstractAction.setAttachmentName(attachmentName);
            abstractAction.setMessage(actionModel.message());
            abstractAction.setMessageHtml(actionModel.htmlMessage() != null &&
                                             actionModel.htmlMessage());
            abstractAction.setDeliverLink(actionModel.deliverLink() != null &&
               actionModel.deliverLink());
            abstractAction.setLinkURI(Tool.replaceLocalhost(linkURI));

            if(Boolean.TRUE.equals(actionModel.useCredential())) {
               abstractAction.setUseCredential(true);
               abstractAction.setSecretId(actionModel.secretId());
            }
            else {
               abstractAction.setUseCredential(false);
               String password = actionModel.password();

               if(oldAction instanceof ViewsheetAction oldViewsheetAction &&
                  Util.PLACEHOLDER_PASSWORD.equals(password))
               {
                  password = oldViewsheetAction.getPassword();
               }

               // Bug #77973, a placeholder that was not resolved is not a password
               if(Util.PLACEHOLDER_PASSWORD.equals(password)) {
                  password = null;
               }

               abstractAction.setPassword(password);
            }

            if(abstractAction instanceof ViewsheetAction && "CSV".equals(actionModel.format())) {
               ((ViewsheetAction) abstractAction)
                  .setEmailCSVConfig(new CSVConfig(actionModel.csvExportModel()));
            }
         }
         else {
            abstractAction.setFrom(null);
            abstractAction.setEmails(null);
            abstractAction.setSubject(null);
            abstractAction.setFileFormat(null);
            abstractAction.setCompressFile(false);
            abstractAction.setUseCredential(false);
            abstractAction.setSecretId(null);
            abstractAction.setPassword(null);
            abstractAction.setAttachmentName(null);
            abstractAction.setMessage(null);
            abstractAction.setDeliverLink(false);
         }

         action = abstractAction;
      }
      else if("BackupAction".equals(model.actionType())) {
         BackupActionModel backupActionModel = (BackupActionModel) model;
         IndividualAssetBackupAction backupAction = new IndividualAssetBackupAction();
         // Bug #77862, only the assets the caller adds are checked, keeping or removing a
         // stored asset is always allowed (Bug #77405)
         Set<String> storedAssets = storedActions.stream()
            .filter(IndividualAssetBackupAction.class::isInstance)
            .flatMap(a -> ((IndividualAssetBackupAction) a).getAssets().stream())
            .map(XAsset::toIdentifier)
            .collect(Collectors.toSet());
         backupAction.setAssets(
            deployService.getEntryAssets(backupActionModel.assets(), storedAssets, principal));
         backupAction.setPaths(Tool.defaultIfNull(backupActionModel.backupPathsEnabled(), false) ? backupActionModel
            .backupPath() : null);
         ServerPathInfo oldServerPath = backupAction.getServerPath();

         if(oldAction instanceof IndividualAssetBackupAction oldBackupAction) {
            oldServerPath = oldBackupAction.getServerPath();
         }

         ServerPathInfo newServerPathInfo = Tool.defaultIfNull(backupActionModel.backupPathsEnabled(), false) ?
            new ServerPathInfo(backupActionModel.backupServerPath()) : null;

         // Bug #77979, only keep the stored password for the server and the user it was saved
         // for, and never store a placeholder that isn't resolved
         if(newServerPathInfo != null &&
            Util.PLACEHOLDER_PASSWORD.equals(newServerPathInfo.getPassword()))
         {
            boolean sameLogin = oldServerPath != null &&
               isSameLogin(newServerPathInfo.getPath(), newServerPathInfo.getUsername(),
                           oldServerPath.getPath(), oldServerPath.getUsername());
            newServerPathInfo.setPassword(sameLogin ? oldServerPath.getPassword() : null);
         }

         backupAction.setServerPaths(newServerPathInfo);
         action = backupAction;
      }
      else if("BatchAction".equals(model.actionType())) {
         BatchActionModel batchActionModel = (BatchActionModel) model;
         String targetTaskId = batchActionModel.taskName();

         // Bug #77531, the three internal tasks (asset file backup, task balancer, update
         // assets dependencies) run their action with a null principal and perform no permission
         // check of their own, so only a site admin may point a BatchAction at one of them.
         if(ScheduleManager.isInternalTask(targetTaskId) &&
            !OrganizationManager.getInstance().isSiteAdmin(principal))
         {
            throw new SecurityException(String.format(
               "Unauthorized access to resource \"%s\" by %s", targetTaskId, principal));
         }

         BatchAction batchAction = new BatchAction();
         batchAction.setTaskId(targetTaskId);

         if(batchActionModel.queryEnabled()) {
            batchAction.setQueryEntry(batchActionModel.queryEntry());

            AddParameterDialogModel[] queryParameterModels = batchActionModel.queryParameters();
            Map<String, Object> queryParameters = new LinkedHashMap<>();

            if(queryParameterModels != null) {
               for(AddParameterDialogModel parameter : queryParameterModels) {
                  queryParameters.put(parameter.name(), parameter.value().getValue());
               }
            }

            batchAction.setQueryParameters(queryParameters);
         }
         else {
            batchAction.setQueryEntry(null);
            batchAction.setQueryParameters(new LinkedHashMap<>());
         }

         if(batchActionModel.embeddedEnabled()) {
            AddParameterDialogModel[][] embeddedParameterModels = batchActionModel.embeddedParameters();
            List<Map<String, Object>> embeddedParameters = new ArrayList<>();

            if(embeddedParameterModels != null) {
               for(AddParameterDialogModel[] parameterModels : embeddedParameterModels) {
                  if(parameterModels != null) {
                     Map<String, Object> parametersMap = new LinkedHashMap<>();

                     for(AddParameterDialogModel parameter : parameterModels) {
                        Object value = parameter.value();

                        if(parameter.array()) {
                           value = scheduleConditionService
                              .getParamValueAsArray(parameter.type(), parameter.value().getValue().toString());
                           value = fixDateArrayValue(value, parameter.type());
                        }
                        else if(value instanceof DynamicValueModel) {
                           value = ((DynamicValueModel) value).convertParameterValue();

                           if(DynamicValueModel.VALUE.equals(parameter.value().getType())) {
                              Object val = scheduleConditionService
                                      .getParamValueAsType(parameter.type(), parameter.value());

                              if(value instanceof DynamicParameterValue) {
                                 ((DynamicParameterValue) value).setValue(val);
                              }
                           }
                        }

                        parametersMap.put(parameter.name(), value);
                     }

                     embeddedParameters.add(parametersMap);
                  }
               }
            }

            batchAction.setEmbeddedParameters(embeddedParameters);
         }
         else {
            batchAction.setEmbeddedParameters(new ArrayList<>());
         }

         action = batchAction;
      }

      return action;
   }

   // For date and timeInstant type values as array, their values will the same type(java.util.date)
   // so it will change to timeInstant time when using Tool.getDataString, so we should change date
   // to java.sql.date to split them using right type.
   private Object fixDateArrayValue(Object value, String type) {
      if(value instanceof Object[]) {
         Object[] array = (Object[]) value;

         if(array != null) {
            if(Tool.DATE.equals(type)) {
               for(int i = 0; i < array.length; i++) {
                  if(array[i] instanceof java.util.Date) {
                     java.util.Date odate = (java.util.Date) array[i];
                     array[i] = new java.sql.Date(odate.getTime());
                  }
               }
            }
            else if(Tool.TIME.equals(type)) {
               for(int i = 0; i < array.length; i++) {
                  if(array[i] instanceof java.util.Date) {
                     java.util.Date odate = (java.util.Date) array[i];
                     array[i] = new java.sql.Time(odate.getTime());
                  }
               }
            }
         }
      }

      return value;
   }

   private String trimEmailSpaces(String emails) {
      return emails == null ? emails : emails.replaceAll(",\\s+", ",");
   }

   /**
    * Get the bookmark models from the action.
    */
   private List<VSBookmarkInfoModel> getBookmarkModels(ViewsheetAction action, boolean em,
                                                       Principal principal)
   {
      ArrayList<VSBookmarkInfoModel> bookmarks = new ArrayList<>();
      String[] names = action.getBookmarks();
      int[] types = action.getBookmarkTypes();
      IdentityID[] owners = action.getBookmarkUsers();

      if(types != null) {
         for(int i = 0; i < names.length; i++) {
            IdentityID owner = getBookmarkOwner(owners[i], names[i], principal);
            bookmarks.add(VSBookmarkInfoModel.builder()
                  .name(names[i])
                  .owner(owner)
                  .type(types[i])
                  .label(getBookmarkLabel(names[i], owner, em))
                  .build());
         }
      }

      return bookmarks;
   }

   private IdentityID getBookmarkOwner(IdentityID originalOwner, String name, Principal principal) {
      if(!VSBookmark.HOME_BOOKMARK.equals(name)) {
         return originalOwner;
      }

      return IdentityID.getIdentityIDFromKey(principal.getName());
   }

   private String getBookmarkLabel(String bkName, IdentityID owner, boolean em) {
      return bkName + "(" + (em ? owner.getName() : VSUtil.getUserAlias(owner)) + ")";
   }

   /**
    * Get the bookmark model from the bookmark info.
    */
   public VSBookmarkInfoModel getBookmarkModel(VSBookmarkInfo info, boolean em) {
      return VSBookmarkInfoModel.builder()
         .name(info.getName())
         .owner(info.getOwner())
         .type(info.getType())
         .label(info.getName() + "(" + (em ? info.getOwner().name : VSUtil.getUserAlias(info.getOwner())) + ")")
         .build();
   }

   /**
    * Get a list of action names for specific task.
    */
   public String[] getTaskActionList(ScheduleTask task, Catalog catalog,
                                     Principal principal)
   {
      ScheduleAction action;
      String[] actions = new String[task.getActionCount()];

      for(int i = 0; i < task.getActionCount(); i++) {
         action = task.getAction(i);
         actions[i] = getTaskActionLabel(action, catalog, principal);
      }

      return actions;
   }

   public String getTaskActionLabel(ScheduleAction action, Catalog catalog, Principal principal) {
      String label = action.toString();

      if(action instanceof BatchAction) {
         int idx = label.indexOf(":") + 2; // remove the prefix
         label = catalog.getString(label.substring(0, idx)) +
            SUtil.localize(label.substring(idx), principal);
      }
      else if(action instanceof ViewsheetAction) {
         int idx = label.indexOf(":") + 2; // remove the prefix
         String prefix = catalog.getString(label.substring(0, idx));
         String folder = null;
         String vsName = null;
         String fullName = label.substring(idx);

         if(fullName.contains("/")) {
            folder = fullName.substring(0, fullName.lastIndexOf("/"));
            vsName = fullName.substring(fullName.lastIndexOf("/") + 1);
         }
         else {
            vsName = fullName;
         }

         AssetRepository assetRepository = AssetUtil.getAssetRepository(false);
         String vsId = ((ViewsheetAction) action).getViewsheet();

         if(vsId != null) {
            try {
               AssetEntry vs = assetRepository.getAssetEntry(AssetEntry.createAssetEntry(vsId));
               vsName = Tool.isEmptyString(vs.getAlias()) ? vsName : vs.getAlias();
            }
            catch(Exception ignore) {
            }
         }

         folder = folder != null ? SUtil.localize(folder, principal) : "";
         label = Tool.buildString(prefix, Tool.isEmptyString(folder) ? "" : folder + "/", vsName);
      }
      else if(action instanceof IndividualAssetBackupAction) {
         label = catalog.getString(label);
      }

      return label;
   }

   /**
    * Check if security is enabled.
    */
   public boolean isSecurityEnabled() {
      try {
         return !securityProvider.isVirtual();
      }
      catch(Exception ex) {
         LOG.error("Failed to get security provider", ex);
         return false;
      }
   }

   /**
    * Check permission of report toolbar.
    */
   public boolean checkPermission(Principal principal, ResourceType type, String resource) {
      boolean permission = false;

      try {
         permission = securityEngine.checkPermission(principal, type, resource, ResourceAction.READ);
      }
      catch(Exception e) {
         LOG.error("Failed to check permission on {} for user {}", resource, principal, e);
      }

      return permission;
   }

   /**
    * Get all the viewsheets under the entry on the user.
    */
   public void getViewsheets(AssetRepository engine, AssetEntry entry,
                             Principal user, List<AssetEntry> list) throws Exception
   {
      if(entry == null) {
         return;
      }

      // @by stephenwebster, For Bug #1615
      // Implement a different engine method to retrieve list of assets faster
      // taking advantage of the new DirectoryIndexedStorage.
      list.addAll(Arrays.asList(
         engine.getAllEntries(entry, user, ResourceAction.READ, new AssetEntry.Selector(
            AssetEntry.Type.VIEWSHEET))));
   }

   /**
    * Get viewsheets, use to display in viewsheet action.
    */
   public AssetEntry[] getViewsheets(Principal principal) throws Exception {
      List<AssetEntry> result = new ArrayList<>();
      AssetRepository assetRepository = AssetUtil.getAssetRepository(false);
      AssetEntry[] roots = {
         (principal != null) ? new AssetEntry(AssetRepository.USER_SCOPE,
                                              AssetEntry.Type.REPOSITORY_FOLDER, "/",
                                              IdentityID.getIdentityIDFromKey(principal.getName())) : null,
         new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                        AssetEntry.Type.REPOSITORY_FOLDER, "/", null)
      };

      for(AssetEntry root : roots) {
         getViewsheets(assetRepository, root, principal, result);
      }

      Collections.sort(result);

      return result.toArray(new AssetEntry[0]);
   }

   public void removeScheduledTask(String selectStr, String filter, String taskName,
                                   Principal principal) throws Exception
   {
      taskName = Tool.byteDecode(taskName);
      Vector<ScheduleTask> allTasks = getScheduleTasks(selectStr, filter, false, principal);
      deleteTask(taskName, principal, allTasks);
   }

   /*
    * Delete a task.
    */
   private synchronized void deleteTask(String taskName, Principal principal,
                                        Vector<ScheduleTask> allTasks)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleTask taskToDelete = scheduleManager.getScheduleTask(
         taskName, OrganizationManager.getInstance().getCurrentOrgID(principal));

      // Bug #77284: the task must resolve in the caller's organization, otherwise the raw name
      // would reach removeScheduleTask() without a permission check on the task
      if(taskToDelete == null) {
         throw new MessageException(catalog.getString(
            "em.scheduler.taskNotFound", SUtil.getTaskNameWithoutOrg(taskName)));
      }

      // use the resolved task id from here on, the raw name may have been matched by the legacy
      // fallback in getScheduleTask() and name a different quartz job (another org's task)
      taskName = taskToDelete.getTaskId();
      final String finalName = taskName;

      if(!ScheduleManager.hasTaskPermission(taskToDelete.getOwner(), principal, ResourceAction.DELETE)) {
         throw new SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", taskName, principal));
      }

      String dependant = scheduleManager.findDependant(allTasks, taskName);
      final String blocker = dependant;
      auditTaskDelete(taskName, principal, () -> {
         if(blocker != null) {
            throw new MessageException(catalog.getString(
               "em.schedule.task.removeDependencyOn", SUtil.getTaskNameWithoutOrg(finalName),
               SUtil.getTaskNameWithoutOrg(blocker)));
         }

         scheduleManager.removeScheduleTask(finalName, principal);
      });
   }

   /**
    * Runs the removal of a schedule task and writes the Modification History record (task /
    * delete) for it, the one record the Schedule page writes. Every path that deletes a task
    * on behalf of a user goes through here so that the record cannot be forgotten. The record
    * is a failure when the removal throws; the exception is rethrown. A failing audit never
    * replaces the outcome of the removal.
    *
    * @param taskId    the id of the task, owner included.
    * @param principal the user that deletes the task.
    * @param removal   removes the task, or refuses to.
    */
   public static void auditTaskDelete(String taskId, Principal principal, TaskRemoval removal)
      throws Exception
   {
      long time = System.currentTimeMillis();

      try {
         removal.run();
      }
      catch(Exception ex) {
         writeDeleteAudit(taskId, principal, time, false, ex.getMessage());
         throw ex;
      }

      writeDeleteAudit(taskId, principal, time, true, null);
   }

   /**
    * Writes the failure record of a task delete that was refused before anything was removed.
    */
   public static void auditTaskDeleteRefused(String taskId, Principal principal, String error) {
      writeDeleteAudit(taskId, principal, System.currentTimeMillis(), false, error);
   }

   private static void writeDeleteAudit(String taskId, Principal principal, long time,
                                        boolean success, String error)
   {
      try {
         ActionRecord actionRecord = new ActionRecord(
            SUtil.getUserName(principal), ActionRecord.ACTION_NAME_DELETE, taskId,
            ActionRecord.OBJECT_TYPE_TASK, new Timestamp(time),
            success ? ActionRecord.ACTION_STATUS_SUCCESS : ActionRecord.ACTION_STATUS_FAILURE,
            error);
         Audit.getInstance().auditAction(actionRecord, principal);
      }
      catch(Exception ex) {
         LOG.warn("Failed to audit the delete of schedule task {}", taskId, ex);
      }
   }

   /** Removes a schedule task, see {@link #auditTaskDelete}. */
   @FunctionalInterface
   public interface TaskRemoval {
      void run() throws Exception;
   }

   /**
    * Reports whether the scheduler is reachable, without attempting a run/stop -- lets a caller
    * (e.g. {@code AdminScheduleGateway}) distinguish "scheduler not running" from other failures
    * up front instead of parsing the localized message {@link #runScheduledTask}/{@link
    * #stopScheduledTask} throw for that same condition.
    */
   public boolean isSchedulerReady() {
      return scheduleClient.isReady();
   }

   /**
    * Refuses what {@link #runScheduledTask} refuses before it asks the scheduler to do anything
    * (a task that does not resolve in the caller's organization, no read right on the task's
    * owner, a scheduler that is not started, a disabled task), with the same exception and text,
    * and does not ask the scheduler to do anything or write an audit record. Lets a caller show
    * what "Run Now" would do before it is done. The refusals are the ones of
    * {@link #resolveRunOrStopTask} and {@link #runRefusal}, which {@link #runScheduledTask} uses
    * too.
    */
   public void checkRunNow(String taskName, Principal principal) throws Exception {
      checkRunNow(taskName, principal, false);
   }

   /**
    * @param audit true to write the failure record that {@link #runScheduledTask} writes for the
    *              refusals of {@link #runRefusal} (not for a task that does not resolve or is not
    *              readable, which {@link #runScheduledTask} does not audit either). For a caller
    *              whose own run is unreachable once this check refuses, so that the refused
    *              attempt is recorded once, as the Schedule page's Run Now records it.
    */
   public void checkRunNow(String taskName, Principal principal, boolean audit) throws Exception {
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleTask task = resolveRunOrStopTask(Tool.byteDecode(taskName), principal, catalog);
      RunRefusal refusal = runRefusal(task, catalog);

      if(refusal != null) {
         if(audit) {
            auditRunRefused(task, principal, refusal.message());
         }

         throw new MessageException(refusal.message(), LogLevel.INFO, refusal.dumpException());
      }
   }

   /**
    * Resolves the task a Run Now or a Stop Now is for: it must resolve in the caller's
    * organization, otherwise the raw name would be passed to the global quartz scheduler and could
    * run or stop another organization's task, and the caller must be allowed to read its owner's
    * tasks.
    */
   private ScheduleTask resolveRunOrStopTask(String taskName, Principal principal,
                                             Catalog catalog)
      throws Exception
   {
      String currentOrgID = OrganizationManager.getInstance().getCurrentOrgID(principal);
      ScheduleTask task = scheduleManager.getScheduleTask(taskName, currentOrgID);

      if(task == null) {
         throw new MessageException(catalog.getString(
            "em.scheduler.taskNotFound", SUtil.getTaskNameWithoutOrg(taskName)));
      }

      if(!ScheduleManager.hasTaskPermission(task.getOwner(), principal, ResourceAction.READ)) {
         throw new SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", task.getTaskId(), principal));
      }

      return task;
   }

   /**
    * Why a resolved task cannot be started now, or null when it can: the scheduler is not started
    * or the task is disabled.
    */
   private RunRefusal runRefusal(ScheduleTask task, Catalog catalog) {
      if(!scheduleClient.isReady()) {
         return new RunRefusal(catalog.getString("em.scheduler.notStarted"), false);
      }

      if(!task.isEnabled()) {
         return new RunRefusal(
            catalog.getString("em.scheduler.startDisabledTask",
                              SUtil.getTaskNameWithoutOrg(task.getTaskId())),
            true);
      }

      return null;
   }

   private record RunRefusal(String message, boolean dumpException) {
   }

   /**
    * Writes the failure record of a Run Now that was refused, best effort: a failing audit never
    * replaces the refusal.
    */
   private static void auditRunRefused(ScheduleTask task, Principal principal, String message) {
      try {
         ActionRecord actionRecord = SUtil.getActionRecord(
            principal, ActionRecord.ACTION_NAME_RUN, task.getTaskId(),
            ActionRecord.OBJECT_TYPE_TASK);
         actionRecord.setObjectUser(task.getOwner() == null ? null : task.getOwner().name);
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(message);
         Audit.getInstance().auditAction(actionRecord, principal);
      }
      catch(Exception ex) {
         LOG.warn("Failed to audit the refused run of schedule task {}", task.getTaskId(), ex);
      }
   }

   /**
    * Writes the failure record of a Run Now that was refused before {@link #runScheduledTask}
    * was called, as {@link #checkRunNow(String, Principal, boolean)} does. Writes nothing when
    * the run is not refused, the task does not resolve in the caller's organization or the
    * caller may not read it.
    */
   public void auditRunRefused(String taskName, Principal principal) {
      try {
         checkRunNow(taskName, principal, true);
      }
      catch(Exception ignore) {
         // the refusal itself is returned by the caller, only the record is written here
      }
   }

   public void runScheduledTask(String taskName, Principal principal)
      throws Exception
   {
      taskName = Tool.byteDecode(taskName);
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleTask task = resolveRunOrStopTask(taskName, principal, catalog);

      // use the resolved task id from here on, the raw name may have been matched by the legacy
      // fallback in getScheduleTask() and name a different quartz job (another org's task)
      String taskId = task.getTaskId();
      RunRefusal refusal = runRefusal(task, catalog);
      String errorMsg = refusal == null ? null : refusal.message();
      boolean dumpException = refusal == null || refusal.dumpException();

      if(refusal == null) {
         String taskNameWithoutOrg = SUtil.getTaskNameWithoutOrg(taskId);
         String taskNameForLog = SUtil.getTaskNameForLogging(taskId);
         MDC.put("SCHEDULE_TASK", taskNameForLog);

         try {
            scheduleClient.runNow(taskId);
         }
         catch(Throwable ex) {
            LOG.debug("Failed to run task {}: {}", taskNameForLog, ex.getMessage(), ex);
            errorMsg = catalog.getString("em.scheduler.startFailed", taskNameWithoutOrg);
         }

         MDC.remove("SCHEDULE_TASK");
      }

      // log run task action
      if(errorMsg != null) {
         auditRunRefused(task, principal, errorMsg);

         throw new MessageException(errorMsg, LogLevel.INFO, dumpException);
      }
      else {
         String actionName = ActionRecord.ACTION_NAME_RUN;
         String objectType = ActionRecord.OBJECT_TYPE_TASK;
         ActionRecord actionRecord =
            SUtil.getActionRecord(principal, actionName, taskId, objectType);
         actionRecord.setObjectUser(task.getOwner().name);

         try {
            Thread.sleep(3000);
         }
         catch(Exception ignore) {
         }

         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
         actionRecord.setActionError(catalog.getString("em.task.runStatus"));
         Audit.getInstance().auditAction(actionRecord, principal);
      }

      // Move this code to JobCompletionListener, since the success/failure of a task execution also
      // depends on the run time exception/error when running the task.
      //Add finish audit for action.
//      actionName = ActionRecord.ACTION_NAME_FINISH;
//      TaskActivity activity = getActivity(taskName);
//      actionTimestamp =
//         new java.sql.Date(new java.util.Date(activity.getLastRunEnd()).getTime());
//      finishActionRecord = new ActionRecord(sessionId, actionName, taskName, objectType,
//                                            actionTimestamp, "", null);
//
//      finishActionRecord.setActionStatus(
//         isSuccess ? ActionRecord.ACTION_STATUS_SUCCESS : ActionRecord.ACTION_STATUS_FAILURE);
//      finishActionRecord.setActionError(
//         isSuccess ? catalog.getString("em.task.runStatus") : errorMsg);
//
//      if(auditDAO != null) {
//         finishActionRecord.executeInsert(auditDAO);
//      }
   }

   public void stopScheduledTask(String taskName, Principal principal)
      throws Exception
   {
      taskName = Tool.byteDecode(taskName);
      Catalog catalog = Catalog.getCatalog(principal);
      String errorMsg = null;
      ScheduleTask task = resolveRunOrStopTask(taskName, principal, catalog);

      // use the resolved task id from here on, the raw name may have been matched by the legacy
      // fallback in getScheduleTask() and name a different quartz job (another org's task)
      String taskId = task.getTaskId();

      if(!scheduleClient.isReady()) {
         errorMsg = catalog.getString("em.scheduler.notStarted");
      }
      else {
         if(!task.isEnabled()) {
            errorMsg = catalog.getString("em.scheduler.stopDisabledTask", taskId);
         }
         else {
            try {
               scheduleClient.stopNow(taskId);
            }
            catch(Throwable ex) {
               LOG.debug("Failed to stop task {}: {}", taskId, ex.getMessage(), ex);
               errorMsg = catalog.getString("em.scheduler.stopFailed", taskId);
            }
         }
      }

      if(errorMsg != null) {
         throw new Exception(errorMsg);
      }
      else {
         try {
            Thread.sleep(3000);
         }
         catch(Exception ignore) {
         }
      }
   }

   /**
    * Gets the tasks to export. Every task must resolve in the caller's organization and be
    * visible to the caller, otherwise the export is rejected.
    *
    * @param taskNames the names of the tasks to export.
    * @param principal the user exporting the tasks.
    *
    * @return the tasks to export.
    */
   public List<ScheduleTask> getExportTasks(String[] taskNames, Principal principal)
      throws SecurityException
   {
      String currentOrgID = OrganizationManager.getInstance().getCurrentOrgID(principal);
      Catalog catalog = Catalog.getCatalog(principal);
      List<ScheduleTask> tasks = new ArrayList<>();

      for(String taskName : taskNames) {
         ScheduleTask task = scheduleManager.getScheduleTask(taskName, currentOrgID);

         if(task == null) {
            throw new MessageException(catalog.getString(
               "em.scheduler.taskNotFound", SUtil.getTaskNameWithoutOrg(taskName)));
         }

         if(!canExportTask(task, principal)) {
            throw new SecurityException(String.format(
               "Unauthorized access to resource \"%s\" by %s", taskName, principal));
         }

         tasks.add(task);
      }

      return tasks;
   }

   /**
    * Determines if a task may be exported by a user. This is the same check that is used to
    * determine if the task is shown in the user's task list.
    */
   public boolean canExportTask(ScheduleTask task, Principal principal) {
      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);
      return engine != null && engine.hasTaskPermission(task, principal);
   }

   public void exportScheduledTasks(List<ScheduleTask> tasks, OutputStream output) {
      PrintWriter writer = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
      writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
      writer.write("<schedule>");

      for(ScheduleTask task : tasks) {
         task.writeXML(writer);
      }

      writer.write("<timeRanges>");
      TimeRange.getTimeRanges().stream().forEach(range -> range.writeXML(writer));
      writer.write("</timeRanges>");

      writer.write("</schedule>");
      writer.flush();
   }

   /**
    * Gets the root asset entry.
    *
    * @return the root entry.
    */
   private AssetEntry getRootEntry() {
      return new AssetEntry(
              AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
              "/", null);
   }

   public TaskListModel checkScheduledTaskDependency(ScheduleTaskModel[] taskList, String selectString, String filter,
                                                     Principal principal)
      throws Exception
   {
      TaskListModel.Builder builder = TaskListModel.builder();
      Vector<ScheduleTask> allTasks = getScheduleTasks(selectString, filter, true, principal);

      for(ScheduleTaskModel task: taskList) {
         if(this.scheduleManager.hasDependency(allTasks, task.name())) {
            builder.addTaskNames(SUtil.getTaskNameWithoutOrg(task.name()));
         }
      }

      return builder.build();
   }

   public TaskListModel checkScheduleFolderDependency(TaskListModel model, Principal principal)
      throws Exception
   {
      TaskListModel.Builder builder = TaskListModel.builder();
      Vector<ScheduleTask> allTasks = getScheduleTasks("", "", true, principal);

      for(String folderPath: model.taskNames()) {
         // Bug #77906, skip a folder without the DELETE that folder/remove checks per path, before
         // reading it, so the answer doesn't depend on which folders exist or what is in them.
         // A multi-selection may hold such paths; folder/remove reports them itself.
         if(!taskFolderService.checkFolderPermission(folderPath, principal, ResourceAction.DELETE)) {
            continue;
         }

         AssetEntry taskEntry = taskFolderService.getFolderEntry(folderPath);

         checkScheduledTaskDependency0(allTasks, builder, taskEntry);
      }

      return builder.build();
   }

   private void checkScheduledTaskDependency0(Vector<ScheduleTask> allTasks,
                                              TaskListModel.Builder builder,
                                              AssetEntry folderEntry) throws Exception
   {
      if(!folderEntry.isScheduleTaskFolder()) {
         return;
      }

      AssetFolder taskFolder = taskFolderService.getTaskFolder(folderEntry.toIdentifier());

      // Bug #77906, a missing folder has no dependents. Don't fail, so a missing path and an
      // existing one without dependents get the same answer.
      if(taskFolder == null) {
         return;
      }

      AssetEntry[] entries = taskFolder.getEntries();

      for(AssetEntry entry : entries) {
         if(entry.isScheduleTaskFolder()) {
            checkScheduledTaskDependency0(allTasks, builder, entry);
         }
         else {
            if(this.scheduleManager.hasDependency(allTasks, entry.getName())) {
               builder.addTaskNames(SUtil.getTaskNameWithoutOrg(entry.getName()));
            }
         }
      }
   }

   public void removeScheduleItems(ScheduleTaskModel[] tasks, Optional<String> selectStr,
                                   Optional<String> filter, Principal principal)
      throws Exception
   {
      for(ScheduleTaskModel task : tasks) {
         String taskName = task.name().startsWith(task.owner().name) ? task.name() : task.owner().convertToKey() + ":" + task.name();
         removeScheduledTask(selectStr.orElse(""), filter.orElse(""), taskName, principal);
      }
   }

   public void removeScheduleFolders(TaskListModel model, Principal principal) throws Exception {
      removeScheduleFolders(model, principal, null);
   }

   public void removeScheduleFolders(TaskListModel model, Principal principal,
                                     TaskRemoveResult result)
      throws Exception
   {
      List<String> noPermissionPaths = new ArrayList<>();
      List<String> allowedPaths = new ArrayList<>();
      boolean deleted = false;

      // Bug #78321, check every selected path before deleting anything. Deleting a folder
      // removes the permissions of its whole subtree, so a selected descendant checked after
      // its ancestor was deleted would inherit nothing and be reported as unauthorized.
      for(String folderPath : model.taskNames()) {
         if(taskFolderService.checkFolderPermission(folderPath, principal, ResourceAction.DELETE)) {
            allowedPaths.add(folderPath);
         }
         else {
            noPermissionPaths.add(folderPath);
         }
      }

      for(String folderPath : allowedPaths) {
         AssetEntry taskEntry = taskFolderService.getFolderEntry(folderPath);
         String actionName = ActionRecord.ACTION_NAME_DELETE;
         String objectName = "Tasks/" + taskEntry.getPath();
         String objectType = AssetEventUtil.getObjectType(taskEntry);
         Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
         ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, objectName,
                                                      objectType, actionTimestamp,
                                                      ActionRecord.ACTION_STATUS_SUCCESS,
                                                      null);

         try {
            removeScheduledTasks0(taskEntry, principal);
            deleted = true;
         }
         catch(Exception exception) {
            if(exception instanceof ConfirmException) {
               actionRecord = null;
            }

            if(actionRecord != null) {
               actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
               actionRecord.setActionError(exception.getMessage());
            }

            throw new MessageException(exception.getMessage());
         }
         finally {
            if(actionRecord != null) {
               Audit.getInstance().auditAction(actionRecord, principal);
            }
         }
      }

      if(result != null) {
         result.setRefresh(deleted);
      }

      if(!noPermissionPaths.isEmpty()) {
         String msg = String.format(
            "Unauthorized access to resource(s) \"%s\" by user %s.",
            String.join(", ", noPermissionPaths), principal.getName());

         if(result != null) {
            result.setErrorMessage(msg);
         }
         else {
            throw new SecurityException(msg);
         }
      }
   }

   public void removeScheduledTasks0(AssetEntry folderEntry, Principal principal) throws Exception {
      AssetFolder taskFolder = taskFolderService.getTaskFolder(folderEntry.toIdentifier());

      // Bug #78218, the folder may already be gone - either an earlier path in the same
      // request's loop already deleted it recursively (as part of deleting its own ancestor
      // folder), or it was already removed before this request started. Either way, the
      // caller's goal (folder absent) is already satisfied, so treat it as already handled
      // instead of failing the whole delete request. Same reasoning as the
      // checkScheduledTaskDependency0 guard added for bug #77906.
      if(taskFolder == null) {
         return;
      }

      AssetEntry[] entries = taskFolder.getEntries();

      for(AssetEntry entry : entries) {
         if(entry.isScheduleTaskFolder()) {
            removeScheduledTasks0(entry, principal);
         }
         // a folder entry can outlive its task, skip it instead of failing the folder delete
         else if(scheduleManager.getScheduleTask(
            entry.getName(), OrganizationManager.getInstance().getCurrentOrgID(principal)) != null)
         {
            removeScheduledTask("", "", entry.getName(), principal);
         }
      }

      taskFolderService.removeFolder(folderEntry);
   }

   /**
    * Gets the identifier of the root asset entry.
    *
    * @return the root identifier.
    */
   private String getRootIdentifier() {
      return getRootEntry().toIdentifier();
   }

   List<ServerLocation> getServerLocations(Catalog catalog) {
      List<ServerLocation> serverLocations = new ArrayList<>();

      // Bug #77958, the password of a location is only a placeholder here, the stored one is
      // looked up when a task is saved (getServerLocationPassword)
      for(ServerLocation location : SUtil.getServerLocations()) {
         ServerPathInfoModel infoModel = location.pathInfoModel();

         if(infoModel != null) {
            ServerPathInfoModel newLocation = ServerPathInfoModel.builder()
               .path(infoModel.path())
               .username(infoModel.username())
               .password(infoModel.password() == null ? null : Util.PLACEHOLDER_PASSWORD)
               .secretId(infoModel.secretId())
               .useCredential(infoModel.useCredential())
               .ftp(infoModel.ftp())
               .build();

            serverLocations.add(ServerLocation.builder()
               .path(location.path())
               .label(catalog.getString(location.label()))
               .pathInfoModel(newLocation)
               .build());
         }
      }

      return serverLocations;
   }

   /**
    * Gets the stored password of the server location that a path is in. The path must be in the
    * location's folder and log in to the location's server as the location's user.
    *
    * @param path     the FTP or SFTP path.
    * @param username the user name entered for the path.
    *
    * @return the password, or {@code null} if no location with a password matches.
    */
   public static String getServerLocationPassword(String path, String username) {
      FTPUtil.Endpoint endpoint = parseServerEndpoint(path);

      if(endpoint == null) {
         return null;
      }

      for(ServerLocation location : SUtil.getServerLocationsWithPasswords()) {
         ServerPathInfoModel model = location.pathInfoModel();

         if(model == null || model.useCredential() || Tool.isEmptyString(model.password())) {
            continue;
         }

         FTPUtil.Endpoint locationEndpoint = parseServerEndpoint(model.path());

         if(locationEndpoint != null &&
            ScheduleSecretIdChecker.isInFolder(endpoint.path(), locationEndpoint.path()) &&
            isSameLogin(path, username, model.path(), model.username()))
         {
            return model.password();
         }
      }

      return null;
   }

   /**
    * Determines if two FTP or SFTP paths log in to the same server as the same user, so that a
    * password stored for one of them may be used for the other. Two paths without a user log in
    * the same way (Bug #77952).
    *
    * @param path          the FTP or SFTP path.
    * @param username      the user name entered for the path.
    * @param otherPath     the other FTP or SFTP path.
    * @param otherUsername the user name entered for the other path.
    *
    * @return {@code true} if the paths log in to the same server as the same user.
    */
   public static boolean isSameLogin(String path, String username, String otherPath,
                                     String otherUsername)
   {
      FTPUtil.Endpoint endpoint = parseServerEndpoint(path);
      FTPUtil.Endpoint otherEndpoint = parseServerEndpoint(otherPath);

      if(endpoint == null || !endpoint.isSameServer(otherEndpoint)) {
         return false;
      }

      String user = getLoginUser(endpoint, username);
      return user != null && user.equals(getLoginUser(otherEndpoint, otherUsername));
   }

   /**
    * Gets the user that FTPUtil logs in as for a path, the user name in the path overrides the
    * user name field. Returns an empty string if there is no user, and {@code null} if the path
    * has its own password, which is used instead of any stored one.
    */
   private static String getLoginUser(FTPUtil.Endpoint endpoint, String username) {
      String userInfo = endpoint.userInfo();

      if(userInfo == null) {
         return Tool.isEmptyString(username) ? "" : username;
      }

      return userInfo.isEmpty() || userInfo.contains(":") ? null : userInfo;
   }

   private static FTPUtil.Endpoint parseServerEndpoint(String path) {
      try {
         return path == null ? null : FTPUtil.parseEndpoint(path);
      }
      catch(Exception e) {
         return null;
      }
   }

   public ScheduleTaskNamesModel getScheduleTaskNamesModel(Principal principal) {
      ScheduleTaskNamesModel.Builder builder = ScheduleTaskNamesModel.builder();

      try {
         Vector<ScheduleTask> tasks = getScheduleTasks(null, null, true, principal);
         tasks.stream()
            .map(this::createTaskTuple)
            .forEach(builder::addAllTasks);
      }
      catch(Exception e) {
         LOG.error("Failed to get schedule tasks", e);
      }

      return builder.build();
   }

   private NameLabelTuple createTaskTuple(ScheduleTask task) {
      return NameLabelTuple.builder()
         .name(task.getTaskId())
         .label(task.toView(securityEngine.isSecurityEnabled(), true))
         .build();
   }

   private final AnalyticRepository analyticRepository;
   private final ScheduleManager scheduleManager;
   private final ScheduleClient scheduleClient;
   private final ScheduleConditionService scheduleConditionService;
   private final SecurityProvider securityProvider;
   private final DeployService deployService;
   private final ResourcePermissionService resourcePermissionService;
   private final SecurityEngine securityEngine;
   private final PresentationFormatsSettingsService formatsSettingsService;
   private Map<String, TaskActivity> activities;
   private long activitiesTS;
   private final IndexedStorage indexedStorage;
   private final ScheduleTaskFolderService taskFolderService;
   private final DataSourceRegistry dataSourceRegistry;
   private final RenameTransformHandler renameTransformHandler;
   private long activityTimeout = 5000;

   private static final Logger LOG =
      LoggerFactory.getLogger(ScheduleService.class);
}
