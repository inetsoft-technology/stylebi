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
package inetsoft.sree.schedule.quartz;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.schedule.Scheduler;
import inetsoft.sree.schedule.*;
import inetsoft.sree.schedule.jobstore.ClusterJobStore;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.quartz.*;
import org.quartz.impl.matchers.GroupMatcher;
import org.quartz.listeners.JobListenerSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.locks.Lock;

/**
 * Quartz job listener that updates the status table and handles triggering
 * jobs for tasks that use a completion condition.
 *
 * @since 12.2
 */
public class JobCompletionListener extends JobListenerSupport {
   public JobCompletionListener(String name) {
      if(name == null) {
         throw new IllegalArgumentException("The listener name cannot be null");
      }

      this.name = name;
   }

   @Override
   public String getName() {
      return name;
   }

   @Override
   public void jobToBeExecuted(JobExecutionContext context) {
      try {
         if(!context.getJobDetail().getJobDataMap().containsKey(ScheduleTask.class.getName())) {
            // internal job not added through our scheduler
            return;
         }

         JobKey jobKey = context.getJobDetail().getKey();
         String taskName = jobKey.getName();
         TaskActivity activity = new TaskActivity(taskName);
         Scheduler scheduler = Scheduler.getScheduler();
         Catalog catalog = Catalog.getCatalog();

         boolean runNow = context.getMergedJobDataMap().getBoolean("runNow");
         ScheduleStatusDao dao = ScheduleStatusDao.getInstance();
         dao.setStatus(taskName, Scheduler.Status.STARTED, context.getFireTime().getTime(),
                       0L, null, runNow);
         scheduler.updateRunning(jobKey, activity, null, context, catalog);
         scheduler.updateNextRun(jobKey, activity, true, catalog);
         TaskActivityMessage message = new TaskActivityMessage();
         message.setTaskName(taskName);
         message.setActivity(activity);
         Cluster.getInstance().sendMessage(message);
      }
      catch(Exception e) {
         LOG.warn("Failed to notify cluster of task starting", e);
      }
   }

