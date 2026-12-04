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
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.data.SumDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.StackRange;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The 2px corner floor of a modern bar: the drawn path, a stacked segment and the fraction the
 * region sends all use the same effective corner.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BarVOCornerFloorTest {
   @Test
   void flooredFraction() {
      assertEquals(2.0, BarVO.flooredCornerFraction(0.08, 21) * 21, 1e-9);
      assertEquals(2.56, BarVO.flooredCornerFraction(0.08, 32) * 32, 1e-9);
      assertEquals(1.5, BarVO.flooredCornerFraction(0.08, 6) * 6, 1e-9);
      assertEquals(0.75, BarVO.flooredCornerFraction(0.08, 3) * 3, 1e-9);
      // the author's larger corner wins
      assertEquals(6.3, BarVO.flooredCornerFraction(0.3, 21) * 21, 1e-9);
      assertEquals(0, BarVO.flooredCornerFraction(0, 21), 1e-9);
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aModernBarDrawsTheFlooredCorner(boolean transposed) {
      List<BarVO> bars = bars(true, transposed);
      assertFalse(bars.isEmpty(), "premise: bars were drawn");

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         double f = bar.getEffectiveCornerRadius();
         assertTrue(f > 0.08, "premise: the bar is thin enough for the floor, thickness " +
                    thickness(bounds, transposed));

         Area expected = new Area(BarVO.buildRoundedBarShape(
            bounds, f, openDir(transposed), false));
         assertTrue(expected.equals(new Area(bar.getPath())), "drawn corner " + bounds);
      }
   }

   @Test
   void aStackedBarUsesTheSameFraction() {
      int outer = 0;

      for(BarVO bar : stackedBars(false)) {
         IntervalGeometry geom = (IntervalGeometry) bar.getGeometry();

         if(!geom.isStackOutermost() || geom.isStackInnermost()) {
            continue;
         }

         Rectangle2D seg = bar.getPreRoundingBounds();
         double f = bar.getEffectiveCornerRadius();
         assertTrue(f > 0.08, "premise: the bar is thin enough for the floor");

         Rectangle2D full = BarVO.computeFullBarBounds(
            seg, true, 1, geom.getInterval(), Math.abs(geom.getCumulativeStackInterval()),
            Math.abs(geom.getTotalStackInterval()));
         Area expected = new Area(seg);
         expected.intersect(new Area(BarVO.buildRoundedBarShape(full, f, 1, false)));

         assertTrue(expected.equals(new Area(bar.getPath())), "outer segment " + seg);
         outer++;
      }

      assertTrue(outer > 0, "premise: outer segments were drawn");
   }

   @Test
   void aStackSegmentRoundedAllRoundKeepsTheThicknessFloor() {
      int shortSegments = 0;

      for(BarVO bar : stackedBars(true)) {
         IntervalGeometry geom = (IntervalGeometry) bar.getGeometry();
         Rectangle2D seg = bar.getPreRoundingBounds();
         double t = seg.getWidth();

         assertFalse(geom.isStackOutermost() && geom.isStackInnermost(),
                     "premise: a segment of a taller stack");
         assertEquals(Math.max(0.08 * t, Math.min(2, t / 4)),
                      bar.getEffectiveCornerRadius() * t, 1e-9, "segment " + seg);

         if(seg.getHeight() < t) {
            shortSegments++;
         }
      }

      assertTrue(shortSegments > 0, "premise: a segment shorter than it is thick");
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void theRegionFractionDrawsTheSameCorner(boolean transposed) {
      for(BarVO bar : bars(true, transposed)) {
         double t = thickness(bar.getPreRoundingBounds(), transposed);
         double arc = Math.min(Math.max(0.08 * t, Math.min(2, t / 4)), t / 2);

         assertEquals(arc, bar.getEffectiveCornerRadius() * t, 1e-9, "thickness " + t);
      }
   }

   @Test
   void classicCornersUnchanged() {
      List<BarVO> bars = bars(false, false);
      assertFalse(bars.isEmpty(), "premise: bars were drawn");

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         assertEquals(0.08, bar.getEffectiveCornerRadius());

         Area expected = new Area(BarVO.buildRoundedBarShape(bounds, 0.08, 1, false));
         assertTrue(expected.equals(new Area(bar.getPath())), "classic corner " + bounds);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aShortRoundAllBarFloorsOnItsShortSide(boolean transposed) {
      List<BarVO> bars = bars(true, true, transposed, SHORT_VALUES);
      assertShortBars(bars, transposed);

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         double s = shortSide(bounds);
         double arc = flooredArc(s);

         assertEquals(arc, drawnArc(bar), 1e-9, "drawn corner " + bounds);
         assertEquals(arc, bar.getEffectiveCornerRadius() * s, 1e-9, "region corner " + bounds);

         if(s >= 8) {
            assertEquals(2, drawnArc(bar), 1e-9, "a bar 8px or more on its short side " + bounds);
         }
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aShortFreeEndBarKeepsTwoPixels(boolean transposed) {
      List<BarVO> bars = bars(true, false, transposed, SHORT_VALUES);
      int checked = 0;

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         double t = thickness(bounds, transposed);
         double f = bar.getEffectiveCornerRadius();

         if(length(bounds, transposed) >= t || length(bounds, transposed) < 2) {
            continue;
         }

         assertEquals(2, f * t, 1e-9, "free-end corner " + bounds);
         Area expected = new Area(BarVO.buildRoundedBarShape(
            bounds, f, openDir(transposed), false));
         assertTrue(expected.equals(new Area(bar.getPath())), "drawn corner " + bounds);
         checked++;
      }

      assertTrue(checked > 0, "premise: a free-end bar shorter than it is thick");
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void classicRoundAllCornersUnchanged(boolean transposed) {
      List<BarVO> bars = bars(false, true, transposed, SHORT_VALUES);
      assertShortBars(bars, transposed);

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         double s = shortSide(bounds);

         assertEquals(0.08, bar.getEffectiveCornerRadius());
         assertEquals(Math.min(0.08 * s, s / 2), drawnArc(bar), 1e-9, "classic corner " + bounds);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aWaterfallStepFloorsOnItsShortSide(boolean transposed) {
      List<BarVO> bars = waterfall(transposed);
      boolean grown = false;
      boolean shortStep = false;

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();
         double s = shortSide(bounds);
         double arc = flooredArc(s);

         assertEquals(arc, drawnArc(bar), 1e-9, "drawn corner " + bounds);
         assertEquals(arc, bar.getEffectiveCornerRadius() * s, 1e-9, "region corner " + bounds);

         if(Math.abs(length(bounds, transposed) - 2) < 1e-9) {
            assertEquals(0.5, drawnArc(bar), 1e-9, "the grown 2px step");
            grown = true;
         }
         else if(length(bounds, transposed) < thickness(bounds, transposed) && s >= 8) {
            assertEquals(2, drawnArc(bar), 1e-9, "a step 8px or more tall " + bounds);
            shortStep = true;
         }
      }

      assertTrue(grown, "premise: a step grown to 2px");
      assertTrue(shortStep, "premise: a step 8px or more but shorter than it is thick");
   }

   // premise: some bars are shorter than thick, at least 8px and under 8px on their short side
   private static void assertShortBars(List<BarVO> bars, boolean transposed) {
      boolean over8 = false;
      boolean under8 = false;

      for(BarVO bar : bars) {
         Rectangle2D bounds = bar.getPreRoundingBounds();

         if(length(bounds, transposed) < thickness(bounds, transposed)) {
            over8 |= shortSide(bounds) >= 8;
            under8 |= shortSide(bounds) < 8 && shortSide(bounds) > 0;
         }
      }

      assertTrue(over8, "premise: a bar shorter than thick, 8px or more on its short side");
      assertTrue(under8, "premise: a bar shorter than thick, under 8px on its short side");
   }

   // the modern corner of a bar rounded all round, from its short side
   private static double flooredArc(double s) {
      return Math.min(Math.max(0.08 * s, Math.min(2, s / 4)), s / 2);
   }

   // the corner radius of a bar drawn rounded on all four corners
   private static double drawnArc(BarVO bar) {
      Shape path = bar.getPath();
      assertInstanceOf(RoundRectangle2D.class, path, "premise: all four corners rounded");
      return ((RoundRectangle2D) path).getArcWidth() / 2;
   }

   private static double shortSide(Rectangle2D bounds) {
      return Math.min(bounds.getWidth(), bounds.getHeight());
   }

   private static double length(Rectangle2D bounds, boolean transposed) {
      return transposed ? bounds.getWidth() : bounds.getHeight();
   }

   // a modern waterfall as GraphGenerator builds it, the Total by its own element
   private static List<BarVO> waterfall(boolean transposed) {
      String total = SumDataSet.SUM_HEADER_PREFIX + "Delta";
      Object[][] rows = new Object[WATERFALL_STEPS.length + 1][];
      rows[0] = new Object[] { "Step", "Delta" };

      for(int i = 0; i < WATERFALL_STEPS.length; i++) {
         rows[i + 1] = new Object[] { "S" + i, WATERFALL_STEPS[i] };
      }

      IntervalElement bar = new IntervalElement("Step", "Delta");
      IntervalElement sumBar = new IntervalElement("Step", total);

      for(IntervalElement elem : new IntervalElement[] { bar, sumBar }) {
         elem.setWaterfall(true);
         elem.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
         elem.setRoundAllCorners(true);
         elem.setCornerRadius(0.08);
         elem.setCornerFloor(true);
         elem.setWidthClamp(true);
         elem.setMinStepPx(2);
      }

      bar.setStackNegative(false);
      bar.setStackGroup(false);
      bar.setVisualStacked(false);

      LinearScale yscale = new LinearScale("Delta", total);
      StackRange range = new StackRange();
      range.setStackNegative(false);
      yscale.setScaleRange(range);
      RectCoord coord = new RectCoord(new CategoricalScale("Step"), yscale);

      if(transposed) {
         coord.transpose();
      }

      EGraph graph = new EGraph();
      graph.addElement(bar);
      graph.addElement(sumBar);
      graph.setCoordinate(coord);
      SumDataSet data = new SumDataSet(new DefaultDataSet(rows), new String[] { "Delta" }, "Step");
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(data, 0, 0, transposed ? 240 : 400, transposed ? 400 : 240);
      List<BarVO> bars = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof BarVO vo &&
            ((IntervalGeometry) vo.getGeometry()).getInterval() != 0)
         {
            bars.add(vo);
         }
      }

      assertEquals(WATERFALL_STEPS.length + 1, bars.size(), "premise: a bar per step and the Total");
      return bars;
   }

   // twelve thin bars, one per category
   private static List<BarVO> bars(boolean floor, boolean transposed) {
      Object[][] rows = new Object[13][];
      rows[0] = new Object[] { "State", "Sales" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { "S" + i, 100.0 * i };
      }

      IntervalElement elem = new IntervalElement("State", "Sales");
      elem.setCornerRadius(0.08);
      elem.setCornerFloor(floor);
      return render(elem, coord(transposed), rows);
   }

   // a bar per value, rounded at the free end or all round
   private static List<BarVO> bars(boolean floor, boolean roundAll, boolean transposed,
                                   double[] values)
   {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "State", "Sales" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { "S" + i, values[i] };
      }

      IntervalElement elem = new IntervalElement("State", "Sales");
      elem.setCornerRadius(0.08);
      elem.setCornerFloor(floor);
      elem.setRoundAllCorners(roundAll);
      // a horizontal chart is as tall as a vertical one is wide, so the bars are as thick
      List<BarVO> bars = render(elem, coord(transposed), rows,
                                transposed ? 240 : 400, transposed ? 400 : 240);
      assertEquals(values.length, bars.size(), "premise: a bar per value");
      return bars;
   }

   private static RectCoord coord(boolean transposed) {
      RectCoord coord = new RectCoord(new CategoricalScale("State"), new LinearScale("Sales"));

      if(transposed) {
         coord.transpose();
      }

      return coord;
   }

   private static List<BarVO> stackedBars(boolean roundAll) {
      Object[][] rows = new Object[13][];
      rows[0] = new Object[] { "State", "m1", "m2" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { "S" + i, 100.0 * i, 50.0 * i };
      }

      IntervalElement elem = new IntervalElement("State", "m1");
      elem.addVar("m2");
      elem.setCollisionModifier(GraphElement.STACK_SYMMETRIC);
      elem.setCornerRadius(0.08);
      elem.setCornerFloor(true);
      elem.setRoundAllCorners(roundAll);
      RectCoord coord = new RectCoord(new CategoricalScale("State"), new LinearScale("m1", "m2"));

      return render(elem, coord, rows);
   }

   private static List<BarVO> render(IntervalElement elem, RectCoord coord, Object[][] rows) {
      return render(elem, coord, rows, 400, 240);
   }

   private static List<BarVO> render(IntervalElement elem, RectCoord coord, Object[][] rows,
                                     int width, int height)
   {
      EGraph graph = new EGraph();
      graph.addElement(elem);
      graph.setCoordinate(coord);
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(new DefaultDataSet(rows), 0, 0, width, height);
      List<BarVO> bars = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof BarVO bar) {
            bars.add(bar);
         }
      }

      return bars;
   }

   // a transposed coord draws horizontal bars, whose thickness is their height
   private static double thickness(Rectangle2D bounds, boolean transposed) {
      return transposed ? bounds.getHeight() : bounds.getWidth();
   }

   private static int openDir(boolean transposed) {
      return transposed ? 2 : 1;
   }

   // one tall bar sets the scale; the rest run from about 1px to past the bar thickness
   private static final double[] SHORT_VALUES =
      { 1000, 3, 6, 10, 20, 30, 40, 50, 60, 70, 80, 100 };
   // a fall of 0.01 grows to the 2px minimum
   private static final double[] WATERFALL_STEPS = { 100, -12, 30, -4, 20, -0.01, 50 };
}
