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
import inetsoft.graph.GGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.PDFPrinter;
import inetsoft.test.*;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The outline of a point follows the point's own shape: two outlined points of one element, one
 * with a cleared shape and one with a filled circle.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PointVOOutlineTest {
   private static final int SIZE = 100;
   private MockedStatic<SVGSupport> svgSupport;
   private PointVO cleared;
   private PointVO circle;

   @BeforeEach
   void setUp() {
      // no Batik in core tests
      SVGSupport svg = Mockito.mock(SVGSupport.class);
      svgSupport = Mockito.mockStatic(SVGSupport.class);
      svgSupport.when(SVGSupport::getInstance).thenReturn(svg);

      CategoricalShapeFrame shapes = new CategoricalShapeFrame("kind");
      shapes.init(new Object[] { "cleared", "circle" },
                  new GShape[] { GShape.NIL, GShape.FILLED_CIRCLE });
      PointElement elem = new PointElement("x", "y");
      elem.setShapeFrame(shapes);
      elem.setSizeFrame(new StaticSizeFrame(10));
      elem.setColorFrame(new StaticColorFrame(Color.RED));
      elem.setHint(GraphElement.HINT_ALPHA, 1.0);
      elem.setOutlineColor(Color.WHITE);

      RectCoord coord = new RectCoord(scale("x"), scale("y"));
      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      egraph.setCoordinate(coord);
      GGraph ggraph = egraph.createGGraph(coord, new DefaultDataSet(new Object[][] {
         { "x", "y", "kind" }, { 5, 5, "cleared" }, { 5, 5, "circle" } }));
      cleared = (PointVO) ggraph.getGeometry(0).createVisual(coord);
      circle = (PointVO) ggraph.getGeometry(1).createVisual(coord);

      assertEquals(0, cleared.getShapes().length, "premise: the first shape is cleared");
      assertEquals(1, circle.getShapes().length, "premise: the second point has a shape");
   }

   @AfterEach
   void tearDown() {
      svgSupport.close();
   }

   @Test
   void clearedShapeDrawsNoOutline() {
      BufferedImage img = paint(cleared);

      assertEquals(SIZE * SIZE, count(img, Color.BLACK), "nothing is drawn");
   }

   @Test
   void pointWithAShapeKeepsItsOutline() {
      BufferedImage img = paint(circle);

      assertTrue(count(img, Color.WHITE) > 0, "outline");
      assertTrue(count(img, Color.RED) > 0, "marker");
   }

   @Test
   void onlyThePointWithAShapeHasAnOutlineOnPdf() {
      // white stroke color, then a stroked path
      String outline = "(?s).*\\n1 G\\n.* S\\n.*";

      assertFalse(pdf(cleared).matches(outline), "cleared shape");
      assertTrue(pdf(circle).matches(outline), "circle");
   }

   private static LinearScale scale(String field) {
      LinearScale scale = new LinearScale(field);
      scale.setMin(0);
      scale.setMax(10);
      return scale;
   }

   /** Paint on a black square centered on the point. */
   private static BufferedImage paint(PointVO vo) {
      BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.translate(SIZE / 2.0 - vo.getPosition().getX(), SIZE / 2.0 - vo.getPosition().getY());
      vo.paint(g);
      g.dispose();
      return img;
   }

   private static String pdf(PointVO vo) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);
      vo.paint(printer);
      // keeps the page when the point draws nothing
      printer.fillRect(0, 0, 1, 1);
      printer.dispose();
      printer.close();
      return out.toString(StandardCharsets.ISO_8859_1);
   }

   private static int count(BufferedImage img, Color color) {
      int count = 0;

      for(int rgb : img.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE)) {
         count += rgb == color.getRGB() ? 1 : 0;
      }

      return count;
   }
}
