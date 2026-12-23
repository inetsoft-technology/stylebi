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

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Without a policy bean, {@link ManagedFolderPolicy#get()} returns the community default: no
 * folder is managed, there are no extra root folders or labels, and the scope filter of the
 * composer asset tree keeps an entry for a publish request, drops it for a shared request and
 * keeps it otherwise (the result for an entry that has no scope property).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ManagedFolderPolicyDefaultTest {
   private static final String[] PATHS = { "/", "folder", "folder/sub", "", null };

   @Test
   void getReturnsTheDefaultPolicyWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultManagedFolderPolicy.class, ManagedFolderPolicy.get());
   }

   @Test
   void noFolderIsManagedOrLabeled() {
      ManagedFolderPolicy policy = ManagedFolderPolicy.get();

      for(String path : PATHS) {
         assertFalse(policy.isManagedFolder(path), String.valueOf(path));
         assertNull(policy.getFolderLabel(path), String.valueOf(path));
         assertNull(policy.getAssetTreeFolderLabel(path), String.valueOf(path));
      }
   }

   @Test
   void thereAreNoExtraRootFolders() {
      ManagedFolderPolicy policy = ManagedFolderPolicy.get();

      assertTrue(policy.getRootFolders().isEmpty());

      for(boolean shared : new boolean[] { false, true }) {
         assertTrue(policy.getAssetTreeRootFolders(shared).isEmpty(), "shared " + shared);
      }
   }

   @Test
   void removingAFolderDoesNothingElse() {
      AssetRepository repository = mock(AssetRepository.class);
      SRPrincipal principal = new SRPrincipal(new IdentityID("alice", "host-org"));

      assertDoesNotThrow(
         () -> ManagedFolderPolicy.get().afterFolderRemoved(repository, "folder", principal));
      verifyNoInteractions(repository);
   }

   @Test
   void scopeFilterKeepsPublishDropsSharedKeepsTheRest() {
      ManagedFolderPolicy policy = ManagedFolderPolicy.get();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "folder/sheet", null);

      assertTrue(policy.isVisibleInScope(entry, true, false));
      assertTrue(policy.isVisibleInScope(entry, true, true));
      assertFalse(policy.isVisibleInScope(entry, false, true));
      assertTrue(policy.isVisibleInScope(entry, false, false));
   }

   @Test
   void noEntryOrPathBelongsToASession() {
      ManagedFolderPolicy policy = ManagedFolderPolicy.get();
      AssetEntry folder = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                         "folder", null);
      AssetEntry root = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                       "/", null);

      assertFalse(policy.isSessionRootFolder(folder));
      assertFalse(policy.isSessionRootFolder(root));
      assertFalse(policy.isSessionRootFolder(null));
      assertFalse(policy.isSessionPrivateAsset(folder));
      assertFalse(policy.isSessionPrivateAsset(null));

      for(ResourceType type : new ResourceType[] { ResourceType.REPORT, ResourceType.ASSET,
                                                   ResourceType.SCRIPT, null })
      {
         for(String path : PATHS) {
            assertFalse(policy.isSessionWorkingCopyPath(type, path), type + " " + path);
         }
      }
   }

   @Test
   void noEntryOrPathIsAHiddenWorkingCopy() {
      ManagedFolderPolicy policy = ManagedFolderPolicy.get();

      for(String path : PATHS) {
         assertFalse(policy.isHiddenWorkingCopyPath(path), String.valueOf(path));

         if(path == null) {
            continue;
         }

         for(int scope : new int[] { AssetRepository.GLOBAL_SCOPE, AssetRepository.USER_SCOPE,
                                     AssetRepository.REPOSITORY_SCOPE })
         {
            for(AssetEntry.Type type : new AssetEntry.Type[] {
               AssetEntry.Type.FOLDER, AssetEntry.Type.REPOSITORY_FOLDER,
               AssetEntry.Type.VIEWSHEET, AssetEntry.Type.WORKSHEET })
            {
               AssetEntry entry = new AssetEntry(scope, type, path, null);

               for(boolean shared : new boolean[] { false, true }) {
                  assertFalse(policy.isHiddenWorkingCopy(entry, shared),
                              scope + " " + type + " " + path + " " + shared);
               }
            }
         }
      }

      assertFalse(policy.isHiddenWorkingCopy(null, false));
      assertFalse(policy.isHiddenWorkingCopy(null, true));
   }
}
