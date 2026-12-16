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
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83055 / #82976: a DB2 data source binds a Double with setDouble, not as Tool.toString()
 * text, which rewrites digit runs (3.699999988079071 -> "3.7") into another value; a Float
 * variable on an expression built only on REAL columns is bound as the widened double. The
 * database is Derby behind a DB2 typed data source (the driver class decides the type); the
 * JDBC parameter calls of the real JDBCHandler are recorded. The parameter type the handler
 * reads is the one in MARKER_TYPE (what DB2 reports for the marker), Types.NULL (unknown) by
 * default, where a number is bound as text.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionDb2BindingTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionDb2BindingTest {
   private static final String DB = "memory:bug83055";
   /** The parameter calls of the statements sent to the database, e.g. setDouble(1, 0.1). */
   private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
   /** The type the statements report for every parameter, Types.NULL if unknown. */
   private static volatile int MARKER_TYPE = Types.NULL;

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
            stmt.executeUpdate("drop table orders");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         stmt.executeUpdate("create table orders (order_id int, rate real)");
         stmt.executeUpdate("insert into orders values (1, 0.5)");
         stmt.executeUpdate("insert into orders values (2, 0.25)");
      }
   }

   @BeforeEach
   void setUp() {
      clearCaches();
      CALLS.clear();
      MARKER_TYPE = Types.NULL;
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

   // an expression built only on REAL columns: DB2 compares it as a double holding the widened
   // REAL, so the Float variable is bound as the text of that double (not as the text "0.1")
   @Test
   void floatVariableOnRealExpressionIsBoundAsTheWidenedDouble() throws Exception {
      run("RATE_MUL", XSchema.FLOAT, "0.1");
      assertEquals(List.of("setString(1, " + (double) 0.1f + ")"), CALLS);
   }

   // a field that is not such an expression keeps the Float, which JDBCHandler sends as text
   @Test
   void floatVariableOnRealColumnKeepsTheFloat() throws Exception {
      run("rate", XSchema.FLOAT, "0.1");
      assertEquals(List.of("setString(1, 0.1)"), CALLS);
   }

   // Tool.toString() would turn 3.699999988079071 into 3.7, and setDouble would make DB2 convert
   // the double to a DECFLOAT(34) marker inexactly (0.15 never matches), so a Double is bound as
   // its exact shortest text (Bug #83055)
   @Test
   void doubleVariableIsBoundAsItsExactText() throws Exception {
      run("rate", XSchema.DOUBLE, "3.699999988079071");
      assertEquals(List.of("setString(1, 3.699999988079071)"), CALLS);
   }

   @Test
   void doubleVariableOf015IsBoundAsText() throws Exception {
      run("rate", XSchema.DOUBLE, "0.15");
      assertEquals(List.of("setString(1, 0.15)"), CALLS);
   }

   // DB2 types "rate = ?" as REAL: the value is bound as a REAL, as DB2 12.1 converts it itself;
   // DB2 10.5 compares a text bind with a REAL as a DECFLOAT and misses 0.15 (Bug #83055)
   @Test
   void floatVariableOnRealMarkerIsBoundAsFloat() throws Exception {
      MARKER_TYPE = Types.REAL;
      run("rate", XSchema.FLOAT, "0.15");
      assertEquals(List.of("setFloat(1, 0.15)"), CALLS);
   }

   @Test
   void doubleVariableOnRealMarkerIsBoundAsItsFloat() throws Exception {
      MARKER_TYPE = Types.REAL;
      run("rate", XSchema.DOUBLE, "0.15");
      assertEquals(List.of("setFloat(1, 0.15)"), CALLS);
   }

   // DB2 types "rate * 1" as DOUBLE: the widened double is bound with setDouble
   @Test
   void floatVariableOnRealExpressionWithDoubleMarkerIsBoundAsTheWidenedDouble() throws Exception {
      MARKER_TYPE = Types.DOUBLE;
      run("RATE_MUL", XSchema.FLOAT, "0.1");
      assertEquals(List.of("setDouble(1, " + (double) 0.1f + ")"), CALLS);
   }

   @Test
   void doubleVariableOnDoubleMarkerIsBoundAsDouble() throws Exception {
      MARKER_TYPE = Types.DOUBLE;
      run("rate", XSchema.DOUBLE, "3.699999988079071");
      assertEquals(List.of("setDouble(1, 3.699999988079071)"), CALLS);
   }

   private void run(String column, String varType, String value) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.EQUAL_TO);
      cond.setType(XSchema.DOUBLE);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      cond.addValue(new UserVariable("v0"));
      box.getVariableTable().put("v0", CoreTool.getData(varType, value, true));

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(table.getColumnSelection(false).getAttribute(column), cond, 0));
      table.setPreConditionList(list);
      TableLens lens = box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 2, "query failed, placeholder lens returned");
   }

   private static void clearCaches() {
      AssetDataCache.getCache().clearCache();
      XSessionManager.clear();
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select orders.order_id, orders.rate from orders";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      // the driver class makes it a DB2 data source, the connection is the Derby one
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83055");
      ds.setDriver("com.ibm.db2.jcc.DB2Driver");
      ds.setURL("jdbc:db2://localhost:50000/TESTDB");
      ds.setRequireLogin(false);
      assertEquals(JDBCDataSource.JDBC_DB2, ds.getDatabaseType());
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
      AttributeRef idRef = new AttributeRef("order_id");
      idRef.setSqlType(Types.INTEGER);
      ColumnRef id = new ColumnRef(idRef);
      id.setDataType(XSchema.INTEGER);
      columns.addAttribute(id);

      AttributeRef rateRef = new AttributeRef("rate");
      rateRef.setSqlType(Types.REAL);
      ColumnRef rate = new ColumnRef(rateRef);
      rate.setDataType(XSchema.FLOAT);
      columns.addAttribute(rate);

      ExpressionRef mul = new ExpressionRef(null, "RATE_MUL");
      mul.setExpression("field['rate'] * 1");
      ColumnRef rateMul = new ColumnRef(mul);
      rateMul.setDataType(XSchema.DOUBLE);
      rateMul.setSQL(true);
      columns.addAttribute(rateMul);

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

   /** A DataSource whose statements record their parameter calls in CALLS. */
   private static DataSource recording(DataSource delegate) {
      return (DataSource) Proxy.newProxyInstance(
         PreConditionDb2BindingTest.class.getClassLoader(), new Class<?>[] { DataSource.class },
         (proxy, method, args) -> {
            Object result = invoke(delegate, method, args);

            if("getConnection".equals(method.getName()) && result instanceof Connection conn) {
               return Proxy.newProxyInstance(
                  PreConditionDb2BindingTest.class.getClassLoader(),
                  new Class<?>[] { Connection.class },
                  (p, m, a) -> {
                     Object r = invoke(conn, m, a);

                     if("prepareStatement".equals(m.getName()) && r instanceof PreparedStatement ps) {
                        return Proxy.newProxyInstance(
                           PreConditionDb2BindingTest.class.getClassLoader(),
                           new Class<?>[] { PreparedStatement.class },
                           (p2, m2, a2) -> {
                              if("getParameterMetaData".equals(m2.getName())) {
                                 return markerTypes((ParameterMetaData) invoke(ps, m2, a2));
                              }

                              if(m2.getName().startsWith("set") && a2 != null && a2.length == 2 &&
                                 a2[0] instanceof Integer)
                              {
                                 CALLS.add(m2.getName() + "(" + a2[0] + ", " + a2[1] + ")");
                              }

                              return invoke(ps, m2, a2);
                           });
                     }

                     return r;
                  });
            }

            return result;
         });
   }

   /** Parameter metadata that reports MARKER_TYPE as the type of every parameter. */
   private static ParameterMetaData markerTypes(ParameterMetaData delegate) {
      return (ParameterMetaData) Proxy.newProxyInstance(
         PreConditionDb2BindingTest.class.getClassLoader(), new Class<?>[] { ParameterMetaData.class },
         (p, m, a) -> "getParameterType".equals(m.getName()) ? MARKER_TYPE : invoke(delegate, m, a));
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
