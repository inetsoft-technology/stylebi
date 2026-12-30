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

import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.security.AuthenticationService;
import inetsoft.sree.security.OrganizationContextHolder;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.util.*;
import inetsoft.util.config.*;
import inetsoft.util.health.ClusterHealthService;
import inetsoft.util.health.ClusterHealthStatus;
import inetsoft.web.messaging.MessageContextHolder;
import org.apache.ignite.*;
import org.apache.ignite.binary.BinaryObject;
import org.apache.ignite.cache.*;
import org.apache.ignite.cache.affinity.Affinity;
import org.apache.ignite.cache.query.FieldsQueryCursor;
import org.apache.ignite.cache.query.SqlFieldsQuery;
import org.apache.ignite.cluster.*;
import org.apache.ignite.configuration.*;
import org.apache.ignite.events.*;
import org.apache.ignite.failure.StopNodeFailureHandler;
import org.apache.ignite.internal.NodeStoppingException;
import org.apache.ignite.lang.*;
import org.apache.ignite.logger.slf4j.Slf4jLogger;
import org.apache.ignite.services.*;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.internal.TcpDiscoveryNode;
import org.apache.ignite.spi.discovery.tcp.ipfinder.TcpDiscoveryIpFinder;
import org.apache.ignite.spi.discovery.tcp.ipfinder.multicast.TcpDiscoveryMulticastIpFinder;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.apache.ignite.ssl.SslContextFactory;
import org.apache.ignite.transactions.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.cache.Cache;
import javax.cache.expiry.ExpiryPolicy;
import java.io.*;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.function.*;
import java.util.stream.Collectors;

public final class IgniteCluster implements inetsoft.sree.internal.cluster.Cluster {
   /**
    * Creates a new instance of <tt>Cluster</tt>.
    */
   public IgniteCluster() {
      this(getStartupConfig(null));
   }

   /**
    * Gets the configuration that a production node starts with, refusing one that would start
    * without TLS when TLS is required.
    */
   static IgniteConfiguration getStartupConfig(Path workDir) {
      ClusterConfig clusterConfig = InetsoftConfig.getInstance().getCluster();
      checkTlsPolicy(clusterConfig);
      IgniteConfiguration config = getDefaultConfig(workDir);

      // the settings can be present but unusable (wrong password, bad PEM, unreadable file, key
      // store that cannot be written), which only shows when the SSL context factory is built
      if(!clusterConfig.isSingleNode() && !clusterConfig.isTlsDisabled() &&
         config.getSslContextFactory() == null)
      {
         throw new IllegalStateException(
            "Cluster mode requires TLS, but TLS could not be set up from the configured CA " +
            "settings; see the errors logged above. Check cluster.caKeyPassword, " +
            "cluster.caCertificate or cluster.caCertificateFile, cluster.caKey or " +
            "cluster.caKeyFile, and that the home directory is writable.");
      }

      return config;
   }

   /**
    * Checks that a node that is not in single node mode has the cluster TLS settings, or that TLS
    * has been turned off on purpose with {@code cluster.tlsDisabled}. Without TLS nothing
    * authenticates a node that joins the cluster.
    *
    * @throws IllegalStateException if TLS is required but not completely configured.
    */
   static void checkTlsPolicy(ClusterConfig clusterConfig) {
      if(clusterConfig.isSingleNode()) {
         return;
      }

      if(clusterConfig.isTlsDisabled()) {
         LOG.warn("Cluster TLS is turned off by cluster.tlsDisabled. Nothing authenticates the " +
                  "nodes that join the cluster: any node that can reach the discovery port " +
                  "can join it. If the CA settings are not complete, the thin-client port " +
                  "(10800 and up) is also unauthenticated, so anyone who can reach it can read " +
                  "cluster data and node attributes. Configure cluster.caCertificate, " +
                  "cluster.caKey and cluster.caKeyPassword and remove cluster.tlsDisabled to " +
                  "secure the cluster.");
         return;
      }

      List<String> missing = new ArrayList<>();

      if(clusterConfig.getCaCertificate() == null && clusterConfig.getCaCertificateFile() == null) {
         missing.add("cluster.caCertificate or cluster.caCertificateFile");
      }

      if(clusterConfig.getCaKey() == null && clusterConfig.getCaKeyFile() == null) {
         missing.add("cluster.caKey or cluster.caKeyFile");
      }

      if(clusterConfig.getCaKeyPassword() == null) {
         missing.add("cluster.caKeyPassword");
      }

      if(!missing.isEmpty()) {
         throw new IllegalStateException(
            "Cluster mode requires TLS, but these settings are missing: " +
            String.join(", ", missing) + ". Configure them, or set cluster.singleNode to true " +
            "for a single node, or set cluster.tlsDisabled to true to run the cluster without " +
            "TLS (any node that can reach the discovery port can then join).");
      }
   }

   IgniteCluster(IgniteConfiguration config) {
      this(config, -1L, -1L);
   }

   /**
    * @param islandCheckMillis   the interval of the minority island check, or a value
    *                            {@code <= 0} for the default.
    * @param islandConfirmMillis how long a larger cluster must keep answering before this node
    *                            reports itself as a minority island, or a value {@code <= 0} for
    *                            the default.
    */
   IgniteCluster(IgniteConfiguration config, long islandCheckMillis, long islandConfirmMillis) {
      System.out.format("Joining cluster on %s/24%n", Tool.getIP());

      if(!config.isClientMode()) {
         // lets the minority island check tell this deployment's clusters from others'
         String fingerprint = MinorityIslandDetector.getDeploymentFingerprint(
            config.getDiscoverySpi(), InetsoftConfig.getInstance().getCluster());

         if(fingerprint != null) {
            Map<String, Object> attributes = config.getUserAttributes() == null ?
               new HashMap<>() : new HashMap<>(config.getUserAttributes());
            attributes.put(MinorityIslandDetector.DEPLOYMENT_ATTR, fingerprint);
            config.setUserAttributes(attributes);
         }
      }

      boolean singleNode = InetsoftConfig.getInstance().getCluster().isSingleNode();

      if(singleNode) {
         // Bug #85232: a node of this install carries the install proof and only admits nodes that
         // carry it too; the secret is in the install home
         String home = ConfigurationContext.getContext().getHome();
         SingleNodeIsolation.apply(config, true, home);
      }

      Object proofAttr = config.getUserAttributes() == null ?
         null : config.getUserAttributes().get(SingleNodeIsolation.PROOF_ATTR);
      String singleNodeProof = singleNode && proofAttr instanceof String ?
         (String) proofAttr : null;

      ignite = createIgniteInstance(config);

      if(singleNodeProof != null) {
         checkSingleNodeMembers(ignite, singleNodeProof);
      }

      ignite.message().localListen(MESSAGE_TOPIC, new MessageDispatcher());
      ignite.message().localListen(AFFINITY_TOPIC, new AffinityCallProcessor());
      ignite.message().localListen(ServiceTaskExecutorImpl.RESULT_TOPIC, new ServiceTaskResultListener());
      ignite.events().localListen(new MembershipDispatcher(), EventType.EVT_NODE_JOINED,
                                  EventType.EVT_NODE_LEFT, EventType.EVT_NODE_FAILED);
      String localIp = ignite.cluster().localNode().attribute("local.ip.addr");
      InetAddress fileTransferAddress;

      try {
         // the only peers of a single node install are on this host
         fileTransferAddress = singleNode ?
            InetAddress.getLoopbackAddress() : InetAddress.getByName(localIp);
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to resolve local cluster IP: " + localIp, e);
      }

      // file transfers use TLS exactly when Ignite itself does, with the same factory
      javax.net.ssl.SSLContext fileTransferSsl = config.getSslContextFactory() == null ?
         null : config.getSslContextFactory().create();
      clusterFileTransfer = new ClusterFileTransfer(
         InetsoftConfig.getInstance().getCluster().getFileTransferPort(),
         fileTransferAddress, fileTransferSsl);
      messageExecutor = Executors.newFixedThreadPool(
         Runtime.getRuntime().availableProcessors(),
         r -> new GroupedThread(r, "IgniteMessages"));
      // Affinity requests run arbitrary service code (opening a viewsheet, loading table data,
      // executing a chart), which is dominated by locks and I/O rather than CPU, and which can
      // itself issue a nested affinity call. Sizing this pool to the CPU count meant a couple of
      // concurrent remote sheet operations could consume every thread, so a nested call blocked
      // on a response that only work queued behind it could produce. Allow the pool to grow well
      // past the CPU count and let idle threads retire.
      //
      // This pool also gets its own thread name. It previously shared "IgniteMessages" with the
      // message dispatch pool above, which made thread dumps ambiguous about which of the two
      // was actually stuck.
      affinityExecutor = new ThreadPoolExecutor(
         Runtime.getRuntime().availableProcessors(), getAffinityPoolMaxSize(),
         60L, TimeUnit.SECONDS, new SynchronousQueue<>(),
         r -> new GroupedThread(r, "IgniteAffinity"));
      listenerExecutor = Executors.newSingleThreadExecutor(
         r -> new GroupedThread(r, "IgniteMapEvents"));
      clientMessageSender = new ClientMessageSender(
         ignite, MESSAGE_TOPIC, config.getClientFailureDetectionTimeout());

      if(!config.isClientMode()) {
         try {
            checkCacheModeConsistency();
         }
         catch(RuntimeException e) {
            // the node already joined discovery and opened the file transfer socket above;
            // reuse the full close() so nothing (Ignite instance, socket, executors) is left
            // running instead of lingering as a zombie member of the cluster it just failed to
            // validate against.
            close();
            throw e;
         }

         initLockTimer();
         ignite.getOrCreateCache(getCacheConfiguration(RW_MAP_NAME));
         islandDetector =
            new MinorityIslandDetector(ignite, islandCheckMillis, islandConfirmMillis);
         islandDetector.start();

         Long stuckExchangeHaltMinutes =
            InetsoftConfig.getInstance().getCluster().getStuckExchangeHaltMinutes();

         if(stuckExchangeHaltMinutes != null && stuckExchangeHaltMinutes > 0) {
            healthWatchdog = new ClusterHealthWatchdog(ignite, this::sampleHealthStatus,
               () -> getMinorityIslandMessage() != null, -1L,
               TimeUnit.MINUTES.toMillis(stuckExchangeHaltMinutes));
            healthWatchdog.start();
         }
         else {
            healthWatchdog = null;
         }
      }
      else {
         islandDetector = null;
         healthWatchdog = null;
      }

      if("reportServer".equals(System.getProperty("inetsoft.cluster.node.type"))) {
         setLocalNodeProperty("reportServer", "true");
      }

      registerSpringProxyPartitionedCache(WorksheetEngine.CACHE_NAME);
   }

   /**
    * Samples the current cluster health status for {@link #healthWatchdog} (Bug #78141).
    * <p>
    * Looks the Spring-managed {@link ClusterHealthService} singleton up lazily, on the watchdog's
    * own thread, instead of resolving it once in the constructor: this constructor runs inside
    * the {@code Cluster} bean's own {@code @Bean} factory method
    * ({@code EngineConfiguration.cluster(InetsoftConfig)}), so the {@code Cluster} bean is not
    * registered yet, and {@code ClusterHealthService}'s {@code @Autowired} constructor needs a
    * {@code Cluster} — resolving it here would be a circular bean dependency. {@link #start} only
    * schedules the watchdog's first tick after its sampling interval, well after this constructor
    * (and the {@code @Bean} method it runs inside) has returned, so by the time this method is
    * actually invoked the {@code Cluster} bean is safely registered. If the application context
    * is not yet set at all, {@link ConfigurationContext#getSpringBean} throws
    * {@link ShutdownException}, which {@link ClusterHealthWatchdog#check()} already treats as an
    * inconclusive tick that neither starts nor clears the not-ready timer — so a lookup this early
    * cannot be mistaken for a genuinely stuck exchange.
    */
   private ClusterHealthStatus sampleHealthStatus() {
      return ConfigurationContext.getContext().getSpringBean(ClusterHealthService.class).getStatus();
   }

