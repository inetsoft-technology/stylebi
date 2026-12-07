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

import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.uql.util.Identity;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.ScheduleTaskService.ExecuteAsChoices;
import inetsoft.web.admin.schedule.ScheduleTaskService.LocaleOption;
import inetsoft.web.admin.schedule.model.TaskOptionsPaneModel;
import inetsoft.web.wiz.service.WizScheduleService.OptionsSpec;
import inetsoft.web.wiz.service.WizScheduleService.TaskRequest;

import java.security.Principal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TimeZone;

/**
 * Turns the {@code options} of a schedule task request into the Options tab model the Schedule
 * tab's own save applies: Start From and Stop On, delete if not scheduled to run again, the
 * task's time zone, Execute As and the locale.
 *
 * <p>Only the keys the request carries change; the others keep what the task has. A key that is
 * present and null clears the option. What the tab's save would silently change is refused
 * instead, naming the key ({@code options.executeAs}): the save keeps the task's own Execute As
 * when it cannot resolve the one asked for, and ignores a locale it does not know. The checks
 * the tab makes on assigning an Execute As identity are the save's own and run on the real
 * user.</p>
 */
final class WizScheduleTaskOptions {
   private WizScheduleTaskOptions() {
   }

   /** The keys of {@code options}. */
   static final List<String> KEYS = List.of(
      "startFrom", "stopOn", "deleteIfNotScheduled", "timeZone", "executeAs", "locale", "enabled",
      "description");

   /**
    * The request with {@code enabled} and {@code description} taken from {@code options} when the
    * top-level field is not given. Both ways to say one thing must agree.
    */
   static TaskRequest withAliases(TaskRequest request) {
      OptionsSpec spec = request.options();

      if(spec == null || !spec.values().containsKey("enabled") &&
         !spec.values().containsKey("description"))
      {
         return request;
      }

      Boolean enabled = request.enabled();
      String description = request.description();

      if(spec.values().containsKey("enabled")) {
         Boolean inside = bool(spec, "enabled");

         if(enabled != null && !enabled.equals(inside)) {
            throw new IllegalArgumentException(
               "'enabled' and 'options.enabled' disagree; give one of them.");
         }

         enabled = inside;
      }

      if(spec.values().containsKey("description")) {
         Object value = spec.values().get("description");

         // a null would read as "not given" and silently clear nothing; an empty text clears it
         if(!(value instanceof String)) {
            throw new IllegalArgumentException(
               "'options.description' must be text; use an empty text to clear the description.");
         }

         String inside = (String) value;

         if(description != null && !description.equals(inside)) {
            throw new IllegalArgumentException(
               "'description' and 'options.description' disagree; give one of them.");
         }

         description = inside;
      }

      return request.with(description, enabled);
   }

