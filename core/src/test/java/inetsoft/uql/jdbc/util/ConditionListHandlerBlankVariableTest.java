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
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83563: a blank String variable value (a cleared text input) on a numeric condition. Like
 * a text that is not a number (bug #83269) it matches no row, negated it matches the non-null
 * rows, and the rows of the sql that is pushed down equal the rows of the in-memory
 * Condition.evaluate. It was bound as the number 0 (= / &lt; / not =, matching the 0 rows), as
 * the String '' in a one of (a type error on PostgreSQL and DB2) and compared as text in memory.
 * The cause varies with the operator (=, &lt;, &gt;, between, one of, negated), the path (sql,
 * evaluate; the mv is in MVConditionListHandlerNonNumericValueTest), the condition type
 * (double, decimal, long, integer), the variable (scalar or array) and the value (blank or
 * not). The conditions are built as the worksheet does, an AssetCondition with a UserVariable
 * whose value comes from replaceVariable(). A blank that is saved in the condition (a literal)
 * is not a variable and keeps its behavior.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerBlankVariableTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerBlankVariableTest {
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

   private static final Double[] DOUBLES = { 0.0, 2.5, -1.0, 0.1, null };
   private static final BigDecimal[] DECIMALS = {
      new BigDecimal("0.0000"), new BigDecimal("2.5000"), new BigDecimal("-1.0000"),
      new BigDecimal("0.1000"), null
   };
   private static final Long[] LONGS = { 0L, 5L, -1L, 2L, null };
   private static final Integer[] INTS = { 0, 5, -1, 2, null };
   private static final int[] OPS = {
      XCondition.EQUAL_TO, XCondition.LESS_THAN, XCondition.GREATER_THAN, XCondition.BETWEEN,
      XCondition.ONE_OF
   };
   private static Connection conn;

   @BeforeAll
   static void createTable() throws Exception {
      conn = DriverManager.getConnection("jdbc:derby:memory:blankvar;create=true");
      conn.createStatement().execute(
         "create table n(id int, db double, d decimal(12,4), l bigint, i int)");

      for(int r = 0; r < 5; r++) {
         try(PreparedStatement ps = conn.prepareStatement("insert into n values(?,?,?,?,?)")) {
            ps.setInt(1, r);
            ps.setObject(2, DOUBLES[r], Types.DOUBLE);
            ps.setBigDecimal(3, DECIMALS[r]);
            ps.setObject(4, LONGS[r], Types.BIGINT);
            ps.setObject(5, INTS[r], Types.INTEGER);
            ps.execute();
         }
      }
   }

   @AfterAll
   static void closeTable() throws Exception {
      conn.close();
   }

   /** Blank scalar variable, every operator and type: no row, negated the non-null rows. */
   @Test
   void blankScalarMatchesNoRow() throws Exception {
      for(String blank : new String[] { "", "  " }) {
         for(Case c : cases()) {
            for(int op : OPS) {
               for(boolean negated : new boolean[] { false, true }) {
                  List<Integer> expected = negated ? List.of(0, 1, 2, 3) : List.of();
                  String msg = c.type + " op " + op + " negated " + negated + " blank '" +
                     blank + "'";
                  AssetCondition cond = op == XCondition.BETWEEN ?
                     cond(c.type, op, negated, blank, "2") : cond(c.type, op, negated, blank);
                  assertTrue(cond.isNonNumericComparison(), msg);
                  assertEquals(expected, evaluated(cond, c.cells), msg + " in memory");
                  Statement0 stmt = generate(c.col, cond);
                  assertEquals(List.of(), stmt.parameters(),
                               msg + " nothing is bound, " + stmt.sql());
                  assertEquals(expected, rows(stmt), msg + " " + stmt.sql());
               }
            }
         }
      }
   }

   /** A one of variable that is an array of blanks, or one that has a blank in the list. */
   @Test
   void blankArrayElements() throws Exception {
      for(Case c : cases()) {
         AssetCondition allBlank = oneOf(c.type, new Object[] { "", "" });
         assertTrue(allBlank.isNonNumericComparison(), c.type);
         assertEquals(List.of(), evaluated(allBlank, c.cells), c.type);
         Statement0 stmt = generate(c.col, allBlank);
         assertEquals(List.of(), stmt.parameters(), stmt.sql());
         assertEquals(List.of(), rows(stmt), c.type + " " + stmt.sql());

         // a blank next to a number is left out of the list, the number still matches
         AssetCondition mixed = oneOf(c.type, new Object[] { "", "2" });
         assertFalse(mixed.isNonNumericComparison(), c.type);
         List<Integer> expected = evaluated(mixed, c.cells);
         assertEquals(c.type.equals(XSchema.DOUBLE) || c.type.equals(XSchema.DECIMAL) ?
                         List.of() : List.of(3), expected, c.type + " in memory");
         assertEquals(expected, rows(generate(c.col, mixed)), c.type + " mixed");
      }
   }

   /** The text of a one of variable "2,,5" has a blank item, it is left out. */
   @Test
   void blankItemOfCommaList() throws Exception {
      AssetCondition cond = cond(XSchema.LONG, XCondition.ONE_OF, false, "2,,5");
      assertFalse(cond.isNonNumericComparison());
      List<Integer> expected = evaluated(cond, LONGS);
      assertEquals(List.of(1, 3), expected);
      assertEquals(expected, rows(generate("l", cond)));
   }

   /** A value that is a number is not affected, sql and memory still agree. */
   @Test
   void numbersAreUnchanged() throws Exception {
      for(Case c : cases()) {
         for(String text : new String[] { "0", "2", "-1" }) {
            for(int op : OPS) {
               for(boolean negated : new boolean[] { false, true }) {
                  AssetCondition cond = op == XCondition.BETWEEN ?
                     cond(c.type, op, negated, text, "2") : cond(c.type, op, negated, text);
                  assertFalse(cond.isNonNumericComparison());
                  assertFalse(cond.isBlankVariable());
                  assertEquals(evaluated(cond, c.cells), rows(generate(c.col, cond)),
                               c.type + " op " + op + " negated " + negated + " " + text);
               }
            }
         }
      }
   }

   /** The empty string saved in the condition is not a variable, it keeps its behavior. */
   @Test
   void literalBlankKeepsItsBehavior() throws Exception {
      Condition cond = new Condition(XSchema.LONG);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("");
      assertFalse(cond.isNonNumericComparison());
      assertFalse(cond.isBlankVariable());
      assertEquals(List.of(0), rows(generate("l", cond)));

      // a literal blank next to a variable that is not blank
      AssetCondition mixed = new AssetCondition();
      mixed.setType(XSchema.LONG);
      mixed.setOperation(XCondition.BETWEEN);
      mixed.addValue(new UserVariable("p0"));
      mixed.addValue("");
      VariableTable vars = new VariableTable();
      vars.put("p0", "1");
      mixed.replaceVariable(vars);
      assertFalse(mixed.isBlankVariable());
   }

   /** A string condition keeps a blank variable as a regular value. */
   @Test
   void blankOnStringConditionIsNotChanged() {
      AssetCondition cond = cond(XSchema.STRING, XCondition.EQUAL_TO, false, "");
      assertFalse(cond.isNonNumericComparison());
      assertTrue(cond.evaluate(""));
      assertFalse(cond.evaluate("a"));
   }

   /** An unset (null) variable is still ignored, not turned into a blank. */
   @Test
   void unsetVariableIsStillIgnored() {
      AssetCondition cond = cond(XSchema.DOUBLE, XCondition.EQUAL_TO, false, (String) null);
      assertTrue(cond.isIgnored());
      assertFalse(cond.isBlankVariable());
   }

   private record Case(String type, String col, Object[] cells) {
   }

   private static List<Case> cases() {
      return List.of(new Case(XSchema.DOUBLE, "db", DOUBLES),
                     new Case(XSchema.DECIMAL, "d", DECIMALS),
                     new Case(XSchema.LONG, "l", LONGS),
                     new Case(XSchema.INTEGER, "i", INTS));
   }

   /** A condition as the worksheet builds it: a variable per value, set by replaceVariable. */
   private static AssetCondition cond(String type, int op, boolean negated, String... texts) {
      AssetCondition cond = new AssetCondition();
      cond.setType(type);
      cond.setOperation(op);
      cond.setNegated(negated);
      VariableTable vars = new VariableTable();

      for(int i = 0; i < texts.length; i++) {
         cond.addValue(new UserVariable("p" + i));

         if(texts[i] != null) {
            vars.put("p" + i, texts[i]);
         }
      }

      cond.replaceVariable(vars);
      return cond;
   }

   private static AssetCondition oneOf(String type, Object[] value) {
      AssetCondition cond = new AssetCondition();
      cond.setType(type);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(new UserVariable("p0"));
      VariableTable vars = new VariableTable();
      vars.put("p0", value);
      cond.replaceVariable(vars);
      return cond;
   }

   private static List<Integer> evaluated(Condition cond, Object[] cells) {
      List<Integer> expected = new ArrayList<>();

      for(int i = 0; i < cells.length; i++) {
         // a null cell never matches in sql, a comparison is unknown for it
         if(cells[i] != null && cond.evaluate(cells[i])) {
            expected.add(i);
         }
      }

      return expected;
   }

   private record Statement0(String sql, List<Object> parameters) {
   }

   private static Statement0 generate(String col, Condition cond) throws Exception {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("blankvar-derby");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:memory:blankvar");
      ds.setRuntimeProductName("derby");

      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select n.id from n");
         // bounded wait so a parse failure does not hang the whole surefire fork
         sql.wait(30000);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("n", col), cond, 0));
      VariableTable vars = new VariableTable();
      XFilterNode node = new ConditionListHandler().createXFilterNode(list, sql, vars);
      sql.setWhere(node);
      sql.clearSQLString();

      VarSQL varsql = new VarSQL();
      varsql.setBackslashIsEscapeChar(SQLHelper.getSQLHelper(sql).isBackslashEscapeChar());
      varsql.setSQLType(VarSQL.SQLType.STATEMENT);
      String text = varsql.replaceVariables(sql.getSQLString(), vars)
         .replaceAll("\\s+", " ").trim();
      return new Statement0(text, varsql.getParameterValues());
   }

   /** The parameters are inlined as exact numeric literals; a String parameter fails here. */
   private static List<Integer> rows(Statement0 statement) throws Exception {
      List<Integer> rows = new ArrayList<>();
      String text = statement.sql();

      for(Object param : statement.parameters()) {
         text = text.replaceFirst(
            "\\?", Matcher.quoteReplacement(new BigDecimal(param.toString()).toPlainString()));
      }

      try(Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(text)) {
         while(rs.next()) {
            rows.add(rs.getInt(1));
         }
      }

      Collections.sort(rows);
      return rows;
   }
}
