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

import inetsoft.sree.internal.cluster.TestCertificateAuthority;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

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
 * The stores of a node, and the CAs that they fit or do not fit.
 */
abstract class ClusterTlsStoreTestBase {
   @TempDir
   Path tempDir;

   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      ca = TestCertificateAuthority.create();
      // the same name as the first one, but another key
      sameNameCa = TestCertificateAuthority.create();
      otherCa = TestCertificateAuthority.create(
         "O=Test,CN=Other CA", sameNameCa.getKeyPair(), Duration.ofDays(1));
      renewedCa = TestCertificateAuthority.create(
         "O=Test,CN=Test CA", ca.getKeyPair(), Duration.ofDays(2));
      createdNodeStore = null;
      createdTrustStore = null;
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

      // the first test creates the stores, the other ones start with a copy
      if(createdNodeStore == null) {
         IgniteCluster.getStartupConfig(tempDir);
         createdNodeStore = Files.readAllBytes(nodeStore);
         createdTrustStore = Files.readAllBytes(trustStore);
      }
      else {
         Files.write(nodeStore, createdNodeStore);
         Files.write(trustStore, createdTrustStore);
      }

      oldNodeStore = createdNodeStore;
      oldTrustStore = createdTrustStore;
   }

   @AfterEach
   void restoreClusterConfig() throws Exception {
      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   final void assertDamagedStoresAreReplaced(String damage) throws Exception {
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

   void assertStoresAreReplaced(TestCertificateAuthority expected, String password)
      throws Exception
   {
      IgniteCluster.getStartupConfig(tempDir);
      assertFalse(Arrays.equals(oldNodeStore, Files.readAllBytes(nodeStore)));
      assertStoresFit(expected, password);
   }

   void assertStoresFit(TestCertificateAuthority expected, String password)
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

   X509Certificate getNodeCertificate(String password) throws Exception {
      KeyStore store = load(nodeStore, password);
      String alias = store.aliases().nextElement();
      assertNotNull(store.getKey(alias, password.toCharArray()));
      return (X509Certificate) store.getCertificate(alias);
   }

   static KeyStore load(Path file, String password) throws Exception {
      KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());

      try(InputStream in = Files.newInputStream(file)) {
         store.load(in, password.toCharArray());
      }

      return store;
   }

   void addTrusted(TestCertificateAuthority authority) throws Exception {
      KeyStore store = load(trustStore, PASSWORD);
      store.setCertificateEntry("further", authority.getCertificate());
      assertEquals(2, store.size());

      try(OutputStream out = Files.newOutputStream(trustStore)) {
         store.store(out, PASSWORD.toCharArray());
      }

      oldTrustStore = Files.readAllBytes(trustStore);
   }

   void writeNodeStore(TestCertificateAuthority issuer, Instant notBefore,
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

   static final String PASSWORD = "Test-Ca-Password-85244";
   static final String OTHER_PASSWORD = "Other-Ca-Password-85244";
   static TestCertificateAuthority ca;
   static TestCertificateAuthority otherCa;
   static TestCertificateAuthority sameNameCa;
   static TestCertificateAuthority renewedCa;
   static byte[] createdNodeStore;
   static byte[] createdTrustStore;
   ClusterConfig originalConfig;
   ClusterConfig config;
   Path nodeStore;
   Path trustStore;
   byte[] oldNodeStore;
   byte[] oldTrustStore;
}
