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

package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.composition.region.TitleArea;
import inetsoft.uql.XCube;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.graph.model.dialog.*;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasController;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.Optional;

@Service
@ClusterProxy
public class RegionPropertyDialogService {

   public RegionPropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                      ViewsheetService viewsheetService,
                                      VSBindingService vsBindingService, VSChartAreasService vsChartAreasService,
                                      ChartRegionHandler regionHandler)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.viewsheetService = viewsheetService;
      this.vsBindingService = vsBindingService;
      this.vsChartAreasService = vsChartAreasService;
      this.regionHandler = regionHandler;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public AxisPropertyDialogModel getAxisPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                             String objectId, String axisType, String index,
                                                             String field, String linkUri,
                                                             Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      int axisIdx = Integer.parseInt(index);
      VSChartInfo cinfo = chartAssemblyInfo.getVSChartInfo();
      ChartDescriptor descriptor = chartAssemblyInfo.getChartDescriptor();
      PlotDescriptor plotDesc = descriptor.getPlotDescriptor();

      return regionHandler.createAxisPropertyDialogModel(
         cinfo, getChartArea(rvs, chartAssembly, linkUri, rvs.getViewsheet().isMaxMode()), axisType,
         axisIdx, field, plotDesc.isFacetGrid(), vs.isMaxMode(), VizContext.of(chartAssemblyInfo));
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setAxisPropertyDialogModel(@ClusterProxyKey String runtimeId, String objectId, String axisType,
                                          int index, String field, AxisPropertyDialogModel value, String linkUri,
                                          Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      VSChartInfo cinfo = chartAssemblyInfo.getVSChartInfo();
      ChartArea chartArea = getChartArea(rvs, chartAssembly, linkUri);
      regionHandler.updateAxisPropertyDialogModel(value, cinfo, chartArea, axisType, index, field,
                                                  vs.isMaxMode(), VizContext.of(chartAssemblyInfo));
      chartAssemblyInfo.resetRuntimeValues();
      cinfo.clearRuntime();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isPresent()) {
         box.get().updateAssembly(chartAssembly.getAbsoluteName());
         box.get().clearGraph(chartAssembly.getAbsoluteName());
      }

      this.vsObjectPropertyService.editObjectProperty(
         rvs, chartAssemblyInfo, objectId, objectId, linkUri, principal, commandDispatcher);

      // Refresh the binding model so that labelOnOppositeAxis reflects the updated axis
      // descriptor. Without this, the client-side binding model remains stale — e.g. unchecking
      // 'Labels on Opposite Side' would leave labelOnOppositeAxis=true and keep the Secondary
      // Axis checkbox disabled when the measure editor is re-opened. (Bug #74140)
      BindingModel bindingModel = vsBindingService.createModel(chartAssembly);
      commandDispatcher.sendCommand(new SetVSBindingModelCommand(bindingModel));

      // Proactively compute and send updated chart areas from the server so that
      // SetVSObjectCommand and SetChartAreasCommand are delivered to the client
      // atomically, eliminating the misalignment window that otherwise persists
      // until the client's follow-up CHART_AREAS_URI round-trip completes. (Bug #74260)
      try {
         VSChartEvent chartAreasEvent = new VSChartEvent();
         chartAreasEvent.setChartName(chartAssembly.getAbsoluteName());
         chartAreasEvent.setMaxSize(vs.isMaxMode() ? chartAssemblyInfo.getMaxSize() : null);
         vsChartAreasService.refreshChartAreasModel(
            runtimeId, chartAreasEvent, commandDispatcher, principal);
      }
      catch(Exception e) {
         // Chart area refresh is best-effort; the property save already succeeded and
         // SetVSObjectCommand was dispatched. The client will fall back to its own
         // CHART_AREAS_URI round-trip, so swallow here to avoid masking the successful save.
         LOG.warn("Failed to proactively refresh chart areas for {}",
                  chartAssembly.getAbsoluteName(), e);
      }

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public LegendFormatDialogModel getLegendFormatDialogModel(@ClusterProxyKey String runtimeId,
                                                             String objectId,  String index,
                                                             String linkUri, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      int legendIdx = Integer.parseInt(index);
      VSChartInfo cinfo = chartAssemblyInfo.getVSChartInfo();
      ChartArea chartArea = getChartArea(rvs, chartAssembly, linkUri);
      ChartDescriptor descriptor = chartAssemblyInfo.getChartDescriptor();
      return regionHandler.createLegendFormatDialogModel(cinfo, chartArea,
                                                         descriptor, legendIdx,
                                                         VizContext.of(chartAssemblyInfo));
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setLegendFormatDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                          int index, LegendFormatDialogModel value, String linkUri,
                                          Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
         chartAssemblyInfo.setRTChartDescriptor(null);
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      VSChartInfo cinfo = chartAssemblyInfo.getVSChartInfo();
      ChartDescriptor descriptor = chartAssemblyInfo.getChartDescriptor();
      ChartArea chartArea = getChartArea(rvs, chartAssembly, linkUri);
      regionHandler.updateLegendFormatDialogModel(value, cinfo, chartArea, descriptor, index,
                                                  VizContext.of(chartAssemblyInfo));
      chartAssemblyInfo.reseedLegendTitles();

      this.vsObjectPropertyService.editObjectProperty(
         rvs, chartAssemblyInfo, objectId, objectId, linkUri, principal, commandDispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public TitleFormatDialogModel getTitleFormatDialogModel(@ClusterProxyKey String runtimeId,
                                                           String objectId, String axisType,
                                                           String linkUri, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         ViewsheetService engine = viewsheetService;
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      ChartDescriptor descriptor = chartAssemblyInfo.getChartDescriptor();
      TitleDescriptor titleDesc = regionHandler.getTitleDescriptor(descriptor, axisType);
      ChartArea chartArea = getChartArea(rvs, chartAssembly, linkUri);
      // ChartArea only builds a TitleArea for an axis whose title is currently visible, so a
      // hidden title has no area (Redmine #76732); a typed one still reaches the dialog through
      // titleDesc, and an untyped one opens with no text
      TitleArea titleArea = chartArea == null ? null : regionHandler.getTitleArea(chartArea, axisType);
      String oldTitle = titleArea == null ? "" :
         (String) titleArea.getChartAreaInfo().getProperty("titlename");

      return new TitleFormatDialogModel(
         titleDesc, oldTitle, VizContext.of(chartAssemblyInfo), axisType,
         GraphGenerator.isLaneChart(chartAssemblyInfo.getVSChartInfo()));
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setTitleFormatDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                         String axisType, TitleFormatDialogModel value, String linkUri,
                                         Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);
         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
         chartAssemblyInfo.setRTChartDescriptor(null);
      }
      catch(Exception e) {
         throw e;
      }

      ChartDescriptor descriptor = chartAssemblyInfo.getChartDescriptor();
      TitleDescriptor titleDesc = regionHandler.getTitleDescriptor(descriptor, axisType);
      value.updateTitleProperties(titleDesc, VizContext.of(chartAssemblyInfo), axisType,
                                  GraphGenerator.isLaneChart(chartAssemblyInfo.getVSChartInfo()));

      this.vsObjectPropertyService.editObjectProperty(
         rvs, chartAssemblyInfo, objectId, objectId, linkUri, principal, commandDispatcher);

      return null;
   }

   /**
    * Get chart area.
    */
   public ChartArea getChartArea(RuntimeViewsheet rvs, ChartVSAssembly chartAssembly,
                                 String linkUri)
      throws Exception
   {
      return getChartArea(rvs, chartAssembly, linkUri, false);
   }

   /**
    * Get chart area.
    */
   public ChartArea getChartArea(RuntimeViewsheet rvs, ChartVSAssembly chartAssembly,
                                 String linkUri, boolean maxMode)
      throws Exception
   {
      // Get ChartArea, using mechanism lifted from GetChartAreaEvent
      ChartArea chartArea;

      try {
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
         VSChartInfo cinfo = chartAssembly.getVSChartInfo();
         ChartVSAssemblyInfo chartInfo = chartAssembly.getChartInfo();
         final String absoluteName = chartAssembly.getAbsoluteName();
         cinfo.setLocalMap(
            VSUtil.getLocalMap(rvs.getViewsheet(), absoluteName));

         VGraphPair pair = null;

         if(box.isPresent()) {
            if(maxMode && chartInfo != null && chartInfo.getMaxSize() != null) {
               pair = box.get().getVGraphPair(absoluteName, true, chartInfo.getMaxSize());
            }
            else {
               pair = box.get().getVGraphPair(absoluteName);
            }

            if(pair != null && !pair.isCompleted()) {
               box.get().clearGraph(absoluteName);
               pair = box.get().getVGraphPair(absoluteName);
            }
         }

         XCube cube = chartAssembly.getXCube();
         boolean drill = !rvs.isTipView(absoluteName) &&
            ((ChartVSAssemblyInfo) chartAssembly.getInfo()).isDrillEnabled();

         if(cube == null) {
            SourceInfo src = chartAssembly.getSourceInfo();

            if(src != null) {
               cube = AssetUtil.getCube(src.getPrefix(), src.getSource());
            }
         }

         chartArea = pair == null || !pair.isCompleted() || pair.getRealSizeVGraph() == null
            ? null : new ChartArea(pair, linkUri, cinfo, cube, drill);

      }
      catch(Exception ex) {
         LOG.error("Failed to process request", ex);
         return null;
      }

      return chartArea;
   }

   private final VSObjectPropertyService vsObjectPropertyService;
   private final ViewsheetService viewsheetService;
   private final VSBindingService vsBindingService;
   private final VSChartAreasService vsChartAreasService;
   private ChartRegionHandler regionHandler;
   private static final Logger LOG = LoggerFactory.getLogger(RegionPropertyDialogService.class);
}
