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

import inetsoft.report.StyleFont;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSFormat;

import java.awt.Font;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * A component's footer: a rich title of at most two lines of text and symbols, drawn small and
 * muted at the bottom.
 */
public final class TitleFooter {
   /**
    * The XML element of a stored footer.
    */
   public static final String TAG = "chartFooter";

   /**
    * The space between the footer and what is above it.
    */
   public static final int GAP = ResolvedFootnote.GAP;

   /**
    * The pattern of a time run without a format of its own.
    */
   public static final String TIME_PATTERN = "yyyy-MM-dd HH:mm z";

   /**
    * The most rows a footer shows.
    */
   public static final int MAX_ROWS = 2;

   private TitleFooter() {
   }

   /**
    * @param titleFormat the format of the component's title, or null for none.
    *
    * @return the format the footer's runs inherit from: the title's font, plain and two pixels
    *         smaller but at least nine, in the muted tone, without the title's number format.
    */
   public static VSCompositeFormat format(VSCompositeFormat titleFormat, boolean dark) {
      VSCompositeFormat format = titleFormat == null ? new VSCompositeFormat() :
         titleFormat.clone();
      float scale = format.getRScaleFont();
      format.setRScaleFont(1);
      Font font = format.getFont();
      format.setRScaleFont(scale);
      String family = font == null ? StyleFont.DEFAULT_FONT_FAMILY : font.getName();
      int size = font == null ? DEFAULT_SIZE : Math.round(font.getSize2D());

      VSFormat user = format.getUserDefinedFormat();
      user.setFont(new StyleFont(family, Font.PLAIN, Math.max(MIN_SIZE, size - 2)));
      user.setForeground(Tone.MUTED.ink(dark));
      // the runtime value falls back to the design one, so both are cleared
      user.setFormatValue(null);
      user.setFormat(null);
      user.setFormatExtentValue(null);
      user.setFormatExtent(null);
      return format;
   }

   /**
    * @return true if a run of the footer shows the time.
    */
   public static boolean isTimed(RichTitle footer) {
      return footer.getRuns().stream()
         .anyMatch(run -> run instanceof TextRun text && text.isLastUpdated());
   }

   /**
    * Makes the footer to draw and read: the time in its time runs, at most two lines, and
    * without what a footer doesn't show.
    * @param footer the stored footer with its evaluated values; it isn't changed.
    * @param time when the component's data was read.
    */
   public static RichTitle runtime(RichTitle footer, DataTime time) {
      RichTitle copy = footer.clone();
      List<TitleRow> rows = copy.getRows();

      if(rows.size() > MAX_ROWS) {
         rows.subList(MAX_ROWS, rows.size()).clear();
      }

      // a time never decides where a line breaks, so it can't change the height
      boolean wraps = rows.size() == 1 && !isTimed(copy);

      for(TitleCell cell : copy.getCells()) {
         cell.setBox(null);
         cell.setHideWhenNarrow(false);
         cell.setMaxLines(wraps ? cell.getMaxLines() : 1);
         cell.getRuns().removeIf(run -> !isShown(run));

         for(TitleRun run : cell.getRuns()) {
            run.setBreakBefore(false);

            if(run.getSeries() != null) {
               run.setForeground(null);
            }

            if(run instanceof TextRun text && text.getSource() != null) {
               showTime(text, text.isLastUpdated() ? time : DataTime.NONE);
            }
         }
      }

      return copy;
   }

   /**
    * @return true if a footer shows the run: text, or a symbol without a tooltip.
    */
   public static boolean isShown(TitleRun run) {
      return RichTitleText.isPlainText(run) ||
         run instanceof SymbolRun symbol && symbol.getShape() != SymbolShape.INFO;
   }

   private static void showTime(TextRun run, DataTime time) {
      run.setHideWhenEmpty(false);

      if(time.pending()) {
         run.setFormat(null);
         run.showValue(BLANK);
         return;
      }

      if(run.getFormat() == null) {
         run.setFormat(new XFormatInfo(XConstants.TIMEINSTANT_FORMAT, TIME_PATTERN));
      }

      run.showValue(time.millis() == null ? null : new Date(time.millis()));
   }

   /**
    * Lays the footer out. Its height never depends on the time.
    * @param footer the stored footer with its evaluated values.
    * @param titleFormat the format of the component's title.
    * @param width the width between the component's borders and padding.
    * @param maxBand the most height the footer and the gap above it may take.
    * @param tr the translator of the footer's texts, or null for none.
    * @param cache keeps the layouts between calls.
    * @return the footer, its lane as tall as its lines, or null when it has nothing to show or
    *         doesn't fit whole.
    */
   public static ResolvedRichTitle layout(RichTitle footer, VSCompositeFormat titleFormat,
                                          int width, int maxBand, boolean dark, DataTime time,
                                          RunTranslator tr, TextMeasurer m,
                                          ResolvedTitleCache cache)
   {
      if(footer == null || width < 1) {
         return null;
      }

      VSCompositeFormat format = format(titleFormat, dark);
      ResolvedRichTitle sized =
         resolve(runtime(footer, DataTime.PENDING), format, width, 0, dark, tr, m, cache);
      int height = sized.getLaneHeight();

      if(height < 1 || height + GAP > maxBand) {
         return null;
      }

      return time.pending() || !isTimed(footer) ? sized :
         resolve(runtime(footer, time), format, width, height, dark, tr, m, cache);
   }

   // height: the lane's height, 0 to take the content's
   private static ResolvedRichTitle resolve(RichTitle footer, VSCompositeFormat format,
                                            int width, int height, boolean dark,
                                            RunTranslator tr, TextMeasurer m,
                                            ResolvedTitleCache cache)
   {
      Map<String, RunContent> content = RichTitleResolver.content(
         footer, format, dark, SeriesColors.NONE, KeyEntries.NONE, true, tr);
      return cache.get(
         footer, content, null, width, 0, height, dark, 0,
         () -> RichTitleResolver.resolve(footer, content, null, width, 0, height, dark, 0, true,
                                         m));
   }

   /**
    * @return what a screen reader says for the footer, or null for nothing.
    */
   public static String spoken(RichTitle footer, VSCompositeFormat titleFormat, DataTime time,
                               RunTranslator tr)
   {
      String text = RichTitleSpeech.sentence(runtime(footer, time), format(titleFormat, false),
                                             tr);
      text = text == null ? "" : text.replace(BLANK, " ").strip();
      return text.isEmpty() ? null : text;
   }

   // a line of its own height without a mark on it
   private static final String BLANK = "\u00a0";
   private static final int MIN_SIZE = 9;
   private static final int DEFAULT_SIZE = 11;
}
