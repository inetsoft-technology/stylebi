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
package inetsoft.uql.asset;

import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Removing a repository folder that was created through the repository tree (registered in the
 * replet registry and in the asset repository) and one created directly in the asset repository
 * (not registered). Runs on the real RepletEngine and the real org registry.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RepositoryFolderRemoverTest {
   @BeforeEach
   void setUp() throws Exception {
      savedPrincipal = ThreadContext.getContextPrincipal();
      // the callers have checked the delete permission; the test principal has no grants
      AssetRepository.IGNORE_PERM.set(true);
      engine = (RepletEngine) SUtil.getRepletRepository();
      registry = RepletRegistryManager.getInstance().getRegistry();
      registry.addPropertyChangeListener(engine);
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         for(String folder : List.of(ROOT + "/composer", ROOT + "/direct", ROOT)) {
            if(registry.isFolder(folder)) {
               registry.removeFolder(folder, true, false);
            }

            AssetEntry asset = assetFolder(folder);

            if(engine.containsEntry(asset)) {
               engine.removeFolder(asset, null, true);
            }
         }

         registry.save();
      }
      finally {
         AssetRepository.IGNORE_PERM.remove();
         ThreadContext.setContextPrincipal(savedPrincipal);
      }
   }

   /**
    * A folder created like the Composer's New Folder is registered, and the asset repository
    * refuses to remove it directly.
    */
   @Test
   void removesFolderCreatedThroughTheRepositoryTree() throws Exception {
      String path = ROOT + "/composer";
      composerNewFolder(ROOT, "composer");
      assertTrue(registry.isFolder(path));
      assertTrue(engine.containsEntry(assetFolder(path)));

      MessageException refused = assertThrows(
         MessageException.class, () -> engine.removeFolder(assetFolder(path), admin(), true));
      assertNotNull(refused.getMessage());
      assertTrue(engine.containsEntry(assetFolder(path)));

      RepositoryFolderRemover.removeFolder(engine, assetFolder(path), admin());

      assertFalse(registry.isFolder(path));
      assertFalse(engine.containsEntry(assetFolder(path)));
   }

   /**
    * A folder created directly in the asset repository is not registered and is removed directly.
    */
   @Test
   void removesFolderCreatedDirectlyInTheAssetRepository() throws Exception {
      String path = ROOT + "/direct";
      AssetEntry entry = assetFolder(path);
      engine.addFolder(entry, admin());
      assertFalse(registry.isFolder(path));
      assertTrue(engine.containsEntry(entry));

      RepositoryFolderRemover.removeFolder(engine, entry, admin());

      assertFalse(engine.containsEntry(entry));
   }

   /**
    * Registering a folder registers its ancestors too, so an ancestor created directly in the asset
    * repository can be registered and is removed through the registry. The deciding fact is the
    * registry, not who created the folder.
    */
   @Test
   void removesAnAncestorThatTheRegistrationOfAChildRegistered() throws Exception {
      AssetEntry root = assetFolder(ROOT);
      engine.addFolder(root, admin());
      assertFalse(registry.isFolder(ROOT));

      composerNewFolder(ROOT, "composer");
      assertTrue(registry.isFolder(ROOT));

      RepositoryFolderRemover.removeFolder(engine, root, admin());

      assertFalse(registry.isFolder(ROOT));
      assertFalse(registry.isFolder(ROOT + "/composer"));
      assertFalse(engine.containsEntry(root));
      assertFalse(engine.containsEntry(assetFolder(ROOT + "/composer")));
   }

   /**
    * When the registry cannot be reached the folder is removed directly, as it was before.
    */
   @Test
   void removesDirectlyWhenTheRegistryCannotBeReached() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry entry = assetFolder(ROOT + "/direct");
      Principal admin = admin();

      try(MockedStatic<RepletRegistryManager> mocked = mockStatic(RepletRegistryManager.class)) {
         mocked.when(RepletRegistryManager::getInstance)
            .thenThrow(new IllegalStateException("no registry"));
         RepositoryFolderRemover.removeFolder(repository, entry, admin);
      }

      verify(repository).removeFolder(entry, admin, true);
      verify(repository, never()).containsEntry(any());
   }

   /**
    * Creates a folder the way the Composer's New Folder does (AddFolderController).
    */
   private void composerNewFolder(String parent, String name) throws Exception {
      // the context's SecurityEngine is itself a mock; delegate everything but checkPermission
      SecurityEngine context = SecurityEngine.getSecurity();
      SecurityEngine security = mock(SecurityEngine.class, delegatesTo(context));
      doReturn(true).when(security).checkPermission(any(), any(ResourceType.class), anyString(),
                                                    any(ResourceAction.class));

      try(MockedStatic<SecurityEngine> mocked =
             mockStatic(SecurityEngine.class, CALLS_REAL_METHODS))
      {
         mocked.when(SecurityEngine::getSecurity).thenReturn(security);
         engine.addFolder(new RepositoryEntry(parent, RepositoryEntry.FOLDER), name, null, null,
                          admin());
      }
   }

   private static AssetEntry assetFolder(String folder) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                            folder, null);
   }

   private static Principal admin() {
      String org = Organization.getDefaultOrganizationID();
      return new SRPrincipal(new IdentityID("admin", org),
                             new IdentityID[] { new IdentityID("Administrator", null) },
                             new String[0], org, 1L);
   }

   private static final String ROOT = "zz84372Root";

   private RepletEngine engine;
   private RepletRegistry registry;
   private Principal savedPrincipal;
}
