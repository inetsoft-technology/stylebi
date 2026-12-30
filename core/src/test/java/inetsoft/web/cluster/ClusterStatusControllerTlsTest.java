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
package inetsoft.web.cluster;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import inetsoft.sree.security.AuthenticationService;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.XRepository;
import inetsoft.util.FileSystemService;
import inetsoft.util.swap.XSwapper;
import inetsoft.web.admin.schedule.SchedulerMonitoringService;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.*;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * Bug #85244: a server reports its own TLS status with its regular cluster status, and the TLS
 * status does not change the reported health of the server.
 */
@Tag("core")
class ClusterStatusControllerTlsTest {
   @ParameterizedTest
   @EnumSource(ClusterTlsStatus.class)
   void serverReportsItsTlsStatus(ClusterTlsStatus tls) {
      Cluster cluster = mock(Cluster.class);
      XSwapper swapper = mock(XSwapper.class);
      when(cluster.getTlsStatus()).thenReturn(tls);
      when(swapper.getMemoryState()).thenReturn(XSwapper.GOOD_MEM);

      try(MockedStatic<SreeEnv> ignored = mockStatic(SreeEnv.class);
          MockedConstruction<ServerClusterClient> clients =
             mockConstruction(ServerClusterClient.class))
      {
         ClusterStatusController controller = new ClusterStatusController(
            mock(SchedulerMonitoringService.class), mock(DataSourceService.class), cluster,
            mock(SecurityEngine.class), mock(AuthenticationService.class),
            mock(FileSystemService.class), mock(XRepository.class), swapper);
         controller.updateStatus();

         @SuppressWarnings("unchecked")
         ArgumentCaptor<Consumer<ServerClusterStatus>> updater =
            ArgumentCaptor.forClass(Consumer.class);
         verify(clients.constructed().get(0)).setStatus(updater.capture());
         ServerClusterStatus status = new ServerClusterStatus();
         updater.getValue().accept(status);

         assertEquals(tls, status.getTlsStatus());
         assertEquals(ServerClusterStatus.Status.OK, status.getStatus());
      }
   }
}
