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
package inetsoft.graph.guide.legend;

import inetsoft.graph.EGraph;
import inetsoft.graph.LegendSpec;
import inetsoft.graph.TextSpec;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.PointElement;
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
import java.awt.geom.Ellipse2D;
import java.awt.geom.RectangularShape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

import static inetsoft.graph.guide.legend.LegendTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * A colour legend swatch with Dot is a circle in the square's box and nothing else changes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ColorLegendItemDotTest {
   private static final int X = 10;
   private static final int Y = 10;
   private static final int[] SIZES = { 6, 12, 15, 50 };

   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void dotIsACircleInTheSquaresBox() {
      ColorLegendItem item = item(12, true, false);
      RectangularShape dot = item.createSwatch(10, 10, 12);
      assertInstanceOf(Ellipse2D.class, dot);
      assertEquals(new Rectangle(10, 10, 12, 12), dot.getBounds());

      RectangularShape square = item(12, false, false).createSwatch(10, 10, 12);
      assertFalse(square instanceof Ellipse2D);
      assertEquals(dot.getBounds2D(), square.getBounds2D());
   }

   @Test
   void dotCoversAQuarterPiOfItsBox() {
      for(int s : SIZES) {
         BufferedImage img = paint(item(s, true, false));
         Rectangle box = box(img);
         assertEquals(s, box.width, 1, "width at " + s);
         assertEquals(s, box.height, 1, "height at " + s);
         assertEquals(X, box.x, 1, "x at " + s);
         assertEquals(Y, box.y, 1, "y at " + s);

         double expected = Math.PI * s * s / 4;
         double tolerance = s == 6 ? 0.08 : 0.03;
         assertEquals(expected, coverage(img), expected * tolerance, "coverage at " + s);
      }
   }

   @Test
   void dotIsRounderThanRounded() {
      double dot = corner(paint(item(12, true, false)));
      double rounded = corner(paint(item(12, false, true)));
      double square = corner(paint(item(12, false, false)));

      assertEquals(9.0, square, 1e-9);
      assertTrue(rounded < square - 1.5, "rounded " + rounded + " square " + square);
      assertTrue(dot < rounded - 2, "dot " + dot + " rounded " + rounded);

      BufferedImage img = paint(item(12, true, false));
      assertEquals(0, alpha(img, X + 1, Y));
      assertTrue(alpha(img, X, Y + 6) > 200);
      assertTrue(alpha(img, X + 6, Y) > 200);
      assertTrue(alpha(img, X + 11, Y + 6) > 200);
      assertTrue(alpha(img, X + 6, Y + 11) > 200);
   }

   @Test
   void dotIsAntialiased() {
      BufferedImage img = paint(item(12, true, false));
      int partial = 0;

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            int a = alpha(img, x, y);

            if(a > 0 && a < 255) {
               partial++;
            }
         }
      }

      assertTrue(partial >= 8, "partial pixels " + partial);
   }

   @Test
   void dotKeepsTheColourAndAlpha() {
      ColorLegendItem item = item(12, true, false);
      CategoricalColorFrame frame = (CategoricalColorFrame) item.getVisualFrame();
      BufferedImage img = paint(item);
      assertEquals(frame.getColor("A").getRGB(), img.getRGB(X + 6, Y + 6));

      ColorLegendItem dot = item(12, true, false);
      dot.setAlpha(0.5);
      ColorLegendItem square = item(12, false, false);
      square.setAlpha(0.5);
      assertEquals(alpha(paint(square), X + 6, Y + 6), alpha(paint(dot), X + 6, Y + 6));
   }

   @Test
   void dotKeepsTheItemsSize() {
      for(int s : new int[] { 6, 12, 50 }) {
         ColorLegendItem dot = item("North", s, true, false);
         ColorLegendItem square = item("North", s, false, false);
         assertEquals(square.getPreferredWidth(), dot.getPreferredWidth(), 1e-9);
         assertEquals(square.getPreferredHeight(), dot.getPreferredHeight(), 1e-9);
         assertEquals(square.getMinWidth(), dot.getMinWidth(), 1e-9);
         assertEquals(square.getMinHeight(), dot.getMinHeight(), 1e-9);
         assertEquals(square.getMaxWidth(), dot.getMaxWidth(), 1e-9);
         assertEquals(square.getMaxHeight(), dot.getMaxHeight(), 1e-9);
      }
   }

   @Test
   void squareAndRoundedPaintAsBefore() {
      for(int s : SIZES) {
         BufferedImage square = paint(item(s, false, false));
         int full = 0;
         int painted = 0;

         for(int x = 0; x < square.getWidth(); x++) {
            for(int y = 0; y < square.getHeight(); y++) {
               int a = alpha(square, x, y);
               painted += a > 0 ? 1 : 0;
               full += a == 255 ? 1 : 0;
            }
         }

         assertEquals(s * s, full, "full pixels at " + s);
         assertEquals(s * s, painted, "painted pixels at " + s);

         BufferedImage rounded = paint(item(s, false, true));
         BufferedImage ref = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = ref.createGraphics();
         g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
         g.setColor(Color.BLACK);
         g.fill(new RoundRectangle2D.Double(X, Y, s, s, 0.6 * s, 0.6 * s));
         g.dispose();
         assertArrayEquals(mask(ref), mask(rounded), "rounded mask at " + s);
      }
   }

   @Test
   void aNearWhiteDotHasARoundBorder() {
      BufferedImage white = paint(coloured(Color.decode("#FFFFFF")));
      assertEquals(0, alpha(white, X, Y));
      boolean ring = false;

      for(int x = X - 1; x <= X + 1; x++) {
         int argb = white.getRGB(x, Y + 6);
         int r = (argb >> 16) & 0xff;
         int gr = (argb >> 8) & 0xff;
         int b = argb & 0xff;
         ring |= r == gr && gr == b && r < 0xE0 && (argb >>> 24) > 100;
      }

      assertTrue(ring, "grey ring");

      BufferedImage off = paint(coloured(Color.decode("#F9F9F9")));

      for(int x = X - 1; x <= X + 1; x++) {
         int argb = off.getRGB(x, Y + 6);
         assertFalse(((argb >> 16) & 0xff) < 0xF0 && (argb >>> 24) > 100, "no ring at " + x);
      }
   }

   @Test
   void theMilestoneMarkerWinsOverDot() {
      GShape shape = mock(GShape.class);
      CategoricalColorFrame frame = frame(12, true, false);
      ColorLegendItem item = new ColorLegendItem("A", "A", frame, shape);
      paint(item);
      verify(shape).paint(any(Graphics2D.class), anyDouble(), anyDouble(),
                          eq(12.0), eq(12.0));
   }

   @Test
   void aGanttLegendDotsTheBarsAndKeepsTheMilestone() {
      CategoricalColorFrame color = new CategoricalColorFrame("Status");
      color.init(new DefaultDataSet(new Object[][]{ { "Status" }, { "a" } }));
      IntervalElement bar = new IntervalElement();
      bar.setColorFrame(color);
      bar.addVar("Start Date");
      PointElement point = new PointElement();
      point.setColorFrame(color);
      point.setShapeFrame(new StaticShapeFrame(GShape.FILLED_DIAMOND));
      point.setHint(PointElement.HINT_GANTT_MILESTONE, "true");
      point.addVar("Milestone Date");
      EGraph graph = new EGraph();
      graph.setLegendMilestoneShape(true);
      graph.addElement(bar);
      graph.addElement(point);
      ColorLegend legend = new ColorLegend(color, graph);

      color.getLegendSpec().setSymbolDot(false);
      int[] milestoneBefore = mask(paint(legend.createLegendItem("Milestone Date",
                                                                 "Milestone Date")));
      color.getLegendSpec().setSymbolDot(true);
      BufferedImage start = paint(legend.createLegendItem("Start Date", "Start Date"));
      BufferedImage mile = paint(legend.createLegendItem("Milestone Date", "Milestone Date"));

      assertEquals(0, alpha(start, X, Y), "bars draw a circle");
      assertTrue(alpha(start, X + 6, Y + 6) > 0);
      assertArrayEquals(milestoneBefore, mask(mile));
   }

   @Test
   void otherSwatchesIgnoreDot() {
      LinearSizeFrame size = new LinearSizeFrame("Total");
      size.init(new DefaultDataSet(new Object[][]{ { "Total" }, { 1.0 }, { 5.0 }, { 10.0 } }));
      assertSameWithAndWithoutDot(new SizeLegendItem("5", 5.0, size), size.getLegendSpec());

      for(boolean round : new boolean[] { true, false }) {
         GridTextureFrame texture = new GridTextureFrame();
         texture.setScale(new inetsoft.graph.scale.LinearScale(0, 300));
         texture.setModernPatterns(true);
         texture.getLegendSpec().setSymbolRoundCorners(round);
         TextureLegendItem item = new TextureLegendItem("v", 100.0, texture);
         item.setSymbolColor(Color.black);
         assertSameWithAndWithoutDot(item, texture.getLegendSpec());
      }

      CategoricalShapeFrame shape = shape("S", "A", "B");
      assertSameWithAndWithoutDot(new ShapeLegendItem("A", "A", shape, false),
                                  shape.getLegendSpec());

      CategoricalLineFrame line = line("S", "A", "B");

      for(Object value : new Object[] { "A", "B" }) {
         assertSameWithAndWithoutDot(new LineLegendItem(value, value, line),
                                     line.getLegendSpec());
      }
   }

   @Test
   void specEqualityTellsDotApart() {
      LegendSpec plain = new LegendSpec();
      LegendSpec dot = new LegendSpec();
      dot.setSymbolDot(true);
      LegendSpec dot2 = new LegendSpec();
      dot2.setSymbolDot(true);
      TextSpec text = new TextSpec();
      TextSpec title = new TextSpec();
      dot.setTextSpec(text);
      dot2.setTextSpec(text);
      dot.setTitleTextSpec(title);
      dot2.setTitleTextSpec(title);

      assertNotEquals(plain, dot);
      assertEquals(dot, dot2);
      assertEquals(dot.hashCode(), dot2.hashCode());
      assertTrue(dot.clone().isSymbolDot());
      assertFalse(plain.isSymbolDot());
   }

   private static void assertSameWithAndWithoutDot(LegendItem item, LegendSpec spec) {
      spec.setSymbolDot(false);
      BufferedImage off = paintAny(item);
      spec.setSymbolDot(true);
      BufferedImage on = paintAny(item);
      assertArrayEquals(off.getRGB(0, 0, 100, 100, null, 0, 100),
                        on.getRGB(0, 0, 100, 100, null, 0, 100), item.getClass().getSimpleName());
   }

   private static CategoricalColorFrame frame(int size, boolean dot, boolean round) {
      CategoricalColorFrame frame = color("S", "A", "B");
      frame.getLegendSpec().setSymbolSize(size);
      frame.getLegendSpec().setSymbolDot(dot);
      frame.getLegendSpec().setSymbolRoundCorners(round);
      return frame;
   }

   private static ColorLegendItem item(int size, boolean dot, boolean round) {
      return item("A", size, dot, round);
   }

   private static ColorLegendItem item(String label, int size, boolean dot, boolean round) {
      return new ColorLegendItem(label, "A", frame(size, dot, round));
   }

   private static ColorLegendItem coloured(Color color) {
      CategoricalColorFrame frame = frame(12, true, false);
      frame.setColor("A", color);
      return new ColorLegendItem("A", "A", frame);
   }

   private static BufferedImage paint(LegendItem item) {
      return paintAny(item);
   }

   private static BufferedImage paintAny(LegendItem item) {
      BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         item.paintSymbol(g, X, Y);
      }
      finally {
         g.dispose();
      }

      return img;
   }

   private static int alpha(BufferedImage img, int x, int y) {
      return img.getRGB(x, y) >>> 24;
   }

   private static int[] mask(BufferedImage img) {
      int[] mask = new int[img.getWidth() * img.getHeight()];

      for(int i = 0; i < mask.length; i++) {
         mask[i] = alpha(img, i % img.getWidth(), i / img.getWidth());
      }

      return mask;
   }

   private static double coverage(BufferedImage img) {
      double sum = 0;

      for(int a : mask(img)) {
         sum += a / 255.0;
      }

      return sum;
   }

   private static double corner(BufferedImage img) {
      double sum = 0;

      for(int x = X; x <= X + 2; x++) {
         for(int y = Y; y <= Y + 2; y++) {
            sum += alpha(img, x, y) / 255.0;
         }
      }

      return sum;
   }

   private static Rectangle box(BufferedImage img) {
      int x0 = Integer.MAX_VALUE;
      int y0 = Integer.MAX_VALUE;
      int x1 = -1;
      int y1 = -1;

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            if(alpha(img, x, y) > 0) {
               x0 = Math.min(x0, x);
               y0 = Math.min(y0, y);
               x1 = Math.max(x1, x);
               y1 = Math.max(y1, y);
            }
         }
      }

      return new Rectangle(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
   }
}
