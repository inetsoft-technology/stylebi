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
 * Bug #83269: a String variable value on a numeric condition. The rows of the sql that is pushed
 * down must equal the rows of the in-memory Condition.evaluate: a whole number is compared
 * exactly (2^53 + 1 is not 2^53), a text that is not a number matches no row (it was bound as
 * the default value 0 and matched the rows holding 0), negated it matches the non-null rows. The
 * cause varies with the condition type (long, double, decimal), the operator and the text, all
 * of them are compared on embedded Derby. An empty text keeps its behavior and is not compared.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerNonNumericValueTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerNonNumericValueTest {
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

   private static final long B = 9007199254740992L;
   private static final Long[] LONGS = { 0L, 5L, B, B + 1, B + 2, null };
   private static final BigDecimal[] DECIMALS = {
      new BigDecimal("0.0000"), new BigDecimal("2.5000"), new BigDecimal("-1.0000"),
      new BigDecimal("0.1000"), null
   };
   private static final String[] LONG_TEXTS =
      { "" + B, "" + (B + 1), "" + (B + 2), "abc", "5", "5.5", "0", "-" };
   private static final String[] DECIMAL_TEXTS = { "0", "2.5", "abc", "-1", "0.1", "1x" };
   private static Connection conn;

   @BeforeAll
   static void createTable() throws Exception {
      conn = DriverManager.getConnection("jdbc:derby:memory:nonnumvalue;create=true");
      conn.createStatement().execute("create table n(id int, l bigint, d decimal(12,4))");

      for(int i = 0; i < 6; i++) {
         try(PreparedStatement ps = conn.prepareStatement("insert into n values(?,?,?)")) {
            ps.setInt(1, i);
            ps.setObject(2, i < LONGS.length ? LONGS[i] : null, Types.BIGINT);
            ps.setBigDecimal(3, i < DECIMALS.length ? DECIMALS[i] : null);
            ps.execute();
         }
      }
   }

   @AfterAll
   static void closeTable() throws Exception {
      conn.close();
   }

   @Test
   void longColumnParity() throws Exception {
      for(String type : new String[] { XSchema.LONG }) {
         for(String text : LONG_TEXTS) {
            checkAllOperators(type, "l", LONGS, text, "" + (B + 2));
         }
      }
   }

   @Test
   void decimalColumnParity() throws Exception {
      for(String type : new String[] { XSchema.DOUBLE, XSchema.DECIMAL }) {
         for(String text : DECIMAL_TEXTS) {
            checkAllOperators(type, "d", DECIMALS, text, "2.5");
         }
      }
   }

   @Test
   void junkIsNotBoundAsZero() throws Exception {
      Statement0 stmt = generate("l", single(XSchema.LONG, XCondition.EQUAL_TO, false, "abc"));
      assertEquals(List.of(), stmt.parameters(), stmt.sql());
      assertEquals(List.of(), rows(stmt));

      Condition negated = single(XSchema.LONG, XCondition.EQUAL_TO, false, "abc");
      negated.setNegated(true);
      Statement0 neg = generate("l", negated);
      assertEquals(List.of(0, 1, 2, 3, 4), rows(neg), "the non-null rows");
   }

   @Test
   void oneOfLeavesOutTheText() throws Exception {
      Condition cond = new Condition(XSchema.LONG);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue("0");
      cond.setValue(0, new Object[] { "abc", "5" });
      assertEquals(List.of(1), rows(generate("l", cond)));

      Condition scalars = new Condition(XSchema.LONG);
      scalars.setOperation(XCondition.ONE_OF);
      scalars.addValue("abc");
      scalars.addValue("5");
      assertEquals(List.of(1), rows(generate("l", scalars)));
   }

   @Test
   void emptyTextKeepsItsBehavior() throws Exception {
      Condition cond = single(XSchema.LONG, XCondition.EQUAL_TO, false, "");
      assertFalse(cond.isNonNumericComparison());
      assertEquals(List.of(0), rows(generate("l", cond)));
   }

   private void checkAllOperators(String type, String col, Object[] cells, String text,
                                  String upper)
      throws Exception
   {
      for(boolean negated : new boolean[] { false, true }) {
         for(int op : new int[] { XCondition.EQUAL_TO, XCondition.LESS_THAN,
                                  XCondition.GREATER_THAN })
         {
            for(boolean equal : new boolean[] { false, true }) {
               check(single(type, op, equal, text), col, cells, negated,
                     type + " " + text + " op " + op + " equal " + equal);
            }
         }

         Condition between = new Condition(type);
         between.setOperation(XCondition.BETWEEN);
         between.addValue(text);
         between.addValue(upper);
         check(between, col, cells, negated, type + " " + text + " between");

         Condition oneOf = new Condition(type);
         oneOf.setOperation(XCondition.ONE_OF);
         oneOf.addValue("0");
         // as a variable array is set, which converts the elements
         oneOf.setValue(0, new Object[] { text, upper });
         check(oneOf, col, cells, negated, type + " " + text + " one of");
      }
   }

   private void check(Condition cond, String col, Object[] cells, boolean negated, String msg)
      throws Exception
   {
      cond.setNegated(negated);
      List<Integer> expected = new ArrayList<>();

      for(int i = 0; i < cells.length; i++) {
         // a null cell never matches in sql, a comparison is unknown for it
         if(cells[i] != null && cond.evaluate(cells[i])) {
            expected.add(i);
         }
      }

      Statement0 stmt = generate(col, cond);
      assertEquals(expected, rows(stmt),
                   msg + (negated ? " negated " : " ") + stmt.sql() + " " + stmt.parameters());
   }

   private static Condition single(String type, int op, boolean equal, Object value) {
      Condition cond = new Condition(type);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.addValue(value);
      return cond;
   }

   private record Statement0(String sql, List<Object> parameters) {
   }

   private static Statement0 generate(String col, Condition cond) throws Exception {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("nonnumvalue-derby");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:memory:nonnumvalue");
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

   /** The parameters are inlined as exact numeric literals (Derby narrows a bound Double). */
   private static List<Integer> rows(Statement0 statement) throws Exception {
      List<Integer> rows = new ArrayList<>();
      String text = statement.sql();

      for(Object param : statement.parameters()) {
         text = text.replaceFirst("\\?",
                                  Matcher.quoteReplacement(toLiteral(param)));
      }

      try(Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(text)) {
         while(rs.next()) {
            rows.add(rs.getInt(1));
         }
      }

      Collections.sort(rows);
      return rows;
   }

   private static String toLiteral(Object param) {
      return new BigDecimal(param.toString()).toPlainString();
   }
}
