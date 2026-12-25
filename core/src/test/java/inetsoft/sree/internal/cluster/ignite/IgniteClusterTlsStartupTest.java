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
import inetsoft.util.ConfigurationContext;
import inetsoft.util.LocalPasswordEncryptionFactory;
import inetsoft.util.PasswordEncryption;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import inetsoft.util.config.SecretsConfig;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jcajce.provider.BouncyCastleFipsProvider;
import org.bouncycastle.openssl.PKCS8Generator;
import org.bouncycastle.openssl.jcajce.*;
import org.bouncycastle.operator.OutputEncryptor;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: a production node must not start without TLS when TLS is required, also when the CA
 * settings are present but cannot be used.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IgniteClusterTlsStartupTest {
   /**
    * Core only has the FIPS certificate helper, the other one is in inetsoft-ssl-helpers.
    */
   @Configuration
   static class FipsEncryption {
      @Bean
      @Primary
      PasswordEncryption fipsPasswordEncryption() {
         SecretsConfig secrets = new SecretsConfig();
         secrets.setFipsComplianceMode(true);
         return new LocalPasswordEncryptionFactory().createPasswordEncryption(secrets);
      }
   }

   @TempDir
   Path tempDir;

   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      if(Security.getProvider("BCFIPS") == null) {
         Security.addProvider(new BouncyCastleFipsProvider());
      }

      KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", "BCFIPS");
      generator.initialize(2048);
      KeyPair pair = generator.generateKeyPair();
      X500Name name = new X500Name("O=Test,CN=Test CA");
      long now = System.currentTimeMillis();
      X509Certificate certificate = new JcaX509CertificateConverter()
         .setProvider("BCFIPS")
         .getCertificate(new JcaX509v3CertificateBuilder(
            name, BigInteger.ONE, new Date(now - 60_000L), new Date(now + 86_400_000L), name,
            pair.getPublic())
            .build(new JcaContentSignerBuilder("SHA256WithRSA")
                      .setProvider("BCFIPS")
                      .build(pair.getPrivate())));
      OutputEncryptor encryptor =
         new JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
            .setProvider("BCFIPS")
            .setPassword(PASSWORD.toCharArray())
            .build();

      caCertificate = toPem(certificate);
      caKey = toPem(new JcaPKCS8Generator(pair.getPrivate(), encryptor));
   }

   @BeforeEach
   void useClusterConfig() throws IOException {
      originalConfig = InetsoftConfig.getInstance().getCluster();
      clusterConfig = new ClusterConfig();
      clusterConfig.setCaCertificate(caCertificate);
      clusterConfig.setCaKey(caKey);
      clusterConfig.setCaKeyPassword(PASSWORD);
      InetsoftConfig.getInstance().setCluster(clusterConfig);
      deleteKeyStores();
   }

   @AfterEach
   void restoreClusterConfig() throws IOException {
      InetsoftConfig.getInstance().setCluster(originalConfig);
      deleteKeyStores();
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void usableCertificateAuthorityEnablesTls(boolean clientMode) {
      clusterConfig.setClientMode(clientMode);
      IgniteConfiguration config = IgniteCluster.getStartupConfig(tempDir);
      assertNotNull(config.getSslContextFactory());
      // the node and trust stores must be readable, not just present
      assertNotNull(config.getSslContextFactory().create());
   }

   @Test
   void wrongKeyPasswordFailsStartup() {
      clusterConfig.setCaKeyPassword(WRONG_PASSWORD);
      assertStartupRefused();
   }

   @Test
   void malformedCertificateFailsStartup() {
      clusterConfig.setCaCertificate("not a certificate");
      assertStartupRefused();
   }

   @Test
   void unreadableKeyFileFailsStartup() {
      clusterConfig.setCaKey(null);
      clusterConfig.setCaKeyFile(tempDir.resolve("missing.key").toString());
      assertStartupRefused();
   }

   @Test
   void keyStoreThatCannotBeWrittenFailsStartup() throws IOException {
      Path keyStore = Path.of(ConfigurationContext.getContext().getHome()).resolve("node.jks");
      Files.createDirectory(keyStore);
      assertStartupRefused();
   }

   @Test
   void emptyKeyStoresFromAFailedSaveAreRegenerated() throws Exception {
      Path home = Path.of(ConfigurationContext.getContext().getHome());
      Files.createFile(home.resolve("node.jks"));
      Files.createFile(home.resolve("trust.jks"));
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());
   }

   @Test
   void exemptionStartsWithUnusableSettings() {
      clusterConfig.setCaKeyPassword(WRONG_PASSWORD);
      clusterConfig.setTlsDisabled(true);
      assertNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
   }

   private void assertStartupRefused() {
      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertTrue(ex.getMessage().contains("TLS could not be set up"), ex.getMessage());
   }

   private static void deleteKeyStores() throws IOException {
      Path home = Path.of(ConfigurationContext.getContext().getHome());
      Files.deleteIfExists(home.resolve("node.jks"));
      Files.deleteIfExists(home.resolve("trust.jks"));
   }

   private static String toPem(Object object) throws IOException {
      StringWriter buffer = new StringWriter();

      try(JcaPEMWriter writer = new JcaPEMWriter(buffer)) {
         writer.writeObject(object);
      }

      return buffer.toString();
   }

   private static final String PASSWORD = "Test-Ca-Password-85244";
   // the FIPS provider rejects a password shorter than 14 characters before it tries it
   private static final String WRONG_PASSWORD = "Wrong-Ca-Password-85244";
   private static String caCertificate;
   private static String caKey;
   private ClusterConfig originalConfig;
   private ClusterConfig clusterConfig;
}
