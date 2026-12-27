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
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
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
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82491 (round 3): a like, starting with or contains condition on a numeric column
 * whose value is a JavaScript expression returning a pattern that is not a number (e.g.
 * {@code '2%'}) matches no row (negated: every non-null row), as in memory and for a raw or
 * variable value. The expression was evaluated only when the LIKE literal was written, after
 * the always-false check had looked at the unevaluated expression, so the database got a real
 * {@code col LIKE '2%'} (a text match on MySQL, an error on Derby).
 *
 * <p>The real merge chain runs on embedded Derby: AssetQuerySandbox -> mergeWhere /
 * mergeHaving -> PreConditionListHandler -> JDBCHandler -> VarSQL. The script is never
 * evaluated by the test, it is left to the query, with the script pool on and off.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionScriptPatternValueTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionScriptPatternValueTest {
   private static final String DB = "memory:bug82491r3";
   /** The SQL text of each query sent to the database, before VarSQL. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());
   /** The keys of the rows whose numeric columns are not null. */
   private static final List<Object> NON_NULL = List.of(1, 2, 3, 4);
   private static final String[] NUMERIC = { "ival", "lval", "dval" };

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

      // runs the query's SQL on the Derby table with the real JDBCHandler
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XRepository dataService = mock(XRepository.class);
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

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table nums");
         }
         catch(Exception ignore) {
         }

         stmt.executeUpdate("create table nums (k int, ival int, lval bigint, dval double)");
         stmt.executeUpdate("insert into nums values (1, 0, 0, 0)");
         stmt.executeUpdate("insert into nums values (2, 2, 2, 2.0)");
         stmt.executeUpdate("insert into nums values (3, 25, 25, 125)");
         stmt.executeUpdate("insert into nums values (4, 21, 21, 12.5)");
         stmt.executeUpdate("insert into nums values (5, null, null, null)");
      }
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
      SreeEnv.remove(PoolConfig.ENABLED);
   }

   static Stream<Arguments> patterns() {
      List<Arguments> args = new ArrayList<>();

      for(boolean pool : new boolean[] { true, false }) {
         for(String column : NUMERIC) {
            args.add(Arguments.of(pool, column, XCondition.LIKE, "'2%'"));
            args.add(Arguments.of(pool, column, XCondition.LIKE, "'_1'"));
            args.add(Arguments.of(pool, column, XCondition.STARTING_WITH, "'2x'"));
            args.add(Arguments.of(pool, column, XCondition.CONTAINS, "'x'"));
         }
      }

      return args.stream();
   }

   /**
    * The reported case: a script pattern that is not a number matches no row, and the database
    * gets "col <> col", not a LIKE.
    */
   @ParameterizedTest(name = "pool={0} {1} op={2} {3}")
   @MethodSource("patterns")
   void scriptPatternMatchesNoRow(boolean pool, String column, int op, String script)
      throws Exception
   {
      SreeEnv.setProperty(PoolConfig.ENABLED, pool + "");
      assertEquals(List.of(), keys(pre(column, op, false, js(script))), String.valueOf(SENT));
      assertNoLike(column);
   }

   /** Negated, the same pattern matches every row whose value is not null. */
   @ParameterizedTest(name = "pool={0} {1} op={2} {3}")
   @MethodSource("patterns")
   void negatedScriptPatternMatchesEveryNonNullRow(boolean pool, String column, int op,
                                                   String script)
      throws Exception
   {
      SreeEnv.setProperty(PoolConfig.ENABLED, pool + "");
      assertEquals(NON_NULL, keys(pre(column, op, true, js(script))), String.valueOf(SENT));
      assertNoLike(column);
   }

   /** The raw value, the channel rounds 1 and 2 fixed, gives the same rows (control). */
   @Test
   void rawPatternMatchesNoRow() throws Exception {
      assertEquals(List.of(), keys(pre("ival", XCondition.LIKE, false, "2%")));
      assertNoLike("ival");
   }

   /**
    * A script that returns a number (or a number string) is not a pattern of the bug: it keeps
    * the old LIKE (Derby has no LIKE on numbers, so only the SQL text is checked).
    */
   @ParameterizedTest
   @ValueSource(strings = { "'2'", "2" })
   void numericScriptValueKeepsLike(String script) throws Exception {
      pre("ival", XCondition.LIKE, false, js(script));
      assertTrue(lastSQL().contains("LIKE"), lastSQL());
      assertFalse(lastSQL().contains("nums.ival <> nums.ival"), lastSQL());
   }

   /** A script value on a string column keeps its LIKE. */
   @Test
   void stringColumnKeepsLike() throws Exception {
      // the CHAR cast keeps Derby from rejecting LIKE on the number, it is a string column here
      assertEquals(List.of(2, 3, 4), keys(pre("sval", XCondition.LIKE, false, js("'2%'"))),
                   String.valueOf(SENT));
      assertTrue(lastSQL().contains("LIKE"), lastSQL());
   }

   /** Equal to, one of and between with script values are unchanged. */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void otherOperationsUnchanged(boolean pool) throws Exception {
      SreeEnv.setProperty(PoolConfig.ENABLED, pool + "");
      assertEquals(List.of(2), keys(pre("ival", XCondition.EQUAL_TO, false, js("2"))));
      assertEquals(List.of(2), keys(pre("ival", XCondition.EQUAL_TO, false, js("'2'"))));
      // a fraction is not narrowed to 2, in sql or in memory (Bug #84665)
      assertEquals(List.of(), keys(pre("ival", XCondition.EQUAL_TO, false, js("2.5"))));
      assertEquals(List.of(2, 4), keys(pre("ival", XCondition.ONE_OF, false, js("[2, 21]"))));
      assertEquals(List.of(2, 4), keys(pre("ival", XCondition.BETWEEN, false, js("2"),
                                           js("21"))), String.valueOf(SENT));
      assertFalse(lastSQL().contains("<>"), lastSQL());
   }

   /**
    * The script runs once per condition: a script that returns a pattern the first time and a
    * number afterwards gets "col <> col" and the pattern is never bound as a LIKE value.
    */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void scriptEvaluatedOnce(boolean pool) throws Exception {
      SreeEnv.setProperty(PoolConfig.ENABLED, pool + "");
      String script = "var n = parameter.n82491 == null ? 1 : parameter.n82491 + 1; " +
         "parameter.n82491 = n; n == 1 ? '2%' : '2'";
      AssetQuerySandbox box = box(sqlTable(new Worksheet(), false), "ival", XCondition.LIKE,
                                  false, js(script));
      TableLens lens = box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertEquals(List.of(), keys(lens), String.valueOf(SENT));
      assertNoLike("ival");
      assertEquals(1, ((Number) box.getVariableTable().get("n82491")).intValue());
   }

   /** The worksheet's own condition keeps its expression, so the next run evaluates it again. */
   @Test
   void sharedConditionKeepsExpression() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws, false);
      ExpressionValue eval = js("'2%'");
      AssetQuerySandbox box = box(table, "ival", XCondition.LIKE, false, eval);
      box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      ConditionList list = table.getPreConditionList().getConditionList();
      Condition cond = (Condition) list.getConditionItem(0).getXCondition();
      assertInstanceOf(ExpressionValue.class, cond.getValue(0));
   }

   /**
    * A script error fails the query (bug #78271): the condition is not replaced by the
    * always-true "col = col", which would silently return the unfiltered rows.
    */
   @Test
   void scriptErrorFailsTheQuery() {
      ScriptException ex = assertThrows(ScriptException.class, () ->
         pre("ival", XCondition.LIKE, false, js("throw new Error('bad')")));
      assertTrue(ex.getMessage().contains("bad"), ex.getMessage());
   }

   /**
    * HAVING: grouped by k, the aggregate and the post-condition are pushed to the database
    * (the SQL has GROUP BY and HAVING), and a script pattern on sum(ival) is "col <> col", not
    * a LIKE. Derby's dialect can't group by a column of a SQL table (no expression group by),
    * so the data source has the MySQL dialect and only the SQL text sent is checked.
    */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void havingScriptPatternIsNotLike(boolean negated) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws, false, "mysql");
      ColumnSelection columns = table.getColumnSelection(false);
      AggregateInfo info = table.getAggregateInfo();
      info.addGroup(new GroupRef(columns.getAttribute("k")));
      AggregateRef agg = new AggregateRef(columns.getAttribute("ival"), AggregateFormula.SUM);
      info.addAggregate(agg);
      table.setAggregate(true);
      table.setPostConditionList(conditions(agg, XCondition.LIKE, negated, js("'2%'")));

      try {
         new AssetQuerySandbox(ws).getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      }
      catch(Exception ignore) {
         // the MySQL text may not run on Derby, the sent text is what is checked
      }

      String sql = lastSQL();
      String upper = sql.toUpperCase();
      assertTrue(upper.contains("GROUP BY") && upper.contains("HAVING"), sql);
      assertTrue(upper.contains("<>"), sql);
      assertFalse(upper.contains("LIKE"), sql);
   }

   private static ExpressionValue js(String script) {
      ExpressionValue eval = new ExpressionValue();
      eval.setType(ExpressionValue.JAVASCRIPT);
      eval.setExpression(script);
      return eval;
   }

   private static void assertNoLike(String column) {
      String sql = lastSQL();
      assertTrue(sql.contains("nums." + column + " <> nums." + column), sql);
      assertFalse(sql.toUpperCase().contains("LIKE"), sql);
   }

   /** Run T1 with the pre-condition {@code column [not] op values}. */
   private TableLens pre(String column, int op, boolean negated, Object... values)
      throws Exception
   {
      AssetQuerySandbox box = box(sqlTable(new Worksheet(), false), column, op, negated, values);
      return box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
   }

   private AssetQuerySandbox box(SQLBoundTableAssembly table, String column, int op,
                                 boolean negated, Object... values)
   {
      AssetCondition cond = condition(type(column), op, negated, values);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(table.getColumnSelection(false).getAttribute(column), cond, 0));
      table.setPreConditionList(list);
      return new AssetQuerySandbox(table.getWorksheet());
   }

   private static ConditionList conditions(DataRef ref, int op, boolean negated,
                                           Object... values)
   {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, condition(XSchema.INTEGER, op, negated, values), 0));
      return list;
   }

   private static AssetCondition condition(String type, int op, boolean negated,
                                           Object... values)
   {
      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setType(type);
      cond.setNegated(negated);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static String type(String column) {
      switch(column) {
      case "lval":
         return XSchema.LONG;
      case "dval":
         return XSchema.DOUBLE;
      case "sval":
         return XSchema.STRING;
      default:
         return XSchema.INTEGER;
      }
   }

   /** The sorted keys (first column) of the lens. */
   private static List<Object> keys(TableLens lens) {
      assertTrue(lens != null && lens.getColCount() >= 2, "the query failed: " + SENT);
      List<Object> vals = new ArrayList<>();
      lens.moreRows(0);

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         Object v = lens.getObject(r, 0);
         vals.add(v instanceof Number n ? n.intValue() : v);
      }

      vals.sort(Comparator.comparing(Object::toString));
      return vals;
   }

   private static String lastSQL() {
      assertFalse(SENT.isEmpty(), "no query sent");
      return SENT.get(SENT.size() - 1);
   }

   /**
    * T1: {@code select k, ival, lval, dval, sval from nums} on the Derby table, sval being
    * ival as text. {@code mergeable} lets its aggregate be pushed to the database.
    */
   private static SQLBoundTableAssembly sqlTable(Worksheet ws, boolean mergeable)
      throws Exception
   {
      return sqlTable(ws, mergeable, null);
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, boolean mergeable, String product)
      throws Exception
   {
      String text = "select nums.k, nums.ival, nums.lval, nums.dval, " +
         "trim(cast(nums.ival as char(10))) as sval from nums";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82491r3");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);

      if(product != null) {
         ds.setName("bug82491r3_" + product);
         ds.setRuntimeProductName(product);
      }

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

      for(String column : new String[] { "k", "ival", "lval", "dval", "sval" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType("k".equals(column) ? XSchema.INTEGER : type(column));
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);

      if(mergeable) {
         table.setSQLMergeable(true);
      }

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
