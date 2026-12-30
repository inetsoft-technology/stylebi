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

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.cloudrunner.CloudJobResult;
import inetsoft.sree.schedule.quartz.JobCompletionListener;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import org.quartz.*;
import org.quartz.impl.JobExecutionContextImpl;
import org.quartz.impl.triggers.SimpleTriggerImpl;
import org.quartz.spi.OperableTrigger;
import org.quartz.spi.TriggerFiredBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;

/**
 * Bug #85842, completes the run of a cloud runner task whose launching node left the cluster. Only
 * the launching node waits for the {@link CloudJobResult} of the container, so without this the
 * run has no finish record, its status, dependants and triggers are left as they were, and the
 * other triggers of the task wait until the run's record stops being honoured.
 *
 * <p>Every scheduler node keeps the successful results it receives, keyed by execution id (which
 * is the fire instance id of the run), in a map shared by the cluster. A result whose run is still
 * recorded as owned by a node that left is completed by whichever node claims the record first. A
 * failed result is not acted on, because the platform may still retry the container. A result that
 * the launching node handles itself is dropped when it expires.
 */
public class CloudRunRecovery implements AutoCloseable {
   public CloudRunRecovery(org.quartz.Scheduler scheduler, ClusterJobStore store) {
      this(scheduler, store, CHECK_INTERVAL);
   }

   CloudRunRecovery(org.quartz.Scheduler scheduler, ClusterJobStore store, long checkInterval) {
      this.scheduler = scheduler;
      this.store = store;
      this.checkInterval = checkInterval;
   }

   /**
    * Starts receiving results and checking them.
    */
   public void start() {
      Cluster cluster = Cluster.getInstance();
      results = cluster.getReplicatedMap(RESULTS_MAP);
      executor = Executors.newSingleThreadScheduledExecutor(task -> {
         Thread thread = new Thread(task, "cloud-run-recovery");
         thread.setDaemon(true);
         return thread;
      });
      cluster.addMessageListener(listener);
      // a result usually arrives before the cluster has dropped the node that left, so the results
      // that are kept are checked again
      executor.scheduleWithFixedDelay(
         this::reconcile, checkInterval, checkInterval, TimeUnit.MILLISECONDS);
   }

   @Override
   public void close() {
      if(executor == null) {
         return;
      }

      try {
         Cluster.getInstance().removeMessageListener(listener);
      }
      catch(Exception ex) {
         LOG.debug("Failed to remove the cloud job result listener", ex);
      }

      executor.shutdown();

      try {
         // not interrupted, a run that is being completed should be completed
         if(!executor.awaitTermination(CLOSE_TIMEOUT, TimeUnit.MILLISECONDS)) {
            LOG.warn("A cloud task run is still being completed");
         }
      }
      catch(InterruptedException ex) {
         Thread.currentThread().interrupt();
      }

      executor = null;
   }

   private void messageReceived(MessageEvent event) {
      if(event.getMessage() instanceof CloudJobResult result && result.isSuccess() &&
         result.getExecutionId() != null)
      {
         String executionId = result.getExecutionId();
         long received = System.currentTimeMillis();

         ExecutorService current = executor;

         if(current == null) {
            return;
         }

         try {
            current.execute(() -> {
               try {
                  results.putIfAbsent(executionId, received);
               }
               catch(Exception ex) {
                  LOG.warn("Failed to keep the result of cloud task run {}", executionId, ex);
               }

               reconcile();
            });
         }
         catch(RejectedExecutionException ex) {
            LOG.debug("Stopping, ignored the result of cloud task run {}", executionId, ex);
         }
      }
   }

   /**
    * Completes the runs of the kept results whose launching node left the cluster, and drops the
    * results that are too old to belong to a run that is still waited for.
    */
   void reconcile() {
      try {
         Map<String, Long> pending = new HashMap<>();

         for(Map.Entry<String, Long> entry : results.entrySet()) {
            pending.put(entry.getKey(), entry.getValue());
         }

         if(pending.isEmpty()) {
            return;
         }

         long expired = System.currentTimeMillis() - ClusterJobStore.getCloudRunBound();

         for(Map.Entry<String, Long> entry : pending.entrySet()) {
            try {
               if(entry.getValue() <= expired) {
                  results.remove(entry.getKey());
               }
               else {
                  complete(entry.getKey(), entry.getValue());
               }
            }
            catch(Exception ex) {
               LOG.error("Failed to complete cloud task run {}", entry.getKey(), ex);
            }
         }
      }
      catch(Exception ex) {
         LOG.warn("Failed to check the results of cloud task runs", ex);
      }
   }

