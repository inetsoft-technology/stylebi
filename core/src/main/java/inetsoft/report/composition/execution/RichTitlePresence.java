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

import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Whether the series that the runs of a rich title follow are in a chart.
 */
final class RichTitlePresence {
   private RichTitlePresence() {
   }

   /**
    * @return true if some run needs to know whether its series is present.
    */
   static boolean needsPresence(RichTitle rt) {
      if(rt == null) {
         return false;
      }

      for(TitleRun run : rt.getRuns()) {
         if(needsPresence(run)) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return true for a run that follows a series and hides when empty, except an info symbol,
    *         which hides on its tooltip only.
    */
   static boolean needsPresence(TitleRun run) {
      return run.getSeries() != null && run.isHideWhenEmpty() &&
         !(run instanceof SymbolRun symbol && symbol.getShape() == SymbolShape.INFO);
   }

   /**
    * @return TRUE for a measure the chart binds, or a value in the field's column of the data;
    *         FALSE otherwise, also when the data has no such column; null for a value when
    *         there is no data.
    */
   static Boolean present(SeriesKey key, VSChartInfo cinfo, DataSet data) {
      if(key.isMeasure()) {
         return cinfo != null && isBound(key.getAggregate(), cinfo);
      }

      if(data == null) {
         return null;
      }

      return contains(data, key.getField(), key.getValue());
   }

   private static boolean isBound(String aggregate, VSChartInfo cinfo) {
      for(VSDataRef ref : cinfo.getAggregateRefs()) {
         // date comparison renames a runtime measure, the key keeps its own name
         if(ref != null && (aggregate.equals(ref.getFullName()) ||
                            aggregate.equals(SeriesNames.designName(ref))))
         {
            return true;
         }
      }

      return false;
   }

   private static boolean contains(DataSet data, String field, String value) {
      int col = data.indexOfHeader(field);

      if(col < 0) {
         return false;
      }

      int rows = data.getRowCount();

      for(int row = 0; row < rows; row++) {
         if(value.equals(SeriesKey.text(data.getData(col, row)))) {
            return true;
         }
      }

      return false;
   }

   // presence updates the sandbox began, read by tests
   static final AtomicInteger updates = new AtomicInteger();
}
