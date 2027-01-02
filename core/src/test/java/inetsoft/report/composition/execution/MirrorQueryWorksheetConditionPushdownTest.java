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
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Plugins;
import inetsoft.util.Tool;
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
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #84130: a condition that the worksheet designer defined on a mirror table must be applied
 * by the database while a string composite range slider on the base table of the mirror has a
 * range. The range is applied in memory (bug #82975), and the mirror of a worksheet table in the
 * viewsheet runtime gets a copy of the runtime conditions of its base, so the list of the
 * conditions of the mirror (designer list and runtime list) holds the memory only range next to
 * the condition of the designer. The condition of the designer was then applied in memory too,
 * where 'abc' and 'ABC' are equal, instead of by the database. Only the top level AND groups that
 * hold the memory only range stay in memory.
 *
 * Runs a real {@link ViewsheetSandbox} on a Derby table (case sensitive, like PostgreSQL), with
 * the default case insensitive in memory compare.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  MirrorQueryWorksheetConditionPushdownTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MirrorQueryWorksheetConditionPushdownTest {
   private static final String DB = "memory:bug84130ws";
   private static final String SLIDER = "Slider1";

   // (pid, vs). The rows with pid > 5 have no value, so the null ticks make abc::1..b::5 a range
   // that is not the full range. Row 8 is a 'b' outside of the ranges used below.
   private static final Object[][] ROWS = {
      { 1, "abc" }, { 2, "abc" }, { 3, "ABC" }, { 4, "abd" }, { 5, "b" },
      { 6, null }, { 7, null }, { 8, "b" }
   };

   private static final Object[][] WIDE = { { "abc", 1 }, { "b", 5 } };
   private static final Object[][] NARROW = { { "abc", 2 }, { "b", 5 } };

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
         when(repo.getDataSource(any())).thenReturn(dataSource());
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
            stmt.executeUpdate("drop table t84130");
         }
         catch(Exception ignore) {
            // does not exist yet
         }

         stmt.executeUpdate("create table t84130 (pid int, vs varchar(20))");

         try(PreparedStatement ps = conn.prepareStatement("insert into t84130 values (?, ?)")) {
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

   @Test
   void noRange() throws Exception {
      Fixture fx = new Fixture().eq("M", "abc").build("vs", "pid");
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void wideRangeKeepsWorksheetConditionInTheDatabase() throws Exception {
      Fixture fx = new Fixture().eq("M", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void narrowRange() throws Exception {
      Fixture fx = new Fixture().eq("M", "abc").build("vs", "pid");
      fx.select(NARROW);
      assertEquals(List.of(2), fx.pids("TableV"));
   }

   @Test
   void variableCondition() throws Exception {
      Fixture fx = new Fixture().eqVariable("M", "v", "abc").build("vs", "pid");
      assertEquals(List.of(1, 2), fx.pids("TableV"));

      // the data of a viewsheet is kept until it is reset, so the range gets its own sandbox
      fx = new Fixture().eqVariable("M", "v", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void numberSliderControl() throws Exception {
      Fixture fx = new Fixture().eq("M", "abc").build("pid");
      fx.select(new Object[][] { { 1 }, { 5 } });
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void conditionOnTheMiddleMirrorOfAStack() throws Exception {
      Fixture fx = new Fixture().stacked().eq("M", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void conditionOnTheTopMirrorOfAStack() throws Exception {
      Fixture fx = new Fixture().stacked().eq("M2", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void designerOrGroupIsPushedWhole() throws Exception {
      Fixture fx = new Fixture().orEq("M", "abc", "b").build("vs", "pid");
      assertEquals(List.of(1, 2, 5, 8), fx.pids("TableV"));

      fx = new Fixture().orEq("M", "abc", "b").build("vs", "pid");
      fx.select(WIDE);
      // the OR group of the designer is one top level group, the range removes row 8 only
      assertEquals(List.of(1, 2, 5), fx.pids("TableV"));
   }

   /** Two mirrors of one table with different designer conditions, one range, one cache. */
   @Test
   void mirrorsWithDifferentConditionsDoNotShareTheBaseData() throws Exception {
      Fixture fx = new Fixture().eq("M", "abc").secondMirror("Mb", "b").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
      assertEquals(List.of(5), fx.pids("TableVb"));
      // again, the data of the base is now cached
      assertEquals(List.of(1, 2), fx.pids("TableV"));
      assertEquals(List.of(5), fx.pids("TableVb"));
   }

   /**
    * The value of the variable of the condition differs, the range is the same. The data of the
    * base table is cached for all sandboxes, the key must hold the pushed condition.
    */
   @Test
   void variableValueIsPartOfTheCachedBaseData() throws Exception {
      Fixture fx = new Fixture().eqVariable("M", "v", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));

      fx = new Fixture().eqVariable("M", "v", "b").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(5), fx.pids("TableV"));

      fx = new Fixture().eqVariable("M", "v", "abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   /**
    * The mirror has a designer condition on an expression column of its own, which cannot be
    * moved to the base. The condition of the table bound to the mirror (from above) must
    * still be applied by the database, as without the designer condition.
    */
   @Test
   void unmovableDesignerGroupDoesNotBlockTheConditionOfTheTable() throws Exception {
      Fixture fx = new Fixture().expressionGroup().tableCondition("abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   @Test
   void unmovableDesignerGroupNoRange() throws Exception {
      Fixture fx = new Fixture().expressionGroup().tableCondition("abc").build("vs", "pid");
      assertEquals(List.of(1, 2), fx.pids("TableV"));
   }

   /** A designer condition that the base does not accept (a per row script value). */
   @Test
   void designerGroupTheBaseDoesNotAcceptDoesNotBlockTheConditionOfTheTable() throws Exception {
      Fixture fx = new Fixture().scriptGroup().tableCondition("abc").build("vs", "pid");
      fx.select(WIDE);
      assertEquals(List.of(1, 2), fx.pids("TableV"));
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

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t84130.pid, t84130.vs from t84130";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = dataSource();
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

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug84130ws");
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

   /**
    * The worksheet: T1 (SQL), M = mirror of T1 with the designer condition, optionally M2 =
    * mirror of M (the table is bound to the top of the stack), optionally a second mirror Mb of
    * T1 with its own condition and a second table. The viewsheet has a composite or number range
    * slider on T1.
    */
   private final class Fixture {
      Fixture eq(String mirror, String value) {
         conditions.put(mirror, condition(value, null));
         return this;
      }

      Fixture eqVariable(String mirror, String variable, String value) {
         conditions.put(mirror, condition(null, variable));
         variables.put(variable, value);
         return this;
      }

      Fixture orEq(String mirror, String value1, String value2) {
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(vsRef(), assetCondition(value1, null), 0));
         list.append(new JunctionOperator(JunctionOperator.OR, 0));
         list.append(new ConditionItem(vsRef(), assetCondition(value2, null), 0));
         conditions.put(mirror, list);
         return this;
      }

      /** A designer condition e > 0 on an expression column e of M. */
      Fixture expressionGroup() {
         expression = true;
         return this;
      }

      /** A designer condition pid > field['pid'] - 1 on M, which only the memory path evaluates. */
      Fixture scriptGroup() {
         script = true;
         return this;
      }

      /** The condition vs = value of the table TableV, on the mirror it is bound to. */
      Fixture tableCondition(String value) {
         tableValue = value;
         return this;
      }

      Fixture stacked() {
         stacked = true;
         return this;
      }

      Fixture secondMirror(String name, String value) {
         second = name;
         conditions.put(name, condition(value, null));
         return this;
      }

      private ConditionList condition(String value, String variable) {
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(vsRef(), assetCondition(value, variable), 0));
         return list;
      }

      private Condition assetCondition(String value, String variable) {
         Condition cond = new AssetCondition(XSchema.STRING);
         cond.setOperation(XCondition.EQUAL_TO);
         cond.addValue(variable != null ? new UserVariable(variable) : value);
         return cond;
      }

      private ColumnRef vsRef() {
         ColumnRef ref = new ColumnRef(new AttributeRef("T1", "vs"));
         ref.setDataType(XSchema.STRING);
         return ref;
      }

      Fixture build(String... refs) throws Exception {
         this.refs = refs;
         Worksheet ws = new Worksheet();
         TableAssembly t1 = sqlTable(ws);
         MirrorTableAssembly m = new MirrorTableAssembly(ws, "M", t1);
         ws.addAssembly(m);
         MirrorTableAssembly top = m;

         if(stacked) {
            top = new MirrorTableAssembly(ws, "M2", m);
            ws.addAssembly(top);
         }

         MirrorTableAssembly mb = null;

         if(second != null) {
            mb = new MirrorTableAssembly(ws, second, t1);
            ws.addAssembly(mb);
         }

         // the designer condition of a mirror is on a column of its base
         for(Map.Entry<String, ConditionList> e : conditions.entrySet()) {
            ConditionList list = e.getValue();

            if(e.getKey().equals("M2")) {
               for(int i = 0; i < list.getSize(); i += 2) {
                  ColumnRef ref = new ColumnRef(new AttributeRef("M", "vs"));
                  ref.setDataType(XSchema.STRING);
                  list.getConditionItem(i).setAttribute(ref);
               }
            }

            ((MirrorTableAssembly) ws.getAssembly(e.getKey())).setPreConditionList(list);
         }

         if(expression || script) {
            ConditionList list = new ConditionList();

            if(expression) {
               ExpressionRef exp = new ExpressionRef(null, null, "e");
               exp.setExpression("field['pid'] + 0");
               exp.setDataType(XSchema.INTEGER);
               ColumnRef ecol = new ColumnRef(exp);
               ecol.setDataType(XSchema.INTEGER);
               m.getColumnSelection(true).addAttribute(ecol);
               m.getColumnSelection(false).addAttribute((ColumnRef) ecol.clone());
               Condition cond = new AssetCondition(XSchema.INTEGER);
               cond.setOperation(XCondition.GREATER_THAN);
               cond.addValue(0);
               list.append(new ConditionItem(ecol, cond, 0));
            }
            else {
               ColumnRef pref = new ColumnRef(new AttributeRef("T1", "pid"));
               pref.setDataType(XSchema.INTEGER);
               ExpressionValue value = new ExpressionValue();
               value.setExpression("field['pid'] - 1");
               value.setType(ExpressionValue.JAVASCRIPT);
               Condition cond = new AssetCondition(XSchema.INTEGER);
               cond.setOperation(XCondition.GREATER_THAN);
               cond.addValue(value);
               list.append(new ConditionItem(pref, cond, 0));
            }

            m.setPreConditionList(list);
         }

         Viewsheet vs = new Viewsheet();
         Field wsField = Viewsheet.class.getDeclaredField("ws");
         wsField.setAccessible(true);
         wsField.set(vs, ws);
         TableVSAssembly tv = tableAssembly(vs, "TableV", top);

         if(tableValue != null) {
            ColumnRef vcol = new ColumnRef(new AttributeRef(null, "vs"));
            vcol.setDataType(XSchema.STRING);
            Condition c = new AssetCondition(XSchema.STRING);
            c.setOperation(XCondition.EQUAL_TO);
            c.addValue(tableValue);
            ConditionList list = new ConditionList();
            list.append(new ConditionItem(vcol, c, 0));
            tv.setPreConditionList(list);
         }

         vs.addAssembly(tv);

         if(mb != null) {
            vs.addAssembly(tableAssembly(vs, "TableVb", mb));
         }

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
         this.slider = slider;

         AssetEntry entry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug84130ws",
            null, OrganizationManager.getInstance().getCurrentOrgID());
         vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
         wbox = new AssetQuerySandbox(vbox.getWorksheet());
         Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
         wf.setAccessible(true);
         wf.set(vbox, wbox);

         for(Map.Entry<String, String> e : variables.entrySet()) {
            vbox.getVariableTable().put(e.getKey(), e.getValue());
            wbox.getVariableTable().put(e.getKey(), e.getValue());
         }

         refresh();
         return this;
      }

      private TableVSAssembly tableAssembly(Viewsheet vs, String name, MirrorTableAssembly source)
      {
         TableVSAssembly table = new TableVSAssembly(vs, name);
         table.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, source.getName()));
         table.setColumnSelection((ColumnSelection) source.getColumnSelection(true).clone());
         return table;
      }

      /** Select the range of the slider. */
      void select(Object[][] range) throws Exception {
         List<Object[]> ticks = ticks(refs);
         int lo = indexOf(ticks, range[0]);
         int hi = indexOf(ticks, range[1]);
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
         refresh();
      }

      void refresh() throws Exception {
         vbox.refreshRuntimeConditionList("T1", false, new HashSet<>());
      }

      List<Object> pids(String table) throws Exception {
         TableLens lens = (TableLens) vbox.getData(table);
         List<Object> pids = new ArrayList<>();
         lens.moreRows(Integer.MAX_VALUE);

         for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
            Object v = lens.getObject(r, 0);
            pids.add(v instanceof Number n ? n.intValue() : v);
         }

         Collections.sort((List) pids);
         return pids;
      }

      private final Map<String, ConditionList> conditions = new LinkedHashMap<>();
      private final Map<String, String> variables = new LinkedHashMap<>();
      private boolean stacked;
      private boolean expression;
      private boolean script;
      private String tableValue;
      private String second;
      private String[] refs;
      private ViewsheetSandbox vbox;
      private AssetQuerySandbox wbox;
      private TimeSliderVSAssembly slider;
   }

   private String oldSensitive;
   private String oldPreview;
}