   public static IgniteConfiguration getDefaultConfig(Path workDir) {
      ClusterConfig clusterConfig = InetsoftConfig.getInstance().getCluster();

      if(clusterConfig.isSingleNode()) {
         SingleNodeIsolation.validateConfig(
            clusterConfig, InetsoftConfig.getInstance().getCloudRunner() != null);
      }

      IgniteConfiguration config = new IgniteConfiguration();
      DataStorageConfiguration storageCfg = new DataStorageConfiguration();
      DataRegionConfiguration defaultRegion = storageCfg.getDefaultDataRegionConfiguration();
      defaultRegion.setPersistenceEnabled(false);
      config.setDataStorageConfiguration(storageCfg);

      config.setMetricsLogFrequency(0);
      config.setPeerClassLoadingEnabled(true);
      config.setGridLogger(new Slf4jLogger());

      if("true".equals(System.getProperty("inetsoftStorageInitializing"))) {
         config.setFailureHandler(new StopNodeFailureHandler());
      }

      Long failureDetectionTimeout = clusterConfig.getFailureDetectionTimeout();

      if(failureDetectionTimeout != null && failureDetectionTimeout > 0) {
         config.setFailureDetectionTimeout(failureDetectionTimeout);
      }
      else if(failureDetectionTimeout != null) {
         LOG.warn("Ignoring non-positive cluster.failureDetectionTimeout: {}, using the Ignite " +
                  "default of {} ms", failureDetectionTimeout,
                  IgniteConfiguration.DFLT_FAILURE_DETECTION_TIMEOUT);
      }

      // atomic data structures like distributed long
      AtomicConfiguration atomicConfiguration = new AtomicConfiguration();
      atomicConfiguration.setBackups(getDefaultBackupCount());
      atomicConfiguration.setCacheMode(getDefaultCacheMode());
      config.setAtomicConfiguration(atomicConfiguration);

      boolean clientMode = clusterConfig.isClientMode();
      config.setClientMode(clientMode);
      // Bug #85236: node attributes are sent to every peer and thin client, so they must not
      // hold the environment variables and system properties
      config.setIncludeProperties(new String[0]);
      // the binary REST protocol is not used
      config.setConnectorConfiguration(null);

      if(workDir == null) {
         String workDirProp = System.getProperty("inetsoftClusterDir");

         if(workDirProp == null) {
            workDirProp = ConfigurationContext.getContext().getHome();
            workDir = Paths.get(workDirProp).resolve("cluster").toAbsolutePath();
         }
         else {
            workDir = Paths.get(workDirProp).toAbsolutePath();
         }
      }

      config.setWorkDirectory(workDir.toString());
      SslContextFactory sslContextFactory = createSslContextFactory(clusterConfig);

      if(clientMode) {
         TcpDiscoverySpi discoverySpi = new TcpDiscoverySpi();
         config.setDiscoverySpi(discoverySpi);

         if(clusterConfig.getIpFinder() != null) {
            discoverySpi.setIpFinder(getIpFinder(clusterConfig.getIpFinder().getType()));
         }
         else if(clusterConfig.isMulticastEnabled()) {
            TcpDiscoveryMulticastIpFinder ipFinder = new TcpDiscoveryMulticastIpFinder();
            ipFinder.setMulticastGroup(clusterConfig.getMulticastAddress());
            ipFinder.setMulticastPort(clusterConfig.getMulticastPort());
            discoverySpi.setIpFinder(ipFinder);
         }
         else if(clusterConfig.isTcpEnabled()) {
            TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
            ipFinder.setAddresses(clusterConfig.getTcpMembers() == null ?
                                     Collections.emptyList() :
                                     Arrays.asList(clusterConfig.getTcpMembers()));
            discoverySpi.setIpFinder(ipFinder);
         }

         if(sslContextFactory != null) {
            // a client node joins the discovery ring and talks to the servers, so it needs the
            // node certificate on its own Ignite configuration like a server node does
            config.setSslContextFactory(sslContextFactory);
         }

         TcpCommunicationSpi communicationSpi = new TcpCommunicationSpi();
         communicationSpi.setForceClientToServerConnections(true);
         config.setCommunicationSpi(communicationSpi);
         // no thin client connects to a client node
         config.setClientConnectorConfiguration(null);
         // member names are built from this, and system properties are not node attributes
         Map<String, Object> attributes = new HashMap<>();
         attributes.put("local.ip.addr", Tool.getIP());
         config.setUserAttributes(attributes);
      }
      else {
         int[] includedEvents = new int[]{
            EventType.EVT_CACHE_OBJECT_PUT,
            EventType.EVT_CACHE_OBJECT_REMOVED,
            EventType.EVT_CACHE_OBJECT_EXPIRED,
            EventType.EVT_CACHE_ENTRY_EVICTED,
            EventType.EVT_CACHE_REBALANCE_STOPPED,
            EventType.EVT_NODE_JOINED,
            EventType.EVT_NODE_LEFT,
            // Ignite fires EVT_NODE_LEFT only for a graceful stop. A pod that is OOMKilled,
            // killed with SIGKILL, segmented, or partitioned away fires EVT_NODE_FAILED instead,
            // which is the common case during an AKS rolling update or a crash.
            EventType.EVT_NODE_FAILED
         };

         config.setIncludeEventTypes(includedEvents);

         setLocalNodeAttributes(config);

         String localIP = Tool.getIP();
         // single-node mode listens on loopback only, where there is nothing to resolve
         AddressResolver addressResolver =
            clusterConfig.isSingleNode() ? null : getAddressResolver(localIP, clusterConfig);
         config.setAddressResolver(addressResolver);

         TcpDiscoverySpi discoverySpi = new TcpDiscoverySpi();
         discoverySpi.setAddressResolver(addressResolver);
         discoverySpi.setLocalAddress(localIP);
         discoverySpi.setLocalPort(clusterConfig.getPortNumber());
         discoverySpi.setLocalPortRange(100);
         config.setDiscoverySpi(discoverySpi);

         TcpCommunicationSpi tcpCommunicationSpi = new TcpCommunicationSpi();
         tcpCommunicationSpi.setAddressResolver(addressResolver);
         // the address of a communication SPI cannot be changed once it is set
         tcpCommunicationSpi.setLocalAddress(
            clusterConfig.isSingleNode() ? SINGLE_NODE_HOST : localIP);

         if(clusterConfig.getOutboundPortNumber() != 0) {
            tcpCommunicationSpi.setLocalPort(clusterConfig.getOutboundPortNumber());
         }

         config.setCommunicationSpi(tcpCommunicationSpi);

         if(isK8sDiscovery(clusterConfig)) {
            discoverySpi.setIpFinder(getIpFinder("kubernetes"));
         }
         else {
            if(clusterConfig.getIpFinder() != null) {
               discoverySpi.setIpFinder(getIpFinder(clusterConfig.getIpFinder().getType()));
            }
            else if(clusterConfig.isSingleNode()) {
               configureSingleNode(config);
            }
            else if(clusterConfig.isMulticastEnabled()) {
               TcpDiscoveryMulticastIpFinder ipFinder = new TcpDiscoveryMulticastIpFinder();
               ipFinder.setMulticastGroup(clusterConfig.getMulticastAddress());
               ipFinder.setMulticastPort(clusterConfig.getMulticastPort());
               discoverySpi.setIpFinder(ipFinder);
            }
            else if(clusterConfig.isTcpEnabled()) {
               TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
               ipFinder.setAddresses(clusterConfig.getTcpMembers() == null ?
                                        Collections.emptyList() :
                                        Arrays.asList(clusterConfig.getTcpMembers()));
               discoverySpi.setIpFinder(ipFinder);
            }
         }

         if(sslContextFactory != null) {
            config.setSslContextFactory(sslContextFactory);

            // the thin-client connector does not follow the node's TLS settings by itself
            if(!clusterConfig.isSingleNode()) {
               config.setClientConnectorConfiguration(new ClientConnectorConfiguration()
                  .setSslEnabled(true)
                  .setUseIgniteSslContextFactory(true)
                  .setSslClientAuth(true));
            }
         }

//         config.setMetricExporterSpi(new LogExporterSpi());
      }

      ExecutorConfiguration[] executePools = new ExecutorConfiguration[IGNITE_EXECUTE_POOL_COUNT];

      for(int i = 0; i < IGNITE_EXECUTE_POOL_COUNT; i++) {
         executePools[i] = new ExecutorConfiguration();
         executePools[i].setName(getIgniteExecutePoolName(i));
      }

      config.setExecutorConfiguration(executePools);
      // a server runs the lock and atomic jobs of the client nodes on these
      ClientDataStructures.addExecutors(config);
      IgniteUtils.configBinaryTypes(config);

      return config;
   }

   static boolean isK8sDiscovery(ClusterConfig clusterConfig) {
      return clusterConfig.getK8s() != null &&
         clusterConfig.getK8s().getLabelName() != null &&
         !clusterConfig.getK8s().getLabelName().isEmpty() &&
         clusterConfig.getK8s().getLabelValue() != null &&
         !clusterConfig.getK8s().getLabelValue().isEmpty();
   }

   /**
    * Binds the node to the loopback address (Bug #85232). Nothing outside the host can reach the
    * discovery or communication port, and the thin-client and binary REST connectors, which
    * would hand the node attributes (the install proof) to any local process, are off. The members
    * are the loopback range, whatever {@code cluster.tcpMembers} lists (it is validated to hold
    * only loopback addresses). {@code cluster.portNumber} has always been ignored in this mode.
    */
   private static void configureSingleNode(IgniteConfiguration config) {
      TcpDiscoverySpi discoverySpi = new TcpDiscoverySpi();
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(Collections.singletonList(
         SINGLE_NODE_HOST + ":" + SINGLE_NODE_PORT + ".." +
         (SINGLE_NODE_PORT + SINGLE_NODE_PORT_RANGE)));
      discoverySpi.setIpFinder(ipFinder);
      discoverySpi.setLocalAddress(SINGLE_NODE_HOST);
      discoverySpi.setLocalPort(SINGLE_NODE_PORT);
      discoverySpi.setLocalPortRange(SINGLE_NODE_PORT_RANGE);
      config.setDiscoverySpi(discoverySpi);

      config.setLocalHost(SINGLE_NODE_HOST);
      config.setClientConnectorConfiguration(null);
      config.setConnectorConfiguration(null);
   }

   /**
    * Stops this node if a member of the topology does not carry the install proof. A coordinator
    * that predates the join check admits such a node. This detects the case and does not prevent
    * it: the topology has already exchanged data with the member when this runs.
    */
   private void checkSingleNodeMembers(Ignite ignite, String proof) {
      ClusterNode member = SingleNodeIsolation.findMemberWithoutProof(
         ignite.cluster().forRemotes().nodes(), proof);

      if(member != null) {
         LOG.error("Node {} {} in the cluster does not carry the single-node credential of " +
                   "this install, stopping this node", member.id(), member.addresses());

         try {
            ignite.close();
         }
         catch(Exception e) {
            LOG.warn("Failed to stop the node after the single-node check failed", e);
         }

         throw new IllegalStateException(SingleNodeIsolation.refusalMessage());
      }
   }

   private static String getIgniteExecutePoolName(int level) {
      return IGNITE_EXECUTE_POOL + level;
   }

