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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import inetsoft.analytic.composition.ViewsheetService;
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
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.script.graal.pool.PoolConfig;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The chart areas reply brings the footer with its time, and all it places lies above the footer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  ChartTitleFailureEveryRequestTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterAreasTest {
   @BeforeEach
   void setUp() throws Exception {
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      principal = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(principal);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void aChartThatDrawsNoFooterSendsNoKey() throws Exception {
      box = sandbox(Kind.BAR);
      JsonNode plain = json(areas());
      info().setVizMark(null);
      JsonNode classic = json(areas());
      info().setFooter(FooterFixtures.updated());

      assertEquals(keys(classic), keys(json(areas())), "a stored footer of a classic chart");
      info().setVizMark(VizMark.MODERN_LIGHT);
      info().setPixelSize(new Dimension(400, 80));
      assertNull(areas().footerSpoken(), "a dropped footer isn't read");

      for(JsonNode json : new JsonNode[] { plain, classic, json(areas()) }) {
         KEYS.forEach(key -> assertFalse(json.has(key), key));
      }
   }

   // a hidden, a plain and a rich title
   @Test
   void theReplyBringsTheTimeWhateverTheTitle() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.updated());

      for(int title = 0; title < 3; title++) {
         info().setTitleVisible(title > 0);
         info().setTitleVisibleValue(title > 0);
         info().setRichTitle(title == 2 ? FooterFixtures.texts("Sales") : null);
         info().setDataTime(null);
         box.resetDataMap(CHART);
         box.clearGraph(CHART);
         SetChartAreasCommand none = areas();
         assertEquals("Source: Billing|Updated \u2014", FooterFixtures.drawn(none.footer()),
                      "embedded data has no time");

         // the plot is kept, as after undo or a restored state
         VGraphPair pair = box.getVGraphPair(CHART);
         info().setDataTime(null);
         read(TIME);
         SetChartAreasCommand reply = areas();
         assertSame(pair, box.getVGraphPair(CHART), "premise: the same plot");
         assertTrue(FooterFixtures.drawn(reply.footer()).contains("Updated 2023-11-1"),
                    FooterFixtures.drawn(reply.footer()));
         assertTrue(reply.footerSpoken().contains("Updated 2023-11-1"), reply.footerSpoken());
         assertEquals(info().getFooterBand(600, 400, false), reply.footerBand());
         assertEquals(none.footerBand(), reply.footerBand());
         assertEquals(json(reply), json(areas()), "asked again");
      }
   }

   // another footer of the same height leaves the plot as it is
   @Test
   void aTimeAddedToTheFooterNeedsNoNewPlot() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.texts("Source"));
      assertTrue(areas().completed(), "premise");
      VGraphPair pair = box.getVGraphPair(CHART);
      read(TIME);
      info().setFooter(FooterFixtures.updated());
      SetChartAreasCommand reply = areas();

      assertSame(pair, box.getVGraphPair(CHART), "premise: the same plot");
      assertTrue(FooterFixtures.drawn(reply.footer()).contains("Updated 2023-11-1"),
                 FooterFixtures.drawn(reply.footer()));
   }

   // the first plot of the request is cut, and the next one is there already
   @Test
   void theReplyOfARebuiltPlotBringsTheTime() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.updated());
      assertTrue(areas().completed(), "premise");
      read(TIME);
      info().setDataTime(null);
      SetChartAreasCommand reply = areasAfter(mock(VGraphPair.class));

      assertTrue(reply.completed(), "premise: the second plot");
      assertTrue(FooterFixtures.drawn(reply.footer()).contains("Updated 2023-11-1"),
                 FooterFixtures.drawn(reply.footer()));
   }

   // its data was read, but the browser keeps the plot before
   @Test
   void aCancelledPlotBringsNoTime() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.updated());
      assertTrue(areas().completed(), "premise");
      read(TIME);
      areas();
      VGraphPair later = mock(VGraphPair.class);
      when(later.isCompleted()).thenReturn(true);
      when(later.isCancelled()).thenReturn(true);
      when(later.getDataTime()).thenReturn(DataTime.of(TIME + 86_400_000L * 365));
      SetChartAreasCommand reply = areasAfter(later);

      assertFalse(reply.completed(), "premise: no plot");
      assertTrue(FooterFixtures.drawn(reply.footer()).contains("Updated 2023-11-1"),
                 FooterFixtures.drawn(reply.footer()));
   }

   // the reply of a request that gets this plot first, then the real one
   private SetChartAreasCommand areasAfter(VGraphPair first) throws Exception {
      ViewsheetSandbox cut = spy(box);
      doReturn(first).doCallRealMethod().when(cut).getVGraphPair(CHART, true, null);
      Viewsheet vs = box.getViewsheet();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(cut));
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(eq("rvs"), any())).thenReturn(rvs);
      VSChartEvent event = new VSChartEvent();
      event.setChartName(CHART);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      ReflectionTestUtils.invokeMethod(new VSChartAreasService(engine), "refreshChartAreasModel0",
                                       "rvs", event, dispatcher, principal);
      ArgumentCaptor<SetChartAreasCommand> sent =
         ArgumentCaptor.forClass(SetChartAreasCommand.class);
      verify(dispatcher).sendCommand(eq(CHART), sent.capture());
      return sent.getValue();
   }

   @Test
   void theEnlargedChartsReplyIsOfItsSize() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.twoRows());
      int normal = areas().footer().getWidth();
      info().setMaxSize(new Dimension(1000, 700));
      SetChartAreasCommand reply = areas();

      assertEquals(normal + 400, reply.footer().getWidth());
      assertEquals(info().getFooterBand(1000, 700, true), reply.footerBand());
   }

   @Test
   void aFailedChartKeepsItsFooterAndTheEarlierTime() throws Exception {
      box = sandbox(Kind.BAR);
      info().setFooter(FooterFixtures.updated());
      assertTrue(areas().completed(), "premise");
      read(TIME);
      info().setTitleVisible(true);
      info().setTitleVisibleValue(true);
      info().setRichTitle(FooterFixtures.texts("=noSuchThing.value"));
      // as the state of an undo
      info().setDataTime(null);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);

      for(int i = 0; i < 2; i++) {
         ChartTitleFailureEveryRequestTest.Areas failed =
            ChartTitleFailureEveryRequestTest.refreshChartAreas(box, principal);
         assertNotNull(failed.failure(), "premise");
         assertTrue(failed.command().invalid(), "premise");
         assertTrue(FooterFixtures.drawn(failed.command().footer()).contains("2023-11-1"));
         assertNotNull(failed.command().footerSpoken());
         assertNotNull(failed.command().footerBand());
      }

      // without a footer the reply is as before
      info().setFooter(null);
      JsonNode plain = json(ChartTitleFailureEveryRequestTest.refreshChartAreas(box, principal)
                               .command());
      KEYS.forEach(key -> assertFalse(plain.has(key), key));
   }

   @Test
   void aChartWithoutDataKeepsItsFooter() throws Exception {
      box = sandbox(Kind.EMPTY);
      info().setFooter(FooterFixtures.updated());
      SetChartAreasCommand reply = areas();

      assertEquals("Source: Billing|Updated \u2014", FooterFixtures.drawn(reply.footer()));
   }

   @ParameterizedTest
   @EnumSource(value = Kind.class, names = "EMPTY", mode = EnumSource.Mode.EXCLUDE)
   void theFooterTakesOnlyHeightAndNothingReachesIt(Kind kind) throws Exception {
      for(Dimension max : new Dimension[] { null, new Dimension(900, 640) }) {
         box = sandbox(kind);
         info().setMaxSize(max);
         Layout plain = layout();
         box = sandbox(kind);
         info().setMaxSize(max);
         info().setFooter(FooterFixtures.twoRows());
         Layout with = layout();
         int band = with.reply.footerBand();
         String name = kind + " " + max;

         assertTrue(band > 20, name);
         assertEquals(info().getFooterBand(max == null ? 600 : 900, max == null ? 400 : 640,
                                           max != null), band, name);
         assertEquals(plain.size.width, with.size.width, name);
         assertEquals(plain.size.height - band, with.size.height, name);
         assertTrue(with.bottoms.size() >= kind.areas, name + " " + with.bottoms);
         assertEquals(plain.bottoms.keySet(), with.bottoms.keySet(), name);
         with.bottoms.forEach((area, bottom) -> assertTrue(
            bottom <= with.size.height + 1, name + ": " + area + " ends at " + bottom +
               " of " + with.size.height));

         if(kind.legend) {
            assertTrue(with.reply.legends().size() > 0, "premise: a legend");
         }

         if(kind == Kind.SCROLL) {
            assertTrue(json(with.reply).get("plot").get("bounds").get("height").asDouble() >
                          with.size.height,
                       "premise: a plot taller than its window");
         }
      }
   }

   private Layout layout() throws Exception {
      SetChartAreasCommand reply = areas();
      assertTrue(reply.completed() && !reply.invalid() && !reply.noData(), "premise: a plot");
      VGraphPair pair = box.getVGraphPair(CHART, true, info().getMaxSize());
      assertTrue(pair.isPlotted(), "premise: a plot");
      Map<String, Double> bottoms = new TreeMap<>();
      JsonNode json = json(reply);

      for(String part : List.of("plot", "titles", "axes", "legends", "facets")) {
         collect(part, json.get(part), bottoms);
      }

      return new Layout(pair.getContentSize(), bottoms, reply);
   }

   // where each area on the chart ends; a scrolling area's own size isn't seen
   private static void collect(String name, JsonNode node, Map<String, Double> bottoms) {
      if(node == null || node.isNull()) {
         return;
      }

      if(node.isArray()) {
         for(int i = 0; i < node.size(); i++) {
            collect(name + i, node.get(i), bottoms);
         }

         return;
      }

      JsonNode bounds = node.hasNonNull("layoutBounds") ? node.get("layoutBounds") :
         node.get("bounds");

      if(bounds != null && bounds.has("height")) {
         bottoms.put(name, bounds.get("y").asDouble() + bounds.get("height").asDouble());
      }
   }

   private SetChartAreasCommand areas() throws Exception {
      ChartTitleFailureEveryRequestTest.Areas areas =
         ChartTitleFailureEveryRequestTest.refreshChartAreas(box, principal);
      assertNull(areas.failure(), "premise: no failure");
      return areas.command();
   }

   // when the data was read, that of the plot that is there and of the next one
   private void read(long time) throws Exception {
      ReflectionTestUtils.setField(box.getVGraphPair(CHART), "dataTime", DataTime.of(time));
      DataMap times = (DataMap) ReflectionTestUtils.getField(box, "readTimes");
      times.put(CHART, time, DataMap.NORMAL);
   }

   private static ObjectNode json(SetChartAreasCommand reply) {
      return new ObjectMapper().registerModule(new ThirdPartySupportModule())
         .registerModule(new Jdk8Module()).valueToTree(reply);
   }

   private static Set<String> keys(JsonNode json) {
      Set<String> keys = new TreeSet<>();
      json.fieldNames().forEachRemaining(keys::add);
      return keys;
   }

   private ChartVSAssemblyInfo info() {
      return ((ChartVSAssembly) box.getViewsheet().getAssembly(CHART)).getChartInfo();
   }

   private static ViewsheetSandbox sandbox(Kind kind) {
      Worksheet ws = new Worksheet();
      int rows = kind == Kind.EMPTY ? 0 : 120;
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "id", "b", "c", "many", "state" };

      for(int i = 1; i <= rows; i++) {
         data[i] = new Object[] { i, "b" + i % 3, "c" + i % 2, "row " + i,
                                  STATES[i % STATES.length] };
      }

      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "S");
      table.setEmbeddedData(new XEmbeddedTable(new String[] {
         XSchema.INTEGER, XSchema.STRING, XSchema.STRING, XSchema.STRING, XSchema.STRING }, data));
      ws.addAssembly(table);
      Viewsheet vs = new Viewsheet();
      ReflectionTestUtils.setField(vs, "ws", ws);
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(new SourceInfo(XSourceInfo.ASSET, null, "S"));

      if(kind == Kind.MAP) {
         chart.setVSChartInfo(new VSMapInfo());
      }

      VSChartInfo cinfo = chart.getVSChartInfo();
      LegendsDescriptor legends = chart.getChartDescriptor().getLegendsDescriptor();
      cinfo.setChartType(GraphTypes.CHART_BAR);

      switch(kind) {
      case BAR, EMPTY -> {
         cinfo.addXField(dimension("b"));
         cinfo.addYField(sum());
      }
      case BOTTOM_LEGEND, FLOATING_LEGEND -> {
         cinfo.addXField(dimension("b"));
         cinfo.addYField(sum());
         cinfo.setColorField(color("c"));
         legends.setLayout(kind == Kind.BOTTOM_LEGEND ? LegendsDescriptor.BOTTOM :
                              LegendsDescriptor.IN_PLACE);

         if(kind == Kind.FLOATING_LEGEND) {
            legends.getColorLegendDescriptor().setPosition(
               new java.awt.geom.Point2D.Double(0.6, 0.95));
         }
      }
      case FACET -> {
         cinfo.addXField(dimension("c"));
         cinfo.addXField(dimension("b"));
         cinfo.addYField(dimension("c"));
         cinfo.addYField(sum());
      }
      case SCROLL -> {
         cinfo.addXField(sum());
         cinfo.addYField(dimension("many"));
         cinfo.setUnitHeightRatio(6);
         cinfo.setHeightResized(true);
      }
      case PIE -> {
         cinfo.setChartType(GraphTypes.CHART_PIE);
         cinfo.addYField(sum());
         cinfo.setColorField(color("b"));
         legends.setLayout(LegendsDescriptor.BOTTOM);
      }
      case MAP -> {
         cinfo.setChartType(GraphTypes.CHART_MAP);
         cinfo.setMeasureMapType("U.S.");
         VSChartGeoRef geo = new VSChartGeoRef(column("state"));
         geo.setGroupColumnValue("state");
         geo.setDataType(XSchema.STRING);
         geo.getGeographicOption().setLayerValue("2");
         ((VSMapInfo) cinfo).addGeoField(geo);
      }
      }

      cinfo.setRTChartType(cinfo.getChartType());
      chart.getChartInfo().setPixelSize(new Dimension(600, 400));
      chart.getChartInfo().setVizMark(VizMark.MODERN_LIGHT);
      vs.addAssembly(chart);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/footerareas", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      ReflectionTestUtils.setField(box, "wbox", new AssetQuerySandbox(ws));
      return box;
   }

   private static ColumnRef column(String name) {
      return new ColumnRef(new AttributeRef(null, name));
   }

   private static VSChartDimensionRef dimension(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(column(name));
      dim.setGroupColumnValue(name);
      dim.setDataType(XSchema.STRING);
      return dim;
   }

   private static VSChartAggregateRef sum() {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("id");
      agg.setFormulaValue("Sum");
      return agg;
   }

   private static VSAestheticRef color(String name) {
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dimension(name));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      return color;
   }

   private enum Kind {
      BAR(3, false), BOTTOM_LEGEND(4, true), FLOATING_LEGEND(4, true), FACET(3, false),
      SCROLL(3, false), PIE(2, true), MAP(1, false), EMPTY(0, false);

      Kind(int areas, boolean legend) {
         this.areas = areas;
         this.legend = legend;
      }

      private final int areas;
      private final boolean legend;
   }

   private record Layout(Dimension size, Map<String, Double> bottoms,
                         SetChartAreasCommand reply) {
   }

   private ViewsheetSandbox box;
   private Principal principal;
   private Principal oldPrincipal;

   private static final String CHART = "Chart1";
   private static final long TIME = 1_700_000_000_000L;
   private static final String[] STATES = { "California", "New York", "Texas" };
   private static final List<String> KEYS = List.of("footer", "footerSpoken", "footerBand");
}
