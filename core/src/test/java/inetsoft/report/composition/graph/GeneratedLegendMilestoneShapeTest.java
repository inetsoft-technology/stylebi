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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt milestone shape in the colour legend follows the per-chart modern mark: a chart with a
 * viz mark enables it, a classic chart (no mark) and a report (VizContext.LEGACY) leave it off.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class GeneratedLegendMilestoneShapeTest {
   @Test
   void aModernChartEnablesTheMilestoneShape() {
      assertTrue(createGraph(VizMark.MODERN_LIGHT).isLegendMilestoneShape());
   }

   @Test
   void aClassicChartLeavesTheMilestoneShapeOff() {
      assertFalse(createGraph(null).isLegendMilestoneShape());
   }

   private static EGraph createGraph(VizMark mark) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Year", "Region", "Total" });

      for(String year : new String[] { "2020", "2021" }) {
         for(String region : new String[] { "A", "B" }) {
            rows.add(new Object[] { year, region, 10.0 });
         }
      }

      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(GraphTypes.CHART_BAR_STACK);
      cinfo.setRTChartType(GraphTypes.CHART_BAR_STACK);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(total);
      VSAestheticRef color = new VSAestheticRef();
      color.setALLDataRef(new VSChartDimensionRef(new BaseField("Region")));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.updateChartType(false);

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());

      GraphGenerator generator = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows.toArray(new Object[0][])),
         new VariableTable(), null, XSourceInfo.NONE, null);
      return generator.createEGraph();
   }
}
