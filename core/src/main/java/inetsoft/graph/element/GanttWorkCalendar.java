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
package inetsoft.graph.element;

import java.time.LocalDate;

/**
 * Working-day arithmetic for the Gantt critical path. The working week is Monday to Friday;
 * a weekend date counts as the next working day.
 */
public final class GanttWorkCalendar {
   private GanttWorkCalendar() {
   }

   /**
    * Moves a Saturday or Sunday to the next Monday.
    */
   public static LocalDate adjust(LocalDate d) {
      return switch(d.getDayOfWeek()) {
         case SATURDAY -> d.plusDays(2);
         case SUNDAY -> d.plusDays(1);
         default -> d;
      };
   }

   /**
    * Adds working days (negative to subtract); the start is adjusted first.
    */
   public static LocalDate addWorkingDays(LocalDate d, int n) {
      return fromIndex(index(adjust(d)) + n);
   }

   /**
    * Gets the number of working-day steps from one date to another (both adjusted),
    * negative when the second is earlier.
    */
   public static int workingDaysBetween(LocalDate from, LocalDate to) {
      return (int) (index(adjust(to)) - index(adjust(from)));
   }

   // the number of working days since a reference Monday (epoch day -3)
   private static long index(LocalDate d) {
      long days = d.toEpochDay() + 3;
      return Math.floorDiv(days, 7) * 5 + Math.floorMod(days, 7);
   }

   private static LocalDate fromIndex(long index) {
      return LocalDate.ofEpochDay(Math.floorDiv(index, 5) * 7 + Math.floorMod(index, 5) - 3);
   }
}
