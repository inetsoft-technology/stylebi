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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83898: a Double condition value (the item 0.1 of a REAL column typed Double) never
 * equalled a Float cell (0.1f read from PostgreSQL REAL in memory), as the cell widens to
 * 0.10000000149011612. A Double that is the text of a Float is read as that Float; any other
 * Double, and any Double cell, compares as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionDoubleValueFloatCellTest {
   @Test
   void equalToMatchesFloatCell() {
      assertTrue(cond(XCondition.EQUAL_TO, 0.1).evaluate(0.1f));
      assertTrue(cond(XCondition.EQUAL_TO, -0.1).evaluate(-0.1f));
      assertTrue(cond(XCondition.EQUAL_TO, 2.718).evaluate(2.718f));
      assertTrue(cond(XCondition.EQUAL_TO, 0.5).evaluate(0.5f));
      assertTrue(cond(XCondition.EQUAL_TO, 2147483648d).evaluate(2147483648f));
      assertFalse(cond(XCondition.EQUAL_TO, 0.2).evaluate(0.1f));
   }

   @Test
   void oneOfMatchesFloatCellInBothOrdersWithMixedCells() {
      Condition c = cond(XCondition.ONE_OF, 0.1, 2.718);
      Object[] cells = { 0.1f, 0.1d, 2.718f, 0.1f, 0.5d };
      boolean[] expected = { true, true, true, true, false };

      for(int i = 0; i < cells.length; i++) {
         assertEquals(expected[i], c.evaluate(cells[i]), "forward " + i);
      }

      for(int i = cells.length - 1; i >= 0; i--) {
         assertEquals(expected[i], c.evaluate(cells[i]), "backward " + i);
      }

      // a Double cell that is the Float's widening is not 0.1, as before
      assertFalse(c.evaluate((double) 0.1f));
   }

   @Test
   void doublesThatAreNotFloatTextKeepTheirResult() {
      assertFalse(cond(XCondition.EQUAL_TO, 0.30000001).evaluate(0.3f));
      assertTrue(cond(XCondition.EQUAL_TO, (double) 0.3f).evaluate(0.3f));
      assertFalse(cond(XCondition.EQUAL_TO, 123456789d).evaluate(123456792f));
      assertFalse(cond(XCondition.EQUAL_TO, 16777217d).evaluate(16777216f));
   }

   @Test
   void doubleCellsAreUnchanged() {
      assertTrue(cond(XCondition.EQUAL_TO, 0.1).evaluate(0.1d));
      assertFalse(cond(XCondition.EQUAL_TO, 0.1).evaluate((double) 0.1f));
      assertTrue(cond(XCondition.ONE_OF, 0.1).evaluate(0.1d));
   }

   @Test
   void rangeFollowsFloatSemantics() {
      // 0.1f is 0.1 as a float, so it is not greater than 0.1 and is at most 0.1
      assertFalse(cond(XCondition.GREATER_THAN, 0.1).evaluate(0.1f));
      assertTrue(cond(XCondition.LESS_THAN, 0.1).evaluate(0.05f) );
      assertTrue(cond(XCondition.GREATER_THAN, 0.1).evaluate(0.2f));

      Condition le = cond(XCondition.LESS_THAN, 0.1);
      le.setEqual(true);
      assertTrue(le.evaluate(0.1f));

      assertTrue(cond(XCondition.BETWEEN, 0.1, 0.1).evaluate(0.1f));
      assertFalse(cond(XCondition.BETWEEN, 0.1, 0.1).evaluate(0.2f));
   }

   @Test
   void changingConditionValuesNarrowsEachOnce() {
      Condition c = cond(XCondition.EQUAL_TO, 0.1);
      assertTrue(c.evaluate(0.1f));
      c.removeAllValues();
      c.addValue(0.30000001);
      assertFalse(c.evaluate(0.3f));
      c.removeAllValues();
      c.addValue(0.5);
      assertTrue(c.evaluate(0.5f));
   }

   @Test
   void multiValueOperatorsNarrowEveryValue() {
      Condition oneOf = cond(XCondition.ONE_OF, 0.1, 2.718, 0.30000001);
      Object[] cells = { 0.1f, 2.718f, 0.3f, 0.5f, 0.1f, 2.718f };
      boolean[] expected = { true, true, false, false, true, true };

      for(int round = 0; round < 3; round++) {
         for(int i = 0; i < cells.length; i++) {
            assertEquals(expected[i], oneOf.evaluate(cells[i]), "one of " + round + "/" + i);
         }
      }

      Condition between = cond(XCondition.BETWEEN, 0.1, 2.718);

      for(int round = 0; round < 3; round++) {
         assertTrue(between.evaluate(0.1f));
         assertTrue(between.evaluate(2.718f));
         assertTrue(between.evaluate(1.5f));
         assertFalse(between.evaluate(0.05f));
         assertFalse(between.evaluate(2.8f));
      }

      assertTrue(between.clone().evaluate(0.1f));
   }

   @Test
   void nullCellDoesNotMatch() {
      assertFalse(cond(XCondition.EQUAL_TO, 0.1).evaluate((Object) null));
      assertFalse(cond(XCondition.ONE_OF, 0.1).evaluate((Object) null));
   }

   private static Condition cond(int op, double... values) {
      Condition c = new Condition(XSchema.DOUBLE);
      c.setOperation(op);

      for(double v : values) {
         c.addValue(Double.valueOf(v));
      }

      return c;
   }
}
