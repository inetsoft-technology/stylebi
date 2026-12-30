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
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Files;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: {@code node.jks} and {@code trust.jks} are used again on the next start only if they
 * fit the configured CA. {@link ClusterTlsStoreSlowTest} has the other cases.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ClusterTlsStoreTest extends ClusterTlsStoreTestBase {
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
   void otherCertificateAuthorityReplacesTheStores() throws Exception {
      otherCa.configure(config, PASSWORD);
      assertStoresAreReplaced(otherCa, PASSWORD);
   }

   @Test
   void renewedCertificateAuthorityWithTheSameKeyReplacesTheStores() throws Exception {
      renewedCa.configure(config, PASSWORD);
      assertStoresAreReplaced(renewedCa, PASSWORD);
   }

   /**
    * An administrator may have added a CA, e.g. the next one.
    */
   @Test
   void trustStoreWithAFurtherCertificateAuthorityIsKept() throws Exception {
      addTrusted(otherCa);

      try(ClusterTlsLog log = new ClusterTlsLog()) {
         IgniteCluster.getStartupConfig(tempDir);
         List<String> messages = log.messages(Level.INFO);
         assertEquals(1, messages.size(), messages.toString());
         assertTrue(messages.get(0).contains("CN=Other CA"), messages.get(0));
         assertFalse(messages.get(0).contains("CN=Test CA"), messages.get(0));
      }

      assertArrayEquals(oldNodeStore, Files.readAllBytes(nodeStore));
      assertArrayEquals(oldTrustStore, Files.readAllBytes(trustStore));
   }

   @Test
   void changeToTheFurtherCertificateAuthorityKeepsTheTrustStore() throws Exception {
      addTrusted(otherCa);
      otherCa.configure(config, PASSWORD);

      try(ClusterTlsLog log = new ClusterTlsLog()) {
         IgniteCluster.getStartupConfig(tempDir);
         List<String> messages = log.messages(Level.INFO);
         assertEquals(2, messages.size(), messages.toString());
         assertTrue(messages.get(0).contains("is not signed by the configured CA"),
                    messages.get(0));
         assertTrue(messages.get(1).contains("CN=Test CA"), messages.get(1));
      }

      assertArrayEquals(oldTrustStore, Files.readAllBytes(trustStore));
      getNodeCertificate(PASSWORD).verify(otherCa.getKeyPair().getPublic());
   }

   @Test
   void truncatedStoresAreReplaced() throws Exception {
      assertDamagedStoresAreReplaced("truncated");
   }

   @Test
   void trustStoreWithoutTheConfiguredCertificateAuthorityIsReplaced() throws Exception {
      addTrusted(otherCa);
      sameNameCa.configure(config, PASSWORD);
      assertStoresAreReplaced(sameNameCa, PASSWORD);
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
}
