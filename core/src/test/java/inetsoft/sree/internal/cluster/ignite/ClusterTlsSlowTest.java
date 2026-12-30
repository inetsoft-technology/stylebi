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
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: more cases of {@link ClusterTlsTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ClusterTlsSlowTest extends ClusterTlsTestBase {
   @ParameterizedTest
   @EnumSource(Defect.class)
   void singleNodeStartsWithoutTlsInstead(Defect defect) throws Exception {
      defect.apply(this);
      config.setSingleNode(true);
      assertNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory());
   }

   @Test
   void explicitlyUnmarkedCertificateStartsWithAWarning() throws Exception {
      useCertificateAuthority(TestCertificateAuthority.createUnmarked(true));

      try(ClusterTlsLog log = new ClusterTlsLog()) {
         assertNotNull(IgniteCluster.getStartupConfig(tempDir).getSslContextFactory().create());
         assertEquals(1, log.warnings().size(), log.warnings().toString());
         assertTrue(log.warnings().get(0).contains("CA:TRUE"), log.warnings().get(0));
      }
   }

   /**
    * The text for a platform without files, as a FIPS server makes it.
    */
   @Test
   void issuedRunnerCredentialIsEncryptedAndDecrypted() {
      RunnerCredential credential = ClusterTls.issueRunnerCredential(
         config, "cloud-runner-1", Duration.ofMinutes(30));
      String text = credential.encrypt("Test-Master-Password".toCharArray(), "execution");
      assertEquals(credential.toPem(), RunnerCredential.decrypt(
         text, "Test-Master-Password".toCharArray(), "execution").toPem());
   }
}
