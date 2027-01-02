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

import inetsoft.util.*;
import inetsoft.util.config.ClusterConfig;
import org.apache.commons.lang3.StringUtils;
import org.apache.ignite.ssl.SslContextFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.cache.configuration.Factory;
import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAKey;
import java.time.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sets up the TLS identity of the cluster nodes from the CA that is configured in
 * {@link ClusterConfig}, and issues the certificates of the cloud runners. The messages of this
 * class may name files, the CA subject and dates, but never a password or any key content.
 */
public final class ClusterTls {
   /**
    * Tells how to get a usable CA. Every message that refuses the CA settings ends with it.
    */
   public static final String HELP =
      "Create a cluster CA with /usr/local/inetsoft/bin/create-cluster-ca.sh, which is in the " +
      "StyleBI images, and see \"Cluster TLS\" in advanced-configuration.md (#cluster-tls).";

   private ClusterTls() {
   }

   /**
    * Gets the names of the CA settings that a cluster with TLS needs and that are not set.
    */
   public static List<String> getMissingSettings(ClusterConfig config) {
      List<String> missing = new ArrayList<>();

      if(isEmpty(config.getCaCertificate()) && isEmpty(config.getCaCertificateFile())) {
         missing.add("cluster.caCertificate or cluster.caCertificateFile");
      }

      if(isEmpty(config.getCaKey()) && isEmpty(config.getCaKeyFile())) {
         missing.add("cluster.caKey or cluster.caKeyFile");
      }

      if(isEmpty(config.getCaKeyPassword()) && isEmpty(config.getCaKeyPasswordFile())) {
         missing.add("cluster.caKeyPassword or cluster.caKeyPasswordFile");
      }

      return missing;
   }

   /**
    * Determines if the nodes of the cluster use TLS, so that a cloud runner needs a certificate.
    */
   public static boolean isEnabled(ClusterConfig config) {
      return !config.isSingleNode() && !config.isTlsDisabled() &&
         getMissingSettings(config).isEmpty();
   }

