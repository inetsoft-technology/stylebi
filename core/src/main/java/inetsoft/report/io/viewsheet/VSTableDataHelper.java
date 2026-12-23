/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.report.io.viewsheet;

import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.io.rtf.RichText;
import inetsoft.report.io.viewsheet.excel.ExcelVSUtil;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.ColumnIndexMap;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

/**
 * Excel exporting helper for crosstab.
 *
 * @version 8.5, 8/16/2006
 * @author InetSoft Technology Corp
 */
public abstract class VSTableDataHelper extends ExporterHelper {
   /**
    * Template method for subclass to write crosstab cell to specific document.
    * @param startX the display area's left-most X coordinate.
    * @param startY the display Area's top-most Y coordinate.
    * @param span the Dimension returned by getSpan().
    * @param pixelbounds pixel position and size.
    * @param row the cell's row.
    * @param col the cell's col.
    * @param format the VSCompositeFormat for the cell.
    * @param dispText the cell's text to be displayed.
    * @param dispObj the cell's object (e.g. presenter) to be displayed.
    */
   protected abstract void writeTableCell(int startX, int startY,
                                          Dimension span,
                                          Rectangle2D pixelbounds,
                                          int row, int col,
                                          VSCompositeFormat format,
                                          String dispText,
                                          Object dispObj,
                                          Hyperlink.Ref hyperlink,
                                          VSCompositeFormat parentformat,
                                          Rectangle rec,
                                          Insets padding);

   /**
    * Template method for subclass to write crosstab cell to specific document.
    * @param startX the display area's left-most X coordinate.
    * @param startY the display Area's top-most Y coordinate.
    * @param span the Dimension returned by getSpan().
    * @param pixelbounds pixel position and size.
    * @param row the cell's row.
    * @param col the cell's col.
    * @param format the VSCompositeFormat for the cell.
    * @param dispText the cell's text to be displayed.
    * @param dispObj the cell's object (e.g. presenter) to be displayed.
    * @param fmtPattern the format pattern of the cell.
    */
   protected void writeTableCell(int startX, int startY, Dimension span,
                                 Rectangle2D pixelbounds, int row, int col,
                                 VSCompositeFormat format, String dispText,
                                 Object dispObj, Hyperlink.Ref hyperlink,
                                 VSCompositeFormat parentformat, Rectangle rec,
                                 String fmtPattern, int[] columnPixelW,
                                 Insets padding)
   {
      writeTableCell(startX, startY, span, pixelbounds, row, col, format,
         dispText, dispObj, hyperlink, parentformat, rec, padding);
   }

   /**
    * Calculate the columns start position and width.
    * @param info the specified CrosstabVSAssemblyInfo.
    * @param info the specified table assembly info.
    */
   protected abstract int calculateColumnsPosition(TableDataVSAssemblyInfo info,
                                                   VSTableLens lens);

   /**
    * Write the data for crosstab assembly.
    * @param info the specified CrosstabVSAssemblyInfo.
    * @param lens the specified VSTableLens.
    */
   protected abstract void writeData(TableDataVSAssemblyInfo info, VSTableLens lens);

   /**
    * Write the data for crosstab assembly.
    * @param info the specified TableVSAssemblyInfo.
    * @param lens the specified VSTableLens.
    */
   protected abstract void drawObjectFormat(TableDataVSAssemblyInfo info,
                                            VSTableLens lens, boolean borderOnly);

   /**
    * Get the table range for export.
    */
   protected abstract Rectangle getTableRectangle(TableDataVSAssemblyInfo info,
                                                  VSTableLens lens);

   /**
    * Template method for subclass to write crosstab cell to specific document.
    * @param startX the display area's left-most X coordinate.
    * @param startY the display Area's top-most Y coordinate.
    * @param span the Dimension returned by getSpan().
    * @param pixelbounds pixel position and size.
    * @param row the cell's row.
    * @param col the cell's col.
    * @param format the VSCompositeFormat for the cell.
    * @param dispText the cell's text to be displayed.
    * @param dispObj the cell's object (e.g. presenter) to be displayed.
    */
   protected void writeTitleCell(int startX, int startY,
                                 Dimension span,
                                 Rectangle2D pixelbounds,
                                 int row, int col,
                                 VSCompositeFormat format,
                                 String dispText,
                                 Object dispObj,
                                 Hyperlink.Ref hyperlink,
                                 VSCompositeFormat parentformat,
                                 Rectangle rec)
   {
      writeTableCell(startX, startY, span, pixelbounds, row, col, format,
         dispText, dispObj, hyperlink, parentformat, rec, null);
   }

