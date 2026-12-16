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

import java.sql.ParameterMetaData;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bugs #83883, #83951. On PostgreSQL and SQL Server a Double the database types as REAL (a worksheet expression such
 * as CAST(0.1 AS REAL)) is bound as the Float it is the text of; a double column, a value that
 * is not a Float's text and any other database keep the Double. No Spring bean is reached: the
 * helper is static and the parameter metadata is a stub.
 */
@Tag("core")
class JDBCHandlerDoubleRealBindTest {
   @Test
   void realParameterBindsFloat() {
      Object result = JDBCHandler.bindDoubleAsReal(0.1d, meta(Types.REAL), 1, true);
      assertEquals(Float.class, result.getClass());
      assertEquals(0.1f, result);
      assertEquals(2.718f, JDBCHandler.bindDoubleAsReal(2.718d, meta(Types.REAL), 1, true));
      assertEquals(-0.1f, JDBCHandler.bindDoubleAsReal(-0.1d, meta(Types.REAL), 1, true));
      // the exact widening of a float is not its shortest text, and as a double it already
      // equals the widened REAL, so it stays a Double
      Double exact = 2147483648d;
      assertSame(exact, JDBCHandler.bindDoubleAsReal(exact, meta(Types.REAL), 1, true));
   }

   @Test
   void doubleParameterKeepsDouble() {
      Double d = 0.1d;
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, meta(Types.DOUBLE), 1, true));
   }

   @Test
   void otherParameterTypesKeepDouble() {
      Double d = 0.1d;

      for(int type : new int[] { Types.FLOAT, Types.DECIMAL, Types.NUMERIC, Types.INTEGER,
                                 Types.BIGINT, Types.VARCHAR, Types.OTHER, Types.NULL })
      {
         assertSame(d, JDBCHandler.bindDoubleAsReal(d, meta(type), 1, true), "type " + type);
      }
   }

   @Test
   void databaseThatDoesNotWidenRealKeepsDouble() {
      Double d = 0.1d;
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, meta(Types.REAL), 1, false));
   }

   /**
    * Bug #83951. SQL Server widens a REAL operand the same way and reports REAL for the
    * parameter of every comparison operator, so the same bind applies to it (the flag is true).
    */
   @Test
   void sqlServerRealParameterBindsFloat() {
      for(double v : new double[] { 0.1d, -0.1d, 0.15d, 2.718d }) {
         Object result = JDBCHandler.bindDoubleAsReal(v, meta(Types.REAL), 2, true);
         assertEquals(Float.class, result.getClass(), "" + v);
         assertEquals(Float.valueOf(Float.toString((float) v)), result, "" + v);
      }

      // exactly representable values equal either way
      assertEquals(0.5f, JDBCHandler.bindDoubleAsReal(0.5d, meta(Types.REAL), 1, true));
      // a float or decimal column on SQL Server keeps the Double
      Double d = 0.1d;
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, meta(Types.FLOAT), 1, true));
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, meta(Types.DECIMAL), 1, true));
   }

   @Test
   void valueThatIsNotAFloatTextKeepsDouble() {
      // 123456789 is not the text of a float, 0.123456789012 neither
      Object[] values = { 123456789d, 0.123456789012d, 1.0E300, Double.NaN,
                          Double.POSITIVE_INFINITY };

      for(Object v : values) {
         assertSame(v, JDBCHandler.bindDoubleAsReal(v, meta(Types.REAL), 1, true), "" + v);
      }
   }

   @Test
   void nonDoubleValuesAndMissingMetadataUntouched() {
      Float f = 0.1f;
      Integer i = 5;
      assertSame(f, JDBCHandler.bindDoubleAsReal(f, meta(Types.REAL), 1, true));
      assertSame(i, JDBCHandler.bindDoubleAsReal(i, meta(Types.REAL), 1, true));
      assertNull(JDBCHandler.bindDoubleAsReal(null, meta(Types.REAL), 1, true));
      Double d = 0.1d;
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, null, 1, true));
   }

   @Test
   void metadataFailureKeepsDouble() {
      ParameterMetaData failing = (ParameterMetaData) java.lang.reflect.Proxy.newProxyInstance(
         getClass().getClassLoader(), new Class<?>[] { ParameterMetaData.class },
         (proxy, method, args) -> {
            throw new SQLFeatureNotSupportedException("no metadata");
         });
      Double d = 0.1d;
      assertSame(d, JDBCHandler.bindDoubleAsReal(d, failing, 1, true));
   }

   private static ParameterMetaData meta(int type) {
      return (ParameterMetaData) java.lang.reflect.Proxy.newProxyInstance(
         JDBCHandlerDoubleRealBindTest.class.getClassLoader(),
         new Class<?>[] { ParameterMetaData.class },
         (proxy, method, args) -> {
            if(method.getName().equals("getParameterType")) {
               return type;
            }

            throw new SQLFeatureNotSupportedException(method.getName());
         });
   }
}
