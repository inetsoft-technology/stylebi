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
                      "AVG((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
   }

   @Test
   void decimalExpressionDeclaredByteKeepsFraction() throws Exception {
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.BYTE, AggregateFormula.SUM, 52.5,
                      "SUM((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
      assertAggregate("CAST(1.5 AS DECIMAL(5,2))", XSchema.BYTE, AggregateFormula.AVG, 1.5,
                      "AVG((CAST(1.5 AS DECIMAL(5,2))) + CAST(0 AS BIGINT))");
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

   /** A physical column keeps the CAST text. */
   @Test
   void physicalColumnKeepsCast() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      AggregateInfo ainfo = table.getAggregateInfo();
      table.setAggregate(true);
      ainfo.addAggregate(new AggregateRef(column(table, "customer_id"), AggregateFormula.SUM));
      TableLens lens = run(ws);
      assertEquals(630.0, value(lens), 0.0001, SENT.toString());
      assertTrue(SENT.stream().anyMatch(s -> s.contains("SUM(CAST(customers.customer_id AS BIGINT))")),
                 SENT.toString());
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
      AssetDataCache.getCache().clearCache();
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      return box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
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
      String text = "select customers.customer_id, customers.state from customers";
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
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "customer_id", "state" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType("customer_id".equals(column) ? XSchema.INTEGER : XSchema.STRING);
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
