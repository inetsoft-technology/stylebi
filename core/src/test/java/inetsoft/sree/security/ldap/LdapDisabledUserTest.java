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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.naming.ldap.LdapContext;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85881: an account that the directory reports as disabled is marked inactive, is refused
 * at sign in, and the periodic reload that makes this effective survives a failed load.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LdapDisabledUserTest {
   @BeforeEach
   void setUp() throws Exception {
      client = mock(LdapAuthenticationClient.class);
      when(client.getIndividualUsers()).thenReturn(new String[0]);
      when(client.getIndividualEmailAddresses()).thenReturn(new String[0]);
      when(client.getUsers()).thenReturn(Map.of("JDoe", "uid=JDoe", "svc", "uid=svc"));
      when(client.getGroups()).thenReturn(Map.of());
      when(client.getRoles()).thenReturn(Map.of());
      when(client.getDisabledUsers(anyString())).thenReturn(Set.of("jdoe"));
      when(client.getUser(any())).thenAnswer(i -> new User(i.getArgument(0)));

      provider = new TestProvider();
      provider.setUserSearch("(objectClass=inetOrgPerson)");
      provider.setUserBase("ou=people");
      provider.setUserAttribute("uid");
      provider.setDisabledAttribute("employeeType");
      provider.setDisabledValue("left");
      provider.setProviderName("disabled85881-" + (counter++));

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
   void aDisabledUserIsInactive() {
      assertFalse(provider.getUser(user("JDoe")).isActive());
      assertTrue(provider.isDirectoryDisabled(user("JDoe")));
      assertTrue(provider.getUser(user("svc")).isActive());
      assertFalse(provider.isDirectoryDisabled(user("svc")));
      assertFalse(provider.isDirectoryDisabled(user("unknown")));
   }

   @Test
   void nothingIsDisabledWithoutTheSetting() {
      provider.setDisabledAttribute("");

      assertTrue(provider.getUser(user("JDoe")).isActive());
      assertFalse(provider.isDirectoryDisabled(user("JDoe")));
   }

   @Test
   void aFailedQueryKeepsTheKnownDisabledUsers() throws Exception {
      when(client.getDisabledUsers(anyString())).thenThrow(new RuntimeException("no access"));
      cache.load(true).get();

      assertTrue(provider.isDirectoryDisabled(user("JDoe")));
      assertFalse(provider.getUser(user("JDoe")).isActive());
      verify(client, times(2)).getUsers();
   }

   @Test
   void aReEnabledUserSignsInAndIsActiveAtOnce() {
      assertFalse(provider.getUser(user("JDoe")).isActive());
      when(client.isDisabledUser(eq("JDoe"), anyString())).thenReturn(false);

      assertTrue(provider.authenticate(user("JDoe"), ticket("JDoe")));
      assertTrue(provider.getUser(user("JDoe")).isActive());
      assertFalse(provider.isDirectoryDisabled(user("JDoe")));
   }

   @Test
   void aUserDisabledSinceTheLastLoadIsRefusedAtSignIn() {
      assertTrue(provider.getUser(user("svc")).isActive());
      when(client.isDisabledUser(eq("svc"), anyString())).thenReturn(true);

      assertFalse(provider.authenticate(user("svc"), ticket("svc")));
      assertFalse(provider.getUser(user("svc")).isActive());
   }

   @Test
   void theKnownStateDecidesWhenTheSignInQueryFails() {
      when(client.isDisabledUser(anyString(), anyString())).thenThrow(new RuntimeException("down"));

      assertFalse(provider.authenticate(user("JDoe"), ticket("JDoe")));
      assertTrue(provider.authenticate(user("svc"), ticket("svc")));
   }

   @Test
   void theOwnerInAChainAndTheSecurityProviderReportTheDisabledUser() throws Exception {
      AuthenticationChain chain = new AuthenticationChain();
      FileAuthenticationProvider file = mock(FileAuthenticationProvider.class);
      Field list = SecurityChain.class.getDeclaredField("providers");
      list.setAccessible(true);
      list.set(chain, new ArrayList<>(List.of(file, provider)));
      SecurityProvider security =
         CompositeSecurityProvider.create(chain, mock(AuthorizationProvider.class));

      assertTrue(security.isDirectoryDisabled(user("JDoe")));
      assertFalse(security.isDirectoryDisabled(user("svc")));

      // an earlier provider with the same name owns the user
      when(file.getUser(user("JDoe"))).thenReturn(new User(user("JDoe")));
      assertFalse(security.isDirectoryDisabled(user("JDoe")));
   }

   @Test
   void aDeactivatedFileUserIsNotDirectoryDisabled() {
      FileAuthenticationProvider file = mock(FileAuthenticationProvider.class, CALLS_REAL_METHODS);

      assertFalse(file.isDirectoryDisabled(user("JDoe")));
   }

   @Test
   void aFailedLoadIsRetried() {
      AtomicInteger loads = new AtomicInteger();

      try(LdapAuthenticationCache retrying = retryingCache(loads, true)) {
         retrying.load();
         await().until(() -> loads.get() >= 3);
      }
      catch(Exception e) {
         throw new AssertionError(e);
      }
   }

   @Test
   void aProviderThatIsNotInUseIsNotRetried() throws Exception {
      AtomicInteger loads = new AtomicInteger();

      try(LdapAuthenticationCache retrying = retryingCache(loads, false)) {
         retrying.load();
         Thread.sleep(600L);
         assertEquals(1, loads.get());
      }
   }

   private LdapAuthenticationCache retryingCache(AtomicInteger loads, boolean active) {
      TestProvider shortInterval = new TestProvider() {
         @Override
         long getCacheRefreshDelay() {
            return 100L;
         }
      };
      shortInterval.setProviderName("retry85881-" + (counter++));
      LdapAuthenticationCache result = new LdapAuthenticationCache(shortInterval) {
         @Override
         long runLoadTask(boolean force) throws Exception {
            if(loads.incrementAndGet() == 1) {
               throw new RuntimeException("directory is down");
            }

            return 100L;
         }
      };
      result.setMinRetryDelay(50L);
      result.setActiveProvider(() -> active);
      return result;
   }

   @Test
   void closingDropsThePendingReload() throws Exception {
      Field field = LdapAuthenticationCache.class.getDeclaredField("executor");
      field.setAccessible(true);
      ExecutorService executor = (ExecutorService) field.get(cache);

      cache.close();

      assertTrue(executor.awaitTermination(5L, TimeUnit.SECONDS));
   }

   @Test
   void aConfigurationWithoutTheSettingLoadsWithItOff() {
      ObjectNode config = (ObjectNode) provider.writeConfiguration(new ObjectMapper());
      GenericLdapAuthenticationProvider copy = new GenericLdapAuthenticationProvider();
      copy.readConfiguration(config);

      assertEquals("employeeType", copy.getDisabledAttribute());
      assertEquals("left", copy.getDisabledValue());
      assertEquals("employeeType=left", copy.getDisabledFilter());

      config.remove("disabledAttr");
      config.remove("disabledValue");
      copy.readConfiguration(config);

      assertEquals("", copy.getDisabledAttribute());
      assertNull(copy.getDisabledFilter());
   }

   @Test
   void theValueIsEncodedAndABadSettingIsRefused() {
      provider.setDisabledValue("*");
      assertEquals("employeeType=\\2a", provider.getDisabledFilter());

      provider.setDisabledValue("");
      assertThrows(SRSecurityException.class, provider::checkParameters);

      provider.setDisabledValue("left");
      provider.setDisabledAttribute("a)(uid=*");
      assertNull(provider.getDisabledFilter());
      assertThrows(SRSecurityException.class, provider::checkParameters);
   }

   @Test
   void activeDirectoryTestsTheDisabledBit() {
      assertEquals("userAccountControl:1.2.840.113556.1.4.803:=2",
                   new ADAuthenticationProvider().getDisabledFilter());
   }

   private static IdentityID user(String name) {
      return new IdentityID(name, Organization.getDefaultOrganizationID());
   }

   private static DefaultTicket ticket(String name) {
      return new DefaultTicket(user(name), "secret");
   }

   private static class TestProvider extends GenericLdapAuthenticationProvider {
      @Override
      protected LdapContext createContext() {
         return mock(LdapContext.class);
      }

      @Override
      protected boolean testContext(LdapContext context) {
         return true;
      }

      @Override
      protected boolean authenticate(IdentityID userid, String passwd, LdapContext context) {
         return true;
      }
   }

   private LdapAuthenticationClient client;
   private TestProvider provider;
   private LdapAuthenticationCache cache;
   private static int counter;
}
