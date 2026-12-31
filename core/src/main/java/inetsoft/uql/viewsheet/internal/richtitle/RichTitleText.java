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
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns a rich title into its one-line text.
 */
public final class RichTitleText {
   public static final String CELL_SEPARATOR = " \u00b7 ";

   private static final Pattern LINE_BREAKS = Pattern.compile("\\R+");

   private RichTitleText() {
   }

   /**
    * @return the formatted text of a run.
    */
   public static String runText(TextRun run, VSCompositeFormat titleFormat) {
      return runText(run, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return the formatted text of a run: its translation while it is literal and unwritten.
    */
   public static String runText(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr) {
      return runText(run, titleFormat, tr, true);
   }

   /**
    * @param plus false to leave out the plus sign a signed run adds.
    */
   static String runText(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr,
                         boolean plus)
   {
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      Object value = run.getValue().getRuntimeValue(true);

      if(value == null) {
         return RichTitleLocalization.nullText(run, translator);
      }

      String translated = RichTitleLocalization.translatedText(run, translator);

      if(translated != null) {
         return translated;
      }

      Format format = runFormat(run, titleFormat, translator);
      String text = XUtil.format(format, value);

      if(run.isSigned() && value instanceof Number number && isNumeric(format)) {
         text = signedText(number.doubleValue(), text, format, plus);
      }

      return text == null ? "" : text;
   }

   // the text of a number with a plus sign on a rise; one that rounds to zero reads as zero
   private static String signedText(double value, String text, Format format, boolean plus) {
      if(text == null || Double.isNaN(value) || Double.isInfinite(value)) {
         return text;
      }

      if(value == 0 || isZero(text)) {
         // true for a negative zero too
         return 1 / value < 0 ? XUtil.format(format, 0.0) : text;
      }

      return plus && value > 0 ? plusSign(text) : text;
   }

   // true if the text has digits and all are zero
   private static boolean isZero(String text) {
      return text.chars().anyMatch(Character::isDigit) &&
         text.chars().noneMatch(c -> Character.digit(c, 10) > 0);
   }

   private static String plusSign(String text) {
      return text.indexOf('+') >= 0 ? text : "+" + text;
   }

   private static boolean isNumeric(Format format) {
      return format == null || format instanceof NumberFormat;
   }

   /**
    * @return the format of a run: its own, else the title's, else null.
    */
   public static Format runFormat(TextRun run, VSCompositeFormat titleFormat) {
      return runFormat(run, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return the format of a run in the translator's locale.
    */
   public static Format runFormat(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr) {
      return format(run.getFormat(), titleFormat, tr);
   }

   /**
    * @return the format of the info, else the title's, else null, in the translator's locale.
    */
   static Format format(XFormatInfo info, VSCompositeFormat titleFormat, RunTranslator tr) {
      Locale locale = tr == null ? null : tr.getLocale();

      if(info != null) {
         return format(info.getFormat(), info.getFormatSpec(), locale);
      }

      if(titleFormat != null) {
         return format(titleFormat.getFormat(), titleFormat.getFormatExtent(), locale);
      }

      return null;
   }

   private static Format format(String format, String spec, Locale locale) {
      return locale == null ? TableFormat.getFormat(format, spec) :
         TableFormat.getFormat(format, spec, locale);
   }

   /**
    * @return the compact text of a value run, or null when it has none.
    */
   public static String compactText(TextRun run, VSCompositeFormat titleFormat) {
      return compactText(run, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return the compact text of a value run in the translator's locale, or null when it has
    *         none.
    */
   static String compactText(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr) {
      if(!run.isValueRun()) {
         return null;
      }

      Object value = run.getValue().getRuntimeValue(true);
      String text = CompactNumber.format(value, runFormat(run, titleFormat, tr));
      return text != null && run.isSigned() && value instanceof Number number &&
         number.doubleValue() > 0 ? plusSign(text) : text;
   }

   /**
    * @return the text of a cell: its lines joined with a space, a line's runs as written
    *         but for the space before a flagged text run.
    */
   public static String cellText(TitleCell cell, VSCompositeFormat titleFormat) {
      return cellText(cell.getRuns(), titleFormat, false, RunTranslator.NONE);
   }

   /**
    * @return the text an info symbol is about: the cell's runs before it, back to the previous
    *         info symbol or the cell start, as one trimmed line; null when blank.
    */
   public static String infoLabel(TitleCell cell, TitleRun info,
                                  VSCompositeFormat titleFormat)
   {
      return infoLabel(cell, info, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return the text an info symbol is about, as the runs read through the translator.
    */
   public static String infoLabel(TitleCell cell, TitleRun info,
                                  VSCompositeFormat titleFormat, RunTranslator tr)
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

      String text = cellText(before, titleFormat, false, tr).trim();
      return text.isEmpty() ? null : text;
   }

   static String cellText(List<TitleRun> runs, VSCompositeFormat titleFormat, boolean spoken,
                          RunTranslator tr)
   {
      return cellText(runs, titleFormat, spoken, tr, KeyEntries.NONE, TrendPoints.NONE);
   }

   private static String cellText(List<TitleRun> runs, VSCompositeFormat titleFormat,
                                  boolean spoken, RunTranslator tr, KeyEntries keys,
                                  TrendPoints points)
   {
      if(tr == null) {
         tr = RunTranslator.NONE;
      }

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
         boolean spaced = false;

         if(run instanceof BadgeRun) {
            BadgeRun badge = (BadgeRun) run;

            if(spoken) {
               word = RichTitleSpeech.badgeText(badge, titleFormat, tr);
            }
            else {
               SymbolShape leading = badge.leadingDirection();
               String leadWord = leading == null ? null : leading.word();
               StringBuilder text = new StringBuilder();

               for(String part : new String[] { leadWord, runText(badge, titleFormat, tr),
                                                RichTitleLocalization.stateWord(badge, tr) })
               {
                  if(part != null && !part.isEmpty()) {
                     text.append(text.length() > 0 ? " " : "").append(part);
                  }
               }

               word = text.toString();
            }
         }
         else if(run instanceof SymbolRun) {
            // a dot and an info symbol are silent but set the next word off
            word = ((SymbolRun) run).direction().word();
            word = word == null ? "" : word;
         }
         else if(run instanceof TextRun) {
            word = spoken ? RichTitleSpeech.spokenText((TextRun) run, titleFormat, tr) :
               runText((TextRun) run, titleFormat, tr);
            marker = false;
            spaced = ((TextRun) run).isSpaceBefore();
         }
         else if(run instanceof KeyRun) {
            // a key is read only aloud
            if(!spoken) {
               continue;
            }

            word = RichTitleSpeech.keyText(keys);
         }
         else if(run instanceof ProgressRun) {
            // a bar is read only aloud; unspoken it sets the next word off like a dot
            word = spoken && !((ProgressRun) run).isSilent() ?
               RichTitleSpeech.progressText((ProgressRun) run, tr) : "";
         }
         else if(run instanceof TrendRun && spoken) {
            word = RichTitleSpeech.trendText(points, titleFormat, tr);

            // one that draws nothing is as if it weren't there
            if(word.isEmpty()) {
               continue;
            }
         }
         else if(run instanceof TrendRun ||
            run instanceof IconRun icon && icon.getIcon() != null)
         {
            // silent like a dot: a trend is read only aloud, an icon never
            word = "";
         }
         else {
            // an unknown icon draws nothing
            continue;
         }

         // a symbol or badge is set off by a space on each side, added only before visible text
         setOff = setOff || marker;

         if(!word.isEmpty()) {
            // a flagged text run is set off from the text before it on its line
            if((setOff || spaced) && line.length() > 0 && !endsInSpace(line) &&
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
      return flatten(rt, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return the flattened text, as the runs read through the translator.
    */
   public static String flatten(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr) {
      List<String> texts = cellTexts(rt, titleFormat, false, tr);
      return texts.isEmpty() ? null : String.join(CELL_SEPARATOR, texts);
   }

   /**
    * @param tr the translator of the run's texts, or null for none.
    *
    * @return one line of text per title row, without the rows that have none: the texts of the
    *         row's cells joined with the separator. A cell over several rows is in its first.
    */
   public static List<String> flattenRows(RichTitle rt, VSCompositeFormat titleFormat,
                                          RunTranslator tr)
   {
      Map<Integer, List<TitleCell>> rows = new TreeMap<>();

      for(TitleCell cell : rt.getCells()) {
         rows.computeIfAbsent(cell.getRow(), row -> new ArrayList<>()).add(cell);
      }

      List<String> lines = new ArrayList<>();

      for(List<TitleCell> row : rows.values()) {
         String line = cellTexts(rt, row, titleFormat, false, tr, KeyEntries.NONE,
                                 TrendPoints.NONE).stream()
            // a value may bring its own line breaks
            .map(text -> LINE_BREAKS.matcher(text).replaceAll(" ").strip())
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(CELL_SEPARATOR));

         if(!line.isEmpty()) {
            lines.add(line);
         }
      }

      return lines;
   }

   /**
    * @return the non-empty texts of the cells in the grid, in reading order.
    */
   static List<String> cellTexts(RichTitle rt, VSCompositeFormat titleFormat, boolean spoken,
                                 RunTranslator tr)
   {
      return cellTexts(rt, titleFormat, spoken, tr, KeyEntries.NONE, TrendPoints.NONE);
   }

   static List<String> cellTexts(RichTitle rt, VSCompositeFormat titleFormat, boolean spoken,
                                 RunTranslator tr, KeyEntries keys, TrendPoints points)
   {
      return cellTexts(rt, rt.getCells(), titleFormat, spoken, tr, keys, points);
   }

   private static List<String> cellTexts(RichTitle rt, List<TitleCell> some,
                                         VSCompositeFormat titleFormat, boolean spoken,
                                         RunTranslator tr, KeyEntries keys,
                                         TrendPoints points)
   {
      List<TitleCell> cells = new ArrayList<>(some);
      cells.sort(java.util.Comparator.comparingInt(TitleCell::getRow)
                    .thenComparingInt(TitleCell::getCol));
      List<String> texts = new ArrayList<>();

      for(TitleCell cell : cells) {
         // the layout draws no cell outside the grid
         if(!rt.isInGrid(cell)) {
            continue;
         }

         String text = cellText(cell.getRuns(), titleFormat, spoken, tr, keys, points)
            .trim();

         if(!text.isEmpty()) {
            texts.add(text);

            if(spoken) {
               String word = boxWord(cell, tr);

               if(word != null) {
                  texts.add(word);
               }
            }
         }
      }

      return texts;
   }

   // the matched box rule as its own entry, unless a shown badge in the cell says it already
   private static String boxWord(TitleCell cell, RunTranslator tr) {
      CellBox box = cell.getBox();
      String match = box == null ? null : box.getMatchName();

      if(match == null || match.isEmpty()) {
         return null;
      }

      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      String word = RichTitleLocalization.boxRuleWord(box, match, translator);

      if(word == null || word.isEmpty()) {
         return null;
      }

      for(TitleRun run : cell.getRuns()) {
         if(run instanceof BadgeRun && !run.isHidden()) {
            BadgeRun badge = (BadgeRun) run;
            String badgeMatch = badge.getMatchName();

            if(badgeMatch != null && !badgeMatch.isEmpty() &&
               (badge.isShowStateWord() || badge.getPolarity() != null) &&
               word.equalsIgnoreCase(
                  RichTitleLocalization.ruleWord(badge, badgeMatch, translator)))
            {
               return null;
            }
         }
      }

      return word;
   }
}
