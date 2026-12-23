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
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.internal.table.TableTool;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.util.script.ScriptException;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;
import java.util.Arrays;
import java.util.Optional;

@Service
@ClusterProxy
public class CalcTablePropertyDialogService {
   public CalcTablePropertyDialogService(
      VSObjectPropertyService vsObjectPropertyService,
      VSDialogService dialogService,
      ViewsheetService viewsheetService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public CalcTablePropertyDialogModel getCalcTablePropertyDialogModel(
      @ClusterProxyKey String runtimeId,
      String objectId,
      double scrollX,
      Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet vs = rvs.getViewsheet();
      CalcTableVSAssembly calcTableAssembly = (CalcTableVSAssembly) vs.getAssembly(objectId);
      CalcTableVSAssemblyInfo calcTableAssemblyInfo =
         (CalcTableVSAssemblyInfo) calcTableAssembly.getVSAssemblyInfo();
      VSTableLens lens;

      try {
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isEmpty()) {
            lens = null;
         }
         else {
            String name = calcTableAssemblyInfo.getAbsoluteName();
            boolean detail = name.startsWith(Assembly.DETAIL);

            if(detail) {
               name = name.substring(Assembly.DETAIL.length());
            }

            lens = box.get().getVSTableLens(name, detail);
         }
      }
      catch(Exception e) {
         if(e instanceof ScriptException) {
            lens = null;
         }
         else {
            //TODO decide what to do with exception
            throw e;
         }
      }

      CalcTablePropertyDialogModel result = new CalcTablePropertyDialogModel();
      TableViewGeneralPaneModel tableViewGeneralPaneModel =
         result.getTableViewGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel =
         tableViewGeneralPaneModel.getGeneralPropPaneModel();
      TitlePropPaneModel titlePropPaneModel =
         tableViewGeneralPaneModel.getTitlePropPaneModel();
      TableStylePaneModel tableStylePaneModel =
         tableViewGeneralPaneModel.getTableStylePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         tableViewGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel =
         generalPropPaneModel.getBasicGeneralPaneModel();
      CalcTableAdvancedPaneModel advPane =
         result.getCalcTableAdvancedPaneModel();
      TipPaneModel tipPaneModel =
         advPane.getTipPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel =
         VSAssemblyScriptPaneModel.builder();

      tableViewGeneralPaneModel.setShowMaxRows(true);
      tableViewGeneralPaneModel.setMaxRows(calcTableAssemblyInfo.getMaxRows());

      titlePropPaneModel.setVisible(calcTableAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(calcTableAssemblyInfo.getTitleValue());

      // a classic table offers no rich title
      if(calcTableAssemblyInfo.getRichTitleContext().modern ||
         calcTableAssemblyInfo.getRichTitle() != null)
      {
         ChartPropertyDialogService.fillRichTitle(calcTableAssemblyInfo, titlePropPaneModel);
      }

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(calcTableAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(calcTableAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(calcTableAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(calcTableAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, calcTableAssemblyInfo.getAbsoluteName()));

      tableStylePaneModel.setTableStyle(calcTableAssemblyInfo.getTableStyleValue());
      tableStylePaneModel.setStyleTree(dialogService.getStyleTree(rvs, principal, true));

      Point pos = dialogService.getAssemblyPosition(calcTableAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(calcTableAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setTitleHeight(
         VSDensityDefaults.titleHeight(calcTableAssemblyInfo, calcTableAssemblyInfo.getTitleHeightValue()));
      sizePositionPaneModel.setTitleHeightFollowsDensity(
         calcTableAssemblyInfo.getVizMark() == null ? null :
            !calcTableAssemblyInfo.isUserTitleHeight());
      sizePositionPaneModel.setContainer(calcTableAssembly.getContainer() != null);

      PaddingPaneModel paddingPaneModel = tableViewGeneralPaneModel.getPaddingPaneModel();
      Insets padding = calcTableAssemblyInfo.getPadding();
      paddingPaneModel.setTop(padding.top);
      paddingPaneModel.setLeft(padding.left);
      paddingPaneModel.setBottom(padding.bottom);
      paddingPaneModel.setRight(padding.right);
      // null hides the checkbox: an unmarked table has no default to follow, and the pane then
      // behaves exactly as it did before the checkbox existed
      paddingPaneModel.setFollowsDefault(
         calcTableAssemblyInfo.getVizMark() == null ? null :
            !calcTableAssemblyInfo.isUserPadding());

      PaddingPaneModel cellPaddingPaneModel = tableViewGeneralPaneModel.getCellPaddingPaneModel();
      Insets cellPadding = calcTableAssemblyInfo.getCellPadding();
      cellPaddingPaneModel.setTop(cellPadding == null ? 0 : cellPadding.top);
      cellPaddingPaneModel.setLeft(cellPadding == null ? 0 : cellPadding.left);
      cellPaddingPaneModel.setBottom(cellPadding == null ? 0 : cellPadding.bottom);
      cellPaddingPaneModel.setRight(cellPadding == null ? 0 : cellPadding.right);
      // null hides the checkbox: an unmarked table has no default to follow, and the pane then
      // behaves exactly as it did before the checkbox existed
      cellPaddingPaneModel.setFollowsDefault(
         calcTableAssemblyInfo.getVizMark() == null ? null :
            !calcTableAssemblyInfo.isUserCellPadding());

      advPane.setShrink(calcTableAssemblyInfo.getShrinkValue());
      advPane.setTrailerColCount(calcTableAssemblyInfo.getTrailerColCount());
      advPane.setTrailerRowCount(calcTableAssemblyInfo.getTrailerRowCount());
      advPane.setFillBlankWithZero(calcTableAssemblyInfo.getFillBlankWithZeroValue());
      advPane.setSortOthersLast(calcTableAssemblyInfo.getSortOthersLastValue());
      advPane.setSortOthersLastEnabled(calcTableAssemblyInfo.isSortOthersLastEnabled());

      if(lens != null) {
         advPane.setHeaderColCount(BaseTableService.getHeaderColCount(calcTableAssembly, lens));
         advPane.setHeaderRowCount(BaseTableService.getHeaderRowCount(calcTableAssembly, lens));
         advPane.setApproxVisibleRows(getApproxVisibleRows(lens, calcTableAssembly));
         advPane.setApproxVisibleCols(getApproxVisibleCols(lens, scrollX, calcTableAssembly));
         advPane.setRowCount(lens.getRowCount());
         advPane.setColCount(lens.getColCount());
      }
      else {
         advPane.setApproxVisibleRows(1);
         advPane.setApproxVisibleCols(1);
         advPane.setRowCount(1);
         advPane.setColCount(1);
      }

      tipPaneModel.setTipOption(
         calcTableAssemblyInfo.getTipOptionValue() == TipVSAssemblyInfo.VIEWTIP_OPTION);
      tipPaneModel.setTipView(calcTableAssemblyInfo.getTipViewValue());
      tipPaneModel.setAlpha(calcTableAssemblyInfo.getAlphaValue() == null ?
                               "100" : calcTableAssemblyInfo.getAlphaValue());
      String[] flyoverViews = calcTableAssemblyInfo.getFlyoverViewsValue();
      tipPaneModel.setFlyOverViews(flyoverViews == null ? new String[0] : flyoverViews);
      tipPaneModel.setFlyOnClick(
         Boolean.valueOf(calcTableAssemblyInfo.getFlyOnClickValue()));
      tipPaneModel.setTipOnClick(
         Boolean.valueOf(calcTableAssemblyInfo.getTipOnClickValue()));
      tipPaneModel.setPopComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, calcTableAssemblyInfo.getAbsoluteName(), false));
      tipPaneModel.setFlyoverComponents(
         this.vsObjectPropertyService.getSupportedTablePopComponents(
            rvs, calcTableAssemblyInfo.getAbsoluteName(), true));
      String srctbl = calcTableAssemblyInfo.getTableName();
      tipPaneModel.setDataViewEnabled(srctbl != null && !VSUtil.isVSAssemblyBinding(srctbl));

      vsAssemblyScriptPaneModel.scriptEnabled(calcTableAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(calcTableAssemblyInfo.getScript() == null ?
                                              "" : calcTableAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }



   private int getHeaderHeight(VSTableLens lens, boolean isWrapped, int headerRowCount,
                               CalcTableVSAssemblyInfo calcTableAssemblyInfo)
   {
      int tableHeight = 0;

      try {
         if(isWrapped) {
            tableHeight = BaseTableService.getHeaderRowPositions(
               lens, isWrapped, headerRowCount, calcTableAssemblyInfo)[headerRowCount];
         }
         else {
            tableHeight = Arrays.stream(calcTableAssemblyInfo.getHeaderRowHeights()).sum();
         }
      } catch(Exception e) {
      }

      return tableHeight;
   }

   private double getTableHeight(VSTableLens lens, boolean isWrapped, int headerRowCount,
                                 CalcTableVSAssembly calcTableAssembly)
   {
      CalcTableVSAssemblyInfo calcTableAssemblyInfo =
         (CalcTableVSAssemblyInfo) calcTableAssembly.getVSAssemblyInfo();
      Dimension size = getCalcSize(calcTableAssembly);

      return size.getHeight() - getHeaderHeight(lens, isWrapped, headerRowCount,
                                                calcTableAssemblyInfo) - calcTableAssemblyInfo.getTitleHeight();
   }

   private int getRowPosition(VSTableLens lens, boolean isWrapped, int headerRowcount,
                              CalcTableVSAssemblyInfo calcTableAssemblyInfo)
   {
      int rowCount = lens.getRowCount();
      int dataRowHeight = calcTableAssemblyInfo.getDataRowHeight();

      if(!isWrapped) {
         if(rowCount < headerRowcount) {
            return Arrays.stream(calcTableAssemblyInfo.getHeaderRowHeights()).sum();
         }
         else {
            return dataRowHeight * (rowCount - 1);
         }
      }

      if(rowCount < headerRowcount) {
         return BaseTableService.getHeaderRowPositions(
            lens, isWrapped, headerRowcount, calcTableAssemblyInfo)[rowCount];
      }

      int dataRowCount = Math.max(0, rowCount - headerRowcount);
      lens.initTableGrid(calcTableAssemblyInfo);

      return BaseTableService.getDataRowPositions(
         lens, isWrapped, headerRowcount, dataRowCount, calcTableAssemblyInfo)[dataRowCount];
   }

   private double getApproxVisibleRows(VSTableLens lens,
                                       CalcTableVSAssembly calcTableAssembly)
   {
      CalcTableVSAssemblyInfo calcTableAssemblyInfo =
         (CalcTableVSAssemblyInfo) calcTableAssembly.getVSAssemblyInfo();

      if(lens == null) {
         return 1;
      }

      int rowCount = lens.getRowCount();
      int headerRowcount = BaseTableService.getHeaderRowCount(calcTableAssembly, lens);
      boolean isWrapped = BaseTableService.isWrapped(lens,
                                                        headerRowcount >= rowCount ? 0 : headerRowcount);
      double tableHeight = getTableHeight(lens, isWrapped, headerRowcount,
                                          calcTableAssembly);
      int dataRowHeight = calcTableAssemblyInfo.getDataRowHeight();

      double approxVisibleRows =  isWrapped ? (1d * tableHeight /
         Math.ceil(1d * getRowPosition(lens, isWrapped,
                                       headerRowcount, calcTableAssemblyInfo) / (rowCount - 1)))
         : (1d * tableHeight / (dataRowHeight != 0 ? dataRowHeight : 1));

      return approxVisibleRows;
   }

   private Dimension getCalcSize(CalcTableVSAssembly calcTableAssembly) {
      CalcTableVSAssemblyInfo calcTableAssemblyInfo =
         (CalcTableVSAssemblyInfo) calcTableAssembly.getVSAssemblyInfo();
      Dimension size = calcTableAssemblyInfo.getLayoutSize();

      return (size != null && size.width > 0 && size.height > 0) ?
         size : calcTableAssembly.getViewsheet().getPixelSize(calcTableAssemblyInfo);
   }

   private double getApproxVisibleCols(VSTableLens lens, Double scrollX,
                                       CalcTableVSAssembly calcTableAssembly)
   {
      CalcTableVSAssemblyInfo calcTableAssemblyInfo =
         (CalcTableVSAssemblyInfo) calcTableAssembly.getVSAssemblyInfo();
      final int headerColCount =
         BaseTableService.getHeaderColCount(calcTableAssembly, lens);
      int currentCol = headerColCount;
      double[] colWidths = BaseTableService.getColWidths(calcTableAssembly, lens);
      double approxVisibleCols = 0;
      double headerColW = 0;
      scrollX = scrollX == null ? 0 : scrollX;

      for(int i = 0; i < headerColCount; i++) {
         headerColW += colWidths[i];
      }

      Dimension size = getCalcSize(calcTableAssembly);

      double bodyW = size.getWidth() - headerColW;

      for(int i = headerColCount; i < colWidths.length && scrollX > 0; i++) {
         currentCol++;
         scrollX -= colWidths[i];
      }

      if(scrollX < 0) {
         currentCol--;
         bodyW -= scrollX;
      }

      for(int i = currentCol; i < colWidths.length && bodyW > 0; i++) {
         approxVisibleCols++;
         bodyW -= colWidths[i];
      }

      return approxVisibleCols;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setCalcTablePropertyModel(@ClusterProxyKey String runtimeId,
                                         String objectId,
                                         CalcTablePropertyDialogModel value,
                                         String linkUri,
                                         Principal principal,
                                         CommandDispatcher commandDispatcher)
      throws Exception
   {
      RuntimeViewsheet viewsheet;
      CalcTableVSAssemblyInfo calcTableAssemblyInfo;

      try {
         viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
         CalcTableVSAssembly calcTableAssembly =
            (CalcTableVSAssembly) viewsheet.getViewsheet().getAssembly(objectId);
         calcTableAssemblyInfo =
            (CalcTableVSAssemblyInfo) Tool.clone(calcTableAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         //TODO decide what to do with exception
         throw e;
      }

      TableViewGeneralPaneModel tableViewGeneralPaneModel = value.getTableViewGeneralPaneModel();
      GeneralPropPaneModel generalPropPaneModel = tableViewGeneralPaneModel.getGeneralPropPaneModel();
      TitlePropPaneModel titlePropPaneModel = tableViewGeneralPaneModel.getTitlePropPaneModel();
      TableStylePaneModel tableStylePaneModel = tableViewGeneralPaneModel.getTableStylePaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         tableViewGeneralPaneModel.getSizePositionPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      CalcTableAdvancedPaneModel advPane = value.getCalcTableAdvancedPaneModel();
      TipPaneModel tipPaneModel = advPane.getTipPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();
      // snapshot both counts before they are overwritten; the old row type of a cell is
      // derived from the old header AND old trailer counts
      int oldHeaderRows = calcTableAssemblyInfo.getHeaderRowCount();
      int oldTrailerRows = calcTableAssemblyInfo.getTrailerRowCount();

      calcTableAssemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      ChartPropertyDialogService.applyRichTitle(calcTableAssemblyInfo, titlePropPaneModel);

      calcTableAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      calcTableAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      calcTableAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      calcTableAssemblyInfo.setTableStyleValue(tableStylePaneModel.getTableStyle());
      calcTableAssemblyInfo.setMaxRows(tableViewGeneralPaneModel.getMaxRows());

      dialogService.setAssemblySize(calcTableAssemblyInfo, sizePositionPaneModel);
      dialogService.setAssemblyPosition(calcTableAssemblyInfo, sizePositionPaneModel);
      Boolean followsDensity = sizePositionPaneModel.getTitleHeightFollowsDensity();

      if(followsDensity == null) {
         if(sizePositionPaneModel.getTitleHeight() != calcTableAssemblyInfo.getTitleHeightValue()) {
            calcTableAssemblyInfo.setUserTitleHeight(true);
            calcTableAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
         }
      }
      else if(followsDensity) {
         calcTableAssemblyInfo.setUserTitleHeight(false);
         calcTableAssemblyInfo.setTitleHeightValue(calcTableAssemblyInfo.getLegacyTitleHeight());
      }
      else {
         calcTableAssemblyInfo.setUserTitleHeight(true);
         calcTableAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
      }

      PaddingPaneModel paddingPaneModel = tableViewGeneralPaneModel.getPaddingPaneModel();
      Insets editedPadding = new Insets(
         paddingPaneModel.getTop(), paddingPaneModel.getLeft(),
         paddingPaneModel.getBottom(), paddingPaneModel.getRight());
      Boolean paddingFollowsDefault = paddingPaneModel.getFollowsDefault();

      if(paddingFollowsDefault == null) {
         // no checkbox was shown, so this table is not marked; store only a real edit
         if(!editedPadding.equals(calcTableAssemblyInfo.getPadding())) {
            calcTableAssemblyInfo.setUserPadding(true);
            calcTableAssemblyInfo.setPadding(editedPadding);
         }
      }
      else if(paddingFollowsDefault) {
         // clear the opinion and let the default decide, the same shape Revert uses. Storing the
         // legacy inset here would pin the tier now that the value is seeded rather than resolved
         calcTableAssemblyInfo.setUserPadding(false);
         calcTableAssemblyInfo.resetPadding(VizContext.of(calcTableAssemblyInfo));
      }
      else {
         calcTableAssemblyInfo.setUserPadding(true);
         calcTableAssemblyInfo.setPadding(editedPadding);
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
            calcTableAssemblyInfo.resetUserCellPadding();
         }
         else if(!editedCellPadding.equals(calcTableAssemblyInfo.getCellPadding())) {
            calcTableAssemblyInfo.setCellPadding(editedCellPadding, CompositeValue.Type.USER);
         }
      }
      else if(cellPaddingFollowsDefault) {
         // clear the opinion and re-seed from the tier in force: the seed stood still while the
         // author value held. Writing the density value into the USER tier would pin this tier
         calcTableAssemblyInfo.resetCellPadding(VizContext.of(calcTableAssemblyInfo));
      }
      else {
         calcTableAssemblyInfo.setCellPadding(editedCellPadding, CompositeValue.Type.USER);
      }

      calcTableAssemblyInfo.setShrinkValue(advPane.isShrink());
      calcTableAssemblyInfo.setHeaderRowCount(advPane.getHeaderRowCount());
      calcTableAssemblyInfo.setHeaderColCount(advPane.getHeaderColCount());
      calcTableAssemblyInfo.setTrailerRowCount(advPane.getTrailerRowCount());
      calcTableAssemblyInfo.setTrailerColCount(advPane.getTrailerColCount());
      calcTableAssemblyInfo.setFillBlankWithZeroValue(advPane.isFillBlankWithZero());
      calcTableAssemblyInfo.setSortOthersLastValue(advPane.isSortOthersLast());

      if(tipPaneModel.isTipOption()) {
         calcTableAssemblyInfo.setTipOptionValue(TipVSAssemblyInfo.VIEWTIP_OPTION);
         String str = tipPaneModel.getAlpha();
         calcTableAssemblyInfo.setAlphaValue(str != null && str.length() > 0 ? str : null);

         if(tipPaneModel.getTipView() != null && !"null".equals(tipPaneModel.getTipView())) {
            calcTableAssemblyInfo.setTipViewValue(tipPaneModel.getTipView());
         }
         else {
            calcTableAssemblyInfo.setTipViewValue(null);
         }
      }
      else {
         calcTableAssemblyInfo.setTipOptionValue(TipVSAssemblyInfo.TOOLTIP_OPTION);
         calcTableAssemblyInfo.setTipViewValue(null);
      }

      String[] flyovers = VSUtil.getValidFlyovers(tipPaneModel.getFlyOverViews(),
                                                  viewsheet.getViewsheet());
      calcTableAssemblyInfo.setFlyoverViewsValue(flyovers);
      calcTableAssemblyInfo.setFlyOnClickValue(tipPaneModel.isFlyOnClick() + "");
      calcTableAssemblyInfo.setTipOnClickValue(tipPaneModel.isTipOnClick() + "");

      calcTableAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      calcTableAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());
      calcTableAssemblyInfo.resetRColumnWidths();

      int trailerRows = calcTableAssemblyInfo.getTrailerRowCount();
      int headerRows = calcTableAssemblyInfo.getHeaderRowCount();
      int rowCnt = calcTableAssemblyInfo.getTableLayout().getRowCount();
      TableLayout layout = calcTableAssemblyInfo.getTableLayout();

      // if path changed, copy the formats so they are not lost
      for(TableDataPath path : calcTableAssemblyInfo.getFormatInfo().getPaths()) {
         Point loc = TableTool.getVSCalcCellLocation(path);

         if(loc == null) {
            continue;
         }

         int r = loc.y;
         int type = getRowType(r, rowCnt, headerRows, trailerRows);
         int oldType = getRowType(r, rowCnt, oldHeaderRows, oldTrailerRows);

         if(path.isCell()) {
            TableDataPath layoutPath = layout.getCellDataPath(loc.y, loc.x);

            // check if this path is valid for the current calc table and not leftover from
            // the crosstab conversion. compare against oldType (derived from the live old
            // header/trailer counts), not layoutPath's own type: the table layout's region
            // split is frozen at calc table creation time (e.g. row 0 is always typed HEADER
            // by the layout's default sample lens) and is never resynced when
            // headerRowCount/trailerRowCount change afterward, so it can disagree with the
            // live row type even for an ordinary, non-converted calc table (Bug #79336).
            if(layoutPath == null || (oldType != path.getType() &&
               path.getType() != TableDataPath.TRAILER && oldType != TableDataPath.DETAIL))
            {
               continue;
            }
         }

         if(type != path.getType() && path.getType() == oldType) {
            VSCompositeFormat fmt = calcTableAssemblyInfo.getFormatInfo().getFormat(path);
            Hyperlink link = calcTableAssemblyInfo.getHyperlinkAttr() != null ?
               calcTableAssemblyInfo.getHyperlinkAttr().getHyperlink(path) : null;
            HighlightGroup high = calcTableAssemblyInfo.getHighlightAttr() != null ?
               calcTableAssemblyInfo.getHighlightAttr().getHighlight(path) : null;
            path = (TableDataPath) path.clone();
            path.setType(type);
            calcTableAssemblyInfo.getFormatInfo().setFormat(path, fmt);

            if(calcTableAssemblyInfo.getHyperlinkAttr() != null) {
               calcTableAssemblyInfo.getHyperlinkAttr().setHyperlink(path, link);
            }

            if(calcTableAssemblyInfo.getHighlightAttr() != null) {
               calcTableAssemblyInfo.getHighlightAttr().setHighlight(path, high);
            }
         }
      }

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, calcTableAssemblyInfo, objectId, basicGeneralPaneModel.getName(), linkUri,
         principal, commandDispatcher, true, value.getRevision());
      return null;
   }

   // should match CalcTableLens.getRowType()
   private static int getRowType(int r, int rowCnt, int headerRows, int trailerRows) {
      if(r < headerRows) {
         return TableDataPath.HEADER;
      }
      else if(r >= rowCnt - trailerRows) {
         return TableDataPath.TRAILER;
      }

      return TableDataPath.DETAIL;
   }

   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
}
