/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.richtitle;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.TrendRun.Type.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Where a trend's points are drawn: a line and an area from the lowest to the highest value, bars
 * from zero, and a gap as a gap. The box is 100 by 20 px unless a test says otherwise.
 */
@Tag("core")
class TrendShapesTest {
   private static final Color INK = new Color(0x0490FF);
   private static final int W = 100;
   private static final int H = 20;
   // the room around a line without an end dot
   private static final double PAD = 1.5;
   private static final double N = Double.NaN;
   // half a dot, and the quarter pixel it is looked for in
   private static final double REACH = 1.76;

   @Test
   void aLineGoesFromTheLowestToTheHighestValue() {
      double[][] same = { { 0, 10, 5 }, { -30, -10, -20 }, { -10, 20, 5 } };

      for(double[] values : same) {
         Shape line = line(values);
         assertThrough(line, 0, 1);
         assertThrough(line, 1 / 2.0, 0);
         assertThrough(line, 1, 1 / 2.0);
         assertEquals(1, stretches(line).size(), "one line");
      }

      assertEquals(path(line(0, 10, 5)), path(line(-30, -10, -20)), "the same picture");
      assertThrough(line(10, 20), 0, 1);
      assertThrough(line(10, 20), 1, 0);
   }

   @Test
   void aGapPartsTheLineAndKeepsItsSlot() {
      Shape line = line(10, 20, N, 0, 40);
      assertThrough(line, 0, 3 / 4.0);
      assertThrough(line, 1 / 4.0, 1 / 2.0);
      assertThrough(line, 3 / 4.0, 1);
      assertThrough(line, 1, 0);
      assertStretches(line, new double[][] { { 0, 1 / 4.0 }, { 3 / 4.0, 1 } });
   }

   @Test
   void aValueBetweenGapsIsADot() {
      Shape line = line(10, N, 20, 30);
      assertDisc(line, 0, 1);
      assertThrough(line, 2 / 3.0, 1 / 2.0);
      assertStretches(line, new double[][] { { 0, 0 }, { 2 / 3.0, 1 } });

      line = line(10, N, 40, N, 20, 30);
      assertDisc(line, 2 / 5.0, 0);
      assertThrough(line, 4 / 5.0, 2 / 3.0);
      assertThrough(line, 1, 1 / 3.0);
      assertStretches(line, new double[][] { { 0, 0 }, { 2 / 5.0, 2 / 5.0 }, { 4 / 5.0, 1 } });

      line = line(10, N, 20);
      assertDisc(line, 0, 1);
      assertDisc(line, 1, 0);
      assertStretches(line, new double[][] { { 0, 0 }, { 1, 1 } });
   }

   @Test
   void gapsAtTheEndsStayEmpty() {
      Shape line = line(N, 10, 30, N);
      assertThrough(line, 1 / 3.0, 1);
      assertThrough(line, 2 / 3.0, 0);
      assertStretches(line, new double[][] { { 1 / 3.0, 2 / 3.0 } });
   }

