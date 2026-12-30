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

import ch.qos.logback.classic.Level;
import inetsoft.sree.internal.cluster.TestCertificateAuthority;
import inetsoft.test.*;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: {@code node.jks} and {@code trust.jks} are used again on the next start only if they
 * fit the configured CA.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ClusterTlsStoreTest {
   @TempDir
   Path tempDir;

   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      ca = TestCertificateAuthority.create();
      otherCa = TestCertificateAuthority.create(
         "O=Test,CN=Other CA", TestCertificateAuthority.newKeyPair("RSA"), Duration.ofDays(1));
      // the same name as the first one, but another key
      sameNameCa = TestCertificateAuthority.create();
      renewedCa = TestCertificateAuthority.create(
         "O=Test,CN=Test CA", ca.getKeyPair(), Duration.ofDays(2));
   }

   @BeforeEach
   void createStores() throws Exception {
      originalConfig = InetsoftConfig.getInstance().getCluster();
      config = new ClusterConfig();
      ca.configure(config, PASSWORD);
      InetsoftConfig.getInstance().setCluster(config);
      IgniteClusterTlsStartupTest.deleteKeyStores();
      Path home = Path.of(ConfigurationContext.getContext().getHome());
      nodeStore = home.resolve("node.jks");
      trustStore = home.resolve("trust.jks");
      IgniteCluster.getStartupConfig(tempDir);
      oldNodeStore = Files.readAllBytes(nodeStore);
      oldTrustStore = Files.readAllBytes(trustStore);
   }

   @AfterEach
   void restoreClusterConfig() throws Exception {
      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   @Test
   void matchingStoresAreKept() throws Exception {
      assertStoresFit(ca, PASSWORD);
      IgniteCluster.getStartupConfig(tempDir);
      assertArrayEquals(oldNodeStore, Files.readAllBytes(nodeStore));
      assertArrayEquals(oldTrustStore, Files.readAllBytes(trustStore));
   }

   @Test
   void nodeCertificateIsNotACertificateAuthority() throws Exception {
      X509Certificate certificate = getNodeCertificate(PASSWORD);
      assertEquals(-1, certificate.getBasicConstraints());
      assertTrue(certificate.getCriticalExtensionOIDs().contains("2.5.29.19"));
      assertEquals(ca.getCertificate().getNotAfter(), certificate.getNotAfter());
      assertTrue(certificate.getNotBefore().toInstant()
                    .isBefore(Instant.now().minus(Duration.ofMinutes(59))));
   }

   @Test
   void expiredNodeCertificateIsReplaced() throws Exception {
      writeNodeStore(ca, Instant.now().minusSeconds(7200), Instant.now().minusSeconds(60));
      assertStoresAreReplaced(ca, PASSWORD);
   }

   @Test
   void nodeCertificateFromTheFutureIsReplaced() throws Exception {
      writeNodeStore(ca, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
      assertStoresAreReplaced(ca, PASSWORD);
   }

   @Test
   void otherCertificateAuthorityReplacesTheStores() throws Exception {
      otherCa.configure(config, PASSWORD);
      assertStoresAreReplaced(otherCa, PASSWORD);
   }

   @Test
   void otherCertificateAuthorityOfTheSameNameReplacesTheStores() throws Exception {
      sameNameCa.configure(config, PASSWORD);
      assertStoresAreReplaced(sameNameCa, PASSWORD);
   }

   @Test
   void renewedCertificateAuthorityWithTheSameKeyReplacesTheStores() throws Exception {
      renewedCa.configure(config, PASSWORD);
      assertStoresAreReplaced(renewedCa, PASSWORD);
   }

   /**
    * A start that was cut off between the two stores leaves one of them stale.
    */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void oneStaleStoreIsReplaced(boolean staleNodeStore) throws Exception {
      sameNameCa.configure(config, PASSWORD);
      IgniteCluster.getStartupConfig(tempDir);
      Files.write(staleNodeStore ? nodeStore : trustStore,
                  staleNodeStore ? oldNodeStore : oldTrustStore);
      IgniteCluster.getStartupConfig(tempDir);
      assertStoresFit(sameNameCa, PASSWORD);
   }

   @Test
   void otherKeyPasswordReplacesTheStores() throws Exception {
      ca.configure(config, OTHER_PASSWORD);
      assertStoresAreReplaced(ca, OTHER_PASSWORD);
   }

   @ParameterizedTest
   @ValueSource(strings = { "truncated", "random", "empty", "missing", "no key" })
   void damagedStoresAreReplaced(String damage) throws Exception {
      for(Path store : new Path[] { nodeStore, trustStore }) {
         byte[] data = Files.readAllBytes(store);
         byte[] random = new byte[500];
         new Random(85244).nextBytes(random);

         switch(damage) {
         case "truncated" -> Files.write(store, Arrays.copyOf(data, data.length / 2));
         case "random" -> Files.write(store, random);
         case "empty" -> Files.write(store, new byte[0]);
         case "missing" -> Files.delete(store);
         default -> Files.write(nodeStore, oldTrustStore);
         }

         IgniteCluster.getStartupConfig(tempDir);
         assertStoresFit(ca, PASSWORD);
      }
   }

   @Test
   void reasonIsLoggedWithoutThePassword() throws Exception {
      sameNameCa.configure(config, PASSWORD);

      try(ClusterTlsLog log = new ClusterTlsLog()) {
         IgniteCluster.getStartupConfig(tempDir);
         List<String> messages = log.messages(Level.INFO);
         assertEquals(1, messages.size(), messages.toString());
         assertTrue(messages.get(0).contains("does not hold the configured CA certificate"),
                    messages.get(0));
         assertFalse(messages.get(0).contains(PASSWORD));
      }
   }

   private void assertStoresAreReplaced(TestCertificateAuthority expected, String password)
      throws Exception
   {
      IgniteCluster.getStartupConfig(tempDir);
      assertFalse(Arrays.equals(oldNodeStore, Files.readAllBytes(nodeStore)));
      assertStoresFit(expected, password);
   }

   private void assertStoresFit(TestCertificateAuthority expected, String password)
      throws Exception
   {
      KeyStore trust = load(trustStore, password);
      assertEquals(1, trust.size());
      Certificate trusted = trust.getCertificate(trust.aliases().nextElement());
      assertArrayEquals(expected.getCertificate().getEncoded(), trusted.getEncoded());

      X509Certificate certificate = getNodeCertificate(password);
      certificate.verify(expected.getKeyPair().getPublic());
      certificate.checkValidity();
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());

      try(Stream<Path> files = Files.list(nodeStore.getParent())) {
         assertEquals(List.of(), files.filter(f -> f.getFileName().toString().endsWith(".tmp"))
            .toList());
      }
   }

   private X509Certificate getNodeCertificate(String password) throws Exception {
      KeyStore store = load(nodeStore, password);
      String alias = store.aliases().nextElement();
      assertNotNull(store.getKey(alias, password.toCharArray()));
      return (X509Certificate) store.getCertificate(alias);
   }

   private static KeyStore load(Path file, String password) throws Exception {
      KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());

      try(InputStream in = Files.newInputStream(file)) {
         store.load(in, password.toCharArray());
      }

      return store;
   }

   private void writeNodeStore(TestCertificateAuthority issuer, Instant notBefore,
                               Instant notAfter) throws Exception
   {
      KeyPair pair = TestCertificateAuthority.newKeyPair("RSA");
      X509Certificate certificate = TestCertificateAuthority.sign(
         "O=Test,CN=Test CA", issuer.getKeyPair().getPrivate(), "O=Test,CN=127.0.0.1",
         pair.getPublic(), notBefore, notAfter);
      KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
      store.load(null, null);
      store.setKeyEntry("127.0.0.1", pair.getPrivate(), PASSWORD.toCharArray(),
                        new Certificate[] { certificate, issuer.getCertificate() });

      try(OutputStream out = Files.newOutputStream(nodeStore)) {
         store.store(out, PASSWORD.toCharArray());
      }

      oldNodeStore = Files.readAllBytes(nodeStore);
   }

   private static final String PASSWORD = "Test-Ca-Password-85244";
   private static final String OTHER_PASSWORD = "Other-Ca-Password-85244";
   private static TestCertificateAuthority ca;
   private static TestCertificateAuthority otherCa;
   private static TestCertificateAuthority sameNameCa;
   private static TestCertificateAuthority renewedCa;
   private ClusterConfig originalConfig;
   private ClusterConfig config;
   private Path nodeStore;
   private Path trustStore;
   private byte[] oldNodeStore;
   private byte[] oldTrustStore;
}
