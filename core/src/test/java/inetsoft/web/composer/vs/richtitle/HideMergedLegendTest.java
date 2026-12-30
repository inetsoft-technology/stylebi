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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.EGraph;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalTextureFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.dialog.ChartPropertyDialogService;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The dialog's Hide legend on a chart whose colours are merged into its texture legend: the offer,
 * and both ways of applying it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class HideMergedLegendTest {
   @BeforeEach
   void setUp() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      info.setPixelSize(new Dimension(800, 400));
      VSChartInfo cinfo = info.getVSChartInfo();
      VSAestheticRef texture = (VSAestheticRef) cinfo.getColorField().clone();
      texture.setVisualFrameWrapper(new CategoricalTextureFrameWrapper());
      cinfo.setShapeField(texture);
      info.setRichTitle(RichTitleDrafts.toRichTitle(keyDraft()));
      setVisible(ChartArea.COLOR_LEGEND, true);
      setVisible(ChartArea.SHAPE_LEGEND, true);
      assertEquals(List.of("Texture:Region"), drawn(), "premise: one merged legend");
      assertEquals(List.of("Texture"), keyTypes(), "premise: the title draws patterns");
   }

   @Test
   void theTitleDialogHidesTheMergedLegend() throws Exception {
      ComposerObjectService service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(keyDraft());
      event.setHideColorLegend(true);

      service.changeRichTitle(composer.getRuntimeId(), event, null,
                              mock(CommandDispatcher.class));

      assertEquals(List.of(), drawn());
      assertEquals(List.of("Texture"), keyTypes(), "the title keeps its patterns");
   }

   @Test
   void chartPropertiesHidesTheMergedLegend() throws Exception {
      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      when(propertyService.getSupportedTablePopComponents(any(), any(), anyBoolean()))
         .thenReturn(new String[0]);
      VSDialogService sizes = mock(VSDialogService.class);
      when(sizes.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      when(sizes.getAssemblySize(any(), any())).thenReturn(new Dimension(800, 400));
      ChartPropertyDialogService service = new ChartPropertyDialogService(
         propertyService, new ChartPropertyService(mock(VisualFrameModelFactoryService.class)),
         mock(VSChartHandler.class), sizes, viewsheetService, mock(VSBindingService.class),
         mock(VSAssemblyInfoHandler.class), mock(VSTrapService.class));
      ChartPropertyDialogModel model =
         service.getChartPropertyDialogModel(composer.getRuntimeId(), CHART, null);
      model.getHierarchyPropertyPaneModel().setColumnList(new OutputColumnRefModel[0]);
      model.getChartGeneralPaneModel().getTitlePropPaneModel().setHideColorLegend(true);

      service.setChartPropertyModel(composer.getRuntimeId(), CHART, model, "", null,
                                    mock(CommandDispatcher.class));

      ArgumentCaptor<VSAssemblyInfo> applied = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(propertyService).editObjectProperty(any(RuntimeViewsheet.class), applied.capture(),
         any(), any(), any(), any(), any(CommandDispatcher.class), anyBoolean(), any());
      assertEquals(List.of("Texture:Region"), drawn(), "premise: the live chart waits for the edit");
      chart().setVSAssemblyInfo(applied.getValue());
      box().executeView(CHART, true);
      assertEquals(List.of(), drawn());
      assertEquals(List.of("Texture"), keyTypes(), "the title keeps its patterns");
   }

   @Test
   void theOfferFollowsTheMergedLegend() throws Exception {
      RichTitleDraft named = namingDraft(preview(keyDraft()).getSeries());
      assertOffers(true, named, "premise: both shown");

      setVisible(ChartArea.COLOR_LEGEND, false);
      assertEquals(List.of("Texture:Region"), drawn(), "premise: the merged legend is drawn");

      assertOffers(true, named, "colour hidden, merged legend shown");
      assertFalse(preview(RichTitleDrafts.fromPlain("Sales")).isLegendOffer(), "none named");

      setVisible(ChartArea.SHAPE_LEGEND, false);

      assertOffers(false, named, "both hidden");
   }

   @Test
   void aTextureLegendOfNoColourMakesNoOffer() throws Exception {
      RichTitleDraft named = namingDraft(preview(keyDraft()).getSeries());
      VSChartInfo cinfo = info().getVSChartInfo();
      ((VSAestheticRef) cinfo.getShapeField())
         .setALLDataRef((VSDataRef) cinfo.getXField(0).clone());
      setVisible(ChartArea.COLOR_LEGEND, false);
      assertFalse(drawn().isEmpty(), "premise: the texture legend is drawn");
      assertFalse(drawn().contains("Texture:Region"), "premise: of another field: " + drawn());

      assertOffers(false, named, "colour hidden");
   }

   private void assertOffers(boolean expected, RichTitleDraft named, String message)
      throws Exception
   {
      RichTitlePreviewModel key = preview(keyDraft());
      assertEquals(expected, key.isColorLegendShown(), message);
      assertEquals(expected, key.isLegendOffer(), message + ", a legend run");
      assertEquals(expected, preview(named).isLegendOffer(), message + ", every series named");
   }

   private RichTitlePreviewModel preview(RichTitleDraft draft) throws Exception {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(draft);
      return new RichTitleDialogService(viewsheetService)
         .preview(composer.getRuntimeId(), CHART, request, null);
   }

   private static RichTitleDraft keyDraft() {
      return draft(List.of(new KeyRun("k")));
   }

   private static RichTitleDraft namingDraft(List<RichTitleSeriesModel> series) {
      assertTrue(series.size() > 1, "premise: several series");
      List<TitleRun> runs = new ArrayList<>();

      for(RichTitleSeriesModel item : series) {
         TextRun run = new TextRun("r" + runs.size(), item.getLabel());
         run.setForeground(RunColor.series(SeriesKey.parse(item.getKey())));
         runs.add(run);
      }

      return draft(runs);
   }

   private static RichTitleDraft draft(List<? extends TitleRun> runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(runs);
      title.getCells().add(cell);
      return RichTitleDrafts.fromRichTitle(title);
   }

   // on the design and runtime descriptors
   private void setVisible(String type, boolean visible) {
      ChartVSAssemblyInfo info = info();

      for(ChartDescriptor desc : new ChartDescriptor[] { info.getChartDescriptor(),
                                                         info.getRTChartDescriptor() })
      {
         if(desc != null) {
            LegendsDescriptor legends = desc.getLegendsDescriptor();
            LegendDescriptor legend = ChartArea.COLOR_LEGEND.equals(type) ?
               legends.getColorLegendDescriptor() : legends.getShapeLegendDescriptor();
            legend.setVisible(visible);
            legend.setMaxModeVisible(visible);
         }
      }

      box().clearGraph(CHART);
   }

   private EGraph graph() throws Exception {
      return box().getVGraphPair(CHART, true, info().getMaxSize()).getEGraph();
   }

   private List<String> drawn() throws Exception {
      return Arrays.stream(graph().getVisualFrames())
         .map(f -> f.getFrameType() + ":" + f.getField()).toList();
   }

   private List<String> keyTypes() throws Exception {
      return ChartKeyLegends.of(graph()).stream().map(s -> s.ref().type()).toList();
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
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

   private static final String CHART = "Chart1";
}
