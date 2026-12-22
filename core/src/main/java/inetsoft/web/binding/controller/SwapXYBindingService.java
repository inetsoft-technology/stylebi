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

package inetsoft.web.binding.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.graph.aesthetic.SizeFrame;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.graph.SwapXYBindingProcessor;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.event.ChangeSeparateStatusEvent;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.Arrays;
import java.util.Optional;

@Service
@ClusterProxy
public class SwapXYBindingService {
   public SwapXYBindingService(
      VSBindingService bindingFactory,
      CoreLifecycleService coreLifecycleService,
      VSAssemblyInfoHandler assemblyInfoHandler,
      VSChartHandler chartHandler, ViewsheetService viewsheetService)
   {
      this.bindingFactory = bindingFactory;
      this.coreLifecycleService = coreLifecycleService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.chartHandler = chartHandler;
      this.viewsheetService = viewsheetService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void swapXYBinding(@ClusterProxyKey String id, ChangeSeparateStatusEvent event,
                             Principal principal, CommandDispatcher dispatcher,
                             String linkUri) throws Exception
   {
      String name = event.getName();
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(id, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      Viewsheet vs = rvs.getViewsheet();
      String srctable = null;
      box.get().lockRead();

      try {
         ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(name);

         if(chart == null) {
            LOG.warn("Chart assembly is missing, failed to process swap XY binding event: {}", name);
            return null;
         }

         BindingModel obinding = bindingFactory.createModel(chart);
         vs = chart.getViewsheet();
         srctable = chart.getTableName();
         ChartVSAssemblyInfo ninfo = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
         ChartVSAssemblyInfo oinfo = (ChartVSAssemblyInfo) ninfo.clone();
         // fix info
         fixInfo(ninfo, vs);

         int hint = chart.setVSAssemblyInfo(ninfo);
         box.get().updateAssembly(chart.getAbsoluteName());
         coreLifecycleService.refreshVSAssembly(rvs, chart, dispatcher);
         hint = hint | chartHandler.createCommands(oinfo, ninfo);
         boolean dchanged = (hint & VSAssembly.INPUT_DATA_CHANGED) == VSAssembly.INPUT_DATA_CHANGED;
         VSSelection bselection = oinfo.getBrushSelection();

         // clear brush for data changed
         if(dchanged && srctable != null && bselection != null && !bselection.isEmpty()) {
            hint = hint | chart.setBrushSelection(null);
            vs.setBrush(srctable, chart);
         }

         // swap ratio when x/y is swapped
         VSChartInfo cinfo = ninfo.getVSChartInfo();
         boolean wresize = cinfo.isWidthResized();
         boolean hresize = cinfo.isHeightResized();
         double wratio = cinfo.getUnitWidthRatio();
         double hratio = cinfo.getUnitHeightRatio();
         double wpercent = cinfo.getUnitWidthRatioPercent();
         double hpercent = cinfo.getUnitHeightRatioPercent();
         final double originalWidthRatio = cinfo.getInitialWidthRatio();
         final double originalHeightRatio = cinfo.getInitialHeightRatio();

         ChangedAssemblyList clist = coreLifecycleService.createList(true, dispatcher, rvs, linkUri);
         box.get().processChange(name, hint, clist);
         coreLifecycleService.execute(rvs, name, linkUri, hint, dispatcher);
         assemblyInfoHandler.checkTrap(oinfo, ninfo, obinding, dispatcher, rvs);

         // only a draw sets the swapped chart's initial ratios
         if(wresize || hresize) {
            box.get().getVGraphPair(name);
         }

         final VSChartInfo ncinfo = chart.getVSChartInfo();
         final double initialWidthRatio = ncinfo.getInitialWidthRatio();
         final double initialHeightRatio = ncinfo.getInitialHeightRatio();

         // after generating the new chart, transform the width/height scale factor to a multiple
         // of the other's scale factor and re-execute
         if(Math.abs(initialWidthRatio - originalWidthRatio) > 0.01 ||
            Math.abs(initialHeightRatio - originalHeightRatio) > 0.01) {
            ncinfo.setWidthResized(hresize);
            ncinfo.setHeightResized(wresize);
            ncinfo.setUnitWidthRatio(hratio / originalHeightRatio * initialWidthRatio);
            ncinfo.setUnitHeightRatio(wratio / originalWidthRatio * initialHeightRatio);
            // each axis keeps the percent of the axis it came from
            ncinfo.setUnitWidthRatioPercent(hpercent);
            ncinfo.setUnitHeightRatioPercent(wpercent);
            coreLifecycleService.execute(rvs, name, linkUri, hint, dispatcher);
         }

         // force ratio to be recalculated
         box.get().getVGraphPair(name);

         BindingModel binding = bindingFactory.createModel(chart);
         SetVSBindingModelCommand bcommand = new SetVSBindingModelCommand(binding);
         dispatcher.sendCommand(bcommand);
      }
      finally {
         box.get().unlockRead();

         if(srctable != null) {
            vs.setBrush(srctable, null);
         }
      }

      return null;
   }

   /**
    * Fix binding info.
    */
   private void fixInfo(ChartVSAssemblyInfo info, Viewsheet vs) {
      VSChartInfo cinfo = info.getVSChartInfo();
      ChartDescriptor desc = info.getChartDescriptor();
      SwapXYBindingProcessor processor =
         new SwapXYBindingProcessor(cinfo, desc, VizContext.of(info));
      // L3-Group2 G2-1/G2-2: checked before fixFields mutates anything, so a chart type that
      // cannot invert a bound measure refuses the whole swap instead of silently dropping it.
      processor.requireInvertible();
      fixFields(cinfo);
      processor.process();
   }

   private void fixFields(VSChartInfo cinfo) {
      ChartRef[] xfields = cinfo.getXFields();
      ChartRef[] yfields = cinfo.getYFields();
      cinfo.removeXFields();
      cinfo.removeYFields();

      for(int i = 0; i < xfields.length; i++) {
         ChartRef xref = xfields[i];

         if(xref instanceof VSDimensionRef) {
            ((VSDimensionRef) xref).setDateLevel(-1);
         }

         cinfo.addXField(i, xref);
      }

      for(int i = 0; i < yfields.length; i++) {
         ChartRef yref = yfields[i];

         if(yref instanceof VSDimensionRef) {
            ((VSDimensionRef) yref).setDateLevel(-1);
         }

         cinfo.addYField(i, yref);
      }

      // Copy size frames from the first y field to the x fields, if available
      VSChartAggregateRef yfield =
         (VSChartAggregateRef) Arrays.stream(yfields)
            .filter(VSChartAggregateRef.class::isInstance)
            .findFirst()
            .orElse(null);

      if(yfield != null) {
         SizeFrame oldSizeFrame =  yfield.getSizeFrame();

         for(ChartRef xfield : xfields) {
            if(xfield instanceof VSChartAggregateRef) {
               ((VSChartAggregateRef) xfield).setSizeFrame((SizeFrame) oldSizeFrame.clone());
            }
         }
      }
   }

   private final VSBindingService bindingFactory;
   private final CoreLifecycleService coreLifecycleService;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final VSChartHandler chartHandler;
   private final ViewsheetService viewsheetService;
   private static final Logger LOG =
      LoggerFactory.getLogger(SwapXYBindingService.class);
}
