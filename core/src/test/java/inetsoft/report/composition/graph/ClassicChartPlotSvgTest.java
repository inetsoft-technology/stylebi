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

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A classic (unmarked) chart shows its plot tile in an img, so the plot tile must not carry the
 * animation/hover hint: SVGAnimationDOMInjector keys everything it injects (entrance animation,
 * area ghost fills, hover CSS) off that rendering hint, and only a chart delivered as inline SVG
 * should get it. The inline decision follows the chart's own viz mark. A modern chart in the same
 * sandbox is the positive control, so the classic assertion cannot pass just because the hint is
 * never set.
 *
 * Batik (BatikSVGSupport) is not on the core test classpath, so SVGSupport is stubbed and the
 * hint is observed on the graphics the stub hands out, which is what writeSVG reads.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class ClassicChartPlotSvgTest {
   private SVGSupport savedSvgSupport;
   private final List<Graphics2D> tiles = new ArrayList<>();

   @BeforeEach
   void stubSvgSupport() {
      SVGSupport support = mock(SVGSupport.class);
      // every tile is an SVG tile, backed by a real raster graphics so painting works
      when(support.isSVGGraphics(any())).thenReturn(true);
      when(support.createSVGGraphics()).thenAnswer(inv -> {
         Graphics2D g = spy(new BufferedImage(1500, 1500, BufferedImage.TYPE_INT_ARGB)
                               .createGraphics());
         tiles.add(g);
         return g;
      });
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = support;
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void classicLineChartPlotTileCarriesNoAnimationHint() throws Exception {
      ChartVSAssembly chart = addLineChart();
      chart.getVSAssemblyInfo().setVizMark(null);

      Graphics2D tile = plotTile();

      verify(tile, never()).setRenderingHint(eq(SVGSupport.ANIMATION_KEY), any());
   }

   @Test
   void modernLineChartPlotTileCarriesTheAnimationHint() throws Exception {
      ChartVSAssembly chart = addLineChart();
      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);

      Graphics2D tile = plotTile();

      verify(tile).setRenderingHint(eq(SVGSupport.ANIMATION_KEY), eq(SVGSupport.ANIMATION_LINE));
   }

   @Test
   void theGateFollowsTheMarkAtRequestTime() throws Exception {
      ChartVSAssembly chart = addLineChart();

      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      verify(plotTile()).setRenderingHint(eq(SVGSupport.ANIMATION_KEY), any());

      // Revert on the same pair: the next plot request must come back without the hint.
      chart.getVSAssemblyInfo().setVizMark(null);
      verify(plotTile(), never()).setRenderingHint(eq(SVGSupport.ANIMATION_KEY), any());
   }

   private ChartVSAssembly addLineChart() throws Exception {
      ViewsheetSandbox box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      SourceInfo source =
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(source);
      VSChartInfo info = chart.getVSChartInfo();

      VSChartDimensionRef year =
         new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, "year")));
      year.setGroupColumnValue("year");
      year.setOrder(XConstants.SORT_ASC);
      info.addXField(year);

      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);

      info.setChartType(GraphTypes.CHART_LINE);
      info.setRTChartType(GraphTypes.CHART_LINE);
      info.updateChartType(false);
      vs.addAssembly(chart);
      return chart;
   }

   // Requests the plot tile the way AssemblyImageService does for a plot_area request.
   private Graphics2D plotTile() throws Exception {
      ViewsheetSandbox box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      assertNotNull(pair, "graph pair");
      Graphics2D g = pair.getPlotGraphic(0, 0, true);
      assertNotNull(g, "plot tile");
      assertTrue(tiles.contains(g), "tile came from the SVG stub");
      return g;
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
   private static final String CHART = "ChartClassicSvg";
}
