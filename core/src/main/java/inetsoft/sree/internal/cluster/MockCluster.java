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

package inetsoft.sree.internal.cluster;

import inetsoft.util.Tool;
import org.apache.ignite.IgniteCache;
import org.apache.ignite.IgniteException;
import org.apache.ignite.cache.*;
import org.apache.ignite.cache.query.*;
import org.apache.ignite.cluster.ClusterGroup;
import org.apache.ignite.lang.*;
import org.apache.ignite.services.Service;
import org.apache.ignite.transactions.TransactionException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.cache.*;
import javax.cache.CacheManager;
import javax.cache.configuration.CacheEntryListenerConfiguration;
import javax.cache.configuration.Configuration;
import javax.cache.expiry.ExpiryPolicy;
import javax.cache.integration.CompletionListener;
import javax.cache.processor.*;
import java.io.File;
import java.io.Serializable;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.*;
import java.util.stream.Collectors;

@SuppressWarnings("unused")
public class MockCluster implements Cluster {
   @Override
   public String getId() {
      return clusterId;
   }

   @Override
   public String getLocalMember() {
      return Tool.getIP() + ":5701";
   }

   @Override
   public Set<String> getClusterNodes(boolean includeClients) {
      return Set.of(getLocalMember());
   }

   @Override
   public Set<String> getServerClusterNodes() {
      return Set.of(getLocalMember());
   }

   @Override
   public String getLocalNodeId() {
      return localNodeId;
   }

   @Override
   public Set<String> getClusterNodeIds() {
      return Set.of(getLocalNodeId());
   }

   @Override
   public boolean isClusterReady() {
      return true;
   }

   @Override
   public void debug() {
      // no-op
   }

   @Override
   public String getClusterNodeHost(String server) {
      int index = server.lastIndexOf(':');
      return index < 0 ? server : server.substring(0, index);
   }

   @Override
   public String getByName(String server) {
      if(Tool.getIP().equals(server)) {
         return server;
      }

      return null;
   }

   @SuppressWarnings("unchecked")
   @Override
   public <T> T getClusterNodeProperty(String server, String name) {
      return (T) clusterNodeProperties.computeIfAbsent(
         server, k -> new ConcurrentHashMap<>()).get(name);
   }

   @Override
   public <T> T getLocalNodeProperty(String name) {
      return getClusterNodeProperty(getLocalMember(), name);
   }

   @Override
   public void setLocalNodeProperty(String name, Object value) {
      clusterNodeProperties.computeIfAbsent(
         getLocalMember(), k -> new ConcurrentHashMap<>()).put(name, value);
   }

   @Override
   public void clearLocalNodeProperty(String name) {
      clusterNodeProperties.computeIfAbsent(
         getLocalMember(), k -> new ConcurrentHashMap<>()).remove(name);
   }

   @Override
   public boolean isMaster() {
      return true;
   }

   @Override
   public String getKeyOwner(String key) {
      return null;
   }

   @Override
   public Lock getLock(String name) {
      return locks.computeIfAbsent(name, k -> new ReentrantLock());
   }

   @Override
   public void destroyLock(String name) {
      locks.remove(name);
   }

   @SuppressWarnings("ResultOfMethodCallIgnored")
   @Override
   public void lockKey(String name) {
      try {
         Lock lock = getLock(name);
         lock.tryLock(10, TimeUnit.MINUTES);
      }
      catch(InterruptedException e) {
         throw new RuntimeException(e);
      }
   }

   @Override
   public void unlockKey(String name) {
      Lock lock = locks.get(name);

      if(lock != null) {
         lock.unlock();
      }
   }

   @Override
   public void lockRead(String name) {
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();

      Integer count = rwLocks.computeIfAbsent(readKeyName, k -> 0) + 1;
      rwLocks.put(readKeyName, count);
      lock.unlock();
   }

   @Override
   public void unlockRead(String name) {
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();

      Integer count = rwLocks.get(readKeyName);

      if(count != null) {
         if(count <= 1) {
            rwLocks.remove(readKeyName);
         }
         else {
            rwLocks.put(readKeyName, --count);
         }
      }

      lock.unlock();
   }

   @SuppressWarnings("BusyWait")
   @Override
   public void lockWrite(String name) {
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();

      while(rwLocks.containsKey(readKeyName)) {
         lock.unlock();

         try {
            Thread.sleep(100);
         }
         catch(Exception ignore) {
         }

         lock.lock();
      }
   }

   @Override
   public void unlockWrite(String name) {
      Lock lock = locks.get("write." + name);

      if(lock != null) {
         lock.unlock();
      }
   }

   @SuppressWarnings("unchecked")
   @Override
   public <K, V> DistributedMap<K, V> getMap(String name) {
      return (DistributedMap<K, V>) maps.computeIfAbsent(name, k -> new LocalDistributedMap<>(name));
   }

   @SuppressWarnings("unchecked")
   @Override
   public <K, V> MultiMap<K, V> getMultiMap(String name) {
      return (MultiMap<K, V>) multiMaps.computeIfAbsent(name, k -> {
         LocalDistributedMap<K, List<V>> map =
            (LocalDistributedMap<K, List<V>>) maps.computeIfAbsent(k, LocalDistributedMap::new);
         return new LocalMultiMap<>(map);
      });
   }

   @Override
   public void destroyMap(String name) {
      maps.remove(name);
      multiMaps.remove(name);
   }

