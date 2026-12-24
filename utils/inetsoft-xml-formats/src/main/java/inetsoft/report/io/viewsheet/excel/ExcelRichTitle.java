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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.report.StyleConstants;
import inetsoft.report.internal.Common;
import inetsoft.report.io.viewsheet.VSFontHelper;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.VSCompositeFormat;

import java.awt.Font;
import java.util.List;

/**
 * The text of a table's rich title in the merged title cell, one line per title row.
 */
final class ExcelRichTitle {
   private ExcelRichTitle() {
   }

   /**
    * Get the grid rows the title cell needs.
    * @param lines the lines of the title.
    * @param font the title font, or null for the default one.
    * @param width the width of the title cell, in pixels.
    * @param lane the height of the title lane on screen.
    * @param maxHeight the room for the title.
    * @return the rows of the lane, or more when the lines need them; at least one.
    */
   static int getRowCount(List<String> lines, Font font, int width, int lane, int maxHeight) {
      font = font == null ? VSFontHelper.getDefaultFont() : font;
      int points = VSFontHelper.getFontSize(font);
      double scale = TEXT_WIDTH * points / font.getSize2D();
      int room = Math.max(1, width - CELL_PADDING);
      int count = 0;

      for(String line : lines) {
         count += getLineCount(line, font, scale, room);
      }

      double lineHeight = points * Math.max(
         LINE_HEIGHT, FONT_LINE_HEIGHT * Common.getHeight(font) / font.getSize2D());
      int text = (int) Math.ceil(count * lineHeight / ROW_POINTS - ROW_TOLERANCE);
      int rows = Math.max((int) Math.round((double) lane / AssetUtil.defh), text);
      return Math.max(1, Math.min(rows, maxHeight / AssetUtil.defh));
   }

   /**
    * Get the lines Excel breaks a line of text into, at its words.
    */
   private static int getLineCount(String line, Font font, double scale, int room) {
      double space = Common.stringWidth(" ", font) * scale;
      double used = 0;
      int count = 1;

      for(String word : line.split(" ")) {
         double width = Common.stringWidth(word, font) * scale;

         if(used > 0 && used + space + width > room) {
            count++;
            used = 0;
         }

         used += (used > 0 ? space : 0) + width;

         // a word wider than the cell is broken inside
         while(used > room) {
            count++;
            used -= room;
         }
      }

      return count;
   }

   /**
    * Get the format of a title cell of several grid rows, whose text may need more than one line.
    * @param cut true if the text needs more than the height, so its first lines are shown.
    */
   static VSCompositeFormat getCellFormat(VSCompositeFormat format, int height, boolean cut) {
      if(format == null || height <= AssetUtil.defh && !cut) {
         return format;
      }

      format = format.clone();
      format.getUserDefinedFormat().setWrappingValue(true);

      if(cut) {
         format.getUserDefinedFormat().setAlignmentValue(
            format.getAlignment() & ~V_ALIGNMENT | StyleConstants.V_TOP);
      }

      return format;
   }

   private static final int V_ALIGNMENT = StyleConstants.V_TOP | StyleConstants.V_CENTER |
      StyleConstants.V_BOTTOM | StyleConstants.V_BASELINE;
   // measured in Excel 16 with Arial, Segoe UI and Times New Roman of 11, 14 and 20 px, plain and
   // bold: pixels per point of font size, against the text's width per pixel of font size
   private static final double TEXT_WIDTH = 1.44;
   private static final int CELL_PADDING = 8;
   // points per point of font size: the usual height, and the factor for fonts with tall lines
   private static final double LINE_HEIGHT = 1.364;
   private static final double FONT_LINE_HEIGHT = 1.13;
   private static final double ROW_POINTS = 15;
   // the empty edge of the last line that may be cut
   private static final double ROW_TOLERANCE = 0.1;
}
