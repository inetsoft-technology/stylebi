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

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.CancelledException;
import inetsoft.util.script.ScriptException;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The values, rules, failures and height of a chart's footer in the sandbox.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartFooterSandboxTest {
   @BeforeEach
   void saveScriptErrors() {
      oldScriptErrors = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @AfterEach
   void restoreScriptErrors() {
      if(oldScriptErrors == null) {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }
      else {
         WorksheetService.ASSET_EXCEPTIONS.set(oldScriptErrors);
      }
   }

   @Test
   void theValuesRunWithTheDataAndWithTheView() throws Exception {
      footer("Rate = ", "=1 + 2", "$(limit)");
      TextInputVSAssembly limit = new TextInputVSAssembly(vs(), "limit");
      limit.setSelectedObject("128");
      vs().addAssembly(limit);

      box().updateAssembly(CHART);
      assertEquals("Rate = 3128", text());

      info().getFooter().resetRuntimeValues();
      box().executeView(CHART, true);
      assertEquals("Rate = 3128", text());
      assertTrue(scriptErrors().isEmpty());
   }

   @Test
   void theRulesAreTestedWithTheValues() throws Exception {
      footer("=5");
      TitleRun run = run(0);
      RunHighlight hot = RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, 3.0);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", hot);
      run.setHighlightGroup(group);

      box().updateAssembly(CHART);
      assertEquals("Hot", run.getMatchName());

      run(0).setValue("=2");
      box().executeView(CHART, true);
      assertNull(run.getMatchName());
   }

   @Test
   void anUnmarkedChartRunsNothing() throws Exception {
      footer("=1 + 2");
      info().setVizMark(null);
      box().updateAssembly(CHART);
      box().executeView(CHART, true);

      assertNull(run(0).getValue().getRValue());
   }

   @Test
   void failingValuesAreMissingAndThePlotIsDrawn() throws Exception {
      footer("Ok", " =", "=noSuchThing.value", "=null", "=throw new Error('no')", "= (", "=4");
      run(2).setNullText("n/a");
      run(3).setNullText("none");

      for(int i = 0; i < 3; i++) {
         box().resetDataMap(CHART);
         box().clearGraph(CHART);
         assertNotNull(assertDoesNotThrow(() -> box().getData(CHART)), "the plot's data " + i);
         assertDoesNotThrow(() -> box().executeView(CHART, true));
         VGraphPair pair = box().getVGraphPair(CHART);
         assertTrue(pair.isPlotted(), "request " + i);
         assertEquals("Ok =n/anone\u2014\u20144", text());
         assertTrue(scriptErrors().isEmpty(), "nothing is reported: " + scriptErrors());
      }
   }

   @Test
   void aFailingValueIsNeverTheOneBefore() throws Exception {
      footer("='in ' + parameter.region.toUpperCase()");
      box().getVariableTable().put("region", "north");
      box().updateAssembly(CHART);
      assertEquals("in NORTH", text());

      box().getVariableTable().remove("region");
      box().updateAssembly(CHART);
      assertEquals("\u2014", text());

      box().getVariableTable().put("region", "south");
      box().executeView(CHART, true);
      assertEquals("in SOUTH", text());

      box().getVariableTable().remove("region");
      box().executeView(CHART, true);
      assertEquals("\u2014", text());
   }

   @Test
   void aFailingTitleBehavesAsWithoutAFooter() {
      footer("=noSuchThing.value");
      info().setRichTitle(FooterFixtures.texts("=noSuchTitle.value"));
      box().resetDataMap(CHART);

      ScriptException ex = assertThrows(ScriptException.class, () -> box().getData(CHART));
      assertTrue(ex.getMessage().contains("noSuchTitle"), ex.getMessage());
   }

   @Test
   void aFooterThatReadsItsOwnChartEnds() throws Exception {
      footer("=data.length");
      box().resetDataMap(CHART);
      assertNotNull(box().getData(CHART));
      box().executeView(CHART, true);

      assertTrue(Integer.parseInt(text()) > 1, text());
   }

   @Test
   void anExportSkipsAFailingValueAndSaysSo() throws Exception {
      footer("=noSuchThing.value", "=4");
      box().resetDataMap(CHART);

      try(ViewsheetSandbox.ExportScriptSkip skip = ViewsheetSandbox.skipScriptErrorsForExport()) {
         assertNotNull(box().getData(CHART));
      }

      assertEquals("\u20144", text());
      assertNotNull(box().getExportSkippedScript());
      box().clearExportSkippedScript();
   }

   @Test
   void lostDataIsMissingOnScreen() throws Exception {
      for(RuntimeException lost : lost()) {
         footer("x", "=4");
         failWith(lost);
         box().resetDataMap(CHART);

         Object data = assertDoesNotThrow(() -> box().getData(CHART));
         assertNotNull(data);
         box().executeView(CHART, true);
         assertSame(data, box().getData(CHART), "the chart keeps its data");
         assertEquals(4.0, run(1).getValue().getRValue(), "the later values run");
         assertNull(run(0).getValue().getRuntimeValue(true));
         assertTrue(box().getVGraphPair(CHART).isPlotted());
         assertTrue(scriptErrors().isEmpty());
      }
   }

   @Test
   void lostDataFailsAnExportAndAScheduledRun() throws Exception {
      for(RuntimeException lost : lost()) {
         footer("x");
         box().resetDataMap(CHART);
         failWith(lost);

         try(ViewsheetSandbox.ExportScriptSkip skip =
                ViewsheetSandbox.skipScriptErrorsForExport())
         {
            assertSame(lost, assertThrows(RuntimeException.class, () -> box().getData(CHART)));
         }

         box().beginExport();

         try {
            assertSame(lost, assertThrows(RuntimeException.class, () -> box().getData(CHART)));
         }
         finally {
            box().endExport();
         }

         box().getVariableTable().put("__is_scheduler__", "true");

         try {
            assertSame(lost, assertThrows(RuntimeException.class, () -> box().getData(CHART)));
            assertSame(lost, assertThrows(RuntimeException.class, () -> box().getData(CHART)),
                       "and for every reader");
         }
         finally {
            box().getVariableTable().remove("__is_scheduler__");
         }
      }
   }

   @Test
   void anyOtherFailureIsMissingButAQuestionToTheUserIsNot() throws Exception {
      footer("x", "=4");
      failWith(new IllegalStateException("bad"));
      box().resetDataMap(CHART);
      assertNotNull(box().getData(CHART));
      assertEquals("\u20144", text());

      for(RuntimeException end : new RuntimeException[] {
         new inetsoft.uql.asset.ConfirmException("sure?"),
         new inetsoft.util.LockRestoreException("lost") })
      {
         footer("x");
         failWith(end);
         box().resetDataMap(CHART);
         assertSame(end, assertThrows(RuntimeException.class, () -> box().getData(CHART)));
      }
   }

   @Test
   void aFailedScriptIsLoggedByItsScopeAloneAndLostDataOnceAView() throws Exception {
      ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
         org.slf4j.LoggerFactory.getLogger(ViewsheetSandbox.class);
      ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> log =
         new ch.qos.logback.core.read.ListAppender<>();
      log.start();
      logger.addAppender(log);

      try {
         footer("=noSuchThing.value");
         box().updateAssembly(CHART);
         box().executeView(CHART, true);
         assertEquals(0, warnings(log));

         footer("x");
         failWith(lost()[0]);
         box().updateAssembly(CHART);
         box().executeView(CHART, true);
         assertEquals(1, warnings(log));
      }
      finally {
         logger.detachAppender(log);
      }
   }

   private static long warnings(
      ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> log)
   {
      return log.list.stream().filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN &&
         e.getFormattedMessage().contains("footer")).count();
   }

   // data loaded before the value failed would draw the chart without it
   @Test
   void afterLostDataEveryLaterReadOfAScheduledRunFails() throws Exception {
      footer("x");
      assertNotNull(box().getData(CHART), "premise: the chart's data is there");
      failWith(lost()[0]);
      box().getVariableTable().put("__is_scheduler__", "true");

      try {
         assertThrows(TableLoadException.class, () -> box().updateAssembly(CHART));
         assertThrows(TableLoadException.class, () -> box().getData(CHART));
      }
      finally {
         box().getVariableTable().remove("__is_scheduler__");
      }
   }

   @Test
   void aStopAndACancelStillEndTheChart() {
      ScriptException stop = new ScriptException("stopped");
      stop.setStopped(true);

      for(RuntimeException end : new RuntimeException[] {
         stop, new CancelledException(), new ScriptException("x", new CancelledException()) })
      {
         footer("x");
         failWith(end);
         box().resetDataMap(CHART);
         assertSame(end, assertThrows(RuntimeException.class, () -> box().getData(CHART)));
      }
   }

   @Test
   void thePlotIsShorterByTheBandOnly() throws Exception {
      info().setPixelSize(new Dimension(600, 400));
      info().setVizMark(VizMark.MODERN_LIGHT);
      Dimension[] plain = sizes();
      info().setFooter(FooterFixtures.twoRows());
      int band = info().getFooterBand(600, 400, false);
      assertTrue(band > 20, "premise: a band");

      Dimension[] with = sizes();

      for(int i = 0; i < 2; i++) {
         assertEquals(new Dimension(plain[i].width, plain[i].height - band), with[i]);
      }

      // a print gives the box it left for the plot
      assertEquals(plain[2], with[2]);
   }

   // of the graphs drawn for the viewer, an export and a print
   private Dimension[] sizes() throws Exception {
      box().clearGraph(CHART);
      VGraphPair[] pairs = {
         box().getVGraphPair(CHART), box().getVGraphPair(CHART, true, null, true, 1),
         box().getVGraphPair(CHART, true, new Dimension(500, 300), true, 1, true) };
      Dimension[] sizes = new Dimension[pairs.length];

      for(int i = 0; i < pairs.length; i++) {
         assertTrue(pairs[i].isPlotted(), "premise: a plot");
         sizes[i] = pairs[i].getContentSize();
         assertTrue(pairs[i].getRealSizeVGraph().getBounds().getHeight() <= sizes[i].height);
      }

      return sizes;
   }

   @Test
   void aPlotIsKeptUntilTheBandChanges() throws Exception {
      info().setPixelSize(new Dimension(600, 400));
      footer("=4");
      VGraphPair pair = box().getVGraphPair(CHART);
      box().executeView(CHART, true);
      info().setDataTime(DataTime.of(1000));
      assertSame(pair, box().getVGraphPair(CHART));

      info().setFooter(FooterFixtures.twoRows());
      assertNotSame(pair, box().getVGraphPair(CHART));
   }

   @Test
   void thePlotTellsTheFooterItsDataHasNoTime() throws Exception {
      info().setVizMark(VizMark.MODERN_LIGHT);
      info().setFooter(FooterFixtures.updated());
      assertEquals(DataTime.PENDING, info().getDataTime());
      box().getVGraphPair(CHART);
      assertEquals(DataTime.NONE, info().getDataTime(), "embedded data");

      info().setDataTime(null);
      footer("Source");
      box().clearGraph(CHART);
      box().getVGraphPair(CHART);
      assertEquals(DataTime.PENDING, info().getDataTime(), "no run asks for it");
   }

   @Test
   void theVariablesOfItsRulesAreTheCharts() {
      footer("=5");
      inetsoft.uql.schema.UserVariable limit = new inetsoft.uql.schema.UserVariable("goalLimit");
      limit.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit));
      run(0).setHighlightGroup(group);

      assertTrue(java.util.Arrays.stream(((ChartVSAssembly) vs().getAssembly(CHART))
         .getAllVariables()).anyMatch(v -> "goalLimit".equals(v.getName())));
   }

   private static RuntimeException[] lost() {
      return new RuntimeException[] {
         new TableLoadException("no rows", null), new LockStallException("site", "thread", 5, null),
         new SwapFileReadException(new java.io.File("gone"), new java.io.IOException("gone")),
         new ScriptException("x", new TableLoadException("no rows", null)) };
   }

   // the first run fails when it is evaluated
   private void failWith(RuntimeException failure) {
      ReflectionTestUtils.setField(run(0), "value", new DynamicValue2("=1", XSchema.STRING) {
         @Override
         public void setRValue(Object value) {
            if(value != null) {
               throw failure;
            }

            super.setRValue(null);
         }
      });
   }

   private String text() {
      return RichTitleText.flatten(TitleFooter.runtime(info().getFooter(), info().getDataTime()),
                                   null);
   }

   private void footer(String... values) {
      info().setVizMark(VizMark.MODERN_LIGHT);
      info().setFooter(FooterFixtures.texts(values));
   }

   private TextRun run(int index) {
      return (TextRun) info().getFooter().getRuns().get(index);
   }

   private ViewsheetSandbox box() {
      return viewer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private Viewsheet vs() {
      return viewer.getRuntimeViewsheet().getViewsheet();
   }

   private ChartVSAssemblyInfo info() {
      return ((ChartVSAssembly) vs().getAssembly(CHART)).getChartInfo();
   }

   private static List<Exception> scriptErrors() {
      List<Exception> errors = WorksheetService.ASSET_EXCEPTIONS.get();
      return errors == null ? List.of() : errors;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   private List<Exception> oldScriptErrors;
   private static final String CHART = "Chart1";
}
