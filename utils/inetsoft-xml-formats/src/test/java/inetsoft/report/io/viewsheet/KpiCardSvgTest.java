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

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import org.apache.batik.transcoder.*;
import org.apache.batik.transcoder.SVGAbstractTranscoder;
import org.apache.batik.transcoder.image.ImageTranscoder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An SVG draws a KPI card as shapes, its texts as outlines. The colours are read from the drawn
 * file; the card is 280 by 180 at (40, 60) with a corner of 20, and an object is drawn after it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardSvgTest {
   @Test
   void aCardIsShapesAndNoPicture() throws Exception {
      String none = svg();
      card(VizMark.MODERN_LIGHT);
      String svg = svg();

      assertEquals(0, count(svg, "<image"));
      assertEquals(count(none, "<text"), count(svg, "<text"), "the texts are outlines");
      assertTrue(count(svg, "<path") > count(none, "<path") + 5);
      assertEquals(0, count(svg, "New MRR"), "no sentence, as for a chart's title");
   }

   @Test
   void everyPartHasItsPlaceAndColour() throws Exception {
      card(VizMark.MODERN_LIGHT);
      sheet.plain("Text1", new Rectangle(40, 260, 280, 40), VizMark.MODERN_LIGHT, "")
         .getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#112233");
      BufferedImage image = draw(svg());

      // the corner is 5.86 px in on the diagonal
      assertEquals(PAGE, color(image, 40 + 4, 60 + 4), "outside the corner");
      assertEquals(PAGE, color(image, 320 - 5, 240 - 5));
      assertEquals(ACCENT, color(image, 40 + 140, 60 + 3), "top");
      assertEquals(ACCENT, color(image, 40 + 3, 60 + 90), "left");
      assertEquals(ACCENT, color(image, 40 + 140, 240 - 4), "bottom");
      assertEquals(ACCENT, color(image, 320 - 4, 60 + 90), "right");
      assertEquals(Color.WHITE, color(image, 40 + 140, 60 + 6), "4 px wide");
      assertEquals(Color.WHITE, color(image, 40 + 6, 60 + 90));
      assertNotEquals(Color.WHITE, color(image, 40, 60 + 90), "the border");
      assertNotEquals(ACCENT, color(image, 40, 60 + 90));
      assertEquals(new Color(0x112233), color(image, 45, 265), "the next object isn't cut");
      assertEquals(new Color(0x112233), color(image, 315, 295));
   }

   @Test
   void aCardThatBreaksLeavesTheOthersWhole() throws Exception {
      sheet.full("Bad", new Rectangle(40, 60, 220, 160), VizMark.MODERN_LIGHT, card -> {});
      sheet.full("Good", new Rectangle(300, 60, 220, 160), VizMark.MODERN_LIGHT, card -> {});
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      sheet.write(new SVGVSExporter(out) {
         @Override
         protected void drawCard(KpiCardDrawing card) {
            super.drawCard("Bad".equals(card.info().getAbsoluteName()) ?
               KpiCardExportFixture.withTitle(
                  card, KpiCardExportFixture.broken(card.title(), 0)) : card);
         }
      });
      BufferedImage image = draw(out.toString(StandardCharsets.UTF_8));

      assertFalse(hasInk(image, 40), "premise: it broke before its first text");
      assertTrue(hasInk(image, 300));
   }

   // whether a card's first two lines have its value's dark ink
   private static boolean hasInk(BufferedImage image, int left) {
      for(int y = 60 + 13; y < 60 + 80; y++) {
         for(int x = left + 13; x < left + 200; x++) {
            Color color = color(image, x, y);

            if(color.getRed() < 60 && color.getGreen() < 60 && color.getBlue() < 60) {
               return true;
            }
         }
      }

      return false;
   }

   private void card(VizMark mark) throws Exception {
      // a page colour of its own shows what the card doesn't cover
      chart.vs().getFormatInfo().getFormat(
         inetsoft.uql.viewsheet.internal.VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
         .setBackgroundValue("#00FF00");
      sheet.full("Card1", new Rectangle(40, 60, 280, 180), mark, card -> {
         card.setStripes(EnumSet.allOf(Side.class));
         card.setStripeWidth(4);
      }).getVSAssemblyInfo().getFormat().getUserDefinedFormat().setRoundCornerValue(20);
   }

   private String svg() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      sheet.write(new SVGVSExporter(out));
      return out.toString(StandardCharsets.UTF_8);
   }

   private static BufferedImage draw(String svg) throws Exception {
      return draw(svg, 1);
   }

   static BufferedImage draw(String svg, int scale) throws Exception {
      BufferedImage[] image = new BufferedImage[1];
      ImageTranscoder transcoder = new ImageTranscoder() {
         @Override
         public BufferedImage createImage(int width, int height) {
            return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
         }

         @Override
         public void writeImage(BufferedImage drawn, TranscoderOutput output) {
            image[0] = drawn;
         }
      };

      if(scale > 1) {
         Matcher width = Pattern.compile("<svg[^>]* width=\"(\\d+)").matcher(svg);
         assertTrue(width.find(), "premise: the width of the file");
         transcoder.addTranscodingHint(
            SVGAbstractTranscoder.KEY_WIDTH, Float.parseFloat(width.group(1)) * scale);
      }

      transcoder.transcode(new TranscoderInput(new StringReader(svg)), null);
      return image[0];
   }

   private static Color color(BufferedImage image, int x, int y) {
      // the export starts 8 px above and left of the first object
      return new Color(image.getRGB(x - 40 + 8, y - 60 + 8));
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private static final Color PAGE = Color.GREEN;
   private static final Color ACCENT = new Color(0x0490FF);

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
