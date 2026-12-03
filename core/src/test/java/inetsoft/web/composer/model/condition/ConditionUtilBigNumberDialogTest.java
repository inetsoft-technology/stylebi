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
package inetsoft.web.composer.model.condition;

import inetsoft.test.*;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.MessageException;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82378: a reopened whole number above 2^53 reached the condition dialog as a JSON number,
 * which the browser rounds to a neighbour; pressing OK then stored the neighbour. The dialog
 * model carries it as its decimal text, and the text comes back exact.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionUtilBigNumberDialogTest {
   private static final DataRefModelFactoryService FACTORY = Mockito.mock(
      DataRefModelFactoryService.class,
      inv -> new ColumnRefModel(new ColumnRef((DataRef) inv.getArgument(0))));

   private static ConditionList list(String type, int op, Object... values) {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();

      for(Object value : values) {
         vals.add(value);
      }

      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      ColumnRef col = new ColumnRef(new AttributeRef(null, "COL"));
      col.setDataType(type);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(col, cond, 0));
      return list;
   }

   private static ConditionValueModel[] model(ConditionList list) {
      Object[] models = ConditionUtil.fromConditionListToModel(list, FACTORY);
      return ((ConditionModel) models[0]).getValues();
   }

   private static ConditionList back(ConditionList list) throws Exception {
      Object[] models = ConditionUtil.fromConditionListToModel(list, FACTORY);
      return ConditionUtil.fromModelToConditionList(models, null, null, null);
   }

   @ParameterizedTest
   @CsvSource({
      "decimal,9007199254740995", "decimal,-9007199254740995",
      "double,9007199254740995", "long,9007199254740995", "long,-9007199254740995",
      "long,1152921504606846977"
   })
   void bigScalarReachesTheDialogAsText(String type, String text) throws Exception {
      Object stored = XSchema.LONG.equals(type) ? (Object) Long.valueOf(text) :
         new BigDecimal(text);
      ConditionList list = list(type, XCondition.EQUAL_TO, stored);

      assertEquals(text, model(list)[0].getValue());

      Object value = ((AssetCondition) back(list).getConditionItem(0).getXCondition())
         .getValues().get(0);
      assertEquals(0, new BigDecimal(text).compareTo(new BigDecimal(value.toString())),
                   "round trip gave " + value);
   }

   @Test
   void bigDecimalOneOfItemsReachTheDialogAsText() {
      ConditionList list = list(XSchema.DECIMAL, XCondition.ONE_OF, (Object)
         new Object[] { new BigDecimal("9007199254740995"), new BigDecimal("12"),
                        new BigDecimal("-9007199254740997") });

      Object[] items = (Object[]) model(list)[0].getValue();

      assertArrayEquals(new Object[] { "9007199254740995", new BigDecimal("12"),
                                       "-9007199254740997" }, items);
   }

   @ParameterizedTest
   @CsvSource({ "long", "double" })
   void bigOneOfItemsOfLongAndDoubleAreText(String type) {
      String a = "9007199254740995";
      String b = "9007199254740997";
      Object[] raw = XSchema.LONG.equals(type) ?
         new Object[] { Long.valueOf(a), Long.valueOf(b) } :
         new Object[] { new BigDecimal(a), new BigDecimal(b) };

      Object[] items = (Object[]) model(list(type, XCondition.ONE_OF, (Object) raw))[0]
         .getValue();

      assertArrayEquals(new Object[] { a, b }, items);
   }

   @Test
   void smallAndSafeValuesStayNumbers() {
      assertEquals(new BigDecimal("12"),
                   model(list(XSchema.DECIMAL, XCondition.EQUAL_TO, new BigDecimal("12")))[0]
                      .getValue());
      assertEquals(5L, model(list(XSchema.LONG, XCondition.EQUAL_TO, 5L))[0].getValue());
      assertEquals(9007199254740991L,
                   model(list(XSchema.LONG, XCondition.EQUAL_TO, 9007199254740991L))[0]
                      .getValue());
      assertEquals(1.5, model(list(XSchema.DOUBLE, XCondition.EQUAL_TO, 1.5))[0].getValue());
      assertEquals("1.10", model(list(XSchema.DECIMAL, XCondition.EQUAL_TO, "1.10"))[0]
         .getValue());
      assertEquals(new BigDecimal("123456789.123456789"),
                   model(list(XSchema.DECIMAL, XCondition.EQUAL_TO,
                              new BigDecimal("123456789.123456789")))[0].getValue());
   }

   @ParameterizedTest
   @CsvSource({ "double", "decimal" })
   void sameItemCheckComparesBigNumbersExactly(String type) throws Exception {
      ConditionList stored = list(type, XCondition.STARTING_WITH, "9007199254740995");
      ConditionList same = dialog(type, "9007199254740995");
      ConditionList neighbour = dialog(type, "9007199254740996");

      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(same, stored));
      assertThrows(MessageException.class,
                   () -> ConditionUtil.checkTextOperations(neighbour, stored));
   }

   private static ConditionList dialog(String type, String value) throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "COL"));
      col.setDataType(type);
      ConditionModel model = new ConditionModel();
      model.setField(new ColumnRefModel(col));
      model.setOperation(XCondition.STARTING_WITH);
      ConditionValueModel v = new ConditionValueModel();
      v.setType(ConditionValueModel.VALUE);
      v.setValue(value);
      model.setValues(new ConditionValueModel[] { v });
      return ConditionUtil.fromModelToConditionList(new Object[] { model }, null, null, null);
   }
}
