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

import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.PolarCoord;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Where a generated radar starts its first spoke under the modern mark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernRadarStartTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedRadarStartsAtTwelveAndRunsClockwise() {
      for(int type : new int[] { GraphTypes.CHART_RADAR, GraphTypes.CHART_FILL_RADAR }) {
         PolarCoord coord = (PolarCoord) threeMeasures(type, VizMark.MODERN_LIGHT)
            .createEGraph().getCoordinate();

         assertTrue(coord.isClockwiseFromTop(), "type " + type);
         assertTrue(coord.drawsClockwise(), "type " + type + " is not turned");
         assertEquals(List.of(90.0, -30.0, -150.0),
                      rounded(spokeAngles(threeMeasures(type, VizMark.MODERN_LIGHT))),
                      "type " + type);
      }
   }

   @Test
   void aMarkedOneMeasureRadarStartsAtTwelve() {
      assertTrue(((PolarCoord) oneMeasure(VizMark.MODERN_LIGHT).createEGraph().getCoordinate())
                    .isClockwiseFromTop());
      assertEquals(List.of(90.0, -30.0, -150.0),
                   rounded(spokeAngles(oneMeasure(VizMark.MODERN_LIGHT))));
   }

   @Test
   void aClassicRadarKeepsTheClassicStart() {
      for(int type : new int[] { GraphTypes.CHART_RADAR, GraphTypes.CHART_FILL_RADAR }) {
         assertFalse(((PolarCoord) threeMeasures(type, null).createEGraph().getCoordinate())
                        .isClockwiseFromTop(), "type " + type);
         assertEquals(List.of(60.0, 180.0, -60.0), rounded(spokeAngles(threeMeasures(type, null))),
                      "type " + type);
      }

      assertFalse(((PolarCoord) oneMeasure(null).createEGraph().getCoordinate())
                     .isClockwiseFromTop());
      assertEquals(List.of(60.0, 180.0, -60.0), rounded(spokeAngles(oneMeasure(null))));
   }

   // the drawn direction of each spoke, in spoke order, degrees counter-clockwise from 3 o'clock
   private static List<Double> spokeAngles(GraphGenerator gen) {
      VGraph vgraph =
         Plotter.getPlotter(gen.createEGraph()).plotAndLayout(gen.getData(), 0, 0, 400, 400);
      Coordinate coord = vgraph.getCoordinate();
      List<Double> angles = new ArrayList<>();

      assertInstanceOf(PolarCoord.class, coord, "premise: a radar");

      for(Axis axis : coord.getAxes(false)) {
         if(axis instanceof DefaultAxis) {
            AffineTransform trans = axis.getScreenTransform();
            Point2D p0 = trans.transform(new Point2D.Double(0, 0), null);
            Point2D p1 = trans.transform(new Point2D.Double(100, 0), null);
            angles.add(Math.toDegrees(Math.atan2(p1.getY() - p0.getY(), p1.getX() - p0.getX())));
         }
      }

      return angles;
   }

   private static List<Double> rounded(List<Double> angles) {
      return angles.stream().map(a -> (double) Math.round(a)).map(a -> a == -180 ? 180 : a)
         .toList();
   }

   // a radar of Sum(Price), Avg(Quantity) and Sum(Discount)
   private static GraphGenerator threeMeasures(int type, VizMark mark) {
      RadarVSChartInfo radar = new RadarVSChartInfo();
      VSChartAggregateRef price = agg("Price", "Sum");
      VSChartAggregateRef qty = agg("Quantity", "Average");
      VSChartAggregateRef discount = agg("Discount", "Sum");
      radar.addYField(price);
      radar.addYField(qty);
      radar.addYField(discount);
      radar.setChartType(type);
      radar.setRTChartType(type);
      radar.updateChartType(false);
      Object[][] rows = {
         { GraphUtil.getName(price), GraphUtil.getName(qty), GraphUtil.getName(discount) },
         { 10.0, 20.0, 30.0 },
         { 30.0, 20.0, 10.0 },
      };

      return generator(radar, rows, mark);
   }

   // a radar of Sum(Price) across three states
   private static GraphGenerator oneMeasure(VizMark mark) {
      RadarVSChartInfo radar = new RadarVSChartInfo();
      VSChartAggregateRef price = agg("Price", "Sum");
      VSChartDimensionRef state = new VSChartDimensionRef(new BaseField("State"));
      state.setGroupColumnValue("State");
      radar.addYField(price);
      radar.addGroupField(state);
      radar.setChartType(GraphTypes.CHART_RADAR);
      radar.setRTChartType(GraphTypes.CHART_RADAR);
      radar.updateChartType(false);
      Object[][] rows = {
         { "State", GraphUtil.getName(price) },
         { "CA", 1.0 },
         { "NY", 2.0 },
         { "TX", 3.0 },
      };

      return generator(radar, rows, mark);
   }

   private static GraphGenerator generator(VSChartInfo cinfo, Object[][] rows, VizMark mark) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      return GraphGenerator.getGenerator(assemblyInfo, null,
                                         new inetsoft.graph.data.DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE,
                                         new Dimension(400, 400));
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      BaseField field = new BaseField(name);
      field.setDataType(XSchema.DOUBLE);
      agg.setDataRef(field);
      agg.setFormulaValue(formula);
      return agg;
   }
}
