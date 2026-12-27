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
package inetsoft.sree.internal.cluster.ignite;

import inetsoft.sree.internal.cluster.ignite.MinorityIslandDetector.Island;
import org.apache.ignite.Ignite;
import org.apache.ignite.cluster.ClusterNode;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.multicast.TcpDiscoveryMulticastIpFinder;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #78105: the rule that picks which cluster island keeps serving must give the same answer
 * on every island, so that exactly one survives.
 */
@Tag("core")
class MinorityIslandDetectorTest {
   @Test
   void moreServersWins() {
      Island large = Island.of(List.of(node(id(5), 300L), node(id(6), 400L)));
      Island small = Island.of(List.of(node(id(1), 100L)));

      assertTrue(large.beats(small));
      assertFalse(small.beats(large), "the older node alone doesn't beat a larger cluster");
   }

   @Test
   void tieGoesToTheEarliestStartedMember() {
      Island first = Island.of(List.of(node(id(9), 100L)));
      Island second = Island.of(List.of(node(id(1), 200L)));
      Island third = Island.of(List.of(node(id(2), 300L)));

      assertTrue(first.beats(second));
      assertTrue(first.beats(third));
      assertFalse(second.beats(first));
      assertFalse(third.beats(first));
      assertTrue(second.beats(third));
   }

   @Test
   void tieWithoutStartTimesGoesToTheSmallestNodeId() {
      Island a = Island.of(List.of(node(id(1), null)));
      Island b = Island.of(List.of(node(id(2), null)));

      assertTrue(a.beats(b));
      assertFalse(b.beats(a));
      assertFalse(a.beats(a), "an island never beats itself");
   }

   @Test
   void deploymentFingerprintOfStaticMembersDependsOnBasePortOnly() {
      String a = fingerprint(47500, "10.0.0.1:47500", "10.0.0.2:47500..47501");

      assertNotNull(a);
      assertEquals(a, fingerprint(47500, "10.0.0.2:47500"),
                   "nodes of one deployment may list their members differently");
      assertNotEquals(a, fingerprint(48500, "10.0.0.1:47500", "10.0.0.2:47500..47501"),
                      "another discovery base port is another deployment");
      assertNull(MinorityIslandDetector.getDeploymentFingerprint(null, null));
   }

   /**
    * The multicast finder extends the static finder; its group and port must still count.
    */
   @Test
   void deploymentFingerprintOfMulticastDependsOnGroupAndPort() {
      String a = multicastFingerprint(47500, "228.1.2.3", 47400);

      assertNotNull(a);
      assertEquals(a, multicastFingerprint(47500, "228.1.2.3", 47400));
      assertNotEquals(a, multicastFingerprint(47500, "228.1.2.4", 47400),
                      "another multicast group is another deployment");
      assertNotEquals(a, multicastFingerprint(47500, "228.1.2.3", 47401),
                      "another multicast port is another deployment");
      assertNotEquals(a, fingerprint(47500, "10.0.0.1:47500"),
                      "multicast and static members are different deployments");
   }

   @Test
   void azureAccountNameComesFromTheConnectionString() {
      assertEquals("acct1", MinorityIslandDetector.getAzureAccountName(
         "DefaultEndpointsProtocol=https;AccountName=acct1;AccountKey=secret;" +
            "EndpointSuffix=core.windows.net"));
      assertNull(MinorityIslandDetector.getAzureAccountName("UseDevelopmentStorage=true"));
      assertNull(MinorityIslandDetector.getAzureAccountName(null));
   }

   /**
    * Bug #85232: single-node mode turns the thin client connector off. The detector then has
    * nothing to probe: a round neither throws nor reports an island, and it opens no connection.
    */
   @Test
   void checkWithoutClientConnectorProbesNothing() {
      Ignite ignite = mock(Ignite.class);
      ClusterNode local = node(id(1), 100L);
      IgniteConfiguration config = new IgniteConfiguration();
      TcpDiscoverySpi spi = new TcpDiscoverySpi();
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(List.of("127.0.0.1:47500..47509"));
      spi.setIpFinder(ipFinder);
      config.setDiscoverySpi(spi);
      config.setClientConnectorConfiguration(null);
      config.setFailureDetectionTimeout(10_000L);

      org.apache.ignite.IgniteCluster igniteCluster = mock(org.apache.ignite.IgniteCluster.class);
      org.apache.ignite.cluster.ClusterGroup servers =
         mock(org.apache.ignite.cluster.ClusterGroup.class);
      when(ignite.configuration()).thenReturn(config);
      when(ignite.cluster()).thenReturn(igniteCluster);
      when(igniteCluster.forServers()).thenReturn(servers);
      when(servers.nodes()).thenReturn(List.of(local));
      when(igniteCluster.localNode()).thenReturn(local);
      when(igniteCluster.nodes()).thenReturn(List.of(local));

      MinorityIslandDetector detector = new MinorityIslandDetector(ignite, 1000L, 0L);

      try {
         assertDoesNotThrow(detector::check);
         assertDoesNotThrow(detector::check);
         assertNull(detector.getMinorityMessage());
      }
      finally {
         detector.close();
      }
   }

   private static String fingerprint(int port, String... members) {
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(List.of(members));
      TcpDiscoverySpi spi = new TcpDiscoverySpi();
      spi.setLocalPort(port);
      spi.setIpFinder(ipFinder);
      return MinorityIslandDetector.getDeploymentFingerprint(spi, null);
   }

   private static String multicastFingerprint(int port, String group, int multicastPort) {
      TcpDiscoveryMulticastIpFinder ipFinder = new TcpDiscoveryMulticastIpFinder();
      ipFinder.setMulticastGroup(group);
      ipFinder.setMulticastPort(multicastPort);
      TcpDiscoverySpi spi = new TcpDiscoverySpi();
      spi.setLocalPort(port);
      spi.setIpFinder(ipFinder);
      return MinorityIslandDetector.getDeploymentFingerprint(spi, null);
   }

   private static UUID id(int n) {
      return new UUID(0L, n);
   }

   private static ClusterNode node(UUID id, Long startTime) {
      ClusterNode node = mock(ClusterNode.class);
      when(node.id()).thenReturn(id);
      when(node.attribute("local.ip.addr")).thenReturn("10.0.0." + id.getLeastSignificantBits());
      when(node.attribute(IgniteCluster.START_TIME_ATTR)).thenReturn(startTime);
      return node;
   }
}
