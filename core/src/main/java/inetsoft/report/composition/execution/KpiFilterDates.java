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
package inetsoft.report.composition.execution;

import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods;
import inetsoft.util.Tool;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;

/**
 * The dates that selections on a date column leave, read from their conditions.
 *
 * @param kind  what the dates are.
 * @param span  the dates of a RANGE, otherwise null.
 * @param start the first instant, null if it is open or there is none.
 * @param end   the end, exclusive, null if it is open or there is none.
 */
record KpiFilterDates(Kind kind, DateSpan span, LocalDateTime start, LocalDateTime end) {
   enum Kind {
      /** no selection limits the dates */
      NONE,
      /** one range of dates */
      RANGE,
      /** one range without a start or without an end */
      OPEN,
      /** dates with gaps, two compared ranges, or dates that can't be told */
      GAPS,
      /** the selections leave no date */
      EMPTY
   }

   /**
    * Read the dates of selections that all have the date column, or levels of it, as their fields.
    *
    * @param date    the date column.
    * @param columns the columns of the table, where a level is found by its name.
    */
   static KpiFilterDates of(Collection<SelectionVSAssembly> selections, DataRef date,
                            ColumnSelection columns)
   {
      List<ConditionList> lists = new ArrayList<>();
      boolean comparing = false;

      for(SelectionVSAssembly selection : selections) {
         ConditionList list = selection.getConditionList();

         if(list != null && !list.isEmpty()) {
            lists.add(selection instanceof CalendarVSAssembly calendar ?
               getPickedDates(calendar, list) : list);
            comparing = comparing || isComparing(selection);
         }
      }

      return lists.isEmpty() ? new KpiFilterDates(Kind.NONE, null, null, null) :
         new Reader(date, columns).read(lists, comparing);
   }

   /**
    * Get the conditions of a calendar without the limits of the data. They leave out no row, but
    * a month in which the data ends would no longer be one.
    */
   private static ConditionList getPickedDates(CalendarVSAssembly calendar, ConditionList limited) {
      CalendarVSAssembly copy = (CalendarVSAssembly) calendar.clone();
      copy.setRange(null);
      ConditionList list = copy.getConditionList();
      return list == null || list.isEmpty() ? limited : list;
   }

   private static boolean isComparing(SelectionVSAssembly selection) {
      return selection instanceof CalendarVSAssembly calendar && calendar.isPeriod() &&
         calendar.getViewMode() == CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE;
   }

   /**
    * Get the level of a date column that a field is. The date column may be a level itself, then
    * only levels that don't divide its units count.
    *
    * @return the date option, {@link DateRangeRef#NONE_INTERVAL} for a column that is no level, or
    * -1 for another field.
    */
   static int getLevel(DataRef field, DataRef date, ColumnSelection columns) {
      if(field == null || date == null) {
         return -1;
      }

      // a level is bound by its name only
      DataRef found = findColumn(columns, field.getName());

      if(found == null) {
         return -1;
      }

      DataRef ref = unwrap(found);
      int level = DateRangeRef.NONE_INTERVAL;

      if(ref instanceof DateRangeRef range) {
         level = range.getDateOption();
         ref = unwrap(range.getDataRef());
      }

      DataRef dateRef = unwrap(date);

      if(found.getName().equals(date.getName())) {
         return level;
      }

      if(dateRef instanceof DateRangeRef range) {
         if(!isWhole(level, range.getDateOption())) {
            return -1;
         }

         dateRef = unwrap(range.getDataRef());
      }

      return ref == null || dateRef == null || ref.isExpression() != dateRef.isExpression() ||
         !Objects.equals(ref.getAttribute(), dateRef.getAttribute()) ||
         !isEmpty(ref.getEntity()) && !isEmpty(dateRef.getEntity()) &&
            !ref.getEntity().equals(dateRef.getEntity()) ? -1 : level;
   }

   /**
    * Check if every unit of a date level lies in one value of another level.
    */
   private static boolean isWhole(int level, int unit) {
      return level == unit || switch(unit) {
         case DateRangeRef.HOUR_INTERVAL, DateRangeRef.DAY_INTERVAL ->
            level == DateRangeRef.DAY_INTERVAL || level == DateRangeRef.WEEK_INTERVAL ||
               MONTH_LEVELS.contains(level) || DAY_PARTS.contains(level);
         case DateRangeRef.MONTH_INTERVAL -> MONTH_LEVELS.contains(level);
         case DateRangeRef.QUARTER_INTERVAL -> level == DateRangeRef.YEAR_INTERVAL ||
            level == DateRangeRef.QUARTER_OF_YEAR_PART;
         default -> false;
      };
   }

