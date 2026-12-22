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
package inetsoft.report.composition;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TextInputVSAssembly;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.viewsheet.controller.UndoRedoService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.vswizard.service.WizardViewsheetService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * What scripts write to a rich title reaches no saved sheet, bookmark, dialog or undo step.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunCheckpointTest {
   @BeforeEach
   void setUp() {
      chart.use(all());
      goal = new TextInputVSAssembly(chart.vs(), "goal");
      goal.setSelectedObject(5);
      chart.vs().addAssembly(goal);
      chart.script(SCRIPT);
   }

   @AfterEach
   void tearDown() {
      Tool.getUserMessage();
   }

   @Test
   void nothingScriptedIsInTheSheetTheBookmarkOrTheDialog() throws Exception {
      chart.view();
      RichTitle design = chart.info().getRichTitle().clone();
      String xml = xml(chart.chart());
      String bookmark = state(true);

      goal.setSelectedObject(20);
      chart.view();
      assertEquals("SCRIPTED", chart.text("title"), "premise: the script wrote");
      assertEquals("SCRIPTED", chart.info().getSpokenTitle(), "premise");

      assertSameXml(xml, xml(chart.chart()));
      assertEquals(design, chart.info().getRichTitle());
      assertEquals(dialog(design), dialog(chart.info().getRichTitle()));

      goal.setSelectedObject(5);
      assertEquals(bookmark, state(true), "the bookmark is the same but for the input");
      goal.setSelectedObject(20);
      assertFalse(state(true).contains("SCRIPTED"));
      assertFalse(state(false).contains("SCRIPTED"));
      assertFalse(sheet().contains("SCRIPTED"), "only the script itself holds it");
   }

   // the title as the dialog opens and applies it
   private static RichTitle dialog(RichTitle title) {
      return RichTitleDrafts.toRichTitle(RichTitleDrafts.fromRichTitle(title));
   }

   private String state(boolean runtime) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      chart.vs().writeState(writer, runtime);
      writer.flush();
      return buffer.toString();
   }

   private String sheet() {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      chart.vs().writeXML(writer);
      writer.flush();
      return buffer.toString().replaceAll("(?s)<script>.*?</script>", "");
   }

   @Test
   void undoAndRedoEndInARefreshThatDropsTheWrites() throws Exception {
      RuntimeViewsheet rvs = chart.rvs();
      chart.view();
      checkpoint(rvs);
      setGoal(20);
      chart.view();
      assertEquals("SCRIPTED", chart.text("title"), "premise: the checkpoint is scripted");
      checkpoint(rvs);
      chart.info().getRichTitle().getRun("title").setName("heading");
      setGoal(5);
      checkpoint(rvs);

      UndoRedoService service = new UndoRedoService(
         coreLifecycleService, objectTreeService, mock(VSAssemblyInfoHandler.class),
         viewsheetService, mock(WizardViewsheetService.class));
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.iterator()).thenAnswer(call -> java.util.List.of().iterator());

      service.undo(rvs.getID(), null, "", dispatcher);
      assertEquals("title", names(chart.info().getRichTitle()), "the rename is undone");
      assertEquals("SCRIPTED", chart.text("title"), "the script runs on the restored goal");

      service.undo(rvs.getID(), null, "", dispatcher);
      assertEquals("Revenue", chart.text("title"));
      assertFalse(chart.info().getRichTitle().hasOverrides());

      service.redo(rvs.getID(), null, "", dispatcher);
      assertEquals("SCRIPTED", chart.text("title"));
      service.redo(rvs.getID(), null, "", dispatcher);
      assertEquals("heading", names(chart.info().getRichTitle()));
      assertEquals("Revenue", chart.text("title"));
      assertFalse(chart.info().getRichTitle().hasOverrides());
   }

   @Test
   void aRefreshDropsWhatAnotherWriterLeft() throws Exception {
      chart.eval("titleRun('title').value = 'left'");
      assertEquals("left", chart.text("title"), "premise");
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.iterator()).thenAnswer(call -> java.util.List.of().iterator());

      coreLifecycleService.refreshViewsheet(chart.rvs(), chart.rvs().getID(), "", dispatcher,
                                            false, false, true, new ChangedAssemblyList());

      assertEquals("Revenue", chart.text("title"));
   }

   // the name the run with the ID "title" goes by
   private static String names(RichTitle title) {
      return title.runNames().get(title.getRun("title"));
   }

   private void setGoal(int value) {
      ((TextInputVSAssembly) chart.vs().getAssembly("goal")).setSelectedObject(value);
   }

   private static void checkpoint(RuntimeViewsheet rvs) {
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private TextInputVSAssembly goal;
   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectTreeService objectTreeService;

   private static final String SCRIPT = "if(goal.value > 10) { " +
      "titleRun('title').value = 'SCRIPTED'; titleRun('amount').color = 'bad'; " +
      "titleRun('amount').font = 'Roboto-BOLD-22'; titleRun('amount').format = '0.0'; " +
      "titleRun('amount').nullText = 'SCRIPTED'; titleRun('badge1').polarity = 'higherWorse'; " +
      "titleRun('badge1').driver = 'SCRIPTED'; titleRun('info1').tooltip = 'SCRIPTED'; " +
      "titleRun('info1').shape = 'dot'; titleRun('legend1').visible = false; " +
      "titleRun('progress1').value = 'SCRIPTED'; titleRun('progress1').target = 'SCRIPTED'; " +
      "titleRun('progress1').track = 'bad'; titleRun('progress1').nullText = 'SCRIPTED'; " +
      "titleCell(0, 0).background = 'good'; titleCell(1, 2).maxLines = 2; " +
      "titleAltText = 'SCRIPTED'; }";
}
