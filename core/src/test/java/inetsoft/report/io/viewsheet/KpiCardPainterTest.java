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
package inetsoft.report.io.viewsheet;

import inetsoft.report.StyleConstants;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The frame of a card, point by point against the plain geometry: which of page, fill, stripe and
 * border shows at a place of a 220 by 100 card.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardPainterTest {
   @ParameterizedTest
   @CsvSource({ "0,0", "0,6", "0,16", "1,0", "1,6", "1,16", "3,6", "3,16" })
   void everySetOfStripes(int border, int corner) {
      for(int set = 0; set < 16; set++) {
         Set<Side> sides = EnumSet.noneOf(Side.class);

         for(Side side : Side.values()) {
            if((set >> side.ordinal() & 1) != 0) {
               sides.add(side);
            }
         }

         check(sides, border, corner);
      }
   }

   private static void check(Set<Side> sides, int border, int corner) {
      TextVSAssemblyInfo info = card(corner, sides);
      int style = border == 0 ? StyleConstants.NO_BORDER : StyleConstants.THIN_LINE + border - 1;
      user(info).setBordersValue(new Insets(style, style, style, style));
      Image image = new Image(info);
      int checked = 0;

      for(double y = -0.5; y <= 100.5; y += 0.5) {
         for(double x = -0.5; x <= 220.5; x += 0.5) {
            Color expected = expected(x, y, sides, border, corner, 0);

            // not at an edge
            if(expected.equals(expected(x, y, sides, border, corner, 0.4)) &&
               expected.equals(expected(x, y, sides, border, corner, -0.4)))
            {
               assertEquals(expected, image.at(x, y),
                            () -> sides + " border " + border + " corner " + corner);
               checked++;
            }
         }
      }

      assertTrue(checked > 60000, "premise: " + checked);
   }

   // what shows at a point when every edge is moved outwards by some pixels
   private static Color expected(double x, double y, Set<Side> sides, int border, int corner,
                                 double out)
   {
      if(!inside(x, y, 0, corner, out)) {
         return NONE;
      }

      if(!inside(x, y, border, Math.max(0, corner - border), -out)) {
         return LINE;
      }

      int in = border + 4;
      boolean stripe = sides.contains(Side.TOP) && y < in + out ||
         sides.contains(Side.LEFT) && x < in + out ||
         sides.contains(Side.BOTTOM) && y > 100 - in - out ||
         sides.contains(Side.RIGHT) && x > 220 - in - out;
      return stripe ? ACCENT : FILL;
   }

   // inside a round rectangle that lies in the card by an inset
   private static boolean inside(double x, double y, int inset, int radius, double out) {
      double dx = Math.abs(x - 110) - (110 - inset - radius);
      double dy = Math.abs(y - 50) - (50 - inset - radius);
      return dx > 0 && dy > 0 && radius > 0 ? Math.hypot(dx, dy) < radius + out :
         Math.max(dx, dy) < radius + out;
   }

   @Test
   void aBorderOnOneSideKeepsTheOuterCornerOfTheOthers() {
      TextVSAssemblyInfo info = card(20, EnumSet.of(Side.TOP, Side.RIGHT));
      user(info).setBordersValue(new Insets(0, StyleConstants.THICK_LINE, 0, 0));
      Image image = new Image(info);

      assertEquals(LINE, image.at(1.5, 50));
      assertEquals(FILL, image.at(4, 50));
      // the stripes end at the round corner, which is 5.86 px in on the diagonal
      assertEquals(NONE, image.at(220 - 5, 5));
      assertEquals(ACCENT, image.at(218, 50));
      assertEquals(ACCENT, image.at(110, 2));
      assertEquals(FILL, image.at(110, 98));
   }

   @Test
   void eachSideHasItsOwnStyleAndColourInsideTheBox() {
      TextVSAssemblyInfo info = card(0, EnumSet.noneOf(Side.class));
      user(info).setBordersValue(new Insets(
         StyleConstants.DOUBLE_LINE, StyleConstants.THICK_LINE, StyleConstants.THIN_LINE,
         StyleConstants.MEDIUM_LINE));
      user(info).setBorderColorsValue(
         new BorderColors(Color.RED, Color.BLUE, Color.GREEN, Color.ORANGE));
      Image image = new Image(info);

      // a double line of 3 px: line, gap, line
      assertEquals(Color.RED, image.at(110, 0.5));
      assertEquals(FILL, image.at(110, 1.5));
      assertEquals(Color.RED, image.at(110, 2.5));
      assertEquals(FILL, image.at(110, 3.5));
      assertEquals(Color.GREEN, image.at(1.5, 50));
      assertEquals(Color.BLUE, image.at(110, 99.5));
      assertEquals(FILL, image.at(110, 98.5));
      assertEquals(Color.ORANGE, image.at(219, 50));
      assertEquals(FILL, image.at(217.5, 50));
   }

   @Test
   void aDashedSideKeepsItsWidthBesideAWideOne() {
      TextVSAssemblyInfo info = card(6, EnumSet.noneOf(Side.class));
      user(info).setBordersValue(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.NO_BORDER, StyleConstants.DASH_LINE,
         StyleConstants.NO_BORDER));
      Image image = new Image(info);
      int drawn = 0;

      for(int x = 10; x < 210; x++) {
         drawn += LINE.equals(image.at(x + 0.5, 99.5)) ? 1 : 0;
         assertEquals(FILL, image.at(x + 0.5, 98.5), "1 px high");
         assertEquals(LINE, image.at(x + 0.5, 1.5), "the solid side");
      }

      // dashes and gaps of 3 px
      assertTrue(drawn > 60 && drawn < 140, "half of it: " + drawn);
   }

   @Test
   void aBorderWithoutAColourHasTheDefaultOne() {
      TextVSAssemblyInfo info = card(0, EnumSet.noneOf(Side.class));
      user(info).setBordersValue(new Insets(4099, 4099, 4099, 4099));
      user(info).setBorderColorsValue(new BorderColors(null, null, null, null));

      assertEquals(new Color(0xDADADA), new Image(info).at(1.5, 50));
   }

   @Test
   void aCardTooSmallForItsPartsStaysInItsBox() {
      TextVSAssemblyInfo info = card(6, EnumSet.allOf(Side.class));
      user(info).setBordersValue(new Insets(4097, 4097, 4097, 4097));
      info.setPixelSize(new Dimension(6, 4));
      Image image = new Image(info);

      assertEquals(ACCENT, image.at(3, 2));
      assertEquals(NONE, image.at(3, 4.5));
      info.setPixelSize(new Dimension(1, 1));
      assertDoesNotThrow(() -> new Image(info));
   }

   // a report stores its painters
   @Test
   void aStoredPainterDrawsTheSame() throws Exception {
      TextVSAssemblyInfo info = card(6, EnumSet.of(Side.TOP));
      KpiCardPainter painter = painter(info);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(painter);
      }

      KpiCardPainter read = (KpiCardPainter) new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())).readObject();
      BufferedImage first = new Image(info).image;
      BufferedImage second = new Image(read).image;
      assertArrayEquals(first.getRGB(0, 0, first.getWidth(), first.getHeight(), null, 0, 912),
                        second.getRGB(0, 0, first.getWidth(), first.getHeight(), null, 0, 912));
      assertEquals(new Dimension(220, 100), read.getPreferredSize());
   }

   // drawn as paths of lines and cubic curves only, whatever the border: no stroke, no clip
   @Test
   void everyPartIsAPathAPdfDrawsAsItIs() {
      List<Integer> kinds = new ArrayList<>();

      for(int style : new int[] { 0, 4097, 4099, StyleConstants.DOUBLE_LINE,
                                  StyleConstants.DOT_LINE, StyleConstants.LARGE_DASH })
      {
         TextVSAssemblyInfo info = card(16, EnumSet.allOf(Side.class));
         user(info).setBordersValue(new Insets(style, style, 4098, style));
         Graphics2D g = mock(Graphics2D.class);
         when(g.create()).thenReturn(g);
         painter(info).paint(g, 0, 0, 220, 100);
         ArgumentCaptor<Shape> paths = ArgumentCaptor.forClass(Shape.class);
         verify(g, atLeastOnce()).fill(paths.capture());
         verify(g, never()).draw(any());
         verify(g, never()).clip(any());
         verify(g, never()).setClip(any());

         for(Shape path : paths.getAllValues()) {
            assertInstanceOf(Path2D.class, path, "a PDF rounds a round rectangle its own way");

            for(PathIterator it = path.getPathIterator(null); !it.isDone(); it.next()) {
               kinds.add(it.currentSegment(new double[6]));
            }
         }
      }

      assertTrue(kinds.contains(PathIterator.SEG_CUBICTO), "premise");
      assertFalse(kinds.contains(PathIterator.SEG_QUADTO));
   }

   private static TextVSAssemblyInfo card(int corner, Set<Side> sides) {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(220, 100));
      KpiCard card = new KpiCard();
      card.setAccent(ACCENT);
      card.setStripes(sides);
      card.setStripeWidth(4);
      info.setKpiCard(card);
      VSFormat user = user(info);
      user.setRoundCornerValue(corner);
      user.setBackgroundValue("#00FFFF");
      user.setAlphaValue(20);
      user.setBorderColorsValue(new BorderColors(LINE, LINE, LINE, LINE));
      return info;
   }

   private static VSFormat user(TextVSAssemblyInfo info) {
      return info.getFormat().getUserDefinedFormat();
   }

   private static KpiCardPainter painter(TextVSAssemblyInfo info) {
      return new KpiCardPainter(info.getCardBox(info.getPixelSize(), false), info.getFormat());
   }

   // a card on nothing at 4 px per px, with 4 px around it
   private static final class Image {
      Image(TextVSAssemblyInfo info) {
         this(painter(info));
      }

      Image(KpiCardPainter painter) {
         Graphics2D g = image.createGraphics();
         g.scale(4, 4);
         painter.paint(g, 4, 4, 220, 100);
         g.dispose();
      }

      Color at(double x, double y) {
         return new Color(image.getRGB((int) ((x + 4) * 4), (int) ((y + 4) * 4)), true);
      }

      private final BufferedImage image = new BufferedImage(
         912, 432, BufferedImage.TYPE_INT_ARGB);
   }

   private static final Color ACCENT = new Color(0xE8590C);
   private static final Color LINE = new Color(0x7A1FA2);
   private static final Color FILL = new Color(0, 255, 255, 51);
   private static final Color NONE = new Color(0, 0, 0, 0);
}