   private static TcpDiscoveryIpFinder getIpFinder(String type) {
      LOG.warn("get TcpDiscoveryIpFinder finder with: {}", type);

      if(type == null) {
         return null;
      }

      try {
         for(DiscoveryFinderFactory factory : ServiceLoader.load(DiscoveryFinderFactory.class)) {
            if(type.equals(factory.getName())) {
               return factory.create(InetsoftConfig.getInstance().getCluster());
            }
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to get the DiscoveryFinderFactory", ex);
      }

      LOG.error("Failed to get the DiscoveryFinderFactory with type: {}", type);
      return null;
   }

   private static SslContextFactory createSslContextFactory(ClusterConfig clusterConfig) {
      SSLCertificateHelper helper = PasswordEncryption.newInstance().getSSLCertificateHelper();
      PrivateKey privateKey = getCAPrivateKey(clusterConfig, helper);
      X509Certificate certificate = getCACertificate(clusterConfig, helper);

      File keyStoreFile = new File(ConfigurationContext.getContext().getHome(), "node.jks")
         .getAbsoluteFile();
      File trustStoreFile = new File(ConfigurationContext.getContext().getHome(), "trust.jks")
         .getAbsoluteFile();

      if(privateKey != null && certificate != null &&
         (!isKeyStore(keyStoreFile) || !isKeyStore(trustStoreFile)))
      {
         char[] password = clusterConfig.getCaKeyPassword().toCharArray();
         SSLCertificateHelper.CertificateAndKey nodeCertificate = null;

         try {
            nodeCertificate =
               helper.generateCertificate(certificate, privateKey, helper.getChildDN(certificate, Tool.getIP()), password);
         }
         catch(Exception e) {
            LOG.error("Failed to generate node SSL certificate", e);
         }

         if(nodeCertificate != null) {
            try {
               helper.saveKeyStore(
                  keyStoreFile.getAbsolutePath(), nodeCertificate.certificate(),
                  nodeCertificate.privateKey(), certificate, password);
            }
            catch(Exception e) {
               LOG.error("Failed to save node key store", e);
               deletePartialStore(keyStoreFile);
            }

            try {
               helper.saveKeyStore(trustStoreFile.getAbsolutePath(), certificate, password);
            }
            catch(Exception e) {
               LOG.error("Failed to save trust store", e);
               deletePartialStore(trustStoreFile);
            }
         }
      }

      if(privateKey != null && certificate != null &&
         isKeyStore(keyStoreFile) && isKeyStore(trustStoreFile))
      {
         SslContextFactory factory = new SslContextFactory();
         char[] password = clusterConfig.getCaKeyPassword().toCharArray();
         factory.setKeyStoreFilePath(keyStoreFile.getAbsolutePath());
         factory.setKeyStoreFilePath(keyStoreFile.getAbsolutePath());
         factory.setKeyStorePassword(password);
         factory.setTrustStoreFilePath(trustStoreFile.getAbsolutePath());
         factory.setTrustStorePassword(password);
         return factory;
      }

      return null;
   }

   /**
    * An empty file is left behind by a failed save and is not a key store.
    */
   private static boolean isKeyStore(File file) {
      return file.isFile() && file.length() > 0;
   }

   /**
    * Deletes a key store that could not be written completely, so that it is not taken for a
    * usable one now or on the next start.
    */
   private static void deletePartialStore(File file) {
      if(file.isFile() && !file.delete()) {
         LOG.error("Failed to delete the incomplete key store {}", file);
      }
   }

   private static PrivateKey getCAPrivateKey(ClusterConfig clusterConfig,
                                             SSLCertificateHelper helper)
   {
      if(clusterConfig.getCaKeyPassword() != null) {
         char[] password = clusterConfig.getCaKeyPassword().toCharArray();

         try {
            if(clusterConfig.getCaKey() != null) {
               return helper.loadPrivateKeyPEM(clusterConfig.getCaKey(), password);
            }
            else if(clusterConfig.getCaKeyFile() != null) {
               return helper.loadPrivateKeyFile(clusterConfig.getCaKeyFile(), password);
            }
         }
         catch(Exception e) {
            LOG.error("Failed to load CA private key", e);
         }
      }

      return null;
   }

   private static X509Certificate getCACertificate(ClusterConfig clusterConfig,
                                                   SSLCertificateHelper helper)
   {
      try {
         if(clusterConfig.getCaCertificate() != null) {
            return helper.loadCertificatePEM(clusterConfig.getCaCertificate());
         }
         else if(clusterConfig.getCaCertificateFile() != null) {
            return helper.loadCertificateFile(clusterConfig.getCaCertificateFile());
         }
      }
      catch(Exception e) {
         LOG.error("Failed to load CA certificate", e);
      }

      return null;
   }

   private static AddressResolver getAddressResolver(String localIP, ClusterConfig clusterConfig) {
      String hostIp = System.getProperty("inetsoft.host.ip");

      if(Tool.isEmptyString(hostIp)) {
         return null;
      }

      String hostPort = System.getProperty("inetsoft.host.port");
      String hostOutboundPort = System.getProperty("inetsoft.host.outbound.port");

      Map<String, String> map = new HashMap<>();
      map.put(localIP, hostIp);

      if(!Tool.isEmptyString(hostPort)) {
         map.put(localIP + ":" + clusterConfig.getPortNumber(), hostIp + ":" + hostPort);
      }

      if(!Tool.isEmptyString(hostOutboundPort)) {
         int localOutboundPort = clusterConfig.getOutboundPortNumber();

         if(localOutboundPort == 0) {
            localOutboundPort = TcpCommunicationSpi.DFLT_PORT;
         }

         map.put(localIP + ":" + localOutboundPort, hostIp + ":" + hostOutboundPort);
      }

      AddressResolver addressResolver = null;

      try {
         addressResolver = new BasicAddressResolver(map);
      }
      catch(UnknownHostException e) {
         LOG.error("Failed to create an address resolver", e);
      }

      return addressResolver;
   }

   private static <K, V> CacheConfiguration<K, V> getCacheConfiguration(String name) {
      return getCacheConfiguration(name, getDefaultCacheMode(), getDefaultBackupCount());
   }

   @Override
   public void registerSpringProxyPartitionedCache(String cacheName) {
      SPRING_PROXY_PARTITIONED_CACHES.add(cacheName);
   }

   private static boolean isSpringProxyPartitionedCache(String cacheName) {
      return SPRING_PROXY_PARTITIONED_CACHES.contains(cacheName);
   }

   private static <K, V> CacheConfiguration<K, V> getCacheConfiguration(
      String name, CacheMode mode, int backupCount)
   {

      CacheConfiguration<K, V> cacheConfiguration = new CacheConfiguration<>(name);
      cacheConfiguration.setBackups(backupCount);
      cacheConfiguration.setCacheMode(mode);
      cacheConfiguration.setAtomicityMode(CacheAtomicityMode.TRANSACTIONAL);
      cacheConfiguration.setRebalanceMode(CacheRebalanceMode.SYNC);
      cacheConfiguration.setWriteSynchronizationMode(CacheWriteSynchronizationMode.FULL_SYNC);

      if(isSpringProxyPartitionedCache(name)) {
         cacheConfiguration.setGroupName("inetsoft-cache-spring-proxy-" + mode.toString().toLowerCase());
         cacheConfiguration.setNodeFilter(SPRING_PROXY_NODE_FILTER);
      }
      else {
         cacheConfiguration.setGroupName("inetsoft-cache-" + mode.toString().toLowerCase());
      }

      return cacheConfiguration;
   }

   private static int getDefaultBackupCount() {
      ClusterConfig config = InetsoftConfig.getInstance().getCluster();
      int backupCount = DEFAULT_BACKUP_COUNT;

      if(config.getMinNodes() > DEFAULT_BACKUP_COUNT) {
         backupCount = (config.getMinNodes() / 2) + 1;
      }

      return backupCount;
   }

   private static CacheMode getDefaultCacheMode() {
      ClusterConfig config = InetsoftConfig.getInstance().getCluster();
      return config.getMinNodes() > DEFAULT_BACKUP_COUNT ?
         CacheMode.PARTITIONED : CacheMode.REPLICATED;
   }

   /**
    * Fails fast if this node's minReplicas-derived cache mode or backup count disagrees with the
    * cluster it just joined, rather than letting a later cache, queue or set creation throw a
    * cache mode or backups mismatch exception. This can happen if minReplicas is changed and
    * applied as a rolling update instead of restarting the entire cluster, since both values are
    * decided locally by each node at startup and are never renegotiated once the cluster is
    * running.
    * <p>
    * The backup count is compared with the oldest server node only. That node is the established
    * member, while any other one may be a mismatched node that has joined discovery and has not
    * failed this check yet. A node that does not publish a backup count (an older version) is
    * not compared.
    */
   private void checkCacheModeConsistency() {
      CacheMode localCacheMode = getDefaultCacheMode();
      UUID localNodeId = ignite.cluster().localNode().id();

      for(ClusterNode node : ignite.cluster().forServers().nodes()) {
         if(node.id().equals(localNodeId)) {
            continue;
         }

         String remoteCacheMode = node.attribute(CACHE_MODE_ATTR);

         if(remoteCacheMode != null && !remoteCacheMode.equals(localCacheMode.name())) {
            throw createClusterMismatchException(
               "cache mode", localCacheMode, node, remoteCacheMode);
         }
      }

      int localBackupCount = getDefaultBackupCount();
      ClusterNode oldest = ignite.cluster().forServers().forOldest().node();
      Integer remoteBackupCount = oldest.attribute(BACKUP_COUNT_ATTR);

      if(remoteBackupCount != null && remoteBackupCount != localBackupCount) {
         throw createClusterMismatchException(
            "backup count", localBackupCount, oldest, remoteBackupCount);
      }
   }

   private IllegalStateException createClusterMismatchException(String setting, Object localValue,
                                                                ClusterNode node,
                                                                Object remoteValue)
   {
      return new IllegalStateException(
         "This node computed Ignite " + setting + " " + localValue + " from the configured " +
         "minReplicas, but node " + getNodeName(node) + " in the cluster is already running " +
         "with " + setting + " " + remoteValue + ". minReplicas was changed across a threshold " +
         "that alters the cluster cache mode or backup count; applying that change requires " +
         "restarting every node in the cluster, not a rolling update.");
   }

   private void initLockTimer() {
      timer.schedule(new TimerTask() {
         @Override
         public void run() {
            final long currentTime = System.currentTimeMillis();

            for(Map.Entry<String, LockInfo> entry : lockInfos.entrySet()) {
               final long lockDuration = currentTime - entry.getValue().lockTime;

               if(lockDuration > MIN_LOCK_DURATION_MILLIS) {
                  LOG.warn("Key {} has been locked for {} minutes. {}", entry.getKey(),
                           Duration.ofMillis(lockDuration).toMinutes(), entry.getValue());
               }
            }
         }
      }, MIN_LOCK_DURATION_MILLIS, MIN_LOCK_DURATION_MILLIS);
   }

   @Override
   public String getId() {
      return ignite.cluster().id().toString();
   }

   @Override
   public void refreshConfig(boolean start) {
      // can't be changed at runtime
   }

   private static void setLocalNodeAttributes(IgniteConfiguration config) {
      Map<String, Object> attrMap = new HashMap<>();
      attrMap.put("scheduler", "true".equals(System.getProperty("ScheduleServer")));
      attrMap.put("cloudRunner", System.getProperty("ScheduleTaskRunner") != null);
      attrMap.put("local.ip.addr", Tool.getIP());
      attrMap.put("inetsoft.host.ip", System.getProperty("inetsoft.host.ip"));
      attrMap.put("inetsoft.host.port", System.getProperty("inetsoft.host.port"));
      attrMap.put("inetsoft.host.outbound.port", System.getProperty("inetsoft.host.outbound.port"));
      attrMap.put(CACHE_MODE_ATTR, getDefaultCacheMode().name());
      attrMap.put(BACKUP_COUNT_ATTR, getDefaultBackupCount());
      attrMap.put(START_TIME_ATTR, System.currentTimeMillis());
      config.setUserAttributes(attrMap);
   }

   @Override
   public String getLocalMember() {
      return getNodeName(ignite.cluster().localNode());
   }

   /**
    * Gets the name of the specified member node.
    *
    * @param node the node.
    *
    * @return the node name.
    */
   private String getNodeName(ClusterNode node) {
      int port = 0;

      if(node instanceof TcpDiscoveryNode) {
         port = ((TcpDiscoveryNode) node).discoveryPort();
      }

      String host = node.attribute("local.ip.addr");
      return host + ":" + port;
   }

   @Override
   public Set<String> getClusterNodes(boolean includeClients) {
      return ignite.cluster().nodes().stream()
         .filter(n -> includeClients || !n.isClient())
         .map(this::getNodeName)
         .collect(Collectors.toSet());
   }

   @Override
   public String getLocalNodeId() {
      return ignite.cluster().localNode().id().toString();
   }

   @Override
   public Set<String> getClusterNodeIds() {
      return ignite.cluster().nodes().stream()
         .map(n -> n.id().toString())
         .collect(Collectors.toSet());
   }

   @Override
   public Set<String> getServerClusterNodes() {
      return ignite.cluster()
         .forPredicate((node) -> !Boolean.TRUE.equals(node.attribute("scheduler")))
         .nodes()
         .stream()
         .map(this::getNodeName)
         .collect(Collectors.toSet());
   }

   @Override
   public boolean isClusterReady() {
      try {
         org.apache.ignite.IgniteCluster cluster = ignite.cluster();

         // Check if cluster is active
         if(cluster.state() != ClusterState.ACTIVE) {
            LOG.debug("Cluster is not active, state: {}", cluster.state());
            return false;
         }

         // Check if we have server nodes
         if(cluster.forServers().nodes().isEmpty()) {
            LOG.debug("No server nodes in cluster");
            return false;
         }

         // Try to get affinity for the RW_MAP cache to verify partition exchange is complete
         // This will fail with NPE if topology version is not ready
         try {
            IgniteCache<Object, Object> cache = ignite.cache(RW_MAP_NAME);

            if(cache != null) {
               ignite.affinity(RW_MAP_NAME).partition(0);
            }
         }
         catch(NullPointerException e) {
            // AffinityTopologyVersion is null - partition exchange not complete
            LOG.debug("Partition exchange not complete: {}", e.getMessage());
            return false;
         }
         catch(Exception e) {
            // Other errors during affinity check
            LOG.debug("Error checking affinity: {}", e.getMessage());
            return false;
         }

         return true;
      }
      catch(Exception e) {
         LOG.debug("Error checking cluster readiness: {}", e.getMessage());
         return false;
      }
   }

   @Override
   public String getMinorityIslandMessage() {
      return islandDetector == null ? null : islandDetector.getMinorityMessage();
   }

   @Override
   public ClusterTlsStatus getTlsStatus() {
      // the configuration that Ignite was started with, not ClusterConfig
      return getTlsStatus(ignite.configuration());
   }

   /**
    * Gets the TLS status of a node that runs with a configuration.
    */
   static ClusterTlsStatus getTlsStatus(IgniteConfiguration config) {
      Map<String, ?> attributes = config.getUserAttributes();

      // a single node can also have an SSL context factory, but it has no peers on other hosts
      if(attributes != null && attributes.containsKey(SingleNodeIsolation.PROOF_ATTR)) {
         return ClusterTlsStatus.NOT_APPLICABLE;
      }

      return config.getSslContextFactory() == null ?
         ClusterTlsStatus.DISABLED : ClusterTlsStatus.ENABLED;
   }

   @Override
   public void debug() {
      for(ClusterNode node : ignite.cluster().nodes()) {
         System.err.println(node);

         for(Map.Entry<String, Object> entry : node.attributes().entrySet()) {
            System.err.println("\t" + entry.getKey() + "=" + entry.getValue());
         }
      }

      printServiceInfo();
   }

   private void printServiceInfo() {
      Collection<ServiceDescriptor> services = ignite.services().serviceDescriptors();
      LinkedHashMap<String, String> serviceMap = new LinkedHashMap<>();

      for(ServiceDescriptor service : services) {
         String nodeIds = service.topologySnapshot().keySet().stream()
            .map((id) -> getNodeName(ignite.cluster().node(id)))
            .collect(Collectors.joining(", "));
         serviceMap.put(service.name(), nodeIds);
      }

      System.err.println("Ignite Services");

      for(String serviceId : serviceMap.keySet()) {
         System.err.println(serviceId + ": " + serviceMap.get(serviceId));
      }
   }

   @Override
   public String getClusterNodeHost(String server) {
      int index = server.lastIndexOf(':');
      return index < 0 ? server : server.substring(0, index);
   }

   @Override
   public String getByName(String server) {
      for(ClusterNode node : ignite.cluster().nodes()) {
         if(Objects.equals(getNodeName(node), server)) {
            return node.hostNames().stream().findFirst().orElse(null);
         }
      }

      return null;
   }

   @Override
   @SuppressWarnings("unchecked")
   public <T> T getClusterNodeProperty(String server, String name) {
      T value = null;

      for(ClusterNode node : ignite.cluster().nodes()) {
         if(getNodeName(node).equals(server)) {
            value = (T) node.attributes().get(name);
            break;
         }
      }

      if(value == null) {
         value = (T) getNodePropertyMap().get(getNodePropertyKey(server, name));
      }

      return value;
   }

   @Override
   @SuppressWarnings("unchecked")
   public <T> T getLocalNodeProperty(String name) {
      T value = (T) ignite.cluster().localNode().attributes().get(name);

      if(value == null) {
         value = (T) getNodePropertyMap().get(getNodePropertyKey(getLocalMember(), name));
      }

      return value;
   }

   @Override
   public void setLocalNodeProperty(String name, Object value) {
      getNodePropertyMap().put(getLocalMember() + ":" + name, value);
   }

   @Override
   public void clearLocalNodeProperty(String name) {
      getNodePropertyMap().remove(getLocalMember() + ":" + name);
   }

   private Map<String, Object> getNodePropertyMap() {
      return getMap(getClass().getName() + ".nodeProperties");
   }

   private String getNodePropertyKey(String node, String key) {
      return node + ":" + key;
   }

   @Override
   public boolean isMaster() {
      ClusterNode self = ignite.cluster().localNode();
      return self.equals(ignite.cluster().nodes().iterator().next());
   }

   @Override
   public String getKeyOwner(String key) {
      return null;
   }

   @Override
   public Lock getLock(String name) {
      if(isClientNode()) {
         return new DistributedLockProxy(name, ClientDataStructures.getLock(ignite, name));
      }

      return new DistributedLockProxy(name, ignite.reentrantLock(name, true, false, true));
   }

   /**
    * Checks if this is a client node (a cloud-runner task container). A client node must not
    * create or obtain an Ignite lock, atomic or queue: that registers one of Ignite's internal
    * continuous queries on every server, and after the client is killed every lock change or
    * queue update on a server waits for it until it is dropped (bug #78451). Its locks, atomics
    * and queues are kept on a server by {@link ClientDataStructures}.
    */
   private boolean isClientNode() {
      return ignite.cluster().localNode().isClient();
   }

   /**
    * Refuses a remote event listener on a client node. It would make every server send the
    * client its events, and after the client is killed each send waits for it until it is dropped
    * (bug #78451). No caller registers one on a client node.
    */
   private void checkRemoteListenerAllowed() {
      if(isClientNode()) {
         throw new UnsupportedOperationException(
            "A client node can't listen to the events of other nodes");
      }
   }

   @Override
   public void destroyLock(String name) {
      if(isClientNode()) {
         ClientDataStructures.destroyLock(ignite, name);
         return;
      }

      IgniteLock lock = ignite.reentrantLock(name, true, false, false);

      if(lock != null) {
         lock.close();
      }
   }

   public void unlockLock(String name) {
      if(isClientNode()) {
         getLock(name).unlock();
         return;
      }

      IgniteLock lock = ignite.reentrantLock(name, true, false, false);

      if(lock != null) {
         DistributedLockProxy.unlock(lock);
      }
   }

   @SuppressWarnings("ResultOfMethodCallIgnored")
   @Override
   public void lockKey(String name) {
      if(LOG.isDebugEnabled()) {
         LOG.debug("Thread {} is locking key \"{}\"", Thread.currentThread().threadId(), name);
      }

      try {
         Lock lock = getLock(name);
         lock.tryLock(10, TimeUnit.MINUTES);
      }
      catch(InterruptedException e) {
         throw new RuntimeException(e);
      }

      // Expeditors has been having issues with their report lib locking preventing node startup.
      if(name.contains("stylereport.srl.d")) {
         recordLockKey(name);
      }
   }

   private void recordLockKey(String name) {
      lockInfos.put(name, new LockInfo());
   }

   @Override
   public void unlockKey(String name) {
      if(LOG.isDebugEnabled()) {
         LOG.debug("Thread {} is unlocking key \"{}\"", Thread.currentThread().threadId(), name);
      }

      recordUnlockKey(name);
      unlockLock(name);
   }

   private void recordUnlockKey(String name) {
      final LockInfo lockInfo = lockInfos.remove(name);

      if(lockInfo != null) {
         final long threadId = Thread.currentThread().threadId();

         if(lockInfo.threadId != threadId) {
            LOG.warn("Unlocking lock \"{}\" from thread {}.", lockInfo, threadId,
                     new Exception("Current stack trace"));
         }
      }
   }

   @Override
   public void lockRead(String name) {
      IgniteCache<String, Object> map = ignite.cache(RW_MAP_NAME);
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();

      try {
         Integer cnt = (Integer) map.get(readKeyName);

         if(cnt == null) {
            cnt = 1;
         }
         else {
            cnt = cnt + 1;
         }

         map.put(readKeyName, cnt);
      }
      finally {
         unlockLock(writeKeyName);
      }
   }

   @Override
   public void unlockRead(String name) {
      IgniteCache<String, Object> map = ignite.cache(RW_MAP_NAME);
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();

      try {
         Integer cnt = (Integer) map.get(readKeyName);

         if(cnt != null) {
            if(cnt <= 1) {
               map.remove(readKeyName);
            }
            else {
               cnt = cnt - 1;
               map.put(readKeyName, cnt);
            }
         }
      }
      finally {
         unlockLock(writeKeyName);
      }
   }

   @SuppressWarnings("BusyWait")
   @Override
   public void lockWrite(String name) {
      // this implementation is not very efficient and fair. but since the
      // read/write lock is only used for MV creation, this is not a problem
      // since it's not very frequent. we may want to change to a more
      // robust implementation in the future if it's used in a more intense
      // execution scenario
      // consider replacing with thoughtwire implementation:
      // https://github.com/ThoughtWire/hazelcast-locks

      IgniteCache<String, Object> map = ignite.cache(RW_MAP_NAME);
      String writeKeyName = "write." + name;
      String readKeyName = "read." + name;

      // lock on write
      Lock lock = getLock(writeKeyName);
      lock.lock();
      boolean success = false;

      try {
         while(map.containsKey(readKeyName)) {
            lock.unlock();

            try {
               Thread.sleep(100);
            }
            catch(Exception ignore) {
            }

            lock.lock();
         }

         success = true;
      }
      finally {
         if(!success) {
            unlockLock(writeKeyName);
         }
      }
   }

   @Override
   public void unlockWrite(String name) {
      // lock on write
      unlockLock("write." + name);
   }

   @Override
   public <K, V> DistributedMap<K, V> getMap(String name) {
      return new IgniteDistributedMap<>(ignite.getOrCreateCache(
         getCacheConfiguration(name)));
   }

   public <K, V> IgniteMultiMap<K, V> getMultiMap(String name) {
      CacheConfiguration<K, Collection<V>> cacheConfiguration = getCacheConfiguration(name);
      return new IgniteMultiMap<>(ignite.getOrCreateCache(cacheConfiguration));
   }

   @Override
   public void destroyMap(String name) {
      ignite.destroyCache(name);
   }

   @Override
   public <K, V> void addMapListener(String name, MapChangeListener<K, V> l) {
      IgniteCache<K, V> cache = ignite.cache(name);

      if(cache == null) {
         getMap(name);
         cache = ignite.cache(name);
      }

      addCacheEventListener(cache, l);
   }

   @Override
   public void removeMapListener(String name, MapChangeListener<?, ?> l) {
      removeCacheEventListener(name, l);
   }

   @Override
   public <K, V> void addMultiMapListener(String name, MapChangeListener<K, Collection<V>> l) {
      IgniteCache<K, Collection<V>> cache = ignite.cache(name);

      if(cache == null) {
         getMultiMap(name);
         cache = ignite.cache(name);
      }

      addCacheEventListener(cache, l);
   }

   @Override
   public void removeMultiMapListener(String name, MapChangeListener<?, ?> l) {
      removeCacheEventListener(name, l);
   }

   @Override
   public <K, V> DistributedMap<K, V> getReplicatedMap(String name) {
      // backup count doesn't matter for replicated cache
      return new IgniteDistributedMap<>(ignite.getOrCreateCache(
         getCacheConfiguration(name, CacheMode.REPLICATED, DEFAULT_BACKUP_COUNT)));
   }

   @Override
   public <K, V> IgniteMultiMap<K, V> getReplicatedMultiMap(String name) {
      // backup count doesn't matter for replicated cache
      CacheConfiguration<K, Collection<V>> cacheConfiguration =
         getCacheConfiguration(name, CacheMode.REPLICATED, DEFAULT_BACKUP_COUNT);
      return new IgniteMultiMap<>(ignite.getOrCreateCache(cacheConfiguration));
   }

   @Override
   public void destroyReplicatedMap(String name) {
      ignite.destroyCache(name);
   }

   @Override
   public <K, V> void addReplicatedMapListener(String name, MapChangeListener<K, V> l) {
      IgniteCache<K, V> cache = ignite.cache(name);

      if(cache == null) {
         getReplicatedMap(name);
         cache = ignite.cache(name);
      }

      addCacheEventListener(cache, l);
   }

   @Override
   public void removeReplicatedMapListener(String name, MapChangeListener<?, ?> l) {
      removeCacheEventListener(name, l);
   }

   @Override
   public boolean mapExists(String name) {
      return ignite.cacheNames().contains(name);
   }

   @Override
   public Set<String> getMapNames(String prefix) {
      return ignite.cacheNames().stream()
         .filter(name -> name.startsWith(prefix))
         .collect(Collectors.toSet());
   }

   @Override
   public void destroyReplicatedMaps(Collection<String> names) {
      ignite.destroyCaches(names);
   }

   @Override
   public <K, V> Cache<K, V> getCache(String name, boolean replicated, ExpiryPolicy expiryPolicy) {
      CacheConfiguration<K, V> config;

      if(replicated) {
         config = getCacheConfiguration(name, CacheMode.REPLICATED, DEFAULT_BACKUP_COUNT);
      }
      else {
         config = getCacheConfiguration(name);
      }

      config = config.setEagerTtl(expiryPolicy != null);
      IgniteCache<K, V> cache = ignite.getOrCreateCache(config);

      if(expiryPolicy != null) {
         cache = cache.withExpiryPolicy(expiryPolicy);
      }

      return cache;
   }

   @Override
   public <K, V> Collection<K> getLocalCacheKeys(Cache<K, V> cache, Collection<K> keys) {
      Affinity<K> affinity = ignite.affinity(cache.getName());
      ClusterNode localNode = ignite.cluster().localNode();
      return keys.stream()
         .filter(k -> affinity.isPrimary(localNode, k))
         .toList();
   }

   @Override
   public <K> boolean isLocalCacheKey(String cache, K key) {
      Affinity<K> affinity = ignite.affinity(cache);
      ClusterNode localNode = ignite.cluster().localNode();
      return affinity.isPrimary(localNode, key);
   }

   @Override
   public boolean isLocalCall() {
      ClusterNode localNode = ignite.cluster().localNode();
      return localNode.isClient() || Boolean.TRUE.equals(localNode.attribute("scheduler"));
   }

   /**
    * A remote affinity call that has been sent but not yet answered. The recipient is tracked so
    * that the call can be failed immediately if that node leaves the cluster, instead of blocking
    * the caller until the affinity call timeout expires.
    */
   private record PendingAffinityCall(String recipient, CompletableFuture<?> future) {
   }

   /**
    * Registers a pending remote affinity call so it can be completed by the response listener or
    * failed if the target node leaves.
    */
   private void registerAffinityFuture(String id, String recipient, CompletableFuture<?> future) {
      affinityFutures.put(id, new PendingAffinityCall(recipient, future));
   }

   /**
    * Fails every affinity call still waiting on the given node. Called when a node leaves the
    * cluster: without this, an in-flight call to a node that is shutting down (a rolling update,
    * for example) blocks the calling request thread for the full affinity call timeout, since the
    * response that would complete the future can never arrive.
    */
   private void failAffinityCallsTo(String nodeName) {
      if(nodeName == null) {
         return;
      }

      for(Map.Entry<String, PendingAffinityCall> entry : affinityFutures.entrySet()) {
         PendingAffinityCall pending = entry.getValue();

         if(pending != null && nodeName.equals(pending.recipient()) &&
            affinityFutures.remove(entry.getKey(), pending))
         {
            LOG.warn("Failing affinity call {} because node {} left the cluster", entry.getKey(),
                     nodeName);
            pending.future().completeExceptionally(new AffinityCallException(
               "The node handling this request (" + nodeName + ") left the cluster. " +
               "Retry the operation."));
         }
      }
   }

   /**
    * Hands an inbound affinity request to the affinity pool for execution.
    *
    * <p>If the Spring application context is not up yet (a race between the Ignite cluster join
    * and Spring startup on a newly scaled pod), the request waits for it <i>without</i> occupying
    * an affinity pool thread. Doing that wait inside the pooled task used to consume one of the
    * few available threads for up to two minutes per request.
    */
   @SuppressWarnings({ "rawtypes", "unchecked" })
   private void submitAffinityRequest(AffinityCallRequest request) {
      CompletableFuture<Void> ready = ConfigurationContext.getContext().getSpringContextReady();

      if(ready.isDone()) {
         executeAffinityRequest(request);
         return;
      }

      LOG.warn("Affinity request waiting for Spring context to initialize: {}", request);
      // copy() first: orTimeout() completes the future it is called on, and springContextReady is
      // shared, so applying the timeout to it directly would fail it for every other waiter.
      ready.copy()
         .orTimeout(SPRING_CONTEXT_WAIT_MILLIS, TimeUnit.MILLISECONDS)
         .whenComplete((v, ex) -> {
            if(ex != null) {
               LOG.warn("Spring context did not initialize in time for affinity request: {}",
                        request, ex);
               sendAffinityFailure(request, new AffinityCallException(
                  "Node " + getNodeName(ignite.cluster().localNode()) + " is still starting up " +
                  "and could not handle the request. Retry the operation.", ex));
            }
            else {
               executeAffinityRequest(request);
            }
         });
   }

   @SuppressWarnings({ "rawtypes", "unchecked" })
   private void executeAffinityRequest(AffinityCallRequest request) {
      try {
         affinityExecutor.submit(new AffinityCallRequestTask(request));
         LOG.debug("SUBMITTED AFFINITY REQUEST: {}", request);
      }
      catch(RejectedExecutionException e) {
         // The pool is saturated. Tell the caller now so it can retry or report a real error,
         // rather than leaving it to block until the affinity call timeout.
         LOG.warn("Rejected affinity request, the affinity pool is saturated: {}", request);
         sendAffinityFailure(request, new AffinityCallException(
            "Node " + getNodeName(ignite.cluster().localNode()) + " is at capacity and could " +
            "not accept the request. Retry the operation."));
      }
   }

   @SuppressWarnings({ "rawtypes", "unchecked" })
   private void sendAffinityFailure(AffinityCallRequest request, Throwable error) {
      try {
         AffinityCallResponse response = new AffinityCallResponse<>(
            request.getId(), request.getSender(), null, error);
         String sender = request.getSender();
         ClusterNode target = ignite.cluster().nodes().stream()
            .filter(n -> getNodeName(n).equals(sender))
            .findFirst().orElse(null);

         if(target != null) {
            ignite.message(ignite.cluster().forNode(target))
               .sendOrdered(AFFINITY_TOPIC, response, 0);
         }
         else {
            // The original sender has already left the cluster, so nobody is waiting on this
            // response: either the sender process is gone, or its own affinityFutures entries
            // were already failed via failAffinityCallsTo()/MembershipDispatcher. Log it rather
            // than dropping it with no trace at all, unlike sendMessage(String, Serializable)'s
            // silent no-op for the same not-found case.
            LOG.debug("Dropping affinity failure response, sender is no longer in the cluster: {}",
                      request);
         }
      }
      catch(Exception e) {
         LOG.error("Failed to send affinity failure response: {}", request, e);
      }
   }

   /**
    * Gets the maximum number of affinity requests this node will execute concurrently.
    *
    * <p>Read from a system property rather than from {@code SreeEnv}: this runs in the
    * {@code IgniteCluster} constructor, and the {@code SreeEnv} property store is itself backed by
    * the cluster, so reading it here would be circular.
    */
   private static int getAffinityPoolMaxSize() {
      String property = System.getProperty("inetsoft.cluster.affinity.pool.maxSize");
      int size = DEFAULT_AFFINITY_POOL_MAX_SIZE;

      if(property != null) {
         try {
            int configured = Integer.parseInt(property.trim());

            if(configured > 0) {
               size = configured;
            }
            else {
               LOG.warn("Ignoring non-positive inetsoft.cluster.affinity.pool.maxSize: {}",
                        property);
            }
         }
         catch(NumberFormatException e) {
            LOG.warn("Ignoring invalid inetsoft.cluster.affinity.pool.maxSize: {}", property);
         }
      }

      return Math.max(size, Runtime.getRuntime().availableProcessors());
   }

   /**
    * Translates the failure of a remote affinity call into the exception the caller should see.
    *
    * <p>The remote failure is rethrown with its own type so that a caller handling a specific
    * exception still matches it. Wrapping every cause in a {@code RuntimeException} made a
    * failure raised on another node look different from the identical failure raised locally,
    * which is what let a remote {@code SecurityException} reach request handlers as an opaque
    * {@code RuntimeException(ExecutionException(SecurityException))}.
    *
    * <p>Declared to return {@code RuntimeException} so callers can write {@code throw
    * rethrowAffinityCause(ex)} and have the compiler see that control does not continue; this
    * method always throws.
    */
   static RuntimeException rethrowAffinityCause(ExecutionException ex) {
      Throwable cause = ex.getCause();

      switch(cause) {
      case null -> throw new RuntimeException(ex);
      case ExpiredSheetException ese -> throw ese;
      case MessageException me -> throw me;
      case ConfirmException ce -> throw ce;
      case RuntimeException re -> throw re;
      case Error err -> throw err;
      default -> throw new RuntimeException(cause);
      }
   }

   /**
    * Gets the maximum time to wait for a remote affinity call to respond.
    */
   private static long getAffinityCallTimeoutMillis() {
      String property = SreeEnv.getProperty("cluster.affinity.call.timeout");

      if(property != null) {
         try {
            return Long.parseLong(property.trim());
         }
         catch(NumberFormatException e) {
            LOG.warn("Invalid value for cluster.affinity.call.timeout: {}", property);
         }
      }

      return DEFAULT_AFFINITY_CALL_TIMEOUT_MILLIS;
   }

   @Override
   public <T> T affinityCall(String cache, Object key, AffinityCallable<T> job) {
      String id = UUID.randomUUID().toString();
      ClusterNode node = ignite.affinity(cache).mapKeyToNode(key);
      LOG.debug("AFFINITY CALL START: cache={}, key={}, node={}, id={}", cache, key, node, id);

      if(Objects.equals(node, ignite.cluster().localNode())) {
         LOG.debug("AFFINITY CALL DIRECT: cache={}, key={}, node={}, id={}", cache, key, node, id);

         try {
            return job.call();
         }
         catch(RuntimeException ex) {
            throw ex;
         }
         catch(Exception ex) {
            throw new RuntimeException(ex);
         }
      }

      String recipient = getNodeName(node);
      AffinityCallRequest<T> request = new AffinityCallRequest<>(
         id, getNodeName(ignite.cluster().localNode()), recipient, job);
      CompletableFuture<T> future = new CompletableFuture<>();
      registerAffinityFuture(id, recipient, future);

      try {
         LOG.debug("AFFINITY CALL SENDING: cache={}, key={}, node={}, id={}, request={}", cache, key, node, id, request);
         ignite.message(ignite.cluster().forNode(node)).sendOrdered(AFFINITY_TOPIC, request, 0);
      }
      catch(Exception e) {
         // The request never left this node, so no response can ever arrive. Fail now instead of
         // waiting out the full affinity call timeout.
         LOG.error("Failed to send affinity call request: cache={}, key={}, node={}, id={}", cache, key, node, id, e);
         affinityFutures.remove(id);
         throw new AffinityCallException(
            "Failed to send the request to node " + recipient + " for key " + key +
            " in cache " + cache + ". Retry the operation.", e);
      }

      long timeout = getAffinityCallTimeoutMillis();

      try {
         return future.get(timeout, TimeUnit.MILLISECONDS);
      }
      catch(RuntimeException ex) {
         affinityFutures.remove(id);
         throw ex;
      }
      catch(ExecutionException ex) {
         affinityFutures.remove(id);
         throw rethrowAffinityCause(ex);
      }
      catch(TimeoutException e) {
         affinityFutures.remove(id);
         throw new AffinityCallException(
            "Timed out after " + timeout + "ms waiting for node " +
            recipient + " to handle key " + key + " in cache " + cache +
            ". Retry the operation.", e);
      }
      catch(Exception e) {
         affinityFutures.remove(id);
         throw new RuntimeException(e);
      }
      finally {
         LOG.debug("AFFINITY CALL COMPLETED: cache={}, key={}, node={}, id={}", cache, key, node, id);
      }
   }

   @Override
   public <T> Future<T> affinityCallAsync(String cache, Object key, AffinityCallable<T> job) {
      String id = UUID.randomUUID().toString();
      ClusterNode node = ignite.affinity(cache).mapKeyToNode(key);
      LOG.debug("AFFINITY CALL ASYNC START: cache={}, key={}, node={}, id={}", cache, key, node, id);

      if(Objects.equals(node, ignite.cluster().localNode())) {
         LOG.debug("AFFINITY CALL ASYNC DIRECT: cache={}, key={}, node={}, id={}", cache, key, node, id);

         try {
            return CompletableFuture.supplyAsync(() -> {
               try {
                  return job.call();
               }
               catch(RuntimeException ex) {
                  throw ex;
               }
               catch(Exception ex) {
                  throw new RuntimeException(ex);
               }
               finally {
                  // Shares the IgniteAffinity pool (and its GroupedThreads) with
                  // AffinityCallRequestTask, so it needs the same end-of-task cleanup to keep
                  // this branch from leaking principal/org/MDC state into whatever task the pool
                  // schedules next on the same thread.
                  clearAffinityThreadContext("cache=" + cache + ", key=" + key + ", id=" + id);
               }
            }, affinityExecutor);
         }
         catch(RejectedExecutionException e) {
            // The affinity pool grows to a bound and then rejects. supplyAsync submits inline, so
            // without this the rejection escapes as a bare RejectedExecutionException instead of
            // the retriable failure every other affinity path produces.
            LOG.warn("Rejected local affinity call, the affinity pool is saturated: " +
                     "cache={}, key={}", cache, key);
            return CompletableFuture.failedFuture(new AffinityCallException(
               "This node is at capacity and could not accept the request. " +
               "Retry the operation.", e));
         }
      }

      String recipient = getNodeName(node);
      AffinityCallRequest<T> request = new AffinityCallRequest<>(
         id, getNodeName(ignite.cluster().localNode()), recipient, job);
      CompletableFuture<T> future = new CompletableFuture<>();
      registerAffinityFuture(id, recipient, future);

      try {
         LOG.debug("AFFINITY CALL ASYNC SENDING: cache={}, key={}, node={}, id={}, request={}", cache, key, node, id, request);
         ignite.message(ignite.cluster().forNode(node)).sendOrdered(AFFINITY_TOPIC, request, 0);
      }
      catch(Exception e) {
         // The request never left this node, so no response can ever arrive. Fail the returned
         // future instead of handing back one that can only ever time out.
         LOG.error("Failed to send affinity call async request: cache={}, key={}, node={}, id={}", cache, key, node, id, e);
         affinityFutures.remove(id);
         future.completeExceptionally(new AffinityCallException(
            "Failed to send the request to node " + recipient + " for key " + key +
            " in cache " + cache + ". Retry the operation.", e));
      }

      LOG.debug("AFFINITY CALL ASYNC COMPLETED: cache={}, key={}, node={}, id={}", cache, key, node, id);
      return future;
   }

   @Override
   public <T> List<T> affinityCallAll(String cache, AffinityCallable<T> job) {
      Set<ClusterNode> nodes = new HashSet<>();
      Affinity<?> affinity = ignite.affinity(cache);

      for(int i = 0; i < affinity.partitions(); i++) {
         nodes.add(affinity.mapPartitionToNode(i));
      }

      List<CompletableFuture<T>> futures = new ArrayList<>(nodes.size());
      List<String> futureIds = new ArrayList<>(nodes.size());
      List<T> results = new ArrayList<>();

      try {
         for(ClusterNode node : nodes) {
            if(Objects.equals(ignite.cluster().localNode(), node)) {
               results.add(job.call());
            }
            else if(!node.isClient()) {
               String id = UUID.randomUUID().toString();
               String recipient = getNodeName(node);
               AffinityCallRequest<T> request = new AffinityCallRequest<>(
                  id, getNodeName(ignite.cluster().localNode()), recipient, job);
               CompletableFuture<T> future = new CompletableFuture<>();
               registerAffinityFuture(id, recipient, future);
               futures.add(future);
               futureIds.add(id);
               ignite.message(ignite.cluster().forServers()).sendOrdered(AFFINITY_TOPIC, request, 0);
            }
         }
      }
      catch(Exception e) {
         futureIds.forEach(affinityFutures::remove);
         throw new RuntimeException(e);
      }

      // Wait for all remote futures under a single shared timeout so that N failed
      // nodes cost at most one timeout total rather than N × the timeout.
      try {
         CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
            .get(getAffinityCallTimeoutMillis(), TimeUnit.MILLISECONDS);
      }
      catch(RuntimeException ex) {
         futureIds.forEach(affinityFutures::remove);
         throw ex;
      }
      catch(ExecutionException ex) {
         futureIds.forEach(affinityFutures::remove);
         throw new RuntimeException(ex);
      }
      catch(Exception e) {
         futureIds.forEach(affinityFutures::remove);
         throw new RuntimeException(e);
      }

      for(CompletableFuture<T> future : futures) {
         results.add(future.getNow(null));
      }

      return results;
   }

   @Override
   public void addCacheRebalanceListener(String cacheName, CacheRebalanceListener listener) {
      checkRemoteListenerAllowed();
      UUID id = ignite.events()
         .remoteListen(new RebalanceListenerAdapter(listener),
                       new RebalanceEventFilter(cacheName),
                       EventType.EVT_CACHE_REBALANCE_STOPPED);
      rebalanceListeners.put(listener, id);
   }

   @Override
   public void removeCacheRebalanceListener(String cacheName, CacheRebalanceListener listener) {
      UUID id = rebalanceListeners.remove(listener);

      if(id != null) {
         ignite.events(ignite.cluster().forRemotes()).stopRemoteListen(id);
      }
   }

   private boolean isNodeStoppingException(Throwable t) {
      if(t == null) {
         return false;
      }

      if(t instanceof NodeStoppingException) {
         return true;
      }
      else {
         return isNodeStoppingException(t.getCause());
      }
   }

   @Override
   public <E> BlockingQueue<E> getQueue(String name) {
      CollectionConfiguration queueConfig = new CollectionConfiguration();
      queueConfig.setBackups(getDefaultBackupCount());
      queueConfig.setCacheMode(getDefaultCacheMode());
      queueConfig.setAtomicityMode(CacheAtomicityMode.ATOMIC);

      if(isClientNode()) {
         return ClientDataStructures.getQueue(ignite, name, queueConfig);
      }

      return ignite.queue(name, 0, queueConfig);
   }

   @Override
   public void destroyQueue(String name) {
      if(isClientNode()) {
         ClientDataStructures.destroyQueue(ignite, name);
         return;
      }

      IgniteQueue<?> queue = ignite.queue(name, 0, null);

      if(queue != null) {
         queue.close();
      }
   }

   @Override
   public <E> Set<E> getSet(String name) {
      CollectionConfiguration setConfig = new CollectionConfiguration();
      setConfig.setBackups(getDefaultBackupCount());
      setConfig.setCacheMode(getDefaultCacheMode());
      setConfig.setAtomicityMode(CacheAtomicityMode.ATOMIC);
      return ignite.set(name, setConfig);
   }

   @Override
   public void destroySet(String name) {
      IgniteSet<?> set = ignite.set(name, null);

      if(set != null) {
         set.close();
      }
   }

   @Override
   public <E> Set<E> getReplicatedSet(String name, boolean transactional) {
      CollectionConfiguration setConfig = new CollectionConfiguration();
      setConfig.setBackups(getDefaultBackupCount());
      setConfig.setCacheMode(CacheMode.REPLICATED);
      setConfig.setAtomicityMode(transactional ?
                                    CacheAtomicityMode.TRANSACTIONAL :
                                    CacheAtomicityMode.ATOMIC);
      return ignite.set(name, setConfig);
   }

   @Override
   public void destroyReplicatedSet(String name) {
      destroySet(name);
   }

   @Override
   public DistributedLong getLong(String name) {
      if(isClientNode()) {
         return ClientDataStructures.getLong(ignite, name);
      }

      return new IgniteDistributedLong(ignite.atomicLong(name, 0, true));
   }

   @Override
   public void destroyLong(String name) {
      if(isClientNode()) {
         ClientDataStructures.destroyLong(ignite, name);
         return;
      }

      IgniteAtomicLong igniteAtomicLong = ignite.atomicLong(name, 0, false);

      if(igniteAtomicLong != null) {
         igniteAtomicLong.close();
      }
   }

   @Override
   public <V> DistributedReference<V> getReference(String name) {
      if(isClientNode()) {
         return ClientDataStructures.getReference(ignite, name);
      }

      return new IgniteDistributedReference<>(ignite.atomicReference(name, null, true));
   }

   @Override
   public void destroyReference(String name) {
      if(isClientNode()) {
         ClientDataStructures.destroyReference(ignite, name);
         return;
      }

      IgniteAtomicReference<?> igniteAtomicReference = ignite.atomicReference(name, null, false);

      if(igniteAtomicReference != null) {
         igniteAtomicReference.close();
      }
   }

   @Override
   public <T> Future<T> submit(Callable<T> task, boolean scheduler) {
      return submit0(getNextTaskLevel(), task, scheduler);
   }

   private <T> Future<T> submit0(int level, Callable<T> task, boolean scheduler) {
      // Do not use lambda expression to submit the task to ignite, it can not run with JDK21.
      ClusterGroup clusterGroup = scheduler ? ignite.cluster().forPredicate(SCHEDULE_SELECTOR) :
         ignite.cluster().forServers().forPredicate(WEB_SERVER_NODE_FILTER);
      IgniteTaskCallable<T> igniteTask = new IgniteTaskCallable<>(task, level);
      return new IgniteFutureWrapper<>(getIgniteCompute(ignite, clusterGroup, level).callAsync(igniteTask));
   }

   @Override
   public <T> Future<Collection<T>> submitAll(Callable<T> task) {
      IgniteFuture<Collection<T>> future = getIgniteCompute(ignite, null, getNextTaskLevel())
         .broadcastAsync(new IgniteTaskCallable<>(task));
      CompletableFuture<Collection<T>> cf = new CompletableFuture<>();

      future.listen(f -> {
         try {
            cf.complete(future.get());
         }
         catch(Exception e) {
            cf.completeExceptionally(e);
         }
      });

      return cf;
   }


   /**
    * Get the next task execute level.
    */
   private int getNextTaskLevel() {
      Integer level = TASK_EXECUTE_LEVEL.get();

      if(level == null) {
         return 0;
      }

      return level + 1;
   }

   @Override
   public DistributedScheduledExecutorService getScheduledExecutor() {
      Collection<ServiceDescriptor> services = ignite.services().serviceDescriptors();
      String serviceId = "IgniteScheduledExecutorService";
      boolean deployed = false;

      for(ServiceDescriptor service : services) {
         if(service.name().equals(serviceId)) {
            // service found, no need to do anything
            deployed = true;
            break;
         }
      }

      if(!deployed) {
         ServiceConfiguration scheduledExecutorServiceConfig = new ServiceConfiguration();
         scheduledExecutorServiceConfig.setService(new IgniteScheduledExecutorServiceImpl());
         scheduledExecutorServiceConfig.setName(serviceId);
         scheduledExecutorServiceConfig.setTotalCount(1);
         ignite.services().deploy(scheduledExecutorServiceConfig);
      }

      return ignite.services().serviceProxy("IgniteScheduledExecutorService",
                                            IgniteScheduledExecutorService.class,
                                            false);
   }

   @Override
   public void destroyScheduledExecutor() {
      ignite.services().cancel("IgniteScheduledExecutorService");
   }

   @Override
   public String getServiceOwner(String serviceId) {
      // make sure the service has been deployed or else this will be null
      ensureServiceDeployed(serviceId);
      Collection<ServiceDescriptor> services = ignite.services().serviceDescriptors();

      for(ServiceDescriptor service : services) {
         if(service.name().equals(serviceId)) {
            UUID id = service.topologySnapshot().keySet().stream().findFirst().orElse(null);

            if(id != null) {
               ClusterNode owner = ignite.cluster().node(id);
               return owner == null ? null : getNodeName(owner);
            }

            break;
         }
      }

      return null;
   }

   @Override
   public <T extends Serializable> Future<T> submit(String serviceId, SingletonCallableTask<T> task) {
      ensureServiceDeployed(serviceId);
      String taskId = UUID.randomUUID().toString();
      CompletableFuture<Serializable> future = new CompletableFuture<>();
      // Timeout prevents futures from hanging forever if the executor node dies mid-task
      // and the result message is never delivered.
      future.orTimeout(SERVICE_TASK_TIMEOUT_MINUTES, TimeUnit.MINUTES)
         .whenComplete((r, ex) -> pendingServiceTasks.remove(taskId));
      pendingServiceTasks.put(taskId, future);
      BlockingQueue<ServiceTaskRequest> queue =
         getQueue(ServiceTaskExecutorImpl.QUEUE_PREFIX + serviceId);

      if(!queue.offer(new ServiceTaskRequest(taskId, ignite.cluster().localNode().id(), task))) {
         // completeExceptionally triggers the whenComplete callback which removes from
         // pendingServiceTasks, so no explicit remove is needed here.
         future.completeExceptionally(
            new IllegalStateException("Task queue full for service: " + serviceId));
      }

      //noinspection unchecked
      return (CompletableFuture<T>) future;
   }

   @Override
   public Future<?> submit(String serviceId, SingletonRunnableTask task) {
      ensureServiceDeployed(serviceId);
      String taskId = UUID.randomUUID().toString();
      CompletableFuture<Serializable> future = new CompletableFuture<>();
      future.orTimeout(SERVICE_TASK_TIMEOUT_MINUTES, TimeUnit.MINUTES)
         .whenComplete((r, ex) -> pendingServiceTasks.remove(taskId));
      pendingServiceTasks.put(taskId, future);
      BlockingQueue<ServiceTaskRequest> queue =
         getQueue(ServiceTaskExecutorImpl.QUEUE_PREFIX + serviceId);

      if(!queue.offer(new ServiceTaskRequest(taskId, ignite.cluster().localNode().id(), task))) {
         future.completeExceptionally(
            new IllegalStateException("Task queue full for service: " + serviceId));
      }

      return future;
   }

   /**
    * Ensures the singleton service executor for the given serviceId is deployed, creating the
    * backing distributed queue first so that {@link ServiceTaskExecutorImpl#init()} can find it.
    */
   private void ensureServiceDeployed(String serviceId) {
      boolean deployed = ignite.services().serviceDescriptors().stream()
         .anyMatch(s -> s.name().equals(serviceId));

      if(!deployed) {
         getQueue(ServiceTaskExecutorImpl.QUEUE_PREFIX + serviceId);
         ignite.services().deployClusterSingleton(serviceId, new ServiceTaskExecutorImpl(serviceId));
      }
   }

   @Override
   public boolean isSchedulerRunning() {
      CloudRunnerConfig cloudRunner = InetsoftConfig.getInstance().getCloudRunner();

      if(cloudRunner != null) {
         return true;
      }

      for(ClusterNode node : ignite.cluster().nodes()) {
         if(Boolean.TRUE.equals(node.attribute("scheduler"))) {
            return true;
         }
      }

      return false;
   }

   @Override
   public void addMembershipListener(inetsoft.sree.internal.cluster.MembershipListener l) {
      membershipListeners.add(l);
   }

   @Override
   public void removeMembershipListener(inetsoft.sree.internal.cluster.MembershipListener l) {
      membershipListeners.remove(l);
   }

   @Override
   public void addMessageListener(inetsoft.sree.internal.cluster.MessageListener l) {
      messageListeners.add(l);
   }

   @Override
   public void removeMessageListener(inetsoft.sree.internal.cluster.MessageListener l) {
      messageListeners.remove(l);
   }

   @Override
   public void sendMessage(Serializable message) {
      // Bug #78364: a send to the whole topology fails, after it has reached every other node, if
      // any one member cannot be reached, and a client started with
      // forceClientToServerConnections (a cloud-runner task container) that died without a
      // graceful Ignite stop also blocks the send for failureDetectionTimeout until discovery
      // drops it. So the remote clients get the message through their own queues, which never
      // block or fail this call, and the servers plus this node (exactly once, whether it is a
      // server or a client) get it as one ordered group send on the caller's thread, as before.
      // The clients are queued first so that they still get the message if a server send fails.
      clientMessageSender.send(message);
      ignite.message(ignite.cluster().forPredicate(SERVER_OR_LOCAL_NODE_FILTER))
         .sendOrdered(MESSAGE_TOPIC, message, 0);
   }

   @Override
   public void sendMessage(String server, Serializable message) {
      ClusterNode target = ignite.cluster().nodes().stream()
         .filter(n -> getNodeName(n).equals(server))
         .findFirst().orElse(null);

      if(target != null) {
         ignite.message(ignite.cluster().forNode(target))
            .sendOrdered(MESSAGE_TOPIC, message, 0);
      }
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Function<MessageEvent, T> matcher)
      throws Exception
   {
      return exchangeMessages(address, outgoingMessage, matcher, 30, TimeUnit.SECONDS);
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Class<T> responseType)
      throws Exception
   {
      return exchangeMessages(address, outgoingMessage, responseType, 30, TimeUnit.SECONDS);
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Function<MessageEvent, T> matcher,
                                                      long timeout, TimeUnit unit)
      throws Exception
   {
      // Check if target node is still in the cluster before attempting to send
      if(!getClusterNodes(true).contains(address)) {
         throw new InterruptedException("Target node is not in the cluster: " + address);
      }

      CountDownLatch latch = new CountDownLatch(1);
      AtomicReference<T> result = new AtomicReference<>(null);

      inetsoft.sree.internal.cluster.MessageListener listener = e -> {
         T value = matcher.apply(e);

         if(value != null) {
            result.set(value);
            latch.countDown();
         }
      };

      // Add a membership listener to release the latch if the target node leaves
      MembershipListener membershipListener = new MembershipListener() {
         @Override
         public void memberAdded(MembershipEvent event) {
            // no-op
         }

         @Override
         public void memberRemoved(MembershipEvent event) {
            if(address.equals(event.getMember())) {
               latch.countDown();
            }
         }
      };

      exchangeListeners.compute(address, (k, list) -> {
         if(list == null) list = new CopyOnWriteArrayList<>();
         list.add(listener);
         return list;
      });
      addMembershipListener(membershipListener);

      try {
         sendMessage(address, outgoingMessage);

         if(!latch.await(timeout, unit)) {
            throw new InterruptedException("Timed out waiting for response from " + address);
         }

         // Check if the result is null (which would happen if the node left)
         if(result.get() == null && !getClusterNodes(true).contains(address)) {
            throw new InterruptedException("Target node left the cluster: " + address);
         }
      }
      finally {
         exchangeListeners.compute(address, (k, list) -> {
            if(list != null) {
               list.remove(listener);
               return list.isEmpty() ? null : list;
            }
            return null;
         });

         removeMembershipListener(membershipListener);
      }

      return result.get();
   }

   @Override
   public <T extends Serializable> T exchangeMessages(String address, Serializable outgoingMessage,
                                                      Class<T> responseType,
                                                      long timeout, TimeUnit unit)
      throws Exception
   {
      return exchangeMessages(address, outgoingMessage, e ->
         e.getMessage() != null && responseType.isAssignableFrom(e.getMessage().getClass()) ?
            responseType.cast(e.getMessage()) : null, timeout, unit);
   }

   public boolean isMasterScheduler() {
      ClusterNode self = ignite.cluster().localNode();
      ClusterNode firstScheduler = ignite.cluster().nodes().stream()
         .filter(m -> m.attribute("scheduler") == Boolean.TRUE)
         .findFirst()
         .orElse(null);
      return self.equals(firstScheduler);
   }

   @Override
   public String addTransferFile(File file) {
      return clusterFileTransfer.addTransferFile(file);
   }

   @Override
   public File getTransferFile(String link) throws IOException {
      return clusterFileTransfer.getTransferFile(link);
   }

   @Override
   public void cancelTransferFile(String link) {
      clusterFileTransfer.cancelTransferFile(link);
   }

   @Override
   public void close() {
      fireLifecycleEvent(ClusterLifecycleEvent.Type.CLOSED);
      lifecycleListeners.clear();

      if(!closed) {
         synchronized(mapListeners) {
            for(MapListenerRegistration registration : mapListeners.values()) {
               if(registration.replicated()) {
                  ignite.events().stopLocalListen(registration.adapter(),
                                                  EventType.EVT_CACHE_OBJECT_PUT,
                                                  EventType.EVT_CACHE_OBJECT_REMOVED,
                                                  EventType.EVT_CACHE_OBJECT_EXPIRED);
               }
               else {
                  ignite.events().stopRemoteListen(registration.remoteListenerId());
               }
            }

            mapListeners.clear();
         }
      }

      if(islandDetector != null) {
         islandDetector.close();
      }

      if(healthWatchdog != null) {
         // not healthService.close(): sampleHealthStatus() looks up the Spring-managed
         // ClusterHealthService singleton lazily, it does not own an instance of its own
         healthWatchdog.close();
      }

      clusterFileTransfer.close();
      ignite.close();
      closed = true;
      timer.cancel();

      for(ExecutorService value : executorServiceMap.values()) {
         if(value != null) {
            value.shutdownNow();
         }
      }

      executorServiceMap.clear();

      for(CompletableFuture<Serializable> future : pendingServiceTasks.values()) {
         future.completeExceptionally(new RuntimeException("Cluster is closing"));
      }

      pendingServiceTasks.clear();

      // Ignite is already closed above, so no affinity response can still arrive. Fail anything
      // waiting rather than leaving those callers blocked until the affinity call timeout, which
      // matters when this node is being drained during a rolling update.
      for(PendingAffinityCall pending : affinityFutures.values()) {
         if(pending != null) {
            pending.future().completeExceptionally(
               new AffinityCallException("This node is shutting down. Retry the operation."));
         }
      }

      affinityFutures.clear();
      messageExecutor.shutdownNow();
      affinityExecutor.shutdownNow();
      listenerExecutor.shutdownNow();
      clientMessageSender.close();
   }

   public void setClosed(boolean closed) {
      this.closed = closed;
   }

   /**
    * Get the ignite instance used by this cluster.
    * !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!
    * This should not be used except when ignite is explicitly referenced
    * !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!
    */
   public Ignite getIgniteInstance() {
      return ignite;
   }

   private Ignite createIgniteInstance(IgniteConfiguration config) {
      try {
         return Ignition.start(config);
      }
      catch(IgniteException e) {
         String refusal = SingleNodeIsolation.findRefusal(e);

         if(refusal != null) {
            // one readable line instead of Ignite's nested start failure
            LOG.error(refusal);
            throw new IllegalStateException(refusal);
         }

         throw e;
      }
   }

   @Override
   public void addClusterLifecycleListener(ClusterLifecycleListener l) {
      lifecycleListeners.add(l);
   }

   @Override
   public void removeClusterLifecycleListener(ClusterLifecycleListener l) {
      lifecycleListeners.remove(l);
   }

   @Override
   public void queryCache(String cache, boolean distributed, String sql, Object[] params,
                          Consumer<List<?>> consumer)
   {
      SqlFieldsQuery query = new SqlFieldsQuery(sql).setDistributedJoins(distributed);

      if(params != null && params.length > 0) {
         query = query.setArgs(params);
      }

      try(FieldsQueryCursor<List<?>> cursor = ignite.cache(cache).query(query)) {
         cursor.forEach(consumer);
      }
   }

   private void fireLifecycleEvent(@SuppressWarnings("SameParameterValue") ClusterLifecycleEvent.Type type) {
      ClusterLifecycleEvent event = null;

      for(ClusterLifecycleListener l : lifecycleListeners) {
         if(event == null) {
            event = new ClusterLifecycleEvent(this, type);
         }

         if(Objects.requireNonNull(type) == ClusterLifecycleEvent.Type.CLOSED) {
            l.clusterClosed(event);
         }
      }
   }

   @Override
   public List<String> getClusterAddresses() {
      return ignite.cluster().forServers().nodes().stream().map((node) -> {
         String name = getNodeName(node);
         String hostIp = node.attribute("inetsoft.host.ip");
         String hostPort = node.attribute("inetsoft.host.port");

         // host ip not specified then just return node name (local_ip:local_port)
         if(Tool.isEmptyString(hostIp)) {
            return name;
         }

         if(Tool.isEmptyString(hostPort)) {
            hostPort = name.substring(name.indexOf(":") + 1);
         }

         return hostIp + ":" + hostPort;
      }).toList();
   }

   private static IgniteCompute getIgniteCompute(Ignite igniteInstance, ClusterGroup clusterGroup, int level) {
      int poolLevel = level % IGNITE_EXECUTE_POOL_COUNT;

      return clusterGroup != null ?
         igniteInstance.compute(clusterGroup).withExecutor(getIgniteExecutePoolName(poolLevel)) :
         igniteInstance.compute().withExecutor(getIgniteExecutePoolName(poolLevel));
   }

   @Override
   public DistributedTransaction startTx() {
      Transaction tx = ignite.transactions().txStart(
         TransactionConcurrency.OPTIMISTIC, TransactionIsolation.SERIALIZABLE);
      return new IgniteTransaction(tx);
   }

   @Override
   public <T, E extends Exception> T runInTransaction(long timeout, TimeUnit unit,
                                                       TransactionalAction<T, E> action) throws E
   {
      return runInTransaction(ignite, timeout, unit, action);
   }

   /**
    * Implements {@link Cluster#runInTransaction} on an Ignite instance.
    */
   public static <T, E extends Exception> T runInTransaction(Ignite ignite, long timeout,
                                                              TimeUnit unit,
                                                              TransactionalAction<T, E> action)
      throws E
   {
      IgniteTransactions transactions = ignite.transactions();
      Transaction current = transactions.tx();

      if(current != null) {
         if(current.concurrency() != TransactionConcurrency.PESSIMISTIC) {
            throw new IllegalStateException(
               "The thread is already running an " + current.concurrency() + " transaction");
         }

         // join the transaction of the outer action, which commits or rolls it back
         try {
            return action.run();
         }
         catch(Throwable ex) {
            current.setRollbackOnly();

            if(isTransactionFailure(ex)) {
               throw new DistributedTransactionException("The transaction failed", ex);
            }

            throw ex;
         }
      }

      Transaction tx = transactions.txStart(
         TransactionConcurrency.PESSIMISTIC, TransactionIsolation.REPEATABLE_READ,
         unit.toMillis(timeout), 0);

      try {
         T result = action.run();
         tx.commit();
         return result;
      }
      catch(Throwable ex) {
         if(isTransactionFailure(ex)) {
            throw new DistributedTransactionException(
               "The transaction failed and was rolled back", ex);
         }

         throw ex;
      }
      finally {
         try {
            // rolls back the transaction unless it was committed
            tx.close();
         }
         catch(RuntimeException ex) {
            LOG.warn("Failed to roll back a transaction", ex);
         }
      }
   }

   /**
    * Checks if an exception means that the transaction failed: it timed out (including waiting
    * for a lock), deadlocked, was rolled back, had a heuristic outcome, or a node it locked keys
    * on left the cluster.
    */
   private static boolean isTransactionFailure(Throwable ex) {
      if(ex instanceof DistributedTransactionException) {
         return false;
      }

      for(Throwable cause = ex; cause != null; cause = cause.getCause()) {
         if(cause instanceof TransactionException ||
            cause instanceof org.apache.ignite.internal.transactions.TransactionCheckedException ||
            // Bug #77879, a pessimistic lock whose primary node leaves fails the transaction
            // with a topology exception, which callers handle like any other failure
            cause instanceof org.apache.ignite.cluster.ClusterTopologyException ||
            cause instanceof org.apache.ignite.internal.cluster.ClusterTopologyCheckedException)
         {
            return true;
         }

         if(cause.getCause() == cause) {
            break;
         }
      }

      return false;
   }

   @Override
   public <T extends Service> T getSingletonService(String serviceName,
                                                    Class<T> type, Supplier<T> init)
   {
      Collection<ServiceDescriptor> services = ignite.services().serviceDescriptors();
      boolean deployed = false;

      for(ServiceDescriptor service : services) {
         if(service.name().equals(serviceName)) {
            // service found, no need to do anything
            deployed = true;
            break;
         }
      }

      if(!deployed) {
         ServiceConfiguration config = new ServiceConfiguration();
         config.setService(init.get());
         config.setName(serviceName);
         config.setTotalCount(1);
         ignite.services().deploy(config);
      }

      return ignite.services().serviceProxy(serviceName, type, false);
   }

   @Override
   public void undeploySingletonService(String serviceName) {
      try {
         ignite.services().cancel(serviceName);
      }
      catch(Exception e) {
         LOG.error("Failed to undeploy singleton service", e);
      }
   }

   @SuppressWarnings({ "unchecked", "rawtypes" })
   private <K, V> void addCacheEventListener(IgniteCache<K, V> cache, MapChangeListener<K, V> l) {
      if(cache != null) {
         synchronized(mapListeners) {
            MapListenerRegistration registration = mapListeners.get(cache.getName());

            if(registration == null) {
               CacheConfiguration<?, ?> cacheConfig = cache.getConfiguration(CacheConfiguration.class);
               boolean replicated = cacheConfig.getCacheMode() == CacheMode.REPLICATED;

               CacheEventListenerAdapter<K, V> adapter =
                  new CacheEventListenerAdapter<>(cache.getName(), listenerExecutor);

               UUID remoteListenerId = null;

               if(replicated) {
                  ignite.events().localListen(adapter,
                     EventType.EVT_CACHE_OBJECT_PUT,
                     EventType.EVT_CACHE_OBJECT_REMOVED,
                     EventType.EVT_CACHE_OBJECT_EXPIRED);
               }
               else {
                  checkRemoteListenerAllowed();
                  remoteListenerId = ignite.events().remoteListen(
                     adapter, new CacheEventFilter(cache.getName()),
                     EventType.EVT_CACHE_OBJECT_PUT,
                     EventType.EVT_CACHE_OBJECT_REMOVED,
                     EventType.EVT_CACHE_OBJECT_EXPIRED);
               }

               registration = new MapListenerRegistration(adapter, replicated, remoteListenerId);
               mapListeners.put(cache.getName(), registration);
            }

            registration.adapter().addListener((MapChangeListener) l);
         }
      }
   }

   @SuppressWarnings({ "rawtypes", "unchecked" })
   private <K, V> void removeCacheEventListener(String name, MapChangeListener<K, V> l) {
      synchronized(mapListeners) {
         MapListenerRegistration registration = mapListeners.get(name);

         if(registration != null) {
            if(registration.adapter().removeListener((MapChangeListener) l)) {
               if(!closed) {
                  if(registration.replicated()) {
                     ignite.events().stopLocalListen(registration.adapter(),
                        EventType.EVT_CACHE_OBJECT_PUT,
                        EventType.EVT_CACHE_OBJECT_REMOVED,
                        EventType.EVT_CACHE_OBJECT_EXPIRED);
                  }
                  else {
                     ignite.events().stopRemoteListen(registration.remoteListenerId());
                  }
               }

               mapListeners.remove(name);
            }
         }
      }
   }

   private record MapListenerRegistration(CacheEventListenerAdapter<?, ?> adapter, boolean replicated,
                                          UUID remoteListenerId)
   {
   }

   private final Ignite ignite;
   private volatile boolean closed;
   private final Set<inetsoft.sree.internal.cluster.MessageListener> messageListeners = new CopyOnWriteArraySet<>();
   private final ConcurrentHashMap<String, CopyOnWriteArrayList<inetsoft.sree.internal.cluster.MessageListener>> exchangeListeners = new ConcurrentHashMap<>();
   private final Set<inetsoft.sree.internal.cluster.MembershipListener> membershipListeners = new CopyOnWriteArraySet<>();
   private final Map<String, MapListenerRegistration> mapListeners = new HashMap<>();
   private final Map<CacheRebalanceListener, UUID> rebalanceListeners = new ConcurrentHashMap<>();
   private final Set<ClusterLifecycleListener> lifecycleListeners =
      new CopyOnWriteArraySet<>();
   private final Map<String, LockInfo> lockInfos = new ConcurrentHashMap<>();
   private final Map<String, PendingAffinityCall> affinityFutures = new ConcurrentHashMap<>();
   private final Timer timer = new Timer();
   private final ClusterFileTransfer clusterFileTransfer;
   private final Map<Integer, ExecutorService> executorServiceMap = new ConcurrentHashMap<>();
   private final Map<String, CompletableFuture<Serializable>> pendingServiceTasks = new ConcurrentHashMap<>();
   private final ExecutorService messageExecutor;
   private final ExecutorService affinityExecutor;
   private final ExecutorService listenerExecutor;
   private final ClientMessageSender clientMessageSender;
   private final MinorityIslandDetector islandDetector;
   private final ClusterHealthWatchdog healthWatchdog;

   private static final int DEFAULT_BACKUP_COUNT = 2;
   private static final int DEFAULT_AFFINITY_POOL_MAX_SIZE = 64;
   private static final long SPRING_CONTEXT_WAIT_MILLIS = Duration.ofMinutes(2).toMillis();
   private static final long DEFAULT_AFFINITY_CALL_TIMEOUT_MILLIS =
      Duration.ofMinutes(5).toMillis();
   private static final long MIN_LOCK_DURATION_MILLIS = Duration.ofMinutes(10).toMillis();
   private static final String MESSAGE_TOPIC = IgniteCluster.class.getName() + ".messageTopic";
   private static final String AFFINITY_TOPIC = IgniteCluster.class.getName() + ".affinityTopic";
   private static final String RW_MAP_NAME = IgniteCluster.class.getName() + ".rwMap";
   private static final String CACHE_MODE_ATTR = "inetsoft.cluster.cacheMode";
   private static final String BACKUP_COUNT_ATTR = "inetsoft.cluster.backupCount";
   static final String START_TIME_ATTR = "inetsoft.cluster.startTime";
   private static final IgnitePredicate<ClusterNode> SCHEDULE_SELECTOR = node -> {
      // select any node when config has cloud runner, because the separate scheduler server do not exist.
      if(InetsoftConfig.getInstance().getCloudRunner() != null) {
         return true;
      }

      return Boolean.TRUE.equals(node.attribute("scheduler"));
   };
   private static final IgnitePredicate<ClusterNode> SERVER_OR_LOCAL_NODE_FILTER =
      node -> !node.isClient() || node.isLocal();
   private static final IgnitePredicate<ClusterNode> WEB_SERVER_NODE_FILTER =
      node -> !Boolean.TRUE.equals(node.attribute("scheduler"));
   private static final IgnitePredicate<ClusterNode> SPRING_PROXY_NODE_FILTER = new SpringProxyNodeFilter();
   private static final ThreadLocal<Integer> TASK_EXECUTE_LEVEL = new ThreadLocal<>();
   private static final String IGNITE_EXECUTE_POOL = "IGNITE_EXECUTE_POOL";
   private static final String SINGLE_NODE_HOST = "127.0.0.1";
   private static final int SINGLE_NODE_PORT = 47500;
   private static final int SINGLE_NODE_PORT_RANGE = 9;
   private static final int IGNITE_EXECUTE_POOL_COUNT = 2;
   private static final long SERVICE_TASK_TIMEOUT_MINUTES = 5;
   private static final Logger LOG = LoggerFactory.getLogger(IgniteCluster.class);

   private static final Set<String> SPRING_PROXY_PARTITIONED_CACHES = Collections.synchronizedSet(new HashSet<>());

   private final class AffinityCallProcessor implements IgniteBiPredicate<UUID, Serializable> {
      @SuppressWarnings({ "rawtypes", "unchecked" })
      @Override
      public boolean apply(UUID uuid, Serializable message) {
         LOG.debug("RECEIVED MESSAGE ON AFFINITY TOPIC: id={}, message={}", uuid, message);
         if(message instanceof AffinityCallRequest request) {
            LOG.debug("RECEIVED AFFINITY REQUEST: {}", request);
            if(getNodeName(ignite.cluster().localNode()).equals(request.getRecipient())) {
               submitAffinityRequest(request);
            }
         }
         else if(message instanceof AffinityCallResponse response) {
            LOG.debug("RECEIVED AFFINITY RESPONSE: {}", response);
            if(getNodeName(ignite.cluster().localNode()).equals(response.getRecipient())) {
               PendingAffinityCall pending = affinityFutures.remove(response.getId());
               LOG.debug("COMPLETING AFFINITY FUTURE: response={}, pending={}", response, pending);

               if(pending != null) {
                  CompletableFuture future = pending.future();

                  if(response.getError() != null) {
                     future.completeExceptionally(response.getError());
                  }
                  else {
                     future.complete(response.getResult());
                  }
               }
            }
         }

         return true;
      }
   }

   private static final class AffinityCallRequest<T> implements Serializable {
      public AffinityCallRequest(String id, String sender, String recipient, AffinityCallable<T> callable) {
         this.id = id;
         this.sender = sender;
         this.recipient = recipient;
         this.callable = callable;
      }

      public String getId() {
         return id;
      }

      public String getSender() {
         return sender;
      }

      public String getRecipient() {
         return recipient;
      }

      public AffinityCallable<T> getCallable() {
         return callable;
      }

      @Override
      public String toString() {
         return "AffinityCallRequest{" +
            "id='" + id + '\'' +
            ", sender='" + sender + '\'' +
            ", recipient='" + recipient + '\'' +
            ", callable=" + callable +
            '}';
      }

      private final String id;
      private final String sender;
      private final String recipient;
      private final AffinityCallable<T> callable;
   }

   private static final class AffinityCallResponse<T extends Serializable> implements Serializable {
      public AffinityCallResponse(String id, String recipient, T result, Throwable error) {
         this.id = id;
         this.recipient = recipient;
         this.result = result;
         this.error = error;
      }

      public String getId() {
         return id;
      }

      public String getRecipient() {
         return recipient;
      }

      public T getResult() {
         return result;
      }

      public Throwable getError() {
         return error;
      }

      @Override
      public String toString() {
         return "AffinityCallResponse{" +
            "id='" + id + '\'' +
            ", recipient='" + recipient + '\'' +
            ", result=" + result +
            ", error=" + error +
            '}';
      }

      private final String id;
      private final String recipient;
      private final T result;
      private final Throwable error;
   }

   private static final class AffinityCallRequestTask<T extends Serializable> implements Runnable {
      public AffinityCallRequestTask(AffinityCallRequest<T> request) {
         this.request = request;
      }

      @Override
      public void run() {
         LOG.debug("PROCESSING AFFINITY REQUEST: {}", request);
         T result = null;
         Throwable error = null;

         try {
            // The wait for the Spring application context (race between Ignite cluster join and
            // Spring startup on a newly scaled pod) happens in submitAffinityRequest, before a
            // pool thread is claimed, so this task only ever runs against a ready context.
            result = request.getCallable().call();
         }
         catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            error = e;
         }
         catch(Exception e) {
            error = e;
         }
         finally {
            // The affinity executor's threads (IgniteAffinity GroupedThreads) are pooled and
            // reused across unrelated AffinityCallable invocations, but unlike the STOMP dispatch
            // path (see MessageScopeInterceptor.afterMessageHandled()), nothing previously reset
            // per-call principal/org/MDC state here, so it could leak from one affinity call into
            // the next one scheduled on the same pooled thread.
            clearAffinityThreadContext(request);
         }

         AffinityCallResponse<T> response =
            new AffinityCallResponse<>(request.getId(), request.getSender(), result, error);
         IgniteCluster cluster = (IgniteCluster) Cluster.getInstance();
         LOG.debug("SENDING AFFINITY RESPONSE: {}", response);
         String sender = request.getSender();
         ClusterNode target = cluster.ignite.cluster().nodes().stream()
            .filter(n -> cluster.getNodeName(n).equals(sender))
            .findFirst().orElse(null);

         if(target != null) {
            cluster.ignite.message(cluster.ignite.cluster().forNode(target))
               .sendOrdered(AFFINITY_TOPIC, response, 0);
         }
         else {
            // The original sender has already left the cluster, so nobody is waiting on this
            // response: either the sender process is gone, or its own affinityFutures entries
            // were already failed via failAffinityCallsTo()/MembershipDispatcher. Log it rather
            // than dropping it with no trace at all, unlike sendMessage(String, Serializable)'s
            // silent no-op for the same not-found case.
            LOG.debug("Dropping affinity response, sender is no longer in the cluster: {}",
                      response);
         }
      }

      private final AffinityCallRequest<T> request;
   }

