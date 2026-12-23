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
package inetsoft.report.composition.execution;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.RichTitleRequestTrace.script;
import static inetsoft.report.composition.execution.RichTitleRequestTrace.step;
import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * How often, and in which order, the requests of a dashboard run a title's values, test its
 * rules, update its component and fetch its data. One letter each: v and w the values of the
 * first and the second run, t the threshold of a rule, s the component's script, U an update of
 * the component and F a fetch of its data.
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
class RichTitleEvaluationCountTest {
   @BeforeEach
   void setUp() {
      trace = new RichTitleRequestTrace(viewsheet());
      TextInputVSAssembly goal = new TextInputVSAssembly(viewsheet(), "goal");
      goal.setDataType(XSchema.DOUBLE);
      goal.setSelectedObject(9.0);
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefreshValue("false");
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefresh(false);
      viewsheet().addAssembly(goal);
   }

   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void aChartsTitle() throws Exception {
      chart().setRichTitle(title(step("v", "'Sales'"), step("w", "' now'")));

      assertEquals(CHART_COUNTS, counts(CHART));
   }

   @Test
   void aChartsTitleThatReadsTheDateComparison() throws Exception {
      chart().setRichTitle(title(step("v", "'Sales'"),
                                 step("w", "this.dateComparison.label()")));

      assertEquals(COMPARING_COUNTS, counts(CHART));
   }

   @Test
   void aChartsTitleThatReadsItsSeries() throws Exception {
      RichTitle title = title(step("v", "'Sales'"), step("w", "' now'"));
      title.getRuns().get(0).setForeground(
         RunColor.series(SeriesKey.value("Region", "USA East")));
      title.getRuns().get(0).setHideWhenEmpty(true);
      chart().setRichTitle(title);

      assertEquals(SERIES_COUNTS, counts(CHART));
   }

   @Test
   void aScriptedChartsTitle() throws Exception {
      chart().setRichTitle(title(step("v", "'Sales'"), step("w", "' now'")));
      chart().setScript(script("s") + "title = 'Written';");
      chart().setScriptEnabled(true);

      assertEquals(SCRIPTED_COUNTS, counts(CHART));
   }

   @Test
   void aChartsPlainTitle() throws Exception {
      chart().setTitleValue(step("v", "'Sales'"));

      assertEquals(PLAIN_COUNTS, counts(CHART));
   }

   @Test
   void aTablesPlainTitle() throws Exception {
      table().setTitleValue(step("v", "'Sales'"));

      assertEquals(TABLE_COUNTS, counts(TABLE));
   }

   private String counts(String name) throws Exception {
      StringBuilder counts = new StringBuilder();
      box().resetDataMap(name);
      box().clearGraph(name);
      count(counts, "view", name, () -> box().executeView(name, true));
      count(counts, "view again", name, () -> box().executeView(name, false));
      count(counts, "update", name, () -> box().updateAssembly(name));
      count(counts, "data", name, () -> box().getData(name));
      count(counts, "data again", name, () -> box().getData(name));
      count(counts, "export values", name, () -> box().executeViewDynamicValues(
         name, viewsheet().getAssembly(name)));
      count(counts, "reset", name, () -> box().reset(new ChangedAssemblyList()));

      if(CHART.equals(name)) {
         count(counts, "plot", name, () -> box().getVGraphPair(name));
         count(counts, "preview", name, () -> preview(name));
      }

      count(counts, "submit", name, () -> submit("3"));

      if(CHART.equals(name)) {
         count(counts, "apply", name, () -> apply(name));
      }

      return counts.toString();
   }

   // appends a line of what the request ran for the component
   private void count(StringBuilder counts, String request, String name,
                      RichTitleRequestTrace.Request run)
      throws Exception
   {
      counts.append(request).append(": ").append(trace.of(name, run)).append('\n');
   }

