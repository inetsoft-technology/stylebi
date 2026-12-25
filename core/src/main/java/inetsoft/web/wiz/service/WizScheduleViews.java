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
import inetsoft.web.wiz.service.WizScheduleConditions.ChainRef;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.admin.schedule.model.ServerLocation;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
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
         conditions.add(conditionView(task.getCondition(i), full));
         schedule.add(scheduleText(task.getCondition(i)));
      }

      List<ActionView> actions = new ArrayList<>();
      ViewsheetAction first = null;
      Principal real = WizDashboardAccess.realUser(user);

      for(int i = 0; i < task.getActionCount(); i++) {
         ScheduleAction action = task.getAction(i);
         actions.add(actionView(action, full, real));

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
      boolean canDelete = scheduleTaskService.canDeleteTask(task, real);
      boolean editable = ownerIsYou || canDelete || access.hasTaskWrite(real, task.getTaskId());

      return new TaskView(meta.getTaskName(), owner == null ? null : owner.getName(), ownerIsYou,
                          ScheduleTaskFolderService.getTaskFolderPath(task), task.isEnabled(),
                          task.getDescription(), editable, canDelete, conditions, actions,
                          status(task.getTaskId()), full ? options(task) : null, path, scope,
                          schedule,
                          first == null ? List.of() : WizScheduleService.split(first.getEmails()),
                          first == null ? List.of() :
                             WizScheduleService.split(first.getCCAddresses()),
                          first == null ? List.of() :
                             WizScheduleService.split(first.getBCCAddresses()),
                          first == null ? null : first.getSubject(),
                          first == null ? null :
                             WizMessageText.ofStored(first.getMessage(), first.isMessageHtml()),
                          first == null ? null : first.getFileFormat(), bookmarks, null);
   }

   /**
    * The text of a condition in the legacy {@code schedule} list. The earlier wording stays for
    * the kinds the first plugin versions could make (run once, daily, weekly every week, monthly
    * on a day in every month, all at a start time); every other kind (hourly, the nth weekday, a
    * time range, chained) is
    * described by the condition's own text, which is what the Schedule page shows. A time range's
    * start time is balanced after the save, so no clock time is read from the task for it.
    */
   private String scheduleText(ScheduleCondition condition) {
      if(condition instanceof TimeCondition time && time.getTimeRange() == null) {
         boolean legacy = switch(time.getType()) {
         case TimeCondition.AT, TimeCondition.EVERY_DAY -> true;
         // the legacy weekly wording has no interval, the monthly one no months
         case TimeCondition.EVERY_WEEK -> time.getInterval() <= 1;
         case TimeCondition.EVERY_MONTH -> time.getWeekOfMonth() <= 0 &&
            time.getMonthsOfYear().length == 12;
         default -> false;
         };

         if(legacy) {
            return WizScheduleService.describe(condition);
         }
      }

      return condition == null ? "" : summarizer.apply(condition);
   }

   /**
    * @param full {@code true} to add the fields of the condition's kind, in the shape a create or
    *             update takes them.
    */
   private ConditionView conditionView(ScheduleCondition condition, boolean full) {
      String summary = condition == null ? "" : summarizer.apply(condition);

      if(condition instanceof CompletionCondition completion) {
         String waitsOn = completion.getTaskName();

         if(waitsOn == null || waitsOn.isEmpty()) {
            return new ConditionView("chained", summary, null, null, null);
         }

         ChainRef ref = WizScheduleConditions.chainRef(waitsOn);
         return ref.system() ? new ConditionView("chained", summary, ref.name(), null, true) :
            new ConditionView("chained", summary, ref.name(), ref.owner(), null);
      }

      String type = conditionType(condition);

      if(!full || !(condition instanceof TimeCondition time)) {
         return new ConditionView(type, summary, null, null, null);
      }

      return timeView(type, summary, time);
   }

   /**
    * The fields of a time condition, named as a request names them. Days of the week are 1
    * (Sunday) to 7 and months 1 to 12; a start time is {@code time}, or {@code timeRange} when the
    * condition runs in a named range (its balanced start time is the server's to move).
    */
   private static ConditionView timeView(String type, String summary, TimeCondition t) {
      String time = null;
      String timeRange = null;
      String runAt = null;
      Integer interval = null;
      Boolean weekdayOnly = null;
      List<Integer> weekdays = null;
      Integer dayOfMonth = null;
      Integer weekOfMonth = null;
      Integer dayOfWeek = null;
      List<Integer> months = null;
      String startTime = null;
      String endTime = null;
      Double everyHours = null;
      String clock = String.format("%02d:%02d", t.getHour(), t.getMinute());

      switch(t.getType()) {
      case TimeCondition.AT -> {
         ZoneId zone = t.getTimeZone().toZoneId();
         runAt = t.getDate() == null ? null :
            java.time.LocalDateTime.ofInstant(t.getDate().toInstant(), zone).toString();
      }
      case TimeCondition.EVERY_DAY -> {
         interval = t.getInterval() > 0 ? t.getInterval() : null;
         weekdayOnly = t.isWeekdayOnly();
      }
      case TimeCondition.EVERY_WEEK -> {
         interval = t.getInterval() > 0 ? t.getInterval() : null;
         weekdays = ints(t.getDaysOfWeek(), 0);
      }
      case TimeCondition.EVERY_MONTH -> {
         if(t.getWeekOfMonth() > 0) {
            weekOfMonth = t.getWeekOfMonth();
            dayOfWeek = t.getDayOfWeek();
         }
         else {
            dayOfMonth = t.getDayOfMonth();
         }

         months = ints(t.getMonthsOfYear(), 1);
      }
      case TimeCondition.EVERY_HOUR -> {
         startTime = clock;
         endTime = t.getHourEnd() < 0 || t.getMinuteEnd() < 0 ? null :
            String.format("%02d:%02d", t.getHourEnd(), t.getMinuteEnd());
         // the stored float widened to a double would read 1.1 as 1.100000023841858
         everyHours = t.getHourlyInterval() > 0 ?
            Double.valueOf(Float.toString(t.getHourlyInterval())) : null;
         weekdays = ints(t.getDaysOfWeek(), 0);
      }
      default -> {
         return new ConditionView(type, summary, null, null, null);
      }
      }

      if(t.getType() != TimeCondition.AT && t.getType() != TimeCondition.EVERY_HOUR) {
         if(t.getTimeRange() != null) {
            timeRange = t.getTimeRange().getName();
         }
         else {
            time = clock;
         }
      }

      return new ConditionView(type, summary, null, null, null, runAt, time, timeRange, interval,
                               weekdayOnly, weekdays, dayOfMonth, weekOfMonth, dayOfWeek, months,
                               startTime, endTime, everyHours,
                               t.getTimeRange() == null ? t.getTimeZone().getID() : null);
   }

   /** The values of a stored int array as a list, each moved up by {@code shift}. */
   private static List<Integer> ints(int[] values, int shift) {
      List<Integer> list = new ArrayList<>();

      if(values != null) {
         for(int value : values) {
            list.add(value + shift);
         }
      }

      return list;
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

   /**
    * @param full {@code true} adds, for a dashboard action, the fields a write of the action
    *             takes (the bookmarks, the creation parameters and the email).
    */
   private ActionView actionView(ScheduleAction action, boolean full, Principal real) {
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
      String summary = action == null ? "" : action.toString();

      if(full && action instanceof ViewsheetAction dashboard && path != null &&
         scheduleTaskService.getActionModel(action, real) instanceof GeneralActionModel model)
      {
         // the Schedule page shows the Save to Disk and the Notification of Task Status sections
         // only to a user who has the option: for anyone else a read leaves out the server
         // folder, the FTP host and login, the secret id and the recipients of a task shared
         // with them (an update that leaves a section out keeps the stored one)
         ScheduleTaskService.ActionFeatures features;

         try {
            features = scheduleTaskService.getActionFeatures(real);
         }
         catch(inetsoft.sree.security.SecurityException e) {
            // when the options of this user cannot be read, the two sections are not shown
            features = new ScheduleTaskService.ActionFeatures(false, false, false, false);
         }

         // a saved file is named by its server location, which needs the locations
         List<ServerLocation> locations = delivers.contains("saveToDisk") && features.saveToDisk() ?
            scheduleTaskService.getServerLocations(real) : List.of();
         ActionSpec spec = WizScheduleActions.specOf(model, dashboard, path, scope, locations);
         return new ActionView(type, path, scope, delivers, summary, spec.bookmarks(),
                               spec.parameters(), spec.email(),
                               features.saveToDisk() ? spec.saveToDisk() : null,
                               features.notificationEmail() ? spec.notification() : null,
                               spec.alert());
      }

      return new ActionView(type, path, scope, delivers, summary);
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
            executeAsType(task.getIdentity().getType()),
            task.getIdentity().getIdentityID().getName());
      }

      return new OptionsView(day(task.getStartDate(), zone), day(task.getEndDate(), zone),
                             task.isDeleteIfNoMoreRun(), task.getTimeZone(), executeAs,
                             task.getLocale());
   }

   /**
    * The kind of identity a task runs as. Anything but a user or a group (a role) is reported as
    * what it is, so a read is never taken for a user; a request cannot name those kinds.
    */
   private static String executeAsType(int type) {
      return switch(type) {
         case Identity.USER -> "user";
         case Identity.GROUP -> "group";
         case Identity.ROLE -> "role";
         case Identity.ORGANIZATION -> "organization";
         default -> "unknown";
      };
   }

   private static String day(Date date, ZoneId zone) {
      return date == null ? null : date.toInstant().atZone(zone).toLocalDate().toString();
   }

   private final ScheduleService scheduleService;
   private final ScheduleTaskService scheduleTaskService;
   private final WizDashboardAccess access;
   private final Function<ScheduleCondition, String> summarizer;
}
