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
package inetsoft.storage;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.sree.internal.cluster.*;
import inetsoft.test.*;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.util.BlobIndexedStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.FileNotFoundException;
import java.io.Serializable;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #78532: a reload of a key-value store whose distributed map differs from the stored content
 * (the size guard in {@link LoadKeyValueTask#run()}) writes only the changed entries over the map
 * and removes the keys that are no longer stored, instead of clearing the map first. The map must
 * still end up holding exactly the stored content.
 *
 * <p>{@code MockCluster.removeAll(Set)} fires no events, so the removal of stale keys is checked
 * by the map content only.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LoadKeyValueTaskReloadTest {
   /**
    * Reloading a map that has a changed value and a missing key leaves it equal to the stored
    * content, and fires no event for an unchanged entry.
    */
   @Test
   void reloadOverDivergentMapMatchesStoredContent() {
      String id = "reload78532Values";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("same", "s");
      engine.put(id, "a", "2");
      engine.put(id, "same", "s");
      engine.put(id, "b", "3");
      EventCounter events = new EventCounter();
      cluster.addReplicatedMapListener(MAP_PREFIX + id, events);

      try {
         new LoadKeyValueTask<String>(id).run();
      }
      finally {
         cluster.removeReplicatedMapListener(MAP_PREFIX + id, events);
      }

      assertEquals(Map.of("a", "2", "same", "s", "b", "3"), new HashMap<>(map));
      assertEquals(List.of(), events.get("same"), "events fired for an unchanged entry");
      assertEquals(List.of("updated"), events.get("a"), "events fired for a changed entry");
      assertEquals(List.of("added"), events.get("b"), "events fired for a missing entry");
   }

   /**
    * Bug #84859: a non-external reload whose engine lacks keys the distributed map holds (an
    * engine that is not the cluster's repository) leaves the map unchanged, even for the keys the
    * engine does hold.
    */
   @Test
   void reloadFromEngineMissingMapKeysLeavesMapUnchanged() {
      String id = "reload84859Foreign";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("stale", "x");
      map.put("extra", "y");
      engine.put(id, "a", "2");
      engine.put(id, "b", "3");

      new LoadKeyValueTask<String>(id).run();

      assertEquals(Map.of("a", "1", "stale", "x", "extra", "y"), new HashMap<>(map));
   }

   /**
    * Bug #84859: an engine that is empty while the map is not does not empty the map.
    */
   @Test
   void reloadFromEmptyEngineLeavesMapUnchanged() {
      String id = "reload84859Empty";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("b", "2");

      new LoadKeyValueTask<String>(id).run();

      assertEquals(Map.of("a", "1", "b", "2"), new HashMap<>(map));
   }

   /**
    * An empty map is still loaded from the engine, and a map that only lacks stored keys (an
    * incomplete migration, Bug #74743) is still completed.
    */
   @Test
   void reloadStillLoadsEmptyAndIncompleteMaps() {
      String emptyId = "reload84859LoadEmpty";
      engine.put(emptyId, "a", "1");
      engine.put(emptyId, "b", "2");
      new LoadKeyValueTask<String>(emptyId).run();
      assertEquals(Map.of("a", "1", "b", "2"),
                   new HashMap<>(cluster.<String, String>getReplicatedMap(MAP_PREFIX + emptyId)));

      String partialId = "reload84859LoadPartial";
      DistributedMap<String, String> partial = cluster.getReplicatedMap(MAP_PREFIX + partialId);
      partial.put("a", "1");
      engine.put(partialId, "a", "1");
      engine.put(partialId, "b", "2");
      new LoadKeyValueTask<String>(partialId).run();
      assertEquals(Map.of("a", "1", "b", "2"), new HashMap<>(partial));
   }

   /**
    * An external load still replaces the whole map with the stored content, including removing
    * keys that are no longer stored.
    */
   @Test
   void externalReloadStillReplacesMap() {
      String id = "reload84859External";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("stale", "x");
      engine.put(id, "a", "2");
      engine.put(id, "b", "3");

      new LoadKeyValueTask<String>(id, true).run();

      assertEquals(Map.of("a", "2", "b", "3"), new HashMap<>(map));
   }

   /**
    * Opening a blob store whose map holds an outdated blob and lacks a stored blob gives the map
    * the stored blobs, and does not rewrite an unchanged blob
    * whose metadata does not implement {@code equals()}.
    */
   @Test
   void blobReloadOverDivergentMapMatchesStoredContent() throws Exception {
      String id = "reload78532Blobs";
      Instant old = Instant.parse("2026-01-01T00:00:00Z");
      Instant now = Instant.parse("2026-10-14T00:00:00Z");
      Blob<BlobIndexedStorage.Metadata> stored = blob("k", "d2", 20L, now);
      DistributedMap<String, Blob<BlobIndexedStorage.Metadata>> map =
         cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("k", blob("k", "d1", 10L, old));
      map.put("same", blob("same", "d3", 30L, old));
      engine.put(id, "k", stored);
      engine.put(id, "same", blob("same", "d3", 30L, old));
      engine.put(id, "new", blob("new", "d5", 50L, old));
      EventCounter events = new EventCounter();
      cluster.addReplicatedMapListener(MAP_PREFIX + id, events);

      try(KeyValueStorageManager manager = new KeyValueStorageManager(engine, cluster)) {
         BlobStorage<BlobIndexedStorage.Metadata> storage =
            BlobStorage.createBlobStorage(id, true, blobCache, manager, cluster);
         storage.close();
      }
      finally {
         cluster.removeReplicatedMapListener(MAP_PREFIX + id, events);
      }

      assertTrue(map.keySet().containsAll(Set.of("k", "same", "new")));
      Blob<BlobIndexedStorage.Metadata> reloaded = map.get("k");
      assertEquals(now, reloaded.getLastModified());
      assertEquals("d2", reloaded.getDigest());
      assertEquals(20L, reloaded.getLength());
      assertEquals(List.of(), events.get("same"), "events fired for an unchanged blob");
      assertEquals(List.of("updated"), events.get("k"), "events fired for a changed blob");
   }

   /**
    * Bug #85027: a refused reload calls neither initialize() nor validate(), so the engine gets no
    * default values and a default value does not overwrite the value in the map.
    */
   @Test
   void refusedReloadHasNoSideEffects() {
      String id = "reload85027SideEffects";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "custom");
      DefaultingTask task = new DefaultingTask(id);

      task.run();

      assertEquals(Map.of("a", "custom"), new HashMap<>(map));
      assertEquals(0, engine.size(id), "defaults written to the refused engine");
      assertFalse(task.validated, "validate() called for a refused load");
   }

   /**
    * Bug #85027: a refusal is sent to the cluster once, and logged by the storage manager. A load
    * that is not refused sends nothing.
    */
   @Test
   void refusedReloadNotifiesCluster() throws Exception {
      String id = "reload85027Notify";
      String normalId = "reload85027NotifyNormal";
      engine.put(normalId, "a", "1");
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("b", "2");
      engine.put(id, "a", "1");
      List<RefusedLoadMessage> messages = new ArrayList<>();
      MessageListener listener = messageCollector(messages);
      Logger logger = (Logger) LoggerFactory.getLogger(LoadKeyValueTask.class);
      ListAppender<ILoggingEvent> log = new ListAppender<>();
      log.start();
      cluster.addMessageListener(listener);

      try(KeyValueStorageManager manager = new KeyValueStorageManager(engine, cluster)) {
         logger.addAppender(log);
         new LoadKeyValueTask<String>(normalId).run();
         assertEquals(List.of(), messages);

         new LoadKeyValueTask<String>(id).run();
      }
      finally {
         cluster.removeMessageListener(listener);
         logger.detachAppender(log);
      }

      assertEquals(1, messages.size());
      RefusedLoadMessage message = messages.get(0);
      assertEquals(id, message.getStoreId());
      assertEquals(cluster.getLocalMember(), message.getNode());
      assertEquals(2, message.getMapSize());
      assertEquals(1, message.getMissingCount());
      assertEquals(1, message.getEngineSize());
      assertTrue(log.list.stream().anyMatch(
         e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains(id)));
   }

   /**
    * Bug #85264: the same refusal of a store is reported once, even when every new storage
    * instance loads it again, and again when the missing keys change.
    */
   @Test
   void repeatedRefusalIsReportedOnce() {
      String id = "reload85264Repeat";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      map.put("b", "2");
      engine.put(id, "a", "1");
      List<RefusedLoadMessage> messages = new ArrayList<>();
      MessageListener listener = messageCollector(messages);
      cluster.addMessageListener(listener);

      try {
         new LoadKeyValueTask<String>(id).run();
         new LoadKeyValueTask<String>(id).run();
         new LoadKeyValueTask<String>(id).run();
         assertEquals(1, messages.size());

         map.put("c", "3");
         new LoadKeyValueTask<String>(id).run();
         new LoadKeyValueTask<String>(id).run();
         assertEquals(2, messages.size());
         assertEquals(2, messages.get(1).getMissingCount());
      }
      finally {
         cluster.removeMessageListener(listener);
      }

      assertEquals(Map.of("a", "1", "b", "2", "c", "3"), new HashMap<>(map));
   }

   /**
    * Bug #85264: the storage manager logs a refusal reported by another node, but not the one
    * the task already logged on its own node.
    */
   @Test
   void managerLogsOnlyRefusalsOfOtherNodes() throws Exception {
      String id = "reload85264Manager";
      Logger logger = (Logger) LoggerFactory.getLogger(KeyValueStorageManager.class);
      ListAppender<ILoggingEvent> log = new ListAppender<>();
      log.start();

      try(KeyValueStorageManager manager = new KeyValueStorageManager(engine, cluster)) {
         logger.addAppender(log);
         cluster.sendMessage(new RefusedLoadMessage(id, cluster.getLocalMember(), 2, 1, 1));
         assertEquals(0, log.list.size(), "refusal of this node logged again");

         cluster.sendMessage(new RefusedLoadMessage(id, "other-node", 2, 1, 1));
      }
      finally {
         logger.detachAppender(log);
      }

      // the context's own manager listens too, so each manager logs it once
      assertTrue(log.list.stream().anyMatch(
         e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("other-node")));
   }

   /**
    * Bug #85027: a failure to notify the cluster does not fail the load.
    */
   @Test
   void failedNotificationDoesNotFailRefusedLoad() {
      String id = "reload85027NotifyFails";
      DistributedMap<String, String> map = cluster.getReplicatedMap(MAP_PREFIX + id);
      map.put("a", "1");
      boolean[] sent = new boolean[1];
      MessageListener listener = event -> {
         if(event.getMessage() instanceof RefusedLoadMessage) {
            sent[0] = true;
            throw new IllegalStateException("unreachable member");
         }
      };
      cluster.addMessageListener(listener);

      try {
         assertDoesNotThrow(() -> new LoadKeyValueTask<String>(id).run());
      }
      finally {
         cluster.removeMessageListener(listener);
      }

      assertTrue(sent[0]);
      assertEquals(Map.of("a", "1"), new HashMap<>(map));
   }

   /**
    * Bug #85027: the folder roots that a blob store adds to its map without writing them to the
    * engine do not make a later reload from an empty engine a refused one. A refused reload of the
    * blob store leaves the cluster-wide last modified time unchanged.
    */
   @Test
   void folderRootsAreNotAForeignEngine() throws Exception {
      String id = "roots85027__indexedStorage";
      DistributedMap<String, Blob<BlobIndexedStorage.Metadata>> map =
         cluster.getReplicatedMap(MAP_PREFIX + id);
      DistributedLong lastModified = cluster.getLong("inetsoft.storage.blob.ts." + id);
      List<RefusedLoadMessage> messages = new ArrayList<>();
      MessageListener listener = messageCollector(messages);
      cluster.addMessageListener(listener);

      try {
         openBlobStorage(id);
         assertEquals(4, map.size());
         assertEquals(0, engine.size(id));
         openBlobStorage(id);
         assertEquals(4, map.size());
         assertEquals(List.of(), messages, "reload of a map holding the folder roots refused");

         map.put("file", blob("file", "d1", 10L, Instant.parse("2026-01-01T00:00:00Z")));
         lastModified.set(42L);
         openBlobStorage(id);
      }
      finally {
         cluster.removeMessageListener(listener);
      }

      assertEquals(1, messages.size());
      assertEquals(1, messages.get(0).getMissingCount());
      assertEquals(5, map.size());
      assertEquals(42L, lastModified.get());
   }

   /**
    * Bug #85027: renaming a blob that the engine does not have fails without removing the map
    * entry.
    */
   @Test
   void renameOfBlobMissingFromEngineKeepsMapEntry() throws Exception {
      String id = "rename85027";
      DistributedMap<String, Blob<BlobIndexedStorage.Metadata>> map =
         cluster.getReplicatedMap(MAP_PREFIX + id);

      try(KeyValueStorageManager manager = new KeyValueStorageManager(engine, cluster);
          BlobStorage<BlobIndexedStorage.Metadata> storage =
             BlobStorage.createBlobStorage(id, true, blobCache, manager, cluster))
      {
         Instant time = Instant.parse("2026-01-01T00:00:00Z");
         map.put("file", blob("file", "d1", 10L, time));
         map.put("folder", blob("folder", null, 0L, time));

         FileNotFoundException e = assertThrows(
            FileNotFoundException.class, () -> storage.rename("file", "file2"));
         assertTrue(e.getMessage().contains("not in the key-value engine"), e.getMessage());
         assertThrows(FileNotFoundException.class, () -> storage.rename("folder", "folder2"));
         e = assertThrows(FileNotFoundException.class, () -> storage.copy("file", "file3"));
         assertTrue(e.getMessage().contains("not in the key-value engine"), e.getMessage());

         // a path the map does not have either keeps the plain message
         e = assertThrows(FileNotFoundException.class, () -> storage.rename("none", "none2"));
         assertEquals("none", e.getMessage());
      }

      assertEquals(Set.of("file", "folder"), new HashSet<>(map.keySet()));
   }

   @BeforeEach
   void resetRefusals() {
      LoadKeyValueTask.resetRefusals();
   }

   private void openBlobStorage(String id) throws Exception {
      try(KeyValueStorageManager manager = new KeyValueStorageManager(engine, cluster)) {
         BlobStorage.<BlobIndexedStorage.Metadata>createBlobStorage(
            id, true, blobCache, manager, cluster).close();
      }
   }

   private static MessageListener messageCollector(List<RefusedLoadMessage> messages) {
      return event -> {
         if(event.getMessage() instanceof RefusedLoadMessage message) {
            messages.add(message);
         }
      };
   }

   private static Blob<BlobIndexedStorage.Metadata> blob(String path, String digest, long length,
                                                         Instant lastModified)
   {
      // a new AssetFolder for each blob, so two otherwise identical blobs are not equal
      BlobIndexedStorage.Metadata metadata = new BlobIndexedStorage.Metadata();
      metadata.setClassName(AssetFolder.class.getName());
      metadata.setIdentifier(path);
      metadata.setFolder(new AssetFolder());
      return new Blob<>(path, digest, length, lastModified, metadata);
   }

   private static final class DefaultingTask extends LoadKeyValueTask<String> {
      DefaultingTask(String id) {
         super(id);
      }

      @Override
      protected Class<String> initialize(Map<String, String> map) {
         map.put("a", "default");
         return String.class;
      }

      @Override
      protected void validate(Map<String, String> map) {
         validated = true;
      }

      private boolean validated;
   }

   private static final class EventCounter implements MapChangeListener<String, Object> {
      List<String> get(String key) {
         synchronized(events) {
            return new ArrayList<>(events.getOrDefault(key, List.of()));
         }
      }

      @Override
      public void entryAdded(EntryEvent<String, Object> event) {
         add(event.getKey(), "added");
      }

      @Override
      public void entryUpdated(EntryEvent<String, Object> event) {
         add(event.getKey(), "updated");
      }

      @Override
      public void entryRemoved(EntryEvent<String, Object> event) {
         add(event.getKey(), "removed");
      }

      private void add(String key, String type) {
         synchronized(events) {
            events.computeIfAbsent(key, k -> new ArrayList<>()).add(type);
         }
      }

      private final Map<String, List<String>> events = new HashMap<>();
   }

   @Autowired Cluster cluster;
   @Autowired KeyValueEngine engine;
   @Autowired BlobCache blobCache;

   private static final String MAP_PREFIX = "inetsoft.storage.kv.";
}
