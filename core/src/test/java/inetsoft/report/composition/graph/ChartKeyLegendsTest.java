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
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.composition.region.IndexedSet;
import inetsoft.report.composition.region.LegendArea;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.AffineTransform;
import java.util.Arrays;
import java.util.List;

import static inetsoft.report.composition.graph.ChartKeyTableTest.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The legends a chart's key draws from are named as the drawn legends are.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartKeyLegendsTest {
   @Test
   void aColourLegendIsNamedAsItsDrawnLegend() {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(measure("Total"));
      cinfo.setColorField(color("Region"));
      cinfo.updateChartType(false);
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      info.setViewsheet(new Viewsheet());
      GraphGenerator generator = GraphGenerator.getGenerator(
         info, null, new DefaultDataSet(ROWS), new VariableTable(), null, XSourceInfo.NONE, null);
      EGraph graph = generator.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(generator.getData(), 0, 0, 800, 400);
      assertEquals(1, vgraph.getLegendGroup().getLegendCount(), "premise: one drawn legend");
      LegendArea drawn = new LegendArea(vgraph.getLegendGroup(), 0, graph, new AffineTransform(),
                                        generator.getData(), new IndexedSet<>());

      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(graph);

      assertEquals(1, sources.size());
      ChartKeyLegends.Ref ref = sources.get(0).ref();
      assertEquals("Color", ref.type());
      assertEquals("Region", ref.field());
      assertTrue(ref.dimension());
      assertFalse(ref.node());
      assertEquals(drawn.getAestheticType(), ref.type());
      assertEquals(drawn.getField(), ref.field());
      assertEquals(drawn.getTargetFields(), ref.targets());
      assertEquals(drawn.isNodeAesthetic(), ref.node());
      assertEquals(drawn.isCategorical(), ref.dimension());
   }

   @Test
   void aColourMergedIntoAShapeIsTheShapeLegend() {
      EGraph graph = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      }, desc -> { });

      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(graph);

      assertEquals(1, sources.size());
      assertEquals("Shape", sources.get(0).ref().type());
      assertEquals("Region", sources.get(0).ref().field());
   }

   @Test
   void aColourMergedIntoALineIsTheLineLegend() {
      EGraph graph = chart(GraphTypes.CHART_LINE, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalLineFrameWrapper()));
      }, desc -> { });

      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(graph);

      assertEquals(1, sources.size());
      assertEquals("Line", sources.get(0).ref().type());
   }

   @Test
   void aMultiStyleChartGivesEachMeasuresLegend() {
      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(multiStyle());

      assertEquals(2, sources.size());
      assertEquals("Color", sources.get(0).ref().type());
      assertEquals("Region", sources.get(0).ref().field());
      assertEquals(List.of("Total"), sources.get(0).ref().targets());
      assertEquals("Color", sources.get(1).ref().type());
      assertEquals("Tier", sources.get(1).ref().field());
      assertEquals(List.of("Profit"), sources.get(1).ref().targets());
   }

   @Test
   void anAuthorHiddenColourLegendIsStillNamed() {
      EGraph hidden = bar(false);
      assertEquals(0, hidden.getVisualFrames().length, "premise: no colour legend shows");

      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(hidden);

      assertEquals(1, sources.size());
      assertEquals("Color", sources.get(0).ref().type());
      assertEquals("Region", sources.get(0).ref().field());
   }

   @Test
   void sizeAndGradientLegendsAreNot() {
      EGraph three = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
         info.setSizeField(measureAesthetic("Total", new LinearSizeFrameWrapper()));
      }, desc -> { });
      assertEquals(3, three.getKeyFrames().length, "premise: colour, size and shape legends");

      List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(three);

      assertEquals(1, sources.size());
      assertEquals("Color", sources.get(0).ref().type());

      EGraph gradient = chart(GraphTypes.CHART_POINT, ROWS, info -> {
         info.setColorField(measureAesthetic("Total", new GradientColorFrameWrapper()));
         info.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
      }, desc -> { });

      assertEquals(List.of(), ChartKeyLegends.of(gradient));
   }

   @Test
   void aNullGraphHasNone() {
      assertEquals(List.of(), ChartKeyLegends.of(null));
   }

   @Test
   void theOrderIsTheKeysOrder() {
      for(EGraph graph : new EGraph[] { multiStyle(), bar(true) }) {
         List<VisualFrame> expected = Arrays.stream(graph.getKeyFrames())
            .filter(frame -> ChartKeyTable.isKeyFrame(graph, frame)).toList();
         List<ChartKeyLegends.Source> sources = ChartKeyLegends.of(graph);

         assertFalse(expected.isEmpty(), "premise: key frames");
         assertEquals(expected.size(), sources.size());

         for(int i = 0; i < expected.size(); i++) {
            assertSame(expected.get(i), sources.get(i).frame(), "source " + i);
         }
      }
   }
}
