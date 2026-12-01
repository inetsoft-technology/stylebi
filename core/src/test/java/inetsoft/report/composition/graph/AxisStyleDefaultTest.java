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
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.internal.ICoordinate;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82505: a classic (unmarked) chart renders as on main, with the double axis style that
 * frames the plot; only a marked (modern) chart gets the single axis style.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AxisStyleDefaultTest {
   @Test
   void theEngineDefaultIsTheDoubleAxis() {
      assertEquals(AxisSpec.AXIS_DOUBLE, new AxisSpec().getAxisStyle());
      assertEquals(AxisSpec.AXIS_DOUBLE, new LinearScale().getAxisSpec().getAxisStyle());
   }

   @Test
   void aClassicChartKeepsTheDoubleAxisAndTheFrame() {
      RectCoord rect = draw(null);

      assertEquals(AxisSpec.AXIS_DOUBLE, rect.getXScale().getAxisSpec().getAxisStyle());
      assertEquals(AxisSpec.AXIS_DOUBLE, rect.getYScale().getAxisSpec().getAxisStyle());
      assertDrawn(rect.getAxisAt(ICoordinate.TOP_AXIS), "top axis line of the plot frame");
      assertDrawn(rect.getAxisAt(ICoordinate.RIGHT_AXIS), "right axis line of the plot frame");
   }

   @Test
   void aMarkedChartGetsTheSingleAxis() {
      RectCoord rect = draw(VizMark.MODERN_LIGHT);

      assertEquals(AxisSpec.AXIS_SINGLE, rect.getXScale().getAxisSpec().getAxisStyle());
      assertEquals(AxisSpec.AXIS_SINGLE, rect.getYScale().getAxisSpec().getAxisStyle());
      DefaultAxis top = rect.getAxisAt(ICoordinate.TOP_AXIS);
      DefaultAxis right = rect.getAxisAt(ICoordinate.RIGHT_AXIS);
      assertTrue(top == null || top.getZIndex() < 0, "no top axis line");
      assertTrue(right == null || right.getZIndex() < 0, "no right axis line");
   }

   private static void assertDrawn(DefaultAxis axis, String what) {
      assertNotNull(axis, what);
      assertTrue(axis.getZIndex() >= 0, what);
   }

   private static RectCoord draw(VizMark mark) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      VSChartDimensionRef cat = new VSChartDimensionRef(new BaseField("Cat"));
      cat.setGroupColumnValue("Cat");
      VSChartAggregateRef sum = new VSChartAggregateRef();
      BaseField field = new BaseField("Sum");
      field.setDataType(XSchema.DOUBLE);
      sum.setDataRef(field);
      sum.setFormulaValue("Sum");
      cinfo.addXField(cat);
      cinfo.addYField(sum);
      cinfo.updateChartType(false);

      Object[][] rows = {
         { GraphUtil.getName(cat), GraphUtil.getName(sum) },
         { "a", 10.0 }, { "b", 20.0 }, { "c", 15.0 } };
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);

      GraphGenerator gen = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 240);
      return assertInstanceOf(RectCoord.class, vgraph.getCoordinate(), "premise: a rect");
   }
}
