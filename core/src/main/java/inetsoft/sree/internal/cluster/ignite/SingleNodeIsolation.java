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

import inetsoft.util.config.ClusterConfig;
import org.apache.ignite.cluster.ClusterNode;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.plugin.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Keeps a {@code cluster.singleNode} install private to its host (Bug #85232, building on
 * Bug #84539).
 * <p>
 * In single-node mode every listener of the Ignite node (discovery, communication) and the
 * cluster file transfer are bound to the loopback address, and the thin-client and binary REST
 * connectors are switched off (see {@link IgniteCluster#getDefaultConfig}), so nothing outside
 * the host can reach them. The discovery port range is still shared by every install on the host,
 * so a node must also prove that it belongs to this install. The proof is an HMAC, keyed by a
 * random secret stored in the install home ({@link #SECRET_FILE}), over the canonical home path.
 * The server, its scheduler JVM and the storage initializer read the same home and so present
 * the same proof. The coordinator refuses every joining node, server or client, that does not
 * carry an equal proof. A node that nevertheless finds a member without the proof after it
 * started (the coordinator predates this check) detects it and stops itself; that cannot undo
 * what the topology already exchanged.
 * <p>
 * Limits: the proof is a static credential that every member can read from the node attributes,
 * so it separates installs and hosts, it does not protect against a member. Only the Ignite
 * node and the file transfer are covered, not other listeners of the JVM such as the scheduler
 * RMI endpoint. On Windows the secret file only gets an owner-only ACL on a best-effort basis,
 * otherwise it has the access of the home directory. The file is part of the home, so a backup
 * or an image that copies the home copies the secret as well.
 */
final class SingleNodeIsolation {
   private SingleNodeIsolation() {
   }

   /**
    * Publishes the install proof on a node and registers the join validator. Does nothing unless
    * {@code singleNode} is set, or for a node that already carries the attribute.
    *
    * @throws IllegalStateException if the secret of the install cannot be read or created.
    */
   static void apply(IgniteConfiguration config, boolean singleNode, String home) {
      if(!singleNode) {
         return;
      }

      if(home == null) {
         throw new IllegalStateException(
            REFUSAL_MARKER + " cluster.singleNode is on, but the install home is not " +
            "available, so the single-node credential cannot be loaded.");
      }

      Map<String, Object> attributes = config.getUserAttributes() == null ?
         new HashMap<>() : new HashMap<>(config.getUserAttributes());

      if(attributes.containsKey(PROOF_ATTR)) {
         return;
      }

      String proof = proof(home);
      attributes.put(PROOF_ATTR, proof);
      config.setUserAttributes(attributes);

      PluginProvider[] existing = config.getPluginProviders();
      List<PluginProvider> providers = new ArrayList<>();

      if(existing != null) {
         providers.addAll(Arrays.asList(existing));
      }

      providers.add(new Provider(proof, home));
      config.setPluginProviders(providers.toArray(new PluginProvider[0]));
   }

   /**
    * Refuses the settings that cannot be combined with single-node mode because they involve a
    * node that is not on this host: client mode, a cloud runner, Kubernetes or custom discovery,
    * and a member that is not a loopback address.
    *
    * @param cloud true if the server runs in cloud mode (a cloud runner is configured).
    *
    * @throws IllegalStateException if the combination is not supported.
    */
   static void validateConfig(ClusterConfig cluster, boolean cloud) {
      if(cluster.isClientMode()) {
         throw unsupported("cluster.clientMode is on");
      }

      if(cloud) {
         throw unsupported("a cloud runner is configured (the runner joins from another host)");
      }

      if(IgniteCluster.isK8sDiscovery(cluster)) {
         throw unsupported("Kubernetes discovery (cluster.k8s) is configured");
      }

      if(cluster.getIpFinder() != null) {
         throw unsupported("cluster.ipFinder is configured");
      }

      if(cluster.getTcpMembers() != null) {
         for(String member : cluster.getTcpMembers()) {
            if(!isLoopbackMember(member)) {
               throw unsupported("cluster.tcpMembers contains '" + member +
                                 "', which is not a loopback address");
            }
         }
      }
   }

   private static IllegalStateException unsupported(String reason) {
      return new IllegalStateException(
         REFUSAL_MARKER + " cluster.singleNode is on, but " + reason + ". Single-node mode only " +
         "listens on the loopback address of this host and cannot be combined with a node on " +
         "another host. Set cluster.singleNode to false to run a cluster.");
   }

   /**
    * Determines if a {@code tcpMembers} entry ({@code host}, {@code host:port},
    * {@code host:port..port}, {@code [ipv6]:port}) is a loopback address. A name that does not
    * resolve is not.
    */
   static boolean isLoopbackMember(String member) {
      if(member == null) {
         return false;
      }

      String host = member.trim();

      if(host.startsWith("[") && host.indexOf(']') > 0) {
         host = host.substring(1, host.indexOf(']'));
      }
      else if(host.indexOf(':') > 0 && host.indexOf(':') == host.lastIndexOf(':')) {
         host = host.substring(0, host.indexOf(':'));
      }

      try {
         return InetAddress.getByName(host).isLoopbackAddress();
      }
      catch(Exception e) {
         return false;
      }
   }

   /**
    * The proof of the install in {@code home}: lowercase hex of
    * {@code HMAC-SHA256(secret, "inetsoft.singlenode.v1\n" + canonical home path)}. The secret
    * file is created if the home has none yet.
    *
    * @throws IllegalStateException if the secret file cannot be read or created.
    */
   static String proof(String home) {
      String secret = loadSecret(Paths.get(home));
      String path;

      try {
         path = new File(home).getCanonicalPath();
      }
      catch(Exception e) {
         path = new File(home).getAbsolutePath();
      }

      LOG.info("The single-node credential of the install at {} is loaded", path);

      try {
         Mac mac = Mac.getInstance("HmacSHA256");
         mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
         return HexFormat.of().formatHex(
            mac.doFinal(("inetsoft.singlenode.v1\n" + path).getBytes(StandardCharsets.UTF_8)));
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }

   /**
    * Reads the secret of the install, creating the file when the home has none. The value is
    * written to a temporary file first and linked into place, so a reader never sees a partial
    * file and two JVMs starting together (server and scheduler) end up with the same value.
    */
   static String loadSecret(Path home) {
      Path target = home.resolve(SECRET_FILE);

      try {
         if(!Files.exists(target)) {
            create(home, target);
         }

         return read(target);
      }
      catch(IOException e) {
         throw new IllegalStateException(
            REFUSAL_MARKER + " cluster.singleNode is on, but the single-node credential file " +
            target + " cannot be read or created: " + e.getMessage(), e);
      }
   }

   private static void create(Path home, Path target) throws IOException {
      Files.createDirectories(home);
      byte[] bytes = new byte[32];
      new SecureRandom().nextBytes(bytes);
      byte[] content = (HexFormat.of().formatHex(bytes) + "\n").getBytes(StandardCharsets.UTF_8);
      Path temp = home.resolve(SECRET_FILE + "." + UUID.randomUUID() + ".tmp");

      try {
         createRestricted(temp);

         try(FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
            channel.write(ByteBuffer.wrap(content));
            channel.force(true);
         }

         try {
            Files.createLink(target, temp);
         }
         catch(IOException | UnsupportedOperationException e) {
            // no hard links on this file system; a move without REPLACE_EXISTING still never
            // overwrites a file that another JVM created in the meantime
            Files.move(temp, target);
         }
      }
      catch(IOException e) {
         // another JVM may have won the race, only a file that is still missing is an error
         if(!Files.exists(target)) {
            throw e;
         }
      }
      finally {
         Files.deleteIfExists(temp);
      }
   }

   /**
    * Creates an empty file that only its owner can read: through the POSIX permissions where
    * there are any, otherwise through an owner-only ACL (best effort, logged when it fails).
    */
   private static void createRestricted(Path file) throws IOException {
      if(FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
         Files.createFile(file, PosixFilePermissions.asFileAttribute(
            PosixFilePermissions.fromString("rw-------")));
         return;
      }

      Files.createFile(file);

      try {
         AclFileAttributeView view =
            Files.getFileAttributeView(file, AclFileAttributeView.class);

         if(view == null) {
            throw new UnsupportedOperationException("no ACL view");
         }

         view.setAcl(List.of(AclEntry.newBuilder()
            .setType(AclEntryType.ALLOW)
            .setPrincipal(view.getOwner())
            .setPermissions(EnumSet.allOf(AclEntryPermission.class))
            .build()));
      }
      catch(Exception e) {
         LOG.warn("Could not restrict the single-node credential file to its owner, it has " +
                  "the access of the install home directory: {}", e.toString());
      }
   }

   private static String read(Path file) throws IOException {
      String secret = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();

      if(!SECRET_PATTERN.matcher(secret).matches()) {
         throw new IOException("the content is not a 64 character hex value, remove the file " +
                               "to have a new one created");
      }

      try {
         Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);

         if(permissions.stream().anyMatch(p -> p.name().startsWith("GROUP") ||
                                               p.name().startsWith("OTHERS")))
         {
            LOG.warn("The single-node credential file {} is accessible to other users, " +
                     "restricting it to its owner", file);
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
         }
      }
      catch(UnsupportedOperationException e) {
         // not a POSIX file system
      }
      catch(IOException e) {
         LOG.warn("Could not restrict the single-node credential file {} to its owner: {}",
                  file, e.toString());
      }

      return secret;
   }

   /**
    * Determines if {@code node} carries the install proof {@code proof}.
    */
   static boolean hasProof(ClusterNode node, String proof) {
      Object other = node == null ? null : node.attribute(PROOF_ATTR);

      return other instanceof String && proof != null &&
         MessageDigest.isEqual(((String) other).getBytes(StandardCharsets.UTF_8),
                               proof.getBytes(StandardCharsets.UTF_8));
   }

   /**
    * Finds a member, server or client, that does not carry the install proof.
    *
    * @return the first such member, or null if all of them carry it.
    */
   static ClusterNode findMemberWithoutProof(Collection<ClusterNode> members, String proof) {
      for(ClusterNode member : members) {
         if(!hasProof(member, proof)) {
            return member;
         }
      }

      return null;
   }

   /**
    * The message for a refused node. It names neither the install nor any credential.
    */
   static String refusalMessage() {
      return REFUSAL_MARKER + " cluster.singleNode is on, and a node without the single-node " +
         "credential of this install was refused (or this node found a member without it). A " +
         "node has to run with the same sree.home as the install it joins. To run a second " +
         "install on this host, or an install on several hosts, set cluster.singleNode to " +
         "false and configure a cluster (cluster.portNumber and cluster.tcpMembers).";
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

   static final String PROOF_ATTR = "inetsoft.cluster.singlenode.proof";
   static final String SECRET_FILE = "singlenode-install.secret";
   static final String REFUSAL_MARKER = "[StyleBI cluster isolation]";
   private static final Pattern SECRET_PATTERN = Pattern.compile("[0-9a-f]{64}");
   private static final Logger LOG = LoggerFactory.getLogger(SingleNodeIsolation.class);

   /**
    * Join validator, run by Ignite on the coordinator for every joining node.
    */
   static final class Provider implements PluginProvider<PluginConfiguration> {
      Provider(String proof, String home) {
         this.proof = proof;
         this.home = home;
      }

      @Override
      public String name() {
         return "inetsoft-singlenode-isolation";
      }

      @Override
      public String version() {
         return "2.0";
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
         if(!hasProof(node, proof)) {
            LOG.warn("Refused node {} {} from joining the cluster of the install at {}: " +
                     "cluster.singleNode is on and the node does not carry this install's " +
                     "credential.", node.id(), node.addresses(), home);
            throw new PluginValidationException(
               "Node without the install credential refused: " + node.id(), refusalMessage(),
               node.id());
         }
      }

      private final String proof;
      private final String home;
   }
}
