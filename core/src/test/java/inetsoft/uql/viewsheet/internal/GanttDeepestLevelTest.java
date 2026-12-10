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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/** The per-viewer Gantt collapse level on the chart assembly info. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttDeepestLevelTest {
   @Test
   void unsetIsFullyExpanded() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");

      assertEquals(2, info.getGanttDeepestLevel());
      assertFalse(info.isGanttCollapsed());
   }

   @Test
   void setLevelIsReadBack() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");
      info.setGanttDeepestLevel(1);

      assertEquals(1, info.getGanttDeepestLevel());
      assertTrue(info.isGanttCollapsed());
   }

   @Test
   void levelIsClampedToTheYCount() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");

      info.setGanttDeepestLevel(9);
      assertEquals(2, info.getGanttDeepestLevel());
      assertFalse(info.isGanttCollapsed());

      info.setGanttDeepestLevel(-4);
      assertEquals(0, info.getGanttDeepestLevel());
      assertTrue(info.isGanttCollapsed());
   }

   @Test
   void aCloneCarriesTheLevel() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");
      info.setGanttDeepestLevel(0);

      ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) info.clone();

      assertEquals(0, copy.getGanttDeepestLevel());
      assertTrue(copy.isGanttCollapsed());
   }

   @Test
   void copyViewInfoCarriesTheLevel() {
      ChartVSAssemblyInfo target = gantt("a", "b", "c");
      ChartVSAssemblyInfo source = gantt("a", "b", "c");
      source.setGanttDeepestLevel(1);

      target.copyViewInfo(source, true);

      assertEquals(1, target.getGanttDeepestLevel());
      assertTrue(target.isGanttCollapsed());
   }

   @Test
   void aBindingEditAfterSettingTheLevelResetsIt() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");
      info.setGanttDeepestLevel(1);

      info.getVSChartInfo().addYField(dim("d"));

      assertEquals(3, info.getGanttDeepestLevel());
      assertFalse(info.isGanttCollapsed());
   }

   @Test
   void aChangeOutsideTheYFieldsKeepsTheLevel() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");
      info.setGanttDeepestLevel(1);

      // a change to the chart info that the generator or a script could make
      info.getVSChartInfo().addXField(dim("x"));
      info.getVSChartInfo().setWidthResized(true);

      assertEquals(1, info.getGanttDeepestLevel());
      assertTrue(info.isGanttCollapsed());
   }

   @Test
   void reorderingTheYFieldsResetsTheLevel() {
      ChartVSAssemblyInfo info = gantt("a", "b", "c");
      info.setGanttDeepestLevel(1);

      VSChartInfo chart = info.getVSChartInfo();
      ChartRef first = chart.getYField(0);
      chart.removeYField(0);
      chart.addYField(first);

      assertEquals(2, info.getGanttDeepestLevel());
      assertFalse(info.isGanttCollapsed());
   }

   @Test
   void aBindingEditOnACopyResetsIt() {
      ChartVSAssemblyInfo target = gantt("a", "b");
      ChartVSAssemblyInfo source = gantt("a", "b", "c");
      source.setGanttDeepestLevel(0);

      target.copyViewInfo(source, true);

      // the carried snapshot has three Y fields, the target's own chart two
      assertEquals(1, target.getGanttDeepestLevel());
      assertFalse(target.isGanttCollapsed());
   }

   private static ChartVSAssemblyInfo gantt(String... ys) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "gantt");
      assembly.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo chart = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      VSChartInfo info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);

      for(String y : ys) {
         info.addYField(dim(y));
      }

      chart.setVSChartInfo(info);
      return chart;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef ref = new VSChartDimensionRef(new AttributeRef(null, name));
      ref.setDataType(XSchema.STRING);
      ref.setGroupColumnValue(name);
      return ref;
   }
}