   static DataRef findColumn(ColumnSelection columns, String name) {
      DataRef ref = columns.getAttribute(name, false);
      return ref == null ? columns.getAttribute(name, true) : ref;
   }

   static DataRef unwrap(DataRef ref) {
      while(ref instanceof ColumnRef column) {
         ref = column.getDataRef();
      }

      return ref;
   }

   private static boolean isEmpty(String text) {
      return text == null || text.isEmpty();
   }

   /**
    * Get a date of the data as local time of the server, as calendars and date levels do.
    */
   static LocalDateTime toLocal(Date date) {
      Instant instant = date instanceof Timestamp ? date.toInstant() :
         Instant.ofEpochMilli(date.getTime());
      ZonedDateTime time = instant.atZone(ZoneId.systemDefault());
      LocalDate day = time.toLocalDate();

      // a day without a midnight begins later
      return day.atStartOfDay(time.getZone()).isEqual(time) ? day.atStartOfDay() :
         time.toLocalDateTime();
   }

   /**
    * Get a local time as a value of a date column.
    *
    * @param type the type of the column. A date takes the next day for a time in a day, so that a
    *             range before it keeps the day.
    */
   static Date toValue(LocalDateTime time, String type) {
      if(XSchema.DATE.equals(type)) {
         LocalDate day = time.toLocalDate();
         return new java.sql.Date(Timestamp.valueOf(
            (isMidnight(time) ? day : day.plusDays(1)).atStartOfDay()).getTime());
      }

      return Timestamp.valueOf(time);
   }

   /**
    * Get the first day of a week, as calendars and date levels have it.
    */
   static DayOfWeek getWeekStart() {
      // Calendar counts from Sunday
      return DayOfWeek.SUNDAY.plus(Tool.getFirstDayOfWeek() - Calendar.SUNDAY);
   }

   private static boolean isMidnight(LocalDateTime time) {
      return time.toLocalTime().equals(LocalTime.MIDNIGHT);
   }

   /**
    * Ranges in order, none of which touch.
    *
    * @param exact false if a condition can't be told, the ranges then hold all it may leave.
    * @param parts true if a condition on a part of a date is left out.
    */
   private record Dates(List<DateSpan> spans, boolean exact, boolean parts) {
      static Dates of(LocalDateTime start, LocalDateTime end) {
         return new Dates(start.isBefore(end) ? List.of(new DateSpan(start, end)) : List.of(),
                          true, false);
      }

      Dates and(Dates dates) {
         List<DateSpan> list = new ArrayList<>();

         for(DateSpan a : spans) {
            for(DateSpan b : dates.spans) {
               if(a.overlaps(b)) {
                  list.add(new DateSpan(a.start().isAfter(b.start()) ? a.start() : b.start(),
                                        a.end().isBefore(b.end()) ? a.end() : b.end()));
               }
            }
         }

         return new Dates(list, exact && dates.exact, parts || dates.parts);
      }

      Dates or(Dates dates) {
         List<DateSpan> all = new ArrayList<>(spans);
         all.addAll(dates.spans);
         return new Dates(join(all), exact && dates.exact, parts || dates.parts);
      }

      static List<DateSpan> join(List<DateSpan> spans) {
         List<DateSpan> sorted = new ArrayList<>(spans);
         sorted.sort(Comparator.comparing(DateSpan::start));
         List<DateSpan> list = new ArrayList<>();

         for(DateSpan span : sorted) {
            DateSpan last = list.isEmpty() ? null : list.get(list.size() - 1);

            if(last == null || last.end().isBefore(span.start())) {
               list.add(span);
            }
            else if(last.end().isBefore(span.end())) {
               list.set(list.size() - 1, new DateSpan(last.start(), span.end()));
            }
         }

         return list;
      }

      LocalDateTime start() {
         return spans.isEmpty() || spans.get(0).start().equals(FIRST) ? null : spans.get(0).start();
      }

      LocalDateTime end() {
         LocalDateTime end = spans.isEmpty() ? LAST : spans.get(spans.size() - 1).end();
         return end.equals(LAST) ? null : end;
      }
   }

   private static final class Reader {
      Reader(DataRef date, ColumnSelection columns) {
         this.date = date;
         this.columns = columns;
      }

