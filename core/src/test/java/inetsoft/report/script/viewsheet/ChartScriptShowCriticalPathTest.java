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

package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The Gantt "Show Critical Path" option is a chart script property, {@code showCriticalPath},
 * so a dashboard control (e.g. a check box) can switch the critical path view on and off. It
 * exists only on a Gantt chart.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartScriptShowCriticalPathTest {
   @Test
   void ganttChartScriptReadsAndWritesShowCriticalPath() {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      ChartVSAScriptable scriptable = createScriptable(gantt);

      assertTrue(scriptable.hasMember("showCriticalPath"));
      // the script editor's auto-complete lists the members of the script object
      assertTrue(Arrays.asList(scriptable.getMemberKeys()).contains("showCriticalPath"));
      assertEquals(Boolean.FALSE, scriptable.getMember("showCriticalPath"));

      scriptable.putMember("showCriticalPath", true);
      assertTrue(gantt.isShowCriticalPath());
      assertEquals(Boolean.TRUE, scriptable.getMember("showCriticalPath"));

      scriptable.putMember("showCriticalPath", false);
      assertFalse(gantt.isShowCriticalPath());
      assertEquals(Boolean.FALSE, scriptable.getMember("showCriticalPath"));
   }

   @Test
   void nonGanttChartHasNoShowCriticalPath() {
      ChartVSAScriptable scriptable = createScriptable(new DefaultVSChartInfo());

      assertFalse(scriptable.hasMember("showCriticalPath"));
      assertFalse(Arrays.asList(scriptable.getMemberKeys()).contains("showCriticalPath"));
   }

   private static ChartVSAScriptable createScriptable(VSChartInfo cinfo) {
      Viewsheet viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vsCriticalPath");

      ChartVSAssembly chart = new ChartVSAssembly();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setName("Chart1");
      info.setVSChartInfo(cinfo);
      viewsheet.addAssembly(chart);

      ViewsheetSandbox sandbox = mock(ViewsheetSandbox.class);
      when(sandbox.getID()).thenReturn("vsCriticalPath");
      when(sandbox.getViewsheet()).thenReturn(viewsheet);

      ChartVSAScriptable scriptable = new ChartVSAScriptable(sandbox);
      scriptable.setAssembly("Chart1");
      scriptable.addProperties();
      return scriptable;
   }
}
