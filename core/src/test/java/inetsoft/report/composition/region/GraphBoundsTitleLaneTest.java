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
package inetsoft.report.composition.region;

import inetsoft.graph.*;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Rectangle2D;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83488: the bounds of a graph with a row of y titles (all y-up). The row sticks up out of
 * the content bounds, the areas below it start at the content top less the row's cost (laneNet),
 * and the title bounds are the title's own rectangle (issue section 5 item 7).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphBoundsTitleLaneTest {
   // the y title bounds are the title's rectangle, as is
   @Test
   void theTitleBoundsAreTheTitleRectangle() {
      VGraph vgraph = layout(bar(12, "Sales", false), 320, 240);
      GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);

      assertTrue(vgraph.isYTitleLane());
      assertEquals(vgraph.getYTitle().getBounds(), bounds.getYTitleBounds());
      // it reaches above the content top
      assertTrue(bounds.getYTitleBounds().getMaxY() > bounds.getContentBounds().getMaxY()
                 || vgraph.getTitleLaneUp() <= 0);
   }

   // the content bounds are not reduced, the area below the row ends laneNet lower
   @Test
   void theX2AreaStartsBelowTheRow() {
      for(double inset : new double[] { 12, 24, 0 }) {
         VGraph vgraph = layout(bar(inset, "Sales", false), 320, 240);
         GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);
         double net = vgraph.getTitleLaneNet();

         // no x2 title: a zero-height box at the top of the area below the row
         Rectangle2D x2 = bounds.getX2TitleBounds();
         assertEquals(bounds.getContentBounds().getMaxY() - net, x2.getY(), 1.01,
                      "inset " + inset + " net " + net);
         assertEquals(0, x2.getHeight(), 0);
      }
   }

   // the top x axis tile, with no x2 title, must not swallow the row
   @Test
   void theTopAxisDoesNotSwallowTheRow() {
      VGraph vgraph = layout(bar(12, "Sales", false), 320, 240);
      GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);
      Rectangle2D top = bounds.getAxisBounds(Coordinate.TOP_AXIS);

      assertTrue(vgraph.getTitleLaneNet() > 1, "premise");
      assertTrue(top.getHeight() < vgraph.getTitleLaneNet(), "top axis tile " + top);
      assertTrue(top.getMaxY() <= bounds.getContentBounds().getMaxY() - vgraph.getTitleLaneNet()
                 + 2, "top axis tile " + top);
   }

   // with a cost of 0 the area below the row is the content
   @Test
   void aRowOfNoCostLeavesTheContentAsIs() {
      VGraph vgraph = layout(bar(24, "Sales", false), 320, 240);
      GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);

      assertEquals(0, vgraph.getTitleLaneNet(), 0);
      assertEquals(bounds.getContentBounds().getMaxY(), bounds.getX2TitleBounds().getY(), 0.01);
   }

   // the left and right axis tiles have no strip beside them
   @Test
   void theAxisTilesReserveNoStrip() {
      VGraph vgraph = layout(bar(12, "Sales", true), 320, 240);
      GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);
      Rectangle2D content = bounds.getContentBounds();
      Rectangle2D plot = bounds.getPlotBounds();
      Rectangle2D left = bounds.getAxisBounds(Coordinate.LEFT_AXIS);
      Rectangle2D right = bounds.getAxisBounds(Coordinate.RIGHT_AXIS);

      assertEquals(content.getX(), left.getX(), 0.01);
      assertEquals(plot.getX() - content.getX(), left.getWidth(), 0.01);
      assertEquals(content.getMaxX() - plot.getMaxX(), right.getWidth(), 1.01);
   }

   // a facet grid: one title, as is, and the left axis column starts at the content edge, so the
   // border column is carried once (by the axis tile, not by a second title strip)
   @Test
   void aFacetGridHasOneTitleAndNoSecondBorderStrip() {
      Object[][] rows = { { "Region", "State", "Sales" }, { "E", "A", 10.0 }, { "E", "B", 20.0 },
                          { "W", "A", 30.0 }, { "W", "B", 40.0 } };
      RectCoord outer = new RectCoord(GTool.createFakeScale(null), new CategoricalScale("Region"));
      FacetCoord coord = new FacetCoord(outer, new RectCoord(new CategoricalScale("State"),
                                                             new LinearScale("Sales")));
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("State", "Sales"));
      graph.setCoordinate(coord);
      graph.setTopInset(12);
      graph.getYTitleSpec().setLabel("Sales");
      graph.getYTitleSpec().setLabelGap(4);
      graph.setYTitleLane(true);
      graph.setYTitleLaneGap(8);
      graph.setYTitleLaneTopGap(VGraph.LANE_TITLE_MIN_GAP);
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, 400,
                                                              300);
      GraphBounds bounds = new GraphBounds(vgraph, vgraph, null);

      assertTrue(vgraph.isYTitleLane());
      assertNotNull(vgraph.getYTitle());
      assertEquals(vgraph.getYTitle().getBounds(), bounds.getYTitleBounds(),
                   "the title tile is never widened into a full-height border strip");
      assertEquals(bounds.getContentBounds().getX(),
                   bounds.getAxisBounds(Coordinate.LEFT_AXIS).getX(), 0.01);
   }

   // no expanded graph (a chart that stopped scrolling, asked for a stale corner tile): empty
   // corners, not an NPE
   @Test
   void noExpandedGraphGivesEmptyFacetCorners() {
      VGraph vgraph = layout(bar(12, "Sales", true), 320, 240);
      GraphBounds bounds = new GraphBounds(null, vgraph, null);
      Rectangle2D empty = new Rectangle2D.Double(0, 0, 0, 0);

      assertTrue(vgraph.isYTitleLane(), "premise");
      assertEquals(empty, bounds.getFacetBLBounds());
      assertEquals(empty, bounds.getFacetBRBounds());
      assertEquals(empty, bounds.getFacetTLBounds());
      assertEquals(empty, bounds.getFacetTRBounds());
   }

   private static VGraph layout(EGraph graph, int w, int h) {
      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows()), 0, 0, w, h);
   }

   private static Object[][] rows() {
      return new Object[][] { { "State", "Sales" }, { "A", 10.0 }, { "B", 20.0 }, { "C", 30.0 } };
   }

   private static EGraph bar(double inset, String ytitle, boolean y2) {
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("State", "Sales"));
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")));
      graph.setTopInset(inset);
      graph.getYTitleSpec().setLabel(ytitle);
      graph.getYTitleSpec().setLabelGap(4);

      if(y2) {
         graph.getY2TitleSpec().setLabel("Other");
         graph.getY2TitleSpec().setLabelGap(4);
      }

      graph.setYTitleLane(true);
      graph.setYTitleLaneGap(8);
      graph.setYTitleLaneTopGap(VGraph.LANE_TITLE_MIN_GAP);
      return graph;
   }
}
