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
import inetsoft.util.Tool;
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
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #85232 (and #84539): real singleNode nodes. A node is admitted only with the proof of the
 * install (server, scheduler and client of one install join; another install, and a node without
 * the proof, are refused with a readable message); a node that finds a member without the proof
 * stops; and the node listens on the loopback address only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
@Tag("cluster")
class IgniteClusterSingleNodeIsolationTest {
   @TempDir
   Path clusterDir;

   @TempDir
   Path homes;

   private final List<IgniteCluster> nodes = new ArrayList<>();
   private final List<Ignite> rawNodes = new ArrayList<>();
   private boolean singleNode;
   private String[] tcpMembers;

   @BeforeEach
   void enableSingleNode() {
      singleNode = InetsoftConfig.getInstance().getCluster().isSingleNode();
      tcpMembers = InetsoftConfig.getInstance().getCluster().getTcpMembers();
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

      for(Ignite raw : rawNodes) {
         try {
            raw.close();
         }
         catch(Exception ignore) {
            // already stopped
         }
      }

      InetsoftConfig.getInstance().getCluster().setSingleNode(singleNode);
      InetsoftConfig.getInstance().getCluster().setTcpMembers(tcpMembers);
   }

   @Test
   void defaultConfigIsBoundToLoopbackWithoutConnectors() {
      IgniteConfiguration config = IgniteCluster.getDefaultConfig(clusterDir.resolve("cfg"));
      TcpDiscoverySpi discovery = (TcpDiscoverySpi) config.getDiscoverySpi();
      TcpCommunicationSpi communication = (TcpCommunicationSpi) config.getCommunicationSpi();
      assertEquals("127.0.0.1", config.getLocalHost());
      assertEquals("127.0.0.1", discovery.getLocalAddress());
      assertEquals("127.0.0.1", communication.getLocalAddress());
      Collection<InetSocketAddress> members =
         ((TcpDiscoveryVmIpFinder) discovery.getIpFinder()).getRegisteredAddresses();
      assertEquals(10, members.size());

      for(InetSocketAddress member : members) {
         assertTrue(member.getAddress().isLoopbackAddress(), member.toString());
         assertTrue(member.getPort() >= 47500 && member.getPort() <= 47509, member.toString());
      }

      assertNull(config.getClientConnectorConfiguration());
      assertNull(config.getConnectorConfiguration());
      assertNull(config.getAddressResolver());
      assertNull(discovery.getAddressResolver());
      assertNull(communication.getAddressResolver());
   }

   @Test
   void remoteMemberIsRefusedAtStartup() {
      InetsoftConfig.getInstance().getCluster().setTcpMembers(new String[] { "10.1.2.3:47500" });
      IllegalStateException e = assertThrows(
         IllegalStateException.class,
         () -> IgniteCluster.getDefaultConfig(clusterDir.resolve("cfg")));
      assertTrue(e.getMessage().contains("10.1.2.3"), e.getMessage());
   }

