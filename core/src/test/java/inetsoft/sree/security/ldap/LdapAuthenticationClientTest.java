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

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.User;
import inetsoft.uql.util.Identity;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Tag("core")
class LdapAuthenticationClientTest {
   // Bug #85154: LDAP has no disabled flag, so a user found in the directory is active
   @Test
   void getUser_returnsActiveUser() {
      LdapAuthenticationProvider provider = mock(LdapAuthenticationProvider.class);
      IdentityID id = new IdentityID("carol", "host-org");
      // no user bases, so the stored-case name lookup doesn't query a directory
      when(provider.getUserBases(any())).thenReturn(new String[0]);
      when(provider.searchRoles("carol", Identity.USER)).thenReturn(new String[] { "analyst" });
      when(provider.getUserGroups(id)).thenReturn(new String[] { "eng" });
      when(provider.getEmails(id)).thenReturn(new String[0]);

      User user = new LdapAuthenticationClient(provider).getUser(id);

      assertTrue(user.isActive());
      assertArrayEquals(new String[] { "eng" }, user.getGroups());
   }
}
