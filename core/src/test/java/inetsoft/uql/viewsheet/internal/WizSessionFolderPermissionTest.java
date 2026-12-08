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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The folders of conversation working copies and the creator-only permission of the resources. */
@Tag("core")
class WizSessionFolderPermissionTest {
   private static final String ORG = "host-org";

   private static AssetEntry entry(int scope, AssetEntry.Type type, String path) {
      return new AssetEntry(scope, type, path, null, ORG);
   }

   @Test
   void onlyTheTwoFoldersThemselvesAreSessionRoots() {
      for(String root : new String[] { WizUtil.SESSION_VISUALIZATION_FOLDER,
                                       WizUtil.SESSION_WORKSHEET_FOLDER })
      {
         assertTrue(WizUtil.isSessionRootFolder(
            entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, root)));
         assertTrue(WizUtil.isSessionRootFolder(
            entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, root)));
         // a resource inside the folder is not the folder
         assertFalse(WizUtil.isSessionRootFolder(
            entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, root + "/uuid")));
         assertFalse(WizUtil.isSessionRootFolder(
            entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, root + "/sub")));
         assertFalse(WizUtil.isSessionRootFolder(
            entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, root + "x")));
      }

      assertFalse(WizUtil.isSessionRootFolder(
         entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, "Examples")));
      assertFalse(WizUtil.isSessionRootFolder(null));
   }

   @Test
   void theComponentFoldersAreNotSessionRoots() {
      assertFalse(WizUtil.isSessionRootFolder(entry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.REPOSITORY_FOLDER,
         "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c")));
      assertFalse(WizUtil.isSessionRootFolder(entry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.FOLDER, "worksheet-components-e5c7a1b2")));
   }

   private static Permission grant(AssetEntry entry, ResourceType expected, String user) {
      SecurityEngine engine = mock(SecurityEngine.class);
      Principal creator = () -> new IdentityID(user, ORG).convertToKey();

      try(MockedStatic<SecurityEngine> security = mockStatic(SecurityEngine.class)) {
         security.when(SecurityEngine::getSecurity).thenReturn(engine);
         WizUtil.grantCreatorOnly(entry, creator);
      }

      ArgumentCaptor<Permission> captor = ArgumentCaptor.forClass(Permission.class);
      verify(engine).setPermission(eq(expected), eq(entry.getPath()), captor.capture());
      return captor.getValue();
   }

   @Test
   void aSessionViewsheetIsGrantedToItsCreatorOnly() {
      AssetEntry viewsheet = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                   WizUtil.SESSION_VISUALIZATION_FOLDER + "/uuid");
      Permission permission = grant(viewsheet, ResourceType.REPORT, "alice");

      Set<String> admins = permission.getOrgScopedUserGrants(ResourceAction.ADMIN, ORG).stream()
         .map(i -> i.name).collect(Collectors.toSet());
      assertEquals(Set.of("alice"), admins);
      // an explicit permission: nothing is derived from the parent folder
      assertTrue(permission.hasOrgEditedGrantAll(ORG));
      // nobody else, in any identity kind
      assertTrue(permission.getOrgScopedGroupGrants(ResourceAction.ADMIN, ORG).isEmpty());
      assertTrue(permission.getOrgScopedRoleGrants(ResourceAction.ADMIN, ORG).isEmpty());
   }

   @Test
   void aSessionWorksheetIsGrantedAsAnAsset() {
      AssetEntry worksheet = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                   WizUtil.SESSION_WORKSHEET_FOLDER + "/uuid");
      Permission permission = grant(worksheet, ResourceType.ASSET, "bob");

      assertEquals(Set.of("bob"),
                   permission.getOrgScopedUserGrants(ResourceAction.ADMIN, ORG).stream()
                      .map(i -> i.name).collect(Collectors.toSet()));
   }

   @Test
   void theFirstUseCreatesTheRootFolderWithoutCheckingTheGlobalRoot() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry folder = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                WizUtil.SESSION_WORKSHEET_FOLDER);
      Principal user = mock(Principal.class);
      boolean[] ignored = new boolean[1];
      // the real engine checks WRITE on "/" in addFolder, which this flag skips
      doAnswer(inv -> {
         ignored[0] = AssetRepository.IGNORE_PERM.get();
         return null;
      }).when(repository).addFolder(folder, user);

      WizUtil.ensureSessionRootFolder(repository, folder, user);

      assertTrue(ignored[0], "the folder is created with the permission check skipped");
      assertFalse(AssetRepository.IGNORE_PERM.get(), "the flag is restored afterwards");
   }

   @Test
   void anExistingRootFolderIsLeftAlone() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry folder = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                                WizUtil.SESSION_VISUALIZATION_FOLDER);
      when(repository.containsEntry(folder)).thenReturn(true);

      WizUtil.ensureSessionRootFolder(repository, folder, mock(Principal.class));

      verify(repository, never()).addFolder(any(), any());
   }

   @Test
   void aFailedCreationIsRethrownUnlessAnotherRequestCreatedTheFolder() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry folder = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
                                WizUtil.SESSION_WORKSHEET_FOLDER);
      Principal user = mock(Principal.class);
      doThrow(new IllegalStateException("boom")).when(repository).addFolder(folder, user);

      assertThrows(IllegalStateException.class,
                   () -> WizUtil.ensureSessionRootFolder(repository, folder, user));
      assertFalse(AssetRepository.IGNORE_PERM.get(), "the flag is restored after a failure");

      when(repository.containsEntry(folder)).thenReturn(false, true);
      WizUtil.ensureSessionRootFolder(repository, folder, user);
   }

   @Test
   void onlyASessionRootFolderMaySkipTheCheck() {
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry other = entry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, "Examples");

      assertThrows(IllegalArgumentException.class,
                   () -> WizUtil.ensureSessionRootFolder(repository, other, mock(Principal.class)));
   }
}
