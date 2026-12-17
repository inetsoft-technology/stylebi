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
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.web.viewsheet.controller.chart.VSChartControllerService.VSChartStateInfo;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.event.chart.VSChartDrillEvent;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Optional;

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

   private CoreLifecycleService lifecycle;
   private CommandDispatcher dispatcher;
   private VSChartDrillEvent event;
   private RuntimeViewsheet rvs;
   private VSChartStateInfo state;
}
