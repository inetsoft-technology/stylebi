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
package inetsoft.web.portal;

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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without an entry bean, {@link PortalEntryExtension#get()} returns the community default: the
 * portal shows no extension entry and has no URL for one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PortalEntryExtensionDefaultTest {
   @Test
   void getReturnsTheDefaultEntryWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultPortalEntryExtension.class, PortalEntryExtension.get());
   }

   @Test
   void theEntryIsNeverVisible() throws Exception {
      PortalEntryExtension entry = PortalEntryExtension.get();

      assertFalse(entry.isVisible(new SRPrincipal(new IdentityID("alice", "host-org"))));
      assertFalse(entry.isVisible(null));
   }

   @Test
   void theEntryHasNoUrl() {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/portal");
      request.setServerName("portal.example.com");

      assertNull(PortalEntryExtension.get().getUrl(request));
      assertNull(PortalEntryExtension.get().getUrl(null));
   }
}
