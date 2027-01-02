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

import inetsoft.util.config.InetsoftConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;

/**
 * Loopback binding of the scheduler RMI endpoint in single-node mode (Bug #85232).
 * <p>
 * With {@code cluster.singleNode} the trust boundary is the local host: one server plus the
 * scheduler JVM of the same install. The RMI registry and the exported scheduler object then
 * listen on {@code 127.0.0.1} only and are advertised with that address, so nothing outside the
 * host can reach them. Without the flag every method returns {@code null} or the address it was
 * given, so the default socket factories and addresses are used as before.
 */
public final class SingleNodeRmi {
   private SingleNodeRmi() {
   }

   /**
    * Determines if the scheduler RMI endpoint is bound to loopback, that is, if the install runs
    * in single-node mode.
    */
   public static boolean isEnabled() {
      try {
         return InetsoftConfig.getInstance().getCluster().isSingleNode();
      }
      catch(Exception e) {
         LOG.debug("Unable to read cluster.singleNode, using the default RMI binding", e);
         return false;
      }
   }

   /**
    * Gets the host the RMI registry is located on and the scheduler is advertised with.
    *
    * @param host the host to use when single-node mode is off.
    */
   public static String host(String host) {
      return host(isEnabled(), host);
   }

   static String host(boolean singleNode, String host) {
      return singleNode ? HOST : host;
   }

   /**
    * Gets the server socket factory for the registry and the exported scheduler object, or
    * {@code null} (the JVM default, all interfaces) when single-node mode is off.
    */
   public static RMIServerSocketFactory serverSocketFactory() {
      return serverSocketFactory(isEnabled());
   }

   static RMIServerSocketFactory serverSocketFactory(boolean singleNode) {
      return singleNode ? new LoopbackServerSocketFactory() : null;
   }

   /**
    * Gets the client socket factory of the exported objects. It is always {@code null}, the
    * default factory connects to the advertised address, which is loopback in single-node mode.
    */
   public static RMIClientSocketFactory clientSocketFactory() {
      return null;
   }

   /**
    * Server socket factory that binds the loopback address.
    */
   static final class LoopbackServerSocketFactory implements RMIServerSocketFactory {
      @Override
      public ServerSocket createServerSocket(int port) throws IOException {
         // Bound to HOST (127.0.0.1, loopback) only, so this socket's traffic never goes over a network
         return new ServerSocket(port, 50, InetAddress.getByName(HOST)); // nosemgrep: java.lang.security.audit.crypto.unencrypted-socket.unencrypted-socket
      }

      @Override
      public boolean equals(Object obj) {
         return obj instanceof LoopbackServerSocketFactory;
      }

      @Override
      public int hashCode() {
         return LoopbackServerSocketFactory.class.hashCode();
      }
   }

   public static final String HOST = "127.0.0.1";
   private static final Logger LOG = LoggerFactory.getLogger(SingleNodeRmi.class);
}
