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
package inetsoft.report.composition.graph;

import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.lens.MaxRowsTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * A modern legend's entries are counted once, on a composer draw that a seed asked for, and the
 * verdict is saved; a viewer, metadata, empty or cut draw never counts. TableView1 has 30 years and
 * 2 storm types.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class LegendCountViewsheetTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void theComposerCountsOnce() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      assertEquals(Viewsheet.SHEET_DESIGN_MODE, box.getMode(), "premise: a composer sheet");
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      assertEquals(LegendsDescriptor.TOP, layout(info), "premise: the seeded bar position");
      assertTrue(info.isLegendCountPending(), "premise: a count is requested");

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertEquals(LegendsDescriptor.RIGHT, layout(info));
      assertTrue(info.isLegendCrowded());
      assertFalse(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.RIGHT, pair.getEGraph().getLegendLayout());
      // the rerun plotted
      assertTrue(pair.isCompleted());
      assertFalse(pair.isFailed(), () -> String.valueOf(pair.getFailure()));
      assertNotNull(pair.getRealSizeVGraph());
   }

   @Test
   void aMetadataDrawLeavesTheCountPending() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      box.getViewsheet().getViewsheetInfo().setMetadata(true);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertFalse(pair.isFailed(), () -> String.valueOf(pair.getFailure()));
      assertTrue(LegendEntryCount.count(pair.getEGraph()) > 0, "premise: entries drawn");
      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertTrue(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.TOP, pair.getEGraph().getLegendLayout());
   }

   @Test
   void aDrawWithNoRowsLeavesTheCountPending() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      info.setPreConditionList(noRows());

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertFalse(pair.isFailed(), () -> String.valueOf(pair.getFailure()));
      assertEquals(0, LegendEntryCount.count(pair.getEGraph()), "premise: no entries drawn");
      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertTrue(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.TOP, pair.getEGraph().getLegendLayout());
   }

   @Test
   void aNarrowLegendStaysTop() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "year", "type");

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertFalse(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.TOP, pair.getEGraph().getLegendLayout());
   }

   @Test
   void theViewerNeverCounts() throws Exception {
      ViewsheetSandbox box = sandbox(viewer);
      assertEquals(Viewsheet.SHEET_RUNTIME_MODE, box.getMode(), "premise: a viewer sheet");
      ChartVSAssemblyInfo info = addBar(box, "type", "year");

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertTrue(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.TOP, pair.getEGraph().getLegendLayout());
   }

   @Test
   void noCountWithoutARequest() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      info.clearLegendCountPending();

      VGraphPair pair = box.getVGraphPair(CHART, true, null);

      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertEquals(LegendsDescriptor.TOP, pair.getEGraph().getLegendLayout());
   }

   @Test
   void aCutDrawLeavesTheCountPending() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      VGraphPair pair = new VGraphPair();

      try(MockedStatic<VSAQuery> ignored = cutFirstFetch(box)) {
         pair.initGraph(box, CHART, null, false, 1);
      }

      assertTrue(pair.isDataCut(), "premise: the draw's data was cut");
      int count = LegendEntryCount.count(pair.getEGraph());
      assertTrue(count > 0 && count <= LegendEntryCount.CROWDED_ABOVE,
                 "premise: the cut rows draw a short legend, " + count);
      assertEquals(LegendsDescriptor.TOP, layout(info));
      assertFalse(info.isLegendCrowded());
      assertTrue(info.isLegendCountPending());
   }

   @Test
   void aCutDrawKeepsTheSavedVerdict() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      info.setLegendCrowded(true);
      info.reseedLegendPlacement();
      assertEquals(LegendsDescriptor.RIGHT, layout(info), "premise: a saved crowded verdict");
      assertTrue(info.isLegendCountPending(), "premise: a count is requested");
      VGraphPair pair = new VGraphPair();

      try(MockedStatic<VSAQuery> ignored = cutFirstFetch(box)) {
         pair.initGraph(box, CHART, null, false, 1);
      }

      assertTrue(pair.isDataCut(), "premise: the draw's data was cut");
      assertEquals(LegendsDescriptor.RIGHT, layout(info));
      assertTrue(info.isLegendCrowded());
      assertTrue(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.RIGHT, pair.getEGraph().getLegendLayout());
   }

   @Test
   void theRedrawOfACutDrawCountsTheFullData() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year");
      VGraphPair pair;

      try(MockedStatic<VSAQuery> ignored = cutFirstFetch(box)) {
         pair = box.getVGraphPair(CHART, true, null);
      }

      assertFalse(pair.isFailed(), () -> String.valueOf(pair.getFailure()));
      assertFalse(pair.isDataCut(), "premise: the cut pair was drawn again");
      assertEquals(LegendsDescriptor.RIGHT, layout(info));
      assertTrue(info.isLegendCrowded());
      assertFalse(info.isLegendCountPending());
      assertEquals(LegendsDescriptor.RIGHT, pair.getEGraph().getLegendLayout());
   }

   @Test
   void aClassicChartDrawsTheSameFromCutData() throws Exception {
      ViewsheetSandbox box = sandbox(composer);
      ChartVSAssemblyInfo info = addBar(box, "type", "year", null);
      int classic = layout(info);
      assertEquals(LegendsDescriptor.RIGHT, classic, "premise: the classic position");
      VGraphPair cut = new VGraphPair();

      try(MockedStatic<VSAQuery> ignored = cutFirstFetch(box)) {
         cut.initGraph(box, CHART, null, false, 1);
      }

      assertTrue(cut.isDataCut(), "premise: the draw's data was cut");
      assertEquals(classic, layout(info));
      assertFalse(info.isLegendCrowded());
      assertEquals(classic, cut.getEGraph().getLegendLayout());

      VGraphPair full = box.getVGraphPair(CHART, true, null);

      assertFalse(full.isDataCut());
      assertEquals(classic, layout(info));
      assertFalse(info.isLegendCrowded());
      assertEquals(classic, full.getEGraph().getLegendLayout());
   }

   // the chart's first fetch reads only its first rows and is flagged as cut by a cancel
   private static MockedStatic<VSAQuery> cutFirstFetch(ViewsheetSandbox box) {
      MockedStatic<VSAQuery> queries = mockStatic(VSAQuery.class, CALLS_REAL_METHODS);
      AtomicInteger fetches = new AtomicInteger();

      queries.when(() -> VSAQuery.createVSAQuery(any(), any(), eq(DataMap.NORMAL)))
         .thenAnswer(invocation -> {
            VSAQuery query = (VSAQuery) invocation.callRealMethod();
            VSAssembly assembly = invocation.getArgument(1);

            // the sheet's own fetch, not the metadata query on a cloned sandbox
            if(invocation.getArgument(0) != box || !CHART.equals(assembly.getName()) ||
               fetches.getAndIncrement() > 0)
            {
               return query;
            }

            VSAQuery cut = spy(query);
            doAnswer(call -> {
               VSDataSet full = (VSDataSet) query.getData();
               return new VSDataSet(new MaxRowsTableLens(full.getTable(), CUT_ROWS),
                                    full.getDataRefs());
            }).when(cut).getData();
            doReturn(true).when(cut).isDataCancelled(any());
            doReturn(false).when(cut).isFetchCancelledByQuery();
            return cut;
         });

      return queries;
   }

   private static ViewsheetSandbox sandbox(RuntimeViewsheetExtension sheet) {
      return sheet.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   // a marked bar of Sum(wind) by the x column, with the color column on Color
   private static ChartVSAssemblyInfo addBar(ViewsheetSandbox box, String x, String color) {
      return addBar(box, x, color, VizMark.MODERN_LIGHT);
   }

   // a bar of Sum(wind) by the x column, with the color column on Color; classic when unmarked
   private static ChartVSAssemblyInfo addBar(ViewsheetSandbox box, String x, String color,
                                             VizMark mark)
   {
      Viewsheet vs = box.getViewsheet();
      SourceInfo source =
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(source);
      VSChartInfo cinfo = chart.getVSChartInfo();
      cinfo.addXField(dim(x));

      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      cinfo.addYField(agg);

      VSAestheticRef colorRef = new VSAestheticRef();
      colorRef.setDataRef(dim(color));
      colorRef.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(colorRef);
      cinfo.setChartType(GraphTypes.CHART_BAR);

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      vs.addAssembly(chart);
      return info;
   }

   // a type no row has
   private static ConditionList noRows() {
      AssetCondition cond = new AssetCondition(XSchema.STRING);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("no such type");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "type")), cond, 0));
      return list;
   }

   private static int layout(ChartVSAssemblyInfo info) {
      return info.getChartDescriptor().getLegendsDescriptor().getLayout();
   }

   private static VSChartDimensionRef dim(String col) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, col)));
      dim.setGroupColumnValue(col);
      dim.setOrder(XConstants.SORT_ASC);
      return dim;
   }

   private static OpenViewsheetEvent openViewsheetEvent(boolean viewer) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(viewer);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(openViewsheetEvent(false));

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(openViewsheetEvent(true));

   private static final String TABLE = "TableView1";
   private static final String CHART = "ChartLegendCount";
   // the first type's first years
   private static final int CUT_ROWS = 3;
}
