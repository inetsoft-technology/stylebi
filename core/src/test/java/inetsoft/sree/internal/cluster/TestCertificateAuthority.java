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
package inetsoft.sree.internal.cluster;

import inetsoft.util.config.ClusterConfig;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jcajce.provider.BouncyCastleFipsProvider;
import org.bouncycastle.openssl.PKCS8Generator;
import org.bouncycastle.openssl.jcajce.*;
import org.bouncycastle.operator.OutputEncryptor;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * A cluster CA made for a test. The keys are generated when the test runs.
 */
public final class TestCertificateAuthority {
   private TestCertificateAuthority(String subject, KeyPair keyPair, X509Certificate certificate) {
      this.subject = subject;
      this.keyPair = keyPair;
      this.certificate = certificate;
   }

   /**
    * Creates a CA that is valid from one minute ago until tomorrow.
    */
   public static TestCertificateAuthority create() throws Exception {
      return create("O=Test,CN=Test CA", newKeyPair("RSA"), Duration.ofDays(1));
   }

   /**
    * Creates a CA with the given subject and key.
    *
    * @param validity the time from now until the certificate expires, may be negative.
    */
   public static TestCertificateAuthority create(String subject, KeyPair keyPair,
                                                 Duration validity) throws Exception
   {
      Instant notAfter = Instant.now().plus(validity);
      Instant notBefore = validity.isNegative() ?
         notAfter.minus(Duration.ofDays(1)) : Instant.now().minusSeconds(60);
      return create(subject, keyPair, notBefore, notAfter);
   }

   public static TestCertificateAuthority create(String subject, KeyPair keyPair,
                                                 Instant notBefore, Instant notAfter)
      throws Exception
   {
      return new TestCertificateAuthority(
         subject, keyPair, sign(subject, keyPair.getPrivate(), subject, keyPair.getPublic(),
                                notBefore, notAfter, true));
   }

   /**
    * Creates a CA whose certificate is not marked as one.
    *
    * @param extension {@code true} for a certificate that says CA:FALSE, {@code false} for one
    *                  without basic constraints.
    */
   public static TestCertificateAuthority createUnmarked(boolean extension) throws Exception {
      String subject = "O=Test,CN=Test CA";
      KeyPair keyPair = newKeyPair("RSA");
      return new TestCertificateAuthority(
         subject, keyPair, sign(subject, keyPair.getPrivate(), subject, keyPair.getPublic(),
                                Instant.now().minusSeconds(60), Instant.now().plusSeconds(86_400),
                                extension ? false : null));
   }

   public static KeyPair newKeyPair(String algorithm) throws Exception {
      installProvider();
      // the provider of the JDK is several times faster than BCFIPS
      KeyPairGenerator generator = KeyPairGenerator.getInstance(
         algorithm, "EC".equals(algorithm) ? "SunEC" : "SunRsaSign");
      generator.initialize("EC".equals(algorithm) ? 256 : 2048);
      return generator.generateKeyPair();
   }

   public static void installProvider() {
      if(Security.getProvider("BCFIPS") == null) {
         Security.addProvider(new BouncyCastleFipsProvider());
      }
   }

   /**
    * Signs a certificate with any key, e.g. one that is not allowed to.
    */
   public static X509Certificate sign(String issuer, PrivateKey issuerKey, String subject,
                                      PublicKey publicKey, Instant notBefore, Instant notAfter)
      throws Exception
   {
      return sign(issuer, issuerKey, subject, publicKey, notBefore, notAfter, null);
   }

   private static X509Certificate sign(String issuer, PrivateKey issuerKey, String subject,
                                       PublicKey publicKey, Instant notBefore, Instant notAfter,
                                       Boolean ca) throws Exception
   {
      installProvider();
      String algorithm = "RSA".equals(issuerKey.getAlgorithm()) ?
         "SHA256WithRSA" : "SHA256WithECDSA";
      JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
         new X500Name(issuer), new BigInteger(100, new SecureRandom()).add(BigInteger.ONE),
         Date.from(notBefore), Date.from(notAfter), new X500Name(subject), publicKey);

      if(ca != null) {
         builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
      }

      return new JcaX509CertificateConverter()
         .setProvider("BCFIPS")
         .getCertificate(builder.build(
            new JcaContentSignerBuilder(algorithm).setProvider("BCFIPS").build(issuerKey)));
   }

   /**
    * Issues a runner credential directly, without the code under test.
    *
    * @param validity the time from now until the certificate expires, may be negative.
    */
   public RunnerCredential issue(String cn, Duration validity) throws Exception {
      KeyPair pair = newKeyPair("RSA");
      Instant notAfter = Instant.now().plus(validity);
      X509Certificate issued = sign(
         subject, keyPair.getPrivate(), "O=Test,CN=" + cn, pair.getPublic(),
         notAfter.minus(Duration.ofDays(1)), notAfter);
      return new RunnerCredential(pair.getPrivate(), issued, certificate);
   }

   /**
    * Sets the certificate, the encrypted key and the password of this CA on a configuration.
    */
   public void configure(ClusterConfig config, String password) throws Exception {
      config.setCaCertificate(getCertificatePem());
      config.setCaKey(getEncryptedKeyPem(password));
      config.setCaKeyPassword(password);
   }

   public KeyPair getKeyPair() {
      return keyPair;
   }

   public X509Certificate getCertificate() {
      return certificate;
   }

   public String getCertificatePem() throws IOException {
      return toPem(certificate);
   }

   public String getEncryptedKeyPem(String password) throws Exception {
      OutputEncryptor encryptor =
         new JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC)
            .setProvider("BCFIPS")
            .setPassword(password.toCharArray())
            .build();
      return toPem(new JcaPKCS8Generator(keyPair.getPrivate(), encryptor));
   }

   public String getPlainKeyPem() throws Exception {
      return toPem(new JcaPKCS8Generator(keyPair.getPrivate(), null));
   }

   private static String toPem(Object object) throws IOException {
      StringWriter buffer = new StringWriter();

      try(JcaPEMWriter writer = new JcaPEMWriter(buffer)) {
         writer.writeObject(object);
      }

      return buffer.toString();
   }

   private final String subject;
   private final KeyPair keyPair;
   private final X509Certificate certificate;
}
