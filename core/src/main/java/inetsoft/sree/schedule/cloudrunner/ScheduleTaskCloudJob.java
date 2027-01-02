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

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.util.Tool;
import inetsoft.util.config.*;
import org.quartz.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

@DisallowConcurrentExecution
public class ScheduleTaskCloudJob implements InterruptableJob {
   public ScheduleTaskCloudJob() {
      cluster = Cluster.getInstance();
   }

   @Override
   public void execute(JobExecutionContext context) throws JobExecutionException
   {
      long configuredTimeout = ScheduleTask.getTaskTimeout();
      // a cloud runner task must never wait unbounded, since it consumes billed compute
      timeout = configuredTimeout > 0 ? configuredTimeout : ScheduleTask.DEFAULT_TASK_TIMEOUT;
      createCloudRunnerConfig();

      // Bug #85842, the fire instance id is what the job store records for the run, so another
      // node can tell which run a result belongs to if this node leaves the cluster. It must be
      // set before the task name, which lets interrupt() send a cancel.
      if(context.getFireInstanceId() != null) {
         executionId = context.getFireInstanceId();
      }

      taskName = context.getJobDetail().getKey().getName();

      MessageListener listener = event -> {
         if(event.getMessage() instanceof CloudJobResult jobResult) {
            // the result is broadcast to every node, so it must be matched to this execution and
            // not to any execution of the same task. A result without an execution id comes from
            // a runner that does not know it, and can only be matched by task name.
            if(Tool.equals(taskName, jobResult.getTaskName()) &&
               (jobResult.getExecutionId() == null ||
                  executionId.equals(jobResult.getExecutionId())))
            {
               this.result = jobResult;
               latch.countDown();
            }
         }
      };

      cluster.addMessageListener(listener);

      try {
         CloudRunnerConfig cloudRunnerConfig = InetsoftConfig.getInstance().getCloudRunner();

         for(CloudJobFactory factory : ServiceLoader.load(CloudJobFactory.class)) {
            if(factory != null && factory.getType().equalsIgnoreCase(cloudRunnerConfig.getType())) {
               ScheduleTask task = (ScheduleTask) context.getJobDetail().getJobDataMap()
                  .get(ScheduleTask.class.getName());
               String cycle = null;
               String orgID = null;

               if(task.getCycleInfo() != null) {
                  cycle = task.getCycleInfo().getName();

                  if(cycle != null) {
                     cycle = UriUtils.encode(cycle, StandardCharsets.UTF_8);
                  }

                  orgID = task.getCycleInfo().getOrgId();

                  if(orgID != null) {
                     orgID = UriUtils.encode(orgID, StandardCharsets.UTF_8);
                  }
               }

               // before the job is created, so that an unusable CA fails the task and does not
               // leave a container that cannot connect
               ClusterConfig clusterConfig = InetsoftConfig.getInstance().getCluster();
               RunnerCredential credential = ClusterTls.isEnabled(clusterConfig) ?
                  ClusterTls.issueRunnerCredential(
                     clusterConfig, "cloud-runner-" + executionId, Duration.ofMillis(timeout)) :
                  null;

               job = factory.createCloudJob(
                  UriUtils.encode(taskName, StandardCharsets.UTF_8), cycle, orgID, executionId,
                  credential);
               startJob();
               break;
            }
         }

         if(!latch.await(timeout, TimeUnit.MILLISECONDS)) {
            if(job != null) {
               job.stop();
            }

            throw new JobExecutionException("Scheduled task '" + taskName + "' timed out");
         }

         if(result != null && !result.isSuccess()) {
            throw new JobExecutionException("Scheduled task '" + SUtil.getTaskNameWithoutOrg(taskName)
               + "' failed to complete: " + result.getMessage());
         }
      }
      catch(InterruptedException e) {
         if(!interrupted) {
            throw new JobExecutionException(
               "Scheduled task '" + SUtil.getTaskNameWithoutOrg(taskName) +
                  "' was interrupted unexpectedly", e);
         }
      }
      catch(JobExecutionException e) {
         // already carries the timeout or the runner's failure message; do not wrap it again
         throw e;
      }
      catch(Throwable e) {
         String message =
            "Scheduled task '" + SUtil.getTaskNameWithoutOrg(taskName) + "' failed to complete";

         // these tell what to change, and only the message is shown for the task
         if((e instanceof ClusterTlsException || e instanceof UnsupportedOperationException) &&
            e.getMessage() != null)
         {
            message += ": " + e.getMessage();
         }

         throw new JobExecutionException(message, e);
      }
      finally {
         cluster.removeMessageListener(listener);
         cleanupJob();

         if(interrupted) {
            context.getJobDetail().getJobDataMap().put("inetsoft.cancelled", true);
         }
      }
   }

   /**
    * Starts the job unless the execution was interrupted while it was created. This only returns
    * after start() has, so that the clean up never runs while a container is being started.
    */
   private void startJob() {
      if(interrupted) {
         LOG.debug("Scheduled task {} was cancelled before its cloud job started", taskName);
         return;
      }

      try {
         job.start();
         LOG.debug("Started cloud job: {}", job.getClass().getName());
      }
      finally {
         // interrupt() may have stopped the job before there was a container to stop
         if(interrupted) {
            try {
               job.stop();
            }
            catch(Throwable e) {
               LOG.warn("Failed to stop the cloud job of cancelled task {}", taskName, e);
            }
         }
      }
   }

