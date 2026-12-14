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

import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.LinkVO;
import inetsoft.report.composition.graph.GanttLinkChartTest.Chart;
import inetsoft.report.composition.graph.GanttLinkChartTest.Plot;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.composition.region.ChartToolTip;
import inetsoft.report.composition.region.DefaultArea;
import inetsoft.report.composition.region.PlotArea;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.GraphBuilder;
import inetsoft.web.graph.model.ChartModel;
import inetsoft.web.graph.model.ChartRegion;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tooltips of a Gantt while its critical path view is on, as the client gets them: a bar
 * says it is on the critical path or how many working days it has of slack, an arrow the same,
 * a task outside the network says nothing more, and with the view off no tooltip changes. The
 * bar colour legend is not created while the view is on.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathTooltipTest {
   // batik is not on the core test classpath, and text painting asks it about the graphics
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void restoreSvgSupport() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void aCriticalBarSaysItIsOnTheCriticalPath() {
      Map<String, String> tips = barTips(new Chart().criticalPath().plot());

      assertEquals("Yes", value(tips.get("T04"), "Critical path"), tips.get("T04"));
      assertNull(value(tips.get("T04"), "Slack"), tips.get("T04"));
   }

   @Test
   void aBarWithSlackSaysHowManyWorkingDays() {
      Map<String, String> tips = barTips(new Chart().criticalPath().plot());

      assertEquals("1 working day", value(tips.get("T03"), "Slack"), tips.get("T03"));
      assertEquals("3 working days", value(tips.get("T09"), "Slack"), tips.get("T09"));
      assertNull(value(tips.get("T03"), "Critical path"), tips.get("T03"));
   }

   @Test
   void aTaskOutsideTheNetworkGetsNoExtraLine() {
      Object[] lone = { "T20", "Standalone", date(17),
                        date(22), null, null, null };
      Map<String, String> tips = barTips(new Chart().criticalPath().extra(lone).plot());
      Map<String, String> off = barTips(new Chart().extra(lone).plot());

      assertNotNull(tips.get("T20"), "premise: the task has a bar");
      assertNull(value(tips.get("T20"), "Slack"), tips.get("T20"));
      assertNull(value(tips.get("T20"), "Critical path"), tips.get("T20"));
      assertEquals(off.get("T20"), tips.get("T20"), "as it is with the view off");
   }

   @Test
   void theOptionOffAddsNothingToABar() {
      Map<String, String> tips = barTips(new Chart().plot());

      assertTrue(tips.size() >= 10, "premise: a tooltip per task: " + tips.keySet());

      for(Map.Entry<String, String> e : tips.entrySet()) {
         assertNull(value(e.getValue(), "Slack"), e.getKey());
         assertNull(value(e.getValue(), "Critical path"), e.getKey());
      }
   }

   @Test
   void aCriticalArrowSaysItIsOnTheCriticalPath() {
      Map<String, String> tips = linkTips(new Chart().criticalPath().plot());

      assertEquals("Yes", value(tips.get("T07->T08"), "Critical path"), tips.get("T07->T08"));
      assertNull(value(tips.get("T07->T08"), "Slack"), tips.get("T07->T08"));
      // the type and lag stay as they were
      assertEquals("finish-to-finish", value(tips.get("T07->T08"), "Link Type"));
   }

   @Test
   void anArrowWithSlackSaysHowManyWorkingDays() {
      Map<String, String> tips = linkTips(new Chart().criticalPath().plot());

      assertEquals("1 working day", value(tips.get("T03->T04"), "Slack"), tips.get("T03->T04"));
      assertNull(value(tips.get("T03->T04"), "Critical path"), tips.get("T03->T04"));
   }

   @Test
   void anArrowsSlackIsItsLinkSlackPlusItsSuccessorsSlack() {
      Map<String, String> tips = linkTips(new Chart().criticalPath().plot());

      // the days the predecessor could slip along the link: link 1 + T04 0
      assertEquals("1 working day", value(tips.get("T03->T04"), "Slack"));
      // tight links into a task with slack: link 0 + the successor's slack
      assertEquals("1 working day", value(tips.get("T01->T03"), "Slack"));
      assertEquals("1 working day", value(tips.get("T02->T05"), "Slack"));
      assertEquals("3 working days", value(tips.get("T06->T09"), "Slack"));
      assertEquals("1 working day", value(tips.get("T11->T10"), "Slack"));
      // links out of a task with slack into a critical task
      assertEquals("1 working day", value(tips.get("T05->T06"), "Slack"));
      assertEquals("3 working days", value(tips.get("T09->T11"), "Slack"));

      // a non-critical arrow never says 0
      for(Map.Entry<String, String> e : tips.entrySet()) {
         String slack = value(e.getValue(), "Slack");

         if(slack != null) {
            assertFalse(slack.startsWith("0 "), e.getKey() + ": " + e.getValue());
         }
      }
   }

   @Test
   void theOptionOffAddsNothingToAnArrow() {
      Map<String, String> tips = linkTips(new Chart().plot());

      assertEquals(15, tips.size(), "premise: a tooltip per link");

      for(Map.Entry<String, String> e : tips.entrySet()) {
         assertNull(value(e.getValue(), "Slack"), e.getKey());
         assertNull(value(e.getValue(), "Critical path"), e.getKey());
      }
   }

   @Test
   void theBarColourLegendIsNotCreatedWhileTheViewIsOn() {
      LegendGroup off = new Chart().colored().plot().vgraph.getLegendGroup();
      LegendGroup on = new Chart().colored().criticalPath().plot().vgraph.getLegendGroup();

      assertTrue(off != null && off.getLegendCount() == 1, "premise: the bars have a legend");
      assertTrue(on == null || on.getLegendCount() == 0, "no legend of colours not drawn");
   }

   @Test
   void aBrushedChartIsTheChartWithTheOptionOff() {
      Chart off = new Chart().colored().brushed();
      Chart on = new Chart().colored().brushed().criticalPath();
      LegendGroup legend = on.plot().vgraph.getLegendGroup();
      LegendGroup offLegend = off.plot().vgraph.getLegendGroup();

      assertEquals(offLegend == null ? 0 : offLegend.getLegendCount(),
                   legend == null ? 0 : legend.getLegendCount(), "the colour legend");
      assertEquals(barTips(off.plot()), barTips(on.plot()), "the tooltips");
      assertEquals(linkTips(off.plot()), linkTips(on.plot()), "the arrow tooltips");
   }

   // ---- harness -----------------------------------------------------------------------------

   // the tooltip of every bar, by task id
   private static Map<String, String> barTips(Plot plot) {
      Map<String, String> tips = new TreeMap<>();
      Regions regions = regions(plot);

      for(int i = 0; i < regions.areas.length; i++) {
         if(regions.areas[i].getVisualizable() instanceof BarVO bar) {
            String id = GanttLinkChartTest.taskId(bar);

            // a one-day tick has no tooltip text, with the view on or off
            if(id != null && regions.regions.get(i).tipIdx() >= 0 &&
               regions.strings.get(regions.regions.get(i).tipIdx()) != null)
            {
               tips.put(id, regions.strings.get(regions.regions.get(i).tipIdx()));
            }
         }
      }

      return tips;
   }

   // the tooltip of every arrow, by "predecessor->task"
   private static Map<String, String> linkTips(Plot plot) {
      Map<String, String> tips = new TreeMap<>();
      Regions regions = regions(plot);

      for(int i = 0; i < regions.areas.length; i++) {
         if(regions.areas[i].getVisualizable() instanceof LinkVO vo) {
            tips.put(GanttLinkChartTest.pair(vo),
                     regions.strings.get(regions.regions.get(i).tipIdx()));
         }
      }

      return tips;
   }

   private record Regions(DefaultArea[] areas, List<ChartRegion> regions, List<String> strings) {
   }

   // the plot regions the client gets, with the string dictionary they index
   private static Regions regions(Plot plot) {
      ChartArea chartArea = new ChartArea(plot.vgraph, plot.egraph, plot.data, null, plot.info,
                                          true);
      PlotArea plotArea = chartArea.getPlotArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      ArrayList<String> strings = new ArrayList<>();
      Mockito.when(model.getStringDictionary()).thenReturn(strings);
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(new ArrayList<>());
      GraphBuilder builder = new GraphBuilder(null, plot.info, chartArea, new ChartDescriptor(),
                                              model);
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                                   plotArea);
      DefaultArea[] areas = plotArea.getAllAreas();

      assertEquals(areas.length, regions.size(), "premise: a region per area");
      return new Regions(areas, regions, strings);
   }

   private static Date date(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.DECEMBER, day);
      return cal.getTime();
   }

   // the value of the line labeled name, or null if there is none
   private static String value(String tip, String name) {
      for(String line : tip.split("</div>|" + ChartToolTip.ENTER)) {
         line = line.replaceAll("<[^>]*>", "").trim();

         if(line.startsWith(name + ChartToolTip.COLON)) {
            return line.substring(name.length() + ChartToolTip.COLON.length());
         }
      }

      return null;
   }
}
