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
package inetsoft.storage;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedLong;
import inetsoft.sree.security.OrgIdChangeGuard;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.util.*;
import inetsoft.util.config.InetsoftConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;

/**
 * {@code BlobStorage} is an interface for classes that handle storage of blob data.
 *
 * @param <T> the extended metadata type.
 */
public abstract class BlobStorage<T extends Serializable> implements AutoCloseable {
   /**
    * Creates a new instance of {@code BlobStorage}.
    *
    * @param id      the unique identifier of the blob storage.
    * @param storage the key-value store for the blob metadata.
    */
   protected BlobStorage(String id, KeyValueStorage<Blob<T>> storage, Cluster cluster) {
      Objects.requireNonNull(id, "The store identifier cannot be null");
      this.id = id;
      Objects.requireNonNull(storage, "The metadata storage cannot be null");
      this.storage = storage;
      this.cluster = cluster;
      this.lastModified = cluster.getLong("inetsoft.storage.blob.ts." + id);
      String host = cluster.getLocalMember();
      int index = host.lastIndexOf(':');
      this.lockHost = index < 0 ? host : host.substring(0, index);
      storage.addListener(listener);
   }

   /**
    * Determines if a blob at the specified path exists.
    *
    * @param path the path to the blob.
    *
    * @return {@code true} if the blob exists or {@code false} if it does not.
    */
   public final boolean exists(String path) {
      return storage.contains(path);
   }

   /**
    * Determines if the specified path is a directory.
    *
    * @param path the path to check.
    *
    * @return {@code true} if the specified path is a directory or {@code false} if it is not.
    */
   public final boolean isDirectory(String path) {
      Blob<T> blob = storage.get(path);
      return blob != null && blob.getDigest() == null;
   }

   /**
    * Gets the length of the blob.
    *
    * @param path the path to the blob.
    *
    * @return the length in bytes.
    *
    * @throws FileNotFoundException if no blob exists at the specified path.
    */
   public final long getLength(String path) throws FileNotFoundException {
      return getBlob(path).getLength();
   }

   /**
    * Gets the date and time at which the blob was last modified.
    *
    * @param path the path to the blob.
    *
    * @return the last modified time.
    *
    * @throws FileNotFoundException if no blob exists at the specified path.
    */
   public final Instant getLastModified(String path) throws FileNotFoundException {
      return getBlob(path).getLastModified();
   }

   /**
    * Gets the digest of the content of the blob, the lower-case hexadecimal MD5 hash of its bytes.
    * Two commits of different content never share it, whenever they were made.
    *
    * @param path the path to the blob.
    *
    * @return the digest or {@code null} if the blob is a directory.
    *
    * @throws FileNotFoundException if no blob exists at the specified path.
    */
   public final String getDigest(String path) throws FileNotFoundException {
      return getBlob(path).getDigest();
   }

   /**
    * Gets the date and time at which the storage was last modified.
    *
    * @return the last modified time.
    */
   public final Instant getLastModified() {
      return Instant.ofEpochMilli(lastModified.get());
   }

   /**
    * Gets the extended metadata for a blob.
    *
    * @param path the path to the blob.
    *
    * @return the metadata or {@code null} if there is none.
    *
    * @throws FileNotFoundException if no blob exists at the specified path.
    */
   public final T getMetadata(String path) throws FileNotFoundException {
      return getBlob(path).getMetadata();
   }

