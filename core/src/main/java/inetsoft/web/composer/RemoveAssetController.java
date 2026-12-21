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
package inetsoft.web.composer;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.util.XUtil;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.RecycleBin;
import inetsoft.web.RecycleUtils;
import inetsoft.web.composer.model.RemoveAssetEvent;
import inetsoft.web.viewsheet.command.MessageCommand;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.rmi.RemoteException;
import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;

@Controller
public class RemoveAssetController {
   /**
    * Creates a new instance of <tt>RemoveAssetController</tt>.
    */
   @Autowired
   public RemoveAssetController(AssetRepository assetRepository,
                                ViewsheetService viewsheetService,
                                SecurityProvider securityProvider,
                                LibManagerProvider libManagerProvider,
                                RecycleBin recycleBin,
                                DependencyHandler dependencyHandler)
   {
      this.assetRepository = assetRepository;
      this.viewsheetService = viewsheetService;
      this.securityProvider = securityProvider;
      this.libManagerProvider = libManagerProvider;
      this.recycleBin = recycleBin;
      this.dependencyHandler = dependencyHandler;
   }

   @PostMapping("api/composer/asset-tree/remove-asset")
   @ResponseBody
   public MessageCommand removeAsset(
      @RequestBody RemoveAssetEvent event, Principal principal) throws Exception
   {
      // the user messages are thread-local, drop anything left by an earlier request on this
      // pooled thread so that only the messages of this delete are returned
      Tool.clearUserMessage();
      AssetEntry entry = event.entry();

      // log action
      String actionName = ActionRecord.ACTION_NAME_DELETE;
      String objectName = entry.getDescription();
      String objectType = AssetEventUtil.getObjectType(entry);
      Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, objectName,
                                                   objectType, actionTimestamp, ActionRecord.ACTION_STATUS_FAILURE,
                                                   null);

      try {
         assetRepository.checkAssetPermission(principal, entry, ResourceAction.DELETE);

         if(entry.getScope() == AssetRepository.QUERY_SCOPE) {
            return null;
         }

         if(entry.isScript()) {
            LibManager manager = libManagerProvider.getManager(principal);

            checkScriptRemoveable(event, entry, principal);

            AssetEntry scriptEntry = new AssetEntry(AssetRepository.COMPONENT_SCOPE,
                                                    AssetEntry.Type.SCRIPT, entry.getName(), null);
            // drop this function's edges to its callees so they are not refused as "used by" it
            dependencyHandler.updateScriptDependencies(
               manager.getScript(entry.getName()), null, scriptEntry);
            manager.removeScript(entry.getName());
            manager.save();
            // Bug #78217, the script is already removed, a failed permission write must not skip
            // the dependency cleanup
            AbstractAssetEngine.removePermissionBestEffort(
               securityProvider, ResourceType.SCRIPT, entry.getName());
            dependencyHandler.deleteDependenciesKey(scriptEntry);
         }
         else if(entry.isTableStyle()) {
            LibManager manager = libManagerProvider.getManager(principal);
            String styleID = entry.getProperty("styleID");
            manager.removeTableStyle(styleID);
            manager.save();
            // Bug #78217, the style is already removed, a failed permission write must not skip
            // the dependency cleanup
            AbstractAssetEngine.removePermissionBestEffort(
               securityProvider, ResourceType.TABLE_STYLE, entry.getProperty("styleName"));
            //Because the tableStyle Dependenc is stored by id, the entry needs to be recreated based on the id
            AssetEntry style = new AssetEntry(AssetRepository.COMPONENT_SCOPE,
               AssetEntry.Type.TABLE_STYLE, styleID, null);
            dependencyHandler.deleteDependenciesKey(style);
         }
         else if(entry.isTableStyleFolder()) {
            LibManager manager = libManagerProvider.getManager(principal);
            AssetEventUtil.removeStyleFolder(entry.getProperty("folder"), manager);
            manager.save();
            // Bug #78217, the folder is already removed
            AbstractAssetEngine.removePermissionBestEffort(
               securityProvider, ResourceType.TABLE_STYLE, entry.getProperty("folder"));
         }
         else if(isManagedFolder(entry)) {
            // A managed folder created by an extension (assetRepository.addFolder()) is not in
            // the RepletRegistry's folder map, but one created in the Composer (New Folder) is.
            // RecycleUtils.moveRepositoryToRecycleBin() below renames the entry inside the
            // RepletRegistry -- for a folder that isn't registered there, RepletRegistry#changeFolder
            // finds nothing to rename but still returns "true", so the delete silently no-ops while
            // the folder stays in place. And the asset repository refuses to remove a registered
            // folder directly. Remove it through RepositoryFolderRemover, which unregisters the
            // folder first when needed, and let the managed folder policy remove anything that
            // belongs to the folder.
            RepositoryFolderRemover.removeFolder(assetRepository, entry, principal);
            ManagedFolderPolicy.get().afterFolderRemoved(assetRepository, entry.getPath(), principal);
         }
         else if(entry.isRepositoryFolder()) {
            String rpath = entry.getPath();

            if(entry.getScope() == AssetRepository.USER_SCOPE) {
               rpath = Tool.MY_DASHBOARD + "/" + rpath;
            }

            RepositoryEntry rentry = new RepositoryEntry(rpath,
                                                         RepositoryEntry.FOLDER, entry.getUser());

            RecycleUtils.moveRepositoryToRecycleBin(rentry, principal, recycleBin,
                                                    event.confirmed());
         }
         else if(entry.isFolder()) {
            RecycleUtils.moveAssetFolderToRecycleBin(entry, principal, recycleBin, event.confirmed());
         }
         else if(entry.getScope() == AssetRepository.REPORT_SCOPE) {
            RecycleUtils.checkScheduledTasks(entry);
            assetRepository.removeSheet(entry, principal, event.confirmed());
         }
         else {
            RecycleUtils.moveSheetToRecycleBin(entry, principal, recycleBin, event.confirmed());
         }

         if(actionRecord != null) {
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
         }
      }
      catch(Exception ex) {
         MessageCommand messageCommand = null;

         if(ex instanceof ConfirmException) {
            actionRecord = null;

            if(!event.confirmed()) {
               ConfirmException confirmException = (ConfirmException) ex;
               String message = ex.getMessage();

               messageCommand = new MessageCommand();
               messageCommand.setMessage(message);
               messageCommand.setType(MessageCommand.Type.CONFIRM);
            }
         }
         else if(ex instanceof MessageException) {
            MessageException messageException = (MessageException) ex;
            messageCommand = new MessageCommand();
            messageCommand.setMessage(messageException.getMessage());
            messageCommand.setType(MessageCommand.Type
                                      .fromCode(messageException.getWarningLevel()));
         }
         else if(ex instanceof RemoteException) {
            RemoteException remoteException = (RemoteException) ex;

            messageCommand = new MessageCommand();
            messageCommand.setMessage(remoteException.getMessage());
            messageCommand.setType(MessageCommand.Type.WARNING);
         }

         if(actionRecord != null) {
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
            actionRecord.setActionError(ex.getMessage());
         }

         if(messageCommand != null) {
            return messageCommand;
         }

         throw ex;
      }
      finally {
         if(actionRecord != null) {
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }

      // Bug #77939, the delete is done, report what it could not finish, e.g. a permission it
      // may not have removed
      UserMessage userMessage = Tool.getUserMessage();

      if(userMessage != null && userMessage.getMessage() != null) {
         return MessageCommand.fromUserMessage(userMessage);
      }

      return null;
   }

