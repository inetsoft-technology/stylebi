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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82930: a fractional url parameter ("2.5", a String without a __type__) on an integral
 * column was truncated to 2 by Condition.getValue before it was bound as a sql parameter, so
 * "col &gt;= ?" was bound with 2. The push-down must return the rows of the comparison in
 * double space, as the in-memory Condition.evaluate does and as a Double value (the parameter
 * dialog) does. Rows are checked on embedded Derby.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerFractionalValueTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerFractionalValueTest {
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

   // the reporter data in small: 1 x1, 2 x2, 3 x3, plus negatives, zero and a null
   private static final Integer[] ROWS = { 1, 2, 2, 3, 3, 3, -3, -2, -1, 0, null };
   private static Connection conn;

   @BeforeAll
   static void createTable() throws Exception {
      conn = DriverManager.getConnection("jdbc:derby:memory:fracvalue;create=true");
      conn.createStatement().execute("create table n(i int)");

      for(Integer row : ROWS) {
         try(PreparedStatement ps = conn.prepareStatement("insert into n values(?)")) {
            ps.setObject(1, row, Types.INTEGER);
            ps.execute();
         }
      }
   }

   @AfterAll
   static void closeTable() throws Exception {
      conn.close();
   }

   @ParameterizedTest
   @CsvSource({ "2.5", "1.5", "0.5", "-0.5", "-2.5", "2.0", "2", "3.7" })
   void stringAndDoubleGiveDoubleSpaceRows(String text) throws Exception {
      double bound = Double.parseDouble(text);

      for(Object value : new Object[] { text, bound }) {
         String msg = value.getClass().getSimpleName() + " " + text;

         for(boolean eq : new boolean[] { false, true }) {
            assertEquals(expected(v -> eq ? v >= bound : v > bound),
                         sqlRows(generate(single(XCondition.GREATER_THAN, eq, value))),
                         msg + " > eq " + eq);
            assertEquals(expected(v -> eq ? v <= bound : v < bound),
                         sqlRows(generate(single(XCondition.LESS_THAN, eq, value))),
                         msg + " < eq " + eq);
         }

         assertEquals(expected(v -> v == bound),
                      sqlRows(generate(single(XCondition.EQUAL_TO, false, value))), msg + " =");
         assertEquals(expected(v -> v == bound),
                      sqlRows(generate(single(XCondition.ONE_OF, false, value))), msg + " one of");

         Condition between = new Condition(XSchema.INTEGER);
         between.setOperation(XCondition.BETWEEN);
         between.addValue(value);
         between.addValue(value instanceof String ? (Object) String.valueOf(bound + 1.5) :
                          (Object) Double.valueOf(bound + 1.5));
         assertEquals(expected(v -> v >= bound && v <= bound + 1.5),
                      sqlRows(generate(between)), msg + " between");
      }
   }

   /** The reporter's cases: v=2.5 then v=1.5, string as sent by the url. */
   @Test
   void reporterRows() throws Exception {
      assertEquals(List.of(3, 3, 3),
                   sqlRows(generate(single(XCondition.GREATER_THAN, true, "2.5"))));
      assertEquals(List.of(-3, -2, -1, 0, 1, 2, 2),
                   sqlRows(generate(single(XCondition.LESS_THAN, false, "2.5"))));
      assertEquals(List.of(), sqlRows(generate(single(XCondition.EQUAL_TO, false, "2.5"))));
      assertEquals(List.of(2, 2, 3, 3, 3),
                   sqlRows(generate(single(XCondition.GREATER_THAN, true, "1.5"))));
      assertEquals(List.of(-3, -2, -1, 0, 1),
                   sqlRows(generate(single(XCondition.LESS_THAN, false, "1.5"))));
   }

   @Test
   void fractionalIsBoundAsDoubleWholeAsInteger() throws Exception {
      // Bug #84665: Derby narrows a bound 2.5 to the integer column type, so a fractional value
      // is compared as a numeric literal and is not a parameter
      Statement0 frac = generate(single(XCondition.GREATER_THAN, true, "2.5"));
      assertEquals(List.of(), frac.parameters(), frac.sql());
      assertTrue(frac.sql().endsWith(">= 2.5"), frac.sql());

      Statement0 whole = generate(single(XCondition.GREATER_THAN, true, "2"));
      assertEquals(List.of(2), whole.parameters(), whole.sql());

      Statement0 wholeDecimal = generate(single(XCondition.GREATER_THAN, true, "2.0"));
      assertEquals(List.of(2), wholeDecimal.parameters(), wholeDecimal.sql());
   }

   @Test
   void nonNumericStringBehavesAsBefore() throws Exception {
      for(String text : new String[] { "abc", "" }) {
         Condition cond = single(XCondition.EQUAL_TO, false, text);
         assertEquals(cond.getValue(0), cond.getComparisonValue(0), text);
         assertDoesNotThrow(() -> generate(cond), text);
      }
   }

   private static List<Object> expected(java.util.function.DoublePredicate test) {
      List<Object> rows = new ArrayList<>();

      for(Integer row : ROWS) {
         if(row != null && test.test(row)) {
            rows.add(row);
         }
      }

      rows.sort(Comparator.comparingInt(v -> (Integer) v));
      return rows;
   }

   private static Condition single(int op, boolean equal, Object value) {
      Condition cond = new Condition(XSchema.INTEGER);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.addValue(value);
      return cond;
   }

   private record Statement0(String sql, List<Object> parameters) {
   }

   private static Statement0 generate(Condition cond) throws Exception {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("fracvalue-derby");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:memory:fracvalue");
      ds.setRuntimeProductName("derby");

      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select n.i from n");
         // bounded wait so a parse failure does not hang the whole surefire fork
         sql.wait(30000);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("n", "i"), cond, 0));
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

   private static List<Object> sqlRows(Statement0 statement) throws Exception {
      List<Object> rows = new ArrayList<>();

      // the statement runs as generated, with its parameters bound: Derby types a "?" from the
      // integer column and would narrow a bound 2.5 to 2 (bug #84665)
      try(PreparedStatement st = conn.prepareStatement(statement.sql())) {
         int index = 1;

         for(Object param : statement.parameters()) {
            st.setObject(index++, param);
         }

         ResultSet rs = st.executeQuery();

         while(rs.next()) {
            rows.add(rs.getObject(1));
         }
      }

      rows.sort(Comparator.comparingInt(v -> ((Number) v).intValue()));
      return rows;
   }
}
