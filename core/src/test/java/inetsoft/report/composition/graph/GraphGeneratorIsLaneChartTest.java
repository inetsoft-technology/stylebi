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
/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83488: the chart types whose y titles are a row above the plot are the rectangular,
 * non-3D ones (the same test the dialog and the axis length estimate share).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphGeneratorIsLaneChartTest {
   @Test
   void rectangularTypesAreLaneCharts() {
      for(int type : new int[] { GraphTypes.CHART_BAR, GraphTypes.CHART_LINE,
                                 GraphTypes.CHART_POINT, GraphTypes.CHART_AREA })
      {
         assertTrue(GraphGenerator.isLaneChart(info(type)), "type " + type);
      }
   }

   @Test
   void threeDPolarMapAndRelationTypesAreNot() {
      for(int type : new int[] { GraphTypes.CHART_3D_BAR, GraphTypes.CHART_PIE,
                                 GraphTypes.CHART_RADAR, GraphTypes.CHART_MAP,
                                 GraphTypes.CHART_TREEMAP, GraphTypes.CHART_NETWORK,
                                 GraphTypes.CHART_MEKKO })
      {
         assertFalse(GraphGenerator.isLaneChart(info(type)), "type " + type);
      }
   }

   // F1: the chart type rule and the coordinate rule of the layout agree. The marimekko builds a
   // MekkoCoord (a parallel chart a ParallelCoord, only under the polar radar types, already excluded), not a RectCoord (issue 4.2: only
   // rectangular coordinates have a row), so neither type is a lane chart.
   @Test
   void theTypeRuleAgreesWithTheCoordinateRule() {
      assertFalse(inetsoft.graph.VGraph.isLaneCoord(new inetsoft.graph.coord.MekkoCoord()));
      assertFalse(GraphGenerator.isLaneChart(info(GraphTypes.CHART_MEKKO)));
      assertTrue(inetsoft.graph.VGraph.isLaneCoord(new inetsoft.graph.coord.RectCoord()));
      assertTrue(GraphGenerator.isLaneChart(info(GraphTypes.CHART_BAR)));
   }

   @Test
   void noChartInfoIsNotALaneChart() {
      assertFalse(GraphGenerator.isLaneChart(null));
   }

   private static VSChartInfo info(int type) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      return cinfo;
   }
}
