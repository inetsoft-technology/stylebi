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
 * Bug #82975: the ticks of a composite range slider are sorted in java (case-insensitive by
 * default), but the range condition of the selected ends was merged into the sql WHERE, where
 * the collation of the database compares the strings. The table then showed rows outside the
 * ticks between the selected ends (or none). The condition of a composite slider with a
 * string ref is now evaluated in memory with the tick comparator. The table rows are read
 * through a real viewsheet sandbox on Derby (binary collation) and compared with the rows of
 * the ticks between the ends, in the tick order.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  CompositeSliderStringRangeCollationTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CompositeSliderStringRangeCollationTest {
   private static final String DB = "memory:bug82975";
   private static final String SLIDER = "Slider1";

   // (pid, vs) rows of the bug report, plus a null. An empty string is left out on purpose: the
   // slider range builder (RangeConditionListCreator.isNullValue) and Condition NULL treat "" as
   // null, so a table holding both null and "" is a known limit, see the PR.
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
            stmt.executeUpdate("drop table t82975");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table t82975 (pid int, vs varchar(20))");

         try(java.sql.PreparedStatement ps =
            conn.prepareStatement("insert into t82975 values (?, ?)"))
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

   /** composite (vs, pid): the range is evaluated in memory, rows equal the ticks in range. */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void stringThenIntRange(boolean sensitive) throws Exception {
      caseSensitive(sensitive);
      List<Object[]> ticks = ticks("vs", "pid");

      // the two ranges of the report, plus ends on the null and the empty string, mixed case
      // duplicates, and the full range
      checkRanges(ticks, new String[] { "vs", "pid" }, new Object[][][] {
         { { " abc", 5 }, { "a_c", 8 } },
         { { "abc", 1 }, { "ABC", 3 } },
         { { "abc", 2 }, { "abd", 11 } },
         { { null, 12 }, { "a%c", 7 } },
         { { "a%c", 7 }, { "a_c", 8 } },
         { { "ABC", 3 }, { "abc ", 4 } },
         { { "Abc", 13 }, { "ABD", 14 } },
         { { "O'Brien", 9 }, { "O'Brien", 9 } },
      });
   }

   /** composite (pid, vs): the string is the second level of the range tree. */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void intThenStringRange(boolean sensitive) throws Exception {
      caseSensitive(sensitive);
      List<Object[]> ticks = ticks("pid", "vs");
      checkRanges(ticks, new String[] { "pid", "vs" }, new Object[][][] {
         { { 1, "abc" }, { 8, "a_c" } },
         { { 3, "ABC" }, { 3, "ABC" } },
         { { 5, " abc" }, { 11, "abd" } },
         { { 7, "a%c" }, { 12, null } },
      });
   }

   /** a plain string dimension on a range slider is a composite with one ref. */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void oneStringRefRange(boolean sensitive) throws Exception {
      caseSensitive(sensitive);
      List<Object[]> ticks = ticks("vs");
      checkRanges(ticks, new String[] { "vs" }, new Object[][][] {
         { { " abc" }, { "a_c" } },
         { { "a%c" }, { "a_c" } },
         { { null }, { "a%c" } },
         { { "a_c" }, { "O'Brien" } },
      });
   }

   /** numeric composite: still merged into the sql, rows still right. */
   @Test
   void numericCompositeStillPushed() throws Exception {
      Fixture fx = fixture(new String[] { "pid" });
      fx.select(new Object[] { 3 }, new Object[] { 8 });
      fx.refresh();
      assertFalse(isMemoryOnly(fx.table.getPreRuntimeConditionList()));
      assertTrue(preMergeable(fx), "numeric range must stay pushed down");
      assertEquals(List.of(3, 4, 5, 7, 8), new ArrayList<>(new TreeSet<>(fx.pids())));
   }

   /** a single time info (member) slider is not touched, even on a string column. */
   @Test
   void singleTimeInfoStillPushed() throws Exception {
      Fixture fx = fixture(new String[] { "vs" }, true);
      fx.select(new Object[] { "abc" }, new Object[] { "abd" });
      fx.refresh();
      assertFalse(isMemoryOnly(fx.table.getPreRuntimeConditionList()));
      assertTrue(preMergeable(fx), "single time info range must stay pushed down");
   }

   /** a condition the user wrote on a string column is pushed as before. */
   @Test
   void userStringConditionStillPushed() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" });
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.addValue("M");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(fx.table.getColumnSelection(false).getAttribute("vs"), cond, 0));
      fx.table.setPreConditionList(list);
      assertTrue(preMergeable(fx), "user string condition must stay pushed down");
      assertFalse(cond.isMemoryOnly());
   }

   /** the marker survives the clones of the condition item and list. */
   @Test
   void markerSurvivesClone() {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.addValue("a");
      cond.setMemoryOnly(true);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "vs"), cond, 0));
      assertTrue(isMemoryOnly(list.clone()));
      assertTrue(((Condition) ((ConditionItem) list.getConditionItem(0).clone()).getXCondition())
                    .isMemoryOnly());
   }

   private void checkRanges(List<Object[]> ticks, String[] refs, Object[][][] ranges)
      throws Exception
   {
      for(Object[][] range : ranges) {
         Fixture fx = fixture(refs);
         int lo = indexOf(ticks, range[0]);
         int hi = indexOf(ticks, range[1]);
         Object[][] ends = range;

         // the tick order depends on string.compare.casesensitive, the slider picks by position
         if(lo > hi) {
            ends = new Object[][] { range[1], range[0] };
            int tmp = lo;
            lo = hi;
            hi = tmp;
         }

         assertTrue(lo >= 0 && hi >= lo, "bad range " + Arrays.deepToString(range));

         // the rows of the ticks between the ends: the tick tuples carry the pid (or the vs)
         Set<Object> expected = new TreeSet<>();
         int pidIdx = Arrays.asList(refs).indexOf("pid");

         for(int i = lo; i <= hi; i++) {
            Object[] tick = ticks.get(i);

            if(pidIdx >= 0) {
               expected.add(tick[pidIdx]);
            }
            else {
               fx.addVsRows(tick[0], expected);
            }
         }

         fx.select(ends[0], ends[1]);
         fx.refresh();
         String label = Arrays.deepToString(range) + " " + Arrays.toString(refs) +
            " sensitive=" + Tool.isCaseSensitive();
         assertEquals(new ArrayList<>(expected), new ArrayList<>(new TreeSet<>(fx.pids())), label);
         assertTrue(isMemoryOnly(fx.table.getPreRuntimeConditionList()), label);
         assertFalse(preMergeable(fx), label);
      }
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

   private static boolean isMemoryOnly(ConditionListWrapper wrapper) {
      ConditionList list = wrapper.getConditionList();
      boolean any = false;

      for(int i = 0; i < list.getSize(); i += 2) {
         any = true;

         if(!((Condition) list.getConditionItem(i).getXCondition()).isMemoryOnly()) {
            return false;
         }
      }

      return any;
   }

   private static boolean isMemoryOnly(ConditionList list) {
      return isMemoryOnly((ConditionListWrapper) list);
   }

   private static boolean preMergeable(Fixture fx) throws Exception {
      AssetQuery query = AssetQuery.createAssetQuery(
         fx.table, AssetQuerySandbox.RUNTIME_MODE, fx.wbox, false, 0L, true, false);
      return ((PreAssetQuery) query).isPreConditionListMergeable();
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
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug82975",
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
      String text = "select t82975.pid, t82975.vs from t82975";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82975");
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
