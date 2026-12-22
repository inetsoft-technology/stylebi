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
package inetsoft.report.lens;

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DataSetFilter;
import inetsoft.graph.data.PairsDataSet;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.uql.XTable;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds failed-query fallback data in a lens chain. When a live query fails, the query engine
 * substitutes design-time sample data instead of erroring; callers that must not present that
 * data as real query results use this class to detect it and surface the failure.
 */
public final class FailedQueryInspector {
   private FailedQueryInspector() {
   }

   /**
    * Throws if the lens chain contains failed-query fallback data. When a live query fails
    * (e.g. a computed-column expression that is invalid SQL for the data source), AssetQuery
    * substitutes design-time sample data instead of erroring, and the chart path replaces
    * that meta table with generated sample rows (name1/999.99). A caller that reads the data
    * must surface the failure instead of returning fabricated rows as if they were real query
    * results.
    *
    * @param wrapExpressionError when true, throw the expression-specific {@link #failedQueryError}
    *        message (the default for chart/binding callers); when false, throw the raw underlying
    *        cause instead, for callers surfacing failures on non-expression tables (e.g. a raw SQL
    *        query table) where the "check the expression columns" advice would mislead.
    */
   public static void checkFailedQuery(XTable lens, boolean wrapExpressionError) {
      if(lens == null) {
         return;
      }

      String cause = findFailedQueryCause(lens);

      if(cause != null) {
         throw new IllegalArgumentException(
            wrapExpressionError ? failedQueryError(cause)
               : (cause.isBlank() ? "Worksheet query failed." : cause));
      }
   }

   /**
    * The cause of the first failed-query fallback table anywhere in the lens chain: null when
    * none is found, an empty string when one is found but no cause was captured. Looks through
    * table and crosstab filter wrappers.
    */
   public static String findFailedQueryCause(XTable lens) {
      if(lens == null) {
         return null;
      }

      List<XTable> allTables = new ArrayList<>();
      Util.listNestedTable(lens, XTable.class, allTables);

      for(XTable t : allTables) {
         String cause = failedQueryCause(t);

         if(cause != null) {
            return cause;
         }
      }

      return null;
   }

   /**
    * Detect a failed-query table and return its underlying cause. Two signals, depending on the
    * path: the worksheet/table path surfaces the raw design meta table (isFailedQueryDefault);
    * the chart path replaces it with generated sample data carrying FAILED_QUERY_PROPERTY (see
    * ChartVSAQuery). Returns null when the table is not a failed query, an empty string when it
    * failed but no specific cause was captured, or the cause message (e.g. the JDBC/SQL error).
    */
   static String failedQueryCause(XTable t) {
      if(t instanceof XNodeMetaTable meta && meta.isFailedQueryDefault()) {
         String cause = meta.getFailedQueryMessage();
         return cause == null ? "" : cause;
      }

      if(t instanceof AbstractTableLens atl) {
         Object prop = atl.getProperty(XNodeMetaTable.FAILED_QUERY_PROPERTY);

         if(prop != null) {
            // The property value carries the real cause; "true" is the legacy bare flag.
            return prop instanceof String s && !"true".equals(s) && !s.isBlank() ? s : "";
         }
      }

      return null;
   }

   /**
    * Compose the user-facing failed-query error, appending the underlying data-source cause
    * (e.g. "column X does not exist") when known so the caller can fix the real problem instead
    * of guessing at expression columns.
    */
   static String failedQueryError(String cause) {
      String message =
         "Worksheet query failed — a computed-column expression or filter is invalid " +
         "for the data source. Check the worksheet's expression columns.";

      if(cause != null && !cause.isBlank()) {
         message += " (cause: " + cause + ")";
      }

      return message;
   }

   /** Unwraps dataset wrappers (pair/filter chains) to reach the underlying aggregated data. */
   public static DataSet unwrapDataSet(DataSet dset) {
      while(true) {
         if(dset instanceof VSDataSet) {
            return dset;
         }
         else if(dset instanceof PairsDataSet) {
            dset = ((PairsDataSet) dset).getDataSet();
         }
         else if(dset instanceof DataSetFilter) {
            dset = ((DataSetFilter) dset).getDataSet();
         }
         else {
            return dset;
         }
      }
   }
}
