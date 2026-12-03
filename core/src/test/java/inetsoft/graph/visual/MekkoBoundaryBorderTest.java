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
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.MekkoCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.MekkoElement;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cells of a marimekko that touch the plot boundary draw one crisp white line on the outermost
 * whole pixel of the plot, and their fill stops at that line, so nothing of a cell shows outside
 * the border. The SVG plot tiles are translated by half a pixel, which a graph space inset cannot
 * account for, so the line is placed in device pixels.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MekkoBoundaryBorderTest {
   // a background that is neither white nor any cell colour
   private static final int BG = new Color(200, 220, 255).getRGB() & 0xFFFFFF;
   private static final int WHITE = 0xFFFFFF;

   /**
    * @param offset the translate of the graphics: 0 for a plain image, 0.5 for an SVG tile.
    */
   @ParameterizedTest
   @ValueSource(doubles = { 0.0, 0.5 })
   void theBorderIsOneWholePixelLineOnEveryEdgeWithNoFillOutsideIt(double offset) {
      Chart chart = chart(offset);
      Rectangle2D pb = chart.plot;
      int left = (int) Math.ceil(pb.getMinX() + offset - 1e-6);
      int right = (int) Math.floor(pb.getMaxX() + offset + 1e-6);
      int top = (int) Math.ceil(pb.getMinY() + offset - 1e-6);
      int bottom = (int) Math.floor(pb.getMaxY() + offset + 1e-6);
      // inside the first column / first row, away from the interior seams
      int midY = (int) (pb.getCenterY() + offset);
      int xIn = left + 40;

      // left: nothing outside, one white pixel, then the cell
      assertEquals(BG, rgb(chart, left - 1, midY), "outside the left border");
      assertEquals(WHITE, rgb(chart, left, midY), "left border");
      assertCell(rgb(chart, left + 1, midY), "inside the left border");

      // right
      assertEquals(BG, rgb(chart, right, midY), "outside the right border");
      assertEquals(WHITE, rgb(chart, right - 1, midY), "right border");
      assertCell(rgb(chart, right - 2, midY), "inside the right border");

      // top
      assertEquals(BG, rgb(chart, xIn, top - 1), "outside the top border");
      assertEquals(WHITE, rgb(chart, xIn, top), "top border");
      assertCell(rgb(chart, xIn, top + 1), "inside the top border");

      // bottom
      assertEquals(BG, rgb(chart, xIn, bottom), "outside the bottom border");
      assertEquals(WHITE, rgb(chart, xIn, bottom - 1), "bottom border");
      assertCell(rgb(chart, xIn, bottom - 2), "inside the bottom border");
   }

   @ParameterizedTest
   @ValueSource(doubles = { 0.0, 0.5 })
   void theCornersJoinIntoOneFrame(double offset) {
      Chart chart = chart(offset);
      Rectangle2D pb = chart.plot;
      int left = (int) Math.ceil(pb.getMinX() + offset - 1e-6);
      int right = (int) Math.floor(pb.getMaxX() + offset + 1e-6);
      int top = (int) Math.ceil(pb.getMinY() + offset - 1e-6);
      int bottom = (int) Math.floor(pb.getMaxY() + offset + 1e-6);

      assertEquals(WHITE, rgb(chart, left, top), "top left corner");
      assertEquals(WHITE, rgb(chart, right - 1, top), "top right corner");
      assertEquals(WHITE, rgb(chart, left, bottom - 1), "bottom left corner");
      assertEquals(WHITE, rgb(chart, right - 1, bottom - 1), "bottom right corner");
   }

   private static void assertCell(int rgb, String message) {
      assertNotEquals(WHITE, rgb, message + ": not the border");
      assertNotEquals(BG, rgb, message + ": not the background");
   }

   private static int rgb(Chart chart, int x, int y) {
      return chart.image.getRGB(x, y) & 0xFFFFFF;
   }

   private static Chart chart(double offset) {
      Object[][] rows = {
         { "Status", "Type", "Val" },
         { "Accepted", "A", 50 }, { "Accepted", "B", 4 }, { "Accepted", "C", 20 },
         { "Accepted", "D", 18 },
         { "Denied", "A", 21 }, { "Denied", "B", 2 }, { "Denied", "C", 9 }, { "Denied", "D", 6 },
         { "In Progress", "A", 23 }, { "In Progress", "B", 6 }, { "In Progress", "C", 8 },
         { "In Progress", "D", 11 }
      };
      EGraph graph = new EGraph();
      MekkoElement elem = new MekkoElement("Status", "Type", "Val");
      elem.setColorFrame(new CategoricalColorFrame("Type"));
      graph.addElement(elem);
      graph.setCoordinate(new MekkoCoord("Status", "Val"));
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(new DefaultDataSet(rows), 0, 0, 520, 300);
      List<MekkoVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof MekkoVO vo) {
            vos.add(vo);
         }
      }

      assertEquals(12, vos.size(), "premise: one cell per status and type");

      // the cells alone, in paint order (the axes need vector graphics support)
      Collections.sort(vos);

      BufferedImage image = new BufferedImage(520, 300, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.setColor(new Color(BG));
      g.fillRect(0, 0, 520, 300);
      g.translate(offset, offset);
      vos.forEach(vo -> vo.paint(g));
      g.dispose();

      return new Chart(vgraph.getPlotBounds(), image);
   }

   private record Chart(Rectangle2D plot, BufferedImage image) {
   }
}
