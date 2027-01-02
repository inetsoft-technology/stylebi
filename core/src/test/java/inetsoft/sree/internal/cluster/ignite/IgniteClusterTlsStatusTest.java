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

import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import inetsoft.test.*;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: the TLS status comes from the configuration that the node really runs with, not
 * from the current value of {@code cluster.tlsDisabled}. Each test starts a real node.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class IgniteClusterTlsStatusTest {
   @TempDir
   Path tempDir;

   @BeforeEach
   void useClusterConfig() throws Exception {
      originalConfig = InetsoftConfig.getInstance().getCluster();
      clusterConfig = new ClusterConfig();
      InetsoftConfig.getInstance().setCluster(clusterConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   @AfterEach
   void restoreClusterConfig() throws Exception {
      if(cluster != null) {
         cluster.close();
      }

      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   @Test
   void nodeWithTlsIsEnabledWhateverThePropertySays() throws Exception {
      IgniteClusterTlsStartupTest.setCertificateAuthority(clusterConfig);
      start();

      assertEquals(ClusterTlsStatus.ENABLED, cluster.getTlsStatus());
      clusterConfig.setTlsDisabled(true);
      assertEquals(ClusterTlsStatus.ENABLED, cluster.getTlsStatus());
   }

   @Test
   void nodeWithoutTlsIsDisabledWhateverThePropertySays() throws Exception {
      clusterConfig.setTlsDisabled(true);
      start();

      assertEquals(ClusterTlsStatus.DISABLED, cluster.getTlsStatus());
      clusterConfig.setTlsDisabled(false);
      assertEquals(ClusterTlsStatus.DISABLED, cluster.getTlsStatus());
   }

   @Test
   void singleNodeIsNotApplicableEvenWithCertificateAuthority() throws Exception {
      IgniteClusterTlsStartupTest.setCertificateAuthority(clusterConfig);
      clusterConfig.setSingleNode(true);
      start();

      assertEquals(ClusterTlsStatus.NOT_APPLICABLE, cluster.getTlsStatus());
   }

   /**
    * Starts a node with the production configuration on free loopback ports.
    */
   private void start() throws Exception {
      int[] ports = IgniteClusterTestUtils.freePorts(2);
      IgniteConfiguration config = IgniteCluster.getStartupConfig(tempDir);
      config.setIgniteInstanceName("bug85244-status-" + UUID.randomUUID());
      config.setLocalHost("127.0.0.1");
      config.setClientConnectorConfiguration(null);

      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(List.of("127.0.0.1:" + ports[0]));
      TcpDiscoverySpi discovery = new TcpDiscoverySpi();
      discovery.setLocalAddress("127.0.0.1");
      discovery.setLocalPort(ports[0]);
      discovery.setLocalPortRange(0);
      discovery.setIpFinder(ipFinder);
      config.setDiscoverySpi(discovery);

      TcpCommunicationSpi communication = new TcpCommunicationSpi();
      communication.setLocalAddress("127.0.0.1");
      communication.setLocalPort(ports[1]);
      communication.setLocalPortRange(0);
      config.setCommunicationSpi(communication);

      cluster = IgniteClusterTestUtils.getIgniteCluster(config);
   }

   private ClusterConfig originalConfig;
   private ClusterConfig clusterConfig;
   private IgniteCluster cluster;
}
