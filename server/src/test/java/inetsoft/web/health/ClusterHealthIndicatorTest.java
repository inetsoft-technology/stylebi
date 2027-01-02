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
package inetsoft.web.health;

import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import inetsoft.util.health.ClusterHealthService;
import inetsoft.util.health.ClusterHealthStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * Bug #85244: the cluster health shows the TLS state as an extra detail, and the state never
 * changes the health.
 */
class ClusterHealthIndicatorTest {
   @ParameterizedTest
   @CsvSource({ "ENABLED,enabled", "DISABLED,disabled", "NOT_APPLICABLE,notApplicable" })
   void readyClusterIsUpWithEveryTlsState(ClusterTlsStatus tls, String detail) {
      Health health = health(new ClusterHealthStatus(true, "Cluster is ready", tls));

      assertEquals(Status.UP, health.getStatus());
      assertEquals(Map.of("message", "Cluster is ready", "tls", detail), health.getDetails());
   }

   @Test
   void notReadyClusterIsDown() {
      Health health = health(
         new ClusterHealthStatus(false, "Cluster topology not ready", ClusterTlsStatus.ENABLED));

      assertEquals(Status.DOWN, health.getStatus());
      assertEquals(Map.of("message", "Cluster topology not ready", "tls", "enabled"),
                   health.getDetails());
   }

   @Test
   void unknownTlsStateIsLeftOut() {
      Health health = health(new ClusterHealthStatus(true, "Cluster is ready"));

      assertEquals(Status.UP, health.getStatus());
      assertEquals(Map.of("message", "Cluster is ready"), health.getDetails());
   }

   private static Health health(ClusterHealthStatus status) {
      ClusterHealthService service = mock(ClusterHealthService.class);
      when(service.getStatus()).thenReturn(status);
      return new ClusterHealthIndicator(service).health();
   }
}
