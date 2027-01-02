/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.sree.internal.cluster;

/**
 * Thrown when the CA settings of the cluster are complete but cannot be used for TLS.
 */
public class ClusterTlsException extends IllegalStateException {
   ClusterTlsException(Reason reason, String detail) {
      this(reason, detail, null);
   }

   ClusterTlsException(Reason reason, String detail, Throwable cause) {
      super("Cluster mode requires TLS, but TLS could not be set up from the configured CA " +
            "settings: " + detail + ". " + ClusterTls.HELP, cause);
      this.reason = reason;
      this.detail = detail;
   }

   public Reason getReason() {
      return reason;
   }

   /**
    * Gets the part of the message that describes the problem.
    */
   public String getDetail() {
      return detail;
   }

   private final Reason reason;
   private final String detail;

   public enum Reason {
      WRONG_PASSWORD, KEY_NOT_ENCRYPTED, KEY_NOT_RSA, NO_COMMON_NAME, EXPIRED, NOT_YET_VALID,
      KEY_MISMATCH, INVALID_KEY, INVALID_CERTIFICATE, UNREADABLE_FILE, STORE_NOT_WRITABLE
   }
}
