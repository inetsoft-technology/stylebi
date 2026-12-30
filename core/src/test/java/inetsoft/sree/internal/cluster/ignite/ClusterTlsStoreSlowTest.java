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

import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.nio.file.Files;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85244: more cases of {@link ClusterTlsStoreTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  IgniteClusterTlsStartupTest.FipsEncryption.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ClusterTlsStoreSlowTest extends ClusterTlsStoreTestBase {
   @Test
   void nodeCertificateFromTheFutureIsReplaced() throws Exception {
      writeNodeStore(ca, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
      assertStoresAreReplaced(ca, PASSWORD);
   }

   @Test
   void otherCertificateAuthorityOfTheSameNameReplacesTheStores() throws Exception {
      sameNameCa.configure(config, PASSWORD);
      assertStoresAreReplaced(sameNameCa, PASSWORD);
   }

   /**
    * A start that was cut off between the two stores leaves one of them stale.
    */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void oneStaleStoreIsReplaced(boolean staleNodeStore) throws Exception {
      sameNameCa.configure(config, PASSWORD);
      IgniteCluster.getStartupConfig(tempDir);
      Files.write(staleNodeStore ? nodeStore : trustStore,
                  staleNodeStore ? oldNodeStore : oldTrustStore);
      IgniteCluster.getStartupConfig(tempDir);
      assertStoresFit(sameNameCa, PASSWORD);
   }

   @Test
   void otherKeyPasswordReplacesTheStores() throws Exception {
      ca.configure(config, OTHER_PASSWORD);
      assertStoresAreReplaced(ca, OTHER_PASSWORD);
   }

   @ParameterizedTest
   @ValueSource(strings = { "random", "empty", "missing", "no key" })
   void damagedStoresAreReplaced(String damage) throws Exception {
      assertDamagedStoresAreReplaced(damage);
   }
}
