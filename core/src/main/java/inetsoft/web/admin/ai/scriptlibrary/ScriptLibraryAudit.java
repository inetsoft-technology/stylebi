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
package inetsoft.web.admin.ai.scriptlibrary;

import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.sql.Timestamp;

/**
 * Writes the product-level {@link ActionRecord} (what Modification History lists) for a Script
 * Library write made through a plugin endpoint, matching the rows the Composer UI writes: create
 * and edit are named {@code Script Function/<fn>}, rename and delete {@code Scripts/<fn>}. Never
 * throws, so a failing audit cannot break the write.
 */
public final class ScriptLibraryAudit {
   private ScriptLibraryAudit() {
   }

   public static String functionObject(String name) {
      return "Script Function/" + name;
   }

   public static String scriptObject(String name) {
      return "Scripts/" + name;
   }

   /**
    * A record in the FAILURE state; call {@link #succeed} once the write is verified.
    *
    * @return the record, or null if it could not be built.
    */
   public static ActionRecord begin(Principal user, String actionName, String objectName) {
      try {
         return new ActionRecord(
            SUtil.getUserName(user), actionName, objectName, ActionRecord.OBJECT_TYPE_SCRIPT,
            new Timestamp(System.currentTimeMillis()), ActionRecord.ACTION_STATUS_FAILURE, "");
      }
      catch(Exception e) {
         LOG.error("Failed to build the script audit record {}", objectName, e);
         return null;
      }
   }

   public static void succeed(ActionRecord record, String targetEntry) {
      if(record != null) {
         record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
         record.setActionError(targetEntry);
      }
   }

   public static void fail(ActionRecord record, Throwable error) {
      if(record != null) {
         record.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(error.getMessage() == null ? error.getClass().getSimpleName() :
                                  error.getMessage());
      }
   }

   public static void write(ActionRecord record, Principal user) {
      if(record == null) {
         return;
      }

      try {
         Audit.getInstance().auditAction(record, user);
      }
      catch(Exception e) {
         LOG.error("Failed to write the script audit record {}", record.getObjectName(), e);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ScriptLibraryAudit.class);
}
