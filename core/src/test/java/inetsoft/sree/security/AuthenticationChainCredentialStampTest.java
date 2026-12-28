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
package inetsoft.sree.security;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The credential stamp of a chain and of a security provider comes from the provider that owns
 * the user, and a failed lookup is never reported as "cannot tell".
 */
@Tag("core")
class AuthenticationChainCredentialStampTest {
   private static final IdentityID USER = new IdentityID("alice", "host-org");

   @Test
   void stampComesFromTheProviderThatOwnsTheUser() {
      AuthenticationProvider other = mock(AuthenticationProvider.class);
      AuthenticationProvider owner = mock(AuthenticationProvider.class);
      when(owner.getUser(USER)).thenReturn(new User(USER));
      when(owner.getCredentialStamp(USER)).thenReturn("stamp");

      AuthenticationProvider later = mock(AuthenticationProvider.class);

      assertEquals("stamp", chainOf(other, owner, later).getCredentialStamp(USER));
      verifyNoInteractions(later);
   }

   @Test
   void ownerThatCannotTellEndsTheSearch() {
      AuthenticationProvider owner = mock(AuthenticationProvider.class);
      when(owner.getUser(USER)).thenReturn(new User(USER));
      AuthenticationProvider later = mock(AuthenticationProvider.class);
      when(later.getCredentialStamp(USER)).thenReturn("stamp");

      assertNull(chainOf(owner, later).getCredentialStamp(USER));
      verifyNoInteractions(later);
   }

   @Test
   void failingStampOfAnEarlierProviderPropagates() {
      // its getUser answers null, like a database provider whose user list query failed
      AuthenticationProvider failing = mock(AuthenticationProvider.class);
      when(failing.getCredentialStamp(USER)).thenThrow(new IllegalStateException("down"));
      AuthenticationProvider later = mock(AuthenticationProvider.class);
      when(later.getCredentialStamp(USER)).thenReturn("stamp");
      AuthenticationChain chain = chainOf(failing, later);

      assertThrows(IllegalStateException.class, () -> chain.getCredentialStamp(USER));
   }

   @Test
   void unknownUserHasNoStamp() {
      assertNull(chainOf(mock(AuthenticationProvider.class)).getCredentialStamp(USER));
   }

   @Test
   void failingEarlierProviderPropagates() {
      AuthenticationProvider failing = mock(AuthenticationProvider.class);
      when(failing.getUser(USER)).thenThrow(new IllegalStateException("down"));
      AuthenticationProvider owner = mock(AuthenticationProvider.class);
      when(owner.getUser(USER)).thenReturn(new User(USER));
      AuthenticationChain chain = chainOf(failing, owner);

      assertThrows(IllegalStateException.class, () -> chain.getCredentialStamp(USER));
   }

   @Test
   void securityProviderDelegatesToItsAuthenticationProvider() {
      AuthenticationProvider authentication = mock(AuthenticationProvider.class);
      when(authentication.getCredentialStamp(USER)).thenReturn("stamp");
      SecurityProvider provider = mock(AbstractSecurityProvider.class, withSettings()
         .useConstructor(authentication, mock(AuthorizationProvider.class))
         .defaultAnswer(CALLS_REAL_METHODS));

      assertEquals("stamp", provider.getCredentialStamp(USER));
   }

   private static AuthenticationChain chainOf(AuthenticationProvider... providers) {
      AuthenticationChain chain = new AuthenticationChain() {
         @Override
         void initialize() {
         }
      };
      chain.getProviderList().addAll(List.of(providers));
      return chain;
   }
}
