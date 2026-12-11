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
package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.EGraph;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.LogScale;
import inetsoft.graph.scale.Scale;
import inetsoft.mv.MVManager;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.DistributedTableCacheStore;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Plugins;
import inetsoft.util.ThreadContext;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.script.graal.pool.PoolConfig;
import inetsoft.web.wiz.model.ChartFormatRequest;
import inetsoft.web.wiz.model.CreateViewsheetResult;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.awt.Color;
import java.lang.reflect.*;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83836: {@code set_chart_format} accepted {@code yAxisMin/Max/Increment/Logarithmic} with no
 * warning, yet the re-rendered chart kept its auto scale.
 *
 * <p>The mock-based {@link WizAutoBindingServiceSetChartFormatTest} cannot see this class of bug (it
 * only checks that some descriptor received the write). This test runs {@code setChartFormat}
 * against a real chart in a real {@link ViewsheetSandbox}, renders it first (as a Wiz chart always is
 * before it is formatted), re-renders the way {@code WizVsService.executeAndExtract} does
 * (resetDataMap + clearGraph + executeView) and reads the scale the renderer built.
 *
 * <p>The axis the cause varies with: separated vs shared graph (which descriptor the renderer reads),
 * primary vs secondary Y, measure on the Y shelf vs the X shelf (horizontal bar), and the stale
 * runtime copy of the descriptor that exists after the first render.
 */
