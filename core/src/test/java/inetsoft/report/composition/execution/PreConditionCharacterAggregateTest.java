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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.event.AssetEventUtil;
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
import java.security.Principal;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82976: MAX and MIN of a character column (VARCHAR, CHAR) are text in the database. A
 * condition on such an aggregate output whose column the user typed as Double, set as a HAVING,
 * on a mirror of the grouped table (at any depth) or by a viewsheet selection on that mirror,
 * bound the Double, which PostgreSQL rejects ("text = double precision", "character = double
 * precision") and Derby never matches. The value must be bound as the text it is, as for the
 * column itself, while COUNT of the same column stays a number.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionCharacterAggregateTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionCharacterAggregateTest {
   private static final String DB = "memory:bug82976agg";
   private static final String LIST = "List1";
   /** The condition values bound into the SQL ($(dataselcond*) entries of the variables). */
   private static final List<Object> BOUND = Collections.synchronizedList(new ArrayList<>());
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
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(dataSourceRegistry(), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      // records the bound condition values, then runs the SQL on Derby with the real JDBCHandler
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

               if(vars != null) {
                  for(Enumeration<String> keys = vars.keys(); keys.hasMoreElements(); ) {
                     String key = keys.nextElement();

                     if(key.startsWith("dataselcond")) {
                        BOUND.add(vars.get(key));
                     }
                  }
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
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table zips");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         stmt.executeUpdate("create table zips (state varchar(4), zip varchar(10), zipc char(5))");
         // MAX by state: NJ 98839, NY 9999 (text order); MIN: NJ 10001, NY 07001
         stmt.executeUpdate("insert into zips values ('NJ', '98839', '98839'), " +
                            "('NJ', '10001', '10001'), ('NY', '07001', '07001'), " +
                            "('NY', '9999', '9999')");
      }
   }

   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getContextPrincipal();
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
      ThreadContext.setContextPrincipal(oldPrincipal);
   }

   @Test
   void maxOfVarcharInHavingBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MAX, "zip", Where.HAVING,
                                         XCondition.EQUAL_TO, 98839.0));
      assertBound("98839");
   }

   @Test
   void minOfVarcharOnMirrorBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MIN, "zip", Where.MIRROR,
                                         XCondition.EQUAL_TO, 10001.0));
      assertBound("10001");
   }

   @Test
   void maxOfVarcharOneOfOnMirrorBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MAX, "zip", Where.MIRROR,
                                         XCondition.ONE_OF, 98839.0));
      assertBound("98839");
   }

   @Test
   void maxOfVarcharOnMirrorOfMirrorBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MAX, "zip", Where.MIRROR_OF_MIRROR,
                                         XCondition.EQUAL_TO, 98839.0));
      assertBound("98839");
   }

   @Test
   void maxOfCharInHavingBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MAX, "zipc", Where.HAVING,
                                         XCondition.EQUAL_TO, 98839.0));
      assertBound("98839");
   }

   @Test
   void minOfCharOnMirrorOfMirrorBindsText() throws Exception {
      assertEquals(List.of("NJ"), states(AggregateFormula.MIN, "zipc", Where.MIRROR_OF_MIRROR,
                                         XCondition.EQUAL_TO, 10001.0));
      assertBound("10001");
   }

   // control: COUNT of the character column is a number, a text value fails on PostgreSQL
   @Test
   void countOfVarcharInHavingStaysNumeric() throws Exception {
      assertEquals(List.of("NJ", "NY"), states(AggregateFormula.COUNT_ALL, "zip", Where.HAVING,
                                               XCondition.EQUAL_TO, 2.0));
      assertEquals(1, BOUND.size(), BOUND + " " + SENT);
      assertInstanceOf(Number.class, BOUND.get(0), BOUND + " " + SENT);
   }

   @Test
   void countOfVarcharOnMirrorStaysNumeric() throws Exception {
      assertEquals(List.of("NJ", "NY"), states(AggregateFormula.COUNT_ALL, "zip", Where.MIRROR,
                                               XCondition.EQUAL_TO, 2.0));
      assertEquals(1, BOUND.size(), BOUND + " " + SENT);
      assertInstanceOf(Number.class, BOUND.get(0), BOUND + " " + SENT);
   }

   /** The selection list on the aggregate output sends a Double (its ref is typed double). */
   @Test
   void selectionOnMaxOfVarcharSelectsItsRow() throws Exception {
      assertEquals(List.of("NJ"), select(AggregateFormula.MAX, "zip", "98839"));
   }

   @Test
   void selectionOnMinOfCharSelectsItsRow() throws Exception {
      assertEquals(List.of("NJ"), select(AggregateFormula.MIN, "zipc", "10001"));
   }

   /**
    * A range is not bound as text: text order is wrong for a number ('9999' > '50000'). On a
    * mirror the aggregate output keeps comparing in double space with the Double, as before the
    * fix (Derby then refuses the cast of a VARCHAR, as it did).
    */
   @Test
   void rangeOnMirrorOfMaxOfVarcharKeepsDoubleCompare() throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly target = rangeCondition(ws, Where.MIRROR);
      new AssetQuerySandbox(ws).getTableLens(target.getName(), AbstractSheet.SHEET_RUNTIME_MODE)
         .moreRows(Integer.MAX_VALUE);
      assertEquals(List.of(50000.0), new ArrayList<>(BOUND), "sql " + SENT);
      assertTrue(lastSql().contains("CAST(MX.zip AS DOUBLE) >"), lastSql());
   }

   /** In a HAVING a range is compared as before the fix, the Double uncast. */
   @Test
   void rangeInHavingOfMaxOfVarcharStaysAsBefore() throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly target = rangeCondition(ws, Where.HAVING);
      new AssetQuerySandbox(ws).getTableLens(target.getName(), AbstractSheet.SHEET_RUNTIME_MODE)
         .moreRows(Integer.MAX_VALUE);
      assertEquals(List.of(50000.0), new ArrayList<>(BOUND), "sql " + SENT);
      assertTrue(lastSql().contains("having MAX(T1.zip) >"), lastSql());
      assertFalse(lastSql().contains("CAST("), lastSql());
   }

   private static String lastSql() {
      return SENT.isEmpty() ? "-" : SENT.get(SENT.size() - 1).replaceAll("\\s+", " ");
   }

   private TableAssembly rangeCondition(Worksheet ws, Where where) throws Exception {
      MirrorTableAssembly mx = grouped(ws, AggregateFormula.MAX, "zip");
      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.GREATER_THAN);
      cond.setType(XSchema.DOUBLE);
      cond.addValue(50000.0);
      ConditionList list = new ConditionList();
      TableAssembly target = mx;

      if(where == Where.HAVING) {
         list.append(new ConditionItem(mx.getAggregateInfo().getAggregates()[0], cond, 0));
         mx.setPostConditionList(list);
      }
      else {
         target = mirror(ws, "MX2", mx);
         list.append(new ConditionItem(find(target.getColumnSelection(false), "zip"), cond, 0));
         target.setPreConditionList(list);
      }

      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
      return target;
   }

   private enum Where { HAVING, MIRROR, MIRROR_OF_MIRROR }

   private static void assertBound(String value) {
      assertEquals(List.of(value), new ArrayList<>(BOUND), "sql " + SENT);
   }

   private List<String> states(AggregateFormula formula, String column, Where where, int op,
                               Object value)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      MirrorTableAssembly mx = grouped(ws, formula, column);
      TableAssembly target = mx;
      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setType(XSchema.DOUBLE);
      cond.addValue(value);
      ConditionList list = new ConditionList();

      if(where == Where.HAVING) {
         list.append(new ConditionItem(mx.getAggregateInfo().getAggregates()[0], cond, 0));
         mx.setPostConditionList(list);
      }
      else {
         target = mirror(ws, "MX2", mx);

         if(where == Where.MIRROR_OF_MIRROR) {
            target = mirror(ws, "MX3", target);
         }

         list.append(new ConditionItem(find(target.getColumnSelection(false), column), cond, 0));
         target.setPreConditionList(list);
      }

      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
      TableLens lens = new AssetQuerySandbox(ws).getTableLens(
         target.getName(), AbstractSheet.SHEET_RUNTIME_MODE);
      return states(lens);
   }

   /** Select an item in a list on MX.column and return the states of a table on MX. */
   private List<String> select(AggregateFormula formula, String column, String item)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      grouped(ws, formula, column);
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TableVSAssembly tv = new TableVSAssembly(vs, "TableV");
      tv.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "MX"));
      ColumnSelection cols = new ColumnSelection();
      cols.addAttribute(new ColumnRef(new AttributeRef(null, "state")));
      cols.addAttribute(new ColumnRef(new AttributeRef(null, column)));
      tv.setColumnSelection(cols);
      vs.addAssembly(tv);
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, LIST);
      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
      ref.setDataType(XSchema.DOUBLE);
      list.setDataRef(ref);
      list.setTableName("MX");
      vs.addAssembly(list);
      SelectionList state = new SelectionList();
      SelectionValue sval = new SelectionValue(item, item);
      sval.setLevel(0);
      sval.setState(SelectionValue.STATE_SELECTED);
      state.addSelectionValue(sval);
      list.setStateSelectionList(state);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "test/Bug82976", null,
                                        OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      AssetQuerySandbox wbox = new AssetQuerySandbox(vbox.getWorksheet());
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
      vbox.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, false, null);
      vbox.refreshRuntimeConditionList("MX", false, new HashSet<>());
      return states((TableLens) vbox.getData("TableV"));
   }

   private static List<String> states(TableLens lens) {
      assertNotNull(lens, "sql " + SENT);
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 2, "query failed, placeholder lens returned; sql " + SENT);
      List<String> states = new ArrayList<>();

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         states.add(String.valueOf(lens.getObject(r, 0)).trim());
      }

      Collections.sort(states);
      return states;
   }

   /** MX: a mirror of the table grouped by state with formula(column), the reporter's shape. */
   private static MirrorTableAssembly grouped(Worksheet ws, AggregateFormula formula,
                                              String column)
      throws Exception
   {
      MirrorTableAssembly mx = mirror(ws, "MX", sqlTable(ws));
      ColumnSelection cols = mx.getColumnSelection(false);
      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addGroup(new GroupRef(find(cols, "state")));
      ainfo.addAggregate(new AggregateRef(find(cols, column), formula));
      mx.setAggregateInfo(ainfo);
      mx.setAggregate(true);
      return mx;
   }

   private static MirrorTableAssembly mirror(Worksheet ws, String name, TableAssembly source)
      throws Exception
   {
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, name, source);
      ws.addAssembly(mirror);
      mirror.update();
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      AssetEventUtil.initColumnSelection(box, mirror);
      box.dispose();
      return mirror;
   }

   private static DataRef find(ColumnSelection cols, String name) {
      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef col = (ColumnRef) cols.getAttribute(i);

         if(name.equals(col.getAttribute()) || name.equals(col.getAlias())) {
            return col;
         }
      }

      throw new IllegalStateException(name + " not in " + cols);
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select zips.state, zips.zip, zips.zipc from zips";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82976agg");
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
      table.setSQLMergeable(true);

      ColumnSelection columns = new ColumnSelection();
      // the zip columns are text in the database, typed Double by the user
      column(columns, "state", Types.VARCHAR, XSchema.STRING);
      column(columns, "zip", Types.VARCHAR, XSchema.DOUBLE);
      column(columns, "zipc", Types.CHAR, XSchema.DOUBLE);
      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static void column(ColumnSelection columns, String name, int sqlType, String type) {
      AttributeRef attr = new AttributeRef(name);
      attr.setSqlType(sqlType);
      ColumnRef ref = new ColumnRef(attr);
      ref.setDataType(type);
      columns.addAttribute(ref);
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
