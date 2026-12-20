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

import inetsoft.graph.element.TreemapElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83492: the baseline of the text a label paints (the line the client draws the hover
 * underline along). Criteria C2i (arc text has none), C3 (radial text: the straight baseline
 * including the flip of the left half, and its direction is the painted text direction, not
 * {@link CircularVOText#getAngle()}), C2j and P-clip (a label clipped away entirely has none, a
 * clipped label's line spans the painted part).
 *
 * The expected values are read off the label as it paints: its ink is measured on an image,
 * with the graph in the y-up space the chart paints in.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VOTextBaselineTest {
   private static final int INK_ALPHA = 64;
   // the box ends within this many pixels of the painted text
   private static final double TOLERANCE = 2;
   private static final int SIZE = 600;
   private static final double CX = 300;
   private static final double CY = 300;
   private static final double OUTER = 200;
   private static final double INNER = 130;
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      // batik is not on the core test classpath, and text painting asks it about the graphics
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   // [C2i, C3] text around the center has no straight baseline
   @Test
   void arcTextHasNoBaseline() {
      CircularVOText text = label("Core");
      text.setCircle(CX, CY, 200, 150, Math.PI / 2 - 0.25, 0.5);
      text.setRadial(false);

      assertNull(text.getTextBaseline());
   }

   // [C3] radial text on the right and on the left half, straight and diagonal: the baseline
   // follows the painted text, the left half reads left to right
   @Test
   void aRadialLabelHasTheBaselineOfItsPaintedText() {
      double[] mids = { 0, 0.6, Math.PI / 2, 2.5, Math.PI, 4.0, 5.5 };

      for(double mid : mids) {
         for(String s : new String[] { "Core", "Regional Distribution Partners" }) {
            CircularVOText text = radial(s, mid);
            double[] box = text.getTextBaseline();
            String name = s + " at " + mid;
            assertNotNull(box, name);
            assertEquals(5, box.length, name);
            double dx = box[2] - box[0];
            double dy = box[3] - box[1];
            double length = Math.hypot(dx, dy);
            assertTrue(length > 5, name + " has a length " + length);
            boolean left = 100 * Math.cos(mid) <= 0;

            // the left half is flipped so the text reads from left to right
            if(left) {
               assertTrue(dx > 0 || Math.abs(dx) < 1e-6 && dy != 0, name + " reads left to right");
            }

            checkAgainstInk(text, box, name);
         }
      }
   }

   // [C3] getAngle() is the start of the slice, not the direction of the text
   @Test
   void theTextDirectionIsNotTheSliceStartAngle() {
      CircularVOText text = radial("Core", 0.6);
      double[] box = text.getTextBaseline();
      double dir = Math.atan2(box[3] - box[1], box[2] - box[0]);

      assertNotEquals(text.getAngle(), dir, 0.05, "getAngle() is " + text.getAngle());
      assertNotEquals(-text.getAngle(), dir, 0.05);
   }

   // [C3] a label too thin for the ring is not painted: no baseline
   @Test
   void aRadialLabelThatIsNotPaintedHasNoBaseline() {
      CircularVOText text = label("Core");
      // a slice of 0.03 rad is too narrow for a line of text
      text.setCircle(CX, CY, OUTER, INNER, 0, 0.03);
      text.setRadial(true);

      assertNull(text.getTextBaseline());
      assertFalse(paintsAnything(text), "premise: nothing is painted");
   }

   // [C2j, P-clip] clipBaseline: the line follows the painted part of the text
   @Test
   void aBaselineIsCutToTheClip() {
      // flat text from x 10 to 110 on y 50, line height 14, descent 3
      double[] box = { 10, 50, 110, 50, 14, 3 };

      assertSame(box, VOText.clipBaseline(box, null), "no clip, no change");
      assertArrayEquals(box, VOText.clipBaseline(box, new Rectangle2D.Double(0, 0, 200, 100)),
                        1e-6, "a clip around the label changes nothing");

      double[] cut = VOText.clipBaseline(box, new Rectangle2D.Double(30, 0, 50, 100));
      assertEquals(30, cut[0], 1e-6, "cut at the clip start");
      assertEquals(80, cut[2], 1e-6, "cut at the clip end");
      assertEquals(50, cut[1], 1e-6);
      assertEquals(50, cut[3], 1e-6);

      // above the text: nothing is painted
      assertNull(VOText.clipBaseline(box, new Rectangle2D.Double(0, 0, 200, 30)),
                 "[C2j] the clip does not reach the text");
      // beside it
      assertNull(VOText.clipBaseline(box, new Rectangle2D.Double(120, 0, 50, 100)),
                 "[C2j] the clip is beside the text");
      // a sliver
      assertNull(VOText.clipBaseline(box, new Rectangle2D.Double(109.5, 0, 50, 100)),
                 "less than a pixel of the text is visible");
   }

   // [P-clip] a rotated label is cut along its own direction
   @Test
   void aRotatedBaselineIsCutAlongItsDirection() {
      // 45 degrees, 100 long, starting at (0, 0)
      double d = 100 / Math.sqrt(2);
      double[] box = { 0, 0, d, d, 14, 3 };
      double[] cut = VOText.clipBaseline(box, new Rectangle2D.Double(-50, -50, 150, 200));

      assertArrayEquals(box, cut, 1e-6, "a clip around the label changes nothing");

      cut = VOText.clipBaseline(box, new Rectangle2D.Double(20, -50, 25, 300));
      double length = Math.hypot(cut[2] - cut[0], cut[3] - cut[1]);
      assertEquals(45, Math.toDegrees(Math.atan2(cut[3] - cut[1], cut[2] - cut[0])), 1e-6,
                   "the direction is kept");
      assertTrue(cut[0] >= 20 - 1e-6 && cut[2] <= 45 + 1e-6, "inside the clip");
      assertTrue(length < 100 && length > 5, "shorter, not gone: " + length);
   }

   // the baseline of a label whose paint is clipped by setClipBounds follows the clip
   @Test
   void aClippedLabelHasTheBaselineOfItsVisibleText() {
      VOText plain = plainLabel("Core Values");
      plain.setBounds(100, 100, 80, 20);
      double[] box = plain.getTextBaseline();
      assertNotNull(box);
      plain.setClipBounds(new Rectangle2D.Double(box[0] + 10, 0, 10, 500));
      double[] cut = plain.getTextBaseline();
      assertNotNull(cut);
      assertEquals(box[0] + 10, cut[0], 1e-6, "starts at the clip");
      assertEquals(box[0] + 20, cut[2], 1e-6, "ends at the clip");
      plain.setClipBounds(new Rectangle2D.Double(box[2] + 50, 0, 10, 500));
      assertNull(plain.getTextBaseline(), "[C2j] clipped away entirely");
   }

   // ---------------------------------------------------------------------------------------

   // the box starts and ends at the ink along its direction, and the ink lies on its upper side
   private void checkAgainstInk(CircularVOText text, double[] box, String name) {
      List<double[]> ink = ink(text);
      assertFalse(ink.isEmpty(), name + ": premise, it paints");
      double dx = box[2] - box[0];
      double dy = box[3] - box[1];
      double length = Math.hypot(dx, dy);
      double ux = dx / length;
      double uy = dy / length;
      // up from the baseline (counter-clockwise in the y-up graph space)
      double nx = -uy;
      double ny = ux;
      double lo = Double.MAX_VALUE;
      double hi = -Double.MAX_VALUE;
      double up = -Double.MAX_VALUE;
      double down = Double.MAX_VALUE;

      for(double[] p : ink) {
         double along = (p[0] - box[0]) * ux + (p[1] - box[1]) * uy;
         double across = (p[0] - box[0]) * nx + (p[1] - box[1]) * ny;
         lo = Math.min(lo, along);
         hi = Math.max(hi, along);
         up = Math.max(up, across);
         down = Math.min(down, across);
      }

      assertTrue(Math.abs(lo) <= TOLERANCE, name + " the text starts at the box start: " + lo);
      assertTrue(Math.abs(hi - length) <= TOLERANCE,
                 name + " the text ends at the box end: " + hi + " vs " + length);
      assertTrue(up <= box[4] + 1 && up > 3, name + " the text stands on the baseline: " + up);
      assertTrue(down >= -box[4] / 3, name + " the text does not hang below it: " + down);
   }

   // the pixels the label paints, in the y-up graph space
   private List<double[]> ink(VOText text) {
      BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.transform(new AffineTransform(1, 0, 0, -1, 0, SIZE));
      text.paint(g);
      g.dispose();
      List<double[]> pixels = new ArrayList<>();

      for(int y = 0; y < SIZE; y++) {
         for(int x = 0; x < SIZE; x++) {
            if((img.getRGB(x, y) >>> 24) >= INK_ALPHA) {
               pixels.add(new double[] { x + 0.5, SIZE - (y + 0.5) });
            }
         }
      }

      return pixels;
   }

   private boolean paintsAnything(VOText text) {
      return !ink(text).isEmpty();
   }

   // a radial label of a sunburst ring from 130 to 200, an eighth of a turn wide, centered on mid
   private static CircularVOText radial(String s, double mid) {
      CircularVOText text = label(s);
      text.setCircle(CX, CY, OUTER, INNER, mid - Math.PI / 8, Math.PI / 4);
      text.setRadial(true);
      return text;
   }

   private static CircularVOText label(String text) {
      TreemapElement elem = new TreemapElement("Div", "Name");
      elem.setMapType(TreemapElement.Type.SUNBURST);
      ElementGeometry gobj = mock(ElementGeometry.class);
      when(gobj.getElement()).thenReturn(elem);
      ElementVO vo = mock(ElementVO.class);
      when(vo.getGeometry()).thenReturn(gobj);
      return new CircularVOText(text, vo, null, null, -1, gobj);
   }

   // a flat label
   private static VOText plainLabel(String text) {
      TreemapElement elem = new TreemapElement("Div", "Name");
      ElementGeometry gobj = mock(ElementGeometry.class);
      when(gobj.getElement()).thenReturn(elem);
      ElementVO vo = mock(ElementVO.class);
      when(vo.getGeometry()).thenReturn(gobj);
      return new VOText(text, vo, null, null, -1, gobj);
   }
}
