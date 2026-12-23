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
import inetsoft.util.CoreTool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84844: CoreTool.compare orders -0.0 before 0.0 (Double.compare), so a condition
 * (highlight, filter) "&lt; 0" matched a -0.0 value and "= 0" did not. The comparison operators
 * of a condition must treat -0.0 as 0, for the value and for every threshold (a number, a
 * numeric text, the bounds of between and the items of one of). The axis is the sign of a
 * zero value or threshold, for Double and Float; every other value compares as before.
 */
// Condition's constructor reads a property through PropertiesEngine, a Spring bean
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionNegativeZeroTest {
   private static final Object[] ZERO_VALUES = { -0.0d, 0.0d, -0.0f, 0.0f };
   private static final Object[] ZERO_THRESHOLDS = {
      0, 0L, 0.0d, -0.0d, 0.0f, -0.0f, new BigDecimal("0"), "0", "-0", "0.0", "-0.0"
   };

   static Stream<Arguments> zeroCases() {
      List<Arguments> list = new ArrayList<>();

      for(Object value : ZERO_VALUES) {
         for(Object threshold : ZERO_THRESHOLDS) {
            list.add(Arguments.of(label(value), value, label(threshold), threshold));
         }
      }

      return list.stream();
   }

   // every zero value against every zero threshold gives the result of 0.0 = 0
   @ParameterizedTest(name = "{0} vs {2}")
   @MethodSource("zeroCases")
   void zeroEqualsZero(String vlabel, Object value, String tlabel, Object threshold) {
      for(String type : new String[] { XSchema.DOUBLE, XSchema.FLOAT, XSchema.INTEGER }) {
         String msg = vlabel + " vs " + tlabel + " (" + type + ")";
         assertTrue(cond(type, XCondition.EQUAL_TO, false, false, threshold).evaluate(value),
                    msg + " =");
         assertFalse(cond(type, XCondition.EQUAL_TO, false, true, threshold).evaluate(value),
                     msg + " <>");
         assertFalse(cond(type, XCondition.LESS_THAN, false, false, threshold).evaluate(value),
                     msg + " <");
         assertTrue(cond(type, XCondition.LESS_THAN, true, false, threshold).evaluate(value),
                    msg + " <=");
         assertFalse(cond(type, XCondition.GREATER_THAN, false, false, threshold).evaluate(value),
                     msg + " >");
         assertTrue(cond(type, XCondition.GREATER_THAN, true, false, threshold).evaluate(value),
                    msg + " >=");
         assertTrue(cond(type, XCondition.LESS_THAN, false, true, threshold).evaluate(value),
                    msg + " not <");
         assertTrue(cond(type, XCondition.BETWEEN, false, false, threshold, threshold)
                       .evaluate(value), msg + " between zero and zero");
         assertTrue(cond(type, XCondition.BETWEEN, false, false, threshold, 1).evaluate(value),
                    msg + " between zero and 1");
         assertTrue(cond(type, XCondition.BETWEEN, false, false, -1, threshold).evaluate(value),
                    msg + " between -1 and zero");
         assertTrue(cond(type, XCondition.ONE_OF, false, false, threshold).evaluate(value),
                    msg + " one of");
         assertTrue(cond(type, XCondition.ONE_OF, false, false, -5, threshold, 7).evaluate(value),
                    msg + " one of list");
         assertTrue(cond(type, XCondition.ONE_OF, false, false,
                         (Object) new Object[] { 3, threshold }).evaluate(value),
                    msg + " one of array");
         assertFalse(cond(type, XCondition.ONE_OF, false, true, threshold).evaluate(value),
                     msg + " not one of");
      }
   }

   // the one of list is cached across rows: -0.0 and 0.0 rows in any order both match
   @Test
   void oneOfAcrossRows() {
      Condition c = cond(XSchema.DOUBLE, XCondition.ONE_OF, false, false, -0.0d, 2.0d);

      for(int i = 0; i < 2; i++) {
         assertTrue(c.evaluate(-0.0d));
         assertTrue(c.evaluate(0.0d));
         assertTrue(c.evaluate(0));
         assertFalse(c.evaluate(1.0d));
         assertTrue(c.evaluate(2.0d));
      }
   }

   // values that are not a zero compare as before
   @Test
   void nonZeroValuesUnchanged() {
      assertTrue(cond(XSchema.DOUBLE, XCondition.GREATER_THAN, false, false, 0).evaluate(0.5d));
      assertFalse(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, 0).evaluate(0.5d));
      assertTrue(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, 0).evaluate(-0.5d));
      assertTrue(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, -0.0d)
                    .evaluate(-0.5d));
      assertFalse(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, -0.0d)
                     .evaluate(-0.5d));
      assertTrue(cond(XSchema.DOUBLE, XCondition.GREATER_THAN, false, false, "-0")
                    .evaluate(0.5d));
      assertTrue(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, -0.0f)
                    .evaluate(-0.5f));
   }

   // integral and decimal zero values compared as before (and already equal to 0)
   @Test
   void integerAndBigDecimalZeroUnchanged() {
      for(Object value : new Object[] { 0, 0L, new BigDecimal("0"), new BigDecimal("0.00") }) {
         assertTrue(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, 0).evaluate(value));
         assertTrue(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, 0.0d)
                       .evaluate(value));
         assertFalse(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, 0).evaluate(value));
         assertTrue(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, 1).evaluate(value));
         assertTrue(cond(XSchema.DOUBLE, XCondition.GREATER_THAN, false, false, -1)
                       .evaluate(value));
      }
   }

   @Test
   void nanAndNullUnchanged() {
      // NaN orders after every number in Double.compare
      assertFalse(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, 0).evaluate(Double.NaN));
      assertTrue(cond(XSchema.DOUBLE, XCondition.GREATER_THAN, false, false, 0)
                    .evaluate(Double.NaN));
      assertFalse(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, Double.NaN)
                     .evaluate(Double.NaN));
      assertTrue(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, Double.NaN)
                    .evaluate(Double.NaN));

      // null is never less than, greater than, between or one of (in sync with sql)
      assertFalse(cond(XSchema.DOUBLE, XCondition.LESS_THAN, false, false, 0).evaluate(null));
      assertFalse(cond(XSchema.DOUBLE, XCondition.GREATER_THAN, true, false, -0.0d)
                     .evaluate(null));
      assertFalse(cond(XSchema.DOUBLE, XCondition.BETWEEN, false, false, -0.0d, 0)
                     .evaluate(null));
      assertFalse(cond(XSchema.DOUBLE, XCondition.ONE_OF, false, false, -0.0d).evaluate(null));
      assertFalse(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, false, -0.0d).evaluate(null));
   }

   // the pattern operators compare the text and are left alone
   @Test
   void patternOperatorsUnchanged() {
      assertTrue(cond(XSchema.STRING, XCondition.STARTING_WITH, false, false, "-0")
                    .evaluate("-0.0"));
      assertFalse(cond(XSchema.STRING, XCondition.STARTING_WITH, false, false, "-0")
                     .evaluate("0.0"));
      assertTrue(cond(XSchema.STRING, XCondition.CONTAINS, false, false, "-")
                    .evaluate("-0.0"));
   }

   // text values of a string column compare as text, "-0" is not "0"
   @Test
   void stringColumnUnchanged() {
      assertFalse(cond(XSchema.STRING, XCondition.EQUAL_TO, false, false, "-0").evaluate("0"));
      assertTrue(cond(XSchema.STRING, XCondition.EQUAL_TO, false, false, "-0").evaluate("-0"));
   }

   // the condition values themselves are not rewritten
   @Test
   void conditionValuesKept() {
      Condition c = cond(XSchema.DOUBLE, XCondition.BETWEEN, false, false, -0.0d, "-0");
      assertTrue(c.evaluate(0.0d));
      assertEquals(Double.doubleToRawLongBits(-0.0d),
                   Double.doubleToRawLongBits((Double) c.getValue(0)));
      // getValue reads the stored text "-0" as the column type, still the negative zero
      assertEquals(Double.doubleToRawLongBits(-0.0d),
                   Double.doubleToRawLongBits((Double) c.getValue(1)));
   }

   // sorting and grouping still order -0.0 before 0.0; only the condition treats them as equal
   @Test
   void coreToolCompareKeepsSignedZeroOrder() {
      assertTrue(CoreTool.compare(-0.0d, 0.0d, true, true) < 0);
      assertTrue(CoreTool.compare(0.0d, -0.0d, true, true) > 0);
      assertTrue(CoreTool.compare(-0.0f, 0.0f, true, true) < 0);
      assertTrue(CoreTool.compare(-0.0d, 0, true, true) < 0);
      assertEquals(0, CoreTool.compare(-0.0d, -0.0d, true, true));
   }

   private static Condition cond(String type, int op, boolean equal, boolean negated,
                                 Object... values)
   {
      Condition c = new Condition(type);
      c.setOperation(op);
      c.setEqual(equal);
      c.setNegated(negated);

      for(Object value : values) {
         c.addValue(value);
      }

      return c;
   }

   private static String label(Object obj) {
      return obj == null ? "null" : obj.getClass().getSimpleName() + " " + obj;
   }
}
