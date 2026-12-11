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
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.XSessionManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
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
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82569, a pushed SUM or AVG over a SQL expression column declared Integer, Short or
 * Byte on SQL Server, DB2 and Derby was cast to BIGINT (Bug #82390), which cut the fraction
 * of a decimal expression before summing. The expression is now widened by adding a BIGINT
 * zero: the decimal is kept and the sum of integers still does not overflow. A physical column
 * keeps the CAST. The real chain runs on embedded Derby: AssetQuerySandbox ->
 * PreAssetQuery.merge -> JDBCHandler.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  Bug82569ExpressionAggregateTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class Bug82569ExpressionAggregateTest {
   private static final String DB = "memory:bug82569";
   private static final String[] STATES = { "NY", "CA", "TX", "nj", "Wa" };
   private static final int ROWS = 35;
   /** The SQL text of each query sent to the database. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());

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
         DataSource ds = derby();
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

      // runs the query's SQL on the Derby table with the real JDBCHandler
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XDataService dataService = mock(XDataService.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);

               if(query instanceof JDBCQuery jquery) {
                  SENT.add(jquery.getSQLAsString());
               }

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
            stmt.executeUpdate("drop table customers");
         }
         catch(Exception ignore) {
         }

         stmt.executeUpdate("create table customers (customer_id int, state varchar(10))");

         for(int id = 1; id <= ROWS; id++) {
            stmt.executeUpdate("insert into customers values (" + id + ", '" + state(id) + "')");
         }

         try {
            stmt.executeUpdate("drop table prices");
         }
         catch(Exception ignore) {
         }

         // a physical decimal column that the worksheet declares Integer, and null values
         stmt.executeUpdate("create table prices (\"Id\" int, \"Amt\" decimal(5,2), " +
                            "small smallint)");

         for(int id = 1; id <= ROWS; id++) {
            stmt.executeUpdate("insert into prices values (" + id + ", 1.50, " + id + ")");
         }

         stmt.executeUpdate("insert into prices values (100, null, null)");
      }
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
   }


   @Test
   void decimalExpressionDeclaredIntegerKeepsFraction() throws Exception {
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.INTEGER, AggregateFormula.SUM, 52.5,
                      "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
   }

   @Test
   void decimalExpressionDeclaredShortKeepsFraction() throws Exception {
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.SHORT, AggregateFormula.SUM, 52.5,
                      "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.SHORT, AggregateFormula.AVG, 1.5,
                      "AVG((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS FLOAT))");
   }

   @Test
   void decimalExpressionDeclaredByteKeepsFraction() throws Exception {
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.BYTE, AggregateFormula.SUM, 52.5,
                      "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.BYTE, AggregateFormula.AVG, 1.5,
                      "AVG((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS FLOAT))");
   }

   /** The control that always worked: declared Double is not widened. */
   @Test
   void decimalExpressionDeclaredDoubleIsUnchanged() throws Exception {
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.DOUBLE, AggregateFormula.SUM, 52.5,
                      "SUM(CAST(1.5 AS DECIMAL(5,2)))");
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.DOUBLE, AggregateFormula.AVG, 1.5,
                      "AVG(CAST(1.5 AS DECIMAL(5,2)))");
   }

   /** Bug #82390 stays fixed: the sum of integers over the int range does not overflow. */
   @Test
   void integerExpressionDoesNotOverflow() throws Exception {
      assertAggregate("CAST(2000000000 AS INTEGER)", XSchema.INTEGER, AggregateFormula.SUM,
                      70000000000.0,
                      "SUM((CAST(2000000000 AS INTEGER)) + CAST(0 AS BIGINT))");
   }

   /** A physical column is widened by the same text. */
   @Test
   void physicalColumnIsWidened() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      AggregateInfo ainfo = table.getAggregateInfo();
      table.setAggregate(true);
      ainfo.addAggregate(new AggregateRef(column(table, "customer_id"), AggregateFormula.SUM));
      TableLens lens = run(ws);
      assertEquals(630.0, value(lens), 0.0001, SENT.toString());
      assertTrue(SENT.stream().anyMatch(s -> s.contains("SUM((customers.customer_id) + CAST(0 AS BIGINT))")),
                 SENT.toString());
   }

   /**
    * The reported case: the expression is defined in T1 and aggregated in a mirror of T1, where
    * it is a plain column (not an expression) of the sub query.
    */
   @Test
   void mirrorOfDecimalExpressionDeclaredIntegerKeepsFraction() throws Exception {
      for(String type : new String[] { XSchema.INTEGER, XSchema.SHORT, XSchema.BYTE }) {
         assertMirror(type, AggregateFormula.SUM, 52.5);
         assertMirror(type, AggregateFormula.AVG, 1.5);
      }
   }

   /** The same expression aggregated after a join of two tables. */
   @Test
   void joinOfDecimalExpressionDeclaredIntegerKeepsFraction() throws Exception {
      assertJoin(AggregateFormula.SUM, 52.5);
      assertJoin(AggregateFormula.AVG, 1.5);
   }

   /** A physical column declared Integer over a DECIMAL column, quoted mixed case names. */
   @Test
   void physicalDecimalColumnDeclaredIntegerKeepsFraction() throws Exception {
      // NULL values are ignored: 35 x 1.5
      assertEquals(52.5, pricesAggregate("Amt", XSchema.INTEGER, AggregateFormula.SUM), 0.0001,
                   SENT.toString());
      assertTrue(SENT.stream().anyMatch(s -> s.contains("+ CAST(0 AS BIGINT)")), SENT.toString());
      assertEquals(1.5, pricesAggregate("Amt", XSchema.INTEGER, AggregateFormula.AVG), 0.0001,
                   SENT.toString());
   }

   /** A SMALLINT column and a quoted mixed case INTEGER column, with NULLs, sum exactly. */
   @Test
   void genuineIntegralColumnsAreSummedExactly() throws Exception {
      assertEquals(630.0, pricesAggregate("small", XSchema.SHORT, AggregateFormula.SUM), 0.0001,
                   SENT.toString());
      assertEquals(630.0 + 100, pricesAggregate("Id", XSchema.INTEGER, AggregateFormula.SUM),
                   0.0001, SENT.toString());
   }

   private double pricesAggregate(String column, String type, AggregateFormula formula)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws, "T1",
         "select prices.\"Id\", prices.\"Amt\", prices.small from prices",
         "Id", "Id".equals(column) ? type : XSchema.INTEGER,
         "Amt", "Amt".equals(column) ? type : XSchema.DOUBLE,
         "small", "small".equals(column) ? type : XSchema.SHORT);
      table.setAggregate(true);
      table.getAggregateInfo().addAggregate(new AggregateRef(column(table, column), formula));
      SENT.clear();
      return value(run(ws));
   }

   private void assertMirror(String type, AggregateFormula formula, double expected)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws);
      addExpression(base, "CAST(1.5 AS DECIMAL(5,2))", type, true);
      base.setSQLMergeable(true);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M1", base);
      ws.addAssembly(mirror);
      mirror.update();
      AssetQuerySandbox init = new AssetQuerySandbox(ws);
      AssetEventUtil.initColumnSelection(init, mirror);
      init.dispose();
      mirror.setSQLMergeable(true);
      mirror.setAggregate(true);
      ColumnRef mx = column(mirror, "X");
      mirror.getAggregateInfo().addAggregate(new AggregateRef(mx, formula));
      hideOthers(mirror, "X");
      SENT.clear();
      assertEquals(expected, value(run(ws, "M1", AssetQuerySandbox.RUNTIME_MODE)), 0.0001, type + " " + formula + " " + SENT);
      assertPushedWidened(type, formula);
   }

   /**
    * The aggregate is pushed to Derby as the widened text, so the test does not pass by
    * aggregating in memory. Derby does not push an AVG of an Integer column (precision loss
    * of an integer average, PreAssetQuery.isAggregateMergeable).
    */
   private static void assertPushedWidened(String type, AggregateFormula formula) {
      if(formula == AggregateFormula.AVG && XSchema.INTEGER.equals(type)) {
         return;
      }

      // an AVG is widened by a FLOAT zero, a SUM by a BIGINT zero (Bug #83222)
      String widen = formula == AggregateFormula.AVG ? "+ CAST(0 AS FLOAT))" : "+ CAST(0 AS BIGINT))";
      assertTrue(SENT.stream().anyMatch(s -> s.contains(widen)), SENT.toString());
   }

   /** Group and Aggregate shows only the aggregate column. */
   private static void hideOthers(TableAssembly table, String keep) {
      ColumnSelection pub = table.getColumnSelection(true);

      for(int i = 0; i < pub.getAttributeCount(); i++) {
         ColumnRef ref = (ColumnRef) pub.getAttribute(i);
         ref.setVisible(keep.equals(ref.getAttribute()));
      }

      table.setColumnSelection(pub, true);
   }

   private void assertJoin(AggregateFormula formula, double expected) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly left = sqlTable(ws);
      addExpression(left, "CAST(1.5 AS DECIMAL(5,2))", XSchema.INTEGER, true);
      left.setSQLMergeable(true);
      SQLBoundTableAssembly right = sqlTable(ws, "T2",
         "select customers.customer_id as id2, customers.state as state2 from customers",
         "id2", XSchema.INTEGER, "state2", XSchema.STRING);
      right.setSQLMergeable(true);
      TableAssemblyOperator operator = new TableAssemblyOperator();
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(TableAssemblyOperator.INNER_JOIN);
      op.setLeftTable("T1");
      op.setRightTable("T2");
      op.setLeftAttribute(column(left, "customer_id"));
      op.setRightAttribute(column(right, "id2"));
      operator.addOperator(op);
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J1", new TableAssembly[] { left, right }, new TableAssemblyOperator[] { operator });
      ws.addAssembly(join);
      join.update();
      AssetQuerySandbox init = new AssetQuerySandbox(ws);
      AssetEventUtil.initColumnSelection(init, join);
      init.dispose();
      join.setSQLMergeable(true);
      join.setAggregate(true);
      ColumnRef x = null;
      ColumnSelection cols = join.getColumnSelection(false);

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef ref = (ColumnRef) cols.getAttribute(i);

         if(ref.getAttribute().endsWith("X")) {
            x = ref;
         }
      }

      assertNotNull(x, "no X in " + cols);
      join.getAggregateInfo().addAggregate(new AggregateRef(x, formula));
      hideOthers(join, x.getAttribute());
      SENT.clear();
      assertEquals(expected, value(run(ws, "J1", AssetQuerySandbox.RUNTIME_MODE)), 0.0001, formula + " " + SENT);
      assertPushedWidened(XSchema.INTEGER, formula);
   }

   private void assertAggregate(String expression, String type, AggregateFormula formula,
                                double expected, String sqlText) throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      ColumnRef x = addExpression(table, expression, type, true);
      AggregateInfo ainfo = table.getAggregateInfo();
      table.setAggregate(true);
      ainfo.addAggregate(new AggregateRef(x, formula));
      TableLens lens = run(ws);
      assertEquals(expected, value(lens), 0.0001, SENT.toString());
      assertTrue(SENT.stream().anyMatch(s -> s.contains(sqlText)), sqlText + " not in " + SENT);
   }

   /** The value of the only aggregate cell, not truncated to the declared type. */
   private static double value(TableLens lens) {
      assertNotNull(lens, "the query failed: " + SENT);
      lens.moreRows(TableLens.EOT);
      Object v = lens.getObject(1, 0);
      assertTrue(v instanceof Number, "value " + v + " in " + SENT);
      return ((Number) v).doubleValue();
   }

   private static String state(int id) {
      return STATES[id % STATES.length];
   }

   private TableLens run(Worksheet ws) throws Exception {
      return run(ws, "T1");
   }

   private TableLens run(Worksheet ws, String name) throws Exception {
      return run(ws, name, AbstractSheet.SHEET_RUNTIME_MODE);
   }

   private TableLens run(Worksheet ws, String name, int mode) throws Exception {
      AssetDataCache.getCache().clearCache();
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      return box.getTableLens(name, mode);
   }

   private static ColumnRef column(TableAssembly table, String name) {
      return (ColumnRef) table.getColumnSelection(false).getAttribute(name);
   }

   /** Add the expression column X to T1, SQL ({@code sql} true) or script. */
   private static ColumnRef addExpression(SQLBoundTableAssembly table, String expression,
                                          String dataType, boolean sql)
   {
      ExpressionRef exp = new ExpressionRef(null, "X");
      exp.setExpression(expression);
      ColumnRef column = new ColumnRef(exp);
      column.setDataType(dataType);
      column.setSQL(sql);
      ColumnSelection columns = table.getColumnSelection(false);
      columns.addAttribute(column);
      table.setColumnSelection(columns, false);
      return column;
   }

   /** T1: {@code select customers.customer_id, customers.state from customers} on Derby. */
   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      return sqlTable(ws, "T1", "select customers.customer_id, customers.state from customers",
                      "customer_id", XSchema.INTEGER, "state", XSchema.STRING);
   }

   /** A SQL table on Derby, the columns given as name, declared type pairs. */
   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String name, String text,
                                                 String... columnTypes) throws Exception
   {
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82569");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName(name);
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, name);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < columnTypes.length; i += 2) {
         ColumnRef ref = new ColumnRef(new AttributeRef(columnTypes[i]));
         ref.setDataType(columnTypes[i + 1]);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
