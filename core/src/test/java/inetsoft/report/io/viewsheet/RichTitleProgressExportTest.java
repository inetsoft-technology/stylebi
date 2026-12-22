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
import inetsoft.graph.data.DataSet;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.SectionBand;
import inetsoft.report.TabularSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.internal.PainterElementDef;
import inetsoft.report.internal.SectionElementDef;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Every export that draws a rich title draws its progress bar: the title image a PDF, HTML or
 * PNG export carries, and the painter the print layout adds, show the fill from the bar's left
 * to its fill width and the track after it, where the resolved title puts them.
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
class RichTitleProgressExportTest {
   @BeforeEach
   void saveSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void aPdfTitleImageCarriesTheBar() throws Exception {
      boardChart(VizMark.MODERN_LIGHT);
      CapturingPdf exporter = new CapturingPdf();

      export(exporter);

      assertEquals(1, exporter.titleImages.size(), "precondition: the title image is written");
      assertBarAtItsBox(exporter.titleImages.get(0), IMAGE_SCALE, exporter.rich, LIGHT_FILL,
                        LIGHT_TRACK);
   }

   @Test
   void aDarkPdfTitleImageCarriesTheDarkBar() throws Exception {
      boardChart(VizMark.MODERN_DARK);
      CapturingPdf exporter = new CapturingPdf();

      export(exporter);

      assertBarAtItsBox(exporter.titleImages.get(0), IMAGE_SCALE, exporter.rich, DARK_FILL,
                        DARK_TRACK);
   }

   @Test
   void theExportedBarIsTheBarTheScreenDraws() throws Exception {
      ChartVSAssemblyInfo info = boardChart(VizMark.MODERN_LIGHT);
      CapturingPdf exporter = new CapturingPdf();

      export(exporter);

      ResolvedRun exported = onlyBar(exporter.rich);
      ResolvedRun screen = onlyBar(exporter.richChart.resolveRichTitle(false, false));
      assertEquals(box(exporter.richChart.resolveRichTitle(false, false)), box(exporter.rich));
      assertEquals(screen.getFillWidth(), exported.getFillWidth());
      assertEquals(Math.round(exported.getWidth() * 0.72), (long) exported.getFillWidth());
      assertNotNull(info.getRichTitle(), "premise: the chart has its title");
   }

   @Test
   void anHtmlPageCarriesTheBarInItsTitleImage() throws Exception {
      stubSvgSupport();
      boardChart(VizMark.MODERN_LIGHT);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      CapturingHtml exporter = new CapturingHtml(out);

      export(exporter);
      exporter.write();
      String html = out.toString(StandardCharsets.UTF_8);

      Matcher img = Pattern.compile("<img id='richTitle_" + CHART +
                                    "'[^>]*src='data:image/png;base64,([^']+)'").matcher(html);
      assertTrue(img.find(), "the page has the title image: " + html);
      BufferedImage written = ImageIO.read(new ByteArrayInputStream(
         Base64.getDecoder().decode(img.group(1))));
      assertEquals(exporter.titleImages.get(0).getWidth(), written.getWidth(),
                   "precondition: the title image is the one written");
      assertBarAtItsBox(written, IMAGE_SCALE, exporter.rich, LIGHT_FILL, LIGHT_TRACK);
   }

   @Test
   void aPngCarriesTheBar() throws Exception {
      stubSvgSupport();
      boardChart(VizMark.MODERN_LIGHT);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      CapturingPng exporter = new CapturingPng(out);

      export(exporter);
      exporter.write();
      BufferedImage png = ImageIO.read(new ByteArrayInputStream(out.toByteArray()));

      assertNotNull(png, "a PNG is written");
      assertBarAtItsBox(exporter.titleImages.get(0), IMAGE_SCALE, exporter.rich, LIGHT_FILL,
                        LIGHT_TRACK);
      // the page draws the title image at 1x, where the bar's place is not known: find it
      ResolvedRun bar = onlyBar(exporter.rich);
      int[] found = findBar(png, LIGHT_FILL, LIGHT_TRACK);
      int fill = found[2] - found[1];
      int whole = found[3] - found[1];

      assertTrue(Math.abs(fill - bar.getFillWidth()) <= 1,
                 "fill " + fill + " for " + bar.getFillWidth());
      assertTrue(Math.abs(whole - bar.getWidth()) <= 1,
                 "bar " + whole + " for " + bar.getWidth());
   }

