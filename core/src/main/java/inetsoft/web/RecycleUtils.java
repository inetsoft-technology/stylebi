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
package inetsoft.web;

import inetsoft.mv.SharedMVUtil;
import inetsoft.report.internal.Util;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.XUtil;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.rmi.RemoteException;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import static inetsoft.uql.asset.AssetRepository.REPORT_SCOPE;

/**
 * Utility methods operating for recycle bin.
 *
 * @version 13.1
 * @author InetSoft Technology Corp
 */
public final class RecycleUtils {
   /**
    * Name of the recycle bin folder.
    */
   public static final String RECYCLE_BIN_FOLDER = "Recycle Bin";
   public static final String RECYCLE_FILE_NAME = "server-recycle-bin.xml";
   private static final String MY_WORKSHEETS_PREFIX = "Worksheets/";
   public static final String MY_REPORT_RECYCLE
      = Tool.MY_DASHBOARD + "/" + RecycleUtils.RECYCLE_BIN_FOLDER;

   /**
    * Check if the specified asset is in the recycle bin folder.
    *
    * @param path the path to the asset.
    *
    * @return <tt>true</tt> if in the recycle bin; <tt>false</tt> otherwise.
    */
   public static boolean isInRecycleBin(String path) {
      if(path == null) {
         return false;
      }

      // a user's own recycled entries are addressed under "My Dashboards/" and, for worksheet
      // folders, "My Dashboards/Worksheets/"; the global worksheet folder listing
      // (RepletRegistryService) uses "Repository/Worksheets/"; "Worksheets/" alone is an
      // ordinary folder
      String p = path;
      String myPrefix = Tool.MY_DASHBOARD + "/";
      String globalWsPrefix = RepositoryEntry.REPOSITORY_FOLDER + "/" + MY_WORKSHEETS_PREFIX;

      if(p.startsWith(myPrefix)) {
         p = p.substring(myPrefix.length());

         if(p.startsWith(MY_WORKSHEETS_PREFIX)) {
            p = p.substring(MY_WORKSHEETS_PREFIX.length());
         }
      }
      else if(p.startsWith(globalWsPrefix)) {
         p = p.substring(globalWsPrefix.length());
      }

      // the bin root itself, or anything below it; not a name that merely starts or contains
      // the text, such as "Recycle Binders" or "Q4 Recycle Bin report"
      return p.equals(RECYCLE_BIN_FOLDER) || p.startsWith(RECYCLE_BIN_FOLDER + "/");
   }

   /**
    * Gets the path in the recycle bin for the specified path.
    *
    * @param path the original path of the asset.
    *
    * @return the recycle bin path of the asset.
    */
   public static String getRecycleBinPath(String path) {
      return path == null || "/".equals(path) ?
         RECYCLE_BIN_FOLDER : RECYCLE_BIN_FOLDER + "/" + path;
   }

   /**
    * Refuses to remove a viewsheet that a scheduled task's action uses. Moving it to the
    * recycle bin drops the action ({@link ScheduleManager#viewsheetRemoved}), and a restore
    * doesn't bring it back; deleting it outright leaves the action naming a missing sheet.
    *
    * @param entry a viewsheet, or a repository folder to check every viewsheet under it. Any
    *              other entry, and one already in the recycle bin, is not checked.
    *
    * @throws MessageException naming the tasks, if any task uses it.
    */
   public static void checkScheduledTasks(AssetEntry entry) {
      if(entry == null || isInRecycleBin(entry.getPath()) ||
         !entry.isViewsheet() && !entry.isRepositoryFolder())
      {
         return;
      }

      List<ScheduleTask> tasks =
         ScheduleManager.getScheduleManager().getTasksUsingViewsheet(entry);

      if(!tasks.isEmpty()) {
         String key = entry.isRepositoryFolder() ?
            "viewer.viewsheet.deleteFolderInSchedule" : "viewer.viewsheet.deleteInSchedule";
         String names = tasks.stream().map(ScheduleTask::getName)
            .collect(Collectors.joining(", "));
         throw new MessageException(
            Catalog.getCatalog().getString(key, entry.getName(), names),
            LogLevel.DEBUG, false, ConfirmException.ERROR);
      }
   }

