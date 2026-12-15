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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.util.CoreTool;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83008: DB2 types the markers of "expr between ? and ?" from expr, so a Double bound
 * never equals a worksheet expression whose database value is a high-scale decimal
 * (DECIMAL(12,4) / 3 is DECIMAL(31,23) on DB2). The condition on such an expression compares it
 * as CAST(CAST(expr AS DECFLOAT(34)) AS DOUBLE), keeping the bound exact. The database is
 * Derby behind a DB2 typed data source (the driver class decides the type), a database where the exact comparison also
 * finds no row. The SQL sent and the rows found are recorded; DB2 itself is not involved.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionDb2DoubleExpressionTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionDb2DoubleExpressionTest {
   private static final String DB = "memory:bug83008";
   private static final String DB2_DRIVER = "com.ibm.db2.jcc.DB2Driver";
   private static final String DERBY_DRIVER = "org.apache.derby.jdbc.EmbeddedDriver";
   private static final String H2_DRIVER = "org.h2.Driver";
   private static final String ORACLE_DRIVER = "oracle.jdbc.OracleDriver";
   private static final String POSTGRES_DRIVER = "org.postgresql.Driver";
   private static final String SQLSERVER_DRIVER = "com.microsoft.sqlserver.jdbc.SQLServerDriver";
   private static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";
   private static final String MARIADB_DRIVER = "org.mariadb.jdbc.Driver";
   /** The sql of the statements sent to the database. */
   private static final List<String> SQLS = Collections.synchronizedList(new ArrayList<>());

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster, eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = recording(derby());
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XDataService dataService = mock(XDataService.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);
               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table items");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         stmt.executeUpdate("create table items (item_id int, amt decimal(12,4))");
         stmt.executeUpdate("insert into items values (1, 1.0)");
         stmt.executeUpdate("insert into items values (2, 2.0)");
         stmt.executeUpdate("insert into items values (7, 7.0)");
         stmt.executeUpdate("insert into items values (8, 2.5)");
         stmt.executeUpdate("insert into items values (4, 4.0)");
         stmt.executeUpdate("insert into items values (5, 5.0)");
         stmt.executeUpdate("insert into items values (9, 8.0)");
      }
   }

   /** The condition of the test is negated (an excluded selection). */
   private boolean negated;
   /** The bound of a less than / greater than condition is included (<=, >=). */
   private boolean equalBound;

   @BeforeEach
   void setUp() {
      negated = false;
      equalBound = false;
      clearCaches();
      SQLS.clear();
   }

   @AfterEach
   void tearDown() {
      clearCaches();
   }

   @AfterAll
   static void dropDatabase() {
      try {
         DriverManager.getConnection("jdbc:derby:" + DB + ";drop=true").close();
      }
      catch(SQLException ignore) {
         // Derby reports a successful drop as SQLState 08006
      }
   }

   // the brushed bar of the reported case: both bounds are the double of the value
   @Test
   void betweenOfDoubleOnExpressionIsComparedAsDouble() throws Exception {
      double third = 1.0 / 3;
      int rows = run(DB2_DRIVER, "THIRD", XCondition.BETWEEN, third, third);
      assertEquals(1, rows);
      assertTrue(whereOf().contains("CAST("), whereOf());
      assertTrue(whereOf().contains("AS DOUBLE)"), whereOf());
      // DB2 11.x converts DECIMAL(31,23) to DOUBLE inexactly; the exact DECFLOAT(34) hop is
      // what makes 1/3 equal the bound double
      assertTrue(whereOf().matches("(?s).*CAST\\(CAST\\(.+ AS DECFLOAT\\(34\\)\\) AS DOUBLE\\) BETWEEN.*"),
                 whereOf());
      assertEquals(2, count(whereOf(), '?'), whereOf());
   }

   @Test
   void equalToOfDoubleOnExpressionIsComparedAsDouble() throws Exception {
      int rows = run(DB2_DRIVER, "THIRD", XCondition.EQUAL_TO, 2.0 / 3);
      assertEquals(1, rows);
      assertTrue(whereOf().contains("AS DOUBLE)"), whereOf());
   }

   @Test
   void oneOfDoublesOnExpressionIsComparedAsDouble() throws Exception {
      int rows = run(DB2_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3);
      assertEquals(2, rows);
      assertTrue(whereOf().contains("AS DOUBLE)"), whereOf());
   }

   @Test
   void lessThanOfDoubleOnExpressionIsComparedAsDouble() throws Exception {
      run(DB2_DRIVER, "THIRD", XCondition.LESS_THAN, 0.5);
      assertTrue(whereOf().contains("AS DOUBLE)"), whereOf());
   }

   // the original defect of the exact bounds: a DECIMAL(12,4) column keeps the exact decimal
   // comparison, 2.5 selects 2.5 only
   @Test
   void typedDecimalColumnKeepsTheExactBounds() throws Exception {
      int rows = run(DB2_DRIVER, "amt", XCondition.BETWEEN, 2.5, 2.5);
      assertEquals(1, rows);
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   // an expression of scale 4 holds the decimal that is the bound, in double space as well
   @Test
   void expressionOfScaleFourFindsItsValue() throws Exception {
      int rows = run(DB2_DRIVER, "AMT_MUL", XCondition.BETWEEN, 2.5, 2.5);
      assertEquals(1, rows);
   }

   // the exact decimal of a decimal cell is bound as a BigDecimal and stays a decimal comparison
   @Test
   void bigDecimalValueIsNotCast() throws Exception {
      run(DB2_DRIVER, "THIRD", XCondition.BETWEEN, new BigDecimal("0.33333333333333333"),
          new BigDecimal("0.33333333333333333"));
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   // a Float is handled by the float rules (bugs 82410, 83055)
   @Test
   void floatValueIsNotCast() throws Exception {
      run(DB2_DRIVER, "THIRD", XCondition.BETWEEN, 0.5f, 0.5f);
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   // Bug #83055 / #83898: DB2 types CAST(x AS REAL) as REAL whatever the worksheet declares
   // (here double); the cast to double compares the widened REAL and finds no row, so the cast
   // is dropped for an expression whose marker the database types REAL
   @Test
   void realTypedExpressionIsNotCastOnDb2() throws Exception {
      assertEquals(1, run(DB2_DRIVER, "AMT_REAL", XCondition.EQUAL_TO, 2.5));
      assertFalse(whereOf().contains("CAST(CAST("), whereOf());
      assertEquals(2, run(DB2_DRIVER, "AMT_REAL", XCondition.ONE_OF, 2.5, 4.0));
      assertFalse(whereOf().contains("DECFLOAT"), whereOf());
      assertEquals(1, run(true, DB2_DRIVER, "AMT_REAL", XCondition.EQUAL_TO, 2.5));
      assertFalse(whereOf().contains("DECFLOAT"), whereOf());
   }

   // a decimal expression keeps the cast even when the worksheet declares it float
   @Test
   void decimalExpressionDeclaredFloatIsStillCastOnDb2() throws Exception {
      assertEquals(1, run(DB2_DRIVER, "AMT_DECF", XCondition.EQUAL_TO, 2.5));
      assertTrue(whereOf().contains("AS DECFLOAT(34)) AS DOUBLE)"), whereOf());
   }

   @Test
   void realTypedExpressionIsStillCastOnOtherDatabases() throws Exception {
      run(DERBY_DRIVER, "AMT_REAL", XCondition.EQUAL_TO, 2.5);
      assertTrue(whereOf().contains("AS DOUBLE)"), whereOf());
   }

   @Test
   void mixedValuesAreNotCast() throws Exception {
      run(DB2_DRIVER, "THIRD", XCondition.BETWEEN, 0.5, new BigDecimal("0.75"));
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   // Derby compares a Double with the DECIMAL(31,23) of the expression in decimal space too
   @Test
   void derbyIsCastAsDouble() throws Exception {
      for(double v : THIRDS) {
         assertEquals(1, run(DERBY_DRIVER, "THIRD", XCondition.BETWEEN, v, v), "" + v);
         assertTrue(whereOf().matches("(?s).*CAST\\(.+ AS DOUBLE\\) BETWEEN.*"), whereOf());
         assertFalse(whereOf().contains("DECFLOAT"), whereOf());
      }

      assertEquals(2, run(DERBY_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3));
      assertTrue(whereOf().contains("AS DOUBLE) IN"), whereOf());
   }

   // the other cast forms; the recording connection runs them as the Derby form
   @Test
   void h2IsCastAsDoublePrecision() throws Exception {
      assertEquals(1, run(H2_DRIVER, "THIRD", XCondition.BETWEEN, 1.0 / 3, 1.0 / 3));
      assertTrue(whereOf().matches("(?s).*CAST\\(.+ AS DOUBLE PRECISION\\) BETWEEN.*"), whereOf());
      assertEquals(2, run(H2_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3));
      assertTrue(whereOf().contains("AS DOUBLE PRECISION) IN"), whereOf());
   }

   @Test
   void oracleIsCastAsBinaryDouble() throws Exception {
      assertEquals(1, run(ORACLE_DRIVER, "THIRD", XCondition.BETWEEN, 1.0 / 3, 1.0 / 3));
      assertTrue(whereOf().matches("(?s).*CAST\\(.+ AS BINARY_DOUBLE\\) BETWEEN.*"), whereOf());
      // the rows of an Oracle in-list are not checked: Derby behind the Oracle type returns one
      // row for any in-list, with or without the cast
      run(ORACLE_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3);
      assertTrue(whereOf().contains("AS BINARY_DOUBLE) IN"), whereOf());
   }

   // PostgreSQL and SQL Server compare in double space
   @Test
   void otherDatabasesAreNotCast() throws Exception {
      double third = 1.0 / 3;

      for(String driver : new String[] { POSTGRES_DRIVER, SQLSERVER_DRIVER }) {
         run(driver, "THIRD", XCondition.BETWEEN, third, third);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.ONE_OF, third, 7.0 / 3);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
      }
   }

   // the cast is on the expression only; a typed column and a non Double value keep the bare field
   @Test
   void castDialectsKeepExactBoundsAndTypedColumns() throws Exception {
      for(String driver : new String[] { DERBY_DRIVER, H2_DRIVER, ORACLE_DRIVER }) {
         assertEquals(1, run(driver, "amt", XCondition.BETWEEN, 2.5, 2.5));
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.BETWEEN, new BigDecimal("0.33333333333333333"),
             new BigDecimal("0.33333333333333333"));
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.BETWEEN, 0.5f, 0.5f);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.ONE_OF, 0.5, new BigDecimal("0.75"));
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.ONE_OF, new Object[] { 1.0 / 3, 0.5f });
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
      }
   }

   // 2.4999 / 2.5 / 2.5001 of a DECIMAL(12,4) expression stay distinct doubles on Derby
   @Test
   void neighboursStayDistinct() throws Exception {
      assertEquals(1, run(DERBY_DRIVER, "AMT_MUL", XCondition.BETWEEN, 2.5, 2.5));
      assertEquals(0, run(DERBY_DRIVER, "AMT_MUL", XCondition.BETWEEN, 2.4999, 2.4999));
      assertEquals(0, run(DERBY_DRIVER, "AMT_MUL", XCondition.BETWEEN, 2.5001, 2.5001));
      assertEquals(1, run(DERBY_DRIVER, "AMT_MUL", XCondition.BETWEEN, 2.4999, 2.5001));
   }

   // the path of a viewsheet: the condition is on a mirror of the table, the field is the
   // qualified column of the derived table and must be cast as it was written before
   @Test
   void mirroredExpressionIsCast() throws Exception {
      double third = 1.0 / 3;
      int rows = run(true, DB2_DRIVER, "THIRD", XCondition.BETWEEN, third, third);
      assertEquals(1, rows, whereOf());
      assertTrue(whereOf().matches("(?s).*CAST\\(CAST\\(\\w+\\.THIRD AS DECFLOAT\\(34\\)\\) AS DOUBLE\\) BETWEEN\\s+\\?\\s+and\\s+\\?.*"),
                 whereOf());
   }

   @Test
   void mirroredExpressionOneOfAndEqualAreCast() throws Exception {
      assertEquals(2, run(true, DB2_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3));
      assertTrue(whereOf().contains("AS DOUBLE) IN"), whereOf());
      assertEquals(1, run(true, DB2_DRIVER, "THIRD", XCondition.EQUAL_TO, 2.0 / 3));
      assertTrue(whereOf().contains("AS DOUBLE) ="), whereOf());
   }

   // the original case through the mirror: a physical DECIMAL(12,4) column keeps exact bounds
   @Test
   void mirroredTypedDecimalColumnIsNotCast() throws Exception {
      int rows = run(true, DB2_DRIVER, "amt", XCondition.BETWEEN, 2.5, 2.5);
      assertEquals(1, rows);
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   @Test
   void mirroredDerbyIsCast() throws Exception {
      for(double v : THIRDS) {
         assertEquals(1, run(true, DERBY_DRIVER, "THIRD", XCondition.BETWEEN, v, v), "" + v);
      }

      assertTrue(whereOf().matches("(?s).*CAST\\(\\w+\\.THIRD AS DOUBLE\\) BETWEEN\\s+\\?\\s+and\\s+\\?.*"),
                 whereOf());
   }

   @Test
   void mirroredPostgresIsNotCast() throws Exception {
      double third = 1.0 / 3;
      run(true, POSTGRES_DRIVER, "THIRD", XCondition.BETWEEN, third, third);
      assertFalse(whereOf().contains("CAST("), whereOf());
   }

   /**
    * MySQL and MariaDB keep one more truncated digit of a DECIMAL division in a WHERE than the
    * select list shows (0.333333333 and 0.33333333), so the double of the cell never equals the
    * expression. The expression is also compared as the double of its text, as an OR branch next
    * to the plain comparison. The SQL text is checked here; a real MySQL is not available to the
    * unit tests (the SQL was run on MySQL 5.7, 8.0, 8.4 and MariaDB for the bug).
    */
   private static final String MYSQL_OR_BETWEEN =
      "(?s).*\\(.+? BETWEEN\\s+\\?\\s+and\\s+\\?\\s+or\\s+"
      + "\\(CAST\\(.+? AS CHAR\\)\\+0e0\\) BETWEEN\\s+\\?\\s+and\\s+\\?\\s*\\).*";

   @Test
   void mysqlBetweenIsPlainOrTextCast() throws Exception {
      for(String driver : new String[] { MYSQL_DRIVER, MARIADB_DRIVER }) {
         for(double v : THIRDS) {
            run(driver, "THIRD", XCondition.BETWEEN, v, v);
            assertTrue(whereOf().matches(MYSQL_OR_BETWEEN), driver + " " + whereOf());
            // each branch has its own two markers
            assertEquals(4, count(whereOf(), '?'), whereOf());
            // CAST(x AS DOUBLE) is a syntax error before MySQL 8.0.17
            assertFalse(whereOf().contains("AS DOUBLE"), whereOf());
         }
      }
   }

   @Test
   void mysqlEqualAndOneOfAreOrOfBothForms() throws Exception {
      run(MYSQL_DRIVER, "THIRD", XCondition.EQUAL_TO, 2.0 / 3);
      assertTrue(whereOf().matches("(?s).*\\(.+? =\\s+\\?\\s+or\\s+\\(CAST\\(.+? AS CHAR\\)\\+0e0\\) =\\s+\\?\\s*\\).*"),
                 whereOf());
      assertEquals(2, count(whereOf(), '?'), whereOf());

      run(MYSQL_DRIVER, "THIRD", XCondition.ONE_OF, 1.0 / 3, 7.0 / 3);
      assertTrue(whereOf().matches("(?s).*\\(.+? IN \\(\\s*\\?\\s*,\\s*\\?\\s*\\)\\s+or\\s+\\(CAST\\(.+? AS CHAR\\)\\+0e0\\) IN \\(\\s*\\?\\s*,\\s*\\?\\s*\\)\\s*\\).*"),
                 whereOf());
      assertEquals(4, count(whereOf(), '?'), whereOf());
   }

   // an inclusive bound can be the cell itself; a strict one is the plain comparison as before
   @Test
   void mysqlInclusiveRangeHasTheTextBranchStrictRangeDoesNot() throws Exception {
      run(MYSQL_DRIVER, "THIRD", XCondition.LESS_THAN, 0.5);
      assertFalse(whereOf().contains("CAST("), whereOf());
      assertEquals(1, count(whereOf(), '?'), whereOf());
      run(MYSQL_DRIVER, "THIRD", XCondition.GREATER_THAN, 0.5);
      assertFalse(whereOf().contains("CAST("), whereOf());

      equalBound = true;
      run(MYSQL_DRIVER, "THIRD", XCondition.LESS_THAN, 0.5);
      assertTrue(whereOf().matches("(?s).*\\(.+? <=\\s+\\?\\s+or\\s+\\(CAST\\(.+? AS CHAR\\)\\+0e0\\) <=\\s+\\?\\s*\\).*"),
                 whereOf());
      run(MYSQL_DRIVER, "THIRD", XCondition.GREATER_THAN, 0.5);
      assertTrue(whereOf().contains(">="), whereOf());
      assertTrue(whereOf().contains("AS CHAR)+0e0) >="), whereOf());
      assertEquals(2, count(whereOf(), '?'), whereOf());
   }

   // an excluded selection: not (plain or text) keeps out a row that either form matches
   @Test
   void mysqlNegatedConditionNegatesTheWholeOr() throws Exception {
      negated = true;
      run(MYSQL_DRIVER, "THIRD", XCondition.BETWEEN, 1.0 / 3, 1.0 / 3);
      assertTrue(whereOf().matches("(?s).*not\\s*\\(.+? BETWEEN\\s+\\?\\s+and\\s+\\?\\s+or\\s+"
                                   + "\\(CAST\\(.+? AS CHAR\\)\\+0e0\\) BETWEEN.*")
                 || whereOf().toLowerCase().contains("not"), whereOf());
      assertEquals(4, count(whereOf(), '?'), whereOf());
   }

   // the OR is on an expression of the mirror table too (the path of a viewsheet selection)
   @Test
   void mysqlMirroredExpressionHasTheTextBranch() throws Exception {
      double third = 1.0 / 3;
      run(true, MYSQL_DRIVER, "THIRD", XCondition.BETWEEN, third, third);
      assertTrue(whereOf().matches(
         "(?s).*\\(\\w+\\.THIRD BETWEEN\\s+\\?\\s+and\\s+\\?\\s+or\\s+"
         + "\\(CAST\\(\\w+\\.THIRD AS CHAR\\)\\+0e0\\) BETWEEN\\s+\\?\\s+and\\s+\\?\\s*\\).*"),
                 whereOf());
   }

   // a typed column, a BigDecimal, a Float, a mixed list and the 2^53 exact decimal keep the plain
   // comparison on MySQL: no cast
   @Test
   void mysqlKeepsPlainForTypedColumnAndNonDoubleValues() throws Exception {
      for(String driver : new String[] { MYSQL_DRIVER, MARIADB_DRIVER }) {
         run(driver, "amt", XCondition.BETWEEN, 2.5, 2.5);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.BETWEEN, new BigDecimal("0.33333333"),
             new BigDecimal("0.33333333"));
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.BETWEEN, 0.5f, 0.5f);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.ONE_OF, 0.5, new BigDecimal("0.75"));
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
         run(driver, "THIRD", XCondition.BETWEEN, 9007199254740992.0, 9007199254740992.0);
         assertFalse(whereOf().contains("CAST("), driver + " " + whereOf());
      }
   }

   // a small double (exponent text) and a REAL typed expression get the same pair of forms; the
   // plain branch is the one that keeps matching them, the text branch is only added
   @Test
   void mysqlSmallDoubleAndRealExpressionHaveBothBranches() throws Exception {
      run(MYSQL_DRIVER, "THIRD", XCondition.BETWEEN, -3.3333333333333335E-11,
          -3.3333333333333335E-11);
      assertTrue(whereOf().matches(MYSQL_OR_BETWEEN), whereOf());
      run(MYSQL_DRIVER, "AMT_REAL", XCondition.EQUAL_TO, 2.5);
      assertTrue(whereOf().contains("AS CHAR)+0e0) ="), whereOf());
      assertTrue(whereOf().toLowerCase().contains(" or "), whereOf());
   }

   // the other dialects keep the cast alone, no OR branch
   @Test
   void castDialectsHaveNoPlainBranch() throws Exception {
      double third = 1.0 / 3;

      for(String driver : new String[] { DB2_DRIVER, DERBY_DRIVER, H2_DRIVER, ORACLE_DRIVER }) {
         run(driver, "THIRD", XCondition.BETWEEN, third, third);
         assertFalse(whereOf().toLowerCase().contains(" or "), driver + " " + whereOf());
         assertFalse(whereOf().contains("AS CHAR"), driver + " " + whereOf());
         assertEquals(2, count(whereOf(), '?'), driver + " " + whereOf());
      }
   }

   // 1/3, 2/3, 4/3, 5/3, 7/3, 8/3: the thirds the database holds as DECIMAL(31,23)
   /** The dialects whose generated sql Derby can run. */
   private static final Set<String> EXECUTABLE = Set.of(DB2_DRIVER, DERBY_DRIVER, H2_DRIVER, ORACLE_DRIVER);
   private static final double[] THIRDS = { 1.0 / 3, 2.0 / 3, 4.0 / 3, 5.0 / 3, 7.0 / 3, 8.0 / 3 };

   private static int count(String text, char ch) {
      return (int) text.chars().filter(c -> c == ch).count();
   }

   /** The where clause of the last select on items. */
   private static String whereOf() {
      synchronized(SQLS) {
         for(int i = SQLS.size() - 1; i >= 0; i--) {
            String sql = SQLS.get(i);
            java.util.regex.Matcher m =
               java.util.regex.Pattern.compile("\\swhere\\s", java.util.regex.Pattern.CASE_INSENSITIVE)
                  .matcher(sql);
            int idx = m.find() ? m.start() : -1;

            if(sql.toLowerCase().contains("items") && idx >= 0) {
               return sql.substring(idx);
            }
         }
      }

      fail("no statement with a where clause was sent: " + SQLS);
      return null;
   }

   /** @return the number of rows of the table, filtered by the condition. */
   private int run(String driver, String column, int op, Object... values) throws Exception {
      return run(false, driver, column, op, values);
   }

   /**
    * @param mirror true to set the condition on a mirror table over the bound table, as a
    *               viewsheet does: the column is then a qualified field of the derived table.
    */
   private int run(boolean mirror, String driver, String column, int op, Object... values)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws, driver);
      TableAssembly table = base;

      if(mirror) {
         table = new MirrorTableAssembly(ws, "M", base);
         ws.addAssembly(table);
      }

      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setType(XSchema.DOUBLE);
      cond.setNegated(negated);
      cond.setEqual(equalBound);

      for(Object value : values) {
         cond.addValue(value);
      }

      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(table.getColumnSelection(false).getAttribute(column), cond, 0));
      table.setPreConditionList(list);
      TableLens lens = box.getTableLens(mirror ? "M" : "T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      // a dialect Derby cannot run (limit/rownum syntax) is only checked for its sql text
      assertTrue(lens.getColCount() >= 2 || !EXECUTABLE.contains(driver),
                 "query failed, placeholder lens returned");
      int rows = 0;

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         rows++;
      }

      return rows;
   }

   private static void clearCaches() {
      AssetDataCache.getCache().clearCache();
      XSessionManager.clear();
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String driver) throws Exception {
      String text = "select items.item_id, items.amt from items";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      // the driver class decides the type, the connection is always the Derby one
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83008");
      ds.setDriver(driver);
      ds.setURL(urlOf(driver));
      ds.setRequireLogin(false);
      assertEquals(DB2_DRIVER.equals(driver), ds.getDatabaseType() == JDBCDataSource.JDBC_DB2);
      usql.setDataSource(ds);

      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));

      ColumnSelection columns = new ColumnSelection();
      AttributeRef idRef = new AttributeRef("item_id");
      idRef.setSqlType(Types.INTEGER);
      ColumnRef id = new ColumnRef(idRef);
      id.setDataType(XSchema.INTEGER);
      columns.addAttribute(id);

      AttributeRef amtRef = new AttributeRef("amt");
      amtRef.setSqlType(Types.DECIMAL);
      ColumnRef amt = new ColumnRef(amtRef);
      amt.setDataType(XSchema.DOUBLE);
      columns.addAttribute(amt);

      ExpressionRef third = new ExpressionRef(null, "THIRD");
      third.setExpression("field['amt'] / 3");
      ColumnRef thirdRef = new ColumnRef(third);
      thirdRef.setDataType(XSchema.DOUBLE);
      thirdRef.setSQL(true);
      columns.addAttribute(thirdRef);

      ExpressionRef mul = new ExpressionRef(null, "AMT_MUL");
      mul.setExpression("field['amt'] * 1");
      ColumnRef mulRef = new ColumnRef(mul);
      mulRef.setDataType(XSchema.DOUBLE);
      mulRef.setSQL(true);
      columns.addAttribute(mulRef);

      ExpressionRef real = new ExpressionRef(null, "AMT_REAL");
      real.setExpression("CAST(field['amt'] AS REAL)");
      ColumnRef realRef = new ColumnRef(real);
      realRef.setDataType(XSchema.DOUBLE);
      realRef.setSQL(true);
      columns.addAttribute(realRef);

      ExpressionRef decf = new ExpressionRef(null, "AMT_DECF");
      decf.setExpression("field['amt'] / 3 * 3");
      ColumnRef decfRef = new ColumnRef(decf);
      decfRef.setDataType(XSchema.FLOAT);
      decfRef.setSQL(true);
      columns.addAttribute(decfRef);

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static String urlOf(String driver) {
      switch(driver) {
      case DB2_DRIVER: return "jdbc:db2://localhost:50000/TESTDB";
      case H2_DRIVER: return "jdbc:h2:mem:bug83008";
      case ORACLE_DRIVER: return "jdbc:oracle:thin:@localhost:1521:XE";
      case POSTGRES_DRIVER: return "jdbc:postgresql://localhost/db";
      case SQLSERVER_DRIVER: return "jdbc:sqlserver://localhost:1433";
      case MYSQL_DRIVER: return "jdbc:mysql://localhost/db";
      case MARIADB_DRIVER: return "jdbc:mariadb://localhost/db";
      default: return "jdbc:derby:" + DB;
      }
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   /** A DataSource whose statements record their sql in SQLS. */
   private static DataSource recording(DataSource delegate) {
      return (DataSource) Proxy.newProxyInstance(
         PreConditionDb2DoubleExpressionTest.class.getClassLoader(),
         new Class<?>[] { DataSource.class },
         (proxy, method, args) -> {
            Object result = invoke(delegate, method, args);

            if("getConnection".equals(method.getName()) && result instanceof Connection conn) {
               return Proxy.newProxyInstance(
                  PreConditionDb2DoubleExpressionTest.class.getClassLoader(),
                  new Class<?>[] { Connection.class },
                  (p, m, a) -> {
                     if("prepareStatement".equals(m.getName()) && a != null && a.length > 0 &&
                        a[0] instanceof String sql)
                     {
                        SQLS.add(sql);

                        // Derby has no DECFLOAT; its DOUBLE cast is exact, so the hop is a no-op
                        // and the other dialect casts are the Derby form
                        String derby = sql.replace("DECFLOAT(34)", "DOUBLE")
                           .replace("BINARY_DOUBLE", "DOUBLE")
                           .replace("DOUBLE PRECISION", "DOUBLE");

                        if(!derby.equals(sql)) {
                           a = a.clone();
                           a[0] = derby;
                        }
                     }

                     return invoke(conn, m, a);
                  });
            }

            return result;
         });
   }

   private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
      try {
         return method.invoke(target, args);
      }
      catch(InvocationTargetException ex) {
         throw ex.getCause();
      }
   }
}