   /**
    * Resets the thread-local principal/org/MDC/message-context state that
    * {@code MessageScopeInterceptor.afterMessageHandled()} clears for STOMP dispatch, so it can't
    * leak from one {@code IgniteAffinity} pooled-thread task into the next, unrelated one.
    *
    * @param context identifies the call that just finished, for the warning log message only.
    */
   private static void clearAffinityThreadContext(Object context) {
      try {
         MessageContextHolder.setMessageAttributes(null);
         OrganizationContextHolder.clear();

         if(Thread.currentThread() instanceof GroupedThread groupedThread) {
            groupedThread.setPrincipal(null);
            groupedThread.removeRecords();
         }
         else {
            ThreadContext.setContextPrincipal(null);
         }

         ThreadContext.setPrincipal(null);
         ThreadContext.setLocale(null);
         ThreadContext.setProfiling(null);
         // Bug #77135 (defense in depth): do not leave user messages on the affinity pool thread.
         Tool.clearUserMessage();
      }
      catch(Exception ex) {
         LOG.warn("Failed to clear thread-local context after affinity call: {}", context, ex);
      }
   }

   private final class MessageDispatcher
      implements IgniteBiPredicate<UUID, Serializable>
   {
      @Override
      public boolean apply(UUID nodeId, Serializable message) {
         ClusterNode senderNode = ignite.cluster().node(nodeId);

         if(senderNode == null) {
            LOG.warn("Received message from unknown node {}, dropping", nodeId);
            return true;
         }

         String senderAddress = getNodeName(senderNode);
         ClusterNode localNode = ignite.cluster().localNode();
         MessageEvent event = new MessageEvent(
            IgniteCluster.this, senderAddress,
            Objects.equals(senderNode, localNode), message);

         // Invoke exchange listeners directly (no executor) to avoid executor saturation
         // under high concurrency when many exchangeMessages() calls are in flight.
         List<inetsoft.sree.internal.cluster.MessageListener> perSender =
            exchangeListeners.get(senderAddress);

         if(perSender != null) {
            for(inetsoft.sree.internal.cluster.MessageListener l : perSender) {
               try {
                  l.messageReceived(event);
               }
               catch(Exception e) {
                  LOG.error("Failed to dispatch exchange message", e);
               }
            }
         }

         for(inetsoft.sree.internal.cluster.MessageListener listener : messageListeners) {
            if(listener != null) {
               messageExecutor.submit(new MessageDispatchTask(listener, event));
            }
         }

         return true;
      }
   }

