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
package inetsoft.web.viewsheet.service;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.test.*;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * What a refresh of the open dashboard keeps and drops of what scripts wrote to a rich title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunRefreshTest {
   @BeforeEach
   void setUp() throws Exception {
      chart.use(all());
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      chart.vs().getViewsheetInfo().setOnLoad(
         "Chart1.titleRun('label').value = Chart1.titleRun('label').value + '*';");
      chart.script("titleRun('title').value = titleRun('title').value + ' YTD';");
      refresh();
      // as an onClick script does
      chart.box().getScope().execute("Chart1.titleRun('amount').value = 7;",
                                     ViewsheetScope.VIEWSHEET_SCRIPTABLE);
      assertShown("Label*", "Revenue YTD", "$7");
   }

   @AfterEach
   void tearDown() {
      ViewsheetSandbox.exportRefresh.remove();
      ViewsheetSandbox.keepRuntimeValuesRefresh.remove();
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @Test
   void aRefreshDropsWhatNoScriptWritesAgain() throws Exception {
      refresh();
      assertShown("Label*", "Revenue YTD", "$4,820,000");
   }

   @Test
   void theRefreshBeforeAnExportKeepsWhatIsShown() throws Exception {
      ViewsheetSandbox.exportRefresh.set(true);

      for(int i = 0; i < 2; i++) {
         refresh();
         assertShown("Label*", "Revenue YTD", "$7");
      }
   }

   @Test
   void aRefreshThatKeepsRuntimeValuesDoesNotRepeatAnAppend() throws Exception {
      ViewsheetSandbox.keepRuntimeValuesRefresh.set(true);

      for(int i = 0; i < 2; i++) {
         refresh();
         assertShown("Label*", "Revenue YTD", "$7");
      }
   }

   @Test
   void aTitleAnEmbedHidesStaysHiddenAndScriptable() throws Exception {
      EmbedAssemblyInfo embed = new EmbedAssemblyInfo();
      embed.setAssemblyName(CHART);
      embed.setHideChartTitle(true);
      chart.rvs().putEmbedAssemblyInfo(CHART, embed);

      for(int i = 0; i < 2; i++) {
         VSChartModel model = refresh();
         assertFalse(chart.info().isTitleVisible());
         assertFalse(model.isTitleVisible());
         assertShown("Label*", "Revenue YTD", "$4,820,000");
      }
   }

   private void assertShown(String label, String title, String amount) {
      assertEquals(label, chart.text("r4"));
      assertEquals(title, chart.text("title"));
      assertEquals(amount, chart.text("r1"));
   }

   // the whole dashboard, as a manual or an export's refresh
   private VSChartModel refresh() throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.iterator()).thenAnswer(call -> List.of().iterator());
      coreLifecycleService.refreshViewsheet(
         chart.rvs(), composer.getRuntimeId(), "", dispatcher, false, true, true,
         coreLifecycleService.createList(false, dispatcher, chart.rvs(), null));
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeast(0)).sendCommand(any(), commands.capture());
      verify(dispatcher, atLeast(0)).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .reduce((a, b) -> b)
         .orElse(null);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   @Autowired
   private CoreLifecycleService coreLifecycleService;
}
