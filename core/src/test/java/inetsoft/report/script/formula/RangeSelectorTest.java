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
package inetsoft.report.script.formula;

import inetsoft.test.*;
import inetsoft.uql.XTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82617: group values are matched by a type-neutral key, but integral values above 2^53
 * that differ must stay different groups.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RangeSelectorTest {
   private static final long P53 = 9007199254740992L; // 2^53

   private static List<?> keys(boolean keepNull, Object... values) {
      RangeSelector.TupleValues tuple = new RangeSelector.TupleValues(keepNull);

      for(Object value : values) {
         tuple.add(value);
      }

      return tuple;
   }

   private static String key(Object value) {
      return (String) keys(true, value).get(0);
   }

   private final RangeSelector selector = new RangeSelector() {
      @Override
      public int match(XTable table, int row, int col) {
         return 0;
      }
   };

   @Test
   void longsAbove2Pow53ThatDifferKeepDifferentKeys() {
      assertEquals("9007199254740992", key(P53));
      assertEquals("9007199254740993", key(P53 + 1));
      assertEquals("9007199254740994", key(P53 + 2));
      assertEquals("-9007199254740993", key(-P53 - 1));
      assertEquals(String.valueOf(Long.MAX_VALUE), key(Long.MAX_VALUE));
      assertEquals("9007199254740993", key(BigInteger.valueOf(P53 + 1)));
      assertEquals("9007199254740993", key(new BigDecimal("9007199254740993.00")));
   }

   @Test
   void longKeysAtTheNegativeEdgesAreExact() {
      assertEquals("-9223372036854775808", key(Long.MIN_VALUE));
      assertEquals(key(BigInteger.valueOf(Long.MIN_VALUE)), key(Long.MIN_VALUE));
      assertEquals("-9007199254740993", key(-P53 - 1));
      assertEquals(key(BigInteger.valueOf(-P53 - 1)), key(-P53 - 1));
      // -2^53 itself is still a distinct double and keeps the double key
      assertEquals("-9007199254740992", key(-P53));
      assertEquals(key((double) -P53), key(-P53));
      assertEquals("-2147483648", key(Integer.MIN_VALUE));
   }

   @Test
   void equalsGroupOnlyParsesAsciiDigitsExactly() {
      // full-width and Arabic-Indic digits are rejected by Double.parseDouble, as before #82617
      assertFalse(selector.equalsGroup(1L, "１"));
      assertFalse(selector.equalsGroup("１", 1));
      assertFalse(selector.equalsGroup(BigInteger.ONE, "١"));
      assertTrue(selector.equalsGroup(1L, "+1"));
      assertTrue(selector.equalsGroup(-1L, "-1"));
      assertTrue(selector.equalsGroup(Long.MIN_VALUE, "-9223372036854775808"));
      assertFalse(selector.equalsGroup(1L, "1.5"));
      assertFalse(selector.equalsGroup(1L, "+"));
      assertFalse(selector.equalsGroup(1L, ""));
      // beyond long range a string never equals a long
      assertFalse(selector.equalsGroup(Long.MAX_VALUE, "9223372036854775808"));
   }

   @Test
   void numbersOfEveryTypeWithTheSameValueShareTheKey() {
      Object[] ones = { 1, 1L, (short) 1, (byte) 1, 1.0d, 1.0f, "1", BigInteger.ONE,
                        new BigDecimal("1.00") };

      for(Object one : ones) {
         assertEquals("1", key(one), one.getClass().getSimpleName());
      }

      assertEquals("1.5", key(1.5f));
      assertEquals("1.5", key(new BigDecimal("1.50")));
      // a Double above 2^53 holds an exact integer and keys as that integer, like the Long
      assertEquals(key(P53), key((double) P53));
      assertEquals(key(P53 + 2), key((double) (P53 + 2)));
   }

   @Test
   void nullKeysAreUnchanged() {
      assertNull(keys(true, (Object) null).get(0));
      // the crosstab lookup relies on null keying as "", its null group label
      assertEquals("", keys(false, (Object) null).get(0));
   }

   @Test
   void equalsGroupKeepsIntegralValuesAbove2Pow53Apart() {
      assertFalse(selector.equalsGroup(P53, P53 + 1));
      assertFalse(selector.equalsGroup(BigInteger.valueOf(P53), P53 + 1));
      assertFalse(selector.equalsGroup(new BigDecimal(P53 + 1), P53));
      assertFalse(selector.equalsGroup(P53 + 1, BigInteger.valueOf(P53)));
      assertTrue(selector.equalsGroup(BigInteger.valueOf(P53 + 1), P53 + 1));
      assertTrue(selector.equalsGroup(new BigDecimal("9007199254740993.0"), P53 + 1));
   }

   @Test
   void equalsGroupComparesANumberStringExactlyWithAnIntegralValue() {
      assertFalse(selector.equalsGroup("9007199254740993", P53));
      assertFalse(selector.equalsGroup(P53, "9007199254740993"));
      assertTrue(selector.equalsGroup("9007199254740993", P53 + 1));
      assertTrue(selector.equalsGroup(P53 + 1, " 9007199254740993 "));
      assertFalse(selector.equalsGroup("9007199254740993", BigInteger.valueOf(P53)));
   }

   @Test
   void equalsGroupKeepsTheTypeNeutralMatches() {
      assertTrue(selector.equalsGroup(1, 1.0));
      assertTrue(selector.equalsGroup(1L, 1));
      assertTrue(selector.equalsGroup(1L, "1"));
      assertTrue(selector.equalsGroup(1L, "1.0"));
      assertTrue(selector.equalsGroup(new BigDecimal("1.00"), 1L));
      assertTrue(selector.equalsGroup(new BigDecimal("1.1"), 1.1));
      assertTrue(selector.equalsGroup(new BigDecimal("10.10"), "10.1"));
      assertTrue(selector.equalsGroup((short) 3, 3.0f));
      // a Double holds 2^53 for the literal 2^53+1, so a Double-typed group still matches it
      assertTrue(selector.equalsGroup("9007199254740993", (double) P53));
      assertFalse(selector.equalsGroup(1L, 2L));
      assertFalse(selector.equalsGroup(1L, "x"));
   }

   /**
    * Bug #82972: a fractional Double, Float or BigDecimal kept only a few decimals in its key,
    * so distinct group values shared it.
    */
   @Test
   void fractionalValuesThatDifferKeepDifferentKeys() {
      assertNotEquals(key(-143075.8567777793), key(-143075.85677777417));
      assertNotEquals(key(-143075.85677777417), key(-143075.8567777645));
      assertNotEquals(key(-38957.283282176555), key(-38957.28328217655));
      assertNotEquals(key(1.231), key(1.234));
      assertNotEquals(key(100.004), key(100.001));
      assertNotEquals(key(0.1234567), key(0.1234599));
      assertNotEquals(key(1.231f), key(1.234f));
      assertNotEquals(key(new BigDecimal("1.231")), key(new BigDecimal("1.234")));
   }

   @Test
   void fractionalValuesKeyAsTheirShortestDecimalWhateverTheType() {
      // a Float keys as its own digits, not as the digits of its widened double
      Object[] values = { 1.1d, 1.1f, new BigDecimal("1.10"), "1.1" };

      for(Object value : values) {
         assertEquals("1.1", key(value), value.getClass().getSimpleName());
      }

      assertEquals("-143075.8567777793", key(-143075.8567777793));
      assertEquals("-38957.28328217655", key(-38957.28328217655));
      assertEquals("0.0001", key(0.0001));
      assertEquals("0.0000000001", key(1e-10));
      assertEquals("0", key(-0.0d));
      assertEquals("0", key(-0.0f));
      // a string is not a number, "1.10" stays apart from "1.1"
      assertEquals("1.10", key("1.10"));
   }
}
