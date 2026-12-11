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
package inetsoft.report.composition.region;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.VGraphPair;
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
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.util.ThreadContext;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82566. A chart with more points than graph.tooltip.lazy.threshold is created without the
 * tooltip of every point (the regions carry a tip key instead), and the tooltip of a point is
 * created from the graph pair when the point is hovered. Below the threshold nothing changes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PlotAreaLazyTooltipTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PlotAreaLazyTooltipTest {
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
      savedThreshold = SreeEnv.getProperty(THRESHOLD);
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
   void thresholdDecidesWhetherTheTooltipsAreLeftOut() throws Exception {
      scatter(10);
      VGraphPair pair = pair();

      // lazy when there are MORE visual objects than the threshold
      assertTrue(area(pair, true, "9").isLazyTooltips());
      assertFalse(area(pair, true, "10").isLazyTooltips());
      assertFalse(area(pair, true, "11").isLazyTooltips());
      // 0 is always, a negative value never
      assertTrue(area(pair, true, "0").isLazyTooltips());
      assertFalse(area(pair, true, "-1").isLazyTooltips());
      // not a number: the shipped default (50000) is used
      assertFalse(area(pair, true, "abc").isLazyTooltips());
      assertFalse(area(pair, true, null).isLazyTooltips());
      // only the chart areas request of the viewsheet opts in
      assertFalse(area(pair, false, "0").isLazyTooltips());
   }

   @Test
   void tooltipsOffOrContourStayWithTheAreas() throws Exception {
      scatter(10);
      chart.getVSChartInfo().setTooltipVisible(false);
      assertFalse(area(pair(), true, "0").isLazyTooltips(),
                  "there is no tooltip to leave out when the tooltips are off");
   }

   @Test
   void belowTheThresholdTheAreasAndTheCommandAreUnchanged() throws Exception {
      scatter(10);
      VGraphPair pair = pair();
      ChartArea old = area(pair, false, "50000");
      ChartArea flagged = area(pair, true, "50000");
      assertFalse(flagged.isLazyTooltips());

      VSChartModel m1 = model(old);
      VSChartModel m2 = model(flagged);
      assertEquals(m1.getStringDictionary(), m2.getStringDictionary());
      assertTrue(m1.getStringDictionary().stream().anyMatch(s -> s != null && s.contains("amount:")),
                 "the tooltips are in the dictionary");
      ObjectMapper mapper = mapper();
      String json = mapper.writeValueAsString(m1.getPlot());
      assertEquals(json, mapper.writeValueAsString(m2.getPlot()));
      assertFalse(json.contains("tipKey"));
      assertFalse(json.contains("tipSub"));

      // the new command fields are not written when they are not needed
      String command = mapper.writeValueAsString(command(m2, flagged, pair));
      assertFalse(command.contains("tipVersion"));
      assertFalse(command.contains("lazyTips"));
      assertTrue(command.contains("\"stringDictionary\""));
   }

   @Test
   void aboveTheThresholdTheRegionsCarryAKeyInsteadOfATooltip() throws Exception {
      scatter(10);
      VGraphPair pair = pair();
      ChartArea lazy = area(pair, true, "5");
      assertTrue(lazy.isLazyTooltips());
      VSChartModel model = model(lazy);
      List<ChartRegion> regions = model.getPlot().regions().orElse(List.of());
      assertTrue(regions.size() >= 10);
      List<ChartRegion> points = new ArrayList<>();

      for(ChartRegion region : regions) {
         if(region.tipKey() != null) {
            points.add(region);
            assertEquals(-1, region.tipIdx());
         }
      }

      assertEquals(10, points.size(), "a key for every point");
      assertEquals(10, points.stream().map(ChartRegion::tipKey).distinct().count());
      assertTrue(model.getStringDictionary().stream()
                    .noneMatch(s -> s != null && s.contains("&nbsp;")),
                 "the tooltips are not in the dictionary: " + model.getStringDictionary());

      ObjectMapper mapper = mapper();
      String command = mapper.writeValueAsString(command(model, lazy, pair));
      assertTrue(command.contains("\"tipVersion\":" + pair.getVersion()), command);
      assertTrue(command.contains("\"lazyTips\":true"));
   }

   @Test
   void tooltipOfAPointEqualsTheOneCreatedWithTheArea() throws Exception {
      scatter(12);
      assertLazyEqualsEager(pair());
   }

   @Test
   void combinedTooltipEqualsTheOneCreatedWithTheArea() throws Exception {
      facetLines();
      chart.getVSChartInfo().setChartType(GraphTypes.CHART_LINE);
      chart.getVSChartInfo().setCombinedToolTip(true);
      assertLazyEqualsEager(pair());
   }

   @Test
   void customTemplateEqualsTheOneCreatedWithTheArea() throws Exception {
      scatter(8);
      chart.getVSChartInfo().setToolTip("|{0} and {1}|");
      assertLazyEqualsEager(pair());
   }

   @Test
   void valueLabelTooltipEqualsTheOneCreatedWithTheArea() throws Exception {
      scatter(8);
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).getChartDescriptor()
         .getPlotDescriptor().setValuesVisible(true);
      VGraphPair pair = pair();
      ChartArea lazy = area(pair, true, "0");
      assertTrue(lazy.getPlotArea().getAllAreas().length > 8, "there are value labels");
      assertTrue(java.util.Arrays.stream(lazy.getPlotArea().getAllAreas())
                    .anyMatch(a -> a instanceof TextArea && ((TextArea) a).getTipSub() != null),
                 "the value labels have a key too");
      assertLazyEqualsEager(pair);
   }

   @Test
   void stackedBarTooltipEqualsTheOneCreatedWithTheArea() throws Exception {
      Object[][] data = new Object[7][];
      data[0] = new Object[] { "cat", "series", "amount" };
      int row = 1;

      for(String cat : new String[] { "a", "b", "c" }) {
         for(String s : new String[] { "x", "y" }) {
            data[row++] = new Object[] { cat, s, row * 10.0 };
         }
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR_STACK);
      info.addXField(dim("cat"));
      info.addYField(agg("amount", "sum"));
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dim("series"));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      info.setColorField(color);
      build(new String[] { XSchema.STRING, XSchema.STRING, XSchema.DOUBLE }, data, info);
      assertLazyEqualsEager(pair());
   }

   @Test
   void facetWithLinesTooltipEqualsTheOneCreatedWithTheArea() throws Exception {
      facetLines();
      assertLazyEqualsEager(pair());
   }

   /**
    * The line index of the points of a facet chart with lines depends on how many lines were
    * created before the facet, so the lines of the facets must be created one facet at a time,
    * as before.
    */
   @Test
   void facetChartWithLinesBelowTheThresholdKeepsTheLineIndexes() throws Exception {
      facetLines();
      VGraphPair pair = pair();
      List<Integer> expected = lineIndexes(area(pair, false, "50000"));
      List<Integer> actual = lineIndexes(area(pair, true, "50000"));
      assertEquals(expected, actual);
      assertTrue(expected.contains(-1) && expected.stream().anyMatch(i -> i >= 0),
                 "the first facets do not have the line indexes yet, the last do: " + expected);

      // and the same when the tooltips are left out
      assertEquals(expected, lineIndexes(area(pair, true, "0")));
   }

   @Test
   void tooSmallAreasHaveNoKeyAsTheyHaveNoTooltip() throws Exception {
      int count = 600;
      Object[][] data = new Object[count + 1][];
      data[0] = new Object[] { "cat", "amount" };

      for(int i = 1; i <= count; i++) {
         data[i] = new Object[] { "c" + i, i * 1.0 };
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim("cat"));
      info.addYField(agg("amount", "sum"));
      build(new String[] { XSchema.STRING, XSchema.DOUBLE }, data, info);
      VGraphPair pair = pair();
      ChartArea lazy = area(pair, true, "0");
      assertTrue(lazy.isLazyTooltips());
      ChartArea eager = area(pair, false, "0");

      VSChartModel lazyModel = model(lazy);
      VSChartModel eagerModel = model(eager);
      List<ChartRegion> lazyRegions = lazyModel.getPlot().regions().orElse(List.of());
      List<ChartRegion> eagerRegions = eagerModel.getPlot().regions().orElse(List.of());
      assertEquals(eagerRegions.size(), lazyRegions.size());
      int small = 0;

      for(int i = 0; i < eagerRegions.size(); i++) {
         ChartRegion eagerRegion = eagerRegions.get(i);
         ChartRegion lazyRegion = lazyRegions.get(i);

         if(lazyRegion.tipKey() == null) {
            // no tooltip then, and none now
            small++;
            assertEquals(eagerModel.getStringDictionary().get(eagerRegion.tipIdx()),
                         lazyModel.getStringDictionary().get(lazyRegion.tipIdx()));
         }
         else {
            assertEquals(-1, lazyRegion.tipIdx());
         }
      }

      assertTrue(small > 0, "bars that are too narrow have no tooltip");
   }

   @Test
   void peekNeverCreatesOrReplacesTheGraphPair() throws Exception {
      scatter(5);
      assertNull(box.peekVGraphPair("NoSuchChart"));
      VGraphPair pair = pair();
      assertSame(pair, box.peekVGraphPair(CHART));
      assertSame(pair, box.peekVGraphPair(CHART));
      long version = pair.getVersion();

      box.clearGraph(CHART);
      assertNull(box.peekVGraphPair(CHART), "peek does not create a pair");
      assertNull(box.peekVGraphPair(CHART));

      VGraphPair npair = pair();
      assertNotSame(pair, npair);
      assertNotEquals(version, npair.getVersion());
      assertSame(npair, box.peekVGraphPair(CHART));
   }

   @Test
   void pairAnswersTheTooltipOfAKeyAndNothingForAnUnknownKey() throws Exception {
      scatter(5);
      VGraphPair pair = pair();
      ChartArea lazy = area(pair, true, "0");
      InteractiveArea first = points(lazy).get(0);
      VSChartInfo info = chart.getVSChartInfo();
      String tip = pair.getLazyToolTip(info, CHART, first.getTipKey(), -1);
      assertNotNull(tip);
      assertTrue(tip.contains("amount:"), tip);
      assertNull(pair.getLazyToolTip(info, CHART, 100000, -1));
      assertNull(pair.getLazyToolTip(info, CHART, -1, -1));
      // not a value label
      assertNull(pair.getLazyToolTip(info, CHART, first.getTipKey(), 3));
   }

   private void assertLazyEqualsEager(VGraphPair pair) {
      VSChartInfo info = chart.getVSChartInfo();
      ChartArea eager = area(pair, false, "0");
      ChartArea lazy = area(pair, true, "0");
      assertFalse(eager.isLazyTooltips());
      assertTrue(lazy.isLazyTooltips());
      List<InteractiveArea> eagerAreas = points(eager);
      List<InteractiveArea> lazyAreas = points(lazy);
      assertFalse(eagerAreas.isEmpty());
      assertEquals(eagerAreas.size(), lazyAreas.size());
      int withTooltip = 0;

      for(int i = 0; i < eagerAreas.size(); i++) {
         InteractiveArea larea = lazyAreas.get(i);
         assertNotNull(larea.getTipKey(), "area " + i + " has no key");
         String expected = eagerAreas.get(i).getToolTipString()
            .replaceAll(ChartToolTip.ENTER, "\r\n");
         String actual = pair.getLazyToolTip(
            info, CHART, larea.getTipKey(), larea.getTipSub() == null ? -1 : larea.getTipSub());
         assertEquals(expected, actual, "tooltip of area " + i);

         if(!expected.isEmpty()) {
            withTooltip++;
         }
      }

      assertTrue(withTooltip > 0, "there are tooltips to compare");
   }

   private static List<InteractiveArea> points(ChartArea area) {
      List<InteractiveArea> list = new ArrayList<>();

      for(DefaultArea a : area.getPlotArea().getAllAreas()) {
         if(a instanceof VisualObjectArea || a instanceof TextArea) {
            list.add((InteractiveArea) a);
         }
      }

      return list;
   }

   private static List<Integer> lineIndexes(ChartArea area) {
      List<Integer> list = new ArrayList<>();

      for(DefaultArea a : area.getPlotArea().getAllAreas()) {
         if(a instanceof VisualObjectArea) {
            list.add(((VisualObjectArea) a).getLineIndex());
         }
      }

      return list;
   }

   private ChartArea area(VGraphPair pair, boolean lazyTooltip, String threshold) {
      if(threshold == null) {
         SreeEnv.remove(THRESHOLD);
      }
      else {
         SreeEnv.setProperty(THRESHOLD, threshold);
      }

      return new ChartArea(pair, null, chart.getVSChartInfo(), null, true, false, CHART,
                           lazyTooltip);
   }

   private VGraphPair pair() throws Exception {
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      assertTrue(pair.isCompleted());
      assertNotNull(pair.getRealSizeVGraph());
      return pair;
   }

   private VSChartModel model(ChartArea area) {
      VSChartModel model = new VSChartModel(chart, rvs());
      return (VSChartModel) new GraphBuilder(chart, chart.getVSChartInfo(), area,
                                             chart.getChartDescriptor(), model).build();
   }

   private SetChartAreasCommand command(VSChartModel model, ChartArea area, VGraphPair pair) {
      boolean lazy = area.isLazyTooltips();
      return SetChartAreasCommand.builder()
         .invalid(false).verticallyResizable(false).horizontallyResizable(false)
         .maxHorizontalResize(1).maxVerticalResize(1)
         .plot(model.getPlot())
         .stringDictionary(model.getStringDictionary())
         .regionMetaDictionary(model.getRegionMetaDictionary())
         .legendOption(0)
         .initialWidthRatio(1).initialHeightRatio(1).widthRatio(1).heightRatio(1)
         .resized(false).changedByScript(false).completed(true).noData(false)
         .tipVersion(lazy ? pair.getVersion() : null)
         .lazyTips(lazy ? Boolean.TRUE : null)
         .build();
   }

   // a measure with no aggregation: one point per row, as in a detail scatter
   private void scatter(int rows) throws Exception {
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "amount", "price" };

      for(int r = 1; r <= rows; r++) {
         data[r] = new Object[] { r * 10.0, 100.0 - r * 3.5 };
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_POINT);
      info.addXField(agg("amount", "none"));
      info.addYField(agg("price", "none"));
      build(new String[] { XSchema.DOUBLE, XSchema.DOUBLE }, data, info);
   }

   // 3 facets (region) of 2 lines (series) of 3 points
   private void facetLines() throws Exception {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "region", "month", "series", "amount" });
      double v = 1;

      for(String region : new String[] { "East", "West", "North" }) {
         for(String month : new String[] { "Jan", "Feb", "Mar" }) {
            for(String series : new String[] { "A", "B" }) {
               rows.add(new Object[] { region, month, series, v++ * 10.5 });
            }
         }
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_LINE);
      info.addXField(dim("region"));
      info.addXField(dim("month"));
      info.addYField(agg("amount", "sum"));
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dim("series"));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      info.setColorField(color);
      build(new String[] { XSchema.STRING, XSchema.STRING, XSchema.STRING, XSchema.DOUBLE },
            rows.toArray(new Object[0][]), info);
   }

   private void build(String[] types, Object[][] data, VSChartInfo info) throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      table.setEmbeddedData(new XEmbeddedTable(types, data));
      ws.addAssembly(table);
      vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);

      chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      chart.getVSAssemblyInfo().setPixelSize(new Dimension(540, 300));
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).setVSChartInfo(info);
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "test/Bug82566", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, principal, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private static VSChartAggregateRef agg(String col, String formula) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(col);
      ref.setFormulaValue(formula);
      return ref;
   }

   private static VSChartDimensionRef dim(String col) {
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setGroupColumnValue(col);
      ref.setDataType(XSchema.STRING);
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

   private static ObjectMapper mapper() {
      return new ObjectMapper().registerModule(new Jdk8Module())
         .registerModule(new ThirdPartySupportModule());
   }

   private static final String CHART = "Chart1";
   private static final String THRESHOLD = "graph.tooltip.lazy.threshold";
   private Principal oldPrincipal;
   private Principal principal;
   private String savedThreshold;
   private Viewsheet vs;
   private ChartVSAssembly chart;
   private ViewsheetSandbox box;
}
