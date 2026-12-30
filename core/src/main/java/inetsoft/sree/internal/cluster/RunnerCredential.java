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

import org.apache.ignite.ssl.SslContextFactory;

import javax.cache.configuration.Factory;
import javax.crypto.*;
import javax.crypto.spec.*;
import javax.net.ssl.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The TLS identity of one cloud runner: its private key, the short-lived certificate that the
 * server issued for it and the certificate of the cluster CA. It never holds the CA private key.
 * <p>
 * This class only uses the JDK, because a runner needs it before it has a Spring context. The
 * private key must not be logged, and the PEM text must not be put in an environment variable, a
 * command line argument, a node attribute or the cluster map.
 */
public final class RunnerCredential {
   /**
    * The path of the PEM file in the runner container, for the platforms that can deliver a file.
    */
   public static final String FILE = "/etc/inetsoft-tls/credential.pem";

   /**
    * The name of the cloud runner argument that carries the path of the PEM file, passed to the
    * container as {@code --cluster.credential.file=<path>}.
    */
   public static final String FILE_ARG = "cluster.credential.file";

   /**
    * The environment variable that carries the encrypted credential (see {@link #encrypt}), for a
    * platform that cannot deliver a file.
    */
   public static final String ENV = "INETSOFT_CLUSTER_CREDENTIAL";

   /**
    * Creates a credential.
    *
    * @param key           the private key of the runner.
    * @param certificate   the certificate of the runner.
    * @param caCertificate the certificate of the cluster CA that signed it.
    */
   public RunnerCredential(PrivateKey key, X509Certificate certificate,
                           X509Certificate caCertificate)
   {
      this.key = Objects.requireNonNull(key, "key");
      this.certificate = Objects.requireNonNull(certificate, "certificate");
      this.caCertificate = Objects.requireNonNull(caCertificate, "caCertificate");
   }

   /**
    * Gets the PEM text of the credential: the unencrypted private key, the runner certificate and
    * the CA certificate, in this order.
    */
   public String toPem() {
      try {
         return toPem(PRIVATE_KEY, key.getEncoded()) +
            toPem(CERTIFICATE, certificate.getEncoded()) +
            toPem(CERTIFICATE, caCertificate.getEncoded());
      }
      catch(GeneralSecurityException e) {
         throw new IllegalStateException("Failed to encode the cluster credential", e);
      }
   }

   /**
    * Reads a credential from the text written by {@link #toPem()}.
    *
    * @throws IllegalArgumentException if the text is not a complete credential. The message never
    *                                  contains any of the text.
    */
   public static RunnerCredential parse(String pem) {
      byte[] keyData = null;
      List<X509Certificate> certificates = new ArrayList<>();

      try {
         CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
         Matcher matcher = PEM_BLOCK.matcher(pem);

         while(matcher.find()) {
            byte[] data = Base64.getMimeDecoder().decode(matcher.group(2));

            if(PRIVATE_KEY.equals(matcher.group(1))) {
               keyData = data;
            }
            else if(CERTIFICATE.equals(matcher.group(1))) {
               certificates.add((X509Certificate) certificateFactory.generateCertificate(
                  new ByteArrayInputStream(data)));
            }
         }

         if(keyData != null && certificates.size() == 2) {
            PublicKey publicKey = certificates.get(0).getPublicKey();
            PrivateKey privateKey = KeyFactory.getInstance(publicKey.getAlgorithm())
               .generatePrivate(new PKCS8EncodedKeySpec(keyData));
            return new RunnerCredential(privateKey, certificates.get(0), certificates.get(1));
         }
      }
      catch(GeneralSecurityException | IllegalArgumentException e) {
         // the cause is left out, a parser may quote its input
         throw new IllegalArgumentException(
            "The cluster credential is damaged (" + e.getClass().getSimpleName() + ")");
      }

      throw new IllegalArgumentException(
         "The cluster credential is incomplete: it must hold a private key, the runner " +
         "certificate and the CA certificate");
   }

   /**
    * Gets a factory of SSL contexts that identify this node with the credential and trust only
    * certificates of the cluster CA. The key is kept in memory only.
    */
   public Factory<SSLContext> sslContextFactory() {
      return this::createSslContext;
   }

