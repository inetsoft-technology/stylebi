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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.*;
import inetsoft.report.io.excel.SheetMaxRowsException;
import inetsoft.report.io.viewsheet.pdf.PDFCoordinateHelper;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A PDF draws a rich title and its footnote as text and shapes: each part of a hand-built layout
 * lands where the layout puts it, in its colour, clipped as on the screen.
 */
@ExtendWith({ SpringExtension.class, PdfTextExtension.class })
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitlePdfExportTest {
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void everyPartIsDrawnAtItsPlaceInItsColour(boolean dark) {
      Colors c = new Colors(dark);
      Exporter exporter = new Exporter(LANE);
      exporter.title(everyKind(c), null);
      PdfContent pdf = exporter.content();

      assertEquals(List.of(), pdf.imageAlphas(), "no image");
      // the cell box, the symbol after the text and the text on the box
      assertFill(pdf, c.box, 20, 15, 90, 24);
      assertText(pdf, "Revenue", 28, 15 + 17, c.ink);
      assertFill(pdf, c.ink, 88 + 0.5, 19 + 1, 9, 8);
      // the badge's pill, symbol and text
      assertFill(pdf, c.pill, 20, 47, 70, 20);
      assertFill(pdf, c.good, 26 + 1, 52 + 1, 8, 8);
      assertText(pdf, "On track", 40, 47 + 3 + 12, c.good);
      // the key's swatches, labels and rest
      assertFill(pdf, c.series, 100, 51, 10, 10);
      assertText(pdf, "East", 114, 47 + 14, c.ink);
      assertText(pdf, "+2 more", 150, 47 + 14, c.ink);
      // the bar's track and fill
      assertFill(pdf, c.track, 220, 53, 60, 8);
      assertFill(pdf, c.fill, 220, 53, 30, 8);
      assertTrue(pdf.texts().stream().allMatch(t -> t.alpha() == 1), "opaque text");
      assertTrue(pdf.fills().stream().allMatch(f -> f.alpha() == 1), "opaque shapes");
   }

   @Test
   void aFractionalOriginNeitherShiftsNorTrims() {
      Exporter exporter = new Exporter(new Rectangle2D.Double(20.4, 15.6, 300, 60));
      exporter.title(everyKind(new Colors(false)), null);
      PdfContent pdf = exporter.content();

      assertText(pdf, "Revenue", 28.4, 15.6 + 17, new Colors(false).ink);
      Rectangle2D clip = pdf.find("Revenue").clip();
      assertEquals(20.4, clip.getX(), 0.01);
      assertEquals(15.6, clip.getY(), 0.01);
   }

   @Test
   void contentPastACellOrTheLaneIsClipped() {
      ResolvedCell narrow = cell(0, 0, 40, 20, text("Revenue by region", 0));
      narrow.setBackgroundColor(Color.ORANGE);
      narrow.setBox(0, 0, 200, 20);
      // a cell that runs out of the lane at the right and the bottom
      ResolvedCell past = cell(250, 40, 200, 40, text("Target", 0));
      past.setBackgroundColor(Color.PINK);
      past.setBox(0, 0, 200, 40);
      Exporter exporter = new Exporter(LANE);
      exporter.title(new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 80 },
                                           List.of(narrow, past)), null);
      PdfContent pdf = exporter.content();

      Rectangle2D narrowClip = new Rectangle2D.Double(20, 15, 40, 20);
      Rectangle2D pastClip = new Rectangle2D.Double(270, 55, 50, 20);
      assertBounds(narrowClip, pdf.find("Revenue").clip());
      assertBounds(narrowClip, pdf.fills(Color.ORANGE).get(0).clip());
      assertBounds(pastClip, pdf.find("Target").clip());
      assertBounds(pastClip, pdf.fills(Color.PINK).get(0).clip());
   }

   @Test
   void aClippedTitleDoesNotClipWhatFollows() {
      Exporter exporter = new Exporter(LANE);
      exporter.printer().setClip(new Rectangle(0, 0, 400, 200));
      exporter.title(everyKind(new Colors(false)), null);
      exporter.printer().setColor(Color.CYAN);
      exporter.printer().fillRect(5, 150, 100, 20);
      PdfContent pdf = exporter.content();

      assertBounds(new Rectangle(0, 0, 400, 200), pdf.fills(Color.CYAN).get(0).clip());
   }

   @Test
   void translucencyDoesNotLeakIntoTheTitleOrOutOfIt() {
      Exporter exporter = new Exporter(LANE);
      PDFPrinter printer = exporter.printer();
      Color tint = new Color(31, 41, 51, 38);
      // a translucent fill, a clip of its own, then an opaque colour that clip's level holds
      printer.setColor(tint);
      printer.fillRect(20, 15, 300, 60);
      printer.setClip(new Rectangle(20, 100, 20, 20));
      printer.setColor(Color.BLACK);
      printer.fillRect(20, 100, 5, 5);
      ResolvedCell plain = cell(0, 0, 100, 20, text("Revenue", 0));
      ResolvedCell tinted = cell(0, 30, 100, 20, text("Sales", 0));
      tinted.setBackgroundColor(new Color(255, 0, 0, 51));
      tinted.setBox(0, 0, 100, 20);
      exporter.title(new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 50 },
                                           List.of(tinted, plain)), null);
      printer.setColor(tint);
      printer.fillRect(5, 150, 100, 20);
      PdfContent pdf = exporter.content();

      assertEquals(1f, pdf.find("Revenue").alpha());
      assertEquals(1f, pdf.find("Sales").alpha(), "text on a translucent cell");
      assertEquals(51 / 255f, pdf.fills(Color.RED).get(0).alpha(), 0.01, "the cell's own fill");
      List<PdfContent.Path> tints = pdf.fills(new Color(31, 41, 51));
      assertEquals(2, tints.size(), "the fills before and after: " + pdf.fills());
      tints.forEach(f -> assertEquals(38 / 255f, f.alpha(), 0.01));
   }

   @Test
   void aFadedCompositeDoesNotFadeTheTitle() {
      Exporter exporter = new Exporter(LANE);
      exporter.printer().setColor(Color.BLACK);
      exporter.printer().setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.3f));
      exporter.title(everyKind(new Colors(false)), null);

      assertEquals(1f, exporter.content().find("Revenue").alpha());
   }

   @Test
   void aTaggedTitleIsOneFigureAndSoIsItsFootnote() {
      Exporter exporter = new Exporter(LANE, true);
      exporter.title(everyKind(new Colors(false)), "Revenue is on track");
      exporter.footnote(footnote(), "Net: Revenue");
      String pdf = exporter.document();

      new PdfContent(pdf);
      assertEquals(List.of("Revenue is on track", "Net: Revenue"), PdfAltTexts.altTexts(pdf));
      assertEquals(2, count(pdf, "/Figure <</MCID"));
      assertEquals(0, count(pdf, "/P <</MCID"), "the text in a figure is not tagged again");
   }

   @Test
   void aTaggedTitleWithoutASentenceIsAnArtifact() {
      Exporter exporter = new Exporter(LANE, true);
      exporter.title(everyKind(new Colors(false)), null);
      String pdf = exporter.document();

      assertEquals(0, count(pdf, "/Figure <</MCID"));
      assertEquals(1, count(pdf, "/Artifact"));
   }

   @Test
   void theFootnoteIsTextOnItsLines() {
      Exporter exporter = new Exporter(LANE);
      exporter.footnote(footnote(), "Net: Revenue");
      PdfContent pdf = exporter.content();

      assertEquals(List.of(), pdf.imageAlphas(), "no image");
      assertText(pdf, "Net:", 20, 15 + 11, Color.BLUE);
      assertText(pdf, "Revenue", 60.5, 15 + 11, Color.GRAY);
      assertText(pdf, "this month", 20, 15 + 16 + 11, Color.GRAY);
      assertBounds(new Rectangle2D.Double(20, 15, 300, 60), pdf.find("Net:").clip());
   }

   @Test
   void hostileTextStaysText() {
      String text = "a) Tj ET (</svg> \\ & <b>";
      Exporter exporter = new Exporter(LANE);
      exporter.title(title(text(text, 0)), null);

      assertEquals(text, exporter.content().text());
   }

   @Test
   void aTitleThatFailsMidwayLeavesThePageWhole() {
      ListAppender<ILoggingEvent> log = new ListAppender<>();
      Logger logger = (Logger) LoggerFactory.getLogger(AbstractVSExporter.class);
      log.start();
      logger.addAppender(log);
      Exporter exporter = new Exporter(LANE, true);

      try {
         // the first cell is drawn, the badge without its parts then throws
         exporter.writeTitle(broken());
         exporter.printer().setColor(Color.CYAN);
         exporter.printer().fillRect(5, 150, 100, 20);
      }
      finally {
         logger.detachAppender(log);
      }

      assertEquals(1, log.list.stream().filter(e -> e.getLevel() == Level.ERROR).count(),
                   "one entry: " + log.list);
      // reading fails on unbalanced states, text objects or marked content
      PdfContent pdf = exporter.content();
      assertEquals("Revenue", pdf.text(), "precondition: the first cell is drawn");
      assertNotEquals(LANE, pdf.fills(Color.CYAN).get(0).clip(), "the title's clip is gone");
      assertTrue(pdf.fills(Color.CYAN).get(0).clip().contains(5, 150, 100, 20));
   }

   @Test
   void aFootnoteThatFailsIsLoggedAndPassedOver() {
      Exporter exporter = new Exporter(LANE) {
         @Override
         protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                                     ResolvedFootnote footnote, String alt)
         {
            throw new IllegalStateException("footnote");
         }
      };
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");

      assertDoesNotThrow(() -> ((AbstractVSExporter) exporter).writeFootnote(
         chart, (ChartVSAssemblyInfo) chart.getVSAssemblyInfo(), footnote(), new Point(0, 0),
         new Dimension(300, 200)));
   }

   @Test
   void cancellingOrARowLimitStillStopsTheExport() {
      for(RuntimeException stop : new RuntimeException[] { new CancellationException(),
                                                           new SheetMaxRowsException(5) })
      {
         Exporter exporter = new Exporter(LANE) {
            @Override
            protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                         ResolvedRichTitle rich, Insets insets, String alt)
            {
               throw stop;
            }
         };

         assertSame(stop, assertThrows(RuntimeException.class,
                                       () -> exporter.writeTitle(title(text("Revenue", 0)))));
      }
   }

   // two rows holding every run kind, a cell box on the first
   private static ResolvedRichTitle everyKind(Colors c) {
      ResolvedRun name = new ResolvedRun("Revenue", FONT, c.ink, 8, 4, 60, 18, 13);
      ResolvedRun up = ResolvedRun.symbol(SymbolShape.UP, FONT, c.ink, 68, 4, 10);
      ResolvedCell top = cell(0, 0, 200, 30, name, up);
      top.setBackgroundColor(c.box);
      top.setRadius(6);
      top.setBox(0, 0, 90, 24);

      ResolvedBadge badge = new ResolvedBadge(
         c.pill, 10, 20, 3, 14, ResolvedRun.symbol(SymbolShape.DOT, FONT, c.good, 6, 5, 10));
      ResolvedRun pill = ResolvedRun.badge("On track", FONT, c.good, 0, 0, 70, 20, 12, badge);
      ResolvedRun key = ResolvedRun.key(
         FONT, c.ink, 80, 0, 110, 20, 14,
         List.of(new ResolvedKeyEntry("East", 14, 0, 4, 10, 10, new Swatch(c.series))),
         "+2 more", 50);
      ResolvedRun bar = ResolvedRun.progress(FONT, c.fill, 200, 6, 60, 8, c.track, 30);
      return new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 30, 24 },
                                   List.of(top, cell(0, 32, 300, 24, pill, key, bar)));
   }

   private static ResolvedRichTitle broken() {
      return new ResolvedRichTitle(
         300, new int[] { 300 }, new int[] { 20, 20 },
         List.of(cell(0, 0, 200, 20, text("Revenue", 0)),
                 cell(0, 24, 200, 20, text("", 0), ResolvedRun.badge(
                    "On track", FONT, Color.RED, 0, 0, 70, 20, 12, null))));
   }

   private static ResolvedRichTitle title(ResolvedRun... runs) {
      return new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 20 },
                                   List.of(cell(0, 0, 300, 20, runs)));
   }

   private static ResolvedCell cell(int x, int y, int width, int height, ResolvedRun... runs) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, x, y, width, height);
      cell.getLines().add(new ResolvedLine(0, 0, width, height, 14, List.of(runs)));
      return cell;
   }

   private static ResolvedRun text(String text, int x) {
      return new ResolvedRun(text, FONT, Color.BLACK, x, 0, 60, 18, 14);
   }

   private static ResolvedFootnote footnote() {
      return new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("Net:", FONT, Color.BLUE, 0),
                    new ResolvedFootnote.Run("Revenue", FONT, Color.GRAY, 40.5f))),
                 new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("this month", FONT, Color.GRAY, 0)))),
         16, 11, 300, "Net: Revenue this month");
   }

   private static void assertText(PdfContent pdf, String text, double x, double baseline,
                                  Color color)
   {
      PdfContent.Text drawn = pdf.find(text);
      assertEquals(x, drawn.x(), 0.01, text);
      assertEquals(baseline, drawn.baseline(), 0.01, text);
      assertEquals(FONT.getSize(), drawn.size(), 0.01, text);
      assertEquals(color, drawn.color(), text);
   }

   private static void assertFill(PdfContent pdf, Color color, double x, double y, double width,
                                  double height)
   {
      Rectangle2D expected = new Rectangle2D.Double(x, y, width, height);
      assertTrue(pdf.fills(color).stream().anyMatch(f -> near(expected, f.bounds())),
                 "a fill in " + color + " at " + expected + ": " + pdf.fills(color));
   }

   private static void assertBounds(Rectangle2D expected, Rectangle2D actual) {
      assertNotNull(actual, "bounds");
      assertTrue(near(expected, actual), expected + " but was " + actual);
   }

   private static boolean near(Rectangle2D a, Rectangle2D b) {
      return Math.abs(a.getX() - b.getX()) < 0.1 && Math.abs(a.getY() - b.getY()) < 0.1 &&
         Math.abs(a.getMaxX() - b.getMaxX()) < 0.1 && Math.abs(a.getMaxY() - b.getMaxY()) < 0.1;
   }

   private static int count(String text, String part) {
      return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
   }

   private static final class Colors {
      Colors(boolean dark) {
         ink = dark ? new Color(0xE5E7EB) : new Color(0x1F2933);
         box = dark ? new Color(0x243B53) : new Color(0xE0F2FE);
         pill = Tone.GOOD.fill(dark);
         good = Tone.GOOD.ink(dark);
         track = Tone.MUTED.fill(dark);
         fill = ProgressRun.defaultFill(dark);
         series = dark ? new Color(0xF59E0B) : new Color(0xB45309);
      }

      private final Color ink;
      private final Color box;
      private final Color pill;
      private final Color good;
      private final Color track;
      private final Color fill;
      private final Color series;
   }

   // painted upside down from its bottom, as a legend's symbol is
   private record Swatch(Color color) implements KeySwatch {
      @Override
      public int width(int height) {
         return height;
      }

      @Override
      public void paint(Graphics2D g, int x, int y, int height) {
         g.translate(x, y + height);
         g.scale(1, -1);
         g.setColor(color);
         g.fill(new Rectangle2D.Double(0, 0, height, height));
      }

      @Override
      public String svg(int height) {
         return null;
      }
   }

   /**
    * Draws titles over a box of the given bounds on one uncompressed 400 by 200 page.
    */
   private static class Exporter extends PDFVSExporter {
      Exporter(Rectangle2D bounds) {
         this(bounds, false);
      }

      Exporter(Rectangle2D bounds, boolean tagged) {
         this(bounds, tagged, new ByteArrayOutputStream());
      }

      private Exporter(Rectangle2D bounds, boolean tagged, ByteArrayOutputStream out) {
         super(mock(LibManagerProvider.class), mock(Cluster.class), mock(FileSystemService.class),
               mock(DataSpace.class), out);
         this.bounds = bounds;
         this.out = out;
         printer().setCompressText(false);
         printer().setAccessible(tagged);
         ((PDFCoordinateHelper) super.getHelper()).createPage(new Dimension(400, 200));
      }

      private void title(ResolvedRichTitle rich, String alt) {
         ((AbstractVSExporter) this).drawRichTitle(null, new TextVSAssembly(), rich, NONE, alt);
      }

      private void writeTitle(ResolvedRichTitle rich) {
         rich.setLaneHeight(60);
         ((AbstractVSExporter) this).writeRichTitle(new TextVSAssembly(),
                                                    new ChartVSAssemblyInfo(), rich);
      }

      private void footnote(ResolvedFootnote footnote, String alt) {
         ((AbstractVSExporter) this).drawFootnote(null, new TextVSAssembly(), footnote, alt);
      }

      private PdfContent content() {
         return new PdfContent(document());
      }

      private String document() {
         printer().dispose();
         printer().close();
         return out.toString(StandardCharsets.ISO_8859_1);
      }

      private PDFPrinter printer() {
         return ((PDFCoordinateHelper) super.getHelper()).getPrinter();
      }

      @Override
      protected CoordinateHelper getHelper() {
         return new CoordinateHelper() {
            @Override
            public Rectangle2D getBounds(VSAssemblyInfo info) {
               return bounds;
            }

            @Override
            public int getTitleHeightOffset(VSAssemblyInfo info) {
               return 0;
            }

            @Override
            public void drawImage(Image image, Rectangle2D bounds) {
               throw new AssertionError("an image");
            }
         };
      }

      private final Rectangle2D bounds;
      private final ByteArrayOutputStream out;
   }

   private static final Rectangle2D LANE = new Rectangle2D.Double(20, 15, 300, 60);
   private static final Insets NONE = new Insets(0, 0, 0, 0);
   private static final Font FONT = new Font("Dialog", Font.PLAIN, 14);
}
