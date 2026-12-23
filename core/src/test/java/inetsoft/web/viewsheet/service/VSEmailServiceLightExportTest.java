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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.snapshot.SnapshotVSExporter;
import inetsoft.sree.internal.Mailer;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.SheetContextTestSupport;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.FileSystemService;
import inetsoft.web.composer.vs.controller.ExportControllerService;
import inetsoft.web.service.BinaryTransferService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.lang.management.*;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: an email of the current view passes the light option on, and it waits for an
 * export of the same runtime viewsheet. That export replaces the live viewsheet with a copy,
 * light ones too; an email that took the copy for the original would leave it in the viewer.
 */
@SheetContextTestSupport
class VSEmailServiceLightExportTest {
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anEmailWaitsForARunningExportAndTheLiveSheetIsTheOriginal(boolean light,
                                                                  @TempDir Path dir)
      throws Exception
   {
      Thread emailThread = Thread.currentThread();
      CountDownLatch swapped = new CountDownLatch(1);
      CountDownLatch emailInExport = new CountDownLatch(1);
      CountDownLatch restored = new CountDownLatch(1);
      AtomicBoolean waited = new AtomicBoolean();
      AtomicReference<Throwable> exportError = new AtomicReference<>();

      Viewsheet original = new Viewsheet();
      ReflectionTestUtils.setField(original, "ws", new Worksheet());
      AssetEntry entry = entry();
      ViewsheetSandbox box =
         new ViewsheetSandbox(original, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry)
      {
         @Override
         public void beginExport() {
            super.beginExport();

            // The email's exporter has taken what it will put back at its end. Let the other
            // export put the original back first: without the lock the copy comes back last.
            if(Thread.currentThread() == emailThread) {
               emailInExport.countDown();
               await(restored);
            }
         }
      };
      ReflectionTestUtils.setField(
         box, ViewsheetSandbox.class, "wbox",
         new AssetQuerySandbox(new Worksheet(), null, new VariableTable()),
         AssetQuerySandbox.class);
      RuntimeViewsheet rvs = new RuntimeViewsheet();
      ReflectionTestUtils.setField(rvs, RuntimeViewsheet.class, "box", box,
                                   ViewsheetSandbox.class);
      ReflectionTestUtils.setField(rvs, RuntimeViewsheet.class, "vs", original, Viewsheet.class);
      ReflectionTestUtils.setField(rvs, RuntimeSheet.class, "entry", entry, AssetEntry.class);

      // the Export dialog's service, stopped while its copy is the live viewsheet
      VSExporter exporter = mock(VSExporter.class);
      doAnswer(inv -> {
         assertNotSame(original, box.getViewsheet(), "test setup: the copy is live");
         swapped.countDown();
         waited.set(waitUntilBlocked(
            emailThread, RuntimeViewsheet.getExportLock(rvs), emailInExport));
         return null;
      }).when(exporter).export(any(ViewsheetSandbox.class), anyString(), any());
      Thread export = new Thread(() -> {
         try {
            runExport(rvs, exporter);
         }
         catch(Throwable e) {
            exportError.set(e);
         }
         finally {
            swapped.countDown();
            restored.countDown();
         }
      }, "test-export-85033");
      export.setDaemon(true);
      export.start();
      await(swapped);

      try {
         email(dir, rvs, emailExporter(), FileFormatInfo.EXPORT_TYPE_PDF, light, true);
      }
      finally {
         export.join(TimeUnit.SECONDS.toMillis(30));
      }

      assertNull(exportError.get());
      assertFalse(export.isAlive(), "the export did not end");
      assertEquals(0, emailInExport.getCount(), "the email exported the current view");
      assertSame(original, box.getViewsheet(), "the viewer was left with the export's copy");
      assertSame(original, rvs.getViewsheet());
      assertTrue(waited.get(), "the email did not wait for the export");
   }

