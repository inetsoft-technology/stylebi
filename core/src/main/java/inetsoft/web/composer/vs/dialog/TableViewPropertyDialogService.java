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
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SortInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;

@Service
@ClusterProxy
public class TableViewPropertyDialogService {

   public TableViewPropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                         VSDialogService dialogService,
                                         ViewsheetService viewsheetService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public TableViewPropertyDialogModel getTableViewPropertyDialogModel(@ClusterProxyKey String runtimeId,
                                                                       String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs = null;
      TableVSAssembly tableAssembly;
      TableVSAssemblyInfo tableAssemblyInfo;
      rvs = viewsheetService.getViewsheet(runtimeId, principal);
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow(
         () -> new ExpiredSheetException(runtimeId, principal));

      box.lockRead();

      try {
         vs = rvs.getViewsheet();
         tableAssembly = (TableVSAssembly) vs.getAssembly(objectId);
         tableAssemblyInfo = (TableVSAssemblyInfo) tableAssembly.getVSAssemblyInfo();
      }
      finally {
         box.unlockRead();
      }

      TableViewPropertyDialogModel result = new TableViewPropertyDialogModel();
      TableViewGeneralPaneModel tableViewGeneralPaneModel = result.getTableViewGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         tableViewGeneralPaneModel.getGeneralPropPaneModel();
      TitlePropPaneModel titlePropPaneModel = tableViewGeneralPaneModel.getTitlePropPaneModel();
      TableStylePaneModel tableStylePaneModel = tableViewGeneralPaneModel.getTableStylePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         tableViewGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      TableAdvancedPaneModel tableAdvancedPaneModel = result.getTableAdvancedPaneModel();
      TipPaneModel tipPaneModel = tableAdvancedPaneModel.getTipPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();
      boolean isEmbeddedTable = tableAssemblyInfo instanceof EmbeddedTableVSAssemblyInfo;

      tableViewGeneralPaneModel.setShowMaxRows(!isEmbeddedTable);
      tableViewGeneralPaneModel.setMaxRows(tableAssemblyInfo.getMaxRows());
      tableViewGeneralPaneModel.setShowSubmitOnChange(isEmbeddedTable);
      tableViewGeneralPaneModel.setSubmitOnChange(isEmbeddedTable &&
                                                     Boolean.valueOf(((EmbeddedTableVSAssemblyInfo) tableAssemblyInfo).getSubmitOnChangeValue()));

      titlePropPaneModel.setVisible(tableAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(tableAssemblyInfo.getTitleValue());

      // a classic table offers no rich title
      if(tableAssemblyInfo.getRichTitleContext().modern ||
         tableAssemblyInfo.getRichTitle() != null)
      {
         ChartPropertyDialogService.fillRichTitle(tableAssemblyInfo, titlePropPaneModel);
      }

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(tableAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(tableAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setNameEditable(!tableAssemblyInfo.isWizardTemporary());
      basicGeneralPaneModel.setPrimary(tableAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(tableAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(vs, tableAssemblyInfo.getAbsoluteName()));

      tableStylePaneModel.setTableStyle(tableAssemblyInfo.getTableStyleValue());
      tableStylePaneModel.setStyleTree(dialogService.getStyleTree(rvs, principal, false));

      Point pos = dialogService.getAssemblyPosition(tableAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(tableAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setTitleHeight(
         VSDensityDefaults.titleHeight(tableAssemblyInfo, tableAssemblyInfo.getTitleHeightValue()));
      sizePositionPaneModel.setTitleHeightFollowsDensity(
         tableAssemblyInfo.getVizMark() == null ? null : !tableAssemblyInfo.isUserTitleHeight());
      sizePositionPaneModel.setContainer(tableAssembly.getContainer() != null);

      PaddingPaneModel paddingPaneModel = tableViewGeneralPaneModel.getPaddingPaneModel();
      Insets padding = tableAssemblyInfo.getPadding();
      paddingPaneModel.setTop(padding.top);
      paddingPaneModel.setLeft(padding.left);
      paddingPaneModel.setBottom(padding.bottom);
      paddingPaneModel.setRight(padding.right);
      // null hides the checkbox: an unmarked table has no default to follow, and the pane then
      // behaves exactly as it did before the checkbox existed
      paddingPaneModel.setFollowsDefault(
         tableAssemblyInfo.getVizMark() == null ? null : !tableAssemblyInfo.isUserPadding());

      PaddingPaneModel cellPaddingPaneModel = tableViewGeneralPaneModel.getCellPaddingPaneModel();
      Insets cellPadding = tableAssemblyInfo.getCellPadding();
      cellPaddingPaneModel.setTop(cellPadding == null ? 0 : cellPadding.top);
      cellPaddingPaneModel.setLeft(cellPadding == null ? 0 : cellPadding.left);
      cellPaddingPaneModel.setBottom(cellPadding == null ? 0 : cellPadding.bottom);
      cellPaddingPaneModel.setRight(cellPadding == null ? 0 : cellPadding.right);
      // null hides the checkbox: an unmarked table has no default to follow, and the pane then
      // behaves exactly as it did before the checkbox existed
      cellPaddingPaneModel.setFollowsDefault(
         tableAssemblyInfo.getVizMark() == null ? null : !tableAssemblyInfo.isUserCellPadding());

      boolean embeddedSource = this.vsObjectPropertyService.isEmbeddedEnabled(rvs, tableAssemblyInfo);
      tableAdvancedPaneModel.setFormVisible(embeddedSource && FormUtil.isFormEnabled());
      tableAdvancedPaneModel.setForm(tableAssemblyInfo.getFormValue());
      tableAdvancedPaneModel.setInsert(tableAssemblyInfo.getInsertValue());
      tableAdvancedPaneModel.setDel(tableAssemblyInfo.getDelValue());
      tableAdvancedPaneModel.setEdit(tableAssemblyInfo.getEditValue());
      tableAdvancedPaneModel.setWriteBack(tableAssemblyInfo.getWriteBackValue());
      tableAdvancedPaneModel.setEnableAdhoc(tableAssemblyInfo.getEnableAdhocValue());
      tableAdvancedPaneModel.setShrinkEnabled(!tableAssemblyInfo.getColumnSelection().isEmpty());
      tableAdvancedPaneModel.setShrink(tableAssemblyInfo.getShrinkValue());

      tipPaneModel.setTipOption(tableAssemblyInfo.getTipOptionValue() == TipVSAssemblyInfo.VIEWTIP_OPTION);
      String tipView = tableAssemblyInfo.getTipViewValue();
      tipView = vs.getAssembly(tipView) != null ? tipView : null;
      tipPaneModel.setTipView(tipView);
      tipPaneModel.setAlpha(tableAssemblyInfo.getAlphaValue() == null ?
                               "100" : tableAssemblyInfo.getAlphaValue());
      String[] flyoverViews = tableAssemblyInfo.getFlyoverViewsValue();
      tipPaneModel.setFlyOverViews(flyoverViews == null ? new String[0] : flyoverViews);
      tipPaneModel.setFlyOnClick(Boolean.valueOf(tableAssemblyInfo.getFlyOnClickValue()));
      tipPaneModel.setTipOnClick(Boolean.valueOf(tableAssemblyInfo.getTipOnClickValue()));
      tipPaneModel.setPopComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, tableAssemblyInfo.getAbsoluteName(), false));
      tipPaneModel.setFlyoverComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, tableAssemblyInfo.getAbsoluteName(), true));
      String srctbl = tableAssemblyInfo.getTableName();
      tipPaneModel.setDataViewEnabled(srctbl != null && !VSUtil.isVSAssemblyBinding(srctbl));

      vsAssemblyScriptPaneModel.scriptEnabled(tableAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(tableAssemblyInfo.getScript() == null ?
                                              "" : tableAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setTablePropertyModel(@ClusterProxyKey String runtimeId, String objectId,
                                     TableViewPropertyDialogModel value, String linkUri,
                                     Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      TableVSAssembly tableAssembly;
      TableVSAssemblyInfo tableAssemblyInfo;

      try {
         viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
         tableAssembly = (TableVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
         tableAssemblyInfo = (TableVSAssemblyInfo) Tool.clone(tableAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      TableViewGeneralPaneModel tableViewGeneralPaneModel = value.getTableViewGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         tableViewGeneralPaneModel.getGeneralPropPaneModel();
      TitlePropPaneModel titlePropPaneModel = tableViewGeneralPaneModel.getTitlePropPaneModel();
      TableStylePaneModel tableStylePaneModel = tableViewGeneralPaneModel.getTableStylePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         tableViewGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      TableAdvancedPaneModel tableAdvancedPaneModel = value.getTableAdvancedPaneModel();
      TipPaneModel tipPaneModel = tableAdvancedPaneModel.getTipPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      if(tableViewGeneralPaneModel.getMaxRows() < 0) {
         throw new IllegalArgumentException(
            "'maxRows' must be 0 or greater; " + tableViewGeneralPaneModel.getMaxRows() +
            " is not a valid row limit.");
      }

      if(tableAdvancedPaneModel.isForm() && tableAdvancedPaneModel.isEnableAdhoc()) {
         throw new IllegalArgumentException(
            "'form' and 'enableAdhoc' cannot both be true on a table: enabling form input " +
            "turns off ad hoc editing in the Composer UI, and enabling ad hoc editing turns " +
            "off form input. Set at most one of them.");
      }

      if(tableViewGeneralPaneModel.isShowSubmitOnChange()) {
         ((EmbeddedTableVSAssemblyInfo) tableAssemblyInfo).setSubmitOnChangeValue(
            tableViewGeneralPaneModel.isSubmitOnChange());
      }

      tableAssemblyInfo.setMaxRows(tableViewGeneralPaneModel.getMaxRows());

      tableAssemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      ChartPropertyDialogService.applyRichTitle(tableAssemblyInfo, titlePropPaneModel);

      tableAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      tableAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      tableAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      tableAssemblyInfo.setTableStyleValue(tableStylePaneModel.getTableStyle());

      dialogService.setAssemblySize(tableAssemblyInfo, sizePositionPaneModel);
      dialogService.setAssemblyPosition(tableAssemblyInfo, sizePositionPaneModel);
      Boolean followsDensity = sizePositionPaneModel.getTitleHeightFollowsDensity();

      if(followsDensity == null) {
         if(sizePositionPaneModel.getTitleHeight() != tableAssemblyInfo.getTitleHeightValue()) {
            tableAssemblyInfo.setUserTitleHeight(true);
            tableAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
         }
      }
      else if(followsDensity) {
         tableAssemblyInfo.setUserTitleHeight(false);
         tableAssemblyInfo.setTitleHeightValue(tableAssemblyInfo.getLegacyTitleHeight());
      }
      else {
         tableAssemblyInfo.setUserTitleHeight(true);
         tableAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
      }

      PaddingPaneModel paddingPaneModel = tableViewGeneralPaneModel.getPaddingPaneModel();
      Insets editedPadding = new Insets(
         paddingPaneModel.getTop(), paddingPaneModel.getLeft(),
         paddingPaneModel.getBottom(), paddingPaneModel.getRight());
      Boolean paddingFollowsDefault = paddingPaneModel.getFollowsDefault();

      if(paddingFollowsDefault == null) {
         // no checkbox was shown, so this table is not marked; store only a real edit
         if(!editedPadding.equals(tableAssemblyInfo.getPadding())) {
            tableAssemblyInfo.setUserPadding(true);
            tableAssemblyInfo.setPadding(editedPadding);
         }
      }
      else if(paddingFollowsDefault) {
         // clear the opinion and let the default decide, the same shape Revert uses. Storing the
         // legacy inset here would pin the tier now that the value is seeded rather than resolved
         tableAssemblyInfo.setUserPadding(false);
         tableAssemblyInfo.resetPadding(VizContext.of(tableAssemblyInfo));
      }
      else {
         tableAssemblyInfo.setUserPadding(true);
         tableAssemblyInfo.setPadding(editedPadding);
      }

      PaddingPaneModel cellPaddingPaneModel = tableViewGeneralPaneModel.getCellPaddingPaneModel();
      Insets editedCellPadding = new Insets(
         cellPaddingPaneModel.getTop(), cellPaddingPaneModel.getLeft(),
         cellPaddingPaneModel.getBottom(), cellPaddingPaneModel.getRight());
      Boolean cellPaddingFollowsDefault = cellPaddingPaneModel.getFollowsDefault();
      if(cellPaddingFollowsDefault == null) {
         // no checkbox was shown, so this table is not marked; store only a real edit. the load
         // side shows 0 for an absent padding, so all zeros means none rather than a pinned 0
         if(editedCellPadding.equals(new Insets(0, 0, 0, 0))) {
            tableAssemblyInfo.resetUserCellPadding();
         }
         else if(!editedCellPadding.equals(tableAssemblyInfo.getCellPadding())) {
            tableAssemblyInfo.setCellPadding(editedCellPadding, CompositeValue.Type.USER);
         }
      }
      else if(cellPaddingFollowsDefault) {
         // clear the opinion and re-seed from the tier in force: the seed stood still while the
         // author value held. Writing the density value into the USER tier would pin this tier
         tableAssemblyInfo.resetCellPadding(VizContext.of(tableAssemblyInfo));
      }
      else {
         tableAssemblyInfo.setCellPadding(editedCellPadding, CompositeValue.Type.USER);
      }

      if(!tableAssemblyInfo.isForm() && tableAdvancedPaneModel.isForm()) {
         ColumnSelection columnSelection = tableAssemblyInfo.getColumnSelection();
         ColumnSelection cloneSelection = (ColumnSelection) Tool.clone(columnSelection);
         columnSelection.clear();

         for(int i = 0; i < cloneSelection.getAttributeCount(); i++) {
            ColumnRef ref = (ColumnRef) cloneSelection.getAttribute(i);

            if(ref == null) {
               continue;
            }

            columnSelection.addAttribute(i, FormRef.toFormRef(ref));
         }
      }

      if(tableAssemblyInfo.isForm() && !tableAdvancedPaneModel.isForm()) {
         tableAssemblyInfo.getHiddenColumns().removeAllAttributes();
         SortInfo sortInfo = tableAssemblyInfo.getSortInfo();

         if(sortInfo != null) {
            sortInfo.removeUnboundSorts(
               tableAssemblyInfo.getColumnSelection(), tableAssemblyInfo.getHiddenColumns());
         }
      }

      tableAssemblyInfo.setShrinkValue(tableAdvancedPaneModel.isShrink());
      tableAssemblyInfo.setFormValue(tableAdvancedPaneModel.isForm());
      tableAssemblyInfo.setInsertValue(tableAdvancedPaneModel.isInsert());
      tableAssemblyInfo.setDelValue(tableAdvancedPaneModel.isDel());
      tableAssemblyInfo.setEditValue(tableAdvancedPaneModel.isEdit());
      tableAssemblyInfo.setWriteBackValue(tableAdvancedPaneModel.isWriteBack());
      tableAssemblyInfo.setEnableAdhocValue(tableAdvancedPaneModel.isEnableAdhoc());

      if(tipPaneModel.isTipOption() && !tableAdvancedPaneModel.isForm()) {
         tableAssemblyInfo.setTipOptionValue(TipVSAssemblyInfo.VIEWTIP_OPTION);
         String str = tipPaneModel.getAlpha();
         tableAssemblyInfo.setAlphaValue(str != null && str.length() > 0 ? str : null);

         if(tipPaneModel.getTipView() != null && !"null".equals(tipPaneModel.getTipView())) {
            tableAssemblyInfo.setTipViewValue(tipPaneModel.getTipView());
         }
         else {
            tableAssemblyInfo.setTipViewValue(null);
         }
      }
      else {
         tableAssemblyInfo.setTipOptionValue(TipVSAssemblyInfo.TOOLTIP_OPTION);
         tableAssemblyInfo.setTipViewValue(null);
      }

      if(!tableAdvancedPaneModel.isForm()) {
         String[] flyovers = VSUtil.getValidFlyovers(tipPaneModel.getFlyOverViews(),
                                                     viewsheet.getViewsheet());
         tableAssemblyInfo.setFlyoverViewsValue(flyovers);
      }
      else {
         tableAssemblyInfo.setFlyoverViewsValue(new String[0]);
      }

      tableAssemblyInfo.setFlyOnClickValue(tipPaneModel.isFlyOnClick() + "");
      tableAssemblyInfo.setTipOnClickValue(tipPaneModel.isTipOnClick() + "");

      if(vsAssemblyScriptPaneModel != null) {
         tableAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
         tableAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());
      }

      tableAssemblyInfo.resetRColumnWidths();

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, tableAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher, true, value.getRevision());

      return null;
   }


   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
}
