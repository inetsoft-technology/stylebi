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
package inetsoft.sree;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.beans.PropertyChangeListener;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83369: RepletRegistry ran its PropertyChange listeners while holding its monitor. The
 * RepletEngine listener takes RepletEngine.writeLock for ADD_FOLDER, while the portal add-folder
 * path (RepletEngine.addFolder(RepositoryEntry, ...)) holds writeLock and then calls
 * registry.addFolder, so the two threads deadlocked (registry monitor -> writeLock vs
 * writeLock -> registry monitor). Runs on the real RepletEngine and the real org registry.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RepletRegistryListenerLockOrderTest {
   @BeforeEach
   void setUp() throws Exception {
      savedPrincipal = ThreadContext.getContextPrincipal();
      engine = (RepletEngine) SUtil.getRepletRepository();
      registry = RepletRegistryManager.getInstance().getRegistry();
      // the engine registers itself when the registry is first cached; adding it again is a no-op
      registry.addPropertyChangeListener(engine);
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         if(probe != null) {
            registry.removePropertyChangeListener(probe);
         }

         if(!stuck) {
            for(String folder : List.of(REGISTRY_FIRST, ENGINE_FIRST)) {
               if(registry.isFolder(folder)) {
                  registry.removeFolder(folder, true, false);
               }

               AssetEntry asset = assetFolder(folder);

               if(engine.containsEntry(asset)) {
                  engine.removeFolder(asset, null, true);
               }
            }

            registry.save();
         }
      }
      finally {
         ThreadContext.setContextPrincipal(savedPrincipal);
      }
   }

   @Test
   void registryFirstAndEngineFirstAddFolder_doNotDeadlock() throws Exception {
      CountDownLatch inListener = new CountDownLatch(1);
      CountDownLatch engineHoldsWriteLock = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      AtomicReference<Boolean> listenerHeldMonitor = new AtomicReference<>();
      AtomicReference<Throwable> registryError = new AtomicReference<>();
      AtomicReference<Throwable> engineError = new AtomicReference<>();
      AtomicReference<Boolean> assetAfterRegistryAdd = new AtomicReference<>();

      // added after the engine, so it is called first (listeners are called last to first)
      probe = evt -> {
         if(RepletRegistry.ADD_FOLDER_EVENT.equals(evt.getPropertyName()) &&
            REGISTRY_FIRST.equals(evt.getNewValue()))
         {
            listenerHeldMonitor.set(Thread.holdsLock(registry));
            inListener.countDown();

            try {
               release.await();
            }
            catch(InterruptedException e) {
               Thread.currentThread().interrupt();
            }
         }
      };
      registry.addPropertyChangeListener(probe);

      // registry first, e.g. EM add folder (RepletRegistryService.addRepositoryFolder)
      Thread registryFirst = new Thread(() -> {
         AssetRepository.IGNORE_PERM.set(true);

         try {
            registry.addFolder(REGISTRY_FIRST);
            // the listeners' work is done when addFolder returns
            assetAfterRegistryAdd.set(engine.containsEntry(assetFolder(REGISTRY_FIRST)));
         }
         catch(Throwable ex) {
            registryError.set(ex);
         }
         finally {
            AssetRepository.IGNORE_PERM.remove();
         }
      }, "bug83369-registry-first");

      // engine first: portal add folder holds RepletEngine.writeLock, then calls the registry.
      // The permission check runs under writeLock, so it also tells when the lock is held.
      // the context's SecurityEngine is itself a mock; delegate everything but checkPermission
      SecurityEngine context = SecurityEngine.getSecurity();
      SecurityEngine security = mock(SecurityEngine.class, delegatesTo(context));
      doAnswer(inv -> {
         engineHoldsWriteLock.countDown();
         return true;
      }).when(security).checkPermission(any(), any(ResourceType.class), anyString(),
                                        any(ResourceAction.class));

      Thread engineFirst = new Thread(() -> {
         AssetRepository.IGNORE_PERM.set(true);

         // static mocks are thread-local: only this thread's permission check is stubbed
         try(MockedStatic<SecurityEngine> mocked =
                mockStatic(SecurityEngine.class, CALLS_REAL_METHODS))
         {
            mocked.when(SecurityEngine::getSecurity).thenReturn(security);
            engine.addFolder(new RepositoryEntry("/", RepositoryEntry.FOLDER), ENGINE_FIRST,
                             null, null, admin());
         }
         catch(Throwable ex) {
            engineError.set(ex);
         }
         finally {
            AssetRepository.IGNORE_PERM.remove();
         }
      }, "bug83369-engine-first");

      registryFirst.setDaemon(true);
      engineFirst.setDaemon(true);

      registryFirst.start();
      assertTrue(inListener.await(30, TimeUnit.SECONDS), "ADD_FOLDER listener not reached");

      engineFirst.start();
      assertTrue(engineHoldsWriteLock.await(30, TimeUnit.SECONDS),
                 "engine thread did not reach its permission check");
      // Before the fix the registry-first thread holds the registry monitor here and will need
      // writeLock, which the engine-first thread holds while it waits for the monitor.
      release.countDown();

      registryFirst.join(TimeUnit.SECONDS.toMillis(60));
      engineFirst.join(TimeUnit.SECONDS.toMillis(60));

      ThreadMXBean mx = ManagementFactory.getThreadMXBean();
      long[] deadlocked = mx.findDeadlockedThreads();
      stuck = deadlocked != null || registryFirst.isAlive() || engineFirst.isAlive();

      assertNull(deadlocked, () -> "deadlocked threads: " + describe(mx, deadlocked));
      assertFalse(registryFirst.isAlive(), "registry-first thread did not finish");
      assertFalse(engineFirst.isAlive(), "engine-first thread did not finish");
      assertNull(registryError.get(), () -> "registry-first failed: " + registryError.get());
      assertNull(engineError.get(), () -> "engine-first failed: " + engineError.get());

      assertEquals(Boolean.FALSE, listenerHeldMonitor.get(),
                   "listener was called while holding the registry monitor");
      assertEquals(Boolean.TRUE, assetAfterRegistryAdd.get(),
                   "asset folder not created by the time registry.addFolder returned");
      assertTrue(registry.isFolder(REGISTRY_FIRST));
      assertTrue(registry.isFolder(ENGINE_FIRST));
      assertTrue(engine.containsEntry(assetFolder(ENGINE_FIRST)));
   }

   /**
    * Folder events still reach listeners in the same order, with the registry monitor released.
    */
   @Test
   void folderEvents_firedInOrderWithoutMonitor() throws Exception {
      RepletRegistry local = new RepletRegistry(OrganizationManager.getInstance().getCurrentOrgID());
      List<String> events = new ArrayList<>();
      List<String> heldMonitor = new ArrayList<>();
      Thread self = Thread.currentThread();

      probe = evt -> {
         if(Thread.currentThread() != self) {
            return;
         }

         events.add(evt.getPropertyName() + ":" + evt.getOldValue() + ":" + evt.getNewValue());

         if(Thread.holdsLock(local)) {
            heldMonitor.add(evt.getPropertyName());
         }
      };
      local.addPropertyChangeListener(probe);

      String sub = ORDER + "/sub";
      String renamed = ORDER + "2";

      assertTrue(local.addFolder(sub));
      assertEquals(List.of(
         "add_folder:" + sub + ":" + sub, "change:null:null",
         "add_folder:" + ORDER + ":" + ORDER, "change:null:null"), events);
      events.clear();

      assertEquals("true", local.changeFolder(ORDER, renamed));
      assertEquals(3, events.size(), events::toString);
      assertTrue(events.containsAll(List.of(
         "rename_folder:" + ORDER + ":" + renamed,
         "rename_folder:" + sub + ":" + renamed + "/sub")), events::toString);
      assertEquals("change:null:null", events.get(2));
      events.clear();

      assertTrue(local.removeFolder(renamed, true, false));
      assertEquals(3, events.size(), events::toString);
      assertTrue(events.containsAll(List.of(
         "remove_folder:" + renamed + ":" + renamed,
         "remove_folder:" + renamed + "/sub:" + renamed + "/sub")), events::toString);
      assertEquals("change:null:null", events.get(2));

      assertEquals(List.of(), heldMonitor, "listener called while holding the registry monitor");
   }

   private static AssetEntry assetFolder(String folder) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                            folder, null);
   }

   private static Principal admin() {
      String org = Organization.getDefaultOrganizationID();
      return new SRPrincipal(new IdentityID("admin", org),
                             new IdentityID[] { new IdentityID("Administrator", null) },
                             new String[0], org, 1L);
   }

   private static String describe(ThreadMXBean mx, long[] ids) {
      if(ids == null) {
         return "none";
      }

      StringBuilder sb = new StringBuilder();

      for(var info : mx.getThreadInfo(ids, true, true)) {
         sb.append(info);
      }

      return sb.toString();
   }

   private static final String REGISTRY_FIRST = "zz83369Reg";
   private static final String ENGINE_FIRST = "zz83369Eng";
   private static final String ORDER = "zz83369Ord";

   private RepletEngine engine;
   private RepletRegistry registry;
   private Principal savedPrincipal;
   // strong reference: the registry keeps only weak references to its listeners
   private PropertyChangeListener probe;
   private boolean stuck;
}
