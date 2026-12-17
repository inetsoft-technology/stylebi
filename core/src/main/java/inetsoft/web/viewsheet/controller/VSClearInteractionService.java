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
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DrillFilterInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.web.viewsheet.event.VSClearInteractionEvent;
import inetsoft.web.viewsheet.handler.VSDrillHandler;
import inetsoft.web.viewsheet.model.VSActiveStates;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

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

      Cleared cleared = clearDrillFilters(rvs);

      if(cleared.any) {
         // clearing changes only the assemblies on the sources of the filters and levels it
         // removed (the engine applies a drill filter by source), so only those are processed
         Set<String> names = cleared.narrow ?
            VSDrillHandler.getAssembliesOnSources(rvs.getViewsheet(), cleared.sources) :
            Set.of();
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(!names.isEmpty() && box.isPresent()) {
            box.get().lockRead();

            try {
               coreLifecycleService.execute(rvs, names.iterator().next(), linkUri, names,
                                            VSAssembly.INPUT_DATA_CHANGED, dispatcher);
            }
            finally {
               box.get().unlockRead();
            }
         }
         else {
            final ChangedAssemblyList clist =
               coreLifecycleService.createList(true, dispatcher, rvs, linkUri);
            coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
                                                  false, false, true, clist);
         }
      }

      return null;
   }

   /**
    * Returns every chart and crosstab that carries a drill filter to its authored binding and
    * drops the filter. A drill replaces the drilled field as well as filtering, so removing the
    * conditions alone would leave a chart showing the lower level unfiltered; the binding is
    * therefore taken back from the viewsheet as it was opened. The filter is kept on the
    * component that was drilled, but the drill also replaced the field of every other drill
    * enabled chart and crosstab over the same source (see VSDrillHandler), and those carry no
    * filter, so they are restored too.
    *
    * @return what was cleared, and the sources it was on.
    */
   private Cleared clearDrillFilters(RuntimeViewsheet rvs) {
      Viewsheet vs = rvs.getViewsheet();
      Viewsheet original = rvs.getOriginalViewsheet();
      Set<String> sources = new HashSet<>();

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(assembly instanceof DrillFilterVSAssembly &&
            ((DrillFilterVSAssembly) assembly).hasDrillFilter())
         {
            sources.add(ConditionUtil.getAssemblySource(assembly));
         }
      }

      Cleared cleared = new Cleared();
      cleared.sources.addAll(sources);

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(!(assembly instanceof DrillFilterVSAssembly)) {
            continue;
         }

         boolean filtered = ((DrillFilterVSAssembly) assembly).hasDrillFilter();

         // a level change without a filter (drill up from the top)
         DrillFilterInfo info = DrillFilterInfo.of(assembly);
         boolean levelChanged = info != null && info.getBaseBinding() != null &&
            VSActiveStates.levelText(info.getBaseBinding(), assembly instanceof ChartVSAssembly ?
               ((ChartVSAssembly) assembly).getVSChartInfo() :
               ((CrosstabVSAssembly) assembly).getVSCrosstabInfo()) != null;

         // an assembly drilled along with a filtered one, over the same source
         if(!filtered && !levelChanged &&
            (!sources.contains(ConditionUtil.getAssemblySource(assembly)) ||
            ConditionUtil.getAssemblySource(assembly) == null ||
            !isDrillEnabled((DrillFilterVSAssembly) assembly)))
         {
            continue;
         }

         VSAssembly authored = original == null ? null :
            original.getAssembly(((VSAssembly) assembly).getAbsoluteName());

         if(assembly instanceof ChartVSAssembly) {
            ChartVSAssembly chart = (ChartVSAssembly) assembly;

            // the binding from before the drill; the authored one only when it was not recorded
            // (the runtime date level is not part of the authored copy)
            Object base = chart.getChartInfo().getDrillFilterInfo().getBaseBinding();

            if(base instanceof VSChartInfo) {
               chart.getChartInfo().setVSChartInfo((VSChartInfo) ((VSChartInfo) base).clone());
            }
            else if(authored instanceof ChartVSAssembly) {
               chart.getChartInfo().setVSChartInfo(
                  ((ChartVSAssembly) authored).getVSChartInfo().clone());
            }

            chart.getChartInfo().setDrillFilterInfo(new DrillFilterInfo());
            chart.getVSChartInfo().clearRuntime();
            cleared.add(assembly);
         }
         else if(assembly instanceof CrosstabVSAssembly) {
            CrosstabVSAssembly crosstab = (CrosstabVSAssembly) assembly;

            Object base =
               ((CrosstabVSAssemblyInfo) crosstab.getInfo()).getDrillFilterInfo().getBaseBinding();

            if(base instanceof VSCrosstabInfo) {
               crosstab.setVSCrosstabInfo((VSCrosstabInfo) ((VSCrosstabInfo) base).clone());
            }
            else if(authored instanceof CrosstabVSAssembly) {
               crosstab.setVSCrosstabInfo(
                  (VSCrosstabInfo) ((CrosstabVSAssembly) authored).getVSCrosstabInfo().clone());
            }

            ((CrosstabVSAssemblyInfo) crosstab.getInfo()).setDrillFilterInfo(new DrillFilterInfo());
            cleared.add(assembly);
         }
      }

      return cleared;
   }

   /** What clearing the drill filters changed. */
   private static final class Cleared {
      void add(Assembly assembly) {
         any = true;
         String source = ConditionUtil.getAssemblySource(assembly);

         // a component of an embedded viewsheet, or one without a source, can't be narrowed
         if(source == null || ((VSAssembly) assembly).getAbsoluteName().indexOf('.') >= 0) {
            narrow = false;
         }
         else {
            sources.add(source);
         }
      }

      boolean any;
      boolean narrow = true;
      final Set<String> sources = new HashSet<>();
   }

   /** Whether the component follows drills of others; same rule as VSDrillHandler. */
   private static boolean isDrillEnabled(DrillFilterVSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      return !(info instanceof DataVSAssemblyInfo) || ((DataVSAssemblyInfo) info).isDrillEnabled();
   }

   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService viewsheetService;
}
