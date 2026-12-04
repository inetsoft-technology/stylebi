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
import inetsoft.graph.LegendSpec;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.guide.VLabel;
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

import java.awt.Insets;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A strict legend size cap measures the legend alone: the legend itself takes up to the ratio of
 * the chart, and its gap to the plot is added outside the cap. The cap holds even when the
 * legend's minimum size is larger. An unset cap (classic, or a legend sized by the author) keeps
 * today's layout, where the 0.5 cap includes the gap.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendSizeCapTest {
   @Test
   void aStrictSideCapHoldsAtThirtyPercent() {
      assertTrue(chart(GraphConstants.RIGHT, 0, 12).getLegendGroup().getBounds().getWidth() > 120);
      VGraph vgraph = chart(GraphConstants.RIGHT, 0.3, 12);
      assertTrue(vgraph.getLegendGroup().getBounds().getWidth() <= 120 + 1e-6);
   }

   @Test
   void aStrictTopCapHoldsAtTwentyFivePercent() {
      assertTrue(chart(GraphConstants.TOP, 0, 12).getLegendGroup().getBounds().getHeight() > 60);
      VGraph vgraph = chart(GraphConstants.TOP, 0.25, 12);
      assertTrue(vgraph.getLegendGroup().getBounds().getHeight() <= 60 + 1e-6);
   }

   @Test
   void aStrictSideLegendItselfReachesThirtyPercentWithItsGapOutside() {
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0.3, longNames(12)).gap(SIDE_GAP));
      LegendGroup group = vgraph.getLegendGroup();
      Rectangle2D legend = group.getLegend(0).getBounds();
      double w = layoutSize(400);

      assertEquals(w, group.getBounds().getMaxX(), 1e-6, "premise: the group ends at the chart edge");
      assertTrue(group.getPreferredWidth() - SIDE_GAP > 0.3 * w, "premise: the labels need more");
      assertEquals(SIDE_GAP, group.getBounds().getWidth() - legend.getWidth(), 1e-6,
                   "premise: the legend sits its whole gap from the plot");
      assertEquals(0.3 * w, legend.getWidth(), 1e-6);
      assertTrue(vgraph.getPlotBounds().getMaxX() <= group.getBounds().getX() + 1e-6);
   }

   @Test
   void aStrictTopLegendItselfReachesTwentyFivePercentWithItsGapOutside() {
      VGraph vgraph = chart(new Spec(GraphConstants.TOP, 0.25, longNames(12)).gap(ROW_GAP));
      LegendGroup group = vgraph.getLegendGroup();
      Rectangle2D legend = group.getLegend(0).getBounds();
      double h = layoutSize(240);

      assertEquals(h, group.getBounds().getMaxY(), 1e-6, "premise: the group ends at the chart edge");
      assertTrue(group.getPreferredHeight() - ROW_GAP > 0.25 * h, "premise: the rows need more");
      // the room left above the rows' minimum may trim the gap, never to nothing here
      assertTrue(group.getEffectiveGap() > 0, "premise: a gap");
      assertEquals(group.getEffectiveGap(), group.getBounds().getHeight() - legend.getHeight(), 1e-6,
                   "premise: the legend sits its gap from the plot");
      assertEquals(0.25 * h, legend.getHeight(), 1e-6);
      assertTrue(vgraph.getPlotBounds().getMaxY() <= group.getBounds().getY() + 1e-6);
   }

   @Test
   void aBottomLegendItselfStaysWithinTwentyFivePercent() {
      VGraph vgraph = chart(new Spec(GraphConstants.BOTTOM, 0.25, longNames(12)).gap(ROW_GAP));
      LegendGroup group = vgraph.getLegendGroup();

      assertEquals(0.25 * layoutSize(240), group.getLegend(0).getBounds().getHeight(), 1e-6);
      assertTrue(vgraph.getPlotBounds().getY() >= group.getBounds().getMaxY() - 1e-6);
   }

   @Test
   void aNarrowLegendKeepsItsOwnWidth() {
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0.3, PRODUCTS).gap(SIDE_GAP));
      LegendGroup group = vgraph.getLegendGroup();
      double natural = group.getPreferredWidth() - group.getEffectiveGap();

      assertTrue(natural < 0.3 * layoutSize(400), "premise: the legend needs less than the cap");
      assertEquals(natural, group.getLegend(0).getBounds().getWidth(), 1e-6);
   }

   // the small card: a legend whose entries need less than 30% but more than 30% minus the gap
   @Test
   void aSmallCardLegendShowsAnEntryThatFitsWithinThirtyPercent() {
      double natural = naturalWidth(PRODUCTS);
      int width = (int) Math.ceil((natural + SIDE_GAP / 2.0) / 0.3) + 1;
      double cap = 0.3 * layoutSize(width);

      assertTrue(natural < cap && natural > cap - SIDE_GAP,
                 "premise: the entries fit the cap but not the cap minus the gap " + natural);

      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0.3, PRODUCTS).gap(SIDE_GAP)
                               .size(width, CARD_HEIGHT));
      assertEquals(natural, vgraph.getLegendGroup().getLegend(0).getBounds().getWidth(), 1e-6);
      entries(vgraph).forEach(entry -> assertFalse(entry.cut(), entry.toString()));
   }

   // the 300x180 card's content, 276 x 156: whole entries when they fit 30%, else the cap
   @Test
   void aThreeHundredPixelCardFitsItsLegendToThirtyPercent() {
      double natural = naturalWidth(PRODUCTS);
      double cap = 0.3 * layoutSize(CARD_WIDTH);
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0.3, PRODUCTS).gap(SIDE_GAP)
                               .size(CARD_WIDTH, CARD_HEIGHT));
      double legendw = vgraph.getLegendGroup().getLegend(0).getBounds().getWidth();

      if(natural <= cap) {
         assertEquals(natural, legendw, 1e-6);
         entries(vgraph).forEach(entry -> assertFalse(entry.cut(), entry.toString()));
      }
      else {
         assertEquals(cap, legendw, 1e-6);
      }
   }

   @Test
   void aClassicCapStillIncludesTheGap() {
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0, veryLongNames(12)).gap(SIDE_GAP)
                               .modern(false));
      LegendGroup group = vgraph.getLegendGroup();
      double w = layoutSize(400);

      assertTrue(group.getPreferredWidth() > 0.5 * w, "premise: the labels need more than half");
      assertEquals(0.5 * w, group.getBounds().getWidth(), 1e-6);
      assertEquals(0.5 * w - SIDE_GAP, group.getLegend(0).getBounds().getWidth(), 1e-6);
   }

   @Test
   void aClassicTopCapStillIncludesTheGap() {
      VGraph vgraph = chart(new Spec(GraphConstants.TOP, 0, longNames(40)).gap(ROW_GAP)
                               .modern(false));
      LegendGroup group = vgraph.getLegendGroup();
      double h = layoutSize(240);

      assertTrue(group.getPreferredHeight() > 0.5 * h, "premise: the rows need more than half");
      assertEquals(0.5 * h, group.getBounds().getHeight(), 1e-6);
      assertEquals(0.5 * h - ROW_GAP, group.getLegend(0).getBounds().getHeight(), 1e-6);
   }

   // the modern spacing alone, without a strict cap, keeps the classic cap
   @Test
   void anUncappedModernSpacedLegendKeepsTheClassicCap() {
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0, veryLongNames(12)).gap(SIDE_GAP));
      LegendGroup group = vgraph.getLegendGroup();
      double w = layoutSize(400);

      assertEquals(0.5 * w, group.getBounds().getWidth(), 1e-6);
      assertEquals(0.5 * w - group.getEffectiveGap(), group.getLegend(0).getBounds().getWidth(),
                   1e-6);
   }

   // a legend sized by the author carries no strict cap: its size includes the gap, as today
   @Test
   void anAuthorSizedLegendIsUnchanged() {
      VGraph vgraph = chart(new Spec(GraphConstants.RIGHT, 0, longNames(12)).gap(SIDE_GAP)
                               .legendSize(150));
      LegendGroup group = vgraph.getLegendGroup();

      assertEquals(150, group.getBounds().getWidth(), 1e-6);
      assertEquals(150 - SIDE_GAP, group.getLegend(0).getBounds().getWidth(), 1e-6);
   }

   @Test
   void anUnsetCapIsToday() {
      for(int layout : new int[] { GraphConstants.RIGHT, GraphConstants.LEFT,
                                   GraphConstants.TOP, GraphConstants.BOTTOM })
      {
         VGraph unset = chart(layout, Double.NaN, 12);
         VGraph zero = chart(layout, 0, 12);
         assertEquals(unset.getLegendGroup().getBounds(), zero.getLegendGroup().getBounds());
         assertEquals(unset.getPlotBounds(), zero.getPlotBounds());
      }
   }

   @Test
   void aStrictCapBeatsTheMinimumSize() {
      VGraph today = chart(GraphConstants.RIGHT, 0, 12, 90);
      assertTrue(today.getLegendGroup().getMinWidth() > 120);

      VGraph capped = chart(GraphConstants.RIGHT, 0.3, 12, 90);
      assertTrue(capped.getLegendGroup().getBounds().getWidth() <= 120 + 1e-6);
   }

   @Test
   void aStrictCapWithAGapBeatsTheMinimumSize() {
      VGraph capped = chart(new Spec(GraphConstants.RIGHT, 0.3, longNames(12)).gap(SIDE_GAP)
                               .padding(90));
      assertTrue(capped.getLegendGroup().getMinWidth() > 120, "premise: a wide minimum");
      assertTrue(capped.getLegendGroup().getLegend(0).getBounds().getWidth() <=
                 0.3 * layoutSize(400) + 1e-6);
   }

   // VGraph lays out in one pixel under the chart's size
   private static double layoutSize(int size) {
      return size - 1;
   }

   // the legend's own width with room to spare: a wide card at the small card's height
   private static double naturalWidth(String[] names) {
      VGraph wide = chart(new Spec(GraphConstants.RIGHT, 0.3, names).gap(SIDE_GAP)
                             .size(1200, CARD_HEIGHT));
      entries(wide).forEach(entry -> assertFalse(entry.cut(), "premise: whole " + entry));
      return wide.getLegendGroup().getLegend(0).getBounds().getWidth();
   }

   private record Entry(String name, String text) {
      boolean cut() {
         return !text.equals(name);
      }
   }

   private static List<Entry> entries(VGraph vgraph) {
      List<Entry> entries = new ArrayList<>();
      LegendGroup group = vgraph.getLegendGroup();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem item) {
               entries.add(new Entry(item.getLabel(), String.join(" ", label(item).getDisplayLabel())));
            }
         }
      }

      assertEquals(PRODUCTS.length, entries.size(), "premise: every entry");
      return entries;
   }

   private static VLabel label(LegendItem item) {
      for(int i = 0; i < item.getVisualCount(); i++) {
         if(item.getVisual(i) instanceof VLabel label) {
            return label;
         }
      }

      return fail("premise: the entry has a label");
   }

   private static String[] longNames(int count) {
      String[] names = new String[count];

      for(int i = 0; i < count; i++) {
         names[i] = "A fairly long category label number " + (i + 1);
      }

      return names;
   }

   private static String[] veryLongNames(int count) {
      String[] names = longNames(count);

      for(int i = 0; i < count; i++) {
         names[i] = names[i] + ", with a long qualifier that takes the legend past half the chart";
      }

      return names;
   }

   // a NaN ratio leaves the property untouched
   private static VGraph chart(int layout, double ratio, int count) {
      return chart(layout, ratio, count, 0);
   }

   // a wide padding makes the legend's minimum width exceed the cap
   private static VGraph chart(int layout, double ratio, int count, int padding) {
      return chart(new Spec(layout, ratio, longNames(count)).padding(padding).modern(false));
   }

   private static VGraph chart(Spec spec) {
      Object[][] rows = new Object[spec.names.length + 1][];
      rows[0] = new Object[] { "State", "Sales" };

      for(int i = 0; i < spec.names.length; i++) {
         rows[i + 1] = new Object[] { spec.names[i], 100 * (i + 1) };
      }

      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("State", "Sales");
      CategoricalColorFrame color = new CategoricalColorFrame("State");

      if(spec.padding > 0 || spec.gap > 0) {
         LegendSpec legendSpec = new LegendSpec();

         if(spec.padding > 0) {
            legendSpec.setPadding(new Insets(0, spec.padding, 0, spec.padding));
         }

         legendSpec.setGap(spec.gap);
         color.setLegendSpec(legendSpec);
      }

      elem.setColorFrame(color);
      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), new LinearScale("Sales")));
      graph.setLegendLayout(spec.layout);
      // a marked chart's legend: the modern spacing and the ellipsis
      graph.setLegendModernSpacing(spec.modern);
      graph.setLegendEllipsis(spec.modern);

      if(!Double.isNaN(spec.ratio)) {
         graph.setLegendMaxRatio(spec.ratio);
      }

      if(spec.legendSize > 0) {
         graph.setLegendPreferredSize(spec.legendSize);
      }

      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0,
                                                     spec.width, spec.height);
   }

   private static final class Spec {
      Spec(int layout, double ratio, String[] names) {
         this.layout = layout;
         this.ratio = ratio;
         this.names = names;
      }

      Spec gap(int gap) {
         this.gap = gap;
         return this;
      }

      Spec padding(int padding) {
         this.padding = padding;
         return this;
      }

      Spec modern(boolean modern) {
         this.modern = modern;
         return this;
      }

      Spec size(int width, int height) {
         this.width = width;
         this.height = height;
         return this;
      }

      Spec legendSize(double legendSize) {
         this.legendSize = legendSize;
         return this;
      }

      private final int layout;
      private final double ratio;
      private final String[] names;
      private int gap;
      private int padding;
      private boolean modern = true;
      private int width = 400;
      private int height = 240;
      private double legendSize;
   }

   // the compact density's side and row gaps, VGraph's own 2px aside
   private static final int SIDE_GAP = 14;
   private static final int ROW_GAP = 18;
   private static final int CARD_WIDTH = 276;
   private static final int CARD_HEIGHT = 156;
   private static final String[] PRODUCTS = { "Clothing", "Electronics", "Furniture", "Grocery" };
}
