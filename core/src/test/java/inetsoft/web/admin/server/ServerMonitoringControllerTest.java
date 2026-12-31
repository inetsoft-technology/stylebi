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
package inetsoft.web.admin.server;

/*
 * Test strategy
 *
 * ServerMonitoringController has many REST and STOMP endpoints. The REST endpoints
 * (getServerSummaryModel, getMonitoringChartLegends, etc.) call several static utility
 * methods (Tool.getReportVersion, SUtil.isCluster, SreeEnv.getProperty) and build
 * compound models, making pure unit testing impractical without extensive static mocking.
 *
 * The most isolated and highest-value behavior is the STOMP permission guard in
 * subscribeServerCharts, which has the same inline-check pattern as the other monitoring
 * controllers. The REST endpoint permission is enforced by @Secured (framework level).
 *
 * Behavioral guarantees covered:
 *
 * [G1] STOMP subscribeServerCharts: permission denied → SecurityException thrown;
 *      MonitoringDataService is never reached.
 * [G2] STOMP subscribeServerCharts: permission granted → MonitoringDataService.addSubscriber
 *      is invoked with the provided StompHeaderAccessor.
 * [G3] Bug #77403: getServerSummaryModel requires EM_COMPONENT monitoring/summary ACCESS.
 *      A squash merge moved its @Secured onto getClusterCacheUsage, leaving it guarded only
 *      by @DeniedMultiTenancyOrgUser, which gates nothing in single-tenant mode.
 * [G4] Every HTTP-mapped method carries @Secured, so no REST endpoint is left unguarded.
 */

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.schedule.ScheduleClient;
import inetsoft.sree.security.*;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.web.HttpServiceRequest;
import inetsoft.storage.ExternalStorageService;
import inetsoft.util.FileSystemService;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadPool;
import inetsoft.web.admin.cache.CacheService;
import inetsoft.web.admin.monitoring.MonitoringDataService;
import inetsoft.web.admin.query.QueryService;
import inetsoft.web.admin.schedule.SchedulerMonitoringService;
import inetsoft.web.admin.viewsheet.ViewsheetService;
import inetsoft.web.cluster.ServerClusterClient;
import inetsoft.web.cluster.ServerClusterStatus;
import inetsoft.web.security.DeniedMultiTenancyOrgUser;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.security.auth.MissingResourceException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
@ExtendWith(MockitoExtension.class)
class ServerMonitoringControllerTest {

   @Mock private ServerService serverService;
   @Mock private MonitoringDataService monitoringDataService;
   @Mock private CacheService cacheService;
   @Mock private ViewsheetService viewsheetService;
   @Mock private QueryService queryService;
   @Mock private SchedulerMonitoringService schedulerMonitoringService;
   @Mock private ServerClusterClient serverClusterClient;
   @Mock private UsageHistoryService usageHistoryService;
   @Mock private ClusterCacheUsageService clusterCacheUsageService;
   @Mock private Cluster cluster;
   @Mock private CustomThemesManager customThemesManager;
   @Mock private ScheduleClient scheduleClient;
   @Mock private ExternalStorageService externalStorageService;
   @Mock private FileSystemService fileSystemService;
   @Mock private SecurityEngine securityEngine;
   @Mock private SecurityProvider securityProvider;
   @Mock private StompHeaderAccessor stompHeaderAccessor;
   @Mock private Principal principal;

   private ServerMonitoringController controller;
   private MockedStatic<SreeEnv> sreeEnvStatic;

   @BeforeEach
   void setUp() {
      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
      sreeEnvStatic.when(() -> SreeEnv.getProperty("server.type")).thenReturn("standalone");
      lenient().when(scheduleClient.isCluster()).thenReturn(false);

      controller = new ServerMonitoringController(
         serverService, monitoringDataService, cacheService, viewsheetService, queryService,
         schedulerMonitoringService, serverClusterClient, usageHistoryService,
         clusterCacheUsageService, cluster, customThemesManager, scheduleClient,
         externalStorageService, fileSystemService, securityEngine);
   }

