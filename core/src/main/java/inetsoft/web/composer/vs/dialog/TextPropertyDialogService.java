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
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLocalization;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.kpicard.KpiCardForm;
import inetsoft.web.composer.vs.kpicard.KpiCardPaneModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;

@Service
@ClusterProxy
public class TextPropertyDialogService {

   public TextPropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                    VSOutputService vsOutputService,
                                    ViewsheetService engine,
                                    VSDialogService dialogService,
                                    VSTrapService trapService,
                                    VSAssemblyInfoHandler assemblyInfoHandler,
                                    QueryManagerService queryManagerService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.vsOutputService = vsOutputService;
      this.engine = engine;
      this.dialogService = dialogService;
      this.trapService = trapService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public TextPropertyDialogModel getTextPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                             String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      TextVSAssembly textAssembly;
      TextVSAssemblyInfo textAssemblyInfo = null;

      try {
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         textAssembly = (TextVSAssembly) vs.getAssembly(objectId);

         if(textAssembly != null) {
            textAssemblyInfo = (TextVSAssemblyInfo) textAssembly.getVSAssemblyInfo();
         }
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      TextPropertyDialogModel result = new TextPropertyDialogModel();

      if(textAssemblyInfo == null) {
         return result;
      }

      TextGeneralPaneModel textGeneralPaneModel = result.getTextGeneralPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         textGeneralPaneModel.getSizePositionPaneModel();
      PaddingPaneModel padding = textGeneralPaneModel.getPaddingPaneModel();
      OutputGeneralPaneModel outputGeneralPaneModel =
         textGeneralPaneModel.getOutputGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = outputGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      TextPaneModel textPaneModel = textGeneralPaneModel.getTextPaneModel();
      DataOutputPaneModel dataOutputPaneModel = result.getDataOutputPaneModel();
      TipPaneModel tipPaneModel = textGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipCustomizeDialogModel = tipPaneModel.getTipCustomizeDialogModel();
      String[] dataRefList = VSUtil.getDataRefList(textAssemblyInfo, rvs);
      tipCustomizeDialogModel.setDataRefList(dataRefList);
      tipCustomizeDialogModel.setAvailableTipValues(VSUtil.getAvailableTipValues(dataRefList));

      ClickableScriptPaneModel.Builder clickableScriptPaneModel =
         ClickableScriptPaneModel.builder();

      textGeneralPaneModel.setPopComponent(textAssemblyInfo.getPopComponentValue() == null ?
                                              "" : vs.getAssembly(textAssemblyInfo.getPopComponentValue()) == null ?
         "" : textAssemblyInfo.getPopComponentValue());
      textGeneralPaneModel.setPopLocation(textAssemblyInfo.getPopLocationValue());
      textGeneralPaneModel.setAlpha(textAssemblyInfo.getAlphaValue() == null ?
                                       "100" : textAssemblyInfo.getAlphaValue());
      textGeneralPaneModel.setPopComponents(this.vsObjectPropertyService.getSupportedPopComponents(
         vs, textAssemblyInfo.getAbsoluteName()));

      Point pos = dialogService.getAssemblyPosition(textAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(textAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      VSDialogService.readSizeFollowsDensity(textAssemblyInfo, sizePositionPaneModel, true);
      sizePositionPaneModel.setContainer(textAssembly.getContainer() != null);
      sizePositionPaneModel.setScaleVertical(textAssemblyInfo.getScaleVerticalValue());

      padding.setTop(textAssemblyInfo.getPadding().top);
      padding.setLeft(textAssemblyInfo.getPadding().left);
      padding.setBottom(textAssemblyInfo.getPadding().bottom);
      padding.setRight(textAssemblyInfo.getPadding().right);

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(textAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(textAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setVisible(textAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setPrimary(textAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setShowShadowCheckbox(!textAssemblyInfo.isCard());
      basicGeneralPaneModel.setShadow(textAssemblyInfo.getShadowValue());
      basicGeneralPaneModel.setObjectNames(
         this.vsObjectPropertyService.getObjectNames(vs, textAssemblyInfo.getAbsoluteName()));

      textPaneModel.setText(textAssemblyInfo.getTextValue());
      textPaneModel.setAutoSize(textAssemblyInfo.getAutoSizeValue());
      textPaneModel.setUrl(textAssemblyInfo.getUrlValue());

      if(textAssemblyInfo.isCard()) {
         textPaneModel.setCard(true);
         sizePositionPaneModel.setCard(true);
         result.setCardPaneModel(KpiCardForm.open(textAssemblyInfo));
      }

      tipPaneModel.setTipOption(textAssemblyInfo.getTooltipVisibleValue());
      String customTip = textAssemblyInfo.getCustomTooltipStringValue();

      if(customTip != null && !customTip.isEmpty()) {
         tipCustomizeDialogModel.setCustomRB(TipCustomizeDialogModel.TipFormat.CUSTOM);
         tipCustomizeDialogModel.setCustomTip(customTip);
         tipCustomizeDialogModel.setCombinedSupported(false);
      }
      else {
         tipCustomizeDialogModel.setCustomRB(TipCustomizeDialogModel.TipFormat.DEFAULT);
         tipCustomizeDialogModel.setCombinedSupported(false);
      }

      ScalarBindingInfo outputBinding = textAssemblyInfo.getScalarBindingInfo();
      dataOutputPaneModel.setTargetTree(this.vsOutputService.getOutputTablesTree(rvs, principal));
      dataOutputPaneModel.setGrayedOutFields(assemblyInfoHandler.getGrayedOutFields(rvs));
      dataOutputPaneModel.setLogicalModel(vs.getBaseEntry() != null &&
                                             vs.getBaseEntry().getType() == AssetEntry.Type.LOGIC_MODEL);
      dataOutputPaneModel.setTableType(this.vsOutputService.getTableType(vs.getBaseEntry()));

      if(outputBinding != null) {
         dataOutputPaneModel.setTable(outputBinding.getTableName());
         dataOutputPaneModel.setColumn(outputBinding.getColumnValue());
         dataOutputPaneModel.setAggregate(outputBinding.getAggregateValue());
         dataOutputPaneModel.setWith(outputBinding.getColumn2Value());
         dataOutputPaneModel.setNum(outputBinding.getNValue());
         dataOutputPaneModel.setMagnitude(outputBinding.getScale());
         dataOutputPaneModel.setColumnType(outputBinding.getColumnType());
      }

      String script = textAssemblyInfo.getScript() == null ?
         "" : textAssemblyInfo.getScript();
      String onClick = textAssemblyInfo.getOnClick() == null ?
         "" : textAssemblyInfo.getOnClick();
      clickableScriptPaneModel.scriptEnabled(textAssemblyInfo.isScriptEnabled());
      clickableScriptPaneModel.scriptExpression(script);
      clickableScriptPaneModel.onClickExpression(onClick);
      result.setClickableScriptPaneModel(clickableScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setTextPropertyDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                          TextPropertyDialogModel value, String linkUri,
                                          Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      TextVSAssemblyInfo textAssemblyInfo;

      try {
         rvs = engine.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         TextVSAssembly textAssembly = (TextVSAssembly) vs.getAssembly(objectId);

         if(textAssembly == null) {
            // objectId doesn't resolve -- e.g. a stale reference after the assembly was
            // renamed or removed (same shape as Redmine #76759 VCG-001's chart write-side
            // gap, ChartPropertyDialogService.setChartPropertyModel). Nothing to apply this
            // patch to; degrade to a no-op rather than NPE on the next line. Mirrors this
            // same class's own read-side null check in getTextPropertyDialogModel.
            return null;
         }

         textAssemblyInfo = (TextVSAssemblyInfo) Tool.clone(textAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      TextGeneralPaneModel textGeneralPaneModel = value.getTextGeneralPaneModel();
      OutputGeneralPaneModel outputGeneralPaneModel =
         textGeneralPaneModel.getOutputGeneralPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         textGeneralPaneModel.getSizePositionPaneModel();
      PaddingPaneModel padding = textGeneralPaneModel.getPaddingPaneModel();
      GeneralPropPaneModel generalPropPaneModel = outputGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      TextPaneModel textPaneModel = textGeneralPaneModel.getTextPaneModel();
      DataOutputPaneModel dataOutputPaneModel = value.getDataOutputPaneModel();
      ClickableScriptPaneModel clickableScriptPaneModel = value.getClickableScriptPaneModel();
      TipPaneModel tipPaneModel = textGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipCustomizeDialogModel = tipPaneModel.getTipCustomizeDialogModel();

      String str = textGeneralPaneModel.getPopComponent();
      str = str != null && str.length() > 0 ? str : null;
      textAssemblyInfo.setPopComponentValue(str);
      textAssemblyInfo.setPopOptionValue(
         str != null ? PopVSAssemblyInfo.POP_OPTION : PopVSAssemblyInfo.NO_POP_OPTION);
      textAssemblyInfo.setPopLocationValue(textGeneralPaneModel.getPopLocation());
      str = textGeneralPaneModel.getAlpha();
      textAssemblyInfo.setAlphaValue(str != null && str.length() > 0 ? str : null);

      textAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      textAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      textAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());

      // a card doesn't use them and keeps what the text had
      if(!textAssemblyInfo.isCard()) {
         textAssemblyInfo.setShadowValue(basicGeneralPaneModel.isShadow());
         textAssemblyInfo.setTextValue(textPaneModel.getText());
         textAssemblyInfo.setAutoSizeValue(textPaneModel.isAutoSize());
         textAssemblyInfo.setUrlValue(textPaneModel.isUrl());
      }

      textAssemblyInfo.setTooltipVisibleValue(tipPaneModel.isTipOption());

      if(tipCustomizeDialogModel.getCustomRB() == TipCustomizeDialogModel.TipFormat.CUSTOM) {
         String customTip = tipCustomizeDialogModel.getCustomTip();
         customTip = (customTip == null || customTip.isEmpty()) ? null : customTip;
         textAssemblyInfo.setCustomTooltipStringValue(customTip);
      }
      else {
         textAssemblyInfo.setCustomTooltipStringValue(null);
      }

      textAssemblyInfo.getPadding().top = padding.getTop();
      textAssemblyInfo.getPadding().left = padding.getLeft();
      textAssemblyInfo.getPadding().bottom = padding.getBottom();
      textAssemblyInfo.getPadding().right = padding.getRight();

      dialogService.setAssemblySizeFollowingDensity(textAssemblyInfo, sizePositionPaneModel, vs);
      dialogService.setAssemblyPosition(textAssemblyInfo, sizePositionPaneModel);
      textAssemblyInfo.setScaleVerticalValue(sizePositionPaneModel.isScaleVertical());

      checkReadPermission(queryManagerService, textAssemblyInfo, dataOutputPaneModel,
                          value.getCardPaneModel(), principal);
      textAssemblyInfo.setScalarBindingInfo(toBinding(dataOutputPaneModel));
      KpiCardForm.apply(value.getCardPaneModel(), textAssemblyInfo);

      textAssemblyInfo.setScriptEnabled(clickableScriptPaneModel.scriptEnabled());

      textAssemblyInfo.setOnClick(clickableScriptPaneModel.onClickExpression() == null ? "" : clickableScriptPaneModel.onClickExpression());
      textAssemblyInfo.setScript(clickableScriptPaneModel.scriptExpression() == null ? "" : clickableScriptPaneModel.scriptExpression());

      boolean accepted = this.vsObjectPropertyService.editObjectProperty(
         rvs, textAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri, principal,
         commandDispatcher, true, value.getRevision());

      if(accepted && textAssemblyInfo.isCard()) {
         // the pieces that are gone need no text IDs
         RichTitleLocalization.prune(vs, basicGeneralPaneModel.getName(),
                                     textAssemblyInfo.getRichTitle());
      }

      return null;
   }

   /**
    * Checks the tables that are newly bound, as a cube table is resolved from its data source
    * without a permission check.
    */
   public static void checkReadPermission(QueryManagerService queryManagerService,
                                          TextVSAssemblyInfo info, DataOutputPaneModel data,
                                          KpiCardPaneModel card, Principal principal)
   {
      if(data != null && data.getTable() != null) {
         queryManagerService.checkNewCubeTableReadPermission(
            data.getTable(), getBoundTable(info), principal);
      }

      if(info.isCard() && card != null && card.card() != null &&
         card.card().trendTable() != null)
      {
         queryManagerService.checkNewCubeTableReadPermission(
            card.card().trendTable(), info.getKpiCard().getTrendTable(), principal);
      }
   }

   /**
    * Makes the binding of a text from the dialog's data.
    */
   public static ScalarBindingInfo toBinding(DataOutputPaneModel dataOutputPaneModel) {
      ScalarBindingInfo info = new ScalarBindingInfo();

      if(dataOutputPaneModel.getTable() != null) {
         info.setTableName(dataOutputPaneModel.getTable());
         info.setColumnValue(dataOutputPaneModel.getColumn());
         info.setScale(dataOutputPaneModel.getMagnitude());
         String formula = dataOutputPaneModel.getAggregate();
         info.setAggregateValue(formula);
         info.changeColumnType(formula, dataOutputPaneModel.getColumnType() == null ?
            XSchema.STRING : dataOutputPaneModel.getColumnType());

         if(dataOutputPaneModel.getWith() != null) {
            info.setColumn2Value(dataOutputPaneModel.getWith());
         }

         info.setNValue(dataOutputPaneModel.getNum());

         if(formula != null && !formula.isEmpty() && !"=".equals(formula)) {
            AggregateFormula af = AggregateFormula.getFormula(formula);
            String dataType = af == null ? null : af.getDataType();

            if(dataType != null && !dataType.isEmpty()) {
               info.setColumnType(dataType);
            }
         }
      }

      return info;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkTrap(@ClusterProxyKey String runtimeId, TextPropertyDialogModel model,
                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(runtimeId, principal);
      TextVSAssembly textVSAssembly =
         (TextVSAssembly) rvs.getViewsheet().getAssembly(objectId);

      if(textVSAssembly == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo =
         (VSAssemblyInfo) Tool.clone(textVSAssembly.getVSAssemblyInfo());
      TextVSAssemblyInfo newAssemblyInfo =
         (TextVSAssemblyInfo) Tool.clone(textVSAssembly.getVSAssemblyInfo());
      setOutputValues(newAssemblyInfo, model, rvs, principal);
      KpiCardForm.apply(model.getCardPaneModel(), newAssemblyInfo);

      return trapService.checkTrap(rvs, oldAssemblyInfo, newAssemblyInfo);
   }

   private void setOutputValues(TextVSAssemblyInfo textAssemblyInfo,
                                TextPropertyDialogModel model,
                                RuntimeViewsheet rvs,
                                Principal principal)
      throws Exception
   {
      ScalarBindingInfo info = new ScalarBindingInfo();
      DataOutputPaneModel dataOutputPaneModel = model.getDataOutputPaneModel();
      checkReadPermission(queryManagerService, textAssemblyInfo, dataOutputPaneModel,
                          model.getCardPaneModel(), principal);

      if(dataOutputPaneModel.getTable() != null) {
         info.setTableName(dataOutputPaneModel.getTable());
         info.setColumnValue(dataOutputPaneModel.getColumn());
         info.setColumnType(dataOutputPaneModel.getColumnType() == null ?
                               XSchema.STRING : dataOutputPaneModel.getColumnType());
         info.setScale(dataOutputPaneModel.getMagnitude());
         String formula = dataOutputPaneModel.getAggregate();
         info.setAggregateValue(formula);

         if(dataOutputPaneModel.getWith() != null) {
            info.setColumn2Value(dataOutputPaneModel.getWith());
         }

         info.setNValue(dataOutputPaneModel.getNum());

         if(formula != null && !formula.isEmpty() && !"=".equals(formula)) {
            AggregateFormula af = AggregateFormula.getFormula(formula);
            String dataType = af == null ? null : af.getDataType();

            if(dataType != null && !dataType.isEmpty()) {
               info.setColumnType(dataType);
            }
         }
      }

      textAssemblyInfo.setScalarBindingInfo(info);
   }

   private static String getBoundTable(OutputVSAssemblyInfo info) {
      ScalarBindingInfo binding = info.getScalarBindingInfo();
      return binding == null ? null : binding.getTableName();
   }

   private final ViewsheetService engine;
   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSOutputService vsOutputService;
   private final VSDialogService dialogService;
   private final VSTrapService trapService;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final QueryManagerService queryManagerService;
}
