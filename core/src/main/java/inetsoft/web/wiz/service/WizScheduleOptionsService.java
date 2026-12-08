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

import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.schedule.TimeRange;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.util.Catalog;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskActionService;
import inetsoft.web.admin.schedule.ScheduleTaskActionServiceProxy;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.ScheduleTaskService.ActionFeatures;
import inetsoft.web.admin.schedule.ScheduleTaskService.LocaleOption;
import inetsoft.web.admin.schedule.model.ScheduleAlertModel;
import inetsoft.web.admin.schedule.model.TimeZoneModel;
import inetsoft.web.admin.schedule.model.UsersModel;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The values the Schedule page's dropdowns and pickers offer the signed-in user, for the
 * composer-chat plugin (Redmine #82563): the schedule options the user holds, the server time
 * ranges, time zones, locales, formats and save locations, the tasks a chained task may wait on,
 * the identities a task may run as, the task folders, the recipients the Select Emails dialog
 * lists and, for one dashboard, its bookmarks, parameters, highlights and table assemblies.
 *
 * <p>Every general list comes from the service that fills the same dropdown of the portal
 * Schedule page and is evaluated on the real user ({@link WizDashboardAccess#realUser}), never on
 * the wiz principal, which every permission check approves. The dashboard sections (bookmarks,
 * parameters, highlights, table assemblies) read the dashboard as the wiz principal, like the rest
 * of the wiz delivery code, after the real user's READ right on that dashboard was checked
 * ({@link WizDashboardAccess#requireReadableDashboard}); a dashboard that cannot be opened makes
 * only the three sections that need it unavailable. A section the user is not allowed to use is
 * answered with {@code {available: false, reason}} instead of an empty list, so the caller can
 * tell "none exist" from "not yours to use". Nothing secret is returned: a save location is
 * named by its label only.</p>
 */
@Service
public class WizScheduleOptionsService {
   @Autowired
   public WizScheduleOptionsService(WizDashboardAccess access,
                                    ScheduleTaskService scheduleTaskService,
                                    ScheduleService scheduleService,
                                    ScheduleTaskFolderService scheduleTaskFolderService,
                                    ScheduleTaskActionService actionService,
                                    ScheduleTaskActionServiceProxy actionServiceProxy,
                                    ViewsheetService viewsheetService)
   {
      this.access = access;
      this.scheduleTaskService = scheduleTaskService;
      this.scheduleService = scheduleService;
      this.scheduleTaskFolderService = scheduleTaskFolderService;
      this.actionService = actionService;
      this.actionServiceProxy = actionServiceProxy;
      this.viewsheetService = viewsheetService;
   }

   /**
    * The requested sections.
    *
    * @param path    a dashboard path; required for the dashboard sections, which are then part of
    *                the default.
    * @param scope   {@code "global"} (the default) or {@code "user"}; only with a path.
    * @param include the sections to return; null or empty for every section but
    *                {@code recipients} (which can be large).
    */
   public Map<String, Object> getOptions(String path, String scope, List<String> include,
                                         Principal user)
      throws Exception
   {
      access.requireScheduleAccess(user);
      boolean dashboard = path != null && !path.isBlank();

      if(!dashboard && scope != null && !scope.isBlank()) {
         throw new IllegalArgumentException("'scope' needs 'path': name the dashboard it applies to.");
      }

      List<String> sections = sections(include, dashboard);
      Principal real = WizDashboardAccess.realUser(user);
      ActionFeatures features = scheduleTaskService.getActionFeatures(real);
      Map<String, Object> result = new LinkedHashMap<>();

      for(String section : sections) {
         if(!DASHBOARD_SECTIONS.contains(section)) {
            result.put(section, section(section, features, real));
         }
      }

      if(dashboard) {
         AssetEntry entry = access.requireReadableDashboard(path, scope, user);
         List<String> wanted = sections.stream().filter(DASHBOARD_SECTIONS::contains).toList();
         result.putAll(dashboardSections(entry, wanted, user));
      }

      return result;
   }

   private List<String> sections(List<String> include, boolean dashboard) {
      List<String> sections = new ArrayList<>();

      if(include == null || include.isEmpty()) {
         for(String section : SECTIONS) {
            if(!"recipients".equals(section) && (dashboard || !DASHBOARD_SECTIONS.contains(section))) {
               sections.add(section);
            }
         }

         return sections;
      }

      for(String name : include) {
         String section = name == null ? "" : name.trim();

         if(!SECTIONS.contains(section)) {
            throw new IllegalArgumentException(
               "'include' has an unknown section \"" + section + "\"; valid sections: " +
               String.join(", ", SECTIONS) + ".");
         }

         if(!dashboard && DASHBOARD_SECTIONS.contains(section)) {
            throw new IllegalArgumentException(
               "'include' names \"" + section + "\", which needs 'path': name the dashboard.");
         }

         if(!sections.contains(section)) {
            sections.add(section);
         }
      }

      return sections;
   }

   private Object section(String section, ActionFeatures features, Principal real)
      throws Exception
   {
      return switch(section) {
         case "permissions" -> permissions(features, real);
         case "timeRanges" -> timeRanges(real);
         case "timeZones" -> TimeZoneModel.getTimeZoneOptions().stream()
            .map(TimeZoneModel::timeZoneId).toList();
         case "locales" -> locales();
         case "formats" -> formats(features);
         case "serverLocations" -> features.saveToDisk() ?
            (Object) scheduleTaskService.getServerLocationLabels(real) :
            unavailable("You do not have the Save to Disk option of the Schedule page.");
         case "serverLocationPaths" -> features.saveToDisk() ?
            (Object) serverLocationPaths(real) :
            unavailable("You do not have the Save to Disk option of the Schedule page.");
         case "chainableTasks" -> chainableTasks(real);
         case "executeAs" -> executeAs(real);
         case "folders" -> folders(real);
         case "recipients" -> recipients(real);
         default -> throw new IllegalStateException("No such section: " + section);
      };
   }

   /**
    * The folder behind each server location's label, as the Schedule page's location dropdown
    * holds it, so a caller of the editor tools can write a path inside one (Bug #83523). The
    * login of an FTP or SFTP location is not part of it.
    */
   private List<LocationPath> serverLocationPaths(Principal real) {
      return scheduleTaskService.getServerLocations(real).stream()
         .map(l -> new LocationPath(
            l.label(), WizScheduleEditorOptions.hideLogin(l.path()),
            l.pathInfoModel() != null && l.pathInfoModel().ftp()))
         .toList();
   }

   private Permissions permissions(ActionFeatures features, Principal real) throws Exception {
      return new Permissions(scheduleTaskService.isStartTimeEnabled(real),
                             scheduleTaskService.isTimeRangeEnabled(real),
                             features.emailDelivery(), features.saveToDisk(),
                             features.notificationEmail(), features.expandComponents(),
                             // the portal creates a task in the root folder without a folder right
                             true,
                             // adding a folder to the root and moving anything into it need the
                             // Write right on the root, the check the folder tool makes
                             scheduleTaskFolderService.checkFolderPermission(
                                "/", real, ResourceAction.WRITE),
                             // the Schedule page types a From address only when the server allows it
                             "true".equals(SreeEnv.getProperty("mail.from.enabled", "false")));
   }

   private Object timeRanges(Principal real) {
      if(!scheduleTaskService.isTimeRangeEnabled(real)) {
         return unavailable("You do not have the Time Range option of the Schedule page.");
      }

      Catalog catalog = Catalog.getCatalog(real);
      List<TimeRangeView> ranges = new ArrayList<>();

      for(TimeRange range : scheduleTaskService.getAllowedTimeRanges(real)) {
         ranges.add(new TimeRangeView(range.getName(), catalog.getString(range.getName()),
                                      range.getStartTime().format(HOUR_MINUTE),
                                      range.getEndTime().format(HOUR_MINUTE),
                                      range.isDefault()));
      }

      return ranges;
   }

   private List<LocaleView> locales() {
      List<LocaleView> locales = new ArrayList<>();
      locales.add(new LocaleView("default", "Default"));

      for(LocaleOption option : scheduleTaskService.getLocaleOptions()) {
         locales.add(new LocaleView(option.code(), option.label()));
      }

      return locales;
   }

   private FormatsView formats(ActionFeatures features) {
      Object email = features.emailDelivery() ?
         (Object) scheduleTaskService.getVSMailFormatNames() :
         unavailable("You do not have the Email Delivery option of the Schedule page.");
      Object saveToDisk = features.saveToDisk() ?
         (Object) scheduleTaskService.getVSSaveFormatNames() :
         unavailable("You do not have the Save to Disk option of the Schedule page.");
      return new FormatsView(email, saveToDisk);
   }

   /** The tasks the Run After dropdown lists, system tasks included. */
   private List<ChainableTask> chainableTasks(Principal real) {
      List<ChainableTask> tasks = new ArrayList<>();

      for(NameLabelTuple tuple : scheduleService.getScheduleTaskNamesModel(real).allTasks()) {
         WizScheduleConditions.ChainRef ref = WizScheduleConditions.chainRef(tuple.name());
         tasks.add(new ChainableTask(ref.name(), ref.owner(), ref.system()));
      }

      return tasks;
   }

   /**
    * What the portal's Execute As picker lists, from the same users model, and only where the
    * Options tab enables the picker: security is on, the caller is not in the self organization
    * and can administer at least one user. Otherwise the section says so.
    */
   private Object executeAs(Principal real) {
      return scheduleTaskService.getExecuteAsChoices(real)
         .<Object>map(choices -> new ExecuteAsView(
            choices.users().stream().map(IdentityID::getName).toList(),
            choices.groups().stream().map(IdentityID::getName).toList()))
         .orElseGet(() -> unavailable(EXECUTE_AS_UNAVAILABLE));
   }

   /** Why the Execute As picker is not offered. */
   static final String EXECUTE_AS_UNAVAILABLE =
      "Execute As is available only when security is enabled, you are not in the self " +
      "organization and you can administer at least one user.";

   /** The task folders the caller can read, with whether each can also be written. */
   private List<FolderView> folders(Principal real) throws Exception {
      List<FolderView> folders = new ArrayList<>();
      collectFolders("/", real, folders, new HashSet<>());
      return folders;
   }

   private void collectFolders(String path, Principal real, List<FolderView> folders,
                               Set<String> seen)
      throws Exception
   {
      if(!seen.add(path)) {
         return;
      }

      for(TreeNodeModel node : scheduleTaskFolderService.getBrowserFolder(path, false, real)
         .folderList())
      {
         if(!(node.data() instanceof AssetEntry entry)) {
            continue;
         }

         folders.add(new FolderView(
            entry.getPath(), access.hasFolderRight(real, entry.getPath(), ResourceAction.WRITE)));
         collectFolders(entry.getPath(), real, folders, seen);
      }
   }

   /** The users and groups the Select Emails dialog lists. */
   private RecipientsView recipients(Principal real) {
      UsersModel model = scheduleService.getUsersModel(real);
      return new RecipientsView(
         model.emailUsers().stream().map(IdentityID::getName).toList(),
         model.emailGroups().stream().map(IdentityID::getName).toList());
   }

   /**
    * The sections of one dashboard. The runtime dashboard is opened once for the three that need
    * it and always closed; one section that cannot be read does not take the others with it.
    */
   private Map<String, Object> dashboardSections(AssetEntry entry, List<String> wanted,
                                                 Principal user)
      throws Exception
   {
      Map<String, Object> result = new LinkedHashMap<>();

      if(wanted.contains("bookmarks")) {
         result.put("bookmarks", read("bookmarks", () -> bookmarks(entry, user)));
      }

      // only the bookmarks are read without the runtime dashboard
      if(wanted.stream().allMatch("bookmarks"::equals)) {
         return result;
      }

      String runtimeId;

      try {
         runtimeId = viewsheetService.openViewsheet(entry, user, false);
      }
      catch(Exception e) {
         // a dashboard that cannot be opened loses only the sections that need it
         LOG.warn("Schedule options could not open dashboard {}", entry.getPath(), e);

         for(String section : wanted) {
            if(!"bookmarks".equals(section)) {
               result.put(section, unreadable(section, e));
            }
         }

         return result;
      }

      try {
         if(wanted.contains("parameters")) {
            result.put("parameters", read(
               "parameters", () -> actionServiceProxy.getViewsheetParameters(runtimeId, user)));
         }

         if(wanted.contains("highlights")) {
            result.put("highlights", read("highlights", () -> highlights(runtimeId, user)));
         }

         if(wanted.contains("tableAssemblies")) {
            result.put("tableAssemblies", read(
               "tableAssemblies",
               () -> actionServiceProxy.getViewsheetTableDataAssemblies(runtimeId, user)));
         }
      }
      finally {
         close(runtimeId, user);
      }

      return result;
   }

   private List<BookmarkView> bookmarks(AssetEntry entry, Principal user) {
      List<BookmarkView> bookmarks = new ArrayList<>();

      for(VSBookmarkInfoModel model : actionService.getBookmarks(entry.toIdentifier(), false,
                                                                  user))
      {
         IdentityID owner = model.owner();
         bookmarks.add(new BookmarkView(model.name(), owner == null ? null : owner.getName(),
                                        bookmarkType(model.type()), model.label(),
                                        owner == null ? null : owner.getOrgID()));
      }

      return bookmarks;
   }

   private static String bookmarkType(int type) {
      return switch(type) {
         case VSBookmarkInfo.ALLSHARE -> "all";
         case VSBookmarkInfo.GROUPSHARE -> "group";
         default -> "private";
      };
   }

   /**
    * The highlights and the table assemblies a dashboard offers an alert and a CSV export, for
    * checking what a schedule task names. The runtime dashboard is opened once and always closed.
    *
    * @throws Exception when the dashboard cannot be opened or read: a name cannot be checked then,
    *                   and the caller refuses instead of storing an unchecked one.
    */
   DashboardLists dashboardLists(AssetEntry entry, Principal user) throws Exception {
      String runtimeId = viewsheetService.openViewsheet(entry, user, false);

      try {
         return new DashboardLists(
            highlights(runtimeId, user),
            actionServiceProxy.getViewsheetTableDataAssemblies(runtimeId, user));
      }
      finally {
         close(runtimeId, user);
      }
   }

   /** The names a dashboard offers an alert (highlights) and a CSV export (table assemblies). */
   record DashboardLists(List<HighlightView> highlights, List<String> tableAssemblies) {
   }

   private List<HighlightView> highlights(String runtimeId, Principal user) throws Exception {
      List<HighlightView> highlights = new ArrayList<>();

      for(ScheduleAlertModel model : actionServiceProxy.getViewsheetHighlights(runtimeId, user)) {
         highlights.add(new HighlightView(model.element(), model.highlight()));
      }

      return highlights;
   }

   /** One section's data, or why it could not be read. */
   private static Object read(String section, Reader reader) {
      try {
         return reader.read();
      }
      catch(Exception e) {
         LOG.warn("Schedule options section \"{}\" could not be read", section, e);
         return unreadable(section, e);
      }
   }

   private static Unavailable unreadable(String section, Exception e) {
      return unavailable("The " + section + " of this dashboard could not be read: " +
                         (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
   }

   private void close(String runtimeId, Principal user) {
      if(runtimeId == null) {
         return;
      }

      try {
         actionServiceProxy.closeViewsheet(runtimeId, user);
      }
      catch(Exception e) {
         LOG.warn("Failed to close runtime [{}] after reading the schedule options", runtimeId, e);
      }
   }

   private static Unavailable unavailable(String reason) {
      return new Unavailable(false, reason);
   }

   @FunctionalInterface
   private interface Reader {
      Object read() throws Exception;
   }

   /** A section the caller may not use, or that could not be read. */
   public record Unavailable(boolean available, String reason) {
   }

   /**
    * What the caller may set. {@code fromEmail} is true when the server lets a user type the
    * From address of an email action ({@code mail.from.enabled}); otherwise the Schedule page
    * shows it read-only and a request that sets one is refused.
    */
   public record Permissions(boolean startTime, boolean timeRange, boolean emailDelivery,
                             boolean saveToDisk, boolean notificationEmail,
                             boolean expandComponents, boolean canCreateInRoot,
                             boolean canWriteRoot, boolean fromEmail)
   {
   }

   /**
    * A time range the caller may use. {@code defaultRange} is the flag the schedule editor's time
    * range model requires, so an item can be sent back as it is.
    */
   public record TimeRangeView(String name, String label, String startTime, String endTime,
                               boolean defaultRange)
   {
   }

   public record LocaleView(String value, String label) {
   }

   /** Each list is the formats or an {@link Unavailable}. */
   public record FormatsView(Object email, Object saveToDisk) {
   }

   public record ChainableTask(String name, String owner, boolean system) {
   }

   public record ExecuteAsView(List<String> users, List<String> groups) {
   }

   public record FolderView(String path, boolean canWrite) {
   }

   public record RecipientsView(List<String> users, List<String> groups) {
   }

   /**
    * A bookmark of the dashboard. A bookmark is identified by its name and its owner identity (the
    * owner's name and organization), so {@code ownerOrgId} is the owner's organization id. It is
    * always written: JSON null means the owner belongs to the global (no) organization, while a
    * missing field means a server that does not report it.
    */
   public record BookmarkView(String name, String owner, String type, String label,
                              @JsonInclude(JsonInclude.Include.ALWAYS) String ownerOrgId)
   {
   }

   public record HighlightView(String assembly, String highlight) {
   }

   /** A server location's label and the folder behind it, and whether it is an FTP/SFTP one. */
   public record LocationPath(String label, String path, boolean ftp) {
   }

   static final List<String> SECTIONS = List.of(
      "permissions", "timeRanges", "timeZones", "locales", "formats", "serverLocations",
      "serverLocationPaths", "chainableTasks", "executeAs", "folders", "recipients", "bookmarks", "parameters",
      "highlights", "tableAssemblies");
   private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm");
   private static final Set<String> DASHBOARD_SECTIONS = Set.of(
      "bookmarks", "parameters", "highlights", "tableAssemblies");

   private static final Logger LOG = LoggerFactory.getLogger(WizScheduleOptionsService.class);
   private final WizDashboardAccess access;
   private final ScheduleTaskService scheduleTaskService;
   private final ScheduleService scheduleService;
   private final ScheduleTaskFolderService scheduleTaskFolderService;
   private final ScheduleTaskActionService actionService;
   private final ScheduleTaskActionServiceProxy actionServiceProxy;
   private final ViewsheetService viewsheetService;
}
