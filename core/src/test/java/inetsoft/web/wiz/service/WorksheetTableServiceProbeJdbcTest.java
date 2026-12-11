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
package inetsoft.web.wiz.service;

import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.DistributedTableCacheStore;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.CoreTool;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.wiz.model.WorksheetTable;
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
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83813 against a real database: an in-memory Derby, the real {@code JDBCHandler} /
 * {@code JDBCTableNode} / {@code XNodeTableLens} loader and the sandbox in {@code LIVE_MODE}, the
 * way {@code WorksheetTableService.probeExecutable} reads a table. A SQL expression that is valid
 * SQL but fails when Derby evaluates a row (CAST of text to INTEGER) raises its error inside
 * {@code ResultSet.next}, which JDBCTableNode logs and the lens records without throwing. The
 * test drives {@code readProbeRows} (the probe minus the sandbox and worksheet plumbing).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  WorksheetTableServiceProbeJdbcTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Tag("database")
class WorksheetTableServiceProbeJdbcTest {
   private static final String DB = "memory:probeload83813";
   private static final String CAUSE = "Invalid character string format for type INTEGER";
   private static final AtomicInteger RUN = new AtomicInteger();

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
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(derby());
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
         manager.setCacheData(true);
         return manager;
      }
   }

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         for(String t : new String[] { "all_bad", "last_bad" }) {
            stmt.executeUpdate("create table " + t + " (id int, v varchar(20))");

            try(PreparedStatement insert =
                   conn.prepareStatement("insert into " + t + " values (?, ?)"))
            {
               for(int i = 1; i <= 25; i++) {
                  insert.setInt(1, i);
                  // all_bad: no row is numeric; last_bad: only row 25 of 25 is not
                  insert.setString(2, t.equals("all_bad") || i == 25 ? "abc" + i : "" + i);
                  insert.addBatch();
               }

               insert.executeBatch();
            }
         }
      }
   }

   @BeforeEach
   void streaming() {
      SreeEnv.setProperty("replet.streaming", "true");
      CoreTool.clearUserMessage();
   }

   @AfterEach
   void reset() {
      SreeEnv.remove("replet.streaming");
      CoreTool.clearUserMessage();
   }

   /** Builds the table in a worksheet and reads it through the probe. */
   private static void probe(String sql, String type, String culprits) throws Exception {
      Worksheet ws = new Worksheet();
      sqlTable(ws, "m_probe", sql, type);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);

      try {
         TableLens lens = box.getTableLens("m_probe", AssetQuerySandbox.LIVE_MODE);
         assertNotNull(lens);
         WorksheetTableService.readProbeRows("m_probe", culprits, lens);
      }
      finally {
         box.dispose();
      }
   }

   private static String distinct(String select) {
      // a distinct where clause so each run is a new query, not a shared cached result
      return select + " and id > -" + RUN.incrementAndGet();
   }

   @Test
   void aCastThatFailsOnEveryRowFailsTheProbeWithTheDatabaseMessage() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> probe(distinct("select id, cast(v as integer) as x from all_bad where 1=1"),
                     XSchema.INTEGER, "expression column 'x'"));

      assertTrue(ex.getMessage().contains("'m_probe'"), ex.getMessage());
      assertTrue(ex.getMessage().contains("expression column 'x'"), ex.getMessage());
      assertTrue(ex.getMessage().contains(CAUSE), ex.getMessage());
   }

   /** Only row 25 of 25 is bad: the old one-row read could not see it. */
   @Test
   void aCastThatFailsOnlyOnTheLastRowFailsTheProbeToo() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> probe(distinct("select id, cast(v as integer) as x from last_bad where 1=1"),
                     XSchema.INTEGER, "expression column 'x'"));

      assertTrue(ex.getMessage().contains(CAUSE), ex.getMessage());
   }

   @Test
   void aHealthyExpressionPassesTheProbe() {
      assertDoesNotThrow(
         () -> probe(distinct("select id, upper(v) as x from all_bad where 1=1"),
                     XSchema.STRING, "expression column 'x'"));
   }

   /** The prepare-time failure the probe already caught keeps failing, with its own cause. */
   @Test
   void anUnknownFunctionStillFailsTheProbe() {
      Exception ex = assertThrows(Exception.class,
         () -> probe(distinct("select id, no_such_fn(v) as x from all_bad where 1=1"),
                     XSchema.STRING, "expression column 'x'"));

      assertTrue(ex.getMessage().toLowerCase().contains("no_such_fn"), ex.getMessage());
   }

   @Test
   void probeCulpritsNamesTheReadTimeColumnsOfTheRequest() throws Exception {
      WorksheetTable request = new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
         { "tableName": "t", "tableType": "mirror table",
           "expressionColumns": [ { "name": "x", "expression": "1", "sql": true } ],
           "windowColumns": [ { "name": "rn", "fn": "ROW_NUMBER" } ] }
         """, WorksheetTable.class);

      assertEquals("expression column 'x', window column 'rn'",
                   WorksheetTableService.probeCulprits(request));
      assertEquals("its SQL", WorksheetTableService.probeCulprits(
         new com.fasterxml.jackson.databind.ObjectMapper().readValue(
            "{ \"tableName\": \"t\", \"tableType\": \"sql query table\" }",
            WorksheetTable.class)));
   }

   private static void sqlTable(Worksheet ws, String name, String text, String type)
      throws Exception
   {
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = dataSource();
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
      table.setSQLEdited(true);

      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "id", "x" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType(column.equals("id") ? XSchema.INTEGER : type);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("probeload83813");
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