   @Override
   public void jobWasExecuted(JobExecutionContext context,
                              JobExecutionException jobException)
   {
      if(!context.getJobDetail().getJobDataMap().containsKey(ScheduleTask.class.getName())) {
         // internal job not added through our scheduler
         return;
      }

      JobKey key = context.getJobDetail().getKey();
      String taskName = key.getName();

      long lastRunTime = context.getFireTime().getTime();
      long lastRunEndTime = lastRunTime + context.getJobRunTime();
      String error = null;
      Scheduler.Status status;

      if(Boolean.TRUE.equals(
         context.getJobDetail().getJobDataMap().get("inetsoft.cancelled")))
      {
         status = Scheduler.Status.INTERRUPTED;
      }
      else if(jobException == null) {
         status = Scheduler.Status.FINISHED;
      }
      else {
         status = Scheduler.Status.FAILED;

         StringWriter buffer = new StringWriter();
         PrintWriter writer = new PrintWriter(buffer);
         jobException.printStackTrace(writer); //NOSONAR
         writer.close();
         error = buffer.toString();
      }

      boolean runNow = context.getMergedJobDataMap().getBoolean("runNow");
      Principal principal = null;

      try {
         //Bug #29106, Add record to audit and show it in Schedule History audit report.
         String actionName = ActionRecord.ACTION_NAME_FINISH;
         String objectType = ActionRecord.OBJECT_TYPE_TASK;
         ScheduleTask taskValue = (ScheduleTask)
            context.getJobDetail().getJobDataMap().get(ScheduleTask.class.getName());
         IdentityID owner = taskValue != null ? taskValue.getOwner() : null;
         String addr = Tool.getIP();
         Principal contextPrincipal = ThreadContext.getContextPrincipal();
         Object triggerUser = context.getMergedJobDataMap().get("principal");

         if(triggerUser instanceof Principal) {
            contextPrincipal = (Principal) triggerUser;
         }

         // Bug #40798, don't audit logins for internal tasks
         if(!ScheduleManager.isInternalTask(Objects.requireNonNull(taskValue).getTaskId()) ||
            contextPrincipal == null)
         {
            // Bug #77168, a non-null identity may be an unresolved placeholder kept by
            // ScheduleTask.parseXML (Bug #77120/#77168); with security disabled that
            // placeholder can never be resolved to a real principal, so fall back to the
            // owner instead of building a principal (used for both the audit record below and,
            // via removeTask(), the permission context for deleteIfNoMoreRun cleanup).
            principal = SUtil.getScheduleTaskRunPrincipal(taskValue, addr, true);
         }

         ActionRecord finishActionRecord = SUtil.getActionRecord(
            principal, actionName, taskName, objectType);

         if(principal == null && contextPrincipal != null) {
            String user = SUtil.getUserName(contextPrincipal);
            finishActionRecord.setUserSessionID(user);
            principal = contextPrincipal;
         }

         if(ScheduleManager.isInternalTask(taskValue.getName())) {
            finishActionRecord.setObjectUser(owner.getName());
         }

         if(finishActionRecord != null) {
            String seeScheduleLog = Catalog.getCatalog().getString("em.task.runStatus");
            String actionError = null;

            if(status == Scheduler.Status.FAILED) {
               actionError = jobException.getMessage() + "." + seeScheduleLog;
            }
            else if(status == Scheduler.Status.INTERRUPTED) {
               actionError = Catalog.getCatalog().getString("em.task.stopped");
            }

            finishActionRecord.setActionStatus(status == Scheduler.Status.FINISHED ?
                                                  ActionRecord.ACTION_STATUS_SUCCESS :
                                                  ActionRecord.ACTION_STATUS_FAILURE);
            finishActionRecord.setActionError(status == Scheduler.Status.FINISHED ?
                                                 seeScheduleLog : actionError);
            Audit.getInstance().auditAction(finishActionRecord, principal);
         }

         if(status == Scheduler.Status.FAILED) {
            LOG.debug("Failed to run task " + taskName + ": " + error, jobException);
         }

         // Bug #81647, the task was removed while this run was in progress. The status, the
         // dependants and the deleteIfNoMoreRun cleanup are by task name, so they would act on a
         // task of the same name created since (or leave a status for a task that is gone).
         // Editing a task during a run does not mark the run, so it completes as usual.
         if(isRunOrphaned(context)) {
            LOG.debug("Task {} was removed during its run, not updating its status", taskName);
            return;
         }

         ScheduleStatusDao dao = ScheduleStatusDao.getInstance();
         ScheduleStatusDao.Status newStatus =
            dao.setStatus(taskName, status, lastRunTime, lastRunEndTime, error, runNow);

         try {
            Catalog catalog = Catalog.getCatalog();
            TaskActivity activity = new TaskActivity(taskName);
            Scheduler scheduler = Scheduler.getScheduler();
            scheduler.updateNextRun(key, activity, false, catalog);
            scheduler.updateLastRun(activity, newStatus, catalog);
            TaskActivityMessage message = new TaskActivityMessage();
            message.setTaskName(taskName);
            message.setActivity(activity);
            Cluster.getInstance().sendMessage(message);
         }
         catch(Exception e) {
            LOG.warn("Failed to notify cluster of task completion", e);
         }

         for(JobKey jobKey : context.getScheduler()
             .getJobKeys(GroupMatcher.jobGroupEquals(Scheduler.GROUP_NAME)))
         {
            JobDetail jobDetail = context.getScheduler().getJobDetail(jobKey);

            // Bug #79262, a key listed in the group index with no job (an orphan left by a
            // concurrent replace) must not stop the other dependants from being triggered
            if(jobDetail == null) {
               LOG.warn("Skipping job key {} listed in group {} but with no job detail",
                        jobKey, Scheduler.GROUP_NAME);
               continue;
            }

            ScheduleTask task = (ScheduleTask) jobDetail.getJobDataMap()
               .get(ScheduleTask.class.getName());

            if(task == null) {
               LOG.warn("Skipping job {} with no schedule task", jobKey);
               continue;
            }

            if(!task.isEnabled()) {
               continue;
            }

            boolean isDependant = false;
            List<String> deps = Collections.list(task.getDependency());

            for(String dep : deps) {
               if(dep.equals(taskName)) {
                  isDependant = true;
                  break;
               }
            }

            if(isDependant) {
               isDependant = task.getConditionStream().anyMatch(cond -> cond instanceof CompletionCondition &&
                  ((CompletionCondition) cond).getTaskName().equals(taskName));
            }

            if(isDependant) {
               triggerDependantOnce(context, dao, task, taskName);
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to find dependant tasks", e);
      }

      if(context.getTrigger() instanceof TimeConditionTrigger) {
         TimeCondition condition =
            ((TimeConditionTrigger) context.getTrigger()).getCondition();

         if(condition.getType() == TimeCondition.AT) {
            try {
               unscheduleFiredTrigger(context);
            }
            catch(SchedulerException e) {
               LOG.warn("Failed to remove run once trigger", e);
            }
         }
      }
      else if(context.getTrigger() instanceof SimpleTrigger) {
         try {
            unscheduleFiredTrigger(context);
         }
         catch(SchedulerException ex) {
            LOG.warn("Failed to remove run now trigger", ex);
         }
      }

      ScheduleTask task = (ScheduleTask) context.getJobDetail().getJobDataMap()
         .get(ScheduleTask.class.getName());

      boolean mvStopped = task != null && status == Scheduler.Status.INTERRUPTED &&
         isBackgroundMVTask(task);

      // a stopped task is removed below, so the actions it didn't reach never run
      if(mvStopped) {
         removeMVStatus(task);
      }

      // Bug #81816, a stage 2 background MV task runs only after stage 1 FINISHED, so when stage 1
      // is stopped or fails it can never run and would be left behind for good
      if(task != null && (mvStopped || status == Scheduler.Status.FAILED) &&
         isBackgroundMVTask(task))
      {
         removeUnrunnableDependants(context, taskName, principal);
      }

      if(task != null && (status == Scheduler.Status.FINISHED || mvStopped) &&
         task.isDeleteIfNoMoreRun() && !task.hasNextRuntime(System.currentTimeMillis()))
      {
         removeTask(taskName, principal);
         deleteJob(context, key);
      }
   }

   /**
    * Removes the "Pending" status of the materialized views of a task which will never run.
    */
   private static void removeMVStatus(ScheduleTask task) {
      try {
         Map<String, String> statusMap = Cluster.getInstance().getMap("inetsoft.mv.status.map");

         for(int i = 0; i < task.getActionCount(); i++) {
            if(task.getAction(i) instanceof MVAction action) {
               statusMap.remove(action.getMVName());
            }
         }
      }
      catch(Exception e) {
         // only the displayed status, the tasks must still be removed
         LOG.warn("Failed to clear the materialized view status of " + task.getTaskId(), e);
      }
   }

   private static boolean isBackgroundMVTask(ScheduleTask task) {
      return task.getType() == ScheduleTask.Type.MV_TASK && task.isDeleteIfNoMoreRun() &&
         !task.isEditable();
   }

   private void deleteJob(JobExecutionContext context, JobKey key) {
      try {
         context.getScheduler().deleteJob(key);
      }
      catch(Exception e) {
         LOG.warn("Failed to remove schedule job", e);
      }
   }

   /**
    * Removes the background MV tasks whose only trigger is the completion of the given task,
    * which did not finish.
    */
   private void removeUnrunnableDependants(JobExecutionContext context, String taskName,
                                           Principal principal)
   {
      try {
         for(JobKey jobKey : context.getScheduler()
             .getJobKeys(GroupMatcher.jobGroupEquals(Scheduler.GROUP_NAME)))
         {
            JobDetail jobDetail = context.getScheduler().getJobDetail(jobKey);
            ScheduleTask dependant = jobDetail == null ? null :
               (ScheduleTask) jobDetail.getJobDataMap().get(ScheduleTask.class.getName());

            if(dependant != null && isBackgroundMVTask(dependant) &&
               dependant.getConditionStream().allMatch(cond -> cond instanceof CompletionCondition) &&
               dependant.getConditionStream().anyMatch(cond ->
                  taskName.equals(((CompletionCondition) cond).getTaskName())))
            {
               removeTask(jobKey.getName(), principal);
               deleteJob(context, jobKey);
               removeMVStatus(dependant);
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to remove the dependants of task " + taskName, e);
      }
   }

   /**
    * Triggers a dependant task if every parent has finished since its last run. The check and the
    * trigger are one step under a per-dependant cluster lock, and the parent end times that the
    * trigger consumed are recorded, because a trigger that is only queued has no status yet
    * (Bug #81706). Without it, parents that finish together each see the others finished and
    * each trigger the dependant.
    */
   private void triggerDependantOnce(JobExecutionContext context, ScheduleStatusDao dao,
                                     ScheduleTask task, String taskName)
   {
      String dependantId = task.getTaskId();
      Lock lock = Cluster.getInstance().getLock(DEPENDANT_LOCK_PREFIX + dependantId);
      lock.lock();

      try {
         // Bug #77582, compare the parents against the dependent's last start. The status
         // of the just-finished task is its current run (the STARTED record is written in
         // jobToBeExecuted), so it can't tell whether the other parents finished since.
         ScheduleStatusDao.Status dependantStatus = dao.getStatus(dependantId);
         Map<String, Long> parentEnds = new HashMap<>();
         boolean triggerDependant = task.getConditionStream()
            .filter(cond -> cond instanceof CompletionCondition)
            .map(cond -> ((CompletionCondition) cond).getTaskName())
            .noneMatch(parentTaskName -> {
               ScheduleStatusDao.Status parentStatus = dao.getStatus(parentTaskName);
               Long parentEndTime = null;

               if(parentStatus != null && parentStatus.getStatus() == Scheduler.Status.FINISHED) {
                  parentEndTime = parentStatus.getEndTime();
               }

               if(parentEndTime == null) {
                  // failed or not finished
                  return true;
               }

               parentEnds.put(parentTaskName, parentEndTime);

               // the task that just finished has obviously finished since the dependent's
               // last run, don't compare the times (which may come from different nodes)
               if(parentTaskName.equals(taskName)) {
                  return false;
               }

               // hasn't run since the previous execution of the dependent
               return dependantStatus != null &&
                  dependantStatus.getStartTime() > parentEndTime;
            });

         // already triggered for exactly these parent runs, by another parent's pass whose
         // trigger has not started the dependant yet
         if(triggerDependant && parentEnds.equals(dao.getDependantClaim(dependantId))) {
            LOG.debug("Dependant {} was already triggered for these parent runs", dependantId);
            triggerDependant = false;
         }

         if(triggerDependant) {
            try {
               context.getScheduler().triggerJob(new JobKey(dependantId, Scheduler.GROUP_NAME));
               dao.setDependantClaim(dependantId, parentEnds);
            }
            catch(SchedulerException e) {
               LOG.error("Failed to trigger dependent job '" + dependantId + "'", e);
            }
         }
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * Removes the trigger that fired, but not a trigger stored under the same key since it fired
    * (Bug #81647). Deleting or editing a task during its run stores new triggers under the same
    * keys, which the completion of the old run must not remove.
    */
   private void unscheduleFiredTrigger(JobExecutionContext context) throws SchedulerException {
      TriggerKey triggerKey = context.getTrigger().getKey();
      ClusterJobStore store = ClusterJobStore.forScheduler(context.getScheduler());

      if(store == null) {
         context.getScheduler().unscheduleJob(triggerKey);
         return;
      }

      store.removeTriggerFiredBy(triggerKey, context.getFireInstanceId());
   }

   /**
    * Checks if the task was removed while the run of this execution was in progress.
    */
   private boolean isRunOrphaned(JobExecutionContext context) {
      try {
         ClusterJobStore store = ClusterJobStore.forScheduler(context.getScheduler());
         return store != null &&
            store.isRunOrphaned(context.getJobDetail().getKey(), context.getFireInstanceId());
      }
      catch(SchedulerException | RuntimeException ex) {
         LOG.warn("Failed to check if the task was removed during its run", ex);
         return false;
      }
   }

   private void removeTask(String taskName, Principal principal) {
      Principal oldPrincipal = ThreadContext.getContextPrincipal();

      try {
         if(principal != null) {
            if(principal instanceof XPrincipal) {
               principal = (Principal) Tool.clone(principal);
               ((XPrincipal) principal).setIgnoreLogin(true);
            }

            ThreadContext.setContextPrincipal(principal);
         }

         ScheduleManager.getScheduleManager().removeScheduleTask(taskName, principal);
      }
      catch(Exception e) {
         LOG.warn("Failed to remove schedule task", e);
      }
      finally {
         ThreadContext.setContextPrincipal(oldPrincipal);
      }
   }

   @Override
   public void jobExecutionVetoed(JobExecutionContext context) {
      super.jobExecutionVetoed(context);

      if(!context.getJobDetail().getJobDataMap().containsKey(ScheduleTask.class.getName())) {
         // internal job not added through our scheduler
         return;
      }

      ScheduleStatusDao dao = ScheduleStatusDao.getInstance();
      JobKey key = context.getJobDetail().getKey();
      String taskName = key.getName();

      try {
         Catalog catalog = Catalog.getCatalog();
         TaskActivity activity = new TaskActivity(taskName);
         Scheduler scheduler = Scheduler.getScheduler();
         scheduler.updateNextRun(key, activity, false, catalog);
         scheduler.updateLastRun(activity, dao.getStatus(taskName), catalog);
         TaskActivityMessage message = new TaskActivityMessage();
         message.setTaskName(taskName);
         message.setActivity(activity);
         Cluster.getInstance().sendMessage(message);
      }
      catch(Exception e) {
         LOG.warn("Failed to notify cluster of task veto", e);
      }
   }

   private static class DeleteTask implements Callable<Object>, Serializable {
      public DeleteTask(String taskName, Principal principal) {
         this.taskName = taskName;
         this.principal = principal;
      }

      @Override
      public Object call() {
         try {
            if(principal != null) {
               ThreadContext.setContextPrincipal(principal);
            }

            ScheduleManager.getScheduleManager().removeScheduleTask(taskName, principal);
         }
         catch(Exception e) {
            LOG.warn("Failed to remove schedule task", e);
         }

         return null;
      }

      private final String taskName;
      private final Principal principal;
   }

   private static final String DEPENDANT_LOCK_PREFIX =
      JobCompletionListener.class.getName() + ".dependant.";
   private final String name;
   private static final Logger LOG = LoggerFactory.getLogger(JobCompletionListener.class);
}
