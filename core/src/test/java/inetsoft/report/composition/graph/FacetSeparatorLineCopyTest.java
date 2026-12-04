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

import inetsoft.graph.AxisSpec;
import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.FacetCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.Scale;
import inetsoft.report.StyleConstants;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A funnel's value axis and a dimension-only chart's fake value axis copy their line from another
 * axis. The facet panel separators read that copy, so on a modern chart it must count as seeded
 * off only when its source line is: a line the author hid removes the separators, as on classic.
 * A modern funnel's value line stays off unless the author set the stage line.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FacetSeparatorLineCopyTest {
   // stages on Y under Region, the measure on X; the Region panels stack, split by the Y grid
   @Test
   void aModernFacetedFunnelKeepsItsSeparators() {
      Grids grids = funnelByRows(VizMark.MODERN_LIGHT, false);
      assertEquals(StyleConstants.THIN_LINE, grids.y);
      assertEquals(funnelByRows(null, false), grids);
   }

   @Test
   void aModernFacetedFunnelDropsItsSeparatorsWhenTheAuthorHidesTheStageLine() {
      Grids grids = funnelByRows(VizMark.MODERN_LIGHT, true);
      assertEquals(GraphConstants.NONE, grids.y);
      assertEquals(funnelByRows(null, true), grids);
   }

   @Test
   void aClassicFacetedFunnelIsUnchanged() {
      assertEquals(new Grids(StyleConstants.THIN_LINE, StyleConstants.THIN_LINE),
                   funnelByRows(null, false));
      assertEquals(new Grids(StyleConstants.THIN_LINE, GraphConstants.NONE),
                   funnelByRows(null, true));
   }

   // Region on X beside the measure, stages on Y; the Region panels sit side by side
   @Test
   void aModernFunnelFacetedByColumnsFollowsItsAxisLines() {
      assertEquals(funnelByColumns(null, false), funnelByColumns(VizMark.MODERN_LIGHT, false));
      assertEquals(new Grids(GraphConstants.NONE, GraphConstants.NONE),
                   funnelByColumns(VizMark.MODERN_LIGHT, true));
   }

   @Test
   void aClassicFunnelFacetedByColumnsIsUnchanged() {
      assertEquals(new Grids(StyleConstants.THIN_LINE, StyleConstants.THIN_LINE),
                   funnelByColumns(null, false));
      assertEquals(new Grids(GraphConstants.NONE, GraphConstants.NONE),
                   funnelByColumns(null, true));
   }

   // dimensions only, so a fake value axis on the left copies the Product line
   @Test
   void aModernFakeAxisFacetKeepsItsSeparators() {
      Grids grids = fakeAxis(VizMark.MODERN_LIGHT, false);
      assertEquals(StyleConstants.THIN_LINE, grids.x);
      assertEquals(fakeAxis(null, false), grids);
   }

   @Test
   void aModernFakeAxisFacetDropsItsSeparatorsWhenTheAuthorHidesTheLine() {
      Grids grids = fakeAxis(VizMark.MODERN_LIGHT, true);
      assertEquals(GraphConstants.NONE, grids.x);
      assertEquals(fakeAxis(null, true), grids);
   }

   @Test
   void aClassicFakeAxisFacetIsUnchanged() {
      assertEquals(new Grids(StyleConstants.THIN_LINE, StyleConstants.THIN_LINE),
                   fakeAxis(null, false));
      assertEquals(new Grids(GraphConstants.NONE, StyleConstants.THIN_LINE),
                   fakeAxis(null, true));
   }

   // the value axis has no labels, ticks or grid, so its line marks nothing
   @Test
   void aModernFunnelDrawsNoValueAxisLine() {
      EGraph graph = funnel(VizMark.MODERN_LIGHT, false, null);
      assertEquals(Set.of(false), lines(graph, RectCoord::getYScale));
      assertEquals(Set.of(true), lines(graph, RectCoord::getXScale));
   }

   @Test
   void aModernFunnelValueLineFollowsAStageLineTheAuthorShows() {
      EGraph graph = funnel(VizMark.MODERN_LIGHT, false, true);
      assertEquals(Set.of(true), lines(graph, RectCoord::getYScale));

      for(RectCoord rect : innerRects(graph)) {
         assertEquals(rect.getXScale().getAxisSpec().getLineColor(),
                      rect.getYScale().getAxisSpec().getLineColor());
      }
   }

   @Test
   void aModernFunnelValueLineFollowsAStageLineTheAuthorHides() {
      EGraph graph = funnel(VizMark.MODERN_LIGHT, false, false);
      assertEquals(Set.of(false), lines(graph, RectCoord::getYScale));
      assertEquals(Set.of(false), lines(graph, RectCoord::getXScale));
   }

   @Test
   void aClassicFunnelValueLineStillCopiesTheStageLine() {
      assertEquals(Set.of(true), lines(funnel(null, false, null), RectCoord::getYScale));
      assertEquals(Set.of(false), lines(funnel(null, false, false), RectCoord::getYScale));
      assertEquals(Set.of(true), lines(funnel(null, true, null), RectCoord::getYScale));
      assertEquals(Set.of(true), lines(funnelByColumnsGraph(null, false), RectCoord::getYScale));
   }

   @Test
   void aModernFacetedFunnelDrawsNoInnerValueLinesAndKeepsItsSeparators() {
      EGraph graph = funnel(VizMark.MODERN_LIGHT, true, null);
      assertEquals(Set.of(false), lines(graph, RectCoord::getYScale));
      assertEquals(Set.of(true), lines(graph, RectCoord::getXScale));
      assertEquals(StyleConstants.THIN_LINE, grids(graph).y);
   }

   @Test
   void aModernFacetedFunnelValueLinesFollowAStageLineTheAuthorShows() {
      EGraph graph = funnel(VizMark.MODERN_LIGHT, true, true);
      assertEquals(Set.of(true), lines(graph, RectCoord::getYScale));
      assertEquals(StyleConstants.THIN_LINE, grids(graph).y);
   }

   @Test
   void aModernFunnelFacetedByColumnsDrawsNoInnerValueLines() {
      EGraph graph = funnelByColumnsGraph(VizMark.MODERN_LIGHT, false);
      assertEquals(Set.of(false), lines(graph, RectCoord::getYScale));
      assertEquals(funnelByColumns(null, false), grids(graph));
   }

   // the reference: a seeded-off value line still keeps the separators of a plain faceted bar
   @Test
   void aModernFacetedBarStillKeepsItsSeparators() {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addXField(dim("Region"));
      info.addXField(dim("State"));
      info.addYField(agg("V"));
      assertEquals(StyleConstants.THIN_LINE,
                   render(info, GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT).x);
   }

   private static Grids funnelByRows(VizMark mark, boolean hideStage) {
      return grids(funnel(mark, true, hideStage ? Boolean.FALSE : null));
   }

   // stages on Y (under Region when faceted); stageLine is the author's stage line, null if unset
   private static EGraph funnel(VizMark mark, boolean faceted, Boolean stageLine) {
      VSChartDimensionRef stage = dim("State");
      DefaultVSChartInfo info = new DefaultVSChartInfo();

      if(faceted) {
         info.addYField(dim("Region"));
      }

      info.addYField(stage);
      info.addXField(agg("V"));
      return stageLine == null ? graph(info, GraphTypes.CHART_FUNNEL, mark, true) :
         graph(info, GraphTypes.CHART_FUNNEL, mark, stageLine, stage);
   }

   private static Grids funnelByColumns(VizMark mark, boolean hideLines) {
      return grids(funnelByColumnsGraph(mark, hideLines));
   }

   // with every dimension line hidden, as Hide Axis on both leaves them
   private static EGraph funnelByColumnsGraph(VizMark mark, boolean hideLines) {
      VSChartDimensionRef region = dim("Region");
      VSChartDimensionRef stage = dim("State");
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addXField(region);
      info.addXField(agg("V"));
      info.addYField(stage);
      return hideLines ? graph(info, GraphTypes.CHART_FUNNEL, mark, false, region, stage) :
         graph(info, GraphTypes.CHART_FUNNEL, mark, true);
   }

   private static Grids fakeAxis(VizMark mark, boolean hideProduct) {
      VSChartDimensionRef product = dim("Product");
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addXField(dim("Region"));
      info.addXField(dim("State"));
      info.addYField(product);
      return hideProduct ? render(info, GraphTypes.CHART_POINT, mark, product) :
         render(info, GraphTypes.CHART_POINT, mark);
   }

   private static Grids render(DefaultVSChartInfo info, int type, VizMark mark,
                               ChartRef... hidden)
   {
      return grids(graph(info, type, mark, false, hidden));
   }

   // line is the axis line the author sets on each of the authored refs
   private static EGraph graph(DefaultVSChartInfo info, int type, VizMark mark, boolean line,
                               ChartRef... authored)
   {
      info.setChartType(type);
      info.setRTChartType(type);
      info.updateChartType(false);

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(info);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);

      for(ChartRef ref : authored) {
         ref.getAxisDescriptor().setAuthorLineVisible(line);
      }

      Object[][] rows = new Object[13][];
      rows[0] = new Object[] { "Region", "State", "Product", "Sum(V)" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { i % 2 == 0 ? "East" : "West",
                                  i % 3 == 0 ? "CA" : (i % 3 == 1 ? "NY" : "TX"),
                                  i % 4 < 2 ? "P1" : "P2", (double) (i * 100) };
      }

      return GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null).createEGraph();
   }

   private static Grids grids(EGraph graph) {
      RectCoord outer = (RectCoord) ((FacetCoord) graph.getCoordinate()).getOuterCoordinate();
      return new Grids(outer.getXScale().getAxisSpec().getGridStyle(),
                       outer.getYScale().getAxisSpec().getGridStyle());
   }

   // each panel's funnel: the stage scale on X, the value scale on Y
   private static List<RectCoord> innerRects(EGraph graph) {
      Coordinate coord = graph.getCoordinate();
      Coordinate[] inners = coord instanceof FacetCoord facet ?
         facet.getInnerCoordinates() : new Coordinate[] { coord };
      List<RectCoord> rects = Arrays.stream(inners)
         .filter(RectCoord.class::isInstance).map(RectCoord.class::cast).toList();
      assertFalse(rects.isEmpty());

      for(RectCoord rect : rects) {
         assertInstanceOf(LinearScale.class, rect.getYScale());
      }

      return rects;
   }

   private static Set<Boolean> lines(EGraph graph, Function<RectCoord, Scale> axis) {
      return innerRects(graph).stream().map(rect -> axis.apply(rect).getAxisSpec())
         .map(AxisSpec::isLineVisible).collect(Collectors.toSet());
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }

   // the outer facet scales' grids: x splits the panel columns, y the panel rows
   private record Grids(int x, int y) {
   }
}
