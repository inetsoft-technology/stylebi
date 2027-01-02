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
package inetsoft.web.security;

import inetsoft.sree.ClientInfo;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85881: open sessions of users that the directory reports as disabled are ended.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DirectoryDisabledSessionSweeperTest {
   @BeforeEach
   void setUp() {
      engine = mock(SecurityEngine.class);
      provider = mock(SecurityProvider.class);
      authenticationService = mock(AuthenticationService.class);
      when(engine.isSecurityEnabled()).thenReturn(true);
      when(engine.getSecurityProvider()).thenReturn(provider);
      sweeper = new DirectoryDisabledSessionSweeper(
         engine, mock(SessionLicenseServiceProvider.class), authenticationService);
   }

   @Test
   void aPasswordSessionOfADisabledUserIsEnded() {
      SRPrincipal disabled = principal("jdoe");
      // every password login is marked this way
      disabled.setProperty("__internal__", "true");
      SRPrincipal enabled = principal("svc");
      SRPrincipal anonymous = principal(ClientInfo.ANONYMOUS);
      when(engine.getActivePrincipalList()).thenReturn(List.of(disabled, enabled, anonymous));
      when(provider.isDirectoryDisabled(disabled.getIdentityID())).thenReturn(true);
      when(provider.isDirectoryDisabled(anonymous.getIdentityID())).thenReturn(true);

      sweeper.sweep();

      verify(authenticationService).logout(
         same(disabled), eq("10.0.0.1"), anyString(), eq(true));
      verifyNoMoreInteractions(authenticationService);
   }

   @Test
   void oneFailingUserDoesNotStopTheOthers() {
      SRPrincipal broken = principal("broken");
      SRPrincipal disabled = principal("jdoe");
      when(engine.getActivePrincipalList()).thenReturn(List.of(broken, disabled));
      when(provider.isDirectoryDisabled(broken.getIdentityID()))
         .thenThrow(new RuntimeException("down"));
      when(provider.isDirectoryDisabled(disabled.getIdentityID())).thenReturn(true);

      sweeper.sweep();

      verify(authenticationService).logout(same(disabled), any(), anyString(), eq(true));
   }

   private static SRPrincipal principal(String name) {
      IdentityID id = new IdentityID(name, Organization.getDefaultOrganizationID());
      return new SRPrincipal(new ClientInfo(id, "10.0.0.1"), new IdentityID[0], new String[0],
                             id.getOrgID(), 1L);
   }

   private SecurityEngine engine;
   private SecurityProvider provider;
   private AuthenticationService authenticationService;
   private DirectoryDisabledSessionSweeper sweeper;
}
