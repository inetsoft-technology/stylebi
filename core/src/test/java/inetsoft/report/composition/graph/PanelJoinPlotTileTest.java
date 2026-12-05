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
package inetsoft.report.composition.graph;

import inetsoft.graph.*;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Stacked measure panels: a modern plot tile draws the join line at the export's row, the lowest
 * panel's axis stays in the x axis tile, and a classic tile is unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PanelJoinPlotTileTest {
   private SVGSupport savedSvgSupport;
   private final Map<Graphics2D, BufferedImage> svgTiles = new IdentityHashMap<>();

   // no batik in core tests: each svg tile is drawn on a raster graphics
   @BeforeEach
   void stubSvgSupport() {
      SVGSupport support = mock(SVGSupport.class);
      when(support.createSVGGraphics()).thenAnswer(inv -> {
         BufferedImage image = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();
         svgTiles.put(g, image);
         return g;
      });
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = support;
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void aModernLineChartPlotTileDrawsTheJoinLine() throws Exception {
      assertPlotTileDrawsTheJoinLine(new Chart(GraphTypes.CHART_LINE, VizMark.MODERN_LIGHT, 2));
   }

   @Test
   void aModernBarChartPlotTileDrawsTheJoinLine() throws Exception {
      assertPlotTileDrawsTheJoinLine(new Chart(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, 2));
   }

   @Test
   void aModernDarkPointChartPlotTileDrawsTheJoinLine() throws Exception {
      assertPlotTileDrawsTheJoinLine(new Chart(GraphTypes.CHART_POINT, VizMark.MODERN_DARK, 2));
   }

   @Test
   void theInlineSvgPlotTileDrawsTheJoinLine() throws Exception {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_BAR }) {
         Chart chart = new Chart(type, VizMark.MODERN_LIGHT, 2);
         Graphics2D svg = chart.pair.getPlotGraphic(0, 0, false);
         BufferedImage image = svgTiles.get(svg);
         assertNotNull(image, "premise: the plot tile is an svg tile");

         List<Integer> rows = fullRows(image, chart.axisColor, 0, chart.plot.width);
         assertEquals(1, rows.size(), "type " + type + ": one join line in the svg tile " + rows);
      }
   }

   @Test
   void theExportDrawsTheJoinLineOnceAtTheTileRow() throws Exception {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_BAR }) {
         Chart chart = new Chart(type, VizMark.MODERN_LIGHT, 2);
         BufferedImage export = chart.pair.getImage(true, 72);
         BufferedImage tile = chart.pair.getPlotImage(0, 0);
         Rectangle plot = chart.plot;
         List<Integer> exportRows = fullRows(export, chart.axisColor, plot.x, plot.x + plot.width);
         List<Integer> tileRows = fullRows(tile, chart.axisColor, 0, plot.width);

         // the join line inside the plot and the baseline below it, each one row
         assertEquals(2, exportRows.size(), "type " + type + ": export rows " + exportRows);
         assertTrue(exportRows.get(1) - exportRows.get(0) > 1, "not doubled: " + exportRows);
         assertEquals(List.of(exportRows.get(0) - plot.y), tileRows,
                      "type " + type + ": the tile draws the export's join row, not shifted");

         int row = tileRows.get(0);

         for(int x = 0; x < plot.width; x++) {
            assertEquals(export.getRGB(plot.x + x, plot.y + row), tile.getRGB(x, row),
                         "type " + type + ": join pixel " + x);
         }
      }
   }

   @Test
   void aSingleMeasureModernPlotTileStillLeavesTheBaselineToTheAxisTile() throws Exception {
      Chart chart = new Chart(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, 1);
      BufferedImage tile = chart.pair.getPlotImage(0, 0);

      assertEquals(List.of(), fullRows(tile, chart.axisColor, 0, chart.plot.width));
   }

   @Test
   void aClassicPlotTileIsUnchanged() throws Exception {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_BAR }) {
         Chart chart = new Chart(type, null, 2);
         BufferedImage tile = chart.pair.getPlotImage(0, 0);
         // the classic plot tile rule: everything but the legends, axes included
         GraphPaintContext classic = new GraphPaintContextImpl.Builder()
            .classicPaint(true)
            .paintLegends(false)
            .paintAxes(true)
            .paintVOVisuals(true)
            .build();
         BufferedImage expected = paint(chart.vgraph, chart.plot, classic);

         assertEquals(expected.getWidth(), tile.getWidth(), "width");
         assertEquals(expected.getHeight(), tile.getHeight(), "height");

         for(int y = 0; y < tile.getHeight(); y++) {
            for(int x = 0; x < tile.getWidth(); x++) {
               assertEquals(expected.getRGB(x, y), tile.getRGB(x, y),
                            "type " + type + ": pixel " + x + "," + y);
            }
         }
      }
   }

   private static void assertPlotTileDrawsTheJoinLine(Chart chart) {
      BufferedImage tile = chart.pair.getPlotImage(0, 0);
      List<Integer> rows = fullRows(tile, chart.axisColor, 0, chart.plot.width);

      // one crisp row: the join line, and not the lowest panel's baseline
      assertEquals(1, rows.size(), "axis colour rows in the plot tile " + rows);
      int row = rows.get(0);
      assertTrue(row > 0 && row < tile.getHeight() - 1, "the join is inside the plot: " + row);
      assertEquals(0, count(tile, chart.axisColor, row - 1, 0, chart.plot.width), "row above");
      assertEquals(0, count(tile, chart.axisColor, row + 1, 0, chart.plot.width), "row below");
   }

   // the plot tile painted the way VGraphPair.getSubimage paints it
   private static BufferedImage paint(VGraph vgraph, Rectangle box, GraphPaintContext ctx) {
      BufferedImage image = new BufferedImage(box.width, box.height, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.clipRect(0, 0, box.width + 1, box.height + 1);
      g.translate(-box.x, -box.y);
      vgraph.paintGraph(g, ctx);
      g.dispose();
      return image;
   }

   // the rows whose pixels in [x0, x1) are the opaque colour across at least 90% of the width
   private static List<Integer> fullRows(BufferedImage image, Color color, int x0, int x1) {
      List<Integer> rows = new ArrayList<>();

      for(int y = 0; y < image.getHeight(); y++) {
         if(count(image, color, y, x0, x1) >= (x1 - x0) * 0.9) {
            rows.add(y);
         }
      }

      return rows;
   }

   private static int count(BufferedImage image, Color color, int y, int x0, int x1) {
      int n = 0;

      for(int x = Math.max(0, x0); x < Math.min(x1, image.getWidth()); x++) {
         if(image.getRGB(x, y) == (color.getRGB() | 0xFF000000)) {
            n++;
         }
      }

      return n;
   }

   private static void set(Object obj, String name, Object value) throws Exception {
      Field field = VGraphPair.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(obj, value);
   }

   private static VSChartAggregateRef aggregate(String column) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(column));
      ref.setFormulaValue("Sum");
      return ref;
   }

   // a generated chart, Region on X and one or two measures on Y, at 400x240 without scrolling
   private static final class Chart {
      Chart(int type, VizMark mark, int measures) throws Exception {
         VSChartDimensionRef region = new VSChartDimensionRef(new BaseField("Region"));
         region.setGroupColumnValue("Region");
         VSChartAggregateRef sales = aggregate("Sales");
         VSChartAggregateRef orders = aggregate("Orders");
         VSChartInfo cinfo = new DefaultVSChartInfo();
         cinfo.setChartType(type);
         cinfo.setRTChartType(type);
         cinfo.addXField(region);
         cinfo.addYField(sales);

         if(measures > 1) {
            cinfo.addYField(orders);
         }

         cinfo.updateChartType(false);
         ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
         assemblyInfo.setVSChartInfo(cinfo);
         assemblyInfo.setChartDescriptor(new ChartDescriptor());
         assemblyInfo.setVizMark(mark);
         assemblyInfo.setViewsheet(new Viewsheet());

         DataSet data = new DefaultDataSet(new Object[][] {
            { "Region", GraphUtil.getName(sales), GraphUtil.getName(orders) },
            { "North", 110000.0, 52.0 }, { "South", 82000.0, 41.0 },
            { "West", 140000.0, 66.0 } });
         GraphGenerator gen = GraphGenerator.getGenerator(
            assemblyInfo, null, data, new VariableTable(), null, XSourceInfo.NONE, null);
         EGraph egraph = gen.createEGraph();
         vgraph = Plotter.getPlotter(egraph).plotAndLayout(gen.getData(), 0, 0, 400, 240);

         pair = new VGraphPair();
         set(pair, "egraph", egraph);
         set(pair, "data", gen.getData());
         set(pair, "vgraph", vgraph);
         set(pair, "cinfo", cinfo);
         set(pair, "width", 400);
         set(pair, "ewidth", 400);
         set(pair, "height", 240);
         set(pair, "eheight", 240);
         set(pair, "modern", mark != null);
         plot = new ChartArea(pair, null, cinfo, null, false, true, "Chart1")
            .getPlotArea().getRegion().getBounds();
         axisColor = categoryAxis(vgraph, measures).getLineColor();
         assertNotNull(axisColor, "premise: the category axis line has a colour");
      }

      // the upper panel's category axis, or the only panel's
      private static DefaultAxis categoryAxis(VGraph vgraph, int measures) {
         Coordinate coord = vgraph.getCoordinate();

         if(measures == 1) {
            DefaultAxis axis = ((RectCoord) coord).getAxisAt(Coordinate.BOTTOM_AXIS);
            assertNotNull(axis, "premise: a category axis");
            return axis;
         }

         assertInstanceOf(FacetCoord.class, coord, "premise: stacked panels");
         Coordinate[] panels = ((FacetCoord) coord).getTileCoords()[0][0].getCoordinates();
         assertEquals(2, panels.length, "premise: two panels");
         DefaultAxis axis = ((RectCoord) panels[1]).getAxisAt(Coordinate.BOTTOM_AXIS);
         assertNotNull(axis, "premise: the upper panel has a category axis");
         assertTrue(axis.isLineVisible(), "premise: its line is on");
         assertFalse(axis.isLabelVisible(), "premise: its labels are hidden");
         assertTrue(axis.getZIndex() >= 0, "premise: it is visible");
         return axis;
      }

      final VGraphPair pair;
      final VGraph vgraph;
      final Rectangle plot;
      final Color axisColor;
   }
}
