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
package inetsoft.web.admin.ai;

import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a change made
 * to the data space (stored assets, custom shapes) through the admin plugin, matching the rows
 * Enterprise Manager's data space pages write. EM writes them inside its controllers
 * ({@code DataSpaceFolderSettingsController}, {@code DataSpaceFileSettingsController}); the plugin
 * apply services bypass those, so they call this instead. Deletes are not written here:
 * {@code DataSpaceContentSettingsService.deleteDataSpaceNode} audits them itself.
 *
 * <p>The record starts as a failure and is flipped by {@link #succeed}, so a write that throws
 * leaves a failure row. No method throws, so a failing audit cannot replace the outcome of the
 * write.
 */
public final class DataSpaceAudit {
   private DataSpaceAudit() {
   }

   /** The action error EM records for a rename: the new name or path. */
   public static String renameError(String newName) {
      return "new name:" + newName;
   }

   /**
    * @return a failure-status record, or {@code null} if it could not be built.
    */
   public static ActionRecord begin(Principal principal, String actionName, String objectName,
                                    String objectType)
   {
      try {
         ActionRecord record = SUtil.getActionRecord(principal, actionName, objectName, objectType);
         record.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         return record;
      }
      catch(Exception e) {
         LOG.error("Failed to build the data space audit record {}", objectName, e);
         return null;
      }
   }

   /** Sets the error EM shows for a successful action (a rename's new name), keeping the status. */
   public static void setError(ActionRecord record, String error) {
      if(record != null) {
         record.setActionError(error);
      }
   }

   public static void succeed(ActionRecord record) {
      if(record != null) {
         record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
      }
   }

   public static void fail(ActionRecord record, String error) {
      if(record != null) {
         record.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(error);
      }
   }

   public static void fail(ActionRecord record, Throwable error) {
      fail(record, error.getMessage() == null ? error.getClass().getSimpleName() :
           error.getMessage());
   }

   public static void write(ActionRecord record, Principal principal) {
      if(record == null) {
         return;
      }

      try {
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the data space audit record {}", record.getObjectName(), e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(DataSpaceAudit.class);
}
