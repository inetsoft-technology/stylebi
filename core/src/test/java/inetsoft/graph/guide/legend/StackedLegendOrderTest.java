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
import inetsoft.graph.aesthetic.StackedMeasuresColorFrame;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.coord.MekkoCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.MekkoElement;
import inetsoft.graph.geometry.MekkoGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.visual.MekkoVO;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class StackedLegendOrderTest {
   @Test
   void aModernTopLegendOnAVerticalStackListsTheTopSegmentFirst() {
      assertEquals("C", leftmost(items(GraphConstants.TOP, false, true, true, 400, 3)));
   }

   @Test
   void aModernTopLegendOnAHorizontalStackReadsLikeTheSegments() {
      assertEquals("A", leftmost(items(GraphConstants.TOP, true, true, true, 400, 3)));
   }

   @Test
   void aSideLegendIsUnchanged() {
      for(boolean transposed : new boolean[] { false, true }) {
         for(boolean modern : new boolean[] { false, true }) {
            assertEquals("C", topmost(items(GraphConstants.RIGHT, transposed, modern, true, 400, 3)));
         }
      }
   }

   @Test
   void aClassicTopLegendIsUnchanged() {
      assertEquals("A", leftmost(items(GraphConstants.TOP, false, false, true, 400, 3)));
   }

   @Test
   void aClusteredLegendIsUnchanged() {
      assertEquals("A", leftmost(items(GraphConstants.TOP, false, true, false, 400, 3)));
   }

   @Test
   void aLegendOfTheBarFieldIsUnchanged() {
      assertEquals("A", leftmost(items(GraphConstants.TOP, false, true, true, 400, 3, "X")));
   }

   @Test
   void aWrappedReversedRowKeepsItsColumns() {
      List<LegendItem> items = items(GraphConstants.TOP, false, true, true, 130, 5);
      Map<Double, List<LegendItem>> rows = new TreeMap<>();

      for(LegendItem item : items) {
         rows.computeIfAbsent(item.getBounds().getY(), k -> new ArrayList<>()).add(item);
      }

      assertTrue(rows.size() > 1, "legend should wrap");
      List<List<LegendItem>> list = new ArrayList<>(rows.values());
      Collections.reverse(list);
      assertEquals(3, list.get(0).size());
      assertEquals(2, list.get(1).size());
      double[] cols = list.get(0).stream().mapToDouble(i -> i.getBounds().getX()).sorted()
         .toArray();
      assertEquals("E", leftmost(list.get(0)));
      assertEquals("B", leftmost(list.get(1)));

      for(List<LegendItem> row : list) {
         Set<Double> xs = new HashSet<>();

         for(LegendItem item : row) {
            assertTrue(xs.add(item.getBounds().getX()), "items share a column");
            assertTrue(Arrays.binarySearch(cols, item.getBounds().getX()) >= 0,
                       "item is off the column grid");
         }
      }
   }

   @Test
   void aModernTopLegendOfAClusteredStackKeepsNaturalOrderInOneColumn() {
      assertEquals("A", topmost(items(GraphConstants.TOP, false, true, true, 40, 3, "X")));
   }

   @Test
   void aClassicOneColumnTopLegendIsUnchanged() {
      assertEquals("C", topmost(items(GraphConstants.TOP, false, false, true, 40, 3, "X")));
   }

   @Test
   void aMarkedFunnelStageLegendIsNotReversed() {
      assertEquals("A", topmost(funnelItems(true, "X")));
   }

   @Test
   void aClassicFunnelLegendStillReverses() {
      assertEquals("C", topmost(funnelItems(false, "X")));
   }

   @Test
   void aMarkedFunnelColouredByAnotherFieldStillReverses() {
      assertEquals("C", topmost(funnelItems(true, "Color")));
   }

   @Test
   void aMarkedMekkoListsTheTopSegmentFirst() {
      Mekko mekko = mekko(GraphConstants.RIGHT, true, "Product", 400);
      assertEquals(TOP_FIRST, readingOrder(legendItems(mekko.vg())));
      Collection<List<String>> stacks = stacks(mekko).values();
      assertEquals(4, stacks.size());

      for(List<String> stack : stacks) {
         assertEquals(BOTTOM_FIRST, stack, "slot 1 stays at the bottom");
      }
   }

   @Test
   void aMarkedMekkoRowReadsFromTheTopSegment() {
      for(int layout : new int[] { GraphConstants.TOP, GraphConstants.BOTTOM }) {
         assertEquals(TOP_FIRST, readingOrder(legendItems(mekko(layout, true, "Product", 400).vg())),
                      "layout " + layout);
      }
   }

   @Test
   void aWrappedMekkoRowStartsFromTheTopSegment() {
      List<LegendItem> items = legendItems(mekko(GraphConstants.BOTTOM, true, "Product", 130).vg());
      assertTrue(items.stream().map(i -> i.getBounds().getY()).distinct().count() > 1,
                 "legend should wrap");
      assertEquals(TOP_FIRST, readingOrder(items));
   }

   @Test
   void aMarkedMekkoColouredByAnotherFieldIsUnchanged() {
      for(int layout : new int[] { GraphConstants.RIGHT, GraphConstants.BOTTOM }) {
         assertEquals(List.of("East", "North", "South", "West"),
                      readingOrder(legendItems(mekko(layout, true, "Region", 400).vg())),
                      "layout " + layout);
      }
   }

   @Test
   void aClassicMekkoIsUnchanged() {
      for(int layout : new int[] { GraphConstants.RIGHT, GraphConstants.BOTTOM }) {
         assertEquals(BOTTOM_FIRST,
                      readingOrder(legendItems(mekko(layout, false, "Product", 400).vg())),
                      "layout " + layout);
      }
   }

   @Test
   void stackedMeasuresSubFrameLegendsDrawOnTop() {
      List<List<Object>> classic = measureLegends(false);
      List<List<Object>> modern = measureLegends(true);
      assertEquals(2, classic.size());
      assertEquals(classic, modern);
   }

   private static List<List<Object>> measureLegends(boolean inMarkOrder) {
      Object[][] rows = {
         { "X", "Region", "Type", "V1", "V2" },
         { "P", "A", "s", 10, 5 },
         { "P", "B", "t", 20, 6 },
         { "Q", "C", "s", 30, 7 },
      };
      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("X", "V1");
      elem.addVar("V2");
      elem.setCollisionModifier(GraphElement.MOVE_STACK);
      StackedMeasuresColorFrame stacked = new StackedMeasuresColorFrame(new StaticColorFrame());
      stacked.setFrame("V1", new CategoricalColorFrame("Region"));
      stacked.setFrame("V2", new CategoricalColorFrame("Type"));
      elem.setColorFrame(stacked);
      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("X"), new LinearScale("V1", "V2")));
      graph.setLegendLayout(GraphConstants.TOP);
      graph.setLegendInMarkOrder(inMarkOrder);
      VGraph vg = Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, 600, 300);
      LegendGroup group = vg.getLegendGroup();
      List<List<Object>> result = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);
         List<LegendItem> items = new ArrayList<>();

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem) {
               items.add((LegendItem) legend.getVisual(j));
            }
         }

         items.sort(Comparator.comparingDouble((LegendItem k) -> k.getBounds().getX()));
         List<Object> values = new ArrayList<>();
         items.forEach(k -> values.add(k.getValue()));
         result.add(values);
      }

      return result;
   }

   private static String leftmost(List<LegendItem> items) {
      return String.valueOf(items.stream()
         .min(Comparator.comparingDouble(i -> i.getBounds().getX())).get().getValue());
   }

   private static String topmost(List<LegendItem> items) {
      return String.valueOf(items.stream()
         .max(Comparator.comparingDouble(i -> i.getBounds().getY())).get().getValue());
   }

   private static List<LegendItem> items(int layout, boolean transposed, boolean inMarkOrder,
                                         boolean stacked, int width, int count)
   {
      return items(layout, transposed, inMarkOrder, stacked, width, count, "Color");
   }

   // a side legend on a funnel element, which stacks its stages from the middle
   private static List<LegendItem> funnelItems(boolean inMarkOrder, String colorField) {
      return items(GraphConstants.RIGHT, true, inMarkOrder, true, 400, 3, colorField, true);
   }

   private static List<LegendItem> items(int layout, boolean transposed, boolean inMarkOrder,
                                         boolean stacked, int width, int count,
                                         String colorField)
   {
      return items(layout, transposed, inMarkOrder, stacked, width, count, colorField, false);
   }

   private static List<LegendItem> items(int layout, boolean transposed, boolean inMarkOrder,
                                         boolean stacked, int width, int count,
                                         String colorField, boolean funnel)
   {
      Object[][] rows = new Object[count + 1][];
      rows[0] = new Object[] { "X", "Color", "V" };
      boolean byBar = "X".equals(colorField);

      for(int i = 0; i < count; i++) {
         String name = String.valueOf((char) ('A' + i));
         rows[i + 1] = new Object[] { byBar ? name : "P", name, 10 * (i + 1) };
      }

      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("X", "V");

      if(funnel) {
         elem.setCollisionModifier(GraphElement.MOVE_MIDDLE | GraphElement.MOVE_CENTER |
                                   GraphElement.MOVE_STACK);
      }
      else if(stacked) {
         elem.setCollisionModifier(GraphElement.MOVE_STACK);
      }

      elem.setColorFrame(new CategoricalColorFrame(colorField));
      graph.addElement(elem);
      RectCoord coord = new RectCoord(new CategoricalScale("X"), new LinearScale("V"));

      if(transposed) {
         coord.transpose();
      }

      graph.setCoordinate(coord);
      graph.setLegendLayout(layout);
      graph.setLegendInMarkOrder(inMarkOrder);
      VGraph vg = Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, width, 240);
      List<LegendItem> result = new ArrayList<>();
      LegendGroup group = vg.getLegendGroup();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem) {
               result.add((LegendItem) legend.getVisual(j));
            }
         }
      }

      return result;
   }

   private static final List<String> BOTTOM_FIRST =
      List.of("Clothing", "Electronics", "Furniture", "Grocery");
   private static final List<String> TOP_FIRST =
      List.of("Grocery", "Furniture", "Electronics", "Clothing");

   private record Mekko(VGraph vg, CategoricalColorFrame color) {
   }

   // a marimekko of Sales by Region, stacked by Product
   private static Mekko mekko(int layout, boolean inMarkOrder, String colorField, int width) {
      Object[][] rows = {
         { "Region", "Product", "Sales" },
         { "East", "Clothing", 41 }, { "East", "Electronics", 124 },
         { "East", "Furniture", 161 }, { "East", "Grocery", 85 },
         { "North", "Clothing", 21 }, { "North", "Electronics", 95 },
         { "North", "Furniture", 147 }, { "North", "Grocery", 189 },
         { "South", "Clothing", 187 }, { "South", "Electronics", 41 },
         { "South", "Furniture", 137 }, { "South", "Grocery", 91 },
         { "West", "Clothing", 151 }, { "West", "Electronics", 100 },
         { "West", "Furniture", 78 }, { "West", "Grocery", 93 },
      };
      EGraph graph = new EGraph();
      MekkoElement elem = new MekkoElement("Region", "Product", "Sales");
      CategoricalColorFrame color = new CategoricalColorFrame(colorField);
      elem.setColorFrame(color);
      graph.addElement(elem);
      graph.setCoordinate(new MekkoCoord("Region", "Sales"));
      graph.setLegendLayout(layout);
      graph.setLegendInMarkOrder(inMarkOrder);
      VGraph vg = Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, width, 240);
      return new Mekko(vg, color);
   }

   private static List<LegendItem> legendItems(VGraph vg) {
      List<LegendItem> result = new ArrayList<>();
      LegendGroup group = vg.getLegendGroup();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem item) {
               result.add(item);
            }
         }
      }

      return result;
   }

   // top row first, each row left to right
   private static List<String> readingOrder(List<LegendItem> items) {
      return items.stream()
         .sorted(Comparator.comparingDouble((LegendItem i) -> -i.getBounds().getY())
                    .thenComparingDouble(i -> i.getBounds().getX()))
         .map(i -> String.valueOf(i.getValue()))
         .toList();
   }

   // each column's segments from the bottom up, named by their colour
   private static Map<Long, List<String>> stacks(Mekko mekko) {
      Map<Long, List<MekkoVO>> cols = new TreeMap<>();
      VGraph vg = mekko.vg();

      for(int i = 0; i < vg.getVisualCount(); i++) {
         if(vg.getVisual(i) instanceof MekkoVO vo) {
            cols.computeIfAbsent(Math.round(vo.getBounds().getX()), k -> new ArrayList<>()).add(vo);
         }
      }

      Map<Long, List<String>> stacks = new TreeMap<>();

      for(Map.Entry<Long, List<MekkoVO>> col : cols.entrySet()) {
         List<String> names = new ArrayList<>();
         col.getValue().sort(Comparator.comparingDouble(vo -> vo.getBounds().getY()));

         for(MekkoVO vo : col.getValue()) {
            Color fill = ((MekkoGeometry) vo.getGeometry()).getColor(0);
            names.add(BOTTOM_FIRST.stream()
                         .filter(p -> fill.equals(mekko.color().getColor(p)))
                         .findFirst().orElse(null));
         }

         stacks.put(col.getKey(), names);
      }

      return stacks;
   }
}
