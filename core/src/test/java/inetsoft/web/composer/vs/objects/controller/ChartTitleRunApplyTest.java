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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The reply to OK in the rich title dialog of a chart whose title scripts change.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunApplyTest {
   @BeforeEach
   void setUp() {
      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      chart.use(all());
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @Test
   void theFirstReplyHasTheScriptedTitleAndItsHeight() throws Exception {
      int design = chart.info().getTitleHeight();
      chart.run("titleRun('title').font = 'Roboto-BOLD-40'; titleRun('amount').value = 7;" +
                   "titleRun('label').value = titleRun('label').value + '*';");
      int scripted = chart.info().getTitleHeight();
      assertTrue(scripted > design, "premise: the script needs a higher lane");
      RichTitle old = chart.info().getRichTitle();

      for(int i = 0; i < 2; i++) {
         VSChartModel reply = apply(draft());
         assertNotSame(old, chart.info().getRichTitle(), "premise: a new title");
         assertEquals(scripted, reply.getRichTitle().getLaneHeight());
         assertEquals(scripted, reply.getTitleFormat().getHeight());
         assertTrue(texts(reply).contains("$7"), texts(reply));
         assertTrue(texts(reply).contains("Label*|"), texts(reply));
      }
   }

   @Test
   void theScriptReadsTheEditedTitle() throws Exception {
      chart.run("titleRun('label').value = titleRun('label').value + '*';");
      RichTitle edited = chart.info().getRichTitle().clone();
      ((TextRun) edited.getRun("r4")).setValue("New");

      assertTrue(texts(apply(RichTitleDrafts.fromRichTitle(edited))).contains("New*|"));
   }

   @Test
   void aFailingScriptStillAppliesTheDraft() throws Exception {
      chart.script("titleRun('amount').value = 7; noSuchThing.x = 1;");

      for(int i = 0; i < 2; i++) {
         assertTrue(texts(apply(draft())).contains("$7"));
         assertEquals(1, errors.size(), "one message each time: " + errors);
         assertTrue(errors.get(0).startsWith(Catalog.getCatalog().getString("Script failed")) &&
                    errors.get(0).contains("noSuchThing"), errors.get(0));
      }

      chart.script("titleRun('amount').value = 7;");
      apply(draft());
      assertTrue(errors.isEmpty(), errors.toString());
   }

   @Test
   void aRenameThatBreaksTheScriptIsReported() throws Exception {
      chart.run("titleRun('label').value = 'x';");
      RichTitle edited = chart.info().getRichTitle().clone();
      edited.getRun("r4").setName("renamed");

      assertTrue(texts(apply(RichTitleDrafts.fromRichTitle(edited))).contains("Label|"));
      assertEquals(1, errors.size(), errors.toString());
   }

   @Test
   void anEditedTargetOfABarIsShown() throws Exception {
      chart.addText("Text9", "Chart1.titleRun('progress1').value = 31;" +
         "Chart1.titleRun('progress1').target = 50;");
      chart.view("Text9");
      assertEquals(0.62, fraction(), 1e-9, "premise");
      apply(draft());
      assertEquals(0.62, fraction(), 1e-9);

      RichTitle edited = chart.info().getRichTitle().clone();
      ((ProgressRun) edited.getRun("r8")).setTarget("=62");
      apply(RichTitleDrafts.fromRichTitle(edited));
      assertEquals(0.5, fraction(), 1e-9, "the script's value on the new target");
      chart.view("Text9");
      assertEquals(0.62, fraction(), 1e-9);
   }

   private double fraction() {
      return chart.content().get("r8").getProgress().fraction();
   }

   @Test
   void theWritesOfOtherScriptsStay() throws Exception {
      chart.addText("Text9", "Chart1.titleRun('amount').value = 7;" +
         "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';" +
         "Chart1.titleCell(0, 0).background = 'good';");
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      chart.vs().getViewsheetInfo().setOnLoad("Chart1.titleRun('title').color = 'bad';");
      chart.box().prepareForExport();
      chart.view("Text9");
      RichTitle edited = chart.info().getRichTitle().clone();
      ((TextRun) edited.getRun("r4")).setValue("New");

      String reply = texts(apply(RichTitleDrafts.fromRichTitle(edited)));

      assertTrue(reply.contains("$7"), reply);
      assertTrue(reply.contains("New|"), "not the text made from the old one: " + reply);
      assertEquals(Tone.BAD.ink(false), chart.content().get("title").getColor());
      assertNotNull(chart.info().getRuntimeRichTitle().getCell(0, 0).getBox());

      chart.view("Text9");
      assertEquals("New*", chart.text("r4"));
      chart.vs().getAssembly("Text9").getVSAssemblyInfo().setScript("");
      chart.view("Text9");
      assertEquals("$4,820,000", chart.text("r1"), "still Text9's writes");
   }

   // what the chart's script reads builds a plot from the data fetched before the edit
   @ParameterizedTest
   @ValueSource(strings = {
      "", "var x = 1;", "var g = graph;", "var d = dataset;", "var g = graph; var d = dataset;",
      "titleRun('title').font = 'Roboto-BOLD-40'; var g = graph;",
      "titleRun('label').value = 'x' + dataset.getRowCount();"
   })
   void aFailingExpressionFailsThePlotWhateverTheScriptReads(String script) throws Exception {
      chart.run(script);
      assertNotNull(plot().getEGraph(), "premise: a healthy title");
      RichTitle edited = chart.info().getRichTitle().clone();
      ((TextRun) edited.getRun("r1")).setValue("=noSuchThing.x");

      apply(RichTitleDrafts.fromRichTitle(edited));

      for(int i = 0; i < 2; i++) {
         Exception ex = assertThrows(Exception.class, this::plot, "request " + i);
         assertTrue(String.valueOf(ex.getMessage()).contains("noSuchThing"), ex.toString());
      }

      apply(draft("=5"));
      assertNotNull(plot().getEGraph(), "and draws again once it works");
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "", "var x = 1;", "var g = graph;", "var d = dataset;", "var g = graph; var d = dataset;"
   })
   void aWorkingChartKeepsItsDataAndDrawsThePlotOfItsNewHeight(String read) throws Exception {
      chart.view();
      plot();
      Object data = chart.box().getData(CHART, false, DataMap.NORMAL);
      assertNotNull(data, "premise");
      chart.script("titleRun('title').font = 'Roboto-BOLD-40';" + read);

      VSChartModel reply = apply(draft());

      assertSame(data, chart.box().getData(CHART, false, DataMap.NORMAL));
      int height = reply.getRichTitle().getLaneHeight();
      assertEquals(height, chart.info().getTitleHeight(), "the first reply has the height");
      VGraphPair drawn = plot();
      assertSame(data, chart.box().getData(CHART, false, DataMap.NORMAL));
      assertEquals(VSUtil.getContentSize(chart.chart(), null), drawn.getContentSize());
      chart.box().clearGraph(CHART);
      assertEquals(plot().getContentSize(), drawn.getContentSize());
   }

   private VGraphPair plot() throws Exception {
      return chart.box().getVGraphPair(CHART, true, chart.info().getMaxSize());
   }

   private RichTitleDraft draft(String amount) {
      RichTitle edited = chart.info().getRichTitle().clone();
      ((TextRun) edited.getRun("r1")).setValue(amount);
      return RichTitleDrafts.fromRichTitle(edited);
   }

   private RichTitleDraft draft() {
      return RichTitleDrafts.fromRichTitle(chart.info().getRichTitle());
   }

   private static String texts(VSChartModel model) {
      StringBuilder text = new StringBuilder();
      model.getRichTitle().getCells().stream()
         .flatMap(c -> c.getLines().stream()).flatMap(l -> l.getRuns().stream())
         .forEach(r -> text.append(r.getText()).append('|'));
      return text.toString();
   }

   // the first chart model the reply to OK carries
   private VSChartModel apply(RichTitleDraft draft) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(draft);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      service.changeRichTitle(composer.getRuntimeId(), event, null, dispatcher);

      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      errors.clear();
      commands.getAllValues().stream().filter(MessageCommand.class::isInstance)
         .map(MessageCommand.class::cast)
         .filter(c -> c.getType() == MessageCommand.Type.ERROR)
         .forEach(c -> errors.add(c.getMessage()));
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .findFirst()
         .orElseThrow(() -> new AssertionError("no chart refresh was sent"));
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   private ComposerObjectService service;
   private final List<String> errors = new ArrayList<>();
}
