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
import inetsoft.graph.GGraph;
import inetsoft.graph.aesthetic.TreemapSizeFrame;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.geometry.Geometry;
import inetsoft.graph.geometry.TreemapGeometry;
import inetsoft.graph.internal.Donut;
import inetsoft.graph.treemap.Rect;
import inetsoft.graph.treeviz.tree.circlemap.Circle;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Arc2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An icicle laid out top-down puts the first value of every level at the top of its parent; with
 * the flag off it keeps today's bottom-up layout. Logical y points up, so the top is the highest y.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class IcicleTopDownLayoutTest {
   private static final double H = Coordinate.GHEIGHT;
   private static final double W = Coordinate.GWIDTH;
   private static final double EPS = 1e-9;

   // rows in sort order: A (a1 1, a2 3), B (b1 2, b2 2), C (c1 4); total 12
   private static final Object[][] TWO_LEVELS = {
      { "Div", "Dept", "Size" },
      { "A", "a1", 1 }, { "A", "a2", 3 },
      { "B", "b1", 2 }, { "B", "b2", 2 },
      { "C", "c1", 4 },
   };

   private static final Object[][] THREE_LEVELS = {
      { "Div", "Dept", "Team", "Size" },
      { "A", "a1", "t1", 1 }, { "A", "a1", "t2", 2 }, { "A", "a2", "t3", 3 },
      { "B", "b1", "t4", 4 }, { "B", "b1", "t5", 1 }, { "B", "b1", "t6", 2 },
      { "C", "c1", "t7", 5 },
   };

   @Test
   void theFirstTopLevelValueIsTheTopBar() {
      List<Node> nodes = layout(icicle(true, "Div", "Dept"), TWO_LEVELS);
      List<Node> tops = level(nodes, 1);

      assertEquals(List.of("A", "B", "C"), names(tops), "premise: sort order");
      assertEquals(H, top(tops.get(0)), EPS, "A starts at the top of the plot");
      assertEquals(0, tops.get(2).r.getY(), EPS, "C ends at the bottom of the plot");

      for(int i = 1; i < tops.size(); i++) {
         assertTrue(tops.get(i - 1).r.getY() > tops.get(i).r.getY(),
                    names(tops) + " read top-down");
      }

      assertEquals(H * 4 / 12, tops.get(0).r.getHeight(), EPS, "A keeps its height");
      assertEquals(H * 4 / 12, tops.get(1).r.getHeight(), EPS, "B keeps its height");
      assertEquals(H * 4 / 12, tops.get(2).r.getHeight(), EPS, "C keeps its height");
   }

   @Test
   void theChildrenOfEveryBarReadTopDown() {
      List<Node> nodes = layout(icicle(true, "Div", "Dept"), TWO_LEVELS);
      Node a = level(nodes, 1).get(0);
      List<Node> kids = a.children;

      assertEquals(List.of("a1", "a2"), names(kids), "premise: sort order");
      assertEquals(top(a), top(kids.get(0)), EPS, "a1 is at the top of A");
      assertEquals(H * 1 / 12, kids.get(0).r.getHeight(), EPS);
      assertEquals(H * 3 / 12, kids.get(1).r.getHeight(), EPS);
      assertEquals(a.r.getY(), kids.get(1).r.getY(), EPS, "a2 is at the bottom of A");
      assertEveryLevelTopDown(nodes);
   }

   @Test
   void everyLevelOfADeeperIcicleReadsTopDown() {
      List<Node> nodes = layout(icicle(true, "Div", "Dept", "Team"), THREE_LEVELS);

      assertEquals(List.of("A", "B", "C"), names(level(nodes, 2)));
      assertEquals(List.of("a1", "a2", "b1", "c1"), names(level(nodes, 1)));
      assertEquals(List.of("t1", "t2", "t3", "t4", "t5", "t6", "t7"), names(level(nodes, 0)));
      assertEveryLevelTopDown(nodes);

      // levels stay in their columns
      for(Node n : nodes) {
         int col = 2 - n.level;
         assertEquals(W * col / 3, n.r.getX(), EPS, n.name);
         assertEquals(W / 3, n.r.getWidth(), EPS, n.name);
      }
   }

   @Test
   void theFlagOffKeepsTheFirstValueAtTheBottom() {
      List<Node> nodes = layout(icicle(false, "Div", "Dept"), TWO_LEVELS);
      List<Node> tops = level(nodes, 1);
      List<Node> leaves = level(nodes, 0);

      // today's layout, by hand: each level starts at the bottom of its parent
      double[][] topRects = { { 0, 0, W / 2, H * 4 / 12 }, { 0, H * 4 / 12, W / 2, H * 4 / 12 },
                              { 0, H * 8 / 12, W / 2, H * 4 / 12 } };
      double[] leafY = { 0, H * 1 / 12, H * 4 / 12, H * 6 / 12, H * 8 / 12 };
      double[] leafH = { H * 1 / 12, H * 3 / 12, H * 2 / 12, H * 2 / 12, H * 4 / 12 };

      assertEquals(List.of("A", "B", "C"), names(tops));
      assertEquals(List.of("a1", "a2", "b1", "b2", "c1"), names(leaves));

      for(int i = 0; i < tops.size(); i++) {
         assertRect(topRects[i], tops.get(i));
      }

      for(int i = 0; i < leaves.size(); i++) {
         assertRect(new double[] { W / 2, leafY[i], W / 2, leafH[i] }, leaves.get(i));
      }
   }

   @Test
   void topDownIsTodaysLayoutMirroredVertically() {
      List<Node> off = layout(icicle(false, "Div", "Dept", "Team"), THREE_LEVELS);
      List<Node> on = layout(icicle(true, "Div", "Dept", "Team"), THREE_LEVELS);

      assertEquals(off.size(), on.size());

      for(int i = 0; i < off.size(); i++) {
         Rectangle2D a = off.get(i).r;
         Rectangle2D b = on.get(i).r;

         assertEquals(off.get(i).name, on.get(i).name, "same node order");
         assertEquals(a.getX(), b.getX(), EPS, on.get(i).name);
         assertEquals(a.getWidth(), b.getWidth(), EPS, on.get(i).name);
         assertEquals(a.getHeight(), b.getHeight(), EPS, on.get(i).name);
         assertEquals(H - a.getY() - a.getHeight(), b.getY(), EPS, on.get(i).name);
      }
   }

   // the flag is read only by the icicle layout
   @ParameterizedTest
   @EnumSource(value = TreemapElement.Type.class, names = { "TREEMAP", "CIRCLE", "SUNBURST" })
   void otherMapTypesIgnoreTheFlag(TreemapElement.Type type) {
      TreemapElement off = new TreemapElement("Div", "Dept");
      TreemapElement on = new TreemapElement("Div", "Dept");
      off.setMapType(type);
      on.setMapType(type);
      on.setTopDown(true);

      List<String> a = shapes(geometries(off, new DefaultDataSet(TWO_LEVELS)));
      List<String> b = shapes(geometries(on, new DefaultDataSet(TWO_LEVELS)));

      assertFalse(a.isEmpty(), "premise: shapes laid out");
      assertEquals(a, b);
   }

   @Test
   void theFlagIsPartOfTheContentAndIsCloned() {
      TreemapElement off = icicle(false, "Div", "Dept");
      TreemapElement on = icicle(true, "Div", "Dept");

      assertFalse(off.isTopDown(), "off by default");
      assertTrue(off.equalsContent(icicle(false, "Div", "Dept")));
      assertFalse(off.equalsContent(on));
      assertTrue(((TreemapElement) on.clone()).isTopDown());
   }

   private static TreemapElement icicle(boolean topDown, String... dims) {
      TreemapElement elem = new TreemapElement(dims);
      elem.setMapType(TreemapElement.Type.ICICLE);
      elem.setTopDown(topDown);
      return elem;
   }

   private static void assertRect(double[] expected, Node node) {
      assertEquals(expected[0], node.r.getX(), EPS, node.name + " x");
      assertEquals(expected[1], node.r.getY(), EPS, node.name + " y");
      assertEquals(expected[2], node.r.getWidth(), EPS, node.name + " w");
      assertEquals(expected[3], node.r.getHeight(), EPS, node.name + " h");
   }

   // each parent's children fill it from its top, in sort order, with no gap
   private static void assertEveryLevelTopDown(List<Node> nodes) {
      for(Node parent : nodes) {
         if(parent.children.isEmpty()) {
            continue;
         }

         double y = top(parent);

         for(Node kid : parent.children) {
            assertEquals(y, top(kid), EPS, kid.name + " follows the one above it in " +
                         parent.name);
            y = kid.r.getY();
         }

         assertEquals(parent.r.getY(), y, EPS, "the last child ends at the bottom of " +
                      parent.name);
      }
   }

   private static double top(Node node) {
      return node.r.getY() + node.r.getHeight();
   }

   private static List<Node> level(List<Node> nodes, int level) {
      return nodes.stream().filter(n -> n.level == level).toList();
   }

   private static List<String> names(List<Node> nodes) {
      return nodes.stream().map(n -> n.name).toList();
   }

   // the drawn nodes in creation (sort) order, each with its children
   private static List<Node> layout(TreemapElement elem, Object[][] rows) {
      DefaultDataSet data = new DefaultDataSet(rows);
      List<Node> nodes = new ArrayList<>();
      List<Node> path = new ArrayList<>();
      int depth = elem.getTreeDimCount();

      for(TreemapGeometry g : geometries(elem, data)) {
         int k = depth - g.getLevel() - 1;
         String dim = elem.getTreeDim(k);
         Object value = data.getData(dim, g.getRowIndex());
         Node node = new Node(String.valueOf(value), g.getLevel(),
                              (Rectangle2D) g.getMapItem().getShape());

         while(path.size() > k) {
            path.remove(path.size() - 1);
         }

         if(k > 0) {
            path.get(k - 1).children.add(node);
         }

         path.add(node);
         nodes.add(node);
      }

      return nodes;
   }

   private static List<TreemapGeometry> geometries(TreemapElement elem, DefaultDataSet data) {
      TreemapSizeFrame size = new TreemapSizeFrame("Size");
      size.init(data);
      elem.setSizeFrame(size);

      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      RectCoord coord = new RectCoord();
      egraph.setCoordinate(coord);
      GGraph ggraph = egraph.createGGraph(coord, data);
      List<TreemapGeometry> result = new ArrayList<>();

      for(int i = 0; i < ggraph.getGeometryCount(); i++) {
         Geometry g = ggraph.getGeometry(i);

         if(g instanceof TreemapGeometry tg) {
            result.add(tg);
         }
      }

      return result;
   }

   // an exact description of each laid-out shape
   private static List<String> shapes(List<TreemapGeometry> geoms) {
      List<String> out = new ArrayList<>();

      for(TreemapGeometry g : geoms) {
         Object shape = g.getMapItem().getShape();

         if(shape instanceof Donut donut) {
            out.add(arc(donut.getOuterArc()) + " " + arc(donut.getInnerArc()));
         }
         else if(shape instanceof Circle circle) {
            out.add(circle.cx + "," + circle.cy + "," + circle.radius);
         }
         else if(shape instanceof Rectangle2D rect) {
            out.add(rect.getX() + "," + rect.getY() + "," + rect.getWidth() + "," +
                    rect.getHeight());
         }
         else {
            Rect r = g.getMapItem().getBounds();
            out.add(r.x + "," + r.y + "," + r.w + "," + r.h);
         }
      }

      return out;
   }

   private static String arc(Arc2D arc) {
      return arc.getX() + "," + arc.getY() + "," + arc.getWidth() + "," + arc.getHeight() + "," +
         arc.getAngleStart() + "," + arc.getAngleExtent();
   }

   private static final class Node {
      Node(String name, int level, Rectangle2D r) {
         this.name = name;
         this.level = level;
         this.r = r;
      }

      final String name;
      final int level;
      final Rectangle2D r;
      final List<Node> children = new ArrayList<>();
   }
}
