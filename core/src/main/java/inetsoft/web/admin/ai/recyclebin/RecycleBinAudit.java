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
package inetsoft.web.admin.ai.recyclebin;

import inetsoft.report.internal.Util;
import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.RecycleBin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a Recycle
 * Bin entry purged through the admin plugin, matching the row Enterprise Manager's Recycle Bin
 * delete writes: action {@code delete}, the entry's full path as the object, and the entry's
 * dashboard, worksheet or folder type. Never throws, so a failing audit cannot replace the
 * outcome of the purge.
 */
final class RecycleBinAudit {
   private RecycleBinAudit() {
   }

   /**
    * @param success true when the entry was removed; otherwise a failure row is written.
    * @param error   the failure message, ignored on success.
    */
   static void purge(Principal principal, RecycleBin.Entry entry, boolean success, String error) {
      try {
         String objectName = Util.getObjectFullPath(entry.getType(), entry.getPath(), principal, null);
         String objectType =
            RecycleBinChangesetApplyService.objectTypeOf(RecycleBinService.typeOf(entry));
         ActionRecord record = SUtil.getActionRecord(
            principal, ActionRecord.ACTION_NAME_DELETE, objectName, objectType);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(success ? null : error);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the recycle bin purge audit record {}", entry.getPath(), e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(RecycleBinAudit.class);
}
