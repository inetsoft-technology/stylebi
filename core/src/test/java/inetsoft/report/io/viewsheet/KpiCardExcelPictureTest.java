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
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.web.viewsheet.service.ExcelVSExporter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * Excel gets one picture of a KPI card. Its fill is opaque, as Excel shows nothing behind a
 * picture, and its ink can be read on that very fill, both measured in the picture.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardExcelPictureTest {
   // the fills are worked out by hand
   @ParameterizedTest
   @CsvSource({
      // the look's own card, tinted: 12 % of 0490FF over white, 18 % of 4FA5FF over 252428
      "MODERN_LIGHT,        ,    , false, FFFFFF, 4.5",
      "MODERN_LIGHT,        ,    , true,  E1F2FF, 4.5",
      "MODERN_DARK,         ,    , false, 252428, 4.5",
      "MODERN_DARK,         ,    , true,  2D3B4F, 4.5",
      // an author's translucent fill over the look's card
      "MODERN_LIGHT, #1C1B1F, 40, false, A4A4A5, 4.5",
      "MODERN_DARK,  #1C1B1F, 40, false, 212024, 4.5",
      // an author's fill that doesn't suit the look
      "MODERN_LIGHT, #1C1B1F, 100, false, 1C1B1F, 4.5",
      "MODERN_DARK,  #FFFFFF, 100, false, FFFFFF, 4.5",
      "MODERN_DARK,  #FFFF99, 100, false, FFFF99, 4.5",
      "MODERN_DARK,  #003366, 100, false, 003366, 4.5",
      // on a middle grey the dark ink has 3.16 and the light one 3.04
      "MODERN_LIGHT, #808080, 100, false, 808080, 3.1",
      "MODERN_DARK,  #808080, 100, false, 808080, 3.1",
      // the tint alone
      "MODERN_LIGHT, #808080, 0, true, E1F2FF, 4.5",
      "MODERN_DARK,  #808080, 0, true, 2D3B4F, 4.5"
   })
   void theInkCanBeReadOnTheFill(VizMark mark, String background, Integer alpha, boolean tinted,
                                 String expected, double contrast) throws Exception
   {
      TextVSAssembly card = card(mark, tinted);
      fill(card, background, alpha);
      BufferedImage image = picture();
      Color fill = new Color(image.getRGB(2 * 200, 2 * 80), true);

      assertEquals(255, fill.getAlpha(), "opaque");
      assertNear(new Color(Integer.parseInt(expected, 16)), fill);
      assertTrue(contrast(image, fill) >= contrast,
                 "contrast " + contrast(image, fill) + " on " + expected);
   }

   // the tint of one look can be on the other side of the middle than that of the other look
   @ParameterizedTest
   @CsvSource({
      // 18 % of white over 585858
      "MODERN_DARK, #585858, #FFFFFF, 767676, 3.5",
      // 18 % of the look's 4FA5FF
      "MODERN_DARK, #6E6E6E, ,        687888, 3.4",
      "MODERN_DARK, #727272, ,        6C7B8B, 3.3",
      "MODERN_DARK, #747474, ,        6D7D8D, 3.2",
   })
   void theInkFitsTheTintedFillThatIsPainted(VizMark mark, String background, String accent,
                                             String expected, double contrast) throws Exception
   {
      TextVSAssembly card = card(mark, true);
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getKpiCard().setAccent(
         accent == null ? null : Color.decode(accent));
      fill(card, background, 100);
      BufferedImage image = picture();
      Color fill = new Color(image.getRGB(2 * 200, 2 * 80), true);

      assertNear(new Color(Integer.parseInt(expected, 16)), fill);
      assertTrue(contrast(image, fill) >= contrast,
                 "contrast " + contrast(image, fill) + " on " + expected);
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT", "MODERN_DARK" })
   void everyInkIsTheBetterOneOnItsOwnTint(VizMark mark) throws Exception {
      TextVSAssembly card = card(mark, true);
      KpiCard settings = ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getKpiCard();

      for(String accent : new String[] { null, "#FFFFFF", "#FFD500", "#000000", "#C00000" }) {
         settings.setAccent(accent == null ? null : Color.decode(accent));

         for(int grey = 0; grey < 256; grey++) {
            fill(card, String.format("#%02x%02x%02x", grey, grey, grey), 100);
            KpiCardDrawing drawing = KpiCardDrawing.opaque(card, null);
            Color fill = drawing.geometry().fill();
            String where = accent + " over " + grey;

            assertEquals(255, fill.getAlpha(), where);
            assertTrue(contrast(ink(drawing, "$41,200"), fill) >= 2.9,
                       where + ": " + contrast(ink(drawing, "$41,200"), fill));
            assertTrue(contrast(ink(drawing, "New MRR"), fill) >= 4.5,
                       where + ": " + contrast(ink(drawing, "New MRR"), fill));
         }
      }
   }

   @Test
   void aHugeCardGetsAPictureThatFitsIntoMemory() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, true);
      card.setPixelSize(new Dimension(9000, 6000));
      BufferedImage image = picture();

      assertTrue((long) image.getWidth() * image.getHeight() <= 16_010_000L,
                 image.getWidth() + " x " + image.getHeight());
      assertEquals(1.5, image.getWidth() / (double) image.getHeight(), 0.001);
      assertNear(new Color(0xE1F2FF),
                 new Color(image.getRGB(image.getWidth() - 40, image.getHeight() - 40)));
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT", "MODERN_DARK" })
   void withoutAFillTheCellsShowAndTheInkIsForWhite(VizMark mark) throws Exception {
      fill(card(mark, false), "#808080", 0);
      BufferedImage image = picture();

      assertEquals(0, image.getRGB(2 * 200, 2 * 80) >>> 24, "nothing is painted");
      assertTrue(contrast(image, Color.WHITE) >= 4.5);
   }

   // the page of the dashboard isn't in the workbook
   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT, #202020", "MODERN_DARK, #202020", "MODERN_DARK, #808080" })
   void withoutAFillTheMutedInkIsForWhiteToo(VizMark mark, String page) throws Exception {
      TextVSAssembly card = card(mark, false);
      fill(card, "#808080", 0);
      chart.vs().getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue(page);
      Color label = ink(KpiCardDrawing.opaque(card, null), "New MRR");

      assertTrue(contrast(label, Color.WHITE) >= 4.5, label + "");
   }

   // border 1, stripes of 4 and padding 12 leave 66 px, in which the third line is cut
   @Test
   void aCutLineEndsAboveTheBottomStripe() throws Exception {
      sheet.full("Card1", new Rectangle(40, 60, 220, 100), VizMark.MODERN_LIGHT, card -> {
         card.setIcon(null);
         card.setTargetValue(null);
         card.setTrend(KpiCard.Trend.NONE);
         card.setStripes(List.of(KpiCard.Side.TOP, KpiCard.Side.BOTTOM));
         card.setStripeWidth(4);
      });
      BufferedImage image = picture();

      assertTrue(isInked(image, 80, 83, Color.WHITE), "premise: a line goes to the end");
      assertFalse(isInked(image, 83, 95, Color.WHITE), "the padding is empty");
      assertFalse(isInked(image, 95, 99, new Color(0x0490FF)), "the stripe is whole");
   }

   // whether rows of the card, its round corners left out, have another colour than the fill
   private static boolean isInked(BufferedImage image, int from, int to, Color fill) {
      for(int y = 2 * from; y < 2 * to; y++) {
         for(int x = 2 * 17; x < 2 * 203; x++) {
            if(image.getRGB(x, y) != fill.getRGB()) {
               return true;
            }
         }
      }

      return false;
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT, #1C1B1F", "MODERN_DARK, #FFFFFF" })
   void theAuthorsInkStays(VizMark mark, String background) throws Exception {
      TextVSAssembly card = card(mark, false);
      fill(card, background, 100);
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setForegroundValue("#D9480F");
      BufferedImage image = picture();
      boolean found = false;

      for(int y = 60; y < 120; y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            found |= image.getRGB(x, y) == 0xFFD9480F;
         }
      }

      assertTrue(found);
   }

   @Test
   void onlyTheRoundCornersAreTransparent() throws Exception {
      card(VizMark.MODERN_DARK, false);
      BufferedImage image = picture();

      assertEquals(440, image.getWidth(), "2 px per px");
      assertEquals(200, image.getHeight());
      assertEquals(0, image.getRGB(0, 0) >>> 24);
      assertEquals(0, image.getRGB(439, 199) >>> 24);
      assertEquals(255, image.getRGB(0, 100) >>> 24);
      assertEquals(255, image.getRGB(220, 0) >>> 24);
   }

   @Test
   void onePictureHasTheWholeCardAndItsSentence() throws Exception {
      card(VizMark.MODERN_LIGHT, false);
      picture();

      assertEquals(List.of("New MRR, $41,200"), alts);
      assertEquals(List.of(new Insets(0, 0, 0, 0)), insets);
      assertEquals(List.of(), texts, "no text box beside it");
   }

   private TextVSAssembly card(VizMark mark, boolean tinted) throws Exception {
      // without a comparison the card shows the sum of all rows
      sheet.table(KpiCardExportFixture.SALES,
                  KpiCardExportFixture.rows(new Object[] { "2024-06-30", 41200 }));
      return sheet.full("Card1", new Rectangle(40, 60, 220, 100), mark, card -> {
         card.setComparison(inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Comparison.NONE);
         card.setTargetValue(null);
         card.setTrend(inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Trend.NONE);
         card.setIcon(null);
         card.setTinted(tinted);
      });
   }

   private static void fill(TextVSAssembly card, String background, Integer alpha) {
      VSFormat user = card.getVSAssemblyInfo().getFormat().getUserDefinedFormat();

      if(background != null) {
         user.setBackgroundValue(background);
         user.setAlphaValue(alpha);
      }
   }

   private BufferedImage picture() throws Exception {
      AbstractVSExporter exporter = mock(
         ExcelVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      List<BufferedImage> images = new ArrayList<>();
      doAnswer(call -> {
         images.add(call.getArgument(2));
         insets.add(call.getArgument(3));
         alts.add(call.getArgument(4));
         return null;
      }).when(exporter).writeTitleImage(any(), any(), any(), any(), any(), anyBoolean());
      doAnswer(call -> texts.add(call.getArgument(1)))
         .when(exporter).writeText(any(VSAssembly.class), any());
      exporter.export(chart.box(), "Current View", 0, null);
      assertEquals(1, images.size(), "one picture");
      return images.get(0);
   }

   // the best contrast in the row of the value, which is its ink
   private static double contrast(BufferedImage image, Color fill) {
      double best = 0;

      for(int y = 66; y < 110; y++) {
         for(int x = 26; x < 240; x++) {
            Color color = new Color(image.getRGB(x, y), true);

            if(color.getAlpha() == 255) {
               best = Math.max(best, contrast(color, fill));
            }
         }
      }

      return best;
   }

   private static double contrast(Color ink, Color fill) {
      double a = luminance(ink) + 0.05;
      double b = luminance(fill) + 0.05;
      return Math.max(a, b) / Math.min(a, b);
   }

   private static Color ink(KpiCardDrawing drawing, String text) {
      return drawing.title().getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .filter(run -> text.equals(run.getText())).findFirst().orElseThrow().getAwtColor();
   }

   private static double luminance(Color color) {
      return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) +
         0.0722 * linear(color.getBlue());
   }

   private static double linear(int channel) {
      double c = channel / 255d;
      return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
   }

   private static void assertNear(Color expected, Color actual) {
      assertTrue(Math.abs(expected.getRed() - actual.getRed()) <= 2 &&
                    Math.abs(expected.getGreen() - actual.getGreen()) <= 2 &&
                    Math.abs(expected.getBlue() - actual.getBlue()) <= 2,
                 expected + " but was " + actual);
   }

   private final List<String> alts = new ArrayList<>();
   private final List<Insets> insets = new ArrayList<>();
   private final List<String> texts = new ArrayList<>();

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