   @Test
   void thePrintLayoutPainterDrawsTheBar() throws Exception {
      ChartVSAssemblyInfo info = boardChart(VizMark.MODERN_LIGHT);
      Rectangle tbounds = new Rectangle(20, 30, 500, 80);

      SectionBand band = printTitle(info, tbounds);

      PainterElementDef element = null;

      for(int i = 0; i < band.getElementCount(); i++) {
         if(band.getElement(i) instanceof PainterElementDef def &&
            def.getPainter() instanceof RichTitlePainter)
         {
            assertNull(element, "one title painter");
            element = def;
         }
      }

      assertNotNull(element, "the print layout adds the title painter");
      RichTitlePainter painter = (RichTitlePainter) element.getPainter();
      Rectangle bounds = band.getBounds(band.getElementIndex(element));
      BufferedImage img = new BufferedImage(bounds.width, bounds.height,
                                            BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         painter.paint(g, 0, 0, bounds.width, bounds.height);
      }
      finally {
         g.dispose();
      }

      assertBarAtItsBox(img, 1, painter.getTitle(), LIGHT_FILL, LIGHT_TRACK);
   }

   @Test
   void aHiddenBarExportsAsIfDeleted() throws Exception {
      ChartVSAssemblyInfo info = boardChart(VizMark.MODERN_LIGHT);
      ProgressRun bar = (ProgressRun) info.getRichTitle().getRuns().get(2);
      bar.setTarget("0");
      bar.setHideWhenEmpty(true);
      CapturingPdf hidden = new CapturingPdf();
      export(hidden);

      info.getRichTitle().getCells().get(1).getRuns().remove(bar);
      CapturingPdf deleted = new CapturingPdf();
      export(deleted);

      assertTrue(runs(hidden.rich).stream().noneMatch(r -> "progress".equals(r.getKind())));
      assertImagesEqual(deleted.titleImages.get(0), hidden.titleImages.get(0));
   }

