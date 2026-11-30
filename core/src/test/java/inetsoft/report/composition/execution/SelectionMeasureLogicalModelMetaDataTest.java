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
import inetsoft.report.filter.Formula;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.script.graal.pool.PoolConfig;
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
 * Bug #82571: a selection list bound directly to a logical model has a header in
 * entity.attribute form ("Customer.Customer:STATE"). With a measure set, the non-MV selection
 * metadata table must keep the resolved columns ("Customer:STATE") so the association and the
 * measure values work. The source is a real JDBC (Derby) table so the aggregate is pushed into
 * SQL, as on the production path.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  SelectionMeasureLogicalModelMetaDataTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionMeasureLogicalModelMetaDataTest {
   private static final String DB = "memory:selmeasure82571";
   private static final String MEASURE = "Count(Customer:CUSTOMER_ID)";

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
            stmt.executeUpdate("drop table cust");
         }
         catch(Exception ignore) {
            // table does not exist yet
         }

         stmt.executeUpdate(
            "create table cust (state varchar(10), city varchar(20), customer_id int)");
         String[][] rows = { { "NJ", "Newark", "1" }, { "NJ", "Trenton", "2" },
                             { "NJ", "Newark", "3" }, { "NY", "Albany", "4" },
                             { "NY", "Buffalo", "5" } };

         for(String[] r : rows) {
            stmt.executeUpdate("insert into cust values ('" + r[0] + "','" + r[1] + "'," +
                               r[2] + ")");
         }
      }
   }

   @BeforeEach
   void setUp() {
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   /**
    * The reported case: logical model headers with a measure. Before the fix the group columns
    * were hidden, the metadata dropped both dimensions and the association was empty.
    */
   @Test
   void logicalModelHeadersWithMeasureKeepDimensionsAndMeasureValues() throws Exception {
      Result result = run(true, true);

      assertEquals(3, result.colCount, "STATE, CITY and the measure must be in the metadata table");
      assertAssociatedNJ(result.associated);
      assertCount(result.agg, "Newark", 2);
      assertCount(result.agg, "Trenton", 1);
   }

   /**
    * Control: logical model headers without a measure (distinct branch).
    */
   @Test
   void logicalModelHeadersWithoutMeasure() throws Exception {
      Result result = run(true, false);

      assertAssociatedNJ(result.associated);
   }

   /**
    * Control: worksheet-style headers that equal the column alias, with a measure.
    */
   @Test
   void worksheetHeadersWithMeasure() throws Exception {
      Result result = run(false, true);

      assertEquals(3, result.colCount);
      assertAssociatedNJ(result.associated);
      assertCount(result.agg, "Newark", 2);
      assertCount(result.agg, "Trenton", 1);
   }

   private static void assertAssociatedNJ(SelectionSet set) {
      assertEquals(2, set.size(), "associated cities of NJ: " + set);
      assertTrue(set.contains("Newark"), "associated cities of NJ: " + set);
      assertTrue(set.contains("Trenton"), "associated cities of NJ: " + set);
      assertFalse(set.contains("Albany"), "associated cities of NJ: " + set);
   }

   private static void assertCount(SelectionMeasureAggregation agg, String city, int count) {
      Formula formula = agg.getFormulas().get(new SelectionSet.Tuple(new Object[] { city }, 1));
      assertNotNull(formula, "measure value of " + city + ": " + agg.getFormulas().keySet());
      Object value = formula.getResult();
      assertNotNull(value, "measure value of " + city);
      assertEquals(count, ((Number) value).doubleValue(), 0.0001, "measure value of " + city);
   }

   private record Result(int colCount, SelectionSet associated, SelectionMeasureAggregation agg) {
   }

   private Result run(boolean logicalModel, boolean withMeasure) throws Exception {
      // the selection list refs, built as the composer builds them: a logical model list ref is
      // AttributeRef("Customer", "Customer:STATE"), named "Customer.Customer:STATE"
      String entity = logicalModel ? "Customer" : null;
      DataRef stateRef = new ColumnRef(new AttributeRef(entity, "Customer:STATE"));
      DataRef cityRef = new ColumnRef(new AttributeRef(entity, "Customer:CITY"));
      String[] headers = { stateRef.getName(), cityRef.getName() };
      List<AggregateRef> aggrs = withMeasure ?
         List.of(new AggregateRef(new ColumnRef(new AttributeRef(null, "Customer:CUSTOMER_ID")),
                                  AggregateFormula.COUNT_ALL)) :
         List.of();

      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws);
      ColumnSelection tcols = base.getColumnSelection(true);
      ColumnSelection cols = new ColumnSelection();

      // S_ columns as VSUtil.shrinkTable builds them
      for(int j = 0; j < tcols.getAttributeCount(); j++) {
         ColumnRef tc = (ColumnRef) tcols.getAttribute(j);
         ColumnRef c = new ColumnRef(AssetUtil.getOuterAttribute("T_O", tc));
         c.setDataType(tc.getDataType());
         cols.addAttribute(c);
      }

      MirrorTableAssembly stable = new MirrorTableAssembly(ws, Assembly.SELECTION + "T", base);
      stable.setColumnSelection(cols, false);
      ws.addAssembly(stable);

      TableAssembly table = ViewsheetSandbox.prepareMetaDataTable(
         (TableAssembly) stable.clone(), headers, aggrs);
      table.getInfo().setName("PREP");
      ws.addAssembly(table);

      AssetQuerySandbox box = new AssetQuerySandbox(ws);

      try {
         TableLens lens = box.getTableLens("PREP", AssetQuerySandbox.RUNTIME_MODE);
         lens.moreRows(Integer.MAX_VALUE);

         RealtimeTableMetaData meta = new RealtimeTableMetaData("T");
         meta.process(lens, headers, aggrs);

         SelectionMeasureAggregation agg = new SelectionMeasureAggregation(false);
         Map<String, Collection<Object>> sel = new HashMap<>();
         sel.put(headers[0], List.of("NJ"));
         SelectionSet set = meta.getAssociatedValues("M1", sel, new DataRef[] { cityRef },
                                                     withMeasure ? MEASURE : null, agg);
         return new Result(lens.getColCount(), set, agg);
      }
      finally {
         box.dispose();
      }
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select cust.state, cust.city, cust.customer_id from cust";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("selmeasure82571");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T_O");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T_O");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      ColumnSelection columns = new ColumnSelection();

      // logical model columns are aliased "Entity:Attribute" (Viewsheet.createTableAssembly)
      for(String[] column : new String[][] { { "STATE", XSchema.STRING },
                                             { "CITY", XSchema.STRING },
                                             { "CUSTOMER_ID", XSchema.INTEGER } })
      {
         ColumnRef ref = new ColumnRef(new AttributeRef(column[0]));
         ref.setAlias("Customer:" + column[0]);
         ref.setDataType(column[1]);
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
