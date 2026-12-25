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
package inetsoft.sree.internal.cluster.ignite;

import inetsoft.test.*;
import inetsoft.util.config.InetsoftConfig;
import org.apache.ignite.Ignite;
import org.apache.ignite.Ignition;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that a node whose minReplicas-derived Ignite cache mode (Bug #75824) or backup count
 * (Bug #85532) disagrees with the cluster fails fast on join, instead of joining and later failing
 * with an unexplained cache mode or backups mismatch exception from Ignite itself.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("slow")
@Tag("cluster")
public class IgniteClusterCacheModeConsistencyTest {
   @TempDir
   Path clusterDir;

   @BeforeEach
   void saveMinNodes() {
      originalMinNodes = InetsoftConfig.getInstance().getCluster().getMinNodes();
   }

   @AfterEach
   void closeNodesAndRestoreMinNodes() {
      try {
         for(int i = nodes.size() - 1; i >= 0; i--) {
            nodes.get(i).close();
         }
      }
      finally {
         nodes.clear();
         InetsoftConfig.getInstance().getCluster().setMinNodes(originalMinNodes);
      }
   }

   @Test
   void joinFailsWhenCacheModeChangedAcrossThreshold() {
      // minNodes > 2 -> PARTITIONED, minNodes <= 2 -> REPLICATED. This simulates minReplicas
      // dropped across the threshold and applied as a rolling update instead of a full restart.
      IgniteCluster established = startCluster(3);

      assertJoinRefused(established, 2, "cache mode REPLICATED", "cache mode PARTITIONED");
   }

   @Test
   void joinSucceedsWhenCacheModeUnchanged() {
      IgniteCluster established = startCluster(3);
      startCluster(3);

      assertServerCount(established, 2);
   }

   @Test
   void joinFailsWhenBackupCountRaised() {
      IgniteCluster established = startCluster(3);

      assertJoinRefused(established, 4, "backup count 3", "backup count 2");
   }

   @Test
   void joinFailsWhenBackupCountLowered() {
      IgniteCluster established = startCluster(4);

      assertJoinRefused(established, 3, "backup count 2", "backup count 3");
   }

   @Test
   void joinSucceedsWhenBackupCountUnchanged() {
      // 4 and 5 both derive 3 backups, so this change can be applied as a rolling update
      IgniteCluster established = startCluster(4);
      startCluster(5);

      assertServerCount(established, 2);
   }

   @Test
   void matchingNodeJoinsWhileMismatchedNodeIsInTopology() {
      IgniteCluster established = startCluster(3);

      // a raw server node, standing for a mismatched joiner that has joined discovery and has not
      // failed its own check and left yet
      try(Ignite mismatched = Ignition.start(createConfig(4))) {
         IgniteCluster joiner = startCluster(3);

         assertServerCount(established, 3);
         assertServerCount(joiner, 3);
      }
   }

   private IgniteCluster startCluster(int minNodes) {
      IgniteCluster cluster = IgniteClusterTestUtils.getIgniteCluster(createConfig(minNodes));
      nodes.add(cluster);
      return cluster;
   }

   /**
    * Creates the configuration of a node that was started with the given minNodes. The value is
    * read from a JVM-wide config, so it stays in effect until the next call.
    */
   private IgniteConfiguration createConfig(int minNodes) {
      InetsoftConfig.getInstance().getCluster().setMinNodes(minNodes);
      IgniteConfiguration config = IgniteCluster.getDefaultConfig(clusterDir);
      config.setIgniteInstanceName("consistency" + (++nodeCount));
      int[] ports;

      try {
         ports = IgniteClusterTestUtils.freePorts(2);
      }
      catch(IOException e) {
         throw new UncheckedIOException(e);
      }

      TcpDiscoverySpi discovery = new TcpDiscoverySpi();
      discovery.setIpFinder(ipFinder);
      discovery.setLocalAddress("127.0.0.1");
      discovery.setLocalPort(ports[0]);
      // the default range of 100 makes Ignite reject a free port above 65435
      discovery.setLocalPortRange(0);
      config.setDiscoverySpi(discovery);

      TcpCommunicationSpi communication = new TcpCommunicationSpi();
      communication.setLocalAddress("127.0.0.1");
      communication.setLocalPort(ports[1]);
      communication.setLocalPortRange(0);
      config.setCommunicationSpi(communication);
      return config;
   }

   private void assertJoinRefused(IgniteCluster established, int minNodes, String local,
                                  String remote)
   {
      IllegalStateException ex =
         assertThrows(IllegalStateException.class, () -> startCluster(minNodes));
      String message = ex.getMessage();

      assertTrue(message.contains("computed Ignite " + local), message);
      assertTrue(message.contains("running with " + remote), message);
      assertTrue(message.contains("restarting every node"), message);
      // the refused node must leave the cluster
      assertServerCount(established, 1);
   }

   private static void assertServerCount(IgniteCluster cluster, int count) {
      await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertEquals(
         count, cluster.getIgniteInstance().cluster().forServers().nodes().size()));
   }

   private final TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder(true);
   private final List<IgniteCluster> nodes = new ArrayList<>();
   private int nodeCount;
   private int originalMinNodes;
}
