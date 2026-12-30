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

import inetsoft.sree.internal.cluster.*;
import inetsoft.test.*;
import org.apache.ignite.Ignite;
import org.apache.ignite.Ignition;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.cache.configuration.Factory;
import javax.net.ssl.*;
import java.io.ByteArrayInputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.security.cert.Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: a cloud runner joins a cluster that uses TLS with the certificate that a server
 * issued to it, and without the CA key. Real nodes on the loopback address.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RunnerCredentialClusterTest extends RunnerCredentialClusterTestBase {
   @Test
   void onlyARunnerWithAnIssuedCertificateJoins() throws Exception {
      startServer(TestCertificateAuthority.create());
      RunnerCredential credential = ClusterTls.issueRunnerCredential(
         serverConfig, "cloud-runner-1", Duration.ofMinutes(5));

      RunnerCredential foreign =
         TestCertificateAuthority.create().issue("cloud-runner-1", Duration.ofHours(1));
      // trusts the cluster, so that only the check of the server can refuse it
      RunnerCredential otherCa = new RunnerCredential(
         getKey(foreign), getCertificates(foreign).get(0), ca.getCertificate());
      RunnerCredential expired = ca.issue("cloud-runner-1", Duration.ofMinutes(-1));

      assertFalse(isAccepted(otherCa.sslContextFactory()), "another CA of the same name");
      assertFalse(isAccepted(expired.sslContextFactory()), "expired");
      assertFalse(isAccepted(signedBy(credential)), "signed by a runner");
      assertTrue(isAccepted(credential.sslContextFactory()), "issued by the server");
      assertPlaintextNodeIsRefused();
      assertRunnerJoins(credential);
   }

   /**
    * A TLS identity whose certificate was signed with the key of a runner.
    */
   private static Factory<SSLContext> signedBy(RunnerCredential runner) throws Exception {
      List<X509Certificate> chain = getCertificates(runner);
      KeyPair pair = TestCertificateAuthority.newKeyPair("RSA");
      X509Certificate certificate = TestCertificateAuthority.sign(
         "O=Test,CN=cloud-runner-1", getKey(runner),
         "CN=intruder", pair.getPublic(), Instant.now().minusSeconds(60),
         Instant.now().plusSeconds(600));
      // a complete chain, so that only the missing right to sign can be the reason for a refusal
      assertEquals(chain.get(0).getSubjectX500Principal(), certificate.getIssuerX500Principal());
      certificate.verify(chain.get(0).getPublicKey());
      char[] password = "Test-Store-Password".toCharArray();
      KeyStore keyStore = KeyStore.getInstance("JKS");
      keyStore.load(null, password);
      keyStore.setKeyEntry("intruder", pair.getPrivate(), password,
                           new Certificate[] { certificate, chain.get(0), chain.get(1) });
      // the trust check of the servers, so that this node accepts them and is refused by them
      KeyManagerFactory keyManagers = KeyManagerFactory.getInstance("SunX509");
      keyManagers.init(keyStore, password);
      KeyStore trustStore = KeyStore.getInstance("JKS");
      trustStore.load(null, password);
      trustStore.setCertificateEntry("ca", chain.get(1));
      TrustManagerFactory trustManagers = TrustManagerFactory.getInstance("SunX509");
      trustManagers.init(trustStore);
      SSLContext context = SSLContext.getInstance("TLS");
      context.init(keyManagers.getKeyManagers(), trustManagers.getTrustManagers(), null);
      return () -> context;
   }

   /**
    * Connects to the discovery port. All the callers trust the server, so only the server can
    * refuse the handshake. A server that does not answer in time is an error and no result.
    */
   private boolean isAccepted(Factory<SSLContext> factory) throws Exception {
      try(SSLSocket socket = (SSLSocket) factory.create().getSocketFactory()
             .createSocket("127.0.0.1", discoveryPort))
      {
         // with TLS 1.3 the handshake of the client ends before the server has checked its
         // certificate, with TLS 1.2 only after that
         socket.setEnabledProtocols(new String[] { "TLSv1.2" });
         socket.setSoTimeout(30_000);
         socket.startHandshake();
         return true;
      }
      catch(SSLException | SocketException e) {
         if(e.getCause() instanceof SocketTimeoutException) {
            throw e;
         }

         return false;
      }
   }

   private void assertPlaintextNodeIsRefused() throws Exception {
      IgniteConfiguration config = new IgniteConfiguration();
      config.setClientMode(true);
      config.setWorkDirectory(directory("refused").toString());
      config.setMetricsLogFrequency(0);
      config.setConnectorConfiguration(null);
      configure(config, "refused");

      assertThrows(Exception.class, () -> {
         try(Ignite ignored = Ignition.start(config)) {
            fail("a node without TLS joined");
         }
      });
      assertEquals(1, server.cluster().nodes().size());
   }

   private static PrivateKey getKey(RunnerCredential credential) throws Exception {
      String pem = credential.toPem();
      String key = pem.substring(pem.indexOf('\n'), pem.indexOf("-----END PRIVATE KEY"));
      return KeyFactory.getInstance("RSA").generatePrivate(
         new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(key)));
   }

   private static List<X509Certificate> getCertificates(RunnerCredential credential)
      throws Exception
   {
      String pem = credential.toPem();
      List<X509Certificate> certificates = new ArrayList<>();
      CertificateFactory.getInstance("X.509").generateCertificates(
         new ByteArrayInputStream(
            pem.substring(pem.indexOf("-----BEGIN CERTIFICATE"))
               .getBytes(StandardCharsets.US_ASCII)))
         .forEach(certificate -> certificates.add((X509Certificate) certificate));
      return certificates;
   }
}
