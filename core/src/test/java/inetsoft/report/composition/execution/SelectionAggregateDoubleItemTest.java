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
import inetsoft.util.ThreadContext;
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
import java.math.BigDecimal;
import java.security.Principal;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83922: a selection list on the AVG of a SQL table whose database value has more digits
 * than a double (Derby AVG of a DECIMAL(31,20), as Oracle's 38-digit NUMBER AVG) shows the
 * rounded double as its item. Selecting the item merged "T1_O.v = ?" into the SQL with the
 * Double, which the database compared in decimal space with its exact AVG, so no row was
 * selected. The same for an AVG of 2^53 or more with a fraction, which was bound as the exact
 * whole number of the double. The aggregate output is now compared in double space, as in
 * memory.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  SelectionAggregateDoubleItemTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionAggregateDoubleItemTest {
   private static final String DB = "memory:bug83922";
   private static final String LIST = "List1";
   // the reporter's INT data, AVG = 208 / 9 = 23.111...
   private static final int[] INTS = { 0, 0, -5, 7, 100, 7, 1, -1, 99 };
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

   private Principal oldPrincipal;

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         for(String table : new String[] { "t83922", "t83922b", "t83922r", "t83922f" }) {
            try {
               stmt.executeUpdate("drop table " + table);
            }
            catch(Exception ignore) {
               // first run
            }
         }

         stmt.executeUpdate("create table t83922 (pid int, v decimal(31,20))");

         try(PreparedStatement ps = conn.prepareStatement("insert into t83922 values (?, ?)")) {
            for(int i = 0; i < INTS.length; i++) {
               ps.setInt(1, i + 1);
               ps.setBigDecimal(2, new BigDecimal(INTS[i]));
               ps.executeUpdate();
            }
         }

         // AVG = 9007199254740992.8333, its double is 2^53
         stmt.executeUpdate("create table t83922b (pid int, v decimal(31,4))");
         stmt.executeUpdate("insert into t83922b values (1, 9007199254740992), " +
            "(2, 9007199254740992), (3, 9007199254740992), (4, 9007199254740992), " +
            "(5, 9007199254740992), (6, 9007199254740997)");
         stmt.executeUpdate("create table t83922r (pid int, v decimal(31,20))");
         stmt.executeUpdate("insert into t83922r values (1, 23.11111111111111111111), (2, 0.5)");
         stmt.executeUpdate("create table t83922f (pid int, v real)");
         stmt.executeUpdate("insert into t83922f values (1, 0.1), (2, 0.05)");
      }
   }

   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getContextPrincipal();
      AssetDataCache.getCache().clearCache();
      SENT.clear();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
      ThreadContext.setContextPrincipal(oldPrincipal);
   }

   @Test
   void averageItemWithMoreDigitsThanADoubleSelectsItsRow() throws Exception {
      List<String> items = listItems(Source.AVG);
      assertEquals(List.of("23.11111111111111"), items);

      List<Object> rows = select(Source.AVG, items.get(0));
      assertEquals(1, rows.size(), rows + " " + SENT);
      assertEquals(23.11111111111111, ((Number) rows.get(0)).doubleValue());
   }

   @Test
   void bigAverageWithAFractionSelectsItsRow() throws Exception {
      List<String> items = listItems(Source.BIG_AVG);
      assertEquals(List.of("9.007199254740992E15"), items);

      List<Object> rows = select(Source.BIG_AVG, items.get(0));
      assertEquals(1, rows.size(), rows + " " + SENT);
   }

   // control: a decimal column (not an aggregate) is compared as before, not cast
   @Test
   void exactItemOfADecimalColumnSelectsItsRowUncast() throws Exception {
      List<Object> rows = select(Source.PLAIN, "0.5");
      assertEquals(1, rows.size(), rows + " " + SENT);
      assertEquals(0.5, ((Number) rows.get(0)).doubleValue());
      assertNoCast();
   }

   // control: a REAL aggregate's value is a Float, it stays uncast
   @Test
   void realMaxItemStaysUncast() throws Exception {
      List<String> items = listItems(Source.REAL_MAX);
      assertEquals(List.of("0.1"), items);

      List<Object> rows = select(Source.REAL_MAX, items.get(0));
      assertEquals(1, rows.size(), rows + " " + SENT);
      assertNoCast();
   }

   // control: the same AVG computed in memory selects its row
   @Test
   void averageInMemorySelectsItsRow() throws Exception {
      List<String> items = listItems(Source.MEMORY_AVG);
      assertEquals(1, items.size(), items.toString());

      List<Object> rows = select(Source.MEMORY_AVG, items.get(0));
      assertEquals(1, rows.size(), rows.toString());
   }

   private void assertNoCast() {
      for(String sql : SENT) {
         assertFalse(sql.toUpperCase().contains("CAST("), sql);
      }
   }

   private enum Source {
      AVG, BIG_AVG, PLAIN, REAL_MAX, MEMORY_AVG
   }

   private static boolean isReal(Source source) {
      return source == Source.REAL_MAX;
   }

   private static Worksheet worksheet(Source source) throws Exception {
      Worksheet ws = new Worksheet();

      if(source == Source.MEMORY_AVG) {
         EmbeddedTableAssembly t = new EmbeddedTableAssembly(ws, "T1");
         Object[][] data = new Object[INTS.length + 1][];
         data[0] = new Object[] { "pid", "v" };

         for(int i = 0; i < INTS.length; i++) {
            data[i + 1] = new Object[] { i + 1, new BigDecimal(INTS[i]).setScale(20) };
         }

         t.setEmbeddedData(new XEmbeddedTable(
            new String[] { XSchema.INTEGER, XSchema.DOUBLE }, data));
         ws.addAssembly(t);
         aggregate(t, AggregateFormula.AVG);
         return ws;
      }

      String table = switch(source) {
         case AVG -> "t83922";
         case BIG_AVG -> "t83922b";
         case REAL_MAX -> "t83922f";
         default -> "t83922r";
      };
      SQLBoundTableAssembly t = sqlTable(ws, table, isReal(source));

      if(source == Source.AVG || source == Source.BIG_AVG) {
         aggregate(t, AggregateFormula.AVG);
      }
      else if(source == Source.REAL_MAX) {
         aggregate(t, AggregateFormula.MAX);
      }

      return ws;
   }

   private static void aggregate(TableAssembly t, AggregateFormula formula) {
      ColumnSelection cols = t.getColumnSelection(false);
      DataRef v = null;

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         if(cols.getAttribute(i).getName().equals("v")) {
            v = cols.getAttribute(i);
         }
      }

      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addAggregate(new AggregateRef(v, formula));
      t.setAggregateInfo(ainfo);
      t.setAggregate(true);
   }

   private static Viewsheet viewsheet(Worksheet ws) throws Exception {
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      return vs;
   }

   private static SelectionListVSAssembly list(Viewsheet vs, Source source) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, LIST);
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "v"));
      ref.setDataType(isReal(source) ? XSchema.FLOAT : XSchema.DOUBLE);
      list.setDataRef(ref);
      list.setTableName("T1");
      vs.addAssembly(list);
      return list;
   }

   private static AssetEntry entry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                            "test/Bug83922", null,
                            OrganizationManager.getInstance().getCurrentOrgID());
   }

   private List<String> listItems(Source source) throws Exception {
      Viewsheet vs = viewsheet(worksheet(source));
      list(vs, source);
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry());
      vbox.reset(null, vs.getAssemblies(), new inetsoft.report.composition.ChangedAssemblyList(),
                 true, false, null);
      SelectionList items = ((SelectionListVSAssembly) vs.getAssembly(LIST)).getSelectionList();
      List<String> values = new ArrayList<>();

      for(int i = 0; i < items.getSelectionValueCount(); i++) {
         values.add(items.getSelectionValue(i).getValue());
      }

      return values;
   }

   /** Select the items in a list on T1 and return the v cells of a table on T1. */
   private List<Object> select(Source source, String... values) throws Exception {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      Viewsheet vs = viewsheet(worksheet(source));
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");
      tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
      ColumnSelection cols = new ColumnSelection();
      cols.addAttribute(new ColumnRef(new AttributeRef(null, "v")));
      tv.setColumnSelection(cols);
      vs.addAssembly(tv);
      SelectionListVSAssembly list = list(vs, source);
      SelectionList state = new SelectionList();

      for(String value : values) {
         SelectionValue sval = new SelectionValue(value, value);
         sval.setLevel(0);
         sval.setState(SelectionValue.STATE_SELECTED);
         state.addSelectionValue(sval);
      }

      list.setStateSelectionList(state);
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry());
      AssetQuerySandbox wbox = new AssetQuerySandbox(vbox.getWorksheet());
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);
      vbox.reset(null, vs.getAssemblies(), new inetsoft.report.composition.ChangedAssemblyList(),
                 true, false, null);
      vbox.refreshRuntimeConditionList("T1", false, new HashSet<>());
      TableLens lens = (TableLens) vbox.getData("TableV");
      lens.moreRows(Integer.MAX_VALUE);
      List<Object> cells = new ArrayList<>();

      for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
         cells.add(lens.getObject(r, 0));
      }

      return cells;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String table, boolean real)
      throws Exception
   {
      String text = "select " + table + ".pid, " + table + ".v from " + table;
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83922");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly t = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) t.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      t.setSQLEdited(false);
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "pid", "v" }) {
         boolean v = "v".equals(column);
         AttributeRef aref = new AttributeRef(column);
         aref.setSqlType(v ? (real ? Types.REAL : Types.DECIMAL) : Types.INTEGER);
         ColumnRef ref = new ColumnRef(aref);
         ref.setDataType(v ? (real ? XSchema.FLOAT : XSchema.DOUBLE) : XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      t.setColumnSelection(columns, false);
      t.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(t);
      return t;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
