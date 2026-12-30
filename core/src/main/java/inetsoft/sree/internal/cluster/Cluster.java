/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.util.ConfigurationContext;
import org.apache.ignite.services.Service;

import javax.cache.Cache;
import javax.cache.expiry.ExpiryPolicy;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.Lock;
import java.util.function.*;

/**
 * Class that provides support for the clustering sub-system.
 *
 * @since 12.2
 */
public interface Cluster extends AutoCloseable {
   /**
    * Gets the singleton cluster instance.
    *
    * @return the cluster instance.
    */
   static Cluster getInstance() {
      return ConfigurationContext.getContext().getSpringBean(Cluster.class);
   }

   /**
    * Shuts down and disposes of the singleton cluster instance.
    */
   static void clear() {
      // no-op: Cluster is a Spring-managed singleton; lifecycle is managed by BaseInetsoftApplication
   }

   /**
    * Gets the unique identifier for this cluster.
    */
   String getId();

   /**
    * Gets name of the local node.
    *
    * @return name of the local member.
    */
   String getLocalMember();

   /**
    * Gets the nodes of this cluster.
    *
    * @return the cluster nodes.
    */
   default Set<String> getClusterNodes() {
      return getClusterNodes(false);
   }

   /**
    * Gets the nodes of this cluster.
    *
    * @param includeClients {@code true} to include client nodes or {@code false} to exclude them.
    *
    * @return the cluster nodes.
    */
   Set<String> getClusterNodes(boolean includeClients);

   /**
    * Gets the unique id of the local node. Unlike the node name, the id is unique across hosts
    * and is assigned each time the node joins the cluster: it changes when the JVM is restarted
    * (and when a client node reconnects), but not while the node stays in the cluster.
    *
    * @return the local node id.
    */
   String getLocalNodeId();

   /**
    * Gets the ids of all the nodes of this cluster, including client nodes.
    *
    * @return the cluster node ids.
    *
    * @see #getLocalNodeId()
    */
   Set<String> getClusterNodeIds();

   /**
    * Gets the server nodes of this cluster.
    *
    * @return the server cluster nodes.
    */
   Set<String> getServerClusterNodes();

   /**
    * Checks if the cluster is ready to handle operations.
    * This includes verifying that the cluster topology is stable and
    * partition map exchange is complete.
    *
    * @return {@code true} if the cluster is ready, {@code false} otherwise.
    */
   boolean isClusterReady();

   /**
    * Checks if this node is in a minority cluster island: after a network split, another,
    * larger cluster of the same deployment is running apart from this one, and the two never
    * merge on their own. The check runs in the background, so this method never blocks.
    *
    * @return a description of the larger cluster if this node is in a minority island, or
    *         {@code null} if it is not or if this cluster implementation cannot tell.
    */
   default String getMinorityIslandMessage() {
      return null;
   }

   /**
    * Gets whether this node really runs with TLS, which can differ from the configured value.
    * The call is answered from the local node only and never blocks.
    *
    * @return the TLS status, or {@code null} if this cluster implementation cannot tell.
    */
   default ClusterTlsStatus getTlsStatus() {
      return null;
   }

   void debug();

   /**
    * Gets the host name or IP address of a cluster node.
    *
    * @param server the cluster node name.
    *
    * @return the host name or IP address.
    */
   String getClusterNodeHost(String server);

   /**
    * Get the ip address of a host name.
    * @param server host name, e.g. node1.
    * @return ip address or null if not known.
    */
   String getByName(String server);

   /**
    * Gets the named property of a cluster node.
    *
    * @param server the cluster node.
    * @param name   the name of the property.
    *
    * @param <T> the type of the property value.
    *
    * @return the property value.
    */
   <T> T getClusterNodeProperty(String server, String name);

   <T> T getLocalNodeProperty(String name);

   /**
    * Sets the named property of the current cluster node.
    *
    * @param name  the property name.
    * @param value the property value or {@code null} to remove the property.
    */
   void setLocalNodeProperty(String name, Object value);

   /**
    * Removes the named property of the current cluster node. Unlike
    * {@link #setLocalNodeProperty(String, Object)} with a {@code null} value, this is
    * guaranteed not to attempt to store a null value in the underlying implementation.
    *
    * @param name the property name.
    */
   void clearLocalNodeProperty(String name);

