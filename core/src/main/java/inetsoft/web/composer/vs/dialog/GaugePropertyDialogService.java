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
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.springframework.stereotype.Service;
import java.awt.*;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

@Service
@ClusterProxy
public class GaugePropertyDialogService {

   public GaugePropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                     VSOutputService vsOutputService,
                                     VSDialogService dialogService,
                                     ViewsheetService viewsheetService,
                                     VSTrapService trapService,
                                     VSAssemblyInfoHandler assemblyInfoHandler,
                                     QueryManagerService queryManagerService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.vsOutputService = vsOutputService;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
      this.trapService = trapService;
      this.assemblyInfoHandler = assemblyInfoHandler;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public GaugePropertyDialogModel getGaugePropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                               String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      GaugeVSAssembly gaugeAssembly;
      GaugeVSAssemblyInfo gaugeAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         gaugeAssembly = (GaugeVSAssembly) vs.getAssembly(objectId);
         gaugeAssemblyInfo = (GaugeVSAssemblyInfo) gaugeAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      GaugePropertyDialogModel result = new GaugePropertyDialogModel();
      GaugeGeneralPaneModel gaugeGeneralPaneModel = result.getGaugeGeneralPaneModel();
      OutputGeneralPaneModel outputGeneralPaneModel =
         gaugeGeneralPaneModel.getOutputGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         outputGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      NumberRangePaneModel numberRangePaneModel =
         gaugeGeneralPaneModel.getNumberRangePaneModel();
      FacePaneModel facePaneModel = gaugeGeneralPaneModel.getFacePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         gaugeGeneralPaneModel.getSizePositionPaneModel();
      DataOutputPaneModel dataOutputPaneModel = result.getDataOutputPaneModel();
      GaugeAdvancedPaneModel gaugeAdvancedPaneModel = result.getGaugeAdvancedPaneModel();
      RangePaneModel rangePaneModel = gaugeAdvancedPaneModel.getRangePaneModel();
      PaddingPaneModel paddingPaneModel = gaugeGeneralPaneModel.getPaddingPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();
      TipPaneModel tipPaneModel = gaugeGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipCustomizeDialogModel = tipPaneModel.getTipCustomizeDialogModel();
      String[] dataRefList = VSUtil.getDataRefList(gaugeAssemblyInfo, rvs);
      String[] availableTipValues = VSUtil.getAvailableTipValues(dataRefList);
      tipCustomizeDialogModel.setDataRefList(dataRefList);
      tipCustomizeDialogModel.setAvailableTipValues(availableTipValues);

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(gaugeAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(gaugeAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setVisible(gaugeAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setPrimary(gaugeAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setShowShadowCheckbox(true);
      basicGeneralPaneModel.setShadow(gaugeAssemblyInfo.getShadowValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, gaugeAssemblyInfo.getAbsoluteName()));

      numberRangePaneModel.setMin(gaugeAssemblyInfo.getMinValue());
      numberRangePaneModel.setMax(gaugeAssemblyInfo.getMaxValue());
      numberRangePaneModel.setMinorIncrement(gaugeAssemblyInfo.getMinorIncValue());
      numberRangePaneModel.setMajorIncrement(gaugeAssemblyInfo.getMajorIncValue());

      facePaneModel.setFace(gaugeAssemblyInfo.getFace());

      Point pos = dialogService.getAssemblyPosition(gaugeAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(gaugeAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setContainer(gaugeAssembly.getContainer() != null);

      tipPaneModel.setTipOption(gaugeAssemblyInfo.getTooltipVisibleValue());
      String customTip = gaugeAssemblyInfo.getCustomTooltipStringValue();

      if(customTip != null && !customTip.isEmpty()) {
         tipCustomizeDialogModel.setCustomRB(TipCustomizeDialogModel.TipFormat.CUSTOM);
         tipCustomizeDialogModel.setCustomTip(customTip);
         tipCustomizeDialogModel.setCombinedSupported(false);
      }
      else {
         tipCustomizeDialogModel.setCustomRB(TipCustomizeDialogModel.TipFormat.DEFAULT);
         tipCustomizeDialogModel.setCombinedSupported(false);
      }

      paddingPaneModel.setTop(gaugeAssemblyInfo.getPadding().top);
      paddingPaneModel.setLeft(gaugeAssemblyInfo.getPadding().left);
      paddingPaneModel.setBottom(gaugeAssemblyInfo.getPadding().bottom);
      paddingPaneModel.setRight(gaugeAssemblyInfo.getPadding().right);

      ScalarBindingInfo outputBinding = gaugeAssemblyInfo.getScalarBindingInfo();
      dataOutputPaneModel.setTargetTree(
         this.vsOutputService.getOutputTablesTree(rvs, principal));
      dataOutputPaneModel.setLogicalModel(vs.getBaseEntry() != null &&
                                             vs.getBaseEntry().getType() == AssetEntry.Type.LOGIC_MODEL);
      dataOutputPaneModel.setGrayedOutFields(assemblyInfoHandler.getGrayedOutFields(rvs));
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

      gaugeAdvancedPaneModel.setShowValue(gaugeAssemblyInfo.getLabelVisibleValue());
      gaugeAdvancedPaneModel.setShowMarker(gaugeAssemblyInfo.getMarkerVisibleValue());
      gaugeAdvancedPaneModel.setShowRangeBand(gaugeAssemblyInfo.getRangeBandVisibleValue());
      gaugeAdvancedPaneModel.setCaption(gaugeAssemblyInfo.getCaptionValue());
      String captionColor = gaugeAssemblyInfo.getCaptionColorValue();
      gaugeAdvancedPaneModel.setCaptionColor(hexColor(captionColor));
      // a variable or expression cannot be shown in the colour editor; keep it for the save
      gaugeAdvancedPaneModel.setCaptionColorRaw(
         captionColor != null && hexColor(captionColor) == null ? captionColor : null);
      String targetColor = gaugeAssemblyInfo.getTargetColorValue();
      gaugeAdvancedPaneModel.setTargetColor(hexColor(targetColor));
      gaugeAdvancedPaneModel.setTargetColorRaw(
         targetColor != null && hexColor(targetColor) == null ? targetColor : null);

      readCaptionFont(gaugeAssemblyInfo.getCaptionFontValue(), gaugeAdvancedPaneModel);

      rangePaneModel.setGradient(gaugeAssemblyInfo.isRangeGradientValue());
      rangePaneModel.setTargetValue(gaugeAssemblyInfo.getTargetValue());
      String[] rangeValues = gaugeAssemblyInfo.getRangeValues();
      String[] rangePaneValues = rangePaneModel.getRangeValues();

      for(int i = 0; i < rangePaneValues.length; i++) {
         if(rangeValues != null && i < rangeValues.length && rangeValues[i] != null) {
            rangePaneValues[i] = rangeValues[i];
         }
         else {
            rangePaneValues[i] = "";
         }
      }

      Color[] rangeColorValues = gaugeAssemblyInfo.getRangeColorsValue();
      String[] rangePaneColorValues = rangePaneModel.getRangeColorValues();

      for(int i = 0; i < rangePaneColorValues.length; i++) {
         if(rangeColorValues != null && i < rangeColorValues.length &&
            rangeColorValues[i] != null)
         {
            rangePaneColorValues[i] = "#" +
               Integer.toHexString(rangeColorValues[i].getRGB()).substring(2);
         }
         else {
            rangePaneColorValues[i] = null;
         }
      }

      vsAssemblyScriptPaneModel.scriptEnabled(gaugeAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(gaugeAssemblyInfo.getScript() == null ?
                                              "" : gaugeAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setGaugePropertyDialogModel(@ClusterProxyKey String runtimeId, String objectId,
                                           GaugePropertyDialogModel value, String linkUri,
                                           Principal principal, CommandDispatcher commandDispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      GaugeVSAssemblyInfo gaugeAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         GaugeVSAssembly gaugeAssembly = (GaugeVSAssembly) vs.getAssembly(objectId);
         gaugeAssemblyInfo = (GaugeVSAssemblyInfo) Tool.clone(gaugeAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      GaugeGeneralPaneModel gaugeGeneralPaneModel = value.getGaugeGeneralPaneModel();
      OutputGeneralPaneModel outputGeneralPaneModel =
         gaugeGeneralPaneModel.getOutputGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = outputGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      NumberRangePaneModel numberRangePaneModel = gaugeGeneralPaneModel.getNumberRangePaneModel();
      FacePaneModel facePaneModel = gaugeGeneralPaneModel.getFacePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         gaugeGeneralPaneModel.getSizePositionPaneModel();
      DataOutputPaneModel dataOutputPaneModel = value.getDataOutputPaneModel();
      GaugeAdvancedPaneModel gaugeAdvancedPaneModel = value.getGaugeAdvancedPaneModel();
      RangePaneModel rangePaneModel = gaugeAdvancedPaneModel.getRangePaneModel();
      PaddingPaneModel paddingPaneModel = gaugeGeneralPaneModel.getPaddingPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();
      TipPaneModel tipPaneModel = gaugeGeneralPaneModel.getTipPaneModel();
      TipCustomizeDialogModel tipCustomizeDialogModel = tipPaneModel.getTipCustomizeDialogModel();

      gaugeAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      gaugeAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());
      gaugeAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      gaugeAssemblyInfo.setShadowValue(basicGeneralPaneModel.isShadow());

      gaugeAssemblyInfo.setMinValue(numberRangePaneModel.getMin());
      gaugeAssemblyInfo.setMaxValue(numberRangePaneModel.getMax());
      gaugeAssemblyInfo.setMinorIncValue(numberRangePaneModel.getMinorIncrement());
      gaugeAssemblyInfo.setMajorIncValue(numberRangePaneModel.getMajorIncrement());

      gaugeAssemblyInfo.setFace(facePaneModel.getFace());
      gaugeAssemblyInfo.setPadding(new Insets(paddingPaneModel.getTop(),
                                              paddingPaneModel.getLeft(),
                                              paddingPaneModel.getBottom(),
                                              paddingPaneModel.getRight()));

      gaugeAssemblyInfo.setTooltipVisibleValue(tipPaneModel.isTipOption());

      if(tipCustomizeDialogModel.getCustomRB() == TipCustomizeDialogModel.TipFormat.CUSTOM) {
         String customTip = tipCustomizeDialogModel.getCustomTip();
         customTip = (customTip == null || customTip.isEmpty()) ? null : customTip;
         gaugeAssemblyInfo.setCustomTooltipStringValue(customTip);
      }
      else {
         gaugeAssemblyInfo.setCustomTooltipStringValue(null);
      }

      dialogService.setAssemblySize(gaugeAssemblyInfo, sizePositionPaneModel);
      dialogService.setAssemblyPosition(gaugeAssemblyInfo, sizePositionPaneModel);

      ScalarBindingInfo info = new ScalarBindingInfo();

      if(dataOutputPaneModel.getTable() != null) {
         // a cube table is resolved from its data source without a permission check, so
         // check a newly bound one before it is set (Bug #77427)
         queryManagerService.checkNewCubeTableReadPermission(
            dataOutputPaneModel.getTable(), getBoundTable(gaugeAssemblyInfo), principal);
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

      gaugeAssemblyInfo.setScalarBindingInfo(info);
      gaugeAssemblyInfo.setLabelVisibleValue(gaugeAdvancedPaneModel.isShowValue());
      gaugeAssemblyInfo.setMarkerVisibleValue(gaugeAdvancedPaneModel.isShowMarker());
      gaugeAssemblyInfo.setRangeBandVisibleValue(gaugeAdvancedPaneModel.isShowRangeBand());
      gaugeAssemblyInfo.setCaptionValue(gaugeAdvancedPaneModel.getCaption());
      gaugeAssemblyInfo.setCaptionColorValue(
         colorDesignValue(gaugeAdvancedPaneModel.getCaptionColor(),
                          gaugeAdvancedPaneModel.getCaptionColorRaw()));
      gaugeAssemblyInfo.setTargetColorValue(
         colorDesignValue(gaugeAdvancedPaneModel.getTargetColor(),
                          gaugeAdvancedPaneModel.getTargetColorRaw()));
      gaugeAssemblyInfo.setCaptionFontValue(writeCaptionFont(gaugeAdvancedPaneModel));
      List<Color> rangeColorValues = new ArrayList<>();

      for(String rangePaneColorValue : rangePaneModel.getRangeColorValues()) {
         if(rangePaneColorValue != null && !rangePaneColorValue.isEmpty()) {
            rangeColorValues.add(Color.decode(rangePaneColorValue));
         }
         else {
            rangeColorValues.add(null);
         }
      }

      gaugeAssemblyInfo.setRangeColorsValue(rangeColorValues.toArray(new Color[0]));
      gaugeAssemblyInfo.setRangeValues(rangePaneModel.getRangeValues());
      gaugeAssemblyInfo.setRangeGradientValue(rangePaneModel.isGradient());
      gaugeAssemblyInfo.setTargetValue(rangePaneModel.getTargetValue());

      gaugeAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      gaugeAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         rvs, gaugeAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri, principal,
         commandDispatcher, true, value.getRevision());

      return null;
   }

   private static final java.util.Set<String> CAPTION_STYLES =
      java.util.Set.of("PLAIN", "BOLD", "ITALIC", "BOLDITALIC", "BOLD ITALIC");

   /** The #rrggbb of a design colour value, or null when it is empty or not a plain colour. */
   static String hexColor(String design) {
      if(design == null || design.isEmpty()) {
         return null;
      }

      try {
         Color c = Tool.getColorData(design);
         return c == null ? null : "#" + Integer.toHexString(c.getRGB()).substring(2);
      }
      catch(Exception ignore) {
         return null;
      }
   }

   /**
    * The design value to save for a colour field: the picked colour, else the variable or
    * expression the field could not show, else none.
    */
   static String colorDesignValue(String picked, String raw) {
      String design = captionColorValue(picked);
      return design == null && raw != null && !raw.isEmpty() ? raw : design;
   }

   /** The design value of a colour the dialog sent (#rrggbb), or null when there is none. */
   static String captionColorValue(String color) {
      if(color == null || color.isEmpty()) {
         return null;
      }

      try {
         return Integer.toString(Color.decode(color).getRGB());
      }
      catch(NumberFormatException e) {
         // transparent or another non-colour entry from the picker
         return null;
      }
   }

   /**
    * The caption font string ("Family-STYLE-size") of the dialog's font fields, or null when
    * they are all at the face default.
    */
   static String writeCaptionFont(GaugeAdvancedPaneModel model) {
      String family = model.getCaptionFontFamily();
      boolean defaultFamily = family == null || family.isEmpty() || "Default".equals(family);

      if(defaultFamily && model.getCaptionFontSize() <= 0 && !model.isCaptionBold() &&
         !model.isCaptionItalic())
      {
         // untouched fields keep a font the fields cannot express (a variable, an expression)
         String raw = model.getCaptionFontRaw();
         return raw == null || raw.isEmpty() ? null : raw;
      }

      String style = model.isCaptionBold() ? (model.isCaptionItalic() ? "BOLDITALIC" : "BOLD") :
         model.isCaptionItalic() ? "ITALIC" : "PLAIN";
      // size 0 keeps the face's own default caption size
      int size = Math.max(0, model.getCaptionFontSize());
      return (defaultFamily ? "Default" : family) + "-" + style + "-" + size;
   }

   /** Fill the dialog's caption font fields from a "Family-STYLE-size" string. */
   static void readCaptionFont(String font, GaugeAdvancedPaneModel model) {
      model.setCaptionFontFamily("Default");
      model.setCaptionFontSize(0);
      model.setCaptionBold(false);
      model.setCaptionItalic(false);
      model.setCaptionFontRaw(null);

      if(font == null || font.isEmpty()) {
         return;
      }

      int last = font.lastIndexOf('-');
      int prev = last > 0 ? font.lastIndexOf('-', last - 1) : -1;
      String style = prev > 0 ? font.substring(prev + 1, last).trim().toUpperCase() : null;

      try {
         if(style == null || !CAPTION_STYLES.contains(style)) {
            throw new NumberFormatException(font);
         }

         model.setCaptionFontSize(Math.max(0, Integer.parseInt(font.substring(last + 1).trim())));
      }
      catch(NumberFormatException ignore) {
         // not a font the fields express (a variable, an expression, extra attributes)
         model.setCaptionFontRaw(font);
         return;
      }

      model.setCaptionFontFamily(font.substring(0, prev));
      model.setCaptionBold(style.contains("BOLD"));
      model.setCaptionItalic(style.contains("ITALIC"));
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public VSTableTrapModel checkTrap(@ClusterProxyKey String runtimeId, GaugePropertyDialogModel model,
                                     String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      GaugeVSAssembly gaugeVSAssembly =
         (GaugeVSAssembly) rvs.getViewsheet().getAssembly(objectId);

      if(gaugeVSAssembly == null) {
         return VSTableTrapModel.builder()
            .showTrap(false)
            .build();
      }

      VSAssemblyInfo oldAssemblyInfo =
         (VSAssemblyInfo) Tool.clone(gaugeVSAssembly.getVSAssemblyInfo());
      GaugeVSAssemblyInfo newAssemblyInfo =
         (GaugeVSAssemblyInfo) Tool.clone(gaugeVSAssembly.getVSAssemblyInfo());
      setOutputValues(newAssemblyInfo, model, rvs, principal);

      return trapService.checkTrap(rvs, oldAssemblyInfo, newAssemblyInfo);
   }

   private void setOutputValues(GaugeVSAssemblyInfo gaugeAssemblyInfo,
                                GaugePropertyDialogModel model,
                                RuntimeViewsheet rvs,
                                Principal principal)
      throws Exception
   {
      DataOutputPaneModel dataOutputPaneModel = model.getDataOutputPaneModel();
      ScalarBindingInfo info = new ScalarBindingInfo();

      if(dataOutputPaneModel.getTable() != null) {
         // a cube table is resolved from its data source without a permission check, so
         // check a newly bound one before it is set (Bug #77427)
         queryManagerService.checkNewCubeTableReadPermission(
            dataOutputPaneModel.getTable(), getBoundTable(gaugeAssemblyInfo), principal);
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

      gaugeAssemblyInfo.setScalarBindingInfo(info);
   }

   private static String getBoundTable(OutputVSAssemblyInfo info) {
      ScalarBindingInfo binding = info.getScalarBindingInfo();
      return binding == null ? null : binding.getTableName();
   }

   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSOutputService vsOutputService;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
   private final VSTrapService trapService;
   private final VSAssemblyInfoHandler assemblyInfoHandler;
   private final QueryManagerService queryManagerService;
}
