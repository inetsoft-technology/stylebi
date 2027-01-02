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
package inetsoft.sree.schedule.jobstore;

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.schedule.*;
import inetsoft.sree.schedule.cloudrunner.CloudJobResult;
import inetsoft.sree.schedule.cloudrunner.ScheduleTaskCloudJob;
import inetsoft.sree.schedule.quartz.TimeConditionTriggerImpl;
import inetsoft.sree.security.*;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.ThreadContext;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.junit.jupiter.api.*;
import org.quartz.*;
import org.quartz.impl.DirectSchedulerFactory;
import org.quartz.simpl.SimpleThreadPool;
import org.quartz.spi.OperableTrigger;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.Field;
import java.security.Principal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85842: the run of a cloud runner task whose launching node left the cluster is completed by
 * a surviving node from the result of its container.
 *
 * <p>Each node is a real {@link ClusterJobStore} and Quartz scheduler on one cluster whose maps hand
 * out copies, like Ignite's. The schedulers are not started: the launching node fires its trigger
 * through its store, as its scheduler thread would, and then waits for no result.
 */
@Tag("core")
class CloudRunRecoveryTest {
   @BeforeEach
   void setUp() throws Exception {
      savedAppContext = ConfigurationContext.getContext().getApplicationContext();
      savedPrincipal = ThreadContext.getContextPrincipal();
      auditField = Audit.class.getDeclaredField("INSTANCE");
      auditField.setAccessible(true);
      originalAudit = (Audit) auditField.get(null);
      auditField.set(null, new Audit() {
         @Override
         public void auditAction(ActionRecord record, Principal principal) {
            records.add(record);
         }
      });

      cluster = new ClusterJobStoreTriggerReleaseTest.IgniteLikeCluster();
      installContext();
      launcher = startNode(LAUNCHER);
   }

   @AfterEach
   void tearDown() throws Exception {
      recoveries.forEach(CloudRunRecovery::close);

      for(org.quartz.Scheduler scheduler : schedulers) {
         scheduler.shutdown();
      }

      auditField.set(null, originalAudit);
      ConfigurationContext.getContext().setApplicationContext(savedAppContext);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   /**
    * The result arrives before the cluster has dropped the node that launched the run.
    */
   @Test
   void runIsCompletedOnceAfterTheLauncherLeaves() throws Exception {
      Node survivor1 = startNode("node-B");
      Node survivor2 = startNode("node-C");
      recover(survivor1);
      recover(survivor2);
      JobDetail job = storeJob(task());
      Trigger trigger1 = storeTrigger(job, 1);
      Trigger trigger2 = storeTrigger(job, 2);
      OperableTrigger fired = fire(launcher, trigger1);

      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));
      await().atMost(WAIT).until(() -> results().containsKey(fired.getFireInstanceId()));
      Thread.sleep(QUIET);

      assertTrue(records.isEmpty(), "completed although the launcher is in the cluster");
      assertEquals(LAUNCHER, runs().get(job.getKey()).getOwnerNode());
      assertTrue(acquire(survivor1).isEmpty(), "sibling fired during the run");

      cluster.nodeIds.remove(LAUNCHER);
      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      Thread.sleep(QUIET);

