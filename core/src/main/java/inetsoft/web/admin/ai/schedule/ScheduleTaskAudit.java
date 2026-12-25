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
package inetsoft.web.admin.ai.schedule;

import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.sql.Timestamp;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a schedule
 * task created, deleted, imported or restored through the admin plugin, matching the rows Enterprise
 * Manager writes: type {@code task}, the task id ({@code owner:name}) as the object, success only
 * when the write was verified and otherwise a failure row carrying the error. Never throws, so a
 * failing audit cannot replace the outcome of the write.
 */
final class ScheduleTaskAudit {
   private ScheduleTaskAudit() {
   }

   /**
    * @param action  one of the {@code ActionRecord.ACTION_NAME_*} names.
    * @param taskId  the task id, {@code owner:name}.
    * @param success true when the write was verified; otherwise a failure row is written.
    * @param error   the failure message, ignored on success.
    */
   static void write(Principal principal, String action, String taskId, boolean success,
                     String error)
   {
      try {
         ActionRecord record = SUtil.getActionRecord(
            SUtil.getUserName(principal), action, taskId, ActionRecord.OBJECT_TYPE_TASK,
            new Timestamp(System.currentTimeMillis()), success ? null : error, principal, false);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(success ? null : error);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the schedule task audit record {}", taskId, e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ScheduleTaskAudit.class);
}
