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

import inetsoft.sree.schedule.cloudrunner.CloudJob;
import inetsoft.sree.schedule.cloudrunner.CloudJobFactory;
import inetsoft.util.config.ClusterConfig;
import inetsoft.util.config.InetsoftConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Provider;
import java.security.Security;
import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: the certificate that a server issues to a cloud runner.
 */
@Tag("core")
class RunnerCredentialTest {
   @TempDir
   Path tempDir;

   @BeforeAll
   static void issueCredential() throws Exception {
      hadProvider = Security.getProvider("BCFIPS") != null;
      ca = TestCertificateAuthority.create();
      credential = ca.issue("runner-1", Duration.ofHours(1));
   }

   @AfterAll
   static void restoreProvider() {
      if(!hadProvider) {
         Security.removeProvider("BCFIPS");
      }
   }

   @Test
   void pemRoundTrip() {
      String pem = credential.toPem();
      assertTrue(pem.startsWith("-----BEGIN PRIVATE KEY-----"));
      RunnerCredential parsed = RunnerCredential.parse(pem);
      assertEquals(pem, parsed.toPem());
      assertEquals(credential.getNotAfter(), parsed.getNotAfter());
      assertNotNull(parsed.sslContextFactory().create());
   }

   @Test
   void pemWithWindowsLineEndsIsRead() {
      String pem = credential.toPem();
      assertEquals(pem, RunnerCredential.parse(pem.replace("\n", "\r\n")).toPem());
   }

   @Test
   void incompleteOrDamagedPemIsRefusedWithoutQuotingIt() throws Exception {
      String pem = credential.toPem();
      String withoutCa = pem.substring(0, pem.lastIndexOf("-----BEGIN CERTIFICATE-----"));
      String withoutKey = pem.substring(pem.indexOf("-----BEGIN CERTIFICATE-----"));
      String damagedKey = pem.replace(keyBody().substring(0, 40), "A".repeat(40));

      for(String text : new String[] { "", withoutCa, withoutKey, damagedKey }) {
         IllegalArgumentException ex = assertThrows(
            IllegalArgumentException.class, () -> RunnerCredential.parse(text));
         StringWriter trace = new StringWriter();
         ex.printStackTrace(new PrintWriter(trace));
         assertNoSecret(trace.toString());
      }
   }

   /**
    * The server and the runner may use different providers, so each must read the other's text.
    * Few rounds are used, because the FIPS provider needs seconds for the real number.
    */
   @ParameterizedTest
   @CsvSource({ "true,true", "true,false", "false,true", "false,false" })
   void encryptionRoundTrip(boolean fipsServer, boolean fipsRunner) throws Exception {
      String text = withProvider(
         fipsServer,
         () -> credential.encrypt(MASTER_PASSWORD.toCharArray(), "execution-1", 1_000));
      assertTrue(text.matches("v1\\.[A-Za-z0-9_-]+"), text);
      assertNoSecret(text);
      RunnerCredential decrypted = withProvider(
         fipsRunner,
         () -> RunnerCredential.decrypt(
            text, MASTER_PASSWORD.toCharArray(), "execution-1", 1_000));
      assertEquals(credential.toPem(), decrypted.toPem());
   }

   @Test
   void encryptionRoundTripWithTheRealNumberOfRounds() throws Exception {
      char[] password = MASTER_PASSWORD.toCharArray();
      String text = withProvider(false, () -> credential.encrypt(password, "execution-1"));
      assertEquals(credential.toPem(), withProvider(
         false, () -> RunnerCredential.decrypt(text, password, "execution-1")).toPem());
      assertThrows(IllegalStateException.class,
                   () -> RunnerCredential.decrypt(text, password, "execution-1", 1_000));
   }

   @Test
   void encryptionIsSalted() {
      char[] password = MASTER_PASSWORD.toCharArray();
      assertNotEquals(
         credential.encrypt(password, "e", 1_000), credential.encrypt(password, "e", 1_000));
   }

