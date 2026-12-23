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
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.element.RelationElement;
import inetsoft.graph.element.RelationElement.Algorithm;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.PlotDescriptor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84973: a network or circular network saved with inPlot off was drawn pinned to the
 * bottom left of the plot, as it is only centred and shrunk to fit when in plot.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphDefaultRelationInPlotTest {
   @Test
   void aNetworkIsInPlotWhenThePlotSaysNot() {
      assertTrue(isInPlot(Algorithm.ORGANIC), "network");
      assertTrue(isInPlot(Algorithm.CIRCLE), "circular network");
   }

   // a tree keeps the saved setting: in plot would change how large it scrolls
   @Test
   void aTreeFollowsThePlot() {
      assertFalse(isInPlot(Algorithm.COMPACT_TREE));
   }

   private static boolean isInPlot(Algorithm algorithm) {
      PlotDescriptor plot = new PlotDescriptor();
      plot.setInPlot(false);
      RelationElement element = new RelationElement("Source", "Target");
      element.setAlgorithm(algorithm);
      EGraph graph = new EGraph();
      graph.addElement(element);
      graph.setCoordinate(new RelationCoord());

      return GraphDefault.isInPlot(plot, element, graph);
   }
}
