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
package inetsoft.web.composer.vs.objects.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.CompositeColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleEvaluation;
import inetsoft.web.viewsheet.command.SetChartAreasCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.event.chart.VSChartEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.chart.VSChartModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.viewsheet.service.VSCompositionService;
import inetsoft.web.viewsheet.service.VSObjectService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A run bound to a chart series hides when the chart's data lacks the series, and takes the
 * colour the chart's plot gives the series, in the chart-areas reply too.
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
class ChartRichTitleSeriesTest {
   @BeforeEach
   void setUp() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      // Chart1 colours by Region already
      assertNotNull(chart().getVSChartInfo().getColorField(), "premise: a colour field");
      assertEquals(FIELD, chart().getVSChartInfo().getColorField().getFullName(),
                   "premise: the colour field");
   }

   @Test
   void anAbsentValueHidesItsRunAfterExecution() throws Exception {
      TextRun run = seriesTitle("NoSuchValue", " Gone");
      assertFalse(run.isHidden(), "premise: shown before the presence is known");

      box().executeView(CHART, true);

      assertEquals(Boolean.FALSE, run.getSeriesPresent());
      assertTrue(run.isHidden());
      assertEquals("Sales", info().getTitle());
   }

   @Test
   void aPresentValueShows() throws Exception {
      Object data = box().getData(CHART);
      assertTrue(data instanceof DataSet, "premise: the chart's data");
      assertTrue(((DataSet) data).indexOfHeader(FIELD) >= 0, "premise: the colour column");
      TextRun run = seriesTitle(PRESENT, " East");

      box().executeView(CHART, true);

      assertEquals(Boolean.TRUE, run.getSeriesPresent());
      assertFalse(run.isHidden());
      assertEquals("Sales East", info().getTitle());
   }

   @Test
   void theEvaluationOfADraftReadsPresence() throws Exception {
      seriesTitle("NoSuchValue", " Gone");
      // the dialog evaluates a copy that is not on the chart
      RichTitle draft = info().getRichTitle().clone();
      TitleRun run = draft.getRuns().get(1);
      assertNull(run.getSeriesPresent(), "premise: unknown before the evaluation");

      RichTitleEvaluation.evaluate(box(), chart(), draft.getDynamicValues(), draft);

      assertEquals(Boolean.FALSE, run.getSeriesPresent());
      assertTrue(run.isHidden());
   }

   @Test
   void thePlotRecordsTheTableOnTheChart() throws Exception {
      seriesTitle(PRESENT, " East");
      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      assertSame(SeriesColors.NONE, info().getSeriesColors(), "premise: nothing before a plot");

      VGraphPair pair = box().getVGraphPair(CHART, true, null);

      assertNotNull(pair.getEGraph(), "premise: a built graph");
      Color expected = ChartSeriesTable.of(pair.getEGraph(), info().getVSChartInfo()).colorOf(key);
      assertNotNull(expected);
      assertEquals(expected, info().getSeriesColors().colorOf(key));
      assertNull(info().getSeriesColors().colorOf(SeriesKey.value(FIELD, "NoSuchValue")));

      // the same plot keeps its table
      SeriesColors recorded = info().getSeriesColors();
      ChartSeriesTable.record(pair, info());
      assertSame(recorded, info().getSeriesColors());
   }

   @Test
   void aPlainChartRecordsNothing() throws Exception {
      info().setRichTitle(null);

      box().getVGraphPair(CHART, true, null);

      assertSame(SeriesColors.NONE, info().getSeriesColors());
   }

   @Test
   void aClassicChartRecordsNothing() throws Exception {
      seriesTitle(PRESENT, " East");
      info().setVizMark(null);
      assertFalse(info().isRichTitleActive(), "premise: the rich title is not drawn");

      box().getVGraphPair(CHART, true, null);

      assertSame(SeriesColors.NONE, info().getSeriesColors());
   }

   @Test
   void aCancelledPairRecordsNothing() throws Exception {
      seriesTitle(PRESENT, " East");
      EGraph graph = box().getVGraphPair(CHART, true, null).getEGraph();
      info().setSeriesColors(null);
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph);
      when(pair.isCancelled()).thenReturn(true);

      ChartSeriesTable.record(pair, info());

      assertSame(SeriesColors.NONE, info().getSeriesColors());

      when(pair.isCancelled()).thenReturn(false);
      ChartSeriesTable.record(pair, info());

      assertNotNull(info().getSeriesColors().colorOf(SeriesKey.value(FIELD, PRESENT)));
   }

   @Test
   void aTitleWithoutSeriesRecordsNothing() throws Exception {
      TextRun run = seriesTitle(PRESENT, " East");
      run.setForeground(null);
      assertFalse(info().getRichTitle().hasSeries(), "premise: no series run");

      box().getVGraphPair(CHART, true, null);

      assertSame(SeriesColors.NONE, info().getSeriesColors());
   }

   @Test
   void aPaletteChangeChangesTheColour() throws Exception {
      seriesTitle(PRESENT, " East");
      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      VGraphPair first = box().getVGraphPair(CHART, true, null);
      Color before = info().getSeriesColors().colorOf(key);
      assertNotNull(before, "premise: a colour from the first plot");
      CategoricalColorFrame drawn = drawnFrame(first.getEGraph());
      assertTrue(drawn.isStatic(PRESENT) && drawn.isDerived(PRESENT),
                 "premise: the render's colour sync pinned the palette colour");
      // still a palette colour
      assertFalse(fixed(key));
      Color changed = Color.MAGENTA.equals(before) ? Color.ORANGE : Color.MAGENTA;

      VisualFrame frame = chart().getVSChartInfo().getColorField().getVisualFrame();
      assertTrue(frame instanceof CategoricalColorFrame, "premise: a categorical colour frame");
      ((CategoricalColorFrame) frame).setColor(PRESENT, changed);
      box().clearGraph(CHART);
      VGraphPair pair = box().getVGraphPair(CHART, true, null);

      assertEquals(changed, info().getSeriesColors().colorOf(key));
      assertEquals(ChartSeriesTable.of(pair.getEGraph(), info().getVSChartInfo()).colorOf(key),
                   info().getSeriesColors().colorOf(key));
      assertTrue(fixed(key));
   }

   @Test
   void theAreasReplyCarriesTheSeriesColours() throws Exception {
      seriesTitle(PRESENT, " East");

      SetChartAreasCommand reply = areas();

      assertTrue(reply.completed(), "premise: the reply sends a plotted chart");
      assertNotNull(reply.richTitle(), "premise: the reply carries the rich title");
      VGraphPair pair = box().getVGraphPair(CHART, true, info().getMaxSize());
      Color expected = ChartSeriesTable.of(pair.getEGraph(), info().getVSChartInfo())
         .colorOf(SeriesKey.value(FIELD, PRESENT));
      assertNotNull(expected, "premise: the plot gives the series a colour");
      assertEquals(hex(expected), boundRun(reply.richTitle()).getColor());
   }

   @Test
   void theReplyLayoutEqualsTheModelLayout() throws Exception {
      seriesTitle(PRESENT, " East");
      // presence is known before the object model, as in a refresh
      box().executeView(CHART, true);
      VSChartModel model = new VSChartModel.VSChartModelFactory()
         .createModel(chart(), composer.getRuntimeViewsheet());
      assertNotNull(model.getRichTitle(), "premise: the object model draws a rich title");

      SetChartAreasCommand reply = areas();

      assertNotNull(reply.richTitle(), "premise: the reply carries the rich title");
      assertNotEquals(boundRun(model.getRichTitle()).getColor(),
                      boundRun(reply.richTitle()).getColor(),
                      "premise: only the reply knows the series colour");
      assertEquals(layout(model.getRichTitle()), layout(reply.richTitle()));
   }

   @Test
   void theReplyCarriesColoursFromAReusedPlot() throws Exception {
      TextRun run = seriesTitle(PRESENT, " East");
      RunColor bound = run.getForeground();
      // the same title, not yet bound, when the plot is built
      run.setForeground(null);
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());
      assertSame(SeriesColors.NONE, info().getSeriesColors(),
                 "premise: an unbound title records nothing");

      // bound afterwards by a change that keeps the plot
      run.setForeground(bound);
      SetChartAreasCommand reply = areas();

      assertSame(plot, box().getVGraphPair(CHART, true, info().getMaxSize()),
                 "premise: the plot is reused");
      Color expected = ChartSeriesTable.of(plot.getEGraph(), info().getVSChartInfo())
         .colorOf(SeriesKey.value(FIELD, PRESENT));
      assertNotNull(expected, "premise: the plot gives the series a colour");
      assertNotNull(reply.richTitle(), "premise: the reply carries the rich title");
      assertEquals(hex(expected), boundRun(reply.richTitle()).getColor());
   }

   @Test
   void afterApplyTheReplyCarriesColoursFromTheRebuiltPlot() throws Exception {
      TextRun run = seriesTitle(PRESENT, " East");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(info().getRichTitle());
      // the same title, not yet bound, when the first plot is built
      run.setForeground(null);
      VGraphPair plot = box().getVGraphPair(CHART, true, info().getMaxSize());

      apply(draft);
      SetChartAreasCommand reply = areas();

      VGraphPair rebuilt = box().getVGraphPair(CHART, true, info().getMaxSize());
      assertNotSame(plot, rebuilt, "premise: the apply drops the cached plot");
      Color expected = ChartSeriesTable.of(rebuilt.getEGraph(), info().getVSChartInfo())
         .colorOf(SeriesKey.value(FIELD, PRESENT));
      assertNotNull(expected, "premise: the plot gives the series a colour");
      assertNotNull(reply.richTitle(), "premise: the reply carries the rich title");
      assertEquals(hex(expected), boundRun(reply.richTitle()).getColor());
   }

   @Test
   void theAreasReplySpeaksTheKey() throws Exception {
      keyTitle();
      assertSame(KeyEntries.NONE, info().getKeyEntries(), "premise: nothing before a plot");

      SetChartAreasCommand reply = areas();

      assertNotNull(reply.richTitle(), "premise: the reply carries the rich title");
      List<KeyEntry> entries = info().getKeyEntries().entries();
      assertTrue(entries.size() > 1, "premise: the plot recorded the key");
      String spoken = "Sales " + Catalog.getCatalog().getString("Legend") + ": " +
         entries.get(0).label() + ", " + entries.get(1).label();
      assertNotNull(reply.richTitleSpoken());
      assertTrue(reply.richTitleSpoken().startsWith(spoken), reply.richTitleSpoken());
      assertEquals(info().getSpokenTitle(), reply.richTitleSpoken());
   }

   @Test
   void aPlainReplySpeaksNothing() throws Exception {
      info().setRichTitle(null);

      SetChartAreasCommand reply = areas();

      assertTrue(reply.completed(), "premise: the reply sends a plotted chart");
      assertNull(reply.richTitle());
      assertNull(reply.richTitleSpoken());
   }

   // the reply of a chart-areas request
   private SetChartAreasCommand areas() throws Exception {
      VSChartEvent event = new VSChartEvent();
      event.setChartName(CHART);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      new VSChartAreasService(viewsheetService)
         .refreshChartAreasModel(composer.getRuntimeId(), event, dispatcher, null);

      ArgumentCaptor<SetChartAreasCommand> reply =
         ArgumentCaptor.forClass(SetChartAreasCommand.class);
      verify(dispatcher).sendCommand(eq(CHART), reply.capture());
      return reply.getValue();
   }

   // the rich title dialog's apply
   private void apply(RichTitleDraft draft) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(CHART);
      event.setDraft(draft);
      ComposerObjectService service = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));

      service.changeRichTitle(composer.getRuntimeId(), event, null, mock(CommandDispatcher.class));
   }

   // the resolved run of the bound word
   private static ResolvedRun boundRun(ResolvedRichTitle title) {
      return title.getCells().stream()
         .flatMap(c -> c.getLines().stream())
         .flatMap(l -> l.getRuns().stream())
         .filter(r -> "East".equals(r.getText().trim()))
         .findFirst()
         .orElseThrow(() -> new AssertionError("no run of the bound word"));
   }

   // the title as the browser gets it, less its colours
   private static JsonNode layout(ResolvedRichTitle title) {
      JsonNode json = MAPPER.valueToTree(title);
      dropColours(json);
      return json;
   }

   private static void dropColours(JsonNode node) {
      if(node instanceof ObjectNode) {
         ((ObjectNode) node).remove(List.of("color", "background"));
      }

      node.forEach(ChartRichTitleSeriesTest::dropColours);
   }

   private static String hex(Color color) {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   // the colour field's frame on the graph's first element
   private static CategoricalColorFrame drawnFrame(EGraph graph) {
      VisualFrame frame = graph.getElement(0).getColorFrame();

      while(frame instanceof CompositeColorFrame) {
         CompositeColorFrame composite = (CompositeColorFrame) frame;
         frame = composite.getFrame(composite.getFrameCount() - 1);
      }

      assertTrue(frame instanceof CategoricalColorFrame, "premise: a categorical frame drawn");
      assertEquals(FIELD, frame.getField(), "premise: the colour field's frame");
      return (CategoricalColorFrame) frame;
   }

   private boolean fixed(SeriesKey key) {
      return ((ChartSeriesTable) info().getSeriesColors()).getEntries().stream()
         .filter(e -> e.key().equals(key))
         .findFirst()
         .orElseThrow(() -> new AssertionError("no entry for " + key))
         .fixed();
   }

   // the title "Sales" and a run bound to a Region value that hides when empty
   private TextRun seriesTitle(String value, String text) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Sales"));
      TextRun run = new TextRun("r2", text);
      run.setForeground(RunColor.series(SeriesKey.value(FIELD, value)));
      run.setHideWhenEmpty(true);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      info().setRichTitle(title);
      assertTrue(info().isRichTitleActive(), "premise: the rich title is active");
      return run;
   }

   // the title "Sales" and a key
   private void keyTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Sales"));
      cell.getRuns().add(new KeyRun("k1"));
      title.getCells().add(cell);
      info().setRichTitle(title);
      assertTrue(info().isRichTitleActive(), "premise: the rich title is active");
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
   }

   private ChartVSAssemblyInfo info() {
      return (ChartVSAssemblyInfo) chart().getVSAssemblyInfo();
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

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String FIELD = "Region";
   private static final String PRESENT = "USA East";
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
