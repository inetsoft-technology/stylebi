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
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.RichTitleTestHost.*;
import inetsoft.report.script.viewsheet.RichTitleHost;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.script.ScriptException;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.table.VSTableModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static inetsoft.report.composition.execution.RichTitleRequestTrace.script;
import static inetsoft.report.composition.execution.RichTitleRequestTrace.step;
import static inetsoft.report.composition.execution.RichTitleTestHost.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * The rich title of an assembly that is not a chart, whose values run with its view values.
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
class RichTitleViewHostTest {
   @BeforeEach
   void setUp() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      trace = new RichTitleRequestTrace(chart.vs());
   }

   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void aViewRunsEachValueOnceAndMatches() throws Exception {
      HostInfo info = host(traced("4"));
      box().resetDataMap(HOST);

      assertEquals("vwtU", trace.of(HOST, () -> box().executeView(HOST, true)));
      assertEquals("Sales now", info.getTitle());
      assertEquals("Hot", run(0).getMatchName());
      assertEquals("#ff0000", color(info), "resolved with the rule's colour");

      assertEquals("none", trace.of(HOST, () -> box().executeView(HOST, false)));
      assertEquals("U", trace.of(HOST, () -> box().updateAssembly(HOST)));
      assertEquals("UF", trace.of(HOST, () -> box().getData(HOST)));
      assertEquals("none", trace.of(HOST, () -> box().getVSTableLens(HOST, false)));
   }

   @Test
   void aResetRunsEachValueOnce() throws Exception {
      host(traced("4"));

      String letters = trace.of(HOST, () -> box().reset(new ChangedAssemblyList()));

      assertEquals("vwt", letters.replace("U", ""), letters);
   }

   @Test
   void anExportsViewValuesRunAndMatchTheTitle() throws Exception {
      host(traced("4"));

      assertEquals("vwt", trace.of(HOST, () -> box().executeViewDynamicValues(HOST, assembly())));
      assertEquals("Hot", run(0).getMatchName());
   }

   @Test
   void theThresholdFollowsAVariableAndMatchesGoAway() throws Exception {
      host(title(hot(driven("title", "Sales"), variable())));
      box().getVariableTable().put("goal", 4);
      view();
      assertEquals("Hot", run(0).getMatchName());

      box().getVariableTable().put("goal", 9);
      view();
      assertNull(run(0).getMatchName());
   }

   @Test
   void aRunThatReadsItsOwnDataFetchesOnce() throws Exception {
      host(title(new TextRun("title", step("v", "data.length"))));
      box().resetDataMap(HOST);

      String letters = trace.of(HOST, () -> box().executeView(HOST, true));

      assertEquals("vF", letters.replace("U", ""), letters);
      assertTrue(Double.parseDouble(assembly().getHostInfo().getTitle()) > 1);
      assertEquals("none", trace.of(HOST, () -> box().getVSTableLens(HOST, false)));
   }

   @Test
   void aThresholdThatReadsItsOwnDataFetchesOnce() throws Exception {
      host(title(hot(driven("title", step("v", "'Sales'")),
                     expression(script("t") + HOST + ".data.length > 1 ? 1 : 100"))));
      box().resetDataMap(HOST);

      String letters = trace.of(HOST, () -> box().executeView(HOST, true));

      assertEquals("vtF", letters.replace("U", ""), letters);
      assertEquals("Hot", run(0).getMatchName());
      assertEquals("none", trace.of(HOST, () -> box().getVSTableLens(HOST, false)));
   }

   @Test
   void aFailingRunIsClearedAndDoesNotStopTheOthers() throws Exception {
      HostInfo info = host(title(new TextRun("r1", "=noSuchThing.value"),
                                 hot(driven("title", "='Sales'"), 4)));
      ((TextRun) run(0)).getValue().setRValue("stale");
      Object data = box().getData(HOST);
      assertNotNull(data, "premise: the table has data");

      box().executeView(HOST, true);

      assertEquals(TextRun.DEFAULT_NULL_TEXT + "Sales", info.getTitle());
      assertEquals("Hot", run(1).getMatchName());
      List<Exception> failures = WorksheetService.ASSET_EXCEPTIONS.get();
      assertEquals(1, failures.size(), failures.toString());
      assertTrue(failures.get(0).getMessage().contains("noSuchThing"), failures.toString());
      assertSame(data, box().getData(HOST));
   }

   @Test
   void aFailingRunStillFailsTheViewValues() {
      host(title(new TextRun("title", "=noSuchThing.value")));

      assertThrows(ScriptException.class,
                   () -> box().executeViewDynamicValues(HOST, assembly()));
      assertDoesNotThrow(() -> box().updateAssembly(HOST), "the data values have no title");
      assertDoesNotThrow(() -> box().getData(HOST));
   }

   @Test
   void unavailableDataDropsOnlyTheDataOfAChart() throws Exception {
      TextRun chartRun = new TextRun("title", "='Sales'");
      chart.use(title(chartRun));
      TextRun hostRun = new TextRun("title", "='Sales'");
      host(title(hostRun));

      assertNull(dataAfterUnavailable(TitleRunScriptFixture.CHART, chartRun));
      assertNotNull(dataAfterUnavailable(HOST, hostRun));
   }

   // the assembly's cached data after its title run read a table that failed to load
   private Object dataAfterUnavailable(String name, TextRun run) throws Exception {
      assertNotNull(box().getData(name), "premise: the data is cached");
      run.getValue().setRValue("stale");
      ViewsheetSandbox spy = Mockito.spy(box());
      doThrow(new TableLoadException("fetch failed", new RuntimeException()))
         .when(spy).executeDynamicValue(same(run.getValue()), eq(name), isNull());
      assertThrows(TableLoadException.class,
                   () -> spy.executeDynamicValues(name, List.of(run.getValue())));
      assertNull(run.getValue().getRValue(), "the failed value is cleared");
      return box().getData(name, false, DataMap.NORMAL);
   }

   @Test
   void itsOwnScriptWritesTheTitleAndIsMatched() throws Exception {
      HostInfo info = host(traced("4"));
      info.setScript(script("s") + "title = 'Written';");
      info.setScriptEnabled(true);

      String letters = trace.of(HOST, () -> box().executeView(HOST, true));

      assertEquals("vwtst", letters.replace("U", ""), letters);
      assertEquals("Written now", info.getTitle());
      assertEquals("Written", info.getScriptTitle());

      info.setScriptEnabled(false);
      view();
      assertEquals("Sales now", info.getTitle(), "the next run replaces it");
   }

   @Test
   void anotherAssemblysScriptWritesTheTitleAndIsMatched() throws Exception {
      HostInfo info = host(traced("4"));
      chart.addText("Writer", HOST + ".title = 'Theirs';");
      view();

      assertEquals("t", trace.of(HOST, () -> box().executeView("Writer", true)));
      assertEquals("Theirs now", info.getTitle());

      view();
      assertEquals("Sales now", info.getTitle(), "the next run replaces it");
   }

   @Test
   void aScriptsRunValuesAreMatchedReplacedAndDropped() throws Exception {
      HostInfo info = host(title(hot(new TextRun("title", "=4"), 5)));
      view();
      assertNull(run(0).getMatchName(), "premise");

      write(9);
      assertEquals("9", info.getTitle());
      assertEquals("Hot", run(0).getMatchName());

      write(3);
      assertEquals("3", info.getTitle());
      assertNull(run(0).getMatchName());

      write(9);
      // a run without a script drops them
      box().executeScript(assembly());
      assertEquals("4", info.getTitle());
      assertNull(run(0).getMatchName());

      write(9);
      view();
      assertEquals("4", info.getTitle());
      assertNull(run(0).getMatchName());
   }

   @Test
   void aViewWithoutAScriptDropsTheWritesBeforeItMatches() throws Exception {
      host(title(hot(new TextRun("title", step("v", "4")), expression(script("t") + "5"))));
      view();
      write(9);

      String letters = trace.of(HOST, () -> box().executeView(HOST, true));

      assertEquals("vt", letters.replace("U", ""), letters);
      assertNull(run(0).getMatchName());
   }

   // writes the title run's value as the host's own script
   private void write(Object value) {
      TitleScript script = box().beginTitleScript(assembly());

      try {
         titleHost.titleRun("title").putMember("value", value);
      }
      finally {
         box().endTitleScript(script);
      }
   }

   @Test
   void theSpokenTitleIsReadAndWritten() throws Exception {
      HostInfo info = host(traced("4"));
      view();
      assertEquals("Sales now", titleHost.getAltText());

      titleHost.setAltText("Said");
      assertEquals("Said", info.getSpokenTitle());

      titleHost.setAltText(null);
      assertEquals("Sales now", info.getSpokenTitle());

      info.setVizMark(null);
      titleHost.setAltText("Said");
      assertNull(info.getSpokenTitle(), "a classic host has no spoken title");
      assertFalse(info.getRichTitle().hasOverrides());
   }

   @Test
   void aTitleReplacedBeforeTheMarkIsTakenIsMatchedByItsOwnRun() throws Exception {
      HostInfo info = host(traced("4"));
      view();
      info.setTitle("Written");
      RichTitle written = info.getRichTitle();
      info.setRichTitle(title(hot(driven("title", "='Other'"), 4)));

      assertFalse(info.takeTitleWritten(), "the mark went with the replaced title");
      assertTrue(written.takeWritten());

      view();
      assertEquals("Other", info.getTitle());
      assertEquals("Hot", run(0).getMatchName());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aRefreshOffInputUpdatesTheValueAndTheRule(boolean byVariable) throws Exception {
      goal();
      HostInfo info = host(title(hot(driven("title", step("v", "'Goal ' + goal.value")),
                                     byVariable ? variable() :
                                        expression(script("t") + "goal.value"))));
      assertNotNull(box().getData(HOST), "premise: the table has data");
      view();
      assertEquals("Goal 9", info.getTitle(), "premise");
      assertNull(run(0).getMatchName(), "premise");

      for(String[] step : new String[][] { { "3", "Hot" }, { "8", null }, { "4", "Hot" } }) {
         List<ViewsheetCommand> sent = new ArrayList<>();
         String letters = trace.of(HOST, () -> submit(step[0], sent));

         assertEquals("Goal " + step[0], info.getTitle());
         assertEquals(step[1], run(0).getMatchName());
         assertEquals(byVariable ? "v" : "vt", letters.replace("U", ""), "one run, no fetch");
         assertEquals("Goal " + step[0], sent.stream()
            .filter(RefreshVSObjectCommand.class::isInstance)
            .map(c -> ((RefreshVSObjectCommand) c).getInfo())
            .filter(VSTableModel.class::isInstance)
            .map(m -> ((VSTableModel) m).getTitle())
            .reduce((a, b) -> b).orElse(null), "what the client is sent");
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "$(goal)", "=goal.value" })
   void aRefreshOffInputUpdatesDriversAndTargets(String value) throws Exception {
      goal();
      TextRun driven = hot(new TextRun("title", "Sales"), 5);
      driven.setDriver(value);
      ProgressRun bar = new ProgressRun("r2", "4", value);
      host(title(driven, bar));
      box().getData(HOST);
      view();
      assertEquals("Hot", run(0).getMatchName(), "premise");

      String letters = trace.of(HOST, () -> submit("3", new ArrayList<>()));

      assertNull(run(0).getMatchName());
      assertEquals(3.0, ((Number) driven.getDriverValue()).doubleValue());
      assertEquals(3.0, ((Number) bar.getTarget().getRValue()).doubleValue());
      assertFalse(letters.contains("F"), letters);
   }

   @Test
   void aRefreshOnInputRunsTheTitleOnce() throws Exception {
      goal();
      InputVSAssemblyInfo goal = (InputVSAssemblyInfo) chart.vs().getAssembly("goal").getInfo();
      goal.setRefreshValue("true");
      goal.setRefresh(true);
      HostInfo info = host(title(hot(driven("title", step("v", "'Goal ' + goal.value")),
                                     expression(script("t") + "goal.value"))));
      view();

      String letters = trace.of(HOST, () -> submit("3", new ArrayList<>()));

      assertEquals("vtF", letters.replace("U", ""), letters);
      assertEquals("Goal 3", info.getTitle());
      assertEquals("Hot", run(0).getMatchName());
   }

   @Test
   void aTableWithAPlainTitleIsRefreshedAsBefore() throws Exception {
      goal();
      TableVSAssembly plain = bind(chart.chart(), new TableVSAssembly(chart.vs(), "Plain1"));
      plain.setTitleValue(step("p", "'Goal ' + goal.value"));
      chart.view("Plain1");

      assertEquals("UUF", trace.of("Plain1", () -> submit("3", new ArrayList<>())));
      assertEquals("Goal 9", ((TableVSAssemblyInfo) plain.getVSAssemblyInfo()).getTitle(),
                   "its view does not run");
   }

   @Test
   void aHostWhoseDataReadsTheInputIsLoadedAgain() throws Exception {
      goal();
      HostInfo info = host(title(new TextRun("title", step("v", "'Goal ' + goal.value"))));
      // shown by the table itself
      info.getFormat().getUserDefinedFormat().setBackgroundValue("=goal.value > 5 ? 'red' : 'blue'");
      view();

      String letters = trace.of(HOST, () -> submit("3", new ArrayList<>()));

      assertEquals("vF", letters.replace("U", ""), letters);
      assertEquals("Goal 3", info.getTitle());
   }

   private void submit(String value, List<ViewsheetCommand> sent) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      doAnswer(call -> sent.add(call.getArgument(0)))
         .when(dispatcher).sendCommand(any(ViewsheetCommand.class));
      new VSInputService(
         objectService, coreLifecycleService, viewsheetService,
         mock(VSObjectPropertyService.class), mock(VSDialogService.class),
         mock(VSTrapService.class), mock(DataRefModelFactoryService.class),
         mock(VSAssemblyInfoHandler.class), mock(VSColumnHandler.class),
         mock(QueryManagerService.class))
         .singleApplySelection(viewer.getRuntimeId(), "goal", value, null,
                               dispatcher, "http://localhost:8080/sree/");
   }

   // a text input with Refresh off
   private void goal() {
      TextInputVSAssembly goal = new TextInputVSAssembly(chart.vs(), "goal");
      goal.setDataType(XSchema.DOUBLE);
      goal.setSelectedObject(9.0);
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefreshValue("false");
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefresh(false);
      chart.vs().addAssembly(goal);
   }

   // two runs, and a rule on the first whose driver is 5
   private static RichTitle traced(String threshold) {
      return title(hot(driven("title", step("v", "'Sales'")),
                       expression(script("t") + threshold)),
                   new TextRun("r2", step("w", "' now'")));
   }

   private static TextRun driven(String id, String value) {
      TextRun run = new TextRun(id, value);
      run.setDriver("5");
      return run;
   }

   private static UserVariable variable() {
      UserVariable variable = new UserVariable("goal");
      variable.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return variable;
   }

   private HostInfo host(RichTitle title) {
      return RichTitleTestHost.add(chart.chart(), HOST, title).getHostInfo();
   }

   private HostAssembly assembly() {
      return (HostAssembly) chart.vs().getAssembly(HOST);
   }

   private TitleRun run(int index) {
      return assembly().getHostInfo().getRichTitle().getRuns().get(index);
   }

   private static String color(HostInfo info) {
      return info.resolveRichTitle().getCells().get(0).getLines().get(0).getRuns().get(0)
         .getColor();
   }

   private void view() throws Exception {
      chart.view(HOST);
   }

   private ViewsheetSandbox box() {
      return chart.box();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private RichTitleRequestTrace trace;
   private final RichTitleHost titleHost = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return assembly().getHostInfo().getRichTitle();
      }

      @Override
      protected String getName() {
         return HOST;
      }

      @Override
      protected boolean isRichTitleActive() {
         return assembly().getHostInfo().isRichTitleActive();
      }

      @Override
      protected String getSpokenTitle() {
         return assembly().getHostInfo().getScriptSpokenTitle();
      }
   };

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectService objectService;

   private static final String HOST = "Host1";
}
