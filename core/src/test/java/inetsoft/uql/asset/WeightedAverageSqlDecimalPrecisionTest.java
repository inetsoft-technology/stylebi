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

package inetsoft.uql.asset;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.DataRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84667: a pushed-down weighted average over DECIMAL columns must keep its decimals. The
 * generated SQL promoted the operands with the exact literal 0.0, so on a database that derives
 * the scale of a DECIMAL quotient from its operands (Derby) the result was truncated to one
 * decimal (1798.9 instead of 1798.9553). The promotion must be to floating point.
 * <p>
 * Runs the generated SQL on embedded Derby against DECIMAL columns and compares each group with
 * the exact weighted average.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WeightedAverageSqlDecimalPrecisionTest {
   private static AggregateHelper helper() {
      return new AggregateHelper() {
         @Override
         public String getColumnString(DataRef column) {
            return null;
         }

         @Override
         public String getDBType() {
            return "derby";
         }

         @Override
         public String getAggregateFunction(String func) {
            return null;
         }
      };
   }

   // group -> rows of {price, quantity}
   private static final Map<Integer, double[][]> DATA = Map.of(
      1, new double[][] { { 10.00, 1 }, { 20.50, 3 } },
      2, new double[][] { { 1798.99, 7 }, { 12.35, 4999 }, { 0.07, 13 } });

   private static double exact(double[][] rows) {
      double num = 0, den = 0;

      for(double[] row : rows) {
         num += row[0] * row[1];
         den += row[1];
      }

      return num / den;
   }

   /**
    * @param query the select list expression, evaluated per group g.
    * @param sub   true to feed the expression with the per-row sub-aggregates (the products and
    *              the weights) instead of the raw columns.
    */
   private static Map<Integer, Double> run(String query, boolean sub) throws Exception {
      String url = "jdbc:derby:memory:b84667" + System.nanoTime() + ";create=true";
      Map<Integer, Double> result = new TreeMap<>();

      try(Connection conn = DriverManager.getConnection(url)) {
         try(Statement st = conn.createStatement()) {
            st.execute("create table obs(g int, price decimal(10,2), qty int, " +
                       "SumWTFormula_sw_sq decimal(20,2), Sum_sq int)");
         }

         try(PreparedStatement ps =
                conn.prepareStatement("insert into obs values(?,?,?,?,?)"))
         {
            for(Map.Entry<Integer, double[][]> e : DATA.entrySet()) {
               for(double[] row : e.getValue()) {
                  ps.setInt(1, e.getKey());
                  ps.setBigDecimal(2, new java.math.BigDecimal(row[0]).setScale(2,
                     java.math.RoundingMode.HALF_UP));
                  ps.setInt(3, (int) row[1]);
                  ps.setBigDecimal(4, new java.math.BigDecimal(row[0] * row[1]).setScale(2,
                     java.math.RoundingMode.HALF_UP));
                  ps.setInt(5, (int) row[1]);
                  ps.executeUpdate();
               }
            }
         }

         try(Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                "select g, " + query + " from obs group by g order by g"))
         {
            while(rs.next()) {
               result.put(rs.getInt(1), rs.getDouble(2));
            }
         }
      }

      return result;
   }

   @Test
   void expressionKeepsTheDecimalsOfDecimalColumns() throws Exception {
      String sql = AggregateFormula.WEIGHTED_AVG.getExpression("price", "qty", helper());
      Map<Integer, Double> result = run(sql, false);

      for(Map.Entry<Integer, double[][]> e : DATA.entrySet()) {
         assertEquals(exact(e.getValue()), result.get(e.getKey()), 1.0E-6, "group " + e.getKey());
      }
   }

   @Test
   void subExpressionKeepsTheDecimalsOfDecimalColumns() throws Exception {
      String sql = AggregateFormula.WEIGHTED_AVG.getExpressionSub("sw", "sq", helper());
      Map<Integer, Double> result = run(sql, true);

      for(Map.Entry<Integer, double[][]> e : DATA.entrySet()) {
         assertEquals(exact(e.getValue()), result.get(e.getKey()), 1.0E-6, "group " + e.getKey());
      }
   }
}
