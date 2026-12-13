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

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphPaintContext;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.internal.DimensionD;
import inetsoft.report.gui.viewsheet.VSChart;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.PDFPrinter;
import inetsoft.report.PdfAltTexts;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.io.viewsheet.pdf.PDFCoordinateHelper;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedCell;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedLine;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRun;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RunColor;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesColors;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesKey;
import inetsoft.uql.viewsheet.internal.richtitle.SymbolRun;
import inetsoft.uql.viewsheet.internal.richtitle.SymbolShape;
import inetsoft.uql.viewsheet.internal.richtitle.TextMeasurer;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleCell;
import inetsoft.uql.viewsheet.internal.richtitle.TitleColumn;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRow;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;
import inetsoft.util.DataSpace;
import inetsoft.util.FileSystemService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * Feature #83691: every export draws a modern-marked chart's rich title. The title text box
 * keeps drawing the lane chrome with empty text, and the rich title is drawn over the lane's
 * content box as an image. Runs the real {@code export(...)} with a PDF exporter that only
 * captures the title writes; the chart body is not painted (that needs batik, which core lacks).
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
class RichTitleExportTest {
   @Test
   void aMarkedRichTitleDrawsItsChromeWithEmptyTextThenItsImage() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      setTitleBorder(info);
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertEquals(2, exporter.events.size(), "the title text then its image: " + exporter.events);
      TitleText text = assertInstanceOf(TitleText.class, exporter.events.get(0));
      // an empty text value reads back as null
      assertTrue(text.text() == null || text.text().isEmpty(),
                 "the lane chrome is drawn with empty text: " + text.text());

      TitleImage image = assertInstanceOf(TitleImage.class, exporter.events.get(1));
      Insets in = bordered(orZero(image.info().getTitlePadding()));
      assertEquals(in, image.insets(), "the title border and padding inset the image");
      Rectangle2D box = exporter.titleBox;
      assertNotNull(box, "precondition: the title text box is written");
      assertEquals(1, exporter.getHelper().getScale(), "precondition: PDF draws in pixels");
      Rectangle2D content = new Rectangle2D.Double(
         box.getX() + in.left, box.getY() + in.top,
         box.getWidth() - in.left - in.right, box.getHeight() - in.top - in.bottom);

