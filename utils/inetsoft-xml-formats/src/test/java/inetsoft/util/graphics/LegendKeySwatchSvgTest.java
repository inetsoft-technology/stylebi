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
package inetsoft.util.graphics;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.composition.graph.ChartKeyTable;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A key swatch is drawn once as SVG, as the legend paints its item.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendKeySwatchSvgTest {
   @Test
   void aColorSwatchIsOneFilledSquare() throws Exception {
      String svg = firstSwatch(graph(new IntervalElement(), false), 12);

      assertNotNull(svg);
      assertTrue(svg.contains("viewBox=\"0 0 12 12\""), svg);
      Element root = parse(svg);
      assertEquals("svg", root.getLocalName(), svg);
      // an <img> draws only a namespaced SVG
      assertEquals(SVG_NS, root.getNamespaceURI(), svg);
      List<Element> shapes = shapes(root);
      assertEquals(1, shapes.size(), svg);
      assertNotEquals("none", inherited(shapes.get(0), "fill"), svg);
   }

   @Test
   void aColorSwatchIsMadeAtItsHeight() throws Exception {
      String svg = firstSwatch(graph(new IntervalElement(), false), 8);

      assertNotNull(svg);
      Element root = parse(svg);
      assertEquals("8", root.getAttribute("width"), svg);
      assertEquals("8", root.getAttribute("height"), svg);
      assertEquals("0 0 8 8", root.getAttribute("viewBox"), svg);
      BufferedImage image = render(svg);
      assertEquals(8, coverage(image, 4), 0.05, "the square fills its height: " + svg);
   }

   @Test
   void aLineSwatchKeepsTheLineRatio() throws Exception {
      String svg = firstSwatch(graph(new LineElement(), true), 8);

      assertNotNull(svg);
      Element root = parse(svg);
      assertEquals("svg", root.getLocalName(), svg);
      assertEquals(SVG_NS, root.getNamespaceURI(), svg);
      assertEquals("20", root.getAttribute("width"), svg);
      assertEquals("8", root.getAttribute("height"), svg);
      assertEquals("0 0 20 8", root.getAttribute("viewBox"), svg);
   }

   @Test
   void aLineSwatchKeepsTheLegendsLineWidth() throws Exception {
      EGraph graph = graph(new LineElement(), true);
      LineFrame frame = (LineFrame) graph.getKeyFrames()[0];
      Object first = Legend.createLegend(frame, graph).getRowItems().get(0).getValue();
      double lineWidth = frame.getLine(first).getLineWidth();
      String svg = firstSwatch(graph, 8);

      assertNotNull(svg);
      BufferedImage image = render(svg);
      assertEquals(20, image.getWidth(), svg);
      assertEquals(8, image.getHeight(), svg);
      assertEquals(lineWidth, coverage(image, 10), 0.05, "line width: " + svg);
   }

   @Test
   void tablesOfOneGraphAreEqual() {
      EGraph graph = graph(new IntervalElement(), false);

      assertEquals(ChartKeyTable.of(graph, 12), ChartKeyTable.of(graph, 12));
      assertEquals(ChartKeyTable.of(graph, 12).hashCode(), ChartKeyTable.of(graph, 12).hashCode());
      assertNotEquals(ChartKeyTable.of(graph, 12), ChartKeyTable.of(graph, 14));
   }

   private static String firstSwatch(EGraph graph, int height) {
      return ChartKeyTable.of(graph, 12).entries().get(0).swatch().svg(height);
   }

   // the SVG drawn at its own size
   private static BufferedImage render(String svg) throws Exception {
      Image image = SVGSupport.getInstance().getSVGImage(
         new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)), 0, 0, 0, 0);
      return assertInstanceOf(BufferedImage.class, image);
   }

   // the coverage of a column, in pixels
   private static double coverage(BufferedImage image, int x) {
      double sum = 0;

      for(int y = 0; y < image.getHeight(); y++) {
         sum += (image.getRGB(x, y) >>> 24) / 255.0;
      }

      return sum;
   }

   private static Element parse(String svg) throws Exception {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      return factory.newDocumentBuilder()
         .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)))
         .getDocumentElement();
   }

   // the drawn shapes under the element
   private static List<Element> shapes(Element root) {
      List<Element> shapes = new ArrayList<>();
      NodeList all = root.getElementsByTagNameNS("*", "*");

      for(int i = 0; i < all.getLength(); i++) {
         Element el = (Element) all.item(i);

         if(List.of("rect", "path", "circle", "ellipse", "polygon").contains(el.getLocalName()) &&
            !isDefinition(el))
         {
            shapes.add(el);
         }
      }

      return shapes;
   }

   private static boolean isDefinition(Element el) {
      for(Node n = el.getParentNode(); n instanceof Element; n = n.getParentNode()) {
         if(List.of("defs", "clipPath").contains(n.getLocalName())) {
            return true;
         }
      }

      return false;
   }

   // the attribute on the element or its nearest ancestor that sets it
   private static String inherited(Element el, String name) {
      for(Node n = el; n instanceof Element; n = n.getParentNode()) {
         if(((Element) n).hasAttribute(name)) {
            return ((Element) n).getAttribute(name);
         }
      }

      return null;
   }

   // Total by Year coloured by Region, with a merged line frame on Region when lines
   private static EGraph graph(GraphElement elem, boolean lines) {
      DefaultDataSet data = new DefaultDataSet(ROWS);
      CategoricalColorFrame colors = new CategoricalColorFrame("Region");
      colors.init(data);
      elem.addDim("Year");
      elem.addVar("Total");
      elem.setColorFrame(colors);

      if(lines) {
         CategoricalLineFrame frame = new CategoricalLineFrame("Region");
         frame.init(data);
         elem.setLineFrame(frame);
      }

      EGraph graph = new EGraph();
      graph.addElement(elem);
      CategoricalScale x = new CategoricalScale("Year");
      x.init(data);
      LinearScale y = new LinearScale("Total");
      y.init(data);
      graph.setCoordinate(new RectCoord(x, y));
      VisualFrame key = graph.getKeyFrames()[0];
      assertTrue(lines ? key instanceof LineFrame : key instanceof ColorFrame,
                 "premise: the key's legend");
      return graph;
   }

   private static final String SVG_NS = "http://www.w3.org/2000/svg";
   private static final Object[][] ROWS = {
      { "Year", "Region", "Total" },
      { "2020", "A", 10.0 },
      { "2020", "B", 20.0 },
      { "2021", "A", 15.0 },
      { "2021", "B", 25.0 },
   };
}