   /**
    * The Options tab model with the requested options applied to {@code base} (the stored
    * task's options, or the defaults of a new task).
    *
    * @param stored the stored task, null on create.
    */
   static Applied apply(OptionsSpec spec, TaskOptionsPaneModel base, ScheduleTask stored,
                        ScheduleTaskService tasks, Principal real)
   {
      if(spec == null) {
         return new Applied(base, List.of(), null, null, null, false, null, false, null, false,
                            false, null, 0);
      }

      for(String key : spec.values().keySet()) {
         if(!KEYS.contains(key) && !"deleteIfNotScheduledToRun".equals(key)) {
            throw new IllegalArgumentException(
               "'options' has an unknown field \"" + key + "\"; valid fields: startFrom, stopOn, " +
               "deleteIfNotScheduled, timeZone, executeAs, locale, enabled, description.");
         }
      }

      Map<String, Object> values = spec.values();
      TaskOptionsPaneModel.Builder model = TaskOptionsPaneModel.builder().from(base);
      List<String> given = new ArrayList<>();

      // the task's zone first: the dates are read in it
      boolean zoneGiven = values.containsKey("timeZone");
      String zoneId = base.timeZone();

      if(zoneGiven) {
         zoneId = zone(values.get("timeZone"));
         model.timeZone(zoneId);
         given.add("timeZone");
      }

      ZoneId zone = zoneId == null || zoneId.isBlank() ? ZoneId.systemDefault() :
         TimeZone.getTimeZone(zoneId).toZoneId();

      boolean startGiven = values.containsKey("startFrom");
      long start = base.startFrom();

      if(startGiven) {
         start = date("startFrom", values.get("startFrom"), zone, base.startFrom());
         model.startFrom(start);
         given.add("startFrom");
      }

      boolean stopGiven = values.containsKey("stopOn");
      long stop = base.stopOn();

      if(stopGiven) {
         stop = date("stopOn", values.get("stopOn"), zone, base.stopOn());
         model.stopOn(stop);
         given.add("stopOn");
      }

      if((startGiven || stopGiven) && start > 0 && stop > 0 && stop <= start) {
         throw new IllegalArgumentException(
            "'options." + (stopGiven ? "stopOn" : "startFrom") + "' is not valid: the Stop On " +
            "date has to be after the Start From date (startFrom " + day(start, zone) +
            ", stopOn " + day(stop, zone) + ").");
      }

      boolean deleteGiven = values.containsKey("deleteIfNotScheduled") ||
         values.containsKey("deleteIfNotScheduledToRun");
      boolean delete = base.deleteIfNotScheduledToRun();

      if(deleteGiven) {
         String key = values.containsKey("deleteIfNotScheduled") ? "deleteIfNotScheduled" :
            "deleteIfNotScheduledToRun";
         delete = bool(spec, key);
         model.deleteIfNotScheduledToRun(delete);
         given.add("deleteIfNotScheduled");
      }

      boolean localeGiven = values.containsKey("locale");
      String localeCode = null;

      if(localeGiven) {
         LocaleOption option = locale(values.get("locale"), tasks);
         localeCode = option == null ? null : option.code();
         model.locale(option == null ? null : option.label());
         given.add("locale");
      }

      boolean executeAsGiven = values.containsKey("executeAs");
      boolean executeAsClear = false;
      String executeAsName = null;
      int executeAsType = 0;

      if(executeAsGiven) {
         Object value = values.get("executeAs");
         given.add("executeAs");

         if(value == null) {
            executeAsClear = true;
            model.idName(null);
         }
         else {
            Map<?, ?> map = executeAsMap(value);
            executeAsName = executeAsName(map);
            executeAsType = executeAsType(map);
            model.idName(executeAsName);
            model.idType(executeAsType);
         }

         requireExecuteAsAvailable(executeAsClear, executeAsName, executeAsType, stored, tasks,
                                   real);
      }

      return new Applied(model.build(), given, startGiven ? start : null,
                         stopGiven ? stop : null, deleteGiven ? delete : null, zoneGiven,
                         zoneGiven ? zoneId : null, localeGiven, localeCode, executeAsGiven,
                         executeAsClear, executeAsGiven ? executeAsName : null, executeAsType);
   }

