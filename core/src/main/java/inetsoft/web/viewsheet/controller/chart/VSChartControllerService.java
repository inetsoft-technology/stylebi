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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionVSAssemblyInfo;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * Abstract chart service base class to reduce boiler plate code necessary for
 * initializing chart state and executing the runtime viewsheet after certain changes
 *
 * @param <T> A subclass of VSChartEvent
 */
public abstract class VSChartControllerService<T extends VSChartEvent>  {
   protected VSChartControllerService(
      CoreLifecycleService coreLifecycleService,
      ViewsheetService viewsheetService,
      VSChartAreasServiceProxy vsChartAreasService)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.viewsheetService = viewsheetService;
      this.vsChartAreasService = vsChartAreasService;
   }

   /**
    * Message Mapping endpoint. This method should supply a method to
    * {@link #processEvent} so the chart state can be injected and we can optionally
    * call complete after the event handling
    *
    * @param runtimeId  The RuntimeViewsheetRef runtime id
    * @param event      A chart events that extends VSChartEvent
    * @param principal  The injected principal object
    * @param dispatcher The injected command dispatcher
    */
   public abstract Void eventHandler(String runtimeId,
                                     T event,
                                     String linkUri,
                                     Principal principal,
                                     CommandDispatcher dispatcher) throws Exception;

   /**
    * Process an event that handles its own completion (usually by dispatching a command)
    *
    * @param runtimeId  The RuntimeViewsheetRef runtime id
    * @param event      A subclass of VSChartEvent
    * @param principal  The principal object
    * @param handler    A lambda function that takes a VSChartStateInfo and returns void
    */
   protected void processEvent(String runtimeId,
                               T event,
                               Principal principal,
                               Consumer<VSChartStateInfo> handler) throws Exception
   {
      VSChartStateInfo chartState = getChartState(runtimeId, event, viewsheetService, principal);

      if(chartState != null) {
         handler.accept(chartState);
      }
   }

   /**
    * Process an event that needs to be completed. Runs the given lambda injected with
    * the chart state, receives its completion hint, then executes the current runtime
    * viewsheet
    *
    * @param event      A subclass of VSChartEvent
    * @param principal  The principal object
    * @param dispatcher The command dispatcher
    * @param handler    A lambda function that takes a VSChartStateInfo and returns a
    *                   hint for completion
    */
   protected void processEvent(String runtimeId,
                               T event,
                               Principal principal,
                               String linkUri,
                               CommandDispatcher dispatcher,
                               ToIntFunction<VSChartStateInfo> handler) throws Exception
   {
      VSChartStateInfo chartState = getChartState(runtimeId, event, viewsheetService, principal);

      if(chartState != null) {
         int hint = handler.applyAsInt(chartState);
         complete(chartState, hint, linkUri, dispatcher, event, principal);
      }
   }

   /**
    * Calls the VSChartStateInfo factory method and returns the newly created state given
    * the event parameters and spring injected runtime ID
    */
   private VSChartStateInfo getChartState(
      String runtimeId, T event, ViewsheetService viewsheetService, Principal principal)
      throws Exception
   {

      return VSChartStateInfo.createChartState(event, viewsheetService, principal, runtimeId);
   }

   // from LayoutLegendEvent.process()
   protected void complete(VSChartStateInfo chartState, int hint, String linkUri,
                           CommandDispatcher dispatcher, T event, Principal principal)
   {
      final ChartVSAssembly assembly = chartState.getAssembly();

      if(hint < 0) {
         hint = assembly.setVSAssemblyInfo(chartState.getChartAssemblyInfo());
      }

      RuntimeViewsheet rvs = chartState.getRuntimeViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      box.get().lockRead();

      try {
         String name = event.getChartName();

         boolean refreshAll = (hint & VSAssembly.INPUT_DATA_CHANGED) == VSAssembly.INPUT_DATA_CHANGED &&
            isViewsheetRefreshNeeded(chartState, hint, event);

         if(refreshAll) {
            // the refresh of the whole viewsheet below sends every chart again, which the
            // changes found by execute() may not name
            coreLifecycleService.sendChartReloading(rvs, dispatcher);
         }

         Set<String> changed = chartState.getChangedAssemblies();

         if(!refreshAll && !changed.isEmpty() && name.indexOf('.') < 0) {
            // the event named everything it changed: process those and what depends on them
            Set<String> names = new LinkedHashSet<>();
            names.add(name);
            names.addAll(changed);
            coreLifecycleService.execute(rvs, name, linkUri, names, hint, dispatcher);
         }
         else {
            coreLifecycleService.execute(rvs, name, linkUri, hint, dispatcher);
         }

         if(refreshAll) {
            final ChangedAssemblyList clist =
               coreLifecycleService.createList(true, dispatcher, rvs, linkUri);
            coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, event.getViewportWidth(),
                                                  event.getViewportHeight(), false, null, dispatcher, false, false, true, clist);
         }
      }
      catch(Exception e) {
         throw new RuntimeException(e);
      }
      finally {
         box.get().unlockRead();
      }
   }

   /**
    * Whether a change of the input data of the chart has to refresh the whole viewsheet after
    * {@link CoreLifecycleService#execute} has processed the assemblies it names. The refresh
    * resets and sends every assembly, which a brush or a drill filter needs because it reaches
    * the other components of the same source. An event that only changes how the chart itself
    * is bound can return false, so only the chart and what depends on it are processed.
    */
   protected boolean isViewsheetRefreshNeeded(VSChartStateInfo chartState, int hint, T event) {
      return true;
   }

   /**
    * Call coreLifecycleService.execute for now
    */
   protected void execute(RuntimeViewsheet rvs, String name, String uri, int hint,
                          CommandDispatcher dispatcher) throws Exception
   {
      coreLifecycleService.execute(rvs, name, uri, hint, dispatcher);
   }

   /**
    * Call coreLifecycleService.refreshVSAssembly for now
    */
   protected void refreshVSAssembly(RuntimeViewsheet rvs, String name,
                                    CommandDispatcher dispatcher) throws Exception
   {
      coreLifecycleService.refreshVSAssembly(rvs, name, dispatcher);
   }

   /**
    * Call coreLifecycleService.createList for now
    */
   protected ChangedAssemblyList createList(boolean breakable,
                                            CommandDispatcher dispatcher,
                                            RuntimeViewsheet rvs, String uri)
   {
      return coreLifecycleService.createList(breakable, dispatcher, rvs, uri);
   }

   /**
    *  Check if zoom/detail/brush should be supported.
    */
   protected boolean isSelectionActionSupported(VGraphPair pair, CommandDispatcher dispatcher) {
      if(pair != null && pair.isChangedByScript() && !(pair.getData() instanceof VSDataSet)) {
         MessageCommand cmd = new MessageCommand();
         cmd.setMessage(Catalog.getCatalog().getString("action.script.graph"));
         cmd.setType(MessageCommand.Type.INFO);
         dispatcher.sendCommand(cmd);

         return false;
      }

      return true;
   }

   protected ViewsheetService getViewsheetEngine() {
      return viewsheetService;
   }

   // reload assemblies (view only without re-execution).
   protected void reloadVSAssemblies(RuntimeViewsheet rvs, String priorAssembly, String uri,
                                     CommandDispatcher dispatcher, Principal principal,
                                     boolean refreshOthersData)
   {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      box.get().lockRead();

      try {
         VSAssembly vsAssembly = rvs.getViewsheet().getAssembly(priorAssembly);

         if(vsAssembly != null) {
            reloadVSAssembly(vsAssembly, rvs, uri, dispatcher, true, null);

            if(vsAssembly instanceof ChartVSAssembly) {
               VSChartEvent event = new VSChartEvent();
               event.setChartName(priorAssembly);

               try {
                  vsChartAreasService.refreshChartAreasModel(rvs.getID(), event,
                                                             dispatcher, principal);
               }
               catch(Exception e) {
                  LOG.warn("Failed to refresh chart area: " + priorAssembly, e);
               }
            }
         }

         reloadOtherAssemblies(rvs, rvs.getViewsheet(), priorAssembly, uri, dispatcher, refreshOthersData);
      }
      finally {
         box.get().unlockRead();
      }
   }

   private void reloadOtherAssemblies(RuntimeViewsheet rvs, Viewsheet vs, String priorAssembly,
                                      String uri, CommandDispatcher dispatcher,
                                      boolean refreshData)
   {
      Assembly[] assemblies = vs.getAssemblies();

      for(int i = 0; i < assemblies.length; i++) {
         Assembly other = assemblies[i];

         if(other instanceof Viewsheet) {
            try {
               coreLifecycleService.addDeleteVSObject(rvs, (Viewsheet) other, dispatcher, false);
            }
            catch(Exception e) {
               LOG.warn("Failed to refresh assembly: " + other.getAbsoluteName(), e);
            }

            reloadOtherAssemblies(rvs, (Viewsheet) other, priorAssembly, uri, dispatcher, refreshData);
            continue;
         }

         if(Tool.equals(other.getAbsoluteName(), priorAssembly)) {
            continue;
         }

         if(other instanceof SelectionVSAssembly) {
            SelectionVSAssemblyInfo info =
               (SelectionVSAssemblyInfo) ((SelectionVSAssembly) other).getVSAssemblyInfo();

            if(info.isCreatedByAdhoc() && info.isAdhocFilter()) {
               continue;
            }
         }

         reloadVSAssembly((VSAssembly) other, rvs, uri, dispatcher, refreshData, priorAssembly);
      }
   }

   private void reloadVSAssembly(VSAssembly assembly, RuntimeViewsheet rvs, String uri,
                                 CommandDispatcher dispatcher, boolean refreshData,
                                 String priorAssembly)
   {
      if(assembly instanceof Viewsheet) {
         Assembly[] assemblies = ((Viewsheet) assembly).getAssemblies();

         for(Assembly ass : assemblies) {
            if(!(ass instanceof VSAssembly) || Tool.equals(ass.getAbsoluteName(), priorAssembly)) {
               continue;
            }

            reloadVSAssembly((VSAssembly) ass, rvs, uri, dispatcher, refreshData, priorAssembly);
         }
      }

      try {
         coreLifecycleService.addDeleteVSObject(rvs, assembly, dispatcher);

         if(refreshData) {
            coreLifecycleService.loadTableLens(rvs, assembly.getAbsoluteName(), uri, dispatcher);
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to refresh assembly: " + assembly.getAbsoluteName(), e);
      }
   }

   private final CoreLifecycleService coreLifecycleService;
   protected final ViewsheetService viewsheetService;
   private final VSChartAreasServiceProxy vsChartAreasService;
   private static final Logger LOG = LoggerFactory.getLogger(VSChartControllerService.class);


   /**
    * Chart state object. This should be used by all event handlers to get the
    * state of the current chart. Built using an included static factory method.
    */
   public static final class VSChartStateInfo {
      private VSChartStateInfo(ViewsheetService engine,
                               RuntimeViewsheet rvs, Viewsheet vs,
                               ViewsheetSandbox box,
                               ChartVSAssembly chartAssembly,
                               ChartVSAssemblyInfo chartAssemblyInfo,
                               ChartDescriptor chartDescriptor,
                               VSChartInfo chartInfo,
                               LegendsDescriptor legendsDes)
      {
         this.engine = engine;
         this.rvs = rvs;
         this.vs = vs;
         this.box = box;
         this.chartAssembly = chartAssembly;
         this.chartAssemblyInfo = chartAssemblyInfo;
         this.chartDescriptor = chartDescriptor;
         this.chartInfo = chartInfo;
         this.legendsDes = legendsDes;
      }

      static VSChartStateInfo createChartState(VSChartEvent event, ViewsheetService engine,
                                               Principal principal, String runtimeId)
         throws Exception
      {
         return createChartState(event, engine, principal, runtimeId, false);
      }

      static VSChartStateInfo createChartState(VSChartEvent event, ViewsheetService engine,
                                               Principal principal, String runtimeId,
                                               boolean runtime)
         throws Exception
      {
         if(event == null || event.getChartName() == null) {
            return null;
         }

         String name = event.getChartName();

         RuntimeViewsheet rvs = engine.getViewsheet(runtimeId, principal);
         Viewsheet vs = rvs.getViewsheet();
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(vs == null || box.isEmpty()) {
            return null;
         }

         box.get().lockRead();

         try {
            int index = name.lastIndexOf(".");
            String sname = name;

            if(index >= 0) {
               vs = (Viewsheet) vs.getAssembly(name.substring(0, index));
               sname = name.substring(index + 1);
            }

            if(vs == null) {
               return null;
            }

            ChartVSAssembly chartAssembly = (ChartVSAssembly) vs.getAssembly(sname);

            // could be refreshing when chart is deleted
            if(chartAssembly == null) {
               return null;
            }

            ChartVSAssemblyInfo chartAssemblyInfo = chartAssembly.getChartInfo();
            ChartDescriptor chartDescriptor = null;

            if(runtime) {
               chartDescriptor = chartAssemblyInfo.getRTChartDescriptor();
            }

            if(chartDescriptor == null) {
               chartDescriptor = chartAssemblyInfo.getChartDescriptor();
            }

            VSChartInfo chartInfo = chartAssemblyInfo.getVSChartInfo();

            LegendsDescriptor legendsDes = chartDescriptor.getLegendsDescriptor();

            return new VSChartStateInfo(engine, rvs, vs, box.get(),
                                        chartAssembly, chartAssemblyInfo,
                                        chartDescriptor, chartInfo, legendsDes);
         }
         finally {
            box.get().unlockRead();
         }
      }

      public ViewsheetService getEngine() {
         return engine;
      }

      public RuntimeViewsheet getRuntimeViewsheet() {
         return rvs;
      }

      public Viewsheet getViewsheet() {
         return vs;
      }

      public ViewsheetSandbox getViewsheetSandbox() {
         return box;
      }

      public ChartVSAssembly getAssembly() {
         return chartAssembly;
      }

      public ChartVSAssemblyInfo getChartAssemblyInfo() {
         return chartAssemblyInfo;
      }

      public ChartDescriptor getChartDescriptor() {
         return chartDescriptor;
      }

      public VSChartInfo getChartInfo() {
         return chartInfo;
      }

      public LegendsDescriptor getLegendsDes() {
         return legendsDes;
      }

      /**
       * The assemblies the event changed besides the chart itself, set by an event that knows
       * them. Empty when the event does not know, in which case the whole viewsheet is refreshed.
       */
      public Set<String> getChangedAssemblies() {
         return changedAssemblies;
      }

      public void setChangedAssemblies(Collection<String> names) {
         changedAssemblies.clear();
         changedAssemblies.addAll(names);
      }

      private final Set<String> changedAssemblies = new LinkedHashSet<>();
      private ViewsheetService engine;
      private RuntimeViewsheet rvs;
      private Viewsheet vs;
      private ViewsheetSandbox box;
      private ChartVSAssembly chartAssembly;
      private ChartVSAssemblyInfo chartAssemblyInfo;
      private ChartDescriptor chartDescriptor;
      private VSChartInfo chartInfo;
      private LegendsDescriptor legendsDes;
   }
}
