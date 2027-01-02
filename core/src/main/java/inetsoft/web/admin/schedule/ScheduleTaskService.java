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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import inetsoft.report.io.Builder;
import inetsoft.report.io.ExportType;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.dep.ScheduleTaskAsset;
import inetsoft.util.dep.XAsset;
import inetsoft.util.log.LogLevel;
import inetsoft.web.security.auth.ResourceExistsException;
import inetsoft.web.RecycleUtils;
import inetsoft.web.admin.content.repository.model.ExportFormatModel;
import inetsoft.web.admin.general.model.model.SMTPAuthType;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeRangeModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.sql.Timestamp;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class ScheduleTaskService {
   @Autowired
   public ScheduleTaskService(AnalyticRepository analyticRepository,
                              ScheduleManager scheduleManager,
                              ScheduleService scheduleService,
                              ScheduleConditionService scheduleConditionService,
                              SecurityProvider securityProvider,
                              ScheduleTaskFolderService scheduleTaskFolderService,
                              SecurityEngine securityEngine)
   {
      this.analyticRepository = analyticRepository;
      this.scheduleManager = scheduleManager;
      this.scheduleService = scheduleService;
      this.scheduleConditionService = scheduleConditionService;
      this.securityProvider = securityProvider;
      this.scheduleTaskFolderService = scheduleTaskFolderService;
      this.securityEngine = securityEngine;
      this.identityChecker = new ScheduleTaskIdentityChecker(securityProvider);
   }

   public ScheduleTaskDialogModel getNewTaskDialogModel(PortalNewTaskRequest model,
                                                        Principal principal) throws Exception
   {
      // Bug #85245, the Schedule tab's task isn't stored until its first save
      return getNewTaskDialogModel(model.getConditionModel(), principal, false, false,
         model.getParentEntry(), null);
   }

   /**
    * Bug #85245, the first save of a task the Schedule tab got from
    * {@link #getNewTaskDialogModel(PortalNewTaskRequest, Principal)}: stores it in the folder,
    * with nothing left behind when the save is refused.
    *
    * @param model          the task, its {@code oldTaskName} is ignored.
    * @param parent         the task folder, null for the root folder.
    * @param conditionModel the condition the new task was requested with, null for the default.
    */
   public ScheduleTaskDialogModel createPortalTask(ScheduleTaskEditorModel model,
                                                   AssetEntry parent,
                                                   ScheduleConditionModel conditionModel,
                                                   String linkURI, Principal principal)
      throws Exception
   {
      // the new task is the one the editor showed, the save restores from it the fields the
      // principal may not change
      ScheduleCondition condition = getNewTaskCondition(conditionModel, principal, null);
      ScheduleTask task = createTask(model, parent, linkURI, principal, false,
                                     ScheduleTaskScope.PERMITTED, true, condition);
      return getDialogModel(task.getTaskId(), principal);
   }

   public ScheduleTaskDialogModel getNewTaskDialogModel(ScheduleConditionModel model,
                                                        Principal principal, boolean save,
                                                        boolean em,  AssetEntry parent,
                                                        String timeZoneId)
      throws Exception
   {
      return getNewTaskDialogModel(model, principal, save, em, parent, timeZoneId, null);
   }

   public ScheduleTaskDialogModel getNewTaskDialogModel(ScheduleConditionModel model,
                                                        Principal principal, boolean save,
                                                        boolean em,  AssetEntry parent,
                                                        String timeZoneId, String orgId)
      throws Exception
   {
      checkOrganizationAccess(orgId, principal);
      String originalOrg = OrganizationContextHolder.getCurrentOrgId();

      if(!Tool.isEmptyString(orgId)) {
         OrganizationContextHolder.setCurrentOrgId(orgId);
      }

      try {
         return createNewTaskDialogModel(model, principal, save, em, parent, timeZoneId);
      }
      finally {
         if(!Tool.isEmptyString(orgId)) {
            OrganizationContextHolder.setCurrentOrgId(originalOrg);
         }
      }
   }

   private ScheduleTaskDialogModel createNewTaskDialogModel(ScheduleConditionModel model,
                                                            Principal principal, boolean save,
                                                            boolean em,  AssetEntry parent,
                                                            String timeZoneId)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      IdentityID currentUser = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID owner = SUtil.getOwnerForNewTask(currentUser);

      if(!identityChecker.isNewTaskOwnerAllowed(owner, principal)) {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized creation of a task owned by \"%s\" by %s, the owner doesn't exist " +
            "and has the name of a site admin", owner, principal));
      }

      String taskId = (owner != null ? owner.convertToKey() : principal.getName()) + ":" +
         catalog.getString("newTaskName");
      int duplicateNameIndex;

      for(duplicateNameIndex = 1; duplicateNameIndex < Integer.MAX_VALUE; duplicateNameIndex++) {
         if(scheduleManager.getScheduleTask(taskId + duplicateNameIndex) == null) {
            taskId += duplicateNameIndex;
            break;
         }
      }

      String taskName = catalog.getString("newTaskName") + duplicateNameIndex;

      ScheduleTask task = new ScheduleTask(taskName);
      task.addCondition(getNewTaskCondition(model, principal, timeZoneId));
      task.setOwner(owner);

      if(save) {
         // log create task action
         ActionRecord actionRecord;
         String actionName = ActionRecord.ACTION_NAME_CREATE;
         String objectType = ActionRecord.OBJECT_TYPE_TASK;
         Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
         actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, taskId,
                                         objectType, actionTimestamp,
                                         ActionRecord.ACTION_STATUS_FAILURE,
                                         null);

         try {
            scheduleManager.setScheduleTask(taskId, task, parent, principal);
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
         }
         catch(Exception ex) {
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
            actionRecord.setActionError(ex.getMessage());

            throw ex;
         }
         finally {
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }

      if(save) {
         return getDialogModel(taskId, principal, em);
      }

      // the same access check as on a stored task
      if(!canDeleteTask(task, principal)) {
         throw new SecurityException(String.format("Unauthorized access to resource \"%s\" by %s",
            task, principal));
      }

      return createTaskDialogModel(task, taskId, taskName,
         Calendar.getInstance().getTimeZone().getDisplayName(), principal, em);
   }

   /**
    * The condition a new task starts with: the requested one, or the default when none is
    * requested or the principal may not pick its start time.
    */
   private ScheduleCondition getNewTaskCondition(ScheduleConditionModel model,
                                                 Principal principal, String timeZoneId)
      throws Exception
   {
      if(model instanceof TimeConditionModel) {
         if(((TimeConditionModel) model).type() == TimeCondition.AT &&
            !securityProvider.checkPermission(
               principal, ResourceType.SCHEDULE_OPTION, "startTime", ResourceAction.READ))
         {
            model = null;
         }
      }

      if(model == null) {
         return defaultNewTaskCondition(timeZoneId);
      }

      ScheduleCondition condition = scheduleConditionService.getConditionFromModel(model);

      if(condition instanceof TimeCondition) {
         TimeCondition timeCondition = (TimeCondition) condition;

         if(timeCondition.getTimeRange() != null) {
            timeCondition.setTimeZone(null);
            timeCondition.setHour(1);
            timeCondition.setMinute(30);
         }
      }

      return condition;
   }

   /**
    * Method for getting a schedule task model
    * @param taskName   URL Decoded task Name
    */
   public ScheduleTaskDialogModel getDialogModel(String taskName, Principal principal, boolean em)
      throws Exception
   {
      taskName = Tool.byteDecode(taskName);

      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);
      ScheduleTask task = scheduleManager.getScheduleTask(taskName);
      boolean canDelete = em && ScheduleManager.isInternalTask(taskName)
         ? canDeleteInternalTask(task, principal)
         : canDeleteTask(task, principal);

      if(!canDelete) {
         throw new SecurityException(String.format("Unauthorized access to resource \"%s\" by %s",
            task, principal));
      }

      String zoneName = Calendar.getInstance().getTimeZone().getDisplayName();

      int index = taskName.indexOf(":");
      String label = index != -1 ? taskName.substring(index + 1) : taskName;
      return createTaskDialogModel(task, taskName, label, zoneName, principal, em);
   }

   public boolean canDeleteInternalTask(ScheduleTask task, Principal principal) {
      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);

      if(task == null || principal == null || engine == null) {
         return false;
      }

      // Site admins are granted directly by checkPermission(). Org admins must go through
      // checkPermission() as well so that ActionPermissionService.orgAdminActionExclusions
      // (e.g. the internal asset file backup/balance tasks/update assets dependencies tasks)
      // is consulted instead of being bypassed.
      return engine.checkPermission(principal, ResourceType.SCHEDULE_TASK,
         task.getName(), ResourceAction.WRITE);
   }

   public boolean canDeleteTask(ScheduleTask task, Principal principal) {
      if(task == null) {
         return false;
      }

      RepletEngine engine = SUtil.getRepletEngine(analyticRepository);

      if(engine != null && !engine.hasTaskPermission(task, principal)) {
         return false;
      }

      OrganizationManager organizationManager = OrganizationManager.getInstance();

      if(organizationManager.isSiteAdmin(principal) || organizationManager.isOrgAdmin(principal)) {
         return true;
      }

      try {

         if(securityEngine.checkPermission(principal, ResourceType.SECURITY_USER,
                                           task.getOwner(), ResourceAction.ADMIN))
         {
            return true;
         }
      }
      catch(Exception ignore) {
      }

      return principal != null &&
         (Tool.equals(principal.getName(), task.getOwner().convertToKey()) ||
            !scheduleManager.isDeleteOnlyByOwner(task, principal));
   }

   /**
    * Method for getting a schedule task model
    * @param taskName   URL Decoded task Name
    */
   public ScheduleTaskDialogModel getDialogModel(String taskName, Principal principal)
      throws Exception
   {
      return getDialogModel(taskName, principal, false);
   }

   private ScheduleTaskDialogModel createTaskDialogModel(ScheduleTask task, String taskName,
                                                         String label, String zoneName,
                                                         Principal principal, boolean em)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      List<TimeRangeModel> ranges = getAllowedTimeRanges(principal).stream()
         .map(r -> TimeRangeModel.builder().from(r, catalog).build())
         .collect(Collectors.toList());
      boolean startTimeEnabled = isStartTimeEnabled(principal);
      boolean timeRangeEnabled = isTimeRangeEnabled(principal);
      List<TimeZoneModel> timeZoneOptions = TimeZoneModel.getTimeZoneOptions();
      String defaultTimeProp = SreeEnv.getProperty("schedule.condition.taskDefaultTime");
      boolean taskDefaultTime = !"false".equals(defaultTimeProp);

      return ScheduleTaskDialogModel.builder()
         .name(taskName)
         .label(label)
         .taskDefaultTime(taskDefaultTime)
         .taskOptionsPaneModel(getTaskOptions(task, principal))
         .taskConditionPaneModel(getTaskConditions(task, principal))
         .taskActionPaneModel(getTaskActions(task, principal, em))
         .timeZone(zoneName)
         .timeZoneOptions(timeZoneOptions)
         .internalTask(ScheduleManager.isInternalTask(taskName))
         .timeRanges(ranges)
         .startTimeEnabled(startTimeEnabled)
         .timeRangeEnabled(timeRangeEnabled)
         .build();
   }

   /**
    * Whether the user may pick a start time in a schedule condition (the Start Time option).
    */
   public boolean isStartTimeEnabled(Principal principal) {
      return securityProvider.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "startTime", ResourceAction.READ);
   }

   /**
    * Whether the user may pick a named time range instead of a start time (the Time Range
    * option). In a multi-tenant server only the site administrator of the user's own
    * organization may.
    */
   public boolean isTimeRangeEnabled(Principal principal) {
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      String userOrgId = pId.orgID;
      boolean multitenant = SUtil.isMultiTenant();

      return (!multitenant || OrganizationManager.getInstance().isSiteAdmin(principal) &&
         Tool.equals(OrganizationManager.getInstance().getCurrentOrgID(principal), userOrgId)) &&
         securityProvider.checkPermission(
            principal, ResourceType.SCHEDULE_OPTION, "timeRange", ResourceAction.READ);
   }

   /**
    * Whether the user is in the self organization (a user of a self-registered account).
    */
   public boolean isSelfOrganization(Principal principal) {
      return principal instanceof SRPrincipal &&
         OrganizationManager.getInstance().getCurrentOrgID(principal)
            .equals(Organization.getSelfOrganizationID());
   }

   /**
    * What the portal's Execute As picker offers the user, or empty when the Options tab disables
    * the picker: security is off, the user is in the self organization, or the user can administer
    * no user at all (the users model then has no admin name). When enabled, the picker lists the
    * users and groups of the same users model the portal loads for it, nothing else (not the
    * owner that {@link #getExecuteAsUsers} appends, which only guards a save).
    */
   public Optional<ExecuteAsChoices> getExecuteAsChoices(Principal principal) {
      if(!isSecurityEnabled() || isSelfOrganization(principal)) {
         return Optional.empty();
      }

      UsersModel model = scheduleService.getUsersModel(principal);

      if(Tool.isEmptyString(model.adminName())) {
         return Optional.empty();
      }

      return Optional.of(new ExecuteAsChoices(
         Arrays.stream(model.owners()).map(IdentityIDWithLabel::getIdentityID).toList(),
         Arrays.asList(model.groups())));
   }

   /** The users and groups the portal's Execute As picker lists. */
   public record ExecuteAsChoices(List<IdentityID> users, List<IdentityID> groups) {
   }

   /**
    * The server time ranges the user may use, in the order the Schedule dialog lists them (the
    * per-range access right filters the list).
    */
   public List<TimeRange> getAllowedTimeRanges(Principal principal) {
      return TimeRange.getTimeRanges().stream()
         .filter(r -> checkPermission(r, principal))
         .sorted()
         .collect(Collectors.toList());
   }

   /**
    * What the Action tab offers the user for the delivery of a task: the schedule options
    * (Notification, Save to Disk, Email Delivery) that the server property and the user's right
    * both allow, and the Viewer's Expand Components right.
    */
   public ActionFeatures getActionFeatures(Principal principal) throws SecurityException {
      return new ActionFeatures(
         getBooleanProperty("schedule.options.notificationEmail")
            && scheduleService.checkPermission(
            principal, ResourceType.SCHEDULE_OPTION, "notificationEmail"),
         getBooleanProperty("schedule.options.saveToDisk")
            && scheduleService.checkPermission(
            principal, ResourceType.SCHEDULE_OPTION, "saveToDisk"),
         getBooleanProperty("schedule.options.emailDelivery")
            && scheduleService.checkPermission(
            principal, ResourceType.SCHEDULE_OPTION, "emailDelivery"),
         securityEngine.checkPermission(
            principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "ScheduleExpandComponents",
            ResourceAction.READ));
   }

   /**
    * The locales the Options tab offers, in its order: the stored locale code and the label the
    * dropdown shows (null when the locale file has no label for the code).
    */
   public List<LocaleOption> getLocaleOptions() {
      Properties prop = SUtil.loadLocaleProperties();
      String[] locales = Tool.split(SreeEnv.getProperty("locale.available"), ':');
      List<LocaleOption> options = new ArrayList<>();

      for(String locale : locales) {
         options.add(new LocaleOption(locale, prop.getProperty(locale)));
      }

      return options;
   }

   /**
    * The labels of the server locations the Save to Disk action offers, as its dropdown lists
    * them. The path behind a label stays on the server.
    */
   public List<String> getServerLocationLabels(Principal principal) {
      return scheduleService.getServerLocations(Catalog.getCatalog(principal)).stream()
         .map(ServerLocation::label)
         .toList();
   }

   /**
    * The server locations the Save to Disk action offers, as its dropdown lists them: the label,
    * the folder and how to log in to it. A stored password is only a placeholder; the save
    * resolves it for a path inside the location's folder.
    */
   public List<ServerLocation> getServerLocations(Principal principal) {
      return scheduleService.getServerLocations(Catalog.getCatalog(principal));
   }

   /**
    * The schedule options of the Action tab that the server and the user allow.
    */
   public record ActionFeatures(boolean notificationEmail, boolean saveToDisk,
                                boolean emailDelivery, boolean expandComponents)
   {
   }

   public record LocaleOption(String code, String label) {
   }

   public TaskConditionPaneModel getTaskConditions(@RequestParam("name") String taskId,
                                                   Principal principal)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);

      if(taskId == null || "".equals(taskId)) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      ScheduleTask task = scheduleManager.getScheduleTask(taskId);

      if(task == null) {
         throw new Exception(catalog.getString(
            "em.scheduler.taskNotFound", taskId));
      }

      return getTaskConditions(task, principal);
   }

   /** The condition pane of a task, stored or not. */
   private TaskConditionPaneModel getTaskConditions(ScheduleTask task, Principal principal)
      throws Exception
   {
      TaskConditionPaneModel.Builder builder = TaskConditionPaneModel.builder();

      // Bug #77973, the stored position identifies the condition when the editor saves it
      for(int i = 0; i < task.getConditionCount(); i++) {
         ScheduleConditionModel model =
            scheduleConditionService.getConditionModel(task.getCondition(i), principal);
         builder.addConditions(withOriginalIndex(model, i));
      }

      String timeProp = SreeEnv.getProperty("format.time");

      if(timeProp == null || "".equals(timeProp)) {
         timeProp = Tool.DEFAULT_TIME_PATTERN;
      }

      timeProp = timeProp.trim();

      return builder
         .timeProp(timeProp)
         .twelveHourSystem(Boolean.parseBoolean(SreeEnv.getProperty("schedule.time.12hours")))
         .build();
   }

   public TaskActionPaneModel getTaskActions(@RequestParam("name") String taskName,
                                             Principal principal, boolean em)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);

      if(taskName == null || "".equals(taskName)) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      ScheduleTask task = scheduleManager.getScheduleTask(taskName);

      if(task == null) {
         throw new Exception(catalog.getString(
            "em.scheduler.taskNotFound", taskName));
      }

      return getTaskActions(task, principal, em);
   }

   /** The action pane of a task, stored or not. */
   private TaskActionPaneModel getTaskActions(ScheduleTask task, Principal principal, boolean em)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      TaskActionPaneModel.Builder builder = TaskActionPaneModel.builder();

      // Bug #77973, the stored position (before the actions without a model are skipped)
      // identifies the action when the editor saves it
      for(int i = 0; i < task.getActionCount(); i++) {
         ScheduleActionModel model =
            scheduleService.getActionModel(task.getAction(i), principal, em);

         if(model != null) {
            builder.addActions(withOriginalIndex(model, i));
         }
      }

      AssetEntry[] viewsheets = scheduleService.getViewsheets(principal);
      final Map<String, String> viewsheetMap = new HashMap<>();

      for(AssetEntry entry : viewsheets) {
         String path = entry.getPath();
         path =
            entry.getScope() == AssetRepository.USER_SCOPE ? SUtil.MY_REPORT + "/" + path : path;

         final String viewsheetId = entry.toIdentifier();
         final String viewsheetPath = SUtil.localize(path, principal, true, entry);
         viewsheetMap.put(viewsheetId, viewsheetPath);
      }

      try {
         RepositoryEntry[] folderEntries = analyticRepository.getFolders(
            principal, EnumSet.of(ResourceAction.READ, ResourceAction.WRITE));

         for(RepositoryEntry folderEntry : folderEntries) {
            String folder = folderEntry.getPath();

            if(!RecycleUtils.isInRecycleBin(folder)) {
               builder.addFolderPaths(folder);
               builder.addFolderLabels(SUtil.localize(folder, principal, false));
            }
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to list folders for user: " + principal, ex);
      }

      boolean showFrom = "true".equals(SreeEnv.getProperty("mail.from.enabled", "false"));
      String fromEmail = defaultFromEmail(task.getOwner());

      boolean historyEnabled = "true".equalsIgnoreCase(SreeEnv.getProperty("mail.history.enabled"));
      ActionFeatures features = getActionFeatures(principal);

      return builder
         .securityEnabled(isSecurityEnabled())
         .administrator(scheduleService.isSecurityEnabled())
         .emailButtonVisible(getBooleanProperty("schedule.options.emailBrowserEnable"))
         .fromEmailEnabled(showFrom)
         .defaultFromEmail(fromEmail)
         .viewsheetEnabled(true)
         .notificationEmailEnabled(features.notificationEmail())
         .saveToDiskEnabled(features.saveToDisk())
         .emailDeliveryEnabled(features.emailDelivery())
         .cvsEnabled(false)
         .dashboardMap(viewsheetMap)
         .mailFormats(getMailFormats(principal))
         .vsMailFormats(getVSMailFormats())
         .saveFileFormats(getSaveFormats(principal))
         .vsSaveFileFormats(getVSSaveFormats())
         .serverLocations(scheduleService.getServerLocations(catalog))
         .expandEnabled(features.expandComponents())
         .mailHistoryEnabled(historyEnabled)
         .fipsMode(PasswordEncryption.isFipsCompliant())
         .cloudSecrets(Tool.isCloudSecrets())
         .build();
   }

   /**
    * The sender the Schedule tab shows, read-only, for an action of a task owned by
    * {@code owner}: the owner's own address (unless {@code em.mail.defaultEmailFromSelf} is off or
    * the server sends through an authenticated SMTP account), else {@code mail.from.address}.
    */
   public static String defaultFromEmail(IdentityID owner) {
      String[] emails = new String[0];

      try {
         emails = SUtil.getEmails(owner);
      } catch(Exception e) {
         // Do nothing
      }

      boolean useSelf = !"false".equals(SreeEnv.getProperty("em.mail.defaultEmailFromSelf"));
      String userEmail = useSelf && emails.length > 0 ? emails[0] : null;
      boolean smtp =
         SMTPAuthType.forValue(SreeEnv.getProperty("mail.smtp.auth")) == SMTPAuthType.GOOGLE_AUTH ||
         SMTPAuthType.forValue(SreeEnv.getProperty("mail.smtp.auth")) == SMTPAuthType.SMTP_AUTH;
      return userEmail != null && !userEmail.isEmpty() && !smtp ?
         userEmail : SreeEnv.getProperty("mail.from.address");
   }

   public boolean isTaskEnabled(String name) {
      return scheduleManager.getScheduleTask(name).isEnabled();
   }

   public void setTaskEnabled(String name, boolean enabled, Principal principal) throws Exception {
      // Bug #77213, don't mutate the cached task (for an extension task this is the instance
      // the extension reload compares against to decide whether to update the scheduler)
      ScheduleTask task = scheduleManager.getScheduleTask(name).clone();
      task.setEnabled(enabled);
      // Bug #77356: save under the resolved task id, the raw name may have been matched by the
      // legacy fallback in getScheduleTask() and would be written as a separate task
      scheduleService.saveTask(getResolvedTaskId(name, task), task, principal);
   }

   /**
    * Gets the id of a task resolved by a client supplied name, the name itself for a task that
    * has no id (a data cycle task without an owner).
    */
   private static String getResolvedTaskId(String name, ScheduleTask task) {
      return task.getType() == ScheduleTask.Type.CYCLE_TASK && task.getOwner() == null ?
         name : task.getTaskId();
   }

   /**
    * Save a task and update it's name if necessary
    */
   public ScheduleTaskDialogModel saveTask(ScheduleTaskEditorModel model, String linkURI,
                                           Principal principal)
      throws Exception
   {
      return saveTask(model, linkURI, principal, false);
   }

   /**
    * Save a task and update it's name if necessary
    */
   public ScheduleTaskDialogModel saveTask(ScheduleTaskEditorModel model, String linkURI,
                                           Principal principal, boolean em)
      throws Exception
   {
      return saveTask(model, linkURI, principal, em, ScheduleTaskScope.PERMITTED);
   }

   /**
    * Saves a task, renaming it if necessary, limited to the tasks the scope lets the caller
    * change.
    */
   public ScheduleTaskDialogModel saveTask(ScheduleTaskEditorModel model, String linkURI,
                                           Principal principal, boolean em,
                                           ScheduleTaskScope scope)
      throws Exception
   {
      return saveTask(model, linkURI, principal, em, scope, true);
   }

   /**
    * Saves a task, renaming it if necessary, limited to the tasks the scope lets the caller
    * change.
    *
    * @param addRecord false when the save is a step of a create, which audits itself as one
    *                  create and not as an edit of the task nobody has edited yet.
    */
   private ScheduleTaskDialogModel saveTask(ScheduleTaskEditorModel model, String linkURI,
                                            Principal principal, boolean em,
                                            ScheduleTaskScope scope, boolean addRecord)
      throws Exception
   {
      String orgId = model.orgId();
      checkOrganizationAccess(orgId, principal);
      String originalOrg = OrganizationContextHolder.getCurrentOrgId();

      if(!Tool.isEmptyString(orgId)) {
         OrganizationContextHolder.setCurrentOrgId(orgId);
      }

      try {
      String oldTaskName = model.oldTaskName();
      Catalog catalog = Catalog.getCatalog(principal);
      ScheduleTask task;
      boolean internalTask = ScheduleManager.isInternalTask(oldTaskName);
      // if it's an internal task, ignore the localized name
      String taskName = internalTask ? oldTaskName : model.taskName();
      String saveTaskId = null;

      if(internalTask) {
         if(scope == ScheduleTaskScope.OWN) {
            throw new inetsoft.sree.security.SecurityException(String.format(
               "Unauthorized access to resource \"%s\" by %s", oldTaskName, principal));
         }

         task = scheduleManager.getScheduleTask(oldTaskName) == null ? null :
            scheduleManager.getScheduleTask(oldTaskName).clone();

         if(task != null) {
            checkTaskIdentityPermission(model.options(), task, principal);
         }
      }
      else {
         // Bug #77856, a name made only of whitespace is as empty as no name
         if(taskName == null || taskName.trim().isEmpty()) {
            throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
         }

         IdentityID owner = null;

         if(model.options() != null && !Tool.isEmptyString(model.options().owner())) {
            owner = getIdentityId(model.options().owner(), principal);
         }

         ScheduleTask existingTask = scheduleManager.getScheduleTask(Tool.byteDecode(oldTaskName));

         if(existingTask == null) {
            throw new Exception(catalog.getString("em.scheduler.taskNotFound", oldTaskName));
         }

         checkEdit(model, existingTask, oldTaskName, owner, taskName, linkURI, catalog,
                   principal, em, scope);

         taskName = scheduleService.updateTaskName(oldTaskName, taskName, owner, principal);
         task = scheduleManager.getScheduleTask(taskName) == null ? null :
            scheduleManager.getScheduleTask(taskName).clone();

         // Bug #77356: when the task is not renamed, save under the resolved task id, the raw
         // name may have been matched by the legacy fallback in getScheduleTask() and would be
         // written as a separate task
         if(task != null && taskName.equals(Tool.byteDecode(oldTaskName))) {
            saveTaskId = getResolvedTaskId(taskName, task);
         }
      }

      if(task == null) {
         throw new Exception(catalog.getString("em.scheduler.taskNotFound", taskName));
      }

      if(internalTask && !canDeleteInternalTask(task, principal)) {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", task.getName(), principal));
      }

      // Snapshot the server-side task before applying client changes so that sanitizeConditions
      // and sanitizeAction can restore any fields the principal is not permitted to change.
      ScheduleTask originalTask = task.clone();
      Set<TimeRange> ranges = applyContent(model, task, originalTask, taskName, oldTaskName,
                                           internalTask, linkURI, catalog, principal);

      // Update Options
      if(model.options() != null) {
         setTaskOptions(model.options(), task, principal);
      }

      // Save task
      String savedId = saveTaskId != null ? saveTaskId : taskName;

      if(addRecord) {
         scheduleService.saveTask(savedId, task, principal);
      }
      else {
         scheduleService.saveTask(savedId, task, principal, false);
      }

      // Balance tasks after saving
      if(!ranges.isEmpty()) {
         TaskBalancer balancer = new TaskBalancer();

         for(TimeRange range : ranges) {
            balancer.updateTask(task, range);
         }
      }

      return getDialogModel(taskName, principal, em);
      }
      finally {
         if(!Tool.isEmptyString(orgId)) {
            OrganizationContextHolder.setCurrentOrgId(originalOrg);
         }
      }
   }

   /**
    * The checks a save of an editor model makes on the stored task before anything is written:
    * the scope, the caller's right to change the task, the owner and execute-as identity, the
    * content a task running with elevated roles may get, and the range of the conditions
    * (Bug #79236, before the rename is committed, so a refused condition leaves the task as it
    * was).
    *
    * @param owner the owner the client sent, null if it is not changed.
    */
   private void checkEdit(ScheduleTaskEditorModel model, ScheduleTask existingTask,
                          String oldTaskName, IdentityID owner, String taskName, String linkURI,
                          Catalog catalog, Principal principal, boolean em,
                          ScheduleTaskScope scope)
      throws Exception
   {
      checkScope(model, existingTask, oldTaskName, owner, principal, scope);
      checkOwnTaskId(taskName, owner, principal, scope);

      if(!canDeleteTask(existingTask, principal)) {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", oldTaskName, principal));
      }

      checkTaskIdentityPermission(model.options(), existingTask, principal);
      checkContentChangeAllowed(model, existingTask, owner, taskName, linkURI, catalog,
                                principal, em);

      for(ScheduleConditionModel condition : model.conditions()) {
         scheduleConditionService.validateModel(condition);
      }
   }

   /**
    * Refuses, in the {@link ScheduleTaskScope#OWN} scope, a task the caller does not own (a
    * task shared with their group included), a new owner other than the caller, and an
    * organization other than the caller's. The other scope relies on the permission checks.
    *
    * @param owner the owner the client sent, null if it is not changed.
    */
   private static void checkScope(ScheduleTaskEditorModel model, ScheduleTask task,
                                  String taskName, IdentityID owner, Principal principal,
                                  ScheduleTaskScope scope)
      throws inetsoft.sree.security.SecurityException
   {
      if(scope != ScheduleTaskScope.OWN) {
         return;
      }

      IdentityID caller = principal == null ? null :
         IdentityID.getIdentityIDFromKey(principal.getName());

      if(caller == null || task == null || !caller.equals(task.getOwner()) ||
         owner != null && !caller.equals(owner) ||
         !Tool.isEmptyString(model.orgId()) && !Tool.equals(model.orgId(), caller.getOrgID()))
      {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", taskName, principal));
      }
   }

   /**
    * Refuses, in the {@link ScheduleTaskScope#OWN} scope, a task name that resolves to an id in
    * another owner's namespace. A name that carries an owner key keeps that owner when it is
    * resolved, so saving or creating a task with it would move the task to that owner. An id
    * without an owner key (security disabled) has no namespace to leave.
    *
    * @param owner the owner the client sent, null if it is not changed.
    */
   private void checkOwnTaskId(String taskName, IdentityID owner, Principal principal,
                               ScheduleTaskScope scope)
      throws inetsoft.sree.security.SecurityException
   {
      if(scope != ScheduleTaskScope.OWN) {
         return;
      }

      String taskId = scheduleService.resolveTaskId(taskName, owner, principal);

      if(taskId == null || !taskId.contains(IdentityID.KEY_DELIMITER)) {
         return;
      }

      IdentityID caller = principal == null ? null :
         IdentityID.getIdentityIDFromKey(principal.getName());
      String taskOwner = ScheduleManager.getTaskMetaData(taskId).getTaskOwnerId();

      if(caller == null || !caller.convertToKey().equals(taskOwner)) {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized access to resource \"%s\" by %s", taskName, principal));
      }
   }

   /**
    * Builds the task a {@link #saveTask save} of the editor model would store, refusing what the
    * save would refuse, without storing or renaming anything. A caller can show the resolved
    * task before asking for the go-ahead; the save repeats every check.
    *
    * @return the task as it would be stored.
    */
   public ScheduleTask validateTask(ScheduleTaskEditorModel model, String linkURI,
                                    Principal principal, boolean em, ScheduleTaskScope scope)
      throws Exception
   {
      String orgId = model.orgId();
      checkOrganizationAccess(orgId, principal);
      String originalOrg = OrganizationContextHolder.getCurrentOrgId();

      if(!Tool.isEmptyString(orgId)) {
         OrganizationContextHolder.setCurrentOrgId(orgId);
      }

      try {
         Catalog catalog = Catalog.getCatalog(principal);
         String oldTaskName = Tool.byteDecode(model.oldTaskName());

         if(ScheduleManager.isInternalTask(oldTaskName)) {
            throw new MessageException(
               "An internal task cannot be checked without saving it.", LogLevel.WARN, false);
         }

         ScheduleTask existingTask = scheduleManager.getScheduleTask(oldTaskName);

         if(existingTask == null) {
            throw new Exception(catalog.getString("em.scheduler.taskNotFound", oldTaskName));
         }

         return prepareEdit(model, existingTask, oldTaskName, linkURI, catalog, principal, em,
                            scope);
      }
      finally {
         if(!Tool.isEmptyString(orgId)) {
            OrganizationContextHolder.setCurrentOrgId(originalOrg);
         }
      }
   }

   /**
    * The task a save of the editor model would make of a task, after the checks of the save.
    * Nothing is stored and the task is not changed.
    *
    * @param existingTask the task as it is stored, or the new task {@link #createTask} would
    *                     store.
    * @param oldTaskName  the id the task is stored with.
    */
   private ScheduleTask prepareEdit(ScheduleTaskEditorModel model, ScheduleTask existingTask,
                                    String oldTaskName, String linkURI, Catalog catalog,
                                    Principal principal, boolean em, ScheduleTaskScope scope)
      throws Exception
   {
      String taskName = model.taskName();

      // Bug #77856, a name made only of whitespace is as empty as no name
      if(taskName == null || taskName.trim().isEmpty()) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      IdentityID owner = null;

      if(model.options() != null && !Tool.isEmptyString(model.options().owner())) {
         owner = getIdentityId(model.options().owner(), principal);
      }

      checkEdit(model, existingTask, oldTaskName, owner, taskName, linkURI, catalog, principal,
                em, scope);
      String taskId = scheduleService.resolveTaskId(taskName, owner, principal);

      if(taskId != null && !taskId.equals(oldTaskName) &&
         scheduleManager.getScheduleTask(taskId) != null)
      {
         throw new ResourceExistsException(catalog.getString("em.schedule.task.duplicateName"));
      }

      ScheduleTask candidate = existingTask.clone();
      applyContent(model, candidate, existingTask.clone(), taskId != null ? taskId : oldTaskName,
                   oldTaskName, false, linkURI, catalog, principal);

      if(model.options() != null) {
         setTaskOptions(model.options(), candidate, principal);
      }

      // Bug #83021, the save refuses a task whose action sheet the caller or the run principal may
      // not read (and makes the manager's other save refusals); the same checks are made here so
      // a dry run refuses what the confirmed save refuses
      scheduleManager.checkReplaceScheduleTask(oldTaskName, candidate.getTaskId(), candidate,
                                               principal);
      return candidate;
   }

   /**
    * A new task the caller would own, not stored: the owner a task created from the Schedule
    * tab gets, and the condition the tab starts a task with.
    *
    * @param taskName the name of the task, without its owner.
    */
   public ScheduleTask newTask(String taskName, Principal principal) throws Exception {
      Catalog catalog = Catalog.getCatalog(principal);

      if(taskName == null || taskName.trim().isEmpty()) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      IdentityID currentUser = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID owner = SUtil.getOwnerForNewTask(currentUser);

      if(!identityChecker.isNewTaskOwnerAllowed(owner, principal)) {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized creation of a task owned by \"%s\" by %s, the owner doesn't exist " +
            "and has the name of a site admin", owner, principal));
      }

      ScheduleTask task = new ScheduleTask(taskName.trim());
      task.addCondition(defaultNewTaskCondition(null));
      task.setOwner(owner);
      return task;
   }

   /**
    * Creates a task from an editor model the way the Schedule tab does: the new task is stored
    * in the folder, then the model is saved over it. Everything the save would refuse is refused
    * before the new task is stored, and the new task is removed again when the save fails.
    *
    * @param model  the task, its {@code oldTaskName} is ignored.
    * @param parent the task folder, null for the root folder.
    * @param store  false to only build the task that would be stored.
    *
    * @return the stored task, or the one that would be stored.
    */
   public ScheduleTask createTask(ScheduleTaskEditorModel model, AssetEntry parent,
                                  String linkURI, Principal principal, ScheduleTaskScope scope,
                                  boolean store)
      throws Exception
   {
      return createTask(model, parent, linkURI, principal, false, scope, store);
   }

   /**
    * {@link #createTask(ScheduleTaskEditorModel, AssetEntry, String, Principal,
    * ScheduleTaskScope, boolean)} from the Enterprise Manager when {@code em} is true. The model's
    * {@code orgId}, when set, is the organization the task is created in; the owner named in its
    * options owns the new task, with the checks a save makes on assigning that owner.
    */
   public ScheduleTask createTask(ScheduleTaskEditorModel model, AssetEntry parent,
                                  String linkURI, Principal principal, boolean em,
                                  ScheduleTaskScope scope, boolean store)
      throws Exception
   {
      return createTask(model, parent, linkURI, principal, em, scope, store, null);
   }

   /**
    * @param condition the condition the new task starts with, null for the default.
    */
   private ScheduleTask createTask(ScheduleTaskEditorModel model, AssetEntry parent,
                                   String linkURI, Principal principal, boolean em,
                                   ScheduleTaskScope scope, boolean store,
                                   ScheduleCondition condition)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);
      String orgId = model.orgId();
      checkOrganizationAccess(orgId, principal);
      String originalOrg = OrganizationContextHolder.getCurrentOrgId();

      // the owner named in the options is looked up in the organization of the model, as in a
      // save of the model
      if(!Tool.isEmptyString(orgId)) {
         OrganizationContextHolder.setCurrentOrgId(orgId);
      }

      try {
         return createTaskInOrganization(model, parent, linkURI, principal, em, scope, store,
                                         condition, catalog);
      }
      finally {
         if(!Tool.isEmptyString(orgId)) {
            OrganizationContextHolder.setCurrentOrgId(originalOrg);
         }
      }
   }

   private ScheduleTask createTaskInOrganization(ScheduleTaskEditorModel model, AssetEntry parent,
                                                 String linkURI, Principal principal, boolean em,
                                                 ScheduleTaskScope scope, boolean store,
                                                 ScheduleCondition condition, Catalog catalog)
      throws Exception
   {
      if(parent != null && scheduleTaskFolderService != null &&
         !scheduleTaskFolderService.checkFolderPermission(parent.getPath(), principal,
                                                          ResourceAction.READ))
      {
         throw new inetsoft.sree.security.SecurityException(
            catalog.getString("schedule.tasks.nopermission.create"));
      }

      ScheduleTask task = newTask(model.taskName(), principal);

      if(condition != null) {
         task.setCondition(0, condition);
      }

      IdentityID owner = model.options() == null || Tool.isEmptyString(model.options().owner()) ?
         null : getIdentityId(model.options().owner(), principal);

      // A task created for another owner is created as that owner's task, so it is checked and
      // stored with the owner's id and not stored as the caller's task and renamed afterwards.
      // The checks a save makes on assigning that owner are made first.
      if(owner != null && !owner.equals(task.getOwner())) {
         checkScope(model, task, task.getName(), owner, principal, scope);
         checkTaskIdentityPermission(model.options(), task, principal);
         task.setOwner(owner);
      }

      String taskId = task.getTaskId();

      if(scheduleManager.getScheduleTask(taskId) != null) {
         throw new ResourceExistsException(catalog.getString("em.schedule.task.duplicateName"));
      }

      // the organization is already the current one
      ScheduleTaskEditorModel edit = ScheduleTaskEditorModel.builder().from(model)
         .taskName(task.getName())
         .oldTaskName(taskId)
         .orgId(null)
         .build();
      ScheduleTask candidate = prepareEdit(edit, task, taskId, linkURI, catalog, principal,
                                           em, scope);

      if(!store) {
         return candidate;
      }

      // The one audit row of a create, as EM's New Task writes it. The store below saves the
      // content through the same save an edit uses, which must not audit the create as an edit.
      try {
         scheduleManager.setScheduleTask(taskId, task, parent, principal);

         try {
            saveTask(edit, linkURI, principal, em, scope, false);
         }
         catch(Exception e) {
            try {
               scheduleManager.removeScheduleTask(taskId, principal, false);
            }
            catch(Exception removeError) {
               LOG.warn("Failed to remove the new task {} after its save failed", taskId,
                        removeError);
            }

            throw e;
         }
      }
      catch(Exception e) {
         auditCreate(taskId, principal, false, e.getMessage());
         throw e;
      }

      auditCreate(taskId, principal, true, null);
      return scheduleManager.getScheduleTask(taskId);
   }

   /**
    * Writes the Task / create row Modification History lists for a created task, a failure row
    * carrying the message when the create failed. A failing audit never replaces the outcome of
    * the create.
    */
   private void auditCreate(String taskId, Principal principal, boolean success, String error) {
      try {
         ActionRecord record = SUtil.getActionRecord(
            SUtil.getUserName(principal), ActionRecord.ACTION_NAME_CREATE, taskId,
            ActionRecord.OBJECT_TYPE_TASK, new Timestamp(System.currentTimeMillis()), error,
            principal, false);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.warn("Failed to write the create audit record of the task {}", taskId, e);
      }
   }

   /**
    * The editor model the Schedule tab sends back for a task it shows unchanged: the conditions
    * and actions with their stored positions, and the task options. The task need not be
    * stored, so a new task from {@link #newTask} can be edited the same way.
    */
   public ScheduleTaskEditorModel getEditorModel(ScheduleTask task, Principal principal)
      throws Exception
   {
      ScheduleTaskEditorModel.Builder builder = ScheduleTaskEditorModel.builder()
         .taskName(task.getName())
         .oldTaskName(task.getTaskId())
         .options(getTaskOptions(task, principal))
         .itemsIdentified(true);

      for(int i = 0; i < task.getConditionCount(); i++) {
         builder.addConditions(withOriginalIndex(
            scheduleConditionService.getConditionModel(task.getCondition(i), principal), i));
      }

      for(int i = 0; i < task.getActionCount(); i++) {
         ScheduleActionModel action =
            scheduleService.getActionModel(task.getAction(i), principal, false);

         if(action != null) {
            builder.addActions(withOriginalIndex(action, i));
         }
      }

      return builder.build();
   }

   /**
    * The editor model of a condition, as the Schedule tab gets it, for a condition that is not
    * stored yet.
    */
   public ScheduleConditionModel getConditionModel(ScheduleCondition condition,
                                                   Principal principal)
   {
      return scheduleConditionService.getConditionModel(condition, principal);
   }

   /**
    * The editor model of an action, as the Schedule tab gets it, for an action that is not
    * stored yet; null for an action the tab has no editor for.
    */
   public ScheduleActionModel getActionModel(ScheduleAction action, Principal principal) {
      return scheduleService.getActionModel(action, principal, false);
   }

   /**
    * The condition a new task starts with when the Schedule tab gives it none: daily at 1:30.
    */
   private static TimeCondition defaultNewTaskCondition(String timeZoneId) {
      TimeCondition condition = TimeCondition.at(1, 30, 0);
      condition.setInterval(1);
      condition.setHourEnd(1);
      condition.setMinuteEnd(30);
      condition.setSecondEnd(0);

      if(timeZoneId != null) {
         condition.setTimeZone(TimeZone.getTimeZone(timeZoneId));
      }

      return condition;
   }

   /**
    * Applies the conditions and actions of the editor model to a task.
    *
    * @param task         the task to change.
    * @param originalTask the stored task, used to restore the fields the principal may not
    *                     change.
    * @param taskName     the name the task is saved with.
    * @param oldTaskName  the name the task was stored with.
    *
    * @return the time ranges of the conditions, to balance the tasks after the save.
    */
   private Set<TimeRange> applyContent(ScheduleTaskEditorModel model, ScheduleTask task,
                                       ScheduleTask originalTask, String taskName,
                                       String oldTaskName, boolean internalTask, String linkURI,
                                       Catalog catalog, Principal principal)
      throws Exception
   {
      Set<TimeRange> ranges = new HashSet<>();
      boolean identified = Boolean.TRUE.equals(model.itemsIdentified());
      List<ScheduleCondition> originalConditions = new ArrayList<>();
      originalTask.getConditionStream().forEach(originalConditions::add);
      List<StoredItem<ScheduleCondition>> conditionPairs = pairWithStored(
         model.conditions().stream().map(ScheduleConditionModel::originalIndex).toList(),
         identified, originalConditions);
      List<ScheduleCondition> pairedConditions = new ArrayList<>();

      for(int i = 0; i < model.conditions().size(); i++) {
         int index = i >= task.getConditionCount() ? -1 : i;
         ScheduleCondition pairedCondition = conditionPairs.get(i).paired();
         TimeRange range = scheduleService.setTaskCondition(
            taskName, index, model.conditions().get(i), catalog, task, pairedCondition);
         pairedConditions.add(pairedCondition);

         if(range != null) {
            ranges.add(range);
         }
      }

      for(int i = task.getConditionCount() - 1; i >= model.conditions().size(); i--) {
         task.removeCondition(i);
      }

      sanitizeConditions(task, pairedConditions, principal);

      if(!internalTask) {
         List<ScheduleAction> originalActions = new ArrayList<>();
         originalTask.getActionStream().forEach(originalActions::add);
         List<StoredItem<ScheduleAction>> actionPairs = pairWithStored(
            model.actions().stream().map(ScheduleActionModel::originalIndex).toList(),
            identified, originalActions);

         for(int i = 0; i < model.actions().size(); i++) {
            StoredItem<ScheduleAction> pair = actionPairs.get(i);
            ScheduleAction action =
               scheduleService.getActionFromModel(model.actions().get(i), pair.secretSource(),
                                                  originalActions, principal, linkURI);

            if(action == null) {
               continue;
            }

            sanitizeAction(action, pair.paired(), principal, originalActions);

            if(action instanceof IndividualAssetBackupAction) {
               IndividualAssetBackupAction backupAction = (IndividualAssetBackupAction) action;

               renameBackupAction(backupAction, task.getPath(), oldTaskName, taskName);
            }
            else if(action instanceof ViewsheetAction) {
               ViewsheetAction vsAction = (ViewsheetAction) action;

               if((!vsAction.isMatchLayout() || vsAction.isExpandSelections() ||
                  vsAction.isOnlyDataComponents()) &&
                  !securityEngine.checkPermission(principal,
                  ResourceType.VIEWSHEET_TOOLBAR_ACTION, "ScheduleExpandComponents",
                  ResourceAction.READ))
               {
                  throw new Exception(catalog.getString("em.schedule.task.noExpandPermission"));
               }
            }

            if(i >= task.getActionCount()) {
               task.addAction(action);
            }
            else {
               task.setAction(i, action);
            }
         }

         for(int i = task.getActionCount() - 1; i >= model.actions().size(); i--) {
            task.removeAction(i);
         }
      }

      return ranges;
   }

   /**
    * Bug #77405, a task that still runs with elevated roles (given because of a site admin of
    * the same name, the org admin roles of its org since Bug #77452) after the save (with the
    * owner and execute-as identity that the save stores) runs its actions with those roles, so
    * only a site admin may add or change them. This is decided before anything is written
    * (updateTaskName saves a rename), on the conditions and actions the save would store,
    * before the task options are applied (setTaskOptions drops the bookmarks the execute-as
    * identity can't use, which the caller didn't change).
    *
    * @param existingTask the stored task.
    * @param owner        the owner the client sent, null if it is not changed.
    * @param taskName     the name the task is saved with.
    */
   private void checkContentChangeAllowed(ScheduleTaskEditorModel model,
                                          ScheduleTask existingTask, IdentityID owner,
                                          String taskName, String linkURI, Catalog catalog,
                                          Principal principal, boolean em)
      throws Exception
   {
      TaskOptionsPaneModel options = model.options();
      IdentityID newOwner = owner != null ? owner : existingTask.getOwner();
      Identity newIdentity = options == null ? existingTask.getIdentity() :
         getNewIdentity(options, existingTask.getIdentity(), principal);

      if(identityChecker.isContentChangeAllowed(newOwner, newIdentity, principal)) {
         return;
      }

      ScheduleTask candidate = existingTask.clone();
      // the rename of a backup action of the task itself is not a change by the caller
      applyContent(model, candidate, existingTask.clone(), taskName, taskName, false, linkURI,
                   catalog, principal);

      if(addsOrChangesContent(existingTask, candidate, linkURI, principal, em)) {
         // a message exception, the EM and portal show the message of the refusal
         throw new MessageException(
            catalog.getString("em.scheduler.siteAdminTaskContent"), LogLevel.WARN, false);
      }
   }

   /**
    * Bug #77405, determines if a save adds or changes an action or a condition of a task. The
    * actions and conditions are compared on the models the task editor shows. A stored item is
    * compared as it is saved when the editor sends its model back unchanged (a stored item may
    * not have the defaults an item built from a model has), so an item that isn't edited is the
    * same as the stored item.
    *
    * @param stored the stored task.
    * @param task   the task that is saved.
    */
   private boolean addsOrChangesContent(ScheduleTask stored, ScheduleTask task, String linkURI,
                                        Principal principal, boolean em)
      throws Exception
   {
      List<JsonNode> storedConditions = new ArrayList<>();
      List<JsonNode> storedActions = new ArrayList<>();

      for(int i = 0; i < stored.getConditionCount(); i++) {
         storedConditions.add(
            toTree(getResavedConditionModel(stored.getCondition(i), principal)));
      }

      for(int i = 0; i < stored.getActionCount(); i++) {
         storedActions.add(toTree(getResavedActionModel(stored.getAction(i), linkURI, principal,
                                                        em)));
      }

      List<JsonNode> conditions = task.getConditionStream()
         .map(c -> toTree(scheduleConditionService.getConditionModel(c, principal))).toList();
      List<JsonNode> actions = task.getActionStream()
         .map(a -> toTree(scheduleService.getActionModel(a, principal, em))).toList();

      return !ScheduleTaskIdentityChecker.isKeptOrRemoved(storedConditions, conditions,
                                                          Objects::equals) ||
         !ScheduleTaskIdentityChecker.isKeptOrRemoved(storedActions, actions, Objects::equals);
   }

   /**
    * Gets the JSON the editor gets for a model. The models are compared on it, the model
    * classes don't all compare their contents (DynamicValueModel has no equals, the embedded
    * parameters of a batch action are a two-dimensional array).
    */
   private static JsonNode toTree(Object model) {
      return model == null ? NullNode.getInstance() : CONTENT_MAPPER.valueToTree(model);
   }

   /**
    * Gets the model of a stored condition as it is saved when the editor sends it back.
    */
   private ScheduleConditionModel getResavedConditionModel(ScheduleCondition condition,
                                                           Principal principal)
      throws Exception
   {
      ScheduleConditionModel model =
         scheduleConditionService.getConditionModel(condition, principal);
      ScheduleCondition resaved =
         model == null ? null : scheduleConditionService.getConditionFromModel(model, false);
      return resaved == null ?
         model : scheduleConditionService.getConditionModel(resaved, principal);
   }

   /**
    * Gets the model of a stored action as it is saved when the editor sends it back.
    */
   private ScheduleActionModel getResavedActionModel(ScheduleAction action, String linkURI,
                                                     Principal principal, boolean em)
      throws Exception
   {
      ScheduleActionModel model = scheduleService.getActionModel(action, principal, em);
      ScheduleAction resaved = model == null ?
         null : scheduleService.getActionFromModel(model, action, principal, linkURI);
      return resaved == null ? model : scheduleService.getActionModel(resaved, principal, em);
   }

   public void sanitizeConditions(ScheduleTask task, ScheduleTask originalTask,
                                  Principal principal)
   {
      List<ScheduleCondition> originalConditions = new ArrayList<>();
      originalTask.getConditionStream().forEach(originalConditions::add);
      sanitizeConditions(task, originalConditions, principal);
   }

   /**
    * Restores the times of the conditions that the principal is not permitted to change.
    *
    * @param task               the task being saved.
    * @param originalConditions the stored condition each condition of the task replaces, by the
    *                           position of the condition in the task, a {@code null} item (or
    *                           no item) if it replaces none.
    * @param principal          the principal saving the task.
    */
   public void sanitizeConditions(ScheduleTask task, List<ScheduleCondition> originalConditions,
                                  Principal principal)
   {
      boolean canSetStartTime = scheduleService.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "startTime");
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      boolean multitenant = SUtil.isMultiTenant();
      boolean timeRangeAllowedForOrg = !multitenant ||
         OrganizationManager.getInstance().isSiteAdmin(principal) &&
         Tool.equals(OrganizationManager.getInstance().getCurrentOrgID(principal), pId.orgID);
      boolean canUseTimeRange = scheduleService.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "timeRange") && timeRangeAllowedForOrg;

      if(canSetStartTime && canUseTimeRange) {
         return;
      }

      for(int i = task.getConditionCount() - 1; i >= 0; i--) {
         if(!(task.getCondition(i) instanceof TimeCondition tc)) {
            continue;
         }

         TimeCondition origTc = i < originalConditions.size() &&
            originalConditions.get(i) instanceof TimeCondition o ? o : null;
         boolean sameType = origTc != null && origTc.getType() == tc.getType();

         if(!canSetStartTime) {
            if(tc.getType() == TimeCondition.AT || tc.getType() == TimeCondition.EVERY_HOUR) {
               // These types are not available without startTime permission.
               // Restore only if the server had the same type; otherwise discard.
               if(sameType) {
                  task.setCondition(i, origTc);
               }
               else {
                  task.removeCondition(i);
               }

               continue;
            }

            // For other types, restore time fields only when the type matches.
            // If the type differs or there is no original, apply defaults.
            if(sameType) {
               tc.setHour(origTc.getHour());
               tc.setMinute(origTc.getMinute());
               tc.setSecond(origTc.getSecond());
            }
            else {
               tc.setHour(1);
               tc.setMinute(30);
               tc.setSecond(0);
            }
         }

         if(!canUseTimeRange) {
            TimeRange origRange = sameType ? origTc.getTimeRange() : null;

            if(!Objects.equals(tc.getTimeRange(), origRange)) {
               tc.setTimeRange(origRange);
            }
         }
      }
   }

   public void sanitizeAction(ScheduleAction action, ScheduleAction originalAction,
                              Principal principal)
   {
      sanitizeAction(action, originalAction, principal,
         originalAction == null ? List.of() : List.of(originalAction));
   }

   /**
    * Restores the fields of an action that the principal is not permitted to change, and rejects
    * the action if it references a secret id that the principal may not use.
    *
    * @param action          the action being saved.
    * @param originalAction  the stored action that it replaces, or {@code null} if none.
    * @param principal       the principal saving the action.
    * @param originalActions all the actions of the stored task. A secret id that one of them
    *                        already uses may be kept.
    */
   public void sanitizeAction(ScheduleAction action, ScheduleAction originalAction,
                              Principal principal, Collection<ScheduleAction> originalActions)
   {
      if(action instanceof ViewsheetAction vsa) {
         sanitizeScheduleOptions(vsa, originalAction, principal);
      }

      new ScheduleSecretIdChecker(securityEngine)
         .checkSecretIds(action, originalActions, principal);
   }

   private void sanitizeScheduleOptions(ViewsheetAction vsa, ScheduleAction originalAction,
                                        Principal principal)
   {
      boolean canSetNotificationEmail = scheduleService.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "notificationEmail");
      boolean canSaveToDisk = scheduleService.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "saveToDisk");
      boolean canDeliverEmail = scheduleService.checkPermission(
         principal, ResourceType.SCHEDULE_OPTION, "emailDelivery");

      // Only preserve admin-set values when the action targets the same dashboard.
      // If the sheet changed, treat it as a new action and apply restrictions unconditionally.
      ViewsheetAction origVsa = originalAction instanceof ViewsheetAction o &&
         Objects.equals(o.getViewsheet(), vsa.getViewsheet()) ? o : null;

      if(!canSetNotificationEmail) {
         if(origVsa != null && origVsa.getNotifications() != null &&
            !origVsa.getNotifications().isEmpty())
         {
            vsa.setNotifications(origVsa.getNotifications());
            vsa.setNotifyError(origVsa.isNotifyError());
            vsa.setLink(origVsa.isLink());
            restoreLinkURI(vsa, origVsa);
         }
         else {
            vsa.setNotifications(null);
            vsa.setNotifyError(false);
            vsa.setLink(false);
         }
      }

      if(!canDeliverEmail) {
         if(origVsa != null && origVsa.getEmails() != null && !origVsa.getEmails().isEmpty()) {
            vsa.setEmails(origVsa.getEmails());
            vsa.setCCAddresses(origVsa.getCCAddresses());
            vsa.setBCCAddresses(origVsa.getBCCAddresses());
            vsa.setFrom(origVsa.getFrom());
            vsa.setSubject(origVsa.getSubject());
            vsa.setMessage(origVsa.getMessage());
            vsa.setMessageHtml(origVsa.isMessageHtml());
            vsa.setFileFormat(origVsa.getFileFormat());
            vsa.setDeliverLink(origVsa.isDeliverLink());
            vsa.setMatchLayout(origVsa.isMatchLayout());
            vsa.setExpandSelections(origVsa.isExpandSelections());
            vsa.setOnlyDataComponents(origVsa.isOnlyDataComponents());
            vsa.setExportAllTabbedTables(origVsa.isExportAllTabbedTables());
            vsa.setEmailLightExport(origVsa.isEmailLightExport());
            vsa.setEmailCSVConfig(origVsa.getEmailCSVConfig());
            vsa.setAttachmentName(origVsa.getAttachmentName());
            vsa.setCompressFile(origVsa.isCompressFile());
            vsa.setUseCredential(origVsa.isUseCredential());
            vsa.setSecretId(origVsa.getSecretId());
            vsa.setPassword(origVsa.getPassword());
            restoreLinkURI(vsa, origVsa);
         }
         else {
            vsa.setEmails(null);
            vsa.setCCAddresses(null);
            vsa.setBCCAddresses(null);
            vsa.setFrom(null);
            vsa.setSubject(null);
            vsa.setMessage(null);
            vsa.setMessageHtml(false);
            vsa.setFileFormat(null);
            vsa.setDeliverLink(false);
            vsa.setMatchLayout(false);
            vsa.setExpandSelections(false);
            vsa.setOnlyDataComponents(false);
            vsa.setExportAllTabbedTables(false);
            vsa.setEmailLightExport(false);
            vsa.setEmailCSVConfig(null);
            vsa.setAttachmentName(null);
            vsa.setCompressFile(false);
            vsa.setUseCredential(false);
            vsa.setSecretId(null);
            vsa.setPassword(null);
         }
      }

      if(!canSaveToDisk) {
         for(int fmt : vsa.getSaveFormats()) {
            vsa.setFilePath(fmt, (ServerPathInfo) null);
         }

         vsa.setSaveCSVConfig(null);
         vsa.setSaveToServerMatch(false);
         vsa.setSaveToServerExpandSelections(false);
         vsa.setSaveToServerOnlyDataComponents(false);
         vsa.setSaveExportAllTabbedTables(false);

         if(origVsa != null && origVsa.getSaveFormats().length > 0) {
            for(Map.Entry<Integer, ServerPathInfo> e : origVsa.getFilePathsMap().entrySet()) {
               vsa.setFilePath(e.getKey(), e.getValue());
            }

            vsa.setSaveCSVConfig(origVsa.getSaveCSVConfig());
            vsa.setSaveToServerMatch(origVsa.isSaveToServerMatch());
            vsa.setSaveToServerExpandSelections(origVsa.isSaveToServerExpandSelections());
            vsa.setSaveToServerOnlyDataComponents(origVsa.isSaveToServerOnlyDataComponents());
            vsa.setSaveExportAllTabbedTables(origVsa.isSaveExportAllTabbedTables());
         }
      }
   }

   /**
    * Keeps the link URI of a restored notification or email delivery. The link URI is the
    * server's address, which the save sets from the request whenever notifications or email
    * delivery are on in the request. It is restored from the stored action only when the request
    * turned both off, so a restored link still has an address to point to.
    */
   private void restoreLinkURI(ViewsheetAction vsa, ViewsheetAction origVsa) {
      if(vsa.getLinkURI() == null) {
         vsa.setLinkURI(origVsa.getLinkURI());
      }
   }

   private void renameBackupAction(IndividualAssetBackupAction action, String path, String oid, String nid) {
      if(action.getAssets() == null || action.getAssets().isEmpty()) {
         return;
      }

      String currentOldTask = "/".equals(path) ? oid : path + "/" + oid;
      String currentNewPath = "/".equals(path) ? nid : path + "/" + nid;

      for(int i = 0; i < action.getAssets().size(); i++) {
         XAsset asset = action.getAssets().get(i);

         if(!(asset instanceof ScheduleTaskAsset)) {
            continue;
         }

         ScheduleTaskAsset taskAsset = (ScheduleTaskAsset) asset;

         if(Tool.equals(currentOldTask, taskAsset.getTask())) {
            taskAsset.setTask(currentNewPath);
         }
      }
   }


   public DistributionModel getWeekDistribution(Principal principal) throws Exception {
      ScheduleTaskList tasks = scheduleService.getScheduleTaskList("", "", principal);
      List<ModifiableDistributionData> data = IntStream.range(Calendar.SUNDAY, Calendar.SATURDAY + 1)
         .mapToObj(weekday -> ModifiableDistributionData.create()
            .setIndex(weekday)
            .setLabel("")
            .setHardCount(0)
            .setSoftCount(0))
         .collect(Collectors.toList());

      for(ScheduleTaskModel task : tasks.tasks()) {
         TaskDistribution distribution = task.distribution();

         if(distribution != null) {
            for(TaskDistributionGroup group : distribution.days()) {
               if(group.index() <= 0) {
                  continue;
               }

               ModifiableDistributionData dayData = data.get(group.index() - 1);
               dayData.setHardCount(dayData.hardCount() + group.hardCount());
               dayData.setSoftCount(dayData.softCount() + group.softCount());
            }
         }
      }

      DistributionModel.Builder builder = new DistributionModel.Builder();
      Catalog catalog = Catalog.getCatalog(principal);
      data.stream()
         .map(d -> DistributionData.builder().from(d).weekday(d.index(), catalog).build())
         .forEach(builder::addData);

      return builder.build();
   }

   public DistributionModel getDayDistribution(int weekday, Principal principal) throws Exception {
      ScheduleTaskList tasks = scheduleService.getScheduleTaskList("", "", principal);
      List<ModifiableDistributionData> data = IntStream.range(0, 24)
         .mapToObj(hour -> ModifiableDistributionData.create()
            .setIndex(hour)
            .setLabel("")
            .setHardCount(0)
            .setSoftCount(0))
         .collect(Collectors.toList());

      for(ScheduleTaskModel task : tasks.tasks()) {
         TaskDistribution distribution = task.distribution();

         if(distribution != null) {
            for(TaskDistributionGroup dayGroup : distribution.days()) {
               if(copyDistributionGroupData(weekday, data, dayGroup)) {
                  break;
               }
            }
         }
      }

      DistributionModel.Builder builder = new DistributionModel.Builder();
      Catalog catalog = Catalog.getCatalog(principal);
      data.stream()
         .map(d -> DistributionData.builder().from(d).hour(d.index(), catalog).build())
         .forEach(builder::addData);

      return builder.build();
   }

   public DistributionModel getHourDistribution(int weekday, int hour, Principal principal) throws Exception {
      ScheduleTaskList tasks = scheduleService.getScheduleTaskList("", "", principal);
      List<ModifiableDistributionData> data = IntStream.range(0, 6)
         .mapToObj(minute -> ModifiableDistributionData.create()
            .setIndex(minute)
            .setLabel("")
            .setHardCount(0)
            .setSoftCount(0))
         .collect(Collectors.toList());

      for(ScheduleTaskModel task : tasks.tasks()) {
         TaskDistribution distribution = task.distribution();

         if(distribution != null) {
            for(TaskDistributionGroup dayGroup : distribution.days()) {
               if(dayGroup.index() == weekday) {
                  for(TaskDistributionGroup hourGroup : dayGroup.children()) {
                     if(copyDistributionGroupData(hour, data, hourGroup)) {
                        break;
                     }
                  }

                  break;
               }
            }
         }
      }

      DistributionModel.Builder builder = new DistributionModel.Builder();
      Catalog catalog = Catalog.getCatalog(principal);
      data.stream()
         .map(d -> DistributionData.builder().from(d).minute(hour, d.index(), catalog).build())
         .forEach(builder::addData);

      return builder.build();
   }

   public ScheduleTaskList redistributeTasks(LocalTime startTime, LocalTime endTime,
                                             int maxConcurrency, List<String> taskNames,
                                             Principal principal)
      throws Exception
   {
      // Bug #77213, data cycle tasks are scheduled by their data cycle and can't be saved
      // as schedule tasks. Skip them instead of changing the conditions of the cached tasks.
      List<ScheduleTask> tasks = taskNames.stream()
         .map(scheduleManager::getScheduleTask)
         .filter(Objects::nonNull)
         .filter(task -> task.getType() != ScheduleTask.Type.CYCLE_TASK)
         .collect(Collectors.toList());
      long count = TaskRedistributor.countTimeConditions(tasks);

      if(count == 0) {
         throw new MessageException(Catalog.getCatalog(principal)
            .getString("em.schedule.distribution.noTimeConditions"));
      }

      // each task is saved right after its own conditions were placed
      TaskRedistributor.redistribute(
         tasks, startTime, endTime, maxConcurrency,
         task -> scheduleService.saveTask(task.getTaskId(), task, principal));

      return scheduleService.getScheduleTaskList("", "", principal);
   }

   private boolean copyDistributionGroupData(int index, List<ModifiableDistributionData> data,
                                             TaskDistributionGroup group)
   {
      if(group.index() == index) {
         for(TaskDistributionGroup child : group.children()) {
            ModifiableDistributionData minData = data.get(child.index());
            minData.setHardCount(minData.hardCount() + child.hardCount());
            minData.setSoftCount(minData.softCount() + child.softCount());
         }

         return true;
      }

      return false;
   }

   void setTaskOptions(TaskOptionsPaneModel model, ScheduleTask task, Principal principal) {
      task.setEnabled(model.enabled());
      task.setDeleteIfNoMoreRun(model.deleteIfNotScheduledToRun());

      if(model.startFrom() > 0) {
         task.setStartDate(new Date(model.startFrom()));
      }
      else {
         task.setStartDate(null);
      }

      if(model.stopOn() > 0) {
         task.setEndDate(new Date(model.stopOn()));
      }
      else {
         task.setEndDate(null);
      }

      Identity oldIdentity = task.getIdentity();
      Identity newIdentity = getNewIdentity(model, oldIdentity, principal);
      task.setIdentity(newIdentity);

      if((oldIdentity == null || oldIdentity.getType() == Identity.USER) &&
         newIdentity != null && newIdentity.getType() == Identity.GROUP) {
      }

      IdentityID oldIdentityID = oldIdentity != null ? oldIdentity.getIdentityID() : null;
      // an omitted owner means no change, never clear the owner of the task
      if(!Tool.isEmptyString(model.owner())) {
         task.setOwner(getIdentityId(model.owner(), principal));
      }

      task.setLocale(getTaskLocale(model.locale()));
      task.setDescription(model.description());
      task.setTimeZone(model.timeZone());
      // Bug #78122, reuse the identity actually stored above (newIdentity) instead of
      // independently re-deriving it from model.idName() here. That second, stale
      // computation didn't carry the #77168 fix (getNewIdentity's early-return for a null
      // idName with security disabled), so an unrelated Options-pane save made modelID fall
      // back to the task owner even though the execute-as identity itself never changed,
      // wrongly filtering out the real identity's bookmarks below.
      IdentityID modelID = newIdentity != null ? newIdentity.getIdentityID() : task.getOwner();

      //handle vs bookmark when executer has changed.
      if((modelID == null && oldIdentity != null && oldIdentityID != null
         || modelID != null && (oldIdentityID == null || !modelID.equals(oldIdentityID))))
      {
         for(int i = 0; i < task.getActionCount(); i++) {
            if(task.getAction(i) instanceof ViewsheetAction) {
               ViewsheetAction action = (ViewsheetAction) task.getAction(i);

               List<String> bookmarkList = new ArrayList<>();
               List<IdentityID> bookmarkUserList = new ArrayList<>();
               List<Integer> bookmarkTypeList = new ArrayList<>();
               String[] bookmarks = action.getBookmarks();
               int[] bookmarkTypes = action.getBookmarkTypes();
               IdentityID[] bookmarkUsers = action.getBookmarkUsers();

               for(int j = 0; bookmarkTypes != null && j < bookmarkTypes.length; j++) {
                  boolean groupShare = ScheduleManager.isSameGroup(modelID, bookmarkUsers[j]);

                  if(bookmarkTypes[j] == VSBookmarkInfo.ALLSHARE ||
                     (bookmarkTypes[j] == VSBookmarkInfo.GROUPSHARE && groupShare) ||
                     Tool.equals(modelID, bookmarkUsers[j]))
                  {
                     bookmarkList.add(bookmarks[j]);
                     bookmarkUserList.add(bookmarkUsers[j]);
                     bookmarkTypeList.add(bookmarkTypes[j]);
                  }
               }

               action.setBookmarkTypes(bookmarkTypeList.stream().mapToInt(Integer::intValue).toArray());
               action.setBookmarkUsers(bookmarkUserList.toArray(IdentityID[]::new));
               action.setBookmarks(bookmarkList.toArray(String[]::new));
            }
         }
      }
   }


   /**
    * Get the task locale language depends on locale label.
    *
    * @param localStr the locale label.
    *
    * @return the langulage which get from locale properties.
    */
   private String getTaskLocale(String localStr) {
      Properties prop = SUtil.loadLocaleProperties();
      Enumeration propNames = prop.propertyNames();

      while(propNames.hasMoreElements()) {
         String propName = (String) propNames.nextElement();

         if(localStr != null && localStr.equals(prop.getProperty(propName))) {
            return propName;
         }
      }

      return null;
   }

   /**
    * Gets the model for the options pane of the schedule task dialog.
    */
   private TaskOptionsPaneModel getTaskOptions(String taskName, Principal principal)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);

      if(taskName == null || "".equals(taskName)) {
         throw new Exception(catalog.getString("em.scheduler.emptyTaskName"));
      }

      ScheduleTask task = scheduleManager.getScheduleTask(taskName);

      if(task == null) {
         throw new Exception(catalog.getString(
            "em.scheduler.taskNotFound", taskName));
      }

      return getTaskOptions(task, principal);
   }

   /** The options pane of a task, stored or not. */
   private TaskOptionsPaneModel getTaskOptions(ScheduleTask task, Principal principal)
      throws Exception
   {
      TaskOptionsPaneModel.Builder model = TaskOptionsPaneModel.builder();

      if(principal instanceof SRPrincipal) {
         model.selfOrg(isSelfOrganization(principal));

         IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
         if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
            model.organizationID(((SRPrincipal) principal).getOrgId());
         }
      }

      model.enabled(task.isEnabled());
      model.deleteIfNotScheduledToRun(task.isDeleteIfNoMoreRun());

      if(task.getStartDate() != null) {
         model.startFrom(task.getStartDate().getTime());
      }

      if(task.getEndDate() != null) {
         model.stopOn(task.getEndDate().getTime());
      }

      if(task.getIdentity() != null) {
         IdentityID idName = task.getIdentity().getIdentityID();
         int type = task.getIdentity().getType();

         model.idName(idName.getName());
         model.idType(type);

         if(type == Identity.Type.USER.code()) {
            model.idAlias(SUtil.getUserAlias(task.getIdentity().getIdentityID()));
         }
      }

