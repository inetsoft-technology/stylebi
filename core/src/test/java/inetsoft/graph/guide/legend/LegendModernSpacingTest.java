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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82971: the legend's 4px paddings, extra GAPs, inset title box and border rect are the modern
 * spacing and are keyed on {@link EGraph#isLegendModernSpacing()}. A classic viewsheet chart and a
 * report chart (which never sets the flag) get main's geometry. The axis is the flag, which
 * GraphGenerator sets from the assembly's VizContext.modern.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class LegendModernSpacingTest {
   @Test
   void theFlagDefaultsToClassic() {
      assertFalse(new EGraph().isLegendModernSpacing());
   }

   @Test
   void classicItemsStartTwoPixelsFromTheLeftEdgeAndModernFour() {
      Legend classic = legend(false);
      Legend modern = legend(true);

      double classicOffset = firstItem(classic).getBounds().getX() - classic.getBounds().getX();
      double modernOffset = firstItem(modern).getBounds().getX() - modern.getBounds().getX();

      // main: ITEM_LEFT_PADDING 2, then the border width; modern: 4
      assertEquals(2, modernOffset - classicOffset, 0.001);
   }

   @Test
   void classicTitleBoxIsInsetByTheBorderAndModernTitleBoxIsTheFullWidth() {
      Legend classic = legend(false);
      Legend modern = legend(true);
      double lw = 1; // THIN_LINE

      assertEquals(classic.getBounds().getWidth() - 2 * lw, classic.getTitleBounds().getWidth(),
                   0.001);
      assertEquals(modern.getBounds().getWidth(), modern.getTitleBounds().getWidth(), 0.001);
   }

   @Test
   void classicLegendIsShorterThanModernByTheExtraGaps() {
      Legend classic = legend(false);
      Legend modern = legend(true);

      assertTrue(classic.getMinHeight() < modern.getMinHeight(),
                 "classic min height " + classic.getMinHeight() + " vs " + modern.getMinHeight());
      assertTrue(classic.getPreferredHeight() < modern.getPreferredHeight());
   }

   @Test
   void classicContentBoundsCarryNoBottomInset() {
      Legend classic = legend(false);
      Legend modern = legend(true);

      double classicBottom = lastRowBottom(classic) - classic.getContentPreferredBounds().getY();
      double modernBottom = lastRowBottom(modern) - modern.getContentPreferredBounds().getY();

      assertTrue(modernBottom - classicBottom >= 3.5,
                 "modern keeps the GAP inset below the last row, classic does not: " +
                    classicBottom + " vs " + modernBottom);
   }

   @Test
   void theLegendItemsFollowTheLegendsFlag() {
      assertFalse(firstItem(legend(false)).isModernSpacing());
      assertTrue(firstItem(legend(true)).isModernSpacing());
   }

   private static double lastRowBottom(Legend legend) {
      double bottom = Double.MAX_VALUE;

      for(LegendItem[] row : legend.getItems()) {
         for(LegendItem it : row) {
            if(it != null) {
               bottom = Math.min(bottom, it.getBounds().getY());
            }
         }
      }

      return bottom;
   }

   private static LegendItem firstItem(Legend legend) {
      for(LegendItem[] row : legend.getItems()) {
         for(LegendItem it : row) {
            if(it != null) {
               return it;
            }
         }
      }

      fail("legend has no items");
      return null;
   }

   private static Legend legend(boolean modern) {
      DefaultDataSet data = new DefaultDataSet(new Object[][]{
         { "Cat", "State", "m1" },
         { "A", "CA", 10.0 },
         { "B", "NY", 20.0 },
         { "C", "TX", 15.0 },
         { "D", "FL", 25.0 },
      });

      CategoricalScale xScale = new CategoricalScale("Cat");
      xScale.init(data);
      LinearScale yScale = new LinearScale("m1");
      yScale.init(data);

      IntervalElement element = new IntervalElement();
      element.addDim("Cat");
      element.addVar("m1");

      CategoricalColorFrame color = new CategoricalColorFrame("State");
      color.init(data);
      color.getLegendSpec().setBorder(GraphConstants.THIN_LINE);
      element.setColorFrame(color);

      EGraph egraph = new EGraph();
      egraph.addElement(element);
      egraph.setCoordinate(new RectCoord(xScale, yScale));
      egraph.setLegendLayout(GraphConstants.RIGHT);
      egraph.setLegendModernSpacing(modern);

      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, 600, 300);
      LegendGroup group = vgraph.getLegendGroup();
      assertEquals(1, group.getVisualCount());
      return (Legend) group.getVisual(0);
   }
}
