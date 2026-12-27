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

import inetsoft.util.config.*;
import org.apache.ignite.cluster.ClusterNode;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.plugin.PluginValidationException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/**
 * Bug #85232: the install secret, the proof and the one join rule of single-node mode (a node is
 * admitted only with the proof of this install), and the settings that single-node mode refuses.
 * No Spring context: nothing here reaches ConfigurationContext.
 */
@Tag("core")
class SingleNodeIsolationTest {
   private static ClusterNode node(Object proof, boolean client) {
      ClusterNode node = mock(ClusterNode.class);
      when(node.isClient()).thenReturn(client);
      when(node.addresses()).thenReturn(List.of("127.0.0.1"));
      when(node.attribute(SingleNodeIsolation.PROOF_ATTR)).thenReturn(proof);
      when(node.id()).thenReturn(UUID.randomUUID());
      return node;
   }

   private static SingleNodeIsolation.Provider provider(String proof) {
      return new SingleNodeIsolation.Provider(proof, "/opt/a");
   }

   @Test
   void sameProofIsAdmitted() {
      assertDoesNotThrow(() -> provider("p").validateNewNode(node("p", false)));
   }

   @Test
   void differentSecretIsRefused(@TempDir Path a, @TempDir Path b) {
      String proofA = SingleNodeIsolation.proof(a.toString());
      String proofB = SingleNodeIsolation.proof(b.toString());
      assertNotEquals(proofA, proofB);
      assertThrows(PluginValidationException.class,
                   () -> provider(proofA).validateNewNode(node(proofB, false)));
   }

   @Test
   void nodeWithoutProofIsRefusedWhateverItIs() {
      assertThrows(PluginValidationException.class,
                   () -> provider("p").validateNewNode(node(null, false)));
      assertThrows(PluginValidationException.class,
                   () -> provider("p").validateNewNode(node(null, true)));
      assertThrows(PluginValidationException.class,
                   () -> provider("p").validateNewNode(node(42, false)));
   }

   @Test
   void clientNeedsTheProofToo() {
      assertDoesNotThrow(() -> provider("p").validateNewNode(node("p", true)));
      assertThrows(PluginValidationException.class,
                   () -> provider("p").validateNewNode(node("q", true)));
   }

   @Test
   void refusalDoesNotRevealTheProofOrTheHome() {
      PluginValidationException e = assertThrows(
         PluginValidationException.class,
         () -> provider("secretproof").validateNewNode(node("otherproof", false)));
      String message = SingleNodeIsolation.refusalMessage();
      assertNotNull(SingleNodeIsolation.findRefusal(new RuntimeException(message)));

      for(String text : new String[] { e.getMessage(), message }) {
         assertFalse(text.contains("secretproof") || text.contains("otherproof") ||
                     text.contains("/opt/a"), text);
      }
   }

   @Test
   void membersWithoutTheProofAreFound() {
      ClusterNode good = node("p", false);
      ClusterNode client = node("p", true);
      ClusterNode bad = node(null, false);
      assertNull(SingleNodeIsolation.findMemberWithoutProof(List.of(good, client), "p"));
      assertSame(bad, SingleNodeIsolation.findMemberWithoutProof(List.of(good, bad), "p"));
      assertSame(good, SingleNodeIsolation.findMemberWithoutProof(List.of(good), "other"));
   }

   @Test
   void singleNodeOffGetsNothing(@TempDir Path home) {
      IgniteConfiguration config = new IgniteConfiguration().setClientMode(false);
      SingleNodeIsolation.apply(config, false, home.toString());
      assertNull(config.getPluginProviders());
      assertNull(config.getUserAttributes());
      assertFalse(Files.exists(home.resolve(SingleNodeIsolation.SECRET_FILE)),
                  "a cluster install must not get a secret file");
   }

   @Test
   void singleNodeOnPublishesTheProofAndTheValidatorOnce(@TempDir Path home) {
      IgniteConfiguration config = new IgniteConfiguration().setClientMode(false);
      SingleNodeIsolation.apply(config, true, home.toString());
      SingleNodeIsolation.apply(config, true, home.toString());
      assertEquals(1, config.getPluginProviders().length);
      assertEquals(SingleNodeIsolation.proof(home.toString()),
                   config.getUserAttributes().get(SingleNodeIsolation.PROOF_ATTR));
   }

   @Test
   void clientConfigGetsTheProofToo(@TempDir Path home) {
      IgniteConfiguration config = new IgniteConfiguration().setClientMode(true);
      SingleNodeIsolation.apply(config, true, home.toString());
      assertNotNull(config.getUserAttributes().get(SingleNodeIsolation.PROOF_ATTR));
      assertEquals(1, config.getPluginProviders().length);
   }

