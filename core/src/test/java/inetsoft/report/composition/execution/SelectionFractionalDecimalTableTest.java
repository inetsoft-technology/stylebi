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
package inetsoft.report.composition.execution;

import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.OrganizationManager;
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
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Plugins;
import inetsoft.util.Tool;
import inetsoft.util.credential.CredentialService;
import inetsoft.mv.MVManager;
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
 * Bug #84769: fractional decimals that a double cannot hold (DECIMAL(21,1) values around 2^53)
 * are a selection item each, and an item selects the same rows whether the condition is pushed
 * to the database (Merge SQL on) or evaluated on the rows in memory (Merge SQL off).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  SelectionFractionalDecimalTableTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionFractionalDecimalTableTest {
   private static final String DB = "memory:bug84769";
   private static final String LIST = "List1";
   // pid, big
   private static final Object[][] ROWS = {
      { 1, "9007199254740991.5" }, { 2, "9007199254740992" }, { 3, "9007199254740992.5" },
      { 4, "9007199254740994.5" }, { 5, "9007199254740993" }, { 6, "5.5" }
   };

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
         return new AssetDataCache(dataSourceRegistry(), provider);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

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
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table t84769");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table t84769 (pid int, big decimal(21,1))");

         try(java.sql.PreparedStatement ps =
            conn.prepareStatement("insert into t84769 values (?, ?)"))
         {
            for(Object[] row : ROWS) {
               ps.setInt(1, (Integer) row[0]);
               ps.setBigDecimal(2, new java.math.BigDecimal((String) row[1]));
               ps.executeUpdate();
            }
         }
      }
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void eachFractionIsItsOwnItem() throws Exception {
      List<String> expected = List.of("5.5", "9007199254740991.5", "9007199254740992.0",
                                      "9007199254740992.5", "9007199254740993.0",
                                      "9007199254740994.5");
      assertEquals(expected, listItems(true));
      assertEquals(expected, listItems(false));
   }

   @Test
   void itemSelectsItsRowsPushedAndInMemory() throws Exception {
      Object[][] cases = {
         { "9007199254740991.5", 1 }, { "9007199254740992.0", 2 },
         { "9007199254740992.5", 3 }, { "9007199254740994.5", 4 },
         { "9007199254740993.0", 5 }, { "5.5", 6 }
      };

      for(Object[] c : cases) {
         for(boolean mergeable : new boolean[] { true, false }) {
            assertEquals(List.of(c[1]), selectIn(mergeable, (String) c[0]),
                         c[0] + " mergeable=" + mergeable);
            AssetDataCache.getCache().clearCache();
         }
      }
   }

   @Test
   void severalItemsSelectTheUnionPushedAndInMemory() throws Exception {
      for(boolean mergeable : new boolean[] { true, false }) {
         assertEquals(List.of(1, 3, 4),
                      selectIn(mergeable, "9007199254740991.5", "9007199254740992.5",
                               "9007199254740994.5"),
                      "mergeable=" + mergeable);
         AssetDataCache.getCache().clearCache();
      }
   }

   /** the text of a selection saved before this fix selects the whole row only */
   @Test
   void doubleRenderingSelectsTheWholeValueOnly() throws Exception {
      for(boolean mergeable : new boolean[] { true, false }) {
         assertEquals(List.of(2), selectIn(mergeable, "9.007199254740992E15"),
                      "mergeable=" + mergeable);
         AssetDataCache.getCache().clearCache();
      }
   }

   /** a tree BIG > PID has a node for each fraction */
   @Test
   void treeHasANodePerFraction() throws Exception {
      Worksheet ws = new Worksheet();
      sqlTable(ws);
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "Tree1");
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "big"));
      ref.setDataType(XSchema.DOUBLE);
      ColumnRef ref2 = new ColumnRef(new AttributeRef(null, "pid"));
      ref2.setDataType(XSchema.INTEGER);
      tree.setDataRefs(new DataRef[] { ref, ref2 });
      tree.setTableName("T1");
      vs.addAssembly(tree);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84769",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      vbox.reset(null, vs.getAssemblies(), new inetsoft.report.composition.ChangedAssemblyList(),
                 true, false, null);
      SelectionTreeVSAssembly rtree = (SelectionTreeVSAssembly) vs.getAssembly("Tree1");
      SelectionList nodes = rtree.getCompositeSelectionValue().getSelectionList();
      Map<String, List<String>> children = new LinkedHashMap<>();

      for(int i = 0; i < nodes.getSelectionValueCount(); i++) {
         CompositeSelectionValue node = (CompositeSelectionValue) nodes.getSelectionValue(i);
         List<String> kids = new ArrayList<>();
         SelectionList sub = node.getSelectionList();

         for(int j = 0; j < sub.getSelectionValueCount(); j++) {
            kids.add(sub.getSelectionValue(j).getValue());
         }

         children.put(node.getValue(), kids);
      }

      assertEquals(6, children.size(), children.toString());
      assertEquals(List.of("1"), children.get("9007199254740991.5"), children.toString());
      assertEquals(List.of("3"), children.get("9007199254740992.5"), children.toString());
      assertEquals(List.of("4"), children.get("9007199254740994.5"), children.toString());
   }

   private List<String> listItems(boolean mergeable) throws Exception {
      Worksheet ws = new Worksheet();

      sqlTable(ws).setSQLMergeable(mergeable);

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, LIST);
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "big"));
      ref.setDataType(XSchema.DOUBLE);
      list.setDataRef(ref);
      list.setTableName("T1");
      vs.addAssembly(list);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84769",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      vbox.reset(null, vs.getAssemblies(), new inetsoft.report.composition.ChangedAssemblyList(),
                 true, false, null);
      SelectionListVSAssembly rlist = (SelectionListVSAssembly) vs.getAssembly(LIST);
      SelectionList items = rlist.getSelectionList();
      List<String> values = new ArrayList<>();

      for(int i = 0; i < items.getSelectionValueCount(); i++) {
         values.add(items.getSelectionValue(i).getValue());
      }

      return values;
   }

   private List<Integer> select(String... values) throws Exception {
      return selectIn(true, values);
   }

   private List<Integer> selectIn(boolean mergeable, String... values) throws Exception {
      Worksheet ws = new Worksheet();

      sqlTable(ws).setSQLMergeable(mergeable);

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");
      tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
      ColumnSelection cols = new ColumnSelection();

      for(String name : new String[] { "pid", "big" }) {
         cols.addAttribute(new ColumnRef(new AttributeRef(null, name)));
      }

      tv.setColumnSelection(cols);
      vs.addAssembly(tv);

      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, LIST);
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "big"));
      ref.setDataType(XSchema.DOUBLE);
      list.setDataRef(ref);
      list.setTableName("T1");
      vs.addAssembly(list);

      SelectionList state = new SelectionList();

      for(String value : values) {
         SelectionValue sval = new SelectionValue(value, value);
         sval.setLevel(0);
         sval.setState(SelectionValue.STATE_SELECTED);
         state.addSelectionValue(sval);
      }

      list.setStateSelectionList(state);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84769",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      Worksheet vws = vbox.getWorksheet();
      AssetQuerySandbox wbox = new AssetQuerySandbox(vws);
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);

      vbox.reset(null, vs.getAssemblies(), new inetsoft.report.composition.ChangedAssemblyList(),
                 true, false, null);
      vbox.refreshRuntimeConditionList("T1", false, new HashSet<>());
      TableLens lens = (TableLens) vbox.getData("TableV");
      List<Integer> pids = new ArrayList<>();
      lens.moreRows(Integer.MAX_VALUE);

      for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
         Object v = lens.getObject(r, 0);
         pids.add(((Number) v).intValue());
      }

      Collections.sort(pids);
      return pids;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t84769.pid, t84769.big from t84769";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug84769");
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
      table.setSQLEdited(false);
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "pid", "big" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType("big".equals(column) ? XSchema.DOUBLE : XSchema.INTEGER);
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
