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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssemblyEntry;
import inetsoft.uql.asset.AssemblyRef;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.InputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.AddVSObjectCommand;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModel;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * A rich title rule whose threshold reads an input, refreshed by the input's submit.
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
class RichTitleInputSubmitTest {
   @BeforeEach
   void setUp() {
      service = new VSInputService(
         objectService, coreLifecycleService, viewsheetService,
         mock(VSObjectPropertyService.class), mock(VSDialogService.class),
         mock(VSTrapService.class), mock(DataRefModelFactoryService.class),
         mock(VSAssemblyInfoHandler.class), mock(VSColumnHandler.class),
         mock(QueryManagerService.class));
   }

   @AfterEach
   void clearScriptErrors() {
      // a failed title script is recorded on the thread
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void anExpressionThresholdRefreshesTheChartWhenItsInputChanges() {
      TextInputVSAssembly goal = textInput("goal");
      ruledChart(expression("goal.value"));

      assertTrue(viewsRefreshedBy(goal).contains(CHART), viewsRefreshedBy(goal).toString());
   }

   @Test
   void aVariableThresholdRefreshesTheChartWhenItsInputChanges() {
      TextInputVSAssembly limit = textInput("limit");
      ruledChart(limit());

      assertTrue(viewsRefreshedBy(limit).contains(CHART), viewsRefreshedBy(limit).toString());
   }

   @Test
   void aChartWithoutRulesGainsNoDependency() {
      TextInputVSAssembly goal = textInput("goal");
      ChartVSAssembly chart = (ChartVSAssembly) viewsheet().getAssembly(CHART);
      Set<AssemblyRef> plain = new HashSet<>();
      chart.getViewDependeds(plain, false);

      ChartVSAssemblyInfo info = markedChart();
      Set<AssemblyRef> ruleless = new HashSet<>();
      chart.getViewDependeds(ruleless, false);

      assertEquals(plain, ruleless, "a rich title without rules registers nothing new");
      assertFalse(viewsRefreshedBy(goal).contains(CHART));

      info.setRichTitle(null);
      assertFalse(viewsRefreshedBy(goal).contains(CHART));
   }

   @Test
   void aRefreshOffTextInputRecoloursAVariableThresholdOnSubmit() throws Exception {
      textInput("limit");
      ruledChart(limit());
      box().executeView(CHART, true);

      assertEquals(RED, submit("limit", "3"), "Driver 5 > limit 3");
      assertNotEquals(RED, submit("limit", "9"), "Driver 5 is not > limit 9");
      assertEquals(RED, submit("limit", "4"), "Driver 5 > limit 4");
   }

   @Test
   void aRefreshOffTextInputRecoloursABoxThresholdOnSubmit() throws Exception {
      textInput("limit");
      TitleCell cell = markedChart().getRichTitle().getCells().get(0);
      CellBox boxed = new CellBox();
      boxed.setDriver("5");
      RunHighlight hot = rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit());
      hot.setRunBackground(RunColor.fixed(new Color(0xff0000)));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(hot.getName(), hot);
      boxed.setHighlightGroup(group);
      cell.setBox(boxed);
      box().executeView(CHART, true);

      assertEquals(RED, submitBox("limit", "3"), "Driver 5 > limit 3");
      assertNotEquals(RED, submitBox("limit", "9"), "Driver 5 is not > limit 9");
      assertEquals(RED, submitBox("limit", "4"), "Driver 5 > limit 4");
   }

   @Test
   void aRefreshOffTextInputRecoloursAnExpressionThresholdOnSubmit() throws Exception {
      textInput("goal");
      ruledChart(expression("goal.value"));
      box().executeView(CHART, true);

      assertEquals(RED, submit("goal", "3"), "Driver 5 > goal 3");
      assertNotEquals(RED, submit("goal", "9"), "Driver 5 is not > goal 9");
      assertEquals(RED, submit("goal", "4"), "Driver 5 > goal 4");
   }

   @Test
   void aRefreshOffSliderRecoloursAVariableThresholdOnSubmit() throws Exception {
      slider("limit");
      ruledChart(limit());
      box().executeView(CHART, true);

      assertEquals(RED, submit("limit", "3"), "Driver 5 > limit 3");
      assertNotEquals(RED, submit("limit", "9"), "Driver 5 is not > limit 9");
      assertEquals(RED, submit("limit", "4"), "Driver 5 > limit 4");
   }

