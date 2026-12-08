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

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.aesthetic.TreemapSizeFrame;
import inetsoft.graph.coord.TreemapCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.geometry.TreemapGeometry;
import inetsoft.graph.visual.TreemapVO;
import inetsoft.report.internal.Graphics2DWrapper;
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
 * A circle packing outline with no border colour takes the element's outline fallback, and stays
 * light grey without one. Read from the colour of every stroke and from fully covered pixels.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CirclePackingOutlineColorTest {
   @Test
   void everyOutlineTakesTheFallback() {
      for(Color line : new Color[] { LIGHT_LINE, DARK_LINE }) {
         List<TreemapVO> vos = plot(TreemapElement.Type.CIRCLE, line, elem -> {});

         assertEquals(1, level(vos, 2).size(), "premise: the root is drawn");
         assertEquals(2, level(vos, 1).size(), "premise: two containers");
         assertEquals(4, level(vos, 0).size(), "premise: four leaves");

         for(TreemapVO vo : vos) {
            assertOutline(line, vo, hex(line.getRGB()) + ", node level " + levelOf(vo));
         }
      }
   }

   @Test
   void aFullyCoveredOutlinePixelIsTheFallback() {
      for(Color line : new Color[] { LIGHT_LINE, DARK_LINE }) {
         TreemapVO container = level(plot(TreemapElement.Type.CIRCLE, line, elem -> {}), 1).get(0);

         assertEquals(Set.of(line.getRGB()), opaquePixels(container), hex(line.getRGB()));
      }
   }

   @Test
   void anElementBorderColourWins() {
      List<TreemapVO> vos = plot(TreemapElement.Type.CIRCLE, DARK_LINE,
                                 elem -> elem.setBorderColor(Color.RED));

      for(TreemapVO vo : vos) {
         assertOutline(Color.RED, vo, "node level " + levelOf(vo));
      }
   }

   @Test
   void aLevelBorderColourWins() {
      // nesting level 2 is the leaves of a two-level tree
      List<TreemapVO> vos = plot(TreemapElement.Type.CIRCLE, LIGHT_LINE,
                                 elem -> elem.setBorderColor(2, Color.GREEN));

      for(TreemapVO leaf : level(vos, 0)) {
         assertOutline(Color.GREEN, leaf, "leaf with its level's border colour");
      }

      assertOutline(LIGHT_LINE, level(vos, 1).get(0), "container");
      assertOutline(LIGHT_LINE, level(vos, 2).get(0), "root");
   }

   @Test
   void withNoFallbackTheOutlineIsLightGrey() {
      List<TreemapVO> vos = plot(TreemapElement.Type.CIRCLE, null, elem -> {});

      for(TreemapVO vo : vos) {
         assertOutline(SILVER, vo, "node level " + levelOf(vo));
      }

      assertEquals(Set.of(SILVER.getRGB()), opaquePixels(level(vos, 1).get(0)));
   }

   @Test
   void aTreemapDoesNotReadTheFallback() {
      List<TreemapVO> vos = plot(TreemapElement.Type.TREEMAP, DARK_LINE, elem -> {});
      Set<String> colors = new TreeSet<>();

      for(TreemapVO vo : vos) {
         strokes(vo).forEach(stroke -> colors.add(hex(stroke.argb())));
      }

      // white seams, as without the fallback
      assertEquals(Set.of(hex(Color.WHITE.getRGB())), colors);
   }

   @Test
   void theFallbackIsPartOfTheContent() {
      TreemapElement outlined = new TreemapElement();
      outlined.setOutlineFallback(DARK_LINE);
      TreemapElement other = new TreemapElement();
      other.setOutlineFallback(LIGHT_LINE);

      assertTrue(new TreemapElement().equalsContent(new TreemapElement()), "premise");
      assertFalse(outlined.equalsContent(new TreemapElement()));
      assertFalse(outlined.equalsContent(other));
      assertTrue(outlined.equalsContent(outlined.clone()));
      assertEquals(DARK_LINE, ((TreemapElement) outlined.clone()).getOutlineFallback());
      assertNull(new TreemapElement().getOutlineFallback());
   }

   // Division then Department, sized by Total, every node in the fill colour
   private static List<TreemapVO> plot(TreemapElement.Type type, Color fallback,
                                       Consumer<TreemapElement> setup)
   {
      DefaultDataSet data = new DefaultDataSet(ROWS);
      TreemapSizeFrame size = new TreemapSizeFrame("Total");
      size.init(data);
      size.getLegendSpec().setVisible(false);
      TreemapElement elem = new TreemapElement("Division", "Department");
      elem.setMapType(type);
      elem.setSizeFrame(size);
      elem.setColorFrame(new StaticColorFrame(FILL));
      elem.setOutlineFallback(fallback);
      setup.accept(elem);
      EGraph graph = new EGraph();
      graph.addElement(elem);
      TreemapCoord coord = new TreemapCoord();
      coord.setLayout(TreemapCoord.Layout.SQUARE);
      graph.setCoordinate(coord);

      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, W, H);
      List<TreemapVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof TreemapVO vo) {
            vos.add(vo);
         }
      }

      assertFalse(vos.isEmpty(), "premise: nodes are drawn");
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

   // one anti-aliased 1px stroke in the expected colour
   private static void assertOutline(Color expected, TreemapVO vo, String msg) {
      List<Drawn> strokes = strokes(vo);

      assertEquals(1, strokes.size(), msg + ": premise: one outline");
      assertEquals(new Drawn(expected.getRGB(), 1f, RenderingHints.VALUE_ANTIALIAS_ON),
                   strokes.get(0), () -> msg + ": expected " + hex(expected.getRGB()) +
                   ", stroked " + hex(strokes.get(0).argb()));
   }

   private static List<Drawn> strokes(TreemapVO vo) {
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      List<Drawn> strokes = new ArrayList<>();
      vo.paint(new Recording(g, strokes));
      g.dispose();
      return strokes;
   }

   // the colours of the fully covered pixels, painted at 4x so the 1px outline has a core
   private static Set<Integer> opaquePixels(TreemapVO vo) {
      BufferedImage image = new BufferedImage(W * 4, H * 4, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.scale(4, 4);
      vo.paint(g);
      g.dispose();

      Set<Integer> colors = new TreeSet<>();

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            int argb = image.getRGB(x, y);

            if((argb >>> 24) == 0xFF) {
               colors.add(argb);
            }
         }
      }

      assertFalse(colors.isEmpty(), "premise: the outline has fully covered pixels");
      return colors;
   }

   private static String hex(int argb) {
      return String.format("#%08X", argb);
   }

   private record Drawn(int argb, float width, Object antialias) {
   }

   // records every stroke the paint draws, through every copy it makes
   private static final class Recording extends Graphics2DWrapper {
      Recording(Graphics2D g, List<Drawn> strokes) {
         super(g, true);
         this.strokes = strokes;
      }

      @Override
      public Graphics create() {
         return new Recording((Graphics2D) g.create(), strokes);
      }

      @Override
      public void draw(Shape s) {
         float width = getStroke() instanceof BasicStroke basic ? basic.getLineWidth() : -1;
         strokes.add(new Drawn(getColor().getRGB(), width,
                                getRenderingHint(RenderingHints.KEY_ANTIALIASING)));
         super.draw(s);
      }

      private final List<Drawn> strokes;
   }

   private static final int W = 400;
   private static final int H = 300;
   private static final Color FILL = new Color(0x0490FF);
   private static final Color LIGHT_LINE = new Color(0x85827A);
   private static final Color DARK_LINE = new Color(0x7E7B86);
   private static final Color SILVER = new Color(0xC0C0C0);
   private static final Object[][] ROWS = {
      { "Division", "Department", "Total" },
      { "East", "Sales", 100.0 },
      { "East", "Support", 200.0 },
      { "West", "Sales", 300.0 },
      { "West", "Support", 150.0 },
   };
}