   @Test
   void aNumberThatIsNotFiniteIsAGap() {
      double[][] at = { { N, 10, 20, 30 }, { 10, N, 20, 30 }, { 10, 20, 30, N } };

      for(double bad : new double[] { Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
         for(double[] values : at) {
            for(TrendRun.Type type : TrendRun.Type.values()) {
               double[] other = Arrays.stream(values).map(v -> Double.isNaN(v) ? bad : v).toArray();
               assertEquals(paths(shapes(type, true, W, H, 1, values)),
                            paths(shapes(type, true, W, H, 1, other)));
            }
         }
      }
   }

   @Test
   void fewerThanTwoValuesDrawNothing() {
      for(TrendRun.Type type : TrendRun.Type.values()) {
         for(double[] values : new double[][] { {}, { 5 }, { N, N, N }, { N, 5, N } }) {
            assertEquals(List.of(), shapes(type, true, W, H, 1, values));
         }

         assertEquals(List.of(), TrendShapes.of(spec(type, true, H, 1, 1, 2), 0, INK));
         assertEquals(type == LINE ? 1 : type == AREA ? 2 : 1,
                      shapes(type, false, W, H, 1, 10, 20).size());
      }
   }

   @Test
   void equalValuesAreALevelLineHalfwayUp() {
      for(double value : new double[] { 7, 0, -7 }) {
         Rectangle2D bounds = line(value, value, value).getBounds2D();
         assertEquals(H / 2.0, bounds.getCenterY(), 0.01);
         assertEquals(1.5, bounds.getHeight(), 0.02);
         assertEquals(W - 2 * PAD + 1.5, bounds.getWidth(), 0.02);
      }
   }

   @Test
   void anAreaIsFilledDownToTheBox() {
      for(double[] values : new double[][] { { 0, 10, 5 }, { -30, -10, -20 } }) {
         List<ResolvedShape> shapes = shapes(AREA, false, W, H, 1, values);
         assertEquals(2, shapes.size());
         assertEquals(new Color(0x04, 0x90, 0xFF, 38), shapes.get(0).color(), "15 %");
         assertEquals(INK, shapes.get(1).color());
         Shape area = shapes.get(0).shape();
         assertEquals(path(line(values)), shapes.get(1).getPath(), "the line of the same points");

         // the upper edge is the line's middle
         for(double f = 0.05; f < 1; f += 0.05) {
            double x = PAD + f * (W - 2 * PAD);
            double top = f < 0.5 ? 1 - 2 * f : f - 0.5;
            double y = PAD + top * (H - 2 * PAD);
            assertTrue(area.contains(x, y + 0.2) && !area.contains(x, y - 0.2), "at " + x);
            assertTrue(area.contains(x, H - 0.01), "down to the bottom at " + x);
         }
      }
   }

   @Test
   void anAreaHasOnePieceForEachStretch() {
      Shape area = shapes(AREA, false, W, H, 1, 10, 20, N, 0, 40, N, 30).get(0).shape();
      assertEquals(2, paths(List.of(ResolvedShape.of(area, INK))).get(0).split("M").length - 1,
                   "none for the lone value");
      double step = (W - 2 * PAD) / 6;
      assertFalse(area.intersects(PAD + step + 0.1, 0, 2 * step - 0.2, H), "nothing in the gap");
      assertEquals(1, shapes(AREA, false, W, H, 1, 10, N, 20).size(), "dots only, no area");
   }

   @Test
   void theEndDotMarksTheLastValueAndStaysInTheBox() {
      double[][] sets = { { 0, 10, 5 }, { N, 10, 30, N }, { 10, 30, N }, { 30, 20, 10 } };
      double[][] at = { { 1, 1 / 2.0 }, { 2 / 3.0, 0 }, { 1 / 2.0, 0 }, { 1, 1 } };

      for(TrendRun.Type type : new TrendRun.Type[] { LINE, AREA }) {
         for(int i = 0; i < sets.length; i++) {
            List<ResolvedShape> shapes = shapes(type, true, W, H, 1, sets[i]);
            Rectangle2D dot = shapes.get(shapes.size() - 1).shape().getBounds2D();
            assertEquals(type == LINE ? 2 : 3, shapes.size());
            assertEquals(5, dot.getWidth(), 0.02);
            assertEquals(2.5 + at[i][0] * (W - 5), dot.getCenterX(), 0.02);
            assertEquals(2.5 + at[i][1] * (H - 5), dot.getCenterY(), 0.02);
            assertInBox(shapes, W, H);
         }
      }

      assertEquals(1, shapes(BARS, true, W, H, 1, 1, 2, 3).size(), "none on bars");
   }

   @Test
   void barsStandOnZero() {
      assertBars(new double[][] { { 20 - 20 / 3.0, 20 }, { 20 - 40 / 3.0, 20 }, { 0, 20 } },
                 bars(10, 20, 30));
      assertBars(new double[][] { { 0, 20 }, { 0, 20 / 3.0 }, { 0, 40 / 3.0 } },
                 bars(-30, -10, -20));
      // the common line is on a whole pixel
      assertBars(new double[][] { { 13, 20 }, { 0, 13 } }, bars(-10, 20));
      assertBars(new double[][] { { 0, 20 }, { 0, 20 } }, bars(7, 7));
      assertBars(new double[][] { { 0, 20 }, { 0, 20 } }, bars(-7, -7));
   }

   @Test
   void aZeroIsAPixelAndAGapIsNothing() {
      assertBars(new double[][] { { 10, 20 }, { 19, 20 }, { 0, 20 } }, bars(10, 0, 20));
      assertBars(new double[][] { { 19, 20 }, { 19, 20 } }, bars(0, 0));
      assertBars(new double[][] { { 0, 10 }, { 0, 1 }, { 0, 20 } }, bars(-10, 0, -20));
      assertEquals(3, bars(10, N, 20, 30).size());
   }

   // a small value shows on its own side of zero, whatever the others leave it
   @Test
   void theSmallestBarKeepsItsDirection() {
      assertBars(new double[][] { { 0, 1 }, { 1, 20 } }, bars(1e-9, -5));
      assertBars(new double[][] { { 19, 20 }, { 0, 19 } }, bars(-1e-9, 5));
      List<Rectangle2D> bars = bars(-10, 20, 1e-9, -1e-9);
      assertEquals(13, bars.get(2).getMaxY());
      assertEquals(13, bars.get(3).getMinY());
   }

   @Test
   void barsAreCentredInTheirSlots() {
      List<Rectangle2D> bars = bars(10, N, 20, 30);
      assertEquals(List.of(12.5, 62.5, 87.5),
                   bars.stream().map(Rectangle2D::getCenterX).map(x -> Math.rint(x * 2) / 2)
                      .toList());

      for(int count = 2; count <= W / 2; count++) {
         double slot = (double) W / count;
         bars = bars(new Random(1).doubles(count, 1, 9).toArray());
         assertEquals(count, bars.size());
         double width = bars.get(0).getWidth();

         for(int i = 0; i < count; i++) {
            Rectangle2D bar = bars.get(i);
            String name = count + " bars, bar " + i;
            assertEquals((i + 0.5) * slot, bar.getCenterX(), 0.51, name);
            assertEquals(width, bar.getWidth(), name);
            assertEquals(Math.rint(bar.getX()), bar.getX(), name);
            assertTrue(width >= 1 && bar.getX() >= 0 && bar.getMaxX() <= W, name);
            assertTrue(i == 0 || bar.getX() - bars.get(i - 1).getMaxX() >= 1, name + " touches");
         }
      }
   }

   @Test
   void hugeAndTinyValuesKeepTheirPlaces() {
      Shape line = line(-1.7e308, 0, 1.7e308);
      assertThrough(line, 0, 1);
      assertThrough(line, 1 / 2.0, 1 / 2.0);
      assertThrough(line, 1, 0);
      line = line(1, 1e12, 2);
      assertThrough(line, 0, 1);
      assertThrough(line, 1 / 2.0, 0, 2);
      assertThrough(line, 1, 1);

      for(double[] pair : new double[][] { { 1e15, 1e15 + 1 }, { 1e-300, 2e-300 },
                                           { 0, Double.MIN_VALUE } })
      {
         assertThrough(line(pair), 0, 1);
         assertThrough(line(pair), 1, 0);
      }
   }

   // random values, gaps and boxes; a path that isn't finite or cubic would throw
   @Test
   void nothingLeavesTheBox() {
      Random random = new Random(7);

      for(int i = 0; i < 6000; i++) {
         double scale = new double[] { 1, 1.5, 2, 0.5 }[i % 4];
         int w = (int) Math.ceil((24 + random.nextInt(200)) * scale);
         int h = (int) Math.ceil((12 + random.nextInt(60)) * scale);
         double[] values = random.doubles(2 + random.nextInt(40), -5, 5)
            .map(v -> random.nextInt(5) == 0 ? N : random.nextInt(9) == 0 ? 0 : v).toArray();

         for(TrendRun.Type type : TrendRun.Type.values()) {
            assertInBox(shapes(type, i % 3 == 0, w, h, (float) scale, values), w, h);
         }
      }
   }

   @Test
   void manyPointsKeepTheirExtremes() {
      for(int count : new int[] { 366, 5000 }) {
         double[] values = new double[count];
         Arrays.setAll(values, i -> Math.sin(i));
         values[count / 3] = 500;
         values[count / 2] = -500;

         for(TrendRun.Type type : TrendRun.Type.values()) {
            List<ResolvedShape> shapes = shapes(type, true, 60, H, 1, values);
            assertInBox(shapes, 60, H);
            Rectangle2D ink = shapes.get(type == AREA ? 1 : 0).shape().getBounds2D();
            // a line keeps clear of the box for its end dot
            double room = type == BARS ? 0 : 2.5;
            assertEquals(room, ink.getMinY(), 1, type + " " + count);
            assertEquals(H - room, ink.getMaxY(), 1, type + " " + count);
         }
      }
   }

   @Test
   void theLineAndTheDotFollowTheScale() {
      List<ResolvedShape> shapes = shapes(LINE, true, 200, 40, 2, 5, 5);
      assertEquals(3, shapes.get(0).shape().getBounds2D().getHeight(), 0.02);
      assertEquals(10, shapes.get(1).shape().getBounds2D().getHeight(), 0.02);
      assertInBox(shapes, 200, 40);
   }

   private static List<ResolvedShape> shapes(TrendRun.Type type, boolean endDot, int w, int h,
                                             float scale, double... values)
   {
      return TrendShapes.of(spec(type, endDot, h, scale, values), w, INK);
   }

   private static TrendSpec spec(TrendRun.Type type, boolean endDot, int h, float scale,
                                 double... values)
   {
      return new TrendSpec(new TrendPoints(Arrays.stream(values).boxed().toList(), null), type,
                           endDot, 0, 40, h, scale);
   }

   private static Shape line(double... values) {
      List<ResolvedShape> shapes = shapes(LINE, false, W, H, 1, values);
      assertEquals(1, shapes.size());
      assertInBox(shapes, W, H);
      return shapes.get(0).shape();
   }

   // each bar's box
   private static List<Rectangle2D> bars(double... values) {
      List<ResolvedShape> shapes = shapes(BARS, false, W, H, 1, values);
      assertEquals(1, shapes.size());
      assertEquals(INK, shapes.get(0).color());
      List<Rectangle2D> bars = new ArrayList<>();
      double[] c = new double[6];

      for(PathIterator iter = shapes.get(0).shape().getPathIterator(null); !iter.isDone();
          iter.next())
      {
         int type = iter.currentSegment(c);

         if(type == PathIterator.SEG_MOVETO) {
            bars.add(new Rectangle2D.Double(c[0], c[1], 0, 0));
         }
         else if(type == PathIterator.SEG_LINETO) {
            bars.get(bars.size() - 1).add(c[0], c[1]);
         }
      }

      return bars;
   }

   // the top and bottom of each bar
   private static void assertBars(double[][] expected, List<Rectangle2D> bars) {
      assertEquals(expected.length, bars.size());

      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i][0], bars.get(i).getMinY(), 0.01, "top of bar " + i);
         assertEquals(expected[i][1], bars.get(i).getMaxY(), 0.01, "bottom of bar " + i);
      }
   }

   private static void assertThrough(Shape line, double fx, double fy) {
      assertThrough(line, fx, fy, 0.5);
   }

   // the middle of the ink at a point's place, which is a part of the drawing area
   private static void assertThrough(Shape line, double fx, double fy, double tolerance) {
      double x = PAD + fx * (W - 2 * PAD);
      double top = Double.NaN;
      double bottom = Double.NaN;

      for(double y = 0; y <= H; y += 0.05) {
         if(line.contains(x, y)) {
            top = Double.isNaN(top) ? y : top;
            bottom = y;
         }
      }

      assertEquals(PAD + fy * (H - 2 * PAD), (top + bottom) / 2, tolerance, "at x " + x);
   }

   private static void assertDisc(Shape line, double fx, double fy) {
      Point2D centre = new Point2D.Double(PAD + fx * (W - 2 * PAD), PAD + fy * (H - 2 * PAD));

      for(int angle = 0; angle < 360; angle += 45) {
         double x = Math.cos(Math.toRadians(angle));
         double y = Math.sin(Math.toRadians(angle));
         assertTrue(line.contains(centre.getX() + 1.4 * x, centre.getY() + 1.4 * y));
         assertFalse(line.contains(centre.getX() + 1.6 * x, centre.getY() + 1.6 * y));
      }
   }

   // the parts of the width with ink, by their first and last point
   private static void assertStretches(Shape line, double[][] parts) {
      List<double[]> found = stretches(line);
      assertEquals(parts.length, found.size());

      for(int i = 0; i < parts.length; i++) {
         assertEquals(PAD + parts[i][0] * (W - 2 * PAD), found.get(i)[0], REACH);
         assertEquals(PAD + parts[i][1] * (W - 2 * PAD), found.get(i)[1], REACH);
      }
   }

   private static List<double[]> stretches(Shape line) {
      List<double[]> found = new ArrayList<>();
      boolean open = false;

      for(double x = 0; x < W; x += 0.25) {
         boolean ink = line.intersects(x, 0, 0.25, H);

         if(ink && !open) {
            found.add(new double[] { x, x });
         }

         if(ink) {
            found.get(found.size() - 1)[1] = x + 0.25;
         }

         open = ink;
      }

      return found;
   }

   private static void assertInBox(List<ResolvedShape> shapes, int w, int h) {
      for(ResolvedShape shape : shapes) {
         Rectangle2D b = shape.shape().getBounds2D();
         assertTrue(b.getMinX() >= 0 && b.getMinY() >= 0 && b.getMaxX() <= w && b.getMaxY() <= h,
                    b + " in " + w + " x " + h);
      }
   }

   private static String path(Shape shape) {
      return SymbolShape.svgPath(shape);
   }

   private static List<String> paths(List<ResolvedShape> shapes) {
      return shapes.stream().map(ResolvedShape::getPath).toList();
   }
}
