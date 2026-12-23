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

import inetsoft.mv.MVManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ScheduleClient;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.storage.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ManagedFolderPolicy;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Identity;
import inetsoft.util.*;
import inetsoft.util.audit.Audit;
import inetsoft.util.log.LogManager;
import inetsoft.web.RecycleBin;
import inetsoft.web.admin.favorites.FavoritesService;
import inetsoft.web.admin.security.user.IdentityThemeService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83638: deleting a user removes the session working copies that only the user was granted,
 * and the resources of a deleted self organization user.
 * <p>
 * The delete goes through {@code deleteIdentities}, which removes the user from the real file
 * authentication provider first. That makes the real file authorization provider strip the user
 * from every permission, so a resource the user alone was granted is already blank when the
 * permissions are updated, and the removal that is decided by a permission turning blank never
 * ran. The tests use the real providers and the real order, with a policy that treats the paths
 * under {@code sess/} as session working copies, as an extension's managed folder policy does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  PermissionMatrixOrgLifecycleTest.CopyOnReadClusterConfig.class,
                                  IdentityServiceDeleteSessionCopyTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IdentityServiceDeleteSessionCopyTest {
   private static final String ORG = "o83638";
   private static final String SELF = Organization.getSelfOrganizationID();
   private static final String PROVIDER = "Primary";
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final String VS_COPY = "sess/alice-vs";
   private static final String WS_COPY = "sess/alice-ws";
   private static final String SHARED_COPY = "sess/shared";
   private static final String PLAIN = "plain/alice-vs";

   private SecurityTestDataBuilder builder;
   private FileAuthorizationProvider authz;
   private IdentityService service;
   private AssetRepository repository;
   private DataSourceRegistry dataSourceRegistry;
   private MockedStatic<Audit> auditStatic;
   private OrganizationManager oldManager;
   private final List<String[]> keys = new ArrayList<>();

   @BeforeEach
   void setUp() throws Exception {
      oldManager = (OrganizationManager)
         ReflectionTestUtils.getField(OrganizationManager.class, "instance");
      // the enterprise manager keeps the case of the self organization id
      ReflectionTestUtils.setField(OrganizationManager.class, "instance", new CaseKeepingManager());

      builder = SecurityTestDataBuilder.create()
         .withMultiTenant("true")
         .addOrg("O83638", ORG)
         .addOrg("Self Organization", SELF)
         .addUser("alice", ORG, "pw")
         .addUser("carol", ORG, "pw")
         .addUser("dave", ORG, "pw")
         .addUser("alice", SELF, "pw")
         .addUser("dave", SELF, "pw")
         .setup();

      SecurityEngine engine = SecurityEngine.getSecurity();
      authz = (FileAuthorizationProvider) engine.getAuthorizationChain().get().getProviders().get(0);
      ThreadContext.setPrincipal(builder.principalOf("dave", ORG));

      SecurityEngine serviceEngine = mock(SecurityEngine.class, AdditionalAnswers.delegatesTo(engine));
      doReturn(true).when(serviceEngine).checkPermission(
         any(Principal.class), any(ResourceType.class), anyString(), any(ResourceAction.class));
      dataSourceRegistry = mock(DataSourceRegistry.class);

      service = spy(new IdentityService(
         serviceEngine, engine.getSecurityProvider(), mock(IdentityThemeService.class),
         mock(AuthenticationService.class), mock(BlobStorageManager.class),
         mock(FavoritesService.class), mock(Cluster.class), mock(MVManager.class),
         mock(DataCycleManager.class), dataSourceRegistry, mock(LogManager.class),
         mock(LicenseManager.class), mock(ScheduleManager.class), mock(IndexedStorage.class),
         Optional.empty(), mock(ScheduleClient.class), mock(CustomThemesManager.class),
         mock(SessionLicenseServiceProvider.class), mock(DashboardRegistryManager.class),
         mock(LibManagerProvider.class), mock(DashboardManager.class),
         mock(PortalThemesManager.class), mock(RecycleBin.class), mock(DataSpace.class),
         mock(DependencyStorageService.class), mock(ExternalStorageService.class),
         mock(XRepository.class), mock(RepletRegistryManager.class), Optional.empty()));
      repository = mock(AssetRepository.class);
      doReturn(repository).when(service).getAssetRepository();

      Audit audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);
      Tool.clearUserMessage();
   }

   @AfterEach
   void tearDown() throws Exception {
      Tool.clearUserMessage();
      auditStatic.close();
      ThreadContext.setPrincipal(null);
      ThreadContext.setContextPrincipal(null);

      for(String[] key : keys) {
         authz.removePermission(ResourceType.valueOf(key[0]), key[1], key[2]);
      }

      builder.teardown();
      ReflectionTestUtils.setField(OrganizationManager.class, "instance", oldManager);
   }

   // a viewsheet copy only alice was granted (what an extension's creator-only grant writes)
   @Test
   void deleteUser_removesViewsheetCopyOnlyTheUserWasGranted() throws Exception {
      grant(ResourceType.REPORT, VS_COPY, ORG, "alice");
      assertNotNull(authz.getPermission(ResourceType.REPORT, VS_COPY, ORG), "precondition");

      delete(ALICE);

      verify(repository).removeSheet(entry(AssetEntry.Type.VIEWSHEET, VS_COPY, ORG), null, true);
      assertNull(authz.getPermission(ResourceType.REPORT, VS_COPY, ORG),
                 "the permission of the removed copy must be removed");
   }

   @Test
   void deleteUser_removesWorksheetCopyOnlyTheUserWasGranted() throws Exception {
      grant(ResourceType.ASSET, WS_COPY, ORG, "alice");

      delete(ALICE);

      verify(repository).removeSheet(entry(AssetEntry.Type.WORKSHEET, WS_COPY, ORG), null, true);
      assertNull(authz.getPermission(ResourceType.ASSET, WS_COPY, ORG));
   }

   // another user may still open the copy, so it is kept, without the deleted user
   @Test
   void deleteUser_keepsCopyWithAnotherGrantee() throws Exception {
      grant(ResourceType.REPORT, SHARED_COPY, ORG, "alice", "carol");

      delete(ALICE);

      verify(repository, never()).removeSheet(any(AssetEntry.class), any(), anyBoolean());
      Permission perm = authz.getPermission(ResourceType.REPORT, SHARED_COPY, ORG);
      assertNotNull(perm);
      assertEquals(1, perm.getAllUserGrants(ResourceAction.ADMIN).size());
      assertEquals("carol",
                   perm.getAllUserGrants(ResourceAction.ADMIN).iterator().next().getName());
   }

   // a copy granted to a role too is kept
   @Test
   void deleteUser_keepsCopyWithARoleGrant() throws Exception {
      grant(ResourceType.REPORT, SHARED_COPY, ORG, "alice");
      Permission perm = authz.getPermission(ResourceType.REPORT, SHARED_COPY, ORG);
      perm.setRoleGrantsForOrg(ResourceAction.READ, Set.of("viewer"), ORG);
      authz.setPermission(ResourceType.REPORT, SHARED_COPY, perm, ORG);

      delete(ALICE);

      verify(repository, never()).removeSheet(any(AssetEntry.class), any(), anyBoolean());
   }

   // only a session working copy is removed with its user
   @Test
   void deleteUser_keepsOrdinaryResourceOnlyTheUserWasGranted() throws Exception {
      grant(ResourceType.REPORT, PLAIN, ORG, "alice");

      delete(ALICE);

      verify(repository, never()).removeSheet(any(AssetEntry.class), any(), anyBoolean());
      assertNotNull(authz.getPermission(ResourceType.REPORT, PLAIN, ORG));
   }

   // a failed removal keeps the copy locked: its blank permission is kept
   @Test
   void deleteUser_failedSheetRemovalKeepsBlankPermission() throws Exception {
      grant(ResourceType.REPORT, VS_COPY, ORG, "alice");
      doThrow(new RuntimeException("boom")).when(repository)
         .removeSheet(any(AssetEntry.class), any(), anyBoolean());

      delete(ALICE);

      Permission perm = authz.getPermission(ResourceType.REPORT, VS_COPY, ORG);
      assertNotNull(perm);
      assertTrue(perm.isBlank());
   }

   // the same order removes the resources of a deleted self organization user
   @Test
   void deleteSelfUser_removesDataSourceOnlyTheUserWasGranted() throws Exception {
      IdentityID alice = new IdentityID("alice", SELF);
      grant(ResourceType.DATA_SOURCE, "ds83638", SELF, "alice");
      ThreadContext.setPrincipal(builder.principalOf("dave", SELF));

      delete(alice);

      verify(dataSourceRegistry).removeDataSource("ds83638");
   }

   // a resource whose removal throws must not stop the other resources or the rest of the delete
   @Test
   void deleteSelfUser_failedResourceRemovalDoesNotStopTheDelete() throws Exception {
      IdentityID alice = new IdentityID("alice", SELF);
      grant(ResourceType.DATA_SOURCE, "ds83638a", SELF, "alice");
      grant(ResourceType.DATA_SOURCE, "ds83638b", SELF, "alice");
      ThreadContext.setPrincipal(builder.principalOf("dave", SELF));
      doThrow(new IllegalStateException("boom")).when(dataSourceRegistry)
         .removeDataSource("ds83638a");

      List<String> warnings = delete(alice);

      assertEquals(List.of(), warnings, "the delete must complete without a failure");
      verify(dataSourceRegistry).removeDataSource("ds83638a");
      verify(dataSourceRegistry).removeDataSource("ds83638b");
   }

   private void grant(ResourceType type, String path, String org, String... users) {
      Permission permission = new Permission();
      permission.setUserGrantsForOrg(ResourceAction.ADMIN, new HashSet<>(Arrays.asList(users)), org);
      permission.updateGrantAllByOrg(org, true);
      authz.setPermission(type, path, permission, org);
      keys.add(new String[] { type.name(), path, org });
   }

   private List<String> delete(IdentityID id) {
      IdentityModel model = IdentityModel.builder().identityID(id).type(Identity.USER).build();
      return service.deleteIdentities(new IdentityModel[] { model }, PROVIDER,
                               builder.principalOf("dave", id.orgID));
   }

   private static AssetEntry entry(AssetEntry.Type type, String path, String org) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, org);
   }

   static class CaseKeepingManager extends OrganizationManager {
      @Override
      public String getCurrentOrgID() {
         return getCurrentOrgID((XPrincipal) ThreadContext.getContextPrincipal());
      }

      @Override
      public String getCurrentOrgID(Principal principal) {
         return super.getCurrentOrgID(principal);
      }
   }

   @Configuration
   static class Beans {
      @Bean
      @Primary
      public ManagedFolderPolicy sessionCopyPolicy() {
         ManagedFolderPolicy policy = mock(ManagedFolderPolicy.class);
         when(policy.isSessionWorkingCopyPath(any(ResourceType.class), anyString()))
            .thenAnswer(inv -> inv.<String>getArgument(1).startsWith("sess/"));
         return policy;
      }
   }
}
