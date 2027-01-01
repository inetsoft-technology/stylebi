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

import inetsoft.report.XSessionManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VGraphPair;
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
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;

/**
 * The time a chart's footer shows for a real query on Derby, and that a footer runs none.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterQueryTest {
   @BeforeAll
   static void createTable() throws Exception {
      update("create table footer_sales (g int, id int)");
      update("insert into footer_sales values (1, 10), (2, 20), (3, 30)");
   }

   @AfterAll
   static void dropTable() throws Exception {
      update("drop table footer_sales");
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
         XSessionManager.DataCacheResult cache = inv.getArgument(5);
         XNode result = handler.execute(query, vars, inv.getArgument(3), cache);

         if(!cache.isDataCached()) {
            reads.incrementAndGet();
         }

         return result;
      }).when(service).execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any());

      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
      AssetDataCache.getCache().clearCache();
      sessionManager.clearCache();
   }

   @AfterEach
   void tearDown() {
      if(box != null) {
         box.dispose();
      }

      if(second != null) {
         second.dispose();
      }

      WorksheetService.ASSET_EXCEPTIONS.remove();
      CoreTool.clearUserMessage();
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void theTimeIsWhenTheQueryRan() throws Exception {
      box = open(FooterFixtures.updated());
      long before = System.currentTimeMillis();
      long first = draw(box);
      long after = System.currentTimeMillis();
      assertTrue(first >= before && first <= after, before + " " + first + " " + after);

      // a redraw reads nothing
      Thread.sleep(20);
      box.clearGraph(CHART);
      assertEquals(first, draw(box));
      box.executeView(CHART, true);
      assertEquals(first, draw(box));

      // another viewer is served the result read before
      second = open(FooterFixtures.updated());
      assertEquals(first, draw(second));

      Thread.sleep(20);
      long refreshed = refresh(box);
      assertTrue(refreshed > after, "a refresh reads again");
      assertEquals(refreshed, draw(box));
      second.clearGraph(CHART);
      assertEquals(first, draw(second), "the other viewer still shows its own data");
   }

   // details of the chart, or another component on its table
   @Test
   void whatIsReadButNotPlottedDoesNotMoveTheTime() throws Exception {
      box = open(FooterFixtures.updated());
      long first = draw(box);
      AssetQuerySandbox wbox = box.getAssetQuerySandbox();

      for(long other : new long[] { first + 100_000, first - 100_000 }) {
         wbox.recordFetch("T1", other, false);
         wbox.recordAssemblyFetch(CHART, other, false);
         assertEquals(first, draw(box));
         box.clearGraph(CHART);
         assertEquals(first, draw(box), "a redraw");
         assertEquals(DataTime.of(first), box.getChartDataTime(CHART));
      }

      assertEquals(DataTime.NONE, box.getChartDataTime("Chart2"));
   }

   @Test
   void aFailedRefreshShowsNoNewTime() throws Exception {
      box = open(FooterFixtures.updated());
      long first = draw(box);
      Thread.sleep(20);
      failing = true;

      try {
         refresh(box);
      }
      catch(Exception ex) {
         // the chart reports it as without a footer
      }

      assertEquals(DataTime.of(first), info(box).getDataTime());
   }

   // the reply the browser draws, after each event that reads the data or doesn't
   @Test
   void theReplyShowsWhenItsPlotsDataWasRead() throws Exception {
      box = open(FooterFixtures.updated());
      ((TextRun) info(box).getFooter().getRun("r2")).setFormat(
         new XFormatInfo(XConstants.DATE_FORMAT, "yyyy-MM-dd HH:mm:ss.SSS"));
      ConditionList limit = new ConditionList();
      AssetCondition over = new AssetCondition(XSchema.INTEGER);
      over.setOperation(XCondition.GREATER_THAN);
      // as text it would be turned into the number 0
      UserVariable least = new UserVariable("least");
      least.setTypeNode(XSchema.createPrimitiveType(XSchema.INTEGER));
      over.addValue(least);
      limit.append(new ConditionItem(column("id"), over, 0));
      ((ChartVSAssembly) box.getViewsheet().getAssembly(CHART)).setPreConditionList(limit);
      box.getVariableTable().put("least", 0);

      String opened = replied();
      Thread.sleep(20);
      assertEquals(opened, replied(), "asked again");
      box.clearGraph(CHART);
      assertEquals(opened, replied(), "a redraw");

      Thread.sleep(20);
      reads.set(0);
      refresh(box);
      String refreshed = replied();
      assertEquals(1, reads.getAndSet(0), "premise: it read again");
      assertTrue(refreshed.compareTo(opened) > 0, opened + " " + refreshed);

      Thread.sleep(20);
      input(15);
      String filtered = replied();
      assertEquals(1, reads.getAndSet(0), "premise: an input reads again");
      assertTrue(filtered.compareTo(refreshed) > 0, refreshed + " " + filtered);

      // the value before is served from the cache
      Thread.sleep(20);
      executions.set(0);
      input(0);
      String back = replied();
      assertEquals(0, executions.get(), "premise: read before");
      assertEquals(refreshed, back);

      // a bookmark puts another copy of the chart in the view
      ChartVSAssembly restored =
         (ChartVSAssembly) box.getViewsheet().getAssembly(CHART).clone();
      restored.getChartInfo().setDataTime(null);
      box.getViewsheet().addAssembly(restored);
      Thread.sleep(20);
      input(15);
      assertSame(DataTime.PENDING, info(box).getDataTime(), "premise");
      assertEquals(filtered, replied());
   }

   private void input(int least) throws Exception {
      box.getVariableTable().put("least", least);
      box.reset(new ChangedAssemblyList());
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
   }

   // the time in the footer of the chart areas reply
   private String replied() throws Exception {
      ChartTitleFailureEveryRequestTest.Areas areas =
         ChartTitleFailureEveryRequestTest.refreshChartAreas(box, ThreadContext.getPrincipal());
      assertNull(areas.failure(), "premise: a plot");
      String text = FooterFixtures.drawn(areas.command().footer());
      String start = "Source: Billing|Updated ";
      assertTrue(text.startsWith(start + "20"), text);
      return text.substring(start.length());
   }

   @Test
   void aFooterRunsNoQuery() throws Exception {
      int[] plain = queries(null);
      assertArrayEquals(new int[] { 1, 1, 0 }, plain, "premise");
      assertArrayEquals(plain, queries(FooterFixtures.texts("Source")));
      assertArrayEquals(plain, queries(FooterFixtures.updated()));
      assertArrayEquals(plain, queries(FooterFixtures.texts("=data.length")));
   }

   // the queries of opening, a refresh and an export
   private int[] queries(RichTitle footer) throws Exception {
      AssetDataCache.getCache().clearCache();
      ViewsheetSandbox own = open(footer);

      try {
         int[] counts = new int[3];
         executions.set(0);
         plot(own);
         counts[0] = executions.getAndSet(0);
         Thread.sleep(5);
         refresh(own);
         counts[1] = executions.getAndSet(0);
         assertTrue(own.getVGraphPair(CHART, true, null, true, 1).isPlotted());
         counts[2] = executions.get();
         return counts;
      }
      finally {
         own.dispose();
      }
   }

   private static long refresh(ViewsheetSandbox box) throws Exception {
      box.setTouchTimestamp(System.currentTimeMillis());
      box.reset(new ChangedAssemblyList());
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      return draw(box);
   }

   private static long draw(ViewsheetSandbox box) throws Exception {
      plot(box);
      Long time = info(box).getDataTime().millis();
      return time == null ? -1 : time;
   }

   private static void plot(ViewsheetSandbox box) throws Exception {
      box.executeView(CHART, false);
      VGraphPair pair = box.getVGraphPair(CHART);
      assertTrue(pair.isPlotted(), "premise: a plot");
   }

   private static ChartVSAssemblyInfo info(ViewsheetSandbox box) {
      return ((ChartVSAssembly) box.getViewsheet().getAssembly(CHART)).getChartInfo();
   }

   private static ViewsheetSandbox open(RichTitle footer) {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly source = source(ws);
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", ws);
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, source.getName()));
      VSChartDimensionRef x = new VSChartDimensionRef(column("g"));
      x.setGroupColumnValue("g");
      x.setDataType(XSchema.INTEGER);
      VSChartAggregateRef y = new VSChartAggregateRef();
      y.setColumnValue("id");
      y.setDataRef(column("id"));
      y.setFormulaValue("Sum");
      chart.getVSChartInfo().addXField(x);
      chart.getVSChartInfo().addYField(y);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(footer);
      vs.addAssembly(chart);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/footerquery", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      ReflectionTestUtils.setField(box, "wbox", new AssetQuerySandbox(ws));
      box.resetDataMap(CHART);
      return box;
   }

   private static SQLBoundTableAssembly source(Worksheet ws) {
      String text = "select footer_sales.g, footer_sales.id from footer_sales";
      UniformSQL sql = new UniformSQL();
      ReflectionTestUtils.invokeMethod(sql, "parse", text, 0, 4000L);
      sql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("footerquery");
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
   private ViewsheetSandbox box;
   private ViewsheetSandbox second;
   private Principal oldPrincipal;
   private volatile boolean failing;
   // the queries asked for, and those that the session's cache did not answer
   private final AtomicInteger executions = new AtomicInteger();
   private final AtomicInteger reads = new AtomicInteger();

   private static final String CHART = "Chart1";
   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
}