   private record MessageDispatchTask(MessageListener listener, MessageEvent event)
      implements Runnable
   {
      @Override
      public void run() {
         try {
            listener.messageReceived(event);
         }
         catch(Exception e) {
            if(Thread.currentThread().isInterrupted()) {
               LOG.debug("Message dispatch interrupted, ignoring", e);
            }
            else {
               IgniteState state = Ignition.state();

               if(state == IgniteState.STOPPED) {
                  LOG.debug("Ignite state is STOPPED, message dispatch aborted and exception ignored", e);
               }
               else {
                  LOG.error("Failed to dispatch message", e);
               }
            }
         }
      }
   }

   private final class MembershipDispatcher implements IgnitePredicate<Event> {
      @Override
      public boolean apply(Event event) {
         ExecutorService executor = listenerExecutor;

         if(event.type() == EventType.EVT_NODE_JOINED) {
            MembershipEvent membershipEvent = new MembershipEvent(
               IgniteCluster.this, getNodeName(event.node()), event.node().isClient());

            executor.submit(() -> {
               try {
                  for(inetsoft.sree.internal.cluster.MembershipListener l : membershipListeners) {
                     l.memberAdded(membershipEvent);
                  }
               }
               catch(Exception e) {
                  LOG.error("Failed to apply membership event when detected node joined event.", e);
               }
            });
         }
         else if(event.type() == EventType.EVT_NODE_LEFT ||
                 event.type() == EventType.EVT_NODE_FAILED)
         {
            String node;
            boolean client;
            ClusterNode leftNode;

            if(event instanceof DiscoveryEvent discoveryEvent) {
               leftNode = discoveryEvent.eventNode();
               node = leftNode.addresses().iterator().next();
               client = leftNode.isClient();
            }
            else {
               leftNode = event.node();
               node = getNodeName(leftNode);
               client = leftNode.isClient();
            }

            // Fail anything still waiting on this node. The node is gone, so the affinity
            // response that would complete those futures can never arrive and the callers would
            // otherwise block for the full affinity call timeout.
            //
            // This runs for EVT_NODE_FAILED as well as EVT_NODE_LEFT. Ignite only fires
            // EVT_NODE_LEFT for a graceful stop; a pod that is OOMKilled, SIGKILLed, segmented or
            // partitioned away fires EVT_NODE_FAILED, which is the case that actually matters
            // during a rolling update or a crash.
            //
            // Note this deliberately uses getNodeName(), which is how affinity recipients are
            // addressed, rather than the bare address used for the MembershipEvent below.
            failAffinityCallsTo(getNodeName(leftNode));

            // memberRemoved is deliberately still fired only for a graceful EVT_NODE_LEFT, to
            // keep this change to the affinity cleanup. That the MembershipListeners are never
            // notified when a node crashes looks like a separate pre-existing gap; widening it
            // here would change behaviour for every listener at once.
            if(event.type() != EventType.EVT_NODE_LEFT) {
               return true;
            }

            executor.submit(() -> {
               try {
                  MembershipEvent membershipEvent =
                     new MembershipEvent(IgniteCluster.this, node, client);

                  for(inetsoft.sree.internal.cluster.MembershipListener l : membershipListeners) {
                     l.memberRemoved(membershipEvent);
                  }
               }
               catch(Exception e) {
                  LOG.error("Failed to apply membership event when detected node left event.", e);
               }
            });
         }

         return true;
      }
   }

