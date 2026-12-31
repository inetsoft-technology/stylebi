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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.execution.KpiFilterDates.Kind;
import inetsoft.sree.SreeEnv;
import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The dates that selections leave, read from their conditions.
 */
@SreeHome
@Tag("core")
class KpiFilterDatesTest extends KpiCardFixture {
   @Test
   void noSelection() {
      assertEquals(Kind.NONE, KpiFilterDates.of(List.of(), DATE, columns()).kind());
      assertEquals(Kind.NONE, read((ConditionList) null).kind());
      assertEquals(Kind.NONE, read(new ConditionList()).kind());
   }

   @Test
   void calendars() throws Exception {
      range("2024-06-01 2024-06-30", calendar("m2024-5"));
      range("2024-04-01 2024-06-30", calendar("m2024-3", "m2024-4", "m2024-5"));
      range("2024-01-01 2024-12-31", calendar("y2024"));
      range("2024-06-10 2024-06-11", calendar("d2024-5-10", "d2024-5-11"));
      range("2024-06-09 2024-06-15", calendar("w2024-5-3"));

      // January and March
      KpiFilterDates dates = read(calendar("m2024-0", "m2024-2"));
      assertEquals(Kind.GAPS, dates.kind());
      assertNull(dates.span());
      assertEquals(time("2024-01-01"), dates.start());
      assertEquals(time("2024-04-01"), dates.end());
   }

   @Test
   void comparingCalendar() throws Exception {
      // the two months touch, but they are two periods
      CalendarVSAssembly calendar = calendar("m2024-4", "m2024-5");
      calendar.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      calendar.setPeriod(true);
      KpiFilterDates dates = read(calendar);
      assertEquals(Kind.GAPS, dates.kind());
      assertEquals(time("2024-07-01"), dates.end());

      calendar.setPeriod(false);
      range("2024-05-01 2024-06-30", calendar);

      // the mark counts in the double view only
      CalendarVSAssembly single = calendar("m2024-4", "m2024-5");
      single.setPeriod(true);
      range("2024-05-01 2024-06-30", single);
   }

   @Test
   void severalSelections() throws Exception {
      // the dates that all of them leave
      range("2024-06-01 2024-06-30", calendar("m2024-5"), level(MONTH, "2024-04-01", "2024-05-01",
                                                                "2024-06-01"));
      KpiFilterDates none = read(calendar("m2024-5"), level(MONTH, "2024-05-01"));
      assertEquals(Kind.EMPTY, none.kind());
      assertNull(none.span());
   }

   @Test
   void levelsWithDates() {
      range("2024-06-01 2024-06-30", level(MONTH, "2024-06-01"));
      range("2024-04-01 2024-06-30", level(DateRangeRef.QUARTER_INTERVAL, "2024-04-01"));
      range("2024-01-01 2024-12-31", level(DateRangeRef.YEAR_INTERVAL, "2024-01-01"));
      range("2024-06-09 2024-06-15", level(DateRangeRef.WEEK_INTERVAL, "2024-06-09"));
      // picked one by one
      range("2024-06-25 2024-06-30", level(DAY, "2024-06-27", "2024-06-25", "2024-06-26",
                                           "2024-06-30", "2024-06-29", "2024-06-28"));
      gaps("2024-06-12", "2024-06-16", level(DAY, "2024-06-12", "2024-06-15"));
      gaps("2024-01-01", "2024-04-01", level(MONTH, "2024-01-01", "2024-03-01"));

      KpiFilterDates hours = read(selection(is(levelCol(DateRangeRef.HOUR_INTERVAL),
         Timestamp.valueOf("2024-06-10 08:00:00"), Timestamp.valueOf("2024-06-10 09:00:00"))));
      assertEquals(new DateSpan(LocalDateTime.parse("2024-06-10T08:00"),
                                LocalDateTime.parse("2024-06-10T10:00")), hours.span());
   }

