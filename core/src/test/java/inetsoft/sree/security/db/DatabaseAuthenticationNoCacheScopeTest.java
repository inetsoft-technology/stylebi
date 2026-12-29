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

import java.lang.reflect.Field;
import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85630: with the identity cache off, the user list was queried and indexed again for every
 * roles or emails lookup that returned values, even inside a {@link PermissionRequestScope}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DatabaseAuthenticationNoCacheScopeTest extends DatabaseAuthenticationCollationTestBase {
   @BeforeEach
   void setUp() throws Exception {
      createSingleTenantDb(false);

      try(Connection connection = DriverManager.getConnection(url);
          PreparedStatement users = connection.prepareStatement("INSERT INTO U VALUES (?, 'pw')");
          PreparedStatement roles = connection.prepareStatement("INSERT INTO UR VALUES (?, ?)");
          PreparedStatement emails = connection.prepareStatement("INSERT INTO UE VALUES (?, ?)"))
      {
         for(int i = 0; i < USERS; i++) {
            String name = "user" + i;
            users.setString(1, name);
            users.executeUpdate();
            roles.setString(1, name);
            roles.setString(2, "role" + i);
            roles.executeUpdate();
            emails.setString(1, name);
            emails.setString(2, name + "@x");
            emails.executeUpdate();
         }
      }

      DatabaseAuthenticationProvider p = singleTenantProvider(true, false);
      assertFalse(p.isCacheEnabled());
      dao = spy(p.getDao());
      Field field = DatabaseAuthenticationProvider.class.getDeclaredField("dao");
      field.setAccessible(true);
      field.set(p, dao);
   }

   @Test
   void userListIsIndexedOncePerScope() {
      try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
         lookUpAll();
      }

      verify(dao, times(1)).indexIdentities(any());
   }

   @Test
   void userListIsIndexedAgainInTheNextScope() {
      for(int i = 0; i < 2; i++) {
         try(PermissionRequestScope.Handle ignored = PermissionRequestScope.open()) {
            lookUpAll();
         }
      }

      verify(dao, times(2)).indexIdentities(any());
   }

   @Test
   void userListIsNotRememberedOutsideAScope() {
      // no scope: the list is always read fresh, so a change in the database is seen at once
      lookUpAll();
      verify(dao, times(USERS * 2)).indexIdentities(any());
   }

   private void lookUpAll() {
      for(int i = 0; i < USERS; i++) {
         IdentityID user = id("user" + i);
         assertEquals(1, provider.getRoles(user).length);
         assertEquals(1, provider.getEmails(user).length);
      }
   }


   private static final int USERS = Integer.getInteger("noCacheScopeTest.users", 40);
   private AuthenticationDAO dao;
}