   /**
    * Opens an input stream to the blob at the specified path.
    *
    * @param path the path to the blob.
    *
    * @return an input stream.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final InputStream getInputStream(String path) throws IOException {
      BlobLock lock;

      try {
         lock = lock(path, true);
      }
      catch(Exception e) {
         throw new IOException("Failed to acquire lock for " + path + " in " + id, e);
      }

      InputStream input;

      try {
         Blob<T> blob = getBlob(path);

         if(blob.getDigest() == null) {
            throw new IOException("Cannot open input stream for directory blob: " + path);
         }

         // Bug #83863, a concurrent replace may remove the file of the old digest after the
         // blob was read, so retry with the new blob if the digest has changed
         for(int attempt = 1;; attempt++) {
            try {
               input = getInputStream(blob);
               break;
            }
            catch(NoSuchFileException e) {
               blob = reloadAfterMissingFile(path, blob, attempt, e);
            }
         }
      }
      catch(IOException e) {
         lock.unlock();
         throw e;
      }

      return new LockInputStream(input, lock);
   }

   /**
    * Opens an input stream to a blob.
    *
    * @param blob the blob.
    *
    * @return an input stream.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract InputStream getInputStream(Blob<T> blob) throws IOException;

   /**
    * Opens a read-only channel to a blob.
    *
    * @param path the path to the blob.
    *
    * @return a channel.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final BlobChannel getReadChannel(String path) throws IOException {
      BlobLock lock;

      try {
         lock = lock(path, true);
      }
      catch(Exception e) {
         throw new IOException("Failed to acquire lock for " + path + " in " + id, e);
      }

      BlobChannel channel;

      try {
         Blob<T> blob = getBlob(path);

         if(blob.getDigest() == null) {
            throw new IOException("Cannot open read channel for directory blob: " + path);
         }

         // Bug #83863, see getInputStream(String)
         for(int attempt = 1;; attempt++) {
            try {
               channel = getReadChannel(blob);
               break;
            }
            catch(NoSuchFileException e) {
               blob = reloadAfterMissingFile(path, blob, attempt, e);
            }
         }
      }
      catch(IOException e) {
         lock.unlock();
         throw e;
      }

      return new LockBlobChannel(channel, lock);
   }

   /**
    * Opens a read-only channel to a blob.
    *
    * @param blob the blob.
    *
    * @return a channel.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract BlobChannel getReadChannel(Blob<T> blob) throws IOException;

   /**
    * Creates a new transaction that can be used to create or modify blobs.
    *
    * @return a transaction.
    */
   public BlobTransaction<T> beginTransaction() {
      return new BlobTransaction<>(this);
   }

   /**
    * Refuses a write to an organization whose id is being changed (Bug #79856). The blob stores
    * of an organization are named {@code <org id>__<name>}, and the data space is one store with
    * the organization's paths in it.
    */
   final void checkWritable(String path) {
      if(DATA_SPACE_ID.equals(id)) {
         OrgIdChangeGuard.checkWritablePath(path);
      }
      else {
         int index = id.indexOf("__");

         if(index > 0) {
            OrgIdChangeGuard.checkWritable(id.substring(0, index));
         }
      }
   }

