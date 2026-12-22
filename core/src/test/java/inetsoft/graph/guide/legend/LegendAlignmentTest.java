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
package inetsoft.graph.guide.legend;

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.CategoricalShapeFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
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
 * A top or bottom legend row aligns to the plot's horizontal extent, a left or right column to its
 * vertical extent, and an unset alignment keeps the layout as it was.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendAlignmentTest {
   @Test
   void startPutsTheLegendAtThePlotsLeftEdge() {
      VGraph today = chart(GraphConstants.TOP, null, false, 500);
      assertTrue(Math.abs(legend(today, 0).getX() - today.getPlotBounds().getX()) > 5,
                 "premise: today's legend is not at the plot's edge");

      VGraph vgraph = chart(GraphConstants.TOP, GraphConstants.LEFT_ALIGNMENT, false, 500);
      assertEquals(vgraph.getPlotBounds().getX(), legend(vgraph, 0).getX(), 0.5);
   }

   @Test
   void endPutsItAtThePlotsRightEdge() {
      VGraph vgraph = chart(GraphConstants.TOP, GraphConstants.RIGHT_ALIGNMENT, false);
      assertEquals(vgraph.getPlotBounds().getMaxX(), legend(vgraph, 0).getMaxX(), 0.5);
   }

   @Test
   void centreCentresItOnThePlot() {
      VGraph today = chart(GraphConstants.TOP, null, false);
      assertTrue(Math.abs(legend(today, 0).getCenterX() - today.getPlotBounds().getCenterX()) > 5,
                 "premise: today's legend centres on the chart, not the plot");

      VGraph vgraph = chart(GraphConstants.TOP, GraphConstants.CENTER_ALIGNMENT, false);
      assertEquals(vgraph.getPlotBounds().getCenterX(), legend(vgraph, 0).getCenterX(), 0.5);
   }

   @Test
   void twoLegendsSitSideBySideFromThePlotEdge() {
      VGraph vgraph = chart(GraphConstants.TOP, GraphConstants.LEFT_ALIGNMENT, true, 500);
      assertEquals(2, vgraph.getLegendGroup().getLegendCount(), "premise: two legends");
      Rectangle2D plot = vgraph.getPlotBounds();
      Rectangle2D first = legend(vgraph, 0);
      Rectangle2D second = legend(vgraph, 1);

      assertEquals(plot.getX(), first.getX(), 0.5);
      assertEquals(first.getMaxX(), second.getX(), 0.5);
      assertTrue(first.getWidth() + second.getWidth() < plot.getWidth(),
                 "each legend takes its content width, not a share of the row");
      assertContentWidthRow(vgraph);
   }

   @Test
   void bottomFollowsTheSameRule() {
      VGraph start = chart(GraphConstants.BOTTOM, GraphConstants.LEFT_ALIGNMENT, false);
      assertEquals(start.getPlotBounds().getX(), legend(start, 0).getX(), 0.5);

      VGraph end = chart(GraphConstants.BOTTOM, GraphConstants.RIGHT_ALIGNMENT, false);
      assertEquals(end.getPlotBounds().getMaxX(), legend(end, 0).getMaxX(), 0.5);
   }

   @Test
   void unsetIsToday() {
      for(int layout : new int[] { GraphConstants.TOP, GraphConstants.BOTTOM }) {
         for(boolean two : new boolean[] { false, true }) {
            assertSameLayout(chart(layout, null, two), chart(layout, 0, two));
         }
      }
   }

   // the graph's y axis points up: the top of the plot is its largest y

   @Test
   void aSideLegendStartsAtThePlotsTop() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         VGraph v = chart(layout, GraphConstants.LEFT_ALIGNMENT, false);
         assertEquals(v.getPlotBounds().getMaxY(), legend(v, 0).getMaxY(), 0.5, "layout " + layout);
      }
   }

   @Test
   void aSideLegendEndsAtThePlotsBottom() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         VGraph today = chart(layout, null, false);
         assertTrue(Math.abs(legend(today, 0).getY() - today.getPlotBounds().getY()) > 5,
                    "premise: today's side legend is not at the plot's bottom");

         VGraph v = chart(layout, GraphConstants.RIGHT_ALIGNMENT, false);
         assertEquals(v.getPlotBounds().getY(), legend(v, 0).getY(), 0.5, "layout " + layout);
      }
   }

   @Test
   void aSideLegendCentresOnThePlot() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         VGraph v = chart(layout, GraphConstants.CENTER_ALIGNMENT, false);
         assertEquals(v.getPlotBounds().getCenterY(), legend(v, 0).getCenterY(), 0.5,
                      "layout " + layout);
      }
   }

   @Test
   void startIsTodaysSideLayoutToWithinAPixel() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         for(boolean two : new boolean[] { false, true }) {
            VGraph today = chart(layout, null, two);
            VGraph start = chart(layout, GraphConstants.LEFT_ALIGNMENT, two);

            for(int i = 0; i < today.getLegendGroup().getLegendCount(); i++) {
               assertEquals(legend(today, i).getY(), legend(start, i).getY(), 2, "legend " + i);
               assertEquals(legend(today, i).getX(), legend(start, i).getX(), 0.5, "legend " + i);
            }
         }
      }
   }

   @Test
   void stackedSideLegendsMoveTogether() {
      VGraph v = chart(GraphConstants.RIGHT, GraphConstants.RIGHT_ALIGNMENT, true);
      assertEquals(2, v.getLegendGroup().getLegendCount(), "premise: two legends");
      Rectangle2D first = legend(v, 0);
      Rectangle2D second = legend(v, 1);
      Rectangle2D lower = first.getY() < second.getY() ? first : second;
      Rectangle2D upper = lower == first ? second : first;

      assertEquals(v.getPlotBounds().getY(), lower.getY(), 0.5);
      assertEquals(lower.getMaxY(), upper.getY(), 0.5, "the stack stays contiguous");
   }

   @Test
   void aSideLegendKeepsItsHorizontalPlace() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         VGraph a = chart(layout, null, false);
         VGraph b = chart(layout, GraphConstants.RIGHT_ALIGNMENT, false);
         assertEquals(legend(a, 0).getX(), legend(b, 0).getX(), 0.5);
         assertEquals(legend(a, 0).getWidth(), legend(b, 0).getWidth(), 0.5);
         assertEquals(a.getPlotBounds(), b.getPlotBounds());
      }
   }

   @Test
   void aSideStackTallerThanThePlotStaysInTheGroup() {
      VGraph v = chart(GraphConstants.RIGHT, GraphConstants.RIGHT_ALIGNMENT, true, 400, false, 90);
      Rectangle2D g = v.getLegendGroup().getBounds();

      for(int i = 0; i < v.getLegendGroup().getLegendCount(); i++) {
         assertTrue(legend(v, i).getY() >= g.getY() - 0.5);
         assertTrue(legend(v, i).getMaxY() <= g.getMaxY() + 0.5);
      }
   }

   @Test
   void unsetSideIsToday() {
      for(int layout : new int[] { GraphConstants.LEFT, GraphConstants.RIGHT }) {
         for(boolean two : new boolean[] { false, true }) {
            assertSameLayout(chart(layout, null, two), chart(layout, 0, two));
         }
      }
   }

   @Test
   void aWiderRowStartsAtThePlotEdgeOrTheGroupsWhenItCannotFromThePlot() {
      VGraph v = wideRow(GraphConstants.LEFT_ALIGNMENT);
      assertContentWidthRow(v);
      double plotX = v.getPlotBounds().getX();
      double want = plotX + rowNeed(v) <= groupMaxX(v) ? plotX : v.getLegendGroup().getBounds().getX();
      assertEquals(want, rowMinX(v), 0.5);
      assertTrue(rowMaxX(v) <= groupMaxX(v) + 0.5);
   }

   @Test
   void aWiderRowEndsAtThePlotEdgeAndExtendsLeft() {
      VGraph v = wideRow(GraphConstants.RIGHT_ALIGNMENT);
      assertContentWidthRow(v);
      assertEquals(expectedX(v, v.getPlotBounds().getMaxX() - rowNeed(v)), rowMinX(v), 0.5);
      assertTrue(rowMinX(v) < v.getPlotBounds().getX() - 1);
      assertTrue(rowMinX(v) >= v.getLegendGroup().getBounds().getX() - 0.5);
   }

   @Test
   void aWiderRowCentresOnThePlotOrOnTheGroupWhenItCannotFromThePlot() {
      VGraph v = wideRow(GraphConstants.CENTER_ALIGNMENT);
      assertContentWidthRow(v);
      Rectangle2D g = v.getLegendGroup().getBounds();
      double onPlot = v.getPlotBounds().getCenterX() - rowNeed(v) / 2;
      double want = onPlot >= g.getX() && onPlot + rowNeed(v) <= g.getMaxX() ? onPlot
         : g.getX() + (g.getWidth() - rowNeed(v)) / 2;
      assertEquals(want, rowMinX(v), 0.5);
   }

   @Test
   void centreLeavesEqualGapsWhenTheRowCannotCentreOnThePlot() {
      VGraph v = rowThatCannotCentreOnThePlot();
      assertContentWidthRow(v);
      Rectangle2D g = v.getLegendGroup().getBounds();
      assertEquals(rowMinX(v) - g.getX(), g.getMaxX() - rowMaxX(v), 0.5, "equal gaps");
      assertTrue(rowMinX(v) - g.getX() > 1, "a gap on each side");
   }

   @Test
   void aRowWiderThanTheChartFallsBackToToday() {
      VGraph a = chart(GraphConstants.TOP, GraphConstants.LEFT_ALIGNMENT, true, 60);
      VGraph b = chart(GraphConstants.TOP, null, true, 60);
      assertTrue(rowNeed(a) > a.getLegendGroup().getBounds().getWidth(), "premise: row > chart");
      assertSameLayout(b, a);
   }

   @Test
   void aWiderRowStartsExactlyAtThePlotEdgeWhenItFitsToTheGroupEdge() {
      VGraph v = insetRow(GraphConstants.LEFT_ALIGNMENT);
      assertContentWidthRow(v);
      assertEquals(v.getPlotBounds().getX(), rowMinX(v), 0.5);
      assertTrue(rowMaxX(v) > v.getPlotBounds().getMaxX() + 1);
      assertTrue(rowMaxX(v) <= groupMaxX(v) + 0.5);
   }

   @Test
   void aWiderRowEndsExactlyAtThePlotEdgeWhenItFitsToTheGroupEdge() {
      VGraph v = insetRow(GraphConstants.RIGHT_ALIGNMENT);
      assertContentWidthRow(v);
      assertEquals(v.getPlotBounds().getMaxX(), rowMaxX(v), 0.5);
      assertTrue(rowMinX(v) < v.getPlotBounds().getX() - 1);
      assertTrue(rowMinX(v) >= v.getLegendGroup().getBounds().getX() - 0.5);
   }

   @Test
   void aWiderRowCentresExactlyOnThePlotWhenItFitsTheGroup() {
      VGraph v = insetRow(GraphConstants.CENTER_ALIGNMENT);
      assertContentWidthRow(v);
      assertEquals(v.getPlotBounds().getCenterX(), (rowMinX(v) + rowMaxX(v)) / 2, 0.5);
   }

   @Test
   void aWiderRowEndingPastTheGroupsLeftEdgeEndsAtTheGroupsRightEdge() {
      VGraph v = leftClampRow();
      assertContentWidthRow(v);
      assertTrue(v.getPlotBounds().getMaxX() - rowNeed(v) < v.getLegendGroup().getBounds().getX() - 1,
                 "premise: ending at the plot's right edge would start left of the group");
      assertEquals(groupMaxX(v), rowMaxX(v), 0.5);
      assertTrue(rowMinX(v) >= v.getLegendGroup().getBounds().getX() - 0.5);
   }

   @Test
   void startAtTheGroupsLeftEdgeWhenTheRowCannotStartAtThePlot() {
      VGraph v = rowPastTheGroupFromThePlot(GraphConstants.LEFT_ALIGNMENT);
      assertEquals(v.getLegendGroup().getBounds().getX(), rowMinX(v), 0.5);
      assertTrue(rowMaxX(v) <= groupMaxX(v) + 0.5);
   }

   @Test
   void endAtTheGroupsRightEdgeWhenTheRowCannotEndAtThePlot() {
      VGraph v = rowPastTheGroupFromThePlot(GraphConstants.RIGHT_ALIGNMENT);
      assertEquals(groupMaxX(v), rowMaxX(v), 0.5);
      assertTrue(rowMinX(v) >= v.getLegendGroup().getBounds().getX() - 0.5);
   }

   // many entries on a chart with a right axis: a row wider than the plot that fits the group but
   // not from the plot's left edge nor to its right edge
   private static VGraph rowPastTheGroupFromThePlot(int alignment) {
      for(int w = 300; w <= 900; w += 5) {
         VGraph c = chart(GraphConstants.TOP, alignment, true, w, true, 240, 10);
         double need = rowNeed(c);
         Rectangle2D plot = c.getPlotBounds();
         Rectangle2D g = c.getLegendGroup().getBounds();

         if(need > plot.getWidth() + 2 && need <= g.getWidth() - 2 &&
            plot.getX() + need > g.getMaxX() + 2 && plot.getMaxX() - need < g.getX() - 2)
         {
            return c;
         }
      }

      fail("no width gives a row that fits neither way from the plot");
      return null;
   }

   // a row that fits the group with a gap to spare but would run past it centred on the plot
   private static VGraph rowThatCannotCentreOnThePlot() {
      for(int w = 100; w <= 900; w += 2) {
         VGraph v = chart(GraphConstants.TOP, GraphConstants.CENTER_ALIGNMENT, true, w);
         double need = rowNeed(v);
         Rectangle2D g = v.getLegendGroup().getBounds();
         double onPlot = v.getPlotBounds().getCenterX() - need / 2;

         if(need <= g.getWidth() - 4 &&
            (onPlot < g.getX() - 2 || onPlot + need > g.getMaxX() + 2))
         {
            return v;
         }
      }

      fail("no width gives a row that fits the group but cannot centre on the plot");
      return null;
   }

   // a row that fits the group but not between its left edge and the plot's right edge
   private static VGraph leftClampRow() {
      for(int w = 100; w <= 460; w += 2) {
         VGraph v = chart(GraphConstants.TOP, GraphConstants.RIGHT_ALIGNMENT, true, w, true);
         double need = rowNeed(v);
         Rectangle2D plot = v.getPlotBounds();
         Rectangle2D g = v.getLegendGroup().getBounds();

         if(plot.getX() > g.getX() + 2 && need > plot.getMaxX() - g.getX() + 2 &&
            need <= g.getWidth() - 2)
         {
            return v;
         }
      }

      fail("no width gives a row that needs the left clamp");
      return null;
   }

   // a right-axis chart whose row is wider than the plot and fits on both sides of the plot
   private static VGraph insetRow(int alignment) {
      for(int w = 100; w <= 460; w += 2) {
         VGraph v = chart(GraphConstants.TOP, alignment, true, w, true);
         double need = rowNeed(v);
         Rectangle2D plot = v.getPlotBounds();
         Rectangle2D g = v.getLegendGroup().getBounds();

         if(need > plot.getWidth() + 2 && plot.getX() + need <= g.getMaxX() - 2 &&
            plot.getMaxX() - need >= g.getX() + 2 &&
            plot.getCenterX() - need / 2 >= g.getX() + 2 &&
            plot.getCenterX() + need / 2 <= g.getMaxX() - 2)
         {
            return v;
         }
      }

      fail("no width gives a row wider than the plot that fits around it");
      return null;
   }

   // a chart width where the two-legend row is wider than the plot but fits the chart
   private static VGraph wideRow(int alignment) {
      for(int w = 100; w <= 460; w += 2) {
         VGraph v = chart(GraphConstants.TOP, alignment, true, w);
         double need = rowNeed(v);

         if(need > v.getPlotBounds().getWidth() + 2 &&
            need <= v.getLegendGroup().getBounds().getWidth() - 2)
         {
            return v;
         }
      }

      fail("no width gives a row wider than the plot but within the chart");
      return null;
   }

   private static void assertContentWidthRow(VGraph v) {
      assertEquals(rowNeed(v), rowMaxX(v) - rowMinX(v), 0.5, "legends keep their content widths");
   }

   // the wanted left edge, shifted just enough to keep the row inside the group
   private static double expectedX(VGraph v, double wanted) {
      Rectangle2D g = v.getLegendGroup().getBounds();
      return Math.max(g.getX(), Math.min(g.getMaxX() - rowNeed(v), wanted));
   }

   private static double rowNeed(VGraph v) {
      LegendGroup g = v.getLegendGroup();
      double h = g.getBounds().getHeight();
      double w = g.getBounds().getWidth();
      double t = 0;

      for(int i = 0; i < g.getLegendCount(); i++) {
         t += g.getLegend(i).getPreferredWidth(h, w);
      }

      return t;
   }

   private static double rowMinX(VGraph v) {
      return legend(v, 0).getX();
   }

   private static double rowMaxX(VGraph v) {
      return legend(v, v.getLegendGroup().getLegendCount() - 1).getMaxX();
   }

   private static double groupMaxX(VGraph v) {
      return v.getLegendGroup().getBounds().getMaxX();
   }

   private static void assertSameLayout(VGraph expected, VGraph actual) {
      LegendGroup group = expected.getLegendGroup();
      assertEquals(group.getLegendCount(), actual.getLegendGroup().getLegendCount());
      assertEquals(group.getBounds(), actual.getLegendGroup().getBounds());
      assertEquals(expected.getPlotBounds(), actual.getPlotBounds());

      for(int i = 0; i < group.getLegendCount(); i++) {
         assertEquals(legend(expected, i), legend(actual, i), "legend " + i);
      }
   }

   private static Rectangle2D legend(VGraph vgraph, int index) {
      return vgraph.getLegendGroup().getLegend(index).getBounds();
   }

   // a null alignment leaves the property untouched; two adds a shape legend
   private static VGraph chart(int layout, Integer alignment, boolean two) {
      return chart(layout, alignment, two, 400);
   }

   private static VGraph chart(int layout, Integer alignment, boolean two, int width) {
      return chart(layout, alignment, two, width, false);
   }

   // secondary adds a right Y axis, so the plot ends before the group's right edge
   private static VGraph chart(int layout, Integer alignment, boolean two, int width,
                               boolean secondary)
   {
      return chart(layout, alignment, two, width, secondary, 240);
   }

   private static VGraph chart(int layout, Integer alignment, boolean two, int width,
                               boolean secondary, int height)
   {
      return chart(layout, alignment, two, width, secondary, height, 3);
   }

   // states is the number of categories, so of legend entries
   private static VGraph chart(int layout, Integer alignment, boolean two, int width,
                               boolean secondary, int height, int states)
   {
      Object[][] rows = new Object[states + 1][];
      rows[0] = new Object[] { "State", "Region", "Sales", "Total" };

      for(int i = 1; i <= states; i++) {
         rows[i] = new Object[] { "State number " + i, i % 2 == 0 ? "East" : "West",
                                  1000 * i, 9000 - 500 * i };
      }

      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("State", "Sales");
      elem.setColorFrame(new CategoricalColorFrame("State"));

      if(two) {
         elem.setShapeFrame(new CategoricalShapeFrame("Region"));
      }

      graph.addElement(elem);
      RectCoord coord = new RectCoord(new CategoricalScale("State"), new LinearScale("Sales"));

      if(secondary) {
         graph.addElement(new IntervalElement("State", "Total"));
         coord.setYScale2(new LinearScale("Total"));
      }

      graph.setCoordinate(coord);
      graph.setLegendLayout(layout);

      if(alignment != null) {
         graph.setLegendAlignment(alignment);
      }

      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, width, height);
   }
}
