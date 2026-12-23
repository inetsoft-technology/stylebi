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
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83755: Oracle binds '' as NULL, and "not v in ('abc', NULL)" is never true, so a negated
 * "one of" whose list holds '' kept no row on Oracle, while in memory it keeps the non-null rows
 * that are not in the list. On Oracle a negated string "one of" no longer pushes '' in its
 * list; an emptied list is "v <> v" (OracleSQLHelper writes no empty "in ()"), negated it keeps every non-null row. The positive list,
 * the other dialects and the condition's own values are unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerOracleNegatedOneOfTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerOracleNegatedOneOfTest {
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

   /** A generated where clause with placeholders replaced by "?" and the bound values. */
   private static final class Result {
      String text;
      List<Object> binds = new ArrayList<>();
   }

   private static JDBCDataSource oracle() {
      return dataSource("oracle", "oracle.jdbc.OracleDriver",
                        "jdbc:oracle:thin:@localhost:1521:x", "oracle");
   }

   private static JDBCDataSource[] others() {
      return new JDBCDataSource[] {
         dataSource("pg", "org.postgresql.Driver", "jdbc:postgresql://localhost/x", "postgresql"),
         dataSource("my", "com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost/x", "mysql"),
         dataSource("ms", "com.microsoft.sqlserver.jdbc.SQLServerDriver",
                    "jdbc:sqlserver://localhost;databaseName=x", "sql server")
      };
   }

   private static JDBCDataSource dataSource(String name, String driver, String url,
                                            String product)
   {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83755-" + name);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
   }

   private static Result generate(JDBCDataSource ds, ConditionList list) throws Exception {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v, t.w from t");
         sql.wait();
      }

      VariableTable vars = new VariableTable();
      XFilterNode node = new ConditionListHandler().createXFilterNode(list.clone(), sql, vars);
      sql.setWhere(node);
      sql.clearSQLString();
      String text = sql.getSQLString().replaceAll("\\s+", " ").trim();
      text = text.substring(text.indexOf(" where ") + 7);

      Result result = new Result();
      Matcher m = Pattern.compile("\\$\\(([^)]+)\\)").matcher(text);

      while(m.find()) {
         result.binds.add(vars.get(m.group(1)));
      }

      result.text = text.replaceAll("\\$\\([^)]+\\)", "?");
      return result;
   }

   private static DataRef ref(String column) {
      AttributeRef ref = new AttributeRef("t", column);
      ref.setDataType(XSchema.STRING);
      return ref;
   }

   private static Condition oneOf(boolean negated, Object... values) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.ONE_OF);
      cond.setNegated(negated);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static ConditionList single(Condition cond) {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("v"), cond, 0));
      return list;
   }

   private static Result gen(JDBCDataSource ds, Condition cond) throws Exception {
      return generate(ds, single(cond));
   }

   @Test
   void negatedListWithBlankDropsTheBlank() throws Exception {
      Result r = gen(oracle(), oneOf(true, "abc", ""));
      assertEquals("not t.v IN (?)", r.text);
      assertEquals(List.of("abc"), r.binds);
   }

   @Test
   void negatedListOfOnlyBlankKeepsNonNullRows() throws Exception {
      Object[][] lists = { { "" }, { "", "" }, { XConstants.CONDITION_EMPTY_STRING } };

      for(Object[] values : lists) {
         Result r = gen(oracle(), oneOf(true, values));
         assertEquals("not t.v <> t.v", r.text, Arrays.toString(values));
         assertTrue(r.binds.isEmpty(), r.binds.toString());
      }
   }

   @Test
   void negatedListWithSeveralBlanks() throws Exception {
      Result r = gen(oracle(), oneOf(true, "", "abc", "", "x"));
      assertEquals("not t.v IN (?,?)", r.text);
      assertEquals(List.of("abc", "x"), r.binds);
   }

   @Test
   void negatedVariableArrayOfBlanks() throws Exception {
      Result r = gen(oracle(), oneOf(true, (Object) new Object[] { "", "" }));
      assertEquals("not t.v <> t.v", r.text);

      r = gen(oracle(), oneOf(true, (Object) new Object[] { "", "abc" }));
      assertTrue(r.text.startsWith("not t.v IN ("), r.text);
      assertArrayEquals(new Object[] { "abc" }, (Object[]) r.binds.get(0));
   }

   /** Only the literal '' is dropped, the sentinel text of a multi-element array stays. */
   @Test
   void sentinelInMultiElementArrayIsKept() throws Exception {
      Result r = gen(oracle(), oneOf(true, (Object) new Object[] {
         XConstants.CONDITION_EMPTY_STRING, "" }));
      assertTrue(r.text.startsWith("not t.v IN ("), r.text);
      assertArrayEquals(new Object[] { XConstants.CONDITION_EMPTY_STRING },
                        (Object[]) r.binds.get(0));
   }

   /** The condition itself (used by the in-memory evaluation) keeps its values. */
   @Test
   void conditionValuesAreNotChanged() throws Exception {
      ConditionList list = single(oneOf(true, "abc", ""));
      generate(oracle(), list);
      assertEquals(List.of("abc", ""),
                   ((ConditionItem) list.getItem(0)).getCondition().getValues());
   }

   @Test
   void positiveListIsUnchanged() throws Exception {
      Result r = gen(oracle(), oneOf(false, "abc", ""));
      assertEquals("t.v IN (?,?)", r.text);
      assertEquals(List.of("abc", ""), r.binds);

      r = gen(oracle(), oneOf(false, ""));
      assertEquals("t.v IN (?)", r.text);
      assertEquals(List.of(""), r.binds);
   }

   @Test
   void negatedListWithoutBlankIsUnchanged() throws Exception {
      Result r = gen(oracle(), oneOf(true, "abc", "x"));
      assertEquals("not t.v IN (?,?)", r.text);
      assertEquals(List.of("abc", "x"), r.binds);
   }

   /** A blank pair of the same column next to the one of keeps working. */
   @Test
   void coexistsWithBlankPair() throws Exception {
      Condition isNull = new Condition(XSchema.STRING);
      isNull.setOperation(XCondition.NULL);
      Condition empty = new Condition(XSchema.STRING);
      empty.setOperation(XCondition.EQUAL_TO);
      empty.addValue("");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("v"), isNull, 0));
      list.append(new JunctionOperator(JunctionOperator.OR, 0));
      list.append(new ConditionItem(ref("v"), empty, 0));
      list.append(new JunctionOperator(JunctionOperator.OR, 0));
      list.append(new ConditionItem(ref("w"), oneOf(true, "abc", ""), 0));

      Result r = generate(oracle(), list);
      assertTrue(r.text.contains("(t.v IS NULL and t.v is not null)"), r.text);
      assertTrue(r.text.contains("not t.w IN (?)"), r.text);
      assertEquals(List.of("abc"), r.binds);
   }

   @Test
   void otherDialectsAreUnchanged() throws Exception {
      for(JDBCDataSource ds : others()) {
         Result r = gen(ds, oneOf(true, "abc", ""));
         assertEquals("not (t.v IN (?,?))", r.text, ds.getName());
         assertEquals(List.of("abc", ""), r.binds, ds.getName());

         r = gen(ds, oneOf(true, ""));
         assertEquals("not (t.v IN (?))", r.text, ds.getName());
         assertEquals(List.of(""), r.binds, ds.getName());
      }
   }
}
