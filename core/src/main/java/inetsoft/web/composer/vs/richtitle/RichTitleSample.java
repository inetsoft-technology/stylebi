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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.Util;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.Viewsheet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Tells whether a chart's data in the composer was cut at the design sample size.
 */
public final class RichTitleSample {
   private RichTitleSample() {
   }

   /**
    * @return true only when the chart's own data, as the composer queried it, was cut at the
    *         worksheet's design sample size.
    */
   public static boolean isCut(ViewsheetSandbox box, String chartName) {
      // the viewer queries every row
      if(box == null || chartName == null || box.getMode() == Viewsheet.SHEET_RUNTIME_MODE) {
         return false;
      }

      try {
         Worksheet ws = box.getWorksheet();
         int sample = ws == null ? 0 : ws.getWorksheetInfo().getDesignMaxRows();

         if(sample <= 0) {
            return false;
         }

         // only data already queried; a cold cache runs no query here
         Object data = box.getData(chartName, false, DataMap.NORMAL);
         XTable table = data instanceof VSDataSet ? ((VSDataSet) data).getTable() :
            data instanceof XTable ? (XTable) data : null;
         return isCut(table, sample);
      }
      catch(Exception ex) {
         LOG.debug("Failed to check whether the data of {} is a sample", chartName, ex);
         return false;
      }
   }

   /**
    * Checks a table's row limits as the viewer's row limit warning does. Only a limit equal to
    * the sample size counts; a smaller one is the author's or the server's, kept in the viewer.
    */
   static boolean isCut(XTable table, int sampleRows) {
      if(table == null || sampleRows <= 0) {
         return false;
      }

      table.moreRows(XTable.EOT);

      if(Util.getAppliedMaxRows(table) == sampleRows) {
         return true;
      }

      // a limit pushed into the query, cut when the rows reached it
      Map<?, ?> hints = Util.getHintBasedMaxRow(table);
      Object hint = hints == null ? null : hints.get(Util.HINT_MAX_ROW_KEY);

      return hint instanceof Number && ((Number) hint).intValue() == sampleRows &&
         table.getRowCount() - table.getHeaderRowCount() >= sampleRows;
   }

   private static final Logger LOG = LoggerFactory.getLogger(RichTitleSample.class);
}
