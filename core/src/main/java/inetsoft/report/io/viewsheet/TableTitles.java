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

import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;

import java.awt.Dimension;
import java.awt.Insets;
import java.util.Arrays;

/**
 * The size an export gives a table's title.
 */
final class TableTitles {
   private TableTitles() {
   }

   /**
    * Get the width of the card an export draws.
    * @param columnWidths the widths of the drawn columns, or null when they aren't known.
    * @return the width of a shrunk table's columns and padding, else the table's own.
    */
   static int getCardWidth(TableDataVSAssemblyInfo info, int[] columnWidths) {
      return getCardWidth(info, columnWidths, info.getPixelSize().width);
   }

   /**
    * @param width the table's width, which an expanded table takes on later.
    */
   static int getCardWidth(TableDataVSAssemblyInfo info, int[] columnWidths, int width) {
      if(!info.isShrink() || columnWidths == null || columnWidths.length == 0) {
         return width;
      }

      // the table's own padding, which the lane width takes off again, whatever the format insets
      Insets padding = info.getPadding();
      int insets = padding == null ? 0 : padding.left + padding.right;
      return Math.min(width, insets + Arrays.stream(columnWidths).sum());
   }

   /**
    * Get the width of the grid, which a format without a card draws the title over.
    * @param width the table's width.
    * @return the width of the columns, or the table's own when it is a plain table that isn't
    *         shrunk or the columns aren't known.
    */
   static int getGridWidth(TableDataVSAssemblyInfo info, int[] columnWidths, int width) {
      // a crosstab or freehand table whose last column is hidden ends before the table
      boolean fills = !info.isShrink() && info instanceof TableVSAssemblyInfo;
      int columns = fills || columnWidths == null ? 0 : Arrays.stream(columnWidths).sum();
      return columns == 0 ? width : Math.min(width, columns);
   }

   /**
    * Get the height an export gives a table's title.
    * @param columnWidths the widths of the drawn columns, or null when they aren't known.
    * @param cardInset the inset the format draws the grid in.
    * @return 0 for a hidden title, a plain title's own height, or a rich title's at the card's
    *         width.
    */
   static int getHeight(TableDataVSAssemblyInfo info, int[] columnWidths, Insets cardInset,
                        VSExporter exporter)
   {
      if(!info.isTitleVisible()) {
         return 0;
      }

      if(!info.isRichTitleActive()) {
         return info.getTitleHeight();
      }

      Dimension size = info.getPixelSize();
      return exporter.getRichTitleHeight(info, getCardWidth(info, columnWidths),
                                         getGridWidth(info, columnWidths, size.width),
                                         size.height - cardInset.top - cardInset.bottom);
   }
}
