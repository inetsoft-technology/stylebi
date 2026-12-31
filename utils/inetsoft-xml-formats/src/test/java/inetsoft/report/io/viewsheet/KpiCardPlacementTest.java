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
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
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
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Where and at what size a KPI card is exported: on a scaled dashboard, in an embedded one, and
 * with the values of each bookmark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardPlacementTest {
   // laid out at the scaled size, its texts and stripes would leave the box
   @Test
   void aScaledDashboardIsExportedAtItsOwnSize() throws Exception {
      TextVSAssembly card = card(chart.vs(), new Point(40, 60));
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      String plain = html();
      info.setScaledSize(new Dimension(500, 250));
      assertEquals(new Dimension(500, 250), info.getCardSize(), "premise: scaled on the screen");

      assertEquals(plain, html());
      assertEquals(new Dimension(500, 250), info.getCardSize(), "the open card stays");
   }

   @Test
   void theCopyHasTheSizeItIsAskedFor() throws Exception {
      TextVSAssembly card = card(chart.vs(), new Point(40, 60));
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setScaledSize(new Dimension(500, 250));
      KpiCardDrawing drawing = KpiCardDrawing.of(card, new Dimension(300, 80), null);

      assertEquals(new Dimension(300, 80), drawing.geometry().size());
      assertEquals(new Dimension(300, 80), drawing.frame().getPreferredSize());
      // border 1, stripe 4 on the left, padding 12
      assertEquals(300 - 17 - 13, drawing.title().getWidth());
      assertEquals(new Insets(13, 17, 13, 13), drawing.insets());
      assertEquals(new Dimension(220, 100), card.getPixelSize(), "the card itself stays");
   }

   @Test
   void aCardInAnEmbeddedDashboardIsAtItsPlace() throws Exception {
      Viewsheet inner = new Viewsheet();
      inner.getVSAssemblyInfo().setName("Inner1");
      card(inner, new Point(60, 40));
      chart.vs().addAssembly(inner);
      inner.getVSAssemblyInfo().setPixelOffset(new Point(130, 70));
      inner.layout();
      String html = html();

      assertTrue(html.contains("<div id='Inner1.Card1'"), "premise: it is exported");
      String frame = html.substring(html.indexOf("<div id='Inner1.Card1'"));
      // the embedded dashboard starts at its first object
      assertTrue(frame.substring(0, frame.indexOf('>')).contains("left:130px;top:70px;"), frame);
      String title = frame.substring(frame.indexOf("<div id='richTitle_Inner1.Card1'"));
      assertTrue(title.substring(0, title.indexOf('>')).contains("left:147px;top:83px;"), title);
   }

   @Test
   void eachSheetHasTheValuesOfItsTime() throws Exception {
      TextVSAssembly card = card(chart.vs(), new Point(40, 60));
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = new HTMLVSExporter(out);
      exporter.setSandbox(chart.box());
      exporter.setAssetEntry(chart.rvs().getEntry());
      exporter.setRuntimeViewsheet(chart.rvs());
      exporter.setMatchLayout(true);
      exporter.export(chart.box(), "North", 0, null);
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setCardData(
         KpiCardExportFixture.DATA.toBuilder().value(1234567d).build());
      chart.view("Card1");
      exporter.export(chart.box(), "East", 1, null);
      exporter.write();
      String html = out.toString(StandardCharsets.UTF_8);

      for(String value : List.of("$41,200", "$1,234,567")) {
         assertEquals(2, html.split("aria-label='New MRR, " + java.util.regex.Pattern.quote(value) +
                                       "|>" + java.util.regex.Pattern.quote(value) + "<", -1)
            .length - 1, value + " is drawn and said once");
      }
   }

   private TextVSAssembly card(Viewsheet vs, Point pos) throws Exception {
      TextVSAssembly card = sheet.full(
         "Card1", new Rectangle(pos, new Dimension(220, 100)), VizMark.MODERN_LIGHT, c -> {
            c.setStripes(List.of(Side.LEFT));
            c.setStripeWidth(4);
         });

      if(vs != chart.vs()) {
         chart.vs().removeAssembly("Card1");
         card = (TextVSAssembly) card.clone();
         card.setViewsheet(vs);
         vs.addAssembly(card);
      }

      return card;
   }

   private String html() throws Exception {
      return new String(sheet.export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);
   }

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
