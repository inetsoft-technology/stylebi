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

import inetsoft.report.PdfAltTexts;
import inetsoft.report.PdfContent;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A PDF draws a KPI card as text and paths, each part in its place. The card is 220 by 100 at
 * (40, 60) with a 4 px stripe on each side, a padding of 12 and, in light, a border of 1; the
 * numbers follow from that.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardPdfExportTest {
   @Test
   void theFrameAndThePiecesOfALightCardAreInTheirPlaces() throws Exception {
      full(VizMark.MODERN_LIGHT, striped());
      PdfContent pdf = new PdfContent(sheet.pdf(false));

      assertEquals(List.of(), pdf.imageAlphas(), "no picture");
      assertEquals(List.of(), pdf.strokes(), "no line is stroked");
      int frame = frame(pdf);
      assertPath(pdf, frame, Color.WHITE, 1, 40, 60, 220, 100);
      assertPath(pdf, frame + 1, LIGHT_ACCENT, 1, 41, 61, 218, 98);
      assertEquals(new Rectangle(40, 60, 220, 100), pdf.fills().get(frame + 2).bounds().getBounds(),
                   "the border");
      PdfContent.Text label = pdf.find("New MRR");
      assertEquals(new Point(57, 77), label.clip().getBounds().getLocation(), "the content box");
      assertEquals(186, label.clip().getWidth(), 0.01);
      assertEquals(57, label.x(), 0.01);
      assertEquals(12, label.size(), 0.01);
      assertEquals(24, pdf.find("$41,200").size(), 0.01);
      assertEquals(57, pdf.find("$41,200").x(), 0.01);
      assertTrue(pdf.find("$41,200").baseline() > label.baseline());

      for(String text : List.of("New MRR", "$41,200", "6.2%", "vs previous month")) {
         assertEquals(1, count(pdf.text(), text), text);
      }
   }

   @Test
   void aDarkCardHasNoBorderAndOneCoatOfItsFill() throws Exception {
      full(VizMark.MODERN_DARK, striped());
      PdfContent pdf = new PdfContent(sheet.pdf(false));
      int frame = 0;

      while(!pdf.fills().get(frame).bounds().equals(new Rectangle(40, 60, 220, 100))) {
         frame++;
      }

      assertPath(pdf, frame, new Color(0xAAAAAA), 38 / 255f, 40, 60, 220, 100);
      assertPath(pdf, frame + 1, new Color(0x4FA5FF), 1, 40, 60, 220, 100);
      Rectangle2D content = pdf.find("New MRR").clip();
      assertEquals(new Point(56, 76), content.getBounds().getLocation());
      assertEquals(188, content.getWidth(), 0.01);
      long coats = pdf.fills().stream()
         .filter(f -> f.bounds().contains(new Rectangle(41, 61, 218, 98)) && f.alpha() < 1).count();
      assertEquals(1, coats, "a second coat would be darker");
   }

   @Test
   void aLowCardCutsItsPiecesAboveTheStripe() throws Exception {
      TextVSAssembly card = full(VizMark.MODERN_LIGHT, striped());
      card.setPixelSize(new Dimension(220, 60));
      PdfContent pdf = new PdfContent(sheet.pdf(false));

      // border 1, stripe 4 and padding 12 above and below leave 26 px
      assertTrue(pdf.texts().stream().allMatch(t -> t.clip().getMaxY() <= 60 + 17 + 26.01));
      assertTrue(pdf.texts().stream().anyMatch(t -> t.clip().getMaxY() > 60 + 17 + 25),
                 "premise: a line crosses the edge");
   }

   // a round clip is dropped on the printer itself, a path is not
   @Test
   void theRoundCornerIsInThePaths() throws Exception {
      TextVSAssembly card = full(VizMark.MODERN_LIGHT, striped());
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setRoundCornerValue(20);
      PdfContent pdf = new PdfContent(sheet.pdf(false));
      int frame = frame(pdf);

      for(int i = frame; i < frame + 3; i++) {
         Shape path = pdf.fillShapes().get(i);
         // the corner is 5.86 px in on the diagonal
         assertFalse(path.contains(40 + 5, 60 + 5), "part " + i);
         assertFalse(path.contains(260 - 5, 160 - 5), "part " + i);
      }

      assertTrue(pdf.fillShapes().get(frame).contains(40 + 7, 60 + 7));
      assertTrue(pdf.fillShapes().get(frame + 1).contains(43, 110), "the left stripe");
      assertFalse(pdf.fillShapes().get(frame + 1).contains(46, 110), "it is 4 px wide");
   }

   @Test
   void aTaggedCardIsOneFigureAndItsFrameSaysNothing() throws Exception {
      full(VizMark.MODERN_LIGHT, striped());
      String pdf = sheet.pdf(true);

      assertEquals(1, PdfAltTexts.altTexts(pdf).size());
      assertTrue(PdfAltTexts.altTexts(pdf).get(0).startsWith("New MRR, $41,200"));
      assertEquals(1, count(pdf, "/Figure <</MCID"));
      assertEquals(0, count(pdf, "/P <</MCID"), "no empty paragraph");
      // unbalanced marks fail here
      new PdfContent(pdf);
      assertEquals(0, PdfAltTexts.altTexts(sheet.pdf(false)).size(), "as a chart's title");
   }

   // border 1 and padding 12 above and below leave no content box
   @Test
   void aCardTooLowForItsPiecesStillHasItsSentence() throws Exception {
      full(VizMark.MODERN_LIGHT, card -> {}).setPixelSize(new Dimension(220, 24));
      String pdf = sheet.pdf(true);

      assertEquals("", new PdfContent(pdf).text().strip(), "premise: no pieces");
      assertEquals(1, PdfAltTexts.altTexts(pdf).size());
      assertTrue(PdfAltTexts.altTexts(pdf).get(0).startsWith("New MRR, $41,200"));
      assertEquals(1, count(pdf, "/Figure <</MCID"));
   }

   @Test
   void theParametersInItsTextsAreFilledIn() throws Exception {
      chart.box().getVariableTable().put("region", "East");
      full(VizMark.MODERN_LIGHT, card -> card.setLabel("Sales for {parameter.region}"));
      String pdf = sheet.pdf(true);

      assertEquals("Sales for East, $41,200", PdfAltTexts.altTexts(pdf).get(0)
         .substring(0, "Sales for East, $41,200".length()));
      assertEquals(1, count(new PdfContent(pdf).text(), "Sales for East"));
   }

   private TextVSAssembly full(VizMark mark, java.util.function.Consumer<KpiCard> settings)
      throws Exception
   {
      return sheet.full("Card1", new Rectangle(40, 60, 220, 100), mark, settings);
   }

   // without an icon, so that the texts start at the content's edge
   private static java.util.function.Consumer<KpiCard> striped() {
      return card -> {
         card.setIcon(null);
         card.setStripes(EnumSet.allOf(Side.class));
         card.setStripeWidth(4);
      };
   }

   private static int frame(PdfContent pdf) {
      for(int i = 0; i < pdf.fills().size(); i++) {
         if(LIGHT_ACCENT.equals(pdf.fills().get(i).color())) {
            return i - 1;
         }
      }

      throw new AssertionError("no stripe in " + pdf.fills());
   }

   private static void assertPath(PdfContent pdf, int index, Color color, float alpha, int x,
                                  int y, int width, int height)
   {
      PdfContent.Path path = pdf.fills().get(index);
      assertEquals(color, path.color());
      assertEquals(alpha, path.alpha(), 0.01);
      assertEquals(x, path.bounds().getX(), 0.01);
      assertEquals(y, path.bounds().getY(), 0.01);
      assertEquals(width, path.bounds().getWidth(), 0.02);
      assertEquals(height, path.bounds().getHeight(), 0.02);
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private static final Color LIGHT_ACCENT = new Color(0x0490FF);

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
