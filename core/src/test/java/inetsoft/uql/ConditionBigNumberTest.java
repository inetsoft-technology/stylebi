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
package inetsoft.uql;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82378: a double typed condition parsed "9007199254740995" to the double ...996 before the
 * compare, so an equality returned the neighbouring rows too.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionBigNumberTest {
   @Test
   void doubleTypedEqualityIsExactAbove2Pow53() {
      Condition cond = equalTo("9007199254740995");

      assertTrue(cond.evaluate(new BigDecimal("9007199254740995")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740996")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));
      assertTrue(cond.evaluate(9007199254740995L));
      assertFalse(cond.evaluate(9007199254740996L));
   }

   @Test
   void valueExactInDoubleStaysExact() {
      assertEquals(new BigDecimal("9007199254740996"), Condition.parseDoubleValue("9007199254740996"));
      assertEquals(1.5, Condition.parseDoubleValue("1.5"));
      assertTrue(equalTo("9007199254740996").evaluate(new BigDecimal("9007199254740996")));
   }

   /**
    * Bug #82941: 2^53 + 1 parses to the double 2^53, so it must be kept exact too.
    */
   @Test
   void neighbourOf2Pow53IsExact() {
      assertEquals(new BigDecimal("9007199254740993"),
                   Condition.parseDoubleValue("9007199254740993"));
      assertEquals(new BigDecimal("-9007199254740993"),
                   Condition.parseDoubleValue("-9007199254740993"));
      assertEquals(new BigDecimal("9007199254740992"), Condition.parseDoubleValue("9007199254740992"));
      assertEquals(9007199254740991.0, Condition.parseDoubleValue("9007199254740991"));
      assertFalse(equalTo("9007199254740993").evaluate(new BigDecimal("9007199254740992")));
      assertTrue(equalTo("9007199254740993").evaluate(new BigDecimal("9007199254740993")));
   }

   /**
    * Bug #82976: an in-memory Sum of a BIGINT is a Double whose item text is its exponent
    * rendering; it must stay a Double so it equals the aggregate, not a neighbouring BigDecimal.
    */
   @Test
   void exponentTextStaysDoubleAndMatchesAggregate() {
      Object parsed = Condition.parseDoubleValue("5.404319552844595E16");

      assertTrue(parsed instanceof Double);
      assertEquals(5.404319552844595E16, parsed);
      assertTrue(equalTo("5.404319552844595E16").evaluate(Double.valueOf(5.404319552844595E16)));
      assertTrue(equalTo("5.4043195528445952E16").evaluate(Double.valueOf(5.404319552844595E16)));
   }

   @Test
   void plainDigitsBeyond2Pow53StayExact() {
      Object parsed = Condition.parseDoubleValue("54043195528445957");

      assertEquals(new BigDecimal("54043195528445957"), parsed);
      assertTrue(equalTo("54043195528445957").evaluate(54043195528445957L));
      assertTrue(equalTo("54043195528445957").evaluate(new BigDecimal("54043195528445957")));
      assertFalse(equalTo("54043195528445957").evaluate(new BigDecimal("54043195528445958")));
   }

   /**
    * Bug #82378: the text of a power of two is kept exact, not as the Double, whose rendering
    * (1152921504606847000) is written to SQL and matches no row; it matches the decimal data
    * and the double data of that value (the condition dialog sends big whole numbers as text).
    */
   @Test
   void exactPowerOfTwoTextMatchesTheDecimalData() {
      assertEquals(new BigDecimal("9223372036854775808"),
                   Condition.parseDoubleValue("9223372036854775808"));
      assertEquals(new BigDecimal("1152921504606846976"),
                   Condition.parseDoubleValue("1152921504606846976"));
      assertTrue(equalTo("9223372036854775808").evaluate(Double.valueOf(0x1p63)));
      assertFalse(equalTo("9223372036854775808").evaluate(new BigDecimal("9223372036854775809")));
      assertTrue(equalTo("9223372036854775808").evaluate(new BigDecimal("9223372036854775808")));
      assertTrue(equalTo("1152921504606846976").evaluate(new BigDecimal("1152921504606846976")));
      assertTrue(equalTo("1152921504606846976").evaluate(Double.valueOf(0x1p60)));
      assertFalse(equalTo("1152921504606846976").evaluate(new BigDecimal("1152921504606846977")));
   }

   private static Condition equalTo(String value) {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(value);
      return cond;
   }

   // bug #83027: the text of a whole value of a decimal column with a scale
   @Test
   void zeroFractionTextOfBigWholeNumberIsExact() {
      assertEquals(new BigDecimal("9007199254740993"),
                   Condition.parseDoubleValue("9007199254740993.00"));
      assertEquals(new BigDecimal("-9007199254740993"),
                   Condition.parseDoubleValue("-9007199254740993.0"));
      assertEquals(1.0, Condition.parseDoubleValue("1.00"));
   }

   // bug #84769: a fraction a double does not hold is exact, any other decimal text is a double
   @Test
   void fractionTextADoubleCannotHoldIsExact() {
      assertEquals(new BigDecimal("9007199254740992.5"),
                   Condition.parseDoubleValue("9007199254740992.5"));
      assertEquals(new BigDecimal("9007199254740991.5"),
                   Condition.parseDoubleValue("9007199254740991.5"));
      assertEquals(new BigDecimal("-9007199254740994.5"),
                   Condition.parseDoubleValue("-9007199254740994.5"));
      assertEquals(new BigDecimal("12345678901234567.5"),
                   Condition.parseDoubleValue("12345678901234567.5"));

      // a double holds it exactly, or fewer than 16 integer digits, or a double rendering
      assertEquals(1234567890123456.5, Condition.parseDoubleValue("1234567890123456.5"));
      assertEquals(5.5, Condition.parseDoubleValue("5.5"));
      assertEquals(123456789.123456789, Condition.parseDoubleValue("123456789.123456789"));
      assertEquals(999999999999999.9, Condition.parseDoubleValue("999999999999999.9"));
      assertEquals(9.007199254740992E15, Condition.parseDoubleValue("9.007199254740992E15"));
   }
}
