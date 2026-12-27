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
package inetsoft.uql.viewsheet.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A quick range defined by the dashboard designer (Bug #85489): a label and a From and a To.
 * The label is the quick range token. A bound is either a fixed day or an anchor moved by a
 * whole number of units; there are no free-form expressions.
 */
public record CalendarQuickRangeEntry(String label, Bound from, Bound to)
   implements Serializable
{
   /** The longest label, after trimming. */
   public static final int MAX_LABEL_LENGTH = 40;

   /** The largest offset either way; a larger one is not a date. */
   public static final int MAX_OFFSET = 100_000;

   /** The anchors of a relative bound. */
   public static final List<String> ANCHORS = List.of(
      "today", "startOfWeek", "endOfWeek", "startOfMonth", "endOfMonth", "startOfQuarter",
      "endOfQuarter", "startOfYear", "endOfYear", "startOfFiscalQuarter",
      "endOfFiscalQuarter", "startOfFiscalYear", "endOfFiscalYear");

   /** The units of a relative bound. */
   public static final List<String> UNITS = List.of("day", "week", "month", "quarter", "year");

   /** Rejection texts of a label, also the catalog keys of the dialog messages. */
   public static final String EMPTY_LABEL = "Enter a label.";
   public static final String DUPLICATE_LABEL = "A quick range with this label already exists.";
   public static final String BUILT_IN_LABEL =
      "The label cannot be the name of a built-in quick range.";
   public static final String LONG_LABEL = "The label cannot be longer than 40 characters.";

   /**
    * One end of an entry.
    *
    * @param date   the fixed day, null for a relative bound.
    * @param anchor the anchor of a relative bound, null for a fixed day.
    * @param offset the whole number of units added to the anchor.
    * @param unit   the unit of the offset.
    */
   public record Bound(LocalDate date, String anchor, int offset, String unit)
      implements Serializable
   {
      public static Bound fixed(LocalDate date) {
         return new Bound(date, null, 0, null);
      }

      public static Bound relative(String anchor, int offset, String unit) {
         return new Bound(null, anchor, offset, unit == null || unit.isEmpty() ? "day" : unit);
      }

      public boolean isFixed() {
         return anchor == null;
      }

      Map<String, Object> toMap() {
         Map<String, Object> map = new LinkedHashMap<>();

         if(isFixed()) {
            map.put("date", date == null ? null : date.toString());
         }
         else {
            map.put("anchor", anchor);
            map.put("offset", offset);
            map.put("unit", unit);
         }

         return map;
      }

      /**
       * Why this bound cannot be resolved, or null when it can.
       */
      public String problem() {
         if(isFixed()) {
            return date == null ? "a date or an anchor is missing" : null;
         }

         if(!ANCHORS.contains(anchor)) {
            return "unknown anchor " + anchor;
         }

         if(!UNITS.contains(unit)) {
            return "unknown unit " + unit;
         }

         if(Math.abs((long) offset) > MAX_OFFSET) {
            return "the offset is too large";
         }

         if(anchor.endsWith("Week") && !"day".equals(unit) && !"week".equals(unit)) {
            return "a week anchor takes day and week offsets only";
         }

         return null;
      }

      /**
       * Resolve a valid bound.
       *
       * @param today     the server's today.
       * @param month     the fiscal year start month, 1 to 12.
       * @param day       the fiscal year start day.
       * @param weekStart the first day of the week, only asked for by the week anchors.
       */
      LocalDate resolve(LocalDate today, int month, int day, Supplier<DayOfWeek> weekStart) {
         if(isFixed()) {
            return date;
         }

         if("today".equals(anchor)) {
            return shiftDay(today);
         }

         if(anchor.endsWith("Week")) {
            LocalDate start = today.with(TemporalAdjusters.previousOrSame(weekStart.get()));
            return shiftDay("startOfWeek".equals(anchor) ? start : start.plusDays(6));
         }

         // a period anchor: month, quarter, year offsets move the period by whole months and
         // then take its start or end; day and week offsets move the anchor day
         boolean start = anchor.startsWith("start");
         long shift = switch(unit) {
            case "month" -> offset;
            case "quarter" -> 3L * offset;
            case "year" -> 12L * offset;
            default -> 0;
         };
         // the day a period is counted from and its first and length in months from there; the
         // fiscal periods are counted from the fiscal year's start, so that a start day that
         // is missing in one month does not move the following periods
         LocalDate base;
         long first = 0;
         int length;

         switch(anchor.substring(anchor.indexOf("Of") + 2)) {
         case "Month" -> {
            base = today.withDayOfMonth(1);
            length = 1;
         }
         case "Quarter" -> {
            base = CalendarQuickRange.quarterStart(today);
            length = 3;
         }
         case "Year" -> {
            base = today.withDayOfYear(1);
            length = 12;
         }
         case "FiscalQuarter" -> {
            base = CalendarQuickRange.fiscalYearStart(today, month, day);
            first = 3L * CalendarQuickRange.fiscalQuarterIndex(base, today);
            length = 3;
         }
         default -> {
            base = CalendarQuickRange.fiscalYearStart(today, month, day);
            length = 12;
         }
         }

         LocalDate bound = start ? base.plusMonths(first + shift) :
            base.plusMonths(first + shift + length).minusDays(1);
         return shift == 0 ? shiftDay(bound) : bound;
      }

      // day and week offsets add days; month, quarter and year offsets of today clamp to the
      // target month's last day
      private LocalDate shiftDay(LocalDate day) {
         return switch(unit) {
            case "day" -> day.plusDays(offset);
            case "week" -> day.plusWeeks(offset);
            case "month" -> day.plusMonths(offset);
            case "quarter" -> day.plusMonths(3L * offset);
            default -> day.plusYears(offset);
         };
      }
   }

   /**
    * Read an entry written as {label, from, to}, a bound being {date: "2024-09-01"} or
    * {anchor, offset, unit}. A bound that cannot be read is null, which {@link #usable} and
    * the callers refuse.
    */
   public static CalendarQuickRangeEntry fromMap(Object value) {
      Map<?, ?> map = value instanceof Map<?, ?> m ? m : Map.of();
      Object label = map.get("label");
      return new CalendarQuickRangeEntry(label == null ? "" : label.toString(),
                                         boundOf(map.get("from")), boundOf(map.get("to")));
   }

   private static Bound boundOf(Object value) {
      if(!(value instanceof Map<?, ?> map)) {
         return null;
      }

      Object anchor = map.get("anchor");

      if(anchor != null) {
         Object offset = map.get("offset");
         Object unit = map.get("unit");

         if(offset != null && !(offset instanceof Number number &&
            number.doubleValue() == Math.rint(number.doubleValue()) &&
            Math.abs(number.doubleValue()) <= MAX_OFFSET))
         {
            return null;
         }

         return Bound.relative(anchor.toString(), offset == null ? 0 : ((Number) offset).intValue(),
                               unit == null ? null : unit.toString());
      }

      try {
         return Bound.fixed(LocalDate.parse(String.valueOf(map.get("date"))));
      }
      catch(DateTimeException ex) {
         return null;
      }
   }

   /**
    * The entry as {label, from, to}, the form {@link #fromMap} reads.
    */
   public Map<String, Object> toMap() {
      Map<String, Object> map = new LinkedHashMap<>();
      map.put("label", label);
      map.put("from", from.toMap());
      map.put("to", to.toMap());
      return map;
   }

   /**
    * A relative entry moves with today; a fixed-day one resolves to the same dates every time.
    */
   public boolean isLive() {
      return !from.isFixed() || !to.isFixed();
   }

   /**
    * Resolve a valid entry on a day, whether or not its From is after its To that day.
    */
   public CalendarQuickRange.DateRange resolve(LocalDate today, int month, int day,
                                               Supplier<DayOfWeek> weekStart)
   {
      return new CalendarQuickRange.DateRange(from.resolve(today, month, day, weekStart),
                                              to.resolve(today, month, day, weekStart));
   }

   /**
    * Why the label cannot be used, or null when it can. The label is compared trimmed and
    * without case.
    *
    * @param label     the label.
    * @param others    the labels of the entries before it.
    * @param localizer gives the localized name of a built-in, null to check the English names
    *                  and ids only.
    */
   public static String labelProblem(String label, Collection<String> others,
                                     Function<String, String> localizer)
   {
      String value = label == null ? "" : label.trim();

      if(value.isEmpty()) {
         return EMPTY_LABEL;
      }

      if(value.length() > MAX_LABEL_LENGTH) {
         return LONG_LABEL;
      }

      for(String id : CalendarQuickRange.BUILT_INS) {
         String english = CalendarQuickRange.labelOf(id);

         if(value.equalsIgnoreCase(id) || value.equalsIgnoreCase(english) ||
            localizer != null && value.equalsIgnoreCase(localizer.apply(english)))
         {
            return BUILT_IN_LABEL;
         }
      }

      return others.stream().anyMatch(value::equalsIgnoreCase) ? DUPLICATE_LABEL : null;
   }

   /**
    * Keep the entries that can be used: a bad label or an unknown anchor or unit ignores the
    * entry with a WARN entry. An entry that is reversed today is kept (it is checked again at
    * every reset).
    */
   public static List<CalendarQuickRangeEntry> usable(List<CalendarQuickRangeEntry> entries,
                                                      Function<String, String> localizer)
   {
      List<CalendarQuickRangeEntry> result = new ArrayList<>();
      List<String> labels = new ArrayList<>();

      for(CalendarQuickRangeEntry entry : entries) {
         if(entry == null || entry.from() == null || entry.to() == null) {
            LOG.warn("Quick range entry ignored: a label, From and To are required.");
            continue;
         }

         String problem = labelProblem(entry.label(), labels, localizer);
         problem = problem != null ? problem :
            entry.from().problem() != null ? entry.from().problem() : entry.to().problem();

         if(problem != null) {
            LOG.warn("Quick range {} ignored: {}", entry.label(), problem);
            continue;
         }

         labels.add(entry.label().trim());
         result.add(new CalendarQuickRangeEntry(entry.label().trim(), entry.from(), entry.to()));
      }

      return result;
   }

   private static final Logger LOG = LoggerFactory.getLogger(CalendarQuickRangeEntry.class);
}
