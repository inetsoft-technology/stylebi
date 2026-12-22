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

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.script.viewsheet.ScriptEvent;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.AnnotationVSUtil;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Color;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Each script that writes to a rich title replaces what it wrote when it last ran.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunWriterTest {
   /**
    * A script other than the chart's own, and how it runs again.
    */
   enum Writer {
      ON_INIT {
         @Override
         void script(ChartTitleRunWriterTest test, String script) {
            test.sheet().getViewsheetInfo().setOnInit(script);
            test.sheet().getViewsheetInfo().setScriptEnabled(true);
         }

         @Override
         void run(ChartTitleRunWriterTest test) {
            test.chart.box().clearInit();
            test.chart.box().processOnInit();
         }
      },
      ON_LOAD {
         @Override
         void script(ChartTitleRunWriterTest test, String script) {
            test.sheet().getViewsheetInfo().setOnLoad(script);
            test.sheet().getViewsheetInfo().setScriptEnabled(true);
         }

         @Override
         void run(ChartTitleRunWriterTest test) throws Exception {
            test.chart.box().processChange(
               "goal", VSAssembly.OUTPUT_DATA_CHANGED, new ChangedAssemblyList());
         }
      },
      ASSEMBLY {
         @Override
         void script(ChartTitleRunWriterTest test, String script) {
            if(test.sheet().getAssembly("Text9") == null) {
               test.chart.addText("Text9", script);
            }

            test.sheet().getAssembly("Text9").getVSAssemblyInfo().setScript(script);
         }

         @Override
         void run(ChartTitleRunWriterTest test) throws Exception {
            test.chart.view("Text9");
         }
      };

      abstract void script(ChartTitleRunWriterTest test, String script);

      abstract void run(ChartTitleRunWriterTest test) throws Exception;
   }

   @BeforeEach
   void setUp() throws Exception {
      chart.use(all());
      // the first plot gives the legend run its entries
      chart.view();
      chart.box().getVGraphPair(CHART, true, null);
      goal = new TextInputVSAssembly(sheet(), "goal");
      goal.setSelectedObject(20);
      sheet().addAssembly(goal);
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @ParameterizedTest
   @EnumSource(Writer.class)
   void aReadAndAppendGivesOneSuffixHoweverOftenItRuns(Writer writer) throws Exception {
      writer.script(this, "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';" +
         "Chart1.titleAltText = Chart1.titleAltText + '!';");
      writer.run(this);
      String spoken = chart.info().getSpokenTitle();
      assertTrue(spoken.endsWith("!") && !spoken.endsWith("!!"), spoken);

      for(int i = 0; i < 3; i++) {
         assertEquals("Label*", chart.text("r4"));
         assertEquals(spoken, chart.info().getSpokenTitle());
         chart.box().prepareForExport();
         assertEquals("Label*", chart.text("r4"), "after the export");
         chart.box().processChange(
            "goal", VSAssembly.OUTPUT_DATA_CHANGED, new ChangedAssemblyList());
         assertEquals("Label*", chart.text("r4"), "after an input changed");
         writer.run(this);
         chart.view();
         chart.box().getVGraphPair(CHART, true, null);
      }
   }

   @ParameterizedTest
   @EnumSource(Writer.class)
   void aConditionThatTurnsFalseLeavesNothing(Writer writer) throws Exception {
      chart.info().getRichTitle().getRun("r1").setHighlightGroup(hot(5000000));
      writer.script(this, "if(goal.value > 10) { Chart1.titleRun('amount').value = 7000000;" +
         "Chart1.titleRun('label').color = 'bad'; Chart1.titleCell(0, 0).background = 'good';" +
         "Chart1.titleAltText = 'x'; }");
      writer.run(this);
      assertEquals("$7,000,000", chart.text("r1"), "premise");
      assertEquals("Hot", chart.info().getRichTitle().getRun("r1").getMatchName());

      goal.setSelectedObject(5);
      writer.run(this);
      assertFalse(chart.info().getRichTitle().hasOverrides());
      assertNull(chart.info().getRichTitle().getRun("r1").getMatchName(), "and is matched again");

      goal.setSelectedObject(20);
      writer.run(this);
      assertEquals("$7,000,000", chart.text("r1"));
      chart.box().prepareForExport();
      assertEquals("$7,000,000", chart.text("r1"));
   }

   // a title without its "title" run, so that title and titleAltText read the whole text
   @ParameterizedTest
   @CsvSource({ "Chart1.title, true", "Chart1.title, false", "Chart1.titleAltText, true",
                "Chart1.titleAltText, false" })
   void aTextMadeFromTheWholeTitleDoesNotGrow(String read, boolean marked) throws Exception {
      for(TitleRun other : new TitleRun[] { null, new SymbolRun("title", SymbolShape.DOT) }) {
         TextRun run = named(new TextRun("a", "Sales"), "a");
         chart.use(other == null ? title(run) : title(other, run));
         chart.info().setVizMark(marked ? VizMark.MODERN_LIGHT : null);
         Writer.ON_LOAD.script(this, "Chart1.titleRun('a').value = " + read + " + ' L';");
         chart.addText("Text9", "Chart1.titleRun('a').value = " + read + " + ' T';");
         Writer.ON_LOAD.run(this);
         chart.view("Text9");
         chart.run("titleRun('a').value = " + read + " + ' C';");

         for(int i = 0; i < 3; i++) {
            assertEquals("Sales L T C", chart.info().getTitle(), "run " + i);
            Writer.ON_LOAD.run(this);
            chart.view("Text9");
            chart.view();
            chart.box().prepareForExport();
         }

         sheet().removeAssembly("Text9");
      }
   }

   @Test
   void theWholeTitleReadsAsShownInAScriptThatOnlyReads() throws Exception {
      chart.use(title(named(new TextRun("a", "Sales"), "a")));
      chart.run("titleRun('a').value = 'shown';");
      TextVSAssembly text = chart.addText("Text9", "text = Chart1.title + Chart1.titleAltText;");
      chart.view("Text9");
      assertEquals("shownshown", text.getText());
   }

   @Test
   void theWinnerAmongAssembliesIsTheSameOnScreenAndInAFreshSheet() throws Exception {
      chart.addText("Text1", "if(goal.value > 10) Chart1.titleRun('label').value = '1';");
      chart.addText("Text2", "Chart1.titleRun('label').value = '2';");
      goal.setSelectedObject(0);
      chart.view("Text1");
      chart.view("Text2");
      goal.setSelectedObject(20);
      chart.view("Text1");
      chart.view("Text2");
      chart.view("Text1");
      assertEquals("2", chart.text("r4"), "on screen, where Text1 wrote last");

      for(String[] order : new String[][] { { "Text1", "Text2" }, { "Text2", "Text1" } }) {
         chart.info().resetRuntimeValues();
         chart.view(order[0]);
         chart.view(order[1]);
         assertEquals("2", chart.text("r4"), "fresh, " + order[0] + " first");
      }
   }

   @Test
   void anExportOfTheScreensStateShowsTheSameText() throws Exception {
      Writer.ON_LOAD.script(this,
         "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';");
      Writer.ON_LOAD.run(this);
      Viewsheet copy = sheet().clone();
      ViewsheetSandbox box = new ViewsheetSandbox(
         copy, AbstractSheet.SHEET_RUNTIME_MODE, null, false, chart.rvs().getEntry());

      try {
         box.prepareForExport();
         ChartVSAssembly drawn = (ChartVSAssembly) copy.getAssembly(CHART);
         assertEquals("Label*", value(drawn, "r4"));
         assertEquals("Label*", chart.text("r4"));
      }
      finally {
         box.dispose();
      }
   }

   @ParameterizedTest
   @EnumSource(Writer.class)
   void aRemovedOrDisabledScriptLeavesNothing(Writer writer) throws Exception {
      String write = "Chart1.titleRun('label').value = 'x';";

      for(boolean remove : new boolean[] { false, true }) {
         writer.script(this, write);
         sheet().getViewsheetInfo().setScriptEnabled(true);
         chart.addText("Text8", "Chart1.titleRun('amount').value = 3;");
         chart.view("Text8");
         writer.run(this);
         assertEquals("x", chart.text("r4"), "premise");

         if(remove) {
            writer.script(this, null);
         }
         else if(writer == Writer.ASSEMBLY) {
            sheet().getAssembly("Text9").getVSAssemblyInfo().setScriptEnabled(false);
         }
         else {
            sheet().getViewsheetInfo().setScriptEnabled(false);
         }

         writer.run(this);
         assertEquals("Label", chart.text("r4"), "removed: " + remove);
         assertEquals("$3", chart.text("r1"), "another writer keeps its own");

         if(writer == Writer.ASSEMBLY) {
            sheet().getAssembly("Text9").getVSAssemblyInfo().setScriptEnabled(true);
         }
      }
   }

   @Test
   void aRemovedAssemblyLeavesNothingAndARenamedOneKeepsItsPlace() throws Exception {
      Writer.ASSEMBLY.script(this,
         "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';");
      chart.view("Text9");
      assertTrue(sheet().renameAssembly("Text9", "Text10"));
      assertEquals("Label*", chart.text("r4"));
      chart.view("Text10");
      assertEquals("Label*", chart.text("r4"));

      sheet().removeAssembly("Text10");
      chart.view();
      assertEquals("Label", chart.text("r4"));
   }

   @Test
   void theOrderOfTheWritersIsFixed() throws Exception {
      String write = "Chart1.titleRun('label').value = '%s';";
      chart.info().getRichTitle().overrideRun("r4", TitleProperty.VALUE, "unknown");
      assertEquals("unknown", chart.text("r4"));
      chart.addText("Text9", write.formatted("first"));
      chart.view("Text9");
      Writer.ON_LOAD.script(this, write.formatted("onLoad"));
      Writer.ON_LOAD.run(this);
      Writer.ON_INIT.script(this, write.formatted("onInit"));
      Writer.ON_INIT.run(this);
      assertEquals("first", chart.text("r4"), "whoever ran last");
      chart.addText("Text8", write.formatted("second"));
      chart.view("Text8");
      assertEquals("first", chart.text("r4"), "the later name wins, whoever wrote last");

      chart.run("titleRun('label').value = 'own';");
      chart.view("Text8");
      chart.box().prepareForExport();
      assertEquals("own", chart.text("r4"));

      chart.run("");
      assertEquals("first", chart.text("r4"));
      dropScript("Text9");
      assertEquals("second", chart.text("r4"));
      dropScript("Text8");
      assertEquals("onLoad", chart.text("r4"));
      Writer.ON_LOAD.script(this, "");
      Writer.ON_LOAD.run(this);
      assertEquals("onInit", chart.text("r4"));
      Writer.ON_INIT.script(this, "");
      Writer.ON_INIT.run(this);
      assertEquals("unknown", chart.text("r4"));
   }

   private void dropScript(String name) throws Exception {
      sheet().getAssembly(name).getVSAssemblyInfo().setScript("");
      chart.view(name);
   }

   @Test
   void appendsOfSeveralWritersDoNotGrow() throws Exception {
      String append = "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '%1$s';" +
         "Chart1.titleAltText = Chart1.titleAltText + '%1$s';";
      Writer.ON_LOAD.script(this, append.formatted("L"));
      chart.addText("Text9", append.formatted("T"));
      Writer.ON_LOAD.run(this);
      chart.view("Text9");
      chart.run(append.formatted("C"));
      assertEquals("LabelLTC", chart.text("r4"));
      chart.view();
      String spoken = chart.info().getSpokenTitle();
      assertTrue(spoken.endsWith("LTC"), spoken);

      for(int i = 0; i < 3; i++) {
         Writer.ON_LOAD.run(this);
         chart.view("Text9");
         chart.view();
         chart.box().prepareForExport();
         chart.view();
         assertEquals("LabelLTC", chart.text("r4"));
         assertEquals(spoken, chart.info().getSpokenTitle());
      }
   }

   @Test
   void aScriptThatOnlyReadsGetsWhatIsShown() throws Exception {
      chart.run("titleRun('label').value = 'shown';");
      TextVSAssembly text = chart.addText("Text9", "text = Chart1.titleRun('label').value;");
      chart.view("Text9");
      assertEquals("shown", text.getText());
   }

   @Test
   void aFailedRunKeepsWhatItWrote() throws Exception {
      Writer.ON_LOAD.script(this, "Chart1.titleRun('label').value = 'x';" +
         "Chart1.titleRun('amount').value = 3;");
      Writer.ON_LOAD.run(this);
      assertEquals("$3", chart.text("r1"), "premise");
      Writer.ON_LOAD.script(this, "Chart1.titleRun('label').value = 'y'; noSuchThing.x = 1;" +
         "Chart1.titleRun('amount').value = 4;");
      Writer.ON_LOAD.run(this);
      assertEquals("y", chart.text("r4"));
      assertEquals("$4,820,000", chart.text("r1"), "what the last run wrote is gone");
   }

   @Test
   void aScriptThatRunsAnotherKeepsBothApart() throws Exception {
      String append = "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '%s';";
      TextInputVSAssembly seen = new TextInputVSAssembly(sheet(), "seen");
      sheet().addAssembly(seen);
      chart.addText("Text9", append.formatted("T") +
         "seen.value = Chart1.titleRun('label').value;");
      // reading the text's value runs its script in the middle of onLoad
      Writer.ON_LOAD.script(this, append.formatted("L") + "var v = Text9.value;" +
         "Chart1.titleRun('amount').value = 3;");

      for(int i = 0; i < 2; i++) {
         seen.setSelectedObject("");
         chart.box().reset(null, sheet().getAssemblies(), new ChangedAssemblyList(), true, true,
                           null);
         assertEquals("LabelLT", seen.getSelectedObject(), "the inner script sees the outer's");
         assertEquals("LabelLT", chart.text("r4"));
         assertEquals("$3", chart.text("r1"));
      }

      dropScript("Text9");
      assertEquals("LabelL", chart.text("r4"));
      Writer.ON_LOAD.script(this, "");
      Writer.ON_LOAD.run(this);
      assertFalse(chart.info().getRichTitle().hasOverrides());
   }

   @Test
   void theScriptsOfAnEmbeddedSheetReplaceTheirWrites() throws Exception {
      EmbeddedOnLoadFixture sheets = new EmbeddedOnLoadFixture();

      try {
         ChartVSAssembly inner = embeddedChart(sheets);
         String append = "Chart9.titleRun('a').value = Chart9.titleRun('a').value + '%s';";
         sheets.childOnLoad(append.formatted("L") +
                               "if(parameter.on) Chart9.titleRun('b').value = 'on';");
         sheets.child.getAssembly("Text1").getVSAssemblyInfo().setScript(append.formatted("T"));
         ViewsheetSandbox box = sheets.viewer();
         ViewsheetSandbox own = box.getSandbox("Viewsheet1");
         own.getVariableTable().put("on", true);
         own.executeView("Text1", true);

         for(int i = 0; i < 3; i++) {
            box.prepareForExport();
            assertEquals("SalesLT", value(inner, "a"));
            assertEquals("on", value(inner, "b"));
            box.processChange("Viewsheet1.Text1", VSAssembly.OUTPUT_DATA_CHANGED,
                              new ChangedAssemblyList());
            own.executeView("Text1", true);
            assertEquals("SalesLT", value(inner, "a"));
         }

         own.getVariableTable().remove("on");
         box.prepareForExport();
         assertEquals("0", value(inner, "b"));
         sheets.childOnLoad(null);
         box.prepareForExport();
         own.executeView("Text1", true);
         assertEquals("SalesT", value(inner, "a"));
      }
      finally {
         sheets.dispose();
      }
   }

   // no script reaches a chart in an embedded sheet today, so the test writes as one would
   @Test
   void anOuterSheetsWritesInAnEmbeddedChartAreReplaced() throws Exception {
      EmbeddedOnLoadFixture sheets = new EmbeddedOnLoadFixture();

      try {
         ChartVSAssembly inner = embeddedChart(sheets);
         inner.getChartInfo().getRichTitle().getRun("a").setHighlightGroup(hot(3));
         sheets.childOnLoad("Chart9.titleRun('b').value = 'inner';");
         ViewsheetSandbox box = sheets.viewer();

         for(Integer number : new Integer[] { 5, 2, 7, null }) {
            TitleScript script = box.beginTitleScript(TitleWriter.Kind.ON_LOAD);

            if(number != null) {
               inner.getChartInfo().getRichTitle().overrideRun("a", TitleProperty.VALUE, number);
            }

            box.endTitleScript(script);
            assertEquals(number == null ? "Sales" : number, value(inner, "a"));
            assertEquals(number != null && number > 3 ? "Hot" : null,
                         inner.getChartInfo().getRichTitle().getRun("a").getMatchName());
            assertEquals("inner", value(inner, "b"));
         }
      }
      finally {
         sheets.dispose();
      }
   }

   private static ChartVSAssembly embeddedChart(EmbeddedOnLoadFixture sheets) {
      ChartVSAssembly chart = new ChartVSAssembly(sheets.child, "Chart9");
      chart.initDefaultFormat();
      sheets.child.addAssembly(chart);
      chart.getChartInfo().setVizMark(VizMark.MODERN_LIGHT);
      chart.getChartInfo().setRichTitle(title(named(new TextRun("a", "Sales"), "a"),
                                              named(new TextRun("b", "0"), "b")));
      return chart;
   }

   @Test
   void theScriptRunForTheDataOfAnUnboundChartReplacesItsWrites() throws Exception {
      ChartVSAssembly unbound = new ChartVSAssembly(sheet(), "Unbound");
      unbound.initDefaultFormat();
      sheet().addAssembly(unbound);
      unbound.getChartInfo().setVizMark(VizMark.MODERN_LIGHT);
      unbound.getChartInfo().setRichTitle(title(named(new TextRun("a", "Sales"), "a")));
      unbound.getChartInfo().setScript("titleRun('a').value = titleRun('a').value + '*';");
      unbound.getChartInfo().setScriptEnabled(true);

      // no plot and no data, so the script runs for the data set it may set
      ViewsheetSandbox box = Mockito.spy(chart.box());
      Mockito.doReturn(null).when(box).getVGraphPair("Unbound");
      Mockito.doReturn(null).when(box).getData("Unbound");

      for(int i = 0; i < 2; i++) {
         ReflectionTestUtils.invokeMethod(AnnotationVSUtil.class, "getDataSet", box, unbound);
         assertEquals("Sales*", value(unbound, "a"));
         chart.view("Unbound");
         assertEquals("Sales*", value(unbound, "a"));
      }
   }

   @Test
   void anEditInAFormTableRunsOnLoadAsTheSameWriter() throws Exception {
      Writer.ON_LOAD.script(this, "Chart1.titleRun('amount').value = 7000000;" +
         "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';");
      chart.info().getRichTitle().getRun("r1").setHighlightGroup(hot(5000000));

      for(int i = 0; i < 2; i++) {
         lifecycle.dispatchEvent(Mockito.mock(ScriptEvent.class),
                                 Mockito.mock(CommandDispatcher.class), chart.rvs());
         assertEquals("Label*", chart.text("r4"));
         assertEquals("Hot", chart.info().getRichTitle().getRun("r1").getMatchName());
         chart.box().prepareForExport();
      }
   }

   @Test
   void aBoxRuleReadsTheScriptedRunItFollows() throws Exception {
      CellBox box = chart.info().getRichTitle().getCell(1, 2).getBox();
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Critical", XSchema.DOUBLE, XCondition.GREATER_THAN, 300.0);
      rule.setRunBackground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      box.setId("r90");
      box.setFollow("r4");
      box.setHighlightGroup(group);
      ((TextRun) chart.info().getRichTitle().getRun("r4")).getValue().setDValue("=100");

      chart.view();
      assertNull(box.getMatchName(), "premise");
      chart.run("titleRun('label').value = 412; titleCell(1, 2).background = 'good';" +
                   "titleCell(1, 2).foreground = 'bad';");
      assertEquals("Critical", box.getMatchName());
      CellBox drawn = chart.info().getRuntimeRichTitle().getCell(1, 2).getBox();
      assertEquals("Critical", drawn.getMatchName());
      assertEquals(Color.RED, chart.content().get(
         CellBox.contentKey(chart.info().getRichTitle().getCell(1, 2))).getFill());
      assertEquals(Tone.BAD.ink(false), chart.content().get("r4").getColor(),
                   "the rule sets no text colour");
      assertTrue(chart.info().getSpokenTitle().contains("Critical"));

      chart.run("titleRun('label').driver = 5; titleRun('label').value = 412;");
      assertNull(box.getMatchName(), "the driver is what a box reads first");

      Writer.ON_LOAD.script(this, "Chart1.titleRun('label').value = 412;");
      chart.run("");
      Writer.ON_LOAD.run(this);
      assertEquals("Critical", box.getMatchName(), "matched after another writer");

      Writer.ON_LOAD.script(this, "");
      Writer.ON_LOAD.run(this);
      assertNull(box.getMatchName());
   }

   @Test
   void aTitleWithoutRulesHasNoMatchedBox() throws Exception {
      TextRun run = named(new TextRun("a", "1"), "a");
      run.setMatchName("Old");
      RichTitle title = title(run);
      CellBox box = new CellBox();
      box.setMatchName("Old");
      title.getCell(0, 0).setBox(box);
      chart.use(title);
      chart.run("titleRun('a').color = 'bad';");
      assertNull(box.getMatchName());
      assertNull(run.getMatchName());
   }

   private static Object value(ChartVSAssembly assembly, String id) {
      return ((TextRun) assembly.getChartInfo().getRuntimeRichTitle().getRun(id)).getValue()
         .getRuntimeValue(true);
   }

   private Viewsheet sheet() {
      return chart.vs();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private TextInputVSAssembly goal;
   @Autowired
   private CoreLifecycleService lifecycle;
}
