/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import com.github.benmanes.caffeine.cache.*;
import inetsoft.sree.internal.cluster.*;
import inetsoft.util.ConfigurationContext;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.Objects;
import java.util.function.Function;

/**
 * Manages the pool of {@link KeyValueStorage} instances keyed by store ID.
 * In a Spring context, constructor-injecting {@link KeyValueEngine} ensures the engine is
 * started before any storage is accessed. In non-Spring environments the no-arg constructor
 * is used in non-Spring environments.
 *
 * <p>At most {@value #MAX_SIZE} stores are held open simultaneously. When the limit is
 * reached the least-recently-used store is closed and evicted. This bounds memory use and
 * prevents stale references to stores for organizations that have been removed.</p>
 */
@Service
public class KeyValueStorageManager implements AutoCloseable {
   /**
    * Spring constructor — ensures {@link KeyValueEngine} is initialized before this manager.
    *
    * @param keyValueEngine the engine (injected only for startup-ordering purposes).
    */
   @Autowired
   public KeyValueStorageManager(KeyValueEngine keyValueEngine, Cluster cluster) {
      this.cluster = cluster;
      cluster.addMessageListener(refusedLoadListener);
   }

   public static KeyValueStorageManager getInstance() {
      return ConfigurationContext.getContext().getSpringBean(KeyValueStorageManager.class);
   }

   /**
    * Gets or creates the {@link KeyValueStorage} with the given store ID.
    *
    * @param id  the store identifier.
    * @param <T> the value type.
    *
    * @return the storage instance.
    */
   public <T extends Serializable> KeyValueStorage<T> getStorage(String id) {
      return get(id, storeId -> KeyValueStorage.newInstance(storeId, cluster));
   }

   /**
    * Gets or creates the {@link KeyValueStorage} with the given store ID, using the supplied load
    * task when creating a new instance.
    *
    * @param id   the store identifier.
    * @param task the task used to initially load the storage.
    * @param <T>  the value type.
    *
    * @return the storage instance.
    */
   public <T extends Serializable> KeyValueStorage<T> getStorage(
      String id, LoadKeyValueTask<T> task)
   {
      return get(id, storeId -> KeyValueStorage.newInstance(storeId, cluster, task));
   }

   /**
    * Gets the currently cached {@link KeyValueStorage} for the given store ID, if one has
    * already been created, without creating a new one. Unlike {@link #getStorage(String)},
    * this never triggers (and blocks on) a fresh load — used by health checks that need to
    * observe whether a store has actually finished loading rather than force a load of their
    * own.
    *
    * @param id the store identifier.
    * @param <T> the value type.
    *
    * @return the cached storage instance, or {@code null} if none has been created yet.
    */
   @SuppressWarnings("unchecked")
   public <T extends Serializable> KeyValueStorage<T> peekStorage(String id) {
      return (KeyValueStorage<T>) storages.asMap().get(id);
   }

   @Override
   @PreDestroy
   public void close() {
      cluster.removeMessageListener(refusedLoadListener);
      markShutdown();
      storages.asMap().values().forEach(s -> {
         try {
            s.close();
         }
         catch(Exception e) {
            LOG.error("Failed to close KeyValueStorage", e);
         }
      });
      storages.invalidateAll();
   }

   /**
    * Marks the cached stores as closed by the shutdown of the node, not by an eviction, so that
    * their enumeration does not read the map of a stopped cluster. Bug #81573.
    */
   void markShutdown() {
      storages.asMap().values().forEach(s -> {
         if(s instanceof LocalKeyValueStorage<?> local) {
            local.markShutdown();
         }
      });
   }

   /**
    * Logs a reload refused by a {@link LoadKeyValueTask}, so that the warning is not only in the
    * log of the node that ran the task.
    */
   private void logRefusedLoad(MessageEvent event) {
      if(event.getMessage() instanceof RefusedLoadMessage message) {
         if(Objects.equals(message.getNode(), cluster.getLocalMember())) {
            // the task already logged it on this node
            return;
         }

         LOG.warn(
            "Node {} did not reload key-value storage '{}': the distributed map had {} entries, " +
            "{} of which are not in the key-value engine of that node ({} entries). The node may " +
            "not be using this cluster's repository.",
            message.getNode(), message.getStoreId(), message.getMapSize(),
            message.getMissingCount(), message.getEngineSize());
      }
   }

   /**
    * Gets or creates the storage for the given ID, retrying if the cached instance has been
    * closed externally (e.g., by {@code BlobStorage.close()}).
    */
   @SuppressWarnings("unchecked")
   private <T extends Serializable> KeyValueStorage<T> get(
      String id, Function<String, KeyValueStorage<?>> loader)
   {
      while(true) {
         KeyValueStorage<T> storage = (KeyValueStorage<T>) storages.get(id, loader);

         if(!storage.isClosed()) {
            return storage;
         }

         // Storage was closed externally; evict it so the next iteration creates a fresh one.
         storages.asMap().remove(id, storage);
      }
   }

   private final Cluster cluster;
   private final MessageListener refusedLoadListener = this::logRefusedLoad;
   private static final int MAX_SIZE = 50;

   private final Cache<String, KeyValueStorage<?>> storages = Caffeine.newBuilder()
      .maximumSize(MAX_SIZE)
      .removalListener((String id, KeyValueStorage<?> storage, RemovalCause cause) -> {
         if(storage != null && !storage.isClosed()) {
            try {
               storage.close();
            }
            catch(Exception e) {
               LOG.error("Failed to close evicted KeyValueStorage '{}'", id, e);
            }
         }
      })
      .build();

   private static final Logger LOG = LoggerFactory.getLogger(KeyValueStorageManager.class);
}
