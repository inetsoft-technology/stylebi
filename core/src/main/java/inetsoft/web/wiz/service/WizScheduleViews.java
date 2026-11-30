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

import inetsoft.sree.schedule.AbstractAction;
import inetsoft.sree.schedule.CompletionCondition;
import inetsoft.sree.schedule.ScheduleAction;
import inetsoft.sree.schedule.ScheduleCondition;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ScheduleTaskMetaData;
import inetsoft.sree.schedule.TaskActivity;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.util.Identity;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.wiz.service.WizScheduleService.ActionView;
import inetsoft.web.wiz.service.WizScheduleService.ConditionView;
import inetsoft.web.wiz.service.WizScheduleService.ExecuteAsView;
import inetsoft.web.wiz.service.WizScheduleService.OptionsView;
import inetsoft.web.wiz.service.WizScheduleService.RunView;
import inetsoft.web.wiz.service.WizScheduleService.StatusView;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.function.Function;

/**
 * Maps a stored schedule task to what the Schedule page shows about it: its owner and folder,
 * every condition (including the task a chained condition waits on), every action and what it
 * delivers (email, save to disk, notification), the status of its last and next run and, for a
 * single read, its options. The same view is returned for every task the caller can see, not only
 * for a task of one dashboard email.
 *
 * <p>Permission-dependent fields ({@code editable}) are evaluated on the real user
 * ({@link WizDashboardAccess#realUser}), never on the wiz principal, which every check approves.
 * Nothing secret is returned: the view carries no password, secret id or server path.</p>
 */
@Component
public class WizScheduleViews {
   @Autowired
   public WizScheduleViews(ScheduleService scheduleService, ScheduleTaskService scheduleTaskService,
                           WizDashboardAccess access)
   {
      this(scheduleService, scheduleTaskService, access, ScheduleCondition::toString);
   }

   /**
    * @param summarizer the text of a condition as the Schedule page shows it; the condition's own
    *                   {@code toString} needs the server environment, which a unit test replaces.
    */
   WizScheduleViews(ScheduleService scheduleService, ScheduleTaskService scheduleTaskService,
                    WizDashboardAccess access, Function<ScheduleCondition, String> summarizer)
   {
      this.scheduleService = scheduleService;
      this.scheduleTaskService = scheduleTaskService;
      this.access = access;
      this.summarizer = summarizer;
   }

   /**
    * The view of a task for the caller.
    *
    * @param task the task, stored or about to be stored.
    * @param user the request principal.
    * @param full {@code true} for the single read, which adds the Options tab.
    */
   public TaskView view(ScheduleTask task, Principal user, boolean full) {
      IdentityID caller = WizDashboardAccess.caller(user);
      IdentityID owner = task.getOwner();
      boolean ownerIsYou = caller.equals(owner);
      List<ConditionView> conditions = new ArrayList<>();
      List<String> schedule = new ArrayList<>();

      for(int i = 0; i < task.getConditionCount(); i++) {
         conditions.add(conditionView(task.getCondition(i)));
         schedule.add(WizScheduleService.describe(task.getCondition(i)));
      }

      List<ActionView> actions = new ArrayList<>();
      ViewsheetAction first = null;

      for(int i = 0; i < task.getActionCount(); i++) {
         ScheduleAction action = task.getAction(i);
         actions.add(actionView(action));

         if(first == null && action instanceof ViewsheetAction dashboard) {
            first = dashboard;
         }
      }

      // the fields every earlier plugin version read come from the first dashboard action
      String path = null;
      String scope = null;
      List<String> bookmarks = new ArrayList<>();

      if(first != null) {
         AssetEntry entry = AssetEntry.createAssetEntry(first.getViewsheet());
         path = entry.getPath();
         scope = WizScheduleService.scopeName(entry);

         if(first.getBookmarks() != null) {
            for(String bookmark : first.getBookmarks()) {
               if(bookmark != null) {
                  bookmarks.add(bookmark);
               }
            }
         }
      }

      ScheduleTaskMetaData meta = ScheduleManager.getTaskMetaData(task.getTaskId());
      Principal real = WizDashboardAccess.realUser(user);
      boolean editable = ownerIsYou || scheduleTaskService.canDeleteTask(task, real) ||
         access.hasTaskWrite(real, task.getTaskId());

      return new TaskView(meta.getTaskName(), owner == null ? null : owner.getName(), ownerIsYou,
                          ScheduleTaskFolderService.getTaskFolderPath(task), task.isEnabled(),
                          task.getDescription(), editable, conditions, actions,
                          status(task.getTaskId()), full ? options(task) : null, path, scope,
                          schedule,
                          first == null ? List.of() : WizScheduleService.split(first.getEmails()),
                          first == null ? List.of() :
                             WizScheduleService.split(first.getCCAddresses()),
                          first == null ? List.of() :
                             WizScheduleService.split(first.getBCCAddresses()),
                          first == null ? null : first.getSubject(),
                          first == null ? null : first.getMessage(),
                          first == null ? null : first.getFileFormat(), bookmarks);
   }

