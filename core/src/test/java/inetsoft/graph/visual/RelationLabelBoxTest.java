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

import inetsoft.graph.BackgroundPainter;
import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.PlotSpec;
import inetsoft.graph.Plotter;
import inetsoft.graph.TextSpec;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.DefaultTextFrame;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.RelationElement;
import inetsoft.graph.geometry.RelationGeometry;
import inetsoft.report.TableLens;
import inetsoft.report.composition.graph.HLTextSpec;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.sree.SreeEnv;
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

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The box behind a relation label drawn outside its node.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RelationLabelBoxTest {
   private static final Color LIGHT_CARD = new Color(0xECEBE9);
   private static final Color DARK_CARD = new Color(0x313034);
   private static final Map<Color, String> CARDS = Map.of(LIGHT_CARD, "light", DARK_CARD, "dark");
   private static final Color WHITE_80 = new Color(255, 255, 255, 204);
   private static final Color AUTHOR = new Color(0xFFCC00);

   // the batik SVG support is not on the test classpath; seed a stub and restore the cache after
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void withNoPlotColourTheBoxIsTheCardOpaque() {
      for(Color card : CARDS.keySet()) {
         assertBoxes(card, labels(plot(network(card), spec -> {})), CARDS.get(card));
      }
   }

   @Test
   void aPaintedPlotColourIsTheBoxOpaque() {
      Map<Color, Color> plots = Map.of(LIGHT_CARD, new Color(0xF3EFE6),
                                       DARK_CARD, new Color(0x26303A));

      for(Color card : CARDS.keySet()) {
         Color plotColor = plots.get(card);
         List<VOText> labels = labels(plot(network(card), spec -> spec.setBackground(plotColor)));
         assertBoxes(plotColor, labels, CARDS.get(card));
      }
   }

   @Test
   void aPlotAlphaIsAppliedThenFlattenedOverTheCard() {
      Map<Color, Color> expected = Map.of(LIGHT_CARD, new Color(0x90A9DB),
                                          DARK_CARD, new Color(0x324B80));

      for(Color card : CARDS.keySet()) {
         List<VOText> labels = labels(plot(network(card), spec -> {
            spec.setBackground(new Color(0x3366CC));
            spec.setAlpha(0.5);
         }));
         assertBoxes(expected.get(card), labels, CARDS.get(card));
      }
   }

   @Test
   void aTranslucentPlotColourIsFlattenedOverTheCard() {
      Map<Color, Color> expected = Map.of(LIGHT_CARD, new Color(0x8FA8DA),
                                          DARK_CARD, new Color(0x324B80));

      for(Color card : CARDS.keySet()) {
         List<VOText> labels = labels(plot(network(card), spec ->
            spec.setBackground(new Color(51, 102, 204, 128))));
         assertBoxes(expected.get(card), labels, CARDS.get(card));
      }
   }

   @Test
   void aPlotImageGivesTheCard() {
      for(Color card : CARDS.keySet()) {
         List<VOText> labels = labels(plot(network(card), spec -> {
            spec.setBackground(new Color(0x3366CC));
            spec.setBackgroundImage(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB));
         }));
         assertBoxes(card, labels, CARDS.get(card));
      }
   }

   @Test
   void aPlotPainterGivesTheCard() {
      for(Color card : CARDS.keySet()) {
         List<VOText> labels = labels(plot(network(card), spec -> {
            spec.setBackground(new Color(0x3366CC));
            spec.setBackgroundPainter(mock(BackgroundPainter.class));
         }));
         assertBoxes(card, labels, CARDS.get(card));
      }
   }

   @Test
   void aParentCoordinatesPlotColourIsFollowed() {
      Color shared = new Color(0x3366CC);
      // a facet cell: no colour of its own, the colour on a parent's spec
      RelationCoord cell = new RelationCoord();
      RectCoord parent = new RectCoord();
      parent.getPlotSpec().setBackground(shared);
      cell.setParentCoordinate(parent);
      List<VOText> labels = new ArrayList<>();

      for(RelationVO node : nodes(plot(network(DARK_CARD), spec -> {}))) {
         RelationGeometry gobj = (RelationGeometry) node.getGeometry();

         if(gobj.getText() != null) {
            labels.add(((RelationVO) gobj.createVisual(cell)).getVOTexts()[0]);
         }
      }

      assertBoxes(shared, labels, "parent colour");
   }

   @Test
   void aHighlightedLabelGetsTheBox() {
      RelationElement elem = network(LIGHT_CARD);
      HLTextSpec highlight = new HLTextSpec(new NodeHighlight("L1", Color.RED));
      setSpecs(elem, highlight);
      List<VOText> labels = labels(plot(elem, spec -> {}));

      assertTrue(labels.stream().anyMatch(t -> Color.RED.equals(t.getTextSpec().getColor())),
                 "premise: a highlighted label");
      assertTrue(labels.stream().anyMatch(t -> !Color.RED.equals(t.getTextSpec().getColor())),
                 "premise: a label without the highlight");
      assertBoxes(LIGHT_CARD, labels, "highlighted");

      // the highlight keeps one spec per colour for every label it applies to
      TextSpec cached = highlight.evaluate(data(), 0, null, null, null);
      assertEquals(Color.RED, cached.getColor(), "premise: the highlighted spec");
      assertNull(cached.getBackground(), "the highlight's shared spec");
      assertNull(highlight.getBackground(), "the element's spec");
   }

   @Test
   void aLabelAScriptMovesOutsideGetsTheBox() {
      RelationElement tree = element(RelationElement.Algorithm.COMPACT_TREE, DARK_CARD);
      tree.setLabelPlacement(GraphConstants.TOP);

      assertBoxes(DARK_CARD, labels(plot(tree, spec -> {})), "tree label outside");
   }

   @Test
   void aLabelAScriptMovesInsideGetsNoBox() {
      RelationElement elem = network(LIGHT_CARD);
      elem.setLabelPlacement(GraphConstants.CENTER);
      List<VOText> labels = labels(plot(elem, spec -> spec.setBackground(new Color(0xF3EFE6))));

      assertFalse(labels.isEmpty(), "premise: labels");
      labels.forEach(t -> assertNull(t.getTextSpec().getBackground(), "inside label"));
   }

   @Test
   void anAuthorBackgroundWins() {
      RelationElement elem = network(DARK_CARD);
      TextSpec author = new TextSpec();
      author.setBackground(AUTHOR);
      setSpecs(elem, author);
      List<VOText> labels = labels(plot(elem, spec -> spec.setBackground(new Color(0x26303A))));

      assertFalse(labels.isEmpty(), "premise: labels");
      labels.forEach(t -> assertEquals(AUTHOR, t.getTextSpec().getBackground()));
   }

   @Test
   void everyLabelGetsTheSameBoxAndTheElementsSpecIsNotWritten() {
      // premise: labels draw with the element's own spec, so a write in place would show here
      RelationElement classic = network(null);
      TextSpec classicTo = new TextSpec();
      classic.setTextSpec("To", classicTo);
      classic.setTextSpec("From", classicTo);
      classic.setTextSpec(classicTo);
      plot(classic, spec -> {});
      assertEquals(WHITE_80, classicTo.getBackground(), "premise: the white box is written in place");

      RelationElement elem = network(LIGHT_CARD);
      TextSpec from = new TextSpec();
      TextSpec to = new TextSpec();
      elem.setTextSpec("From", from);
      elem.setTextSpec("To", to);
      List<VOText> labels = labels(plot(elem, spec -> {}));

      assertTrue(labels.size() > 1, "premise: several labels");
      assertBoxes(LIGHT_CARD, labels, "every label");
      assertNull(from.getBackground(), "source spec");
      assertNull(to.getBackground(), "target spec");
      assertNull(elem.getTextSpec().getBackground(), "element spec");

      // a second plot of the same element resolves again
      List<VOText> again = labels(plot(elem, spec -> spec.setBackground(new Color(0xF3EFE6))));
      assertBoxes(new Color(0xF3EFE6), again, "second plot");
   }

   @Test
   void withoutTheFallbackTheBoxIsWhiteAt80() {
      List<VOText> labels = labels(plot(network(null), spec -> {}));
      List<VOText> plotted = labels(plot(network(null),
                                         spec -> spec.setBackground(new Color(0x26303A))));

      assertBoxes(WHITE_80, labels, "no fallback");
      assertBoxes(WHITE_80, plotted, "no fallback, plot colour");
   }

   private static void assertBoxes(Color expected, List<VOText> labels, String msg) {
      assertFalse(labels.isEmpty(), "premise: labels, " + msg);

      for(VOText text : labels) {
         Color box = text.getTextSpec().getBackground();
         assertEquals(expected, box, msg);
         assertEquals(expected.getAlpha(), box.getAlpha(), "alpha, " + msg);
      }
   }

   private static void setSpecs(RelationElement elem, TextSpec spec) {
      elem.setTextSpec(spec);
      elem.setTextSpec("From", spec);
      elem.setTextSpec("To", spec);
   }

   // labels above their nodes, as a network draws them
   private static RelationElement network(Color fallback) {
      RelationElement elem = element(RelationElement.Algorithm.ORGANIC, fallback);
      elem.setLabelPlacement(GraphConstants.TOP);
      return elem;
   }

   private static RelationElement element(RelationElement.Algorithm algorithm, Color fallback) {
      RelationElement elem = new RelationElement("From", "To");
      elem.setAlgorithm(algorithm);
      elem.setSizeFrame(new StaticSizeFrame(1));
      elem.setNodeSizeFrame(new StaticSizeFrame(1));
      elem.setNodeColorFrame(new StaticColorFrame(new Color(0x0490FF)));
      elem.setTextFrame(new DefaultTextFrame("To"));
      elem.setLabelBoxFallback(fallback);
      return elem;
   }

   private static DataSet data() {
      return new DefaultDataSet(new Object[][] {
         { "From", "To" }, { "R", "L1" }, { "R", "L2" }, { "R", "L3" } });
   }

   private static VGraph plot(RelationElement elem, Consumer<PlotSpec> plotSpec) {
      RelationCoord coord = new RelationCoord();
      plotSpec.accept(coord.getPlotSpec());
      EGraph egraph = new EGraph();
      egraph.addElement(elem);
      egraph.setCoordinate(coord);
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data(), 0, 0, 300, 200);
      assertNotNull(vgraph);
      return vgraph;
   }

   private static List<RelationVO> nodes(VGraph vgraph) {
      List<RelationVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof RelationVO vo) {
            vos.add(vo);
         }
      }

      return vos;
   }

   private static List<VOText> labels(VGraph vgraph) {
      List<VOText> labels = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof VOText text) {
            labels.add(text);
         }
      }

      return labels;
   }

   // a text highlight on one target node
   private static final class NodeHighlight extends HighlightGroup {
      NodeHighlight(String node, Color color) {
         this.node = node;
         this.color = color;
      }

      @Override
      public Highlight findGroup(TableLens lens, int row) {
         for(int col = 0; col < lens.getColCount(); col++) {
            if("To".equals(lens.getObject(0, col)) && node.equals(lens.getObject(row, col))) {
               TextHighlight highlight = new TextHighlight();
               highlight.setForeground(color);
               return highlight;
            }
         }

         return null;
      }

      private final String node;
      private final Color color;
   }
}
