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
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.report.script.viewsheet.TableDataVSAScriptable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssemblyRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.*;
import inetsoft.web.viewsheet.model.table.BaseTableModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static inetsoft.report.composition.execution.RichTitleRequestTrace.script;
import static inetsoft.report.composition.execution.RichTitleRequestTrace.step;
import static inetsoft.report.composition.execution.RichTitleTestHost.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The rich title of a table in an open dashboard: its values, its rules, its scripts and the
 * inputs it reads.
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
class TableRichTitleSandboxTest {
   @BeforeEach
   void setUp() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      trace = new RichTitleRequestTrace(chart.vs());
   }

   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aViewRunsAndMatchesTheTitleOnce(RichTitleTable kind) throws Exception {
      add(kind, title(hot(driven(step("v", "'Rows ' + table.length"), "=table.length"),
                          expression(script("t") + "1"))));
      box().resetDataMap(NAME);

      String letters = trace.of(NAME, () -> box().executeView(NAME, true));

      assertEquals("vFt", letters.replace("U", ""), letters);
      // the rows the table draws, its header included
      assertEquals("Rows " + rows(), info().getTitle());
      assertEquals("Hot", run(0).getMatchName());
      assertEquals("none", trace.of(NAME, () -> box().getVSTableLens(NAME, false)));
   }

   private int rows() throws Exception {
      inetsoft.report.TableLens lens = (inetsoft.report.TableLens) box().getData(NAME);
      lens.moreRows(Integer.MAX_VALUE);
      return lens.getRowCount();
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,true", "EMBEDDED,true", "CROSSTAB,true", "FREEHAND,true",
                "TABLE,false", "CROSSTAB,false" })
   void aFailingRunCostsTheTableNeitherItsLinksNorItsScript(RichTitleTable kind, boolean value)
      throws Exception
   {
      TextRun failing = new TextRun("r1", value ? "=noSuchThing.value" : "Sales");

      if(!value) {
         failing.setDriver("=noSuchThing.value");
      }

      add(kind, title(failing, new TextRun("r2", "=' after'")));
      TableHyperlinkAttr links = new TableHyperlinkAttr();
      Hyperlink link = new Hyperlink();
      link.setLink("='http://' + 'here'");
      links.setHyperlink(new TableDataPath(-1, TableDataPath.DETAIL), link);
      info().setHyperlinkAttr(links);
      info().setScript("titleVisible = false; tableStyle = 'Written';");
      info().setScriptEnabled(true);
      // adding the table ran its view
      WorksheetService.ASSET_EXCEPTIONS.remove();

      box().executeView(NAME, true);

      assertEquals((value ? TextRun.DEFAULT_NULL_TEXT : "Sales") + " after", info().getTitle());
      assertEquals("http://here", link.getDLink().getRValue(), "the hyperlinks ran");
      assertFalse(info().isTitleVisible(), "the script ran");
      assertEquals("Written", info().getTableStyle());
      List<Exception> failures = WorksheetService.ASSET_EXCEPTIONS.get();
      assertEquals(1, failures.size(), failures.toString());
      assertTrue(failures.get(0).getMessage().contains("noSuchThing"), failures.toString());
      assertNotNull(box().getVSTableLens(NAME, false), "the rows are there");

      assertThrows(ScriptException.class, () -> box().executeViewDynamicValues(NAME, assembly()),
                   "an export is told");
   }

   @ParameterizedTest
   @CsvSource({ "true,true", "true,false", "false,true", "false,false" })
   void aStopOrAFailedLoadEndsTheTitleAtOnce(boolean ofChart, boolean stopped) throws Exception {
      TextRun first = new TextRun("r1", "='Sales'");
      TextRun second = new TextRun("r2", "=' after'");

      if(ofChart) {
         chart.use(title(first, second));
      }
      else {
         add(RichTitleTable.TABLE, title(first, second));
      }

      String name = ofChart ? TitleRunScriptFixture.CHART : NAME;
      ScriptException failure = stopped ? new ScriptException("stopped") :
         new ScriptException("failed", new TableLoadException("failed", new RuntimeException()));
      failure.setStopped(stopped);
      ViewsheetSandbox spy = spy(box());
      doThrow(failure).when(spy).executeDynamicValue(same(first.getValue()), eq(name), isNull());

      // a chart's title runs with its data, a table's with its view
      Exception thrown = assertThrows(ScriptException.class, () -> {
         if(ofChart) {
            spy.updateAssembly(name);
         }
         else {
            spy.executeViewDynamicValues(name, assembly());
         }
      });

      assertSame(failure, thrown);
      verify(spy).executeDynamicValue(same(first.getValue()), eq(name), isNull());
      verify(spy, never()).executeDynamicValue(same(second.getValue()), any(), any());
   }

   @Test
   void aFailingPlainTitleStillEndsTheView() throws Exception {
      add(RichTitleTable.TABLE, null);
      info().setTitleValue("=noSuchThing.value");
      info().setScript("titleVisible = false;");
      info().setScriptEnabled(true);
      WorksheetService.ASSET_EXCEPTIONS.remove();

      box().executeView(NAME, true);

      assertTrue(info().isTitleVisible(), "as before");
      assertEquals(1, WorksheetService.ASSET_EXCEPTIONS.get().size());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aScriptWritesTheTitleItsRunsAndItsCells(RichTitleTable kind) throws Exception {
      TextRun amount = new TextRun("r2", "=4");
      amount.setName("amount");
      add(kind, title(hot(new TextRun("title", "='Sales'"), 5), hot(amount, 5)));
      info().setScript("title = 'YTD'; titleRun('amount').value = 9; " +
                          "titleCell(0, 0).background = 'good'; titleAltText = 'Said';");
      info().setScriptEnabled(true);

      for(int i = 0; i < 2; i++) {
         view();
         assertEquals("YTD9", info().getTitle());
         assertEquals("Hot", run(1).getMatchName(), "the written value is matched");
         assertEquals("Said", info().getSpokenTitle());
         assertNotNull(info().getRuntimeRichTitle().getCells().get(0).getBox());
         assertNull(info().getRichTitle().getCells().get(0).getBox(), "the design is untouched");
      }

      info().setScriptEnabled(false);
      view();
      assertEquals("Sales4", info().getTitle());
      assertEquals("Sales4", info().getSpokenTitle());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTitleMembersOfAPlainTitleDoNothing(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setTitleValue("Orders");
      TableDataVSAScriptable object =
         (TableDataVSAScriptable) box().getScope().getVSAScriptable(NAME);

      assertEquals("Orders", object.getMember("title"));
      assertNull(object.titleRun("title"));
      assertNull(object.titleCell(0, 0));
      object.setTitleAltText("Said");
      assertEquals("Orders", object.getTitleAltText());

      object.putMember("title", "Written");
      assertEquals("Written", object.getMember("title"));
      assertEquals("Written", info().getTitle());
      assertEquals("Orders", info().getTitleValue());
      view();
      assertEquals("Written", info().getTitle(), "kept until the runtime values are reset");
   }

   @Test
   void anotherScriptReachesTheTitleByTheTablesName() throws Exception {
      add(RichTitleTable.CROSSTAB, title(new TextRun("title", "Sales"),
                                         new TextRun("r2", " now")));
      chart.addText("Writer", NAME + ".titleRun('title').value = " + NAME +
         ".title + ' of ' + " + NAME + ".titleAltText;");

      chart.view("Writer");

      // title reads its run, titleAltText the whole sentence
      assertEquals("Sales of Sales now now", info().getTitle());
      ScriptScope run = ((TableDataVSAScriptable) box().getScope().getVSAScriptable(NAME))
         .titleRun("title");
      assertEquals("Sales of Sales now", run.getMember("value"));
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,true", "TABLE,false", "EMBEDDED,false", "CROSSTAB,true", "CROSSTAB,false",
                "FREEHAND,false" })
   void aRefreshOffInputUpdatesTheValueAndTheRule(RichTitleTable kind, boolean byVariable)
      throws Exception
   {
      goal();
      add(kind, title(hot(driven(step("v", "'Goal ' + goal.value"), "5"),
                          byVariable ? variable() :
                             expression(script("t") + "goal.value"))));
      assertNotNull(box().getData(NAME), "premise: the table has data");
      view();
      assertEquals("Goal 9", info().getTitle(), "premise");
      assertNull(run(0).getMatchName(), "premise");

      for(String[] step : new String[][] { { "3", "Hot" }, { "8", null } }) {
         List<ViewsheetCommand> sent = new ArrayList<>();
         String letters = trace.of(NAME, () -> submit(step[0], sent));

         assertEquals("Goal " + step[0], info().getTitle());
         assertEquals(step[1], run(0).getMatchName());
         assertEquals(byVariable ? "v" : "vt", letters.replace("U", ""), "one run, no fetch");
         assertEquals(List.of("Goal " + step[0]), titles(sent), "sent once");
      }
   }

   // with Refresh off, the title counts rows of a table that is filtered by the input
   @Test
   void aRefreshOffInputUpdatesATitleThatCountsTheFilteredRows() throws Exception {
      goal();
      add(RichTitleTable.TABLE, title(new TextRun("title", "=data.length")));
      TableVSAssembly table = (TableVSAssembly) assembly();
      ConditionList filter = new ConditionList();
      Condition over = new Condition(XSchema.DOUBLE);
      over.setOperation(XCondition.GREATER_THAN);
      over.addValue(variable());
      filter.append(new ConditionItem(table.getColumnSelection().getAttribute("Total"), over, 0));
      table.setPreConditionList(filter);
      box().getVariableTable().put("goal", 9.0);
      box().resetDataMap(NAME);
      view();
      int before = Integer.parseInt(info().getTitle());
      assertEquals(rows(), before, "premise");

      for(String value : new String[] { "2000", "9" }) {
         List<ViewsheetCommand> sent = new ArrayList<>();
         submit(value, sent);

         assertEquals(String.valueOf(rows()), info().getTitle(), "the title counts the body's rows");
         assertEquals(info().getTitle(), titles(sent).get(titles(sent).size() - 1));
      }

      assertEquals(before, rows(), "premise: the filter is back");
      submit("2000", new ArrayList<>());
      assertTrue(rows() < before, "premise: the input filters");
   }

   @Test
   void aRefreshOffInputThatTheScriptReadsTooSendsTheTableAsOftenAsAPlainOne() throws Exception {
      goal();
      add(RichTitleTable.TABLE, null);
      info().setScript("titleVisible = goal.value > 5;");
      info().setScriptEnabled(true);
      view();
      List<ViewsheetCommand> plain = new ArrayList<>();
      submit("9", plain);
      int count = titles(plain).size();
      assertTrue(count > 0, "premise: the script's input sends the table");
      info().setRichTitle(title(new TextRun("title", step("v", "'Goal ' + goal.value"))));
      view();
      assertTrue(info().isTitleVisible(), "premise");

      for(String value : new String[] { "3", "8" }) {
         List<ViewsheetCommand> sent = new ArrayList<>();
         String letters = trace.of(NAME, () -> submit(value, sent));

         assertEquals("v", letters.replaceAll("[UF]", ""), "one title run: " + letters);
         assertEquals("Goal " + value, info().getTitle());
         assertEquals("8".equals(value), info().isTitleVisible());
         assertEquals(Collections.nCopies(count, "Goal " + value), titles(sent));
      }
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theThresholdsAreFoundByTheirNames(RichTitleTable kind) {
      goal();
      add(kind, title(hot(driven("Sales", "5"), expression("goal.value"))));
      Set<AssemblyRef> refs = new HashSet<>();
      assembly().getViewDependeds(refs, false);
      assertTrue(refs.stream().anyMatch(ref -> "goal".equals(ref.getEntry().getName())),
                 refs.toString());

      info().setRichTitle(title(hot(driven("Sales", "5"), variable())));
      assertTrue(Arrays.stream(assembly().getAllVariables())
                    .anyMatch(v -> "goal".equals(v.getName())));
   }

   @Test
   void aResetRunsTheTitleOnce() throws Exception {
      add(RichTitleTable.CROSSTAB, title(new TextRun("title", step("v", "data.length"))));

      String letters = trace.of(NAME, () -> box().reset(new ChangedAssemblyList()));

      assertEquals("v", letters.replaceAll("[UF]", ""), letters);
   }

   @Test
   void aRenamedComponentAndColumnAreFollowed() {
      goal();
      add(RichTitleTable.TABLE, title(hot(driven("=goal.value", "=" + NAME + ".data.length"),
                                          expression("goal.value"))));

      assembly().renameDepended("goal", "target");

      TextRun run = (TextRun) run(0);
      assertEquals("=target.value", run.getValue().getDValue());
      assembly().renameDepended(NAME, "Orders9");
      assertEquals("=Orders9.data.length", run.getDriver().getDValue());
   }

   private static List<String> titles(List<ViewsheetCommand> sent) {
      return sent.stream()
         .map(c -> c instanceof RefreshVSObjectCommand r ? r.getInfo() :
            c instanceof AddVSObjectCommand a ? a.getModel() : null)
         .filter(BaseTableModel.class::isInstance)
         .map(m -> ((BaseTableModel<?>) m).getTitle())
         .toList();
   }

   private void submit(String value, List<ViewsheetCommand> sent) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      doAnswer(call -> sent.add(call.getArgument(0)))
         .when(dispatcher).sendCommand(any(ViewsheetCommand.class));
      doAnswer(call -> sent.add(call.getArgument(1)))
         .when(dispatcher).sendCommand(any(), any(ViewsheetCommand.class));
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

   private static TextRun driven(String value, String driver) {
      TextRun run = new TextRun("title", value);
      run.setDriver(driver);
      return run;
   }

   private static UserVariable variable() {
      UserVariable variable = new UserVariable("goal");
      variable.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return variable;
   }

   private void add(RichTitleTable kind, RichTitle title) {
      kind.add(chart.chart(), NAME, title);
   }

   private TableDataVSAssembly assembly() {
      return (TableDataVSAssembly) chart.vs().getAssembly(NAME);
   }

   private TableDataVSAssemblyInfo info() {
      return assembly().getTableDataVSAssemblyInfo();
   }

   private TitleRun run(int index) {
      return info().getRichTitle().getRuns().get(index);
   }

   private void view() throws Exception {
      chart.view(NAME);
   }

   private ViewsheetSandbox box() {
      return chart.box();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private RichTitleRequestTrace trace;

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectService objectService;

   private static final String NAME = "Orders1";
}
