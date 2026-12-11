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
package inetsoft.uql;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A condition evaluated in memory on a column whose values have another Java type than the
 * condition values: a BIGINT column read as Long, a DECIMAL as BigDecimal, a DATE as
 * java.sql.Date or Timestamp, depending on the database. The values are compared by value,
 * as SQL does; a date-typed condition compares by day (the rule chosen in Bug #82476).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionMixedTypesTest {
   private static final Object[] TWO = { 2, 2L, 2.0d, new BigDecimal("2"), new BigDecimal("2.00") };

   @Test
   void equalToMatchesTheSameNumberOfEveryType() {
      for(String type : new String[] { XSchema.DOUBLE, XSchema.INTEGER, XSchema.LONG }) {
         for(Object value : new Object[] { 2.0d, 2L, new BigDecimal("2.0") }) {
            Condition cond = condition(type, XCondition.EQUAL_TO, value);

            for(Object row : TWO) {
               assertTrue(cond.evaluate(row), describe(cond, row));
            }

            assertFalse(cond.evaluate(new BigDecimal("2.5")), describe(cond, "2.5"));
            assertFalse(cond.evaluate(3L), describe(cond, 3L));
         }
      }
   }

   @Test
   void oneOfMatchesByValueWhateverTheTypes() {
      Condition cond =
         condition(XSchema.DOUBLE, XCondition.ONE_OF, 1.0d, new BigDecimal("2.50"), 10L);

      for(Object row : new Object[] { 1L, 1, new BigDecimal("1.000"), 2.5d, new BigDecimal("2.5"),
                                      10, 10.0d })
      {
         assertTrue(cond.evaluate(row), describe(cond, row));
      }

      for(Object row : new Object[] { 2L, 2.0d, new BigDecimal("2.51"), 0, 100L }) {
         assertFalse(cond.evaluate(row), describe(cond, row));
      }
   }

   @Test
   void rangeOperatorsCompareLongWithAFractionByValue() {
      // unlike DataComparer.NumberComparer (Bug #82263), the condition comparer keeps the fraction
      Condition less = condition(XSchema.DOUBLE, XCondition.LESS_THAN, 2.5d);
      Condition greater = condition(XSchema.DOUBLE, XCondition.GREATER_THAN, 2.5d);
      Condition between = condition(XSchema.DOUBLE, XCondition.BETWEEN, new BigDecimal("1.5"),
                                    new BigDecimal("2.5"));

      for(Object row : TWO) {
         assertTrue(less.evaluate(row), describe(less, row));
         assertFalse(greater.evaluate(row), describe(greater, row));
         assertTrue(between.evaluate(row), describe(between, row));
      }

      assertFalse(less.evaluate(3L), describe(less, 3L));
      assertTrue(greater.evaluate(3L), describe(greater, 3L));
      assertFalse(between.evaluate(-2L), describe(between, -2L));
   }

   @Test
   void dateConditionComparesTimestampsAndDatesByDay() {
      Condition cond = condition(XSchema.DATE, XCondition.EQUAL_TO,
                                 java.sql.Date.valueOf("2020-01-01"));

      for(Object row : new Object[] {
         Timestamp.valueOf("2020-01-01 00:00:00"), Timestamp.valueOf("2020-01-01 13:45:30"),
         new Date(Timestamp.valueOf("2020-01-01 23:59:59").getTime()),
         java.sql.Date.valueOf("2020-01-01") })
      {
         assertTrue(cond.evaluate(row), describe(cond, row));
      }

      assertFalse(cond.evaluate(Timestamp.valueOf("2020-01-02 00:00:00")), "next day");
      assertFalse(cond.evaluate(java.sql.Date.valueOf("2019-12-31")), "day before");
   }

   @Test
   void timestampConditionComparesTheInstant() {
      Condition cond = condition(XSchema.TIME_INSTANT, XCondition.EQUAL_TO,
                                 Timestamp.valueOf("2020-01-01 00:00:00"));

      for(Object row : new Object[] {
         java.sql.Date.valueOf("2020-01-01"), Timestamp.valueOf("2020-01-01 00:00:00"),
         new Date(Timestamp.valueOf("2020-01-01 00:00:00").getTime()) })
      {
         assertTrue(cond.evaluate(row), describe(cond, row));
      }

      assertFalse(cond.evaluate(Timestamp.valueOf("2020-01-01 00:00:00.001")), "1 ms later");
      assertFalse(cond.evaluate(Timestamp.valueOf("2020-01-01 13:45:30")), "afternoon");
   }

   // ----------------------------------------------------------------------------------------
   // helpers

   private static Condition condition(String type, int op, Object... values) {
      Condition cond = new Condition(type);
      cond.setOperation(op);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static String describe(Condition cond, Object row) {
      return cond.getType() + " op " + cond.getOperation() + " " + cond.getValues() + " on " +
         (row == null ? "null" : row.getClass().getSimpleName() + " " + row);
   }
}
