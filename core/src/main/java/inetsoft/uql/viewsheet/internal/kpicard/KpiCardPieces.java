/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.internal.ParameterTool;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.text.Format;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames.*;

/**
 * Makes the pieces of a card with their runtime values what the card shows. Nothing of it is
 * saved.
 */
public final class KpiCardPieces {
   private KpiCardPieces() {
   }

   /**
    * @param title  a runtime copy of the pieces, changed in place.
    * @param format the format they inherit from.
    * @param tr     the translator of the pieces' texts.
    * @param vars   the values of the parameters inside texts, or null to leave those as written.
    */
   public static void complete(RichTitle title, VSCompositeFormat format, RunTranslator tr,
                               VariableTable vars)
   {
      for(String id : TEXTS) {
         // the object's number format is the value's, not that of the words beside it
         if(title.getRun(id) instanceof TextRun text && text.getFormat() == null) {
            text.setFormat(new XFormatInfo());
         }
      }

      if(title.getRun(VALUE_RUN) instanceof TextRun value && !showsAsText(value, format)) {
         value.setFormat(new XFormatInfo());
      }

      if(vars != null) {
         for(TitleRun run : title.getRuns()) {
            if(run instanceof TextRun text &&
               RichTitleLocalization.translatedText(text, tr) == null)
            {
               parseParameters(text.getValue(), vars);
            }
         }

         if(title.getAltText() != null) {
            parseParameters(title.getAltText(), vars);
         }
      }

      KpiCardDifference.show(title, format, tr);

      for(TitleRun run : title.getRuns()) {
         if(run instanceof TextRun text) {
            removeLineBreaks(text, format, tr);
         }
      }

      // the text beside the bar says the percentage
      if(title.getRun(TARGET_RUN) instanceof ProgressRun bar &&
         title.getRun(TARGET_LABEL_RUN) instanceof TextRun label && !label.isHidden() &&
         !RichTitleText.runText(label, format, tr).isBlank())
      {
         bar.setSilent(true);
      }
   }

   /**
    * Gives the texts and symbols in the muted tone, which includes an info symbol without a
    * colour, another colour. Those in a box with its own background stay.
    * @param title a runtime copy of the pieces, changed in place.
    */
   public static void replaceMuted(RichTitle title, RunColor color) {
      for(TitleCell cell : title.getCells()) {
         CellBox box = cell.getBox();
         RunHighlight boxRule = box == null ? null : box.getMatch();

         if(box != null && box.getBackground() != null ||
            boxRule != null && boxRule.getRunBackground() != null)
         {
            continue;
         }

         if(box != null && isMuted(box.getForeground())) {
            box.setForeground(color);
         }

         if(boxRule != null && isMuted(boxRule.getRunForeground())) {
            boxRule.setRunForeground(color);
         }

         for(TitleRun run : cell.getRuns()) {
            boolean info = run instanceof SymbolRun symbol && symbol.getShape() == SymbolShape.INFO;

            // a badge has its own fill, and a bar is not text
            if(run instanceof BadgeRun || !(run instanceof TextRun || run instanceof SymbolRun)) {
               continue;
            }

            if(isMuted(run.getForeground()) || info && run.getForeground() == null) {
               run.setForeground(color);
            }

            if(run.getMatch() != null && isMuted(run.getMatch().getRunForeground())) {
               run.getMatch().setRunForeground(color);
            }
         }
      }
   }

   private static boolean isMuted(RunColor color) {
      return color != null && color.getTone() == Tone.MUTED;
   }

   /**
    * @param vars the values of the parameters, or null to leave those as written.
    * @return the translator with the parameters inside its texts replaced and no line breaks.
    */
   public static RunTranslator withParameters(RunTranslator tr, VariableTable vars) {
      return child -> onOneLine(vars == null ? tr.translate(child) :
         new ParameterTool().parseParameters(vars, tr.translate(child)));
   }

   // a piece is drawn on one line, so its breaks would put the lines on each other
   private static void removeLineBreaks(TextRun run, VSCompositeFormat format, RunTranslator tr) {
      String text = RichTitleText.runText(run, format, tr);
      String line = onOneLine(text);

      if(!Objects.equals(text, line)) {
         run.getValue().setRValue(line);
         // the text is formatted already
         run.setFormat(new XFormatInfo());
      }
   }

   private static String onOneLine(String text) {
      return text == null || !LINE_BREAKS.matcher(text).find() ? text :
         LINE_BREAKS.matcher(text).replaceAll(" ").strip();
   }

   private static void parseParameters(DynamicValue value, VariableTable vars) {
      ParameterTool tool = new ParameterTool();

      if(value.getRuntimeValue(true) instanceof String text && tool.containsParameter(text)) {
         value.setRValue(tool.parseParameters(vars, text));
      }
   }

   // false when a normal text ignores the object's format, as a date's on a number
   private static boolean showsAsText(TextRun run, VSCompositeFormat format) {
      Object value = run.getValue().getRuntimeValue(true);

      if(run.getFormat() != null || !(value instanceof Number)) {
         return true;
      }

      Format shown = RichTitleText.runFormat(run, format);
      return shown == null ||
         XUtil.format(shown, value).equals(XUtil.format(shown, value, true));
   }

   private static final Pattern LINE_BREAKS = Pattern.compile("\\R+");
   // the pieces that are words
   private static final List<String> TEXTS =
      List.of(LABEL_RUN, UNIT_RUN, COMPARE_LABEL_RUN, TARGET_LABEL_RUN);
}
