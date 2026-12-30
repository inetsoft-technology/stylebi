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

import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.*;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85630: with the identity cache off, a listing queried the database again for every answer
 * it asked for, including the whole user list once per listed user.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DatabaseAuthenticationLookupScopeTest extends DatabaseAuthenticationCollationTestBase {
   @Test
   void eachQueryRunsOncePerScope() throws Exception {
      createListingDb();
      // case-insensitive user names, so that getUser reads the group members itself
      countingProvider(singleTenantProvider(false));

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         listAll();
         listAll();
      }

      // once for getUsers, and once for the merged-user index, which must see a failed query
      assertEquals(2, count("SELECT NAME FROM U"), "user list");
      assertEquals(1, count("SELECT GROUP_NAME FROM G"), "group list");
      assertEquals(1, count("SELECT DISTINCT ROLE_NAME FROM UR"), "role list");
      assertEquals(2, count("SELECT USER_NAME FROM GU WHERE GROUP_NAME = ?"), "one per group");
      assertEquals(USERS.size(), count("SELECT NAME, PW FROM U WHERE NAME = ?"), "one per user");
      assertEquals(USERS.size(), count("SELECT ROLE_NAME FROM UR WHERE USER_NAME = ?"));
      assertEquals(USERS.size(), count("SELECT EMAIL FROM UE WHERE USER_NAME = ?"));
      // the group list and the user list, each indexed once
      verify(dao, times(2)).indexIdentities(any());
   }

   @Test
   void nothingIsKeptForTheNextScopeOrOutsideAScope() throws Exception {
      createListingDb();
      countingProvider(singleTenantProvider(true));

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(List.of("r-alice"), roles(provider.getRoles(id("alice"))));
      }

      exec("UPDATE UR SET ROLE_NAME = 'r-changed' WHERE USER_NAME = 'alice'");

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(List.of("r-changed"), roles(provider.getRoles(id("alice"))));
      }

      statements.clear();
      provider.getRoles(id("alice"));
      provider.getRoles(id("alice"));
      provider.getEmails(id("alice"));
      assertEquals(2, count("SELECT ROLE_NAME FROM UR WHERE USER_NAME = ?"));
      assertEquals(3, count("SELECT NAME, PW FROM U WHERE NAME = ?"));
   }

   @Test
   void ignoreCacheQueriesEveryTime() throws Exception {
      createListingDb();
      countingProvider(singleTenantProvider(true));
      provider.setIgnoreCache(true);

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         for(int i = 0; i < 2; i++) {
            provider.getGroups();
            provider.getRoles(id("alice"));
            provider.getEmails(id("alice"));
         }
      }
      finally {
         provider.setIgnoreCache(false);
      }

      assertEquals(2, count("SELECT GROUP_NAME FROM G"));
      assertEquals(2, count("SELECT ROLE_NAME FROM UR WHERE USER_NAME = ?"));
      assertEquals(4, count("SELECT NAME, PW FROM U WHERE NAME = ?"));
   }

   @Test
   void aFailedQueryIsAskedAgain() throws Exception {
      createListingDb();
      DatabaseAuthenticationProvider p = singleTenantProvider(true);
      p.setUserListQuery("SELECT NAME FROM LATE_U");
      p.setGroupListQuery("SELECT GROUP_NAME FROM LATE_G");

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(0, p.getUsers().length);
         assertEquals(0, p.getGroups().length);
         exec("CREATE TABLE LATE_U (NAME VARCHAR(50))", "INSERT INTO LATE_U VALUES ('alice')",
              "CREATE TABLE LATE_G (GROUP_NAME VARCHAR(50))",
              "INSERT INTO LATE_G VALUES ('sales')");
         assertEquals(1, p.getUsers().length);
         assertEquals(1, p.getGroups().length);
      }
   }

   @Test
   void aFailedUniquenessCheckIsAskedAgain() throws Exception {
      createListingDb();
      DatabaseAuthenticationProvider p = singleTenantProvider(true);
      p.setUserQuery("SELECT NAME, PW FROM LATE_U WHERE NAME = ?");

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(0, p.getRoles(id("alice")).length);
         exec("CREATE TABLE LATE_U (NAME VARCHAR(50), PW VARCHAR(50))",
              "INSERT INTO LATE_U VALUES ('alice', 'pw')");
         assertEquals(List.of("r-alice"), roles(p.getRoles(id("alice"))));
         assertEquals(1, p.getEmails(id("alice")).length);
      }
   }

   @Test
   void callersGetCopies() throws Exception {
      createListingDb();
      DatabaseAuthenticationProvider p = singleTenantProvider(true);

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         p.getUsers()[0] = null;
         p.getGroups()[0] = null;
         p.getRoles()[0] = null;
         p.getRoles(id("alice"))[0] = null;
         p.getEmails(id("alice"))[0] = null;
         p.getUsers(id("sales"))[0] = null;
         p.getOrganizationIDs()[0] = null;

         assertNotNull(p.getUsers()[0]);
         assertNotNull(p.getGroups()[0]);
         assertNotNull(p.getRoles()[0]);
         assertNotNull(p.getRoles(id("alice"))[0]);
         assertNotNull(p.getEmails(id("alice"))[0]);
         assertNotNull(p.getUsers(id("sales"))[0]);
         assertNotNull(p.getOrganizationIDs()[0]);
      }
   }

   @Test
   void mergedUsersGetTheSameAnswersInAScope() throws Exception {
      // a case-insensitive database: the roles and emails of bob and BOB must not be loaded
      createSingleTenantDb(true);
      DatabaseAuthenticationProvider p = singleTenantProvider(true);
      List<String> expected = describe(p);

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         assertEquals(expected, describe(p));
         assertEquals(expected, describe(p));
      }
   }

   @Test
   void organizationQueriesRunOncePerScope() throws Exception {
      createMultiTenantDb(false);
      exec("CREATE TABLE G (ORG_ID VARCHAR(50), GROUP_NAME VARCHAR(50))",
           "CREATE TABLE GU (ORG_ID VARCHAR(50), GROUP_NAME VARCHAR(50), USER_NAME VARCHAR(50))",
           "INSERT INTO G VALUES ('acme', 'sales')",
           "INSERT INTO GU VALUES ('acme', 'sales', 'bob')");
      DatabaseAuthenticationProvider p = multiTenantProvider();
      p.setGroupListQuery("SELECT GROUP_NAME, ORG_ID FROM G");
      p.setGroupUsersQuery("SELECT USER_NAME FROM GU WHERE ORG_ID = ? AND GROUP_NAME = ?");
      countingProvider(p);

      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         for(int i = 0; i < 2; i++) {
            for(String org : new String[] { "acme", "ACME" }) {
               IdentityID bob = new IdentityID("bob", org);
               User user = p.getUser(bob);
               assertEquals(List.of("r-" + org), roles(user.getRoles()));
               assertEquals(List.of("bob@" + org), Arrays.asList(user.getEmails()));
               assertEquals(org.equals("acme") ? List.of("sales") : List.of(),
                            Arrays.asList(user.getGroups()));
               assertEquals(org.equals("acme") ? "Acme" : "Other Tenant",
                            p.getOrganizationName(org));
            }
         }
      }

      assertEquals(1, count("SELECT ID FROM O"), "organization list");
      assertEquals(2, count("SELECT NAME FROM O WHERE ID = ?"), "one per organization");
      assertEquals(2, count("SELECT NAME, ORG_ID FROM U"), "user list");
      assertEquals(2, count("SELECT NAME, PW FROM U WHERE ORG_ID = ? AND NAME = ?"));
   }

   private void createListingDb() throws Exception {
      createSingleTenantDb(false);
      exec("DELETE FROM U WHERE NAME = 'BOB'", "DELETE FROM UR WHERE USER_NAME = 'BOB'",
           "DELETE FROM UE WHERE USER_NAME = 'BOB'", "INSERT INTO G VALUES ('ops')",
           "INSERT INTO GU VALUES ('ops', 'bob')");
   }

   private void listAll() {
      for(String name : USERS) {
         User user = provider.getUser(id(name));
         assertEquals(List.of(name.equals("bob") ? "role-bob" : "r-alice"), roles(user.getRoles()));
         assertEquals(1, user.getEmails().length);
         assertEquals(List.of(name.equals("bob") ? "ops" : "sales"),
                      Arrays.asList(user.getGroups()));
         assertEquals(1, provider.getRoles(id(name)).length);
         assertEquals(1, provider.getUserGroups(id(name)).length);
         assertEquals(2, provider.getRoles().length);
      }
   }

   private List<String> describe(DatabaseAuthenticationProvider p) {
      List<String> result = new ArrayList<>();

      for(String name : new String[] { "alice", "bob", "BOB" }) {
         result.add(name + " roles=" + roles(p.getRoles(id(name))) +
                       " emails=" + sorted(p.getEmails(id(name))) +
                       " groups=" + sorted(p.getUserGroups(id(name))));
      }

      return result;
   }

   /** Counts the statements that the provider prepares, by their SQL. */
   private void countingProvider(DatabaseAuthenticationProvider p) throws Exception {
      when(p.getConnectionProvider().getConnection()).thenAnswer(inv -> {
         Connection connection = DriverManager.getConnection(url);
         return Proxy.newProxyInstance(
            Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
            (proxy, method, args) -> {
               if(method.getName().equals("prepareStatement")) {
                  statements.add((String) args[0]);
               }

               try {
                  return method.invoke(connection, args);
               }
               catch(InvocationTargetException e) {
                  throw e.getCause();
               }
            });
      });

      dao = spy(p.getDao());
      Field field = DatabaseAuthenticationProvider.class.getDeclaredField("dao");
      field.setAccessible(true);
      field.set(p, dao);
   }

   private int count(String sql) {
      return Collections.frequency(statements, sql);
   }

   private static final List<String> USERS = List.of("alice", "bob");
   private final List<String> statements = new ArrayList<>();
   private AuthenticationDAO dao;
}
