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
package inetsoft.util;

import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.internal.cluster.ClusterTlsException.Reason;
import inetsoft.util.config.ClusterConfig;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PKCS8Generator;
import org.bouncycastle.openssl.jcajce.*;
import org.bouncycastle.operator.OutputEncryptor;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationContext;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85244: {@link ClusterTls} behaves the same with this helper, which a server uses by
 * default, as with the FIPS helper that the tests of the core module use.
 */
class ClusterTlsDefaultHelperTests {
   @TempDir
   Path home;

   @BeforeAll
   static void createKeys() throws Exception {
      rsa = newKeyPair("RSA", 2048);
      encryptedKey = toPem(rsa.getPrivate(), PASSWORD);
   }

   @BeforeEach
   void setUp() throws Exception {
      PasswordEncryption encryption = mock(PasswordEncryption.class);
      when(encryption.getSSLCertificateHelper())
         .thenReturn(new BouncyCastleSSLCertificateHelper());
      ApplicationContext context = mock(ApplicationContext.class);
      when(context.getBean(PasswordEncryption.class)).thenReturn(encryption);
      savedContext = ConfigurationContext.getContext().getApplicationContext();
      ConfigurationContext.getContext().setApplicationContext(context);

      config = new ClusterConfig();
      config.setCaCertificate(createCertificate("O=Test,CN=Test CA", rsa, DAY));
      config.setCaKey(encryptedKey);
      config.setCaKeyPassword(PASSWORD);
   }

   @AfterEach
   void tearDown() {
      ConfigurationContext.getContext().setApplicationContext(savedContext);
   }

   @Test
   void storesAreCreatedAndUsedAgain() throws Exception {
      assertNotNull(ClusterTls.createNodeContextFactory(config, home).create());
      byte[] node = Files.readAllBytes(home.resolve("node.jks"));
      assertNotNull(ClusterTls.createNodeContextFactory(config, home).create());
      assertArrayEquals(node, Files.readAllBytes(home.resolve("node.jks")));

      // a renewed certificate of the same CA
      config.setCaCertificate(createCertificate("O=Test,CN=Test CA", rsa, 2 * DAY));
      assertNotNull(ClusterTls.createNodeContextFactory(config, home).create());
      assertFalse(java.util.Arrays.equals(node, Files.readAllBytes(home.resolve("node.jks"))));
   }

   @Test
   void runnerCredentialIsIssued() {
      RunnerCredential credential =
         ClusterTls.issueRunnerCredential(config, "runner", Duration.ofMinutes(5));
      RunnerCredential parsed = RunnerCredential.parse(credential.toPem());
      assertDoesNotThrow(parsed::checkValidity);
      assertNotNull(parsed.sslContextFactory().create());
      String text = credential.encrypt("master".toCharArray(), "execution");
      assertEquals(credential.toPem(), RunnerCredential.decrypt(
         text, "master".toCharArray(), "execution").toPem());
   }

   @Test
   void defectsAreRefusedWithTheirOwnReason() throws Exception {
      config.setCaKeyPassword("wrong");
      assertRefused(Reason.WRONG_PASSWORD);

      config.setCaKeyPassword(PASSWORD);
      config.setCaKey(toPem(rsa.getPrivate(), null));
      assertRefused(Reason.KEY_NOT_ENCRYPTED);

      KeyPair ec = newKeyPair("EC", 256);
      config.setCaKey(toPem(ec.getPrivate(), PASSWORD));
      assertRefused(Reason.KEY_NOT_RSA);

      config.setCaKey(toPem(newKeyPair("RSA", 2048).getPrivate(), PASSWORD));
      assertRefused(Reason.KEY_MISMATCH);

      config.setCaKey(encryptedKey);
      config.setCaCertificate(createCertificate("O=Test", rsa, DAY));
      assertRefused(Reason.NO_COMMON_NAME);

      config.setCaCertificate(createCertificate("CN=Test CA", rsa, -60_000L));
      assertRefused(Reason.EXPIRED);

      config.setCaCertificate("not a certificate");
      assertRefused(Reason.INVALID_CERTIFICATE);
   }

   private void assertRefused(Reason reason) {
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> ClusterTls.createNodeContextFactory(config, home));
      assertEquals(reason, ex.getReason(), ex.getMessage());
      assertFalse(ex.getMessage().contains("FIPS"), ex.getMessage());
   }

   private static KeyPair newKeyPair(String algorithm, int size) throws Exception {
      KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
      generator.initialize(size);
      return generator.generateKeyPair();
   }

   private static String createCertificate(String subject, KeyPair pair, long validity)
      throws Exception
   {
      X500Name name = new X500Name(subject);
      Date notAfter = new Date(System.currentTimeMillis() + validity);
      X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(
         new JcaX509v3CertificateBuilder(
            name, BigInteger.ONE, new Date(notAfter.getTime() - 3 * DAY), notAfter, name,
            pair.getPublic())
            .build(new JcaContentSignerBuilder("SHA256WithRSA").build(pair.getPrivate())));
      return toPem(certificate);
   }

   private static String toPem(PrivateKey key, String password) throws Exception {
      OutputEncryptor encryptor = password == null ? null :
         new JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
            .setProvider(new BouncyCastleProvider())
            .setPassword(password.toCharArray())
            .build();
      return toPem(new JcaPKCS8Generator(key, encryptor));
   }

   private static String toPem(Object object) throws IOException {
      StringWriter buffer = new StringWriter();

      try(JcaPEMWriter writer = new JcaPEMWriter(buffer)) {
         writer.writeObject(object);
      }

      return buffer.toString();
   }

   private static final String PASSWORD = "Test-Ca-Password-85244";
   private static final long DAY = 86_400_000L;
   private static KeyPair rsa;
   private static String encryptedKey;
   private ApplicationContext savedContext;
   private ClusterConfig config;
}
