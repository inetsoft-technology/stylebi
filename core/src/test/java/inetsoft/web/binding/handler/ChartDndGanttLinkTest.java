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

import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.MessageException;
import inetsoft.web.binding.dnd.BindingDropTarget;
import inetsoft.web.binding.dnd.ChartTransfer;
import inetsoft.web.binding.model.BAggregateRefModel;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.model.FormulaOptionModel;
import inetsoft.web.binding.model.SortOptionModel;
import inetsoft.web.binding.model.graph.AllChartAggregateRefModel;
import inetsoft.web.binding.model.graph.ChartRefModel;
import inetsoft.web.binding.model.graph.OriginalDescriptor;
import inetsoft.web.binding.service.ChartInfoModelBuilder;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartDimensionInfoFactory;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * The four optional Gantt dependency slots, Task ID, Predecessor, Link Type and Lag, take a
 * dimension of any column type from the binding tree, travel through the binding model, and are
 * cleaned up when their column goes away, the source changes, the column becomes a measure, or
 * the chart is no longer a Gantt.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDndGanttLinkTest {
   private static final int[] REGIONS = {
      ChartConstants.DROP_REGION_TASK_ID, ChartConstants.DROP_REGION_PREDECESSOR,
      ChartConstants.DROP_REGION_LINK_TYPE, ChartConstants.DROP_REGION_LAG };
   private static final String[] NAMES = { "Id", "Pred", "Type", "Lag" };

   @BeforeEach
   void setup() {
      dnd = new ChartDndHandler(mock(ChartRefModelFactoryService.class));
   }

   @Test
   void droppingATextColumnOnTaskIdStoresASortNoneDimension() {
      GanttVSChartInfo info = gantt();

      List<String> notes = dnd.dropToGantt(dimension("Id", XSchema.STRING), info, null,
                                           target(ChartConstants.DROP_REGION_TASK_ID), MODERN);

      assertInstanceOf(VSChartDimensionRef.class, info.getTaskIdField());
      VSChartDimensionRef ref = (VSChartDimensionRef) info.getTaskIdField();
      assertEquals("Id", ref.getFullName());
      assertEquals(XConstants.SORT_NONE, ref.getOrder());
      assertTrue(notes.isEmpty(), notes.toString());
      assertNull(info.getStartField());
      assertNull(info.getPredecessorField());
   }

   @Test
   void droppingANumericColumnConvertsItToADimension() {
      GanttVSChartInfo info = gantt();

      // a numeric column arrives from the binding tree as a measure
      List<String> notes = dnd.dropToGantt(numeric("Lag"), info, null,
                                           target(ChartConstants.DROP_REGION_LAG), MODERN);

      assertInstanceOf(VSChartDimensionRef.class, info.getLagField());
      VSChartDimensionRef ref = (VSChartDimensionRef) info.getLagField();
      assertEquals("Lag", ref.getFullName());
      assertEquals("Lag", ref.getGroupColumnValue());
      assertEquals(XSchema.DOUBLE, ref.getDataType());
      assertEquals(XConstants.SORT_NONE, ref.getOrder());
      assertFalse(ref.isMeasure());
      assertTrue(notes.isEmpty(), notes.toString());

      // the converter on its own
      VSChartDimensionRef converted = dnd.toGanttDimension(numeric("Qty"));
      assertEquals("Qty", converted.getGroupColumnValue());
      assertEquals(XConstants.SORT_NONE, converted.getOrder());
   }

   @Test
   void dropOnEachOfTheFourRegions() {
      GanttVSChartInfo info = gantt();

      for(int i = 0; i < REGIONS.length; i++) {
         dnd.dropToGantt(dimension(NAMES[i], XSchema.STRING), info, null, target(REGIONS[i]),
                         MODERN);
      }

      assertEquals("Id", info.getTaskIdField().getFullName());
      assertEquals("Pred", info.getPredecessorField().getFullName());
      assertEquals("Type", info.getLinkTypeField().getFullName());
      assertEquals("Lag", info.getLagField().getFullName());

      for(int region : REGIONS) {
         assertTrue(GraphUtil.isGanttRegion(region), "region " + region);
         assertTrue(dnd.isGanttRegion(String.valueOf(region)), "region " + region);
      }

      // the other slots stay empty and the new regions are distinct from the old ones
      assertNull(info.getStartField());
      assertNull(info.getEndField());
      assertNull(info.getMilestoneField());
      assertNull(info.getProgressField());
      assertEquals(REGIONS.length, java.util.Arrays.stream(REGIONS).distinct().count());

      // a second drop replaces the first
      dnd.dropToGantt(dimension("Id2", XSchema.STRING), info, null,
                      target(ChartConstants.DROP_REGION_TASK_ID), MODERN);
      assertEquals("Id2", info.getTaskIdField().getFullName());
   }

   @Test
   void theLinkSlotsAreModernOnly() {
      GanttVSChartInfo info = gantt();

      for(int i = 0; i < REGIONS.length; i++) {
         assertTrue(dnd.dropToGantt(dimension(NAMES[i], XSchema.STRING), info, null,
                                    target(REGIONS[i]), VizContext.LEGACY).isEmpty());
      }

      assertNull(info.getTaskIdField());
      assertNull(info.getPredecessorField());
      assertNull(info.getLinkTypeField());
      assertNull(info.getLagField());
   }

   @Test
   void draggingAFieldOutOfALinkSlotClearsIt() {
      GanttVSChartInfo info = gantt();

      for(int i = 0; i < REGIONS.length; i++) {
         dnd.dropToGantt(dimension(NAMES[i], XSchema.STRING), info, null, target(REGIONS[i]),
                         MODERN);
      }

      for(int i = 0; i < REGIONS.length; i++) {
         ChartTransfer transfer = new ChartTransfer();
         transfer.setDragType(String.valueOf(REGIONS[i]));
         dnd.removeBindingRefs(info, transfer);
         int cleared = 0;

         for(ChartRef ref : new ChartRef[] { info.getTaskIdField(), info.getPredecessorField(),
                                             info.getLinkTypeField(), info.getLagField() })
         {
            cleared += ref == null ? 1 : 0;
         }

         // one slot is emptied per drag, and no other
         assertEquals(i + 1, cleared);
      }

      assertNull(info.getTaskIdField());
      assertNull(info.getPredecessorField());
      assertNull(info.getLinkTypeField());
      assertNull(info.getLagField());
   }

   @Test
   void droppingOnANonGanttChartIsRefused() {
      RelationVSChartInfo info = new RelationVSChartInfo();
      info.setChartType(GraphTypes.CHART_TREE);

      for(int region : REGIONS) {
         List<String> notes = dnd.dropToGantt(dimension("Id", XSchema.STRING), info, null,
                                              target(region), MODERN);
         assertTrue(notes.isEmpty(), notes.toString());
      }

      assertNull(info.getSourceField());
      assertNull(info.getTargetField());
      assertEquals(0, info.getXFieldCount());
      assertEquals(0, info.getYFieldCount());
   }

   @Test
   void theModelRoundTripsThroughBuildAndApply() {
      GanttVSChartInfo info = gantt();
      info.addYField(dimension("Task", XSchema.STRING));

      for(int i = 0; i < REGIONS.length; i++) {
         dnd.dropToGantt(dimension(NAMES[i], XSchema.STRING), info, null, target(REGIONS[i]),
                         MODERN);
      }

      ChartInfoModelBuilder builder = builder();
      ChartBindingModel model = builder.createChartBinding(info, new PlotDescriptor(), false);

      assertEquals("Id", model.getTaskIdField().getFullName());
      assertEquals("Pred", model.getPredecessorField().getFullName());
      assertEquals("Type", model.getLinkTypeField().getFullName());
      assertEquals("Lag", model.getLagField().getFullName());
      assertEquals(OriginalDescriptor.TASK_ID, model.getTaskIdField().getOriginal().getSource());
      assertEquals(OriginalDescriptor.PREDECESSOR,
                   model.getPredecessorField().getOriginal().getSource());
      assertEquals(OriginalDescriptor.LINK_TYPE,
                   model.getLinkTypeField().getOriginal().getSource());
      assertEquals(OriginalDescriptor.LAG, model.getLagField().getOriginal().getSource());

      // the apply path writes the model back to a fresh chart
      model.setXFields(new ArrayList<>());
      model.setYFields(new ArrayList<>());
      model.setGroupFields(new ArrayList<>());
      GanttVSChartInfo ncinfo = (GanttVSChartInfo) info.clone();
      ncinfo.setTaskIdField(null);
      ncinfo.setPredecessorField(null);
      ncinfo.setLinkTypeField(null);
      ncinfo.setLagField(null);
      builder.updateChartInfo(model, info, ncinfo, new ChartDescriptor());

      assertEquals("Id", ncinfo.getTaskIdField().getFullName());
      assertEquals("Pred", ncinfo.getPredecessorField().getFullName());
      assertEquals("Type", ncinfo.getLinkTypeField().getFullName());
      assertEquals("Lag", ncinfo.getLagField().getFullName());

      for(ChartRef ref : new ChartRef[] { ncinfo.getTaskIdField(), ncinfo.getPredecessorField(),
                                          ncinfo.getLinkTypeField(), ncinfo.getLagField() })
      {
         assertInstanceOf(VSChartDimensionRef.class, ref);
         assertEquals(XConstants.SORT_NONE, ((VSChartDimensionRef) ref).getOrder());
      }

      // unbinding in the model unbinds the chart
      model.setLagField(null);
      GanttVSChartInfo cleared = (GanttVSChartInfo) info.clone();
      builder.updateChartInfo(model, info, cleared, new ChartDescriptor());
      assertNull(cleared.getLagField());
      assertNotNull(cleared.getTaskIdField());
   }

   @Test
   void removingTheWorksheetColumnClearsTheField() {
      GanttVSChartInfo info = bound();
      ChartVSAssembly chart = chart(info);

      chart.removeBindingCol("Pred");

      assertNull(info.getPredecessorField());
      assertNotNull(info.getTaskIdField());
      assertNotNull(info.getLinkTypeField());
      assertNotNull(info.getLagField());

      chart.removeBindingCol("Id");
      chart.removeBindingCol("Type");
      chart.removeBindingCol("Lag");

      assertNull(info.getTaskIdField());
      assertNull(info.getLinkTypeField());
      assertNull(info.getLagField());
      // the other slots are not touched by a link column
      assertNotNull(info.getStartField());
      assertNotNull(info.getEndField());
   }

   @Test
   void changingTheSourceClearsFieldsWhoseColumnIsMissing() {
      GanttVSChartInfo info = bound();
      ChartVSAssembly chart = chart(info);

      // the new source keeps Id and Lag, and loses Pred and Type
      ColumnSelection columns = new ColumnSelection();

      for(String name : new String[] { "Task", "Begin", "Finish", "Id", "Lag" }) {
         columns.addAttribute(new ColumnRef(new AttributeRef(null, name)));
      }

      VSAssemblyInfoHandler handler =
         new VSAssemblyInfoHandler(null, null, null, null, null);

      try(MockedStatic<VSUtil> util = mockStatic(
         VSUtil.class, CALLS_REAL_METHODS))
      {
         util.when(() -> VSUtil.getBaseColumns(
            any(), eq(false))).thenReturn(columns);
         handler.validateBinding(chart);
      }

      assertEquals("Id", info.getTaskIdField().getFullName());
      assertNull(info.getPredecessorField());
      assertNull(info.getLinkTypeField());
      assertEquals("Lag", info.getLagField().getFullName());
      assertNotNull(info.getStartField());
   }

   @Test
   void convertingTheDimensionToMeasureClearsTheGanttSlot() {
      GanttVSChartInfo info = bound();
      VSChartDataHandler data = new VSChartDataHandler(
         new VSChartHandler(null, null, null), mock(VSAssemblyInfoHandler.class), null);

      boolean changed = data.fixChartInfo(info, "Lag", VSChartDataHandler.CONVERT_TO_MEASURE);

      assertTrue(changed);
      assertNull(info.getLagField());
      assertNotNull(info.getTaskIdField());
      assertNotNull(info.getPredecessorField());
      assertNotNull(info.getLinkTypeField());

      for(String name : new String[] { "Id", "Pred", "Type" }) {
         data.fixChartInfo(info, name, VSChartDataHandler.CONVERT_TO_MEASURE);
      }

      assertNull(info.getTaskIdField());
      assertNull(info.getPredecessorField());
      assertNull(info.getLinkTypeField());
   }

   @Test
   void convertingAFieldToDimensionKeepsTheLinkSlots() {
      GanttVSChartInfo info = bound();
      VSChartDataHandler data = new VSChartDataHandler(
         new VSChartHandler(null, null, null), mock(VSAssemblyInfoHandler.class), null);

      // the slots already hold dimensions, so turning the column into a dimension leaves them
      data.fixChartInfo(info, "Id", VSChartDataHandler.CONVERT_TO_DIMENSION);

      assertNotNull(info.getTaskIdField());
   }

   @Test
   void switchingAwayFromGanttDoesNotTurnTheLinkFieldsIntoYFields() {
      GanttVSChartInfo info = bound();
      info.setProgressField(numeric("Done"));

      ChartInfo result = new ChangeChartTypeProcessor(
         GraphTypes.CHART_GANTT, GraphTypes.CHART_BAR, null, info).process();

      List<String> y = new ArrayList<>();

      for(ChartRef ref : result.getYFields()) {
         y.add(ref.getFullName());
      }

      // the plain Gantt fields still become Y fields, as before
      assertTrue(y.contains("Begin"), y.toString());
      assertTrue(y.contains("Finish"), y.toString());

      for(String name : NAMES) {
         assertFalse(y.contains(name), name + " in " + y);

         for(ChartRef ref : result.getXFields()) {
            assertNotEquals(name, ref.getFullName());
         }

         for(ChartRef ref : result.getGroupFields()) {
            assertNotEquals(name, ref.getFullName());
         }
      }
   }

   @Test
   void theQueryStaysUngroupedWithTheFourFieldsBound() {
      ColumnSelection columns = new ColumnSelection();

      for(String name : new String[] { "Task", "Begin", "Finish", "Id", "Pred", "Type", "Lag" }) {
         columns.addAttribute(new ColumnRef(new AttributeRef(null, name)));
      }

      GanttVSChartInfo plain = gantt();
      plain.addYField(dimension("Task", XSchema.STRING));
      plain.setStartField(date("Begin"));
      plain.setEndField(date("Finish"));
      plain.update(new Viewsheet(), columns, false, null, null, null);
      assertFalse(plain.isAggregated());

      GanttVSChartInfo linked = bound();
      linked.update(new Viewsheet(), columns, false, null, null, null);

      assertFalse(linked.isAggregated(), "the link dimensions made the Gantt grouped");
      assertEquals(plain.isAggregated(), linked.isAggregated());
      assertEquals(AggregateFormula.NONE, ((ChartAggregateRef) linked.getStartField())
         .getFormula());
      assertEquals(AggregateFormula.NONE, ((ChartAggregateRef) linked.getEndField())
         .getFormula());
      assertEquals(plain.getXFieldCount(), linked.getXFieldCount());
      assertEquals(plain.getGroupFieldCount(), linked.getGroupFieldCount());
   }

   // a Gantt with its Y, Start, End and the four link slots bound through the drop handler
   private GanttVSChartInfo bound() {
      GanttVSChartInfo info = gantt();
      info.addYField(dimension("Task", XSchema.STRING));
      info.setStartField(date("Begin"));
      info.setEndField(date("Finish"));

      for(int i = 0; i < REGIONS.length; i++) {
         dnd.dropToGantt(dimension(NAMES[i], XSchema.STRING), info, null, target(REGIONS[i]),
                         MODERN);
      }

      return info;
   }

   private ChartVSAssembly chart(VSChartInfo info) {
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.setVSChartInfo(info);
      chart.setChartDescriptor(new ChartDescriptor());
      return chart;
   }

   private static ChartInfoModelBuilder builder() {
      VisualFrameModelFactoryService visualService =
         new VisualFrameModelFactoryService(new ArrayList<>());
      ChartAestheticService aesService = mock(ChartAestheticService.class);
      ChartRefModelFactoryService real = new ChartRefModelFactoryService(
         List.of(new ChartDimensionInfoFactory.VSChartDimensionInfoFactory(
                    mock(DataRefModelFactoryService.class))));
      // the dimension refs go through the real factory, the aggregates the tests do not
      // care about get a bare model
      ChartRefModelFactoryService refService =
         mock(ChartRefModelFactoryService.class, AdditionalAnswers.delegatesTo(real));
      doAnswer(inv -> {
         if(inv.getArgument(0) instanceof ChartAggregateRef) {
            ChartRefModel model = new AllChartAggregateRefModel();
            model.setOriginal(inv.getArgument(2));
            return model;
         }

         return real.createRefModel(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2));
      }).when(refService).createRefModel(any(), any(), any());

      return new ChartInfoModelBuilder(refService, aesService, null, visualService)
      {
         @Override
         protected VizContext getVizContext() {
            return VizContext.LEGACY;
         }

         @Override
         protected SortOptionModel createSortOptionModel() {
            return null;
         }

         @Override
         protected FormulaOptionModel createFormulaOptionModel(BAggregateRefModel cmodel) {
            return new FormulaOptionModel(false);
         }
      };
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

   private static VSChartAggregateRef numeric(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(XSchema.DOUBLE);
      return ref;
   }

   private static VSChartAggregateRef date(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(XSchema.DATE);
      ref.setFormula(AggregateFormula.NONE);
      return ref;
   }

   private static BindingDropTarget target(int region) {
      BindingDropTarget target = new BindingDropTarget();
      target.setDropType(String.valueOf(region));
      target.setDropIndex(0);
      return target;
   }

   private static final VizContext MODERN = VizContext.of(VizMark.MODERN_LIGHT);

   private ChartDndHandler dnd;
}