   /**
    * Copies an existing blob to a temporary file.
    *
    * @param blob the blob to copy.
    *
    * @return the new temporary file.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract Path copyToTemp(Blob<T> blob) throws IOException;

   /**
    * Creates a virtual directory in the blob store.
    *
    * @param path     the path to the directory.
    * @param metadata the extended metadata for the directory or {@code null} if none.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final void createDirectory(String path, T metadata) throws IOException {
      checkWritable(path);
      Blob<T> blob = new Blob<>(path, null, 0L, Instant.now(), metadata);

      try {
         cluster.submit(id, new CreateDirectoryTask<>(id, blob)).get(10L, TimeUnit.SECONDS);
      }
      catch(InterruptedException e) {
         Thread.currentThread().interrupt();
         throw new IOException("Failed to create directory at " + path, e);
      }
      catch(TimeoutException e) {
         LOG.warn("Timeout creating directory at {}, retrying...", path);

         try {
            cluster.submit(id, new CreateDirectoryTask<>(id, blob)).get(10L, TimeUnit.SECONDS);
            LOG.info("Retry succeeded for createDirectory at {}", path);
         }
         catch(InterruptedException retryEx) {
            Thread.currentThread().interrupt();
            IOException ioEx = new IOException("Failed to create directory at " + path, retryEx);
            ioEx.addSuppressed(e);
            throw ioEx;
         }
         catch(ExecutionException retryEx) {
            Throwable cause = retryEx.getCause();
            IOException ioEx = new IOException(
               "Failed to create directory at " + path, cause != null ? cause : retryEx);
            ioEx.addSuppressed(e);
            throw ioEx;
         }
         catch(Exception retryEx) {
            IOException ioEx = new IOException("Failed to create directory at " + path, retryEx);
            ioEx.addSuppressed(e);
            throw ioEx;
         }
      }
      catch(Exception e) {
         throw new IOException("Failed to create directory at " + path, e);
      }
   }

   /**
    * Commits a blob to storage.
    *
    * @param blob     the blob metadata.
    * @param tempFile the temporary file containing the blob data.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract void commit(Blob<T> blob, Path tempFile) throws IOException;

   /**
    * Deletes the blob at the specified path.
    *
    * @param path the path to blob.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final void delete(String path) throws IOException {
      checkWritable(path);
      BlobLock lock;

      try {
         lock = lock(path, false);
      }
      catch(Exception e) {
         throw new IOException("Failed to acquire lock for " + path + " in " + id, e);
      }

      try {
         BlobReference<T> ref =
            cluster.submit(id, new DeleteBlobTask<T>(id, path)).get(10L, TimeUnit.SECONDS);

         if(ref.getBlob() == null) {
            throw new FileNotFoundException(path);
         }

         if(ref.getCount() == 0 && ref.getBlob().getDigest() != null) {
            delete(ref.getBlob());
         }
      }
      catch(InterruptedException | ExecutionException | TimeoutException e) {
         throw new IOException("Failed to delete blob at " + path, e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * Deletes multiple blobs at the specified paths. This is more efficient than calling
    * {@link #delete(String)} in a loop as it performs the deletion in a single cluster operation.
    *
    * <p><b>Note:</b> Unlike {@link #delete(String)}, this method does not acquire per-path write
    * locks. Callers are responsible for ensuring that concurrent reads to the paths being deleted
    * are safe or otherwise coordinated.</p>
    *
    * @param paths the paths to the blobs to delete.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final void deleteAll(Set<String> paths) throws IOException {
      if(paths == null || paths.isEmpty()) {
         return;
      }

      for(String path : paths) {
         checkWritable(path);
      }

      try {
         Set<String> digestsToDelete = cluster.submit(
            id, new DeleteAllBlobTask<T>(id, paths)).get(60L, TimeUnit.SECONDS);

         for(String digest : digestsToDelete) {
            deleteByDigest(digest);
         }
      }
      catch(InterruptedException | ExecutionException | TimeoutException e) {
         throw new IOException("Failed to delete blobs", e);
      }
   }

   /**
    * Renames the blob at the specified path.
    *
    * @param oldPath the current path to the blob.
    * @param newPath the new path to the blob.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final void rename(String oldPath, String newPath) throws IOException {
      checkWritable(oldPath);
      checkWritable(newPath);
      try {
         cluster.submit(id, new RenameBlobTask<>(id, oldPath, newPath)).get(10L, TimeUnit.SECONDS);
      }
      catch(InterruptedException | TimeoutException e) {
         throw new IOException("Failed to rename blob " + oldPath + " to " + newPath, e);
      }
      catch(ExecutionException e) {
         Throwable thrown = e.getCause();

         if(thrown instanceof IOException) {
            throw (IOException) thrown;
         }

         throw new IOException(
            "Failed to rename blob " + oldPath + " to " + newPath, thrown == null ? e : thrown);
      }
   }

   /**
    * Copies the blob at the specified path to a new path.
    *
    * @param oldPath      the path to the source blob.
    * @param newPath      the path to the new blob.
    *
    * @throws IOException if an I/O error occurs.
    */
   public final void copy(String oldPath, String newPath) throws IOException {
      checkWritable(newPath);
      try {
         cluster.submit(id, new CopyBlobTask<>(id, oldPath, newPath)).get(10L, TimeUnit.SECONDS);
      }
      catch(InterruptedException | TimeoutException e) {
         throw new IOException("Failed to copy blob " + oldPath + " to " + newPath, e);
      }
      catch(ExecutionException e) {
         Throwable thrown = e.getCause();

         if(thrown instanceof IOException) {
            throw (IOException) thrown;
         }

         throw new IOException(
            "Failed to copy blob " + oldPath + " to " + newPath, thrown == null ? e : thrown);
      }
   }

