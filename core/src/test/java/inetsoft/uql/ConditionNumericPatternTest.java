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

import inetsoft.report.filter.ConditionGroup;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82491: a like, starting with or contains value that is not a number (e.g. 2%) on a
 * numeric column was turned into 0 by {@link Condition#getValue(int)}, so sql and the mv
 * filtered on LIKE 0 and a save wrote "0" in place of the pattern. Such a value is now kept
 * as is and matches no row (the negated condition matches the non-null values).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionNumericPatternTest {
   private static final Object[] INTS = { 0, 2, 20, 25, 21, 11, 12, 102 };
   private static final Object[] LONGS = { 0L, 2L, 20L, 25L, 21L, 11L, 12L, 102L };
   private static final Object[] DOUBLES = { 0d, 0.0d, 12d, 12.5d, 120d, 129.5d, 2d, 21d };

   @ParameterizedTest
   @CsvSource({
      "integer, 2%", "integer, _1", "integer, 12%", "long, 2%", "long, _1",
      "double, 12%", "double, 2%", "float, 1_", "short, 2%", "byte, 2%", "integer, abc"
   })
   void getValueKeepsTheNonNumericPattern(String type, String value) {
      for(int op : new int[] { XCondition.LIKE, XCondition.STARTING_WITH,
                               XCondition.CONTAINS })
      {
         Condition cond = condition(type, op, value);
         assertEquals(value, cond.getValue(0), type + " op " + op);
      }
   }

   @Test
   void getValueStillConvertsANumber() {
      assertEquals(2, condition(XSchema.INTEGER, XCondition.LIKE, "2").getValue(0));
      // as before, a number is converted with the column type
      assertEquals(2, condition(XSchema.INTEGER, XCondition.LIKE, "2.0").getValue(0));
      assertEquals(2L, condition(XSchema.LONG, XCondition.CONTAINS, "2").getValue(0));
      assertEquals(12.5d, condition(XSchema.DOUBLE, XCondition.STARTING_WITH, "12.5")
         .getValue(0));
   }

   @Test
   void otherOperatorsAndTypesUnchanged() {
      // only like, starting with and contains keep the value: equal to still falls back to 0
      assertEquals(0, condition(XSchema.INTEGER, XCondition.EQUAL_TO, "2%").getValue(0));
      assertEquals("2%", condition(XSchema.STRING, XCondition.LIKE, "2%").getValue(0));
   }

   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "long, 2%", "double, 12%" })
   void inMemoryNonNumericPatternMatchesNoRow(String type, String value) throws Exception {
      Object[] data = data(type);

      for(int op : new int[] { XCondition.LIKE, XCondition.STARTING_WITH,
                               XCondition.CONTAINS })
      {
         AssetCondition cond = condition(type, op, value);
         assertEquals(List.of(), matches(cond, data), type + " op " + op);

         // a save keeps the pattern, so the reloaded condition matches no row either (the
         // value was saved as 0, which then matched the 0 row of an integer column)
         AssetCondition loaded = roundTrip(cond);
         assertEquals(value, loaded.getValues().get(0));
         assertEquals(value, loaded.getValue(0));
         assertEquals(List.of(), matches(loaded, data), type + " op " + op + " reloaded");
      }
   }

   @Test
   void negatedNonNumericPatternMatchesTheNonNullValues() {
      AssetCondition cond = condition(XSchema.INTEGER, XCondition.LIKE, "2%");
      cond.setNegated(true);

      assertEquals(Arrays.asList(INTS), matches(cond, INTS));
      // null never matches, as in sql
      assertFalse(cond.evaluate(null));
   }

   @Test
   void saveWritesThePattern() throws Exception {
      AssetCondition cond = condition(XSchema.DOUBLE, XCondition.LIKE, "12%");
      String xml = toXML(cond);
      AssetCondition loaded = roundTrip(cond);

      assertEquals("12%", loaded.getValue(0), xml);
   }

   @Test
   void numericPatternStillMatchesTheValue() {
      assertEquals(List.of(2), matches(condition(XSchema.INTEGER, XCondition.LIKE, "2"), INTS));
      assertEquals(List.of(2, 20, 25, 21),
                   matches(condition(XSchema.INTEGER, XCondition.STARTING_WITH, "2"), INTS));
   }

   /**
    * Feedback round 2: the condition dialog OK converted 2% to 0 (12% to 0.12, _1 to null)
    * before the value was stored, so the condition matched the 0 row.
    */
   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "long, 2%", "long, _1",
                "double, 12%", "double, _1" })
   void dialogKeepsTheNonNumericPattern(String type, String value) throws Exception {
      for(int op : PATTERN_OPS) {
         AssetCondition cond = NumericPatternChannels.dialog(type, op, value);

         assertEquals(value, cond.getValues().get(0), type + " op " + op);
         assertEquals(List.of(), matches(cond, data(type)), type + " op " + op);
         assertEquals(value, roundTrip(cond).getValue(0), type + " op " + op + " saved");

         AssetCondition negated = NumericPatternChannels.dialog(type, op, value);
         negated.setNegated(true);
         assertEquals(Arrays.asList(data(type)), matches(negated, data(type)));
      }
   }

   @Test
   void dialogStillConvertsNumbersAndOtherOperators() throws Exception {
      // a number given to like is stored as a number, as before
      assertEquals(2, NumericPatternChannels.dialog(XSchema.INTEGER, XCondition.LIKE, "2")
         .getValues().get(0));
      assertEquals(List.of(2), matches(
         NumericPatternChannels.dialog(XSchema.INTEGER, XCondition.LIKE, "2"), INTS));
      assertEquals(12.5d, NumericPatternChannels.dialog(XSchema.DOUBLE, XCondition.CONTAINS,
                                                        "12.5").getValues().get(0));
      // equal to and one of keep the percent conversion of the dialog
      assertEquals(0, NumericPatternChannels.dialog(XSchema.INTEGER, XCondition.EQUAL_TO, "2%")
         .getValues().get(0));
      assertEquals(0.12d, NumericPatternChannels.dialog(XSchema.DOUBLE, XCondition.EQUAL_TO,
                                                        "12%").getValues().get(0));
      assertNull(NumericPatternChannels.dialog(XSchema.INTEGER, XCondition.ONE_OF, "_1")
         .getValues().get(0));
      assertEquals(List.of(2), matches(
         NumericPatternChannels.dialog(XSchema.INTEGER, XCondition.ONE_OF, "2"), INTS));
      // a pattern on a string column is a string, as before
      assertEquals("2%", NumericPatternChannels.dialog(XSchema.STRING, XCondition.LIKE, "2%")
         .getValues().get(0));
   }

   /**
    * Feedback round 2: a javascript expression value 2%, _1 or 12% was turned into 0 by the
    * script value conversion, so the condition matched the 0 row.
    */
   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "long, 2%", "long, _1",
                "double, 12%", "double, _1" })
   void expressionKeepsTheNonNumericPattern(String type, String value) {
      for(int op : PATTERN_OPS) {
         AssetCondition cond = NumericPatternChannels.expression(type, op, value);

         assertEquals(value, cond.getValue(0), type + " op " + op);
         assertEquals(List.of(), matches(cond, data(type)), type + " op " + op);
      }
   }

   @Test
   void expressionStillConvertsNumbersAndOtherTypes() {
      assertEquals(2, NumericPatternChannels.expression(XSchema.INTEGER, XCondition.LIKE, "2")
         .getValue(0));
      assertEquals(2, NumericPatternChannels.expression(XSchema.INTEGER, XCondition.LIKE, 2d)
         .getValue(0));
      assertEquals(0, NumericPatternChannels.expression(XSchema.INTEGER, XCondition.EQUAL_TO,
                                                        "2%").getValue(0));
      // a date like still converts the script result with the date type
      AssetCondition date = NumericPatternChannels.expression(XSchema.DATE, XCondition.LIKE,
                                                              "2020-01-01");
      assertInstanceOf(java.util.Date.class, date.getValue(0));
   }

   /**
    * The in-memory condition group runs the javascript itself (worksheet post conditions
    * and embedded tables): the result 2% matched the 0 row.
    */
   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "long, 2%", "double, 12%" })
   void conditionGroupExpressionMatchesNoRow(String type, String value) {
      Object[] data = data(type);

      for(int op : PATTERN_OPS) {
         assertEquals(List.of(), groupMatches(type, op, "'" + value + "'", false, data),
                      type + " op " + op);
         assertEquals(Arrays.asList(data), groupMatches(type, op, "'" + value + "'", true, data),
                      type + " op " + op + " negated");
      }

      // a number result still matches the value
      assertEquals(1, groupMatches(type, XCondition.LIKE, "2", false, data).size());
   }

   /**
    * Feedback round 2: an undeclared variable $(p) of a like condition on a numeric column
    * was typed with the column type, so the prompt turned 2% into 0 and _1 into no value
    * (the condition was dropped). Its variable is a string now.
    */
   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "long, 2%", "long, _1",
                "double, 12%", "double, _1" })
   void variableKeepsTheNonNumericPattern(String type, String value) throws Exception {
      for(boolean dialogForm : new boolean[] { false, true }) {
         for(int op : PATTERN_OPS) {
            String msg = type + " op " + op + " dialog " + dialogForm;
            Condition cond = NumericPatternChannels.variable(type, op, value, dialogForm);

            assertFalse(cond.isIgnored(), msg);
            assertEquals(value, cond.getValue(0), msg);
            assertEquals(List.of(), matches(cond, data(type)), msg);
         }
      }
   }

   @Test
   void variableTypeOfOtherConditionsUnchanged() throws Exception {
      for(boolean dialogForm : new boolean[] { false, true }) {
         // a number entered for like still matches the value
         assertEquals(List.of(2), matches(NumericPatternChannels.variable(
            XSchema.INTEGER, XCondition.LIKE, "2", dialogForm), INTS));
      }

      // the condition dialog's user variable of the other operators and types keeps the
      // column type (a "$(p)" string of these conditions is read back as a value, as before)
      assertEquals(XSchema.INTEGER, NumericPatternChannels.variableType(
         dialogVariable(XSchema.INTEGER, XCondition.EQUAL_TO)));
      assertEquals(XSchema.DOUBLE, NumericPatternChannels.variableType(
         dialogVariable(XSchema.DOUBLE, XCondition.ONE_OF)));
      // a like on a date column keeps the date type
      assertEquals(XSchema.DATE, NumericPatternChannels.variableType(
         dialogVariable(XSchema.DATE, XCondition.LIKE)));
      // equal to keeps the percent conversion of the prompt
      assertEquals(0, NumericPatternChannels.variable(XSchema.INTEGER, XCondition.EQUAL_TO,
                                                      "2%", true).getValue(0));

      // the plain condition (not an asset condition) types its variable the same way
      Condition cond = new Condition(XSchema.INTEGER);
      cond.setOperation(XCondition.LIKE);
      cond.addValue("$(p)");
      assertEquals(XSchema.STRING, NumericPatternChannels.variableType(cond));

      UserVariable var = new UserVariable();
      var.setName("p");
      Condition gt = new Condition(XSchema.INTEGER);
      gt.setOperation(XCondition.GREATER_THAN);
      gt.addValue(var);
      assertEquals(XSchema.INTEGER, NumericPatternChannels.variableType(gt));
   }

   private static Condition dialogVariable(String type, int op) throws Exception {
      return NumericPatternChannels.dialog(
         type, op, inetsoft.web.composer.model.condition.ConditionValueModel.VARIABLE, "$(p)");
   }

   private static List<Object> groupMatches(String type, int op, String script,
                                            boolean negated, Object[] data)
   {
      Object[][] rows = new Object[data.length + 1][];
      rows[0] = new Object[] { "col" };

      for(int i = 0; i < data.length; i++) {
         rows[i + 1] = new Object[] { data[i] };
      }

      DefaultTableLens table = new DefaultTableLens(rows);
      table.setHeaderRowCount(1);
      AssetCondition cond = NumericPatternChannels.expressionCondition(type, op, script);
      cond.setNegated(negated);
      ConditionList list = new ConditionList();
      AttributeRef ref = new AttributeRef(null, "col");
      ref.setDataType(type);
      list.append(new ConditionItem(ref, cond, 0));
      ConditionGroup group = new ConditionGroup(table, list);
      List<Object> result = new ArrayList<>();

      for(int r = 1; r < table.getRowCount(); r++) {
         if(group.evaluate(table, r)) {
            result.add(table.getObject(r, 0));
         }
      }

      return result;
   }

   private static final int[] PATTERN_OPS =
      { XCondition.LIKE, XCondition.STARTING_WITH, XCondition.CONTAINS };

   private static AssetCondition condition(String type, int op, String value) {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();
      vals.add(value);
      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      return cond;
   }

   private static Object[] data(String type) {
      return XSchema.LONG.equals(type) ? LONGS : XSchema.DOUBLE.equals(type) ? DOUBLES : INTS;
   }

   private static List<Object> matches(Condition cond, Object[] data) {
      List<Object> rows = new ArrayList<>();

      for(Object val : data) {
         if(cond.evaluate(val)) {
            rows.add(val);
         }
      }

      return rows;
   }

   private static String toXML(AssetCondition cond) {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      cond.writeXML(pw);
      pw.flush();
      return sw.toString();
   }

   private static AssetCondition roundTrip(AssetCondition cond) throws Exception {
      Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(toXML(cond).getBytes(StandardCharsets.UTF_8)));
      AssetCondition loaded = new AssetCondition();
      loaded.parseXML(doc.getDocumentElement());
      return loaded;
   }
}
