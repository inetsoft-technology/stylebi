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

import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.TcpDiscoveryIpFinder;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Tag;

@Tag("core")
public class IgniteClusterTestUtils {

   public static IgniteCluster getIgniteCluster(String name, TcpDiscoveryIpFinder ipFinder,
                                                Path clusterDir)
   {
      return getIgniteCluster(name, ipFinder, clusterDir, false);
   }

   public static IgniteCluster getIgniteCluster(String name, TcpDiscoveryIpFinder ipFinder,
                                                Path clusterDir, boolean scheduler)
   {
      IgniteConfiguration config = IgniteCluster.getDefaultConfig(clusterDir);
      config.setIgniteInstanceName(name);

      if(ipFinder != null) {
         TcpDiscoverySpi discoverySpi = new TcpDiscoverySpi();
         discoverySpi.setIpFinder(ipFinder);
         config.setDiscoverySpi(discoverySpi);
      }

      if(scheduler) {
         Map<String, Object> attrs = new HashMap<>();
         attrs.put("scheduler", Boolean.TRUE);
         config.setUserAttributes(attrs);
      }

      return new IgniteCluster(config);
   }

   /**
    * Creates a cluster node from a configuration made by the caller, e.g. one that starts from
    * {@link IgniteCluster#getDefaultConfig(Path)} and pins its SPIs to loopback ports.
    */
   public static IgniteCluster getIgniteCluster(IgniteConfiguration config) {
      return new IgniteCluster(config);
   }

   /**
    * Reserves free ports that differ from each other: each socket stays open until all ports are
    * taken. Bind them before reserving the next node's, or the OS can hand one out again.
    */
   public static int[] freePorts(int count) throws IOException {
      ServerSocket[] sockets = new ServerSocket[count];
      int[] ports = new int[count];

      try {
         for(int i = 0; i < count; i++) {
            sockets[i] = new ServerSocket(0);
            ports[i] = sockets[i].getLocalPort();
         }
      }
      finally {
         for(ServerSocket socket : sockets) {
            if(socket != null) {
               socket.close();
            }
         }
      }

      return ports;
   }
}