   @Test
   void aTitleWithoutABarDrawsNoBarColour() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(500, 300));
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      CapturingPdf exporter = new CapturingPdf();

      export(exporter);

      assertEquals(1, exporter.titleImages.size(), "precondition: the title image is written");
      BufferedImage img = exporter.titleImages.get(0);
      assertTrue(runs(exporter.rich).stream().noneMatch(r -> "progress".equals(r.getKind())));
      assertImagesEqual(RichTitlePainter.toImage(exporter.rich, img.getWidth() / IMAGE_SCALE,
                                                 img.getHeight() / IMAGE_SCALE, IMAGE_SCALE),
                        img);

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            int p = img.getRGB(x, y) | 0xff000000;
            assertNotEquals(LIGHT_FILL.getRGB(), p, "a fill pixel at " + x + "," + y);
            assertNotEquals(LIGHT_TRACK.getRGB(), p, "a track pixel at " + x + "," + y);
         }
      }
   }

   // centre row of the bar: the fill colour inside its share, the track colour after it
   private static void assertBarAtItsBox(BufferedImage img, int scale, ResolvedRichTitle rich,
                                         Color fill, Color track)
   {
      Rectangle box = box(rich);
      int fillWidth = onlyBar(rich).getFillWidth();
      assertTrue(fillWidth > 0 && fillWidth < box.width, "premise: a part filled: " + fillWidth);
      int y = scale * box.y + scale * box.height / 2;
      int left = scale * box.x;
      int end = scale * (box.x + fillWidth);
      int right = scale * (box.x + box.width);

      for(int x = left + scale; x < end - scale; x++) {
         assertEquals(fill.getRGB(), img.getRGB(x, y), "fill at " + x);
      }

      for(int x = end + scale; x < right - scale; x++) {
         assertEquals(track.getRGB(), img.getRGB(x, y), "track at " + x);
      }

      assertTrue(closer(img.getRGB(end - 1, y), fill, track), "the fill reaches " + end);
      assertTrue(closer(img.getRGB(end, y), track, fill), "the track starts at " + end);
      assertEquals(0, img.getRGB(left, scale * box.y) >>> 24 & 0xf0,
                   "the bar's corner is round");
   }

   // on the row with the most fill pixels: the first fill pixel, the end of the fill and the
   // end of the track after it
   private static int[] findBar(BufferedImage img, Color fill, Color track) {
      int row = -1;
      int most = 0;

      for(int y = 0; y < img.getHeight(); y++) {
         int n = 0;

         for(int x = 0; x < img.getWidth(); x++) {
            n += isExact(img.getRGB(x, y), fill) ? 1 : 0;
         }

         if(n > most) {
            most = n;
            row = y;
         }
      }

      assertTrue(row >= 0, "a fill pixel is drawn");
      int x = 0;

      while(!isExact(img.getRGB(x, row), fill)) {
         x++;
      }

      int start = x;

      while(x < img.getWidth() && closer(img.getRGB(x, row), fill, track)) {
         x++;
      }

      int fillEnd = x;

      while(x < img.getWidth() && isNear(img.getRGB(x, row), track)) {
         x++;
      }

      return new int[] { row, start, fillEnd, x };
   }

   // within 2 of each channel, as an exporter may re-encode
   private static boolean isExact(int p, Color c) {
      return Math.abs(((p >> 16) & 0xff) - c.getRed()) <= 2 &&
         Math.abs(((p >> 8) & 0xff) - c.getGreen()) <= 2 && Math.abs((p & 0xff) - c.getBlue()) <= 2;
   }

   private static boolean isNear(int p, Color c) {
      return distance(p, c) < 60;
   }

   private static boolean closer(int p, Color to, Color than) {
      return distance(p, to) < distance(p, than);
   }

   private static int distance(int p, Color c) {
      return Math.abs(((p >> 16) & 0xff) - c.getRed()) + Math.abs(((p >> 8) & 0xff) -
         c.getGreen()) + Math.abs((p & 0xff) - c.getBlue());
   }

   private static void assertImagesEqual(BufferedImage expected, BufferedImage actual) {
      assertEquals(expected.getWidth(), actual.getWidth(), "width");
      assertEquals(expected.getHeight(), actual.getHeight(), "height");

      for(int x = 0; x < expected.getWidth(); x++) {
         for(int y = 0; y < expected.getHeight(); y++) {
            assertEquals(expected.getRGB(x, y), actual.getRGB(x, y), x + "," + y);
         }
      }
   }

   // the bar's box in the title's own coordinates
   private static Rectangle box(ResolvedRichTitle rich) {
      for(ResolvedCell cell : rich.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  return new Rectangle(cell.getX() + line.getX() + run.getX(),
                                       rich.getOffsetY() + cell.getY() + line.getTop() +
                                          run.getTop(), run.getWidth(), run.getHeight());
               }
            }
         }
      }

      throw new AssertionError("no bar");
   }

   private static ResolvedRun onlyBar(ResolvedRichTitle rich) {
      List<ResolvedRun> bars = runs(rich).stream()
         .filter(r -> "progress".equals(r.getKind())).toList();
      assertEquals(1, bars.size(), "one bar");
      return bars.get(0);
   }

   private static List<ResolvedRun> runs(ResolvedRichTitle rich) {
      List<ResolvedRun> runs = new ArrayList<>();

      for(ResolvedCell cell : rich.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            runs.addAll(line.getRuns());
         }
      }

      return runs;
   }

   // a title line, then "72%", a bar of 72 against 100 and "Target $3.2M"
   private ChartVSAssemblyInfo boardChart(VizMark mark) {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(mark);
      info.setPixelSize(new Dimension(500, 300));
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell top = new TitleCell(0, 0);
      top.getRuns().add(new TextRun("r1", "Quota attainment"));
      TitleCell bottom = new TitleCell(1, 0);
      bottom.getRuns().add(new TextRun("r2", "72%"));
      bottom.getRuns().add(new ProgressRun("r3", "72", "100"));
      bottom.getRuns().add(new TextRun("r4", "Target $3.2M"));
      title.getCells().add(top);
      title.getCells().add(bottom);
      info.setRichTitle(title);
      return info;
   }

   // the print layout's title of the chart, in a fresh section
   private static SectionBand printTitle(ChartVSAssemblyInfo info, Rectangle tbounds)
      throws Exception
   {
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      Field reportField = VsToReportConverter.class.getDeclaredField("report");
      reportField.setAccessible(true);
      reportField.set(converter, report);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);
      Method add = VsToReportConverter.class.getDeclaredMethod(
         "addChartTitle", ChartVSAssemblyInfo.class, Rectangle.class, String.class);
      add.setAccessible(true);
      add.invoke(converter, info, tbounds, SECTION);
      return section.getSection().getSectionContent()[0];
   }

   // core has no batik: an SVG support that only gives plain graphics
   private static void stubSvgSupport() {
      SVGSupport svg = mock(SVGSupport.class);
      when(svg.createSVGGraphics()).thenAnswer(
         inv -> new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics());
      SVGSupport._CACHE[0] = svg;
   }

   private ChartVSAssemblyInfo titledChart() {
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      // the fixture's chart hides its title
      info.setTitleVisibleValue(true);
      return info;
   }

   private ViewsheetSandbox getBox() {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      return rvs.getViewsheetSandbox().orElseThrow();
   }

   private void export(AbstractVSExporter exporter) throws Exception {
      exporter.export(getBox(), "Current View", 0, null);
   }

   private static boolean isChart(VSAssembly assembly) {
      return assembly != null && CHART.equals(assembly.getAbsoluteName());
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(true);
      return event;
   }

   /**
    * Exports only the chart and keeps the title images it writes; the chart body and the PDF
    * text are not drawn, as they need batik and ArabicTextUtilImpl, which core lacks.
    */
   private static final class CapturingPdf extends PDFVSExporter {
      CapturingPdf() {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && isChart(assembly);
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
      }

      @Override
      protected void writeText(VSAssembly assembly, String txt) {
      }

      @Override
      protected void writeRichTitle(TextVSAssembly titleObj, ChartVSAssemblyInfo info,
                                    ResolvedRichTitle rich)
      {
         this.rich = rich;
         richChart = info;
         super.writeRichTitle(titleObj, info, rich);
      }

      @Override
      protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly titleObj,
                                     BufferedImage img, Insets insets, String alt,
                                     boolean footnote)
      {
         if(!footnote) {
            titleImages.add(img);
         }

         super.writeTitleImage(info, titleObj, img, insets, alt, footnote);
      }

      private final List<BufferedImage> titleImages = new ArrayList<>();
      private ResolvedRichTitle rich;
      private ChartVSAssemblyInfo richChart;
   }

   // an HTML export of the chart only, its body not painted
   private static final class CapturingHtml extends HTMLVSExporter {
      CapturingHtml(ByteArrayOutputStream out) {
         super(out);
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && isChart(assembly);
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
      }

      @Override
      protected void writeRichTitle(TextVSAssembly titleObj, ChartVSAssemblyInfo info,
                                    ResolvedRichTitle rich)
      {
         this.rich = rich;
         super.writeRichTitle(titleObj, info, rich);
      }

      @Override
      protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly titleObj,
                                     BufferedImage img, Insets insets, String alt,
                                     boolean footnote)
      {
         if(!footnote) {
            titleImages.add(img);
         }

         super.writeTitleImage(info, titleObj, img, insets, alt, footnote);
      }

      private final List<BufferedImage> titleImages = new ArrayList<>();
      private ResolvedRichTitle rich;
   }

   // a PNG export of the chart only, its body not painted
   private static final class CapturingPng extends PNGVSExporter {
      CapturingPng(ByteArrayOutputStream out) {
         super(out);
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && isChart(assembly);
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
      }

      @Override
      protected void writeRichTitle(TextVSAssembly titleObj, ChartVSAssemblyInfo info,
                                    ResolvedRichTitle rich)
      {
         this.rich = rich;
         super.writeRichTitle(titleObj, info, rich);
      }

      @Override
      protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly titleObj,
                                     BufferedImage img, Insets insets, String alt,
                                     boolean footnote)
      {
         if(!footnote) {
            titleImages.add(img);
         }

         super.writeTitleImage(info, titleObj, img, insets, alt, footnote);
      }

      private final List<BufferedImage> titleImages = new ArrayList<>();
      private ResolvedRichTitle rich;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private SVGSupport savedSvgSupport;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String SECTION = "section1";
   private static final int IMAGE_SCALE = AbstractVSExporter.RICH_TITLE_IMAGE_SCALE;
   private static final Color LIGHT_FILL = ProgressRun.defaultFill(false);
   private static final Color LIGHT_TRACK = Tone.MUTED.fill(false);
   private static final Color DARK_FILL = ProgressRun.defaultFill(true);
   private static final Color DARK_TRACK = Tone.MUTED.fill(true);
}
