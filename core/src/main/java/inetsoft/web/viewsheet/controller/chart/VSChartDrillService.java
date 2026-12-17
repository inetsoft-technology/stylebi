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
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GanttSummaryLevels;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.report.internal.graph.ChangeChartProcessor;
import inetsoft.uql.XCube;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.GanttChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.viewsheet.event.chart.VSChartDrillEvent;
import inetsoft.web.viewsheet.handler.chart.VSChartDrillHandler;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.Arrays;

@Service
@ClusterProxy
public class VSChartDrillService extends VSChartControllerService<VSChartDrillEvent> {
   public VSChartDrillService(CoreLifecycleService coreLifecycleService,
                              ViewsheetService viewsheetService,
                              VSChartAreasServiceProxy vsChartAreasService,
                              VSBindingService bindingFactory,
                              VSChartDrillHandler chartDrillHandler)
   {
      super(coreLifecycleService, viewsheetService, vsChartAreasService);

      this.bindingFactory = bindingFactory;
      this.chartDrillHandler = chartDrillHandler;
   }

   // from analytic.composition.event.DrillEvent.process()
   @Override
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void eventHandler(@ClusterProxyKey String runtimeId,
                            VSChartDrillEvent event,
                            String linkUri,
                            Principal principal,
                            CommandDispatcher dispatcher) throws Exception
   {
      try {
         processEvent(runtimeId, event, principal, linkUri, dispatcher, chartState -> {
            try {
               return doDrill(event, chartState, dispatcher, principal);
            }
            catch(Exception e) {
               throw new RuntimeException(e);
            }
         });
      }
      finally {
         // complete() has refreshed every chart the drill touched by now
         VSChartDrillHandler.disarmLegendCountGuards(viewsheetService, runtimeId, principal);
      }

      return null;
   }

   /**
    * An axis drill only changes the level of a dimension in the binding of the drilled chart,
    * it does not filter anything. The chart and the assemblies that depend on it are processed
    * by execute(), so the other components of the viewsheet are not reset and sent again.
    */
   @Override
   protected boolean isViewsheetRefreshNeeded(VSChartStateInfo chartState, int hint,
                                              VSChartDrillEvent event)
   {
      return false;
   }

   private int doDrill(@Payload VSChartDrillEvent event,
                       VSChartStateInfo chartState,
                       CommandDispatcher dispatcher, Principal principal)
      throws Exception
   {
      ViewsheetSandbox box = chartState.getViewsheetSandbox();
      // @by davidd, Stop all queries related to this Viewsheet to make way for
      // this Drill down request.
      box.cancelAllQueries();

      // from analytic.composition.event.DrillEvent.processChart()
      RuntimeViewsheet rvs = chartState.getRuntimeViewsheet();
      boolean viewer = rvs.isRuntime();
      boolean isX = ChartConstants.DRILL_DIRECTION_X.equals(event.getAxisType());
      VSChartInfo chartInfo = chartState.getChartInfo();
      ChartRef[] refs = isX ? chartInfo.getXFields() : chartInfo.getYFields();
      ChartRef ref = chartInfo.getFieldByName(event.getField(), true);
      ChartVSAssembly chartAssembly = chartState.getAssembly();

      if(!(ref instanceof VSDimensionRef)) {
         return VSAssembly.NONE_CHANGED;
      }

      // a modern Gantt's Y drill sets the level of the summary view, the binding is unchanged
      // (a brushed Gantt draws expanded, but the service has no signal for it: the brush data
      // is fetched when the graph is built; the axis controls are hidden for it)
      int ganttHint = applyGanttCollapse(chartAssembly.getChartInfo(), event.getField(),
                                         event.isDrillUp(),
                                         GraphBuilder.getCube(chartAssembly,
                                                              chartAssembly.getXCube()));

      if(ganttHint != NOT_HANDLED) {
         if(ganttHint != VSAssembly.NONE_CHANGED) {
            // the cached graph pair holds the level it was drawn at, and is not compared by it
            box.clearGraph(chartAssembly.getAbsoluteName());
            BindingModel binding = bindingFactory.createModel(chartAssembly);
            dispatcher.sendCommand(new SetVSBindingModelCommand(binding));
         }

         return ganttHint;
      }

      chartDrillHandler.drill(ref, chartAssembly, event.isDrillUp(), viewer, principal, false);

      // reset axis height after drill up/down since the height is meaningless with the
      // change of binding.
      Arrays.stream(refs).filter(a -> a instanceof ChartRef)
         .forEach(a -> a.getAxisDescriptor().setAxisHeight(0));

      new ChangeChartProcessor() {
         public void process() {
            fixShapeField(chartInfo, chartInfo, getChartType(chartInfo, null));
            fixAggregateRefs(chartInfo);
         }
      }.process();

      //fix bug#37683 update to the runtime value
      box.updateAssembly(chartAssembly.getAbsoluteName());
      rvs.resetMVOptions();
      BindingModel binding = bindingFactory.createModel(chartAssembly);
      SetVSBindingModelCommand bcommand = new SetVSBindingModelCommand(binding);
      dispatcher.sendCommand(bcommand);

      return VSAssembly.INPUT_DATA_CHANGED;
   }

   /**
    * Set the collapse level of a modern Gantt from a drill on one of its Y fields.
    * @return {@link VSAssembly#VIEW_CHANGED} if the level changed, the chart draws again from the
    *         data it has; {@link VSAssembly#NONE_CHANGED} if the field's control is not enabled
    *         at the level; {@link #NOT_HANDLED} if the chart or the field does not collapse, and
    *         the drill is the usual one.
    */
   static int applyGanttCollapse(ChartVSAssemblyInfo info, String field, boolean drillUp) {
      return applyGanttCollapse(info, field, drillUp, null);
   }

   /**
    * @param cube the cube of the chart's source, null if none. A cube-level drill turns the
    *             collapse off, so the drill is the usual one.
    */
   static int applyGanttCollapse(ChartVSAssemblyInfo info, String field, boolean drillUp,
                                 XCube cube)
   {
      VSChartInfo chartInfo = info.getVSChartInfo();

      if(!(chartInfo instanceof GanttChartInfo) ||
         !GanttSummaryLevels.collapseAllowed(chartInfo, cube, VizContext.of(info).modern))
      {
         return NOT_HANDLED;
      }

      ChartRef[] ys = chartInfo.getRTYFields();
      ChartRef ref = chartInfo.getFieldByName(field, true);
      int index = -1;

      for(int i = 0; ref != null && i < ys.length; i++) {
         if(ys[i] == ref) {
            index = i;
            break;
         }
      }

      if(index < 0) {
         return NOT_HANDLED;
      }

      int level = info.getGanttDeepestLevel();
      int next = GanttSummaryLevels.nextLevel(level, index, drillUp, ys.length);

      if(next == level) {
         return VSAssembly.NONE_CHANGED;
      }

      info.setGanttDeepestLevel(next);
      return VSAssembly.VIEW_CHANGED;
   }

   /** The result of {@link #applyGanttCollapse} for a drill that is not a Gantt collapse. */
   static final int NOT_HANDLED = Integer.MIN_VALUE;

   private final VSBindingService bindingFactory;
   private final VSChartDrillHandler chartDrillHandler;
}
