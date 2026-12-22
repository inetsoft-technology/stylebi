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

import inetsoft.uql.*;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.asset.DCNamedGroupInfo;

import java.util.*;

/**
 * The two periods a date comparison compares: the newest one its settings select and the one
 * just before it. Which periods they are depends on the settings only, never on the data.
 */
public final class DateComparisonPair {
   private DateComparisonPair(DateComparisonInfo comparison) {
      this.comparison = comparison;
   }

   /**
    * Get the periods a comparison compares.
    *
    * @param dc  the comparison in effect, with its dynamic values resolved. It isn't changed.
    * @param now the time used where the settings say "today".
    *
    * @return the pair, or null if there is no earlier period to compare with.
    */
   public static DateComparisonPair create(DateComparisonInfo dc, Date now) {
      DateComparisonInfo comparison = dc == null || dc.invalid() ? null : dc.clone();

      if(comparison == null) {
         return null;
      }

      // a change option selects one more period back than the count says
      comparison.setComparisonOption(DateComparisonInfo.CHANGE);
      DateComparisonPair pair = new DateComparisonPair(comparison);

      return (dc.isStdPeriod() ? pair.initStandard(now) : pair.initCustom()) ? pair : null;
   }

   private boolean initStandard(Date now) {
      StandardPeriods periods = (StandardPeriods) comparison.getPeriods();
      int level = periods.getDateLevel();
      int calendarLevel = DateComparisonInfo.getCalendarLevel(level);

      if(calendarLevel < 0 || periods.getPreCount() < 1) {
         return false;
      }

      Date endDay = periods.isToDayAsEndDay() || periods.getEndDate() == null ?
         now : periods.getEndDate();
      Calendar calendar = DateComparisonInfo.getCalendar();
      calendar.setTime(endDay);

      // fixed once, so every reader of this pair sees the same day
      periods.setToDayAsEndDay(false);
      periods.setEndDate(DateComparisonInfo.resetLowDateLevel(calendar));
      periods.setPreCount(periods.isInclusive() ? 0 : 1);

      int amount = level == XConstants.QUARTER_DATE_GROUP ? -3 : -1;
      calendar.setTime(comparison.getPeriodAnchorDate(periods));
      DateComparisonInfo.setDateToLevelStart(calendar, level);

      if(!periods.isInclusive()) {
         calendar.add(calendarLevel, amount);
      }

      newestStart = calendar.getTime();
      calendar.add(calendarLevel, amount);
      comparedStart = calendar.getTime();

      groupLevel = comparison.alignWeek() ?
         DateComparisonUtil.convertNormalToFullWeekLevel(level) : level;
      weekOfMonth = comparison.getToDateWeekOfMonth();
      newestKey = getStandardKey(newestStart);
      comparedKey = getStandardKey(comparedStart);

      return true;
   }

   private Object getStandardKey(Date start) {
      Calendar calendar = DateComparisonInfo.getCalendar();
      calendar.setTime(start);

      // the first days of a period can be in a week that starts in the period before it
      if(groupLevel != comparison.getPeriodDateLevel()) {
         calendar.add(Calendar.DATE, 14);
      }

      return DateRangeRef.getData(groupLevel, calendar.getTime(), weekOfMonth);
   }

   private boolean initCustom() {
      CustomPeriods custom = (CustomPeriods) comparison.getPeriods();
      List<DatePeriod> periods = new ArrayList<>();

      if(custom.getDatePeriods() != null) {
         custom.getDatePeriods().stream().filter(Objects::nonNull).forEach(periods::add);
      }

      if(periods.size() < 2) {
         return false;
      }

      periods.sort(Comparator.comparing(DatePeriod::getStart).thenComparing(DatePeriod::getEnd));
      periods = new ArrayList<>(periods.subList(periods.size() - 2, periods.size()));
      custom.setDatePeriods(periods);

      comparedStart = periods.get(0).getStart();
      comparedEnd = periods.get(0).getEnd();
      newestStart = periods.get(1).getStart();
      newestEnd = periods.get(1).getEnd();

      List<String> labels = DCNamedGroupInfo.getCustomPeriodLabels(periods);
      comparedKey = labels.get(0);
      newestKey = labels.get(1);
      groupLevel = -1;

      return !Objects.equals(comparedKey, newestKey);
   }

   /**
    * Get a private copy of the comparison that selects these two periods only.
    */
   public DateComparisonInfo getComparison() {
      return comparison;
   }

   public boolean isCustom() {
      return !comparison.isStdPeriod();
   }

   /**
    * Get the first day of the newest period.
    */
   public Date getNewestStart() {
      return newestStart;
   }

   /**
    * Get the first day of the period compared with.
    */
   public Date getComparedStart() {
      return comparedStart;
   }

   /**
    * Get the last day of the newest range, null for standard periods.
    */
   public Date getNewestEnd() {
      return newestEnd;
   }

   /**
    * Get the last day of the range compared with, null for standard periods.
    */
   public Date getComparedEnd() {
      return comparedEnd;
   }

   /**
    * Get the date level that groups dates by period, -1 for custom ranges.
    */
   public int getGroupLevel() {
      return groupLevel;
   }

   /**
    * Get the week of month to force when grouping by full weeks, -1 for none.
    */
   public int getForceWeekOfMonth() {
      return weekOfMonth;
   }

   /**
    * Get the value of the newest period when dates are grouped by {@link #getGroupLevel}, or
    * the name of its range.
    */
   public Object getNewestKey() {
      return newestKey;
   }

   /**
    * Get the group value of the period compared with.
    */
   public Object getComparedKey() {
      return comparedKey;
   }

   /**
    * Check if a group value stands for a period.
    *
    * @param key   {@link #getNewestKey} or {@link #getComparedKey}.
    * @param value the group value of a row.
    */
   public static boolean isPeriod(Object key, Object value) {
      if(key instanceof Date && value instanceof Date) {
         return ((Date) key).getTime() == ((Date) value).getTime();
      }

      return key != null && key.equals(value);
   }

   /**
    * Get a text that is the same for two pairs only if they select the same dates and group
    * them the same way.
    */
   public String getSignature() {
      StringBuilder buffer = new StringBuilder();
      buffer.append(groupLevel).append('/').append(weekOfMonth).append('/')
         .append(getKeyText(newestKey)).append('/').append(getKeyText(comparedKey));
      ConditionList conditions =
         comparison.getDateComparisonConditions(new AttributeRef(null, "date"));

      for(int i = 0; conditions != null && i < conditions.getSize(); i++) {
         HierarchyItem item = conditions.getItem(i);
         buffer.append('|').append(item.getLevel()).append(':');

         if(item instanceof ConditionItem &&
            ((ConditionItem) item).getXCondition() instanceof Condition)
         {
            Condition condition = (Condition) ((ConditionItem) item).getXCondition();

            for(int k = 0; k < condition.getValueCount(); k++) {
               buffer.append(getKeyText(condition.getValue(k))).append(',');
            }
         }
         else {
            buffer.append(item);
         }
      }

      return buffer.toString();
   }

   private static String getKeyText(Object key) {
      return key instanceof Date ? String.valueOf(((Date) key).getTime()) : String.valueOf(key);
   }

   private final DateComparisonInfo comparison;
   private Date newestStart;
   private Date newestEnd;
   private Date comparedStart;
   private Date comparedEnd;
   private int groupLevel;
   private int weekOfMonth = -1;
   private Object newestKey;
   private Object comparedKey;
}
