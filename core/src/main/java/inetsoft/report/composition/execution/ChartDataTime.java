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

import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.DataTime;
import inetsoft.uql.viewsheet.internal.richtitle.TitleFooter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells a chart when the data it draws was read, for the time in its footer.
 */
public final class ChartDataTime {
   private ChartDataTime() {
   }

   /**
    * Record on a chart when the data of its plot was read. Only a chart whose footer shows the
    * time gets one. It never reads data.
    * @param box the sandbox of the chart's viewsheet or of one it is embedded in.
    * @param info the chart, or null.
    */
   public static void record(ViewsheetSandbox box, ChartVSAssemblyInfo info) {
      if(box == null || info == null || !info.isFooterActive() ||
         !TitleFooter.isTimed(info.getFooter()))
      {
         return;
      }

      Viewsheet vs = info.getViewsheet();

      if(vs != null && vs != box.getViewsheet() && vs.isEmbedded()) {
         box = box.getSandbox(vs.getAbsoluteName());
      }

      info.setDataTime(box == null ? DataTime.NONE : box.getChartDataTime(info.getName()));
   }

   /**
    * Record as {@link #record(ViewsheetSandbox, ChartVSAssemblyInfo)} on a chart found by name.
    * @param name the name of the chart in the sandbox's viewsheet.
    */
   public static void record(ViewsheetSandbox box, String name) {
      Viewsheet vs = box == null ? null : box.getViewsheet();

      if(vs != null && vs.getAssembly(name) instanceof ChartVSAssembly chart) {
         record(box, chart.getChartInfo());
      }
   }

   /**
    * Look up when the data just fetched for an assembly was read, which can be before the fetch.
    */
   static DataTime read(VSAssembly assembly, AssetQuerySandbox wbox) {
      try {
         DataFreshnessTracker.Fetch fetch = DataFreshnessTracker.of(assembly, wbox);
         return fetch == null ? DataTime.NONE : DataTime.of(fetch.time());
      }
      // the chart draws without its time
      catch(RuntimeException ex) {
         LOG.warn("Failed to find when the data of {} was read", assembly.getAbsoluteName(), ex);
         return DataTime.NONE;
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ChartDataTime.class);
}
