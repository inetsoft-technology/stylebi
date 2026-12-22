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
import inetsoft.mv.MVManager;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadContext;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.pool.PoolConfig;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.*;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A chart whose title expression fails, rich or plain: after a data reset every graph build
 * (an image tile) and every chart areas request fails, whatever their order and however many
 * there are. None of them turns into "No data is available" once the chart's data types were
 * read once.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  ChartTitleFailureEveryRequestTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartTitleFailureEveryRequestTest {
   @Configuration
   static class TestConfig {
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
   }

   @BeforeEach
   void setUp() throws Exception {
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(principal);
      box = sandbox();
   }

   @AfterEach
   void tearDown() throws InterruptedException {
      try {
         if(executor != null) {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS),
                       "the test's request threads ended");
         }
      }
      finally {
         executor = null;
         ThreadContext.setPrincipal(oldPrincipal);
         SreeEnv.remove(PoolConfig.ENABLED);
         AssetDataCache.getCache().clearCache();
      }
   }

   /**
    * Image tiles first, then the chart areas, as after a selection change.
    */
   @ParameterizedTest(name = "rich title {0}")
   @ValueSource(booleans = { true, false })
   void everyBuildFailsWhenTilesComeFirst(boolean rich) throws Exception {
      failingTitle(rich);
      reset();

      assertTileFails(1);
      assertTileFails(2);
      assertAreasFail(3);
      assertTileFails(4);
      assertAreasFail(5);
   }

   /**
    * Chart areas requests only, e.g. open and then a resize or an enlarge.
    */
   @ParameterizedTest(name = "rich title {0}")
   @ValueSource(booleans = { true, false })
   void everyChartAreasRequestFails(boolean rich) throws Exception {
      failingTitle(rich);
      reset();

      for(int i = 1; i <= 4; i++) {
         assertAreasFail(i);
      }
   }

   /**
    * Every data type of the chart fails on every read, and none is cached.
    */
   @Test
   void everyDataTypeFailsAndNoneIsCached() throws Exception {
      failingTitle(true);
      reset();

      for(int type : new int[] { DataMap.NORMAL, DataMap.ZOOM, DataMap.BINDING,
                                 DataMap.NO_FILTER })
      {
         for(int i = 1; i <= 2; i++) {
            assertThrows(ScriptException.class, () -> box.getData(CHART, true, type),
                         "type " + type + " read " + i);
         }
      }

      assertTrue(dmap().getTypes(CHART).isEmpty(), "cached: " + dmap().getTypes(CHART));
   }

   /**
    * Once the title works again the chart is drawn, with no reset in between.
    */
   @Test
   void chartIsDrawnOnceTheTitleWorksWithoutAReset() throws Exception {
      failingTitle(true);
      reset();

      for(int i = 1; i <= 3; i++) {
         assertTileFails(i);
      }

      box.getVariableTable().put("region", "north");

      Areas areas = refreshChartAreas();
      assertNull(areas.failure, "no failure");
      assertFalse(areas.command.invalid());
      assertFalse(areas.command.noData());
      assertTrue(areas.command.completed());
      assertTrue(tile().isPlotted());
   }

   /**
    * Unchanged: the empty zoom data of an unbrushed chart is still cached.
    */
   @Test
   void emptyZoomDataOfAWorkingChartIsStillCached() throws Exception {
      failingTitle(true);
      box.getVariableTable().put("region", "north");
      reset();

      assertTrue(tile().isPlotted());
      assertEquals("__null__", dmap().get(CHART, DataMap.ZOOM));
      assertNotNull(dmap().get(CHART, DataMap.NORMAL));
   }

   /**
    * Several request threads, each sending a tile and then the chart areas three times: every
    * one fails, whichever build it runs or waits on.
    */
   @Test
   void concurrentRequestsAllFail() throws Exception {
      failingTitle(true);
      reset();
      int threads = 3;
      executor = Executors.newFixedThreadPool(threads);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<List<String>>> results = new ArrayList<>();

      for(int t = 0; t < threads; t++) {
         results.add(executor.submit(() -> requests(start)));
      }

      start.countDown();
      List<String> unexpected = new ArrayList<>();

      for(Future<List<String>> result : results) {
         unexpected.addAll(result.get(60, TimeUnit.SECONDS));
      }

      assertTrue(unexpected.isEmpty(), "requests that did not fail: " + unexpected);
   }

   // a thread's tile and areas requests, returns those that did not fail
   private List<String> requests(CountDownLatch start) throws Exception {
      ThreadContext.setPrincipal(principal);
      List<String> unexpected = new ArrayList<>();

      try {
         start.await();

         for(int i = 1; i <= 3; i++) {
            try {
               VGraphPair pair = lockedTile();

               // a tile that waited on a failing build gets the failed pair
               if(pair == null || !pair.isFailed()) {
                  unexpected.add("tile " + i + ": " + describe(pair));
               }
            }
            catch(ScriptException ignore) {
               // the tile ran a failing build
            }

            Areas areas = refreshChartAreas();

            if(!(areas.failure instanceof MessageException) || !areas.command.invalid()) {
               unexpected.add("areas " + i + ": " + areas);
            }
         }
      }
      finally {
         ThreadContext.setPrincipal(null);
      }

      return unexpected;
   }

   private void assertTileFails(int request) {
      assertThrows(ScriptException.class, this::tile, "request " + request);
   }

   private void assertAreasFail(int request) throws Exception {
      Areas areas = refreshChartAreas();
      assertInstanceOf(MessageException.class, areas.failure, "request " + request + ": " + areas);
      assertTrue(areas.command.invalid(), "request " + request + ": " + areas);
      assertFalse(areas.command.noData(), "request " + request + ": " + areas);
   }

   // as a data change does
   private void reset() {
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
   }

   // the call of an image tile request
   private VGraphPair tile() throws Exception {
      return box.getVGraphPair(CHART, false, null);
   }

   private VGraphPair lockedTile() throws Exception {
      box.lockRead();

      try {
         return tile();
      }
      finally {
         box.unlockRead();
      }
   }

   private static String describe(VGraphPair pair) {
      return pair == null ? "null" : "completed=" + pair.isCompleted() + " failed=" +
         pair.isFailed() + " plotted=" + pair.isPlotted();
   }

   record Areas(Throwable failure, SetChartAreasCommand command) {
      @Override
      public String toString() {
         return "failure=" + failure + " invalid=" + command.invalid() + " noData=" +
            command.noData() + " completed=" + command.completed();
      }
   }

   private Areas refreshChartAreas() throws Exception {
      return refreshChartAreas(box, principal);
   }

   // the real chart areas service, as a chart areas request runs it
   static Areas refreshChartAreas(ViewsheetSandbox box, Principal principal) throws Exception {
      String id = "rvs-title-failure";
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(box.getViewsheet());
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getID()).thenReturn(id);
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(Mockito.eq(id), Mockito.any())).thenReturn(rvs);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      VSChartEvent event = new VSChartEvent();
      event.setChartName(CHART);

      Method refresh = VSChartAreasService.class.getDeclaredMethod(
         "refreshChartAreasModel0", String.class, VSChartEvent.class, CommandDispatcher.class,
         Principal.class);
      refresh.setAccessible(true);
      Throwable failure = null;

      try {
         refresh.invoke(new VSChartAreasService(engine), id, event, dispatcher, principal);
      }
      catch(InvocationTargetException ex) {
         failure = ex.getCause();
      }

      ArgumentCaptor<ViewsheetCommand> command = ArgumentCaptor.forClass(ViewsheetCommand.class);
      Mockito.verify(dispatcher, Mockito.atLeast(0))
         .sendCommand(Mockito.eq(CHART), command.capture());
      SetChartAreasCommand areas = command.getAllValues().stream()
         .filter(SetChartAreasCommand.class::isInstance)
         .map(SetChartAreasCommand.class::cast)
         .reduce((a, b) -> b)
         .orElse(null);
      assertNotNull(areas, "the chart areas are sent, failure: " + failure);
      return new Areas(failure, areas);
   }

   private DataMap dmap() throws Exception {
      Field f = ViewsheetSandbox.class.getDeclaredField("dmap");
      f.setAccessible(true);
      return (DataMap) f.get(box);
   }

   private void failingTitle(boolean rich) {
      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) box.getViewsheet().getAssembly(CHART).getInfo();

      if(rich) {
         RichTitle title = new RichTitle();
         title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(0, 0);
         cell.getRuns().add(new TextRun("r1", "Revenue "));
         cell.getRuns().add(new TextRun("r2", REGION_TITLE));
         title.getCells().add(cell);
         info.setRichTitle(title);
      }
      else {
         info.setRichTitle(null);
         info.setTitleValue(REGION_TITLE);
      }
   }

   // a bar chart of Sum(id) by b over an embedded table, 3 groups
   private static ViewsheetSandbox sandbox() throws Exception {
      Worksheet ws = new Worksheet();
      int rows = 20;
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "id", "b" };

      for(int i = 1; i <= rows; i++) {
         data[i] = new Object[] { i, i % 3 };
      }

      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "S");
      table.setEmbeddedData(
         new XEmbeddedTable(new String[] { XSchema.INTEGER, XSchema.INTEGER }, data));
      ws.addAssembly(table);

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);

      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "S"));
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "b")));
      dim.setGroupColumnValue("b");
      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("id");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         "test/ChartTitleFailureEveryRequestTest", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                  false, entry);
      Field wbox = ViewsheetSandbox.class.getDeclaredField("wbox");
      wbox.setAccessible(true);
      wbox.set(box, new AssetQuerySandbox(ws));
      return box;
   }

   private ViewsheetSandbox box;
   private ExecutorService executor;
   private Principal oldPrincipal;
   private static volatile Principal principal;

   private static final String CHART = "Chart1";
   // fails while the region parameter is unset
   private static final String REGION_TITLE = "='in ' + parameter.region.toUpperCase()";
}
