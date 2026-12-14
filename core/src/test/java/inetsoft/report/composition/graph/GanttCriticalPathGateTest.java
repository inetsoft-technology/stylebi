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

import inetsoft.graph.element.*;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.composition.graph.GanttLinkChartTest.Chart;
import inetsoft.report.composition.graph.GanttLinkChartTest.Plot;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * When the generator sets the critical path on the bar and link elements of a Gantt: the option
 * on, a modern chart that draws its tasks, and Task ID and Predecessor both bound.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathGateTest {
   @Test
   void theOptionOnSetsTheViewOnBothElementsInLight() {
      Plot plot = new Chart().criticalPath().plot();

      assertView(plot, GanttCriticalPathRenderTest.LIGHT);
   }

   @Test
   void theOptionOnSetsTheViewOnBothElementsInDark() {
      Plot plot = new Chart().criticalPath().dark().plot();

      assertView(plot, GanttCriticalPathRenderTest.DARK);
   }

   @Test
   void theColumnsAreTheTaskLinkAndTheBarsStartAndEnd() {
      Plot plot = new Chart().criticalPath().plot();
      IntervalElement bar = bars(plot).get(0);
      GanttCriticalPathRows.Columns cols = bar.getCriticalColumns();

      assertEquals("id", cols.task());
      assertEquals("predecessor_id", cols.predecessor());
      assertEquals("type", cols.linkType());
      assertEquals("lag", cols.lag());
      assertEquals(bar.getVar(0), cols.start());
      assertEquals(bar.getBaseVar(0), cols.end());
      assertEquals(cols, links(plot).get(0).getCriticalColumns());
   }

   @Test
   void aLinkTypeAndLagThatAreNotBoundAreNull() {
      Plot plot = new Chart().criticalPath().unbind("linkType").unbind("lag").plot();
      GanttCriticalPathRows.Columns cols = bars(plot).get(0).getCriticalColumns();

      assertNotNull(cols);
      assertNull(cols.linkType());
      assertNull(cols.lag());
   }

   @Test
   void theOptionOffSetsNothing() {
      assertNone(new Chart().plot());
   }

   @Test
   void anUnboundTaskIdOrPredecessorSetsNothing() {
      for(String unbound : new String[] { "taskId", "predecessor" }) {
         assertNone(new Chart().criticalPath().unbind(unbound).plot());
      }
   }

   @Test
   void aSummaryLevelSetsNothing() {
      assertNone(new Chart().criticalPath().phases().level(0).plot());
   }

   @Test
   void aClassicChartSetsNothing() {
      assertNone(new Chart().criticalPath().classic().plot());
   }

   @Test
   void aBrushedChartSetsNothingOnAnyElement() {
      Plot plot = new Chart().criticalPath().brushed().plot();
      int all = 0;
      int own = 0;

      for(IntervalElement bar : bars(plot)) {
         if(bar.getVar(0).startsWith(ElementVO.ALL_PREFIX)) {
            all++;
         }
         else {
            own++;
         }
      }

      assertEquals(1, all, "premise: an all-data pass");
      assertEquals(1, own, "premise: the chart's own pass");
      assertEquals(1, links(plot).size(), "premise: the arrows");
      assertNone(plot);
   }

   private static void assertView(Plot plot, Color[] colours) {
      List<IntervalElement> bars = bars(plot);
      List<LinkElement> links = links(plot);

      assertEquals(1, bars.size(), "premise");
      assertEquals(1, links.size(), "premise");

      IntervalElement bar = bars.get(0);
      assertNotNull(bar.getCriticalColumns());
      assertEquals(colours[0], bar.getCriticalColor());
      assertEquals(colours[4], bar.getCriticalEdgeColor());
      assertEquals(colours[1], bar.getMutedColor());
      assertEquals(colours[2], bar.getMutedEdgeColor());
      assertEquals(colours[3], bar.getHatchColor());
      assertNotNull(links.get(0).getCriticalColumns());
      assertEquals(colours[0], links.get(0).getCriticalColor());
   }

   private static void assertNone(Plot plot) {
      for(GraphElement elem : plot.elements) {
         if(elem instanceof IntervalElement bar) {
            assertNull(bar.getCriticalColumns());
         }
         else if(elem instanceof LinkElement link) {
            assertNull(link.getCriticalColumns());
         }
      }
   }

   private static List<IntervalElement> bars(Plot plot) {
      List<IntervalElement> list = new ArrayList<>();

      for(GraphElement elem : plot.elements) {
         if(elem instanceof IntervalElement bar) {
            list.add(bar);
         }
      }

      return list;
   }

   private static List<LinkElement> links(Plot plot) {
      List<LinkElement> list = new ArrayList<>();

      for(GraphElement elem : plot.elements) {
         if(elem instanceof LinkElement link) {
            list.add(link);
         }
      }

      return list;
   }
}
