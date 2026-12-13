/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.graph.VGraph;
import inetsoft.report.Hyperlink;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.gui.viewsheet.VSChart;
import inetsoft.report.io.viewsheet.svg.SVGVSExporter;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.SymbolRun;
import inetsoft.uql.viewsheet.internal.richtitle.SymbolShape;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleCell;
import inetsoft.uql.viewsheet.internal.richtitle.TitleColumn;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRow;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.geom.Dimension2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feature #83691: the HTML, Excel and PowerPoint exports draw a modern-marked chart's rich
 * title as one picture over the title lane. Runs the real exporters, which need this module's
 * classes (Excel, PowerPoint) or batik to paint the chart (HTML).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleOfficeExportTest {
   @Test
   void excelAddsOnePictureForTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      int without = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      int with = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");

      assertEquals(without + 1, with, "the rich title adds one picture");
   }

   @Test
   void pptAddsOnePictureForTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      int without = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      int with = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      assertEquals(without + 1, with, "the rich title adds one picture");
   }

   @Test
   void htmlWritesTheTitleImageWithItsId() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      String without = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      String with = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      assertFalse(without.contains(TITLE_ID), "no rich title, no title image");
      assertTrue(with.contains("<img id='" + TITLE_ID + "'"), "the rich title image is written");
   }

   @Test
   void htmlCarriesTheTitleLinkOnTheTitleImage() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      info.setTitleLinkValue(new Hyperlink(LINK, Hyperlink.WEB_LINK));
      info.setRichTitle(RichTitleFixtures.pattern("A"));

      String html = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      int start = html.indexOf("<img id='" + TITLE_ID + "'");
      assertTrue(start >= 0, "the rich title image is written");
      String img = html.substring(start, html.indexOf("/>", start));
      assertTrue(img.contains("window.open(\"" + LINK), "the image opens the title link: " +
         img.substring(0, Math.min(img.length(), 300)));
   }

   @Test
   void htmlTitleImageCarriesTheSentenceAsAlt() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      info.getRichTitle().setAltTextValue(SENTENCE);

      String html = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      assertEquals(SENTENCE, info.getSpokenTitle(), "precondition: the sentence");
      int start = html.indexOf("<img id='" + TITLE_ID + "'");
      assertTrue(start >= 0, "the rich title image is written");
      String img = html.substring(start, html.indexOf("/>", start));
      Matcher alt = Pattern.compile(" alt='([^']*)'").matcher(img);
      assertTrue(alt.find(), "the image has an alt: " +
         img.substring(0, Math.min(img.length(), 300)));
      assertEquals(SENTENCE, unescape(alt.group(1)));
   }

   @Test
   void excelAndPptPicturesCarryTheSentenceAsDescription() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      info.getRichTitle().setAltTextValue(SENTENCE);

      byte[] excel = export(FileFormatInfo.EXPORT_TYPE_EXCEL);
      byte[] ppt = export(FileFormatInfo.EXPORT_TYPE_POWERPOINT);

      assertEquals(SENTENCE, info.getSpokenTitle(), "precondition: the sentence");
      assertTrue(descriptions(excel, "xl/drawings/").contains(SENTENCE),
                 "the Excel picture's description: " + descriptions(excel, "xl/drawings/"));
      assertTrue(descriptions(ppt, "ppt/slides/").contains(SENTENCE),
                 "the PowerPoint picture's description: " + descriptions(ppt, "ppt/slides/"));
   }

   @Test
   void everyFormatWritesTheFootnoteImage() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Revenue"));
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setTooltipValue("Revenue this month from active customers.");
      cell.getRuns().add(symbol);
      title.getCells().add(cell);
      info.setRichTitle(title);
      String htmlOff = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);
      int excelOff = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");
      int pptOff = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      title.setInfoFootnote(true);
      String html = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);
      int excel = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");
      int ppt = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      assertFalse(htmlOff.contains(FOOTNOTE_ID), "no footnote with the option off");
      assertTrue(html.contains("<img id='" + FOOTNOTE_ID + "'"), "the footnote image is written");
      assertEquals(excelOff + 1, excel, "the footnote adds one Excel picture");
      assertEquals(pptOff + 1, ppt, "the footnote adds one PowerPoint picture");
   }

   @Test
   void aPngCardKeepsTheFootnotesBand() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      RichTitle title = infoTitle();
      info.setRichTitle(title);
      CardExporter off = new CardExporter();
      export(off);
      title.setInfoFootnote(true);
      CardExporter on = new CardExporter();

      export(on);

      assertNotNull(off.card, "precondition: the card is sized to its graph");
      assertNull(off.note, "precondition: no footnote with the option off");
      assertNotNull(on.note, "precondition: the footnote is written");
      // the card ends as far above the box bottom as without the footnote
      assertEquals(off.box.getMaxY() - off.card.getMaxY(), on.box.getMaxY() - on.card.getMaxY(),
                   0.001, "the card keeps the band: " + on.card + " in " + on.box);
      assertTrue(on.note.getY() >= on.card.getY() && on.note.getMaxY() <= on.card.getMaxY(),
                 "the footnote sits on the card: " + on.note + " " + on.card);
   }

   @Test
   void anExpandedPngCardStopsAtTheBoxWithAFootnote() {
      ChartVSAssemblyInfo info = markedChart();
      RichTitle title = infoTitle();
      title.setInfoFootnote(true);
      info.setRichTitle(title);
      Dimension box = info.getPixelSize();
      VGraph tall = mock(VGraph.class);
      when(tall.getBounds()).thenReturn(new Rectangle2D.Double(0, 0, box.width, box.height * 3));
      CardExporter exporter = new CardExporter();

      Dimension2D plain = exporter.cardSize(info, tall);
      ((AbstractVSExporter) exporter).chartFootnote = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of())), 30, 10, box.width, "note");
      Dimension2D noted = exporter.cardSize(info, tall);

      assertTrue(plain.getHeight() > box.height, "precondition: the card grows to the graph");
      assertEquals(box.height, noted.getHeight(), 0.001,
                   "with a footnote the card ends at the box, where the footnote is");
      assertEquals(plain.getWidth(), noted.getWidth(), 0.001);
   }

   // "Revenue" and an info symbol with text
   private static RichTitle infoTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Revenue"));
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setTooltipValue("Revenue this month from active customers.");
      cell.getRuns().add(symbol);
      title.getCells().add(cell);
      return title;
   }

   private void export(AbstractVSExporter exporter) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.export(box, "Current View", 0, null);
   }

   /**
    * A PNG exporter that records the chart's card, its box and the footnote's bounds.
    */
   private static final class CardExporter extends SVGVSExporter {
      CardExporter() {
         super(new ByteArrayOutputStream());
      }

      @Override
      protected void writeChart(Graphics2D g2, VSChart chart, VGraph vgraph,
                                Rectangle2D bounds)
      {
         Dimension size = chart.getPixelSize();
         box = bounds;
         card = new Rectangle2D.Double(bounds.getX(), bounds.getY(), size.width, size.height);
         super.writeChart(g2, chart, vgraph, bounds);
      }

      @Override
      protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly titleBox,
                                     BufferedImage img, Insets insets, String alt,
                                     boolean footnote)
      {
         if(footnote) {
            note = getTitleImageBounds(getHelper(), titleBox, insets);
         }

         super.writeTitleImage(info, titleBox, img, insets, alt, footnote);
      }

      Dimension2D cardSize(ChartVSAssemblyInfo info, VGraph graph) {
         return getGraphCardSize(info, graph);
      }

      private Rectangle2D box;
      private Rectangle2D card;
      private Rectangle2D note;
   }

   // the descr attribute values of the XML parts in a package folder
   private static List<String> descriptions(byte[] ooxml, String folder) throws Exception {
      List<String> found = new ArrayList<>();

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(ooxml))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            String name = entry.getName();

            if(name.startsWith(folder) && name.endsWith(".xml")) {
               String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
               Matcher descr = Pattern.compile(" descr=\"([^\"]*)\"").matcher(xml);

               while(descr.find()) {
                  found.add(unescape(descr.group(1)));
               }
            }
         }
      }

      return found;
   }

   // the five predefined XML entities and numeric references
   private static String unescape(String text) {
      Matcher ref = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").matcher(text);
      StringBuilder out = new StringBuilder();

      while(ref.find()) {
         String name = ref.group(1);
         String c;

         switch(name) {
         case "amp":
            c = "&";
            break;
         case "lt":
            c = "<";
            break;
         case "gt":
            c = ">";
            break;
         case "quot":
            c = "\"";
            break;
         case "apos":
            c = "'";
            break;
         default:
            c = new String(Character.toChars(name.startsWith("#x") ?
               Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1))));
         }

         ref.appendReplacement(out, Matcher.quoteReplacement(c));
      }

      ref.appendTail(out);
      return out.toString();
   }

   // the fixture's chart hides its title
   private ChartVSAssemblyInfo markedChart() {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      return info;
   }

   // the entries of the package folder, the folder's own entry left out
   private static int countEntries(byte[] ooxml, String folder) throws Exception {
      int count = 0;

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(ooxml))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            String name = entry.getName();

            if(name.startsWith(folder) && name.length() > folder.length()) {
               count++;
            }
         }
      }

      return count;
   }

   private byte[] export(int type) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         type, PortalThemesManager.getColorTheme(), out, false, null);
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.export(box, "Current View", 0, null);
      exporter.write();
      return out.toByteArray();
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static final String CHART = "Chart1";
   private static final String TITLE_ID = "richTitle_" + CHART;
   private static final String FOOTNOTE_ID = "richTitleFootnote_" + CHART;
   private static final String LINK = "https://example.com/rich";
   // markup, quotes and non-ASCII a writer must escape
   private static final String SENTENCE = "Revenue <up> & 'steady' \"Q3\" " + (char) 0xFC;
}
