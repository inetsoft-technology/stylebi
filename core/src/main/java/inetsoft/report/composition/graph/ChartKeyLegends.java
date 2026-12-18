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
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.internal.GTool;
import inetsoft.report.composition.region.LegendArea;

import java.util.ArrayList;
import java.util.List;

/**
 * The legends a chart's key draws from, each named as a drawn legend of it would be.
 */
public final class ChartKeyLegends {
   private ChartKeyLegends() {
   }

   /**
    * Find the legends the key of a graph draws from.
    * @param graph the built graph.
    * @return the frames {@link ChartKeyTable} reads, in its order.
    */
   public static List<Source> of(EGraph graph) {
      List<Source> sources = new ArrayList<>();

      if(graph == null) {
         return sources;
      }

      for(VisualFrame frame : graph.getKeyFrames()) {
         if(ChartKeyTable.isKeyFrame(graph, frame)) {
            Legend legend = Legend.createLegend(frame, graph);
            Ref ref = new Ref(GTool.getFrameType(frame.getClass()), frame.getField(),
                              GraphUtil.getTargetFields(frame, graph),
                              GraphUtil.isNodeAestheticFrame(frame, legend.getGraphElement()),
                              LegendArea.isDimensionFrame(frame));
            sources.add(new Source(frame, ref));
         }
      }

      return sources;
   }

   /**
    * What names a legend descriptor.
    * @param type the aesthetic type.
    * @param field the field of the legend's frame.
    * @param targets the measures the legend is for.
    * @param node true for a network's node legend.
    * @param dimension true if the legend is of a dimension.
    */
   public record Ref(String type, String field, List<String> targets, boolean node,
                     boolean dimension)
   {
   }

   /**
    * A key frame and the legend it is drawn as.
    */
   public record Source(VisualFrame frame, Ref ref) {
   }
}
