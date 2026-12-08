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
package inetsoft.graph.aesthetic;

import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83518: the Left Tilt, Right Tilt, Grid and Orientation frames draw upright patterns in a
 * modern chart. Every expected value is from the issue (sections 3.2, 3.3, 3.5, 3.9 and 4, named
 * A1 to A19 below), not from the code under test.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LinearTextureModernTest {
   private static final double THIRD = 1.0 / 3;
   private static final double TWO_THIRDS = 2.0 / 3;

   private static LeftTiltTextureFrame left() {
      LeftTiltTextureFrame frame = new LeftTiltTextureFrame();
      frame.setModernPatterns(true);
      return frame;
   }

   private static RightTiltTextureFrame right() {
      RightTiltTextureFrame frame = new RightTiltTextureFrame();
      frame.setModernPatterns(true);
      return frame;
   }

   private static GridTextureFrame grid() {
      GridTextureFrame frame = new GridTextureFrame();
      frame.setModernPatterns(true);
      return frame;
   }

   private static OrientationTextureFrame orientation() {
      OrientationTextureFrame frame = new OrientationTextureFrame();
      frame.setModernPatterns(true);
      return frame;
   }

   private static int[] periods(LinearTextureFrame frame, double... ratios) {
      int[] periods = new int[ratios.length];

      for(int i = 0; i < ratios.length; i++) {
         periods[i] = frame.getTexture(ratios[i]).getPeriod();
      }

      return periods;
   }

   private static double[] twelfths() {
      double[] r = new double[13];

      for(int k = 0; k <= 12; k++) {
         r[k] = k / 12.0;
      }

      return r;
   }

   // --------------------------------------------------------------- periods (A4)

   @Test
   @DisplayName("A4 Left Tilt and Right Tilt periods: 12, 6, 4, 3 at r = 0, 1/3, 2/3, 1")
   void linePeriods() {
      assertArrayEquals(new int[] { 12, 6, 4, 3 },
                        periods(left(), 0, THIRD, TWO_THIRDS, 1));
      assertArrayEquals(new int[] { 12, 6, 4, 3 },
                        periods(right(), 0, THIRD, TWO_THIRDS, 1));
   }

   @Test
   @DisplayName("A4 Left Tilt periods at r = k/12, and 8 distinct levels")
   void linePeriodsTwelfths() {
      assertArrayEquals(new int[] { 12, 10, 8, 7, 6, 5, 5, 4, 4, 4, 3, 3, 3 },
                        periods(left(), twelfths()));
      assertEquals(8, java.util.Arrays.stream(periods(left(), twelfths())).distinct().count());
   }

   @Test
   @DisplayName("A4 Grid periods: 14, 8, 5, 4 at r = 0, 1/3, 2/3, 1; k/12 list; 9 distinct levels")
   void gridPeriods() {
      assertArrayEquals(new int[] { 14, 8, 5, 4 }, periods(grid(), 0, THIRD, TWO_THIRDS, 1));
      assertArrayEquals(new int[] { 14, 12, 10, 9, 8, 7, 6, 6, 5, 5, 5, 4, 4 },
                        periods(grid(), twelfths()));
      assertEquals(9, java.util.Arrays.stream(periods(grid(), twelfths())).distinct().count());
   }

   @Test
   @DisplayName("A4 N1 round half up: r = 0.2 gives 8 for lines (12 / 1.6 = 7.5)")
   void roundHalfUp() {
      assertEquals(8, left().getTexture(0.2).getPeriod());
   }

   // -------------------------------------------------- centre-line table (A4)

   private static int[] offsets(int w, int period) {
      return GTexture.lineOffsets(w - 1, period);
   }

   private static int[] range(int from, int to, int step) {
      List<Integer> list = new ArrayList<>();

      for(int d = from; d <= to; d += step) {
         list.add(d);
      }

      return list.stream().mapToInt(Integer::intValue).toArray();
   }

   @Test
   @DisplayName("A4 worked table of 3.2, lines, low / mid / high = p 12 / 6 / 3, W = 6, 10, 11, 20, 40")
   void centreLineTableLines() {
      assertArrayEquals(new int[] { 2 }, offsets(6, 12));
      assertArrayEquals(new int[] { 2 }, offsets(6, 6));
      assertArrayEquals(new int[] { 2 }, offsets(6, 3));
      assertArrayEquals(new int[] { 4 }, offsets(10, 12));
      assertArrayEquals(new int[] { 4 }, offsets(10, 6));
      assertArrayEquals(new int[] { 4 }, offsets(10, 3));
      assertArrayEquals(new int[] { 4 }, offsets(11, 12));
      assertArrayEquals(new int[] { 4 }, offsets(11, 6));
      assertArrayEquals(new int[] { 4, 7 }, offsets(11, 3));
      assertArrayEquals(new int[] { 9 }, offsets(20, 12));
      assertArrayEquals(new int[] { 3, 9, 15 }, offsets(20, 6));
      assertArrayEquals(new int[] { 3, 6, 9, 12, 15 }, offsets(20, 3));
      assertArrayEquals(new int[] { 7, 19, 31 }, offsets(40, 12));
      assertArrayEquals(new int[] { 7, 13, 19, 25, 31 }, offsets(40, 6));
      assertArrayEquals(range(4, 34, 3), offsets(40, 3));
      assertEquals(11, offsets(40, 3).length);
   }

   @Test
   @DisplayName("A4 worked table of 3.2, Grid, low / mid / high = p 14 / 8 / 4")
   void centreLineTableGrid() {
      assertArrayEquals(new int[] { 2 }, offsets(6, 14));
      assertArrayEquals(new int[] { 2 }, offsets(6, 8));
      assertArrayEquals(new int[] { 2 }, offsets(6, 4));
      assertArrayEquals(new int[] { 4 }, offsets(10, 14));
      assertArrayEquals(new int[] { 4 }, offsets(10, 8));
      assertArrayEquals(new int[] { 4 }, offsets(10, 4));
      assertArrayEquals(new int[] { 4 }, offsets(11, 14));
      assertArrayEquals(new int[] { 4 }, offsets(11, 8));
      assertArrayEquals(new int[] { 4 }, offsets(11, 4));
      assertArrayEquals(new int[] { 9 }, offsets(20, 14));
      assertArrayEquals(new int[] { 9 }, offsets(20, 8));
      assertArrayEquals(new int[] { 5, 9, 13 }, offsets(20, 4));
      assertArrayEquals(new int[] { 5, 19, 33 }, offsets(40, 14));
      assertArrayEquals(new int[] { 3, 11, 19, 27, 35 }, offsets(40, 8));
      assertArrayEquals(range(3, 35, 4), offsets(40, 4));
      assertEquals(9, offsets(40, 4).length);
   }

   @Test
   @DisplayName("A5 W <= 3 is outline only, W = 4 is one line 1 px from each stroke edge")
   void smallMarks() {
      for(int w = 0; w <= 3; w++) {
         for(int p : new int[] { 3, 6, 12, 14 }) {
            assertEquals(0, offsets(w, p).length, "W " + w + " p " + p);
         }
      }

      // n = 3: c = 1, in 0..2: one px from the stroke edge on both sides
      for(int p : new int[] { 3, 6, 12, 14 }) {
         assertArrayEquals(new int[] { 1 }, offsets(4, p), "p " + p);
      }
   }

   @Test
   @DisplayName("A4 line count steps with the width: p = 12 gives 1 line up to W 28, 2 at 29, 3 at 30")
   void lineCountSteps() {
      assertEquals(1, offsets(28, 12).length);
      assertEquals(2, offsets(29, 12).length);
      assertEquals(3, offsets(30, 12).length);
      assertEquals(1, offsets(16, 6).length);
      assertEquals(2, offsets(17, 6).length);
      assertEquals(3, offsets(18, 6).length);
      assertEquals(1, offsets(10, 3).length);
      assertEquals(2, offsets(11, 3).length);
      assertEquals(3, offsets(12, 3).length);
   }

   // --------------------------------------------------------- Orientation (A6)

   @Test
   @DisplayName("A6 Orientation returns the five built-in modern tiles by identity for index 0..4")
   void orientationIdentity() {
      GTexture[] expected = {
         GTexture.modernOf(GTexture.PATTERN_8), GTexture.modernOf(GTexture.PATTERN_6),
         GTexture.modernOf(GTexture.PATTERN_16), GTexture.modernOf(GTexture.PATTERN_11),
         GTexture.modernOf(GTexture.PATTERN_3) };
      int[] ids = { 8, 6, 16, 11, 3 };
      OrientationTextureFrame frame = orientation();
      double[] ratios = { 0, 0.25, 0.5, 0.75, 1 };

      for(int i = 0; i < 5; i++) {
         GTexture t = frame.getTexture(ratios[i]);
         assertSame(expected[i], t, "index " + i);
         assertEquals(ids[i], GTexture.getPatternIndex(t));
      }
   }

   @Test
   @DisplayName("A6 Orientation index lists: 0,1,3,4 for 4 entries; 0,0,1,1,1,2,2,2,3,3,3,4,4 for k/12")
   void orientationIndexLists() {
      OrientationTextureFrame frame = orientation();
      int[] ids = { 8, 6, 16, 11, 3 };

      double[] four = { 0, THIRD, TWO_THIRDS, 1 };
      int[] fourIdx = { 0, 1, 3, 4 };

      for(int i = 0; i < four.length; i++) {
         assertEquals(ids[fourIdx[i]], GTexture.getPatternIndex(frame.getTexture(four[i])));
      }

      int[] twelfthIdx = { 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 4 };
      double[] t = twelfths();

      for(int i = 0; i < t.length; i++) {
         assertEquals(ids[twelfthIdx[i]], GTexture.getPatternIndex(frame.getTexture(t[i])),
                      "k/12, k " + i);
      }

      // six entries: plus, rings, diamonds, diamonds, squares, checker
      int[] sixIdx = { 0, 1, 2, 2, 3, 4 };

      for(int i = 0; i < 6; i++) {
         assertEquals(ids[sixIdx[i]], GTexture.getPatternIndex(frame.getTexture(i / 5.0)),
                      "6 entries, " + i);
      }
   }

   @Test
   @DisplayName("A6 Orientation edges: 1/8 gives RINGS, and a tiny step either side of 1/8, 3/8, 5/8, 7/8")
   void orientationEdges() {
      OrientationTextureFrame frame = orientation();
      int[] ids = { 8, 6, 16, 11, 3 };
      double[] edges = { 0.125, 0.375, 0.625, 0.875 };

      for(int i = 0; i < edges.length; i++) {
         assertEquals(ids[i], GTexture.getPatternIndex(frame.getTexture(edges[i] - 1e-9)));
         assertEquals(ids[i + 1], GTexture.getPatternIndex(frame.getTexture(edges[i])),
                      "at the edge " + edges[i]);
         assertEquals(ids[i + 1], GTexture.getPatternIndex(frame.getTexture(edges[i] + 1e-9)));
      }
   }

   // --------------------------------------------------------------- guard (A8)

   private static LinearTextureFrame onScale(LinearTextureFrame frame, double min, double max) {
      frame.setScale(new LinearScale(min, max));
      frame.setModernPatterns(true);
      return frame;
   }

   @Test
   @DisplayName("A8 max = min gives r = 1, also for a value below min; no NaN reaches a tile choice")
   void zeroRange() {
      LinearTextureFrame[] frames = {
         new LeftTiltTextureFrame(), new RightTiltTextureFrame(), new GridTextureFrame(),
         new OrientationTextureFrame() };

      for(LinearTextureFrame frame : frames) {
         onScale(frame, 50, 50);
         GTexture top = frame.getTexture(1.0);
         assertEquals(top, frame.getTexture((Object) 50), frame.getClass().getSimpleName());
         assertEquals(top, frame.getTexture((Object) 10), "v < min with max = min");
         assertEquals(top, frame.getTexture((Object) 90));
         assertEquals(top, frame.getTexture(Double.NaN), "NaN from the scale");
      }

      assertEquals(3, ((LinearTextureFrame) onScale(new LeftTiltTextureFrame(), 50, 50))
         .getTexture((Object) 50).getPeriod());
      assertSame(GTexture.modernOf(GTexture.PATTERN_3),
                 onScale(new OrientationTextureFrame(), 50, 50).getTexture((Object) 50));
   }

   @Test
   @DisplayName("A8 a null or NaN value returns no texture (solid colour)")
   void nullAndNan() {
      LinearTextureFrame frame = onScale(new GridTextureFrame(), 0, 100);
      assertNull(frame.getTexture((Object) null));
      assertNull(frame.getTexture((Object) Double.NaN));
   }

   // ----------------------------------------- generated tile (A9), compat, classic (A10)

   @Test
   @DisplayName("A9 a generated tile's equality, hash and text form differ by kind and period")
   void generatedTileIdentity() {
      GTexture a = GTexture.generated(GTexture.Kind.LEFT_TILT, 6, 2);
      GTexture b = GTexture.generated(GTexture.Kind.LEFT_TILT, 6, 2);
      GTexture otherPeriod = GTexture.generated(GTexture.Kind.LEFT_TILT, 5, 2);
      GTexture otherKind = GTexture.generated(GTexture.Kind.RIGHT_TILT, 6, 2);
      GTexture otherLines = GTexture.generated(GTexture.Kind.LEFT_TILT, 6, 3);

      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
      assertNotEquals(a, otherPeriod);
      assertNotEquals(a, otherKind);
      assertNotEquals(a, otherLines);
      assertNotEquals(a.toString(), otherPeriod.toString());
      assertNotEquals(a.toString(), otherKind.toString());
      assertFalse(a.toString().contains("[], [], []"));
      assertNotEquals(a, new GTexture());
      assertNotEquals(new GTexture(), a);
      assertEquals(GTexture.Kind.LEFT_TILT, a.getKind());
      assertEquals(GTexture.Kind.NONE, GTexture.PATTERN_3.getKind());
      assertEquals(GTexture.Kind.NONE, new GTexture().getKind());
      // a script reading line gap or width on a generated tile gets 1 and 0
      assertEquals(1, a.getLineGap());
      assertEquals(0, a.getLineWidth());
   }

   @Test
   @DisplayName("A9 the singleton lookups never return a generated tile")
   void singletonLookups() {
      GTexture t = GTexture.generated(GTexture.Kind.GRID, 8, 2);
      assertEquals(-1, GTexture.getPatternIndex(t));
      assertSame(t, GTexture.modernOf(t));
      assertNull(GTexture.legacyOf(t));
   }

   @Test
   @DisplayName("A9 old serialised GTextures, written before the generated tile existed, still read")
   void oldSerialisation() throws Exception {
      try(InputStream in = getClass().getResourceAsStream("gtexture-pre83518.ser");
          ObjectInputStream oin = new ObjectInputStream(in))
      {
         GTexture first = (GTexture) oin.readObject();
         GTexture second = (GTexture) oin.readObject();
         GTexture builtIn = (GTexture) oin.readObject();
         GTexture modern = (GTexture) oin.readObject();

         assertEquals(new GTexture(5, 3 * Math.PI / 4, 1), first);
         assertEquals(GTexture.Kind.NONE, first.getKind());
         assertEquals(0, first.getPeriod());
         assertEquals(0, first.getSwatchLines());
         assertEquals(5, first.getLineGap());
         assertEquals(new GTexture(7, Math.PI / 4, 2), second);
         assertEquals(GTexture.PATTERN_8, builtIn);
         assertEquals(GTexture.modernOf(GTexture.PATTERN_3), modern);
      }
   }

   @Test
   @DisplayName("A10 flag off: the four frames return today's gap, width and rotation exactly")
   void classicOutputUnchanged() {
      for(double r : new double[] { 0, 0.1, THIRD, 0.5, TWO_THIRDS, 1 }) {
         int gap = (int) (2 + 10 * (1 - r));
         LeftTiltTextureFrame lt = new LeftTiltTextureFrame();
         RightTiltTextureFrame rt = new RightTiltTextureFrame();
         GridTextureFrame g = new GridTextureFrame();
         OrientationTextureFrame o = new OrientationTextureFrame();

         assertEquals(new GTexture(gap, 3 * Math.PI / 4, 1), lt.getTexture(r));
         assertEquals(new GTexture(gap, Math.PI / 4, 1), rt.getTexture(r));
         assertEquals(new GTexture(gap, Math.PI / 4, 2), g.getTexture(r));
         assertEquals(new GTexture(3, -0.5 * r * Math.PI, 1), o.getTexture(r));
         assertEquals(GTexture.Kind.NONE, lt.getTexture(r).getKind());
         assertEquals(gap, lt.getTexture(r).getLineGap());
         assertEquals(1, lt.getTexture(r).getLineWidth());
      }
   }

   @Test
   @DisplayName("A11 a 3D frame keeps today's stripes even with the modern flag on")
   void threeDKeepsStripes() {
      LinearTextureFrame[] frames = { left(), right(), grid(), orientation() };

      for(LinearTextureFrame frame : frames) {
         frame.setThreeD(true);
         GTexture t = frame.getTexture(THIRD);
         assertEquals(GTexture.Kind.NONE, t.getKind(), frame.getClass().getSimpleName());
         assertEquals(-1, GTexture.getPatternIndex(t));
      }

      LeftTiltTextureFrame lt = left();
      lt.setThreeD(true);
      assertEquals(new GTexture((int) (2 + 10 * (1 - THIRD)), 3 * Math.PI / 4, 1),
                   lt.getTexture(THIRD));
   }

   // ------------------------------------------------ stacked measures (A17)

   @Test
   @DisplayName("A17 stacked measures: each measure uses its own scale, the flag reaches the delegates, including a frame set after it")
   void stackedMeasures() {
      LeftTiltTextureFrame m1 = new LeftTiltTextureFrame();
      m1.setField("m1");
      m1.setScale(new LinearScale(0, 100));
      LeftTiltTextureFrame m2 = new LeftTiltTextureFrame();
      m2.setField("m2");
      m2.setScale(new LinearScale(0, 1000));
      LeftTiltTextureFrame fallback = new LeftTiltTextureFrame();
      StackedMeasuresTextureFrame stacked = new StackedMeasuresTextureFrame(fallback);

      stacked.setFrame("m1", m1);
      stacked.setModernPatterns(true);
      // set after the flag
      stacked.setFrame("m2", m2);

      assertTrue(m1.isModernPatterns());
      assertTrue(m2.isModernPatterns());
      assertTrue(fallback.isModernPatterns());

      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "m1", "m2" }, { 100, 100 } });
      // 100 is the top of the first scale (r = 1, p = 3) but a tenth of the second (r = 0.1)
      GTexture a = stacked.getTexture(data, "m1", 0);
      GTexture b = stacked.getTexture(data, "m2", 0);
      assertEquals(3, a.getPeriod());
      assertEquals(m2.getTexture(0.1).getPeriod(), b.getPeriod());
      assertNotEquals(a, b);

      stacked.setThreeD(true);
      assertTrue(m1.isThreeD() && m2.isThreeD() && fallback.isThreeD());
      assertEquals(GTexture.Kind.NONE, stacked.getTexture(data, "m1", 0).getKind());
   }

   // ------------------------------------------------------------ painting (A1 to A3, A7)

   private static final int SCALE = 2;

   /** Paint at 2x (a line on a whole pixel offset is whole device pixels) in black. */
   private static BufferedImage paint(GTexture texture, Shape shape, boolean swatch) {
      BufferedImage img = new BufferedImage(120 * SCALE, 120 * SCALE, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.scale(SCALE, SCALE);
      g.setColor(Color.black);

      if(swatch) {
         texture.paintSwatch(g, shape);
      }
      else {
         texture.paint(g, shape);
      }

      g.dispose();
      return img;
   }

   /**
    * Paint the way the chart does: the graphics is flipped in y (VGraph, GDefaults.FLIPY), so the
    * shape's largest y is the screen top. The picture is the screen: the shape (x, y) shows at
    * screen y = 120 - y.
    */
   private static BufferedImage paintFlipped(GTexture texture, Shape shape, boolean swatch) {
      BufferedImage img = new BufferedImage(120 * SCALE, 120 * SCALE, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.scale(SCALE, SCALE);
      g.translate(0, 120);
      g.scale(1, -1);
      g.setColor(Color.black);

      if(swatch) {
         texture.paintSwatch(g, shape);
      }
      else {
         texture.paint(g, shape);
      }

      g.dispose();
      return img;
   }

   private static boolean dark(BufferedImage img, double x, double y) {
      int px = (int) Math.floor(x * SCALE);
      int py = (int) Math.floor(y * SCALE);
      int argb = img.getRGB(px, py);
      return (argb >>> 24) > 200 && (argb & 0xff) < 100 && ((argb >> 8) & 0xff) < 100;
   }

   /** The centres (user units) of the dark runs along a vertical scan at x. */
   private static List<Double> horizontalLines(BufferedImage img, double x) {
      List<Double> centres = new ArrayList<>();
      int start = -1;

      for(int py = 0; py <= img.getHeight(); py++) {
         boolean d = py < img.getHeight() && dark(img, x, py / (double) SCALE);

         if(d && start < 0) {
            start = py;
         }
         else if(!d && start >= 0) {
            centres.add((start + py) / 2.0 / SCALE);
            start = -1;
         }
      }

      return centres;
   }

   /** The centres (user units) of the dark runs along a horizontal scan at y. */
   private static List<Double> verticalLines(BufferedImage img, double y) {
      List<Double> centres = new ArrayList<>();
      int start = -1;

      for(int px = 0; px <= img.getWidth(); px++) {
         boolean d = px < img.getWidth() && dark(img, px / (double) SCALE, y);

         if(d && start < 0) {
            start = px;
         }
         else if(!d && start >= 0) {
            centres.add((start + px) / 2.0 / SCALE);
            start = -1;
         }
      }

      return centres;
   }

   private static void assertCentres(List<Double> actual, double[] expected, String msg) {
      assertEquals(expected.length, actual.size(), msg + " count " + actual);

      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i], actual.get(i), 0.5, msg + " line " + i);
      }
   }

   /** The centres of horizontal lines, from the bottom edge, at offsets d, in y order. */
   private static double[] centresY(Rectangle2D box, int... d) {
      double[] c = new double[d.length];

      for(int i = 0; i < d.length; i++) {
         c[d.length - 1 - i] = box.getMaxY() - 1 - d[i];
      }

      return c;
   }

   private static double[] centresX(Rectangle2D box, int... d) {
      double[] c = new double[d.length];

      for(int i = 0; i < d.length; i++) {
         c[i] = box.getX() + 1 + d[i];
      }

      return c;
   }

   // sample positions clear of the 2 px band and of the first lines of the other direction
   private static double scanX(Rectangle2D box) {
      return box.getX() + 2.25;
   }

   private static double scanY(Rectangle2D box) {
      return box.getMaxY() - 2.25;
   }

   @Test
   @DisplayName("A1 Left Tilt, W = 20: 1 line at d = 9, 3 at 3, 9, 15, 5 at 3, 6, 9, 12, 15; lines on a white fill")
   void leftTiltBarPixels() {
      Rectangle2D box = new Rectangle2D.Double(10, 10, 20, 20);
      LeftTiltTextureFrame frame = left();
      double[] ratios = { 0, THIRD, 1 };
      int[][] expected = { { 9 }, { 3, 9, 15 }, { 3, 6, 9, 12, 15 } };

      for(int i = 0; i < ratios.length; i++) {
         BufferedImage img = paint(frame.getTexture(ratios[i]), box, false);
         assertCentres(horizontalLines(img, scanX(box)), centresY(box, expected[i]),
                       "r " + ratios[i]);
         // horizontal lines only; the fill under and between the lines is opaque white
         assertTrue(verticalLines(img, scanY(box)).isEmpty(), "no vertical lines");
         assertEquals(0xffffffff, img.getRGB(2 * 20, (int) (2 * (box.getMaxY() - 2.25))));
      }
   }

   @Test
   @DisplayName("A1 Left Tilt, W = 40: 3, 5, 11 lines at r = 0, 1/3, 1")
   void leftTiltBarPixels40() {
      Rectangle2D box = new Rectangle2D.Double(10, 10, 40, 40);
      LeftTiltTextureFrame frame = left();

      assertCentres(horizontalLines(paint(frame.getTexture(0), box, false), scanX(box)),
                    centresY(box, 7, 19, 31), "low");
      assertCentres(horizontalLines(paint(frame.getTexture(THIRD), box, false), scanX(box)),
                    centresY(box, 7, 13, 19, 25, 31), "mid");
      assertEquals(11, horizontalLines(paint(frame.getTexture(1), box, false), scanX(box)).size());
   }

   @Test
   @DisplayName("A1 R2.7 horizontal lines are counted from the SCREEN bottom edge on the chart's flipped graphics, for even n (W = 11, 29)")
   void horizontalLinesAnchorAtTheScreenBottom() {
      // the shape is at user y 10..10+W; on screen (flipped) it is at y 110-W..110
      for(int w : new int[] { 11, 29 }) {
         Rectangle2D shape = new Rectangle2D.Double(10, 10, w, w);
         Rectangle2D screen = new Rectangle2D.Double(10, 110 - w, w, w);
         // W = 11 (n = 10), p = 3: d = 4, 7 (centre c = 4); W = 29 (n = 28), p = 10: d = 3, 13, 23
         int[] d = w == 11 ? new int[] { 4, 7 } : new int[] { 3, 13, 23 };
         int p = w == 11 ? 3 : 10;
         BufferedImage img = paintFlipped(GTexture.generated(GTexture.Kind.LEFT_TILT, p, 1),
                                          shape, false);

         assertCentres(horizontalLines(img, scanX(screen)), centresY(screen, d), "W " + w);
      }

      // Grid: the vertical family from the left stays correct, the horizontal from the bottom
      Rectangle2D shape = new Rectangle2D.Double(10, 10, 29, 29);
      Rectangle2D screen = new Rectangle2D.Double(10, 81, 29, 29);
      BufferedImage img = paintFlipped(GTexture.generated(GTexture.Kind.GRID, 10, 1), shape, false);
      assertCentres(horizontalLines(img, scanX(screen)), centresY(screen, 3, 13, 23), "grid h");
      assertCentres(verticalLines(img, scanY(screen)), centresX(screen, 3, 13, 23), "grid v");
   }

   @Test
   @DisplayName("A7 swatch lines on the flipped graphics: the same d from the bottom for every k at S = 12 and 8")
   void swatchOnFlippedGraphics() {
      for(int size : new int[] { 12, 8 }) {
         RoundRectangle2D box = new RoundRectangle2D.Double(10, 10, size, size, 0.6 * size,
                                                            0.6 * size);
         Rectangle2D screen = new Rectangle2D.Double(10, 110 - size, size, size);

         for(int k = 1; k <= 4; k++) {
            int[] d = GTexture.swatchOffsets(size, k);
            BufferedImage img = paintFlipped(GTexture.generated(GTexture.Kind.LEFT_TILT, 6, k),
                                             box, true);
            assertCentres(horizontalLines(img, screen.getX() + size / 2.0 - 0.3),
                          centresY(screen, d), "S " + size + " k " + k);
         }
      }
   }

   @Test
   @DisplayName("F1 a mark far larger than the plot: only the lines in the clip are emitted, at the positions of the whole box")
   void hugeMarkIsBoundedByTheClip() {
      // n = 9 999 999 (W = 1e7): c = 4 999 999, c % 3 = 1: lines at d = 4, 7, 10, ... (1 < 2 dropped)
      int[] visible = GTexture.lineOffsets(9_999_999L, 3, 0, 120);
      assertEquals(4, visible[0]);
      assertEquals(7, visible[1]);
      assertEquals(39, visible.length, "d = 4 .. 118 step 3, bounded by the range");
      // positions do not depend on the range: a range deep inside the box gives the same lattice
      int[] deep = GTexture.lineOffsets(9_999_999L, 3, 4_999_990L, 5_000_010L);
      assertArrayEquals(new int[] { 4_999_990 + 0, 4_999_993, 4_999_996, 4_999_999, 5_000_002,
                                    5_000_005, 5_000_008 }, deep);
      // a saturated extent does not overflow or explode
      assertTrue(GTexture.lineOffsets(Long.MAX_VALUE, 3, 0, 100).length <= 40);
      assertEquals(0, GTexture.lineOffsets(9_999_999L, 3, 20_000_000L, 30_000_000L).length);
   }

   @Test
   @DisplayName("F1 painting a 1e7 px wide mark into a small clip is quick and shows the lattice of the whole box")
   void hugeMarkPaint() {
      Rectangle2D shape = new Rectangle2D.Double(10, 10, 1e7, 40);
      BufferedImage img = assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> {
         BufferedImage image = new BufferedImage(120 * SCALE, 120 * SCALE,
                                                 BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();
         g.scale(SCALE, SCALE);
         g.setClip(0, 0, 120, 120);
         g.setColor(Color.black);
         GTexture.generated(GTexture.Kind.RIGHT_TILT, 3, 1).paint(g, shape);
         g.dispose();
         return image;
      });

      // d = 4, 7, ... centred at x = 10 + 1 + d, inside x <= 109
      List<Double> found = new ArrayList<>();

      for(double c : verticalLines(img, 40)) {
         if(c <= 109.25) {
            found.add(c);
         }
      }

      List<Double> expected = new ArrayList<>();

      for(int d = 4; 11 + d <= 109; d += 3) {
         expected.add(11.0 + d);
      }

      assertCentres(found, expected.stream().mapToDouble(Double::doubleValue).toArray(), "huge");
   }

   @Test
   @DisplayName("F1 flipped graphics: a 1e7 px tall mark paints the lines counted from the screen bottom inside the clip")
   void hugeMarkPaintFlipped() {
      Rectangle2D shape = new Rectangle2D.Double(10, 10, 40, 1e7);
      BufferedImage img = assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> {
         BufferedImage image = new BufferedImage(120 * SCALE, 120 * SCALE,
                                                 BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();
         g.scale(SCALE, SCALE);
         g.setClip(0, 0, 120, 120);
         g.translate(0, 120);
         g.scale(1, -1);
         g.setColor(Color.black);
         GTexture.generated(GTexture.Kind.LEFT_TILT, 3, 1).paint(g, shape);
         g.dispose();
         return image;
      });

      // the screen bottom of the shape is y = 110; n = 9 999 999: d = 4, 7, ...
      List<Double> found = new ArrayList<>();

      for(double c : horizontalLines(img, 12.25)) {
         if(c >= 10.75) {
            found.add(c);
         }
      }

      List<Double> expected = new ArrayList<>();

      for(int d = 4; 109 - d >= 11; d += 3) {
         expected.add(0, 109.0 - d);
      }

      assertCentres(found, expected.stream().mapToDouble(Double::doubleValue).toArray(),
                    "huge flipped");
   }

   @Test
   @DisplayName("N3 the hash of a generated tile is stable: it does not use an identity hash of the kind")
   void stableHash() {
      assertEquals(GTexture.generated(GTexture.Kind.GRID, 5, 2).hashCode(),
                   GTexture.generated(GTexture.Kind.GRID, 5, 2).hashCode());
      GTexture t = GTexture.generated(GTexture.Kind.GRID, 5, 2);
      assertEquals(3 + 31 * 5 + 17 * 2, t.hashCode() - new GTexture().hashCode());
   }

   @Test
   @DisplayName("N1 the classic path is exactly today's output for a ratio outside 0..1")
   void classicRatioNotClamped() {
      LeftTiltTextureFrame lt = new LeftTiltTextureFrame();
      assertEquals(new GTexture((int) (2 + 10 * (1 - 1.5)), 3 * Math.PI / 4, 1),
                   lt.getTexture(1.5));
      assertEquals(new GTexture((int) (2 + 10 * (1 + 0.5)), 3 * Math.PI / 4, 1),
                   lt.getTexture(-0.5));
   }

   @Test
   @DisplayName("A2 Right Tilt: vertical lines, the same counts and offsets along the width")
   void rightTiltBarPixels() {
      Rectangle2D box = new Rectangle2D.Double(10, 10, 20, 20);
      BufferedImage img = paint(right().getTexture(THIRD), box, false);

      assertCentres(verticalLines(img, scanY(box)), centresX(box, 3, 9, 15), "mid");
      assertTrue(horizontalLines(img, scanX(box)).isEmpty(), "no horizontal lines");
   }

   @Test
   @DisplayName("A3 Grid, W = 20: a cross at r = 0 and 1/3, 3 + 3 lines at d = 5, 9, 13 at r = 1")
   void gridBarPixels() {
      Rectangle2D box = new Rectangle2D.Double(10, 10, 20, 20);
      GridTextureFrame frame = grid();

      for(double r : new double[] { 0, THIRD }) {
         BufferedImage img = paint(frame.getTexture(r), box, false);
         assertCentres(horizontalLines(img, scanX(box)), centresY(box, 9), "h cross " + r);
         assertCentres(verticalLines(img, scanY(box)), centresX(box, 9), "v cross " + r);
      }

      BufferedImage img = paint(frame.getTexture(1), box, false);
      assertCentres(horizontalLines(img, scanX(box)), centresY(box, 5, 9, 13), "h high");
      assertCentres(verticalLines(img, scanY(box)), centresX(box, 5, 9, 13), "v high");
   }

   @Test
   @DisplayName("A5 W = 3 shows no line; W = 4 shows one forced line in each direction")
   void smallMarkPixels() {
      GridTextureFrame frame = grid();
      BufferedImage none = paint(frame.getTexture(1), new Rectangle2D.Double(10, 10, 3, 3), false);
      assertTrue(horizontalLines(none, 11.5).isEmpty());
      assertTrue(verticalLines(none, 11.5).isEmpty());

      // n = 3, c = 1: the line centre is 1.5 px from the inner stroke edge
      Rectangle2D four = new Rectangle2D.Double(10, 10, 4, 4);
      BufferedImage img = paint(frame.getTexture(0), four, false);
      assertCentres(horizontalLines(img, 10.75), centresY(four, 1), "h");
      assertCentres(verticalLines(img, 13.25), centresX(four, 1), "v");
   }

   @Test
   @DisplayName("A12 a round mark: the band erases lines within 2 px of the outline, the forced centre line survives")
   void roundMarks() {
      GTexture lines = GTexture.generated(GTexture.Kind.LEFT_TILT, 3, 4);
      Ellipse2D circle = new Ellipse2D.Double(10, 10, 40, 40);
      BufferedImage img = paint(lines, circle, false);
      Shape band = new BasicStroke(3.8f).createStrokedShape(circle);
      boolean anyLine = false;

      for(double y = 10.25; y < 50; y += 0.5) {
         for(double x = 10.25; x < 50; x += 0.5) {
            if(dark(img, x, y)) {
               anyLine = true;
               assertFalse(band.contains(x, y), "line pixel in the band at " + x + "," + y);
            }
         }
      }

      assertTrue(anyLine);

      // a 10 px circle is under two periods of p = 12: one centre line, d = 4, even in the band
      Ellipse2D small = new Ellipse2D.Double(10, 10, 10, 10);
      BufferedImage forced =
         paint(GTexture.generated(GTexture.Kind.LEFT_TILT, 12, 1), small, false);
      assertTrue(dark(forced, 10.9, small.getMaxY() - 1 - 4), "forced line reaches the outline");
      // the same circle at p = 3 is over two periods: its centre line is a normal one, which the
      // band erases near the outline
      BufferedImage normal =
         paint(GTexture.generated(GTexture.Kind.LEFT_TILT, 3, 1), small, false);
      assertFalse(dark(normal, 10.9, small.getMaxY() - 1 - 4), "normal line is erased in the band");
   }

   @Test
   @DisplayName("A7 swatch at S = 12: k = 1, 2, 3, 4 lines per direction at d = 5; 3, 7; 2, 5, 8; 1, 4, 6, 9")
   void swatchPixels() {
      RoundRectangle2D box = new RoundRectangle2D.Double(10, 10, 12, 12, 7.2, 7.2);
      Rectangle2D bounds = box.getBounds2D();
      GridTextureFrame frame = grid();
      int[][] expected = { { 5 }, { 3, 7 }, { 2, 5, 8 }, { 1, 4, 6, 9 } };
      double[] ratios = { 0, THIRD, TWO_THIRDS, 1 };

      // the scan position of each step, clear of the lines of the other direction
      double[] scan = { 13, 13, 14, 14 };

      for(int i = 0; i < 4; i++) {
         BufferedImage img = paint(frame.getTexture(ratios[i]), box, true);
         assertCentres(horizontalLines(img, scan[i]), centresY(bounds, expected[i]),
                       "h step " + i);
         assertCentres(verticalLines(img, scan[i]), centresX(bounds, expected[i]),
                       "v step " + i);
      }

      // Left Tilt is the horizontal lines only
      BufferedImage img = paint(left().getTexture(THIRD), box, true);
      assertCentres(horizontalLines(img, 16), centresY(bounds, 3, 7), "left tilt");
      assertTrue(verticalLines(img, 16).isEmpty());
   }

   @Test
   @DisplayName("A7 the lowest step of a legend is no longer blank for lines and Grid")
   void lowestStepNotBlank() {
      RoundRectangle2D box = new RoundRectangle2D.Double(10, 10, 12, 12, 7.2, 7.2);

      for(GTexture t : new GTexture[] { left().getTexture(0), grid().getTexture(0) }) {
         assertFalse(horizontalLines(paint(t, box, true), 16).isEmpty());
      }
   }

   @Test
   @DisplayName("A7 limits: S = 6 shows 1, 2, 2, 2 lines (d = 2; 1, 3), S = 8 shows 1, 2, 3, 3; S = 10, 50 as in 3.5")
   void swatchLimits() {
      assertArrayEquals(new int[] { 2 }, GTexture.swatchOffsets(6, 1));
      assertArrayEquals(new int[] { 1, 3 }, GTexture.swatchOffsets(6, 2));
      assertArrayEquals(new int[] { 1, 3 }, GTexture.swatchOffsets(6, 3));
      assertArrayEquals(new int[] { 1, 3 }, GTexture.swatchOffsets(6, 4));
      assertArrayEquals(new int[] { 3 }, GTexture.swatchOffsets(8, 1));
      assertArrayEquals(new int[] { 2, 4 }, GTexture.swatchOffsets(8, 2));
      assertArrayEquals(new int[] { 1, 3, 5 }, GTexture.swatchOffsets(8, 3));
      assertArrayEquals(new int[] { 1, 3, 5 }, GTexture.swatchOffsets(8, 4));
      assertArrayEquals(new int[] { 4 }, GTexture.swatchOffsets(10, 1));
      assertArrayEquals(new int[] { 2, 6 }, GTexture.swatchOffsets(10, 2));
      assertArrayEquals(new int[] { 2, 4, 7 }, GTexture.swatchOffsets(10, 3));
      assertArrayEquals(new int[] { 1, 3, 5, 7 }, GTexture.swatchOffsets(10, 4));
      assertArrayEquals(new int[] { 24 }, GTexture.swatchOffsets(50, 1));
      assertArrayEquals(new int[] { 16, 32 }, GTexture.swatchOffsets(50, 2));
      assertArrayEquals(new int[] { 12, 24, 37 }, GTexture.swatchOffsets(50, 3));
      assertArrayEquals(new int[] { 9, 19, 29, 39 }, GTexture.swatchOffsets(50, 4));
   }

   @Test
   @DisplayName("A7 legend k lists for 2, 3, 4, 5, 6, 7, 8 and 13 entries")
   void legendLists() {
      int[][] expected = {
         { 1, 4 }, { 1, 3, 4 }, { 1, 2, 3, 4 }, { 1, 2, 3, 3, 4 }, { 1, 2, 2, 3, 3, 4 },
         { 1, 2, 2, 3, 3, 4, 4 }, { 1, 1, 2, 2, 3, 3, 4, 4 },
         { 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4 } };

      for(int[] list : expected) {
         for(int i = 0; i < list.length; i++) {
            double r = i / (double) (list.length - 1);
            assertEquals(list[i], left().getTexture(r).getSwatchLines(),
                         list.length + " entries, entry " + i);
         }
      }
   }

   @Test
   @DisplayName("A7 swatch edges: k steps at r = 1/6, 1/2, 5/6, in doubles with no epsilon")
   void swatchEdges() {
      assertEquals(2, left().getTexture(1.0 / 6).getSwatchLines());
      assertEquals(3, left().getTexture(0.5).getSwatchLines());
      assertEquals(4, left().getTexture(5.0 / 6).getSwatchLines());
      assertEquals(1, left().getTexture(1.0 / 6 - 1e-9).getSwatchLines());
      assertEquals(2, left().getTexture(0.5 - 1e-9).getSwatchLines());
      assertEquals(3, left().getTexture(5.0 / 6 - 1e-9).getSwatchLines());
   }

   @Test
   @DisplayName("A9 a generated tile paints lines, not a solid fill")
   void generatedTilePaintsLines() {
      Rectangle2D box = new Rectangle2D.Double(10, 10, 20, 20);
      BufferedImage img = paint(GTexture.generated(GTexture.Kind.LEFT_TILT, 6, 2), box, false);
      assertFalse(dark(img, 20, 12.5), "not solid");
      assertTrue(dark(img, 20, box.getMaxY() - 1 - 9), "the line");
   }
}