   // every place that exports the current view. No bookmark is loaded under the lock, and none
   // holds the monitor, which a refresh waits for while it holds the sandbox lock
   @ParameterizedTest
   @CsvSource({ "false,PDF", "true,PDF", "false,PNG" })
   void theCurrentViewIsExportedUnderTheExportLock(boolean prepareStates, String format,
                                              @TempDir Path dir)
      throws Exception
   {
      RuntimeViewsheet rvs = mockRuntime();
      ViewsheetSandbox live = rvs.getViewsheetSandbox().orElseThrow();
      List<String> events = new ArrayList<>();
      when(rvs.getOriginalBookmark(anyString())).thenAnswer(inv -> {
         events.add("bookmark " + holdsExportLock(rvs));
         return mock(Viewsheet.class);
      });
      VSExporter exporter = mock(VSExporter.class);
      when(exporter.isPrepareStatesRequired()).thenReturn(prepareStates);
      doAnswer(inv -> events.add("prepare " + holdsExportLock(rvs)))
         .when(exporter).prepareStates(any());
      doAnswer(inv -> {
         events.add("current " + holdsExportLock(rvs));
         return null;
      }).when(exporter).export(same(live), anyString(), any());
      doAnswer(inv -> {
         // it has its own sandbox, so it doesn't block the viewer's exports
         events.add("bookmark export " + holdsExportLock(rvs));
         return null;
      }).when(exporter).export(any(ViewsheetSandbox.class), anyString(), anyInt(), any());

      email(dir, rvs, exporter,
            "PNG".equals(format) ? FileFormatInfo.EXPORT_TYPE_PNG : FileFormatInfo.EXPORT_TYPE_PDF,
            true, true, "b1", "b2");

      List<String> expected = new ArrayList<>(List.of(
         "bookmark false", "bookmark false", "current true", "bookmark export false",
         "bookmark export false"));

      if(prepareStates) {
         expected.add("prepare true");
      }

      Collections.sort(events);
      Collections.sort(expected);
      assertEquals(expected, events);
      // one exporter mock is returned for every file
      verify(exporter, times("PNG".equals(format) ? 3 : 1)).setLightExport(true);
      verify(exporter, never()).setLightExport(false);
   }

   @Test
   void aSnapshotIsWrittenUnderTheExportLock(@TempDir Path dir) throws Exception {
      RuntimeViewsheet rvs = mockRuntime();
      List<Boolean> held = new ArrayList<>();

      try(MockedConstruction<SnapshotVSExporter> snapshots = mockConstruction(
         SnapshotVSExporter.class, (exporter, context) -> doAnswer(inv -> {
            held.add(holdsExportLock(rvs));
            return null;
         }).when(exporter).write(any())))
      {
         email(dir, rvs, mock(VSExporter.class), FileFormatInfo.EXPORT_TYPE_SNAPSHOT, false,
               true);
      }

      assertEquals(List.of(true), held);
   }

   @Test
   void theOverloadWithoutTheOptionIsAsDesigned(@TempDir Path dir) throws Exception {
      VSExporter exporter = mock(VSExporter.class);

      email(dir, mockRuntime(), exporter, FileFormatInfo.EXPORT_TYPE_PDF, null, true);

      verify(exporter).setLightExport(false);
      verify(exporter, never()).setLightExport(true);
   }

   private static void runExport(RuntimeViewsheet rvs, VSExporter exporter) throws Exception {
      Method method = ExportControllerService.class.getDeclaredMethod(
         "writeViewsheetExport", RuntimeViewsheet.class, VSExporter.class, Principal.class,
         boolean.class, boolean.class, boolean.class, String[].class, boolean.class,
         boolean.class);
      method.setAccessible(true);
      method.invoke(new ExportControllerService(mock(ViewsheetService.class),
                                                mock(CoreLifecycleService.class),
                                                mock(BinaryTransferService.class)),
                    rvs, exporter, null, true, false, true, new String[0], false, false);
   }

