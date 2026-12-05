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
package inetsoft.graph.coord;

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.AreaElement;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.GridLine;
import inetsoft.graph.guide.axis.PolarAxis;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.AreaVO;
import inetsoft.graph.visual.LineVO;
import inetsoft.graph.visual.VisualObject;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Shape;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A radar whose coordinate runs clockwise from twelve o'clock: its first spoke at the top.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RadarClockwiseTest {
   private static final int[] COUNTS = { 3, 5, 6, 12 };
   private static final double EPS = 0.05; // degrees

   @Test
   void spokesStartAtTwelveAndRunClockwise() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            List<DefaultAxis> spokes = spokesOf(radar(n, oneVar, true, null, c -> { }));
            String what = kind(oneVar) + " n " + n;

            assertEquals(n, spokes.size(), what);

            for(int k = 0; k < n; k++) {
               assertEquals(0, diff(axisAngle(spokes.get(k)), clockwise(k, n)), EPS,
                            what + " spoke " + k + " at " + axisAngle(spokes.get(k)));
            }
         }
      }
   }

   @Test
   void theSeriesAndItsPointRegionsFollowTheSpokes() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            VGraph vgraph = radar(n, oneVar, true, null, c -> { });
            Point2D c = centre(vgraph);
            List<LineVO> lines = lines(vgraph);
            String what = kind(oneVar) + " n " + n;

            assertFalse(lines.isEmpty(), "premise: a series, " + what);

            for(LineVO line : lines) {
               Point2D[] pts = line.getTransformedPoints();
               Shape[] regions = line.getShapes();

               assertTrue(pts.length >= n, what + ": " + pts.length + " points");

               for(int k = 0; k < n; k++) {
                  Rectangle2D region = regions[k].getBounds2D();

                  assertEquals(0, diff(angle(c, pts[k]), clockwise(k, n)), EPS,
                               what + " point " + k + " at " + angle(c, pts[k]));
                  assertEquals(pts[k].getX(), region.getCenterX(), 0.5, what + " region " + k);
                  assertEquals(pts[k].getY(), region.getCenterY(), 0.5, what + " region " + k);
               }
            }
         }
      }
   }

   @Test
   void aFilledRadarHasItsCornersOnTheSpokes() {
      for(int n : COUNTS) {
         VGraph vgraph = radar(n, false, true, true, null, c -> { });
         Point2D c = centre(vgraph);
         List<AreaVO> areas = new ArrayList<>();

         for(VisualObject vo : GTool.getVOs(vgraph)) {
            if(vo instanceof AreaVO area) {
               areas.add(area);
            }
         }

         assertFalse(areas.isEmpty(), "premise: a filled series, n " + n);

         for(AreaVO area : areas) {
            Point2D[] pts = area.getTransformedPoints();

            assertTrue(pts.length >= n, "n " + n + ": " + pts.length + " points");

            for(int k = 0; k < n; k++) {
               assertEquals(0, diff(angle(c, pts[k]), clockwise(k, n)), EPS,
                            "n " + n + " corner " + k + " at " + angle(c, pts[k]));
            }
         }
      }
   }

   @Test
   void ringsAndTheOuterRingLieOnTheSpokes() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            VGraph vgraph = radar(n, oneVar, true, null, c -> { });
            List<DefaultAxis> spokes = spokesOf(vgraph);
            String what = kind(oneVar) + " n " + n;
            int rings = 0;

            for(int k = 0; k < n; k++) {
               DefaultAxis spoke = spokes.get(k);
               AffineTransform trans = spoke.getGridLineTransform();
               Point2D c = trans.transform(new Point2D.Double(0, 0), null);

               for(int g = 0; g < spoke.getGridLineCount(); g++) {
                  List<Point2D> ends = vertices(
                     trans.createTransformedShape(spoke.getGridLine(g).getShape()));

                  if(atCentre(c, ends)) {
                     continue;
                  }

                  int a = nearestSpoke(angle(c, ends.get(0)), n);
                  int b = nearestSpoke(angle(c, ends.get(ends.size() - 1)), n);

                  assertEquals(0, diff(angle(c, ends.get(0)), clockwise(a, n)), EPS, what);
                  assertEquals(0, diff(angle(c, ends.get(ends.size() - 1)), clockwise(b, n)),
                               EPS, what);
                  assertTrue(a == k && b == (k + 1) % n || b == k && a == (k + 1) % n,
                             what + " ring of spoke " + k + " runs " + a + " to " + b);
                  rings++;
               }
            }

            assertTrue(rings >= n, "premise: rings, " + what);

            GridLine outer = outerWebLine(vgraph);
            AffineTransform trans = outer.getAxis().getGridLineTransform();
            Point2D c = trans.transform(new Point2D.Double(0, 0), null);
            List<Point2D> corners = vertices(trans.createTransformedShape(outer.getShape()));

            assertEquals(n, corners.size(), what + " outer ring " + corners);

            for(int k = 0; k < n; k++) {
               assertEquals(0, diff(angle(c, corners.get(k)), clockwise(k, n)), EPS,
                            what + " outer corner " + k);
            }

            List<GridLine> spokeLines = spokeWebLines(vgraph);
            assertEquals(n, spokeLines.size(), what);

            for(int k = 0; k < n; k++) {
               GridLine line = spokeLines.get(k);
               List<Point2D> ends = vertices(
                  line.getAxis().getGridLineTransform().createTransformedShape(line.getShape()));

               assertEquals(0, diff(angle(c, ends.get(1)), clockwise(k, n)), EPS,
                            what + " spoke line " + k);
            }
         }
      }
   }

   @Test
   void aTwoSpokeRadarArcsItsRingsBetweenItsSpokes() {
      VGraph vgraph = radar(2, false, true, null, c -> { });
      List<DefaultAxis> spokes = spokesOf(vgraph);
      int rings = 0;

      assertEquals(90, axisAngle(spokes.get(0)), EPS);
      assertEquals(0, diff(axisAngle(spokes.get(1)), -90), EPS);

      for(DefaultAxis spoke : spokes) {
         AffineTransform trans = spoke.getGridLineTransform();
         Point2D c = trans.transform(new Point2D.Double(0, 0), null);

         for(int g = 0; g < spoke.getGridLineCount(); g++) {
            Shape ring = trans.createTransformedShape(spoke.getGridLine(g).getShape());
            List<Point2D> pts = vertices(ring);

            if(atCentre(c, pts)) {
               continue;
            }

            assertEquals(90, Math.abs(angle(c, pts.get(0))), EPS, "ring start " + pts.get(0));
            assertEquals(90, Math.abs(angle(c, pts.get(pts.size() - 1))), EPS,
                         "ring end " + pts.get(pts.size() - 1));
            rings++;
         }
      }

      assertTrue(rings > 0, "premise: rings");
   }

   @Test
   void spokeNamesSitAtTheirSpokes() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            VGraph vgraph = radar(n, oneVar, true, null, c -> { });
            Point2D c = centre(vgraph);
            VLabel[] names = polarAxis(vgraph).getLabels();
            String what = kind(oneVar) + " n " + n;

            assertEquals(n, names.length, what);

            for(int k = 0; k < n; k++) {
               Rectangle2D box = names[k].getBounds();
               double a = angle(c, new Point2D.Double(box.getCenterX(), box.getCenterY()));

               assertEquals(k, nearestSpoke(a, n), what + " name " + k + " at " + a);
            }
         }
      }
   }

   @Test
   void equalScalesLabelTheFirstSpokeOnly() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            List<DefaultAxis> spokes = spokesOf(radar(n, oneVar, true, null, c -> { }));
            String what = kind(oneVar) + " n " + n;

            assertFalse(shown(spokes.get(0)).isEmpty(), what + " spoke 0");

            for(int k = 1; k < n; k++) {
               assertEquals(List.of(), shown(spokes.get(k)), what + " spoke " + k);
            }
         }
      }
   }

   @Test
   void differentScalesShowEachOutermostValueOnItsOwnSpoke() {
      for(int n : COUNTS) {
         double[] max = new double[n];

         for(int k = 0; k < n; k++) {
            max[k] = 10 * (k + 1);
         }

         VGraph vgraph = radar(n, false, true, max, c -> { });
         Point2D c = centre(vgraph);
         List<DefaultAxis> spokes = spokesOf(vgraph);

         for(int k = 0; k < n; k++) {
            DefaultAxis spoke = spokes.get(k);
            int last = spoke.getLabels().length - 1;
            Rectangle2D box = spoke.getLabels()[last].getBounds();
            double a = angle(c, new Point2D.Double(box.getCenterX(), box.getCenterY()));

            assertEquals(List.of(last), shown(spoke), "n " + n + " spoke " + k);
            assertEquals(k, nearestSpoke(a, n), "n " + n + " spoke " + k + " label at " + a);
         }
      }
   }

   @Test
   void aScriptedRotationOrReflectionKeepsTheClassicAngles() {
      List<Consumer<PolarCoord>> scripts = List.of(c -> c.rotate(30), c -> c.reflect(true));

      for(int i = 0; i < scripts.size(); i++) {
         VGraph turned = radar(5, false, true, null, scripts.get(i));
         VGraph classic = radar(5, false, false, null, scripts.get(i));
         List<DefaultAxis> a = spokesOf(turned);
         List<DefaultAxis> b = spokesOf(classic);

         assertFalse(((PolarCoord) turned.getCoordinate()).drawsClockwise(), "script " + i);

         for(int k = 0; k < 5; k++) {
            assertEquals(axisAngle(b.get(k)), axisAngle(a.get(k)), 1e-6,
                         "script " + i + " spoke " + k);
         }

         Point2D[] p = lines(turned).get(0).getTransformedPoints();
         Point2D[] q = lines(classic).get(0).getTransformedPoints();

         for(int k = 0; k < 5; k++) {
            assertEquals(q[k].getX(), p[k].getX(), 1e-6, "script " + i + " point " + k);
            assertEquals(q[k].getY(), p[k].getY(), 1e-6, "script " + i + " point " + k);
         }
      }
   }

   @Test
   void aClassicRadarKeepsTheClassicAngles() {
      for(boolean oneVar : new boolean[] { false, true }) {
         for(int n : COUNTS) {
            VGraph vgraph = classic(n, oneVar);
            Point2D c = centre(vgraph);
            List<DefaultAxis> spokes = spokesOf(vgraph);
            Point2D[] pts = lines(vgraph).get(0).getTransformedPoints();
            String what = kind(oneVar) + " n " + n;

            for(int k = 0; k < n; k++) {
               double expected = (k + 0.5) * 360 / n;

               assertEquals(0, diff(axisAngle(spokes.get(k)), expected), EPS,
                            what + " spoke " + k);
               assertEquals(0, diff(angle(c, pts[k]), expected), EPS, what + " point " + k);
            }
         }
      }
   }

   // the drawn angle of spoke k of n, clockwise from twelve o'clock
   private static double clockwise(int k, int n) {
      return 90 - 360.0 * k / n;
   }

   private static String kind(boolean oneVar) {
      return oneVar ? "one measure" : "measures";
   }

   private static int nearestSpoke(double angle, int n) {
      int best = -1;
      double bestDiff = Double.MAX_VALUE;

      for(int k = 0; k < n; k++) {
         double d = Math.abs(diff(angle, clockwise(k, n)));

         if(d < bestDiff) {
            bestDiff = d;
            best = k;
         }
      }

      return best;
   }

   // the direction a spoke axis is drawn in
   private static double axisAngle(Axis axis) {
      AffineTransform trans = axis.getScreenTransform();
      Point2D p0 = trans.transform(new Point2D.Double(0, 0), null);
      Point2D p1 = trans.transform(new Point2D.Double(100, 0), null);

      return angle(p0, p1);
   }

   // the plot centre, where the spokes start
   private static Point2D centre(VGraph vgraph) {
      return spokesOf(vgraph).get(0).getScreenTransform()
         .transform(new Point2D.Double(0, 0), null);
   }

   private static double angle(Point2D c, Point2D p) {
      return Math.toDegrees(Math.atan2(p.getY() - c.getY(), p.getX() - c.getX()));
   }

   // the signed difference a - b folded into [-180, 180)
   private static double diff(double a, double b) {
      return ((a - b) % 360 + 540) % 360 - 180;
   }

   // the end points of a shape's segments
   private static List<Point2D> vertices(Shape shape) {
      List<Point2D> points = new ArrayList<>();
      double[] pt = new double[6];

      for(PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
         int type = it.currentSegment(pt);

         switch(type) {
         case PathIterator.SEG_MOVETO, PathIterator.SEG_LINETO ->
            points.add(new Point2D.Double(pt[0], pt[1]));
         case PathIterator.SEG_QUADTO -> points.add(new Point2D.Double(pt[2], pt[3]));
         case PathIterator.SEG_CUBICTO -> points.add(new Point2D.Double(pt[4], pt[5]));
         default -> { }
         }
      }

      return points;
   }

   // the zero ring collapses to the centre and has no direction
   private static boolean atCentre(Point2D c, List<Point2D> points) {
      return points.stream().allMatch(p -> p.distance(c) < 0.5);
   }

   private static List<Integer> shown(DefaultAxis axis) {
      List<Integer> shown = new ArrayList<>();
      VLabel[] labels = axis.getLabels();

      for(int i = 0; labels != null && i < labels.length; i++) {
         if(labels[i].getZIndex() >= 0) {
            shown.add(i);
         }
      }

      return shown;
   }

   private static List<DefaultAxis> spokesOf(VGraph vgraph) {
      List<DefaultAxis> spokes = new ArrayList<>();

      for(Axis axis : vgraph.getCoordinate().getAxes(false)) {
         if(axis instanceof DefaultAxis a) {
            spokes.add(a);
         }
      }

      return spokes;
   }

   private static PolarAxis polarAxis(VGraph vgraph) {
      for(Axis axis : vgraph.getCoordinate().getAxes(false)) {
         if(axis instanceof PolarAxis polar) {
            return polar;
         }
      }

      throw new AssertionError("no polar axis");
   }

   private static List<LineVO> lines(VGraph vgraph) {
      List<LineVO> list = new ArrayList<>();

      for(VisualObject vo : GTool.getVOs(vgraph)) {
         if(vo instanceof LineVO line) {
            list.add(line);
         }
      }

      return list;
   }

   private static List<GridLine> spokeWebLines(VGraph vgraph) {
      return ((PolarCoord) vgraph.getCoordinate()).getWebLines().stream()
         .filter(l -> l.getAxis() instanceof DefaultAxis).toList();
   }

   private static GridLine outerWebLine(VGraph vgraph) {
      List<GridLine> outer = ((PolarCoord) vgraph.getCoordinate()).getWebLines().stream()
         .filter(l -> l.getAxis() instanceof PolarAxis).toList();

      assertEquals(1, outer.size(), "one outer ring");
      return outer.get(0);
   }

   private static VGraph radar(int n, boolean oneVar, boolean clockwise, double[] max,
                               Consumer<PolarCoord> script)
   {
      return radar(n, oneVar, clockwise, false, max, script);
   }

   // a 400x400 radar with the marked web, its first spoke turned to twelve when clockwise
   private static VGraph radar(int n, boolean oneVar, boolean clockwise, boolean area,
                               double[] max, Consumer<PolarCoord> script)
   {
      return plot(n, oneVar, area, max, polar -> {
         polar.setSpokeLabelRule(true);
         polar.setWebGrid(true);
         polar.setSidesFromSpokes(true);
         polar.setModernWeb(true);
         ((AbstractParallelCoord) polar.getCoordinate()).setEvenRings(true);
         polar.setClockwiseFromTop(clockwise);
         script.accept(polar);
      });
   }

   // a 400x400 radar as a classic radar is built
   private static VGraph classic(int n, boolean oneVar) {
      return plot(n, oneVar, false, null, polar -> { });
   }

   private static VGraph plot(int n, boolean oneVar, boolean area, double[] max,
                              Consumer<PolarCoord> setup)
   {
      EGraph graph = new EGraph();
      AbstractParallelCoord inner;
      DefaultDataSet data;

      if(oneVar) {
         Object[][] rows = new Object[n + 1][];
         rows[0] = new Object[] { "cat", "m" };

         for(int i = 0; i < n; i++) {
            rows[i + 1] = new Object[] { String.format("c%02d", i), 10.0 + 5 * i };
         }

         data = new DefaultDataSet(rows);
         LinearScale scale = new LinearScale("m");
         scale.getAxisSpec().setGridStyle(GraphConstants.THIN_LINE);
         GraphElement elem = area ? new AreaElement("cat", "m") : new LineElement("cat", "m");
         graph.addElement(elem);
         OneVarParallelCoord one = new OneVarParallelCoord("m", "cat", scale);
         one.init(data);
         inner = one;
      }
      else {
         String[] names = new String[n];
         Scale[] scales = new Scale[n];
         Object[] low = new Object[n];
         Object[] high = new Object[n];
         GraphElement elem = area ? new AreaElement() : new LineElement();

         for(int i = 0; i < n; i++) {
            double top = max == null ? 100 : max[i];
            names[i] = "m" + i;
            LinearScale scale = new LinearScale(names[i]);
            scale.setMin(0);
            scale.setMax(top);
            scale.getAxisSpec().setGridStyle(GraphConstants.THIN_LINE);
            scales[i] = scale;
            low[i] = top * (0.3 + 0.02 * i);
            high[i] = top * (0.6 + 0.02 * i);
            elem.addDim(names[i]);
            graph.setScale(names[i], scale);
         }

         graph.addElement(elem);
         data = new DefaultDataSet(new Object[][] { names, low, high });
         inner = new ParallelCoord(scales);
      }

      // the outer ring line a generated radar shows
      inner.getAxisLabelScale().getAxisSpec().setLineVisible(true);
      PolarCoord polar = new PolarCoord(inner);
      setup.accept(polar);
      graph.setCoordinate(polar);

      return Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, 400, 400);
   }
}
