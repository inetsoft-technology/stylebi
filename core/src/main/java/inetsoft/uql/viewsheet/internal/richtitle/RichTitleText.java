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

      String text = XUtil.format(runFormat(run, titleFormat), value);
      return text == null ? "" : text;
   }

   /**
    * @return the format of a run: its own, else the title's, else null.
    */
   public static Format runFormat(TextRun run, VSCompositeFormat titleFormat) {
      XFormatInfo info = run.getFormat();

      if(info != null) {
         return TableFormat.getFormat(info.getFormat(), info.getFormatSpec());
      }

      if(titleFormat != null) {
         return TableFormat.getFormat(titleFormat.getFormat(), titleFormat.getFormatExtent());
      }

      return null;
   }

   /**
    * @return the compact text of a value run, or null when it has none.
    */
   public static String compactText(TextRun run, VSCompositeFormat titleFormat) {
      if(!run.isValueRun()) {
         return null;
      }

      return CompactNumber.format(run.getValue().getRuntimeValue(true),
                                  runFormat(run, titleFormat));
   }

   /**
    * @return the text of a cell: its lines joined with a space, a line's runs as written.
    */
   public static String cellText(TitleCell cell, VSCompositeFormat titleFormat) {
      return cellText(cell.getRuns(), titleFormat, false);
   }

   /**
    * @return the text an info symbol is about: the cell's runs before it, back to the previous
    *         info symbol or the cell start, as one trimmed line; null when blank.
    */
   public static String infoLabel(TitleCell cell, TitleRun info,
                                  VSCompositeFormat titleFormat)
   {
      List<TitleRun> before = new ArrayList<>();

      for(TitleRun run : cell.getRuns()) {
         if(run == info) {
            break;
         }

         if(run instanceof SymbolRun && ((SymbolRun) run).getShape() == SymbolShape.INFO) {
            before.clear();
         }
         else {
            before.add(run);
         }
      }

      String text = cellText(before, titleFormat, false).trim();
      return text.isEmpty() ? null : text;
   }

   static String cellText(List<TitleRun> runs, VSCompositeFormat titleFormat, boolean spoken) {
      List<String> lines = new ArrayList<>();
      StringBuilder line = new StringBuilder();
      boolean setOff = false;

      for(TitleRun run : runs) {
         if(run.isBreakBefore() && line.length() > 0) {
            lines.add(line.toString());
            line.setLength(0);
            setOff = false;
         }

         // a hidden run leaves no text; its line break still applies
         if(run.isHidden()) {
            continue;
         }

         String word;
         boolean marker = true;

         if(run instanceof BadgeRun) {
            BadgeRun badge = (BadgeRun) run;

            if(spoken) {
               word = RichTitleSpeech.badgeText(badge, titleFormat);
            }
            else {
               SymbolShape leading = badge.leadingDirection();
               String leadWord = leading == null ? null : leading.word();
               StringBuilder text = new StringBuilder();

               for(String part : new String[] { leadWord, runText(badge, titleFormat),
                                                badge.stateWord() })
               {
                  if(part != null && !part.isEmpty()) {
                     text.append(text.length() > 0 ? " " : "").append(part);
                  }
               }

               word = text.toString();
            }
         }
         else if(run instanceof SymbolRun) {
            // an info symbol is silent and sets nothing off
            if(spoken && ((SymbolRun) run).getShape() == SymbolShape.INFO) {
               continue;
            }

            word = ((SymbolRun) run).direction().word();
            word = word == null ? "" : word;
         }
         else if(run instanceof TextRun) {
            word = spoken ? RichTitleSpeech.spokenText((TextRun) run, titleFormat) :
               runText((TextRun) run, titleFormat);
            marker = false;
         }
         else {
            continue;
         }

         // a symbol or badge is set off by a space on each side, added only before visible text
         setOff = setOff || marker;

         if(!word.isEmpty()) {
            if(setOff && line.length() > 0 && !endsInSpace(line) &&
               !Character.isWhitespace(word.charAt(0)))
            {
               line.append(' ');
            }

            line.append(word);
            setOff = marker;
         }
      }

      if(line.length() > 0) {
         lines.add(line.toString());
      }

      return String.join(" ", lines);
   }

   private static boolean endsInSpace(StringBuilder line) {
      return line.length() > 0 && Character.isWhitespace(line.charAt(line.length() - 1));
   }

   /**
    * @return true for a run that is plain text, not a badge.
    */
   public static boolean isPlainText(TitleRun run) {
      return run instanceof TextRun && !(run instanceof BadgeRun);
   }

   /**
    * @return the design value of a title that is one plain text run, else its flattened text.
    */
   public static String plainValue(RichTitle rt, VSCompositeFormat titleFormat) {
      List<TitleRun> runs = rt.getRuns();

      if(runs.size() == 1 && isPlainText(runs.get(0))) {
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
      List<String> texts = cellTexts(rt, titleFormat, false);
      return texts.isEmpty() ? null : String.join(CELL_SEPARATOR, texts);
   }

   /**
    * @return the non-empty texts of the cells in the grid, in reading order.
    */
   static List<String> cellTexts(RichTitle rt, VSCompositeFormat titleFormat, boolean spoken) {
      List<TitleCell> cells = new ArrayList<>(rt.getCells());
      cells.sort(java.util.Comparator.comparingInt(TitleCell::getRow)
                    .thenComparingInt(TitleCell::getCol));
      List<String> texts = new ArrayList<>();

      for(TitleCell cell : cells) {
         // the layout draws no cell outside the grid
         if(!rt.isInGrid(cell)) {
            continue;
         }

         String text = cellText(cell.getRuns(), titleFormat, spoken).trim();

         if(!text.isEmpty()) {
            texts.add(text);
         }
      }

      return texts;
   }
}
