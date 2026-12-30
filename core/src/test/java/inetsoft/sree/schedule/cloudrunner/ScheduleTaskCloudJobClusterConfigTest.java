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
package inetsoft.sree.schedule.cloudrunner;

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.test.*;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.config.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.quartz.*;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #78107: the cloud runner's cluster node is built from the {@code ClusterConfig} that
 * {@link ScheduleTaskCloudJob} publishes in the {@code cloud.runner.config} map, so the server's
 * {@code cluster.failureDetectionTimeout} must be copied into it, both when the runner config is
 * first created and when an existing one is updated. Bug #85244: the same goes for
 * {@code cluster.tlsDisabled}, or the runner refuses to start under an exempted server.
 *
 * <p>The real {@code execute()} is driven with a mock {@link Cluster}. No cloud job factory matches
 * the configured runner type and the task timeout is 1 ms, so {@code execute()} publishes the
 * runner config and then times out without starting anything.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ScheduleTaskCloudJobClusterConfigTest {
   @TempDir
   Path tempDir;

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() {
      cluster = mock(Cluster.class);
      configMap = mock(DistributedMap.class);
      when(cluster.getLock(anyString())).thenReturn(new ReentrantLock());
      when(cluster.<String, InetsoftConfig>getMap("cloud.runner.config")).thenReturn(configMap);
      when(cluster.getClusterAddresses()).thenReturn(List.of());

      serverConfig = InetsoftConfig.createDefault(tempDir);
      serverConfig.setCluster(new ClusterConfig());
      CloudRunnerConfig cloudRunner = new CloudRunnerConfig();
      cloudRunner.setType("noFactory78107");
      serverConfig.setCloudRunner(cloudRunner);

      PropertiesEngine properties = mock(PropertiesEngine.class);
      when(properties.getProperty(eq("schedule.task.timeout"), anyBoolean())).thenReturn("1");

      ApplicationContext appContext = mock(ApplicationContext.class);
      when(appContext.getBean(Cluster.class)).thenReturn(cluster);
      when(appContext.getBean(InetsoftConfig.class)).thenReturn(serverConfig);
      when(appContext.getBean(PropertiesEngine.class)).thenReturn(properties);

      savedAppContext = ConfigurationContext.getContext().getApplicationContext();
      ConfigurationContext.getContext().setApplicationContext(appContext);
   }

   @AfterEach
   void tearDown() {
      ConfigurationContext.getContext().setApplicationContext(savedAppContext);
   }

   @Test
   void newRunnerConfigCopiesFailureDetectionTimeout() {
      when(configMap.containsKey("config")).thenReturn(false);
      serverConfig.getCluster().setFailureDetectionTimeout(30_000L);

      execute();

      ArgumentCaptor<InetsoftConfig> captor = ArgumentCaptor.forClass(InetsoftConfig.class);
      verify(configMap).put(eq("config"), captor.capture());
      ClusterConfig runnerCluster = captor.getValue().getCluster();
      assertTrue(runnerCluster.isClientMode());
      assertEquals(Long.valueOf(30_000L), runnerCluster.getFailureDetectionTimeout());
   }

   @Test
   void existingRunnerConfigTakesTheServersCurrentTimeout() {
      InetsoftConfig runnerConfig = new InetsoftConfig();
      runnerConfig.setCluster(new ClusterConfig());
      runnerConfig.getCluster().setFailureDetectionTimeout(45_000L);
      when(configMap.containsKey("config")).thenReturn(true);
      when(configMap.get("config")).thenReturn(runnerConfig);

      serverConfig.getCluster().setFailureDetectionTimeout(20_000L);
      execute();
      assertEquals(Long.valueOf(20_000L), runnerConfig.getCluster().getFailureDetectionTimeout());

      // the server no longer sets it, so the runner goes back to the Ignite default too
      serverConfig.getCluster().setFailureDetectionTimeout(null);
      execute();
      assertNull(runnerConfig.getCluster().getFailureDetectionTimeout());
   }

   @Test
   void newRunnerConfigCopiesTlsDisabled() {
      when(configMap.containsKey("config")).thenReturn(false);
      serverConfig.getCluster().setTlsDisabled(true);

      execute();

      ArgumentCaptor<InetsoftConfig> captor = ArgumentCaptor.forClass(InetsoftConfig.class);
      verify(configMap).put(eq("config"), captor.capture());
      assertTrue(captor.getValue().getCluster().isTlsDisabled());
   }

   @Test
   void existingRunnerConfigTakesTheServersCurrentTlsDisabled() {
      InetsoftConfig runnerConfig = new InetsoftConfig();
      runnerConfig.setCluster(new ClusterConfig());
      when(configMap.containsKey("config")).thenReturn(true);
      when(configMap.get("config")).thenReturn(runnerConfig);

      serverConfig.getCluster().setTlsDisabled(true);
      execute();
      assertTrue(runnerConfig.getCluster().isTlsDisabled());

      serverConfig.getCluster().setTlsDisabled(false);
      execute();
      assertFalse(runnerConfig.getCluster().isTlsDisabled());
   }

   @Test
   void newRunnerConfigHasNoCertificateAuthority() throws Exception {
      when(configMap.containsKey("config")).thenReturn(false);
      setCertificateAuthority(serverConfig.getCluster());

      execute();

      ArgumentCaptor<InetsoftConfig> captor = ArgumentCaptor.forClass(InetsoftConfig.class);
      verify(configMap).put(eq("config"), captor.capture());
      assertNoCertificateAuthority(captor.getValue());
   }

   /**
    * The files are only on the server, so they must not be read into the published config either.
    */
   @Test
   void newRunnerConfigHasNoCertificateAuthorityFromFiles() throws Exception {
      when(configMap.containsKey("config")).thenReturn(false);
      ClusterConfig cluster = serverConfig.getCluster();
      cluster.setCaKeyFile(write("ca.key", CA_KEY));
      cluster.setCaKeyPasswordFile(write("ca.password", CA_PASSWORD));
      cluster.setCaCertificateFile(write("ca.crt", CA_CERTIFICATE));

      execute();

      ArgumentCaptor<InetsoftConfig> captor = ArgumentCaptor.forClass(InetsoftConfig.class);
      verify(configMap).put(eq("config"), captor.capture());
      assertNoCertificateAuthority(captor.getValue());
   }

   /**
    * An older server published the CA key and its password.
    */
   @Test
   void certificateAuthorityIsRemovedFromAnExistingRunnerConfig() throws Exception {
      InetsoftConfig runnerConfig = InetsoftConfig.createDefault(tempDir);
      runnerConfig.setCluster(new ClusterConfig());
      setCertificateAuthority(runnerConfig.getCluster());
      setCertificateAuthority(serverConfig.getCluster());
      when(configMap.containsKey("config")).thenReturn(true);
      when(configMap.get("config")).thenReturn(runnerConfig);

      execute();

      verify(configMap).put("config", runnerConfig);
      assertNoCertificateAuthority(runnerConfig);
   }

   private static void setCertificateAuthority(ClusterConfig cluster) {
      cluster.setCaKey(CA_KEY);
      cluster.setCaKeyFile("ca-secret-85244.key");
      cluster.setCaKeyPassword(CA_PASSWORD);
      cluster.setCaKeyPasswordFile("ca-secret-85244.password");
      cluster.setCaCertificate(CA_CERTIFICATE);
      cluster.setCaCertificateFile("ca-secret-85244.crt");
   }

   private String write(String name, String content) throws IOException {
      return Files.writeString(tempDir.resolve(name), content).toString();
   }

   private static void assertNoCertificateAuthority(InetsoftConfig config) throws IOException {
      ClusterConfig cluster = config.getCluster();
      assertNull(cluster.getCaKey());
      assertNull(cluster.getCaKeyFile());
      assertNull(cluster.getCaKeyPassword());
      assertNull(cluster.getCaKeyPasswordFile());
      assertNull(cluster.getCaCertificate());
      assertNull(cluster.getCaCertificateFile());

      ByteArrayOutputStream buffer = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(buffer)) {
         out.writeObject(cluster);
      }

      assertFalse(buffer.toString(StandardCharsets.ISO_8859_1).contains("ca-secret-85244"));
   }

   private void execute() {
      JobDetail detail = JobBuilder.newJob(ScheduleTaskCloudJob.class)
         .withIdentity(TASK, "test")
         .build();
      detail.getJobDataMap().put(ScheduleTask.class.getName(), new ScheduleTask(TASK));
      JobExecutionContext context = mock(JobExecutionContext.class);
      when(context.getJobDetail()).thenReturn(detail);

      JobExecutionException e = assertThrows(
         JobExecutionException.class, () -> new ScheduleTaskCloudJob().execute(context));
      // the timeout message must reach the job listener unwrapped (Bug #81693)
      assertTrue(String.valueOf(e.getMessage()).contains("timed out"), e.toString());
   }

   private static final String TASK = "org~;admin:T";
   // no PEM text, nothing may read these before they are dropped
   private static final String CA_KEY = "key ca-secret-85244";
   private static final String CA_PASSWORD = "password ca-secret-85244";
   private static final String CA_CERTIFICATE = "certificate ca-secret-85244";

   private Cluster cluster;
   private DistributedMap<String, InetsoftConfig> configMap;
   private InetsoftConfig serverConfig;
   private ApplicationContext savedAppContext;
}