   @Test
   void missingHomeFailsReadably() {
      IllegalStateException e = assertThrows(
         IllegalStateException.class,
         () -> SingleNodeIsolation.apply(new IgniteConfiguration(), true, null));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.REFUSAL_MARKER));
   }

   @Test
   void secretFileIsCreatedOnceAndKept(@TempDir Path home) throws Exception {
      Path file = home.resolve(SingleNodeIsolation.SECRET_FILE);
      assertFalse(Files.exists(file));
      String first = SingleNodeIsolation.loadSecret(home);
      assertTrue(first.matches("[0-9a-f]{64}"), first);
      assertEquals(first, new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim());
      assertEquals(first, SingleNodeIsolation.loadSecret(home));
      assertEquals(SingleNodeIsolation.proof(home.toString()),
                   SingleNodeIsolation.proof(home.toString()));

      try(var files = Files.list(home)) {
         assertEquals(1, files.count(), "no temporary file is left behind");
      }
   }

   @Test
   void secretFileIsOwnerOnlyOnPosix(@TempDir Path home) throws Exception {
      assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
      SingleNodeIsolation.loadSecret(home);
      Set<PosixFilePermission> permissions =
         Files.getPosixFilePermissions(home.resolve(SingleNodeIsolation.SECRET_FILE));
      assertEquals(EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                   permissions);
   }

   @Test
   void concurrentCreatorsAgreeOnOneSecret(@TempDir Path home) throws Exception {
      ExecutorService pool = Executors.newFixedThreadPool(8);

      try {
         CountDownLatch start = new CountDownLatch(1);
         List<Future<String>> results = new ArrayList<>();

         for(int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
               start.await();
               return SingleNodeIsolation.loadSecret(home);
            }));
         }

         start.countDown();
         Set<String> secrets = new HashSet<>();

         for(Future<String> result : results) {
            secrets.add(result.get(30, TimeUnit.SECONDS));
         }

         assertEquals(1, secrets.size(), secrets.toString());
      }
      finally {
         pool.shutdownNow();
      }
   }

   @Test
   void malformedSecretFileFailsAndIsNotOverwritten(@TempDir Path home) throws Exception {
      Path file = home.resolve(SingleNodeIsolation.SECRET_FILE);
      Files.writeString(file, "not a secret");
      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> SingleNodeIsolation.loadSecret(home));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.SECRET_FILE), e.getMessage());
      assertEquals("not a secret", Files.readString(file));
   }

   @Test
   void unwritableHomeFailsReadably(@TempDir Path dir) throws Exception {
      // a file where the home directory should be
      Path notADirectory = Files.writeString(dir.resolve("file"), "x");
      assertThrows(IllegalStateException.class,
                   () -> SingleNodeIsolation.loadSecret(notADirectory));
   }

   @Test
   void copiedSecretAtAnotherPathGivesAnotherProof(@TempDir Path a, @TempDir Path b)
      throws Exception
   {
      SingleNodeIsolation.loadSecret(a);
      Files.copy(a.resolve(SingleNodeIsolation.SECRET_FILE),
                 b.resolve(SingleNodeIsolation.SECRET_FILE));
      assertNotEquals(SingleNodeIsolation.proof(a.toString()),
                      SingleNodeIsolation.proof(b.toString()));
   }

   @Test
   void loopbackMembers() {
      assertTrue(SingleNodeIsolation.isLoopbackMember("localhost"));
      assertTrue(SingleNodeIsolation.isLoopbackMember("localhost:47500..47509"));
      assertTrue(SingleNodeIsolation.isLoopbackMember("127.0.0.1:47500"));
      assertTrue(SingleNodeIsolation.isLoopbackMember("127.0.0.5"));
      assertTrue(SingleNodeIsolation.isLoopbackMember("[::1]:47500"));
      assertFalse(SingleNodeIsolation.isLoopbackMember("10.1.2.3:47500"));
      assertFalse(SingleNodeIsolation.isLoopbackMember("192.168.2.5"));
      assertFalse(SingleNodeIsolation.isLoopbackMember("no-such-host.invalid:47500"));
      assertFalse(SingleNodeIsolation.isLoopbackMember(null));
   }

   @Test
   void defaultAndLoopbackSettingsAreAccepted() {
      assertDoesNotThrow(() -> SingleNodeIsolation.validateConfig(new ClusterConfig(), false));
      ClusterConfig config = new ClusterConfig();
      config.setTcpMembers(new String[] { "localhost:47500..47509", "127.0.0.1:47500" });
      config.setMulticastEnabled(true);
      assertDoesNotThrow(() -> SingleNodeIsolation.validateConfig(config, false));
   }

   @Test
   void unsupportedSettingsAreRefusedReadably() {
      ClusterConfig client = new ClusterConfig();
      client.setClientMode(true);
      assertRefused(client, false, "clientMode");

      assertRefused(new ClusterConfig(), true, "cloud runner");

      ClusterConfig k8s = new ClusterConfig();
      KubernetesConfig labels = new KubernetesConfig();
      labels.setLabelName("app");
      labels.setLabelValue("bi");
      k8s.setK8s(labels);
      assertRefused(k8s, false, "Kubernetes");

      ClusterConfig finder = new ClusterConfig();
      IpFinderConfig ipFinder = new IpFinderConfig();
      ipFinder.setType("aws");
      finder.setIpFinder(ipFinder);
      assertRefused(finder, false, "ipFinder");

      ClusterConfig remote = new ClusterConfig();
      remote.setTcpMembers(new String[] { "localhost:47500", "10.1.2.3:47500" });
      assertRefused(remote, false, "10.1.2.3");
   }

   @Test
   void emptyKubernetesLabelsAreNotKubernetesDiscovery() {
      // the same predicate as the discovery uses: an empty k8s object is ignored
      ClusterConfig config = new ClusterConfig();
      config.setK8s(new KubernetesConfig());
      assertDoesNotThrow(() -> SingleNodeIsolation.validateConfig(config, false));
   }

   private static void assertRefused(ClusterConfig config, boolean cloud, String reason) {
      IllegalStateException e = assertThrows(
         IllegalStateException.class, () -> SingleNodeIsolation.validateConfig(config, cloud));
      assertTrue(e.getMessage().contains(SingleNodeIsolation.REFUSAL_MARKER), e.getMessage());
      assertTrue(e.getMessage().contains(reason), e.getMessage());
   }
}
