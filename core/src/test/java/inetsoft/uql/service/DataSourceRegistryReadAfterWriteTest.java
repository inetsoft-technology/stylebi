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
package inetsoft.uql.service;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.DataSourceFolder;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.Config;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85089: a read right after a save or a removal could return the object as it was before,
 * because the registry relied on its own cluster message to drop the cached object.
 *
 * <p>The registry under test never runs {@code setListeners()}, so no cluster message or storage
 * event reaches it, as if they had not arrived yet. The first save is made without an event, which
 * sets the registry timestamp, so the cached object stays on the fast path no matter how coarse
 * the system clock is.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DataSourceRegistryReadAfterWriteTest.RegistryConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceRegistryReadAfterWriteTest {
   @Configuration
   static class RegistryConfig {
      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager, cluster, eventPublisher);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public IndexedStorage indexedStorage(BlobStorageManager blobStorageManager) {
         return new BlobIndexedStorage(blobStorageManager);
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(
         new SRPrincipal(new IdentityID("admin", ORG), new IdentityID[0], new String[0], ORG, 0L));
      registry = new DataSourceRegistry(indexedStorage, config, cluster);
      registry.init();
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @Test
   void readAfterSaveReturnsTheSavedObject() {
      AssetEntry entry = cacheFolder("saved", "before");

      registry.setObjectOrThrow(entry, folder("saved", "after"), true);

      assertEquals("after", createdBy(entry));
   }

   @Test
   void readAfterRemoveObjectReturnsNothing() {
      AssetEntry entry = cacheFolder("removed", "before");

      registry.removeObject(entry);

      assertNull(registry.getObject(entry, false));
   }

   @Test
   void readAfterRemoveObjectsReturnsNothing() {
      AssetEntry first = cacheFolder("removedFirst", "before");
      AssetEntry second = cacheFolder("removedSecond", "before");

      registry.removeObjects(new AssetEntry[] { first, second });

      assertNull(registry.getObject(first, false));
      assertNull(registry.getObject(second, false));
   }

   /**
    * Saves a folder and reads it, so that it is in the registry cache.
    */
   private AssetEntry cacheFolder(String name, String user) {
      AssetEntry entry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE_FOLDER, name, null, ORG);
      // without an event the save sets the registry timestamp of the organization
      registry.setObjectOrThrow(entry, folder(name, user), false);
      assertEquals(user, createdBy(entry), "setup: the folder is read and cached");
      return entry;
   }

   private String createdBy(AssetEntry entry) {
      return ((DataSourceFolder) registry.getObject(entry, false)).getCreatedUsername();
   }

   private static DataSourceFolder folder(String name, String user) {
      return new DataSourceFolder(name, LocalDateTime.now(), user);
   }

   private static final String ORG = "org85089";

   @Autowired Cluster cluster;
   @Autowired Config config;
   @Autowired IndexedStorage indexedStorage;
   private DataSourceRegistry registry;
   private Principal savedPrincipal;
}