   @AfterEach
   void tearDown() {
      sreeEnvStatic.close();
   }

   // Bug #85244: the summary shows the TLS status of the selected server, or of this server
   @Test
   void clusterTlsStatus_isTheOneOfTheShownServer() {
      ServerClusterStatus remote = new ServerClusterStatus();
      remote.setTlsStatus(ClusterTlsStatus.DISABLED);
      when(cluster.getTlsStatus()).thenReturn(ClusterTlsStatus.NOT_APPLICABLE);
      when(serverClusterClient.getStatus("node2")).thenReturn(remote);

      assertEquals(ClusterTlsStatus.NOT_APPLICABLE, controller.getClusterTlsStatus(null));
      assertEquals(ClusterTlsStatus.NOT_APPLICABLE, controller.getClusterTlsStatus(""));
      assertEquals(ClusterTlsStatus.DISABLED, controller.getClusterTlsStatus("node2"));
   }

   // Bug #85244: a scheduler can be selected too, but only servers report a TLS status
   @ParameterizedTest
   @EnumSource(value = ClusterTlsStatus.class, names = { "ENABLED", "DISABLED" })
   void clusterTlsStatus_isTheOneOfThisServerForANodeThatReportsNone(ClusterTlsStatus tls) {
      when(cluster.getTlsStatus()).thenReturn(tls);
      when(serverClusterClient.getStatus("scheduler")).thenReturn(new ServerClusterStatus());

      assertEquals(tls, controller.getClusterTlsStatus("scheduler"));
   }

   // [G1] STOMP permission denied → SecurityException; addSubscriber never called
   @Test
   void subscribeServerCharts_permissionDenied_throwsSecurityException() {
      when(securityEngine.getSecurityProvider()).thenReturn(securityProvider);
      when(securityProvider.checkPermission(
            eq(principal), eq(ResourceType.EM_COMPONENT),
            eq("monitoring/summary"), eq(ResourceAction.ACCESS)))
         .thenReturn(false);

      assertThrows(SecurityException.class,
         () -> controller.subscribeServerCharts(stompHeaderAccessor, principal));

      verifyNoInteractions(monitoringDataService);
   }

   // [G2] STOMP permission granted → MonitoringDataService.addSubscriber invoked
   @Test
   void subscribeServerCharts_permissionGranted_delegatesToMonitoringDataService()
      throws Exception
   {
      when(securityEngine.getSecurityProvider()).thenReturn(securityProvider);
      when(securityProvider.checkPermission(
            eq(principal), eq(ResourceType.EM_COMPONENT),
            eq("monitoring/summary"), eq(ResourceAction.ACCESS)))
         .thenReturn(true);
      when(monitoringDataService.addSubscriber(same(stompHeaderAccessor), any())).thenReturn(null);

      controller.subscribeServerCharts(stompHeaderAccessor, principal);

      verify(monitoringDataService).addSubscriber(same(stompHeaderAccessor), any());
   }

   // [G3] Bug #77403: the summary endpoint requires monitoring/summary access
   @Test
   void getServerSummaryModel_requiresMonitoringSummaryAccess() throws Exception {
      Method method = ServerMonitoringController.class.getMethod(
         "getServerSummaryModel", String.class, HttpServiceRequest.class);
      Secured secured = method.getAnnotation(Secured.class);
      assertNotNull(secured, "getServerSummaryModel must be @Secured");
      assertEquals(1, secured.value().length);
      RequiredPermission permission = secured.value()[0];
      assertEquals(ResourceType.EM_COMPONENT, permission.resourceType());
      assertEquals("monitoring/summary", permission.resource());
      assertArrayEquals(new ResourceAction[] { ResourceAction.ACCESS }, permission.actions());
      assertNotNull(method.getAnnotation(DeniedMultiTenancyOrgUser.class),
                    "getServerSummaryModel must keep @DeniedMultiTenancyOrgUser");
   }