   @Test
   void wrongPasswordExecutionOrChangedTextIsRefused() {
      char[] password = MASTER_PASSWORD.toCharArray();
      String text = credential.encrypt(password, "execution-1", 1_000);
      int middle = text.length() / 2;
      String changed = text.substring(0, middle) +
         (text.charAt(middle) == 'A' ? 'B' : 'A') + text.substring(middle + 1);

      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> RunnerCredential.decrypt(
            text, "Another-Master-Password".toCharArray(), "execution-1", 1_000));
      assertTrue(ex.getMessage().contains("INETSOFT_MASTER_PASSWORD"), ex.getMessage());
      assertFalse(ex.getMessage().contains("Another-Master-Password"), ex.getMessage());
      assertThrows(IllegalStateException.class,
                   () -> RunnerCredential.decrypt(text, password, "execution-2", 1_000));
      assertThrows(IllegalStateException.class,
                   () -> RunnerCredential.decrypt(changed, password, "execution-1", 1_000));
      assertThrows(IllegalStateException.class,
                   () -> RunnerCredential.decrypt(text.substring(0, 20), password, "execution-1", 1_000));
      assertThrows(IllegalStateException.class,
                   () -> RunnerCredential.decrypt("v2.AAAA", password, "execution-1", 1_000));
   }

   @Test
   void expiryIsChecked() throws Exception {
      assertDoesNotThrow(credential::checkValidity);

      RunnerCredential expired = ca.issue("late", Duration.ofMinutes(-5));
      IllegalStateException ex =
         assertThrows(IllegalStateException.class, expired::checkValidity);
      assertTrue(ex.getMessage().contains(expired.getNotAfter().toInstant().toString()),
                 ex.getMessage());

      RunnerCredential early = ca.issue("early", Duration.ofDays(3));
      ex = assertThrows(IllegalStateException.class, early::checkValidity);
      assertTrue(ex.getMessage().contains("not valid before"), ex.getMessage());
   }

   @Test
   void toStringHasNoKey() {
      assertTrue(credential.toString().contains("runner-1"), credential.toString());
      assertNoSecret(credential.toString());
   }

   @Test
   void configurationNeverHoldsTheCredential() throws Exception {
      InetsoftConfig config = InetsoftConfig.createDefault(tempDir);
      ClusterConfig cluster = new ClusterConfig();
      cluster.useRunnerCredential(credential);
      config.setCluster(cluster);

      Path file = tempDir.resolve("inetsoft.yaml");
      InetsoftConfig.save(config, file);
      String yaml = Files.readString(file);
      assertNoSecret(yaml);
      assertFalse(yaml.contains("runnerCredential"), yaml);

      ByteArrayOutputStream buffer = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(buffer)) {
         out.writeObject(cluster);
      }

      assertNoSecret(buffer.toString(StandardCharsets.ISO_8859_1));

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(buffer.toByteArray())))
      {
         assertNull(((ClusterConfig) in.readObject()).runnerCredential());
      }

      assertSame(credential, cluster.runnerCredential());
   }

   @Test
   void factoryWithoutTlsSupportRefusesACredential() {
      CloudJob job = new CloudJob() {
         @Override
         public void start() {
         }

         @Override
         public void stop() {
         }
      };
      CloudJobFactory factory = new CloudJobFactory() {
         @Override
         public String getType() {
            return "thirdParty";
         }

         @Override
         public CloudJob createCloudJob(String taskName, String cycle, String orgID) {
            return job;
         }
      };

      assertSame(job, factory.createCloudJob("task", null, null, "execution-1", null));
      UnsupportedOperationException ex = assertThrows(
         UnsupportedOperationException.class,
         () -> factory.createCloudJob("task", null, null, "execution-1", credential));
      assertTrue(ex.getMessage().contains("thirdParty"), ex.getMessage());
      assertDoesNotThrow(job::cleanup);
   }

   private static String keyBody() {
      String pem = credential.toPem();
      return pem.substring(pem.indexOf('\n') + 1, pem.indexOf("\n-----END PRIVATE KEY"));
   }

   private static void assertNoSecret(String text) {
      assertFalse(text.contains("PRIVATE KEY"), "holds a private key");
      String key = keyBody();

      for(String line : key.split("\n")) {
         // the last line can be too short to mean anything
         assertFalse(line.length() > 20 && text.contains(line), "holds a part of the private key");
      }

      byte[] pem = credential.toPem().getBytes(StandardCharsets.US_ASCII);
      assertFalse(text.contains(Base64.getEncoder().encodeToString(pem).substring(0, 200)),
                  "holds the encoded credential");
   }

   private static <T> T withProvider(boolean fips, java.util.concurrent.Callable<T> action)
      throws Exception
   {
      Provider provider = Security.getProvider("BCFIPS");

      if(fips) {
         return action.call();
      }

      Security.removeProvider("BCFIPS");

      try {
         return action.call();
      }
      finally {
         Security.addProvider(provider);
      }
   }

   // not ASCII only: both providers must turn it into the same bytes
   private static final String MASTER_PASSWORD = "Test-Master-P\u00e4ssword-85244";
   private static boolean hadProvider;
   private static TestCertificateAuthority ca;
   private static RunnerCredential credential;
}
