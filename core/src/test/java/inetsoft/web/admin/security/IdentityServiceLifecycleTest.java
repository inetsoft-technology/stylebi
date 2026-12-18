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
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.CustomThemesManagerMocks;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseManager;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.util.Identity;
import inetsoft.util.*;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.admin.favorites.FavoritesService;
import inetsoft.web.admin.security.user.IdentityThemeService;
import inetsoft.web.admin.security.IdentityLifecycleObserver.*;
import inetsoft.web.admin.security.user.EditOrganizationPaneModel;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84174: the identity operations of {@link IdentityService} that remove or rename a user are
 * announced to the {@link IdentityLifecycleObserver} before the first write and settled once the
 * provider shows what happened: commit when the operation took effect (even if a later cleanup
 * step threw), abort when it did not, nothing when it cannot be told. An observer that throws
 * never breaks the operation, and an organization id change reports its dropped users with the id
 * change instead of one by one.
 * <p>
 * Set up like {@link IdentityServiceOrgMemberRemovalTest}, with a provider whose users are kept
 * in a set, so that a removal or a rename shows in what the provider reads afterwards.
 */
@Tag("core")
class IdentityServiceLifecycleTest {
   private IdentityService service;
   private EditableAuthenticationProvider provider;
   private CustomThemesManager themesManager;
   private FavoritesService favoritesService;
   private ScheduleManager scheduleManager;
   private DashboardManager dashboardManager;
   private RepletRegistryManager repletRegistryManager;
   private DashboardRegistryManager dashboardRegistryManager;
   private IndexedStorage indexedStorage;
   private AuthenticationService authenticationService;
   private SessionLicenseManager sessionLicenseManager;
   private Cluster cluster;
   private OrganizationManager organizationManager;
   private MockedStatic<OrganizationManager> organizationManagerStatic;
   private MockedStatic<UserEnv> userEnv;
   private MockedStatic<AutoSaveUtils> autoSave;
   private java.security.Principal oldThreadPrincipal;
   private java.security.Principal requester;
   private final List<IdentityID> users = new ArrayList<>();
   private final List<IdentityID> groups = new ArrayList<>();
   private final List<IdentityID> roles = new ArrayList<>();
   private final Set<SRPrincipal> sessions = new HashSet<>();

   private final Set<IdentityID> present = new HashSet<>();
   private final List<String> events = new ArrayList<>();
   private final List<Intent> intents = new ArrayList<>();
   private java.util.function.Predicate<String> lastPredicate;
   private final Map<String, Handle> handles = new HashMap<>();
   private boolean observerThrows;