   /**
    * Refuses what the tab's save would not keep: a start date, stop date, delete flag, time zone,
    * locale or Execute As that the task the save returns does not carry.
    */
   static void requireApplied(Applied applied, ScheduleTask candidate) {
      if(candidate == null) {
         return;
      }

      if(applied.startFrom() != null &&
         !sameInstant(candidate.getStartDate(), applied.startFrom()))
      {
         changed("startFrom", "the start date");
      }

      if(applied.stopOn() != null && !sameInstant(candidate.getEndDate(), applied.stopOn())) {
         changed("stopOn", "the stop date");
      }

      if(applied.deleteIfNotScheduled() != null &&
         candidate.isDeleteIfNoMoreRun() != applied.deleteIfNotScheduled())
      {
         changed("deleteIfNotScheduled", "the delete flag");
      }

      if(applied.zoneGiven() && !Objects.equals(blankToNull(candidate.getTimeZone()),
                                                blankToNull(applied.timeZone())))
      {
         changed("timeZone", "the time zone");
      }

      if(applied.localeGiven() && !Objects.equals(candidate.getLocale(), applied.locale())) {
         changed("locale", "the locale");
      }

      if(applied.executeAsGiven()) {
         Identity identity = candidate.getIdentity();

         if(applied.executeAsClear()) {
            if(identity != null && identity.getIdentityID() != null) {
               throw new IllegalArgumentException(
                  "'options.executeAs' cannot be cleared: the Schedule page keeps the task's " +
                  "Execute As identity (\"" + identity.getIdentityID().getName() + "\").");
            }
         }
         else if(identity == null || identity.getType() != applied.executeAsType() ||
            identity.getIdentityID() == null ||
            !applied.executeAsName().equals(identity.getIdentityID().getName()))
         {
            throw new IllegalArgumentException(
               "'options.executeAs' \"" + applied.executeAsName() + "\" would not be kept: the " +
               "Schedule page could not resolve it to " +
               (applied.executeAsType() == Identity.GROUP ? "a group" : "a user") +
               ", so the task would run as its owner. Name a user or group that " +
               "get_dashboard_schedule_options lists under executeAs.");
         }
      }
   }

   /**
    * The Options tab model to send to the save, the option keys the request set, and the values
    * the save has to store for them ({@code null} where the request did not set the option).
    */
   record Applied(TaskOptionsPaneModel model, List<String> given, Long startFrom, Long stopOn,
                  Boolean deleteIfNotScheduled, boolean zoneGiven, String timeZone,
                  boolean localeGiven, String locale, boolean executeAsGiven,
                  boolean executeAsClear, String executeAsName, int executeAsType)
   {
   }

   /**
    * Runs a call into the tab's save and names {@code options.executeAs} when the save refuses
    * the Execute As identity: the save's text names the identity and the caller's principal, not
    * the field the user has to change.
    */
   static <T> T guarded(Applied applied, String dashboard, WizScheduleService.SaveCall<T> call)
      throws Exception
   {
      return guarded(applied, dashboard == null ? List.of() : List.of(dashboard), call);
   }

   /**
    * @param dashboards the dashboards of the task; the refusal names the one the save's text
    *                   refers to, or says it is one of them when it cannot tell.
    */
   static <T> T guarded(Applied applied, List<String> dashboards,
                        WizScheduleService.SaveCall<T> call)
      throws Exception
   {
      try {
         return call.call();
      }
      catch(inetsoft.sree.security.SecurityException e) {
         // the save refuses a task whose run identity may not read its dashboard; its text names
         // the dashboard by its internal key and the principals, neither fit for the user
         if(applied.executeAsGiven() && !applied.executeAsClear() && e.getMessage() != null &&
            e.getMessage().contains(CANNOT_READ))
         {
            throw new SecurityException(
               "'options.executeAs' \"" + applied.executeAsName() + "\" cannot be used: the task " +
               "would run as that " + (applied.executeAsType() == Identity.GROUP ? "group" : "user") +
               ", which may not read " + dashboardNamed(dashboards, e.getMessage()) +
               ". Name a user or group that can read it, or leave 'executeAs' out.", e);
         }

         if(applied.executeAsGiven() && e.getMessage() != null &&
            e.getMessage().contains("run-as identity"))
         {
            throw new SecurityException(
               "'options.executeAs' " + (applied.executeAsClear() ? "cannot be cleared" :
               "\"" + applied.executeAsName() + "\" is refused") + ": the Schedule page only " +
               "lets you run a task as yourself, its owner, or a user or group you have the " +
               "Admin right on and that get_dashboard_schedule_options lists under executeAs.",
               e);
         }

         throw e;
      }
   }

