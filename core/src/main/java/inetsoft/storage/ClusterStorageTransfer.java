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
import inetsoft.sree.security.AuthorizationChain;
import inetsoft.sree.security.SecurityEngine;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class ClusterStorageTransfer extends AbstractStorageTransfer {
   public ClusterStorageTransfer() {
      this(MAX_BATCH_KEYS, MAX_BATCH_BYTES);
   }

   /**
    * Creates an instance that exports a store in batches of other sizes than the default.
    */
   ClusterStorageTransfer(int maxBatchKeys, long maxBatchBytes) {
      this.maxBatchKeys = maxBatchKeys;
      this.maxBatchBytes = maxBatchBytes;
   }

   @Override
   protected Stream<String> getKeyValueStoreIds() {
      return KeyValueEngine.getInstance().idStream();
   }

   @Override
   protected void exportStore(String id, JsonGenerator kvGenerator, JsonGenerator blobGenerator,
                              Path blobDir)
   {
      try {
         // The store is exported in bounded batches, each a short task on the singleton thread of
         // the store. One task for the whole store would hold that thread, and so queue every
         // write to the store behind it, for as long as the export lasts.
         ExportKeysTask.Keys keys = Cluster.getInstance().submit(id, new ExportKeysTask(id))
            .get(10L, TimeUnit.MINUTES);
         List<KeyValuePair<?>> pairs = new ArrayList<>();
         boolean isBlob = false;

         for(String[] batch : planBatches(keys.getKeys(), keys.getSizes(), maxBatchKeys,
                                          maxBatchBytes))
         {
            isBlob |= importBatch(id, batch, blobDir, pairs);
         }

         JsonGenerator generator = isBlob ? blobGenerator : kvGenerator;
         generator.writeObjectFieldStart(id);

         for(KeyValuePair<?> pair : pairs) {
            Object value = isBlob ? pair.getValue() : new Wrapper(pair.getValue());
            generator.writeObjectField(pair.getKey(), value);
         }

         generator.writeEndObject();
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to export store " + id, e);
      }
   }

   /**
    * Exports one batch of a store, copies its blob data into the blob directory and adds its
    * pairs to the list.
    *
    * @return {@code true} if the batch contains blobs.
    */
   private boolean importBatch(String id, String[] batch, Path blobDir,
                               List<KeyValuePair<?>> pairs) throws Exception
   {
      Cluster cluster = Cluster.getInstance();
      Future<String> future = cluster.submit(id, new ExportStorageTask(id, batch));
      String link;

      try {
         link = future.get(10L, TimeUnit.MINUTES);
      }
      catch(TimeoutException | InterruptedException e) {
         future.cancel(true);
         throw e;
      }

      File zipFile = null;
      boolean isBlob = false;

      try {
         zipFile = cluster.getTransferFile(link);
      }
      finally {
         if(zipFile == null) {
            // the file was not taken over, release the transfer
            cluster.cancelTransferFile(link);
         }
      }

      try(ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipFile.toPath()))) {
         ZipEntry entry;

         while((entry = zip.getNextEntry()) != null) {
            if(entry.getName().equals("kv.json")) {
               JsonNode kv = objectMapper.readTree(new FilterInputStream(zip) {
                  @Override
                  public void close() {
                     // don't allow the object mapper to close the zip stream
                  }
               });
               isBlob = kv.get("blob").asBoolean();

               for(JsonNode pair : kv.get("pairs")) {
                  pairs.add(objectMapper.convertValue(pair, KeyValuePair.class));
               }
            }
            else if(!entry.isDirectory() && entry.getName().startsWith("blobs/")) {
               Path file = blobDir.resolve(entry.getName().substring(6));

               if(!file.toFile().exists()) {
                  Files.createDirectories(file.getParent());
                  Files.copy(zip, file);
               }
            }
         }
      }
      finally {
         FileUtils.deleteQuietly(zipFile);
      }

      return isBlob;
   }

   /**
    * Splits the keys of a store into the batches that are exported by one task each. A batch ends
    * at the maximum number of keys or when the blob data of its keys would exceed the maximum
    * number of bytes; a key whose blob data is larger than that is a batch of its own, as the
    * data of a blob cannot be split.
    *
    * @param keys     the keys of the store.
    * @param sizes    the length of the blob data of each key, 0 for a value that is not a blob.
    * @param maxKeys  the maximum number of keys in a batch.
    * @param maxBytes the maximum number of bytes of blob data in a batch.
    *
    * @return the batches, in the order of the keys.
    */
   static List<String[]> planBatches(String[] keys, long[] sizes, int maxKeys, long maxBytes) {
      List<String[]> batches = new ArrayList<>();
      List<String> batch = new ArrayList<>();
      long bytes = 0L;

      for(int i = 0; i < keys.length; i++) {
         if(!batch.isEmpty() && (batch.size() >= maxKeys || bytes + sizes[i] > maxBytes)) {
            batches.add(batch.toArray(new String[0]));
            batch.clear();
            bytes = 0L;
         }

         batch.add(keys[i]);
         bytes += sizes[i];
      }

      if(!batch.isEmpty()) {
         batches.add(batch.toArray(new String[0]));
      }

      return batches;
   }

   @Override
   protected void putKeyValue(String id, String key, Object value) {
      try {
         Cluster.getInstance().submit(id, new PutKeyValueTask<>(id, key, (Serializable) value))
            .get(10L, TimeUnit.SECONDS);
      }
      catch(InterruptedException | TimeoutException | ExecutionException e) {
         throw new RuntimeException(e);
      }
   }

   /**
    * The values were put into the live storage, so the global role grants of a backup that was
    * written with the organization "null" are repaired now (Bug #77965). A backup taken from
    * MapDB before the fix has them in this form.
    */
   @Override
   protected void afterImport() {
      try {
         SecurityEngine.getSecurity().getAuthorizationChain()
            .ifPresent(AuthorizationChain::repairGlobalRoleGrants);
      }
      catch(Exception e) {
         LOG.warn("Failed to repair the global role grants of the restored permissions, they " +
                  "are repaired at the next start", e);
      }
   }

   @Override
   protected void saveBlob(String id, String digest, Path file) throws IOException {
      BlobEngine.getInstance().write(id, digest, file);
   }

   @Override
   protected Blob<?> updateRegistryBlob(Blob<?> blob, String id, String key, Path file) throws IOException {
      return blob;
   }



   /**
    * The maximum number of keys that one export task reads.
    */
   static final int MAX_BATCH_KEYS = 100;
   /**
    * The maximum number of bytes of blob data that one export task copies, unless a single blob is
    * larger. This bounds the time a write to the store waits for the export.
    */
   static final long MAX_BATCH_BYTES = 16L * 1024L * 1024L;

   private final int maxBatchKeys;
   private final long maxBatchBytes;
   private final ObjectMapper objectMapper = KeyValueEngine.createObjectMapper();
   private static final Logger LOG = LoggerFactory.getLogger(ClusterStorageTransfer.class);
}
