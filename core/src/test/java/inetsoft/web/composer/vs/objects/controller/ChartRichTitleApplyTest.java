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
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Applying the rich title dialog to a chart of a composer sheet, through the real refresh.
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
class ChartRichTitleApplyTest {
   @BeforeEach
   void setUp() {
      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
   }

   @Test
   void anAppliedDraftDrawsItsExpressions() throws Exception {
      VSChartModel model =
         apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), false);

      assertNotNull(model.getRichTitle(), "premise: the chart draws a rich title");
      assertEquals("$4.82M", model.getRichTitle().getCells().get(2).getLines().get(0)
                      .getRuns().get(0).getText());
   }

   @Test
   void aSingleExpressionConvertedToPlainDrawsItsValue() throws Exception {
      info().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("='Total ' + (40 + 2)")));

      VSChartModel model = apply(null, true);

      assertNull(info().getRichTitle());
      assertEquals("='Total ' + (40 + 2)", info().getTitleValue());
      assertEquals("Total 42", model.getTitle());
   }

   @Test
   void aDraftConvertedToPlainFlattensItsEvaluatedText() throws Exception {
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Old")));

      apply(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")), true);

      assertNull(info().getRichTitle());
      assertEquals("Revenue · Q3 2026 · $4.82M  +12.4%  vs Q2 · Target $4.50M",
                   info().getTitleValue());
   }

   // the chart model of the refresh the event sent
   private VSChartModel apply(RichTitleDraft draft, boolean toPlain) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(draft);
      event.setToPlain(toPlain);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      service.changeRichTitle(composer.getRuntimeId(), event, null, dispatcher);

      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSChartModel.class::isInstance)
         .map(VSChartModel.class::cast)
         .reduce((a, b) -> b)
         .orElseThrow(() -> new AssertionError("no chart refresh was sent"));
   }

   private ChartVSAssemblyInfo info() {
      ChartVSAssembly chart =
         (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   private ComposerObjectService service;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
}
