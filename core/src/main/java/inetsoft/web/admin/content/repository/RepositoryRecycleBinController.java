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
package inetsoft.web.admin.content.repository;

import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.util.*;
import inetsoft.web.*;
import inetsoft.web.admin.content.repository.model.*;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.lang.invoke.MethodHandles;
import java.security.Principal;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

@RestController
public class RepositoryRecycleBinController {
   @Autowired
   public RepositoryRecycleBinController(RepositoryObjectService repositoryObjectService,
                                         ContentRepositoryTreeService contentRepositoryTreeService,
                                         SecurityProvider securityProvider,
                                         RepletRegistryService registryManager,
                                         IndexedStorage indexedStorage,
                                         RecycleBin recycleBin,
                                         SecurityEngine securityEngine)
   {
      this.repositoryObjectService = repositoryObjectService;
      this.contentRepositoryTreeService = contentRepositoryTreeService;
      this.securityProvider = securityProvider;
      this.registryManager = registryManager;
      this.indexedStorage = indexedStorage;
      this.recycleBin = recycleBin;
      this.securityEngine = securityEngine;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "settings/content/repository",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/api/em/content/repository/folder/recycleBin")
   public RepositoryFolderRecycleBinSettingsModel getRecycleBinFolderSettings(
      Principal principal,
      @RequestParam(value = "timeZone", required = false, defaultValue = "") String timeZone)
      throws Exception
   {
      List<RepositoryFolderRecycleBinTableModel> table = new ArrayList<>();
      addRecycleSheets(table, principal, recycleBin, timeZone);

      return RepositoryFolderRecycleBinSettingsModel.builder().table(table).build();
   }

   /**
    * Clear the recycle bin
    */
   @Secured(value = {
      @RequiredPermission(
         resourceType = ResourceType.REPORT,
         resource = "/",
         actions = ResourceAction.ADMIN
      ),
      @RequiredPermission(
         resourceType = ResourceType.ASSET,
         resource = "/",
         actions = ResourceAction.ADMIN
      )
   },
   operator = "OR")
   @DeleteMapping("/api/em/repository/recycle-bin/entries")
   public void clearRecycleBin(Principal principal) throws Exception {
      if(!securityEngine.getSecurityProvider().checkPermission(
         principal, ResourceType.EM_COMPONENT, "settings/content/repository", ResourceAction.ACCESS))
      {
         throw new inetsoft.sree.security.SecurityException(
            "Unauthorized access to recycle bin by user " + principal.getName());
      }

      // clear asset repository
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      final List<AssetEntry> assetsInTrash = getAssetsInTrash();

      for(AssetEntry assetEntry : assetsInTrash) {
         LOG.debug("Removing asset: " + assetEntry);
         if(assetEntry.isFolder()) {
            if(assetEntry.isRepositoryFolder()) {
               removeRegistryFolder(assetEntry);
            }

            repository.removeFolder(assetEntry, principal, true);
         }
         else {
            repository.removeSheet(assetEntry, principal, true);
         }
      }

      // clear recycle bin
      final List<String> toRemove = recycleBin.getEntries()
         .stream()
         .map(RecycleBin.Entry::getPath)
         .collect(Collectors.toList());

      for(String path : toRemove) {
         LOG.debug("Removing from recycle bin: " + path);
         recycleBin.removeEntry(path);
      }

      AutoSaveUtils.deleteRecycledAutoSaveFiles(principal);
   }

   /**
    * Remove the registry side of a repository folder in the recycle bin. The asset repository
    * refuses to remove a repository folder while the registry still contains it.
    */
   private void removeRegistryFolder(AssetEntry entry) throws Exception {
      IdentityID owner = entry.getUser();
      String path = owner != null ? Tool.MY_DASHBOARD + "/" + entry.getPath() : entry.getPath();
      RepletRegistry registry = owner != null ?
         RepletRegistryManager.getInstance().getRegistry(owner) :
         RepletRegistryManager.getInstance().getRegistry();

      if(!registry.removeFolder(path)) {
         throw new MessageException("Failed to remove repository folder from registry: " + path);
      }

      registry.save();
   }

   private List<AssetEntry> getAssetsInTrash() throws Exception {
      return indexedStorage
         .getKeys(key -> true)
         .stream()
         .map(AssetEntry::createAssetEntry)
         .filter(Objects::nonNull)
         .filter(entry -> entry.isViewsheet() || entry.isWorksheet() || entry.isFolder())
         .filter(entry -> RecycleUtils.RECYCLE_BIN_FOLDER.equals(entry.getPath()))
         .collect(Collectors.toList());
   }

   private void addRecycleSheets(List<RepositoryFolderRecycleBinTableModel> table,
      Principal principal, RecycleBin recycleBin, String timeZone) throws Exception
   {
      //get vs entries
      AssetEntry.Selector vsSelector = new AssetEntry.Selector(AssetEntry.Type.VIEWSHEET_SNAPSHOT,
            AssetEntry.Type.REPOSITORY_FOLDER);
      AssetEntry.Type vsEntryType = AssetEntry.Type.REPOSITORY_FOLDER;
      getRecycleNodeFromAssets(table, principal, recycleBin, vsSelector, vsEntryType, timeZone);

      //get ws entries
      AssetEntry.Selector wsSelector = new AssetEntry.Selector(AssetEntry.Type.WORKSHEET,
            AssetEntry.Type.FOLDER);
      AssetEntry.Type wsEntryType = AssetEntry.Type.FOLDER;
      getRecycleNodeFromAssets(table, principal, recycleBin, wsSelector, wsEntryType, timeZone);
   }

   private void getRecycleNodeFromAssets(List<RepositoryFolderRecycleBinTableModel> table,
                                         Principal principal, RecycleBin recycleBin,
                                         AssetEntry.Selector selector, AssetEntry.Type entryType,
                                         String timeZone)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      IdentityID identity = IdentityID.getIdentityIDFromKey(principal.getName());
      AssetEntry[] entries;
      IdentityID[] users = securityProvider.getUsers();

      if(repository != null) {
         AssetEntry pentry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                 entryType, RecycleUtils.getRecycleBinPath(null), null);

         entries = repository.getEntries(pentry, principal,
                 ResourceAction.READ, selector);
         getRecycleNodeFromAssetEntries(table, entries, recycleBin, principal, timeZone);

         for(IdentityID user : users) {
            pentry = new AssetEntry(AssetRepository.USER_SCOPE,
                                    entryType, RecycleUtils.getRecycleBinPath(null), user);

            entries = repository.getEntries(pentry, principal,
                                            ResourceAction.READ, selector);
            getRecycleNodeFromAssetEntries(table, entries, recycleBin, principal, timeZone);
         }

         if(Arrays.stream(users)
            .noneMatch(user -> user.equals(identity)))
         {
            pentry = new AssetEntry(AssetRepository.USER_SCOPE, entryType,
                                    RecycleUtils.getRecycleBinPath(null), identity);

            entries = repository.getEntries(pentry, principal,
                                            ResourceAction.READ, selector);
            getRecycleNodeFromAssetEntries(table, entries, recycleBin, principal, timeZone);
         }
      }
   }

   private void getRecycleNodeFromAssetEntries(List<RepositoryFolderRecycleBinTableModel> table,
                                               AssetEntry[] entries, RecycleBin recycleBin,
                                               Principal principal, String timeZone)
   {
      SimpleDateFormat format = Tool.createGregorianDateFormat(SreeEnv.getProperty("format.date.time"));
      format.setTimeZone(timeZone.isEmpty() ? TimeZone.getDefault() : TimeZone.getTimeZone(timeZone));

      for(AssetEntry entry : entries) {
         RecycleBin.Entry binEntry = recycleBin.getEntry(entry.getPath());

         if(binEntry == null && entry.getScope() ==  AssetRepository.USER_SCOPE) {
            binEntry = recycleBin.getEntry(Tool.MY_DASHBOARD + "/" + entry.getPath());
         }

         boolean securityCheck =  entry.getUser() != null ?
            securityProvider.checkPermission(principal, ResourceType.SECURITY_USER, entry.getUser().convertToKey(), ResourceAction.ADMIN) :
            securityProvider.checkPermission(principal, RecycleUtils.getAssetResourceType(entry), entry.getPath(), ResourceAction.ADMIN);

         if(binEntry != null && securityCheck) {
            RepositoryFolderRecycleBinTableModel report =
               RepositoryFolderRecycleBinTableModel.builder()
                  .from(binEntry.getOriginalPath(),
                        RecycleUtils.getTypeLabel(binEntry.getType()), entry.getPath(),
                        binEntry.getOriginalUser() == null ?
                           Catalog.getCatalog().getString("GLOBAL") :
                           binEntry.getOriginalUser().name)
                  .dateDeleted(format.format(binEntry.getTimestamp()))
                  .build();

            table.add(report);
         }
      }
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "settings/content/repository",
         actions = ResourceAction.ACCESS
      )
   )
   @GetMapping("/api/em/content/repository/recycle/node")
   public RepositoryRecycleBinEntryModel getRepositoryRecycleBinEntryModel(
      @RequestParam("path") String path,
      @RequestParam(value = "timeZone", required = false, defaultValue = "") String timeZone)
   {
      RecycleBin.Entry entry = recycleBin.getEntry(path);

      if(entry == null) {
         return null;
      }

      SimpleDateFormat format = Tool.createGregorianDateFormat(SreeEnv.getProperty("format.date.time"));
      format.setTimeZone(timeZone.isEmpty() ? TimeZone.getDefault() : TimeZone.getTimeZone(timeZone));

      return RepositoryRecycleBinEntryModel.builder()
         .path(entry.getPath())
         .originalPath(entry.getOriginalPath())
         .originalName(entry.getName())
         .originalType(RecycleUtils.getTypeLabel(entry.getType()))
         .timestamp(entry.getTimestamp())
         .timeLabel(format.format(entry.getTimestamp()))
         .build();
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "settings/content/repository",
         actions = ResourceAction.ACCESS
      )
   )
   @PostMapping("/api/em/content/repository/folder/recycleBin/delete")
   public String deleteRecycleBinFolder(
      @RequestBody() RepositoryFolderRecycleBinSettingsModel model, Principal principal) {
      List<RepositoryFolderRecycleBinTableModel> table = model.table();
      ArrayList<TreeNodeInfo> recycleNodes = new ArrayList<>();

      for(RepositoryFolderRecycleBinTableModel item : table) {
         String path = item.path();
         path = SUtil.isMyDashboard(item.originalPath()) ? Tool.MY_DASHBOARD + "/" + path : path;
         RecycleBin.Entry binEntry  = recycleBin.getEntry(path);

         final TreeNodeInfo recycleNodeInfo = new TreeNodeInfo.Builder()
            .label(binEntry.getName())
            .path(binEntry.getPath())
            .type(binEntry.getType())
            .build();

         recycleNodes.add(recycleNodeInfo);
      }

      TreeNodeInfo[] recycleNodesInfo = new TreeNodeInfo[recycleNodes.size()];
      repositoryObjectService.deleteNodes(
         recycleNodes.toArray(recycleNodesInfo), principal, false, false);

      return null;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "settings/content/repository",
         actions = ResourceAction.ACCESS
      )
   )
   @PostMapping("/api/em/content/repository/folder/recycleBin/restore")
   public String restoreRecycleBinFolder(
      @RequestBody() RepositoryFolderRecycleBinSettingsModel model, Principal principal)
      throws Exception
   {
      List<RepositoryFolderRecycleBinTableModel> table = model.table();
      boolean overwrite = model.overwrite();

      for(RepositoryFolderRecycleBinTableModel item : table) {
         String path = item.path();
         path = SUtil.isMyDashboard(item.originalPath()) ? Tool.MY_DASHBOARD + "/" + path : path;
         restoreNode(path, overwrite, principal);
      }

      return null;
   }

   @Secured(
      @RequiredPermission(
         resourceType = ResourceType.EM_COMPONENT,
         resource = "settings/content/repository",
         actions = ResourceAction.ACCESS
      )
   )
   @PostMapping("api/em/content/repository/tree/recycleNode/restore")
   public String restoreRecycleBinEntry(@RequestBody Map<String, String> entryPath,
                                      Principal principal)
      throws Exception
   {
      boolean overwrite = Boolean.parseBoolean(entryPath.get("overwrite"));
      return restoreNode(entryPath.get("path"), overwrite, principal);
   }

   public String restoreNode(String path, boolean overwrite, Principal principal) throws Exception {
      RecycleBin.Entry rEntry  = recycleBin.getEntry(path);

      if(rEntry == null) {
         return null;
      }

      if(rEntry.isSheet()) {
         RecycleUtils.restoreSheet(rEntry, overwrite, principal, recycleBin);
      }
      else if(rEntry.isFolder()) {
         try {
            if(rEntry.isWSFolder()) {
               return RecycleUtils.restoreWSFolder(rEntry, overwrite, principal, recycleBin);
            }
            else {
               return RecycleUtils.restoreRepositoryFolder(rEntry, overwrite, principal, recycleBin);
            }
         }
         catch(Exception ex) {
            throw new MessageException("Failed to change registry folder from " + path +
               " to " + rEntry.getOriginalPath(), ex);
         }
      }

      return null;
   }

   private final RepositoryObjectService repositoryObjectService;
   private final ContentRepositoryTreeService contentRepositoryTreeService;
   private final SecurityProvider securityProvider;
   private final RepletRegistryService registryManager;
   private final IndexedStorage indexedStorage;
   private final RecycleBin recycleBin;
   private final SecurityEngine securityEngine;
   private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
}
