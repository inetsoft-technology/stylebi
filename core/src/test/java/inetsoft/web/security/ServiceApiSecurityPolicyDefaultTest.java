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

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without a policy bean, {@link ServiceApiSecurityPolicy#get()} returns the community default:
 * no request is a service API request, there are no service API or public paths, no auth cookie
 * and no verified principal, whatever the request carries.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ServiceApiSecurityPolicyDefaultTest {
   @Test
   void getReturnsTheDefaultPolicyWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultServiceApiSecurityPolicy.class, ServiceApiSecurityPolicy.get());
   }

   @Test
   void noRequestIsAServiceApiRequest() {
      ServiceApiSecurityPolicy policy = ServiceApiSecurityPolicy.get();

      for(String path : new String[] { "/api/service/v1/sheets", "/api/em/security", "/", "" }) {
         MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
         request.setServletPath(path);
         assertFalse(policy.isServiceApiRequest(request), path);
      }
   }

   @Test
   void noPathsAndNoCookieAreDefined() {
      ServiceApiSecurityPolicy policy = ServiceApiSecurityPolicy.get();

      assertEquals(Collections.emptySet(), policy.getApiPaths());
      assertEquals(Collections.emptySet(), policy.getPublicPaths());
      assertNull(policy.getAuthCookieName());
   }

   @Test
   void noPrincipalIsVerifiedEvenWhenTheRequestCarriesOne() {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/service/v1");
      SRPrincipal principal = new SRPrincipal(new IdentityID("alice", "host-org"));
      request.setUserPrincipal(principal);
      request.setAttribute("verifiedPrincipal", principal);

      assertNull(ServiceApiSecurityPolicy.get().getVerifiedPrincipal(request));
   }
}
