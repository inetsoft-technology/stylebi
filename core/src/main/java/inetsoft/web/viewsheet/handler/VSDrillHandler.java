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
package inetsoft.web.viewsheet.handler;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.uql.XCube;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.viewsheet.model.DrillFilterAction;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.*;

@Component
public class VSDrillHandler {

   @Autowired
   public VSDrillHandler(List<DrillHandler> drillHandlers,
                         ViewsheetService viewsheetService,
                         CoreLifecycleService coreLifecycleService,
                         VSBindingService bfactory)
   {
      this.drillHandlers = drillHandlers;
      this.viewsheetService = viewsheetService;
      this.coreLifecycleService = coreLifecycleService;
      this.bfactory = bfactory;
   }

   public void processDrillAction(String runtimeId, DrillFilterAction drillFilterAction,
                                  CommandDispatcher dispatcher, String linkUri,
                                  Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly vsAssembly = vs.getAssembly(drillFilterAction.getAssemblyName());

      if(!(vsAssembly instanceof DrillFilterVSAssembly)) {
         return;
      }

      if(vsAssembly.getVSAssemblyInfo() instanceof DateCompareAbleAssemblyInfo) {
         DateCompareAbleAssemblyInfo compareAbleAssemblyInfo =
            (DateCompareAbleAssemblyInfo) vsAssembly.getVSAssemblyInfo();
         DateComparisonInfo comparisonInfo = DateComparisonUtil.getDateComparison(compareAbleAssemblyInfo, vs);

         if(comparisonInfo != null && compareAbleAssemblyInfo.supportDateComparison()) {
            return;
         }
      }

      DrillFilterVSAssembly targetAssembly = (DrillFilterVSAssembly) vsAssembly;

      List<String> fields = drillFilterAction.getFields();
      Map<String, Boolean> drillEnabled = new HashMap<>();

      // note1: fix state--(down: drill and +filter)-->city--(down: +filter)-->CA(city)--(up: should -filter)-->city
      fields.stream().forEach((field) -> {
         drillEnabled.put(field, !BaseDrillHandler.containsSelfFilter(targetAssembly, field));
      });

      // the sources whose filters were in force before the drill; a drill up can remove one
      final Set<String> sources = getDrillFilterSources(vs);

      // Remember what every component looks like before it is drilled, so that clearing the drill
      // returns to exactly that (including the runtime date level), not to the authored binding.
      recordBaseBindings(vs);

      DrillFilterInfo targetInfo = DrillFilterInfo.of(targetAssembly);

      if(targetInfo != null) {
         targetInfo.setDrillTarget(true);
      }

      // 1. First process filter of target assembly
      DrillHandler handler = getDrillHandle(targetAssembly);
      handler.processDrillFilter(targetAssembly, drillFilterAction, dispatcher, linkUri, principal);

      // 2. process drill (replacing field)
      // 2.1 Process drill action one by one.
      DrillFilterVSAssembly[] assemblies = Arrays.stream(vsAssembly.getViewsheet().getAssemblies())
         .filter(obj -> obj instanceof DrillFilterVSAssembly)
         .map(ass -> ((DrillFilterVSAssembly) ass))
         .filter(currentFilterAss -> {
            // a component with Enable Drilling off keeps its level; it is only filtered
            if(targetAssembly != currentFilterAss && !isDrillEnabled(currentFilterAss)) {
               return false;
            }

            if(targetAssembly != currentFilterAss) {
               XCube cube1 = targetAssembly.getXCube();
               XCube cube2 = currentFilterAss.getXCube();

               // if a user defined hierarchy exists, only drill other assemblies at
               // same time if the hierarchies are identical. otherwise the drill
               // paths will diverge and the drill-up would not work property. (42901)
               if(cube1 != null && cube2 != null) {
                  for(String field : drillEnabled.keySet()) {
                     DataRef dim = handler.getFieldByName(targetAssembly, field);

                     if(dim instanceof VSDimensionRef) {
                        DataRef next1 = VSUtil.getCubeNextLevelRef((VSDimensionRef) dim, cube1);
                        DataRef next2 = VSUtil.getCubeNextLevelRef((VSDimensionRef) dim, cube2);

                        if(!Objects.equals(next1, next2)) {
                           return false;
                        }
                     }
                  }
               }
               else if(cube1 != null || cube2 != null) {
                  XCube cube = cube1 != null ? cube1 : cube2;

                  for(String field : drillEnabled.keySet()) {
                     DataRef dim = null;

                     if(handler.isHandler(currentFilterAss)) {
                        dim = handler.getFieldByName(currentFilterAss, field);
                     }

                     // Don't drill when there is this field in the custom hierarchy,
                     // because this will cause confusion.
                     if(dim instanceof VSDimensionRef
                        && VSUtil.isCubeContainRef((VSDimensionRef) dim, cube))
                     {
                        return false;
                     }
                  }
               }
            }

            return true;
         })
         .toArray(DrillFilterVSAssembly[]::new);

      for(Map.Entry<String, Boolean> drillEnabledEntry: drillEnabled.entrySet()) {
         if(!drillEnabledEntry.getValue()) {
            continue;
         }

         // change fields to single
         drillFilterAction.setFields(Arrays.asList(drillEnabledEntry.getKey()));

         for(DrillFilterVSAssembly assembly : assemblies) {
            if(Objects.equals(inetsoft.uql.asset.internal.ConditionUtil.getAssemblySource(targetAssembly),
               ConditionUtil.getAssemblySource(assembly)))
            {

               CrosstabVSAssemblyInfo ocinfo = null;

               if(assembly instanceof CrosstabVSAssembly) {
                  ocinfo = (CrosstabVSAssemblyInfo) assembly.getVSAssemblyInfo().clone();
               }

               getDrillHandle(assembly).processDrillAction(
                  assembly, drillFilterAction, targetAssembly, dispatcher, linkUri, principal);

               if(ocinfo != null) {
                  TableHighlightAttr highlight =
                     ((CrosstabVSAssemblyInfo) assembly.getVSAssemblyInfo()).getHighlightAttr();

                  if(highlight != null) {
                     VSUtil.syncCrosstabPath((CrosstabVSAssembly) assembly, ocinfo, false, highlight.getHighlightMap());
                  }
               }
            }
         }
      }

      // 2.2 Finally refresh
      //send bindingCommand to refresh vs binding pane
      BindingModel binding = bfactory.createModel(targetAssembly);
      final SetVSBindingModelCommand bcommand = new SetVSBindingModelCommand(binding);
      dispatcher.sendCommand(bcommand);

      // refreshViewsheet is called in VSChartControllerService.complete(). no need to call explicitly.
      if(!(vsAssembly instanceof ChartVSAssembly)) {
         // the engine applies a drill filter by source, so only the assemblies on the sources of
         // the filters in force before or after the drill (and the drilled assembly's own) change
         sources.addAll(getDrillFilterSources(vs));
         String source = ConditionUtil.getAssemblySource(vsAssembly);
         String name = vsAssembly.getAbsoluteName();

         if(source != null) {
            sources.add(source);
         }

         Set<String> names = source == null || name.indexOf('.') >= 0 ?
            Set.of() : getAssembliesOnSources(vs, sources);
         refreshViewsheet(rvs, name, names, dispatcher, linkUri);
      }
   }

