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
import inetsoft.graph.aesthetic.GradientColorFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.VLabel;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.geom.Rectangle2D;
import java.text.DecimalFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Gradient legend end values in a legend narrower than both: inside and apart, packed from the left.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendBandValueFitTest {
   @ParameterizedTest
   @MethodSource("narrowLegends")
   void theValuesStayApartAndInsideAsFarAsTheyFit(boolean modern, double w) {
      Legend legend = gradient(modern, w, 0, 1000000000);
      assertEquals(List.of("0", "1,000,000,000"), List.of(minLabel(legend).getText(),
                                                          maxLabel(legend).getText()), "premise");
      Rectangle2D low = text(minLabel(legend));
      Rectangle2D high = text(maxLabel(legend));
      // classic stays off the border, where the viewer cuts the content, and 1px off each edge
      double lw = legend.getContentPreferredBounds().getX() - X;
      double inset = modern ? 0 : Math.max(1, lw);
      double left = X + inset;
      double right = X + w - inset;

      assertTrue(low.getMaxX() <= high.getX() + EPS, low + " overlaps " + high);
      assertTrue(low.getX() >= left - EPS, "low value past the left edge: " + low);

      if(low.getWidth() + high.getWidth() <= right - left + EPS) {
         assertTrue(high.getMaxX() <= right + EPS, "high value past the right edge: " + high);
      }
      else {
         // too narrow for both: packed from the left edge, the rest cut on the right
         assertEquals(left, low.getX(), EPS, "low value not at the left edge");
         assertEquals(low.getMaxX(), high.getX(), EPS, "high value not right after the low value");
      }
   }

   private static Stream<Arguments> narrowLegends() {
      return Stream.of(
         Arguments.of(false, 80), Arguments.of(false, 75), Arguments.of(false, 72),
         Arguments.of(false, 70), Arguments.of(false, 65), Arguments.of(false, 60),
         Arguments.of(false, 55),
         Arguments.of(true, 75), Arguments.of(true, 70), Arguments.of(true, 65),
         Arguments.of(true, 60), Arguments.of(true, 55));
   }

   @Test
   void aValuePastTheRightEdgeMovesLeftByItsOverflow() {
      Legend legend = gradient(true, 120, 0, 1000000000);
      VLabel label = maxLabel(legend);
      Rectangle2D bounds = legend.getBounds();
      shift(label, bounds.getMaxX() + 7 - text(label).getMaxX());
      assertEquals(bounds.getMaxX() + 7, text(label).getMaxX(), EPS, "premise");

      moveInBounds(legend, label);

      assertEquals(bounds.getMaxX(), text(label).getMaxX(), EPS);
   }

   @Test
   void aValuePastTheLeftEdgeMovesRightByItsOverflow() {
      Legend legend = gradient(true, 120, 0, 1000000000);
      VLabel label = maxLabel(legend);
      Rectangle2D bounds = legend.getBounds();
      shift(label, bounds.getX() - 7 - text(label).getX());

      moveInBounds(legend, label);

      assertEquals(bounds.getX(), text(label).getX(), EPS);
   }

   @Test
   void aValueInsideTheLegendDoesNotMove() {
      Legend legend = gradient(true, 120, 0, 1000000000);
      VLabel label = maxLabel(legend);
      Rectangle2D before = label.getBounds();

      moveInBounds(legend, label);

      assertEquals(before, label.getBounds());
   }

   private static void moveInBounds(Legend legend, VLabel label) {
      ReflectionTestUtils.invokeMethod(legend, "moveInBounds", label, legend.getBounds());
   }

   private static void shift(VLabel label, double dx) {
      Rectangle2D b = label.getBounds();
      label.setBounds(b.getX() + dx, b.getY(), b.getWidth(), b.getHeight());
   }

   private static Rectangle2D text(VLabel label) {
      return label.getTransformedBounds().getBounds2D();
   }

   private static VLabel minLabel(Legend legend) {
      return (VLabel) ReflectionTestUtils.getField(legend, "minLabel");
   }

   private static VLabel maxLabel(Legend legend) {
      return (VLabel) ReflectionTestUtils.getField(legend, "maxLabel");
   }

   // a right gradient legend of m, values formatted #,##0, laid out at (X, Y), w wide
   private static Legend gradient(boolean modern, double w, long... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "m" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      GradientColorFrame frame = new GradientColorFrame("m");
      frame.init(new DefaultDataSet(rows));
      frame.getLegendSpec().setTitle("Sum(Units)");
      frame.getLegendSpec().getTextSpec().setFormat(new DecimalFormat("#,##0"));
      EGraph graph = LegendTestSupport.graph(GraphConstants.RIGHT);
      graph.setLegendModernSpacing(modern);
      Legend legend = Legend.createLegend(frame, graph);
      legend.setBounds(X, Y, w, legend.getPreferredHeight());
      legend.layout();
      return legend;
   }

   private static final double EPS = 1e-6;
   private static final double X = 300.5;
   private static final double Y = 40;
}
