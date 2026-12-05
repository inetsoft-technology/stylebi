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
import inetsoft.graph.aesthetic.GradientColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.ExtendedDecimalFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Insets;
import java.awt.geom.Rectangle2D;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Format;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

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

   // gradient legend: on a modern legend the bar and its end values share the title's edges

   @Test
   void aModernGradientBarStartsAtTheTitleTextAndItsValuesEndOnTheBarEnds() {
      Legend legend = gradient(true, null, MAP_W, auto(), 100, 700);
      assertEquals(List.of("100", "700"), endTexts(legend), "premise");
      Rectangle2D bar = band(legend).getBounds();

      assertEquals(X + 4, bar.getX(), EPS);
      assertEquals(title(legend).getTextPosition().getX(), bar.getX(), EPS);
      assertEquals(bar.getX(), minLabel(legend).getBounds().getX(), EPS);
      assertEquals(bar.getX(), textLeft(minLabel(legend)), EPS);
      assertEquals(X + MAP_W - 4, bar.getMaxX(), EPS);
      assertEquals(bar.getMaxX(), maxLabel(legend).getBounds().getMaxX(), EPS);
      assertEquals(bar.getMaxX(), textRight(maxLabel(legend)), EPS);
   }

   @ParameterizedTest
   @MethodSource("endValuesAndWidths")
   void aModernGradientAlignsItsEdgesForOtherValuesAndASmallCard(double min, double max,
                                                                List<String> texts, double w)
   {
      Legend legend = gradient(true, null, w, auto(), min, max);
      assertEquals(texts, endTexts(legend), "premise");
      Rectangle2D bar = band(legend).getBounds();

      assertEquals(X + 4, bar.getX(), EPS);
      assertEquals(title(legend).getTextPosition().getX(), bar.getX(), EPS);
      assertEquals(bar.getX(), minLabel(legend).getBounds().getX(), EPS);
      assertEquals(X + w - 4, bar.getMaxX(), EPS);
      assertEquals(bar.getMaxX(), maxLabel(legend).getBounds().getMaxX(), EPS);
   }

   private static Stream<Arguments> endValuesAndWidths() {
      return Stream.of(
         Arguments.of(0, 1000, List.of("0", "1K"), MAP_W),
         Arguments.of(100, 700, List.of("100", "700"), SMALL_CARD_W),
         Arguments.of(0, 1000, List.of("0", "1K"), SMALL_CARD_W));
   }

   @Test
   void aLegendPaddingMovesTheBarAndBothValuesWithTheTitle() {
      Legend legend = gradient(true, new Insets(0, 8, 0, 8), MAP_W, auto(), 100, 700);
      Rectangle2D bar = band(legend).getBounds();

      assertEquals(X + 8, title(legend).getTextPosition().getX(), EPS, "premise");
      assertEquals(X + 8, bar.getX(), EPS);
      assertEquals(bar.getX(), textLeft(minLabel(legend)), EPS);
      assertEquals(X + MAP_W - 8, bar.getMaxX(), EPS);
      assertEquals(bar.getMaxX(), textRight(maxLabel(legend)), EPS);
      assertInside(legend, minLabel(legend));
      assertInside(legend, maxLabel(legend));
   }

   @ParameterizedTest
   @ValueSource(doubles = { 0, 2, 4 })
   void aModernGradientsWideValuesDoNotOverlapAndStayInside(double room) {
      Format fmt = new DecimalFormat("0");
      double[] values = { 500000000, 900000000 };
      Legend probe = gradient(true, null, MAP_W, fmt, values);
      assertEquals(List.of("500000000", "900000000"), endTexts(probe), "premise");
      double sum = minLabel(probe).getPreferredWidth() + maxLabel(probe).getPreferredWidth();
      // wider than the bar, within the legend
      double w = sum + room;
      Legend legend = gradient(true, null, w, fmt, values);
      assertTrue(sum > band(legend).getBounds().getWidth(), "premise: " + sum);

      VLabel low = minLabel(legend);
      VLabel high = maxLabel(legend);
      assertTrue(low.getBounds().getMaxX() <= high.getBounds().getX() + EPS,
                 low.getBounds() + " overlaps " + high.getBounds());
      assertInside(legend, low);
      assertInside(legend, high);
   }

   @ParameterizedTest
   @ValueSource(doubles = { 0, 12 })
   void aModernGradientKeepsTodaysSizeAndVerticalLayout(double shorter) {
      Legend legend = gradientLegend(true, null, false, auto(), 100, 700);
      VLabel title = title(legend);
      VLabel low = minLabel(legend);
      VLabel high = maxLabel(legend);
      ColorLegendBand band = band(legend);
      double border = GTool.getLineWidth(legend.getVisualFrame().getLegendSpec().getBorder());
      double labelPrefH = Math.max(low.getPreferredHeight(), high.getPreferredHeight());
      double prefH = GAP + title.getPreferredHeight() + GAP + band.getPreferredHeight() +
         2 * GAP + labelPrefH;
      double minH = GAP + title.getMinHeight() + GAP + border + band.getMinHeight() + 2 * GAP +
         Math.max(low.getMinHeight(), high.getMinHeight());
      double minw30 = low.getWidth(30);
      double maxw30 = high.getWidth(30);
      double prefW = Math.max(title.getWidth(30), Math.max(
         band.getPreferredWidth() + Math.max(minw30, maxw30) / 2, minw30 + maxw30) + 2 * GAP);
      double minW = Math.max(title.getWidth(4),
                             band.getMinWidth() + (low.getWidth(4) + high.getWidth(4)) / 2);

      assertEquals(prefH, legend.getPreferredHeight(), EPS);
      assertEquals(minH, legend.getMinHeight(), EPS);
      assertEquals(prefW, legend.getPreferredWidth(), EPS);
      assertEquals(minW, legend.getMinWidth(), EPS);

      double h = prefH - shorter;
      legend.setBounds(X, Y, MAP_W, h);
      legend.layout();
      double titleH = title.getSize().getHeight();
      double bandH = Math.max(0, Math.min(h * band.getPreferredHeight() / prefH,
                                          h - labelPrefH - titleH - 2 * GAP));
      double bandY = Y + h - GAP - bandH - titleH;
      double labelH = Math.min(h - bandH, labelPrefH);
      double labelY = bandY - labelH - GAP;

      assertEquals(bandH, band.getBounds().getHeight(), EPS);
      assertEquals(bandY, band.getBounds().getY(), EPS);
      assertEquals(labelY, low.getBounds().getY(), EPS);
      assertEquals(labelY, high.getBounds().getY(), EPS);
      assertEquals(labelH, low.getBounds().getHeight(), EPS);
   }

   @Test
   void aShortModernGradientKeepsItsValuesInsideVertically() {
      Legend legend = gradientLegend(true, null, false, auto(), 100, 700);
      double h = legend.getPreferredHeight() - 12;
      legend.setBounds(X, Y, SMALL_CARD_W, h);
      legend.layout();

      for(VLabel label : List.of(minLabel(legend), maxLabel(legend))) {
         assertTrue(label.getBounds().getY() >= Y - EPS, "clipped below: " + label.getBounds());
      }

      assertTrue(band(legend).getBounds().getY() >=
                    minLabel(legend).getBounds().getMaxY() - EPS, "bar over the values");
      assertTrue(band(legend).getBounds().getMaxY() <= title(legend).getBounds().getY() + EPS,
                 "bar over the title");
   }

   @Test
   void aModernGradientOfANarrowRangeKeepsTwoValuesOnTheBarEnds() {
      Legend legend = gradientLegend(true, null, true, auto(), 2024, 2025);
      legend.setBounds(X, Y, SMALL_CARD_W, legend.getPreferredHeight());
      legend.layout();
      Rectangle2D bar = band(legend).getBounds();

      assertEquals(List.of("2024", "2025"), endTexts(legend));
      assertTrue(minLabel(legend).getBounds().getMaxX() <= maxLabel(legend).getBounds().getX());
      assertEquals(bar.getX(), minLabel(legend).getBounds().getX(), EPS);
      assertEquals(bar.getMaxX(), maxLabel(legend).getBounds().getMaxX(), EPS);
   }

   @ParameterizedTest
   @ValueSource(doubles = { MAP_W, SMALL_CARD_W })
   void aClassicGradientKeepsTodaysBarAndValues(double w) {
      Legend legend = gradient(false, null, w, auto(), 100, 700);
      VLabel low = minLabel(legend);
      VLabel high = maxLabel(legend);
      double h = legend.getBounds().getHeight();
      double titleH = title(legend).getSize().getHeight();
      double labelPrefH = Math.max(low.getPreferredHeight(), high.getPreferredHeight());
      double bandH = Math.max(0, Math.min(
         h * band(legend).getPreferredHeight() / legend.getPreferredHeight(),
         h - labelPrefH - titleH - 2 * GAP));
      double bandY = Y + h - GAP - bandH - titleH;
      double labelH = Math.min(h - bandH, labelPrefH);
      double labelY = bandY - labelH - GAP;
      double minW = low.getPreferredWidth();
      double maxW = high.getPreferredWidth();
      // BAND_GAP 10 on each side, values centred on the bar's ends and nudged by GAP / 2
      double minX = Math.max(X + 1, X + 10 - minW / 2);
      double maxX = Math.max(minX + minW, X + w - maxW - 1);

      assertRect(new Rectangle2D.Double(X + 10, bandY, w - 20, bandH), band(legend).getBounds());
      assertRect(new Rectangle2D.Double(minX + GAP / 2.0, labelY, minW, labelH), low.getBounds());
      assertRect(new Rectangle2D.Double(maxX - GAP / 2.0, labelY, maxW, labelH), high.getBounds());
   }

   private static void assertRect(Rectangle2D expected, Rectangle2D actual) {
      assertEquals(expected.getX(), actual.getX(), EPS, "x " + actual);
      assertEquals(expected.getY(), actual.getY(), EPS, "y " + actual);
      assertEquals(expected.getWidth(), actual.getWidth(), EPS, "w " + actual);
      assertEquals(expected.getHeight(), actual.getHeight(), EPS, "h " + actual);
   }

   private static void assertInside(Legend legend, VLabel label) {
      Rectangle2D box = legend.getBounds();
      Rectangle2D text = label.getTransformedBounds().getBounds2D();

      for(Rectangle2D r : List.of(label.getBounds(), text)) {
         assertTrue(r.getX() >= box.getX() - EPS && r.getMaxX() <= box.getMaxX() + EPS,
                    r + " outside " + box);
      }
   }

   // the text's edges, without the label's insets
   private static double textLeft(VLabel label) {
      return label.getTransformedBounds().getBounds2D().getX() + label.getInsets().left;
   }

   private static double textRight(VLabel label) {
      return label.getTransformedBounds().getBounds2D().getMaxX() - label.getInsets().right;
   }

   private static List<String> endTexts(Legend legend) {
      return List.of(minLabel(legend).getText(), maxLabel(legend).getText());
   }

   private static ColorLegendBand band(Legend legend) {
      return (ColorLegendBand) ReflectionTestUtils.getField(legend, "band");
   }

   private static VLabel minLabel(Legend legend) {
      return (VLabel) ReflectionTestUtils.getField(legend, "minLabel");
   }

   private static VLabel maxLabel(Legend legend) {
      return (VLabel) ReflectionTestUtils.getField(legend, "maxLabel");
   }

   private static VLabel title(Legend legend) {
      return (VLabel) ReflectionTestUtils.getField(legend, "title");
   }

   // laid out at (X, Y), w wide and its preferred height
   private static Legend gradient(boolean modern, Insets padding, double w, Format fmt,
                                  double... values)
   {
      Legend legend = gradientLegend(modern, padding, false, fmt, values);
      legend.setBounds(X, Y, w, legend.getPreferredHeight());
      legend.layout();
      return legend;
   }

   // a right gradient legend of the measure m, titled Sum(Sales)
   private static Legend gradientLegend(boolean modern, Insets padding, boolean distinct,
                                        Format fmt, double... values)
   {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "m" };

      for(int i = 0; i < values.length; i++) {
         double v = values[i];
         rows[i + 1] = new Object[] { v == Math.rint(v) ? (Object) (int) v : v };
      }

      GradientColorFrame frame = new GradientColorFrame("m");
      frame.init(new DefaultDataSet(rows));
      frame.getLegendSpec().setTitle("Sum(Sales)");
      frame.getLegendSpec().getTextSpec().setFormat(fmt);

      if(padding != null) {
         frame.getLegendSpec().setPadding(padding);
      }

      EGraph graph = LegendTestSupport.graph(GraphConstants.RIGHT);
      graph.setLegendModernSpacing(modern);
      graph.setLegendDistinctLabels(distinct);
      return Legend.createLegend(frame, graph);
   }

   // the chart default format of a number field on Color
   private static ExtendedDecimalFormat auto() {
      return new ExtendedDecimalFormat(ExtendedDecimalFormat.AUTO_FORMAT,
                                       DecimalFormatSymbols.getInstance(Locale.US));
   }

   private static final double EPS = 1e-6;
   private static final int GAP = 4;
   private static final double X = 290.5;
   private static final double Y = 40;
   // the legend of a 400x240 map card, and of a 300x180 card
   private static final double MAP_W = 97;
   private static final double SMALL_CARD_W = 68.5;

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