   /**
    * Records, on each chart and crosstab that has no drill filter yet, a copy of its binding.
    */
   private void recordBaseBindings(Viewsheet vs) {
      for(Assembly assembly : vs.getAssemblies(true)) {
         DrillFilterInfo info = DrillFilterInfo.of(assembly);

         // the first drill of a component fixes what clearing returns it to; later drills (and
         // drill ups that only change its level) must not overwrite it
         if(info == null || info.getBaseBinding() != null) {
            continue;
         }

         if(assembly instanceof ChartVSAssembly) {
            info.setBaseBinding(((ChartVSAssembly) assembly).getVSChartInfo().clone());
         }
         else if(assembly instanceof CrosstabVSAssembly) {
            info.setBaseBinding(((CrosstabVSAssembly) assembly).getVSCrosstabInfo().clone());
         }
      }
   }

   /**
    * Remove drill filter.
    * @param assembly drill filter assembly
    * @param dataRef dimension ref.
    */
   public void removeDrillFilter(RuntimeViewsheet rvs, VSAssembly assembly, DataRef dataRef,
                                 CommandDispatcher dispatcher, String linkUri)
      throws Exception
   {
      if(!(assembly instanceof DrillFilterVSAssembly)) {
         return;
      }

      DrillFilterVSAssembly drillFilterVSAssembly = (DrillFilterVSAssembly) assembly;

      getDrillHandle(drillFilterVSAssembly)
         .removeDrillFilter(dataRef, drillFilterVSAssembly, false, true);

      // refreshViewsheet is called in VSChartControllerService.complete(). no need to call explicitly.
      if(!(assembly instanceof ChartVSAssembly)) {
         refreshViewsheet(rvs, dispatcher, linkUri);
      }
   }

