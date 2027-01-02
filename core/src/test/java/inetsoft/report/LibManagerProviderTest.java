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
package inetsoft.report;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.storage.BlobStorage;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class LibManagerProviderTest {
   @BeforeEach
   void before() {
      provider = new LibManagerProvider(Cluster.getInstance(), BlobStorageManager.getInstance(),
                                        mock(SecurityEngine.class));
   }

   @AfterEach
   void after() {
      // clear() takes the provider lock, so it would hang on a deadlocked provider
      if(!stuck) {
         provider.clear();
      }
   }

   /**
    * Bug #85812: a thread holding a manager's monitor that looks the manager up again must not
    * deadlock against a concurrent lookup of the same organization.
    */
   @Test
   void lookupUnderTheManagerMonitorDoesNotDeadlockWithAConcurrentLookup() throws Exception {
      LibManager lib = provider.getManager(ORG);
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      CountDownLatch monitorHeld = new CountDownLatch(1);
      AtomicReference<Throwable> failure = new AtomicReference<>();

      Thread other = new Thread(() -> {
         try {
            assertTrue(monitorHeld.await(10, TimeUnit.SECONDS));
            provider.getManager(ORG);
         }
         catch(Throwable e) {
            failure.set(e);
         }
      }, "lookup");

      Thread holder = new Thread(() -> {
         try {
            lib.runAtomically(() -> {
               monitorHeld.countDown();
               awaitBlockedOn(other, lib);
               return provider.getManager(ORG);
            });
         }
         catch(Throwable e) {
            failure.set(e);
         }
      }, "monitor-holder");

      holder.setDaemon(true);
      other.setDaemon(true);
      holder.start();
      other.start();

      long end = System.currentTimeMillis() + 20000L;
      long[] deadlocked = null;

      while((holder.isAlive() || other.isAlive()) && deadlocked == null &&
         System.currentTimeMillis() < end)
      {
         holder.join(50L);
         deadlocked = threads.findDeadlockedThreads();
      }

      stuck = deadlocked != null || holder.isAlive() || other.isAlive();
      assertNull(deadlocked, "getManager deadlocked against the manager monitor");
      assertFalse(holder.isAlive(), "monitor holder did not finish");
      assertFalse(other.isAlive(), "concurrent lookup did not finish");
      assertNull(failure.get());
   }

   @Test
   void lookupReopensStorageClosedBehindTheManager() throws Exception {
      LibManager lib = provider.getManager(ORG);
      BlobStorage<?> closed = storageOf(lib);
      lib.close();
      assertTrue(closed.isClosed());

      assertSame(lib, provider.getManager(ORG));

      assertFalse(storageOf(lib).isClosed());
   }

   private static void awaitBlockedOn(Thread thread, Object monitor) throws InterruptedException {
      ThreadMXBean threads = ManagementFactory.getThreadMXBean();
      long end = System.currentTimeMillis() + 10000L;

      while(System.currentTimeMillis() < end) {
         ThreadInfo info = threads.getThreadInfo(thread.threadId());

         if(info != null && info.getThreadState() == Thread.State.BLOCKED &&
            info.getLockInfo() != null &&
            info.getLockInfo().getIdentityHashCode() == System.identityHashCode(monitor))
         {
            return;
         }

         Thread.sleep(10L);
      }

      throw new AssertionError("the concurrent lookup never blocked on the manager monitor");
   }

   // read the field: getStorage() would itself reopen it
   private static BlobStorage<?> storageOf(LibManager lib) throws Exception {
      Field field = LibManager.class.getDeclaredField("storage");
      field.setAccessible(true);
      return (BlobStorage<?>) field.get(lib);
   }

   private static final String ORG = "bug85812";
   private LibManagerProvider provider;
   private boolean stuck;
}
