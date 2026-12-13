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

import inetsoft.graph.data.DataSet;
import inetsoft.uql.XNode;
import inetsoft.uql.schema.IntegerType;
import inetsoft.uql.schema.StringType;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.script.graal.pool.PoolConfig;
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
import java.lang.reflect.Field;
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
 * Bug #83912: a worksheet table replaced in place (same name, one more column) while a runtime
 * viewsheet already executed a chart over it. After the base worksheet is reloaded and the chart
 * re-bound with an aggregate of the new column, the executed dataset must contain that aggregate.
 * Needs a physical table: its default column selection is filtered by the table's column selection.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  WizRebindReplacedWsTableTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizRebindReplacedWsTableTest {
   private static final String DB = "memory:wizrebindreplacedwstable";
   private static final String CHART = "C1";
   private static final String TABLE = "TOP3";

   @Configuration
   static class JdbcConfig {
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
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster,
                            eventPublisher);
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
      public XRepository xRepository() throws Exception {
         XRepository repository = mock(XRepository.class);
         when(repository.getDataSource(any(String.class))).thenReturn(dataSource());
         // the database metadata the default column selection of a physical table reads: it always
         // lists every column of the database table, whatever the worksheet table selected
         when(repository.getMetaData(any(), any(), any(XNode.class), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XNode request = inv.getArgument(2);

               if("DBPROPERTIES".equals(request.getAttribute("type"))) {
                  return new XNode();
               }

               XNode result = new XNode("Result");

               for(String[] column : new String[][] { { "G", XSchema.STRING },
                                                      { "Y", XSchema.INTEGER },
                                                      { "X", XSchema.INTEGER } })
               {
                  result.addChild(XSchema.STRING.equals(column[1]) ?
                                     new StringType(column[0]) : new IntegerType(column[0]));
               }

               XNode root = new XNode("root");
               root.addChild(result);
               return root;
            });
         return repository;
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

      // the data service stands in for XEngine.execute and runs the query on Derby
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XRepository dataService = mock(XRepository.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);
               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         XSessionManager manager =
            new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
         manager.setCacheData(false);
         return manager;
      }
   }


   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table s");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table s (g varchar(10), y int, x int)");
         stmt.executeUpdate("insert into s values ('a', 100, 1), ('a', 200, 2), ('b', 300, 3)");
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

   @Test
   void rebindAfterReplacingTheWorksheetTableSeesTheNewColumn() throws Exception {
      Worksheet ws1 = new Worksheet();
      physicalTable(ws1, "G", "Y");
      Viewsheet vs = new Viewsheet();
      setField(vs, "ws", ws1);

      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, TABLE));
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "G")));
      dim.setGroupColumnValue("G");
      info.addXField(dim);
      info.addYField(aggregate("Y", "Sum"));
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug83912",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      AssetQuerySandbox box = new AssetQuerySandbox(ws1);
      setField(vbox, "wbox", box);

      try {
         List<String> before = headers(execute(vbox));
         assertTrue(before.stream().anyMatch(h -> h.contains("Sum(Y)")), before.toString());
         assertFalse(before.stream().anyMatch(h -> h.contains("X")), before.toString());

         // create_worksheet_table replaceExisting: same table name, one more column
         Worksheet ws2 = new Worksheet();
         physicalTable(ws2, "G", "Y", "X");
         // what Viewsheet.reloadBaseWorksheet does with the freshly loaded worksheet
         Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
         setBase.setAccessible(true);
         setBase.invoke(vs, ws2);
         assertSame(ws2, vs.getBaseWorksheet());
         // WizVsService.createViewsheetInternal resets the sandbox after reloading the worksheet;
         // without it the re-bound chart executes without the new column's aggregate
         vbox.resetRuntime();

         // update_binding re-binds the chart in place
         info.addYField(aggregate("X", "Max"));

         List<String> after = headers(execute(vbox));
         assertTrue(after.stream().anyMatch(h -> h.contains("Max(X)")), after.toString());
         assertTrue(after.stream().anyMatch(h -> h.contains("Sum(Y)")), after.toString());
      }
      finally {
         box.dispose();
      }
   }

   private static DataSet execute(ViewsheetSandbox vbox) throws Exception {
      // what WizVsService.executeAndExtract does before reading the dataset
      vbox.cancelAllQueries();
      vbox.resetDataMap(CHART);
      vbox.clearGraph(CHART);
      vbox.executeView(CHART, true);
      Object data = vbox.getData(CHART);
      assertInstanceOf(DataSet.class, data, "chart data");
      return (DataSet) data;
   }

   private static List<String> headers(DataSet data) {
      List<String> headers = new ArrayList<>();

      for(int c = 0; c < data.getColCount(); c++) {
         headers.add(data.getHeader(c));
      }

      return headers;
   }

   private static VSChartAggregateRef aggregate(String column, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue(column);
      agg.setFormulaValue(formula);
      return agg;
   }

   private static void setField(Object target, String name, Object value) throws Exception {
      Class<?> cls = target.getClass();

      while(cls != null) {
         try {
            Field field = cls.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
            return;
         }
         catch(NoSuchFieldException ex) {
            cls = cls.getSuperclass();
         }
      }

      throw new NoSuchFieldException(name);
   }

   private static PhysicalBoundTableAssembly physicalTable(Worksheet ws, String... names) {
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, TABLE);
      JDBCDataSource ds = dataSource();
      table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, ds.getName(), "S"));
      table.setProperty("no_cache", "true");
      ColumnSelection columns = new ColumnSelection();

      for(String name : names) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
         ref.setDataType("G".equals(name) ? XSchema.STRING : XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns);
      ws.addAssembly(table);
      return table;
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("wizrebindreplacedwstable");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      return ds;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