   /**
    * Deletes this blob storage
    *
    * @throws Exception if an error occurs.
    */
   public void deleteBlobStorage() throws Exception {
      storage.deleteStore().get(1L, TimeUnit.MINUTES);
      this.close();
   }

   /**
    * Lists the blob paths in the Blob Engine
    *
    * @throws IOException if an I/O error occurs.
    */
   public final String listBlobs()  throws IOException {
      try {
         return (String) cluster.submit(id, new ListBlobsTask(id)).get();
      }
      catch(InterruptedException | ExecutionException e) {
         throw new IOException("Failed to list blob paths", e);
      }
   }

   /**
    * Deletes a blob from storage.
    *
    * @param blob the blob metadata.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract void delete(Blob<T> blob) throws IOException;

   /**
    * Deletes a blob from storage by its digest.
    *
    * @param digest the blob digest.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract void deleteByDigest(String digest) throws IOException;

   /**
    * Gets a stream of the blobs in this store.
    *
    * @return a blob stream.
    */
   public Stream<Blob<T>> stream() {
      return storage.stream().map(KeyValuePair::getValue);
   }

   /**
    * Gets a stream of the paths in this store.
    *
    * @return a path stream.
    */
   public Stream<String> paths() {
      return storage.keys();
   }

   /**
    * Adds a listener that is notified when the store is changed.
    *
    * @param listener the listener to add.
    */
   public void addListener(Listener listener) {
      listeners.add(listener);
   }

   /**
    * Removes a listener from the notification list.
    *
    * @param listener the listener to remove.
    */
   public void removeListener(Listener<T> listener) {
      listeners.remove(listener);
   }

   /**
    * Gets the local filesystem path to a blob.
    *
    * @param blob the blob.
    * @param base the path to the base directory where blobs are stored.
    *
    * @return the path to the blob file.
    *
    * @throws IOException if the blob is not a file.
    */
   protected Path getPath(Blob<T> blob, Path base) throws IOException {
      if(blob.getDigest() == null) {
         throw new IOException("The blob at " + blob.getPath() + " is a directory");
      }

      String dir = blob.getDigest().substring(0, 2);
      String name = blob.getDigest().substring(2);
      return base.resolve(dir).resolve(name);
   }

   /**
    * Creates a temporary file. It is important that temporary files be created on the same drive or
    * disk partition as the local storage directory to ensure that atomic move/renames are possible
    * without having to copy the file.
    *
    * @param prefix the prefix for the file name.
    * @param suffix the suffix for the file name.
    *
    * @return a new temporary file.
    *
    * @throws IOException if an I/O error occurs.
    */
   protected abstract Path createTempFile(String prefix, String suffix) throws IOException;

   /**
    * Gets the metadata storage.
    *
    * @return the storage.
    */
   protected final KeyValueStorage<Blob<T>> getStorage() {
      return storage;
   }

   /**
    * Puts a blob into the backing key-value storage.
    *
    * @param blob the blob to add.
    *
    * @return a reference to the replaced blob.
    *
    * @throws Exception if the blob could not be added.
    */
   protected final BlobReference<T> putBlob(Blob<T> blob) throws Exception {
      return cluster.submit(id, new PutBlobTask<>(id, blob)).get(60L, TimeUnit.SECONDS);
   }

   /**
    * Acquires a lock on a blob.
    *
    * @param path     the path to the blob.
    * @param readOnly {@code true} for a read lock or {@code false} for a write lock.
    *
    * @return the lock.
    *
    * @throws Exception if the lock could not be acquired.
    */
   protected final BlobLock lock(String path, boolean readOnly) throws Exception {
      String lockName = lockHost + ":" + id + ":" + path;

      if(readOnly) {
         cluster.lockRead(lockName);
      }
      else {
         cluster.lockWrite(lockName);
      }

      return new BlobLock(cluster, lockName, readOnly);
   }

   public final void destroyPathLock(String path) {
      try {
         cluster.destroyLock("write." + lockHost + ":" + id + ":" + path);
      }
      catch(Exception e) {
         LOG.warn("Failed to destroy lock for path: {}", path, e);
      }
   }