   /**
    * Completes a run, if this node can claim it.
    *
    * @param received when its successful result was received.
    */
   private void complete(String executionId, long received) throws Exception {
      Map.Entry<JobKey, RunningJob> entry = store.findRun(executionId);

      if(entry == null) {
         return;
      }

      JobKey jobKey = entry.getKey();
      RunningJob run = store.claimAbandonedRun(jobKey, executionId);

      if(run == null) {
         return;
      }

      LOG.info("Completing the run of cloud task {}, the node that launched it left: {}",
               jobKey.getName(), entry.getValue());

      JobDetail job = store.retrieveJob(jobKey);
      OperableTrigger trigger = getFiredTrigger(run);

      // the job was removed during the run, there is nothing left to record
      if(job == null) {
         store.endRun(jobKey, trigger);
      }
      else {
         Trigger.CompletedExecutionInstruction instruction =
            Trigger.CompletedExecutionInstruction.NOOP;

         try {
            JobExecutionContextImpl context = createContext(job, trigger, run);
            context.setJobRunTime(Math.max(0, received - run.getStartTime()));
            notifyCompleted(context);
            instruction = trigger.executionComplete(context, null);
         }
         finally {
            store.triggeredJobComplete(trigger, job, instruction);
         }
      }

      results.remove(executionId);
   }

   /**
    * Gets a copy of the trigger of a run, as it was fired. The trigger may have been removed or
    * replaced since (the task was edited or deleted), which the completion of the run leaves alone.
    */
   private OperableTrigger getFiredTrigger(RunningJob run) throws JobPersistenceException {
      OperableTrigger trigger = store.retrieveTrigger(run.getTriggerKey());

      if(trigger == null) {
         SimpleTriggerImpl removed = new SimpleTriggerImpl();
         removed.setKey(run.getTriggerKey());
         removed.setStartTime(new Date(run.getStartTime()));
         trigger = removed;
      }
      else {
         trigger = (OperableTrigger) trigger.clone();
      }

      trigger.setFireInstanceId(run.getFireInstanceId());
      return trigger;
   }

   private JobExecutionContextImpl createContext(JobDetail job, OperableTrigger trigger,
                                                 RunningJob run)
   {
      Date fireTime = new Date(run.getStartTime());
      TriggerFiredBundle bundle = new TriggerFiredBundle(
         job, trigger, null, false, fireTime, fireTime, trigger.getPreviousFireTime(),
         trigger.getNextFireTime());
      return new JobExecutionContextImpl(scheduler, bundle, null);
   }

   /**
    * Records the successful completion of a run, as the node that launched it would have.
    */
   private void notifyCompleted(JobExecutionContext context) {
      Principal oldPrincipal = ThreadContext.getContextPrincipal();

      try {
         ScheduleTask task = (ScheduleTask) context.getJobDetail().getJobDataMap()
            .get(ScheduleTask.class.getName());

         // the records take their organization from the thread, which is not a scheduler thread
         // here. Internal tasks have no organization.
         if(task != null && !ScheduleManager.isInternalTask(task.getTaskId())) {
            ThreadContext.setContextPrincipal(
               SUtil.getScheduleTaskRunPrincipal(task, Tool.getIP(), false));
         }

         new JobCompletionListener("CloudRunRecovery").jobWasExecuted(context, null);
      }
      finally {
         ThreadContext.setContextPrincipal(oldPrincipal);
      }
   }

   static final String RESULTS_MAP = "jobstore.cloudResults";
   private static final long CHECK_INTERVAL = TimeUnit.SECONDS.toMillis(10);
   private static final long CLOSE_TIMEOUT = TimeUnit.SECONDS.toMillis(10);
   private static final Logger LOG = LoggerFactory.getLogger(CloudRunRecovery.class);

   private final org.quartz.Scheduler scheduler;
   private final ClusterJobStore store;
   private final long checkInterval;
   private final MessageListener listener = this::messageReceived;
   private Map<String, Long> results;
   private volatile ScheduledExecutorService executor;
}
