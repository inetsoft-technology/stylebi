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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.viewsheet.controller.UndoRedoServiceProxy;
import inetsoft.web.viewsheet.service.ExportInProgressException;
import inetsoft.web.wiz.pairing.*;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82612: an edit made while a whole-sheet export holds the runtime would land on the
 * export's working clone and be discarded when the export restores the original, after the tool
 * had reported success. The write is refused with the retryable export-in-progress error instead.
 */
@WizAgentTestSupport
class ViewsheetSessionServiceExportGuardTest {
   private ViewsheetSessionService service(RuntimeViewsheet rvs) throws Exception {
      SheetSessionService sessions = mock(SheetSessionService.class);
      SheetRuntimeAccess runtimeAccess = mock(SheetRuntimeAccess.class);
      Principal agent = TestPrincipals.user("alice", "host-org");
      JoinSession s = new JoinSession("TOK", "Viewsheet/foo-7", "alice~;~host-org",
                                      SheetType.VIEWSHEET, 0L, Long.MAX_VALUE,
                                      JoinSession.ConnectionMode.PAIRED, null, null, null);
      when(sessions.resolve(eq("TOK"), any())).thenReturn(s);
      when(runtimeAccess.getSheetForPairing(eq(SheetType.VIEWSHEET), eq("Viewsheet/foo-7"), eq(agent)))
         .thenReturn(rvs);
      return new ViewsheetSessionService(sessions, runtimeAccess,
                                         mock(SheetAgentBroadcastService.class),
                                         mock(UndoRedoServiceProxy.class));
   }

   @Test
   void writeDuringExportIsRefusedAndTouchesNothing() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet clone = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(clone);
      when(rvs.rejectWriteDuringExport()).thenReturn(true);
      Principal agent = TestPrincipals.user("alice", "host-org");
      AtomicInteger ran = new AtomicInteger();

      assertThrows(ExportInProgressException.class, () ->
         service(rvs).mutate("TOK", agent, (r, runtimeId, dispatcher) -> ran.incrementAndGet()));

      assertEquals(0, ran.get());
      verifyNoInteractions(clone);
      verify(rvs, never()).addCheckpoint(any());
      verify(rvs, never()).bumpWriteRevision();
      verify(rvs, never()).endWrite();
   }

   @Test
   void normalWriteRunsAndReleasesItsRegistration() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(mock(Viewsheet.class));
      Principal agent = TestPrincipals.user("alice", "host-org");
      AtomicInteger ran = new AtomicInteger();

      service(rvs).mutate("TOK", agent, (r, runtimeId, dispatcher) -> ran.incrementAndGet());

      assertEquals(1, ran.get());
      verify(rvs).bumpWriteRevision();
      verify(rvs).endWrite();
   }

   @Test
   void registrationIsReleasedWhenTheMutationThrows() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(mock(Viewsheet.class));
      Principal agent = TestPrincipals.user("alice", "host-org");

      assertThrows(RuntimeException.class, () ->
         service(rvs).mutate("TOK", agent, (r, runtimeId, dispatcher) -> {
            throw new RuntimeException("boom");
         }));

      verify(rvs).endWrite();
   }
}
