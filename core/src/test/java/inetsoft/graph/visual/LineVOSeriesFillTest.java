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

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.geometry.LineGeometry;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The translucent series fill a LineVO draws under its line when its element asks for one: its
 * base, its runs on a line with nulls, the polygon of a closed line, the series limit, and that
 * a line without it draws as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LineVOSeriesFillTest {
   private static final double EPS = 1e-6;

   @Test
   void theFillReachesZeroWhenTheAxisCrossesIt() {
      LineVO vo = createVO(lin(-50, 100), null, row(1, -30.0), row(2, 60.0), row(3, 20.0));
      Point2D[] pts = vo.getTransformedPoints();
      List<List<Point2D>> runs = runs(vo.getSeriesFillShape());
      double zero = yAt(pts[0], -30, pts[1], 60, 0);

      assertNotEquals(yAt(pts[0], -30, pts[1], 60, -50), zero, 1,
                      "premise: zero is not the bottom of the axis");
      assertEquals(1, runs.size());
      assertBase(runs.get(0), pts, new int[] { 0, 1, 2 }, zero);
   }

   @Test
   void theFillReachesTheBottomOfAnAxisAboveZero() {
      LineVO vo = createVO(lin(20, 100), null, row(1, 40.0), row(2, 80.0), row(3, 60.0));
      Point2D[] pts = vo.getTransformedPoints();
      List<List<Point2D>> runs = runs(vo.getSeriesFillShape());

      assertEquals(1, runs.size());
      assertBase(runs.get(0), pts, new int[] { 0, 1, 2 }, yAt(pts[0], 40, pts[1], 80, 20));
   }

   @Test
   void aGapSplitsTheFillIntoOneRunPerSegment() {
      LineVO vo = createVO(lin(0, 100), e -> {
         e.setIgnoreNull(false);
         e.setFillLineStyle(0);
      }, row(1, 30.0), row(2, 40.0), row(3, null), row(4, 50.0), row(5, 20.0));

      assertGapRuns(vo);
   }

   @Test
   void theDashedBridgeOverANullStaysUnfilled() {
      // a dashed bridge is drawn whether or not the null is ignored
      for(boolean ignoreNull : new boolean[] { false, true }) {
         LineVO vo = createVO(lin(0, 100), e -> {
            e.setIgnoreNull(ignoreNull);
            e.setFillLineStyle(GraphConstants.DASH_LINE);
         }, row(1, 30.0), row(2, 40.0), row(3, null), row(4, 50.0), row(5, 20.0));

         assertGapRuns(vo);
      }
   }

   @Test
   void aNullTheSolidLineSkipsKeepsOneRun() {
      LineVO vo = createVO(lin(0, 100), e -> {
         e.setIgnoreNull(true);
         e.setFillLineStyle(0);
      }, row(1, 30.0), row(2, 40.0), row(3, null), row(4, 50.0), row(5, 20.0));
      Point2D[] pts = vo.getTransformedPoints();
      List<List<Point2D>> runs = runs(vo.getSeriesFillShape());

      assertEquals(1, runs.size());
      assertBase(runs.get(0), pts, new int[] { 0, 1, 3, 4 }, yAt(pts[0], 30, pts[1], 40, 0));
   }

   @Test
   void aClosedLineFillsItsPolygon() {
      LineVO vo = createVO(lin(0, 100), e -> e.setClosed(true),
                           row(1, 30.0), row(5, 90.0), row(9, 30.0));
      Point2D[] pts = vo.getTransformedPoints();
      List<List<Point2D>> runs = runs(vo.getSeriesFillShape());

      assertTrue(vo.isClosed(), "premise: a closed line");
      assertEquals(1, runs.size());
      assertEquals(3, runs.get(0).size(), "the points only, no base");

      for(int i = 0; i < 3; i++) {
         assertEquals(pts[i].getX(), runs.get(0).get(i).getX(), EPS);
         assertEquals(pts[i].getY(), runs.get(0).get(i).getY(), EPS);
      }
   }

   @Test
   void stepAndJumpLinesHaveNoFill() {
      for(LineElement.Type type : new LineElement.Type[] { LineElement.Type.STEP,
                                                           LineElement.Type.JUMP })
      {
         LineVO vo = createVO(lin(0, 100), e -> e.setType(type),
                              row(1, 30.0), row(2, 60.0), row(3, 20.0));

         assertNull(vo.getSeriesFillShape(), type.toString());
      }
   }

   @Test
   void aLineWithoutTheFillDrawsNone() {
      LineVO vo = createVO(lin(0, 100), e -> e.setSeriesFillAlpha(0),
                           row(1, 30.0), row(2, 60.0), row(3, 20.0));

      assertFalse(((LineGeometry) vo.getGeometry()).isSeriesFill());
      assertNull(vo.getSeriesFillShape());
   }

   @Test
   void theFillIsPaintedTranslucentUnderTheLine() {
      LineVO filled = plot(e -> { }, row(1, 30.0), row(2, 60.0), row(3, 20.0));
      LineVO plain = plot(e -> e.setSeriesFillAlpha(0), row(1, 30.0), row(2, 60.0), row(3, 20.0));
      Point2D[] pts = filled.getTransformedPoints();
      List<Point2D> run = runs(filled.getSeriesFillShape()).get(0);
      // half way between the middle point and its base
      Point2D base = run.get(run.size() - 2);
      int x = (int) Math.round(pts[1].getX());
      int y = (int) Math.round((pts[1].getY() + base.getY()) / 2);

      assertEquals(pts[1].getX(), base.getX(), EPS, "premise: the middle point's base");
      assertTrue(Math.abs(pts[1].getY() - base.getY()) > 20, "premise: a tall fill");

      int alpha = paint(filled).getRGB(x, y) >>> 24;

      assertEquals(Math.round(0.06 * 255), alpha, 1, "the fill's alpha under the line");
      assertEquals(0, paint(plain).getRGB(x, y) >>> 24, "nothing under a line without fill");
   }

   @Test
   void moreSeriesThanTheElementAllowsDrawNoFill() {
      for(int series = 4; series <= 7; series++) {
         List<LineVO> vos = plotSeries(series);

         assertEquals(series, vos.size(), "premise: one line per series");

         for(LineVO vo : vos) {
            assertEquals(series <= 5, vo.getSeriesFillShape() != null, series + " series");
         }
      }
   }

   @Test
   void theFillWidensThePaintBoundsOnly() {
      LineVO filled = plot(e -> { }, row(1, 70.0), row(2, 90.0), row(3, 80.0));
      LineVO plain = plot(e -> e.setSeriesFillAlpha(0), row(1, 70.0), row(2, 90.0), row(3, 80.0));
      List<Point2D> run = runs(filled.getSeriesFillShape()).get(0);
      double baseY = run.get(run.size() - 1).getY();

      assertEquals(plain.getBounds(), filled.getBounds(), "the layout bounds are the line's");
      assertTrue(plain.getPaintBounds().getMinY() > baseY + 10,
                 "premise: the base lies outside the line's bounds");
      assertEquals(baseY, filled.getPaintBounds().getMinY(), EPS,
                   "the tile clip must keep the whole fill");
      assertTrue(filled.getPaintBounds().contains(filled.getBounds()));
   }

   @Test
   void theFillAddsNoHitShape() {
      LineVO filled = plot(e -> { }, row(1, 30.0), row(2, 60.0), row(3, 20.0));
      LineVO plain = plot(e -> e.setSeriesFillAlpha(0), row(1, 30.0), row(2, 60.0), row(3, 20.0));
      Shape[] shapes = filled.getShapes();

      assertEquals(plain.getShapes().length, shapes.length);

      for(int i = 0; i < shapes.length; i++) {
         assertEquals(plain.getShapes()[i].getBounds2D(), shapes[i].getBounds2D());
      }
   }

   // ---- harness

   private static void assertGapRuns(LineVO vo) {
      Point2D[] pts = vo.getTransformedPoints();
      List<List<Point2D>> runs = runs(vo.getSeriesFillShape());
      double zero = yAt(pts[0], 30, pts[1], 40, 0);

      assertTrue(LineVO.isNaN(pts[2]), "premise: the null point");
      assertEquals(2, runs.size(), "one fill per run");
      assertBase(runs.get(0), pts, new int[] { 0, 1 }, zero);
      assertBase(runs.get(1), pts, new int[] { 3, 4 }, zero);

      Point2D bridge = new Point2D.Double((pts[1].getX() + pts[3].getX()) / 2,
                                          (pts[1].getY() + zero) / 2);
      assertFalse(vo.getSeriesFillShape().contains(bridge), "nothing under the bridge");
   }

   // the run is the given points, then their bases at baseY back to the first
   private static void assertBase(List<Point2D> run, Point2D[] pts, int[] idxs, double baseY) {
      assertEquals(idxs.length * 2, run.size(), "points and bases: " + run);

      for(int i = 0; i < idxs.length; i++) {
         Point2D pt = run.get(i);
         Point2D base = run.get(run.size() - 1 - i);

         assertEquals(pts[idxs[i]].getX(), pt.getX(), EPS, "point " + i);
         assertEquals(pts[idxs[i]].getY(), pt.getY(), EPS, "point " + i);
         assertEquals(pts[idxs[i]].getX(), base.getX(), EPS, "base " + i);
         assertEquals(baseY, base.getY(), EPS, "base " + i);
      }
   }

   // the y of value v on the line through two points of known value
   private static double yAt(Point2D p1, double v1, Point2D p2, double v2, double v) {
      return p1.getY() + (v - v1) * (p2.getY() - p1.getY()) / (v2 - v1);
   }

   // the vertices of each closed subpath
   private static List<List<Point2D>> runs(Shape shape) {
      assertNotNull(shape, "the line has a fill");
      List<List<Point2D>> runs = new ArrayList<>();
      List<Point2D> run = null;
      double[] c = new double[6];

      for(PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
         switch(it.currentSegment(c)) {
         case PathIterator.SEG_MOVETO:
            run = new ArrayList<>();
            run.add(new Point2D.Double(c[0], c[1]));
            break;
         case PathIterator.SEG_LINETO:
            run.add(new Point2D.Double(c[0], c[1]));
            break;
         case PathIterator.SEG_CUBICTO:
            run.add(new Point2D.Double(c[4], c[5]));
            break;
         case PathIterator.SEG_CLOSE:
            runs.add(run);
            break;
         default:
            fail("unexpected segment");
         }
      }

      return runs;
   }

   private static LinearScale lin(double min, double max) {
      LinearScale scale = new LinearScale("y");
      scale.setMin(min);
      scale.setMax(max);
      return scale;
   }

   private static Object[] row(double x, Double y) {
      return new Object[] { x, y };
   }

   private static Object[][] rows(Object[]... rows) {
      Object[][] result = new Object[rows.length + 1][];
      result[0] = new Object[] { "x", "y" };
      System.arraycopy(rows, 0, result, 1, rows.length);
      return result;
   }

   private static LineElement element(Consumer<LineElement> setup) {
      LineElement elem = new LineElement("x", "y");
      elem.setSeriesFillAlpha(0.06);
      elem.setSeriesFillMax(5);

      if(setup != null) {
         setup.accept(elem);
      }

      return elem;
   }

   private static RectCoord coord(LinearScale yscale) {
      LinearScale xscale = new LinearScale("x");
      xscale.setMin(0);
      xscale.setMax(10);
      return new RectCoord(xscale, yscale);
   }

   // a line without layout, on the given y axis
   private static LineVO createVO(LinearScale yscale, Consumer<LineElement> setup,
                                  Object[]... rows)
   {
      EGraph egraph = new EGraph();
      egraph.addElement(element(setup));
      RectCoord coord = coord(yscale);
      egraph.setCoordinate(coord);
      GGraph ggraph = egraph.createGGraph(coord, new DefaultDataSet(rows(rows)));
      assertEquals(1, ggraph.getGeometryCount());
      return (LineVO) ggraph.getGeometry(0).createVisual(coord);
   }

   // a line laid out in a 700 x 400 plot, on a y axis from 0 to 100
   private static LineVO plot(Consumer<LineElement> setup, Object[]... rows) {
      EGraph egraph = new EGraph();
      egraph.addElement(element(setup));
      egraph.setCoordinate(coord(lin(0, 100)));
      VGraph vg = Plotter.getPlotter(egraph).plotAndLayout(new DefaultDataSet(rows(rows)),
                                                           0, 0, 700, 400);
      List<LineVO> vos = lines(vg);
      assertEquals(1, vos.size());
      return vos.get(0);
   }

   // one line per value of g
   private static List<LineVO> plotSeries(int count) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "x", "g", "y" });

      for(int s = 0; s < count; s++) {
         for(int x = 1; x <= 3; x++) {
            rows.add(new Object[] { (double) x, "S" + s, 10.0 * (s + x) });
         }
      }

      EGraph egraph = new EGraph();
      LineElement elem = element(e -> e.setStackGroup(true));
      elem.setColorFrame(new CategoricalColorFrame("g"));
      egraph.addElement(elem);
      VGraph vg = Plotter.getPlotter(egraph).plotAndLayout(
         new DefaultDataSet(rows.toArray(new Object[0][])), 0, 0, 700, 400);
      return lines(vg);
   }

   private static List<LineVO> lines(VGraph vg) {
      List<LineVO> vos = new ArrayList<>();

      for(int i = 0; i < vg.getVisualCount(); i++) {
         if(vg.getVisual(i) instanceof LineVO vo) {
            vos.add(vo);
         }
      }

      return vos;
   }

   private static BufferedImage paint(LineVO vo) {
      BufferedImage img = new BufferedImage(700, 400, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      vo.paint(g);
      g.dispose();
      return img;
   }
}