   /**
    * Event-based cache listener.
    *
    * Implements both IgnitePredicate (for localListen with replicated caches)
    * and IgniteBiPredicate (for remoteListen with partitioned caches).
    */
   static final class CacheEventListenerAdapter<K, V>
      implements IgnitePredicate<CacheEvent>, IgniteBiPredicate<UUID, CacheEvent>
   {
      CacheEventListenerAdapter(String cacheName, ExecutorService executor) {
         this.cacheName = cacheName;
         this.executor = executor;
      }

      @Override
      public boolean apply(CacheEvent event) {
         return handleEvent(event);
      }

      @Override
      public boolean apply(UUID nodeId, CacheEvent event) {
         return handleEvent(event);
      }

      @SuppressWarnings({ "rawtypes", "unchecked" })
      private boolean handleEvent(CacheEvent event) {
         if(!cacheName.equals(event.cacheName())) {
            return true;
         }

         EntryEvent entryEvent = new EntryEvent<>(
            cacheName, (K) event.key(), (V) event.oldValue(), (V) event.newValue());

         if(event.type() == EventType.EVT_CACHE_OBJECT_PUT) {
            if(event.oldValue() == null) {
               dispatch(() -> listeners.forEach(l -> l.entryAdded(entryEvent)));
            }
            else {
               dispatch(() -> listeners.forEach(l -> l.entryUpdated(entryEvent)));
            }
         }
         else if(event.type() == EventType.EVT_CACHE_OBJECT_REMOVED) {
            dispatch(() -> listeners.forEach(l -> l.entryRemoved(entryEvent)));
         }
         else if(event.type() == EventType.EVT_CACHE_OBJECT_EXPIRED) {
            // Ignite records EVT_CACHE_OBJECT_EXPIRED with keepBinary=true
            // (GridCacheMapEntry.onExpired), so an expired entry's old value arrives as a
            // BinaryObject, not as the cached type the listeners expect. Passed on as is, it made
            // IgniteSessionRepository.entryExpired() fail its MapSession cast on every TTL expiry,
            // so a session ended by its TTL was never logged out (Bug #77886).
            dispatch(() -> {
               EntryEvent expiredEvent = new EntryEvent<>(
                  cacheName, (K) event.key(), (V) deserialize(event.oldValue()),
                  (V) event.newValue());
               listeners.forEach(l -> l.entryExpired(expiredEvent));
            });
         }

         return true;
      }

      /**
       * Runs a listener notification on the listener executor. A failure is logged here: the
       * {@code Future} returned by {@code submit} is never read, so an exception thrown by a
       * listener was otherwise lost without a trace (Bug #77886).
       */
      private void dispatch(Runnable notification) {
         executor.submit(() -> {
            try {
               notification.run();
            }
            catch(RuntimeException e) {
               LOG.warn("Failed to handle a cache event for {}", cacheName, e);
            }
         });
      }

      static Object deserialize(Object value) {
         return value instanceof BinaryObject binary ? binary.deserialize() : value;
      }

      public void addListener(MapChangeListener<K, V> listener) {
         synchronized(listeners) {
            listeners.add(listener);
         }
      }

      public boolean removeListener(MapChangeListener<K, V> listener) {
         synchronized(listeners) {
            listeners.remove(listener);
            return listeners.isEmpty();
         }
      }

      private final String cacheName;
      private final Set<MapChangeListener<K, V>> listeners = new LinkedHashSet<>();
      private final ExecutorService executor;
   }

