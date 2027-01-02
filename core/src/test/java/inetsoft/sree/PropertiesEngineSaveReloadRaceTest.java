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

import inetsoft.storage.*;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85793: {@code save()} stopped treating a property as pending before the value was in the
 * storage, so a reload that ran during the write published the old stored value over an accepted
 * change. A following write of that old value was then discarded as unchanged.
 *
 * <p>Axis: save x change-triggered reload x writers x other savers. The interleavings are forced
 * with storage hooks that run inside the write or inside the reload, instead of relying on
 * timing.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PropertiesEngineSaveReloadRaceTest {
   @BeforeEach
   void swapStorage(TestInfo info) throws Exception {
      prefix = "test85793." + info.getTestMethod().orElseThrow().getName().toLowerCase() + ".";
      key = prefix + "key";
      engine = PropertiesEngine.getInstance();
      engine.clear();
      originalStorage = field("kvStorage").get(engine);
      storage = new HookStorage();
      field("kvStorage").set(engine, storage);
      storage.remotePut(key, "v0", false);
      engine.init();
      engine.save();
   }

   @AfterEach
   void restoreStorage() throws Exception {
      storage.release.countDown();

      for(Thread thread : threads) {
         thread.join(10000L);
      }

      engine.save();
      engine.clear();
      field("kvStorage").set(engine, originalStorage);
      storage.close();
      engine.init();
   }

   @Test
   void reloadBeforeTheValueIsStoredKeepsIt() throws Exception {
      AtomicReference<String> duringWrite = new AtomicReference<>();
      storage.beforeWrite = () -> {
         engine.init(true);
         duringWrite.set(engine.getProperty(key));
      };
      engine.setProperty(key, "v1");
      engine.save();

      assertEquals("v1", duringWrite.get(), "the reload reverted a value that was being saved");
      assertEquals("v1", engine.getProperty(key), "the saved value was reverted in memory");

      // a write of the old value must not be discarded as unchanged
      engine.setProperty(key, "v0");
      engine.save();
      assertEquals("v0", storage.get(key), "the following write was lost");
   }

   @Test
   void reloadBeforeTheRemovalIsStoredKeepsIt() throws Exception {
      storage.beforeWrite = () -> engine.init(true);
      engine.remove(key);
      engine.save();

      assertNull(storage.get(key));
      assertNull(engine.getProperty(key), "the removed property came back");
   }

   @Test
   void reloadBeforeAnOrganizationValueIsStoredKeepsIt() throws Exception {
      String orgKey = PropertiesEngine.getOrgPropertyPrefix("org85793") + key;
      storage.remotePut(orgKey, "v0", false);
      engine.init(true);
      storage.beforeWrite = () -> engine.init(true);
      engine.setProperty(orgKey, "v1");
      engine.save();

      assertEquals("v1", engine.getProperty(orgKey));
      assertEquals("v1", storage.get(orgKey));
   }

   /** The reload loads the old value, then the write lands before the reload publishes. */
   @Test
   void valueStoredDuringTheReloadIsKept() throws Exception {
      CountDownLatch writing = new CountDownLatch(1);
      CountDownLatch loaded = new CountDownLatch(1);
      CountDownLatch stored = new CountDownLatch(1);
      storage.beforeWrite = () -> {
         writing.countDown();
         await(loaded);
      };
      storage.afterWrite = stored::countDown;
      engine.setProperty(key, "v1");
      Thread saver = start(this::save);
      await(writing);
      storage.afterStream = () -> {
         loaded.countDown();
         await(stored);
      };
      engine.init(true);
      join(saver);

      assertEquals("v1", storage.get(key));
      assertEquals("v1", engine.getProperty(key), "the reload published the value it loaded");
   }

   @Test
   void valueSetAgainWhileBeingSavedIsNotDropped() throws Exception {
      storage.beforeWrite = () -> engine.setProperty(key, "v2");
      // v1 is stored, but save() has not finished yet
      storage.afterWrite = () -> engine.init(true);
      engine.setProperty(key, "v1");
      engine.save();

      assertEquals("v2", engine.getProperty(key), "the newer value was taken for a remote change");
      engine.save();
      assertEquals("v2", storage.get(key), "the newer value was not saved");
      assertEquals("v2", engine.getProperty(key));
   }

   @Test
   void valueRemovedWhileBeingSavedIsNotDropped() throws Exception {
      storage.beforeWrite = () -> engine.remove(key);
      storage.afterWrite = () -> engine.init(true);
      engine.setProperty(key, "v1");
      engine.save();

      assertNull(engine.getProperty(key));
      engine.save();
      assertNull(storage.get(key), "the removal was not saved");
   }

   /** v0 -> v1 -> v0 while v1 is being saved: the value alone does not show the new change. */
   @Test
   void valueSetBackWhileBeingSavedIsNotForgotten() throws Exception {
      storage.beforeWrite = () -> {
         engine.setProperty(key, "v2");
         engine.setProperty(key, "v1");
      };
      engine.setProperty(key, "v1");
      engine.save();
      assertEquals("v1", storage.get(key));
      assertEquals("v1", engine.getProperty(key));
   }

   @Test
   void concurrentSaveReturnsOnlyAfterTheValueIsStored() throws Exception {
      CountDownLatch writing = blockNextWrite();
      engine.setProperty(key, "v1");
      Thread first = start(this::save);
      await(writing);
      Thread second = start(this::save);
      waitUntilParkedOrDone(second);
      boolean returnedEarly = !second.isAlive();
      engine.init(true);
      String afterReload = engine.getProperty(key);
      storage.release.countDown();
      join(first);
      join(second);

      assertFalse(returnedEarly, "save() returned before the value it was asked to save was stored");
      assertEquals("v1", afterReload, "the reload reverted the value");
      assertEquals("v1", storage.get(key));
   }

   @Test
   void concurrentSavesStoreTheLatestValue() throws Exception {
      CountDownLatch writing = blockNextWrite();
      engine.setProperty(key, "v1");
      Thread first = start(this::save);
      await(writing);
      engine.setProperty(key, "v2");
      Thread second = start(this::save);
      waitUntilParkedOrDone(second);
      storage.release.countDown();
      join(first);
      join(second);

      assertEquals("v2", storage.get(key), "the older value was stored last");
      engine.init(true);
      assertEquals("v2", engine.getProperty(key));
   }

   @Test
   void stuckWriteDoesNotBlockOtherSavesForever() throws Exception {
      Field timeout = field("saveLockTimeout");
      long original = timeout.getLong(engine);
      timeout.setLong(engine, 100L);

      try {
         CountDownLatch writing = blockNextWrite();
         engine.setProperty(key, "v1");
         Thread first = start(this::save);
         await(writing);
         engine.setProperty(prefix + "other", "value");
         Thread second = start(this::save);
         join(second);

         assertTrue(first.isAlive());
         assertEquals("value", storage.get(prefix + "other"));
         storage.release.countDown();
         join(first);
      }
      finally {
         timeout.setLong(engine, original);
      }
   }

   @Test
   void changeByAnotherNodeStillWinsWhileSaving() throws Exception {
      AtomicReference<String> duringWrite = new AtomicReference<>();
      storage.beforeWrite = () -> {
         storage.remotePut(key, "remote", false);
         engine.init(true);
         duringWrite.set(engine.getProperty(key));
      };
      engine.setProperty(key, "v1");
      engine.save();

      assertEquals("remote", duringWrite.get());
   }

   /** As before the fix, a change whose save failed is not stored by a later save. */
   @Test
   void failedSaveIsNotRetriedByALaterSave() throws Exception {
      storage.failNextWrite = true;
      engine.setProperty(key, "v1");
      assertThrows(IOException.class, () -> engine.save());

      engine.setProperty(prefix + "other", "value");
      engine.save();
      assertEquals("v0", storage.get(key));
      engine.init(true);
      assertEquals("v0", engine.getProperty(key));
   }

   @Test
   void valueSetAgainWhileASaveFailsStaysPending() throws Exception {
      storage.failNextWrite = true;
      storage.beforeWrite = () -> engine.setProperty(key, "v2");
      engine.setProperty(key, "v1");
      assertThrows(IOException.class, () -> engine.save());

      engine.init(true);
      assertEquals("v2", engine.getProperty(key));
      engine.save();
      assertEquals("v2", storage.get(key));
   }

   private CountDownLatch blockNextWrite() {
      CountDownLatch writing = new CountDownLatch(1);
      storage.beforeWrite = () -> {
         writing.countDown();
         await(storage.release);
      };
      return writing;
   }

   private void save() {
      try {
         engine.save();
      }
      catch(IOException e) {
         throw new RuntimeException(e);
      }
   }

   private Thread start(Runnable task) {
      Thread thread = new Thread(() -> {
         try {
            task.run();
         }
         catch(Throwable e) {
            failure.set(e);
         }
      });
      threads.add(thread);
      thread.start();
      return thread;
   }

   private void join(Thread thread) throws InterruptedException {
      thread.join(10000L);
      assertFalse(thread.isAlive(), "the thread did not finish");
      assertNull(failure.get(), () -> "save() failed: " + failure.get());
   }

   private static void await(CountDownLatch latch) {
      try {
         assertTrue(latch.await(10L, TimeUnit.SECONDS), "timed out waiting for the interleaving");
      }
      catch(InterruptedException e) {
         throw new RuntimeException(e);
      }
   }

   private static void waitUntilParkedOrDone(Thread thread) throws InterruptedException {
      long end = System.currentTimeMillis() + 10000L;

      while(thread.getState() != Thread.State.TERMINATED &&
         thread.getState() != Thread.State.TIMED_WAITING &&
         thread.getState() != Thread.State.WAITING)
      {
         assertTrue(System.currentTimeMillis() < end, "timed out waiting for the interleaving");
         Thread.sleep(5L);
      }
   }

   private static Field field(String name) throws Exception {
      Field field = PropertiesEngine.class.getDeclaredField(name);
      field.setAccessible(true);
      return field;
   }

   /** Runs each hook once, around the next write or storage enumeration. */
   private static final class HookStorage extends InMemoryKeyValueStorage<String> {
      @Override
      public Future<?> putAll(SortedMap<String, String> values) {
         return write(() -> super.putAll(values));
      }

      @Override
      public Future<?> removeAll(Set<String> keys) {
         return write(() -> super.removeAll(keys));
      }

      @Override
      public Stream<KeyValuePair<String>> stream() {
         Stream<KeyValuePair<String>> result = super.stream();
         Runnable action = afterStream;
         afterStream = null;

         if(action != null) {
            action.run();
         }

         return result;
      }

      private Future<?> write(java.util.function.Supplier<Future<?>> write) {
         boolean fail = failNextWrite;
         failNextWrite = false;
         Runnable before = beforeWrite;
         beforeWrite = null;
         Runnable after = afterWrite;
         afterWrite = null;

         if(before != null) {
            before.run();
         }

         if(fail) {
            return CompletableFuture.failedFuture(new IOException("write failed"));
         }

         Future<?> result = write.get();

         if(after != null) {
            after.run();
         }

         return result;
      }

      private volatile Runnable beforeWrite;
      private volatile Runnable afterWrite;
      private volatile Runnable afterStream;
      private volatile boolean failNextWrite;
      private final CountDownLatch release = new CountDownLatch(1);
   }

   private final List<Thread> threads = new ArrayList<>();
   private final AtomicReference<Throwable> failure = new AtomicReference<>();
   private PropertiesEngine engine;
   private Object originalStorage;
   private HookStorage storage;
   private String prefix;
   private String key;
}
