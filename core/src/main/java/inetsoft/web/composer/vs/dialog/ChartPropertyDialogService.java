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
import inetsoft.report.composition.graph.GraphTarget;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AbstractDataRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLocalization;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleText;
import inetsoft.web.composer.vs.richtitle.RichTitleDialogService;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendRef;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbols;
import inetsoft.web.composer.vs.richtitle.RichTitleScriptScan;
import inetsoft.util.*;
import inetsoft.web.binding.command.SetVSBindingModelCommand;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.model.BindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartLegendsVisibilityService;
import inetsoft.web.viewsheet.service.*;
import org.springframework.stereotype.Service;
import java.awt.*;
import java.security.Principal;
import java.util.*;
import java.util.List;

@Service
@ClusterProxy
public class ChartPropertyDialogService {

   public ChartPropertyDialogService(
      VSObjectPropertyService vsObjectPropertyService,
      ChartPropertyService chartPropertyService,
      VSChartHandler vsChartHandler,
      VSDialogService dialogService,
      ViewsheetService viewsheetService,
      VSBindingService vsBindingService,
      VSAssemblyInfoHandler assemblyInfoHandler,
      VSTrapService trapService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.chartPropertyService = chartPropertyService;
      this.vsChartHandler = vsChartHandler;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
      this.vsBindingService = vsBindingService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.trapService = trapService;
   }

   static <T extends VSAssemblyInfo & TitledVSAssemblyInfo & RichTitleAssemblyInfo>
      void fillRichTitle(T info, TitlePropPaneModel m)
   {
      m.setRichTitleMarked(info.getRichTitleContext().modern);

      if(m.getRichTitleMarked() && RichTitleScriptScan.setsTitle(info)) {
         m.setScriptSetsTitle(Boolean.TRUE);
      }

      if(m.getRichTitleMarked()) {
         m.setScriptRunNames(RichTitleScriptScan.runNames(info));
      }

      RichTitle rt = info.getRichTitle();

      if(rt == null) {
         return;
      }

      VSCompositeFormat format = info.getRichTitleFormat();
      String flat = RichTitleText.flatten(rt, format);
      m.setFlatTitle(flat);

      if(m.getRichTitleMarked()) {
         m.setRichTitle(RichTitleDrafts.fromRichTitle(rt));
      }
      else {
         m.setTitle(flat);
      }
   }

   static <T extends VSAssemblyInfo & TitledVSAssemblyInfo & RichTitleAssemblyInfo>
      void applyRichTitle(T info, TitlePropPaneModel m)
   {
      applyRichTitle(info, m, List.of());
   }

   /**
    * @param colorLegends the legends a chart's plot shows its colours in.
    */
   static <T extends VSAssemblyInfo & TitledVSAssemblyInfo & RichTitleAssemblyInfo>
      void applyRichTitle(T info, TitlePropPaneModel m, List<RichTitleLegendRef> colorLegends)
   {
      RichTitleDraft draft = m.getRichTitle();
      boolean marked = info.getRichTitleContext().modern;
      RichTitle old = info.getRichTitle();
      boolean stored = old != null;

      if(marked && draft != null) {
         info.setRichTitle(RichTitleDrafts.toRichTitle(draft));

         if(stored) {
            info.getRichTitle().takeOverrides(old);
         }

         RichTitleLocalization.prune(info.getViewsheet(), info.getName(), info.getRichTitle());

         // only a chart has legends
         if(info instanceof ChartVSAssemblyInfo chart) {
            if(Boolean.TRUE.equals(m.getHideColorLegend())) {
               VSChartLegendsVisibilityService.hideColorLegends(chart, colorLegends);
            }

            if(info.getRichTitle().hasKey()) {
               RichTitleLegendSymbols.apply(chart, m.getLegendSymbols());
            }
         }
      }
      else if(stored && !marked && Objects.equals(m.getTitle(), m.getFlatTitle())) {
         return;
      }
      else {
         info.setTitleValue(m.getTitle());

         if(stored) {
            info.setRichTitle(null);
            RichTitleLocalization.prune(info.getViewsheet(), info.getName(), null);
         }
      }
   }

   static void fillFooter(ChartVSAssemblyInfo info, ChartGeneralPaneModel m) {
      if(info.getRichTitleContext().modern) {
         m.setFooterMarked(Boolean.TRUE);
         m.setFooter(info.getFooter() == null ? null :
                        RichTitleDrafts.fromFooter(info.getFooter()));
      }
   }

