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
package inetsoft.uql.jdbc.util;

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.util.*;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82547: a blank cell or member of a string column is the pair "v is null or v = ''",
 * negated "v is not null and not (v = '')". Oracle stores '' as NULL, so "v = ''" is unknown
 * for every row and the negated pair would keep no row when pushed, while in memory it keeps
 * every non-null row. On Oracle the "= ''" of such a pair is pushed as a condition that is
 * false for every row, "(v IS NULL and v is not null)", so the pair gives the rows of its
 * "is null" alone, as in memory. The rewritten SQL compares nothing with '', so its result
 * does not depend on Oracle's '' semantics. A "= ''" that is not paired with an "is null"
 * of the same column, and every other dialect, are unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerOracleBlankPairTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerOracleBlankPairTest {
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

   /** The positive pair on Oracle: the "= ''" term is never true. */
   private static final String ORACLE_BLANK = "(t.v IS NULL and t.v is not null) or t.v IS NULL";
   /** The negated pair on Oracle: the "not (= '')" term is always true. */
   private static final String ORACLE_NOT_BLANK =
      "t.v is not null and not (t.v IS NULL and t.v is not null)";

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
      ds.setName("bug82547-" + name);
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

   /** The blank pair a generator builds (VSUtil.createBlankCondition). */
   private static ConditionList blank(boolean negated) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setConvertingType(false);
      cond.setOperation(XCondition.NULL);
      cond.setNegated(negated);
      ConditionList list = VSUtil.createBlankCondition(ref("v"), cond);
      assertEquals(3, list.getSize(), list.toString());
      return list;
   }

   private static ConditionList single(Condition cond) {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("v"), cond, 0));
      return list;
   }

   /** Crosstab grand total show details: "not blank" keeps the non-null rows on Oracle. */
   @Test
   void negatedPairKeepsTheNonNullRows() throws Exception {
      Result r = generate(oracle(), blank(true));
      assertEquals(ORACLE_NOT_BLANK, r.text);
      assertTrue(r.binds.isEmpty(), r.binds.toString());
   }

   /** A blank cell: "is null or = ''" is the null rows on Oracle, as before. */
   @Test
   void positivePairIsTheNullRows() throws Exception {
      Result r = generate(oracle(), blank(false));
      assertEquals(ORACLE_BLANK, r.text);
      assertTrue(r.binds.isEmpty(), r.binds.toString());
   }

   /** A blank cell appended to an and chain with another column (show details of a cell). */
   @Test
   void pairInAnAndChain() throws Exception {
      Condition w = new Condition(XSchema.STRING);
      w.setOperation(XCondition.EQUAL_TO);
      w.addValue("a");

      ConditionList list = new ConditionList();
      VSUtil.appendCondition(list, blank(true), 0);
      list.append(new JunctionOperator(JunctionOperator.AND, 0));
      list.append(new ConditionItem(ref("w"), w, 0));

      Result r = generate(oracle(), list);
      assertEquals(ORACLE_NOT_BLANK + " and t.w = ?", r.text);
      assertEquals(List.of("a"), r.binds);

      list = new ConditionList();
      VSUtil.appendCondition(list, blank(false), 0);
      list.append(new JunctionOperator(JunctionOperator.AND, 0));
      list.append(new ConditionItem(ref("w"), (Condition) w.clone(), 0));

      r = generate(oracle(), list);
      // the or terms come out in the other order here, the same rows
      assertEquals("(t.v IS NULL or (t.v IS NULL and t.v is not null)) and t.w = ?", r.text);
   }

   /**
    * The blank member of a named group (SNamedGroupInfo, "is null or = ''" with a converting
    * condition) negated by ConditionUtil.not, as for the Others of a named group.
    */
   @Test
   void namedGroupBlankMemberNegatedByNot() throws Exception {
      Condition isNull = new Condition(XSchema.STRING);
      isNull.setOperation(XCondition.NULL);
      Condition empty = new Condition(XSchema.STRING);
      empty.setOperation(XCondition.EQUAL_TO);
      empty.addValue("");

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("v"), isNull, 0));
      list.append(new JunctionOperator(JunctionOperator.OR, 0));
      list.append(new ConditionItem(ref("v"), empty, 0));

      Result r = generate(oracle(), list);
      assertEquals(ORACLE_BLANK, r.text);

      ConditionList not = (ConditionList) ConditionUtil.not(list);
      r = generate(oracle(), not);
      assertEquals(ORACLE_NOT_BLANK, r.text);
   }

   /**
    * Bug #83179, #83180: excluding a chart's named group G = [abc, ''] negates G's members
    * after they replace the group name (VSAQuery.replaceGroupValues nests them one level
    * down), with ConditionUtil.negate, which adds "or v is null" to every negated item:
    * (v != abc or v is null) and v is not null and (v != '' or v is null), at mixed levels. The
    * "!= ''" is still paired with the "is not null" two items before it.
    */
   @Test
   void namedGroupBlankMemberNegatedAfterExpansion() throws Exception {
      Condition abc = new Condition(XSchema.STRING);
      abc.setOperation(XCondition.EQUAL_TO);
      abc.addValue("abc");
      Condition isNull = new Condition(XSchema.STRING);
      isNull.setOperation(XCondition.NULL);
      Condition empty = new Condition(XSchema.STRING);
      empty.setOperation(XCondition.EQUAL_TO);
      empty.addValue("");

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("v"), abc, 1));
      list.append(new JunctionOperator(JunctionOperator.OR, 1));
      list.append(new ConditionItem(ref("v"), isNull, 1));
      list.append(new JunctionOperator(JunctionOperator.OR, 1));
      list.append(new ConditionItem(ref("v"), empty, 1));

      ConditionList negated = ConditionUtil.negate(list);
      negated.validate();

      Result r = generate(oracle(), negated);
      assertTrue(r.text.contains("not (t.v IS NULL and t.v is not null)"), r.text);
      assertEquals(List.of("abc"), r.binds, r.text);

      for(JDBCDataSource ds : others()) {
         assertTrue(generate(ds, negated).binds.contains(""), ds.getName());
      }
   }

   /**
    * A composite range slider bound just above the null: (null, 'abc']. Its null bound is only
    * null (Bug #82974), so it makes no blank pair and Oracle gets no rewrite.
    */
   @Test
   void rangeSliderAboveTheNullMakesNoBlankPair() throws Exception {
      Class<?> rangeClass = Class.forName("inetsoft.uql.viewsheet.internal.RangeCondition");
      Constructor<?> ctor = rangeClass.getDeclaredConstructor(
         Object[].class, Object[].class, DataRef[].class, boolean.class, boolean.class,
         boolean.class, String.class);
      ctor.setAccessible(true);
      Object range = ctor.newInstance(new Object[] { null }, new Object[] { "abc" },
                                      new DataRef[] { ref("v") }, false, true, true, "s1");
      ConditionList list = (ConditionList) rangeClass.getMethod("createConditionList")
         .invoke(range);

      Result r = generate(oracle(), list);
      assertFalse(r.text.contains("IS NULL and t.v is not null"), r.text);
      assertEquals(List.of("abc"), r.binds, r.text);
   }

   /**
    * Bug #83604: an unpaired "<> ''" is "is not null" on Oracle ('' is NULL there, so
    * "not (v = '')" would be unknown for every row); every other dialect still pushes it as is.
    */
   @Test
   void unpairedNegatedEmptyStringIsNotNullOnOracle() throws Exception {
      for(boolean ctype : new boolean[] { true, false }) {
         Condition empty = new Condition(XSchema.STRING);
         empty.setConvertingType(ctype);
         empty.setOperation(XCondition.EQUAL_TO);
         empty.setNegated(true);
         empty.addValue("");

         Result r = generate(oracle(), single(empty));
         assertEquals("t.v is not null", r.text);
         assertTrue(r.binds.isEmpty(), r.binds.toString());

         for(JDBCDataSource ds : others()) {
            r = generate(ds, single((Condition) empty.clone()));
            assertEquals("not (t.v = ?)", r.text, ds.getName());
            assertEquals(List.of(""), r.binds, ds.getName());
         }
      }

      // a non-empty value is unchanged
      Condition abc = new Condition(XSchema.STRING);
      abc.setOperation(XCondition.EQUAL_TO);
      abc.setNegated(true);
      abc.addValue("abc");
      assertEquals("not t.v = ?", generate(oracle(), single(abc)).text);
   }

   /** A user "= ''" that is not paired with "is null" is unchanged on Oracle. */
   @Test
   void unpairedEmptyStringIsUnchanged() throws Exception {
      for(boolean ctype : new boolean[] { true, false }) {
         Condition empty = new Condition(XSchema.STRING);
         empty.setConvertingType(ctype);
         empty.setOperation(XCondition.EQUAL_TO);
         empty.addValue("");

         Result r = generate(oracle(), single(empty));
         assertEquals("t.v = ?", r.text);
         assertEquals(List.of(""), r.binds);
      }

      // "is null" of another column next to "= ''" is not a blank pair
      Condition isNull = new Condition(XSchema.STRING);
      isNull.setOperation(XCondition.NULL);
      Condition empty = new Condition(XSchema.STRING);
      empty.setOperation(XCondition.EQUAL_TO);
      empty.addValue("");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref("w"), isNull, 0));
      list.append(new JunctionOperator(JunctionOperator.OR, 0));
      list.append(new ConditionItem(ref("v"), empty, 0));
      assertEquals("t.v = ? or t.w IS NULL", generate(oracle(), list).text);
   }

   /** Every other dialect pushes the pair as before. */
   @Test
   void otherDialectsAreUnchanged() throws Exception {
      for(JDBCDataSource ds : others()) {
         Result r = generate(ds, blank(false));
         assertEquals("t.v = ? or t.v IS NULL", r.text, ds.getName());
         assertEquals(List.of(""), r.binds, ds.getName());

         r = generate(ds, blank(true));
         assertEquals("t.v is not null and not (t.v = ?)", r.text, ds.getName());
         assertEquals(List.of(""), r.binds, ds.getName());
      }
   }
}
