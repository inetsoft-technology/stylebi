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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * A salted, one-way fingerprint of the password that a {@link BasicAuthenticationFilter} login
 * verified for the principal of an HTTP session (Bug #84134). The filter keeps it as a session
 * attribute so that a later Basic request on the same session can be recognized as a repeat of
 * that verified login and reuse the session, while any other password for the same user name
 * is sent through a full authentication instead. The password itself is never stored.
 *
 * <p>The fingerprint is bound to the name of the principal that was authenticated, so it is of
 * no use for a session whose principal is another user (e.g. a login-as session). It is
 * serializable because HTTP session attributes may be serialized (session persistence, cluster
 * replication); it holds only the salt and the derived key.
 */
final class SessionCredentialFingerprint implements Serializable {
   /**
    * Session attribute under which the fingerprint of the verified login is kept.
    */
   static final String ATTRIBUTE = "inetsoft.web.security.SessionCredentialFingerprint";

   private SessionCredentialFingerprint(String principalName, byte[] salt, byte[] hash) {
      this.principalName = principalName;
      this.salt = salt;
      this.hash = hash;
   }

   /**
    * Creates the fingerprint of a verified login.
    *
    * @param principalName the name of the authenticated session principal.
    * @param password      the password that was verified for it.
    *
    * @return the fingerprint, or <tt>null</tt> if it could not be computed (the session then
    *         simply has none, and a later Basic request re-authenticates).
    */
   static SessionCredentialFingerprint create(String principalName, String password) {
      if(password == null) {
         return null;
      }

      try {
         byte[] salt = new byte[SALT_BYTES];
         RANDOM.nextBytes(salt);
         String name = principalName == null ? "" : principalName;
         return new SessionCredentialFingerprint(name, salt, derive(name, password, salt));
      }
      catch(Exception e) {
         LOG.warn("Failed to compute the session credential fingerprint: {}", e.toString());
         return null;
      }
   }

   /**
    * Determines if the password is the one verified for the given principal.
    *
    * @param principalName the name of the principal of the session being reused.
    * @param password      the password presented by the request.
    *
    * @return <tt>true</tt> only if the fingerprint belongs to that principal and the password
    *         matches; <tt>false</tt> otherwise, including on any error.
    */
   boolean matches(String principalName, String password) {
      String name = principalName == null ? "" : principalName;

      if(password == null || !this.principalName.equals(name)) {
         return false;
      }

      try {
         // constant-time comparison of the derived keys
         return MessageDigest.isEqual(hash, derive(name, password, salt));
      }
      catch(Exception e) {
         LOG.warn("Failed to check the session credential fingerprint: {}", e.toString());
         return false;
      }
   }

   private static byte[] derive(String principalName, String password, byte[] salt)
      throws Exception
   {
      // the principal name is part of the salt so that the key is bound to it
      byte[] nameBytes = principalName.getBytes(StandardCharsets.UTF_8);
      byte[] fullSalt = Arrays.copyOf(salt, salt.length + nameBytes.length);
      System.arraycopy(nameBytes, 0, fullSalt, salt.length, nameBytes.length);
      PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), fullSalt, ITERATIONS, KEY_BITS);

      try {
         return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
            .getEncoded();
      }
      finally {
         spec.clearPassword();
      }
   }

   private final String principalName;
   private final byte[] salt;
   private final byte[] hash;

   private static final long serialVersionUID = 1L;
   private static final int SALT_BYTES = 16;
   private static final int ITERATIONS = 10_000;
   private static final int KEY_BITS = 256;
   private static final SecureRandom RANDOM = new SecureRandom();
   private static final Logger LOG = LoggerFactory.getLogger(SessionCredentialFingerprint.class);
}
