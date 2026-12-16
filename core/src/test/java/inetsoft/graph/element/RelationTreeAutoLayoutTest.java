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
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.coord.FacetCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.mxgraph.model.mxGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.visual.RelationVO;
import inetsoft.graph.geometry.RelationGeometry;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Rectangle2D;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An AUTO tree keeps the vertical layout unless it overflows the plot after the squeeze and
 * the horizontal layout overflows less (Bug #84005).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RelationTreeAutoLayoutTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // a tall, narrow card: the vertical row is far too wide, the horizontal column fits
   private static final int TALL_W = 200, TALL_H = 460;
   // a wide, short card: both overflow and the vertical row overflows less
   private static final int FLAT_W = 376, FLAT_H = 190;

   @Test
   void flipsWhenTheVerticalRowOverflowsAndTheColumnOverflowsLess() {
      Tree vertical = tree(fan(14), Mode.TOP_BOTTOM, true, TALL_W, TALL_H);
      Tree horizontal = tree(fan(14), Mode.LEFT_RIGHT, true, TALL_W, TALL_H);
      Tree auto = tree(fan(14), Mode.AUTO, true, TALL_W, TALL_H);

      assertTrue(vertical.overflow() > 1.2, "premise: the row overflows " + vertical.overflow());
      assertTrue(horizontal.overflow() < vertical.overflow(),
                 "premise: the column overflows less " + horizontal.overflow());
      assertTrue(auto.elem().isResolvedHorizontal());
      assertEquals(horizontal.geometry(), auto.geometry());
      assertTrue(auto.overflow() < vertical.overflow());
      // the input is not overwritten by the choice
      assertTrue(auto.elem().isTreeLayoutAuto());
      assertFalse(auto.elem().isHorizontal());
   }

   @Test
   void staysVerticalWhenTheColumnWouldOverflowMore() {
      Tree vertical = tree(fan(14), Mode.TOP_BOTTOM, true, FLAT_W, FLAT_H);
      Tree horizontal = tree(fan(14), Mode.LEFT_RIGHT, true, FLAT_W, FLAT_H);
      Tree auto = tree(fan(14), Mode.AUTO, true, FLAT_W, FLAT_H);

      assertTrue(vertical.overflow() > 1, "premise: the row overflows " + vertical.overflow());
      assertTrue(horizontal.overflow() > vertical.overflow(),
                 "premise: the column overflows more " + horizontal.overflow() + " vs " +
                 vertical.overflow());
      assertFalse(auto.elem().isResolvedHorizontal());
      assertEquals(vertical.geometry(), auto.geometry());
   }

   @Test
   void aTreeThatFitsVerticallyStaysVertical() {
      // fits unsqueezed, and fits only after the squeeze
      for(DefaultDataSet data : List.of(fan(4), canonical())) {
         for(int[] size : new int[][] { { FLAT_W, FLAT_H }, { TALL_W, TALL_H } }) {
            Tree vertical = tree(data, Mode.TOP_BOTTOM, true, size[0], size[1]);
            Tree auto = tree(data, Mode.AUTO, true, size[0], size[1]);

            if(vertical.overflow() <= 1) {
               assertFalse(auto.elem().isResolvedHorizontal(), size[0] + "x" + size[1]);
               assertEquals(vertical.geometry(), auto.geometry());
            }
         }
      }

      Tree fits = tree(canonical(), Mode.AUTO, true, FLAT_W, FLAT_H);
      assertTrue(fits.overflow() <= 1, "premise: squeezed to fit");
      assertFalse(fits.elem().isResolvedHorizontal());
   }

   @Test
   void aForestIsMeasuredByItsRealNodesOnly() {
      Tree vertical = tree(forest(), Mode.TOP_BOTTOM, true, TALL_W, TALL_H);
      Tree horizontal = tree(forest(), Mode.LEFT_RIGHT, true, TALL_W, TALL_H);
      Tree auto = tree(forest(), Mode.AUTO, true, TALL_W, TALL_H);

      assertTrue(vertical.overflow() > 1.2, "premise: the row overflows " + vertical.overflow());
      assertTrue(horizontal.overflow() < vertical.overflow(), "premise: the column is better");
      assertTrue(auto.elem().isResolvedHorizontal());
      assertEquals(horizontal.geometry(), auto.geometry());
      // two levels of real nodes, not three with the hidden root
      assertEquals(2, horizontal.levels(true));
      assertEquals(2, auto.levels(true));
   }

   @Test
   void aFacetedTreeStaysVertical() {
      RelationElement elem = element(Mode.AUTO);
      elem.setPlotFit(true);
      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      FacetCoord facet = new FacetCoord(new RectCoord(new CategoricalScale("Group"), null),
                                        new RelationCoord());
      egraph.setCoordinate(facet);
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(faceted(), 0, 0, TALL_W, TALL_H);
      assertNotNull(vgraph);

      assertTrue(elem.isTreeLayoutAuto());
      assertNull(elem.getLaidOutBox(), "premise: a faceted tree has no box");
      assertFalse(elem.isResolvedHorizontal());
      assertFalse(elem.isHorizontal());
   }

   @Test
   void aResizedOrClassicTreeKeepsTodaysVerticalLayout() {
      // plotFit is off for a classic chart and for an author-resized plot
      Tree plain = tree(fan(14), Mode.TOP_BOTTOM, false, TALL_W, TALL_H);
      Tree auto = tree(fan(14), Mode.AUTO, false, TALL_W, TALL_H);

      assertNull(auto.elem().getLaidOutBox());
      assertFalse(auto.elem().isResolvedHorizontal());
      assertEquals(plain.geometry(), auto.geometry());
   }

   @Test
   void explicitOrientationsAreNeverOverridden() {
      // the tall card is where AUTO flips, so an explicit vertical must not
      for(Mode mode : new Mode[] { Mode.TOP_BOTTOM, Mode.BOTTOM_TOP }) {
         Tree tree = tree(fan(14), mode, true, TALL_W, TALL_H);
         assertFalse(tree.elem().isTreeLayoutAuto());
         assertFalse(tree.elem().isResolvedHorizontal(), mode.name());
      }

      // and the flat card is where AUTO stays vertical, so an explicit horizontal must not
      for(Mode mode : new Mode[] { Mode.LEFT_RIGHT, Mode.RIGHT_LEFT }) {
         Tree tree = tree(fan(14), mode, true, FLAT_W, FLAT_H);
         assertFalse(tree.elem().isTreeLayoutAuto());
         assertTrue(tree.elem().isResolvedHorizontal(), mode.name());
         assertTrue(tree.elem().isHorizontal(), mode.name());
      }
   }

   @Test
   void theChoiceSurvivesTheReplotInTheGrownPlot() {
      for(boolean flips : new boolean[] { true, false }) {
         int w = flips ? TALL_W : FLAT_W;
         int h = flips ? TALL_H : FLAT_H;
         Tree first = tree(fan(14), Mode.AUTO, true, w, h);
         assertEquals(flips, first.elem().isResolvedHorizontal(), "premise: first choice");

         // plot again at the size the scrolling chart gives its expanded graph
         VGraph vgraph = first.vgraph();
         Rectangle2D graph = vgraph.getBounds();
         Rectangle2D plot = vgraph.getPlotBounds();
         int w2 = (int) (Math.max(vgraph.getMinPlotWidth(), plot.getWidth()) +
            graph.getWidth() - plot.getWidth());
         int h2 = (int) (Math.max(vgraph.getMinPlotHeight(), plot.getHeight()) +
            graph.getHeight() - plot.getHeight());
         Tree second = tree(fan(14), Mode.AUTO, true, w2, h2);

         assertEquals(flips, second.elem().isResolvedHorizontal(), "the replot keeps the choice");
         Tree explicit = tree(fan(14), flips ? Mode.LEFT_RIGHT : Mode.TOP_BOTTOM, true, w2, h2);
         assertEquals(explicit.geometry(), second.geometry());
      }
   }

   @Test
   void networkAndCircularLayoutsAreUnchanged() {
      for(RelationElement.Algorithm algorithm : new RelationElement.Algorithm[] {
         RelationElement.Algorithm.CIRCLE, RelationElement.Algorithm.ORGANIC })
      {
         Map<String, List<Double>> before = null;

         for(boolean auto : new boolean[] { false, true }) {
            RelationElement elem = element(auto ? Mode.AUTO : Mode.TOP_BOTTOM);
            elem.setAlgorithm(algorithm);
            elem.setPlotFit(true);
            EGraph egraph = new EGraph();
            egraph.addElement(elem);
            RelationCoord coord = new RelationCoord();
            egraph.setCoordinate(coord);
            VGraph vgraph = Plotter.getPlotter(egraph)
               .plotAndLayout(fan(14), 0, 0, TALL_W, TALL_H);
            Map<String, List<Double>> geometry = new Tree(coord, elem, vgraph).geometry();

            assertFalse(elem.isResolvedHorizontal(), algorithm.name());

            if(before == null) {
               before = geometry;
            }
            else {
               assertEquals(before, geometry, algorithm.name());
            }
         }
      }
   }

   @Test
   void theAutoInputIsPartOfTheElementContent() {
      RelationElement a = element(Mode.AUTO);
      RelationElement b = element(Mode.TOP_BOTTOM);

      assertFalse(a.equalsContent(b));
      assertTrue(a.equalsContent(element(Mode.AUTO)));
      assertTrue(b.equalsContent(element(Mode.TOP_BOTTOM)));
   }

   @Test
   void aTieKeepsTheVerticalLayout() {
      // equal overflow on the worse axis: strictly smaller is required to flip
      assertFalse(RelationElement.isHorizontalBetter(new double[] { 600, 100 },
                                                      new double[] { 100, 300 }, 300, 150));
      assertFalse(RelationElement.isHorizontalBetter(new double[] { 300, 100 },
                                                      new double[] { 100, 300 }, 150, 150));
      assertTrue(RelationElement.isHorizontalBetter(new double[] { 300, 100 },
                                                     new double[] { 100, 299 }, 150, 150));
      // the depth axis counts too: horizontal fits the breadth but not the depth
      assertFalse(RelationElement.isHorizontalBetter(new double[] { 200, 100 },
                                                      new double[] { 400, 100 }, 150, 150));
   }

   private enum Mode { AUTO, TOP_BOTTOM, BOTTOM_TOP, LEFT_RIGHT, RIGHT_LEFT }

   private static RelationElement element(Mode mode) {
      RelationElement elem = new RelationElement("From", "To");
      elem.setAlgorithm(RelationElement.Algorithm.COMPACT_TREE);
      elem.setSizeFrame(new StaticSizeFrame(1));
      elem.setNodeSizeFrame(new StaticSizeFrame(1));
      elem.setTreeLayoutAuto(mode == Mode.AUTO);
      elem.setHorizontal(mode == Mode.LEFT_RIGHT || mode == Mode.RIGHT_LEFT);
      elem.setFlipped(mode == Mode.BOTTOM_TOP || mode == Mode.RIGHT_LEFT);
      return elem;
   }

   private static Tree tree(DefaultDataSet data, Mode mode, boolean plotFit, int w, int h) {
      RelationElement elem = element(mode);
      elem.setPlotFit(plotFit);
      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      RelationCoord coord = new RelationCoord();
      egraph.setCoordinate(coord);

      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, w, h);
      assertNotNull(vgraph);
      return new Tree(coord, elem, vgraph);
   }

   // R with n leaves
   private static DefaultDataSet fan(int n) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "From", "To" });

      for(int i = 1; i <= n; i++) {
         rows.add(new Object[] { "R", "LR_" + i });
      }

      return new DefaultDataSet(rows.toArray(new Object[0][]));
   }

   // R with N1..N5, N1..N4 with two leaves each and N5 with one
   private static DefaultDataSet canonical() {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "From", "To" });
      int[] leaves = { 2, 2, 2, 2, 1 };

      for(int i = 1; i <= leaves.length; i++) {
         rows.add(new Object[] { "R", "N" + i });
      }

      for(int i = 1; i <= leaves.length; i++) {
         for(int j = 1; j <= leaves[i - 1]; j++) {
            rows.add(new Object[] { "N" + i, "LN" + i + "_" + j });
         }
      }

      return new DefaultDataSet(rows.toArray(new Object[0][]));
   }

   // two roots (a hidden forest root joins them), seven leaves each
   private static DefaultDataSet forest() {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "From", "To" });

      for(int g = 1; g <= 2; g++) {
         for(int i = 1; i <= 7; i++) {
            rows.add(new Object[] { "R" + g, "L" + g + "_" + i });
         }
      }

      return new DefaultDataSet(rows.toArray(new Object[0][]));
   }

   // two groups, each a root with nine leaves
   private static DefaultDataSet faceted() {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Group", "From", "To" });

      for(int g = 1; g <= 2; g++) {
         for(int i = 1; i <= 9; i++) {
            rows.add(new Object[] { "G" + g, "R" + g, "L" + g + "_" + i });
         }
      }

      return new DefaultDataSet(rows.toArray(new Object[0][]));
   }

   private record Tree(RelationCoord coord, RelationElement elem, VGraph vgraph) {
      // the worse of the width and height ratios of the tree's needed size to the plot
      double overflow() {
         Rectangle2D plot = vgraph.getPlotBounds();
         return Math.max(vgraph.getMinPlotWidth() / plot.getWidth(),
                         vgraph.getMinPlotHeight() / plot.getHeight());
      }

      // the node boxes in layout space, by node name, rounded
      Map<String, List<Double>> geometry() {
         Map<String, List<Double>> map = new TreeMap<>();

         for(Map.Entry<String, mxGeometry> e : nodes().entrySet()) {
            mxGeometry g = e.getValue();
            map.put(e.getKey(), List.of(round(g.getX()), round(g.getY()), round(g.getWidth()),
                                        round(g.getHeight())));
         }

         return map;
      }

      // the number of distinct node rows (or columns when alongX) of the leaves' tree
      int levels(boolean alongX) {
         Set<Long> set = new HashSet<>();

         for(mxGeometry g : nodes().values()) {
            set.add(Math.round(alongX ? g.getX() : g.getY()));
         }

         return set.size();
      }

      private Map<String, mxGeometry> nodes() {
         Map<String, mxGeometry> map = new HashMap<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof RelationVO vo &&
               vo.getGeometry() instanceof RelationGeometry geo)
            {
               map.put(String.valueOf(geo.getMxCell().getValue()),
                       geo.getMxCell().getGeometry());
            }
         }

         assertFalse(map.isEmpty(), "premise: nodes");
         return map;
      }

      private static double round(double v) {
         return Math.round(v * 1000) / 1000.0;
      }
   }
}
