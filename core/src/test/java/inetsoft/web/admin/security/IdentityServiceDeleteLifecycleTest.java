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

import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.CustomThemesManagerMocks;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.util.Identity;
import inetsoft.util.Catalog;
import inetsoft.util.IndexedStorage;
import inetsoft.util.ThreadContext;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.admin.favorites.FavoritesService;
import inetsoft.web.admin.security.user.IdentityThemeService;
import inetsoft.web.admin.security.IdentityLifecycleObserver.*;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84174: {@link IdentityService#deleteIdentities} announces the delete of a user or an
 * organization to the {@link IdentityLifecycleObserver} and settles it from what the provider
 * shows afterwards, not from the exception: the loop of deleteIdentities swallows every one. The
 * service is built without its dependencies, so a delete that goes on to the cleanup fails there;
 * that is the case of an operation that took effect and then threw.
 */
@Tag("core")
class IdentityServiceDeleteLifecycleTest {
   private final Set<IdentityID> users = new LinkedHashSet<>();
   private final Set<String> orgs = new HashSet<>();
   private final List<String> events = new ArrayList<>();
   private final List<String> batches = new ArrayList<>();
   private boolean observerThrows;
   private IdentityService service;
   private EditableAuthenticationProvider provider;
   private CustomThemesManager themesManager;
   private FavoritesService favoritesService;
   private Principal principal;
   private MockedStatic<SUtil> sutil;
   private MockedStatic<Audit> audit;
   private MockedStatic<SecurityEngine> securityEngineStatic;
   private MockedStatic<UserEnv> userEnv;
   private MockedStatic<AutoSaveUtils> autoSave;
   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<OrgOperationJournal> journalStatic;
   private Principal oldThreadPrincipal;

   @BeforeEach
   void setUp() throws Exception {
      provider = mock(EditableAuthenticationProvider.class);
      when(provider.getUser(any(IdentityID.class))).thenAnswer(inv ->
         users.contains(inv.<IdentityID>getArgument(0)) ?
            new FSUser(inv.<IdentityID>getArgument(0)) : null);
      when(provider.getOrganization(anyString())).thenAnswer(inv ->
         orgs.contains(inv.<String>getArgument(0)) ?
            new FSOrganization(inv.<String>getArgument(0)) : null);
      doAnswer(inv -> {
         users.remove(inv.<IdentityID>getArgument(0));
         return null;
      }).when(provider).removeUser(any(IdentityID.class));
      doAnswer(inv -> {
         orgs.remove(inv.<String>getArgument(0));
         return null;
      }).when(provider).removeOrganization(anyString());
      when(provider.getProviderName()).thenReturn(PROVIDER);
      when(provider.getUsers(any(IdentityID.class))).thenReturn(new IdentityID[0]);
      when(provider.getUsers()).thenAnswer(inv -> users.toArray(new IdentityID[0]));
      when(provider.getGroups()).thenReturn(new IdentityID[0]);
      when(provider.getRoles()).thenReturn(new IdentityID[0]);

      AuthenticationChain chain = mock(AuthenticationChain.class);
      when(chain.getProviders()).thenReturn(List.of(provider));
      SecurityProvider securityProvider = mock(SecurityProvider.class);
      when(securityProvider.getAuthenticationProvider()).thenReturn(chain);

      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class), any(ResourceType.class),
                                          anyString(), any(ResourceAction.class)))
         .thenReturn(true);

      themesManager = mock(CustomThemesManager.class);
      CustomThemesManagerMocks.applyUpdates(themesManager);
      favoritesService = mock(FavoritesService.class);

      service = mock(IdentityService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      ReflectionTestUtils.setField(service, "securityEngine", securityEngine);
      ReflectionTestUtils.setField(service, "securityProvider", securityProvider);
      ReflectionTestUtils.setField(service, "themeService",
                                   new IdentityThemeService(themesManager));
      ReflectionTestUtils.setField(service, "cluster", mock(Cluster.class));
      ReflectionTestUtils.setField(service, "sessionLicenseServiceProvider",
                                   mock(SessionLicenseServiceProvider.class));
      ReflectionTestUtils.setField(service, "dashboardManager", mock(DashboardManager.class));
      ReflectionTestUtils.setField(service, "scheduleManager", mock(ScheduleManager.class));
      ReflectionTestUtils.setField(service, "repletRegistryManager",
                                   mock(RepletRegistryManager.class));
      ReflectionTestUtils.setField(service, "dashboardRegistryManager",
                                   mock(DashboardRegistryManager.class));
      ReflectionTestUtils.setField(service, "indexedStorage", mock(IndexedStorage.class));
      ReflectionTestUtils.setField(service, "favoritesService", favoritesService);
      // LOG is a final instance field set by the constructor, which the mock bypasses
      ReflectionTestUtils.setField(service, "LOG", LoggerFactory.getLogger(IdentityService.class));

      // the permission cleanup is covered elsewhere and is not what these tests are about
      doNothing().when(service).updateIdentityPermissions(anyInt(), any(), any(), any(), any(),
                                                          anyBoolean());
      XRepository xRepository = mock(XRepository.class);
      when(xRepository.getDataSourceNames()).thenReturn(new String[0]);
      ReflectionTestUtils.setField(service, "xRepository", xRepository);
      doReturn(new RecordingObserver()).when(service).lifecycleObserver();
      doReturn(mock(IdentityInfo.class)).when(service).getIdentityInfo(any(), anyInt(), any());

      principal = mock(Principal.class);
      when(principal.getName()).thenReturn(new IdentityID("admin", HOST_ORG).convertToKey());

      sutil = mockStatic(SUtil.class);
      sutil.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), any(), anyString()))
         .thenAnswer(inv -> new ActionRecord());
      audit = mockStatic(Audit.class);
      audit.when(Audit::getInstance).thenReturn(mock(Audit.class));
      securityEngineStatic = mockStatic(SecurityEngine.class);
      userEnv = mockStatic(UserEnv.class);
      // no unfinished id change, an organization delete checks for one (Bug #85358)
      OrgOperationJournal journal = mock(OrgOperationJournal.class);
      journalStatic = mockStatic(OrgOperationJournal.class);
      journalStatic.when(OrgOperationJournal::getInstance).thenReturn(journal);
      autoSave = mockStatic(AutoSaveUtils.class);
      OrganizationManager orgManager = mock(OrganizationManager.class);
      when(orgManager.isSiteAdmin(any(Principal.class))).thenReturn(true);
      orgManagerStatic = mockStatic(OrganizationManager.class);
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);

      // the group delete branch removes the group from the calling principal
      XPrincipal threadPrincipal = mock(XPrincipal.class);
      when(threadPrincipal.getGroups()).thenReturn(new String[0]);
      oldThreadPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(threadPrincipal);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setPrincipal(oldThreadPrincipal);
      orgManagerStatic.close();
      autoSave.close();
      userEnv.close();
      journalStatic.close();
      securityEngineStatic.close();
      audit.close();
      sutil.close();
   }


   @Test
   void deleteUser_removedThenCleanupThrows_commit() {
      IdentityID bob = addUser("bob");

      delete(bob, Identity.USER);

      assertFalse(users.contains(bob), "the user is removed");
      assertEquals(List.of("begin DELETE USER " + bob.convertToKey(),
                           "commit " + bob.convertToKey()), events);
   }

   @Test
   void deleteUser_unknownUser_noEvent() {
      delete(new IdentityID("ghost", ORG_A), Identity.USER);

      assertEquals(List.of(), events);
   }

   @Test
   void deleteUser_selfDelete_noEvent() {
      IdentityID admin = addUser("admin");
      when(principal.getName()).thenReturn(admin.convertToKey());

      List<String> warnings = delete(admin, Identity.USER);

      assertFalse(warnings.isEmpty());
      assertTrue(users.contains(admin));
      assertEquals(List.of(), events, "a guard that skips the identity never begins");
   }

   @Test
   void deleteUser_removalFails_abort() {
      IdentityID bob = addUser("bob");
      doThrow(new IllegalStateException("provider unavailable"))
         .when(provider).removeUser(bob);

      delete(bob, Identity.USER);

      assertTrue(users.contains(bob));
      assertEquals(List.of("begin DELETE USER " + bob.convertToKey(),
                           "abort " + bob.convertToKey()), events);
   }

   // a timed-out write may still land, so the record is left for the recovery sweep
   @Test
   void deleteUser_removalTimesOut_neitherCommitNorAbort() {
      IdentityID bob = addUser("bob");
      doThrow(new IllegalStateException(new java.util.concurrent.TimeoutException()))
         .when(provider).removeUser(bob);

      delete(bob, Identity.USER);

      assertEquals(List.of("begin DELETE USER " + bob.convertToKey()), events);
   }

   @Test
   void deleteUser_providerReadFailsAfterwards_neitherCommitNorAbort() {
      IdentityID bob = addUser("bob");
      doAnswer(inv -> {
         when(provider.getUser(bob)).thenThrow(new IllegalStateException("read failed"));
         throw new IllegalStateException("provider unavailable");
      }).when(provider).removeUser(bob);

      delete(bob, Identity.USER);

      assertEquals(List.of("begin DELETE USER " + bob.convertToKey()), events);
   }

   @Test
   void deleteUser_observerThrows_userStillDeleted() {
      IdentityID bob = addUser("bob");
      observerThrows = true;

      delete(bob, Identity.USER);

      assertFalse(users.contains(bob));
   }

   @Test
   void deleteOrganization_removedThenCleanupThrows_commit() {
      orgs.add(ORG_A);

      List<String> warnings = delete(new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION);

      assertFalse(orgs.contains(ORG_A), warnings::toString);
      assertEquals(List.of("begin DELETE ORGANIZATION " + ORG_A, "commit " + ORG_A), events);
   }

   @Test
   void deleteOrganization_unknownOrganization_noEvent() {
      delete(new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION);

      assertEquals(List.of(), events);
   }

   @Test
   void deleteOrganization_nothingRemoved_abort() {
      orgs.add(ORG_A);
      IdentityID bob = addUser("bob");
      doThrow(new IllegalStateException("provider unavailable"))
         .when(provider).removeOrganization(ORG_A);

      delete(new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION);

      assertTrue(orgs.contains(ORG_A));
      assertTrue(users.contains(bob));
      assertEquals(List.of("begin DELETE ORGANIZATION " + ORG_A, "abort " + ORG_A), events);
   }

   // one member is gone and the organization stays: the sweep and the probe decide
   @Test
   void deleteOrganization_partialDelete_neitherCommitNorAbort() {
      orgs.add(ORG_A);
      IdentityID bob = addUser("bob");
      addUser("alice");
      doAnswer(inv -> {
         users.remove(bob);
         throw new IllegalStateException("one member could not be removed");
      }).when(provider).removeOrganization(ORG_A);

      delete(new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION);

      assertTrue(orgs.contains(ORG_A));
      assertEquals(List.of("begin DELETE ORGANIZATION " + ORG_A), events);
   }

   // one request, one batch id: an observer can stop trying after the first failure of it
   @Test
   void bulkDelete_shareOneBatchId_requestsDiffer() {
      IdentityID bob = addUser("bob");
      IdentityID alice = addUser("alice");
      IdentityID carol = addUser("carol");

      service.deleteIdentities(new IdentityModel[] { model(bob), model(alice) }, PROVIDER, principal);
      service.deleteIdentities(new IdentityModel[] { model(carol) }, PROVIDER, principal);

      assertEquals(3, batches.size());
      assertNotNull(batches.get(0));
      assertEquals(batches.get(0), batches.get(1));
      assertNotEquals(batches.get(1), batches.get(2));
   }

   @Test
   void defaultObserver_userDelete_readsLessThanAnObserver() {
      doReturn(IdentityLifecycleObserver.DEFAULT).when(service).lifecycleObserver();
      IdentityID bob = addUser("bob");
      delete(bob, Identity.USER);
      int withDefault = getUserCalls();
      assertEquals(List.of(), events);

      clearInvocations(provider);
      doReturn(new RecordingObserver()).when(service).lifecycleObserver();
      IdentityID alice = addUser("alice");
      delete(alice, Identity.USER);

      assertTrue(withDefault < getUserCalls(), "the default observer must read less");
   }

   private int getUserCalls() {
      return (int) mockingDetails(provider).getInvocations().stream()
         .filter(i -> i.getMethod().getName().equals("getUser")).count();
   }

   private static IdentityModel model(IdentityID id) {
      return IdentityModel.builder().identityID(id).type(Identity.USER).build();
   }

   // a group of the organization is gone and the organization stays: a partial delete
   @Test
   void deleteOrganization_onlyAGroupGone_neitherCommitNorAbort() {
      orgs.add(ORG_A);
      IdentityID group = new IdentityID("g1", ORG_A);
      when(provider.getGroups()).thenReturn(new IdentityID[] { group });
      when(provider.getGroup(group)).thenReturn(new FSGroup(group));
      doAnswer(inv -> {
         when(provider.getGroup(group)).thenReturn(null);
         throw new IllegalStateException("one member could not be removed");
      }).when(provider).removeOrganization(ORG_A);

      delete(new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION);

      assertEquals(List.of("begin DELETE ORGANIZATION " + ORG_A), events);
   }

   private IdentityID addUser(String name) {
      IdentityID id = new IdentityID(name, ORG_A);
      users.add(id);
      return id;
   }

   private List<String> delete(IdentityID id, int type) {
      IdentityModel model = IdentityModel.builder().identityID(id).type(type).build();
      return service.deleteIdentities(new IdentityModel[] { model }, PROVIDER, principal);
   }

   private final class RecordingObserver implements IdentityLifecycleObserver {
      @Override
      public Handle begin(Intent intent) {
         if(observerThrows) {
            throw new IllegalStateException("observer down");
         }

         batches.add(intent.batchId());
         events.add("begin " + intent.kind() + " " + intent.type() + " " + intent.oldId());
         return new NoopHandle(intent);
      }

      @Override
      public void commit(Handle handle, java.util.function.Predicate<String> existsUnderNewId) {
         if(observerThrows) {
            throw new IllegalStateException("observer down");
         }

         events.add("commit " + handle.intent().oldId());
      }

      @Override
      public void abort(Handle handle) {
         if(observerThrows) {
            throw new IllegalStateException("observer down");
         }

         events.add("abort " + handle.intent().oldId());
      }
   }

   private static final String PROVIDER = "Primary";
   private static final String HOST_ORG = "host-org";
   private static final String ORG_A = "orga";
}
