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

import inetsoft.mv.*;
import inetsoft.mv.data.*;
import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.fs.internal.CacheBlockFile;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.*;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.*;
import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.util.*;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.lang.reflect.*;
import java.security.Principal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A viewsheet on a real sandbox over Derby tables, for the table reads of a KPI card. Amounts are
 * powers of two, so that a sum names its rows, and every SQL text the product sends is recorded.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  KpiCardFixture.Config0.class },
                      initializers = ConfigurationContextInitializer.class)
abstract class KpiCardFixture {
   static final String DB = "memory:kpicard";
   static final MVManager MGR = mock(MVManager.class);
   static final MVStorage STORAGE = mock(MVStorage.class);
   static final List<String> SQL = Collections.synchronizedList(new ArrayList<>());
   /** Runs before a statement or a read of the materialized view does. */
   static volatile Runnable onStatement;
   /** Fails each read of the materialized view. */
   static volatile RuntimeException viewFailure;

   @Configuration
   static class Config0 {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> c = CredentialService.class.getDeclaredConstructor();
         c.setAccessible(true);
         return c.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager b, Cluster cluster, ApplicationEventPublisher p) {
         return new Plugins(b.getStorage("plugins", true), cluster, p);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         DataSource ds = logged(derby());
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory f) {
         return new Drivers(plugins, f);
      }

      @Bean
      public inetsoft.uql.util.Config config(Plugins plugins) {
         return new inetsoft.uql.util.Config(plugins);
      }

      @Bean
      public XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache(DataSourceRegistry registry) {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(registry, provider);
      }

      @Bean
      public MVManager mvManager() {
         return MGR;
      }

      @Bean
      public MVStorage mvStorage() {
         return STORAGE;
      }

