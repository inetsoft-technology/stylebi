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

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.MockCluster;
import inetsoft.storage.fs.FilesystemBlobEngineFactory;
import inetsoft.test.*;
import inetsoft.util.config.InetsoftConfig;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

/**
 * Bug #84690: a store is exported in bounded batches, each a short task on the singleton thread of
 * the store, instead of by one task that holds the thread, and so queues every write to the store,
 * for the whole export. A pair is read together with its blob data inside one batch task, so a
 * write between two batches can never leave a pair without its blob data in the backup.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ClusterStorageTransferBatchExportTest.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ClusterStorageTransferBatchExportTest {
   @BeforeEach
   void reset() {
      readHook = null;
      cluster = (TrackingCluster) clusterBean;
      cluster.reset();
   }

   @AfterEach
   void clearHook() {
      readHook = null;
   }

   @Test
   void planBatchesLimitsKeysAndBytes() {
      String[] keys = { "a", "b", "c", "d", "e", "f" };
      long[] sizes = { 0, 0, 0, 10, 3, 3 };

      List<String[]> batches = ClusterStorageTransfer.planBatches(keys, sizes, 2, 5);

      // a blob larger than the byte limit is a batch of its own
      assertEquals(
         List.of(List.of("a", "b"), List.of("c"), List.of("d"), List.of("e"), List.of("f")),
         batches.stream().map(List::of).toList());
      assertEquals(List.of(), ClusterStorageTransfer.planBatches(new String[0], new long[0], 2, 5));
   }

   /**
    * A write to the store submitted while the first batch runs is applied before the second batch,
    * so it waits for one batch and not for the whole export.
    */
   @Test
   @Timeout(120)
   void writeDuringExportWaitsForOneBatch() throws Exception {
      String store = "b84690Interleave";
      Map<String, String> digests = putBlobs(store, 4);
      CountDownLatch firstRead = new CountDownLatch(1);
      CountDownLatch proceed = new CountDownLatch(1);
      AtomicInteger reads = new AtomicInteger();
      AtomicInteger writeDone = new AtomicInteger(-1);
      Future<?>[] write = new Future<?>[1];

      readHook = (id, digest) -> {
         if(!store.equals(id)) {
            return;
         }

         int count = reads.incrementAndGet();

         if(count == 1) {
            firstRead.countDown();
            await(proceed);
         }
         else if(count == 3) {
            // the first read of the second batch
            try {
               write[0].get(10, TimeUnit.SECONDS);
               writeDone.set(1);
            }
            catch(TimeoutException e) {
               writeDone.set(0);
            }
            catch(Exception e) {
               throw new RuntimeException(e);
            }
         }
      };

      ExecutorService executor = Executors.newSingleThreadExecutor();

      try {
         Future<JsonNode> export = executor.submit(() -> export(store, 2, 1L << 30));
         assertTrue(firstRead.await(30, TimeUnit.SECONDS));
         write[0] = cluster.submit(store, new PutKeyValueTask<>(store, "late", "value"));
         proceed.countDown();
         JsonNode exported = export.get(60, TimeUnit.SECONDS);

         assertEquals(1, writeDone.get(),
                      "the write was not applied before the second batch of the export");
         assertEquals(digests.keySet(), keys(exported));
      }
      finally {
         proceed.countDown();
         executor.shutdownNow();
      }
   }

   /**
    * A key replaced after the keys were listed is exported with its current blob data, the data of
    * the replaced version is no longer there.
    */
   @Test
   @Timeout(120)
   void replaceDuringExportExportsCurrentVersion() throws Exception {
      String store = "b84690Replace";
      Map<String, String> digests = putBlobs(store, 4);
      AtomicInteger reads = new AtomicInteger();

      readHook = (id, digest) -> {
         if(store.equals(id) && reads.incrementAndGet() == 1) {
            for(Map.Entry<String, String> e : digests.entrySet()) {
               if(!e.getValue().equals(digest)) {
                  String key = e.getKey();
                  replaceBlob(store, key, "replaced-" + key, e.getValue());
               }
            }
         }
      };

      JsonNode exported = export(store, 1, 1L << 30);

      assertEquals(digests.keySet(), keys(exported));
      int replaced = 0;

      for(String key : digests.keySet()) {
         String current = ((Blob<?>) engine.get(store, key)).getDigest();
         assertEquals(current, exported.get(key).get("digest").asText(), key);
         assertTrue(Files.exists(blobFile(current)), "no blob data for " + key);

         if(!current.equals(digests.get(key))) {
            ++replaced;
         }
      }

      assertEquals(3, replaced);
   }

   /**
    * A key deleted after the keys were listed is not exported, and no exported pair is missing its
    * blob data.
    */
   @Test
   @Timeout(120)
   void deleteDuringExportOmitsPairWithoutBlob() throws Exception {
      String store = "b84690Delete";
      Map<String, String> digests = putBlobs(store, 4);
      AtomicInteger reads = new AtomicInteger();
      Set<String> deleted = new HashSet<>();

      readHook = (id, digest) -> {
         if(store.equals(id) && reads.incrementAndGet() == 1) {
            for(Map.Entry<String, String> e : digests.entrySet()) {
               if(!e.getValue().equals(digest)) {
                  deleted.add(e.getKey());
                  engine.remove(store, e.getKey());

                  try {
                     blobEngine.delete(store, e.getValue());
                  }
                  catch(IOException ex) {
                     throw new UncheckedIOException(ex);
                  }
               }
            }
         }
      };

      JsonNode exported = export(store, 1, 1L << 30);

      Set<String> expected = new HashSet<>(digests.keySet());
      expected.removeAll(deleted);
      assertEquals(3, deleted.size());
      assertEquals(expected, keys(exported));

      for(String key : expected) {
         assertTrue(Files.exists(blobFile(exported.get(key).get("digest").asText())));
      }
   }

   /**
    * A store whose blobs fill more than one batch by size is exported completely.
    */
   @Test
   @Timeout(120)
   void batchesSplitByBlobSize() throws Exception {
      String store = "b84690Sized";
      Map<String, String> digests = putBlobs(store, 5);

      // each blob is larger than the limit, so every one is a batch of its own
      JsonNode exported = export(store, 100, 5L);

      assertEquals(digests.keySet(), keys(exported));

      for(String key : digests.keySet()) {
         assertEquals(digests.get(key), exported.get(key).get("digest").asText());
         assertEquals("content-" + key,
                      Files.readString(blobFile(digests.get(key)), StandardCharsets.UTF_8));
      }
   }

   /**
    * When the transfer of a batch fails, the transfer file of that batch is released.
    */
   @Test
   @Timeout(120)
   void failedTransferCancelsTheTransferFile() throws Exception {
      String store = "b84690Cancel";
      putBlobs(store, 3);
      cluster.failGetTransferFileCall(2);

      assertThrows(RuntimeException.class, () -> export(store, 1, 1L << 30));

      assertNotNull(cluster.failedLink, "the second transfer was not attempted");
      assertEquals(List.of(cluster.failedLink), cluster.cancelledLinks);
   }

   private JsonNode export(String store, int maxKeys, long maxBytes) throws Exception {
      ObjectMapper mapper = KeyValueEngine.createObjectMapper();
      StringWriter kv = new StringWriter();
      StringWriter blob = new StringWriter();
      JsonGenerator kvGenerator = mapper.getFactory().createGenerator(kv);
      JsonGenerator blobGenerator = mapper.getFactory().createGenerator(blob);
      kvGenerator.writeStartObject();
      blobGenerator.writeStartObject();

      new ClusterStorageTransfer(maxKeys, maxBytes)
         .exportStore(store, kvGenerator, blobGenerator, blobDir);

      kvGenerator.writeEndObject();
      blobGenerator.writeEndObject();
      kvGenerator.flush();
      blobGenerator.flush();
      return mapper.readTree(blob.toString()).get(store);
   }

   private Map<String, String> putBlobs(String store, int count) throws IOException {
      Map<String, String> digests = new LinkedHashMap<>();

      for(int i = 0; i < count; i++) {
         String key = "key" + i;
         digests.put(key, putBlob(store, key, "content-" + key));
      }

      return digests;
   }

   private String putBlob(String store, String key, String content) throws IOException {
      byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
      String digest = DigestUtils.md5Hex(bytes);
      Path file = Files.createTempFile(tempDir, "blob", ".dat");
      Files.write(file, bytes);
      blobEngine.write(store, digest, file);
      engine.put(store, key, new Blob<>(key, digest, bytes.length, Instant.now(), null));
      return digest;
   }

   private void replaceBlob(String store, String key, String content, String oldDigest) {
      try {
         putBlob(store, key, content);
         blobEngine.delete(store, oldDigest);
      }
      catch(IOException e) {
         throw new UncheckedIOException(e);
      }
   }

   private Path blobFile(String digest) {
      return blobDir.resolve(digest.substring(0, 2)).resolve(digest.substring(2));
   }

   private static Set<String> keys(JsonNode node) {
      Set<String> keys = new HashSet<>();
      node.fieldNames().forEachRemaining(keys::add);
      return keys;
   }

   private static void await(CountDownLatch latch) {
      try {
         assertTrue(latch.await(30, TimeUnit.SECONDS));
      }
      catch(InterruptedException e) {
         Thread.currentThread().interrupt();
         throw new RuntimeException(e);
      }
   }

   @Autowired Cluster clusterBean;
   private TrackingCluster cluster;
   @Autowired KeyValueEngine engine;
   @Autowired BlobEngine blobEngine;

   @TempDir Path tempDir;
   private Path blobDir;

   @BeforeEach
   void createBlobDir() throws IOException {
      blobDir = Files.createDirectories(tempDir.resolve("export-blobs"));
   }

   private static volatile ReadHook readHook;

   private interface ReadHook {
      void onRead(String id, String digest);
   }

   /**
    * A cluster that records the released transfer files and fails one transfer on request.
    */
   static class TrackingCluster extends MockCluster {
      void reset() {
         failCall = -1;
         getCalls.set(0);
         failedLink = null;
         cancelledLinks.clear();
      }

      void failGetTransferFileCall(int call) {
         failCall = call;
      }

      @Override
      public File getTransferFile(String link) {
         if(getCalls.incrementAndGet() == failCall) {
            failedLink = link;
            throw new UncheckedIOException(new IOException("transfer failed"));
         }

         return super.getTransferFile(link);
      }

      @Override
      public void cancelTransferFile(String link) {
         cancelledLinks.add(link);
         super.cancelTransferFile(link);
      }

      private volatile int failCall = -1;
      private final AtomicInteger getCalls = new AtomicInteger();
      volatile String failedLink;
      final List<String> cancelledLinks = new CopyOnWriteArrayList<>();
   }

   @Configuration
   public static class Config {
      @Bean
      public TrackingCluster cluster() {
         return new TrackingCluster();
      }

      @Bean
      public BlobEngine blobEngine(InetsoftConfig config) throws Exception {
         BlobEngine engine = spy(new FilesystemBlobEngineFactory().createEngine(config));

         doAnswer(invocation -> {
            ReadHook hook = readHook;

            if(hook != null) {
               hook.onRead(invocation.getArgument(0), invocation.getArgument(1));
            }

            return invocation.callRealMethod();
         }).when(engine).read(any(), any(), any());

         return engine;
      }
   }
}
