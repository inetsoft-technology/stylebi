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
import inetsoft.util.swap.XSwapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Outlined points painted one after another on one PDF printer keep their own colors. The page
 * is read by following its graphics state (q/Q), because a color that is wrongly skipped leaves
 * no operator behind.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PointVOPdfStateTest {
   private static final String BLACK = "0 0 0";
   private static final String WHITE = "1 1 1";
   private MockedStatic<SVGSupport> svgSupport;
   private MockedStatic<XSwapper> swapper;

   @BeforeEach
   void setUp() {
      // no Batik in core tests
      SVGSupport svg = Mockito.mock(SVGSupport.class);
      svgSupport = Mockito.mockStatic(SVGSupport.class);
      svgSupport.when(SVGSupport::getInstance).thenReturn(svg);

      // without this the printer silently drops a page with more than 1k of content here
      XSwapper xswapper = Mockito.mock(XSwapper.class);
      Mockito.when(xswapper.getMemoryState()).thenReturn(XSwapper.GOOD_MEM);
      swapper = Mockito.mockStatic(XSwapper.class);
      swapper.when(XSwapper::getSwapper).thenReturn(xswapper);
   }

   @AfterEach
   void tearDown() {
      swapper.close();
      svgSupport.close();
   }

   @Test
   void everyPointKeepsItsOutlineColorOnPdf() {
      Page page = paint(Color.RED);

      // the outline is the only path stroked with width 2, one for each point
      assertEquals(List.of(WHITE, WHITE, WHITE), page.outlines);
   }

   @Test
   void outlineColorDoesNotFillTheNextMarker() {
      Page page = paint(Color.BLACK);

      assertEquals(List.of(BLACK, BLACK, BLACK), page.fills);
   }

   /** Paint three outlined diamonds on one printer. */
   private static Page paint(Color color) {
      PointElement elem = new PointElement("x", "y");
      elem.setShapeFrame(new StaticShapeFrame(GShape.FILLED_DIAMOND));
      elem.setSizeFrame(new StaticSizeFrame(10));
      elem.setColorFrame(new StaticColorFrame(color));
      elem.setHint(GraphElement.HINT_ALPHA, 1.0);
      elem.setOutlineColor(Color.WHITE);

      RectCoord coord = new RectCoord(scale("x"), scale("y"));
      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      egraph.setCoordinate(coord);
      GGraph ggraph = egraph.createGGraph(coord, new DefaultDataSet(new Object[][] {
         { "x", "y" }, { 2, 5 }, { 5, 5 }, { 8, 5 } }));

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter printer = new PDFPrinter(out);
      printer.setCompressText(false);

      for(int i = 0; i < ggraph.getGeometryCount(); i++) {
         ((PointVO) ggraph.getGeometry(i).createVisual(coord)).paint(printer);
      }

      printer.dispose();
      printer.close();
      return new Page(out.toString(StandardCharsets.ISO_8859_1));
   }

   private static LinearScale scale(String field) {
      LinearScale scale = new LinearScale(field);
      scale.setMin(0);
      scale.setMax(10);
      return scale;
   }

   /** The colors in effect for the painted paths of the page content. */
   private static class Page {
      Page(String pdf) {
         int start = pdf.indexOf("stream\n");
         int end = pdf.indexOf("endstream", start);
         assertTrue(start >= 0 && end > start, "no page content");

         Deque<State> saved = new ArrayDeque<>();
         State state = new State(BLACK, BLACK, "1");
         List<String> args = new ArrayList<>();

         for(String token : pdf.substring(start + 7, end).trim().split("\\s+")) {
            if(token.matches("-?[0-9]*\\.?[0-9]+")) {
               args.add(token);
               continue;
            }

            switch(token) {
            case "q" -> saved.push(state);
            case "Q" -> state = saved.pop();
            case "w" -> state = new State(state.stroke(), state.fill(), args.get(0));
            case "G" -> state = new State(gray(args), state.fill(), state.width());
            case "g" -> state = new State(state.stroke(), gray(args), state.width());
            case "RG" -> state = new State(String.join(" ", args), state.fill(), state.width());
            case "rg" -> state = new State(state.stroke(), String.join(" ", args), state.width());
            case "S" -> {
               if("2".equals(state.width())) {
                  outlines.add(state.stroke());
               }
            }
            case "f" -> fills.add(state.fill());
            default -> {}
            }

            args.clear();
         }
      }

      private static String gray(List<String> args) {
         return String.join(" ", Collections.nCopies(3, args.get(0)));
      }

      private record State(String stroke, String fill, String width) {}

      private final List<String> outlines = new ArrayList<>();
      private final List<String> fills = new ArrayList<>();
   }
}
