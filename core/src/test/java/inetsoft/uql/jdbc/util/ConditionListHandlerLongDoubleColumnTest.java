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
package inetsoft.uql.jdbc.util;

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85425: a column of a free SQL query typed double (marked by PreAssetQuery) can be a
 * high-scale decimal on the database (DECIMAL(12,4) / 3 is DECIMAL(31,23)). A Double of 16 or
 * more significant digits (0.3333333333333333) is compared with it in double space on the
 * databases that have the cast (Derby, DB2, Oracle, MySQL); a shorter Double, a BigDecimal and
 * the other values keep the plain comparison.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerLongDoubleColumnTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerLongDoubleColumnTest {
   @Configuration
   static class Cfg {
      @Bean
      XRepository repository() {
         return Mockito.mock(XRepository.class);
      }

      @Bean
      inetsoft.uql.service.DataSourceRegistry dataSourceRegistry() {
         return Mockito.mock(inetsoft.uql.service.DataSourceRegistry.class);
      }
   }

   /** Marks the field the way PreAssetQuery marks a free SQL query column typed double. */
   private static final class ColumnMarking extends ConditionListHandler {
      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field, VariableTable vars) {
         field.setCompareLongDoubleAsDouble(true);
         return super.createCondNode(cond, field, vars);
      }
   }

   private static JDBCDataSource dataSource(String driver, String url, String product) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug85425-" + product);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
   }

   private static JDBCDataSource oracle() {
      return dataSource("oracle.jdbc.OracleDriver", "jdbc:oracle:thin:@localhost:1521:XE",
                        "oracle");
   }

   private static JDBCDataSource sqlServer() {
      return dataSource("com.microsoft.sqlserver.jdbc.SQLServerDriver",
                        "jdbc:sqlserver://localhost:1433", "sqlserver");
   }

   private static JDBCDataSource postgreSql() {
      return dataSource("org.postgresql.Driver", "jdbc:postgresql://localhost:5432/db",
                        "postgresql");
   }

   private static JDBCDataSource mySql() {
      return dataSource("com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost:3306/db",
                        "mysql");
   }

   private static JDBCDataSource derby() {
      return dataSource("org.apache.derby.jdbc.EmbeddedDriver", "jdbc:derby:memory:x", "derby");
   }

   private static JDBCDataSource db2() {
      return dataSource("com.ibm.db2.jcc.DB2Driver", "jdbc:db2://localhost:50000/db", "db2");
   }

   private static final class Result {
      final List<Object> binds = new ArrayList<>();
      String text;

      boolean isCast() {
         String upper = text.toUpperCase();
         return upper.contains("CAST(") || upper.contains("BINARY_DOUBLE");
      }
   }

   private static Result build(JDBCDataSource ds, int op, Object... values) throws Exception {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v from t");
         sql.wait();
      }

      Condition cond = new Condition("double");
      cond.setOperation(op);

      for(Object value : values) {
         cond.addValue(value);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("t", "v"), cond, 0));
      VariableTable vars = new VariableTable();
      sql.setWhere(new ColumnMarking().createXFilterNode(list, sql, vars));
      sql.clearSQLString();
      Result result = new Result();
      result.text = sql.getSQLString();
      java.util.regex.Matcher m =
         java.util.regex.Pattern.compile("\\$\\(([^)]+)\\)").matcher(result.text);

      while(m.find()) {
         result.binds.add(vars.get(m.group(1)));
      }

      return result;
   }

   private static final double LONG = 0.3333333333333333;
   private static final double SHORT = 2.5001;

   @Test
   void longDoubleIsCastOnDerby() throws Exception {
      for(int op : new int[] { XCondition.EQUAL_TO, XCondition.BETWEEN, XCondition.ONE_OF }) {
         Result result = build(derby(), op, op == XCondition.BETWEEN ? new Object[] { LONG, LONG }
                               : new Object[] { LONG });
         assertTrue(result.text.toUpperCase().contains("AS DOUBLE)"), result.text);
         assertEquals(LONG, result.binds.get(0), result.text);
      }
   }

   @Test
   void longDoubleIsCastThroughDecfloatOnDb2() throws Exception {
      Result result = build(db2(), XCondition.EQUAL_TO, LONG);

      assertTrue(result.text.toUpperCase().contains("DECFLOAT"), result.text);
      assertTrue(result.isCast(), result.text);
   }

   @Test
   void longDoubleIsCastOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.BETWEEN, LONG, LONG);

      assertTrue(result.text.toUpperCase().contains("BINARY_DOUBLE"), result.text);
   }

   @Test
   void longDoubleIsAnOrBranchOnMySql() throws Exception {
      Result result = build(mySql(), XCondition.EQUAL_TO, LONG);

      assertTrue(result.text.contains("AS CHAR)+0e0)"), result.text);
      assertTrue(result.text.toLowerCase().contains(" or "), result.text);
   }

   @Test
   void oneOfIsCastWhenAnyElementIsLong() throws Exception {
      Result result = build(derby(), XCondition.ONE_OF, SHORT, LONG);

      assertTrue(result.isCast(), result.text);
   }

   @Test
   void shortDoubleIsNotCast() throws Exception {
      for(JDBCDataSource ds : List.of(derby(), db2(), oracle(), mySql())) {
         for(int op : new int[] { XCondition.EQUAL_TO, XCondition.GREATER_THAN }) {
            Result result = build(ds, op, SHORT);
            assertFalse(result.isCast(), ds.getName() + " " + result.text);
            assertEquals(1, result.binds.size(), result.text);
         }

         Result between = build(ds, XCondition.BETWEEN, 2.4999, 2.5001);
         assertFalse(between.isCast(), ds.getName() + " " + between.text);
         assertFalse(build(ds, XCondition.ONE_OF, 2.4999, 2.5, 1.0).isCast());
      }
   }

   @Test
   void nonDoubleValuesAreNotCast() throws Exception {
      for(JDBCDataSource ds : List.of(derby(), db2(), oracle(), mySql())) {
         assertFalse(build(ds, XCondition.EQUAL_TO, new BigDecimal("0.3333333333333333"))
                        .isCast(), ds.getName());
         assertFalse(build(ds, XCondition.EQUAL_TO, 0.33333334f).isCast(), ds.getName());
         // a Double of 2^53 or more is bound as its exact decimal
         assertFalse(build(ds, XCondition.EQUAL_TO, 9007199254740992.0).isCast(), ds.getName());
      }
   }

   @Test
   void postgreSqlAndSqlServerAreNotChanged() throws Exception {
      assertFalse(build(postgreSql(), XCondition.EQUAL_TO, LONG).isCast());
      assertFalse(build(sqlServer(), XCondition.BETWEEN, LONG, LONG).isCast());
   }

   @Test
   void flagIsIgnoredWhenTheSqlTypeIsSet() throws Exception {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(derby());
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v from t");
         sql.wait();
      }

      Condition cond = new Condition("double");
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(LONG);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("t", "v"), cond, 0));
      sql.setWhere(new ConditionListHandler() {
         @Override
         protected XFilterNode createCondNode(Condition c, XExpression field, VariableTable vars) {
            field.setCompareLongDoubleAsDouble(true);
            field.setSqlType(java.sql.Types.DECIMAL);
            return super.createCondNode(c, field, vars);
         }
      }.createXFilterNode(list, sql, new VariableTable()));
      sql.clearSQLString();

      assertFalse(sql.getSQLString().toUpperCase().contains("CAST("), sql.getSQLString());
   }
}
