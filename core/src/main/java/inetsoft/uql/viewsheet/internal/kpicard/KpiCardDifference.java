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

import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;

import java.text.DecimalFormat;
import java.text.Format;
import java.text.NumberFormat;
import java.util.regex.Pattern;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames.*;

/**
 * Completes the text of the pieces that show a difference: one of percentages is in points, and
 * the unit of the value is repeated.
 */
public final class KpiCardDifference {
   private KpiCardDifference() {
   }

   /**
    * @param title  a runtime copy of the pieces, changed in place.
    * @param format the format they inherit from.
    * @param tr     the translator of the pieces' texts.
    */
   static void show(RichTitle title, VSCompositeFormat format, RunTranslator tr) {
      for(TitleRun run : title.getRuns()) {
         String text = run instanceof TextRun difference ?
            text(title, difference, format, tr) : null;

         if(text != null) {
            ((TextRun) run).getValue().setRValue(text);
            // the text is formatted already
            ((TextRun) run).setFormat(new XFormatInfo());
         }
      }
   }

   // null for a piece that stays as it is
   private static String text(RichTitle title, TextRun run, VSCompositeFormat format,
                              RunTranslator tr)
   {
      if(!isDifference(run) || run.isScripted(TitleProperty.VALUE) ||
         !(run.getValue().getRuntimeValue(true) instanceof Number number) ||
         TitleRun.isEmptyValue(number))
      {
         return null;
      }

      // a message or a date has no place for the sign
      if(run.getFormat() == null &&
         RichTitleText.runFormat(run, format, tr) instanceof Format shown &&
         !(shown instanceof NumberFormat))
      {
         run.setFormat(new XFormatInfo());
      }

      String text = RichTitleText.runText(run, format, tr);
      Format own = RichTitleText.runFormat(run, format, tr);
      String unit = unit(title, format, tr);

      // an author's own percent format of the piece stays a percentage
      if(run.getFormat() == null && own instanceof DecimalFormat decimal &&
         decimal.getMultiplier() == 100)
      {
         String sign = String.valueOf(decimal.getDecimalFormatSymbols().getPercent());
         text = Catalog.getCatalog().getString(
            POINTS, SPACE_AROUND.matcher(text.replace(sign, "").replace("%", "")).replaceAll(""));
      }
      else if(unit.isEmpty()) {
         return null;
      }

      return unit.isEmpty() || Character.isWhitespace(unit.charAt(0)) ? text + unit :
         text + " " + unit;
   }

   private static boolean isDifference(TextRun run) {
      String value = run.getValue().getDValue();
      return CHANGE_RUN.equals(run.getId()) && cardValue(CHANGE).equals(value) ||
         TARGET_RUN.equals(run.getId()) && cardValue(TARGET_CHANGE).equals(value);
   }

   // as it stands beside the value
   private static String unit(RichTitle title, VSCompositeFormat format, RunTranslator tr) {
      return title.getRun(UNIT_RUN) instanceof TextRun unit && !unit.isScriptHidden() &&
         unit.getValue().getRuntimeValue(true) != null ?
         RichTitleText.runText(unit, format, tr) : "";
   }

   /**
    * The catalog text of a difference of percentages.
    */
   public static final String POINTS = "{0} pts";
   // strip() leaves the no-break spaces some languages put before the percent sign
   private static final Pattern SPACE_AROUND = Pattern.compile(
      "^[\\s\\u00a0\\u202f]+|[\\s\\u00a0\\u202f]+$");
}
