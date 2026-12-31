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

import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.internal.richtitle.CompactNumber;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLayout;
import inetsoft.uql.viewsheet.internal.richtitle.ShortTexts;
import inetsoft.util.Catalog;

import java.text.Format;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.*;

/**
 * The texts a KPI card writes by itself, in the viewer's language.
 */
public final class KpiCardTexts {
   private KpiCardTexts() {
   }

   /**
    * Get the text that names the earlier period, e.g. "vs previous month".
    *
    * @param label what the periods are, null if there is no comparison.
    * @param unit  the unit of the comparison.
    * @param count the N of the last N units.
    */
   public static String compareLabel(Catalog catalog, KpiPeriods.Label label, KpiCard.Period unit,
                                     int count)
   {
      if(label == null) {
         return null;
      }

      String name = unit.name().toLowerCase(Locale.ROOT);

      return switch(label) {
         case UNIT -> catalog.getString(COMPARE + "previous." + name);
         case COUNT -> count == 1 ? catalog.getString(COMPARE + "previous." + name) :
            catalog.getString(COMPARE + "lastN." + name, count);
         case RANGE -> catalog.getString(COMPARE + "previous.period");
         case YEAR_UNIT -> catalog.getString(
            COMPARE + (unit == KpiCard.Period.YEAR ? "previous.year" : "lastYear." + name));
         case YEAR_RANGE -> catalog.getString(COMPARE + "lastYear.period");
      };
   }

   /**
    * Get the text beside a target shown as a difference, e.g. "vs target 50,000".
    *
    * @param format the format of the value, may be null.
    */
   public static String targetDifference(Catalog catalog, Number target, Format format) {
      return target == null ? null :
         catalog.getString(DIFFERENCE, XUtil.format(format, target, true));
   }

   /**
    * Get the text beside a target shown as progress, e.g. "82% of target 50,000".
    *
    * @param percent the value as a fraction of the target.
    * @param format  the format of the value, may be null.
    * @param locale  the locale of the card's numbers.
    */
   public static String targetPercent(Catalog catalog, Number target, Number percent,
                                      Format format, Locale locale)
   {
      return target == null || percent == null ? null :
         catalog.getString(PERCENT,
                           NumberFormat.getPercentInstance(locale).format(percent),
                           XUtil.format(format, target, true));
   }

   /**
    * Get the text of {@link #targetDifference} and how it gives way: the target in its short
    * form, then no target.
    */
   public static ShortTexts targetDifferenceTexts(Catalog catalog, Number target, Format format) {
      String text = targetDifference(catalog, target, format);

      if(text == null) {
         return null;
      }

      List<String> steps = new ArrayList<>();
      String compact = CompactNumber.format(target, format);

      if(compact != null) {
         steps.add(catalog.getString(DIFFERENCE, compact));
      }

      steps.add(catalog.getString(DIFFERENCE + WITHOUT_TARGET));
      return new ShortTexts(text, steps, true,
                            breaks(catalog, DIFFERENCE, XUtil.format(format, target, true)));
   }

   /**
    * Get the text of {@link #targetPercent} and how it gives way: the target in its short form,
    * then no target, then the percentage alone.
    */
   public static ShortTexts targetPercentTexts(Catalog catalog, Number target, Number percent,
                                               Format format, Locale locale)
   {
      String text = targetPercent(catalog, target, percent, format, locale);

      if(text == null) {
         return null;
      }

      List<String> steps = new ArrayList<>();
      String part = NumberFormat.getPercentInstance(locale).format(percent);
      String compact = CompactNumber.format(target, format);

      if(compact != null) {
         steps.add(catalog.getString(PERCENT, part, compact));
      }

      steps.add(catalog.getString(PERCENT + WITHOUT_TARGET, part));
      steps.add(part + RichTitleLayout.ELLIPSIS);
      return new ShortTexts(text, steps, false,
                            breaks(catalog, PERCENT, part, XUtil.format(format, target, true)));
   }

   // the indexes of the spaces between the words, none of those inside the numbers
   private static List<Integer> breaks(Catalog catalog, String key, String... numbers) {
      Object[] marks = new Object[numbers.length];

      for(int i = 0; i < marks.length; i++) {
         marks[i] = String.valueOf((char) (FIRST_MARK + i));
      }

      List<Integer> breaks = new ArrayList<>();
      int index = 0;

      for(char c : catalog.getString(key, marks).toCharArray()) {
         int number = c - FIRST_MARK;

         if(number >= 0 && number < numbers.length) {
            index += numbers[number].length();
            continue;
         }

         if(c == ' ') {
            breaks.add(index);
         }

         index++;
      }

      return breaks;
   }

   /**
    * Get the text of the period that the value covers, e.g. "June 2026".
    */
   public static String period(Catalog catalog, DateSpan span) {
      if(span == null) {
         return null;
      }

      Locale locale = getLocale(catalog);
      LocalDate first = span.firstDay();

      for(int i = 0; i < WHOLE_UNITS.length; i++) {
         if(KpiPeriods.unitOf(span.start(), WHOLE_UNITS[i], null).equals(span)) {
            return format(DateTimeFormatter.ofLocalizedPattern(PATTERNS[i]), locale, first);
         }
      }

      DateTimeFormatter format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
      String from = format(format, locale, first);

      return first.equals(span.lastDay()) ? from :
         catalog.getString("kpiCard.period.range", from, format(format, locale, span.lastDay()));
   }

   private static String format(DateTimeFormatter format, Locale locale, LocalDate date) {
      // the data's calendar, not the locale's, e.g. the Thai one
      return format.withLocale(locale).withChronology(IsoChronology.INSTANCE).format(date);
   }

   private static Locale getLocale(Catalog catalog) {
      return catalog.getLocale() == null ? Locale.getDefault() : catalog.getLocale();
   }

   private static final String COMPARE = "kpiCard.compare.";
   private static final String DIFFERENCE = "kpiCard.target.difference";
   private static final String PERCENT = "kpiCard.target.percent";
   private static final String WITHOUT_TARGET = ".short";
   // a private use character, which no text has
   private static final char FIRST_MARK = '\uE000';
   private static final KpiCard.Period[] WHOLE_UNITS = {
      KpiCard.Period.MONTH, KpiCard.Period.QUARTER, KpiCard.Period.YEAR };
   private static final String[] PATTERNS = { "yMMMM", "yQQQ", "y" };
}
