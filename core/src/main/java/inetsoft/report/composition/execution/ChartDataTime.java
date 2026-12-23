/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.DataTime;
import inetsoft.uql.viewsheet.internal.richtitle.TitleFooter;

/**
 * Tells a chart when the data it draws was read, for the time in its footer.
 */
public final class ChartDataTime {
   private ChartDataTime() {
   }

   /**
    * Record on a chart when the data of its plot was read. Only a chart whose footer shows the
    * time gets one. It never reads data.
    * @param pair the chart's plot; a cancelled one or one without its data yet is ignored.
    * @param info the chart, or null.
    */
   public static void record(VGraphPair pair, ChartVSAssemblyInfo info) {
      DataTime time = pair == null || pair.isCancelled() ? null : pair.getDataTime();

      if(time != null && info != null && info.isFooterActive() &&
         TitleFooter.isTimed(info.getFooter()))
      {
         info.setDataTime(time);
      }
   }
}
