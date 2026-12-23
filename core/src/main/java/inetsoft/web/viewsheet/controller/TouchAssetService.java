/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.viewsheet.controller;

import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.*;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.event.TouchAssetEvent;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@ClusterProxy
public class TouchAssetService {

   public TouchAssetService(WorksheetService worksheetService,
                            VSRefreshController vsRefreshController)
   {
      this.worksheetService = worksheetService;
      this.vsRefreshController = vsRefreshController;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void touchAsset(@ClusterProxyKey String runtimeId, TouchAssetEvent event, Principal principal,
                          CommandDispatcher commandDispatcher, String linkUri) throws Exception
   {
      try {
         RuntimeSheet rs = worksheetService.getSheet(runtimeId, principal);
         boolean design = event.design();
         boolean changed = event.changed();
         boolean update = event.update();
         int width = event.width();
         int height = event.height();

         rs.access(design);

         // check if the runtime sheet is unlocked
         String lowner = rs.getLockOwner();
         AssetEntry entry = rs.getEntry();
         boolean saved = false;

         // the lock owner is looked up last because it asks the other nodes of the cluster, and
         // this runs for every sheet on every heartbeat while only the sheets that have been
         // locked out need it
         if(!rs.isRuntime() && !rs.isPreview() && !rs.isLockProcessed() &&
            !rs.isEditable() && lowner != null &&
            !Tool.equals(worksheetService.getLockOwner(entry), lowner))
         {
            MessageCommand command = new MessageCommand();
            command.setMessage(WorksheetEngine.getLockOwnerMessage(
               "common.AssetUnLockBy", "common.AssetUnLockBySelf", lowner, principal));
            command.setType(MessageCommand.Type.INFO);
            commandDispatcher.sendCommand(command);
            rs.setLockProcessed();
         }

         if(rs instanceof RuntimeViewsheet) {
            RuntimeViewsheet rvs = (RuntimeViewsheet) rs;
            String oid = rvs.getOriginalID();

            while(oid != null) {
               RuntimeSheet ors = worksheetService.getSheet(oid, principal);

               if(ors instanceof RuntimeViewsheet) {
                  ors.access(design);
                  oid = ((RuntimeViewsheet) ors).getOriginalID();
               }
               else {
                  break;
               }
            }

            Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

            if(box.isPresent() && box.get().needRefresh.get()) {
               box.get().needRefresh.set(false);
               MessageCommand command = new MessageCommand();
               command.setMessage(Catalog.getCatalog().getString("viewer.viewsheet.data.changed"));
               command.setType(MessageCommand.Type.CONFIRM);
               VSRefreshEvent refreshEvent = VSRefreshEvent.builder()
                  .tableMetaData(true)
                  .name("")
                  .confirmed(false)
                  .build();
               command.addEvent("/events/vs/refresh", refreshEvent);
               commandDispatcher.sendCommand(command);
            }

            Viewsheet vs = rvs.getViewsheet();

            if(vs == null) {
               return null;
            }

            ViewsheetInfo vinfo = vs.getViewsheetInfo();

            if(rs.isRuntime()) {
               long changeTime = worksheetService.getDataChangedTime(rvs.getEntry());
               boolean monitorEnabled = "true".equalsIgnoreCase(
                  SreeEnv.getProperty("assetMonitor.enabled"));

               // With the asset monitor disabled (the default), every update tick refreshes.
               // With it enabled, refresh only when a data change was recorded since the
               // last touch.
               if(update && vinfo.isUpdateEnabled() && (!monitorEnabled ||
                  (changeTime != 0 && changeTime > rvs.getTouchTimestamp())) &&
                  // a refresh resets the form tables and would discard edits the user has
                  // not submitted yet, so wait until they are submitted or written back
                  (box.isEmpty() || !hasPendingFormEdits(vs, box.get())))
               {
                  // refresh content
                  processRefreshEvent(runtimeId, principal, commandDispatcher, linkUri, width,
                                      height);
               }
            }
            else if(changed) {
               // @by ChrisSpagnoli bug1412273657631 #1 2014-10-30
               writeAutosaveFile(rs, RuntimeViewsheet.getLiveViewsheet(rvs), principal);
            }
         }
         else if(rs instanceof RuntimeWorksheet) {
            RuntimeWorksheet rws = (RuntimeWorksheet) rs;
            Worksheet ws = rws.getWorksheet();

            if(ws == null) {
               return null;
            }

            if(!rs.isRuntime() && changed) {
               // @by ChrisSpagnoli bug1412273657631 #1 2014-10-30
               ws = (Worksheet) ws.clone();
               Worksheet.setIsTEMP(true);
               writeAutosaveFile(rs, ws, principal);
            }
         }

         if(expiredSheets.containsKey(rs.getID())) {
            expiredSheets.remove(rs.getID());
         }

         if(saved) {
            rs.setSavePoint(rs.getCurrent());
         }
      }
      catch(ExpiredSheetException e) {
         if(runtimeId != null &&
            !expiredSheets.containsKey(runtimeId))
         {
            expiredSheets.put(runtimeId, System.currentTimeMillis());
            throw e;
         }
      }
      finally {
         Worksheet.setIsTEMP(false);
         removeClosedSheets();
      }

      return null;
   }

   // @by ChrisSpagnoli bug1412273657631 #1 2014-10-30
   // Moved the functionality from viewsheet handling to a separate method,
   // so can also be invoked for worksheet.
   private void writeAutosaveFile(RuntimeSheet rs, XMLSerializable value,
                                  Principal principal) throws IOException
   {
      AssetEntry entry = rs.getEntry();

      if(rs.getLastAccessed() > AutoSaveUtils.getLastModified(entry, principal)) {
         Optional<ViewsheetSandbox> vbox = rs instanceof RuntimeViewsheet
            ? ((RuntimeViewsheet) rs).getViewsheetSandbox() : Optional.empty();

         vbox.ifPresent(ViewsheetSandbox::lockRead);

         try {
//            XTableStorageService.setEnabled(false);
            // don't persist the runtime bottomTabs value of tabs, Bug #82256
            byte[] data = AbstractIndexedStorage.encodeXMLSerializable(
               value instanceof Viewsheet vs ? VSUtil.forDesignPersist(vs) : value,
               entry.toIdentifier());

            if(data == null) {
               return;
            }

            AutoSaveUtils.writeAutoSaveFile(data, entry, principal);
         }
         finally {
//            XTableStorageService.setEnabled(true);
            vbox.ifPresent(ViewsheetSandbox::unlockRead);
         }
      }
   }

   /**
    * Remove closed sheets.
    */
   private void removeClosedSheets() {
      long now = System.currentTimeMillis();
      Map<Object, Long> expiredSheets = new ConcurrentHashMap<>(this.expiredSheets);
      List<Object> closed = expiredSheets.entrySet().stream()
         .filter(e -> now - e.getValue() > 600000)
         .map(Map.Entry::getKey)
         .collect(Collectors.toList());
      closed.forEach(id -> this.expiredSheets.remove(id));
   }

   /**
    * Check if a form table has edits that have not been submitted. A failure to check is
    * treated as no pending edits so the update tick still refreshes.
    */
   private boolean hasPendingFormEdits(Viewsheet vs, ViewsheetSandbox box) {
      try {
         return VSCheckFormDataService.hasPendingFormEdits(vs, box);
      }
      catch(Exception ex) {
         LOG.debug("Failed to check the pending form table edits", ex);
         return false;
      }
   }

   /**
    * Refresh the viewsheet.
    */
   private void processRefreshEvent(String runtimeId, Principal principal,
                                    CommandDispatcher commandDispatcher, String linkUri,
                                    int width, int height)
      throws Exception
   {
      VSRefreshEvent refresh = VSRefreshEvent.builder()
         .initing(false)
         .name("")
         .confirmed(false)
         .autoRefresh(true)
         .width(width)
         .height(height)
         .build();
      // This used to call the 4-arg refreshViewsheet, which re-derives the runtime id from
      // RuntimeViewsheetRef -- a STOMP-message-scoped bean populated only from a native header on
      // a live browser WebSocket session. A caller reached without one gets null, and that null
      // reaches Ignite's AffinityKey constructor. Pass the id this call already holds
      // (touchAsset's @ClusterProxyKey parameter) instead. Bug #76674, following #76666.
      vsRefreshController.refreshViewsheet(
         runtimeId, refresh, principal, commandDispatcher, linkUri);
   }

   private WorksheetService worksheetService;
   private VSRefreshController vsRefreshController;
   private Map<Object, Long> expiredSheets = new ConcurrentHashMap<>();

   private static final Logger LOG = LoggerFactory.getLogger(TouchAssetService.class);
}
