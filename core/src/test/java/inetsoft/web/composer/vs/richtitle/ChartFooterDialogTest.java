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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import inetsoft.web.composer.model.vs.ChartGeneralPaneModel;
import inetsoft.web.composer.model.vs.ChartPropertyDialogModel;
import inetsoft.web.composer.model.vs.OutputColumnRefModel;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.dialog.ChartPropertyDialogService;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.composer.vs.objects.event.ChangeChartFooterEvent;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Dimension;
import java.awt.Point;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The footer dialog of a composer chart: what it opens on, its preview, and applying, removing and
 * undoing a footer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartFooterDialogTest {
   @BeforeEach
   void setUp() {
      dialog = new RichTitleDialogService(viewsheetService);
      service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      info.setPixelSize(new Dimension(500, 400));
   }

   @Test
   void theDialogOpensOnTheStoredFooterOrANewOne() throws Exception {
      RichTitleDialogModel model = dialog.getFooterModel(id(), CHART, null);

      assertFalse(model.isRich());
      assertEquals("r1", model.getDraft().getCells().get(0).getRuns().get(0).getId());
      assertNull(info().getFooter(), "opening stores nothing");

      RichTitle footer = FooterFixtures.twoRows();
      info().setFooter(footer);
      model = dialog.getFooterModel(id(), CHART, null);

      assertTrue(model.isRich());
      assertEquals(footer, RichTitleDrafts.toFooter(model.getDraft()));
      assertFalse(model.isScriptSetsTitle());
      assertNull(model.getScriptRunNames());
   }

   @Test
   void aClassicChartHasNoFooterDialog() throws Exception {
      info().setFooter(FooterFixtures.texts("Kept"));
      info().setVizMark(null);

      assertNull(dialog.getFooterModel(id(), CHART, null));
      assertNull(preview(FooterFixtures.texts("New")));
      assertTrue(apply(FooterFixtures.texts("New")).isEmpty());
      assertTrue(apply(null).isEmpty());
      assertEquals(FooterFixtures.texts("Kept"), info().getFooter());
      assertNull(dialog.getFooterModel(id(), "NoChart", null));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void thePreviewIsWhatTheChartLaysOut(boolean rich) throws Exception {
      if(rich) {
         info().setRichTitle(RichTitleFixtures.pattern("B"));
      }

      RichTitle footer = FooterFixtures.texts("Rate = ", "=100 + 28", " of 185");
      FooterFixtures.add(footer, 0, 1, new TextRun("r9", "Source: Billing"));

      RichTitlePreviewModel preview = preview(footer);

      assertNull(info().getFooter(), "a preview stores nothing");
      apply(footer);
      ResolvedRichTitle drawn = info().resolveFooter(500, 400, false, false);
      assertEquals("Rate = 128 of 185|Source: Billing", FooterFixtures.drawn(drawn));
      assertEquals(json(drawn), json(preview.getTitle()));
      assertEquals(drawn.getLaneHeight(), preview.getLaneHeight());
      assertEquals(drawn.getWidth(), preview.getLaneWidth());
      assertEquals("Rate = 128 of 185 \u00b7 Source: Billing", preview.getFlatText());
      assertEquals(info().getSpokenFooter(), preview.getSpoken());
      assertEquals("#" + Integer.toHexString(Tone.MUTED.ink(false).getRGB() & 0xffffff),
                   preview.getTitleInk());
      assertFalse(preview.isDropped());
      assertFalse(preview.isNoTime());
      assertFalse(json(preview).contains("dropped"), "written only when true");
   }

   // also when it is too small for the chart
   @Test
   void thePreviewHasTheInkOfTheAuthorsBackground() throws Exception {
      info().getFormat().getUserDefinedFormat().setBackgroundValue("#222222");
      RichTitlePreviewRequest request = request(FooterFixtures.texts("Source"));
      String ink = "#" + Integer.toHexString(Tone.MUTED.ink(true).getRGB() & 0xffffff);

      for(int height : new int[] { 400, 60 }) {
         request.setHeight(height);
         RichTitlePreviewModel preview = dialog.preview(id(), CHART, request, null);

         assertEquals(height == 60, preview.isDropped(), "premise");
         assertEquals(ink, preview.getTitle().getCells().get(0).getLines().get(0).getRuns()
            .get(0).getColor());
         assertEquals(ink, preview.getTitleInk());
         assertEquals("#222222", preview.getBackground());
         assertTrue(preview.isDark(), "the tones to choose from");
      }
   }

   @Test
   void theUnsavedSizeAndTitleDecideWhetherItFits() throws Exception {
      RichTitlePreviewRequest request = request(FooterFixtures.texts("Source: Billing"));
      request.setWidth(300);
      request.setHeight(70);
      RichTitleDraft.Padding padding = new RichTitleDraft.Padding();
      padding.setLeft(30);
      padding.setRight(20);
      request.setPadding(padding);

      RichTitlePreviewModel small = dialog.preview(id(), CHART, request, null);

      assertTrue(small.isDropped());
      assertEquals("Source: Billing", FooterFixtures.drawn(small.getTitle()),
                   "the author still sees it");
      assertEquals(250, small.getLaneWidth());
      assertEquals(new Dimension(500, 400), info().getPixelSize());

      // one height that fits only without the title
      int height = 70;

      while(dialog.preview(id(), CHART, request, null).isDropped()) {
         request.setHeight(++height);
         assertTrue(height < 400);
      }

      request.setHeight(height - 1);
      request.setTitleVisible(false);
      assertFalse(dialog.preview(id(), CHART, request, null).isDropped());
      assertTrue(info().isTitleVisible());
   }

   @Test
   void theDropMatchesTheChart() throws Exception {
      RichTitle footer = FooterFixtures.twoRows();
      info().setFooter(footer);

      for(int height = 60; height < 260; height += 7) {
         RichTitlePreviewRequest request = request(footer);
         request.setHeight(height);
         assertEquals(info().getFooterBand(500, height, false) == 0,
                      dialog.preview(id(), CHART, request, null).isDropped(), "height " + height);
      }
   }

   @Test
   void anEmptyFooterPreviewsNothing() throws Exception {
      RichTitlePreviewModel preview = preview(RichTitleDrafts.toRichTitle(
         RichTitleDrafts.fromFooter(null)));

      assertNotNull(preview);
      assertNull(preview.getTitle());
      assertEquals(0, preview.getLaneHeight());
      assertFalse(preview.isDropped());
      assertNull(preview.getSpoken());
   }

   @Test
   void thePreviewShowsWhenTheDataWasRead() throws Exception {
      // embedded data has no time
      RichTitlePreviewModel none = preview(FooterFixtures.updated());
      assertTrue(none.isNoTime());
      assertEquals("Source: Billing|Updated \u2014", FooterFixtures.drawn(none.getTitle()));

      ViewsheetSandbox box = spy(box());
      ReflectionTestUtils.setField(plot(), "dataTime", DataTime.of(1_766_400_000_000L));
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      RichTitle footer = FooterFixtures.updated();
      ((TextRun) footer.getRun("r2")).setFormat(new XFormatInfo(XConstants.DATE_FORMAT, "yyyy"));

      RichTitlePreviewModel known = new RichTitleDialogService(engine)
         .preview(id(), CHART, request(footer), null);

      assertFalse(known.isNoTime());
      assertEquals("Source: Billing|Updated 2025", FooterFixtures.drawn(known.getTitle()));
      assertEquals("2025", known.getRuns().get(2).getText());
      verify(box).getVGraphPair(CHART, true, info().getMaxSize());

      // a footer without a time builds no plot
      clearInvocations(box);
      new RichTitleDialogService(engine)
         .preview(id(), CHART, request(FooterFixtures.texts("Source")), null);
      verify(box, never()).getVGraphPair(any(), anyBoolean(), any());
   }

   @Test
   void aFailingRunIsMarkedAndTheRestDraws() throws Exception {
      RichTitle footer = FooterFixtures.texts("Ok ", "=noSuchThing.value", " end");
      ((TextRun) footer.getRun("r2")).setNullText("n/a");

      RichTitlePreviewModel preview = preview(footer);

      assertEquals("Ok n/a end", FooterFixtures.drawn(preview.getTitle()));
      assertTrue(preview.getRuns().get(0).getFindings() == null ||
                    preview.getRuns().get(0).getFindings().isEmpty());
      assertEquals(RichTitleFinding.Field.VALUE,
                   preview.getRuns().get(1).getFindings().get(0).getField());

      apply(footer);
      assertTrue(box().getVGraphPair(CHART, true, info().getMaxSize()).isPlotted());
      assertEquals("Ok n/a end", FooterFixtures.drawn(
         info().resolveFooter(500, 400, false, false)));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void applyingTakesTheBandOffThePlotAndRemovingGivesItBack(boolean rich) throws Exception {
      RichTitle title = rich ? RichTitleFixtures.pattern("B") : null;
      info().setRichTitle(title);
      info().setTitleValue("Sales");
      VGraphPair before = plot();
      Object data = box().getData(CHART, false, DataMap.NORMAL);
      assertNotNull(data, "premise: the chart's data is cached");
      Dimension full = size();

      List<ViewsheetCommand> sent = apply(FooterFixtures.twoRows());

      assertEquals(FooterFixtures.twoRows(), info().getFooter());
      assertTrue(sent.stream().anyMatch(RefreshVSObjectCommand.class::isInstance));
      assertNotSame(before, plot(), "the plot is rebuilt");
      int band = info().getFooterBand(500, 400, false);
      assertTrue(band > 0);
      assertEquals(full.height - band, size().height);
      assertEquals(full.height - band, plot().getContentSize().height);
      assertSame(data, box().getData(CHART, false, DataMap.NORMAL), "nothing is queried");
      assertEquals(DataTime.NONE, info().getDataTime(), "the time is looked up with the plot");

      apply(null);

      assertNull(info().getFooter());
      assertEquals(full, size());
      assertEquals(full.height, plot().getContentSize().height);
      assertEquals(title, info().getRichTitle());
      assertEquals("Sales", info().getTitleValue());

      // removing none changes nothing
      assertTrue(apply(null).isEmpty());
      assertTrue(apply(FooterFixtures.texts(" ")).isEmpty());
      assertNull(info().getFooter());
   }

   @Test
   void aTimeAddedToAFooterOfTheSameHeightIsLookedUp() throws Exception {
      apply(FooterFixtures.texts("Source"));
      plot();
      Dimension size = size();

      apply(FooterFixtures.updated());
      assertEquals(size, size(), "premise: the plot keeps its size");
      assertEquals(DataTime.PENDING, info().getDataTime());
      plot();

      assertEquals(DataTime.NONE, info().getDataTime());
   }

   @Test
   void eachOkIsUndoneAndRedone() throws Exception {
      Dimension none = size();
      checkpoint();
      keys().setLocalID(KEY, "id1");
      apply(FooterFixtures.texts("One"));
      checkpoint();
      assertEquals("id1", keys().getLocalID(KEY), "premise: the text ID of a kept run stays");
      Dimension one = size();
      RichTitle two = FooterFixtures.empty(2);
      FooterFixtures.add(two, 0, 0, new TextRun("r2", "Two"));
      FooterFixtures.add(two, 1, 1, FooterFixtures.time("r3"));
      apply(two);
      checkpoint();
      assertNull(keys().getLocalID(KEY), "the text ID of a gone run goes");
      Dimension more = size();
      apply(null);
      checkpoint();
      assertTrue(more.height < one.height && one.height < none.height);

      undo();
      assertEquals(two, info().getFooter());
      assertEquals(more, size());
      undo();
      assertEquals(FooterFixtures.texts("One"), info().getFooter());
      assertEquals("id1", keys().getLocalID(KEY));
      assertEquals(one, size());
      undo();
      assertNull(info().getFooter());
      assertEquals(none, size());

      for(RichTitle footer : new RichTitle[] { FooterFixtures.texts("One"), two, null }) {
         assertTrue(rvs().redo(new ChangedAssemblyList()));
         assertEquals(footer, info().getFooter());
      }
   }

   @Test
   void theTitleAndTheFooterDontTouchEachOther() throws Exception {
      info().setRichTitle(RichTitleFixtures.pattern("B"));
      keys().setLocalID("Chart1^_^Run.r1", "title1");
      keys().setLocalID(KEY, "footer1");
      apply(FooterFixtures.texts("Source"));
      assertEquals(RichTitleFixtures.pattern("B"), info().getRichTitle());
      assertEquals("title1", keys().getLocalID("Chart1^_^Run.r1"));

      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(RichTitleDrafts.fromPlain("Sales"));
      service.changeRichTitle(id(), event, null, mock(CommandDispatcher.class));
      assertEquals(FooterFixtures.texts("Source"), info().getFooter());
      assertEquals("footer1", keys().getLocalID(KEY));

      event.setDraft(null);
      event.setToPlain(true);
      service.changeRichTitle(id(), event, null, mock(CommandDispatcher.class));
      assertNull(info().getRichTitle());
      assertEquals(FooterFixtures.texts("Source"), info().getFooter());
   }

   @Test
   void thePropertyDialogHoldsTheFooterUntilItsOk() throws Exception {
      ChartPropertyDialogModel model = open();
      assertEquals(Boolean.TRUE, model.getChartGeneralPaneModel().getFooterMarked());
      assertNull(model.getChartGeneralPaneModel().getFooter());
      assertNull(ok(model).getFooter());

      Dimension full = size();
      assertEquals(full.height, plot().getContentSize().height);
      model = open();
      model.getChartGeneralPaneModel().setFooter(
         RichTitleDrafts.fromFooter(FooterFixtures.updated()));
      ChartVSAssemblyInfo applied = ok(model);

      assertEquals(FooterFixtures.updated(), applied.getFooter());
      assertNull(info().getFooter(), "the live chart waits for the edit");
      assertEquals(VSAssembly.VIEW_CHANGED,
                   chart().setVSAssemblyInfo(applied) & VSAssembly.VIEW_CHANGED);
      box().executeView(CHART, true);
      assertTrue(size().height < full.height);
      assertEquals(size().height, plot().getContentSize().height, "the plot is rebuilt");

      // an untouched OK keeps it, a cleared draft removes it
      RichTitle odd = FooterFixtures.updated();
      ((TextRun) odd.getRun("r2")).setSource("nextRefresh");
      info().setFooter(odd);
      model = open();
      assertEquals(odd, ok(model).getFooter());
      model.getChartGeneralPaneModel().setFooter(null);
      assertNull(ok(model).getFooter());

      // a caller that knows no footer leaves it alone
      model.getChartGeneralPaneModel().setFooterMarked(null);
      assertEquals(odd, ok(model).getFooter());
   }

   @Test
   void thePropertyDialogOfAClassicChartKnowsNoFooter() throws Exception {
      info().setFooter(FooterFixtures.updated());
      info().setVizMark(null);

      ChartPropertyDialogModel model = open();

      assertFalse(json(model).contains("footer"));
      model.getChartGeneralPaneModel().setFooterMarked(true);
      assertEquals(FooterFixtures.updated(), ok(model).getFooter());
   }

   private ChartPropertyDialogModel open() throws Exception {
      return posted(properties().getChartPropertyDialogModel(id(), CHART, null));
   }

   private static ChartPropertyDialogModel posted(ChartPropertyDialogModel model)
      throws Exception
   {
      ObjectMapper mapper = new ObjectMapper();
      model.setChartGeneralPaneModel(mapper.readValue(
         mapper.writeValueAsString(model.getChartGeneralPaneModel()),
         ChartGeneralPaneModel.class));
      return model;
   }

   // the info the dialog hands to the edit
   private ChartVSAssemblyInfo ok(ChartPropertyDialogModel model) throws Exception {
      clearInvocations(propertyService);
      model.getHierarchyPropertyPaneModel().setColumnList(new OutputColumnRefModel[0]);
      properties().setChartPropertyModel(id(), CHART, model, "", null,
                                         mock(CommandDispatcher.class));
      ArgumentCaptor<VSAssemblyInfo> applied = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(propertyService).editObjectProperty(any(RuntimeViewsheet.class), applied.capture(),
         any(), any(), any(), any(), any(CommandDispatcher.class), anyBoolean(), any());
      return (ChartVSAssemblyInfo) applied.getValue();
   }

   private ChartPropertyDialogService properties() {
      when(propertyService.getSupportedTablePopComponents(any(), any(), anyBoolean()))
         .thenReturn(new String[0]);
      when(sizes.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      when(sizes.getAssemblySize(any(), any())).thenReturn(new Dimension(500, 400));
      return new ChartPropertyDialogService(
         propertyService, chartProperties, mock(VSChartHandler.class), sizes, viewsheetService,
         mock(VSBindingService.class), mock(VSAssemblyInfoHandler.class),
         mock(VSTrapService.class));
   }

   private final VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
   private final ChartPropertyService chartProperties =
      new ChartPropertyService(mock(VisualFrameModelFactoryService.class));
   private final VSDialogService sizes = mock(VSDialogService.class);

   @Test
   void aTitlePreviewIsAsBefore() throws Exception {
      info().setFooter(FooterFixtures.updated());
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromPlain("Sales"));

      String json = json(dialog.preview(id(), CHART, request, null));

      assertTrue(json.contains("\"plainValue\":\"Sales\""), json);
      assertFalse(json.contains("dropped") || json.contains("noTime"), json);
   }

   private RichTitlePreviewModel preview(RichTitle footer) throws Exception {
      return dialog.preview(id(), CHART, request(footer), null);
   }

   private static RichTitlePreviewRequest request(RichTitle footer) {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromFooter(footer));
      request.setFooter(true);
      return request;
   }

   // the commands the event sends
   private List<ViewsheetCommand> apply(RichTitle footer) throws Exception {
      ChangeChartFooterEvent event = new ChangeChartFooterEvent();
      event.setName(CHART);
      event.setDraft(footer == null ? null : RichTitleDrafts.fromFooter(footer));
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      service.changeChartFooter(id(), event, null, dispatcher);
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeast(0)).sendCommand(commands.capture());
      return commands.getAllValues();
   }

   private void checkpoint() {
      rvs().addCheckpoint(rvs().getViewsheet().prepareCheckpoint());
   }

   private void undo() {
      assertTrue(rvs().undo(new ChangedAssemblyList()));
   }

   private Dimension size() {
      return VSUtil.getContentSize(chart(), null);
   }

   private VGraphPair plot() throws Exception {
      return box().getVGraphPair(CHART, true, info().getMaxSize());
   }

   private static String json(Object value) throws Exception {
      return new ObjectMapper().writeValueAsString(value);
   }

   private ViewsheetInfo keys() {
      return rvs().getViewsheet().getViewsheetInfo();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   private RuntimeViewsheet rvs() {
      return composer.getRuntimeViewsheet();
   }

   private ViewsheetSandbox box() {
      return rvs().getViewsheetSandbox().orElseThrow();
   }

   private ChartVSAssembly chart() {
      Viewsheet vs = rvs().getViewsheet();
      return (ChartVSAssembly) vs.getAssembly(CHART);
   }

   private ChartVSAssemblyInfo info() {
      return chart().getChartInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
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
   private RichTitleDialogService dialog;
   private static final String CHART = "Chart1";
   private static final String KEY = "Chart1^_^Footer.Run.r1";
}