   // [G4] every HTTP-mapped method carries @Secured
   @Test
   void allHttpMappedMethods_areSecured() {
      List<String> mapped = new ArrayList<>();
      List<String> unsecured = new ArrayList<>();

      for(Method method : ServerMonitoringController.class.getDeclaredMethods()) {
         if(AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
            mapped.add(method.getName());

            if(method.getAnnotation(Secured.class) == null) {
               unsecured.add(method.getName());
            }
         }
      }

      assertFalse(mapped.isEmpty(), "no HTTP-mapped methods found");
      assertTrue(unsecured.isEmpty(), "HTTP-mapped methods without @Secured: " + unsecured);
   }

   // [G5] Bug #82627: with a cloud runner the scheduler runs in the server JVMs, which do not
   // publish the scheduler property, so a Schedule Status row names a server node.
   @Nested
   class SchedulerDump {
      private static final String LOCAL = "172.25.0.3:5701";
      private static final String REMOTE = "172.25.0.4:5701";
      private static final String SCHEDULER = "172.25.0.5:5702";

      private MockedStatic<SUtil> sutilStatic;
      private MockHttpServletResponse response;

      @BeforeEach
      void setUpCluster() {
         sutilStatic = mockStatic(
            SUtil.class, withSettings().defaultAnswer(CALLS_REAL_METHODS).lenient());
         response = new MockHttpServletResponse();
         lenient().when(cluster.getLocalMember()).thenReturn(LOCAL);
         lenient().when(cluster.getClusterNodeHost(anyString()))
            .thenAnswer(inv -> hostOf(inv.getArgument(0)));
      }

      @AfterEach
      void closeStatics() {
         sutilStatic.close();
      }

      private void cloudMode() {
         when(scheduleClient.isCloud()).thenReturn(true);
         // the server nodes as SUtil.computeServerClusterNode resolves them with the cluster
         sutilStatic.when(() -> SUtil.computeServerClusterNode(anyString())).thenAnswer(inv -> {
            String host = inv.getArgument(0);
            return Set.of(LOCAL, REMOTE).stream()
               .filter(n -> hostOf(n).equals(host)).findFirst().orElse(null);
         });
      }

      private void localMode(boolean schedulerJoined) {
         when(scheduleClient.isCloud()).thenReturn(false);
         Set<String> nodes = new LinkedHashSet<>(List.of(LOCAL, REMOTE));

         if(schedulerJoined) {
            nodes.add(SCHEDULER);
         }

         when(cluster.getClusterNodes()).thenReturn(nodes);
         lenient().when(cluster.getClusterNodeProperty(anyString(), eq("scheduler")))
            .thenAnswer(inv -> SCHEDULER.equals(inv.getArgument(0)));
      }

      private static String hostOf(String node) {
         return node.substring(0, node.lastIndexOf(':'));
      }

      private void assertThreadDumpOf(String node) throws Exception {
         verify(serverService).getThreadDump(node);
         assertEquals("dump of " + node, response.getContentAsString());
         assertEquals("attachment; filename=\"ThreadDump-" +
                         hostOf(node).replace('.', '_') + ".txt\"",
                      response.getHeader("Content-Disposition"));
      }

      @Test
      void cloudRemoteRow_dumpsThatServerNode() throws Exception {
         cloudMode();
         when(serverService.getThreadDump(REMOTE)).thenReturn("dump of " + REMOTE);

         controller.getSchedulerThreadDump("172.25.0.4", response);

         assertThreadDumpOf(REMOTE);
      }

      @Test
      void cloudLocalRow_dumpsLocalMember() throws Exception {
         cloudMode();
         when(serverService.getThreadDump(LOCAL)).thenReturn("dump of " + LOCAL);

         controller.getSchedulerThreadDump("172.25.0.3", response);

         assertThreadDumpOf(LOCAL);
         sutilStatic.verify(() -> SUtil.computeServerClusterNode(anyString()), never());
      }

