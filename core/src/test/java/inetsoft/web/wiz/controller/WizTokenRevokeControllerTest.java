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
package inetsoft.web.wiz.controller;

import inetsoft.web.wiz.security.WizServiceAuthenticationFilter;
import inetsoft.web.wiz.security.WizTokenDenylist;
import org.junit.jupiter.api.*;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class WizTokenRevokeControllerTest {
   @BeforeEach
   void setUp() {
      denylist = new ConcurrentHashMap<>();
      WizTokenDenylist.setMapForTesting(denylist);
   }

   @AfterEach
   void tearDown() {
      WizTokenDenylist.setMapForTesting(null);
   }

   @Test
   void revoke_verifiedToken_denylistsVerifiedHashAndReturnsExpiry() {
      Date exp = new Date(System.currentTimeMillis() + 3600_000L);
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/wiz/v1/auth/revoke");
      request.addHeader("Authorization", "Bearer abc.def.ghi");
      request.setAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_EXPIRATION_ATTR, exp);
      request.setAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_HASH_ATTR, "verified-hash");

      ResponseEntity<Map<String, Object>> response = new WizTokenRevokeController().revoke(request);

      assertEquals(200, response.getStatusCode().value());
      assertEquals(Boolean.TRUE, response.getBody().get("revoked"));
      assertEquals(exp.getTime(), response.getBody().get("expiresAt"));
      assertTrue(WizTokenDenylist.isRevoked("verified-hash"),
                 "the filter's canonical hash, not a hash of the header string, is denylisted");
   }

   @Test
   void revoke_unverifiedToken_is401AndRevokesNothing() {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/wiz/v1/auth/revoke");
      request.addHeader("Authorization", "Bearer abc.def.ghi");

      ResponseEntity<Map<String, Object>> response = new WizTokenRevokeController().revoke(request);

      assertEquals(401, response.getStatusCode().value());
      assertTrue(denylist.isEmpty());
   }

   @Test
   void revoke_expirationWithoutVerifiedHash_is401AndRevokesNothing() {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/wiz/v1/auth/revoke");
      request.addHeader("Authorization", "Bearer abc.def.ghi");
      request.setAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_EXPIRATION_ATTR,
                           new Date(System.currentTimeMillis() + 3600_000L));

      ResponseEntity<Map<String, Object>> response = new WizTokenRevokeController().revoke(request);

      assertEquals(401, response.getStatusCode().value());
      assertTrue(denylist.isEmpty());
   }

   @Test
   void denylist_expiredEntry_isNotRevokedAndIsEvicted() {
      WizTokenDenylist.revoke("old", System.currentTimeMillis() - 1000L);
      assertFalse(WizTokenDenylist.isRevoked("old"));
      WizTokenDenylist.revoke("new", System.currentTimeMillis() + 60_000L);
      assertTrue(WizTokenDenylist.isRevoked("new"));
   }

   @Test
   void denylist_revoke_evictsExpiredKeysFromMapWhoseViewsAreCopies() {
      // Mirrors IgniteDistributedMap, whose values()/entrySet() return detached copies.
      Map<String, Long> copying = new ConcurrentHashMap<>() {
         @Override
         public java.util.Collection<Long> values() {
            return new java.util.ArrayList<>(super.values());
         }

         @Override
         public java.util.Set<Map.Entry<String, Long>> entrySet() {
            return new java.util.HashSet<>(super.entrySet());
         }
      };
      WizTokenDenylist.setMapForTesting(copying);

      WizTokenDenylist.revoke("old", System.currentTimeMillis() - 1000L);
      WizTokenDenylist.revoke("new", System.currentTimeMillis() + 60_000L);

      assertFalse(copying.containsKey("old"), "expired entry must be removed from the map");
      assertTrue(copying.containsKey("new"));
   }

   private Map<String, Long> denylist;
}