   /**
    * Get the object's bounds in pixels.
    */
   protected Rectangle2D getObjectPixelBounds(TableDataVSAssemblyInfo info,
      VSTableLens lens, CoordinateHelper vHelper)
   {
      if(lens == null) {
         Point pos = info.getPixelOffset();
         return new Rectangle2D.Double(pos.x, pos.y, 0, 0);
      }

      boolean match = getExporter().isMatchLayout();
      Rectangle tableRange = getTableRectangle(info, lens);
      Dimension size = new Dimension(tableRange.width, tableRange.height);
      Rectangle2D oBounds = getPixelBounds(info, 0, 0, size, lens);
      Rectangle bounds = new Rectangle(oBounds.getBounds());
      int rows = tableRange.height;
      int height = 0;
      int[] heights = lens.getRowHeights();

      // rows contains header, but not contains title
      for(int i = 0; i < rows + 1; i++) {
         if(i == 0) {
            height = getDrawnTitleHeight(info);
            continue;
         }

         if(heights != null && heights.length > i - 1) {
            height += lens.getRowHeightWithPadding(lens.getWrappedHeight(i - 1, true),
                                                   i - 1, info);
         }
         else {
            height += getCellHeight(vs, info, i, lens);
         }
      }

      Insets inset = getCardInset(info);
      double ratio = getPixelToPointRatio();
      // getPixelBounds starts at the grid; the chrome is the card around it
      bounds.x -= (int) Math.round(inset.left * ratio);
      bounds.y -= (int) Math.round(inset.top * ratio);
      bounds.width += (int) Math.round((inset.left + inset.right) * ratio);
      bounds.height = (int) ((height + inset.top + inset.bottom) * ratio);

      if(match ||
         tableRange.height < info.getPixelSize().height ||
         tableRange.width < info.getPixelSize().width)
      {
         Rectangle2D rec = vHelper.getBounds(info);

         if(info.isShrink()) {
            Dimension d = new Dimension(getShrinkTableWidth(lens) + inset.left + inset.right, 0);
            d = vHelper.getOutputSize(d);

            if(!getExporter().isMatchLayout()) {
               rec.setRect(rec.getX(), rec.getY(), d.getWidth(), bounds.getHeight());
            }
            else {
               rec.setRect(rec.getX(), rec.getY(), d.getWidth(),
                           Math.min(rec.getHeight(), bounds.getHeight()));
            }
         }
         else {
            if(!getExporter().isMatchLayout()) {
               rec.setRect(rec.getX(), rec.getY(), rec.getWidth(),
                           Math.max(rec.getHeight(), bounds.getHeight()));
            }
         }

         return rec;
      }

      return bounds;
   }

   private int getShrinkTableWidth(VSTableLens lens) {
      int totalWidth = 0;

      for(int i = 0; i < lens.getColCount(); i++) {
         totalWidth += columnPixelW[i];
      }

      return totalWidth;
   }

   /**
    * Get the pixel to point ratio.
    */
   protected double getPixelToPointRatio() {
      return 1;
   }

   protected void initRows(TableDataVSAssemblyInfo info, VSTableLens lens) {
      rowPixelH = calculateRowHeights(info, lens);
   }

   /**
    * Initialize column widths.
    */
   protected void initColumns(TableDataVSAssemblyInfo info,
                              VSTableLens lens, int[] columnStarts,
                              int[] columnWidths, int n)
   {
      columnPixelW = calculateColumnWidths(info, lens);
      richTitleHeight = null;
      titleGrowth = 0;
      columnPixelWidthOffsets = calculateColumnPixelWidthOffsets(columnPixelW);

      if(needDistributeWidth()) {
         distributeColumn(info, lens, columnStarts, columnWidths, n);
      }
   }

   private int[] calculateColumnPixelWidthOffsets(int[] columnPixelW) {
      final int[] offsets = new int[columnPixelW.length];
      int widthSum = 0;

      for(int i = 0; i < columnPixelW.length; i++) {
         widthSum += columnPixelW[i];
         offsets[i] = widthSum;
      }

      return offsets;
   }

   /**
    * Distribute the remaining column to the column list.
    */
   protected void distributeColumn(TableDataVSAssemblyInfo info,
                                   VSTableLens lens, int[] columnStarts,
                                   int[] columnWidths, int n)
   {
      if(n <= 0) {
         return;
      }

      double[] weights = new double[columnStarts.length];

      for(int i = 0; i < weights.length; i++) {
         double weight = Double.isNaN(info.getColumnWidth2(i, lens)) ?
            DEFAULT_COLWIDTH : info.getColumnWidth2(i, lens);

         double w = 0;

         for(int k = 0; k < columnWidths[i]; k++) {
            w += AssetUtil.defw;
         }

         weights[i] = w / weight;
      }

      // find the column with the smallest weight (assigned vs. actual width)
      int idx = 0;
      double curr = Double.MAX_VALUE;

      for(int i = 0; i < weights.length; i++) {
         if(weights[i] < curr) {
            idx = i;
            curr = weights[i];
         }
      }

      // add a column to this column
      columnWidths[idx]++;

      for(int i = idx + 1; i < columnStarts.length; i++) {
         columnStarts[i]++;
      }

      distributeColumn(info, lens, columnStarts, columnWidths, n - 1);
   }