   @BeforeEach
   void setUp() {
      provider = mock(EditableAuthenticationProvider.class);
      when(provider.getUser(any(IdentityID.class))).thenAnswer(inv ->
         present.contains(inv.<IdentityID>getArgument(0)) ?
            new FSUser(inv.<IdentityID>getArgument(0)) : null);
      doAnswer(inv -> {
         present.remove(inv.<IdentityID>getArgument(0));
         return null;
      }).when(provider).removeUser(any(IdentityID.class));
      when(provider.getUsers()).thenAnswer(inv -> users.toArray(new IdentityID[0]));
      when(provider.getGroups()).thenAnswer(inv -> groups.toArray(new IdentityID[0]));
      when(provider.getRoles()).thenAnswer(inv -> roles.toArray(new IdentityID[0]));

      SecurityProvider securityProvider = mock(SecurityProvider.class);
      when(securityProvider.getAuthorizationProvider()).thenReturn(mock(AuthorizationChain.class));
      when(securityProvider.getAuthenticationProvider()).thenReturn(provider);

      themesManager = mock(CustomThemesManager.class);
      CustomThemesManagerMocks.applyUpdates(themesManager);
      favoritesService = mock(FavoritesService.class);
      scheduleManager = mock(ScheduleManager.class);
      dashboardManager = mock(DashboardManager.class);
      repletRegistryManager = mock(RepletRegistryManager.class);
      dashboardRegistryManager = mock(DashboardRegistryManager.class);
      indexedStorage = mock(IndexedStorage.class);
      when(indexedStorage.getKeys(any(), anyString())).thenReturn(Set.of(ASSET_KEY));
      authenticationService = mock(AuthenticationService.class);
      sessionLicenseManager = mock(SessionLicenseManager.class);
      when(sessionLicenseManager.getActiveSessions()).thenReturn(sessions);
      SessionLicenseServiceProvider sessionProvider = mock(SessionLicenseServiceProvider.class);
      when(sessionProvider.getSessionLicenseManager()).thenReturn(sessionLicenseManager);
      cluster = mock(Cluster.class);

      service = mock(IdentityService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      ReflectionTestUtils.setField(service, "securityProvider", securityProvider);
      ReflectionTestUtils.setField(service, "themeService",
                                   new IdentityThemeService(themesManager));
      ReflectionTestUtils.setField(service, "cluster", cluster);
      ReflectionTestUtils.setField(service, "sessionLicenseServiceProvider", sessionProvider);
      ReflectionTestUtils.setField(service, "authenticationService", authenticationService);
      ReflectionTestUtils.setField(service, "dashboardManager", dashboardManager);
      ReflectionTestUtils.setField(service, "scheduleManager", scheduleManager);
      ReflectionTestUtils.setField(service, "repletRegistryManager", repletRegistryManager);
      ReflectionTestUtils.setField(service, "dashboardRegistryManager", dashboardRegistryManager);
      ReflectionTestUtils.setField(service, "indexedStorage", indexedStorage);
      ReflectionTestUtils.setField(service, "favoritesService", favoritesService);
      // LOG is a final instance field set by the constructor, which the mock bypasses
      ReflectionTestUtils.setField(service, "LOG", LoggerFactory.getLogger(IdentityService.class));

      doReturn(new RecordingObserver()).when(service).lifecycleObserver();

      // the permission cleanup is covered elsewhere and is not what these tests are about
      doNothing().when(service).updateIdentityPermissions(anyInt(), any(), any(), any(), any(),
                                                          anyBoolean());

      // runInOrgScope() stays real, only the current organization is controlled
      organizationManager = mock(OrganizationManager.class);
      when(organizationManager.getCurrentOrgID()).thenReturn(ORG_A);
      organizationManagerStatic = mockStatic(OrganizationManager.class, CALLS_REAL_METHODS);
      organizationManagerStatic.when(OrganizationManager::getInstance)
         .thenReturn(organizationManager);
      userEnv = mockStatic(UserEnv.class);
      autoSave = mockStatic(AutoSaveUtils.class);

      // the group delete branch removes the group from the calling principal
      XPrincipal threadPrincipal = mock(XPrincipal.class);
      when(threadPrincipal.getGroups()).thenReturn(new String[0]);
      when(threadPrincipal.getName()).thenReturn(ADMIN.convertToKey());
      requester = threadPrincipal;
      oldThreadPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(threadPrincipal);
      Tool.clearUserMessage();
   }

   @AfterEach
   void tearDown() {
      Tool.clearUserMessage();
      ThreadContext.setPrincipal(oldThreadPrincipal);
      autoSave.close();
      userEnv.close();
      organizationManagerStatic.close();
   }

   // ---- user dropped from an organization edit (no id change) ----

   @Test
   void droppedUser_beginThenCommit() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);

      updateMembers(ORG_A, ORG_A);

