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

import inetsoft.graph.GraphPaintContext;
import inetsoft.graph.GraphPaintContextImpl;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.GridLine;
import inetsoft.graph.visual.GraphVO;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82505: the tile bleed guards of the modern look (axes left to the axis tiles, bottom axis
 * tile moved down 1 px) must not change what a classic (unmarked) chart paints.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class ChartTilePaintTest {
   @Test
   void aClassicPlotTilePaintsTheAxesAsBefore() throws Exception {
      VGraphPair pair = pair(null);

      assertFalse(modern(pair), "premise: classic");
      GraphPaintContext ctx = plotContext(pair);
      assertTrue(ctx.paintVisual(mock(Axis.class)), "the classic plot tile paints the axes");
   }

   @Test
   void aModernPlotTileLeavesTheAxesToTheAxisTiles() throws Exception {
      VGraphPair pair = pair(VizMark.MODERN_LIGHT);

      assertTrue(modern(pair), "premise: modern");
      GraphPaintContext ctx = plotContext(pair);
      assertFalse(ctx.paintVisual(mock(Axis.class)), "the modern plot tile has no axes");
   }

   @Test
   void theClassicPaintRuleKeepsTheGridLinesOfAnAxislessTile() {
      Axis axis = mock(Axis.class);
      GridLine grid = mock(GridLine.class);
      when(grid.getAxis()).thenReturn(axis);

      GraphPaintContext classic = new GraphPaintContextImpl.Builder()
         .classicPaint(true).paintAxes(false).build();
      GraphPaintContext modern = new GraphPaintContextImpl.Builder().paintAxes(false).build();

      assertFalse(classic.paintVisual(grid), "classic: a grid line follows its axis");
      assertTrue(modern.paintVisual(grid), "modern: a grid line is always painted");
   }

   @Test
   void theClassicPaintRuleDropsAFacetCellWithoutVisuals() {
      GraphVO cell = mock(GraphVO.class);

      GraphPaintContext classic = new GraphPaintContextImpl.Builder()
         .classicPaint(true).paintVOVisuals(false).build();
      GraphPaintContext modern = new GraphPaintContextImpl.Builder().paintVOVisuals(false).build();

      assertFalse(classic.paintVisual(cell), "classic: as before");
      assertTrue(modern.paintVisual(cell), "modern: a facet sub-graph carries its own axes");
   }

   private VGraphPair pair(VizMark mark) throws Exception {
      ViewsheetSandbox box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone());
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef type = new VSChartDimensionRef(
         new ColumnRef(new AttributeRef(null, "type")));
      type.setGroupColumnValue("type");
      info.addXField(type);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      chart.getChartInfo().setVizMark(mark);
      vs.addAssembly(chart);
      return box.getVGraphPair(CHART, true, null);
   }

   private static boolean modern(VGraphPair pair) throws Exception {
      java.lang.reflect.Field field = VGraphPair.class.getDeclaredField("modern");
      field.setAccessible(true);
      return field.getBoolean(pair);
   }

   private static GraphPaintContext plotContext(VGraphPair pair) throws Exception {
      Method method = VGraphPair.class.getDeclaredMethod("getPlotContext",
                                                         inetsoft.graph.VGraph.class);
      method.setAccessible(true);
      return (GraphPaintContext) method.invoke(pair, pair.getExpandedVGraph());
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());

   private static final String TABLE = "TableView1";
   private static final String CHART = "ChartTilePaint";
}