   private void submit(String value) throws Exception {
      new VSInputService(
         objectService, coreLifecycleService, viewsheetService,
         mock(VSObjectPropertyService.class), mock(VSDialogService.class),
         mock(VSTrapService.class), mock(DataRefModelFactoryService.class),
         mock(VSAssemblyInfoHandler.class), mock(VSColumnHandler.class),
         mock(QueryManagerService.class))
         .singleApplySelection(viewer.getRuntimeId(), "goal", value, null,
                               mock(CommandDispatcher.class), "http://localhost:8080/sree/");
   }

   private void preview(String name) throws Exception {
      RichTitle title = chart().getRichTitle();
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(title == null ? RichTitleDrafts.fromPlain(chart().getTitleValue()) :
                          RichTitleDrafts.fromRichTitle(title));
      new RichTitleDialogService(viewsheetService)
         .preview(viewer.getRuntimeId(), name, request, null);
   }

   private void apply(String name) throws Exception {
      RichTitle title = chart().getRichTitle();
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(name);
      event.setDraft(title == null ? RichTitleDrafts.fromPlain(chart().getTitleValue()) :
                        RichTitleDrafts.fromRichTitle(title));
      new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class))
         .changeRichTitle(viewer.getRuntimeId(), event, null, mock(CommandDispatcher.class));
   }

   // two text runs; the first has a rule whose threshold reads the input
   private static RichTitle title(String first, String second) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun ruled = new TextRun("title", first);
      ruled.setDriver("5");
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression(step("t", "goal.value").substring(1));
      RunHighlight hot = rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(hot.getName(), hot);
      ruled.setHighlightGroup(group);
      cell.getRuns().add(ruled);
      cell.getRuns().add(new TextRun("r2", second));
      title.getCells().add(cell);
      return title;
   }

   private ChartVSAssemblyInfo chart() {
      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) viewsheet().getAssembly(CHART).getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      return info;
   }

   // a table of the chart's data
   private TableVSAssemblyInfo table() {
      Viewsheet vs = viewsheet();
      String source = ((ChartVSAssembly) vs.getAssembly(CHART)).getTableName();
      TableVSAssembly table = new TableVSAssembly(vs, TABLE);
      table.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, source));
      TableAssembly data = (TableAssembly) vs.getBaseWorksheet().getAssembly(source);
      table.setColumnSelection((ColumnSelection) data.getColumnSelection(true).clone());
      vs.addAssembly(table);
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) table.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      return info;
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
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectService objectService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   private RichTitleRequestTrace trace;

   private static final String CHART = "Chart1";
   private static final String TABLE = "Table1";
   private static final String CHART_COUNTS = """
      view: vwtU
      view again: none
      update: vwtU
      data: vwtUF
      data again: none
      export values: none
      reset: vwtU
      plot: vwtUFvwtUF
      preview: vwt
      submit: vwtUvwtU
      apply: vwt
      """;
   private static final String COMPARING_COUNTS = """
      view: UvwtU
      view again: none
      update: UvwtU
      data: UvwtUF
      data again: none
      export values: none
      reset: UvwtU
      plot: UvwtUFUvwtUF
      preview: vwt
      submit: UvwtUUvwtU
      apply: vwt
      """;
   private static final String SERIES_COUNTS = """
      view: vwtvwtUFU
      view again: none
      update: vwtU
      data: none
      data again: none
      export values: none
      reset: vwtvwtUFU
      plot: vwtUF
      preview: vwt
      submit: vwtUvwtU
      apply: vwtvwtUF
      """;
   private static final String SCRIPTED_COUNTS = """
      view: vwtUst
      view again: none
      update: vwtU
      data: vwtUF
      data again: none
      export values: none
      reset: vwtUst
      plot: vwtUFvwtUFstst
      preview: vwt
      submit: vwtUvwtU
      apply: vwtst
      """;
   private static final String PLAIN_COUNTS = """
      view: vU
      view again: none
      update: vU
      data: vUF
      data again: none
      export values: none
      reset: vU
      plot: vUFvUF
      preview: v
      submit: none
      apply: v
      """;
   private static final String TABLE_COUNTS = """
      view: vU
      view again: none
      update: U
      data: UF
      data again: none
      export values: v
      reset: UvU
      submit: none
      """;
}
