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
import inetsoft.web.composer.vs.richtitle.RichTitleEvaluation;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A run bound to a chart series hides when the chart's data lacks the series, and takes the
 * colour the chart's plot gives the series.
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

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String FIELD = "Region";
   private static final String PRESENT = "USA East";
}
