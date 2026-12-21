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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.StyleConstants;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.BorderColors;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartRichTitleResolveTest {
   private static final Font TITLE_FONT = new Font("Dialog", Font.ITALIC, 14);
   private static final Font RUN_FONT = new Font("Dialog", Font.BOLD, 22);
   private static final TextMeasurer M = TextMeasurer.common();

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   private ChartVSAssemblyInfo marked() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      return info;
   }

   private VSCompositeFormat titleFormat(ChartVSAssemblyInfo info) {
      return info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
   }

   private RichTitle oneRun(Font font, Color fg) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "Revenue");
      run.setFont(font);
      run.setForeground(RunColor.fixed(fg));
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   private ResolvedRun first(ResolvedRichTitle rt) {
      return rt.getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private static final String LONG_TEXT =
      "Revenue by region and quarter for the current fiscal year";

   private ChartVSAssemblyInfo wrapping() {
      ChartVSAssemblyInfo info = marked();
      // a title font whose two lines are taller than the lane's minimum height, whatever the
      // line height of the system's fonts: the logical Dialog font has lines of 13 pixels at 12
      // points on some of them, and two of those are exactly the minimum
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat()
         .setFont(new inetsoft.report.StyleFont("Dialog", java.awt.Font.PLAIN, 18));
      info.setPixelSize(new Dimension(600, 300));
      info.setRichTitle(wrappingTitle());
      return info;
   }

   private RichTitle wrappingTitle() {
      RichTitle title = oneRun(null, null);
      TitleCell cell = title.getCells().get(0);
      cell.setMaxLines(2);
      ((TextRun) cell.getRuns().get(0)).setValue(LONG_TEXT);
      return title;
   }

   @Test
   void theHeightFollowsTheWidthOnceTheTitleWraps() {
      ChartVSAssemblyInfo info = wrapping();
      assertTrue(info.getTitleHeight(200) > info.getTitleHeight(2000));
      assertEquals(info.getTitleHeight(), info.getTitleHeight(info.getPixelSize().width));
      assertEquals(info.getTitleHeight(200),
                   info.getTitleHeightAtLane(info.getRichTitleLaneWidth(200)));
   }

   @Test
   void aPlainChartIgnoresTheWidth() {
      ChartVSAssemblyInfo info = marked();

      for(int w : new int[] { 100, 400, 2000 }) {
         assertEquals(info.getTitleHeight(), info.getTitleHeight(w));
      }
   }

   @Test
   void anAuthorHeightIgnoresTheWidth() {
      ChartVSAssemblyInfo info = wrapping();
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(40);
      assertEquals(info.getTitleHeight(), info.getTitleHeight(100));
      assertEquals(info.getTitleHeight(), info.getTitleHeight(2000));
   }

   @Test
   void theSameKeyReturnsTheSameObject() {
      ChartVSAssemblyInfo info = wrapping();
      assertSame(info.resolveRichTitle(300), info.resolveRichTitle(300));
   }

   @Test
   void aChangedValueOrLookMisses() {
      ChartVSAssemblyInfo info = wrapping();
      ResolvedRichTitle first = info.resolveRichTitle(300, false);
      assertNotSame(first, info.resolveRichTitle(301, false));
      assertNotSame(first, info.resolveRichTitle(300, true));

      TitleCell cell = info.getRichTitle().getCells().get(0);
      ((TextRun) cell.getRuns().get(0)).setValue("Margin");
      ResolvedRichTitle changed = info.resolveRichTitle(300, false);
      assertNotSame(first, changed);
      assertEquals("Margin", changed.getCells().get(0).getLines().get(0).getRuns().get(0)
         .getText());

      ((TextRun) cell.getRuns().get(0)).setValue(LONG_TEXT);
      ResolvedRichTitle wide = info.resolveRichTitle(300, false);
      cell.setMaxLines(1);
      assertNotSame(wide, info.resolveRichTitle(300, false));
   }

   @Test
   void aChangedTitleFormatMissesWithTheRichTitleUntouched() {
      ChartVSAssemblyInfo info = marked();
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
         .setForeground(Color.MAGENTA);
      info.setRichTitle(oneRun(null, null));
      ResolvedRichTitle first = info.resolveRichTitle(400);
      assertEquals(Color.MAGENTA, first(first).getAwtColor());

      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
         .setForeground(Color.GREEN);
      ResolvedRichTitle changed = info.resolveRichTitle(400);
      assertNotSame(first, changed);
      assertEquals(Color.GREEN, first(changed).getAwtColor());
   }

   @Test
   void aCloneStartsWithAnEmptyCache() {
      ChartVSAssemblyInfo info = wrapping();
      ResolvedRichTitle orig = info.resolveRichTitle(300);
      ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) info.clone();
      ResolvedRichTitle other = copy.resolveRichTitle(300);
      assertNotSame(orig, other);
      assertEquals(orig.getLaneHeight(), other.getLaneHeight());
      assertEquals(orig.getContentHeight(), other.getContentHeight());

      TitleCell cell = copy.getRichTitle().getCells().get(0);
      ((TextRun) cell.getRuns().get(0)).setValue("Margin");
      copy.resolveRichTitle(300);
      assertSame(orig, info.resolveRichTitle(300));
   }

   @Test
   void runsInheritTheTitleFontAndColour() {
      ChartVSAssemblyInfo info = marked();
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
         .setFont(TITLE_FONT);
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
         .setForeground(Color.MAGENTA);
      info.setRichTitle(oneRun(null, null));
      ResolvedRichTitle rt = info.resolveRichTitle(400);
      ResolvedRun run = first(rt);
      assertEquals(titleFormat(info).getFont(), run.getAwtFont());
      assertEquals(titleFormat(info).getForeground(), run.getAwtColor());
      assertEquals(Color.MAGENTA, run.getAwtColor());
   }

   @Test
   void aRunsOwnFontAndColourWin() {
      ChartVSAssemblyInfo info = marked();
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
         .setForeground(Color.MAGENTA);
      info.setRichTitle(oneRun(RUN_FONT, Color.RED));
      ResolvedRun run = first(info.resolveRichTitle(400));
      assertEquals(RUN_FONT, run.getAwtFont());
      assertEquals(Color.RED, run.getAwtColor());
   }

   @Test
   void aBoxForegroundColoursItsRuns() throws Exception {
      ChartVSAssemblyInfo info = marked();
      info.setRichTitle(RichTitleFixtures.pattern("C"));
      ResolvedRichTitle rt = info.resolveRichTitle(600);
      ResolvedCell badge = rt.getCells().stream()
         .filter(c -> c.getRow() == 0 && c.getCol() == 0).findFirst().orElseThrow();
      assertEquals(Color.WHITE, badge.getLines().get(0).getRuns().get(0).getAwtColor());
   }

   @Test
   void theLookComesFromTheChartUnlessGiven() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_DARK);
      info.initDefaultFormat();
      RichTitle title = oneRun(null, null);
      ((TextRun) title.getCells().get(0).getRuns().get(0))
         .setForeground(RunColor.tone(Tone.of("good")));
      info.setRichTitle(title);
      assertEquals(new Color(0x3FBFB2), first(info.resolveRichTitle(600)).getAwtColor());
      assertEquals(new Color(0x19766D), first(info.resolveRichTitle(600, false)).getAwtColor());
   }

   @Test
   void theLaneIsTheContentPlusTitlePaddingAtLeastTheDensityHeight() throws Exception {
      SreeEnv.setProperty("viewsheet.density", "compact");
      ChartVSAssemblyInfo info = marked();
      Insets pad = info.getTitlePadding();
      int vpad = (pad == null ? 0 : pad.top + pad.bottom);

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      ResolvedRichTitle rt = info.resolveRichTitle(600);
      assertEquals(rt.getContentHeight() + vpad, rt.getLaneHeight());
      assertTrue(rt.getLaneHeight() > 32);

      info.setRichTitle(oneRun(new Font("Dialog", Font.PLAIN, 10), null));
      rt = info.resolveRichTitle(600);
      assertEquals(32, rt.getLaneHeight());
      assertEquals((32 - vpad - rt.getContentHeight()) / 2, rt.getOffsetY());
   }

   @Test
   void anAuthorHeightWinsAndClips() throws Exception {
      ChartVSAssemblyInfo info = marked();
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(18);
      ResolvedRichTitle rt = info.resolveRichTitle(600);
      assertEquals(18, rt.getLaneHeight());
      assertEquals(0, rt.getOffsetY());
      assertEquals(18, info.getTitleHeight());
   }

   @Test
   void getTitleHeightIsTheRichLaneHeight() throws Exception {
      SreeEnv.setProperty("viewsheet.density", "compact");
      ChartVSAssemblyInfo info = marked();
      info.setPixelSize(new Dimension(600, 300));
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      assertEquals(info.resolveRichTitle().getLaneHeight(), info.getTitleHeight());
   }

   @Test
   void anUnmarkedChartDoesNotResolve() throws Exception {
      ChartVSAssemblyInfo plain = new ChartVSAssemblyInfo();
      plain.initDefaultFormat();
      int before = plain.getTitleHeight();
      plain.setRichTitle(RichTitleFixtures.pattern("A"));
      assertNull(plain.resolveRichTitle());
      assertEquals(before, plain.getTitleHeight());
   }

   @Test
   void laneWidthIsTheChartLessBothPaddings() throws Exception {
      ChartVSAssemblyInfo info = marked();
      info.setPixelSize(new Dimension(400, 300));
      info.setPadding(new Insets(0, 10, 0, 10));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      assertEquals(364, info.resolveRichTitle().getWidth());
   }

   @Test
   void theTitleBorderNarrowsAndDeepensTheLane() throws Exception {
      SreeEnv.setProperty("viewsheet.density", "compact");
      ChartVSAssemblyInfo info = marked();
      info.setPixelSize(new Dimension(400, 300));
      info.setPadding(new Insets(0, 10, 0, 10));
      info.setTitlePadding(new Insets(4, 8, 4, 8), CompositeValue.Type.CSS);
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      ResolvedRichTitle plain = info.resolveRichTitle();
      // top, left, bottom, right: 3, 3, 2, 2 pixels
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THICK_LINE, StyleConstants.MEDIUM_LINE,
         StyleConstants.MEDIUM_LINE));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));

      ResolvedRichTitle bordered = info.resolveRichTitle();

      assertEquals(364, plain.getWidth(), "precondition: no title border");
      assertEquals(359, bordered.getWidth());
      assertEquals(bordered.getContentHeight() + 8 + 5, bordered.getLaneHeight());
      assertEquals(plain.getLaneHeight() + 5, bordered.getLaneHeight());
      assertEquals(0, bordered.getOffsetY());
      assertEquals(bordered.getLaneHeight(), info.getTitleHeight());
      assertEquals(359, info.resolveRichTitle(359).getWidth());
   }

   @Test
   void theContentCentresInsideTheBorderAndPadding() throws Exception {
      SreeEnv.setProperty("viewsheet.density", "compact");
      ChartVSAssemblyInfo info = marked();
      info.setTitlePadding(new Insets(1, 0, 3, 0), CompositeValue.Type.CSS);
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);
      fmt.getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.NO_BORDER, StyleConstants.THIN_LINE,
         StyleConstants.NO_BORDER));
      fmt.getUserDefinedFormat().setBorderColors(
         new BorderColors(Color.BLACK, Color.BLACK, Color.BLACK, Color.BLACK));
      info.setRichTitle(oneRun(new Font("Dialog", Font.PLAIN, 10), null));

      ResolvedRichTitle rt = info.resolveRichTitle(600);

      // the density minimum holds the lane; the inner box is the lane less 3 + 1 + 1 + 3
      assertEquals(32, rt.getLaneHeight());
      assertEquals((32 - 8 - rt.getContentHeight()) / 2, rt.getOffsetY());
   }

   @Test
   void theExportHeightComesFromTheClosedUpLayout() {
      ChartVSAssemblyInfo info = marked();
      Font font = new Font("Dialog", Font.PLAIN, 14);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell wrap = new TitleCell(0, 0);
      wrap.setMaxLines(2);
      TextRun text = new TextRun("r1", LONG_TEXT);
      text.setFont(font);
      wrap.getRuns().add(text);
      TitleCell side = new TitleCell(0, 1);
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setFont(font);
      symbol.setTooltipValue("About this title");
      side.getRuns().add(symbol);
      title.getCells().add(wrap);
      title.getCells().add(side);
      info.setRichTitle(title);
      int lane = (int) Math.ceil(M.width(LONG_TEXT, font)) + 2;
      info.setPixelSize(new Dimension(lane + 40, 300));
      int width = info.getPixelSize().width;
      assertTrue(info.getTitleHeight(width, true) < info.getTitleHeight(width, false));
      assertEquals(info.getTitleHeight(width, true), info.getExportTitleHeight());
   }

   @Test
   void theExportContentSizeUsesTheClosedUpTitle() {
      ChartVSAssembly chart = infoChart();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      int width = info.getLayoutSize().width;
      int screenTitle = info.getTitleHeight(width, false);
      int exportTitle = info.getTitleHeight(width, true);
      assertTrue(exportTitle < screenTitle, "precondition: only the screen title wraps");

      Dimension screen = VSUtil.getContentSize(chart, null, false);
      Dimension export = VSUtil.getContentSize(chart, null, true);

      assertEquals(VSUtil.getContentSize(chart, null), screen);
      assertEquals(screen.width, export.width);
      assertEquals(screen.height + screenTitle - exportTitle, export.height);
   }

   @Test
   void anExportPlotIsSizedWithTheClosedUpTitle() throws Exception {
      ChartVSAssembly chart = infoChart();
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getViewsheet()).thenReturn(chart.getViewsheet());
      VGraphPair pair = new VGraphPair();

      pair.initSize(box, chart.getName(), null, true);
      assertEquals(VSUtil.getContentSize(chart, null, true), pair.getContentSize());

      pair.initSize(box, chart.getName(), null, false);
      assertEquals(VSUtil.getContentSize(chart, null, false), pair.getContentSize());
   }

   @Test
   void aPlainChartsContentSizeIgnoresTheExportFlag() {
      ChartVSAssembly chart = infoChart();
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).setRichTitle(null);

      assertEquals(VSUtil.getContentSize(chart, null, false),
                   VSUtil.getContentSize(chart, null, true));
      assertEquals(VSUtil.getContentSize(chart, null), VSUtil.getContentSize(chart, null, true));
   }

   // a marked chart in a viewsheet, its wrapping title beside a cell holding only an info symbol
   private ChartVSAssembly infoChart() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setTitleVisibleValue(true);
      Font font = new Font("Dialog", Font.PLAIN, 14);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell wrap = new TitleCell(0, 0);
      wrap.setMaxLines(2);
      TextRun text = new TextRun("r1", LONG_TEXT);
      text.setFont(font);
      wrap.getRuns().add(text);
      TitleCell side = new TitleCell(0, 1);
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setFont(font);
      symbol.setTooltipValue("About this title");
      side.getRuns().add(symbol);
      title.getCells().add(wrap);
      title.getCells().add(side);
      info.setRichTitle(title);
      // the text fits the lane alone, not beside the info symbol
      int chrome = 600 - info.getRichTitleLaneWidth(600);
      int width = (int) Math.ceil(M.width(LONG_TEXT, font)) + 2 + chrome;
      info.setPixelSize(new Dimension(width, 300));
      info.setLayoutSize(new Dimension(width, 300));
      return chart;
   }

   @Test
   void aSeriesColourChangeMissesTheCache() {
      ChartVSAssemblyInfo info = marked();
      RichTitle title = oneRun(null, null);
      SeriesKey west = SeriesKey.value("Region", "West");
      title.getCells().get(0).getRuns().get(0).setForeground(RunColor.series(west));
      info.setRichTitle(title);
      info.setSeriesColors(key -> new Color(0x112233));
      ResolvedRichTitle before = info.resolveRichTitle();
      assertEquals("#112233", first(before).getColor());
      info.setSeriesColors(key -> new Color(0x445566));
      ResolvedRichTitle after = info.resolveRichTitle();
      assertNotSame(before, after);
      assertEquals("#445566", first(after).getColor());
   }

   @Test
   void aPlainChartIgnoresTheExportFlag() {
      ChartVSAssemblyInfo info = marked();

      for(int w : new int[] { 100, 400, 2000 }) {
         assertEquals(info.getTitleHeight(w), info.getTitleHeight(w, true));
      }

      assertEquals(info.getTitleHeight(), info.getExportTitleHeight());
   }

   @Test
   void theSpokenTitleNeedsAnActiveRichTitle() {
      ChartVSAssemblyInfo info = marked();
      assertNull(info.getSpokenTitle());

      ChartVSAssemblyInfo plain = new ChartVSAssemblyInfo();
      plain.initDefaultFormat();
      plain.setRichTitle(oneRun(null, null));
      assertNull(plain.getSpokenTitle());
   }

   @Test
   void theSpokenTitleIsTheSentence() {
      ChartVSAssemblyInfo info = marked();
      info.setRichTitle(oneRun(null, null));
      assertEquals("Revenue", info.getSpokenTitle());
   }

   @Test
   void theSpokenTitleHonoursTheAltText() {
      ChartVSAssemblyInfo info = marked();
      RichTitle title = oneRun(null, null);
      title.setAltTextValue("Revenue is up");
      info.setRichTitle(title);
      assertEquals("Revenue is up", info.getSpokenTitle());
   }

   @Test
   void theBandIsAtMostAThirdOfTheChart() {
      ChartVSAssemblyInfo info = footnoteChart(LONG_TEXT.repeat(8));
      info.setPixelSize(new Dimension(300, 120));
      info.setPadding(new Insets(4, 10, 6, 12));
      info.getFormat().getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THIN_LINE, StyleConstants.THIN_LINE, StyleConstants.THIN_LINE,
         StyleConstants.THIN_LINE));

      ResolvedFootnote fn = info.getFootnote(300, 120, false);

      assertNotNull(fn, "precondition: a footnote");
      assertEquals(new Insets(5, 11, 7, 13), info.getFootnoteInsets(),
                   "the padding and the borders");
      assertEquals(300 - 11 - 13, fn.getWidth(), "the content width");
      int band = info.getFootnoteBand(300, 120);
      assertEquals(fn.getHeight() + 4, band, "the notes and their gap");
      assertTrue(band <= 120 / 3, "at most a third of the chart: " + band);
      List<ResolvedFootnote.Run> last = fn.getLines().get(fn.getLines().size() - 1).runs();
      assertTrue(last.get(last.size() - 1).text().endsWith("…"), "the cut is marked");
   }

   @Test
   void noBandWhenOffNoInfoHiddenTitleOrUnmarked() {
      ChartVSAssemblyInfo on = footnoteChart("Revenue this month.");
      assertTrue(on.getFootnoteBand(400, 300) > 0, "precondition: a band");
      assertEquals("Revenue: Revenue this month.", on.getFootnote(400, 300, false).getText());

      ChartVSAssemblyInfo off = footnoteChart("Revenue this month.");
      off.getRichTitle().setInfoFootnote(false);
      assertNoBand(off);

      ChartVSAssemblyInfo noInfo = footnoteChart("Revenue this month.");
      noInfo.getRichTitle().getCells().get(0).getRuns().remove(1);
      assertNoBand(noInfo);

      ChartVSAssemblyInfo emptyTip = footnoteChart("Revenue this month.");
      ((SymbolRun) emptyTip.getRichTitle().getCells().get(0).getRuns().get(1))
         .setTooltipValue(null);
      assertNoBand(emptyTip);

      ChartVSAssemblyInfo hidden = footnoteChart("Revenue this month.");
      hidden.setTitleVisibleValue(false);
      assertNoBand(hidden);

      ChartVSAssemblyInfo unmarked = footnoteChart("Revenue this month.");
      unmarked.setVizMark(null);
      assertNoBand(unmarked);
   }

   @Test
   void onlyTheExportContentSizeShrinks() {
      ChartVSAssembly chart = infoChart();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      Dimension before = VSUtil.getContentSize(chart, null, false);
      info.getRichTitle().setInfoFootnote(true);
      int width = info.getLayoutSize().width;
      int band = info.getFootnoteBand(width, info.getLayoutSize().height);
      assertTrue(band > 0, "precondition: a band");
      int closedUp = info.getTitleHeight(width, false) - info.getTitleHeight(width, true);

      Dimension screen = VSUtil.getContentSize(chart, null, false);
      Dimension export = VSUtil.getContentSize(chart, null, true);

      assertEquals(before, screen, "the viewer's plot never changes");
      assertEquals(VSUtil.getContentSize(chart, null), screen);
      assertEquals(screen.width, export.width);
      assertTrue(closedUp > 0, "precondition: the export title is shorter");
      // the shorter title gives room back, the band takes it
      assertEquals(screen.height + closedUp - band, export.height);
   }

   @Test
   void theBandFollowsTheDrawnHeight() {
      ChartVSAssemblyInfo info = footnoteChart(LONG_TEXT.repeat(8));
      assertTrue(info.getFootnoteBand(400, 300) > 120 / 3,
                 "precondition: the full height takes more lines");

      int band = info.getFootnoteBand(400, 120);

      assertTrue(band > 0, "a band in the smaller box");
      assertTrue(band <= 120 / 3, "at most a third of the drawn height: " + band);
   }

   @Test
   void noBandWhenItWouldNotFitBelowTheTitle() {
      ChartVSAssemblyInfo info = footnoteChart("Revenue this month.");
      ResolvedFootnote full = info.getFootnote(400, 300, false);
      assertNotNull(full, "precondition: a band at the full height");
      info.setTitlePadding(new Insets(30, 0, 30, 0), CompositeValue.Type.CSS);
      Insets in = info.getFootnoteInsets();
      int title = info.getTitleHeight(400, true);
      // a third of the box holds the line, the plot keeps no room
      int height = 3 * (full.getLineHeight() + 4);
      assertTrue(height - in.top - in.bottom - title - full.getBand() <= 0,
                 "precondition: nothing is left for the plot");

      assertNull(info.getFootnote(400, height, false));
      assertEquals(0, info.getFootnoteBand(400, height));
   }

   private static void assertNoBand(ChartVSAssemblyInfo info) {
      assertNull(info.getFootnote(400, 300, false));
      assertEquals(0, info.getFootnoteBand(400, 300));
   }

   // a marked chart titled "Revenue" and an info symbol, its footnote on
   private ChartVSAssemblyInfo footnoteChart(String tip) {
      ChartVSAssemblyInfo info = marked();
      info.setTitleVisibleValue(true);
      info.setPixelSize(new Dimension(400, 300));
      RichTitle title = oneRun(null, null);
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setTooltipValue(tip);
      title.getCells().get(0).getRuns().add(symbol);
      title.setInfoFootnote(true);
      info.setRichTitle(title);
      return info;
   }
}
