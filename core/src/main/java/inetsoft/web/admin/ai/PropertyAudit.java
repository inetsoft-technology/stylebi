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
import inetsoft.sree.security.Organization;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.sql.Timestamp;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a server
 * property written through the admin plugin, matching the row Enterprise Manager's All Properties
 * page writes: type {@code properties}, action {@code edit} (or {@code delete} for a reset), the
 * property key as the object, attributed to the default organization. Never throws, so a failing
 * audit cannot replace the outcome of the write.
 */
final class PropertyAudit {
   private PropertyAudit() {
   }

   /**
    * @param reset   true when the property was reset to its default (EM's delete).
    * @param success true when the write was verified; otherwise a failure row is written.
    * @param error   the failure message, ignored on success.
    */
   static void write(Principal principal, String property, boolean reset, boolean success,
                     String error)
   {
      try {
         String action = reset ? ActionRecord.ACTION_NAME_DELETE : ActionRecord.ACTION_NAME_EDIT;
         ActionRecord record = SUtil.getActionRecord(
            SUtil.getUserName(principal), action, property, ActionRecord.OBJECT_TYPE_EMPROPERTY,
            new Timestamp(System.currentTimeMillis()), success ? null : error, principal, false);
         record.setActionStatus(success ? ActionRecord.ACTION_STATUS_SUCCESS :
                                   ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(success ? null : error);
         record.setResourceOrganization(Organization.getDefaultOrganizationID());
         record.setResourceOrganizationName(Organization.getDefaultOrganizationName());
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         LOG.error("Failed to write the property audit record {}", property, e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(PropertyAudit.class);
}
