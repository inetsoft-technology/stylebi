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

import inetsoft.report.filter.ConditionGroup;
import inetsoft.test.*;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83277: a custom period is picked as whole days, so its condition must keep every
 * moment of the end day, as the standard periods do. The fix varies with the condition
 * value only (the BETWEEN end moves to 23:59:59.999), so it applies the same to the in-memory
 * evaluation and to the pushed-down SQL, and to DATE and TIMESTAMP columns alike.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonCustomPeriodEndDayTest {
   @Test
   void endDayKeepsTimeOfDayOnTimestampColumn() {
      ConditionGroup group = group(XSchema.TIME_INSTANT,
         new String[] { "2019-12-31", "2019-12-31" }, new String[] { "2020-02-29", "2020-03-01" });

      assertTrue(group.evaluate(row("2019-12-31T23:59:59")));
      assertTrue(group.evaluate(row("2020-02-29T00:00:00")));
      assertTrue(group.evaluate(row("2020-02-29T13:45:30")));
      assertTrue(group.evaluate(row("2020-02-29T23:59:59.997")));
      assertTrue(group.evaluate(row("2020-03-01T00:00:00")));
      assertTrue(group.evaluate(row("2020-03-01T00:00:00.500")));
      assertTrue(group.evaluate(row("2020-03-01T13:45:30")));
      assertTrue(group.evaluate(row("2020-03-01T23:59:59.999")));
   }

   @Test
   void outsideThePeriodsIsStillExcluded() {
      ConditionGroup group = group(XSchema.TIME_INSTANT,
         new String[] { "2019-12-31", "2019-12-31" }, new String[] { "2020-02-29", "2020-03-01" });

      assertFalse(group.evaluate(row("2019-12-30T23:59:59.999")));
      assertFalse(group.evaluate(row("2020-01-01T00:00:00")));
      assertFalse(group.evaluate(row("2020-02-28T23:59:59")));
      assertFalse(group.evaluate(row("2020-03-02T00:00:00")));
   }

   @Test
   void dateColumnKeepsStartAndEndDay() {
      ConditionGroup group = group(XSchema.DATE, new String[] { "2020-02-29", "2020-03-01" });

      assertFalse(group.evaluate(row("2020-02-28T00:00:00")));
      assertTrue(group.evaluate(row("2020-02-29T00:00:00")));
      assertTrue(group.evaluate(row("2020-03-01T00:00:00")));
      assertFalse(group.evaluate(row("2020-03-02T00:00:00")));
   }

   @Test
   void invertedPeriodIsStillSkipped() {
      DateComparisonInfo dc = custom(new String[] { "2020-03-01", "2020-02-29" });
      ConditionList conditions = dc.getDateComparisonConditions(ref(XSchema.TIME_INSTANT));

      assertTrue(conditions == null || conditions.getSize() == 0);
   }

   @Test
   void periodNamedGroupAlsoIncludesTheWholeEndDay() {
      CustomPeriods periods = (CustomPeriods) custom(
         new String[] { "2019-12-31", "2019-12-31" },
         new String[] { "2020-02-29", "2020-03-01" }).getPeriods();
      inetsoft.uql.asset.DCNamedGroupInfo info =
         DateComparisonUtil.createCustomRangeNameGroup(periods);
      Calendar cal = Calendar.getInstance();

      for(String name : info.getGroups(false)) {
         List<?> values = info.getGroupValue(name);
         Date start = (Date) values.get(0);
         Date end = (Date) values.get(1);
         cal.setTime(end);
         assertEquals(23, cal.get(Calendar.HOUR_OF_DAY), name);
         assertEquals(999, cal.get(Calendar.MILLISECOND), name);
         cal.setTime(start);
         assertEquals(0, cal.get(Calendar.HOUR_OF_DAY), name);
      }
   }

   private static ConditionGroup group(String type, String[]... ranges) {
      ConditionList conditions = custom(ranges).getDateComparisonConditions(ref(type));
      assertNotNull(conditions);
      return new ConditionGroup(conditions);
   }

   private static ColumnRef ref(String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "TS"));
      ref.setDataType(type);
      return ref;
   }

   private static Object[] row(String dateTime) {
      LocalDateTime time = LocalDateTime.parse(dateTime);
      return new Object[] { Timestamp.valueOf(time) };
   }

   private static DateComparisonInfo custom(String[]... ranges) {
      DateComparisonInfo dc = new DateComparisonInfo();
      List<DatePeriod> list = new ArrayList<>();

      for(String[] range : ranges) {
         list.add(new DatePeriod(toDate(LocalDate.parse(range[0])),
                                 toDate(LocalDate.parse(range[1]))));
      }

      CustomPeriods periods = new CustomPeriods();
      periods.setDatePeriods(list);
      dc.setDateComparisonPeriods(periods);

      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setLevel(DateComparisonInfo.ALL);
      interval.setGranularity(DateComparisonInfo.ALL);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(DateComparisonInfo.VALUE);

      return dc;
   }

   private static Date toDate(LocalDate day) {
      return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
   }
}
