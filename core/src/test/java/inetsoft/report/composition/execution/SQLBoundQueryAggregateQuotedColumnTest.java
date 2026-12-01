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
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82574. A worksheet SQL query column whose name has the quote char (v Say "hi") is
 * written quoted with the quote char doubled ({@code T1."v Say ""hi"""}). The aggregate query
 * of a mirror of the table selects the column in a derived table under a generated alias
 * (ALIAS_n) and the outer aggregate must read that alias. SQLHelper.getValidAggregate did
 * not remap it, as XUtil.isQualifiedName and UniformSQL.isTableColumn do not read the doubled
 * quote, and the aggregate query failed on Derby (column T1.v Say "hi" is not in the FROM
 * list).
 * <p>
 * The aggregate formulas that are pushed to the database, over names with and without the
 * quote char, are run through JDBCHandler on Derby, with and without the table metadata.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  SQLBoundQueryAggregateQuotedColumnTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SQLBoundQueryAggregateQuotedColumnTest {
   private static final String DB = "memory:bug82574agg";
   private static final String[] NT_COLUMNS = { "EMPLOYEE_ID", "ORDER_ID" };

   @Configuration
   static class JdbcConfig {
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
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster,
                            eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = recording(derby());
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
   }

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table SA.orders");
         }
         catch(Exception ignore) {
            // first run
         }

         try { stmt.executeUpdate("create schema SA"); } catch(Exception ignore) { }
         stmt.executeUpdate("create table SA.orders (employee_id int, order_id int)");
         stmt.executeUpdate("insert into SA.orders values (1, 10), (1, 20), (2, 30)");
      }
   }

   // label, suffix of the group and value column names, and if the name has the quote char
   private static final String[][] NAMES = {
      { "plain", "", "false" },
      { "space", " s", "false" },
      { "quote only", "\"", "true" },
      { "apostrophe", "'s", "false" },
      { "comma", ",s", "false" },
      { "open paren", "(x", "false" },
      { "say hi", " Say \"hi\"", "true" },
      { "two quotes", "a\"b\"c", "true" },
      { "leading quote", "\"lead", "true" },
      { "trailing quote", "trail\"", "true" },
      { "dot and quote", "x.y\"z", "true" },
      { "doubled quote pair", "g\"\"z", "true" },
   };

   // formula and the expected (group, value) rows of the rows (1,10) (1,20) (2,30)
   private static final Object[][] FORMULAS = {
      { AggregateFormula.SUM, new long[][] { { 1, 30 }, { 2, 30 } } },
      { AggregateFormula.MIN, new long[][] { { 1, 10 }, { 2, 30 } } },
      { AggregateFormula.MAX, new long[][] { { 1, 20 }, { 2, 30 } } },
      { AggregateFormula.COUNT_ALL, new long[][] { { 1, 2 }, { 2, 1 } } },
      { AggregateFormula.COUNT_DISTINCT, new long[][] { { 1, 2 }, { 2, 1 } } },
   };

   static List<Arguments> cases() {
      List<Arguments> list = new ArrayList<>();

      for(boolean meta : new boolean[] { false, true }) {
         for(String[] n : NAMES) {
            for(Object[] f : FORMULAS) {
               list.add(Arguments.of(n[0], n[1], Boolean.parseBoolean(n[2]), f[0], f[1], meta));
            }
         }
      }

      return list;
   }

   private static String q(String n) {
      return "\"" + n.replace("\"", "\"\"") + "\"";
   }

   @ParameterizedTest(name = "{0} {3} meta={5}")
   @MethodSource("cases")
   void mirrorAggregateReadsTheDerivedTableAlias(String label, String suffix, boolean hasQuote,
                                                 AggregateFormula formula, long[][] expected,
                                                 boolean meta) throws Exception
   {
      String g = "g" + suffix;
      String v = "v" + suffix;
      String sql = "select RTRIM(CHAR(EMPLOYEE_ID)) as " + q(g) + ", ORDER_ID as " + q(v) +
         " from SA.ORDERS";
      Result r = runMirror(sql, g, v, formula, meta);

      assertNull(r.error, r.sql);
      assertNotNull(r.ordered, r.sql);

      if(hasQuote) {
         // the aggregate reads the alias of the derived table, not the quoted column name
         assertTrue(r.sql.matches("(?is).*\\b(sum|min|max|count)\\(.*\\bT1\\.ALIAS_\\d.*"), r.sql);
         assertFalse(r.sql.contains("T1." + q(v)), r.sql);
      }

      List<List<Object>> rows = new ArrayList<>(r.ordered);
      rows.sort(Comparator.comparingLong(row -> Long.parseLong(String.valueOf(row.get(0)).trim())));
      assertEquals(expected.length, rows.size(), r.sql);

      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i][0], Long.parseLong(String.valueOf(rows.get(i).get(0)).trim()),
                      r.sql);
         assertEquals(expected[i][1], ((Number) rows.get(i).get(1)).longValue(), r.sql);
      }
   }

   // the aggregate query of a mirror of the worksheet table, which is what a Viewsheet
   // crosstab queries: the sql table is the derived table of the aggregate query
   private static Result runMirror(String sql, String g, String v, AggregateFormula formula,
                                   boolean meta) throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = newTable(ws, sql, "orders", meta);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M1", base);
      ws.addAssembly(mirror);
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(mref(mirror, g)));
      info.addAggregate(new AggregateRef(mref(mirror, v), formula));
      mirror.setAggregateInfo(info);
      mirror.setAggregate(true);

      VariableTable vars = new VariableTable();
      AssetQuery query = AssetQuery.createAssetQuery(
         mirror, AssetQuerySandbox.RUNTIME_MODE, new AssetQuerySandbox(ws), false, 0L, true,
         false);
      query.merge(vars);
      executed.set(null);
      List<String> headers = new ArrayList<>();

      try {
         List<List<Object>> ordered = execute(((PreAssetQuery) query).getQuery(), vars, headers);
         return new Result(normalize(executed.get()), headers, ordered, null);
      }
      catch(Throwable ex) {
         return new Result(normalize(executed.get()), headers, null, ex.toString());
      }
   }

   private static ColumnRef mref(TableAssembly t, String name) {
      ColumnSelection cols = t.getColumnSelection(false);

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         String n = cols.getAttribute(i).getName();

         if(n.equals(name) || n.equals("T1." + name)) {
            return (ColumnRef) cols.getAttribute(i);
         }
      }

      throw new IllegalStateException(name + " not in " + cols);
   }

   // path B: a mirror of the worksheet table (what a Viewsheet crosstab queries) carries the

   private record Result(String sql, List<String> headers, List<List<Object>> ordered,
                         String error)
   {
      String msg(boolean meta) {
         return (meta ? "META: " : "NO-META: ") + sql + (error != null ? " error: " + error : "");
      }
   }

   private static Result run(String sql, String dbTable, boolean meta,
                             Consumer<SQLBoundTableAssembly> customize) throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = newTable(ws, sql, dbTable, meta);

      if(customize != null) {
         customize.accept(table);
      }

      VariableTable vars = new VariableTable();
      SQLBoundQuery query = new SQLBoundQuery(
         AssetQuerySandbox.RUNTIME_MODE, new AssetQuerySandbox(ws), table, false, false);
      query.merge(vars);
      executed.set(null);
      List<String> headers = new ArrayList<>();

      try {
         List<List<Object>> ordered = execute(query.getQuery(), vars, headers);
         return new Result(normalize(executed.get()), headers, ordered, null);
      }
      catch(Throwable ex) {
         return new Result(normalize(executed.get()), headers, null, ex.toString());
      }
   }

   private static String normalize(String sql) {
      return sql == null ? null : sql.trim().replaceAll("\\s+", " ");
   }

   // the worksheet column of a name, names are of the metadata case when it is resolved
   private static DataRef ref(SQLBoundTableAssembly table, String name) {
      ColumnSelection cols = table.getColumnSelection(false);
      DataRef ref = cols.getAttribute(name);

      for(int i = 0; ref == null && i < cols.getAttributeCount(); i++) {
         if(cols.getAttribute(i).getName().replace("\"", "").equalsIgnoreCase(name)) {
            ref = cols.getAttribute(i);
         }
      }

      assertNotNull(ref, name);
      return ref;
   }

   private static void sort(SQLBoundTableAssembly table, String name, int order) {
      SortRef sort = new SortRef(ref(table, name));
      sort.setOrder(order);
      SortInfo info = new SortInfo();
      info.addSort(sort);
      table.setSortInfo(info);
   }

   private static void condition(SQLBoundTableAssembly table, String name, int value) {
      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.GREATER_THAN);
      cond.setType(XSchema.INTEGER);
      cond.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref(table, name), cond, 0));
      table.setPreConditionList(list);
   }

   private static void aggregate(SQLBoundTableAssembly table, String group, String sum) {
      AggregateInfo info = new AggregateInfo();

      if(group != null) {
         info.addGroup(new GroupRef(ref(table, group)));
      }

      info.addAggregate(new AggregateRef(ref(table, sum), AggregateFormula.SUM));
      table.setAggregateInfo(info);
      table.setAggregate(true);
   }

   private static SQLBoundTableAssembly newTable(Worksheet ws, String sqlText, String dbTable,
                                                 boolean meta) throws Exception
   {
      return newTable(ws, sqlText, dbTable, meta, dataSource());
   }

   private static SQLBoundTableAssembly newTable(Worksheet ws, String sqlText,
                                                 JDBCDataSource ds) throws Exception
   {
      return newTable(ws, sqlText, null, false, ds);
   }

   private static SQLBoundTableAssembly newTable(Worksheet ws, String sqlText, String dbTable,
                                                 boolean meta, JDBCDataSource ds)
      throws Exception
   {
      UniformSQL usql = new UniformSQL();
      usql.setDataSource(ds);
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      // parse(String, int, long) is package private, PARSE_ALL is 0
      parse.invoke(usql, sqlText, 0, 4000L);
      assertEquals(UniformSQL.PARSE_SUCCESS, usql.getParseResult(), sqlText);
      assertFalse(usql.isLossy(), sqlText);
      usql.setSQLString(sqlText, false);

      if(meta) {
         // what JDBCUtil.fixUniformSQLInfo does with the table metadata from the database
         String[] names = NT_COLUMNS;
         String alias = usql.getTableAlias(0);

         for(String name : names) {
            usql.addField(new XField(name, name, alias, XSchema.INTEGER));
         }

         JDBCUtil.fixSelectionInfo(usql);
         JDBCUtil.fixWhereInfo(usql);
         usql.syncTable();
      }

      JDBCQuery query = new JDBCQuery();
      query.setName("bug82574agg");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);

      // the worksheet columns are named by the last segment of the select column, as
      // QueryManagerService.getColumnSelection names them
      ColumnSelection columns = new ColumnSelection();
      XSelection selection = usql.getSelection();

      for(int i = 0; i < selection.getColumnCount(); i++) {
         String path = selection.getColumn(i);
         String alias = selection.getAlias(i);
         String name = alias != null ? alias : path.substring(path.lastIndexOf('.') + 1);
         ColumnRef column = new ColumnRef(new AttributeRef(null, name));
         column.setDataType(i == 0 ? XSchema.STRING : XSchema.INTEGER);
         columns.addAttribute(column);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection(columns, true);
      ws.addAssembly(table);
      return table;
   }

   // the merged query run as AssetQuery runs it, through XSessionManager and JDBCHandler
   private static List<List<Object>> execute(JDBCQuery query, VariableTable vars,
                                              List<String> headers) throws Exception
   {
      XDataService dataService = mock(XDataService.class);
      when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
         .thenAnswer(inv -> {
            JDBCHandler handler = new JDBCHandler();
            XQuery xquery = inv.getArgument(1);
            handler.connect(xquery.getDataSource(), inv.getArgument(2));
            return handler.execute(xquery, inv.getArgument(2), inv.getArgument(3),
                                   inv.getArgument(5));
         });
      XSessionManager session = new XSessionManager(
         dataService, ConfigurationContext.getContext().getSpringBean(XSessionService.class),
         null);
      session.setCacheData(false);

      try {
         TableLens lens = session.getXNodeTableLens(query, vars, null, null, null, -1);
         assertNotNull(lens, "query failed: " + executed.get());
         lens.moreRows(Integer.MAX_VALUE);
         List<List<Object>> rows = new ArrayList<>();

         for(int c = 0; c < lens.getColCount(); c++) {
            headers.add(String.valueOf(lens.getObject(0, c)));
         }

         for(int r = lens.getHeaderRowCount(); r < lens.getRowCount(); r++) {
            List<Object> row = new ArrayList<>();

            for(int c = 0; c < lens.getColCount(); c++) {
               Object val = lens.getObject(r, c);
               row.add(val == null ? null : val);
            }

            rows.add(row);
         }

         return rows;
      }
      finally {
         session.tearDown();
      }
   }

   // JDBCHandler generates the sql on a clone of the query, record the sql that runs
   private static DataSource recording(DataSource ds) {
      return proxy(DataSource.class, ds);
   }

   @SuppressWarnings("unchecked")
   private static <T> T proxy(Class<T> type, T target) {
      return (T) Proxy.newProxyInstance(
         SQLBoundQueryAggregateQuotedColumnTest.class.getClassLoader(), new Class<?>[] { type },
         (p, method, args) -> {
            String name = method.getName();

            if(args != null && args.length > 0 && args[0] instanceof String &&
               (name.startsWith("prepare") || name.startsWith("execute")) &&
               ((String) args[0]).trim().toLowerCase().startsWith("select"))
            {
               executed.set((String) args[0]);
            }

            Object result;

            try {
               result = method.invoke(target, args);
            }
            catch(InvocationTargetException e) {
               throw e.getCause();
            }

            if(result instanceof Connection && type != Connection.class) {
               return proxy(Connection.class, (Connection) result);
            }

            if(result instanceof Statement && !(result instanceof PreparedStatement)) {
               return proxy(Statement.class, (Statement) result);
            }

            return result;
         });
   }

   private static final ThreadLocal<String> executed = new ThreadLocal<>();

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82574agg");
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
}
