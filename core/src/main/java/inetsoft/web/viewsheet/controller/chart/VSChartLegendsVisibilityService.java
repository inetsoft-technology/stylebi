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
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.Organization;
import inetsoft.sree.security.OrganizationContextHolder;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.util.Tool;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendRef;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbols;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.viewsheet.event.chart.VSChartLegendsVisibilityEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.List;

@Service
@ClusterProxy
public class VSChartLegendsVisibilityService extends VSChartControllerService<VSChartLegendsVisibilityEvent> {
   public VSChartLegendsVisibilityService(CoreLifecycleService coreLifecycleService,
                                          ViewsheetService viewsheetService,
                                          VSChartAreasServiceProxy vsChartAreasService,
                                          VSObjectPropertyService vsObjectPropertyService,
                                          VSWizardTemporaryInfoService temporaryInfoService)
   {
      super(coreLifecycleService, viewsheetService, vsChartAreasService);
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.temporaryInfoService = temporaryInfoService;
   }

   @Override
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void eventHandler(@ClusterProxyKey String runtimeId,
                            VSChartLegendsVisibilityEvent event,
                            String linkUri,
                            Principal principal,
                            CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = getViewsheetEngine().getViewsheet(runtimeId, principal);
      boolean isDefaultVS = SUtil.isDefaultVSGloballyVisible(principal) &&
         !Tool.equals(rvs.getEntry() == null ? "" :
                         rvs.getEntry().getOrgID(),((XPrincipal)principal).getOrgId());

      this.processEvent(runtimeId, event, principal, chartState -> {
         String oldContext = OrganizationContextHolder.getCurrentOrgId();

         if(isDefaultVS) {
            OrganizationContextHolder.setCurrentOrgId(Organization.getDefaultOrganizationID());
         }

         try {
            if(event.isHide()) {
               if(event.getAestheticType() == null) {
                  showAllLegends(chartState, linkUri, principal, dispatcher, false);
               }
               else {
                  hideLegend(event, chartState, linkUri, principal, dispatcher);
               }
            }
            else {
               showAllLegends(chartState, linkUri, principal, dispatcher, true);
            }

            if(event.isWizard()) {
               try {
                  RuntimeViewsheet rtv = getViewsheetEngine().getViewsheet(runtimeId, principal);
                  VSTemporaryInfo temporaryInfo = temporaryInfoService.getVSTemporaryInfo(rtv);
                  temporaryInfo.setShowLegend(!event.isHide());
                  getViewsheetEngine().flushRuntimeSheet(runtimeId);
               }
               catch(Exception ex) {
                  throw new RuntimeException(ex);
               }
            }
         }
         finally
         {
            OrganizationContextHolder.setCurrentOrgId(oldContext);
         }
      });

      return null;
   }

   private void hideLegend(VSChartLegendsVisibilityEvent event,
                           VSChartStateInfo chartState, String linkUri,
                           Principal principal, CommandDispatcher dispatcher)
   {
      // read first: the plot draws the legends as they are before the hide
      boolean colorMerged = isColorMerged(chartState, event);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo)
         Tool.clone(chartState.getChartAssemblyInfo());
      RuntimeViewsheet rvs = chartState.getRuntimeViewsheet();
      boolean changeNonMaxMode = rvs != null &&
         (rvs.isBinding() || rvs.hasEmbeddedAssembly());

      hideDescriptorLegends(info, info.getChartDescriptor(), event, changeNonMaxMode, colorMerged);

      //also change the runtime values if they exist, since the values from the runtime
      //chart descriptor are usually used if it exists
      if(info.getRTChartDescriptor() != null) {
         hideDescriptorLegends(info, info.getRTChartDescriptor(), event, changeNonMaxMode,
                               colorMerged);
      }