   @Test
   void partsOfDatesNeedTheirYears() throws Exception {
      SelectionVSAssembly june = part(DateRangeRef.MONTH_OF_YEAR_PART, 6);
      KpiFilterDates dates = read(june);
      assertEquals(Kind.GAPS, dates.kind());
      assertNull(dates.end());

      range("2024-06-01 2024-06-30", june, calendar("y2024"));
      range("2024-06-01 2024-06-30", june, level(DateRangeRef.YEAR_INTERVAL, "2024-01-01"));
      range("2024-04-01 2024-06-30", part(DateRangeRef.QUARTER_OF_YEAR_PART, 2), calendar("y2024"));
      range("2024-06-10 2024-06-12", part(DateRangeRef.DAY_OF_MONTH_PART, 10, 11, 12),
            calendar("m2024-5"));
      // 2024-06-10 is a Monday
      range("2024-06-10 2024-06-11", part(DateRangeRef.DAY_OF_WEEK_PART, 2, 3),
            calendar("w2024-5-3"));
      // June in two years
      gaps("2023-06-01", "2024-07-01", june, calendar("y2023", "y2024"));
      assertEquals(Kind.EMPTY, read(june, calendar("m2024-4")).kind());
      // an hour of the day is in every day
      gaps("2024-06-01", "2024-07-01", part(DateRangeRef.HOUR_OF_DAY_PART, 8), calendar("m2024-5"));
   }

   @Test
   void timeStampsPickedInAList() {
      // the product turns each into a condition on its second
      range("2024-06-10 2024-06-11", selection(VSUtil.createSelectionConditionList(DATE,
         List.of(Timestamp.valueOf("2024-06-10 00:00:00"), Timestamp.valueOf("2024-06-11 00:00:00")))));
      range("2024-06-10 2024-06-10", selection(VSUtil.createSelectionConditionList(DATE,
         List.of(Timestamp.valueOf("2024-06-10 00:00:00")))));

      KpiFilterDates dates = read(selection(VSUtil.createSelectionConditionList(DATE,
         List.of(Timestamp.valueOf("2024-06-10 10:00:00")))));
      assertEquals(Kind.GAPS, dates.kind());
      assertEquals(LocalDateTime.parse("2024-06-10T10:00:01"), dates.end());
   }

   @Test
   void dateColumn() {
      ColumnRef date = new ColumnRef(new AttributeRef(null, "Odate"));
      date.setDataType(XSchema.DATE);
      ColumnSelection columns = columns();
      SelectionVSAssembly days = selection(VSUtil.createSelectionConditionList(
         date, List.of(java.sql.Date.valueOf("2024-06-10"), java.sql.Date.valueOf("2024-06-11"))));
      assertEquals(span("2024-06-10 2024-06-11"),
                   KpiFilterDates.of(List.of(days), date, columns).span());

      ConditionList upTo = compare(date, XCondition.GREATER_THAN, true, java.sql.Date.valueOf("2024-06-10"));
      upTo.append(new JunctionOperator(JunctionOperator.AND, 0));
      upTo.append(compare(date, XCondition.LESS_THAN, true, java.sql.Date.valueOf("2024-06-20")).getItem(0));
      assertEquals(span("2024-06-10 2024-06-20"),
                   KpiFilterDates.of(List.of(selection(upTo)), date, columns).span());
   }

