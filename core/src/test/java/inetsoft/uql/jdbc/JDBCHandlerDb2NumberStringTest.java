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

import inetsoft.test.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83008. DB2 binds a number as a string. Tool.toString tidies the binary round-off of a
 * computed double (0.1 + 0.2 to 0.3), but it also rewrote a legitimate decimal with a run of
 * six 0s or 9s in its fraction to a different number (1.9999999 to 2, 1.0000001 + a few ulps
 * to 1), so the point selected the wrong row.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class JDBCHandlerDb2NumberStringTest {
   private static final String[] RUNS = { "1.0000001", "1.9999999", "1.5000000123",
                                          "7.1000000001", "10.0000001", "0.9999999",
                                          "2.9999999", "3.4999999", "-1.9999999" };

   @Test
   void decimalWithRunOfZerosOrNinesIsBoundExactly() {
      for(String v : RUNS) {
         assertEquals(new BigDecimal(v), new BigDecimal(JDBCHandler.db2NumberString(
            Double.valueOf(v))), v);
         assertEquals(new BigDecimal(v), new BigDecimal(JDBCHandler.db2NumberString(
            new BigDecimal(v))), v);
      }
   }

   @Test
   void floatIsBoundByItsShortestText() {
      assertEquals(new BigDecimal("1.9999999"),
                   new BigDecimal(JDBCHandler.db2NumberString(Float.valueOf(1.9999999f))));
      assertEquals(new BigDecimal("0.1"),
                   new BigDecimal(JDBCHandler.db2NumberString(Float.valueOf(0.1f))));
   }

   @Test
   void roundOffAndOtherNumbersAreBoundAsBefore() {
      Object[] values = { 0.1 + 0.2, 0.1 + 0.7, 1.1 - 1.0, 3 * 1.1, 2.5, -2.5, 0.1, 2.0, 100.0,
                          1E-5, 1E20, 5, 5L, (short) 5, new BigDecimal("2.50"), new BigDecimal("3"),
                          Double.NaN, Double.POSITIVE_INFINITY, Float.NaN };

      for(Object v : values) {
         assertEquals(Tool.toString(v), JDBCHandler.db2NumberString(v), String.valueOf(v));
      }

      // the documented tidy of the round-off of a computed double
      assertEquals("0.3", JDBCHandler.db2NumberString(0.1 + 0.2));
   }

   @Test
   void boundTextSelectsOnlyThePointRowOfDecimalColumn() throws Exception {
      // Derby converts a string parameter to the column type like DB2 does: the stand-in for
      // the bind (the driver is on the test classpath, H2 is not)
      try(Connection conn = DriverManager.getConnection("jdbc:derby:memory:bug83008db2;create=true")) {
         try(Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE t(c DECIMAL(20,10))");
            st.execute("CREATE TABLE t2(c DECIMAL(10,2))");
            st.execute("INSERT INTO t2 VALUES (0.30), (0.31), (0.29)");
         }

         List<String> rows = new ArrayList<>(List.of(RUNS));
         rows.addAll(List.of("1.0000000", "1.0000002", "2.0000000", "1.5000000000",
                             "1.5000000124", "7.1000000000", "7.1000000002", "10.0000000",
                             "10.0000002", "1.9999998", "2.0000001"));

         try(PreparedStatement ins = conn.prepareStatement("INSERT INTO t VALUES (?)")) {
            for(String r : rows) {
               ins.setBigDecimal(1, new BigDecimal(r));
               ins.execute();
            }
         }

         for(String v : RUNS) {
            // the bounds of a point: BETWEEN value AND value
            String text = JDBCHandler.db2NumberString(Double.valueOf(v));
            List<BigDecimal> found = query(conn, "SELECT c FROM t WHERE c BETWEEN ? AND ?",
                                           text, text);
            assertEquals(1, found.size(), v + " " + found);
            assertEquals(0, new BigDecimal(v).compareTo(found.get(0)), v);
         }

         // the old bounds of the point 1.0000001 (+-16 ulps, tidied to '1.0000001' and '1') are an
         // empty range: shows what the test guards against
         assertEquals(0, query(conn, "SELECT c FROM t WHERE c BETWEEN ? AND ?",
                               Tool.toString(1.0000001 - Math.ulp(1.0000001) * 16),
                               Tool.toString(1.0000001 + Math.ulp(1.0000001) * 16)).size());

         // the round-off of a computed double is still tidied, it selects the 0.30 row
         String noise = JDBCHandler.db2NumberString(0.1 + 0.2);
         List<BigDecimal> found = query(conn, "SELECT c FROM t2 WHERE c = ?", noise);
         assertEquals(1, found.size());
         assertEquals(0, new BigDecimal("0.30").compareTo(found.get(0)));
      }
   }

   private static List<BigDecimal> query(Connection conn, String sql, String... params)
      throws SQLException
   {
      List<BigDecimal> result = new ArrayList<>();

      try(PreparedStatement ps = conn.prepareStatement(sql)) {
         for(int i = 0; i < params.length; i++) {
            ps.setString(i + 1, params[i]);
         }

         try(ResultSet rs = ps.executeQuery()) {
            while(rs.next()) {
               result.add(rs.getBigDecimal(1));
            }
         }
      }

      return result;
   }
}
