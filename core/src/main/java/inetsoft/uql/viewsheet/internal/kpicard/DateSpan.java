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
import java.util.Objects;

/**
 * A range of dates in the server's time zone.
 *
 * @param start the first instant.
 * @param end   the end, exclusive.
 */
public record DateSpan(LocalDateTime start, LocalDateTime end) {
   public DateSpan {
      Objects.requireNonNull(start);
      Objects.requireNonNull(end);

      if(!start.isBefore(end)) {
         throw new IllegalArgumentException("Empty range: " + start + " to " + end);
      }
   }

   /**
    * Create a range of whole days, both included.
    */
   public static DateSpan ofDays(LocalDate first, LocalDate last) {
      return new DateSpan(first.atStartOfDay(), last.plusDays(1).atStartOfDay());
   }

   /**
    * Get the day that holds the start.
    */
   public LocalDate firstDay() {
      return start.toLocalDate();
   }

   /**
    * Get the day that holds the last instant.
    */
   public LocalDate lastDay() {
      return end.minusNanos(1).toLocalDate();
   }

   /**
    * Check if the range begins and ends with a calendar month.
    */
   public boolean isWholeMonths() {
      return isMonthStart(start) && isMonthStart(end);
   }

   public boolean overlaps(DateSpan span) {
      return start.isBefore(span.end) && span.start.isBefore(end);
   }

   public boolean contains(DateSpan span) {
      return !span.start.isBefore(start) && !span.end.isAfter(end);
   }

   static boolean isMidnight(LocalDateTime time) {
      return time.toLocalTime().equals(LocalTime.MIDNIGHT);
   }

   private static boolean isMonthStart(LocalDateTime time) {
      return isMidnight(time) && time.getDayOfMonth() == 1;
   }
}