   /**
    * The dashboard a refusal is about: the only one, else the longest of the task's dashboards
    * whose path the save's text contains, else a statement that it is one of them.
    */
   private static String dashboardNamed(List<String> dashboards, String message) {
      List<String> distinct = dashboards == null ? List.of() : dashboards.stream()
         .filter(Objects::nonNull).distinct().toList();

      if(distinct.isEmpty()) {
         return "the task's dashboard";
      }

      if(distinct.size() == 1) {
         return "the dashboard \"" + distinct.get(0) + "\"";
      }

      String named = null;

      for(String path : distinct) {
         if(message != null && message.contains(path) &&
            (named == null || path.length() > named.length()))
         {
            named = path;
         }
      }

      return named != null ? "the dashboard \"" + named + "\"" :
         "one of the task's dashboards (" + String.join(", ", distinct.stream()
            .map(d -> "\"" + d + "\"").toList()) + ")";
   }

   /**
    * The save's refusal of a task whose run principal (or its saver) cannot read a dashboard
    * ({@code ScheduleManager.checkActionSheetRead}).
    */
   private static final String CANNOT_READ =
      "it isn't readable by the user or the task's run principal";

   /**
    * Makes the refusals the store would make for the candidate, which {@code createTask} and
    * {@code validateTask} do not (the manager checks a task as it is stored), so that a dry run
    * refuses an Execute As that may not read the dashboard as the confirm does. Only when an
    * Execute As is set; nothing is changed.
    */
   static void requireStorable(Applied applied, ScheduleManager manager, ScheduleTask candidate,
                               Principal real, String dashboard)
      throws Exception
   {
      requireStorable(applied, manager, candidate, real,
                      dashboard == null ? List.<String>of() : List.of(dashboard));
   }

   static void requireStorable(Applied applied, ScheduleManager manager, ScheduleTask candidate,
                               Principal real, List<String> dashboard)
      throws Exception
   {
      if(!applied.executeAsGiven() || applied.executeAsClear() || candidate == null) {
         return;
      }

      guarded(applied, dashboard, () -> {
         manager.checkScheduleTaskSave(candidate.getTaskId(), candidate, real);
         return null;
      });
   }

   private static void changed(String key, String what) {
      throw new IllegalArgumentException(
         "'options." + key + "' would be changed when saved: the Schedule page did not keep " +
         what + " it was given.");
   }

   private static boolean sameInstant(Date date, long millis) {
      return millis <= 0 ? date == null : date != null && date.getTime() == millis;
   }

   private static String blankToNull(String text) {
      return text == null || text.isBlank() ? null : text;
   }

   private static Boolean bool(OptionsSpec spec, String key) {
      Object value = spec.values().get(key);

      if(value instanceof Boolean flag) {
         return flag;
      }

      throw new IllegalArgumentException("'options." + key + "' must be true or false.");
   }

   /** The zone id to store, null for the server's default. */
   private static String zone(Object value) {
      if(value == null || value instanceof String text && text.isBlank()) {
         return null;
      }

      if(!(value instanceof String id)) {
         throw new IllegalArgumentException(
            "'options.timeZone' must be a time zone id such as \"America/New_York\", or null " +
            "for the server's default.");
      }

      try {
         return WizScheduleService.resolveZone(id).getID();
      }
      catch(IllegalArgumentException e) {
         throw new IllegalArgumentException(
            "'options.timeZone' \"" + id + "\" is not a recognized time zone id (use an IANA id " +
            "such as \"America/New_York\").", e);
      }
   }

   /**
    * The instant of a date in the task's zone, 0 to clear. A date that is the day the task
    * already has is kept as it is: the Schedule page stores the start of the day in the browser's
    * zone, so reading a date and sending it back must not move the stored instant.
    */
   private static long date(String key, Object value, ZoneId zone, long stored) {
      if(value == null || value instanceof String text && text.isBlank()) {
         return 0L;
      }

      if(!(value instanceof String text)) {
         throw new IllegalArgumentException(
            "'options." + key + "' must be a date as yyyy-MM-dd, or null to clear it.");
      }

      LocalDate day;

      try {
         day = LocalDate.parse(text.trim());
      }
      catch(DateTimeParseException e) {
         throw new IllegalArgumentException(
            "'options." + key + "' \"" + text + "\" is not a date; use yyyy-MM-dd, e.g. " +
            "\"2026-12-01\".", e);
      }

      if(stored > 0 && day.equals(LocalDate.ofInstant(new Date(stored).toInstant(), zone))) {
         return stored;
      }

      return day.atStartOfDay(zone).toInstant().toEpochMilli();
   }

