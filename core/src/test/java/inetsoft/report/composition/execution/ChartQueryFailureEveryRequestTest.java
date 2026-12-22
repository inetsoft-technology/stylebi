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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.*;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.composition.graph.BrushDataSet;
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
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.pool.PoolConfig;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.lang.reflect.*;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * A chart whose query fails: every chart areas request and every image tile reports the
 * failure until the data is reset, without running the query again. None of them turns into
 * "No data is available". Runs the real query, graph and request code on Derby; only
 * XEngine.execute is stood in for by JDBCHandler.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartQueryFailureEveryRequestTest {
   /** A query failure that is thrown to the chart. */
   enum Failure {
      TIMEOUT, SCRIPT_CONDITION, JOIN
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         stmt.executeUpdate("create table chart_sales (id int, g int)");

         for(int i = 1; i <= 20; i++) {
            stmt.executeUpdate("insert into chart_sales values (" + i + ", " + i % 3 + ")");
         }
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      // the data service runs the query on Derby, or times out
      XRepository service = (XRepository) ReflectionTestUtils.getField(sessionManager, "service");
      doAnswer(inv -> {
         if(executions.incrementAndGet() == timeoutAt) {
            throw new MessageException(TIMEOUT);
         }

         XQuery query = inv.getArgument(1);
         VariableTable vars = inv.getArgument(2);
         JDBCHandler handler = new JDBCHandler();
         handler.connect(query.getDataSource(), vars);
         return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
      }).when(service).execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any());

      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(principal);
      CoreTool.clearUserMessage();
   }

   @AfterEach
   void tearDown() {
      reset(mvManager);
      CoreTool.clearUserMessage();
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      SreeEnv.remove("mv.ondemand");
      AssetDataCache.getCache().clearCache();

      if(box != null) {
         box.dispose();
         box = null;
      }
   }

   /**
    * Chart areas requests only, e.g. open and then a resize or an enlarge.
    */
   @ParameterizedTest
   @EnumSource(Failure.class)
   void everyChartAreasRequestFails(Failure kind) throws Exception {
      failingChart(kind);

      for(int i = 1; i <= 4; i++) {
         assertAreasFail(kind, i);
         assertRunOnce(kind);
      }
   }

   /**
    * Image tiles first, then the chart areas, as after a selection change.
    */
   @ParameterizedTest
   @EnumSource(Failure.class)
   void everyRequestFailsWhenTilesComeFirst(Failure kind) throws Exception {
      failingChart(kind);

      assertTileFails(kind, 1);
      assertTileFails(kind, 2);
      assertAreasFail(kind, 3);
      assertTileFails(kind, 4);
      assertAreasFail(kind, 5);
      assertRunOnce(kind);
   }

   /**
    * Only the image and areas requests report it: a graph build after the first one returns a
    * pair without a graph, which exports and scripts rely on.
    */
   @Test
   void laterGraphBuildsDoNotThrow() throws Exception {
      failingChart(Failure.TIMEOUT);

      assertThrows(MessageException.class, () -> box.getVGraphPair(CHART));

      for(VGraphPair pair : new VGraphPair[] { box.getVGraphPair(CHART),
                                               box.getVGraphPair(CHART, true, null, true, 1) })
      {
         assertTrue(pair.isCompleted());
         assertFalse(pair.isFailed());
         assertFalse(pair.isPlotted());
         assertEquals(TIMEOUT, pair.getDataFailure().getMessage());
      }
   }

   /**
    * The all-data query of a brushed chart fails: the brushed part alone is not shown as if it
    * were the whole chart.
    */
   @ParameterizedTest(name = "query {0} fails")
   @ValueSource(ints = { 1, 2 })
   void aBrushedChartFailsWhicheverQueryFailed(int query) throws Exception {
      box = sandbox(sales());
      brush();
      timeoutAt = query;

      for(int i = 1; i <= 4; i++) {
         assertAreasFail(Failure.TIMEOUT, i);
         assertTileFails(Failure.TIMEOUT, i);
      }

      // guards the premise: one of the two data types has its data
      assertEquals(query == 2, box.getVGraphPair(CHART).isPlotted());
      assertEquals(query == 2, box.getData(CHART, true, DataMap.NORMAL) != null);
      assertEquals(query == 1, box.getData(CHART, true, DataMap.ZOOM) != null);
   }

   /**
    * The failure goes away with the data.
    */
   @Test
   void chartIsPlottedAfterAReset() throws Exception {
      failingChart(Failure.TIMEOUT);

      for(int i = 1; i <= 3; i++) {
         assertAreasFail(Failure.TIMEOUT, i);
      }

      box.resetDataMap(CHART);
      box.clearGraph(CHART);

      assertNull(box.getDataFailure(CHART, DataMap.NORMAL));
      assertPlotted(refreshChartAreas());
      assertNull(box.getVGraphPair(CHART).getDataFailure());
   }

   /**
    * A binding change expires the failure before anything resets the data.
    */
   @Test
   void theFailureOfAnotherBindingIsNotReported() throws Exception {
      failingChart(Failure.TIMEOUT);
      assertAreasFail(Failure.TIMEOUT, 1);
      assertNotNull(box.getDataFailure(CHART, DataMap.NORMAL));

      // as a binding edit does
      VSChartInfo info = (VSChartInfo) chart().getVSChartInfo().clone();
      ((VSChartAggregateRef) info.getYField(0)).setFormulaValue("Max");
      chart().setVSChartInfo(info);

      assertNull(box.getDataFailure(CHART, DataMap.NORMAL));
      assertPlotted(refreshChartAreas());
   }

   /**
    * A chart whose query works and returns no rows, or that has no fields and no query, still
    * says no data.
    */
   @ParameterizedTest(name = "bound {0}")
   @ValueSource(booleans = { true, false })
   void aChartWithoutDataHasNoData(boolean bound) throws Exception {
      box = sandbox(ws -> sqlTable(ws, "T1", "chart_sales", 1000));

      if(!bound) {
         chart().getVSChartInfo().removeXFields();
         chart().getVSChartInfo().removeYFields();
      }

      for(int i = 1; i <= 3; i++) {
         ChartTitleFailureEveryRequestTest.Areas areas = refreshChartAreas();
         assertNull(areas.failure(), "request " + i + ": " + areas);
         assertTrue(areas.command().noData(), "request " + i + ": " + areas);
         assertFalse(areas.command().invalid(), "request " + i + ": " + areas);
         assertNull(box.getVGraphPair(CHART).getDataFailure(), "request " + i);
      }
   }

   /**
    * A chart script that plots its own data set needs no query result.
    */
   @Test
   void aScriptThatPlotsItsOwnDataIsKept() throws Exception {
      failingChart(Failure.TIMEOUT);
      chart().getChartInfo().setScriptEnabled(true);
      chart().getChartInfo().setScript(
         "dataset = [['State', 'Quantity'], ['CA', 200], ['NY', 300]];" +
         "graph = new EGraph();" +
         "graph.addElement(new IntervalElement('State', 'Quantity'));");

      assertAreasFail(Failure.TIMEOUT, 1);

      for(int i = 2; i <= 4; i++) {
         assertPlotted(refreshChartAreas());
      }

      assertNotNull(box.getDataFailure(CHART, DataMap.NORMAL), "the query failed");
   }

   /**
    * A script that changes the binding makes the build read the data again. A failure of the
    * first read does not stick to a pair built from the second.
    */
   @Test
   void aFailureIsForgottenWhenTheBuildReadsTheDataAgain() throws Exception {
      box = sandbox(sales());
      brush();
      timeoutAt = 2;
      assertAreasFail(Failure.TIMEOUT, 1);
      assertNotNull(box.getDataFailure(CHART, DataMap.ZOOM));

      chart().getChartInfo().setScriptEnabled(true);
      chart().getChartInfo().setScript("axis['g'].labelVisible = false;");

      assertPlotted(refreshChartAreas());
      assertInstanceOf(BrushDataSet.class, box.getVGraphPair(CHART).getData());
      assertNull(box.getVGraphPair(CHART).getDataFailure());
   }

   /**
    * The same for the chart's own query, when the script takes the fields away: the chart has
    * nothing to plot, so only the second read can clear the failure. An image tile builds the
    * chart once; a chart areas request may build it again, which would hide a stale failure.
    */
   @Test
   void aFailureIsForgottenWhenTheScriptRemovesTheFields() throws Exception {
      failingChart(Failure.TIMEOUT);
      assertAreasFail(Failure.TIMEOUT, 1);
      assertNotNull(box.getDataFailure(CHART, DataMap.NORMAL));

      chart().getChartInfo().setScriptEnabled(true);
      chart().getChartInfo().setScript(
         "bindingInfo.xFields = []; bindingInfo.yFields = [];");

      assertTrue(tile().isTerminal(), "no data, not a failure");
      VGraphPair pair = box.getVGraphPair(CHART);
      assertFalse(pair.isPlotted());
      assertNull(pair.getDataFailure());
   }

   /**
    * The failure of a materialized view query is reported like one of the database.
    */
   @Test
   void aMaterializedViewFailureIsKept() throws Exception {
      box = sandbox(sales());

      try(MockedStatic<VSAQuery> ignore = failingMV()) {
         assertThrows(MVExecutionException.class, () -> box.getData(CHART));
         assertNull(box.getData(CHART));
      }

      assertInstanceOf(MVExecutionException.class, box.getDataFailure(CHART, DataMap.NORMAL));
   }

   /**
    * A failed materialized view that is created again on demand is no failure of the chart.
    */
   @Test
   void aMaterializedViewCreatedAgainIsNoFailure() throws Exception {
      box = sandbox(sales());
      SreeEnv.setProperty("mv.ondemand", "true");
      box.getViewsheet().getViewsheetInfo().setMVOnDemand(true);
      when(mvManager.list(anyBoolean(), any())).thenReturn(new MVDef[0]);

      try(MockedStatic<VSAQuery> ignore = failingMV()) {
         assertNull(box.getData(CHART));
      }

      assertEquals("__null__", dmap().get(CHART, DataMap.NORMAL));
      assertNull(box.getDataFailure(CHART, DataMap.NORMAL));
   }

   /**
    * An image request keeps waiting while a materialized view is being created.
    */
   @ParameterizedTest(name = "brushed {0}")
   @ValueSource(booleans = { true, false })
   void anImageRequestWaitsForAPendingMaterializedView(boolean brushed) throws Exception {
      box = sandbox(sales());

      if(brushed) {
         brush();
      }

      // the plotted brushed part of a chart is not sent either
      timeoutAt = brushed ? 2 : 1;
      assertTileFails(Failure.TIMEOUT, 1);
      when(mvManager.isPending(any(), any())).thenReturn(true);

      AssemblyImageService.ImageRenderResult tile = tile();
      assertEquals(1, tile.getRetryAfter());
      assertFalse(tile.isTerminal());
   }

   /**
    * Other readers of the chart's data get none, as before, never what is kept for the chart.
    */
   @Test
   void otherReadersOfTheChartGetNoData() throws Exception {
      failingChart(Failure.TIMEOUT);
      assertThrows(MessageException.class, () -> box.getData(CHART));

      assertNull(box.getData(CHART));
      assertNull(box.getData(CHART, false, DataMap.NORMAL));
      assertEquals(true, box.getScope().execute(CHART + ".dataset == null", TABLE));
   }

   /**
    * Other assemblies are unchanged: the failure is thrown once and then read as no data.
    */
   @Test
   void otherAssembliesAreUnchanged() throws Exception {
      failingChart(Failure.TIMEOUT);
      assertThrows(MessageException.class, () -> box.getData(TABLE));

      assertNull(box.getData(TABLE));
      assertEquals("__null__", dmap().get(TABLE, DataMap.NORMAL));
      assertNull(box.getDataFailure(TABLE, DataMap.NORMAL));
   }

   private void failingChart(Failure kind) throws Exception {
      box = sandbox(switch(kind) {
         case TIMEOUT -> sales();
         case SCRIPT_CONDITION -> ws -> {
            SQLBoundTableAssembly table = sqlTable(ws, "T1", "chart_sales", 0);
            // parameter region is not set
            table.setPreConditionList(condition(
               table.getColumnSelection(false).getAttribute("id"), "parameter.region.length"));
            return table;
         };
         case JOIN -> ChartQueryFailureEveryRequestTest::failingJoin;
      });
      executions.set(0);
      timeoutAt = kind == Failure.TIMEOUT ? 1 : 0;
   }

   private void assertAreasFail(Failure kind, int request) throws Exception {
      ChartTitleFailureEveryRequestTest.Areas areas = refreshChartAreas();
      assertInstanceOf(MessageException.class, areas.failure(),
                       "request " + request + ": " + areas);
      assertCause(kind, areas.failure());
      assertTrue(areas.command().invalid(), "request " + request + ": " + areas);
      assertFalse(areas.command().noData(), "request " + request + ": " + areas);
   }

   private void assertTileFails(Failure kind, int request) {
      Class<? extends Exception> type = kind == Failure.SCRIPT_CONDITION ?
         ScriptException.class : MessageException.class;
      assertCause(kind, assertThrows(type, this::tile, "request " + request));
   }

   private static void assertCause(Failure kind, Throwable failure) {
      String cause = switch(kind) {
         case TIMEOUT -> TIMEOUT;
         case SCRIPT_CONDITION -> "length";
         case JOIN -> "'NOSUCH' does not exist";
      };
      assertTrue(String.valueOf(failure.getMessage()).contains(cause), String.valueOf(failure));
   }

   // the failed query is not run again by later requests
   private void assertRunOnce(Failure kind) {
      int expected = switch(kind) {
         case TIMEOUT -> 1;
         case SCRIPT_CONDITION -> 0;
         case JOIN -> 2;
      };
      assertEquals(expected, executions.get(), "query executions");
   }

   private static void assertPlotted(ChartTitleFailureEveryRequestTest.Areas areas) {
      assertNull(areas.failure(), areas.toString());
      assertFalse(areas.command().invalid(), areas.toString());
      assertFalse(areas.command().noData(), areas.toString());
      assertTrue(areas.command().completed(), areas.toString());
   }

   private ChartTitleFailureEveryRequestTest.Areas refreshChartAreas() throws Exception {
      return ChartTitleFailureEveryRequestTest.refreshChartAreas(box, principal);
   }

   // the real image service, as an image tile request runs it
   private AssemblyImageService.ImageRenderResult tile() throws Exception {
      return new AssemblyImageService(mock(ViewsheetService.class),
                                      mock(BinaryTransferService.class))
         .processGetAssemblyImage(runtime(), Tool.byteEncode(CHART), 400, 240, 400, 240, null,
                                  0, 0, 0, principal, false, false);
   }

   private RuntimeViewsheet runtime() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(box.getViewsheet());
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      return rvs;
   }

   private MockedStatic<VSAQuery> failingMV() throws Exception {
      VSAQuery query = mock(VSAQuery.class);
      when(query.getData()).thenThrow(new MVExecutionException("boom"));
      MockedStatic<VSAQuery> queries = mockStatic(VSAQuery.class, CALLS_REAL_METHODS);
      queries.when(() -> VSAQuery.createVSAQuery(any(), any(), anyInt()))
         .thenReturn(query);
      return queries;
   }

   private DataMap dmap() throws Exception {
      Field field = ViewsheetSandbox.class.getDeclaredField("dmap");
      field.setAccessible(true);
      return (DataMap) field.get(box);
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) box.getViewsheet().getAssembly(CHART);
   }

   // another chart on the same table brushes one group
   private void brush() {
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("g", "1"));
      VSSelection selection = new VSSelection();
      selection.addPoint(point);
      ChartVSAssembly source = (ChartVSAssembly) chart().clone();
      source.getInfo().setName("Chart2");
      box.getViewsheet().addAssembly(source);
      source.setBrushSelection(selection);
   }

   private interface Source {
      TableAssembly create(Worksheet ws) throws Exception;
   }

   private static Source sales() {
      return ws -> sqlTable(ws, "T1", "chart_sales", 0);
   }

   // an in-memory join with a table that does not exist
   private static TableAssembly failingJoin(Worksheet ws) throws Exception {
      SQLBoundTableAssembly left = sqlTable(ws, "T1", "chart_sales", 0);
      SQLBoundTableAssembly right = sqlTable(ws, "T2", "nosuch", 0);
      left.setSQLMergeable(false);
      right.setSQLMergeable(false);
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(TableAssemblyOperator.INNER_JOIN);
      op.setLeftTable("T1");
      op.setRightTable("T2");
      op.setLeftAttribute(left.getColumnSelection(false).getAttribute("id"));
      op.setRightAttribute(right.getColumnSelection(false).getAttribute("id"));
      TableAssemblyOperator operator = new TableAssemblyOperator();
      operator.addOperator(op);
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J1", new TableAssembly[] { left, right }, new TableAssemblyOperator[] { operator });
      ws.addAssembly(join);
      join.update();
      join.setSQLMergeable(false);
      AssetQuerySandbox columns = new AssetQuerySandbox(ws);
      AssetEventUtil.initColumnSelection(columns, join);
      columns.dispose();
      CoreTool.clearUserMessage();
      return join;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String name, String source, int id)
      throws Exception
   {
      String text = String.format("select %1$s.id, %1$s.g from %1$s where %1$s.id > %2$d",
                                  source, id);
      UniformSQL sql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      // parse(String, int, long) is package private, PARSE_ALL is 0
      parse.invoke(sql, text, 0, 4000L);
      sql.setSQLString(text, false);
      assertEquals(UniformSQL.PARSE_SUCCESS, sql.getParseResult(), text);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("chartqueryfailure");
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

      for(String column : new String[] { "id", "g" }) {
         ColumnRef ref = new ColumnRef(new AttributeRef(column));
         ref.setDataType(XSchema.INTEGER);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static ConditionList condition(DataRef ref, String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.GREATER_THAN);
      cond.setType(XSchema.INTEGER);
      cond.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, cond, 0));
      return list;
   }

   // a viewer with a bar chart of Sum(id) by g and a table on the source table
   private static ViewsheetSandbox sandbox(Source source) throws Exception {
      Worksheet ws = new Worksheet();
      SourceInfo src = new SourceInfo(XSourceInfo.ASSET, null, source.create(ws).getName());
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);

      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(src);
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "g")));
      dim.setGroupColumnValue("g");
      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("id");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      vs.addAssembly(chart);

      TableVSAssembly table = new TableVSAssembly(vs, TABLE);
      table.setSourceInfo(src);
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef(null, "id")));
      table.setColumnSelection(columns);
      vs.addAssembly(table);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/chartqueryfailure", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      Field wbox = ViewsheetSandbox.class.getDeclaredField("wbox");
      wbox.setAccessible(true);
      wbox.set(box, new AssetQuerySandbox(ws));
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      return box;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   @Autowired
   private XSessionManager sessionManager;
   @Autowired
   private MVManager mvManager;
   private ViewsheetSandbox box;
   private Principal principal;
   private Principal oldPrincipal;
   // the queries run, and the one that times out, 0 for none
   private final AtomicInteger executions = new AtomicInteger();
   private volatile int timeoutAt;

   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
   private static final String TIMEOUT = "Query timeout";
   private static final String CHART = "Chart1";
   private static final String TABLE = "Table1";
}