   /**
    * The sources of the drill filters that are in force in a viewsheet. A drill filter reaches
    * every assembly on its source (see ConditionUtil.getMergedDrillFilterCondition()).
    */
   public static Set<String> getDrillFilterSources(Viewsheet vs) {
      Set<String> sources = new HashSet<>();

      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly instanceof DrillFilterVSAssembly &&
            ((DrillFilterVSAssembly) assembly).hasDrillFilter())
         {
            String source = ConditionUtil.getAssemblySource(assembly);

            if(source != null) {
               sources.add(source);
            }
         }
      }

      return sources;
   }

   /**
    * The assemblies of a viewsheet that a drill filter on one of the sources reaches, which
    * are the only ones a drill can change.
    */
   public static Set<String> getAssembliesOnSources(Viewsheet vs, Collection<String> sources) {
      Set<String> names = new LinkedHashSet<>();

      for(Assembly assembly : vs.getAssemblies()) {
         String source = ConditionUtil.getAssemblySource(assembly);

         if(source != null && sources.contains(source)) {
            names.add(assembly.getAbsoluteName());
         }
      }

      return names;
   }

   /**
    * Processes only the named assemblies, or the whole viewsheet when the names are not known.
    */
   void refreshViewsheet(RuntimeViewsheet rvs, String name, Set<String> names,
                                 CommandDispatcher dispatcher, String linkUri)
      throws Exception
   {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(names.isEmpty() || box.isEmpty()) {
         refreshViewsheet(rvs, dispatcher, linkUri);
         return;
      }

      Set<String> changed = new LinkedHashSet<>();
      changed.add(name);
      changed.addAll(names);
      box.get().lockRead();

      try {
         coreLifecycleService.execute(rvs, name, linkUri, changed,
                                      VSAssembly.INPUT_DATA_CHANGED, dispatcher);
      }
      finally {
         box.get().unlockRead();
      }
   }

   private void refreshViewsheet(RuntimeViewsheet rvs,
                                 CommandDispatcher dispatcher,
                                 String linkUri)
      throws Exception
   {
      final ChangedAssemblyList clist =
         coreLifecycleService.createList(true, dispatcher, rvs, linkUri);
      coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
         false, false, true, clist);
   }

   private DrillHandler getDrillHandle(VSAssembly assembly) {
      DrillHandler drillHandler = drillHandlers.stream()
         .filter(handle -> handle.isHandler(assembly))
         .findFirst().orElse(null);

      if(drillHandler == null) {
         LOGGER.warn("No drillHandler specified for {}", assembly);
      }

      return drillHandler;
   }

   private final List<DrillHandler> drillHandlers;
   private final ViewsheetService viewsheetService;
   private final CoreLifecycleService coreLifecycleService;
   private final VSBindingService bfactory;

   private static final Logger LOGGER = LoggerFactory.getLogger(VSDrillHandler.class);

   static boolean isDrillEnabled(DrillFilterVSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      return !(info instanceof DataVSAssemblyInfo) || ((DataVSAssemblyInfo) info).isDrillEnabled();
   }
}
