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

import inetsoft.sree.SreeEnv;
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
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DatabaseCredentialStampTest {
   private static final IdentityID USER = new IdentityID("alice", "host-org");

   private DatabaseAuthenticationProvider provider;
   private AuthenticationDAO dao;

   @BeforeEach
   void setUp() throws Exception {
      // the provider reads this when it is created
      SreeEnv.setProperty("security.cache", "false");
      DatabaseAuthenticationProvider real = new DatabaseAuthenticationProvider();
      real.setUserQuery("SELECT NAME, PW, SALT FROM U WHERE NAME=?");
      dao = mock(AuthenticationDAO.class);
      Field field = DatabaseAuthenticationProvider.class.getDeclaredField("dao");
      field.setAccessible(true);
      field.set(real, dao);
      provider = spy(real);
      doReturn(new IdentityID[] { USER }).when(provider).getUsers();
   }

   @AfterEach
   void tearDown() {
      provider.tearDown();
      SreeEnv.remove("security.cache");
   }

   @Test
   void stampFollowsTheStoredHashAndSaltAndHidesThem() throws Exception {
      when(dao.getUserCredential(USER))
         .thenReturn(Optional.of(new UserCredential("hash1", "salt")));
      String stamp = provider.getCredentialStamp(USER);

      assertNotNull(stamp);
      assertFalse(stamp.contains("hash1"));
      assertEquals(stamp, provider.getCredentialStamp(USER));

      when(dao.getUserCredential(USER))
         .thenReturn(Optional.of(new UserCredential("hash2", "salt")));
      assertNotEquals(stamp, provider.getCredentialStamp(USER));

      // the parts are length prefixed
      when(dao.getUserCredential(USER))
         .thenReturn(Optional.of(new UserCredential("ash1", "salth")));
      assertNotEquals(stamp, provider.getCredentialStamp(USER));
   }

   @Test
   void noUsersQueryMeansCannotTell() {
      provider.setUserQuery("");

      assertNull(provider.getCredentialStamp(USER));
   }

   @Test
   void failedQueryThrows() throws Exception {
      when(dao.getUserCredential(any())).thenThrow(new SQLException("down"));

      assertThrows(RuntimeException.class, () -> provider.getCredentialStamp(USER));
   }

   @Test
   void userThatIsNotListedHasNoStamp() throws Exception {
      // the row a case-insensitive collation returns belongs to another user
      IdentityID other = new IdentityID("ALICE", "host-org");
      when(dao.getUserCredential(any()))
         .thenReturn(Optional.of(new UserCredential("hash1", "salt")));

      assertNull(provider.getCredentialStamp(other));
      verify(dao, never()).getUserCredential(any());
   }

   @Test
   void failedUserListStillAsksForTheRow() throws Exception {
      failUserList();
      when(dao.getUserCredential(USER))
         .thenReturn(Optional.of(new UserCredential("hash1", "salt")));

      assertNull(provider.getUser(USER));
      assertNotNull(provider.getCredentialStamp(USER));
   }

   @Test
   void chainReportsAnUnreachableDatabase() throws Exception {
      failUserList();
      when(dao.getUserCredential(any())).thenThrow(new SQLException("down"));
      // also has a user of that name
      AuthenticationProvider later = mock(AuthenticationProvider.class);
      when(later.getUser(USER)).thenReturn(new User(USER));
      when(later.getCredentialStamp(USER)).thenReturn("later");

      assertNull(provider.getUser(USER));
      assertThrows(IllegalStateException.class,
                   () -> chainOf(provider).getCredentialStamp(USER));
      assertThrows(IllegalStateException.class,
                   () -> chainOf(provider, later).getCredentialStamp(USER));
   }

   private static AuthenticationChain chainOf(AuthenticationProvider... providers) {
      AuthenticationChain chain = mock(AuthenticationChain.class);
      when(chain.getProviders()).thenReturn(List.of(providers));
      when(chain.getCredentialStamp(any())).thenCallRealMethod();
      return chain;
   }

   /**
    * Makes the user list query fail as AuthenticationDAO reports it: logged, with no users.
    */
   private void failUserList() {
      when(dao.getUsers()).thenReturn(new QueryResult<>(new IdentityID[0], true));
      doCallRealMethod().when(provider).getUsers();
   }
}
