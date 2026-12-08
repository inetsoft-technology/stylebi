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

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.CategoricalFrame;
import inetsoft.graph.aesthetic.CompositeVisualFrame;
import inetsoft.graph.aesthetic.LinearSizeFrame;
import inetsoft.graph.aesthetic.SizeFrame;
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.data.SumDataSet;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.guide.form.GraphForm;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.schema.CandlePainter;
import inetsoft.graph.schema.StockPainter;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.PointVO;
import inetsoft.graph.visual.SchemaVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.DefaultTextFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.SizeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The drawing rules GraphGenerator hands the graph package for a chart under the modern mark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernMarkRulesTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedBarChartFloorsItsCorners() {
      List<IntervalElement> bars = intervals(measureChart(GraphTypes.CHART_BAR),
                                             VizMark.MODERN_LIGHT);

      assertEquals(1, bars.size(), "premise: one bar element");
      assertTrue(bars.get(0).isCornerFloor());
   }

   @Test
   void aClassicBarChartDoesNot() {
      List<IntervalElement> bars = intervals(measureChart(GraphTypes.CHART_BAR), null);

      assertEquals(1, bars.size(), "premise: one bar element");
      assertFalse(bars.get(0).isCornerFloor());
   }

   @Test
   void everyBarFamilyTypeIsFloored() {
      assertAllFloored(GraphTypes.CHART_PARETO, 1);
      assertAllFloored(GraphTypes.CHART_WATERFALL, 2);
      assertAllFloored(GraphTypes.CHART_INTERVAL, 1);

      List<IntervalElement> gantt = intervals(ganttChart(), VizMark.MODERN_LIGHT);
      assertEquals(1, gantt.size(), "premise: one gantt bar element");
      assertTrue(gantt.get(0).isCornerFloor(), "gantt");
   }

   @Test
   void theClampIsOnForAMarkedBarChart() {
      List<IntervalElement> bars = intervals(measureChart(GraphTypes.CHART_BAR),
                                             VizMark.MODERN_LIGHT);
      assertEquals(1, bars.size(), "premise: one bar element");
      assertTrue(bars.get(0).isWidthClamp());

      List<IntervalElement> classic = intervals(measureChart(GraphTypes.CHART_BAR), null);
      assertFalse(classic.get(0).isWidthClamp(), "classic");
   }

   @Test
   void theClampIsOffWithASizeBinding() {
      Chart chart = sizedChart(GraphTypes.CHART_BAR);
      List<IntervalElement> bars = intervals(chart, VizMark.MODERN_LIGHT);

      assertEquals(1, bars.size(), "premise: one bar element");
      assertNotNull(bars.get(0).getSizeFrame().getField(), "premise: the size is bound");
      assertFalse(bars.get(0).isWidthClamp());
   }

   @Test
   void theClampIsOffWhenTheAuthorChangedTheSize() {
      Chart chart = measureChart(GraphTypes.CHART_BAR);
      // a measure bar draws its measure's size frame
      SizeFrameWrapper size =
         ((ChartAggregateRef) chart.info().getYField(0)).getSizeFrameWrapper();
      ((StaticSizeFrameWrapper) size).setSize(25, CompositeValue.Type.USER);
      size.setChanged(true);
      List<IntervalElement> bars = intervals(chart, VizMark.MODERN_LIGHT);

      assertEquals(1, bars.size(), "premise: one bar element");
      assertEquals(25, bars.get(0).getSizeFrame().getSize(null), "premise: the author's size");
      assertFalse(bars.get(0).isWidthClamp());
   }

   @Test
   void anIntervalWithSizeBoundIsClamped() {
      List<IntervalElement> bars = intervals(sizedChart(GraphTypes.CHART_INTERVAL),
                                             VizMark.MODERN_LIGHT);

      assertEquals(1, bars.size(), "premise: one interval element");
      assertNotNull(bars.get(0).getSizeFrame().getField(), "premise: the size is bound");
      assertTrue(bars.get(0).isWidthClamp());
   }

   @Test
   void aModernGanttBarIsSize15() {
      assertEquals(15, ganttBarSize(ganttChart(), VizMark.MODERN_LIGHT), "modern");
      assertEquals(20, ganttBarSize(ganttChart(), null), "classic");
   }

   @Test
   void anAuthorsGanttSizeIsKept() {
      assertEquals(25, ganttBarSize(authorSizedGantt(), VizMark.MODERN_LIGHT));
   }

   @Test
   void anAuthorSizedGanttBarIsNotClamped() {
      BarVO plain = ganttBar(ganttChart());
      assertTrue(plain.getSizeFactor() * (1 + 29.0 * 15 / 30) / 30 > 32,
                 "premise: the default bar is wider than the cap " + plain.getSizeFactor());
      assertEquals(32, thickness(plain), 0.5, "the default modern bar is clamped");

      BarVO authored = ganttBar(authorSizedGantt());
      assertEquals((1 + 29.0 * 25 / 30) / 30 * authored.getSizeFactor(), thickness(authored), 0.5,
                   "the author's size draws unclamped");
   }

   @Test
   void anAuthorsSizeUnclampsTheWaterfallTotal() {
      List<IntervalElement> plain = intervals(measureChart(GraphTypes.CHART_WATERFALL),
                                              VizMark.MODERN_LIGHT);
      List<IntervalElement> bars = intervals(authorSized(measureChart(GraphTypes.CHART_WATERFALL)),
                                             VizMark.MODERN_LIGHT);

      assertEquals(2, bars.size(), "premise: the bars and the Total");
      assertTrue(bars.stream().anyMatch(b -> vars(b).contains(SumDataSet.SUM_HEADER_PREFIX)),
                 "premise: the Total's var has the sum prefix");
      plain.forEach(bar -> assertTrue(bar.isWidthClamp(), "premise: " + vars(bar)));
      bars.forEach(bar -> assertFalse(bar.isWidthClamp(), vars(bar)));
   }

   @Test
   void anAuthorsSizeUnclampsTheBrushedAllData() {
      Chart chart = measureChart(GraphTypes.CHART_BAR);
      Object[][] brushed = { chart.rows()[0], chart.rows()[1] };
      List<IntervalElement> plain = intervals(measureChart(GraphTypes.CHART_BAR),
                                              VizMark.MODERN_LIGHT, brushed);
      List<IntervalElement> bars = intervals(authorSized(chart), VizMark.MODERN_LIGHT, brushed);

      assertEquals(2, bars.size(), "premise: the all-data and the brushed bars");
      assertTrue(bars.stream().anyMatch(b -> b.getVar(0).startsWith(ElementVO.ALL_PREFIX)),
                 "premise: the all-data var has the brushing prefix");
      plain.forEach(bar -> assertTrue(bar.isWidthClamp(), "premise: " + vars(bar)));
      bars.forEach(bar -> assertFalse(bar.isWidthClamp(), vars(bar)));
   }

   @Test
   void anAuthorsSizeUnclampsTheBrushedWaterfallTotal() {
      Chart chart = measureChart(GraphTypes.CHART_WATERFALL);
      Object[][] brushed = { chart.rows()[0], chart.rows()[1] };
      List<IntervalElement> plain = intervals(measureChart(GraphTypes.CHART_WATERFALL),
                                              VizMark.MODERN_LIGHT, brushed);
      List<IntervalElement> bars = intervals(authorSized(chart), VizMark.MODERN_LIGHT, brushed);
      String allTotal = SumDataSet.SUM_HEADER_PREFIX + ElementVO.ALL_PREFIX;

      assertTrue(bars.stream().anyMatch(b -> b.getVar(0).startsWith(allTotal)),
                 "premise: the all-data Total's var has both prefixes " +
                 bars.stream().map(ModernMarkRulesTest::vars).toList());
      plain.forEach(bar -> assertTrue(bar.isWidthClamp(), "premise: " + vars(bar)));
      bars.forEach(bar -> assertFalse(bar.isWidthClamp(), vars(bar)));
   }

   @Test
   void aMarkedWaterfallSetsTheStepFloor() {
      List<IntervalElement> bars = intervals(measureChart(GraphTypes.CHART_WATERFALL),
                                             VizMark.MODERN_LIGHT);
      List<IntervalElement> classic = intervals(measureChart(GraphTypes.CHART_WATERFALL), null);
      List<IntervalElement> plain = intervals(measureChart(GraphTypes.CHART_BAR),
                                              VizMark.MODERN_LIGHT);

      assertEquals(2, bars.size(), "premise: the bars and the Total");
      assertEquals(2, classic.size(), "premise: the classic bars and the Total");
      bars.forEach(bar -> assertEquals(2, bar.getMinStepPx(), vars(bar)));
      classic.forEach(bar -> assertEquals(0, bar.getMinStepPx(), "classic " + vars(bar)));
      assertEquals(0, plain.get(0).getMinStepPx(), "a marked bar chart");
   }

   @Test
   void aMarkedMekkoSetsTheThinLine() {
      List<MekkoElement> marked = mekkos(measureChart(GraphTypes.CHART_MEKKO),
                                         VizMark.MODERN_LIGHT);
      List<MekkoElement> classic = mekkos(measureChart(GraphTypes.CHART_MEKKO), null);

      assertEquals(1, marked.size(), "premise: one marked mekko element");
      assertEquals(1, classic.size(), "premise: one classic mekko element");
      assertTrue(marked.get(0).isThinSegmentLine(), "marked");
      assertFalse(classic.get(0).isThinSegmentLine(), "classic");
   }

   @Test
   void aMarkedMekkoSeparatorFallsBackToTheCardOnBothBrushingLayers() {
      Map<VizMark, Color> cards = Map.of(VizMark.MODERN_LIGHT, new Color(0xECEBE9),
                                         VizMark.MODERN_DARK, new Color(0x313034));

      for(Map.Entry<VizMark, Color> card : cards.entrySet()) {
         List<MekkoElement> elems = brushedMekkos(card.getKey());
         String msg = card.getKey().toString();

         assertEquals(2, elems.size(), "premise: the all-data and the brushed element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlaid") != null),
                    "premise: the all-data element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlay") != null),
                    "premise: the brushed element, " + msg);

         for(MekkoElement elem : elems) {
            assertEquals(card.getValue(), elem.getSeparatorFallback(), msg);
            assertNull(elem.getBorderColor(), "no border colour is written, " + msg);
         }
      }
   }

   @Test
   void aMarkedMekkoWithoutBrushingHasTheSeparatorFallback() {
      List<MekkoElement> light = mekkos(measureChart(GraphTypes.CHART_MEKKO), VizMark.MODERN_LIGHT);
      List<MekkoElement> dark = mekkos(measureChart(GraphTypes.CHART_MEKKO), VizMark.MODERN_DARK);

      assertEquals(1, light.size(), "premise: one light mekko element");
      assertEquals(1, dark.size(), "premise: one dark mekko element");
      assertEquals(new Color(0xECEBE9), light.get(0).getSeparatorFallback(), "light");
      assertEquals(new Color(0x313034), dark.get(0).getSeparatorFallback(), "dark");
      assertNull(light.get(0).getBorderColor(), "light border colour");
      assertNull(dark.get(0).getBorderColor(), "dark border colour");
   }

   @Test
   void aClassicMekkoHasNoSeparatorFallback() {
      List<MekkoElement> elems = brushedMekkos(null);

      assertEquals(2, elems.size(), "premise: both brushing layers");
      elems.forEach(e -> assertNull(e.getSeparatorFallback()));
   }

   @Test
   void aReportMekkoHasNoSeparatorFallback() {
      Chart chart = measureChart(GraphTypes.CHART_MEKKO);
      EGraph graph = GraphGenerator.getGenerator(
         chart.info(), new ChartDescriptor(), null, null, new DefaultDataSet(chart.rows()),
         new VariableTable(), XSourceInfo.NONE, null).createEGraph();
      List<MekkoElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof MekkoElement elem) {
            elems.add(elem);
         }
      }

      assertEquals(1, elems.size(), "premise: one mekko element");
      assertNull(elems.get(0).getSeparatorFallback());
   }

   // the chart's rows are the all-data, the first two the brushed data
   private static List<MekkoElement> brushedMekkos(VizMark mark) {
      Chart chart = measureChart(GraphTypes.CHART_MEKKO);
      Object[][] brushed = { chart.rows()[0], chart.rows()[1] };
      EGraph graph = generator(chart, mark, brushed).createEGraph();
      List<MekkoElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof MekkoElement elem) {
            elems.add(elem);
         }
      }

      return elems;
   }

   @Test
   void markedElementsUseContrastInk() {
      List<IntervalElement> marked = intervals(measureChart(GraphTypes.CHART_BAR),
                                               VizMark.MODERN_LIGHT);
      List<IntervalElement> classic = intervals(measureChart(GraphTypes.CHART_BAR), null);

      assertEquals(1, marked.size(), "premise: one marked bar element");
      assertEquals(1, classic.size(), "premise: one classic bar element");
      assertTrue(marked.get(0).isContrastInk(), "marked");
      assertFalse(classic.get(0).isContrastInk(), "classic");
   }

   @Test
   void aMarkedBoxPlotTakesTheBarCorner() {
      SchemaElement box = boxElement(measureChart(GraphTypes.CHART_BOXPLOT), VizMark.MODERN_LIGHT);

      assertEquals(0.08, box.getBoxCornerRadius(), 1e-9);
      assertTrue(box.isBoxWidthRule());
      assertTrue(box.isBoxHeightFloor());
   }

   @Test
   void aClassicBoxPlotDoesNot() {
      SchemaElement box = boxElement(measureChart(GraphTypes.CHART_BOXPLOT), null);

      assertEquals(-1, box.getBoxCornerRadius(), 1e-9);
      assertFalse(box.isBoxWidthRule());
      assertFalse(box.isBoxHeightFloor());
   }

   @Test
   void aMarkedBoxPlotPutsItsBoxesInLegendOrder() {
      for(VizMark mark : VizMark.values()) {
         assertTrue(boxElement(measureChart(GraphTypes.CHART_BOXPLOT), mark).isSeriesInLegendOrder(),
                    "marked " + mark);
      }

      assertFalse(boxElement(measureChart(GraphTypes.CHART_BOXPLOT), null).isSeriesInLegendOrder(),
                  "classic");
   }

   @Test
   void aMarkedBoxPlotDrawsEachRegionInLegendOrder() {
      Map<VizMark, Boolean> inOrder = new HashMap<>();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK, null }) {
         GraphGenerator gen = generator(yearBoxChart(), mark, null);
         EGraph graph = gen.createEGraph();
         DataSet data = gen.getData();
         List<SchemaVO> boxes = boxes(Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, 400, 240));
         VisualFrame colors = categorical(
            ((ElementGeometry) boxes.get(0).getGeometry()).getElement().getColorFrame());
         List<Object> legend = Arrays.asList(colors.getScale().getValues());
         Map<Object, List<SchemaVO>> regions = new LinkedHashMap<>();
         boolean all = true;

         for(SchemaVO vo : boxes) {
            regions.computeIfAbsent(data.getData("Region", vo.getSubRowIndex()),
                                    k -> new ArrayList<>()).add(vo);
         }

         assertEquals(5, regions.size(), "premise: a slot per region " + mark);

         for(List<SchemaVO> region : regions.values()) {
            List<Object> years = region.stream()
               .sorted(Comparator.comparingDouble(vo -> boxBounds(vo).getCenterX()))
               .map(vo -> data.getData(colors.getField(), vo.getSubRowIndex())).toList();

            assertEquals(2, years.size(), "premise: a box per year " + mark);
            all &= years.equals(legend);
         }

         inOrder.put(mark, all);
      }

      assertTrue(inOrder.get(VizMark.MODERN_LIGHT), "marked light");
      assertTrue(inOrder.get(VizMark.MODERN_DARK), "marked dark");
      assertFalse(inOrder.get(null),
                  "premise: the rows hash out of legend order, which classic still draws");
   }

   @Test
   void anAuthorsSizeTurnsTheBoxWidthRuleOff() {
      Chart chart = authorSized(measureChart(GraphTypes.CHART_BOXPLOT));
      SchemaElement box = boxElement(chart, VizMark.MODERN_LIGHT);
      String measure = ((ChartAggregateRef) chart.info().getYField(0)).getFullName();

      assertFalse(Arrays.asList(box.getVars()).contains(measure),
                  "premise: the box vars carry the quartile prefixes " +
                  Arrays.toString(box.getVars()));
      assertEquals(0.08, box.getBoxCornerRadius(), 1e-9, "the corner still applies");
      assertTrue(box.isBoxHeightFloor(), "the height floor still applies");
      assertFalse(box.isBoxWidthRule());
   }

   @Test
   void aSizeBoundBoxPlotKeepsItsSizes() {
      SchemaElement box = boxElement(sizedChart(GraphTypes.CHART_BOXPLOT), VizMark.MODERN_LIGHT);

      assertNotNull(box.getSizeFrame().getField(), "premise: the size is bound");
      assertTrue(box.isBoxHeightFloor(), "the height floor still applies");
      assertFalse(box.isBoxWidthRule());
   }

   @Test
   void aFlatBoxIsTwoPixelsTallAtTodaysWidthWithAnAuthorsSize() {
      assertFlatBoxFloored(authorSized(measureChart(GraphTypes.CHART_BOXPLOT)),
                           authorSized(measureChart(GraphTypes.CHART_BOXPLOT)));
   }

   @Test
   void aFlatBoxIsTwoPixelsTallAtTodaysWidthWithASizeBinding() {
      assertFlatBoxFloored(sizedChart(GraphTypes.CHART_BOXPLOT),
                           sizedChart(GraphTypes.CHART_BOXPLOT));
   }

   @Test
   void aMarkedBoxPlotDrawsA28pxBox() {
      List<SchemaVO> modern = boxes(boxChart(true), VizMark.MODERN_LIGHT);
      List<SchemaVO> classic = boxes(boxChart(true), null);

      assertEquals(3, modern.size(), "premise: one box per state");
      assertEquals(3, classic.size(), "premise: one classic box per state");
      assertTrue(boxBounds(classic.get(0)).getWidth() > 28,
                 "premise: today's box is wider " + boxBounds(classic.get(0)));

      for(SchemaVO vo : modern) {
         Rectangle2D box = boxBounds(vo);
         Rectangle2D whisker = vo.getShapes()[0].getBounds2D();

         assertEquals(28, box.getWidth(), 0.5, "width");
         assertEquals(whisker.getCenterX(), box.getCenterX(), 0.5, "on its whisker");
         assertEquals(box.getWidth() + 2, vo.getBounds().getWidth(), 0.5, "bounds follow it");
      }
   }

   @Test
   void aBoxPlotWithoutADimensionStaysCentred() {
      VGraph vgraph = plot(boxChart(false), VizMark.MODERN_LIGHT);
      List<SchemaVO> modern = boxes(vgraph);

      assertEquals(1, modern.size(), "premise: one box");
      Rectangle2D box = boxBounds(modern.get(0));
      Rectangle2D plot = vgraph.getPlotBounds();

      assertEquals(28, box.getWidth(), 0.5, "width");
      assertEquals(plot.getCenterX(), box.getCenterX(), 1, "centred in the plot " + plot);
   }

   @Test
   void aColorDimensionKeepsBoxesSideBySide() {
      VGraph vgraph = plot(colorBoxChart(), VizMark.MODERN_LIGHT);
      List<Rectangle2D> boxes = boxes(vgraph).stream().map(ModernMarkRulesTest::boxBounds)
         .sorted(Comparator.comparingDouble(Rectangle2D::getX)).toList();
      Rectangle2D plot = vgraph.getPlotBounds();

      assertEquals(6, boxes.size(), "premise: two boxes per state");

      for(int i = 0; i < 3; i++) {
         Rectangle2D a = boxes.get(i * 2);
         Rectangle2D b = boxes.get(i * 2 + 1);
         double slotCenter = plot.getX() + (i + 0.5) * plot.getWidth() / 3;

         assertEquals(28, a.getWidth(), 0.5, "left width");
         assertEquals(28, b.getWidth(), 0.5, "right width");
         assertTrue(b.getX() >= a.getMaxX(), "no overlap: " + a + " " + b);
         assertTrue(b.getX() - a.getMaxX() <= 1.5, "gap " + (b.getX() - a.getMaxX()));
         assertEquals(slotCenter, (a.getX() + b.getMaxX()) / 2, 1, "pair centred on the slot");
      }
   }

   @Test
   void aCrowdedSlotGrowsItsBoxesButKeepsTheSlotsApart() {
      VGraph vgraph = plot(crowdedColorBoxChart(50), VizMark.MODERN_LIGHT, 1000, 240);
      List<Rectangle2D> boxes = sortedBoxes(vgraph);
      double naturalPx = naturalBoxPx(vgraph);

      assertEquals(100, boxes.size(), "premise: two boxes per state");
      assertTrue(naturalPx < 6, "premise: the floor applies " + naturalPx);

      for(int i = 0; i < boxes.size(); i += 2) {
         Rectangle2D a = boxes.get(i);
         Rectangle2D b = boxes.get(i + 1);
         double inSlot = b.getX() - a.getMaxX();

         assertTrue(a.getWidth() > naturalPx + 0.1, "box " + i + " is " + a.getWidth());
         assertTrue(b.getWidth() > naturalPx + 0.1, "box " + (i + 1) + " is " + b.getWidth());
         assertTrue(inSlot >= -1e-6, "slot " + i / 2 + " overlaps itself, gap " + inSlot);

         if(i + 2 < boxes.size()) {
            double toNext = boxes.get(i + 2).getX() - b.getMaxX();

            assertTrue(toNext >= -1e-6, "slot " + i / 2 + " overlaps the next, gap " + toNext);
            assertTrue(toNext >= inSlot - 1e-6,
                       "slot " + i / 2 + " is " + toNext + " from the next, " + inSlot +
                       " between its boxes");
         }
      }
   }

   @Test
   void aVeryCrowdedSlotKeepsItsNaturalBoxes() {
      VGraph vgraph = plot(crowdedColorBoxChart(100), VizMark.MODERN_LIGHT, 1000, 240);
      List<Rectangle2D> boxes = sortedBoxes(vgraph);
      double naturalPx = naturalBoxPx(vgraph);

      assertEquals(200, boxes.size(), "premise: two boxes per state");
      assertTrue(naturalPx < 6, "premise: under the 6px floor " + naturalPx);

      for(int i = 0; i < boxes.size(); i++) {
         Rectangle2D box = boxes.get(i);

         assertEquals(naturalPx, box.getWidth(), 1e-6, "box " + i + " width");

         if(i > 0) {
            double gap = box.getX() - boxes.get(i - 1).getMaxX();
            assertTrue(gap >= -1e-6, "box " + i + " overlaps the one before, gap " + gap);
         }
      }
   }

   @Test
   void aHorizontalBoxPlotIsClampedAlongItsWidth() {
      VGraph vgraph = plot(horizontalBoxChart(), VizMark.MODERN_LIGHT, 400, 600);
      List<SchemaVO> modern = boxes(vgraph);

      assertEquals(3, modern.size(), "premise: one box per state");
      assertTrue(0.3 * vgraph.getPlotBounds().getHeight() / 3 > 28, "premise: a tall slot");
      assertFalse(GTool.isHorizontal(modern.get(0).getScreenTransform()),
                  "premise: a rotated screen transform");

      for(SchemaVO vo : modern) {
         Rectangle2D box = boxBounds(vo);
         Rectangle2D whisker = vo.getShapes()[0].getBounds2D();

         assertEquals(28, box.getHeight(), 0.5, "width down the screen");
         assertEquals(whisker.getCenterY(), box.getCenterY(), 0.5, "on its whisker");
      }
   }

   @Test
   void aMarkedCandleSetsTheWidthFloor() {
      SchemaElement candle = schemaElement(candleChart(new CandleVSChartInfo(), false),
                                           VizMark.MODERN_LIGHT);

      assertInstanceOf(CandlePainter.class, candle.getPainter(), "premise: a candle");
      assertTrue(candle.isWidthFloor());
   }

   @Test
   void anAuthorSizedCandleDoesNot() {
      Chart chart = candleChart(new CandleVSChartInfo(), false);
      setAuthorSize(chart.info().getSizeFrameWrapper());
      SchemaElement candle = schemaElement(chart, VizMark.MODERN_LIGHT);

      assertTrue(chart.info().isSizeChanged(candle.getVars()), "premise: the author's size");
      assertFalse(candle.isWidthFloor());
   }

   @Test
   void aSizeBoundCandleDoesNot() {
      SchemaElement candle = schemaElement(candleChart(new CandleVSChartInfo(), true),
                                           VizMark.MODERN_LIGHT);

      assertNotNull(candle.getSizeFrame().getField(), "premise: the size is bound");
      assertFalse(candle.isWidthFloor());
   }

   @Test
   void aMarkedStockAlwaysSetsIt() {
      Chart authorSized = candleChart(new StockVSChartInfo(), false);
      setAuthorSize(authorSized.info().getSizeFrameWrapper());
      SchemaElement stock = schemaElement(candleChart(new StockVSChartInfo(), false),
                                          VizMark.MODERN_LIGHT);
      SchemaElement sized = schemaElement(authorSized, VizMark.MODERN_LIGHT);

      assertInstanceOf(StockPainter.class, stock.getPainter(), "premise: a stock");
      assertTrue(authorSized.info().isSizeChanged(sized.getVars()), "premise: the author's size");
      assertTrue(stock.isWidthFloor(), "stock");
      assertTrue(sized.isWidthFloor(), "author-sized stock");
   }

   @Test
   void aClassicCandleDoesNot() {
      assertFalse(schemaElement(candleChart(new CandleVSChartInfo(), false), null).isWidthFloor(),
                  "candle");
      assertFalse(schemaElement(candleChart(new StockVSChartInfo(), false), null).isWidthFloor(),
                  "stock");
   }

   @Test
   void aMarkedCandleMaskFallsBackToTheCardOnBothBrushingLayers() {
      Map<VizMark, Color> cards = Map.of(VizMark.MODERN_LIGHT, new Color(0xECEBE9),
                                         VizMark.MODERN_DARK, new Color(0x313034));

      for(Map.Entry<VizMark, Color> card : cards.entrySet()) {
         List<SchemaElement> elems =
            schemaElements(candleChart(new CandleVSChartInfo(), false), card.getKey(), true);
         String msg = String.valueOf(card.getKey());

         assertEquals(2, elems.size(), "premise: the all-data and the brushed element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getVar(0).startsWith(ElementVO.ALL_PREFIX)),
                    "premise: the all-data element, " + msg);

         for(SchemaElement elem : elems) {
            assertInstanceOf(CandlePainter.class, elem.getPainter(), "premise: a candle, " + msg);
            assertEquals(card.getValue(), elem.getMaskFallback(), msg + " " + elem.getVar(0));
         }
      }
   }

   @Test
   void aMarkedCandleWithoutBrushingHasTheMaskFallback() {
      assertEquals(new Color(0xECEBE9), schemaElement(candleChart(new CandleVSChartInfo(), false),
                                                      VizMark.MODERN_LIGHT).getMaskFallback(),
                   "light");
      assertEquals(new Color(0x313034), schemaElement(candleChart(new CandleVSChartInfo(), false),
                                                      VizMark.MODERN_DARK).getMaskFallback(),
                   "dark");
   }

   @Test
   void aClassicCandleHasNoMaskFallback() {
      List<SchemaElement> elems =
         schemaElements(candleChart(new CandleVSChartInfo(), false), null, true);

      assertEquals(2, elems.size(), "premise: both brushing layers");
      elems.forEach(e -> assertNull(e.getMaskFallback(), e.getVar(0)));
   }

   @Test
   void aMarkedStockOrBoxPlotHasNoMaskFallback() {
      for(VizMark mark : VizMark.values()) {
         List<SchemaElement> stocks =
            schemaElements(candleChart(new StockVSChartInfo(), false), mark, true);

         assertEquals(2, stocks.size(), "premise: both brushing layers of a stock, " + mark);

         for(SchemaElement stock : stocks) {
            assertInstanceOf(StockPainter.class, stock.getPainter(), "premise: a stock, " + mark);
            assertNull(stock.getMaskFallback(), "stock " + mark);
         }

         assertNull(boxElement(measureChart(GraphTypes.CHART_BOXPLOT), mark).getMaskFallback(),
                    "box plot " + mark);
      }
   }

   // with brushing, the first data row is the brushed data
   private static List<SchemaElement> schemaElements(Chart chart, VizMark mark, boolean brushed) {
      Object[][] rows = brushed ? new Object[][] { chart.rows()[0], chart.rows()[1] } : null;
      EGraph graph = generator(chart, mark, rows).createEGraph();
      List<SchemaElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof SchemaElement elem) {
            elems.add(elem);
         }
      }

      return elems;
   }

   @Test
   void aModernIntervalIsHalfItsSlot() {
      SizeFrame modern = intervals(sizedChart(GraphTypes.CHART_INTERVAL), VizMark.MODERN_LIGHT)
         .get(0).getSizeFrame();
      SizeFrame classic = intervals(sizedChart(GraphTypes.CHART_INTERVAL), null)
         .get(0).getSizeFrame();

      assertEquals(modern.getLargest(), modern.getSmallest(), "modern");
      assertEquals(classic.getLargest() - 1, classic.getSmallest(), "classic");
   }

   @Test
   void anAuthorsSizeOnABoundIntervalKeepsTodaysFormula() {
      Chart chart = sizedChart(GraphTypes.CHART_INTERVAL);
      setAuthorSize(((ChartAggregateRef) chart.info().getYField(0)).getSizeFrameWrapper());
      List<IntervalElement> bars = intervals(chart, VizMark.MODERN_LIGHT);

      assertEquals(1, bars.size(), "premise: one interval element");
      SizeFrame size = bars.get(0).getSizeFrame();
      assertNotNull(size.getField(), "premise: the size is bound");
      assertEquals(size.getLargest() - 1, size.getSmallest());
      assertFalse(bars.get(0).isWidthClamp());
   }

   @Test
   void aModernBubbleIsAtMost20pxAcross() {
      PointElement point = points(sizedChart(GraphTypes.CHART_POINT), VizMark.MODERN_LIGHT).get(0);

      assertEquals(8, ((LinearSizeFrame) point.getSizeFrame()).getLargest());

      double widest = 0;

      for(PointVO vo : pointVOs(plot(sizedChart(GraphTypes.CHART_POINT), VizMark.MODERN_LIGHT))) {
         widest = Math.max(widest, vo.getShapes()[0].getBounds2D().getWidth());
      }

      assertEquals(20, widest, 1);
   }

   @Test
   void aClassicBubbleKeeps15() {
      PointElement point = points(sizedChart(GraphTypes.CHART_POINT), null).get(0);

      assertEquals(15, ((LinearSizeFrame) point.getSizeFrame()).getLargest());
   }

   @Test
   void anAuthorsBubbleSizeIsKept() {
      Chart chart = sizedChart(GraphTypes.CHART_POINT);
      ((SizeFrameWrapper) chart.info().getSizeField().getVisualFrameWrapper()).setLargest(20);
      PointElement point = points(chart, VizMark.MODERN_LIGHT).get(0);

      assertEquals(20, ((LinearSizeFrame) point.getSizeFrame()).getLargest());
   }

   @Test
   void aWordCloudKeepsItsSizes() {
      VSChartDimensionRef state = dim("State");
      VSChartAggregateRef qty = agg("Qty", "Sum");
      VSAestheticRef text = new VSAestheticRef();
      text.setDataRef(state);
      text.setRTDataRef(state);
      text.setVisualFrameWrapper(new DefaultTextFrameWrapper());
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(qty);
      size.setRTDataRef(qty);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_POINT);
      cinfo.setRTChartType(GraphTypes.CHART_POINT);
      cinfo.setTextField(text);
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "State", GraphUtil.getName(qty) }, { "CA", 3.0 }, { "NY", 7.0 }, { "TX", 11.0 } };
      Chart chart = new Chart(cinfo, rows);
      PointElement point = points(chart, VizMark.MODERN_LIGHT).get(0);

      assertTrue(GraphTypeUtil.isWordCloud(cinfo), "premise: a word cloud");
      assertEquals(15, ((LinearSizeFrame) point.getSizeFrame()).getLargest());
   }

   @Test
   void aModernTreeEdgeIsAtMost6() {
      assertEquals(6, edgeLargest(VizMark.MODERN_LIGHT));
      assertEquals(15, edgeLargest(null));
   }

   @Test
   void aModernMilestoneIs3() {
      assertEquals(3, milestoneSize(VizMark.MODERN_LIGHT));
      assertEquals(9, milestoneSize(null));
   }

   @Test
   void aModernRadarLineIs3() {
      assertEquals(3, radarSize(GraphTypes.CHART_RADAR, VizMark.MODERN_LIGHT));
      assertEquals(1, radarSize(GraphTypes.CHART_RADAR, null));
      assertEquals(3, radarSize(GraphTypes.CHART_FILL_RADAR, VizMark.MODERN_LIGHT));
      assertEquals(1, radarSize(GraphTypes.CHART_FILL_RADAR, null));
   }

   @Test
   void aMarkedFilledRadarHasASolidOutline() {
      assertTrue(filledRadarArea(VizMark.MODERN_LIGHT, new ChartDescriptor()).isSolidOutline());
      assertFalse(filledRadarArea(null, new ChartDescriptor()).isSolidOutline());

      // an area chart keeps its translucent outline
      EGraph graph = generator(measureChart(GraphTypes.CHART_AREA), VizMark.MODERN_LIGHT, null)
         .createEGraph();
      AreaElement area = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof AreaElement elem) {
            area = elem;
         }
      }

      assertNotNull(area, "premise: an area element");
      assertFalse(area.isSolidOutline());
   }

   @Test
   void aMarkedFilledRadarDrawsAt30Percent() {
      // what the type seed leaves on a marked filled radar
      ChartDescriptor seeded = new ChartDescriptor();
      seeded.getPlotDescriptor().setAlpha(0.3, CompositeValue.Type.DEFAULT);

      assertEquals(0.3, alphaHint(filledRadarArea(VizMark.MODERN_LIGHT, seeded)), 1e-9);
      assertEquals(0.8, alphaHint(filledRadarArea(null, new ChartDescriptor())), 1e-9);
   }

   private static double alphaHint(GraphElement elem) {
      return ((Number) elem.getHint(GraphElement.HINT_ALPHA)).doubleValue();
   }

   @Test
   void aMarkedRelationChartFitsThePlot() {
      for(int type : RELATION_TYPES) {
         assertTrue(relation(relationChart(type), VizMark.MODERN_LIGHT).isPlotFit(),
                    "chart type " + type);
      }
   }

   @Test
   void aClassicRelationChartDoesNot() {
      for(int type : RELATION_TYPES) {
         assertFalse(relation(relationChart(type), null).isPlotFit(), "chart type " + type);
      }
   }

   @Test
   void aMarkedRelationChartFloorsItsCorners() {
      assertTrue(relation(relationChart(GraphTypes.CHART_TREE), VizMark.MODERN_LIGHT)
                    .isCornerFloor());
      assertFalse(relation(relationChart(GraphTypes.CHART_TREE), null).isCornerFloor());
   }

   @Test
   void anAuthorsPlotResizeKeepsTodaysLayout() {
      for(int type : RELATION_TYPES) {
         Chart wide = relationChart(type);
         wide.info().setWidthResized(true);
         assertFalse(relation(wide, VizMark.MODERN_LIGHT).isPlotFit(), "width, type " + type);

         Chart tall = relationChart(type);
         tall.info().setHeightResized(true);
         assertFalse(relation(tall, VizMark.MODERN_LIGHT).isPlotFit(), "height, type " + type);
      }
   }

   private static final int[] RELATION_TYPES = {
      GraphTypes.CHART_TREE, GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR };

   private static RelationElement relation(Chart chart, VizMark mark) {
      EGraph graph = generator(chart, mark, null).createEGraph();
      RelationElement relation = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof RelationElement elem) {
            relation = elem;
         }
      }

      assertNotNull(relation, "premise: a relation element");
      return relation;
   }

   private static double edgeLargest(VizMark mark) {
      RelationElement edge = relation(relationChart(GraphTypes.CHART_TREE), mark);
      assertInstanceOf(LinearSizeFrame.class, edge.getSizeFrame(), "premise: a bound size");
      return ((LinearSizeFrame) edge.getSizeFrame()).getLargest();
   }

   private static Chart relationChart(int chartType) {
      VSChartDimensionRef source = dim("Parent");
      VSChartDimensionRef target = dim("Child");
      VSChartAggregateRef qty = agg("Qty", "Sum");
      Object[][] rows = {
         { "Parent", "Child", GraphUtil.getName(qty) },
         { "A", "B", 3.0 }, { "A", "C", 7.0 }, { "B", "D", 11.0 } };
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(qty);
      size.setRTDataRef(qty);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      RelationVSChartInfo cinfo = new RelationVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.setSourceField(source);
      cinfo.setTargetField(target);
      cinfo.setRTSourceField(source);
      cinfo.setRTTargetField(target);
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);
      return new Chart(cinfo, rows);
   }

   @Test
   void aMarkedCircularNetworkRingTakesTheGridlineColour() {
      Map<VizMark, Color> gridlines = Map.of(VizMark.MODERN_LIGHT, new Color(0xD6D2C8),
                                             VizMark.MODERN_DARK, new Color(0x4A484F));

      for(Map.Entry<VizMark, Color> gridline : gridlines.entrySet()) {
         VizMark mark = gridline.getKey();
         List<GraphForm> rings = rings(laidOut(GraphTypes.CHART_CIRCULAR, mark, false));

         assertEquals(1, rings.size(), "one ring, " + mark);
         assertEquals(VSChartChromeDefaults.gridlineColor(VizContext.of(mark)),
                      rings.get(0).getColor(), "the gridline colour, " + mark);
         assertEquals(gridline.getValue(), rings.get(0).getColor(), mark.toString());
         assertEquals(GraphConstants.MEDIUM_DASH, rings.get(0).getLine(), "the dash, " + mark);
      }
   }

   @Test
   void anUnmarkedCircularNetworkRingKeepsTheLightGrey() {
      List<GraphForm> rings = rings(laidOut(GraphTypes.CHART_CIRCULAR, null, false));

      assertEquals(1, rings.size(), "one ring");
      assertEquals(Color.LIGHT_GRAY, rings.get(0).getColor());
      assertEquals(GraphConstants.MEDIUM_DASH, rings.get(0).getLine(), "the dash");
   }

   @Test
   void networkAndTreeHaveNoRing() {
      for(int type : new int[] { GraphTypes.CHART_NETWORK, GraphTypes.CHART_TREE }) {
         for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK, null }) {
            assertTrue(rings(laidOut(type, mark, false)).isEmpty(),
                       "chart type " + type + ", " + mark);
         }
      }
   }

   @Test
   void aBrushedCircularNetworkRingTakesTheGridlineColour() {
      Map<VizMark, Color> expected = new LinkedHashMap<>();
      expected.put(VizMark.MODERN_LIGHT, new Color(0xD6D2C8));
      expected.put(VizMark.MODERN_DARK, new Color(0x4A484F));
      expected.put(null, Color.LIGHT_GRAY);

      for(Map.Entry<VizMark, Color> ring : expected.entrySet()) {
         EGraph graph = laidOut(GraphTypes.CHART_CIRCULAR, ring.getKey(), true);
         List<RelationElement> elems = new ArrayList<>();

         for(int i = 0; i < graph.getElementCount(); i++) {
            if(graph.getElement(i) instanceof RelationElement elem) {
               elems.add(elem);
            }
         }

         String msg = String.valueOf(ring.getKey());
         assertEquals(2, elems.size(), "premise: the all-data and the brushed element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlaid") != null),
                    "premise: the all-data element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlay") != null),
                    "premise: the brushed element, " + msg);

         List<GraphForm> rings = rings(graph);
         assertFalse(rings.isEmpty(), "a ring, " + msg);

         for(GraphForm form : rings) {
            assertEquals(ring.getValue(), form.getColor(), msg);
            assertEquals(GraphConstants.MEDIUM_DASH, form.getLine(), "the dash, " + msg);
         }
      }
   }

   // a relation chart's graph after a plot; when brushed, the first row is the brushed data
   private static EGraph laidOut(int chartType, VizMark mark, boolean brushed) {
      Chart chart = relationChart(chartType);
      Object[][] rows = brushed ? new Object[][] { chart.rows()[0], chart.rows()[1] } : null;
      GraphGenerator gen = generator(chart, mark, rows);
      EGraph graph = gen.createEGraph();

      assertNotNull(Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 240),
                    "premise: plotted");
      return graph;
   }

   // the rings a relation element registered in the graph at layout
   private static List<GraphForm> rings(EGraph graph) {
      List<GraphForm> rings = new ArrayList<>();

      for(int i = 0; i < graph.getFormCount(); i++) {
         if(graph.getForm(i).getClass().getEnclosingClass() == RelationElement.class) {
            rings.add(graph.getForm(i));
         }
      }

      return rings;
   }

   @Test
   void aMarkedHierarchySeamFallsBackToTheCardOnBothBrushingLayers() {
      Map<VizMark, Color> cards = Map.of(VizMark.MODERN_LIGHT, new Color(0xECEBE9),
                                         VizMark.MODERN_DARK, new Color(0x313034));

      for(int type : SEAM_TYPES) {
         for(Map.Entry<VizMark, Color> card : cards.entrySet()) {
            List<TreemapElement> elems = treemaps(hierarchyChart(type), card.getKey(), true);
            String msg = "chart type " + type + ", " + card.getKey();

            assertEquals(2, elems.size(), "premise: the all-data and the brushed element, " + msg);
            assertTrue(elems.stream().anyMatch(e -> e.getHint("overlaid") != null),
                       "premise: the all-data element, " + msg);
            assertTrue(elems.stream().anyMatch(e -> e.getHint("overlay") != null),
                       "premise: the brushed element, " + msg);

            for(TreemapElement elem : elems) {
               assertEquals(card.getValue(), elem.getSeamFallback(), msg);
               assertNull(elem.getBorderColor(), "no border colour is written, " + msg);
            }
         }
      }
   }

   @Test
   void aMarkedHierarchyWithoutBrushingHasTheSeamFallback() {
      for(int type : SEAM_TYPES) {
         List<TreemapElement> elems = treemaps(hierarchyChart(type), VizMark.MODERN_DARK, false);

         assertEquals(1, elems.size(), "premise: one element, chart type " + type);
         assertEquals(new Color(0x313034), elems.get(0).getSeamFallback(), "chart type " + type);
         assertNull(elems.get(0).getBorderColor(), "chart type " + type);
      }
   }

   @Test
   void aClassicHierarchyHasNoSeamFallback() {
      for(int type : SEAM_TYPES) {
         List<TreemapElement> elems = treemaps(hierarchyChart(type), null, true);

         assertEquals(2, elems.size(), "premise: both brushing layers, chart type " + type);
         elems.forEach(e -> assertNull(e.getSeamFallback(), "chart type " + type));
      }
   }

   @Test
   void aMarkedCirclePackingHasNoSeamFallback() {
      List<TreemapElement> elems = treemaps(hierarchyChart(GraphTypes.CHART_CIRCLE_PACKING),
                                            VizMark.MODERN_LIGHT, true);

      assertFalse(elems.isEmpty(), "premise: circle packing elements");
      elems.forEach(e -> assertEquals(TreemapElement.Type.CIRCLE, e.getMapType(), "premise"));
      elems.forEach(e -> assertNull(e.getSeamFallback()));
   }

   private static final int[] SEAM_TYPES = {
      GraphTypes.CHART_TREEMAP, GraphTypes.CHART_SUNBURST, GraphTypes.CHART_ICICLE };

   // with brushing, the first data row is the brushed data
   private static List<TreemapElement> treemaps(Chart chart, VizMark mark, boolean brushed) {
      Object[][] rows = brushed ? new Object[][] { chart.rows()[0], chart.rows()[1] } : null;
      EGraph graph = generator(chart, mark, rows).createEGraph();
      List<TreemapElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof TreemapElement elem) {
            elems.add(elem);
         }
      }

      return elems;
   }

   // Division then Department in the tree, sized by Sum(Total)
   private static Chart hierarchyChart(int chartType) {
      VSChartAggregateRef total = agg("Total", "Sum");
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(total);
      size.setRTDataRef(total);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addGroupField(dim("Division"));
      cinfo.addGroupField(dim("Department"));
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "Division", "Department", GraphUtil.getName(total) },
         { "East", "Sales", 100.0 },
         { "East", "Support", 200.0 },
         { "West", "Sales", 300.0 },
         { "West", "Support", 150.0 },
      };

      return new Chart(cinfo, rows);
   }

   @Test
   void aMarkedCirclePackingOutlineFallsBackToTheAxisLineOnBothBrushingLayers() {
      Map<VizMark, Color> lines = Map.of(VizMark.MODERN_LIGHT, new Color(0x85827A),
                                         VizMark.MODERN_DARK, new Color(0x7E7B86));

      for(Map.Entry<VizMark, Color> line : lines.entrySet()) {
         ChartDescriptor desc = new ChartDescriptor();
         String msg = String.valueOf(line.getKey());

         assertEquals(new Color(0xEEEEEE), desc.getPlotDescriptor().getBorderColor(),
                      "premise: Border Color untouched");

         List<TreemapElement> elems = circlePackings(line.getKey(), true, desc);

         assertEquals(2, elems.size(), "premise: the all-data and the brushed element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlaid") != null),
                    "premise: the all-data element, " + msg);
         assertTrue(elems.stream().anyMatch(e -> e.getHint("overlay") != null),
                    "premise: the brushed element, " + msg);

         for(TreemapElement elem : elems) {
            assertEquals(line.getValue(), elem.getOutlineFallback(), msg);
            assertNull(elem.getBorderColor(), "no border colour is written, " + msg);
         }
      }
   }

   @Test
   void anAuthorBorderColorIsStillSetOnAMarkedCirclePacking() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         ChartDescriptor desc = new ChartDescriptor();
         desc.getPlotDescriptor().setBorderColor(new Color(0xFF0000));
         List<TreemapElement> elems = circlePackings(mark, true, desc);

         assertEquals(2, elems.size(), "premise: both brushing layers, " + mark);
         elems.forEach(e -> assertEquals(new Color(0xFF0000), e.getBorderColor(), "" + mark));
      }
   }

   @Test
   void aClassicCirclePackingHasNoOutlineFallback() {
      List<TreemapElement> elems = circlePackings(null, true, new ChartDescriptor());

      assertEquals(2, elems.size(), "premise: both brushing layers");
      elems.forEach(e -> assertNull(e.getOutlineFallback()));
   }

   @Test
   void otherMarkedHierarchiesHaveNoOutlineFallback() {
      for(int type : SEAM_TYPES) {
         List<TreemapElement> elems = treemaps(hierarchyChart(type), VizMark.MODERN_DARK, true);

         assertEquals(2, elems.size(), "premise: both brushing layers, chart type " + type);
         elems.forEach(e -> assertNull(e.getOutlineFallback(), "chart type " + type));
      }
   }

   // the circle packing of hierarchyChart; with brushing, the first data row is the brushed data
   private static List<TreemapElement> circlePackings(VizMark mark, boolean brushed,
                                                      ChartDescriptor desc)
   {
      Chart chart = hierarchyChart(GraphTypes.CHART_CIRCLE_PACKING);
      Object[][] rows = brushed ? new Object[][] { chart.rows()[0], chart.rows()[1] } : null;
      EGraph graph = generator(chart, mark, rows, desc).createEGraph();
      List<TreemapElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof TreemapElement elem) {
            assertEquals(TreemapElement.Type.CIRCLE, elem.getMapType(), "premise: circle packing");
            elems.add(elem);
         }
      }

      return elems;
   }

   private static double milestoneSize(VizMark mark) {
      Chart chart = ganttChart();
      VSChartAggregateRef milestone = agg("Due", "Max");
      GanttVSChartInfo gantt = (GanttVSChartInfo) chart.info();
      gantt.setMilestoneField(milestone);
      gantt.setRTMilestoneField(milestone);
      Object[][] rows = {
         { "Task", chart.rows()[0][1], chart.rows()[0][2], GraphUtil.getName(milestone) },
         { "Plan", new Date(1_700_000_000_000L), new Date(1_700_600_000_000L),
           new Date(1_700_300_000_000L) },
         { "Build", new Date(1_700_600_000_000L), new Date(1_701_800_000_000L),
           new Date(1_701_000_000_000L) },
      };
      EGraph graph = generator(new Chart(gantt, rows), mark, null).createEGraph();
      PointElement point = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement elem) {
            point = elem;
         }
      }

      assertNotNull(point, "premise: a milestone point element");
      assertInstanceOf(StaticSizeFrame.class, point.getSizeFrame(), "premise: a static size");
      return point.getSizeFrame().getSize(null);
   }

   private static double radarSize(int chartType, VizMark mark) {
      GraphElement found = radarElement(chartType, mark, new ChartDescriptor());
      assertInstanceOf(StaticSizeFrame.class, found.getSizeFrame(), "premise: a static size");
      return found.getSizeFrame().getSize(null);
   }

   private static AreaElement filledRadarArea(VizMark mark, ChartDescriptor desc) {
      return (AreaElement) radarElement(GraphTypes.CHART_FILL_RADAR, mark, desc);
   }

   // a radar's line, or a filled radar's area
   private static GraphElement radarElement(int chartType, VizMark mark, ChartDescriptor desc) {
      RadarVSChartInfo radar = new RadarVSChartInfo();
      VSChartAggregateRef a = agg("A", "Sum");
      VSChartAggregateRef b = agg("B", "Sum");
      VSChartAggregateRef c = agg("C", "Sum");
      radar.addYField(a);
      radar.addYField(b);
      radar.addYField(c);
      radar.setChartType(chartType);
      radar.setRTChartType(chartType);
      radar.updateChartType(false);
      Object[][] rows = {
         { GraphUtil.getName(a), GraphUtil.getName(b), GraphUtil.getName(c) },
         { 1.0, 2.0, 3.0 },
         { 3.0, 2.0, 1.0 },
      };
      EGraph graph = generator(new Chart(radar, rows), mark, null, desc).createEGraph();
      GraphElement found = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         if(chartType == GraphTypes.CHART_RADAR ? elem instanceof LineElement :
            elem instanceof AreaElement)
         {
            found = elem;
         }
      }

      assertNotNull(found, "premise: the radar's line or area element");
      return found;
   }

   private static List<PointElement> points(Chart chart, VizMark mark) {
      EGraph graph = generator(chart, mark, null).createEGraph();
      List<PointElement> points = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point) {
            points.add(point);
         }
      }

      assertEquals(1, points.size(), "premise: one point element");
      return points;
   }

   private static List<PointVO> pointVOs(VGraph vgraph) {
      List<PointVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof PointVO vo) {
            vos.add(vo);
         }
      }

      return vos;
   }

   // the author's 25 on the bar's measure, as the binding pane writes it
   private static Chart authorSized(Chart chart) {
      ChartAggregateRef measure = (ChartAggregateRef) chart.info().getYField(0);
      setAuthorSize(measure.getSizeFrameWrapper());
      return chart;
   }

   // the binding pane edits a Gantt bar's size on its start measure
   private static Chart authorSizedGantt() {
      Chart chart = ganttChart();
      ChartRef start = ((GanttVSChartInfo) chart.info()).getStartField();
      setAuthorSize(((ChartAggregateRef) start).getSizeFrameWrapper());
      return chart;
   }

   private static void setAuthorSize(SizeFrameWrapper size) {
      ((StaticSizeFrameWrapper) size).setSize(25, CompositeValue.Type.USER);
      size.setChanged(true);
   }

   private static String vars(IntervalElement elem) {
      return Arrays.toString(elem.getVars());
   }

   // the drawn bar of a modern Gantt chart
   private static BarVO ganttBar(Chart chart) {
      GraphGenerator gen = generator(chart, VizMark.MODERN_LIGHT, null);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 240);

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof BarVO bar) {
            return bar;
         }
      }

      return fail("premise: a Gantt bar is drawn");
   }

   private static double thickness(BarVO bar) {
      Rectangle2D box = bar.getShapes()[0].getBounds2D();
      return GTool.isHorizontal(bar.getScreenTransform()) ? box.getWidth() : box.getHeight();
   }

   private static double ganttBarSize(Chart chart, VizMark mark) {
      List<IntervalElement> gantt = intervals(chart, mark);
      assertEquals(1, gantt.size(), "premise: one gantt bar element");
      SizeFrame size = gantt.get(0).getSizeFrame();
      assertInstanceOf(StaticSizeFrame.class, size, "premise: a static gantt bar size");
      return size.getSize(null);
   }

   private static void assertAllFloored(int chartType, int count) {
      List<IntervalElement> bars = intervals(measureChart(chartType), VizMark.MODERN_LIGHT);
      assertEquals(count, bars.size(), "premise: bar elements of " + chartType);

      for(IntervalElement bar : bars) {
         assertTrue(bar.isCornerFloor(), "chart type " + chartType);
      }
   }

   private record Chart(VSChartInfo info, Object[][] rows) {
   }

   private static Chart measureChart(int chartType) {
      VSChartDimensionRef state = dim("State");
      VSChartAggregateRef total = agg("Total", "Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addXField(state);
      cinfo.addYField(total);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "State", GraphUtil.getName(total) },
         { "CA", 200.0 },
         { "NY", -50.0 },
         { "TX", 1200.0 },
      };

      return new Chart(cinfo, rows);
   }

   // a chart with a measure on Size
   private static Chart sizedChart(int chartType) {
      VSChartDimensionRef state = dim("State");
      VSChartAggregateRef total = agg("Total", "Sum");
      VSChartAggregateRef qty = agg("Qty", "Sum");
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(qty);
      size.setRTDataRef(qty);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addXField(state);
      cinfo.addYField(total);
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "State", GraphUtil.getName(total), GraphUtil.getName(qty) },
         { "CA", 200.0, 3.0 },
         { "NY", 50.0, 7.0 },
         { "TX", 1200.0, 11.0 },
      };

      return new Chart(cinfo, rows);
   }

   private static Chart ganttChart() {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      Object[][] rows = {
         { "Task", GraphUtil.getName(start), GraphUtil.getName(end) },
         { "Plan", new Date(1_700_000_000_000L), new Date(1_700_600_000_000L) },
         { "Build", new Date(1_700_600_000_000L), new Date(1_701_800_000_000L) },
      };

      return new Chart(gantt, rows);
   }

   private static List<IntervalElement> intervals(Chart chart, VizMark mark) {
      return intervals(chart, mark, null);
   }

   // with brushed rows, the chart's rows are the all-data
   private static List<IntervalElement> intervals(Chart chart, VizMark mark, Object[][] brushed) {
      EGraph graph = generator(chart, mark, brushed).createEGraph();
      List<IntervalElement> bars = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof IntervalElement bar) {
            bars.add(bar);
         }
      }

      return bars;
   }

   private static List<MekkoElement> mekkos(Chart chart, VizMark mark) {
      EGraph graph = generator(chart, mark, null).createEGraph();
      List<MekkoElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof MekkoElement elem) {
            elems.add(elem);
         }
      }

      return elems;
   }

   // one value per state draws flat boxes; marked ones are 2px tall at the classic width
   private static void assertFlatBoxFloored(Chart markedChart, Chart classicChart) {
      VGraph marked = plot(markedChart, VizMark.MODERN_LIGHT);
      VGraph classic = plot(classicChart, null);
      List<SchemaVO> modern = boxes(marked);
      List<SchemaVO> today = boxes(classic);

      assertEquals(3, modern.size(), "premise: one marked box per state");
      assertEquals(3, today.size(), "premise: one classic box per state");

      for(int i = 0; i < 3; i++) {
         Rectangle2D box = boxBounds(modern.get(i));
         Rectangle2D old = boxBounds(today.get(i));
         double slot = marked.getPlotBounds().getWidth() / 3;
         double oldSlot = classic.getPlotBounds().getWidth() / 3;

         assertEquals(0, old.getHeight(), 1e-6, "premise: a classic flat box stays flat");
         assertEquals(2, box.getHeight(), 1e-6, "height");
         assertEquals(old.getWidth() / oldSlot, box.getWidth() / slot, 0.01,
                      "today's share of the slot");
      }
   }

   // a candle or stock by day, with or without a measure on Size
   private static Chart candleChart(CandleVSChartInfo cinfo, boolean sized) {
      VSChartAggregateRef high = agg("High", "Sum");
      VSChartAggregateRef close = agg("Close", "Sum");
      VSChartAggregateRef open = agg("Open", "Sum");
      VSChartAggregateRef low = agg("Low", "Sum");
      VSChartAggregateRef qty = agg("Qty", "Sum");
      cinfo.addXField(dim("Day"));
      cinfo.setHighField(high);
      cinfo.setRTHighField(high);
      cinfo.setCloseField(close);
      cinfo.setRTCloseField(close);
      cinfo.setOpenField(open);
      cinfo.setRTOpenField(open);
      cinfo.setLowField(low);
      cinfo.setRTLowField(low);

      if(sized) {
         VSAestheticRef size = new VSAestheticRef();
         size.setDataRef(qty);
         size.setRTDataRef(qty);
         size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
         cinfo.setSizeField(size);
      }

      int type = cinfo instanceof StockVSChartInfo ? GraphTypes.CHART_STOCK :
         GraphTypes.CHART_CANDLE;
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "Day", GraphUtil.getName(high), GraphUtil.getName(close), GraphUtil.getName(open),
           GraphUtil.getName(low), GraphUtil.getName(qty) },
         { "D1", 12.0, 11.0, 10.0, 9.0, 3.0 },
         { "D2", 12.0, 9.5, 11.0, 9.0, 7.0 },
         { "D3", 14.0, 13.0, 12.0, 11.0, 11.0 },
      };

      return new Chart(cinfo, rows);
   }

   private static SchemaElement schemaElement(Chart chart, VizMark mark) {
      EGraph graph = generator(chart, mark, null).createEGraph();
      List<SchemaElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof SchemaElement elem) {
            elems.add(elem);
         }
      }

      assertEquals(1, elems.size(), "premise: one schema element");
      return elems.get(0);
   }

   private static SchemaElement boxElement(Chart chart, VizMark mark) {
      EGraph graph = generator(chart, mark, null, barCorner(0.08)).createEGraph();
      List<SchemaElement> boxes = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof SchemaElement elem) {
            boxes.add(elem);
         }
      }

      assertEquals(1, boxes.size(), "premise: one box element");
      return boxes.get(0);
   }

   private static ChartDescriptor barCorner(double radius) {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setBarCornerRadius(radius);
      return desc;
   }

   // a box plot of several values per state, or of every value with no dimension
   private static Chart boxChart(boolean byState) {
      VSChartDimensionRef state = dim("State");
      VSChartAggregateRef total = agg("Total", "Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BOXPLOT);
      cinfo.setRTChartType(GraphTypes.CHART_BOXPLOT);

      if(byState) {
         cinfo.addXField(state);
      }

      cinfo.addYField(total);
      cinfo.updateChartType(false);
      String[] states = { "CA", "NY", "TX" };
      Object[][] rows = new Object[states.length * 5 + 1][];
      rows[0] = new Object[] { "State", GraphUtil.getName(total) };

      for(int i = 0; i < states.length; i++) {
         for(int j = 0; j < 5; j++) {
            rows[i * 5 + j + 1] = new Object[] { states[i], 100.0 * (i + 1) + 40.0 * j };
         }
      }

      return new Chart(cinfo, rows);
   }

   private static VGraph plot(Chart chart, VizMark mark) {
      return plot(chart, mark, 400, 240);
   }

   private static VGraph plot(Chart chart, VizMark mark, int width, int height) {
      GraphGenerator gen = generator(chart, mark, null);
      EGraph graph = gen.createEGraph();
      return Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, width, height);
   }

   // a box plot by state with two boxes per state, one per type on Color
   private static Chart colorBoxChart() {
      Chart chart = boxChart(true);
      VSChartDimensionRef type = dim("Type");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(type);
      color.setRTDataRef(type);
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      chart.info().setColorField(color);
      chart.info().updateChartType(false);
      Object[][] rows = new Object[chart.rows().length][];
      rows[0] = new Object[] { "State", "Type", chart.rows()[0][1] };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { chart.rows()[i][0], i % 2 == 0 ? "A" : "B", chart.rows()[i][1] };
      }

      return new Chart(chart.info(), rows);
   }

   // a box plot by region with a box per year on Color, in rows whose groups hash out of order
   private static Chart yearBoxChart() {
      VSChartDimensionRef region = dim("Region");
      VSChartDimensionRef year = dim("Year");
      VSChartAggregateRef score = agg("Score", "Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BOXPLOT);
      cinfo.setRTChartType(GraphTypes.CHART_BOXPLOT);
      cinfo.addXField(region);
      cinfo.addYField(score);
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(year);
      color.setRTDataRef(year);
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.updateChartType(false);
      String[] regions = { "North", "South", "East", "West", "Central" };
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Region", "Year", GraphUtil.getName(score) });

      for(int r = 0; r < regions.length; r++) {
         for(int y = 0; y < 2; y++) {
            for(int i = 0; i < 6; i++) {
               rows.add(new Object[] { regions[r], "FY" + (2024 + y), 50.0 + 5 * r + 3 * y + 4 * i });
            }
         }
      }

      return new Chart(cinfo, rows.toArray(new Object[0][]));
   }

   // the categorical frame inside a composite colour frame
   private static VisualFrame categorical(VisualFrame frame) {
      if(frame instanceof CompositeVisualFrame cframe) {
         for(int i = 0; i < cframe.getFrameCount(); i++) {
            if(cframe.getFrame(i) instanceof CategoricalFrame && cframe.getFrame(i).getField() != null) {
               return cframe.getFrame(i);
            }
         }
      }

      return frame;
   }

   // a box plot of this many states with two boxes per state, one per type on Color
   private static Chart crowdedColorBoxChart(int states) {
      Chart chart = colorBoxChart();
      Object[][] rows = new Object[states * 6 + 1][];
      rows[0] = chart.rows()[0];

      for(int i = 0; i < states; i++) {
         for(int j = 0; j < 6; j++) {
            rows[i * 6 + j + 1] = new Object[] {
               String.format("S%03d", i), j % 2 == 0 ? "A" : "B", 100.0 + 40.0 * j + i };
         }
      }

      return new Chart(chart.info(), rows);
   }

   // a box plot with the states down the Y axis
   private static Chart horizontalBoxChart() {
      Chart chart = boxChart(true);
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BOXPLOT);
      cinfo.setRTChartType(GraphTypes.CHART_BOXPLOT);
      cinfo.addYField(chart.info().getXField(0));
      cinfo.addXField(chart.info().getYField(0));
      cinfo.updateChartType(false);
      return new Chart(cinfo, chart.rows());
   }

   private static List<SchemaVO> boxes(Chart chart, VizMark mark) {
      return boxes(plot(chart, mark));
   }

   private static List<SchemaVO> boxes(VGraph vgraph) {
      List<SchemaVO> boxes = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof SchemaVO vo && vo.isBoxPlot()) {
            boxes.add(vo);
         }
      }

      return boxes;
   }

   private static Rectangle2D boxBounds(SchemaVO vo) {
      return vo.getShapes()[3].getBounds2D();
   }

   // the boxes left to right
   private static List<Rectangle2D> sortedBoxes(VGraph vgraph) {
      return boxes(vgraph).stream().map(ModernMarkRulesTest::boxBounds)
         .sorted(Comparator.comparingDouble(Rectangle2D::getX)).toList();
   }

   // a box's width before any floor, 30% of its slot
   private static double naturalBoxPx(VGraph vgraph) {
      AffineTransform screen = boxes(vgraph).get(0).getScreenTransform();
      double unitPx = screen.deltaTransform(new Point2D.Double(1, 0), null).distance(0, 0);
      return 0.3 * vgraph.getCoordinate().getMaxWidth() * unitPx;
   }

   private static GraphGenerator generator(Chart chart, VizMark mark, Object[][] brushed) {
      return generator(chart, mark, brushed, new ChartDescriptor());
   }

   private static GraphGenerator generator(Chart chart, VizMark mark, Object[][] brushed,
                                           ChartDescriptor desc)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(chart.info());
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      DefaultDataSet all = new DefaultDataSet(chart.rows());

      return brushed == null
         ? GraphGenerator.getGenerator(assemblyInfo, null, all, new VariableTable(), null,
                                       XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(assemblyInfo, all, new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
