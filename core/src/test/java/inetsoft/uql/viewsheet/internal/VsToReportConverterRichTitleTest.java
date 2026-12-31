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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.ReportElement;
import inetsoft.report.SectionBand;
import inetsoft.report.StyleConstants;
import inetsoft.report.TabularSheet;
import inetsoft.report.internal.*;
import inetsoft.report.io.viewsheet.KpiCardPainter;
import inetsoft.report.TextLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.VariableTable;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.mockito.ArgumentCaptor;
import java.awt.Dimension;
import java.awt.Point;
import java.lang.reflect.Method;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Rectangle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The print layout draws a marked chart's rich title as a painter over an
 * empty title text box.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VsToReportConverterRichTitleTest {
   private static final String SECTION = "section1";
   private static final String REGION = "Region";
   private static final String LONG_TEXT =
      "Revenue by region and quarter for the current fiscal year";
   private static final Font RUN_FONT = new Font("Dialog", Font.PLAIN, 14);

   @Test
   void aMarkedRichTitleAddsAPainterOverAnEmptyTextBox() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      Insets pad = info.getTitlePadding() == null ? new Insets(0, 0, 0, 0) :
         info.getTitlePadding();
      Rectangle tbounds = new Rectangle(20, 30, 400, 40);

      SectionBand band = print(info, tbounds);

      List<PainterElementDef> painters = richPainters(band);
      assertEquals(1, painters.size());
      assertInstanceOf(RichTitlePainter.class, painters.get(0).getPainter());
      assertEquals(new Rectangle(tbounds.x + pad.left, tbounds.y + pad.top,
                                 tbounds.width - pad.left - pad.right,
                                 tbounds.height - pad.top - pad.bottom),
                   band.getBounds(band.getElementIndex(painters.get(0))));

      TextBoxElementDef box = elements(band, TextBoxElementDef.class).get(0);
      assertEquals("", text(box));
      // drawn over the box, and read before the chart
      assertEquals(box.getZIndex(), painters.get(0).getZIndex());
      assertTrue(band.getElementIndex(painters.get(0)) > band.getElementIndex(box),
                 "added after the box");
   }

   @Test
   void theTitleBorderInsetsThePainter() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      // 3, 3, 2 and 1 pixels at the top, left, bottom and right
      VSCompositeFormat fmt = new VSCompositeFormat();
      info.getFormatInfo().setFormat(VSAssemblyInfo.TITLEPATH, fmt);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.MEDIUM_LINE,
         StyleConstants.THIN_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
      Rectangle tbounds = new Rectangle(20, 30, 400, 60);

      SectionBand band = print(info, tbounds);

      PainterElementDef painter = richPainters(band).get(0);
      Rectangle content = new Rectangle(20 + 8 + 3, 30 + 4 + 3, 400 - 16 - 4, 60 - 8 - 5);
      assertEquals(content, band.getBounds(band.getElementIndex(painter)));
      // laid out at the content width
      assertEquals(content.width, painter.getPainter().getPreferredSize().width);
   }

   @Test
   void anUnmarkedRichTitlePrintsItsOneLineText() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(null);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      String oneLine = info.getTitle();

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      assertTrue(richPainters(band).isEmpty());
      assertFalse(oneLine.isEmpty());
      assertEquals(oneLine, text(elements(band, TextBoxElementDef.class).get(0)));
   }

   @Test
   void aPlainTitlePrintsAsBefore() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      assertTrue(richPainters(band).isEmpty());
      assertEquals("Chart", text(elements(band, TextBoxElementDef.class).get(0)));
   }

   @Test
   void thePrintLayoutKeepsTheChartsLook() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_DARK);
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));

      SectionBand band = print(info, new Rectangle(20, 30, 400, 40));

      RichTitlePainter painter = (RichTitlePainter) richPainters(band).get(0).getPainter();
      ResolvedRun run =
         painter.getTitle().getCells().get(0).getLines().get(0).getRuns().get(0);
      assertEquals(new Color(0x3FBFB2), run.getAwtColor(), "the good tone's dark ink");
   }

   @Test
   void aWrappingTitleSizesThePlotWithTheBandItDraws() throws Exception {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      info.setVizMark(VizMark.MODERN_LIGHT);
      // wraps in the narrow print box, not at the pixel width
      // a title font whose two lines are taller than the lane's minimum height, whatever the
      // line height of the system's fonts: the logical Dialog font has lines of 13 pixels at 12
      // points on some of them, and two of those are exactly the minimum
      info.initDefaultFormat();
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat()
         .setFont(new inetsoft.report.StyleFont("Dialog", java.awt.Font.PLAIN, 18));
      // no card border: the test is about the title band, not borders
      info.getFormat().getDefaultFormat().setBordersValue(null);
      info.setPixelSize(new Dimension(900, 400));
      info.setRichTitle(wrappingTitle());
      info.setLayoutPosition(new Point(0, 0));
      info.setLayoutSize(new Dimension(150, 240));
      Insets padding = info.getLayoutPadding();
      assertTrue(info.getTitleHeight() < info.getTitleHeight(150),
                 "precondition: the title wraps only in print");

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      set(converter, "report", report);
      set(converter, "box", box);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);

      Method addChart = VsToReportConverter.class.getDeclaredMethod(
         "addChart", ChartVSAssembly.class, DataSet.class, String.class);
      addChart.setAccessible(true);
      addChart.invoke(converter, assembly, null, SECTION);

      RichTitlePainter painter = (RichTitlePainter) richPainters(
         section.getSection().getSectionContent()[0]).get(0).getPainter();
      int theight = painter.getTitle().getLaneHeight();
      ArgumentCaptor<Dimension> size = ArgumentCaptor.forClass(Dimension.class);
      verify(box).getVGraphPair(any(), anyBoolean(), size.capture(), anyBoolean(),
                                anyDouble(), anyBoolean());
      // the graph size adds the padding top back
      int plotHeight = size.getValue().height - padding.top;
      assertEquals(240 - padding.top - theight, plotHeight);
   }

   @Test
   void printDrawsThePlotColoursAndNoInfo() throws Exception {
      ChartVSAssembly assembly = seriesChart();
      CategoricalColorFrame frame = regionFrame();
      assertNotNull(frame.getColor("West"), "precondition: the plot colours the series");

      RichTitlePainter painter = addChart(assembly, sandbox(regionPlot(frame)));

      assertEquals(frame.getColor("West"), textRun(painter.getTitle(), "West").getAwtColor());
      assertTrue(runs(painter.getTitle()).noneMatch(r -> r.getTooltip() != null),
                 "print leaves the info symbol out");
   }

   // a card without the modern mark is printed as text
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aParameterInsideACardIsFilledIn(boolean marked) throws Exception {
      TextVSAssembly text = new TextVSAssembly(new Viewsheet(), "Text1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      info.setLayoutPosition(new Point(0, 0));
      info.setLayoutSize(new Dimension(220, 100));
      KpiCard card = new KpiCard();
      card.setLabel("Sales for {parameter.region}");
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VariableTable vars = new VariableTable();
      vars.put("region", "West");
      when(box.getVariableTable()).thenReturn(vars);
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      set(converter, "report", report);
      set(converter, "box", box);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);
      Method convert = VsToReportConverter.class.getDeclaredMethod(
         "convertVSAssembly", VSAssembly.class, String.class);
      convert.setAccessible(true);

      convert.invoke(converter, text, SECTION);

      SectionBand band = section.getSection().getSectionContent()[0];
      assertEquals(1, band.getElementCount());

      if(marked) {
         String sentence = ((KpiCardPainter) ((PainterElementDef) band.getElement(0)).getPainter())
            .getAltText();
         assertTrue(sentence.startsWith("Sales for West"), sentence);
      }
      else {
         assertEquals("Sales for West\n\u2014",
                      text(elements(band, TextBoxElementDef.class).get(0)));
      }

      assertEquals("text", text.getTextValue());
   }

   @Test
   void aHiddenTitleRecordsNoTableOnTheChart() throws Exception {
      ChartVSAssembly assembly = seriesChart();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(false);
      assertFalse(info.isTitleVisible(), "precondition: the title is hidden");
      assertTrue(info.isRichTitleActive(), "precondition: an active rich title");

      SectionBand band = print(assembly, sandbox(regionPlot(regionFrame())));

      assertTrue(richPainters(band).isEmpty(), "precondition: no title is printed");
      assertSame(SeriesColors.NONE, info.getSeriesColors());
   }

   private static CategoricalColorFrame regionFrame() {
      CategoricalColorFrame frame = new CategoricalColorFrame(REGION);
      frame.init(new DefaultDataSet(new Object[][] {
         { REGION, "Sales" }, { "West", 100 }, { "East", 200 }
      }));
      return frame;
   }

   // a built plot whose bars take the frame's colours
   private static VGraphPair regionPlot(CategoricalColorFrame frame) {
      EGraph graph = new EGraph();
      IntervalElement elem = new IntervalElement(REGION, "Sales");
      elem.setColorFrame(frame);
      graph.addElement(elem);
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph);
      return pair;
   }

   @Test
   void printPainterCarriesTheSentence() throws Exception {
      ChartVSAssembly assembly = seriesChart();
      String sentence = ((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).getSpokenTitle();
      assertNotNull(sentence, "precondition: the title says something");

      RichTitlePainter painter = addChart(assembly, sandbox(null));

      assertEquals(sentence, painter.getAltText());
   }

   @Test
   void printSizesThePlotWithTheClosedUpTitle() throws Exception {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(wrapBesideInfo());
      Insets padding = info.getLayoutPadding();
      Insets tinsets = info.getRichTitleInsets();
      // the text fits the lane alone, not beside the info symbol
      int lane = (int) Math.ceil(TextMeasurer.common().width(LONG_TEXT, RUN_FONT)) + 2;
      int width = lane + padding.left + padding.right + tinsets.left + tinsets.right;
      info.setPixelSize(new Dimension(width, 400));
      info.setLayoutPosition(new Point(0, 0));
      info.setLayoutSize(new Dimension(width, 240));
      assertTrue(info.getTitleHeightAtLane(lane, true) < info.getTitleHeightAtLane(lane, false),
                 "precondition: only the screen layout wraps");
      ViewsheetSandbox box = sandbox(null);

      RichTitlePainter painter = addChart(assembly, box);

      assertEquals(lane, painter.getTitle().getWidth(), "precondition: laid out at the lane");
      int theight = painter.getTitle().getLaneHeight();
      assertEquals(info.getTitleHeightAtLane(lane, true), theight, "the closed-up lane");
      ArgumentCaptor<Dimension> size = ArgumentCaptor.forClass(Dimension.class);
      verify(box).getVGraphPair(any(), anyBoolean(), size.capture(), anyBoolean(),
                                anyDouble(), anyBoolean());
      // the graph size adds the padding top back
      assertEquals(240 - padding.top - theight, size.getValue().height - padding.top);
   }

   @Test
   void printAddsTheFootnoteAndShrinksTheChart() throws Exception {
      ViewsheetSandbox offBox = sandbox(null);
      SectionBand off = print(seriesChart(), offBox);
      assertTrue(footnotePainters(off).isEmpty(), "no footnote with the option off");

      ChartVSAssemblyInfo fresh = (ChartVSAssemblyInfo) seriesChart().getVSAssemblyInfo();
      fresh.getRichTitle().setInfoFootnote(true);
      int band = fresh.getFootnoteBand(600, 400);
      Insets in = fresh.getFootnoteInsets();
      assertTrue(band > 0, "precondition: a band");
      ChartVSAssembly assembly = seriesChart();
      ((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).getRichTitle().setInfoFootnote(true);
      ViewsheetSandbox onBox = sandbox(null);

      SectionBand on = print(assembly, onBox);

      List<PainterElementDef> notes = footnotePainters(on);
      assertEquals(1, notes.size(), "one footnote painter");
      // the chart's 600 x 400 box less its padding and borders, at the bottom
      assertEquals(new Rectangle(in.left, 400 - in.bottom - (band - 4),
                                 600 - in.left - in.right, band - 4),
                   on.getBounds(on.getElementIndex(notes.get(0))));
      RichTitleFootnotePainter painter = (RichTitleFootnotePainter) notes.get(0).getPainter();
      assertEquals("Sales West: About sales", painter.getAltText());
      ChartElementDef chartOff = elements(off, ChartElementDef.class).get(0);
      ChartElementDef chartOn = elements(on, ChartElementDef.class).get(0);
      Rectangle onBounds = on.getBounds(on.getElementIndex(chartOn));
      int shrunk = off.getBounds(off.getElementIndex(chartOff)).height - onBounds.height;
      assertEquals(on.getBounds(on.getElementIndex(notes.get(0))).y - 4,
                   onBounds.y + onBounds.height, "the chart ends a gap above the band");
      assertTrue(shrunk >= band, "the chart shrinks: " + shrunk);
      assertEquals(graphSize(offBox).height - shrunk, graphSize(onBox).height,
                   "the plot shrinks");
      assertTrue(notes.get(0).getZIndex() > chartOn.getZIndex(), "drawn over the chart");
   }

   @Test
   void printEndsTheChartAGapAboveTheFootnote() throws Exception {
      ChartVSAssembly assembly = footnoteSeriesChart("About sales");
      ((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).setPadding(new Insets(6, 10, 8, 10));

      SectionBand band = print(assembly, sandbox(null));

      List<PainterElementDef> notes = footnotePainters(band);
      assertEquals(1, notes.size(), "precondition: one footnote painter");
      Rectangle note = band.getBounds(band.getElementIndex(notes.get(0)));
      Rectangle chart = chartBounds(band);
      assertTrue(chart.y + chart.height + 4 <= note.y,
                 "the chart ends a gap above the band: " + chart + " " + note);
      assertTrue(chart.height > 0, "the plot keeps room: " + chart);
   }

   @Test
   void aSmallerPrintedBoxCapsTheBandAtAThirdOfIt() throws Exception {
      ChartVSAssembly assembly = footnoteSeriesChart(LONG_TEXT.repeat(6));
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      // a print layout shrinks the box, the pixel size stays 600 x 400
      info.setLayoutSize(new Dimension(300, 150));

      SectionBand band = print(assembly, sandbox(null));

      List<PainterElementDef> notes = footnotePainters(band);
      assertEquals(1, notes.size(), "one footnote painter");
      Rectangle note = band.getBounds(band.getElementIndex(notes.get(0)));
      Rectangle chart = band.getBounds(band.getElementIndex(
         elements(band, ChartElementDef.class).get(0)));
      assertTrue(new Rectangle(0, 0, 300, 150).contains(note), "inside the box: " + note);
      assertTrue(note.height + 4 <= 150 / 3, "at most a third of the box: " + note);
      assertTrue(chart.height > 0, "the plot keeps room: " + chart);
      // the chart element starts under the title
      assertTrue(note.y - 4 >= chart.y, "below the title: " + note + " " + chart);
   }

   @Test
   void aBandThatWouldNotFitBelowTheTitlePrintsNone() throws Exception {
      int height = 90;
      SectionBand off = print(smallTitledChart(false, height), sandbox(null));
      int offHeight = chartBounds(off).height;
      // the title padding leaves the footnote as it is
      ChartVSAssemblyInfo plainTitle =
         (ChartVSAssemblyInfo) footnoteSeriesChart("About sales").getVSAssemblyInfo();
      int band = plainTitle.getFootnoteBand(600, height);
      assertTrue(band > 0 && offHeight - band <= 0,
                 "precondition: a band that leaves the plot no room: " + band + ", " + offHeight);

      SectionBand on = print(smallTitledChart(true, height), sandbox(null));

      assertTrue(footnotePainters(on).isEmpty(), "no footnote");
      assertEquals(offHeight, chartBounds(on).height, "the chart is laid out as without one");
   }

   // the series chart with its footnote on, its info symbol saying the text
   private static ChartVSAssembly footnoteSeriesChart(String tip) {
      ChartVSAssembly assembly = seriesChart();
      RichTitle title = ((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo()).getRichTitle();
      ((SymbolRun) title.getCells().get(0).getRuns().get(2)).setTooltipValue(tip);
      title.setInfoFootnote(true);
      return assembly;
   }

   // the series chart in a short box under a tall title lane
   private static ChartVSAssembly smallTitledChart(boolean footnote, int height) {
      ChartVSAssembly assembly = seriesChart();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitlePadding(new Insets(34, 0, 34, 0), CompositeValue.Type.CSS);
      info.setLayoutSize(new Dimension(600, height));
      info.getRichTitle().setInfoFootnote(footnote);
      return assembly;
   }

   private static Rectangle chartBounds(SectionBand band) {
      return band.getBounds(band.getElementIndex(elements(band, ChartElementDef.class).get(0)));
   }

   private static Dimension graphSize(ViewsheetSandbox box) throws Exception {
      ArgumentCaptor<Dimension> size = ArgumentCaptor.forClass(Dimension.class);
      verify(box).getVGraphPair(any(), anyBoolean(), size.capture(), anyBoolean(),
                                anyDouble(), anyBoolean());
      return size.getValue();
   }

   private static List<PainterElementDef> footnotePainters(SectionBand band) {
      return elements(band, PainterElementDef.class).stream()
         .filter(e -> e.getPainter() instanceof RichTitleFootnotePainter).toList();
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
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setFont(RUN_FONT);
      symbol.setTooltipValue("About this title");
      side.getRuns().add(symbol);
      title.getCells().add(wrap);
      title.getCells().add(side);
      return title;
   }

   @Test
   void aPainterWithoutASentenceHasNoAltText() throws Exception {
      ChartVSAssemblyInfo info = chart();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleFixtures.oneToneRun(Tone.GOOD));
      ResolvedRichTitle rich = info.resolveRichTitle(400);
      assertNotNull(rich, "precondition: a resolved title");

      assertNull(new RichTitlePainter(rich).getAltText());
      assertEquals("Revenue", new RichTitlePainter(rich, "Revenue").getAltText());
   }

   // a marked chart titled "Sales West", the value bound to its series, then an info symbol
   private static ChartVSAssembly seriesChart() {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(600, 400));
      info.setLayoutPosition(new Point(0, 0));
      info.setLayoutSize(new Dimension(600, 400));
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Sales "));
      TextRun bound = new TextRun("r2", "West");
      bound.setForeground(RunColor.series(SeriesKey.value(REGION, "West")));
      cell.getRuns().add(bound);
      SymbolRun symbol = new SymbolRun("r3", SymbolShape.INFO);
      symbol.setTooltipValue("About sales");
      cell.getRuns().add(symbol);
      title.getCells().add(cell);
      info.setRichTitle(title);
      return assembly;
   }

   // a sandbox that builds the pair
   private static ViewsheetSandbox sandbox(VGraphPair pair) throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVGraphPair(any(), anyBoolean(), any(), anyBoolean(), anyDouble(), anyBoolean()))
         .thenReturn(pair);
      return box;
   }

   // prints the chart and returns the title painter
   private static RichTitlePainter addChart(ChartVSAssembly assembly, ViewsheetSandbox box)
      throws Exception
   {
      List<PainterElementDef> painters = richPainters(print(assembly, box));
      assertEquals(1, painters.size(), "precondition: one title painter");
      return (RichTitlePainter) painters.get(0).getPainter();
   }

   // prints the chart into a fresh section and returns the section's content band
   private static SectionBand print(ChartVSAssembly assembly, ViewsheetSandbox box)
      throws Exception
   {
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      TabularSheet report = new TabularSheet(null, null);
      set(converter, "report", report);
      set(converter, "box", box);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);

      Method addChart = VsToReportConverter.class.getDeclaredMethod(
         "addChart", ChartVSAssembly.class, DataSet.class, String.class);
      addChart.setAccessible(true);
      addChart.invoke(converter, assembly, null, SECTION);

      return section.getSection().getSectionContent()[0];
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

   private static RichTitle wrappingTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      cell.getRuns().add(new TextRun(
         "r1", "Revenue by region and quarter for the current fiscal year"));
      title.getCells().add(cell);
      return title;
   }

   private static void set(VsToReportConverter converter, String name, Object value)
      throws Exception
   {
      Field field = VsToReportConverter.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(converter, value);
   }

   private static ChartVSAssemblyInfo chart() {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);
      info.setTitleValue("Chart");
      return info;
   }

   // adds the title to a fresh section and returns the section's content band
   private static SectionBand print(ChartVSAssemblyInfo info, Rectangle tbounds)
      throws Exception
   {
      VsToReportConverter converter = new VsToReportConverter(null, null, null, null, null);
      Field reportField = VsToReportConverter.class.getDeclaredField("report");
      reportField.setAccessible(true);
      TabularSheet report = new TabularSheet(null, null);
      reportField.set(converter, report);
      SectionElementDef section = new SectionElementDef(report);
      section.setID(SECTION);
      report.addElement(0, 0, section);

      converter.addChartTitle(info, tbounds, SECTION);
      return section.getSection().getSectionContent()[0];
   }

   private static <T extends ReportElement> List<T> elements(SectionBand band, Class<T> type) {
      List<T> found = new ArrayList<>();

      for(int i = 0; i < band.getElementCount(); i++) {
         if(type.isInstance(band.getElement(i))) {
            found.add(type.cast(band.getElement(i)));
         }
      }

      return found;
   }

   // a text box is a painter element too, so pick the rich title painters only
   private static List<PainterElementDef> richPainters(SectionBand band) {
      return elements(band, PainterElementDef.class).stream()
         .filter(e -> e.getPainter() instanceof RichTitlePainter).toList();
   }

   private static String text(TextBoxElementDef box) {
      TextLens lens = box.getTextLens();
      return lens.getText();
   }
}