   @Test
   void differentInstallsOnTheSameHostDoNotMerge() throws Exception {
      int base = freePortRun(6);
      IgniteCluster first = start("a", base, home("a"));
      assertEquals(1, servers(first));

      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> start("b", base, home("b")));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.REFUSAL_MARKER), e.getMessage());
      assertTrue(e.getMessage().contains("cluster.singleNode"), e.getMessage());
      assertEquals(1, servers(first), "the foreign install must not join");
   }

   @Test
   void serverAndSchedulerOfOneInstallJoin() throws Exception {
      int base = freePortRun(6);
      Path home = home("a");
      IgniteCluster first = start("a", base, home);
      IgniteCluster second = start("b", base, home);
      await().atMost(Duration.ofSeconds(60)).until(
         () -> servers(first) == 2 && servers(second) == 2);
   }

   @Test
   void clientWithTheProofJoinsAndClientOfAnotherInstallIsRefused() throws Exception {
      int base = freePortRun(6);
      Path home = home("a");
      IgniteCluster first = start("a", base, home);
      IgniteCluster client = startClient("c", base, home);
      await().atMost(Duration.ofSeconds(60)).until(
         () -> first.getIgniteInstance().cluster().forClients().nodes().size() == 1);
      assertNotNull(client);

      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> startClient("d", base, home("b")));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.REFUSAL_MARKER), e.getMessage());
      assertEquals(1, first.getIgniteInstance().cluster().forClients().nodes().size());
   }

   @Test
   void nodeWithoutTheProofIsRefusedAndNothingLeaksIntoTheMessage() throws Exception {
      int base = freePortRun(6);
      IgniteCluster first = start("a", base, home("a"));
      String proof = (String) first.getIgniteInstance().cluster().localNode()
         .attribute(SingleNodeIsolation.PROOF_ATTR);
      assertNotNull(proof);

      // a bare node of an older version or another product: no attribute at all
      Exception e = assertThrows(Exception.class, () -> rawNode("raw-client", base, true));
      assertNotNull(SingleNodeIsolation.findRefusal(e), String.valueOf(e));
      assertFalse(SingleNodeIsolation.findRefusal(e).contains(proof));
      assertFalse(String.valueOf(e.getMessage()).contains(proof));
      assertEquals(1, servers(first));
      assertEquals(0, first.getIgniteInstance().cluster().forClients().nodes().size());
   }

   @Test
   void joiningNodeStopsWhenACoordinatorWithoutTheCheckAdmittedAMemberWithoutTheProof()
      throws Exception
   {
      int base = freePortRun(6);
      // a coordinator without the validator, as an older version is
      Ignite raw = rawNode("raw-server", base, false);
      assertEquals(1, raw.cluster().forServers().nodes().size());

      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> start("a", base, home("a")));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.REFUSAL_MARKER), e.getMessage());
      await().atMost(Duration.ofSeconds(60)).until(
         () -> raw.cluster().forServers().nodes().size() == 1);
   }

   @Test
   void nodeListensOnLoopbackOnly() throws Exception {
      int base = freePortRun(6);
      IgniteCluster node = start("a", base, home("a"));

      for(String address : node.getIgniteInstance().cluster().localNode().addresses()) {
         assertTrue(InetAddress.getByName(address).isLoopbackAddress(), address);
      }

      String lan = Tool.getIP();
      assumeTrue(!InetAddress.getByName(lan).isLoopbackAddress(), "no non-loopback address");

      try(Socket socket = new Socket()) {
         assertThrows(IOException.class,
                      () -> socket.connect(new InetSocketAddress(lan, base), 2000),
                      "discovery must not be reachable on " + lan);
      }

      Optional<List<String>> listening = listeningAddresses();
      assumeTrue(listening.isPresent(), "cannot list the listening sockets on this system");
      assertFalse(listening.get().isEmpty(), "the node must listen somewhere");

      for(String address : listening.get()) {
         assertTrue(InetAddress.getByName(address).isLoopbackAddress(),
                    "listening on a non-loopback address: " + listening.get());
      }
   }

   private Path home(String name) throws IOException {
      return java.nio.file.Files.createDirectories(homes.resolve(name));
   }

   private IgniteCluster start(String name, int base, Path home) throws Exception {
      IgniteConfiguration config = config(name, base);
      // the installs differ by their home, as in production
      SingleNodeIsolation.apply(config, true, home.toString());
      IgniteCluster node = new IgniteCluster(config);
      nodes.add(node);
      return node;
   }

   private IgniteCluster startClient(String name, int base, Path home) throws Exception {
      IgniteConfiguration config = config(name, base);
      config.setClientMode(true);
      SingleNodeIsolation.apply(config, true, home.toString());
      IgniteCluster node = new IgniteCluster(config);
      nodes.add(node);
      return node;
   }

   /**
    * The production single-node configuration, moved to a free port range so that it does not
    * collide with an install running on this machine.
    */
   private IgniteConfiguration config(String name, int base) throws IOException {
      IgniteConfiguration config = IgniteCluster.getDefaultConfig(clusterDir.resolve(name));
      config.setIgniteInstanceName("bug85232-" + name + "-" + UUID.randomUUID());
      config.setConsistentId(name);
      TcpDiscoverySpi disco = (TcpDiscoverySpi) config.getDiscoverySpi();
      disco.setLocalPort(base);
      disco.setLocalPortRange(5);
      ((TcpDiscoveryVmIpFinder) disco.getIpFinder()).setAddresses(addresses(base));
      TcpCommunicationSpi comm = (TcpCommunicationSpi) config.getCommunicationSpi();
      comm.setLocalPort(freePort());
      comm.setLocalPortRange(0);
      return config;
   }

   /**
    * A bare Ignite node with no isolation plugin and no proof attribute.
    */
   private Ignite rawNode(String name, int base, boolean client) throws Exception {
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(addresses(base));
      TcpDiscoverySpi disco = new TcpDiscoverySpi();
      disco.setLocalAddress("127.0.0.1");
      disco.setLocalPort(base);
      disco.setLocalPortRange(5);
      disco.setIpFinder(ipFinder);
      TcpCommunicationSpi comm = new TcpCommunicationSpi();
      comm.setLocalAddress("127.0.0.1");
      comm.setLocalPort(freePort());
      comm.setLocalPortRange(0);
      IgniteConfiguration config = new IgniteConfiguration();
      // what the nodes of a cluster must agree on, so that only the isolation check can refuse
      config.setPeerClassLoadingEnabled(true);
      IgniteUtils.configBinaryTypes(config);
      config.setIgniteInstanceName("bug85232-" + name + "-" + UUID.randomUUID());
      config.setWorkDirectory(clusterDir.resolve(name).toString());
      config.setLocalHost("127.0.0.1");
      config.setClientMode(client);
      config.setDiscoverySpi(disco);
      config.setCommunicationSpi(comm);
      Ignite ignite = Ignition.start(config);
      rawNodes.add(ignite);
      return ignite;
   }

   private static List<String> addresses(int base) {
      List<String> addresses = new ArrayList<>();

      for(int i = 0; i < 5; i++) {
         addresses.add("127.0.0.1:" + (base + i));
      }

      return addresses;
   }

   private static int servers(IgniteCluster node) {
      try {
         return node.getIgniteInstance().cluster().forServers().nodes().size();
      }
      catch(Exception e) {
         return -1;
      }
   }

   /**
    * The local addresses of the sockets this JVM listens on, or empty if the system gives no way
    * to list them.
    */
   private static Optional<List<String>> listeningAddresses() {
      long pid = ProcessHandle.current().pid();
      boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
      List<String> result = new ArrayList<>();

      try {
         Process process = new ProcessBuilder(windows ?
            new String[] { "netstat", "-ano", "-p", "TCP" } :
            new String[] { "ss", "-ltnpH" }).redirectErrorStream(true).start();

         try(BufferedReader reader = new BufferedReader(
            new InputStreamReader(process.getInputStream())))
         {
            String line;

            while((line = reader.readLine()) != null) {
               String[] cols = line.trim().split("\\s+");
               String local;

               if(windows) {
                  if(cols.length < 5 || !"LISTENING".equals(cols[3]) ||
                     !String.valueOf(pid).equals(cols[4]))
                  {
                     continue;
                  }

                  local = cols[1];
               }
               else {
                  if(cols.length < 4 || !line.contains("pid=" + pid + ",")) {
                     continue;
                  }

                  local = cols[3];
               }

               String host = local.substring(0, local.lastIndexOf(':'));
               result.add(host.startsWith("[") ? host.substring(1, host.length() - 1) : host);
            }
         }

         if(!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            return Optional.empty();
         }

         return process.exitValue() == 0 ? Optional.of(result) : Optional.empty();
      }
      catch(Exception e) {
         return Optional.empty();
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
