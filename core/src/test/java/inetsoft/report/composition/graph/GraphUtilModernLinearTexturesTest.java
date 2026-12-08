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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.*;
import inetsoft.graph.element.IntervalElement;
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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83518 (A11, A10): in a modern chart the Linear frames draw upright patterns, except in a
 * 3D bar, 3D bar stack or 3D pie, which keep today's stripes. The Static and Categorical frames
 * keep the modern patterns in 3D as before (Bug #82588).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphUtilModernLinearTexturesTest {
   private static EGraph graph(Coordinate coord, TextureFrame frame) {
      EGraph graph = new EGraph();
      graph.setCoordinate(coord);
      IntervalElement elem = new IntervalElement();
      elem.setTextureFrame(frame);
      graph.addElement(elem);
      return graph;
   }

   private static LeftTiltTextureFrame left() {
      LeftTiltTextureFrame frame = new LeftTiltTextureFrame();
      frame.setScale(new LinearScale(0, 100));
      return frame;
   }

   private static Coordinate rect() {
      return new RectCoord(new LinearScale(0, 1), new LinearScale(0, 1));
   }

   private static Coordinate rect25() {
      return new Rect25Coord(new LinearScale(0, 1), new LinearScale(0, 1));
   }

   @Test
   @DisplayName("A10 a flat modern chart: the Linear frame hands out generated tiles")
   void flatChartIsModern() {
      LeftTiltTextureFrame frame = left();
      GraphUtil.setModernTextures(graph(rect(), frame));

      assertTrue(frame.isModernPatterns());
      assertEquals(GTexture.Kind.LEFT_TILT, frame.getTexture((Object) 50).getKind());
   }

   @Test
   @DisplayName("T13 R7.6 a script reading a Linear frame before the modern flag is set gets the classic output; a frame the script puts on an element gets the new look once the flag is set")
   void scriptReadsAreClassic() {
      // VGraphPair runs the chart script first and calls GraphUtil.setModernTextures on the final
      // graph afterwards. The script path itself is not driven here (it needs a viewsheet
      // sandbox); this is the seam it uses: the read before the flag, then the flag.
      LeftTiltTextureFrame read = left();
      GTexture seen = read.getTexture((Object) 50);
      assertEquals(GTexture.Kind.NONE, seen.getKind(), "script read: classic output");
      assertEquals(new GTexture((int) (2 + 10 * (1 - 0.5)), 3 * Math.PI / 4, 1), seen);

      // a frame the script put on an element
      LeftTiltTextureFrame scripted = left();
      EGraph graph = graph(rect(), scripted);
      assertEquals(GTexture.Kind.NONE, scripted.getTexture((Object) 50).getKind());
      GraphUtil.setModernTextures(graph);
      assertEquals(GTexture.Kind.LEFT_TILT, scripted.getTexture((Object) 50).getKind());

      // the earlier read stays what it was
      assertEquals(GTexture.Kind.NONE, seen.getKind());
      // a read after the flag, on the same frame, is the new look
      assertEquals(GTexture.Kind.LEFT_TILT, scripted.getTexture((Object) 50).getKind());
   }

   @Test
   @DisplayName("A11 3D bar and 3D bar stack (Rect25Coord): the Linear frame keeps today's stripes")
   void threeDBarKeepsStripes() {
      LeftTiltTextureFrame frame = left();
      GraphUtil.setModernTextures(graph(rect25(), frame));

      assertTrue(frame.isModernPatterns());
      assertTrue(frame.isThreeD());
      assertEquals(GTexture.Kind.NONE, frame.getTexture((Object) 50).getKind());
   }

   @Test
   @DisplayName("A11 3D pie (a polar coordinate over a Rect25Coord): the Linear frame keeps today's stripes")
   void threeDPieKeepsStripes() {
      LeftTiltTextureFrame frame = left();
      GraphUtil.setModernTextures(graph(new PolarCoord(rect25()), frame));

      assertTrue(frame.isThreeD());
      assertEquals(GTexture.Kind.NONE, frame.getTexture((Object) 50).getKind());
   }

   @Test
   @DisplayName("A11 a facet of 3D coordinates is 3D; a facet of flat ones is not")
   void facets() {
      assertTrue(GraphUtil.is3D(new FacetCoord(rect(), rect25())));
      assertFalse(GraphUtil.is3D(new FacetCoord(rect(), rect())));
      assertFalse(GraphUtil.is3D(new PolarCoord(rect())));
      assertFalse(GraphUtil.is3D(null));
   }

   @Test
   @DisplayName("A11 the Static frame keeps the modern pattern in 3D, as before")
   void staticFrameStaysModernIn3D() {
      StaticTextureFrame frame = new StaticTextureFrame(GTexture.PATTERN_3);
      GraphUtil.setModernTextures(graph(rect25(), frame));

      assertSame(GTexture.modernOf(GTexture.PATTERN_3), frame.getTexture((Object) 1));
   }

   @Test
   @DisplayName("A11 a stacked measures frame in 3D reaches its delegates")
   void stackedFrameIn3D() {
      LeftTiltTextureFrame delegate = left();
      StackedMeasuresTextureFrame stacked = new StackedMeasuresTextureFrame(left());
      stacked.setFrame("m1", delegate);
      GraphUtil.setModernTextures(graph(rect25(), stacked));

      assertTrue(delegate.isThreeD());
      assertEquals(GTexture.Kind.NONE, delegate.getTexture((Object) 50).getKind());
   }
}
