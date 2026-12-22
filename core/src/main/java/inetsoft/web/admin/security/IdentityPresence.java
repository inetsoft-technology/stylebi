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

/**
 * The three-valued read of a user or an organization from an authentication provider, for code
 * outside this package that has to know whether an identity exists without taking a failed read
 * for an answer (the recovery sweep of the Wiz identity events). It is the same read that settles
 * an operation of {@link IdentityService} for the {@link IdentityLifecycleObserver}.
 */
public final class IdentityPresence {
   private IdentityPresence() {
   }

   /**
    * The result of reading an identity from a provider.
    */
   public enum Presence {
      /** The provider holds the identity. */
      EXISTS,
      /** The provider was read and does not hold the identity. */
      GONE,
      /** The read failed, or the type is not supported: neither answer is known. */
      UNKNOWN
   }

   /**
    * Reads a user or an organization from the provider. A failed read is {@link Presence#UNKNOWN},
    * not an answer either way, and so is any other type. An organization is read by the
    * organization id of the identity id.
    *
    * @param type {@link inetsoft.uql.util.Identity#USER} or
    *             {@link inetsoft.uql.util.Identity#ORGANIZATION}.
    */
   public static Presence read(AuthenticationProvider provider, IdentityID id, int type) {
      return Presence.valueOf(IdentityLifecycleSupport.read(provider, id, type).name());
   }
}
