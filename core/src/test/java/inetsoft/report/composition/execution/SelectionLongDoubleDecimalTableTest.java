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
 * Bug #85425: a column of a SQL query worksheet table that is a high-scale decimal on the database
 * (DECIMAL(12,4) / 3 is DECIMAL(31,23)) and is typed double never equalled the Double of a chart
 * point of 16 digits (0.3333333333333333), so brushing it or showing its details selected no row.
 * A selection list item goes through the same ConditionListHandler path.
 *
 * <p>A short value fails the same way: cast(pid as decimal(12,4)) / 6 * 3 holds
 * 0.49999999999999999999998 where the cell shows 0.5. Every value of such a column is compared
 * in double space, and the neighbours 2.4999, 2.5 and 2.5001 stay apart.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  SelectionLongDoubleDecimalTableTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionLongDoubleDecimalTableTest {
   private static final String DB = "memory:bug85425";
   private static final String LIST = "List1";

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
            stmt.executeUpdate("drop table t85425");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table t85425 (pid int, d decimal(12,4))");

         try(java.sql.PreparedStatement ps =
            conn.prepareStatement("insert into t85425 values (?, ?)"))
         {
            String[] neighbours = { "2.4999", "2.5", "2.5001" };

            for(int pid = 1; pid <= 6; pid++) {
               ps.setInt(1, pid);
               // pids 4, 5 and 6 hold the neighbours 2.4999, 2.5 and 2.5001
               ps.setBigDecimal(2, pid < 4 ? null : new java.math.BigDecimal(neighbours[pid - 4]));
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

   /** s1 = cast(pid as decimal(12,4)) / 3 is DECIMAL(31,23), the cell shows the double of it */
   @Test
   void longFractionSelectsItsRow() throws Exception {
      assertEquals(List.of(1), selectIn("s1", "0.3333333333333333"));
      assertEquals(List.of(2), selectIn("s1", "0.6666666666666666"));
      assertEquals(List.of(3), selectIn("s1", "1.0"));
   }

   @Test
   void severalLongFractionsSelectTheUnion() throws Exception {
      assertEquals(List.of(1, 2, 3),
                   selectIn("s1", "0.3333333333333333", "0.6666666666666666", "1.0"));
   }

   /** s6 = cast(pid as decimal(12,4)) / 6 * 3 is just below pid / 2, the cell shows pid / 2 */
   @Test
   void shortValueOfAComputedDecimalSelectsItsRow() throws Exception {
      assertEquals(List.of(1), selectIn("s6", "0.5"));
      assertEquals(List.of(2), selectIn("s6", "1.0"));
      assertEquals(List.of(1, 5), selectIn("s6", "0.5", "2.5"));
   }

   /** the conditions of a chart point (BETWEEN d AND d), a worksheet "=" and "<>" */
   @Test
   void conditionsOnAShortValueOfAComputedDecimal() throws Exception {
      assertEquals(List.of(1), filter("s6", XCondition.BETWEEN, false, 0.5, 0.5));
      assertEquals(List.of(2), filter("s6", XCondition.BETWEEN, false, 1.0, 1.0));
      assertEquals(List.of(1), filter("s6", XCondition.EQUAL_TO, false, 0.5));
      assertEquals(List.of(2), filter("s6", XCondition.EQUAL_TO, false, 1.0));
      assertEquals(List.of(2, 3, 4, 5, 6), filter("s6", XCondition.EQUAL_TO, true, 0.5));
      assertEquals(List.of(1, 2), filter("s6", XCondition.ONE_OF, false, 0.5, 1.0));
   }

   @Test
   void conditionsKeepTheNeighboursOfADecimalColumnApart() throws Exception {
      String[] values = { "2.4999", "2.5", "2.5001" };

      for(int i = 0; i < values.length; i++) {
         double value = Double.parseDouble(values[i]);
         List<Integer> others = new ArrayList<>(List.of(4, 5, 6));
         others.remove(Integer.valueOf(4 + i));
         assertEquals(List.of(4 + i), filter("d", XCondition.EQUAL_TO, false, value));
         assertEquals(List.of(4 + i), filter("d", XCondition.BETWEEN, false, value, value));
         // pids 1 to 3 have no d, and NULL is not selected by a negated condition
         assertEquals(others, filter("d", XCondition.EQUAL_TO, true, value));
      }
   }

   /** a condition saved as double on a column that is now text is not cast to double */
   @Test
   void staleDoubleConditionOnATextColumnIsNotCast() throws Exception {
      assertEquals(List.of(), filter("txt", XCondition.EQUAL_TO, false, 0.5));
   }

   /** a value of fewer than 16 digits keeps its neighbours apart */
   @Test
   void shortValuesStayApart() throws Exception {
      assertEquals(List.of(4), selectIn("d", "2.4999"));
      assertEquals(List.of(5), selectIn("d", "2.5"));
      assertEquals(List.of(6), selectIn("d", "2.5001"));
   }

   private List<Integer> filter(String column, int op, boolean negated, Object... values)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws);
      table.setSQLMergeable(true);
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(op);
      cond.setNegated(negated);

      for(Object value : values) {
         cond.addValue(value);
      }

      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
      ref.setDataType(XSchema.DOUBLE);
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(ref, cond, 0));
      table.setPreRuntimeConditionList(conditions);

      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      return pids(box.getTableLens("T1", AssetQuerySandbox.RUNTIME_MODE));
   }

   private static List<Integer> pids(TableLens lens) {
      List<Integer> pids = new ArrayList<>();
      lens.moreRows(Integer.MAX_VALUE);

      for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
         pids.add(((Number) lens.getObject(r, 0)).intValue());
      }

      Collections.sort(pids);
      return pids;
   }

   private List<Integer> selectIn(String column, String... values) throws Exception {
      Worksheet ws = new Worksheet();

      sqlTable(ws).setSQLMergeable(true);

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");
      tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
      ColumnSelection cols = new ColumnSelection();

      for(String name : new String[] { "pid", "s1", "s6", "d" }) {
         cols.addAttribute(new ColumnRef(new AttributeRef(null, name)));
      }

      tv.setColumnSelection(cols);
      vs.addAssembly(tv);

      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, LIST);
      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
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
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug85425",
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
      return pids((TableLens) vbox.getData("TableV"));
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t85425.pid, cast(t85425.pid as decimal(12,4)) / 3 as s1, " +
         "cast(t85425.pid as decimal(12,4)) / 6 * 3 as s6, t85425.d, " +
         "cast('abc' as varchar(3)) as txt from t85425";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug85425");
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

      for(String column : new String[] { "pid", "s1", "s6", "d", "txt" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType("pid".equals(column) ? XSchema.INTEGER :
                         "txt".equals(column) ? XSchema.STRING : XSchema.DOUBLE);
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
