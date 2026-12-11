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
import inetsoft.mv.MVManager;
import inetsoft.report.XSessionManager;
import inetsoft.report.filter.OthersComparator;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.script.graal.pool.PoolConfig;
import inetsoft.util.script.graal.pool.WorksheetScriptEnv;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.util.ThreadContext;
import java.lang.reflect.*;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.erm.DataRef;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83276: two charts bound to one worksheet table. ViewsheetSandbox.getBoundTable wrote the
 * pre conditions and the date comparison of the first assembly that reached the table into the
 * shared worksheet table, so every later assembly bound to it read the first one's conditions and
 * lost rows. The conditions must go on the per-assembly copy only. Needs a JDBC source: an
 * embedded table is masked by another assembly having set the guard first.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  BoundTableConditionIsolationTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BoundTableConditionIsolationTest {
   private static final String DB = "memory:bug83276";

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
         try { stmt.executeUpdate("drop table st"); } catch(Exception ignore) { }
         stmt.executeUpdate("create table st (d date, num int)");
         String[] rows = { "2019-03-01", "2020-02-22", "2020-02-23", "2020-02-28", "2020-02-29",
                           "2020-03-01", "2020-03-02", "2019-02-28" };
         int n = 1;
         for(String r : rows) {
            stmt.executeUpdate("insert into st values ('" + r + "', " + (n++) + ")");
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
      for(AssetQuerySandbox box : boxes) {
         if(box.peekScriptEnv() instanceof WorksheetScriptEnv env) {
            env.retire();
         }
      }
      boxes.clear();
      AssetDataCache.getCache().clearCache();
   }

   @BeforeEach
   void saveThreadPrincipal() {
      principal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
   }

   @AfterEach
   void restoreThreadPrincipal() {
      ThreadContext.setPrincipal(principal);
   }

   @ParameterizedTest(name = "table bound through a mirror: {0}")
   @ValueSource(booleans = { false, true })
   void dateComparisonOfFirstChartDoesNotLeakToSecond(boolean mirror) throws Exception {
      Map<String, String> c0 = run(mirror, "C0").rows;
      Map<String, String> c1 = run(mirror, "C1").rows;
      assertEquals(4, rowCount(c0.get("C0")));
      assertEquals(4, rowCount(c1.get("C1")));

      Result first = run(mirror, "C0", "C1");
      assertEquals(c0.get("C0"), first.rows.get("C0"));
      assertEquals(c1.get("C1"), first.rows.get("C1"));
      assertNull(first.basePre, "worksheet table must not hold a chart's conditions");

      Result second = run(mirror, "C1", "C0");
      assertEquals(c0.get("C0"), second.rows.get("C0"));
      assertEquals(c1.get("C1"), second.rows.get("C1"));
      assertNull(second.basePre, "worksheet table must not hold a chart's conditions");
   }

   @ParameterizedTest(name = "table bound through a mirror: {0}")
   @ValueSource(booleans = { false, true })
   void preConditionOfFirstChartDoesNotLeakToSecond(boolean mirror) throws Exception {
      // NUM > 6 keeps two rows
      assertEquals(2, rowCount(run(mirror, "P").rows.get("P")));
      assertEquals(8, rowCount(run(mirror, "N").rows.get("N")));

      Result first = run(mirror, "P", "N");
      assertEquals(2, rowCount(first.rows.get("P")));
      assertEquals(8, rowCount(first.rows.get("N")));
      assertNull(first.basePre, "worksheet table must not hold a chart's conditions");

      Result second = run(mirror, "N", "P");
      assertEquals(2, rowCount(second.rows.get("P")));
      assertEquals(8, rowCount(second.rows.get("N")));
      assertNull(second.basePre, "worksheet table must not hold a chart's conditions");
   }

   private static int rowCount(String dump) {
      return Integer.parseInt(dump.substring("rows=".length()).split(" ")[0]);
   }

   private static class Result {
      final Map<String, String> rows = new LinkedHashMap<>();
      String basePre;
   }

   private Result run(boolean mirror, String... order) throws Exception {
      AssetDataCache.getCache().clearCache();
      Worksheet ws = new Worksheet();
      sqlTable(ws);
      String source = "T1";

      if(mirror) {
         MirrorTableAssembly m =
            new MirrorTableAssembly(ws, "M1", (TableAssembly) ws.getAssembly("T1"));
         ws.addAssembly(m);
         m.updateColumnSelection();
         source = "M1";
      }

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      vs.addAssembly(chart(vs, "C0", source, XConstants.YEAR_DATE_GROUP, 1, "2020-02-29"));
      vs.addAssembly(chart(vs, "C1", source, XConstants.WEEK_DATE_GROUP, 1, "2020-03-01"));
      ChartVSAssembly p = chart(vs, "P", source, 0, 0, null);
      p.setPreConditionList(numGreaterThan(6));
      vs.addAssembly(p);
      vs.addAssembly(chart(vs, "N", source, 0, 0, null));
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug83276",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      boxes.add(box);
      Field wbox = ViewsheetSandbox.class.getDeclaredField("wbox");
      wbox.setAccessible(true);
      wbox.set(vbox, box);
      Result result = new Result();

      for(String name : order) {
         vbox.getVGraphPair(name, true, null);
         Object data = vbox.getData(name);
         assertTrue(data instanceof DataSet, name + " returned " + data);
         result.rows.put(name, dump((DataSet) data));
      }

      TableAssembly base = (TableAssembly) ws.getAssembly("T1");
      ConditionListWrapper pre = base.getPreRuntimeConditionList();
      result.basePre = pre == null || pre.isEmpty() ? null : pre.toString();
      return result;
   }

   private static ConditionList numGreaterThan(int value) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "NUM"));
      ref.setDataType(XSchema.INTEGER);
      AssetCondition condition = new AssetCondition();
      condition.setOperation(XCondition.GREATER_THAN);
      condition.setType(XSchema.INTEGER);
      condition.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, condition, 0));
      return list;
   }

   private static String dump(DataSet ds) {
      StringBuilder b = new StringBuilder("rows=" + ds.getRowCount());
      for(int r = 0; r < ds.getRowCount() && r < 12; r++) {
         b.append(" [");
         for(int c = 0; c < ds.getColCount(); c++) {
            b.append(ds.getData(c, r)).append(c < ds.getColCount() - 1 ? "|" : "");
         }
         b.append("]");
      }
      return b.toString();
   }

   private static ChartVSAssembly chart(Viewsheet vs, String name, String source,
                                         int level, int pre, String end) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, source));
      VSChartInfo info = chart.getVSChartInfo();
      info.setChartType(inetsoft.uql.viewsheet.graph.GraphTypes.CHART_BAR);
      AttributeRef attr = new AttributeRef(null, "D");
      attr.setDataType(XSchema.DATE);
      ColumnRef column = new ColumnRef(attr);
      column.setDataType(XSchema.DATE);
      VSChartDimensionRef dim = new VSChartDimensionRef(column);
      dim.setGroupColumnValue("D");
      dim.setDataType(XSchema.DATE);
      dim.setDateLevelValue(XConstants.DAY_DATE_GROUP + "");
      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("NUM");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      if(end == null) {
         return chart;
      }

      DateComparisonInfo dc = new DateComparisonInfo();
      StandardPeriods periods = new StandardPeriods();
      periods.setDateLevel(level);
      periods.setPreCount(pre);
      periods.setToDayAsEndDay(false);
      periods.setEndDateValue(end);
      periods.setToDate(false);
      periods.setInclusive(true);
      dc.setDateComparisonPeriods(periods);
      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setGranularity(DateComparisonInfo.DAY);
      interval.setLevel(level == XConstants.YEAR_DATE_GROUP ? DateComparisonInfo.YEAR_TO_DATE :
                        DateComparisonInfo.WEEK_TO_DATE);
      interval.setContextLevel(level);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(DateComparisonInfo.VALUE);
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).setDateComparisonInfo(dc);
      return chart;
   }

   private static void sqlTable(Worksheet ws) throws Exception {
      String text = "select st.d, st.num from st";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83276");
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

      for(String[] column : new String[][] { { "D", XSchema.DATE }, { "NUM", XSchema.INTEGER } })
      {
         ColumnRef ref = new ColumnRef(new AttributeRef(column[0]));
         ref.setDataType(column[1]);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   private java.security.Principal principal;
   private final List<AssetQuerySandbox> boxes = new ArrayList<>();
}