   private void cleanupJob() {
      if(job != null) {
         try {
            job.cleanup();
         }
         catch(Throwable e) {
            // the task has already ended, its result does not depend on this
            LOG.warn("Failed to clean up after the cloud job of task {}", taskName, e);
         }
      }
   }

   @Override
   public void interrupt() {
      interrupted = true;
      latch.countDown();

      if(taskName != null) {
         try {
            cluster.sendMessage(new CancelCloudJob(taskName, executionId));
         }
         catch(Exception e) {
            LOG.error("Failed to send a cancel cloud job message", e);
         }

         if(job != null) {
            job.stop();
         }
      }
   }

   private void createCloudRunnerConfig() {
      Lock lock = cluster.getLock("cloud.runner.configLock");
      lock.lock();

      try {
         DistributedMap<String, InetsoftConfig> configMap =
            cluster.getMap("cloud.runner.config");
         InetsoftConfig config = InetsoftConfig.getInstance();

         if(!configMap.containsKey("config")) {
            InetsoftConfig runnerConfig = new InetsoftConfig();
            runnerConfig.setVersion(config.getVersion());
            runnerConfig.setPluginDirectory("/var/lib/inetsoft/plugins");
            runnerConfig.setKeyValue(config.getKeyValue());
            runnerConfig.setSecrets((SecretsConfig) config.getSecrets().clone());
            runnerConfig.setAdditionalProperties(config.getAdditionalProperties());

            BlobConfig blobConfig = new BlobConfig();
            blobConfig.setType(config.getBlob().getType());
            blobConfig.setCacheDirectory("/var/lib/inetsoft/blob-cache");
            blobConfig.setCacheMaxSize(config.getBlob().getCacheMaxSize());
            blobConfig.setAzure(config.getBlob().getAzure());
            blobConfig.setFilesystem(config.getBlob().getFilesystem());
            blobConfig.setGcs(config.getBlob().getGcs());
            blobConfig.setS3(config.getBlob().getS3());
            runnerConfig.setBlob(blobConfig);

            ClusterConfig clusterConfig = new ClusterConfig();
            updateClusterConfig(config, clusterConfig);
            runnerConfig.setCluster(clusterConfig);

            ExternalStorageConfig externalConfig = new ExternalStorageConfig();
            externalConfig.setType(config.getExternalStorage().getType());
            externalConfig.setAzure(config.getExternalStorage().getAzure());
            externalConfig.setFilesystem(config.getExternalStorage().getFilesystem());
            externalConfig.setGcs(config.getExternalStorage().getGcs());
            externalConfig.setS3(config.getExternalStorage().getS3());
            runnerConfig.setExternalStorage(externalConfig);

            AuditConfig auditConfig = new AuditConfig();
            auditConfig.setType(config.getAudit().getType());
            auditConfig.setCosmosdb(config.getAudit().getCosmosdb());
            auditConfig.setDatabase(config.getAudit().getDatabase());
            auditConfig.setDynamodb(config.getAudit().getDynamodb());
            auditConfig.setFirestore(config.getAudit().getFirestore());
            auditConfig.setMongo(config.getAudit().getMongo());
            runnerConfig.setAudit(auditConfig);

            // add to distributed map
            configMap.put("config", runnerConfig);
         }
         else {
            InetsoftConfig oldConfig = configMap.get("config");
            ClusterConfig clusterConfig = oldConfig.getCluster();
            updateClusterConfig(config, clusterConfig);
            configMap.put("config", oldConfig);
         }
      }
      finally {
         lock.unlock();
      }
   }

   private void updateClusterConfig(InetsoftConfig config, ClusterConfig clusterConfig) {
      IpFinderConfig ipFinder = config.getCluster().getIpFinder();

      // do not user ip finder for aws, because do not determine the port of server node,
      // registered addresses from aws.elb ip finder, it just use default port.
      if(ipFinder != null && !"aws.elb".equals(ipFinder.getType())) {
         clusterConfig.setIpFinder(config.getCluster().getIpFinder());
      }

      clusterConfig.setTcpEnabled(true);
      clusterConfig.setMulticastEnabled(false);
      clusterConfig.setTcpMembers(cluster.getClusterAddresses().toArray(new String[0]));
      clusterConfig.setClientMode(true);
      clusterConfig.setMinNodes(config.getCluster().getMinNodes());
      clusterConfig.setFailureDetectionTimeout(config.getCluster().getFailureDetectionTimeout());
      // without this a server that is exempt from TLS publishes a config the runner rejects
      clusterConfig.setTlsDisabled(config.getCluster().isTlsDisabled());
      // the runner gets its own certificate and never the CA key. This also cleans an entry that
      // was made by an older server.
      clusterConfig.setCaKey(null);
      clusterConfig.setCaKeyFile(null);
      clusterConfig.setCaKeyPassword(null);
      clusterConfig.setCaKeyPasswordFile(null);
      clusterConfig.setCaCertificate(null);
      clusterConfig.setCaCertificateFile(null);
   }

   // interrupt() is called on another thread than execute()
   private volatile CloudJob job;
   private final Cluster cluster;
   private volatile String taskName;
   // assigned on construction, so that interrupt() never sends a cancel without it. Quartz creates
   // a new job instance for each execution.
   private String executionId = UUID.randomUUID().toString();
   private volatile boolean interrupted = false;
   private CloudJobResult result;
   private final CountDownLatch latch = new CountDownLatch(1);
   private long timeout;
   private static final Logger LOG = LoggerFactory.getLogger(ScheduleTaskCloudJob.class);
}
