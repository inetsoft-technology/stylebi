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
package inetsoft.web.health;

import inetsoft.util.health.ClusterHealthService;
import inetsoft.util.health.ClusterHealthStatus;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * {@code ClusterHealthIndicator} reports the health of the cluster for Kubernetes
 * readiness probes. The cluster is considered healthy when the partition map
 * exchange is complete and the topology is stable.
 */
@Component
public class ClusterHealthIndicator implements HealthIndicator {
   public ClusterHealthIndicator(ClusterHealthService service) {
      this.service = service;
   }

   @Override
   public Health health() {
      ClusterHealthStatus status = service.getStatus();

      Health.Builder builder = status.isReady() ? Health.up() : Health.down();
      builder.withDetail("message", status.getMessage());

      // information only, a cluster without TLS is not unhealthy
      if(status.getTlsStatus() != null) {
         builder.withDetail("tls", status.getTlsStatus().getId());
      }

      return builder.build();
   }

   private final ClusterHealthService service;
}
