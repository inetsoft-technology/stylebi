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
package inetsoft.web.viewsheet.controller.chart;

import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCube;
import inetsoft.uql.viewsheet.VSDimension;
import inetsoft.uql.viewsheet.VSDimensionMember;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The drill event on a Gantt's Y axis sets the collapse level instead of drilling. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartDrillServiceGanttTest {
   @Test
   void drillUpOnAreaSetsLevelOne() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));

      int hint = VSChartDrillService.applyGanttCollapse(info, "Area", true);

      assertEquals(VSAssembly.VIEW_CHANGED, hint);
      assertEquals(1, info.getGanttDeepestLevel());
   }

   @Test
   void drillDownOnAreaSetsLevelTwo() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));
      info.setGanttDeepestLevel(1);

      int hint = VSChartDrillService.applyGanttCollapse(info, "Area", false);

      assertEquals(VSAssembly.VIEW_CHANGED, hint);
      assertEquals(2, info.getGanttDeepestLevel());
   }

   @Test
   void aDisabledControlReturnsNoneChanged() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));

      // fully expanded: the deepest field has no drill up, an outer field no drill down
      assertEquals(VSAssembly.NONE_CHANGED,
                   VSChartDrillService.applyGanttCollapse(info, "TC", true));
      assertEquals(VSAssembly.NONE_CHANGED,
                   VSChartDrillService.applyGanttCollapse(info, "Site", false));
      assertEquals(2, info.getGanttDeepestLevel());
   }

   @Test
   void aNonGanttChartReturnsNotHandled() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      VSChartInfo bar = new DefaultVSChartInfo();
      bar.setChartType(GraphTypes.CHART_BAR);
      bar.addYField(plain("Site"));
      bar.addYField(plain("Area"));
      bar.setRTYFields(bar.getYFields());
      info.setVSChartInfo(bar);

      assertEquals(VSChartDrillService.NOT_HANDLED,
                   VSChartDrillService.applyGanttCollapse(info, "Site", true));
   }

   @Test
   void aClassicGanttIsNotHandled() {
      ChartVSAssemblyInfo info = gantt(false, plain("Site"), plain("Area"), plain("TC"));

      assertEquals(VSChartDrillService.NOT_HANDLED,
                   VSChartDrillService.applyGanttCollapse(info, "Area", true));
   }

   @Test
   void aDateDrillGanttIsNotHandled() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), date("Due"));

      assertEquals(VSChartDrillService.NOT_HANDLED,
                   VSChartDrillService.applyGanttCollapse(info, "Due", true));
      assertEquals(2, info.getGanttDeepestLevel());
   }

   @Test
   void aFieldOutsideTheYAxisIsNotHandled() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));

      assertEquals(VSChartDrillService.NOT_HANDLED,
                   VSChartDrillService.applyGanttCollapse(info, "Missing", true));
   }

   @Test
   void aCubeGanttWithACubeDrillIsNotHandled() {
      ChartVSAssemblyInfo info = gantt(true, plain("Org.Site"), plain("Org.Area"),
                                       plain("Org.TC"));
      VSDimension dim = new VSDimension();
      dim.setName("Org");

      for(String level : new String[] { "Site", "Area", "TC" }) {
         VSDimensionMember member = new VSDimensionMember();
         member.setName(level);
         dim.addLevel(member);
      }

      VSCube cube = new VSCube();
      cube.setDimensions(new ArrayList<>(List.of(dim)));

      // without the cube the fields look collapsible, with it they carry the cube's drill
      assertEquals(VSAssembly.VIEW_CHANGED,
                   VSChartDrillService.applyGanttCollapse(info, "Org.Area", true));
      info.setGanttDeepestLevel(2);

      // the cube's own drill is the usual one
      assertEquals(VSChartDrillService.NOT_HANDLED,
                   VSChartDrillService.applyGanttCollapse(info, "Org.Area", true, cube));
      assertEquals(2, info.getGanttDeepestLevel());
   }

   @Test
   void aPlainGanttWithANullCubeIsStillHandled() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));

      assertEquals(VSAssembly.VIEW_CHANGED,
                   VSChartDrillService.applyGanttCollapse(info, "Area", true, null));
      assertEquals(1, info.getGanttDeepestLevel());
   }

   @Test
   void aBindingChangeAfterTheDrillResetsTheLevel() {
      ChartVSAssemblyInfo info = gantt(true, plain("Site"), plain("Area"), plain("TC"));
      VSChartDrillService.applyGanttCollapse(info, "Area", true);
      assertEquals(1, info.getGanttDeepestLevel());

      VSChartInfo cinfo = info.getVSChartInfo();
      cinfo.addYField(plain("Task"));
      cinfo.setRTYFields(cinfo.getYFields());

      // the level set on the earlier binding no longer applies: fully expanded again
      assertEquals(3, info.getGanttDeepestLevel());
   }

   private static ChartVSAssemblyInfo gantt(boolean modern, VSChartDimensionRef... ydims) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);

      for(VSChartDimensionRef y : ydims) {
         gantt.addYField(y);
      }

      gantt.setRTYFields(gantt.getYFields());
      info.setVSChartInfo(gantt);

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      return info;
   }

   private static VSChartDimensionRef plain(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartDimensionRef date(String name) {
      VSChartDimensionRef dim = plain(name);
      dim.setDataType(XSchema.DATE);
      dim.setDateLevelValue(String.valueOf(XConstants.MONTH_DATE_GROUP));
      return dim;
   }
}
