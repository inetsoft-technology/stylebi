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

import inetsoft.sree.internal.cluster.ClusterTlsStatus;

import java.io.Serial;
import java.io.Serializable;

public final class HealthStatus implements Serializable {
   public HealthStatus(CacheSwapStatus cacheSwapStatus,
                       DeadlockStatus deadlockStatus,
                       OutOfMemoryStatus outOfMemoryStatus,
                       ReportFailureStatus reportFailureStatus,
                       SchedulerStatus schedulerStatus,
                       SecurityProviderStatus securityProviderStatus,
                       FileSystemStatus fileSystemStatus)
   {
      this(cacheSwapStatus, deadlockStatus, outOfMemoryStatus, reportFailureStatus,
           schedulerStatus, securityProviderStatus, fileSystemStatus, null);
   }

   /**
    * @param clusterTlsStatus the TLS status of the node, or {@code null} if it is not known. It
    *                         is information only and never makes this status DOWN.
    */
   public HealthStatus(CacheSwapStatus cacheSwapStatus,
                       DeadlockStatus deadlockStatus,
                       OutOfMemoryStatus outOfMemoryStatus,
                       ReportFailureStatus reportFailureStatus,
                       SchedulerStatus schedulerStatus,
                       SecurityProviderStatus securityProviderStatus,
                       FileSystemStatus fileSystemStatus,
                       ClusterTlsStatus clusterTlsStatus)
   {
      this.cacheSwapStatus = cacheSwapStatus;
      this.deadlockStatus = deadlockStatus;
      this.outOfMemoryStatus = outOfMemoryStatus;
      this.reportFailureStatus = reportFailureStatus;
      this.schedulerStatus = schedulerStatus;
      this.securityProviderStatus = securityProviderStatus;
      this.fileSystemStatus = fileSystemStatus;
      this.clusterTlsStatus = clusterTlsStatus;
   }

   public boolean isDown() {
      return deadlockStatus.isStalled() || isDownWithoutLockStall();
   }

   /**
    * Check if an unreleased lock stall is the only reason this status is DOWN (bug #76967).
    */
   public boolean isDownOnlyByLockStall() {
      return deadlockStatus.isStalled() && !isDownWithoutLockStall();
   }

   /**
    * The DOWN causes other than an unreleased lock stall, as before bug #76967.
    */
   private boolean isDownWithoutLockStall() {
      return cacheSwapStatus.isExcessiveWaiting() ||
         deadlockStatus.getDeadlockedThreadCount() > 0 ||
         outOfMemoryStatus.isOutOfMemory() ||
         reportFailureStatus.isExcessiveFailures() ||
         !schedulerStatus.isHealthy() ||
         securityProviderStatus.isProviderDown() ||
         fileSystemStatus.isFileSystemDown();
   }

   public CacheSwapStatus getCacheSwapStatus() {
      return cacheSwapStatus;
   }

   public DeadlockStatus getDeadlockStatus() {
      return deadlockStatus;
   }

   public OutOfMemoryStatus getOutOfMemoryStatus() {
      return outOfMemoryStatus;
   }

   public ReportFailureStatus getReportFailureStatus() {
      return reportFailureStatus;
   }

   public SchedulerStatus getSchedulerStatus() {
      return schedulerStatus;
   }

   public SecurityProviderStatus getSecurityProviderStatus() {
      return securityProviderStatus;
   }

   public FileSystemStatus getFileSystemStatus() {
      return fileSystemStatus;
   }

   /**
    * Gets whether the node really runs with TLS. Information only, see {@link #isDown()}.
    *
    * @return the TLS status, or {@code null} if it is not known.
    */
   public ClusterTlsStatus getClusterTlsStatus() {
      return clusterTlsStatus;
   }

   @Override
   public String toString() {
      return "HealthStatus{" +
         "cacheSwapStatus=" + cacheSwapStatus +
         ", deadlockStatus=" + deadlockStatus +
         ", outOfMemoryStatus=" + outOfMemoryStatus +
         ", reportFailureStatus=" + reportFailureStatus +
         ", schedulerStatus=" + schedulerStatus +
         ", securityProviderStatus=" + securityProviderStatus +
         ", fileSystemStatus=" + fileSystemStatus +
         ", clusterTlsStatus=" + clusterTlsStatus +
         '}';
   }

   private final CacheSwapStatus cacheSwapStatus;
   private final DeadlockStatus deadlockStatus;
   private final OutOfMemoryStatus outOfMemoryStatus;
   private final ReportFailureStatus reportFailureStatus;
   private final SchedulerStatus schedulerStatus;
   private final SecurityProviderStatus securityProviderStatus;
   private final FileSystemStatus fileSystemStatus;
   private final ClusterTlsStatus clusterTlsStatus;
   @Serial
   private static final long serialVersionUID = 1L;
}