   /**
    * Check if this node is the master. The oldest node in the cluster is
    * treated as the master.
    */
   boolean isMaster();

   /**
    * Gets the member that owns the partition containing the specified key.
    *
    * @param key the key.
    *
    * @return the owning member.
    */
   String getKeyOwner(String key);

   /**
    * Get a distributed lock.
    * @param name the name of the lock.
    */
   Lock getLock(String name);

   void destroyLock(String name);

   /**
    * Lock the named resource. This lock will be clear when the last lock
    * is removed on the key.
    * @param name the name of the resource.
    */
   void lockKey(String name);

   /**
    * Unlock the named resource.
    * @param name the name of the resource.
    */
   void unlockKey(String name);

   /**
    * Place a read lock on the named resource.
    */
   void lockRead(String name);

   /**
    * Unload a read lock on the named resource.
    */
   void unlockRead(String name);

   /**
    * Place a write lock on the named resource.
    */
   void lockWrite(String name);

   /**
    * Unlock a write lock on the named resource.
    */
   void unlockWrite(String name);

   /**
    * Gets the named cache. The cache will be partitioned and use the default expiry policy.
    *
    * @param name the name of the cache.
    *
    * @return the cache.
    *
    * @param <K> the key type.
    * @param <V> the value type.
    */
   default <K, V> Cache <K, V> getCache(String name) {
      return getCache(name, false);
   }

   /**
    * Gets the named cache. The default expiry policy will be used.
    *
    * @param name       the name of the cache.
    * @param replicated {@code true} if the cache is replicated, {@code false} if it partitioned.
    *
    * @return the cache.
    *
    * @param <K> the key type.
    * @param <V> the value type.
    */
   default <K, V> Cache <K, V> getCache(String name, boolean replicated) {
      return getCache(name, false, null);
   }

   /**
    * Gets the named cache.
    *
    * @param name         the name of the cache.
    * @param replicated   {@code true} if the cache is replicated, {@code false} if it partitioned.
    * @param expiryPolicy the expiry policy for the cache.
    *
    * @return the cache.
    *
    * @param <K> the key type.
    * @param <V> the value type.
    */
   <K, V> Cache<K, V> getCache(String name, boolean replicated, ExpiryPolicy expiryPolicy);

   /**
    * Gets the keys in the cache for which the current node is the primary partition owner.
    *
    * @param cache the cache.
    * @param keys  the keys to query.
    *
    * @return the set of keys for which the current node is the primary partition owner.
    *
    * @param <K> the key type.
    * @param <V> the value type.
    */
   <K, V> Collection<K> getLocalCacheKeys(Cache<K, V> cache, Collection<K> keys);

   /**
    * Determines if the current node is the owner of the primary partition containing the specified
    * cache key.
    *
    * @param cache the name of the cache.
    * @param key   the key.
    *
    * @return {@code true} if the owner or {@code false} if not.
    */
   <K> boolean isLocalCacheKey(String cache, K key);

   /**
    * Determines if should make the call local.
    *
    * @return {@code true} if make the call local or {@code false} if not.
    */
   <K> boolean isLocalCall();

   /**
    * Registers a cache name as a Spring Web / proxy related partitioned cache.
    *
    * <p>
    * Caches registered via this method will be treated as "affinity-sensitive":
    * when creating these caches in Ignite, the scheduler nodes will be excluded
    * from holding any primary or backup partitions. This ensures that tasks
    * triggered via Spring Web proxies or affinity calls are never dispatched
    * to scheduler nodes, avoiding potential issues such as missing
    * ApplicationContext or NPEs.
    * </p>
    *
    * @param cacheName the name of the cache to register as a Spring Web / proxy partitioned cache.
    */
   void registerSpringProxyPartitionedCache(String cacheName);

   /**
    * Executes given job on the node where data for provided affinity key is located.
    *
    * @param cache the name of the cache.
    * @param key   the affinity key value.
    * @param job   the job to execute.
    *
    * @return the return value of the job.
    *
    * @param <T> the return type of the job.
    */
   <T> T affinityCall(String cache, Object key, AffinityCallable<T> job);

   /**
    * Asynchronously executes given job on the node where data for provided affinity key is located.
    *
    * @param cache the name of the cache.
    * @param key   the affinity key value.
    * @param job   the job to execute.
    *
    * @return the future.
    *
    * @param <T> the return type of the job.
    */
   <T> Future<T> affinityCallAsync(String cache, Object key, AffinityCallable<T> job);