   @PostMapping("api/composer/asset-tree/remove-asset/check-open-sheets")
   @ResponseBody
   public MessageCommand canRemoveAssets(
      @RequestBody AssetEntry[] entries, Principal principal) throws Exception
   {
      AssetEntry[] validEntries = Arrays.stream(entries)
         .filter((entry) -> entry.getScope() != AssetRepository.QUERY_SCOPE)
         .toArray(AssetEntry[]::new);
      RuntimeSheet[] openSheets = viewsheetService.getRuntimeSheets(null);
      MessageCommand messageCommand = new MessageCommand();
      Catalog catalog = Catalog.getCatalog(principal);

      for(AssetEntry entry : validEntries) {
         boolean openSheetToBeDeleted = Arrays.stream(openSheets).anyMatch((sheet) -> {
            AssetEntry sheetEntry = sheet.getEntry();

            return sheetEntry != null && (entry.equals(sheetEntry) ||
               sheetEntry.getParentPath().contains(entry.getPath()));
         });

         if(openSheetToBeDeleted) {
            messageCommand.setMessage(
               catalog.getString("common.tree.deleteForbidden"));
            messageCommand.setType(MessageCommand.Type.WARNING);
            return messageCommand;
         }
      }

      if(Arrays.stream(validEntries).anyMatch(AssetEntry::isActualFolder)) {
         messageCommand.setMessage(catalog.getString("common.tree.removeFolder"));
      }
      else {
         messageCommand.setMessage(catalog.getString("common.tree.deleteSelected"));
      }

      messageCommand.setType(MessageCommand.Type.CONFIRM);
      return messageCommand;
   }

   /**
    * @return {@code true} if {@code entry} is a repository folder under one of the managed
    *         roots (see {@link ManagedFolderPolicy#isManagedFolder(String)}) -- folders that may
    *         or may not be registered in the RepletRegistry, so they need the
    *         {@link RepositoryFolderRemover} path above rather than the RepletRegistry-based
    *         recycle-bin path.
    */
   private boolean isManagedFolder(AssetEntry entry) {
      if(!entry.isRepositoryFolder() || entry.getPath() == null) {
         return false;
      }

      String path = entry.getPath();

      return ManagedFolderPolicy.get().isManagedFolder(path);
   }

   private void checkScriptRemoveable(RemoveAssetEvent event, AssetEntry entry, Principal principal) {
      if(!event.confirmed()) {
         List<Object> aentries = new ArrayList<>();
         AssetEntry scriptEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCRIPT,
            entry.getPath(), IdentityID.getIdentityIDFromKey(principal.getName()), null);
         List<AssetObject> deps = DependencyTransformer.getDependencies(scriptEntry.toIdentifier());

         if(deps.size() > 0) {
            for(int i = 0; i < deps.size(); i++) {
               AssetObject obj = deps.get(i);

               if(obj instanceof AssetEntry) {
                  AssetEntry entry0 = (AssetEntry)obj;
                  Collections.addAll(aentries, scriptEntry);
                  DependencyException ex = new DependencyException(entry0);
                  ex.addDependencies(aentries.toArray(new Object[0]));
                  throw ex;
               }
            }
         }
      }
   }

   private final AssetRepository assetRepository;
   private final ViewsheetService viewsheetService;
   private final SecurityProvider securityProvider;
   private final LibManagerProvider libManagerProvider;
   private final RecycleBin recycleBin;
   private final DependencyHandler dependencyHandler;
}
