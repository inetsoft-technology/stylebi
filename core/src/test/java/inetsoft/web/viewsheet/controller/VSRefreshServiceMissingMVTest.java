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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.CheckMissingMVEvent;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.util.XSessionService;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import inetsoft.report.composition.WorksheetService;
import inetsoft.util.MessageException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83602 -- /vs/refresh runs {@code VSRefreshService.refreshViewsheet} on an async proxy
 * thread whose Future is never awaited. When the MV is expired or missing and is created on
 * demand, {@code MVManager} throws {@code ConfirmException(PROGRESS, CheckMissingMVEvent)}; it was
 * dropped silently, so the client got neither the "Preparing data cache" dialog nor the data.
 * The service must hand that exception to {@code CoreLifecycleService.waitForMV}, and only
 * rethrow when it is not an MV wait.
 */
@Tag("core")
class VSRefreshServiceMissingMVTest {
   private CoreLifecycleService lifecycle;
   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private CommandDispatcher dispatcher;
   private VSRefreshService service;

   @BeforeEach
   void setUp() throws Exception {
      lifecycle = mock(CoreLifecycleService.class);
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      rvs = mock(RuntimeViewsheet.class);
      box = mock(ViewsheetSandbox.class);
      dispatcher = mock(CommandDispatcher.class);
      AssetEntry entry = mock(AssetEntry.class);

      when(viewsheetService.getViewsheet(eq("vs1"), any())).thenReturn(rvs);
      when(rvs.getID()).thenReturn("vs1");
      when(rvs.getEntry()).thenReturn(entry);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(lifecycle.createList(anyBoolean(), any(CommandDispatcher.class), any(), any()))
         .thenReturn(mock(ChangedAssemblyList.class));

      service = new VSRefreshService(lifecycle, viewsheetService,
                                     mock(inetsoft.web.composer.vs.VSObjectTreeService.class),
                                     mock(VSBookmarkService.class), mock(ParameterService.class),
                                     mock(XSessionService.class));
   }

   private ConfirmException missingMv() {
      ConfirmException e = new ConfirmException("Preparing data cache", ConfirmException.PROGRESS);
      e.setEvent(new CheckMissingMVEvent(mock(AssetEntry.class)));
      return e;
   }