   private static class CacheEventFilter implements IgnitePredicate<CacheEvent> {
      CacheEventFilter(String cacheName) {
         this.cacheName = cacheName;
      }

      @Override
      public boolean apply(CacheEvent event) {
         return Objects.equals(event.cacheName(), cacheName);
      }

      private final String cacheName;
   }

   /**
    * Node filter that excludes scheduler nodes from holding cache partitions for Spring proxy caches.
    */
   private static final class SpringProxyNodeFilter implements IgnitePredicate<ClusterNode> {
      @Override
      public boolean apply(ClusterNode node) {
         return WEB_SERVER_NODE_FILTER.apply(node);
      }
   }

   private static final class RebalanceListenerAdapter
      implements IgniteBiPredicate<UUID, CacheRebalancingEvent>
   {
      RebalanceListenerAdapter(CacheRebalanceListener listener) {
         this.listener = listener;
      }

      @Override
      public boolean apply(UUID nodeId, CacheRebalancingEvent event) {
         if(event.type() == EventType.EVT_CACHE_REBALANCE_STOPPED) {
            CacheRebalanceEvent newEvent = new CacheRebalanceEvent(
               this, event.cacheName(), event.timestamp(), event.partition());
            listener.cacheRebalanced(newEvent);
         }

         return true;
      }

      private final CacheRebalanceListener listener;
   }