   /**
    * @return true once the thread waits for the monitor that this thread holds, false if it
    *         reached the point of the latch without waiting, or after 20 s.
    */
   private static boolean waitUntilBlocked(Thread thread, Object monitor, CountDownLatch passed) {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);

      while(passed.getCount() > 0 && System.nanoTime() < end) {
         ThreadInfo info = threads.getThreadInfo(thread.threadId());

         if(info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null &&
            info.getLockInfo().getIdentityHashCode() == System.identityHashCode(monitor) &&
            info.getLockOwnerId() == Thread.currentThread().threadId())
         {
            return true;
         }

         Thread.onSpinWait();
      }

      return false;
   }

   private static void await(CountDownLatch latch) {
      try {
         assertTrue(latch.await(30, TimeUnit.SECONDS), "timed out");
      }
      catch(InterruptedException e) {
         Thread.currentThread().interrupt();
         throw new IllegalStateException(e);
      }
   }

   // the real export(), with its own swap and restore; what it would draw is not needed
   private static VSExporter emailExporter() {
      return mock(AbstractVSExporter.class,
                  withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
   }

   private static RuntimeViewsheet mockRuntime() {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVariableTable()).thenReturn(new VariableTable());
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      // a mock has no fields of its own
      ReflectionTestUtils.setField(rvs, RuntimeViewsheet.class, "exportLock", new Object(),
                                   Object.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getEntry()).thenReturn(entry());
      return rvs;
   }

   private static boolean holdsExportLock(RuntimeViewsheet rvs) {
      assertFalse(Thread.holdsLock(rvs), "the monitor");
      return Thread.holdsLock(RuntimeViewsheet.getExportLock(rvs));
   }

   private static AssetEntry entry() {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Feature85033", null,
         OrganizationManager.getInstance().getCurrentOrgID());
   }

   /**
    * Sends an email. The mailer stops it right after the export.
    *
    * @param light null to call the overload without the option.
    */
   private static void email(Path dir, RuntimeViewsheet rvs, VSExporter exporter, int format,
                             Boolean light, boolean includeCurrent, String... bookmarks)
   {
      VSEmailService service = new VSEmailService(cacheIn(dir)) {
         @Override
         protected ViewsheetSandbox createSandbox(Viewsheet bookmark, int mode,
                                                  Principal principal, AssetEntry entry,
                                                  VariableTable vars)
         {
            return mock(ViewsheetSandbox.class);
         }

         @Override
         protected Mailer createMailer() {
            throw new IllegalStateException(EXPORTED);
         }
      };

      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class, CALLS_REAL_METHODS);
          MockedStatic<PortalThemesManager> themes = mockStatic(PortalThemesManager.class);
          MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         sutil.when(() -> SUtil.localize(anyString(), any(), anyBoolean(), any()))
            .thenReturn("vs85033");
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(exporter);

         IllegalStateException stop = assertThrows(IllegalStateException.class, () -> {
            if(light == null) {
               service.emailViewsheet(rvs, format, bookmarks, true, false, false, null, false,
                                      includeCurrent, "a@b.c", null, null, null, "s", "b",
                                      false, null, null);
            }
            else {
               service.emailViewsheet(rvs, format, bookmarks, true, false, false, null, false,
                                      light, includeCurrent, "a@b.c", null, null, null, "s",
                                      "b", false, null, null);
            }
         });
         assertEquals(EXPORTED, stop.getMessage());
      }
   }

   private static FileSystemService cacheIn(Path dir) {
      FileSystemService fs = mock(FileSystemService.class);
      when(fs.getCacheFile(anyString()))
         .thenAnswer(inv -> dir.resolve((String) inv.getArgument(0)).toFile());
      when(fs.getFile(anyString())).thenAnswer(inv -> new File((String) inv.getArgument(0)));
      return fs;
   }

   private static final String EXPORTED = "stop after the export";
}