   private SSLContext createSslContext() {
      try {
         char[] password = UUID.randomUUID().toString().toCharArray();
         KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
         keyStore.load(null, password);
         keyStore.setKeyEntry(
            "runner", key, password, new X509Certificate[] { certificate, caCertificate });
         KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(TLS_ALGORITHM);
         keyManagers.init(keyStore, password);

         KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
         trustStore.load(null, password);
         trustStore.setCertificateEntry("ca", caCertificate);
         TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TLS_ALGORITHM);
         trustManagers.init(trustStore);

         // "TLS" enables the same versions as "TLSv1.3" on Java 21, TLS 1.3 and 1.2. The JDK disables
         // the older ones (jdk.tls.disabledAlgorithms).
         // nosemgrep: java.lang.security.audit.weak-ssl-context.weak-ssl-context
         SSLContext context = SSLContext.getInstance("TLS");
         context.init(keyManagers.getKeyManagers(), trustManagers.getTrustManagers(), null);
         return context;
      }
      catch(GeneralSecurityException | IOException e) {
         throw new IllegalStateException("Failed to use the cluster credential for TLS", e);
      }
   }

   /**
    * Gets the time at which the runner certificate expires.
    */
   public Date getNotAfter() {
      return certificate.getNotAfter();
   }

   /**
    * Checks that the runner certificate can be used now.
    *
    * @throws IllegalStateException if it has expired or is not valid yet.
    */
   public void checkValidity() {
      Date now = new Date();

      if(now.after(certificate.getNotAfter())) {
         throw new IllegalStateException(
            "The cluster certificate of this cloud runner expired at " +
            certificate.getNotAfter().toInstant());
      }

      if(now.before(certificate.getNotBefore())) {
         throw new IllegalStateException(
            "The cluster certificate of this cloud runner is not valid before " +
            certificate.getNotBefore().toInstant() + " (it expires at " +
            certificate.getNotAfter().toInstant() + "); check the clock of this host");
      }
   }

   /**
    * Encrypts the credential for a platform that can only deliver it in an environment variable.
    *
    * @param masterPassword the master password, which the runner must have too.
    * @param executionId    the id of the task execution that the credential is for. It is
    *                       authenticated, so the text cannot be used for another execution.
    */
   public String encrypt(char[] masterPassword, String executionId) {
      return encrypt(masterPassword, executionId, ITERATIONS);
   }

   String encrypt(char[] masterPassword, String executionId, int iterations) {
      try {
         byte[] salt = new byte[SALT_LENGTH];
         new SecureRandom().nextBytes(salt);
         Cipher cipher = getCipher();
         // the cipher makes the IV, the FIPS provider does not accept one for encryption and only
         // makes one with its own random generator
         cipher.init(Cipher.ENCRYPT_MODE, deriveKey(masterPassword, salt, iterations),
                     getSecureRandom());
         cipher.updateAAD(executionId.getBytes(StandardCharsets.UTF_8));
         byte[] iv = cipher.getIV();
         byte[] data = cipher.doFinal(compress(toPem()));
         byte[] output = ByteBuffer.allocate(salt.length + 1 + iv.length + data.length)
            .put(salt).put((byte) iv.length).put(iv).put(data).array();
         return VERSION + Base64.getUrlEncoder().withoutPadding().encodeToString(output);
      }
      // the FIPS provider throws an error for what it does not allow, e.g. a short password
      catch(GeneralSecurityException | IOException | AssertionError e) {
         throw new IllegalStateException("Failed to encrypt the cluster credential", e);
      }
   }

   /**
    * Decrypts the text made by {@link #encrypt}.
    *
    * @throws IllegalStateException if it cannot be decrypted.
    */
   public static RunnerCredential decrypt(String text, char[] masterPassword, String executionId) {
      return decrypt(text, masterPassword, executionId, ITERATIONS);
   }

   static RunnerCredential decrypt(String text, char[] masterPassword, String executionId,
                                   int iterations)
   {
      if(!text.startsWith(VERSION)) {
         throw new IllegalStateException(
            "The encrypted cluster credential has an unknown format; the server and the cloud " +
            "runner image must be of the same release");
      }

      String pem;

      try {
         ByteBuffer input =
            ByteBuffer.wrap(Base64.getUrlDecoder().decode(text.substring(VERSION.length())));
         byte[] salt = new byte[SALT_LENGTH];
         input.get(salt);
         byte[] iv = new byte[input.get() & 0xff];
         input.get(iv);
         byte[] data = new byte[input.remaining()];
         input.get(data);
         Cipher cipher = getCipher();
         cipher.init(Cipher.DECRYPT_MODE, deriveKey(masterPassword, salt, iterations),
                     new GCMParameterSpec(TAG_BITS, iv));
         cipher.updateAAD(executionId.getBytes(StandardCharsets.UTF_8));
         pem = decompress(cipher.doFinal(data));
      }
      catch(GeneralSecurityException | IOException | RuntimeException | AssertionError e) {
         throw new IllegalStateException(
            "The cluster credential cannot be decrypted: INETSOFT_MASTER_PASSWORD of the cloud " +
            "runner differs from the one of the server, or the credential is damaged or belongs " +
            "to another execution", e);
      }

      return parse(pem);
   }

   /**
    * Describes the credential without the private key.
    */
   @Override
   public String toString() {
      return "RunnerCredential{subject=" + certificate.getSubjectX500Principal() +
         ", notAfter=" + certificate.getNotAfter().toInstant() + "}";
   }

   private static SecretKey deriveKey(char[] password, byte[] salt, int iterations)
      throws GeneralSecurityException
   {
      PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);

      try {
         Provider provider = Security.getProvider(FIPS_PROVIDER);
         SecretKeyFactory factory = provider == null ?
            SecretKeyFactory.getInstance(KEY_DERIVATION) :
            SecretKeyFactory.getInstance(KEY_DERIVATION, provider);
         return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
      }
      finally {
         spec.clearPassword();
      }
   }

   private static Cipher getCipher() throws GeneralSecurityException {
      Provider provider = Security.getProvider(FIPS_PROVIDER);
      return provider == null ? Cipher.getInstance(CIPHER) : Cipher.getInstance(CIPHER, provider);
   }

   private static SecureRandom getSecureRandom() throws GeneralSecurityException {
      Provider provider = Security.getProvider(FIPS_PROVIDER);
      return provider == null ?
         new SecureRandom() : SecureRandom.getInstance("DEFAULT", provider);
   }

   private static byte[] compress(String text) throws IOException {
      ByteArrayOutputStream buffer = new ByteArrayOutputStream();

      try(OutputStream out = new GZIPOutputStream(buffer)) {
         out.write(text.getBytes(StandardCharsets.US_ASCII));
      }

      return buffer.toByteArray();
   }

   private static String decompress(byte[] data) throws IOException {
      try(InputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
         return new String(in.readAllBytes(), StandardCharsets.US_ASCII);
      }
   }

   private static String toPem(String type, byte[] data) {
      return "-----BEGIN " + type + "-----\n" +
         Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(data) +
         "\n-----END " + type + "-----\n";
   }

   private final PrivateKey key;
   private final X509Certificate certificate;
   private final X509Certificate caCertificate;

   private static final String PRIVATE_KEY = "PRIVATE KEY";
   private static final String CERTIFICATE = "CERTIFICATE";
   private static final Pattern PEM_BLOCK = Pattern.compile(
      "-----BEGIN ([A-Z0-9 ]+)-----(.*?)-----END \\1-----", Pattern.DOTALL);
   // what the servers use: the system property ssl.KeyManagerFactory.algorithm, or SunX509. The
   // JDK's default for trust also refuses a CA certificate without the CA extension, so a runner
   // could not join servers that run with such a CA.
   private static final String TLS_ALGORITHM = SslContextFactory.DFLT_KEY_ALGORITHM;
   private static final String FIPS_PROVIDER = "BCFIPS";
   private static final String KEY_DERIVATION = "PBKDF2WithHmacSHA256";
   private static final String CIPHER = "AES/GCM/NoPadding";
   private static final String VERSION = "v1.";
   private static final int ITERATIONS = 600_000;
   private static final int SALT_LENGTH = 16;
   private static final int KEY_BITS = 256;
   private static final int TAG_BITS = 128;
}
