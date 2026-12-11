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
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83269: a String variable value (text input, url parameter) on a numeric condition was
 * compared with the number as a double in memory (2^53 + 1 equal to 2^53, "abc" less than every
 * number) while sql and the mv bound it by type (exact long, but "abc" as the default value 0,
 * matching the rows holding 0). The cause varies with the condition type (long, double, decimal,
 * float), the operator (=, &lt;, &gt;, between, one of) and the text (whole number, fractional,
 * not a number, empty). A whole number is compared exactly and a non-number matches no row,
 * negated it matches the non-null rows, in memory and as the value that is pushed down.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionNonNumericVariableTest {
   private static final long B = 9007199254740992L; // 2^53

   @ParameterizedTest
   @CsvSource({
      "9007199254740992, 9007199254740992, true",
      "9007199254740992, 9007199254740993, false",
      "9007199254740993, 9007199254740993, true",
      "9007199254740993, 9007199254740992, false",
      "9007199254740994, 9007199254740993, false",
      "9007199254740994, 9007199254740994, true"
   })
   void longEqualIsExact(long cell, String text, boolean expected) {
      for(Object c : new Object[] { cell, new BigDecimal(cell) }) {
         AssetCondition cond = cond(XSchema.LONG, XCondition.EQUAL_TO, text);
         assertEquals(expected, cond.evaluate(c), c.getClass().getSimpleName());
         // the pushed value is the same exact long
         assertEquals(Long.valueOf(text), cond.getComparisonValue(0));
      }
   }

   @Test
   void longComparisonsAreExact() {
      assertTrue(cond(XSchema.LONG, XCondition.GREATER_THAN, "" + (B + 1)).evaluate(B + 2));
      assertFalse(cond(XSchema.LONG, XCondition.GREATER_THAN, "" + (B + 1)).evaluate(B + 1));
      assertFalse(cond(XSchema.LONG, XCondition.GREATER_THAN, "" + (B + 1)).evaluate(B));
      assertTrue(cond(XSchema.LONG, XCondition.LESS_THAN, "" + (B + 1)).evaluate(B));
      assertFalse(cond(XSchema.LONG, XCondition.LESS_THAN, "" + (B + 1)).evaluate(B + 1));

      AssetCondition between = cond(XSchema.LONG, XCondition.BETWEEN, "" + (B + 1), "" + (B + 2));
      assertFalse(between.evaluate(B));
      assertTrue(between.evaluate(B + 1));
      assertTrue(between.evaluate(B + 2));

      AssetCondition oneOf = cond(XSchema.LONG, XCondition.ONE_OF, (B + 1) + "," + (B + 2));
      assertFalse(oneOf.evaluate(B));
      assertTrue(oneOf.evaluate(B + 1));
      assertTrue(oneOf.evaluate(B + 2));
   }

   @Test
   void longFractionalAndWholeTextKeepBehavior() {
      // bug #82930: a fractional text stays a double and matches no long
      AssetCondition frac = cond(XSchema.LONG, XCondition.EQUAL_TO, "5.5");
      assertEquals(5.5, frac.getComparisonValue(0));
      assertFalse(frac.evaluate(5L));
      assertTrue(cond(XSchema.LONG, XCondition.EQUAL_TO, "5").evaluate(5L));
      assertTrue(cond(XSchema.LONG, XCondition.EQUAL_TO, "5.0").evaluate(5L));
      // a whole number out of the long range stays exact
      assertEquals(new BigDecimal("92233720368547758070"),
                   cond(XSchema.LONG, XCondition.EQUAL_TO, "92233720368547758070")
                      .getComparisonValue(0));
   }

   @ParameterizedTest
   @CsvSource({ "long", "integer", "short", "byte", "double", "float", "decimal" })
   void nonNumericTextMatchesNoRowForEveryOperator(String type) {
      Object[] cells = cells(type);

      for(int op : new int[] { XCondition.EQUAL_TO, XCondition.LESS_THAN,
                               XCondition.GREATER_THAN })
      {
         for(boolean equal : new boolean[] { false, true }) {
            AssetCondition cond = cond(type, op, "abc");
            cond.setEqual(equal);
            assertTrue(cond.isNonNumericComparison(), type + " op " + op);

            for(Object cell : cells) {
               assertFalse(cond.evaluate(cell), type + " op " + op + " cell " + cell);
            }

            cond.setNegated(true);

            for(Object cell : cells) {
               assertTrue(cond.evaluate(cell), type + " negated op " + op + " cell " + cell);
            }

            assertFalse(cond.evaluate(null), "null never matches, as in sql");
         }
      }

      AssetCondition between = cond(type, XCondition.BETWEEN, "abc", "5");
      AssetCondition between2 = cond(type, XCondition.BETWEEN, "0", "abc");
      AssetCondition oneOf = cond(type, XCondition.ONE_OF, "abc,def");

      for(AssetCondition cond : new AssetCondition[] { between, between2, oneOf }) {
         assertTrue(cond.isNonNumericComparison(), type);

         for(Object cell : cells) {
            assertFalse(cond.evaluate(cell), type + " op " + cond.getOperation() + " " + cell);
         }

         cond.setNegated(true);

         for(Object cell : cells) {
            assertTrue(cond.evaluate(cell), type + " negated op " + cond.getOperation());
         }
      }
   }

   @Test
   void oneOfLeavesOutTheTextThatIsNotANumber() {
      AssetCondition cond = cond(XSchema.LONG, XCondition.ONE_OF, "abc,5," + (B + 1));
      assertFalse(cond.isNonNumericComparison());
      assertTrue(cond.evaluate(5L));
      assertTrue(cond.evaluate(B + 1));
      assertFalse(cond.evaluate(B));
      assertFalse(cond.evaluate(0L), "abc is not 0");
      Object[] arr = (Object[]) cond.getComparisonValue(0);
      assertEquals(2, arr.length);
      assertTrue(cond.isNonNumericOneOfValue("abc"));
      assertFalse(cond.isNonNumericOneOfValue("5"));

      AssetCondition floats = cond(XSchema.FLOAT, XCondition.ONE_OF, "abc,1.5");
      assertTrue(floats.evaluate(1.5f));
      assertFalse(floats.evaluate(0f));
   }

   @Test
   void blankAndNumberTextKeepBehavior() {
      // bug #83563: an empty text from a variable (a cleared text input) is not a number, it
      // matches no row (ConditionListHandlerBlankVariableTest compares sql and memory); an empty
      // text that is saved in the condition keeps its behavior: pushed as 0, memory no match
      for(String type : new String[] { XSchema.LONG, XSchema.DOUBLE, XSchema.FLOAT }) {
         AssetCondition cond = cond(type, XCondition.EQUAL_TO, "");
         assertTrue(cond.isNonNumericComparison(), type);
         assertFalse(cond.evaluate(0), type);
         assertTrue(cond.isNonNumericOneOfValue("") == false);

         Condition literal = new Condition(type);
         literal.setOperation(XCondition.EQUAL_TO);
         literal.addValue("");
         assertFalse(literal.isNonNumericComparison(), type);
      }

      Condition literalLong = new Condition(XSchema.LONG);
      literalLong.setOperation(XCondition.EQUAL_TO);
      literalLong.addValue("");
      assertEquals(0L, literalLong.getComparisonValue(0));
      Condition literalDouble = new Condition(XSchema.DOUBLE);
      literalDouble.setOperation(XCondition.EQUAL_TO);
      literalDouble.addValue("");
      assertEquals(0d, literalDouble.getComparisonValue(0));

      // numbers: double and decimal keep working, decimal is exact
      assertTrue(cond(XSchema.DOUBLE, XCondition.EQUAL_TO, "2.5").evaluate(2.5d));
      assertTrue(cond(XSchema.DOUBLE, XCondition.LESS_THAN, "3").evaluate(2.5d));
      assertTrue(cond(XSchema.DECIMAL, XCondition.EQUAL_TO, "2.5")
                    .evaluate(new BigDecimal("2.50")));
      assertTrue(cond(XSchema.DECIMAL, XCondition.EQUAL_TO, "0").evaluate(BigDecimal.ZERO));
      // the text is kept (saved as typed) and bound as is, the database reads it exactly
      assertEquals("9007199254740993",
                   cond(XSchema.DECIMAL, XCondition.EQUAL_TO, "9007199254740993")
                      .getComparisonValue(0));
      assertFalse(cond(XSchema.DECIMAL, XCondition.EQUAL_TO, "9007199254740993")
                     .evaluate(new BigDecimal("9007199254740992")));
      assertTrue(cond(XSchema.FLOAT, XCondition.EQUAL_TO, "1.5").evaluate(1.5f));
   }

   @Test
   void nonNumericTextOnAStringColumnIsUnchanged() {
      AssetCondition cond = cond(XSchema.STRING, XCondition.EQUAL_TO, "abc");
      assertFalse(cond.isNonNumericComparison());
      assertTrue(cond.evaluate("abc"));
      assertFalse(cond.evaluate("abd"));
   }

   private static Object[] cells(String type) {
      switch(type) {
      case XSchema.LONG:
         return new Object[] { 0L, 5L, B, B + 1 };
      case XSchema.INTEGER:
         return new Object[] { 0, 5, 100 };
      case XSchema.SHORT:
         return new Object[] { (short) 0, (short) 5 };
      case XSchema.BYTE:
         return new Object[] { (byte) 0, (byte) 5 };
      case XSchema.FLOAT:
         return new Object[] { 0f, 5f, 1.5f };
      case XSchema.DECIMAL:
         return new Object[] { BigDecimal.ZERO, new BigDecimal("2.5") };
      default:
         return new Object[] { 0d, 5d, 2.5d, new BigDecimal(0) };
      }
   }

   /** A condition whose values are the variables p0, p1 set to the given texts. */
   private static AssetCondition cond(String type, int op, String... texts) {
      AssetCondition cond = new AssetCondition();
      cond.setType(type);
      cond.setOperation(op);
      VariableTable vars = new VariableTable();

      for(int i = 0; i < texts.length; i++) {
         cond.addValue(new UserVariable("p" + i));
         vars.put("p" + i, texts[i]);
      }

      cond.replaceVariable(vars);
      return cond;
   }
}
