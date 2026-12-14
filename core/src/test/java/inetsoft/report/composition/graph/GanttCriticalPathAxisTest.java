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

import inetsoft.graph.coord.AbstractCoord;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.visual.BarVO;
import inetsoft.report.composition.graph.GanttLinkChartTest.Chart;
import inetsoft.report.composition.graph.GanttLinkChartTest.Plot;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The names of the critical tasks on the Gantt's task axis are red while the critical path is
 * shown; every other name, and the axis of a chart without a critical path, is as it was.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttCriticalPathAxisTest {
   private static final Color RED = new Color(0xE5383B);
   private static final Color DARK_RED = new Color(0xFF5C5F);
   private static final Set<String> CRITICAL = Set.of(
      "Requirements", "Design", "Backend dev", "Integration", "Testing", "Documentation",
      "Release");

   // the batik SVG support is not on the test classpath; seed a stub and restore the cache after
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void theNamesOfTheCriticalTasksAreRed() {
      Map<String, Color> off = nameColors(new Chart().plot());
      Map<String, Color> on = nameColors(new Chart().criticalPath().plot());

      assertEquals(11, on.size(), "premise: a label per task " + on.keySet());

      for(Map.Entry<String, Color> e : on.entrySet()) {
         if(CRITICAL.contains(e.getKey())) {
            assertEquals(RED, e.getValue(), e.getKey());
         }
         else {
            assertEquals(off.get(e.getKey()), e.getValue(), e.getKey() + " is as it was");
         }
      }
   }

   @Test
   void theDarkThemeUsesTheDarkRed() {
      Map<String, Color> off = nameColors(new Chart().dark().plot());
      Map<String, Color> on = nameColors(new Chart().dark().criticalPath().plot());

      assertEquals(DARK_RED, on.get("Backend dev"));
      assertEquals(DARK_RED, on.get("Release"));
      assertEquals(off.get("Frontend dev"), on.get("Frontend dev"));
   }

   @Test
   void theOptionOffLeavesTheAxisAsItIs() {
      Plot plot = new Chart().plot();

      assertFalse(nameColors(plot).containsValue(RED), nameColors(plot).toString());
      assertNull(taskAxisColorFrames(plot).stream().filter(Objects::nonNull).findAny()
                    .orElse(null), "no label colors on the task axis");
   }

   @Test
   void aCycleLeavesTheAxisAsItIs() {
      // T11 -> T01 closes a cycle T01 -> T02 -> T04 -> T06 -> T07 -> T11 -> T01
      Object[] cycle = { "T01", "Requirements", date(2026, 12, 14),
                         date(2026, 12, 16), "T11", "FS", 0 };
      Map<String, Color> off = nameColors(new Chart().extra(cycle).plot());
      Plot on = new Chart().extra(cycle).criticalPath().plot();

      assertEquals(off, nameColors(on));
      assertTrue(taskAxisColorFrames(on).stream().allMatch(Objects::isNull));
   }

   @Test
   void aSummaryLevelLeavesTheAxisAsItIs() {
      Plot off = new Chart().phases().level(0).plot();
      Plot on = new Chart().criticalPath().phases().level(0).plot();

      assertEquals(nameColors(off), nameColors(on));
   }

   @Test
   void aBrushedChartLeavesTheAxisAsItIs() {
      Plot on = new Chart().criticalPath().brushed().plot();
      Map<String, Color> colors = nameColors(on);

      assertEquals(nameColors(new Chart().brushed().plot()), colors);
      assertFalse(colors.containsValue(RED), colors.toString());
      assertTrue(taskAxisColorFrames(on).stream().allMatch(Objects::isNull));
   }

   @Test
   void eachFacetCellColorsTheNamesOfItsOwnCriticalTasks() {
      Plot plot = new Chart().criticalPath().phases().plot();
      Map<String, Color> colors = nameColors(plot);

      assertTrue(colors.size() >= 10, "premise: the names of both cells " + colors.keySet());
      assertNamesFollowTheBars(plot, colors);
      assertTrue(colors.containsValue(RED), colors.toString());
   }

   // a name is red when its bars are critical, and only then
   private static void assertNamesFollowTheBars(Plot plot, Map<String, Color> colors) {
      Map<String, Boolean> critical = new HashMap<>();

      for(BarVO bar : plot.bars) {
         IntervalGeometry gobj = (IntervalGeometry) bar.getGeometry();
         String id = GanttLinkChartTest.taskId(bar);

         if(id != null && gobj.getCriticalState() != IntervalGeometry.NONE) {
            critical.merge(name(id), gobj.getCriticalState() == IntervalGeometry.CRITICAL,
                           Boolean::logicalAnd);
         }
      }

      assertFalse(critical.isEmpty(), "premise: the view is on");

      for(Map.Entry<String, Boolean> e : critical.entrySet()) {
         assertEquals(e.getValue(), RED.equals(colors.get(e.getKey())),
                      e.getKey() + " " + colors.get(e.getKey()));
      }
   }

   private static Date date(int year, int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(year, month - 1, day);
      return cal.getTime();
   }

   private static String name(String id) {
      return switch(id) {
         case "T01" -> "Requirements";
         case "T02" -> "Design";
         case "T03" -> "Database setup";
         case "T04" -> "Backend dev";
         case "T05" -> "Frontend dev";
         case "T06" -> "Integration";
         case "T07" -> "Testing";
         case "T08" -> "Documentation";
         case "T09" -> "Release prep";
         case "T10" -> "Legacy support";
         case "T11" -> "Release";
         default -> id;
      };
   }

   // the drawn color of each task name label (the labels of the "name" axes)
   private static Map<String, Color> nameColors(Plot plot) {
      Map<String, Color> colors = new TreeMap<>();

      for(DefaultAxis axis : taskAxes(plot)) {
         for(VLabel label : axis.getLabels()) {
            if(label != null && label.getValue() != null) {
               colors.put(String.valueOf(label.getValue()), label.getTextSpec().getColor());
            }
         }
      }

      return colors;
   }

   private static List<Object> taskAxisColorFrames(Plot plot) {
      List<Object> frames = new ArrayList<>();

      for(DefaultAxis axis : taskAxes(plot)) {
         frames.add(axis.getScale().getAxisSpec().getColorFrame());
      }

      assertFalse(frames.isEmpty(), "premise: a task axis");
      return frames;
   }

   private static List<DefaultAxis> taskAxes(Plot plot) {
      List<DefaultAxis> axes = new ArrayList<>();

      for(Axis axis : ((AbstractCoord) plot.vgraph.getCoordinate()).getAxes(true)) {
         if(axis instanceof DefaultAxis daxis &&
            Arrays.asList(daxis.getScale().getFields()).contains("name"))
         {
            axes.add(daxis);
         }
      }

      return axes;
   }
}
