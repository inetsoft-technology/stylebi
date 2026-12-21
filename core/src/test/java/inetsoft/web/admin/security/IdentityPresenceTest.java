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

import inetsoft.sree.security.AuthenticationProvider;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.util.Identity;
import inetsoft.web.admin.security.IdentityPresence.Presence;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Pins the three results of {@link IdentityPresence#read}.
 */
@Tag("core")
class IdentityPresenceTest {
   private static final IdentityID BOB = new IdentityID("bob", "orgA");
   private static final IdentityID ORG = new IdentityID("orgA", "orgA");
   private final AuthenticationProvider provider = mock(AuthenticationProvider.class);

   @Test
   void aUserTheProviderHoldsExists() {
      when(provider.getUser(BOB)).thenReturn(mock(inetsoft.sree.security.User.class));

      assertEquals(Presence.EXISTS, IdentityPresence.read(provider, BOB, Identity.USER));
   }

   @Test
   void aUserTheProviderDoesNotHoldIsGone() {
      assertEquals(Presence.GONE, IdentityPresence.read(provider, BOB, Identity.USER));
   }

   @Test
   void aFailedReadOfAUserIsUnknownNotGone() {
      when(provider.getUser(BOB)).thenThrow(new IllegalStateException("storage down"));

      assertEquals(Presence.UNKNOWN, IdentityPresence.read(provider, BOB, Identity.USER));
   }

   @Test
   void anOrganizationIsReadByItsOrganizationId() {
      when(provider.getOrganization("orgA")).thenReturn(mock(inetsoft.sree.security.Organization.class));

      assertEquals(Presence.EXISTS,
                   IdentityPresence.read(provider, ORG, Identity.ORGANIZATION));
      assertEquals(Presence.GONE,
                   IdentityPresence.read(provider, new IdentityID("orgB", "orgB"),
                                         Identity.ORGANIZATION));
   }

   @Test
   void aFailedReadOfAnOrganizationIsUnknown() {
      when(provider.getOrganization(anyString())).thenThrow(new RuntimeException("x"));

      assertEquals(Presence.UNKNOWN,
                   IdentityPresence.read(provider, ORG, Identity.ORGANIZATION));
   }

   @Test
   void otherTypesAreUnknown() {
      assertEquals(Presence.UNKNOWN, IdentityPresence.read(provider, BOB, Identity.GROUP));
      assertEquals(Presence.UNKNOWN, IdentityPresence.read(provider, BOB, Identity.ROLE));
   }
}
