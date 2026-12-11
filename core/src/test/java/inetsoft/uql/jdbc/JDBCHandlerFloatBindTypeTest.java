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
import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83221. A Float SQL-text variable is bound by the type the database reports for the
 * parameter: REAL keeps the Float, NUMERIC/DECIMAL/DOUBLE/FLOAT get the typed decimal.
 * No Spring bean is reached: the helper is static and the Derby database is in memory.
 */
@Tag("core")
class JDBCHandlerFloatBindTypeTest {
   private static final Float F = 0.15f;

   @Test
   void realKeepsFloat() {
      assertSame(F, JDBCHandler.bindFloatByParameterType(F, Types.REAL, "java.lang.Float"));
   }

   @Test
   void decimalFamilyBindsTypedDecimal() {
      for(int type : new int[] { Types.DECIMAL, Types.NUMERIC, Types.DOUBLE, Types.FLOAT }) {
         Object result = JDBCHandler.bindFloatByParameterType(F, type, null);
         assertEquals(new BigDecimal("0.15"), result, "type " + type);
         assertEquals("0.15", ((BigDecimal) result).toPlainString());
      }
   }

   @Test
   void otherTypesKeepFloat() {
      for(int type : new int[] { Types.INTEGER, Types.VARCHAR, Types.OTHER, Types.BIGINT,
                                 Types.NULL, Types.CHAR, Types.TIMESTAMP })
      {
         assertSame(F, JDBCHandler.bindFloatByParameterType(F, type, null), "type " + type);
      }
   }

   @Test
   void postgresMoneyKeepsFloat() {
      assertSame(F, JDBCHandler.bindFloatByParameterType(
         F, Types.DOUBLE, "org.postgresql.util.PGmoney"));
   }

   @Test
   void integralAndNonFiniteFloatKeepFloat() {
      Float[] values = { 3f, Float.NaN, Float.POSITIVE_INFINITY };

      for(Float v : values) {
         assertSame(v, JDBCHandler.bindFloatByParameterType(v, Types.NUMERIC, null));
      }
   }

   @Test
   void nonFloatValuesUntouched() {
      Object[] values = { 0.15d, new BigDecimal("0.15"), 7, "x", null };

      for(Object v : values) {
         assertSame(v, JDBCHandler.bindFloatByParameterType(v, Types.NUMERIC, null));
      }
   }

   @Test
   void metadataFailureFallsBackToFloat() throws Exception {
      assertSame(F, JDBCHandler.bindFloat(F, null, 1));

      ParameterMetaData failing = (ParameterMetaData) java.lang.reflect.Proxy.newProxyInstance(
         getClass().getClassLoader(), new Class<?>[] { ParameterMetaData.class },
         (proxy, method, args) -> {
            throw new SQLFeatureNotSupportedException("no metadata");
         });

      assertSame(F, JDBCHandler.bindFloat(F, failing, 1));
   }

   @Test
   void derbyThroughRealParameterMetaData() throws Exception {
      try(Connection conn = DriverManager.getConnection("jdbc:derby:memory:b83221;create=true")) {
         try(Statement st = conn.createStatement()) {
            st.execute("create table t(n numeric(3,2), d double, r real)");
            st.execute("insert into t values (0.15, 0.15, 0.15)");
         }

         assertEquals(1, count(conn, "n"), "numeric");
         assertEquals(1, count(conn, "d"), "double");
         assertEquals(1, count(conn, "r"), "real");
      }
   }

   private int count(Connection conn, String column) throws SQLException {
      try(PreparedStatement ps = conn.prepareStatement(
         "select count(*) from t where " + column + " = ?"))
      {
         Object val = JDBCHandler.bindFloat(F, ps.getParameterMetaData(), 1);
         ps.setObject(1, val);

         try(ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
         }
      }
   }
}
