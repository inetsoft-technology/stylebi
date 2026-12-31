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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.composition.execution.RichTitleTestHost.HostInfo;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.table.VSTableModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Optional;

import static inetsoft.report.composition.execution.RichTitleTestHost.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The rich title dialog on an assembly that is not a chart, and on a classic table, which has none.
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
class RichTitleHostDialogTest {
   @BeforeEach
   void setUp() {
      service = new RichTitleDialogService(viewsheetService);
      composerService = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
   }

   @Test
   void theModelHoldsThePlainOrTheStoredTitle() throws Exception {
      HostInfo info = host(null);
      info.setTitleValue("Orders");
      info.setScript("title = 'x'; titleRun('label').value = 1;");
      info.setScriptEnabled(true);

      RichTitleDialogModel model = service.getModel(id(), HOST, null);

      assertFalse(model.isRich());
      assertEquals(List.of("Orders"), texts(RichTitleDrafts.toRichTitle(model.getDraft())));
      assertTrue(model.isScriptSetsTitle());
      assertEquals(List.of("label"), model.getScriptRunNames());

      RichTitle stored = title(new TextRun("title", "Stored"));
      info.setRichTitle(stored);
      model = service.getModel(id(), HOST, null);

      assertTrue(model.isRich());
      assertEquals(stored, RichTitleDrafts.toRichTitle(model.getDraft()));
      assertNotNull(service.getTextValues(id(), HOST, null));
      assertNull(service.getComparison(id(), HOST, null), "it has no date comparison");
   }

   @Test
   void aPreviewResolvesTheDraftWithoutAPlot() throws Exception {
      HostInfo info = host(title(new TextRun("title", "Stored")));
      ViewsheetSandbox box = spy(chart.box());
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      RichTitle draft = title(hot(driven(), expression("3 + 1")), new KeyRun("r2"),
                              new TextRun("r3", "=noSuchThing.value"));
      draft.getRuns().get(0).setForeground(RunColor.series(SeriesKey.value("Region", "East")));
      RichTitlePreviewRequest request = request(draft);
      request.setWidth(420);
      request.setUserTitleHeight(true);
      request.setTitleHeight(10);
      request.setOpenedPlain(false);

      RichTitlePreviewModel model =
         new RichTitleDialogService(engine).preview(id(), HOST, request, null);

      ResolvedRun first = model.getTitle().getCells().get(0).getLines().get(0).getRuns().get(0);
      assertEquals("Sales", first.getText());
      assertEquals("#ff0000", first.getColor());
      assertEquals(info.getRichTitleLaneWidth(420), model.getLaneWidth());
      assertEquals(10, model.getSetHeight());
      assertTrue(model.isTooTall());
      assertEquals(1, model.getRuns().get(2).getFindings().size());
      assertTrue(model.getSeries().isEmpty());
      assertFalse(model.isColorLegendShown());
      assertFalse(model.isLegendOffer());
      assertFalse(model.isKeyEmpty());
      assertNull(model.getLegendSymbols());
      verify(box, never()).getVGraphPair(any(), anyBoolean(), any());
      assertEquals(List.of("Stored"), texts(info.getRichTitle()), "the stored title is untouched");
   }

   @Test
   void thePreviewSpeaksTheHostsPoints() throws Exception {
      HostInfo info = host(title(new TextRun("title", "Revenue")));
      RichTitlePreviewRequest request =
         request(title(new TextRun("title", "Revenue"), new TrendRun("r2", TrendRun.Type.LINE)));

      assertEquals("Revenue", service.preview(id(), HOST, request, null).getSpoken());

      info.setTrendPoints(new TrendPoints(List.of(10d, 20d, 30d),
                                          new XFormatInfo(XConstants.DECIMAL_FORMAT, "0")));

      assertEquals("Revenue trend from 10 to 30",
                   service.preview(id(), HOST, request, null).getSpoken());
   }

   @Test
   void anAppliedDraftIsRunMatchedAndKeepsTheData() throws Exception {
      HostInfo info = host(null);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(55);
      Object data = chart.box().getData(HOST);
      assertNotNull(data, "premise: the table has data");

      apply(title(hot(driven(), 4), new TextRun("r2", "=noSuchThing.value")), false);

      TitleRun run = info().getRichTitle().getRuns().get(0);
      assertEquals("Hot", run.getMatchName());
      assertEquals("Sales" + TextRun.DEFAULT_NULL_TEXT, info().getTitle());
      assertFalse(info().isUserTitleHeight(), "a first rich title sets its own height");
      assertSame(data, chart.box().getData(HOST, false, DataMap.NORMAL),
                 "a failing value does not reset the data");
   }

