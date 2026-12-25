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
package inetsoft.web.wiz.security;

import com.nimbusds.jwt.SignedJWT;
import inetsoft.sree.internal.cluster.Cluster;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Cluster-wide denylist of revoked WIZ plugin bearer tokens (bug #82841). The key is the
 * canonical token hash from {@link #hash(SignedJWT)}, the value is the token's expiration in
 * epoch milliseconds; an entry is dropped once the token would have expired anyway.
 */
public final class WizTokenDenylist {
   private WizTokenDenylist() {
   }

   /**
    * Returns the canonical hash of a JWT: the lowercase hex SHA-256 of its signing input
    * ({@code header.payload}, exactly as signed), a {@code '.'} separator, and the <b>decoded</b>
    * signature bytes.
    * <p>
    * The raw token string must not be hashed: base64url decoding ignores the unused low bits of
    * the signature's last character, so several distinct strings decode to the same signature
    * and all verify. Hashing the decoded bytes gives every such variant the same key, so a
    * revoked token cannot be replayed by altering that character. The signing input needs no
    * decoding because the signature covers its exact characters.
    */
   public static String hash(SignedJWT jwt) {
      try {
         MessageDigest digest = MessageDigest.getInstance("SHA-256");
         digest.update(jwt.getSigningInput());
         digest.update((byte) '.');
         digest.update(jwt.getSignature().decode());
         return HexFormat.of().formatHex(digest.digest());
      }
      catch(NoSuchAlgorithmException e) {
         throw new IllegalStateException(e);
      }
   }

   /**
    * Parses a serialized JWS and returns its canonical {@link #hash(SignedJWT) hash}.
    *
    * @throws IllegalArgumentException if the token is not a signed JWT.
    */
   public static String hash(String token) {
      try {
         return hash(SignedJWT.parse(token));
      }
      catch(ParseException e) {
         throw new IllegalArgumentException("Not a signed JWT", e);
      }
   }

   /**
    * Denylists the token hash until the token's expiration and evicts expired entries.
    */
   public static void revoke(String tokenHash, long expiresAtMs) {
      Map<String, Long> map = map();
      long now = System.currentTimeMillis();
      // The cluster map's entrySet() is a detached copy, so evict by key.
      List<String> expired = new ArrayList<>();

      for(Map.Entry<String, Long> entry : map.entrySet()) {
         if(entry.getValue() != null && entry.getValue() < now) {
            expired.add(entry.getKey());
         }
      }

      expired.forEach(map::remove);
      map.put(tokenHash, expiresAtMs);
   }

   /**
    * Revokes every token issued to a StyleBI browser session (the token's {@code clientSession}
    * claim), for when that session logs out. Held for the longest a token lives, so a token
    * issued before the logout stays refused until it would have expired anyway.
    */
   public static void revokeSession(String sessionId, long expiresAtMs) {
      if(sessionId != null && !sessionId.isEmpty()) {
         revoke(SESSION_PREFIX + sessionId, expiresAtMs);
      }
   }

   /**
    * @return true if the session logged out and the tokens issued to it have not yet expired.
    */
   public static boolean isSessionRevoked(String sessionId) {
      return sessionId != null && !sessionId.isEmpty() && isRevoked(SESSION_PREFIX + sessionId);
   }

   /**
    * @return true if the token hash was revoked and the token has not yet expired.
    */
   public static boolean isRevoked(String tokenHash) {
      Long exp = map().get(tokenHash);
      return exp != null && exp >= System.currentTimeMillis();
   }

   private static Map<String, Long> map() {
      Map<String, Long> m = testMap;
      return m != null ? m : Cluster.getInstance().getReplicatedMap(MAP_NAME);
   }

   /**
    * Replaces the cluster map, for unit tests only; pass null to restore.
    */
   public static void setMapForTesting(Map<String, Long> map) {
      testMap = map;
   }

   private static volatile Map<String, Long> testMap;
   private static final String MAP_NAME = "inetsoft.web.wiz.revokedTokens";
   private static final String SESSION_PREFIX = "session:";
}