   /**
    * Executes the given job on all nodes that host a primary partition of a cache.
    *
    * @param cache the name of the cache.
    * @param job   the job to execute.
    *
    * @return the return value of the job.
    *
    * @param <T> the return type of the job.
    */
   <T> List<T> affinityCallAll(String cache, AffinityCallable<T> job);

   /**
    * Adds a listener that is notified when a cache is rebalanced.
    *
    * @param cacheName the name of the cache.
    * @param listener  the listener to add.
    */
   void addCacheRebalanceListener(String cacheName, CacheRebalanceListener listener);

   /**
    * Removes a cache rebalance listener.
    *
    * @param cacheName the name of the cache.
    * @param listener  the listener to remove.
    */
   void removeCacheRebalanceListener(String cacheName, CacheRebalanceListener listener);

   /**
    * Get a distributed map.
    */
   <K, V> DistributedMap<K, V> getMap(String name);

   <K, V> MultiMap<K, V> getMultiMap(String name);

   void destroyMap(String name);

   <K, V> void addMapListener(String name, MapChangeListener<K, V> l);

   void removeMapListener(String name, MapChangeListener<?, ?> l);

   <K, V> void addMultiMapListener(String name, MapChangeListener<K, Collection<V>> l);

   void removeMultiMapListener(String name, MapChangeListener<?, ?> l);

   <K, V> DistributedMap<K, V> getReplicatedMap(String name);

   <K, V> MultiMap<K, V> getReplicatedMultiMap(String name);

   void destroyReplicatedMap(String name);

   <K, V> void addReplicatedMapListener(String name, MapChangeListener<K, V> l);

   void removeReplicatedMapListener(String name, MapChangeListener<?, ?> l);

   boolean mapExists(String name);

   /**
    * Gets the names of the existing maps whose names start with a prefix.
    *
    * @param prefix the name prefix.
    *
    * @return the map names.
    */
   Set<String> getMapNames(String prefix);

   /**
    * Destroys several replicated maps at once. For Ignite, this is one partition map exchange
    * for the whole batch instead of one per map.
    *
    * @param names the names of the maps to destroy.
    */
   void destroyReplicatedMaps(Collection<String> names);

   <E> BlockingQueue<E> getQueue(String name);

   void destroyQueue(String name);

   <E> Set<E> getSet(String name);

   void destroySet(String name);

   default <E> Set<E> getReplicatedSet(String name) {
      return getReplicatedSet(name, false);
   }

   <E> Set<E> getReplicatedSet(String name, boolean transactional);

   void destroyReplicatedSet(String name);

   DistributedLong getLong(String name);

   void destroyLong(String name);

   <V> DistributedReference<V> getReference(String name);

   void destroyReference(String name);

   /**
    * Submit a job to the ignite cluster
    */
   <T> Future<T> submit(Callable<T> task, boolean scheduler);

   /**
    * Submit a job to all nodes.
    */
   <T> Future<Collection<T>> submitAll(Callable<T> task);

   /**
    * Gets a scheduled task executor.
    *
    * @return the executor.
    */
   DistributedScheduledExecutorService getScheduledExecutor();

   /**
    * Destroys a scheduled task executor.
    */
   void destroyScheduledExecutor();

   /**
    * Gets the member that owns the service with the specified identifier.
    *
    * @param serviceId the service identifier.
    *
    * @return the owning member or {@code null} if none.
    */
   String getServiceOwner(String serviceId);

   /**
    * Submits a task to be processed. The task will be executed on a single node in the cluster,
    * ensuring split-brain protection.
    *
    * @param serviceId the identifier for the service.
    * @param task      the task to execute.
    *
    * @param <T> the return type of the task.
    *
    * @return the result of the task.
    */
   <T extends Serializable> Future<T> submit(String serviceId, SingletonCallableTask<T> task);

   /**
    * Submits a task to be processed. The task will be executed on a single node in the cluster,
    * ensuring split-brain protection.
    *
    * @param serviceId the identifier for the service.
    * @param task      the task to execute.
    *
    * @return a future that will resolve when the task is complete.
    */
   Future<?> submit(String serviceId, SingletonRunnableTask task);

   /**
    * Check if scheduler is running.
    */
   boolean isSchedulerRunning();

   void addMembershipListener(MembershipListener l);

