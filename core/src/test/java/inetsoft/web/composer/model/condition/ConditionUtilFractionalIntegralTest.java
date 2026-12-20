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
package inetsoft.web.composer.model.condition;

import inetsoft.test.*;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84665 (regression of #79204): a fractional condition value on an integral column
 * (QUANTITY &gt;= 4.5 on an integer column) was truncated to 4 when the condition model was
 * converted to a condition, so the condition matched the QUANTITY = 4 rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionUtilFractionalIntegralTest {
   private static final DataRefModelFactoryService FACTORY = Mockito.mock(
      DataRefModelFactoryService.class,
      inv -> new ColumnRefModel(new ColumnRef((DataRef) inv.getArgument(0))));

   private static ConditionList list(String type, int op, boolean equal, Object... values) {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();

      for(Object value : values) {
         vals.add(value);
      }

      cond.setValues(vals);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setType(type);
      ColumnRef col = new ColumnRef(new AttributeRef(null, "QUANTITY"));
      col.setDataType(type);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(col, cond, 0));
      return list;
   }

   private static Object roundTrip(ConditionList list) throws Exception {
      Object[] models = ConditionUtil.fromConditionListToModel(list, FACTORY);
      ConditionList back = ConditionUtil.fromModelToConditionList(models, null, null, null);
      return ((AssetCondition) back.getConditionItem(0).getXCondition()).getValues().get(0);
   }

   @ParameterizedTest
   @ValueSource(strings = { XSchema.INTEGER, XSchema.LONG, XSchema.SHORT, XSchema.BYTE })
   void fractionalTextIsKeptOnIntegralColumn(String type) throws Exception {
      Object value = roundTrip(list(type, XCondition.GREATER_THAN, true, "4.5"));

      assertEquals(4.5, ((Number) value).doubleValue(), "the fractional value must not be truncated");
   }

   @Test
   void fractionalNumberIsKeptOnIntegerColumn() throws Exception {
      Object value = roundTrip(list(XSchema.INTEGER, XCondition.LESS_THAN, false, 4.5));

      assertEquals(4.5, ((Number) value).doubleValue());
   }

   @Test
   void conditionOnFractionalValueComparesAgainstTheFraction() throws Exception {
      Object value = roundTrip(list(XSchema.INTEGER, XCondition.GREATER_THAN, true, "4.5"));
      Condition cond = new Condition(XSchema.INTEGER);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.setEqual(true);
      cond.addValue(value);

      assertFalse(cond.evaluate(4), "4 >= 4.5 is false");
      assertTrue(cond.evaluate(5), "5 >= 4.5 is true");
   }

   @Test
   void wholeValuesStillBecomeIntegral() throws Exception {
      assertEquals(5, roundTrip(list(XSchema.INTEGER, XCondition.GREATER_THAN, true, "5")));
      assertEquals(5, roundTrip(list(XSchema.INTEGER, XCondition.GREATER_THAN, true, "5.0")));
   }

   @Test
   void fractionalValueOnDoubleColumnIsUnchanged() throws Exception {
      assertEquals(4.5, roundTrip(list(XSchema.DOUBLE, XCondition.GREATER_THAN, true, "4.5")));
   }

   @Test
   void fractionalIntegralValueHelper() {
      assertEquals(4.5, Condition.getFractionalIntegralValue(XSchema.INTEGER, "4.5"));
      assertEquals(-2.25, Condition.getFractionalIntegralValue(XSchema.LONG, -2.25));
      assertEquals(0.5, Condition.getFractionalIntegralValue(XSchema.SHORT, 0.5f));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, "5"));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, "5.0"));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, 5.0));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, Double.NaN));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, "abc"));
      assertNull(Condition.getFractionalIntegralValue(XSchema.DOUBLE, "4.5"));
      assertNull(Condition.getFractionalIntegralValue(XSchema.INTEGER, null));
   }
}
