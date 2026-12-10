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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.VSCompositeFormat;

import java.text.Format;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a rich title into its one-line text.
 */
public final class RichTitleText {
   public static final String CELL_SEPARATOR = " \u00b7 ";

   private RichTitleText() {
   }

   /**
    * @return the formatted text of a run.
    */
   public static String runText(TextRun run, VSCompositeFormat titleFormat) {
      Object value = run.getValue().getRuntimeValue(true);

      if(value == null) {
         return run.getNullText();
      }

      Format format;
      XFormatInfo info = run.getFormat();

      if(info != null) {
         format = TableFormat.getFormat(info.getFormat(), info.getFormatSpec());
      }
      else if(titleFormat != null) {
         format = TableFormat.getFormat(titleFormat.getFormat(), titleFormat.getFormatExtent());
      }
      else {
         format = null;
      }

      String text = XUtil.format(format, value);
      return text == null ? "" : text;
   }

   /**
    * @return the text of a cell: its lines joined with a space, a line's runs as written.
    */
   public static String cellText(TitleCell cell, VSCompositeFormat titleFormat) {
      List<String> lines = new ArrayList<>();
      StringBuilder line = new StringBuilder();

      for(TitleRun run : cell.getRuns()) {
         if(!(run instanceof TextRun)) {
            continue;
         }

         if(run.isBreakBefore() && line.length() > 0) {
            lines.add(line.toString());
            line.setLength(0);
         }

         line.append(runText((TextRun) run, titleFormat));
      }

      if(line.length() > 0) {
         lines.add(line.toString());
      }

      return String.join(" ", lines);
   }

   /**
    * @return the design value of a title that is one text run, else its flattened text.
    */
   public static String plainValue(RichTitle rt, VSCompositeFormat titleFormat) {
      List<TitleRun> runs = rt.getRuns();

      if(runs.size() == 1 && runs.get(0) instanceof TextRun) {
         String value = ((TextRun) runs.get(0)).getValue().getDValue();
         return value == null ? "" : value;
      }

      return flatten(rt, titleFormat);
   }

   /**
    * @return the texts of the cells in the grid, in reading order, joined with the separator,
    *         or null when empty.
    */
   public static String flatten(RichTitle rt, VSCompositeFormat titleFormat) {
      List<TitleCell> cells = new ArrayList<>(rt.getCells());
      cells.sort(java.util.Comparator.comparingInt(TitleCell::getRow)
                    .thenComparingInt(TitleCell::getCol));
      List<String> texts = new ArrayList<>();

      for(TitleCell cell : cells) {
         // the layout draws no cell outside the grid
         if(!rt.isInGrid(cell)) {
            continue;
         }

         String text = cellText(cell, titleFormat).trim();

         if(!text.isEmpty()) {
            texts.add(text);
         }
      }

      return texts.isEmpty() ? null : String.join(CELL_SEPARATOR, texts);
   }
}
