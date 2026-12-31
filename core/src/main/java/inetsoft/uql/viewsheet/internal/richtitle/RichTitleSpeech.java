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

import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.util.Catalog;
import inetsoft.util.ExtendedDecimalFormat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Format;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns a rich title into the one sentence a screen reader says.
 */
public final class RichTitleSpeech {
   private RichTitleSpeech() {
   }

   /**
    * @return the alt text when set, else the cells' spoken texts joined with commas, or null
    *         when nothing is left.
    */
   public static String sentence(RichTitle rt, VSCompositeFormat titleFormat) {
      return sentence(rt, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the title's texts, or null for none.
    *
    * @return the sentence as the alt text and the runs read through the translator.
    */
   public static String sentence(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr) {
      return sentence(rt, titleFormat, tr, KeyEntries.NONE);
   }

   /**
    * @param keys the entries recorded for the title's keys, or null for none.
    *
    * @return the sentence, with each key read as its legend.
    */
   public static String sentence(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr,
                                 KeyEntries keys)
   {
      return sentence(rt, titleFormat, tr, keys, TrendPoints.NONE);
   }

   /**
    * @param points the points of the title's trends, or null for none.
    *
    * @return the sentence, with each trend read as its first and last value.
    */
   public static String sentence(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr,
                                 KeyEntries keys, TrendPoints points)
   {
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      String alt = RichTitleLocalization.altText(rt, translator);

      if(alt != null && !alt.trim().isEmpty()) {
         return alt.trim();
      }

      List<String> texts = RichTitleText.cellTexts(rt, titleFormat, true, translator, keys,
                                                     points);
      // one space between words, as a reader says them; the alt text stays as written
      return texts.isEmpty() ? null :
         WHITESPACE.matcher(String.join(", ", texts)).replaceAll(" ").trim();
   }

   static String keyText(KeyEntries keys) {
      if(keys == null || keys.entries().isEmpty()) {
         return "";
      }

      Catalog catalog = Catalog.getCatalog();
      StringBuilder text = new StringBuilder(catalog.getString("Legend")).append(": ");
      boolean first = true;

      for(KeyEntry entry : keys.entries()) {
         text.append(first ? "" : ", ").append(entry.label());
         first = false;
      }

      int more = keys.total() - keys.entries().size();

      if(more > 0) {
         text.append(", ").append(catalog.getString("and {0} more", more));
      }

      return text.toString();
   }

   /**
    * @return the bar's whole percent of target, or its missing text when the ratio is missing.
    */
   static String progressText(ProgressRun run, RunTranslator tr) {
      Double ratio = run.ratio();

      if(ratio == null) {
         return RichTitleLocalization.nullText(run, tr == null ? RunTranslator.NONE : tr);
      }

      double percent = ratio * 100;
      // past a long's range a double has no fraction left to round
      Object whole = Math.abs(percent) < 1e18 ? (Object) Math.round(percent) :
         BigDecimal.valueOf(percent).setScale(0, RoundingMode.HALF_UP);
      return Catalog.getCatalog().getString("{0}% of target", whole);
   }

   /**
    * @return the first and the last value, or an empty text for points that draw nothing.
    */
   static String trendText(TrendPoints points, VSCompositeFormat titleFormat, RunTranslator tr) {
      if(points == null || !points.isDrawable()) {
         return "";
      }

      Format format = RichTitleText.format(points.format(), titleFormat, tr);
      return Catalog.getCatalog().getString(
         "trend from {0} to {1}", unitWord(XUtil.format(format, points.first()), format),
         unitWord(XUtil.format(format, points.last()), format));
   }

   static String badgeText(BadgeRun badge, VSCompositeFormat titleFormat, RunTranslator tr) {
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      SymbolShape leading = badge.leadingDirection();
      String match = badge.getMatchName();
      boolean say = match != null && !match.isEmpty() &&
         (badge.isShowStateWord() || badge.getPolarity() != null);
      StringBuilder spoken = new StringBuilder();

      // "up" says what the plus sign would
      for(String part : new String[] { leading == null ? null : leading.word(),
                                       spokenText(badge, titleFormat, translator,
                                                  leading != SymbolShape.UP),
                                       say ? RichTitleLocalization.ruleWord(badge, match, translator) : null })
      {
         if(part != null && !part.isEmpty()) {
            spoken.append(spoken.length() > 0 ? " " : "").append(part);
         }
      }

      return spoken.toString();
   }

   static String spokenText(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr) {
      return spokenText(run, titleFormat, tr, true);
   }

   private static String spokenText(TextRun run, VSCompositeFormat titleFormat, RunTranslator tr,
                                    boolean plus)
   {
      String text = RichTitleText.runText(run, titleFormat, tr, plus);

      // a translation is said as it is
      if(RichTitleLocalization.translatedText(run, tr == null ? RunTranslator.NONE : tr) != null) {
         return text;
      }

      return unitWord(text, RichTitleText.runFormat(run, titleFormat, tr));
   }

   // the first K, M or B right after a digit becomes its word when the format adds one
   private static String unitWord(String text, Format format) {
      if(!(format instanceof ExtendedDecimalFormat decimal) ||
         decimal.getExtendedDataSymbol() == ' ')
      {
         return text;
      }

      for(int i = 1; i < text.length(); i++) {
         String key;

         switch(Character.toUpperCase(text.charAt(i))) {
         case 'K':
            key = "thousand";
            break;
         case 'M':
            key = "million";
            break;
         case 'B':
            key = "billion";
            break;
         default:
            continue;
         }

         if(Character.isDigit(text.charAt(i - 1))) {
            return text.substring(0, i) + " " + Catalog.getCatalog().getString(key) +
               text.substring(i + 1);
         }
      }

      return text;
   }

   private static final Pattern WHITESPACE = Pattern.compile("\\s+");
}