   private static String day(long millis, ZoneId zone) {
      return LocalDate.ofInstant(new Date(millis).toInstant(), zone).toString();
   }

   /** The option the user named, null for the default; refuses a locale the server lacks. */
   private static LocaleOption locale(Object value, ScheduleTaskService tasks) {
      if(value == null || value instanceof String text &&
         (text.isBlank() || "default".equalsIgnoreCase(text.trim())))
      {
         return null;
      }

      List<LocaleOption> offered = tasks.getLocaleOptions();

      if(value instanceof String text) {
         String wanted = text.trim();

         for(LocaleOption option : offered) {
            if(option.code() != null && option.code().equalsIgnoreCase(wanted) ||
               option.label() != null && option.label().equalsIgnoreCase(wanted))
            {
               return option;
            }

            if(option.code() != null &&
               option.code().equalsIgnoreCase(wanted.replace('-', '_')))
            {
               return option;
            }
         }
      }

      List<String> names = new ArrayList<>();
      names.add("default");

      for(LocaleOption option : offered) {
         names.add(option.code());
      }

      throw new IllegalArgumentException(
         "'options.locale' " + (value instanceof String ? "\"" + value + "\" " : "") +
         "is not a locale the Schedule page offers; use one of: " + String.join(", ", names) +
         ".");
   }

   private static Map<?, ?> executeAsMap(Object value) {
      if(!(value instanceof Map<?, ?> map)) {
         throw new IllegalArgumentException(
            "'options.executeAs' must be {\"type\": \"user\" or \"group\", \"name\": ...}, or " +
            "null to clear it.");
      }

      for(Object key : map.keySet()) {
         if(!"type".equals(key) && !"name".equals(key)) {
            throw new IllegalArgumentException(
               "'options.executeAs' has an unknown field \"" + key + "\"; valid fields: type, " +
               "name.");
         }
      }

      return map;
   }

   private static String executeAsName(Map<?, ?> map) {
      Object name = map.get("name");

      if(!(name instanceof String text) || text.isBlank()) {
         throw new IllegalArgumentException(
            "'options.executeAs.name' is required: the user or group the task runs as.");
      }

      return text.trim();
   }

   private static int executeAsType(Map<?, ?> map) {
      Object type = map.get("type");
      String text = type instanceof String s ? s.trim().toLowerCase(Locale.ROOT) : "";

      return switch(text) {
         case "user" -> Identity.USER;
         case "group" -> Identity.GROUP;
         default -> throw new IllegalArgumentException(
            "'options.executeAs.type' must be \"user\" or \"group\" (got " +
            (type == null ? "nothing" : "\"" + type + "\"") + ").");
      };
   }

   /**
    * The Options tab enables the Execute As picker only when security is on, the user is not in
    * the self organization and can administer a user; without it nothing can be set or cleared.
    * An identity the task already runs as is not a change.
    */
   private static void requireExecuteAsAvailable(boolean clear, String name, int type,
                                                 ScheduleTask stored, ScheduleTaskService tasks,
                                                 Principal real)
   {
      Optional<ExecuteAsChoices> choices = tasks.getExecuteAsChoices(real);

      if(choices.isPresent()) {
         return;
      }

      Identity current = stored == null ? null : stored.getIdentity();

      if(clear ? current == null : current != null && current.getType() == type &&
         current.getIdentityID() != null && name.equals(current.getIdentityID().getName()))
      {
         return;
      }

      throw new IllegalArgumentException(
         "'options.executeAs' cannot be changed: " + WizScheduleOptionsService.EXECUTE_AS_UNAVAILABLE);
   }
}
