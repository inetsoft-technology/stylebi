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
package inetsoft.uql.jdbc;

import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.Config;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.credential.LocalPasswordCredential;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82390, SUM and AVG of a tinyint, smallint or integer column accumulate in the column
 * type on SQL Server, DB2 and Derby, so the sum of valid values raised an overflow error.
 * The pushed aggregate casts the column to BIGINT on those three helpers only, in the select,
 * order by and having text alike. SQL Server and DB2 are not available to the test, the
 * generated text is checked and the Derby text is executed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, AggregateBigintWideningTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AggregateBigintWideningTest {
   @BeforeAll
   static void createTable() throws SQLException {
      conn = DriverManager.getConnection("jdbc:derby:memory:bug82390;create=true");
      stmt = conn.createStatement();
      stmt.execute("create table t (k int, v int, s smallint, \"MixedCase\" int)");
      stmt.execute("insert into t values (1, 2000000000, 30000, 2000000000), " +
         "(1, 2000000000, 30000, 2000000000), (1, 2000000000, 30000, 2000000000), " +
         "(1, 2000000000, 30000, 2000000000), (1, 2000000000, 30000, 2000000000), " +
         "(1, 2000000000, 30000, 2000000000)");
   }

   @AfterAll
   static void dropTable() throws SQLException {
      stmt.close();
      conn.close();

      try {
         DriverManager.getConnection("jdbc:derby:memory:bug82390;drop=true");
      }
      catch(SQLException ignore) {
         // a successful drop is reported as an exception
      }
   }

   @Test
   void typeGate() {
      for(String db : new String[] { "sql server", "db2", "derby" }) {
         for(AggregateFormula f : new AggregateFormula[] { AggregateFormula.SUM, AggregateFormula.AVG }) {
            for(String type : new String[] { XSchema.INTEGER, XSchema.SHORT, XSchema.BYTE }) {
               assertTrue(AggregateRef.needsBigintCast(db, f, type), db + " " + f + " " + type);
            }

            for(String type : new String[] { XSchema.STRING, XSchema.DOUBLE, XSchema.LONG, XSchema.FLOAT,
                                             XSchema.DATE, null })
            {
               // Bug #83552: only the AVG of a BIGINT column; a Double or Float label alone
               // does not widen (Bug #82569), the source sql type is needed (Bug #83756)
               boolean expected = f == AggregateFormula.AVG && XSchema.LONG.equals(type);
               assertEquals(expected, AggregateRef.needsBigintCast(db, f, type),
                            db + " " + f + " " + type);
            }
         }

         assertFalse(AggregateRef.needsBigintCast(db, AggregateFormula.COUNT_ALL, XSchema.INTEGER));
         assertFalse(AggregateRef.needsBigintCast(db, AggregateFormula.SUMWT, XSchema.INTEGER));
         assertFalse(AggregateRef.needsBigintCast(db, AggregateFormula.MAX, XSchema.INTEGER));
      }

      // informix extends the db2 helper, sybase, h2, oracle and an unknown helper: unchanged
      for(String db : new String[] { "informix", "sybase", "h2", "oracle", "mysql", "postgresql", null }) {
         assertFalse(AggregateRef.needsBigintCast(db, AggregateFormula.SUM, XSchema.INTEGER), db);
         assertFalse(AggregateRef.needsBigintCast(db, AggregateFormula.AVG, XSchema.INTEGER), db);
      }
   }

   @Test
   void aggregateRefText() {
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.SUM);
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);
      AggregateRef cnt = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.COUNT_ALL);
      assertEquals("SUM((t.v) + CAST(0 AS BIGINT))", sum.getExpression(helper("sql server"), XSchema.INTEGER));
      assertEquals("SUM((t.v) + CAST(0 AS BIGINT))", sum.getExpression(helper("db2"), XSchema.SHORT));
      assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper("derby"), XSchema.BYTE));
      assertEquals("SUM(t.v)", sum.getExpression(helper("informix"), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper("sybase"), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper("h2"), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper("oracle"), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper(null), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper("sql server"), XSchema.STRING));
      assertEquals("SUM(t.v)", sum.getExpression(helper("sql server"), null));
      assertEquals("SUM(t.v)", sum.getExpression(helper("sql server"), XSchema.DOUBLE));
      assertEquals("SUM(t.v)", sum.getExpression(helper("sql server"), XSchema.LONG));
      assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper("sql server"), XSchema.LONG));
      assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper("db2"), XSchema.LONG));
      assertEquals("AVG(t.v)", avg.getExpression(helper("postgresql"), XSchema.LONG));
      // the label alone does not widen a Double column (Bug #82569)
      assertEquals("AVG(t.v)", avg.getExpression(helper("sql server"), XSchema.DOUBLE));
      assertEquals("COUNT(t.v)", cnt.getExpression(helper("sql server"), XSchema.INTEGER));
      // the one argument form is what every other caller still gets
      assertEquals("SUM(t.v)", sum.getExpression(helper("sql server")));
   }

   /**
    * Bug #83756, a BIGINT column whose worksheet type was changed to Double or Float is still
    * BIGINT in the database and is widened by its source sql type. A DECIMAL (or unknown
    * source type) column labelled Double stays unchanged (Bug #82569).
    */
   @Test
   void relabelledIntegralColumnIsWidenedBySourceType() {
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.SUM);
      int[] integral = { Types.BIGINT, Types.INTEGER, Types.SMALLINT, Types.TINYINT };
      int[] other = { Types.DECIMAL, Types.NUMERIC, Types.DOUBLE, Types.FLOAT, Types.REAL,
                      Types.VARCHAR, Types.NULL };

      for(String db : new String[] { "sql server", "db2", "derby" }) {
         for(String type : new String[] { XSchema.DOUBLE, XSchema.FLOAT }) {
            for(int sqlType : integral) {
               assertEquals("AVG((t.v) + CAST(0 AS FLOAT))",
                            avg.getExpression(helper(db), type, sqlType), db + " " + type + " " + sqlType);
               // a SUM only needs widening when the source is narrower than BIGINT
               assertEquals(sqlType == Types.BIGINT ? "SUM(t.v)" : "SUM((t.v) + CAST(0 AS BIGINT))",
                            sum.getExpression(helper(db), type, sqlType), db + " " + type + " " + sqlType);
            }

            for(int sqlType : other) {
               assertEquals("AVG(t.v)", avg.getExpression(helper(db), type, sqlType),
                            db + " " + type + " " + sqlType);
            }
         }
      }

      assertEquals("AVG(t.v)", avg.getExpression(helper("postgresql"), XSchema.DOUBLE, Types.BIGINT));
      assertEquals("AVG(t.v)", avg.getExpression(helper("oracle"), XSchema.DOUBLE, Types.BIGINT));
   }

   /**
    * Bug #83756 (feedback), a column labelled Double or Float whose source type cannot be
    * resolved (free sql column, mirror, viewsheet table) is widened: AVG by FLOAT, SUM by
    * BIGINT. A known DECIMAL source and the other databases stay unchanged.
    */
   @Test
   void unknownSourceTypeIsWidened() {
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.SUM);

      for(String db : new String[] { "sql server", "db2", "derby" }) {
         for(String type : new String[] { XSchema.DOUBLE, XSchema.FLOAT }) {
            assertEquals("AVG((t.v) + CAST(0 AS FLOAT))",
                         avg.getExpression(helper(db), type, AggregateRef.UNKNOWN_SQL_TYPE));
            assertEquals("SUM((t.v) + CAST(0 AS BIGINT))",
                         sum.getExpression(helper(db), type, AggregateRef.UNKNOWN_SQL_TYPE));
            assertEquals("AVG(t.v)", avg.getExpression(helper(db), type, Types.DECIMAL));
         }
      }

      assertEquals("AVG(t.v)",
                   avg.getExpression(helper("postgresql"), XSchema.DOUBLE, AggregateRef.UNKNOWN_SQL_TYPE));
      assertEquals("SUM(t.v)",
                   sum.getExpression(helper("mysql"), XSchema.DOUBLE, AggregateRef.UNKNOWN_SQL_TYPE));
      assertEquals("AVG(t.v)", avg.getExpression(helper("sql server"), XSchema.STRING,
                                                 AggregateRef.UNKNOWN_SQL_TYPE));
      assertTrue(AggregateRef.isNonIntegralCast("CAST(a AS DECIMAL(20,4))"));
      assertTrue(AggregateRef.isNonIntegralCast(" cast(a as float)"));
      assertFalse(AggregateRef.isNonIntegralCast("CAST(a AS BIGINT)"));
      assertFalse(AggregateRef.isNonIntegralCast("a * 2"));
      assertFalse(AggregateRef.isNonIntegralCast(null));
   }

   /**
    * Bug #83756, an expression column that is a single cast to an integer type is integral
    * though its sql type is unknown; any other expression is not.
    */
   @Test
   void castExpressionIsIntegral() {
      assertEquals(Types.BIGINT, AggregateRef.getCastIntegralSqlType("CAST(O_ORDERKEY AS BIGINT)"));
      assertEquals(Types.INTEGER, AggregateRef.getCastIntegralSqlType(" cast( a + (b * 2) as int ) "));
      assertEquals(Types.INTEGER, AggregateRef.getCastIntegralSqlType("CAST(a AS INTEGER)"));
      assertEquals(Types.SMALLINT, AggregateRef.getCastIntegralSqlType("CAST(a AS SMALLINT)"));
      assertEquals(Types.NULL, AggregateRef.getCastIntegralSqlType("CAST(a AS DECIMAL(20,4))"));
      assertEquals(Types.NULL, AggregateRef.getCastIntegralSqlType("CAST(a AS BIGINT) / 3.0"));
      assertEquals(Types.NULL, AggregateRef.getCastIntegralSqlType("a * 2"));
      assertEquals(Types.NULL, AggregateRef.getCastIntegralSqlType(null));
   }

   /**
    * The type PreAssetQuery gives the aggregate is the type of the table's column (findColumn):
    * an expression column typed integer in the dialog carries it, an untyped one is a string.
    */
   @Test
   void expressionColumnTyping() {
      ExpressionRef typed = new ExpressionRef(null, "INTV");
      typed.setExpression("CAST(2000000000 AS INTEGER)");
      typed.setDataType(XSchema.INTEGER);
      ColumnRef typedCol = new ColumnRef(typed);
      assertEquals(XSchema.INTEGER, typedCol.getDataType());
      assertTrue(AggregateRef.needsBigintCast("sql server", AggregateFormula.SUM, typedCol.getDataType()));

      ExpressionRef untyped = new ExpressionRef(null, "INTV");
      untyped.setExpression("CAST(2000000000 AS INTEGER)");
      ColumnRef untypedCol = new ColumnRef(untyped);
      assertFalse(AggregateRef.needsBigintCast("sql server", AggregateFormula.SUM, untypedCol.getDataType()));
   }

   /**
    * Bug #82569, the declared type of a column does not tell the type of its value, a decimal
    * declared Integer must keep its fraction: every integral-declared SUM/AVG is widened by a
    * BIGINT zero, never narrowed by a cast.
    */
   @Test
   void columnIsWidenedNotNarrowed() {
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.SUM);
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);

      for(String db : new String[] { "sql server", "db2", "derby" }) {
         for(String type : new String[] { XSchema.INTEGER, XSchema.SHORT, XSchema.BYTE }) {
            assertEquals("SUM((t.v) + CAST(0 AS BIGINT))", sum.getExpression(helper(db), type));
            assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper(db), type));
         }

         assertEquals("SUM(t.v)", sum.getExpression(helper(db), XSchema.DOUBLE));
         assertEquals("SUM(t.v)", sum.getExpression(helper(db), null));
      }

      assertEquals("SUM(t.v)", sum.getExpression(helper("oracle"), XSchema.INTEGER));
      assertEquals("SUM(t.v)", sum.getExpression(helper("informix"), XSchema.INTEGER));
   }

   /**
    * The widened expression text is kept as it is in the select, having and order by clause on
    * every widened helper, and it is not taken for the widened column of a physical column.
    */
   @ParameterizedTest
   @ValueSource(strings = { "sql server", "db2", "derby" })
   void widenedExpressionTextRoundTrips(String db) {
      String agg = "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))";
      String generated = regenerate(aggregateSql(db, agg, null, true, true));
      assertEquals("select " + agg + ", t.k from t group by t.k having " + agg + " > 0 order by " +
                      agg + " desc",
                   generated);

      String avg = "AVG((t.v * 2 + t.s) + CAST(0 AS FLOAT))";
      generated = regenerate(aggregateSql(db, avg, null, true, true));
      assertEquals("select " + avg + ", t.k from t group by t.k having " + avg + " > 0 order by " +
                      avg + " desc",
                   generated);
   }

   /**
    * A decimal expression declared Integer sums to the decimal total on Derby, and the integer
    * expression over the int range does not overflow.
    */
   @Test
   void derbyExecutesWidenedExpression() throws Exception {
      String dec = regenerate(aggregateSql(
         "derby", "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))", null, true, true));

      try(ResultSet rs = stmt.executeQuery(dec)) {
         assertTrue(rs.next(), dec);
         assertEquals(0, new java.math.BigDecimal("9.00").compareTo(rs.getBigDecimal(1)), dec);
      }

      String big = regenerate(aggregateSql(
         "derby", "SUM((CAST(2000000000 AS INTEGER)) + CAST(0 AS BIGINT))", null, true, true));

      try(ResultSet rs = stmt.executeQuery(big)) {
         assertTrue(rs.next(), big);
         assertEquals(12000000000L, rs.getLong(1), big);
      }
   }

   /**
    * A plain column written quoted: the select, order by and having text are the same widened
    * text, and the quoted MixedCase column is kept as written.
    */
   @Test
   void derbyQuotedMixedCaseColumn() throws Exception {
      String agg = "SUM((t.\"MixedCase\") + CAST(0 AS BIGINT))";
      UniformSQL sql = aggregateSql("derby", agg, "MixedCase", true, true);
      String generated = regenerate(sql);
      assertEquals("select SUM((t.\"MixedCase\") + CAST(0 AS BIGINT)), t.k from t " +
                      "group by t.k having SUM((t.\"MixedCase\") + CAST(0 AS BIGINT)) > 0 " +
                      "order by SUM((t.\"MixedCase\") + CAST(0 AS BIGINT)) desc",
                   generated);
      assertEquals(1, countOf(generated, "having " + agg + " > 0"));
      assertEquals(1, countOf(generated, "order by " + agg + " desc"));
      assertEquals(1, countOf(generated, "select " + agg + ","));

      try(ResultSet rs = stmt.executeQuery(generated)) {
         assertTrue(rs.next(), generated);
         assertEquals(12000000000L, rs.getLong(1), generated);
      }
   }

   /**
    * The widened text of a quoted mixed case column, and of an avg, keeps its column on every
    * widened helper (the getValidAggregate repair of Bug #77786 and #82390 for the new text).
    */
   @ParameterizedTest
   @ValueSource(strings = { "sql server", "db2", "derby" })
   void quotedColumnRoundTripsOnEveryHelper(String db) {
      for(String formula : new String[] { "SUM", "AVG" }) {
         String zero = "SUM".equals(formula) ? "BIGINT" : "FLOAT";
         String agg = formula + "((t.\"MixedCase\") + CAST(0 AS " + zero + "))";
         String generated = regenerate(aggregateSql(db, agg, "MixedCase", true, true));
         assertEquals(3, countOf(generated, agg), db + ": " + generated);
      }
   }

   /**
    * Bug #83222, the pushed AVG of an integral column returns the fraction: the operand is
    * widened by a FLOAT zero, a SUM stays BIGINT, and the Derby text of a SHORT column
    * returns the fraction when executed.
    */
   @Test
   void averageIsWidenedToFloat() throws Exception {
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.SUM);

      for(String db : new String[] { "sql server", "db2" }) {
         assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper(db), XSchema.INTEGER));
         assertEquals("SUM((t.v) + CAST(0 AS BIGINT))", sum.getExpression(helper(db), XSchema.INTEGER));
      }

      assertEquals("CAST(0 AS FLOAT)", AggregateRef.getWideningLiteral(AggregateFormula.AVG));
      assertEquals("CAST(0 AS BIGINT)", AggregateRef.getWideningLiteral(AggregateFormula.SUM));

      stmt.execute("create table a (s smallint)");

      try {
         stmt.execute("insert into a values (1), (2)");
         String agg = avg.getExpression(helper("derby"), XSchema.SHORT).replace("t.v", "a.s");
         String sql = "select " + agg + " from a";

         try(ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            assertEquals(1.5, rs.getDouble(1), 0.0001, sql);
         }
      }
      finally {
         stmt.execute("drop table a");
      }
   }

   /** Bug #83552, the pushed AVG of a BIGINT column returns the fraction on Derby. */
   @Test
   void bigintAverageKeepsFraction() throws Exception {
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);
      stmt.execute("create table b (s bigint)");

      try {
         stmt.execute("insert into b values (1), (2)");
         String agg = avg.getExpression(helper("derby"), XSchema.LONG).replace("t.v", "b.s");
         String sql = "select " + agg + " from b";

         try(ResultSet rs = stmt.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            assertEquals(1.5, rs.getDouble(1), 0.0001, sql);
         }
      }
      finally {
         stmt.execute("drop table b");
      }
   }

   /**
    * With formula.avg.keep.type the integral average is intended and the BIGINT text is kept.
    * The property is read once when the formula is created, so the flag is set directly.
    */
   @Test
   void keepTypeKeepsBigintAverage() throws Exception {
      java.lang.reflect.Field field = AggregateFormula.AVG.getClass().getDeclaredField("keepType");
      field.setAccessible(true);
      boolean old = field.getBoolean(AggregateFormula.AVG);
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef("t", "v")), AggregateFormula.AVG);

      try {
         field.setBoolean(AggregateFormula.AVG, true);
         assertEquals("CAST(0 AS BIGINT)", AggregateRef.getWideningLiteral(AggregateFormula.AVG));
         assertEquals("AVG((t.v) + CAST(0 AS BIGINT))", avg.getExpression(helper("sql server"), XSchema.INTEGER));
         assertEquals("AVG((t.v) + CAST(0 AS BIGINT))", avg.getExpression(helper("db2"), XSchema.INTEGER));
      }
      finally {
         field.setBoolean(AggregateFormula.AVG, old);
      }

      assertEquals("AVG((t.v) + CAST(0 AS FLOAT))", avg.getExpression(helper("db2"), XSchema.INTEGER));
   }

   /**
    * The AVG text of a very long quoted column is repaired and widened again by FLOAT, not
    * BIGINT; the BIGINT text of an older save is still repaired.
    */
   @ParameterizedTest
   @ValueSource(strings = { "sql server", "db2", "derby" })
   void floatWidenedAverageRoundTrips(String db) {
      String agg = "AVG((t.\"MixedCase\") + CAST(0 AS FLOAT))";
      String generated = regenerate(aggregateSql(db, agg, "MixedCase", true, true));
      assertEquals(3, countOf(generated, agg), db + ": " + generated);
      assertFalse(generated.toLowerCase().contains("bigint"), generated);

      String old = "AVG((t.\"MixedCase\") + CAST(0 AS BIGINT))";
      generated = regenerate(aggregateSql(db, old, "MixedCase", true, true));
      assertEquals(3, countOf(generated, old), db + ": " + generated);
   }

   /**
    * The widened SUM is pushed through the generated SQL and the sum exceeds the int range.
    */
   @ParameterizedTest
   @ValueSource(strings = { "v", "s" })
   void derbyExecutesWidenedSum(String column) throws Exception {
      String agg = "SUM((t." + column + ") + CAST(0 AS BIGINT))";
      String generated = regenerate(aggregateSql("derby", agg, null, true, true));
      long expected = "v".equals(column) ? 12000000000L : 180000L;

      try(ResultSet rs = stmt.executeQuery(generated)) {
         assertTrue(rs.next(), generated);
         assertEquals(expected, rs.getLong(1), generated);
      }

      // the same sum without the cast is the reported failure on Derby
      String plain = regenerate(aggregateSql("derby", "SUM(t.v)", null, false, false));

      if("v".equals(column)) {
         SQLException ex = assertThrows(SQLException.class, () -> stmt.executeQuery(plain).next());
         assertEquals("22003", ex.getSQLState());
      }
   }

   /**
    * The widened text of a column of another helper's generation is repaired as the plain one.
    */
   @Test
   void otherHelpersKeepTheirTextAndWidenedHelpersCast() throws Exception {
      for(String db : new String[] { "sql server", "db2", "derby" }) {
         String generated = regenerate(aggregateSql(db, "SUM((t.v) + CAST(0 AS BIGINT))", null, false, false));
         assertEquals(1, countOf(generated.toLowerCase(), "sum((t.v) + cast(0 as bigint))"),
                      db + ": " + generated);
      }

      for(String db : new String[] { "informix", "sybase", "h2", "oracle" }) {
         String generated = regenerate(aggregateSql(db, "SUM(t.v)", null, false, false));
         assertFalse(generated.toLowerCase().contains("bigint"), db + ": " + generated);
      }
   }

   // select t.k, <agg> from t group by t.k [having agg > 0] [order by agg desc]
   private static UniformSQL aggregateSql(String db, String agg, String quotedSegment,
                                          boolean having, boolean order)
   {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(source(db));
      sql.addTable("t");
      JDBCSelection selection = (JDBCSelection) sql.getSelection();
      selection.addColumn("t.k");
      selection.setTable("t.k", "t");
      int index = selection.addColumn(agg);
      selection.setExpression(index, false);
      selection.setAggregate(agg, true);

      if(quotedSegment != null) {
         selection.setQuotedAggregate(index, quotedSegment);
      }

      sql.setGroupBy(new Object[] { "t.k" });

      if(having) {
         XFilterNode condition = new XBinaryCondition(new XExpression(agg, XExpression.EXPRESSION),
                                                      new XExpression("0", XExpression.VALUE), ">");
         condition.setClause(XFilterNode.HAVING);
         sql.setHaving(condition);
      }

      if(order) {
         sql.setOrderBy(agg, "desc");
      }

      return sql;
   }

   private static int countOf(String text, String part) {
      int count = 0;

      for(int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
         count++;
      }

      return count;
   }

   private static String regenerate(UniformSQL sql) {
      sql.clearSQLString();
      return sql.getSQLString().replaceAll("\\s+", " ").trim();
   }

   private static AggregateHelper helper(String type) {
      return new AggregateHelper() {
         @Override
         public String getColumnString(DataRef column) {
            return column == null ? null : "t.v";
         }

         @Override
         public String getDBType() {
            return type;
         }

         @Override
         public String getAggregateFunction(String func) {
            return null;
         }
      };
   }

   private static JDBCDataSource source(String product) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("ds82390" + product);
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:memory:x");
      ds.setRuntimeProductName(product);
      // otherwise the oracle helper asks the repository for it
      ds.setProductVersion("10.0");
      return ds;
   }

   private static Connection conn;
   private static Statement stmt;

   @Configuration
   static class Beans {
      @Bean
      Config config() {
         Config config = mock(Config.class);
         when(config.getJDBCType(any())).thenReturn("H2");
         return config;
      }

      @Bean
      CredentialService credentialService() {
         CredentialService service = mock(CredentialService.class);
         when(service.createCredential(any(), anyBoolean())).thenAnswer(inv -> new LocalPasswordCredential());
         return service;
      }

      @Bean
      XRepository repository() {
         return mock(XRepository.class);
      }
   }
}