      @Bean
      public XSessionManager xSessionManager(XSessionService sessions, DataSourceRegistry registry)
         throws Exception
      {
         XRepository service = mock(XRepository.class);
         when(service.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);
               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         XSessionManager manager = new XSessionManager(service, sessions, registry);
         manager.setCacheData(false);
         return manager;
      }
   }

   static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   /** Records each SQL text the product sends. */
   static DataSource logged(DataSource ds) {
      return proxy(DataSource.class, ds);
   }

   private static void record(String sql) {
      SQL.add(sql);
      Runnable hook = onStatement;

      if(hook != null) {
         hook.run();
      }
   }

   @SuppressWarnings("unchecked")
   static <T> T proxy(Class<T> type, Object target) {
      return (T) java.lang.reflect.Proxy.newProxyInstance(
         KpiCardFixture.class.getClassLoader(), new Class[] { type }, (p, m, args) -> {
            Object result;

            if(m.getName().startsWith("execute") && args != null && args.length > 0 &&
               args[0] instanceof String s)
            {
               record(s.replaceAll("\\s+", " "));
            }

            try {
               result = m.invoke(target, args);
            }
            catch(InvocationTargetException ex) {
               throw ex.getCause();
            }

            if(m.getName().equals("prepareStatement") && result != null) {
               String text = String.valueOf(args[0]).replaceAll("\\s+", " ");
               return java.lang.reflect.Proxy.newProxyInstance(
                  KpiCardFixture.class.getClassLoader(),
                  new Class[] { PreparedStatement.class }, (p2, m2, args2) -> {
                     if(m2.getName().equals("execute") || m2.getName().equals("executeQuery")) {
                        record(text);
                     }

                     try {
                        return m2.invoke(result, args2);
                     }
                     catch(InvocationTargetException ex) {
                        throw ex.getCause();
                     }
                  });
            }

            if(result instanceof Connection) {
               return proxy(Connection.class, result);
            }

            return m.getName().equals("createStatement") ? proxy(Statement.class, result) : result;
         });
   }

   static final Object[][] ORDERS = {
      { "2023-06-15 10:00:00", "East", "C1", 1 },        // A
      { "2024-01-10 10:00:00", "East", "C1", 2 },        // B
      { "2024-02-15 10:00:00", "West", "C2", 4 },        // C
      { "2024-03-20 10:00:00", "East", "C1", 8 },        // D
      { "2024-04-10 10:00:00", "East", "C2", 16 },       // E
      { "2024-04-20 10:00:00", "West", "C2", 32 },       // F
      { "2024-05-01 00:00:00", "East", "C1", 64 },       // G
      { "2024-05-10 00:00:00", "West", "C2", 128 },      // H
      { "2024-05-15 10:00:00", "North", "C3", 256 },     // I
      { "2024-05-20 23:30:00", "East", "C2", 512 },      // J
      { "2024-05-25 10:00:00", "North", "C3", 1024 },    // K
      { "2024-05-31 23:30:00", "West", "C1", 2048 },     // L
      { "2024-06-05 10:00:00", "East", "C1", 4096 },     // M
      { "2024-06-12 10:00:00", "East", "C1", null },     // S
      { "2024-06-15 10:00:00", "West", "C2", 8192 },     // N
      { "2024-06-20 23:30:00", "East", "C2", 16384 },    // O
      { "2024-06-25 10:00:00", "East", "C2", 32768 },    // P
      { "2024-06-30 23:30:00", "West", "C1", 65536 },    // Q
      { null, "East", "C1", 131072 },                    // R
      { "2023-11-20 10:00:00", "West", "C2", 262144 },   // T
   };
   /** Rows that a condition has to hide, each in a period of its own. */
   static final Object[][] SOUTH = {
      { "2024-07-15 10:00:00", "South", "C9", 524288 },  // U
      { "2024-05-12 10:00:00", "South", "C9", 1048576 }, // V
      { "2024-06-12 10:00:00", "South", "C9", 2097152 }, // W
      { "2024-02-12 10:00:00", "South", "C9", 4194304 }, // X
   };
   static final Object[][] VISITS = {
      { "2024-06-02 10:00:00", "East", "C1", 1 },
      { "2024-05-02 10:00:00", "West", "C2", 2 },
   };
   static final String[] COLS = { "Odate", "Region", "Customer", "Amount" };
   static final String[] TYPES = { XSchema.TIME_INSTANT, XSchema.STRING, XSchema.STRING,
                                   XSchema.INTEGER };
   static final String MAY = "odate >= '2024-05-01 00:00:00' and odate < '2024-06-01 00:00:00'";
   static final String JUNE = "odate >= '2024-06-01 00:00:00' and odate < '2024-07-01 00:00:00'";

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         createTable(s, "orders", ORDERS);
         createTable(s, "secured", ORDERS);
         insert(s, "secured", SOUTH);
         createTable(s, "visits", VISITS);
      }
   }

   static void createTable(String name, Object[][] rows) throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         createTable(s, name, rows);
      }
   }

   static void createTable(Statement s, String name, Object[][] rows) throws Exception {
      try {
         s.executeUpdate("drop table " + name);
      }
      catch(SQLException ignore) {
         // not there yet
      }

      s.executeUpdate("create table " + name + " (odate timestamp, region varchar(10), " +
                         "customer varchar(10), amount int)");
      insert(s, name, rows);
   }

   private static void insert(Statement s, String name, Object[][] rows) throws Exception {
      for(Object[] row : rows) {
         s.executeUpdate("insert into " + name + " values (" +
                            (row[0] == null ? "null" : "'" + row[0] + "'") + ",'" + row[1] + "','" +
                            row[2] + "'," + row[3] + ")");
      }
   }

   /** The control: a plain statement on the database. */
   static Double plain(String select, String table, String where) throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement();
          ResultSet r = s.executeQuery("select " + select + " from " + table + " where " + where))
      {
         r.next();
         double v = r.getDouble(1);
         return r.wasNull() ? null : v;
      }
   }

   static Integer plain(String where) throws Exception {
      return num(plain("sum(amount)", "orders", where));
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
      oldProcessor = VpmProcessor.getInstance();
   }

   @AfterEach
   void tearDown() {
      onStatement = null;
      viewFailure = null;
      ReflectionTestUtils.setField(VpmProcessor.class, "processor", oldProcessor);

      if(box != null) {
         box.dispose();
      }

      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   Worksheet ws;
   Viewsheet vs;
   ViewsheetSandbox box;
   int reads;
   private Principal oldPrincipal;
   private VpmProcessor oldProcessor;

   void sheet() throws Exception {
      sheet("orders");
   }

   void sheet(String table) throws Exception {
      ws = new Worksheet();
      sql(ws, table);
      vs = new Viewsheet(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        "kpiws", null));
      Method m = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      m.setAccessible(true);
      m.invoke(vs, ws);
   }

   void open() throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         "test/kpicard", null, OrganizationManager.getInstance().getCurrentOrgID());
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, ThreadContext.getPrincipal(),
                                 false, entry);
      reset();
   }

   void reset() throws Exception {
      box.lockWrite();

      try {
         box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      }
      finally {
         box.unlockWrite();
      }
   }

   static SQLBoundTableAssembly sql(Worksheet ws, String t) throws Exception {
      String text = "select " + t + ".odate as \"Odate\", " + t + ".region as \"Region\", " + t +
         ".customer as \"Customer\", " + t + ".amount as \"Amount\" from " + t;
      UniformSQL sql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(sql, text, 0, 4000L);
      sql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("kpicard");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      sql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName(t);
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(sql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, t);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < COLS.length; i++) {
         columns.addAttribute(col(COLS[i]));
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   static ColumnRef col(String name) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      int i = Arrays.asList(COLS).indexOf(name);
      ref.setDataType(i < 0 ? XSchema.STRING : TYPES[i]);
      return ref;
   }

   static ColumnRef level(String name, int option) {
      ColumnRef ref = new ColumnRef(new DateRangeRef(name, new AttributeRef(null, "Odate"), option));
      ref.setDataType(DateRangeRef.getDataType(option));
      return ref;
   }

   /** A date level as a column of the worksheet table, which a list or tree is bound to by name. */
   void levels(String table, int... options) {
      TableAssembly t = (TableAssembly) ws.getAssembly(table);
      ColumnSelection cols = t.getColumnSelection(false);

      for(int option : options) {
         cols.addAttribute(level(DateRangeRef.getName("Odate", option), option));
      }

      t.setColumnSelection(cols, false);
      t.resetColumnSelection();
   }

   static ColumnRef levelCol(int option) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, DateRangeRef.getName("Odate", option)));
      ref.setDataType(DateRangeRef.getDataType(option));
      return ref;
   }

   TextVSAssembly text(String name, String table) {
      return text(name, table, "Amount", "Sum");
   }

   TextVSAssembly text(String name, String table, String column, String formula) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.setScalarBindingInfo(binding(table, column, formula));
      vs.addAssembly(text);
      return text;
   }

   /** A card with a date field that compares months. */
   static KpiCard months() {
      KpiCard card = new KpiCard();
      card.setDateField("Odate");
      card.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      return card;
   }

   static KpiCard withTrend(KpiCard card) {
      card.setTrend(KpiCard.Trend.LINE);
      return card;
   }

   TextVSAssembly card(String name, String table, KpiCard settings) {
      return turn(text(name, table), settings);
   }

   static TextVSAssembly turn(TextVSAssembly text, KpiCard settings) {
      TextVSAssemblyInfo info = info(text);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setKpiCard(settings);
      info.setRichTitle(KpiCardLayouts.build(settings));
      return text;
   }

   static TextVSAssemblyInfo info(TextVSAssembly text) {
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }

   static KpiCardData data(TextVSAssembly card) {
      return info(card).getCardData();
   }

   /** Reads the data of a card again, and counts its statements in {@link #reads}. */
   KpiCardData read(TextVSAssembly card) throws Exception {
      AssetDataCache.getCache().clearCache();
      box.resetDataMap(card.getName());
      int from = SQL.size();
      box.executeOutput(card.getAssemblyEntry());
      reads = SQL.size() - from;
      return data(card);
   }

   static void assertValues(Object value, Object previous, KpiCardData data) {
      assertEquals(value + " " + previous, num(data.value()) + " " + num(data.previous()),
                   data.toString());
   }

   static List<Integer> points(KpiCardData data) {
      return data.trend().stream().map(KpiCardFixture::num).toList();
   }

   /** The rows up to the end of a day, and those without a date. */
   static Object[][] until(String day) {
      return Arrays.stream(ORDERS)
         .filter(row -> row[0] == null || row[0].toString().substring(0, 10).compareTo(day) <= 0)
         .toArray(Object[][]::new);
   }

   static ScalarBindingInfo binding(String table, String column, String formula) {
      ScalarBindingInfo b = new ScalarBindingInfo();
      b.setTableName(table);
      b.setColumnValue(column);
      b.setColumn(col(column));
      b.setAggregateValue(formula);
      b.changeColumnType(formula, XSchema.INTEGER);
      return b;
   }

   CalendarVSAssembly calendar(String name, String table, ColumnRef ref, String... dates) {
      CalendarVSAssembly c = new CalendarVSAssembly(vs, name);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) c.getVSAssemblyInfo();
      info.setTableName(table);
      info.setDataRef(ref);
      c.setDates(dates);
      vs.addAssembly(c);
      return c;
   }

   SelectionListVSAssembly list(String name, ColumnRef ref, String... tables) {
      SelectionListVSAssembly l = new SelectionListVSAssembly(vs, name);
      l.setTableName(tables[0]);
      l.setTableNames(List.of(tables));
      l.setDataRef(ref);
      vs.addAssembly(l);
      return l;
   }

   SelectionTreeVSAssembly tree(String name, String table, DataRef... refs) {
      SelectionTreeVSAssembly t = new SelectionTreeVSAssembly(vs, name);
      t.setTableName(table);
      t.setDataRefs(refs);
      vs.addAssembly(t);
      return t;
   }

   TimeSliderVSAssembly slider(String name, String table, int type, DataRef... refs) {
      TimeSliderVSAssembly s = new TimeSliderVSAssembly(vs, name);

      if(refs.length == 1) {
         SingleTimeInfo info = new SingleTimeInfo();
         info.setDataRef(refs[0]);
         info.setRangeTypeValue(type);
         s.setTimeInfo(info);
      }
      else {
         CompositeTimeInfo info = new CompositeTimeInfo();
         info.setDataRefs(refs);
         s.setTimeInfo(info);
      }

      s.setTableName(table);
      vs.addAssembly(s);
      return s;
   }

   static boolean mark(SelectionList list, Predicate<String> pick) {
      boolean any = false;

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         SelectionValue v = list.getSelectionValue(i);
         boolean sel = pick.test(v.getValue());

         if(v instanceof CompositeSelectionValue c && c.getSelectionList() != null) {
            sel |= mark(c.getSelectionList(), pick);
         }

         v.setSelected(sel);

         if(sel) {
            v.setExcluded(false);
         }

         any |= sel;
      }

      return any;
   }

   void click(SelectionVSAssembly s, Predicate<String> pick) throws Exception {
      box.lockWrite();

      try {
         int hint;

         if(s instanceof SelectionTreeVSAssembly t) {
            CompositeSelectionValue c = (CompositeSelectionValue) t.getCompositeSelectionValue().clone();
            assertTrue(mark(c.getSelectionList(), pick), "nothing picked in " + values(c.getSelectionList()));
            c.getSelectionList().setSelectionValues(
               SelectionVSUtil.shrinkSelectionValues(t, c.getSelectionList().getSelectionValues()));
            hint = t.setStateCompositeSelectionValue(c);
         }
         else if(s instanceof TimeSliderVSAssembly t) {
            SelectionList l = (SelectionList) t.getSelectionList().clone();
            assertTrue(mark(l, pick), "nothing picked in " + values(l));
            SelectionList picked = new SelectionList();

            for(SelectionValue v : l.getSelectionValues()) {
               if(v.isSelected()) {
                  picked.addSelectionValue(v);
               }
            }

            t.setLengthValue(picked.getSelectionValueCount() - (t.isUpperInclusive() ? 1 : 0));
            hint = t.setStateSelectionList(picked);
         }
         else {
            SelectionListVSAssembly t = (SelectionListVSAssembly) s;
            SelectionList l = (SelectionList) t.getSelectionList().clone();
            assertTrue(mark(l, pick), "nothing picked in " + values(l));
            l.setSelectionValues(SelectionVSUtil.shrinkSelectionValues(t, l.getSelectionValues()));
            hint = t.setStateSelectionList(l);
         }

         box.processChange(s.getAbsoluteName(), hint, new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   static String values(SelectionList l) {
      StringBuilder b = new StringBuilder();

      for(int i = 0; l != null && i < l.getSelectionValueCount(); i++) {
         SelectionValue v = l.getSelectionValue(i);
         b.append(v.getValue()).append('/').append(v.getState()).append(' ');
      }

      return b.toString();
   }

   void pickDates(CalendarVSAssembly c, String... dates) throws Exception {
      box.lockWrite();

      try {
         box.processChange(c.getAbsoluteName(), c.setDates(dates), new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   static ConditionList between(ColumnRef ref, String from, String to) {
      ConditionList list = new ConditionList();
      Condition a = new Condition(XSchema.TIME_INSTANT);
      a.setOperation(XCondition.GREATER_THAN);
      a.setEqual(true);
      a.addValue(Timestamp.valueOf(from + " 00:00:00"));
      list.append(new ConditionItem(ref, a, 0));

      if(to != null) {
         Condition b = new Condition(XSchema.TIME_INSTANT);
         b.setOperation(XCondition.LESS_THAN);
         b.addValue(Timestamp.valueOf(to + " 00:00:00"));
         list.append(new JunctionOperator(JunctionOperator.AND, 0));
         list.append(new ConditionItem(ref, b, 0));
      }

      return list;
   }

   static ConditionList is(ColumnRef ref, Object... values) {
      Condition c = new Condition(ref.getDataType());
      c.setOperation(XCondition.ONE_OF);

      for(Object v : values) {
         c.addValue(v);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, c, 0));
      return list;
   }

   static Integer num(Object v) {
      return v == null ? null : ((Number) v).intValue();
   }

   /**
    * Adds conditions to every query, and takes hidden columns out of what it selects, where the
    * enterprise edition does.
    */
   static final class Security extends VpmProcessor {
      /**
       * @param conditions one or more like "region = 'East'", joined with or.
       */
      Security(String... conditions) {
         this(List.of(), conditions);
      }

      Security(List<String> hidden, String... conditions) {
         this.hidden = hidden;
         this.conditions = conditions;
      }

      @Override
      public XQuery applyConditions(XQuery query, VariableTable vars, boolean checkVariable,
                                    Principal user)
      {
         JDBCQuery copy = (JDBCQuery) query.clone();
         UniformSQL sql = (UniformSQL) copy.getSQLDefinition();

         if(conditions.length > 0 && copy.getProperty("vpmCondition") == null) {
            XSet or = new XSet(XSet.OR);

            for(String condition : conditions) {
               String[] parts = condition.split(" ", 3);
               or.addChild(new XBinaryCondition(
                  new XExpression(sql.getSelectTable(0).getAlias() + "." + parts[0],
                                  XExpression.EXPRESSION),
                  new XExpression(parts[2], XExpression.EXPRESSION), parts[1]));
            }

            sql.combineWhereByAnd(conditions.length == 1 ? (XFilterNode) or.getChild(0) : or);
            sql.clearSQLString();
            copy.setProperty("vpmCondition", "true");
         }

         return copy;
      }

      @Override
      public XQuery applyHiddenColumns(XQuery query, VariableTable vars, Principal user) {
         if(hidden.isEmpty()) {
            return query;
         }

         JDBCQuery copy = (JDBCQuery) query.clone();
         UniformSQL sql = (UniformSQL) copy.getSQLDefinition();
         XSelection selection = sql.getSelection();
         List<String> columns = new ArrayList<>();

         for(int i = 0; i < selection.getColumnCount(); i++) {
            columns.add(selection.getColumn(i));
         }

         // a condition on the column stays
         for(String column : columns) {
            if(hidden.stream().anyMatch(name -> column.matches("(?i).*\\b" + name + "\\b.*"))) {
               selection.removeColumn(column);
            }
         }

         sql.clearSQLString();
         copy.setProperty("vpmHiddenColumns", hidden.toString());
         return copy;
      }

      private final List<String> hidden;
      private final String[] conditions;
   }

   static void hideColumn(String column) {
      ReflectionTestUtils.setField(VpmProcessor.class, "processor", new Security(List.of(column)));
   }

   static void secure(String... conditions) {
      ReflectionTestUtils.setField(VpmProcessor.class, "processor", new Security(conditions));
   }

   void calc(String table, String name, boolean detail, String type, String expression) {
      CalculateRef ref = new CalculateRef(detail);
      ExpressionRef e = new ExpressionRef(null, name);
      e.setExpression(expression);
      e.setDataType(type);
      ref.setDataRef(e);
      ref.setName(name);
      ref.setDataType(type);
      ref.setSQL(false);
      vs.addCalcField(table, ref);
   }

   /** The state of the shared worksheet: tables, conditions, columns. */
   Map<String, String> tables(boolean identity) {
      Map<String, String> map = new TreeMap<>();

      for(Assembly a : box.getWorksheet().getAssemblies()) {
         TableAssembly t = (TableAssembly) a;
         map.put(t.getName(), (identity ? System.identityHashCode(t) + " " : "") + "pre=" +
            t.getPreRuntimeConditionList() + " post=" + t.getPostRuntimeConditionList() +
            " author=" + t.getPreConditionList() + t.getPostConditionList() + " cols=" +
            t.getColumnSelection(false) + t.getColumnSelection(true) + " agg=" +
            t.getAggregateInfo().getAggregateCount() + "/" + t.getAggregateInfo().getGroupCount() +
            " max=" + t.getMaxRows() + " bound=" + t.getProperty("vs.selection.bound"));
      }

      return map;
   }

   // ------------------------------------------------------------------ materialized view

   private MVDef def;
   private MV mv;
   private final List<SubMV> subs = new ArrayList<>();
   private final List<BlockFile> files = new ArrayList<>();
   final AtomicInteger hits = new AtomicInteger();
   private MVFactory oldFactory;
   private AtomicReference<MVFactory> factoryRef;
   boolean dropDate;

   void materialize() throws Exception {
      materialize("orders");
   }

   @SuppressWarnings("unchecked")
   void materialize(String bound) throws Exception {
      inetsoft.uql.util.Identity user = new DefaultIdentity(
         new IdentityID("u1", Organization.getDefaultOrganizationID()),
         inetsoft.uql.util.Identity.USER);
      MVDef[] defs = new VSMVAnalyzer(vs.getRuntimeEntry() == null ? "1^128^__NULL__^test/kpicard" :
         vs.getRuntimeEntry().toIdentifier(), vs, user, box, false, null).analyze();

      for(MVDef d : defs) {
         if(!d.isAssociationMV() && d.getBoundTable().equals(bound) && def == null) {
            def = d;
         }
      }

      assertNotNull(def, "no mv");

      for(int i = def.getColumns().size() - 1; dropDate && i >= 0; i--) {
         if(def.getColumns().get(i).getName().contains("Odate")) {
            def.removeColumn(i);
         }
      }

      Worksheet w = def.getWorksheet();
      AssetQuerySandbox abox = new AssetQuerySandbox(w);
      abox.setBaseUser(ThreadContext.getPrincipal());
      AssetQuery query = AssetQuery.createAssetQuery(
         (TableAssembly) w.getAssembly(def.getMVTable()), AssetQuerySandbox.RUNTIME_MODE, abox,
         false, -1L, true, false);
      TableLens data = query.getTableLens(new VariableTable());
      data.moreRows(TableLens.EOT);
      MVBuilder builder = new MVBuilder(data, def, MVCreatorUtil.isAggregated(def), null);
      Iterator<SubMV> it = builder.getSubMVs();

      while(it.hasNext()) {
         BlockFile file = new CacheBlockFile("kpicard-" + UUID.randomUUID() + ".dat");
         files.add(file);
         it.next().write(file);
         subs.add(SubMV.get(file));
      }

      mv = builder.getMV();
      doAnswer(inv -> new RuntimeMV(vs.getRuntimeEntry(), vs, inv.getArgument(2), bound,
                                    def.getName(), false, 0L, null))
         .when(MGR).findRuntimeMV(any(), any(), any(), eq(bound), any(), any(), anyBoolean());
      doReturn(def).when(MGR).get(def.getName());
      doReturn(def).when(MGR).get(eq(def.getName()), any());
      doReturn(mv).when(STORAGE).get(anyString(), any());
      doReturn(mv).when(STORAGE).get(anyString());
      Field f = MVTool.class.getDeclaredField("LOCAL_MV_FACTORY");
      f.setAccessible(true);
      factoryRef = (AtomicReference<MVFactory>) f.get(null);
      oldFactory = factoryRef.get();
      MVFactory fake = mock(MVFactory.class);
      when(fake.newExecutor(any(), any(), any(), any())).thenAnswer(
         inv -> new Exec(inv.getArgument(0), inv.getArgument(2), inv.getArgument(3)));
      factoryRef.set(fake);
   }

   @AfterEach
   void dropMV() {
      if(factoryRef != null) {
         factoryRef.set(oldFactory);
      }

      for(BlockFile file : files) {
         SubMV.removeMap(file);
         file.delete();
      }

      org.mockito.Mockito.reset(MGR, STORAGE);
   }

   /** For another view in the same test. */
   void clearMV() {
      def = null;
      mv = null;
      subs.clear();
      files.clear();
      factoryRef = null;
   }

   private class Exec implements MVExecutor {
      Exec(TableAssembly table, VariableTable vars, XPrincipal user) {
         this.table = table;
         this.vars = vars;
         this.user = user;
      }

      @Override
      public XTable getData() throws Exception {
         hits.incrementAndGet();
         Runnable hook = onStatement;

         if(hook != null) {
            hook.run();
         }

         if(viewFailure != null) {
            throw viewFailure;
         }

         MVQueryBuilder builder = new MVQueryBuilder(table, mv, vars, user, null);
         MVQuery query = builder.getQuery();
         SubMVQuery sub = builder.getSubQuery();

         for(int i = 0; i < subs.size(); i++) {
            SubMVQuery q = (SubMVQuery) sub.clone();
            q.setBlockIndex(i);
            query.add("b" + i, q.execute(subs.get(i)));
         }

         query.complete(true);
         XTable data = query.getData();
         data.moreRows(XTable.EOT);
         return data;
      }

      @Override
      public void cancel() {
      }

      final TableAssembly table;
      final VariableTable vars;
      final XPrincipal user;
   }
}
