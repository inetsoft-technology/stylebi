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
package inetsoft.util.graphics.animation;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.visual.LineVO;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A line with a series fill, rendered to SVG as the inline chart and the SVG export are: the fill
 * is a nested inetsoft-line-fill group of the line's annotation group, after the line, so the
 * line stays the group's first path; the animation then wipes it in with its line.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LineSeriesFillSvgTest {
   @Test
   void theFillIsANestedGroupAfterItsLine() {
      Element line = only(byClass(render(0.06), SVGSupport.ANNOTATION_LINE));
      Element linePath = firstPath(line);
      Element fill = only(byClass(line, SVGSupport.ANNOTATION_LINE_FILL));

      assertEquals("none", inherited(linePath, "fill"), "the first path is the stroked line");
      assertSame(line, fill.getParentNode(), "the fill is in the line's own group");

      // the group's first path in document order is outside the fill, so the fill follows it
      for(Node n = linePath; n != null; n = n.getParentNode()) {
         assertNotSame(fill, n, "the line path must come before the fill");
      }

      Element fillPath = firstPath(fill);
      assertNotNull(fillPath, "the fill path");
      assertEquals("rgb(" + line.getAttribute("data-" + SVGSupport.ATTR_COLOR) + ")",
                   inherited(fillPath, "fill").replace(" ", ""), "the series color");
      assertEquals(Math.round(0.06 * 255) / 255.0,
                   Double.parseDouble(inherited(fillPath, "fill-opacity")), 0.002);
   }

   @Test
   void aLineWithoutTheFillRendersNoFillGroup() {
      Element root = render(0);

      assertEquals(1, byClass(root, SVGSupport.ANNOTATION_LINE).size(), "premise: the line");
      assertTrue(byClass(root, SVGSupport.ANNOTATION_LINE_FILL).isEmpty());
   }

   @Test
   void theAnimationWipesTheRenderedFillInWithItsLine() {
      Element root = render(0.06);
      SVGAnimationDOMInjector.injectAnimation(root, SVGSupport.ANIMATION_LINE);
      Element line = only(byClass(root, SVGSupport.ANNOTATION_LINE));
      Element fill = only(byClass(line, SVGSupport.ANNOTATION_LINE_FILL));

      assertTrue(firstPath(line).getAttribute("style").contains("inetsoft-line-draw"),
                 "the line draws on");
      assertTrue(fill.getAttribute("style").contains("inetsoft-line-wipe"),
                 "the fill wipes in with it");
   }

   // ---- harness

   private static Element render(double alpha) {
      Object[][] rows = { { "x", "y" }, { 1.0, 30.0 }, { 2.0, 60.0 }, { 3.0, 20.0 } };
      EGraph egraph = new EGraph();
      LineElement elem = new LineElement("x", "y");
      elem.setSeriesFillAlpha(alpha);
      elem.setSeriesFillMax(5);
      egraph.addElement(elem);
      VGraph vg = Plotter.getPlotter(egraph).plotAndLayout(new DefaultDataSet(rows),
                                                           0, 0, 400, 240);
      LineVO vo = null;

      for(int i = 0; i < vg.getVisualCount(); i++) {
         if(vg.getVisual(i) instanceof LineVO line) {
            vo = line;
         }
      }

      assertNotNull(vo, "premise: the line");
      SVGSupport svg = SVGSupport.getInstance();
      Graphics2D g = svg.createSVGGraphics();
      vo.paint(g);
      return svg.getSVGRootElement(g);
   }

   private static List<Element> byClass(Element root, String cls) {
      List<Element> found = new ArrayList<>();
      NodeList all = root.getElementsByTagNameNS("*", "g");

      for(int i = 0; i < all.getLength(); i++) {
         Element g = (Element) all.item(i);

         if(cls.equals(g.getAttribute("class"))) {
            found.add(g);
         }
      }

      return found;
   }

   private static Element only(List<Element> elems) {
      assertEquals(1, elems.size());
      return elems.get(0);
   }

   private static Element firstPath(Element el) {
      NodeList paths = el.getElementsByTagNameNS("*", "path");
      return paths.getLength() == 0 ? null : (Element) paths.item(0);
   }

   // a presentation attribute or style property on the element or its nearest ancestor
   private static String inherited(Element el, String name) {
      for(Node n = el; n instanceof Element e; n = n.getParentNode()) {
         if(!e.getAttribute(name).isEmpty()) {
            return e.getAttribute(name);
         }

         for(String decl : e.getAttribute("style").split(";")) {
            String[] kv = decl.split(":", 2);

            if(kv.length == 2 && kv[0].trim().equals(name)) {
               return kv[1].trim();
            }
         }
      }

      return null;
   }
}
