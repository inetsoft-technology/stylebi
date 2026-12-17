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
package inetsoft.web.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.VDimensionLabel;
import inetsoft.graph.internal.GTool;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.*;
import inetsoft.report.internal.RectangleRegion;
import inetsoft.report.internal.Region;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.model.ChartModel;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.graph.model.RegionMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The hit regions the client gets for the labels of an axis with a label limit: a hidden label
 * has none, and a shown label's region covers its own drawn text and no other label's.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernAxisLabelHitRegionTest {
   private static final String[] REGIONS_8 = {
      "Central", "Coastal", "East", "Islands", "Mountain", "North", "South", "West" };
   private static final double[] TOTALS_8 = { 628, 525, 366, 349, 839, 523, 425, 742 };
   private static final String[] PRODUCTS_8 = {
      "Apparel", "Beauty", "Electronics", "Footwear", "Furniture", "Grocery", "Outdoor", "Toys" };
   // a pixel counts as text where it is at least this opaque
   private static final int INK_ALPHA = 160;
   // batik is not on the core test classpath, and text painting asks it about the graphics
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedMekkosHiddenNamesTakeNoHitAndShownNamesTheirOwnText() {
      Hits hits = hits(mekko(), VizMark.MODERN_LIGHT, 270, 240, Coordinate.BOTTOM_AXIS);

      assertRotation(hits, 0);
      assertTextHits(hits, true, "8 region mekko");
   }

   @Test
   void aDarkMarkedMekkoTakesTheSameHits() {
      Hits hits = hits(mekko(), VizMark.MODERN_DARK, 270, 240, Coordinate.BOTTOM_AXIS);

      assertTextHits(hits, true, "8 region mekko, dark");
   }

   @Test
   void aMarkedBarsFlatHiddenNamesTakeNoHit() {
      Hits hits = hits(bar(PRODUCTS_8), VizMark.MODERN_LIGHT, 400, 240, Coordinate.BOTTOM_AXIS);

      assertRotation(hits, 0);
      assertTextHits(hits, true, "8 products");
   }

   @Test
   void aMarkedBarsTurnedHiddenNamesTakeNoHit() {
      Hits hits = hits(bar(stores(30)), VizMark.MODERN_LIGHT, 400, 240, Coordinate.BOTTOM_AXIS);

      assertRotation(hits, 45);
      assertTextHits(hits, true, "30 stores at 45");
   }

   @Test
   void aMarkedHorizontalBarsHiddenRowsTakeNoHit() {
      Hits hits = hits(horizontalBar(stores(30)), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.LEFT_AXIS);

      assertRotation(hits, 0);
      assertTextHits(hits, true, "30 stores down the left axis");
   }

   @Test
   void aMarkedBarWithRoomKeepsAHitOnEveryName() {
      Hits hits = hits(bar(stores(3)), VizMark.MODERN_LIGHT, 400, 240, Coordinate.BOTTOM_AXIS);

      assertTextHits(hits, false, "3 stores");
   }

   @Test
   void aMarkedHorizontalBarWithRoomKeepsItsRowSlots() {
      Hits hits = hits(horizontalBar(stores(3)), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.LEFT_AXIS);

      assertRotation(hits, 0);
      assertTextHits(hits, false, "3 stores down the left axis");
      assertSlots(hits, "3 stores down the left axis");
   }

   @Test
   void aClassicBarKeepsItsLabelSlots() {
      // narrow enough that some names are hidden even with a font whose text is narrow
      Hits hits = hits(bar(stores(30)), null, 120, 240, Coordinate.BOTTOM_AXIS);

      assertEquals(0, hits.axis.getScale().getAxisSpec().getLabelLimit(), 1e-9,
                   "premise: a classic axis has no label limit");
      assertFalse(hits.preparedByAreas, "the areas leave a classic axis to its paint");
      assertTrue(hits.areas.stream().anyMatch(a -> a.getVisualizable().getZIndex() < 0),
                 "premise: the paint hides some names");
      assertSlots(hits, "classic 30 stores");
   }

   // every label's client region is its own area's region
   private static void assertSlots(Hits hits, String where) {
      for(int i = 0; i < hits.areas.size(); i++) {
         ChartRegion region = hits.regions.get(i);
         Rectangle2D slot = ((RectangleRegion) hits.slots.get(i)[0]).getDoubleBounds();

         assertEquals(1, region.pts().length, "row " + i + " " + where);
         // the region is the area's text box in float and the slot is the box of the area, they
         // differ by the fraction of a pixel that a font's text width has
         assertArrayEquals(new double[] { slot.getX(), slot.getY() }, region.pts()[0][0][0],
                           1, "row " + i + " " + where);
         assertArrayEquals(new double[] { slot.getWidth(), slot.getHeight() },
                           region.pts()[0][0][1], 1, "row " + i + " " + where);
      }
   }

   /**
    * One region per label, so the indexes stay; a hidden label's region is empty; the shown
    * labels' regions don't meet; every pixel of a shown label's text touches its own region
    * and lies in no other.
    */
   private static void assertTextHits(Hits hits, boolean crowded, String where) {
      int labels = hits.axis.getLabels().length;
      List<Shape> shown = new ArrayList<>();
      List<Integer> shownRows = new ArrayList<>();

      assertTrue(hits.axis.getScale().getAxisSpec().getLabelLimit() > 0,
                 "premise: a limited axis " + where);
      assertEquals(labels, hits.areas.size(), "a region per label " + where);

      for(int i = 0; i < hits.areas.size(); i++) {
         VDimensionLabel label = (VDimensionLabel) hits.areas.get(i).getVisualizable();
         ChartRegion region = hits.regions.get(i);
         String name = String.valueOf(label.getValue());

         if(label.getZIndex() < 0) {
            assertEquals(0, region.pts().length, "hidden " + name + " takes a hit " + where);
         }
         else {
            assertTrue(region.pts().length > 0, "shown " + name + " takes no hit " + where);
            shown.add(shapeOf(region));
            shownRows.add(i);
         }
      }

      assertEquals(!crowded, shown.size() == labels,
                   "premise: " + (crowded ? "some" : "no") + " names hidden " + where);

      for(int a = 0; a < shown.size(); a++) {
         for(int b = a + 1; b < shown.size(); b++) {
            Area overlap = new Area(shown.get(a));
            overlap.intersect(new Area(shown.get(b)));
            Rectangle2D box = overlap.getBounds2D();

            assertTrue(overlap.isEmpty() || box.getWidth() < 0.01 || box.getHeight() < 0.01,
                       nameAt(hits, shownRows.get(a)) + " and " + nameAt(hits, shownRows.get(b)) +
                       " regions meet at " + box + " " + where);
         }
      }

      for(int a = 0; a < shown.size(); a++) {
         int row = shownRows.get(a);
         DimensionLabelArea area = hits.areas.get(row);
         Point2D rel = area.getRelPos();
         List<int[]> ink = ink(hits.vgraph, (VDimensionLabel) area.getVisualizable());

         assertFalse(ink.isEmpty(), "premise: " + nameAt(hits, row) + " draws " + where);
         Rectangle2D inkBox = new Rectangle2D.Double(ink.get(0)[0] - rel.getX(),
                                                     ink.get(0)[1] - rel.getY(), 1, 1);

         for(int[] px : ink) {
            inkBox.add(new Rectangle2D.Double(px[0] - rel.getX(), px[1] - rel.getY(), 1, 1));
         }

         for(int[] px : ink) {
            double x = px[0] - rel.getX();
            double y = px[1] - rel.getY();

            assertTrue(shown.get(a).intersects(x, y, 1, 1), nameAt(hits, row) +
                       " text at " + x + "," + y + " is out of its region " +
                       shown.get(a).getBounds2D() + ", text " + inkBox + ", slot " +
                       hits.slots.get(row)[0].getBounds() + " " + where);

            for(int b = 0; b < shown.size(); b++) {
               assertFalse(b != a && shown.get(b).contains(x + 0.5, y + 0.5),
                           nameAt(hits, row) + " text at " + x + "," + y + " hits " +
                           nameAt(hits, shownRows.get(b)) + " " + where);
            }
         }
      }
   }

   private static void assertRotation(Hits hits, int rotation) {
      assertEquals(rotation,
                   (int) hits.axis.getScale().getAxisSpec().getTextSpec().getRotation(),
                   "premise: label rotation");
   }

   private static String nameAt(Hits hits, int row) {
      return String.valueOf(((VDimensionLabel) hits.areas.get(row).getVisualizable()).getValue());
   }

   // the pixels a label's text draws, in the graph's screen space
   private static List<int[]> ink(VGraph vgraph, VDimensionLabel label) {
      Rectangle2D bounds = vgraph.getBounds();
      int w = (int) Math.ceil(bounds.getMaxX());
      int h = (int) Math.ceil(bounds.getMaxY());
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.transform(GTool.getFlipYTransform(vgraph));
      label.paint(g);
      g.dispose();
      List<int[]> ink = new ArrayList<>();

      for(int y = 0; y < h; y++) {
         for(int x = 0; x < w; x++) {
            if((img.getRGB(x, y) >>> 24) >= INK_ALPHA) {
               ink.add(new int[] { x, y });
            }
         }
      }

      return ink;
   }

   // the region's outline as the client builds it
   private static Shape shapeOf(ChartRegion region) {
      Area shape = new Area();

      for(int n = 0; n < region.pts().length; n++) {
         short[] types = region.segTypes()[n];

         for(double[][] ring : region.pts()[n]) {
            if(types.length == 1 && types[0] == ChartRegion.RECT_PATH) {
               shape.add(new Area(new Rectangle2D.Double(ring[0][0], ring[0][1],
                                                         ring[1][0], ring[1][1])));
            }
            else {
               Path2D.Double path = new Path2D.Double();
               path.moveTo(ring[0][0], ring[0][1]);

               for(int k = 1; k < ring.length; k++) {
                  path.lineTo(ring[k][0], ring[k][1]);
               }

               path.closePath();
               shape.add(new Area(path));
            }
         }
      }

      return shape;
   }

   /**
    * @param slots the label areas' own regions when the client regions were built.
    * @param preparedByAreas whether building the areas thinned the axis.
    */
   private record Hits(VGraph vgraph, DefaultAxis axis, List<DimensionLabelArea> areas,
                       List<ChartRegion> regions, List<Region[]> slots,
                       boolean preparedByAreas)
   {
   }

   // the label regions the client gets for an axis, built before the axis tiles paint
   private static Hits hits(Chart chart, VizMark mark, int width, int height, int pos) {
      GraphGenerator gen = generator(chart, mark, new Dimension(width, height));
      EGraph egraph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph)
         .plotAndLayout(gen.getData(), 0, 0, width, height);
      ChartArea chartArea = new ChartArea(vgraph, egraph, gen.getData(), null, chart.info());
      AxisArea axisArea = pos == Coordinate.BOTTOM_AXIS ? chartArea.getBottomXAxisArea()
         : chartArea.getLeftYAxisArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      ArrayList<String> strings = new ArrayList<>();
      ArrayList<RegionMeta> metas = new ArrayList<>();
      Mockito.when(model.getStringDictionary()).thenReturn(strings);
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(metas);
      GraphBuilder builder = new GraphBuilder(null, chart.info(), chartArea,
                                              new ChartDescriptor(), model);
      List<ChartRegion> all = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                               axisArea);
      DefaultArea[] children = axisArea.getAllAreas();
      List<DimensionLabelArea> areas = new ArrayList<>();
      List<ChartRegion> regions = new ArrayList<>();
      List<Region[]> slots = new ArrayList<>();

      for(int i = 0; i < children.length; i++) {
         if(children[i] instanceof DimensionLabelArea) {
            areas.add((DimensionLabelArea) children[i]);
            regions.add(all.get(i));
            slots.add(children[i].getRegions());
         }
      }

      DefaultAxis[] axes = vgraph.getAxesAt(pos);
      assertEquals(1, axes.length, "premise: one axis");
      boolean prepared = (Boolean) ReflectionTestUtils.getField(axes[0], "prepared");
      // the tiles paint the axis after the areas are sent
      axes[0].prepareLabels();

      return new Hits(vgraph, axes[0], areas, regions, slots, prepared);
   }

   private static String[] stores(int count) {
      String[] names = new String[count];

      for(int i = 0; i < count; i++) {
         names[i] = String.format("Store %02d", i + 1);
      }

      return names;
   }

   private record Chart(VSChartInfo info, Object[][] rows) {
   }

   private static Chart mekko() {
      Chart chart = chart(GraphTypes.CHART_MEKKO, REGIONS_8, false);

      for(int i = 0; i < TOTALS_8.length; i++) {
         chart.rows()[i + 1][1] = TOTALS_8[i];
      }

      return chart;
   }

   private static Chart bar(String[] categories) {
      return chart(GraphTypes.CHART_BAR, categories, false);
   }

   private static Chart horizontalBar(String[] categories) {
      return chart(GraphTypes.CHART_BAR, categories, true);
   }

   private static Chart chart(int type, String[] categories, boolean down) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Name"));
      dim.setGroupColumnValue("Name");
      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);

      if(down) {
         cinfo.addXField(total);
         cinfo.addYField(dim);
      }
      else {
         cinfo.addXField(dim);
         cinfo.addYField(total);
      }

      cinfo.updateChartType(false);
      Object[][] rows = new Object[categories.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(dim), GraphUtil.getName(total) };

      for(int i = 0; i < categories.length; i++) {
         rows[i + 1] = new Object[] { categories[i], (i + 1) * 10.0 };
      }

      return new Chart(cinfo, rows);
   }

   private static GraphGenerator generator(Chart chart, VizMark mark, Dimension size) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(chart.info());
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);

      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(chart.rows()),
                                         new VariableTable(), null, XSourceInfo.NONE, size);
   }
}
