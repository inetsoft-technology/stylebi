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
package inetsoft.web.wiz.controller;

import inetsoft.report.LibManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.util.Catalog;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the Modification History records for the table style and table style folder changes made
 * through the Wiz controllers, the same records the Composer's own asset controllers
 * ({@code AddFolderController}, {@code RenameAssetController}, {@code ChangeAssetController},
 * {@code RemoveAssetController}, {@code TableStyleController}) write for the same actions.
 *
 * <p>As in those controllers the record is created before the permission check and written in a
 * {@code finally}, so a refused or failed attempt leaves a FAILURE record. An audit failure is
 * logged and never replaces the outcome of the change itself.
 */
final class WizTableStyleAudit {
   private WizTableStyleAudit() {
   }

   /**
    * @param actionName    an {@code ActionRecord.ACTION_NAME_*}.
    * @param objectName    the name the Composer would record for the changed object.
    * @param objectType    an {@code ActionRecord.OBJECT_TYPE_*}.
    * @param carriesTarget whether the record names the entry the object was renamed or moved to.
    */
   record Spec(String actionName, String objectName, String objectType, boolean carriesTarget) {}

   /** Lets the audited code tell the record where the object ended up. */
   static final class Scope {
      /** Sets the entry a rename or move targets, as {@code Table Styles/<path>}. */
      void setTargetEntry(String targetEntry) {
         this.targetEntry = targetEntry;
      }

      /**
       * Adds a record for a change the run makes that was not known up front, such as a folder
       * created implicitly. It is written with the outcome of the whole run, like the specs given
       * to {@link #audited}.
       */
      void addSpec(Spec spec) {
         extraSpecs.add(spec);
      }

      private String targetEntry;
      private final List<Spec> extraSpecs = new ArrayList<>();
   }

   @FunctionalInterface
   interface Change<T> {
      T run(Scope scope) throws Exception;
   }

   /**
    * Runs {@code change}, then writes one record per spec with the outcome of the run: SUCCESS
    * when it returns, FAILURE with the exception message when it throws (the exception is
    * rethrown unchanged).
    */
   static <T> T audited(Principal principal, List<Spec> specs, Change<T> change) throws Exception {
      List<ActionRecord> records = createRecords(principal, specs);
      Scope scope = new Scope();
      boolean succeeded = false;
      Exception failure = null;

      try {
         T result = change.run(scope);
         succeeded = true;
         return result;
      }
      catch(Exception ex) {
         failure = ex;
         throw ex;
      }
      finally {
         write(principal, specs, records, scope, succeeded, failure);

         if(!scope.extraSpecs.isEmpty()) {
            write(principal, scope.extraSpecs, createRecords(principal, scope.extraSpecs), scope,
                  succeeded, failure);
         }
      }
   }

   private static List<ActionRecord> createRecords(Principal principal, List<Spec> specs) {
      List<ActionRecord> records = new ArrayList<>();

      try {
         for(Spec spec : specs) {
            records.add(SUtil.getActionRecord(
               principal, spec.actionName(), spec.objectName(), spec.objectType()));
         }
      }
      catch(Exception e) {
         LOG.error("Failed to create the table style audit record", e);
         records.clear();
      }

      return records;
   }

   private static void write(Principal principal, List<Spec> specs, List<ActionRecord> records,
                             Scope scope, boolean succeeded, Exception failure)
   {
      for(int i = 0; i < records.size(); i++) {
         try {
            ActionRecord record = records.get(i);
            String target = specs.get(i).carriesTarget() && scope.targetEntry != null ?
               "Target Entry: " + scope.targetEntry : null;

            if(succeeded) {
               record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
               record.setActionError(target);
            }
            else {
               String message = failure == null ? null : failure.getMessage();
               record.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
               record.setActionError(message == null ? target :
                                     target == null ? message : message + ", " + target);
            }

            Audit.getInstance().auditAction(record, principal);
         }
         catch(Exception e) {
            // an audit failure must not replace the outcome of the change
            LOG.error("Failed to audit a table style change", e);
         }
      }
   }

   /** The record of a table style folder change, named as the Composer names it. */
   static Spec folderSpec(Principal principal, String actionName, String internalFolder,
                          boolean carriesTarget)
   {
      return new Spec(actionName, folderName(principal, internalFolder),
                      ActionRecord.OBJECT_TYPE_FOLDER, carriesTarget);
   }

   /** The name the Composer records for a table style folder, e.g. {@code Table Styles/Sales}. */
   static String folderName(Principal principal, String internalFolder) {
      return rootLabel(principal) + "/" + WizTableStyleController.toDisplayFolder(internalFolder);
   }

   /** The name the Composer's delete and rename record for a table style. */
   static String styleName(Principal principal, String internalStyleName) {
      return rootLabel(principal) + "/" + internalStyleName.replace(LibManager.SEPARATOR, "/");
   }

   private static String rootLabel(Principal principal) {
      return Catalog.getCatalog(principal).getString("Table Styles");
   }

   private static final Logger LOG = LoggerFactory.getLogger(WizTableStyleAudit.class);
}
