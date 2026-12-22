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
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.geometry.RelationGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Point2D;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84973: a circular network places each root next to the nodes it points to, instead of
 * all of the roots next to each other, and the undrawn root of a forest takes no place.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RelationElementCircleOrderTest {
   @Test
   void eachRootIsFollowedByItsTargets() {
      List<String> circle = circleOrder(new Object[][] {
         { "Source", "Target" },
         { "A", "a1" }, { "A", "a2" }, { "A", "a3" },
         { "B", "b1" }, { "B", "b2" }, { "B", "b3" },
         { "C", "c1" }, { "C", "c2" }, { "C", "c3" },
      });

      assertEquals(12, circle.size(), "nodes on the circle: " + circle);
      assertArc(circle, "A", "a1", "a2", "a3");
      assertArc(circle, "B", "b1", "b2", "b3");
      assertArc(circle, "C", "c1", "c2", "c3");
   }

   // a tree of two levels and a cycle that no root leads to
   @Test
   void aCycleWithoutARootIsStillPlaced() {
      List<String> circle = circleOrder(new Object[][] {
         { "Source", "Target" },
         { "A", "a1" }, { "A", "a2" }, { "a1", "a11" },
         { "B", "b1" },
         { "x", "y" }, { "y", "z" }, { "z", "x" },
      });

      assertEquals(9, circle.size(), "nodes on the circle: " + circle);
      assertArc(circle, "A", "a1", "a11", "a2");
      assertArc(circle, "B", "b1");
      // the cycle has no root, so it may start at any of its nodes
      assertTrue(hasArc(circle, "x", "y", "z") || hasArc(circle, "y", "z", "x") ||
                 hasArc(circle, "z", "x", "y") || hasArc(circle, "z", "y", "x") ||
                 hasArc(circle, "y", "x", "z") || hasArc(circle, "x", "z", "y"),
                 "cycle is not an arc of " + circle);
   }

   // the nodes are next to each other on the circle, in the order given, in one direction
   private static void assertArc(List<String> circle, String... nodes) {
      List<String> reversed = new ArrayList<>(circle);
      Collections.reverse(reversed);

      assertTrue(hasArc(circle, nodes) || hasArc(reversed, nodes),
                 Arrays.toString(nodes) + " is not an arc of " + circle);
   }

   private static boolean hasArc(List<String> circle, String... nodes) {
      List<String> twice = new ArrayList<>(circle);
      twice.addAll(circle);
      return Collections.indexOfSubList(twice, Arrays.asList(nodes)) >= 0;
   }

   // the node names by their angle around the circle, checking that they are evenly spaced
   private static List<String> circleOrder(Object[][] rows) {
      DefaultDataSet data = new DefaultDataSet(rows);
      CategoricalScale sourceScale = new CategoricalScale("Source");
      sourceScale.init(data);
      CategoricalScale targetScale = new CategoricalScale("Target");
      targetScale.init(data);

      RelationElement element = new RelationElement("Source", "Target");
      element.setAlgorithm(RelationElement.Algorithm.CIRCLE);
      element.setSizeFrame(new StaticSizeFrame());
      element.setNodeSizeFrame(new StaticSizeFrame());

      EGraph egraph = new EGraph();
      egraph.addElement(element);
      RectCoord coord = new RectCoord(sourceScale, targetScale);
      egraph.setCoordinate(coord);
      GGraph ggraph = egraph.createGGraph(coord, data);
      Map<String, Point2D> centers = new HashMap<>();

      for(int i = 0; i < ggraph.getGeometryCount(); i++) {
         if(ggraph.getGeometry(i) instanceof RelationGeometry node) {
            var box = node.getMxCell().getGeometry();
            centers.put(String.valueOf(node.getMxCell().getValue()),
                        new Point2D.Double(box.getCenterX(), box.getCenterY()));
         }
      }

      // evenly spaced points are centred on the circle's center
      double cx = centers.values().stream().mapToDouble(Point2D::getX).average().orElseThrow();
      double cy = centers.values().stream().mapToDouble(Point2D::getY).average().orElseThrow();
      Map<String, Double> angles = new HashMap<>();
      centers.forEach((name, p) -> angles.put(name, Math.atan2(p.getY() - cy, p.getX() - cx)));
      List<String> order = new ArrayList<>(angles.keySet());
      order.sort(Comparator.comparing(angles::get));
      double step = 2 * Math.PI / order.size();

      for(int i = 1; i < order.size(); i++) {
         assertEquals(step, angles.get(order.get(i)) - angles.get(order.get(i - 1)), 0.01,
                      "gap before " + order.get(i) + " in " + order);
      }

      return order;
   }
}
