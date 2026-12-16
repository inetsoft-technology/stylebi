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
package inetsoft.web.admin.content.repository;

import inetsoft.report.LibManagerProvider;
import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.RecycleBin;
import inetsoft.web.admin.content.repository.model.TreeNodeInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * Bug #84225: a managed repository folder is created with {@code assetRepository.addFolder()} and
 * is never registered in the {@link RepletRegistry}. The EM repository delete moved folders to the
 * recycle bin by renaming them in the registry, which finds nothing to rename for a managed
 * folder but reports success, so the folder stayed; the folder editor also refused to open it with
 * "no longer exists". As in the Composer, EM removes a managed folder from the asset repository
 * directly and lets the policy remove what belongs to it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ManagedFolderEmRepositoryTest.PolicyConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ManagedFolderEmRepositoryTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String MANAGED = "Managed Root/Sub";
   private static final String PLAIN = "Plain Folder";

   @Configuration
   static class PolicyConfiguration {
      @Bean
      RecordingPolicy managedFolderPolicy() {
         return new RecordingPolicy();
      }
   }

   static class RecordingPolicy extends DefaultManagedFolderPolicy {
      @Override
      public boolean isManagedFolder(String path) {
         return path != null && (path.equals("Managed Root") || path.startsWith("Managed Root/"));
      }

      @Override
      public void afterFolderRemoved(AssetRepository repository, String path, Principal principal) {
         removed.add(path);
      }

      final List<String> removed = new ArrayList<>();
   }

   @Autowired
   private RecordingPolicy policy;
   private Principal principal;
   private RecycleBin recycleBin;
   private RepletRegistryManager repletRegistryManager;
   private RepletRegistryService registryManager;
   private AssetRepository assetRepository;

   @BeforeEach
   void setUp() {
      policy.removed.clear();
      principal = new SRPrincipal(new IdentityID("admin", ORG), new IdentityID[0], new String[0],
                                  ORG, 0L);
      recycleBin = mock(RecycleBin.class);
      repletRegistryManager = mock(RepletRegistryManager.class);
      registryManager = mock(RepletRegistryService.class);
      assetRepository = mock(AssetRepository.class);
   }

   private static MockedStatic<ScheduleManager> noScheduledTasks() {
      ScheduleManager manager = mock(ScheduleManager.class);
      when(manager.getTasksUsingViewsheet(any(AssetEntry.class))).thenReturn(List.of());
      MockedStatic<ScheduleManager> schedule = mockStatic(ScheduleManager.class);
      schedule.when(ScheduleManager::getScheduleManager).thenReturn(manager);
      return schedule;
   }

   private RepositoryObjectService objectService() {
      ResourcePermissionService permissions = mock(ResourcePermissionService.class);
      when(permissions.getRepositoryResourceType(anyInt(), anyString()))
         .thenAnswer(inv -> new Resource(ResourceType.REPORT, inv.getArgument(1)));
      return new RepositoryObjectService(
         registryManager, mock(ContentRepositoryTreeService.class),
         mock(SecurityProvider.class), permissions, mock(inetsoft.uql.XRepository.class),
         mock(RepositoryDashboardService.class),
         mock(inetsoft.web.admin.content.database.model.DataModelFolderManagerService.class),
         mock(DataSourceRegistry.class), mock(LibManagerProvider.class), recycleBin,
         mock(DependencyHandler.class), mock(RenameTransformHandler.class),
         repletRegistryManager, mock(inetsoft.sree.web.dashboard.DashboardRegistryManager.class));
   }

   private static TreeNodeInfo folderNode(String path) {
      return TreeNodeInfo.builder().label(path).path(path)
         .type(RepositoryEntry.REPOSITORY | RepositoryEntry.FOLDER).build();
   }

   @Test
   void deletingAManagedFolderRemovesItFromTheAssetRepositoryAndSkipsTheRegistryAndRecycleBin()
      throws Exception
   {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(repletRegistryManager.getRegistry(nullable(IdentityID.class))).thenReturn(registry);

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<ScheduleManager> schedule = noScheduledTasks())
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
            .thenReturn(assetRepository);

         objectService().deleteNodes(new TreeNodeInfo[] { folderNode(MANAGED) }, principal,
                                     false, false);
      }

      ArgumentCaptor<AssetEntry> entry = ArgumentCaptor.forClass(AssetEntry.class);
      verify(assetRepository).removeFolder(entry.capture(), any(Principal.class), eq(true));
      assertTrue(entry.getValue().isRepositoryFolder());
      assertEquals(MANAGED, entry.getValue().getPath());
      assertEquals(AssetRepository.GLOBAL_SCOPE, entry.getValue().getScope());
      assertEquals(List.of(MANAGED), policy.removed);
      verifyNoInteractions(recycleBin);
      verify(registry, never()).changeFolder(anyString(), anyString(), any());
      verify(registry, never()).removeFolder(anyString());
   }

   @Test
   void deletingAManagedFolderPermanentlyAlsoRemovesItFromTheAssetRepository() throws Exception {
      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<ScheduleManager> schedule = noScheduledTasks())
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
            .thenReturn(assetRepository);

         objectService().deleteNodes(new TreeNodeInfo[] { folderNode(MANAGED) }, principal,
                                     false, true);
      }

      verify(assetRepository).removeFolder(any(AssetEntry.class), any(Principal.class), eq(true));
      assertEquals(List.of(MANAGED), policy.removed);
      verifyNoInteractions(recycleBin);
   }

   @Test
   void deletingAFolderThatIsNotManagedDoesNotUseTheManagedRemoval() throws Exception {
      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<ScheduleManager> schedule = noScheduledTasks())
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
            .thenReturn(assetRepository);

         objectService().deleteNodes(new TreeNodeInfo[] { folderNode(PLAIN) }, principal,
                                     false, false);
      }

      verify(assetRepository, never()).removeFolder(any(AssetEntry.class), any(Principal.class),
                                                    anyBoolean());
      assertTrue(policy.removed.isEmpty());
   }

   @Test
   void deletingAManagedFolderThatIsRegisteredInTheRegistryKeepsTheRegistryPath() throws Exception {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.isFolder(MANAGED)).thenReturn(true);
      when(repletRegistryManager.getRegistry(nullable(IdentityID.class))).thenReturn(registry);

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<ScheduleManager> schedule = noScheduledTasks())
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
            .thenReturn(assetRepository);

         objectService().deleteNodes(new TreeNodeInfo[] { folderNode(MANAGED) }, principal,
                                     false, false);
      }

      verify(assetRepository, never()).removeFolder(any(AssetEntry.class), any(Principal.class),
                                                    anyBoolean());
      assertTrue(policy.removed.isEmpty());
   }

   @Test
   void theFolderEditorKeepsAnEditableFolderForAManagedFolderThatIsRegistered() throws Exception {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.isFolder(anyString())).thenReturn(true);
      when(registry.getFolders(anyString(), anyBoolean())).thenReturn(new String[0]);

      RepositoryFolderSettingsModel model =
         folderService(registry).getSettings(MANAGED, false, null, principal);

      assertTrue(model.editable());
   }

   @Test
   void theFolderEditorRefusesAManagedPathThatNoLongerExistsInEitherStore() throws Exception {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.isFolder(anyString())).thenReturn(false);
      when(registry.getFolders(anyString(), anyBoolean())).thenReturn(new String[0]);
      when(assetRepository.containsEntry(any(AssetEntry.class))).thenReturn(false);

      assertThrows(inetsoft.util.MessageException.class, () -> {
         try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class)) {
            assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
               .thenReturn(assetRepository);
            folderService(registry).getSettings(MANAGED, false, null, principal);
         }
      });
   }

   private RepositoryFolderService folderService(RepletRegistry registry) throws Exception {
      ResourcePermissionService permissions = mock(ResourcePermissionService.class);
      when(registryManager.getName(anyString())).thenAnswer(inv -> inv.getArgument(0));
      when(repletRegistryManager.getRegistry(nullable(IdentityID.class))).thenReturn(registry);
      return new RepositoryFolderService(registryManager, permissions,
                                         mock(ContentRepositoryTreeService.class), recycleBin,
                                         repletRegistryManager);
   }

   @Test
   void theFolderEditorOpensAManagedFolderThatIsNotInTheRegistry() throws Exception {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.isFolder(anyString())).thenReturn(false);
      when(registry.getFolders(anyString(), anyBoolean())).thenReturn(new String[0]);

      when(assetRepository.containsEntry(any(AssetEntry.class))).thenReturn(true);
      RepositoryFolderSettingsModel model;

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class)) {
         assetUtil.when(() -> AssetUtil.getAssetRepository(anyBoolean()))
            .thenReturn(assetRepository);
         model = folderService(registry).getSettings(MANAGED, false, null, principal);
      }

      assertEquals(MANAGED, model.folderName());
      assertFalse(model.editable());
      assertNull(model.permissionTableModel());
   }

   @Test
   void theFolderEditorStillRefusesAFolderThatIsNeitherRegisteredNorManaged() throws Exception {
      RepletRegistry registry = mock(RepletRegistry.class);
      when(registry.isFolder(anyString())).thenReturn(false);
      when(registry.getFolders(anyString(), anyBoolean())).thenReturn(new String[0]);

      assertThrows(inetsoft.util.MessageException.class,
                   () -> folderService(registry).getSettings(PLAIN, false, null, principal));
   }
}
