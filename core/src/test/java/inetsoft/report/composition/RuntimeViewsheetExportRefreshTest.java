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
package inetsoft.report.composition;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.*;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.viewsheet.controller.VSRefreshService;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.stubbing.Answer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;
import java.lang.management.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85228: an export of the current view holds the monitor of the runtime viewsheet and waits
 * for the sandbox lock, while a refresh that goes to the open bookmark held the sandbox lock and
 * waited for the monitor, to add the bookmark's undo checkpoint. The two waited for each other
 * forever.
 *
 * <p>The runtime viewsheet, its sandbox, the bookmark code, both export services, the export
 * pipeline and the refresh service are real. The repository, the file writing of the exporter and
 * the services around the refresh are mocks. Every wait is bounded and every thread is a daemon.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class,
                                  RuntimeViewsheetExportRefreshTest.LockConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RuntimeViewsheetExportRefreshTest {
   @Configuration
   static class LockConfig {
      @Bean
      BookmarkLockManager bookmarkLockManager() {
         return mock(BookmarkLockManager.class);
      }
   }

   /** The two copies of the export code, the viewer's and the export dialog's. */
   enum Exporter {
      VIEWER(new VSExportService(null, null, null, null, null, null)),
      DIALOG(new ExportControllerService(null, null, null));

      Exporter(Object service) {
         this.service = service;
      }

      private final Object service;
   }

   @BeforeEach
   void setUp() throws Exception {
      oldPrincipal = ThreadContext.getPrincipal();
      fixture.setUp();
      principal = ThreadContext.getPrincipal();
      // the last accessed time of a bookmark is stored 2 seconds later, which outlives the test
      ConfigurationContext.getContext().put(DEBOUNCER, mock(Debouncer.class));

      var sheet = fixture.openRuntime(new String[] { "Qty" }, new String[] { XSchema.INTEGER },
                                      List.<Object[]>of(new Object[] { 1 }));
      rvs = sheet.rvs();
      box = sheet.box();
      rep = rvs.getAssetRepository();
      rvs.getViewsheet().addAssembly(new SliderVSAssembly(rvs.getViewsheet(), "Slider1"));
      setValue(rvs.getViewsheet(), LIVE);
      // the opened state is a snapshot (Bug #84063), taken before the slider was added; a saved
      // slider would be in it
      ReflectionTestUtils.setField(rvs, "originalVs", rvs.getViewsheet().clone());

      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      lifecycle = mock(CoreLifecycleService.class);
      when(lifecycle.createList(anyBoolean(), any(CommandDispatcher.class), any(), any()))
         .thenAnswer(inv -> new ChangedAssemblyList());
      refresh = new VSRefreshService(lifecycle, engine, mock(VSObjectTreeService.class),
                                     mock(VSBookmarkService.class), mock(ParameterService.class),
                                     mock(XSessionService.class));
   }

   @AfterEach
   void tearDown() {
      // disposing the sandbox of a deadlocked sheet blocks as well, so don't do it on this thread
      Worker dispose = start("test-dispose", fixture::tearDown);
      await(dispose.done, 5);
      ConfigurationContext.getContext().remove(DEBOUNCER);
      ThreadContext.setPrincipal(oldPrincipal);
   }

   // ---- deadlocks

   @ParameterizedTest
   @EnumSource(Exporter.class)
   void refreshDuringExport_embeddedViewsheet(Exporter exporter) throws Exception {
      embed();
      openBookmark(false);
      refreshDuringExport(exporter, this::userRefresh);
      assertOnlyBookmarkCheckpoint();
   }

   /** Nothing is embedded, but another session saved the open bookmark again. */
   @ParameterizedTest
   @EnumSource(Exporter.class)
   void refreshDuringExport_bookmarkSavedElsewhere(Exporter exporter) throws Exception {
      openBookmark(true);
      refreshDuringExport(exporter, this::userRefresh);
      assertOnlyBookmarkCheckpoint();
   }

   /** Returning to an open sheet, the property dialog and the binding tree call it directly. */
   @Test
   void resetRuntimeDuringExport() throws Exception {
      embed();
      openBookmark(false);
      refreshDuringExport(Exporter.VIEWER, () -> rvs.resetRuntime());
      assertCurrentInsideList();
   }

   @Test
   void lifecycleRefreshThatResetsTheRuntimeDuringExport() throws Exception {
      embed();
      openBookmark(false);
      var ctor = CoreLifecycleService.class.getConstructors()[0];
      CoreLifecycleService service = (CoreLifecycleService) ctor.newInstance(
         Arrays.stream(ctor.getParameterTypes()).map(t -> mock(t)).toArray());
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.iterator()).thenAnswer(inv -> Collections.emptyIterator());

      refreshDuringExport(Exporter.VIEWER, () -> service.refreshViewsheet(
         rvs, rvs.getID(), null, 0, 0, false, null, dispatcher, false, false, false,
         new ChangedAssemblyList(), false, true));
      assertCurrentInsideList();
   }

   @Test
   void undoDuringRefresh() throws Exception {
      addCheckpoints();
      embed();
      openBookmark(false);
      moveDuringRefresh(() -> rvs.undo(null));
   }

   @Test
   void redoDuringRefresh() throws Exception {
      addCheckpoints();
      assertTrue(rvs.undo(null));
      assertEquals(1, rvs.getCurrent());
      embed();
      openBookmark(false);
      moveDuringRefresh(() -> rvs.redo(null));
   }

   /** The undo has read the history when the refresh starts, and nothing is embedded. */
   @Test
   void refreshDuringUndo_bookmarkSavedElsewhere() throws Exception {
      openBookmark(true);
      AtomicReference<Worker> refreshing = new AtomicReference<>();
      AtomicReference<Runnable> onRestore = new AtomicReference<>();
      Viewsheet previous = new Viewsheet() {
         @Override
         public boolean update(AssetRepository rep, AssetEntry entry, Principal user) {
            Runnable run = onRestore.getAndSet(null);

            if(run != null) {
               run.run();
            }

            return super.update(rep, entry, user);
         }
      };
      previous.addAssembly(new SliderVSAssembly(previous, "Slider1"));
      setValue(previous, LIVE);
      rvs.addCheckpoint(previous);
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      onRestore.set(() -> {
         refreshing.set(start("test-refresh", () -> refresh(event())));
         awaitSandboxLock(refreshing.get());
      });

      assertFinished(start("test-undo", () -> assertTrue(rvs.undo(null))));
      assertFinished(refreshing.get());
      assertOnlyBookmarkCheckpoint();
      assertEquals(BOOKMARK, value(rvs.getViewsheet()), "the sheet is the state in the history");
   }

   // ---- the export gate

   /** The later refreshes don't take a thread each, and the one that waits does their work. */
   @ParameterizedTest
   @EnumSource(Exporter.class)
   void userRefreshesWaitForTheExportOnOneThread(Exporter exporter) throws Exception {
      openBookmark(false);
      AtomicReference<Worker> first = new AtomicReference<>();
      List<String> problems = Collections.synchronizedList(new ArrayList<>());
      onExport.set(() -> {
         Viewsheet exported = box.getViewsheet();
         // a resize does less than the refresh button
         first.set(start("test-resize", () -> refresh(
            event().resizing(true).width(800).height(600).putParameters("p", new String[] { "1" }))));
         awaitParked(first.get().thread);

         for(int i = 0; i < 3; i++) {
            Worker next = start("test-refresh" + i, () -> refresh(
               event().userRefresh(true).putParameters("p", new String[] { "2" })));

            if(!await(next.done, LIMIT) || next.error.get() != null) {
               problems.add("refresh " + i + " waits or fails: " + next.error.get());
            }
         }

         if(first.get().done.getCount() == 0) {
            problems.add("the first refresh did not wait");
         }

         if(box.getViewsheet() != exported) {
            problems.add("the sheet was replaced during the export");
         }
      });

      Worker export = start("test-export", () -> export(exporter));
      assertFinished(export);
      assertFinished(first.get());
      assertEquals(List.of(), problems);
      // a single, full refresh in the size of the resize
      verify(lifecycle, times(1)).refreshViewsheet(
         any(), any(), any(), eq(800), eq(600), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
      assertEquals(LIVE, value(checkpoint(rvs.getCurrent())),
                   "the undo checkpoint is not made from the export's copy");

      // nothing is left behind that would drop or change the next refresh
      userRefresh();
      verify(lifecycle, times(1)).refreshViewsheet(
         any(), any(), any(), eq(0), eq(0), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   @Test
   void automaticRefreshIsSkippedDuringAnExport() throws Exception {
      embed();
      openBookmark(false);
      long touched = rvs.getTouchTimestamp();
      AtomicReference<Boolean> returned = new AtomicReference<>();
      onExport.set(() -> {
         Worker auto = start("test-auto", this::autoRefresh);
         returned.set(await(auto.done, LIMIT) && auto.error.get() == null);
      });

      assertFinished(start("test-export", () -> export(Exporter.VIEWER)));
      assertEquals(true, returned.get(), "an automatic refresh must not wait");
      verifyNoRefresh();
      assertEquals(touched, rvs.getTouchTimestamp(), "the next tick must refresh");

      autoRefresh();
      assertNotEquals(touched, rvs.getTouchTimestamp());
      assertOnlyBookmarkCheckpoint();
   }

   @Test
   void homeRefreshDoesNotWaitForTheExport() throws Exception {
      embed();
      AtomicReference<Boolean> finished = new AtomicReference<>();
      onExport.set(() -> {
         Worker home = start("test-home", () -> refresh(event()));
         finished.set(await(home.done, LIMIT) && home.error.get() == null);
      });

      assertFinished(start("test-export", () -> export(Exporter.VIEWER)));
      assertEquals(true, finished.get());
      verify(lifecycle, times(1)).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   /** The user saves, is told that another session changed (Home), and chooses Refresh. */
   @ParameterizedTest
   @EnumSource(Exporter.class)
   void confirmedHomeRefreshWaitsForTheExport(Exporter exporter) throws Exception {
      openHome();
      AtomicReference<Worker> confirmed = new AtomicReference<>();
      onExport.set(() -> {
         confirmed.set(start("test-confirmed", () -> refresh(event().confirmed(true))));
         awaitParked(confirmed.get().thread);
      });

      assertFinished(start("test-export", () -> export(exporter)));
      assertFinished(confirmed.get());
      assertAll(
         () -> assertEquals(List.of(LIVE), exportedValues,
                            "the file has the state the export started with"),
         () -> assertEquals(BOOKMARK, value(rvs.getViewsheet()), "the refreshed (Home) is kept"));
      assertSame(rvs.getViewsheet(), box.getViewsheet());
      assertOnlyBookmarkCheckpoint();
   }

   /** An automatic refresh of (Home) runs when the export ends. */
   @Test
   void confirmedHomeRefreshIsNotDroppedAfterItWaited() throws Exception {
      openHome();
      AtomicReference<Worker> confirmed = new AtomicReference<>();
      AtomicReference<Worker> auto = new AtomicReference<>();
      CountDownLatch autoInLock = new CountDownLatch(1);
      doAnswer(inv -> {
         if(Thread.currentThread() == auto.get().thread) {
            autoInLock.countDown();
            awaitSandboxLock(confirmed.get());
         }

         return null;
      }).when(lifecycle).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
      onExport.set(() -> {
         confirmed.set(start("test-confirmed", () -> refresh(event().confirmed(true))));
         awaitParked(confirmed.get().thread);
      });
      onWrite.set(() -> {
         CountDownLatch started = new CountDownLatch(1);
         auto.set(start("test-auto", () -> {
            await(started, LIMIT);
            autoRefresh();
         }));
         started.countDown();
         await(autoInLock, LIMIT);
      });

      assertFinished(start("test-export", () -> export(Exporter.VIEWER)));
      assertFinished(auto.get());
      assertFinished(confirmed.get());
      assertEquals(BOOKMARK, value(rvs.getViewsheet()));
   }

   /** Each refresh is answered in its own window, so they are not combined. */
   @Test
   void refreshesOfTwoClientsBothRunAfterTheExport() throws Exception {
      openBookmark(false);
      List<Worker> workers = new ArrayList<>();
      onExport.set(() -> {
         for(String session : new String[] { "session1", "session2" }) {
            Worker worker = start("test-" + session, () -> refresh(event(), session));
            awaitParked(worker.thread);
            workers.add(worker);
         }
      });

      assertFinished(start("test-export", () -> export(Exporter.VIEWER)));

      for(Worker worker : workers) {
         assertFinished(worker);
      }

      for(String session : new String[] { "session1", "session2" }) {
         verify(lifecycle, times(1)).refreshViewsheet(
            any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(),
            argThat(dispatcher -> session.equals(dispatcher.getSessionId())), anyBoolean(),
            anyBoolean(), anyBoolean(), any());
      }
   }

   @Test
   void overlappingExportsRunOneAfterTheOther() throws Exception {
      openBookmark(false);
      Viewsheet live = rvs.getViewsheet();
      AtomicReference<Worker> second = new AtomicReference<>();
      AtomicReference<Boolean> waited = new AtomicReference<>();
      onExport.set(() -> {
         onExport.set(() -> {});
         second.set(start("test-export2", () -> export(Exporter.DIALOG)));
         awaitParked(second.get().thread);
         waited.set(second.get().done.getCount() > 0);
      });

      Worker first = start("test-export1", () -> export(Exporter.VIEWER));
      assertFinished(first);
      assertFinished(second.get());
      assertEquals(true, waited.get());
      assertSame(live, rvs.getViewsheet());
   }

   @ParameterizedTest
   @EnumSource(Exporter.class)
   void refreshAfterAFailedExport(Exporter exporter) throws Exception {
      openBookmark(false);
      onExport.set(() -> {
         throw new IllegalStateException("export failed");
      });
      Worker export = start("test-export", () -> export(exporter));
      assertTrue(await(export.done, LIMIT));
      assertEquals("export failed", export.error.get().getMessage());

      assertFinished(start("test-refresh", this::userRefresh));
      verify(lifecycle, times(1)).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   @Test
   void exportAfterAFailedRefresh() throws Exception {
      openBookmark(false);
      doThrow(new IllegalStateException("refresh failed")).when(lifecycle).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
      Worker failed = start("test-refresh", this::userRefresh);
      assertTrue(await(failed.done, LIMIT));
      assertEquals("refresh failed", failed.error.get().getMessage());

      onExport.set(() -> {});
      assertFinished(start("test-export", () -> export(Exporter.VIEWER)));
   }

   // ---- the undo history

   /** Undo goes back to the open bookmark itself, which restarts the history. */
   @Test
   void undoThatGoesToTheBookmarkKeepsCurrentInsideTheList() throws Exception {
      embed();
      openBookmark(false);
      addCheckpoints();
      assertTrue(rvs.undo(null));
      assertOnlyBookmarkCheckpoint();
   }

   /** The base worksheet is not loaded, so applying the bookmark resets, which applies it again. */
   @Test
   void bookmarkAppliedTwiceLeavesOneCheckpoint() throws Exception {
      embed();
      openBookmark(false);
      Viewsheet vs = rvs.getViewsheet();
      vs.setBaseEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                     "test/ws85228", null));
      var ws = Viewsheet.class.getDeclaredField("ws");
      ws.setAccessible(true);
      ws.set(vs, null);
      BookmarkLockManager locks = BookmarkLockManager.getManager();
      clearInvocations(locks);

      assertTrue(rvs.gotoBookmark("bm1", OWNER, null));

      verify(locks, times(2)).lock(any(), any(), any());
      assertOnlyBookmarkCheckpoint();
      assertEquals(BOOKMARK, value(rvs.getViewsheet()));
   }

   @Test
   void failedBookmarkKeepsTheHistory() throws Exception {
      openBookmark(false);
      addCheckpoints();
      RuntimeViewsheet failing = spy(rvs);
      doThrow(new IllegalStateException("not applied")).when(failing).setViewsheet(any());

      assertThrows(IllegalStateException.class, () -> failing.gotoBookmark("bm1", OWNER, null));
      assertEquals(3, failing.size());
      assertEquals(2, failing.getCurrent());
   }

   /** A bookmark is opened while the state is saved: list and current point belong together. */
   @Test
   void savedStateIsOneHistory() throws Exception {
      openBookmark(false);
      AtomicReference<Runnable> onWrite = new AtomicReference<>();
      rvs.points.clear();

      for(int i = 0; i < 3; i++) {
         rvs.points.add(new Viewsheet() {
            @Override
            public void writeXML(PrintWriter writer) {
               Runnable run = onWrite.getAndSet(null);

               if(run != null) {
                  run.run();
               }

               super.writeXML(writer);
            }
         });
      }

      rvs.point = 2;
      onWrite.set(() -> {
         try {
            rvs.gotoBookmark("bm1", OWNER, null);
         }
         catch(Exception ex) {
            throw new IllegalStateException(ex);
         }
      });

      RuntimeSheetState state = new RuntimeViewsheetState();
      rvs.saveState(state, new ObjectMapper());
      assertEquals(2, state.getPoint());
      assertEquals(6, state.getPoints().size(), "class and XML of 3 checkpoints");
      assertOnlyBookmarkCheckpoint();
   }

   // ---- scenario

   /**
    * Start the refresh while the export runs, and let the export go on when the refresh is inside
    * the sandbox lock (or waits for the export).
    */
   private void refreshDuringExport(Exporter exporter, Body refresher) {
      AtomicReference<Worker> refreshing = new AtomicReference<>();
      CountDownLatch inLock = new CountDownLatch(1);
      onExport.set(() -> {
         refreshing.set(start("test-refresh", () -> {
            onBookmarkRead.set(inLock::countDown);
            refresher.run();
         }));
         awaitParked(refreshing.get().thread, inLock);
      });
      Worker export = start("test-export", () -> export(exporter));
      assertTrue(await(export.done, LIMIT) || refreshing.get() == null ||
                 deadlock(export, refreshing.get()) == null,
                 () -> deadlock(export, refreshing.get()));
      assertFinished(export);
      assertFinished(refreshing.get());
   }

   /** Undo or redo holds the monitor and wants the sandbox lock that the refresh holds. */
   private void moveDuringRefresh(Body move) {
      AtomicReference<Worker> moving = new AtomicReference<>();
      onBookmarkRead.set(() -> {
         onBookmarkRead.set(null);
         moving.set(start("test-move", move));
         awaitParked(moving.get().thread);
      });
      Worker refreshing = start("test-refresh", this::userRefresh);
      assertTrue(await(refreshing.done, LIMIT) || moving.get() == null ||
                 deadlock(refreshing, moving.get()) == null,
                 () -> deadlock(refreshing, moving.get()));
      assertFinished(refreshing);
      assertFinished(moving.get());
      assertOnlyBookmarkCheckpoint();
   }

   private void embed() throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "test/child85228", null, "host-org");
      Viewsheet stored = new Viewsheet();
      stored.addAssembly(new TextVSAssembly(stored, "ChildText"));
      when(rep.getSheet(any(), any(), anyBoolean(), any())).thenAnswer(
         inv -> inv.getArgument(0, AssetEntry.class).isWorksheet() ?
            new Worksheet() : stored.clone());
      Viewsheet child = stored.createVSAssembly("Viewsheet1");
      child.setEntry(entry);
      rvs.getViewsheet().addAssembly(child);
   }

   /** @param storedNewer another session has saved the bookmark since it was opened here. */
   private void openBookmark(boolean storedNewer) throws Exception {
      openBookmark("bm1", OWNER, storedNewer);
   }

   /** (Home) of the user of the sheet, saved by another session since it was opened here. */
   private void openHome() throws Exception {
      openBookmark(VSBookmark.HOME_BOOKMARK,
                   IdentityID.getIdentityIDFromKey(rvs.getUser().getName()), true);
   }

   private void openBookmark(String name, IdentityID owner, boolean storedNewer) throws Exception {
      Viewsheet state = rvs.getViewsheet().clone();
      setValue(state, BOOKMARK);
      VSBookmark mine = new VSBookmark(rvs.getEntry().toIdentifier(), owner);
      mine.addBookmark(name, state, VSBookmarkInfo.ALLSHARE, false, true);
      VSBookmarkInfo info = new VSBookmarkInfo(name, VSBookmarkInfo.ALLSHARE, owner, false, 100L);
      mine.setBookmarkInfo(name, info);
      VSBookmark stored = new VSBookmark(rvs.getEntry().toIdentifier(), owner);
      stored.setBookmarkData(name, mine.getBookmarkData(name));
      stored.setBookmarkInfo(name, new VSBookmarkInfo(
         name, VSBookmarkInfo.ALLSHARE, owner, false, storedNewer ? 200L : 100L));
      rvs.getVSBookmark().put(owner.convertToKey(), mine);
      Answer<VSBookmark> read = inv -> {
         Runnable run = onBookmarkRead.get();

         if(run != null) {
            run.run();
         }

         return stored;
      };
      when(rep.getVSBookmark(any(AssetEntry.class), any(Principal.class))).thenAnswer(read);
      when(rep.getVSBookmark(any(AssetEntry.class), any(Principal.class), anyBoolean()))
         .thenAnswer(read);
      rvs.setOpenedBookmark(info);
   }

   /** Two more than the one of the opened sheet. */
   private void addCheckpoints() {
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      assertEquals(3, rvs.size());
      assertEquals(2, rvs.getCurrent());
   }

   /** The real export pipeline; only the file writing is left out. */
   private void export(Exporter exporter) throws Exception {
      AbstractVSExporter writer = mock(AbstractVSExporter.class, withSettings().useConstructor()
         .defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(inv -> {
         onWrite.get().run();
         return null;
      }).when(writer).write();
      doAnswer(inv -> {
         onExport.get().run();
         return inv.callRealMethod();
      }).when(writer).export(any(), any(), any());
      Method method = exporter.service.getClass().getDeclaredMethod(
         "writeViewsheetExport", RuntimeViewsheet.class, VSExporter.class, Principal.class,
         boolean.class, boolean.class, boolean.class, String[].class, boolean.class,
         boolean.class);
      method.setAccessible(true);

      try {
         method.invoke(exporter.service, rvs, writer, principal, true, false, true, new String[0],
                       false, false);
      }
      catch(InvocationTargetException ex) {
         throw (Exception) ex.getCause();
      }

      exportedValues = mockingDetails(writer).getInvocations().stream()
         .filter(inv -> "writeSlider".equals(inv.getMethod().getName()))
         .map(inv -> ((Number) inv.getArgument(0, SliderVSAssembly.class).getSelectedObject())
            .intValue()).toList();
   }

   private static VSRefreshEvent.Builder event() {
      return (VSRefreshEvent.Builder) VSRefreshEvent.builder().name("").confirmed(false);
   }

   private void userRefresh() throws Exception {
      refresh(event().userRefresh(true));
   }

   private void autoRefresh() throws Exception {
      refresh(event().autoRefresh(true));
   }

   private void refresh(VSRefreshEvent.Builder event) throws Exception {
      refresh(event, "session1");
   }

   private void refresh(VSRefreshEvent.Builder event, String session) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.getSessionId()).thenReturn(session);
      refresh.refreshViewsheet("dc-in-memory", event.build(), principal, dispatcher, "");
   }

   private void verifyNoRefresh() throws Exception {
      verify(lifecycle, never()).refreshViewsheet(
         any(), any(), any(), anyInt(), anyInt(), anyBoolean(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), any());
   }

   private void assertCurrentInsideList() {
      assertTrue(rvs.getCurrent() >= 0 && rvs.getCurrent() < rvs.size(),
                 () -> "current " + rvs.getCurrent() + " of " + rvs.size());
   }

   private void assertOnlyBookmarkCheckpoint() {
      assertEquals(1, rvs.size());
      assertEquals(0, rvs.getCurrent());
      assertEquals(BOOKMARK, value(checkpoint(0)));
   }

   private Viewsheet checkpoint(int index) {
      return (Viewsheet) rvs.points.get(index);
   }

   private static int value(Viewsheet vs) {
      return ((Number) ((SliderVSAssembly) vs.getAssembly("Slider1")).getSelectedObject())
         .intValue();
   }

   private static void setValue(Viewsheet vs, int value) {
      ((SliderVSAssembly) vs.getAssembly("Slider1")).setSelectedObject(value);
   }

   // ---- threads

   private interface Body {
      void run() throws Exception;
   }

   private record Worker(Thread thread, CountDownLatch done, AtomicReference<Throwable> error) {
   }

   private Worker start(String name, Body body) {
      CountDownLatch done = new CountDownLatch(1);
      AtomicReference<Throwable> error = new AtomicReference<>();
      Thread thread = new Thread(() -> {
         try {
            ThreadContext.setPrincipal(principal);
            body.run();
         }
         catch(Throwable ex) {
            error.set(ex);
         }
         finally {
            done.countDown();
         }
      }, name);
      thread.setDaemon(true);
      thread.start();
      return new Worker(thread, done, error);
   }

   private static boolean await(CountDownLatch latch, long seconds) {
      try {
         return latch.await(seconds, TimeUnit.SECONDS);
      }
      catch(InterruptedException ex) {
         return false;
      }
   }

   /** Wait until the thread waits for a lock or ends, or one of the latches is released. */
   private static void awaitParked(Thread thread, CountDownLatch... latches) {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMIT);

      while(thread.getState() != Thread.State.WAITING &&
         thread.getState() != Thread.State.TERMINATED && System.nanoTime() < end &&
         Arrays.stream(latches).allMatch(latch -> latch.getCount() > 0))
      {
         Thread.onSpinWait();
      }
   }

   /** Wait until the worker waits for the sandbox lock, or ends. */
   private static void awaitSandboxLock(Worker worker) {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMIT);

      while(worker.done.getCount() > 0 && System.nanoTime() < end) {
         Object blocker = LockSupport.getBlocker(worker.thread);

         if(blocker != null &&
            blocker.getClass().getName().startsWith(ReentrantReadWriteLock.class.getName()))
         {
            return;
         }

         Thread.onSpinWait();
      }
   }

   private static void assertFinished(Worker worker) {
      assertNotNull(worker, "not started");
      assertTrue(await(worker.done, LIMIT),
                 () -> worker.thread.getName() + " hangs:\n" + String.join("\n", Arrays.stream(
                    worker.thread.getStackTrace()).map(String::valueOf).toList()));

      if(worker.error.get() != null) {
         fail(worker.thread.getName() + " failed", worker.error.get());
      }
   }

   /** @return the lock cycle between the workers, or null. */
   private static String deadlock(Worker... workers) {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      long[] ids = threads.findDeadlockedThreads();
      // those of an earlier failed test stay in the JVM
      long[] mine = ids == null ? new long[0] : Arrays.stream(ids).filter(
         id -> Arrays.stream(workers).anyMatch(w -> w.thread.threadId() == id)).toArray();
      return mine.length == 0 ? null :
         "deadlock: " + Arrays.toString(threads.getThreadInfo(mine, true, true, 20));
   }

   private static final IdentityID OWNER = new IdentityID("tester", "host-org");
   // the slider's value in the open sheet and in the bookmark
   private static final int LIVE = 1;
   private static final int BOOKMARK = 2;
   private static final String DEBOUNCER = "VSUtil.debouncer";
   // seconds; only a failing test waits that long
   private static final long LIMIT = 20;

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private Principal oldPrincipal;
   private Principal principal;
   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private AssetRepository rep;
   private CoreLifecycleService lifecycle;
   private VSRefreshService refresh;
   // run when the bookmark is read, which a refresh does inside the sandbox write lock
   private final AtomicReference<Runnable> onBookmarkRead = new AtomicReference<>();
   // run by the exporter, i.e. inside the export
   private final AtomicReference<Runnable> onExport = new AtomicReference<>();
   // run when the exporter writes the file, the last step of the export
   private final AtomicReference<Runnable> onWrite = new AtomicReference<>(() -> {});
   private volatile List<Integer> exportedValues;
}
