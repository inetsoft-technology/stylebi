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
import inetsoft.sree.internal.cluster.ClusterTlsException.Reason;
import inetsoft.test.*;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.bouncycastle.asn1.ASN1Primitive;
import org.bouncycastle.asn1.pkcs.EncryptedPrivateKeyInfo;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: a CA that cannot be used is refused with its own reason, and the password of the CA
 * key can come from a file. {@link ClusterTlsSlowTest} has the other cases.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ClusterTlsTest extends ClusterTlsTestBase {
   @ParameterizedTest
   @EnumSource(Defect.class)
   void defectIsRefusedWithItsOwnReason(Defect defect) throws Exception {
      defect.apply(this);
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertEquals(defect.reason, ex.getReason(), ex.getMessage());
      assertTrue(ex.getMessage().contains(defect.text), ex.getMessage());
      assertTrue(ex.getMessage().contains("TLS could not be set up"), ex.getMessage());
      assertTrue(ex.getMessage().contains("/usr/local/inetsoft/bin/create-cluster-ca.sh"));
      assertTrue(ex.getMessage().contains("Cluster TLS"));
      assertNoSecret(ex);
   }

   @ParameterizedTest
   @EnumSource(Defect.class)
   void defectDoesNotMatterWithoutTls(Defect defect) throws Exception {
      defect.apply(this);
      config.setTlsDisabled(true);
      assertNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
   }

   @Test
   void singleNodeWithAnUnusableKeyStartsWithoutTls() throws Exception {
      Defect.DAMAGED_KEY.apply(this);
      config.setSingleNode(true);
      assertNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
   }

   @Test
   void certificateDateIsNamed() throws Exception {
      Defect.EXPIRED.apply(this);
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertTrue(ex.getMessage().contains(expiry.toString()), ex.getMessage());
   }

   @Test
   void shortPasswordInFipsModeNamesTheRequirement() throws Exception {
      config.setCaKeyPassword("short");
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertEquals(Reason.WRONG_PASSWORD, ex.getReason());
      assertTrue(ex.getMessage().contains("14 characters"), ex.getMessage());
   }

   @Test
   void settingsFromFilesAreUsed() throws Exception {
      useFiles(PASSWORD);
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());
   }

   @Test
   void explicitPasswordWinsOverTheFile() throws Exception {
      config.setCaKeyPasswordFile(tempDir.resolve("missing").toString());
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());

      useFiles(PASSWORD);
      config.setCaKeyPassword(WRONG_PASSWORD);
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertEquals(Reason.WRONG_PASSWORD, ex.getReason());
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "\n", "\r\n", "\n\n" })
   void onlyTheLineEndOfThePasswordFileIsStripped(String lineEnd) throws Exception {
      ClusterConfig fileConfig = new ClusterConfig();
      fileConfig.setCaKeyPasswordFile(write("password", " pass word \t" + lineEnd));
      assertEquals(" pass word \t", new String(ClusterTls.getCaKeyPassword(fileConfig)));
   }

   @Test
   void byteOrderMarkIsNotPartOfThePassword() throws Exception {
      ClusterConfig fileConfig = new ClusterConfig();
      fileConfig.setCaKeyPasswordFile(write("password", "\uFEFFpassword\r\n"));
      assertEquals("password", new String(ClusterTls.getCaKeyPassword(fileConfig)));
   }

   /**
    * Someone sets the key, the certificate or the password where a path belongs.
    */
   @ParameterizedTest
   @ValueSource(strings = { "caKeyFile", "caCertificateFile", "caKeyPasswordFile" })
   void contentInsteadOfAPathIsNotShown(String property) {
      switch(property) {
      case "caKeyFile" -> {
         config.setCaKeyFile(encryptedKey);
         config.setCaKey(null);
      }
      case "caCertificateFile" -> {
         config.setCaCertificateFile(config.getCaCertificate());
         config.setCaCertificate(null);
      }
      default -> {
         config.setCaKeyPasswordFile(PASSWORD + "\n");
         config.setCaKeyPassword(null);
      }
      }

      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertEquals(Reason.UNREADABLE_FILE, ex.getReason());
      assertTrue(ex.getMessage().contains(
         "cluster." + property + " (must be the path of a file"), ex.getMessage());
      assertFalse(ex.getMessage().contains("-----BEGIN"), ex.getMessage());
      assertNoSecret(ex);
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "\r\n" })
   void emptyPasswordFileIsRefused(String content) throws Exception {
      useFiles(content);
      assertPasswordFileRefused("is empty");
   }

   @Test
   void missingPasswordFileIsRefused() {
      config.setCaKeyPassword(null);
      config.setCaKeyPasswordFile(tempDir.resolve("missing.password").toString());
      assertPasswordFileRefused("does not exist");
   }

   @Test
   void directoryAsPasswordFileIsRefused() {
      config.setCaKeyPassword(null);
      config.setCaKeyPasswordFile(tempDir.toString());
      assertPasswordFileRefused("cannot be read");
   }

   @Test
   void passwordFromAFileIsNotSaved() throws Exception {
      useFiles(PASSWORD);
      IgniteCluster.getStartupConfig(tempDir);
      InetsoftConfig saved = InetsoftConfig.createDefault(tempDir);
      saved.setCluster(config);
      Path yaml = tempDir.resolve("inetsoft.yaml");
      InetsoftConfig.save(saved, yaml);
      assertNull(config.getCaKeyPassword());
      assertFalse(Files.readString(yaml).contains(PASSWORD));
      assertTrue(Files.readString(yaml).contains("caKeyPasswordFile"));
   }

   @Test
   void passwordFileCanBeSetWithASystemProperty() {
      System.setProperty("inetsoftConfig.cluster.caKeyPasswordFile", "/run/secrets/ca");

      try {
         InetsoftConfig loaded = new InetsoftConfig();
         loaded.setCluster(new ClusterConfig());
         new inetsoft.util.config.PropertyProcessor().applyProperties(loaded);
         assertEquals("/run/secrets/ca", loaded.getCluster().getCaKeyPasswordFile());
      }
      finally {
         System.clearProperty("inetsoftConfig.cluster.caKeyPasswordFile");
      }
   }

   /**
    * The format that create-cluster-ca.sh writes: PKCS#8 with PBES2, PBKDF2 with HMAC-SHA-256, a
    * salt of 16 bytes and AES-256-CBC.
    */
   @Test
   void keyInTheFormatOfTheScriptIsLoaded() throws Exception {
      byte[] salt = new byte[16];
      new SecureRandom().nextBytes(salt);
      String algorithm = "PBEWithHmacSHA256AndAES_256";
      SecretKey key = SecretKeyFactory.getInstance(algorithm)
         .generateSecret(new PBEKeySpec(PASSWORD.toCharArray()));
      Cipher cipher = Cipher.getInstance(algorithm);
      cipher.init(Cipher.ENCRYPT_MODE, key, new PBEParameterSpec(salt, 100_000));
      byte[] data = cipher.doFinal(ca.getKeyPair().getPrivate().getEncoded());
      byte[] encoded = new EncryptedPrivateKeyInfo(
         new AlgorithmIdentifier(
            PKCSObjectIdentifiers.id_PBES2,
            ASN1Primitive.fromByteArray(cipher.getParameters().getEncoded())),
         data).getEncoded();
      config.setCaKey(
         "-----BEGIN ENCRYPTED PRIVATE KEY-----\n" +
         Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(encoded) +
         "\n-----END ENCRYPTED PRIVATE KEY-----\n");
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());
   }

   @Test
   void textAroundThePemBlocksIsIgnored() throws Exception {
      config.setCaKey("Bag Attributes\n    friendlyName: ca\n" + encryptedKey);
      config.setCaCertificate("subject=CN = Test CA\n" + ca.getCertificatePem());
      assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
   }

   @Test
   void certificateThatIsNotMarkedAsCaStartsWithOneWarning() throws Exception {
      TestCertificateAuthority unmarked = TestCertificateAuthority.createUnmarked(false);
      useCertificateAuthority(unmarked);

      try(ClusterTlsLog log = new ClusterTlsLog()) {
         assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());
         assertEquals(1, log.warnings().size(), log.warnings().toString());
         assertTrue(log.warnings().get(0).contains("CN=Test CA"), log.warnings().get(0));
         assertTrue(log.warnings().get(0).contains("CA:TRUE"), log.warnings().get(0));

         // only a start warns, not each task
         ClusterTls.issueRunnerCredential(config, "runner", Duration.ofMinutes(1));
         assertEquals(1, log.warnings().size(), log.warnings().toString());
      }
   }

   @Test
   void certificateThatIsMarkedAsCaStartsWithoutWarning() {
      try(ClusterTlsLog log = new ClusterTlsLog()) {
         assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
         assertEquals(List.of(), log.warnings());
      }
   }

   @Test
   void runnerCredentialIsIssuedForTheTask() throws Exception {
      Instant before = Instant.now().minusSeconds(1);
      RunnerCredential credential = ClusterTls.issueRunnerCredential(
         config, "cloud-runner-1", Duration.ofMinutes(30));
      Instant after = Instant.now();
      RunnerCredential parsed = RunnerCredential.parse(credential.toPem());
      java.security.cert.X509Certificate certificate = getCertificate(parsed);

      Instant end = parsed.getNotAfter().toInstant();
      assertFalse(end.isBefore(before.plus(Duration.ofMinutes(90))), end.toString());
      assertFalse(end.isAfter(after.plus(Duration.ofMinutes(90))), end.toString());
      assertFalse(certificate.getNotBefore().toInstant()
                     .isAfter(after.minus(Duration.ofMinutes(60))));
      assertTrue(certificate.getSubjectX500Principal().getName().contains("CN=cloud-runner-1"));
      certificate.verify(ca.getCertificate().getPublicKey());
      assertDoesNotThrow(parsed::checkValidity);
      // the holder must not be able to issue certificates
      assertEquals(-1, certificate.getBasicConstraints());
      assertTrue(certificate.getCriticalExtensionOIDs().contains("2.5.29.19"));

      RunnerCredential other = ClusterTls.issueRunnerCredential(
         config, "cloud-runner-2", Duration.ofMinutes(30));
      assertNotEquals(certificate.getSerialNumber(), getCertificate(other).getSerialNumber());
      assertNotEquals(certificate.getPublicKey(), getCertificate(other).getPublicKey());
   }

   @ParameterizedTest
   @ValueSource(longs = { 86_400_000L, Long.MAX_VALUE })
   void runnerCredentialNeverOutlivesTheCertificateAuthority(long timeout) {
      ClusterTlsLog log = new ClusterTlsLog();

      try(log) {
         RunnerCredential credential = ClusterTls.issueRunnerCredential(
            config, "cloud-runner-1", Duration.ofMillis(timeout));
         assertEquals(ca.getCertificate().getNotAfter(), credential.getNotAfter());
         assertEquals(1, log.warnings().size());
         assertTrue(log.warnings().get(0).contains(
            ca.getCertificate().getNotAfter().toInstant().toString()), log.warnings().get(0));
      }
   }

   @Test
   void runnerCredentialNeedsAUsableCertificateAuthority() throws Exception {
      Defect.EXPIRED.apply(this);
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class,
         () -> ClusterTls.issueRunnerCredential(config, "runner", Duration.ofMinutes(1)));
      assertEquals(Reason.EXPIRED, ex.getReason());

      assertThrows(IllegalStateException.class, () -> ClusterTls.issueRunnerCredential(
         new ClusterConfig(), "runner", Duration.ofMinutes(1)));
   }

   private static java.security.cert.X509Certificate getCertificate(RunnerCredential credential)
      throws Exception
   {
      String pem = credential.toPem();
      return (java.security.cert.X509Certificate) java.security.cert.CertificateFactory
         .getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(
            pem.substring(pem.indexOf("-----BEGIN CERTIFICATE-----"))
               .getBytes(StandardCharsets.US_ASCII)));
   }

   private void useFiles(String password) throws Exception {
      config.setCaCertificate(null);
      config.setCaCertificateFile(write("ca.crt", ca.getCertificatePem()));
      config.setCaKey(null);
      config.setCaKeyFile(write("ca.key", encryptedKey));
      config.setCaKeyPassword(null);
      config.setCaKeyPasswordFile(write("ca.password", password));
   }

   private void assertPasswordFileRefused(String problem) {
      ClusterTlsException ex = assertThrows(
         ClusterTlsException.class, () -> IgniteCluster.getStartupConfig(tempDir));
      assertEquals(Reason.UNREADABLE_FILE, ex.getReason());
      assertTrue(ex.getMessage().contains(
         "cluster.caKeyPasswordFile " + config.getCaKeyPasswordFile() + " " + problem),
         ex.getMessage());
   }
}
