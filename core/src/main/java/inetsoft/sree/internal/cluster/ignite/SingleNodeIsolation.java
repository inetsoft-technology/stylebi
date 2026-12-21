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

import org.apache.ignite.cluster.ClusterNode;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.plugin.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.Serializable;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * Keeps two StyleBI installs on one host from merging into one cluster through the default
 * discovery port range when {@code cluster.singleNode} is on (Bug #84539).
 * <p>
 * The singleNode discovery SPI binds Ignite's default port (47500) and scans
 * {@code tcpMembers}, so every install on the host finds every other one and nothing checks who
 * answered. Each server node therefore publishes an install id (a hash of its canonical
 * {@code sree.home}, shared by a server and its own scheduler JVM), and the coordinator refuses a
 * joining server node that is on the same host but carries a different install id. A node
 * without the attribute (older version) and a node on another host are always allowed, so a
 * rolling upgrade and a static multi-host cluster keep working.
 */
final class SingleNodeIsolation {
   private SingleNodeIsolation() {
   }

   /**
    * Publishes the install id on a server node and, when {@code singleNode} is set, registers
    * the join validator. Does nothing for a node that already carries the attribute.
    */
   static void apply(IgniteConfiguration config, boolean singleNode, String home) {
      if(config.isClientMode() || home == null) {
         return;
      }

      Map<String, Object> attributes = config.getUserAttributes() == null ?
         new HashMap<>() : new HashMap<>(config.getUserAttributes());

      if(attributes.containsKey(INSTALL_ATTR)) {
         return;
      }

      String id = installId(home);
      attributes.put(INSTALL_ATTR, id);
      config.setUserAttributes(attributes);

      if(singleNode) {
         PluginProvider[] existing = config.getPluginProviders();
         List<PluginProvider> providers = new ArrayList<>();

         if(existing != null) {
            providers.addAll(Arrays.asList(existing));
         }

         providers.add(new Provider(id, home));
         config.setPluginProviders(providers.toArray(new PluginProvider[0]));
      }
   }

   /**
    * Hash of the canonical home path. Never the path itself, so nothing about the file system
    * layout is visible to the other members.
    */
   static String installId(String home) {
      String path;

      try {
         path = new File(home).getCanonicalPath();
      }
      catch(Exception e) {
         path = new File(home).getAbsolutePath();
      }

      try {
         byte[] hash = MessageDigest.getInstance("SHA-256")
            .digest(path.getBytes(StandardCharsets.UTF_8));
         StringBuilder buf = new StringBuilder();

         for(int i = 0; i < 8; i++) {
            buf.append(String.format("%02x", hash[i]));
         }

         return buf.toString();
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }

   /**
    * Determines if {@code other} is a server node of a different install that runs on the same
    * host as {@code local}.
    *
    * @param localId the install id of the local node, or null if it has none.
    */
   static boolean isForeignInstallOnSameHost(String localId, ClusterNode local,
                                             ClusterNode other)
   {
      if(localId == null || other == null || other.isClient()) {
         return false;
      }

      Object otherId = other.attribute(INSTALL_ATTR);

      if(!(otherId instanceof String) || localId.equals(otherId)) {
         return false;
      }

      return isSameHost(local, other);
   }

   /**
    * Two nodes are on the same host when the non-loopback addresses of one are all addresses of
    * the other (a node bound to one interface and a node bound to all of them, on one host). A
    * node that only has loopback addresses can only have been reached from its own host. Sharing
    * a single address (for example a docker bridge) is not enough, because hosts have that in
    * common.
    */
   static boolean isSameHost(ClusterNode a, ClusterNode b) {
      if(a == null || b == null) {
         return false;
      }

      Set<String> addrsA = nonLoopback(a.addresses());
      Set<String> addrsB = nonLoopback(b.addresses());

      if(addrsA.isEmpty() || addrsB.isEmpty()) {
         return true;
      }

      return addrsA.containsAll(addrsB) || addrsB.containsAll(addrsA);
   }

   private static Set<String> nonLoopback(Collection<String> addresses) {
      Set<String> result = new HashSet<>();

      if(addresses != null) {
         for(String address : addresses) {
            try {
               InetAddress inet = InetAddress.getByName(address);

               if(!inet.isLoopbackAddress() && !inet.isLinkLocalAddress() &&
                  !inet.isAnyLocalAddress())
               {
                  result.add(inet.getHostAddress());
               }
            }
            catch(Exception e) {
               // not an IP literal, ignore
            }
         }
      }

      return result;
   }

   /**
    * The message for the refused install, naming the install that is already using the ports.
    */
   static String refusalMessage(String home) {
      return REFUSAL_MARKER + " Another StyleBI install on this host (home: " + home +
         ") is already using the same cluster discovery port range, and cluster.singleNode is " +
         "on for it, so this install was not allowed to join its cluster. Set a distinct " +
         "cluster.portNumber and an explicit cluster.tcpMembers for each install (or set " +
         "cluster.singleNode to false).";
   }

   /**
    * Finds the readable refusal message in the failure of a node start, or null if the failure
    * is not a refusal.
    */
   static String findRefusal(Throwable error) {
      for(Throwable t = error; t != null; t = t.getCause()) {
         String message = t.getMessage();

         if(message != null && message.contains(REFUSAL_MARKER)) {
            return message.substring(message.indexOf(REFUSAL_MARKER));
         }

         if(t.getCause() == t) {
            break;
         }
      }

      return null;
   }

   static final String INSTALL_ATTR = "inetsoft.cluster.install";
   static final String REFUSAL_MARKER = "[StyleBI cluster isolation]";
   private static final Logger LOG = LoggerFactory.getLogger(SingleNodeIsolation.class);

   /**
    * Join validator, run by Ignite on the coordinator for every joining node.
    */
   static final class Provider implements PluginProvider<PluginConfiguration> {
      Provider(String installId, String home) {
         this.installId = installId;
         this.home = home;
      }

      @Override
      public String name() {
         return "inetsoft-singlenode-isolation";
      }

      @Override
      public String version() {
         return "1.0";
      }

      @Override
      public String copyright() {
         return "InetSoft Technology";
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T extends IgnitePlugin> T plugin() {
         return (T) new IgnitePlugin() {
         };
      }

      @Override
      public void initExtensions(PluginContext ctx, ExtensionRegistry registry) {
         this.ctx = ctx;
      }

      @Override
      public <T> T createComponent(PluginContext ctx, Class<T> cls) {
         return null;
      }

      @Override
      public CachePluginProvider createCacheProvider(CachePluginContext ctx) {
         return null;
      }

      @Override
      public void start(PluginContext ctx) {
         this.ctx = ctx;
      }

      @Override
      public void stop(boolean cancel) {
      }

      @Override
      public void onIgniteStart() {
      }

      @Override
      public void onIgniteStop(boolean cancel) {
      }

      @Override
      public Serializable provideDiscoveryData(UUID nodeId) {
         return null;
      }

      @Override
      public void receiveDiscoveryData(UUID nodeId, Serializable data) {
      }

      @Override
      public void validateNewNode(ClusterNode node) throws PluginValidationException {
         ClusterNode local = null;

         try {
            local = ctx == null ? null : ctx.grid().cluster().localNode();
         }
         catch(Exception e) {
            // the local node is not available yet, nothing to compare with
         }

         if(local != null && isForeignInstallOnSameHost(installId, local, node)) {
            LOG.warn("Refused a node of another StyleBI install (id {}) on this host from " +
                     "joining the cluster of the install at {}: cluster.singleNode is on and " +
                     "both use the same discovery port range. Give each install a distinct " +
                     "cluster.portNumber and an explicit cluster.tcpMembers.",
                     node.attribute(INSTALL_ATTR), home);
            throw new PluginValidationException(
               "Node of another install refused: " + node.attribute(INSTALL_ATTR),
               refusalMessage(home), node.id());
         }
      }

      private final String installId;
      private final String home;
      private volatile PluginContext ctx;
   }
}
