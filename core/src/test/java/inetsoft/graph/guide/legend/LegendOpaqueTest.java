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
package inetsoft.graph.guide.legend;

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.AreaElement;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A legend copies its element's alpha onto every symbol and onto a colour band. With the opaque
 * flag on, the symbols and the band draw solid whatever the element's alpha.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendOpaqueTest {
   @Test
   void theFlagIsOffByDefault() {
      assertFalse(new EGraph().isLegendOpaque());
   }

   @Test
   void anOpaqueLegendDrawsItsSwatchesSolid() {
      List<ColorLegendItem> items = items(chart(true, elem -> elem.setColorFrame(
         new CategoricalColorFrame("Name"))), ColorLegendItem.class);

      for(ColorLegendItem item : items) {
         assertEquals(255, swatchAlpha(item), item.toString());
      }
   }

   @Test
   void aLegendWithoutTheFlagKeepsTheElementsAlpha() {
      List<ColorLegendItem> items = items(chart(false, elem -> elem.setColorFrame(
         new CategoricalColorFrame("Name"))), ColorLegendItem.class);

      for(ColorLegendItem item : items) {
         assertEquals(ALPHA_255, swatchAlpha(item), 1, item.toString());
      }
   }

   @Test
   void anOpaqueLegendDrawsItsBandSolid() {
      assertEquals(255, bandAlpha(chart(true, elem -> elem.setColorFrame(
         new GradientColorFrame("Sales")))));
   }

   @Test
   void aBandWithoutTheFlagKeepsTheElementsAlpha() {
      assertEquals(ALPHA_255, bandAlpha(chart(false, elem -> elem.setColorFrame(
         new GradientColorFrame("Sales")))), 1);
   }

   @Test
   void theFlagCoversSizeAndLineLegends() {
      Consumer<GraphElement> frames = elem -> {
         elem.setSizeFrame(new LinearSizeFrame("Sales"));
         elem.setLineFrame(new CategoricalLineFrame("Name"));
      };

      for(boolean opaque : new boolean[] { true, false }) {
         VGraph vgraph = chart(opaque, frames);
         List<LegendItem> items = new ArrayList<>();
         items.addAll(items(vgraph, SizeLegendItem.class));
         items.addAll(items(vgraph, LineLegendItem.class));
         assertTrue(items.stream().anyMatch(SizeLegendItem.class::isInstance),
                    "premise: a size legend");
         assertTrue(items.stream().anyMatch(LineLegendItem.class::isInstance),
                    "premise: a line legend");

         for(LegendItem item : items) {
            assertNotNull(item.getSymbolColor(), "premise: a symbol colour " + item);
            assertEquals(opaque ? 255 : ALPHA_255, item.getSymbolColor().getAlpha(), 1,
                         opaque + " " + item);
         }
      }
   }

   // an area per name at 30%, the legend on the right
   private static VGraph chart(boolean opaque, Consumer<GraphElement> frames) {
      Object[][] rows = {
         { "Name", "Sales" }, { "North", 30 }, { "South", 20 }, { "East", 10 } };
      EGraph graph = new EGraph();
      AreaElement elem = new AreaElement("Name", "Sales");
      elem.setHint(GraphElement.HINT_ALPHA, ALPHA);
      frames.accept(elem);
      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("Name"), new LinearScale("Sales")));
      graph.setLegendLayout(GraphConstants.RIGHT);
      graph.setLegendOpaque(opaque);

      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, 420, 280);
   }

   private static <T> List<T> items(VGraph vgraph, Class<T> type) {
      List<T> items = new ArrayList<>();

      for(Legend legend : legends(vgraph)) {
         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(type.isInstance(legend.getVisual(j))) {
               items.add(type.cast(legend.getVisual(j)));
            }
         }
      }

      assertFalse(items.isEmpty(), "premise: legend items " + type.getSimpleName());
      return items;
   }

   private static List<Legend> legends(VGraph vgraph) {
      LegendGroup group = vgraph.getLegendGroup();
      assertNotNull(group, "premise: a legend");
      List<Legend> legends = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         legends.add(group.getLegend(i));
      }

      return legends;
   }

   // the alpha the swatch paints with
   private static int swatchAlpha(ColorLegendItem item) {
      return maxAlpha(g -> item.paintSymbol(g, 4, 4), 40, 40);
   }

   private static int bandAlpha(VGraph vgraph) {
      for(Legend legend : legends(vgraph)) {
         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof ColorLegendBand band) {
               int w = (int) vgraph.getSize().getWidth() + 40;
               int h = (int) vgraph.getSize().getHeight() + 40;
               return maxAlpha(g -> {
                  g.translate(20, 20);
                  band.paint(g);
               }, w, h);
            }
         }
      }

      return fail("premise: a colour band");
   }

   // the highest alpha painted on a clear image
   private static int maxAlpha(Consumer<Graphics2D> painter, int w, int h) {
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      painter.accept(g);
      g.dispose();
      int max = 0;

      for(int y = 0; y < h; y++) {
         for(int x = 0; x < w; x++) {
            max = Math.max(max, img.getRGB(x, y) >>> 24);
         }
      }

      assertTrue(max > 0, "premise: something painted");
      return max;
   }

   private static final double ALPHA = 0.3;
   private static final int ALPHA_255 = (int) Math.round(ALPHA * 255);
}
