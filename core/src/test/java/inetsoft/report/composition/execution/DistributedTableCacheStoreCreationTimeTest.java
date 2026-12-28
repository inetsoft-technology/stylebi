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
package inetsoft.report.composition.execution;

import inetsoft.report.TableLens;
import inetsoft.report.composition.execution.DistributedTableCacheStore.Metadata;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.*;
import inetsoft.test.*;
import inetsoft.uql.service.DataSourceRegistry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.*;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85613: the distributed table cache writes its entries long after they were cached, so a
 * read with a touch timestamp has to compare the time the data was cached, not the blob time.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DistributedTableCacheStoreCreationTimeTest {
   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() throws Exception {
      BlobStorage<Metadata> storage = mock(BlobStorage.class);
      when(storage.exists(anyString())).thenReturn(false);
      when(storage.beginTransaction()).thenAnswer(inv -> {
         BlobTransaction<Metadata> tx = mock(BlobTransaction.class);
         when(tx.newStream(anyString(), any())).thenReturn(blob);
         return tx;
      });
      when(storage.getLastModified(anyString())).thenReturn(Instant.ofEpochMilli(FLUSHED));
      when(storage.getInputStream(anyString()))
         .thenAnswer(inv -> new ByteArrayInputStream(blob.toByteArray()));
      BlobStorageManager manager = mock(BlobStorageManager.class);
      when(manager.<Metadata>getStorage(anyString(), anyBoolean())).thenReturn(storage);

      Cluster cluster = mock(Cluster.class, Mockito.RETURNS_DEEP_STUBS);
      when(cluster.getId()).thenReturn("c1");
      when(cluster.getServerClusterNodes()).thenReturn(Set.of("n1", "n2"));

      local = mock(AssetDataCache.class);
      ObjectProvider<AssetDataCache> provider = mock(ObjectProvider.class);
      when(provider.getObject()).thenReturn(local);
      store = new DistributedTableCacheStore(cluster, manager, provider);

      key = mock(DataKey.class);
      when(key.getValue()).thenReturn("table");
   }

   @Test
   void dataCachedBeforeTheTouchTimeIsRejectedThoughFlushedAfterIt() throws Exception {
      flush(1000);

      assertNull(store.get(key, 2000));
      AssetDataCache.CachedTable table = store.get(key, 1000);
      assertEquals(1000, table.created());
      assertEquals(1, table.lens().getObject(1, 0));
      assertEquals(1000, store.get(key, -1).created());
   }

   @Test
   void aBlobWithoutCreationTimeUsesItsOwnTime() throws Exception {
      try(ObjectOutputStream out = new ObjectOutputStream(new GZIPOutputStream(blob))) {
         out.writeObject(lens());
      }

      assertEquals(FLUSHED, store.get(key, 2000).created());
      assertNull(store.get(key, FLUSHED + 1));
   }

   @Test
   @SuppressWarnings("unchecked")
   void aLoadedEntryKeepsItsCreationTime() throws Exception {
      DistributedTableCacheStore remote = mock(DistributedTableCacheStore.class);
      when(remote.exists(key)).thenReturn(true);
      when(remote.get(key, -1)).thenReturn(new AssetDataCache.CachedTable(lens(), 1000));
      ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
      when(provider.getObject()).thenReturn(remote);
      AssetDataCache cache = new AssetDataCache(mock(DataSourceRegistry.class), provider);

      assertNotNull(cache.getOrMarkExecutingOrWait(key, -1));
      assertNotNull(cache.get(key, 1000));
      assertNull(cache.get(key, 2000));
   }

   @Test
   @SuppressWarnings("unchecked")
   void localEntriesCarryTheTimeTheyWereCached() throws Exception {
      AssetDataCache cache = new AssetDataCache(
         mock(DataSourceRegistry.class), mock(ObjectProvider.class));
      long before = System.currentTimeMillis();
      // the cache holds TableFilter2 and hands out clones of it
      TableFilter2 table = mock(TableFilter2.class);
      when(table.clone()).thenReturn(table);
      cache.put(key, table, -1L);
      long after = System.currentTimeMillis();
      // without a dependence record the cache treats the entry as invalid
      Field field = AssetDataCache.class.getDeclaredField("dependenceMap");
      field.setAccessible(true);
      ((Map<DataKey, String>) field.get(cache)).put(key, "source");
      Thread.sleep(50);

      long created = cache.getLocalEntries().get(key).created();

      assertTrue(created >= before && created <= after, created + " not in " + before + ".." + after);
   }

   private void flush(long created) {
      Map<DataKey, AssetDataCache.CachedTable> entries =
         Map.of(key, new AssetDataCache.CachedTable(lens(), created));
      when(local.getLocalEntries()).thenReturn(entries);
      store.flushLocalCache();
      assertTrue(blob.size() > 0, "the entry was written");
   }

   private static TableLens lens() {
      return new DefaultTableLens(new Object[][] { { "a" }, { 1 } });
   }

   private static final long FLUSHED = 5000;
   private final ByteArrayOutputStream blob = new ByteArrayOutputStream();
   private DistributedTableCacheStore store;
   private AssetDataCache local;
   private DataKey key;
}