      @Test
      void cloudNoClusterNode_dumpsLocalMember() throws Exception {
         cloudMode();
         when(serverService.getThreadDump(LOCAL)).thenReturn("dump of " + LOCAL);

         controller.getSchedulerThreadDump(null, response);

         assertThreadDumpOf(LOCAL);
      }

      @Test
      void cloudUnknownRow_throwsMissingResource() throws Exception {
         cloudMode();

         MissingResourceException e = assertThrows(
            MissingResourceException.class,
            () -> controller.getSchedulerThreadDump("10.0.0.9", response));

         assertTrue(e.getMessage().contains("10.0.0.9"), e.getMessage());
         verify(serverService, never()).getThreadDump(any());
         assertEquals(0, response.getContentLength());
      }

      @Test
      void localModeSchedulerRow_dumpsSchedulerNode() throws Exception {
         localMode(true);
         when(serverService.getThreadDump(SCHEDULER)).thenReturn("dump of " + SCHEDULER);

         controller.getSchedulerThreadDump("172.25.0.5", response);

         assertThreadDumpOf(SCHEDULER);
         sutilStatic.verify(() -> SUtil.computeServerClusterNode(anyString()), never());
      }

      @Test
      void localModeSchedulerNotJoined_throwsMissingResource() throws Exception {
         // ScheduleClient.getScheduleServers() falls back to the RMI IP of the server
         localMode(false);

         assertThrows(MissingResourceException.class,
                      () -> controller.getSchedulerThreadDump("172.25.0.3", response));

         verify(serverService, never()).getThreadDump(any());
      }

      @Test
      void threadDumpFailure_throwsMessageException() throws Exception {
         cloudMode();
         when(serverService.getThreadDump(REMOTE)).thenThrow(new RuntimeException("timeout"));

         MessageException e = assertThrows(
            MessageException.class,
            () -> controller.getSchedulerThreadDump("172.25.0.4", response));

         assertTrue(e.getMessage().contains(REMOTE), e.getMessage());
      }

      @Test
      void heapDumpCloudRemoteRow_dumpsThatServerNode() throws Exception {
         cloudMode();
         // reject the dump so that the queued task returns without waiting for it
         when(serverService.createHeapDump(REMOTE)).thenThrow(new IllegalStateException("busy"));

         try(MockedStatic<ThreadPool> pool = mockStatic(ThreadPool.class)) {
            controller.getSchedulerHeapDump(heapDumpRequest("172.25.0.4"));

            ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
            pool.verify(() -> ThreadPool.addOnDemand(task.capture()));
            task.getValue().run();
         }

         verify(serverService).createHeapDump(REMOTE);
      }

      @Test
      void heapDumpUnknownRow_failsBeforeQueueing() throws Exception {
         cloudMode();

         try(MockedStatic<ThreadPool> pool = mockStatic(ThreadPool.class)) {
            assertThrows(MissingResourceException.class,
                         () -> controller.getSchedulerHeapDump(heapDumpRequest("10.0.0.9")));
            pool.verifyNoInteractions();
         }

         verify(serverService, never()).createHeapDump(any());
      }

      @Test
      void serverThreadDumpFallback_stillDumpsLocalModeScheduler() throws Exception {
         localMode(true);
         sutilStatic.when(() -> SUtil.computeServerClusterNode("172.25.0.5")).thenReturn(null);
         when(serverService.getThreadDump(SCHEDULER)).thenReturn("dump of " + SCHEDULER);

         controller.getThreadDump("172.25.0.5", response);

         assertThreadDumpOf(SCHEDULER);
         verify(serverService, never()).getThreadDump(null);
      }

      private HeapDumpRequest heapDumpRequest(String clusterNode) {
         return HeapDumpRequest.builder().clusterNode(clusterNode).build();
      }
   }
}
