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
package inetsoft.web.portal.data;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.TransactionalAction;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.DataSourceFolder;
import inetsoft.uql.XDataSourceWrapper;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.XPartition;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.util.*;
import inetsoft.uql.util.Drivers;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.portal.controller.database.*;
import inetsoft.web.portal.model.database.PhysicalModelDefinition;
import inetsoft.web.portal.model.database.VPMDefinition;
import inetsoft.web.portal.service.database.PhysicalGraphService;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.cache.Cache;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86082: a saved data source or model must not be undone by a read that ran during the save.
 * The storage of the registry is wrapped so that it hands out and keeps copies of the index, as a
 * cluster storage does, and so that one reader can be held after it has read the storage and
 * before the registry caches what it read.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  DataSourceStaleCacheTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Tag("integration")
class DataSourceStaleCacheTest {
   @Configuration
   static class Beans {
      @Bean
      public DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }

      @Bean
      public RenameTransformHandler renameTransformHandler() {
         return mock(RenameTransformHandler.class);
      }

      // its constructor is package private
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      // loads the embedded Derby driver of the test sources
      @Bean
      @Primary
      public Drivers testDrivers() throws Exception {
         Drivers drivers = mock(Drivers.class);
         when(drivers.getDriverClass(anyString()))
            .thenAnswer(inv -> Class.forName(inv.<String>getArgument(0)));
         return drivers;
      }
   }

   private static final String DRIVER = "org.apache.derby.jdbc.EmbeddedDriver";
   private static int count = 0;

   @Autowired
   private DataSourceRegistry registry;
   @Autowired
   private XRepository repository;

   private IndexedStorage original;
   private IndexedStorage storage;
   private Principal oldPrincipal;
   private SecurityEngine security;

   private volatile String heldKey;
   private volatile Thread reader;
   private final CountDownLatch read = new CountDownLatch(1);
   private final CountDownLatch release = new CountDownLatch(1);
   private Runnable beforeRootWrite;
   private String name;

   @BeforeEach
   void setUp() throws Exception {
      oldPrincipal = ThreadContext.getContextPrincipal();
      registry.init();
      name = "ds86082_" + (++count);

      original = (IndexedStorage) storageField().get(registry);
      storage = spy(original);
      doAnswer(invocation -> {
         Object value = copy(invocation.callRealMethod());

         if(Thread.currentThread() == reader && invocation.getArgument(0).equals(heldKey)) {
            heldKey = null;
            read.countDown();
            assertTrue(release.await(30, TimeUnit.SECONDS), "the reader was not released");
         }

         return value;
      }).when(storage).getXMLSerializable(anyString(), any(), any());
      doAnswer(invocation -> {
         if(invocation.getArgument(0).equals(rootId()) && beforeRootWrite != null) {
            Runnable hook = beforeRootWrite;
            beforeRootWrite = null;
            hook.run();
         }

         original.putXMLSerializable(invocation.getArgument(0), copy(invocation.getArgument(1)));
         return null;
      }).when(storage).putXMLSerializable(anyString(), any());
      storageField().set(registry, storage);
      // The clear message and the storage refresh event of a save are asynchronous and may or
      // may not drop an old object that was cached, so neither is delivered here
      Cluster.getInstance().removeMessageListener(registry);
      timestamps().put(Organization.getDefaultOrganizationID(), Long.MAX_VALUE);

      security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      registry.clearCache();
   }

   @AfterEach
   void tearDown() throws Exception {
      release.countDown();
      storageField().set(registry, original);
      timestamps().clear();
      Cluster.getInstance().addMessageListener(registry);
      registry.clearCache();
      ThreadContext.setContextPrincipal(oldPrincipal);
   }

   @Test
   void aReadDuringASaveDoesNotUndoTheSave() throws Exception {
      create(name, "jdbc:derby:memory:old");
      XRepository spyRepository = spy(repository);
      DatasourcesService service = datasourcesService(spyRepository);
      JDBCDataSource edited = (JDBCDataSource) registry.getDataSource(name).clone();
      edited.setURL("jdbc:derby:memory:new");
      registry.clearCache();
      Thread thread = holdReader(entry(AssetEntry.Type.DATA_SOURCE, name).toIdentifier(),
                                 () -> registry.getDataSource(name));
      // the reader read the old data source, it goes on once the new one is saved
      doAnswer(invocation -> {
         invocation.callRealMethod();
         releaseReader(thread);
         return null;
      }).when(spyRepository).updateDataSource(any(), any(), anyBoolean());

      service.updateDatasource(name, edited, null);

      XDataSourceWrapper stored = (XDataSourceWrapper) original.getXMLSerializable(
         entry(AssetEntry.Type.DATA_SOURCE, name).toIdentifier(), null);
      assertEquals("jdbc:derby:memory:new", ((JDBCDataSource) stored.getSource()).getURL());
      assertEquals("jdbc:derby:memory:new",
                   ((JDBCDataSource) registry.getDataSource(name)).getURL());
   }

   // without a write back, and read right away, so no later cache clear hides the old object
   @Test
   void aReadDuringASaveIsNotCached() throws Exception {
      create(name, "jdbc:derby:memory:old");
      JDBCDataSource edited = (JDBCDataSource) registry.getDataSource(name).clone();
      edited.setURL("jdbc:derby:memory:new");
      registry.clearCache();
      Thread thread = holdReader(entry(AssetEntry.Type.DATA_SOURCE, name).toIdentifier(),
                                 () -> registry.getDataSource(name));

      repository.updateDataSource(edited, name, false);
      releaseReader(thread);

      assertEquals("jdbc:derby:memory:new",
                   ((JDBCDataSource) registry.getDataSource(name)).getURL());
   }

   @Test
   void aReadOfTheIndexDuringASaveDoesNotDropAnEntry() throws Exception {
      AssetEntry first = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, name + "_a");
      AssetEntry second = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, name + "_b");
      Thread[] thread = new Thread[1];
      // the writer has read the index, the reader reads the old one before it is written
      beforeRootWrite = () -> {
         registry.clearCache();
         thread[0] = holdReader(rootId(), () -> registry.getObject(rootEntry(), false));
      };

      registry.setObjectOrThrow(first, new DataSourceFolder(first.getPath(), null, null), false);
      releaseReader(thread[0]);

      assertTrue(listed(first), "the registry lists the index from before the save");
      registry.setObjectOrThrow(second, new DataSourceFolder(second.getPath(), null, null), false);
      assertTrue(storedRoot().containsEntry(first), "the next save dropped the first entry");
      assertTrue(storedRoot().containsEntry(second));
   }

   // another node wrote the index and its clear message has not arrived
   @Test
   void theIndexWrittenByAnotherNodeIsReadAgainBeforeAChange() throws Exception {
      AssetEntry remote = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, name + "_remote");
      AssetEntry local = entry(AssetEntry.Type.DATA_SOURCE_FOLDER, name + "_local");
      AssetFolder before = storedRoot();
      AssetFolder after = (AssetFolder) copy(before);
      after.addEntry(remote);
      original.putXMLSerializable(rootId(), after);
      registry.clearCache();
      // cached after the other node's write, but read before it
      registry.setCache(rootEntry(), (AssetFolder) copy(before));

      registry.setObjectOrThrow(local, new DataSourceFolder(local.getPath(), null, null), false);

      assertTrue(storedRoot().containsEntry(remote), "the other node's entry was dropped");
      assertTrue(storedRoot().containsEntry(local));
   }

   @Test
   void aSaveWithTheStoredModifiedTimeIsWritten() throws Exception {
      create(name, "jdbc:derby:memory:same");
      JDBCDataSource stored = (JDBCDataSource) registry.getDataSource(name);
      JDBCDataSource edited = (JDBCDataSource) stored.clone();
      // equals() doesn't compare this
      edited.setLastModifiedBy("editor");
      edited.setLastModified(stored.getLastModified());
      assertEquals(stored, edited);

      repository.updateDataSource(edited, name, false);

      registry.clearCache();
      assertEquals("editor", registry.getDataSource(name).getLastModifiedBy());
   }

   @Test
   void renamingATopLevelDataSourceKeepsItsCreator() throws Exception {
      login("alice");
      create(name, "jdbc:derby:memory:rename");
      AssetEntry created = listedEntry(entry(AssetEntry.Type.DATA_SOURCE, name));
      assertEquals("alice", created.getCreatedUsername());
      Date date = created.getCreatedDate();
      JDBCDataSource renamed = (JDBCDataSource) registry.getDataSource(name).clone();
      renamed.setName(name + "_renamed");
      Thread.sleep(5);
      login("bob");

      datasourcesService(repository).updateDatasource(name, renamed, null);

      registry.clearCache();
      AssetEntry stored = listedEntry(entry(AssetEntry.Type.DATA_SOURCE, name + "_renamed"));
      assertEquals("alice", stored.getCreatedUsername());
      assertEquals(date, stored.getCreatedDate());
   }

   @Test
   void updatingAVpmKeepsItsCreator() throws Exception {
      login("alice");
      create(name, "jdbc:derby:memory:vpm");
      VpmService service = new VpmService(
         new DataRefModelFactoryService(List.of()), dataSourceService(), repository, security,
         mock(DependencyHandler.class), mock(RenameTransformHandler.class));
      VPMDefinition vpm = new VPMDefinition();
      vpm.setName("v");
      vpm.setConditions(new ArrayList<>());
      service.create(name, vpm, ThreadContext.getContextPrincipal());
      AssetEntry path = entry(AssetEntry.Type.VPM, name + "/v");
      AssetEntry created = listedEntry(path);
      assertEquals("alice", created.getCreatedUsername());
      Date date = created.getCreatedDate();
      Thread.sleep(5);
      login("bob");

      vpm.setDescription("edited");
      service.update(name, "v", vpm, ThreadContext.getContextPrincipal());

      registry.clearCache();
      assertEquals("edited",
                   repository.getDataModel(name).getVirtualPrivateModel("v").getDescription());
      assertEquals("alice", listedEntry(path).getCreatedUsername());
      assertEquals(date, listedEntry(path).getCreatedDate());
   }

   @SuppressWarnings({ "unchecked", "rawtypes" })
   @Test
   void updatingAPhysicalViewKeepsItsCreator() throws Exception {
      login("alice");
      create(name, "jdbc:derby:memory:view");
      Map<String, RuntimePartitionService.RuntimeXPartition> runtimes = new ConcurrentHashMap<>();
      Cache<String, RuntimePartitionService.RuntimeXPartition> cache = mock(Cache.class);
      when(cache.get(any())).thenAnswer(i -> runtimes.get(i.<String>getArgument(0)));
      doAnswer(i -> {
         runtimes.put(i.getArgument(0), i.getArgument(1));
         return null;
      }).when(cache).put(any(), any());
      Cluster cluster = mock(Cluster.class);
      when(cluster.getCache(anyString(), anyBoolean(), any())).thenReturn((Cache) cache);
      when(cluster.runInTransaction(anyLong(), any(), any())).thenAnswer(
         i -> i.<TransactionalAction<?, ?>>getArgument(2).run());
      RuntimePartitionService runtimeService = new RuntimePartitionService(cluster);
      runtimeService.init();

      XDataModel dataModel = repository.getDataModel(name);
      XPartition view = new XPartition("pv");
      view.addTable("T1", null, null);
      dataModel.addPartition(view);

      PhysicalModelService modelService = mock(PhysicalModelService.class);
      when(modelService.getDataModel(anyString(), anyString()))
         .thenAnswer(i -> repository.getDataModel(name));
      when(modelService.createModel(any(), any())).thenAnswer(i -> {
         RuntimePartitionService.RuntimeXPartition runtime = i.getArgument(1);
         PhysicalModelDefinition definition = new PhysicalModelDefinition();
         definition.setId(runtime.getId());
         definition.setName("pv");
         return definition;
      });
      PhysicalModelManagerService manager = new PhysicalModelManagerService(
         dataSourceService(), modelService, runtimeService, new PhysicalGraphService(),
         repository, null, mock(DependencyHandler.class), null);

      AssetEntry path = entry(AssetEntry.Type.PARTITION, name + "/pv");
      AssetEntry created = listedEntry(path);
      assertEquals("alice", created.getCreatedUsername());
      Date date = created.getCreatedDate();
      PhysicalModelDefinition model = manager.openModel(name, null, "pv", null);
      Thread.sleep(5);
      login("bob");

      manager.updateAndSaveModel(name, null, null, "pv", model,
                                 ThreadContext.getContextPrincipal());

      registry.clearCache();
      assertEquals("alice", listedEntry(path).getCreatedUsername());
      assertEquals(date, listedEntry(path).getCreatedDate());
   }

   private void create(String dsName, String url) throws Exception {
      JDBCDataSource dataSource = new JDBCDataSource();
      dataSource.setName(dsName);
      dataSource.setDriver(DRIVER);
      dataSource.setURL(url);
      repository.updateDataSource(dataSource, null, false);
   }

   private DatasourcesService datasourcesService(XRepository xrepository) {
      return new DatasourcesService(xrepository, security, mock(DataSourceStatusService.class),
                                    registry, Config.getConfig());
   }

   private DataSourceService dataSourceService() {
      return new DataSourceService(mock(AssetRepository.class), security, repository, registry);
   }

   private static void login(String user) {
      String org = Organization.getDefaultOrganizationID();
      ThreadContext.setContextPrincipal(
         new SRPrincipal(new IdentityID(user, org), new IdentityID[0], new String[0], org, 1L));
   }

   // starts a read and returns once it has read the storage
   private Thread holdReader(String key, Runnable action) {
      Principal principal = ThreadContext.getContextPrincipal();
      reader = new Thread(() -> {
         ThreadContext.setContextPrincipal(principal);
         action.run();
      });
      heldKey = key;
      reader.start();

      try {
         assertTrue(read.await(30, TimeUnit.SECONDS), "the reader did not read the storage");
      }
      catch(InterruptedException e) {
         throw new IllegalStateException(e);
      }

      return reader;
   }

   private void releaseReader(Thread thread) throws InterruptedException {
      release.countDown();
      thread.join(30000);
      assertFalse(thread.isAlive());
   }

   private boolean listed(AssetEntry entry) {
      return Arrays.asList(registry.getEntries("")).contains(entry);
   }

   private AssetEntry listedEntry(AssetEntry entry) {
      return Arrays.stream(registry.getEntries(entry.getPath(), entry.getType()))
         .filter(entry::equals)
         .findFirst()
         .orElseThrow();
   }

   private AssetFolder storedRoot() throws Exception {
      return (AssetFolder) original.getXMLSerializable(rootId(), null);
   }

   // a storage of a cluster hands out and keeps its own copy of the index
   private static XMLSerializable copy(Object value) {
      if(value instanceof AssetFolder folder) {
         AssetFolder result = new AssetFolder();

         for(AssetEntry entry : folder.getEntries()) {
            result.addEntry((AssetEntry) entry.clone());
         }

         return result;
      }

      return (XMLSerializable) value;
   }

   private static AssetEntry entry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, type, path, null);
   }

   private static AssetEntry rootEntry() {
      return entry(AssetEntry.Type.DATA_SOURCE_FOLDER, "/");
   }

   private static String rootId() {
      return rootEntry().toIdentifier();
   }

   @SuppressWarnings("unchecked")
   private Map<String, Long> timestamps() throws Exception {
      Field field = DataSourceRegistry.class.getDeclaredField("ts");
      field.setAccessible(true);
      return (Map<String, Long>) field.get(registry);
   }

   private static Field storageField() throws Exception {
      Field field = DataSourceRegistry.class.getDeclaredField("indexedStorage");
      field.setAccessible(true);
      return field;
   }
}