   /**
    * Write the crosstab assembly to excel.
    * @param assembly the specified CrosstabVSAssembly to be exported.
    * @param lens the specified VSTableLens.
    */
   public void write(TableDataVSAssembly assembly, VSTableLens lens) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();

      if(info == null) {
         return;
      }

      // @by ankitmathur, Bug #1282
      // Ensure rows/widths array are populated for the table. With out this
      // information pre-populated, we can not return the rendered number of
      // lines per cell.
      if(lens != null) {
         Insets gridInset = getCardInset(info);
         // the wrapped-line widths fill the grid inside the card inset
         double[] colWidths = BaseTableService.getColWidths(
            assembly, lens, gridInset.left + gridInset.right > 0);
         lens.initTableGrid(info);
         lens.setColWidths(colWidths);

         // Bug #73999, apply table.output.maxcol limit during export (same as web display)
         int ccount = lens.getColCount();
         int maxCols = VSTableLens.getConfiguredMaxCols();

         if(ccount > maxCols) {
            LOG.warn("Table '{}' column count {} exceeds table.output.maxcol limit {}, truncating export.",
               assembly.getName(), ccount, maxCols);
            lens.setMaxCols(maxCols);
         }
      }

      Insets inset = getCardInset(info);
      // the title lane spans the grid, inside the card inset
      int infoWidth = Math.max(0, CoordinateHelper.getAssemblySize(
         assembly, CoordinateHelper.getLensSize(lens, true)).width - inset.left - inset.right);
      calculateColumnsPosition(info, lens);
      // clip the background fill too, not just the title/data drawn after it - the
      // background is a plain unclipped fillRect (see ExportUtil.drawTextBox) that
      // otherwise sticks out square past the rounded border at each corner.
      beginRoundCornerClip(info, lens);

      try {
         drawObjectFormat(info, lens, false);
         writeTitle(info, infoWidth);

         if(lens != null) {
            writeData(info, lens);
         }
      }
      finally {
         // always restore the clip, even on failure, so a bad cell/title write doesn't
         // leave the shared Graphics device (PDF/SVG) clipped for whatever is drawn next.
         endRoundCornerClip();
      }

