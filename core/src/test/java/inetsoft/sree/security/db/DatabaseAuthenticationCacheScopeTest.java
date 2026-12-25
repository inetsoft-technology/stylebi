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

package inetsoft.sree.security.db;

import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.*;

import static inetsoft.sree.security.db.DatabaseCacheTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85433: inside a {@link PermissionRequestScope} the cached identity lists and group members
 * are read from the cluster once, not once for every identity that is looked up.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DatabaseAuthenticationCacheScopeTest {
   @BeforeEach
   void setUp() throws Exception {
      support = new DatabaseCacheTestSupport();
      support.setUp("3600000");

      for(int i = 0; i < USERS; i++) {
         support.exec("INSERT INTO U VALUES ('user" + i + "', 'pw')");
      }

      for(int i = 0; i < GROUPS; i++) {
         support.exec("INSERT INTO G VALUES ('group" + i + "')",
                      "INSERT INTO GU VALUES ('group" + i + "', 'user" + i + "')");
      }

      String name = "scope85433-" + (counter++);
      AuthenticationChain chain =
         support.initEngine(List.of(support.provider(name, ALL_USERS)));
      provider = find(chain, name);
      assertTrue(await(() -> provider.getUsers().length == USERS + 2 &&
                          provider.getGroups().length == GROUPS + 1 &&
                          !provider.isLoading(), 30_000));
   }

   @AfterEach
   void tearDown() {
      support.tearDown();
   }

   @Test
   void listsAndGroupMembersAreReadOncePerScope() throws Exception {
      DatabaseAuthenticationCache cache = provider.getCache(false);
      DistributedMap<String, Set> lists = spyOn(cache, "lists");
      DistributedMap<IdentityID, IdentityArray> groupUsers = spyOn(cache, "groupUsers");

      List<User> unscoped = lookUpUsers();
      // once per identity without a scope
      verify(lists, atLeast(USERS)).get("users");
      clearInvocations(lists, groupUsers);

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         List<User> scoped = lookUpUsers();

         for(int i = 0; i < USERS; i++) {
            assertArrayEquals(unscoped.get(i).getGroups(), scoped.get(i).getGroups());
            assertArrayEquals(unscoped.get(i).getRoles(), scoped.get(i).getRoles());
         }
      }

      verify(lists, times(1)).get("users");
      verify(lists, times(1)).get("groups");
      verify(lists, times(1)).get("orgs");
      verify(groupUsers, times(GROUPS + 1)).computeIfAbsent(any(), any());
   }

   @Test
   void aCallerCannotChangeTheRememberedList() {
      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         IdentityID[] users = provider.getUsers();
         IdentityID first = users[0];
         users[0] = null;

         assertEquals(first, provider.getUsers()[0]);
      }
   }

   @Test
   void aFailedRoleQueryIsAskedAgainInTheSameScope() throws Exception {
      userRoles().clear();

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         support.exec("RENAME TABLE UR TO UR_OFF");
         assertEquals(0, provider.getRoles(ALICE).length);

         support.exec("RENAME TABLE UR_OFF TO UR");
         assertEquals(1, provider.getRoles(ALICE).length);
      }
   }

   @Test
   void aListThatIsNotThereIsReadAgainInTheSameScope() throws Exception {
      DistributedMap<String, Set> lists = spyOn(provider.getCache(false), "lists");
      Set users = lists.get("users");
      doReturn(null).doReturn(users).when(lists).get("users");

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(0, provider.getUsers().length);
         assertEquals(USERS + 2, provider.getUsers().length);
      }
   }

   @Test
   void theUserListIsIndexedOnceForTheRolesAndEmailsOfAllUsers() throws Exception {
      userRoles().clear();
      AuthenticationDAO dao = spyOnDao();

      for(int i = 0; i < USERS; i++) {
         support.exec("INSERT INTO UR VALUES ('user" + i + "', 'r" + i + "')",
                      "INSERT INTO UE VALUES ('user" + i + "', 'user" + i + "@x')");
      }

      for(int i = 0; i < USERS; i++) {
         IdentityID user = new IdentityID("user" + i, Organization.getDefaultOrganizationID());
         assertEquals(1, provider.getRoles(user).length);
         assertEquals(1, provider.getEmails(user).length);
      }

      verify(dao, times(1)).indexIdentities(any());
   }

   @Test
   void aUserAddedBeforeTheNextLoadIsStillFoundAsMerged() throws Exception {
      userRoles().clear();
      assertEquals(1, provider.getRoles(ALICE).length);

      // the same roles for a similar name mean that the database merges the two names
      support.exec("INSERT INTO U VALUES ('ALICE', 'pw')",
                   "INSERT INTO UR VALUES ('ALICE', 'r-alice')");
      provider.clearCache();
      assertTrue(await(() -> provider.getUsers().length == USERS + 3 && !provider.isLoading() &&
                          provider.getRoles(ALICE).length == 0, 30_000));
   }

   private AuthenticationDAO spyOnDao() throws Exception {
      Field field = DatabaseAuthenticationProvider.class.getDeclaredField("dao");
      field.setAccessible(true);
      AuthenticationDAO dao = spy(provider.getDao());
      field.set(provider, dao);
      return dao;
   }

   private List<User> lookUpUsers() {
      List<User> users = new ArrayList<>();

      for(int i = 0; i < USERS; i++) {
         users.add(provider.getUser(
            new IdentityID("user" + i, Organization.getDefaultOrganizationID())));
         assertNotNull(users.get(i));
      }

      return users;
   }

   @SuppressWarnings("unchecked")
   private Map<IdentityID, IdentityArray> userRoles() throws Exception {
      Field field = DatabaseAuthenticationCache.class.getDeclaredField("userRoles");
      field.setAccessible(true);
      return (Map<IdentityID, IdentityArray>) field.get(provider.getCache(false));
   }

   @SuppressWarnings("unchecked")
   private static <T> T spyOn(DatabaseAuthenticationCache cache, String name) throws Exception {
      Field field = DatabaseAuthenticationCache.class.getDeclaredField(name);
      field.setAccessible(true);
      T spy = (T) mock(DistributedMap.class, AdditionalAnswers.delegatesTo(field.get(cache)));
      field.set(cache, spy);
      return spy;
   }

   // one name per test: the replicated cache maps of a name outlive the test that filled them
   private static int counter;
   private static final int USERS = 30;
   private static final int GROUPS = 10;
   private DatabaseCacheTestSupport support;
   private DatabaseAuthenticationProvider provider;
}
