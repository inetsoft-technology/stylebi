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

import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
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
 * Bug #84130: the range of a composite range slider with a string column is applied in memory
 * (bug #82975), so the base table of a mirror cannot be merged into the SQL of the mirror. The
 * conditions on the mirror (a selection list on the mirror, or the condition of a table bound to
 * the base, which the viewsheet applies on a mirror of the table) were then applied in memory too,
 * where 'abc' and 'ABC' are equal, instead of by the database. They must be pushed to the where
 * clause of the base query, and only the slider range stays in memory.
 *
 * Runs a real {@link ViewsheetSandbox} on a Derby table (case sensitive, like PostgreSQL), with
 * the default case insensitive in memory compare.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  MirrorQueryMemoryOnlyBasePushdownTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MirrorQueryMemoryOnlyBasePushdownTest {
   private static final String DB = "memory:bug84130";
   private static final String SLIDER = "Slider1";

   // (pid, vs). The CASE of the report has no ELSE, so the rows with pid > 5 are null, and the null
   // ticks make abc::1..b::5 a range that is not the full range. Row 8 is a 'b' outside of the
   // ranges used below.
   private static final Object[][] ROWS = {
      { 1, "abc" }, { 2, "abc" }, { 3, "ABC" }, { 4, "abd" }, { 5, "b" },
      { 6, null }, { 7, null }, { 8, "b" }
   };

   private static final Object[][][] RANGES = {
      { { "abc", 1 }, { "b", 5 } }, { { "abc", 2 }, { "b", 5 } }, { { "ABC", 3 }, { "b", 5 } }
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
      public XRepository xRepository() throws Exception {
         XRepository repo = mock(XRepository.class);
         JDBCDataSource ds = new JDBCDataSource();
         ds.setName("bug84130");
         ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
         ds.setURL("jdbc:derby:" + DB);
         ds.setRequireLogin(false);
         when(repo.getDataSource(any())).thenReturn(ds);
         return repo;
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
            stmt.executeUpdate("drop table t84130");
         }
         catch(Exception ignore) {
            // does not exist yet
         }

         stmt.executeUpdate("create table t84130 (pid int, vs varchar(20))");

         try(java.sql.PreparedStatement ps =
                conn.prepareStatement("insert into t84130 values (?, ?)"))
         {
            for(Object[] row : ROWS) {
               ps.setInt(1, (Integer) row[0]);
               ps.setString(2, (String) row[1]);
               ps.executeUpdate();
            }
         }
      }
   }

   @BeforeEach
   void setUp() {
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive("false");
      // the product default of defaults.properties, the sandbox has no such property otherwise
      oldPreview = SreeEnv.getProperty("query.preview.maxrow");
      SreeEnv.setProperty("query.preview.maxrow", "5000");
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() {
      caseSensitive(oldSensitive);
      if(oldPreview == null) {
         SreeEnv.remove("query.preview.maxrow");
      }
      else {
         SreeEnv.setProperty("query.preview.maxrow", oldPreview);
      }

      AssetDataCache.getCache().clearCache();
   }

   private static void caseSensitive(String value) {
      if(value == null) {
         SreeEnv.remove("string.compare.casesensitive");
      }
      else {
         SreeEnv.setProperty("string.compare.casesensitive", value);
      }

      Tool.invalidateCaseSensitive();
   }

   /** A selection list on a mirror of the table of the slider. */
   @Test
   void listOnMirrorIsAppliedByTheDatabase() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      assertEquals(List.of(1, 2), fx.pids(), "no slider range");
      assertTrue(fx.mirrorMergeable());
      assertTrue(fx.mirrorMergeable0());

      // string slider with a range: the range is in memory, the list is applied by the db
      assertEquals(List.of(1, 2), fx.selectAndGetPids(RANGES[0]));
      assertEquals(List.of(2), fx.selectAndGetPids(RANGES[1]));
      assertEquals(List.of(), fx.selectAndGetPids(RANGES[2]));

      // the mirror can not be merged into one SQL, which would drop the range of the slider
      fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertFalse(fx.baseMergeable());
      assertFalse(fx.mirrorMergeable());
      // but the conditions of the mirror are applied by the database, which the selection
      // lists use to decide whether strings that differ by case are the same (83527)
      assertTrue(fx.mirrorMergeable0());
   }

   @Test
   void physicalBaseTable() throws Exception {
      variant = PHYSICAL;
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      assertEquals(List.of(1, 2), fx.pids());
      assertEquals(List.of(2), fx.selectAndGetPids(RANGES[1]));
   }

   /** The column of the list is an alias of the base column. */
   @Test
   void aliasedColumnIsPushed() throws Exception {
      variant = ALIAS;
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      assertEquals(List.of(2), fx.selectAndGetPids(RANGES[1]));
      fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertTrue(fx.mirrorMergeable0());
   }

   /** An expression column of the mirror does not exist in the base, stays in memory. */
   @Test
   void mirrorExpressionColumnStaysInMemory() throws Exception {
      variant = EXPR;
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertFalse(fx.mirrorMergeable0());
      // applied in memory as before, where abc = ABC
      assertEquals(List.of(2, 3), fx.pids());
   }

   /** The list is on a mirror of the mirror, the condition passes the mirror in between. */
   @Test
   void mirrorOfMirrorPassesConditions() throws Exception {
      variant = STACKED;
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      assertEquals(List.of(1, 2), fx.pids());
      assertEquals(List.of(1, 2), fx.selectAndGetPids(RANGES[0]));
      assertEquals(List.of(2), fx.selectAndGetPids(RANGES[1]));
      fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertTrue(fx.mirrorMergeable0());
   }

   /**
    * The list is clicked after the slider range was applied and the table was loaded with the
    * range only: the data of the base table, cached by the key of its assembly, must not be
    * served for the base query that has the list added.
    */
   @Test
   void listClickedAfterRangeIsNotServedFromCache() throws Exception {
      listSelected = false;
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertEquals(List.of(2, 3, 4, 5), fx.pids(), "range only");
      fx.clickList();
      assertEquals(List.of(2), fx.pids());
   }

   /** The numeric slider has no memory only range, nothing changes. */
   @Test
   void numericSliderStaysMergeable() throws Exception {
      Fixture fx = fixture(new String[] { "pid" }, LIST_ON_MIRROR);
      fx.select(new Object[] { 2 }, new Object[] { 5 });
      fx.refresh();
      assertEquals(List.of(2), fx.pids());
      assertTrue(fx.baseMergeable());
      assertTrue(fx.mirrorMergeable());
      assertTrue(fx.mirrorMergeable0());
   }

   /**
    * A table bound to the base with its own condition, which is a top level OR. It has to stay one
    * group under the AND with the slider range: (range) AND (vs = 'abc' OR vs = 'b'), the 'b' of
    * row 8 is outside of the range.
    */
   @Test
   void conditionOfTableIsAppliedByTheDatabase() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" }, TABLE_CONDITION);
      assertEquals(List.of(1, 2, 5, 8), fx.pids(), "no slider range");

      assertEquals(List.of(1, 2, 5), fx.selectAndGetPids(RANGES[0]));
      assertEquals(List.of(2, 5), fx.selectAndGetPids(RANGES[1]));
      assertEquals(List.of(5), fx.selectAndGetPids(RANGES[2]));
   }

   /** The conditions are not moved to a base that has a max rows, the rows cut come first. */
   @Test
   void baseWithMaxRowsKeepsConditionsInMirror() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      fx.t1.setMaxRows(100);
      fx.select(RANGES[1][0], RANGES[1][1]);
      fx.refresh();
      assertFalse(fx.mirrorMergeable0());
   }

   /** A mirror of a base that is mergeable keeps the SQL it had. */
   @Test
   void mergeableBaseIsNotChanged() throws Exception {
      Fixture fx = fixture(new String[] { "vs", "pid" }, LIST_ON_MIRROR);
      assertTrue(fx.baseMergeable());
      assertTrue(fx.mirrorMergeable());
      assertTrue(fx.mirrorSql().contains("where"), fx.mirrorSql());
   }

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

   private static int indexOf(List<Object[]> ticks, Object[] tuple) {
      for(int i = 0; i < ticks.size(); i++) {
         if(Arrays.equals(ticks.get(i), tuple)) {
            return i;
         }
      }

      throw new IllegalArgumentException("no tick " + Arrays.toString(tuple));
   }

   private static final String ALIAS = "alias";
   private static final String EXPR = "expr";
   private static final String PHYSICAL = "physical";
   private static final String STACKED = "stacked";
   private String variant = "";
   private boolean listSelected = true;

   private static final int LIST_ON_MIRROR = 1;
   private static final int TABLE_CONDITION = 2;

   /**
    * @param kind LIST_ON_MIRROR: list 'abc' on mirror M of T1 and a table on M, or
    *             TABLE_CONDITION: a table on T1 with its own condition.
    */
   private Fixture fixture(String[] refs, int kind) throws Exception {
      Fixture fx = new Fixture();
      Worksheet ws = new Worksheet();
      TableAssembly t1 = variant.equals(PHYSICAL) ? physicalTable(ws) : sqlTable(ws);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M", t1);
      ws.addAssembly(mirror);
      MirrorTableAssembly top = mirror;
      String topName = "M";
      ColumnRef listRef = new ColumnRef(new AttributeRef("T1", "vs"));

      if(variant.equals(ALIAS)) {
         for(int i = 0; i < mirror.getColumnSelection(true).getAttributeCount(); i++) {
            ColumnRef c = (ColumnRef) mirror.getColumnSelection(true).getAttribute(i);

            if("vs".equals(c.getAttribute())) {
               c.setAlias("vsa");
            }
         }

         listRef = new ColumnRef(new AttributeRef("T1", "vs"));
         listRef.setAlias("vsa");
      }
      else if(variant.equals(EXPR)) {
         ExpressionRef exp = new ExpressionRef(null, null, "ex");
         exp.setExpression("field['vs']");
         exp.setDataType(XSchema.STRING);
         ColumnRef ecol = new ColumnRef(exp);
         ecol.setDataType(XSchema.STRING);
         mirror.getColumnSelection(true).addAttribute(ecol);
         mirror.getColumnSelection(false).addAttribute((ColumnRef) ecol.clone());
         listRef = ecol;
      }
      else if(variant.equals(STACKED)) {
         top = new MirrorTableAssembly(ws, "M2", mirror);
         ws.addAssembly(top);
         topName = "M2";
         listRef = new ColumnRef(new AttributeRef("M", "vs"));
      }

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");

      if(kind == LIST_ON_MIRROR) {
         tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, topName));
         tv.setColumnSelection((ColumnSelection) top.getColumnSelection(true).clone());
      }
      else {
         tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
         ColumnSelection cols = new ColumnSelection();

         for(String name : new String[] { "pid", "vs" }) {
            cols.addAttribute(new ColumnRef(new AttributeRef(null, name)));
         }

         tv.setColumnSelection(cols);
         ColumnRef vcol = new ColumnRef(new AttributeRef(null, "vs"));
         vcol.setDataType(XSchema.STRING);
         ConditionList list = new ConditionList();
         Condition c1 = new AssetCondition(XSchema.STRING);
         c1.setOperation(XCondition.EQUAL_TO);
         c1.addValue("abc");
         Condition c2 = new AssetCondition(XSchema.STRING);
         c2.setOperation(XCondition.EQUAL_TO);
         c2.addValue("b");
         list.append(new ConditionItem(vcol, c1, 0));
         list.append(new JunctionOperator(JunctionOperator.OR, 0));
         list.append(new ConditionItem(vcol, c2, 0));
         tv.setPreConditionList(list);
      }

      vs.addAssembly(tv);

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, SLIDER);
      DataRef[] drefs = new DataRef[refs.length];

      for(int i = 0; i < refs.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, refs[i]));
         ref.setDataType("vs".equals(refs[i]) ? XSchema.STRING : XSchema.INTEGER);
         drefs[i] = ref;
      }

      CompositeTimeInfo tinfo = new CompositeTimeInfo();
      tinfo.setDataRefs(drefs);
      slider.setTimeInfo(tinfo);
      slider.setTableName("T1");
      vs.addAssembly(slider);

      if(kind == LIST_ON_MIRROR) {
         SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "List1");
         list.setTableName(topName);
         ColumnRef lref = listRef;
         lref.setDataType(XSchema.STRING);
         list.setDataRef(lref);
         SelectionList all = new SelectionList();
         SelectionList state = new SelectionList();

         for(String v : new String[] { "abc", "ABC", "abd", "b" }) {
            SelectionValue sv = new SelectionValue(v, v);
            sv.setLevel(0);
            all.addSelectionValue(sv);
         }

         SelectionValue sel = new SelectionValue("abc", "abc");
         sel.setLevel(0);
         sel.setState(SelectionValue.STATE_SELECTED);
         if(listSelected) {
            state.addSelectionValue(sel);
         }

         list.setSelectionList(all);
         list.setStateSelectionList(state);
         vs.addAssembly(list);
         fx.list = list;
      }

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84130",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      Worksheet vws = vbox.getWorksheet();
      fx.t1 = (AbstractTableAssembly) vws.getAssembly("T1");
      fx.m = (AbstractTableAssembly) vws.getAssembly(topName);
      fx.topName = topName;
      AssetQuerySandbox wbox = new AssetQuerySandbox(vws);
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);
      fx.vbox = vbox;
      fx.wbox = wbox;
      fx.slider = slider;
      fx.refs = refs;
      fx.kind = kind;
      fx.refresh();
      return fx;
   }

   private static PhysicalBoundTableAssembly physicalTable(Worksheet ws) {
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, "T1");
      table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, "bug84130", "t84130"));
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "pid", "vs" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
         ref.setDataType("vs".equals(column) ? XSchema.STRING : XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t84130.pid, t84130.vs from t84130";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug84130");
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

   private final class Fixture {
      /** Select the range of a new slider state, and the pids of the table. */
      List<Object> selectAndGetPids(Object[][] range) throws Exception {
         Fixture fx = fixture(refs, kind);
         fx.select(range[0], range[1]);
         fx.refresh();
         return fx.pids();
      }

      void select(Object[] min, Object[] max) {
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

      /** Select abc in the list, as a click does. */
      void clickList(String... values) throws Exception {
         SelectionList state = new SelectionList();

         for(String value : values.length == 0 ? new String[] { "abc" } : values) {
            SelectionValue sel = new SelectionValue(value, value);
            sel.setLevel(0);
            sel.setState(SelectionValue.STATE_SELECTED);
            state.addSelectionValue(sel);
         }

         list.setStateSelectionList(state);
         refresh();
         vbox.lockWrite();

         try {
            vbox.reset(null, vbox.getViewsheet().getAssemblies(), new ChangedAssemblyList(), true, true, null);
         }
         finally {
            vbox.unlockWrite();
         }
      }

      void refresh() throws Exception {
         vbox.refreshRuntimeConditionList("T1", false, new HashSet<>());

         if(kind == LIST_ON_MIRROR) {
            vbox.refreshRuntimeConditionList(topName, false, new HashSet<>());
         }
      }

      List<Object> pids() throws Exception {
         TableLens lens = (TableLens) vbox.getData("TableV");
         List<Object> pids = new ArrayList<>();
         lens.moreRows(Integer.MAX_VALUE);

         for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
            Object v = lens.getObject(r, 0);
            pids.add(v instanceof Number n ? n.intValue() : v);
         }

         Collections.sort((List) pids);
         return pids;
      }

      /** What the merge of a mirror query tests, the base must be mergeable for it. */
      boolean mirrorMergeable() throws Exception {
         AssetQuery q = AssetQuery.createAssetQuery(
            m, AssetQuerySandbox.RUNTIME_MODE, wbox, false, 0L, true, false);
         return ((PreAssetQuery) q).isSourceMergeable();
      }

      /** What the selection lists test to treat strings that differ by case as equal (83527). */
      boolean mirrorMergeable0() throws Exception {
         AssetQuery q = AssetQuery.createAssetQuery(
            m, AssetQuerySandbox.RUNTIME_MODE, wbox, false, 0L, false, false);
         return q.isSourceMergeable0();
      }

      String mirrorSql() throws Exception {
         AssetQuery q = AssetQuery.createAssetQuery(
            m, AssetQuerySandbox.RUNTIME_MODE, wbox, false, 0L, true, false);
         q.merge(new VariableTable());
         UniformSQL u = q.getUniformSQL();
         return u == null ? "no sql" : u.toString().replaceAll("\\s+", " ");
      }

      boolean baseMergeable() throws Exception {
         AssetQuery q = AssetQuery.createAssetQuery(
            t1, AssetQuerySandbox.RUNTIME_MODE, wbox, false, 0L, true, false);
         return ((PreAssetQuery) q).isQueryMergeable(true);
      }

      AbstractTableAssembly t1;
      AbstractTableAssembly m;
      String topName;
      ViewsheetSandbox vbox;
      AssetQuerySandbox wbox;
      TimeSliderVSAssembly slider;
      SelectionListVSAssembly list;
      String[] refs;
      int kind;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   private String oldSensitive;
   private String oldPreview;
}
