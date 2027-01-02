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
package inetsoft.sree.schedule.cloudrunner;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.test.*;
import inetsoft.util.*;
import inetsoft.util.config.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.quartz.*;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import inetsoft.sree.schedule.jobstore.ClusterJobStore;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85244: {@link ScheduleTaskCloudJob} issues a certificate for the cloud runner of each
 * execution, and lets the cloud job clean up however the execution ends. The real
 * {@code execute()} is driven with a mock {@link Cluster} and a cloud job that answers itself.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ScheduleTaskCloudJobCredentialTest {
   @TempDir
   Path tempDir;

   @BeforeAll
   static void createCertificateAuthority() throws Exception {
      ca = TestCertificateAuthority.create(
         "O=Test,CN=Test CA", TestCertificateAuthority.newKeyPair("RSA"), Duration.ofDays(3650));
   }

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() throws Exception {
      current = this;
      cluster = mock(Cluster.class);
      doAnswer(inv -> {
         listener.set(inv.getArgument(0));
         return null;
      }).when(cluster).addMessageListener(any(MessageListener.class));
      when(cluster.getLock(anyString())).thenReturn(new ReentrantLock());
      when(cluster.<String, InetsoftConfig>getMap("cloud.runner.config"))
         .thenReturn(mock(DistributedMap.class));
      when(cluster.getClusterAddresses()).thenReturn(List.of());

      config = InetsoftConfig.createDefault(tempDir);
      config.setCluster(new ClusterConfig());
      ca.configure(config.getCluster(), PASSWORD);
      CloudRunnerConfig cloudRunner = new CloudRunnerConfig();
      cloudRunner.setType(CredentialJobFactory.TYPE);
      config.setCloudRunner(cloudRunner);

      properties = mock(PropertiesEngine.class);
      setTimeout("60000");
      PasswordEncryption encryption = mock(PasswordEncryption.class);
      when(encryption.getSSLCertificateHelper()).thenReturn(new FipsSSLCertificateHelper());

      ApplicationContext appContext = mock(ApplicationContext.class);
      when(appContext.getBean(Cluster.class)).thenReturn(cluster);
      when(appContext.getBean(InetsoftConfig.class)).thenReturn(config);
      when(appContext.getBean(PropertiesEngine.class)).thenReturn(properties);
      when(appContext.getBean(PasswordEncryption.class)).thenReturn(encryption);

      savedAppContext = ConfigurationContext.getContext().getApplicationContext();
      ConfigurationContext.getContext().setApplicationContext(appContext);
   }

   @AfterEach
   void tearDown() {
      ConfigurationContext.getContext().setApplicationContext(savedAppContext);
      current = null;
   }

   /**
    * A timeout of 0 means the default one, because a cloud job never runs without a bound.
    */
   @ParameterizedTest
   @ValueSource(strings = { "60000", "7200000", "0", "-1", "abc" })
   void certificateOutlivesTheTask(String timeoutProperty) {
      setTimeout(timeoutProperty);
      long timeout = "60000".equals(timeoutProperty) || "7200000".equals(timeoutProperty) ?
         Long.parseLong(timeoutProperty) : ScheduleTask.DEFAULT_TASK_TIMEOUT;
      Instant before = Instant.now().minusSeconds(1);

      assertDoesNotThrow(() -> execute());

      assertEquals(1, created);
      assertNotNull(credential);
      Instant end = credential.getNotAfter().toInstant();
      Duration margin = Duration.ofHours(1);
      assertFalse(end.isBefore(before.plusMillis(timeout).plus(margin)), end.toString());
      assertFalse(end.isAfter(Instant.now().plusMillis(timeout).plus(margin)), end.toString());
      assertTrue(credential.toString().contains("CN=cloud-runner-" + executionId),
                 credential.toString());
   }

   /**
    * Bug #85842: the execution id is the fire instance id of the job store, and it is part of the
    * common name of the runner certificate, which may not be longer than 64 characters (RFC 5280,
    * ub-common-name). The id is made by the store itself, so a longer one fails here.
    */
   @Test
   void certificateAcceptsTheFireInstanceIdOfTheJobStore() throws Exception {
      fireInstanceId =
         ReflectionTestUtils.invokeMethod(new ClusterJobStore(), "getFiredTriggerRecordId");

      execute();

      assertEquals(fireInstanceId, executionId);
      // the first certificate of the PEM is the one of the runner
      String pem = credential.toPem();
      X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
         .generateCertificate(new ByteArrayInputStream(
            pem.substring(pem.indexOf("-----BEGIN CERTIFICATE"))
               .getBytes(StandardCharsets.US_ASCII)));
      X500Name subject = new JcaX509CertificateHolder(certificate).getSubject();
      String cn = IETFUtils.valueToString(subject.getRDNs(BCStyle.CN)[0].getFirst().getValue());
      assertEquals("cloud-runner-" + fireInstanceId, cn);
      assertTrue(cn.length() <= 64, cn.length() + " characters: " + cn);
      char[] password = "Test-Master-Password-85842".toCharArray();
      assertEquals(
         credential.toPem(),
         RunnerCredential.decrypt(
            credential.encrypt(password, executionId), password, executionId).toPem());
   }

   @Test
   void noCertificateWithoutTls() {
      config.getCluster().setTlsDisabled(true);
      assertDoesNotThrow(() -> execute());
      assertEquals(1, created);
      assertNull(credential);

      config.setCluster(new ClusterConfig());
      config.getCluster().setTlsDisabled(true);
      assertDoesNotThrow(() -> execute());
      assertEquals(2, created);
      assertNull(credential);
   }

   @Test
   void certificateEndsWithTheCertificateAuthority() throws Exception {
      TestCertificateAuthority ending = TestCertificateAuthority.create(
         "CN=Ending CA", ca.getKeyPair(), Duration.ofMinutes(10));
      ending.configure(config.getCluster(), PASSWORD);
      assertDoesNotThrow(() -> execute());
      assertEquals(ending.getCertificate().getNotAfter(), credential.getNotAfter());
   }

   @Test
   void expiredCertificateAuthorityFailsTheTaskBeforeAContainerStarts() throws Exception {
      TestCertificateAuthority expired = TestCertificateAuthority.create(
         "CN=Old CA", ca.getKeyPair(), Duration.ofMinutes(-1));
      expired.configure(config.getCluster(), PASSWORD);
      JobExecutionException ex = assertThrows(JobExecutionException.class, this::execute);
      assertTrue(ex.getMessage().contains(
         "expired at " + expired.getCertificate().getNotAfter().toInstant()), ex.getMessage());
      assertFalse(ex.getMessage().contains(PASSWORD));
      assertEquals(0, created);
      assertEquals(0, cleanups);
   }

   @ParameterizedTest
   @EnumSource(End.class)
   void cloudJobCleansUpOnce(End value) {
      // no certificate is needed for this
      config.getCluster().setTlsDisabled(true);
      end = value;
      String expected = expectedMessage();
      assertEquals(expected, message(executeAndCatch()));
      assertEquals(1, cleanups);
      assertEquals(value == End.TIMEOUT || value.isCancel(), events.contains("stop"));
      assertEquals(value.isCancel(), isCancelled());
   }

   @Test
   void taskCancelledWhileItsJobIsCreatedDoesNotStart() {
      onCreate = () -> job.interrupt();
      assertDoesNotThrow(() -> execute());
      assertEquals(List.of("cleanup"), events);
      assertTrue(isCancelled());
   }

   /**
    * The first stop comes before there is a container, so it cannot stop anything.
    */
   @Test
   void taskCancelledDuringTheStartStopsTheJobAfterIt() {
      end = End.CANCEL_ON_OTHER_THREAD;
      assertDoesNotThrow(() -> execute());
      assertEquals(List.of("start", "stop", "started", "stop", "cleanup"), events);
      assertTrue(isCancelled());
   }

   @Test
   void factoryWithoutTlsSupportIsNamedInTheMessage() {
      supportsTls = false;
      JobExecutionException ex = assertThrows(JobExecutionException.class, this::execute);
      assertTrue(ex.getMessage().contains(
         "'" + CredentialJobFactory.TYPE + "' does not support a cluster that uses TLS"),
         ex.getMessage());
      assertEquals(List.of(), events);
   }

   @ParameterizedTest
   @EnumSource(End.class)
   void failedCleanupDoesNotChangeTheResult(End value) {
      config.getCluster().setTlsDisabled(true);
      end = value;
      cleanupFails = true;
      Logger logger = (Logger) LoggerFactory.getLogger(ScheduleTaskCloudJob.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);

      try {
         assertEquals(expectedMessage(), message(executeAndCatch()));
      }
      finally {
         logger.detachAppender(appender);
      }

      assertEquals(value.isCancel(), isCancelled());
      assertEquals(1, cleanups);
      assertEquals(1, appender.list.stream()
         .filter(event -> event.getLevel() == Level.WARN)
         .filter(event -> event.getFormattedMessage().contains("Failed to clean up"))
         .count());
   }

   private String expectedMessage() {
      if(end == End.TIMEOUT) {
         setTimeout("50");
      }

      return switch(end) {
         case SUCCESS, CANCEL, CANCEL_ON_OTHER_THREAD -> null;
         case FAILURE -> "the action failed";
         case TIMEOUT -> "timed out";
         case START_FAILS -> "failed to complete";
      };
   }

   /** Reduces a failure to the part that tells the cases apart. */
   private static String message(JobExecutionException ex) {
      if(ex == null) {
         return null;
      }

      for(String text : new String[] { "the action failed", "timed out", "failed to complete" }) {
         if(ex.getMessage().contains(text)) {
            return text;
         }
      }

      return ex.toString();
   }

   private JobExecutionException executeAndCatch() {
      try {
         execute();
         return null;
      }
      catch(JobExecutionException e) {
         return e;
      }
   }

   private void execute() throws JobExecutionException {
      detail = JobBuilder.newJob(ScheduleTaskCloudJob.class)
         .withIdentity(TASK, "test")
         .build();
      detail.getJobDataMap().put(ScheduleTask.class.getName(), new ScheduleTask(TASK));
      JobExecutionContext context = mock(JobExecutionContext.class);
      when(context.getJobDetail()).thenReturn(detail);
      when(context.getFireInstanceId()).thenReturn(fireInstanceId);
      job = new ScheduleTaskCloudJob();
      job.execute(context);
   }

   private boolean isCancelled() {
      return Boolean.TRUE.equals(detail.getJobDataMap().get("inetsoft.cancelled"));
   }

   private void setTimeout(String value) {
      when(properties.getProperty(eq("schedule.task.timeout"), anyBoolean())).thenReturn(value);
   }

   private void sendResult(boolean success) {
      listener.get().messageReceived(new MessageEvent(
         cluster, "container", false,
         new CloudJobResult(TASK, success, success ? "ok" : "the action failed", executionId)));
   }

   private enum End {
      SUCCESS, FAILURE, TIMEOUT, CANCEL, CANCEL_ON_OTHER_THREAD, START_FAILS;

      boolean isCancel() {
         return this == CANCEL || this == CANCEL_ON_OTHER_THREAD;
      }
   }

   /** Found with {@link java.util.ServiceLoader}. */
   public static final class CredentialJobFactory implements CloudJobFactory {
      @Override
      public String getType() {
         return TYPE;
      }

      @Override
      public CloudJob createCloudJob(String taskName, String cycle, String orgID) {
         throw new UnsupportedOperationException();
      }

      @Override
      public CloudJob createCloudJob(String taskName, String cycle, String orgID,
                                     String executionId, RunnerCredential credential)
      {
         if(!current.supportsTls) {
            return CloudJobFactory.super.createCloudJob(
               taskName, cycle, orgID, executionId, credential);
         }

         current.created++;
         current.executionId = executionId;
         current.credential = credential;
         current.onCreate.run();
         return new CredentialJob(current);
      }

      static final String TYPE = "credential85244";
   }

   private record CredentialJob(ScheduleTaskCloudJobCredentialTest test) implements CloudJob {
      @Override
      public void start() {
         test.events.add("start");

         switch(test.end) {
         case SUCCESS -> test.sendResult(true);
         case FAILURE -> test.sendResult(false);
         case CANCEL -> test.job.interrupt();
         case CANCEL_ON_OTHER_THREAD ->
            CompletableFuture.runAsync(test.job::interrupt).orTimeout(30, TimeUnit.SECONDS).join();
         case START_FAILS -> throw new IllegalStateException("cannot start");
         case TIMEOUT -> {
         }
         }

         test.events.add("started");
      }

      @Override
      public void stop() {
         test.events.add("stop");
      }

      @Override
      public void cleanup() {
         test.events.add("cleanup");
         test.cleanups++;

         if(test.cleanupFails) {
            // what a job module with a missing class throws
            throw new NoClassDefFoundError("cannot clean up");
         }
      }
   }

   private static final String TASK = "org~;admin:T";
   private static final String PASSWORD = "Test-Ca-Password-85244";
   private static TestCertificateAuthority ca;
   // the test that the factory, which the ServiceLoader creates, belongs to
   private static ScheduleTaskCloudJobCredentialTest current;

   private final AtomicReference<MessageListener> listener = new AtomicReference<>();
   private Cluster cluster;
   private InetsoftConfig config;
   private PropertiesEngine properties;
   private ApplicationContext savedAppContext;
   private ScheduleTaskCloudJob job;
   private End end = End.SUCCESS;
   private boolean cleanupFails;
   private boolean supportsTls = true;
   private Runnable onCreate = () -> {
   };
   private final List<String> events = new CopyOnWriteArrayList<>();
   private JobDetail detail;
   private int created;
   private int cleanups;
   private String executionId;
   private String fireInstanceId;
   private RunnerCredential credential;
}