   /**
    * Refuses to remove a repository folder holding a viewsheet that a scheduled task uses.
    *
    * @param path  the folder's repository path, under {@link Tool#MY_DASHBOARD} for a user's own.
    * @param owner the owner of a folder under {@link Tool#MY_DASHBOARD}.
    *
    * @throws MessageException naming the tasks, if any task uses such a viewsheet.
    */
   public static void checkScheduledTasks(String path, IdentityID owner) {
      boolean my = SUtil.isMyDashboard(path);
      String assetPath = path;

      if(my) {
         int idx = path.indexOf('/');
         assetPath = idx < 0 ? "/" : path.substring(idx + 1);
      }

      checkScheduledTasks(new AssetEntry(
         my ? AssetRepository.USER_SCOPE : AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.REPOSITORY_FOLDER, assetPath, my ? owner : null));
   }

   public static void moveRepositoryToRecycleBin(RepositoryEntry entry, Principal principal,
                                                 RecycleBin recycleBin, boolean force)
      throws Exception
   {
      if(entry.isFolder()) {
         moveRepositoryFolderToRecycleBin(entry.getPath(), entry.getName(), entry.getOwner(),
                                          principal, recycleBin, force);
      }
   }

   /**
    * Moves a dashboard (repository) folder to the recycle bin.
    *
    * @param force <tt>false</tt> to first check whether any dashboard in the folder or its
    *              subfolders is used by another asset and throw a {@link ConfirmException}
    *              if so; <tt>true</tt> to skip that check (the user already confirmed).
    */
   public static void moveRepositoryFolderToRecycleBin(String path, String name, IdentityID owner,
                                                       Principal principal, RecycleBin recycleBin,
                                                       boolean force)
      throws Exception
   {
      // A "My Reports" folder entry can arrive with an owner set but a path that is not
      // prefixed with the My Reports folder. Without the prefix, the scope/registry
      // resolution below would incorrectly target the global repository and delete a
      // same-named root folder. Normalize using the authoritative owner so the operation
      // stays within the owning user's repository.
      if(path != null && owner != null && !SUtil.isMyReport(path)) {
         path = Tool.MY_DASHBOARD + "/" + path;
      }

      // a confirmed (forced) delete must not drop a task's action either
      checkScheduledTasks(path, owner);

      if(!force) {
         // Must run outside the try below, which would wrap the ConfirmException in a
         // RemoteException and hide the dependency confirm from the controllers.
         checkRepositoryFolderRemoveable(path, owner);
      }

      String newName = UUID.randomUUID().toString().replaceAll("-", "");
      String npath = getRecycleBinPath(newName);
      writeLock.lock();

      try {
         AssetRepository repository = AssetUtil.getAssetRepository(false);
         RepletRegistry registry = getRegistry(path, owner);
         int assetScope = SUtil.isMyDashboard(path) ? AssetRepository.USER_SCOPE :
            AssetRepository.GLOBAL_SCOPE;
         AssetEntry newEntry = new AssetEntry(assetScope, AssetEntry.Type.REPOSITORY_FOLDER, npath,
                                              assetScope == AssetRepository.GLOBAL_SCOPE ? null : owner);

         if(!repository.containsEntry(newEntry.getParent())) {
            repository.addFolder(newEntry.getParent(), principal);
         }

         npath = SUtil.isMyDashboard(path) ? Tool.MY_DASHBOARD + "/" + npath : npath;

         Permission originalPermission = getEntryPermission(ResourceType.REPORT, path);
         String msg = registry.changeFolder(path, npath, principal);
         SharedMVUtil.removeMV(path);

         if("true".equals(msg)) {
            registry.save();
            recycleBin.addEntry(npath, path, name, originalPermission,
                                RepositoryEntry.REPOSITORY | RepositoryEntry.FOLDER,
                                assetScope, owner);
            // Bug #78217, the folder is already in the recycle bin, which records its permission
            AbstractAssetEngine.setPermissionBestEffort(
               SecurityEngine.getSecurity(), ResourceType.REPORT, npath, originalPermission);
         }
         else {
            throw new RemoteException(msg);
         }
      }
      catch(MessageException e) {
         throw e;
      }
      catch(Exception ex) {
         throw new RemoteException("Failed to change registry folder from " +
            path + " to " + npath, ex);
      }
      finally {
         writeLock.unlock();
      }
   }

   /**
    * Permanently deletes a live dashboard (repository) folder without moving it to the recycle
    * bin. The registry removal also removes the folder's permission and the contained assets.
    *
    * @param force <tt>false</tt> to first check whether any dashboard in the folder or its
    *              subfolders is used by another asset and throw a {@link ConfirmException}
    *              if so; <tt>true</tt> to skip that check (the user already confirmed).
    */
   public static void deleteRepositoryFolder(String path, IdentityID owner, boolean force)
      throws Exception
   {
      if(path != null && owner != null && !SUtil.isMyReport(path)) {
         path = Tool.MY_DASHBOARD + "/" + path;
      }

      if(!force) {
         checkRepositoryFolderRemoveable(path, owner);
      }

      writeLock.lock();

      try {
         RepletRegistry registry = getRegistry(path, owner);

         if(!registry.removeFolder(path)) {
            throw new RemoteException("Failed to remove registry folder " + path);
         }

         registry.save();
         SharedMVUtil.removeMV(path);
      }
      finally {
         writeLock.unlock();
      }
   }