   protected final Cluster getCluster() {
      return cluster;
   }

   protected final String getId() {
      return id;
   }

   @Override
   public void close() throws Exception {
      eventExecutor.shutdown();
      // the events already queued still run after the shutdown, on the event thread, and are not
      // waited for here. The executor is kept until they have run, see awaitClosedEventExecutors()
      CLOSED_EVENT_EXECUTORS.removeIf(ThreadPoolExecutor::isTerminated);

      if(!eventExecutor.isTerminated()) {
         CLOSED_EVENT_EXECUTORS.add(eventExecutor);
      }

      // Guard against double-close: when KeyValueStorageManager LRU-evicts the inner
      // LocalKeyValueStorage, its close() is already called by the eviction listener.
      // Calling removeListener/close a second time is unsafe (removes a listener that is
      // already gone). Skip both if the inner storage is already closed.
      if(!storage.isClosed()) {
         storage.removeListener(listener);
         storage.close();
      }

      isClosed = true;
   }

   public boolean isClosed() {
      return isClosed || storage.isClosed();
   }

   /**
    * Marks the key-value store of this storage as closed by the shutdown of the node, not by an
    * eviction. Bug #81573, see {@link LocalKeyValueStorage#markShutdown()}.
    */
   void markShutdown() {
      if(storage instanceof LocalKeyValueStorage<?> local) {
         local.markShutdown();
      }
   }

   /**
    * Waits until the event executors of the closed blob storages have run the events that were
    * queued when they were closed. Tests call it through {@code BlobStorageTestSupport} at a
    * Spring context boundary, so that a closed context's listeners cannot look up beans in the
    * next context. Production code never calls it.
    *
    * @param timeout the maximum time to wait for all the executors.
    * @param unit    the unit of the timeout.
    *
    * @return {@code true} if all the executors terminated, or {@code false} if the timeout
    *         elapsed first. The executors are no longer waited for after a timeout.
    */
   static boolean awaitClosedEventExecutors(long timeout, TimeUnit unit)
      throws InterruptedException
   {
      return awaitClosedEventExecutors(timeout, unit, null);
   }

   /**
    * Bug #79131. Same as {@link #awaitClosedEventExecutors(long, TimeUnit)}, and gives a stuck
    * executor a worker. A submit that races {@code shutdown()} can leave a shut-down executor with
    * queued events and no worker (the submitter reserved the worker slot, the other submit queued
    * without adding a worker, then {@code shutdown()} landed and the slot was released), which
    * would never terminate. {@code prestartCoreThread()} starts the worker that drains the queue,
    * and is repeated every slice because the slot may be reserved at that moment.
    *
    * @param stuck receives the {@code toString()} of the executors that did not terminate, may
    *              be {@code null}.
    */
   static boolean awaitClosedEventExecutors(long timeout, TimeUnit unit, StringBuilder stuck)
      throws InterruptedException
   {
      long deadline = System.nanoTime() + unit.toNanos(timeout);
      long slice = TimeUnit.MILLISECONDS.toNanos(50);

      for(ThreadPoolExecutor executor : CLOSED_EVENT_EXECUTORS) {
         boolean terminated;

         do {
            executor.prestartCoreThread();
            long remaining = Math.max(deadline - System.nanoTime(), 0L);
            terminated = executor.awaitTermination(Math.min(remaining, slice),
                                                   TimeUnit.NANOSECONDS);
         }
         while(!terminated && System.nanoTime() < deadline);

         if(!terminated) {
            if(stuck != null) {
               stuck.append(executor);
            }

            CLOSED_EVENT_EXECUTORS.clear();
            return false;
         }

         CLOSED_EVENT_EXECUTORS.remove(executor);
      }

      return true;
   }

   private static ThreadPoolExecutor createEventExecutor() {
      ThreadPoolExecutor executor = new ThreadPoolExecutor(
         1, 1, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
         r -> new GroupedThread(r, "BlobStorageEvent"));
      executor.allowCoreThreadTimeOut(true);
      return executor;
   }

