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

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedLong;
import inetsoft.test.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #83863. A concurrent replace removes the file of the old digest without holding the path
 * lock, after a reader has already read the old blob. The reader must retry with the new blob.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class BlobStorageReplaceRaceTest {
   private Cluster mockCluster;
   private KeyValueStorage<Blob<Serializable>> mockStorage;
   private final Blob<Serializable> v1 = blob("digest1");
   private final Blob<Serializable> v2 = blob("digest2");

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() {
      mockCluster = mock(Cluster.class);
      DistributedLong mockLong = mock(DistributedLong.class);
      when(mockCluster.getLong(anyString())).thenReturn(mockLong);
      when(mockCluster.getLocalMember()).thenReturn("localhost:1234");
      mockStorage = mock(KeyValueStorage.class);
   }

   @Test
   void getInputStream_retriesWithTheReplacementBlob() throws Exception {
      try(MockedStatic<Cluster> clusterStatic = Mockito.mockStatic(Cluster.class)) {
         clusterStatic.when(Cluster::getInstance).thenReturn(mockCluster);
         // the reader reads v1, the writer replaces it and deletes the v1 file, the retry reads v2
         when(mockStorage.get("a")).thenReturn(v1, v2);
         RaceStorage storage = new RaceStorage(mockStorage, mockCluster, "digest1");

         try(InputStream input = storage.getInputStream("a")) {
            assertEquals("digest2", new String(input.readAllBytes(), StandardCharsets.UTF_8));
         }

         verify(mockCluster).unlockRead(anyString());
      }
   }

   @Test
   void getReadChannel_retriesWithTheReplacementBlob() throws Exception {
      try(MockedStatic<Cluster> clusterStatic = Mockito.mockStatic(Cluster.class)) {
         clusterStatic.when(Cluster::getInstance).thenReturn(mockCluster);
         when(mockStorage.get("a")).thenReturn(v1, v2);
         RaceStorage storage = new RaceStorage(mockStorage, mockCluster, "digest1");

         try(BlobChannel channel = storage.getReadChannel("a")) {
            assertNotNull(channel);
         }

         assertEquals(Set.of("digest1", "digest2"), storage.opened);
      }
   }

   @Test
   void getInputStream_rethrowsWhenTheDigestIsUnchanged() {
      try(MockedStatic<Cluster> clusterStatic = Mockito.mockStatic(Cluster.class)) {
         clusterStatic.when(Cluster::getInstance).thenReturn(mockCluster);
         when(mockStorage.get("a")).thenReturn(v1);
         RaceStorage storage = new RaceStorage(mockStorage, mockCluster, "digest1");

         assertThrows(NoSuchFileException.class, () -> storage.getInputStream("a"));
         assertEquals(Set.of("digest1"), storage.opened);
         verify(mockCluster).unlockRead(anyString());
      }
   }

   @Test
   void getInputStream_givesUpAfterBoundedAttempts() {
      try(MockedStatic<Cluster> clusterStatic = Mockito.mockStatic(Cluster.class)) {
         clusterStatic.when(Cluster::getInstance).thenReturn(mockCluster);
         // every version is replaced before it can be opened
         when(mockStorage.get("a")).thenReturn(v1, blob("digest2"), blob("digest3"),
                                               blob("digest4"), blob("digest5"));
         RaceStorage storage =
            new RaceStorage(mockStorage, mockCluster, "digest1", "digest2", "digest3",
                            "digest4", "digest5");

         assertThrows(NoSuchFileException.class, () -> storage.getInputStream("a"));
         assertEquals(3, storage.opened.size());
         verify(mockCluster).unlockRead(anyString());
      }
   }

   private static Blob<Serializable> blob(String digest) {
      return new Blob<>("a", digest, 7L, Instant.now(), null);
   }

   /** Blob storage whose files of the given digests were already removed. */
   private static final class RaceStorage extends BlobStorage<Serializable> {
      RaceStorage(KeyValueStorage<Blob<Serializable>> storage, Cluster cluster,
                  String... removed)
      {
         super("test-store", storage, cluster);
         this.removed = Set.of(removed);
      }

      @Override
      protected InputStream getInputStream(Blob<Serializable> blob) throws IOException {
         open(blob);
         return new ByteArrayInputStream(blob.getDigest().getBytes(StandardCharsets.UTF_8));
      }

      @Override
      protected BlobChannel getReadChannel(Blob<Serializable> blob) throws IOException {
         open(blob);
         return mock(BlobChannel.class);
      }

      private void open(Blob<Serializable> blob) throws IOException {
         opened.add(blob.getDigest());

         if(removed.contains(blob.getDigest())) {
            throw new NoSuchFileException(blob.getDigest());
         }
      }

      @Override
      protected Path copyToTemp(Blob<Serializable> blob) {
         throw new UnsupportedOperationException();
      }

      @Override
      protected void commit(Blob<Serializable> blob, Path tempFile) {
         throw new UnsupportedOperationException();
      }

      @Override
      protected void delete(Blob<Serializable> blob) {
         throw new UnsupportedOperationException();
      }

      @Override
      protected void deleteByDigest(String digest) {
         throw new UnsupportedOperationException();
      }

      @Override
      protected Path createTempFile(String prefix, String suffix) {
         throw new UnsupportedOperationException();
      }

      protected boolean isLocal() {
         return false;
      }

      private final Set<String> removed;
      private final Set<String> opened = new HashSet<>();
   }
}