   /**
    * Gets the password of the CA key. An explicit {@code caKeyPassword} wins over
    * {@code caKeyPasswordFile}.
    *
    * @return the password or {@code null} if neither is set.
    *
    * @throws ClusterTlsException if the password file cannot be used.
    */
   public static char[] getCaKeyPassword(ClusterConfig config) {
      if(!isEmpty(config.getCaKeyPassword())) {
         return config.getCaKeyPassword().toCharArray();
      }

      if(isEmpty(config.getCaKeyPasswordFile())) {
         return null;
      }

      // only the line end and the byte order mark, which some editors write, are not part of the
      // password. Other white space may be.
      String password = StringUtils.stripEnd(StringUtils.removeStart(
         readFile("cluster.caKeyPasswordFile", config.getCaKeyPasswordFile()), "\uFEFF"), "\r\n");

      if(password.isEmpty()) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.UNREADABLE_FILE,
            describeFile("cluster.caKeyPasswordFile", config.getCaKeyPasswordFile()) +
            " is empty");
      }

      return password.toCharArray();
   }

   /**
    * Creates the SSL context factory of a node that holds the CA key. The node certificate is kept
    * in {@code node.jks} and {@code trust.jks} in the home directory. They are used again as long
    * as they fit the configured CA, and created again if they do not. The trust store may hold
    * further CAs, which the administrator added.
    *
    * @param home the home directory.
    *
    * @return the factory or {@code null} if a CA setting is missing.
    *
    * @throws ClusterTlsException if the settings are complete but cannot be used.
    */
   public static Factory<SSLContext> createNodeContextFactory(ClusterConfig config, Path home) {
      if(!getMissingSettings(config).isEmpty()) {
         return null;
      }

      CertificateAuthority ca = loadCertificateAuthority(config);

      // the trust check of the nodes accepts it, so it must not stop a cluster that works
      if(ca.certificate().getBasicConstraints() < 0 && !config.isSingleNode()) {
         LOG.warn(
            "The cluster CA certificate \"{}\" is not marked as a CA certificate (basic " +
            "constraints CA:TRUE). The cluster accepts it, but a certificate that is marked as a " +
            "CA is recommended. {}", ca.certificate().getSubjectX500Principal().getName(), HELP);
      }

      Path keyStore = home.resolve("node.jks").toAbsolutePath();
      Path trustStore = home.resolve("trust.jks").toAbsolutePath();
      String trustProblem = getTrustStoreProblem(ca, trustStore);
      String problem = trustProblem != null ? trustProblem : getKeyStoreProblem(ca, keyStore);

      if(problem != null) {
         LOG.info("Creating a new cluster certificate for this node: {}", problem);
         // a trust store that can be used is kept, it may hold further CAs
         createStores(ca, keyStore, trustStore, trustProblem != null);
      }

      List<String> furtherAuthorities = getFurtherAuthorities(ca, trustStore);

      if(!furtherAuthorities.isEmpty()) {
         LOG.info("{} also trusts certificates of: {}",
                  trustStore, String.join("; ", furtherAuthorities));
      }

      SslContextFactory factory = new SslContextFactory();
      factory.setKeyStoreFilePath(keyStore.toString());
      factory.setKeyStorePassword(ca.password());
      factory.setTrustStoreFilePath(trustStore.toString());
      factory.setTrustStorePassword(ca.password());
      return factory;
   }

   /**
    * Issues the certificate that a cloud runner joins the cluster with.
    *
    * @param cn          the common name of the runner.
    * @param taskTimeout the longest time that the task may run. The certificate is valid for one
    *                    hour more, for the start of the container, but never longer than the CA.
    *
    * @throws ClusterTlsException if the CA settings cannot be used.
    */
   public static RunnerCredential issueRunnerCredential(ClusterConfig config, String cn,
                                                        Duration taskTimeout)
   {
      List<String> missing = getMissingSettings(config);

      if(!missing.isEmpty()) {
         throw new IllegalStateException(
            "A cloud runner certificate cannot be issued, these settings are missing: " +
            String.join(", ", missing) + ". " + HELP);
      }

      CertificateAuthority ca = loadCertificateAuthority(config);
      Instant now = Instant.now();
      Instant caEnd = ca.certificate().getNotAfter().toInstant();
      Instant notAfter;

      try {
         notAfter = now.plus(taskTimeout).plus(CLOCK_MARGIN);
      }
      catch(DateTimeException | ArithmeticException e) {
         notAfter = Instant.MAX;
      }

      if(notAfter.isAfter(caEnd)) {
         LOG.warn(
            "The cluster CA expires at {}, before the certificate of cloud runner {} would " +
            "({}). The certificate is issued until the CA expires; a task that runs longer loses " +
            "its connection. Replace the cluster CA.", caEnd, cn, notAfter);
         notAfter = caEnd;
      }

      try {
         SSLCertificateHelper.CertificateAndKey issued = ca.helper().generateCertificate(
            ca.certificate(), ca.key(), ca.helper().getChildDN(ca.certificate(), cn),
            Date.from(now.minus(CLOCK_MARGIN)), Date.from(notAfter));
         return new RunnerCredential(
            issued.privateKey(), issued.certificate(), ca.certificate());
      }
      catch(Exception | AssertionError e) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.INVALID_KEY,
            "the CA key cannot issue a certificate for a cloud runner", e);
      }
   }

   private static CertificateAuthority loadCertificateAuthority(ClusterConfig config) {
      SSLCertificateHelper helper = PasswordEncryption.newInstance().getSSLCertificateHelper();
      char[] password = getCaKeyPassword(config);
      PrivateKey key = loadKey(config, helper, password);
      X509Certificate certificate = loadCertificate(config, helper);

      if(!"RSA".equalsIgnoreCase(key.getAlgorithm())) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.KEY_NOT_RSA,
            getKeySource(config) + " is not an RSA key (it is " + key.getAlgorithm() + ")");
      }

      String subject = certificate.getSubjectX500Principal().getName();

      if(!hasCommonName(subject)) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.NO_COMMON_NAME,
            getCertificateSource(config) + " has no common name (CN) in its subject \"" +
            subject + "\"");
      }

      Date now = new Date();

      if(now.after(certificate.getNotAfter())) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.EXPIRED,
            getCertificateSource(config) + " (" + subject + ") expired at " +
            certificate.getNotAfter().toInstant());
      }

      if(now.before(certificate.getNotBefore())) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.NOT_YET_VALID,
            getCertificateSource(config) + " (" + subject + ") is not valid before " +
            certificate.getNotBefore().toInstant() + "; check the clock of this host");
      }

      if(!(key instanceof RSAKey privateKey) ||
         !(certificate.getPublicKey() instanceof RSAKey publicKey) ||
         !privateKey.getModulus().equals(publicKey.getModulus()))
      {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.KEY_MISMATCH,
            getKeySource(config) + " does not belong to " + getCertificateSource(config) +
            " (" + subject + ")");
      }

      return new CertificateAuthority(helper, certificate, key, password);
   }

   private static PrivateKey loadKey(ClusterConfig config, SSLCertificateHelper helper,
                                     char[] password)
   {
      String source = getKeySource(config);
      String text = isEmpty(config.getCaKey()) ?
         readFile("cluster.caKeyFile", config.getCaKeyFile()) : config.getCaKey();
      Matcher matcher = PRIVATE_KEY.matcher(text);

      if(!matcher.find()) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.INVALID_KEY, source + " is not a PEM-encoded private key");
      }

      String type = matcher.group(1);
      String pem = matcher.group();

      if(!"ENCRYPTED ".equals(type) && !pem.contains("Proc-Type: 4,ENCRYPTED")) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.KEY_NOT_ENCRYPTED,
            source + " is not encrypted. The CA key must be encrypted with the password");
      }

      try {
         return helper.loadPrivateKeyPEM(pem, password);
      }
      // the FIPS provider throws an error for what it does not allow, e.g. a short password
      catch(Exception | AssertionError e) {
         String detail = source + " cannot be decrypted with the configured password: the " +
            "password is wrong or the key is damaged";

         if(helper instanceof FipsSSLCertificateHelper) {
            detail += ", or its encryption is not allowed in FIPS mode (see the key format in " +
               "the documentation; the password needs at least 14 characters)";
         }

         throw new ClusterTlsException(ClusterTlsException.Reason.WRONG_PASSWORD, detail, e);
      }
   }

   private static X509Certificate loadCertificate(ClusterConfig config,
                                                  SSLCertificateHelper helper)
   {
      String text = isEmpty(config.getCaCertificate()) ?
         readFile("cluster.caCertificateFile", config.getCaCertificateFile()) :
         config.getCaCertificate();

      try {
         return helper.loadCertificatePEM(text);
      }
      catch(Exception e) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.INVALID_CERTIFICATE,
            getCertificateSource(config) + " is not a PEM-encoded certificate", e);
      }
   }

   private static String getKeySource(ClusterConfig config) {
      return isEmpty(config.getCaKey()) ?
         "the CA key in " + describeFile("cluster.caKeyFile", config.getCaKeyFile()) :
         "the CA key in cluster.caKey";
   }

   private static String getCertificateSource(ClusterConfig config) {
      return isEmpty(config.getCaCertificate()) ?
         "the CA certificate in " +
            describeFile("cluster.caCertificateFile", config.getCaCertificateFile()) :
         "the CA certificate in cluster.caCertificate";
   }

   private static String readFile(String property, String path) {
      String problem;

      try {
         return Files.readString(Paths.get(path), StandardCharsets.UTF_8);
      }
      catch(NoSuchFileException e) {
         problem = "does not exist";
      }
      catch(IOException | InvalidPathException e) {
         problem = "cannot be read (" + e.getClass().getSimpleName() + ")";
      }

      throw new ClusterTlsException(
         ClusterTlsException.Reason.UNREADABLE_FILE,
         describeFile(property, path) + " " + problem);
   }

   /**
    * Names a file setting and its path. Someone may have set the content of the file instead, and
    * that must not get into a message.
    */
   private static String describeFile(String property, String path) {
      return path.contains("-----BEGIN") || StringUtils.containsAny(path, '\r', '\n') ?
         property + " (must be the path of a file, but its value looks like the content of one)" :
         property + " " + path;
   }

   private static boolean hasCommonName(String subject) {
      try {
         return new LdapName(subject).getRdns().stream()
            .anyMatch(rdn -> rdn.toAttributes().get("CN") != null);
      }
      catch(InvalidNameException e) {
         return false;
      }
   }

   /**
    * Checks if the trust store holds the configured CA. It may hold other ones too.
    *
    * @return why the store cannot be used, or {@code null} if it can.
    */
   private static String getTrustStoreProblem(CertificateAuthority ca, Path trustStoreFile) {
      if(!Files.exists(trustStoreFile)) {
         return trustStoreFile + " does not exist";
      }

      try {
         KeyStore trustStore = loadStore(trustStoreFile, ca.password());

         for(String alias : Collections.list(trustStore.aliases())) {
            if(isSame(trustStore.getCertificate(alias), ca.certificate())) {
               return null;
            }
         }

         return trustStoreFile + " does not hold the configured CA certificate";
      }
      catch(Exception e) {
         return trustStoreFile + " cannot be read with the CA key password (" + e + ")";
      }
   }

   /**
    * Gets the subjects of the certificates in the trust store other than the configured CA.
    */
   private static List<String> getFurtherAuthorities(CertificateAuthority ca,
                                                     Path trustStoreFile)
   {
      List<String> subjects = new ArrayList<>();

      try {
         KeyStore trustStore = loadStore(trustStoreFile, ca.password());

         for(String alias : Collections.list(trustStore.aliases())) {
            if(trustStore.getCertificate(alias) instanceof X509Certificate certificate &&
               !isSame(certificate, ca.certificate()))
            {
               subjects.add(certificate.getSubjectX500Principal().getName());
            }
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to list the certificates in {}", trustStoreFile, e);
      }

      return subjects;
   }

   /**
    * Checks if the certificate of the node fits the CA. A CA that has the same name but another
    * key does not count as the same, so the signature is checked and not the issuer.
    *
    * @return why the store cannot be used, or {@code null} if it can.
    */
   private static String getKeyStoreProblem(CertificateAuthority ca, Path keyStoreFile) {
      if(!Files.exists(keyStoreFile)) {
         return keyStoreFile + " does not exist";
      }

      X509Certificate certificate = null;

      try {
         KeyStore keyStore = loadStore(keyStoreFile, ca.password());

         for(String alias : Collections.list(keyStore.aliases())) {
            if(keyStore.getKey(alias, ca.password()) != null) {
               certificate = (X509Certificate) keyStore.getCertificate(alias);
            }
         }
      }
      catch(Exception e) {
         return keyStoreFile + " cannot be read with the CA key password (" + e + ")";
      }

      if(certificate == null) {
         return keyStoreFile + " does not hold a private key";
      }

      try {
         certificate.verify(ca.certificate().getPublicKey());
      }
      catch(GeneralSecurityException e) {
         return "the certificate in " + keyStoreFile + " is not signed by the configured CA";
      }

      Date now = new Date();

      if(now.after(certificate.getNotAfter()) || now.before(certificate.getNotBefore())) {
         return "the certificate in " + keyStoreFile + " is only valid from " +
            certificate.getNotBefore().toInstant() + " to " +
            certificate.getNotAfter().toInstant();
      }

      return null;
   }

   private static KeyStore loadStore(Path file, char[] password) throws Exception {
      KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());

      try(InputStream in = Files.newInputStream(file)) {
         store.load(in, password);
      }

      return store;
   }

   private static boolean isSame(Certificate certificate1, Certificate certificate2)
      throws GeneralSecurityException
   {
      return certificate1 != null &&
         Arrays.equals(certificate1.getEncoded(), certificate2.getEncoded());
   }

   private static void createStores(CertificateAuthority ca, Path keyStore, Path trustStore,
                                    boolean replaceTrustStore)
   {
      SSLCertificateHelper helper = ca.helper();
      SSLCertificateHelper.CertificateAndKey node;

      try {
         node = helper.generateCertificate(
            ca.certificate(), ca.key(), helper.getChildDN(ca.certificate(), Tool.getIP()),
            ca.password());
      }
      catch(Exception | AssertionError e) {
         throw new ClusterTlsException(
            ClusterTlsException.Reason.INVALID_KEY,
            "the CA key cannot issue a certificate for this node", e);
      }

      try {
         replaceStore(keyStore, file -> helper.saveKeyStore(
            file, node.certificate(), node.privateKey(), ca.certificate(), ca.password()));

         if(replaceTrustStore) {
            replaceStore(trustStore, file -> helper.saveKeyStore(
               file, ca.certificate(), ca.password()));
         }
      }
      catch(Exception e) {
         // another process with the same home, e.g. the scheduler, may have just written them
         if(getTrustStoreProblem(ca, trustStore) != null ||
            getKeyStoreProblem(ca, keyStore) != null)
         {
            throw new ClusterTlsException(
               ClusterTlsException.Reason.STORE_NOT_WRITABLE,
               "the node certificate cannot be saved as " + keyStore + " and " + trustStore +
               " (" + e.getClass().getSimpleName() + "). Check that the home directory is " +
               "writable, or delete the two files", e);
         }
      }
   }

   /**
    * Replaces a store in one step: another process may read or replace it at the same time, and a
    * failed write must not leave a part of a store.
    */
   private static void replaceStore(Path file, StoreWriter writer) throws Exception {
      Path temp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");

      try {
         writer.write(temp.toString());
         Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
      }
      finally {
         Files.deleteIfExists(temp);
      }
   }

   private static boolean isEmpty(String value) {
      return value == null || value.isEmpty();
   }

   // peers whose clocks differ a little must accept a new certificate, and a container needs time
   // to start
   private static final Duration CLOCK_MARGIN = Duration.ofHours(1);
   private static final Pattern PRIVATE_KEY = Pattern.compile(
      "-----BEGIN ((?:ENCRYPTED |RSA |EC |DSA )?)PRIVATE KEY-----.*?" +
      "-----END \\1PRIVATE KEY-----", Pattern.DOTALL);
   private static final Logger LOG = LoggerFactory.getLogger(ClusterTls.class);

   private record CertificateAuthority(SSLCertificateHelper helper, X509Certificate certificate,
                                       PrivateKey key, char[] password)
   {
   }

   @FunctionalInterface
   private interface StoreWriter {
      void write(String file) throws Exception;
   }
}
