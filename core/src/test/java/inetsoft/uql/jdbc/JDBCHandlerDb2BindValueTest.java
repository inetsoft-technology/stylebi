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
package inetsoft.uql.jdbc;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83055: DB2 10.5 types a deferred parameter marker from the value bound to it, so a number
 * bound as text to a REAL or DOUBLE marker is compared in DECFLOAT and misses every value that is
 * not exact in binary (0.15, 0.1, 1/3). The number is bound with the setter of the type DB2
 * reports for the marker (what DB2 12.1 does itself); other markers keep the text bind.
 * The class of the result is the setter: Float = setFloat, Double = setDouble, String = setString.
 */
@Tag("core")
class JDBCHandlerDb2BindValueTest {
   @Test
   void floatOnRealMarkerIsBoundAsFloat() {
      for(float f : new float[] { -0.1f, 0.1f, 0.15f, 0.3333333f, 2.718f, 3.4E23f, 1.4E-23f,
                                  Float.MAX_VALUE, Float.MIN_NORMAL, 0f })
      {
         assertEquals(f, JDBCHandler.db2BindValue(f, Types.REAL), "Float " + f);
      }
   }

   @Test
   void doubleOnRealMarkerIsBoundAsItsFloat() {
      // the decimal text of a float, a widened float and a double that is neither (16777217)
      assertEquals(0.15f, JDBCHandler.db2BindValue(0.15, Types.REAL));
      assertEquals(0.3333333f, JDBCHandler.db2BindValue(0.3333333, Types.REAL));
      assertEquals(0.15f, JDBCHandler.db2BindValue((double) 0.15f, Types.REAL));
      assertEquals(16777216f, JDBCHandler.db2BindValue(16777217d, Types.REAL));
      assertEquals(3.4E23f, JDBCHandler.db2BindValue(3.4E23, Types.REAL));
   }

   @Test
   void bigDecimalOnRealMarkerIsBoundAsItsFloat() {
      assertEquals(0.15f, JDBCHandler.db2BindValue(new BigDecimal("0.15"), Types.REAL));
   }

   // DB2 rejects a subnormal REAL (SQLCODE -302) and a value beyond the REAL range has no float:
   // those keep the text bind, as before
   @Test
   void valueOutsideRealRangeKeepsTheTextBind() {
      assertEquals(JDBCHandler.db2NumberString(Float.MIN_VALUE),
                   JDBCHandler.db2BindValue(Float.MIN_VALUE, Types.REAL));
      assertEquals("1.0E-40", JDBCHandler.db2BindValue(1e-40, Types.REAL));
      assertEquals("1.0E39", JDBCHandler.db2BindValue(1e39, Types.REAL));
      assertEquals("1.0E-50", JDBCHandler.db2BindValue(1e-50, Types.REAL));
   }

   @Test
   void doubleOnDoubleMarkerIsBoundAsDouble() {
      for(double d : new double[] { 0.15, -0.1, 2.4999, 2.5001, 1.0 / 3, 2.0 / 3, 0.000001, 1e10 }) {
         assertEquals(d, JDBCHandler.db2BindValue(d, Types.DOUBLE), "Double " + d);
         assertEquals(d, JDBCHandler.db2BindValue(d, Types.FLOAT), "Double " + d);
      }
   }

   // the decimal the user typed, not the widened float (the rule of bug #82410)
   @Test
   void floatOnDoubleMarkerIsBoundAsItsDecimal() {
      assertEquals(0.15, JDBCHandler.db2BindValue(0.15f, Types.DOUBLE));
      assertEquals(0.3333333, JDBCHandler.db2BindValue(0.3333333f, Types.DOUBLE));
      assertEquals(Double.valueOf(Float.MIN_VALUE + ""),
                   JDBCHandler.db2BindValue(Float.MIN_VALUE, Types.DOUBLE));
   }

   @Test
   void bigDecimalOnDoubleMarkerIsBoundAsDouble() {
      assertEquals(2.4999, JDBCHandler.db2BindValue(new BigDecimal("2.4999"), Types.DOUBLE));
      assertEquals(9.007199254740992E15,
                   JDBCHandler.db2BindValue(new BigDecimal("9007199254740993"), Types.DOUBLE));
   }

   // DECFLOAT (reported as OTHER), DECIMAL, VARCHAR or an unknown marker keep the text bind
   @Test
   void otherMarkersKeepTheTextBind() {
      for(int type : new int[] { Types.OTHER, Types.DECIMAL, Types.NUMERIC, Types.VARCHAR,
                                 Types.CHAR, Types.NULL })
      {
         assertEquals("0.15", JDBCHandler.db2BindValue(0.15, type));
         assertEquals("3.699999988079071", JDBCHandler.db2BindValue(3.699999988079071, type));
         assertEquals(JDBCHandler.db2NumberString(0.15f), JDBCHandler.db2BindValue(0.15f, type));
         assertEquals(JDBCHandler.db2NumberString(new BigDecimal("2.4999")),
                      JDBCHandler.db2BindValue(new BigDecimal("2.4999"), type));
      }
   }

   @Test
   void nonFiniteDoubleAndIntegersAreUnchanged() {
      assertEquals(Double.NaN, JDBCHandler.db2BindValue(Double.NaN, Types.REAL));
      assertEquals(Double.POSITIVE_INFINITY,
                   JDBCHandler.db2BindValue(Double.POSITIVE_INFINITY, Types.DOUBLE));
      assertEquals(JDBCHandler.db2NumberString(5), JDBCHandler.db2BindValue(5, Types.REAL));
      assertEquals(JDBCHandler.db2NumberString(5L), JDBCHandler.db2BindValue(5L, Types.DOUBLE));
   }
}
