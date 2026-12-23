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

import java.awt.Dimension;
import java.awt.Insets;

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
      // the table's own padding, which the lane width takes off again, whatever the format insets
      Insets padding = info.getPadding();
      return getWidth(info, columnWidths, width,
                      padding == null ? 0 : padding.left + padding.right);
   }

   /**
    * Get the width of the drawn columns.
    * @param width the table's width.
    * @return the width of a shrunk table's columns, else the table's own.
    */
   static int getGridWidth(TableDataVSAssemblyInfo info, int[] columnWidths, int width) {
      return getWidth(info, columnWidths, width, 0);
   }

   private static int getWidth(TableDataVSAssemblyInfo info, int[] columnWidths, int width,
                               int total)
   {
      if(!info.isShrink() || columnWidths == null || columnWidths.length == 0) {
         return width;
      }

      for(int columnWidth : columnWidths) {
         total += columnWidth;
      }

      return Math.min(width, total);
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
