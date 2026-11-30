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

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.MekkoCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.MekkoElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The chart tiles the client lays out side by side share one coordinate frame: each maps a graph
 * point to the same page row. A modern plot tile paints no axes, so the bottom x axis tile still
 * holds the axis line, which lies on the plot's last row when the chart doesn't scroll. Its first
 * row therefore starts one row above the axis bounds and the client places it one row higher
 * (ChartAxisArea.getTileTop). A classic plot tile paints the line, so the classic bottom x axis
 * tile starts at its bounds.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VGraphPairTileFrameTest {
   // rows the client moves the first modern bottom x axis tile up (ChartAxisArea.getTileTop)
   private static final int MODERN_BOTTOM_TILE_CLIENT_OFFSET = -1;

   private final Map<Graphics2D, Dimension> canvas = new IdentityHashMap<>();
   private MockedStatic<SVGSupport> svgStatic;

   /**
    * The batik based SVGSupport is not on the core test classpath. Draw each SVG tile on a
    * java2d graphics instead and keep its canvas size; the tile's frame is its root transform.
    */
   @BeforeEach
   void mockSvgSupport() {
      SVGSupport support = mock(SVGSupport.class);
      when(support.isSVGGraphics(any())).thenReturn(false);
      when(support.createSVGGraphics()).thenAnswer(
         inv -> new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics());
      doAnswer(inv -> canvas.put(inv.getArgument(0), inv.getArgument(1)))
         .when(support).setCanvasSize(any(), any());
      svgStatic = mockStatic(SVGSupport.class);
      svgStatic.when(SVGSupport::getInstance).thenReturn(support);
   }

   @AfterEach
   void closeMock() {
      if(svgStatic != null) {
         svgStatic.close();
         svgStatic = null;
      }
   }

   @Test
   void theAxisAndPlotTilesOfAModernColumnChartShareOneFrame() throws Exception {
      assertOneFrame(new Chart(columns(), FEW, 400, 160, true));
   }

   @Test
   void theAxisAndPlotTilesOfAModernShortDenseBarChartShareOneFrame() throws Exception {
      assertOneFrame(new Chart(bars(), MANY, 400, 120, true));
   }

   @Test
   void theAxisAndPlotTilesOfAModernMekkoChartShareOneFrame() throws Exception {
      assertOneFrame(new Chart(mekko(), MEKKO, 400, 240, true));
   }

   @Test
   void theModernBottomAxisLineIsInsideTheBottomAxisTile() throws Exception {
      for(Chart chart : new Chart[] { new Chart(columns(), FEW, 400, 160, true),
                                      new Chart(mekko(), MEKKO, 400, 240, true) })
      {
         Graphics2D bottom = chart.pair.getBottomXGraphic(0, 0);
         double center = chart.rowOf(bottom, chart.axisLineY());
         int height = canvas.get(bottom).height;

         assertTrue(center >= 0.5 && center <= height - 0.5,
                    "axis line centre " + center + " in a tile " + height + " rows tall");
      }
   }

   @Test
   void theFirstModernBottomAxisTileCoversTheRowAboveItsArea() throws Exception {
      Chart chart = new Chart(columns(), FEW, 400, 160, true);
      Rectangle bottomArea = chart.area.getBottomXAxisArea().getRegion().getBounds();

      // the svg canvas also adds one row for strokes on its far edge
      assertEquals(bottomArea.height + 2, canvas.get(chart.pair.getBottomXGraphic(0, 0)).height,
                   "svg: the row above, the axis rows and the far edge");
      assertEquals(bottomArea.height + 1, chart.pair.getBottomXImage(0, 0).getHeight(),
                   "png: the row above and the axis rows");
   }

   @Test
   void theModernPngBottomAxisTileStartsOnTheAxisLineRowLikeTheSvgTile() throws Exception {
      Chart chart = new Chart(columns(), FEW, 400, 160, true);
      Rectangle bottomArea = chart.area.getBottomXAxisArea().getRegion().getBounds();
      Rectangle plotArea = chart.area.getPlotArea().getRegion().getBounds();
      BufferedImage png = chart.pair.getBottomXImage(0, 0);
      Graphics2D svg = chart.pair.getBottomXGraphic(0, 0);

      assertEquals(0, (int) Math.floor(chart.rowOf(svg, chart.axisLineY())), "svg axis line row");

      int inked = 0;

      for(int x = plotArea.x; x < plotArea.x + plotArea.width; x++) {
         if((png.getRGB(x - bottomArea.x, 0) >>> 24) != 0) {
            inked++;
         }
      }

      assertTrue(inked >= plotArea.width * 0.9,
                 "png axis line on the first row: " + inked + " of " + plotArea.width);
   }

   @Test
   void theAxisAndPlotTilesOfAClassicChartShareOneFrame() throws Exception {
      assertOneFrame(new Chart(columns(), FEW, 400, 160, false));
      assertOneFrame(new Chart(mekko(), MEKKO, 400, 240, false));
   }

   @Test
   void theFirstClassicBottomAxisTileStartsAtItsArea() throws Exception {
      Chart chart = new Chart(columns(), FEW, 400, 160, false);
      Rectangle bottomArea = chart.area.getBottomXAxisArea().getRegion().getBounds();

      assertEquals(bottomArea.height + 1, canvas.get(chart.pair.getBottomXGraphic(0, 0)).height,
                   "svg: the axis rows and the far edge");
      assertEquals(bottomArea.height, chart.pair.getBottomXImage(0, 0).getHeight(),
                   "png: the axis rows");
   }

   @Test
   void theClassicBottomAxisLineIsInsideThePlotTile() throws Exception {
      for(Chart chart : new Chart[] { new Chart(columns(), FEW, 400, 160, false),
                                      new Chart(mekko(), MEKKO, 400, 240, false) })
      {
         Graphics2D plot = chart.pair.getPlotGraphic(0, 0, false);
         double center = chart.rowOf(plot, chart.axisLineY());
         int height = canvas.get(plot).height;

         assertTrue(center >= 0.5 && center <= height - 0.5,
                    "axis line centre " + center + " in a plot tile " + height + " rows tall");
      }
   }

   // every tile maps graph y 0 to the same page row once the client places it
   private void assertOneFrame(Chart chart) {
      Rectangle left = chart.area.getLeftYAxisArea().getRegion().getBounds();
      Rectangle bottom = chart.area.getBottomXAxisArea().getRegion().getBounds();
      Rectangle plot = chart.area.getPlotArea().getRegion().getBounds();
      double leftFrame = left.y + translateY(chart.pair.getLeftYGraphic(0, 0));
      double plotFrame = plot.y + translateY(chart.pair.getPlotGraphic(0, 0, false));
      double bottomFrame = bottom.y + (chart.modern ? MODERN_BOTTOM_TILE_CLIENT_OFFSET : 0) +
         translateY(chart.pair.getBottomXGraphic(0, 0));

      assertEquals(leftFrame, plotFrame, "left y axis and plot");
      assertEquals(leftFrame, bottomFrame, "left y axis and bottom x axis");
   }

   private static double translateY(Graphics2D tile) {
      assertNotNull(tile, "tile");
      return tile.getTransform().getTranslateY();
   }

   private static EGraph columns() {
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("Name", "Value"));
      return graph;
   }

   // a dimension on y, as a horizontal bar chart
   private static EGraph bars() {
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("Name", "Value"));
      RectCoord coord = new RectCoord(new CategoricalScale("Name"), new LinearScale("Value"));
      coord.transpose();
      graph.setCoordinate(coord);
      return graph;
   }

   private static EGraph mekko() {
      MekkoCoord coord = new MekkoCoord("Region", "Sales");
      EGraph graph = new EGraph();
      graph.setScale("Region", coord.getScales()[0]);
      graph.addElement(new MekkoElement("Region", "Product", "Sales"));
      graph.setCoordinate(coord);
      return graph;
   }

   private static Object[][] many() {
      Object[][] rows = new Object[25][];
      rows[0] = new Object[] { "Name", "Value" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { "Name " + i, 100 + (i * 37) % 200 };
      }

      return rows;
   }

   private static void set(Object obj, String name, Object value) throws Exception {
      Field field = VGraphPair.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(obj, value);
   }

   // a chart drawn at a fixed size without scrolling, and the areas the client lays out
   private static final class Chart {
      Chart(EGraph egraph, Object[][] rows, int width, int height, boolean modern)
         throws Exception
      {
         DataSet data = new DefaultDataSet(rows);
         VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, width, height);
         DefaultVSChartInfo cinfo = new DefaultVSChartInfo();
         pair = new VGraphPair();
         set(pair, "egraph", egraph);
         set(pair, "data", data);
         set(pair, "vgraph", vgraph);
         set(pair, "cinfo", cinfo);
         set(pair, "width", width);
         set(pair, "ewidth", width);
         set(pair, "height", height);
         set(pair, "eheight", height);
         set(pair, "modern", modern);
         area = new ChartArea(pair, null, cinfo, null, false, true, "Chart1");
         this.vgraph = vgraph;
         this.height = height;
         this.modern = modern;
      }

      // tile row of a graph y, as VGraph.paintGraph flips it with height - 1
      double rowOf(Graphics2D tile, double graphY) {
         return translateY(tile) + (height - 1) - graphY;
      }

      // graph y of the bottom axis line: the bottom edge of the plot
      double axisLineY() {
         return vgraph.getPlotBounds().getY();
      }

      final VGraphPair pair;
      final ChartArea area;
      final VGraph vgraph;
      final int height;
      final boolean modern;
   }

   private static final Object[][] FEW = {
      { "Name", "Value" },
      { "Alpha", 200 },
      { "Bravo", 300 },
      { "Charlie", 150 },
      { "Delta", 250 },
   };
   private static final Object[][] MANY = many();
   private static final Object[][] MEKKO = {
      { "Region", "Product", "Sales" },
      { "East", "Alpha", 200 },
      { "East", "Bravo", 100 },
      { "West", "Alpha", 150 },
      { "West", "Bravo", 250 },
      { "North", "Alpha", 120 },
      { "North", "Bravo", 80 },
   };
}
