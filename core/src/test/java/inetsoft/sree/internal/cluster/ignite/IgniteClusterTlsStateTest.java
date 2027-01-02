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

import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.ssl.SslContextFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85244: how the TLS status follows from the configuration of a node. No node is started;
 * {@link IgniteClusterTlsStatusTest} checks the same with real nodes.
 */
@Tag("core")
class IgniteClusterTlsStateTest {
   @TempDir
   Path home;

   @ParameterizedTest
   @CsvSource({
      // singleNode, clientMode, ssl, expected
      "false, false, true, ENABLED",
      "false, false, false, DISABLED",
      "false, true, true, ENABLED",
      "false, true, false, DISABLED",
      "true, false, false, NOT_APPLICABLE",
      "true, false, true, NOT_APPLICABLE",
      "true, true, true, NOT_APPLICABLE"
   })
   void statusFollowsTheNodeConfiguration(boolean singleNode, boolean clientMode, boolean ssl,
                                          ClusterTlsStatus expected)
   {
      IgniteConfiguration config = new IgniteConfiguration();
      config.setClientMode(clientMode);
      config.setSslContextFactory(ssl ? new SslContextFactory() : null);
      SingleNodeIsolation.apply(config, singleNode, home.toString());

      assertEquals(expected, IgniteCluster.getTlsStatus(config));
   }
}
