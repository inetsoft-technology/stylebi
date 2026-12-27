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
package inetsoft.report.io.viewsheet;

import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;

import java.awt.Dimension;
import java.awt.Point;

/**
 * Calendars for the export tests of the Date field (Bug #85437, G16): the same dates in a Date
 * field and in a Classic calendar, with a fixed selected date format so that the text does not
 * depend on the locale.
 */
public final class DateFieldExportFixture {
   private DateFieldExportFixture() {
   }

   /**
    * The text a Date range of 10 to 16 Sep 2024 is exported as.
    */
   public static final String RANGE_TEXT = "Sep 10, 2024 \u2013 Sep 16, 2024";

   /**
    * Create a calendar of 10 to 16 Sep 2024 in a viewsheet.
    *
    * @param dateField true for a Date field, false for a Classic calendar.
    * @param token     the quick range token the dates came from, or null for a hand pick.
    * @param showType  the stored Show as value.
    */
   public static CalendarVSAssembly calendar(Viewsheet vs, boolean dateField, String token,
                                             int showType)
   {
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, dateField ? "Field1" : "Classic1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      calendar.initDefaultFormat();
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setShowTypeValue(showType);
      info.setSelectedDateFormat("MMM d, yyyy");
      info.setPixelOffset(new Point(10, 10));
      info.setPixelSize(new Dimension(300, 26));
      vs.addAssembly(calendar);

      if(dateField) {
         info.setDateControlValue("field");

         if(token != null) {
            info.setQuickRangeBuiltInsValue(null);
            info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);
            info.setQuickRangeToken(token);
         }
         else {
            info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);
         }
      }
      else {
         info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);
      }

      return calendar;
   }
}