   private static class RebalanceEventFilter implements IgnitePredicate<CacheRebalancingEvent> {
      public RebalanceEventFilter(String cacheName) {
         this.cacheName = cacheName;
      }

      @Override
      public boolean apply(CacheRebalancingEvent event) {
         return Objects.equals(event.cacheName(), cacheName);
      }

      private final String cacheName;
   }

   private static class LockInfo {
      public LockInfo() {
         this.threadId = Thread.currentThread().threadId();
         this.lockTime = System.currentTimeMillis();
         this.stackTrace = Thread.currentThread().getStackTrace();
      }

      @Override
      public String toString() {
         return "LockInfo{" +
            "threadId=" + threadId +
            ", lockTime=" + lockTime +
            ", stackTrace=" + Arrays.stream(stackTrace).map(Objects::toString)
            .collect(Collectors.joining("\n", "\n", "")) +
            '}';
      }

      private final long threadId;
      private final long lockTime;
      private final StackTraceElement[] stackTrace;
   }

   private static class IgniteTaskFuture<T> implements Supplier<T> {
      public IgniteTaskFuture(Ignite igniteInstance, ClusterGroup clusterGroup, Callable<T> task,
                              int level)
      {
         this.igniteInstance = igniteInstance;
         this.clusterGroup = clusterGroup;
         this.task = new IgniteTaskCallable<>(task, level);
      }

      @Override
      public T get() {
         return getIgniteCompute(igniteInstance, clusterGroup, task.level).call(task);
      }

      private final Ignite igniteInstance;
      private final ClusterGroup clusterGroup;
      private final IgniteTaskCallable<T> task;
   }

   private static class IgniteFutureWrapper<T> implements Future<T> {
      private final IgniteFuture<T> igniteFuture;

      public IgniteFutureWrapper(IgniteFuture<T> igniteFuture) {
         this.igniteFuture = igniteFuture;
      }

      @Override
      public boolean cancel(boolean mayInterruptIfRunning) {
         return igniteFuture.cancel();
      }

      @Override
      public boolean isCancelled() {
         return igniteFuture.isCancelled();
      }

      @Override
      public boolean isDone() {
         return igniteFuture.isDone();
      }

      @Override
      public T get() throws InterruptedException, ExecutionException {
         try {
            return igniteFuture.get();
         }
         catch(IgniteInterruptedException e) {
            Thread.currentThread().interrupt();
            InterruptedException ie = new InterruptedException(e.getMessage());
            ie.initCause(e);
            throw ie;
         }
         catch(Exception e) {
            throw new ExecutionException(e);
         }
      }

      @Override
      public T get(long timeout, TimeUnit unit)
         throws InterruptedException, ExecutionException, java.util.concurrent.TimeoutException
      {
         try {
            return igniteFuture.get(timeout, unit);
         }
         catch(IgniteFutureTimeoutException e) {
            java.util.concurrent.TimeoutException te = new java.util.concurrent.TimeoutException(e.getMessage());
            te.initCause(e);
            throw te;
         }
         catch(IgniteInterruptedException e) {
            Thread.currentThread().interrupt();
            InterruptedException ie = new InterruptedException(e.getMessage());
            ie.initCause(e);
            throw ie;
         }
         catch(Exception e) {
            throw new ExecutionException(e);
         }
      }
   }

   private static class IgniteTaskCallable<T> implements IgniteCallable<T> {
      public IgniteTaskCallable(Callable<T> task) {
         this(task, 0);
      }

      public IgniteTaskCallable(Callable<T> task, int level) {
         this.task = task;
         this.level = level;
      }

      @Override
      public T call() throws Exception {
         try {
            TASK_EXECUTE_LEVEL.set(level);
            return task.call();
         }
         finally {
            TASK_EXECUTE_LEVEL.remove();
         }
      }

      private final Callable<T> task;
      private final int level;
   }

   private final class ServiceTaskResultListener implements IgniteBiPredicate<UUID, Serializable> {
      @Override
      public boolean apply(UUID nodeId, Serializable message) {
         if(message instanceof ServiceTaskResult result) {
            CompletableFuture<Serializable> future = pendingServiceTasks.remove(result.getTaskId());

            if(future != null) {
               if(result.isSuccess()) {
                  future.complete(result.getResult());
               }
               else {
                  future.completeExceptionally(result.getException());
               }
            }
         }

         return true; // keep listening
      }
   }

}
