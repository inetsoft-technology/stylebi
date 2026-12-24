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
package inetsoft.sree.internal;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.net.*;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.RMIServerSocketFactory;
import java.util.Collections;
import java.util.Enumeration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #85232: in single-node mode the scheduler RMI registry and exported object bind loopback
 * only; otherwise the JVM defaults (all interfaces) are kept.
 */
@Tag("core")
class SingleNodeRmiTest {
   @Test
   void defaultsAreUntouchedWithoutSingleNode() {
      assertNull(SingleNodeRmi.serverSocketFactory(false));
      assertNull(SingleNodeRmi.clientSocketFactory());
      assertEquals("10.1.2.3", SingleNodeRmi.host(false, "10.1.2.3"));
   }

   @Test
   void singleNodeUsesLoopback() {
      RMIServerSocketFactory factory = SingleNodeRmi.serverSocketFactory(true);

      assertNotNull(factory);
      assertEquals("127.0.0.1", SingleNodeRmi.host(true, "10.1.2.3"));
      assertEquals(factory, SingleNodeRmi.serverSocketFactory(true),
                   "equal factories let the registry and objects share a port");
      assertEquals(factory.hashCode(), SingleNodeRmi.serverSocketFactory(true).hashCode());
   }

   @Test
   void socketIsBoundToLoopback() throws Exception {
      try(ServerSocket socket = SingleNodeRmi.serverSocketFactory(true).createServerSocket(0)) {
         assertTrue(socket.getInetAddress().isLoopbackAddress());
      }
   }

   @Test
   void registryAcceptsLoopbackOnly() throws Exception {
      InetAddress lan = findSiteLocalAddress();
      assumeTrue(lan != null, "no non-loopback address on this host");
      int port;

      try(ServerSocket probe = new ServerSocket(0)) {
         port = probe.getLocalPort();
      }

      Registry registry = LocateRegistry.createRegistry(
         port, SingleNodeRmi.clientSocketFactory(), SingleNodeRmi.serverSocketFactory(true));

      try {
         assertNotNull(LocateRegistry.getRegistry("127.0.0.1", port).list());

         try(Socket socket = new Socket()) {
            assertThrows(java.io.IOException.class,
                         () -> socket.connect(new InetSocketAddress(lan, port), 2000),
                         "the registry must not accept a connection on " + lan);
         }
      }
      finally {
         java.rmi.server.UnicastRemoteObject.unexportObject(registry, true);
      }
   }

   private static InetAddress findSiteLocalAddress() throws SocketException {
      for(NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
         if(!nic.isUp() || nic.isLoopback()) {
            continue;
         }

         Enumeration<InetAddress> addresses = nic.getInetAddresses();

         while(addresses.hasMoreElements()) {
            InetAddress address = addresses.nextElement();

            if(address instanceof Inet4Address && !address.isLoopbackAddress()) {
               return address;
            }
         }
      }

      return null;
   }
}
