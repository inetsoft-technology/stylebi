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
 * Bug #83027: a Double of 2^53 or more (a selection tree node or list item, written as exponent
 * text) compared with a worksheet expression column that has no sql type selected the neighbour
 * 2^53+1 too: the database compares the Double parameter in double space, and since Bug #83008
 * the expression is cast to double on Oracle, Derby, H2 and DB2. Such a value is bound as its
 * exact decimal and the expression is not cast; a small Double still gets the #83008 cast.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerExactBigExpressionTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerExactBigExpressionTest {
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

   /** Marks the field the way PreAssetQuery marks a worksheet expression column of type double. */
   private static final class ExpressionMarking extends ConditionListHandler {
      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field, VariableTable vars) {
         field.setCompareAsDouble(true);
         return super.createCondNode(cond, field, vars);
      }
   }

   private static JDBCDataSource dataSource(String driver, String url, String product) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83027-" + product);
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

   private static final class Result {
      final List<Object> binds = new ArrayList<>();
      String text;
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
      sql.setWhere(new ExpressionMarking().createXFilterNode(list, sql, vars));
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

   @ParameterizedTest
   @ValueSource(ints = { XCondition.EQUAL_TO, XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void bigDoubleIsBoundExactAndNotCast(int op) throws Exception {
      Result result = build(oracle(), op, 9007199254740992.0);

      assertEquals(List.of(new BigDecimal("9007199254740992")), result.binds);
      assertFalse(result.text.toUpperCase().contains("BINARY_DOUBLE"), result.text);
   }

   @Test
   void bigDoubleOfAOneOfIsBoundExactAndNotCast() throws Exception {
      Result result = build(oracle(), XCondition.ONE_OF, 1.152921504606847E18);

      assertEquals(List.of(new BigDecimal("1152921504606846976")), result.binds);
      assertFalse(result.text.toUpperCase().contains("BINARY_DOUBLE"), result.text);
   }

   @Test
   void bigDoubleIsBoundExactOnSqlServer() throws Exception {
      assertEquals(List.of(new BigDecimal("-9007199254740992")),
                   build(sqlServer(), XCondition.EQUAL_TO, -9007199254740992.0).binds);
   }

   // Bug #83008 still holds: a Double below 2^53 gets the cast
   @Test
   void smallDoubleKeepsTheCastAndTheDouble() throws Exception {
      Result result = build(oracle(), XCondition.EQUAL_TO, 0.3333333333333333);

      // bug #84132: the plain comparison bound as a decimal is the other branch (BINARY_FLOAT)
      assertEquals(List.of(new BigDecimal("0.3333333333333333"), 0.3333333333333333),
                   result.binds);
      assertTrue(result.text.toUpperCase().contains("BINARY_DOUBLE"), result.text);
   }
}
