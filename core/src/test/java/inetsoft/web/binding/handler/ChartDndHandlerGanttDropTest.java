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
package inetsoft.web.binding.handler;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.aesthetic.ShapeFrame;
import inetsoft.graph.aesthetic.StaticShapeFrame;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.sree.AnalyticRepository;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.MessageException;
import inetsoft.web.binding.dnd.BindingDropTarget;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.handler.VSDrillHandler;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A date dimension dropped on a Gantt slot becomes the date measure the slot takes. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDndHandlerGanttDropTest {
   private static final String MILESTONE_NOTE =
      "Milestone takes one field. Unpivot your table to use several.";

   @BeforeEach
   void setup() {
      dnd = new ChartDndHandler(mock(ChartRefModelFactoryService.class));
      handler = new VSChartBindingHandler(dnd, mock(VSDrillHandler.class),
                                          mock(VSChartDataHandler.class),
                                          mock(AnalyticRepository.class));
      viewsheet = new Viewsheet();
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      when(rvs.getViewsheet()).thenReturn(viewsheet);
   }

   @ParameterizedTest
   @ValueSource(ints = { ChartConstants.DROP_REGION_START, ChartConstants.DROP_REGION_END,
                         ChartConstants.DROP_REGION_MILESTONE })
   void testDateDimensionDropBecomesMeasure(int region) {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(dimension("Begin", XSchema.DATE), info, null,
                                           target(region));

      ChartRef slot = slot(info, region);
      assertInstanceOf(ChartAggregateRef.class, slot);
      ChartAggregateRef agg = (ChartAggregateRef) slot;
      assertEquals(AggregateFormula.NONE, agg.getFormula());
      assertEquals(XSchema.DATE, agg.getOriginalDataType());
      assertEquals("Begin", agg.getFullName());
      assertTrue(agg.isMeasure());
      assertEquals(1, notes.size());
      assertTrue(notes.get(0).contains("Begin"), notes.get(0));
   }

   @Test
   void testToGanttMeasureLeavesAMeasureAlone() {
      VSChartAggregateRef measure = new VSChartAggregateRef();
      measure.setColumnValue("Begin");
      measure.setOriginalDataType(XSchema.DATE);

      assertSame(measure, dnd.toGanttMeasure(measure));
   }

   @ParameterizedTest
   @ValueSource(ints = { ChartConstants.DROP_REGION_START, ChartConstants.DROP_REGION_END,
                         ChartConstants.DROP_REGION_MILESTONE })
   void testNonDateDimensionKeepsError(int region) {
      GanttVSChartInfo info = gantt();

      MessageException ex = assertThrows(
         MessageException.class,
         () -> dnd.dropToGantt(dimension("Owner", XSchema.STRING), info, null, target(region)));

      assertTrue(ex.getMessage().contains("Date measure is required for Gantt."),
                 ex.getMessage());
      assertNull(slot(info, region));
   }

   @Test
   void testSecondMilestoneFieldReplacesAndWarns() {
      GanttVSChartInfo info = gantt();
      dnd.dropToGantt(date("Due"), info, null, target(ChartConstants.DROP_REGION_MILESTONE));

      List<String> notes = dnd.dropToGantt(date("Review"), info, null,
                                           target(ChartConstants.DROP_REGION_MILESTONE));

      assertEquals("Review", info.getMilestoneField().getFullName());
      assertEquals(List.of(MILESTONE_NOTE), notes);
   }

   @Test
   void testFirstMilestoneFieldAndSameFieldDoNotWarn() {
      GanttVSChartInfo info = gantt();

      assertTrue(dnd.dropToGantt(date("Due"), info, null,
                                 target(ChartConstants.DROP_REGION_MILESTONE)).isEmpty());
      assertTrue(dnd.dropToGantt(date("Due"), info, null,
                                 target(ChartConstants.DROP_REGION_MILESTONE)).isEmpty());
   }

   @Test
   void testStartAndEndDropsNeverWarnAboutMilestone() {
      GanttVSChartInfo info = gantt();
      dnd.dropToGantt(date("Begin"), info, null, target(ChartConstants.DROP_REGION_START));

      assertTrue(dnd.dropToGantt(date("Finish"), info, null,
                                 target(ChartConstants.DROP_REGION_START)).isEmpty());
   }

   // the binding tree's drop reports each note once, as a non-blocking info message
   @Test
   void testTreeDropOfDateDimensionSendsAnInfoNote() throws Exception {
      ChartVSAssembly chart = chart(gantt());
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      handler.addColumns(rvs, chart, new AssetEntry[] { dateDimension("Begin") },
                         target(ChartConstants.DROP_REGION_START), dispatcher, "/link");

      assertInstanceOf(ChartAggregateRef.class,
                       ((GanttChartInfo) chart.getVSChartInfo()).getStartField());
      ArgumentCaptor<MessageCommand> sent = ArgumentCaptor.forClass(MessageCommand.class);
      verify(dispatcher, times(1)).sendCommand(sent.capture());
      assertEquals(MessageCommand.Type.INFO, sent.getValue().getType());
      assertTrue(sent.getValue().getMessage().contains("Begin"));
   }

   @Test
   void testTreeDropOfSecondMilestoneReplacesAndSendsTheMilestoneNote() throws Exception {
      GanttVSChartInfo info = gantt();
      ChartVSAssembly chart = chart(info);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      handler.addColumns(rvs, chart, new AssetEntry[] { dateDimension("Due") },
                         target(ChartConstants.DROP_REGION_MILESTONE), dispatcher, "/link");
      clearInvocations(dispatcher);

      handler.addColumns(rvs, chart, new AssetEntry[] { dateDimension("Review") },
                         target(ChartConstants.DROP_REGION_MILESTONE), dispatcher, "/link");

      assertEquals("Review", info.getMilestoneField().getFullName());
      ArgumentCaptor<MessageCommand> sent = ArgumentCaptor.forClass(MessageCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(sent.capture());
      assertTrue(sent.getAllValues().stream()
                    .anyMatch(c -> MILESTONE_NOTE.equals(c.getMessage())));
   }

   @Test
   void testProgressDropRefusedOnClassic() {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(numeric("Done"), info, null,
                                           target(ChartConstants.DROP_REGION_PROGRESS),
                                           VizContext.LEGACY);

      assertNull(info.getProgressField());
      assertTrue(notes.isEmpty(), notes.toString());
   }

   @Test
   void testNumericMeasureLandsOnProgress() {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(numeric("Done"), info, null,
                                           target(ChartConstants.DROP_REGION_PROGRESS),
                                           MODERN);

      assertEquals("Done", info.getProgressField().getFullName());
      assertEquals(AggregateFormula.NONE,
                   ((ChartAggregateRef) info.getProgressField()).getFormula());
      assertTrue(notes.isEmpty(), notes.toString());
   }

   @Test
   void testNumericDimensionConvertsToProgressMeasure() {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(dimension("Done", XSchema.DOUBLE), info, null,
                                           target(ChartConstants.DROP_REGION_PROGRESS),
                                           MODERN);

      assertInstanceOf(ChartAggregateRef.class, info.getProgressField());
      ChartAggregateRef agg = (ChartAggregateRef) info.getProgressField();
      assertEquals(AggregateFormula.NONE, agg.getFormula());
      assertEquals(XSchema.DOUBLE, agg.getOriginalDataType());
      assertEquals(1, notes.size());
      assertTrue(notes.get(0).contains("Done"), notes.get(0));
   }

   @Test
   void testDateOrStringRejectedOnProgress() {
      for(ChartRef bad : List.of(dimension("Owner", XSchema.STRING), date("Begin"),
                                 dimension("Begin", XSchema.DATE)))
      {
         GanttVSChartInfo info = gantt();

         MessageException ex = assertThrows(
            MessageException.class,
            () -> dnd.dropToGantt(bad, info, null,
                                  target(ChartConstants.DROP_REGION_PROGRESS), MODERN));

         assertTrue(ex.getMessage().contains("Progress takes a numeric measure."),
                    ex.getMessage());
         assertNull(info.getProgressField());
      }
   }

   @Test
   void testSecondProgressReplacesFirstWithNote() {
      GanttVSChartInfo info = gantt();
      dnd.dropToGantt(numeric("Done"), info, null, target(ChartConstants.DROP_REGION_PROGRESS),
                      MODERN);

      List<String> notes = dnd.dropToGantt(numeric("Pct"), info, null,
                                           target(ChartConstants.DROP_REGION_PROGRESS),
                                           MODERN);

      assertEquals("Pct", info.getProgressField().getFullName());
      assertEquals(List.of("Progress takes one field."), notes);
      assertTrue(dnd.dropToGantt(numeric("Pct"), info, null,
                                 target(ChartConstants.DROP_REGION_PROGRESS), MODERN).isEmpty());
   }

   @Test
   void testProgressDoesNotGetMilestoneColorOrShape() {
      GanttVSChartInfo info = gantt();
      info.setStartField(date("Begin"));
      info.setEndField(date("Finish"));
      ChartVSAssembly chart = chart(info);
      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      VizContext ctx = VizContext.of(chart.getVSAssemblyInfo());
      assertTrue(ctx.modern);

      dnd.dropToGantt(numeric("Done"), info, null,
                      target(ChartConstants.DROP_REGION_PROGRESS), ctx);

      ChartAggregateRef progress = (ChartAggregateRef) info.getProgressField();
      ShapeFrame shape = progress.getShapeFrame();
      assertFalse(shape instanceof StaticShapeFrame &&
                     ((StaticShapeFrame) shape).getShape() == GShape.FILLED_DIAMOND);

      // the Start/End color path, not the milestone one
      GanttVSChartInfo twin = gantt();
      twin.setStartField(date("Begin"));
      twin.setEndField(date("Finish"));
      VSChartAggregateRef expected = numeric("Done");
      expected.setFormula(AggregateFormula.NONE);
      GraphUtil.fixStaticColorFrame(expected, twin, null, ctx);
      assertEquals(((StaticColorFrameWrapper) expected.getColorFrameWrapper()).getColor(),
                   ((StaticColorFrameWrapper) progress.getColorFrameWrapper()).getColor());
   }

   @ParameterizedTest
   @ValueSource(ints = { ChartConstants.DROP_REGION_BASELINE_START,
                         ChartConstants.DROP_REGION_BASELINE_END })
   void testDateMeasureLandsOnBaselineStartAndEnd(int region) {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(date("Plan"), info, null, target(region), MODERN);

      ChartRef slot = baseline(info, region);
      assertEquals("Plan", slot.getFullName());
      assertEquals(AggregateFormula.NONE, ((ChartAggregateRef) slot).getFormula());
      assertTrue(notes.isEmpty(), notes.toString());
      assertNull(info.getStartField());
      assertNull(info.getEndField());
      assertNull(info.getMilestoneField());
      assertNull(info.getProgressField());
   }

   @ParameterizedTest
   @ValueSource(ints = { ChartConstants.DROP_REGION_BASELINE_START,
                         ChartConstants.DROP_REGION_BASELINE_END })
   void testDateDimensionConvertsToBaselineMeasureWithNote(int region) {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(dimension("Plan", XSchema.DATE), info, null,
                                           target(region), MODERN);

      ChartRef slot = baseline(info, region);
      assertInstanceOf(ChartAggregateRef.class, slot);
      assertEquals(AggregateFormula.NONE, ((ChartAggregateRef) slot).getFormula());
      assertEquals(XSchema.DATE, ((ChartAggregateRef) slot).getOriginalDataType());
      assertEquals(1, notes.size());
      assertTrue(notes.get(0).contains("Plan"), notes.get(0));
   }

   @ParameterizedTest
   @ValueSource(ints = { ChartConstants.DROP_REGION_BASELINE_START,
                         ChartConstants.DROP_REGION_BASELINE_END })
   void testNonDateRejectedOnBaseline(int region) {
      for(ChartRef bad : List.of(dimension("Owner", XSchema.STRING), numeric("Done"))) {
         GanttVSChartInfo info = gantt();

         MessageException ex = assertThrows(
            MessageException.class,
            () -> dnd.dropToGantt(bad, info, null, target(region), MODERN));

         assertTrue(ex.getMessage().contains("Baseline takes a date measure."),
                    ex.getMessage());
         assertNull(baseline(info, region));
      }
   }

   @Test
   void testSecondBaselineStartReplacesFirstWithNote() {
      GanttVSChartInfo info = gantt();
      dnd.dropToGantt(date("Plan1"), info, null,
                      target(ChartConstants.DROP_REGION_BASELINE_START), MODERN);

      List<String> notes = dnd.dropToGantt(date("Plan2"), info, null,
                                           target(ChartConstants.DROP_REGION_BASELINE_START),
                                           MODERN);

      assertEquals("Plan2", info.getBaselineStartField().getFullName());
      assertEquals(List.of("Baseline Start takes one field."), notes);
      assertTrue(dnd.dropToGantt(date("Plan2"), info, null,
                                 target(ChartConstants.DROP_REGION_BASELINE_START),
                                 MODERN).isEmpty());

      dnd.dropToGantt(date("Plan3"), info, null,
                      target(ChartConstants.DROP_REGION_BASELINE_END), MODERN);
      notes = dnd.dropToGantt(date("Plan4"), info, null,
                              target(ChartConstants.DROP_REGION_BASELINE_END), MODERN);
      assertEquals(List.of("Baseline End takes one field."), notes);
   }

   @Test
   void testBaselineIgnoredOnClassic() {
      GanttVSChartInfo info = gantt();

      List<String> notes = new ArrayList<>(
         dnd.dropToGantt(date("Plan"), info, null,
                         target(ChartConstants.DROP_REGION_BASELINE_START), VizContext.LEGACY));
      notes.addAll(dnd.dropToGantt(date("Plan"), info, null,
                                   target(ChartConstants.DROP_REGION_BASELINE_END),
                                   VizContext.LEGACY));

      assertNull(info.getBaselineStartField());
      assertNull(info.getBaselineEndField());
      assertTrue(notes.isEmpty(), notes.toString());
   }

   @Test
   void testBaselineGetsNoMilestoneShapeOrColor() {
      GanttVSChartInfo info = gantt();
      info.setStartField(date("Begin"));
      info.setEndField(date("Finish"));
      ChartVSAssembly chart = chart(info);
      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      VizContext ctx = VizContext.of(chart.getVSAssemblyInfo());
      assertTrue(ctx.modern);

      dnd.dropToGantt(date("Plan"), info, null,
                      target(ChartConstants.DROP_REGION_BASELINE_START), ctx);

      ChartAggregateRef base = (ChartAggregateRef) info.getBaselineStartField();
      ShapeFrame shape = base.getShapeFrame();
      assertFalse(shape instanceof StaticShapeFrame &&
                     ((StaticShapeFrame) shape).getShape() == GShape.FILLED_DIAMOND);

      // the strip has its own color, the drop leaves the ref's frame as it came
      VSChartAggregateRef pristine = date("Plan");
      assertEquals(((StaticColorFrameWrapper) pristine.getColorFrameWrapper()).getColor(),
                   ((StaticColorFrameWrapper) base.getColorFrameWrapper()).getColor());
   }

   private static ChartRef baseline(GanttChartInfo info, int region) {
      return region == ChartConstants.DROP_REGION_BASELINE_START ?
         info.getBaselineStartField() : info.getBaselineEndField();
   }

   private ChartVSAssembly chart(VSChartInfo info) {
      ChartVSAssembly chart = new ChartVSAssembly(viewsheet, "Chart1");
      chart.setVSChartInfo(info);
      chart.setChartDescriptor(new ChartDescriptor());
      return chart;
   }

   private static GanttVSChartInfo gantt() {
      GanttVSChartInfo info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      return info;
   }

   private static VSChartDimensionRef dimension(String name, String type) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new AttributeRef(null, name));
      dim.setDataType(type);
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef date(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(XSchema.DATE);
      return ref;
   }

   private static VSChartAggregateRef numeric(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(XSchema.DOUBLE);
      return ref;
   }

   // a date column of the Tasks table, dropped as a dimension
   private static AssetEntry dateDimension(String name) {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.COLUMN,
                                        "Tasks/" + name, null);
      entry.setProperty("assembly", "Tasks");
      entry.setProperty("dtype", XSchema.DATE);
      entry.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.DIMENSIONS));
      return entry;
   }

   private static BindingDropTarget target(int region) {
      BindingDropTarget target = new BindingDropTarget();
      target.setDropType(String.valueOf(region));
      target.setDropIndex(0);
      return target;
   }

   private static ChartRef slot(GanttChartInfo info, int region) {
      return switch(region) {
         case ChartConstants.DROP_REGION_START -> info.getStartField();
         case ChartConstants.DROP_REGION_END -> info.getEndField();
         case ChartConstants.DROP_REGION_PROGRESS -> info.getProgressField();
         default -> info.getMilestoneField();
      };
   }

   private static final VizContext MODERN = VizContext.of(VizMark.MODERN_LIGHT);

   private ChartDndHandler dnd;
   private VSChartBindingHandler handler;
   private Viewsheet viewsheet;
   private RuntimeViewsheet rvs;
}