   /**
    * Checks if the initial load of the metadata storage completed. A storage whose initial load
    * failed is readable, but it is empty rather than known to be empty.
    *
    * @return {@code true} if the metadata storage is loaded.
    *
    * @see KeyValueStorage#isLoaded()
    */
   public boolean isLoaded() {
      return storage.isLoaded();
   }

   /**
    * Submits the initial load of the metadata storage again if it did not complete, and waits
    * for it.
    *
    * @return {@code true} if the metadata storage is loaded.
    *
    * @see KeyValueStorage#retryLoad()
    */
   public boolean retryLoad() {
      return storage.retryLoad();
   }

   public static <T extends Serializable> BlobStorage<T> createBlobStorage(String id,
                                                                           boolean preload,
                                                                           BlobCache blobCache,
                                                                           KeyValueStorageManager keyValueStorageManager,
                                                                           Cluster cluster)
      throws IOException
   {
      KeyValueStorage<Blob<T>> storage = keyValueStorageManager.getStorage(id, new LoadBlobsTask<>(id));
      InetsoftConfig config = InetsoftConfig.getInstance();
      String type = config.getBlob().getType();

      if(type == null || type.equals("local")) {
         Path base = Paths.get(config.getBlob().getFilesystem().getDirectory());
         return new LocalBlobStorage<>(id, base, storage, cluster);
      }

      Path cacheDir = Paths.get(config.getBlob().getCacheDirectory());
      return new CachedBlobStorage<>(id, cacheDir, storage, blobCache, cluster, preload);
   }

   /**
    * Re-reads the blob after the file of its digest was not found. The file is removed without
    * holding the path lock when a concurrent write replaces the blob, so the file is only
    * considered missing if the blob still has the same digest.
    *
    * @param path    the path to the blob.
    * @param blob    the blob whose file was not found.
    * @param attempt the number of the attempt that failed.
    * @param error   the exception to rethrow if the blob did not change.
    *
    * @return the blob that replaced the specified blob.
    *
    * @throws IOException if the blob did not change or no more attempts are allowed.
    */
   private Blob<T> reloadAfterMissingFile(String path, Blob<T> blob, int attempt,
                                          NoSuchFileException error) throws IOException
   {
      Blob<T> latest = getBlob(path);

      if(attempt >= MAX_READ_ATTEMPTS || latest.getDigest() == null ||
         Objects.equals(latest.getDigest(), blob.getDigest()))
      {
         throw error;
      }

      return latest;
   }

   private Blob<T> getBlob(String path) throws FileNotFoundException {
      Blob<T> blob = storage.get(path);

      if(blob == null) {
         throw new FileNotFoundException(path);
      }

      return blob;
   }

   private static final int MAX_READ_ATTEMPTS = 3;
   private final String id;
   private final KeyValueStorage<Blob<T>> storage;
   private final Cluster cluster;
   private final DistributedLong lastModified;
   private final Set<Listener<T>> listeners =
      new ConcurrentSkipListSet<>(Comparator.comparing(Listener::hashCode));
   private final String lockHost;
   private volatile boolean isClosed = false;
   // a ThreadPoolExecutor, not Executors.newSingleThreadExecutor(), so that a test barrier can
   // call prestartCoreThread() (bug #79131). The core thread is not kept alive when idle, which
   // also lets a storage that is never closed release its thread once it is unreachable (the
   // newSingleThreadExecutor wrapper shut the pool down from a cleaner).
   private final ThreadPoolExecutor eventExecutor = createEventExecutor();
   // the event executors of the closed storages that may still be running queued events
   private static final Set<ThreadPoolExecutor> CLOSED_EVENT_EXECUTORS =
      ConcurrentHashMap.newKeySet();
   private static final String DATA_SPACE_ID = "dataSpace";
   private static final Logger LOG = LoggerFactory.getLogger(BlobStorage.class);