   static void applyFooter(ChartVSAssemblyInfo info, ChartGeneralPaneModel m) {
      if(Boolean.TRUE.equals(m.getFooterMarked()) && info.getRichTitleContext().modern) {
         RichTitle old = info.getFooter();
         RichTitle footer = RichTitleDrafts.toFooter(m.getFooter());
         info.setFooter(footer);

         if(old != null) {
            RichTitleLocalization.pruneFooter(info.getViewsheet(), info.getName(), footer);
         }
      }
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ChartPropertyDialogModel getChartPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                               String objectId, Principal principal) throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(
         runtimeId, principal,
         () -> getChartPropertyDialogModel0(objectId, runtimeId, principal));
   }

   public ChartPropertyDialogModel getChartPropertyDialogModel0(String objectId, String runtimeId, Principal principal) throws Exception {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo chartAssemblyInfo;
      VSChartInfo vsChartInfo;
      ChartDescriptor chartDescriptor;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         chartAssembly = (ChartVSAssembly) vs.getAssembly(objectId);

         if(chartAssembly == null) {
            // objectId doesn't resolve in this viewsheet -- e.g. the assembly was renamed or
            // removed after the caller's reference to it was taken (Redmine #76759). Degrade
            // the same way TextPropertyDialogService.getTextPropertyDialogModel does for a
            // missing TextVSAssembly, rather than NPE on the next line.
            return new ChartPropertyDialogModel();
         }

         chartAssemblyInfo = (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo();
         vsChartInfo = chartAssemblyInfo.getVSChartInfo();
         vsChartInfo = vsChartInfo == null ? new VSChartInfo() : vsChartInfo;
         chartDescriptor = chartAssemblyInfo.getChartDescriptor();
      }
      catch(Exception e) {
         throw e;
      }

      ChartPropertyDialogModel result = new ChartPropertyDialogModel();
      ChartGeneralPaneModel chartGeneralPaneModel = result.getChartGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         chartGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      TipPaneModel tipPaneModel = chartGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipCustomizeDialogModel =
         tipPaneModel.getTipCustomizeDialogModel();
      SizePositionPaneModel sizePositionPaneModel =
         chartGeneralPaneModel.getSizePositionPaneModel();
      if(chartDescriptor != null) {
         ChartLinePaneModel linePaneModel =
            new ChartLinePaneModel(vsChartInfo, chartDescriptor.getPlotDescriptor(),
                                   VizContext.of(chartAssemblyInfo));

         if(DateComparisonUtil.appliedDateComparison(chartAssemblyInfo)) {
            linePaneModel.setProjectForwardEnabled(vsChartInfo.canProjectForward(true));
         }

         result.setChartLinePaneModel(linePaneModel);
      }

      HierarchyPropertyPaneModel hierarchyPropertyPaneModel =
         result.getHierarchyPropertyPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();
      TitlePropPaneModel titlePropPaneModel = chartGeneralPaneModel.getTitlePropPaneModel();
      PaddingPaneModel paddingPaneModel = chartGeneralPaneModel.getPaddingPaneModel();

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(chartAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(chartAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setNameEditable(!chartAssemblyInfo.isWizardTemporary());
      basicGeneralPaneModel.setPrimary(chartAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(chartAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, chartAssemblyInfo.getAbsoluteName()));

      Insets chartPadding = chartAssemblyInfo.getPadding();
      paddingPaneModel.setTop(chartPadding.top);
      paddingPaneModel.setLeft(chartPadding.left);
      paddingPaneModel.setBottom(chartPadding.bottom);
      paddingPaneModel.setRight(chartPadding.right);
      paddingPaneModel.setFollowsDefault(
         chartAssemblyInfo.getVizMark() == null ? null : !chartAssemblyInfo.isUserPadding());

      titlePropPaneModel.setVisible(chartAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(chartAssemblyInfo.getTitleValue());
      fillRichTitle(chartAssemblyInfo, titlePropPaneModel);
      fillFooter(chartAssemblyInfo, chartGeneralPaneModel);

      tipPaneModel.setChart(true);
      tipPaneModel.setTipOption(
         chartAssemblyInfo.getTipOptionValue() == TipVSAssemblyInfo.VIEWTIP_OPTION);
      tipPaneModel.setTipView(chartAssemblyInfo.getTipViewValue());
      tipPaneModel.setAlpha(chartAssemblyInfo.getAlphaValue() == null ?
                               "100" : chartAssemblyInfo.getAlphaValue());
      String[] flyoverViews = chartAssemblyInfo.getFlyoverViewsValue();
      tipPaneModel.setFlyOverViews(flyoverViews == null ? new String[0] : flyoverViews);
      tipPaneModel.setFlyOnClick(Boolean.valueOf(chartAssemblyInfo.getFlyOnClickValue()));
      tipPaneModel.setTipOnClick(Boolean.valueOf(chartAssemblyInfo.getTipOnClickValue()));
      tipPaneModel.setPopComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, chartAssemblyInfo.getAbsoluteName(), false));
      tipPaneModel.setFlyoverComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, chartAssemblyInfo.getAbsoluteName(), true));
      String srctbl = chartAssemblyInfo.getTableName();
      tipPaneModel.setDataViewEnabled(srctbl != null && !VSUtil.isVSAssemblyBinding(srctbl));

      boolean tipViewInPopComponents = false;
      //prevent broken tipView after passing invalid string
      for(String popComp : tipPaneModel.getPopComponents()) {

         if(Tool.equals(popComp, tipPaneModel.getTipView())) {
            tipViewInPopComponents = true;
            break;
         }
      }

      boolean tipViewInEmbeddedAssembly = tipPaneModel.getTipView() != null &&
                                          Arrays.stream(vs.getAssemblies(true))
                                          .map(a -> a.getAbsoluteName())
                                          .map(name -> name.contains(".") ? name.substring(name.lastIndexOf(".") + 1) : name)
                                          .anyMatch(an -> Tool.equals(an,tipPaneModel.getTipView()));

      if(!tipViewInPopComponents && !tipViewInEmbeddedAssembly) {
         tipPaneModel.setTipView(null);
      }

      Point pos = dialogService.getAssemblyPosition(chartAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(chartAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setTitleHeight(
         VSDensityDefaults.titleHeight(chartAssemblyInfo, chartAssemblyInfo.getTitleHeightValue()));
      sizePositionPaneModel.setTitleHeightFollowsDensity(
         chartAssemblyInfo.getVizMark() == null ? null : !chartAssemblyInfo.isUserTitleHeight());
      sizePositionPaneModel.setContainer(chartAssembly.getContainer() != null);
      String[] dataRefList = getDataRefList(vsChartInfo, VSUtil.getCubeType(chartAssembly));
      tipCustomizeDialogModel.setDataRefList(dataRefList);
      tipCustomizeDialogModel.setAvailableTipValues(VSUtil.getAvailableTipValues(dataRefList));

      String customString = vsChartInfo.getToolTipValue();

      if(vsChartInfo.getTooltipVisibleValue()) {
         tipCustomizeDialogModel.setCustomRB(customString != null && !customString.isEmpty()
                                                ? TipCustomizeDialogModel.TipFormat.CUSTOM
                                                : TipCustomizeDialogModel.TipFormat.DEFAULT);
      }
      else {
         tipCustomizeDialogModel.setCustomRB(TipCustomizeDialogModel.TipFormat.NONE);
      }

      tipCustomizeDialogModel.setChart(true);
      tipCustomizeDialogModel.setCustomTip(vsChartInfo.getCustomTooltip());

      if(vsChartInfo.getCombinedToolTipValue()) {
         tipCustomizeDialogModel.setCombinedTip(true);
      }

      // The two-radio dialog has no AUTO option; preselect the resolved value so a
      // radio is selected. applyTooltipStyle keeps AUTO unless the user changes it.
      ChartInfo.TooltipStyle designTipStyle = vsChartInfo.getTooltipStyleValue();
      tipCustomizeDialogModel.setTooltipStyle(designTipStyle == ChartInfo.TooltipStyle.AUTO
         ? vsChartInfo.getTooltipStyle() : designTipStyle);

      tipCustomizeDialogModel.setSnapTooltip(vsChartInfo.getSnapTooltipValue());
      tipCustomizeDialogModel.setSnapSupported(vsChartInfo.supportsSnapTooltip());
      tipCustomizeDialogModel.setCombinedSupported(vsChartInfo.supportsCombinedTooltip());

      ChartAdvancedPaneModel chartAdvancedPaneModel = new ChartAdvancedPaneModel(chartAssemblyInfo);

      chartAdvancedPaneModel.setGlossyEffectSupported(
         this.chartPropertyService.isSupported(vsChartInfo, "effectEnabled", false));
      chartAdvancedPaneModel.setSparklineSupported(
         this.chartPropertyService.isSupported(vsChartInfo, "isSparklineSupported", true));

      ChartTargetLinesPaneModel linesModel = new ChartTargetLinesPaneModel();
      linesModel.setMapInfo(chartAssemblyInfo.getVSChartInfo() instanceof MapInfo);
      linesModel.setSupportsTarget(this.chartPropertyService.
                                      supportsTarget(vsChartInfo, ChartPropertyService.NO_TARGET_STYLES));
      boolean appliedDateComparison = DateComparisonUtil.appliedDateComparison(chartAssemblyInfo);
      linesModel.setChartTargets(this.chartPropertyService.
                                    getTargetInfoList(chartDescriptor, vsChartInfo, appliedDateComparison || hasDynamic(vsChartInfo)));
      boolean targetRt = appliedDateComparison || hasDynamic(vsChartInfo);
      GraphTarget newTarget = new GraphTarget();
      // seed only the template: an existing target's band fill is its author's, never reseeded
      this.chartPropertyService.seedCompanionBandFill(
         vsChartInfo, newTarget, VizContext.of(chartAssemblyInfo), targetRt);
      linesModel.setNewTargetInfo(this.chartPropertyService.getTargetInfo(vsChartInfo, newTarget,
                                                                         targetRt));
      linesModel.setAvailableFields(this.chartPropertyService.getMeasures(vsChartInfo,
                                                                          appliedDateComparison || hasDynamic(vsChartInfo)));
      chartAdvancedPaneModel.setChartTargetLinesPaneModel(linesModel);
      result.setChartAdvancedPaneModel(chartAdvancedPaneModel);

      SourceInfo sourceInfo = chartAssemblyInfo.getSourceInfo();
      String tableName = sourceInfo == null ? "" : sourceInfo.getSource();
      tableName = tableName == null ? "" : tableName;

      hierarchyPropertyPaneModel.setCube(tableName.contains(Assembly.CUBE_VS));

      if(tableName.length() > 0 && !tableName.contains(Assembly.CUBE_VS)) {
         hierarchyPropertyPaneModel.setColumnList(
            this.vsObjectPropertyService.getHierarchyColumnList(
               chartAssemblyInfo.getAbsoluteName(), tableName, rvs, principal));
      }
      else {
         hierarchyPropertyPaneModel.setColumnList(new OutputColumnRefModel[0]);
      }

      List<VSDimensionModel> vsDimensionModels = new ArrayList<>();

      XCube cube = chartAssemblyInfo.getXCube();

      if(cube instanceof VSCube) {
         VSCube vsCube = (VSCube) chartAssemblyInfo.getXCube();

         if(vsCube != null) {
            Enumeration dims = vsCube.getDimensions();

            while(dims.hasMoreElements()) {
               VSDimension dim = (VSDimension) dims.nextElement();
               vsDimensionModels.add(this.vsObjectPropertyService.convertVSDimensionToModel(dim));
            }
         }
      }

      hierarchyPropertyPaneModel.setDimensions(vsDimensionModels.toArray(new VSDimensionModel[0]));
      hierarchyPropertyPaneModel.setGrayedOutFields(assemblyInfoHandler.getGrayedOutFields(rvs));

      vsAssemblyScriptPaneModel.scriptEnabled(chartAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(chartAssemblyInfo.getScript() == null ?
                                              "" : chartAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkVSTrap(@ClusterProxyKey String runtimeId,
                                       ChartPropertyDialogModel value, String objectId,
                                       Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly(objectId);

      if(chart == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo = (VSAssemblyInfo) Tool.clone(chart.getVSAssemblyInfo());
      ChartVSAssemblyInfo newAssemblyInfo = (ChartVSAssemblyInfo)
         Tool.clone(chart.getVSAssemblyInfo());

      HierarchyPropertyPaneModel hierarchyPropertyPaneModel = value.getHierarchyPropertyPaneModel();
      setCube(newAssemblyInfo, hierarchyPropertyPaneModel);

      rvs.getViewsheet().getAssembly(objectId).setVSAssemblyInfo(newAssemblyInfo);
      VSTableTrapModel trap = trapService.checkTrap(rvs, oldAssemblyInfo, newAssemblyInfo);
      rvs.getViewsheet().getAssembly(objectId).setVSAssemblyInfo(oldAssemblyInfo);

      return trap;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setChartPropertyModel(@ClusterProxyKey String runtimeId, String objectId,
                                     ChartPropertyDialogModel value, String linkUri,
                                     Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      ChartVSAssembly chartAssembly;
      ChartVSAssemblyInfo assemblyInfo;
      VSChartInfo vsChartInfo;
      ChartDescriptor chartDescriptor;
      List<RichTitleLegendRef> colorLegends = List.of();

      try {
         viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
         chartAssembly = (ChartVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);

         if(chartAssembly == null) {
            // objectId doesn't resolve -- same stale-reference cause as
            // getChartPropertyDialogModel0's read side (Redmine #76759 VCG-001). There is
            // nothing to apply this patch to; degrade to a no-op rather than NPE on the next
            // line the way the read side did before that fix.
            return null;
         }

         // read before the clone: building the plot writes to the info
         if(value != null && Boolean.TRUE.equals(value.getChartGeneralPaneModel()
            .getTitlePropPaneModel().getHideColorLegend()))
         {
            colorLegends = RichTitleDialogService.colorLegendRefs(
               viewsheet.getViewsheetSandbox().orElse(null), chartAssembly.getAbsoluteName(),
               (ChartVSAssemblyInfo) chartAssembly.getVSAssemblyInfo());
         }

         assemblyInfo = (ChartVSAssemblyInfo) Tool.clone(chartAssembly.getVSAssemblyInfo());
         vsChartInfo = assemblyInfo.getVSChartInfo();
         vsChartInfo = vsChartInfo == null ? new VSChartInfo() : vsChartInfo;
         chartDescriptor = assemblyInfo.getChartDescriptor();

         // 1. If only change sort other last, should clear all static values reassign.
         // 2. If change is rank per group, should clear all static values for color field.
         if(chartDescriptor != null && value != null && value.getChartAdvancedPaneModel() != null &&
            (chartDescriptor.isSortOthersLast() !=
               value.getChartAdvancedPaneModel().isSortOthersLast() ||
               chartDescriptor.isRankPerGroup() !=
                  value.getChartAdvancedPaneModel().isRankPerGroup()))
         {
            chartAssembly.getViewsheet().clearSharedFrames();
            VSChartHandler.clearColorFrame(vsChartInfo, false, null);
         }
      }
      catch(Exception e) {
         throw e;
      }

      // Normalized before anything is applied. These mirror Angular disabled-checkbox
      // conditions (chart-advanced-pane.component.html) whose bound model can still carry a
      // stale "true" once disabled -- since a human can never actually express these
      // combinations through the UI, silently correcting them (rather than throwing) matches
      // what the disabled checkbox itself means: "this value doesn't apply here".
      ChartAdvancedPaneModel advancePaneCheck = value == null ? null : value.getChartAdvancedPaneModel();

      if(advancePaneCheck != null) {
         if(advancePaneCheck.isGlossyEffect() &&
            (!this.chartPropertyService.isSupported(vsChartInfo, "effectEnabled", false) ||
               (advancePaneCheck.isSparklineSupported() && advancePaneCheck.isSparkline())))
         {
            advancePaneCheck.setGlossyEffect(false);
         }

         if(GraphTypes.isMekko(vsChartInfo.getChartType())) {
            advancePaneCheck.setEnableDrilling(false);
         }
      }

      ChartGeneralPaneModel chartGeneralPaneModel = value.getChartGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = chartGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      TipPaneModel tipPaneModel = chartGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipModel = tipPaneModel.getTipCustomizeDialogModel();
      SizePositionPaneModel sizePositionPaneModel =
         chartGeneralPaneModel.getSizePositionPaneModel();
      ChartLinePaneModel chartLinePaneModel = value.getChartLinePaneModel();
      chartLinePaneModel.updateChartLinePaneModel(vsChartInfo, chartDescriptor.getPlotDescriptor());
      HierarchyPropertyPaneModel hierarchyPropertyPaneModel = value.getHierarchyPropertyPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();
      TitlePropPaneModel titlePropPaneModel = chartGeneralPaneModel.getTitlePropPaneModel();
      PaddingPaneModel paddingPaneModel = chartGeneralPaneModel.getPaddingPaneModel();

      assemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      assemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      assemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      assemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      applyRichTitle(assemblyInfo, titlePropPaneModel, colorLegends);
      applyFooter(assemblyInfo, chartGeneralPaneModel);
      Insets editedPadding = new Insets(paddingPaneModel.getTop(), paddingPaneModel.getLeft(),
                                        paddingPaneModel.getBottom(), paddingPaneModel.getRight());
      Boolean paddingFollowsDefault = paddingPaneModel.getFollowsDefault();

      if(paddingFollowsDefault == null) {
         // no checkbox was shown, so this chart is not marked and the inset is not being resolved;
         // store only a real edit, exactly as this pane behaved before the checkbox existed
         if(!editedPadding.equals(assemblyInfo.getPadding())) {
            assemblyInfo.setUserPadding(true);
            assemblyInfo.setPadding(editedPadding);
         }
      }
      else if(paddingFollowsDefault) {
         // clear the opinion and let the default decide, the same shape Revert uses. Storing the
         // legacy inset here would pin 10 now that the value is seeded rather than resolved.
         // resetPadding touches only the inset - seedChromeDefaults would also re-run the card
         // background, the title lane and the colour palette, which this checkbox never asked for
         assemblyInfo.setUserPadding(false);
         assemblyInfo.resetPadding(VizContext.of(assemblyInfo));
      }
      else {
         assemblyInfo.setUserPadding(true);
         assemblyInfo.setPadding(editedPadding);
      }

      if(tipPaneModel.isTipOption()) {
         assemblyInfo.setTipOptionValue(TipVSAssemblyInfo.VIEWTIP_OPTION);
         String str = tipPaneModel.getAlpha();
         assemblyInfo.setAlphaValue(str != null && str.length() > 0 ? str : null);

         if(tipPaneModel.getTipView() != null && !"null".equals(tipPaneModel.getTipView())) {
            assemblyInfo.setTipViewValue(tipPaneModel.getTipView());
         }
         else {
            assemblyInfo.setTipViewValue(null);
         }
      }
      else {
         assemblyInfo.setTipOptionValue(TipVSAssemblyInfo.TOOLTIP_OPTION);
         assemblyInfo.setTipViewValue(null);
      }

      if(!viewsheet.isViewer()) {
         dialogService.setAssemblySize(assemblyInfo, sizePositionPaneModel);
         dialogService.setAssemblyPosition(assemblyInfo, sizePositionPaneModel);
         Boolean followsDensity = sizePositionPaneModel.getTitleHeightFollowsDensity();

         if(followsDensity == null) {
            if(sizePositionPaneModel.getTitleHeight() != assemblyInfo.getTitleHeightValue()) {
               assemblyInfo.setUserTitleHeight(true);
               assemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
            }
         }
         else if(followsDensity) {
            assemblyInfo.setUserTitleHeight(false);
            assemblyInfo.setTitleHeightValue(assemblyInfo.getLegacyTitleHeight());
         }
         else {
            assemblyInfo.setUserTitleHeight(true);
            assemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
         }
      }

      String[] flyovers = VSUtil.getValidFlyovers(tipPaneModel.getFlyOverViews(),
                                                  viewsheet.getViewsheet());
      assemblyInfo.setFlyoverViewsValue(flyovers);
      assemblyInfo.setFlyOnClickValue(tipPaneModel.isFlyOnClick() + "");
      assemblyInfo.setTipOnClickValue(tipPaneModel.isTipOnClick() + "");
      vsChartInfo.setTooltipVisibleValue(true);

      if(tipModel.getCustomRB() == TipCustomizeDialogModel.TipFormat.NONE) {
         vsChartInfo.setTooltipVisibleValue(false);
      }
      else if(tipModel.getCustomRB() == TipCustomizeDialogModel.TipFormat.CUSTOM) {
         String customTip = tipModel.getCustomTip();
         customTip = (customTip == null || customTip.isEmpty()) ? null : customTip;
         vsChartInfo.setToolTipValue(customTip);
         vsChartInfo.setCombinedToolTipValue(false);
      }
      else {
         vsChartInfo.setToolTipValue(null);
         vsChartInfo.setCombinedToolTipValue(tipModel.isCombinedTip());
      }

      applyTooltipStyle(vsChartInfo, tipModel.getTooltipStyle());

      // Snap requires a tooltip and a supported chart shape; clamp to false
      // otherwise so a stale flag isn't carried across re-binds.
      vsChartInfo.setSnapTooltipValue(
         tipModel.getCustomRB() != TipCustomizeDialogModel.TipFormat.NONE
            && tipModel.isSnapTooltip()
            && vsChartInfo.supportsSnapTooltip());

      ChartAdvancedPaneModel advancePane = value.getChartAdvancedPaneModel();

      if(advancePane.isDateComparisonEnabled() != assemblyInfo.isDateComparisonEnabled() &&
         !assemblyInfo.isDateComparisonEnabled() &&
         !DateComparisonUtil.supportDateComparison(vsChartInfo, false))
      {
         UserMessage msg = new UserMessage(Catalog.getCatalog().getString("date.comparison.enable"),
                                           ConfirmException.INFO);
         commandDispatcher.sendCommand(MessageCommand.fromUserMessage(msg));
      }

      advancePane.updateChartAdvancedPaneModel(assemblyInfo);

      // same rt the dialog resolved its measure list with, so a target's stored field name looks
      // up the same ref on the way back in
      boolean targetRt =
         DateComparisonUtil.appliedDateComparison(assemblyInfo) || hasDynamic(vsChartInfo);
      this.chartPropertyService.updateAllTargets(
         chartDescriptor, advancePane.getChartTargetLinesPaneModel().getChartTargets(), vsChartInfo,
         VizContext.of(assemblyInfo), targetRt);
      this.chartPropertyService.removeDeletedTargets(chartDescriptor,
                                                     advancePane.getChartTargetLinesPaneModel().getDeletedIndexList());

      assemblyInfo.setVSChartInfo(vsChartInfo);
      assemblyInfo.setRTChartDescriptor(null);
      setCube(assemblyInfo, hierarchyPropertyPaneModel);

      assemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      assemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      if(assemblyInfo.getTipViewValue() != null) {
         VSAssembly tip = viewsheet.getViewsheet().getAssembly(assemblyInfo.getTipViewValue());

         if(tip != null && tip.getTipConditionList() != null) {
            tip.setTipConditionList(null);
         }
      }

      boolean applied = this.vsObjectPropertyService.editObjectProperty(
         viewsheet, assemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher, true, value.getRevision());

      // A refusal (write conflict, dependency cycle, ...) means assemblyInfo was never
      // committed to the runtime -- pushing a binding model built from it here would tell
      // the client the edit succeeded when it did not.
      if(applied && viewsheet.getOriginalID() != null) {
         VSChartInfo cinfo = assemblyInfo.getVSChartInfo();
         cinfo.setChartDescriptor(((ChartDescriptor) chartDescriptor.clone()));
         try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(viewsheet.getViewsheet())) {
            GraphUtil.fixVisualFrames(cinfo, VizContext.of(assemblyInfo));
         }
         final BindingModel model = vsBindingService.createModel(chartAssembly);
         commandDispatcher.sendCommand(new SetVSBindingModelCommand(model));
      }

      return null;
   }

   /**
    * A narrow, cube-only write for {@code add_hierarchy_dimension}/{@code remove_hierarchy_dimension}
    * (Redmine #76861 VCX-001). {@link #setChartPropertyModel} reuses the whole
    * Properties-dialog save routine, which unconditionally touches every other pane
    * (e.g. {@code chartLinePaneModel.updateChartLinePaneModel}) regardless of which field the
    * caller actually meant to change -- fine for a real dialog commit, but a hierarchy-only
    * write has no business depending on the rest of that pane's state being populated. This
    * method only ever calls {@link #setCube} and commits the result, so no sibling pane's
    * nullable field can NPE a write this method never asked it to make.
    *
    * @param expectedRevision the write revision the caller's model was read at, or {@code null}
    *                         if the caller does not participate in write coordination -- see
    *                         {@link VSObjectPropertyService#editObjectProperty}'s own doc. Threaded
    *                         through the same way {@link #setChartPropertyModel} and
    *                         {@code CrosstabPropertyDialogService.setCrosstabPropertyModel} already
    *                         do, so a Chart hierarchy write keeps the same stale-write refusal its
    *                         Crosstab sibling has, rather than silently skipping it.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setChartHierarchy(@ClusterProxyKey String runtimeId, String objectId,
                                 HierarchyPropertyPaneModel hierarchyPropertyPaneModel,
                                 String linkUri, Principal principal,
                                 CommandDispatcher commandDispatcher,
                                 Integer expectedRevision) throws Exception
   {
      RuntimeViewsheet viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
      ChartVSAssembly chartAssembly = (ChartVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);

      if(chartAssembly == null) {
         // Same stale-reference degrade as setChartPropertyModel (Redmine #76759 VCG-001) --
         // nothing to apply this write to.
         return null;
      }

      ChartVSAssemblyInfo assemblyInfo =
         (ChartVSAssemblyInfo) Tool.clone(chartAssembly.getVSAssemblyInfo());
      setCube(assemblyInfo, hierarchyPropertyPaneModel);
      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, assemblyInfo, objectId, objectId, linkUri, principal, commandDispatcher, true,
         expectedRevision);
      return null;
   }

   private void setCube(ChartVSAssemblyInfo assemblyInfo,
                        HierarchyPropertyPaneModel hierarchyPropertyPaneModel)
   {
      XCube xcube = assemblyInfo.getXCube();

      if(xcube == null) {
         xcube = new VSCube();
      }

      VSDimensionModel[] dims = hierarchyPropertyPaneModel.getDimensions();
      List<XDimension> dimensionList = new ArrayList<>();
      List<XCubeMember> measureList = new ArrayList<>();
      List<OutputColumnRefModel> allColumns =
         Arrays.asList(hierarchyPropertyPaneModel.getColumnList());

      for(VSDimensionModel dimModel : dims) {
         dimensionList.add(this.vsObjectPropertyService.convertModelToVSDimension(dimModel));

         for(VSDimensionMemberModel memberModel : dimModel.getMembers()) {
            int index = allColumns.indexOf(memberModel.getDataRef());

            if(index != -1) {
               allColumns.remove(index);
            }
         }
      }

      for(OutputColumnRefModel refModel : allColumns) {
         VSMeasure vsMeasure = new VSMeasure();
         AttributeRef aRef = new AttributeRef(refModel.getEntity(), refModel.getAttribute());
         aRef.setRefType(refModel.getRefType());
         ColumnRef cRef = new ColumnRef(aRef);
         cRef.setDataType(refModel.getDataType());
         vsMeasure.setName(cRef.getAttribute());
         vsMeasure.setDataRef(cRef);
         measureList.add(vsMeasure);
      }

      if(dimensionList.isEmpty()) {
         assemblyInfo.setXCube(null);
      }
      else if(xcube instanceof VSCube) {
         ((VSCube) xcube).setDimensions(dimensionList);
         ((VSCube) xcube).setMeasures(measureList);
         assemblyInfo.setXCube(xcube);
      }
   }

   private String[] getDataRefList(VSChartInfo vsInfo, String cubeType) {
      List<String> values = new ArrayList<>();
      List<ChartRef> rtRefs = new ArrayList<>();
      rtRefs.addAll(Arrays.asList(vsInfo.getRTXFields()));
      rtRefs.addAll(Arrays.asList(vsInfo.getRTYFields()));
      rtRefs.addAll(Arrays.asList(vsInfo.getRTGroupFields()));

      if(vsInfo.supportsPathField() && vsInfo.getRTPathField() != null) {
         rtRefs.add(vsInfo.getRTPathField());
      }

      List<VSDataRef> vsDataRefs = Arrays.asList(vsInfo.getAestheticRefs(true));

      for(VSDataRef vsDataRef : vsDataRefs) {
         if(vsDataRef instanceof AestheticRef) {
            rtRefs.add((ChartRef) ((AestheticRef) vsDataRef).getDataRef());
         }
         else {
            rtRefs.add((ChartRef) vsDataRef);
         }
      }

      rtRefs = fixSpecialRefs(vsInfo, rtRefs);

      for(ChartRef chartRef : rtRefs) {
         String tip = GraphUtil.getCaption(chartRef);

         if(chartRef instanceof VSDimensionRef) {
            tip = ((VSDimensionRef) chartRef).getCaption();

            if((chartRef.getRefType() & AbstractDataRef.CUBE) == AbstractDataRef.CUBE ||
               (chartRef.getRefType() & AbstractDataRef.CUBE) == 0)
            {
               tip = chartRef.getFullName();

               if(((VSDimensionRef) chartRef).isDateTime()) {
                  tip = vsChartHandler.getDateTimeView((XDimensionRef) chartRef);
               }
            }
         }

         if(!values.contains(tip)) {
            values.add(tip);
         }
      }

      return values.stream().filter(v -> v != null).toArray(String[]::new);
   }

   private static List<ChartRef> fixSpecialRefs(ChartInfo vsInfo, List<ChartRef> refs) {
      if(vsInfo instanceof MapInfo) {
         refs.addAll(Arrays.asList(((MapInfo) vsInfo).getRTGeoFields()));
      }
      else if(vsInfo instanceof CandleChartInfo) {
         CandleChartInfo candleInfo = (CandleChartInfo) vsInfo;
         refs.add(candleInfo.getRTCloseField());
         refs.add(candleInfo.getRTOpenField());
         refs.add(candleInfo.getRTHighField());
         refs.add(candleInfo.getRTLowField());
      }
      else if(vsInfo instanceof RelationChartInfo) {
         RelationChartInfo info2 = (RelationChartInfo) vsInfo;
         refs.add(info2.getRTSourceField());
         refs.add(info2.getRTTargetField());
      }
      else if(vsInfo instanceof GanttChartInfo) {
         GanttChartInfo info2 = (GanttChartInfo) vsInfo;
         refs.add(info2.getRTStartField());
         refs.add(info2.getRTEndField());
         refs.add(info2.getRTMilestoneField());
         refs.add(info2.getRTProgressField());
         refs.add(info2.getRTBaselineStartField());
         refs.add(info2.getRTBaselineEndField());
      }

      return refs;
   }

   /**
    * Save the tooltip radio. An AUTO chart whose radio still shows what AUTO resolves to keeps
    * AUTO, so an untouched dialog does not pin it to the look its mark gives today.
    */
   static void applyTooltipStyle(VSChartInfo info, ChartInfo.TooltipStyle chosen) {
      if(info.getTooltipStyleValue() != ChartInfo.TooltipStyle.AUTO ||
         chosen != info.getTooltipStyle())
      {
         info.setTooltipStyleValue(chosen);
      }
   }

   private boolean hasDynamic(VSChartInfo info) {
      ChartRef[] xrefs = info.getModelRefsX(false);
      boolean has = Arrays.stream(xrefs).anyMatch(ref -> ref instanceof VSChartDimensionRef &&
         ((VSChartDimensionRef) ref).isDynamic() || ((VSChartAggregateRef) ref).isDynamicBinding());

      if(!has) {
         ChartRef[] yrefs = info.getModelRefsY(false);
         has = Arrays.stream(yrefs).anyMatch(ref -> ref instanceof VSChartDimensionRef &&
            ((VSChartDimensionRef) ref).isDynamic() || ((VSChartAggregateRef) ref).isDynamicBinding());
      }

      return has;
   }


   private final VSObjectPropertyService vsObjectPropertyService;
   private final ChartPropertyService chartPropertyService;
   private final VSChartHandler vsChartHandler;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
   private final VSBindingService vsBindingService;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final VSTrapService trapService;
}
