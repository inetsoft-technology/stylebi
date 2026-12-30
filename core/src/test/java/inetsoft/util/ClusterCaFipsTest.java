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

import inetsoft.test.*;
import org.bouncycastle.crypto.CryptoServicesRegistrar;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Loads a CA that {@code create-cluster-ca.sh} of the docker module creates with the FIPS certificate
 * helper, in approved-only mode. {@code CreateClusterCaScriptTest} of the inetsoft-ssl-helpers module
 * tests the script itself and the default helper.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ClusterCaFipsTest {
   @TempDir
   Path tempDir;

   @Test
   void fipsHelperCreatesNodeCertificate() throws Exception {
      String bash = findBash();
      Assumptions.assumeTrue(bash != null, "bash is not installed");
      Path ca = tempDir.resolve("ca");
      createCa(bash, ca);
      // installs the BCFIPS provider the way the server does
      new FipsPasswordEncryption();

      // An earlier test may have loaded the provider without approved-only mode. The mode of a
      // thread can be turned on, but not off again, so this uses its own thread.
      ExecutorService executor = Executors.newSingleThreadExecutor();

      try {
         executor.submit(() -> {
            if(!CryptoServicesRegistrar.isInApprovedOnlyMode()) {
               CryptoServicesRegistrar.setApprovedOnlyMode(true);
            }

            assertTrue(CryptoServicesRegistrar.isInApprovedOnlyMode());
            assertShortSaltRejected();
            assertUsable(ca);
            return null;
         }).get(1, TimeUnit.MINUTES);
      }
      finally {
         executor.shutdownNow();
      }
   }

   private void assertUsable(Path ca) throws Exception {
      FipsSSLCertificateHelper helper = new FipsSSLCertificateHelper();
      char[] password = Files.readString(ca.resolve("cluster-ca.password")).toCharArray();
      X509Certificate issuer =
         helper.loadCertificateFile(ca.resolve("cluster-ca.crt").toString());
      PrivateKey issuerKey =
         helper.loadPrivateKeyFile(ca.resolve("cluster-ca.key").toString(), password);
      String subject = helper.getChildDN(issuer, "127.0.0.1");
      SSLCertificateHelper.CertificateAndKey node =
         helper.generateCertificate(issuer, issuerKey, subject, password);

      node.certificate().verify(issuer.getPublicKey(), "BCFIPS");
      Path keyStore = tempDir.resolve("node.jks");
      Path trustStore = tempDir.resolve("trust.jks");
      helper.saveKeyStore(
         keyStore.toString(), node.certificate(), node.privateKey(), issuer, password);
      helper.saveKeyStore(trustStore.toString(), issuer, password);
      assertTrue(Files.size(keyStore) > 0);
      assertTrue(Files.size(trustStore) > 0);
   }

   /**
    * Proves that the approved-only checks are active: this is what makes a key of openssl 3.0 fail.
    */
   private void assertShortSaltRejected() throws Exception {
      SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WITHHMACSHA256", "BCFIPS");
      PBEKeySpec spec =
         new PBEKeySpec("0123456789abcdef".toCharArray(), new byte[8], 100_000, 256);
      Throwable error = assertThrows(Throwable.class, () -> factory.generateSecret(spec));
      assertTrue(String.valueOf(error.getMessage()).contains("salt"), error.toString());
   }

   private void createCa(String bash, Path dir) throws Exception {
      Path output = tempDir.resolve("output.txt");
      ProcessBuilder builder = new ProcessBuilder(bash, findScript().toString(), dir.toString())
         .redirectErrorStream(true)
         .redirectOutput(output.toFile());
      builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
      Process process = builder.start();

      try {
         assertTrue(process.waitFor(2, TimeUnit.MINUTES), "The script did not end");
      }
      finally {
         process.destroyForcibly();
      }

      assertEquals(0, process.exitValue(), Files.readString(output));
   }

   private static Path findScript() {
      for(Path dir = Paths.get("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
         Path file = dir.resolve("docker/src/main/docker/files/bin/create-cluster-ca.sh");

         if(Files.exists(file)) {
            return file;
         }
      }

      return fail("create-cluster-ca.sh was not found");
   }

   /**
    * Finds bash. On Windows this is the one of Git: the bash.exe of the system directory starts WSL.
    */
   private static String findBash() {
      boolean windows = File.separatorChar == '\\';

      for(String entry : System.getenv("PATH").split(File.pathSeparator)) {
         File file = new File(entry, windows ? "git.exe" : "bash");

         if(!file.isFile()) {
            continue;
         }

         if(!windows) {
            return file.getPath();
         }

         // git.exe is in cmd, bin or mingw64\bin
         for(File dir = file.getParentFile(); dir != null; dir = dir.getParentFile()) {
            File gitBash = new File(dir, "bin\\bash.exe");

            if(gitBash.isFile()) {
               return gitBash.getPath();
            }
         }
      }

      return null;
   }
}