   private final KeyValueStorage.Listener<Blob<T>> listener = new KeyValueStorage.Listener<>() {
      @Override
      public void entryAdded(KeyValueStorage.Event<Blob<T>> kvEvent) {
         Event<T> event = new Event<>(this, kvEvent.getOldValue()
            , kvEvent.getNewValue(), kvEvent.getMapName());
         eventExecutor.submit(() -> fireBlobAdded(event));
      }

      private void fireBlobAdded(Event<T> event) {
         for(Listener<T> listener : listeners) {
            listener.blobAdded(event);
         }
      }

      @Override
      public void entryUpdated(KeyValueStorage.Event<Blob<T>> kvEvent) {
         Event<T> event = new Event<>(this, kvEvent.getOldValue()
            , kvEvent.getNewValue(), kvEvent.getMapName());
         eventExecutor.submit(() -> fireBlobUpdated(event));
      }

      private void fireBlobUpdated(Event<T> event) {
         for(Listener<T> listener : listeners) {
            listener.blobUpdated(event);
         }
      }

      @Override
      public void entryRemoved(KeyValueStorage.Event<Blob<T>> kvEvent) {
         Event<T> event = new Event<>(this, kvEvent.getOldValue()
            , kvEvent.getNewValue(), kvEvent.getMapName());
         eventExecutor.submit(() -> fireBlobRemoved(event));
      }

      private void fireBlobRemoved(Event<T> event) {
         for(Listener<T> listener : listeners) {
            listener.blobRemoved(event);
         }
      }
   };

   /**
    * {@code Event} signals that blob has changed in a store.
    *
    * @param <T> the extended metadata type.
    */
   public static final class Event<T extends Serializable> extends EventObject {
      /**
       * Creates a new instance of {@code Event}.
       *
       * @param source   the source of the event.
       * @param oldValue the old blob, if any.
       * @param newValue the new blob, if any.
       */
      Event(Object source, Blob<T> oldValue, Blob<T> newValue, String mapName) {
         super(source);
         this.oldValue = oldValue;
         this.newValue = newValue;
         this.mapName = mapName;
      }

      /**
       * Gets the old value of the entry.
       *
       * @return the old value or {@code null} if none.
       */
      public Blob<T> getOldValue() {
         return oldValue;
      }

      /**
       * Gets the new value of the entry.
       *
       * @return the new value or {@code null} if none.
       */
      public Blob<T> getNewValue() {
         return newValue;
      }

      public String getMapName() {
         return mapName;
      }

      @Override
      public String toString() {
         return "Event{" +
            ", oldValue=" + oldValue +
            ", newValue=" + newValue +
            ", mapName=" + mapName +
            "} " + super.toString();
      }

      private final Blob<T> oldValue;
      private final Blob<T> newValue;
      private final String mapName;
   }

   /**
    * {@code Listener} is an interface for classes that are notified when a blob store is modified.
    *
    * @param <T> the extended metadata type.
    */
   public interface Listener<T extends Serializable> extends EventListener {
      /**
       * Called when a new blob is added to the store.
       *
       * @param event the event object.
       */
      void blobAdded(Event<T> event);

      /**
       * Called when an existing blob is updated in the store.
       *
       * @param event the event object.
       */
      void blobUpdated(Event<T> event);

      /**
       * Called when an existing blob is removed from the store.
       *
       * @param event the event object.
       */
      void blobRemoved(Event<T> event);
   }

   private static final class LoadBlobsTask<T extends Serializable> extends LoadKeyValueTask<Blob<T>> {
      public LoadBlobsTask(String id) {
         super(id);
      }

      @Override
      protected void validate(Map<String, Blob<T>> map) throws Exception {
         String orgID = getOrganizationId();

         if(orgID != null) {
            initIndexedStorage(map, orgID);
         }

         Cluster cluster = getCluster();
         DistributedLong ts = cluster.getLong("inetsoft.storage.blob.ts." + getId());
         ts.set(map.values().stream()
                   .map(Blob::getLastModified)
                   .mapToLong(Instant::toEpochMilli)
                   .max()
                   .orElse(0L));
         super.validate(map);
      }

      @Override
      protected boolean isSameValue(Blob<T> current, Blob<T> stored) {
         // the metadata types, e.g. the AssetFolder of a folder blob, may not implement equals(),
         // so Blob.equals() is false for an unchanged blob read again from the store. A write of
         // a blob gives it a new last modified time or digest, so compare those instead
         return Objects.equals(current.getPath(), stored.getPath()) &&
            Objects.equals(current.getDigest(), stored.getDigest()) &&
            current.getLength() == stored.getLength() &&
            Objects.equals(current.getLastModified(), stored.getLastModified());
      }

