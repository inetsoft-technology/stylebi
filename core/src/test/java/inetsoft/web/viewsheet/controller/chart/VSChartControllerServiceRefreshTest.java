/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.web.viewsheet.handler.VSDrillHandler;
import inetsoft.web.viewsheet.controller.chart.VSChartControllerService.VSChartStateInfo;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.event.chart.VSChartDrillActionEvent;
import inetsoft.web.viewsheet.event.chart.VSChartDrillEvent;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #83952, whether a chart event that changed the input data of the chart resets and sends
 * the whole viewsheet again. An axis drill only rebinds the drilled chart, so it must not.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSChartControllerServiceRefreshTest {
   @BeforeEach
   void setUp() {
      lifecycle = mock(CoreLifecycleService.class);
      dispatcher = mock(CommandDispatcher.class);
      event = mock(VSChartDrillEvent.class);
      when(event.getChartName()).thenReturn("Chart2");
      actionEvent = mock(VSChartDrillActionEvent.class);
      when(actionEvent.getChartName()).thenReturn("Chart2");

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getID()).thenReturn("rvs-1");

      state = mock(VSChartStateInfo.class);
      when(state.getAssembly()).thenReturn(mock(ChartVSAssembly.class));
      when(state.getRuntimeViewsheet()).thenReturn(rvs);
   }

   @Test
   void axisDrillProcessesOnlyTheChangedAssemblies() throws Exception {
      VSChartDrillService service = new VSChartDrillService(lifecycle, null, null, null, null);

      service.complete(state, VSAssembly.INPUT_DATA_CHANGED, "uri", dispatcher, event, null);

      verify(lifecycle).execute(eq(rvs), eq("Chart2"), eq("uri"),
                                eq(VSAssembly.INPUT_DATA_CHANGED), eq(dispatcher));
      verify(lifecycle, never()).sendChartReloading(any(), any());
      verify(lifecycle, never()).refreshViewsheet(any(), anyString(), any(), anyInt(), anyInt(),
                                                  anyBoolean(), any(), any(), anyBoolean(),
                                                  anyBoolean(), anyBoolean(), any());
   }

   @Test
   void otherChartEventsKeepTheFullRefresh() throws Exception {
      // the default of the base class, used by brush, drill filter and the other chart events
      VSChartControllerService<VSChartDrillEvent> service =
         new VSChartControllerService<>(lifecycle, null, null) {
            @Override
            public Void eventHandler(String runtimeId, VSChartDrillEvent event, String linkUri,
                                     java.security.Principal principal,
                                     CommandDispatcher dispatcher)
            {
               return null;
            }
         };

      service.complete(state, VSAssembly.INPUT_DATA_CHANGED, "uri", dispatcher, event, null);

      verify(lifecycle).sendChartReloading(rvs, dispatcher);
      verify(lifecycle).execute(eq(rvs), eq("Chart2"), eq("uri"),
                                eq(VSAssembly.INPUT_DATA_CHANGED), eq(dispatcher));
      verify(lifecycle).refreshViewsheet(eq(rvs), eq("rvs-1"), eq("uri"), anyInt(), anyInt(),
                                         eq(false), any(), eq(dispatcher), eq(false), eq(false),
                                         eq(true), any());
   }

   @Test
   void drillFilterProcessesOnlyTheAssembliesItNamed() throws Exception {
      VSChartDrillActionService service =
         new VSChartDrillActionService(lifecycle, null, null, null, null, null);
      Set<String> names = Set.of("Chart2", "Chart3", "Table1");
      when(state.getChangedAssemblies()).thenReturn(names);

      service.complete(state, VSAssembly.INPUT_DATA_CHANGED, "uri", dispatcher, actionEvent, null);

      verify(lifecycle).execute(eq(rvs), eq("Chart2"), eq("uri"), eq(names),
                                eq(VSAssembly.INPUT_DATA_CHANGED), eq(dispatcher));
      verify(lifecycle, never()).sendChartReloading(any(), any());
      verify(lifecycle, never()).refreshViewsheet(any(), anyString(), any(), anyInt(), anyInt(),
                                                  anyBoolean(), any(), any(), anyBoolean(),
                                                  anyBoolean(), anyBoolean(), any());
   }

   @Test
   void drillFilterThatCannotNameItsChangesKeepsTheFullRefresh() throws Exception {
      VSChartDrillActionService service =
         new VSChartDrillActionService(lifecycle, null, null, null, null, null);
      when(state.getChangedAssemblies()).thenReturn(Set.of());

      service.complete(state, VSAssembly.INPUT_DATA_CHANGED, "uri", dispatcher, actionEvent, null);

      verify(lifecycle).sendChartReloading(rvs, dispatcher);
      verify(lifecycle).refreshViewsheet(eq(rvs), eq("rvs-1"), eq("uri"), anyInt(), anyInt(),
                                         eq(false), any(), eq(dispatcher), eq(false), eq(false),
                                         eq(true), any());
   }

   @Test
   void aDrillFilterReachesTheAssembliesOnItsSource() {
      Assembly sales1 = chart("Chart1", "Sales", true);
      Assembly sales2 = crosstab("Crosstab1", "Sales", false);
      Assembly other = chart("Chart2", "Orders", false);
      Assembly selection = mock(Assembly.class);
      when(selection.getAbsoluteName()).thenReturn("SelectionList1");
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies()).thenReturn(new Assembly[] { sales1, sales2, other, selection });

      assertEquals(Set.of("Sales"), VSDrillHandler.getDrillFilterSources(vs));
      assertEquals(Set.of("Chart1", "Crosstab1"),
                   VSDrillHandler.getAssembliesOnSources(vs, Set.of("Sales")));
      assertEquals(Set.of("Chart1", "Crosstab1", "Chart2"),
                   VSDrillHandler.getAssembliesOnSources(vs, List.of("Sales", "Orders")));
   }

   private static Assembly chart(String name, String source, boolean filtered) {
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      ChartVSAssemblyInfo info = mock(ChartVSAssemblyInfo.class);
      SourceInfo sinfo = mock(SourceInfo.class);
      when(sinfo.getSource()).thenReturn(source);
      when(info.getSourceInfo()).thenReturn(sinfo);
      when(chart.getVSAssemblyInfo()).thenReturn(info);
      when(chart.getAbsoluteName()).thenReturn(name);
      when(chart.hasDrillFilter()).thenReturn(filtered);
      return chart;
   }

   private static Assembly crosstab(String name, String source, boolean filtered) {
      CrosstabVSAssembly crosstab = mock(CrosstabVSAssembly.class);
      CrosstabVSAssemblyInfo info = mock(CrosstabVSAssemblyInfo.class);
      SourceInfo sinfo = mock(SourceInfo.class);
      when(sinfo.getSource()).thenReturn(source);
      when(info.getSourceInfo()).thenReturn(sinfo);
      when(crosstab.getVSAssemblyInfo()).thenReturn(info);
      when(crosstab.getAbsoluteName()).thenReturn(name);
      when(crosstab.hasDrillFilter()).thenReturn(filtered);
      return crosstab;
   }

   private CoreLifecycleService lifecycle;
   private CommandDispatcher dispatcher;
   private VSChartDrillEvent event;
   private VSChartDrillActionEvent actionEvent;
   private RuntimeViewsheet rvs;
   private VSChartStateInfo state;
}
