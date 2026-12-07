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
package inetsoft.graph.element;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.aesthetic.TreemapSizeFrame;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.geometry.TreemapGeometry;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.visual.GraphVO;
import inetsoft.graph.visual.TreemapVO;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A seam with no border colour takes the colour painted behind the plot when the element has a
 * seam fallback, and stays white without one. The seams are read from painted pixels.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TreemapSeamColorTest {
   @Test
   void withNoPlotColourTheSeamIsTheCard() {
      for(Color card : new Color[] { LIGHT_CARD, DARK_CARD }) {
         List<TreemapVO> vos = plot(TreemapElement.Type.TREEMAP, card, spec -> {});

         assertEquals(2, level(vos, 1).size(), "premise: two containers frame the plot");

         for(TreemapVO vo : vos) {
            assertSeams(card, vo, "treemap node level " + levelOf(vo));
         }
      }
   }

   @Test
   void anIcicleSeamIsTheCard() {
      List<TreemapVO> vos = plot(TreemapElement.Type.ICICLE, DARK_CARD, spec -> {});

      for(TreemapVO vo : vos) {
         assertSeams(DARK_CARD, vo, "icicle node level " + levelOf(vo));
      }
   }

   @Test
   void aPaintedPlotColourIsTheSeam() {
      List<TreemapVO> dark = plot(TreemapElement.Type.TREEMAP, DARK_CARD,
                                  spec -> spec.setBackground(DARK_PLOT));
      List<TreemapVO> light = plot(TreemapElement.Type.ICICLE, LIGHT_CARD,
                                   spec -> spec.setBackground(LIGHT_PLOT));

      assertSeams(DARK_PLOT, frame(dark), "dark frame");
      assertSeams(DARK_PLOT, level(dark, 0).get(0), "dark leaf");
      assertSeams(LIGHT_PLOT, level(light, 0).get(0), "light leaf row");
   }

   @Test
   void aPlotAlphaReplacesTheColourAlphaThenFlattensOverTheCard() {
      assertSeams(new Color(0x2C3037), frame(plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec -> {
         spec.setBackground(DARK_PLOT);
         spec.setAlpha(0.5);
      })), "dark, alpha 0.5");
      assertSeams(new Color(0xEFEDE8), frame(plot(TreemapElement.Type.TREEMAP, LIGHT_CARD, spec -> {
         spec.setBackground(LIGHT_PLOT);
         spec.setAlpha(0.5);
      })), "light, alpha 0.5");
      assertSeams(new Color(0xEEECE8), frame(plot(TreemapElement.Type.TREEMAP, LIGHT_CARD, spec -> {
         spec.setBackground(LIGHT_PLOT);
         spec.setAlpha(0.3);
      })), "light, alpha 0.3");
      // the colour's own alpha is replaced, not multiplied
      assertSeams(new Color(0x2E3036), frame(plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec -> {
         spec.setBackground(new Color(0x26, 0x30, 0x3A, 128));
         spec.setAlpha(0.3);
      })), "dark, translucent colour, alpha 0.3");
   }

   @Test
   void aTranslucentPlotColourIsFlattenedOverTheCard() {
      assertSeams(new Color(0x2C3037), frame(plot(TreemapElement.Type.TREEMAP, DARK_CARD,
         spec -> spec.setBackground(new Color(0x26, 0x30, 0x3A, 127)))), "dark");
   }

   @Test
   void aBackgroundImageOrPainterGivesTheCard() {
      assertSeams(DARK_CARD, frame(plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec -> {
         spec.setBackground(DARK_PLOT);
         spec.setBackgroundImage(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB));
      })), "image");
      assertSeams(LIGHT_CARD, frame(plot(TreemapElement.Type.TREEMAP, LIGHT_CARD, spec -> {
         spec.setBackground(LIGHT_PLOT);
         spec.setBackgroundPainter(new NoPainter());
      })), "painter");
   }

   @Test
   void aBandColourIsNotThePlotColour() {
      assertSeams(DARK_CARD, frame(plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec -> {
         spec.setXBandColor(Color.RED);
         spec.setYBandColor(Color.GREEN);
      })), "bands");
   }

   @Test
   void aColourOnTheFacetCellsSharedSpecIsTheSeam() {
      List<TreemapVO> cells = facetPlot(DARK_PLOT, LIGHT_PLOT);

      for(TreemapVO vo : cells) {
         assertSeams(DARK_PLOT, vo, "cell node level " + levelOf(vo));
      }
   }

   @Test
   void withNoCellColourTheFacetsTopColourIsTheSeam() {
      List<TreemapVO> cells = facetPlot(null, LIGHT_PLOT);

      for(TreemapVO vo : cells) {
         assertSeams(LIGHT_PLOT, vo, "cell node level " + levelOf(vo));
      }
   }

   @Test
   void anElementBorderColourWins() {
      List<TreemapVO> vos = plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec ->
         spec.setBackground(DARK_PLOT), elem -> elem.setBorderColor(Color.RED));

      assertSeams(Color.RED, frame(vos), "frame");
      assertSeams(Color.RED, level(vos, 0).get(0), "leaf");
   }

   @Test
   void aLevelBorderColourWins() {
      // nesting level 2 is the leaves of a two-level tree
      List<TreemapVO> vos = plot(TreemapElement.Type.TREEMAP, DARK_CARD, spec -> {},
                                 elem -> elem.setBorderColor(2, Color.GREEN));

      assertSeams(Color.GREEN, level(vos, 0).get(0), "leaf with its level's border colour");
      assertSeams(DARK_CARD, frame(vos), "frame");
   }

   @Test
   void withNoFallbackTheSeamIsWhite() {
      List<TreemapVO> plain = plot(TreemapElement.Type.TREEMAP, null, spec -> {});
      List<TreemapVO> plotted = plot(TreemapElement.Type.ICICLE, null,
                                     spec -> spec.setBackground(DARK_PLOT));

      assertSeams(Color.WHITE, frame(plain), "frame");
      assertSeams(Color.WHITE, level(plain, 0).get(0), "leaf");
      assertSeams(Color.WHITE, level(plotted, 0).get(0), "with a plot colour");
   }

   @Test
   void theSurfaceWalkSkipsAMissingSpecAndStopsAtNoCoordinate() {
      TreemapCoord cell = new TreemapCoord();
      RectCoord parent = new RectCoord();
      cell.setParentCoordinate(parent);
      cell.setPlotSpec(null);
      parent.getPlotSpec().setBackground(DARK_PLOT);

      assertEquals(DARK_PLOT, GTool.getSurfaceColor(cell, DARK_CARD));
      assertEquals(DARK_CARD, GTool.getSurfaceColor(null, DARK_CARD));
      assertEquals(DARK_CARD, GTool.getSurfaceColor(new TreemapCoord(), DARK_CARD));
   }

   private static List<TreemapVO> plot(TreemapElement.Type type, Color fallback,
                                       Consumer<PlotSpec> spec)
   {
      return plot(type, fallback, spec, elem -> {});
   }

   // Division then Department, sized by Total, every node in the fill colour
   private static List<TreemapVO> plot(TreemapElement.Type type, Color fallback,
                                       Consumer<PlotSpec> spec, Consumer<TreemapElement> setup)
   {
      DefaultDataSet data = new DefaultDataSet(ROWS);
      TreemapElement elem = element(type, fallback, data);
      setup.accept(elem);
      EGraph graph = new EGraph();
      graph.addElement(elem);
      TreemapCoord coord = new TreemapCoord();
      spec.accept(coord.getPlotSpec());
      graph.setCoordinate(coord);

      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, W, H);
      List<TreemapVO> vos = treemapVOs(vgraph);

      assertFalse(vos.isEmpty(), "premise: nodes are drawn");
      return vos;
   }

   // Region facets a treemap of Division then Department
   private static List<TreemapVO> facetPlot(Color cellColor, Color topColor) {
      DefaultDataSet data = new DefaultDataSet(FACET_ROWS);
      TreemapElement elem = element(TreemapElement.Type.TREEMAP, DARK_CARD, data);
      EGraph graph = new EGraph();
      graph.addElement(elem);
      CategoricalScale region = new CategoricalScale("Region");
      RectCoord outer = new RectCoord(region, GTool.createFakeScale(region));
      FacetCoord facet = new FacetCoord(outer, new TreemapCoord());
      facet.getPlotSpec().setBackground(topColor);
      facet.getInnerCoordinates()[0].getPlotSpec().setBackground(cellColor);
      graph.setCoordinate(facet);

      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, W, H);
      List<TreemapVO> cells = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof GraphVO cell) {
            List<TreemapVO> vos = treemapVOs(cell.getVGraph());
            assertFalse(vos.isEmpty(), "premise: a cell draws nodes");
            cells.add(frame(vos));
            cells.add(level(vos, 0).get(0));
         }
      }

      assertEquals(4, cells.size(), "premise: two facet cells");
      return cells;
   }

   private static TreemapElement element(TreemapElement.Type type, Color fallback,
                                         DefaultDataSet data)
   {
      TreemapSizeFrame size = new TreemapSizeFrame("Total");
      size.init(data);
      size.getLegendSpec().setVisible(false);
      TreemapElement elem = new TreemapElement("Division", "Department");
      elem.setMapType(type);
      elem.setSizeFrame(size);
      elem.setColorFrame(new StaticColorFrame(FILL));
      elem.setSeamFallback(fallback);
      return elem;
   }

   private static List<TreemapVO> treemapVOs(VGraph vgraph) {
      List<TreemapVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof TreemapVO vo) {
            vos.add(vo);
         }
      }

      return vos;
   }

   private static int levelOf(TreemapVO vo) {
      return ((TreemapGeometry) vo.getGeometry()).getLevel();
   }

   private static List<TreemapVO> level(List<TreemapVO> vos, int level) {
      List<TreemapVO> found = vos.stream().filter(vo -> levelOf(vo) == level).toList();
      assertFalse(found.isEmpty(), "premise: a node at level " + level);
      return found;
   }

   // a top-level node; the outer edges of the top level frame the plot
   private static TreemapVO frame(List<TreemapVO> vos) {
      return vos.stream().max(Comparator.comparingInt(TreemapSeamColorTest::levelOf)).get();
   }

   // the painted pixels other than the fill are the seam; the strokes are not anti-aliased
   private static void assertSeams(Color expected, TreemapVO vo, String msg) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      vo.paint(g);
      g.dispose();

      Set<Integer> seams = new TreeSet<>();

      for(int y = 0; y < H; y++) {
         for(int x = 0; x < W; x++) {
            int argb = image.getRGB(x, y);

            if((argb >>> 24) != 0 && (argb & 0xFFFFFF) != (FILL.getRGB() & 0xFFFFFF)) {
               seams.add(argb);
            }
         }
      }

      assertEquals(Set.of(expected.getRGB()), seams, () -> msg + ": expected " +
         hex(expected.getRGB()) + ", painted " + seams.stream().map(c -> hex(c)).toList());
   }

   private static String hex(int argb) {
      return String.format("#%08X", argb);
   }

   private static class NoPainter implements BackgroundPainter {
      @Override
      public Image getImage(VGraph graph) {
         return null;
      }

      @Override
      public void paint(Graphics2D g, VGraph graph) {
      }
   }

   private static final int W = 400;
   private static final int H = 300;
   private static final Color FILL = new Color(0x0490FF);
   private static final Color LIGHT_CARD = new Color(0xECEBE9);
   private static final Color DARK_CARD = new Color(0x313034);
   private static final Color LIGHT_PLOT = new Color(0xF3EFE6);
   private static final Color DARK_PLOT = new Color(0x26303A);
   private static final Object[][] ROWS = {
      { "Division", "Department", "Total" },
      { "East", "Sales", 100.0 },
      { "East", "Support", 200.0 },
      { "West", "Sales", 300.0 },
      { "West", "Support", 150.0 },
   };
   private static final Object[][] FACET_ROWS = {
      { "Region", "Division", "Department", "Total" },
      { "North", "East", "Sales", 100.0 },
      { "North", "East", "Support", 200.0 },
      { "North", "West", "Sales", 300.0 },
      { "South", "East", "Sales", 120.0 },
      { "South", "West", "Support", 150.0 },
      { "South", "West", "Sales", 90.0 },
   };
}
