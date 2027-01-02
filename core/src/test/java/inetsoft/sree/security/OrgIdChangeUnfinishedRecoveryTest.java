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
package inetsoft.sree.security;

/*
 * Bug #85358: a node that is killed during an organization id change can leave storage entries
 * whose files are gone. The recovery must still finish the change, and until it does, neither
 * organization may be deleted nor changed again, and the administrator is told.
 */

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.mv.MVDef;
import inetsoft.mv.MVWorksheetStorage;
import inetsoft.mv.data.MVStorage;
import inetsoft.report.LibManager;
import inetsoft.uql.asset.EmbeddedTableStorage;
import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.CustomThemesManagerMocks;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ScheduleClient;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.OrgOperationJournal.Entry;
import inetsoft.sree.security.OrgOperationJournal.Type;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.storage.BlobStorage;
import inetsoft.storage.BlobStorageManager;
import inetsoft.storage.BlobTransaction;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.sync.DependenciesInfo;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.util.*;
import inetsoft.util.log.LogManager;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.RecycleBin;
import inetsoft.web.admin.favorites.FavoritesService;
import inetsoft.web.admin.security.IdentityModel;
import inetsoft.web.admin.security.IdentityService;
import inetsoft.web.admin.security.user.EditOrganizationPaneModel;
import inetsoft.web.admin.security.user.IdentityThemeService;
import inetsoft.uql.util.Identity;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.Principal;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  DependencyStorageService.class,
                                  OrgIdChangeUnfinishedRecoveryTest.MVStorageConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OrgIdChangeUnfinishedRecoveryTest {
   @Configuration
   static class MVStorageConfig {
      @Bean
      MVStorage mvStorage(BlobStorageManager blobStorageManager) {
         return new MVStorage(blobStorageManager);
      }

      // needed to read and write a materialized view definition
      @Bean
      MVWorksheetStorage mvWorksheetStorage(BlobStorageManager blobStorageManager) {
         return new MVWorksheetStorage(blobStorageManager);
      }
   }

   @Autowired private BlobStorageManager blobStorageManager;
   @Autowired private IndexedStorage indexedStorage;
   @Autowired private DataSpace dataSpace;
   @Autowired private inetsoft.storage.KeyValueStorageManager keyValueStorageManager;
   @Autowired private inetsoft.mv.MVManager mvManager;

   private SecurityTestDataBuilder builder;
   private FileAuthenticationProvider provider;
   private IdentityService identityService;
   private Principal admin;
   private Principal threadPrincipal;
   private MockedStatic<CustomThemesManager> themes;
   private String oldId;
   private String newId;

   @BeforeEach
   void setUp() {
      threadPrincipal = ThreadContext.getContextPrincipal();
      Tool.clearUserMessage();
   }

   @AfterEach
   void tearDown() {
      OrgOperationJournal journal = OrgOperationJournal.getInstance();
      journal.list().forEach(e -> journal.complete(e.getOpId()));

      if(themes != null) {
         themes.close();
      }

      Tool.clearUserMessage();
      ThreadContext.setContextPrincipal(threadPrincipal);
      OrganizationContextHolder.setCurrentOrgId(null);

      if(builder != null) {
         builder.teardown();
         builder = null;
      }
   }

   // the end to end path: every step of the change after the storage copy runs too
   @Test
   void resumeWithMissingFilesCompletesTheChange() throws Exception {
      setUpOrganization("b85358a", "b85358b");
      String generic = putIndexEntry(oldId, "lostsource");
      putBlob("__library", "script/lost", new LibManager.Metadata());
      putBlob("__autoSave", "lost/auto", new AutoSaveUtils.Metadata());
      deleteFiles(oldId, "__indexedStorage", "__library", "__autoSave");
      // written after the files above are removed, its definition is readable, its file is not
      putMaterializedView();
      deleteFiles(oldId, "__mv");
      Entry entry = journalFailedRename();

      List<Entry> recovered = identityService.recoverInterruptedOrganizationOperations(admin);

      assertEquals(List.of(entry.getOpId()), recovered.stream().map(Entry::getOpId).toList());
      assertTrue(OrgOperationJournal.getInstance().list().isEmpty());
      assertNotNull(provider.getOrganization(newId));
      assertNull(provider.getOrganization(oldId));
      assertNotNull(provider.getUser(new IdentityID("u1", newId)));
      assertFalse(indexedStorage.contains(generic.replace(oldId, newId), newId));
      // the definition of the materialized view moved, although its file is gone
      assertNotNull(mvManager.get("mv85358_" + newId, newId));
   }

   @Test
   void firstRunCopySkipsAnIndexEntryWithoutContent() throws Exception {
      setUpOrganization("b85358c", "b85358d");
      putIndexEntry(oldId, "orphan");
      deleteFiles(oldId, "__indexedStorage");

      assertDoesNotThrow(() -> identityService.copyStorages(
         new Organization(oldId), new Organization(newId), true));
   }

   @Test
   void firstRunCopyStillFailsOnAMissingLibraryFile() throws Exception {
      setUpOrganization("b85358e", "b85358f");
      putBlob("__library", "script/lost", new LibManager.Metadata());
      deleteFiles(oldId, "__library");

      assertThrows(IllegalStateException.class, () -> identityService.copyStorages(
         new Organization(oldId), new Organization(newId), true));
   }

   @Test
   void deleteOfEitherOrganizationOfAnUnfinishedChangeIsRefused() throws Exception {
      setUpOrganization("b85358g", "b85358h");
      // the recovery of this record fails on every attempt
      Entry entry = journalFailedRename("not json");
      FSOrganization target = new FSOrganization(newId);
      target.setName("b85358h");
      provider.addOrganization(target);

      for(String id : List.of(oldId, newId)) {
         Organization org = provider.getOrganization(id);
         List<String> warnings = identityService.deleteIdentities(
            new IdentityModel[] { IdentityModel.builder()
               .identityID(org.getIdentityID()).type(Identity.ORGANIZATION).build() },
            provider.getProviderName(), admin);

         assertEquals(List.of(Catalog.getCatalog(admin).getString(
            "em.security.delOrgUnfinishedIdChange", id)), warnings);
         assertNotNull(provider.getOrganization(id));
      }

      assertNotNull(OrgOperationJournal.getInstance().get(entry.getOpId()));
   }

   @Test
   void cloneFromTheNewIdOfAnUnfinishedChangeIsRefused() throws Exception {
      setUpOrganization("b85358i", "b85358j");
      Entry entry = journalFailedRename("not json");
      OrgOperationJournal journal = OrgOperationJournal.getInstance();

      assertThrows(MessageException.class, () -> journal.begin(
         Type.CLONE, newId, "b85358k", null, List.of(), null));
      assertThrows(MessageException.class, () -> journal.begin(
         Type.RENAME, oldId, "b85358k", "{}", List.of(), null));
      assertNotNull(journal.get(entry.getOpId()));

      // the retry of the same change is allowed, and replaces the record
      Entry retry = journal.begin(Type.RENAME, oldId, newId, "{}", List.of(), null);
      assertNull(journal.get(entry.getOpId()));
      journal.complete(retry.getOpId());
   }

   @Test
   void theAdministratorIsToldWhenTheRecoveryFails() throws Exception {
      setUpOrganization("b85358l", "b85358m");
      journalFailedRename("not json");
      identityService.recoverInterruptedOrganizationOperations(admin);
      FSOrganization org = (FSOrganization) provider.getOrganization(oldId);
      EditOrganizationPaneModel model = EditOrganizationPaneModel.builder()
         .id(oldId).name(org.getName()).oldName(org.getName()).status(true)
         .members(List.of(member("u1"))).build();

      // the save goes on, what it does after the check is not under test here
      try {
         identityService.setIdentity(org, model, provider, admin);
      }
      catch(Exception ignore) {
      }

      String expected = Catalog.getCatalog(admin).getString(
         "em.security.orgRecoveryFailed", oldId, newId);
      assertTrue(Tool.peekUserMessages().stream().anyMatch(m -> expected.equals(m.getMessage())),
                 () -> "messages: " + Tool.peekUserMessages());
   }

   // what can still be read is moved, and a lost file does not remove the copy that the
   // interrupted run had already made
   @Test
   void resumeMovesReadableContentAndKeepsEarlierCopies() throws Exception {
      setUpOrganization("b85358n", "b85358o");
      String kept = putIndexEntry(oldId, "kept");
      putBlob("__library", "script/copied", new LibManager.Metadata());
      putBlob("__pdata", "data/kept", new EmbeddedTableStorage.Metadata());
      putBlob("__mvws", "lost/mvws", new MVWorksheetStorage.Metadata());
      // the interrupted run copied the script, then its source file was removed
      identityService.copyStorages(new Organization(oldId), new Organization(newId), true);
      deleteFiles(oldId, "__library", "__mvws");
      journalFailedRename();

      identityService.recoverInterruptedOrganizationOperations(admin);

      assertTrue(OrgOperationJournal.getInstance().list().isEmpty());
      assertTrue(indexedStorage.contains(kept.replace(oldId, newId), newId));
      assertEquals("content of script/copied", readBlob("__library", "script/copied"));
      assertEquals("content of data/kept", readBlob("__pdata", "data/kept"));
   }

   private String readBlob(String suffix, String path) throws Exception {
      try(InputStream input = blobStorageManager.getStorage(newId + suffix, false)
         .getInputStream(path))
      {
         return new String(input.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   // Bug #85358, a user who is not a site administrator is not told about other organizations
   @Test
   void anOrganizationAdministratorIsToldOnlyAboutTheEditedOrganization() throws Exception {
      setUpOrganization("b85358p", "b85358q");
      journalFailedRename("not json");
      OrgOperationJournal journal = OrgOperationJournal.getInstance();
      Entry other = journal.begin(Type.RENAME, "b85358r", "b85358s", "not json", List.of(),
                                  provider.getProviderName());
      journal.markFailed(other.getOpId());
      Principal orgUser = builder.principalOf("u1", oldId);
      ThreadContext.setContextPrincipal(orgUser);
      FSOrganization org = (FSOrganization) provider.getOrganization(oldId);
      EditOrganizationPaneModel model = EditOrganizationPaneModel.builder()
         .id(oldId).name(org.getName()).oldName(org.getName()).status(true)
         .members(List.of(member("u1"))).build();

      try {
         identityService.setIdentity(org, model, provider, orgUser);
      }
      catch(Exception ignore) {
      }

      List<String> messages = Tool.peekUserMessages().stream().map(m -> m.getMessage()).toList();
      assertTrue(messages.contains(Catalog.getCatalog(orgUser).getString(
         "em.security.orgRecoveryFailed", oldId, newId)), () -> "messages: " + messages);
      assertTrue(messages.stream().noneMatch(m -> m.contains("b85358r") || m.contains("b85358s")),
                 () -> "messages: " + messages);
   }

   // a definition and its file, so that the change has a materialized view to move
   private void putMaterializedView() throws Exception {
      String name = "mv85358_" + oldId;
      MVDef def = new MVDef();
      def.setMVName(name);
      def.setVsId(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "vs",
                                 null, oldId).toIdentifier(true));
      mvManager.add(def, false, oldId);
      assertNotNull(mvManager.get(name, oldId));
      putBlob("__mv", MVStorage.getFile(name), new MVStorage.Metadata());
   }

   private void setUpOrganization(String from, String to) throws Exception {
      oldId = from;
      newId = to;
      builder = SecurityTestDataBuilder.create()
         .addOrg(from, from)
         .addSysAdminRole("siteAdmins", "host-org")
         .addUser("u1", from, "password")
         .addUser("boss", "host-org", "password")
         .addUserToRole("boss", "siteAdmins", "host-org")
         .setup();
      provider = (FileAuthenticationProvider)
         ((AuthenticationChain) SecurityEngine.getSecurity().getSecurityProvider()
            .getAuthenticationProvider()).getProviders().get(0);
      admin = builder.principalOf("boss", "host-org");
      ThreadContext.setContextPrincipal(admin);

      RepletRegistryManager registries = mock(RepletRegistryManager.class);
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.getAllFolders()).thenReturn(new String[0]);
      when(registry.getFoldersToCopy()).thenReturn(new String[0]);
      when(registries.getRegistry(any(String.class))).thenReturn(registry);
      CustomThemesManager themesManager = mock(CustomThemesManager.class);
      CustomThemesManagerMocks.applyUpdates(themesManager);
      when(themesManager.getCustomThemes()).thenReturn(new HashSet<>());
      themes = mockStatic(CustomThemesManager.class);
      themes.when(CustomThemesManager::getManager).thenReturn(themesManager);

      identityService = new IdentityService(
         SecurityEngine.getSecurity(), SecurityEngine.getSecurity().getSecurityProvider(),
         mock(IdentityThemeService.class), null, blobStorageManager, mock(FavoritesService.class),
         Cluster.getInstance(), mvManager, mock(DataCycleManager.class),
         null, mock(LogManager.class), null, mock(ScheduleManager.class), indexedStorage,
         Optional.empty(), mock(ScheduleClient.class), themesManager,
         mock(SessionLicenseServiceProvider.class), mock(DashboardRegistryManager.class),
         mock(inetsoft.report.LibManagerProvider.class),
         mock(DashboardManager.class), mock(PortalThemesManager.class), new RecycleBin(keyValueStorageManager),
         dataSpace, DependencyStorageService.getInstance(), mock(inetsoft.storage.ExternalStorageService.class),
         mock(inetsoft.uql.XRepository.class), registries, Optional.empty());
   }

   private Entry journalFailedRename() throws Exception {
      FSOrganization org = (FSOrganization) provider.getOrganization(oldId);
      EditOrganizationPaneModel model = EditOrganizationPaneModel.builder()
         .id(newId).name(org.getName()).oldName(org.getName()).status(true)
         .members(List.of(member("u1"))).build();
      return journalFailedRename(new ObjectMapper().writeValueAsString(model));
   }

   private Entry journalFailedRename(String payload) {
      OrgOperationJournal journal = OrgOperationJournal.getInstance();
      Entry entry = journal.begin(Type.RENAME, oldId, newId, payload, List.of(),
                                  provider.getProviderName());
      journal.markFailed(entry.getOpId());
      return entry;
   }

   private IdentityModel member(String name) {
      return IdentityModel.builder().identityID(new IdentityID(name, oldId)).type(Identity.USER)
         .build();
   }

   // an entry that is not a sheet or a folder, its content is a blob file
   private String putIndexEntry(String orgId, String name) throws Exception {
      String key = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.DATA_SOURCE, name,
                                  null, orgId).toIdentifier(true);
      indexedStorage.putXMLSerializable(key, new DependenciesInfo());
      return key;
   }

   private <T extends Serializable> void putBlob(String suffix, String path, T metadata)
      throws Exception
   {
      BlobStorage<T> storage = blobStorageManager.getStorage(oldId + suffix, false);

      try(BlobTransaction<T> tx = storage.beginTransaction();
          OutputStream out = tx.newStream(path, metadata))
      {
         out.write(("content of " + path).getBytes(StandardCharsets.UTF_8));
         tx.commit();
      }
   }

   // removes the files of the stores and keeps their entries, what a killed node leaves
   private static void deleteFiles(String orgId, String... suffixes) throws IOException {
      Path home = Paths.get(ConfigurationContext.getContext().getHome());

      for(String suffix : suffixes) {
         List<Path> files;

         try(Stream<Path> walk = Files.walk(home)) {
            files = walk.filter(Files::isRegularFile)
               .filter(p -> p.toString().replace('\\', '/').contains("/" + orgId + suffix + "/"))
               .toList();
         }

         assertFalse(files.isEmpty(), "no files found for " + orgId + suffix);

         for(Path file : files) {
            Files.delete(file);
         }
      }
   }
}