      assertEquals(content, exporter.drawn(image.image()),
                   "the image covers the title box inset by the title border and padding");
      assertEquals(2 * content.getWidth(), image.image().getWidth(), "the image is drawn at 2x");
      assertEquals(2 * content.getHeight(), image.image().getHeight(),
                   "the image is drawn at 2x");
      assertNotNull(image.info().getSpokenTitle(), "precondition: the title says something");
      assertEquals(image.info().getSpokenTitle(), image.alt(), "the image carries the sentence");
      assertFalse(image.footnote(), "the title image is not a footnote");
   }

   @Test
   void anExportDrawsTheBandItOffsetsThePlotBy() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(200, 300));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      cell.getRuns().add(new TextRun(
         "r1", "Revenue by region and quarter for the current fiscal year"));
      title.getCells().add(cell);
      info.setRichTitle(title);
      assertTrue(info.getTitleHeight() > info.getTitleHeight(2000),
                 "precondition: the title wraps at the pixel width");
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      assertEquals(info.getTitleHeight(), exporter.rich.getLaneHeight());
   }

   @Test
   void anUnmarkedRichTitleExportsItsOneLineText() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      // the export evaluates the runs on its own copy
      assertNotNull(exporter.chart, "precondition: the chart is written");
      String title = exporter.chart.getTitle();
      assertTrue(title.contains("Revenue") && title.contains(" \u00b7 "),
                 "precondition: the one-line text of the rich title: " + title);
      assertEquals(List.of(new TitleText(title)), exporter.events);
   }

   @Test
   void aChartWithoutARichTitleExportsAsBefore() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertEquals(List.of(new TitleText("Chart")), exporter.events);
   }

   @Test
   void aHiddenRichTitleDrawsNothing() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      info.setTitleVisibleValue(false);
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertEquals(List.of(), exporter.events);
   }

   @Test
   void theBaseImageWriteGoesThroughTheHelper() {
      CoordinateHelper helper = mock(CoordinateHelper.class);
      TextVSAssembly titleObj = new TextVSAssembly();
      when(helper.getBounds(titleObj.getVSAssemblyInfo()))
         .thenReturn(new Rectangle2D.Double(100, 200, 300, 40));
      // output units per pixel, as in PowerPoint
      when(helper.getScale()).thenReturn(2.0);
      BufferedImage img = new BufferedImage(60, 80, BufferedImage.TYPE_INT_ARGB);

      new HelperPdfExporter(helper).writeTitleImage(
         getChartInfo(), titleObj, img, new Insets(4, 8, 6, 10), null, false);

      // the title box inset by the padding in output units
      verify(helper).drawImage(img, new Rectangle2D.Double(116, 208, 264, 20));
   }

   @Test
   void anEmbeddedChartsImageSitsOnItsTitleBox() throws Exception {
      Viewsheet root = new Viewsheet();
      Viewsheet embedded = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(embedded, CHART);
      embedded.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      // content off the embedded origin, whose upper-left corner the viewer trims
      info.setPixelOffset(new Point(60, 40));
      info.setPixelSize(new Dimension(400, 300));
      info.setPadding(new Insets(6, 10, 0, 10));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      setTitleBorder(info);
      embedded.getVSAssemblyInfo().setName("Embedded1");
      root.addAssembly(embedded);
      embedded.getVSAssemblyInfo().setPixelOffset(new Point(300, 200));
      embedded.layout();

      // the title text box as the chart branch builds it, from the top viewsheet's position
      Point pos = root.getPixelPosition(info);
      Insets pad = orZero(info.getPadding());
      Insets in = bordered(orZero(info.getTitlePadding()));
      ResolvedRichTitle rich = info.resolveRichTitle();
      TextVSAssembly titleObj = new TextVSAssembly();
      TextVSAssemblyInfo titleInfo = (TextVSAssemblyInfo) titleObj.getInfo();
      titleInfo.setPixelOffset(new Point(pos.x + pad.left, pos.y + pad.top));
      titleInfo.setPixelSize(new Dimension(400 - pad.left - pad.right, info.getTitleHeight()));
      titleInfo.setFormatInfo(info.getFormatInfo());
      titleObj.setViewsheet(embedded);
      CapturingPdfExporter exporter = new CapturingPdfExporter();
      doNothing().when(exporter.getHelper()).drawImage(any(), any());
      // sets the helper's viewsheet, as the chart branch does
      ((AbstractVSExporter) exporter).prepareAssembly(titleObj);

      exporter.writeRichTitle(titleObj, info, rich);

      Rectangle2D box = exporter.getHelper().getBounds(titleInfo);
      assertEquals(new Point2D.Double(300 + pad.left, 200 + pad.top),
                   new Point2D.Double(box.getX(), box.getY()),
                   "precondition: the title box sits at the embedded viewsheet's corner");
      TitleImage image = assertInstanceOf(TitleImage.class, exporter.events.get(0));
      assertEquals(400 - pad.left - pad.right - in.left - in.right, rich.getWidth(),
                   "precondition: the lane is the title box less the border and padding");
      assertEquals(new Rectangle2D.Double(
                      300 + pad.left + in.left, 200 + pad.top + in.top,
                      rich.getWidth(), rich.getLaneHeight() - in.top - in.bottom),
                   exporter.drawn(image.image()),
                   "the image sits on the title box, inset by the title border and padding");
   }

   @Test
   void aSpreadsheetOptOutReachesInheritedRuns() throws Exception {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_DARK);
      info.initDefaultFormat();
      info.setPixelSize(new Dimension(600, 300));
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      String legacy = VSObjectChromeDefaults.legacyCellForegroundValue();
      assertNotEquals(legacy, hex(firstRunColor(info.resolveRichTitle(), 1, 0)),
                      "precondition: a dark chart's inherited run is not the legacy ink");

      AbstractVSExporter.applyDarkOptOutInPlace(
         info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH));
      ResolvedRichTitle rich = info.resolveRichTitle();

      assertEquals(legacy, hex(firstRunColor(rich, 1, 0)), "an inherited run takes the opt-out");
      assertEquals("0x4b5563", hex(firstRunColor(rich, 0, 0)), "a run's own colour stays");
   }

   @Test
   void aPdfKeepsADarkChartsTones() throws Exception {
      darkToneChart();
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      assertEquals(GOOD_DARK, firstRunColor(exporter.rich, 0, 0));
   }

   @Test
   void aSpreadsheetKeepsDarkTonesOnTheDefaultCard() throws Exception {
      ChartVSAssemblyInfo info = darkToneChart();
      assertTrue(info.getFormat().isDefaultCardTint(), "precondition: the default card tint");
      CapturingPdfExporter exporter = new SpreadsheetExporter();

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      assertNotEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                      hex(titleForeground(exporter.richChart)),
                      "precondition: the title on the opaque card keeps its modern ink");
      assertEquals(GOOD_DARK, firstRunColor(exporter.rich, 0, 0));
   }

   @Test
   void aSpreadsheetThatResetsTheTitleInkUsesLightTones() throws Exception {
      ChartVSAssemblyInfo info = darkToneChart();
      // a user background, so the card is not the default tint
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#00ff00");
      assertFalse(info.getFormat().isDefaultCardTint(), "precondition: not the default tint");
      CapturingPdfExporter exporter = new SpreadsheetExporter();

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                   hex(titleForeground(exporter.richChart)),
                   "precondition: the spreadsheet puts the title ink back to near-black");
      assertEquals(GOOD_LIGHT, firstRunColor(exporter.rich, 0, 0));
   }

   @Test
   void aPdfDrawsTheTitleImageOpaqueAfterATranslucentTitleFill() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      // a card colour at the tint's alpha: the title chrome fills translucent
      VSFormat title = titleFormat(info).getUserDefinedFormat();
      title.setBackgroundValue("#1f2933");
      title.setAlphaValue(VSObjectChromeDefaults.CARD_TINT_ALPHA);
      PaintingPdfExporter exporter = new PaintingPdfExporter();

      export(exporter);
      String pdf = exporter.page();

      float lowest = lowestAlphaBeforeFirstImage(pdf);
      assertTrue(lowest < 0.2f, "precondition: a translucent fill comes before the image: " + lowest);
      assertEquals(List.of(1f), imageAlphas(pdf), "the title image is drawn opaque");
   }

   @Test
   void aPdfTitleImageIsOpaqueWhenAnOpaqueColourWasSetInsideAnEarlierClip() throws Exception {
      PaintingPdfExporter exporter = new PaintingPdfExporter();
      PDFCoordinateHelper helper = exporter.pdfHelper();
      PDFPrinter printer = helper.getPrinter();
      TextVSAssembly titleObj = new TextVSAssembly();
      TextVSAssemblyInfo titleInfo = (TextVSAssemblyInfo) titleObj.getInfo();
      titleInfo.setPixelOffset(new Point(20, 20));
      titleInfo.setPixelSize(new Dimension(300, 40));
      titleObj.setViewsheet(new Viewsheet());
      // sets the helper's viewsheet, as the chart branch does
      ((AbstractVSExporter) exporter).prepareAssembly(titleObj);
      helper.createPage(new Dimension(400, 200));
      // a translucent fill, an earlier image, then an opaque colour that its clip level holds
      printer.setColor(new Color(31, 41, 51, 38));
      printer.fillRect(20, 20, 300, 40);
      helper.drawImage(solidImage(), new Rectangle2D.Double(20, 100, 20, 20));
      printer.setColor(Color.BLACK);

      exporter.writeTitleImage(getChartInfo(), titleObj, solidImage(), new Insets(0, 0, 0, 0),
                               null, false);
      List<Float> alphas = imageAlphas(exporter.page());

      assertEquals(2, alphas.size(), "precondition: the earlier image and the title image");
      assertEquals(1f, alphas.get(1), "the title image is drawn opaque");
   }

   @Test
   void anExportDrawsTheColoursOfThePlotItBuilt() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      TextRun bound = new TextRun("r2", "East");
      bound.setForeground(RunColor.series(key));
      info.setRichTitle(oneCell(new TextRun("r1", "Sales "), bound));
      // a table from an earlier plot that names the series in another colour
      CapturingPdfExporter exporter = new StaleTableExporter(k -> key.equals(k) ? STALE : null);

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      assertNotNull(exporter.pair, "precondition: the export builds its plot");
      Color built = ChartSeriesTable.of(exporter.pair.getEGraph(),
                                        exporter.richChart.getVSChartInfo()).colorOf(key);
      assertNotNull(built, "precondition: the plot gives the series a colour");
      assertNotEquals(STALE, built, "precondition: the plot's colour is not the stale one");
      assertEquals(built, textRun(exporter.rich, "East").getAwtColor());
   }

   @Test
   void noInfoSymbolInAnyExport() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(oneCell(new TextRun("r1", "Revenue"), infoSymbol("r2", "About revenue"),
                                new TextRun("r3", " by region")));
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertNotNull(exporter.rich, "precondition: the rich title is written");
      ResolvedRichTitle screen = exporter.richChart.resolveRichTitle(false, false);
      assertTrue(runs(screen).anyMatch(r -> r.getTooltip() != null),
                 "precondition: the screen draws the info symbol");
      assertTrue(runs(exporter.rich).noneMatch(r -> r.getTooltip() != null),
                 "the export leaves the info symbol out");
      assertTrue(textX(exporter.rich, "by region") < textX(screen, "by region"),
                 "the text after it closes up");
   }

   @Test
   void theExportLaneHeightComesFromTheClosedUpLayout() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(wrapBesideInfo());
      int width = info.getPixelSize().width;
      int chrome = width - info.getRichTitleLaneWidth(width);
      // the text fits the lane alone, not beside the info symbol
      int lane = (int) Math.ceil(TextMeasurer.common().width(LONG_TEXT, RUN_FONT)) + 2;
      info.setPixelSize(new Dimension(lane + chrome, info.getPixelSize().height));
      assertTrue(info.getExportTitleHeight() < info.getTitleHeight(),
                 "precondition: only the screen layout wraps");
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertNotNull(exporter.titleBox, "precondition: the title text box is written");
      assertEquals(info.getExportTitleHeight(), exporter.titleBox.getHeight(), 0);
      assertEquals(info.getExportTitleHeight(), exporter.rich.getLaneHeight());
   }

   @Test
   void aTaggedPdfWritesTheSentenceAsAltText() throws Exception {
      String accessible = SreeEnv.getProperty("accessibility.enabled");
      SreeEnv.setProperty("accessibility.enabled", "true");

      try {
         ChartVSAssemblyInfo info = titledChart();
         info.setVizMark(VizMark.MODERN_LIGHT);
         info.setRichTitle(oneCell(new TextRun("r1", SENTENCE)));
         PaintingPdfExporter exporter = new PaintingPdfExporter();
         assertTrue(exporter.printer().isAccessible(), "precondition: a tagged PDF");

         export(exporter);
         String pdf = exporter.document();

         assertEquals(SENTENCE, info.getSpokenTitle(), "precondition: the sentence");
         assertTrue(pdf.contains("/Figure"), "the title image is a figure");
         assertTrue(PdfAltTexts.altTexts(pdf).contains(SENTENCE),
                    "the figure's alt text is the sentence: " + PdfAltTexts.altTexts(pdf));
      }
      finally {
         SreeEnv.setProperty("accessibility.enabled", accessible);
      }
   }

   @Test
   void anUntaggedPdfHasNoFigure() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(oneCell(new TextRun("r1", SENTENCE)));
      PaintingPdfExporter exporter = new PaintingPdfExporter();
      assertFalse(exporter.printer().isAccessible(), "precondition: an untagged PDF");

      export(exporter);
      String pdf = exporter.document();

      assertFalse(imageAlphas(pdf).isEmpty(), "precondition: the title image is drawn");
      assertFalse(pdf.contains("/Figure"));
      assertEquals(List.of(), PdfAltTexts.altTexts(pdf));
   }

   @Test
   void thePdfDrawsTheBandAtTheChartBottom() throws Exception {
      footnoteChart(true);
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      List<TitleImage> notes = footnoteImages(exporter);
      assertEquals(1, notes.size(), "one footnote image: " + exporter.events);
      TitleImage note = notes.get(0);
      assertSame(note, exporter.events.get(exporter.events.size() - 1),
                 "the band is written last");
      ChartVSAssemblyInfo copy = note.info();
      Dimension size = copy.getPixelSize();
      Insets pad = orZero(copy.getPadding());
      Insets in = copy.getFootnoteInsets();
      int band = copy.getFootnoteBand(size.width, size.height);
      assertTrue(band > 0, "precondition: a band");
      assertNotNull(exporter.titleBox, "precondition: the title text box is written");
      // the chart's corner, from the title text box at the padding
      double x = exporter.titleBox.getX() - pad.left;
      double y = exporter.titleBox.getY() - pad.top;

      Rectangle2D drawn = exporter.drawn(note.image());

      assertEquals(y + size.height - in.bottom, drawn.getMaxY(), 0.001,
                   "the band ends at the content bottom");
      assertEquals(band - 4, drawn.getHeight(), 0.001);
      assertEquals(x + in.left, drawn.getX(), 0.001);
      assertEquals(size.width - in.left - in.right, drawn.getWidth(), 0.001);
      assertEquals(new Insets(0, 0, 0, 0), note.insets());
      assertEquals("Revenue: " + TIP, note.alt(), "the notes as text");
   }

   @Test
   void theExportPlotShrinksByTheBand() throws Exception {
      ChartVSAssemblyInfo info = footnoteChart(true);
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      Dimension screen = VSUtil.getContentSize(chart, null, false);
      int width = info.getPixelSize().width;
      int band = info.getFootnoteBand(width, info.getPixelSize().height);
      int closedUp = info.getTitleHeight(width, false) - info.getTitleHeight(width, true);
      assertTrue(band > 0, "precondition: a band");
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertNotNull(exporter.pair, "precondition: the export builds its plot");
      assertEquals(screen.height + closedUp - band, exporter.pair.getContentSize().height);
   }

   @Test
   void offWritesNoFootnote() throws Exception {
      ChartVSAssemblyInfo info = footnoteChart(false);
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      Dimension screen = VSUtil.getContentSize(chart, null, false);
      int width = info.getPixelSize().width;
      int closedUp = info.getTitleHeight(width, false) - info.getTitleHeight(width, true);
      CapturingPdfExporter exporter = new CapturingPdfExporter();

      export(exporter);

      assertEquals(List.of(), footnoteImages(exporter));
      assertEquals(2, exporter.events.size(), "the title text then its image: " + exporter.events);
      assertNotNull(exporter.pair, "precondition: the export builds its plot");
      assertEquals(screen.height + closedUp, exporter.pair.getContentSize().height,
                   "the plot keeps its size");
   }

   @Test
   void anOverflowingPlotStopsAtTheFootnote() throws Exception {
      footnoteChart(true);
      FloodingExporter exporter = new FloodingExporter();

      export(exporter);

      assertNotNull(exporter.image, "precondition: the chart is painted");
      ChartVSAssemblyInfo copy = ((CapturingPdfExporter) exporter).chart;
      Dimension size = copy.getPixelSize();
      ResolvedFootnote fn = copy.getFootnote(size.width, size.height, false);
      assertNotNull(fn, "precondition: a footnote");
      int top = size.height - copy.getFootnoteInsets().bottom - fn.getHeight();
      int x = size.width / 2;

      assertEquals(FLOOD, exporter.image.getRGB(x, top - 1), "the plot reaches the footnote");
      assertNotEquals(FLOOD, exporter.image.getRGB(x, top), "and stops there");
      assertNotEquals(FLOOD, exporter.image.getRGB(x, size.height - 1));
   }

   @Test
   void anOverflowingPlotWithoutAFootnotePaintsAsBefore() throws Exception {
      footnoteChart(false);
      FloodingExporter exporter = new FloodingExporter();

      export(exporter);

      assertNotNull(exporter.image, "precondition: the chart is painted");
      Dimension size = ((CapturingPdfExporter) exporter).chart.getPixelSize();
      assertEquals(FLOOD, exporter.image.getRGB(size.width / 2, size.height - 1),
                   "nothing is cut");
   }

   @Test
   void slicesCoverTheBoxAndCutTheGraphAtTheFootnote() throws Exception {
      ChartVSAssemblyInfo info = footnoteChart(true);
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      info.setPixelOffset(new Point(0, 0));
      // three rows of slices
      info.setPixelSize(new Dimension(300, 2300));
      AbstractVSExporter exporter = mock(AbstractVSExporter.class, CALLS_REAL_METHODS);
      exporter.chartFootnote = footnoteOf(60);
      VGraphPair pair = mock(VGraphPair.class);
      List<Rectangle> pieces = new ArrayList<>();
      List<Double> cuts = new ArrayList<>();
      when(pair.getImage(anyBoolean(), any(Point.class), any(Dimension.class), any(),
                         anyDouble()))
         .thenAnswer(inv -> {
            pieces.add(new Rectangle(inv.<Point>getArgument(1), inv.<Dimension>getArgument(2)));
            cuts.add(inv.<Double>getArgument(4));
            return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
         });

      exporter.writeSliceChart(chart, null, pair, false, true);

      assertEquals(3, pieces.size(), "one piece a row: " + pieces);
      assertEquals(2300, pieces.stream().mapToInt(r -> r.y + r.height).max().orElse(0),
                   "the pieces reach the box bottom");
      double top = 2300 - info.getFootnoteInsets().bottom - 60;
      assertEquals(List.of(top, top, top), cuts, "each piece cuts its graph at the footnote");
   }

   @Test
   void aPieceCutAtTheFootnoteStillPaintsTheBoxBottom() throws Exception {
      ChartVSAssemblyInfo info = footnoteChart(true);
      info.setPixelSize(new Dimension(300, 300));
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#123456");
      info.getFormat().getUserDefinedFormat().setAlphaValue(100);
      VSChart chart = new VSChart(info.getViewsheet());
      chart.setAssemblyInfo(info);
      VGraphPair pair = new VGraphPair();
      Field real = VGraphPair.class.getDeclaredField("vgraph");
      real.setAccessible(true);
      real.set(pair, floodingPlot());

      // the box's bottom 100 pixels, the graph cut 50 above the bottom
      BufferedImage piece = pair.getImage(true, new Point(0, 200), new Dimension(300, 100),
                                          chart, 250);

      assertEquals(FLOOD, piece.getRGB(150, 49), "the graph reaches the cut");
      assertEquals(0x123456, piece.getRGB(150, 50) & 0xFFFFFF, "the background under it");
      assertEquals(0x123456, piece.getRGB(150, 90) & 0xFFFFFF);
      assertNotEquals(FLOOD, piece.getRGB(150, 99), "the box bottom is not the graph");
      assertNotEquals(0, piece.getRGB(150, 99) >>> 24, "the box bottom is painted");
   }

   @Test
   void aPieceOffsetsTheGraphByTheExportTitleHeight() throws Exception {
      ChartVSAssemblyInfo info = titledChart();
      info.setTitleVisible(true);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(wrapBesideInfo());
      int width = info.getPixelSize().width;
      int chrome = width - info.getRichTitleLaneWidth(width);
      // the text fits the lane alone, not beside the info symbol
      int lane = (int) Math.ceil(TextMeasurer.common().width(LONG_TEXT, RUN_FONT)) + 2;
      info.setPixelSize(new Dimension(lane + chrome, 300));
      assertTrue(info.getExportTitleHeight() < info.getTitleHeight(),
                 "precondition: only the screen layout wraps");
      VSChart chart = new VSChart(info.getViewsheet());
      chart.setAssemblyInfo(info);
      VGraph graph = floodingPlot();
      double[] graphY = { Double.NaN };
      doAnswer(inv -> {
         graphY[0] = inv.<Graphics2D>getArgument(0).getTransform().getTranslateY();
         return null;
      }).when(graph).paintGraph(any(Graphics2D.class), any(GraphPaintContext.class));
      VGraphPair pair = new VGraphPair();
      Field real = VGraphPair.class.getDeclaredField("vgraph");
      real.setAccessible(true);
      real.set(pair, graph);

      pair.getImage(true, new Point(0, 0), new Dimension(lane + chrome, 300), chart);

      assertEquals(info.getLayoutPadding().top + info.getExportTitleHeight(), graphY[0], 0.001,
                   "the graph sits under the title the export draws");
   }

   @Test
   void anExpandedBoxKeepsTheFootnotesBand() throws Exception {
      int without = expandedPlotHeight(false);
      int with = expandedPlotHeight(true);

      assertTrue(with >= without, "the plot keeps the expanded graph's height: " + with +
                 " < " + without);
   }

   // grows the chart's rows for an expanded graph 600 high, and gives the plot height the
   // export lays its real-size graph out at
   private int expandedPlotHeight(boolean footnote) throws Exception {
      ChartVSAssemblyInfo info = footnoteChart(footnote);
      info.setPixelSize(new Dimension(400, 300));
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      VGraph real = mock(VGraph.class);
      when(real.getCoordinate()).thenReturn(mock(RelationCoord.class));
      VGraph expanded = mock(VGraph.class);
      when(expanded.getSize()).thenReturn(new DimensionD(400, 600));
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.isCompleted()).thenReturn(true);
      when(pair.getRealSizeVGraph()).thenReturn(real);
      when(pair.getExpandedVGraph()).thenReturn(expanded);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVGraphPair(CHART)).thenReturn(pair);
      Method expand = AbstractVSExporter.class.getDeclaredMethod(
         "expandChart", VSAssembly.class, ViewsheetSandbox.class, boolean.class);
      expand.setAccessible(true);

      expand.invoke(new NoInsertExporter(), chart, box, true);

      assertTrue(info.getPixelSize().height > 600, "precondition: the rows grew");
      Insets pad = info.getLayoutPadding();
      return VSUtil.getContentSize(chart, info.getPixelSize(), true).height - pad.top -
         pad.bottom;
   }

   private static ResolvedFootnote footnoteOf(int height) {
      return new ResolvedFootnote(List.of(new ResolvedFootnote.Line(List.of())), height, 10,
                                  280, "note");
   }

   // a plot that floods far past any box, through either paint entry
   private static VGraph floodingPlot() {
      VGraph graph = mock(VGraph.class);
      Answer<Void> flood = inv -> {
         Graphics2D g = inv.getArgument(0);
         g.setColor(new Color(FLOOD, true));
         g.fillRect(-5000, -5000, 10000, 10000);
         return null;
      };
      doAnswer(flood).when(graph).paintGraph(any(Graphics2D.class), anyBoolean());
      doAnswer(flood).when(graph).paintGraph(any(Graphics2D.class), any(GraphPaintContext.class));
      when(graph.getEGraph()).thenReturn(mock(EGraph.class));
      when(graph.getContentBounds()).thenReturn(new Rectangle2D.Double(-5000, -5000, 10000, 10000));
      when(graph.getSize()).thenReturn(new DimensionD(100, 100));
      return graph;
   }

   // the fixture chart titled "Revenue" and an info symbol
   private ChartVSAssemblyInfo footnoteChart(boolean footnote) {
      ChartVSAssemblyInfo info = titledChart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      RichTitle title = oneCell(new TextRun("r1", "Revenue"), infoSymbol("r2", TIP));
      title.setInfoFootnote(footnote);
      info.setRichTitle(title);
      return info;
   }

   private static List<TitleImage> footnoteImages(CapturingPdfExporter exporter) {
      return exporter.events.stream()
         .filter(e -> e instanceof TitleImage image && image.footnote())
         .map(TitleImage.class::cast)
         .toList();
   }

   // one cell of the runs, the whole lane wide
   private static RichTitle oneCell(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(Arrays.asList(runs));
      title.getCells().add(cell);
      return title;
   }

   private static SymbolRun infoSymbol(String id, String tooltip) {
      SymbolRun symbol = new SymbolRun(id, SymbolShape.INFO);
      symbol.setTooltipValue(tooltip);
      return symbol;
   }

   // a wrapping text cell beside a cell holding only an info symbol
   private static RichTitle wrapBesideInfo() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell wrap = new TitleCell(0, 0);
      wrap.setMaxLines(2);
      TextRun text = new TextRun("r1", LONG_TEXT);
      text.setFont(RUN_FONT);
      wrap.getRuns().add(text);
      TitleCell side = new TitleCell(0, 1);
      SymbolRun symbol = infoSymbol("r2", "About this title");
      symbol.setFont(RUN_FONT);
      side.getRuns().add(symbol);
      title.getCells().add(wrap);
      title.getCells().add(side);
      return title;
   }

   private static Stream<ResolvedRun> runs(ResolvedRichTitle rich) {
      return rich.getCells().stream()
         .flatMap(c -> c.getLines().stream())
         .flatMap(l -> l.getRuns().stream());
   }

   private static ResolvedRun textRun(ResolvedRichTitle rich, String text) {
      return runs(rich).filter(r -> text.equals(r.getText().trim())).findFirst()
         .orElseThrow(() -> new AssertionError("no run " + text));
   }

   // a text run's x in the lane
   private static int textX(ResolvedRichTitle rich, String text) {
      for(ResolvedCell cell : rich.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if(text.equals(run.getText().trim())) {
                  return cell.getX() + line.getX() + run.getX();
               }
            }
         }
      }

      throw new AssertionError("no run " + text);
   }

   private static BufferedImage solidImage() {
      BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.RED);
      g.fillRect(0, 0, 4, 4);
      g.dispose();
      return img;
   }

   private static VSCompositeFormat titleFormat(ChartVSAssemblyInfo info) {
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);

      if(fmt == null) {
         fmt = new VSCompositeFormat();
         info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      }

      return fmt;
   }

   // the fill alpha in force at each image the page draws, in order
   private static List<Float> imageAlphas(String pdf) {
      List<Float> alphas = new ArrayList<>();
      walkContent(pdf, (op, alpha) -> {
         if("Do".equals(op)) {
            alphas.add(alpha);
         }

         return true;
      });
      return alphas;
   }

   private static float lowestAlphaBeforeFirstImage(String pdf) {
      float[] lowest = { 1f };
      walkContent(pdf, (op, alpha) -> {
         lowest[0] = Math.min(lowest[0], alpha);
         return !"Do".equals(op);
      });
      return lowest[0];
   }

   /**
    * Walks the page's content stream, tracking the ExtGState through q and Q. The visitor gets
    * each gs and Do operator with the fill alpha then in force, and returns false to stop.
    */
   private static void walkContent(String pdf, BiPredicate<String, Float> visitor) {
      Map<String, Float> alphas = extGStateAlphas(pdf);
      int start = pdf.indexOf("BX /GS1 gs EX");
      assertTrue(start >= 0, "precondition: an uncompressed page");
      String content = pdf.substring(start, pdf.indexOf("endstream", start));
      Deque<String> saved = new ArrayDeque<>();
      String gs = "GS1";
      String prev = null;

      for(String token : content.split("\\s+")) {
         switch(token) {
         case "q":
            saved.push(gs);
            break;
         case "Q":
            gs = saved.isEmpty() ? gs : saved.pop();
            break;
         case "gs":
            gs = prev.substring(1);
            break;
         default:
         }

         if("gs".equals(token) || "Do".equals(token)) {
            Float alpha = alphas.get(gs);
            assertNotNull(alpha, "an ExtGState of the page: " + gs);

            if(!visitor.test(token, alpha)) {
               return;
            }
         }

         prev = token;
      }
   }

   // each ExtGState name of the page and its fill alpha; GS1 is the opaque default
   private static Map<String, Float> extGStateAlphas(String pdf) {
      Map<String, Float> byObject = new HashMap<>();
      Matcher objects = Pattern.compile("(\\d+) 0 obj\\s*<<\\s*/Type /ExtGState\\s*/ca ([0-9.]+)")
         .matcher(pdf);

      while(objects.find()) {
         byObject.put(objects.group(1), Float.parseFloat(objects.group(2)));
      }

      Map<String, Float> byName = new HashMap<>();
      byName.put("GS1", 1f);
      Matcher names = Pattern.compile("/(GS\\d+) (\\d+) 0 R").matcher(pdf);

      while(names.find()) {
         Float alpha = byObject.get(names.group(2));

         if(alpha != null) {
            byName.put(names.group(1), alpha);
         }
      }

      return byName;
   }

   // the fixture chart, dark and seeded, titled by one run in the good tone
   private ChartVSAssemblyInfo darkToneChart() {
      ChartVSAssemblyInfo info = getChartInfo();
      info.setVizMark(VizMark.MODERN_DARK);
      info.initDefaultFormat();
      info.setTitleVisibleValue(true);
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      return info;
   }

   private static Color titleForeground(ChartVSAssemblyInfo info) {
      return info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getForeground();
   }

   private static Color firstRunColor(ResolvedRichTitle rich, int row, int col) {
      ResolvedCell cell = rich.getCells().stream()
         .filter(c -> c.getRow() == row && c.getCol() == col).findFirst().orElseThrow();
      return cell.getLines().get(0).getRuns().get(0).getAwtColor();
   }

   private static String hex(Color color) {
      return String.format("0x%06x", color.getRGB() & 0xFFFFFF);
   }

   // 3, 3, 2 and 1 pixels at the top, left, bottom and right
   private static void setTitleBorder(ChartVSAssemblyInfo info) {
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);

      if(fmt == null) {
         fmt = new VSCompositeFormat();
         info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      }

      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.MEDIUM_LINE,
         StyleConstants.THIN_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
   }

   private static Insets bordered(Insets padding) {
      return new Insets(padding.top + 3, padding.left + 3, padding.bottom + 2,
                        padding.right + 1);
   }

   private static Insets orZero(Insets insets) {
      return insets == null ? new Insets(0, 0, 0, 0) : insets;
   }

   private ChartVSAssemblyInfo getChartInfo() {
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   // the fixture's chart hides its "Chart" title
   private ChartVSAssemblyInfo titledChart() {
      ChartVSAssemblyInfo info = getChartInfo();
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

   private record TitleText(String text) {
   }

   private record TitleImage(ChartVSAssemblyInfo info, BufferedImage image, Insets insets,
                             String alt, boolean footnote)
   {
   }

   /**
    * Exports only the chart and records its title writes in order. Its helper forwards to the
    * real PDF helper, so the rectangle the image is drawn into can be verified.
    */
   private static class CapturingPdfExporter extends PDFVSExporter {
      CapturingPdfExporter() {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
      }

      @Override
      protected CoordinateHelper getHelper() {
         if(forwarding == null) {
            forwarding = mock(CoordinateHelper.class, delegatesTo(super.getHelper()));
         }

         return forwarding;
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && isChart(assembly);
      }

      @Override
      protected VGraph getChartGraph(String name, VGraphPair pair) {
         this.pair = pair;
         return super.getChartGraph(name, pair);
      }

      // painting the chart needs batik, which is not available in core
      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
         chart = (ChartVSAssemblyInfo) chartAsm.getVSAssemblyInfo();
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
         chart = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      }

      // drawing PDF text needs ArabicTextUtilImpl, which is not available in core
      @Override
      protected void writeText(VSAssembly assembly, String txt) {
         if(assembly instanceof TextVSAssembly) {
            events.add(new TitleText(txt));
            // the bounds PDFVSExporter.writeText draws the text box with
            titleBox = super.getHelper().getBounds(assembly.getVSAssemblyInfo());
         }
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
         events.add(new TitleImage(info, img, insets, alt, footnote));
         super.writeTitleImage(info, titleObj, img, insets, alt, footnote);
      }

      // the rectangle the image was drawn into
      private Rectangle2D drawn(BufferedImage img) {
         ArgumentCaptor<Rectangle2D> bounds = ArgumentCaptor.forClass(Rectangle2D.class);
         verify(forwarding).drawImage(same(img), bounds.capture());
         return bounds.getValue();
      }

      private final List<Object> events = new ArrayList<>();
      // the exported copy of the chart
      private ChartVSAssemblyInfo chart;
      // the rich title written, and the chart copy it was written for
      private ResolvedRichTitle rich;
      private ChartVSAssemblyInfo richChart;
      private Rectangle2D titleBox;
      private CoordinateHelper forwarding;
      // the plot the export built
      private VGraphPair pair;
   }

   /**
    * Paints the chart through the shared chart painter, with a graph that floods far past
    * the chart's box, as an expanded graph can.
    */
   private static final class FloodingExporter extends CapturingPdfExporter {
      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
         super.writeChart(chartAsm, vgraph, data, imgOnly);
         Dimension size = chartAsm.getPixelSize();
         image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();

         try {
            writeChart(g, chartAsm, flooding(), 1);
         }
         finally {
            g.dispose();
         }
      }

      private static VGraph flooding() {
         return floodingPlot();
      }

      private BufferedImage image;
   }

   /**
    * Expands a chart without moving the assemblies around it.
    */
   private static final class NoInsertExporter extends CapturingPdfExporter {
      @Override
      protected void insertRowCol(VSAssembly obj, Dimension size, int insertrow,
                                  int insertcol)
      {
      }
   }

   /**
    * Puts a table from an earlier plot on the chart as its export begins.
    */
   private static final class StaleTableExporter extends CapturingPdfExporter {
      StaleTableExporter(SeriesColors stale) {
         this.stale = stale;
      }

      @Override
      protected void writeChartBackgroundShape(ChartVSAssembly chart, ChartVSAssemblyInfo info,
                                               Point pos, Dimension size)
      {
         info.setSeriesColors(stale);
         super.writeChartBackgroundShape(chart, info, pos, size);
      }

      private final SeriesColors stale;
   }

   /**
    * Prepares assemblies as a spreadsheet does: no page background, and the default card tint
    * replaced by the opaque card.
    */
   private static final class SpreadsheetExporter extends CapturingPdfExporter {
      @Override
      protected boolean paintsPageBackground() {
         return false;
      }

      @Override
      protected boolean substitutesCardTint() {
         return true;
      }

      @Override
      protected Color cardTintSubstitute(VSAssemblyInfo info) {
         return VSObjectChromeDefaults.excelCardFill(info);
      }
   }

   /**
    * Exports only the chart into a real, uncompressed PDF. The title chrome and the rich title
    * are drawn; the chart body is not, as painting it needs batik.
    */
   private static final class PaintingPdfExporter extends PDFVSExporter {
      PaintingPdfExporter() {
         this(new ByteArrayOutputStream());
      }

      private PaintingPdfExporter(ByteArrayOutputStream out) {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(), out);
         this.out = out;
         printer().setCompressText(false);
      }

      // the PDF with its page written, once the export is done
      private String page() {
         printer().dispose();
         return out.toString(StandardCharsets.ISO_8859_1);
      }

      // the whole PDF, its structure tree included
      private String document() {
         printer().dispose();
         printer().close();
         return out.toString(StandardCharsets.ISO_8859_1);
      }

      private PDFPrinter printer() {
         return pdfHelper().getPrinter();
      }

      private PDFCoordinateHelper pdfHelper() {
         return (PDFCoordinateHelper) getHelper();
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

      private final ByteArrayOutputStream out;
   }

   private static final class HelperPdfExporter extends PDFVSExporter {
      HelperPdfExporter(CoordinateHelper helper) {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
         this.helper = helper;
      }

      @Override
      protected CoordinateHelper getHelper() {
         return helper;
      }

      private final CoordinateHelper helper;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   // the chart's colour field and a value its data holds
   private static final String FIELD = "Region";
   private static final String PRESENT = "USA East";
   private static final Color STALE = new Color(0x123456);
   // the colour the flooding graph paints
   private static final int FLOOD = 0xFFFF00FF;
   private static final String LONG_TEXT =
      "Revenue by region and quarter for the current fiscal year";
   private static final Font RUN_FONT = new Font("Dialog", Font.PLAIN, 14);
   private static final String TIP =
      "Revenue this month from customers who were active 12 months ago, divided by their " +
      "revenue then.";
   // ends in u with diaeresis
   private static final String SENTENCE = "($4.82M) Umsatz \\ " + (char) 0xFC;
   // the good tone's ink in each look
   private static final Color GOOD_LIGHT = new Color(0x19766D);
   private static final Color GOOD_DARK = new Color(0x3FBFB2);
}
