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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.sree.internal.cluster.TestCertificateAuthority;
import inetsoft.util.config.ClusterConfig;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: cluster mode requires TLS unless it is turned off on purpose with
 * {@code cluster.tlsDisabled}, and single node mode is not affected.
 */
@Tag("core")
class IgniteClusterTlsPolicyTest {
   @BeforeEach
   void attachAppender() {
      logger = (Logger) LoggerFactory.getLogger(IgniteCluster.class);
      oldLevel = logger.getLevel();
      logger.setLevel(Level.INFO);
      appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);
   }

   @AfterEach
   void detachAppender() {
      logger.detachAppender(appender);
      logger.setLevel(oldLevel);
   }

   @Test
   void tlsIsRequiredByDefault() {
      assertFalse(new ClusterConfig().isTlsDisabled());
   }

   @Test
   void clusterModeWithoutTlsSettingsFailsWithReadableError() {
      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.checkTlsPolicy(new ClusterConfig()));
      String message = ex.getMessage();
      assertTrue(message.contains("cluster.caCertificate"), message);
      assertTrue(message.contains("cluster.caKey"), message);
      assertTrue(message.contains("cluster.caKeyPassword"), message);
      assertTrue(message.contains("cluster.tlsDisabled"), message);
   }

   @Test
   void partialTlsSettingsNameOnlyTheMissingOnes() {
      ClusterConfig config = new ClusterConfig();
      config.setCaCertificate("cert");
      config.setCaKey("key");

      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.checkTlsPolicy(config));
      assertTrue(ex.getMessage().contains(
         "missing: cluster.caKeyPassword or cluster.caKeyPasswordFile."), ex.getMessage());
   }

   @Test
   void refusalTellsHowToCreateACertificateAuthority() {
      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.checkTlsPolicy(new ClusterConfig()));
      assertTrue(ex.getMessage().contains("/usr/local/inetsoft/bin/create-cluster-ca.sh"));
      assertTrue(ex.getMessage().contains("\"Cluster TLS\" in advanced-configuration.md"));
   }

   @Test
   void eachMissingSettingIsNamedAlone() {
      ClusterConfig config = new ClusterConfig();
      config.setCaKey("key");
      config.setCaKeyPasswordFile("ca.password");
      assertMissing(config, "cluster.caCertificate or cluster.caCertificateFile");

      config.setCaCertificateFile("ca.crt");
      config.setCaKey(null);
      assertMissing(config, "cluster.caKey or cluster.caKeyFile");
   }

   private static void assertMissing(ClusterConfig config, String setting) {
      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.checkTlsPolicy(config));
      assertTrue(ex.getMessage().contains("missing: " + setting + "."), ex.getMessage());
   }

   @Test
   void passwordFileCompletesTheSettings() {
      ClusterConfig config = new ClusterConfig();
      config.setCaCertificateFile("ca.crt");
      config.setCaKeyFile("ca.key");
      config.setCaKeyPasswordFile("ca.password");
      assertDoesNotThrow(() -> IgniteCluster.checkTlsPolicy(config));
   }

   @Test
   void runnerCredentialReplacesTheSettings() throws Exception {
      TestCertificateAuthority ca = TestCertificateAuthority.create();
      ClusterConfig config = new ClusterConfig();
      config.useRunnerCredential(ca.issue("runner", Duration.ofHours(1)));
      assertDoesNotThrow(() -> IgniteCluster.checkTlsPolicy(config));

      config.useRunnerCredential(ca.issue("runner", Duration.ofMinutes(-1)));
      IllegalStateException ex = assertThrows(
         IllegalStateException.class, () -> IgniteCluster.checkTlsPolicy(config));
      assertTrue(ex.getMessage().contains("expired at"), ex.getMessage());
   }

   @Test
   void completeTlsSettingsStartWithoutWarning() {
      ClusterConfig config = new ClusterConfig();
      config.setCaCertificateFile("ca.crt");
      config.setCaKeyFile("ca.key");
      config.setCaKeyPassword("secret");

      assertDoesNotThrow(() -> IgniteCluster.checkTlsPolicy(config));
      assertTrue(appender.list.isEmpty());
   }

   @Test
   void explicitExemptionStartsAndWarns() {
      ClusterConfig config = new ClusterConfig();
      config.setTlsDisabled(true);

      assertDoesNotThrow(() -> IgniteCluster.checkTlsPolicy(config));

      assertEquals(1, appender.list.size(), appender.list.toString());
      ILoggingEvent event = appender.list.get(0);
      assertEquals(Level.WARN, event.getLevel());
      assertTrue(event.getFormattedMessage().contains("cluster.tlsDisabled"));
      assertTrue(event.getFormattedMessage().contains("any node that can reach"));
      assertTrue(event.getFormattedMessage().contains("thin-client port"));
      assertTrue(event.getFormattedMessage().contains("even if the CA settings are complete"));
   }

   @Test
   void singleNodeNeedsNoTlsSettingAndDoesNotWarn() {
      ClusterConfig config = new ClusterConfig();
      config.setSingleNode(true);

      assertDoesNotThrow(() -> IgniteCluster.checkTlsPolicy(config));
      assertTrue(appender.list.isEmpty());
   }

   private Logger logger;
   private Level oldLevel;
   private ListAppender<ILoggingEvent> appender;
}
