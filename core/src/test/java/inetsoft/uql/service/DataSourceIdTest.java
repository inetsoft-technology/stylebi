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
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.DataSourceFolder;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.XDataSourceWrapper;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.tabular.FixtureTabularDataSource;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.IndexedStorage;
import inetsoft.util.Tool;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * A data source has a stable id that is generated when it is created, kept by edits, renames,
 * moves and imports, cleared by a copy, and given lazily to a data source stored by an older
 * version. The registry and the repository are the real ones, over a real storage.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  DataSourceIdTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceIdTest {
   private static final String URL = "jdbc:derby:memory:datasourceid;create=true";

   @Autowired
   private DataSourceRegistry registry;
   @Autowired
   private XRepository repository;
   @Autowired
   private IndexedStorage indexedStorage;
   @Autowired
   private Config config;
   @Autowired
   private Cluster cluster;

   @BeforeEach
   void setUp() throws Exception {
      registry.init();
   }

   @Test
   void newDataSourceGetsIdOnCreate() {
      registry.setDataSource(source("idNew"), false);

      registry.clearCache();
      String id = registry.getDataSource("idNew").getId();
      assertNotNull(id);
      assertDoesNotThrow(() -> UUID.fromString(id));
      assertNotEquals(id, saved("idNew2").getId());
   }

   @Test
   void legacyXmlWithoutIdLoadsAndGetsOneLazily() throws Exception {
      saved("idLegacy");
      makeLegacy("idLegacy");

      assertNull(registry.getDataSource("idLegacy").getId());
      String id = registry.ensureDataSourceId("idLegacy");
      assertNotNull(id);

      // stored, not only cached
      registry.clearCache();
      assertEquals(id, registry.getDataSource("idLegacy").getId());
      assertEquals(id, registry.ensureDataSourceId("idLegacy"));
      assertEquals(id, storedSource("idLegacy").getId());
   }

   @Test
   void lazyBackfillDoesNotTouchModifiedMetadata() throws Exception {
      saved("idMeta");
      makeLegacy("idMeta");
      registry.clearCache();
      long modified = registry.getDataSource("idMeta").getLastModified();
      Date entryModified = listedEntry("idMeta").getModifiedDate();
      Thread.sleep(20);

      assertNotNull(registry.ensureDataSourceId("idMeta"));

      registry.clearCache();
      assertEquals(modified, registry.getDataSource("idMeta").getLastModified());
      assertEquals(entryModified, listedEntry("idMeta").getModifiedDate());
   }

   @Test
   void concurrentLazyBackfillYieldsExactlyOneId() throws Exception {
      saved("idRace");
      makeLegacy("idRace");
      registry.clearCache();

      assertEquals(1, concurrentIds(registry, registry).size());
      assertEquals(registry.ensureDataSourceId("idRace"), storedSource("idRace").getId());
   }

   @Test
   void concurrentBackfillOnTwoNodesYieldsExactlyOneId() throws Exception {
      saved("idRace2");
      makeLegacy("idRace2");
      registry.clearCache();
      Map<String, Lock> locks = new ConcurrentHashMap<>();
      DataSourceRegistry a = new DataSourceRegistry(indexedStorage, config, node(locks));
      DataSourceRegistry b = new DataSourceRegistry(indexedStorage, config, node(locks));

      Set<String> ids = concurrentIds(a, b, "idRace2");
      assertEquals(1, ids.size(), ids.toString());
      assertEquals(ids.iterator().next(), storedSource("idRace2").getId());
   }

   @Test
   void unloadableDataSourceBackfillReturnsNullAndWritesNothing() throws Exception {
      saved("idGhost");
      String key = key("idGhost");
      Document doc = indexedStorage.getDocument(key, null);
      doc.getDocumentElement().setAttribute("type", "nosuchtype");
      indexedStorage.putDocument(key, doc, XDataSourceWrapper.class.getName(), null);
      registry.clearCache();
      long stored = indexedStorage.lastModified(key, null);
      Thread.sleep(20);

      assertNull(registry.getDataSource("idGhost"));
      assertNull(registry.ensureDataSourceId("idGhost"));
      assertEquals(stored, indexedStorage.lastModified(key, null));
   }

   @Test
   void missingDataSourceAndAdditionalConnectionHaveNoId() {
      assertNull(registry.ensureDataSourceId("idNone"));
      assertNull(registry.ensureDataSourceId(null));

      registry.setDataSource(source("idParent"), false);
      JDBCDataSource parent = (JDBCDataSource) registry.getDataSource("idParent");
      parent.addDatasource(source("idChild"));
      registry.clearCache();

      assertNotNull(registry.getDataSource("idParent/idChild"));
      assertNull(registry.ensureDataSourceId("idParent/idChild"));
   }

   @Test
   void renameKeepsId() throws Exception {
      String id = saved("idRnOld").getId();

      registry.renameDatasource("idRnOld", "idRnNew");

      registry.clearCache();
      assertNull(registry.getDataSource("idRnOld"));
      assertEquals(id, registry.getDataSource("idRnNew").getId());
      assertEquals(id, storedSource("idRnNew").getId());
   }

   @Test
   void portalStyleEditWithoutIdKeepsStoredId() throws Exception {
      String id = saved("idEdit").getId();
      JDBCDataSource form = source("idEdit");
      form.setDefaultDatabase("changed");
      assertNull(form.getId());

      repository.updateDataSource(form, null);

      registry.clearCache();
      JDBCDataSource stored = (JDBCDataSource) registry.getDataSource("idEdit");
      assertEquals("changed", stored.getDefaultDatabase());
      assertEquals(id, stored.getId());

      // the registry alone, as other callers use it
      JDBCDataSource again = source("idEdit");
      again.setDefaultDatabase("again");
      registry.setDataSource(again, false);
      registry.clearCache();
      assertEquals(id, registry.getDataSource("idEdit").getId());
   }

   @Test
   void editThenRenameThroughXEngineKeepsId() throws Exception {
      String id = saved("idEdRnOld").getId();
      JDBCDataSource form = source("idEdRnNew");
      form.setDefaultDatabase("changed");

      repository.updateDataSource(form, "idEdRnOld");

      registry.clearCache();
      assertNull(registry.getDataSource("idEdRnOld"));
      JDBCDataSource stored = (JDBCDataSource) registry.getDataSource("idEdRnNew");
      assertEquals("changed", stored.getDefaultDatabase());
      assertEquals(id, stored.getId());
   }

   @Test
   void folderRenameKeepsIdForLoadableAndUnloadable() throws Exception {
      registry.setDataSourceFolder(new DataSourceFolder("idFldOld", LocalDateTime.now(), null));
      String loadable = saved("idFldOld/ok").getId();
      String unloadable = saved("idFldOld/ghost").getId();
      String key = key("idFldOld/ghost");
      Document doc = indexedStorage.getDocument(key, null);
      doc.getDocumentElement().setAttribute("type", "nosuchtype");
      indexedStorage.putDocument(key, doc, XDataSourceWrapper.class.getName(), null);
      registry.clearCache();

      registry.renameDataSourceFolder("idFldOld", "idFldNew");

      registry.clearCache();
      assertEquals(loadable, registry.getDataSource("idFldNew/ok").getId());
      Document moved = indexedStorage.getDocument(key("idFldNew/ghost"), null);
      assertNotNull(moved);
      assertTrue(Tool.getValue(moved.getElementsByTagName("id").item(0)).equals(unloadable),
                 "the stored document of the unloadable data source lost its id");
   }

   @Test
   void copyClearsId() throws Exception {
      registry.setDataSourceFolder(new DataSourceFolder("idCpSrc", LocalDateTime.now(), null));
      registry.setDataSourceFolder(new DataSourceFolder("idCpDst", LocalDateTime.now(), null));
      String id = saved("idCpSrc/ds").getId();

      ((XEngine) repository).copyDataSource(
         new DataSourceFolder("idCpDst", LocalDateTime.now(), null), "idCpSrc");

      registry.clearCache();
      List<String> copies = registry.getSubDataSourceNames("idCpDst");
      assertEquals(1, copies.size(), copies.toString());
      String copyId = registry.getDataSource(copies.get(0)).getId();
      assertNotNull(copyId);
      assertNotEquals(id, copyId);
      assertEquals(id, registry.getDataSource("idCpSrc/ds").getId());
   }

   @Test
   void importOverwriteKeepsLocalIdAndIgnoresImportedId() throws Exception {
      JDBCDataSource local = saved("idImp");
      String id = local.getId();
      JDBCDataSource incoming = source("idImp");
      incoming.setDefaultDatabase("imported");
      incoming.setId("foreign-id");

      registry.updateDataSource("idImp", exported(incoming), true);

      registry.clearCache();
      JDBCDataSource stored = (JDBCDataSource) registry.getDataSource("idImp");
      assertEquals("imported", stored.getDefaultDatabase());
      assertEquals(id, stored.getId());
   }

   @Test
   void importNewPathGeneratesNewId() throws Exception {
      JDBCDataSource incoming = source("idImpNew");
      incoming.setId("foreign-id");

      registry.updateDataSource("idImpNew", exported(incoming), true);

      registry.clearCache();
      String id = registry.getDataSource("idImpNew").getId();
      assertNotNull(id);
      assertNotEquals("foreign-id", id);
      assertDoesNotThrow(() -> UUID.fromString(id));
   }

   @Test
   void xmlRoundTripPreservesIdAndOldXmlLoadsWithNull() throws Exception {
      JDBCDataSource jdbc = source("idXml");
      jdbc.setId("jdbc-id");
      XDataSourceWrapper wrapper = parse(write(new XDataSourceWrapper(jdbc)));
      assertEquals("jdbc-id", wrapper.getSource().getId());
      assertEquals("jdbc-id", ((XDataSource) wrapper.getSource().clone()).getId());

      jdbc.setId(null);
      assertFalse(write(new XDataSourceWrapper(jdbc)).contains("<id>"));
      assertNull(parse(write(new XDataSourceWrapper(jdbc))).getSource().getId());

      FixtureTabularDataSource tabular = new FixtureTabularDataSource();
      tabular.setName("idTab");
      tabular.setId("tabular-id");
      StringWriter out = new StringWriter();
      tabular.writeXML(new PrintWriter(out));
      Element root = Tool.parseXML(new StringReader(out.toString())).getDocumentElement();
      FixtureTabularDataSource parsed = new FixtureTabularDataSource();
      parsed.parseXML(root);
      assertEquals("tabular-id", parsed.getId());
   }

   @Test
   void idDoesNotTakePartInEquality() {
      JDBCDataSource a = source("idEq");
      JDBCDataSource b = source("idEq");
      a.setId("one");
      b.setId("two");

      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
   }

   private JDBCDataSource saved(String path) {
      registry.setDataSource(source(path), false);
      registry.clearCache();
      return (JDBCDataSource) registry.getDataSource(path);
   }

   private static String key(String path) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, path, null)
         .toIdentifier();
   }

   private XDataSource storedSource(String path) throws Exception {
      return ((XDataSourceWrapper) indexedStorage.getXMLSerializable(key(path), null)).getSource();
   }

   /**
    * Stores the data source as an older version did, without an id.
    */
   private void makeLegacy(String path) throws Exception {
      XDataSource stored = storedSource(path);
      stored.setId(null);
      indexedStorage.putXMLSerializable(key(path), new XDataSourceWrapper(stored));
      registry.clearCache();
   }

   private AssetEntry listedEntry(String path) {
      for(AssetEntry entry : registry.getEntries(path)) {
         if(path.equals(entry.getPath())) {
            return entry;
         }
      }

      throw new AssertionError("not listed: " + path);
   }

   private Set<String> concurrentIds(DataSourceRegistry a, DataSourceRegistry b)
      throws Exception
   {
      return concurrentIds(a, b, "idRace");
   }

   private Set<String> concurrentIds(DataSourceRegistry a, DataSourceRegistry b, String path)
      throws Exception
   {
      int threads = 16;
      ExecutorService executor = Executors.newFixedThreadPool(threads);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<String>> futures = new ArrayList<>();

      try {
         for(int i = 0; i < threads; i++) {
            DataSourceRegistry target = i % 2 == 0 ? a : b;
            futures.add(executor.submit(() -> {
               start.await();
               return target.ensureDataSourceId(path);
            }));
         }

         start.countDown();
         Set<String> ids = new HashSet<>();

         for(Future<String> future : futures) {
            ids.add(future.get(60, TimeUnit.SECONDS));
         }

         return ids;
      }
      finally {
         executor.shutdownNow();
      }
   }

   private Cluster node(Map<String, Lock> locks) {
      Cluster node = mock(Cluster.class, AdditionalAnswers.delegatesTo(cluster));
      doAnswer(inv -> locks.computeIfAbsent(inv.getArgument(0, String.class),
                                            k -> new ReentrantLock()))
         .when(node).getLock(anyString());
      return node;
   }

   private static Element exported(XDataSource source) throws Exception {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      writer.println("<root>");
      new XDataSourceWrapper(source).writeXML(writer);
      writer.println("</root>");
      writer.flush();
      return Tool.parseXML(new StringReader(out.toString())).getDocumentElement();
   }

   private static String write(XDataSourceWrapper wrapper) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      wrapper.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static XDataSourceWrapper parse(String xml) throws Exception {
      XDataSourceWrapper wrapper = new XDataSourceWrapper();
      wrapper.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return wrapper;
   }

   private static JDBCDataSource source(String name) {
      JDBCDataSource dataSource = new JDBCDataSource();
      dataSource.setName(name);
      dataSource.setCustom(true);
      dataSource.setCustomEditMode(true);
      dataSource.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      dataSource.setURL(URL);
      dataSource.setCustomUrl(URL);
      return dataSource;
   }

   @Configuration
   static class Beans {
      @Bean
      public RenameTransformHandler renameTransformHandler() {
         return mock(RenameTransformHandler.class);
      }

      // the constructors of these beans are package private
      @Bean
      public DependencyStorageService dependencyStorageService(KeyValueStorageManager storage)
         throws Exception
      {
         Constructor<DependencyStorageService> ctor =
            DependencyStorageService.class.getDeclaredConstructor(KeyValueStorageManager.class);
         ctor.setAccessible(true);
         return ctor.newInstance(storage);
      }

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
}
