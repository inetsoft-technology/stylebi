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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.*;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.internal.PainterElementDef;
import inetsoft.report.pdf.PDF8Generator;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * A print layout draws a KPI card as one painter at the layout's size. The page has no margins, so a
 * pixel of the layout is a point of the page. Reading a page fails on a shape inside a text object.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardPrintTest {
   @Test
   void aCardIsOnePainterElementInItsPlace() throws Exception {
      sheet.plain("Alone", new Rectangle(20, 300, 220, 40), VizMark.MODERN_LIGHT, "under");
      card("Card1", VizMark.MODERN_LIGHT, card -> {});
      sheet.print(1, place("Alone", 20, 20, 100, 40), place("Card1", 20, 30, 300, 80));
      List<ReportElement> elements = elements();

      assertEquals(2, elements.size(), "no text box beside it");
      PainterElementDef element = (PainterElementDef) elements.get(1);
      KpiCardPainter painter = (KpiCardPainter) element.getPainter();
      assertEquals(new Dimension(300, 80), painter.getPreferredSize(), "the layout's size");
      assertTrue(painter.getAltText().startsWith("New MRR, $41,200"));
      assertInstanceOf(TextBoxElement.class, elements.get(0));
      assertTrue(element.getZIndex() > ((PainterElementDef) elements.get(0)).getZIndex());
   }

   // border 1, a stripe of 4 on each side, padding 12
   @Test
   void everyPartIsInItsPlaceAndNoShapeIsInsideAText() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, striped());
      sheet.plain("Text1", new Rectangle(20, 300, 220, 40), VizMark.MODERN_LIGHT, "after");
      sheet.print(1, place("Card1", 40, 60, 300, 180), place("Text1", 40, 260, 220, 40));
      PdfContent pdf = new PdfContent(sheet.pdf(false));

      assertEquals(List.of(), pdf.imageAlphas(), "no picture");
      assertBox(40, 60, 300, 180, fills(pdf, Color.WHITE).get(0));
      assertBox(41, 61, 298, 178, fills(pdf, ACCENT).get(0));
      assertEquals(1, pdf.fills().stream().filter(
         f -> Color.WHITE.equals(f.color()) && f.bounds().getWidth() > 290).count(), "one coat");
      PdfContent.Text label = pdf.find("New MRR");
      Rectangle2D content = label.clip();
      assertEquals(new Point(57, 77), content.getBounds().getLocation());
      assertEquals(266, content.getWidth(), 0.01);
      assertEquals(12, label.size(), 0.01);
      assertEquals(24, pdf.find("$41,200").size(), 0.01);
      Rectangle2D after = pdf.find("after").clip();
      assertTrue(after == null || after.getMaxY() > 270, "the next object isn't cut: " + after);

      for(String piece : List.of("New MRR", "$41,200", "6.2%", "vs previous month",
                                 "82% of target $50,000", "after"))
      {
         assertEquals(1, count(pdf.text(), piece), piece);
      }
   }

   // border 1, stripe 4 and padding 12 at the end
   @Test
   void aCutLineEndsAboveTheBottomStripe() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, card -> {
         card.setIcon(null);
         card.setTargetValue(null);
         card.setTrend(KpiCard.Trend.NONE);
         card.setStripes(List.of(KpiCard.Side.TOP, KpiCard.Side.BOTTOM));
         card.setStripeWidth(4);
      });
      sheet.print(1, place("Card1", 40, 60, 300, 100));
      PdfContent.Text cut = new PdfContent(sheet.pdf(false)).find("vs previous month");

      assertTrue(cut.baseline() > 60 + 100 - 17, "premise: a line is cut");
      assertEquals(60 + 100 - 17, cut.clip().getMaxY(), 0.01);
   }

   // a shape right after a text of the same colour would be written inside the text
   @Test
   void aTextIsEndedBeforeAShapeOfItsColour() throws Exception {
      sheet.plain("Text1", new Rectangle(20, 300, 220, 40), VizMark.MODERN_LIGHT, "before")
         .getVSAssemblyInfo().getFormat().getUserDefinedFormat().setForegroundValue("#0490FF");
      TextVSAssembly card = card("Card1", VizMark.MODERN_LIGHT, c -> {});
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#0490FF");
      TextRun text = new TextRun("r1", "inside");
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.UP);
      text.setForeground(RunColor.fixed(Color.RED));
      symbol.setForeground(RunColor.fixed(Color.RED));
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setRichTitle(
         TitleRunScriptFixture.title(text, symbol));
      sheet.print(1, place("Text1", 40, 10, 220, 40), place("Card1", 40, 60, 300, 180));
      PdfContent pdf = new PdfContent(sheet.pdf(false));

      assertEquals(ACCENT, pdf.find("before").color(), "premise");
      assertEquals(1, fills(pdf, ACCENT).size(), "premise: the card's fill comes next");
      assertEquals(Color.RED, pdf.find("inside").color(), "premise");
      assertEquals(1, fills(pdf, Color.RED).size(), "premise: the symbol comes next");
   }

   @ParameterizedTest
   @CsvSource({ "0.5", "1.5" })
   void theFontScaleReachesTheTextTheIconAndTheTrendButNotTheFrame(float scale) throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, striped());
      sheet.print(1, place("Card1", 40, 60, 400, 400));
      PdfContent full = new PdfContent(sheet.pdf(false));
      sheet.print(scale, place("Card1", 40, 60, 400, 400));
      PdfContent scaled = new PdfContent(sheet.pdf(false));

      assertEquals(12 * scale, scaled.find("New MRR").size(), 0.01);
      assertEquals(24 * scale, scaled.find("$41,200").size(), 0.01);
      // the icon's circle is 26 px, 12 % of the accent
      assertEquals(26, lightest(full).getHeight(), 0.1, "premise");
      assertEquals(26 * scale, lightest(scaled).getHeight(), 1);
      assertEquals(trend(full).getHeight() * scale, trend(scaled).getHeight(), 1.5);
      // border, stripe, padding and corner stay
      assertEquals(new Point(57, 77),
                   scaled.find("New MRR").clip().getBounds().getLocation());
      assertEquals(366, scaled.find("New MRR").clip().getWidth(), 0.01);
      assertBox(40, 60, 400, 400, fills(scaled, Color.WHITE).get(0));
      assertBox(41, 61, 398, 398, fills(scaled, ACCENT).get(0));
      Shape stripes = scaled.fillShapes().get(scaled.fills().indexOf(fills(scaled, ACCENT).get(0)));
      assertTrue(stripes.contains(44.5, 260) && !stripes.contains(45.5, 260), "4 px wide");
   }

   @Test
   void theScaleOfAPrintDoesNotStayOnTheDashboard() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, card -> {});
      String before = drawn(sheet.pdf(false));
      sheet.print(1.5f, place("Card1", 40, 60, 300, 180));
      sheet.pdf(false);
      chart.vs().getLayoutInfo().setPrintLayout(null);

      assertEquals(before, drawn(sheet.pdf(false)));
   }

   @Test
   void aTaggedCardIsOneFigureWithItsSentence() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, striped());
      sheet.print(1, place("Card1", 40, 60, 300, 180));
      String pdf = sheet.pdf(true);

      assertEquals(1, PdfAltTexts.altTexts(pdf).size());
      assertTrue(PdfAltTexts.altTexts(pdf).get(0).startsWith("New MRR, $41,200"));
      assertEquals(1, count(pdf, "/Figure <</MCID"));
      assertEquals(0, count(pdf, "/P <</MCID"), "no empty paragraph");
      new PdfContent(pdf);
      assertEquals(0, PdfAltTexts.altTexts(sheet.pdf(false)).size());
   }

   // the page is 792 points high
   @Test
   void aCardAtThePagesEndMovesToTheNextPageWhole() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, card -> {});
      sheet.print(1, place("Card1", 40, 700, 300, 180));
      PdfContent pdf = new PdfContent(sheet.pdf(false));
      List<PdfContent.Path> frames = pdf.fills().stream().filter(
         f -> Color.WHITE.equals(f.color()) && f.bounds().getWidth() > 290).toList();

      assertEquals(1, frames.size(), "on one page only");
      Rectangle2D frame = frames.get(0).bounds();
      assertTrue(frame.getY() >= 0 && frame.getMaxY() <= 792, "whole: " + frame);
      assertTrue(frames.get(0).clip().getHeight() >= 180, "not cut: " + frames.get(0).clip());
      assertEquals(1, count(pdf.text(), "New MRR"));
      assertEquals(1, count(pdf.text(), "82% of target $50,000"));
   }

   // the objects of a column share a section, which can be higher than the page
   @ParameterizedTest
   @CsvSource({ "7,2,130,180,2", "5,1,180,180,2", "1,1,0,1000,2", "4,1,180,180,1" })
   void everyPartOfEveryCardIsPrinted(int count, int columns, int step, int height, int pages)
      throws Exception
   {
      VSAssemblyLayout[] places = new VSAssemblyLayout[count];

      for(int i = 0; i < count; i++) {
         String label = "Label" + i;
         card("Card" + i, VizMark.MODERN_LIGHT, card -> {
            card.setLabel(label);
            card.setIcon(null);
         });
         places[i] = place("Card" + i, i % columns == 0 ? 20 : 310, 20 + i * step, 260, height);
      }

      sheet.print(1, places);
      String file = sheet.pdf(true);
      PdfContent pdf = new PdfContent(file);
      double printed = pdf.fills().stream().filter(
         f -> Color.WHITE.equals(f.color()) && Math.abs(f.bounds().getWidth() - 260) < 0.1 &&
            Math.abs(f.bounds().getHeight() - height) < 0.1)
         .mapToDouble(f -> f.bounds().createIntersection(f.clip()).createIntersection(PAGE)
            .getHeight()).sum();

      assertEquals(count * height, printed, 1, "no part is lost or printed twice");
      assertEquals(pages, count(file, "/MediaBox"), "pages");
      assertEquals(count, PdfAltTexts.altTexts(file).size(), "each is read once");

      for(int i = 0; i < count; i++) {
         assertTrue(visible(pdf, "Label" + i) > 0, "Label" + i);
      }

      // a line on the page's end is partly on both
      for(String piece : List.of("$41,200", "6.2%", "month", "82%")) {
         assertTrue(visible(pdf, piece) >= count, piece + ": " + visible(pdf, piece));
      }
   }

   private static long visible(PdfContent pdf, String piece) {
      return pdf.texts().stream().filter(t -> t.text().contains(piece) &&
         t.clip().createIntersection(PAGE).contains(t.x(), t.baseline() - t.size() / 3)).count();
   }

   @Test
   void onlyCardsThatFitOnAPageStayWhole() throws Exception {
      card("Card1", VizMark.MODERN_LIGHT, card -> {});
      card("Card2", VizMark.MODERN_LIGHT, card -> {});

      sheet.print(1, place("Card1", 20, 20, 260, 792));
      assertEquals(List.of(false), breakable(), "as high as the page");
      sheet.print(1, place("Card1", 20, 20, 260, 793));
      assertEquals(List.of(true), breakable(), "one pixel higher");
      sheet.print(1, place("Card1", 20, 20, 260, 400), place("Card2", 310, 300, 260, 400));
      assertEquals(List.of(false), breakable(), "two that overlap");
      sheet.print(1, place("Card1", 20, 20, 260, 400), place("Card2", 310, 300, 260, 600));
      assertEquals(List.of(true), breakable(), "two that are higher together");
   }

   // the box behind a chart can be cut, so its section can too
   @Test
   void theSectionOfAChartIsAsBefore() throws Exception {
      ChartVSAssembly second = (ChartVSAssembly) source.copyAssembly("Chart2");
      chart.vs().addAssembly(source);
      chart.vs().addAssembly(second);

      sheet.print(1, place(source.getName(), 20, 20, 260, 180));
      assertEquals(List.of(true), breakable());
      sheet.print(1, place(source.getName(), 20, 20, 260, 500),
                  place("Chart2", 310, 400, 260, 500));
      assertEquals(List.of(true), breakable());
   }

   // whether each section with objects can be cut
   private List<Boolean> breakable() {
      List<Boolean> breakable = new ArrayList<>();
      bands(band -> {
         if(band.getElementCount() > 0) {
            breakable.add(band.isBreakable());
         }
      });
      return breakable;
   }

   @Test
   void theParametersAreFilledInAndTheStoredTextStays() throws Exception {
      chart.box().getVariableTable().put("region", "East");
      TextVSAssembly card =
         card("Card1", VizMark.MODERN_LIGHT, c -> c.setLabel("Sales for {parameter.region}"));
      sheet.print(1, place("Card1", 40, 60, 300, 180));
      String stored = card.getTextValue();
      String pdf = sheet.pdf(true);

      assertEquals(1, count(new PdfContent(pdf).text(), "Sales for East"));
      assertTrue(PdfAltTexts.altTexts(pdf).get(0).startsWith("Sales for East, $41,200"));
      assertEquals(stored, card.getTextValue());
      assertFalse(TitleRunScriptFixture.xml(card).contains("Sales for East"));
   }

   @Test
   void theWholeCardHasTheLink() throws Exception {
      TextVSAssembly card = card("Card1", VizMark.MODERN_LIGHT, c -> {});
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setHyperlinkValue(
         new Hyperlink("https://example.com/a", Hyperlink.WEB_LINK));
      chart.view("Card1");
      sheet.print(1, place("Card1", 40, 60, 300, 180));

      PainterElementDef element = (PainterElementDef) elements().get(0);
      assertEquals("https://example.com/a", element.getHyperlink().getLink());
      assertTrue(sheet.pdf(false).contains("https://example.com/a"));
   }

   @Test
   void aCardThatCannotBeWorkedOutLeavesTheReport() throws Exception {
      two();
      String[] pdf = new String[1];
      List<String> log = errors(VsToReportConverter.class, () -> pdf[0] = print(card -> {
         throw new IllegalStateException("worked out");
      }));

      assertEquals(List.of("Failed to write the card Bad"), log);
      String text = new PdfContent(pdf[0]).text();
      assertEquals(1, count(text, "New MRR"), "the good card");
      assertEquals(1, count(text, "after"));
   }

   // the pieces break after none, one, or all of their cells
   @ParameterizedTest
   @CsvSource({ "0,false", "1,false", "99,false", "0,true", "1,true", "99,true" })
   void aCardThatBreaksOnThePageLeavesTheReport(int whole, boolean tagged) throws Exception {
      two();
      String[] pdf = new String[1];
      List<String> log = errors(PDF8Generator.class, () -> pdf[0] = print(
         card -> KpiCardExportFixture.withTitle(
            card, KpiCardExportFixture.broken(card.title(), whole)), tagged));

      assertEquals(List.of("Failed to write the card Bad"), log);
      // reading fails on unbalanced states, texts or marked content
      PdfContent page = new PdfContent(pdf[0]);
      assertEquals(whole == 0 ? 1 : 2, count(page.text(), "New MRR"));
      assertEquals(1, count(page.text(), "after"));
      Rectangle2D clip = page.texts().stream().filter(t -> t.baseline() > 260 && t.baseline() < 440)
         .findFirst().orElseThrow().clip();
      // border 1 and padding 12; the first row is as high as the icon's circle of 26
      assertEquals(new Rectangle(53, 273, 274, 26), clip.getBounds(), "its own clip");

      if(tagged) {
         assertEquals(2, PdfAltTexts.altTexts(pdf[0]).size());
      }
   }

   // also out of a container, whose own objects are converted inside it
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aCancelEndsTheReport(boolean grouped) throws Exception {
      two();

      if(grouped) {
         GroupContainerVSAssembly group = new GroupContainerVSAssembly(chart.vs(), "Group1");
         group.setAssemblies(new String[] { "Bad" });
         group.setPixelOffset(new Point(40, 60));
         group.setPixelSize(new Dimension(300, 180));
         chart.vs().addAssembly(group);
         sheet.print(1, place("Group1", 40, 60, 300, 180));
      }

      CancelledException cancelled = new CancelledException("cancelled");
      assertSame(cancelled, assertThrows(CancelledException.class, () -> print(card -> {
         throw cancelled;
      })));
   }

   @Test
   void aCancelWhileThePageIsDrawnEndsIt() throws Exception {
      two();
      CancelledException cancelled = new CancelledException("cancelled");
      KpiCardPainter painter = mock(KpiCardPainter.class);
      when(painter.isScalable()).thenReturn(true);
      when(painter.getPreferredSize()).thenReturn(new Dimension(300, 180));
      doThrow(cancelled).when(painter).paint(any(), anyInt(), anyInt(), anyInt(), anyInt());
      KpiCardPainter frame = mock(KpiCardPainter.class);
      when(frame.withTitle(any(), any(), any())).thenReturn(painter);

      Throwable failure = assertThrows(Throwable.class, () -> print(card -> new KpiCardDrawing(
         card.box(), card.info(), card.geometry(), frame, card.title(), card.insets(),
         card.alt())));
      assertSame(cancelled, CancelledException.find(failure));
   }

   // a card that fails and a good one below it, then a text
   private void two() throws Exception {
      card("Bad", VizMark.MODERN_LIGHT, card -> {});
      card("Good", VizMark.MODERN_LIGHT, card -> {});
      sheet.plain("Text1", new Rectangle(20, 300, 220, 40), VizMark.MODERN_LIGHT, "after");
      sheet.print(1, place("Bad", 40, 60, 300, 180), place("Good", 40, 260, 300, 180),
                  place("Text1", 40, 460, 220, 40));
   }

   private String print(UnaryOperator<KpiCardDrawing> bad) throws Exception {
      return print(bad, false);
   }

   // prints with a change to the card Bad after it is worked out
   private String print(UnaryOperator<KpiCardDrawing> bad, boolean tagged) throws Exception {
      try(MockedStatic<KpiCardDrawing> drawing =
             mockStatic(KpiCardDrawing.class, CALLS_REAL_METHODS))
      {
         drawing.when(() -> KpiCardDrawing.of(
            any(), any(Dimension.class), any(Color.class), any()))
            .thenAnswer(call -> {
               KpiCardDrawing card = (KpiCardDrawing) call.callRealMethod();
               return "Bad".equals(card.info().getAbsoluteName()) ? bad.apply(card) : card;
            });
         return sheet.pdf(tagged);
      }
   }

   private interface Action {
      void run() throws Exception;
   }

   private static List<String> errors(Class<?> source, Action action) throws Exception {
      ListAppender<ILoggingEvent> log = new ListAppender<>();
      Logger logger = (Logger) LoggerFactory.getLogger(source);
      log.start();
      logger.addAppender(log);

      try {
         action.run();
      }
      finally {
         logger.detachAppender(log);
      }

      return log.list.stream().filter(e -> e.getLevel() == Level.ERROR)
         .map(ILoggingEvent::getFormattedMessage).toList();
   }

   private TextVSAssembly card(String name, VizMark mark, Consumer<KpiCard> settings)
      throws Exception
   {
      return sheet.full(name, new Rectangle(500, 500, 220, 100), mark, settings);
   }

   private static Consumer<KpiCard> striped() {
      return card -> {
         card.setStripes(EnumSet.allOf(Side.class));
         card.setStripeWidth(4);
      };
   }

   private static VSAssemblyLayout place(String name, int x, int y, int width, int height) {
      return new VSAssemblyLayout(name, new Point(x, y), new Dimension(width, height));
   }

   // the elements of the converted sections, in order
   private List<ReportElement> elements() {
      List<ReportElement> elements = new ArrayList<>();
      bands(band -> {
         for(int k = 0; k < band.getElementCount(); k++) {
            elements.add(band.getElement(k));
         }
      });
      return elements;
   }

   private void bands(Consumer<SectionBand> action) {
      TabularSheet report = (TabularSheet) new VsToReportConverter(
         chart.box(), LibManagerProvider.getInstance(), Cluster.getInstance(),
         FileSystemService.getInstance(), DataSpace.getDataSpace()).generateReport();

      for(int row = 0; row < report.getRowCount(); row++) {
         for(int i = 0; i < report.getElementCount(row, 0); i++) {
            if(report.getElement(row, 0, i) instanceof SectionElement section) {
               for(SectionBand band : section.getSection().getSectionContent()) {
                  action.accept(band);
               }
            }
         }
      }
   }

   private static List<PdfContent.Path> fills(PdfContent pdf, Color color) {
      return pdf.fills(color).stream().filter(f -> f.alpha() == 1).toList();
   }

   private static Rectangle2D lightest(PdfContent pdf) {
      return translucent(pdf, 0.12);
   }

   private static Rectangle2D trend(PdfContent pdf) {
      return translucent(pdf, 0.15);
   }

   // the bounds of what has the accent at a strength
   private static Rectangle2D translucent(PdfContent pdf, double alpha) {
      return pdf.fills(ACCENT).stream().filter(f -> Math.abs(f.alpha() - alpha) < 0.01)
         .map(PdfContent.Path::bounds).reduce(Rectangle2D::createUnion).orElseThrow();
   }

   private static void assertBox(int x, int y, int width, int height, PdfContent.Path path) {
      assertEquals(x, path.bounds().getX(), 0.02);
      assertEquals(y, path.bounds().getY(), 0.02);
      assertEquals(width, path.bounds().getWidth(), 0.02);
      assertEquals(height, path.bounds().getHeight(), 0.02);
   }

   private static String drawn(String pdf) {
      PdfContent content = new PdfContent(pdf);
      return content.texts() + "\n" + content.fills();
   }

   private static int count(String text, String part) {
      return text.split(Pattern.quote(part), -1).length - 1;
   }

   private static final Color ACCENT = new Color(0x0490FF);
   private static final Rectangle PAGE = new Rectangle(0, 0, 612, 792);

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      source = chart.chart();
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
   private ChartVSAssembly source;
}
