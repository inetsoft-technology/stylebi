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
package inetsoft.web.admin.ai.licensing;

import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.sql.Timestamp;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a license
 * key added, removed, replaced or rolled back through the admin plugin, matching the row
 * Enterprise Manager writes when its License page is applied: action {@code edit}, object
 * {@code Server-License}, type {@code emproperty}. The row never carries a key value (license keys
 * are secrets); the per-key detail stays in the {@code AdminChangeRecord}. Success only when the
 * write was verified, otherwise a failure row carrying the error. Never throws, so a failing audit
 * cannot replace the outcome of the write.
 */
final class LicenseAudit {
   private LicenseAudit() {
   }

   /**
    * @param success true when the write was verified; otherwise a failure row is written.
    * @param error   the failure message, ignored on success.
    */
   static void write(Principal principal, boolean success, String error) {
      try {
         ActionRecord record = SUtil.getActionRecord(
            SUtil.getUserName(principal), ActionRecord.ACTION_NAME_EDIT, OBJECT_NAME,
            ActionRecord.OBJECT_TYPE_EMPROPERTY, new Timestamp(System.currentTimeMillis()),
            success ? null : error, principal, false);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(success ? null : error);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the license audit record", e);
      }
   }

   /** The object name EM uses for its own license change. */
   static final String OBJECT_NAME = "Server-License";
   private static final Logger LOG = LoggerFactory.getLogger(LicenseAudit.class);
}
