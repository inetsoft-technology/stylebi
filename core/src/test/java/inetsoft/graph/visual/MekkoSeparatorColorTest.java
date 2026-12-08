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

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.coord.FacetCoord;
import inetsoft.graph.coord.MekkoCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.MekkoElement;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marimekko separator with no border colour takes the colour painted behind the plot when the
 * element has a separator fallback, and stays white without one. The separators and the plot
 * boundary border are read from painted pixels; strokes are not anti-aliased.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MekkoSeparatorColorTest {
   /**
    * @param offset the translate of the graphics: 0 for a plain image, 0.5 for an SVG tile.
    */
   @ParameterizedTest
   @ValueSource(doubles = { 0.0, 0.5 })
   void withNoPlotColourTheSeparatorIsTheCard(double offset) {
      assertSeparators(LIGHT_CARD, paint(LIGHT_CARD, spec -> {}, offset, 1), "light");
      assertSeparators(DARK_CARD, paint(DARK_CARD, spec -> {}, offset, 1), "dark");
   }

   @Test
   void aScaledExportInsetsTheBorderInTheSameColour() {
      assertSeparators(DARK_CARD, paint(DARK_CARD, spec -> {}, 0, 2), "dark, no plot colour");
      assertSeparators(LIGHT_PLOT, paint(LIGHT_CARD, spec -> spec.setBackground(LIGHT_PLOT), 0, 2),
                       "light, plot colour");
   }

   @Test
   void aPaintedPlotColourIsTheSeparator() {
      assertSeparators(LIGHT_PLOT, paint(LIGHT_CARD, spec -> spec.setBackground(LIGHT_PLOT), 0, 1),
                       "light");
      assertSeparators(DARK_PLOT, paint(DARK_CARD, spec -> spec.setBackground(DARK_PLOT), 0.5, 1),
                       "dark");
   }

   @Test
   void aPlotAlphaReplacesTheColourAlphaThenFlattensOverTheCard() {
      assertSeparators(new Color(0xF57675), paint(LIGHT_CARD, spec -> {
         spec.setBackground(Color.RED);
         spec.setAlpha(0.5);
      }, 0, 1), "light, alpha 0.5");
      assertSeparators(new Color(0x98181A), paint(DARK_CARD, spec -> {
         spec.setBackground(Color.RED);
         spec.setAlpha(0.5);
      }, 0, 1), "dark, alpha 0.5");
      // the colour's own alpha is replaced, not multiplied
      assertSeparators(new Color(0x98181A), paint(DARK_CARD, spec -> {
         spec.setBackground(new Color(255, 0, 0, 128));
         spec.setAlpha(0.5);
      }, 0, 1), "dark, translucent colour, alpha 0.5");
   }

   @Test
   void aTranslucentPlotColourIsFlattenedOverTheCard() {
      assertSeparators(new Color(0xEFEDE8), paint(LIGHT_CARD,
         spec -> spec.setBackground(new Color(0xF3, 0xEF, 0xE6, 127)), 0, 1), "light");
   }

   @Test
   void aBackgroundImageOrPainterGivesTheCard() {
      assertSeparators(DARK_CARD, paint(DARK_CARD, spec -> {
         spec.setBackground(DARK_PLOT);
         spec.setBackgroundImage(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB));
      }, 0, 1), "image");
      assertSeparators(LIGHT_CARD, paint(LIGHT_CARD, spec -> {
         spec.setBackground(LIGHT_PLOT);
         spec.setBackgroundPainter(new NoPainter());
      }, 0, 1), "painter");
   }

   @Test
   void aBandColourIsNotThePlotColour() {
      assertSeparators(DARK_CARD, paint(DARK_CARD, spec -> {
         spec.setXBandColor(Color.RED);
         spec.setYBandColor(Color.GREEN);
      }, 0, 1), "bands");
   }

   @Test
   void aColourOnTheFacetCellsSharedSpecIsTheSeparator() {
      for(BufferedImage cell : facetCells(DARK_PLOT, LIGHT_PLOT)) {
         assertEquals(Set.of(DARK_PLOT.getRGB()), separatorColours(cell, Set.of()),
                      "a facet cell");
      }
   }

   @Test
   void withNoCellColourTheFacetsTopColourIsTheSeparator() {
      for(BufferedImage cell : facetCells(null, LIGHT_PLOT)) {
         assertEquals(Set.of(LIGHT_PLOT.getRGB()), separatorColours(cell, Set.of()),
                      "a facet cell");
      }
   }

   @Test
   void anElementBorderColourWins() {
      assertSeparators(Color.RED, paint(DARK_CARD, spec -> spec.setBackground(DARK_PLOT),
                                        elem -> elem.setBorderColor(Color.RED), 0, 1), "border");
   }

   @Test
   void aThinSegmentKeepsItsOwnColour() {
      Object[][] rows = {
         { "Col", "Seg", "Val" },
         { "A", "big", 1000 }, { "A", "thin", 2 }, { "A", "mid", 1000 },
         { "B", "big", 1000 }, { "B", "thin", 1000 }, { "B", "mid", 1000 }
      };
      CategoricalColorFrame colors = new CategoricalColorFrame("Seg");
      colors.setColor("big", FILL);
      colors.setColor("mid", FILL);
      colors.setColor("thin", THIN);
      MekkoElement elem = new MekkoElement("Col", "Seg", "Val");
      elem.setColorFrame(colors);
      elem.setThinSegmentLine(true);
      elem.setSeparatorFallback(DARK_CARD);
      List<MekkoVO> vos = mekkoVOs(plot(elem, new MekkoCoord("Col", "Val"), rows));
      MekkoVO thin = vos.stream()
         .min(Comparator.comparingDouble(vo -> vo.getBounds().getHeight())).get();
      Rectangle2D box = thin.getBounds();
      BufferedImage image = render(vos, 0, 1);

      assertTrue(box.getHeight() > 0 && box.getHeight() < 2, "premise: a sub-2px segment " + box);
      assertEquals(THIN.getRGB(), image.getRGB((int) box.getCenterX(), (int) box.getCenterY()),
                   "the thin segment's line");
      assertEquals(THIN.getRGB(), image.getRGB((int) box.getX() + 2, (int) box.getCenterY()),
                   "the thin segment's line near its left edge");
      assertEquals(Set.of(DARK_CARD.getRGB()), separatorColours(image, Set.of(THIN.getRGB())),
                   "the other separators");
   }

   @Test
   void withNoFallbackTheSeparatorIsWhite() {
      assertSeparators(Color.WHITE, paint(null, spec -> {}, 0, 1), "no plot colour");
      assertSeparators(Color.WHITE, paint(null, spec -> spec.setBackground(DARK_PLOT), 0.5, 1),
                       "with a plot colour");
   }

   @Test
   void theSeparatorFallbackIsPartOfTheContentAndIsCloned() {
      MekkoElement elem = new MekkoElement("Col", "Seg", "Val");
      MekkoElement other = new MekkoElement("Col", "Seg", "Val");
      elem.setSeparatorFallback(LIGHT_CARD);

      assertFalse(elem.equalsContent(other), "with and without a fallback");
      other.setSeparatorFallback(DARK_CARD);
      assertFalse(elem.equalsContent(other), "light and dark");
      other.setSeparatorFallback(new Color(0xECEBE9));
      assertTrue(elem.equalsContent(other), "the same card colour");
      assertEquals(LIGHT_CARD, ((MekkoElement) elem.clone()).getSeparatorFallback(), "clone");
   }

   private static Painted paint(Color fallback, Consumer<PlotSpec> spec, double offset,
                                double scale)
   {
      return paint(fallback, spec, elem -> {}, offset, scale);
   }

   // three equal columns, each split 30/40/30, every segment in the fill colour
   private static Painted paint(Color fallback, Consumer<PlotSpec> spec,
                                Consumer<MekkoElement> setup, double offset, double scale)
   {
      MekkoElement elem = new MekkoElement("Col", "Seg", "Val");
      elem.setColorFrame(new StaticColorFrame(FILL));
      elem.setSeparatorFallback(fallback);
      setup.accept(elem);
      MekkoCoord coord = new MekkoCoord("Col", "Val");
      spec.accept(coord.getPlotSpec());
      VGraph vgraph = plot(elem, coord, ROWS);
      List<MekkoVO> vos = mekkoVOs(vgraph);

      assertEquals(9, vos.size(), "premise: one segment per column and stack");
      return new Painted(vgraph.getPlotBounds(), render(vos, offset, scale), offset, scale);
   }

   private static VGraph plot(MekkoElement elem, MekkoCoord coord, Object[][] rows) {
      EGraph graph = new EGraph();
      graph.addElement(elem);
      graph.setCoordinate(coord);
      return Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(rows), 0, 0, W, H);
   }

   // the segments alone, in paint order (the axes need vector graphics support)
   private static BufferedImage render(List<MekkoVO> vos, double offset, double scale) {
      BufferedImage image = new BufferedImage((int) (W * scale), (int) (H * scale),
                                              BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      g.setColor(BG);
      g.fillRect(0, 0, image.getWidth(), image.getHeight());
      g.scale(scale, scale);
      g.translate(offset, offset);
      vos.forEach(vo -> vo.paint(g));
      g.dispose();
      return image;
   }

   // Region facets a marimekko; the cells are painted one by one
   private static List<BufferedImage> facetCells(Color cellColor, Color topColor) {
      Object[][] rows = {
         { "Region", "Col", "Seg", "Val" },
         { "North", "A", "a", 30 }, { "North", "A", "b", 40 }, { "North", "B", "a", 50 },
         { "North", "B", "b", 50 }, { "South", "A", "a", 20 }, { "South", "A", "b", 60 },
         { "South", "B", "a", 45 }, { "South", "B", "b", 35 }
      };
      MekkoElement elem = new MekkoElement("Col", "Seg", "Val");
      elem.setColorFrame(new StaticColorFrame(FILL));
      elem.setSeparatorFallback(DARK_CARD);
      EGraph graph = new EGraph();
      graph.addElement(elem);
      CategoricalScale region = new CategoricalScale("Region");
      RectCoord outer = new RectCoord(region, GTool.createFakeScale(region));
      FacetCoord facet = new FacetCoord(outer, new MekkoCoord("Col", "Val"));
      facet.getPlotSpec().setBackground(topColor);
      facet.getInnerCoordinates()[0].getPlotSpec().setBackground(cellColor);
      graph.setCoordinate(facet);

      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(new DefaultDataSet(rows), 0, 0, W, H);
      List<BufferedImage> cells = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof GraphVO cell) {
            List<MekkoVO> vos = mekkoVOs(cell.getVGraph());
            assertEquals(4, vos.size(), "premise: a cell draws its segments");
            cells.add(render(vos, 0, 1));
         }
      }

      assertEquals(2, cells.size(), "premise: two facet cells");
      return cells;
   }

   private static List<MekkoVO> mekkoVOs(VGraph vgraph) {
      List<MekkoVO> vos = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof MekkoVO vo) {
            vos.add(vo);
         }
      }

      Collections.sort(vos);
      return vos;
   }

   // every painted colour other than the background, the fill and the given ones
   private static Set<Integer> separatorColours(BufferedImage image, Set<Integer> others) {
      Set<Integer> found = new TreeSet<>();

      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            int argb = image.getRGB(x, y);

            if(argb != BG.getRGB() && argb != FILL.getRGB() && !others.contains(argb)) {
               found.add(argb);
            }
         }
      }

      return found;
   }

   // the only colour besides the fill, on the plot boundary and between the columns
   private static void assertSeparators(Color expected, Painted p, String msg) {
      Set<Integer> found = separatorColours(p.image, Set.of());
      assertEquals(Set.of(expected.getRGB()), found, () -> msg + ": expected " +
         hex(expected.getRGB()) + ", painted " + found.stream().map(c -> hex(c)).toList());

      double s = p.scale;
      Rectangle2D pb = p.plot;
      int left = (int) Math.ceil((pb.getMinX() + p.offset) * s - 1e-6);
      int right = (int) Math.floor((pb.getMaxX() + p.offset) * s + 1e-6);
      int top = (int) Math.ceil((pb.getMinY() + p.offset) * s - 1e-6);
      // the middle of the 30/40/30 stack, away from the row separators
      int midY = (int) ((pb.getCenterY() + p.offset) * s);
      int between = 0;

      for(int x = left + 3; x < right - 3; x++) {
         if(p.image.getRGB(x, midY) == expected.getRGB()) {
            between++;
         }
      }

      assertTrue(between >= 2, msg + ": the separators between the three columns");

      if(s == 1) {
         // a snapped border is the outermost whole pixel of the plot
         assertEquals(expected.getRGB(), p.image.getRGB(left, midY), msg + ": left border");
         assertEquals(expected.getRGB(), p.image.getRGB(left + 40, top), msg + ": top border");
         assertEquals(BG.getRGB(), p.image.getRGB(left - 1, midY), msg + ": outside the border");
      }
   }

   private static String hex(int argb) {
      return String.format("#%08X", argb);
   }

   private record Painted(Rectangle2D plot, BufferedImage image, double offset, double scale) {
   }

   private static class NoPainter implements BackgroundPainter {
      @Override
      public Image getImage(VGraph graph) {
         return null;
      }

      @Override
      public void paint(Graphics2D g, VGraph graph) {
      }
   }

   private static final int W = 520;
   private static final int H = 300;
   // a background that is neither white nor any colour painted
   private static final Color BG = new Color(200, 220, 255);
   private static final Color FILL = new Color(0x0490FF);
   private static final Color THIN = new Color(0xE5197E);
   private static final Color LIGHT_CARD = new Color(0xECEBE9);
   private static final Color DARK_CARD = new Color(0x313034);
   private static final Color LIGHT_PLOT = new Color(0xF3EFE6);
   private static final Color DARK_PLOT = new Color(0x26303A);
   private static final Object[][] ROWS = {
      { "Col", "Seg", "Val" },
      { "A", "a", 30 }, { "A", "b", 40 }, { "A", "c", 30 },
      { "B", "a", 30 }, { "B", "b", 40 }, { "B", "c", 30 },
      { "C", "a", 30 }, { "C", "b", 40 }, { "C", "c", 30 }
   };
}
