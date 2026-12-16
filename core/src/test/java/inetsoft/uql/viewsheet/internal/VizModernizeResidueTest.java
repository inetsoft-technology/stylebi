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

import inetsoft.graph.internal.GDefaults;
import inetsoft.report.StyleFont;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.graph.ChartFormatDefaults;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.AxisDescriptor;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.PlotDescriptor;
import inetsoft.uql.viewsheet.graph.TextFormat;
import inetsoft.uql.viewsheet.graph.TitleDescriptor;
import inetsoft.uql.viewsheet.graph.TitlesDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.util.DataSpace;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VizModernizeResidueTest {
   @BeforeEach
   void setUp() throws Exception {
      removeFormatCss();
   }

   @AfterEach
   void reset() throws Exception {
      removeFormatCss();
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   private static void gateOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
   }

   private static void gateOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
   }

   private static void writeFormatCss(String content) throws IOException {
      CSSDictionary.resetDictionaryCache();
      DataSpace.getDataSpace().withOutputStream(
         "portal", "format.css", out -> out.write(content.getBytes(StandardCharsets.UTF_8)));
      CSSDictionary.resetDictionaryCache();
   }

   // reset before deleting, so the dictionary's file listener cannot recreate it
   private static void removeFormatCss() throws Exception {
      CSSDictionary.resetDictionaryCache();
      DataSpace space = DataSpace.getDataSpace();

      if(space.exists("portal", "format.css")) {
         space.delete("portal", "format.css");
      }

      CSSDictionary.resetDictionaryCache();
   }

   /** An empty sheet as a legacy asset loads: nothing marked. */
   private static Viewsheet legacySheet() {
      gateOff();
      return new Viewsheet();
   }

   private static TableVSAssemblyInfo addTable(Viewsheet vs, String name) {
      TableVSAssembly table = new TableVSAssembly(vs, name);
      table.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(table);
      return (TableVSAssemblyInfo) table.getVSAssemblyInfo();
   }

   private static ChartVSAssemblyInfo addChart(Viewsheet vs, String name) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   private static TextVSAssemblyInfo addText(Viewsheet vs, String name) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(text);
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }

   private static VSFormat user(VSAssemblyInfo info, TableDataPath path) {
      VSCompositeFormat fmt = info.getFormatInfo().getFormat(path);

      if(fmt == null) {
         fmt = new VSCompositeFormat();
         info.getFormatInfo().setFormat(path, fmt);
      }

      return fmt.getUserDefinedFormat();
   }

   private static PlotDescriptor plot(ChartVSAssemblyInfo info) {
      return info.getChartDescriptor().getPlotDescriptor();
   }

   private static TextFormat axisUser(ChartVSAssemblyInfo info) {
      return info.getVSChartInfo().getAxisDescriptor().getAxisLabelTextFormat()
         .getUserDefinedFormat();
   }

   /** The axis label font a render of this unmarked chart gives when no author font is set. */
   private static Font classicAxisFont(ChartVSAssemblyInfo info) {
      ChartVSAssemblyInfo probe = (ChartVSAssemblyInfo) info.clone();
      ChartFormatDefaults.fix(probe);
      return probe.getVSChartInfo().getAxisDescriptor().getAxisLabelTextFormat()
         .getDefaultFormat().getFont();
   }

   @Test
   void aTitleBackgroundEqualToTheClassicValueIsDropped() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat title = user(table, VSAssemblyInfo.TITLEPATH);
      title.setBackgroundValue(VSAssemblyInfo.DEFAULT_TITLE_BG);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertFalse(title.isBackgroundValueDefined(),
                  "the classic title band equals what Revert seeds, so it is residue");
   }

   @Test
   void aRealTitleBackgroundSurvives() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat title = user(table, VSAssemblyInfo.TITLEPATH);
      title.setBackgroundValue("0xff0000");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(title.isBackgroundValueDefined());
      assertEquals("0xff0000", title.getBackgroundValue());
   }

   @Test
   void todaysClassicGridlineIsDroppedAnOlderGreyIsKept() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo a = addChart(vs, "ChartA");
      ChartVSAssemblyInfo b = addChart(vs, "ChartB");
      Color grey = new Color(0xd2d2d2);
      plot(a).setXGridColor(new Color(0xeeeeee), CompositeValue.Type.USER);
      plot(b).setXGridColor(grey, CompositeValue.Type.USER);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertFalse(plot(a).chromeValue("xGridColor").hasUserValue(),
                  "today's classic gridline is residue");
      assertTrue(plot(b).chromeValue("xGridColor").hasUserValue(),
                 "an older release's grey is not today's classic value, so it is kept");
      assertEquals(grey, plot(b).chromeValue("xGridColor").get(CompositeValue.Type.USER));
   }

   @Test
   void anAxisFontEqualToItsClassicDefaultIsDropped() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      Font classic = classicAxisFont(chart);
      assertNotNull(classic);
      axisUser(chart).setFont(classic, true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertFalse(axisUser(chart).isFontDefined(),
                  "the axis label default is re-initialised at render, and this equals it");
   }

   @Test
   void anAxisFontIsKeptWhenTheObjectFontIsARealChoice() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      Font classic = classicAxisFont(chart);
      axisUser(chart).setFont(classic, true);
      VSFormat object = user(chart, VSAssemblyInfo.OBJECTPATH);
      object.setFontValue(new StyleFont("Arial", Font.BOLD, 14));

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(object.isFontValueDefined(), "a real object font is not residue");
      assertTrue(axisUser(chart).isFontDefined(),
                 "without its own font the axis would inherit the object's, so it is kept");
      assertEquals(classic, axisUser(chart).getFont());
   }

   @Test
   void aValueOverridingACssValueIsNotResidue() throws Exception {
      writeFormatCss("ChartPlot { line_x_color: #123456; }");
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      plot(chart).setXGridColor(new Color(0xeeeeee), CompositeValue.Type.USER);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(plot(chart).chromeValue("xGridColor").hasUserValue(),
                 "the classic look shows the CSS colour, which this value overrides");
   }

   @Test
   void anExpressionIsNeverResidue() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat title = user(table, VSAssemblyInfo.TITLEPATH);
      title.setForegroundValue("=1");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(title.isForegroundValueDefined());
      assertEquals("=1", title.getForegroundValue());
   }

   @Test
   void tableCellsAreNeverResidue() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      TableDataPath header = new TableDataPath(-1, TableDataPath.HEADER);
      VSFormat cell = user(table, header);
      table.getFormatInfo().getFormat(header).getDefaultFormat().setForegroundValue("0x123456");
      cell.setForegroundValue("0x123456");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(cell.isForegroundValueDefined(),
                 "a cell's classic value comes from the table style at render");
   }

   @Test
   void anObjectFontATitleInheritsIsKept() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat object = user(table, VSAssemblyInfo.OBJECTPATH);
      // the object's own classic font, which the title takes in place of its bold default
      object.setFontValue(VSAssemblyInfo.getDefaultFont(Font.PLAIN, 11));

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(object.isFontValueDefined(),
                 "clearing it would turn the title bold, so it is not residue");
   }

   @Test
   void aTableKeepsItsObjectFontAndAlpha() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat object = user(table, VSAssemblyInfo.OBJECTPATH);
      object.setAlphaValue(100);
      object.setFontValue(VSAssemblyInfo.getDefaultFont(Font.PLAIN, 11));
      // an own title font, so the title no longer reads the object's
      user(table, VSAssemblyInfo.TITLEPATH).setFontValue(new StyleFont("Arial", Font.BOLD, 12));
      TextVSAssemblyInfo text = addText(vs, "Text1");
      VSFormat textObject = user(text, VSAssemblyInfo.OBJECTPATH);
      textObject.setAlphaValue(100);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertFalse(textObject.isAlphaValueDefined(), "elsewhere an opaque alpha is residue");
      assertTrue(object.isAlphaValueDefined(), "without it cells defer to the table style");
      assertTrue(object.isFontValueDefined(), "without it cells defer to the table style");
   }

   @Test
   void aPaddingIsComparedWithTheCssPadding() throws Exception {
      writeFormatCss("Chart { padding: 5px; }");
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo other = addChart(vs, "ChartA");
      other.setPadding(new Insets(20, 20, 20, 20));
      other.setUserPadding(true);
      ChartVSAssemblyInfo same = addChart(vs, "ChartB");
      same.setPadding(new Insets(5, 5, 5, 5));
      same.setUserPadding(true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(other.isUserPadding(), "the classic padding is the CSS one, which this overrides");
      assertEquals(new Insets(20, 20, 20, 20), other.getPadding());
      assertFalse(same.isUserPadding(), "equal to the CSS padding, so residue");
   }

   @Test
   void aRangeSliderPaddingIsNeverResidue() throws Exception {
      writeFormatCss("RangeSlider { padding: 5px; }");
      Viewsheet vs = legacySheet();
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "RangeSlider1");
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.initDefaultFormat();
      vs.addAssembly(slider);
      info.setPadding(new Insets(5, 5, 5, 5));
      info.setUserPadding(true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(info.isUserPadding(), "an unmarked slider draws only a padding its author set");
   }

   // a file saved before the flag existed carries a padding with no userPadding
   @Test
   void anOldFilesPaddingSurvivesModernizeAndRevert() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      chart.setPadding(new Insets(46, 10, 10, 10));
      assertFalse(chart.isUserPadding(), "premise: no flag");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_LIGHT, chart.getVizMark());
      assertEquals(new Insets(46, 10, 10, 10), chart.getPadding());
      assertTrue(chart.isUserPadding());

      VizModernizeUtil.revert(vs);

      assertNull(chart.getVizMark());
      assertEquals(new Insets(46, 10, 10, 10), chart.getPadding());
   }

   @Test
   void theOptionsSwitchAlsoKeepsAnOldFilesPadding() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      chart.setPadding(new Insets(46, 10, 10, 10));

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);

      assertEquals(new Insets(46, 10, 10, 10), chart.getPadding());
   }

   @Test
   void anUnflaggedClassicDefaultPaddingTakesTheDensityInset() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      assertEquals(new Insets(10, 10, 10, 10), chart.getPadding(), "premise: the classic inset");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VSDensityDefaults.chartPadding(VizContext.of(chart)), chart.getPadding());
      assertFalse(chart.isUserPadding());
      assertEquals(VSDensityDefaults.tablePadding(VizContext.of(table)), table.getPadding());
      assertFalse(table.isUserPadding());
   }

   @Test
   void anUnflaggedSliderPaddingTheClassicLookNeverDrewTakesTheDensityInset() {
      Viewsheet vs = legacySheet();
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "RangeSlider1");
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.initDefaultFormat();
      vs.addAssembly(slider);
      info.setPadding(new Insets(7, 8, 9, 10));
      assertEquals(new Insets(0, 0, 0, 0), info.getBodyPadding(), "premise: never drawn");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VSDensityDefaults.tablePadding(VizContext.of(info)), info.getPadding());
      assertFalse(info.isUserPadding());
   }

   @Test
   void aDataLabelColourEqualToTheClassicOneIsKept() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      ChartVSAssemblyInfo probe = (ChartVSAssemblyInfo) chart.clone();
      ChartFormatDefaults.fix(probe);
      assertEquals(GDefaults.DEFAULT_TEXT_COLOR, plot(probe).getTextFormat().getColor(),
                   "guards a pass on a value that is not the classic one");
      TextFormat label = plot(chart).getTextFormat().getUserDefinedFormat();
      label.setColor(GDefaults.DEFAULT_TEXT_COLOR, true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(label.isColorDefined(), "a set colour turns off the automatic contrast colour");
   }

   @Test
   void aTableObjectBorderColourEqualToTheClassicOneIsKept() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      BorderColors classic = table.getFormat().getDefaultFormat().getBorderColorsValue();
      assertNotNull(classic);
      VSFormat object = user(table, VSAssemblyInfo.OBJECTPATH);
      object.setBorderColorsValue(classic);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(object.isBorderColorsValueDefined(),
                 "cells read whether the object border colour is set");
   }

   @Test
   void theOptionsSwitchAlsoDropsResidue() {
      Viewsheet vs = legacySheet();
      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat title = user(table, VSAssemblyInfo.TITLEPATH);
      title.setBackgroundValue(VSAssemblyInfo.DEFAULT_TITLE_BG);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);

      assertEquals(VizMark.MODERN_LIGHT, table.getVizMark());
      assertFalse(title.isBackgroundValueDefined());
   }

   @Test
   void revertAndADarkFlipDoNotRunResidue() {
      gateOn();
      Viewsheet reverted = new Viewsheet();
      VSFormat revertedTitle = user(addTable(reverted, "Table1"), VSAssemblyInfo.TITLEPATH);
      revertedTitle.setBackgroundValue(VSAssemblyInfo.DEFAULT_TITLE_BG);
      Viewsheet flipped = new Viewsheet();
      TableVSAssemblyInfo flippedTable = addTable(flipped, "Table1");
      VSFormat flippedTitle = user(flippedTable, VSAssemblyInfo.TITLEPATH);
      flippedTitle.setBackgroundValue(VSAssemblyInfo.DEFAULT_TITLE_BG);
      assertEquals(VizMark.MODERN_LIGHT, flippedTable.getVizMark());

      VizModernizeUtil.revert(reverted);
      VizModernizeUtil.applyMark(flipped, VizMark.MODERN_DARK);

      assertTrue(revertedTitle.isBackgroundValueDefined(), "Revert keeps every author value");
      assertTrue(flippedTitle.isBackgroundValueDefined(), "so does a light-to-dark flip");
   }

   @Test
   void aClassicSimulationLeavesTheRuntimeAxesItSharesAlone() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      plot(chart).setXGridColor(new Color(0xeeeeee), CompositeValue.Type.USER);
      // a runtime axis is shared by a clone, and the render's CSS pass resets its gap
      AxisDescriptor runtime = new AxisDescriptor();
      runtime.setLabelGap(7, CompositeValue.Type.CSS);
      chart.getVSChartInfo().setRTAxisDescriptor(runtime);

      assertEquals(1, VizModernizeUtil.clearResidue(chart));

      assertSame(runtime, chart.getVSChartInfo().getRTAxisDescriptor());
      assertEquals(7, runtime.getLabelGap());
   }

   @Test
   void anOldFilesLineOffIsNotResidue() throws Exception {
      Viewsheet saved = legacySheet();
      ChartVSAssemblyInfo source = addChart(saved, "Chart1");
      bindBar(source);
      stateAxis(source).setLineVisible(false);
      String xml = xml(source);
      String old = xml.replaceAll("\\s+userLineVisible=\"[a-z]*\"", "");
      assertNotEquals(xml, old, "premise: the line wrote its flag");

      Viewsheet vs = legacySheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().parseXML(
         Tool.parseXML(new StringReader(old)).getDocumentElement());
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      assertNull(info.getVizMark(), "premise: a classic chart");
      assertTrue(stateAxis(info).isUserLineVisible(), "premise: the parse took the off as set");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_LIGHT, info.getVizMark());
      assertFalse(stateAxis(info).isLineVisible());
      assertTrue(stateAxis(info).isUserLineVisible());
   }

   @Test
   void aShownTitleOnAClassicChartStaysShown() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      TitleDescriptor x = xTitle(chart);
      x.setVisible(true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(x.hasVisibleUserValue(), "the author's show is kept");
      assertTrue(x.isVisible(), "over the modern bar's hidden default");
   }

   @Test
   void everyTitleAnUntouchedClassicChartShowsStaysShown() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);

      for(TitleDescriptor title : axisTitles(chart)) {
         assertTrue(title.isVisible(), "premise: the classic chart shows it");
         assertFalse(title.hasVisibleUserValue(), "premise: untouched");
      }

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_LIGHT, chart.getVizMark());

      for(TitleDescriptor title : axisTitles(chart)) {
         assertTrue(title.hasVisibleUserValue(), "kept as the author's");
         assertTrue(title.isVisible());
         assertEquals(Boolean.FALSE, title.chromeValue("visible").get(CompositeValue.Type.DEFAULT),
                      "premise: the modern bar's seed ran");
      }
   }

   @Test
   void aTitleTheFormatCssShowsOrHidesFollowsIt() throws Exception {
      writeFormatCss("ChartAxisTitle[axis=x] { visibility: visible; }\n" +
                     "ChartAxisTitle[axis=y] { visibility: hidden; }");
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      TitleDescriptor x = xTitle(chart);
      TitleDescriptor y = yTitle(chart);

      gateOn();
      VizModernizeUtil.modernize(vs);
      // the modern render's CSS pass
      ChartFormatDefaults.fix(chart);

      assertFalse(x.hasVisibleUserValue(), "the format.css shows it, and still decides");
      assertTrue(x.isVisible());
      assertFalse(y.hasVisibleUserValue(), "the classic chart hid it");
      assertFalse(y.isVisible());
   }

   @Test
   void aScriptsRuntimeTitleCopyKeepsWhatTheClassicChartShows() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      ChartDescriptor rdesc = (ChartDescriptor) chart.getChartDescriptor().clone();
      TitleDescriptor rx = rdesc.getTitlesDescriptor().getXTitleDescriptor();
      TitleDescriptor ry = rdesc.getTitlesDescriptor().getYTitleDescriptor();
      // a script hid it
      ry.setVisible(false);
      chart.setRTChartDescriptor(rdesc);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(rx.isVisible(), "the render prefers the runtime copy");
      assertTrue(rx.hasVisibleUserValue());
      assertFalse(ry.isVisible(), "the script's hide stays");
   }

   @Test
   void aKeptTitleSurvivesALaterTypeChange() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      gateOn();
      VizModernizeUtil.modernize(vs);

      chart.getVSChartInfo().setChartType(GraphTypes.CHART_LINE);
      chart.reseedIfResolvedTypeChanged();

      assertEquals(GraphTypes.CHART_LINE, chart.getSeededType().type(), "premise: the re-seed ran");
      assertTrue(xTitle(chart).isVisible(), "the author's show wins");
   }

   @Test
   void theOptionsSwitchAlsoKeepsShownTitlesAndTheAuthorsLine() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      AxisDescriptor value = valueAxis(chart);
      value.setAuthorLineVisible(false);
      value.setAuthorLineVisible(true);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);

      assertEquals(VizMark.MODERN_LIGHT, chart.getVizMark());
      assertTrue(xTitle(chart).isVisible());
      assertTrue(yTitle(chart).isVisible());
      assertTrue(value.isLineVisible());
      assertTrue(value.isUserLineVisible());
   }

   @Test
   void theResetCopyOfAClassicChartStillHidesTitlesAndTheAuthorsLine() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      xTitle(chart).setVisible(true);
      AxisDescriptor value = valueAxis(chart);
      value.setAuthorLineVisible(true);

      gateOn();
      VizModernizeUtil.resetToModern(vs);

      assertEquals(VizMark.MODERN_LIGHT, chart.getVizMark());

      for(TitleDescriptor title : axisTitles(chart)) {
         assertFalse(title.hasVisibleUserValue());
         assertFalse(title.isVisible());
      }

      assertFalse(value.isUserLineVisible());
      assertFalse(value.isLineVisible());
   }

   @Test
   void keepThenRevertResolvesLikeTheClassicChart() {
      Viewsheet reverted = keptSheet();
      gateOn();
      VizModernizeUtil.modernize(reverted);
      ChartVSAssemblyInfo chart =
         (ChartVSAssemblyInfo) ((VSAssembly) reverted.getAssembly("Chart1")).getVSAssemblyInfo();
      assertTrue(xTitle(chart).isVisible(), "premise: Keep kept the title");
      VizModernizeUtil.revert(reverted);
      Viewsheet untouched = keptSheet();

      assertNull(chart.getVizMark());

      for(TitleDescriptor title : axisTitles(chart)) {
         assertTrue(title.isVisible());
      }

      assertTrue(valueAxis(chart).isLineVisible());
      assertResolvesAlike(((VSAssembly) untouched.getAssembly("Chart1")).getVSAssemblyInfo(),
                          chart);
   }

   @Test
   void aKeptTitleIsSavedAsAShowThatAnyBuildReads() throws Exception {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      gateOn();
      VizModernizeUtil.modernize(vs);
      VizModernizeUtil.revert(vs);

      String xml = xml(chart);
      assertTrue(xml.matches("(?s).*<XTitleDescriptor>\\s*<titleDescriptor visible=\"true\".*"),
                 "a reverted file writes the bare show");

      Viewsheet loaded = legacySheet();
      ChartVSAssembly copy = new ChartVSAssembly(loaded, "Chart1");
      copy.getVSAssemblyInfo().parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      TitleDescriptor x = xTitle(copy.getChartInfo());
      assertTrue(x.hasVisibleUserValue());
      assertTrue(x.isVisible());
   }

   @Test
   void onlyLeavingTheClassicLookKeepsTitles() {
      Viewsheet classic = legacySheet();
      ChartVSAssemblyInfo plain = addChart(classic, "Chart1");
      bindBar(plain);
      gateOn();
      Viewsheet marked = new Viewsheet();
      ChartVSAssemblyInfo dark = addChart(marked, "Chart1");
      bindBar(dark);
      dark.reseedIfResolvedTypeChanged();
      Viewsheet reverting = new Viewsheet();
      ChartVSAssemblyInfo reverted = addChart(reverting, "Chart1");
      bindBar(reverted);
      reverted.reseedIfResolvedTypeChanged();
      assertFalse(xTitle(dark).isVisible(), "premise: the modern bar hid it");

      VizModernizeUtil.reseed(classic);
      VizModernizeUtil.applyMark(marked, VizMark.MODERN_DARK);
      VizModernizeUtil.revert(reverting);

      assertNull(plain.getVizMark(), "premise: a re-seed keeps the classic look");
      assertEquals(VizMark.MODERN_DARK, dark.getVizMark());
      assertNull(reverted.getVizMark());

      for(TitleDescriptor title : axisTitles(plain)) {
         assertFalse(title.hasVisibleUserValue(), "a classic re-seed writes no show");
         assertTrue(title.isVisible());
      }

      for(TitleDescriptor title : axisTitles(dark)) {
         assertFalse(title.hasVisibleUserValue(), "a light-to-dark flip writes no show");
         assertFalse(title.isVisible());
      }

      for(TitleDescriptor title : axisTitles(reverted)) {
         assertFalse(title.hasVisibleUserValue(), "Revert writes no show");
         assertTrue(title.isVisible());
      }
   }

   @Test
   void aHiddenTitleOnAClassicChartIsKept() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      TitleDescriptor x = xTitle(chart);
      x.setVisible(false);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(x.hasVisibleUserValue());
      assertFalse(x.isVisible());
   }

   @Test
   void aValueLineTheAuthorShowedStaysShown() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      AxisDescriptor axis = chart.getVSChartInfo().getAxisDescriptor();
      AxisDescriptor value = valueAxis(chart);
      axis.setAuthorLineVisible(true);
      // as the axis dialog writes an off, then an on
      value.setAuthorLineVisible(false);
      value.setAuthorLineVisible(true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      for(AxisDescriptor line : new AxisDescriptor[] { axis, value }) {
         assertTrue(line.isUserLineVisible(), "the author's on is kept");
         assertTrue(line.isLineVisible(), "over the modern bar's seed");
      }
   }

   @Test
   void anUntouchedClassicValueLineTakesTheModernSeed() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      AxisDescriptor axis = chart.getVSChartInfo().getAxisDescriptor();
      AxisDescriptor value = valueAxis(chart);
      assertTrue(value.isLineVisible(), "premise: the classic chart draws it");

      gateOn();
      VizModernizeUtil.modernize(vs);

      for(AxisDescriptor line : new AxisDescriptor[] { axis, value }) {
         assertFalse(line.isUserLineVisible());
         assertFalse(line.isLineVisible(), "the modern bar drops it");
      }
   }

   @Test
   void modernizeThenRevertResolvesLikeNeverModernized() {
      Viewsheet reverted = residueSheet();
      gateOn();
      VizModernizeUtil.modernize(reverted);
      VizModernizeUtil.revert(reverted);
      Viewsheet untouched = residueSheet();

      VSFormat title = ((VSAssembly) reverted.getAssembly("Table1")).getVSAssemblyInfo()
         .getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat();
      assertFalse(title.isBackgroundValueDefined(), "guards a pass with no residue cleared");
      assertFalse(plot((ChartVSAssemblyInfo) ((VSAssembly) reverted.getAssembly("Chart1"))
         .getVSAssemblyInfo()).chromeValue("xGridColor").hasUserValue());
      assertFalse(((VSAssembly) reverted.getAssembly("Text1")).getVSAssemblyInfo().getFormatInfo()
         .getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat().isAlphaValueDefined(),
                  "an object-level match is cleared too");

      assertResolvesAlike(untouched.getVSAssemblyInfo(), reverted.getVSAssemblyInfo());

      for(String name : new String[] { "Table1", "Chart1", "Text1" }) {
         assertResolvesAlike(((VSAssembly) untouched.getAssembly(name)).getVSAssemblyInfo(),
                             ((VSAssembly) reverted.getAssembly(name)).getVSAssemblyInfo());
      }
   }

   /**
    * A legacy sheet whose author values mix residue, object-level residue other formats inherit,
    * and real choices.
    */
   private static Viewsheet residueSheet() {
      Viewsheet vs = legacySheet();
      Font objectFont = VSAssemblyInfo.getDefaultFont(Font.PLAIN, 11);

      TableVSAssemblyInfo table = addTable(vs, "Table1");
      VSFormat tableObject = user(table, VSAssemblyInfo.OBJECTPATH);
      tableObject.setFontValue(objectFont);
      tableObject.setAlphaValue(100);
      VSFormat tableTitle = user(table, VSAssemblyInfo.TITLEPATH);
      tableTitle.setBackgroundValue(VSAssemblyInfo.DEFAULT_TITLE_BG);
      tableTitle.setForegroundValue("0xff0000");

      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      Font axisFont = classicAxisFont(chart);
      VSFormat chartObject = user(chart, VSAssemblyInfo.OBJECTPATH);
      chartObject.setFontValue(objectFont);
      chartObject.setBackgroundValue(
         chart.getFormat().getDefaultFormat().getBackgroundValue());
      plot(chart).setXGridColor(new Color(0xeeeeee), CompositeValue.Type.USER);
      plot(chart).setYGridColor(new Color(0xd2d2d2), CompositeValue.Type.USER);
      axisUser(chart).setFont(axisFont, true);

      TextVSAssemblyInfo text = addText(vs, "Text1");
      VSFormat textObject = user(text, VSAssemblyInfo.OBJECTPATH);
      textObject.setAlphaValue(100);
      textObject.setForegroundValue(
         text.getFormat().getDefaultFormat().getForegroundValue());
      return vs;
   }

   /** Every slot of the untouched info resolves alike on both, chart text as a render sets it. */
   private static void assertResolvesAlike(VSAssemblyInfo untouched, VSAssemblyInfo reverted) {
      VSAssemblyInfo a = rendered(untouched);
      VSAssemblyInfo b = rendered(reverted);

      for(ChromeSlot slot : untouched.chromeSlots()) {
         assertEquals(slot.resolvedValue(a), slot.resolvedValue(b),
                      untouched.getName() + " " + slot.key());
      }
   }

   private static VSAssemblyInfo rendered(VSAssemblyInfo info) {
      VSAssemblyInfo copy = info.clone();

      if(copy instanceof ChartVSAssemblyInfo chart) {
         ChartFormatDefaults.fix(chart);
      }

      return copy;
   }

   // a state-by-measure bar
   private static void bindBar(ChartVSAssemblyInfo chart) {
      VSChartDimensionRef state = new VSChartDimensionRef(new AttributeRef(null, "state"));
      state.setDataType(XSchema.STRING);
      state.setGroupColumnValue("state");
      VSChartAggregateRef v = new VSChartAggregateRef();
      v.setDataRef(new AttributeRef(null, "v"));
      v.setColumnValue("v");
      v.setFormula(AggregateFormula.SUM);
      chart.getVSChartInfo().addXField(state);
      chart.getVSChartInfo().addYField(v);
      chart.getVSChartInfo().setChartType(GraphTypes.CHART_BAR);
   }

   private static AxisDescriptor stateAxis(ChartVSAssemblyInfo chart) {
      return chart.getVSChartInfo().getXField(0).getAxisDescriptor();
   }

   private static TitleDescriptor xTitle(ChartVSAssemblyInfo chart) {
      return chart.getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor();
   }

   private static TitleDescriptor yTitle(ChartVSAssemblyInfo chart) {
      return chart.getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor();
   }

   private static List<TitleDescriptor> axisTitles(ChartVSAssemblyInfo chart) {
      TitlesDescriptor titles = chart.getChartDescriptor().getTitlesDescriptor();
      return List.of(titles.getXTitleDescriptor(), titles.getX2TitleDescriptor(),
                     titles.getYTitleDescriptor(), titles.getY2TitleDescriptor());
   }

   // the measure's own axis, which Axis Properties on the value axis writes
   private static AxisDescriptor valueAxis(ChartVSAssemblyInfo chart) {
      return chart.getVSChartInfo().getYField(0).getAxisDescriptor();
   }

   /** A legacy bar whose author showed its x title and turned its value line off and on. */
   private static Viewsheet keptSheet() {
      Viewsheet vs = legacySheet();
      ChartVSAssemblyInfo chart = addChart(vs, "Chart1");
      bindBar(chart);
      xTitle(chart).setVisible(true);
      valueAxis(chart).setAuthorLineVisible(false);
      valueAxis(chart).setAuthorLineVisible(true);
      return vs;
   }

   private static String xml(VSAssemblyInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();
      return buf.toString();
   }
}
