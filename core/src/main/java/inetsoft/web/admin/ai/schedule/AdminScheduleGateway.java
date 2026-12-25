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
package inetsoft.web.admin.ai.schedule;

import inetsoft.report.internal.Util;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.Identity;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.dep.AbstractSheetAsset;
import inetsoft.util.dep.XAsset;
import inetsoft.util.dep.XAssetUtil;
import inetsoft.web.admin.deploy.XAssetExportPermission;
import inetsoft.web.admin.schedule.*;
import inetsoft.web.admin.schedule.model.AddParameterDialogModel;
import inetsoft.web.admin.schedule.model.BackupActionModel;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ScheduleActionModel;
import inetsoft.web.admin.schedule.model.ScheduleConditionModel;
import inetsoft.web.admin.schedule.model.ScheduleTaskEditorModel;
import inetsoft.web.admin.schedule.model.ServerPathInfoModel;
import inetsoft.web.admin.schedule.model.TaskOptionsPaneModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.api.schedule.*;
// Single-type imports: these simple names exist in BOTH inetsoft.web.api.schedule (the wildcard
// above) and inetsoft.sree.schedule (this file's own internal-type package, always referenced
// fully-qualified below as inetsoft.sree.schedule.X) -- a single-type import always wins over an
// on-demand import, so every bare use of one of these names below unambiguously means the API
// DTO, matching this file's own convention (bare = API DTO, inetsoft.sree.schedule.X = internal).
import inetsoft.web.api.schedule.BatchAction;
import inetsoft.web.api.schedule.CompletionCondition;
import inetsoft.web.api.schedule.IndividualAssetBackupAction;
import inetsoft.web.api.schedule.ScheduleAction;
import inetsoft.web.api.schedule.ScheduleAlert;
import inetsoft.web.api.schedule.ScheduleCondition;
import inetsoft.web.api.schedule.ScheduleTask;
import inetsoft.web.api.schedule.ServerPathInfo;
import inetsoft.web.api.schedule.TimeCondition;
import inetsoft.web.api.schedule.ViewsheetAction;
import inetsoft.web.composer.model.condition.ConditionValueModel;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.security.auth.MissingResourceException;
import inetsoft.web.security.auth.ResourceExistsException;
import inetsoft.web.security.auth.UnauthorizedAccessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * {@code AdminScheduleGateway} implements, directly against community-only types, exactly the
 * schedule-task operations admin-chat's schedule-task area (see {@link AdminScheduleController})
 * needs: list/get a task, its conditions and actions, create and delete a task, and the two
 * inverse-permission preflights {@link ScheduleChangePlanService} uses.
 *
 * <p>This is a deliberate, new, community-native replacement for the enterprise Public API's
 * {@code inetsoft.enterprise.web.api.schedule.ScheduleApiService}, NOT a relocation of it --
 * {@code ScheduleApiService} and its REST controller stay in the enterprise module because they
 * carry genuine enterprise-only dependencies this gateway does not need: the {@code @SwitchOrg}/
 * {@code @Audited} AOP (which re-initializes per-org state via {@code
 * SecurityApiService.switchOrganization} when a site admin targets an organization other than
 * their own current one), and status as the licensed Public REST API surface for schedule
 * automation (run/stop, data cycles, batch actions -- none of which this gateway implements).
 * Admin-chat never passes a non-default {@code organizationid} (see {@link
 * AdminScheduleController#listTasks}'s own comment), so the multi-tenant org-switching machinery
 * has nothing to do here in the first place.
 *
 * <p>Every method below is modeled line-by-line on the corresponding {@code ScheduleApiService}
 * method (list/get/create/delete plus the permission and org-boundary checks and the condition/
 * action converters), with the {@code @SwitchOrg}/{@code @Audited}/{@code @OrganizationID}/{@code
 * @AuditObjectName} annotations and the {@code OrganizationAccess.check} calls they gated removed
 * (both are enterprise-only and a no-op for a caller that never passes a non-null organization id),
 * and with condition/action support restricted to nothing beyond what {@code ScheduleApiService}
 * itself supports (still every type it recognizes, since an existing task predating this area may
 * carry any of them, even though {@link ScheduleChangePlanService} refuses to let admin-chat
 * *create* anything but a time condition and a viewsheet action).
 */
@Service
public class AdminScheduleGateway {
   public AdminScheduleGateway(AnalyticRepository repository, ScheduleManager scheduleManager,
                               ScheduleService scheduleService,
                               ScheduleConditionService scheduleConditionService,
                               ScheduleTaskService scheduleTaskService,
                               SecurityEngine securityEngine)
   {
      this(repository, scheduleManager, scheduleService, scheduleConditionService,
           scheduleTaskService, securityEngine, null);
   }

   public AdminScheduleGateway(AnalyticRepository repository, ScheduleManager scheduleManager,
                               ScheduleService scheduleService,
                               ScheduleConditionService scheduleConditionService,
                               ScheduleTaskService scheduleTaskService,
                               SecurityEngine securityEngine,
                               ScheduleTaskFolderService taskFolderService)
   {
      this(repository, scheduleManager, scheduleService, scheduleConditionService,
           scheduleTaskService, securityEngine, taskFolderService, null);
   }

   @Autowired
   public AdminScheduleGateway(AnalyticRepository repository, ScheduleManager scheduleManager,
                               ScheduleService scheduleService,
                               ScheduleConditionService scheduleConditionService,
                               ScheduleTaskService scheduleTaskService,
                               SecurityEngine securityEngine,
                               ScheduleTaskFolderService taskFolderService,
                               EMScheduleTaskActionServiceProxy actionService)
   {
      this.actionService = actionService;
      this.taskFolderService = taskFolderService;
      this.repository = repository;
      this.scheduleManager = scheduleManager;
      this.scheduleService = scheduleService;
      this.scheduleConditionService = scheduleConditionService;
      this.scheduleTaskService = scheduleTaskService;
      this.securityEngine = securityEngine;
      this.identityChecker = new ScheduleTaskIdentityChecker(securityEngine);
   }

   /**
    * Gets the list of scheduled tasks. Mirrors {@code ScheduleApiService#getScheduleTasks}.
    */
   public AdminScheduleTaskList getScheduleTasks(String organizationid, Principal user)
      throws Exception
   {
      checkPermission(user);
      AdminScheduleTaskList list = new AdminScheduleTaskList();
      Arrays.stream(repository.getScheduleTasks(user))
         .map(scheduleManager::getScheduleTask)
         .filter(Objects::nonNull)
         .filter(s -> organizationid == null || s.getOwner().getOrgID().equals(organizationid))
         .map(t -> new ScheduleTaskEntry(convertTask(t), getFolderPath(t), t.getTimeZone()))
         .forEach(list.getTasks()::add);
      return list;
   }

   /**
    * Adds a schedule task. Mirrors {@code ScheduleApiService#addScheduleTask}.
    */
   public void addScheduleTask(ScheduleTaskMetaData taskMetaData, boolean enabled,
                               boolean deleteIfNotScheduledToRun, long startDate, long endDate,
                               String description, String locale, ScheduleTask.ExecuteAsID executeAsID,
                               List<ScheduleCondition> conditions, List<ScheduleAction> actions,
                               String organizationid, String linkUri, Principal user)
      throws Exception
   {
      addScheduleTask(taskMetaData, enabled, deleteIfNotScheduledToRun, startDate, endDate,
                      description, locale, executeAsID, conditions, actions, organizationid,
                      linkUri, null, user);
   }

   /**
    * Adds a schedule task in {@code folder}, the root folder for {@code null}. {@code folder}
    * comes from {@link #resolveCreateFolder}.
    */
   public void addScheduleTask(ScheduleTaskMetaData taskMetaData, boolean enabled,
                               boolean deleteIfNotScheduledToRun, long startDate, long endDate,
                               String description, String locale, ScheduleTask.ExecuteAsID executeAsID,
                               List<ScheduleCondition> conditions, List<ScheduleAction> actions,
                               String organizationid, String linkUri, AssetEntry folder,
                               Principal user)
      throws Exception
   {
      addScheduleTask(taskMetaData, enabled, deleteIfNotScheduledToRun, startDate, endDate,
                      description, locale, executeAsID, conditions, actions, organizationid,
                      linkUri, folder, null, user);
   }

   /**
    * Adds a schedule task in {@code folder} with the task-level {@code timeZone}, the root folder
    * for a {@code null} folder and no task zone for a blank {@code timeZone}.
    */
   public void addScheduleTask(ScheduleTaskMetaData taskMetaData, boolean enabled,
                               boolean deleteIfNotScheduledToRun, long startDate, long endDate,
                               String description, String locale, ScheduleTask.ExecuteAsID executeAsID,
                               List<ScheduleCondition> conditions, List<ScheduleAction> actions,
                               String organizationid, String linkUri, AssetEntry folder,
                               String timeZone, Principal user)
      throws Exception
   {
      addScheduleTask(taskMetaData, enabled, deleteIfNotScheduledToRun, startDate, endDate,
                      description, locale, executeAsID, conditions, actions, organizationid,
                      linkUri, folder, timeZone, null, user);
   }

   /**
    * Adds a schedule task in {@code folder} with the task-level {@code timeZone} and the email zip
    * passwords of its viewsheet actions, see {@link EmailZipPasswordSpec}. {@code null} or empty
    * {@code emailZipPasswords} stores no zip password.
    */
   public void addScheduleTask(ScheduleTaskMetaData taskMetaData, boolean enabled,
                               boolean deleteIfNotScheduledToRun, long startDate, long endDate,
                               String description, String locale, ScheduleTask.ExecuteAsID executeAsID,
                               List<ScheduleCondition> conditions, List<ScheduleAction> actions,
                               String organizationid, String linkUri, AssetEntry folder,
                               String timeZone, List<EmailZipPasswordSpec> emailZipPasswords,
                               Principal user)
      throws Exception
   {
      checkPermission(user);
      String taskId = taskMetaData.getTaskId();
      inetsoft.sree.schedule.ScheduleTask task = repository.getScheduleTask(taskId);

      if(task != null) {
         throw new ResourceExistsException(taskId);
      }

      IdentityID owner = IdentityID.getIdentityIDFromKey(taskMetaData.getTaskOwnerId());

      if(owner == null) {
         throw new MissingResourceException(taskMetaData.getTaskOwnerId());
      }

      task = buildNewTask(taskMetaData, owner, enabled, deleteIfNotScheduledToRun, startDate,
                          endDate, description, locale, executeAsID, conditions, actions, linkUri,
                          timeZone, emailZipPasswords, user);
      // Bug #82615, the task is created by the save the Schedule tab and the Enterprise Manager
      // use, so the same task is stored and the same input is refused the same way
      scheduleTaskService.createTask(toEditorModel(task, null, user), folder, linkUri, user,
                                     true, ScheduleTaskScope.PERMITTED, true);
   }

   /**
    * The model the Schedule tab's save takes for a task this gateway built from the request,
    * so the task is stored by that save. The request has been checked and translated; the model
    * carries what the task holds where the model the tab reads would not:
    * <ul>
    *    <li>the passwords, the model the tab reads only holds a placeholder for them;</li>
    *    <li>the owners of the bookmarks, the model the tab reads gives the home bookmark to the
    *    reader;</li>
    *    <li>the organization of the owner, which a site admin's task may be in.</li>
    * </ul>
    * An action the tab has no editor for and a locale the server does not offer can't be saved
    * that way, so they are refused instead of being dropped.
    *
    * @param storedId the id the task is stored with, null for a new task, whose items are then
    *                 all new.
    */
   ScheduleTaskEditorModel toEditorModel(inetsoft.sree.schedule.ScheduleTask task,
                                         String storedId, Principal user)
      throws Exception
   {
      ScheduleTaskEditorModel read = scheduleTaskService.getEditorModel(task, user);
      List<ScheduleConditionModel> conditions = new ArrayList<>();
      List<ScheduleActionModel> actions = new ArrayList<>();
      Set<Integer> modelled = new HashSet<>();

      for(ScheduleConditionModel condition : read.conditions()) {
         conditions.add(storedId == null ?
            ScheduleTaskService.withOriginalIndex(condition, -1) : condition);
      }

      for(ScheduleActionModel model : read.actions()) {
         int index = model.originalIndex();
         modelled.add(index);
         ScheduleActionModel action = withTaskValues(model, task.getAction(index));
         actions.add(storedId == null ? ScheduleTaskService.withOriginalIndex(action, -1) : action);
      }

      for(int i = 0; i < task.getActionCount(); i++) {
         if(!modelled.contains(i)) {
            throw new MessageException("actions[" + i + "]: a " +
               task.getAction(i).getClass().getSimpleName() + " can't be saved by the schedule " +
               "task editor");
         }
      }

      TaskOptionsPaneModel options = read.options();

      if(!Tool.isEmptyString(task.getLocale()) && Tool.isEmptyString(options.locale())) {
         throw new MessageException("locale: \"" + task.getLocale() + "\" is not a locale " +
            "the server offers for schedule tasks");
      }

      IdentityID owner = task.getOwner();

      return ScheduleTaskEditorModel.builder().from(read)
         .oldTaskName(storedId == null ? "" : storedId)
         .conditions(conditions)
         .actions(actions)
         .orgId(owner == null ? null : owner.getOrgID())
         .itemsIdentified(true)
         .build();
   }

   /**
    * The model of an action with the passwords and bookmark owners of the action itself.
    */
   private static ScheduleActionModel withTaskValues(ScheduleActionModel model,
                                                     inetsoft.sree.schedule.ScheduleAction action)
   {
      if(model instanceof GeneralActionModel general &&
         action instanceof inetsoft.sree.schedule.AbstractAction abstractAction)
      {
         GeneralActionModel.Builder builder = GeneralActionModel.builder().from(general);

         if(!abstractAction.isUseCredential()) {
            builder.password(abstractAction.getPassword());
         }

         if(action instanceof inetsoft.sree.schedule.ViewsheetAction vs) {
            if(general.serverFilePaths() != null) {
               builder.serverFilePaths(general.serverFilePaths().stream()
                  .map(path -> withPassword(path, vs.getFilePathInfo(path.oldFormat())))
                  .toList());
            }

            if(general.bookmarks() != null && vs.getBookmarkUsers() != null &&
               general.bookmarks().size() == vs.getBookmarkUsers().length)
            {
               List<VSBookmarkInfoModel> bookmarks = new ArrayList<>();

               for(int i = 0; i < general.bookmarks().size(); i++) {
                  bookmarks.add(VSBookmarkInfoModel.builder().from(general.bookmarks().get(i))
                                   .owner(vs.getBookmarkUsers()[i]).build());
               }

               builder.bookmarks(bookmarks);
            }
         }

         return builder.build();
      }

      if(model instanceof BackupActionModel backup &&
         action instanceof inetsoft.sree.schedule.IndividualAssetBackupAction backupAction &&
         backup.backupServerPath() != null)
      {
         return BackupActionModel.builder().from(backup)
            .backupServerPath(withPassword(backup.backupServerPath(),
                                           backupAction.getServerPath()))
            .build();
      }

      return model;
   }

   private static ServerPathInfoModel withPassword(ServerPathInfoModel model,
                                                   inetsoft.sree.schedule.ServerPathInfo info)
   {
      if(info == null || model.useCredential()) {
         return model;
      }

      return ServerPathInfoModel.builder().from(model).password(info.getPassword()).build();
   }

   /**
    * Resolves the folder a new task is created in. The folder must exist and the caller needs the
    * WRITE right on it, the checks {@code moveTask} makes for the same placement and the portal's
    * new-task request makes for its parent folder.
    *
    * @param path the folder path, {@code null}, blank or {@code "/"} for the root folder.
    *
    * @return the folder entry, {@code null} for the root folder.
    *
    * @throws IllegalArgumentException if the folder does not exist or the caller may not write to
    *         it, naming the path.
    */
   public AssetEntry resolveCreateFolder(String path, Principal user) throws Exception {
      String normalized = AdminScheduleFolderGateway.normalizePath(path);

      if(AdminScheduleFolderGateway.isRootPath(normalized)) {
         return null;
      }

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.SCHEDULE_TASK_FOLDER, normalized, null);

      if(taskFolderService != null) {
         boolean exists;

         try {
            exists = taskFolderService.getTaskFolder(
               taskFolderService.getFolderEntry(normalized).toIdentifier()) != null;
         }
         catch(Exception e) {
            exists = false;
         }

         if(!exists) {
            throw new IllegalArgumentException(
               "path: no schedule task folder exists at \"" + normalized + "\"; create it first " +
               "with the schedule task folder area");
         }
      }

      if(!securityEngine.checkPermission(user, ResourceType.SCHEDULE_TASK_FOLDER, normalized,
                                         ResourceAction.WRITE))
      {
         throw new IllegalArgumentException(
            "path: you do not hold WRITE on the schedule task folder \"" + normalized + "\"");
      }

      return entry;
   }

   /**
    * Whether {@code user} may edit the stored task: the WRITE right on it or the right to delete
    * it, the rule {@code ScheduleTaskService#setTaskEnabled} and the folder move apply.
    */
   public boolean hasEditPermission(inetsoft.sree.schedule.ScheduleTask stored, Principal user)
      throws Exception
   {
      return securityEngine.checkPermission(user, ResourceType.SCHEDULE_TASK, stored.getTaskId(),
                                            ResourceAction.WRITE) ||
         scheduleTaskService.canDeleteTask(stored, user);
   }

   /**
    * Builds the task an {@code update} would store: a deep copy of the stored task with the
    * patch applied, after every refusal the portal's save makes that applies to an existing task
    * (the scheduler permission, the edit right, the organization boundary, the actions and
    * conditions of a task that runs with site admin roles, the action boundary checks). Changes
    * nothing persistent. Conditions and actions in the patch replace the stored lists; a stored
    * file-path password is kept when the patch sends back {@link Util#PLACEHOLDER_PASSWORD} for it.
    *
    * @throws MissingResourceException if the task does not exist.
    * @throws UnauthorizedAccessException if the caller may not edit the task.
    */
   public inetsoft.sree.schedule.ScheduleTask buildUpdatedTask(String taskId,
                                                               ScheduleTaskPatch patch,
                                                               String linkUri, Principal user)
      throws Exception
   {
      checkPermission(user);
      inetsoft.sree.schedule.ScheduleTask stored = repository.getScheduleTask(taskId);

      if(stored == null) {
         throw new MissingResourceException(taskId);
      }

      if(!OrganizationManager.getInstance().isSiteAdmin(user)) {
         IdentityID taskOwner = ScheduleManager.getOwner(taskId);

         if(taskOwner != null && taskOwner.getOrgID() != null &&
            !taskOwner.getOrgID().equals(OrganizationManager.getInstance().getCurrentOrgID(user)))
         {
            throw new UnauthorizedAccessException();
         }
      }

      if(!hasEditPermission(stored, user)) {
         throw new UnauthorizedAccessException();
      }

      boolean replacesContent = patch.getConditions() != null || patch.getActions() != null;

      // Bug #77405, a task that runs with elevated roles runs its actions with those roles, so
      // only a site admin may change them. Stricter than the portal, which compares the items
      // and lets a save through that adds or changes none: any replacement is refused here.
      if(replacesContent &&
         !identityChecker.isContentChangeAllowed(stored.getOwner(), stored.getIdentity(), user))
      {
         throw new MessageException(
            "conditions/actions: only a site administrator may change the conditions or actions " +
            "of a task that runs with site administrator roles");
      }

      inetsoft.sree.schedule.ScheduleTask candidate = ScheduleChangesetApplyService.deepCopy(stored);

      // actions the patch does not replace are the stored ones, not a copy that has been through
      // another write/parse trip, so an update never rewrites an action it was not asked to change
      if(patch.getActions() == null) {
         for(int i = candidate.getActionCount() - 1; i >= 0; i--) {
            candidate.removeAction(i);
         }

         for(int i = 0; i < stored.getActionCount(); i++) {
            candidate.addAction(stored.getAction(i));
         }
      }

      if(patch.getDescription() != null) {
         candidate.setDescription(patch.getDescription());
      }

      if(patch.getLocale() != null) {
         candidate.setLocale(patch.getLocale());
      }

      if(patch.getEnabled() != null) {
         candidate.setEnabled(patch.getEnabled());
      }

      if(patch.getDeleteIfNotScheduledToRun() != null) {
         candidate.setDeleteIfNoMoreRun(patch.getDeleteIfNotScheduledToRun());
      }

      if(patch.getStartDate() != null) {
         candidate.setStartDate(patch.getStartDate() > 0 ? new Date(patch.getStartDate()) : null);
      }

      if(patch.getEndDate() != null) {
         candidate.setEndDate(patch.getEndDate() > 0 ? new Date(patch.getEndDate()) : null);
      }

      if(patch.getTimeZone() != null) {
         candidate.setTimeZone(normalizeTaskTimeZone(patch.getTimeZone()));
      }

      if(patch.getConditions() != null) {
         for(int i = candidate.getConditionCount() - 1; i >= 0; i--) {
            candidate.removeCondition(i);
         }

         patch.getConditions().stream()
            .map(ScheduleConditionConverter::convertCondition)
            .filter(Objects::nonNull)
            .forEach(candidate::addCondition);
         scheduleTaskService.sanitizeConditions(candidate, stored, user);
      }

      if(patch.getActions() != null) {
         for(ScheduleAction action : patch.getActions()) {
            checkActionOrgBoundary(action, user);
            checkBackupAssetsPermitted(action, candidate.getOwner(), user);
         }

         for(int i = candidate.getActionCount() - 1; i >= 0; i--) {
            candidate.removeAction(i);
         }

         patch.getActions().stream()
            .map(this::convertAction)
            .filter(Objects::nonNull)
            .forEach(action -> candidate.addAction(action, linkUri));
         restoreStoredPasswords(patch.getActions(), stored, candidate);
         // after the stored password was kept, so an entry overrides it, and before the
         // sanitize, so a new secret id is checked like any other
         applyEmailZipPasswords(candidate, patch.getEmailZipPasswords(), stored);

         for(int i = 0; i < candidate.getActionCount(); i++) {
            inetsoft.sree.schedule.ScheduleAction original = i < stored.getActionCount() &&
               stored.getAction(i).getClass() == candidate.getAction(i).getClass() ?
               stored.getAction(i) : null;
            scheduleTaskService.sanitizeAction(candidate.getAction(i), original, user);
         }
      }

      // Bug #82615, the task is the one the save of the Schedule tab and the Enterprise Manager
      // makes of the update, with that save's refusals
      return scheduleTaskService.validateTask(toEditorModel(candidate, taskId, user), linkUri,
                                              user, true, ScheduleTaskScope.PERMITTED);
   }

   /**
    * Stores the task {@link #buildUpdatedTask} built.
    */
   public void storeUpdatedTask(String taskId, inetsoft.sree.schedule.ScheduleTask candidate,
                                Principal user)
      throws Exception
   {
      storeUpdatedTask(taskId, candidate, null, user);
   }

   /**
    * Stores the task {@link #buildUpdatedTask} built through the save of the Schedule tab and
    * the Enterprise Manager, which keeps the task in its folder.
    */
   public void storeUpdatedTask(String taskId, inetsoft.sree.schedule.ScheduleTask candidate,
                                String linkUri, Principal user)
      throws Exception
   {
      scheduleTaskService.saveTask(toEditorModel(candidate, taskId, user), linkUri, user, true,
                                   ScheduleTaskScope.PERMITTED);
   }

   /**
    * The API returns a stored file-path password as {@link Util#PLACEHOLDER_PASSWORD}, so a task
    * read and sent back keeps it. The placeholder is replaced by the stored password of the same
    * path in the stored action at the same position.
    */
   private void restoreStoredPasswords(List<ScheduleAction> requested,
                                       inetsoft.sree.schedule.ScheduleTask stored,
                                       inetsoft.sree.schedule.ScheduleTask candidate)
   {
      for(int i = 0; i < requested.size() && i < candidate.getActionCount() &&
          i < stored.getActionCount(); i++)
      {
         inetsoft.sree.schedule.ScheduleAction built = candidate.getAction(i);
         inetsoft.sree.schedule.ScheduleAction old = stored.getAction(i);

         if(requested.get(i) instanceof ViewsheetAction dto &&
            built instanceof inetsoft.sree.schedule.ViewsheetAction vs &&
            old instanceof inetsoft.sree.schedule.ViewsheetAction oldVs)
         {
            for(ViewsheetAction.SaveToServerFilePath p : dto.getSaveToServerFilePaths()) {
               if(p.getPath() != null && p.getFormat() != null && !p.isUseCredential() &&
                  Util.PLACEHOLDER_PASSWORD.equals(p.getPassword()))
               {
                  int format = p.getFormat().getTypeValue();
                  inetsoft.sree.schedule.ServerPathInfo pathInfo = vs.getFilePathInfo(format);

                  // a password the server location resolved wins, as in the portal save
                  if(pathInfo != null && Tool.isEmptyString(pathInfo.getPassword())) {
                     keepPassword(pathInfo, oldVs.getFilePathInfo(format));
                  }
               }
            }

            keepEmailZipPassword(vs, oldVs);
         }
         else if(requested.get(i) instanceof IndividualAssetBackupAction dto &&
                 dto.getPathInfo() != null && !dto.getPathInfo().isUseCredential() &&
                 Util.PLACEHOLDER_PASSWORD.equals(dto.getPathInfo().getPassword()) &&
                 built instanceof inetsoft.sree.schedule.IndividualAssetBackupAction backup &&
                 old instanceof inetsoft.sree.schedule.IndividualAssetBackupAction oldBackup)
         {
            keepPassword(backup.getServerPath(), oldBackup.getServerPath());
         }
      }
   }

   /**
    * The patch model has no field for the password that encrypts the zip attached to an email
    * delivery, so a rebuilt action would deliver an unencrypted zip. The stored password, its
    * credential flag and its secret are kept when the rebuilt action still zips the attachment.
    * The password protects the delivered zip, not the dashboard, so it is kept whichever
    * dashboard the action points at, as the public schedule API does.
    */
   private static void keepEmailZipPassword(inetsoft.sree.schedule.ViewsheetAction built,
                                            inetsoft.sree.schedule.ViewsheetAction old)
   {
      if(built.isCompressFile() &&
         (!Tool.isEmptyString(old.getPassword()) || !Tool.isEmptyString(old.getSecretId())))
      {
         built.setUseCredential(old.isUseCredential());
         built.setSecretId(old.getSecretId());
         built.setPassword(old.getPassword());
      }
   }

   /**
    * Applies the zip password entries to the viewsheet actions of {@code candidate}. A password
    * sets it (and drops any secret), a secret id sets the credential mode, a blank entry clears
    * all three, and the masked placeholder keeps the one stored at the same index in
    * {@code stored} (none when there is no such action). Entries name an action by its index in
    * the candidate's list.
    *
    * @throws IllegalArgumentException if an entry does not name a viewsheet action of the task.
    *         The message never contains a password.
    */
   private static void applyEmailZipPasswords(inetsoft.sree.schedule.ScheduleTask candidate,
                                              List<EmailZipPasswordSpec> specs,
                                              inetsoft.sree.schedule.ScheduleTask stored)
   {
      if(specs == null) {
         return;
      }

      for(EmailZipPasswordSpec spec : specs) {
         if(spec.getActionIndex() == null) {
            throw new IllegalArgumentException("emailZipPasswords: actionIndex is required");
         }

         int index = spec.getActionIndex();

         if(index < 0 || index >= candidate.getActionCount() ||
            !(candidate.getAction(index) instanceof inetsoft.sree.schedule.ViewsheetAction vs))
         {
            throw new IllegalArgumentException(
               "emailZipPasswords: actionIndex " + index + " is not a viewsheet action of the task");
         }

         if(spec.keepsStored()) {
            boolean hasStored = stored != null && index < stored.getActionCount() &&
               stored.getAction(index) instanceof inetsoft.sree.schedule.ViewsheetAction;
            inetsoft.sree.schedule.ViewsheetAction old = hasStored ?
               (inetsoft.sree.schedule.ViewsheetAction) stored.getAction(index) : null;
            vs.setUseCredential(old != null && old.isUseCredential());
            vs.setSecretId(old == null ? null : old.getSecretId());
            vs.setPassword(old == null ? null : old.getPassword());
         }
         else if(spec.usesCredential()) {
            vs.setUseCredential(true);
            vs.setSecretId(spec.getSecretId());
            vs.setPassword(null);
         }
         else if(spec.setsPassword()) {
            vs.setUseCredential(false);
            vs.setSecretId(null);
            vs.setPassword(spec.getPassword());
         }
         else {
            vs.setUseCredential(false);
            vs.setSecretId(null);
            vs.setPassword(null);
         }
      }
   }

   private static void keepPassword(inetsoft.sree.schedule.ServerPathInfo built,
                                    inetsoft.sree.schedule.ServerPathInfo old)
   {
      if(built != null && old != null && old.getPassword() != null &&
         !old.getPassword().isEmpty() && Tool.equals(built.getPath(), old.getPath()))
      {
         built.setPassword(old.getPassword());
      }
   }

   /**
    * Gets a schedule task. Mirrors {@code ScheduleApiService#getScheduleTask}.
    */
   public ScheduleTask getScheduleTask(String taskId, String organizationid, Principal user)
      throws Exception
   {
      return convertTask(getTask(taskId, user));
   }

   /**
    * Gets the folder the schedule task sits in, root-normalized ({@code "/"} for the root, no
    * leading slash otherwise). The public {@link ScheduleTask} DTO has no path, so it is read
    * from the task itself. Same permission checks as {@link #getScheduleTask}.
    */
   public String getScheduleTaskPath(String taskId, Principal user) throws Exception {
      return getFolderPath(getTask(taskId, user));
   }

   /**
    * Gets the task-level time zone id of the schedule task (the portal Options tab's Time Zone),
    * {@code null} when it has none. The public {@link ScheduleTask} DTO has no time zone, so it is
    * read from the task itself. Same permission checks as {@link #getScheduleTask}.
    */
   public String getScheduleTaskTimeZone(String taskId, Principal user) throws Exception {
      return getTask(taskId, user).getTimeZone();
   }

   /**
    * Which viewsheet actions of the task have an email zip password or secret id stored, by index
    * in the task's action list. Never the password. The public {@link ScheduleAction} DTO has no
    * field for it, so it is read from the task itself. Same permission checks as
    * {@link #getScheduleTask}.
    */
   public List<EmailZipPasswordView> getScheduleTaskEmailZipPasswords(String taskId, Principal user)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask task = getTask(taskId, user);
      List<EmailZipPasswordView> views = new ArrayList<>();

      for(int i = 0; i < task.getActionCount(); i++) {
         if(task.getAction(i) instanceof inetsoft.sree.schedule.ViewsheetAction vs) {
            boolean secret = vs.isUseCredential() && !Tool.isEmptyString(vs.getSecretId());
            boolean password = !vs.isUseCredential() && !Tool.isEmptyString(vs.getPassword());

            if(secret || password) {
               views.add(new EmailZipPasswordView(i, password, secret,
                                                  secret ? vs.getSecretId() : null));
            }
         }
      }

      return views;
   }

   /**
    * A blank task time zone is stored as {@code null}, which the scheduler reads in the JVM
    * default zone. The Enterprise Manager Options tab stores {@code ""} for the same choice, which
    * the scheduler resolves to GMT, so the two do not behave identically.
    */
   private static String normalizeTaskTimeZone(String timeZone) {
      return timeZone == null || timeZone.isBlank() ? null : timeZone.strip();
   }

   private static String getFolderPath(inetsoft.sree.schedule.ScheduleTask task) {
      return AdminScheduleFolderGateway.normalizePath(task.getPath());
   }

   /**
    * Removes a schedule task. Mirrors {@code ScheduleApiService#removeScheduleTask}, including its
    * cross-org guard for a non-site-admin caller.
    */
   public void removeScheduleTask(String taskId, String organizationid, Principal user) throws Exception {
      checkPermission(user);

      if(!OrganizationManager.getInstance().isSiteAdmin(user)) {
         IdentityID taskOwner = ScheduleManager.getOwner(taskId);

         if(taskOwner != null && taskOwner.getOrgID() != null &&
            !taskOwner.getOrgID().equals(OrganizationManager.getInstance().getCurrentOrgID(user)))
         {
            throw new UnauthorizedAccessException();
         }
      }

      checkPermission(user, taskId, ResourceAction.DELETE);
      repository.removeScheduleTask(user, taskId);
   }

   /**
    * Triggers {@code taskName}'s next run immediately. Mirrors {@code
    * EMScheduleController#runTasks}'s delegation to {@code ScheduleService#runScheduledTask}, but
    * -- per bug 76687 -- never lets the call's own localized error message be the only signal:
    * scheduler-down and task-disabled are checked up front (the same two conditions {@code
    * ScheduleService} itself distinguishes internally) so the returned {@link
    * ScheduleActionOutcome#status} is a field-named discriminator, not a string a caller would
    * have to pattern-match against a {@code Catalog}-localized message.
    */
   public ScheduleActionOutcome runTask(String taskName, Principal user) throws Exception {
      checkPermission(user);
      ScheduleActionOutcome precheck = precheckSchedulerAndTask(taskName, user);

      if(precheck != null) {
         scheduleService.auditRunRefused(taskName, user);
         return precheck;
      }

      try {
         scheduleService.runScheduledTask(taskName, user);
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.STARTED, null);
      }
      catch(Exception e) {
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.FAILED, e.getMessage());
      }
   }

   /**
    * Stops {@code taskName}'s currently-executing run, if any. Mirrors {@code
    * EMScheduleController#stopTasks}'s delegation to {@code ScheduleService#stopScheduledTask}; see
    * {@link #runTask} for why the scheduler-down/task-disabled conditions are checked up front
    * instead of read back out of that call's own exception message.
    *
    * <p>Deliberately does NOT precondition on the task's current run status (e.g. refusing to stop
    * an already-idle task): {@code ScheduleService#stopScheduledTask} itself has no such check
    * either (it calls {@code stopNow} unconditionally once the two checks below pass), and the only
    * place that status is exposed today ({@code ScheduleTaskStatus#lastRunStatus}) is a {@code
    * Catalog}-localized string (e.g. {@code catalog.getString("Running")}), not a stable enum -- a
    * client-side precondition here would silently stop matching on a non-English-locale
    * deployment. A stop on an already-idle task is therefore whatever the server itself reports
    * (typically a same-as-{@link ScheduleActionOutcome#STOPPED} no-op), not a plugin-refused call.
    */
   public ScheduleActionOutcome stopTask(String taskName, Principal user) throws Exception {
      checkPermission(user);
      ScheduleActionOutcome precheck = precheckSchedulerAndTask(taskName, user);

      if(precheck != null) {
         return precheck;
      }

      try {
         scheduleService.stopScheduledTask(taskName, user);
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.STOPPED, null);
      }
      catch(Exception e) {
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.FAILED, e.getMessage());
      }
   }

   /**
    * Shared scheduler-down/task-disabled precheck for {@link #runTask}/{@link #stopTask}. Returns
    * {@code null} when neither condition applies (caller should proceed with the actual run/stop
    * call), otherwise the terminal {@link ScheduleActionOutcome} to return as-is.
    *
    * <p>A task that does not exist is deliberately NOT distinguished here: it falls through to the
    * actual run/stop call, where {@code ScheduleService#runScheduledTask}/{@code
    * #stopScheduledTask} reject it with {@code em.scheduler.taskNotFound} (Bug #77051), which
    * surfaces as a {@link ScheduleActionOutcome#FAILED} outcome.
    */
   private ScheduleActionOutcome precheckSchedulerAndTask(String taskName, Principal user) {
      if(!scheduleService.isSchedulerReady()) {
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.SCHEDULER_NOT_RUNNING,
            null);
      }

      String currentOrgID = OrganizationManager.getInstance().getCurrentOrgID(user);
      inetsoft.sree.schedule.ScheduleTask task =
         scheduleManager.getScheduleTask(taskName, currentOrgID);

      if(task != null && !task.isEnabled()) {
         return new ScheduleActionOutcome(taskName, ScheduleActionOutcome.TASK_DISABLED, null);
      }

      return null;
   }

   /**
    * Gets the list of conditions defined for a task. Mirrors {@code
    * ScheduleApiService#getTaskConditions}.
    */
   public ScheduleConditionList getTaskConditions(String taskId, String organizationid, Principal user)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask task = getTask(taskId, user);
      ScheduleConditionList list = new ScheduleConditionList();
      task.getConditionStream()
         .map(ScheduleConditionConverter::convertCondition)
         .forEach(list.getConditions()::add);
      return list;
   }

   /**
    * Like {@link #getTaskConditions}, but never throws for a condition with no community API DTO
    * -- substitutes an {@link UnsupportedScheduleItem} placeholder instead of propagating. Mirrors
    * {@code ScheduleApiService#getTaskConditionsLenient}.
    */
   public List<Object> getTaskConditionsLenient(String taskId, String organizationid, Principal user)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask task = getTask(taskId, user);
      List<Object> list = new ArrayList<>();

      task.getConditionStream().forEach(c -> {
         try {
            list.add(ScheduleConditionConverter.convertCondition(c));
         }
         catch(IllegalArgumentException e) {
            list.add(new UnsupportedScheduleItem(c.getClass().getName()));
         }
      });

      return list;
   }

   /**
    * Gets the list of actions defined for a task. Mirrors {@code ScheduleApiService#getTaskActions}.
    */
   public ScheduleActionList getTaskActions(String taskId, String organizationid, Principal user)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask task = getTask(taskId, user);
      ScheduleActionList builder = new ScheduleActionList();
      task.getActionStream()
         .map(this::convertAction)
         .forEach(builder.getActions()::add);
      return builder;
   }

   /**
    * Like {@link #getTaskActions}, but never throws for an action with no community API DTO --
    * substitutes an {@link UnsupportedScheduleItem} placeholder instead of propagating. Mirrors
    * {@code ScheduleApiService#getTaskActionsLenient}.
    */
   public List<Object> getTaskActionsLenient(String taskId, String organizationid, Principal user)
      throws Exception
   {
      return getTaskActionsLenient(taskId, organizationid, user, new ArrayList<>());
   }

   /**
    * Like {@link #getTaskActionsLenient(String, String, Principal)}, and a viewsheet action whose
    * stored Save to Disk or email formats the API cannot represent is still returned, without
    * those entries, instead of as a placeholder. Each skipped entry is added to {@code issues}.
    * The stored task is not modified.
    */
   public List<Object> getTaskActionsLenient(String taskId, String organizationid, Principal user,
                                             List<ActionIssueView> issues)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask task = getTask(taskId, user);
      List<Object> list = new ArrayList<>();

      for(int i = 0; i < task.getActionCount(); i++) {
         inetsoft.sree.schedule.ScheduleAction a = task.getAction(i);

         try {
            if(a instanceof inetsoft.sree.schedule.ViewsheetAction) {
               List<ViewsheetAction.SkippedFormat> skipped = new ArrayList<>();
               list.add(ViewsheetAction.lenient((inetsoft.sree.schedule.ViewsheetAction) a, skipped));

               for(ViewsheetAction.SkippedFormat entry : skipped) {
                  issues.add(toIssue(i, entry));
               }
            }
            else {
               list.add(convertAction(a));
            }
         }
         catch(IllegalArgumentException e) {
            list.add(new UnsupportedScheduleItem(a.getClass().getName()));
         }
      }

      return list;
   }

   private static ActionIssueView toIssue(int actionIndex, ViewsheetAction.SkippedFormat entry) {
      if(ViewsheetAction.SkippedFormat.SAVE_FORMAT.equals(entry.kind())) {
         return new ActionIssueView(actionIndex, entry.kind(), entry.formatId(), null,
            "Save to Disk format id " + entry.formatId() + " is not a format the API can " +
            "represent (and the scheduler cannot run it). It is left out of this action; it is " +
            "not re-sendable, and re-sending the action drops it.");
      }

      return new ActionIssueView(actionIndex, entry.kind(), null, entry.value(),
         "Email file format \"" + entry.value() + "\" is not a format the API can represent. " +
         "format is left empty on this action; it is not re-sendable, and re-sending the " +
         "action drops it.");
   }

   /**
    * Reports, per condition, what {@link ScheduleTaskService#sanitizeConditions} would reset or
    * drop when {@link #addScheduleTask} stores these conditions as a NEW task for {@code user}.
    * It runs that same sanitize on scratch copies (nothing is stored and the request objects are
    * not touched), so the answer can never drift from the real rule. The result has one entry per
    * input condition: {@code null} when the condition is stored as given, otherwise a message
    * starting with the field name, e.g. {@code "timeRange: ..."}.
    */
   public List<String> previewConditionResets(List<ScheduleCondition> conditions, Principal user) {
      inetsoft.sree.schedule.ScheduleTask scratch = new inetsoft.sree.schedule.ScheduleTask();
      List<inetsoft.sree.schedule.TimeCondition> converted = new ArrayList<>();

      for(ScheduleCondition condition : conditions) {
         inetsoft.sree.schedule.TimeCondition tc = condition instanceof TimeCondition dto ?
            ScheduleConditionConverter.convertCondition(dto) : null;
         converted.add(tc);

         if(tc != null) {
            scratch.addCondition(tc);
         }
      }

      List<inetsoft.sree.schedule.TimeRange> ranges = new ArrayList<>();
      List<int[]> times = new ArrayList<>();

      for(inetsoft.sree.schedule.TimeCondition tc : converted) {
         ranges.add(tc == null ? null : tc.getTimeRange());
         times.add(tc == null ? null : new int[]{ tc.getHour(), tc.getMinute(), tc.getSecond() });
      }

      scheduleTaskService.sanitizeConditions(scratch, new inetsoft.sree.schedule.ScheduleTask(), user);
      Set<inetsoft.sree.schedule.ScheduleCondition> kept = Collections.newSetFromMap(new IdentityHashMap<>());

      for(int i = 0; i < scratch.getConditionCount(); i++) {
         kept.add(scratch.getCondition(i));
      }

      List<String> resets = new ArrayList<>();

      for(int i = 0; i < converted.size(); i++) {
         inetsoft.sree.schedule.TimeCondition tc = converted.get(i);

         if(tc == null) {
            resets.add(null);
         }
         else if(!kept.contains(tc)) {
            resets.add("type: this condition type needs the startTime schedule option, which " +
               "the caller does not hold, so the condition would be dropped from the task");
         }
         else if(!Objects.equals(ranges.get(i), tc.getTimeRange())) {
            resets.add("timeRange: the caller may not set a time range here (it needs the " +
               "timeRange schedule option and, on a multi-tenant deployment, a site admin " +
               "working in their own organization), so it would be reset to none");
         }
         else if(times.get(i)[0] != tc.getHour() || times.get(i)[1] != tc.getMinute() ||
                 times.get(i)[2] != tc.getSecond())
         {
            resets.add("hour/minute/second: the caller does not hold the startTime schedule " +
               "option, so the time would be reset to the default " + tc.getHour() + ":" +
               tc.getMinute() + ":" + tc.getSecond());
         }
         else {
            resets.add(null);
         }
      }

      return resets;
   }

   /**
    * Reports whether {@code user} holds {@code DELETE} on {@code taskId}, without requiring the
    * task to actually exist and without throwing on a "no" answer. Mirrors {@code
    * ScheduleApiService#hasDeletePermission} -- delegates to the same {@code
    * repository.checkPermission} call {@link #removeScheduleTask} itself uses, so this can never
    * drift from the real gate.
    */
   public boolean hasDeletePermission(String taskId, Principal user) throws Exception {
      return repository.checkPermission(user, ResourceType.SCHEDULE_TASK, taskId, ResourceAction.DELETE);
   }

   /**
    * Reports whether the viewsheet a new task's action names exists in storage. The entry is
    * built the way {@code ViewsheetAction#buildAssetEntry} does at run time and looked up
    * without a caller permission filter, so a user-scoped sheet, a global sheet and a sheet of
    * another organization are all found. Fails open: an identifier this cannot parse (or one with
    * no organization part) and any error while looking the sheet up count as "exists", so only a
    * sheet that is provably absent is refused. The asset engine itself reports a storage error as
    * a missing entry, which this cannot tell apart.
    *
    * @param assetId the viewsheet's asset identifier.
    */
   public boolean viewsheetExists(String assetId) {
      try {
         AssetEntry parsed = AssetEntry.createAssetEntry(assetId);

         if(parsed == null || parsed.getOrgID() == null) {
            return true;
         }

         if(findAssetEntry(asViewsheetEntry(parsed)) != null) {
            return true;
         }

         // the org of a sheet id may differ from the current org only in case
         String currentOrg = OrganizationManager.getInstance().getCurrentOrgID();

         if(currentOrg != null && !currentOrg.equals(parsed.getOrgID()) &&
            currentOrg.equalsIgnoreCase(parsed.getOrgID()))
         {
            AssetEntry current = AssetEntry.createAssetEntryForCurrentOrg(assetId);
            return current == null || findAssetEntry(asViewsheetEntry(current)) != null;
         }

         return false;
      }
      catch(Exception e) {
         return true;
      }
   }

   /**
    * Lists the tables a viewsheet offers for a CSV export selection, the same names (and the same
    * code path) the Enterprise Manager and Portal schedule pages offer. The sheet is opened and
    * closed as the caller. Fails open: when the sheet cannot be read this returns {@code null}
    * (logged), meaning "not checked", never an empty list, so an unreadable sheet cannot refuse
    * anything. Bug #83173.
    *
    * @param assetId the viewsheet's asset identifier.
    * @param user    the acting principal.
    */
   public List<String> dashboardTableNames(String assetId, Principal user) {
      try {
         List<String> names = readDashboardTableNames(assetId, user);

         // an empty list cannot be told apart from a lookup that found no runtime sheet, so it
         // is treated as "not checked" too; a sheet with no exportable table has no use for a
         // table selection anyway
         if(names == null || names.isEmpty()) {
            return null;
         }

         return new ArrayList<>(names);
      }
      catch(Exception e) {
         LOG.warn("Could not read the tables of viewsheet {}; its CSV table selection is not " +
                  "checked: {}", assetId, e.toString());
         return null;
      }
   }

   List<String> readDashboardTableNames(String assetId, Principal user) throws Exception {
      if(actionService == null) {
         return null;
      }

      return actionService.getViewsheetTableDataAssemblies(assetId, user);
   }

   private static AssetEntry asViewsheetEntry(AssetEntry entry) {
      return new AssetEntry(entry.getScope(), AssetEntry.Type.VIEWSHEET, entry.getPath(),
                            entry.getUser(), entry.getOrgID());
   }

   AssetEntry findAssetEntry(AssetEntry entry) throws Exception {
      return AssetUtil.getAssetRepository(false).getAssetEntry(entry);
   }

   /**
    * Gets a copy of the permission set on a stored task, or {@code null} if none is set. Bug
    * #78420, {@code ScheduleManager.removeScheduleTask} clears the whole permission of a task, so
    * the rollback of a delete reads it before the delete and writes it back with
    * {@link #restoreTaskPermission} after the task is re-created.
    */
   public Permission getTaskPermission(String taskId) {
      Permission permission = securityEngine.getPermission(ResourceType.SCHEDULE_TASK, taskId);
      return permission == null ? null : (Permission) permission.clone();
   }

   /**
    * Writes back the permission {@link #getTaskPermission} read from a task before it was
    * deleted, replacing the owner grant the re-create of the task made.
    */
   public void restoreTaskPermission(String taskId, Permission permission) {
      securityEngine.setPermission(ResourceType.SCHEDULE_TASK, taskId, permission);
   }

   /**
    * Reports whether {@code user} holds the rights over {@code owner} (and {@code executeAsID}, if
    * set) that {@link #addScheduleTask} would itself require, without throwing on a "no" answer.
    * Mirrors {@code ScheduleApiService#hasOwnerAdminPermission}.
    */
   public boolean hasOwnerAdminPermission(IdentityID owner, ScheduleTask.ExecuteAsID executeAsID,
                                          Principal user)
      throws Exception
   {
      try {
         checkOwnerPermission(user, owner, executeAsID);
         return true;
      }
      // an execute-as identity that doesn't resolve is refused by addScheduleTask (Bug #78125)
      catch(UnauthorizedAccessException | MessageException e) {
         return false;
      }
   }

   private void checkPermission(Principal user) throws Exception {
      if(!repository.checkPermission(user, ResourceType.SCHEDULER, "*", ResourceAction.ACCESS)) {
         throw new UnauthorizedAccessException();
      }
   }

   private void checkPermission(Principal user, String task, ResourceAction action) throws Exception
   {
      if(!repository.checkPermission(user, ResourceType.SCHEDULE_TASK, task, action)) {
         throw new UnauthorizedAccessException();
      }
   }

   /**
    * Verifies that the caller has admin rights over the identity a task is being owned by and/or
    * executed as, so that a task cannot be created to run under another identity's privileges
    * without authorization. A caller is always allowed to own and/or execute as their own identity.
    * Mirrors {@code ScheduleApiService}'s private {@code checkOwnerPermission(Principal,
    * IdentityID, ScheduleTask.ExecuteAsID, ScheduleTask)} for an added task (no stored task),
    * including the identity checks of Bug #77281 and Bug #78125.
    *
    * @return the execute-as identity to store on the task, {@code null} for none.
    */
   private Identity checkOwnerPermission(Principal user, IdentityID owner,
                                         ScheduleTask.ExecuteAsID executeAsID)
      throws Exception
   {
      // Bug #78125, the identity is derived once here and the same value is checked and stored
      Identity identity = executeAsID == null ? null :
         SUtil.getIdentity(executeAsID.getIdentityID(), getIdentityType(executeAsID));
      IdentityID callerID = IdentityID.getIdentityIDFromKey(user.getName());

      if(!Tool.equals(callerID, owner) &&
         !repository.checkPermission(user, ResourceType.SECURITY_USER, owner,
                                     ResourceAction.ADMIN))
      {
         throw new UnauthorizedAccessException();
      }

      // Bug #77281, a caller that isn't a site admin may only assign an owner and execute-as
      // identity the task editor offers
      if(!identityChecker.isOwnerAllowed(owner, user) ||
         !identityChecker.isRunAsOwnerAllowed(null, null, owner, identity, user))
      {
         throw new UnauthorizedAccessException();
      }

      if(executeAsID != null) {
         boolean isSelf = executeAsID.getType() == ScheduleTask.ExecuteAsID.Type.USER &&
            Tool.equals(callerID, executeAsID.getIdentityID());

         if(!isSelf) {
            ResourceType type = executeAsID.getType() == ScheduleTask.ExecuteAsID.Type.USER ?
               ResourceType.SECURITY_USER : ResourceType.SECURITY_GROUP;

            if(!repository.checkPermission(user, type, executeAsID.getIdentityID(),
                                           ResourceAction.ADMIN))
            {
               throw new UnauthorizedAccessException();
            }
         }

         if(!identityChecker.isExecuteAsAllowed(executeAsID.getIdentityID(),
                                                getIdentityType(executeAsID), owner, user))
         {
            throw new UnauthorizedAccessException();
         }

         requireExecuteAsResolved(owner, executeAsID, identity);
      }

      return identity;
   }

   /**
    * Refuses an execute-as identity that doesn't resolve, without checking any permission, so a
    * change plan can reject it at preview instead of at apply (Bug #79426). No-op for a null
    * {@code executeAsID}.
    *
    * @throws MessageException if the identity doesn't resolve.
    */
   public void requireExecuteAsResolves(IdentityID owner, ScheduleTask.ExecuteAsID executeAsID)
      throws Exception
   {
      if(executeAsID != null) {
         requireExecuteAsResolved(owner, executeAsID,
            SUtil.getIdentity(executeAsID.getIdentityID(), getIdentityType(executeAsID)));
      }
   }

   /**
    * Builds the task {@link #addScheduleTask} saves, running every refusal it makes before the
    * save. Changes nothing persistent.
    */
   private inetsoft.sree.schedule.ScheduleTask buildNewTask(
      ScheduleTaskMetaData taskMetaData, IdentityID owner, boolean enabled,
      boolean deleteIfNotScheduledToRun, long startDate, long endDate, String description,
      String locale, ScheduleTask.ExecuteAsID executeAsID, List<ScheduleCondition> conditions,
      List<ScheduleAction> actions, String linkUri, String timeZone,
      List<EmailZipPasswordSpec> emailZipPasswords, Principal user)
      throws Exception
   {
      String name = taskMetaData.getTaskName();
      Identity identity = checkOwnerPermission(user, owner, executeAsID);
      inetsoft.sree.schedule.ScheduleTask task = convertTask(new ScheduleTask(name, owner, enabled, deleteIfNotScheduledToRun, startDate, endDate, description, locale, executeAsID), identity);

      task.setTimeZone(normalizeTaskTimeZone(timeZone));

      conditions.stream()
         .map(ScheduleConditionConverter::convertCondition)
         .filter(Objects::nonNull)
         .forEach(task::addCondition);

      inetsoft.sree.schedule.ScheduleTask finalTask = task;

      for(ScheduleAction action : actions) {
         checkActionOrgBoundary(action, user);
         checkBackupAssetsPermitted(action, owner, user);
      }

      actions.stream()
         .map(this::convertAction)
         .filter(Objects::nonNull)
         .forEach(action -> finalTask.addAction(action, linkUri));
      applyEmailZipPasswords(task, emailZipPasswords, null);

      // Enforce schedule option permissions -- same sanitization applied by the UI.
      // A new task has no prior state, so pass an empty task as the "original".
      inetsoft.sree.schedule.ScheduleTask emptyTask = new inetsoft.sree.schedule.ScheduleTask();
      scheduleTaskService.sanitizeConditions(task, emptyTask, user);

      for(int i = 0; i < task.getActionCount(); i++) {
         scheduleTaskService.sanitizeAction(task.getAction(i), null, user);
      }

      return task;
   }

   /**
    * Runs, without saving, every refusal {@link #addScheduleTask} makes up to and including the
    * save's own (org boundary, backup assets, secrets, the scheduler permission and the read right
    * of the run principal on the action viewsheets), so a caller can tell a refusal that wrote
    * nothing apart from a failure of the write itself (Bug #79974). Silent when security is
    * disabled.
    *
    * @throws Exception if the task would be refused.
    */
   public void checkAddScheduleTaskSavable(ScheduleTaskMetaData taskMetaData, boolean enabled,
                                           boolean deleteIfNotScheduledToRun, long startDate,
                                           long endDate, String description, String locale,
                                           ScheduleTask.ExecuteAsID executeAsID,
                                           List<ScheduleCondition> conditions,
                                           List<ScheduleAction> actions, String linkUri,
                                           Principal user)
      throws Exception
   {
      checkAddScheduleTaskSavable(taskMetaData, enabled, deleteIfNotScheduledToRun, startDate,
                                  endDate, description, locale, executeAsID, conditions, actions,
                                  linkUri, null, user);
   }

   /**
    * {@link #checkAddScheduleTaskSavable} for a task that also stores email zip passwords, so a
    * secret id the save would refuse is refused here.
    */
   public void checkAddScheduleTaskSavable(ScheduleTaskMetaData taskMetaData, boolean enabled,
                                           boolean deleteIfNotScheduledToRun, long startDate,
                                           long endDate, String description, String locale,
                                           ScheduleTask.ExecuteAsID executeAsID,
                                           List<ScheduleCondition> conditions,
                                           List<ScheduleAction> actions, String linkUri,
                                           List<EmailZipPasswordSpec> emailZipPasswords,
                                           Principal user)
      throws Exception
   {
      IdentityID owner = IdentityID.getIdentityIDFromKey(taskMetaData.getTaskOwnerId());

      if(owner == null) {
         throw new MissingResourceException(taskMetaData.getTaskOwnerId());
      }

      inetsoft.sree.schedule.ScheduleTask task = buildNewTask(taskMetaData, owner, enabled,
         deleteIfNotScheduledToRun, startDate, endDate, description, locale, executeAsID,
         conditions, actions, linkUri, null, emailZipPasswords, user);
      // Bug #82615, the refusals of the save the task is created with, then the task it builds
      task = scheduleTaskService.createTask(toEditorModel(task, null, user), null, linkUri, user,
                                            true, ScheduleTaskScope.PERMITTED, false);
      scheduleManager.checkScheduleTaskSave(task.getTaskId(), task, user);
   }

   /**
    * Runs every check {@link #addScheduleTask} makes on the owner and execute-as identity before it
    * changes anything, so a caller can tell a refusal that wrote nothing apart from a failure of
    * the write itself (Bug #79426).
    *
    * @throws UnauthorizedAccessException if the caller lacks a required right.
    * @throws MessageException if the execute-as identity doesn't resolve.
    */
   public void checkAddScheduleTaskAllowed(IdentityID owner, ScheduleTask.ExecuteAsID executeAsID,
                                           Principal user)
      throws Exception
   {
      checkPermission(user);
      requireOwnerResolves(owner, user);
      checkOwnerPermission(user, owner, executeAsID);
   }

   /**
    * Refuses a task owner that isn't an existing user, so a change plan can reject it at preview
    * and apply can refuse it again if the user was removed in between (Bug #79828). A group, a
    * role, an unknown name, an unknown organization, a missing organization, and the built-in
    * system and anonymous users can't own a task. The check holds with security disabled too,
    * where the virtual provider reports only its own users. The owner is looked up in its own
    * organization, since a site admin may own a task of another organization.
    *
    * <p>Two owners are accepted without a lookup, the caller itself and the owner the task editor
    * derives for a new task, which is the caller's name in an organization that has no admin
    * ({@link SUtil#getOwnerForNewTask(IdentityID, String)}), so a task the editor can create can be
    * created here as well.
    *
    * @throws MessageException if the owner can't own a task, naming the reason.
    */
   public void requireOwnerResolves(IdentityID owner, Principal user) {
      if(owner == null || owner.getName() == null || owner.getName().isBlank()) {
         throw new MessageException("name is required");
      }

      if(owner.getOrgID() == null || owner.getOrgID().isBlank()) {
         throw new MessageException("orgID is required");
      }

      if(XPrincipal.SYSTEM.equals(owner.getName()) ||
         XPrincipal.ANONYMOUS.equals(owner.getName()))
      {
         throw new MessageException(
            "user \"" + owner.getName() + "\" is a built-in user and cannot own a task");
      }

      SecurityProvider provider = securityEngine.getSecurityProvider();

      if(provider == null || provider.getOrganization(owner.getOrgID()) == null) {
         throw new MessageException("organization \"" + owner.getOrgID() + "\" does not exist");
      }

      IdentityID callerID = user == null ? null : IdentityID.getIdentityIDFromKey(user.getName());

      if(Tool.equals(callerID, owner) ||
         provider.getUser(owner) != null ||
         Tool.equals(SUtil.getOwnerForNewTask(callerID, owner.getOrgID()), owner))
      {
         return;
      }

      String reason = scheduleService.isSecurityEnabled() ?
         "a group or role cannot own a task" :
         "security is disabled, so only the built-in admin user exists";
      throw new MessageException("user \"" + owner.getName() + "\" does not exist in " +
                                 "organization \"" + owner.getOrgID() + "\" (" + reason + ")");
   }

   /**
    * Bug #80027, Gap 2: refuses a schedule-task-import owner in an organization that does not
    * exist, so a task is never stored under one. Deliberately narrower than {@link
    * #requireOwnerResolves} -- that also refuses a built-in system/anonymous owner or one needing
    * a user lookup, which an imported task legitimately carries (an internal task's own owner is
    * {@code XPrincipal.SYSTEM}, same as EM's own import deliberately sets it) -- only the
    * organization-existence check applies to an imported owner.
    *
    * @throws MessageException naming the owner and the missing organization.
    */
   public void requireOwnerOrganizationExists(IdentityID owner) {
      if(owner == null || owner.getOrgID() == null || owner.getOrgID().isBlank()) {
         return;
      }

      SecurityProvider provider = securityEngine.getSecurityProvider();

      if(provider != null && provider.getOrganization(owner.getOrgID()) == null) {
         throw new MessageException("owner \"" + owner.getName() + "\" is in organization \"" +
            owner.getOrgID() + "\", which does not exist");
      }
   }

   /**
    * Bug #78125, an execute-as identity that doesn't resolve is refused instead of being stored as
    * no identity, which would make the task run as its owner. The owner itself is accepted, a task
    * without an execute-as identity runs as its owner.
    */
   private void requireExecuteAsResolved(IdentityID owner, ScheduleTask.ExecuteAsID executeAsID,
                                         Identity identity)
   {
      if(identity == null && !(executeAsID.getType() == ScheduleTask.ExecuteAsID.Type.USER &&
         Tool.equals(owner, executeAsID.getIdentityID())))
      {
         String type = executeAsID.getType() == ScheduleTask.ExecuteAsID.Type.USER ?
            "user" : "group";
         String reason = scheduleService.isSecurityEnabled() ?
            "does not exist in the security provider" :
            "cannot be validated while security is disabled";
         throw new MessageException(
            "The execute-as " + type + " " + executeAsID.getIdentityID() + " " + reason);
      }
   }

   /**
    * Gets the Identity type (USER or GROUP) of an execute-as identity.
    */
   private static int getIdentityType(ScheduleTask.ExecuteAsID executeAsID) {
      return executeAsID.getType() == ScheduleTask.ExecuteAsID.Type.USER ?
         Identity.USER : Identity.GROUP;
   }

   /**
    * Rejects a client-supplied action whose asset id(s) embed an organization other than the
    * caller's, so an org admin cannot reference another organization's asset by id when creating a
    * schedule task action. Mirrors {@code ScheduleApiService#checkActionOrgBoundary}.
    */
   private void checkActionOrgBoundary(ScheduleAction action, Principal user) throws Exception {
      if(action instanceof ViewsheetAction viewsheetAction) {
         checkAssetOrgBoundary(viewsheetAction.getViewsheet(), user);
      }
      else if(action instanceof BatchAction batchAction) {
         checkAssetOrgBoundary(batchAction.getQueryEntry(), user);
         checkBatchActionInternalTaskTarget(batchAction, user);
      }
      else if(action instanceof IndividualAssetBackupAction backupAction &&
              backupAction.getAssetIdentifiers() != null)
      {
         for(String identifier : backupAction.getAssetIdentifiers()) {
            // Bug #77954, an identifier that names no asset would be stored as a null asset
            if(identifier == null || XAssetUtil.createXAsset(identifier) == null) {
               throw new MissingResourceException(
                  "The backup asset " + identifier + " is not a valid asset identifier");
            }

            // Only sheet-type assets (worksheet/viewsheet) expose a reliable per-org identity --
            // see ScheduleApiService#checkActionOrgBoundary's own comment for why the org must be
            // read from the raw identifier rather than XAsset.parseIdentifier()'s AssetEntry.
            if(XAssetUtil.createXAsset(identifier) instanceof AbstractSheetAsset) {
               int idx = identifier.indexOf('^');

               if(idx >= 0) {
                  checkAssetOrgBoundary(identifier.substring(idx + 1), user);
               }
            }
         }
      }
   }

   /**
    * Bug #77954, checks the assets of a backup action as the EM and portal task editors do: the
    * caller must be permitted to export every asset. Mirrors {@code
    * ScheduleApiService#checkBackupAssetsPermitted} for an added task, which has no stored assets.
    */
   private void checkBackupAssetsPermitted(ScheduleAction action, IdentityID owner, Principal user)
      throws UnauthorizedAccessException
   {
      if(!(action instanceof IndividualAssetBackupAction backupAction) ||
         backupAction.getAssetIdentifiers() == null)
      {
         return;
      }

      for(String identifier : backupAction.getAssetIdentifiers()) {
         // not null, checkActionOrgBoundary() is called first and rejects an invalid identifier
         XAsset asset = XAssetUtil.createXAsset(identifier);
         // the same resource path as the task editor and the run-time check use
         String path = asset.getPath() == null ? null : SUtil.getUnscopedPath(asset.getPath());

         if(!XAssetExportPermission.isPermitted(asset, path, true, user)) {
            throw new UnauthorizedAccessException(
               "The backup asset " + identifier + " may not be exported by " +
               (user == null ? null : user.getName()));
         }

         checkBackupAssetOwnerOrganization(asset, identifier, owner);
      }
   }

   /**
    * Bug #82341, a sheet of another organization than the task owner's is refused, the way the
    * owner's READ check refuses a viewsheet action sheet. The organization is read from the raw
    * identifier, {@code XAsset.parseIdentifier()} replaces it with the current organization, so a
    * site admin's task of another organization would otherwise back up the same path of its own
    * organization. Only in multi-tenant mode, the same organization comparison as the save check
    * of the viewsheet action ({@link ScheduleManager#isForeignOrganization}).
    */
   private void checkBackupAssetOwnerOrganization(XAsset asset, String identifier,
                                                  IdentityID owner)
      throws UnauthorizedAccessException
   {
      int idx = identifier.indexOf('^');

      if(!(asset instanceof AbstractSheetAsset) || owner == null || idx < 0 ||
         !SUtil.isMultiTenant())
      {
         return;
      }

      AssetEntry entry = AssetEntry.createAssetEntry(identifier.substring(idx + 1));

      if(entry != null && entry.getOrgID() != null &&
         !Tool.equals(entry.getOrgID(), owner.orgID, false) &&
         ScheduleManager.isForeignOrganization(
            entry.getOrgID(), owner.orgID, SUtil.getScheduleTaskOwnerPrincipal(owner, null, false)))
      {
         throw new UnauthorizedAccessException(
            "The backup asset " + identifier + " may not be exported by the task owner " +
            owner.convertToKey() + ", it is in another organization");
      }
   }

   /**
    * Bug #77531, refuses a BatchAction whose target is one of the internal tasks unless the
    * caller is a site admin. Mirrors {@code ScheduleApiService#checkBatchActionInternalTaskTarget},
    * checked against the raw, client-supplied task name.
    */
   private void checkBatchActionInternalTaskTarget(BatchAction batchAction, Principal user)
      throws Exception
   {
      if(ScheduleManager.isInternalTask(batchAction.getTaskName()) &&
         !OrganizationManager.getInstance().isSiteAdmin(user))
      {
         throw new UnauthorizedAccessException();
      }
   }

   private void checkAssetOrgBoundary(String assetId, Principal user) throws Exception {
      if(assetId == null || !(user instanceof XPrincipal principal) ||
         OrganizationManager.getInstance().isSiteAdmin(user))
      {
         return;
      }

      AssetEntry entry = AssetEntry.createAssetEntry(assetId);

      if(entry != null && entry.getOrgID() != null &&
         !Tool.equals(entry.getOrgID(), principal.getCurrentOrgId()))
      {
         throw new UnauthorizedAccessException();
      }
   }

   /**
    * @param identity the execute-as identity returned by checkOwnerPermission().
    */
   private inetsoft.sree.schedule.ScheduleTask convertTask(ScheduleTask task, Identity identity) {
      inetsoft.sree.schedule.ScheduleTask output = new inetsoft.sree.schedule.ScheduleTask();
      output.setName(task.getName());
      output.setOwner(task.getOwner());
      output.setDescription(task.getDescription());
      output.setLocale(task.getLocale());

      // Bug #77297, an omitted end date is 0 in a create request, which is no end date rather
      // than an end in 1970 that keeps the task from ever being scheduled
      if(task.getEndDate() > 0) {
         output.setEndDate(new Date(task.getEndDate()));
      }

      // Bug #79432, same for an omitted start date: 0 is no start date, as in EM, rather than a
      // start in 1970 stored on the task
      if(task.getStartDate() > 0) {
         output.setStartDate(new Date(task.getStartDate()));
      }

      output.setEnabled(task.isEnabled());
      output.setDeleteIfNoMoreRun(task.isDeleteIfNotScheduledToRun());

      if(identity != null) {
         output.setIdentity(identity);
      }

      return output;
   }

   private ScheduleTask convertTask(inetsoft.sree.schedule.ScheduleTask task) {
      ScheduleTask result = new ScheduleTask(task);
      result.setDescription(task.getDescription());
      result.setLocale(task.getLocale());
      result.setDeleteIfNotScheduledToRun(task.isDeleteIfNoMoreRun());
      result.setStatus(getStatus(task));

      if(task.getStartDate() != null) {
         result.setStartDate(task.getStartDate().getTime());
      }

      if(task.getEndDate() != null) {
         result.setEndDate(task.getEndDate().getTime());
      }

      if(task.getIdentity() != null) {
         ScheduleTask.ExecuteAsID.Type type =
            ScheduleTask.ExecuteAsID.Type.values()[task.getIdentity().getType()];
         result.setExecuteAsID(new ScheduleTask.ExecuteAsID(type, task.getIdentity().getIdentityID()));
      }
      else {
         ScheduleTask.ExecuteAsID executeAsID =
            new ScheduleTask.ExecuteAsID(ScheduleTask.ExecuteAsID.Type.USER, task.getOwner());
         result.setExecuteAsID(executeAsID);
      }

      return result;
   }

   private inetsoft.sree.schedule.ScheduleAction convertAction(ScheduleAction action) {
      if(action instanceof ViewsheetAction) {
         return convertAction((ViewsheetAction) action);
      }
      else if(action instanceof BatchAction) {
         return convertAction((BatchAction) action);
      }
      else if(action instanceof IndividualAssetBackupAction) {
         return convertAction((IndividualAssetBackupAction) action);
      }
      else {
         throw new IllegalArgumentException("Unsupported action type: " + action);
      }
   }

   private inetsoft.sree.schedule.ViewsheetAction convertAction(ViewsheetAction action) {
      inetsoft.sree.schedule.ViewsheetAction output = new inetsoft.sree.schedule.ViewsheetAction();
      output.setViewsheet(action.getViewsheet());
      output.setBookmarks(new String[]{action.getBookmarkName()});
      output.setBookmarkUsers(new IdentityID[]{action.getBookmarkUser()});
      // bookmarkTypes must stay parallel to bookmarks/bookmarkUsers -- both branches always set
      // it, defaulting to PRIVATE when the caller didn't specify one, so the internal
      // ViewsheetAction's getBookmarkTypes() is never null (see the read-side constructor, which
      // indexes into it unconditionally).
      output.setBookmarkTypes(new int[]{
         action.getBookmarkType() != null
            ? action.getBookmarkType().code() : ViewsheetAction.BookmarkType.PRIVATE.code()
      });

      if(action.getBookmarkNames() != null && !action.getBookmarkNames().isEmpty()) {
         if(action.getBookmarkUsers() == null ||
            action.getBookmarkUsers().size() != action.getBookmarkNames().size())
         {
            throw new IllegalArgumentException(
               "bookmarkUsers is required and must have one entry per bookmarkNames entry when " +
               "bookmarkNames is set (bookmarkNames has " + action.getBookmarkNames().size() +
               " entries, bookmarkUsers has " +
               (action.getBookmarkUsers() == null ? "none" : action.getBookmarkUsers().size()) +
               ")");
         }

         output.setBookmarks(action.getBookmarkNames().toArray(new String[0]));
         output.setBookmarkUsers(action.getBookmarkUsers().toArray(new IdentityID[0]));
         output.setBookmarkTypes(action.getBookmarkTypes() != null
            ? convertBookmarkTypes(action.getBookmarkTypes())
            : action.getBookmarkNames().stream()
                 .mapToInt(n -> ViewsheetAction.BookmarkType.PRIVATE.code())
                 .toArray());
      }

      populateSaveToServerFilePaths(action, output);

      if(!action.getEmails().isEmpty()) {
         String recipients = String.join(",", action.getEmails());
         output.setEmails(recipients);
      }

      if(!action.getNotifies().isEmpty()) {
         String recipients = String.join(",", action.getNotifies());
         output.setNotifications(recipients);

         if(action.isNotifyIfFailed() != null) {
            output.setNotifyError(action.isNotifyIfFailed());
         }

         if(action.isNotifyLink() != null) {
            output.setLink(action.isNotifyLink());
         }
      }

      String format = action.getFormat() != null ?
         FileFormatInfo.EXPORT_ALL_NAMES[action.getFormat().getTypeValue()] : null;

      RepletRequest request = new RepletRequest();

      for(Map.Entry<String, Object> e : action.getParameters().entrySet()) {
         if(e.getValue() instanceof Map) {
            request.setParameter(e.getKey(), convertParameter(String.valueOf(e.getKey()), (Map) e.getValue()));
         }
         else {
            request.setParameter(e.getKey(), e.getValue());
         }
      }

      output.setViewsheetRequest(request);

      output.setFrom(action.getSender());
      output.setFileFormat(format);
      output.setSubject(action.getSubject());
      output.setMessage(action.getMessage());
      output.setMessageHtml(action.isHtmlMessage());
      setEmailProperties(action, output);

      populateScheduleAlerts(action, output);
      output.setSaveToServerMatch(action.isSaveToServerMatch());
      output.setSaveToServerExpandSelections(action.isSaveToServerExpandSelections());
      output.setSaveToServerOnlyDataComponents(action.isSaveToServerOnlyDataComponents());
      output.setSaveExportAllTabbedTables(action.isSaveExportAllTabbedTables());

      if(action.getSaveToServerCsvConfig() != null) {
         CSVConfig config = new CSVConfig();
         inetsoft.web.api.schedule.CSVConfig configModel = action.getSaveToServerCsvConfig();
         config.setDelimiter(configModel.getDelimiter());
         config.setQuote(configModel.getQuote());
         config.setKeepHeader(configModel.isKeepHeader());
         config.setTabDelimited(configModel.isTabDelimited());
         config.setExportAssemblies(configModel.getSelectedAssemblies());
         output.setSaveCSVConfig(config);
      }

      output.setViewsheetRequest(request);

      return output;
   }

   private int[] convertBookmarkTypes(List<ViewsheetAction.BookmarkType> bookmarkTypes) {
      int[] codes = new int[bookmarkTypes.size()];

      for(int i = 0; i < bookmarkTypes.size(); i++) {
         ViewsheetAction.BookmarkType type = bookmarkTypes.get(i);

         if(type == null) {
            throw new IllegalArgumentException(
               "bookmarkTypes[" + i + "] is not a recognized bookmark type");
         }

         codes[i] = type.code();
      }

      return codes;
   }

   private Object convertParameter(String name, Map map) {
      if(!map.containsKey("value")) {
         return map;
      }

      if(!map.containsKey("dataType")) {
         return map.get("value");
      }

      String value = String.valueOf(map.get("value"));
      String type = (String) map.get("dataType");
      String valueType = map.get("type") != null && map.get("type").equals(ConditionValueModel.EXPRESSION) ?
         ConditionValueModel.EXPRESSION : ConditionValueModel.VALUE;
      boolean array = map.containsKey("array") && (Boolean) map.get("array");
      DynamicParameterValue parameterValue = new DynamicParameterValue(value, valueType, type);

      if(array) {
         return scheduleConditionService.getParamValueAsArray(type, value);
      }
      else if(valueType.equals(ConditionValueModel.VALUE)) {
         // getParamValueAsType swallows a parse failure and keeps the raw String, which is saved
         // but cannot be read back (RepletRequest does Integer/Double.valueOf unguarded), so the
         // whole action is dropped when the task reloads. Reject here, scoped to this admin path;
         // the shared service is also used by EM and the public API and is left unchanged.
         validateParameterValue(name, type, value);
         parameterValue.setValue(scheduleConditionService.getParamValueAsType(type, new DynamicValueModel(value)));
      }

      return parameterValue;
   }

   private void validateParameterValue(String name, String type, String value) {
      try {
         if("integer".equals(type)) {
            Integer.valueOf(value);
         }
         else if("double".equals(type)) {
            Double.valueOf(value);
         }
      }
      catch(NumberFormatException ex) {
         throw new IllegalArgumentException("Parameter '" + name + "' has dataType " + type +
            " but its value '" + value + "' is not a valid " + type);
      }
   }

   private inetsoft.sree.schedule.BatchAction convertAction(BatchAction action) {
      inetsoft.sree.schedule.BatchAction output = new inetsoft.sree.schedule.BatchAction();
      output.setTaskId(ScheduleManager.getTaskId(action.getOwner(), action.getTaskName(), null));
      output.setQueryParameters(action.getQueryParameters());
      output.setQueryEntry(AssetEntry.createAssetEntry(action.getQueryEntry()));
      output.setEmbeddedParameters(convertEmbeddedParameters(action.getEmbeddedParameters()));

      return output;
   }

   private List<Map<String, Object>> convertEmbeddedParameters(List<Map<String, Object>> parameters) {
      ArrayList<Map<String, Object>> embeddedParameters = new ArrayList<>();

      for(Map<String, Object> row : parameters) {
         HashMap<String, Object> convertedRow = new HashMap<>();

         for(Map.Entry e : row.entrySet()) {
            if(e.getValue() instanceof Map) {
               convertedRow.put(e.getKey().toString(), convertParameter(e.getKey().toString(), (Map) e.getValue()));
            }
            else {
               convertedRow.put(e.getKey().toString(), e.getValue());
            }
         }

         embeddedParameters.add(convertedRow);
      }

      return embeddedParameters;
   }

   private inetsoft.sree.schedule.IndividualAssetBackupAction convertAction(IndividualAssetBackupAction action) {
      inetsoft.sree.schedule.IndividualAssetBackupAction output = new inetsoft.sree.schedule.IndividualAssetBackupAction();
      ServerPathInfo pathInfo = action.getPathInfo();

      if(pathInfo != null) {
         inetsoft.sree.schedule.ServerPathInfo info = new inetsoft.sree.schedule.ServerPathInfo();

         if(pathInfo.isUseCredential()) {
            info.setUseCredential(true);
            info.setSecretId(pathInfo.getSecretId());
         }
         else {
            info.setUsername(pathInfo.getUserName());
            info.setPassword(getNewPassword(pathInfo.getPassword()));
         }

         // Bug #77957, set the path last, so that a password in the path wins over the fields as
         // it does when the file is uploaded
         info.setPath(pathInfo.getPath());
         output.setServerPaths(info);
      }

      List<String> identifiers = action.getAssetIdentifiers();

      if(identifiers != null) {
         List<XAsset> assets = identifiers.stream()
            .map(identifier -> XAssetUtil.createXAsset(identifier))
            .collect(Collectors.toList());
         output.setAssets(assets);
      }

      output.setEncoding(action.isEncoding());
      return output;
   }

   private void populateSaveToServerFilePaths(ViewsheetAction action, inetsoft.sree.schedule.ViewsheetAction output) {
      for(ViewsheetAction.SaveToServerFilePath filePath : action.getSaveToServerFilePaths()) {
         if(filePath.getPath() != null && filePath.getFormat() != null) {
            inetsoft.sree.schedule.ServerPathInfo info;

            if(filePath.isUseCredential()) {
               // Bug #77957, set the path last, so that a password in the path wins over the
               // secret as it does when the file is uploaded
               info = new inetsoft.sree.schedule.ServerPathInfo();
               info.setUseCredential(true);
               info.setSecretId(filePath.getSecretId());
               info.setPath(filePath.getPath());
            }
            else {
               String password = filePath.getPassword();

               // Bug #77958, the portal gives a path inside a server location the location's
               // stored password: the plugin only sees the masked one
               if(Util.PLACEHOLDER_PASSWORD.equals(password)) {
                  password = Tool.defaultIfNull(
                     getServerLocationPassword(filePath.getPath(), filePath.getUsername()),
                     password);
               }

               info = new inetsoft.sree.schedule.ServerPathInfo(
                  filePath.getPath(), filePath.getUsername(), getNewPassword(password));
            }

            output.setFilePath(filePath.getFormat().getTypeValue(), info);

            if(filePath.getFormat() == ViewsheetAction.Format.CSV && output.getSaveCSVConfig() == null) {
               output.setSaveCSVConfig(new CSVConfig());
            }
         }
      }
   }

   /**
    * Bug #77937, the API returns a stored password as {@link Util#PLACEHOLDER_PASSWORD}. A task
    * added here has no stored password to keep, so the placeholder is never stored as the
    * password itself. Mirrors {@code ScheduleApiService#resolvePlaceholderPassword} for an added
    * task.
    */
   private static String getNewPassword(String password) {
      return Util.PLACEHOLDER_PASSWORD.equals(password) ? null : password;
   }

   /**
    * The stored password of the server location {@code path} is in, the one the portal gives such
    * a path when its placeholder is saved (Bug #77958). Server locations are FTP and SFTP
    * folders, so any other path has none and the configuration is not read for it.
    *
    * @return the password, {@code null} when no location with a password matches.
    */
   static String getServerLocationPassword(String path, String username) {
      String lower = path == null ? "" : path.toLowerCase();

      if(!lower.startsWith("ftp://") && !lower.startsWith("sftp://")) {
         return null;
      }

      return ScheduleService.getServerLocationPassword(path, username);
   }

   private void populateScheduleAlerts(ViewsheetAction action,
                                       inetsoft.sree.schedule.ViewsheetAction output)
   {
      List<ScheduleAlert> alerts = action.getAlerts();
      inetsoft.sree.schedule.ScheduleAlert[] outputAlerts =
         new inetsoft.sree.schedule.ScheduleAlert[alerts.size()];

      for(int i = 0; i < alerts.size(); i ++) {
         ScheduleAlert alert = alerts.get(i);

         if(alert.getElementId() != null && alert.getHighlightName() != null) {
            inetsoft.sree.schedule.ScheduleAlert newAlert = new inetsoft.sree.schedule.ScheduleAlert();
            newAlert.setElementId(alert.getElementId());
            newAlert.setHighlightName(alert.getHighlightName());
            outputAlerts[i] = newAlert;
         }
      }

      output.setAlerts(outputAlerts);
   }

   private void setEmailProperties(ViewsheetAction action,
                                   inetsoft.sree.schedule.ViewsheetAction output)
   {
      if(action.getCCAddresses() != null) {
         output.setCCAddresses(action.getCCAddresses());
      }

      if(action.getBCCAddresses() != null) {
         output.setBCCAddresses(action.getBCCAddresses());
      }

      if(action.isEmailMatch() != null) {
         output.setMatchLayout(action.isEmailMatch());
      }

      if(action.isEmailExpandSelections() != null) {
         output.setExpandSelections(action.isEmailExpandSelections());
      }

      if(action.isEmailOnlyDataComponents() != null) {
         output.setOnlyDataComponents(action.isEmailOnlyDataComponents());
      }

      if(action.isExportAllTabbedTables() != null) {
         output.setExportAllTabbedTables(action.isExportAllTabbedTables());
      }

      if(action.isEmailZip() != null) {
         output.setCompressFile(action.isEmailZip());
      }

      if(action.getAttachmentName() != null) {
         output.setAttachmentName(action.getAttachmentName());
      }

      if(action.isEmailLink() != null) {
         output.setDeliverLink(action.isEmailLink());
      }

      if(action.getEmailCSVConfig() != null) {
         CSVConfig config = new CSVConfig();
         inetsoft.web.api.schedule.CSVConfig configModel = action.getEmailCSVConfig();
         config.setDelimiter(configModel.getDelimiter());
         config.setQuote(configModel.getQuote());
         config.setKeepHeader(configModel.isKeepHeader());
         config.setTabDelimited(configModel.isTabDelimited());
         config.setExportAssemblies(configModel.getSelectedAssemblies());
         output.setEmailCSVConfig(config);
      }
   }

   private ScheduleAction convertAction(inetsoft.sree.schedule.ScheduleAction action) {
      if(action instanceof inetsoft.sree.schedule.ViewsheetAction) {
         return new ViewsheetAction((inetsoft.sree.schedule.ViewsheetAction) action);
      }
      else if(action instanceof inetsoft.sree.schedule.BatchAction) {
         BatchAction batchAction = new BatchAction((inetsoft.sree.schedule.BatchAction) action);
         updateBatchActionEmbeddedParameters(batchAction);
         return batchAction;
      }
      else if(action instanceof inetsoft.sree.schedule.IndividualAssetBackupAction) {
         return new IndividualAssetBackupAction((inetsoft.sree.schedule.IndividualAssetBackupAction) action);
      }
      else {
         throw new IllegalArgumentException("Unsupported action type: " + action);
      }
   }

   private void updateBatchActionEmbeddedParameters(BatchAction batchAction) {
      List<Map<String, Object>> parameters = batchAction.getEmbeddedParameters();
      List<Map<String, Object>> result = new ArrayList<>();

      for(Map<String, Object> parameter : parameters) {
         RepletRequest repletRequest = new RepletRequest();

         for(String paramName : parameter.keySet()) {
            repletRequest.setParameter(paramName, parameter.get(paramName));
         }

         AddParameterDialogModel[] paraModels = scheduleConditionService.getParameterModelList(repletRequest)
            .toArray(new AddParameterDialogModel[0]);

         for(AddParameterDialogModel paraModel : paraModels) {
            Map<String, Object> paramProperties = new HashMap<>();
            DynamicValueModel value = paraModel.value();

            if(value == null) {
               continue;
            }

            if(!Tool.isEmptyString(value.getType())) {
               paramProperties.put("type", value.getType());
            }

            if(!Tool.isEmptyString(value.getDataType())) {
               paramProperties.put("dataType", value.getDataType());
            }

            if(paraModel.array()) {
               paramProperties.put("array", paraModel.array());
            }

            paramProperties.put("value", value.getValue());
            Map<String, Object> param = new HashMap<>();
            param.put(paraModel.name(), paramProperties);
            result.add(param);
         }
      }

      batchAction.setEmbeddedParameters(result);
   }

   private inetsoft.sree.schedule.ScheduleTask getTask(String taskId, Principal user) throws Exception
   {
      checkPermission(user);
      inetsoft.sree.schedule.ScheduleTask task = repository.getScheduleTask(taskId);

      if(task == null) {
         throw new MissingResourceException(taskId);
      }

      checkPermission(user, taskId, ResourceAction.READ);
      return task;
   }

   private ScheduleTaskStatus getStatus(inetsoft.sree.schedule.ScheduleTask task) {
      TaskActivity activity = scheduleService.getActivity(task.getTaskId());
      ScheduleTaskStatus status = new ScheduleTaskStatus(activity);
      status.setTask(task.getTaskId());
      return status;
   }

   private final AnalyticRepository repository;
   private final ScheduleManager scheduleManager;
   private final ScheduleService scheduleService;
   private final ScheduleConditionService scheduleConditionService;
   private final ScheduleTaskService scheduleTaskService;
   private final SecurityEngine securityEngine;
   private final ScheduleTaskIdentityChecker identityChecker;
   private final ScheduleTaskFolderService taskFolderService;
   private final EMScheduleTaskActionServiceProxy actionService;
   private static final Logger LOG =
      LoggerFactory.getLogger(AdminScheduleGateway.class);
}
