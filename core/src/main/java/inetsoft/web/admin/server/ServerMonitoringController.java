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
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.util.*;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.admin.cache.CacheService;
import inetsoft.web.admin.monitoring.*;
import inetsoft.web.admin.query.QueryHistory;
import inetsoft.web.admin.query.QueryService;
import inetsoft.web.admin.schedule.ScheduleMetrics;
import inetsoft.web.admin.schedule.SchedulerMonitoringService;
import inetsoft.web.admin.viewsheet.ViewsheetHistory;
import inetsoft.web.admin.viewsheet.ViewsheetService;
import inetsoft.web.cluster.ServerClusterClient;
import inetsoft.web.reportviewer.service.HttpServletRequestWrapper;
import inetsoft.web.security.*;
import inetsoft.web.security.auth.MissingResourceException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import org.awaitility.Awaitility;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.web.bind.annotation.*;

import java.awt.*;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.Time;
import java.text.SimpleDateFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.*;
import java.util.zip.GZIPOutputStream;

@RestController
public class ServerMonitoringController {
   @Autowired
   public ServerMonitoringController(ServerService serverService,
                                     MonitoringDataService monitoringDataService,
                                     CacheService cacheService,
                                     ViewsheetService viewsheetService,
                                     QueryService queryService,
                                     SchedulerMonitoringService schedulerMonitoringService,
                                     ServerClusterClient client,
                                     UsageHistoryService usageHistoryService,
                                     ClusterCacheUsageService clusterCacheUsageService,
                                     Cluster cluster, CustomThemesManager customThemesManager,
                                     ScheduleClient scheduleClient,
                                     ExternalStorageService externalStorageService,
                                     FileSystemService fileSystemService, SecurityEngine securityEngine)
   {
      this.serverService = serverService;
      this.monitoringDataService = monitoringDataService;
      this.cacheService = cacheService;
      this.viewsheetService = viewsheetService;
      this.queryService = queryService;
      this.schedulerMonitoringService = schedulerMonitoringService;
      this.client = client;
      this.usageHistoryService = usageHistoryService;
      this.clusterCacheUsageService = clusterCacheUsageService;
      this.cluster = cluster;
      this.customThemesManager = customThemesManager;
      this.externalStorageService = externalStorageService;
      this.fileSystemService = fileSystemService;
      this.scheduleCluster = "server_cluster".equals(SreeEnv.getProperty("server.type")) ||
         scheduleClient.isCluster();
      this.scheduleClient = scheduleClient;
      this.securityEngine = securityEngine;
   }

   @SubscribeMapping("/monitoring/server/charts")
   public ServerModel subscribeServerCharts(StompHeaderAccessor stompHeaderAccessor,
                                            Principal principal)
      throws SecurityException
   {
      if(!securityEngine.getSecurityProvider().checkPermission(
         principal, ResourceType.EM_COMPONENT, "monitoring/summary", ResourceAction.ACCESS))
      {
         throw new SecurityException("Unauthorized access to server monitoring by user " + principal.getName());
      }

      return this.monitoringDataService.addSubscriber(stompHeaderAccessor, () -> {
         Map<String, String> serverUpTimeMap = new HashMap<>();
         Map<String, String> serverDateTimeMap = new HashMap<>();
         Map<String, String> schedulerUpTimeMap = new HashMap<>();
         final SimpleDateFormat format = Tool.getDateTimeFormat();
         final long timestamp = System.currentTimeMillis();
         Set<String> clusterNodes = getServerClusterNodes();
         boolean clusterEnabled = "server_cluster".equals(SreeEnv.getProperty("server.type"));

         if(clusterEnabled) {
            for(String node : clusterNodes) {
               final ServerMetrics serverMetrics = client.getMetrics(StatusMetricsType.SERVER_METRICS, node);
               ScheduleMetrics schedule = client.getMetrics(StatusMetricsType.SCHEDULE_METRICS, node);

               if(serverMetrics != null) {
                  serverUpTimeMap.put(node,
                     formatAge(serverMetrics.upTime()));

                  final Date date = Date.from(
                     Instant.ofEpochMilli(timestamp).atOffset(serverMetrics.timeZone()).toInstant());
                  serverDateTimeMap.put(node, format.format(date));
               }

               if(schedule != null && scheduleClient.isReady(node)) {
                  schedulerUpTimeMap.put(node, formatAge(schedule.getUpTime()));
               }
            }

            for(String scheduleServer : getScheduleServers()) {
               if(scheduleClient.isReady(scheduleServer)) {
                  Date startDate = scheduleClient.getScheduleStartDate(scheduleServer);

                  if(startDate != null) {
                     schedulerUpTimeMap.put(scheduleServer,
                        formatAge(timestamp - startDate.getTime()));
                  }
               }
            }
         }
         else {
            serverUpTimeMap.put("local", formatAge(serverService.getUpTime()));
            final Date date = Date.from(
               Instant.ofEpochMilli(timestamp).atOffset(OffsetDateTime.now().getOffset()).toInstant());
            serverDateTimeMap.put("local", format.format(date));
            long schedulerUpTime = schedulerMonitoringService.getUpTime();

            if(schedulerUpTime >= 0) {
               schedulerUpTimeMap.put("local", formatAge(schedulerUpTime));
            }
         }

         return ServerModel.builder()
            .serverUpTimeMap(serverUpTimeMap)
            .serverDateTimeMap(serverDateTimeMap)
            .schedulerUpTimeMap(schedulerUpTimeMap)
            .timestamp(timestamp)
            .externalStoragePath(externalStorageService.getStorageLocation())
            .isCloud(scheduleClient.isCloud())
            .build();
      });
   }

