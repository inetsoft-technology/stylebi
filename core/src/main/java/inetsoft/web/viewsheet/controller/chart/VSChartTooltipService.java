/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.viewsheet.controller.chart;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.GroupedThread;
import inetsoft.util.ThreadContext;
import inetsoft.web.graph.model.ChartTooltipModel;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import org.springframework.stereotype.Service;

import java.security.Principal;

/**
 * Creates the tooltip of one point of a large chart when the point is hovered. The chart areas of
 * a chart with more points than graph.tooltip.lazy.threshold are created without the tooltips
 * (see PlotArea.getLazyToolTip).
 */
@Service
@ClusterProxy
public class VSChartTooltipService {
   public VSChartTooltipService(ViewsheetService viewsheetService) {
      this.viewsheetService = viewsheetService;
   }

   /**
    * Get the tooltip of a point.
    *
    * @param runtimeId the runtime viewsheet id.
    * @param chartName the chart name.
    * @param version   the version of the graph the chart areas were created from
    *                  (SetChartAreasCommand.tipVersion).
    * @param tipKey    the key of the region.
    * @param tipSub    the index of the value label of the point, or -1.
    *
    * @return the tooltip, which is empty if the graph is not available any more (the tooltip is
    * never created from a new graph), or stale if it has been replaced by another graph.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ChartTooltipModel getTooltip(@ClusterProxyKey String runtimeId, String chartName,
                                       long version, int tipKey, int tipSub, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(
         runtimeId, principal, () -> getTooltip0(runtimeId, chartName, version, tipKey, tipSub,
                                                 principal));
   }

   ChartTooltipModel getTooltip0(String runtimeId, String chartName, long version,
                                         int tipKey, int tipSub, Principal principal)
      throws Exception
   {
      VSChartEvent event = new VSChartEvent();
      event.setChartName(chartName);
      VSChartControllerService.VSChartStateInfo state =
         VSChartControllerService.VSChartStateInfo.createChartState(
            event, viewsheetService, principal, runtimeId, true);

      if(state == null) {
         return NONE;
      }

      if(principal instanceof SRPrincipal) {
         ThreadContext.setLocale(((SRPrincipal) principal).getLocale());
      }

      ViewsheetSandbox box = state.getViewsheetSandbox();
      String absoluteName = state.getAssembly().getAbsoluteName();
      Principal ouser = GroupedThread.applyGroupedThread(groupedThread -> {
         Principal threadPrincipal = groupedThread.getPrincipal();
         groupedThread.setPrincipal(principal);
         return threadPrincipal;
      });

      try {
         box.lockRead();

         try {
            // never creates a graph: if it is gone, there is no tooltip
            VGraphPair pair = box.peekVGraphPair(absoluteName);

            if(pair == null || !pair.isCompleted() || pair.isCancelled() || pair.isFailed()) {
               return NONE;
            }

            if(pair.getVersion() != version) {
               return new ChartTooltipModel(null, true);
            }

            return new ChartTooltipModel(
               pair.getLazyToolTip(state.getChartInfo(), absoluteName, tipKey, tipSub), false);
         }
         finally {
            box.unlockRead();
         }
      }
      finally {
         GroupedThread.withGroupedThread(groupedThread -> groupedThread.setPrincipal(ouser));
      }
   }

   private static final ChartTooltipModel NONE = new ChartTooltipModel(null, false);
   private final ViewsheetService viewsheetService;
}
