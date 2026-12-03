/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.web.viewsheet.controller.chart;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.region.*;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.util.ThreadContext;
import inetsoft.web.graph.model.ChartTooltipModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82566. The tooltip of a point of a chart whose chart areas were created without the
 * tooltips is created from the graph pair the areas were created from, never from a new one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  VSChartTooltipServiceTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartTooltipServiceTest {
   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   @BeforeEach
   void before() throws Exception {
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(principal);
      savedThreshold = SreeEnv.getProperty(THRESHOLD);
      SreeEnv.setProperty(THRESHOLD, "0");
      build();
      ViewsheetService engine = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(engine.getViewsheet(RUNTIME_ID, principal)).thenReturn(rvs);
      service = new VSChartTooltipService(engine);
   }

   @AfterEach
   void after() {
      if(box != null) {
         box.dispose();
      }

      if(savedThreshold == null) {
         SreeEnv.remove(THRESHOLD);
      }
      else {
         SreeEnv.setProperty(THRESHOLD, savedThreshold);
      }

      ThreadContext.setPrincipal(oldPrincipal);
   }

   @Test
   void returnsTheTooltipOfTheKeyForTheVersionOfTheAreas() throws Exception {
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      ChartArea area = new ChartArea(pair, null, chartInfo(), null, true, false, CHART, true);
      assertTrue(area.isLazyTooltips());
      VisualObjectArea point = firstPoint(area);

      ChartTooltipModel model = service.getTooltip0(
         RUNTIME_ID, CHART, pair.getVersion(), point.getTipKey(), -1, principal);
      assertFalse(model.isStale());
      assertNotNull(model.getTip());
      assertTrue(model.getTip().contains("amount:"), model.getTip());

      // the same as the tooltip that is created with the area
      ChartArea eager = new ChartArea(pair, null, chartInfo(), null, true, false, CHART, false);
      VisualObjectArea eagerPoint = firstPoint(eager);
      assertEquals(eagerPoint.getToolTipString().replaceAll(ChartToolTip.ENTER, "\r\n"),
                   model.getTip());
   }

   @Test
   void aGraphThatWasReplacedIsStaleAndGivesNoTooltip() throws Exception {
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      ChartArea area = new ChartArea(pair, null, chartInfo(), null, true, false, CHART, true);
      int key = firstPoint(area).getTipKey();
      long version = pair.getVersion();

      box.clearGraph(CHART);
      VGraphPair npair = box.getVGraphPair(CHART, true, null);
      assertNotSame(pair, npair);

      ChartTooltipModel model = service.getTooltip0(RUNTIME_ID, CHART, version, key, -1, principal);
      assertTrue(model.isStale());
      assertNull(model.getTip());
      assertSame(npair, box.peekVGraphPair(CHART), "the new pair was not replaced");

      // the key means nothing for the new graph, but the version is right now
      model = service.getTooltip0(RUNTIME_ID, CHART, npair.getVersion(), key, -1, principal);
      assertFalse(model.isStale());
   }

   @Test
   void noGraphGivesNoTooltipAndDoesNotCreateOne() throws Exception {
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      ChartArea area = new ChartArea(pair, null, chartInfo(), null, true, false, CHART, true);
      int key = firstPoint(area).getTipKey();
      box.clearGraph(CHART);
      assertNull(box.peekVGraphPair(CHART));

      ChartTooltipModel model = service.getTooltip0(
         RUNTIME_ID, CHART, pair.getVersion(), key, -1, principal);
      assertNull(model.getTip());
      assertFalse(model.isStale());
      assertNull(box.peekVGraphPair(CHART), "the tooltip request must not build the graph");
   }

   @Test
   void unknownChartGivesNoTooltip() throws Exception {
      ChartTooltipModel model = service.getTooltip0(RUNTIME_ID, "NoSuchChart", 1, 0, -1, principal);
      assertNull(model.getTip());
      assertFalse(model.isStale());
   }

   private ChartInfo chartInfo() {
      return ((ChartVSAssembly) vs.getAssembly(CHART)).getVSChartInfo();
   }

   private static VisualObjectArea firstPoint(ChartArea area) {
      for(DefaultArea a : area.getPlotArea().getAllAreas()) {
         if(a instanceof VisualObjectArea) {
            return (VisualObjectArea) a;
         }
      }

      throw new AssertionError("no point");
   }

   private void build() throws Exception {
      Object[][] data = new Object[7][];
      data[0] = new Object[] { "amount", "price" };

      for(int r = 1; r <= 6; r++) {
         data[r] = new Object[] { r * 10.0, 100.0 - r * 3.5 };
      }

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      table.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.DOUBLE, XSchema.DOUBLE }, data));
      ws.addAssembly(table);
      vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_POINT);
      info.addXField(detail("amount"));
      info.addYField(detail("price"));

      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      chart.getVSAssemblyInfo().setPixelSize(new Dimension(540, 300));
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).setVSChartInfo(info);
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "test/Bug82566Service", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, principal, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private static VSChartAggregateRef detail(String col) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(col);
      ref.setFormulaValue("none");
      return ref;
   }

   private static final String CHART = "Chart1";
   private static final String RUNTIME_ID = "rid";
   private static final String THRESHOLD = "graph.tooltip.lazy.threshold";
   private Principal oldPrincipal;
   private Principal principal;
   private String savedThreshold;
   private Viewsheet vs;
   private ViewsheetSandbox box;
   private VSChartTooltipService service;
}