   @Override
   public <K, V> void addMapListener(String name, MapChangeListener<K, V> l) {
      mapListeners.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>()).add(l);
   }

   @Override
   public void removeMapListener(String name, MapChangeListener<?, ?> l) {
      List<MapChangeListener<?, ?>> listeners = mapListeners.get(name);

      if(listeners != null) {
         listeners.remove(l);
      }
   }

   @Override
   public <K, V> void addMultiMapListener(String name, MapChangeListener<K, Collection<V>> l) {
      addMapListener(name, l);
   }

   @Override
   public void removeMultiMapListener(String name, MapChangeListener<?, ?> l) {
      removeMapListener(name, l);
   }

   @Override
   public <K, V> DistributedMap<K, V> getReplicatedMap(String name) {
      return getMap(name);
   }

   @Override
   public <K, V> MultiMap<K, V> getReplicatedMultiMap(String name) {
      return getMultiMap(name);
   }

   @Override
   public void destroyReplicatedMap(String name) {
      maps.remove(name);
   }

   @Override
   public <K, V> void addReplicatedMapListener(String name, MapChangeListener<K, V> l) {
      addMapListener(name, l);
   }

   @Override
   public void removeReplicatedMapListener(String name, MapChangeListener<?, ?> l) {
      removeMapListener(name, l);
   }

   @Override
   public boolean mapExists(String name) {
      return maps.containsKey(name) || multiMaps.containsKey(name);
   }

   @Override
   public Set<String> getMapNames(String prefix) {
      Set<String> names = new HashSet<>();
      maps.keySet().stream().filter(n -> n.startsWith(prefix)).forEach(names::add);
      multiMaps.keySet().stream().filter(n -> n.startsWith(prefix)).forEach(names::add);
      return names;
   }

   @Override
   public void destroyReplicatedMaps(Collection<String> names) {
      names.forEach(this::destroyReplicatedMap);
   }

   @SuppressWarnings("unchecked")
   @Override
   public <E> BlockingQueue<E> getQueue(String name) {
      return (BlockingQueue<E>) queues.computeIfAbsent(name, k -> new LinkedBlockingQueue<E>());
   }

   @Override
   public void destroyQueue(String name) {
      queues.remove(name);
   }

   @SuppressWarnings("unchecked")
   @Override
   public <E> Set<E> getSet(String name) {
      return (Set<E>) sets.computeIfAbsent(name, k -> new HashSet<>());
   }

   @Override
   public void destroySet(String name) {
      sets.remove(name);
   }

   @Override
   public <E> Set<E> getReplicatedSet(String name, boolean transactional) {
      return getSet(name);
   }

   @Override
   public void destroyReplicatedSet(String name) {
      destroySet(name);
   }

   @Override
   public DistributedLong getLong(String name) {
      return longs.computeIfAbsent(name, k -> new LocalDistributedLong());
   }

   @Override
   public void destroyLong(String name) {
      longs.remove(name);
   }

   @SuppressWarnings("unchecked")
   @Override
   public <V> DistributedReference<V> getReference(String name) {
      return (DistributedReference<V>)
         references.computeIfAbsent(name, k -> new LocalDistributedReference<>());
   }

   @Override
   public void destroyReference(String name) {
      references.remove(name);
   }

   @Override
   public <T> Future<T> submit(Callable<T> task, boolean scheduler) {
      return executor.submit(task);
   }

   @Override
   public <T> Future<Collection<T>> submitAll(Callable<T> task) {
      Callable<Collection<T>> wrapper = () -> Collections.singletonList(task.call());
      return executor.submit(wrapper);
   }

   @Override
   public DistributedScheduledExecutorService getScheduledExecutor() {
      return scheduledExecutor;
   }

   @Override
   public void destroyScheduledExecutor() {
      // no-op
   }

   @Override
   public String getServiceOwner(String serviceId) {
      return getLocalMember();
   }

   @Override
   public <T extends Serializable> Future<T> submit(String serviceId, SingletonCallableTask<T> task) {
      ExecutorService executor = getSingletonExecutor(serviceId);
      return CompletableFuture.supplyAsync(() -> {
         try {
            return task.call();
         }
         catch(Exception e) {
            throw new CompletionException(e);
         }
      }, executor);
   }

   @Override
   public Future<?> submit(String serviceId, SingletonRunnableTask task) {
      ExecutorService executor = getSingletonExecutor(serviceId);
      return CompletableFuture.runAsync(() -> {
         try {
            task.run();
         }
         catch(Exception e) {
            throw new CompletionException(e);
         }
      }, executor);
   }

   @Override
   public boolean isSchedulerRunning() {
      return false;
   }

   @Override
   public void addMembershipListener(MembershipListener l) {
      // no-op
   }

   @Override
   public void removeMembershipListener(MembershipListener l) {
      // no-op
   }

   @Override
   public void addMessageListener(MessageListener l) {
      messageListeners.add(l);
   }

   @Override
   public void removeMessageListener(MessageListener l) {
      messageListeners.remove(l);
   }

   @Override
   public void sendMessage(Serializable message) {
      MessageEvent event = null;

      for(MessageListener listener : messageListeners) {
         if(event == null) {
            event = new MessageEvent(this, getLocalMember(), true, message);
         }

         listener.messageReceived(event);
      }
   }

   @Override
   public void sendMessage(String server, Serializable message) {
      if(Objects.equals(server, getLocalMember())) {
         sendMessage(message);
      }
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Function<MessageEvent, T> matcher)
      throws Exception
   {
      return exchangeMessages(address, outgoingMessage, matcher, 30, TimeUnit.SECONDS);
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Class<T> responseType) throws Exception
   {
      return exchangeMessages(address, outgoingMessage, responseType, 30, TimeUnit.SECONDS);
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Function<MessageEvent, T> matcher,
                                                      long timeout, TimeUnit unit)
      throws Exception
   {
      if(Objects.equals(address, getLocalMember())) {
         CountDownLatch latch = new CountDownLatch(1);
         AtomicReference<T> result = new AtomicReference<>(null);

         MessageListener listener = e -> {
            if(address.equals(e.getSender())) {
               T value = matcher.apply(e);

               if(value != null) {
                  result.set(value);
                  latch.countDown();
               }
            }
         };

         addMessageListener(listener);

         try {
            sendMessage(address, outgoingMessage);

            if(!latch.await(timeout, unit)) {
               throw new InterruptedException("Timed out waiting for response from " + address);
            }
         }
         finally {
            removeMessageListener(listener);
         }

         return result.get();
      }
      else {
         // simulate time out to non-existent node
         Thread.sleep(unit.toMillis(timeout));
         throw new InterruptedException("Timed out waiting for response from " + address);
      }
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Class<T> responseType,
                                                      long timeout, TimeUnit unit) throws Exception
   {
      return exchangeMessages(address, outgoingMessage, e ->
         e.getMessage() != null && responseType.isAssignableFrom(e.getMessage().getClass()) ?
            responseType.cast(e.getMessage()) : null, timeout, unit);
   }

   @Override
   public void refreshConfig(boolean start) {
      // no-op
   }

   @Override
   public boolean isMasterScheduler() {
      return false;
   }

   @Override
   public void addClusterLifecycleListener(ClusterLifecycleListener l) {
      // no-op
   }

   @Override
   public void removeClusterLifecycleListener(ClusterLifecycleListener l) {
      // no-op
   }

   @Override
   public String addTransferFile(File file) {
      String link = getLocalMember() + "/" + UUID.randomUUID();
      transferFiles.put(link, file);
      return link;
   }

   @Override
   public File getTransferFile(String link) {
      return transferFiles.remove(link);
   }

   @Override
   public void cancelTransferFile(String link) {
      File file = transferFiles.remove(link);

      if(file != null) {
         file.delete();
      }
   }

   @Override
   public List<String> getClusterAddresses() {
      return List.of(getLocalMember());
   }

   @Override
   public void close() throws Exception {
      executor.shutdown();

      for(ExecutorService service : singletonExecutors.values()) {
         service.shutdown();
      }

      singletonExecutors.clear();
      scheduledExecutor.shutdown();
   }

   @Override
   public <K, V> Cache<K, V> getCache(String name, boolean replicated, ExpiryPolicy expiryPolicy) {
      return new LocalCache<>(name, getMap(name));
   }

   @Override
   public <K, V> Collection<K> getLocalCacheKeys(Cache<K, V> cache, Collection<K> keys) {
      return Collections.unmodifiableCollection(keys);
   }

   @Override
   public <K> boolean isLocalCacheKey(String cache, K key) {
      return true;
   }

   @Override
   public <K> boolean isLocalCall() {
      return true;
   }

   @Override
   public void registerSpringProxyPartitionedCache(String cacheName) {
   }

   @Override
   public <T> T affinityCall(String cache, Object key, AffinityCallable<T> job) {
      try {
         return job.call();
      }
      catch(Exception e) {
         throw new IgniteException("Failed to execute affinity call", e);
      }
   }

   @Override
   public <T> Future<T> affinityCallAsync(String cache, Object key, AffinityCallable<T> job) {
      return CompletableFuture.supplyAsync(() -> {
         try {
            return job.call();
         }
         catch(RuntimeException ex) {
            throw ex;
         }
         catch(Exception ex) {
            throw new RuntimeException(ex);
         }
      });
   }

   @Override
   public <T> List<T> affinityCallAll(String cache, AffinityCallable<T> job) {
      try {
         return Collections.singletonList(job.call());
      }
      catch(Exception e) {
         throw new IgniteException("Failed to execute affinity call", e);
      }
   }

   @Override
   public void addCacheRebalanceListener(String cacheName, CacheRebalanceListener listener) {
      // no-op
   }

   @Override
   public void removeCacheRebalanceListener(String cacheName, CacheRebalanceListener listener) {
      // no-op
   }

   private ExecutorService getSingletonExecutor(String serviceId) {
      synchronized(singletonExecutors) {
         return singletonExecutors.computeIfAbsent(serviceId, k -> Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "MockClusterSingleton-" + serviceId);
            t.setDaemon(true);
            return t;
         }));
      }
   }

   @Override
   public DistributedTransaction startTx() {
      return new TestTransaction();
   }

   /**
    * Runs an action like a pessimistic transaction, but only {@link DistributedMap#getForUpdate}
    * locks: it locks a key of this cluster's maps until the outermost action ends, and waiting for
    * the lock is bounded by the timeout. Other reads and writes do not lock. Writes are applied
    * immediately and are not rolled back if the action throws.
    */
   @Override
   public <T, E extends Exception> T runInTransaction(long timeout, TimeUnit unit,
                                                       TransactionalAction<T, E> action) throws E
   {
      MockTransaction current = currentTx.get();

      if(current != null) {
         return action.run();
      }

      MockTransaction tx = new MockTransaction(System.nanoTime() + unit.toNanos(timeout));
      currentTx.set(tx);

      try {
         return action.run();
      }
      finally {
         currentTx.remove();
         tx.unlockAll();
      }
   }

   @Override
   public <T extends Service> T getSingletonService(String serviceName, Class<T> type, Supplier<T> init) {
      return type.cast(singletonServices.computeIfAbsent(serviceName, k -> {
         T service = init.get();

         try {
            service.init();
            service.execute();
         }
         catch(Exception e) {
            throw new RuntimeException("Failed to initialize service", e);
         }

         return service;
      }));
   }

   @Override
   public void undeploySingletonService(String serviceName) {
      Service service = (Service) singletonServices.remove(serviceName);

      if(service != null) {
         service.cancel();
      }
   }

   @Override
   public void setClosed(boolean closed) {
      // no-op
   }

   private final String localNodeId = UUID.randomUUID().toString();
   private final ConcurrentMap<String, Map<String, Object>> clusterNodeProperties =
      new ConcurrentHashMap<>();
   private final ConcurrentMap<String, Lock> locks = new ConcurrentHashMap<>();
   private final ThreadLocal<MockTransaction> currentTx = new ThreadLocal<>();
   private final ConcurrentMap<String, Integer> rwLocks = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, LocalDistributedMap<?, ?>> maps = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, LocalMultiMap<?, ?>> multiMaps = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, List<MapChangeListener<?, ?>>> mapListeners =
      new ConcurrentHashMap<>();
   private final ConcurrentMap<String, BlockingQueue<?>> queues = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, Set<?>> sets = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, DistributedLong> longs = new ConcurrentHashMap<>();
   private final ConcurrentMap<String, DistributedReference<?>> references =
      new ConcurrentHashMap<>();
   private final Map<String, ExecutorService> singletonExecutors = new HashMap<>();
   private final ExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "MockClusterExecutor");
      t.setDaemon(true);
      return t;
   });
   private final DistributedScheduledExecutorService scheduledExecutor =
      new LocalDistributedScheduledExecutorService();
   private final List<MessageListener> messageListeners = new CopyOnWriteArrayList<>();
   private final ConcurrentMap<String, File> transferFiles = new ConcurrentHashMap<>();
   private final String clusterId = UUID.randomUUID().toString();
   private final Map<String, Object> singletonServices = new ConcurrentHashMap<>();

   private final class LocalDistributedMap<K, V> implements DistributedMap<K, V> {
      private LocalDistributedMap(String name) {
         this.name = name;
      }

      @Override
      public V getOrDefault(Object key, V defaultValue) {
         return delegate.getOrDefault(key, defaultValue);
      }

      @Override
      public void forEach(BiConsumer<? super K, ? super V> action) {
         delegate.forEach(action);
      }

      @Nullable
      @Override
      public V putIfAbsent(@NotNull K key, V value) {
         V previous = delegate.putIfAbsent(key, value);

         if(previous == null) {
            fireEntryAdded(() -> new EntryEvent<>(name, key, null, value));
         }

         return previous;
      }

      @SuppressWarnings("unchecked")
      @Override
      public boolean remove(@NotNull Object key, Object value) {
         boolean removed = delegate.remove(key, value);

         if(removed) {
            fireEntryRemoved(() -> new EntryEvent<>(name, (K) key, (V) value, null));
         }

         return removed;
      }

      @Override
      public boolean replace(@NotNull K key, @NotNull V oldValue, @NotNull V newValue) {
         boolean replaced = delegate.replace(key, oldValue, newValue);

         if(replaced) {
            fireEntryUpdated(() -> new EntryEvent<>(name, key, oldValue, newValue));
         }

         return replaced;
      }

      @Nullable
      @Override
      public V replace(@NotNull K key, @NotNull V value) {
         V previous = delegate.replace(key, value);

         if(previous != null) {
            fireEntryUpdated(() -> new EntryEvent<>(name, key, previous, value));
         }

         return previous;
      }

      @Override
      public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
         List<EntryEvent<K, V>> events = new ArrayList<>();

         for(Map.Entry<K, V> entry : delegate.entrySet()) {
            K key = entry.getKey();
            V previous = entry.getValue();
            V value = function.apply(key, previous);
            entry.setValue(value);
            events.add(new EntryEvent<>(name, key, previous, value));
         }

         events.forEach(e -> fireEntryUpdated(() -> e));
      }

      @Override
      public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
         V value;
         V previous = delegate.get(key);

         if(previous == null) {
            value = mappingFunction.apply(key);
            delegate.put(key, value);
            fireEntryAdded(() -> new EntryEvent<>(name, key, null, value));
         }
         else {
            value = previous;
         }

         return value;
      }

      @Override
      public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
         V value;
         V previous = delegate.get(key);

         if(previous != null) {
            value = remappingFunction.apply(key, previous);
            delegate.put(key, value);
            fireEntryUpdated(() -> new EntryEvent<>(name, key, previous, value));
         }
         else {
            value = null;
         }

         return value;
      }

      @Override
      public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
         V oldValue = delegate.get(key);
         V newValue = remappingFunction.apply(key, oldValue);

         if(newValue != null) {
            delegate.put(key, newValue);

            if(oldValue == null) {
               fireEntryAdded(() -> new EntryEvent<>(name, key, null, newValue));
            }
            else {
               fireEntryUpdated(() -> new EntryEvent<>(name, key, oldValue, newValue));
            }
         }
         else if(oldValue != null || delegate.containsKey(key)) {
            delegate.remove(key);
            fireEntryRemoved(() -> new EntryEvent<>(name, key, oldValue, null));
         }

         return newValue;
      }

      @Override
      public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
         V oldValue = delegate.get(key);
         V newValue = oldValue == null ? value : remappingFunction.apply(oldValue, value);

         if(newValue == null) {
            delegate.remove(key);
            fireEntryRemoved(() -> new EntryEvent<>(name, key, oldValue, null));
         }
         else {
            delegate.put(key, newValue);

            if(oldValue == null) {
               fireEntryAdded(() -> new EntryEvent<>(name, key, null, newValue));
            }
            else {
               fireEntryUpdated(() -> new EntryEvent<>(name, key, oldValue, newValue));
            }
         }

         return newValue;
      }

      @Override
      public int size() {
         return delegate.size();
      }

      @Override
      public boolean isEmpty() {
         return delegate.isEmpty();
      }

      @Override
      public boolean containsKey(Object key) {
         return delegate.containsKey(key);
      }

      @Override
      public boolean containsValue(Object value) {
         return delegate.containsValue(value);
      }

      @Override
      public V get(Object key) {
         return delegate.get(key);
      }

      @Nullable
      @Override
      public V put(K key, V value) {
         V oldValue = delegate.put(key, value);

         if(oldValue == null) {
            // don't fire event when initing visual security providers, else will cause dead lock
            // like: sree init -> log -> init security engine(locked) -> init&save visual security -> PutBlobTask
            // -> LocalKeyValueStorage.entryAdded(new thread) -> log -> init security engine(blocked)
            if("virtual_security.xml".equals(key)) {
               return value;
            }

            fireEntryAdded(() -> new EntryEvent<>(name, key, null, value));
         }
         else {
            fireEntryUpdated(() -> new EntryEvent<>(name, key, oldValue, value));
         }

         return oldValue;
      }

      @SuppressWarnings("unchecked")
      @Override
      public V remove(Object key) {
         V oldValue = delegate.remove(key);

         if(oldValue != null) {
            fireEntryRemoved(() -> new EntryEvent<>(name, (K) key, oldValue, null));
         }

         return oldValue;
      }

      @Override
      public void removeAll(Set<? extends K> keys) {
         delegate.keySet().removeAll(keys);
      }

      @Override
      public void removeAll() {
         delegate.clear();
      }

      @Override
      public void putAll(@NotNull Map<? extends K, ? extends V> m) {
         for(Map.Entry<? extends K, ? extends V> e : m.entrySet()) {
            put(e.getKey(), e.getValue());
         }
      }

      @Override
      public void clear() {
         List<EntryEvent<K, V>> events = delegate.entrySet().stream()
               .map(e -> new EntryEvent<>(name, e.getKey(), e.getValue(), null))
               .toList();
         delegate.clear();
         events.forEach(e -> fireEntryRemoved(() -> e));
      }

      @NotNull
      @Override
      public Set<K> keySet() {
         return delegate.keySet();
      }

      @NotNull
      @Override
      public Collection<V> values() {
         return delegate.values();
      }

      @NotNull
      @Override
      public Set<Entry<K, V>> entrySet() {
         return delegate.entrySet();
      }

      @Override
      public boolean equals(Object o) {
         if(this == o) {
            return true;
         }

         if(!(o instanceof LocalDistributedMap<?, ?> that)) {
            return false;
         }

         return Objects.equals(name, that.name) && Objects.equals(delegate, that.delegate);
      }

      @Override
      public int hashCode() {
         return Objects.hash(name, delegate);
      }

      @Override
      public V getForUpdate(K key) {
         MockTransaction tx = currentTx.get();

         if(tx != null) {
            tx.lock(getLock(key), name, key);
         }

         return get(key);
      }

      @Override
      public void set(K key, V value) {
         put(key, value);
      }

      private Lock getLock(K key) {
         return lockMap.computeIfAbsent(key, k -> new ReentrantLock());
      }

      @SuppressWarnings({ "rawtypes", "unchecked" })
      private void fireEntryAdded(Supplier<EntryEvent> supplier) {
         fireEntryEvent(supplier, MapChangeListener::entryAdded);
      }

      @SuppressWarnings({ "rawtypes", "unchecked" })
      private void fireEntryUpdated(Supplier<EntryEvent> supplier) {
         fireEntryEvent(supplier, MapChangeListener::entryUpdated);
      }

      @SuppressWarnings({ "rawtypes", "unchecked" })
      private void fireEntryRemoved(Supplier<EntryEvent> supplier) {
         fireEntryEvent(supplier, MapChangeListener::entryRemoved);
      }

      @SuppressWarnings("rawtypes")
      private void fireEntryEvent(Supplier<EntryEvent> supplier,
                                  BiConsumer<MapChangeListener, EntryEvent> fire)
      {
         EntryEvent<?, ?> event = null;

         for(MapChangeListener<?, ?> listener :
            mapListeners.computeIfAbsent(name, k -> new CopyOnWriteArrayList<>()))
         {
            if(event == null) {
               event = supplier.get();
            }

            fire.accept(listener, event);
         }
      }

      private final String name;
      private final ConcurrentMap<K, V> delegate = new ConcurrentHashMap<>();
      private final ConcurrentMap<K, Lock> lockMap = new ConcurrentHashMap<>();
   }

   @SuppressWarnings("ClassCanBeRecord")
   private static final class LocalMultiMap<K, V> implements MultiMap<K, V> {
      LocalMultiMap(LocalDistributedMap<K, List<V>> delegate) {
         this.delegate = delegate;
      }

      @Override
      public void put(K key, V value) {
         List<V> list = delegate.get(key);

         if(list == null) {
            list = new ArrayList<>();
         }

         list.add(value);
         delegate.put(key, list);
      }

      @Override
      public Collection<V> get(K key) {
         return delegate.get(key);
      }

      @Override
      public void remove(K key, V value) {
         List<V> list = delegate.get(key);

         if(list != null) {
            if(list.removeIf(v -> Objects.equals(v, value))) {
               if(list.isEmpty()) {
                  delegate.remove(key);
               }
               else {
                  delegate.put(key, list);
               }
            }
         }
      }

      @Override
      public boolean replace(K key, V oldValue, V newValue) {
         List<V> list = delegate.get(key);

         if(list == null || !list.contains(oldValue)) {
            return false;
         }

         List<V> updated = new ArrayList<>(list.size());
         boolean added = false;

         for(V v : list) {
            if(Objects.equals(v, oldValue) || Objects.equals(v, newValue)) {
               if(!added) {
                  updated.add(newValue);
                  added = true;
               }
            }
            else {
               updated.add(v);
            }
         }

         return delegate.replace(key, list, updated);
      }

      @Override
      public Collection<V> remove(K key) {
         return delegate.remove(key);
      }

      @Override
      public void delete(K key) {
         delegate.remove(key);
      }

      @Override
      public Set<K> keySet() {
         return delegate.keySet();
      }

      @Override
      public Collection<V> values() {
         return delegate.values().stream().flatMap(List::stream).collect(Collectors.toList());
      }

      @Override
      public Set<Map.Entry<K, V>> entrySet() {
         return delegate.entrySet().stream()
            .flatMap(e -> e.getValue().stream().map(v -> new Map.Entry<K, V>() {
               @Override
               public K getKey() {
                  return e.getKey();
               }

               @Override
               public V getValue() {
                  return v;
               }

               @Override
               public V setValue(Object value) {
                  throw new UnsupportedOperationException();
               }
            }))
            .collect(Collectors.toSet());
      }

      @Override
      public boolean containsKey(K key) {
         return delegate.containsKey(key);
      }

      @Override
      public boolean containsValue(V value) {
         return values().stream()
            .anyMatch(v -> Objects.equals(v, value));
      }

      @Override
      public boolean containsEntry(K key, V value) {
         List<V> list = delegate.get(key);
         return list != null && list.contains(value);
      }

      @Override
      public int size() {
         return entrySet().size();
      }

      @Override
      public void clear() {
         delegate.clear();
      }

      @Override
      public int valueCount(K key) {
         List<V> list = delegate.get(key);
         return list == null ? 0 : list.size();
      }

      private final LocalDistributedMap<K, List<V>> delegate;
   }

   private static final class LocalDistributedLong extends DistributedLong {
      @Override
      public long get() {
         return delegate.get();
      }

      @Override
      public void set(long newValue) {
         delegate.set(newValue);
      }

      @Override
      public void lazySet(long newValue) {
         delegate.lazySet(newValue);
      }

      @Override
      public long getAndSet(long newValue) {
         return delegate.getAndSet(newValue);
      }

      @Override
      public boolean compareAndSet(long expect, long update) {
         return delegate.compareAndSet(expect, update);
      }

      @Override
      public long getAndIncrement() {
         return delegate.getAndIncrement();
      }

      @Override
      public long getAndDecrement() {
         return delegate.getAndDecrement();
      }

      @Override
      public long getAndAdd(long delta) {
         return delegate.getAndAdd(delta);
      }

      @Override
      public long incrementAndGet() {
         return delegate.incrementAndGet();
      }

      @Override
      public long decrementAndGet() {
         return delegate.decrementAndGet();
      }

      @Override
      public long addAndGet(long delta) {
         return delegate.addAndGet(delta);
      }

      @Override
      public int intValue() {
         return delegate.intValue();
      }

      @Override
      public long longValue() {
         return delegate.longValue();
      }

      @Override
      public float floatValue() {
         return delegate.floatValue();
      }

      @Override
      public double doubleValue() {
         return delegate.doubleValue();
      }

      private final AtomicLong delegate = new AtomicLong();
   }

   private static final class LocalDistributedReference<T> implements DistributedReference<T> {
      @Override
      public T get() {
         return delegate.get();
      }

      @Override
      public void set(T newValue) {
         delegate.set(newValue);
      }

      @Override
      public boolean compareAndSet(T expect, T update) {
         return delegate.compareAndSet(expect, update);
      }

      @Override
      public T getAndSet(T newValue) {
         return delegate.getAndSet(newValue);
      }

      private final AtomicReference<T> delegate = new AtomicReference<>();
   }

   private static final class LocalDistributedScheduledExecutorService
      implements DistributedScheduledExecutorService
   {
      @Override
      public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
         return delegate.schedule(command, delay, unit);
      }

      @Override
      public <V> ScheduledFuture<V> schedule(Callable<V> command, long delay, TimeUnit unit) {
         return delegate.schedule(command, delay, unit);
      }

      @Override
      public void scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
         delegate.scheduleAtFixedRate(command, initialDelay, period, unit);
      }

      @Override
      public void scheduleWithId(String id, Runnable command, long delay, TimeUnit unit) {
         delegate.schedule(command, delay, unit);
      }

      @Override
      public void shutdown() {
         delegate.shutdown();
      }

      private final ScheduledExecutorService delegate = Executors.newSingleThreadScheduledExecutor(r -> {
         Thread t = new Thread(r, "MockClusterScheduledExecutor");
         t.setDaemon(true);
         return t;
      });
   }

   private static final class LocalCache<K, V> implements IgniteCache<K, V> {
      public LocalCache(String name, DistributedMap<K, V> map) {
         this.name = name;
         this.map = map;
      }

      @Override
      public V get(K key) {
         return map.get(key);
      }

      @Override
      public IgniteFuture<V> getAsync(K key) {
         return null;
      }

      @Override
      public CacheEntry<K, V> getEntry(K key) throws TransactionException {
         return null;
      }

      @Override
      public IgniteFuture<CacheEntry<K, V>> getEntryAsync(K key) throws TransactionException {
         return null;
      }

      @Override
      public Map<K, V> getAll(Set<? extends K> keys) {
         Map<K, V> results = new HashMap<>();

         for(K key : keys) {
            if(map.containsKey(key)) {
               results.put(key, map.get(key));
            }
         }

         return results;
      }

      @Override
      public IgniteFuture<Map<K, V>> getAllAsync(Set<? extends K> keys) throws TransactionException {
         return null;
      }

      @Override
      public Collection<CacheEntry<K, V>> getEntries(Set<? extends K> keys) throws TransactionException {
         return List.of();
      }

      @Override
      public IgniteFuture<Collection<CacheEntry<K, V>>> getEntriesAsync(Set<? extends K> keys) throws TransactionException {
         return null;
      }

      @Override
      public Map<K, V> getAllOutTx(Set<? extends K> keys) {
         return Map.of();
      }

      @Override
      public IgniteFuture<Map<K, V>> getAllOutTxAsync(Set<? extends K> keys) {
         return null;
      }

      @Override
      public boolean containsKey(K key) {
         return map.containsKey(key);
      }

      @Override
      public IgniteFuture<Boolean> containsKeyAsync(K key) throws TransactionException {
         return new MockIgniteFuture<>(containsKey(key));
      }

      @Override
      public boolean containsKeys(Set<? extends K> keys) throws TransactionException {
         return false;
      }

      @Override
      public IgniteFuture<Boolean> containsKeysAsync(Set<? extends K> keys) throws TransactionException {
         return null;
      }

      @Override
      public void loadAll(Set<? extends K> keys, boolean replaceExistingValues,
                          CompletionListener completionListener)
      {
      }

      @Override
      public void put(K key, V value) {
         map.put(key, value);
      }

      @Override
      public IgniteFuture<Void> putAsync(K key, V val) throws TransactionException {
         put(key, val);
         return new MockIgniteFuture<>(null);
      }

      @Override
      public V getAndPut(K key, V value) {
         return map.put(key, value);
      }

      @Override
      public IgniteFuture<V> getAndPutAsync(K key, V val) throws TransactionException {
         return new MockIgniteFuture<>(getAndPut(key, val));
      }

      @Override
      public void putAll(Map<? extends K, ? extends V> map) {
         for(Map.Entry<? extends K, ? extends V> entry : map.entrySet()) {
            put(entry.getKey(), entry.getValue());
         }
      }

      @Override
      public IgniteFuture<Void> putAllAsync(Map<? extends K, ? extends V> map) throws TransactionException {
         putAll(map);
         return null;
      }

      @Override
      public boolean putIfAbsent(K key, V value) {
         return map.putIfAbsent(key, value) != null;
      }

      @Override
      public IgniteFuture<Boolean> putIfAbsentAsync(K key, V val) {
         return null;
      }

      @Override
      public boolean remove(K key) {
         return map.remove(key) != null;
      }

      @Override
      public IgniteFuture<Boolean> removeAsync(K key) throws TransactionException {
         remove(key);
         return null;
      }

      @Override
      public boolean remove(K key, V oldValue) {
         return map.remove(key, oldValue);
      }

      @Override
      public IgniteFuture<Boolean> removeAsync(K key, V oldVal) throws TransactionException {
         remove(key, oldVal);
         return null;
      }

      @Override
      public V getAndRemove(K key) {
         return map.remove(key);
      }

      @Override
      public IgniteFuture<V> getAndRemoveAsync(K key) throws TransactionException {
         return null;
      }

      @Override
      public boolean replace(K key, V oldValue, V newValue) {
         V currentValue = map.get(key);

         if(Objects.equals(currentValue, oldValue)) {
            map.put(key, newValue);
            return true;
         }

         return false;
      }

      @Override
      public IgniteFuture<Boolean> replaceAsync(K key, V oldVal, V newVal) throws TransactionException {
         replace(key, oldVal, newVal);
         return null;
      }

      @Override
      public boolean replace(K key, V value) {
         if(map.containsKey(key)) {
            map.put(key, value);
            return true;
         }

         return false;
      }

      @Override
      public IgniteFuture<Boolean> replaceAsync(K key, V val) throws TransactionException {
         replace(key, val);
         return null;
      }

      @Override
      public V getAndReplace(K key, V value) {
         if(map.containsKey(key)) {
            return map.put(key, value);
         }

         return null;
      }

      @Override
      public IgniteFuture<V> getAndReplaceAsync(K key, V val) {
         getAndReplace(key, val);
         return null;
      }

      @Override
      public void removeAll(Set<? extends K> keys) {
         for(K key : keys) {
            map.remove(key);
         }
      }

      @Override
      public IgniteFuture<Void> removeAllAsync(Set<? extends K> keys) throws TransactionException {
         removeAll(keys);
         return null;
      }

      @Override
      public void removeAll() {
         map.clear();
      }

      @Override
      public IgniteFuture<Void> removeAllAsync() {
         removeAll();
         return null;
      }

      @Override
      public void clear() {
         map.clear();
      }

      @Override
      public IgniteFuture<Void> clearAsync() {
         clear();
         return null;
      }

      @Override
      public void clear(K key) {
         map.remove(key);
      }

      @Override
      public IgniteFuture<Void> clearAsync(K key) {
         clear(key);
         return null;
      }

      @Override
      public void clearAll(Set<? extends K> keys) {
         map.removeAll(keys);
      }

      @Override
      public IgniteFuture<Void> clearAllAsync(Set<? extends K> keys) {
         clearAll(keys);
         return null;
      }

      @Override
      public void localClear(K key) {
      }

      @Override
      public void localClearAll(Set<? extends K> keys) {

      }

      @Override
      public IgniteCache<K, V> withAsync() {
         return null;
      }

      @SuppressWarnings("deprecation")
      @Override
      @Deprecated
      public boolean isAsync() {
         return false;
      }

      @SuppressWarnings("deprecation")
      @Override
      @Deprecated
      public <R> IgniteFuture<R> future() {
         return null;
      }

      @Override
      public <C extends Configuration<K, V>> C getConfiguration(Class<C> clazz) {
         return null;
      }

      @Override
      public IgniteCache<K, V> withExpiryPolicy(ExpiryPolicy plc) {
         return null;
      }

      @Override
      public IgniteCache<K, V> withSkipStore() {
         return null;
      }

      @Override
      public IgniteCache<K, V> withNoRetries() {
         return null;
      }

      @Override
      public IgniteCache<K, V> withPartitionRecover() {
         return null;
      }

      @Override
      public IgniteCache<K, V> withReadRepair(ReadRepairStrategy strategy) {
         return null;
      }

      @Override
      public <K1, V1> IgniteCache<K1, V1> withKeepBinary() {
         return null;
      }

      @Override
      public void loadCache(@Nullable IgniteBiPredicate<K, V> p, @Nullable Object... args) throws CacheException {

      }

      @Override
      public IgniteFuture<Void> loadCacheAsync(@Nullable IgniteBiPredicate<K, V> p, @Nullable Object... args) throws CacheException {
         return null;
      }

      @Override
      public void localLoadCache(@Nullable IgniteBiPredicate<K, V> p, @Nullable Object... args) throws CacheException {

      }

      @Override
      public IgniteFuture<Void> localLoadCacheAsync(@Nullable IgniteBiPredicate<K, V> p, @Nullable Object... args) throws CacheException {
         return null;
      }

      @Override
      public V getAndPutIfAbsent(K key, V val) throws CacheException, TransactionException {
         return null;
      }

      @Override
      public IgniteFuture<V> getAndPutIfAbsentAsync(K key, V val) throws CacheException, TransactionException {
         return null;
      }

      @Override
      public Lock lock(K key) {
         return null;
      }

      @Override
      public Lock lockAll(Collection<? extends K> keys) {
         return null;
      }

      @Override
      public boolean isLocalLocked(K key, boolean byCurrThread) {
         return false;
      }

      @Override
      public <R> QueryCursor<R> query(Query<R> qry) {
         return null;
      }

      @Override
      public FieldsQueryCursor<List<?>> query(SqlFieldsQuery qry) {
         return null;
      }

      @Override
      public <T, R> QueryCursor<R> query(Query<T> qry, IgniteClosure<T, R> transformer) {
         return null;
      }

      @Override
      public Iterable<Entry<K, V>> localEntries(CachePeekMode... peekModes) throws CacheException {
         return null;
      }

      @Override
      public QueryMetrics queryMetrics() {
         return null;
      }

      @Override
      public void resetQueryMetrics() {

      }

      @Override
      public Collection<? extends QueryDetailMetrics> queryDetailMetrics() {
         return List.of();
      }

      @Override
      public void resetQueryDetailMetrics() {

      }

      @Override
      public void localEvict(Collection<? extends K> keys) {

      }

      @Override
      public V localPeek(K key, CachePeekMode... peekModes) {
         return null;
      }

      @Override
      public int size(CachePeekMode... peekModes) throws CacheException {
         return 0;
      }

      @Override
      public IgniteFuture<Integer> sizeAsync(CachePeekMode... peekModes) throws CacheException {
         return null;
      }

      @Override
      public long sizeLong(CachePeekMode... peekModes) throws CacheException {
         return 0;
      }

      @Override
      public IgniteFuture<Long> sizeLongAsync(CachePeekMode... peekModes) throws CacheException {
         return null;
      }

      @Override
      public long sizeLong(int partition, CachePeekMode... peekModes) throws CacheException {
         return 0;
      }

      @Override
      public IgniteFuture<Long> sizeLongAsync(int partition, CachePeekMode... peekModes) throws CacheException {
         return null;
      }

      @Override
      public int localSize(CachePeekMode... peekModes) {
         return 0;
      }

      @Override
      public long localSizeLong(CachePeekMode... peekModes) {
         return 0;
      }

      @Override
      public long localSizeLong(int partition, CachePeekMode... peekModes) {
         return 0;
      }

      @Override
      public <T> Map<K, EntryProcessorResult<T>> invokeAll(Map<? extends K, ? extends EntryProcessor<K, V, T>> map, Object... args) throws TransactionException {
         return Map.of();
      }

      @Override
      public <T> IgniteFuture<Map<K, EntryProcessorResult<T>>> invokeAllAsync(Map<? extends K, ? extends EntryProcessor<K, V, T>> map, Object... args) throws TransactionException {
         return null;
      }

      @Override
      public <T> T invoke(K key, EntryProcessor<K, V, T> entryProcessor, Object... arguments)
         throws EntryProcessorException
      {
         try {
            return entryProcessor.process(new LocalMutableCacheEntry<>(key, map), arguments);
         }
         catch(Exception e) {
            throw new EntryProcessorException(e);
         }
      }

      @Override
      public <T> IgniteFuture<T> invokeAsync(K key, EntryProcessor<K, V, T> entryProcessor, Object... arguments) throws TransactionException {
         return null;
      }

      @Override
      public <T> T invoke(K key, CacheEntryProcessor<K, V, T> entryProcessor, Object... arguments) throws TransactionException {
         return null;
      }

      @Override
      public <T> IgniteFuture<T> invokeAsync(K key, CacheEntryProcessor<K, V, T> entryProcessor, Object... arguments) throws TransactionException {
         return null;
      }

      @Override
      public <T> Map<K, EntryProcessorResult<T>> invokeAll(Set<? extends K> keys, EntryProcessor<K, V, T> entryProcessor, Object... arguments) {
         Map<K, EntryProcessorResult<T>> results = new HashMap<>();

         for(K key : keys) {
            results.put(key, new EntryProcessorResult<T>() {
               @Override
               public T get() throws EntryProcessorException {
                  return invoke(key, entryProcessor, arguments);
               }
            });
         }

         return results;
      }

      @Override
      public <T> IgniteFuture<Map<K, EntryProcessorResult<T>>> invokeAllAsync(Set<? extends K> keys, EntryProcessor<K, V, T> entryProcessor, Object... args) throws TransactionException {
         return null;
      }

      @Override
      public <T> Map<K, EntryProcessorResult<T>> invokeAll(Set<? extends K> keys, CacheEntryProcessor<K, V, T> entryProcessor, Object... args) throws TransactionException {
         return Map.of();
      }

      @Override
      public <T> IgniteFuture<Map<K, EntryProcessorResult<T>>> invokeAllAsync(Set<? extends K> keys, CacheEntryProcessor<K, V, T> entryProcessor, Object... args) throws TransactionException {
         return null;
      }

      @Override
      public String getName() {
         return name;
      }

      @Override
      public CacheManager getCacheManager() {
         return null;
      }

      @Override
      public void close() {
         closed = true;
      }

      @Override
      public void destroy() {

      }

      @Override
      public IgniteFuture<Boolean> rebalance() {
         return null;
      }

      @Override
      public IgniteFuture<?> indexReadyFuture() {
         return null;
      }

      @Override
      public CacheMetrics metrics() {
         return null;
      }

      @Override
      public CacheMetrics metrics(ClusterGroup grp) {
         return null;
      }

      @Override
      public CacheMetrics localMetrics() {
         return null;
      }

      @Override
      public Collection<Integer> lostPartitions() {
         return List.of();
      }

      @Override
      public void enableStatistics(boolean enabled) {

      }

      @Override
      public void clearStatistics() {

      }

      @Override
      public void preloadPartition(int partition) {

      }

      @Override
      public IgniteFuture<Void> preloadPartitionAsync(int partition) {
         return null;
      }

      @Override
      public boolean localPreloadPartition(int partition) {
         return false;
      }

      @Override
      public boolean isClosed() {
         return closed;
      }

      @Override
      public <T> T unwrap(Class<T> clazz) {
         if(clazz.isInstance(this)) {
            return clazz.cast(this);
         }

         return null;
      }

      @Override
      public void registerCacheEntryListener(CacheEntryListenerConfiguration<K, V> cacheEntryListenerConfiguration) {

      }

      @Override
      public void deregisterCacheEntryListener(CacheEntryListenerConfiguration<K, V> cacheEntryListenerConfiguration) {

      }

      @Override
      public Iterator<Entry<K, V>> iterator() {
         return map.entrySet().stream()
            .map(e -> (Cache.Entry<K, V>) new LocalCacheEntry<>(e))
            .iterator();
      }

      private final String name;
      private final DistributedMap<K, V> map;
      private boolean closed = false;
   }

   private static final class LocalCacheEntry<K, V> implements Cache.Entry<K, V> {
      public LocalCacheEntry(Map.Entry<K, V> entry) {
         this.entry = entry;
      }

      @Override
      public K getKey() {
         return entry.getKey();
      }

      @Override
      public V getValue() {
         return entry.getValue();
      }

      @Override
      public <T> T unwrap(Class<T> clazz) {
         if(clazz.isInstance(this)) {
            return clazz.cast(this);
         }

         return null;
      }

      private final Map.Entry<K, V> entry;
   }

   private static final class LocalMutableCacheEntry<K, V> implements MutableEntry<K, V> {
      private final K key;
      private final DistributedMap<K, V> map;

      public LocalMutableCacheEntry(K key, DistributedMap<K, V> map) {
         this.key = key;
         this.map = map;
      }

      @Override
      public boolean exists() {
         return map.containsKey(key);
      }

      @Override
      public void remove() {
         map.remove(key);
      }

      @Override
      public void setValue(V value) {
         map.put(key, value);
      }

      @Override
      public K getKey() {
         return key;
      }

      @Override
      public V getValue() {
         return map.get(key);
      }

      @Override
      public <U> U unwrap(Class<U> clazz) {
         if(clazz.isInstance(this)) {
            return clazz.cast(this);
         }

         return null;
      }
   }

   /**
    * The locks taken by the action that {@link #runInTransaction} is running on a thread.
    */
   private static final class MockTransaction {
      MockTransaction(long deadline) {
         this.deadline = deadline;
      }

      void lock(Lock lock, String map, Object key) {
         if(locks.contains(lock)) {
            return;
         }

         boolean locked;

         try {
            locked = lock.tryLock(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
         }
         catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DistributedTransactionException(
               "Interrupted while locking " + key + " of " + map, ex);
         }

         if(!locked) {
            throw new DistributedTransactionException(
               "The transaction timed out while locking " + key + " of " + map);
         }

         locks.add(lock);
      }

      void unlockAll() {
         for(int i = locks.size() - 1; i >= 0; i--) {
            locks.get(i).unlock();
         }

         locks.clear();
      }

      private final long deadline;
      private final List<Lock> locks = new ArrayList<>();
   }

   private static final class TestTransaction implements DistributedTransaction {
      @Override
      public long startTime() {
         return startTime;
      }

      @Override
      public long timeout() {
         return timeout;
      }

      @Override
      public long timeout(long timeout) {
         return this.timeout = timeout;
      }

      @Override
      public boolean setRollbackOnly() {
         return rollbackOnly = true;
      }

      @Override
      public boolean isRollbackOnly() {
         return rollbackOnly;
      }

      @Override
      public void commit() {
      }

      @Override
      public void close() {
      }

      @Override
      public void rollback() {
      }

      @Override
      public void resume() {
      }

      @Override
      public void suspend() {
      }

      @Override
      public String label() {
         return null;
      }

      private final long startTime = System.currentTimeMillis();
      private long timeout = 0L;
      private boolean rollbackOnly = false;
   }

   private static final class MockIgniteFuture<V> implements IgniteFuture<V> {
      public MockIgniteFuture(V value) {
         this.value = value;
      }

      @Override
      public V get() throws IgniteException {
         return value;
      }

      @Override
      public V get(long timeout) throws IgniteException {
         return value;
      }

      @Override
      public V get(long timeout, TimeUnit unit) throws IgniteException {
         return value;
      }

      @Override
      public boolean cancel() throws IgniteException {
         return true;
      }

      @Override
      public boolean isCancelled() {
         return false;
      }

      @Override
      public boolean isDone() {
         return true;
      }

      @Override
      public void listen(IgniteInClosure<? super IgniteFuture<V>> lsnr) {
         lsnr.apply(this);
      }

      @Override
      public void listenAsync(IgniteInClosure<? super IgniteFuture<V>> lsnr, Executor exec) {
         lsnr.apply(this);
      }

      @Override
      public <T> IgniteFuture<T> chain(IgniteClosure<? super IgniteFuture<V>, T> doneCb) {
         return null;
      }

      @Override
      public <T> IgniteFuture<T> chainAsync(IgniteClosure<? super IgniteFuture<V>, T> doneCb, Executor exec) {
         return null;
      }

      private final V value;
   }
}
