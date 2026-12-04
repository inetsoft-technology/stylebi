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
package inetsoft.graph.guide.axis;

import inetsoft.graph.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The grid line visual: construction from an axis, accessors, the distance used to thin out
 * crowded lines, and painting (clip handling, graphics state, pixel snap on vector output).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class GridLineTest {
   private BufferedImage image;
   private Graphics2D g;
   private MockedStatic<SVGSupport> svgStatic;
   private SVGSupport support;

   @BeforeEach
   void setUp() {
      mockSvgSupport();
   }

   /**
    * The batik based SVGSupport is not on the core test classpath and painting asks it whether
    * the graphics is a vector graphics; answer no for the BufferedImage graphics (thread local
    * static mock, closed after each test).
    */
   private void mockSvgSupport() {
      support = mock(SVGSupport.class);
      when(support.isSVGGraphics(any())).thenReturn(false);
      svgStatic = mockStatic(SVGSupport.class);
      svgStatic.when(SVGSupport::getInstance).thenReturn(support);
   }

   @AfterEach
   void tearDown() {
      if(svgStatic != null) {
         svgStatic.close();
         svgStatic = null;
      }

      if(g != null) {
         g.dispose();
         g = null;
      }
   }

   private void newImage() {
      image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
      g = image.createGraphics();
   }

   private static DefaultAxis axisWithGrid(Color color, int style) {
      LinearScale scale = new LinearScale("m");
      scale.setMin(0);
      scale.setMax(100);
      scale.setIncrement(25);
      scale.getAxisSpec().setGridColor(color);
      scale.getAxisSpec().setGridStyle(style);
      return new DefaultAxis(scale, new VGraph(new RectCoord()));
   }

   private boolean anyPainted(int x0, int x1, int y0, int y1) {
      for(int x = x0; x <= x1; x++) {
         for(int y = y0; y <= y1; y++) {
            if((image.getRGB(x, y) >>> 24) != 0) {
               return true;
            }
         }
      }

      return false;
   }

   @Test
   @DisplayName("a grid line built with an axis takes color and style from the axis grid spec")
   void constructorReadsAxisSpec() {
      DefaultAxis axis = axisWithGrid(Color.RED, GraphConstants.THIN_LINE);
      GridLine line = new GridLine(new Line2D.Double(0, 0, 0, 10), axis, 7);

      assertEquals(Color.RED, line.getColor());
      assertEquals(GraphConstants.THIN_LINE, line.getStyle());
      assertEquals(7, line.getZIndex());
      assertSame(axis, line.getAxis());
   }

   @Test
   @DisplayName("a grid line without an axis keeps the shape and z index and has no axis")
   void constructorWithoutAxis() {
      GridLine line = assertDoesNotThrow(() -> new GridLine(new Line2D.Double(0, 0, 0, 10), null, 5));

      assertNull(line.getAxis());
      assertEquals(5, line.getZIndex());
   }

   @Test
   @DisplayName("a grid line reports no bounds and zero min and preferred sizes")
   void sizesAreZero() {
      GridLine line = new GridLine(new Line2D.Double(0, 0, 0, 10), null, 5);

      assertNull(line.getBounds());
      assertEquals(0, line.getMinWidth(), 0);
      assertEquals(0, line.getMinHeight(), 0);
      assertEquals(0, line.getPreferredWidth(), 0);
      assertEquals(0, line.getPreferredHeight(), 0);
   }

   @Test
   @DisplayName("distance is measured between the top-left corners of the line bounds")
   void distanceBetweenTopLeftCorners() {
      GridLine a = new GridLine(new Line2D.Double(0, 0, 0, 10), null, 1);
      GridLine b = new GridLine(new Line2D.Double(3, 4, 3, 14), null, 1);

      assertEquals(5.0, a.distance(b), 1e-9);
      assertEquals(5.0, b.distance(a), 1e-9);
      assertEquals(0.0, a.distance(a), 1e-9);
   }

   @Test
   @DisplayName("accessors return the values that were set")
   void accessors() {
      GridLine line = new GridLine(new Line2D.Double(0, 0, 0, 10), null, 1);
      Line2D shape = new Line2D.Double(1, 2, 3, 4);

      line.setShape(shape);
      line.setColor(Color.BLUE);
      line.setStyle(GraphConstants.THIN_LINE);
      line.setFacetGrid(true);

      assertSame(shape, line.getShape());
      assertEquals(Color.BLUE, line.getColor());
      assertEquals(GraphConstants.THIN_LINE, line.getStyle());
      assertTrue(line.isFacetGrid());

      line.setFacetGrid(false);
      assertFalse(line.isFacetGrid());
   }

   @Test
   @DisplayName("a line entirely outside the clip is not painted")
   void lineOutsideClipSkipped() {
      newImage();
      GridLine line = new GridLine(new Line2D.Double(0, 100, 50, 100), null, 1);
      line.setColor(Color.RED);
      line.setStyle(GraphConstants.THIN_LINE);
      g.setClip(0, 0, 50, 50);

      line.paint(g);

      assertFalse(anyPainted(0, 199, 0, 199));
   }

   @Test
   @DisplayName("a facet grid line is painted outside the clip and the clip is restored")
   void facetGridIgnoresClip() {
      newImage();
      GridLine line = new GridLine(new Line2D.Double(0, 100, 50, 100), null, 1);
      line.setColor(Color.RED);
      line.setStyle(GraphConstants.THIN_LINE);
      line.setFacetGrid(true);
      g.setClip(0, 0, 50, 50);

      line.paint(g);

      assertTrue(anyPainted(10, 40, 99, 100));
      assertEquals(new Rectangle(0, 0, 50, 50), g.getClipBounds());
   }

   @Test
   @DisplayName("paint leaves the graphics color and stroke as they were")
   void paintRestoresGraphicsState() {
      newImage();
      GridLine line = new GridLine(new Line2D.Double(10, 20, 40, 20), null, 1);
      line.setColor(Color.RED);
      line.setStyle(GraphConstants.THIN_LINE);
      Stroke stroke = new BasicStroke(3f);
      g.setColor(Color.BLUE);
      g.setStroke(stroke);

      line.paint(g);

      assertEquals(Color.BLUE, g.getColor());
      assertEquals(stroke, g.getStroke());
   }

   @Test
   @DisplayName("a line inside the clip is painted in its color along its own row only")
   void lineInsideClipPainted() {
      newImage();
      GridLine line = new GridLine(new Line2D.Double(10, 20, 40, 20), null, 1);
      line.setColor(Color.RED);
      line.setStyle(GraphConstants.THIN_LINE);
      g.setClip(0, 0, 50, 50);

      line.paint(g);

      int rgb = image.getRGB(25, 20) & 0xffffff;
      int rgbAbove = image.getRGB(25, 19) & 0xffffff;
      boolean red = (image.getRGB(25, 20) >>> 24) != 0 && rgb == 0xff0000 ||
         (image.getRGB(25, 19) >>> 24) != 0 && rgbAbove == 0xff0000;

      assertTrue(red, "no red pixel on the line row");
      assertFalse(anyPainted(0, 199, 0, 17), "pixels above the line");
      assertFalse(anyPainted(0, 199, 22, 199), "pixels below the line");
      assertFalse(anyPainted(0, 8, 0, 199), "pixels left of the line");
      assertFalse(anyPainted(42, 199, 0, 199), "pixels right of the line");
   }

   @Test
   @DisplayName("a snapped vector horizontal line lands on the centre of the device row holding its middle")
   void snappedVectorHorizontalLine() {
      VGraph vgraph = plotted(true);
      Line2D tick = drawnOnSvg(lineOn(vgraph, new Line2D.Double(10, 60.75, 150, 60.75)));

      // device y 139.75
      assertDeviceY(139.5, tick);
      assertEquals(10.5, Math.min(tick.getX1(), tick.getX2()), 1e-9);
      assertEquals(150.5, Math.max(tick.getX1(), tick.getX2()), 1e-9);
      // a zero line at a row boundary (device y 101), and a line already on a centre
      assertDeviceY(101.5, drawnOnSvg(lineOn(vgraph, new Line2D.Double(10, 99.5, 150, 99.5))));
      assertDeviceY(140.5, drawnOnSvg(lineOn(vgraph, new Line2D.Double(10, 60, 150, 60))));
   }

   @Test
   @DisplayName("a snapped vector vertical line lands on the centre of the device column holding its middle")
   void snappedVectorVerticalLine() {
      Line2D line = drawnOnSvg(lineOn(plotted(true), new Line2D.Double(137.25, 20, 137.25, 180)));

      // device x 137.75
      assertEquals(137.5, line.getX1(), 1e-9);
      assertEquals(137.5, line.getX2(), 1e-9);
      assertEquals(20.5, Math.min(line.getY1(), line.getY2()), 1e-9);
      assertEquals(180.5, Math.max(line.getY1(), line.getY2()), 1e-9);
   }

   @Test
   @DisplayName("a snapped vector 2px line has both edges on device row boundaries")
   void snappedVectorWideLine() {
      GridLine line = lineOn(plotted(true), new Line2D.Double(10, 60.75, 150, 60.75));
      line.setStyle(GraphConstants.MEDIUM_LINE);

      // device y 139.75: rows 139 and 140
      assertDeviceY(140, drawnOnSvg(line));
   }

   @Test
   @DisplayName("without the chart's flag, or without an axis, a vector line keeps its position")
   void unsnappedVectorLine() {
      assertDeviceY(139.75, drawnOnSvg(lineOn(plotted(false), new Line2D.Double(10, 60.75, 150, 60.75))));

      GridLine border = new GridLine(new Line2D.Double(10, 60.75, 150, 60.75), null, 1);
      border.setColor(Color.RED);
      border.setStyle(GraphConstants.THIN_LINE);
      assertDeviceY(139.75, drawnOnSvg(border));
   }

   @Test
   @DisplayName("a snapped vector diagonal line keeps its end points")
   void snappedVectorDiagonalLine() {
      Shape drawn = drawnShapeOnSvg(lineOn(plotted(true), new Line2D.Double(10, 20, 100, 80.25)));

      assertEquals(List.of(new Point2D.Double(10.5, 180.5), new Point2D.Double(100.5, 120.25)),
                   points(TILE.createTransformedShape(drawn)));
   }

   @Test
   @DisplayName("a raster line paints the same pixels with or without the chart's flag")
   void rasterLineIgnoresTheFlag() {
      VGraph snapped = plotted(true);
      VGraph unsnapped = plotted(false);
      Line2D[] shapes = { new Line2D.Double(10, 60.75, 150, 60.75), new Line2D.Double(10, 99.5, 150, 99.5),
                          new Line2D.Double(137.25, 20, 137.25, 180) };

      for(Line2D shape : shapes) {
         int[] expected = raster(lineOn(unsnapped, (Line2D) shape.clone()));

         assertTrue(Arrays.stream(expected).anyMatch(rgb -> rgb != 0), "premise: painted");
         assertArrayEquals(expected, raster(lineOn(snapped, (Line2D) shape.clone())),
                           shape.getP1() + "-" + shape.getP2());
      }
   }

   @Test
   @DisplayName("a snapped line on an SVG graphics is drawn inside one inetsoft-grid group")
   void snappedSvgLineIsMarked() {
      for(Line2D shape : new Line2D[] { new Line2D.Double(10, 60.75, 150, 60.75),
                                        new Line2D.Double(137.25, 20, 137.25, 180) })
      {
         clearInvocations(support);
         Graphics2D svg = svgGraphics(true);

         lineOn(plotted(true), shape).paint(svg);

         InOrder order = inOrder(support, svg);
         order.verify(support).beginAnnotationGroup(svg, "inetsoft-grid", Map.of());
         order.verify(svg).draw(any());
         order.verify(support).endAnnotationGroup(svg);
         verify(support).beginAnnotationGroup(any(), any(), any());
         verify(support).endAnnotationGroup(any());
      }
   }

   @Test
   @DisplayName("the inetsoft-grid group is closed when drawing the line fails")
   void markedGroupClosedOnFailure() {
      Graphics2D svg = svgGraphics(true);
      doThrow(new IllegalStateException("draw")).when(svg).draw(any());

      assertThrows(IllegalStateException.class,
                   () -> lineOn(plotted(true), new Line2D.Double(10, 60.75, 150, 60.75)).paint(svg));
      verify(support).beginAnnotationGroup(svg, "inetsoft-grid", Map.of());
      verify(support).endAnnotationGroup(svg);
   }

   @Test
   @DisplayName("an unsnapped line, or a snapped one on vector graphics that is not SVG, has no group")
   void unsnappedOrNonSvgLineIsNotMarked() {
      Graphics2D classic = svgGraphics(true);
      lineOn(plotted(false), new Line2D.Double(10, 60.75, 150, 60.75)).paint(classic);
      verify(classic).draw(any());

      GridLine border = new GridLine(new Line2D.Double(10, 60.75, 150, 60.75), null, 1);
      border.setColor(Color.RED);
      border.setStyle(GraphConstants.THIN_LINE);
      Graphics2D noAxis = svgGraphics(true);
      border.paint(noAxis);
      verify(noAxis).draw(any());

      Graphics2D otherVector = svgGraphics(false);
      lineOn(plotted(true), new Line2D.Double(10, 60.75, 150, 60.75)).paint(otherVector);
      verify(otherVector).draw(any());

      verify(support, never()).beginAnnotationGroup(any(), any(), any());
      verify(support, never()).endAnnotationGroup(any());
   }

   @Test
   @DisplayName("a snapped chart's line on a raster has no group")
   void rasterLineIsNotMarked() {
      svgStatic.when(() -> SVGSupport.isSVGContext(any())).thenCallRealMethod();

      int[] pixels = raster(lineOn(plotted(true), new Line2D.Double(10, 60.75, 150, 60.75)));

      assertTrue(Arrays.stream(pixels).anyMatch(rgb -> rgb != 0), "premise: painted");
      verify(support, never()).beginAnnotationGroup(any(), any(), any());
      verify(support, never()).endAnnotationGroup(any());
   }

   // a vector graphics with the plot tile's transform; svg: whether it is an SVG context
   private Graphics2D svgGraphics(boolean svg) {
      Graphics2D g2 = mock(Graphics2D.class);
      when(g2.getTransform()).thenAnswer(inv -> new AffineTransform(TILE));
      when(support.isSVGGraphics(g2)).thenReturn(true);
      svgStatic.when(() -> SVGSupport.isSVGContext(g2)).thenReturn(svg);
      return g2;
   }

   // the plot tile's transform: a half-pixel translate, Y flipped
   private static final AffineTransform TILE = new AffineTransform(1, 0, 0, -1, 0.5, 200.5);

   // a plotted chart, so an axis on it reaches the chart's EGraph
   private static VGraph plotted(boolean snap) {
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("State", "Quantity"));
      graph.setCoordinate(new RectCoord(new CategoricalScale("State"), new LinearScale("Quantity")));
      graph.setGridLineSnap(snap);
      Object[][] rows = { { "State", "Quantity" }, { "NJ", 10 }, { "NY", 20 } };
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(new DefaultDataSet(rows), 0, 0, 200, 200);

      assertEquals(snap, vgraph.getEGraph().isGridLineSnap(), "premise: the plotted chart");
      return vgraph;
   }

   // a thin red grid line on a new axis of the chart, with no grid line transform
   private static GridLine lineOn(VGraph vgraph, Line2D shape) {
      GridLine line = new GridLine(shape, axisOn(vgraph), 1);
      line.setColor(Color.RED);
      line.setStyle(GraphConstants.THIN_LINE);
      return line;
   }

   private static DefaultAxis axisOn(VGraph vgraph) {
      LinearScale scale = new LinearScale("m");
      scale.setMin(0);
      scale.setMax(100);
      return new DefaultAxis(scale, vgraph);
   }

   // the shape the line draws on a vector graphics with the plot tile's transform
   private Shape drawnShapeOnSvg(GridLine line) {
      Graphics2D svg = mock(Graphics2D.class);
      when(svg.getTransform()).thenAnswer(inv -> new AffineTransform(TILE));
      when(support.isSVGGraphics(svg)).thenReturn(true);

      line.paint(svg);

      ArgumentCaptor<Shape> drawn = ArgumentCaptor.forClass(Shape.class);
      verify(svg).draw(drawn.capture());
      return drawn.getValue();
   }

   // the straight line drawn on a vector graphics, in device space
   private Line2D drawnOnSvg(GridLine line) {
      Line2D user = assertInstanceOf(Line2D.class, drawnShapeOnSvg(line));
      return new Line2D.Double(TILE.transform(user.getP1(), null), TILE.transform(user.getP2(), null));
   }

   // the pixels the line paints on an image with the plot tile's transform
   private static int[] raster(GridLine line) {
      BufferedImage img = new BufferedImage(200, 210, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g2 = img.createGraphics();
      g2.transform(TILE);
      line.paint(g2);
      g2.dispose();
      return img.getRGB(0, 0, 200, 210, null, 0, 200);
   }

   private static void assertDeviceY(double y, Line2D device) {
      assertEquals(y, device.getY1(), 1e-9, "y1");
      assertEquals(y, device.getY2(), 1e-9, "y2");
   }

   private static List<Point2D> points(Shape shape) {
      List<Point2D> points = new ArrayList<>();
      double[] pt = new double[6];

      for(PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
         it.currentSegment(pt);
         points.add(new Point2D.Double(pt[0], pt[1]));
      }

      return points;
   }
}
