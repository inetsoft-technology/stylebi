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

import inetsoft.report.*;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.io.viewsheet.pdf.*;
import inetsoft.report.io.viewsheet.svg.*;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.storage.*;
import inetsoft.test.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.*;
import org.apache.poi.xslf.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart's footer in real files of every format, under real plots.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartFooterFormatsTest {
   @BeforeEach
   void setUp() {
      info = chart.info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelOffset(new Point(37, 53));
      info.setPixelSize(new Dimension(600, 400));
      info.setPadding(new Insets(5, 7, 9, 11));
      info.setFooter(FooterFixtures.twoRows());
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   // a scrolling chart grows to its whole graph when the layout isn't matched, a large one is
   // written in slices
   @ParameterizedTest
   @CsvSource({ "bar,true", "bottom,true", "pie,true", "facet,true", "scroll,true",
                "scroll,false", "sliced,false", "map,true" })
   void nothingOfThePlotIsInTheBand(String kind, boolean match) throws Exception {
      kind(kind);
      note();
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#e0f0e8");
      info.getFormat().getUserDefinedFormat().setAlphaValue(100);
      BufferedImage with = png(match, true);
      BufferedImage band = png(match, false);
      assertEquals(new Dimension(band.getWidth(), band.getHeight()),
                   new Dimension(with.getWidth(), with.getHeight()));
      Rectangle drawn = difference(with, band);
      int bottom = MARGIN + info.getFootnoteInsets().bottom;
      int height = info.getFooterBand(600, 400, false) - 4;

      assertTrue(drawn.width > 400, "from the start to the end: " + drawn);
      assertTrue(drawn.y >= with.getHeight() - bottom - height &&
                    drawn.y + drawn.height <= with.getHeight() - bottom,
                 "only the band changes: " + drawn + " of " + with.getHeight());

      // with the gap above it, the card and nothing else
      for(int y = band.getHeight() - bottom - height - 4; y < band.getHeight() - MARGIN - 2; y++)
      {
         for(int x = MARGIN + 2; x < band.getWidth() - MARGIN - 2; x++) {
            assertEquals(0xE0F0E8, band.getRGB(x, y) & 0xFFFFFF, kind + " at " + x + "," + y);
         }
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { 120, 320 })
   void aLongEndTextIsCutWithinThePadding(int width) throws Exception {
      info.setPixelSize(new Dimension(width, 400));
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#e0f0e8");
      info.getFormat().getUserDefinedFormat().setAlphaValue(100);
      RichTitle footer = FooterFixtures.texts("Start");
      FooterFixtures.add(footer, 0, 1, new TextRun(
         "r2", "Source: subscriptions, events and sessions of the billing service, by month"));
      info.setFooter(footer);
      Insets insets = info.getFootnoteInsets();
      Rectangle drawn = difference(png(true, true), png(true, false));

      assertTrue(drawn.width > width / 2, "premise: " + drawn);
      assertTrue(drawn.x >= MARGIN + insets.left &&
                    drawn.x + drawn.width <= MARGIN + width - insets.right, drawn + "");

      List<String> slide = texts((XSLFGroupShape) slides(true, "Current View").get(0).getShapes()
         .stream().filter(s -> s instanceof XSLFGroupShape).reduce((a, b) -> b).orElseThrow());
      String last = slide.get(slide.size() - 1);
      assertTrue(last.startsWith("Source") && last.endsWith("\u2026"), last);
      // the page writes the ellipsis apart
      String letters = last.substring(0, last.length() - 1);
      List<String> written = new PdfContent(pdf()).texts().stream().map(PdfContent.Text::text)
         .filter(text -> text.startsWith("Source")).toList();
      assertEquals(List.of(letters), written);
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aSlideHasTheFooterAsOneGroupOfEditableText(boolean match) throws Exception {
      kind(match ? "bar" : "sliced");
      note();
      List<XSLFShape> shapes = slides(match, "Current View").get(0).getShapes();
      List<XSLFGroupShape> groups = shapes.stream().filter(s -> s instanceof XSLFGroupShape)
         .map(s -> (XSLFGroupShape) s).toList();
      assertEquals(3, groups.size(), "the title, the footnote and one footer");
      XSLFGroupShape footer = groups.get(2);

      assertEquals(List.of("1-2h is the largest bucket", "Source: sessions",
                           "Forecast if nothing changes.", "\u2014"), texts(footer));
      assertTrue(footer.getAnchor().getY() >= groups.get(1).getAnchor().getMaxY(),
                 "under the footnote");
      assertSame(footer, shapes.get(shapes.size() - 1), "read last");
      info.setDataTime(DataTime.NONE);
      assertEquals(info.getSpokenFooter(), ((CTGroupShape) footer.getXmlObject())
         .getNvGrpSpPr().getCNvPr().getDescr());
      assertEquals(1, shapes.stream()
         .filter(s -> s.getXmlObject().toString().contains("Source: sessions")).count());
   }

   @Test
   void eachBookmarksSlideHasItsOwnFooter() throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = exporter(FileFormatInfo.EXPORT_TYPE_POWERPOINT, out);
      exporter.setMatchLayout(true);
      String[] texts = { "128 of 185", "40 of 61", null };

      for(int i = 0; i < texts.length; i++) {
         info.setFooter(texts[i] == null ? null : FooterFixtures.texts(texts[i]));
         chart.box().clearGraph(TitleRunScriptFixture.CHART);
         exporter.export(chart.box(), "View" + i, i, null);
      }

      exporter.write();
      List<XSLFSlide> slides =
         new XMLSlideShow(new ByteArrayInputStream(out.toByteArray())).getSlides();
      assertEquals(3, slides.size());

      for(int i = 0; i < 3; i++) {
         List<String> drawn = slides.get(i).getShapes().stream()
            .filter(s -> s instanceof XSLFGroupShape).map(s -> texts((XSLFGroupShape) s).get(0))
            .toList();
         assertEquals(texts[i] == null ? List.of() : List.of(texts[i]), drawn);
      }
   }

   @Test
   void aWorkbookHasTheFooterAsOnePictureWithItsText() throws Exception {
      List<XSSFPicture> with = pictures(false);
      info.setFooter(null);
      List<XSSFPicture> without = pictures(false);
      info.setFooter(FooterFixtures.twoRows());
      info.setDataTime(DataTime.NONE);

      assertEquals(without.size() + 1, with.size());
      XSSFPicture footer = with.get(with.size() - 1);
      assertEquals(info.getSpokenFooter(),
                   footer.getCTPicture().getNvPicPr().getCNvPr().getDescr());
      assertEquals(0, pictures(true).size(), "a sheet of data only has no chart and no footer");
   }

   // a sheet has no fill of its own, so only the chart's card can be dark behind the footer
   @ParameterizedTest
   @CsvSource({ "MODERN_DARK,,false", "MODERN_DARK,#101010,true", "MODERN_DARK,#fafafa,false",
                "MODERN_LIGHT,,false", "MODERN_LIGHT,#222222,true", "MODERN_LIGHT,#ffffff,false" })
   void aWorkbooksFooterHasTheInkOfTheCardItIsOn(VizMark mark, String card, boolean dark)
      throws Exception
   {
      info.setVizMark(mark);
      info.setTitleVisibleValue(true);
      info.getFormat().getUserDefinedFormat().setBackgroundValue(card);
      VSCompositeFormat title =
         info.getFormatInfo().getFormat(ChartVSAssemblyInfo.TITLEPATH, false);

      for(String fill : new String[] { null, "#ffffff", "#000000" }) {
         title.getUserDefinedFormat().setBackgroundValue(fill);
         List<XSSFPicture> pictures = pictures(false);
         BufferedImage footer = ImageIO.read(new ByteArrayInputStream(
            pictures.get(pictures.size() - 1).getPictureData().getData()));
         assertTrue(footer.getHeight() < 100, "premise: the footer's picture");
         assertTrue(has(footer, Tone.MUTED.ink(dark)), "title fill " + fill);
         assertFalse(has(footer, Tone.MUTED.ink(!dark)), "title fill " + fill);
      }
   }

   private static boolean has(BufferedImage image, Color color) {
      for(int y = 0; y < image.getHeight(); y++) {
         for(int x = 0; x < image.getWidth(); x++) {
            if(image.getRGB(x, y) == color.getRGB()) {
               return true;
            }
         }
      }

      return false;
   }

   @Test
   void aPdfHasTheFooterAsTextAndATaggedOneReadsItLastAndOnce() throws Exception {
      note();
      String plain = pdf();
      PdfContent pdf = new PdfContent(plain);
      PdfContent.Text start = pdf.find("1-2h is the largest bucket");
      PdfContent.Text end = pdf.find("Source: sessions");
      PdfContent.Text second = pdf.find("Forecast if nothing changes.");
      assertEquals(start.baseline(), end.baseline(), 0.01, "one row");
      assertTrue(end.x() > start.x() + 400, "at the end");
      assertTrue(second.baseline() > start.baseline());
      assertEquals(1f, start.alpha());
      assertEquals(List.of(), PdfAltTexts.altTexts(plain), "untagged");

      String accessible = SreeEnv.getProperty("accessibility.enabled");
      SreeEnv.setProperty("accessibility.enabled", "true");

      try {
         List<String> read = PdfAltTexts.altTexts(pdf());
         info.setDataTime(DataTime.NONE);
         String spoken = info.getSpokenFooter();
         assertEquals(spoken, read.get(read.size() - 1));
         assertEquals(info.getSpokenTitle(), read.get(0));
         assertEquals(1, read.stream().filter(t -> t.contains("Source: sessions")).count());
      }
      finally {
         SreeEnv.setProperty("accessibility.enabled", accessible);
      }
   }

   // the time is a dash, as the data is embedded
   @ParameterizedTest
   @CsvSource({ "bar,0.6", "bottom,1", "pie,1", "facet,1", "scroll,0.6" })
   void aPrintedPageHasTheFooterUnderThePlot(String kind, float scale) throws Exception {
      kind(kind);
      PrintLayout layout = new PrintLayout();
      PrintInfo page = new PrintInfo();
      page.setUnit("inches");
      layout.setPrintInfo(page);
      layout.setScaleFont(scale);
      layout.setVSAssemblyLayouts(new ArrayList<>(List.of(new VSAssemblyLayout(
         TitleRunScriptFixture.CHART, new Point(20, 30), new Dimension(420, 300)))));
      chart.vs().getLayoutInfo().setPrintLayout(layout);
      String compress = SreeEnv.getProperty("pdf.compress.text");
      SreeEnv.setProperty("pdf.compress.text", "false");

      try {
         PdfContent pdf = new PdfContent(pdf());
         double top = pdf.find("1-2h is the largest bucket").clip().getY();
         List<PdfContent.Text> plot = pdf.texts().stream()
            .filter(t -> t.baseline() < top).toList();
         assertTrue(plot.size() > 5, "premise: labels and legends: " + plot.size());
         assertEquals(List.of("1-2h is the largest bucket", "Source: sessions",
                              "Forecast if nothing changes."),
                      pdf.texts().stream().filter(t -> t.baseline() >= top)
                         .map(PdfContent.Text::text).limit(3).toList());
         assertEquals(plot.size() + 4, pdf.texts().size(), "and its missing time: " + pdf.text());

         for(PdfContent.Path fill : pdf.fills()) {
            Rectangle2D seen = fill.clip() == null ? fill.bounds() :
               fill.bounds().createIntersection(fill.clip());
            assertTrue(fill.color().equals(Color.WHITE) || seen.getMaxY() <= top + 0.5 ||
                          seen.getY() >= top, kind + " over the footer: " + fill);
         }
      }
      finally {
         SreeEnv.setProperty("pdf.compress.text", compress);
         chart.vs().getLayoutInfo().setPrintLayout(null);
      }
   }

   @Test
   void anHtmlFooterIsReadOnceAndIsNotTheTitlesLink() throws Exception {
      note();
      info.setTitleLinkValue(new Hyperlink("http://example.com/title", Hyperlink.WEB_LINK));
      info.setFooter(FooterFixtures.texts("<b>&\"'</b> \u58f2\u4e0a"));
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      HTMLVSExporter exporter = new HTMLVSExporter(out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      Document page = Jsoup.parse(out.toString(StandardCharsets.UTF_8));
      Element footer = page.getElementById("chartFooter_Chart1");

      assertEquals("<b>&\"'</b> \u58f2\u4e0a", footer.text());
      assertEquals(info.getSpokenFooter(), footer.attr("aria-label"));
      assertEquals("", footer.attr("onclick"));
      assertNotEquals("", page.getElementById("richTitle_Chart1").attr("onclick"), "premise");
      assertEquals(List.of("richTitle_Chart1", "richTitleFootnote_Chart1", "chartFooter_Chart1"),
                   page.select("[role=img]").eachAttr("id"));
   }

   @Test
   void anSvgFooterIsShapes() throws Exception {
      TextRun run = (TextRun) info.getFooter().getRun("r1");
      run.setForeground(RunColor.parse("#19766d"));
      String with = svg();
      info.setFooter(null);
      String without = svg();

      assertTrue(with.contains("rgb(25,118,109)"));
      assertFalse(without.contains("rgb(25,118,109)"));
      assertEquals(without.split("<image", -1).length, with.split("<image", -1).length);
   }

   private void kind(String kind) {
      VSChartInfo cinfo = info.getVSChartInfo();

      switch(kind) {
      case "bottom" -> info.getChartDescriptor().getLegendsDescriptor()
         .setLayout(LegendsDescriptor.BOTTOM);
      case "pie" -> {
         cinfo.setSeparatedGraph(false);
         cinfo.setChartType(GraphTypes.CHART_PIE);
         cinfo.updateChartType(true);
      }
      case "map" -> {
         VSMapInfo map = new VSMapInfo();
         map.setChartType(GraphTypes.CHART_MAP);
         map.setMeasureMapType("U.S.");
         map.setChartDescriptor(info.getChartDescriptor());
         VSChartGeoRef geo = new VSChartGeoRef(new AttributeRef(null, "Region"));
         geo.setGroupColumnValue("Region");
         geo.getGeographicOption().setLayerValue("2");
         map.addGeoField(geo);
         info.setVSChartInfo(map);
      }
      case "facet" -> cinfo.addXField(
         0, (ChartRef) cinfo.getColorField().getDataRef().clone());
      case "scroll", "sliced" -> {
         ChartRef[] xrefs = cinfo.getXFields();
         ChartRef[] yrefs = cinfo.getYFields();
         cinfo.removeXFields();
         cinfo.removeYFields();
         List.of(yrefs).forEach(cinfo::addXField);
         List.of(xrefs).forEach(cinfo::addYField);
         cinfo.setHeightResized(true);
         cinfo.setUnitHeightRatio(4);

         if(kind.equals("sliced")) {
            info.setPixelSize(new Dimension(1300, 900));
         }
      }
      default -> {
      }
      }
   }

   // a rich title with an info footnote
   private void note() {
      SymbolRun symbol = new SymbolRun("r9", SymbolShape.INFO);
      symbol.setTooltipValue("What it means");
      RichTitle rich = TitleRunScriptFixture.title(new TextRun("r1", "Revenue"), symbol);
      rich.setInfoFootnote(true);
      chart.use(rich);
   }

   private BufferedImage png(boolean match, boolean draw) throws Exception {
      chart.box().clearGraph(TitleRunScriptFixture.CHART);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PNGVSExporter exporter = new PNGVSExporter(out) {
         @Override
         protected void drawFooter(ChartVSAssemblyInfo info, TextVSAssembly box,
                                   ResolvedRichTitle footer, String alt)
         {
            if(draw) {
               super.drawFooter(info, box, footer, alt);
            }
         }
      };
      exporter.setMatchLayout(match);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return ImageIO.read(new ByteArrayInputStream(out.toByteArray()));
   }

   private String svg() throws Exception {
      chart.box().clearGraph(TitleRunScriptFixture.CHART);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      SVGVSExporter exporter = new SVGVSExporter(out);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toString(StandardCharsets.UTF_8);
   }

   private String pdf() throws Exception {
      chart.box().clearGraph(TitleRunScriptFixture.CHART);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFVSExporter exporter = new PDFVSExporter(
         LibManagerProvider.getInstance(), Cluster.getInstance(), FileSystemService.getInstance(),
         DataSpace.getDataSpace(), out)
      {
         {
            ((PDFCoordinateHelper) getHelper()).getPrinter().setCompressText(false);
         }
      };
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toString(StandardCharsets.ISO_8859_1);
   }

   private List<XSLFSlide> slides(boolean match, String name) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = exporter(FileFormatInfo.EXPORT_TYPE_POWERPOINT, out);
      exporter.setMatchLayout(match);
      exporter.export(chart.box(), name, 0, null);
      exporter.write();
      return new XMLSlideShow(new ByteArrayInputStream(out.toByteArray())).getSlides();
   }

   private List<XSSFPicture> pictures(boolean dataOnly) throws Exception {
      chart.box().clearGraph(TitleRunScriptFixture.CHART);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = exporter(FileFormatInfo.EXPORT_TYPE_EXCEL, out);
      exporter.setOnlyDataComponents(dataOnly);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
      List<XSSFPicture> pictures = new ArrayList<>();

      for(int i = 0; i < book.getNumberOfSheets(); i++) {
         XSSFDrawing drawing = book.getSheetAt(i).getDrawingPatriarch();

         if(drawing != null) {
            drawing.getShapes().stream().filter(s -> s instanceof XSSFPicture)
               .forEach(s -> pictures.add((XSSFPicture) s));
         }
      }

      return pictures;
   }

   private static AbstractVSExporter exporter(int format, OutputStream out) throws Exception {
      return (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         format, PortalThemesManager.getColorTheme(), out);
   }

   private static List<String> texts(XSLFGroupShape group) {
      return group.getShapes().stream().filter(s -> s instanceof XSLFTextBox)
         .map(s -> ((XSLFTextBox) s).getText()).toList();
   }

   // the bounds of the pixels that differ
   private static Rectangle difference(BufferedImage a, BufferedImage b) {
      Rectangle bounds = new Rectangle(-1, -1);

      for(int y = 0; y < a.getHeight(); y++) {
         for(int x = 0; x < a.getWidth(); x++) {
            if(a.getRGB(x, y) != b.getRGB(x, y)) {
               bounds.add(new Rectangle(x, y, 1, 1));
            }
         }
      }

      return bounds;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private ChartVSAssemblyInfo info;
   // of a picture around its dashboard
   private static final int MARGIN = 8;
}