//      if(SUtil.isAdmin(principal)) {
//         model.adminName(Optional.ofNullable(principal.getName()));
//         SecurityEngine security = securityEngine;
//         owners = security.getUsers();
//
//         Tool.qsort(owners, true);
//         String[] users = owners;
//         owners = new String[owners.length];
//         System.arraycopy(users, 0, owners, 0, users.length);
//      }
//      else {
//      owners = new String[]{ principal.getName() };
//      }

      model.securityEnabled(isSecurityEnabled());
      model.owner(task.getOwner() != null ? task.getOwner().getName() : null);
      model.ownerAlias(SUtil.getUserAlias(task.getOwner()));

      Properties prop = SUtil.loadLocaleProperties();
      String taskLocale = task.getLocale() == null ? null :
         prop.getProperty(task.getLocale());
      model.locale(taskLocale);

      // List of locales
      model.locales(getLocaleOptions().stream().map(LocaleOption::label).toArray(String[]::new));

      model.description(task.getDescription());
      model.timeZone(task.getTimeZone());

      return model.build();
   }

   private String[] getOwners(Principal principal) {
      return Arrays.stream(securityProvider.getUsers())
         .filter(r -> securityProvider.checkPermission(
            principal, ResourceType.SECURITY_USER, r.convertToKey(), ResourceAction.ADMIN))
         .sorted()
         .toArray(String[]::new);
   }

   private String[] getGroups(Principal principal) {
      return Arrays.stream(securityProvider.getGroups())
         .filter(groupName -> securityProvider.checkPermission(
            principal, ResourceType.SECURITY_GROUP, groupName.convertToKey(), ResourceAction.ADMIN))
         .sorted()
         .toArray(String[]::new);
   }

   public List<IdentityID> getExecuteAsUsers(IdentityID user, Principal principal) {
      if(user != null && !user.equals(IdentityID.getIdentityIDFromKey(principal.getName())) && !securityProvider.checkPermission(
         principal, ResourceType.SECURITY_USER, user.convertToKey(), ResourceAction.ADMIN))
      {
         // current user is not the owner and not the admin of the user that owns the task
         return new ArrayList<>();
      }

      String currOrgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      List<IdentityID> executeAsUsers =  Arrays.stream(securityProvider.getUsers())
         .filter(identityId -> Tool.equals(currOrgId, identityId.getOrgID()) && securityProvider.checkPermission(
            principal, ResourceType.SECURITY_USER, identityId.convertToKey(), ResourceAction.ADMIN))
         .sorted()
         .collect(Collectors.toList());

      if(!executeAsUsers.contains(user) && Tool.equals(user.getOrgID(), currOrgId)) {
         executeAsUsers.add(user);
      }

      return executeAsUsers;
   }

   public List<IdentityID> getExecuteAsGroups(String user, Principal principal) {
      if(user != null && !user.equals(principal.getName()) && !securityProvider.checkPermission(
         principal, ResourceType.SECURITY_USER, user, ResourceAction.ADMIN))
      {
         // current user is not the owner and not the admin of the user that owns the task
         return new ArrayList<>();
      }

      String currOrgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      return Arrays.stream(securityProvider.getGroups())
         .filter(group -> Tool.equals(currOrgId, group.getOrgID()) && securityProvider.checkPermission(
            principal, ResourceType.SECURITY_GROUP, group.convertToKey(), ResourceAction.ADMIN))
         .sorted()
         .collect(Collectors.toList());
   }

   /**
    * Check the task permission.
    * @param taskName task name.
    * @param principal user.
    * @param action permission action.
    * @return
    */
   public boolean checkTaskPermission(String taskName, Principal principal, ResourceAction action)
      throws SecurityException
   {
      if(ScheduleManager.isInternalTask(taskName)) {
         return securityProvider.checkPermission(principal, ResourceType.SCHEDULE_TASK, taskName,
            ResourceAction.WRITE);
      }
      else {

         ScheduleTask task = scheduleManager.getScheduleTask(taskName);

         if(task == null) {
            return false;
         }

         String path = task.getPath();

         if(!scheduleTaskFolderService.checkFolderPermission(path, principal, ResourceAction.READ)) {
            return false;
         }

         return ScheduleManager.hasTaskPermission(task.getOwner(), principal, action);
      }
   }

   /**
    * Check the user permission.
    * @param principal user.
    * @param owner task owner.
    * @return
    */
   public boolean checkUserPermission(String owner, Principal principal) {
      if(principal == null || owner == null) {
         return false;
      }

      if(Objects.equals(owner, principal.getName())) {
         return true;
      }

      return securityProvider.checkPermission(
         principal, ResourceType.SECURITY_USER, owner, ResourceAction.ADMIN);
   }

   /**
    * Check if security is enabled.
    */
   private boolean isSecurityEnabled() {
      return !securityProvider.isVirtual();
   }

   private List<ExportFormatModel> getMailFormats(Principal principal) throws Exception {
      List<ExportFormatModel> formatModels = new ArrayList<>();
      int[] formats = Builder.getSupportedExportTypes();

      for(int format : formats) {
         ExportType type = Builder.getExportType(format);

         if(!type.isMailSupported()) {
            continue;
         }

         String opt = type.getFormatOption();
         String desc = type.getDescription();

         if(!isAvailable(opt, principal)) {
            continue;
         }

         formatModels.add(new ExportFormatModel(opt, Catalog.getCatalog().getString(desc)));
      }

      return formatModels;
   }

   /**
    * The names of the formats the email action of a dashboard schedule task offers, in the order
    * the schedule dialog lists them. Excel is the dialog's default when it is offered.
    */
   public List<String> getVSMailFormatNames() {
      return getVSMailFormats().stream().map(ExportFormatModel::getType).toList();
   }

   private List<ExportFormatModel> getVSMailFormats() {
      List<ExportFormatModel> formatModels = new ArrayList<>();
      String[] vsformats = new String[]{ FileFormatInfo.EXPORT_NAME_EXCEL,
                                         FileFormatInfo.EXPORT_NAME_POWERPOINT,
                                         FileFormatInfo.EXPORT_NAME_PDF,
                                         FileFormatInfo.EXPORT_NAME_HTML,
                                         FileFormatInfo.EXPORT_NAME_PNG ,
                                         FileFormatInfo.EXPORT_NAME_CSV};
      String settingFormats = SreeEnv.getProperty("vsexport.menu.options");

      List<String> formatsList = settingFormats == null ?
         Arrays.asList(VSUtil.getExportOptions()) : Arrays.asList(Tool.split(settingFormats, ','));

      for(String vsformat : vsformats) {
         if(formatsList.contains(vsformat)) {
            String label = vsformat;

            if(FileFormatInfo.EXPORT_NAME_PNG.equals(vsformat)) {
               label = "Embedded PNG";
            }

            formatModels.add(new ExportFormatModel(vsformat, Catalog.getCatalog().getString(label)));
         }
      }

      return formatModels;
   }

   private List<ExportFormatModel> getSaveFormats(Principal principal) throws Exception {
      List<ExportFormatModel> formatModels = new ArrayList<>();
      int[] formats = Builder.getSupportedExportTypes();

      for(int format : formats) {
         ExportType type = Builder.getExportType(format);

         if(!type.isExportSupported()) {
            continue;
         }

         // @by yuz, temporaly do not support html of no bundle
         int fmt = type.getFormatId();

         if(!isAvailable(type.getFormatOption(), principal)) {
            continue;
         }

         formatModels.add(new ExportFormatModel(type.getFormatId() + "",
                        Catalog.getCatalog().getString(type.getDescription())));
      }

      return formatModels;
   }

   /**
    * The names of the formats the Save to Disk action of a dashboard schedule task offers, in the
    * order the schedule dialog lists them.
    */
   public List<String> getVSSaveFormatNames() {
      return enabledVSSaveFormats().stream().map(i -> VS_SAVE_FORMATS[i]).toList();
   }

   private List<ExportFormatModel> getVSSaveFormats() {
      List<ExportFormatModel> formatModels = new ArrayList<>();

      for(int i : enabledVSSaveFormats()) {
         formatModels.add(new ExportFormatModel(VS_SAVE_FORMAT_TYPES[i],
               Catalog.getCatalog().getString(VS_SAVE_FORMATS[i])));
      }

      return formatModels;
   }

   /** The positions in {@link #VS_SAVE_FORMATS} that the server's Viewer export menu enables. */
   private List<Integer> enabledVSSaveFormats() {
      String settingFormats = SreeEnv.getProperty("vsexport.menu.options");
      List<String> formatsList = Arrays.asList(Tool.split(settingFormats, ','));
      List<Integer> enabled = new ArrayList<>();

      for(int i = 0; i < VS_SAVE_FORMATS.length; i++) {
         if(formatsList.contains(VS_SAVE_FORMATS[i])) {
            enabled.add(i);
         }
      }

      return enabled;
   }

   private static final String[] VS_SAVE_FORMATS = {
      FileFormatInfo.EXPORT_NAME_EXCEL, FileFormatInfo.EXPORT_NAME_POWERPOINT,
      FileFormatInfo.EXPORT_NAME_PDF, FileFormatInfo.EXPORT_NAME_HTML,
      FileFormatInfo.EXPORT_NAME_PNG, FileFormatInfo.EXPORT_NAME_CSV
   };
   private static final String[] VS_SAVE_FORMAT_TYPES = {
      FileFormatInfo.EXPORT_TYPE_EXCEL + "", FileFormatInfo.EXPORT_TYPE_POWERPOINT + "",
      FileFormatInfo.EXPORT_TYPE_PDF + "", FileFormatInfo.EXPORT_TYPE_HTML + "",
      FileFormatInfo.EXPORT_TYPE_PNG + "", FileFormatInfo.EXPORT_TYPE_CSV + ""
   };

   /**
    * Check if a format option should be available.
    */
   private boolean isAvailable(String format, Principal principal)
      throws Exception
   {
      String globalSetting = SreeEnv.getProperty("export.menu.options");
      List<String> formatsList = Arrays.asList(Tool.split(globalSetting, ','));
      Set<String> globalFormats = new HashSet<>(formatsList);

      if(!globalFormats.isEmpty() && !globalFormats.contains(format)) {
         return false;
      }

      return analyticRepository.checkPermission(
         principal, ResourceType.REPORT_EXPORT, format, ResourceAction.READ);
   }

   private boolean getBooleanProperty(String property) {
      return SreeEnv.getBooleanProperty(property, "true", "CHECKED");
   }

   private boolean checkPermission(TimeRange range, Principal user) {
      return securityProvider.checkPermission(
         user, ResourceType.SCHEDULE_TIME_RANGE, range.getName(), ResourceAction.ACCESS);
   }

   /**
    * Rejects a client-supplied organization id that is not the caller's own organization unless
    * the caller is a site administrator, so the request cannot switch into another organization.
    */
   private void checkOrganizationAccess(String orgId, Principal principal)
      throws SecurityException
   {
      if(!Tool.isEmptyString(orgId) && !OrganizationManager.getInstance().isSiteAdmin(principal) &&
         !(principal instanceof XPrincipal xp && orgId.equalsIgnoreCase(xp.getOrgId())))
      {
         throw new SecurityException(String.format(
            "Unauthorized access to organization \"%s\" by %s", orgId, principal));
      }
   }

   /**
    * Verifies that the caller may assign the owner and run-as identity requested in the task
    * options. An identity that is unchanged from the saved task, the caller itself, or (for the
    * run-as identity) the task owner is always allowed; any other identity requires admin
    * permission on that user or group. Bug #77281, a caller that isn't a site admin may only
    * assign an identity the editor offers (ScheduleTaskIdentityChecker), the admin permission
    * alone is granted on a user that doesn't exist.
    */
   private void checkTaskIdentityPermission(TaskOptionsPaneModel options, ScheduleTask task,
                                            Principal principal)
      throws SecurityException
   {
      if(options == null) {
         return;
      }

      IdentityID caller = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID owner = Tool.isEmptyString(options.owner()) ?
         null : getIdentityId(options.owner(), principal);

      if(owner != null && !owner.equals(task.getOwner()) && !owner.equals(caller) &&
         (!securityProvider.checkPermission(principal, ResourceType.SECURITY_USER,
                                            owner.convertToKey(), ResourceAction.ADMIN) ||
          !identityChecker.isOwnerAllowed(owner, principal)))
      {
         throw new SecurityException(String.format(
            "Unauthorized assignment of task owner \"%s\" by %s", owner, principal));
      }

      // Bug #79863, changing the owner of an existing task also takes the task away from its
      // current owner, so the caller must be that owner or administer it, even when the new
      // owner is the caller itself.
      if(owner != null && !owner.equals(task.getOwner()) &&
         !identityChecker.isUnrestricted(principal))
      {
         IdentityID current = task.getOwner();

         if(current == null || !current.equals(caller) &&
            !securityProvider.checkPermission(principal, ResourceType.SECURITY_USER,
                                              current.convertToKey(), ResourceAction.ADMIN))
         {
            throw new SecurityException(String.format(
               "Unauthorized change of task owner \"%s\" by %s", current, principal));
         }
      }

      // Bug #77281, clearing the execute-as identity, setting it to the owner or to a name that
      // doesn't resolve all store an identity that runs the task as its owner, which runs with
      // elevated roles (the org admin roles of its org since Bug #77452) when the owner doesn't
      // exist and has the name of a site admin. Check the
      // identity that is stored, before anything is saved (updateTaskName saves a rename).
      IdentityID newOwner = owner != null ? owner : task.getOwner();
      Identity newIdentity = getNewIdentity(options, task.getIdentity(), principal);

      if(!identityChecker.isRunAsOwnerAllowed(task.getOwner(), task.getIdentity(), newOwner,
                                              newIdentity, principal))
      {
         throw new SecurityException(String.format(
            "Unauthorized assignment of task run-as identity \"%s\" by %s, the task would " +
            "run as its owner \"%s\"", options.idName(), principal, newOwner));
      }

      if(Tool.isEmptyString(options.idName())) {
         return;
      }

      IdentityID runAs = getIdentityId(options.idName(), principal);
      int type = options.idType();
      Identity oldIdentity = task.getIdentity();
      boolean unchanged = oldIdentity != null && oldIdentity.getType() == type &&
         runAs.equals(oldIdentity.getIdentityID());
      IdentityID taskOwner = owner != null ? owner : task.getOwner();
      boolean selfOrOwner = type == Identity.USER &&
         (runAs.equals(caller) || runAs.equals(taskOwner));

      if(!unchanged && !selfOrOwner) {
         ResourceType resourceType = type == Identity.GROUP ? ResourceType.SECURITY_GROUP :
            type == Identity.ROLE ? ResourceType.SECURITY_ROLE : ResourceType.SECURITY_USER;

         if(!securityProvider.checkPermission(principal, resourceType, runAs.convertToKey(),
                                              ResourceAction.ADMIN) ||
            !identityChecker.isExecuteAsAllowed(runAs, type, taskOwner, principal))
         {
            throw new SecurityException(String.format(
               "Unauthorized assignment of task run-as identity \"%s\" by %s", runAs,
               principal));
         }
      }
   }

   /**
    * Gets the execute-as identity that saving the task options stores in a task.
    */
   private Identity getNewIdentity(TaskOptionsPaneModel model, Identity oldIdentity,
                                   Principal principal)
   {
      // Bug #77168, the EM Options-pane always posts a null idName when security is disabled
      // (task-options-pane.component.ts nulls _executeAs whenever model.securityEnabled is
      // false), even when the save didn't touch execute-as at all, so a null idName here
      // doesn't mean the caller asked to clear it -- unlike the "Clear" action offered by the
      // security-enabled UI, which must still fall through to null/owner below. Leave the
      // stored identity alone in that case, so a kept placeholder for an unresolvable
      // execute-as (ScheduleTask.parseXML, Bug #77120) survives an unrelated edit instead of
      // being dropped. Use the server's own security state (the same check that produces
      // model.securityEnabled() for the client in the first place), not the client-supplied
      // model.securityEnabled(), which the save path has never trusted for anything else.
      if(model.idName() == null && !isSecurityEnabled()) {
         return oldIdentity;
      }

      int type = model.idType();
      IdentityID newIdentityID = getIdentityId(model.idName(), principal);
      Identity newIdentity = SUtil.getIdentity(newIdentityID, type);

      // Bug #77120, an unrelated edit must not clear an execute-as identity that can't be
      // resolved right now, otherwise the task silently falls back to running as its owner
      if(newIdentity == null && oldIdentity != null && oldIdentity.getType() == type &&
         Tool.equals(oldIdentity.getIdentityID(), newIdentityID))
      {
         newIdentity = oldIdentity;
      }

      return newIdentity;
   }

   private IdentityID getIdentityId(String name, Principal principal) {
      if(name == null) {
         return null;
      }

      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      return new IdentityID(name, orgId);
   }

   private final AnalyticRepository analyticRepository;
   private final ScheduleManager scheduleManager;
   private final ScheduleService scheduleService;
   private final ScheduleConditionService scheduleConditionService;
   private final SecurityProvider securityProvider;
   private final ScheduleTaskFolderService scheduleTaskFolderService;
   private final SecurityEngine securityEngine;
   private final ScheduleTaskIdentityChecker identityChecker;

   /**
    * Bug #77973, pairs the items the editor sends with the stored items they replace.
    *
    * @param originalIndexes the original index of each item the editor sends.
    * @param identified      true if the items carry their original index. If not (an older
    *                        client), an item is paired with the stored item at its position.
    * @param stored          the stored items.
    *
    * @return the stored item each item replaces and takes its secrets from, by the position of
    *         the item. An index that isn't a stored position is a new item. Only the first item
    *         that claims a stored item replaces it, a later one is a copy of it, which takes the
    *         secrets (the editors only send placeholders for them) but is a new item otherwise.
    */
   static <T> List<StoredItem<T>> pairWithStored(List<Integer> originalIndexes,
                                                 boolean identified, List<T> stored)
   {
      List<StoredItem<T>> pairs = new ArrayList<>();
      Set<Integer> claimed = new HashSet<>();

      for(int i = 0; i < originalIndexes.size(); i++) {
         Integer index = identified ? originalIndexes.get(i) : Integer.valueOf(i);

         if(index == null || index < 0 || index >= stored.size()) {
            pairs.add(new StoredItem<>(null, null));
            continue;
         }

         T item = stored.get(index);
         pairs.add(new StoredItem<>(claimed.add(index) ? item : null, item));
      }

      return pairs;
   }

   /**
    * The stored item an item of the editor replaces, and the one it takes its secrets from.
    */
   record StoredItem<T>(T paired, T secretSource) {
   }

   /** The model of the stored action at a position, so that a save pairs it with it. */
   public static ScheduleActionModel withOriginalIndex(ScheduleActionModel model, int index) {
      if(model instanceof GeneralActionModel general) {
         return GeneralActionModel.builder().from(general).originalIndex(index).build();
      }
      else if(model instanceof BackupActionModel backup) {
         return BackupActionModel.builder().from(backup).originalIndex(index).build();
      }
      else if(model instanceof BatchActionModel batch) {
         return BatchActionModel.builder().from(batch).originalIndex(index).build();
      }

      return model;
   }

   /** The model of the stored condition at a position, so that a save pairs it with it. */
   public static ScheduleConditionModel withOriginalIndex(ScheduleConditionModel model,
                                                           int index)
   {
      if(model instanceof TimeConditionModel time) {
         return TimeConditionModel.builder().from(time).originalIndex(index).build();
      }
      else if(model instanceof CompletionConditionModel completion) {
         return CompletionConditionModel.builder().from(completion).originalIndex(index).build();
      }

      return model;
   }

   private static final ObjectMapper CONTENT_MAPPER = new ObjectMapper();
   private static final Logger LOG =
      LoggerFactory.getLogger(ScheduleTaskService.class);
}
