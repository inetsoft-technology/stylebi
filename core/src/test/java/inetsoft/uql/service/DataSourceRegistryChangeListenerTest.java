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
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XDataSource;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.jdbc.ConnectionPoolFactory;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.*;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * A {@link DataSourceChangeListener} is notified exactly once per edit, delete and rename of a
 * data source, in the organization of the writer, and a listener never fails the change.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DataSourceRegistryChangeListenerTest.RegistryConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceRegistryChangeListenerTest {
   @Configuration
   static class RegistryConfig {
      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager, cluster, eventPublisher);
      }

      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         return mock(ConnectionPoolFactory.class);
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) throws Exception {
         // the test config has no jdbc plugin: without a class for the type a stored jdbc data
         // source can't be read back, and so can't be edited, renamed or told apart from a create
         Config config = spy(new Config(plugins));
         doReturn(JDBCDataSource.class.getName()).when(config).getDataSourceClass("jdbc");
         doReturn(JDBCDataSource.class).when(config).getClass(eq("jdbc"), anyString());
         return config;
      }

      @Bean
      public IndexedStorage indexedStorage(BlobStorageManager blobStorageManager) {
         return new BlobIndexedStorage(blobStorageManager);
      }
   }

   /** Records every call as a readable string, in order. */
   static class Recorder implements DataSourceChangeListener {
      final List<String> calls = new ArrayList<>();
      final List<XDataSource> before = new ArrayList<>();
      final List<XDataSource> after = new ArrayList<>();

      @Override
      public void onSaved(String orgId, XDataSource b, XDataSource a) {
         calls.add("saved:" + orgId + ":" + a.getFullName());
         before.add(b);
         after.add(a);
      }

      @Override
      public void onRemoved(String orgId, XDataSource removed, String path) {
         calls.add("removed:" + orgId + ":" + path);
      }

      @Override
      public void onRenamed(String orgId, XDataSource ds, String oldPath, String newPath) {
         calls.add("renamed:" + orgId + ":" + oldPath + ">" + newPath + ":" + ds.getFullName());
      }

      @Override
      public void onMetadataRefreshed(String orgId, String dxName) {
         calls.add("metadata:" + orgId + ":" + dxName);
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(principal());
      registry = spy(new DataSourceRegistry(indexedStorage, config, cluster));
      registry.init();
      recorder = new Recorder();
      DataSourceChangeListeners.register(recorder);
   }

   @AfterEach
   void tearDown() {
      DataSourceChangeListeners.unregister(recorder);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @Test
   void createThenEditEachFireOnceWithTheStateBeforeAndAfter() {
      registry.setDataSource(jdbc("create84120", "host1"), false);
      assertEquals(List.of("saved:" + ORG + ":create84120"), recorder.calls);
      assertNull(recorder.before.get(0), "a create has no state before");

      recorder.calls.clear();
      registry.setDataSource(jdbc("create84120", "host2"), false);

      assertEquals(List.of("saved:" + ORG + ":create84120"), recorder.calls);
      JDBCDataSource before = (JDBCDataSource) recorder.before.get(recorder.before.size() - 1);
      assertNotNull(before, "an edit hands over the stored state before");
      assertEquals("jdbc:test://host1/db", before.getURL());
      assertEquals("jdbc:test://host2/db", ((JDBCDataSource) recorder.after.get(recorder.after.size() - 1)).getURL());
   }

   @Test
   void deleteFiresOnceWithTheRemovedDataSource() {
      registry.setDataSource(jdbc("delete84120", "host1"), false);
      recorder.calls.clear();

      registry.removeDataSource("delete84120");

      assertEquals(List.of("removed:" + ORG + ":delete84120"), recorder.calls);
   }

   @Test
   void deleteOfAMissingDataSourceFiresNothing() {
      registry.removeDataSource("nothing84120");

      assertEquals(List.of(), recorder.calls);
   }

   @Test
   void renameFiresOnceWithBothPathsAndTheNewName() {
      registry.setDataSource(jdbc("old84120", "host1"), false);
      recorder.calls.clear();

      registry.renameDatasource("old84120", "new84120");

      assertEquals(List.of("renamed:" + ORG + ":old84120>new84120:new84120"), recorder.calls);
   }

   @Test
   void aRenameThatMovedButFailedOnAPermissionStillFiresOnce() throws Exception {
      registry.setDataSource(jdbc("perm84120", "host1"), false);
      recorder.calls.clear();
      doThrow(new DataSourceRegistry.MoveEntriesException(
         null, true, new java.io.IOException("permission store down")))
         .when(registry).moveEntries(anyList(), any());

      assertThrows(DataSourceRenameException.class,
                   () -> registry.renameDatasource("perm84120", "perm84120b"));

      assertEquals(List.of("renamed:" + ORG + ":perm84120>perm84120b:perm84120b"),
                   recorder.calls, "the data source moved, so the move is reported");
   }

   @Test
   void aRenameThatMovedNothingFiresNothing() throws Exception {
      registry.setDataSource(jdbc("nomove84120", "host1"), false);
      recorder.calls.clear();
      doThrow(new DataSourceRegistry.MoveEntriesException(
         "nomove84120", false, new java.io.IOException("write failed")))
         .when(registry).moveEntries(anyList(), any());

      assertThrows(DataSourceRenameException.class,
                   () -> registry.renameDatasource("nomove84120", "nomove84120b"));

      assertEquals(List.of(), recorder.calls);
   }

   @Test
   void renameToTheSameNameFiresNothing() {
      registry.setDataSource(jdbc("same84120", "host1"), false);
      recorder.calls.clear();

      registry.renameDatasource("same84120", "same84120");

      assertEquals(List.of(), recorder.calls);
   }

   @Test
   void aThrowingListenerNeverFailsOrBlocksTheChange() {
      DataSourceChangeListener bad = new DataSourceChangeListener() {
         @Override
         public void onSaved(String orgId, XDataSource before, XDataSource after) {
            throw new IllegalStateException("boom");
         }

         @Override
         public void onRemoved(String orgId, XDataSource removed, String path) {
            throw new NoClassDefFoundError("boom");
         }
      };
      DataSourceChangeListeners.register(bad);

      try {
         assertDoesNotThrow(() -> registry.setDataSource(jdbc("bad84120", "host1"), false));
         assertDoesNotThrow(() -> registry.removeDataSource("bad84120"));
      }
      finally {
         DataSourceChangeListeners.unregister(bad);
      }

      // the data source is gone and the listener after the failing one was still called
      assertFalse(registry.containDatasource("bad84120"));
      assertEquals(List.of("saved:" + ORG + ":bad84120", "removed:" + ORG + ":bad84120"),
                   recorder.calls);
   }

   @Test
   void aSaveTheCallerIsNotAllowedToMakeFiresNothing() {
      registry.setDataSource(jdbc("denied84120", "host1"), false);
      recorder.calls.clear();
      // may read, may not change
      doAnswer(inv -> inv.getArgument(2) == ResourceAction.READ)
         .when(registry).checkPermission(any(), anyString(), any());

      assertThrows(java.lang.SecurityException.class,
                   () -> registry.setDataSource(jdbc("denied84120", "host2"), false));
      assertThrows(java.lang.SecurityException.class, () -> registry.removeDataSource("denied84120"));
      assertThrows(java.lang.SecurityException.class,
                   () -> registry.renameDatasource("denied84120", "other84120"));

      assertEquals(List.of(), recorder.calls);
   }

   @Test
   void theStorageRefreshPathFiresNothing() {
      registry.setDataSource(jdbc("refresh84120", "host1"), false);
      recorder.calls.clear();

      registry.clearCache();
      registry.fireModifiedEvent(ORG);

      assertEquals(List.of(), recorder.calls);
   }

   @Test
   void noListenerMeansNoWorkAndNoFailure() {
      DataSourceChangeListeners.unregister(recorder);

      assertFalse(DataSourceChangeListeners.hasListeners());
      assertDoesNotThrow(() -> registry.setDataSource(jdbc("none84120", "host1"), false));
      assertDoesNotThrow(() -> registry.removeDataSource("none84120"));
   }

   @Test
   void registerIsIdempotentAndUnregisterStopsNotifications() {
      DataSourceChangeListeners.register(recorder);
      registry.setDataSource(jdbc("once84120", "host1"), false);
      assertEquals(1, recorder.calls.size(), "registered twice, notified twice");

      DataSourceChangeListeners.unregister(recorder);
      registry.removeDataSource("once84120");
      assertEquals(1, recorder.calls.size());
   }

   @Test
   void metadataRefreshNotifiesWithTheNameOrNullForAll() {
      DataSourceChangeListeners.fireMetadataRefreshed(ORG, "ds84120");
      DataSourceChangeListeners.fireMetadataRefreshed(ORG, null);

      assertEquals(List.of("metadata:" + ORG + ":ds84120", "metadata:" + ORG + ":null"),
                   recorder.calls);
   }

   private static JDBCDataSource jdbc(String name, String host) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName(name);
      ds.setURL("jdbc:test://" + host + "/db");
      return ds;
   }

   private static Principal principal() {
      return new SRPrincipal(new IdentityID("admin", ORG), new IdentityID[0], new String[0], ORG,
                             0L);
   }

   private static final String ORG = "org84120";
   @Autowired Cluster cluster;
   @Autowired IndexedStorage indexedStorage;
   @Autowired Config config;
   private DataSourceRegistry registry;
   private Recorder recorder;
   private Principal savedPrincipal;
}
