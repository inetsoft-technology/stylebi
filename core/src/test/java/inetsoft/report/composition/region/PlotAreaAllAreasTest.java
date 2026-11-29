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
package inetsoft.report.composition.region;

import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.VGraphPair;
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
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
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
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82542. The chart-areas request builds the plot area's child areas (one per point,
 * each with its tooltip) in {@code ChartArea}'s constructor; {@code GraphBuilder} must reuse
 * them through {@link GridContainerArea#getAllAreas()} instead of building them again.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PlotAreaAllAreasTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PlotAreaAllAreasTest {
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
   void before() {
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(principal);
   }

   @AfterEach
   void after() {
      if(box != null) {
         box.dispose();
      }

      ThreadContext.setPrincipal(oldPrincipal);
   }

   @Test
   void plotAreaChildAreasAreBuiltOncePerAreasRequest() throws Exception {
      build();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(CHART);
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      assertTrue(pair.isCompleted());
      assertNotNull(pair.getRealSizeVGraph());

      // as VSChartAreasService.refreshChartAreasModel0 builds it
      ChartArea chartArea = new ChartArea(pair, null, chart.getVSChartInfo(), null, true,
                                          false, CHART);
      PlotArea plot = chartArea.getPlotArea();
      DefaultArea[] original = plot.getOriginalAreas();
      DefaultArea[] all = plot.getAllAreas();
      long points = java.util.Arrays.stream(original)
         .filter(a -> a instanceof VisualObjectArea).count();
      assertEquals(ROWS, points, "one area per detail row");

      assertEquals(original.length, all.length);

      for(int i = 0; i < original.length; i++) {
         assertSame(original[i], all[i], "plot area " + i + " was built again");
      }

      // the regions GraphBuilder sends to the client come from the same areas
      VSChartModel model = new VSChartModel(chart, rvs());
      model = (VSChartModel) new GraphBuilder(chart, chart.getVSChartInfo(), chartArea,
                                              chart.getChartDescriptor(), model).build();
      List<ChartRegion> regions = model.getPlot().regions().orElse(List.of());
      long withRegions = java.util.Arrays.stream(original)
         .filter(a -> a.getRegions() != null).count();
      assertEquals(withRegions, regions.size());
      assertTrue(regions.size() >= ROWS);
   }

   private void build() throws Exception {
      Object[][] data = new Object[ROWS + 1][];
      data[0] = new Object[] { "amount", "price" };

      for(int r = 1; r <= ROWS; r++) {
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
                                        AssetEntry.Type.VIEWSHEET, "test/Bug82542", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, principal, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   // a measure with no aggregation: one point per row, as in a detail scatter
   private static VSChartAggregateRef detail(String col) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(col);
      ref.setFormulaValue("none");
      return ref;
   }

   private RuntimeViewsheet rvs() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getEntry()).thenReturn(vs.getEntry());
      when(rvs.getID()).thenReturn("rid");
      return rvs;
   }

   private static final String CHART = "Chart1";
   private static final int ROWS = 10;
   private Principal oldPrincipal;
   private Principal principal;
   private Viewsheet vs;
   private ViewsheetSandbox box;
}
