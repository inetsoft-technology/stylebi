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
package inetsoft.web.viewsheet.controller.chart;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.VSDataSet;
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
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.event.chart.VSChartZoomEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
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
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83179: a bar chart on VS with the named groups G = [abc, ''] and H = [XYZ, abd].
 * Since #83009 G claims the NULL and '' rows. Excluding the point G through the real
 * VSChartZoomService, sandbox and ChartVSAQuery (in-memory query on an embedded table) must
 * remove every G row, NULL rows included; it left a G bar of the NULL rows. A second exclusion
 * (H) is merged into the first by VSChartZoomService and must remove both groups. H has no
 * member that differs from a G member only in case, so the counts do not depend on whether
 * the in-memory string compare is case-sensitive.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  VSChartNamedGroupExcludeTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class VSChartNamedGroupExcludeTest {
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
      build();
   }

   @AfterEach
   void after() {
      if(box != null) {
         box.dispose();
      }

      ThreadContext.setPrincipal(oldPrincipal);
   }

   /** Exclude G: no G bar is left, the NULL rows are gone with it. */
   @Test
   void excludeGroupWithBlankMember() throws Exception {
      Map<String, Double> before = bars();
      assertEquals(6.0, before.get("G"), before.toString());

      zoom("DataGroup(VS)^VALUE:G", true);
      Map<String, Double> after = bars();
      assertFalse(after.containsKey("G"), after.toString());
      assertFalse(after.containsKey(""), after.toString());
      assertEquals(2.0, after.get("H"), after.toString());
      assertEquals(8.0, total(after), after.toString());
   }

   /** Exclude G, then H: VSChartZoomService merges both points into one exclusion. */
   @Test
   void excludeGroupThenOtherGroup() throws Exception {
      zoom("DataGroup(VS)^VALUE:G", true);
      zoom("DataGroup(VS)^VALUE:H", true);
      assertEquals(2, chart().getExcludeSelection().getPointCount());

      Map<String, Double> after = bars();
      assertFalse(after.containsKey("G"), after.toString());
      assertFalse(after.containsKey("H"), after.toString());
      assertEquals(6.0, total(after), after.toString());
   }

   /** H claims no NULL, so excluding H keeps G, NULL rows included. */
   @Test
   void excludeGroupWithoutBlankKeepsNulls() throws Exception {
      zoom("DataGroup(VS)^VALUE:H", true);
      Map<String, Double> after = bars();
      assertFalse(after.containsKey("H"), after.toString());
      assertEquals(6.0, after.get("G"), after.toString());
   }

   private void build() throws Exception {
      Object[][] data = new Object[15][];
      data[0] = new Object[] { "VS", "Sales" };
      String[] values = { "abc", "abc", "XYZ", "abc ", " abc", "", "a%c", "a_c", "O'Brien",
                          "null", "abd", null, null, null };

      for(int i = 0; i < values.length; i++) {
         data[i + 1] = new Object[] { values[i], 1.0 };
      }

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      table.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.STRING, XSchema.DOUBLE }, data));
      ws.addAssembly(table);
      vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);

      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("VS");
      dim.setDataType(XSchema.STRING);
      SNamedGroupInfo groups = new SNamedGroupInfo();
      AttributeRef gref = new AttributeRef(null, "VS");
      gref.setDataType(XSchema.STRING);
      groups.setDataRef(gref);
      groups.setGroupValue("G", Arrays.asList("abc", ""));
      groups.setGroupValue("H", Arrays.asList("XYZ", "abd"));
      dim.setNamedGroupInfo(groups);
      // as ComposerGroupColumnsService sets it: the dimension is DataGroup(VS), so the group
      // column does not hide the raw VS column the replaced conditions compare
      dim.setGroupType("0");

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setColumnValue("Sales");
      sales.setFormulaValue("Sum");
      info.addYField(sales);

      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      chart.getVSAssemblyInfo().setPixelSize(new Dimension(500, 400));
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).setVSChartInfo(info);
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "test/Bug83179", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, principal, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) vs.getAssembly("Chart1");
   }

   /** The chart's bars, label to Sum(Sales), i.e. to the number of rows behind the bar. */
   private Map<String, Double> bars() throws Exception {
      box.resetDataMap("Chart1");
      Object obj = box.getData("Chart1", true, DataMap.NORMAL);
      assertInstanceOf(VSDataSet.class, obj);
      VSDataSet data = (VSDataSet) obj;
      Map<String, Double> bars = new TreeMap<>();

      for(int r = 0; r < data.getRowCount(); r++) {
         String label = Tool.getDataString(data.getData(0, r));
         Object val = data.getData(1, r);
         bars.merge(label, val == null ? 0.0 : ((Number) val).doubleValue(), Double::sum);
      }

      return bars;
   }

   private static double total(Map<String, Double> bars) {
      return bars.values().stream().mapToDouble(Double::doubleValue).sum();
   }

   private RuntimeViewsheet rvs() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getEntry()).thenReturn(vs.getEntry());
      when(rvs.getID()).thenReturn(RID);
      return rvs;
   }

   private CoreLifecycleService lifecycle() {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      when(lifecycle.createList(anyBoolean(), any(), any(), any()))
         .thenAnswer(inv -> new ChangedAssemblyList(false));
      return lifecycle;
   }

   private ViewsheetService viewsheetService() throws Exception {
      ViewsheetService service = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = rvs();
      when(service.getViewsheet(eq(RID), any())).thenReturn(rvs);
      return service;
   }

   private void zoom(String selected, boolean exclude) throws Exception {
      // the service reads the rendered graph's data set to build the selection
      box.resetDataMap("Chart1");
      box.clearGraph("Chart1");
      assertNotNull(box.getVGraphPair("Chart1", true, null));
      VSChartZoomService service = new VSChartZoomService(lifecycle(), viewsheetService(), null);
      VSChartZoomEvent event = new VSChartZoomEvent();
      event.setChartName("Chart1");
      event.setSelected(selected);
      event.setExclude(exclude);
      service.eventHandler(RID, event, "", principal, mock(CommandDispatcher.class));
   }

   private static final String RID = "rid";
   private Principal oldPrincipal;
   private Principal principal;
   private Viewsheet vs;
   private ViewsheetSandbox box;
}
