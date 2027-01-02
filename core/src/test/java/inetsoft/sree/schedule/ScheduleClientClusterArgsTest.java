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
package inetsoft.sree.schedule;

import inetsoft.util.config.ClusterConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: the scheduler process gets the cluster mode of the server, also when the server got
 * it from a system property.
 */
@Tag("core")
class ScheduleClientClusterArgsTest {
   @Test
   void clusterModeOfTheServerIsPassed() {
      ClusterConfig config = new ClusterConfig();
      assertEquals(List.of(SINGLE_NODE + "false", TLS_DISABLED + "false"),
                   ScheduleClient.getClusterArgs("", config));

      config.setTlsDisabled(true);
      assertEquals(List.of(SINGLE_NODE + "false", TLS_DISABLED + "true"),
                   ScheduleClient.getClusterArgs("-Xmx1g", config));

      config.setTlsDisabled(false);
      config.setSingleNode(true);
      assertEquals(List.of(SINGLE_NODE + "true", TLS_DISABLED + "false"),
                   ScheduleClient.getClusterArgs("", config));
   }

   @Test
   void schedulerOptionsAreNotRepeated() {
      ClusterConfig config = new ClusterConfig();
      config.setTlsDisabled(true);
      assertEquals(List.of(SINGLE_NODE + "false"),
                   ScheduleClient.getClusterArgs("-Xmx1g " + TLS_DISABLED + "false", config));
      assertEquals(List.of(TLS_DISABLED + "true"),
                   ScheduleClient.getClusterArgs(SINGLE_NODE + "false", config));
   }

   @Test
   void secretsAreNotPassed() {
      ClusterConfig config = new ClusterConfig();
      config.setCaKey("ca-key-85244");
      config.setCaKeyPassword("ca-password-85244");
      assertFalse(ScheduleClient.getClusterArgs("", config).toString().contains("85244"));
   }

   private static final String SINGLE_NODE = "-DinetsoftConfig.cluster.singleNode=";
   private static final String TLS_DISABLED = "-DinetsoftConfig.cluster.tlsDisabled=";
}
