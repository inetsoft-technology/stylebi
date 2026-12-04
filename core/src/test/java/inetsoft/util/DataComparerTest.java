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
package inetsoft.util;

import inetsoft.report.Comparer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Date;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DataComparerTest {

   // -----------------------------------------------------------------------
   // getDataComparer factory
   // -----------------------------------------------------------------------

   @Test
   void getDataComparerForStringReturnsStringComparer() {
      assertSame(DataComparer.STRING_COMPARER, DataComparer.getDataComparer(String.class));
   }

   @Test
   void getDataComparerForCharacterReturnsCharComparer() {
      assertSame(DataComparer.CHAR_COMPARER, DataComparer.getDataComparer(Character.class));
   }

   @Test
   void getDataComparerForBooleanReturnsBoolComparer() {
      assertSame(DataComparer.BOOL_COMPARER, DataComparer.getDataComparer(Boolean.class));
   }

   @Test
   void getDataComparerForIntegerReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(Integer.class));
   }

   @Test
   void getDataComparerForLongReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(Long.class));
   }

   @Test
   void getDataComparerForDoubleReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(Double.class));
   }

   @Test
   void getDataComparerForFloatReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(Float.class));
   }

   @Test
   void getDataComparerForBigDecimalReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(BigDecimal.class));
   }

   @Test
   void getDataComparerForBigIntegerReturnsNumComparer() {
      assertSame(DataComparer.NUM_COMPARER, DataComparer.getDataComparer(BigInteger.class));
   }

   @Test
   void getDataComparerForDateReturnsDateComparer() {
      assertSame(DataComparer.DATE_COMPARER, DataComparer.getDataComparer(Date.class));
   }

   @Test
   void getDataComparerForSqlDateReturnsDateComparer() {
      assertSame(DataComparer.DATE_COMPARER, DataComparer.getDataComparer(java.sql.Date.class));
   }

   @Test
   void getDataComparerForSqlTimeReturnsDateComparer() {
      assertSame(DataComparer.DATE_COMPARER, DataComparer.getDataComparer(java.sql.Time.class));
   }

   @Test
   void getDataComparerForSqlTimestampReturnsDateComparer() {
      assertSame(DataComparer.DATE_COMPARER, DataComparer.getDataComparer(java.sql.Timestamp.class));
   }

   @Test
   void getDataComparerForUnknownTypeReturnsDefaultComparer() {
      assertSame(DataComparer.DEFAULT_COMPARER, DataComparer.getDataComparer(Object.class));
   }

   @Test
   void getDataComparerForUnknownTypeReturnsIgnoredFromCompare() {
      Comparer comparer = DataComparer.getDataComparer(Object.class);
      assertEquals(DataComparer.IGNORED, comparer.compare(new Object(), new Object()));
   }

   // -----------------------------------------------------------------------
   // compare(double, double) — static utility
   // -----------------------------------------------------------------------

   @Test
   void compareDoubleEqualValuesReturnsZero() {
      assertEquals(0, DataComparer.compare(1.0, 1.0));
   }

   @Test
   void compareDoubleFirstGreaterReturnsPositive() {
      assertTrue(DataComparer.compare(2.0, 1.0) > 0);
   }

   @Test
   void compareDoubleFirstLessReturnsNegative() {
      assertTrue(DataComparer.compare(1.0, 2.0) < 0);
   }

   @Test
   void compareDoubleWithinToleranceReturnsZero() {
      // difference of 5e-7 is within the ±1e-6 tolerance
      assertEquals(0, DataComparer.compare(1.0, 1.0000005));
   }

   @Test
   void compareDoubleBeyondToleranceReturnsNonZero() {
      // difference of 2e-5 is beyond tolerance
      assertTrue(DataComparer.compare(1.00002, 1.0) > 0);
   }

   @Test
   void compareDoubleFirstIsNullDoubleReturnsNegative() {
      assertEquals(-1, DataComparer.compare(Tool.NULL_DOUBLE, 1.0));
   }

   @Test
   void compareDoubleSecondIsNullDoubleReturnsPositive() {
      assertEquals(1, DataComparer.compare(1.0, Tool.NULL_DOUBLE));
   }

   @Test
   void compareDoubleBothNullDoubleReturnsZero() {
      assertEquals(0, DataComparer.compare(Tool.NULL_DOUBLE, Tool.NULL_DOUBLE));
   }

   // -----------------------------------------------------------------------
   // IGNORED constant
   // -----------------------------------------------------------------------

   @Test
   void ignoredConstantValue() {
      assertEquals(Integer.MIN_VALUE + 1, DataComparer.IGNORED);
   }

   // -----------------------------------------------------------------------
   // DefaultComparer
   // -----------------------------------------------------------------------

   @Test
   void defaultComparerCompareObjectsReturnsIgnored() {
      assertEquals(DataComparer.IGNORED,
         DataComparer.DEFAULT_COMPARER.compare(new Object(), new Object()));
   }

   @Test
   void defaultComparerCompareDoubleReturnsIgnored() {
      assertEquals(DataComparer.IGNORED, DataComparer.DEFAULT_COMPARER.compare(1.0, 2.0));
   }

   @Test
   void defaultComparerCompareFloatReturnsIgnored() {
      assertEquals(DataComparer.IGNORED, DataComparer.DEFAULT_COMPARER.compare(1.0f, 2.0f));
   }

   @Test
   void defaultComparerCompareLongReturnsIgnored() {
      assertEquals(DataComparer.IGNORED, DataComparer.DEFAULT_COMPARER.compare(1L, 2L));
   }

   @Test
   void defaultComparerCompareIntReturnsIgnored() {
      assertEquals(DataComparer.IGNORED, DataComparer.DEFAULT_COMPARER.compare(1, 2));
   }

   @Test
   void defaultComparerCompareShortReturnsIgnored() {
      assertEquals(DataComparer.IGNORED,
         DataComparer.DEFAULT_COMPARER.compare((short) 1, (short) 2));
   }

   // -----------------------------------------------------------------------
   // StringComparer
   // -----------------------------------------------------------------------

   @Test
   void stringComparerEqualStringsReturnsZero() {
      assertEquals(0, DataComparer.STRING_COMPARER.compare("hello", "hello"));
   }

   @Test
   void stringComparerFirstLessReturnsNegative() {
      assertTrue(DataComparer.STRING_COMPARER.compare("apple", "banana") < 0);
   }

   @Test
   void stringComparerFirstGreaterReturnsPositive() {
      assertTrue(DataComparer.STRING_COMPARER.compare("banana", "apple") > 0);
   }

   @Test
   void stringComparerBothNullReturnsZero() {
      assertEquals(0, DataComparer.STRING_COMPARER.compare(null, null));
   }

   @Test
   void stringComparerFirstNullReturnsNegative() {
      assertEquals(-1, DataComparer.STRING_COMPARER.compare(null, "something"));
   }

   @Test
   void stringComparerSecondNullReturnsPositive() {
      assertEquals(1, DataComparer.STRING_COMPARER.compare("something", null));
   }

   @Test
   void stringComparerTrimsWhitespace() {
      // " hello " trimmed equals "hello"
      assertEquals(0, DataComparer.STRING_COMPARER.compare(" hello ", "hello"));
   }

   @Test
   void stringComparerDoubleNullSentinelBothEqualReturnsZero() {
      assertEquals(0, DataComparer.STRING_COMPARER.compare(Tool.NULL_DOUBLE, Tool.NULL_DOUBLE));
   }

   @Test
   void stringComparerDoubleNullSentinelFirstReturnsNegative() {
      assertEquals(-1, DataComparer.STRING_COMPARER.compare(Tool.NULL_DOUBLE, 1.0));
   }

   @Test
   void stringComparerDoubleNullSentinelSecondReturnsPositive() {
      assertEquals(1, DataComparer.STRING_COMPARER.compare(1.0, Tool.NULL_DOUBLE));
   }

   // -----------------------------------------------------------------------
   // NumberComparer
   // -----------------------------------------------------------------------

   @Test
   void numberComparerEqualIntsReturnsZero() {
      assertEquals(0, DataComparer.NUM_COMPARER.compare(Integer.valueOf(5), Integer.valueOf(5)));
   }

   @Test
   void numberComparerFirstLessReturnsNegative() {
      assertTrue(DataComparer.NUM_COMPARER.compare(Integer.valueOf(3), Integer.valueOf(7)) < 0);
   }

   @Test
   void numberComparerFirstGreaterReturnsPositive() {
      assertTrue(DataComparer.NUM_COMPARER.compare(Integer.valueOf(7), Integer.valueOf(3)) > 0);
   }

   @Test
   void numberComparerBothNullReturnsZero() {
      assertEquals(0, DataComparer.NUM_COMPARER.compare(null, null));
   }

   @Test
   void numberComparerFirstNullReturnsNegative() {
      assertEquals(-1, DataComparer.NUM_COMPARER.compare(null, Integer.valueOf(1)));
   }

   @Test
   void numberComparerSecondNullReturnsPositive() {
      assertEquals(1, DataComparer.NUM_COMPARER.compare(Integer.valueOf(1), null));
   }

   @Test
   void numberComparerLongValuesComparedAsLong() {
      // Both longs: use long comparison path
      assertEquals(0, DataComparer.NUM_COMPARER.compare(Long.valueOf(100L), Long.valueOf(100L)));
      assertTrue(DataComparer.NUM_COMPARER.compare(Long.valueOf(50L), Long.valueOf(100L)) < 0);
   }

   @Test
   void numberComparerDoubleNullSentinelFirstReturnsNegative() {
      assertEquals(-1, DataComparer.NUM_COMPARER.compare(Tool.NULL_DOUBLE, 1.0));
   }

   @Test
   void numberComparerDoubleNullSentinelSecondReturnsPositive() {
      assertEquals(1, DataComparer.NUM_COMPARER.compare(1.0, Tool.NULL_DOUBLE));
   }

   @Test
   void numberComparerDoubleNullSentinelBothReturnsZero() {
      assertEquals(0, DataComparer.NUM_COMPARER.compare(Tool.NULL_DOUBLE, Tool.NULL_DOUBLE));
   }

   // -----------------------------------------------------------------------
   // DateComparer
   // -----------------------------------------------------------------------

   @Test
   void dateComparerEqualDatesReturnsZero() {
      Date d = new Date(1000L);
      assertEquals(0, DataComparer.DATE_COMPARER.compare(d, new Date(1000L)));
   }

   @Test
   void dateComparerFirstEarlierReturnsNegative() {
      assertTrue(DataComparer.DATE_COMPARER.compare(new Date(1000L), new Date(2000L)) < 0);
   }

   @Test
   void dateComparerFirstLaterReturnsPositive() {
      assertTrue(DataComparer.DATE_COMPARER.compare(new Date(2000L), new Date(1000L)) > 0);
   }

   @Test
   void dateComparerBothNullReturnsZero() {
      assertEquals(0, DataComparer.DATE_COMPARER.compare(null, null));
   }

   @Test
   void dateComparerFirstNullReturnsNegative() {
      assertEquals(-1, DataComparer.DATE_COMPARER.compare(null, new Date()));
   }

   @Test
   void dateComparerSecondNullReturnsPositive() {
      assertEquals(1, DataComparer.DATE_COMPARER.compare(new Date(), null));
   }

   @Test
   void dateComparerDoubleNullSentinelFirstReturnsNegative() {
      assertEquals(-1, DataComparer.DATE_COMPARER.compare(Tool.NULL_DOUBLE, 1.0));
   }

   // -----------------------------------------------------------------------
   // BooleanComparer
   // -----------------------------------------------------------------------

   @Test
   void booleanComparerTrueTrueReturnsZero() {
      assertEquals(0, DataComparer.BOOL_COMPARER.compare(Boolean.TRUE, Boolean.TRUE));
   }

   @Test
   void booleanComparerFalseFalseReturnsZero() {
      assertEquals(0, DataComparer.BOOL_COMPARER.compare(Boolean.FALSE, Boolean.FALSE));
   }

   @Test
   void booleanComparerTrueGreaterThanFalse() {
      assertTrue(DataComparer.BOOL_COMPARER.compare(Boolean.TRUE, Boolean.FALSE) > 0);
   }

   @Test
   void booleanComparerFalseLessThanTrue() {
      assertTrue(DataComparer.BOOL_COMPARER.compare(Boolean.FALSE, Boolean.TRUE) < 0);
   }

   @Test
   void booleanComparerBothNullReturnsZero() {
      assertEquals(0, DataComparer.BOOL_COMPARER.compare(null, null));
   }

   @Test
   void booleanComparerFirstNullReturnsNegative() {
      assertEquals(-1, DataComparer.BOOL_COMPARER.compare(null, Boolean.FALSE));
   }

   @Test
   void booleanComparerSecondNullReturnsPositive() {
      assertEquals(1, DataComparer.BOOL_COMPARER.compare(Boolean.FALSE, null));
   }

   @Test
   void numberComparerDistinguishesBigDecimalsAbove2Pow53() {
      BigDecimal a = new BigDecimal("9007199254740995");
      BigDecimal b = new BigDecimal("9007199254740996");
      assertTrue(DataComparer.NUM_COMPARER.compare(a, b) < 0);
      assertTrue(DataComparer.NUM_COMPARER.compare(b, a) > 0);
      assertEquals(0, DataComparer.NUM_COMPARER.compare(a, new BigDecimal("9007199254740995.0")));
   }

   @Test
   void numberComparerBigDecimalVersusLongIsExact() {
      assertTrue(DataComparer.NUM_COMPARER.compare(
         new BigDecimal("9007199254740993"), Long.valueOf(9007199254740992L)) > 0);
      assertTrue(DataComparer.NUM_COMPARER.compare(
         new BigDecimal("2.5"), Long.valueOf(2L)) > 0);
   }

   @Test
   void numberComparerBigIntegerAbove2Pow53() {
      assertTrue(DataComparer.NUM_COMPARER.compare(
         new BigInteger("9007199254740993"), new BigInteger("9007199254740994")) < 0);
   }

   private static int cmp(Object a, Object b) {
      return Integer.signum(DataComparer.NUM_COMPARER.compare(a, b));
   }

   /** Compares both argument orders; expected is the sign of a compared to b. */
   private static void assertBothOrders(int expected, Object a, Object b) {
      assertEquals(expected, cmp(a, b), a + " vs " + b);
      assertEquals(-expected, cmp(b, a), b + " vs " + a);
   }

   @Test
   void numberComparerLongVersusFractionalDoubleIsExact() {
      assertBothOrders(-1, 75L, 75.5);
      assertBothOrders(1, 75L, 74.5);
      assertBothOrders(1, -2L, -2.5);
      assertBothOrders(-1, -2L, -1.5);
      assertBothOrders(-1, 0L, 0.25);
      assertBothOrders(1, 0L, -0.25);
   }

   @Test
   void numberComparerLongVersusFractionalFloatIsExact() {
      assertBothOrders(-1, 75L, 75.5f);
      assertBothOrders(1, 75L, 74.5f);
      assertBothOrders(1, -2L, -2.5f);
      assertBothOrders(-1, -2L, -1.5f);
      // the float's own binary value, not its decimal text
      assertBothOrders(-1, 0L, 0.1f);
      assertBothOrders(1, 1L, 0.9f);
      assertNotEquals(0, cmp(Float.valueOf(0.1f), Double.valueOf(0.1)));
   }

   @Test
   void numberComparerLongVersusWholeValuedFloatingPointIsEqual() {
      assertBothOrders(0, 75L, 75.0);
      assertBothOrders(0, 75L, 75.0f);
      assertBothOrders(0, -2L, -2.0);
      assertBothOrders(0, 0L, 0.0);
      assertBothOrders(0, 0L, -0.0);
      assertBothOrders(0, 0L, -0.0f);
   }

   @Test
   void numberComparerLongVersusNonFiniteAndOutOfRangeDouble() {
      assertBothOrders(-1, Long.MAX_VALUE, Double.POSITIVE_INFINITY);
      assertBothOrders(1, Long.MIN_VALUE, Double.NEGATIVE_INFINITY);
      assertBothOrders(-1, 0L, Double.NaN);
      assertBothOrders(-1, Long.MAX_VALUE, Double.NaN);
      assertBothOrders(-1, 0L, Float.NaN);
      assertBothOrders(-1, Long.MAX_VALUE, 1e19);
      assertBothOrders(1, Long.MIN_VALUE, -1e19);
      assertBothOrders(-1, Long.MAX_VALUE, Float.POSITIVE_INFINITY);
   }

   @Test
   void numberComparerLongAbove2Pow53VersusRoundedDoubleKeepsDigitsApart() {
      long big = 9007199254740993L; // 2^53 + 1, not representable as a double
      assertBothOrders(1, big, 9007199254740992.0);
      assertBothOrders(0, 9007199254740992L, 9007199254740992.0);
      assertBothOrders(-1, 9007199254740991L, 9007199254740992.0);
   }

   @Test
   void numberComparerSmallIntegersVersusDoubleUnchanged() {
      assertBothOrders(-1, 75, 75.5);
      assertBothOrders(-1, (short) 75, 75.5);
      assertBothOrders(1, (byte) 76, 75.5);
      assertBothOrders(0, 75, 75.0);
      assertBothOrders(0, 75L, 75);
   }
}
