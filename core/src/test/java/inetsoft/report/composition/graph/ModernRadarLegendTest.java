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
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.legend.ColorLegendItem;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marked filled radar keys its series with solid swatches next to its translucent fill. A
 * classic filled radar, and every other marked type, keep the legend at the element's alpha.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernRadarLegendTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedFilledRadarSetsTheOpaqueLegend() {
      for(VizMark mark : VizMark.values()) {
         assertTrue(graph(GraphTypes.CHART_FILL_RADAR, mark, seeded()).isLegendOpaque(),
                    mark.toString());
      }
   }

   @Test
   void aClassicFilledRadarDoesNot() {
      assertFalse(graph(GraphTypes.CHART_FILL_RADAR, null, new ChartDescriptor())
                     .isLegendOpaque());
   }

   @Test
   void otherMarkedTypesDoNot() {
      for(int type : new int[] { GraphTypes.CHART_RADAR, GraphTypes.CHART_AREA,
                                 GraphTypes.CHART_BAR, GraphTypes.CHART_LINE })
      {
         assertFalse(graph(type, VizMark.MODERN_LIGHT, new ChartDescriptor()).isLegendOpaque(),
                     "type " + type);
      }
   }

   @Test
   void aMarkedFilledRadarDrawsSolidSwatchesAtTheSeededAlpha() {
      assertEquals(List.of(255, 255), swatchAlphas(VizMark.MODERN_LIGHT, seeded()));
      assertEquals(List.of(255, 255), swatchAlphas(VizMark.MODERN_DARK, seeded()));
   }

   @Test
   void anAuthorsAlphaOnAMarkedFilledRadarKeepsTheSwatchesSolid() {
      assertEquals(List.of(255, 255), swatchAlphas(VizMark.MODERN_LIGHT, authored(0.5)));
   }

   @Test
   void aClassicFilledRadarKeepsItsSwatchesAtTheElementsAlpha() {
      // the area's own 0.8
      assertEquals(List.of(204, 204), swatchAlphas(null, new ChartDescriptor()));
      // an author's alpha
      assertEquals(List.of(128, 128), swatchAlphas(null, authored(0.5)));
   }

   // what the type seed leaves on a marked filled radar
   private static ChartDescriptor seeded() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setAlpha(0.3, CompositeValue.Type.DEFAULT);
      return desc;
   }

   private static ChartDescriptor authored(double alpha) {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setAlpha(alpha);
      return desc;
   }

   private static EGraph graph(int chartType, VizMark mark, ChartDescriptor desc) {
      return generator(chartType, mark, desc).createEGraph();
   }

   // each colour swatch's alpha on a plotted filled radar
   private static List<Integer> swatchAlphas(VizMark mark, ChartDescriptor desc) {
      GraphGenerator gen = generator(GraphTypes.CHART_FILL_RADAR, mark, desc);
      VGraph vgraph = Plotter.getPlotter(gen.createEGraph())
         .plotAndLayout(gen.getData(), 0, 0, 420, 280);
      LegendGroup group = vgraph.getLegendGroup();
      assertNotNull(group, "premise: a legend");
      List<Integer> alphas = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof ColorLegendItem item) {
               assertNotNull(item.getSymbolColor(), "premise: a swatch colour");
               alphas.add(item.getSymbolColor().getAlpha());
            }
         }
      }

      return alphas;
   }

   // Sum(A), Sum(B), Sum(C) as the spokes, RSer on colour
   private static GraphGenerator generator(int chartType, VizMark mark, ChartDescriptor desc) {
      VSChartInfo cinfo = GraphTypes.isRadar(chartType) ? new RadarVSChartInfo() :
         new DefaultVSChartInfo();
      VSChartAggregateRef a = agg("A");
      VSChartAggregateRef b = agg("B");
      VSChartAggregateRef c = agg("C");
      VSChartDimensionRef series = dim("RSer");
      cinfo.addYField(a);
      cinfo.addYField(b);
      cinfo.addYField(c);
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(series);
      color.setRTDataRef(series);
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "RSer", GraphUtil.getName(a), GraphUtil.getName(b), GraphUtil.getName(c) },
         { "S1", 1.0, 2.0, 3.0 },
         { "S2", 3.0, 2.0, 1.0 } };

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());
      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      BaseField field = new BaseField(name);
      field.setDataType(XSchema.DOUBLE);
      agg.setDataRef(field);
      agg.setFormulaValue("Sum");
      return agg;
   }
}
