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
package inetsoft.web.admin.ai.dashboard;

import inetsoft.report.internal.Util;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.sql.Timestamp;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a portal
 * dashboard delete made through the admin plugin, matching the row Enterprise Manager's Repository
 * tree writes: type {@code dashboard}, action {@code delete}, the dashboard's full repository path
 * as the object. Never throws, so a failing audit cannot replace the outcome of the delete.
 */
final class DashboardAudit {
   private DashboardAudit() {
   }

   /**
    * @param registryName the dashboard's registry name (owner-scoped names already fixed).
    * @param success      true when the delete was verified; otherwise a failure row is written.
    * @param error        the failure message, ignored on success.
    */
   static void delete(Principal principal, String registryName, IdentityID owner, boolean success,
                      String error)
   {
      try {
         String object = Util.getObjectFullPath(RepositoryEntry.DASHBOARD, registryName, principal,
                                                owner);
         ActionRecord record = SUtil.getActionRecord(
            principal, ActionRecord.ACTION_NAME_DELETE, object,
            ActionRecord.OBJECT_TYPE_DASHBOARD);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(success ? null : error);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the dashboard audit record {}", registryName, e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(DashboardAudit.class);
}