   /**
    * Checks whether any dashboard in a repository folder (or in its subfolders) is used by
    * another asset, the same check a single dashboard delete runs. The check walks the asset
    * engine's mirror of the repository folder. It is dependency-only: the callers already
    * authorized the delete, so no permission check is made here.
    *
    * @param path  the repository folder path, prefixed with My Dashboards for a private folder.
    * @param owner the owner of a private folder, or <tt>null</tt> for a global folder.
    *
    * @throws ConfirmException if a contained dashboard has dependents.
    */
   private static void checkRepositoryFolderRemoveable(String path, IdentityID owner)
      throws Exception
   {
      if(path == null) {
         return;
      }

      boolean myDashboard = SUtil.isMyDashboard(path);
      String assetPath = myDashboard && path.startsWith(Tool.MY_DASHBOARD + "/") ?
         path.substring(Tool.MY_DASHBOARD.length() + 1) : path;
      AssetEntry folderEntry = new AssetEntry(
         myDashboard ? AssetRepository.USER_SCOPE : AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.REPOSITORY_FOLDER, assetPath, myDashboard ? owner : null);

      try {
         AssetRepository repository = AssetUtil.getAssetRepository(false);

         if(repository.containsEntry(folderEntry)) {
            repository.checkFolderRemoveable(folderEntry, null);
         }
      }
      catch(ConfirmException e) {
         throw e;
      }
      catch(Exception e) {
         // A damaged asset mirror (missing subfolder record, non-sheet child) must not block a
         // folder delete that the registry can perform, so log it and proceed without a check.
         LOG.warn("Failed to check the dependencies of repository folder {}, deleting it " +
                     "without a dependency check: {}", path, e.getMessage());
         LOG.debug("Repository folder dependency check failed", e);
      }
   }

   public static void moveSheetToRecycleBin(AssetEntry oldEntry, Principal principal,
                                            RecycleBin recycleBin, boolean force)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      // a confirmed (forced) delete must not drop a task's action either
      checkScheduledTasks(oldEntry);

      if(!force) {
         repository.checkSheetRemoveable(oldEntry, principal);
      }

      SharedMVUtil.removeMV(oldEntry);

      String newName = UUID.randomUUID().toString().replaceAll("-", "");
      AssetEntry newEntry = new AssetEntry(oldEntry.getScope(),
         oldEntry.getType(), getRecycleBinPath(newName), oldEntry.getUser());

      if(!repository.containsEntry(newEntry.getParent())) {
         repository.addFolder(newEntry.getParent(), principal);
      }

      ResourceType otype = getAssetResourceType(oldEntry);
      String opath = oldEntry.getPath();
      // Permissions are only keyed by path for global-scope assets. A private asset shares its
      // path namespace with a same-named global asset, so the lookup would return the global
      // asset's (or its ancestor's) permission. See AbstractAssetEngine.updatePermission().
      boolean globalScope = oldEntry.getScope() == AssetRepository.GLOBAL_SCOPE;
      Permission originalPermission = globalScope ? getEntryPermission(otype, opath) : null;

      // Bug #84033, the caller may pass a bare entry that has only the path (the Enterprise
      // Manager delete does), the alias and the properties are kept in the stored entry
      AssetEntry stored = repository.getAssetEntry(oldEntry);

      if(stored == null) {
         stored = oldEntry;
      }

      newEntry.setCreatedDate(stored.getCreatedDate());
      newEntry.setCreatedUsername(stored.getCreatedUsername());
      newEntry.setModifiedDate(stored.getModifiedDate());
      newEntry.setModifiedUsername(stored.getModifiedUsername());
      newEntry.addFavoritesUser(stored.getFavoritesUser());
      newEntry.setAlias(stored.getAlias());
      newEntry.copyProperties(stored);

      repository.changeSheet(oldEntry, newEntry, principal, true);

      // Bug #78230, the entry of a sheet that is no longer stored is only removed from its
      // folder (see AbstractAssetEngine.changeSheet0), so nothing was moved to the recycle bin
      if(!repository.containsEntry(newEntry)) {
         LOG.debug("Sheet {} is not stored, it is not added to the recycle bin", opath);
         return;
      }

