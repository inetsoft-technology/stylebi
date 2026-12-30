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

import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.mv.MVAssetQuery;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.io.ByteArrayOutputStream;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * When the data of a chart was read, from real queries on Derby: also of the tables its query reads
 * apart, of other components, and of what was read before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartReadTimeTest {
   @BeforeAll
   static void createTable() throws Exception {
      update("create table rt_sales (g int, id int)");
      update("insert into rt_sales values (1, 10), (2, 20), (3, 30)");
   }

   @AfterAll
   static void dropTable() throws Exception {
      update("drop table rt_sales");
   }

   @BeforeEach
   void setUp() throws Exception {
      XRepository service = (XRepository) ReflectionTestUtils.getField(sessionManager, "service");
      doAnswer(inv -> {
         executions.incrementAndGet();
         sent = System.currentTimeMillis();

         if(failing) {
            throw new MessageException("Query timeout");
         }

         XQuery query = inv.getArgument(1);
         VariableTable vars = inv.getArgument(2);
         JDBCHandler handler = new JDBCHandler();
         handler.connect(query.getDataSource(), vars);
         Thread.sleep(delay);
         return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
      }).when(service).execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any());

      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
      clearCaches();
   }

   private void clearCaches() {
      AssetDataCache.getCache().clearCache();
      sessionManager.clearCache();
   }

   @AfterEach
   void tearDown() throws Exception {
      if(box != null) {
         box.dispose();
      }

      if(second != null) {
         second.dispose();
      }

      if(third != null) {
         third.dispose();
      }

      WorksheetService.ASSET_EXCEPTIONS.remove();
      CoreTool.clearUserMessage();
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      update("delete from rt_sales where g > 3");
      clearCaches();
   }

   // the join is computed here from two queries, which the cache keeps apart from its result
   @Test
   void aCachedResultIsAsOldAsWhatItWasMadeOf() throws Exception {
      box = open(Source.JOIN);
      long first = draw(box);
      Thread.sleep(120);

      // a filter makes a new result of the two cached queries
      executions.set(0);
      second = open(Source.JOIN);
      filter(second);
      assertNear(first, draw(second), "the first viewer to filter");
      assertEquals(0, executions.get(), "premise: both sources come from the cache");

      third = open(Source.JOIN);
      filter(third);
      assertNear(first, draw(third), "the next viewer gets the finished result");
   }

   // the rows of a query are kept apart from the tables made of them
   @Test
   void aResultMadeOfRowsKeptFromBeforeIsAsOldAsThem() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      Thread.sleep(120);
      AssetDataCache.getCache().clearCache();
      second = open(Source.TABLE);

      assertNear(first, draw(second), "the query isn't sent again");
      sessionManager.clearCache();
      AssetDataCache.getCache().clearCache();
      third = open(Source.TABLE);
      assertTrue(draw(third) >= first + 120);
   }

   @Test
   void aRefreshedChartIsNotAsOldAsAnotherComponentsTable() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      // a component that reads the table itself
      box.getAssetQuerySandbox().getTableLens("T1", AssetQuerySandbox.RUNTIME_MODE);
      Thread.sleep(120);

      assertTrue(refresh(box) >= first + 120, "the chart is read before the other component");
   }

   // only one of the two joined queries is sent again
   @Test
   void aPartKeptFromBeforeMakesTheWholeOld() throws Exception {
      box = open(Source.JOIN);
      draw(box);
      long read = System.currentTimeMillis();
      clearCaches();
      box.getAssetQuerySandbox().getTableLens("T1", AssetQuerySandbox.RUNTIME_MODE);
      long kept = System.currentTimeMillis();
      Thread.sleep(120);
      executions.set(0);
      second = open(Source.JOIN);
      long time = draw(second);

      assertTrue(time >= read && time <= kept, read + " " + time + " " + kept);
      assertEquals(1, executions.get(), "premise: only T2 is sent again");
   }

   @Test
   void aNewReadIsNotAsOldAsAnUnrelatedOne() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      box.getAssetQuerySandbox().getTableLens("T1", AssetQuerySandbox.RUNTIME_MODE);
      Thread.sleep(120);
      filter(box);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);

      assertTrue(draw(box) >= first + 120);
   }

   @Test
   void aFailedQueryInTheComposerShowsNoNewTime() throws Exception {
      box = open(Source.TABLE, AbstractSheet.SHEET_DESIGN_MODE);
      long first = draw(box);
      Thread.sleep(50);
      failing = true;
      touch(box);
      drawAnything(box);
      assertEquals(DataTime.of(first), info(box).getDataTime(), "the last time it was read");

      second = open(Source.TABLE, AbstractSheet.SHEET_DESIGN_MODE);
      clearCaches();
      drawAnything(second);
      assertEquals(DataTime.NONE, info(second).getDataTime(), "it was never read");
   }

   @Test
   void sampleDataHasNoTime() throws Exception {
      box = open(Source.TABLE, AbstractSheet.SHEET_DESIGN_MODE);
      box.getViewsheet().getViewsheetInfo().setMetadata(true);
      executions.set(0);
      drawAnything(box);

      assertEquals(0, executions.get(), "premise: no query");
      assertEquals(DataTime.NONE, info(box).getDataTime());

      box.getViewsheet().getViewsheetInfo().setMetadata(false);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      assertTrue(draw(box) > 0);
      box.getViewsheet().getViewsheetInfo().setMetadata(true);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      drawAnything(box);
      assertEquals(DataTime.NONE, info(box).getDataTime(), "live data before doesn't count");
   }

   @Test
   void aChartOnACrosstabIsAsOldAsTheCrosstab() throws Exception {
      box = open(Source.CROSSTAB);
      box.getData("Crosstab1");
      long read = System.currentTimeMillis();
      Thread.sleep(120);

      assertTrue(draw(box) <= read, "the chart is drawn later than the crosstab was read");
      long first = draw(box);

      // the crosstab is served a result read before
      Thread.sleep(120);
      second = open(Source.CROSSTAB);
      assertNear(first, draw(second), "second");
      assertTrue(refresh(box) >= first + 120, "and follows it");
   }

   /**
    * A light export (#85033) draws from its own view of the sandbox, and shows the time of the data
    * it draws: the viewer's, as an export as designed does.
    */
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT,false", "MODERN_LIGHT,true", "MODERN_DARK,false", "MODERN_DARK,true" })
   void aLightExportShowsWhenTheViewersDataWasRead(VizMark mark, boolean embedded) throws Exception {
      box = open(Source.TABLE);
      info(box).setVizMark(mark);
      String name = embedded ? embed() : CHART;
      box.executeView(name, false);
      assertTrue(box.getVGraphPair(name).isPlotted(), "premise: a plot");
      ChartVSAssemblyInfo info =
         ((ChartVSAssembly) box.getViewsheet().getAssembly(name)).getChartInfo();
      DataTime viewer = info.getDataTime();
      assertTrue(viewer.millis() > 0, "premise");
      Thread.sleep(120);

      // any export drops the data of an embedded chart, and a light one that of a dark chart, but the
      // query's result is still there
      assertNear(viewer.millis(), export(false).millis(), "as designed");
      assertNear(viewer.millis(), export(true).millis(), "light");
      assertNear(viewer.millis(), info.getDataTime().millis(), "the viewer's own");
   }

   // the results are not kept any more: what is still in the sandbox is drawn, with its time
   @ParameterizedTest
   @EnumSource(value = VizMark.class, names = { "MODERN_LIGHT", "MODERN_DARK" })
   void aLightExportThatReadsAgainShowsTheNewTime(VizMark mark) throws Exception {
      box = open(Source.TABLE);
      info(box).setVizMark(mark);
      long first = draw(box);
      Thread.sleep(120);
      clearCaches();
      executions.set(0);
      assertEquals(first, export(false).millis(), "as designed");
      assertEquals(0, executions.get());

      long light = export(true).millis();

      if(mark == VizMark.MODERN_LIGHT) {
         assertEquals(first, light);
         assertEquals(0, executions.get());
      }
      else {
         assertEquals(1, executions.get(), "a dark chart is queried again");
         assertTrue(light >= first + 120, first + " " + light);
      }

      assertEquals(first, info(box).getDataTime().millis(), "the viewer's own");
      assertEquals(first, box.getChartDataTime(CHART).millis());
   }

   // puts the opened dashboard into another one
   private String embed() {
      Viewsheet child = box.getViewsheet();
      Viewsheet parent = new Viewsheet();
      ReflectionTestUtils.setField(parent, "ws", new Worksheet());
      child.setEntry(entry("child"));
      child.createVSAssembly("Child");
      parent.addAssembly(child);
      ViewsheetSandbox root = new ViewsheetSandbox(
         parent, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry("parent"));
      box.dispose();
      box = root;
      ReflectionTestUtils.setField(root.getSandbox("Child"), "wbox",
                                   new AssetQuerySandbox(child.getBaseWorksheet()));
      return "Child." + CHART;
   }

   // the time of the only chart, in a PDF without its plot
   private DataTime export(boolean light) throws Exception {
      DataTime[] time = new DataTime[1];
      PDFVSExporter exporter = new PDFVSExporter(
         LibManagerProvider.getInstance(), Cluster.getInstance(),
         FileSystemService.getInstance(), DataSpace.getDataSpace(), new ByteArrayOutputStream())
      {
         @Override
         protected void writeChart(ChartVSAssembly chart, VGraph graph, DataSet data,
                                   boolean imgOnly)
         {
         }

         // the title, as core has no fonts of the PDF
         @Override
         protected void writeText(VSAssembly assembly, String txt) {
         }

         @Override
         protected void drawFooter(ChartVSAssemblyInfo info, TextVSAssembly footerBox,
                                   ResolvedRichTitle footer, String alt)
         {
            time[0] = info.getDataTime();
         }
      };
      exporter.setLightExport(light);
      exporter.export(box, "View", 0, null);
      assertNotNull(time[0], "premise: a footer");
      return time[0];
   }

   @Test
   void inAnEmbeddedDashboardToo() throws Exception {
      for(Source kind : new Source[] { Source.CROSSTAB, Source.TYPED_CROSSTAB, Source.JOIN }) {
         box = open(kind);
         Viewsheet child = box.getViewsheet();
         Viewsheet parent = new Viewsheet();
         ReflectionTestUtils.setField(parent, "ws", new Worksheet());
         child.setEntry(entry("child"));
         child.createVSAssembly("Child");
         parent.addAssembly(child);
         ViewsheetSandbox root = new ViewsheetSandbox(
            parent, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry("parent"));
         box.dispose();
         box = root;
         ViewsheetSandbox own = root.getSandbox("Child");
         ReflectionTestUtils.setField(
            own, "wbox", new AssetQuerySandbox(child.getBaseWorksheet()));

         if(kind != Source.JOIN) {
            root.getData("Child.Crosstab1");
         }

         long read = System.currentTimeMillis();
         Thread.sleep(120);
         root.executeView("Child." + CHART, false);
         assertTrue(root.getVGraphPair("Child." + CHART).isPlotted(), "premise: a plot");
         DataTime time = ((ChartVSAssembly) child.getAssembly(CHART)).getChartInfo().getDataTime();

         if(kind == Source.TYPED_CROSSTAB) {
            assertEquals(DataTime.NONE, time);
         }
         else {
            assertEquals(kind == Source.CROSSTAB, time.millis() <= read, kind + "");
         }

         assertEquals(time, root.getChartDataTime("Child." + CHART));
         root.dispose();
      }
   }

   @Test
   void aChartOnATypedTablesCrosstabHasNoTime() throws Exception {
      box = open(Source.TYPED_CROSSTAB);
      drawAnything(box);
      assertEquals(DataTime.NONE, info(box).getDataTime());

      second = open(Source.TYPED);
      drawAnything(second);
      assertEquals(DataTime.NONE, info(second).getDataTime());
   }

   // rows may be as old as the moment the query was sent
   @Test
   void aSlowQueryIsAsOldAsItsStart() throws Exception {
      box = open(Source.TABLE);
      long before = System.currentTimeMillis();
      delay = 50;
      long first = draw(box);
      delay = 0;

      assertTrue(first >= before && first <= sent, before + " " + first + " " + sent);
      AssetDataCache.getCache().clearCache();
      second = open(Source.TABLE);
      assertNear(first, draw(second), "its rows are kept with it");
   }

   @Test
   void aChartWithoutABindingAnyMoreHasNoTime() throws Exception {
      box = open(Source.TABLE);
      assertTrue(draw(box) > 0);
      ChartVSAssembly chart = (ChartVSAssembly) box.getViewsheet().getAssembly(CHART);
      chart.setSourceInfo(null);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      drawAnything(box);
      assertEquals(DataTime.NONE, info(box).getDataTime());
   }

   @Test
   void aRemovedChartLeavesNoTime() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      assertEquals(DataTime.of(first), box.getChartDataTime(CHART));
      box.getViewsheet().removeAssembly(CHART);
      assertEquals(DataTime.NONE, box.getChartDataTime(CHART));
   }

   // a table a script reads, which the sandbox keeps
   @Test
   void aWorksheetTableReadBeforeCountsAsOldAsItIs() throws Exception {
      box = open(Source.TABLE);
      long[] times = new long[2];

      for(int i = 0; i < times.length; i++) {
         DataReadTime reads = DataReadTime.begin();
         box.getAssetQuerySandbox().getTableLens("T1", AssetQuerySandbox.RUNTIME_MODE);
         reads.end();
         times[i] = reads.get();
         clearCaches();
         Thread.sleep(20);
      }

      assertTrue(times[0] > 0, "premise");
      assertEquals(times[0], times[1]);
   }

   // the data is read again while the plot is made of what it took
   @Test
   void aPlotKeepsTheTimeOfTheDataItTook() throws Exception {
      box = open(Source.TABLE);
      ReflectionTestUtils.setField(box, "readTimes", new DataMap() {
         @Override
         public Object get(String name, int type) {
            boolean plotting = StackWalker.getInstance().walk(
               frames -> frames.anyMatch(frame -> "initGraph0".equals(frame.getMethodName())));
            return plotting ? 1000L : 2000L;
         }
      });

      assertEquals(1000, draw(box));
      assertEquals(DataTime.of(1000), box.getVGraphPair(CHART).getDataTime());
      assertEquals(DataTime.of(2000), box.getChartDataTime(CHART), "premise");
   }

   @Test
   void aRenamedChartKeepsItsTime() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      Thread.sleep(50);
      executions.set(0);
      assertTrue(box.getViewsheet().renameAssembly(CHART, "Sales"));
      box.clearGraph("Sales");
      box.getVGraphPair("Sales");

      assertEquals(0, executions.get(), "premise: nothing is read again");
      assertEquals(DataTime.of(first), ((ChartVSAssembly) box.getViewsheet()
         .getAssembly("Sales")).getChartInfo().getDataTime());
   }

   // the plot draws the brushed data and the whole one
   @Test
   void aBrushedChartIsAsOldAsItsOlderRead() throws Exception {
      box = open(Source.TABLE);
      long first = draw(box);
      Thread.sleep(120);
      ChartVSAssembly chart = (ChartVSAssembly)
         box.getViewsheet().getAssembly(CHART).clone();
      chart.getInfo().setName("Chart2");
      box.getViewsheet().addAssembly(chart);
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("g", "1"));
      VSSelection brush = new VSSelection();
      brush.addPoint(point);
      chart.setBrushSelection(brush);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      executions.set(0);

      assertNear(first, draw(box), "as old as the whole data");
      assertTrue(executions.get() > 0, "premise: the brushed data is new");

      chart.setBrushSelection(null);
      touch(box);
      assertTrue(draw(box) >= first + 120, "without the brush only the new read counts");
   }

   // as of a view, whose own result isn't kept: only the whole one can tell the next reader
   @Test
   void aKeptResultHasTheTimeOfWhatIsNotKept() throws Exception {
      box = open(Source.TABLE);
      TableAssembly table = (TableAssembly)
         box.getViewsheet().getBaseWorksheet().getAssembly("T1");
      AssetDataCache cache = AssetDataCache.getCache();
      MVAssetQuery view = mock(MVAssetQuery.class);
      when(view.getTableLens(any())).thenAnswer(inv -> {
         DataReadTime.add(1000);
         return new DefaultTableLens(new Object[][] { { "g", "id" }, { 1, 10 } });
      });
      // on this thread, where the static mock works
      ThreadPool pool = mock(ThreadPool.class);
      doAnswer(inv -> {
         ((Runnable) inv.getArgument(0)).run();
         return null;
      }).when(pool).add(any());
      Object oldPool = ReflectionTestUtils.getField(cache, "pool");
      ReflectionTestUtils.setField(cache, "pool", pool);

      try(MockedStatic<AssetQuery> queries = mockStatic(AssetQuery.class, CALLS_REAL_METHODS)) {
         queries.when(() -> AssetQuery.createAssetQuery(
            any(), anyInt(), any(), anyBoolean(), anyLong(), anyBoolean(), anyBoolean()))
            .thenReturn(view);

         for(int viewer = 1; viewer <= 2; viewer++) {
            DataReadTime reads = DataReadTime.begin();

            try {
               assertNotNull(cache.getData(null, table, box.getAssetQuerySandbox(), null,
                                           AssetQuerySandbox.RUNTIME_MODE, true, -1, null));
            }
            finally {
               reads.endApart();
            }

            assertEquals(1000, reads.get(), "viewer " + viewer);
         }
      }
      finally {
         ReflectionTestUtils.setField(cache, "pool", oldPool);
      }

      verify(view, times(1)).getTableLens(any());
   }

   // the worksheet keeps the detail and the aggregated data of a table side by side
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void eachFormOfATableKeepsItsOwnTime(boolean aggregate) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = source(ws, "T1", "readtime");
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(column("g")));
      info.addAggregate(new AggregateRef(column("id"), AggregateFormula.SUM));
      table.setAggregateInfo(info);
      AssetQuerySandbox sandbox = sandbox(ws);

      table.setAggregate(aggregate);
      Read first = read(sandbox, "T1");
      sourceChanges();
      table.setAggregate(!aggregate);
      Read other = read(sandbox, "T1");
      table.setAggregate(aggregate);
      Read again = read(sandbox, "T1");

      assertTrue(first.time() > 0 && other.time() > first.time(), "premise: read later");
      assertSame(first.data(), again.data(), "premise: kept");
      assertEquals(first.time(), again.time());
   }

   @Test
   void otherColumnsOfATableAreReadAgainWithTheirOwnTime() throws Exception {
      Worksheet ws = new Worksheet();
      MirrorTableAssembly mirror =
         new MirrorTableAssembly(ws, "M1", source(ws, "T1", "readtime"));
      ws.addAssembly(mirror);
      AssetQuerySandbox sandbox = sandbox(ws);

      select(mirror, "g", "id");
      Read first = read(sandbox, "M1");
      select(mirror, "g");
      read(sandbox, "M1");
      sourceChanges();
      long changed = System.currentTimeMillis();
      select(mirror, "g", "id");
      Read again = read(sandbox, "M1");

      assertEquals(3, first.rows());
      assertEquals(4, again.rows(), "the other columns took its place");
      assertTrue(again.time() >= changed, changed + " " + again.time());
   }

   // the slower of two reads is kept last, with older data
   @Test
   void aReadOvertakenByAnotherKeepsItsOwnTime() throws Exception {
      Worksheet ws = new Worksheet();
      source(ws, "T1", "readtime");
      AssetQuerySandbox sandbox = sandbox(ws);
      HeldRead held = new HeldRead();
      Principal principal = ThreadContext.getPrincipal();
      ExecutorService thread = Executors.newSingleThreadExecutor();

      try {
         Future<Read> slow = thread.submit(() -> {
            ThreadContext.setPrincipal(principal);
            return read(sandbox, "T1", held);
         });
         assertTrue(held.done.await(30, TimeUnit.SECONDS), "premise: held after its query");
         sourceChanges();
         Read fast = read(sandbox, "T1");
         held.release.countDown();
         Read first = slow.get(30, TimeUnit.SECONDS);
         Read again = read(sandbox, "T1");

         assertEquals(4, fast.rows(), "premise: read after the change");
         assertTrue(first.time() > 0 && fast.time() > first.time(), "premise: read later");
         assertSame(first.data(), again.data(), "premise: kept last");
         assertEquals(3, again.rows());
         assertEquals(first.time(), again.time());
      }
      finally {
         held.release.countDown();
         thread.shutdownNow();
         assertTrue(thread.awaitTermination(30, TimeUnit.SECONDS));
      }
   }

   @Test
   void aRenamedWorksheetTableKeepsItsTime() throws Exception {
      Worksheet ws = new Worksheet();
      source(ws, "T1", "readtime");
      AssetQuerySandbox sandbox = sandbox(ws);
      Read first = read(sandbox, "T1");
      assertTrue(ws.renameAssembly("T1", "R1", true));
      Read renamed = read(sandbox, "R1");

      assertTrue(first.time() > 0, "premise");
      assertSame(first.data(), renamed.data(), "premise: kept");
      assertEquals(first.time(), renamed.time());
   }

   @Test
   void aTableRenamedToARemovedNameKeepsItsOwnTime() throws Exception {
      Worksheet ws = new Worksheet();
      source(ws, "T1", "readtime");
      source(ws, "T2", "readtime2");
      AssetQuerySandbox sandbox = sandbox(ws);
      Read first = read(sandbox, "T1");
      sourceChanges();
      assertTrue(read(sandbox, "T2").time() > first.time(), "premise: read later");
      ws.removeAssembly("T2");
      assertTrue(ws.renameAssembly("T1", "T2", true));
      Read renamed = read(sandbox, "T2");

      assertSame(first.data(), renamed.data(), "premise: kept");
      assertEquals(first.time(), renamed.time());
   }

   // typed rows, filtered by a query
   @Test
   void aKeptTypedTableIsAsOldAsTheQueryThatFiltersIt() throws Exception {
      Worksheet ws = new Worksheet();
      filterBy(ws, typed(ws), source(ws, "T1", "readtime"));
      AssetQuerySandbox sandbox = sandbox(ws);
      Read first = read(sandbox, "Typed");
      Thread.sleep(20);
      Read again = read(sandbox, "Typed");

      assertTrue(first.time() > 0, "premise");
      assertSame(first.data(), again.data(), "premise: kept");
      assertEquals(first.time(), again.time());
   }

   @Test
   void aScriptThatReadsAKeptTypedTableIsAsOldAsIt() throws Exception {
      Worksheet ws = new Worksheet();
      filterBy(ws, typed(ws), source(ws, "T1", "readtime"));
      EmbeddedTableAssembly reader = new EmbeddedTableAssembly(ws, "Reader");
      reader.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.INTEGER }, new Object[][] { { "g" }, { 1 } }));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(column("g"));
      ExpressionRef expression = new ExpressionRef(null, "n");
      expression.setExpression("Typed.length");
      ColumnRef count = new ColumnRef(expression);
      count.setSQL(false);
      columns.addAttribute(count);
      reader.setColumnSelection(columns, false);
      ws.addAssembly(reader);
      AssetQuerySandbox sandbox = sandbox(ws);
      Read filtered = read(sandbox, "Typed");
      Thread.sleep(20);

      assertTrue(filtered.time() > 0, "premise");
      assertEquals(filtered.time(), read(sandbox, "Reader").time(), "first");
      assertEquals(filtered.time(), read(sandbox, "Reader").time(), "kept");
   }

   @Test
   void aKeptTypedTableStillHasNoTime() throws Exception {
      Worksheet ws = new Worksheet();
      typed(ws);
      AssetQuerySandbox sandbox = sandbox(ws);
      Read first = read(sandbox, "Typed");
      Read again = read(sandbox, "Typed");

      assertSame(first.data(), again.data(), "premise: kept");
      assertEquals(DataReadTime.NONE, first.time());
      assertEquals(DataReadTime.NONE, again.time());
   }

   // the calculated field reads a typed table that a query filters
   @Test
   void aFilteredChartIsAsOldAsTheKeptTableItsFieldReads() throws Exception {
      box = open(Source.TABLE);
      Viewsheet vs = box.getViewsheet();
      Worksheet ws = vs.getBaseWorksheet();
      filterBy(ws, typed(ws), source(ws, "T2", "readtime2"));
      ExpressionRef expression = new ExpressionRef(null, "cf");
      expression.setExpression("Typed.length");
      expression.setDataType(XSchema.INTEGER);
      CalculateRef field = new CalculateRef(true);
      field.setDataRef(expression);
      field.setName("cf");
      field.setSQL(false);
      vs.addCalcField("T1", field);
      VSChartAggregateRef y = new VSChartAggregateRef();
      y.setColumnValue("cf");
      y.setDataRef(field);
      y.setFormulaValue("Max");
      ((ChartVSAssembly) vs.getAssembly(CHART)).getVSChartInfo().addYField(y);

      assertTrue(draw(box) > 0, "premise");
      TableLens kept = box.getAssetQuerySandbox()
         .getTableLens("Typed", AssetQuerySandbox.RUNTIME_MODE);
      sourceChanges();
      long changed = System.currentTimeMillis();
      executions.set(0);
      filter(box);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      long time = draw(box);

      assertTrue(executions.get() > 0, "premise: the chart's own source is read again");
      assertSame(kept, box.getAssetQuerySandbox()
         .getTableLens("Typed", AssetQuerySandbox.RUNTIME_MODE), "premise: kept");
      assertTrue(time > 0 && time < changed, time + " " + changed);
   }

   private AssetQuerySandbox sandbox(Worksheet ws) {
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", ws);
      box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry("readtime"));
      AssetQuerySandbox sandbox = new AssetQuerySandbox(ws);
      ReflectionTestUtils.setField(box, "wbox", sandbox);
      return sandbox;
   }

   private static Read read(AssetQuerySandbox sandbox, String name) throws Exception {
      return read(sandbox, name, null);
   }

   private static Read read(AssetQuerySandbox sandbox, String name, VariableTable vars)
      throws Exception
   {
      DataReadTime reads = DataReadTime.begin();

      try {
         TableLens data = sandbox.getTableLens(name, AssetQuerySandbox.RUNTIME_MODE, vars);
         data.moreRows(Integer.MAX_VALUE);
         return new Read(reads.get(), data, data.getRowCount() - 1);
      }
      finally {
         reads.endApart();
      }
   }

   // later reads run the queries again, as after the shared caches expired
   private void sourceChanges() throws Exception {
      Thread.sleep(120);
      update("insert into rt_sales values (4, 40)");
      clearCaches();
   }

   private static void select(TableAssembly table, String... names) {
      ColumnSelection columns = new ColumnSelection();

      for(String name : names) {
         columns.addAttribute(column(name));
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection(columns.clone(), true);
   }

   private static void filterBy(Worksheet ws, TableAssembly table, TableAssembly query) {
      SubQueryValue values = new SubQueryValue();
      values.setQuery(query.getName());
      values.setAttribute(query.getColumnSelection(false).getAttribute("g"));
      values.update(ws);
      AssetCondition condition = new AssetCondition();
      condition.setOperation(XCondition.ONE_OF);
      condition.setType(XSchema.INTEGER);
      condition.addValue(values);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(column("g"), condition, 0));
      table.setPreConditionList(list);
   }

   private static void assertNear(long expected, long actual, String message) {
      assertTrue(Math.abs(expected - actual) <= 30, message + ": " + expected + " " + actual);
   }

   private static void filter(ViewsheetSandbox box) {
      Condition condition = new Condition(XSchema.INTEGER);
      condition.setOperation(XCondition.GREATER_THAN);
      condition.addValue(1);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(column("g"), condition, 0));
      ((ChartVSAssembly) box.getViewsheet().getAssembly(CHART)).setPreConditionList(list);
   }

   private static void touch(ViewsheetSandbox box) {
      box.setTouchTimestamp(System.currentTimeMillis());
      box.reset(new ChangedAssemblyList());

      for(Assembly assembly : box.getViewsheet().getAssemblies()) {
         box.resetDataMap(assembly.getName());
      }

      box.clearGraph(CHART);
   }

   private static void drawAnything(ViewsheetSandbox box) throws Exception {
      try {
         box.executeView(CHART, false);
         box.getVGraphPair(CHART);
      }
      catch(MessageException ex) {
         // reported as without a footer
      }
   }

   private static long refresh(ViewsheetSandbox box) throws Exception {
      touch(box);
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

   private record Read(long time, TableLens data, int rows) {
   }

   // holds a read after its query, before its data is kept: the row limit is put back there
   private static final class HeldRead extends VariableTable {
      @Override
      public void put(String name, Object value) {
         super.put(name, value);

         if(XQuery.HINT_MAX_ROWS.equals(name) && "executeQuery".equals(StackWalker.getInstance()
            .walk(frames -> frames.skip(1).findFirst().orElseThrow().getMethodName())))
         {
            done.countDown();

            try {
               release.await(60, TimeUnit.SECONDS);
            }
            catch(InterruptedException ex) {
               Thread.currentThread().interrupt();
            }
         }
      }

      private final transient CountDownLatch done = new CountDownLatch(1);
      private final transient CountDownLatch release = new CountDownLatch(1);
   }

   private enum Source { TABLE, JOIN, CROSSTAB, TYPED, TYPED_CROSSTAB }

   private static ViewsheetSandbox open(Source kind) throws Exception {
      return open(kind, AbstractSheet.SHEET_RUNTIME_MODE);
   }

   private static ViewsheetSandbox open(Source kind, int mode) throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly source = kind == Source.TYPED || kind == Source.TYPED_CROSSTAB ? typed(ws) :
         kind == Source.JOIN ? join(ws) : source(ws, "T1", "readtime");
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", ws);
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      SourceInfo table = new SourceInfo(XSourceInfo.ASSET, null, source.getName());

      if(kind == Source.CROSSTAB || kind == Source.TYPED_CROSSTAB) {
         vs.addAssembly(crosstab(vs, table));
         table = new SourceInfo(XSourceInfo.VS_ASSEMBLY, null,
                                Assembly.TABLE_VS_BOUND + "Crosstab1");
      }

      chart.setSourceInfo(table);
      VSChartDimensionRef x = new VSChartDimensionRef(column("g"));
      x.setGroupColumnValue("g");
      x.setDataType(XSchema.INTEGER);
      String measure = table.getType() == XSourceInfo.VS_ASSEMBLY ? "g" : "id";
      VSChartAggregateRef y = new VSChartAggregateRef();
      y.setColumnValue(measure);
      y.setDataRef(column(measure));
      y.setFormulaValue(measure.equals("id") ? "Sum" : "Count");
      chart.getVSChartInfo().addXField(x);
      chart.getVSChartInfo().addYField(y);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setPixelSize(new Dimension(400, 300));
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(FooterFixtures.updated());
      vs.addAssembly(chart);
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, mode, null, false, entry("readtime"));
      ReflectionTestUtils.setField(box, "wbox", new AssetQuerySandbox(ws));
      box.resetDataMap(CHART);
      return box;
   }

   private static AssetEntry entry(String name) {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/" + name, null,
         OrganizationManager.getInstance().getCurrentOrgID());
   }

   private static TableAssembly typed(Worksheet ws) {
      EmbeddedTableAssembly typed = new EmbeddedTableAssembly(ws, "Typed");
      typed.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.INTEGER, XSchema.INTEGER },
         new Object[][] { { "g", "id" }, { 1, 10 }, { 2, 20 } }));
      ws.addAssembly(typed);
      return typed;
   }

   private static TableAssembly join(Worksheet ws) {
      TableAssembly[] tables = { source(ws, "T1", "readtime"), source(ws, "T2", "readtime2") };
      TableAssemblyOperator operator = new TableAssemblyOperator(
         "T1", column("g"), "T2", column("g"), TableAssemblyOperator.INNER_JOIN);
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J1", tables, new TableAssemblyOperator[] { operator });
      ws.addAssembly(join);
      return join;
   }

   private static CrosstabVSAssembly crosstab(Viewsheet vs, SourceInfo source) {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      crosstab.setSourceInfo(source);
      VSDimensionRef dimension = new VSDimensionRef(column("g"));
      dimension.setGroupColumnValue("g");
      VSAggregateRef aggregate = new VSAggregateRef();
      aggregate.setColumnValue("id");
      aggregate.setDataRef(column("id"));
      aggregate.setFormulaValue("Sum");
      VSCrosstabInfo info = new VSCrosstabInfo();
      info.setDesignRowHeaders(new DataRef[] { dimension });
      info.setDesignAggregates(new DataRef[] { aggregate });
      crosstab.setVSCrosstabInfo(info);
      return crosstab;
   }

   private static SQLBoundTableAssembly source(Worksheet ws, String name, String dataSource) {
      String text = "select rt_sales.g, rt_sales.id from rt_sales";
      UniformSQL sql = new UniformSQL();
      ReflectionTestUtils.invokeMethod(sql, "parse", text, 0, 4000L);
      sql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName(dataSource);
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
   private ViewsheetSandbox box;
   private ViewsheetSandbox second;
   private ViewsheetSandbox third;
   private Principal oldPrincipal;
   private volatile boolean failing;
   private volatile long delay;
   private volatile long sent;
   private final AtomicInteger executions = new AtomicInteger();

   private static final String CHART = "Chart1";
   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
}