   @Test
   void aRefreshOffSliderRecoloursAnExpressionThresholdOnSubmit() throws Exception {
      slider("goal");
      ruledChart(expression("goal.selectedObject"));
      box().executeView(CHART, true);

      assertEquals(RED, submit("goal", "3"), "Driver 5 > goal 3");
      assertNotEquals(RED, submit("goal", "9"), "Driver 5 is not > goal 9");
      assertEquals(RED, submit("goal", "4"), "Driver 5 > goal 4");
   }

   @Test
   void aFooterFollowsARefreshOffInputOnSubmitWithAPlainTitle() throws Exception {
      textInput("limit");
      ChartVSAssemblyInfo info = markedChart();
      info.setRichTitle(null);
      TitleRun run = new TextRun("r1", "=limit.value");
      run.setDriver("5");
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit()));
      run.setHighlightGroup(group);
      info.setFooter(FooterFixtures.empty(1));
      FooterFixtures.add(info.getFooter(), 0, 0, run);
      box().executeView(CHART, true);
      assertEquals("9", number(info), "premise");
      assertNull(run.getMatchName(), "premise: 5 is not > 9");

      List<String> drawn = new ArrayList<>();
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      org.mockito.stubbing.Answer<Object> look = call -> {
         for(Object argument : call.getArguments()) {
            if(argument instanceof ViewsheetCommand command &&
               modelOf(command) instanceof VSChartModel)
            {
               drawn.add(number(info) + " " + run.getMatchName());
            }
         }

         return null;
      };
      doAnswer(look).when(dispatcher).sendCommand(any(ViewsheetCommand.class));
      doAnswer(look).when(dispatcher)
         .sendCommand(nullable(String.class), any(ViewsheetCommand.class));

      service.singleApplySelection(viewer.getRuntimeId(), "limit", "3", null, dispatcher, LINK);

      assertFalse(drawn.isEmpty(), "premise: the chart is sent");
      assertEquals(Set.of("3 Hot"), new HashSet<>(drawn), "never the footer before");
   }

   @Test
   void aFootersExpressionThresholdRefreshesTheChart() {
      TextInputVSAssembly goal = textInput("goal");
      ruledChart(expression("goal.value"));
      ChartVSAssemblyInfo info =
         ((ChartVSAssembly) viewsheet().getAssembly(CHART)).getChartInfo();
      info.setFooter(info.getRichTitle());
      info.setRichTitle(null);

      assertTrue(viewsRefreshedBy(goal).contains(CHART), viewsRefreshedBy(goal).toString());
      info.setFooter(null);
      assertFalse(viewsRefreshedBy(goal).contains(CHART), "premise: only the footer reads it");
   }

   private static String number(ChartVSAssemblyInfo info) {
      Object value = ((TextRun) info.getFooter().getRun("r1")).getValue().getRuntimeValue(true);
      return String.valueOf(((Number) value).intValue());
   }

   @Test
   void aFailingTitleScriptDoesNotStopTheSubmit() throws Exception {
      textInput("goal");
      ruledChart(expression("goal.value"));
      TitleCell cell = markedTitle().getCells().get(0);
      cell.getRuns().add(new TextRun("r2", "=if(goal.value < 4) throw new Error('low'); 'vs plan'"));
      TextVSAssembly echo = new TextVSAssembly(viewsheet(), "Echo");
      echo.setTextValue("=goal.value");
      viewsheet().addAssembly(echo);
      box().executeView(CHART, true);

      List<ViewsheetCommand> sent = assertDoesNotThrow(() -> send("goal", "3"));

      assertTrue(sent.stream().map(RichTitleInputSubmitTest::modelOf)
                    .anyMatch(m -> m != null && "Echo".equals(m.getAbsoluteName())),
                 "the text reading the same input is still refreshed");
   }

   @Test
   void aRefreshOffSubmitReadsTheSeriesPresence() throws Exception {
      textInput("limit");
      ruledChart(limit());
      TextRun gone = new TextRun("r2", " Gone");
      gone.setForeground(RunColor.series(SeriesKey.value("Region", "NoSuchValue")));
      gone.setHideWhenEmpty(true);
      markedTitle().getCells().get(0).getRuns().add(gone);
      box().executeView(CHART, true);
      assertTrue(gone.isHidden(), "premise: the value is absent");
      // a stale presence, and no data cached for the update to read
      gone.setSeriesPresent(true);
      box().resetDataMap(CHART);

      List<String> texts = runTexts(lastChartModel(send("limit", "3")));

      assertEquals(List.of("Sales"), texts);
   }

   // the colour of the title's first run in the last chart model the submit sent
   private String submit(String input, String value) throws Exception {
      VSChartModel model = lastChartModel(send(input, value));
      return model.getRichTitle().getCells().get(0).getLines().get(0).getRuns().get(0)
         .getColor();
   }

   // the background of the title's first cell in the last chart model the submit sent
   private String submitBox(String input, String value) throws Exception {
      return lastChartModel(send(input, value)).getRichTitle().getCells().get(0)
         .getBackground();
   }

   private static List<String> runTexts(VSChartModel model) {
      List<String> texts = new ArrayList<>();

      for(ResolvedCell cell : model.getRichTitle().getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               texts.add(run.getText());
            }
         }
      }

      return texts;
   }

   private static VSChartModel lastChartModel(List<ViewsheetCommand> sent) {
      VSChartModel model = sent.stream()
         .map(RichTitleInputSubmitTest::modelOf)
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .filter(m -> CHART.equals(m.getAbsoluteName()))
         .reduce((a, b) -> b)
         .orElseThrow(() -> new AssertionError("the submit sent no chart refresh"));
      assertNotNull(model.getRichTitle(), "premise: the chart draws a rich title");
      return model;
   }

   // the commands a Refresh-off submit of the input sends
   private List<ViewsheetCommand> send(String input, String value) throws Exception {
      List<ViewsheetCommand> sent = new ArrayList<>();
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      doAnswer(call -> sent.add(call.getArgument(0)))
         .when(dispatcher).sendCommand(any(ViewsheetCommand.class));
      doAnswer(call -> sent.add(call.getArgument(1)))
         .when(dispatcher).sendCommand(nullable(String.class), any(ViewsheetCommand.class));

      service.singleApplySelection(viewer.getRuntimeId(), input, value, null, dispatcher, LINK);
      return sent;
   }

   private RichTitle markedTitle() {
      return ((ChartVSAssemblyInfo) viewsheet().getAssembly(CHART).getVSAssemblyInfo())
         .getRichTitle();
   }

   private static VSObjectModel<?> modelOf(ViewsheetCommand command) {
      if(command instanceof AddVSObjectCommand add) {
         return add.getModel();
      }

      return command instanceof RefreshVSObjectCommand refresh ? refresh.getInfo() : null;
   }

   // the assemblies whose view the sandbox refreshes when the input changes
   private Set<String> viewsRefreshedBy(VSAssembly input) {
      Viewsheet vs = viewsheet();
      AssemblyEntry entry = input.getAssemblyEntry();
      return Stream.concat(Arrays.stream(vs.getDependings(entry)),
                           Arrays.stream(vs.getOutputDependings(entry)))
         .filter(ref -> ref.getType() == AssemblyRef.VIEW)
         .map(ref -> ref.getEntry().getAbsoluteName())
         .collect(Collectors.toSet());
   }

   // a text input with Refresh off, the default submit on change, holding 9
   private TextInputVSAssembly textInput(String name) {
      TextInputVSAssembly input = new TextInputVSAssembly(viewsheet(), name);
      input.setDataType(XSchema.DOUBLE);
      input.setSelectedObject(9.0);
      refreshOff(input);
      return input;
   }

   // a slider with Refresh off, the default submit on change, holding 9
   private SliderVSAssembly slider(String name) {
      SliderVSAssembly input = new SliderVSAssembly(viewsheet(), name);
      input.setSelectedObject(9.0);
      refreshOff(input);
      return input;
   }

   private void refreshOff(InputVSAssembly input) {
      InputVSAssemblyInfo info = (InputVSAssemblyInfo) input.getVSAssemblyInfo();
      info.setRefreshValue("false");
      info.setRefresh(false);
      viewsheet().addAssembly(input);
   }

   // the chart's title is one run "Sales" driven by 5, red when Driver > the threshold
   private void ruledChart(Object threshold) {
      ChartVSAssemblyInfo info = markedChart();
      TitleRun run = info.getRichTitle().getRuns().get(0);
      run.setDriver("5");
      RunHighlight hot = rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      hot.setRunForeground(RunColor.fixed(new Color(0xff0000)));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(hot.getName(), hot);
      run.setHighlightGroup(group);
   }

   private ChartVSAssemblyInfo markedChart() {
      ChartVSAssembly chart = (ChartVSAssembly) viewsheet().getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Sales"));
      title.getCells().add(cell);
      info.setRichTitle(title);
      return info;
   }

   private static UserVariable limit() {
      UserVariable var = new UserVariable("limit");
      var.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return var;
   }

   private static ExpressionValue expression(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      return value;
   }

   private Viewsheet viewsheet() {
      return viewer.getRuntimeViewsheet().getViewsheet();
   }

   private ViewsheetSandbox box() {
      return viewer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(true);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectService objectService;
   private VSInputService service;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String RED = "#ff0000";
   private static final String LINK = "http://localhost:8080/sree/";
}
