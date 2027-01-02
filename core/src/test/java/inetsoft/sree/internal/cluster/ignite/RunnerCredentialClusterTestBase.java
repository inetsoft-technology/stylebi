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

import inetsoft.sree.internal.cluster.*;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.apache.ignite.Ignite;
import org.apache.ignite.Ignition;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A server node with TLS on the loopback address, and a cloud runner that joins it.
 */
abstract class RunnerCredentialClusterTestBase {
   @TempDir
   Path tempDir;

   @BeforeEach
   void saveClusterConfig() {
      originalConfig = InetsoftConfig.getInstance().getCluster();
   }

   void startServer(TestCertificateAuthority authority) throws Exception {
      ca = authority;
      serverConfig = new ClusterConfig();
      ca.configure(serverConfig, "Test-Ca-Password-85244");
      InetsoftConfig.getInstance().setCluster(serverConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();

      int[] ports = IgniteClusterTestUtils.freePorts(3);
      discoveryPort = ports[0];
      IgniteConfiguration config = IgniteCluster.getStartupConfig(directory("server"));
      configure(config, "server");
      ((TcpDiscoverySpi) config.getDiscoverySpi())
         .setLocalPort(discoveryPort).setLocalPortRange(0);
      ((TcpCommunicationSpi) config.getCommunicationSpi())
         .setLocalPort(ports[1]).setLocalPortRange(0);
      config.getClientConnectorConfiguration().setHost("127.0.0.1").setPort(ports[2])
         .setPortRange(0);
      server = Ignition.start(config);
   }

   @AfterEach
   void stopServer() throws Exception {
      if(server != null) {
         server.close();
      }

      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   void assertRunnerJoins(RunnerCredential credential) throws Exception {
      ClusterConfig runner = new ClusterConfig();
      runner.setClientMode(true);
      runner.useRunnerCredential(RunnerCredential.parse(credential.toPem()));
      InetsoftConfig.getInstance().setCluster(runner);
      IgniteConfiguration config = IgniteCluster.getStartupConfig(directory("runner"));
      configure(config, "runner");

      try(Ignite client = Ignition.start(config)) {
         assertEquals(2, server.cluster().nodes().size());
         client.getOrCreateCache("test").put("key", "value");
         assertEquals("value", server.cache("test").get("key"));
      }
   }

   void configure(IgniteConfiguration config, String name) {
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(List.of("127.0.0.1:" + discoveryPort));
      TcpDiscoverySpi discovery = new TcpDiscoverySpi();
      discovery.setLocalAddress("127.0.0.1");
      discovery.setIpFinder(ipFinder);
      discovery.setJoinTimeout(30_000L);
      TcpCommunicationSpi communication = new TcpCommunicationSpi();
      communication.setLocalAddress("127.0.0.1");
      config.setIgniteInstanceName("bug85244-" + name + "-" + UUID.randomUUID());
      config.setLocalHost("127.0.0.1");
      config.setDiscoverySpi(discovery);
      config.setCommunicationSpi(communication);
   }

   Path directory(String name) throws Exception {
      return Files.createDirectories(tempDir.resolve(name));
   }

   TestCertificateAuthority ca;
   ClusterConfig originalConfig;
   ClusterConfig serverConfig;
   Ignite server;
   int discoveryPort;
}
