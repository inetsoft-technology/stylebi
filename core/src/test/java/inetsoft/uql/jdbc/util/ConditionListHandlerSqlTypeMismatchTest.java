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
import java.sql.Types;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84132, two defects where the worksheet type of a column differs from the database type:
 * (1) "one of" on a VARCHAR column typed Double bound Doubles, which PostgreSQL rejects
 * ("character varying = double precision"); each item is bound as text now, as "=" does (bug
 * #82976). The range operators are not converted: text would compare as text. (2) the cast to
 * BINARY_DOUBLE of bug #83008 widens a BINARY_FLOAT expression typed Double (0.1f is
 * 0.10000000149011612), which then never equals 0.1; Oracle keeps the plain comparison as an OR
 * branch, bound as a decimal (NUMBER), for =, one of, between, &lt;= and &gt;=. A strict &lt; or
 * &gt; keeps the cast alone.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerSqlTypeMismatchTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerSqlTypeMismatchTest {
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

   /** Marks the field as a physical VARCHAR column. */
   private static final class VarcharMarking extends ConditionListHandler {
      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field, VariableTable vars) {
         field.setSqlType(Types.VARCHAR);
         return super.createCondNode(cond, field, vars);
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
      ds.setName("bug84132-" + product);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
   }

   private static JDBCDataSource oracle() {
      return dataSource("oracle.jdbc.OracleDriver", "jdbc:oracle:thin:@localhost:1521:XE",
                        "oracle");
   }

   private static JDBCDataSource postgreSql() {
      return dataSource("org.postgresql.Driver", "jdbc:postgresql://localhost:5432/db",
                        "postgresql");
   }

   private static JDBCDataSource mySql() {
      return dataSource("com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost:3306/db", "mysql");
   }

   private static final class Result {
      final List<Object> binds = new ArrayList<>();
      String text;
   }

   private static Result build(ConditionListHandler handler, JDBCDataSource ds, int op,
                               boolean equal, boolean negated, Object... values) throws Exception
   {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v from t");
         sql.wait();
      }

      Condition cond = new Condition("double");
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setNegated(negated);

      for(Object value : values) {
         cond.addValue(value);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("t", "v"), cond, 0));
      VariableTable vars = new VariableTable();
      sql.setWhere(handler.createXFilterNode(list, sql, vars));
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

   private static Result varchar(int op, Object... values) throws Exception {
      return build(new VarcharMarking(), postgreSql(), op, false, false, values);
   }

   private static Result expr(JDBCDataSource ds, int op, boolean equal, boolean negated,
                              Object... values) throws Exception
   {
      return build(new ExpressionMarking(), ds, op, equal, negated, values);
   }

   // ---- defect 1: PostgreSQL, a VARCHAR column typed Double

   @Test
   void oneOfOfAVarcharColumnBindsText() throws Exception {
      Result result = varchar(XCondition.ONE_OF, 18322.0, 98839.0);

      assertEquals(List.of("18322", "98839"), result.binds, result.text);
   }

   @Test
   void oneOfOfAVarcharColumnBindsTheItemsOfAnArrayAsText() throws Exception {
      Result result = varchar(XCondition.ONE_OF, (Object) new Object[] { 18322.0, 98839.0 });

      // one array bind, VarSQL expands it to "?, ?"
      assertEquals(1, result.binds.size(), result.text);
      assertArrayEquals(new Object[] { "18322", "98839" }, (Object[]) result.binds.get(0));
   }

   @Test
   void negatedOneOfOfAVarcharColumnBindsText() throws Exception {
      Result result = build(new VarcharMarking(), postgreSql(), XCondition.ONE_OF, false, true,
                            18322.0, 98839.0);

      assertEquals(List.of("18322", "98839"), result.binds, result.text);
      assertTrue(result.text.toUpperCase().contains("NOT"), result.text);
   }

   // the "=" of bug #82976 keeps working
   @Test
   void equalToOfAVarcharColumnStillBindsText() throws Exception {
      assertEquals(List.of("18322"), varchar(XCondition.EQUAL_TO, 18322.0).binds);
   }

   // known limit: text compares as text ('18322' < '3' is true), so a range is not converted
   @Test
   void rangeOperatorsOfAVarcharColumnAreNotConverted() throws Exception {
      assertEquals(List.of(1.0, 2.0), varchar(XCondition.BETWEEN, 1.0, 2.0).binds);
      assertEquals(List.of(3.0), varchar(XCondition.LESS_THAN, 3.0).binds);
      assertEquals(List.of(3.0), varchar(XCondition.GREATER_THAN, 3.0).binds);
   }

   // a column that has no sql type keeps its values
   @Test
   void oneOfOfAColumnWithoutSqlTypeIsNotConverted() throws Exception {
      Result result = build(new ConditionListHandler(), postgreSql(), XCondition.ONE_OF, false,
                            false, 1.5, 2.5);

      assertEquals(List.of(1.5, 2.5), result.binds, result.text);
   }

   // ---- defect 2: Oracle, a BINARY_FLOAT expression typed Double

   private static boolean isCast(Result result) {
      return result.text.toUpperCase().contains("BINARY_DOUBLE");
   }

   private static boolean isOr(Result result) {
      return result.text.toUpperCase().contains(" OR ");
   }

   @Test
   void equalToIsPlainDecimalOrCastOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.EQUAL_TO, false, false, 0.1);

      assertEquals(List.of(new BigDecimal("0.1"), 0.1), result.binds, result.text);
      assertTrue(isCast(result), result.text);
      assertTrue(isOr(result), result.text);
   }

   @Test
   void oneOfIsPlainDecimalOrCastOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.ONE_OF, false, false, 0.1, 2.718);

      assertEquals(List.of(new BigDecimal("0.1"), new BigDecimal("2.718"), 0.1, 2.718),
                   result.binds, result.text);
      assertTrue(isCast(result), result.text);
   }

   @Test
   void oneOfOfAnArrayIsPlainDecimalOrCastOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.ONE_OF, false, false,
                           (Object) new Object[] { 0.1, 2.718 });

      assertEquals(2, result.binds.size(), result.text);
      assertArrayEquals(new Object[] { new BigDecimal("0.1"), new BigDecimal("2.718") },
                        (Object[]) result.binds.get(0));
      assertArrayEquals(new Object[] { 0.1, 2.718 }, (Object[]) result.binds.get(1));
      assertTrue(isCast(result), result.text);
   }

   @Test
   void betweenIsPlainDecimalOrCastOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.BETWEEN, false, false, 0.1, 0.2);

      assertEquals(List.of(new BigDecimal("0.1"), new BigDecimal("0.2"), 0.1, 0.2),
                   result.binds, result.text);
      assertTrue(isCast(result), result.text);
   }

   @ParameterizedTest
   @ValueSource(ints = { XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void inclusiveBoundIsPlainDecimalOrCastOnOracle(int op) throws Exception {
      Result result = expr(oracle(), op, true, false, 0.1);

      assertEquals(List.of(new BigDecimal("0.1"), 0.1), result.binds, result.text);
      assertTrue(isCast(result), result.text);
      assertTrue(isOr(result), result.text);
   }

   // a strict < or > keeps the cast alone (an OR could not make it exclude the cell, and the
   // plain comparison alone would regress the DECIMAL(31,23) of bug #83008): known limit
   @ParameterizedTest
   @ValueSource(ints = { XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void strictBoundKeepsTheCastAloneOnOracle(int op) throws Exception {
      Result result = expr(oracle(), op, false, false, 0.1);

      assertEquals(List.of(0.1), result.binds, result.text);
      assertTrue(isCast(result), result.text);
      assertFalse(isOr(result), result.text);
   }

   @Test
   void negatedSetExcludesARowEitherBranchMatchesOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.EQUAL_TO, false, true, 0.1);

      assertEquals(List.of(new BigDecimal("0.1"), 0.1), result.binds, result.text);
      assertTrue(result.text.toUpperCase().contains("NOT"), result.text);
   }

   // a value that is not a Double keeps the plain comparison alone
   @Test
   void floatAndBigDecimalValuesStayUncastOnOracle() throws Exception {
      Result result = expr(oracle(), XCondition.EQUAL_TO, false, false, 0.1f);
      assertFalse(isCast(result), result.text);

      result = expr(oracle(), XCondition.EQUAL_TO, false, false, new BigDecimal("0.3333"));
      assertEquals(List.of(new BigDecimal("0.3333")), result.binds, result.text);
      assertFalse(isCast(result), result.text);
   }

   // the other databases are unchanged: MySQL has its own OR (the Double in both branches),
   // PostgreSQL has no cast
   @Test
   void otherDatabasesAreUnchanged() throws Exception {
      Result result = expr(mySql(), XCondition.EQUAL_TO, false, false, 0.1);
      assertEquals(List.of(0.1, 0.1), result.binds, result.text);

      result = expr(postgreSql(), XCondition.EQUAL_TO, false, false, 0.1);
      assertEquals(List.of(0.1), result.binds, result.text);
      assertFalse(isCast(result), result.text);
   }
}
