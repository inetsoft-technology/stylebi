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
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Plugins;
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
import java.lang.reflect.Method;
import java.sql.*;
import java.util.*;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83180: Oracle stores '' as NULL, so "vs = ''" bound with '' is unknown for every row.
 * #82547 pushes the "= ''" of a blank pair ("vs is null or vs = ''", negated
 * "vs is not null and not (vs = '')") as a never-true node on Oracle, but only in the base
 * ConditionListHandler. The worksheet and viewsheet query pushes its conditions through
 * PreAssetQuery's PreConditionListHandler, which built its own nodes and bound the ''. So
 * excluding a named group with a blank member, the Others of a blank, or a user's
 * "is not null and not = ''" kept no non-null row on Oracle. The conditions here run through
 * the real AssetQuerySandbox -> PreAssetQuery -> PreConditionListHandler -> JDBCHandler on
 * embedded Derby whose data source is typed Oracle, with the table stored as Oracle stores it
 * (the blank row is NULL). The rewritten SQL compares nothing with '', so its rows on Derby are
 * its rows on Oracle; the assertions that matter for Oracle are that no '' is bound.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionOracleBlankPairTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionOracleBlankPairTest {
   private static final String DB = "memory:bug83180";
   /** The SQL text of each query sent to the database, before VarSQL. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());
   /** The values bound to the last query sent to the database. */
   private static final List<Object> BOUND = Collections.synchronizedList(new ArrayList<>());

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
         XDataService dataService = mock(XDataService.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);

               if(query instanceof JDBCQuery jquery) {
                  String sql = jquery.getSQLAsString();
                  SENT.add(sql);
                  BOUND.clear();
                  Matcher m = Pattern.compile("\\$\\(([^)]+)\\)").matcher(sql);

                  while(m.find()) {
                     Object val = vars.get(m.group(1));

                     if(val instanceof Object[] arr) {
                        BOUND.addAll(Arrays.asList(arr));
                     }
                     else {
                        BOUND.add(val);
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

   /** The never-true node #82547 pushes for the "= ''" of a pair on Oracle. */
   private static final String NO_ROW = "vseq.vs IS NULL and vseq.vs is not null";

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table vseq");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         // stored as Oracle stores it: the blank row 6 is NULL
         stmt.executeUpdate("create table vseq (id int, vs varchar(20))");
         stmt.executeUpdate("insert into vseq values (1, 'abc'), (2, 'abc'), (3, 'ABC'), " +
                            "(4, 'a%c'), (5, 'abd'), (6, NULL), (7, NULL), (8, NULL), " +
                            "(9, 'xyz')");
      }
   }

   @BeforeEach
   void setUp() {
      clearCaches();
   }

   @AfterEach
   void tearDown() {
      clearCaches();
   }

   @AfterAll
   static void dropDatabase() {
      try {
         DriverManager.getConnection("jdbc:derby:" + DB + ";drop=true").close();
      }
      catch(SQLException ignore) {
         // Derby reports a successful drop as SQLState 08006
      }
   }

   /**
    * Exclude the named group G = [abc, ''] of a chart on vs: the list ChartVSAQuery merges
    * into the pre-runtime conditions (group names replaced, then negated). On Oracle it must
    * bind no '', so G's rows go and the others stay (it kept only the NULL rows, #83180).
    */
   @Test
   void excludeNamedGroupWithBlankMember() throws Exception {
      ConditionList conds = excludeG();

      Result oracle = run(JDBCDataSource.JDBC_ORACLE, conds, true);
      assertTrue(oracle.sql.contains(NO_ROW), oracle.sql);
      assertFalse(oracle.bound.contains(""), oracle.bound + " " + oracle.sql);
      assertEquals(List.of(3, 4, 5, 9), oracle.ids, oracle.sql);

      // another database: the '' is compared as before
      Result other = run(0, excludeG(), true);
      assertFalse(other.sql.contains(NO_ROW), other.sql);
      assertTrue(other.bound.contains(""), other.bound + " " + other.sql);
      assertEquals(List.of(3, 4, 5, 9), other.ids, other.sql);
   }

   /** #82547's negated pair (crosstab Others / show details of "not blank"). */
   @Test
   void negatedBlankPair() throws Exception {
      Result oracle = run(JDBCDataSource.JDBC_ORACLE, blank(true), true);
      assertEquals("vseq.vs is not null and not (" + NO_ROW + ")", where(oracle.sql));
      assertFalse(oracle.bound.contains(""), oracle.bound.toString());
      assertEquals(List.of(1, 2, 3, 4, 5, 9), oracle.ids);

      Result other = run(0, blank(true), true);
      assertTrue(other.bound.contains(""), other.bound + " " + other.sql);
      assertEquals(List.of(1, 2, 3, 4, 5, 9), other.ids);
   }

   /** The positive pair (a blank cell): the NULL rows, as before. */
   @Test
   void positiveBlankPair() throws Exception {
      Result oracle = run(JDBCDataSource.JDBC_ORACLE, blank(false), true);
      assertTrue(oracle.sql.contains(NO_ROW), oracle.sql);
      assertFalse(oracle.bound.contains(""), oracle.bound.toString());
      assertEquals(List.of(6, 7, 8), oracle.ids);

      Result other = run(0, blank(false), true);
      assertTrue(other.bound.contains(""), other.bound + " " + other.sql);
      assertEquals(List.of(6, 7, 8), other.ids);
   }

   /**
    * A worksheet condition a user wrote, "vs is not null and not (vs = '')", on a SQL-bound
    * Oracle table: the non-null rows, as in memory (it kept no row).
    */
   @Test
   void userWrittenNotBlankCondition() throws Exception {
      Result oracle = run(JDBCDataSource.JDBC_ORACLE, null, false);
      assertEquals("vseq.vs is not null and not (" + NO_ROW + ")", where(oracle.sql));
      assertFalse(oracle.bound.contains(""), oracle.bound.toString());
      assertEquals(List.of(1, 2, 3, 4, 5, 9), oracle.ids);

      Result other = run(0, null, false);
      assertTrue(other.bound.contains(""), other.bound + " " + other.sql);
      assertEquals(List.of(1, 2, 3, 4, 5, 9), other.ids);
   }

   /** The exclude-G list of a chart on vs with the named groups G = [abc, ''], H = [ABC]. */
   private static ConditionList excludeG() {
      AttributeRef aref = new AttributeRef(null, "vs");
      aref.setDataType(XSchema.STRING);
      ColumnRef col = new ColumnRef(aref);
      col.setDataType(XSchema.STRING);
      VSChartDimensionRef dim = new VSChartDimensionRef(col);

      SNamedGroupInfo info = new SNamedGroupInfo();
      AttributeRef gref = new AttributeRef(null, "vs");
      gref.setDataType(XSchema.STRING);
      info.setDataRef(gref);
      info.setGroupValue("G", Arrays.asList("abc", ""));
      info.setGroupValue("H", Arrays.asList("ABC"));
      dim.setNamedGroupInfo(info);

      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.getVSChartInfo().setRTXFields(new ChartRef[] { dim });

      VSSelection selection = new VSSelection();
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("vs", "G"));
      selection.addPoint(point);
      chart.setExcludeSelection(selection);

      // as ChartVSAQuery.setSharedCondition builds it
      ConditionList conds = chart.getZoomConditionList(
         null, c -> c == null ? null : VSAQuery.replaceGroupValues(c, chart));
      assertNotNull(conds);
      return conds;
   }

   /** The blank pair a generator builds (VSUtil.createBlankCondition). */
   private static ConditionList blank(boolean negated) {
      AttributeRef ref = new AttributeRef(null, "vs");
      ref.setDataType(XSchema.STRING);
      Condition cond = new Condition(XSchema.STRING);
      cond.setConvertingType(false);
      cond.setOperation(XCondition.NULL);
      cond.setNegated(negated);
      ConditionList list = VSUtil.createBlankCondition(new ColumnRef(ref), cond);
      assertEquals(3, list.getSize(), list.toString());
      return list;
   }

   private static final class Result {
      String sql;
      List<Object> bound;
      List<Integer> ids;
   }

   /**
    * Runs the conditions on the SQL-bound table vseq.
    * @param dbType the data source's database type, 0 for the default.
    * @param conds the pre-runtime conditions (as a viewsheet sets them), or null for the
    *              user condition "vs is not null and not (vs = '')" as the table's own
    *              pre-condition.
    */
   private static Result run(int dbType, ConditionList conds, boolean runtime) throws Exception {
      clearCaches();
      SENT.clear();
      BOUND.clear();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws, dbType);

      if(runtime) {
         table.setPreRuntimeConditionList(conds);
      }
      else {
         DataRef vs = table.getColumnSelection(false).getAttribute("vs");
         AssetCondition notNull = new AssetCondition(XSchema.STRING);
         notNull.setOperation(XCondition.NULL);
         notNull.setNegated(true);
         AssetCondition notBlank = new AssetCondition(XSchema.STRING);
         notBlank.setOperation(XCondition.EQUAL_TO);
         notBlank.setNegated(true);
         notBlank.addValue("");

         ConditionList list = new ConditionList();
         list.append(new ConditionItem(vs, notNull, 0));
         list.append(new JunctionOperator(JunctionOperator.AND, 0));
         list.append(new ConditionItem(vs, notBlank, 0));
         table.setPreConditionList(list);
      }

      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      TableLens lens = box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 2, "query failed, placeholder lens returned");

      Result result = new Result();
      result.ids = new ArrayList<>();

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         result.ids.add(((Number) lens.getObject(r, 0)).intValue());
      }

      Collections.sort(result.ids);
      result.sql = SENT.isEmpty() ? "-" : SENT.get(SENT.size() - 1);
      result.sql = result.sql.replaceAll("\\s+", " ").replaceAll("\\$\\([^)]+\\)", "?");
      result.bound = new ArrayList<>(BOUND);
      assertTrue(result.sql.contains(" where "), "the condition must be merged into the SQL: " +
                 result.sql);
      return result;
   }

   /** The where clause, without the outer parentheses. */
   private static String where(String sql) {
      String where = sql.substring(sql.indexOf(" where ") + 7).trim();

      while(where.startsWith("(") && where.endsWith(")")) {
         where = where.substring(1, where.length() - 1).trim();
      }

      return where;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, int dbType) throws Exception {
      String text = "select vseq.id, vseq.vs from vseq";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83180");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);

      if(dbType != 0) {
         ds.setDatabaseType(dbType);
      }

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
      AttributeRef idRef = new AttributeRef("id");
      idRef.setSqlType(Types.INTEGER);
      ColumnRef id = new ColumnRef(idRef);
      id.setDataType(XSchema.INTEGER);
      columns.addAttribute(id);

      AttributeRef vsRef = new AttributeRef("vs");
      vsRef.setSqlType(Types.VARCHAR);
      ColumnRef vs = new ColumnRef(vsRef);
      vs.setDataType(XSchema.STRING);
      columns.addAttribute(vs);

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   // a cold cache for every query, the cache key does not hold the data source's type
   private static void clearCaches() {
      AssetDataCache.getCache().clearCache();
      XSessionManager.clear();
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
