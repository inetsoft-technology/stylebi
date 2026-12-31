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

import inetsoft.report.Hyperlink;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HTML draws a KPI card as one filled box with its stripes, and its pieces as an image to
 * assistive technology right above it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardHtmlExportTest {
   @Test
   void theFrameIsOneElementWithTheFillTheStripesAndTheBorder() throws Exception {
      sheet.full("Card1", BOUNDS, VizMark.MODERN_LIGHT, card -> {
         card.setStripes(List.of(Side.TOP, Side.RIGHT));
         card.setStripeWidth(4);
      });
      String frame = frame("Card1");

      assertTrue(frame.contains("left:40px;top:60px;width:220px;height:100px;"), frame);
      assertTrue(frame.contains("box-sizing:border-box;"), "the border lies in the box");
      assertTrue(frame.contains("border-radius:6px;"), frame);
      assertTrue(frame.contains("border-top:1px solid "), frame);
      assertTrue(frame.contains("overflow:hidden;"), "the corner cuts the stripes");
      assertEquals(1, count(frame, "rgba(255,255,255,1.0)"), "the fill");
      assertEquals(2, count(frame, "rgba(4,144,255,1.0)"), "the stripes");
      assertTrue(frame.contains("left:0;right:0;top:0;height:4px;"), frame);
      assertTrue(frame.contains("top:0;bottom:0;right:0;width:4px;"), frame);
   }

   @Test
   void theOtherSidesAreInTheirPlaces() throws Exception {
      sheet.full("Card1", BOUNDS, VizMark.MODERN_DARK, card -> {
         card.setStripes(List.of(Side.LEFT, Side.BOTTOM));
         card.setStripeWidth(12);
      });
      String frame = frame("Card1");

      assertTrue(frame.contains("top:0;bottom:0;left:0;width:12px;"), frame);
      assertTrue(frame.contains("left:0;right:0;bottom:0;height:12px;"), frame);
      // one coat of the translucent card, 15 % of 170
      assertEquals(1, count(html(), "rgba(170,170,170,0.14901961)"));
   }

   @Test
   void thePiecesAreReadOnceAndLieOverTheFrame() throws Exception {
      sheet.full("Card1", BOUNDS, VizMark.MODERN_LIGHT, card -> {
         card.setStripes(List.of(Side.TOP));
         card.setStripeWidth(4);
      });
      String html = html();

      assertEquals(1, count(html, "aria-label='New MRR, $41,200"));
      assertEquals(1, count(html, "role='img'"));
      assertFalse(frame("Card1").contains("role="), "the frame says nothing");
      assertFalse(html.contains("<img"), "no picture");

      for(String text : List.of(">New MRR<", ">$41,200<", ">6.2%<", ">vs previous month<")) {
         assertEquals(1, count(html, text), text);
      }

      String title = html.substring(html.indexOf("<div id='richTitle_Card1'"));
      // border 1, stripe 4 on top, padding 12
      assertTrue(title.contains("left:53px;top:77px;width:194px;height:70px;"),
                 title.substring(0, 400));
      assertEquals(zIndex(frame("Card1")) + 1, zIndex(title));
   }

   // border 1 and padding 12 above and below leave no content box
   @Test
   void aCardTooLowForItsPiecesStillHasItsSentence() throws Exception {
      sheet.full("Card1", BOUNDS, VizMark.MODERN_LIGHT, card -> card.setLabel("It's <b>"))
         .setPixelSize(new Dimension(220, 24));
      String html = html();

      assertFalse(html.contains("richTitle_Card1"), "premise: no pieces");
      assertTrue(html.contains(
         "<div id='Card1' role='img' aria-label='It&#39;s &lt;b&gt;, $41,200"), html);
      assertEquals(1, count(html, "aria-label="));
   }

   @Test
   void theWholeCardIsItsLinkAndAHostileUrlStaysAString() throws Exception {
      TextVSAssembly card = sheet.full("Card1", BOUNDS, VizMark.MODERN_LIGHT, c -> {});
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setHyperlinkValue(
         new Hyperlink("https://example.com/?a='b'\")+alert(1)", Hyperlink.WEB_LINK));
      String frame = frame("Card1");
      String attributes = frame.substring(0, frame.indexOf('>'));

      assertTrue(attributes.contains("cursor:pointer' onclick='if(!window.getSelection()"), frame);
      assertFalse(attributes.contains("\")+alert(1)"), "the string is not left");
      assertFalse(attributes.contains("'b'"), "the attribute is not left");
   }

   @Test
   void aCardWithoutAFillHasNone() throws Exception {
      TextVSAssembly card = sheet.full("Card1", BOUNDS, VizMark.MODERN_DARK, c -> {});
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setAlphaValue(0);

      assertTrue(frame("Card1").contains("background:rgba(170,170,170,0.0)"));
   }

   @Test
   void aCardWithoutTheModernMarkIsWrittenAsText() throws Exception {
      sheet.full("Card1", BOUNDS, VizMark.MODERN_LIGHT, c -> {}).getVSAssemblyInfo()
         .setVizMark(null);
      String html = html();

      assertTrue(html.contains("New MRR"), "premise");
      assertFalse(html.contains("id='Card1'"));
      assertFalse(html.contains("richTitle_Card1"));
   }

   private String html() throws Exception {
      return new String(sheet.export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);
   }

   private String frame(String name) throws Exception {
      String html = html();
      int start = html.indexOf("<div id='" + name + "'");
      assertTrue(start >= 0, "premise: the frame of " + name);
      return html.substring(start, html.indexOf("<div id='richTitle_" + name + "'"));
   }

   private static int zIndex(String element) {
      Matcher matcher = Pattern.compile("z-index:(\\d+)").matcher(element);
      assertTrue(matcher.find());
      return Integer.parseInt(matcher.group(1));
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private static final Rectangle BOUNDS = new Rectangle(40, 60, 220, 100);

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