   @Test
   void theScriptWritesToAnAppliedTitle() throws Exception {
      HostInfo info = host(null);
      info.setScript("title = 'Written';");
      info.setScriptEnabled(true);

      VSTableModel model = apply(title(driven()), false);

      assertEquals("Written", info().getTitle());
      assertEquals("Written", model.getTitle());
   }

   @Test
   void anExpressionConvertedToPlainDrawsItsValue() throws Exception {
      host(title(new TextRun("title", "='Total ' + (40 + 2)")));

      VSTableModel model = apply(null, true);

      assertNull(info().getRichTitle());
      assertEquals("='Total ' + (40 + 2)", info().getTitleValue());
      assertEquals("Total 42", model.getTitle());
   }

   @Test
   void theTextIdRowsOfTheHostAreListed() {
      host(title(new TextRun("title", "Stored"), new TextRun("r2", " now")));
      VSAssemblyInfoHandler handler = mock(VSAssemblyInfoHandler.class, CALLS_REAL_METHODS);

      assertEquals(RichTitleLocalization.rows(info().getRichTitle()).size(),
                   handler.getLocalizationRows(chart.vs().getAssembly(HOST)).size());
      assertFalse(handler.getLocalizationRows(chart.vs().getAssembly(HOST)).isEmpty());
      assertTrue(handler.getLocalizationRows(table()).isEmpty());
   }

   @Test
   void aClassicTableHasNoRichTitle() throws Exception {
      TableVSAssembly table = table();
      table.getVSAssemblyInfo().setVizMark(null);
      table.setTitleValue("Orders");
      ChangeRichTitleEvent event = event(title(driven()), false);
      event.setName(table.getName());
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      assertNull(service.getModel(id(), table.getName(), null));
      assertNull(service.preview(id(), table.getName(), request(title(driven())), null));
      assertNull(service.getComparison(id(), table.getName(), null));
      assertTrue(service.getTextValues(id(), table.getName(), null).isEmpty());
      composerService.changeRichTitle(id(), event, null, dispatcher);

      verifyNoInteractions(dispatcher);
      assertEquals("Orders", ((inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo)
         table.getVSAssemblyInfo()).getTitleValue());
      assertFalse(TitleRunScriptFixture.xml(table).contains("<richTitle"));
   }

   private VSTableModel apply(RichTitle title, boolean toPlain) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      composerService.changeRichTitle(id(), event(title, toPlain), null, dispatcher);
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(VSTableModel.class::isInstance)
         .map(VSTableModel.class::cast)
         .reduce((a, b) -> b)
         .orElseThrow(() -> new AssertionError("no refresh was sent"));
   }

   private static ChangeRichTitleEvent event(RichTitle title, boolean toPlain) {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(HOST);
      event.setDraft(title == null ? null : RichTitleDrafts.fromRichTitle(title));
      event.setToPlain(toPlain);
      // a host without legends ignores it
      event.setHideColorLegend(true);
      return event;
   }

   private static RichTitlePreviewRequest request(RichTitle title) {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromRichTitle(title));
      return request;
   }

   private static TextRun driven() {
      TextRun run = new TextRun("title", "='Sales'");
      run.setDriver("5");
      return run;
   }

   private static List<String> texts(RichTitle title) {
      return title.getRuns().stream().map(TextRun.class::cast)
         .map(run -> run.getValue().getDValue()).toList();
   }

   private HostInfo host(RichTitle title) {
      return RichTitleTestHost.add(chart.chart(), HOST, title).getHostInfo();
   }

   private TableVSAssembly table() {
      VSAssembly table = chart.vs().getAssembly("Plain1");
      return table != null ? (TableVSAssembly) table :
         bind(chart.chart(), new TableVSAssembly(chart.vs(), "Plain1"));
   }

   private HostInfo info() {
      return (HostInfo) chart.vs().getAssembly(HOST).getVSAssemblyInfo();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private RichTitleDialogService service;
   private ComposerObjectService composerService;

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;

   private static final String HOST = "Host1";
}