      assertEquals(List.of("begin DELETE USER " + bob.convertToKey(),
                           "commit " + bob.convertToKey()), events);
   }

   @Test
   void droppedUser_removalFails_abort() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      doThrow(new RuntimeException("provider unavailable")).when(provider).removeUser(bob);

      updateMembers(ORG_A, ORG_A);

      assertEquals(List.of("begin DELETE USER " + bob.convertToKey(),
                           "abort " + bob.convertToKey()), events);
   }

   @Test
   void droppedUser_observerThrows_userStillRemoved() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      observerThrows = true;

      updateMembers(ORG_A, ORG_A);

      verify(provider).removeUser(bob);
      assertFalse(present.contains(bob));
   }

   @Test
   void keptUser_noEvent() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);

      updateMembers(ORG_A, ORG_A, bob);

      assertEquals(List.of(), events);
   }

   // an id change reports its dropped users with the id change, not one by one, and a kept user
   // that is moved to the new id is not a user event either
   @Test
   void orgIdChange_noPerUserEvents() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      IdentityID alice = addUser("alice", ORG_A);
      IdentityID movedAlice = new IdentityID("alice", ORG_A2);

      updateMembers(ORG_A2, ORG_A, movedAlice);

      verify(provider).removeUser(bob);
      verify(provider).removeUser(alice);
      assertEquals(List.of(), events);
   }

   // ---- user rename ----

   @Test
   void userRename_beginThenCommit() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = new IdentityID("bob2", ORG_A);
      savesRename(oldId, newId);

      renameUser(oldId, newId);

      assertEquals(List.of("begin RENAME USER " + oldId.convertToKey() + " " + newId.convertToKey(),
                           "commit " + oldId.convertToKey()), events);
   }

   // the name is unchanged and only the organization differs: still an id change of the user
   @Test
   void userRename_onlyTheOrganizationChanges_isStillARename() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = new IdentityID("bob", ORG_B);
      savesRename(oldId, newId);

      renameUser(oldId, newId);

      assertEquals(List.of("begin RENAME USER " + oldId.convertToKey() + " " + newId.convertToKey(),
                           "commit " + oldId.convertToKey()), events);
   }

   @Test
   void userRename_unchangedId_noEvent() throws Exception {
      IdentityID id = addUser("bob", ORG_A);

      renameUser(id, id);

      assertEquals(List.of(), events);
   }

   @Test
   void userRename_notSaved_abort() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = new IdentityID("bob2", ORG_A);
      doThrow(new MessageException("not saved")).when(provider).setUser(eq(oldId), any(User.class));

      assertThrows(MessageException.class, () -> renameUser(oldId, newId));

      assertEquals(List.of("begin RENAME USER " + oldId.convertToKey() + " " + newId.convertToKey(),
                           "abort " + oldId.convertToKey()), events);
   }

   // the new user was saved and the old one could not be removed: the rename took effect
   @Test
   void userRename_savedButOldNotRemoved_commit() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = new IdentityID("bob2", ORG_A);
      doAnswer(inv -> {
         present.add(newId);
         throw new MessageException("old user not removed");
      }).when(provider).setUser(eq(oldId), any(User.class));

      assertThrows(MessageException.class, () -> renameUser(oldId, newId));

      assertEquals(List.of("begin RENAME USER " + oldId.convertToKey() + " " + newId.convertToKey(),
                           "commit " + oldId.convertToKey()), events);
   }

   @Test
   void userRename_observerThrows_renameStillDone() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = new IdentityID("bob2", ORG_A);
      savesRename(oldId, newId);
      observerThrows = true;

      renameUser(oldId, newId);

      verify(provider).setUser(eq(oldId), any(User.class));
      assertTrue(present.contains(newId));
   }

   // ---- organization id change ----

   // a failed run is rolled forward later: it is never aborted, and not committed either
   @Test
   void orgIdChange_failedRun_beginWithDroppedUsersButNoCommitOrAbort() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      IdentityID alice = addUser("alice", ORG_A);
      IdentityID admin = addUser(ADMIN.getName(), ORG_A);
      when(provider.getOrganization(ORG_A)).thenReturn(new FSOrganization(ORG_A));

      OrgOperationJournal journal = mock(OrgOperationJournal.class);
      OrgOperationJournal.Entry entry = mock(OrgOperationJournal.Entry.class);
      when(entry.getOpId()).thenReturn("op-fresh");
      when(journal.begin(any(), any(), any(), any(), any(), any(), any())).thenReturn(entry);
      Exception failure;

      try(MockedStatic<OrgOperationJournal> journalStatic = mockStatic(OrgOperationJournal.class);
          MockedStatic<OrgIdChangeGuard> guardStatic = mockStatic(OrgIdChangeGuard.class))
      {
         journalStatic.when(OrgOperationJournal::getInstance).thenReturn(journal);
         guardStatic.when(() -> OrgIdChangeGuard.isRunning(anyString())).thenReturn(false);
         guardStatic.when(() -> OrgIdChangeGuard.begin(anyString(), anyString()))
            .thenReturn("guard-1");
         failure = assertThrows(
            Exception.class, () -> setOrganizationInfo(ORG_A, ORG_A2, "alice"));
         verify(journal).markFailed("op-fresh");
         verify(journal, never()).complete(anyString());
      }

      assertEquals(1, intents.size(), () -> java.util.Arrays.toString(
         java.util.Arrays.copyOf(failure.getStackTrace(), 8)) + failure);
      Intent intent = intents.get(0);
      assertEquals(Kind.RENAME, intent.kind());
      assertEquals(Type.ORGANIZATION, intent.type());
      assertEquals(ORG_A, intent.oldId());
      assertEquals(ORG_A2, intent.newId());
      assertEquals("op-fresh", intent.opId());
      // the requester is not dropped, the kept user is not dropped
      assertEquals(List.of(bob.convertToKey()), intent.droppedUsers());
      assertFalse(intent.droppedUnknown());
      assertEquals(1, events.size(), "no commit and no abort of a failed id change");
   }

   @Test
   void orgIdChange_sameIdNameOnlyEdit_noEvent() throws Exception {
      addUser("bob", ORG_A);
      when(provider.getOrganization(ORG_A)).thenReturn(new FSOrganization(ORG_A));

      try {
         setOrganizationInfo(ORG_A, ORG_A, "bob");
      }
      catch(Exception ignore) {
         // what follows the id gate is not the subject here
      }

      assertEquals(List.of(), events);
   }

   // ---- a resumed organization id change ----

   @Test
   void resume_oldOrganizationGone_beginThenCommit() throws Exception {
      OrgOperationJournal.Entry entry = journalEntry("op-1", ORG_A, ORG_A2);

      resume(entry);

      assertEquals(List.of("begin RENAME ORGANIZATION " + ORG_A + " " + ORG_A2,
                           "commit " + ORG_A), events);
      Intent intent = intents.get(0);
      assertEquals("op-1", intent.opId());
      assertTrue(intent.droppedUnknown(), "the dropped users of the first run are not known");
      assertEquals(List.of(), intent.droppedUsers());
   }

   @Test
   void resume_runFails_beginOnly() throws Exception {
      OrgOperationJournal.Entry entry = journalEntry("op-2", ORG_A, ORG_A2);
      when(provider.getOrganization(ORG_A)).thenReturn(new FSOrganization(ORG_A));

      assertThrows(Exception.class, () -> resume(entry));

      assertEquals(List.of("begin RENAME ORGANIZATION " + ORG_A + " " + ORG_A2), events);
   }

   @Test
   void resume_observerThrows_stillCompletes() throws Exception {
      OrgOperationJournal.Entry entry = journalEntry("op-3", ORG_A, ORG_A2);
      observerThrows = true;

      assertDoesNotThrow(() -> resume(entry));
   }

   private OrgOperationJournal.Entry journalEntry(String opId, String from, String to)
      throws Exception
   {
      OrgOperationJournal.Entry entry = mock(OrgOperationJournal.Entry.class);
      when(entry.getOpId()).thenReturn(opId);
      when(entry.getFromId()).thenReturn(from);
      when(entry.getToId()).thenReturn(to);
      when(entry.getPayload()).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper()
         .writeValueAsString(orgModel(to, from)));
      return entry;
   }

   private static EditOrganizationPaneModel orgModel(String newId, String oldId) {
      return EditOrganizationPaneModel.builder()
         .name(oldId).oldName(oldId).id(newId).theme(null).build();
   }

   private void resume(OrgOperationJournal.Entry entry) throws Exception {
      Method method = IdentityService.class.getDeclaredMethod(
         "resumeOrganizationRename", OrgOperationJournal.Entry.class, java.security.Principal.class);
      method.setAccessible(true);

      try {
         method.invoke(service, entry, requester);
      }
      catch(InvocationTargetException ex) {
         throw (Exception) ex.getCause();
      }
   }

   private void setOrganizationInfo(String oldId, String newId, String... keptNames)
      throws Exception
   {
      EditOrganizationPaneModel model = EditOrganizationPaneModel.builder()
         .name(oldId).oldName(oldId).id(newId).theme(null)
         .members(Arrays.stream(keptNames)
            .map(n -> IdentityModel.builder().identityID(new IdentityID(n, oldId))
               .type(Identity.USER).build())
            .toList())
         .build();
      FSOrganization oldOrg = new FSOrganization(oldId);
      oldOrg.setMembers(keptNames);
      Method method = IdentityService.class.getDeclaredMethod(
         "setOrganizationInfo", FSOrganization.class, EditOrganizationPaneModel.class,
         EditableAuthenticationProvider.class, java.security.Principal.class);
      method.setAccessible(true);

      try {
         method.invoke(service, oldOrg, model, provider, requester);
      }
      catch(InvocationTargetException ex) {
         throw (Exception) ex.getCause();
      }
   }

   // ---- a timed-out removal of a dropped user (item: the write may still land) ----

   // the removal timed out and landed: the user is gone, so the event is committed
   @Test
   void droppedUser_timeoutButLanded_commit() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      doAnswer(inv -> {
         present.remove(bob);
         throw new RuntimeException(new java.util.concurrent.TimeoutException());
      }).when(provider).removeUser(bob);

      updateMembers(ORG_A, ORG_A);

      assertEquals(List.of("begin DELETE USER " + bob.convertToKey(),
                           "commit " + bob.convertToKey()), events);
   }

   // the removal timed out and did not land (yet): the record is left, never aborted
   @Test
   void droppedUser_timeoutNotLanded_neitherCommitNorAbort() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      doThrow(new RuntimeException(new java.util.concurrent.TimeoutException()))
         .when(provider).removeUser(bob);

      updateMembers(ORG_A, ORG_A);

      assertTrue(present.contains(bob));
      assertEquals(List.of("begin DELETE USER " + bob.convertToKey()), events);
   }

   // ---- the default observer is a true no-op ----

   @Test
   void defaultObserver_droppedUserAndRename_noExtraProviderReads() throws Exception {
      doReturn(IdentityLifecycleObserver.DEFAULT).when(service).lifecycleObserver();
      IdentityID bob = addUser("bob", ORG_A);
      updateMembers(ORG_A, ORG_A);
      int withDefault = countReads(bob);
      users.clear();
      assertEquals(List.of(), events);

      clearInvocations(provider);
      doReturn(new RecordingObserver()).when(service).lifecycleObserver();
      IdentityID alice = addUser("alice", ORG_A);
      updateMembers(ORG_A, ORG_A);
      int withObserver = countReads(alice);

      assertTrue(withDefault < withObserver,
                 "the default observer must read less: " + withDefault + " vs " + withObserver);
   }

   private int countReads(IdentityID id) {
      return (int) mockingDetails(provider).getInvocations().stream()
         .filter(i -> i.getMethod().getName().equals("getUser")).count();
   }

   @Test
   void defaultObserver_support_neverTouchesTheProvider() {
      EditableAuthenticationProvider fake = mock(EditableAuthenticationProvider.class);
      IdentityLifecycleObserver none = IdentityLifecycleObserver.DEFAULT;

      assertNull(IdentityLifecycleSupport.beginDelete(none, fake, BOB, Identity.USER, null));
      assertNull(IdentityLifecycleSupport.beginDelete(
         none, fake, new IdentityID(ORG_A, ORG_A), Identity.ORGANIZATION, null));
      assertNull(IdentityLifecycleSupport.beginUserRename(
         none, fake, BOB, new IdentityID("bob2", ORG_A)));
      assertNull(IdentityLifecycleSupport.beginOrganizationRename(
         none, fake, ORG_A, ORG_A2, "op", List.of("x"), null));
      assertNull(IdentityLifecycleSupport.beginResumedRename(none, ORG_A, ORG_A2, "op"));
      assertNull(IdentityLifecycleSupport.newBatchId(none));
      verifyNoInteractions(fake);
   }


   // ---- the commit of a fresh organization id change ----

   @Test
   void orgIdChange_completed_beginThenCommitForTheNewId() throws Exception {
      IdentityID bob = addUser("bob", ORG_A);
      IdentityID copied = new IdentityID("bob", ORG_A2);
      present.add(copied);
      when(provider.getOrganization(ORG_A)).thenReturn(new FSOrganization(ORG_A));
      stubCompletedSetOrganizationInfo0();

      runFreshIdChange(false);

      assertEquals(List.of("begin RENAME ORGANIZATION " + ORG_A + " " + ORG_A2,
                           "commit " + ORG_A), events);
      assertEquals(List.of(bob.convertToKey()), intents.get(0).droppedUsers());
      // the dropped user that was copied to the new organization is reduced away
      assertTrue(lastPredicate.test(bob.convertToKey()));
      assertFalse(lastPredicate.test(new IdentityID("zed", ORG_A).convertToKey()));
   }

   // the commit does not depend on the journal entry being completed
   @Test
   void orgIdChange_completeThrows_commitStillRuns() throws Exception {
      addUser("bob", ORG_A);
      when(provider.getOrganization(ORG_A)).thenReturn(new FSOrganization(ORG_A));
      stubCompletedSetOrganizationInfo0();

      assertThrows(IllegalStateException.class, () -> runFreshIdChange(true));

      assertEquals(List.of("begin RENAME ORGANIZATION " + ORG_A + " " + ORG_A2,
                           "commit " + ORG_A), events);
   }

   private void stubCompletedSetOrganizationInfo0() throws Exception {
      doAnswer(inv -> {
         java.util.function.Consumer<List<String>> before = inv.getArgument(4);
         before.accept(new ArrayList<>(List.of("alice")));
         return new FSOrganization(ORG_A2);
      }).when(service).setOrganizationInfo0(any(), any(), any(), any(), any());
   }

   private void runFreshIdChange(boolean completeThrows) throws Exception {
      OrgOperationJournal journal = mock(OrgOperationJournal.class);
      OrgOperationJournal.Entry entry = mock(OrgOperationJournal.Entry.class);
      when(entry.getOpId()).thenReturn("op-fresh");
      when(journal.begin(any(), any(), any(), any(), any(), any(), any())).thenReturn(entry);

      if(completeThrows) {
         doThrow(new IllegalStateException("journal down")).when(journal).complete("op-fresh");
      }

      try(MockedStatic<OrgOperationJournal> journalStatic = mockStatic(OrgOperationJournal.class);
          MockedStatic<OrgIdChangeGuard> guardStatic = mockStatic(OrgIdChangeGuard.class))
      {
         journalStatic.when(OrgOperationJournal::getInstance).thenReturn(journal);
         guardStatic.when(() -> OrgIdChangeGuard.isRunning(anyString())).thenReturn(false);
         guardStatic.when(() -> OrgIdChangeGuard.begin(anyString(), anyString()))
            .thenReturn("guard-1");
         setOrganizationInfo(ORG_A, ORG_A2, "alice");
         verify(journal).complete("op-fresh");
      }
   }

   // an organization-only change onto an id that was taken before says nothing about this rename
   @Test
   void userRename_newIdWasTakenBefore_neitherCommitNorAbort() throws Exception {
      IdentityID oldId = addUser("bob", ORG_A);
      IdentityID newId = addUser("bob", ORG_B);
      doThrow(new MessageException("refused")).when(provider).setUser(eq(oldId), any(User.class));

      assertThrows(MessageException.class, () -> renameUser(oldId, newId));

      assertEquals(List.of("begin RENAME USER " + oldId.convertToKey() + " " + newId.convertToKey()),
                   events);
   }

   // the provider saves the renamed user and removes the old one
   private void savesRename(IdentityID oldId, IdentityID newId) throws Exception {
      doAnswer(inv -> {
         present.remove(oldId);
         present.add(newId);
         return null;
      }).when(provider).setUser(eq(oldId), any(User.class));
   }

   private void renameUser(IdentityID oldId, IdentityID newId) throws Exception {
      FSUser renamed = new FSUser(newId);
      Method method = IdentityService.class.getDeclaredMethod(
         "syncIdentity", EditableAuthenticationProvider.class, Identity.class, IdentityID.class);
      method.setAccessible(true);

      try {
         method.invoke(service, provider, renamed, oldId);
      }
      catch(InvocationTargetException ex) {
         throw (Exception) ex.getCause();
      }
   }

   private void updateMembers(String orgID, String oldOrgID, IdentityID... keptUsers)
      throws Exception
   {
      FSOrganization org = new FSOrganization(orgID);
      org.setMembers(Arrays.stream(keptUsers).map(IdentityID::getName).toArray(String[]::new));
      List<IdentityModel> models = Arrays.stream(keptUsers)
         .<IdentityModel>map(id -> IdentityModel.builder().identityID(id).type(Identity.USER).build())
         .toList();
      Method method = IdentityService.class.getDeclaredMethod(
         "updateOrganizationMembers", Organization.class, List.class, String.class,
         EditableAuthenticationProvider.class, java.security.Principal.class);
      method.setAccessible(true);

      try {
         method.invoke(service, org, models, oldOrgID, provider, requester);
      }
      catch(InvocationTargetException ex) {
         throw (Exception) ex.getCause();
      }
   }

   private IdentityID addUser(String name, String orgID) {
      IdentityID id = new IdentityID(name, orgID);
      users.add(id);
      present.add(id);
      return id;
   }

   private final class RecordingObserver implements IdentityLifecycleObserver {
      @Override
      public Handle begin(Intent intent) {
         if(observerThrows) {
            throw new IllegalStateException("observer down");
         }

         intents.add(intent);
         events.add("begin " + intent.kind() + " " + intent.type() + " " + intent.oldId() +
                    (intent.newId() == null ? "" : " " + intent.newId()));
         return new NoopHandle(intent);
      }

      @Override
      public void commit(Handle handle, java.util.function.Predicate<String> existsUnderNewId) {
         if(observerThrows) {
            throw new IllegalStateException("observer down");
         }

         lastPredicate = existsUnderNewId;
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

   private static final String ORG_A = "organizationa";
   private static final String ORG_A2 = "organizationa2";
   private static final String ORG_B = "organizationb";
   private static final IdentityID ADMIN = new IdentityID("admin", ORG_A);
   private static final IdentityID BOB = new IdentityID("bob", ORG_A);
   private static final String ASSET_KEY = "1^4097^bob~;~organizationa^private";
}
