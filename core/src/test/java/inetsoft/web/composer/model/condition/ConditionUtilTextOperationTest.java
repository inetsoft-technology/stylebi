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
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.AlwaysShownMessageException;
import inetsoft.util.MessageException;
import inetsoft.web.binding.drm.ColumnRefModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82270: starting with, contains and like on a number or date column are refused when
 * a condition dialog is saved (worksheet and viewsheet), because a pushed-down condition
 * rewrites the value to the column type. A condition item already stored on the assembly is
 * carried through untouched.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionUtilTextOperationTest {
   private static ConditionItem item(String col, String type, int op, boolean negated,
                                     String value)
   {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();
      vals.add(value);
      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      cond.setNegated(negated);
      return new ConditionItem(new AttributeRef(col), cond, 0);
   }

   private static ConditionList list(ConditionItem... items) {
      ConditionList list = new ConditionList();

      for(ConditionItem item : items) {
         if(list.getSize() > 0) {
            list.append(new JunctionOperator(JunctionOperator.AND, 0));
         }

         list.append(item);
      }

      return list;
   }

   private static ConditionList list(String type, int op, boolean negated) {
      return list(item("col", type, op, negated, "2"));
   }

   @ParameterizedTest
   @CsvSource({
      "integer, 6, false", "double, 7, false", "long, 13, true", "float, 6, true",
      "decimal, 6, false", "date, 6, false", "timeInstant, 7, false", "time, 13, true"
   })
   void refusesTextOperationOnNumberAndDate(String type, int op, boolean negated) {
      MessageException ex = assertThrows(AlwaysShownMessageException.class,
         () -> ConditionUtil.checkTextOperations(list(type, op, negated), null));
      assertTrue(ex.getMessage().contains("col"), ex.getMessage());
   }

   @ParameterizedTest
   @CsvSource({
      "string, 6", "string, 7", "string, 13", "integer, 1", "integer, 2", "date, 1",
      "double, 3"
   })
   void keepsOtherCombinations(String type, int op) {
      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(list(type, op, false), null));
   }

   @Test
   void ignoresNullAndEmptyLists() {
      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(null, new ConditionList()));
      assertDoesNotThrow(
         () -> ConditionUtil.checkTextOperations(new ConditionList(), new ConditionList()));
      assertEquals(XCondition.STARTING_WITH, 6);
      assertEquals(XCondition.CONTAINS, 7);
      assertEquals(XCondition.LIKE, 13);
      assertEquals("integer", XSchema.INTEGER);
   }

   /** A legacy item is carried through, even when an unrelated item is added next to it. */
   @Test
   void unchangedLegacyItemPasses() {
      ConditionList stored = list(
         item("PRICE", "double", XCondition.STARTING_WITH, false, "1"));
      ConditionList edited = list(
         item("PRICE", "double", XCondition.STARTING_WITH, false, "1"),
         item("NAME", "string", XCondition.EQUAL_TO, false, "a"));

      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(edited, stored));
      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(stored, stored));
   }

   @Test
   void changedLegacyItemIsRefused() {
      ConditionList stored = list(
         item("PRICE", "double", XCondition.STARTING_WITH, false, "1"));

      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         list(item("PRICE", "double", XCondition.STARTING_WITH, false, "2")), stored));
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         list(item("PRICE", "double", XCondition.CONTAINS, false, "1")), stored));
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         list(item("PRICE", "double", XCondition.STARTING_WITH, true, "1")), stored));
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         list(item("COST", "double", XCondition.STARTING_WITH, false, "1")), stored));
   }

   @Test
   void newItemNextToLegacyItemIsRefused() {
      ConditionList stored = list(
         item("PRICE", "double", XCondition.STARTING_WITH, false, "1"));
      ConditionList edited = list(
         item("PRICE", "double", XCondition.STARTING_WITH, false, "1"),
         item("ID", "integer", XCondition.LIKE, false, "2"));

      MessageException ex = assertThrows(
         MessageException.class, () -> ConditionUtil.checkTextOperations(edited, stored));
      assertTrue(ex.getMessage().contains("ID"), ex.getMessage());
   }

   private static ConditionItem storedItem(String col, String type, int op, boolean negated,
                                           Object value)
   {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();
      vals.add(value);
      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      cond.setNegated(negated);
      return new ConditionItem(new AttributeRef(col), cond, 0);
   }

   /**
    * The condition list the dialog builds from the model it sent for an item, through the
    * real model to condition conversion.
    */
   private static ConditionList dialogList(Object... colTypeOpNegValue) throws Exception {
      List<Object> models = new ArrayList<>();

      for(int i = 0; i < colTypeOpNegValue.length; i += 5) {
         if(!models.isEmpty()) {
            JunctionOperatorModel and = new JunctionOperatorModel();
            and.setType(JunctionOperator.AND);
            models.add(and);
         }

         ColumnRef col = new ColumnRef(new AttributeRef(null, (String) colTypeOpNegValue[i]));
         col.setDataType((String) colTypeOpNegValue[i + 1]);
         ConditionModel model = new ConditionModel();
         model.setField(new ColumnRefModel(col));
         model.setOperation((Integer) colTypeOpNegValue[i + 2]);
         model.setNegated((Boolean) colTypeOpNegValue[i + 3]);
         ConditionValueModel value = new ConditionValueModel();
         value.setType(ConditionValueModel.VALUE);
         value.setValue(colTypeOpNegValue[i + 4]);
         model.setValues(new ConditionValueModel[] { value });
         models.add(model);
      }

      return ConditionUtil.fromModelToConditionList(models.toArray(), null, null, null);
   }

   /** The value the dialog model carries for a stored value (fromConditionListToModel). */
   private static Object modelValue(Object stored) {
      return stored instanceof java.util.Date ?
         inetsoft.uql.AbstractCondition.getValueString(stored) : stored;
   }

   /**
    * A legacy item (made by changing the operation of an equal to item in the exported XML
    * and importing it) keeps its value as text. Saving the dialog again sends the model of
    * the stored item, whose value is converted to the column type. That must still count as
    * the stored item, for every type whose converted text differs from the stored text.
    */
   @ParameterizedTest
   @MethodSource("legacyValues")
   void unchangedLegacyItemPassesThroughRealConversion(String type, Object storedValue)
      throws Exception
   {
      ConditionList stored = list(
         storedItem("COL", type, XCondition.STARTING_WITH, false, storedValue));
      ConditionList unchanged = dialogList(
         "COL", type, XCondition.STARTING_WITH, false, modelValue(storedValue));
      ConditionList withUnrelated = dialogList(
         "COL", type, XCondition.STARTING_WITH, false, modelValue(storedValue),
         "ORDER_ID", XSchema.INTEGER, XCondition.GREATER_THAN, false, "0");

      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(unchanged, stored));
      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(withUnrelated, stored));
   }

   static Stream<Arguments> legacyValues() {
      return Stream.of(
         Arguments.of(XSchema.TIME_INSTANT, "{ts '2001-01-01 00:00:00'}"),
         Arguments.of(XSchema.TIME_INSTANT,
                      java.sql.Timestamp.valueOf("2001-01-01 00:00:00")),
         Arguments.of(XSchema.DATE, "{d '2001-01-01'}"),
         Arguments.of(XSchema.DATE, java.sql.Date.valueOf("2001-01-01")),
         Arguments.of(XSchema.TIME, "{t '13:45:30'}"),
         Arguments.of(XSchema.TIME, java.sql.Time.valueOf("13:45:30")),
         Arguments.of(XSchema.DOUBLE, "1"),
         Arguments.of(XSchema.DOUBLE, "1.50"),
         Arguments.of(XSchema.DOUBLE, 1.0D),
         Arguments.of(XSchema.FLOAT, "1"),
         Arguments.of(XSchema.DECIMAL, new java.math.BigDecimal("1.00")),
         Arguments.of(XSchema.DECIMAL, "1"),
         Arguments.of(XSchema.LONG, "2"),
         Arguments.of(XSchema.LONG, 2L),
         Arguments.of(XSchema.INTEGER, "1"),
         Arguments.of(XSchema.INTEGER, 1));
   }

   @ParameterizedTest
   @MethodSource("legacyValues")
   void changedLegacyItemIsRefusedThroughRealConversion(String type, Object storedValue)
      throws Exception
   {
      ConditionList stored = list(
         storedItem("COL", type, XCondition.STARTING_WITH, false, storedValue));
      String other = XSchema.isDateType(type) ?
         (XSchema.TIME.equals(type) ? "{t '01:02:03'}" : "{d '2020-05-05'}") : "7";

      // another value
      ConditionList value = dialogList("COL", type, XCondition.STARTING_WITH, false, other);
      assertThrows(MessageException.class,
                   () -> ConditionUtil.checkTextOperations(value, stored));
      // another operator
      ConditionList op = dialogList(
         "COL", type, XCondition.CONTAINS, false, modelValue(storedValue));
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(op, stored));
      // negated
      ConditionList neg = dialogList(
         "COL", type, XCondition.STARTING_WITH, true, modelValue(storedValue));
      assertThrows(MessageException.class,
                   () -> ConditionUtil.checkTextOperations(neg, stored));
      // another column
      ConditionList column = dialogList(
         "OTHER", type, XCondition.STARTING_WITH, false, modelValue(storedValue));
      assertThrows(MessageException.class,
                   () -> ConditionUtil.checkTextOperations(column, stored));
      // a new item next to the unchanged legacy one
      ConditionList added = dialogList(
         "COL", type, XCondition.STARTING_WITH, false, modelValue(storedValue),
         "NEW_COL", type, XCondition.STARTING_WITH, false, modelValue(storedValue));
      MessageException ex = assertThrows(MessageException.class,
                                         () -> ConditionUtil.checkTextOperations(added, stored));
      assertTrue(ex.getMessage().contains("NEW_COL"), ex.getMessage());
   }

   @Test
   void newItemWithoutStoredListIsRefusedThroughRealConversion() throws Exception {
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         dialogList("COL", XSchema.TIME_INSTANT, XCondition.STARTING_WITH, false,
                    "{ts '2001-01-01 00:00:00'}"), new ConditionList()));
      assertThrows(MessageException.class, () -> ConditionUtil.checkTextOperations(
         dialogList("COL", XSchema.DOUBLE, XCondition.STARTING_WITH, false, "1"), null));
   }

   /** The model of a condition dialog (worksheet or viewsheet) goes through the same check. */
   @Test
   void modelOfNumberColumnIsRefused() throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "PRICE"));
      col.setDataType(XSchema.DOUBLE);
      ConditionModel model = new ConditionModel();
      model.setField(new ColumnRefModel(col));
      model.setOperation(XCondition.STARTING_WITH);
      ConditionValueModel value = new ConditionValueModel();
      value.setType(ConditionValueModel.VALUE);
      value.setValue("1");
      model.setValues(new ConditionValueModel[] { value });

      ConditionList converted = ConditionUtil.fromModelToConditionList(
         new Object[] { model }, null, null, null);

      assertThrows(MessageException.class,
                   () -> ConditionUtil.checkTextOperations(converted, null));
      // saved again unchanged: the stored list is the converted one
      assertDoesNotThrow(() -> ConditionUtil.checkTextOperations(
         ConditionUtil.fromModelToConditionList(new Object[] { model }, null, null, null),
         converted));
   }

   /** Bug #82378: a double or decimal typed value above 2^53 is not rounded to a neighbour. */
   @ParameterizedTest
   @CsvSource({ "double", "decimal" })
   void bigNumberValueKeepsExactValue(String type) throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "BIG"));
      col.setDataType(type);
      ConditionModel model = new ConditionModel();
      model.setField(new ColumnRefModel(col));
      model.setOperation(XCondition.EQUAL_TO);
      ConditionValueModel value = new ConditionValueModel();
      value.setType(ConditionValueModel.VALUE);
      value.setValue("9007199254740995");
      model.setValues(new ConditionValueModel[] { value });

      ConditionList list = ConditionUtil.fromModelToConditionList(
         new Object[] { model }, null, null, null);
      AssetCondition cond = (AssetCondition) list.getConditionItem(0).getXCondition();

      assertEquals(new java.math.BigDecimal("9007199254740995"), cond.getValue(0));
   }
}