   void removeMembershipListener(MembershipListener l);

   /**
    * Adds a listener that is notified when a message is received from a cluster
    * node.
    *
    * @param l the listener to add.
    */
   void addMessageListener(MessageListener l);

   /**
    * Removes a listener from the notification list.
    *
    * @param l the listener to remove.
    */
   void removeMessageListener(MessageListener l);

   /**
    * Sends a message to the other nodes in the cluster.
    *
    * @param message the message object.
    *
    * @throws Exception if the message could not be sent.
    */
   void sendMessage(Serializable message) throws Exception;

   /**
    * Sends a message to another node in the cluster.
    *
    * @param server  the address of the cluster node.
    * @param message the message object.
    *
    * @throws Exception if the message could not be sent.
    */
   void sendMessage(String server, Serializable message) throws Exception;

   /**
    * Performs a message exchange between the local node and a remote node.
    *
    * @param address         the address of the remote, recipient node.
    * @param outgoingMessage the message object to send to the recipient.
    * @param matcher         a function that checks if an incoming message is the response to the
    *                        sent message. Must be non-blocking — it is invoked on the Ignite
    *                        message dispatcher thread. If it is the expected response, it returns
    *                        the output; otherwise it returns {@code null}. It is guaranteed that
    *                        the message was received from the recipient at <i>address</i>.
    *
    * @param <T> the return type of the matcher function.
    *
    * @return the result of the matcher function.
    *
    * @throws Exception if an error occurs while sending the outgoing message.
    * @throws InterruptedException if no matching response is received within 30 seconds.
    */
   <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                               Function<MessageEvent, T> matcher) throws Exception;

   /**
    * Specialized version of {@link #exchangeMessages(String, Serializable, Function)} that matches
    * any messages of the specified return type.
    *
    * @param address         the address of the remote, recipient node.
    * @param outgoingMessage the message object to send to the recipient.
    * @param responseType    the expected type of the response message object.
    *
    * @param <T> the type of the response message object.
    *
    * @return the result of the matcher function.
    *
    * @throws Exception if an error occurs while sending the outgoing message.
    * @throws InterruptedException if no matching response is received within 30 seconds.
    */
   <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                               Class<T> responseType) throws Exception;

   /**
    * Performs a message exchange between the local node and a remote node with a custom timeout.
    *
    * @param address         the address of the remote, recipient node.
    * @param outgoingMessage the message object to send to the recipient.
    * @param matcher         a function that checks if an incoming message is the response to the
    *                        sent message. Must be non-blocking — it is invoked on the Ignite
    *                        message dispatcher thread. If it is the expected response, it returns
    *                        the output; otherwise it returns {@code null}. It is guaranteed that
    *                        the message was received from the recipient at <i>address</i>.
    * @param timeout         the maximum time to wait for a response.
    * @param unit            the time unit of the timeout argument.
    *
    * @param <T> the return type of the matcher function.
    *
    * @return the result of the matcher function.
    *
    * @throws Exception if an error occurs while sending the outgoing message.
    * @throws InterruptedException if no matching response is received within the specified timeout.
    */
   <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                               Function<MessageEvent, T> matcher,
                                               long timeout, TimeUnit unit) throws Exception;

   /**
    * Specialized version of {@link #exchangeMessages(String, Serializable, Function, long, TimeUnit)}
    * that matches any messages of the specified return type.
    *
    * @param address         the address of the remote, recipient node.
    * @param outgoingMessage the message object to send to the recipient.
    * @param responseType    the expected type of the response message object.
    * @param timeout         the maximum time to wait for a response.
    * @param unit            the time unit of the timeout argument.
    *
    * @param <T> the type of the response message object.
    *
    * @return the result of the matcher function.
    *
    * @throws Exception if an error occurs while sending the outgoing message.
    * @throws InterruptedException if no matching response is received within the specified timeout.
    */
   <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                               Class<T> responseType,
                                               long timeout, TimeUnit unit) throws Exception;

   /**
    * Refresh cluster config status.
    * Cluster is instantiated during server startup, and Config is constructed in the
    * constructor, so some states may not be up to date or correct.
    * @param start is true if start schedule.
    */
   void refreshConfig(boolean start);

   /**
    * The oldest scheduler node is treated as the master.
    */
   boolean isMasterScheduler();

   /**
    * Adds a listener that is notified of cluster lifecycle events.
    *
    * @param l the listener to add.
    */
   void addClusterLifecycleListener(ClusterLifecycleListener l);

   /**
    * Removes a listener from the notification list.
    *
    * @param l the listeners to remove.
    */
   void removeClusterLifecycleListener(ClusterLifecycleListener l);

   /**
    * Adds a file to be transferred to another node in the cluster. The file should be a temporary
    * file and will be deleted after the transfer is complete.
    *
    * @param file the file to transfer.
    *
    * @return the link to the file that should be supplied to the recipient.
    */
   String addTransferFile(File file);

   /**
    * Gets a file added on another node using {@link #addTransferFile(File)}.
    *
    * @param link the link to the file.
    *
    * @return a temporary file containing the transferred file's contents. This file should be
    *         deleted when it is no longer needed.
    *
    * @throws IOException if an I/O error occurs.
    */
   File getTransferFile(String link) throws IOException;

   /**
    * Cancels a pending file transfer that was registered with {@link #addTransferFile(File)} but
    * has not yet been consumed. Removes the entry from the transfer registry and deletes the file.
    *
    * @param link the link returned by {@link #addTransferFile(File)}.
    */
   void cancelTransferFile(String link);

   /**
    * Executes a SQL query against a cache.
    *
    * @param cache    the name of the cache.
    * @param sql      the SQL query to execute.
    * @param params   the query parameters or {@code null}.
    * @param consumer the row consumer.
    */
   default void queryCache(String cache, String sql, Object[] params, Consumer<List<?>> consumer) {
      queryCache(cache, false, sql, params, consumer);
   }

   /**
    * Executes a SQL query against a cache.
    *
    * @param cache       the name of the cache.
    * @param distributed to perform a distributed query.
    * @param sql         the SQL query to execute.
    * @param params      the query parameters or {@code null}.
    * @param consumer    the row consumer.
    */
   default void queryCache(String cache, boolean distributed, String sql, Object[] params,
                           Consumer<List<?>> consumer)
   {
      throw new UnsupportedOperationException();
   }

   List<String> getClusterAddresses();

   DistributedTransaction startTx();

   /**
    * Runs an action in a pessimistic, repeatable-read transaction on the cluster's transactional
    * maps, and commits it if the action returns. This is how a key is updated exclusively: lock
    * it with {@link DistributedMap#getForUpdate} first, then write it. Every key the action reads
    * (except with {@code containsKey}) or writes is locked until the transaction ends, so take
    * the locks of a transaction in a fixed order to avoid deadlocks.
    * <p>
    * If the calling thread is already running an action in such a transaction, the action joins
    * it: its locks and writes are committed or rolled back with the outer action, and if it
    * throws, the transaction is marked rollback-only.
    * <p>
    * Bug #77879, an explicit cache-entry lock followed by a write of the same key must not be
    * used instead: if the locking node fails while the write commits, a surviving backup can
    * wait forever for the removed lock, and every later partition map exchange hangs.
    *
    * @param timeout the transaction timeout, which also bounds waiting for a lock.
    * @param unit    the unit of the timeout.
    * @param action  the action to run.
    *
    * @return the result of the action.
    *
    * @throws E                               if the action throws it, after rolling back.
    * @throws DistributedTransactionException if the transaction timed out, deadlocked, was
    *                                         rolled back by the cluster or lost a node it locked
    *                                         keys on. Nothing was committed, unless it failed
    *                                         while committing (see the exception).
    */
   <T, E extends Exception> T runInTransaction(long timeout, TimeUnit unit,
                                                TransactionalAction<T, E> action) throws E;

   /**
    * Gets a stub for a cluster singleton service. If the service is not deployed, it will be. This
    * method leaks Ignite implementation details because trying to wrap it would require too many
    * levels of reflection and implementation would be a burden.
    *
    * @param serviceName the name of the service.
    * @param type        the class of the service implementation.
    * @param init        a supplier that creates a new instance of the service if it needs to be
    *                    deployed.
    *
    * @return the service stub.
    *
    * @param <T> the type of the service implementation.
    */
   <T extends Service> T getSingletonService(String serviceName, Class<T> type, Supplier<T> init);

   /**
    * Undeploys a cluster singleton service.
    *
    * @param serviceName the name of the service.
    */
   void undeploySingletonService(String serviceName);

   void setClosed(boolean closed);

}