      recycleBin.addEntry(newEntry.getPath(), oldEntry.getPath(),
         oldEntry.getName(), originalPermission,
         oldEntry.isViewsheet() ? RepositoryEntry.VIEWSHEET :
         RepositoryEntry.WORKSHEET, oldEntry.getScope(), oldEntry.getUser());

      // Bug #78217, the entry is already in the recycle bin, which records its permission
      if(globalScope) {
         AbstractAssetEngine.setPermissionBestEffort(
            SecurityEngine.getSecurity(), otype, newEntry.getPath(), originalPermission);
      }
   }

   public static void moveAssetFolderToRecycleBin(String oldPath, IdentityID owner, Principal principal,
                                                  RecycleBin recycleBin, boolean force)
      throws Exception
   {
      AssetEntry oldEntry;

      if(owner != null) {
         oldEntry = getAssetEntry(AssetEntry.Type.FOLDER, oldPath, owner);
      }
      else {
         oldEntry = getAssetEntry(AssetEntry.Type.FOLDER, oldPath);
      }

      moveAssetFolderToRecycleBin(oldEntry, principal, recycleBin, force);
   }

   public static void moveAssetFolderToRecycleBin(AssetEntry oldEntry, Principal principal,
                                                  RecycleBin recycleBin, boolean force)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);

      if(!force) {
         repository.checkFolderRemoveable(oldEntry, principal);
      }

      // no recycle bin for report embedded folder
      if(oldEntry.getScope() == REPORT_SCOPE) {
         repository.removeFolder(oldEntry, principal, true);
         return;
      }

      String newName = UUID.randomUUID().toString().replaceAll("-", "");
      AssetEntry newEntry = new AssetEntry(oldEntry.getScope(),
         AssetEntry.Type.FOLDER, getRecycleBinPath(newName), oldEntry.getUser());

      if(!repository.containsEntry(newEntry.getParent())) {
         repository.addFolder(newEntry.getParent(), principal);
      }

      newEntry.setCreatedDate(oldEntry.getCreatedDate());
      newEntry.setCreatedUsername(oldEntry.getCreatedUsername());
      newEntry.setModifiedDate(oldEntry.getModifiedDate());
      newEntry.setModifiedUsername(oldEntry.getModifiedUsername());

      ResourceType otype = getAssetResourceType(oldEntry);
      String opath = oldEntry.getPath();
      // Permissions are only keyed by path for global-scope assets; see the same guard in
      // moveSheetToRecycleBin() and AbstractAssetEngine.updatePermission().
      boolean globalScope = oldEntry.getScope() == AssetRepository.GLOBAL_SCOPE;
      Permission originalPermission = globalScope ? getEntryPermission(otype, opath) : null;

      repository.changeFolder(oldEntry, newEntry, principal, true);
      recycleBin.addEntry(newEntry.getPath(), oldEntry.getPath(), oldEntry.getName(),
         originalPermission, RepositoryEntry.WORKSHEET_FOLDER, oldEntry.getScope(),
         oldEntry.getUser());

      // Bug #78217, the entry is already in the recycle bin, which records its permission
      if(globalScope) {
         AbstractAssetEngine.setPermissionBestEffort(
            SecurityEngine.getSecurity(), otype, newEntry.getPath(), originalPermission);
      }
   }

   public static void restoreSheet(RecycleBin.Entry rEntry, boolean overwrite,
                                   Principal principal, RecycleBin recycleBinFile)
      throws Exception
   {
      String path = rEntry.getOriginalScope() == AssetRepository.USER_SCOPE ?
         Tool.MY_DASHBOARD + "/" + rEntry.getPath() : rEntry.getPath();
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      boolean isViewsheet = rEntry.getType() != RepositoryEntry.WORKSHEET;
      IdentityID user = rEntry.getOriginalUser();
      AssetEntry oldEntry = getSheetEntry(path, isViewsheet, user);

      if(oldEntry == null) {
         throw new MessageException("Failed to restore sheet, the recycled asset at " +
            path + " owned by " + (user == null ? null : user.getLabel()) + " could not be found");
      }

      if(SUtil.isMyDashboard(path)) {
         oldEntry = getAssetEntry(oldEntry.getType(), path, user);
      }
      else {
         oldEntry = getAssetEntry(oldEntry.getType(), path);
      }

      if(oldEntry == null) {
         throw new MessageException("Failed to restore sheet, the recycled asset at " +
            path + " owned by " + (user == null ? null : user.getLabel()) + " could not be found");
      }

      String originalPath = rEntry.getOriginalPath();
      originalPath = SUtil.isMyDashboard(originalPath) ?
         originalPath.substring(Tool.MY_DASHBOARD.length() + 1) : originalPath;
      AssetEntry newEntry = new AssetEntry(rEntry.getOriginalScope(),
        oldEntry.getType(), originalPath, rEntry.getOriginalUser());
      validatePath(newEntry, principal);

      try {
         repository.getSheet(oldEntry, principal, false, AssetContent.ALL);
      }
      catch(Exception e) {
         LOG.error("Error restoring file metadata, Sheet {} is corrupt", oldEntry.getPath(), e);
      }

      newEntry.copyMetaData(oldEntry);
      // Bug #84033, the alias and the properties of the sheet were kept by the recycle bin entry
      newEntry.setAlias(oldEntry.getAlias());
      newEntry.copyProperties(oldEntry);

      if(AssetUtil.isDuplicatedEntry(repository, newEntry)) {
         if(overwrite) {
            repository.removeSheet(newEntry, principal, true);
         }
         else {
            return;
         }
      }

      if(!repository.containsEntry(newEntry.getParent())) {
         repository.addFolder(newEntry.getParent(), principal);
      }

      repository.changeSheet(oldEntry, newEntry, principal, true);
      recycleBinFile.removeEntry(path);
      ResourceType otype = getAssetResourceType(oldEntry);
      String opath = oldEntry.getPath();
      fixMoveEntryPermission(otype, opath, newEntry.getPath(), rEntry.getPermission(),
                             rEntry.getOriginalScope());
   }

   public static String restoreWSFolder(RecycleBin.Entry rEntry, boolean overwrite,
                                      Principal principal, RecycleBin recycleBinFile)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      String path = rEntry.getPath();
      AssetEntry oldEntry = rEntry.getOriginalUser() == null ?
         getAssetEntry(getFolderType(true), path) :
         getAssetEntry(getFolderType(true), path, rEntry.getOriginalUser());
      oldEntry = getFolderAssetEntry(oldEntry.getParentPath(),
         oldEntry.toIdentifier(), oldEntry.getUser(), true, principal);

      AssetEntry newEntry = new AssetEntry(rEntry.getOriginalScope(),
         AssetEntry.Type.FOLDER, rEntry.getOriginalPath(), rEntry.getOriginalUser());
      validatePath(newEntry, principal);
      newEntry.setCreatedDate(oldEntry.getCreatedDate());
      newEntry.setCreatedUsername(oldEntry.getCreatedUsername());
      newEntry.setModifiedDate(oldEntry.getModifiedDate());
      newEntry.setModifiedUsername(oldEntry.getModifiedUsername());

      if(AssetUtil.isDuplicatedEntry(repository, newEntry)) {
         if(overwrite) {
            ResourceAction action = ResourceAction.valueOf("READ");
            AssetEntry[] entries = repository.getEntries(oldEntry, principal, action);
            RecycleUtils.restoreWSChildren(entries, rEntry, overwrite, principal, recycleBinFile);
            repository.removeFolder(oldEntry, principal, true);
            recycleBinFile.removeEntry(oldEntry.getPath());

            return Catalog.getCatalog(principal).getString("em.archiveSecurity.permissionClear");
         }

         return null;
      }

      if(!repository.containsEntry(newEntry.getParent())) {
         repository.addFolder(newEntry.getParent(), principal);
      }

      repository.changeFolder(oldEntry, newEntry, principal, true);
      recycleBinFile.removeEntry(path);
      ResourceType otype = getAssetResourceType(oldEntry);
      String opath = oldEntry.getPath();
      fixMoveEntryPermission(otype, opath, newEntry.getPath(), rEntry.getPermission(),
                             rEntry.getOriginalScope());

      return null;
   }

   public static void restoreWSChildren(AssetEntry[] entries, RecycleBin.Entry rEntry,
                                        boolean overwrite, Principal principal,
                                        RecycleBin recycleBinFile)
      throws Exception
   {
      for(AssetEntry cEntry: entries) {
         RecycleBin.Entry crentry = new RecycleBin.Entry();
         crentry.setPath(cEntry.getPath());
         crentry.setOriginalPath(rEntry.getOriginalPath() + "/" + cEntry.getName());
         crentry.setOriginalScope(rEntry.getOriginalScope());
         crentry.setOriginalUser(rEntry.getOriginalUser());

         if(cEntry.isFolder()) {
            RecycleUtils.restoreWSFolder(crentry, overwrite, principal, recycleBinFile);
         }
         else {
            crentry.setType(RepositoryEntry.WORKSHEET);
            RecycleUtils.restoreSheet(crentry, overwrite, principal, recycleBinFile);
         }
      }
   }

   public static String restoreRepositoryFolder(RecycleBin.Entry rEntry, boolean overwrite,
                                              Principal principal, RecycleBin recycleBinFile)
      throws Exception
   {
      String path = rEntry.getPath();
      AssetEntry newEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                           AssetEntry.Type.REPOSITORY_FOLDER,
                                           rEntry.getOriginalPath(), null);
      RepletRegistry registry = RecycleUtils.getRegistry(
         rEntry.getOriginalPath(), rEntry.getOriginalUser());
      checkParentFolderExist(rEntry.getOriginalPath(), registry);
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      repository.checkAssetPermission(principal, newEntry.getParent(), ResourceAction.WRITE);

      if(registry.isFolder(rEntry.getOriginalPath())) {
         if(overwrite) {
            AnalyticRepository analyticRepository = SUtil.getRepletRepository();
            ResourceAction action = ResourceAction.valueOf("READ");
            RepositoryEntry[] entries = analyticRepository.getRepositoryEntries(path, principal,
               action, RepositoryEntry.ALL, false);
            RecycleUtils.restoreRepositoryChildren(entries, rEntry, overwrite, principal, recycleBinFile);
            registry.removeFolder(path);
            repository.checkAssetPermission(principal, newEntry.getParent(), ResourceAction.WRITE);
            registry.save();
            recycleBinFile.removeEntry(path);

            return Catalog.getCatalog(principal).getString("em.archiveSecurity.permissionClear");
         }
         else {
            return Catalog.getCatalog(principal).getString("em.content.overwriteDisabled");
         }
      }

      Principal user = rEntry.getOriginalUser() == null ?
         null : new XPrincipal(rEntry.getOriginalUser());
      repository.syncFolders(user);
      String msg = registry.changeFolder(path, rEntry.getOriginalPath(), principal);

      if("true".equals(msg)) {
         registry.save();
         recycleBinFile.removeEntry(path);
      }
      else {
         throw new RemoteException(msg);
      }

      return null;
   }

   public static void restoreRepositoryChildren(RepositoryEntry[] entries, RecycleBin.Entry rEntry,
                                                boolean overwrite, Principal principal,
                                                RecycleBin recycleBinFile)
      throws Exception
   {
      for(RepositoryEntry cEntry: entries) {
         RecycleBin.Entry crentry = new RecycleBin.Entry();
         crentry.setOriginalPath(rEntry.getOriginalPath() + "/" + cEntry.getName());
         crentry.setPath(cEntry.getPath());

         if(cEntry.isFolder()) {
            RecycleUtils.restoreRepositoryFolder(crentry, overwrite, principal, recycleBinFile);
         }
         else if(cEntry.getAssetEntry() != null && cEntry.getAssetEntry().isViewsheet()) {
            crentry.setOriginalScope(cEntry.getAssetEntry().getScope());
            crentry.setType(cEntry.getType());
            crentry.setOriginalUser(cEntry.getOwner());
            RecycleUtils.restoreSheet(crentry, overwrite, principal, recycleBinFile);
         }
      }
   }

   /**
    * Check if parent folder exist in repository. If not, add it.
    *
    * @param opath the path to the replet.
    */
   private static void checkParentFolderExist(String opath, RepletRegistry registry) {
      if(opath.lastIndexOf("/") > 0) {
         String oparent = opath.substring(0, opath.lastIndexOf("/"));

         if(!registry.isFolder(oparent)) {
            registry.addFolder(oparent);
         }
      }
   }

   /**
    * Moves the permission of a restored entry from its recycle bin path to its original path.
    *
    * @param originalScope the scope the entry is restored to. Permissions are only keyed by path
    *                      for global-scope assets, so for any other scope the permission is not
    *                      written to the original path, which would otherwise overwrite (or clear)
    *                      the permission of a same-named global asset. The recycle bin path is
    *                      unique, so its permission is always removed.
    */
   private static void fixMoveEntryPermission(ResourceType type, String oldPath, String newPath,
                                              Permission newPermission, int originalScope)
   {
      SecurityEngine sengine = SecurityEngine.getSecurity();

      // Bug #78217, the entry is already restored and its recycle bin entry removed, so a failed
      // write must not stop the restore of the other entries. The permission is written at the
      // original path before it is removed from the recycle bin path, so a failed write doesn't
      // delete the only copy of it
      if(originalScope == AssetRepository.GLOBAL_SCOPE) {
         AbstractAssetEngine.movePermissionBestEffort(sengine, type, oldPath, newPath,
                                                      newPermission);
      }
      else {
         AbstractAssetEngine.removePermissionBestEffort(sengine, type, oldPath);
      }

      SecurityEngine.touch();
   }

   private static Permission getRecycleEntryPermission() {
      Permission perm = new Permission();
      Set<String> roles = Collections.singleton("Administrator");
      perm.setUserGrantsForOrg(ResourceAction.READ, roles, null );
      perm.setUserGrantsForOrg(ResourceAction.WRITE, roles, null);
      perm.setUserGrantsForOrg(ResourceAction.DELETE, roles, null);

      return perm;
   }

   private static Permission getEntryPermission(ResourceType type, String name) {
      SecurityEngine sengine = SecurityEngine.getSecurity();
      Permission originalPermission = null;
      Permission oEntryPermission = sengine.getPermission(type, name);
      ResourceType currentType = type;
      String currentResource = name;

      if(oEntryPermission != null) {
         originalPermission = oEntryPermission;
      }
      else {
         while(currentType.isHierarchical() && !"/".equals(currentResource)) {
            Resource parent = currentType.getParent(currentResource);

            if(parent != null) {
               currentResource = parent.getPath();
               currentType = parent.getType();
               oEntryPermission = sengine.getPermission(parent.getType(), parent.getPath());

               if(oEntryPermission != null) {
                  originalPermission = oEntryPermission;
                  break;
               }
            }
            else {
               parent = type.getRoot();

               if(parent != null) {
                  originalPermission = sengine.getPermission(parent.getType(), parent.getPath());
               }

               if(originalPermission == null) {
                  return null;
               }

               break;
            }
         }
      }

      return originalPermission;
   }

   /**
    * Get the asset permission prefix.
    *
    * @param entry the specified asset entry.
    * @return the asset premission prefix of the asset entry.
    */
   public static final ResourceType getAssetResourceType(AssetEntry entry) {
      if(entry.isViewsheet() || entry.isRepositoryFolder()) {
         return ResourceType.REPORT;
      }
      else {
         return ResourceType.ASSET;
      }
   }

   /**
    * Convenience method: Get AssetEntry type for folders.
    *
    * @param isWSFolder if worksheet folder.
    */
   private static AssetEntry.Type getFolderType(boolean isWSFolder) {
      return !isWSFolder ? AssetEntry.Type.REPOSITORY_FOLDER : AssetEntry.Type.FOLDER;
   }

   /**
    * Gets specified folder.
    *
    * @param parent       the path to the parent folder.
    * @param id           the id of the entry we are trying to match
    * @param isWSFolder   if worksheet folder.
    *
    * @return the folder.
    */
   private static AssetEntry getFolderAssetEntry(String parent, String id, IdentityID owner,
                                                 boolean isWSFolder, Principal principal)
      throws Exception
   {
      AssetEntry[] entries = getFolderEntries(parent, owner, isWSFolder, principal);

      for(AssetEntry entry : entries) {
         if(entry.toIdentifier().equals(id)) {
            return entry;
         }
      }

      return null;
   }

   /**
    * Gets the child folders of a folder
    *
    * @param path           path to folder
    * @param isWSFolder     if worksheet folder.
    *
    * @return the child entries
    *
    * @throws Exception if entries could not be retrieved
    */
   private static AssetEntry[] getFolderEntries(String path, IdentityID owner, boolean isWSFolder,
                                                Principal principal)
      throws Exception
   {
      return getEntries(path, owner, getFolderType(isWSFolder),
         new AssetEntry.Selector(getFolderType(isWSFolder)), principal);
   }

   /**
    * Gets the assets in the specified parent folder.
    *
    * @param path    the path to the parent folder.
    * @param entryType the type the parent folder.
    * @param selector  the type of assets to return.
    *
    * @return the entries representing the matching assets.
    *
    * @throws Exception if the assets could not be obtained.
    */
   private static AssetEntry[] getEntries(String path, IdentityID owner, AssetEntry.Type entryType,
                                          AssetEntry.Selector selector, Principal principal)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);

      if(repository != null) {
         AssetEntry pentry = owner == null ?
            new AssetEntry(AssetRepository.GLOBAL_SCOPE, entryType, path, null) :
            new AssetEntry(AssetRepository.USER_SCOPE, entryType, path, owner);
         return repository.getEntries(pentry, principal, ResourceAction.READ, selector);
      }

      return new AssetEntry[0];
   }

   /**
    * Gets the entry for a dashboard or dataset.
    * Returns null if the asset can't be found within the AssetRepository.
    *
    * @param path          the path to the dashboard or dataset
    * @param isViewsheet
    *
    * @return the asset entry in the Asset Repository; null if it wasn't found
    *
    * @throws Exception if the asset entry could not be obtained.
    */
   private static AssetEntry getSheetEntry(String path, boolean isViewsheet, IdentityID user)
      throws Exception
   {
      if(isViewsheet) {
         AssetEntry result = SUtil.isMyDashboard(path) ? getAssetEntry(AssetEntry.Type.VIEWSHEET, path,
            user) :
            getAssetEntry(AssetEntry.Type.VIEWSHEET, path);
         return result != null ? result : getAssetEntry(AssetEntry.Type.VIEWSHEET_SNAPSHOT, path);
      }

      if(SUtil.isMyDashboard(path)){
         return getAssetEntry(AssetEntry.Type.WORKSHEET, path, user);
      }
      else{
         return getAssetEntry(AssetEntry.Type.WORKSHEET, path);
      }
   }

   /**
    * Returns AssetEntry with the given properties. Returns null if the asset
    * can't be found within the AssetRepository.
    *
    * The returned entry does not contain metadata; use getAssetEntry(String id)
    * for that.
    * Constructs the entry with AssetRepository.GLOBAL_SCOPE and user = null.
    *
    * @param type Asset type
    * @param path path
    * @return null if the asset is not contained in the AssetRepository
    */
   private static AssetEntry getAssetEntry(AssetEntry.Type type, String path) throws Exception {
      AssetEntry result = null;

      if(path != null) {
         // the entries in recycle bin always be global scope.
         result = new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null);
         result = AssetUtil.getAssetRepository(false).getAssetEntry(result);
      }

      return result;
   }

   private static AssetEntry getAssetEntry(AssetEntry.Type type, String path, IdentityID owner) throws Exception {
      AssetEntry result = null;

      if(SUtil.isMyDashboard(path)) {
         path = path.substring(Tool.MY_DASHBOARD.length() + 1);
      }

      if(path != null) {
         result = new AssetEntry(AssetRepository.USER_SCOPE, type, path, owner);
         result = AssetUtil.getAssetRepository(false).getAssetEntry(result);
      }

      return result;
   }

   /**
    * Make sure the path of the entry to restore exists.
    * @param newEntry the specified entry to be recovered.
    * @param principal the specified user.
    */
   public static void validatePath(AssetEntry newEntry, Principal principal) throws Exception {
      if(SUtil.isMyDashboard(newEntry.getPath())) {
         return;
      }

      AssetEntry parent = newEntry.getParent();
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      RepletRegistry registry = RecycleUtils.getRegistry(
         newEntry.getPath(), newEntry.getUser());

      while(parent != null && !repository.containsEntry(parent)) {
         repository.addFolder(parent, principal);

         if(parent.isRepositoryFolder()) {
            registry.addFolder(parent.getPath());
            registry.save();
         }

         parent = parent.getParent();
      }
   }

   /**
    * Get replet registry.
    * @param name the specified folder or replet name.
    * @param owner the owner of the specified folder or replet.
    * @return replet registry contains the specified folder or replet name.
    */
   public static RepletRegistry getRegistry(String name, IdentityID owner)
      throws Exception
   {
      return SUtil.isMyReport(name) ?
         RepletRegistryManager.getInstance().getRegistry(owner) :
         RepletRegistryManager.getInstance().getRegistry();
   }

   /**
    * Get the original type label of an item in recycle bin.
    */
   public static String getTypeLabel(int type) {
      String typeLabel = "";

      switch(type) {
         case RepositoryEntry.FOLDER:
         case RepositoryEntry.REPOSITORY | RepositoryEntry.FOLDER:
            typeLabel = "folder";
            break;
         case RepositoryEntry.VIEWSHEET:
            typeLabel = "dashboard";
            break;
         case RepositoryEntry.WORKSHEET:
            typeLabel = "worksheet";
            break;
         case RepositoryEntry.WORKSHEET_FOLDER:
            typeLabel = "worksheet folder";
            break;
         case RepositoryEntry.PROTOTYPE:
            typeLabel = "prototype";
            break;
      }

      return typeLabel;
   }

   private static final ReentrantLock writeLock = new ReentrantLock();
   private static final Logger LOG = LoggerFactory.getLogger(RecycleUtils.class);
}
