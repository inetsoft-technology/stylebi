/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.uql.table;

import inetsoft.test.*;
import inetsoft.uql.Condition;
import inetsoft.uql.XCondition;
import inetsoft.uql.XTable;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #82378: an integral BigDecimal above 2^53 (an Oracle NUMBER or SQL Server numeric id) was
 * stored as a double, so neighbouring values were rounded to the same value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class XBDDoubleColumnTest {
   private static final long TWO_53 = 9007199254740992L;

   @Test
   void valuesAbove2Pow53KeepTheirExactValue() {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 4, (char) 20);
      XTableColumn current = column;

      for(long i = 1; i <= 5; i++) {
         XTableColumn replacement = current.addObject(new BigDecimal(TWO_53).add(BigDecimal.valueOf(i)));

         if(replacement != null) {
            current = replacement;
         }
      }

      for(int i = 0; i < 5; i++) {
         assertEquals(new BigDecimal(TWO_53 + i + 1), current.getObject(i));
      }
   }

   @Test
   void earlierSmallValuesAndNullsSurviveTheSwitchToExactObjects() {
      XTableColumn current = new XBDDoubleColumn((char) 4, (char) 20);
      XTableColumn[] holder = { current };
      add(holder, new BigDecimal("5"));
      add(holder, null);
      add(holder, new BigDecimal("1.5"));
      add(holder, new BigDecimal(TWO_53 + 1));

      assertNotSame(current, holder[0]);
      // the value the double blocks of the same column return
      assertEquals(5.0, holder[0].getObject(0));
      assertNull(holder[0].getObject(1));
      assertEquals(1.5, holder[0].getObject(2));
      assertEquals(new BigDecimal(TWO_53 + 1), holder[0].getObject(3));
   }

   @Test
   void normalValuesStayInTheDoubleColumn() {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 10, (char) 20);

      // integral, within 2^53, fractional, negative, fractional with many fraction digits, and
      // the largest long below 2^53 (2^53 itself is an exact object, bug #83522)
      assertNull(column.addObject(new BigDecimal("12345")));
      assertNull(column.addObject(new BigDecimal("-7")));
      assertNull(column.addObject(new BigDecimal("1.25")));
      assertNull(column.addObject(new BigDecimal("0.1")));
      assertNull(column.addObject(new BigDecimal("123456789.123456789")));
      // a 16 digit fraction a double holds exactly stays a double (84769)
      assertNull(column.addObject(new BigDecimal("1234567890123456.5")));
      assertNull(column.addObject(new BigDecimal(TWO_53 - 1)));
      assertNull(column.addObject(Long.valueOf(42L)));
      assertNull(column.addObject(Double.valueOf(2.5)));
      assertNull(column.addObject(null));

      assertEquals(12345.0, column.getDouble(0));
      assertEquals(-7.0, column.getDouble(1));
      assertEquals(1234567890123456.5, column.getDouble(5));
      assertEquals(TWO_53 - 1, column.getLong(6));
      assertEquals(42L, column.getLong(7));
      assertEquals(2.5, column.getDouble(8));
      assertNull(column.getObject(9));
   }

   /**
    * Bug #83522: a double 2^53 is also the rounding of 2^53+1, so an in-memory equality against
    * a Long 2^53+1 matched the 2^53 rows too. +-2^53 is an exact object like larger values.
    */
   @Test
   void twoPow53IsAnExactObjectNotADouble() {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 4, (char) 20);
      assertNotNull(column.addObject(new BigDecimal(TWO_53)));
      assertNotNull(new XBDDoubleColumn((char) 4, (char) 20).addObject(new BigDecimal(-TWO_53)));
   }

   @Test
   void justBelowTwoPow53StaysADouble() {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 4, (char) 20);
      assertNull(column.addObject(new BigDecimal(TWO_53 - 1)));
      assertNull(column.addObject(new BigDecimal(-(TWO_53 - 1))));
      assertEquals(Double.valueOf(TWO_53 - 1), column.getObject(0));
   }

   @Test
   void equalityAgainstALongNeighbourOfTwoPow53MatchesOnlyThatRow() {
      long[] data = { TWO_53, TWO_53, TWO_53 + 1, TWO_53 + 2, TWO_53 };
      XTableColumn[] holder = { new XBDDoubleColumn((char) 4, (char) 20) };

      for(long v : data) {
         add(holder, new BigDecimal(v));
      }

      for(String type : new String[] { XSchema.LONG, XSchema.DOUBLE, XSchema.DECIMAL }) {
         assertEquals("00100", matches(holder[0], data.length, type, Long.valueOf(TWO_53 + 1)));
         assertEquals("00100", matches(holder[0], data.length, type, new BigDecimal(TWO_53 + 1)));
         assertEquals("00100",
                      matches(holder[0], data.length, type, Long.toString(TWO_53 + 1)));
         assertEquals("11001", matches(holder[0], data.length, type, Long.valueOf(TWO_53)));
      }
   }

   @Test
   void negativeTwoPow53NeighbourMatchesOnlyThatRow() {
      long[] data = { -TWO_53, -TWO_53 - 1, -TWO_53 - 2, -TWO_53 };
      XTableColumn[] holder = { new XBDDoubleColumn((char) 4, (char) 20) };

      for(long v : data) {
         add(holder, new BigDecimal(v));
      }

      assertEquals("0100", matches(holder[0], data.length, XSchema.LONG,
                                   Long.valueOf(-TWO_53 - 1)));
      assertEquals("0100", matches(holder[0], data.length, XSchema.DECIMAL,
                                   new BigDecimal(-TWO_53 - 1)));
   }

   private static String matches(XTableColumn column, int rows, String type, Object value) {
      Condition condition = new Condition(type);
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(value);
      StringBuilder sb = new StringBuilder();

      for(int i = 0; i < rows; i++) {
         sb.append(condition.evaluate(column.getObject(i)) ? 1 : 0);
      }

      return sb.toString();
   }

   @Test
   void rebuiltRowsKeepTheScaleOfTheColumn() {
      // 5.00, 5.00, big, 5.00 must stay equal to each other, and to the Double 5.0 a block
      // without a big value returns (bug #82378: the crosstab split 5.00 into two headers)
      XTableColumn[] holder = { new XBDDoubleColumn((char) 4, (char) 20) };
      add(holder, new BigDecimal("5.00"));
      add(holder, new BigDecimal("5.00"));
      add(holder, new BigDecimal("9007199254740993.00"));
      add(holder, new BigDecimal("5.00"));

      assertEquals(holder[0].getObject(0), holder[0].getObject(1));
      assertEquals(holder[0].getObject(0), holder[0].getObject(3));
      assertEquals(5.0, holder[0].getObject(3));
      assertEquals(new BigDecimal("9007199254740993.00"), holder[0].getObject(2));
   }

   @Test
   void rebuiltPowerOfTwoStaysExact() {
      XTableColumn[] holder = { new XBDDoubleColumn((char) 4, (char) 20) };
      add(holder, new BigDecimal(1L << 60));
      add(holder, new BigDecimal((1L << 60) + 1));

      assertEquals(new BigDecimal(1L << 60), holder[0].getObject(0));
      assertEquals(new BigDecimal((1L << 60) + 1), holder[0].getObject(1));
   }

   @Test
   void exactlyRepresentableBigValueIsAnObjectToo() {
      // 2^60 is above 2^53 and a double holds it exactly, but a double shows it as
      // 1152921504606847000, and a block that holds its neighbour as an object would return
      // another class for it, so it is exact everywhere
      XBDDoubleColumn column = new XBDDoubleColumn((char) 4, (char) 20);
      XTableColumn replacement = column.addObject(new BigDecimal(1L << 60));
      assertNotNull(replacement);
      assertEquals(new BigDecimal(1L << 60), replacement.getObject(0));
   }

   /**
    * A value on both sides of the switch is one group key: the object block returns what a
    * double block returns for it (a Double 2 and a BigDecimal 2.00 are different keys).
    */
   @Test
   void switchedBlockReturnsTheSameKeysAsADoubleBlock() {
      XBDDoubleColumn plain = new XBDDoubleColumn((char) 4, (char) 20);
      XTableColumn[] holder = { new XBDDoubleColumn((char) 4, (char) 20) };

      for(String v : new String[] { "0.00", "1.00", "2.00" }) {
         assertNull(plain.addObject(new BigDecimal(v)));
         add(holder, new BigDecimal(v));
      }

      add(holder, new BigDecimal("9007199254740993.00"));

      // rows added after the switch too
      for(String v : new String[] { "0.00", "1.00", "2.00" }) {
         add(holder, new BigDecimal(v));
      }

      for(int i = 0; i < 3; i++) {
         assertEquals(plain.getObject(i), holder[0].getObject(i));
         assertEquals(plain.getObject(i), holder[0].getObject(4 + i));
      }

      assertEquals(new BigDecimal("9007199254740993.00"), holder[0].getObject(3));
   }

   @Test
   void switchedWholeNumberBlockReturnsLongLikeADoubleBlock() {
      XBDDoubleColumn plain = new XBDDoubleColumn((char) 4, (char) 20);
      XBDDoubleColumn first = new XBDDoubleColumn((char) 4, (char) 20);
      // a column the loader found to hold whole numbers only
      plain.setLong(true);
      first.setLong(true);
      XTableColumn[] holder = { first };

      for(String v : new String[] { "0", "7" }) {
         assertNull(plain.addObject(new BigDecimal(v)));
         add(holder, new BigDecimal(v));
      }

      add(holder, new BigDecimal(TWO_53 + 1));
      add(holder, new BigDecimal("7"));

      assertEquals(plain.getObject(1), holder[0].getObject(1));
      assertEquals(plain.getObject(1), holder[0].getObject(3));
      assertEquals(7L, holder[0].getObject(3));
   }

   @Test
   void wholeValueStaysOneKeyAfterAFractionalValueArrivesInARebuiltColumn() {
      XBDDoubleColumn first = new XBDDoubleColumn((char) 4, (char) 20);
      first.setLong(true);
      XTableColumn[] holder = { first };
      add(holder, new BigDecimal("7"));
      add(holder, new BigDecimal(TWO_53 + 1));
      add(holder, new BigDecimal("1.5"));
      add(holder, new BigDecimal("7"));
      add(holder, new BigDecimal("7.00"));

      assertEquals(7L, holder[0].getObject(0));
      assertEquals(7L, holder[0].getObject(3));
      assertEquals(7L, holder[0].getObject(4));
      assertEquals(1.5, holder[0].getObject(2));
   }

   @Test
   void tableKeepsExactValuesAndOtherRowsAcrossAnObjectColumn() {
      assumeTrue(XBDDoubleColumn.isRecommended());

      XSwappableTable table = new XSwappableTable(2, true);
      table.addRow(new Object[] { "ID", "BIG" });

      for(int i = 1; i <= 6; i++) {
         table.addRow(new Object[] { new BigDecimal(i), new BigDecimal(TWO_53).add(new BigDecimal(i)) });
      }

      table.complete();
      assertCol(table);
   }

   /**
    * The worksheet crosstab over more than one block showed 2.00 twice, once from a block
    * without a big value (Double) and once from the block with it (BigDecimal 2.00).
    */
   @Test
   void sameValueIsOneKeyInEveryBlockOfATable() {
      assumeTrue(XBDDoubleColumn.isRecommended());

      XSwappableTable table = new XSwappableTable(2, true);
      table.addRow(new Object[] { "V" });
      String[] values = { "0.00", "1.00", "2.00", "0.00", "1.00", "2.00", "9007199254740993.00",
                          "2.00", "1.00" };

      for(String v : values) {
         table.addRow(new Object[] { new BigDecimal(v) });
      }

      table.complete();
      java.util.Set<Object> keys = new java.util.HashSet<>();

      for(int i = 1; i <= values.length; i++) {
         keys.add(table.getObject(i, 0));
      }

      assertEquals(4, keys.size(), keys.toString());
   }

   private static void assertCol(XTable table) {
      for(int i = 1; i <= 6; i++) {
         assertEquals(0, new BigDecimal(i).compareTo(new BigDecimal(table.getObject(i, 0).toString())));
         assertEquals(new BigDecimal(TWO_53 + i), table.getObject(i, 1));
      }
   }

   // Bug #82977: toDouble wrapped the unscaled value through BigInteger.longValue()

   private static double stored(BigDecimal bd) {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 2, (char) 2);
      assertNull(column.addObject(bd));
      return column.getDouble(0);
   }

   private static Object exact(BigDecimal bd) {
      XTableColumn replacement = new XBDDoubleColumn((char) 2, (char) 2).addObject(bd);
      assertNotNull(replacement);
      return replacement.getObject(0);
   }

   /**
    * Bug #84769: a fraction with 16 or more integer digits that a double does not hold exactly
    * (9007199254740991.5 is below 2^53 but still needs a fraction of .5) is an exact object,
    * so the neighbouring values stay different.
    */
   @Test
   void fractionalValueThatADoubleCannotHoldIsExact() {
      for(String text : new String[] {
         "9007199254740991.5", "9007199254740992.5", "9007199254740994.5",
         "9007199254740992.8333", "123456789012345678.5", "-9007199254740994.5" })
      {
         BigDecimal bd = new BigDecimal(text);
         assertEquals(bd, exact(bd));
      }
   }

   @Test
   void fractionalValueADoubleHoldsExactlyStaysADouble() {
      assertEquals(1234567890123456.5, stored(new BigDecimal("1234567890123456.5")));
      assertEquals(2251799813685248.5, stored(new BigDecimal("2251799813685248.5")));
      assertEquals(-2251799813685248.5, stored(new BigDecimal("-2251799813685248.50")));
   }

   /** The earlier values of a column are kept when an exact fraction arrives. */
   @Test
   void exactFractionAfterSmallValuesKeepsEarlierValues() {
      XBDDoubleColumn column = new XBDDoubleColumn((char) 4, (char) 4);
      assertNull(column.addObject(new BigDecimal("5.5")));
      assertNull(column.addObject(new BigDecimal("0.1")));
      XTableColumn replacement = column.addObject(new BigDecimal("9007199254740991.5"));
      assertNotNull(replacement);
      assertEquals(5.5, replacement.getObject(0));
      assertEquals(0.1, replacement.getObject(1));
      assertEquals(new BigDecimal("9007199254740991.5"), replacement.getObject(2));
      replacement.addObject(new BigDecimal("9007199254740992.5"));
      assertEquals(new BigDecimal("9007199254740992.5"), replacement.getObject(3));
   }

   /** Ordinary decimals keep the double conversion, whatever their number of fraction digits. */
   @Test
   void ordinaryDecimalsAreUnchanged() {
      assertEquals(5.5, stored(new BigDecimal("5.5")));
      assertEquals(0.1, stored(new BigDecimal("0.1")));
      assertEquals(123.45, stored(new BigDecimal("123.45")));
      assertEquals(0.30000000000000004, stored(new BigDecimal("0.30000000000000004")));
      assertEquals(123456789.123456789, stored(new BigDecimal("123456789.123456789")));
      // 15 integer digits keep the previous long arithmetic result (rounded to 1.0E15)
      assertEquals(1.0E15, stored(new BigDecimal("999999999999999.9")));
      // more than 15 significant digits but a short integer part keeps the long arithmetic
      // result, which is not always the nearest double (DECIMAL(16,8))
      assertEquals(1.0E8, stored(new BigDecimal("99999999.99999999")));
   }

   @Test
   void integralValuesBeyondLongRangeAreNotWrapped() {
      // above 2^53 a value is an exact object: it must not wrap through longValue() either
      BigDecimal p70 = new BigDecimal(java.math.BigInteger.ONE.shiftLeft(70));
      assertEquals(p70, exact(p70));
      assertEquals(p70.negate(), exact(p70.negate()));
      // 2^63 needs 64 bits and used to wrap to Long.MIN_VALUE
      BigDecimal p63 = new BigDecimal(java.math.BigInteger.ONE.shiftLeft(63));
      assertEquals(p63, exact(p63));
   }

   @Test
   void longMinValueIsExact() {
      assertEquals(new BigDecimal(Long.MIN_VALUE), exact(new BigDecimal(Long.MIN_VALUE)));
   }

   @Test
   void inexactLongMaxValueBecomesObjectColumn() {
      BigDecimal max = new BigDecimal(Long.MAX_VALUE);
      XTableColumn replacement = new XBDDoubleColumn((char) 2, (char) 2).addObject(max);
      assertNotNull(replacement);
      assertEquals(max, replacement.getObject(0));
   }

   @Test
   void inRangeValuesAreBitIdenticalToTheLongArithmetic() {
      assertEquals(1.0 / 10.0, stored(new BigDecimal("0.1")));
      assertEquals(123456 / 1000.0, stored(new BigDecimal("123.456")));
      assertEquals(5 * 1000.0, stored(new BigDecimal("5E+3")));
      // a fraction of 16 or more integer digits is converted once, not through a long (84769)
      assertEquals(1234567890123456.5, stored(new BigDecimal("1234567890123456.5")));
   }

   @Test
   void largeScalesStillUseDoubleValue() {
      BigDecimal a = new BigDecimal("1E+12");
      BigDecimal b = new BigDecimal("1.2345678901E-3");
      assertEquals(a.doubleValue(), stored(a));
      assertEquals(b.doubleValue(), stored(b));
   }

   private static void add(XTableColumn[] holder, Object value) {
      XTableColumn replacement = holder[0].addObject(value);

      if(replacement != null) {
         holder[0] = replacement;
      }
   }
}
