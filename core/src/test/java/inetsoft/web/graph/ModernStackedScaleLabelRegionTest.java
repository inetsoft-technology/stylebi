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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.*;
import inetsoft.report.internal.RectangleRegion;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The label column regions the client gets for an axis of stacked measure scales: on a marked
 * chart each scale's column lies inside its axis, so its selection outline can show whole.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernStackedScaleLabelRegionTest {
   private static final String[] CATEGORIES = { "Business", "Games", "Hardware", "Personal" };
   private static final double EPS = 1e-4;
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
   }

   @Test
   void aMarkedStackedYAxisKeepsEachScalesColumnInsideTheAxis() {
      Columns cols = columns(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, 2, false, 400, 300);

      assertTrue(cols.ownRegions.get(1).getMaxY() > cols.box.getMaxY() + EPS,
                 "premise: the lower scale's own column runs past the axis");
      assertInsideAndApart(cols, "2 scales on the left axis");
      assertSpans(cols, false, "2 scales on the left axis");
   }

   @Test
   void aClickOnAScaleHitsOnlyThatScalesColumn() {
      Columns cols = columns(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, 2, false, 400, 300);

      for(int i = 0; i < cols.areas.size(); i++) {
         Rectangle2D scale = cols.ownRegions.get(i);
         // a label of the scale, inside the axis
         Point2D click = new Point2D.Double(scale.getCenterX(),
            Math.min(scale.getCenterY(), cols.box.getMaxY() - 2));
         int hits = 0;

         for(int k = 0; k < cols.regions.size(); k++) {
            if(cols.regions.get(k).contains(click)) {
               hits++;
               assertEquals(i, k, "the click on scale " + i + " hits scale " + k);
            }
         }

         assertEquals(1, hits, "one column takes the click on scale " + i);
      }
   }

   @Test
   void aMarkedStackedYAxisOfThreeScalesKeepsEachColumnInside() {
      Columns cols = columns(GraphTypes.CHART_LINE, VizMark.MODERN_LIGHT, 3, false, 330, 240);

      assertEquals(3, cols.regions.size(), "premise: three scales");
      assertInsideAndApart(cols, "3 scales on the left axis");
      assertSpans(cols, false, "3 scales on the left axis");
   }

   @Test
   void aDarkMarkedStackedYAxisKeepsEachColumnInside() {
      Columns cols = columns(GraphTypes.CHART_BAR, VizMark.MODERN_DARK, 2, false, 260, 170);

      assertInsideAndApart(cols, "dark, 2 scales on the left axis");
      assertSpans(cols, false, "dark, 2 scales on the left axis");
   }

   @Test
   void aMarkedStackedXAxisKeepsEachScalesColumnInsideTheAxis() {
      Columns cols = columns(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, 2, true, 400, 240);

      assertTrue(cols.ownRegions.stream().anyMatch(r -> r.getMaxY() > cols.box.getMaxY() + EPS),
                 "premise: a scale's own column runs past the axis");
      assertInsideAndApart(cols, "2 scales on the bottom axis");
   }

   @Test
   void aMarkedSingleScaleAxisKeepsItsColumn() {
      Columns cols = columns(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, 1, false, 400, 300);

      assertEquals(1, cols.regions.size(), "premise: one scale");
      assertEquals(cols.ownRegions.get(0), cols.regions.get(0), "the single scale's column");
      assertInsideAndApart(cols, "1 scale on the left axis");
   }

   @Test
   void aClassicStackedAxisKeepsItsColumns() {
      Columns cols = columns(GraphTypes.CHART_POINT, null, 2, false, 400, 300);

      assertTrue(cols.ownRegions.get(0).getX() < cols.box.getX() - EPS,
                 "premise: a classic scale's own column starts left of the axis");

      for(int i = 0; i < cols.regions.size(); i++) {
         assertEquals(cols.ownRegions.get(i), cols.regions.get(i), "classic scale " + i);
      }
   }

   // every column inside the axis, and no two columns share any area
   private static void assertInsideAndApart(Columns cols, String where) {
      for(int i = 0; i < cols.regions.size(); i++) {
         Rectangle2D r = cols.regions.get(i);

         assertTrue(r.getWidth() > 0 && r.getHeight() > 0, "scale " + i + " has a column " + where);
         assertTrue(r.getX() >= cols.box.getX() - EPS && r.getY() >= cols.box.getY() - EPS &&
                    r.getMaxX() <= cols.box.getMaxX() + EPS &&
                    r.getMaxY() <= cols.box.getMaxY() + EPS,
                    "scale " + i + " column " + r + " inside the axis " + cols.box + " " + where);

         for(int k = i + 1; k < cols.regions.size(); k++) {
            Rectangle2D both = r.createIntersection(cols.regions.get(k));

            assertTrue(both.getWidth() <= EPS || both.getHeight() <= EPS,
                       "scales " + i + " and " + k + " do not overlap " + where);
         }
      }
   }

   // the columns together run the length of the axis, as the scales do
   private static void assertSpans(Columns cols, boolean horizontal, String where) {
      double start = Double.MAX_VALUE;
      double end = -Double.MAX_VALUE;

      for(Rectangle2D r : cols.regions) {
         start = Math.min(start, horizontal ? r.getX() : r.getY());
         end = Math.max(end, horizontal ? r.getMaxX() : r.getMaxY());
      }

      assertEquals(horizontal ? cols.box.getX() : cols.box.getY(), start, EPS, "start " + where);
      assertEquals(horizontal ? cols.box.getMaxX() : cols.box.getMaxY(), end, EPS,
                   "end " + where);
   }

   /**
    * @param box        the axis area, in the coordinates of its children's regions.
    * @param regions    the label column the client gets for each scale.
    * @param ownRegions each label area's own region.
    */
   private record Columns(Rectangle2D box, List<MeasureLabelsArea> areas,
                          List<Rectangle2D> regions, List<Rectangle2D> ownRegions)
   {
   }

   private static Columns columns(int type, VizMark mark, int measures, boolean down,
                                  int width, int height)
   {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Category"));
      dim.setGroupColumnValue("Category");
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.setSeparatedGraph(true);

      if(down) {
         cinfo.addYField(dim);
      }
      else {
         cinfo.addXField(dim);
      }

      Object[][] rows = new Object[CATEGORIES.length + 1][measures + 1];
      rows[0][0] = GraphUtil.getName(dim);

      for(int m = 0; m < measures; m++) {
         VSChartAggregateRef agg = new VSChartAggregateRef();
         agg.setDataRef(new BaseField("Measure" + m));
         agg.setFormulaValue("Sum");

         if(down) {
            cinfo.addXField(agg);
         }
         else {
            cinfo.addYField(agg);
         }

         rows[0][m + 1] = GraphUtil.getName(agg);
      }

      for(int i = 0; i < CATEGORIES.length; i++) {
         rows[i + 1][0] = CATEGORIES[i];

         for(int m = 0; m < measures; m++) {
            rows[i + 1][m + 1] = (i + 1) * (m == 0 ? 1500.0 : 90.0 + m);
         }
      }

      cinfo.updateChartType(false);
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      ChartDescriptor desc = new ChartDescriptor();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(desc);
      info.setVizMark(mark);

      GraphGenerator gen = GraphGenerator.getGenerator(
         info, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE,
         new Dimension(width, height));
      EGraph egraph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(gen.getData(), 0, 0, width, height);
      ChartArea chartArea = new ChartArea(vgraph, egraph, gen.getData(), null, cinfo);
      AxisArea axisArea = down ? chartArea.getBottomXAxisArea() : chartArea.getLeftYAxisArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      Mockito.when(model.getStringDictionary()).thenReturn(new ArrayList<String>());
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(new ArrayList<RegionMeta>());
      GraphBuilder builder = new GraphBuilder(chart, cinfo, chartArea, desc, model);
      List<ChartRegion> all = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                               axisArea);
      DefaultArea[] children = axisArea.getAllAreas();
      List<MeasureLabelsArea> areas = new ArrayList<>();
      List<Rectangle2D> regions = new ArrayList<>();
      List<Rectangle2D> ownRegions = new ArrayList<>();

      for(int i = 0; i < children.length; i++) {
         if(children[i] instanceof MeasureLabelsArea) {
            areas.add((MeasureLabelsArea) children[i]);
            regions.add(rect(all.get(i)));
            ownRegions.add(((RectangleRegion) children[i].getRegion()).getDoubleBounds());
         }
      }

      assertEquals(measures, areas.size(), "premise: a label area per scale");
      // the scales stack in drawing order, first scale on top or left
      sortAlong(areas, regions, ownRegions, down);
      Rectangle2D axis = ((RectangleRegion) axisArea.getRegion()).getDoubleBounds();

      return new Columns(new Rectangle2D.Double(0, 0, axis.getWidth(), axis.getHeight()),
                         areas, regions, ownRegions);
   }

   // order the scales by position along the axis, keeping the three lists in step
   private static void sortAlong(List<MeasureLabelsArea> areas, List<Rectangle2D> regions,
                                 List<Rectangle2D> ownRegions, boolean horizontal)
   {
      for(int i = 0; i < ownRegions.size(); i++) {
         for(int k = i + 1; k < ownRegions.size(); k++) {
            double a = horizontal ? ownRegions.get(i).getX() : ownRegions.get(i).getY();
            double b = horizontal ? ownRegions.get(k).getX() : ownRegions.get(k).getY();

            if(b < a) {
               swap(areas, i, k);
               swap(regions, i, k);
               swap(ownRegions, i, k);
            }
         }
      }
   }

   private static <T> void swap(List<T> list, int i, int k) {
      T t = list.get(i);
      list.set(i, list.get(k));
      list.set(k, t);
   }

   // the one rectangle of a label column region, as the client draws it
   private static Rectangle2D rect(ChartRegion region) {
      assertEquals(1, region.pts().length, "one shape");
      assertEquals(1, region.segTypes()[0].length, "a rectangle");
      assertEquals(ChartRegion.RECT_PATH, region.segTypes()[0][0], "a rectangle");
      double[][] r = region.pts()[0][0];

      return new Rectangle2D.Double(r[0][0], r[0][1], r[1][0], r[1][1]);
   }
}