      try {
         vsObjectPropertyService.editObjectProperty(
            chartState.getRuntimeViewsheet(), info, info.getAbsoluteName(),
            info.getAbsoluteName(), linkUri, principal, dispatcher);
      }
      catch(Exception ex) {
         throw new RuntimeException(ex);
      }
   }

   /**
    * Check if hiding the event's legend hides colours merged into it. When measures have their
    * own legends, one colour legend says nothing of another measure's, so the plot decides.
    * @return the event's own flag for other charts, or without a plot that draws the legend.
    */
   private static boolean isColorMerged(VSChartStateInfo chartState,
                                        VSChartLegendsVisibilityEvent event)
   {
      VSChartInfo cinfo = chartState.getChartAssemblyInfo().getVSChartInfo();

      if(cinfo == null || cinfo instanceof RelationChartInfo || !cinfo.isMultiAesthetic() ||
         ChartArea.COLOR_LEGEND.equals(event.getAestheticType()))
      {
         return event.isColorMerged();
      }

      // never builds a plot
      VGraphPair pair = chartState.getViewsheetSandbox().peekVGraphPair(event.getChartName());

      if(pair == null || !pair.isCompleted() || pair.isCancelled() || pair.isFailed() ||
         pair.getEGraph() == null)
      {
         return event.isColorMerged();
      }

      Boolean merged = ChartKeyLegends.isColorMerged(
         pair.getEGraph(), event.getAestheticType(), event.getField(), event.getTargetFields());
      return merged == null ? event.isColorMerged() : merged;
   }

   void hideDescriptorLegends(ChartVSAssemblyInfo info,
                                      ChartDescriptor chartDescriptor,
                                      VSChartLegendsVisibilityEvent event,
                                      boolean changeNonMaxMode, boolean colorMerged)
   {
      VSChartInfo chartInfo = info.getVSChartInfo();
      LegendsDescriptor legendsDescriptor = chartDescriptor.getLegendsDescriptor();
      LegendDescriptor legendDescriptor = GraphUtil.getLegendDescriptor(
         chartInfo, legendsDescriptor, event.getField(), event.getTargetFields(),
         event.getAestheticType(), event.isNodeAesthetic());
      boolean maxMode = info.getMaxSize() != null;

      if(info.getVSChartInfo() instanceof RelationChartInfo) {
         // if color legend exists, it is either the only legend, or merged with the other two
         if(colorMerged) {
            LegendDescriptor colorLegendDescriptor = GraphUtil.getLegendDescriptor(
               chartInfo, legendsDescriptor, event.getField(), event.getTargetFields(),
               ChartArea.COLOR_LEGEND, !event.isNodeAesthetic());
            hideDescriptorLegends(colorLegendDescriptor, maxMode);

            if(changeNonMaxMode && maxMode) {
               hideDescriptorLegends(colorLegendDescriptor, false);
            }
         }
      }

      LegendDescriptor colorLegendDescriptor = null;

      if(colorMerged) {
         colorLegendDescriptor = GraphUtil.getLegendDescriptor(
            chartInfo, legendsDescriptor, event.getField(), event.getTargetFields(),
            ChartArea.COLOR_LEGEND, event.isNodeAesthetic());
      }

      hideDescriptorLegends(legendDescriptor, maxMode);
      hideDescriptorLegends(colorLegendDescriptor, maxMode);

      if(changeNonMaxMode && maxMode) {
         hideDescriptorLegends(legendDescriptor, false);
         hideDescriptorLegends(colorLegendDescriptor, false);
      }
   }

   private void hideDescriptorLegends(LegendDescriptor legendDescriptor, boolean maxMode) {
      if(legendDescriptor != null) {
         stampVisibility(legendDescriptor, false, maxMode);
      }
   }

   private void showAllLegends(VSChartStateInfo chartState, String linkUri, Principal principal,
                               CommandDispatcher dispatcher, boolean visible)
   {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo)
         Tool.clone(chartState.getChartAssemblyInfo());
      boolean maxMode = info.getMaxSize() != null;
      ChartDescriptor chartDescriptor = info.getChartDescriptor();
      showAllLegends(info, visible, maxMode);

      if(maxMode && chartState.getRuntimeViewsheet() != null &&
         (chartState.getRuntimeViewsheet().isBinding() ||
            chartState.getRuntimeViewsheet().hasEmbeddedAssembly()))
      {
         showAllLegends(info, visible, false);
      }

      LegendsDescriptor legendsDescriptor = chartDescriptor.getLegendsDescriptor();

      restoreLegendLayout(info, legendsDescriptor);

      try {
         vsObjectPropertyService.editObjectProperty(
            chartState.getRuntimeViewsheet(), info, info.getAbsoluteName(),
            info.getAbsoluteName(), linkUri, principal, dispatcher);
      }
      catch(Exception ex) {
         throw new RuntimeException(ex);
      }
   }

   // a marked chart takes its type's position and a fresh count; a classic one the right edge
   static void restoreLegendLayout(ChartVSAssemblyInfo info, LegendsDescriptor legendsDescriptor) {
      if(legendsDescriptor.getLayout() != LegendsDescriptor.NO_LEGEND) {
         return;
      }

      if(info.getVizMark() != null) {
         legendsDescriptor.setUserLayout(false);
         info.reseedLegendPlacement();
         info.reseedLegendTitles();
         info.requestLegendCount();
      }
      else {
         legendsDescriptor.setLayout(LegendsDescriptor.RIGHT);
      }
   }

   private void showAllLegends(ChartVSAssemblyInfo info, boolean visible, boolean maxMode) {
      ChartInfo chartInfo = info.getVSChartInfo();
      ChartDescriptor chartDescriptor = info.getChartDescriptor();
      showAllDescriptorLegends(chartDescriptor, chartInfo, visible, maxMode);
      ChartDescriptor runtimeChartDescriptor = info.getRTChartDescriptor();

      // also change the runtime values if they exist, since the values from the runtime
      // chart descriptor are usually used if it exists
      if(runtimeChartDescriptor != null) {
         showAllDescriptorLegends(runtimeChartDescriptor, chartInfo, visible, maxMode);
      }
   }

   public static void showAllDescriptorLegends(ChartDescriptor chartDescriptor, ChartInfo chartInfo,
                                               boolean showLegend, boolean maxMode)
   {
      boolean donut = GraphTypes.isPie(chartInfo.getChartStyle()) && chartInfo.getYFieldCount() > 1
         && chartInfo.getYField(0) instanceof ChartAggregateRef;

      if(donut && showLegend && chartInfo.isMultiStyles()) {
         // make sure other legends are hidden
         showAllDescriptorLegends(chartDescriptor, chartInfo, false, maxMode);

         ChartAggregateRef aggr = (ChartAggregateRef) chartInfo.getYField(0);

         if(aggr.getColorField() != null) {
            stampVisibility(aggr.getColorField().getLegendDescriptor(), true, maxMode);
         }

         if(aggr.getShapeField() != null) {
            stampVisibility(aggr.getShapeField().getLegendDescriptor(), true, maxMode);
         }

         if(aggr.getSizeField() != null) {
            stampVisibility(aggr.getSizeField().getLegendDescriptor(), true, maxMode);
         }
      }
      else {
         for(LegendDescriptor legend :
            GraphBuilder.getLegendDescriptors(chartInfo, chartDescriptor))
         {
            if(legend != null) {
               stampVisibility(legend, showLegend, maxMode);
            }
         }
      }
   }

   /**
    * Hide the legends that show the chart's colours; other shape legends and the size legends
    * stay as they are.
    * @param refs the legends the plot shows its colours in, read before the hide; without them
    *             only the colour legends are hidden.
    */
   public static void hideColorLegends(ChartVSAssemblyInfo info, List<RichTitleLegendRef> refs) {
      if(info.getVSChartInfo() == null) {
         return;
      }

      hideColorLegends(info, info.getChartDescriptor(), refs);
      hideColorLegends(info, info.getRTChartDescriptor(), refs);
   }

   private static void hideColorLegends(ChartVSAssemblyInfo info, ChartDescriptor descriptor,
                                        List<RichTitleLegendRef> refs)
   {
      if(descriptor == null || descriptor.getLegendsDescriptor() == null) {
         return;
      }

      for(LegendDescriptor legend : RichTitleLegendSymbols.targets(
         info.getVSChartInfo(), descriptor.getLegendsDescriptor(), refs))
      {
         stampVisibility(legend, false, false);
      }
   }

   // the write always fans out; only the author stamp waits for a real change
   static void stampVisibility(LegendDescriptor legend, boolean visible, boolean maxMode) {
      boolean changed = legend.isMaxModeVisible() != visible ||
         !maxMode && legend.isVisible() != visible;
      legend.setMaxModeVisible(visible);

      if(!maxMode) {
         legend.setVisible(visible);
      }

      if(changed) {
         legend.setUserVisible(true);
      }
   }

   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSWizardTemporaryInfoService temporaryInfoService;
}
