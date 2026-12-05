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
package inetsoft.graph.visual;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.BoxDataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.element.SchemaElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.SchemaGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.schema.BoxPainter;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.DefaultComparator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A box plot with a Color field can dodge its boxes in the order of its legend. The groups of a
 * box plot come out of a hash map, so without that the order differs from one category to the
 * next.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SchemaVODodgeOrderTest {
   @Test
   void theFlagOffKeepsTheRowOrder() {
      BoxDataSet data = boxData(new DefaultComparator());
      Map<Object, List<SchemaVO>> regions = regions(data, boxes(render(element(false, "Score"), data)));
      boolean flipped = false;

      assertEquals(REGIONS.length, regions.size(), "premise: a slot per region");

      for(Map.Entry<Object, List<SchemaVO>> region : regions.entrySet()) {
         List<SchemaVO> boxes = region.getValue();

         assertEquals(2, boxes.size(), "premise: a box per year");
         assertTrue(boxes.get(0).getSubRowIndex() < boxes.get(1).getSubRowIndex(),
                    "today the earlier row is on the left in " + region.getKey());
         flipped |= "FY2025".equals(year(data, boxes.get(0)));
      }

      assertTrue(flipped, "premise: some region hashes out of legend order " + order(data, regions));
   }

   @Test
   void theFlagOnPutsEveryRegionInLegendOrder() {
      BoxDataSet data = boxData(new DefaultComparator());
      SchemaElement elem = element(true, "Score");
      Map<Object, List<SchemaVO>> regions = regions(data, boxes(render(elem, data)));

      assertEquals(List.of(YEARS), legend(elem.getColorFrame()), "premise: the legend runs up");
      assertInLegendOrder(data, regions, List.of(YEARS));
   }

   @Test
   void aDescendingYearReversesTheOrder() {
      DefaultComparator desc = new DefaultComparator();
      desc.setNegate(true);
      BoxDataSet data = boxData(desc);
      SchemaElement elem = element(true, "Score");
      Map<Object, List<SchemaVO>> regions = regions(data, boxes(render(elem, data)));
      List<Object> down = List.of("FY2025", "FY2024");

      assertEquals(down, legend(elem.getColorFrame()), "premise: the legend runs down");
      assertInLegendOrder(data, regions, down);
   }

   @Test
   void anUnsortedYearFollowsItsLegend() {
      BoxDataSet data = boxData(null);
      SchemaElement elem = element(true, "Score");
      Map<Object, List<SchemaVO>> regions = regions(data, boxes(render(elem, data)));

      // with no sort the legend lists the years as the rows first show them
      assertInLegendOrder(data, regions, legend(elem.getColorFrame()));
   }

   @Test
   void aNumericYearOnARampRunsUp() {
      DefaultDataSet base = new DefaultDataSet(rows(true, false));
      base.setComparator("Year", new DefaultComparator());
      BoxDataSet data = new BoxDataSet(base, new String[] { "Region", "Year" },
                                       new String[] { "Score" });
      SchemaElement elem = element(true, "Score");
      elem.setColorFrame(new GradientColorFrame("Year"));
      Map<Object, List<SchemaVO>> regions = regions(data, boxes(render(elem, data)));

      assertInLegendOrder(data, regions, List.<Object>of(2024, 2025));
   }

   @Test
   void eachBoxKeepsTheColourAndRowOfItsYear() {
      BoxDataSet data = boxData(new DefaultComparator());
      SchemaElement elem = element(true, "Score");
      VGraph vgraph = render(elem, data);
      Scale y = ((RectCoord) vgraph.getCoordinate()).getYScale();
      List<SchemaVO> boxes = boxes(vgraph);
      ColorFrame colors = elem.getColorFrame();

      assertEquals(10, boxes.size(), "premise: a box per region and year");

      for(SchemaVO vo : boxes) {
         SchemaGeometry geom = (SchemaGeometry) vo.getGeometry();
         int row = vo.getSubRowIndex();
         double[] expected = Arrays.stream(quartiles("Score"))
            .mapToDouble(col -> y.map(data.getData(col, row))).toArray();

         assertEquals(row, vo.getRowIndex(), "the root row is the box row");
         assertEquals(colors.getColor(data.getData("Year", row)), geom.getColor(0),
                      "the colour of row " + row);
         assertArrayEquals(expected, geom.getVarTuple(), 1e-9, "the quartiles of row " + row);
      }
   }

   @Test
   void brushedBoxesRunInLegendOrderOverTheirOwnBase() {
      String all = ElementVO.ALL_PREFIX + "Score";
      DefaultDataSet base = new DefaultDataSet(rows(false, true));
      base.setComparator("Year", new DefaultComparator());
      BoxDataSet data = new BoxDataSet(base, new String[] { "Region", "Year" },
                                       new String[] { "Score", all });
      CategoricalColorFrame years = new CategoricalColorFrame("Year");
      CompositeColorFrame dimmed = new CompositeColorFrame();
      dimmed.addFrame(new StaticColorFrame(Color.LIGHT_GRAY));
      dimmed.addFrame(years);
      SchemaElement under = element(true, all);
      SchemaElement over = element(true, "Score");
      under.setColorFrame(dimmed);
      over.setColorFrame(years);
      over.setHint("overlay", under);
      under.setHint("overlaid", over);
      String[] cols = new String[10];
      System.arraycopy(quartiles(all), 0, cols, 0, 5);
      System.arraycopy(quartiles("Score"), 0, cols, 5, 5);
      List<SchemaVO> boxes = boxes(render(graph(coord(new LinearScale(cols)), under, over), data));
      List<SchemaVO> unders = boxes.stream().filter(vo -> element(vo) == under).toList();
      List<SchemaVO> overs = boxes.stream().filter(vo -> element(vo) == over).toList();

      assertEquals(10, unders.size(), "premise: a base box per region and year");
      assertEquals(10, overs.size(), "premise: a brushed box per region and year");
      assertInLegendOrder(data, regions(data, unders), List.of(YEARS));
      assertInLegendOrder(data, regions(data, overs), List.of(YEARS));

      for(SchemaVO vo : overs) {
         SchemaVO own = unders.stream().filter(u -> u.getSubRowIndex() == vo.getSubRowIndex())
            .findFirst().orElseThrow();
         double x = centerX(vo);

         for(SchemaVO other : unders) {
            if(other != own && region(data, other).equals(region(data, vo))) {
               assertTrue(Math.abs(centerX(own) - x) < Math.abs(centerX(other) - x),
                          "brushed row " + vo.getSubRowIndex() + " sits over its own base box");
            }
         }
      }
   }

   @Test
   void noColorFieldChangesNothing() {
      DefaultDataSet base = new DefaultDataSet(rows(false, false));
      BoxDataSet data = new BoxDataSet(base, new String[] { "Region" }, new String[] { "Score" });
      List<Rectangle2D> off = bounds(boxes(render(plain(false), data)));
      SchemaElement on = plain(true);
      List<Rectangle2D> onBounds = bounds(boxes(render(on, data)));

      assertNull(on.sortData(data, null), "nothing to sort by");
      assertEquals(REGIONS.length, off.size(), "premise: a box per region");
      assertEquals(off, onBounds);
   }

   @Test
   void theOutliersStayAtTheCategoryCentre() {
      BoxDataSet data = boxData(new DefaultComparator());
      Map<Boolean, List<Point>> outliers = new HashMap<>();

      for(boolean flag : new boolean[] { false, true }) {
         SchemaElement elem = element(flag, "Score");
         PointElement outlier = new PointElement("Region", "Score");
         outlier.setCollisionModifier(GraphElement.MOVE_NONE);
         outlier.setSizeFrame(new StaticSizeFrame(1));
         outlier.setColorFrame(new CategoricalColorFrame("Year"));
         VGraph vgraph = render(graph(coord(new LinearScale(scoreAndQuartiles())), elem, outlier),
                                data);
         Map<Object, Rectangle2D> clusters = new HashMap<>();
         List<Point> points = new ArrayList<>();

         for(SchemaVO vo : boxes(vgraph)) {
            clusters.merge(region(data, vo), union(vo), Rectangle2D::createUnion);
         }

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof PointVO vo) {
               Rectangle2D b = vo.getBounds();
               Rectangle2D cluster = clusters.get(data.getData("Region", vo.getSubRowIndex()));

               assertEquals(cluster.getCenterX(), b.getCenterX(), 1,
                            "outlier row " + vo.getSubRowIndex() + " " + flag);
               points.add(new Point((int) Math.round(b.getCenterX() * 10),
                                    (int) Math.round(b.getCenterY() * 10)));
            }
         }

         assertFalse(points.isEmpty(), "premise: the data has outliers");
         outliers.put(flag, points);
      }

      assertEquals(outliers.get(false), outliers.get(true), "the outliers do not move");
   }

   @Test
   void theFlagIsOffByDefaultAndPartOfTheContent() {
      assertFalse(new SchemaElement(new BoxPainter()).isSeriesInLegendOrder(), "default off");
      SchemaElement on = new SchemaElement(new BoxPainter());
      on.setSeriesInLegendOrder(true);
      assertFalse(on.equalsContent(new SchemaElement(new BoxPainter())));
   }

   private static void assertInLegendOrder(BoxDataSet data, Map<Object, List<SchemaVO>> regions,
                                           List<Object> legend)
   {
      assertEquals(REGIONS.length, regions.size(), "premise: a slot per region");

      for(Map.Entry<Object, List<SchemaVO>> region : regions.entrySet()) {
         List<Object> years = region.getValue().stream().map(vo -> year(data, vo)).toList();
         assertEquals(legend, years, "left to right in " + region.getKey());
      }
   }

   // a box plot by region, a box per year
   private static BoxDataSet boxData(Comparator yearOrder) {
      DefaultDataSet base = new DefaultDataSet(rows(false, false));

      if(yearOrder != null) {
         base.setComparator("Year", yearOrder);
      }

      return new BoxDataSet(base, new String[] { "Region", "Year" }, new String[] { "Score" });
   }

   // scores per region and year, with a few outliers
   private static Object[][] rows(boolean numericYear, boolean brushed) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(brushed ? new Object[] { "Region", "Year", "Score", ElementVO.ALL_PREFIX + "Score" }
                  : new Object[] { "Region", "Year", "Score" });

      for(int r = 0; r < REGIONS.length; r++) {
         for(int y = 0; y < YEARS.length; y++) {
            Object year = numericYear ? (Object) (2024 + y) : YEARS[y];
            List<Double> scores = new ArrayList<>();

            for(int i = 0; i < 7; i++) {
               scores.add(50.0 + 5 * r + 3 * y + 4 * i);
            }

            if(r == 0 && y == 1) {
               scores.add(200.0);
            }
            else if(r == 3 && y == 0) {
               scores.add(-60.0);
            }

            for(int i = 0; i < scores.size(); i++) {
               double score = scores.get(i);
               rows.add(brushed ? new Object[] { REGIONS[r], year, i % 2 == 0 ? score : null, score }
                           : new Object[] { REGIONS[r], year, score });
            }
         }
      }

      return rows.toArray(new Object[0][]);
   }

   private static SchemaElement element(boolean flag, String measure) {
      SchemaElement elem = plain(flag, measure);
      elem.setColorFrame(new CategoricalColorFrame("Year"));
      return elem;
   }

   private static SchemaElement plain(boolean flag) {
      return plain(flag, "Score");
   }

   private static SchemaElement plain(boolean flag, String measure) {
      SchemaElement elem = new SchemaElement(new BoxPainter());
      elem.addDim("Region");
      elem.addSchema(quartiles(measure));
      elem.setSeriesInLegendOrder(flag);
      return elem;
   }

   private static String[] quartiles(String measure) {
      return new String[] {
         BoxDataSet.MAX_PREFIX + measure, BoxDataSet.Q75_PREFIX + measure,
         BoxDataSet.MEDIUM_PREFIX + measure, BoxDataSet.Q25_PREFIX + measure,
         BoxDataSet.MIN_PREFIX + measure };
   }

   private static String[] scoreAndQuartiles() {
      String[] cols = Arrays.copyOf(quartiles("Score"), 6);
      cols[5] = "Score";
      return cols;
   }

   private static RectCoord coord(LinearScale y) {
      return new RectCoord(new CategoricalScale("Region"), y);
   }

   private static EGraph graph(RectCoord coord, GraphElement... elems) {
      EGraph graph = new EGraph();

      for(GraphElement elem : elems) {
         graph.addElement(elem);
      }

      graph.setCoordinate(coord);
      return graph;
   }

   private static VGraph render(SchemaElement elem, BoxDataSet data) {
      return render(graph(coord(new LinearScale(quartiles("Score"))), elem), data);
   }

   private static VGraph render(EGraph graph, BoxDataSet data) {
      return Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, 400, 240);
   }

   private static List<SchemaVO> boxes(VGraph vgraph) {
      List<SchemaVO> boxes = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof SchemaVO vo) {
            boxes.add(vo);
         }
      }

      return boxes;
   }

   // the boxes of each region, left to right
   private static Map<Object, List<SchemaVO>> regions(BoxDataSet data, List<SchemaVO> boxes) {
      Map<Object, List<SchemaVO>> regions = new LinkedHashMap<>();

      for(SchemaVO vo : boxes) {
         regions.computeIfAbsent(region(data, vo), k -> new ArrayList<>()).add(vo);
      }

      regions.values().forEach(list -> list.sort(Comparator.comparingDouble(SchemaVODodgeOrderTest::centerX)));
      return regions;
   }

   private static String order(BoxDataSet data, Map<Object, List<SchemaVO>> regions) {
      StringBuilder sb = new StringBuilder();
      regions.forEach((k, v) -> sb.append(k).append(v.stream().map(vo -> year(data, vo)).toList()));
      return sb.toString();
   }

   private static List<Object> legend(VisualFrame frame) {
      return Arrays.asList(frame.getScale().getValues());
   }

   private static Object region(BoxDataSet data, ElementVO vo) {
      return data.getData("Region", vo.getSubRowIndex());
   }

   private static Object year(BoxDataSet data, ElementVO vo) {
      return data.getData("Year", vo.getSubRowIndex());
   }

   private static Rectangle2D union(SchemaVO vo) {
      Rectangle2D box = null;

      for(Shape shape : vo.getShapes()) {
         box = box == null ? shape.getBounds2D() : box.createUnion(shape.getBounds2D());
      }

      return box;
   }

   private static double centerX(SchemaVO vo) {
      return union(vo).getCenterX();
   }

   private static List<Rectangle2D> bounds(List<SchemaVO> boxes) {
      return boxes.stream().map(SchemaVODodgeOrderTest::union).toList();
   }

   private static GraphElement element(SchemaVO vo) {
      return ((ElementGeometry) vo.getGeometry()).getElement();
   }

   private static final String[] REGIONS = { "North", "South", "East", "West", "Central" };
   private static final Object[] YEARS = { "FY2024", "FY2025" };
}
