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
package inetsoft.graph;

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.GTool;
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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83488: the y and y2 titles of a modern chart are a horizontal row above the plot. The
 * expectations come from the issue: R == min(H, B - m), laneNet == H - R, with m the constant
 * LANE_TITLE_MIN_GAP, H the font line height plus the title gap and B the top inset plus 1.
 * Criterion numbers are those of the issue.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VGraphTitleLaneTest {
   // the existing gap between a legend and the content (issue 4.3: GAP 2.0)
   private static final double LEGEND_GAP = 2;
   private static final double M = VGraph.LANE_TITLE_MIN_GAP;
   private static final String LONG = "A very long generated axis title that keeps going well past "
      + "the end of the row, and then some more words to be sure";

   // criterion 3: compact, comfortable and dense, with the title gap of each density
   @Test
   void theRowFollowsTheFormulaInEveryDensity() {
      assertRow(12, 4);
      assertRow(16, 6);
      assertRow(8, 2);
   }

   private void assertRow(double inset, int gap) {
      EGraph graph = lane(inset, gap, false, "Sales", null);
      VGraph vgraph = layout(graph, 320, 240);
      double h = fontHeight(vgraph.getYTitle()) + gap;
      double r = Math.min(h, inset + 1 - M);
      VGraph off = layout(lane(inset, gap, false, "Sales", null, false), 320, 240);

      assertTrue(vgraph.isYTitleLane());
      assertEquals(r, vgraph.getTitleLaneUp(), 0.001);
      assertEquals(h, vgraph.getTitleLaneHeight(), 0.001);
      assertEquals(h - r, vgraph.getTitleLaneNet(), 0.001);
      assertEquals(off.getPlotBounds().getMaxY() - (h - r), vgraph.getPlotBounds().getMaxY(), 0.01);
      assertEquals(off.getContentBounds(), vgraph.getContentBounds(), "content is unchanged");
      // the row top is m below the graph top, as long as R is not clamped to H
      assertEquals(M, vgraph.getBounds().getMaxY() - vgraph.getYTitle().getBounds().getMaxY(),
                   0.01);
      // the row is bottom anchored: it ends at the content top less the cost, which is the plot
      // top (the plot is drawn a pixel inside of its coord)
      assertEquals(vgraph.getContentBounds().getMaxY() - (h - r),
                   vgraph.getYTitle().getBounds().getY(), 0.01);
      assertEquals(vgraph.getPlotBounds().getMaxY(), vgraph.getYTitle().getBounds().getY(), 1.01);
   }

   // criterion 3: the sign of R
   @Test
   void theSignOfRFollowsThePadding() {
      VGraph tall = layout(lane(24, 4, false, "Sales", null), 320, 240);
      double h = tall.getTitleLaneHeight();
      assertEquals(h, tall.getTitleLaneUp(), 0.001, "B - m >= H gives R = H");
      assertEquals(0, tall.getTitleLaneNet(), 0.001);

      VGraph none = layout(lane(0, 4, false, "Sales", null), 320, 240);
      assertEquals(1 - M, none.getTitleLaneUp(), 0.001);
      assertTrue(none.getTitleLaneUp() < 0, "padding 0 pushes the row down into the content");
      assertEquals(none.getTitleLaneHeight() - (1 - M), none.getTitleLaneNet(), 0.001);
   }

   // criterion 3 and 7: a top legend, or no band, takes the whole row out of the content
   @Test
   void aTopLegendOrNoBandCostsTheWholeRow() {
      VGraph legend = layout(lane(12, 4, true, "Sales", null), 320, 240);
      assertEquals(0, legend.getTitleLaneUp(), 0.001);
      assertEquals(legend.getTitleLaneHeight(), legend.getTitleLaneNet(), 0.001);
      // the legend is above the row with GAP between them
      assertEquals(LEGEND_GAP, legend.getLegendGroup().getBounds().getY() -
                   legend.getYTitle().getBounds().getMaxY(), 0.01);

      EGraph nobar = lane(12, 4, false, "Sales", null);
      nobar.setYTitleLaneTopGap(0);
      VGraph hidden = layout(nobar, 320, 240);
      assertEquals(0, hidden.getTitleLaneUp(), 0.001);
      assertEquals(hidden.getTitleLaneHeight(), hidden.getTitleLaneNet(), 0.001);
   }

   // criterion 4: with the labels hidden the title is at the coord and the gap is the given one
   @Test
   void withoutLabelsTheTitlesSitAtTheCoordEdges() {
      EGraph graph = lane(12, 8, false, "Sales", "Other");
      LinearScale yscale = new LinearScale("Sales");
      yscale.getAxisSpec().setLabelVisible(false);
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), yscale));
      VGraph vgraph = layout(graph, 320, 240);

      assertEquals(fontHeight(vgraph.getYTitle()) + 8, vgraph.getTitleLaneHeight(), 0.001);
      assertEquals(vgraph.getContentBounds().getX(), vgraph.getYTitle().getBounds().getX(), 0.01);
      assertEquals(vgraph.getContentBounds().getMaxX(), vgraph.getY2Title().getBounds().getMaxX(),
                   0.01);
   }

   // criterion 2 and 12: the title is horizontal, a stored rotation is ignored and not mutated
   @Test
   void aStoredRotationIsIgnored() {
      EGraph rotated = lane(12, 4, false, "Sales", "Other");
      rotated.getYTitleSpec().getTextSpec().setRotation(90);
      rotated.getY2TitleSpec().getTextSpec().setRotation(90);
      EGraph plain = lane(12, 4, false, "Sales", "Other");
      plain.getYTitleSpec().getTextSpec().setRotation(0);
      plain.getY2TitleSpec().getTextSpec().setRotation(0);
      VGraph a = layout(rotated, 320, 240);
      VGraph b = layout(plain, 320, 240);

      assertEquals(0, a.getYTitle().getTextSpec().getRotation(), 0);
      assertEquals(0, a.getY2Title().getTextSpec().getRotation(), 0);
      assertEquals(b.getYTitle().getBounds(), a.getYTitle().getBounds());
      assertEquals(b.getY2Title().getBounds(), a.getY2Title().getBounds());
      assertEquals(b.getPlotBounds(), a.getPlotBounds());
      assertEquals(90, rotated.getYTitleSpec().getTextSpec().getRotation(), 0,
                   "the stored spec is not mutated");
      assertTrue(a.getYTitle().getBounds().getX() >= a.getContentBounds().getX());
   }

   // criterion 8 and 10: a long title is cut with an ellipsis, never hidden for length
   @Test
   void aLongTitleIsCutWithAnEllipsis() {
      VGraph vgraph = layout(lane(12, 4, false, LONG, null), 320, 240);
      VLabel title = vgraph.getYTitle();

      assertNotNull(title);
      assertTrue(vgraph.getDroppedTitles().isEmpty());
      assertTrue(String.join("", title.getDisplayLabel()).endsWith("…"));
      assertTrue(title.getBounds().getWidth() <= vgraph.getContentBounds().getWidth());
      assertEquals(LONG, title.getText(), "the full text is kept");
      assertTrue(title.isTruncated());
   }

   // criterion 9: the dual axis allocation, worked example W = 286, g = 8 (issue 6.9)
   @Test
   void theWidthIsSharedByTheTwoTitles() {
      double[] both = VGraph.allocateTitleLane(150, 153, 286, 286, 286, 8);
      assertEquals(139, both[0], 0.001);
      assertEquals(139, both[1], 0.001);

      double[] fit = VGraph.allocateTitleLane(40, 153, 286, 286, 286, 8);
      assertEquals(40, fit[0], 0.001);
      assertEquals(153, fit[1], 0.001);

      double[] spare = VGraph.allocateTitleLane(40, 300, 286, 286, 286, 8);
      assertEquals(40, spare[0], 0.001);
      assertEquals(286 - 8 - 40, spare[1], 0.001);

      double[] spareY = VGraph.allocateTitleLane(300, 40, 286, 286, 286, 8);
      assertEquals(286 - 8 - 40, spareY[0], 0.001);
      assertEquals(40, spareY[1], 0.001);

      double[] single = VGraph.allocateTitleLane(300, -1, 286, 250, 250, 8);
      assertEquals(286, single[0], 0.001);
   }

   @Test
   void twoLongTitlesDoNotOverlap() {
      VGraph vgraph = layout(lane(12, 8, false, LONG, LONG + " two"), 320, 240);
      VLabel y = vgraph.getYTitle();
      VLabel y2 = vgraph.getY2Title();

      assertNotNull(y);
      assertNotNull(y2);
      assertTrue(y.getBounds().getMaxX() + 8 <= y2.getBounds().getX() + 0.01);
      assertTrue(String.join("", y.getDisplayLabel()).endsWith("…"));
      assertTrue(String.join("", y2.getDisplayLabel()).endsWith("…"));
   }

   // criterion 10: the floor
   @Test
   void aTitleWithTooLittleRoomIsDropped() {
      VGraph vgraph = layout(lane(12, 4, false, "Sales", null), 24, 240);
      VGraph none = layout(lane(12, 4, false, null, null), 24, 240);

      assertNull(vgraph.getYTitle());
      assertTrue(vgraph.getDroppedTitles().contains("y"));
      assertEquals(none.getPlotBounds().getWidth(), vgraph.getPlotBounds().getWidth(), 0.01);
   }

   // criterion 11: the small card, row drawn iff the plot with the row is at least 80 high
   @Test
   void aSmallCardDropsTheRow() {
      double min = VGraph.TITLE_LANE_MIN_PLOT_HEIGHT;
      boolean seenDrawn = false;
      boolean seenDropped = false;

      for(int h = 60; h <= 300; h++) {
         VGraph vgraph = layout(lane(12, 4, false, "Sales", null), 320, h);
         VGraph none = layout(lane(12, 4, false, null, null), 320, h);
         // the row's cost, from the formula
         double laneH = fontHeight(layout(lane(12, 4, false, "Sales", null), 320, 240)
                                      .getYTitle()) + 4;
         double net = laneH - Math.min(laneH, 12 + 1 - M);
         boolean expected = none.getPlotBounds().getHeight() - net >= min;

         if(vgraph.getYTitle() != null) {
            assertTrue(expected, "h=" + h + " row drawn, plot " + vgraph.getPlotBounds());
            assertTrue(vgraph.getPlotBounds().getHeight() >= min, "h=" + h);
            seenDrawn = true;
         }
         else {
            assertFalse(expected, "h=" + h + " row dropped, plot " + vgraph.getPlotBounds());
            // the old strip is never reserved, the plot is what a graph without the title has
            assertEquals(none.getPlotBounds(), vgraph.getPlotBounds());
            assertEquals(0, vgraph.getTitleLaneNet(), 0);
            assertTrue(vgraph.getDroppedTitles().contains("y"));
            seenDropped = true;
         }
      }

      assertTrue(seenDrawn);
      assertTrue(seenDropped);
   }

   // criterion 11: the expanded graph follows the same decision
   @Test
   void aFollowingGraphKeepsTheRowOfItsSource() {
      for(int h : new int[] { 120, 240 }) {
         DefaultDataSet data = new DefaultDataSet(rows());
         VGraph source = Plotter.getPlotter(lane(12, 4, false, "Sales", null))
            .plotAndLayout(data, 0, 0, 320, h);
         VGraph follower = Plotter.getPlotter(lane(12, 4, false, "Sales", null)).plot(data);
         follower.followTitles(source);
         follower.layout(0, 0, 320, h);

         assertEquals(source.getTitleLaneNet(), follower.getTitleLaneNet(), 0.001);
         assertEquals(source.getPlotBounds().getMaxY(), follower.getPlotBounds().getMaxY(), 0.01);
         assertEquals(source.getDroppedTitles(), follower.getDroppedTitles());
      }
   }

   // criterion 22 and 5: only rectangular coordinates, none of them 2.5D
   @Test
   void onlyRectangularCoordinatesAreLaneCoordinates() {
      RectCoord rect = new RectCoord(new CategoricalScale("State"), new LinearScale("Sales"));
      RectCoord rect2 = new RectCoord(new CategoricalScale("State"), new LinearScale("Sales"));
      Rect25Coord rect25 = new Rect25Coord(new CategoricalScale("State"),
                                           new LinearScale("Sales"));
      PolarCoord polar = new PolarCoord(new CategoricalScale("State"), new LinearScale("Sales"));

      assertTrue(VGraph.isLaneCoord(rect));
      assertFalse(VGraph.isLaneCoord(rect25));
      assertFalse(VGraph.isLaneCoord(polar));

      FacetCoord facet = new FacetCoord(rect, rect2);
      assertTrue(VGraph.isLaneCoord(facet));

      FacetCoord mixed = new FacetCoord(
         new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")), rect2);
      mixed.setInnerCoordinates(new Coordinate[] { rect2, rect25 });
      assertFalse(VGraph.isLaneCoord(mixed), "one 2.5D inner coordinate makes it legacy");

      FacetCoord nested = new FacetCoord(
         new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")),
         new FacetCoord(new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")),
                        new RectCoord(new CategoricalScale("State"), new LinearScale("Sales"))));
      assertTrue(VGraph.isLaneCoord(nested));
   }

   // criterion 22: a 2.5D coordinate with the lane flag keeps the rotated strip
   @Test
   void a25DCoordinateKeepsTheStrip() {
      EGraph graph = lane(12, 4, false, "Sales", null);
      graph.setCoordinate(new Rect25Coord(new CategoricalScale("State"),
                                          new LinearScale("Sales")));
      VGraph vgraph = layout(graph, 320, 240);

      assertFalse(vgraph.isYTitleLane());
      assertEquals(0, vgraph.getTitleLaneNet(), 0);
      assertEquals(90, vgraph.getYTitle().getTextSpec().getRotation(), 0);
   }

   // criterion 14: without the flag the layout is today's
   @Test
   void withoutTheFlagTheLayoutIsToday() {
      VGraph off = layout(lane(12, 4, false, "Sales", null, false), 320, 240);
      EGraph never = lane(12, 4, false, "Sales", null, false);
      never.setYTitleLaneTopGap(0);
      never.setYTitleLaneGap(0);

      assertFalse(off.isYTitleLane());
      assertEquals(90, off.getYTitle().getTextSpec().getRotation(), 0);
      VGraph untouched = layout(never, 320, 240);
      assertEquals(untouched.getPlotBounds(), off.getPlotBounds());
      assertEquals(untouched.getYTitle().getBounds(), off.getYTitle().getBounds());
   }

   // criterion 1: the title is aligned to the label column, never left of the coord
   @Test
   void theTitleSitsAtTheLabelColumn() {
      VGraph vgraph = layout(lane(12, 4, false, "Sales", null), 320, 240);
      double coordx = vgraph.getContentBounds().getX();
      double coordw = vgraph.getContentBounds().getWidth();
      double x = vgraph.getYTitle().getBounds().getX();
      double edge = Double.NaN;

      for(VLabel label : ((RectCoord) vgraph.getCoordinate()).getYAxis1().getLabels()) {
         if(label != null && label.getBounds().getWidth() > 0) {
            edge = Double.isNaN(edge) ? label.getBounds().getX()
               : Math.min(edge, label.getBounds().getX());
         }
      }

      assertTrue(x >= coordx && x <= coordx + coordw / 2);
      assertEquals(GraphConstants.LEFT_ALIGNMENT, vgraph.getYTitle().getAlignmentX());
      assertEquals(GraphConstants.BOTTOM_ALIGNMENT, vgraph.getYTitle().getAlignmentY());

      if(Double.isNaN(edge) || Math.abs(edge - coordx) <= 1) {
         assertEquals(coordx, x, 0.01);
      }
      else {
         assertEquals(Math.max(edge, coordx), x, 0.01);
      }

      System.out.println("lane anchor: coordx=" + coordx + " labelEdge=" + edge + " titleX=" + x
                         + " contentw=" + coordw + " fm=" + fontHeight(vgraph.getYTitle()));
   }

   @Test
   void aCrossingAxisKeepsTheTitleAtTheCoord() {
      EGraph graph = lane(12, 4, false, "Sales", null);
      LinearScale yscale = new LinearScale("Sales");
      yscale.getAxisSpec().setAxisStyle(AxisSpec.AXIS_CROSS);
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), yscale));
      VGraph vgraph = layout(graph, 320, 240);

      assertEquals(vgraph.getContentBounds().getX(), vgraph.getYTitle().getBounds().getX(), 0.01);
   }

   // size methods: the row is part of the height and no longer of the width
   @Test
   void theSizesTakeTheRowIntoAccount() {
      VGraph with = layout(lane(12, 4, false, "Sales", null), 320, 240);
      VGraph without = layout(lane(12, 4, false, null, null), 320, 240);

      assertEquals(without.getPreferredHeight() + with.getTitleLaneNet(),
                   with.getPreferredHeight(), 0.01);
      assertEquals(without.getMinHeight() + with.getTitleLaneNet(), with.getMinHeight(), 0.01);
      assertEquals(without.getPreferredWidth(), with.getPreferredWidth(), 0.01);
      assertEquals(without.getMinWidth(), with.getMinWidth(), 0.01);
   }

   // the flags are cleared with the graph, so a script's clear() falls back to the legacy layout
   @Test
   void clearResetsTheLaneFlags() {
      EGraph graph = lane(12, 4, false, "Sales", null);
      assertTrue(graph.isYTitleLane());
      graph.clear();

      assertFalse(graph.isYTitleLane());
      assertEquals(0, graph.getYTitleLaneGap());
      assertEquals(0, graph.getYTitleLaneTopGap(), 0);
      assertEquals(90, graph.getYTitleSpec().getTextSpec().getRotation(), 0);
   }

   private static double fontHeight(VLabel title) {
      return GTool.getFontMetrics(title.getFont()).getHeight();
   }

   private static VGraph layout(EGraph graph, int w, int h) {
      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows()), 0, 0, w, h);
   }

   private static Object[][] rows() {
      return new Object[][] { { "State", "Sales" }, { "A", 10.0 }, { "B", 20.0 }, { "C", 30.0 } };
   }

   private static EGraph lane(double inset, int gap, boolean topLegend, String ytitle,
                              String y2title)
   {
      return lane(inset, gap, topLegend, ytitle, y2title, true);
   }

   private static EGraph lane(double inset, int gap, boolean topLegend, String ytitle,
                              String y2title, boolean lane)
   {
      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("State", "Sales");

      if(topLegend) {
         CategoricalColorFrame color = new CategoricalColorFrame();
         color.setField("State");
         color.init(new DefaultDataSet(rows()));
         elem.setColorFrame(color);
         graph.setLegendLayout(GraphConstants.TOP);
      }

      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")));
      graph.setTopInset(inset);
      graph.getYTitleSpec().setLabel(ytitle);
      graph.getYTitleSpec().setLabelGap(gap);
      graph.getY2TitleSpec().setLabel(y2title);
      graph.getY2TitleSpec().setLabelGap(gap);
      graph.getYTitleSpec().getTextSpec().setRotation(90);
      graph.getY2TitleSpec().getTextSpec().setRotation(90);

      if(lane) {
         graph.setYTitleLane(true);
         graph.setYTitleLaneGap(8);
         graph.setYTitleLaneTopGap(M);
      }

      return graph;
   }
}
