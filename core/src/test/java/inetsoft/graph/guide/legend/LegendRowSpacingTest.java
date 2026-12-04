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

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A top or bottom legend with an item gap sets its entries at their own width, the gap from each
 * label to the next swatch, and wraps a row when the next entry does not fit. An entry's bounds keep
 * room before its swatch and its padding after its label, out of the gap, so its selection outline
 * and hit area clear both. Side legends and legends without the gap keep their equal columns. Every
 * expected width comes from the font as measured here.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendRowSpacingTest {
   private static final String[] LINE_3 = { "North", "South", "West" };
   private static final String[] LINE_5 = { "Apparel", "Electronics", "Footwear", "Grocery", "Home" };
   private static final String[] BAR_5 =
      { "Small business", "Public sector", "Mid-market", "Enterprise", "Consumer" };
   private static final String[] DENSITIES = { "dense", "compact", "comfortable" };
   // an entry's own padding after its label
   private static final double END_PADDING = 5;
   // the room an entry keeps before its swatch
   private static final double LEAD = 2;
   // the modern legend's padding on each side
   private static final double LEGEND_PADDING = 4;
   // the swatch and the item's gap before its label
   private static final double SWATCH_TO_LABEL = LegendItem.DEFAULT_SYMBOL_SIZE + 5;

   @Test
   void theGapIsTheDensitysLegendGapToken() {
      assertArrayEquals(new int[] { 12, 16, 20 },
                        Arrays.stream(DENSITIES).mapToInt(LegendRowSpacingTest::token).toArray());
   }

   @Test
   void everyLabelIsFollowedByTheSameGapAtEachDensity() {
      for(String density : DENSITIES) {
         int gap = token(density);

         for(String[] labels : List.of(LINE_3, LINE_5)) {
            Legend legend = legend(chart(GraphConstants.TOP, gap, 400, labels));
            List<List<LegendItem>> rows = rows(legend);
            assertEquals(1, rows.size(), density + ": premise, one row");
            List<LegendItem> row = rows.get(0);

            for(int i = 0; i + 1 < row.size(); i++) {
               assertEquals(gap, row.get(i + 1).getSymbolX() - labelEnd(row.get(i)), 0.01,
                            density + ": gap after " + label(row.get(i)).getText());
            }
         }
      }
   }

   @Test
   void eachEntryKeepsItsPaddingAfterItsLabel() {
      for(String density : DENSITIES) {
         Legend legend = legend(chart(GraphConstants.TOP, token(density), 400, LINE_5));
         List<LegendItem> row = rows(legend).get(0);
         double right = legend.getBounds().getMaxX();

         for(int i = 0; i < row.size(); i++) {
            LegendItem item = row.get(i);
            VLabel label = label(item);
            // the row's last entry keeps what the legend's padding holds
            double end = i + 1 < row.size() ? labelEnd(item) + END_PADDING :
               Math.min(labelEnd(item) + END_PADDING, right);

            assertEquals(end, item.getBounds().getMaxX(), 0.01,
                         density + ": " + label.getText() + " ends past its label");
            assertTrue(item.getBounds().getMaxX() >= labelEnd(item) + LEGEND_PADDING - 0.5,
                       density + ": " + label.getText() + " clears its label");
            assertFalse(label.isTruncated(), label.getText() + " is cut");
         }
      }
   }

   @Test
   void eachEntryStartsJustBeforeItsSwatch() {
      for(String density : DENSITIES) {
         Legend legend = legend(chart(GraphConstants.TOP, token(density), 400, LINE_5));
         List<LegendItem> row = rows(legend).get(0);

         assertEquals(legend.getBounds().getX() + LEGEND_PADDING, row.get(0).getSymbolX(), 0.01,
                      density + ": the first swatch stays on the legend's padding");

         for(LegendItem item : row) {
            assertEquals(item.getSymbolX() - LEAD, item.getBounds().getX(), 0.01,
                         density + ": " + item.getLabel() + " starts before its swatch");
            assertEquals(item.getSymbolX() + SWATCH_TO_LABEL, label(item).getBounds().getX(),
                         0.01, density + ": " + item.getLabel() + "'s label follows the swatch");
         }
      }
   }

   @Test
   void theEntriesNeitherOverlapNorLeaveTheLegend() {
      for(String density : DENSITIES) {
         for(String[] labels : List.of(LINE_5, BAR_5)) {
            Legend legend = legend(chart(GraphConstants.TOP, token(density), 400, labels));
            Rectangle2D bounds = legend.getBounds();

            for(List<LegendItem> row : rows(legend)) {
               for(int i = 0; i < row.size(); i++) {
                  Rectangle2D box = row.get(i).getBounds();
                  assertTrue(box.getX() >= bounds.getX() - 1e-6 &&
                                box.getMaxX() <= bounds.getMaxX() + 1e-6,
                             density + ": " + row.get(i).getLabel() + " stays in the legend");

                  if(i + 1 < row.size()) {
                     assertTrue(box.getMaxX() <= row.get(i + 1).getBounds().getX() + 1e-6,
                                density + ": " + row.get(i).getLabel() + " overlaps the next");
                  }
               }
            }
         }
      }
   }

   @Test
   void aFiveEntryLineLegendAt400StaysOnOneRow() {
      for(String density : DENSITIES) {
         int gap = token(density);
         VGraph vgraph = chart(GraphConstants.TOP, gap, 400, LINE_5);
         Legend legend = legend(vgraph);
         double room = vgraph.getLegendGroup().getBounds().getWidth() - 8;

         assertTrue(need(legend, gap) <= room, density + ": premise, the measured row fits");
         assertEquals(1, rows(legend).size(), density + ": one row");
         assertEquals(1, legend.getItems().length, density + ": one row of items");
      }
   }

   @Test
   void aRowWrapsWhenTheNextEntryDoesNotFit() {
      int gap = token("compact");
      VGraph vgraph = chart(GraphConstants.TOP, gap, 400, BAR_5);
      Legend legend = legend(vgraph);
      List<List<LegendItem>> rows = rows(legend);
      Rectangle2D bounds = legend.getBounds();
      // the legend's own 4px paddings
      double left = bounds.getX() + LEGEND_PADDING;
      double right = bounds.getMaxX() - LEGEND_PADDING;

      assertTrue(need(legend, gap) > vgraph.getLegendGroup().getBounds().getWidth(),
                 "premise: the measured row does not fit");
      assertTrue(rows.size() > 1, "the row wraps");

      for(int r = 0; r < rows.size(); r++) {
         List<LegendItem> row = rows.get(r);
         assertEquals(left, row.get(0).getSymbolX(), 0.01, "row " + r + " starts at the left");
         assertTrue(labelEnd(row.get(row.size() - 1)) <= right + 0.5, "row " + r + " fits");

         for(int i = 0; i + 1 < row.size(); i++) {
            assertEquals(gap, row.get(i + 1).getSymbolX() - labelEnd(row.get(i)), 0.01);
         }

         // the swatch and label decide the fit, the paddings around them don't
         if(r + 1 < rows.size()) {
            LegendItem next = rows.get(r + 1).get(0);
            double end = labelEnd(row.get(row.size() - 1));
            assertTrue(end + gap + labelEnd(next) - next.getSymbolX() > right + 0.5,
                       next.getLabel() + " would not have fit on row " + r);
         }
      }

      assertEquals(rows.size(), legend.getItems().length, "the item rows follow the layout");
   }

   @Test
   void theLastEntrysPaddingDoesNotWidenTheRow() {
      int gap = token("compact");
      double need = need(legend(chart(GraphConstants.TOP, gap, 400, LINE_5)), gap);
      // the chart's own margins around the legend group
      double margins = 400 - chart(GraphConstants.TOP, gap, 400, LINE_5)
         .getLegendGroup().getBounds().getWidth();
      // room for the swatches, labels and gaps, 2px short of the last entry's padding
      int width = (int) Math.ceil(need + LEGEND_PADDING * 2 + margins + 2);
      VGraph vgraph = chart(GraphConstants.TOP, gap, width, LINE_5);
      Legend legend = legend(vgraph);
      double spare = vgraph.getLegendGroup().getBounds().getWidth() - LEGEND_PADDING * 2 - need;

      assertTrue(spare >= 0 && spare < END_PADDING, "premise: under 5px to spare, " + spare);
      assertEquals(1, rows(legend).size(), "the row still fits");
      assertEquals(need + LEGEND_PADDING * 2, legend.getBounds().getWidth(), 0.5,
                   "the legend is as wide as the content");

      List<LegendItem> row = rows(legend).get(0);
      LegendItem last = row.get(row.size() - 1);
      assertEquals(legend.getBounds().getMaxX(), last.getBounds().getMaxX(), 0.01,
                   "the last padding stops at the legend's edge");
   }

   @Test
   void aLegendBackOnColumnsDropsTheRoomAroundItsEntries() {
      VGraph vgraph = chart(GraphConstants.TOP, token("compact"), 400, BAR_5);
      Legend legend = legend(vgraph);
      assertTrue(rows(legend).size() > 1, "premise: laid out in rows");
      Rectangle2D bounds = legend.getBounds();
      double itemh = rows(legend).get(0).get(0).getBounds().getHeight();

      // room for one row: the entries go back to the columns
      legend.setBounds(bounds.getX(), bounds.getY(), bounds.getWidth(), itemh + 4);
      legend.layout();

      for(List<LegendItem> row : rows(legend)) {
         for(LegendItem item : row) {
            assertEquals(item.getBounds().getX(), item.getSymbolX(), 0.01, item.getLabel());
            assertEquals(item.getSymbolX() + SWATCH_TO_LABEL, label(item).getBounds().getX(), 0.01,
                         item.getLabel());
         }
      }
   }

   @Test
   void theLegendHeightFollowsTheRows() {
      // one long label: equal columns wrap, entries at their own width need one row
      String[] labels = { "A rather long series name", "B", "C", "D", "E", "F" };
      VGraph columns = chart(GraphConstants.TOP, 0, 400, labels);
      VGraph natural = chart(GraphConstants.TOP, token("compact"), 400, labels);
      Legend legend = legend(natural);
      double itemh = rows(legend).get(0).get(0).getBounds().getHeight();
      int columnRows = legend(columns).getItems().length;

      assertTrue(columnRows > 1, "premise: the columns wrap");
      assertEquals(1, rows(legend).size());
      assertEquals(columns.getLegendGroup().getBounds().getHeight() - (columnRows - 1) * itemh,
                   natural.getLegendGroup().getBounds().getHeight(), 0.01,
                   "the height of one row");
      assertEquals(legend(columns).getContentPreferredBounds().getHeight() -
                      (columnRows - 1) * itemh,
                   legend.getContentPreferredBounds().getHeight(), 0.01,
                   "the content is one row tall");
   }

   @Test
   void theTopCapStillHolds() {
      String[] labels = new String[30];

      for(int i = 0; i < labels.length; i++) {
         labels[i] = "Series " + i;
      }

      VGraph uncapped = chart(GraphConstants.TOP, token("compact"), 400, labels);
      assertTrue(uncapped.getLegendGroup().getBounds().getHeight() > 60,
                 "premise: the rows need more than the cap");

      EGraph graph = graph(GraphConstants.TOP, token("compact"), labels);
      graph.setLegendMaxRatio(0.25);
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data(labels), 0, 0, 400, 240);
      assertTrue(vgraph.getLegendGroup().getBounds().getHeight() <= 60 + 1e-6);
   }

   @Test
   void aBottomLegendFollowsTheSameRule() {
      int gap = token("compact");
      List<LegendItem> row = rows(legend(chart(GraphConstants.BOTTOM, gap, 400, LINE_3))).get(0);

      for(int i = 0; i + 1 < row.size(); i++) {
         assertEquals(gap, row.get(i + 1).getSymbolX() - labelEnd(row.get(i)), 0.01);
         assertEquals(labelEnd(row.get(i)) + END_PADDING, row.get(i).getBounds().getMaxX(), 0.01);
         assertEquals(row.get(i + 1).getSymbolX() - LEAD, row.get(i + 1).getBounds().getX(), 0.01);
      }
   }

   @Test
   void theAlignedRowTakesItsContentWidth() {
      int gap = token("compact");
      EGraph graph = graph(GraphConstants.TOP, gap, LINE_3);
      graph.setLegendAlignment(GraphConstants.LEFT_ALIGNMENT);
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data(LINE_3), 0, 0, 400, 240);
      Legend legend = legend(vgraph);
      List<LegendItem> row = rows(legend).get(0);
      LegendItem last = row.get(row.size() - 1);

      assertEquals(vgraph.getPlotBounds().getX(), legend.getBounds().getX(), 0.5);
      assertEquals(need(legend, gap) + LEGEND_PADDING * 2, legend.getBounds().getWidth(), 0.5);
      assertEquals(legend.getBounds().getMaxX() - LEGEND_PADDING, labelEnd(last), 0.5);
      // the last entry's padding runs into the legend's and stops at its edge
      assertEquals(legend.getBounds().getMaxX(), last.getBounds().getMaxX(), 0.01);
   }

   @Test
   void aLoneEntryWiderThanTheRowIsCutToIt() {
      String[] labels = { "A series name far too long to fit on a narrow chart at all", "B" };
      VGraph vgraph = chart(GraphConstants.TOP, token("compact"), 160, labels);
      Legend legend = legend(vgraph);
      Rectangle2D bounds = legend.getBounds();

      for(List<LegendItem> row : rows(legend)) {
         for(LegendItem item : row) {
            assertTrue(label(item).getBounds().getMaxX() <=
                          bounds.getMaxX() - LEGEND_PADDING + 0.5,
                       item.getLabel() + "'s label stays in the row");
            assertTrue(item.getBounds().getMaxX() <= bounds.getMaxX() + 1e-6,
                       item.getLabel() + " stays in the legend");
         }
      }
   }

   @Test
   void rowsThatDontFitTheHeightKeepEveryEntryAsTheColumnsDo() {
      EGraph graph = graph(GraphConstants.TOP, token("compact"), BAR_5);
      // room for one row only
      graph.setLegendMaxRatio(0.07);
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data(BAR_5), 0, 0, 400, 240);
      Legend legend = legend(vgraph);
      Rectangle2D bounds = legend.getBounds();

      assertEquals(1, rows(legend).size(), "every entry stays in the visible row");

      for(LegendItem item : rows(legend).get(0)) {
         assertTrue(item.getBounds().getMaxX() <= bounds.getMaxX() + 0.5, item.getLabel());
      }
   }

   @Test
   void thePaintedSwatchesFollowTheEntries() {
      Legend legend = legend(chart(GraphConstants.TOP, token("compact"), 400, LINE_3));
      Rectangle2D bounds = legend.getBounds();
      BufferedImage image = new BufferedImage((int) bounds.getMaxX() + 10,
                                              (int) bounds.getMaxY() + 10,
                                              BufferedImage.TYPE_INT_RGB);
      Graphics2D g = image.createGraphics();
      g.setColor(Color.WHITE);
      g.fillRect(0, 0, image.getWidth(), image.getHeight());
      // y-up graph coordinates, as the export paints them
      g.translate(0, image.getHeight());
      g.scale(1, -1);
      // Batik is not on the core test classpath; the label asks SVGSupport whether the graphics
      // is SVG, so seed a stub and restore the cache after
      SVGSupport saved = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);

      try {
         legend.paint(g);
      }
      finally {
         SVGSupport._CACHE[0] = saved;
         g.dispose();
      }

      for(LegendItem item : rows(legend).get(0)) {
         Rectangle2D box = item.getBounds();
         int row = image.getHeight() - 1 - (int) box.getCenterY();
         double swatch = box.getX() + LEAD;
         Color symbol = ((ColorFrame) legend.getVisualFrame()).getColor(item.getValue());

         assertTrue(near(new Color(image.getRGB((int) Math.ceil(swatch) + 1, row)), symbol),
                    item.getLabel() + ": the swatch starts after the entry's lead");
         assertFalse(near(new Color(image.getRGB((int) Math.floor(swatch) - 1, row)), symbol),
                     item.getLabel() + ": nothing of the swatch in the lead");
         assertFalse(near(new Color(image.getRGB((int) Math.floor(swatch) - 3, row)), symbol),
                     item.getLabel() + ": nothing of the swatch before the entry");
      }
   }

   @Test
   void aSideLegendKeepsItsColumns() {
      for(int layout : new int[] { GraphConstants.RIGHT, GraphConstants.LEFT }) {
         VGraph side = chart(layout, token("compact"), 400, BAR_5);
         assertSameLayout(chart(layout, 0, 400, BAR_5), side);
         assertNoRoomAroundTheEntries(legend(side));
      }
   }

   @Test
   void anInPlaceLegendKeepsItsColumns() {
      VGraph inPlace = chart(GraphConstants.IN_PLACE, token("compact"), 400, LINE_5);
      assertSameLayout(chart(GraphConstants.IN_PLACE, 0, 400, LINE_5), inPlace);
      assertNoRoomAroundTheEntries(legend(inPlace));
   }

   @Test
   void aClassicTopLegendKeepsEqualColumns() {
      EGraph graph = graph(GraphConstants.TOP, 0, LINE_5);
      graph.setLegendModernSpacing(false);
      graph.setLegendInMarkOrder(false);
      graph.setLegendAlignment(0);
      assertEquals(0, new EGraph().getLegendItemGap(), "premise: no gap unless the generator sets it");
      Legend legend = legend(Plotter.getPlotter(graph).plotAndLayout(data(LINE_5), 0, 0, 400, 240));
      List<LegendItem> row = rows(legend).get(0);
      double width = row.get(0).getBounds().getWidth();

      for(int i = 0; i < row.size(); i++) {
         assertEquals(width, row.get(i).getBounds().getWidth(), 0.01, "equal columns");

         if(i > 0) {
            assertEquals(width + 1, row.get(i).getBounds().getX() - row.get(i - 1).getBounds().getX(),
                         0.01, "a fixed pitch");
         }
      }

      assertNoRoomAroundTheEntries(legend);
   }

   // the gap the generator sets for a modern chart at the density
   private static int token(String density) {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity(density);
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      return VSChartChromeDefaults.legendItemGap(VizContext.of(chart.getVSAssemblyInfo()));
   }

   // the width a single row of every swatch, label and gap needs, from the measured labels
   private static double need(Legend legend, int gap) {
      double need = 0;
      List<LegendItem> items = new ArrayList<>();
      rows(legend).forEach(items::addAll);

      for(LegendItem item : items) {
         need += labelEnd(item) - item.getSymbolX();
      }

      return need + gap * (items.size() - 1);
   }

   // a column entry's swatch and label start where its bounds do
   private static void assertNoRoomAroundTheEntries(Legend legend) {
      for(List<LegendItem> row : rows(legend)) {
         for(LegendItem item : row) {
            assertEquals(item.getBounds().getX(), item.getSymbolX(), 0.01, item.getLabel());
            assertEquals(item.getSymbolX() + SWATCH_TO_LABEL, label(item).getBounds().getX(), 0.01,
                         item.getLabel());
         }
      }
   }

   private static double labelEnd(LegendItem item) {
      VLabel label = label(item);
      return label.getBounds().getX() +
         GTool.stringWidth(new String[] { label.getText() }, label.getFont());
   }

   private static VLabel label(LegendItem item) {
      for(int i = 0; i < item.getVisualCount(); i++) {
         if(item.getVisual(i) instanceof VLabel label) {
            return label;
         }
      }

      return fail("no label in " + item);
   }

   // the entries by row, top row first, each row left to right
   private static List<List<LegendItem>> rows(Legend legend) {
      TreeMap<Double, List<LegendItem>> rows = new TreeMap<>(Comparator.reverseOrder());

      for(int i = 0; i < legend.getVisualCount(); i++) {
         if(legend.getVisual(i) instanceof LegendItem item) {
            rows.computeIfAbsent(item.getBounds().getY(), y -> new ArrayList<>()).add(item);
         }
      }

      rows.values().forEach(r -> r.sort(Comparator.comparingDouble(i -> i.getBounds().getX())));
      return new ArrayList<>(rows.values());
   }

   private static boolean near(Color a, Color b) {
      return Math.abs(a.getRed() - b.getRed()) + Math.abs(a.getGreen() - b.getGreen()) +
         Math.abs(a.getBlue() - b.getBlue()) < 30;
   }

   private static void assertSameLayout(VGraph expected, VGraph actual) {
      assertEquals(expected.getLegendGroup().getBounds(), actual.getLegendGroup().getBounds());
      assertEquals(expected.getPlotBounds(), actual.getPlotBounds());
      Legend a = legend(expected);
      Legend b = legend(actual);
      assertEquals(a.getBounds(), b.getBounds());

      for(int i = 0; i < a.getVisualCount(); i++) {
         assertEquals(a.getVisual(i).getBounds(), b.getVisual(i).getBounds(), "visual " + i);
      }
   }

   private static Legend legend(VGraph vgraph) {
      assertEquals(1, vgraph.getLegendGroup().getLegendCount(), "premise: one legend");
      return vgraph.getLegendGroup().getLegend(0);
   }

   private static VGraph chart(int layout, int gap, int width, String... labels) {
      return Plotter.getPlotter(graph(layout, gap, labels))
         .plotAndLayout(data(labels), 0, 0, width, 240);
   }

   // a modern line chart with one line per label, the legend unframed as a modern row is
   private static EGraph graph(int layout, int gap, String... labels) {
      LineElement elem = new LineElement("Month", "Sales");
      CategoricalColorFrame color = new CategoricalColorFrame("Series");
      color.getLegendSpec().setBorder(GraphConstants.NONE);
      color.getLegendSpec().setTitleVisible(false);
      elem.setColorFrame(color);
      EGraph graph = new EGraph();
      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("Month"), new LinearScale("Sales")));
      graph.setLegendLayout(layout);
      graph.setLegendModernSpacing(true);
      graph.setLegendInMarkOrder(true);
      graph.setLegendItemGap(gap);
      return graph;
   }

   private static DefaultDataSet data(String... labels) {
      Object[][] rows = new Object[labels.length * 2 + 1][];
      rows[0] = new Object[] { "Month", "Series", "Sales" };

      for(int i = 0; i < labels.length; i++) {
         rows[i * 2 + 1] = new Object[] { "M01", labels[i], 100 + i };
         rows[i * 2 + 2] = new Object[] { "M02", labels[i], 120 + i };
      }

      return new DefaultDataSet(rows);
   }
}
