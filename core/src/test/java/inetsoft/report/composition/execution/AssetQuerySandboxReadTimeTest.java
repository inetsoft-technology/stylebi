/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.util.*;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;

/**
 * The read time reported for data that the sandbox serves from its table cache (Bug #85268).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssetQuerySandboxReadTimeTest {
   @BeforeAll
   static void createTable() throws Exception {
      update("create table readtime_sales (g int, id int)");
   }

   @AfterAll
   static void dropTable() throws Exception {
      update("drop table readtime_sales");
   }

   @BeforeEach
   void setUp() throws Exception {
      update("delete from readtime_sales");
      update("insert into readtime_sales values (1, 10), (2, 20), (3, 30)");
      XRepository service = (XRepository) ReflectionTestUtils.getField(sessionManager, "service");
      doAnswer(inv -> {
         XQuery query = inv.getArgument(1);
         VariableTable vars = inv.getArgument(2);
         JDBCHandler handler = new JDBCHandler();
         handler.connect(query.getDataSource(), vars);
         return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
      }).when(service).execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any());

      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
      clearShared();
   }

   @AfterEach
   void tearDown() {
      if(box != null) {
         box.dispose();
      }

      CoreTool.clearUserMessage();
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void plainAndAggregatedFormsKeepTheirOwnTimes() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly t1 = table(ws, "T1");
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(column("g")));
      info.addAggregate(new AggregateRef(column("id"), AggregateFormula.SUM));
      t1.setAggregateInfo(info);
      t1.setAggregate(false);
      box = new AssetQuerySandbox(ws);

      Read plain = read("T1");
      sourceChanges();
      t1.setAggregate(true);
      Read aggregated = read("T1");
      assertTrue(aggregated.time() > plain.time(), "premise: read later");
      t1.setAggregate(false);
      Read again = read("T1");

      assertSame(plain.lens(), again.lens(), "premise: from the cache");
      assertEquals(plain.time(), again.time());
   }

   @Test
   void aRenamedTableKeepsItsTime() throws Exception {
      Worksheet ws = new Worksheet();
      table(ws, "T1");
      box = new AssetQuerySandbox(ws);

      Read first = read("T1");
      assertTrue(first.time() > 0, "premise: a time");
      assertTrue(ws.renameAssembly("T1", "T9", true));
      Read renamed = read("T9");

      assertSame(first.lens(), renamed.lens(), "premise: from the cache");
      assertEquals(first.time(), renamed.time());
   }

   @Test
   void aTableRenamedToARemovedNameKeepsItsTime() throws Exception {
      Worksheet ws = new Worksheet();
      table(ws, "T1");
      table(ws, "T2");
      box = new AssetQuerySandbox(ws);

      Read t1 = read("T1");
      sourceChanges();
      Read t2 = read("T2");
      assertTrue(t2.time() > t1.time(), "premise: read later");
      ws.removeAssembly("T2");
      assertTrue(ws.renameAssembly("T1", "T2", true));
      Read renamed = read("T2");

      assertSame(t1.lens(), renamed.lens(), "premise: from the cache");
      assertEquals(t1.time(), renamed.time());
   }

   @Test
   void anEmbeddedTableFromTheCacheKeepsTheTimeOfWhatItsScriptRead() throws Exception {
      Worksheet ws = new Worksheet();
      table(ws, "T1");
      embedded(ws, "E", "T1['id'][0]");
      box = new AssetQuerySandbox(ws);

      Read source = read("T1");
      Thread.sleep(20);
      Read built = read("E");
      assertEquals(source.time(), built.time(), "premise: the script read T1");
      Read cached = read("E");

      assertSame(built.lens(), cached.lens(), "premise: from the cache");
      assertEquals(source.time(), cached.time());
   }

   @Test
   void typedDataFromTheCacheStillHasNoTime() throws Exception {
      Worksheet ws = new Worksheet();
      embedded(ws, "E", "1");
      box = new AssetQuerySandbox(ws);

      Read built = read("E");
      Read cached = read("E");

      assertSame(built.lens(), cached.lens(), "premise: from the cache");
      assertEquals(DataReadTime.NONE, built.time());
      assertEquals(DataReadTime.NONE, cached.time());
   }

   // the time as a viewsheet collects it
   private Read read(String name) throws Exception {
      DataReadTime reads = DataReadTime.begin();
      TableLens lens;

      try {
         lens = box.getTableLens(name, AssetQuerySandbox.RUNTIME_MODE);
         lens.moreRows(Integer.MAX_VALUE);
      }
      finally {
         reads.endApart();
      }

      return new Read(reads.get(), lens);
   }

   // later reads run the query again, as after the shared caches expired
   private void sourceChanges() throws Exception {
      Thread.sleep(20);
      update("insert into readtime_sales values (4, 40)");
      clearShared();
   }

   private void clearShared() {
      AssetDataCache.getCache().clearCache();
      sessionManager.clearCache();
   }

   // a typed table with a script column
   private static void embedded(Worksheet ws, String name, String script) {
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, name);
      table.setEmbeddedData(new XEmbeddedTable(
         new DefaultTableLens(new Object[][] { { "k" }, { "x" } })));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("k")));
      ExpressionRef expression = new ExpressionRef(null, "v");
      expression.setExpression(script);
      ColumnRef value = new ColumnRef(expression);
      value.setSQL(false);
      columns.addAttribute(value);
      table.setColumnSelection(columns, false);
      ws.addAssembly(table);
   }

   private static SQLBoundTableAssembly table(Worksheet ws, String name) {
      String text = "select readtime_sales.g, readtime_sales.id from readtime_sales";
      UniformSQL sql = new UniformSQL();
      ReflectionTestUtils.invokeMethod(sql, "parse", text, 0, 4000L);
      sql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("readtime");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      sql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName(name);
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(sql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, name);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(column("g"));
      columns.addAttribute(column("id"));
      table.setColumnSelection(columns, false);
      table.setColumnSelection(columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static ColumnRef column(String name) {
      ColumnRef ref = new ColumnRef(new AttributeRef(name));
      ref.setDataType(XSchema.INTEGER);
      return ref;
   }

   private static void update(String sql) throws Exception {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");

      try(Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
         stmt.executeUpdate(sql);
      }
   }

   @Autowired
   private XSessionManager sessionManager;
   private AssetQuerySandbox box;
   private Principal oldPrincipal;

   private record Read(long time, TableLens lens) {}

   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
}
