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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.util.*;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;

/**
 * How often a refresh runs the query of a table whose rich title reads the table's own data: as
 * often as with the same plain title. Runs the real query on Derby, in the order the server
 * refreshes a table: reset, view, then the rows with the cached data dropped.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class TableRichTitleQueryTest {
   @BeforeAll
   static void createTable() throws Exception {
      update("create table title_sales (g int, id int)");

      for(int i = 1; i <= 20; i++) {
         insert(i % 3);
      }
   }

   @AfterAll
   static void dropTable() throws Exception {
      update("drop table title_sales");
   }

   @BeforeEach
   void setUp() throws Exception {
      XRepository service = (XRepository) ReflectionTestUtils.getField(sessionManager, "service");
      doAnswer(inv -> {
         executions.incrementAndGet();

         if(failing) {
            throw new MessageException("Query timeout");
         }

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
   }

   @AfterEach
   void tearDown() {
      dispose();
      WorksheetService.ASSET_EXCEPTIONS.remove();
      CoreTool.clearUserMessage();
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aRefreshRunsTheQueryAsOftenAsWithThePlainTitle(RichTitleTable kind) throws Exception {
      // counting the rows it draws, or no title value at all
      for(String script : new String[] { null, "var n = data.length;", "titleVisible = true;",
                                         "title = 'x';" })
      {
         for(String title : new String[] { "=table.length", "Sales" }) {
            int[] plain = refreshes(kind, title, script, false);
            assertArrayEquals(new int[] { 1, 1 }, plain, "premise: " + script + title);
            assertArrayEquals(plain, refreshes(kind, title, script, true), script + title);
         }
      }
   }

   // the queries of two refreshes, each after a new row
   private int[] refreshes(RichTitleTable kind, String title, String script, boolean rich)
      throws Exception
   {
      open(kind, title, script, rich);
      refresh();
      int[] counts = new int[2];

      for(int i = 0; i < counts.length; i++) {
         insert(100 + added.get());
         Thread.sleep(2);
         box.setTouchTimestamp(System.currentTimeMillis());
         executions.set(0);

         TableLens lens = refresh();

         counts[i] = executions.get();
         assertEquals(script != null && script.startsWith("title =") ? "x" :
                         title.startsWith("=") ? String.valueOf(rows(lens)) : title,
                      info().getTitle(), "the title and the rows are of the same query");
      }

      dispose();
      return counts;
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aFailingQueryIsReportedByTheTitleAndByTheRows(RichTitleTable kind) throws Exception {
      int[] plain = failures(kind, false);
      int[] rich = failures(kind, true);

      // one for the title, one for the rows; never more
      assertArrayEquals(new int[] { 2, 2 }, plain, "premise: two failing refreshes");
      assertArrayEquals(plain, rich);
      assertEquals(TextRun.DEFAULT_NULL_TEXT, info().getTitle());

      failing = false;
      box.setTouchTimestamp(System.currentTimeMillis());
      executions.set(0);
      TableLens lens = refresh();

      assertEquals(String.valueOf(rows(lens)), info().getTitle());
      assertEquals(1, executions.get());
   }

   private int[] failures(RichTitleTable kind, boolean rich) throws Exception {
      dispose();
      open(kind, "=table.length", null, rich);
      failing = true;
      int[] counts = new int[2];

      for(int i = 0; i < counts.length; i++) {
         Thread.sleep(2);
         box.setTouchTimestamp(System.currentTimeMillis());
         executions.set(0);
         box.reset(new ChangedAssemblyList());
         box.executeView(NAME, false);
         box.resetDataMap(NAME);
         Throwable failure = assertThrows(Exception.class, () -> box.getVSTableLens(NAME, false));
         assertTrue(String.valueOf(failure).contains("Query timeout"), failure.toString());
         List<Exception> recorded = WorksheetService.ASSET_EXCEPTIONS.get();
         assertNotNull(recorded, "the title's failure is recorded");
         WorksheetService.ASSET_EXCEPTIONS.remove();
         counts[i] = executions.get();
      }

      failing = rich;
      return counts;
   }

   private TableLens refresh() throws Exception {
      box.reset(new ChangedAssemblyList());
      box.executeView(NAME, false);
      // the server builds the rows again after the view
      box.resetDataMap(NAME);
      TableLens lens = box.getVSTableLens(NAME, false);
      List<Exception> failures = WorksheetService.ASSET_EXCEPTIONS.get();
      assertTrue(failures == null || failures.isEmpty(), "premise: " + failures);
      return lens;
   }

   private static int rows(TableLens lens) {
      lens.moreRows(Integer.MAX_VALUE);
      return lens.getRowCount();
   }

   private TableDataVSAssemblyInfo info() {
      return ((TableDataVSAssembly) box.getViewsheet().getAssembly(NAME))
         .getTableDataVSAssemblyInfo();
   }

   private void open(RichTitleTable kind, String title, String script, boolean rich)
      throws Exception
   {
      failing = false;
      AssetDataCache.getCache().clearCache();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly source = source(ws);
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", ws);
      TableDataVSAssembly table = kind.create(
         vs, NAME, new SourceInfo(XSourceInfo.ASSET, null, source.getName()), columns());
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleValue(title);
      info.setRichTitle(rich ? RichTitleTestHost.title(new TextRun("title", title)) : null);

      if(script != null) {
         info.setScript(script);
         info.setScriptEnabled(true);
      }

      vs.addAssembly(table);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/titlequery", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      ReflectionTestUtils.setField(box, "wbox", new AssetQuerySandbox(ws));
      box.resetDataMap(NAME);
   }

   private void dispose() {
      if(box != null) {
         box.dispose();
         box = null;
      }
   }

   private static SQLBoundTableAssembly source(Worksheet ws) {
      String text = "select title_sales.g, title_sales.id from title_sales";
      UniformSQL sql = new UniformSQL();
      ReflectionTestUtils.invokeMethod(sql, "parse", text, 0, 4000L);
      sql.setSQLString(text, false);
      assertEquals(UniformSQL.PARSE_SUCCESS, sql.getParseResult(), text);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("titlequery");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      sql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(sql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      table.setColumnSelection(columns(), false);
      table.setColumnSelection(columns(), true);
      ws.addAssembly(table);
      return table;
   }

   private static ColumnSelection columns() {
      ColumnSelection columns = new ColumnSelection();

      for(String column : new String[] { "g", "id" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType(XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      return columns;
   }

   private static void insert(int group) throws Exception {
      update("insert into title_sales values (" + group + ", " + added.incrementAndGet() + ")");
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
   private ViewsheetSandbox box;
   private Principal oldPrincipal;
   private volatile boolean failing;
   private final AtomicInteger executions = new AtomicInteger();

   private static final AtomicInteger added = new AtomicInteger();
   private static final String NAME = "Orders1";
   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
}