      KpiFilterDates read(List<ConditionList> lists, boolean comparing) {
         Dates dates = readAll(lists);

         // a part of a date, e.g. a month of any year, takes its years from the other conditions
         if(dates.parts() && dates.start() != null && dates.end() != null &&
            dates.end().isBefore(dates.start().plusYears(MAX_YEARS)))
         {
            window = new DateSpan(dates.start(), dates.end());
            dates = readAll(lists);
         }

         if(dates.spans().isEmpty()) {
            return new KpiFilterDates(Kind.EMPTY, null, null, null);
         }

         boolean one = dates.exact() && !dates.parts() && !comparing && dates.spans().size() == 1;
         boolean range = one && dates.start() != null && dates.end() != null;

         return new KpiFilterDates(range ? Kind.RANGE : one ? Kind.OPEN : Kind.GAPS,
                                   range ? dates.spans().get(0) : null, dates.start(), dates.end());
      }

      private Dates readAll(List<ConditionList> lists) {
         return lists.stream().map(list -> read(list, 0, list.getSize())).reduce(Dates::and)
            .orElse(ALL);
      }

      /**
       * Read the items from index to end, a junction being every second one.
       */
      private Dates read(ConditionList list, int index, int end) {
         if(end - index == 1) {
            return readItem(list.getConditionItem(index));
         }

         // the lowest level joins last
         int level = IntStream.range(index, end).filter(i -> (i - index) % 2 == 1)
            .map(i -> list.getItem(i).getLevel()).min().orElse(0);
         Dates dates = null;
         Integer junction = null;
         int from = index;

         for(int i = index + 1; i <= end; i += 2) {
            if(i < end && list.getItem(i).getLevel() != level) {
               continue;
            }

            Dates part = read(list, from, i);
            dates = dates == null ? part :
               junction == JunctionOperator.AND ? and(dates, part) : dates.or(part);
            from = i + 1;

            if(i < end) {
               int next = list.getJunctionOperator(i).getJunction();

               if(junction != null && junction != next) {
                  return UNKNOWN;
               }

               junction = next;
            }
         }

         return dates;
      }

      private static Dates and(Dates dates1, Dates dates2) {
         Dates dates = dates1.and(dates2);

         if(dates.spans().size() != 1 || (dates1.start() == null) == (dates2.start() == null)) {
            return dates;
         }

         // a time stamp picked in a list is a condition on its second
         DateSpan span = dates.spans().get(0);

         return !span.start().plusSeconds(1).equals(span.end()) ? dates :
            readInstant(span.start(), span.end(), dates.exact(), dates.parts());
      }

      /**
       * Read a picked instant: a midnight stands for its day, no other time stands for a period.
       */
      private static Dates readInstant(LocalDateTime start, LocalDateTime end, boolean exact,
                                       boolean parts)
      {
         boolean day = isMidnight(start);
         return new Dates(List.of(new DateSpan(start, day ? start.plusDays(1) : end)), exact && day,
                          parts);
      }

      private Dates readItem(ConditionItem item) {
         int level = getLevel(item.getAttribute(), date, columns);

         if(level < 0 || !(item.getXCondition() instanceof Condition condition) ||
            condition.isNegated())
         {
            return UNKNOWN;
         }

         int operation = condition.getOperation();
         boolean pick = operation == XCondition.EQUAL_TO || operation == XCondition.ONE_OF;
         int count = condition.getValueCount();

         if(count == 0) {
            return UNKNOWN;
         }

         if((level & XConstants.PART_DATE_GROUP) != 0) {
            return pick ? readParts(condition, level) : UNKNOWN;
         }

         boolean field = level == DateRangeRef.NONE_INTERVAL;

         if(!field && getUnit(LocalDateTime.now(), level) == null) {
            return UNKNOWN;
         }

         List<LocalDateTime> values = new ArrayList<>();

         for(int i = 0; i < count; i++) {
            if(!(condition.getValue(i) instanceof Date value) || value instanceof java.sql.Time) {
               return UNKNOWN;
            }

            values.add(toLocal(value));
         }

         if(pick) {
            return values.stream().map(value -> field ? readPick(value) : readUnit(value, level))
               .reduce(Dates::or).orElse(UNKNOWN);
         }

         LocalDateTime value = values.get(0);

         if(operation == XCondition.BETWEEN && count == 2) {
            return Dates.of(getBound(value, level, false), getBound(values.get(1), level, true));
         }
         // from the value, or from after it
         else if(operation == XCondition.GREATER_THAN) {
            return Dates.of(getBound(value, level, !condition.isEqual()), LAST);
         }
         else if(operation == XCondition.LESS_THAN) {
            return Dates.of(FIRST, getBound(value, level, condition.isEqual()));
         }

         return UNKNOWN;
      }