      assertEquals(1, records.size(), "not exactly one finish record");
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, records.get(0).getActionStatus());
      assertEquals(TASK, records.get(0).getObjectName());
      verify(dao, times(1)).setStatus(eq(TASK), eq(inetsoft.sree.schedule.Scheduler.Status.FINISHED), anyLong(),
                                      anyLong(), isNull(), eq(false));
      assertNull(triggers().get(trigger1.getKey()), "run once trigger was not removed");
      assertTrue(results().isEmpty(), "the result was kept");
      assertEquals(List.of(trigger2.getKey()),
                   acquire(survivor1).stream().map(Trigger::getKey).toList());
   }

   @Test
   void resultReceivedAfterTheLauncherLeftCompletesTheRun() throws Exception {
      recover(startNode("node-B"));
      JobDetail job = storeJob(task());
      OperableTrigger fired = fire(launcher, storeTrigger(job, 1));
      cluster.nodeIds.remove(LAUNCHER);

      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      assertEquals(1, records.size());
   }

   @Test
   void onlyOneNodeClaimsAnAbandonedRun() throws Exception {
      Node survivor1 = startNode("node-B");
      Node survivor2 = startNode("node-C");
      JobDetail job = storeJob(task());
      String id = fire(launcher, storeTrigger(job, 1)).getFireInstanceId();

      assertNull(survivor1.store.claimAbandonedRun(job.getKey(), id), "claimed from a live owner");
      cluster.nodeIds.remove(LAUNCHER);
      RunningJob before = runs().get(job.getKey());

      ExecutorService executor = Executors.newFixedThreadPool(2);

      try {
         CyclicBarrier barrier = new CyclicBarrier(2);
         List<Future<RunningJob>> claims = new ArrayList<>();

         for(Node node : List.of(survivor1, survivor2)) {
            claims.add(executor.submit(() -> {
               barrier.await(5, TimeUnit.SECONDS);
               return node.store.claimAbandonedRun(job.getKey(), id);
            }));
         }

         int claimed = 0;

         for(Future<RunningJob> claim : claims) {
            claimed += claim.get(5, TimeUnit.SECONDS) == null ? 0 : 1;
         }

         assertEquals(1, claimed);
      }
      finally {
         executor.shutdownNow();
      }

      RunningJob after = runs().get(job.getKey());
      assertEquals(before.getFireInstanceId(), after.getFireInstanceId());
      assertEquals(before.getStartTime(), after.getStartTime());
      assertNotEquals(LAUNCHER, after.getOwnerNode());
   }

   /**
    * A node that claimed a run and left before completing it does not strand it.
    */
   @Test
   void runClaimedByANodeThatLeftIsCompletedByAnother() throws Exception {
      Node claimer = startNode("node-B");
      Node survivor = startNode("node-C");
      JobDetail job = storeJob(task());
      String id = fire(launcher, storeTrigger(job, 1)).getFireInstanceId();
      cluster.nodeIds.remove(LAUNCHER);
      assertNotNull(claimer.store.claimAbandonedRun(job.getKey(), id));
      cluster.nodeIds.remove("node-B");

      recover(survivor);
      broadcast(new CloudJobResult(TASK, true, "ok", id));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      assertEquals(1, records.size());
   }

   @Test
   void failedResultAndResultWithoutExecutionIdAreIgnored() throws Exception {
      recover(startNode("node-B"));
      JobDetail job = storeJob(task());
      String id = fire(launcher, storeTrigger(job, 1)).getFireInstanceId();
      cluster.nodeIds.remove(LAUNCHER);

      broadcast(new CloudJobResult(TASK, false, "attempt failed", id));
      broadcast(new CloudJobResult(TASK, true, "old runner"));
      Thread.sleep(QUIET);

      assertTrue(results().isEmpty());
      assertTrue(records.isEmpty());
      assertEquals(LAUNCHER, runs().get(job.getKey()).getOwnerNode());
   }

   @Test
   void resultOfAnEarlierRunLeavesTheCurrentRunAlone() throws Exception {
      Node survivor = startNode("node-B");
      recover(survivor);
      JobDetail job = storeJob(task());
      fire(launcher, storeTrigger(job, 1));
      cluster.nodeIds.remove(LAUNCHER);
      RunningJob current = runs().get(job.getKey());

      broadcast(new CloudJobResult(TASK, true, "ok", "an-earlier-run"));
      Thread.sleep(QUIET);

      assertTrue(records.isEmpty());
      assertEquals(current.getFireInstanceId(), runs().get(job.getKey()).getFireInstanceId());
      assertEquals(LAUNCHER, runs().get(job.getKey()).getOwnerNode());
   }

   @Test
   void oldResultsAreDropped() throws Exception {
      recover(startNode("node-B"));
      results().put("handled-by-its-launcher", System.currentTimeMillis() - 3600_000L);

      await().atMost(WAIT).until(() -> results().isEmpty());
   }

   @Test
   void recurringTriggerOfTheRunIsReleased() throws Exception {
      Node survivor = startNode("node-B");
      recover(survivor);
      JobDetail job = storeJob(task());
      TimeConditionTriggerImpl trigger = new ClusterJobStoreTriggerReleaseTest.IntervalTrigger();
      trigger.setName(job.getKey().getName() + "-1");
      trigger.setGroup(inetsoft.sree.schedule.Scheduler.GROUP_NAME);
      trigger.setJobKey(job.getKey());
      trigger.setCondition(TimeCondition.at(1, 0, 0));
      trigger.setStartTime(new Date(System.currentTimeMillis() - 1000));
      trigger.setNextFireTime(trigger.getStartTime());
      launcher.store.storeTrigger(trigger, false);
      OperableTrigger fired = fire(launcher, trigger);
      assertEquals(TriggerState.BLOCKED, triggers().get(trigger.getKey()).getState());

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      await().atMost(WAIT)
         .until(() -> triggers().get(trigger.getKey()).getState() == TriggerState.WAITING);
   }

   @Test
   void runNowRunKeepsTheScheduledStartTime() throws Exception {
      recover(startNode("node-B"));
      JobDetail job = storeJob(task());
      JobDataMap data = new JobDataMap();
      data.put("runNow", true);
      TimeConditionTriggerImpl trigger = trigger(job, 1, TimeCondition.at(new Date()));
      trigger.setJobDataMap(data);
      launcher.store.storeTrigger(trigger, false);
      OperableTrigger fired = fire(launcher, trigger);

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      verify(dao).setStatus(eq(TASK), eq(inetsoft.sree.schedule.Scheduler.Status.FINISHED), anyLong(), anyLong(),
                            isNull(), eq(true));
   }

   @Test
   void runOnceTaskThatIsDeletedAfterItsLastRunIsRemoved() throws Exception {
      recover(startNode("node-B"));
      ScheduleTask task = task();
      task.setDeleteIfNoMoreRun(true);
      JobDetail job = storeJob(task);
      OperableTrigger fired = fire(launcher, storeTrigger(job, 1));

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      assertNull(launcher.store.retrieveJob(job.getKey()), "the job was not removed");
   }

   @Test
   void runOfARemovedTaskWritesNoStatus() throws Exception {
      recover(startNode("node-B"));
      JobDetail job = storeJob(task());
      OperableTrigger fired = fire(launcher, storeTrigger(job, 1));
      launcher.store.markRunOrphaned(job.getKey());
      launcher.store.removeJob(job.getKey());

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      verify(dao, never()).setStatus(any(), any(), anyLong(), anyLong(), any(), anyBoolean());
   }

   @Test
   void dependantTaskIsTriggeredOnce() throws Exception {
      recover(startNode("node-B"));
      recover(startNode("node-C"));
      Map<String, ScheduleStatusDao.Status> statuses = new ConcurrentHashMap<>();
      Map<String, Map<String, Long>> claims = new ConcurrentHashMap<>();
      when(dao.setStatus(any(), any(), anyLong(), anyLong(), any(), anyBoolean()))
         .thenAnswer(inv -> {
            ScheduleStatusDao.Status status = new ScheduleStatusDao.Status();
            status.setStatus(inv.getArgument(1));
            status.setStartTime(inv.getArgument(2));
            status.setEndTime(inv.getArgument(3));
            statuses.put(inv.getArgument(0), status);
            return status;
         });
      when(dao.getStatus(any())).thenAnswer(inv -> statuses.get(inv.<String>getArgument(0)));
      when(dao.getDependantClaim(any()))
         .thenAnswer(inv -> claims.get(inv.<String>getArgument(0)));
      doAnswer(inv -> claims.put(inv.getArgument(0), inv.getArgument(1)))
         .when(dao).setDependantClaim(any(), any());

      ScheduleTask child = new ScheduleTask("child-85842");
      child.setOwner(new IdentityID("scheduler-test", "host"));
      child.addCondition(new CompletionCondition(TASK));
      JobDataMap data = new JobDataMap();
      data.put(ScheduleTask.class.getName(), child);
      JobKey childKey = new JobKey(child.getTaskId(), inetsoft.sree.schedule.Scheduler.GROUP_NAME);
      launcher.store.storeJob(JobBuilder.newJob(ScheduleTaskCloudJob.class)
                                 .withIdentity(childKey)
                                 .storeDurably()
                                 .usingJobData(data)
                                 .build(), false);
      JobDetail job = storeJob(task());
      OperableTrigger fired = fire(launcher, storeTrigger(job, 1));

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      Thread.sleep(QUIET);
      assertEquals(1, launcher.store.getTriggersForJob(childKey).size(),
                   "the dependant was not triggered exactly once");
   }

   /**
    * The recovery thread has no principal of its own, so the record takes the task's organization.
    */
   @Test
   void finishRecordIsInTheTasksOrganization() throws Exception {
      recover(startNode("node-B"));
      ScheduleTask task = task();
      task.setOwner(new IdentityID("scheduler-test", "orgb"));
      JobDetail job = storeJob(task);
      OperableTrigger fired = fire(launcher, storeTrigger(job, 1));
      ThreadContext.setContextPrincipal(null);

      cluster.nodeIds.remove(LAUNCHER);
      broadcast(new CloudJobResult(TASK, true, "ok", fired.getFireInstanceId()));

      await().atMost(WAIT).until(() -> !runs().containsKey(job.getKey()));
      assertEquals(1, records.size());
      assertEquals("orgb", records.get(0).getResourceOrganization());
   }

   private ScheduleTask task() {
      ScheduleTask task = new ScheduleTask(TASK);
      task.setOwner(new IdentityID("scheduler-test", "host"));
      return task;
   }

   private JobDetail storeJob(ScheduleTask task) throws Exception {
      JobDataMap data = new JobDataMap();
      data.put(ScheduleTask.class.getName(), task);
      JobDetail job = JobBuilder.newJob(ScheduleTaskCloudJob.class)
         .withIdentity(TASK, inetsoft.sree.schedule.Scheduler.GROUP_NAME)
         .storeDurably(!task.isDeleteIfNoMoreRun())
         .usingJobData(data)
         .build();
      launcher.store.storeJob(job, false);
      return job;
   }

   private static TimeConditionTriggerImpl trigger(JobDetail job, int index,
                                                   TimeCondition condition)
   {
      long time = System.currentTimeMillis() - 1000 + index;
      TimeConditionTriggerImpl trigger = new TimeConditionTriggerImpl();
      trigger.setName(job.getKey().getName() + "-" + index);
      trigger.setGroup(inetsoft.sree.schedule.Scheduler.GROUP_NAME);
      trigger.setJobKey(job.getKey());
      trigger.setCondition(condition);
      trigger.setStartTime(new Date(time));
      trigger.computeFirstFireTime(null);
      trigger.setNextFireTime(new Date(time));
      return trigger;
   }

   private Trigger storeTrigger(JobDetail job, int index) throws Exception {
      TimeConditionTriggerImpl trigger =
         trigger(job, index, TimeCondition.at(new Date(System.currentTimeMillis() - 1000)));
      launcher.store.storeTrigger(trigger, false);
      return trigger;
   }

   /**
    * Fires a stored trigger on a node, as its scheduler thread would.
    */
   private OperableTrigger fire(Node node, Trigger trigger) throws Exception {
      TriggerWrapper stored = triggers().get(trigger.getKey());
      OperableTrigger acquired = (OperableTrigger) stored.trigger.clone();
      acquired.setFireInstanceId("run-" + trigger.getKey().getName());
      triggers().put(trigger.getKey(), TriggerWrapper.newOwnedTriggerWrapper(
         acquired, TriggerState.ACQUIRED, node.id, node.id, "test-"));
      assertNotNull(node.store.triggersFired(List.of(acquired)).get(0).getTriggerFiredBundle(),
                    "the trigger did not fire");
      return acquired;
   }

   private List<OperableTrigger> acquire(Node node) throws Exception {
      return node.store.acquireNextTriggers(System.currentTimeMillis() + 1000, 10, 0L);
   }

   private void broadcast(CloudJobResult result) {
      cluster.sendMessage(result);
   }

   private DistributedMap<JobKey, RunningJob> runs() {
      return cluster.getReplicatedMap("jobstore.runningJobs");
   }

   private DistributedMap<TriggerKey, TriggerWrapper> triggers() {
      return cluster.getReplicatedMap("jobstore.triggersByKey");
   }

   private DistributedMap<String, Long> results() {
      return cluster.getReplicatedMap(CloudRunRecovery.RESULTS_MAP);
   }

   private Node startNode(String id) throws Exception {
      String name = "recovery-" + id + "-" + UUID.randomUUID();
      ClusterJobStore store = new ClusterJobStore() {
         @Override
         String getLocalNodeId() {
            return id;
         }

         @Override
         String getLocalMember() {
            return id;
         }
      };
      cluster.nodeIds.add(id);
      DirectSchedulerFactory factory = DirectSchedulerFactory.getInstance();
      factory.createScheduler(name, id, new SimpleThreadPool(1, Thread.NORM_PRIORITY), store,
                              null, 0, 2000, -1);
      org.quartz.Scheduler scheduler = factory.getScheduler(name);
      schedulers.add(scheduler);
      return new Node(id, scheduler, store);
   }

   private void recover(Node node) {
      CloudRunRecovery recovery = new CloudRunRecovery(node.scheduler, node.store, INTERVAL);
      recoveries.add(recovery);
      recovery.start();
   }

   private void installContext() {
      SecurityEngine engine = mock(SecurityEngine.class);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(engine.getSecurityProvider()).thenReturn(provider);
      AuthenticationProvider authentication = mock(AuthenticationProvider.class);
      when(provider.getAuthenticationProvider()).thenReturn(authentication);
      when(provider.getOrganization(any())).thenAnswer(
         inv -> new Organization((String) inv.getArgument(0)));
      when(authentication.getOrganization(any())).thenAnswer(
         inv -> new Organization((String) inv.getArgument(0)));

      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(any(), any())).thenReturn("test-session-id");

      PropertiesEngine properties = mock(PropertiesEngine.class);
      when(properties.getProperty(eq("local.host.name"))).thenReturn("localhost");
      when(properties.getProperty(eq("local.host.name"), anyBoolean())).thenReturn("localhost");
      when(properties.getProperty(eq("local.host.name"), anyBoolean(), anyBoolean()))
         .thenReturn("localhost");
      when(properties.getProperty(any(String.class), any(String.class), anyBoolean()))
         .thenAnswer(inv -> inv.getArgument(1));

      LicenseManager licenseManager = mock(LicenseManager.class);
      when(licenseManager.getAvailableCpuCount()).thenReturn(2);
      dao = mock(ScheduleStatusDao.class);

      ApplicationContext context = mock(ApplicationContext.class);
      when(context.getBean(Cluster.class)).thenReturn(cluster);
      when(context.getBean(SecurityEngine.class)).thenReturn(engine);
      when(context.getBean(XSessionService.class)).thenReturn(sessionService);
      when(context.getBean(PropertiesEngine.class)).thenReturn(properties);
      when(context.getBean(LicenseManager.class)).thenReturn(licenseManager);
      when(context.getBean(ScheduleStatusDao.class)).thenReturn(dao);
      ConfigurationContext.getContext().setApplicationContext(context);
   }

   private record Node(String id, org.quartz.Scheduler scheduler, ClusterJobStore store) {}

   private static final String LAUNCHER = "node-A";
   private static final String TASK = "task-85842";
   private static final long INTERVAL = 100;
   private static final long QUIET = 6 * INTERVAL;
   private static final Duration WAIT = Duration.ofSeconds(10);

   private final List<ActionRecord> records = new CopyOnWriteArrayList<>();
   private final List<org.quartz.Scheduler> schedulers = new ArrayList<>();
   private final List<CloudRunRecovery> recoveries = new ArrayList<>();
   private ClusterJobStoreTriggerReleaseTest.IgniteLikeCluster cluster;
   private Node launcher;
   private ScheduleStatusDao dao;
   private Field auditField;
   private Audit originalAudit;
   private ApplicationContext savedAppContext;
   private Principal savedPrincipal;
}
