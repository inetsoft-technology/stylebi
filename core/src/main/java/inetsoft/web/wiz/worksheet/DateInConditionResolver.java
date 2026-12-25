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
package inetsoft.web.wiz.worksheet;

import inetsoft.uql.XCondition;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.DateCondition;
import inetsoft.uql.asset.DateRangeAssembly;
import inetsoft.uql.asset.Worksheet;

/**
 * Resolves the named range of a {@code DATE_IN} clause -- a label such as {@code "Last month"} --
 * into the {@link XCondition} that actually carries date-range semantics. This is the single
 * resolver every Wiz writer of a {@code DATE_IN} condition goes through (the Wiz composer tools,
 * {@code /ws/table}, generate-ws pre-filters and viewsheet binding conditions), so a label is
 * never stored as a plain string.
 *
 * <p>A plain string value is not safe to store: {@code Condition.parseConditionValue} converts it
 * to a timestamp on every XML read, so a persisted {@code "Last year"} reads back as the moment
 * the worksheet was loaded. A {@link DateCondition} is not a {@code Condition}; it persists only
 * its name and keeps its relative meaning on every read.
 *
 * <p>Resolution mirrors {@code ConditionUtil.fromModelToConditionList}'s {@code DATE_IN} branch:
 * the built-in ranges from {@code dateConditions.xml}
 * ({@link DateCondition#getBuiltinDateConditions()}) are tried first by case-insensitive name,
 * then a worksheet-level {@link DateRangeAssembly} of that name. An unknown name fails loud;
 * {@code Condition.toSqlCondition(boolean, String)} would otherwise silently return a hardcoded
 * range for any unmatched name.
 */
public final class DateInConditionResolver {
   private DateInConditionResolver() {
   }

   /**
    * @param ws    the worksheet to check for a matching {@link DateRangeAssembly}; may be
    *              {@code null} if no worksheet is available, in which case only built-in ranges
    *              are checked
    * @param value the named range, e.g. {@code "Last month"}
    *
    * @return a clone of the matching date condition; the caller may set its negation.
    *
    * @throws IllegalArgumentException if {@code value} is blank or matches neither a built-in
    *                                  range nor a worksheet {@link DateRangeAssembly}
    */
   public static XCondition resolve(Worksheet ws, String value) {
      if(value == null || value.isBlank()) {
         throw new IllegalArgumentException(
            "'date_in' needs a value naming a built-in range (e.g. \"Last month\") or a worksheet " +
            "date-range assembly -- call list_condition_date_ranges for the exact names.");
      }

      for(DateCondition dc : DateCondition.getBuiltinDateConditions()) {
         if(dc.getName().equalsIgnoreCase(value)) {
            return dc.clone();
         }
      }

      if(ws != null) {
         if(ws.getAssembly(value) instanceof DateRangeAssembly dra) {
            return dra.getDateRange().clone();
         }

         // fall back to a case-insensitive scan only when no assembly is named exactly
         // value, so two assemblies differing only by case never shadow the one the
         // caller actually named -- mirrors ConditionUtil.fromModelToConditionList's
         // DATE_IN branch
         for(Assembly assembly : ws.getAssemblies()) {
            if(assembly instanceof DateRangeAssembly dra && assembly.getName().equalsIgnoreCase(value)) {
               return dra.getDateRange().clone();
            }
         }
      }

      throw new IllegalArgumentException(
         "'" + value + "' is not a known date range. Call list_condition_date_ranges for the exact " +
         "built-in names (e.g. \"Last month\"), or name a worksheet date-range assembly.");
   }
}
