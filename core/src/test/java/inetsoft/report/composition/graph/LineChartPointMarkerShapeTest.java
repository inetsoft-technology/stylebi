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
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.aesthetic.ShapeFrame;
import inetsoft.graph.aesthetic.StaticShapeFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.PointElement;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A line chart with point markers on keeps the filled dot unless a marker shape is set. An area
 * chart draws points only for an explicitly chosen marker (#84841).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LineChartPointMarkerShapeTest {
   private static PointElement pointElement(String markerShape) {
      return findPoint(createGraph(GraphTypes.CHART_LINE, markerShape, 0)).orElseGet(
         () -> fail("no point element on a line chart with point markers on"));
   }

   private static Optional<PointElement> findPoint(EGraph graph) {
      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point) {
            return Optional.of(point);
         }
      }

      return Optional.empty();
   }

   private static EGraph createGraph(int chartType, String markerShape, int markerSize) {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(chartType);
      info.setRTChartType(chartType);
      info.addXField(new VSChartDimensionRef(new BaseField("Product")));
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setDataRef(new BaseField("Sales"));
      sales.setFormula(AggregateFormula.SUM);
      info.addYField(sales);
      info.updateChartType(false);

      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setPointLine(true);
      desc.getPlotDescriptor().setMarkerShape(markerShape);
      desc.getPlotDescriptor().setMarkerSize(markerSize);

      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "Product", "Sum(Sales)" }, { "A", 10.0 }, { "B", 20.0 }, { "C", 30.0 } });
      GraphGenerator gen = GraphGenerator.getGenerator(
         info, desc, null, null, data, new VariableTable(), XSourceInfo.NONE, null);
      return gen.createEGraph();
   }

   @ParameterizedTest
   @ValueSource(ints = { GraphTypes.CHART_AREA, GraphTypes.CHART_AREA_STACK,
                         GraphTypes.CHART_STEP_AREA, GraphTypes.CHART_STEP_AREA_STACK })
   void areaChartWithoutChosenMarkerHasNoPoints(int chartType) {
      assertTrue(findPoint(createGraph(chartType, null, 0)).isEmpty());
   }

   @ParameterizedTest
   @ValueSource(ints = { GraphTypes.CHART_AREA, GraphTypes.CHART_AREA_STACK,
                         GraphTypes.CHART_STEP_AREA, GraphTypes.CHART_STEP_AREA_STACK })
   void areaChartWithChosenMarkerHasPoints(int chartType) {
      ShapeFrame shaped = findPoint(createGraph(chartType, "square", 0)).orElseThrow()
         .getShapeFrame();
      assertEquals(GShape.FILLED_SQUARE, ((StaticShapeFrame) shaped).getShape());

      ShapeFrame sized = findPoint(createGraph(chartType, null, 8)).orElseThrow()
         .getShapeFrame();
      assertEquals(GShape.FILLED_CIRCLE, ((StaticShapeFrame) sized).getShape());
   }

   @Test
   void nullMarkerShapeKeepsFilledCircle() {
      ShapeFrame frame = pointElement(null).getShapeFrame();

      assertInstanceOf(StaticShapeFrame.class, frame);
      assertEquals(GShape.FILLED_CIRCLE, ((StaticShapeFrame) frame).getShape());
   }

   @Test
   void explicitMarkerShapeStillMaps() {
      ShapeFrame frame = pointElement("square").getShapeFrame();

      assertInstanceOf(StaticShapeFrame.class, frame);
      assertNotEquals(GShape.FILLED_CIRCLE, ((StaticShapeFrame) frame).getShape());
   }
}
