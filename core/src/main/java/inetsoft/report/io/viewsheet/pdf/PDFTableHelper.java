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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.Hyperlink;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.VSTableHelper;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Rectangle2D;

/**
 * Crosstab helper for pdf.
 *
 * @version 10.1, 1/8/2009
 * @author InetSoft Technology Corp
 */
public class PDFTableHelper extends VSTableHelper {
   /**
    * Clip the title/data drawing that follows to the object's rounded-corner bounds, so
    * the square cell backgrounds/text don't stick out past the rounded border drawn on
    * top afterward by {@link #drawObjectFormat}.
    */
   @Override
   protected void beginRoundCornerClip(TableDataVSAssemblyInfo info, VSTableLens lens) {
      VSCompositeFormat format = info.getFormat();

      if(format == null) {
         return;
      }

      vHelper.beginRoundCornerClip(getObjectPixelBounds(info, lens, vHelper),
                                   format.getRoundCorner());
   }

   @Override
   protected void endRoundCornerClip() {
      vHelper.endRoundCornerClip();
   }

   /**
    * Constructor.
    * @param helper the PDFCoordinateHelper provides bounds info and drawing.
    * @param vs the viewsheet the assembly is on.
    */
   public PDFTableHelper(PDFCoordinateHelper helper, Viewsheet vs){
      setViewsheet(vs);
      this.vHelper =  helper;
   }

   /**
    * Constructor.
    * @param helper the PDFCoordinateHelper provides bounds info and drawing.
    * @param vs the viewsheet the assembly is on.
    */
   public PDFTableHelper(PDFCoordinateHelper helper, Viewsheet vs,
                         VSAssembly assembly)
   {
      this(helper, vs);
      this.assembly = assembly;
   }

   /**
    * Implementation of the abstarct method for writing crosstab cells to Excel.
    * @param startX the Crosstab's X coordinate in cells.
    * @param startY the Crosstab's Y coordinate in cells.
    * @param bounds the Dimension returned by getSpan().
    * @param irow the cell's row.
    * @param icol the cell's col.
    * @param format the VSCompositeFormat for the cell.
    * @param dispText the cell's text to be displayed.
    */
   @Override
   protected void writeTitleCell(int startX, int startY, Dimension bounds,
                                 Rectangle2D pixelbounds, int irow, int icol,
                                 VSCompositeFormat format, String dispText,
                                 Object dispObj, Hyperlink.Ref hyperlink,
                                 VSCompositeFormat parentformat, Rectangle rec)
   {
      boolean needBG = PDFVSExporter.isBackgroundNeed(parentformat, format);
      pixelbounds = VSUtil.getShrinkTitleWidth(assembly, vHelper,
         pixelbounds, bounds, new Point(startX, startY), columnPixelW);
      vHelper.writeTableCell(startX, startY, bounds, pixelbounds, format,
                             dispText, dispObj, hyperlink, needBG, null, null,
                             getTitlePadding());
   }

   /**
    * Implementation of the abstarct method for writing crosstab cells to pdf.
    * @param startX the display area's left-most X coordinate.
    * @param startY the display Area's top-most Y coordinate.
    * @param bounds the Dimension returned by getSpan().
    * @param pixelbounds pixel position and size.
    * @param row the cell's row.
    * @param col the cell's col.
    * @param format the VSCompositeFormat for the cell.
    * @param dispText the cell's text to be displayed.
    */
   @Override
   protected void writeTableCell(int startX, int startY, Dimension bounds,
                                 Rectangle2D pixelbounds, int row, int col,
                                 VSCompositeFormat format, String dispText,
                                 Object dispObj, Hyperlink.Ref hyperlink,
                                 VSCompositeFormat parentformat,
                                 Rectangle rec, Insets padding)
   {
      boolean needBG = PDFVSExporter.isBackgroundNeed(parentformat, format);
      vHelper.writeTableCell(startX, startY, bounds, pixelbounds, format,
                             dispText, dispObj, hyperlink, needBG,
                             (PDFVSExporter) getExporter(),
                             getAnnotation(row, col), padding);
   }

   /**
    * Write the data for table assembly.
    * @param info the specified TableVSAssemblyInfo.
    */
   @Override
   protected void drawObjectFormat(TableDataVSAssemblyInfo info, VSTableLens lens,
                                   boolean borderOnly)
   {
      if(info == null) {
         return;
      }

      Rectangle2D bounds = getObjectPixelBounds(info, lens, vHelper);
      VSCompositeFormat format = info.getFormat();

      if(borderOnly) {
         VSCompositeFormat format2 = new VSCompositeFormat();
         format2.getUserDefinedFormat().setBorders(format.getBorders());
         format2.getUserDefinedFormat().setBorderColors(format.getBorderColors());
         format2.getUserDefinedFormat().setBackground(null);
         format2.getUserDefinedFormat().setRoundCorner(format.getRoundCorner());

         format = format2;
      }
      else {
         format = (VSCompositeFormat) format.clone();
         format.getUserDefinedFormat().setBorders(new Insets(0, 0, 0, 0));
      }

      vHelper.drawTextBox(bounds, format, null);
   }

   /**
    * Distribute the remaining column to the column list.
    */
   @Override
   protected void distributeColumn(TableDataVSAssemblyInfo info,
                                   VSTableLens lens, int[] columnStarts,
                                   int[] columnWidths, int n)
   {
      // ignore
   }

   /**
    * Get the table range for export.
    */
   @Override
   protected Rectangle getTableRectangle(TableDataVSAssemblyInfo info,
                                         VSTableLens lens)
   {
      Rectangle rec = super.getTableRectangle(info, lens);

      if(lens == null) {
         return rec;
      }

      int headers = lens.getHeaderRowCount();
      int rows = lens.getRowCount();
      int height = 0;

      for(int i = 0; i < rows + headers; i++) {
         height += getCellHeight(getViewsheet(), info, i, lens);

         if(height > PDF_MAX_HEIGHT) {
            rec.height = i;
            Insets inset = getCardInset(info);
            // the capped rows fill the grid; the card carries the inset around them
            info.getPixelSize().height = height + inset.top + inset.bottom;
            setMaxRows(i);
            LOG.warn(
               "The length of the table has been truncated to " + i
                  + " rows of data.");
            return rec;
         }
      }

      return rec;
   }

   @Override
   protected int getWrappingCellHeight(TableDataVSAssemblyInfo info, VSTableLens lens,
                                       int row, int lines)
   {
      int[] heights = lens.getRowHeights();

      if(row >= heights.length) {
         return AssetUtil.defh;
      }

      return lens.getWrappedHeight(row, true);
   }

   /**
    * Get max rows.
    */
   public void setMaxRows(int maxRows) {
      this.maxRows = maxRows;
   }

   /**
    * Get max rows.
    */
   public int getMaxRows() {
      return maxRows;
   }

   /**
    * Set exporter.
    */
   @Override
   public void setExporter(VSExporter exporter) {
      super.setExporter(exporter);

      initAnnotation();
   }

   private int maxRows = 0;
   private PDFCoordinateHelper vHelper = null;
   private static final int PDF_MAX_HEIGHT = 15000;
   private static final Logger LOG =
      LoggerFactory.getLogger(PDFTableHelper.class);
}