   @Test
   void inclusiveEnds() {
      for(String end : new String[] { "2024-06-20 23:59:59", "2024-06-20 23:59:59.999" }) {
         range("2024-06-10 2024-06-20", between(true, "2024-06-10 00:00:00", true, end));
      }

      range("2024-06-10 2024-06-20", between(true, "2024-06-10 00:00:00", false, "2024-06-21 00:00:00"));

      Condition both = new Condition(XSchema.TIME_INSTANT);
      both.setOperation(XCondition.BETWEEN);
      both.addValue(Timestamp.valueOf("2024-06-10 00:00:00"));
      both.addValue(Timestamp.valueOf("2024-06-20 23:59:59"));
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(DATE, both, 0));
      range("2024-06-10 2024-06-20", selection(list));
   }

   @Test
   void openEnds() {
      ConditionList from = compare(DATE, XCondition.GREATER_THAN, true,
                                   Timestamp.valueOf("2024-06-10 00:00:00"));
      KpiFilterDates dates = read(selection(from));
      assertEquals(new KpiFilterDates(Kind.OPEN, null, time("2024-06-10"), null), dates);

      ConditionList to = compare(DATE, XCondition.LESS_THAN, false,
                                 Timestamp.valueOf("2024-06-10 00:00:00"));
      assertEquals(new KpiFilterDates(Kind.OPEN, null, null, time("2024-06-10")), read(selection(to)));

      // an open end of one, closed by another
      range("2024-06-10 2024-06-30", selection(from), level(MONTH, "2024-06-01"));
   }

   @Test
   void rangeOfALevel() {
      ColumnRef month = levelCol(MONTH);
      ConditionList list = compare(month, XCondition.GREATER_THAN, true,
                                   Timestamp.valueOf("2024-04-01 00:00:00"));
      list.append(new JunctionOperator(JunctionOperator.AND, 0));
      list.append(compare(month, XCondition.LESS_THAN, true,
                          Timestamp.valueOf("2024-06-01 00:00:00")).getItem(0));
      range("2024-04-01 2024-06-30", selection(list));

      list = compare(month, XCondition.GREATER_THAN, true, Timestamp.valueOf("2024-04-10 00:00:00"));
      assertEquals(Kind.OPEN, read(selection(list)).kind());
   }

   @Test
   void whatCantBeToldHasGaps() throws Exception {
      // "no date" picked with June
      ConditionList june = level(MONTH, "2024-06-01").getConditionList();
      Condition none = new Condition(XSchema.TIME_INSTANT);
      none.setOperation(XCondition.NULL);
      ConditionList list = VSUtil.mergeConditionList(List.of(june, single(levelCol(MONTH), none)),
                                                     JunctionOperator.OR);
      assertEquals(Kind.GAPS, read(selection(list)).kind());
      // within the other selections
      gaps("2024-06-01", "2024-07-01", selection(list), calendar("m2024-5"));

      Condition not = new Condition(XSchema.TIME_INSTANT);
      not.setOperation(XCondition.EQUAL_TO);
      not.setNegated(true);
      not.addValue(Timestamp.valueOf("2024-06-01 00:00:00"));
      assertEquals(Kind.GAPS, read(selection(single(levelCol(MONTH), not))).kind());

      // and, or at one level
      ConditionList mixed = new ConditionList();
      mixed.append(june.getItem(0));
      mixed.append(new JunctionOperator(JunctionOperator.AND, 0));
      mixed.append(june.getItem(0));
      mixed.append(new JunctionOperator(JunctionOperator.OR, 0));
      mixed.append(june.getItem(0));
      assertEquals(Kind.GAPS, read(selection(mixed)).kind());
   }

   @Test
   void levelsOfTheDateField() {
      ColumnSelection columns = columns();
      columns.addAttribute(new ColumnRef(new DateRangeRef("Month(Ship)",
         new AttributeRef(null, "Ship"), MONTH)));
      ExpressionRef expression = new ExpressionRef(null, "Odate2");
      columns.addAttribute(new ColumnRef(expression));

      assertEquals(DateRangeRef.NONE_INTERVAL, KpiFilterDates.getLevel(col("Odate"), DATE, columns));
      assertEquals(MONTH, KpiFilterDates.getLevel(levelCol(MONTH), DATE, columns));
      // the level of another date, another column, an expression, one that isn't there, none
      assertEquals(-1, KpiFilterDates.getLevel(col("Month(Ship)"), DATE, columns));
      assertEquals(-1, KpiFilterDates.getLevel(col("Region"), DATE, columns));
      assertEquals(-1, KpiFilterDates.getLevel(col("Odate2"), DATE, columns));
      assertEquals(-1, KpiFilterDates.getLevel(col("Mon"), DATE, columns));
      assertEquals(-1, KpiFilterDates.getLevel(null, DATE, columns));

      // a column with an alias, and a level of it
      ColumnRef alias = new ColumnRef(new AttributeRef("t1", "Odate"));
      alias.setAlias("Order day");
      ColumnSelection aliased = new ColumnSelection();
      aliased.addAttribute(alias);
      aliased.addAttribute(level(DateRangeRef.getName("Order day", MONTH), MONTH));
      aliased.addAttribute(new ColumnRef(new AttributeRef("t2", "Odate")));
      assertEquals(DateRangeRef.NONE_INTERVAL,
                   KpiFilterDates.getLevel(col("Order day"), alias, aliased));
      assertEquals(MONTH, KpiFilterDates.getLevel(col("Month(Order day)"), alias, aliased));
      // the column of the same name in another table
      assertEquals(-1, KpiFilterDates.getLevel(col("t2.Odate"), alias, aliased));
   }

   @Test
   void weekStart() {
      assertEquals(DayOfWeek.SUNDAY, KpiFilterDates.getWeekStart());
      SreeEnv.setProperty("week.start", "monday");
      Tool.clearWeekStartCache();

      try {
         assertEquals(DayOfWeek.MONDAY, KpiFilterDates.getWeekStart());
         range("2024-06-10 2024-06-16", level(DateRangeRef.WEEK_INTERVAL, "2024-06-10"));
      }
      finally {
         SreeEnv.remove("week.start");
         Tool.clearWeekStartCache();
      }
   }

   @Test
   void dayWithoutMidnight() {
      TimeZone zone = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Beirut"));

      try {
         LocalDateTime day = time("2024-03-31");
         Date value = KpiFilterDates.toValue(day, XSchema.TIME_INSTANT);
         assertEquals(day, KpiFilterDates.toLocal(value));
         assertEquals(day, KpiFilterDates.toLocal(KpiFilterDates.toValue(day, XSchema.DATE)));
      }
      finally {
         TimeZone.setDefault(zone);
      }
   }

   @Test
   void aDateKeepsTheDayOfATime() {
      LocalDateTime time = LocalDateTime.parse("2024-06-10T09:30");
      assertEquals(java.sql.Date.valueOf("2024-06-11"), KpiFilterDates.toValue(time, XSchema.DATE));
      assertEquals(Timestamp.valueOf("2024-06-10 09:30:00"),
                   KpiFilterDates.toValue(time, XSchema.TIME_INSTANT));
      assertEquals(java.sql.Date.valueOf("2024-06-10"),
                   KpiFilterDates.toValue(time("2024-06-10"), XSchema.DATE));
   }

   // ------------------------------------------------------------------

   private static void range(String days, SelectionVSAssembly... selections) {
      KpiFilterDates dates = read(selections);
      assertEquals(Kind.RANGE, dates.kind(), dates.toString());
      assertEquals(span(days), dates.span());
      assertEquals(dates.span().start(), dates.start());
      assertEquals(dates.span().end(), dates.end());
   }

   private static void gaps(String start, String end, SelectionVSAssembly... selections) {
      assertEquals(new KpiFilterDates(Kind.GAPS, null, time(start), time(end)), read(selections));
   }

   private static KpiFilterDates read(SelectionVSAssembly... selections) {
      return KpiFilterDates.of(List.of(selections), DATE, columns());
   }

   private static KpiFilterDates read(ConditionList list) {
      return read(selection(list));
   }

   private static SelectionVSAssembly selection(ConditionList list) {
      SelectionVSAssembly selection = mock(SelectionVSAssembly.class);
      when(selection.getConditionList()).thenReturn(list);
      return selection;
   }

   private static SelectionVSAssembly level(int option, String... days) {
      return selection(is(levelCol(option), Arrays.stream(days)
         .map(day -> (Object) Timestamp.valueOf(day + " 00:00:00")).toArray()));
   }

   private static SelectionVSAssembly part(int option, Object... values) {
      return selection(is(levelCol(option), values));
   }

   private static SelectionVSAssembly between(boolean from, String start, boolean to, String end) {
      ConditionList list = compare(DATE, XCondition.GREATER_THAN, from, Timestamp.valueOf(start));
      list.append(new JunctionOperator(JunctionOperator.AND, 0));
      list.append(compare(DATE, XCondition.LESS_THAN, to, Timestamp.valueOf(end)).getItem(0));
      return selection(list);
   }

   private static ConditionList compare(ColumnRef ref, int operation, boolean equal, Object value) {
      Condition condition = new Condition(ref.getDataType());
      condition.setOperation(operation);
      condition.setEqual(equal);
      condition.addValue(value);
      return single(ref, condition);
   }

   private static ConditionList single(DataRef ref, Condition condition) {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, condition, 0));
      return list;
   }

   private CalendarVSAssembly calendar(String... dates) throws Exception {
      if(vs == null) {
         sheet();
      }

      return calendar("Cal" + vs.getAssemblies().length, "orders", col("Odate"), dates);
   }

   private static ColumnSelection columns() {
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(DATE);
      columns.addAttribute(col("Region"));

      for(int option : LEVELS) {
         columns.addAttribute(level(DateRangeRef.getName("Odate", option), option));
      }

      return columns;
   }

   private static LocalDateTime time(String day) {
      return LocalDate.parse(day).atStartOfDay();
   }

   private static DateSpan span(String days) {
      return DateSpan.ofDays(LocalDate.parse(days.split(" ")[0]), LocalDate.parse(days.split(" ")[1]));
   }

   private static final ColumnRef DATE = col("Odate");
   private static final int MONTH = DateRangeRef.MONTH_INTERVAL;
   private static final int DAY = DateRangeRef.DAY_INTERVAL;
   private static final int[] LEVELS = {
      DateRangeRef.YEAR_INTERVAL, DateRangeRef.QUARTER_INTERVAL, MONTH, DateRangeRef.WEEK_INTERVAL,
      DAY, DateRangeRef.HOUR_INTERVAL, DateRangeRef.QUARTER_OF_YEAR_PART,
      DateRangeRef.MONTH_OF_YEAR_PART, DateRangeRef.DAY_OF_MONTH_PART, DateRangeRef.DAY_OF_WEEK_PART,
      DateRangeRef.HOUR_OF_DAY_PART };
}
