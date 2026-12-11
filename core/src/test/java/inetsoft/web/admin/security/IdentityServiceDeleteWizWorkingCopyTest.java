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
package inetsoft.web.admin.security;

import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.Identity;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.MessageException;
import inetsoft.util.Tuple4;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83638: deleting a user removes the Wiz conversation working copies (the direct children of
 * the two session folders) whose only grantee the user was. A copy another identity is granted, a
 * resource outside the session folders and a rename are left alone, and a failed removal does not
 * stop the delete.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IdentityServiceDeleteWizWorkingCopyTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String VS = WizUtil.SESSION_VISUALIZATION_FOLDER + "/u1";
   private static final String WS = WizUtil.SESSION_WORKSHEET_FOLDER + "/u2";
   private final IdentityID alice = new IdentityID("alice", ORG);

   private AuthorizationProvider authz;
   private AssetRepository repository;
   private IdentityService service;

   @BeforeEach
   void setUp() {
      authz = mock(AuthorizationProvider.class);
      repository = mock(AssetRepository.class);
   }

   @Test
   void soleGranteeWorkingCopiesAreRemoved() throws Exception {
      service = newService(List.of(perm(ResourceType.REPORT, VS, "alice"),
                                   perm(ResourceType.ASSET, WS, "alice")));

      service.updateIdentityPermissions(Identity.USER, alice, null, ORG, ORG, true);

      ArgumentCaptor<AssetEntry> entries = ArgumentCaptor.forClass(AssetEntry.class);
      verify(repository, times(2)).removeSheet(entries.capture(), any(), eq(true));
      assertEquals(Set.of(VS, WS),
                   Set.of(entries.getAllValues().get(0).getPath(),
                          entries.getAllValues().get(1).getPath()));
      assertEquals(AssetEntry.Type.VIEWSHEET, entry(entries, VS).getType());
      assertEquals(AssetEntry.Type.WORKSHEET, entry(entries, WS).getType());
      verify(authz).removePermission(ResourceType.REPORT, VS, ORG);
      verify(authz).removePermission(ResourceType.ASSET, WS, ORG);
   }

   @Test
   void workingCopyWithAnotherGranteeIsKept() throws Exception {
      service = newService(List.of(perm(ResourceType.REPORT, VS, "alice", "bob")));

      service.updateIdentityPermissions(Identity.USER, alice, null, ORG, ORG, true);

      verify(repository, never()).removeSheet(any(), any(), anyBoolean());
      verify(authz, never()).removePermission(any(), anyString(), any());
   }

   @Test
   void blankPermissionOutsideTheSessionFoldersIsUntouched() throws Exception {
      service = newService(List.of(
         perm(ResourceType.REPORT, "visualization-components-x/Wiz Sessions/s1", "alice"),
         perm(ResourceType.REPORT, WizUtil.SESSION_VISUALIZATION_FOLDER, "alice"),
         perm(ResourceType.REPORT, WizUtil.SESSION_VISUALIZATION_FOLDER + "/a/b", "alice"),
         perm(ResourceType.ASSET, VS, "alice"),
         perm(ResourceType.VIEWSHEET, "vs1", "alice")));

      service.updateIdentityPermissions(Identity.USER, alice, null, ORG, ORG, true);

      verify(repository, never()).removeSheet(any(), any(), anyBoolean());
   }

   @Test
   void renameDoesNotRemoveWorkingCopies() throws Exception {
      service = newService(List.of(perm(ResourceType.REPORT, VS, "alice")));

      service.updateIdentityPermissions(Identity.USER, alice, new IdentityID("alice2", ORG),
                                        ORG, ORG, true);

      verify(repository, never()).removeSheet(any(), any(), anyBoolean());
   }

   @Test
   void removalFailureIsLoggedAndDoesNotAbortTheDelete() throws Exception {
      service = newService(List.of(perm(ResourceType.REPORT, VS, "alice"),
                                   perm(ResourceType.ASSET, WS, "alice")));
      doThrow(new MessageException("simulated")).doNothing()
         .when(repository).removeSheet(any(), any(), anyBoolean());

      assertDoesNotThrow(() -> service.updateIdentityPermissions(
         Identity.USER, alice, null, ORG, ORG, true));

      verify(repository, times(2)).removeSheet(any(), any(), anyBoolean());
      verify(authz).removePermission(ResourceType.ASSET, WS, ORG);
      // the copy that could not be removed keeps its blank permission and stays locked
      verify(authz, never()).removePermission(eq(ResourceType.REPORT), eq(VS), any());
   }

   @Test
   void emptiedAdvisoryDoesNotNameRemovedWorkingCopies() {
      service = newService(List.of(perm(ResourceType.REPORT, VS, "alice"),
                                   perm(ResourceType.VIEWSHEET, "vs1", "alice")));

      List<String> emptied = service.findEmptiedPermissions(Identity.USER, alice);

      assertEquals(1, emptied.size());
      assertTrue(emptied.get(0).contains("vs1"), emptied.toString());
   }

   private static AssetEntry entry(ArgumentCaptor<AssetEntry> entries, String path) {
      return entries.getAllValues().stream().filter(e -> path.equals(e.getPath())).findFirst()
         .orElseThrow();
   }

   private static Tuple4<ResourceType, String, String, Permission> perm(
      ResourceType type, String path, String... users)
   {
      Permission p = new Permission();
      p.setUserGrantsForOrg(ResourceAction.ADMIN, Set.of(users), ORG);
      p.updateGrantAllByOrg(ORG, true);
      return new Tuple4<>(type, ORG, path, p);
   }

   private IdentityService newService(
      List<Tuple4<ResourceType, String, String, Permission>> perms)
   {
      when(authz.getPermissions()).thenReturn(perms);
      AuthorizationChain chain = mock(AuthorizationChain.class);
      when(chain.getProviders()).thenReturn(List.of(authz));
      SecurityProvider sp = mock(SecurityProvider.class);
      Organization organization = mock(Organization.class);
      when(organization.getId()).thenReturn(ORG);
      when(sp.getOrganization(ORG)).thenReturn(organization);
      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.getSecurityProvider()).thenReturn(sp);
      when(engine.getAuthorizationChain()).thenReturn(Optional.of(chain));

      IdentityService s = mock(IdentityService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      ReflectionTestUtils.setField(s, "securityEngine", engine);
      ReflectionTestUtils.setField(s, "LOG", LoggerFactory.getLogger(IdentityService.class));
      doReturn(repository).when(s).getAssetRepository();
      return s;
   }
}
