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

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GanttLink;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.geometry.LinkGeometry;
import inetsoft.graph.visual.*;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.Tool;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.ChartModel;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.graph.model.RegionMeta;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tooltip of a Gantt link arrow names its two tasks, the link type spelled out and the lag,
 * and the region of an arrow has a row id of its own and no selection data, so hovering it
 * shows the link and clicking it selects nothing.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttLinkTooltipTest {
   // batik is not on the core test classpath, and text painting asks it about the graphics
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void theTooltipNamesBothTasksTheTypeAndTheLag() {
      Plot plot = plot();

      assertTip(tip(plot, plot.link("T01", "T02")),
                "Requirements -> Design", "finish-to-start", "0");
      assertTip(tip(plot, plot.link("T01", "T03")),
                "Requirements -> Database setup", "start-to-start", "+2 days");
      assertTip(tip(plot, plot.link("T02", "T04")),
                "Design -> Backend dev", "finish-to-start", "-1 day");
      // one day is singular, and the other two types
      assertTip(tip(plot, plot.link("T03", "T04")),
                "Database setup -> Backend dev", "finish-to-finish", "+1 day");
      // a lag that is not a whole number of days shows as given
      assertTip(tip(plot, plot.link("T04", "T05")),
                "Backend dev -> T05", "start-to-finish", "+1.5 days");
   }

   @Test
   void aTaskWithoutANameUsesItsId() {
      Plot plot = plot();
      LinkVO vo = plot.link("T04", "T05");
      LinkGeometry gobj = (LinkGeometry) vo.getGeometry();

      assertEquals("T05", gobj.getTaskName(), "premise: T05 has no name");
      assertEquals("Backend dev -> T05", lines(tip(plot, vo)).get(0));
   }

   @Test
   void taskNamesAreHtmlEncodedAsACustomTooltipsValuesAre() {
      Object[][] rows = {
         { "T01", "R&D <b>x</b>", date(14), date(16), null, null, null },
         { "T02", "Q\"A\" & <i>", date(17), date(23), "T01", "FS", 0 },
      };
      Plot plot = plot(rows);
      String tip = tip(plot, plot.link("T01", "T02"));

      // the client renders the tooltip as html: the names are text, as the values of a
      // custom tooltip format are (Tool.encodeHTML, Bug #6623)
      assertTrue(tip.contains(Tool.encodeHTML("R&D <b>x</b>") + " -> " +
                              Tool.encodeHTML("Q\"A\" & <i>")), tip);
      assertFalse(tip.contains("<b>"), tip);
      assertFalse(tip.contains("<i>"), tip);
      assertTrue(tip.contains("R&amp;D &lt;b&gt;x&lt;/b&gt;"), tip);
   }

   @Test
   void linkRegionsHaveUniqueIdsAndNoSelectionData() {
      Plot plot = plot();
      Regions regions = regions(plot);
      Set<Integer> dataRows = new HashSet<>();
      Set<Integer> linkRows = new HashSet<>();
      int links = 0;
      int bars = 0;

      for(int i = 0; i < regions.areas.length; i++) {
         Object vo = regions.areas[i].getVisualizable();
         ChartRegion region = regions.regions.get(i);

         if(vo instanceof BarVO bar && bar.getGeometry() instanceof IntervalGeometry) {
            assertTrue(region.rowIdx() >= 0, "a bar has its data row");
            assertNull(region.noselect(), "a bar is selectable, as before");
            dataRows.add(region.rowIdx());
            bars++;
         }
      }

      for(int i = 0; i < regions.areas.length; i++) {
         if(!(regions.areas[i].getVisualizable() instanceof LinkVO vo)) {
            continue;
         }

         ChartRegion region = regions.regions.get(i);
         String pair = pair(vo);

         assertEquals(vo.getLinkId(), region.rowIdx(), pair + ": the row its svg group carries");
         assertTrue(region.rowIdx() < 0, pair + ": not a data row");
         assertFalse(dataRows.contains(region.rowIdx()), pair + ": not a bar's row");
         assertTrue(linkRows.add(region.rowIdx()), pair + ": a row of its own");
         assertEquals(Boolean.TRUE, region.noselect(), pair + ": never selected");
         assertNull(region.parentVals(), pair + ": no group values to select by");
         assertNull(region.selectRows(), pair + ": no rows to select");
         assertNull(region.hyperlinks(), pair + ": no hyperlink");
         // the client hovers it as a plot mark: col of its svg group, a vo area
         // (a null meta index is 0, as the client reads it)
         RegionMeta meta = regions.metas.get(region.metaIdx() == null ? 0 : region.metaIdx());
         assertEquals(vo.getColIndex(), meta.getColIdx(), pair + ": the col its svg group carries");
         assertTrue(meta.getColIdx() >= 0, pair);
         assertEquals("vo", meta.getAreaType(), pair);
         assertNotNull(region.pts(), pair);
         assertTrue(region.pts().length > 0, pair + ": a drawn arrow has a hit region");
         // the region shows the link's tooltip, a short or clipped segment's too
         String tip = regions.strings.get(region.tipIdx());
         assertTrue(lines(tip).get(0).contains(" -> "), pair + ": " + tip);
         links++;
      }

      assertTrue(bars > 0, "premise: bars");
      assertEquals(5, links, "a region per arrow");
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final VSChartAggregateRef START_REF = agg("start", "Min");
   private static final VSChartAggregateRef END_REF = agg("end", "Max");
   private static final String START = GraphUtil.getName(START_REF);
   private static final String END = GraphUtil.getName(END_REF);
   private static final String COLON = ChartToolTip.COLON;

   /**
    * Tasks joined to their links on the successor, one row per link. T05 has no name.
    * { id, name, start, end, predecessor_id, type, lag }.
    */
   private static Object[][] joinedRows() {
      return new Object[][] {
         { "T01", "Requirements", date(14), date(16), null, null, null },
         { "T02", "Design", date(17), date(23), "T01", "FS", 0 },
         { "T03", "Database setup", date(17), date(22), "T01", "SS", 2 },
         { "T04", "Backend dev", date(24), date(31), "T02", "FS", -1 },
         { "T04", "Backend dev", date(24), date(31), "T03", "FF", 1 },
         { "T05", null, date(26), date(30), "T04", "SF", 1.5 },
      };
   }

   private record Plot(VSChartInfo info, DataSet data, VGraph vgraph, EGraph egraph) {
      LinkVO link(String predecessor, String successor) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof LinkVO vo &&
               (predecessor + "->" + successor).equals(pair(vo)))
            {
               return vo;
            }
         }

         return fail("no link " + predecessor + "->" + successor);
      }
   }

   private static String pair(LinkVO vo) {
      GanttLink link = ((LinkGeometry) vo.getGeometry()).getLink();
      return link.predecessor() + "->" + link.successor();
   }

   private static Plot plot() {
      return plot(joinedRows());
   }

   private static Plot plot(Object[][] rows) {
      VSChartDimensionRef name = dim("name");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(name);
      gantt.setRTYFields(new ChartRef[] { name });
      gantt.setStartField(START_REF);
      gantt.setEndField(END_REF);
      gantt.setRTStartField(START_REF);
      gantt.setRTEndField(END_REF);
      gantt.setRTTaskIdField(link("id"));
      gantt.setRTPredecessorField(link("predecessor_id"));
      gantt.setRTLinkTypeField(link("type"));
      gantt.setRTLagField(link("lag"));

      List<Object[]> table = new ArrayList<>();
      table.add(new Object[] { "id", "name", START, END, "predecessor_id", "type", "lag" });
      table.addAll(Arrays.asList(rows));

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);

      Dimension size = new Dimension(880, 640);
      DataSet data = new DefaultDataSet(table.toArray(new Object[0][]));
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, data, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
      return new Plot(gantt, gen.getData(), vgraph, graph);
   }

   // the tooltip of an arrow, read as the plot area reads it
   private static String tip(Plot plot, LinkVO vo) {
      IndexedSet<String> palette = new IndexedSet<>();
      PlotArea area = new PlotArea(plot.vgraph, plot.vgraph, plot.egraph,
                                   new Rectangle2D.Double(0, 0, 880, 640),
                                   new AffineTransform(), palette, plot.info, false, "chart");
      return area.getToolTip(vo, -1, plot.vgraph, false, null).getTooltip(palette);
   }

   private static void assertTip(String tip, String names, String type, String lag) {
      List<String> lines = lines(tip);

      assertEquals(names, lines.get(0), tip);
      assertEquals(type, value(tip, "Link Type"), tip);
      assertEquals(lag, value(tip, "Lag"), tip);
      // nothing of the successor's row
      assertEquals(3, lines.size(), tip);
   }

   // the value of the line labeled name, or null if there is none
   private static String value(String tip, String name) {
      for(String line : lines(tip)) {
         if(line.startsWith(name + COLON)) {
            return line.substring(name.length() + COLON.length());
         }
      }

      return null;
   }

   // the lines of a card (a div per line) or of a plain tooltip
   private static List<String> lines(String tip) {
      List<String> lines = new ArrayList<>();

      for(String line : tip.split("</div>|" + ChartToolTip.ENTER)) {
         line = line.replaceAll("<[^>]*>", "").trim();

         if(!line.isEmpty()) {
            lines.add(line);
         }
      }

      return lines;
   }

   private record Regions(DefaultArea[] areas, List<ChartRegion> regions, List<String> strings,
                          List<RegionMeta> metas)
   {
   }

   // the plot regions the client gets, with the string dictionary they index
   private static Regions regions(Plot plot) {
      ChartArea chartArea = new ChartArea(plot.vgraph, plot.egraph, plot.data, null, plot.info,
                                          true);
      PlotArea plotArea = chartArea.getPlotArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      ArrayList<String> strings = new ArrayList<>();
      ArrayList<RegionMeta> metas = new ArrayList<>();
      Mockito.when(model.getStringDictionary()).thenReturn(strings);
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(metas);
      GraphBuilder builder = new GraphBuilder(null, plot.info, chartArea, new ChartDescriptor(),
                                              model);
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                                   plotArea);
      DefaultArea[] areas = plotArea.getAllAreas();

      assertEquals(areas.length, regions.size(), "premise: a region per area");
      return new Regions(areas, regions, strings, metas);
   }

   private static Date date(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.DECEMBER, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   // a link field: a dimension read per row, in the data's own order
   private static VSChartDimensionRef link(String name) {
      VSChartDimensionRef dim = dim(name);
      dim.setOrder(XConstants.SORT_NONE);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
