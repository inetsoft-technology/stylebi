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
import inetsoft.util.ConfigurationContext;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A usable CA in the configuration, and the ways to make it unusable.
 */
abstract class ClusterTlsTestBase {
   @TempDir
   Path tempDir;

   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      ca = TestCertificateAuthority.create();
      encryptedKey = ca.getEncryptedKeyPem(PASSWORD);
   }

   @BeforeEach
   void useClusterConfig() throws Exception {
      originalConfig = InetsoftConfig.getInstance().getCluster();
      config = new ClusterConfig();
      config.setCaCertificate(ca.getCertificatePem());
      config.setCaKey(encryptedKey);
      config.setCaKeyPassword(PASSWORD);
      InetsoftConfig.getInstance().setCluster(config);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   @AfterEach
   void restoreClusterConfig() throws Exception {
      InetsoftConfig.getInstance().setCluster(originalConfig);
      IgniteClusterTlsStartupTest.deleteKeyStores();
   }

   String write(String name, String content) throws Exception {
      return Files.writeString(tempDir.resolve(name), content).toString();
   }

   void assertNoSecret(Throwable ex) {
      StringWriter buffer = new StringWriter();
      ex.printStackTrace(new PrintWriter(buffer));
      String text = buffer.toString();
      assertFalse(text.contains(PASSWORD));
      assertFalse(text.contains(WRONG_PASSWORD));

      for(String key : new String[] { config.getCaKey(), encryptedKey }) {
         for(String line : key == null ? new String[0] : key.split("\n")) {
            assertFalse(line.length() > 40 && text.contains(line), "holds a part of the key");
         }
      }
   }

   void useCertificateAuthority(TestCertificateAuthority other) throws Exception {
      other.configure(config, PASSWORD);
   }

   enum Defect {
      WRONG_PASSWORD(Reason.WRONG_PASSWORD, "cannot be decrypted with the configured password") {
         @Override
         void apply(ClusterTlsTestBase test) {
            test.config.setCaKeyPassword(ClusterTlsTestBase.WRONG_PASSWORD);
         }
      },
      DAMAGED_KEY(Reason.WRONG_PASSWORD, "the key is damaged") {
         @Override
         void apply(ClusterTlsTestBase test) {
            String key = encryptedKey;
            int middle = key.length() / 2;
            test.config.setCaKey(key.substring(0, middle) + key.substring(middle + 40));
         }
      },
      UNENCRYPTED_KEY(Reason.KEY_NOT_ENCRYPTED, "is not encrypted") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.config.setCaKey(ca.getPlainKeyPem());
         }
      },
      UNENCRYPTED_RSA_KEY(Reason.KEY_NOT_ENCRYPTED, "is not encrypted") {
         @Override
         void apply(ClusterTlsTestBase test) {
            test.config.setCaKey(
               "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----\n");
         }
      },
      EC_KEY(Reason.KEY_NOT_RSA, "is not an RSA key") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.useCertificateAuthority(TestCertificateAuthority.create(
               "CN=EC CA", TestCertificateAuthority.newKeyPair("EC"), Duration.ofDays(1)));
         }
      },
      NO_COMMON_NAME(Reason.NO_COMMON_NAME, "has no common name (CN)") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.useCertificateAuthority(TestCertificateAuthority.create(
               "O=Test,OU=CN", ca.getKeyPair(), Duration.ofDays(1)));
         }
      },
      EXPIRED(Reason.EXPIRED, "expired at") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            TestCertificateAuthority expired = TestCertificateAuthority.create(
               "CN=Old CA", ca.getKeyPair(), Duration.ofMinutes(-1));
            test.expiry = expired.getCertificate().getNotAfter().toInstant();
            test.useCertificateAuthority(expired);
         }
      },
      NOT_YET_VALID(Reason.NOT_YET_VALID, "is not valid before") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.useCertificateAuthority(TestCertificateAuthority.create(
               "CN=New CA", ca.getKeyPair(), Instant.now().plusSeconds(3600),
               Instant.now().plusSeconds(7200)));
         }
      },
      OTHER_KEY(Reason.KEY_MISMATCH, "does not belong to") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.config.setCaCertificate(TestCertificateAuthority.create().getCertificatePem());
         }
      },
      NO_KEY(Reason.INVALID_KEY, "is not a PEM-encoded private key") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            test.config.setCaKey(ca.getCertificatePem());
         }
      },
      NO_CERTIFICATE(Reason.INVALID_CERTIFICATE, "is not a PEM-encoded certificate") {
         @Override
         void apply(ClusterTlsTestBase test) {
            test.config.setCaCertificate("not a certificate");
         }
      },
      MISSING_KEY_FILE(Reason.UNREADABLE_FILE, "missing.key does not exist") {
         @Override
         void apply(ClusterTlsTestBase test) {
            test.config.setCaKey(null);
            test.config.setCaKeyFile(test.tempDir.resolve("missing.key").toString());
         }
      },
      STORE_NOT_WRITABLE(Reason.STORE_NOT_WRITABLE, "cannot be saved as") {
         @Override
         void apply(ClusterTlsTestBase test) throws Exception {
            Files.createDirectory(
               Path.of(ConfigurationContext.getContext().getHome()).resolve("node.jks"));
         }
      };

      Defect(Reason reason, String text) {
         this.reason = reason;
         this.text = text;
      }

      abstract void apply(ClusterTlsTestBase test) throws Exception;

      final Reason reason;
      final String text;
   }

   static final String PASSWORD = "Test-Ca-Password-85244";
   // the FIPS provider rejects a password shorter than 14 characters before it tries it
   static final String WRONG_PASSWORD = "Wrong-Ca-Password-85244";
   static TestCertificateAuthority ca;
   static String encryptedKey;
   Instant expiry;
   ClusterConfig originalConfig;
   ClusterConfig config;
}
