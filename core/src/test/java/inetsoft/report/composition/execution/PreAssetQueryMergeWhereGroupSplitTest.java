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
import inetsoft.uql.asset.internal.ConditionUtil;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * Bug #83806: a composite string range slider holds memory-only conditions that contain OR
 * junctions. PreAssetQuery.mergeWhere used to give up separating the list when any junction
 * of any level was an OR, so a selection on the same table was not merged into the sql WHERE
 * either. The list is now separated by its top level junctions when they are all AND.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreAssetQueryMergeWhereGroupSplitTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreAssetQueryMergeWhereGroupSplitTest {
   private static final String DB = "memory:bug83806b";
   private static final String SLIDER = "Slider1";

   // (pid, vs) rows of the bug report, plus a null. An empty string is left out: a '' bound is a
   // value and a null bound only null (Bug #82974), covered by RangeConditionTest and
   // SelectionNullBlankConditionTest.
   private static final Object[][] ROWS = {
      { 1, "abc" }, { 2, "abc" }, { 3, "ABC" }, { 4, "abc " }, { 5, " abc" },
      { 7, "a%c" }, { 8, "a_c" }, { 9, "O'Brien" }, { 10, "null" }, { 11, "abd" },
      { 12, null }, { 13, "Abc" }, { 14, "ABD" }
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
            stmt.executeUpdate("drop table t83806b");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table t83806b (pid int, vs varchar(20))");

         try(java.sql.PreparedStatement ps =
            conn.prepareStatement("insert into t83806b values (?, ?)"))
         {
            for(Object[] row : ROWS) {
               ps.setInt(1, (Integer) row[0]);
               ps.setString(2, (String) row[1]);
               ps.executeUpdate();
            }
         }
      }
   }

   private boolean savedInited;
   private boolean savedSensitive;
   private final List<AssetQuerySandbox> boxes = new ArrayList<>();

   @BeforeEach
   void setUp() throws Exception {
      savedInited = (boolean) field("sinited").get(null);
      savedSensitive = (boolean) field("sensitive").get(null);
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() throws Exception {
      field("sinited").set(null, savedInited);
      field("sensitive").set(null, savedSensitive);
      AssetDataCache.getCache().clearCache();
   }

   private static Field field(String name) throws Exception {
      Field f = Tool.class.getDeclaredField(name);
      f.setAccessible(true);
      return f;
   }

   private static void caseSensitive(boolean sensitive) throws Exception {
      field("sensitive").set(null, sensitive);
      field("sinited").set(null, true);
   }

   // ---------------------------------------------------------------- helpers

   private static ConditionItem item(String col, int op, Object value, boolean mem) {
      String type = "vs".equals(col) ? XSchema.STRING : XSchema.INTEGER;
      Condition cond = new Condition(type);
      cond.setOperation(op);
      cond.addValue(value);
      cond.setMemoryOnly(mem);
      return new ConditionItem(new ColumnRef(new AttributeRef(null, col)), cond, 0);
   }

   private static ConditionList list(int junction, ConditionItem... items) {
      ConditionList list = new ConditionList();

      for(int i = 0; i < items.length; i++) {
         if(i > 0) {
            list.append(new JunctionOperator(junction, 0));
         }

         list.append(items[i]);
      }

      return list;
   }

   private static ConditionList and(ConditionList... lists) {
      return ConditionUtil.mergeConditionList(Arrays.asList(lists), JunctionOperator.AND);
   }

   /** the memory-only range list of a real composite (vs, pid) string slider. */
   private ConditionList sliderList(Fixture fx) throws Exception {
      List<Object[]> ticks = ticks("vs", "pid");
      fx.select(ticks.get(1), ticks.get(ticks.size() - 2));
      fx.refresh();
      return ((ConditionListWrapper) fx.table.getPreRuntimeConditionList()).getConditionList();
   }

   private PreAssetQuery merge(Fixture fx, ConditionList runtime, boolean[] fully)
      throws Exception
   {
      fx.table.setPreRuntimeConditionList(runtime);
      AssetQuery query = AssetQuery.createAssetQuery(
         fx.table, AssetQuerySandbox.RUNTIME_MODE, fx.wbox, false, 0L, true, false);
      PreAssetQuery pq = (PreAssetQuery) query;
      fully[0] = pq.mergeWhere(new VariableTable());
      return pq;
   }

   private static String where(PreAssetQuery pq) {
      return String.valueOf(pq.getUniformSQL().getWhere());
   }

   private static int count(ConditionList list) {
      return (list.getSize() + 1) / 2;
   }

   private static boolean allMemoryOnly(ConditionList list) {
      for(int i = 0; i < list.getSize(); i += 2) {
         if(!((Condition) list.getConditionItem(i).getXCondition()).isMemoryOnly()) {
            return false;
         }
      }

      return true;
   }

   // ---------------------------------------------------------------- tests

   /** control: the selection alone is pushed, nothing is left. */
   @Test
   void selectionAloneIsPushed() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, list(0, item("vs", XCondition.ONE_OF, "abc", false)), fully);
      assertTrue(fully[0]);
      assertTrue(where(pq).contains("IN"), where(pq));
      assertEquals(0, count(pq.preconds));
   }

   /** the bug: a selection plus the range of a real composite string slider. */
   @Test
   void selectionWithSliderRangeIsPushed() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList slider = sliderList(fx);
      int sliderItems = count(slider);
      assertTrue(sliderItems > 2);
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, and(list(0, item("vs", XCondition.ONE_OF, "abc", false)),
                                       slider), fully);
      assertTrue(fully[0]);
      assertTrue(where(pq).contains("IN") && !where(pq).contains(">"), where(pq));
      assertEquals(sliderItems, count(pq.preconds));
      assertTrue(allMemoryOnly(pq.preconds));
      assertTrue(pq.preconds.isValid());
      // the range stays out of the sql
      assertFalse(pq.isPreConditionListMergeable());
   }

   /** the range stays in memory, so the group by is not merged; without it, it is. */
   @Test
   void aggregateIsNotMergedWithSliderRange() throws Exception {
      for(boolean withSlider : new boolean[] { false, true }) {
         Fixture fx = fixture(new String[] { "vs", "pid" });
         ConditionList sel = list(0, item("vs", XCondition.ONE_OF, "abc", false));
         ConditionList runtime = withSlider ? and(sel, sliderList(fx)) : sel;
         AggregateInfo info = new AggregateInfo();
         info.addGroup(new GroupRef(new ColumnRef(new AttributeRef(null, "vs"))));
         info.addAggregate(new AggregateRef(new ColumnRef(new AttributeRef(null, "pid")),
                                            AggregateFormula.SUM));
         fx.table.setAggregateInfo(info);
         boolean[] fully = new boolean[1];
         PreAssetQuery pq = merge(fx, runtime, fully);
         assertTrue(where(pq).contains("IN"), where(pq));
         assertEquals(!withSlider, pq.isAggregateInfoMergeable(), "slider " + withSlider);
      }
   }

   /** the slider group as the first, the middle and the last group. */
   @Test
   void sliderGroupInAnyPosition() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList slider = sliderList(fx);
      int n = count(slider);
      ConditionList a = list(0, item("vs", XCondition.ONE_OF, "abc", false));
      ConditionList b = list(0, item("pid", XCondition.GREATER_THAN, 0, false));
      ConditionList[][] orders = {
         { slider, a }, { a, slider }, { a, slider, b }, { slider, a, b }, { a, b, slider } };
      int[] pushed = { 1, 1, 2, 2, 2 };

      for(int k = 0; k < orders.length; k++) {
         boolean[] fully = new boolean[1];
         ConditionList[] ls = new ConditionList[orders[k].length];

         for(int i = 0; i < ls.length; i++) {
            ls[i] = orders[k][i].clone();
         }

         PreAssetQuery pq = merge(fx, and(ls), fully);
         String label = "order " + k + " " + where(pq);
         assertTrue(fully[0], label);
         assertEquals(n, count(pq.preconds), label);
         assertTrue(allMemoryOnly(pq.preconds), label);
         assertTrue(pq.preconds.isValid(), label);
         assertTrue(where(pq).contains("IN"), label);
         assertEquals(pushed[k] == 2, where(pq).contains("pid"), label);
      }
   }

   /** a top level OR keeps the whole list in memory, as before. */
   @Test
   void topLevelOrIsNotSeparated() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList or = list(JunctionOperator.OR, item("vs", XCondition.ONE_OF, "abc", false),
                              item("pid", XCondition.GREATER_THAN, 3, true));
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, or, fully);
      assertFalse(fully[0]);
      assertEquals("null", where(pq));
      assertEquals(2, count(pq.preconds));
   }

   /** a top level OR next to the slider range: nothing is pushed. */
   @Test
   void topLevelOrWithSliderIsNotSeparated() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList slider = sliderList(fx);
      ConditionList list = slider.clone();
      list.append(new JunctionOperator(JunctionOperator.OR, 0));
      list.append(item("vs", XCondition.ONE_OF, "abc", false));
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, list, fully);
      assertFalse(fully[0]);
      assertEquals("null", where(pq));
      assertEquals(count(list), count(pq.preconds));
   }

   /** a designer list with an inner OR is pushed, the slider stays behind. */
   @Test
   void innerOrGroupIsPushedSliderStays() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList slider = sliderList(fx);
      ConditionList or = list(JunctionOperator.OR, item("pid", XCondition.EQUAL_TO, 1, false),
                              item("pid", XCondition.EQUAL_TO, 2, false));
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, and(or, slider), fully);
      assertTrue(fully[0]);
      assertTrue(where(pq).contains(" or "), where(pq));
      assertEquals(count(slider), count(pq.preconds));
      assertTrue(allMemoryOnly(pq.preconds));
      assertTrue(pq.preconds.isValid());
   }

   /** a group with a mergeable and an unmergeable item stays in memory as a whole. */
   @Test
   void partiallyUnmergeableGroupStaysWhole() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList mixed = list(JunctionOperator.OR, item("pid", XCondition.EQUAL_TO, 1, false),
                                 item("pid", XCondition.GREATER_THAN, 5, true));
      ConditionList sel = list(0, item("vs", XCondition.ONE_OF, "abc", false));
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, and(sel, mixed), fully);
      assertTrue(fully[0]);
      assertTrue(where(pq).contains("IN"), where(pq));
      assertFalse(where(pq).contains("pid"), where(pq));
      assertEquals(2, count(pq.preconds));
      assertTrue(pq.preconds.isValid());
      assertEquals(JunctionOperator.OR, pq.preconds.getJunction(1));
   }

   /** a flat AND list is separated item by item as before. */
   @Test
   void flatAndListSeparatedPerItem() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      ConditionList flat = list(0, item("vs", XCondition.ONE_OF, "abc", false),
                                item("pid", XCondition.GREATER_THAN, 5, true),
                                item("pid", XCondition.LESS_THAN, 12, false),
                                item("pid", XCondition.GREATER_THAN, 0, true));
      boolean[] fully = new boolean[1];
      PreAssetQuery pq = merge(fx, flat, fully);
      assertTrue(fully[0]);
      assertTrue(where(pq).contains("IN") && where(pq).contains("<"), where(pq));
      assertEquals(2, count(pq.preconds));
      assertTrue(allMemoryOnly(pq.preconds));
      assertEquals(0, pq.preconds.getItem(0).getLevel());
      assertEquals(0, pq.preconds.getItem(2).getLevel());
   }

   private static int indexOf(List<Object[]> ticks, Object[] tuple) {
      for(int i = 0; i < ticks.size(); i++) {
         if(Arrays.equals(ticks.get(i), tuple)) {
            return i;
         }
      }

      return -1;
   }

   /** the tick tuples in the order the slider shows them (TimeSliderVSAQuery.sortNullFirst). */
   private static List<Object[]> ticks(String... refs) {
      Set<List<Object>> seen = new LinkedHashSet<>();

      for(Object[] row : ROWS) {
         List<Object> tuple = new ArrayList<>();

         for(String ref : refs) {
            tuple.add("pid".equals(ref) ? row[0] : row[1]);
         }

         seen.add(tuple);
      }

      Object[][] data = new Object[seen.size() + 1][];
      data[0] = refs.clone();
      int r = 1;

      for(List<Object> tuple : seen) {
         data[r++] = tuple.toArray();
      }

      TableLens lens = TimeSliderVSAQuery.sortNullFirst(new DefaultTableLens(data));
      List<Object[]> ticks = new ArrayList<>();

      for(int i = 1; i < lens.getRowCount(); i++) {
         Object[] tuple = new Object[refs.length];

         for(int c = 0; c < refs.length; c++) {
            tuple[c] = lens.getObject(i, c);
         }

         ticks.add(tuple);
      }

      return ticks;
   }

   private Fixture fixture(String[] refs) throws Exception {
      return fixture(refs, false);
   }

   private Fixture fixture(String[] refs, boolean single) throws Exception {
      Fixture fx = new Fixture();
      Worksheet ws = new Worksheet();
      fx.table = sqlTable(ws);
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");
      tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
      ColumnSelection cols = new ColumnSelection();

      for(String name : new String[] { "pid", "vs" }) {
         cols.addAttribute(new ColumnRef(new AttributeRef(null, name)));
      }

      tv.setColumnSelection(cols);
      vs.addAssembly(tv);

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, SLIDER);
      DataRef[] drefs = new DataRef[refs.length];

      for(int i = 0; i < refs.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, refs[i]));
         ref.setDataType("vs".equals(refs[i]) ? XSchema.STRING : XSchema.INTEGER);
         drefs[i] = ref;
      }

      if(single) {
         SingleTimeInfo tinfo = new SingleTimeInfo();
         tinfo.setRangeTypeValue(TimeInfo.MEMBER);
         tinfo.setDataRef(drefs[0]);
         slider.setTimeInfo(tinfo);
      }
      else {
         CompositeTimeInfo tinfo = new CompositeTimeInfo();
         tinfo.setDataRefs(drefs);
         slider.setTimeInfo(tinfo);
      }

      slider.setTableName("T1");
      vs.addAssembly(slider);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug83806",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      // the sandbox works on its own copy of the worksheet
      Worksheet vws = vbox.getWorksheet();
      fx.table = (AbstractTableAssembly) vws.getAssembly("T1");
      AssetQuerySandbox wbox = new AssetQuerySandbox(vws);
      boxes.add(wbox);
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);
      fx.vbox = vbox;
      fx.wbox = wbox;
      fx.slider = slider;
      fx.refs = refs;
      return fx;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t83806.pid, t83806.vs from t83806";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83806");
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

      for(String column : new String[] { "pid", "vs" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType("vs".equals(column) ? XSchema.STRING : XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static class Fixture {
      void select(Object[] min, Object[] max) {
         // the slider selection of the ticks between the two ends, as the slider state
         List<Object[]> ticks = ticks(refs);
         int lo = indexOf(ticks, min);
         int hi = indexOf(ticks, max);
         SelectionList all = new SelectionList();
         SelectionList state = new SelectionList();

         for(int i = 0; i < ticks.size(); i++) {
            Object[] tick = ticks.get(i);
            StringBuilder label = new StringBuilder();
            StringBuilder value = new StringBuilder();

            for(int c = 0; c < tick.length; c++) {
               String str = tick[c] == null ? Tool.FAKE_NULL : String.valueOf(tick[c]);
               label.append(tick[c] == null ? "" : str);
               value.append(str);

               if(c < tick.length - 1) {
                  label.append(",");
                  value.append("::");
               }
            }

            SelectionValue sval = new SelectionValue(label.toString(), value.toString());
            sval.setLevel(0);
            all.addSelectionValue(sval);

            if(i >= lo && i <= hi) {
               SelectionValue sel = new SelectionValue(label.toString(), value.toString());
               sel.setLevel(0);
               sel.setState(SelectionValue.STATE_SELECTED);
               state.addSelectionValue(sel);
            }
         }

         slider.setSelectionList(all);
         slider.setStateSelectionList(state);
      }

      void refresh() throws Exception {
         vbox.refreshRuntimeConditionList("T1", false, new HashSet<>());
      }

      List<Object> pids() throws Exception {
         TableLens lens = (TableLens) vbox.getData("TableV");
         List<Object> pids = new ArrayList<>();
         lens.moreRows(Integer.MAX_VALUE);

         for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
            Object v = lens.getObject(r, 0);
            pids.add(v instanceof Number n ? n.intValue() : v);
         }

         return pids;
      }

      // the pids of the rows of a vs value, for the one-ref slider
      void addVsRows(Object vs, Set<Object> pids) {
         for(Object[] row : ROWS) {
            if(Objects.equals(row[1], vs)) {
               pids.add(row[0]);
            }
         }
      }

      AbstractTableAssembly table;
      ViewsheetSandbox vbox;
      AssetQuerySandbox wbox;
      TimeSliderVSAssembly slider;
      String[] refs;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
