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
package inetsoft.report.composition.execution;

import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.util.script.ScriptException;
import inetsoft.web.binding.handler.RichTitleSeriesSync;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.title;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The comparison runs that the dialog adds, from their expressions to what the title draws.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ChartDateComparisonPresetTest {
   @BeforeEach
   void setUp() {
      fixture.setUp();
      ThreadContext.setLocale(Locale.US);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setLocale(null);
      Tool.getUserMessage();
      fixture.tearDown();
   }

   @ParameterizedTest
   @ValueSource(ints = { DateComparisonInfo.VALUE, DateComparisonInfo.CHANGE,
                         DateComparisonInfo.PERCENT, DateComparisonInfo.CHANGE_VALUE,
                         DateComparisonInfo.PERCENT_VALUE })
   void theRunsShowTheSameUnderEveryOption(int option) throws Exception {
      open(dc(option), SUM);
      addPresets(CHART, SUM);
      assertEquals("vs Q2 | up +510 | up +102.0%", view(CHART));
   }

   @Test
   void aFallHasADownArrowAndTheOtherColour() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM, AVERAGE);
      addPresets(CHART, AVERAGE);
      assertEquals("vs Q2 | down -82 | down -49.5%", view(CHART));
      RunContent fall = content(CHART).get("change");

      addPresets(CHART, SUM);
      view(CHART);
      RunContent rise = content(CHART).get("change");
      assertNotNull(rise.getFill());
      assertNotEquals(rise.getFill(), fall.getFill());
      assertNotEquals(rise.getColor(), fall.getColor());
   }

   @Test
   void theRunsHideWhenTheComparisonIsRemovedAndComeBack() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM);
      addPresets(CHART, SUM);
      view(CHART);

      setComparison(null);
      assertEquals("", view(CHART));
      assertNotNull(box.getVGraphPair(CHART).getRealSizeVGraph(), "the chart is drawn");

      setComparison(dc(DateComparisonInfo.CHANGE));
      assertEquals("vs Q2 | up +510 | up +102.0%", view(CHART));
   }

   // the settings are there, but the chart has no date to compare
   @Test
   void theRunsHideWhenTheComparisonIsNotApplied() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM);
      addPresets(CHART, SUM);
      info(CHART).getVSChartInfo().removeXField(0);
      info(CHART).getVSChartInfo().addXField(dimension("Region"));
      info(CHART).clearRuntimeDateComparisonRefs();
      assertEquals("", view(CHART));
      assertNotNull(DateComparisonUtil.getDateComparison(info(CHART), fixture.sheet().vs()),
                    "premise: valid settings");
   }

   // the second quarter of 2019 has no orders
   @Test
   void onlyTheLabelStaysWithNothingInTheComparedPeriod() throws Exception {
      open(standard("Q-all-gM", "2019-08-17", false, true, DateComparisonInfo.CHANGE, 1), SUM);
      addPresets(CHART, SUM);
      assertEquals("vs Q2", view(CHART));
   }

   // the orders of October 2020 add up to zero
   @Test
   void noPercentFromZero() throws Exception {
      open(custom(DateComparisonInfo.CHANGE, "2020-10-01..2020-10-31", "2021-01-01..2021-01-31"),
           SUM);
      addPresets(CHART, SUM);
      assertEquals("vs Oct 1, 2020 – Oct 31, 2020 | up +310", view(CHART));
   }

   // the call then fails as any other title expression with an error does
   @ParameterizedTest
   @ValueSource(strings = { "var dateComparison = 6;", "this.dateComparison = 6;" })
   void aScriptsOwnValueOfThatNameFailsOnlyItsChart(String script) throws Exception {
      DateComparisonInfo dc = dc(DateComparisonInfo.CHANGE);
      open(dc, SUM);
      fixture.addChart("Chart2", dc, XConstants.MONTH_DATE_GROUP, SUM);
      addPresets(CHART, SUM);
      addPresets("Chart2", SUM);
      info(CHART).setScript(script);
      info(CHART).setScriptEnabled(true);

      ScriptException error = assertThrows(ScriptException.class, () -> view(CHART));
      assertTrue(error.getMessage().contains("dateComparison.label is not a function"),
                 error::getMessage);
      assertEquals("vs Q2 | up +510 | up +102.0%", view("Chart2"));
   }

   @Test
   void aTitlesWriteStaysInItsChart() throws Exception {
      DateComparisonInfo dc = dc(DateComparisonInfo.CHANGE);
      open(dc, SUM);
      fixture.addChart("Chart2", dc, XConstants.MONTH_DATE_GROUP, SUM);
      info(CHART).setRichTitle(title(new TextRun("r1", "=this.dateComparison = 6")));
      addPresets("Chart2", SUM);
      box.executeView(CHART, true);
      assertEquals(6, ((Number) box.getScope().execute("dateComparison", CHART)).intValue());
      assertEquals("vs Q2 | up +510 | up +102.0%", view("Chart2"));
   }

   @Test
   void aSharedComparisonShowsItsSettings() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), AVERAGE);
      ChartVSAssembly sharer = fixture.addChart("Chart2", null, XConstants.MONTH_DATE_GROUP, SUM);
      sharer.getChartInfo().setComparisonShareFrom(CHART);
      addPresets("Chart2", SUM);
      assertEquals("vs Q2 | up +510 | up +102.0%", view("Chart2"));

      setComparison(standard("M-all-gD", "2021-08-17", true, true, DateComparisonInfo.CHANGE, 1));
      box.resetDataMap("Chart2");
      assertEquals("vs Jul to date | up +320 | up +106.7%", view("Chart2"));

      setComparison(null);
      box.resetDataMap("Chart2");
      assertEquals("", view("Chart2"));
   }

   @Test
   void aCopyReadsItsOwnComparison() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM);
      addPresets(CHART, SUM);
      view(CHART);
      ChartVSAssembly copy = (ChartVSAssembly) fixture.chart().copyAssembly("Chart2");
      fixture.sheet().vs().addAssembly(copy);
      copy.getChartInfo().setDateComparisonInfo(
         standard("M-all-gD", "2021-08-17", true, true, DateComparisonInfo.CHANGE, 1));

      assertEquals("vs Jul to date | up +320 | up +106.7%", view("Chart2"));
      assertEquals("vs Q2 | up +510 | up +102.0%", view(CHART));
   }

   // what undo restores and a save writes
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aRestoredChartShowsTheSame(boolean saved) throws Exception {
      DateComparisonInfo dc = dc(DateComparisonInfo.CHANGE);
      // only the authored settings are saved
      ((StandardPeriods) dc.getPeriods()).setPreCountValue("1");
      ((StandardPeriods) dc.getPeriods()).setDateLevelValue(XConstants.QUARTER_DATE_GROUP + "");
      dc.getInterval().setLevelValue(DateComparisonInfo.ALL + "");
      dc.getInterval().setGranularityValue(DateComparisonInfo.MONTH + "");
      open(dc, SUM);
      addPresets(CHART, SUM);
      view(CHART);
      ChartVSAssembly before = fixture.chart();
      ChartVSAssembly restored;

      if(saved) {
         restored = new ChartVSAssembly(fixture.sheet().vs(), CHART);
         restored.parseXML(Tool.parseXML(new java.io.StringReader(xml(before)))
                              .getDocumentElement());
      }
      else {
         restored = (ChartVSAssembly) before.clone();
      }

      before.getChartInfo().setRichTitle(null);
      before.getChartInfo().setDateComparisonInfo(null);
      fixture.sheet().vs().removeAssembly(CHART);
      fixture.sheet().vs().addAssembly(restored);
      box.resetDataMap(CHART);
      assertEquals("vs Q2 | up +510 | up +102.0%", view(CHART));
   }

   // the new names are parts of the calls, which a plain replacement would change
   @ParameterizedTest
   @CsvSource({ "Chart1, Revenue", "Amount, Total", "date, day", "Sum, Plus" })
   void aRenamedAssemblyLeavesTheRunsWorking(String oname, String nname) throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM);
      RichTitle title = addPresets(CHART, SUM);
      Viewsheet vs = fixture.sheet().vs();
      ((TextRun) title.getRun("label")).setValue("=Chart1.dateComparison.label()");

      if(!vs.containsAssembly(oname)) {
         vs.addAssembly(new TextVSAssembly(vs, oname));
      }

      assertTrue(vs.renameAssembly(oname, nname));
      String chart = CHART.equals(oname) ? nname : CHART;
      assertEquals("vs Q2 | up +510 | up +102.0%", view(chart));
      assertEquals("=" + chart + ".dateComparison.label()",
                   ((TextRun) title.getRun("label")).getValue().getDValue());
   }

   @Test
   void theRunsFollowAChangedAggregate() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM);
      RichTitle title = addPresets(CHART, SUM);
      view(CHART);
      ChartVSAssemblyInfo info = fixture.chart().getChartInfo();
      ChartVSAssemblyInfo old = (ChartVSAssemblyInfo) info.clone();
      ((VSChartAggregateRef) info.getVSChartInfo().getYField(0)).setFormulaValue("Average");

      RichTitleSeriesSync.sync(old, info);
      box.resetDataMap(CHART);
      assertEquals("vs Q2 | down -82 | down -49.5%", view(CHART));
      assertEquals(DateComparisonExpressions.changeValue(AVERAGE),
                   ((TextRun) title.getRun("change")).getValue().getDValue());
   }

   @Test
   void onlyTheLabelStaysWithoutItsMeasure() throws Exception {
      open(dc(DateComparisonInfo.CHANGE), SUM, AVERAGE);
      addPresets(CHART, SUM);
      view(CHART);
      ChartVSAssemblyInfo info = fixture.chart().getChartInfo();
      ChartVSAssemblyInfo old = (ChartVSAssemblyInfo) info.clone();
      info.getVSChartInfo().removeYField(0);

      RichTitleSeriesSync.sync(old, info);
      box.resetDataMap(CHART);
      assertEquals("vs Q2", view(CHART));
      assertNotNull(box.getVGraphPair(CHART).getRealSizeVGraph(), "the chart is drawn");
   }

   @Test
   void theLabelIsTheViewersAndTheStoredTitleIsNobodys() throws Exception {
      open(custom(DateComparisonInfo.CHANGE, "2020-08-01..2020-08-17", "2021-08-01..2021-08-17"),
           SUM);
      addPresets(CHART, SUM);
      String stored = xml(fixture.chart());
      assertTrue(view(CHART).startsWith("vs Aug 1, 2020 – Aug 17, 2020 | "));

      ThreadContext.setLocale(Locale.FRANCE);
      assertTrue(view(CHART).startsWith("vs ao\u00fbt 1, 2020 "));
      assertEquals(titleOf(stored), titleOf(xml(fixture.chart())));
   }

   private static String titleOf(String xml) {
      return xml.substring(xml.indexOf("<richTitle"), xml.indexOf("</richTitle>"));
   }

   private static String xml(ChartVSAssembly chart) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      chart.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   private static DateComparisonInfo dc(int option) {
      return standard("Q-all-gM", "2021-08-17", false, true, option, 1);
   }

   private void open(DateComparisonInfo dc, String... measures) throws Exception {
      box = fixture.open(dc, XConstants.MONTH_DATE_GROUP, measures);
   }

   private void setComparison(DateComparisonInfo dc) {
      fixture.chart().getChartInfo().setDateComparisonInfo(dc);
      box.resetDataMap(CHART);
   }

   // as the menu of the dialog adds them
   private RichTitle addPresets(String chart, String measure) {
      TextRun label = new TextRun("label", DateComparisonExpressions.labelValue());
      label.setHideWhenEmpty(true);
      RichTitle title = title(
         label, badge("change", DateComparisonExpressions.changeValue(measure), "#,##0"),
         badge("percent", DateComparisonExpressions.percentChangeValue(measure), "#,##0.0%"));
      ChartVSAssemblyInfo info = info(chart);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise");
      return title;
   }

   private static BadgeRun badge(String id, String value, String format) {
      BadgeRun badge = new BadgeRun(id, value);
      badge.setHideWhenEmpty(true);
      badge.setLeading(SymbolShape.AUTO);
      badge.setSigned(true);
      badge.setPolarity(Polarity.HIGHER_BETTER);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      badge.setFormat(new XFormatInfo("DecimalFormat", format));
      return badge;
   }

   private ChartVSAssemblyInfo info(String chart) {
      return ((ChartVSAssembly) fixture.sheet().vs().getAssembly(chart)).getChartInfo();
   }

   // the runs that are drawn, a badge with its arrow
   private String view(String chart) throws Exception {
      box.executeView(chart, true);
      box.getVGraphPair(chart);
      List<String> texts = new ArrayList<>();

      for(TitleRun run : info(chart).getRichTitle().getRuns()) {
         RunContent content = content(chart).get(run.getId());

         if(content != null) {
            SymbolShape shape = content.getShape();
            texts.add((shape == null ? "" : arrow(shape) + " ") + content.getText());
         }
      }

      return String.join(" | ", texts);
   }

   private static String arrow(SymbolShape shape) {
      String name = shape.getName().toLowerCase();
      return name.contains("up") ? "up" : name.contains("down") ? "down" : name;
   }

   private Map<String, RunContent> content(String chart) {
      ChartVSAssemblyInfo info = info(chart);
      assertNotNull(info.resolveRichTitle(1000, false), "the title resolves");
      return RichTitleResolver.content(
         info.getRuntimeRichTitle(),
         info.getFormatInfo().getFormat(ChartVSAssemblyInfo.TITLEPATH, false), false,
         info.getSeriesColors(), info.getKeyEntries(), false, info.getRunTranslator());
   }

   private final PeriodChartFixture fixture = new PeriodChartFixture();
   private ViewsheetSandbox box;
}
