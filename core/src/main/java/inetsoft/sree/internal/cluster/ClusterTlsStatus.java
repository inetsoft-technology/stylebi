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

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Whether a running cluster node uses TLS for its cluster traffic. This is information only: no
 * value means that the node is unhealthy or not ready.
 */
public enum ClusterTlsStatus {
   /**
    * The node talks to the other cluster nodes over TLS.
    */
   ENABLED("enabled"),

   /**
    * The node is part of a cluster that runs without TLS.
    */
   DISABLED("disabled"),

   /**
    * The node runs in single node mode, so there is no cluster traffic to other hosts.
    */
   NOT_APPLICABLE("notApplicable");

   ClusterTlsStatus(String id) {
      this.id = id;
   }

   /**
    * Gets the name of this status in the health output and in the REST models.
    */
   @JsonValue
   public String getId() {
      return id;
   }

   private final String id;
}
