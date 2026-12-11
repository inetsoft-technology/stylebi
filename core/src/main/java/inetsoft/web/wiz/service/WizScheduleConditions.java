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

import inetsoft.sree.schedule.CompletionCondition;
import inetsoft.sree.schedule.ScheduleCondition;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.ScheduleTaskMetaData;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.TimeRange;
import inetsoft.sree.security.IdentityID;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.CompletionConditionModel;
import inetsoft.web.admin.schedule.model.ScheduleConditionModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeConditionModel;
import inetsoft.web.viewsheet.model.dialog.schedule.TimeRangeModel;
import inetsoft.web.wiz.service.WizScheduleService.ConditionSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * Turns the {@code conditions} of a schedule task request into the conditions the Schedule page's
 * Condition tab stores (hourly, run-once, daily, weekly, monthly by day or by the nth weekday,
 * with a start time or a named time range, and chained to another task), through the same editor
 * models and {@link ScheduleService#setTaskCondition} the page saves with.
 *
 * <p>Every rule the tab enforces in the browser is enforced here, and a refusal names the field
 * ({@code conditions[1].endTime}). What the page hides from a user is refused instead of being
 * dropped: the start time option for a time of day, a run-once or hourly schedule, the time range
 * option and the per-range right for a named time range, and the Run After list for a chained
 * task. All of it is checked on the real user, never on the wiz principal that every check
 * approves.</p>
 */
@Component
public class WizScheduleConditions {
   @Autowired
   public WizScheduleConditions(ScheduleService scheduleService,
                                ScheduleTaskService scheduleTaskService)
   {
      this.scheduleService = scheduleService;
      this.scheduleTaskService = scheduleTaskService;
   }

   /**
    * Builds the editor models of the requested conditions, which replace the task's whole
    * condition list in the Schedule tab's own save. Each spec becomes the editor model the page
    * builds, goes through {@link ScheduleService#setTaskCondition} on a scratch task (the
    * portal's own conversion, range validation and dependency-cycle check) and comes back as the
    * model of the condition it made, so the save sees exactly what the page would send.
    *
    * @param taskId the id of the task the conditions are for, a new task's id on create.
    * @param stored the stored task the new one replaces, or null on create; a condition at a
    *               position the stored task has is paired with the stored one, so a task that
    *               keeps its time range keeps its balanced start time.
    * @param specs  the requested conditions.
    */
   Built build(String taskId, List<ConditionSpec> specs, ScheduleTask stored, Principal user)
      throws Exception
   {
      if(specs == null || specs.isEmpty()) {
         throw new IllegalArgumentException(
            "'conditions' needs at least one condition; to keep the task's schedule, leave " +
            "'conditions' out.");
      }

      Principal real = WizDashboardAccess.realUser(user);
      IdentityID caller = WizDashboardAccess.caller(user);
      Catalog catalog = Catalog.getCatalog(real);
      Rights rights = new Rights(scheduleTaskService.isStartTimeEnabled(real),
                                 scheduleTaskService.isTimeRangeEnabled(real));
      List<ScheduleConditionModel> asModels = new ArrayList<>();

      for(int i = 0; i < specs.size(); i++) {
         asModels.add(toModel(i, specs.get(i), rights, real, caller, catalog, taskId));
      }

      ScheduleTask scratch = new ScheduleTask();
      List<ScheduleConditionModel> models = new ArrayList<>();

      for(int i = 0; i < asModels.size(); i++) {
         ScheduleCondition replaced = stored != null && i < stored.getConditionCount() ?
            stored.getCondition(i) : null;

         try {
            scheduleService.setTaskCondition(taskId, -1, asModels.get(i), catalog, scratch,
                                             replaced);
         }
         catch(MessageException e) {
            throw new IllegalArgumentException(field(i, "") + ": " + e.getMessage(), e);
         }

         ScheduleConditionModel model = scheduleTaskService.getConditionModel(
            scratch.getCondition(i), real);
         models.add(stored != null && i < stored.getConditionCount() ?
                       ScheduleTaskService.withOriginalIndex(model, i) : model);
      }

      return new Built(models, fingerprints(scratch));
   }

   /**
    * The conditions of a request as editor models, and what identifies each condition as asked.
    */
   record Built(List<ScheduleConditionModel> models, List<String> asked) {
   }

   private ScheduleConditionModel toModel(int i, ConditionSpec spec, Rights rights,
                                          Principal real, IdentityID caller, Catalog catalog,
                                          String taskId)
      throws Exception
   {
      if(spec == null) {
         throw new IllegalArgumentException(field(i, "") + " is empty; give its 'type'.");
      }

      String type = spec.type() == null ? "" : spec.type().trim().toLowerCase(Locale.ROOT);

      if(!APPLIES.containsKey(type)) {
         throw new IllegalArgumentException(
            field(i, "type") + " must be one of " + String.join(", ", APPLIES.keySet()) +
            " (got \"" + (spec.type() == null ? "" : spec.type()) + "\").");
      }

      requireApplicable(i, type, spec);

      return switch(type) {
      case "once" -> once(i, spec, rights);
      case "daily" -> daily(i, spec, rights, real, catalog);
      case "weekly" -> weekly(i, spec, rights, real, catalog);
      case "monthly" -> monthly(i, spec, rights, real, catalog);
      case "hourly" -> hourly(i, spec, rights);
      default -> chained(i, spec, real, caller, taskId);
      };
   }

   private ScheduleConditionModel once(int i, ConditionSpec spec, Rights rights) {
      if(!rights.startTime()) {
         throw new IllegalArgumentException(
            field(i, "type") + " \"once\" needs the start time schedule option of the Schedule " +
            "page, which you do not have; use a daily, weekly or monthly schedule.");
      }

      if(blank(spec.runAt())) {
         throw new IllegalArgumentException(
            field(i, "runAt") + " is required for a once schedule: local date and time as " +
            "yyyy-MM-ddTHH:mm, e.g. \"2026-12-01T08:30\".");
      }

      TimeZone zone = zone(i, spec);
      LocalDateTime local;

      try {
         String text = spec.runAt().trim();
         local = text.length() <= 10 ? LocalDate.parse(text).atStartOfDay() :
            LocalDateTime.parse(text);
      }
      catch(RuntimeException e) {
         throw new IllegalArgumentException(
            field(i, "runAt") + " must be yyyy-MM-ddTHH:mm, e.g. \"2026-12-01T08:30\"; got \"" +
            spec.runAt() + "\".", e);
      }

      Date date = Date.from(local.atZone(zone == null ? ZoneId.systemDefault() : zone.toZoneId())
                               .toInstant());
      TimeConditionModel.Builder builder = base(TimeCondition.AT, zone);
      return builder.date(date.getTime()).build();
   }

   private ScheduleConditionModel daily(int i, ConditionSpec spec, Rights rights, Principal real,
                                        Catalog catalog)
   {
      Start start = start(i, spec, rights, real, catalog);
      TimeConditionModel.Builder builder = base(TimeCondition.EVERY_DAY, zone(i, spec));
      start.apply(builder);
      return builder
         .interval(interval(i, "interval", spec.interval()))
         .weekdayOnly(Boolean.TRUE.equals(spec.weekdayOnly()))
         .build();
   }

   private ScheduleConditionModel weekly(int i, ConditionSpec spec, Rights rights, Principal real,
                                         Catalog catalog)
   {
      Start start = start(i, spec, rights, real, catalog);
      int[] days = days(i, spec.weekdays());
      TimeConditionModel.Builder builder = base(TimeCondition.EVERY_WEEK, zone(i, spec));
      start.apply(builder);
      return builder
         .interval(interval(i, "interval", spec.interval()))
         .daysOfWeek(days)
         .build();
   }

   private ScheduleConditionModel monthly(int i, ConditionSpec spec, Rights rights, Principal real,
                                          Catalog catalog)
   {
      Start start = start(i, spec, rights, real, catalog);
      boolean byDay = spec.dayOfMonth() != null;
      boolean byWeek = spec.weekOfMonth() != null || spec.dayOfWeek() != null;
      TimeConditionModel.Builder builder = base(TimeCondition.EVERY_MONTH, zone(i, spec));
      start.apply(builder);

      if(byDay && byWeek) {
         throw new IllegalArgumentException(
            field(i, "dayOfMonth") + " and " + field(i, "weekOfMonth") + "/" +
            field(i, "dayOfWeek") + " are both given; a monthly schedule runs on a day of the " +
            "month or on the nth weekday of it, not both.");
      }

      if(byDay) {
         int day = spec.dayOfMonth();

         if(!WizScheduleService.isOfferedDayOfMonth(day)) {
            throw new IllegalArgumentException(
               field(i, "dayOfMonth") + " " + day + " is not a day the Schedule page offers; " +
               "use 1-29, -1 (last day) or -2 (day before last).");
         }

         builder.dayOfMonth(day).monthlyDaySelected(true);
      }
      else if(byWeek) {
         if(spec.weekOfMonth() == null || spec.dayOfWeek() == null) {
            throw new IllegalArgumentException(
               field(i, spec.weekOfMonth() == null ? "weekOfMonth" : "dayOfWeek") + " is " +
               "missing: the nth weekday of the month needs both 'weekOfMonth' (1-5) and " +
               "'dayOfWeek' (1 Sunday to 7 Saturday).");
         }

         int week = spec.weekOfMonth();
         int day = spec.dayOfWeek();

         if(week < 1 || week > 5) {
            throw new IllegalArgumentException(
               field(i, "weekOfMonth") + " must be 1 (first) to 5 (fifth); got " + week + ".");
         }

         if(day < 1 || day > 7) {
            throw new IllegalArgumentException(
               field(i, "dayOfWeek") + " must be 1 (Sunday) to 7 (Saturday); got " + day + ".");
         }

         builder.weekOfMonth(week).dayOfWeek(day).monthlyDaySelected(false);
      }
      else {
         throw new IllegalArgumentException(
            field(i, "dayOfMonth") + " is required for a monthly schedule: 1-29, -1 (last day) " +
            "or -2 (day before last); or give 'weekOfMonth' and 'dayOfWeek' for the nth weekday " +
            "of the month.");
      }

      return builder.monthsOfYear(months(i, spec.months())).build();
   }

   private ScheduleConditionModel hourly(int i, ConditionSpec spec, Rights rights) {
      if(!rights.startTime()) {
         throw new IllegalArgumentException(
            field(i, "type") + " \"hourly\" needs the start time schedule option of the " +
            "Schedule page, which you do not have; use a daily, weekly or monthly schedule.");
      }

      LocalTime start = clock(i, "startTime", spec.startTime());
      LocalTime end = clock(i, "endTime", spec.endTime());

      if(!start.isBefore(end)) {
         throw new IllegalArgumentException(
            field(i, "endTime") + " must be after " + field(i, "startTime") + " (" +
            spec.startTime().trim() + " to " + spec.endTime().trim() + " is not a day's " +
            "window).");
      }

      Double every = spec.everyHours();

      if(every == null || every.isNaN() || every.isInfinite() || every <= 0 ||
         every > Integer.MAX_VALUE)
      {
         throw new IllegalArgumentException(
            field(i, "everyHours") + " is required and must be more than 0 (hours between " +
            "runs); got " + (every == null ? "nothing" : every) + ".");
      }

      return base(TimeCondition.EVERY_HOUR, zone(i, spec))
         .hour(start.getHour()).minute(start.getMinute()).second(0)
         .hourEnd(end.getHour()).minuteEnd(end.getMinute()).secondEnd(0)
         .hourlyInterval(every.floatValue())
         .daysOfWeek(days(i, spec.weekdays()))
         .build();
   }

   private ScheduleConditionModel chained(int i, ConditionSpec spec, Principal real,
                                          IdentityID caller, String taskId)
   {
      if(blank(spec.after())) {
         throw new IllegalArgumentException(
            field(i, "after") + " is required for a chained condition: the name of the task " +
            "this one runs after (get_dashboard_schedule_options lists them as 'chainableTasks').");
      }

      String wanted = spec.after().trim();
      boolean ownerGiven = !blank(spec.afterOwner());
      String wantedOwner = ownerGiven ? spec.afterOwner().trim() : caller.getName();
      List<String> offered = new ArrayList<>();
      String match = null;

      for(NameLabelTuple tuple : scheduleService.getScheduleTaskNamesModel(real).allTasks()) {
         ChainRef ref = chainRef(tuple.name());
         offered.add(ref.system() || ref.owner() == null || ref.owner().equals(caller.getName()) ?
                        ref.name() : ref.name() + " (" + ref.owner() + ")");

         boolean same = ref.name().equals(wanted) && (ref.system() ? !ownerGiven :
            wantedOwner.equals(ref.owner()));

         if(same && match == null) {
            match = tuple.name();
         }
      }

      if(match == null) {
         throw new IllegalArgumentException(
            field(i, "after") + " \"" + wanted + "\"" + (ownerGiven ?
               " of " + wantedOwner : "") + " is not a task you can run this one after; the " +
            "Run After list offers: " + (offered.isEmpty() ? "no task" :
               String.join(", ", offered)) + ".");
      }

      if(match.equals(taskId)) {
         throw new IllegalArgumentException(
            field(i, "after") + " \"" + wanted + "\" is this task itself; a task cannot run " +
            "after itself.");
      }

      return CompletionConditionModel.builder().conditionType("CompletionCondition")
         .taskName(match).build();
   }

   /** The time of day of a daily, weekly or monthly condition: a start time or a time range. */
   private Start start(int i, ConditionSpec spec, Rights rights, Principal real, Catalog catalog) {
      boolean hasTime = !blank(spec.time());
      boolean hasRange = !blank(spec.timeRange());

      if(hasTime && hasRange) {
         throw new IllegalArgumentException(
            field(i, "time") + " and " + field(i, "timeRange") + " are both given; a schedule " +
            "starts at a time of day or in a time range, not both.");
      }

      if(hasTime) {
         if(!rights.startTime()) {
            throw new IllegalArgumentException(
               field(i, "time") + " needs the start time schedule option of the Schedule " +
               "page, which you do not have" + (rights.timeRange() ?
                  "; give 'timeRange' instead." : "; leave it out (the page then starts the " +
                  "task at 01:30)."));
         }

         LocalTime time = clock(i, "time", spec.time());
         return new Start(time.getHour(), time.getMinute(), null);
      }

      if(hasRange) {
         if(!rights.timeRange()) {
            throw new IllegalArgumentException(
               field(i, "timeRange") + " needs the time range schedule option of the Schedule " +
               "page, which you do not have" + (rights.startTime() ?
                  "; give 'time' instead." : "."));
         }

         if(!blank(spec.timeZone())) {
            throw new IllegalArgumentException(
               field(i, "timeZone") + " does not apply with 'timeRange': the Schedule page runs " +
               "a time range in the server's time zone.");
         }

         List<TimeRange> allowed = scheduleTaskService.getAllowedTimeRanges(real);
         String wanted = spec.timeRange().trim();

         for(TimeRange range : allowed) {
            if(range.getName().equalsIgnoreCase(wanted)) {
               return new Start(range.getStartTime().getHour(), range.getStartTime().getMinute(),
                                TimeRangeModel.builder().from(range, catalog).build());
            }
         }

         throw new IllegalArgumentException(
            field(i, "timeRange") + " \"" + wanted + "\" is not a time range you may use; " +
            "available: " + (allowed.isEmpty() ? "none" : String.join(", ", allowed.stream()
               .map(TimeRange::getName).toList())) + ".");
      }

      if(!rights.startTime() && !rights.timeRange()) {
         // the page gives such a user its own default and offers no way to change it
         return new Start(1, 30, null);
      }

      throw new IllegalArgumentException(
         field(i, "") + " needs " + (rights.startTime() ? "'time' (HH:mm)" : "") +
         (rights.startTime() && rights.timeRange() ? " or " : "") +
         (rights.timeRange() ? "'timeRange' (a named time range)" : "") + ".");
   }

   private static TimeConditionModel.Builder base(int type, TimeZone zone) {
      TimeConditionModel.Builder builder = TimeConditionModel.builder();
      builder.conditionType("TimeCondition");
      builder.type(type);

      if(zone != null) {
         builder.timeZone(zone.getID());
      }

      return builder;
   }

   private static TimeZone zone(int i, ConditionSpec spec) {
      if(blank(spec.timeZone())) {
         return null;
      }

      try {
         return WizScheduleService.resolveZone(spec.timeZone());
      }
      catch(IllegalArgumentException e) {
         throw new IllegalArgumentException(
            field(i, "timeZone") + " \"" + spec.timeZone() + "\" is not a recognized time zone " +
            "id (use an IANA id such as \"America/New_York\").", e);
      }
   }

   private static LocalTime clock(int i, String name, String text) {
      if(blank(text)) {
         throw new IllegalArgumentException(
            field(i, name) + " is required: the time of day as HH:mm (24 hour), e.g. \"08:30\".");
      }

      try {
         return LocalTime.parse(text.trim());
      }
      catch(RuntimeException e) {
         throw new IllegalArgumentException(
            field(i, name) + " must be HH:mm (24 hour), e.g. \"08:30\"; got \"" + text + "\".", e);
      }
   }

   /** Every N days or weeks: a whole number from 1, as the Schedule page's field accepts. */
   private static int interval(int i, String name, Integer value) {
      if(value == null) {
         return 1;
      }

      if(value < 1) {
         throw new IllegalArgumentException(
            field(i, name) + " must be 1 or more (got " + value + ").");
      }

      return value;
   }

   /** The days of the week of a weekly or hourly condition: 1 (Sunday) to 7, at least one. */
   private static int[] days(int i, List<Integer> days) {
      if(days == null || days.isEmpty()) {
         throw new IllegalArgumentException(
            field(i, "weekdays") + " is required: day numbers 1 (Sunday) to 7 (Saturday), at " +
            "least one.");
      }

      TreeSet<Integer> sorted = new TreeSet<>();

      for(Integer day : days) {
         if(day == null || day < 1 || day > 7) {
            throw new IllegalArgumentException(
               field(i, "weekdays") + " entries must be 1 (Sunday) to 7 (Saturday); got " + day +
               ".");
         }

         sorted.add(day);
      }

      return sorted.stream().mapToInt(Integer::intValue).toArray();
   }

   /** The months of a monthly condition as the stored 0-11, every month when none is given. */
   private static int[] months(int i, List<Integer> months) {
      if(months == null) {
         return IntStream.range(0, 12).toArray();
      }

      if(months.isEmpty()) {
         throw new IllegalArgumentException(
            field(i, "months") + " must name at least one month (1-12); leave it out for every " +
            "month.");
      }

      TreeSet<Integer> sorted = new TreeSet<>();

      for(Integer month : months) {
         if(month == null || month < 1 || month > 12) {
            throw new IllegalArgumentException(
               field(i, "months") + " entries must be 1 (January) to 12 (December); got " +
               month + ".");
         }

         sorted.add(month - 1);
      }

      return sorted.stream().mapToInt(Integer::intValue).toArray();
   }

   /** Refuses a field the kind of condition does not use, instead of dropping it. */
   private static void requireApplicable(int i, String type, ConditionSpec spec) {
      Map<String, Boolean> given = new LinkedHashMap<>();
      given.put("runAt", !blank(spec.runAt()));
      given.put("time", !blank(spec.time()));
      given.put("timeRange", !blank(spec.timeRange()));
      given.put("interval", spec.interval() != null);
      // false is what "not weekday only" already is on every other kind of condition
      given.put("weekdayOnly", spec.weekdayOnly() != null &&
         !(Boolean.FALSE.equals(spec.weekdayOnly()) && !"daily".equals(type)));
      given.put("weekdays", spec.weekdays() != null);
      given.put("dayOfMonth", spec.dayOfMonth() != null);
      given.put("weekOfMonth", spec.weekOfMonth() != null);
      given.put("dayOfWeek", spec.dayOfWeek() != null);
      given.put("months", spec.months() != null);
      given.put("startTime", !blank(spec.startTime()));
      given.put("endTime", !blank(spec.endTime()));
      given.put("everyHours", spec.everyHours() != null);
      given.put("after", !blank(spec.after()));
      given.put("afterOwner", !blank(spec.afterOwner()));
      given.put("timeZone", !blank(spec.timeZone()));
      List<String> allowed = APPLIES.get(type);

      for(Map.Entry<String, Boolean> entry : given.entrySet()) {
         if(entry.getValue() && !allowed.contains(entry.getKey())) {
            throw new IllegalArgumentException(
               field(i, entry.getKey()) + " does not apply to a " + type + " condition; a " +
               type + " condition uses " + String.join(", ", allowed) + ".");
         }
      }
   }

   /** The task a chained condition waits on, from the id the Run After list carries. */
   static ChainRef chainRef(String taskId) {
      // a system task (a data cycle, a backup) has no owner; its listed name is the id
      if(ScheduleManager.isInternalTask(taskId) || taskId.indexOf(':') < 0) {
         return new ChainRef(taskId, null, true);
      }

      ScheduleTaskMetaData meta = ScheduleManager.getTaskMetaData(taskId);

      if(meta == null || meta.getTaskOwnerId() == null) {
         return new ChainRef(taskId, null, true);
      }

      IdentityID owner = IdentityID.getIdentityIDFromKey(meta.getTaskOwnerId());
      return new ChainRef(meta.getTaskName(),
                          owner == null ? meta.getTaskOwnerId() : owner.getName(), false);
   }

   /** A task as the Run After list names it; {@code owner} is null for a system task. */
   record ChainRef(String name, String owner, boolean system) {
   }

   /** What identifies each condition of a task, in order, for {@link #requireUnchanged}. */
   static List<String> fingerprints(ScheduleTask task) {
      List<String> list = new ArrayList<>();

      for(int i = 0; i < task.getConditionCount(); i++) {
         list.add(fingerprint(task.getCondition(i)));
      }

      return list;
   }

   /**
    * Refuses a save whose rules (the page keeps the time of day of a schedule for a user without
    * the start time option, and drops a run-once or hourly schedule) would store a time of day
    * other than the one the short schedule fields asked for. Only the kind and the time of day
    * are compared: they are all the rules touch.
    *
    * @param asked    {@link #timeKey} of the condition the short fields describe, taken before it
    *                 went into the save.
    * @param task     the task the Schedule tab's save would store.
    * @param position where that condition sits in the task.
    */
   static void requireScheduleUnchanged(String asked, ScheduleTask task, int position) {
      boolean dropped = position < 0 || position >= task.getConditionCount();

      if(dropped || !asked.equals(timeKey(task.getCondition(position)))) {
         throw new IllegalArgumentException(
            "the schedule would " + (dropped ? "be dropped" : "be changed") +
            " when saved: the Schedule page keeps the time of day of a schedule for a user " +
            "without the start time schedule option (it stays at 01:30), and a run-once or " +
            "hourly schedule needs the start time option.");
      }
   }

   /** The kind and the time of day of a condition, which the save's rules can change. */
   static String timeKey(ScheduleCondition condition) {
      if(condition instanceof TimeCondition t) {
         return t.getType() + "|" + t.getHour() + "|" + t.getMinute() + "|" + t.getSecond() + "|" +
            (t.getTimeRange() == null ? "" : t.getTimeRange().getName());
      }

      return String.valueOf(condition);
   }

   private static String fingerprint(ScheduleCondition condition) {
      if(condition instanceof TimeCondition t) {
         TimeRange range = t.getTimeRange();
         // the start time inside a time range is the balancer's to place after the save, so the
         // portal accepts whatever the sanitizer leaves there
         boolean ranged = range != null;
         return String.join("|", "T", String.valueOf(t.getType()),
                            String.valueOf(t.getDate() == null ? null : t.getDate().getTime()),
                            ranged ? "" : String.valueOf(t.getHour()),
                            ranged ? "" : String.valueOf(t.getMinute()),
                            ranged ? "" : String.valueOf(t.getSecond()),
                            String.valueOf(t.getHourEnd()),
                            String.valueOf(t.getMinuteEnd()), String.valueOf(t.getSecondEnd()),
                            String.valueOf(t.getDayOfMonth()), String.valueOf(t.getDayOfWeek()),
                            String.valueOf(t.getWeekOfMonth()),
                            Arrays.toString(t.getDaysOfWeek()),
                            Arrays.toString(t.getMonthsOfYear()), String.valueOf(t.getInterval()),
                            String.valueOf(t.getHourlyInterval()),
                            String.valueOf(t.isWeekdayOnly()), t.getTimeZone().getID(),
                            range == null ? "" : range.getName());
      }

      return condition instanceof CompletionCondition c ? "C|" + c.getTaskName() :
         String.valueOf(condition);
   }

   /**
    * Refuses a task whose conditions the save's own rules would change for this user: the page
    * keeps the time of day and the time range of a schedule for a user without the start time and
    * time range options, and the caller must hear that instead of getting a different schedule.
    *
    * @param asked {@link #fingerprints} of the conditions as the request built them.
    * @param task  the task the Schedule tab's save would store.
    */
   static void requireUnchanged(List<String> asked, ScheduleTask task) {
      List<String> now = fingerprints(task);

      for(int i = 0; i < asked.size(); i++) {
         if(i >= now.size() || !asked.get(i).equals(now.get(i))) {
            throw new IllegalArgumentException(
               field(i, "") + " would " + (now.size() < asked.size() ? "be dropped" : "be changed") +
               " when saved: the Schedule page keeps the time of day and the time range of a " +
               "schedule for a user without the start time or time range schedule options, " +
               "and a run-once or hourly schedule needs the start time option.");
         }
      }
   }

   private static String field(int i, String name) {
      return "conditions[" + i + "]" + (name.isEmpty() ? "" : "." + name);
   }

   private static boolean blank(String text) {
      return text == null || text.isBlank();
   }

   /** The schedule options of the user that decide what a condition may carry. */
   private record Rights(boolean startTime, boolean timeRange) {
   }

   /** The time of day of a condition: the hour and minute, and the time range when it has one. */
   private record Start(int hour, int minute, TimeRangeModel range) {
      void apply(TimeConditionModel.Builder builder) {
         builder.hour(hour).minute(minute).second(0);

         if(range != null) {
            builder.timeRange(range);
         }
      }
   }

   /** The kinds of condition, each with the fields it uses, in the order a message lists them. */
   private static final Map<String, List<String>> APPLIES = new LinkedHashMap<>();

   static {
      APPLIES.put("once", List.of("runAt", "timeZone"));
      APPLIES.put("daily", List.of("time", "timeRange", "interval", "weekdayOnly", "timeZone"));
      APPLIES.put("weekly", List.of("time", "timeRange", "interval", "weekdays", "timeZone"));
      APPLIES.put("monthly", List.of("time", "timeRange", "dayOfMonth", "weekOfMonth", "dayOfWeek",
                                     "months", "timeZone"));
      APPLIES.put("hourly", List.of("startTime", "endTime", "everyHours", "weekdays", "timeZone"));
      APPLIES.put("chained", List.of("after", "afterOwner"));
   }

   private final ScheduleService scheduleService;
   private final ScheduleTaskService scheduleTaskService;
}
