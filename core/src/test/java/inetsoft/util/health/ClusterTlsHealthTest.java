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
package inetsoft.util.health;

import inetsoft.sree.internal.cluster.*;
import inetsoft.storage.KeyValueStorage;
import inetsoft.storage.KeyValueStorageManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #85244: the health status reports whether the cluster uses TLS, and no TLS state, not even
 * a failure to read it, makes the node not ready or DOWN.
 */
@Tag("core")
class ClusterTlsHealthTest {
   @BeforeEach
   void setUp() {
      cluster = mock(Cluster.class);
      KeyValueStorageManager manager = mock(KeyValueStorageManager.class);
      KeyValueStorage<?> storage = mock(KeyValueStorage.class);
      when(cluster.isClusterReady()).thenReturn(true);
      when(cluster.mapExists(anyString())).thenReturn(true);
      doReturn(mock(DistributedMap.class)).when(cluster).getReplicatedMap(anyString());
      when(storage.isLoaded()).thenReturn(true);
      doReturn(storage).when(manager).peekStorage(anyString());
      service = new ClusterHealthService(cluster, manager, 5000L);
   }

   @AfterEach
   void tearDown() {
      service.close();
   }

   @ParameterizedTest
   @EnumSource(ClusterTlsStatus.class)
   void clusterStaysReady(ClusterTlsStatus tls) {
      when(cluster.getTlsStatus()).thenReturn(tls);
      ClusterHealthStatus status = service.getStatus();

      assertTrue(status.isReady(), status.getMessage());
      assertEquals("Cluster is ready", status.getMessage());
      assertEquals(tls, status.getTlsStatus());
   }

   @Test
   void clusterStaysReadyWhenTheTlsStatusFails() {
      when(cluster.getTlsStatus()).thenThrow(new IllegalStateException("stopped"));
      ClusterHealthStatus status = service.getStatus();

      assertTrue(status.isReady(), status.getMessage());
      assertNull(status.getTlsStatus());
   }

   @Test
   void tlsDoesNotHideThatTheClusterIsNotReady() {
      when(cluster.isClusterReady()).thenReturn(false);
      when(cluster.getTlsStatus()).thenReturn(ClusterTlsStatus.ENABLED);
      ClusterHealthStatus status = service.getStatus();

      assertFalse(status.isReady());
      assertEquals(ClusterTlsStatus.ENABLED, status.getTlsStatus());
   }

   @ParameterizedTest
   @EnumSource(ClusterTlsStatus.class)
   void nodeIsNotDown(ClusterTlsStatus tls) {
      when(cluster.getTlsStatus()).thenReturn(tls);
      HealthStatus status = healthService().getStatus();

      assertFalse(status.isDown());
      assertEquals(tls, status.getClusterTlsStatus());
      assertTrue(status.toString().contains("clusterTlsStatus=" + tls), status.toString());
   }

   private HealthService healthService() {
      CacheSwapHealthService cacheSwap = mock(CacheSwapHealthService.class);
      DeadlockHealthService deadlock = mock(DeadlockHealthService.class);
      OutOfMemoryHealthService outOfMemory = mock(OutOfMemoryHealthService.class);
      ReportFailureHealthService reportFailure = mock(ReportFailureHealthService.class);
      SchedulerHealthService scheduler = mock(SchedulerHealthService.class);
      SecurityProviderHealthService security = mock(SecurityProviderHealthService.class);
      FileSystemHealthService fileSystem = mock(FileSystemHealthService.class);
      when(cacheSwap.getStatus()).thenReturn(new CacheSwapStatus());
      when(deadlock.getStatus()).thenReturn(new DeadlockStatus(0, new DeadlockedThread[0], null));
      when(outOfMemory.getStatus()).thenReturn(new OutOfMemoryStatus(false, null));
      when(reportFailure.getStatus()).thenReturn(new ReportFailureStatus());
      when(scheduler.getStatus())
         .thenReturn(new SchedulerStatus(true, false, false, 0, 0, null, 0, 0));
      when(security.getStatus())
         .thenReturn(new SecurityProviderStatus(0, new SecurityProviderState[0]));
      when(fileSystem.getStatus()).thenReturn(new FileSystemStatus(0, new FileSystemState[0]));
      return new HealthService(cacheSwap, deadlock, outOfMemory, reportFailure, scheduler,
                               security, fileSystem, cluster);
   }

   private Cluster cluster;
   private ClusterHealthService service;
}
