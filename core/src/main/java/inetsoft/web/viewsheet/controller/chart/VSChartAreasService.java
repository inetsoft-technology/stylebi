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
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.internal.DepthException;
import inetsoft.graph.internal.GTool;
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.BoundTableNotFoundException;
import inetsoft.report.composition.execution.ChartDataTime;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.*;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.lens.CrossJoinCellCountBeyondLimitException;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.XCube;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.ColumnNotFoundException;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.util.log.LogContext;
import inetsoft.util.log.LogLevel;
import inetsoft.util.script.ScriptException;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;

@Service
@ClusterProxy
public class VSChartAreasService {

   public VSChartAreasService(ViewsheetService viewsheetService) {
      this.viewsheetService = viewsheetService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshChartAreasModel(@ClusterProxyKey String id, VSChartEvent event,
                                      CommandDispatcher dispatcher, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(id, principal,
         () -> refreshChartAreasModel0(id, event, dispatcher, principal));
   }

   private Void refreshChartAreasModel0(String id, VSChartEvent event, CommandDispatcher dispatcher,
                                       Principal principal)
      throws Exception
   {
      VSChartControllerService.VSChartStateInfo state =
         VSChartControllerService.VSChartStateInfo.createChartState(
            event, this.viewsheetService, principal, id, true);

      if(state == null) {
         return null;
      }

      if(principal instanceof SRPrincipal) {
         ThreadContext.setLocale(((SRPrincipal) principal).getLocale());
      }

      VSChartModel model = null;
      final ViewsheetSandbox box = state.getViewsheetSandbox();
      ChartVSAssemblyInfo info = state.getChartAssemblyInfo();
      String absoluteName = state.getAssembly().getAbsoluteName();
      String sheetName = box.getAssetEntry() == null ? "" : box.getAssetEntry().getPath();
      IdentityID user = principal != null ? IdentityID.getIdentityIDFromKey(principal.getName()) : new IdentityID("", "");
      VGraphPair pair = null;

      Principal ouser = GroupedThread.applyGroupedThread(groupedThread -> {
         Principal threadPrincipal = groupedThread.getPrincipal();
         groupedThread.setPrincipal(principal);
         groupedThread.addRecord(LogContext.DASHBOARD.getRecord(sheetName));
         groupedThread.addRecord(LogContext.ASSEMBLY.getRecord(absoluteName));
         return threadPrincipal;
      });

      try {
         Dimension maxSize = info.getMaxSize();
         box.lockRead();

         try {
            pair = box.getVGraphPair(absoluteName, true, maxSize);
            model = createModel(state, pair);
         }
         catch(ExpiredSheetException e) {
            LOG.warn("Viewsheet [{}] is expired.", state.getRuntimeViewsheet().getID());
            return null;
         }
         finally {
            box.unlockRead();
         }

         // it's only possible for model to be null if the rvs has been disposed.
         // in that case it's better to ignore it instead of generating an exception.
         if(model == null) {
            return null;
         }

         if(pair != null && !pair.isCompleted()) {
            box.clearGraph(absoluteName);
            // pass maxSize so the regenerated pair is laid out at the same content size
            // used by the chart image requests (AssemblyImageService uses info.getMaxSize()).
            // otherwise the two paths keep cancelling each other's graph, which makes the
            // image requests return Retry-After forever and the chart always loading.
            pair = box.getVGraphPair(absoluteName, true, maxSize);

            // the rich title takes the rebuilt plot's series colours, the footer its time
            if(info.isTitleVisible() && info.isRichTitleActive() || info.isFooterActive()) {
               box.lockRead();

               try {
                  model = createModel(state, pair);
               }
               finally {
                  box.unlockRead();
               }

               if(model == null) {
                  return null;
               }
            }
         }

         Exception dataFailure = pair == null ? null : pair.getDataFailure();

         // a failed query is reported on every request, not only by the one that ran it
         if(dataFailure != null) {
            throw dataFailure;
         }

         if(pair != null) {
            final VSChartInfo chartInfo = state.getChartInfo();
            VGraph vgraph = pair.getRealSizeVGraph();
            double initialWidthRatio = chartInfo.getInitialWidthRatio();
            double initialHeightRatio = chartInfo.getInitialHeightRatio();
            double widthRatio = chartInfo.getEffectiveWidthRatio();
            double heightRatio = chartInfo.getEffectiveHeightRatio();
            boolean resized = chartInfo.isWidthResized() || chartInfo.isHeightResized();
            boolean horizontallyResizable = false;
            boolean verticallyResizable = false;
            double maxHorizontalResize = 0;
            double maxVerticalResize = 0;

            if(vgraph != null) {
               verticallyResizable = GraphUtil.isVResizable(vgraph, chartInfo);
               horizontallyResizable = GraphUtil.isHResizable(vgraph, chartInfo);
               final Coordinate coord = vgraph.getCoordinate();

               // for wordcloud/dotplot, the ratio is equally applied to both width/height.
               if(coord instanceof RelationCoord || GraphTypeUtil.isWordCloud(chartInfo) ||
                  GraphTypeUtil.isDotPlot(chartInfo)) {
                  maxHorizontalResize = maxVerticalResize = 5;
               }
               else if(coord != null) {
                  maxHorizontalResize =
                     initialWidthRatio * GTool.getUnitCount(coord, Coordinate.BOTTOM_AXIS, false);
                  maxVerticalResize =
                     initialHeightRatio * GTool.getUnitCount(coord, Coordinate.LEFT_AXIS, false);
               }
            }

            XCube cube = state.getAssembly().getXCube();
            boolean drill = !state.getRuntimeViewsheet().isTipView(absoluteName) &&
               info.isDrillEnabled();

            if(cube == null) {
               SourceInfo src = state.getAssembly().getSourceInfo();

               if(src != null) {
                  cube = AssetUtil.getCube(src.getPrefix(), src.getSource());
               }
            }

            ChartArea chartArea = null;

            box.lockRead();

            try {
               if(pair.isCompleted() && pair.getRealSizeVGraph() != null) {
                  // the tooltips of a very large chart are requested on hover (VSChartTooltipService)
                  chartArea = new ChartArea(pair, null, chartInfo, cube, drill, false, absoluteName,
                                            true);
               }

               // Use the runtime descriptor if available so script-applied values
               // (e.g. legendRoundCorners) are reflected. The state descriptor may
               // have been captured before graph generation created the runtime
               // descriptor (e.g. on the first render in composer preview), in which
               // case it holds design-time values.
               ChartDescriptor chartDescriptor = info.getRTChartDescriptor() != null ?
                  info.getRTChartDescriptor() : state.getChartDescriptor();
               model = (VSChartModel) new GraphBuilder(
                  state.getAssembly(), chartInfo, chartArea, chartDescriptor, model).build();

               if(pair.isCompleted() && pair.getRealSizeVGraph() == null && !pair.isCancelled()) {
                  model.setNoData(true);
               }
            }
            catch(Exception ex) {
               if(pair.isCancelled()) {
                  LOG.debug("Failed to init chart area since graph is cancelled!", ex);
               }
               else {
                  if(ex.getMessage() != null && !ex.getMessage().isEmpty()) {
                     CoreTool.addUserMessage(ex.getMessage());
                  }
                  LOG.warn("Failed to generate chart area: " + ex, ex);
               }
            }
            finally {
               box.unlockRead();
            }

            boolean lazyTips = chartArea != null && chartArea.isLazyTooltips();
            boolean rich = info.isTitleVisible() && info.isRichTitleActive();

            SetChartAreasCommand command = SetChartAreasCommand.builder()
               .invalid(model.isInvalid())
               .verticallyResizable(verticallyResizable)
               .horizontallyResizable(horizontallyResizable)
               .maxHorizontalResize(maxHorizontalResize)
               .maxVerticalResize(maxVerticalResize)
               .plot(model.getPlot())
               .titles(model.getTitles())
               .axes(model.getAxes())
               .legends(model.getLegends())
               .facets(model.getFacets())
               .legendsBounds(model.getLegendsBounds())
               .contentBounds(model.getContentBounds())
               .titleLane(model.isTitleLane())
               .titleLaneHeight(model.getTitleLaneHeight())
               .legendOption(model.getLegendOption())
               .stringDictionary(model.getStringDictionary())
               .regionMetaDictionary(model.getRegionMetaDictionary())
               .initialWidthRatio(initialWidthRatio)
               .initialHeightRatio(initialHeightRatio)
               .widthRatio(widthRatio)
               .heightRatio(heightRatio)
               .resized(resized)
               .changedByScript(model.isChangedByScript())
               .completed(chartArea != null)
               .noData(model.isNoData())
               .tipVersion(lazyTips ? pair.getVersion() : null)
               .lazyTips(lazyTips ? Boolean.TRUE : null)
               .richTitle(rich ? model.getRichTitle() : null)
               .richTitleSpoken(rich ? model.getRichTitleSpoken() : null)
               .footer(model.getFooter())
               .footerSpoken(model.getFooterSpoken())
               .footerBand(model.getFooterBand())
               .build();
            dispatcher.sendCommand(absoluteName, command);
            CoreLifecycleService.sendDataFreshness(box, dispatcher);
         }
      }
      catch(DynamicColumnNotFoundException de) {
         VSChartModel failed = model == null ? createFooterModel(state) : model;
         SetChartAreasCommand command = SetChartAreasCommand.builder()
            .invalid(false)
            .verticallyResizable(false)
            .horizontallyResizable(false)
            .maxHorizontalResize(1)
            .maxVerticalResize(1)
            .legendOption(0)
            .initialWidthRatio(1)
            .initialHeightRatio(1)
            .widthRatio(1)
            .heightRatio(1)
            .resized(false)
            .changedByScript(false)
            .completed(true)
            .noData(true)
            .footer(failed == null ? null : failed.getFooter())
            .footerSpoken(failed == null ? null : failed.getFooterSpoken())
            .footerBand(failed == null ? null : failed.getFooterBand())
            .build();
         dispatcher.sendCommand(absoluteName, command);
      }
      catch(Exception e) {
         if(pair != null && pair.isCancelled()) {
            return null;
         }

         VSChartModel failed = model == null ? createFooterModel(state) : model;
         SetChartAreasCommand command = SetChartAreasCommand.builder()
            .invalid(true)
            .verticallyResizable(false)
            .horizontallyResizable(false)
            .maxHorizontalResize(1)
            .maxVerticalResize(1)
            .legendOption(0)
            .initialWidthRatio(1)
            .initialHeightRatio(1)
            .widthRatio(1)
            .heightRatio(1)
            .resized(false)
            .changedByScript(false)
            .completed(true)
            .noData(false)
            .footer(failed == null ? null : failed.getFooter())
            .footerSpoken(failed == null ? null : failed.getFooterSpoken())
            .footerBand(failed == null ? null : failed.getFooterBand())
            .build();
         dispatcher.sendCommand(absoluteName, command);

         if(e instanceof MessageException || e instanceof ConfirmException) {
            throw e;
         }

         if(e instanceof DepthException) {
            LOG.warn("Failed to create chart [{}]", absoluteName, e);
         }
         else if(e instanceof BoundTableNotFoundException || e instanceof ScriptException ||
            e instanceof ColumnNotFoundException || e instanceof ExpiredSheetException ||
            e instanceof CrossJoinCellCountBeyondLimitException)
         {
            if(LOG.isDebugEnabled()) {
               LOG.debug("Failed to create chart: [{}]", absoluteName, e);
            }
            else {
               LOG.warn("Failed to create chart: [{}], {}", absoluteName, e.getMessage());
            }
         }
         else {
            LOG.error("Failed to create chart: [{}]", absoluteName, e);
         }

         if(!box.isRefreshing()) {
            throw new MessageException(e.getMessage(), LogLevel.DEBUG, false);
         }
      }
      finally {
         GroupedThread.withGroupedThread(groupedThread -> {
            groupedThread.setPrincipal(ouser);
            groupedThread.removeRecord(LogContext.DASHBOARD.getRecord(sheetName));
            groupedThread.removeRecord(LogContext.ASSEMBLY.getRecord(absoluteName));
         });
      }

      return null;
   }

   // the footer of a chart that failed, which stays under the error
   private static VSChartModel createFooterModel(VSChartControllerService.VSChartStateInfo state) {
      if(!state.getChartAssemblyInfo().isFooterActive()) {
         return null;
      }

      ViewsheetSandbox box = state.getViewsheetSandbox();
      box.lockRead();

      try {
         return createModel(state, null);
      }
      catch(Exception ex) {
         LOG.debug("Failed to create the footer of a failed chart", ex);
         return null;
      }
      finally {
         box.unlockRead();
      }
   }

   // records a finished plot's series colours and data time first, so the model's rich title and
   // footer take them
   private static VSChartModel createModel(VSChartControllerService.VSChartStateInfo state,
                                           VGraphPair pair)
   {
      if(pair != null && pair.isCompleted()) {
         ChartSeriesTable.record(pair, state.getChartAssemblyInfo());
         ChartDataTime.record(state.getViewsheetSandbox(), state.getChartAssemblyInfo());
      }

      return new VSChartModel.VSChartModelFactory().createModel(
         state.getAssembly(), state.getRuntimeViewsheet());
   }

   private final ViewsheetService viewsheetService;
   private static final Logger LOG = LoggerFactory.getLogger(VSChartAreasService.class);


}
