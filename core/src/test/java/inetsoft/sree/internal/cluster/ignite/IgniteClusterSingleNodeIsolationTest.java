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

import inetsoft.test.*;
import inetsoft.util.config.InetsoftConfig;
import org.apache.ignite.configuration.ClientConnectorConfiguration;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84539: two real singleNode nodes share one discovery port range. Different installs must
 * not merge (the second one refuses to start with a readable message); a server and scheduler of
 * one install must still join.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
@Tag("cluster")
class IgniteClusterSingleNodeIsolationTest {
   @TempDir
   Path clusterDir;

   private final List<IgniteCluster> nodes = new ArrayList<>();
   private boolean singleNode;

   @BeforeEach
   void enableSingleNode() {
      singleNode = InetsoftConfig.getInstance().getCluster().isSingleNode();
      InetsoftConfig.getInstance().getCluster().setSingleNode(true);
   }

   @AfterEach
   void cleanup() {
      for(int i = nodes.size() - 1; i >= 0; i--) {
         try {
            nodes.get(i).close();
         }
         catch(Exception ignore) {
            // already stopped
         }
      }

      InetsoftConfig.getInstance().getCluster().setSingleNode(singleNode);
   }

   @Test
   void differentInstallsOnTheSameHostDoNotMerge() throws Exception {
      int base = freePortRun(6);
      IgniteCluster first = start("a", base, "/test/install/a");
      assertEquals(1, servers(first));

      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> start("b", base, "/test/install/b"));
      assertTrue(e.getMessage().contains("cluster.portNumber"), e.getMessage());
      assertTrue(e.getMessage().contains("/test/install/a"), e.getMessage());
      assertEquals(1, servers(first), "the foreign install must not join");
   }

   @Test
   void serverAndSchedulerOfOneInstallJoin() throws Exception {
      int base = freePortRun(6);
      IgniteCluster first = start("a", base, "/test/install/a");
      IgniteCluster second = start("b", base, "/test/install/a");
      await().atMost(Duration.ofSeconds(60)).until(
         () -> servers(first) == 2 && servers(second) == 2);
   }

   private IgniteCluster start(String name, int base, String home) throws Exception {
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      List<String> addresses = new ArrayList<>();

      for(int i = 0; i < 5; i++) {
         addresses.add("127.0.0.1:" + (base + i));
      }

      ipFinder.setAddresses(addresses);
      TcpDiscoverySpi disco = new TcpDiscoverySpi();
      disco.setLocalAddress("127.0.0.1");
      disco.setLocalPort(base);
      disco.setLocalPortRange(5);
      disco.setIpFinder(ipFinder);
      TcpCommunicationSpi comm = new TcpCommunicationSpi();
      comm.setLocalAddress("127.0.0.1");
      comm.setLocalPort(freePort());
      comm.setLocalPortRange(0);
      ClientConnectorConfiguration connector = new ClientConnectorConfiguration();
      connector.setHost("127.0.0.1");
      connector.setPort(freePort());
      connector.setPortRange(0);

      IgniteConfiguration config = IgniteCluster.getDefaultConfig(clusterDir.resolve(name));
      config.setIgniteInstanceName("bug84539-" + name + "-" + UUID.randomUUID());
      config.setLocalHost("127.0.0.1");
      config.setConsistentId(name);
      config.setDiscoverySpi(disco);
      config.setCommunicationSpi(comm);
      config.setClientConnectorConfiguration(connector);
      // the installs differ by their home, as in production
      SingleNodeIsolation.apply(config, true, home);

      IgniteCluster node = new IgniteCluster(config);
      nodes.add(node);
      return node;
   }

   private static int servers(IgniteCluster node) {
      try {
         return node.getIgniteInstance().cluster().forServers().nodes().size();
      }
      catch(Exception e) {
         return -1;
      }
   }

   private static int freePort() throws IOException {
      try(ServerSocket socket = new ServerSocket(0)) {
         return socket.getLocalPort();
      }
   }

   private static int freePortRun(int count) throws IOException {
      Random random = new Random();

      for(int attempt = 0; attempt < 50; attempt++) {
         int base = 20000 + random.nextInt(12000);
         boolean free = true;

         for(int i = 0; i < count && free; i++) {
            try(ServerSocket ignored = new ServerSocket(base + i, 50,
                                                        InetAddress.getByName("127.0.0.1")))
            {
               // free
            }
            catch(IOException e) {
               free = false;
            }
         }

         if(free) {
            return base;
         }
      }

      throw new IOException("No run of " + count + " free ports");
   }
}
