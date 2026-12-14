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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DrillFilterInfo;
import inetsoft.web.viewsheet.event.VSClearInteractionEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.springframework.stereotype.Service;

import java.security.Principal;

@Service
@ClusterProxy
public class VSClearInteractionService {
   public VSClearInteractionService(CoreLifecycleService coreLifecycleService,
                                    ViewsheetService viewsheetService)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.viewsheetService = viewsheetService;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void eventHandler(@ClusterProxyKey String runtimeId, VSClearInteractionEvent event,
                            String linkUri, Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);

      if(rvs == null || !"drill".equals(event.getKind())) {
         return null;
      }

      if(clearDrillFilters(rvs)) {
         final ChangedAssemblyList clist =
            coreLifecycleService.createList(true, dispatcher, rvs, linkUri);
         coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
                                               false, false, true, clist);
      }

      return null;
   }

   /**
    * Returns every chart and crosstab that carries a drill filter to its authored binding and
    * drops the filter. A drill replaces the drilled field as well as filtering, so removing the
    * conditions alone would leave a chart showing the lower level unfiltered; the binding is
    * therefore taken back from the viewsheet as it was opened.
    *
    * @return true if anything was cleared.
    */
   private boolean clearDrillFilters(RuntimeViewsheet rvs) {
      Viewsheet vs = rvs.getViewsheet();
      Viewsheet original = rvs.getOriginalViewsheet();
      boolean cleared = false;

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(!(assembly instanceof DrillFilterVSAssembly) ||
            !((DrillFilterVSAssembly) assembly).hasDrillFilter())
         {
            continue;
         }

         VSAssembly authored = original == null ? null :
            original.getAssembly(((VSAssembly) assembly).getAbsoluteName());

         if(assembly instanceof ChartVSAssembly) {
            ChartVSAssembly chart = (ChartVSAssembly) assembly;

            if(authored instanceof ChartVSAssembly) {
               chart.getChartInfo().setVSChartInfo(
                  ((ChartVSAssembly) authored).getVSChartInfo().clone());
            }

            chart.getChartInfo().setDrillFilterInfo(new DrillFilterInfo());
            chart.getVSChartInfo().clearRuntime();
            cleared = true;
         }
         else if(assembly instanceof CrosstabVSAssembly) {
            CrosstabVSAssembly crosstab = (CrosstabVSAssembly) assembly;

            if(authored instanceof CrosstabVSAssembly) {
               crosstab.setVSCrosstabInfo(
                  (VSCrosstabInfo) ((CrosstabVSAssembly) authored).getVSCrosstabInfo().clone());
            }

            ((CrosstabVSAssemblyInfo) crosstab.getInfo()).setDrillFilterInfo(new DrillFilterInfo());
            cleared = true;
         }
      }

      return cleared;
   }

   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService viewsheetService;
}
