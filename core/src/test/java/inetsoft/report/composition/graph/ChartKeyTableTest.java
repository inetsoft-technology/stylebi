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
package inetsoft.report.composition.graph;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.guide.legend.ColorLegendItem;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.KeyEntry;
import inetsoft.uql.viewsheet.internal.richtitle.KeySwatch;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The key's entries come from the chart's colour legend built off-screen.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartKeyTableTest {
   @Test
   void entriesFollowTheLegendItems() {
      EGraph graph = chart(GraphTypes.CHART_BAR, FOUR, info -> info.setColorField(color("Region")),
                           desc -> desc.getLegendsDescriptor().getColorLegendDescriptor()
                              .setLabelAlias("West", "Westward"));
      VisualFrame[] keys = graph.getKeyFrames();
      assertEquals(1, keys.length, "premise: one colour legend");
      // an item hidden one by one, as script and date comparison hide it
      keys[0].getLegendSpec().setVisible("South", false);

      ChartKeyTable table = ChartKeyTable.of(graph, 12);

      assertEquals(List.of("East", "North", "Westward"), labels(table));
      assertEquals(3, table.total());
      assertEquals(12, table.entryGap());
   }

   @Test
   void multiMeasureColoursGiveMeasureNames() {
      EGraph graph = chart(GraphTypes.CHART_BAR, FOUR, info -> info.addYField(measure("Profit")),
                           desc -> { });
      VisualFrame[] keys = graph.getKeyFrames();
      assertEquals(1, keys.length, "premise: one measure legend");
      assertInstanceOf(MultiMeasureColorFrame.class, keys[0], "premise: the measures' colours");
      assertNull(keys[0].getField(), "premise: a measure legend has no field");

      ChartKeyTable table = ChartKeyTable.of(graph, 12);

      assertEquals(List.of("Total", "Profit"), labels(table));
      assertEquals(rowLabels(graph, keys[0]), labels(table));
   }

   @Test
   void mergedLineAndShapeGiveTheirSwatches() {
      EGraph line = chart(GraphTypes.CHART_LINE, ROWS, info -> {
         info.setColorField(color("Region"));
         // a line chart's shape field draws lines
         info.setShapeField(aesthetic("Region", new CategoricalLineFrameWrapper()));
      }, desc -> { });
      assertInstanceOf(LineFrame.class, line.getKeyFrames()[0], "premise: the merged line legend");
      EGraph shape = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      }, desc -> { });
      assertInstanceOf(ShapeFrame.class, shape.getKeyFrames()[0], "premise: the merged shape legend");

      ChartKeyTable lines = ChartKeyTable.of(line, 12);
      ChartKeyTable shapes = ChartKeyTable.of(shape, 12);

      assertEquals(List.of("A", "B", "C"), labels(lines));
      assertEquals(List.of("A", "B", "C"), labels(shapes));

      for(KeyEntry entry : lines.entries()) {
         assertEquals(30, entry.swatch().width(12), entry.label());
      }

      for(KeyEntry entry : shapes.entries()) {
         assertEquals(12, entry.swatch().width(12), entry.label());
      }
   }

   @Test
   void multiStyleGivesOneRow() {
      EGraph graph = multiStyle();
      VisualFrame[] keys = graph.getKeyFrames();
      assertEquals(2, keys.length, "premise: two colour legends");
      List<String> row = new ArrayList<>();

      for(VisualFrame key : keys) {
         row.addAll(rowLabels(graph, key));
      }

      ChartKeyTable table = ChartKeyTable.of(graph, 12);

      assertEquals(row, labels(table));
      assertEquals(Set.of("A", "B", "C", "Gold", "Silver", "Bronze"), new HashSet<>(labels(table)));
      assertEquals(6, table.total());
   }

   @Test
   void authorHiddenLegendStillGivesEntries() {
      EGraph shown = bar(true);
      EGraph hidden = bar(false);
      assertEquals(0, hidden.getVisualFrames().length, "premise: no colour legend shows");

      assertEquals(List.of("A", "B", "C"), labels(ChartKeyTable.of(shown, 12)));
      assertEquals(labels(ChartKeyTable.of(shown, 12)), labels(ChartKeyTable.of(hidden, 12)));
   }

   @Test
   void noKeyForSizeGradientOrOtherFieldLegends() {
      EGraph three = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
         info.setSizeField(measureAesthetic("Total", new LinearSizeFrameWrapper()));
      }, desc -> { });
      assertEquals(List.of("Color:Region", "Size:Total", "Shape:Tier"), names(three.getKeyFrames()),
                   "premise: colour, size and shape legends");

      assertEquals(List.of("A", "B", "C"), labels(ChartKeyTable.of(three, 12)));

      EGraph gradient = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(measureAesthetic("Total", new GradientColorFrameWrapper()));
         info.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
      }, desc -> { });
      VisualFrame[] keys = gradient.getKeyFrames();
      assertTrue(Arrays.stream(keys).anyMatch(f -> f instanceof LinearColorFrame),
                 "premise: a gradient legend");
      assertTrue(Arrays.stream(keys).anyMatch(f -> f instanceof ShapeFrame),
                 "premise: a shape legend");

      ChartKeyTable table = ChartKeyTable.of(gradient, 12);

      assertEquals(List.of(), table.entries());
      assertEquals(0, table.total());
   }

   @Test
   void moreThanThirtyValuesAreCapped() {
      List<String> regions = new ArrayList<>();

      for(int i = 1; i <= 34; i++) {
         regions.add(String.format("R%02d", i));
      }

      EGraph graph = chart(GraphTypes.CHART_BAR, rows(regions),
                           info -> info.setColorField(color("Region")), desc -> { });

      ChartKeyTable table = ChartKeyTable.of(graph, 12);

      assertEquals(30, ChartKeyTable.MAX_ENTRIES);
      assertEquals(regions.subList(0, 30), labels(table));
      assertEquals(34, table.total());
   }

   @Test
   void aTriangleSwatchPointsUp() {
      CategoricalShapeFrame shapes = new CategoricalShapeFrame("Region");
      shapes.init(new DefaultDataSet(ROWS));

      for(Object value : shapes.getValues()) {
         shapes.setShape(value, GShape.FILLED_TRIANGLE);
      }

      KeySwatch swatch = ChartKeyTable.of(pointGraph(shapes), 12).entries().get(0).swatch();
      BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      paint(swatch, g, 4, 4, 24);
      g.dispose();
      int top = -1;
      int bottom = -1;

      for(int y = 0; y < image.getHeight(); y++) {
         if(paintedWidth(image, y) > 0) {
            top = top < 0 ? y : top;
            bottom = y;
         }
      }

      assertTrue(top >= 4 && bottom < 4 + 24, "inside its box: " + top + ".." + bottom);
      assertTrue(paintedWidth(image, top) < paintedWidth(image, bottom),
                 "top " + paintedWidth(image, top) + ", bottom " + paintedWidth(image, bottom));
   }

   @Test
   void anImageShapeSwatchPaints() {
      BufferedImage icon = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
      Graphics2D ig = icon.createGraphics();
      ig.setColor(Color.RED);
      ig.fillRect(0, 0, 8, 8);
      ig.dispose();
      CategoricalShapeFrame shapes = new CategoricalShapeFrame("Region");
      shapes.init(new DefaultDataSet(ROWS));

      for(Object value : shapes.getValues()) {
         shapes.setShape(value, new GShape.ImageShape(icon));
      }

      KeySwatch swatch = ChartKeyTable.of(pointGraph(shapes), 12).entries().get(0).swatch();
      BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();

      assertDoesNotThrow(() -> paint(swatch, g, 2, 2, 12));
      g.dispose();
      assertEquals(12, swatch.width(12));
      assertNotEquals(0, image.getRGB(8, 8) >>> 24, "the image is painted");
   }

   @Test
   void aLineSwatchKeepsTheLegendsLineWidthAndDashes() {
      EGraph graph = mergedLine();
      LineFrame frame = (LineFrame) graph.getKeyFrames()[0];
      List<LegendItem> items = Legend.createLegend(frame, graph).getRowItems();
      List<KeyEntry> entries = ChartKeyTable.of(graph, 12).entries();
      assertEquals(rowLabels(graph, frame), entries.stream().map(KeyEntry::label).toList(),
                   "premise: the key reads the legend's items");

      for(int i = 0; i < items.size(); i++) {
         LegendItem item = items.get(i);
         String label = item.getLabel();
         assertEquals(12, item.getKeySymbolSize(), "premise: the legend's symbol size");
         KeySwatch swatch = entries.get(i).swatch();
         assertEquals(20, swatch.width(8), label);
         BufferedImage legend = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
         Graphics2D lg = legend.createGraphics();
         item.paintKeySymbol(lg, 2, 2);
         lg.dispose();
         BufferedImage key = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
         Graphics2D kg = key.createGraphics();
         paint(swatch, kg, 2, 2, 8);
         kg.dispose();
         double lineWidth = frame.getLine(item.getValue()).getLineWidth();

         assertEquals(lineWidth, thickness(legend), 0.05, "premise: the legend's line, " + label);
         assertEquals(thickness(legend), thickness(key), 0.05, "line width, " + label);
         List<Integer> keyRuns = runs(key);
         int whole = keyRuns.size() - 1;
         assertTrue(i == 0 || whole >= 4, "premise: a dashed line, " + label + ": " + keyRuns);
         assertTrue(whole < runs(legend).size(), label + ": " + keyRuns + " " + runs(legend));
         assertEquals(runs(legend).subList(0, whole), keyRuns.subList(0, whole),
                      "dashes, " + label);
         assertEquals(2, firstColumn(key), label);
         assertTrue(firstColumn(key) + keyRuns.stream().mapToInt(n -> n).sum() <= 2 + 20,
                    "inside its box, " + label + ": " + keyRuns);
      }

      assertEquals(List.of(20), runs(swatchImage(entries.get(0).swatch(), 8)),
                   "a solid line is as long as the swatch");
   }

   @Test
   void swatchFollowsSymbolSize() {
      KeySwatch at15 = firstSwatch(barAtSymbolSize(15));
      assertEquals(10, at15.height(8));
      assertEquals(5, at15.labelGap(3));
      assertEquals(8, firstSwatch(barAtSymbolSize(12)).height(8));
      assertEquals(9, firstSwatch(barAtSymbolSize(13)).height(8));
      assertEquals(4, firstSwatch(barAtSymbolSize(6)).height(8));
   }

   @Test
   void lineSwatchKeepsItsBox() {
      for(int size : new int[] { 15, 50 }) {
         KeySwatch swatch = firstSwatch(lineAtSymbolSize(size));
         assertEquals(8, swatch.height(8), "the box at symbol size " + size);
         assertEquals(20, swatch.width(swatch.height(8)), "the box at symbol size " + size);
      }
   }

   @Test
   void lineSwatchPaintsTheSameAtAnySymbolSize() {
      KeySwatch base = firstSwatch(lineAtSymbolSize(12));
      assertEquals(8, base.height(8), "premise: the default box");

      for(int size : new int[] { 15, 50 }) {
         KeySwatch swatch = firstSwatch(lineAtSymbolSize(size));
         assertEquals(base.svg(8), swatch.svg(8), "svg at symbol size " + size);
         BufferedImage expected = swatchImage(base, 8);
         BufferedImage actual = swatchImage(swatch, 8);
         assertEquals(runs(expected), runs(actual), "paint at symbol size " + size);
         assertEquals(thickness(expected), thickness(actual), 0.001, "line width, " + size);
      }
   }

   @Test
   void anOverridingSpecSizesTheSwatchAsThatSizeWould() {
      EGraph graph = barAtSymbolSize(12);
      KeySwatch at15 = firstSwatch(barAtSymbolSize(15));
      VisualFrame frame = graph.getKeyFrames()[0];
      LegendSpec spec = frame.getLegendSpec().clone();
      spec.setSymbolSize(15);
      KeySwatch swatch = ChartKeyTable.of(graph, 0, identity(frame, spec)).entries().get(0).swatch();
      assertEquals(at15.height(11), swatch.height(11));
      assertEquals(at15.svg(at15.height(11)), swatch.svg(swatch.height(11)));
      assertTrue(samePixels(swatchImage(at15, 24), swatchImage(swatch, 24)));
      assertEquals(12, frame.getLegendSpec().getSymbolSize());
   }

   @Test
   void anOverridingSpecRoundsTheSwatch() {
      EGraph graph = roundingBar(false);
      VisualFrame frame = graph.getKeyFrames()[0];
      LegendSpec spec = frame.getLegendSpec().clone();
      spec.setSymbolRoundCorners(true);
      KeySwatch overridden =
         ChartKeyTable.of(graph, 0, identity(frame, spec)).entries().get(0).swatch();
      KeySwatch square = firstSwatch(graph);
      assertFalse(samePixels(swatchImage(square, 24), swatchImage(overridden, 24)));
      assertTrue(samePixels(swatchImage(firstSwatch(roundingBar(true)), 24),
                            swatchImage(overridden, 24)));
      assertEquals(firstSwatch(roundingBar(true)).svg(8), overridden.svg(8));
      assertFalse(frame.getLegendSpec().isSymbolRoundCorners());
   }

   @Test
   void withoutOverridesTheTableIsAsBefore() {
      EGraph graph = barAtSymbolSize(12);
      ChartKeyTable plain = ChartKeyTable.of(graph, 4);
      ChartKeyTable empty = ChartKeyTable.of(graph, 4, Map.of());
      assertEquals(plain.total(), empty.total());
      assertEquals(plain.entryGap(), empty.entryGap());
      assertEquals(plain.entries().size(), empty.entries().size());

      for(int i = 0; i < plain.entries().size(); i++) {
         KeySwatch a = plain.entries().get(i).swatch();
         KeySwatch b = empty.entries().get(i).swatch();
         assertEquals(plain.entries().get(i).label(), empty.entries().get(i).label());
         assertEquals(a.height(8), b.height(8));
         assertEquals(a.svg(8), b.svg(8));
         assertTrue(samePixels(swatchImage(a, 24), swatchImage(b, 24)));
      }
   }

   private static boolean samePixels(BufferedImage a, BufferedImage b) {
      return a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight() &&
         Arrays.equals(a.getRGB(0, 0, a.getWidth(), a.getHeight(), null, 0, a.getWidth()),
                       b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()));
   }

   private static Map<VisualFrame, LegendSpec> identity(VisualFrame frame, LegendSpec spec) {
      Map<VisualFrame, LegendSpec> map = new IdentityHashMap<>();
      map.put(frame, spec);
      return map;
   }

   // a modern bar, the only mark that honours the descriptor's round corners
   private static EGraph roundingBar(boolean round) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(measure("Total"));
      cinfo.setColorField(color("Region"));
      cinfo.updateChartType(false);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolRoundCorners(round);
      return generate(cinfo, VizMark.MODERN_LIGHT, desc, ROWS);
   }

   private static EGraph lineAtSymbolSize(int size) {
      return chart(GraphTypes.CHART_LINE, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalLineFrameWrapper()));
      }, desc -> desc.getLegendsDescriptor().getShapeLegendDescriptor().setSymbolSize(size));
   }

   private static EGraph barAtSymbolSize(int size) {
      return chart(GraphTypes.CHART_BAR, ROWS, info -> info.setColorField(color("Region")),
                   desc -> desc.getLegendsDescriptor().getColorLegendDescriptor()
                      .setSymbolSize(size));
   }

   private static KeySwatch firstSwatch(EGraph graph) {
      return ChartKeyTable.of(graph, 12).entries().get(0).swatch();
   }

   @Test
   void aDotLegendGivesDotSwatches() {
      EGraph dot = bar(true, VizMark.MODERN_LIGHT, true);
      assertTrue(dot.getKeyFrames()[0].getLegendSpec().isSymbolDot());
      ChartKeyTable table = ChartKeyTable.of(dot, 12);
      assertFalse(table.entries().isEmpty());

      for(KeyEntry entry : table.entries()) {
         for(int height : new int[] { 8, 12, 24 }) {
            assertDots(entry.swatch(), height, entry.label());
         }
      }

      // core tests have no SVG support; the painted mask stands for the svg
      KeySwatch swatch = table.entries().get(0).swatch();
      assertEquals(8, swatch.height(8));
      assertEquals(8, swatch.width(8));
   }

   @Test
   void aDotKeySwatchMatchesItsLegendItem() {
      EGraph graph = bar(true, VizMark.MODERN_LIGHT, true);
      KeySwatch swatch = ChartKeyTable.of(graph, 12).entries().get(0).swatch();
      LegendItem item = Legend.createLegend(graph.getKeyFrames()[0], graph).getRowItems().get(0);
      BufferedImage key = swatchImage(swatch, 12);
      BufferedImage legend = new BufferedImage(key.getWidth(), key.getHeight(),
                                               BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = legend.createGraphics();

      try {
         item.paintKeySymbol(g, 2, 2);
      }
      finally {
         g.dispose();
      }

      for(int x = 0; x < key.getWidth(); x++) {
         for(int y = 0; y < key.getHeight(); y++) {
            assertEquals(alpha(legend, x, y), alpha(key, x, y), 16, "alpha at " + x + "," + y);
         }
      }

      assertEquals(legend.getRGB(8, 8), key.getRGB(8, 8));
   }

   @Test
   void aDotSwatchFollowsSymbolSize() {
      KeySwatch at15 = firstSwatch(dotBarAtSymbolSize(15));
      assertEquals(10, at15.height(8));
      assertEquals(15, at15.width(15));
      assertEquals(5, at15.labelGap(3));
      assertEquals(8, firstSwatch(dotBarAtSymbolSize(12)).height(8));
      assertEquals(9, firstSwatch(dotBarAtSymbolSize(13)).height(8));
      KeySwatch at6 = firstSwatch(dotBarAtSymbolSize(6));
      assertEquals(4, at6.height(8));
      assertEquals(4, at6.width(4));
      BufferedImage image = swatchImage(at6, 4);
      assertTrue(alpha(image, 2, 2) < alpha(image, 4, 4));
   }

   @Test
   void anAuthorHiddenDotLegendKeysDots() {
      EGraph hidden = bar(false, VizMark.MODERN_LIGHT, true);
      assertEquals(0, hidden.getVisualFrames().length, "premise: no colour legend shows");

      for(KeyEntry entry : ChartKeyTable.of(hidden, 12).entries()) {
         assertDots(entry.swatch(), 12, entry.label());
      }
   }

   @Test
   void aClassicChartIgnoresDot() {
      EGraph dot = bar(true, null, true);
      assertFalse(dot.getKeyFrames()[0].getLegendSpec().isSymbolDot());
      // core tests have no SVG support; the painted mask stands for the svg
      assertArrayEquals(
         swatchImage(firstSwatch(bar(true, null, false)), 8).getRGB(0, 0, 28, 12, null, 0, 28),
         swatchImage(firstSwatch(dot), 8).getRGB(0, 0, 28, 12, null, 0, 28));
   }

   @Test
   void mergedLegendsIgnoreDot() {
      EGraph plainLine = mergedLine(VizMark.MODERN_LIGHT, false);
      EGraph dotLine = mergedLine(VizMark.MODERN_LIGHT, true);
      assertEquals(30, firstSwatch(dotLine).width(12));
      BufferedImage plainMask = swatchImage(firstSwatch(plainLine), 8);
      BufferedImage dotMask = swatchImage(firstSwatch(dotLine), 8);
      assertArrayEquals(plainMask.getRGB(0, 0, plainMask.getWidth(), plainMask.getHeight(), null, 0, plainMask.getWidth()),
                        dotMask.getRGB(0, 0, dotMask.getWidth(), dotMask.getHeight(), null, 0, dotMask.getWidth()));

      EGraph plainShape = mergedShape(VizMark.MODERN_LIGHT, false);
      EGraph dotShape = mergedShape(VizMark.MODERN_LIGHT, true);
      assertEquals(12, firstSwatch(dotShape).width(12));
      BufferedImage plain = swatchImage(firstSwatch(plainShape), 12);
      BufferedImage dot = swatchImage(firstSwatch(dotShape), 12);

      for(int x = 0; x < plain.getWidth(); x++) {
         for(int y = 0; y < plain.getHeight(); y++) {
            assertEquals(plain.getRGB(x, y), dot.getRGB(x, y));
         }
      }
   }

   @Test
   void multiStyleDotsOnlyItsOwnLegend() {
      EGraph graph = multiStyle(VizMark.MODERN_LIGHT, true);
      assertEquals(2, graph.getKeyFrames().length, "premise: two colour legends");
      Set<String> region = Set.of("A", "B", "C");
      int dots = 0;
      int squares = 0;

      for(KeyEntry entry : ChartKeyTable.of(graph, 12).entries()) {
         BufferedImage image = swatchImage(entry.swatch(), 12);

         if(region.contains(entry.label())) {
            assertTrue(alpha(image, 2, 2) <= 64, "dot " + entry.label());
            dots++;
         }
         else {
            assertTrue(alpha(image, 2, 2) > 64, "square " + entry.label());
            squares++;
         }
      }

      assertEquals(3, dots);
      assertEquals(3, squares);
   }

   @Test
   void anOverridingSpecDrawsADot() {
      EGraph graph = bar(true, VizMark.MODERN_LIGHT, false);
      VisualFrame frame = graph.getKeyFrames()[0];
      LegendSpec spec = frame.getLegendSpec().clone();
      spec.setSymbolDot(true);
      KeySwatch overridden =
         ChartKeyTable.of(graph, 0, identity(frame, spec)).entries().get(0).swatch();
      KeySwatch square = firstSwatch(graph);
      assertFalse(samePixels(swatchImage(square, 24), swatchImage(overridden, 24)));
      assertTrue(samePixels(swatchImage(firstSwatch(bar(true, VizMark.MODERN_LIGHT, true)), 24),
                            swatchImage(overridden, 24)));
      assertDots(overridden, 12, "overridden");
      assertFalse(frame.getLegendSpec().isSymbolDot());
   }

   @Test
   void dotLeavesLinesMarkersAndTheMilestoneDiamond() {
      for(EGraph graph : List.of(mergedLine(VizMark.MODERN_LIGHT, false),
                                 mergedShape(VizMark.MODERN_LIGHT, false)))
      {
         VisualFrame frame = graph.getKeyFrames()[0];
         LegendSpec spec = frame.getLegendSpec().clone();
         spec.setSymbolDot(true);
         KeySwatch overridden =
            ChartKeyTable.of(graph, 0, identity(frame, spec)).entries().get(0).swatch();
         assertTrue(samePixels(swatchImage(firstSwatch(graph), 12), swatchImage(overridden, 12)),
                    frame.getClass().getSimpleName());
      }

      CategoricalColorFrame color = new CategoricalColorFrame("Status");
      color.init(new DefaultDataSet(new Object[][] { { "Status" }, { "a" } }));
      LegendSpec dot = color.getLegendSpec().clone();
      dot.setSymbolDot(true);
      ColorLegendItem plain =
         new ColorLegendItem("Milestone Date", "Milestone Date", color, GShape.FILLED_DIAMOND);
      ColorLegendItem dotted =
         new ColorLegendItem("Milestone Date", "Milestone Date", color, GShape.FILLED_DIAMOND);
      dotted.setKeySymbolSpec(dot);
      assertNotNull(plain.getSymbolShape(), "premise: the milestone has its marker");
      BufferedImage drawn = keySymbol(plain);
      assertTrue(alpha(drawn, 8, 8) > 64, "premise: the diamond paints its centre");
      assertTrue(alpha(drawn, 2, 2) <= 64, "premise: the diamond leaves its box corner");
      assertTrue(samePixels(keySymbol(plain), keySymbol(dotted)));
   }

   private static BufferedImage keySymbol(LegendItem item) {
      BufferedImage image = new BufferedImage(60, 60, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      SVGSupport saved = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);

      try {
         item.paintKeySymbol(g, 2, 2);
      }
      finally {
         SVGSupport._CACHE[0] = saved;
         g.dispose();
      }

      return image;
   }

   @Test
   void aColourSwatchScalesWithItsHeight() {
      KeySwatch swatch = ChartKeyTable.of(bar(true), 12).entries().get(0).swatch();

      for(int height : new int[] { 8, 12, 24 }) {
         BufferedImage image = swatchImage(swatch, height);
         int rows = 0;

         for(int y = 0; y < image.getHeight(); y++) {
            rows += paintedWidth(image, y) > 0 ? 1 : 0;
         }

         assertEquals(height, swatch.width(height));
         assertEquals(height, rows, "height " + height);
         assertEquals(height, paintedWidth(image, 2 + height / 2), "height " + height);
      }
   }

   // a line chart coloured and line-styled by Region
   private static EGraph mergedLine() {
      EGraph graph = chart(GraphTypes.CHART_LINE, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalLineFrameWrapper()));
      }, desc -> { });
      assertInstanceOf(LineFrame.class, graph.getKeyFrames()[0], "premise: the merged line legend");
      return graph;
   }

   // the swatch painted at (2, 2)
   private static BufferedImage swatchImage(KeySwatch swatch, int height) {
      BufferedImage image = new BufferedImage(height * 3 + 4, height + 4,
                                              BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      paint(swatch, g, 2, 2, height);
      g.dispose();
      return image;
   }

   // the coverage of a column, in pixels
   private static double coverage(BufferedImage image, int x) {
      double sum = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         sum += (image.getRGB(x, y) >>> 24) / 255.0;
      }

      return sum;
   }

   // the thickest column of a horizontal line, in pixels
   private static double thickness(BufferedImage image) {
      double max = 0;

      for(int x = 0; x < image.getWidth(); x++) {
         max = Math.max(max, coverage(image, x));
      }

      return max;
   }

   private static int firstColumn(BufferedImage image) {
      for(int x = 0; x < image.getWidth(); x++) {
         if(coverage(image, x) > 0.5) {
            return x;
         }
      }

      return -1;
   }

   // the lengths of a horizontal line's dashes and gaps, from its first dash to its last
   private static List<Integer> runs(BufferedImage image) {
      List<Integer> runs = new ArrayList<>();
      int start = firstColumn(image);
      int end = start;

      for(int x = start; x >= 0 && x < image.getWidth(); x++) {
         end = coverage(image, x) > 0.5 ? x : end;
      }

      Boolean on = null;

      for(int x = start; x >= 0 && x <= end; x++) {
         boolean painted = coverage(image, x) > 0.5;

         if(on == null || painted != on) {
            runs.add(1);
            on = painted;
         }
         else {
            runs.set(runs.size() - 1, runs.get(runs.size() - 1) + 1);
         }
      }

      return runs;
   }

   // painting a shape asks SVGSupport whether the graphics is SVG
   private static void paint(KeySwatch swatch, Graphics2D g, int x, int y, int height) {
      SVGSupport saved = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);

      try {
         swatch.paint(g, x, y, height);
      }
      finally {
         SVGSupport._CACHE[0] = saved;
      }
   }

   // the number of painted pixels in a row
   private static int paintedWidth(BufferedImage image, int y) {
      int width = 0;

      for(int x = 0; x < image.getWidth(); x++) {
         if((image.getRGB(x, y) >>> 24) > 64) {
            width++;
         }
      }

      return width;
   }

   // points of Total by Year, coloured and shaped by Region
   private static EGraph pointGraph(ShapeFrame shapes) {
      DefaultDataSet data = new DefaultDataSet(ROWS);
      CategoricalColorFrame colors = new CategoricalColorFrame("Region");
      colors.init(data);
      PointElement point = new PointElement();
      point.addDim("Year");
      point.addVar("Total");
      point.setColorFrame(colors);
      point.setShapeFrame(shapes);
      EGraph graph = new EGraph();
      graph.addElement(point);
      CategoricalScale x = new CategoricalScale("Year");
      x.init(data);
      LinearScale y = new LinearScale("Total");
      y.init(data);
      graph.setCoordinate(new RectCoord(x, y));
      assertInstanceOf(ShapeFrame.class, graph.getKeyFrames()[0], "premise: the merged shape legend");
      return graph;
   }

   static EGraph bar(boolean colorShown) {
      return bar(colorShown, null, false);
   }

   private static EGraph bar(boolean colorShown, VizMark mark, boolean dot) {
      return chart(GraphTypes.CHART_BAR, mark, ROWS, info -> info.setColorField(color("Region")),
                   desc -> {
                      desc.getLegendsDescriptor().getColorLegendDescriptor()
                         .setVisible(colorShown);
                      desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolDot(dot);
                   });
   }

   private static EGraph dotBarAtSymbolSize(int size) {
      return chart(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, ROWS,
                   info -> info.setColorField(color("Region")),
                   desc -> {
                      desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolSize(size);
                      desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolDot(true);
                   });
   }

   private static EGraph mergedLine(VizMark mark, boolean dot) {
      return chart(GraphTypes.CHART_LINE, mark, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalLineFrameWrapper()));
      }, desc -> desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolDot(dot));
   }

   private static EGraph mergedShape(VizMark mark, boolean dot) {
      return chart(GraphTypes.CHART_POINT, mark, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      }, desc -> desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolDot(dot));
   }

   // the number of painted rows, the width of the first and of the centre row
   private static int[] profile(BufferedImage image, int height) {
      int rows = 0;
      int top = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         if(paintedWidth(image, y) > 0) {
            top = rows == 0 ? paintedWidth(image, y) : top;
            rows++;
         }
      }

      return new int[] { rows, top, paintedWidth(image, 2 + height / 2) };
   }

   private static int alpha(BufferedImage image, int x, int y) {
      return image.getRGB(x, y) >>> 24;
   }

   private static void assertDots(KeySwatch swatch, int height, String message) {
      BufferedImage image = swatchImage(swatch, height);
      int[] profile = profile(image, height);
      assertEquals(height, profile[0], message + " rows at " + height);
      assertEquals(height, profile[2], message + " centre row at " + height);
      assertTrue(profile[1] <= 0.6 * height, message + " top row " + profile[1] + " at " + height);
      assertTrue(alpha(image, 2, 2) <= 64, message + " corner at " + height);
   }



   // Total as a bar coloured by Region, Profit as a line coloured by Tier
   static EGraph multiStyle() {
      return multiStyle(null, false);
   }

   private static EGraph multiStyle(VizMark mark, boolean regionDot) {
      VSChartAggregateRef total = measure("Total");
      total.setChartType(GraphTypes.CHART_BAR);
      total.setRTChartType(GraphTypes.CHART_BAR);
      VSAestheticRef region = color("Region");
      region.getLegendDescriptor().setSymbolDot(regionDot);
      region.getLegendDescriptor().setSymbolRoundCorners(false);
      total.setColorField(region);
      VSChartAggregateRef profit = measure("Profit");
      profit.setChartType(GraphTypes.CHART_LINE);
      profit.setRTChartType(GraphTypes.CHART_LINE);
      VSAestheticRef tier = color("Tier");
      tier.getLegendDescriptor().setSymbolRoundCorners(false);
      profit.setColorField(tier);
      VSChartDimensionRef year = new VSChartDimensionRef(new BaseField("Year"));
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(year);
      cinfo.addYField(total);
      cinfo.addYField(profit);
      cinfo.setRTXFields(new ChartRef[] { year });
      cinfo.setRTYFields(new ChartRef[] { total, profit });
      return generate(cinfo, mark, new ChartDescriptor(), ROWS);
   }

   static EGraph chart(int type, Object[][] rows, Consumer<VSChartInfo> bind,
                       Consumer<ChartDescriptor> describe)
   {
      return chart(type, null, rows, bind, describe);
   }

   private static EGraph chart(int type, VizMark mark, Object[][] rows,
                               Consumer<VSChartInfo> bind, Consumer<ChartDescriptor> describe)
   {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(measure("Total"));
      bind.accept(cinfo);
      cinfo.updateChartType(false);
      ChartDescriptor desc = new ChartDescriptor();
      describe.accept(desc);
      return generate(cinfo, mark, desc, rows);
   }

   static EGraph generate(VSChartInfo cinfo, VizMark mark, ChartDescriptor desc,
                          Object[][] rows)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());
      GraphGenerator generator = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null);
      EGraph graph = generator.createEGraph();
      Plotter.getPlotter(graph).plotAndLayout(generator.getData(), 0, 0, 800, 400);
      return graph;
   }

   static VSAestheticRef color(String field) {
      return aesthetic(field, new CategoricalColorFrameWrapper());
   }

   static VSAestheticRef aesthetic(String field, VisualFrameWrapper wrapper) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setALLDataRef(new VSChartDimensionRef(new BaseField(field)));
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   static VSAestheticRef measureAesthetic(String field, VisualFrameWrapper wrapper) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setALLDataRef(measure(field));
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   static VSChartAggregateRef measure(String field) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(field));
      return ref;
   }

   private static List<String> labels(ChartKeyTable table) {
      return table.entries().stream().map(KeyEntry::label).toList();
   }

   // the labels a legend of the frame shows in one top row
   private static List<String> rowLabels(EGraph graph, VisualFrame frame) {
      return Legend.createLegend(frame, graph).getRowItems().stream()
         .map(LegendItem::getLabel).toList();
   }

   private static List<String> names(VisualFrame[] frames) {
      return Arrays.stream(frames).map(f -> f.getFrameType() + ":" + f.getField()).toList();
   }

   // a row per region and year
   private static Object[][] rows(List<String> regions) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Year", "Region", "Tier", "Total", "Profit" });
      int i = 0;

      for(String year : new String[] { "2020", "2021" }) {
         for(String region : regions) {
            rows.add(new Object[] { year, region, TIERS[i % 3], 10.0 + i, 1.0 + i });
            i++;
         }
      }

      return rows.toArray(new Object[0][]);
   }

   private static final String[] TIERS = { "Gold", "Silver", "Bronze" };
   static final Object[][] ROWS = rows(List.of("A", "B", "C"));
   static final Object[][] FOUR = rows(List.of("East", "North", "South", "West"));
}
