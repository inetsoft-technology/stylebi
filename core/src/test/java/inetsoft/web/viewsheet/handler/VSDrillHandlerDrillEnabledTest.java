/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
package inetsoft.web.viewsheet.handler;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A peer whose Enable Drilling is off must be left out of a Drill Down Filter's drill pass, so it
 * keeps its level (Bug #81237).
 */
@Tag("core")
class VSDrillHandlerDrillEnabledTest {
   @Test
   void drillDisabledPeerIsNotDrilled() {
      assertFalse(VSDrillHandler.isDrillEnabled(crosstab(false)));
   }

   @Test
   void drillEnabledPeerIsDrilled() {
      assertTrue(VSDrillHandler.isDrillEnabled(crosstab(true)));
   }

   @Test
   void crosstabDrillFilterProcessesOnlyTheNamedAssemblies() throws Exception {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      VSDrillHandler handler = handler(lifecycle);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      handler.refreshViewsheet(rvs, "Crosstab1", Set.of("Chart1", "Crosstab1"), dispatcher, "uri");

      verify(lifecycle).execute(eq(rvs), eq("Crosstab1"), eq("uri"),
                                eq(Set.of("Crosstab1", "Chart1")),
                                eq(VSAssembly.INPUT_DATA_CHANGED), eq(dispatcher));
      verify(box).lockRead();
      verify(box).unlockRead();
      verify(lifecycle, never()).refreshViewsheet(any(), any(), any(), any(), anyBoolean(),
                                                  anyBoolean(), anyBoolean(), any());
   }

   @Test
   void crosstabDrillFilterWithUnknownChangesKeepsTheFullRefresh() throws Exception {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      VSDrillHandler handler = handler(lifecycle);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn("id");
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      ChangedAssemblyList clist = mock(ChangedAssemblyList.class);
      when(lifecycle.createList(true, dispatcher, rvs, "uri")).thenReturn(clist);

      handler.refreshViewsheet(rvs, "Crosstab1", Set.of(), dispatcher, "uri");

      verify(lifecycle).refreshViewsheet(rvs, "id", "uri", dispatcher, false, false, true, clist);
      verify(lifecycle, never()).execute(any(), any(), any(), anyCollection(), anyInt(), any());
   }

   private VSDrillHandler handler(CoreLifecycleService lifecycle) {
      return new VSDrillHandler(List.of(), mock(ViewsheetService.class), lifecycle,
                                mock(VSBindingService.class));
   }

   private CrosstabVSAssembly crosstab(boolean drill) {
      CrosstabVSAssemblyInfo info = mock(CrosstabVSAssemblyInfo.class);
      when(info.isDrillEnabled()).thenReturn(drill);
      CrosstabVSAssembly assembly = mock(CrosstabVSAssembly.class);
      when(assembly.getVSAssemblyInfo()).thenReturn(info);
      return assembly;
   }
}
