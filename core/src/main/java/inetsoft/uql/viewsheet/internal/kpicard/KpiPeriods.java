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
package inetsoft.uql.viewsheet.internal.kpicard;

import java.time.*;
import java.time.temporal.*;
import java.util.*;

/**
 * The date arithmetic of a KPI card: the period its value covers, the period it is compared
 * with, and the units of its trend. It reads no data, no clock and no default time zone.
 */
public final class KpiPeriods {
   /**
    * The most units a trend has.
    */
   public static final int MAX_TREND_UNITS = 366;

   private KpiPeriods() {
   }

   public enum Comparison { PREVIOUS_PERIOD, LAST_N, LAST_YEAR }

   public enum Unit { DAY, WEEK, MONTH, QUARTER, YEAR }

   /**
    * What sets the card's period: the dashboard, today, or a date.
    */
   public enum Rule { FOLLOW, TODAY, DATE }

   /**
    * The kind of the period compared with.
    */
   public enum Label {
      /** the unit before */
      UNIT,
      /** the N units before */
      COUNT,
      /** a range as long, before */
      RANGE,
      /** the unit a year before */
      YEAR_UNIT,
      /** the same dates a year before */
      YEAR_RANGE
   }

   /**
    * @param count        the N of LAST_N.
    * @param likeWithLike true to end the earlier period where an unfinished one ends.
    */
   public record Settings(Comparison comparison, Unit unit, int count, Rule rule,
                          boolean likeWithLike, DayOfWeek weekStart)
   {
   }

   /**
    * @param current the period of the value.
    * @param other   the earlier period, null if there is none.
    * @param cut     true if the earlier period ends early, as the unfinished one does.
    */
   public record Result(DateSpan current, DateSpan other, Label label, boolean cut) {
   }

   /**
    * Get the two periods.
    *
    * @param filter the filtered dates, null for no date filter. Only FOLLOW uses it.
    * @param anchor the newest filtered date for FOLLOW, now for TODAY, or the date set. Not used
    *               with a filter.
    * @param newest the newest date past the viewer's filters, now for TODAY. Null if it isn't
    *               known, the period then counts as finished.
    *
    * @return the periods, or null if there is neither a filter nor an anchor.
    */
   public static Result of(Settings settings, DateSpan filter, LocalDateTime anchor,
                           LocalDateTime newest)
   {
      Comparison comparison = settings.comparison();
      Unit unit = settings.unit();
      boolean filtered = settings.rule() == Rule.FOLLOW && filter != null;

      if(!filtered && anchor == null) {
         return null;
      }

      if(comparison == Comparison.LAST_N) {
         return filtered ?
            new Result(filter, sameLengthBefore(filter).move(filter), Label.RANGE, false) :
            lastUnits(anchor, unit, Math.max(1, settings.count()));
      }

      DateSpan current = filtered ? filter : settings.rule() == Rule.TODAY ?
         todaysPeriod(anchor, settings) : unitOf(anchor, unit, settings.weekStart());
      // not longer than a unit, wherever it begins
      boolean fits = !current.end().isAfter(plus(current.start(), unit, 1));
      Back back;
      Label label;

      if(comparison == Comparison.LAST_YEAR) {
         back = new Back(12, null);
         label = fits ? Label.YEAR_UNIT : Label.YEAR_RANGE;
      }
      else if(fits) {
         back = Back.of(unit);
         label = Label.UNIT;
      }
      else {
         back = sameLengthBefore(current);
         label = Label.RANGE;
      }

      DateSpan other = back.move(current);

      if(!settings.likeWithLike() || newest == null) {
         return new Result(current, other, label, false);
      }

      // nothing of the period is there yet
      if(newest.isBefore(current.start())) {
         return new Result(current, null, label, true);
      }

      LocalDateTime cut;

      if(newest.toLocalDate().isBefore(current.lastDay())) {
         cut = back.moveLast(newest.toLocalDate()).plusDays(1).atStartOfDay();
      }
      // only the clock tells that a day isn't over
      else if(settings.rule() == Rule.TODAY && unit == Unit.DAY) {
         cut = back.move(newest);
      }
      else {
         return new Result(current, other, label, false);
      }

      if(!cut.isBefore(other.end())) {
         return new Result(current, other, label, false);
      }

      return new Result(current, cut.isAfter(other.start()) ?
         new DateSpan(other.start(), cut) : null, label, true);
   }

   /**
    * Get the period of the value for TODAY: the whole unit, so rows dated after today count in the
    * value, also while like with like cuts the earlier period at today. To end the value with
    * today, end the range here.
    */
   private static DateSpan todaysPeriod(LocalDateTime now, Settings settings) {
      return unitOf(now, settings.unit(), settings.weekStart());
   }

