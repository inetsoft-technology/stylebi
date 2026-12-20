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
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.SingletonCallableTask;
import inetsoft.util.FileSystemService;
import org.apache.commons.io.IOUtils;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * {@code ExportStorageTask} is a cluster singleton task that exports a bounded batch of the pairs
 * of a key-value or blob store, together with the blob data of each pair. A store is exported as
 * a sequence of these tasks (the keys come from {@link ExportKeysTask}) instead of one task, so
 * the writes to the store, which are queued on the same singleton thread, wait for one batch at
 * most. The current value of each key and the blob data it references are read within the same
 * task, so no write to the store can remove the data of a pair between reading the pair and its
 * blob.
 */
public class ExportStorageTask implements SingletonCallableTask<String> {
   /**
    * Creates a new instance of {@code ExportStorageTask}.
    *
    * @param id   the unique identifier of the store.
    * @param keys the keys of the pairs to export.
    */
   public ExportStorageTask(String id, String[] keys) {
      this.id = id;
      this.keys = keys;
   }

   @Override
   public String call() throws Exception {
      File tempFile = FileSystemService.getInstance()
         .getCacheTempFile("storage-transfer", ".zip");

      try {
         try(ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tempFile.toPath()))) {
            // the final backup archive is compressed outside of the singleton thread, compressing
            // here only lengthens the time the writes to the store have to wait
            zip.setLevel(Deflater.NO_COMPRESSION);
            exportStore(zip);
         }
      }
      catch(Exception | Error e) {
         Files.deleteIfExists(tempFile.toPath());
         throw e;
      }

      return KeyValueTask.getServiceBean(Cluster.class).addTransferFile(tempFile);
   }

   private void exportStore(ZipOutputStream zip) throws IOException {
      ObjectMapper objectMapper = KeyValueEngine.createObjectMapper();
      ByteArrayOutputStream buffer = new ByteArrayOutputStream();
      JsonGenerator generator = objectMapper.getFactory().createGenerator(buffer);
      generator.writeStartObject();
      generator.writeArrayFieldStart("pairs");

      Set<String> created = new HashSet<>();
      KeyValueEngine engine = KeyValueTask.getServiceBean(KeyValueEngine.class);

      for(String key : keys) {
         try {
            // Do not back up the plugins, initialization will install/upgrade plugins
            if(id.equals("plugins")) {
               continue;
            }

            Object value = engine.get(id, key);

            // the key was removed after the keys of the store were listed
            if(value != null) {
               exportPair(new KeyValuePair<>(key, value), generator, zip, created);
            }
         }
         catch(RuntimeException e) {
            LoggerFactory.getLogger(ExportStorageTask.class).error(e.getMessage(), e);
         }
      }

      generator.writeEndArray();
      generator.writeBooleanField("blob", !created.isEmpty());
      generator.writeEndObject();
      generator.flush();

      ZipEntry entry = new ZipEntry("kv.json");
      zip.putNextEntry(entry);
      IOUtils.copy(new ByteArrayInputStream(buffer.toByteArray()), zip);
      zip.closeEntry();
   }

   private void exportPair(KeyValuePair<?> pair, JsonGenerator generator, ZipOutputStream zip,
                           Set<String> created)
   {
      try {
         if(pair.getValue() instanceof Blob) {
            Blob<?> blob = (Blob<?>) pair.getValue();
            String digest = blob.getDigest();

            if(digest != null) {
               String path = "blobs/" + digest.substring(0, 2) + "/" + digest.substring(2);

               if(!created.contains(path)) {
                  // Download blob data first, before writing anything to JSON or zip.
                  // This avoids orphaned metadata entries when the blob no longer exists.
                  Path temp = Files.createTempFile("storage-export", ".dat");

                  try {
                     KeyValueTask.getServiceBean(BlobEngine.class).read(id, digest, temp);
                  }
                  catch(IOException e) {
                     Files.deleteIfExists(temp);
                     LoggerFactory.getLogger(ExportStorageTask.class)
                        .warn("Skipping blob '{}' in store '{}': {}",
                              pair.getKey(), id, e.getMessage());
                     return;
                  }

                  generator.writeObject(pair);
                  addBlobDirEntries(zip, created, digest);
                  created.add(path);
                  ZipEntry entry = new ZipEntry(path);
                  zip.putNextEntry(entry);

                  try {
                     Files.copy(temp, zip);
                     zip.closeEntry();
                  }
                  finally {
                     Files.delete(temp);
                  }

                  return;
               }
            }

            // Blob with null digest, or blob data already in zip for this digest
            addBlobDirEntries(zip, created, null);
            generator.writeObject(pair);
         }
         else {
            generator.writeObject(pair);
         }
      }
      catch(IOException e) {
         throw new UncheckedIOException(e);
      }
   }

   private void addBlobDirEntries(ZipOutputStream zip, Set<String> created, String digest)
      throws IOException
   {
      if(!created.contains("blobs/")) {
         created.add("blobs/");
         zip.putNextEntry(new ZipEntry("blobs/"));
         zip.closeEntry();
      }

      if(digest != null) {
         String dir = "blobs/" + digest.substring(0, 2) + "/";

         if(!created.contains(dir)) {
            created.add(dir);
            zip.putNextEntry(new ZipEntry(dir));
            zip.closeEntry();
         }
      }
   }

   private final String id;
   private final String[] keys;
}
