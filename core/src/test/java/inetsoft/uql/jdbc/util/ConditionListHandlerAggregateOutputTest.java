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
 * Bug #83922: the output of a mirrored aggregate (marked by PreAssetQuery) is compared with a
 * Double value in double space on the databases that have the cast (Oracle, Derby, H2, DB2),
 * also for a Double of 2^53 or more, which is then bound as the Double, not as its exact
 * decimal. The other databases (PostgreSQL, SQL Server, MySQL) and the other values are not
 * changed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerAggregateOutputTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerAggregateOutputTest {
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

   /** Marks the field the way PreAssetQuery marks the output of a mirrored aggregate. */
   private static final class AggregateMarking extends ConditionListHandler {
      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field, VariableTable vars) {
         field.setCompareAsDouble(true);
         field.setAggregateOutput(true);
         return super.createCondNode(cond, field, vars);
      }
   }

   private static JDBCDataSource dataSource(String driver, String url, String product) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83922-" + product);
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
      sql.setWhere(new AggregateMarking().createXFilterNode(list, sql, vars));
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

   // strict operators keep the cast alone (bug #84132: no OR branch for them)
   @ParameterizedTest
   @ValueSource(ints = { XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void fractionalDoubleIsCastOnOracle(int op) throws Exception {
      Result result = build(oracle(), op, 23.11111111111111);

      assertEquals(List.of(23.11111111111111), result.binds);
      assertTrue(result.isCast(), result.text);
   }

   // bug #84132: "=" is the plain comparison bound as a decimal, OR the cast with the Double
   @Test
   void fractionalDoubleIsPlainDecimalOrCastOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.EQUAL_TO, 23.11111111111111);

      assertEquals(List.of(new BigDecimal("23.11111111111111"), 23.11111111111111), result.binds);
      assertTrue(result.isCast(), result.text);
      assertTrue(result.text.toUpperCase().contains(" OR "), result.text);
   }

   @ParameterizedTest
   @ValueSource(ints = { XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void bigDoubleIsCastAndBoundAsTheDoubleOnOracle(int op) throws Exception {
      Result result = build(oracle(), op, 9007199254740992.0);

      assertEquals(List.of(9007199254740992.0), result.binds);
      assertTrue(result.isCast(), result.text);
   }

   @Test
   void bigDoubleOfEqualsIsExactDecimalOrCastOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.EQUAL_TO, 9007199254740992.0);

      assertEquals(List.of(new BigDecimal("9007199254740992"), 9007199254740992.0), result.binds);
      assertTrue(result.isCast(), result.text);
   }

   @Test
   void bigDoubleOfAOneOfIsCastAndBoundAsTheDoubleOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.ONE_OF, 1.152921504606847E18);

      assertEquals(List.of(new BigDecimal("1152921504606846976"), 1.152921504606847E18),
                   result.binds);
      assertTrue(result.isCast(), result.text);
   }

   @Test
   void betweenIsCastOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.BETWEEN, 0.5, 9007199254740992.0);

      assertEquals(List.of(new BigDecimal("0.5"), new BigDecimal("9007199254740992"), 0.5,
                           9007199254740992.0), result.binds);
      assertTrue(result.isCast(), result.text);
   }

   // a Float (REAL aggregate), a BigDecimal (an exact whole decimal) and an Integer (COUNT)
   // keep the uncast comparison
   @Test
   void otherValuesStayUncastOnOracle() throws Exception {
      Result result = build(oracle(), XCondition.EQUAL_TO, 0.1f);
      assertFalse(result.isCast(), result.text);

      result = build(oracle(), XCondition.EQUAL_TO, new BigDecimal("9007199254740993"));
      assertEquals(List.of(new BigDecimal("9007199254740993")), result.binds);
      assertFalse(result.isCast(), result.text);

      result = build(oracle(), XCondition.EQUAL_TO, 5);
      assertFalse(result.isCast(), result.text);
   }

   // the databases without the cast are unchanged: no cast, a big Double bound as its exact
   // decimal, a small Double as is
   @Test
   void databasesWithoutTheCastAreUnchanged() throws Exception {
      for(JDBCDataSource ds : new JDBCDataSource[] { postgreSql(), sqlServer() }) {
         Result result = build(ds, XCondition.EQUAL_TO, 23.11111111111111);
         assertEquals(List.of(23.11111111111111), result.binds, ds.getName());
         assertFalse(result.isCast(), result.text);

         result = build(ds, XCondition.EQUAL_TO, 9007199254740992.0);
         assertEquals(List.of(new BigDecimal("9007199254740992")), result.binds, ds.getName());
         assertFalse(result.isCast(), result.text);
      }
   }

   // MySQL and MariaDB: the plain comparison stays, the text of the value is added as an OR
   // branch with its own binds (the 2^53 Double stays the exact decimal in the plain branch)
   @Test
   void mySqlHasThePlainAndTheTextBranch() throws Exception {
      Result result = build(mySql(), XCondition.EQUAL_TO, 23.11111111111111);
      assertEquals(List.of(23.11111111111111, 23.11111111111111), result.binds, result.text);
      assertTrue(result.text.contains("AS CHAR)+0e0)"), result.text);
      assertTrue(result.text.toLowerCase().contains(" or "), result.text);
      assertFalse(result.text.contains("AS DOUBLE"), result.text);

      result = build(mySql(), XCondition.EQUAL_TO, 9007199254740992.0);
      assertEquals(List.of(new BigDecimal("9007199254740992"), 9007199254740992.0), result.binds,
                   result.text);

      // a strict range is the plain comparison as before
      result = build(mySql(), XCondition.LESS_THAN, 23.11111111111111);
      assertEquals(List.of(23.11111111111111), result.binds, result.text);
      assertFalse(result.isCast(), result.text);
   }
}