      // @by stephenwebster, draw after the data so the object borders are on top
      // of the data borders.
      // a styled table takes its borders from the table style, as in the viewer
      // (same precedent as applyTableBorders above) - don't let the object's own
      // default border overlay overwrite the style border. A border the user set on
      // the object explicitly still wins over the style.
      if(!info.isStyled() || hasUserObjectBorder(info)) {
         drawObjectFormat(info, lens, true);
      }
   }

   /**
    * Clip subsequent drawing (the object's own background fill, title, and cell data) to
    * the object's rounded-corner bounds, so none of it sticks out past the rounded border
    * drawn afterward by {@link #drawObjectFormat}. No-op by default: cell content is
    * written directly to a native grid (Excel) or shape-based slide (PowerPoint) in some
    * export formats, neither of which support clipping; only Graphics2D-based exports
    * (PDF/SVG) override this.
    */
   protected void beginRoundCornerClip(TableDataVSAssemblyInfo info, VSTableLens lens) {
   }

   /**
    * Restore the clip pushed by {@link #beginRoundCornerClip}, if any.
    */
   protected void endRoundCornerClip() {
   }

   /**
    * Write the title for table assembly.
    * @param info the specified table assembly info.
    */
   protected void writeTitle(TableDataVSAssemblyInfo info, int totalColumnWidth) {
      if(!info.isTitleVisible()) {
         return;
      }

      Point position = info.getPixelOffset();
      FormatInfo finfo = info.getFormatInfo();
      VSCompositeFormat format = finfo.getFormat(new TableDataPath(-1, TableDataPath.TITLE), false);

      // set the defaultfont to make the foreground take effect.
      if(format != null && format.getFont() == null) {
         format.getDefaultFormat().setFont(VSFontHelper.getDefaultFont());
      }

      Insets inset = getCardInset(info);
      int height = getDrawnTitleHeight(info);
      boolean rich = info.isRichTitleActive();

      // a card without room for the lane
      if(rich && height <= 0) {
         return;
      }

      AbstractVSExporter exporter =
         rich && getExporter() instanceof AbstractVSExporter vsExporter ? vsExporter : null;
      String text = exporter == null ? Tool.localize(info.getTitle()) :
         exporter.getTableTitleText(info);
      Dimension titleBounds = new Dimension(totalColumnWidth, height);
      int viewsheetX =
         (int) (getViewsheetBounds() != null ? getViewsheetBounds().getX() : 0);
      int viewsheetY =
         (int) (getViewsheetBounds() != null ? getViewsheetBounds().getY() : 0);
      writeTitleCell(position.x + inset.left - viewsheetX, position.y + inset.top - viewsheetY,
                     titleBounds,
                     null, 0, 0, format, text == null ? "" : text, null, null,
                     info.getFormat(), new Rectangle(0, 0, 1, 1));

      if(exporter != null && text == null) {
         exporter.writeTableTitle(getViewsheet(), info, TableTitles.getCardWidth(info, columnPixelW),
                                  height, inset);
      }
   }

   /**
    * Get the height the title is drawn with, 0 for a hidden title. A rich title is measured
    * once per table, as the cells ask for it too.
    */
   protected int getDrawnTitleHeight(TableDataVSAssemblyInfo info) {
      boolean rich = info.isTitleVisible() && info.isRichTitleActive();

      if(rich && richTitleHeight != null) {
         return richTitleHeight;
      }

      int height = TableTitles.getHeight(info, columnPixelW, getCardInset(info), getExporter());

      // the columns set a shrunk table's width
      if(rich && columnPixelW != null) {
         richTitleHeight = height;
      }

      return height;
   }

   /**
    * Draw a rich title higher than measured, in room the rows leave empty.
    */
   protected void growTitle(TableDataVSAssemblyInfo info, int growth) {
      richTitleHeight = getDrawnTitleHeight(info) + growth;
      titleGrowth = growth;
   }

   /**
    * Get the title height that limits the visible rows, without the room they leave empty.
    */
   protected int getMeasuredTitleHeight(TableDataVSAssemblyInfo info) {
      return getDrawnTitleHeight(info) - titleGrowth;
   }

   /**
    * Get the width of the drawn columns, which a format without a card draws the title over.
    */
   protected int getTitleGridWidth(TableDataVSAssemblyInfo info) {
      return TableTitles.getGridWidth(info, columnPixelW, info.getPixelSize().width);
   }

   /**
    * Check whether the user explicitly set the object border (as opposed to the
    * default or table-style css border).
    */
   protected static boolean hasUserObjectBorder(VSAssemblyInfo info) {
      VSCompositeFormat fmt = info.getFormat();
      VSFormat userfmt = fmt == null ? null : fmt.getUserDefinedFormat();
      return userfmt != null &&
         (userfmt.isBordersDefined() || userfmt.isBordersValueDefined());
   }

   /**
    * Set the table (vsobject) borders to the left/bottom/right cell so the
    * border on the outer edge doesn't look like broken in to (different color)
    * segments.
    */
   protected void applyTableBorders(VSFormat cellfmt, VSAssemblyInfo info,
                boolean left, boolean bottom,
                boolean right, boolean top)
   {
      if(info instanceof TableDataVSAssemblyInfo) {
         // an inset edge leaves the assembly border at the card edge
         Insets inset = getCardInset((TableDataVSAssemblyInfo) info);
         left = left && inset.left == 0;
         bottom = bottom && inset.bottom == 0;
         right = right && inset.right == 0;
         top = top && inset.top == 0;
      }

      if(!left && !bottom && !right && !top) {
         return;
      }

      // a styled table takes its borders from the table style, as in the viewer,
      // unless the user set an object border explicitly
      if(info instanceof TableDataVSAssemblyInfo &&
         ((TableDataVSAssemblyInfo) info).isStyled() &&
         !hasUserObjectBorder(info))
      {
         return;
      }

      Insets borders = cellfmt.getBorders();
      BorderColors colors = cellfmt.getBorderColors();
      Insets tborders = info.getFormat().getBorders();
      BorderColors tcolors = info.getFormat().getBorderColors();

      if(borders == null) {
         borders = new Insets(0, 0, 0, 0);
      }

      if(colors == null) {
         colors = new BorderColors(VSAssemblyInfo.DEFAULT_BORDER_COLOR,
                                   VSAssemblyInfo.DEFAULT_BORDER_COLOR,
                                   VSAssemblyInfo.DEFAULT_BORDER_COLOR,
                                   VSAssemblyInfo.DEFAULT_BORDER_COLOR);
      }

      if(tborders != null) {
         if(left && tborders.left != 0 && !Double.isNaN(tborders.left)) {
            borders.left = tborders.left;

            if(tcolors != null) {
               colors.leftColor = tcolors.leftColor;
            }
         }

         if(bottom && tborders.bottom != 0 && !Double.isNaN(tborders.bottom)) {
            borders.bottom = tborders.bottom;

            if(tcolors != null) {
               colors.bottomColor = tcolors.bottomColor;
            }
         }

         if(right && tborders.right != 0 && !Double.isNaN(tborders.right)) {
            borders.right = tborders.right;

            if(tcolors != null) {
               colors.rightColor = tcolors.rightColor;
            }
         }

         if(top && tborders.top != 0 && !Double.isNaN(tborders.top)) {
            borders.top = tborders.top;

            if(tcolors != null) {
               colors.topColor = tcolors.topColor;
            }
         }
      }

      cellfmt.setBorders(borders);
      cellfmt.setBorderColors(colors);
   }

   /**
    * Calculate the pixel column widths.
    */
   protected int[] calculateColumnWidths(TableDataVSAssemblyInfo info,
                                         VSTableLens lens)
   {
      Insets inset = getCardInset(info);

      return ExcelVSUtil.calculateColumnWidths(
         getViewsheet(), info, lens, isFillColumns(info), getExporter().isMatchLayout(),
         needDistributeWidth(), inset.left + inset.right);
   }

   /**
    * Calculate the pixel column widths.
    */
   protected int[] calculateRowHeights(TableDataVSAssemblyInfo info, VSTableLens lens) {
      return ExcelVSUtil.calculateRowHeights(
         getViewsheet(), info, lens, getExporter().isMatchLayout(), needDistributeWidth());
   }

   /**
    * Check need distribute width or not.
    */
   protected Boolean needDistributeWidth() {
      return true;
   }

   /**
    * Get the pixel bounds of a table cell.
    */
   protected Rectangle2D getPixelBounds(TableDataVSAssemblyInfo info,
                                        int r, int c, Dimension span,
                                        VSTableLens lens)
   {
      Rectangle grid = getGridBounds(info);
      int titleHeight = getDrawnTitleHeight(info);
      int x = grid.x;
      int y = grid.y + titleHeight;
      int w = 0;
      int h = 0;
      int ncol = (span != null) ? span.width : 1;
      int nrow = (span != null) ? span.height : 1;

      for(int i = 0; i < c; i++) {
         x += columnPixelW[i];
      }

      // @by gregm factor in line count from the table lens, otherwise will only
      // print one line.
      for(int i = 0; i < r; i++) {
         int cellh = 0;

         if(i < cellHeights.size()) {
            cellh = cellHeights.getInt(i);
         }
         else {
            cellh = getCellHeight(getViewsheet(), info, i, lens);
            cellHeights.add(cellh);
         }

         y += cellh;
      }

      for(int i = 0; i < ncol && i < columnPixelW.length; i++) {
         w += columnPixelW[c + i];
      }

      for(int i = 0; i < nrow; i++) {
         // @by jasons, bug1387228981472, calculate the line count for each row,
         // because it may be different for each row, especially in a crosstab
         // table with more than one header column.
         int row = r + i;

         h += getCellHeight(getViewsheet(), info, row, lens);
      }

      int totalInfoY = grid.y + grid.height;

      if(y + h > totalInfoY) {
         h = totalInfoY - y;
      }

      int viewsheetX = (int) (getViewsheetBounds() != null ? getViewsheetBounds().getX() : 0);
      int viewsheetY = (int) (getViewsheetBounds() != null ? getViewsheetBounds().getY() : 0);

      return new Rectangle2D.Double(x - viewsheetX, y - viewsheetY, w, h);
   }

   // check if cell is wrapped, matches BaseTable.as
   protected boolean isCellWrapping(TableDataVSAssemblyInfo info) {
      return false;
   }

   protected int getWrappingCellHeight(TableDataVSAssemblyInfo info, VSTableLens lens,
                                       int row, int lines)
   {
      return getCellHeight(getViewsheet(), info, row, lens);
   }

   /**
    * Returns number of lines in given row.
    */
   protected int getLineCount(int row, VSTableLens lens) {
      if(lens == null) {
         return 1;
      }

      return lens.getLineCount(row, getExporter().isMatchLayout());
   }

   /**
    * Set the viewsheet to data helper.
    */
   protected void setViewsheet(Viewsheet vs) {
      this.vs = vs;
   }

   /**
    * Get the viewsheet from data helper.
    */
   protected Viewsheet getViewsheet() {
      return vs == null ? getExporter().getViewsheet() : vs;
   }

   /**
    * Get the row height of the cell.
    */
   protected int getCellHeight(Viewsheet vs, TableDataVSAssemblyInfo info,
                               int r, VSTableLens lens)
   {
      // get cell height from table lens.
      if(lens == null || lens.getRowHeights() == null || r >= lens.getRowHeights().length) {
         return lens != null ? (int) lens.getRowHeightWithPadding(AssetUtil.defh, r, info) :
            AssetUtil.defh;
      }

      int h = lens.getWrappedHeight(r, true);
      return (int) lens.getRowHeightWithPadding(Double.isNaN(h) ? AssetUtil.defh : h, r, info);
   }

   /**
    * Check whether to have the columns fill the whole table width.
    */
   protected boolean isFillColumns(TableDataVSAssemblyInfo info) {
      return true;
   }

   protected Hyperlink.Ref getHyperLink(VSTableLens lens, TableDataVSAssemblyInfo info,
                                        int r, int c)
   {
      if(info instanceof TableVSAssemblyInfo && !(info instanceof EmbeddedTableVSAssemblyInfo)) {
         Hyperlink rowHyperlink = info.getRowHyperlink();

         if(rowHyperlink != null && r >= lens.getHeaderRowCount()) {
            return new Hyperlink.Ref(rowHyperlink, lens, r, -1);
         }
      }

      return getHyperLink(lens, r, c);
   }

   /**
    * Get the hyperlink.
    */
   protected Hyperlink.Ref getHyperLink(VSTableLens lens, int r, int c) {
      ColumnIndexMap columnIndexMap = columnIndexMaps.computeIfAbsent(
         lens.hashCode(), k -> ColumnIndexMap.createColumnIndexMap(lens));
      Hyperlink.Ref link = ExportUtil.getTableCellHyperLink(lens, r, c, columnIndexMap);

      return link != null && link.getLinkType() == Hyperlink.WEB_LINK ? link : null;
   }

   /**
    * Init the annotation map with pattern "rowIdx_colIdx --> value".
    */
   protected void initAnnotation() {
      if(annotationMap != null || assembly == null) {
         return;
      }

      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      if(info instanceof BaseAnnotationVSAssemblyInfo) {
         List<String> annotations =
            ((BaseAnnotationVSAssemblyInfo) info).getAnnotations();
         Viewsheet vs = VSUtil.getTopViewsheet(getViewsheet());

         if(vs == null) {
            return ;
         }

         annotationMap = new HashMap<>();

         for(String annotation : annotations) {
            AnnotationVSAssembly ass = (AnnotationVSAssembly) vs.getAssembly(annotation);

            if(ass == null) {
               continue;
            }

            AnnotationVSAssemblyInfo aInfo = (AnnotationVSAssemblyInfo) ass.getVSAssemblyInfo();

            if(aInfo.getType() != AnnotationVSAssemblyInfo.DATA) {
               continue;
            }

            if(!aInfo.isVisible()) {
               continue;
            }

            // Bug #74471, skip annotations on cells truncated by table.output.maxcol/maxrow
            if(aInfo.getCol() >= VSTableLens.getConfiguredMaxCols()) {
               continue;
            }

            int maxRows = Util.getTableOutputMaxrow();

            if(maxRows > 0 && aInfo.getRow() >= maxRows) {
               continue;
            }

            String key = aInfo.getRow() + "_" + aInfo.getCol();
            List<VSAssemblyInfo> list = annotationMap.get(key);

            if(list == null) {
               list = new ArrayList<>();
               annotationMap.put(key, list);
            }

            list.add(aInfo);
         }
      }
   }

   /**
    * Get annotation content.
    */
   protected String getAnnotationContent(int row, int col) {
      List<VSAssemblyInfo> infos = getAnnotation(row, col);
      Viewsheet vs = VSUtil.getTopViewsheet(getViewsheet());

      if(vs == null || infos == null) {
         return null;
      }

      StringBuilder buf = new StringBuilder();

      for(VSAssemblyInfo info : infos) {
         if(!(info instanceof AnnotationVSAssemblyInfo)) {
            continue;
         }

         AnnotationVSAssemblyInfo ainfo = (AnnotationVSAssemblyInfo) info;

         String rectangle = ainfo.getRectangle();
         AnnotationRectangleVSAssembly recAss =
            (AnnotationRectangleVSAssembly) vs.getAssembly(rectangle);
         AnnotationRectangleVSAssemblyInfo recInfo =
            (AnnotationRectangleVSAssemblyInfo) recAss.getVSAssemblyInfo();

         String content = "";

         if(recInfo != null) {
            Rectangle2D bounds = new Rectangle(0, 0, 100, 100);
            List list =
               AnnotationVSUtil.getAnnotationContent(vs, recInfo, bounds);

            for(int i = 0; i < list.size(); i++) {
               content += ((RichText) list.get(i)).getContent() + "\n";
            }
         }

         buf.append(content);
      }

      return buf.toString();
   }

   /**
    * Get the specified cell's annotation.
    */
   protected List<VSAssemblyInfo> getAnnotation(int row, int col) {
      return annotationMap == null ? null : annotationMap.get(row + "_" + col);
   }

   /**
    * Get cell data's format.
    */
   protected String getCellFormat(VSTableLens lens, int row, int col) {
      return ExportUtil.getCellFormat(
         lens, row, col, getExporter().isMatchLayout());
   }

   /**
    * Get current cell value.
    */
   protected Object getObject(VSTableLens lens, int row, int col, String fmt) {
      return ExportUtil.getObject(
         lens, row, col, fmt,
         getExporter().getFileFormatType() == FileFormatInfo.EXPORT_TYPE_EXCEL);
   }

   /**
    *Get current ViewsheetVSAssemblyInfo's assemblybounds
    */
   protected Rectangle getViewsheetBounds() {
      if(getViewsheet().getInfo() instanceof ViewsheetVSAssemblyInfo) {
         return ((ViewsheetVSAssemblyInfo) getViewsheet().getInfo()).getAssemblyBounds();
      }

      return null;
   }

   /**
    * The table card's inset as this helper's exporter resolves it.
    */
   protected Insets getCardInset(TableDataVSAssemblyInfo info) {
      VSExporter exporter = getExporter();
      Insets inset = exporter == null ? null : exporter.getTableCardInset(info);
      return inset == null ? new Insets(0, 0, 0, 0) : inset;
   }

   /**
    * The card: the assembly's own rect, in viewsheet pixels.
    */
   protected Rectangle getCardBounds(TableDataVSAssemblyInfo info) {
      Point pos = getViewsheet().getPixelPosition(info.getPixelOffset());
      Dimension size = getViewsheet().getPixelSize(info);
      return new Rectangle(pos.x, pos.y, size.width, size.height);
   }

   /**
    * The grid: the card less its inset on all four edges.
    */
   protected Rectangle getGridBounds(TableDataVSAssemblyInfo info) {
      Rectangle card = getCardBounds(info);
      Insets inset = getCardInset(info);

      return new Rectangle(card.x + inset.left, card.y + inset.top,
                           Math.max(0, card.width - inset.left - inset.right),
                           Math.max(0, card.height - inset.top - inset.bottom));
   }

   /**
    * @return the pixel offset of the right side of the column at colIndex.
    */
   protected int getPixelOffsetRightColumn(int colIndex) {
      return columnPixelWidthOffsets[colIndex];
   }

   /**
    * @return the pixel offset of the left side of the column at colIndex.
    */
   protected int getPixelOffsetLeftColumn(int colIndex) {
      if(colIndex == 0) {
         return 0;
      }
      else {
         return getPixelOffsetRightColumn(colIndex - 1);
      }
   }

   // Get cell format and fill background with white if the preceeding cells have background.
   // This is necessary for PDF export. If two cells adjacent to each other (e.g, with
   // [x,width] as [0,100] and [100,200]), filling the two rectangles will results in a slight
   // overlap (< 1px). If two rows with first column having background, and second column
   // has background on alternate rows, the right side of the first column on the second row
   // may appear protrude a little because it's not covered by the background of the second cell.
   // This method ensures once a cell has background, all subsequent cells have background so
   // there is no jugged edge.
   protected VSFormat getCellFormatWithBackground(VSTableLens tbl, int row, int col) {
      VSFormat fmt = tbl.getFormat(row, col);

      if(fmt != null && fmt.getBackground() == null) {
         for(int i = 0; i < col; i++) {
            VSFormat fmt2 = tbl.getFormat(row, i);

            if(fmt2 != null && fmt2.getBackground() != null) {
               fmt.setBackground(Color.WHITE);
            }
         }
      }

      return fmt;
   }

    /**
    * Get row count of table lens.
    * @param lens the specified VSTableLens.
    */
   protected int getRowCount(VSTableLens lens) {
      return lens.getRowCount();
   }

   protected Insets getTitlePadding() {
      if(assembly != null) {
         VSAssemblyInfo info = assembly.getVSAssemblyInfo();
         Insets padding = null;

         if(info instanceof TitledVSAssemblyInfo) {
            padding = ((TitledVSAssemblyInfo) info).getTitlePadding();
         }

         return padding;
      }

      return null;
   }

   /**
    * Shift a shrunk table so its rendered bottom stays flush with the
    * bottom-tabs tab bar. Mirrors viewer {@code BaseTable.getObjectTop()}.
    * Computes rendered height from padded row heights (PDF/PNG/HTML/Excel);
    * print layout pads too but derives its own height from
    * {@code VsToReportConverter.calculateRowHeights}, so it calls the
    * {@code (TableDataVSAssembly, int, int)} overload instead.
    * @param inset the table card's inset, as the exporter resolves it; never null.
    * @param titleHeight the height the exporter gives the title, 0 when hidden.
    */
   public static void applyShrunkBottomTabsShift(TableDataVSAssembly assembly,
                                                 VSTableLens lens, Insets inset, int titleHeight)
   {
      if(assembly == null || lens == null) {
         return;
      }

      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();

      if(info == null) {
         return;
      }

      applyShrunkBottomTabsShift(
         assembly, info.getPixelSize().height,
         computeShrunkRenderedHeight(info, lens, inset, titleHeight));
   }

   /**
    * Variant for pipelines that allocate the table from something other than
    * {@code pixelSize.height} (e.g. print layout uses {@code layoutSize}).
    */
   public static void applyShrunkBottomTabsShift(TableDataVSAssembly assembly,
                                                 int designHeight,
                                                 int actualRenderedHeight)
   {
      if(assembly == null) {
         return;
      }

      if(!isShrunkInBottomTabs(assembly)) {
         return;
      }

      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();
      int shift = designHeight - actualRenderedHeight;

      if(shift <= 0) {
         return;
      }

      Point offset = info.getPixelOffset();

      if(offset != null) {
         info.setPixelOffset(new Point(offset.x, offset.y + shift));
      }

      Point layout = info.getLayoutPosition();

      if(layout != null) {
         info.setLayoutPosition(new Point(layout.x, layout.y + shift));
      }
   }

   /**
    * Check whether a table is moved down by its free space to end at a bottom tab strip.
    */
   public static boolean isShrunkInBottomTabs(TableDataVSAssembly assembly) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) assembly.getVSAssemblyInfo();
      return info != null && info.isShrink() && info.getMaxSize() == null &&
         TabVSAssemblyInfo.isInBottomTabs(assembly);
   }

   private static int computeShrunkRenderedHeight(TableDataVSAssemblyInfo info,
                                                  VSTableLens lens, Insets inset,
                                                  int titleHeight)
   {
      int rowCount = lens.getRowCount();

      // rowCount < 0 means the lens hasn't fully loaded; that only happens
      // with > initTableGrid's 10k row budget. Such a table can't be shrunk
      // within the design box anyway — return the design height so shift = 0.
      if(rowCount < 0) {
         return info.getPixelSize().height;
      }

      int height = titleHeight;
      int[] rowHeights = lens.getRowHeights();

      for(int i = 0; i < rowCount; i++) {
         double rowH = AssetUtil.defh;

         if(rowHeights != null && i < rowHeights.length) {
            double wrappedH = lens.getWrappedHeight(i, true);

            if(!Double.isNaN(wrappedH)) {
               rowH = wrappedH;
            }
            else if(rowHeights[i] > 0) {
               rowH = rowHeights[i];
            }
         }

         height += (int) lens.getRowHeightWithPadding(rowH, i, info);
      }

      // the rendered card is its rows plus its vertical inset
      return Math.min(height + inset.top + inset.bottom, info.getPixelSize().height);
   }

   /**
    * A modern cell's translucent fill flattened over its opaque card, for a format without alpha.
    */
   protected VSCompositeFormat flattenCellFill(VSCompositeFormat format,
                                               VSCompositeFormat parentformat)
   {
      Color fill = format == null ? null : format.getBackground();

      if(fill == null || fill.getAlpha() == 255 || assembly == null ||
         !VizContext.of(assembly.getVSAssemblyInfo()).modern)
      {
         return format;
      }

      VSCompositeFormat flat = format.clone();
      flat.getUserDefinedFormat().setBackground(VSObjectChromeDefaults.flattenOver(
         fill, parentformat == null ? null : parentformat.getBackground()));
      flat.getUserDefinedFormat().setAlpha(100);
      return flat;
   }

   private static final Logger LOG =
      LoggerFactory.getLogger(VSTableDataHelper.class);
   public static final int DEFAULT_COLWIDTH = ExcelVSUtil.DEFAULT_COLWIDTH;
   protected VSAssembly assembly;
   private Map<String, List<VSAssemblyInfo>> annotationMap = null;
   protected int[] columnPixelW;
   private Integer richTitleHeight;
   private int titleGrowth;
   protected int[] rowPixelH;
   private IntList cellHeights = new IntArrayList();
   private Viewsheet vs;
   private int[] columnPixelWidthOffsets;
   private Map<Integer, ColumnIndexMap> columnIndexMaps = new HashMap<>();
}
