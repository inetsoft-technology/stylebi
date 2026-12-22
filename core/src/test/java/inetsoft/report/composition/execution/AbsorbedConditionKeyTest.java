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

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84130: the data cache key of a query that got conditions from a mirror above it must hold
 * every value of the conditions. The display string of a condition cuts a long value list.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AbsorbedConditionKeyTest {
   @Test
   void keyHoldsEveryValueOfLongValueLists() {
      ConditionList first = oneOf("abc");
      ConditionList second = oneOf("b");

      // the display string collides, this is why it is not the key
      assertEquals(first.toString(), second.toString());
      assertNotEquals(PreAssetQuery.getConditionKey(first), PreAssetQuery.getConditionKey(second));
   }

   @Test
   void keyHoldsOperationNegationAndJunction() {
      ConditionList a = list(XCondition.EQUAL_TO, false, JunctionOperator.AND);
      assertEquals(PreAssetQuery.getConditionKey(a),
                   PreAssetQuery.getConditionKey(list(XCondition.EQUAL_TO, false, JunctionOperator.AND)));
      assertNotEquals(PreAssetQuery.getConditionKey(a),
                      PreAssetQuery.getConditionKey(list(XCondition.EQUAL_TO, true, JunctionOperator.AND)));
      assertNotEquals(PreAssetQuery.getConditionKey(a),
                      PreAssetQuery.getConditionKey(list(XCondition.GREATER_THAN, false, JunctionOperator.AND)));
      assertNotEquals(PreAssetQuery.getConditionKey(a),
                      PreAssetQuery.getConditionKey(list(XCondition.EQUAL_TO, false, JunctionOperator.OR)));
   }

   private static ConditionList oneOf(String last) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.ONE_OF);

      for(int i = 0; i < 12; i++) {
         cond.addValue("filler_value_number_" + i);
      }

      cond.addValue(last);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(column(), cond, 0));
      return list;
   }

   private static ConditionList list(int op, boolean negated, int junction) {
      ConditionList list = new ConditionList();

      for(int i = 0; i < 2; i++) {
         Condition cond = new Condition(XSchema.STRING);
         cond.setOperation(op);
         cond.setNegated(negated);
         cond.addValue("x" + i);
         list.append(new ConditionItem(column(), cond, 0));

         if(i == 0) {
            list.append(new JunctionOperator(junction, 0));
         }
      }

      return list;
   }

   private static ColumnRef column() {
      return new ColumnRef(new AttributeRef(null, "vs"));
   }
}
