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

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.coord.FacetCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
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

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A funnel's value axis and a dimension-only chart's fake value axis copy their line from another
 * axis. The facet panel separators read that copy, so on a modern chart it must count as seeded
 * off only when its source line is: a line the author hid removes the separators, as on classic.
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
      VSChartDimensionRef stage = dim("State");
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addYField(dim("Region"));
      info.addYField(stage);
      info.addXField(agg("V"));
      return hideStage ? render(info, GraphTypes.CHART_FUNNEL, mark, stage) :
         render(info, GraphTypes.CHART_FUNNEL, mark);
   }

   // with every dimension line hidden, as Hide Axis on both leaves them
   private static Grids funnelByColumns(VizMark mark, boolean hideLines) {
      VSChartDimensionRef region = dim("Region");
      VSChartDimensionRef stage = dim("State");
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addXField(region);
      info.addXField(agg("V"));
      info.addYField(stage);
      return hideLines ? render(info, GraphTypes.CHART_FUNNEL, mark, region, stage) :
         render(info, GraphTypes.CHART_FUNNEL, mark);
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
      info.setChartType(type);
      info.setRTChartType(type);
      info.updateChartType(false);

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(info);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);

      for(ChartRef ref : hidden) {
         ref.getAxisDescriptor().setAuthorLineVisible(false);
      }

      Object[][] rows = new Object[13][];
      rows[0] = new Object[] { "Region", "State", "Product", "Sum(V)" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { i % 2 == 0 ? "East" : "West",
                                  i % 3 == 0 ? "CA" : (i % 3 == 1 ? "NY" : "TX"),
                                  i % 4 < 2 ? "P1" : "P2", (double) (i * 100) };
      }

      EGraph graph = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null).createEGraph();
      RectCoord outer = (RectCoord) ((FacetCoord) graph.getCoordinate()).getOuterCoordinate();
      return new Grids(outer.getXScale().getAxisSpec().getGridStyle(),
                       outer.getYScale().getAxisSpec().getGridStyle());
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
