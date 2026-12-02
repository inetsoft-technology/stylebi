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
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.internal.GDefaults;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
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
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A legend title row with a fill of its own paints that fill once when the spec says so
 * (rows D21, D23, E3, E6b, T5, T6).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendTitleFillOnceTest {
   // the default dark export card
   private static final Color CARD = new Color(0x313033);
   // #FFCC00 at alpha 50 (128/255) over the card: once, and twice
   private static final Color ONCE = new Color(0x987E19);
   private static final Color TWICE = new Color(0xCCA50C);

   // Batik is not on the core test classpath, but text painting asks SVGSupport whether the
   // graphics is SVG. Seed a stub (not SVG) and restore the cache after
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

   // D21
   @Test
   void theFieldDefaultsOffAndTakesPartInCloneEqualsAndHash() throws Exception {
      LegendSpec spec = new LegendSpec();
      assertFalse(spec.isTitleFillOnce());

      int hashOff = spec.hashCode();
      spec.setTitleFillOnce(true);
      assertNotEquals(hashOff, spec.hashCode(), "part of hashCode");

      LegendSpec copy = spec.clone();
      assertTrue(copy.isTitleFillOnce());
      assertEquals(spec, copy);

      copy.setTitleFillOnce(false);
      assertNotEquals(spec, copy);

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(spec);
      }

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
      {
         assertTrue(((LegendSpec) in.readObject()).isTitleFillOnce());
      }
   }

   // T6, E3: a title fill of its own is painted once on a flagged spec
   @Test
   void aTitleFillIsPaintedOnceWhenTheSpecSaysSo() {
      assertEquals(ONCE, titleLabelColor(true));
   }

   // T6, E6b: without the flag (classic and report charts) the row is painted as today
   @Test
   void withoutTheFlagTheLabelFillsItsBoxAgain() {
      assertEquals(TWICE, titleLabelColor(false));
   }

   // the commonest colour inside the title label's box, which glyphs cover only in part
   private static Color titleLabelColor(boolean once) {
      Object[][] rows = { { "Name", "Sales" }, { "North", 30 }, { "South", 20 } };
      CategoricalColorFrame frame = new CategoricalColorFrame("Name");
      LegendSpec spec = frame.getLegendSpec();
      spec.getTitleTextSpec().setBackground(new Color(0xFF, 0xCC, 0x00, 128));
      spec.setTitleFillOnce(once);

      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement("Name", "Sales");
      elem.setColorFrame(frame);
      graph.addElement(elem);
      graph.setCoordinate(new RectCoord(new CategoricalScale("Name"), new LinearScale("Sales")));
      graph.setLegendLayout(GraphConstants.RIGHT);

      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(
         new DefaultDataSet(rows), 0, 0, 420, 280);
      LegendGroup group = vgraph.getLegendGroup();
      assertNotNull(group, "premise: a legend");
      Legend legend = group.getLegend(0);
      VLabel title = legend.getTitle();
      assertNotNull(title, "premise: a title");

      BufferedImage image = new BufferedImage(420, 280, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = image.createGraphics();
      g.setColor(CARD);
      g.fillRect(0, 0, 420, 280);
      // as VGraph.paintGraph: graph coordinates have y up
      g.translate(0, 280);
      g.transform(GDefaults.FLIPY);
      legend.paint(g);
      g.dispose();

      Rectangle2D box = title.getBounds();
      Map<Integer, Integer> counts = new HashMap<>();

      for(int x = (int) Math.ceil(box.getMinX()) + 1; x < (int) box.getMaxX() - 1; x++) {
         for(int y = (int) Math.ceil(box.getMinY()) + 1; y < (int) box.getMaxY() - 1; y++) {
            int iy = 279 - y;

            if(x >= 0 && x < 420 && iy >= 0 && iy < 280) {
               counts.merge(image.getRGB(x, iy) & 0xFFFFFF, 1, Integer::sum);
            }
         }
      }

      assertFalse(counts.isEmpty(), "premise: the label box is inside the image");
      int mode = counts.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
      return near(new Color(mode), once ? ONCE : TWICE);
   }

   // the composite may differ by one unit per channel from the 8-bit model
   private static Color near(Color actual, Color expected) {
      boolean close = Math.abs(actual.getRed() - expected.getRed()) <= 1 &&
         Math.abs(actual.getGreen() - expected.getGreen()) <= 1 &&
         Math.abs(actual.getBlue() - expected.getBlue()) <= 1;
      return close ? expected : actual;
   }
}