   /**
    * @param id        id of the image
    * @param response  The response which will be returned to the browser, into
    *                  which the requested image data is to be returned.
    */
   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/getSummaryImage/{id}/{width}/{height}")
   public void processSummaryImage(@PathVariable("id") String id,
                                   @PathVariable("width") double width,
                                   @PathVariable("height") double height,
                                   @RequestParam(value = "clusterNode", required = false) String clusterNode,
                                   @RequestParam(value = "timezoneOffset", required = false) Integer timezoneOffset,
                                   HttpServletRequest request,
                                   HttpServletResponse response) throws Exception
   {
      Graphics2D image = generateImage(id, clusterNode, (int) width, (int) height, timezoneOffset);

      if(image != null) {
         response.setContentType("image/svg+xml");

         final ByteArrayOutputStream out = new ByteArrayOutputStream();
         final OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
         SVGSupport.getInstance().writeSVG(image, writer, true);
         byte[] buf = out.toByteArray();

         final String encodingTypes = request.getHeader("Accept-Encoding");
         final ServletOutputStream outputStream = response.getOutputStream();

         try {
            if(encodingTypes != null && encodingTypes.contains("gzip")) {
               try(final GZIPOutputStream gzipOut = new GZIPOutputStream(outputStream)) {
                  response.addHeader("Content-Encoding", "gzip");
                  gzipOut.write(buf);
               }
            }
            else {
               outputStream.write(buf);
            }
         }
         catch(EOFException e) {
            LOG.debug("Broken connection while writing image", e);
         }
      }
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/scheduler/get-thread-dump")
   public void getSchedulerThreadDump(@RequestParam(value = "clusterNode", required = false) String clusterNode,
                                      HttpServletResponse response) throws Exception
   {
      String node = getRequiredSchedulerNode(clusterNode, "thread");
      String threadDump;

      try {
         threadDump = serverService.getThreadDump(node);
      }
      catch(Exception e) {
         LOG.warn("Failed to generate scheduler thread dump for {}", node, e);
         throw new MessageException(
            Catalog.getCatalog().getString("em.schedule.dump.failed", node), e);
      }

      writeThreadDumpResponse(node, response, threadDump);
   }

   /**
    * Writes the thread dump of the scheduler on the given host, used as the fallback of the
    * server thread dump when the host names no server node.
    *
    * @return {@code true} if the dump was written, {@code false} if there is no scheduler on the
    *         host or the dump failed.
    */
   private boolean writeSchedulerThreadDump(String clusterNode, HttpServletResponse response) {
      String node = resolveSchedulerNode(clusterNode);

      if(node != null) {
         try {
            final String threadDump = serverService.getThreadDump(node);
            writeThreadDumpResponse(node, response, threadDump);
            return true;
         }
         catch(Exception e) {
            LOG.error("Failed to generate scheduler thread dump", e);
         }
      }

      return false;
   }

   /**
    * Finds the cluster node that runs the scheduler shown in a row of the scheduler status.
    * When a cloud runner is used, the scheduler runs in the server JVMs and the row is the host
    * of a server node, so the server node on that host is used (the local member when the row is
    * empty or the local host). Otherwise the scheduler is a separate JVM that publishes the
    * {@code scheduler} node property.
    *
    * @param clusterNode the host shown in the row, or empty if there is no row.
    *
    * @return the cluster node, or {@code null} if no scheduler runs on the host.
    */
   private String resolveSchedulerNode(String clusterNode) {
      if(scheduleClient.isCloud()) {
         String localMember = cluster.getLocalMember();

         if(Tool.isEmptyString(clusterNode) ||
            localMember != null && clusterNode.equals(cluster.getClusterNodeHost(localMember)))
         {
            return localMember;
         }

         return SUtil.computeServerClusterNode(clusterNode);
      }

      for(String node : cluster.getClusterNodes()) {
         boolean isScheduleNode = Boolean.TRUE.equals(cluster.getClusterNodeProperty(node, "scheduler"));
         String nodeIp = node != null && node.contains(":") ? node.substring(0, node.indexOf(":")) : node;

         if((Tool.isEmptyString(clusterNode) || clusterNode.equals(nodeIp)) &&  isScheduleNode) {
            return node;
         }
      }

      return null;
   }

   /**
    * Resolves the scheduler node of a scheduler dump request.
    *
    * @throws MissingResourceException if no scheduler runs on the host.
    */
   private String getRequiredSchedulerNode(String clusterNode, String dumpType)
      throws MissingResourceException
   {
      String node = resolveSchedulerNode(clusterNode);

      if(node == null) {
         LOG.warn("Cannot create the scheduler {} dump, no scheduler node found for \"{}\"",
                  dumpType, clusterNode);
         Catalog catalog = Catalog.getCatalog();
         throw new MissingResourceException(Tool.isEmptyString(clusterNode) ?
            catalog.getString("em.schedule.dump.noSchedulerRunning") :
            catalog.getString("em.schedule.dump.noScheduler", clusterNode));
      }

      return node;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/server/get-thread-dump")
   public void getThreadDump(@RequestParam(value = "clusterNode", required = false) String clusterNode,
                             HttpServletResponse response) throws Exception
   {
      String node = clusterNode == null ? cluster.getLocalMember() :
         SUtil.computeServerClusterNode(clusterNode);

      // try the scheduler if there is no such server
      if(node == null && clusterNode != null) {
         if(writeSchedulerThreadDump(clusterNode, response)) {
            return;
         }
      }

      String threadDump = serverService.getThreadDump(node);
      writeThreadDumpResponse(node, response, threadDump);
   }

   public void writeThreadDumpResponse(String clusterNode,
                                       HttpServletResponse response,
                                       String threadDump)
   {
      try {
         String fileName = getClusterFileName(clusterNode, "ThreadDump", ".txt");
         String header = "attachment; filename=\"" + fileName + "\"";

         if(SUtil.isHttpHeadersValid(header)) {
            response.setHeader("Content-Disposition", StringUtils.normalizeSpace(header));
         }

         response.setContentType("text/plain; charset=\"UTF-8\"");

         try(PrintWriter writer = response.getWriter()) {
            writer.print(threadDump);
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get thread dump", e);
      }
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @PostMapping("/api/em/monitoring/scheduler/get-heap-dump")
   public void getSchedulerHeapDump(@RequestBody HeapDumpRequest request)
      throws MissingResourceException
   {
      // resolve the node before queueing the dump so that the request fails when there is no
      // scheduler on the host
      String node = getRequiredSchedulerNode(request.clusterNode(), "heap");

      ThreadPool.addOnDemand(new Runnable() {
         @Override
         public void run() {
            try {
               writeHeapDump(node);
            }
            catch(Exception e) {
               LOG.error("Failed to get scheduler heap dump", e);
            }
         }
      });
   }

   /**
    * Writes the heap dump of the scheduler on the given host, used as the fallback of the
    * server heap dump when the host names no server node.
    *
    * @return {@code true} if there is a scheduler on the host, {@code false} otherwise.
    */
   private boolean writeSchedulerHeapDump(String clusterNode)
      throws Exception
   {
      String node = resolveSchedulerNode(clusterNode);

      if(node != null) {
         writeHeapDump(node);
         return true;
      }

      return false;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @PostMapping("/api/em/monitoring/server/get-heap-dump")
   public void getHeapDump(@RequestBody HeapDumpRequest request) {
      String node = request.clusterNode() == null ? cluster.getLocalMember() :
         SUtil.computeServerClusterNode(request.clusterNode());

      ThreadPool.addOnDemand(new Runnable() {
         @Override
         public void run() {
            try {
               // try the scheduler if there is no such server
               if(node == null && request.clusterNode() != null) {
                  if(writeSchedulerHeapDump(request.clusterNode())) {
                     return;
                  }
               }

               writeHeapDump(node);
            }
            catch(Exception e) {
               LOG.error("Failed to get heap dump", e);
            }
         }
      });


   }

   private void writeHeapDump(String clusterNode) throws Exception {
      String heapId = null;
      LOG.info("Writing heap dump for " + clusterNode);

      try {
         heapId = writeHeapDumpResponse(clusterNode);
      }
      catch(IllegalStateException ex) {
         LOG.warn("Heap dump request rejected: {}", ex.getMessage());
      }
      catch(IOException ex) {
         LOG.debug("Failed to write file: " + ex, ex);
      }
      catch(Exception ex) {
         LOG.error("Failed to get heap dump", ex);
      }
      finally {
         if(heapId != null) {
            serverService.disposeHeapDump(heapId, clusterNode);
            LOG.info("Finished writing heap dump for " + clusterNode);
         }
      }
   }

   private String writeHeapDumpResponse(String clusterNode) throws Exception {
      String heapId;
      String fileName = getClusterFileName(clusterNode, "HeapDump", ".hprof.gz");
      final String[] exceptionMessage = {null};
      File file = null;

      heapId = serverService.createHeapDump(clusterNode);
      Awaitility.await()
         .pollInterval(1L, TimeUnit.SECONDS)
         .atMost(10L, TimeUnit.MINUTES)
         .until(() -> {
            try {
               return serverService.isHeapDumpComplete(heapId, clusterNode);
            }
            catch(Exception ex) {
               exceptionMessage[0] = ex.getMessage();
               return false;
            }
         });

      if(exceptionMessage[0] != null) {
         throw new RuntimeException("Heap dump operation failed: " + exceptionMessage[0]);
      }

      try {
         GetHeapDumpTransferCompleteMessage info =
            serverService.getHeapDumpInfo(heapId, clusterNode);

         if(info.getLink() != null) {
            file = cluster.getTransferFile(info.getLink());

            if(file != null && file.exists()) {
               String storagePath = externalStorageService.getAvailableFile("heapdump/" + fileName, 1);
               externalStorageService.write(storagePath, file.toPath(), null);
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get heap dump: " + e.getMessage(), e);
      }
      finally {
         if(file != null && file.exists()) {
            Tool.deleteFile(file);
         }
      }

      return heapId;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/server/get-usage-history")
   public void getUsageHistory(
      @RequestParam(value = "clusterNode", required = false) String clusterNode,
      Principal principal, HttpServletResponse response)
   {
      try {
         response.setHeader(
            "Content-Disposition",
            "attachment; filename=\"CpuMemoryHistory.csv\"");
         response.setContentType("text/csv; charset=\"UTF-8\"");

         try(PrintWriter writer = response.getWriter()) {
            writer.println("Time,Host,CPU Usage (%),Memory Usage (B),GC Count,GC Time (ms)," +
                              "Executing Viewsheets,Executing Queries");

            for(ServerUsage usage : usageHistoryService.getUsageHistory(clusterNode, principal)) {
               Instant instant = Instant.ofEpochMilli(usage.timestamp());
               OffsetDateTime offset = instant
                  .atOffset(ZoneId.systemDefault().getRules().getOffset(instant))
                  .truncatedTo(ChronoUnit.SECONDS);
               String time = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(offset);

               writer.format(
                  "%s,%s,%.2f,%d,%d,%d,%d,%d%n",
                  time,
                  usage.host(),
                  usage.cpuUsage(),
                  usage.memoryUsage(),
                  usage.gcCount(),
                  usage.gcTime(),
                  usage.executingViewsheets(),
                  usage.executingQueries());
            }
         }
      }
      catch(IOException exc) {
         LOG.error("Failed to write CPU and memory history file", exc);
      }
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/server/get-cluster-cache-usage")
   public void getClusterCacheUsage(
      @RequestParam(value = "clusterNode", required = false) String clusterNode,
      HttpServletResponse response) throws IOException
   {
      if(!clusterCacheUsageService.isIgniteCluster()) {
         response.sendError(HttpServletResponse.SC_NOT_IMPLEMENTED, "Cluster is not an Ignite cluster");
         return;
      }

      response.setHeader("Content-Disposition", "attachment; filename=\"ClusterCacheUsage.csv\"");
      response.setContentType("text/csv; charset=\"UTF-8\"");

      try(PrintWriter writer = response.getWriter()) {
         clusterCacheUsageService.writeCacheUsageCsv(clusterNode, writer);
      }
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @DeniedMultiTenancyOrgUser
   @GetMapping("/em/monitoring/server/summary")
   public ServerSummaryModel getServerSummaryModel(
      @RequestParam(value = "clusterNode", required = false) String clusterNode,
      @HttpServletRequestWrapper HttpServiceRequest srequest)
   {
      return ServerSummaryModel.builder()
         .versionNumber(Tool.getReportVersion())
         .buildNumber(Tool.getBuildNumber())
         .currentNode(getCurrentNode(clusterNode))
         .jvmModel(getJvmModel())
         .legends(getMonitoringChartLegends(clusterNode))
         .reverseProxyModel(getReverseProxyModel(srequest))
         .clusterTls(getClusterTlsStatus(clusterNode))
         .build();
   }

   /**
    * Gets whether a node uses TLS for cluster traffic, from the status it last reported.
    *
    * @param clusterNode the node, or {@code null} or empty for this server.
    */
   ClusterTlsStatus getClusterTlsStatus(String clusterNode) {
      ClusterTlsStatus status = Tool.isEmptyString(clusterNode) ?
         null : client.getStatus(clusterNode).getTlsStatus();

      // only servers report a status, but a scheduler can be selected too. A node with TLS and a
      // node without it cannot be in the same cluster, so the status of this server is also the
      // status of a node that has reported none
      return status == null ? cluster.getTlsStatus() : status;
   }

   private String getCurrentNode(String clusterNode) {
      if(SUtil.isCluster()) {
         if(clusterNode != null && !clusterNode.isEmpty()) {
            return clusterNode;
         }

         String node = cluster.getLocalMember();
         int index = node.indexOf(':');

         if(index >= 0) {
            node = node.substring(0, index);
         }

         return node;
      }

      return null;
   }

   /**
    * Get jvm info model.
    */
   private JvmModel getJvmModel() {
      return JvmModel.builder()
                     .version(System.getProperty("java.version"))
                     .javaHome(System.getProperty("java.home"))
                     .classPath(parsePathSeparator(System.getProperty("java.class.path")))
                     .cores(Tool.getAvailableCPUCores())
                     .build();
   }

   private ReverseProxyModel getReverseProxyModel(HttpServiceRequest srequest) {
      Set<String> reverseProxyHeaders =
         Arrays.stream(new String[]{ "X-Original-Forwarded-For", "X-Forwarded-For", "X-Real-IP",
                                     "X-Forwarded-Host", "X-Forwarded-Proto",
                                     "X-Inetsoft-Remote-Uri" })
            .map(String::toLowerCase)
            .collect(Collectors.toSet());

      boolean active = false;
      Map<String, String> requestHeadersMap = new LinkedHashMap<>();
      Enumeration<String> headerNames = srequest.getHeaderNames();

      while(headerNames.hasMoreElements()) {
         String header = headerNames.nextElement();

         if(header != null && reverseProxyHeaders.contains(header.toLowerCase())) {
            active = true;
            requestHeadersMap.put(header, srequest.getHeader(header));
         }
      }

      return ReverseProxyModel.builder()
         .active(active)
         .requestHeaders(requestHeadersMap)
         .build();
   }

   /**
    * Parse the path list using OS-dependent file path seperator.
    * @param s The string you want to parse.
    * @return String you want to get.
    */
   private String parsePathSeparator(String s) {
      return s.replaceAll("[\\r\\n]", "").replace(File.pathSeparator, "<br>");
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/server/get-monitoring-summary-chart-legends")
   public SummaryChartLegends getMonitoringChartLegends(
      @RequestParam(value = "clusterNode", required = false) String clusterNode)
   {
      SummaryChartLegends.Builder legends = SummaryChartLegends.builder();
      int counter = 0;
      boolean isSchedulerNode = isSchedulerNode(clusterNode);

      List<ViewsheetHistory> vsExe = isSchedulerNode
         ? schedulerMonitoringService.getViewsheetHistory(clusterNode)
         : viewsheetService.getHistory(clusterNode);

      if(!vsExe.isEmpty()) {
         legends.addExecution(SummaryChartLegend.builder()
                                 .text("Viewsheets")
                                 .color(COLOR_PALETTE[counter++])
                                 .link("viewsheets")
                                 .build());
      }

      if(!isSchedulerNode) {
         List<QueryHistory> queryExe = queryService.getHistory(clusterNode);

         if(!queryExe.isEmpty()) {
            legends.addExecution(SummaryChartLegend.builder()
                                    .text("Queries")
                                    .color(COLOR_PALETTE[counter])
                                    .link("queries")
                                    .build());
         }
      }

      legends.addSwapping(SummaryChartLegend.builder()
                             .text("Read")
                             .color(COLOR_PALETTE[0])
                             .link("cache")
                             .build());
      legends.addSwapping(SummaryChartLegend.builder()
                             .text("Written")
                             .color(COLOR_PALETTE[1])
                             .link("cache")
                             .build());

      legends.addDiskCache(SummaryChartLegend.builder()
                              .text("Data (objects)")
                              .color(COLOR_PALETTE[1])
                              .link("cache")
                              .build());

      legends.addMemCache(SummaryChartLegend.builder()
                             .text("Data (objects)")
                             .color(COLOR_PALETTE[1])
                             .link("cache")
                             .build());

      boolean clusterEnabled = "server_cluster".equals(SreeEnv.getProperty("server.type"));
      Set<String> clusterNodes = getServerClusterNodes();
      counter = 0;

      if(!clusterEnabled || clusterNodes.isEmpty()) {
         clusterNodes = Collections.singleton(cluster.getLocalMember());
      }

      for(String node: clusterNodes) {
         String host = node;
         int index = node.indexOf(':');

         if(index >= 0) {
            host = host.substring(0, index);
         }

         legends.addMemUsage(SummaryChartLegend.builder()
                                 .text(host + " (Bytes)")
                                 .color(COLOR_PALETTE[counter])
                                 .link(null)
                                 .build());
         legends.addOffHeapMemory(SummaryChartLegend.builder()
                                 .text(host + " (Bytes)")
                                 .color(COLOR_PALETTE[counter])
                                 .link(null)
                                 .build());
         legends.addCpuUsage(SummaryChartLegend.builder()
                                 .text(host)
                                 .color(COLOR_PALETTE[counter])
                                 .link(null)
                                 .build());
         legends.addGcCount(SummaryChartLegend.builder()
                               .text(host)
                               .color(COLOR_PALETTE[counter])
                               .link(null)
                               .build());
         legends.addGcTime(SummaryChartLegend.builder()
                               .text(host + " (ms)")
                               .color(COLOR_PALETTE[counter++])
                               .link(null)
                               .build());
      }

      String[] scheduleServers = getScheduleServers();

      for(String scheduleServer : scheduleServers) {
         if(scheduleClient.isReady(scheduleServer)) {
            legends.addMemUsage(SummaryChartLegend.builder()
               .text("Scheduler(" + scheduleServer + ")/(Bytes)")
               .color(COLOR_PALETTE[counter])
               .link(null)
               .build());
            legends.addOffHeapMemory(SummaryChartLegend.builder()
               .text("Scheduler(" + scheduleServer + ")/(Bytes)")
               .color(COLOR_PALETTE[counter])
               .link(null)
               .build());
            legends.addCpuUsage(SummaryChartLegend.builder()
               .text("Scheduler(" + scheduleServer + ")")
               .color(COLOR_PALETTE[counter])
               .link(null)
               .build());
            legends.addGcCount(SummaryChartLegend.builder()
               .text("Scheduler(" + scheduleServer + ")")
               .color(COLOR_PALETTE[counter])
               .link(null)
               .build());
            legends.addGcTime(SummaryChartLegend.builder()
               .text("Scheduler(" + scheduleServer + ")/(ms)")
               .color(COLOR_PALETTE[counter++])
               .link(null)
               .build());
         }
      }

      return legends.build();
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "monitoring/summary",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/em/monitoring/server/threads/{id}")
   public ThreadStackTrace getThreadInfo(@PathVariable("id") long id) {
      String stackTrace = serverService.getStackTrace(id);
      return ThreadStackTrace.builder().stackTrace(stackTrace).build();
   }

   /**
    * Generate the an image.
    */
   private Graphics2D generateImage(String imageId, String clusterNode, int width, int height,
                                    Integer timezoneOffset)
   {
      Object[][] data = null;
      String format = null;
      String title = null;
      Catalog catalog = Catalog.getCatalog();
      boolean clusterEnabled = "server_cluster".equals(SreeEnv.getProperty("server.type"));
      Set<String> clusterNodes = getServerClusterNodes();
      String[] scheduleServers = getScheduleServers();
      MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
      long max = 0L;
      long tzAdjustMs;

      if(timezoneOffset == null) {
         tzAdjustMs = 0L;
      }
      else {
         long serverOffsetMs = ZoneId.systemDefault().getRules().getOffset(Instant.now()).getTotalSeconds() * 1000L;
         long clientOffsetMs = -(long) timezoneOffset * 60_000L;
         tzAdjustMs = clientOffsetMs - serverOffsetMs;
      }

      if("memUsage".equals(imageId)) {
         max = memoryBean.getHeapMemoryUsage().getMax();

         if(clusterEnabled) {
            for(String node : clusterNodes) {
               Object[][] grid = createHistoryGrid(
                  node, serverService.getMemoryHistory(node),
                  h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.usedMemory() });

               if(data == null) {
                  data = grid;
               }
               else {
                  data = MonitorUtil.mergeGridData(data, grid);
               }

               max = Math.max(max, serverService.getMaxHeapSize(node));
            }
         }
         else {
            data = createHistoryGrid(
               null, serverService.getMemoryHistory(null),
               h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.usedMemory() });
         }

         for(String scheduleServer : scheduleServers) {
            if(scheduleClient.isReady(scheduleServer)) {
               Object[][] grid = createHistoryGrid(
                  "Scheduler(" + scheduleServer + ")",
                  schedulerMonitoringService.getMemoryHistory(scheduleServer),
                  h -> new Object[]{ new Time(h.timestamp() + tzAdjustMs), h.usedMemory() });
               data = MonitorUtil.mergeGridData(data, grid);
               max = Math.max(max, schedulerMonitoringService.getMaxHeapSize(scheduleServer));
            }
         }

         format = "million";
         title = catalog.getString("Memory Usage");
      }
      else if("cpuUsage".equals(imageId)) {
         if(clusterEnabled) {
            for(String node : clusterNodes) {
               Object[][] grid = createHistoryGrid(
                  node, serverService.getCpuHistory(node),
                  h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.cpuPercent() });

               if(data == null) {
                  data = grid;
               }
               else {
                  data = MonitorUtil.mergeGridData(data, grid);
               }
            }
         }
         else {
            data = createHistoryGrid(
               null, serverService.getCpuHistory(null),
               h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.cpuPercent() });
         }

         for(String scheduleServer : scheduleServers) {
            if(scheduleClient.isReady(scheduleServer)) {
               Object[][] grid = createHistoryGrid(
                  "Scheduler(" + scheduleServer + ")",
                  schedulerMonitoringService.getCpuHistory(scheduleServer),
                  h -> new Object[]{ new Time(h.timestamp() + tzAdjustMs), h.cpuPercent() });
               data = MonitorUtil.mergeGridData(data, grid);
            }
         }

         format = "percent";
         title = catalog.getString("CPU Usage");
         max = 1L;
      }
      else if("gcCount".equals(imageId)) {
         if(clusterEnabled) {
            for(String node : clusterNodes) {
               Object[][] grid = createHistoryGrid(
                  node, serverService.getGcHistory(node),
                  h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.collectionCount() });

               if(data == null) {
                  data = grid;
               }
               else {
                  data = MonitorUtil.mergeGridData(data, grid);
               }
            }
         }
         else {
            data = createHistoryGrid(
               null, serverService.getGcHistory(null),
               h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.collectionCount() });
         }

         for(String scheduleServer : scheduleServers) {
            if(scheduleClient.isReady(scheduleServer)) {
               Object[][] grid = createHistoryGrid(
                  "Scheduler(" + scheduleServer + ")",
                  schedulerMonitoringService.getGcHistory(scheduleServer),
                  h -> new Object[]{new Time(h.timestamp() + tzAdjustMs), h.collectionCount()});
               data = MonitorUtil.mergeGridData(data, grid);
            }
         }

         title = catalog.getString("GC Count");

         if(data != null) {
            for(int i = 1; i < data[0].length; i++) {
               final int index = i;
               long max0 = Arrays.stream(data)
                  .skip(1L)
                  .mapToLong(r -> safeMapToLong(r[index]))
                  .max()
                  .orElse(1L);

               max = Math.max(max, max0);
            }
         }
      }
      else if("gcTime".equals(imageId)) {
         if(clusterEnabled) {
            for(String node : clusterNodes) {
               Object[][] grid = createHistoryGrid(
                  node, serverService.getGcHistory(node),
                  h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.collectionTime() });

               if(data == null) {
                  data = grid;
               }
               else {
                  data = MonitorUtil.mergeGridData(data, grid);
               }
            }
         }
         else {
            data = createHistoryGrid(
               null, serverService.getGcHistory(null),
               h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.collectionTime() });
         }

         for(String scheduleServer : scheduleServers) {
            if(scheduleClient.isReady(scheduleServer)) {
               Object[][] grid = createHistoryGrid(
                  "Scheduler(" + scheduleServer + ")",
                  schedulerMonitoringService.getGcHistory(scheduleServer),
                  h -> new Object[]{new Time(h.timestamp() + tzAdjustMs), h.collectionTime()});
               data = MonitorUtil.mergeGridData(data, grid);
            }
         }

         title = catalog.getString("GC Time");

         for(int i = 1; i < (data != null ? data[0].length : 0); i++) {
            final int index = i;
            long max0 = Arrays.stream(data)
               .skip(1L)
               .mapToLong(r -> safeMapToLong(r[index]))
               .max()
               .orElse(1L);

            max = Math.max(max, max0);
         }
      }
      else if("offHeapMemory".equals(imageId)) {
         if(clusterEnabled) {
            for(String node : clusterNodes) {
               Object[][] grid = createHistoryGrid(
                  node, serverService.getOffHeapHistory(node),
                  h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.usedOffHeap() });

               if(data == null) {
                  data = grid;
               }
               else {
                  data = MonitorUtil.mergeGridData(data, grid);
               }

               max = Math.max(max, serverService.getMaxOffHeapSize(node));
            }
         }
         else {
            data = createHistoryGrid(
               null, serverService.getOffHeapHistory(null),
               h -> new Object[] { new Time(h.timestamp() + tzAdjustMs), h.usedOffHeap() });
            max = serverService.getMaxOffHeapSize(null);
         }

         for(String scheduleServer : scheduleServers) {
            if(scheduleClient.isReady(scheduleServer)) {
               Object[][] grid = createHistoryGrid(
                  "Scheduler(" + scheduleServer + ")",
                  schedulerMonitoringService.getOffHeapHistory(scheduleServer),
                  h -> new Object[]{ new Time(h.timestamp() + tzAdjustMs), h.usedOffHeap() });
               data = MonitorUtil.mergeGridData(data, grid);
               max = Math.max(max, schedulerMonitoringService.getMaxOffHeapSize(scheduleServer));
            }
         }

         format = "million";
         title = catalog.getString("Off-Heap Usage");
      }
      else if("memCache".equals(imageId)) {
         data = cacheService.getCacheHistory(clusterNode).stream()
            .map(s -> new Object[] { new Time(s.time() + tzAdjustMs).toString(),
                                     s.sheetMemoryCount(),
                                     s.dataMemoryCount() })
            .toArray(Object[][]::new);
         data = addTitleToChartData("cache", data);
         title = catalog.getString("Memory Cache Size");
         max = Arrays.stream(data)
            .skip(1L)
            .flatMapToInt(r -> IntStream.of(safeMapToInt(r[1]), safeMapToInt(r[2])))
            .max()
            .orElse(1);
      }
      else if("diskCache".equals(imageId)) {
         data = cacheService.getCacheHistory(clusterNode).stream()
            .map(s -> new Object[] { new Time(s.time() + tzAdjustMs).toString(),
                                     s.sheetDiskCount(),
                                     s.dataDiskCount() })
            .toArray(Object[][]::new);
         data = addTitleToChartData("cache", data);
         title = catalog.getString("Disk Cache Size");
         max = Arrays.stream(data)
            .skip(1L)
            .flatMapToInt(r -> IntStream.of(safeMapToInt(r[1]), safeMapToInt(r[2])))
            .max()
            .orElse(1);
      }
      else if("swapping".equals(imageId)) {
         data = cacheService.getCacheHistory(clusterNode).stream()
            .map(s -> new Object[] {
               new Time(s.time() + tzAdjustMs).toString(),
               s.sheetBytesRead() + s.dataBytesRead(),
               s.sheetBytesWritten() + s.dataBytesWritten()
            })
            .toArray(Object[][]::new);
         format = "million";
         data = addTitleToChartData("swapping", data);
         title = catalog.getString("Swapping Size");
         max = Arrays.stream(data)
            .skip(1L)
            .flatMapToLong(r -> LongStream.of(safeMapToLong(r[1]), safeMapToLong(r[2])))
            .max()
            .orElse(1L);
      }
      else if("execution".equals(imageId)) {
         return generateExecutionImage(clusterNode, width, height, tzAdjustMs);
      }

      if(isShowImage(data)) {
         return MonitorUtil.createMonitorImage(data, width, height, GraphTypes.CHART_LINE,
                                               format, title, max, customThemesManager);
      }

      return null;
   }

   private <T> Object[][] createHistoryGrid(String node, List<T> history,
                                            Function<T, Object[]> mapper)
   {
      Object[][] grid = new Object[history.size() + 1][];
      grid[0] = new Object[] {
         "Time", node == null ? cluster.getLocalMember() : node
      };

      for(int i = 0; i < history.size(); i++) {
         grid[i + 1] = mapper.apply(history.get(i));
      }

      return grid;
   }

   private Object[][] addTitleToChartData(String chartId, Object[][] dataArr) {
      Object[][] result = new Object[dataArr.length + 1][];
      Catalog catalog = Catalog.getCatalog();

      if("cache".equals(chartId)) {
         String time = catalog.getString("Time");
         String data = catalog.getString("Data");
         String pages = catalog.getString("Runtime Assets");
         result[0] = new String[] { time, pages, data };
      }
      else if("swapping".equals(chartId)){
         String time = catalog.getString("Time");
         String read = catalog.getString("Read");
         String written = catalog.getString("Written");
         result[0] =  new String[] { time, read, written };
      }

      System.arraycopy(dataArr, 0, result, 1, dataArr.length);

      return result;
   }

   /**
    * If the source data does not contains any useful datum, image will not be
    * shown.
    */
   private boolean isShowImage(Object[][] data) {
      return data != null && data.length >= 2 && data[0].length >= 2;
   }

   /**
    * Generate execution images.
    */
   private Graphics2D generateExecutionImage(String clusterNode, int width, int height,
                                              long tzAdjustMs)
   {
      Catalog catalog = Catalog.getCatalog();
      List<Time> timeline = new ArrayList<>();
      List<Object> headers = new ArrayList<>();
      List<Map<Time, Integer>> maps = new ArrayList<>();

      headers.add("Time");

      boolean isSchedulerNode = isSchedulerNode(clusterNode);

      List<ViewsheetHistory> vsExe = isSchedulerNode
         ? schedulerMonitoringService.getViewsheetHistory(clusterNode)
         : viewsheetService.getHistory(clusterNode);

      if(!vsExe.isEmpty()) {
         Map<Time, Integer> map = new HashMap<>();
         maps.add(map);
         headers.add("Viewsheets");

         for(ViewsheetHistory vs : vsExe) {
            Time time = new Time(vs.timestamp() + tzAdjustMs);
            timeline.add(time);
            map.put(time, vs.executingViewsheets());
         }
      }

      if(!isSchedulerNode) {
         List<QueryHistory> queryExe = queryService.getHistory(clusterNode);

         if(!queryExe.isEmpty()) {
            Map<Time, Integer> map = new HashMap<>();
            maps.add(map);
            headers.add("Queries");

            for(QueryHistory query : queryExe) {
               Time time = new Time(query.timestamp() + tzAdjustMs);
               timeline.add(time);
               map.put(time, query.queryCount());
            }
         }
      }

      return buildExecutionChart(timeline, headers, maps, width, height, catalog);
   }

   private Graphics2D buildExecutionChart(List<Time> timeline, List<Object> headers,
                                          List<Map<Time, Integer>> maps,
                                          int width, int height, Catalog catalog)
   {
      if(timeline.isEmpty()) {
         return null;
      }

      timeline.sort(Comparator.naturalOrder());

      Object[][] result = new Object[timeline.size() + 1][maps.size() + 1];
      result[0] = headers.toArray(new Object[0]);

      for(int i = 0; i < timeline.size(); i++) {
         List<Object> row = new ArrayList<>();
         Time time = timeline.get(i);
         row.add(time);

         for(Map<Time, Integer> map : maps) {
            Object count = map.get(time);
            row.add(count);
         }

         result[i + 1] = row.toArray();
      }

      return MonitorUtil.createMonitorImage(result, width, height,
                                            GraphTypes.CHART_LINE, null,
                                            catalog.getString("Execution Count"), 0,
                                            customThemesManager);
   }

   /**
    * Format the age.
    */
   private String formatAge(Long date) {
      long diff = date;
      long day = diff / (1000 * 60 * 60 * 24);
      long hour = (diff - day * 1000 * 60 * 60 * 24) / (1000 * 60 * 60);
      long min = (diff - day * 1000 * 60 * 60 * 24 - hour * 1000 * 60 * 60) / 60000;
      return day + "d " + hour + "h " + min + "m";
   }

   private static String getClusterFileName(String clusterNode, String prefix, String suffix) {
      if(clusterNode == null) {
         return prefix + suffix;
      }

      String node = clusterNode;
      int index = node.indexOf(':');

      if(index >= 0) {
         node = node.substring(0, index);
      }

      String fileName = String.format("%s-%s%s", prefix, node.replace('.', '_'), suffix);

      if(!Tool.isFilePathValid(fileName)) {
         fileName = "invalid";
      }

      return fileName;
   }

   private Set<String> getServerClusterNodes() {
      Set<String> clusterNodes = new ServerClusterClient().getConfiguredServers();
      Set<String> result = new HashSet<>();

      for(String node : clusterNodes) {
         String host = node;
         int index = node.indexOf(':');

         if(index >= 0) {
            host = host.substring(0, index);
         }

         result.add(host);
      }

      return result;
   }

   private long safeMapToLong(Object n) {
      return n instanceof Number ? ((Number) n).longValue() : 0L;
   }

   private int safeMapToInt(Object n) {
      return n == null ? 0 : (Integer) n;
   }

   private boolean isSchedulerNode(String clusterNode) {
      if(clusterNode == null) {
         return false;
      }

      for(String s : getScheduleServers()) {
         if(clusterNode.equals(s)) {
            return true;
         }
      }

      return false;
   }

   private String[] getScheduleServers() {
      String[] allScheduleServers = scheduleClient.getScheduleServers();

      if(scheduleCluster) {
         // In enterprise embedded mode, scheduler IPs overlap with server cluster node IPs,
         // so filter those out to avoid duplication. In community Docker setups where the
         // scheduler is a separate container, its IP differs from the server nodes and passes
         // through correctly.
         Set<String> serverNodes = getServerClusterNodes();
         return Arrays.stream(allScheduleServers)
            .filter(s -> !serverNodes.contains(s))
            .toArray(String[]::new);
      }

      return allScheduleServers;
   }

   private final ServerService serverService;
   private final MonitoringDataService monitoringDataService;
   private final CacheService cacheService;
   private final ViewsheetService viewsheetService;
   private final QueryService queryService;
   private final SchedulerMonitoringService schedulerMonitoringService;
   private final ServerClusterClient client;
   private final UsageHistoryService usageHistoryService;
   private final ClusterCacheUsageService clusterCacheUsageService;
   private final ExternalStorageService externalStorageService;
   private final FileSystemService fileSystemService;
   private final Cluster cluster;
   private final ScheduleClient scheduleClient;
   private final CustomThemesManager customThemesManager;
   private final SecurityEngine securityEngine;
   private final boolean scheduleCluster;
   private static final String[] COLOR_PALETTE = {
      "#5a9bd4", "#f15a60", "#7ac36a",
      "#737373", "#faa75b", "#9e67ab",
      "#ce7058", "#d77fb4", "#9368be",
      "#be90d4", "#95a5a6", "#dadfe1",
      "#19b5fe", "#c5eff7", "#869530",
      "#c8d96f", "#a88637", "#d2b267",
      "#019875", "#68c3a3",
      "#99CCFF", "#999933", "#CC9933",
      "#006666", "#993300", "#666666",
      "#663366", "#CCCCCC", "#669999",
      "#CCCC66", "#CC6600", "#9999FF",
      "#0066CC", "#FFCC00", "#009999",
      "#99CC33", "#FF9900", "#66CCCC",
      "#339966", "#CCCC33"};
   private static final Logger LOG = LoggerFactory.getLogger(ServerMonitoringController.class);
}
