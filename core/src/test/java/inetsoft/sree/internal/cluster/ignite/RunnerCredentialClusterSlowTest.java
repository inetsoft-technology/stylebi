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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: more cases of {@link RunnerCredentialClusterTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class RunnerCredentialClusterSlowTest extends RunnerCredentialClusterTestBase {
   /**
    * The servers accept such a CA, which clusters may already use, so a runner must join too.
    */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void runnerJoinsWithACertificateAuthorityThatIsNotMarkedAsOne(boolean extension)
      throws Exception
   {
      startServer(TestCertificateAuthority.createUnmarked(extension));
      assertEquals(-1, ca.getCertificate().getBasicConstraints());
      assertRunnerJoins(ClusterTls.issueRunnerCredential(
         serverConfig, "cloud-runner-1", Duration.ofMinutes(5)));
   }
}