   private void failRefreshWith(RuntimeException e) throws Exception {
      doThrow(e).when(lifecycle).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   @Test
   void missingMvIsHandedToWaitForMvAndNotDropped() throws Exception {
      ConfirmException e = missingMv();
      failRefreshWith(e);
      when(lifecycle.waitForMV(any(), any(), any())).thenReturn(true);

      assertDoesNotThrow(() -> service.refreshViewsheet(
         "vs1", mock(VSRefreshEvent.class), null, dispatcher, "link"));

      verify(lifecycle).waitForMV(same(e), isNull(), same(dispatcher));
      // the write lock is released so the client's re-refresh after the wait is not blocked
      verify(box).lockWrite();
      verify(box).unlockWrite();
   }

   /** Simulates ViewsheetSandbox.reset() swallowing the exceptions into the thread-local. */
   private void swallowDuringRefresh(Exception... swallowed) throws Exception {
      doAnswer(inv -> {
         assertNotNull(WorksheetService.ASSET_EXCEPTIONS.get(),
                       "a list must be installed while the sheet is refreshed");
         // reset() may replace the list, as ViewsheetSandbox does for a ConfirmException
         List<Exception> replaced = new ArrayList<>(Arrays.asList(swallowed));
         WorksheetService.ASSET_EXCEPTIONS.set(replaced);
         return null;
      }).when(lifecycle).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   @Test
   void swallowedMissingMvIsHandedToWaitForMvAndThreadLocalRestored() throws Exception {
      List<Exception> previous = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(previous);

      try {
         ConfirmException e = missingMv();
         swallowDuringRefresh(e);
         when(lifecycle.waitForMV(any(), any(), any())).thenReturn(true);

         assertDoesNotThrow(() -> service.refreshViewsheet(
            "vs1", mock(VSRefreshEvent.class), null, dispatcher, "link"));

         verify(lifecycle, times(1)).waitForMV(same(e), isNull(), same(dispatcher));
         assertSame(previous, WorksheetService.ASSET_EXCEPTIONS.get());
         verify(box).unlockWrite();
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }
   }

   @Test
   void threadLocalIsRemovedWhenNoneWasSetBefore() throws Exception {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      swallowDuringRefresh(missingMv());
      when(lifecycle.waitForMV(any(), any(), any())).thenReturn(true);

      service.refreshViewsheet("vs1", mock(VSRefreshEvent.class), null, dispatcher, "link");

      assertNull(WorksheetService.ASSET_EXCEPTIONS.get());
   }

   @Test
   void threadLocalIsRestoredWhenRefreshFails() throws Exception {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      failRefreshWith(new IllegalStateException("boom"));

      assertThrows(IllegalStateException.class, () -> service.refreshViewsheet(
         "vs1", mock(VSRefreshEvent.class), null, dispatcher, "link"));

      assertNull(WorksheetService.ASSET_EXCEPTIONS.get());
   }

   @Test
   void nothingSwallowedChangesNothing() throws Exception {
      swallowDuringRefresh();

      service.refreshViewsheet("vs1", mock(VSRefreshEvent.class), null, dispatcher, "link");

      verify(lifecycle, never()).waitForMV(any(), any(), any());
      verify(dispatcher, never()).sendCommand(any(inetsoft.web.viewsheet.command.MessageCommand.class));
      assertNull(WorksheetService.ASSET_EXCEPTIONS.get());
   }

   @Test
   void swallowedNonMvExceptionsAreNotTurnedIntoPopups() throws Exception {
      ConfirmException confirm = new ConfirmException("confirm me", ConfirmException.CONFIRM);
      swallowDuringRefresh(new MessageException("info"), new RuntimeException("script"), confirm);
      when(lifecycle.waitForMV(any(), any(), any())).thenReturn(false);

      assertDoesNotThrow(() -> service.refreshViewsheet(
         "vs1", mock(VSRefreshEvent.class), null, dispatcher, "link"));

      // no popup is sent: only the MV wait is delivered
      verify(dispatcher, never()).sendCommand(any(inetsoft.web.viewsheet.command.MessageCommand.class));
      verify(lifecycle, never()).waitForMV(
         argThat(e -> e.getLevel() == ConfirmException.PROGRESS), any(), any());
   }

   /**
    * Bug #84671 -- a caller that scoped its own list around the refresh (the wiz refresh, which
    * reports assembly script failures as warnings) must receive what the refresh recorded.
    */
   @Test
   void swallowedScriptFailureReachesTheCallersList() throws Exception {
      List<Exception> callers = new ArrayList<>();
      WorksheetService.ASSET_EXCEPTIONS.set(callers);

      try {
         RuntimeException script = new RuntimeException("ssl022Boom");
         swallowDuringRefresh(script);

         service.refreshViewsheet("vs1", mock(VSRefreshEvent.class), null, dispatcher, "link");

         assertSame(callers, WorksheetService.ASSET_EXCEPTIONS.get());
         assertEquals(List.of(script), callers);
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }
   }

   @Test
   void noCallerListLeavesNoThreadLocalBehind() throws Exception {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      swallowDuringRefresh(new RuntimeException("script"));

      service.refreshViewsheet("vs1", mock(VSRefreshEvent.class), null, dispatcher, "link");

      assertNull(WorksheetService.ASSET_EXCEPTIONS.get());
   }

   @Test
   void otherConfirmExceptionIsStillRethrown()throws Exception {
      ConfirmException e = new ConfirmException("confirm me", ConfirmException.CONFIRM);
      failRefreshWith(e);
      when(lifecycle.waitForMV(any(), any(), any())).thenReturn(false);

      ConfirmException thrown = assertThrows(ConfirmException.class, () ->
         service.refreshViewsheet("vs1", mock(VSRefreshEvent.class), null, dispatcher, "link"));

      assertSame(e, thrown);
      verify(box).unlockWrite();
   }
}
