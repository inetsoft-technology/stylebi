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

import java.time.*;
import java.util.*;

/**
 * Resolver of the built-in quick ranges of the Date field calendar (Bug #85437).
 * <p>
 * A quick range is stored as its built-in id (the token) and resolved against the server's
 * "today": the current day of the server JVM's default time zone, never the browser's. The
 * clock and the zone are injectable so that tests can fix them.
 */
public final class CalendarQuickRange {
   public static final String TODAY = "today";
   public static final String YESTERDAY = "yesterday";
   public static final String LAST_7_DAYS = "last7days";
   public static final String LAST_28_DAYS = "last28days";
   public static final String LAST_30_DAYS = "last30days";
   public static final String THIS_MONTH = "thisMonth";
   public static final String LAST_MONTH = "lastMonth";
   public static final String THIS_YEAR = "thisYear";

   /**
    * The built-in ids in their display order.
    */
   public static final List<String> BUILT_INS = List.of(
      TODAY, YESTERDAY, LAST_7_DAYS, LAST_28_DAYS, LAST_30_DAYS, THIS_MONTH, LAST_MONTH,
      THIS_YEAR);

   /**
    * A resolved range, both ends inclusive.
    */
   public record DateRange(LocalDate from, LocalDate to) {
      /**
       * The two ends as calendar day tokens ("d2024-8-1", month zero-based).
       */
      public String[] toTokens() {
         return new String[] { toToken(from), toToken(to) };
      }
   }

   /**
    * Create a resolver on the system clock and the server JVM's default zone (read on every
    * call, so a change of the default zone is honored).
    */
   public CalendarQuickRange() {
      this(Clock.systemUTC(), null);
   }

   /**
    * Create a resolver on the specified clock, in the zone of the clock.
    */
   public CalendarQuickRange(Clock clock) {
      this(clock, clock.getZone());
   }

   /**
    * Create a resolver.
    *
    * @param clock the clock that tells the instant.
    * @param zone  the zone in which "today" is taken, null for the server JVM's default zone.
    */
   public CalendarQuickRange(Clock clock, ZoneId zone) {
      this.clock = Objects.requireNonNull(clock);
      this.zone = zone;
   }

   /**
    * Get the resolver the server uses (system clock and zone, unless a test replaced the
    * clock with {@link #setClockForTesting(Clock)}).
    */
   public static CalendarQuickRange current() {
      Clock clock = testClock;
      return clock == null ? new CalendarQuickRange() : new CalendarQuickRange(clock, null);
   }

   /**
    * Replace the clock of {@link #current()}. For tests only, null restores the system clock.
    * With a replaced clock the zone is still the server JVM's default zone, so also set
    * {@link TimeZone#setDefault(TimeZone)} to fix it.
    */
   public static void setClockForTesting(Clock clock) {
      testClock = clock;
   }

   /**
    * Get the server's today.
    */
   public LocalDate today() {
      ZoneId z = zone == null ? ZoneId.systemDefault() : zone;
      return LocalDate.now(clock.withZone(z));
   }

   /**
    * Resolve a quick range.
    *
    * @param idOrLabel a built-in id or its English label (case is ignored).
    *
    * @return the range, or empty when the value is not a built-in.
    */
   public Optional<DateRange> resolve(String idOrLabel) {
      String id = toId(idOrLabel);

      if(id == null) {
         return Optional.empty();
      }

      LocalDate today = today();

      switch(id) {
      case TODAY:
         return range(today, today);
      case YESTERDAY:
         return range(today.minusDays(1), today.minusDays(1));
      case LAST_7_DAYS:
         return range(today.minusDays(7), today.minusDays(1));
      case LAST_28_DAYS:
         return range(today.minusDays(28), today.minusDays(1));
      case LAST_30_DAYS:
         return range(today.minusDays(30), today.minusDays(1));
      case THIS_MONTH:
         return range(today.withDayOfMonth(1), today);
      case LAST_MONTH:
         YearMonth last = YearMonth.from(today).minusMonths(1);
         return range(last.atDay(1), last.atEndOfMonth());
      case THIS_YEAR:
         return range(today.withDayOfYear(1), today);
      default:
         return Optional.empty();
      }
   }

   private static Optional<DateRange> range(LocalDate from, LocalDate to) {
      return Optional.of(new DateRange(from, to));
   }

   /**
    * Convert a built-in id or English label to the id.
    *
    * @return the id, or null when the value is neither (a label is only accepted here, a stored
    *         token must be an id: see {@link #isBuiltIn(String)}).
    */
   public static String toId(String idOrLabel) {
      if(idOrLabel == null) {
         return null;
      }

      String value = idOrLabel.trim();

      for(String id : BUILT_INS) {
         if(id.equalsIgnoreCase(value) || labelOf(id).equalsIgnoreCase(value)) {
            return id;
         }
      }

      return null;
   }

   /**
    * Check if a token is exactly a built-in id.
    */
   public static boolean isBuiltIn(String id) {
      return id != null && BUILT_INS.contains(id);
   }

   /**
    * Get the English label of a built-in id ("last7days" is "Last 7 days"). This is the key of
    * the localized message in srinter.properties, and what a script may assign.
    */
   public static String labelOf(String id) {
      switch(id) {
      case TODAY: return "Today";
      case YESTERDAY: return "Yesterday";
      case LAST_7_DAYS: return "Last 7 days";
      case LAST_28_DAYS: return "Last 28 days";
      case LAST_30_DAYS: return "Last 30 days";
      case THIS_MONTH: return "This month";
      case LAST_MONTH: return "Last month";
      case THIS_YEAR: return "This year";
      default: return id;
      }
   }

   /**
    * Make a calendar day token, "d" + year + "-" + zero-based month + "-" + day.
    */
   public static String toToken(LocalDate date) {
      return "d" + date.getYear() + "-" + (date.getMonthValue() - 1) + "-" +
         date.getDayOfMonth();
   }

   /**
    * Parse a calendar day token ("d2024-8-1" is 1 Sep 2024).
    *
    * @return the day, or null when the value is not a day token.
    */
   public static LocalDate parseToken(String token) {
      if(token == null || token.length() < 6 || token.charAt(0) != 'd') {
         return null;
      }

      return parseDay(token.substring(1));
   }

   /**
    * Parse a day written like a calendar range limit ("2024-8-1", month zero-based).
    *
    * @return the day, or null when the value is not a day.
    */
   public static LocalDate parseDay(String value) {
      if(value == null) {
         return null;
      }

      String[] parts = value.split("-");

      if(parts.length != 3) {
         return null;
      }

      try {
         int year = Integer.parseInt(parts[0].trim());
         int month = Integer.parseInt(parts[1].trim());
         int day = Integer.parseInt(parts[2].trim());
         return LocalDate.of(year, month + 1, day);
      }
      catch(Exception ex) {
         return null;
      }
   }

   private final Clock clock;
   private final ZoneId zone;
   private static volatile Clock testClock;
}
