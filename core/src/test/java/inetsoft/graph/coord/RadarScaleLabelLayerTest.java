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
import inetsoft.graph.GraphPaintContext;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.Visualizable;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.AreaElement;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.GridLine;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.AreaVO;
import inetsoft.graph.visual.LineVO;
import inetsoft.graph.visual.VisualObject;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The scale labels and ticks of a radar's spokes against its series: on a modern radar they
 * paint over the lines; a classic radar keeps its layers.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RadarScaleLabelLayerTest {
   @Test
   void modernSpokeAxesSitAboveTheLines() {
      VGraph vgraph = radar(true, false, PolarCoord::new);
      List<VisualObject> series = GTool.getVOs(vgraph);
      List<DefaultAxis> spokes = spokesOf(vgraph);

      assertEquals(3, series.size(), "premise: three series");
      assertTrue(series.stream().allMatch(vo -> vo instanceof LineVO && !(vo instanceof AreaVO)),
                 "premise: line series " + series);
      assertEquals(3, spokes.size(), "premise: three spokes");

      for(DefaultAxis spoke : spokes) {
         assertEquals(GDefaults.AXIS_Z_INDEX, spoke.getZIndex(), spoke.toString());
         assertTrue(spoke.isLineAsGrid(), "the spoke line stays a grid line: " + spoke);

         for(VisualObject vo : series) {
            assertTrue(spoke.getZIndex() > vo.getZIndex(),
                       "spoke z " + spoke.getZIndex() + ", series z " + vo.getZIndex());
         }
      }
   }

   @Test
   void classicSpokeAxesKeepTheirLayer() {
      for(boolean area : new boolean[] { false, true }) {
         List<DefaultAxis> spokes = spokesOf(radar(false, area, PolarCoord::new));

         assertEquals(3, spokes.size(), "premise: three spokes");

         for(DefaultAxis spoke : spokes) {
            assertEquals(GDefaults.VO_Z_INDEX + 1, spoke.getZIndex(), "area " + area);
            assertFalse(spoke.isLineAsGrid(), "area " + area);
         }
      }
   }

   @Test
   void aHiddenSpokeOnAModernRadarStaysHidden() {
      // the first spoke axis is hidden before layout
      Function<Coordinate, PolarCoord> hiding = inner -> new PolarCoord(inner) {
         @Override
         public void createAxis(VGraph vgraph) {
            super.createAxis(vgraph);
            firstSpoke(getAxes(false)).setZIndex(-1);
         }
      };
      VGraph vgraph = radar(true, false, hiding);
      PolarCoord polar = (PolarCoord) vgraph.getCoordinate();
      DefaultAxis hidden = firstSpoke(polar.getAxes(false));
      GridLine web = polar.getWebLines().stream()
         .filter(line -> line.getAxis() == hidden)
         .findFirst()
         .orElseThrow(() -> new AssertionError("premise: the hidden spoke has a web line"));

      assertTrue(hidden.getZIndex() < 0, "spoke z " + hidden.getZIndex());
      assertTrue(web.getZIndex() < 0, "web line z " + web.getZIndex());

      for(DefaultAxis spoke : spokesOf(vgraph)) {
         if(spoke != hidden) {
            assertEquals(GDefaults.AXIS_Z_INDEX, spoke.getZIndex(), spoke.toString());
         }
      }
   }

   @Test
   void modernScaleLabelsPaintAfterTheLines() {
      List<Visualizable> order = paintOrder(radar(true, false, PolarCoord::new));
      int lastLine = lastIndex(order, LineVO.class);
      int firstSpoke = firstIndex(order, DefaultAxis.class);

      assertTrue(lastLine >= 0 && firstSpoke >= 0, "premise: lines and spokes paint " + order);
      assertTrue(firstSpoke > lastLine,
                 "first spoke axis at " + firstSpoke + ", last line at " + lastLine);
   }

   @Test
   void classicScaleLabelsKeepTheirPaintOrder() {
      List<Visualizable> order = paintOrder(radar(false, false, PolarCoord::new));
      int firstLine = firstIndex(order, LineVO.class);
      int lastSpoke = lastIndex(order, DefaultAxis.class);

      assertTrue(firstLine >= 0 && lastSpoke >= 0, "premise: lines and spokes paint " + order);
      assertTrue(lastSpoke < firstLine,
                 "last spoke axis at " + lastSpoke + ", first line at " + firstLine);
   }

   @Test
   void filledRadarScaleLabelsStillPaintAfterTheFills() {
      for(boolean modern : new boolean[] { true, false }) {
         List<Visualizable> order = paintOrder(radar(modern, true, PolarCoord::new));
         int lastArea = lastIndex(order, AreaVO.class);
         int firstSpoke = firstIndex(order, DefaultAxis.class);

         assertTrue(lastArea >= 0 && firstSpoke >= 0, "premise: fills and spokes paint");
         assertTrue(firstSpoke > lastArea, "modern " + modern + ": first spoke axis at " +
                    firstSpoke + ", last fill at " + lastArea);
      }
   }

   // the top-level visuals in the order the graph paints them, as an SVG lists them
   private static List<Visualizable> paintOrder(VGraph vgraph) {
      List<Visualizable> order = new ArrayList<>();
      GraphPaintContext ctx = new GraphPaintContext() {
         @Override
         public boolean paintLegends() {
            return true;
         }

         @Override
         public boolean paintTitles() {
            return true;
         }

         @Override
         public boolean paintVisual(Visualizable visual) {
            order.add(visual);
            return true;
         }
      };
      Graphics2D g = new BufferedImage(400, 240, BufferedImage.TYPE_INT_ARGB).createGraphics();
      // a stub for Batik, which the core tests lack
      SVGSupport saved = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);

      try {
         vgraph.paint(g, ctx);
      }
      finally {
         SVGSupport._CACHE[0] = saved;
         g.dispose();
      }

      return order;
   }

   private static int firstIndex(List<Visualizable> order, Class<?> type) {
      for(int i = 0; i < order.size(); i++) {
         if(type.isInstance(order.get(i))) {
            return i;
         }
      }

      return -1;
   }

   private static int lastIndex(List<Visualizable> order, Class<?> type) {
      for(int i = order.size() - 1; i >= 0; i--) {
         if(type.isInstance(order.get(i))) {
            return i;
         }
      }

      return -1;
   }

   private static DefaultAxis firstSpoke(Axis[] axes) {
      for(Axis axis : axes) {
         if(axis instanceof DefaultAxis spoke) {
            return spoke;
         }
      }

      throw new AssertionError("no spoke axis");
   }

   private static List<DefaultAxis> spokesOf(VGraph vgraph) {
      List<DefaultAxis> spokes = new ArrayList<>();

      for(Axis axis : vgraph.getCoordinate().getAxes(false)) {
         if(axis instanceof DefaultAxis spoke) {
            spokes.add(spoke);
         }
      }

      return spokes;
   }

   // a 400x240 three-series radar over three measures of unequal scale, set up as the generator
   // sets up a modern or a classic radar
   private static VGraph radar(boolean modern, boolean area,
                               Function<Coordinate, PolarCoord> polarOf)
   {
      double[] max = { 100, 7, 2000 };
      int n = max.length;
      String[] names = new String[n];
      Scale[] scales = new Scale[n];
      Object[][] rows = new Object[4][];

      rows[0] = names;

      for(int r = 1; r < rows.length; r++) {
         rows[r] = new Object[n];
      }

      for(int i = 0; i < n; i++) {
         names[i] = "m" + i;
         LinearScale scale = new LinearScale(names[i]);
         scale.setMin(0);
         scale.setMax(max[i]);
         scales[i] = scale;

         // series near the outer ring, where the scale labels sit
         for(int r = 1; r < rows.length; r++) {
            rows[r][i] = max[i] * (0.65 + 0.15 * (r - 1));
         }
      }

      EGraph graph = new EGraph();
      GraphElement elem = area ? new AreaElement() : new LineElement();

      for(String name : names) {
         elem.addDim(name);
      }

      graph.addElement(elem);
      ParallelCoord inner = new ParallelCoord(scales);
      // the outer ring line a generated radar shows
      inner.getAxisLabelScale().getAxisSpec().setLineVisible(true);
      PolarCoord polar = polarOf.apply(inner);
      polar.setSpokeLabelRule(modern);

      if(modern) {
         polar.setWebGrid(true);
         polar.setSidesFromSpokes(true);
         polar.setModernWeb(true);
         inner.setEvenRings(true);
      }

      graph.setCoordinate(polar);
      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, 400, 240);
   }
}