   /**
    * Get the unit that holds a date.
    */
   public static DateSpan unitOf(LocalDateTime time, Unit unit, DayOfWeek weekStart) {
      LocalDate date = time.toLocalDate();
      LocalDateTime start = (switch(unit) {
         case DAY -> date;
         case WEEK -> date.with(TemporalAdjusters.previousOrSame(weekStart));
         case MONTH -> date.withDayOfMonth(1);
         case QUARTER -> date.with(IsoFields.DAY_OF_QUARTER, 1L);
         case YEAR -> date.withDayOfYear(1);
      }).atStartOfDay();

      return new DateSpan(start, plus(start, unit, 1));
   }

   /**
    * Get the starts of a trend's units, oldest first.
    *
    * @param last  an instant in the last unit.
    * @param count the number of units, at most {@link #MAX_TREND_UNITS} are returned.
    */
   public static List<LocalDateTime> trendUnits(LocalDateTime last, Unit unit, int count,
                                                DayOfWeek weekStart)
   {
      LocalDateTime start = unitOf(last, unit, weekStart).start();
      List<LocalDateTime> starts = new ArrayList<>();

      for(int i = Math.clamp(count, 1, MAX_TREND_UNITS) - 1; i >= 0; i--) {
         starts.add(plus(start, unit, -i));
      }

      return starts;
   }

   /**
    * Get the finest unit that holds each of two periods in one unit and tells them apart.
    *
    * @return the unit, or null if there is none.
    */
   public static Unit separatingUnit(DateSpan span1, DateSpan span2, DayOfWeek weekStart) {
      for(Unit unit : Unit.values()) {
         DateSpan unit1 = unitOf(span1.start(), unit, weekStart);
         DateSpan unit2 = unitOf(span2.start(), unit, weekStart);

         if(!unit1.equals(unit2) && unit1.contains(span1) && unit2.contains(span2)) {
            return unit;
         }
      }

      return null;
   }

   private static Result lastUnits(LocalDateTime anchor, Unit unit, int count) {
      // both borders count from the end, so that a short month doesn't move them
      LocalDateTime end = anchor.toLocalDate().plusDays(1).atStartOfDay();
      LocalDateTime middle = plus(end, unit, -count);
      LocalDateTime start = plus(end, unit, -2 * count);

      return new Result(new DateSpan(middle, end), new DateSpan(start, middle), Label.COUNT, false);
   }

   private static Back sameLengthBefore(DateSpan span) {
      return span.isWholeMonths() ?
         new Back((int) ChronoUnit.MONTHS.between(span.start(), span.end()), null) :
         new Back(0, Duration.between(span.start(), span.end()));
   }

   private static LocalDateTime plus(LocalDateTime time, Unit unit, int count) {
      return switch(unit) {
         case DAY -> time.plusDays(count);
         case WEEK -> time.plusWeeks(count);
         case MONTH -> time.plusMonths(count);
         case QUARTER -> time.plusMonths(3L * count);
         case YEAR -> time.plusYears(count);
      };
   }

   /**
    * A way back in time, by months or by a length.
    */
   private record Back(int months, Duration length) {
      static Back of(Unit unit) {
         return switch(unit) {
            case DAY -> new Back(0, Duration.ofDays(1));
            case WEEK -> new Back(0, Duration.ofDays(7));
            case MONTH -> new Back(1, null);
            case QUARTER -> new Back(3, null);
            case YEAR -> new Back(12, null);
         };
      }

      LocalDateTime move(LocalDateTime time) {
         return length == null ? time.minusMonths(months) : time.minus(length);
      }

      LocalDate move(LocalDate date) {
         return move(date.atStartOfDay()).toLocalDate();
      }

      /**
       * Move the last day with data. The end of a month stays the end of a month, or a table with
       * one row at each month's end would lose the row to compare with.
       */
      LocalDate moveLast(LocalDate date) {
         LocalDate moved = move(date);
         return length == null && date.getDayOfMonth() == date.lengthOfMonth() ?
            moved.withDayOfMonth(moved.lengthOfMonth()) : moved;
      }

      DateSpan move(DateSpan span) {
         // whole months stay whole; otherwise the last day moves, not the day after it
         if(length != null || span.isWholeMonths() || !DateSpan.isMidnight(span.end())) {
            return new DateSpan(move(span.start()), move(span.end()));
         }

         return new DateSpan(move(span.start()), move(span.lastDay()).plusDays(1).atStartOfDay());
      }
   }
}
