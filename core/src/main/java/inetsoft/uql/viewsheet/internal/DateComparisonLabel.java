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
package inetsoft.uql.viewsheet.internal;

import inetsoft.uql.XConstants;
import inetsoft.util.Catalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * The short text that names the period a date comparison compares with, e.g. "vs Q2".
 * "Last week", "yesterday" and the like are used only when they are true at the time the text
 * is read, otherwise the period is named by its date.
 */
public final class DateComparisonLabel {
   private DateComparisonLabel(DateComparisonPair pair, Catalog catalog, Locale locale, Date now) {
      this.pair = pair;
      this.catalog = catalog;
      this.locale = locale == null ? Locale.getDefault() : locale;
      this.now = now;
      this.newest = toLocalDate(pair.getNewestStart());
      this.compared = toLocalDate(pair.getComparedStart());
   }

   /**
    * Get the label of a comparison.
    *
    * @param dc      the comparison in effect, with its dynamic values resolved.
    * @param catalog the reader's catalog.
    * @param locale  the reader's locale, for month names and dates.
    * @param now     the time of reading.
    *
    * @return the label, or null if there is nothing to compare with.
    */
   public static String getLabel(DateComparisonInfo dc, Catalog catalog, Locale locale, Date now) {
      DateComparisonPair pair = DateComparisonPair.create(dc, now);

      return pair == null ? null : new DateComparisonLabel(pair, catalog, locale, now).getLabel();
   }

   private String getLabel() {
      return pair.isCustom() ? getRangeLabel() : getPeriodLabel();
   }

   private String getRangeLabel() {
      LocalDate end = toLocalDate(pair.getComparedEnd());
      String first = format(compared, "dayYear", DAY_YEAR);

      return compared.equals(end) ? getString("period", first) :
         getString("range", first, format(end, "dayYear", DAY_YEAR));
   }

   private String getPeriodLabel() {
      DateComparisonInfo dc = pair.getComparison();
      DateComparisonInterval interval = dc.getInterval();
      StandardPeriods periods = (StandardPeriods) dc.getPeriods();
      int period = periods.getDateLevel();
      int unit = getIntervalUnit(interval, period);
      int context = interval.getContextLevel();

      // the interval repeats inside the period, so neither "same" nor "to date" is one slice
      if(unit > 0 && context < period) {
         return getWholePeriodLabel(period, false);
      }

      boolean toDate = unit > 0 &&
         (interval.getLevel() & DateComparisonInfo.TO_DATE) == DateComparisonInfo.TO_DATE;

      // the settings ignore the period's own "to date" when the interval is the period
      if(periods.isToDate() && unit != period) {
         toDate = true;
      }

      return unit < 0 || unit == period ?
         getWholePeriodLabel(period, toDate && period != XConstants.DAY_DATE_GROUP) :
         getSameUnitLabel(period, unit, toDate && unit != XConstants.DAY_DATE_GROUP);
   }

   /**
    * Get the level of the interval's unit, -1 if the whole period is compared.
    */
   private int getIntervalUnit(DateComparisonInterval interval, int period) {
      if(interval.getLevel() == DateComparisonInfo.ALL) {
         return -1;
      }

      int context = DateComparisonInfo.getCalendarLevel(interval.getContextLevel());

      // no interval is applied for such a context, see DateComparisonInfo
      if(context < DateComparisonInfo.getCalendarLevel(period)) {
         return -1;
      }

      return DateComparisonUtil.dcIntervalLevelToDateGroupLevel(interval.getLevel());
   }

   private String getWholePeriodLabel(int period, boolean toDate) {
      String suffix = toDate ? ".toDate" : "";

      if(period == XConstants.WEEK_DATE_GROUP) {
         return isLastPeriod(period) ? getString("lastWeek" + suffix) :
            getString("weekOf" + suffix, getPeriodName(period));
      }

      if(period == XConstants.DAY_DATE_GROUP && isLastPeriod(period)) {
         return getString("yesterday");
      }

      return getString("period" + suffix, getPeriodName(period));
   }

   private String getSameUnitLabel(int period, int unit, boolean toDate) {
      String key = "same." + getLevelName(unit).toLowerCase(Locale.ROOT);
      String suffix = toDate ? ".toDate" : "";

      if(isLastPeriod(period)) {
         return getString(key + ".last" + getLevelName(period) + suffix);
      }

      if(period == XConstants.WEEK_DATE_GROUP) {
         return getString(key + ".ofWeek", getPeriodName(period));
      }

      return getString(key + ".of" + suffix, getPeriodName(period));
   }

   /**
    * Check if the compared period is the calendar period just before the current one.
    */
   private boolean isLastPeriod(int period) {
      Calendar calendar = DateComparisonInfo.getCalendar();
      calendar.setTime(now);
      DateComparisonInfo.setDateToLevelStart(calendar, period);
      calendar.add(DateComparisonInfo.getCalendarLevel(period),
                   period == XConstants.QUARTER_DATE_GROUP ? -3 : -1);

      return compared.equals(toLocalDate(calendar.getTime()));
   }

   /**
    * Get the name of the compared period, with its year if the newest one is in another year.
    */
   private String getPeriodName(int period) {
      boolean year = compared.getYear() != newest.getYear();

      switch(period) {
      case XConstants.YEAR_DATE_GROUP:
         return format(compared, "year", "y");
      case XConstants.QUARTER_DATE_GROUP:
         String quarter = String.valueOf((compared.getMonthValue() + 2) / 3);
         return year ? getString("quarterYear", quarter, String.valueOf(compared.getYear())) :
            getString("quarter", quarter);
      case XConstants.MONTH_DATE_GROUP:
         return year ? format(compared, "monthYear", "MMM y") : format(compared, "month", "MMM");
      default:
         return year ? format(compared, "dayYear", DAY_YEAR) : format(compared, "day", "MMM d");
      }
   }

   /**
    * Format a date with a pattern of the catalog.
    * @param standard the pattern to use when the catalog has none, or one that doesn't work.
    */
   private String format(LocalDate date, String name, String standard) {
      // not the JDK's localized patterns, its COMPAT locale provider has none
      String key = PREFIX + "pattern." + name;
      String pattern = catalog.getString(key);

      if(pattern != null) {
         try {
            String text = DateTimeFormatter.ofPattern(pattern, locale).format(date);

            if(!text.isBlank()) {
               return text;
            }
         }
         catch(IllegalArgumentException | DateTimeException ex) {
            LOG.debug("Invalid date pattern {}={}", key, pattern, ex);
         }
      }

      return DateTimeFormatter.ofPattern(standard, locale).format(date);
   }

   private String getString(String key, Object... params) {
      return catalog.getString(PREFIX + key, params);
   }

   private static String getLevelName(int level) {
      switch(level) {
      case XConstants.YEAR_DATE_GROUP:
         return "Year";
      case XConstants.QUARTER_DATE_GROUP:
         return "Quarter";
      case XConstants.MONTH_DATE_GROUP:
         return "Month";
      case XConstants.WEEK_DATE_GROUP:
         return "Week";
      default:
         return "Day";
      }
   }

   private static LocalDate toLocalDate(Date date) {
      return Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
   }

   private final DateComparisonPair pair;
   private final Catalog catalog;
   private final Locale locale;
   private final Date now;
   private final LocalDate newest;
   private final LocalDate compared;

   private static final String PREFIX = "date.comparison.versus.";
   private static final String DAY_YEAR = "MMM d, y";
   private static final Logger LOG = LoggerFactory.getLogger(DateComparisonLabel.class);
}
