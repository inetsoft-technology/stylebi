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

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83835: opening an existing runtime viewsheet (refreshViewsheet with initing=true) took
 * the sandbox write lock and then called the synchronized RuntimeSheet.replaceCheckpoint(),
 * while a current-view export holds the RuntimeViewsheet monitor and waits for the sandbox
 * lock, so the two threads waited for each other forever.
 *
 * <p>The real CoreLifecycleService.refreshViewsheet() runs against a thread that behaves like
 * the export: it holds the monitor of the runtime viewsheet and reads under the sandbox read
 * lock over and over, so the open's write lock is requested while the monitor is held.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CoreLifecycleServiceOpenExportDeadlockTest {
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private Principal oldPrincipal;

   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getPrincipal();
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
      ThreadContext.setPrincipal(oldPrincipal);
   }

   private static String dump(Thread... threads) {
      StringBuilder sb = new StringBuilder();

      for(Thread t : threads) {
         sb.append(t.getName()).append(' ').append(t.getState()).append('\n');

         for(StackTraceElement e : t.getStackTrace()) {
            sb.append("   at ").append(e).append('\n');
         }
      }

      return sb.toString();
   }

   @Test
   void openOfAnExistingRuntimeDoesNotDeadlockWithAnExportHoldingTheMonitor() throws Exception {
      var sheet = fixture.openRuntime(new String[] { "Qty" }, new String[] { XSchema.INTEGER },
                                      List.<Object[]>of(new Object[] { 1 }));
      RuntimeViewsheet rvs = sheet.rvs();
      ViewsheetSandbox box = sheet.box();
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      int points = rvs.size();

      // every collaborator is a mock; the lock handling under test is in the service itself
      var ctor = CoreLifecycleService.class.getConstructors()[0];
      Object[] args = java.util.Arrays.stream(ctor.getParameterTypes()).map(t -> mock(t))
         .toArray();
      CoreLifecycleService service = (CoreLifecycleService) ctor.newInstance(args);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      when(dispatcher.iterator()).thenAnswer(inv -> Collections.emptyIterator());
      Principal principal = ThreadContext.getPrincipal();

      CountDownLatch inMonitor = new CountDownLatch(1);
      AtomicBoolean openDone = new AtomicBoolean();
      AtomicBoolean exportDone = new AtomicBoolean();
      AtomicReference<Throwable> openError = new AtomicReference<>();

      // like VSExportService: the monitor, then sandbox reads for the whole export
      Thread export = new Thread(() -> {
         synchronized(rvs) {
            inMonitor.countDown();

            // the export lasts long enough for the open to reach its checkpoint
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);

            while(System.nanoTime() < end) {
               box.lockRead();

               try {
                  Thread.onSpinWait();
               }
               finally {
                  box.unlockRead();
               }
            }
         }

         exportDone.set(true);
      }, "test-export");
      // the open event of the Composer, on a thread of its own
      Thread open = new Thread(() -> {
         try {
            ThreadContext.setPrincipal(principal);
            inMonitor.await();
            service.refreshViewsheet(rvs, rvs.getID(), null, 0, 0, false, null, dispatcher,
                                     true, false, false, new ChangedAssemblyList());
         }
         catch(Throwable e) {
            openError.set(e);
         }
         finally {
            openDone.set(true);
         }
      }, "test-open");
      export.setDaemon(true);
      open.setDaemon(true);

      try {
         export.start();
         open.start();
         open.join(TimeUnit.SECONDS.toMillis(20));
         export.join(TimeUnit.SECONDS.toMillis(20));

         ThreadMXBean mx = ManagementFactory.getThreadMXBean();
         long[] deadlocked = mx.findDeadlockedThreads();
         assertNull(deadlocked, "deadlock: " + (deadlocked == null ? "" :
            java.util.Arrays.toString(mx.getThreadInfo(deadlocked, 20))));
         assertTrue(openDone.get(), () -> "the open did not complete: " + dump(open, export));
         assertTrue(exportDone.get(), "the export did not complete");
         assertNull(openError.get(), () -> "open failed: " + openError.get());
         // the undo point was replaced (not added) after the write lock was released
         assertEquals(points, rvs.size());
      }
      finally {
         // threads blocked on a lock or monitor cannot be interrupted; they are daemons
         openDone.set(true);
         export.interrupt();
         open.interrupt();
         export.join(2000);
         open.join(2000);
      }
   }
}
