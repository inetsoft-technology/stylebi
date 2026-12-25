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
package inetsoft.sree.security.ldap;

import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.util.Identity;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import javax.naming.ldap.LdapContext;
import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85433: inside a {@link PermissionRequestScope} the cached directory lists are read once,
 * and the common name of a user is searched once until the directory is loaded again.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LdapAuthenticationCacheScopeTest {
   @BeforeEach
   void setUp() throws Exception {
      client = mock(LdapAuthenticationClient.class);
      Map<String, String> users = new HashMap<>();
      Map<String, String> groups = new HashMap<>();

      for(int i = 0; i < USERS; i++) {
         users.put("user" + i, "uid=user" + i);
      }

      for(int i = 0; i < GROUPS; i++) {
         groups.put("group" + i, "ou=group" + i);
      }

      when(client.getIndividualUsers()).thenReturn(new String[0]);
      when(client.getIndividualEmailAddresses()).thenReturn(new String[0]);
      when(client.getUsers()).thenReturn(users);
      when(client.getGroups()).thenReturn(groups);
      when(client.getRoles()).thenReturn(Map.of("r", "cn=r"));
      when(client.searchSubIdentities(any(), any(), anyInt())).thenReturn(List.of("user0"));
      when(client.searchDirectory(any(), any(), anyInt(), anyString())).thenReturn(List.of("r"));

      context = mock(LdapContext.class);
      provider = new TestProvider(context);
      provider.setUserSearch("(objectClass=inetOrgPerson)");
      provider.setUserBase("ou=people");
      provider.setUserAttribute("uid");
      provider.setRoleBase("ou=roles");
      provider.setRoleAttribute("cn");
      provider.setUserRolesSearch("(member={1})");
      provider.setProviderName("scope85433-" + (counter++));

      Field field = LdapAuthenticationProvider.class.getDeclaredField("client");
      field.setAccessible(true);
      field.set(provider, client);

      cache = provider.getCache(false);
      cache.load(true).get();
   }

   @AfterEach
   void tearDown() {
      provider.tearDown();
   }

   @Test
   void directoryListsAreReadOncePerScope() throws Exception {
      DistributedMap<String, String> userDns = spyOn("userDns");
      DistributedMap<String, String> groupDns = spyOn("groupDns");
      DistributedMap<String, String> roleDns = spyOn("roleDns");
      DistributedMap<Object, String[]> identityMap = spyOn("identityMap");

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         for(int i = 0; i < USERS; i++) {
            assertEquals(USERS, provider.getUsers().length);
            assertEquals(GROUPS, provider.getGroups().length);
            assertEquals(1, provider.getRoles().length);

            for(IdentityID group : provider.getGroups()) {
               assertEquals(1, provider.getUsers(group).length);
            }
         }
      }

      verify(userDns, times(1)).keySet();
      verify(groupDns, times(1)).keySet();
      verify(roleDns, times(1)).keySet();
      verify(identityMap, times(GROUPS)).computeIfAbsent(any(), any());

      // nothing is remembered outside a scope
      provider.getUsers();
      provider.getUsers();
      verify(userDns, times(3)).keySet();
   }

   @Test
   void anEmptyListIsReadAgainInTheSameScope() throws Exception {
      DistributedMap<String, String> roleDns = spyOn("roleDns");
      doReturn(Set.of()).doReturn(Set.of("r")).when(roleDns).keySet();

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(0, provider.getRoles().length);
         assertEquals(1, provider.getRoles().length);
      }
   }

   @Test
   void theCommonNameIsSearchedOnceUntilTheDirectoryIsLoadedAgain() throws Exception {
      foundCommonName("uid=Some One,ou=people");

      for(int request = 0; request < 2; request++) {
         try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
            assertEquals(1, provider.getRoles(user("user1")).length);
         }
      }

      verify(context, times(1)).search(anyString(), anyString(), any(SearchControls.class));

      cache.load(true).get();
      provider.getRoles(user("user1"));
      verify(context, times(2)).search(anyString(), anyString(), any(SearchControls.class));
   }

   @Test
   void aFailedCommonNameSearchIsNotCached() throws Exception {
      when(context.search(anyString(), anyString(), any(SearchControls.class)))
         .thenThrow(new NamingException("directory is down"));

      // the roles are still looked up, under the login name
      assertEquals(1, provider.getRoles(user("user2")).length);
      provider.getRoles(user("user2"));

      verify(context, times(2)).search(anyString(), anyString(), any(SearchControls.class));
   }

   @SuppressWarnings("unchecked")
   private void foundCommonName(String dn) throws NamingException {
      when(context.search(anyString(), anyString(), any(SearchControls.class)))
         .thenAnswer(invocation -> {
            NamingEnumeration<SearchResult> result = mock(NamingEnumeration.class);
            when(result.hasMore()).thenReturn(true);
            when(result.next()).thenReturn(new SearchResult(dn, null, null));
            return result;
         });
   }

   private static IdentityID user(String name) {
      return new IdentityID(name, Organization.getDefaultOrganizationID());
   }

   @SuppressWarnings("unchecked")
   private <T> T spyOn(String name) throws Exception {
      Field field = LdapAuthenticationCache.class.getDeclaredField(name);
      field.setAccessible(true);
      T spy = (T) mock(DistributedMap.class, AdditionalAnswers.delegatesTo(field.get(cache)));
      field.set(cache, spy);
      return spy;
   }

   private static final class TestProvider extends GenericLdapAuthenticationProvider {
      private TestProvider(LdapContext context) {
         this.context = context;
      }

      @Override
      protected LdapContext createContext() {
         return context;
      }

      @Override
      protected boolean testContext(LdapContext context) {
         return true;
      }

      private final LdapContext context;
   }

   private static final int USERS = 30;
   private static final int GROUPS = 5;
   private static int counter;
   private LdapAuthenticationClient client;
   private LdapContext context;
   private TestProvider provider;
   private LdapAuthenticationCache cache;
}
