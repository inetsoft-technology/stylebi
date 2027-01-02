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

import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85881: an SSO sign in by a user that the directory reports as disabled creates no session.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AbstractSecurityFilterDisabledUserTest {
   @Test
   void ssoSignInOfADisabledUserIsRefusedBeforeAnySession() {
      SecurityEngine engine = mock(SecurityEngine.class);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(engine.getSecurityProvider()).thenReturn(provider);
      when(provider.isDirectoryDisabled(any())).thenReturn(true);
      AuthenticationService authenticationService = mock(AuthenticationService.class);
      HttpServletRequest request = mock(HttpServletRequest.class);
      AbstractSecurityFilter filter = new AbstractSecurityFilter(
         mock(SessionLicenseServiceProvider.class), authenticationService)
      {
         @Override
         public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain) {
         }

         @Override
         protected SecurityEngine getSecurityEngine() {
            return engine;
         }
      };
      SRPrincipal principal = new SRPrincipal(
         new IdentityID("jdoe", Organization.getDefaultOrganizationID()));

      assertThrows(AuthenticationFailureException.class,
                   () -> filter.createSSOSession(request, principal));
      verifyNoInteractions(request, authenticationService);
   }
}