@Tag("core")
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  WizAutoBindingServiceSetChartFormatScaleRenderTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
class WizAutoBindingServiceSetChartFormatScaleRenderTest {
   private static final String DB = "memory:bug83836axis";
   private static final String CHART = "C1";
   private static final String STATE = "STATE";
   private static final String SUM = "Sum(NUM)";
   private static final String MAX = "Max(NUM)";

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster, eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = derby();
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public XRepository xRepository() {
         return mock(XRepository.class);
      }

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

      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XRepository dataService = mock(XRepository.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);
               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table st");
         }
         catch(Exception ignore) {
         }

         stmt.executeUpdate("create table st (state varchar(10), num int)");
         String[][] rows = { { "AZ", "1" }, { "CA", "51" }, { "CO", "2" }, { "MA", "3" },
                             { "NY", "40" }, { "TX", "30" }, { "WA", "20" } };

         for(String[] row : rows) {
            stmt.executeUpdate("insert into st values ('" + row[0] + "', " + row[1] + ")");
         }
      }
   }

   @BeforeEach
   void setUp() {
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      AssetDataCache.getCache().clearCache();
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove(PoolConfig.ENABLED);

      AssetDataCache.getCache().clearCache();
   }

   // ── scale reaches the renderer ───────────────────────────────────────────────────────────────

   @Test
   void separatedChartRendersTheRequestedScale() throws Exception {
      build(true, false, false);
      ChartFormatRequest request = scale(1000.0, 3000.0, 500.0);

      CreateViewsheetResult result = service.setChartFormat(request, null);

      assertNull(result.getWarnings(), "a scale that reached the measure axis is not reported");
      assertLinear(rerender(SUM), 1000, 3000, 500);
   }

   @Test
   void sharedChartRendersTheRequestedScale() throws Exception {
      build(false, false, false);

      CreateViewsheetResult result = service.setChartFormat(scale(1000.0, 3000.0, 500.0), null);

      assertNull(result.getWarnings());
      assertLinear(rerender(SUM), 1000, 3000, 500);
   }

   @Test
   void horizontalChartAppliesTheScaleToTheMeasureOnTheXShelf() throws Exception {
      build(true, true, false);

      CreateViewsheetResult result = service.setChartFormat(scale(1000.0, 3000.0, 500.0), null);

      assertNull(result.getWarnings());
      assertLinear(rerender(SUM), 1000, 3000, 500);
   }

   @Test
   void logarithmicScaleIsRendered() throws Exception {
      build(true, false, false);
      ChartFormatRequest request = scale(1.0, 1000.0, null);
      request.setYAxisLogarithmic(true);

      service.setChartFormat(request, null);

      assertInstanceOf(LogScale.class, rerender(SUM));
   }

   @Test
   void secondaryYChartAppliesTheScaleToBothMeasuresOfASharedGraph() throws Exception {
      // A secondary-Y (dual-axis) chart is the only kind WizVsService builds as a SHARED graph.
      build(false, false, true);

      CreateViewsheetResult result = service.setChartFormat(scale(1000.0, 3000.0, 500.0), null);

      assertNull(result.getWarnings());
      assertLinear(rerender(SUM), 1000, 3000, 500);

      // The secondary scale is a SecondaryScale slaved to the primary one's ticks, so it carries no
      // increment of its own: assert the range it draws and the descriptor it is built from.
      LinearScale second = assertInstanceOf(LinearScale.class, scaleOf(MAX));
      assertEquals(1000.0, second.getMin(), 1e-9, "secondary min");
      assertEquals(3000.0, second.getMax(), 1e-9, "secondary max");
      AxisDescriptor y2 = chart.getVSChartInfo().getAxisDescriptor2();
      assertEquals(1000.0, y2.getMinimum().doubleValue(), 1e-9);
      assertEquals(3000.0, y2.getMaximum().doubleValue(), 1e-9);
      assertEquals(500.0, y2.getIncrement().doubleValue(), 1e-9);
   }

   @Test
   void aPartialScaleKeepsTheValuesTheCallerDidNotSend() throws Exception {
      build(true, false, false);
      service.setChartFormat(scale(1000.0, 3000.0, 500.0), null);
      rerender(SUM);

      ChartFormatRequest request = new ChartFormatRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(CHART);
      request.setYAxisMax(4000.0);
      service.setChartFormat(request, null);

      assertLinear(rerender(SUM), 1000, 4000, 500);
   }

   // ── axis color is the same kind of write ─────────────────────────────────────────────────────

   @Test
   void separatedChartRendersTheYAxisColor() throws Exception {
      build(true, false, false);
      ChartFormatRequest request = new ChartFormatRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(CHART);
      request.setYAxisColor("#FF0000");

      CreateViewsheetResult result = service.setChartFormat(request, null);
      rerender(SUM);

      assertNull(result.getWarnings());
      // The renderer's own descriptor for the measure, after the runtime copy was rebuilt.
      VSChartInfo info = chart.getVSChartInfo();
      ChartRef rt = info.getRTYFields()[0];
      assertEquals(new Color(0xFF0000), rt.getAxisDescriptor().getLineColor());
   }

   @Test
   void sharedChartRendersTheYAxisColorFromTheSharedDescriptor() throws Exception {
      build(false, false, false);
      ChartFormatRequest request = new ChartFormatRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(CHART);
      request.setYAxisColor("#FF0000");

      service.setChartFormat(request, null);
      rerender(SUM);

      VSChartInfo info = chart.getVSChartInfo();
      assertEquals(new Color(0xFF0000),
                   GraphUtilAccess.descriptor(info, info.getRTYFields()[0]).getLineColor());
   }

   // ── validation: a rejected request leaves the chart untouched ────────────────────────────────

   @Test
   void minNotBelowMaxIsRefusedAndNothingChanges() throws Exception {
      build(true, false, false);
      ChartFormatRequest request = scale(5.0, 5.0, null);
      request.setChartTitle("Should not land");

      IllegalArgumentException e =
         assertThrows(IllegalArgumentException.class, () -> service.setChartFormat(request, null));

      assertTrue(e.getMessage().contains("yAxisMin") && e.getMessage().contains("yAxisMax"),
                 e.getMessage());
      assertUntouched();
   }

   @Test
   void aLoneMaxBelowTheStoredMinIsRefused() throws Exception {
      build(true, false, false);
      service.setChartFormat(scale(1000.0, 3000.0, null), null);

      ChartFormatRequest request = new ChartFormatRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(CHART);
      request.setYAxisMax(500.0);

      IllegalArgumentException e =
         assertThrows(IllegalArgumentException.class, () -> service.setChartFormat(request, null));

      assertTrue(e.getMessage().contains("yAxisMax"), e.getMessage());
      assertEquals(3000.0, chart.getVSChartInfo().getYFields()[0].getAxisDescriptor()
         .getMaximum().doubleValue());
   }

   @Test
   void nonPositiveIncrementIsRefused() throws Exception {
      build(true, false, false);

      for(double bad : new double[] { 0.0, -5.0 }) {
         ChartFormatRequest request = scale(null, null, bad);
         IllegalArgumentException e =
            assertThrows(IllegalArgumentException.class, () -> service.setChartFormat(request, null));
         assertTrue(e.getMessage().contains("yAxisIncrement"), e.getMessage());
      }

      assertUntouched();
   }

   @Test
   void nonFiniteValuesAreRefused() throws Exception {
      build(true, false, false);

      assertThrows(IllegalArgumentException.class,
                   () -> service.setChartFormat(scale(Double.NaN, null, null), null));
      assertThrows(IllegalArgumentException.class,
                   () -> service.setChartFormat(scale(null, Double.POSITIVE_INFINITY, null), null));
      assertUntouched();
   }

   // ── warned, never silent ─────────────────────────────────────────────────────────────────────

   @Test
   void aChartWithNoMeasureAxisReportsTheScaleAsNotApplied() throws Exception {
      // Two dimensions and no measure on either shelf: nothing carries a linear scale.
      build(true, false, false);
      chart.getVSChartInfo().removeYField(0);
      chart.getVSChartInfo().addYField(new VSChartDimensionRef(
         new ColumnRef(new AttributeRef(null, STATE))));

      CreateViewsheetResult result = service.setChartFormat(scale(1000.0, 3000.0, 500.0), null);

      assertNotNull(result.getWarnings());
      assertEquals("yAxisScale", result.getWarnings().get(0).getOption());
   }

   // ── helpers ──────────────────────────────────────────────────────────────────────────────────

   private static void assertLinear(Scale scale, double min, double max, double inc) {
      LinearScale linear = assertInstanceOf(LinearScale.class, scale);
      assertEquals(min, linear.getMin(), 1e-9, "min");
      assertEquals(max, linear.getMax(), 1e-9, "max");
      assertNotNull(linear.getIncrement(), "increment");
      assertEquals(inc, linear.getIncrement().doubleValue(), 1e-9, "increment");
   }

   private static ChartFormatRequest scale(Double min, Double max, Double increment) {
      ChartFormatRequest request = new ChartFormatRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName(CHART);
      request.setYAxisMin(min);
      request.setYAxisMax(max);
      request.setYAxisIncrement(increment);
      return request;
   }

   /** The chart as it was built: no descriptor of any ref carries a scale. */
   private void assertUntouched() {
      VSChartInfo info = chart.getVSChartInfo();

      for(ChartRef ref : info.getBindingRefs(false)) {
         AxisDescriptor ax = ref.getAxisDescriptor();

         if(ax != null) {
            assertNull(ax.getMinimum());
            assertNull(ax.getMaximum());
            assertNull(ax.getIncrement());
         }
      }

      // A title sent in the same request must not have landed either.
      assertNotEquals("Should not land",
                      ((inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo) chart.getVSAssemblyInfo())
                         .getTitleValue());
   }

   /** Re-renders the way WizVsService.executeAndExtract does, then reads the named scale. */
   private Scale rerender(String scaleName) throws Exception {
      Principal old = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));

      try {
         vbox.resetDataMap(CHART);
         vbox.clearGraph(CHART);
         vbox.executeView(CHART, true);
         return scaleOf(scaleName);
      }
      finally {
         ThreadContext.setPrincipal(old);
      }
   }

   private Scale scaleOf(String scaleName) throws Exception {
      Principal old = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));

      try {
         VGraphPair pair = vbox.getVGraphPair(CHART, true, null);
         EGraph graph = pair.getEGraph();
         Scale scale = graph.getScale(scaleName);
         assertNotNull(scale, "no scale named " + scaleName);
         return scale;
      }
      finally {
         ThreadContext.setPrincipal(old);
      }
   }

   private void render() throws Exception {
      rerender(SUM);
   }

   /**
    * Builds Sum(NUM) by STATE as a bar chart (swapped for {@code horizontal}), renders it once (the
    * state every Wiz chart is in when set_chart_format arrives), and wires a service on top of it.
    */
   private void build(boolean separated, boolean horizontal, boolean secondaryY) throws Exception {
      Worksheet ws = new Worksheet();
      sqlTable(ws);
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);

      chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "T1"));
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, STATE)));
      dim.setGroupColumnValue(STATE);
      dim.setOrder(XConstants.SORT_ASC);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("NUM");
      agg.setFormulaValue("Sum");

      if(horizontal) {
         info.addYField(dim);
         info.addXField(agg);
      }
      else {
         info.addXField(dim);
         info.addYField(agg);
      }

      if(secondaryY) {
         VSChartAggregateRef agg2 = new VSChartAggregateRef();
         agg2.setColumnValue("NUM");
         agg2.setFormulaValue("Max");
         agg2.setSecondaryY(true);
         info.addYField(agg2);
      }

      info.setChartType(GraphTypes.CHART_BAR);
      info.setSeparatedGraph(separated);
      vs.addAssembly(chart);

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Bug83836Axis",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      AssetQuerySandbox wbox = new AssetQuerySandbox(ws);
      Field wboxField = ViewsheetSandbox.class.getDeclaredField("wbox");
      wboxField.setAccessible(true);
      wboxField.set(vbox, wbox);

      render();

      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      WizVsService wizVsService = mock(WizVsService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(vbox));
      when(rvs.getID()).thenReturn("rt-1");
      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(rvs);
      when(wizVsService.fetchAssemblyData(anyString(), anyString(), any()))
         .thenReturn(new CreateViewsheetResult());
      service = new WizAutoBindingService(
         viewsheetService, null, null, null, null, wizVsService, securityEngine, null);
   }

   private static void sqlTable(Worksheet ws) throws Exception {
      String text = "select st.state, st.num from st";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83836axis");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      ColumnSelection columns = new ColumnSelection();

      for(String[] column : new String[][] { { STATE, XSchema.STRING },
                                             { "NUM", XSchema.INTEGER } })
      {
         ColumnRef ref = new ColumnRef(new AttributeRef(column[0]));
         ref.setDataType(column[1]);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   /** The descriptor the renderer reads for {@code ref} (what GraphUtil.getAxisDescriptor resolves). */
   private static final class GraphUtilAccess {
      static AxisDescriptor descriptor(VSChartInfo info, ChartRef ref) {
         return inetsoft.report.composition.graph.GraphUtil.getAxisDescriptor(info, ref);
      }
   }

   private WizAutoBindingService service;
   private ViewsheetSandbox vbox;
   private ChartVSAssembly chart;
}
