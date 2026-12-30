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
import inetsoft.util.config.ClusterConfig;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.cache.configuration.Factory;
import javax.net.ssl.*;
import java.io.ByteArrayInputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
class RunnerCredentialClusterTest {
   @TempDir
   Path tempDir;

   @BeforeEach
   void saveClusterConfig() {
      originalConfig = InetsoftConfig.getInstance().getCluster();
   }

   private void startServer(TestCertificateAuthority authority) throws Exception {
      ca = authority;
      serverConfig = new ClusterConfig();
      ca.configure(serverConfig, "Test-Ca-Password-85244");
      InetsoftConfig.getInstance().setCluster(serverConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();

      int[] ports = IgniteClusterTestUtils.freePorts(3);
      discoveryPort = ports[0];
      IgniteConfiguration config = IgniteCluster.getStartupConfig(directory("server"));
      configure(config, "server");
      ((TcpDiscoverySpi) config.getDiscoverySpi())
         .setLocalPort(discoveryPort).setLocalPortRange(0);
      ((TcpCommunicationSpi) config.getCommunicationSpi())
         .setLocalPort(ports[1]).setLocalPortRange(0);
      config.getClientConnectorConfiguration().setHost("127.0.0.1").setPort(ports[2])
         .setPortRange(0);
      server = Ignition.start(config);
   }

   @AfterEach
   void stopServer() throws Exception {
      if(server != null) {
         server.close();
      }

      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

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
    * The servers accept such a CA, which clusters may already use, so a runner must join too.
    */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void runnerJoinsWithACertificateAuthorityThatIsNotMarkedAsOne(boolean extension)
      throws Exception
   {
      startServer(TestCertificateAuthority.createUnmarked(extension));
      assertEquals(-1, ca.getCertificate().getBasicConstraints());
      assertRunnerJoins(ClusterTls.issueRunnerCredential(
         serverConfig, "cloud-runner-1", Duration.ofMinutes(5)));
   }

   private void assertRunnerJoins(RunnerCredential credential) throws Exception {
      ClusterConfig runner = new ClusterConfig();
      runner.setClientMode(true);
      runner.useRunnerCredential(RunnerCredential.parse(credential.toPem()));
      InetsoftConfig.getInstance().setCluster(runner);
      IgniteConfiguration config = IgniteCluster.getStartupConfig(directory("runner"));
      configure(config, "runner");

      try(Ignite client = Ignition.start(config)) {
         assertEquals(2, server.cluster().nodes().size());
         client.getOrCreateCache("test").put("key", "value");
         assertEquals("value", server.cache("test").get("key"));
      }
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
    * Connects to the discovery port. All the callers trust the server, so only the server can end
    * the connection.
    */
   private boolean isAccepted(Factory<SSLContext> factory) throws Exception {
      try(Socket socket = factory.create().getSocketFactory()
             .createSocket("127.0.0.1", discoveryPort))
      {
         // an accepted node has to speak first, so the server stays silent
         socket.setSoTimeout(1_000);
         return socket.getInputStream().read() >= 0;
      }
      catch(SocketTimeoutException e) {
         return true;
      }
      catch(SSLException | SocketException e) {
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

   private void configure(IgniteConfiguration config, String name) {
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(List.of("127.0.0.1:" + discoveryPort));
      TcpDiscoverySpi discovery = new TcpDiscoverySpi();
      discovery.setLocalAddress("127.0.0.1");
      discovery.setIpFinder(ipFinder);
      discovery.setJoinTimeout(30_000L);
      TcpCommunicationSpi communication = new TcpCommunicationSpi();
      communication.setLocalAddress("127.0.0.1");
      config.setIgniteInstanceName("bug85244-" + name + "-" + UUID.randomUUID());
      config.setLocalHost("127.0.0.1");
      config.setDiscoverySpi(discovery);
      config.setCommunicationSpi(communication);
   }

   private Path directory(String name) throws Exception {
      return Files.createDirectories(tempDir.resolve(name));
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

   private TestCertificateAuthority ca;
   private ClusterConfig originalConfig;
   private ClusterConfig serverConfig;
   private Ignite server;
   private int discoveryPort;
}
