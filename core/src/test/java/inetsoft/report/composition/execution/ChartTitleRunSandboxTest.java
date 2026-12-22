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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.script.viewsheet.ChartVSAScriptable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

/**
 * When the sandbox and the plot apply and drop what scripts wrote to a rich title, and match its
 * rules again.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunSandboxTest {
   @BeforeEach
   void setUp() {
      chart.use(all());
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   // looking up a run or a cell edits no binding, so it takes no snapshot of it
   @Test
   void aLookupOfARunOrACellIsNotGuardedAsAWrite() throws Exception {
      chart.view();
      Object data = chart.box().getData(CHART);
      VSAggregateRef ref = (VSAggregateRef) chart.info().getVSChartInfo().getYFields()[0];
      String formula = ref.getFormulaValue();
      ChartVSAScriptable script =
         (ChartVSAScriptable) chart.box().getScope().getVSAScriptable(CHART);

      for(String name : new String[] { "titleRun", "titleCell" }) {
         script.guardCall(name, () -> {
            ref.setFormulaValue("Max");
            return null;
         });
         assertSame(data, dataOf(ref, formula), name);
      }

      script.guardCall("setHyperlink", () -> {
         ref.setFormulaValue("Max");
         return null;
      });
      assertNotSame(data, dataOf(ref, formula), "premise: other calls are guarded");
   }

   // the chart's data once the formula is back, as the cached data is keyed by the binding
   private Object dataOf(VSAggregateRef ref, String formula) throws Exception {
      ref.setFormulaValue(formula);
      return chart.box().getData(CHART);
   }

   @Test
   void titleWritesKeepTheCachedDataAndPlot() throws Exception {
      chart.view();
      Object data = chart.box().getData(CHART);
      VGraphPair plot = chart.box().getVGraphPair(CHART, true, null);

      chart.eval("titleRun('label').value = 'x'; titleCell(0, 0).maxLines = 1;" +
                    "titleAltText = 'Said'; title = 'Sales';");

      assertEquals("x", chart.text("r4"));
      assertSame(data, chart.box().getData(CHART));
      assertSame(plot, chart.box().getVGraphPair(CHART, true, null));
   }

   // a changed binding skips the script's second run, which would report its error
   @ParameterizedTest
   @ValueSource(strings = { "", "chartStyle = Chart.CHART_LINE; " })
   void aFailedBindingWriteIsReportedOnceAndKeepsTheTitle(String change) throws Exception {
      chart.view();
      chart.script("titleRun('label').value = titleRun('label').value + '*'; " + change +
                      "bindingInfo.setTopN('" + FIELD + "', 3, Chart.BINDING_FIELD);");
      Tool.getUserMessage();

      chart.box().getVGraphPair(CHART, true, null);

      UserMessage message = Tool.getUserMessage();
      assertNotNull(message, "the plot reports it");
      assertEquals(2, message.getMessage().split("is not on the x or y shelf", -1).length,
                   message.getMessage());
      assertEquals("Label*", chart.text("r4"));
   }

   @Test
   void anExportListsTheFailureOfTheChartsScriptOnce() throws Exception {
      chart.script("titleRun('label').value = 'x'; noSuchThing.x = 1;");
      List<Exception> failures = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(failures);

      chart.box().getVGraphPair(CHART, true, null, true, 1);

      assertEquals(1, failures.size(), failures.toString());
      assertTrue(failures.get(0).getMessage().contains("noSuchThing"), failures.toString());
      assertEquals("x", chart.text("r4"), "what it wrote before the error");
   }

   @Test
   void anOnLoadWriteShowsAndIsMatched() throws Exception {
      rule("r1", 5000000);
      chart.vs().getViewsheetInfo().setOnLoad("Chart1.titleRun('amount').value = 7000000;");
      chart.vs().getViewsheetInfo().setScriptEnabled(true);

      for(int i = 0; i < 2; i++) {
         chart.info().resetRuntimeValues();
         onLoad();
         assertEquals("Hot", stored("r1").getMatchName(), "matched right after the script");
         chart.view();
         assertEquals("$7,000,000", chart.text("r1"));
         assertEquals(Color.RED, chart.content().get("r1").getColor());
      }

      chart.vs().getViewsheetInfo().setOnLoad(null);
      chart.info().resetRuntimeValues();
      chart.view();
      assertEquals("$4,820,000", chart.text("r1"));
      assertNull(stored("r1").getMatchName());
   }

   @Test
   void anOnLoadThatRunsWithoutAResetIsMatched() throws Exception {
      rule("r1", 5000000);
      chart.view();
      assertNull(stored("r1").getMatchName(), "premise");
      chart.vs().getViewsheetInfo().setOnLoad("Chart1.titleRun('amount').value = 7000000;");
      chart.vs().getViewsheetInfo().setScriptEnabled(true);

      // before an export only the onLoad script runs again
      chart.box().prepareForExport();

      assertEquals("Hot", stored("r1").getMatchName());
   }

   private void onLoad() {
      chart.box().reset(null, chart.vs().getAssemblies(), new ChangedAssemblyList(), true, true,
                        null);
   }

   @Test
   void anotherAssemblysWriteIsMatchedAfterItsScript() throws Exception {
      rule("r1", 5000000);
      chart.view();
      assertEquals("$4,820,000", chart.text("r1"), "premise");
      chart.addText("Text9", "Chart1.titleRun('amount').value = 7000000;" +
         "Chart1.titleCell(0, 0).background = 'good'; Chart1.titleAltText = 'Said';");

      chart.view("Text9");

      assertEquals("$7,000,000", chart.text("r1"));
      assertEquals(Color.RED, chart.content().get("r1").getColor());
      assertEquals("Said", chart.info().getSpokenTitle());
      assertNotNull(chart.info().getRuntimeRichTitle().getCell(0, 0).getBox());

      chart.view();
      assertEquals("$7,000,000", chart.text("r1"), "it lasts until the next full refresh");
      chart.info().resetRuntimeValues();
      chart.view();
      assertEquals("$4,820,000", chart.text("r1"));
   }

   @Test
   void theChartsOwnScriptWinsWhateverRanLast() throws Exception {
      chart.addText("Text9", "Chart1.titleRun('amount').value = 1;" +
         "Chart1.titleRun('title').value = 'outside';");
      chart.run("titleRun('amount').value = 2;");
      chart.view("Text9");
      assertEquals("$2", chart.text("r1"));
      chart.view();
      assertEquals("$2", chart.text("r1"));
      chart.box().getVGraphPair(CHART, true, null);
      assertEquals("$2", chart.text("r1"));
      assertEquals("outside", chart.text("title"), "what it doesn't write stays");
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "titleRun('title').value = 'x'", "titleRun('amount').value = 7",
      "titleRun('badge1').driver = -1", "titleRun('amount').visible = false",
      "titleRun('amount').color = 'bad'", "titleRun('amount').font = 'Roboto-BOLD-22'",
      "titleRun('amount').format = '0.0'",
      "titleRun('amount').value = null; titleRun('amount').nullText = 'none'",
      "titleRun('info1').shape = 'dot'", "titleRun('info1').tooltip = 'x'",
      "titleRun('badge1').polarity = 'higherWorse'", "titleRun('badge1').showStateWord = true",
      "titleCell(0, 0).background = 'good'", "titleCell(1, 2).foreground = 'bad'",
      "titleCell(1, 2).visible = false", "titleCell(0, 0).maxLines = 2", "titleAltText = 'x'",
      "titleRun('progress1').value = 7", "titleRun('progress1').target = null",
      "titleRun('progress1').track = 'bad'", "titleRun('progress1').color = 'bad'"
   })
   void aConditionThatTurnsFalseLeavesNothing(String write) throws Exception {
      TextInputVSAssembly goal = input("goal", 5);
      String script = "if(goal.value > 10) { " + write + "; }";
      chart.run(script);
      // the first plot gives the legend run its entries and the chart its default formats
      chart.box().getVGraphPair(CHART, true, null);
      chart.view();
      String design = state();
      String xml = xml(chart.chart());

      goal.setSelectedObject(20);
      chart.view();
      assertNotEquals(design, state(), "premise: the write shows");
      assertSameXml(xml, xml(chart.chart()));
      chart.box().getVGraphPair(CHART, true, null);
      assertNotEquals(design, state());

      goal.setSelectedObject(5);
      chart.view();
      assertEquals(design, state());
      assertFalse(chart.info().getRichTitle().hasOverrides());

      goal.setSelectedObject(20);
      chart.view();
      goal.setSelectedObject(5);
      chart.box().clearGraph(CHART);
      chart.box().getVGraphPair(CHART, true, null);
      assertEquals(design, state(), "a plot alone drops it as well");
   }

   // everything the title shows or says, and the cell settings no run carries
   private String state() {
      RichTitle title = chart.info().getRuntimeRichTitle();
      StringBuilder text = new StringBuilder();

      for(TitleRun run : title.getRuns()) {
         RunContent c = chart.content().get(run.getId());
         text.append(run.getId()).append(c == null ? "-" :
            c.getText() + c.getColor() + c.getFill() + c.getShape() + c.getTooltip() + StyleFont.toString(c.getFont()) +
            c.getProgress()).append('\n');
      }

      for(TitleCell cell : title.getCells()) {
         text.append(cell.getMaxLines()).append(
            cell.getBox() == null ? "" : cell.getBox().getBackground()).append(',');
      }

      return text + chart.info().getSpokenTitle();
   }

   @Test
   void aRemovedOrDisabledScriptLeavesNothing() throws Exception {
      chart.run("");
      String design = state();
      chart.run("titleRun('amount').color = 'bad'; titleRun('badge1').polarity = 'higherWorse';");
      assertNotEquals(design, state(), "premise");

      chart.info().setScriptEnabled(false);
      chart.view();
      assertEquals(design, state());

      chart.run("titleRun('amount').color = 'bad';");
      chart.run(null);
      assertEquals(design, state());
   }

   @ParameterizedTest
   @ValueSource(strings = { "Sales", "='Sa' + 'les'" })
   void aReadAndAppendGivesOneTextEverywhere(String value) throws Exception {
      TextRun run = new TextRun("r1", value);
      run.setName("a");
      chart.use(title(run));
      TextInputVSAssembly calls = input("calls", 0);
      // the changed axis title makes the plot's second script run an empty one
      chart.script("calls.value = calls.value + 1; titleRun('a').value = " +
                      "titleRun('a').value + ' YTD'; if(calls.value > 2) yTitle.text = 'Changed';");

      for(int i = 0; i < 3; i++) {
         chart.view();
         assertEquals("Sales YTD", chart.text("r1"), "after the view");
         int height = chart.info().getTitleHeight();
         int before = ((Number) calls.getSelectedObject()).intValue();
         chart.box().clearGraph(CHART);
         assertNotNull(chart.box().getVGraphPair(CHART, true, null).getEGraph(), "premise: a plot");
         int runs = ((Number) calls.getSelectedObject()).intValue() - before;
         assertEquals(i == 0 ? 2 : 1, runs, "premise: how often the plot ran the script");
         assertEquals("Sales YTD", chart.text("r1"), "after the plot");
         assertEquals(height, chart.info().getTitleHeight());

         ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) chart.info().clone();
         assertEquals("Sales YTD", copy.getTitle(), "a copy to export");
         chart.box().getVGraphPair(CHART, true, null, true, 1);
         assertEquals("Sales YTD", chart.info().getTitle(), "after the export's plot");
         assertEquals(height, chart.info().getExportTitleHeight());
         chart.box().updateAssembly(CHART);
         assertEquals("Sales YTD", chart.text("r1"), "after the expressions ran again");
      }
   }

   @Test
   void aNumberReadAndDoubledIsDoubledOnce() throws Exception {
      chart.script("titleRun('amount').value = titleRun('amount').value * 2;");

      for(int i = 0; i < 2; i++) {
         chart.view();
         chart.box().getVGraphPair(CHART, true, null);
         assertEquals("$9,640,000", chart.text("r1"));
      }
   }

   @Test
   void theFirstPlotAloneShowsAndMatchesTheWrites() throws Exception {
      rule("r1", 5000000);
      chart.script("titleRun('amount').value = 7000000; titleCell(0, 0).background = 'good';");
      chart.box().getVGraphPair(CHART, true, chart.info().getMaxSize());
      assertEquals("$7,000,000", chart.text("r1"));
      assertEquals(Color.RED, chart.content().get("r1").getColor());
      int height = chart.info().getTitleHeight();
      chart.view();
      assertEquals(height, chart.info().getTitleHeight(), "no jump on the next refresh");
   }

   @Test
   void aRuleWinsOverTheScriptFieldByField() throws Exception {
      Font font = new StyleFont("Roboto", Font.BOLD, 17);
      RunHighlight rule = (RunHighlight) rule("r1", 100).getHighlight("Hot");

      for(String order : new String[] { "r.color = 'good'; r.font = 'Roboto-ITALIC-20';",
                                        "r.font = 'Roboto-ITALIC-20'; r.color = 'good';" })
      {
         rule.setFont(null);
         chart.run("var r = titleRun('amount'); " + order);
         assertEquals(Color.RED, chart.content().get("r1").getColor());
         assertEquals(20, chart.content().get("r1").getFont().getSize(), "the rule has no font");
         assertEquals("good", chart.eval("titleRun('amount').color"), "a read gives the script's");

         rule.setFont(font);
         chart.view();
         assertEquals(17, chart.content().get("r1").getFont().getSize());

         chart.run("var r = titleRun('amount'); r.value = 50; " + order);
         assertEquals(Tone.GOOD.ink(false), chart.content().get("r1").getColor(), "no match");
         assertEquals(20, chart.content().get("r1").getFont().getSize());
      }
   }

   @Test
   void theRulesTestTheScriptedNumber() throws Exception {
      rule("r1", 5000000);

      for(boolean plot : new boolean[] { false, true }) {
         assertMatch(plot, "", null);
         assertMatch(plot, "titleRun('amount').value = 7000000;", "Hot");
         assertMatch(plot, "titleRun('amount').value = null;", null);
         assertMatch(plot, "titleRun('amount').driver = 7000000;", "Hot");
         assertMatch(plot, "titleRun('amount').driver = 1; titleRun('amount').value = 7000000;",
                     null);
         assertMatch(plot, "titleRun('amount').value = 7000000; titleRun('amount').value = 1;",
                     null);
      }
   }

   private void assertMatch(boolean plot, String script, String expected) throws Exception {
      chart.run("");
      assertNull(stored("r1").getMatchName(), "premise");

      if(plot) {
         chart.script(script);
         chart.box().clearGraph(CHART);
         chart.box().getVGraphPair(CHART, true, null);
      }
      else {
         chart.run(script);
      }

      assertEquals(expected, stored("r1").getMatchName(), script);
      assertEquals(expected != null, Color.RED.equals(chart.content().get("r1").getColor()));
   }

   @Test
   void whatAFailingScriptWroteIsMatched() throws Exception {
      rule("r1", 5000000);
      chart.script("titleRun('amount').value = 7000000; noSuchThing.x = 1;");
      chart.box().executeView(CHART, true);
      assertNotNull(WorksheetService.ASSET_EXCEPTIONS.get(), "premise: it failed");
      assertEquals(Color.RED, chart.content().get("r1").getColor());

      chart.run("");
      assertEquals("$4,820,000", chart.text("r1"), "and it doesn't stay open");
      chart.addText("Text9", "Chart1.titleRun('amount').value = 3;");
      chart.view("Text9");
      assertEquals("$3", chart.text("r1"), "another writer is not taken for the chart's script");
   }

   @Test
   @Timeout(60)
   void aThresholdThatReadsTheTitleAndTheDataSettles() throws Exception {
      TextInputVSAssembly calls = input("calls", 0);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression("calls.value = calls.value + 1; Chart1.data.length > 1 ? " +
                                 "Chart1.titleRun('title').value * 1 : 100000000");
      RunHighlight rule = RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      stored("r1").setHighlightGroup(group);
      chart.box().resetDataMap(CHART);
      chart.script("titleRun('title').value = 6000000; titleRun('amount').value = 7000000;");

      chart.view();
      assertEquals("Hot", stored("r1").getMatchName());
      assertEquals(2, ((Number) calls.getSelectedObject()).intValue(),
                   "once before the script and once after it");
      chart.box().getVGraphPair(CHART, true, null);
      assertEquals("Hot", stored("r1").getMatchName());
   }

   @Test
   void aShapeThatStartsToFollowItsSeriesReadsItsPresence() throws Exception {
      SymbolRun info = (SymbolRun) stored("r5");
      info.setForeground(RunColor.series(SeriesKey.value(FIELD, "NoSuchValue")));
      info.setHideWhenEmpty(true);
      chart.view();
      assertTrue(chart.content().containsKey("r5"), "premise: it hides on its text only");

      chart.run("titleRun('info1').shape = 'dot';");
      assertFalse(chart.content().containsKey("r5"), "a dot of an absent series");

      info.setShape(SymbolShape.DOT);
      chart.run("titleRun('info1').shape = 'info';");
      assertTrue(chart.content().containsKey("r5"));
      chart.info().getRichTitle().getRun("r5").setSeriesPresent(null);
      chart.run("titleRun('info1').color = titleRun('info1').color;");
      assertFalse(chart.content().containsKey("r5"));
   }

   @Test
   void readingThePresenceKeepsANewerMatch() throws Exception {
      TitleRun run = stored("r5");
      run.setForeground(RunColor.series(SeriesKey.value(FIELD, EAST)));
      run.setHideWhenEmpty(true);
      ((SymbolRun) run).setShape(SymbolShape.DOT);
      chart.info().getRichTitle().overrideRun("r1", TitleProperty.VALUE, 3);
      ViewsheetSandbox spy = Mockito.spy(chart.box());
      // the data fetch matches the stored title while the presence is read
      Mockito.doAnswer(call -> {
         Object data = call.callRealMethod();
         stored("r1").setMatchName("Newer");
         return data;
      }).when(spy).getData(anyString());

      spy.updateRichTitlePresence(chart.chart(), chart.info().getRichTitle());

      assertEquals(Boolean.TRUE, run.getSeriesPresent());
      assertEquals("Newer", stored("r1").getMatchName());
   }

   @Test
   void aColourWrittenWhileThePlotIsKeptIsInTheAreasReply() throws Exception {
      chart.view();
      VGraphPair plot = chart.box().getVGraphPair(CHART, true, chart.info().getMaxSize());
      assertSame(SeriesColors.NONE, chart.info().getSeriesColors(), "premise: no series yet");
      chart.addText("Text9", "Chart1.titleRun('title').color = 'series:" + EAST + "';");
      chart.view("Text9");
      VSChartEvent event = new VSChartEvent();
      event.setChartName(CHART);
      CommandDispatcher dispatcher = Mockito.mock(CommandDispatcher.class);

      new VSChartAreasService(viewsheetService)
         .refreshChartAreasModel(composer.getRuntimeId(), event, dispatcher, null);

      ArgumentCaptor<SetChartAreasCommand> reply =
         ArgumentCaptor.forClass(SetChartAreasCommand.class);
      Mockito.verify(dispatcher).sendCommand(eq(CHART), reply.capture());
      assertSame(plot, chart.box().getVGraphPair(CHART, true, chart.info().getMaxSize()),
                 "premise: the plot is kept");
      Color expected = ChartSeriesTable.of(plot.getEGraph(), chart.info().getVSChartInfo())
         .colorOf(SeriesKey.value(FIELD, EAST));
      assertNotNull(expected, "premise");
      ResolvedRun run = reply.getValue().richTitle().getCells().stream()
         .flatMap(c -> c.getLines().stream()).flatMap(l -> l.getRuns().stream())
         .filter(r -> "Revenue".equals(r.getText())).findFirst().orElseThrow();
      assertEquals(expected, run.getAwtColor());
   }

   @Test
   void aSeriesNameGivesTheKeyThePlotUses() throws Exception {
      String table = chart.info().getTableName();
      CalculateRef calc = new CalculateRef(true);
      calc.setName("D");
      ExpressionRef expression = new ExpressionRef(null, "D");
      expression.setExpression("new Date(2021, Math.floor(field['Total']) % 12, 1)");
      expression.setDataType(XSchema.DATE);
      calc.setDataRef(expression);
      calc.setSQL(false);
      chart.vs().addCalcField(table, calc);

      ChartVSAssembly measures = newChart("Measures", "Sum", "Average");
      ChartVSAssembly dates = newChart("Dates", "Sum");
      VSChartDimensionRef month = dimension("D", XSchema.DATE);
      month.setDateLevelValue(XConstants.MONTH_DATE_GROUP + "");
      dates.getVSChartInfo().setColorField(aesthetic(month));
      ChartVSAssembly styles = newChart("Styles", "Sum", "Average");
      styles.getVSChartInfo().setMultiStyles(true);

      for(ChartRef ref : styles.getVSChartInfo().getYFields()) {
         ((VSChartAggregateRef) ref).setColorField(aesthetic(dimension(FIELD, XSchema.STRING)));
      }

      for(ChartVSAssembly added : List.of(measures, dates, styles)) {
         chart.vs().addAssembly(added);
      }

      assertSeries(chart.chart(), key -> !key.isMeasure() && FIELD.equals(key.getField()));
      assertSeries(measures, SeriesKey::isMeasure);
      assertSeries(dates, key -> !key.isMeasure() && "Month(D)".equals(key.getField()));
      assertSeries(styles, key -> !key.isMeasure() && key.getAggregate() != null);
   }

   // each series of the plot is found by its name before and after there is a plot
   private void assertSeries(ChartVSAssembly assembly, Predicate<SeriesKey> kind) throws Exception {
      String name = assembly.getName();
      ChartVSAssemblyInfo info = assembly.getChartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(title(new TextRun("title", "x")));
      EGraph graph = chart.box().getVGraphPair(name, true, null).getEGraph();
      ChartSeriesTable table = ChartSeriesTable.of(graph, info.getVSChartInfo());
      assertTrue(table.getEntries().size() > 1, "premise: " + name + " has series");

      for(ChartSeriesTable.Entry entry : table.getEntries()) {
         SeriesKey key = entry.key();
         assertTrue(kind.test(key), "premise: " + name + " " + key);
         String series = key.isMeasure() ? key.getAggregate() : key.getValue();
         info.setScript("titleRun('title').color = 'series:" + series + "';");
         info.setScriptEnabled(true);
         chart.view(name);
         SeriesKey scripted =
            info.getRuntimeRichTitle().getRun("title").getForeground().getSeries();
         assertEquals(key.getField(), scripted.getField());
         Color found = table.colorOf(scripted);
         assertNotNull(found, name + " " + key);

         // in a multi-style chart the first measure's colour stands for the value
         if(key.getAggregate() == null || key.isMeasure()) {
            assertEquals(entry.color(), found, name + " " + key);
         }

         chart.box().clearGraph(name);
         chart.box().getVGraphPair(name, true, null);
         assertEquals(scripted,
                      info.getRuntimeRichTitle().getRun("title").getForeground().getSeries());
      }
   }

   private ChartVSAssembly newChart(String name, String... formulas) {
      ChartVSAssembly assembly = new ChartVSAssembly(chart.vs(), name);
      assembly.initDefaultFormat();
      assembly.setSourceInfo((SourceInfo) chart.chart().getSourceInfo().clone());
      assembly.getVSChartInfo().addXField(dimension("Category", XSchema.STRING));

      for(String formula : formulas) {
         VSChartAggregateRef ref = new VSChartAggregateRef();
         ref.setColumnValue("Total");
         ref.setFormulaValue(formula);
         ref.setRefType(DataRef.MEASURE);
         assembly.getVSChartInfo().addYField(ref);
      }

      return assembly;
   }

   private static VSChartDimensionRef dimension(String column, String type) {
      AttributeRef attribute = new AttributeRef(null, column);
      attribute.setDataType(type);
      ColumnRef ref = new ColumnRef(attribute);
      ref.setDataType(type);
      VSChartDimensionRef dimension = new VSChartDimensionRef(ref);
      dimension.setGroupColumnValue(column);
      dimension.setDataType(type);
      return dimension;
   }

   private static VSAestheticRef aesthetic(VSDataRef ref) {
      VSAestheticRef aesthetic = new VSAestheticRef();
      aesthetic.setDataRef(ref);
      aesthetic.setVisualFrame(new CategoricalColorFrame());
      return aesthetic;
   }

   @Test
   void twoOpenSheetsKeepTheirOwnValues() throws Exception {
      second.use(all());
      TextInputVSAssembly goal1 = input("goal", 5);
      TextInputVSAssembly goal2 = new TextInputVSAssembly(second.vs(), "goal");
      goal2.setSelectedObject(20);
      second.vs().addAssembly(goal2);
      assertNotSame(chart.box(), second.box(), "premise");
      String script = "titleRun('amount').value = goal.value; " +
         "if(goal.value > 10) titleRun('amount').color = 'bad';";
      chart.script(script);
      second.script(script);

      for(int i = 0; i < 5; i++) {
         chart.view();
         second.view();
         chart.box().getVGraphPair(CHART, true, null);
         assertEquals("$5", chart.text("r1"));
         assertEquals("$20", second.text("r1"));
         assertEquals(new Color(0x112233), chart.content().get("r1").getColor());
         assertEquals(Tone.BAD.ink(false), second.content().get("r1").getColor());
      }
   }

   @Test
   void aCopyOfTheSheetKeepsItsOwnValues() throws Exception {
      chart.run("titleRun('amount').value = 7;");
      ChartVSAssembly copy = (ChartVSAssembly) chart.vs().clone().getAssembly(CHART);
      RichTitle title = copy.getChartInfo().getRichTitle();
      assertTrue(copy.getChartInfo().getTitle().contains("$7"), "it shows what was on screen");
      title.overrideRun("r1", TitleProperty.VALUE, 9);
      title.resetRuntimeValues();
      assertEquals("$7", chart.text("r1"));
   }

   @Test
   void aChartTwoSheetsDownIsMatchedInItsOwnSandbox() throws Exception {
      EmbeddedOnLoadFixture sheets = new EmbeddedOnLoadFixture().nested();

      try {
         Viewsheet inner = (Viewsheet) sheets.child.getAssembly("Viewsheet2");
         ChartVSAssembly nested = new ChartVSAssembly(inner, "Chart9");
         nested.initDefaultFormat();
         inner.addAssembly(nested);
         UserVariable limit = new UserVariable("limit");
         RunHighlight rule = RichTitleRuleFixtures.rule(
            "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit);
         RunHighlightGroup group = new RunHighlightGroup();
         group.addHighlight("Hot", rule);
         TextRun run = new TextRun("a", "1");
         run.setHighlightGroup(group);
         nested.getChartInfo().setVizMark(VizMark.MODERN_LIGHT);
         nested.getChartInfo().setRichTitle(title(run));
         ViewsheetSandbox box = sheets.sandbox();
         ViewsheetSandbox own = box.getSandbox("Viewsheet1").getSandbox("Viewsheet1.Viewsheet2");
         assertSame(inner, own.getViewsheet(), "premise: the inner sheet's sandbox");
         own.getVariableTable().put("limit", 3);
         assertNull(box.getVariableTable().get("limit"), "premise: only the inner sheet has it");

         nested.getChartInfo().getRichTitle().overrideRun("a", TitleProperty.VALUE, 5);
         box.updateWrittenTitles();
         assertEquals("Hot", run.getMatchName(), "from the outer sheet");

         nested.getChartInfo().getRichTitle().overrideRun("a", TitleProperty.VALUE, 2);
         box.getSandbox("Viewsheet1").updateWrittenTitles();
         assertNull(run.getMatchName(), "from the sheet between");

         nested.getChartInfo().setScript("titleRun('text1').value = 6;");
         nested.getChartInfo().setScriptEnabled(true);
         box.executeView("Viewsheet1.Viewsheet2.Chart9", true);
         assertEquals("Hot", run.getMatchName(), "from its own script");
      }
      finally {
         sheets.dispose();
      }
   }

   private RunHighlightGroup rule(String id, double limit) {
      RunHighlightGroup group = hot(limit);
      stored(id).setHighlightGroup(group);
      return group;
   }

   private TitleRun stored(String id) {
      return chart.info().getRichTitle().getRun(id);
   }

   private TextInputVSAssembly input(String name, Object value) {
      TextInputVSAssembly input = new TextInputVSAssembly(chart.vs(), name);
      input.setSelectedObject(value);
      chart.vs().addAssembly(input);
      return input;
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   @RegisterExtension
   RuntimeViewsheetExtension composer2 = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private final TitleRunScriptFixture second = new TitleRunScriptFixture(composer2);
   @Autowired
   private ViewsheetService viewsheetService;
}
