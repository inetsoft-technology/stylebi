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
import inetsoft.sree.security.ldap.GenericLdapAuthenticationProvider;
import inetsoft.util.MessageException;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85881: the generic LDAP disabled user setting is carried through a save, and a setting that
 * would lock out the user saving it is refused.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AuthenticationProviderServiceDisabledSettingTest {
   @Test
   void theSettingSurvivesTheModelRoundTrip() throws Exception {
      GenericLdapAuthenticationProvider provider = new GenericLdapAuthenticationProvider();
      provider.setDisabledAttribute("employeeType");
      provider.setDisabledValue("left");
      provider.setProtocol("ldap");
      provider.setRootDn("dc=x");
      LdapAuthenticationProviderModel model = AuthenticationProviderModel.builder()
         .providerName("ldap")
         .providerType(SecurityProviderType.LDAP)
         .ldapProviderModel(provider)
         .build()
         .ldapProviderModel();

      assertEquals("employeeType", model.disabledAttr());

      Method create = AuthenticationProviderService.class
         .getDeclaredMethod("createLDAPProvider", LdapAuthenticationProviderModel.class);
      create.setAccessible(true);
      GenericLdapAuthenticationProvider copy = (GenericLdapAuthenticationProvider) create.invoke(
         mock(AuthenticationProviderService.class),
         LdapAuthenticationProviderModel.builder().from(model).adminID("admin").password("pw")
            .protocol("ldap").hostName("localhost").hostPort(389).rootDN("dc=x")
            .userFilter("(a=b)").userBase("ou=p").groupBase("ou=g").roleBase("ou=r").build());

      assertEquals("employeeType", copy.getDisabledAttribute());
      assertEquals("left", copy.getDisabledValue());
   }

   @Test
   void aSettingThatDisablesTheEditorIsRefused() {
      GenericLdapAuthenticationProvider saved = mock(GenericLdapAuthenticationProvider.class);
      when(saved.isDisabledInSource("admin")).thenReturn(true);

      assertInstanceOf(MessageException.class, assertThrows(
         InvocationTargetException.class, () -> check(saved, List.of())).getCause());
   }

   @Test
   void anEditorOwnedByAnEarlierProviderIsNotAffected() throws Exception {
      GenericLdapAuthenticationProvider saved = mock(GenericLdapAuthenticationProvider.class);
      when(saved.isDisabledInSource("admin")).thenReturn(true);
      AuthenticationProvider earlier = mock(AuthenticationProvider.class);
      when(earlier.getUser(any())).thenReturn(new User());

      check(saved, List.of(earlier));
   }

   private static void check(AuthenticationProvider saved, List<AuthenticationProvider> preceding)
      throws Exception
   {
      Principal principal = () ->
         new IdentityID("admin", Organization.getDefaultOrganizationID()).convertToKey();
      Method check = AuthenticationProviderService.class.getDeclaredMethod(
         "requireEditorStaysEnabled", AuthenticationProvider.class, List.class, Principal.class);
      check.setAccessible(true);
      check.invoke(mock(AuthenticationProviderService.class), saved, preceding, principal);
   }
}