      /**
       * Get the border before or after a value.
       */
      private LocalDateTime getBound(LocalDateTime value, int level, boolean after) {
         // the values of a level are the starts of its units
         if(level != DateRangeRef.NONE_INTERVAL) {
            DateSpan unit = getUnit(value, level);
            return !after && value.equals(unit.start()) ? value : unit.end();
         }

         if(!after) {
            return value;
         }

         if(isDate() && isMidnight(value)) {
            return value.plusDays(1);
         }

         // the last second or millisecond of a unit
         LocalDateTime second = value.withNano(0);
         return value.getNano() == 0 && value.getSecond() == 59 || value.getNano() >= 999_000_000 ?
            second.plusSeconds(1) : value.plusNanos(1_000_000);
      }

      private Dates readPick(LocalDateTime value) {
         return isDate() ? Dates.of(value, value.toLocalDate().plusDays(1).atStartOfDay()) :
            readInstant(value, value.plusNanos(1_000_000), true, false);
      }

      private static Dates readUnit(LocalDateTime value, int level) {
         DateSpan unit = getUnit(value, level);
         return Dates.of(unit.start(), unit.end());
      }

      /**
       * Get the unit of a level that holds a date, null for a level that has no dates.
       */
      private static DateSpan getUnit(LocalDateTime value, int level) {
         KpiCard.Period unit = switch(level) {
            case DateRangeRef.YEAR_INTERVAL -> KpiCard.Period.YEAR;
            case DateRangeRef.QUARTER_INTERVAL -> KpiCard.Period.QUARTER;
            case DateRangeRef.MONTH_INTERVAL -> KpiCard.Period.MONTH;
            case DateRangeRef.WEEK_INTERVAL -> KpiCard.Period.WEEK;
            case DateRangeRef.DAY_INTERVAL -> KpiCard.Period.DAY;
            default -> null;
         };

         if(unit != null) {
            return KpiPeriods.unitOf(value, unit, getWeekStart());
         }

         if(level == DateRangeRef.HOUR_INTERVAL) {
            LocalDateTime hour = value.toLocalDate().atTime(value.getHour(), 0);
            return new DateSpan(hour, hour.plusHours(1));
         }

         return null;
      }

      private Dates readParts(Condition condition, int level) {
         if(!DAY_PARTS.contains(level)) {
            return UNKNOWN;
         }

         Set<Integer> values = new HashSet<>();

         for(int i = 0; i < condition.getValueCount(); i++) {
            if(!(condition.getValue(i) instanceof Number value)) {
               return UNKNOWN;
            }

            values.add(value.intValue());
         }

         if(window == null) {
            return new Dates(ALL.spans(), true, true);
         }

         List<DateSpan> days = new ArrayList<>();

         for(LocalDate day = window.firstDay(); !day.isAfter(window.lastDay());
             day = day.plusDays(1))
         {
            Object part = DateRangeRef.getData(level, Timestamp.valueOf(day.atStartOfDay()));

            if(part instanceof Number number && values.contains(number.intValue())) {
               days.add(DateSpan.ofDays(day, day));
            }
         }

         return new Dates(Dates.join(days), true, false);
      }

      private boolean isDate() {
         return XSchema.DATE.equals(date.getDataType());
      }

      private final DataRef date;
      private final ColumnSelection columns;
      private DateSpan window;
   }

   private static final LocalDateTime FIRST = LocalDateTime.MIN;
   private static final LocalDateTime LAST = LocalDateTime.MAX;
   private static final Dates ALL = Dates.of(FIRST, LAST);
   private static final Dates UNKNOWN = new Dates(ALL.spans(), false, false);
   private static final int MAX_YEARS = 200;
   private static final Set<Integer> MONTH_LEVELS = Set.of(
      DateRangeRef.MONTH_INTERVAL, DateRangeRef.QUARTER_INTERVAL, DateRangeRef.YEAR_INTERVAL,
      DateRangeRef.MONTH_OF_YEAR_PART, DateRangeRef.QUARTER_OF_YEAR_PART);
   private static final Set<Integer> DAY_PARTS = Set.of(
      DateRangeRef.QUARTER_OF_YEAR_PART, DateRangeRef.MONTH_OF_YEAR_PART,
      DateRangeRef.WEEK_OF_YEAR_PART, DateRangeRef.DAY_OF_MONTH_PART,
      DateRangeRef.DAY_OF_WEEK_PART);
}