      @Override
      protected Set<String> getSuppliedKeys() {
         String orgID = getOrganizationId();

         if(orgID == null) {
            return Collections.emptySet();
         }

         Set<String> keys = new HashSet<>();

         for(AssetEntry.Type type : ROOT_FOLDER_TYPES) {
            keys.add(getRootKey(type, orgID));
         }

         return keys;
      }

      private String getOrganizationId() {
         return SUtil.getOrganizationId(
            this.getId(), () -> getServiceBean(SecurityEngine.class));
      }

      private void initIndexedStorage(Map<String, Blob<T>> map, String orgID) {
         for(AssetEntry.Type type : ROOT_FOLDER_TYPES) {
            initializeRoot(type, map, orgID);
         }
      }

      private static String getRootKey(AssetEntry.Type type, String orgID) {
         return new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, type, "/", null, orgID).toIdentifier();
      }

      private void initializeRoot(AssetEntry.Type type, Map<String, Blob<T>> map, String orgID) {
         String key = getRootKey(type, orgID);

         if(!map.containsKey(key)) {
            AssetFolder value = new AssetFolder();
            BlobIndexedStorage.Metadata metadata = new BlobIndexedStorage.Metadata();
            metadata.setClassName(value.getClass().getName());
            metadata.setIdentifier(key);
            metadata.setFolder(value);
            Blob<T> blob = new Blob(key, null, 0L, Instant.now(), metadata);

            map.put(key, blob);
         }
      }

      private static final AssetEntry.Type[] ROOT_FOLDER_TYPES = {
         AssetEntry.Type.REPOSITORY_FOLDER, AssetEntry.Type.FOLDER,
         AssetEntry.Type.SCHEDULE_TASK_FOLDER, AssetEntry.Type.MV_DEF_FOLDER
      };
   }

   protected static final class BlobLock {
      public BlobLock(Cluster cluster, String lockName, boolean readOnly) {
         this.cluster = cluster;
         this.lockName = lockName;
         this.readOnly = readOnly;
      }

      public void unlock() {
         if(readOnly) {
            cluster.unlockRead(lockName);
         }
         else {
            cluster.unlockWrite(lockName);
         }
      }

      private final Cluster cluster;
      private final String lockName;
      private final boolean readOnly;
   }

   private static final class LockInputStream extends FilterInputStream {
      public LockInputStream(InputStream in, BlobLock lock) {
         super(in);
         this.lock = lock;
      }

      @Override
      public void close() throws IOException {
         try {
            super.close();
         }
         finally {
            lock.unlock();
         }
      }

      private final BlobLock lock;
   }

   private static final class LockBlobChannel implements BlobChannel {
      public LockBlobChannel(BlobChannel channel, BlobLock lock) {
         this.channel = channel;
         this.lock = lock;
      }

      @Override
      public ByteBuffer map(long pos, long size) throws IOException {
         return channel.map(pos, size);
      }

      @Override
      public void unmap(ByteBuffer buf) throws IOException {
         channel.unmap(buf);
      }

      @Override
      public int read(ByteBuffer dst) throws IOException {
         return channel.read(dst);
      }

      @Override
      public int write(ByteBuffer src) throws IOException {
         return channel.write(src);
      }

      @Override
      public long position() throws IOException {
         return channel.position();
      }

      @Override
      public SeekableByteChannel position(long newPosition) throws IOException {
         return channel.position(newPosition);
      }

      @Override
      public long size() throws IOException {
         return channel.size();
      }

      @Override
      public SeekableByteChannel truncate(long size) throws IOException {
         return channel.truncate(size);
      }

      @Override
      public boolean isOpen() {
         return channel.isOpen();
      }

      @Override
      public void close() throws IOException {
         try {
            channel.close();
         }
         finally {
            lock.unlock();
         }
      }

      private final BlobChannel channel;
      private final BlobLock lock;
   }

}