   private ConditionView conditionView(ScheduleCondition condition) {
      String summary = condition == null ? "" : summarizer.apply(condition);

      if(condition instanceof CompletionCondition completion) {
         String waitsOn = completion.getTaskName();

         if(waitsOn == null || waitsOn.isEmpty()) {
            return new ConditionView("chained", summary, null, null, null);
         }

         // a system task (a data cycle, a backup) has no owner; its listed name is the id
         if(ScheduleManager.isInternalTask(waitsOn) || waitsOn.indexOf(':') < 0) {
            return new ConditionView("chained", summary, waitsOn, null, true);
         }

         ScheduleTaskMetaData meta = ScheduleManager.getTaskMetaData(waitsOn);
         IdentityID owner = IdentityID.getIdentityIDFromKey(meta.getTaskOwnerId());
         return new ConditionView("chained", summary, meta.getTaskName(),
                                  owner == null ? meta.getTaskOwnerId() : owner.getName(), null);
      }

      return new ConditionView(conditionType(condition), summary, null, null, null);
   }

   private static String conditionType(ScheduleCondition condition) {
      if(!(condition instanceof TimeCondition time)) {
         return "other";
      }

      return switch(time.getType()) {
      case TimeCondition.AT -> "once";
      case TimeCondition.EVERY_DAY -> "daily";
      case TimeCondition.EVERY_WEEK -> "weekly";
      case TimeCondition.EVERY_MONTH -> "monthly";
      case TimeCondition.EVERY_HOUR -> "hourly";
      default -> "other";
      };
   }

   private ActionView actionView(ScheduleAction action) {
      List<String> delivers = new ArrayList<>();
      String path = null;
      String scope = null;

      if(action instanceof AbstractAction abstractAction) {
         if(notEmpty(abstractAction.getEmails())) {
            delivers.add("email");
         }
      }

      if(action instanceof ViewsheetAction dashboard) {
         int[] saved = dashboard.getSaveFormats();

         if(saved != null && saved.length > 0) {
            delivers.add("saveToDisk");
         }

         AssetEntry entry = AssetEntry.createAssetEntry(dashboard.getViewsheet());

         if(entry != null) {
            path = entry.getPath();
            scope = WizScheduleService.scopeName(entry);
         }
      }

      if(action instanceof AbstractAction abstractAction &&
         notEmpty(abstractAction.getNotifications()))
      {
         delivers.add("notification");
      }

      String type = action instanceof ViewsheetAction ? "dashboard" :
         action == null ? "other" : action.getClass().getSimpleName();
      return new ActionView(type, path, scope, delivers, action == null ? "" : action.toString());
   }

   private static boolean notEmpty(String text) {
      return text != null && !text.isBlank();
   }

   /** The status the Status column and the error dialog show; null for a task that never ran. */
   private StatusView status(String taskId) {
      TaskActivity activity = taskId == null ? null : scheduleService.getActivity(taskId);

      if(activity == null) {
         return null;
      }

      RunView lastRun = new RunView(activity.getLastRunStatus(), iso(activity.getLastRunStart()),
                                    iso(activity.getLastRunEnd()), activity.getError());
      WizScheduleService.NextRunView nextRun = new WizScheduleService.NextRunView(
         activity.getNextRunStatus(), iso(activity.getNextRunStart()));
      return new StatusView(lastRun, nextRun);
   }

   /** ISO-8601 with the server's offset; null for "never". */
   private static String iso(long millis) {
      return millis <= 0 ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
         Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
   }

   /** The Options tab of a stored task. */
   private static OptionsView options(ScheduleTask task) {
      ZoneId zone = task.getTimeZone() == null || task.getTimeZone().isBlank() ?
         ZoneId.systemDefault() : TimeZone.getTimeZone(task.getTimeZone()).toZoneId();
      ExecuteAsView executeAs = null;

      if(task.getIdentity() != null && task.getIdentity().getIdentityID() != null) {
         executeAs = new ExecuteAsView(
            task.getIdentity().getType() == Identity.Type.GROUP.code() ? "group" : "user",
            task.getIdentity().getIdentityID().getName());
      }

      return new OptionsView(day(task.getStartDate(), zone), day(task.getEndDate(), zone),
                             task.isDeleteIfNoMoreRun(), task.getTimeZone(), executeAs,
                             task.getLocale());
   }

   private static String day(Date date, ZoneId zone) {
      return date == null ? null : date.toInstant().atZone(zone).toLocalDate().toString();
   }

   private final ScheduleService scheduleService;
   private final ScheduleTaskService scheduleTaskService;
   private final WizDashboardAccess access;
   private final Function<ScheduleCondition, String> summarizer;
}
