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
package inetsoft.web.portal.controller.database;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.util.XUtil;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.content.database.model.DataModelFolderManagerService;
import inetsoft.web.portal.controller.SearchComparator;
import inetsoft.web.portal.data.DataModelBrowserModel;
import inetsoft.web.portal.model.database.*;
import inetsoft.web.wiz.WizUtil;
import org.apache.commons.io.FileExistsException;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.FileNotFoundException;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

@Service
public class DatabaseModelBrowserService {
   public DatabaseModelBrowserService(DataSourceService dataSourceService,
                                      XRepository repository,
                                      PhysicalModelManagerService physicalModelManagerService,
                                      LogicalModelService modelService,
                                      SecurityEngine securityEngine,
                                      DataModelFolderManagerService folderManagerService,
                                      RenameTransformHandler renameTransformHandler)
   {
      this.dataSourceService = dataSourceService;
      this.repository = repository;
      this.physicalModelManagerService = physicalModelManagerService;
      this.modelService = modelService;
      this.securityEngine = securityEngine;
      this.folderManagerService = folderManagerService;
      this.renameTransformHandler = renameTransformHandler;
   }

   public DatabaseDataModelBrowserModel getDataModelBrowseModel(String database, String folder,
                                                                Principal principal, boolean allChild)
      throws Exception
   {
      DatabaseDataModelBrowserModel model = new DatabaseDataModelBrowserModel();
      boolean dbEditable =
         dataSourceService.checkPermission(database, ResourceAction.WRITE, principal);
      boolean dbDeletable =
         dataSourceService.checkPermission(database, ResourceAction.DELETE, principal);
      model.setDbEditable(dbEditable);
      model.setDbDeletable(dbDeletable);
      model.setDateFormat(Tool.getDateFormatPattern());

      AssetListBrowseModel listModel = new AssetListBrowseModel();
      boolean isRoot = dataSourceService.isRootDataModelFolder(folder);

      if(isRoot) {
         listModel.setEditable(dbEditable);
         listModel.setDeletable(dbDeletable);
      }
      else {
         String folderPath = database + "/" + folder;
         listModel.setEditable(dataSourceService.checkDataModelFolderPermission(
            folderPath, ResourceAction.WRITE, principal));
         listModel.setDeletable(dataSourceService.checkDataModelFolderPermission(
            folderPath, ResourceAction.DELETE, principal));
      }

      List<AssetItem> result = new ArrayList<>();

      if(isRoot) {
         result.addAll(getDataModelFolders(database, false, principal));
      }

      result.addAll(dataSourceService.getPhysicalModels(database, folder, principal, allChild));
      result.addAll(dataSourceService.getLogicalModels(database, folder, principal, allChild));
      listModel.setItems(result.toArray(new AssetItem[result.size()]));
      listModel.setDbPartitionCount(dataSourceService.getDatabasePartitionCount(database));
      model.setListModel(listModel);

      return model;
   }

   public DatabaseDataModelBrowserModel getSearchDataModelNames(String database, String folder, String query,
                                                                Principal principal, boolean allChild)
      throws Exception
   {
      DatabaseDataModelBrowserModel model = getDataModelBrowseModel(database, folder, principal, allChild);
      AssetListBrowseModel listModel = model.getListModel();
      AssetItem[] items = listModel.getItems();
      String[] names = Arrays.stream(items)
         .flatMap(item -> {
            if(item instanceof PhysicalModel && ((PhysicalModel) item).getExtendViews() != null) {
               return Stream.concat(Stream.of(item),
                  ((PhysicalModel) item).getExtendViews().stream());
            }
            else if(item instanceof LogicalModel &&
               ((LogicalModel) item).getExtendModels() != null)
            {
               return Stream.concat(Stream.of(item),
                  ((LogicalModel) item).getExtendModels().stream());
            }

            return Stream.of(item);
         })
         .filter((item) -> item.getName().toLowerCase().indexOf(query.toLowerCase()) != -1)
         .sorted((a, b) -> new SearchComparator.StringComparator(query).compare(a.getName(), b.getName()))
         .map((item) -> item.getName())
         .distinct()
         .toArray(String[]::new);
      listModel.setNames(names);
      listModel.setItems(null);

      return model;
   }

   public DatabaseDataModelBrowserModel getSearchDataModel(String database, String folder, String query,
                                                           Principal principal)
      throws Exception
   {
      DatabaseDataModelBrowserModel model = getDataModelBrowseModel(database, folder, principal, true);
      AssetListBrowseModel listModel = model.getListModel();
      AssetItem[] items = listModel.getItems();
      items = Arrays.stream(items)
         .map((item) -> filterItem(item, query))
         .filter((item) -> item != null)
         .sorted((a, b) -> new SearchComparator.DataModelBrowserComparator(query).compare(a, b))
         .toArray(AssetItem[]::new);
      listModel.setItems(items);

      return model;
   }

   /**
    * Filter the items and their children.
    * @param items items.
    * @param filter filter string.
    * @param <T>
    * @return
    */
   private <T extends AssetItem> List<T> filterItems(List<T> items, String filter) {
      List<T> result = new ArrayList<>();

      if(items == null || items.isEmpty()) {
         return result;
      }

      for(T item : items) {
         if(filterItem(item, filter) != null) {
            result.add(item);
         }
      }

      return result;
   }

   /**
    * Filter the item and children.
    * @param item item.
    * @param filter filter string.
    * @return
    */
   private AssetItem filterItem(AssetItem item, String filter) {
      if(item.getName().toLowerCase().indexOf(filter.toLowerCase()) != -1) {
         return item;
      }

      if(item instanceof LogicalModel) {
         LogicalModel logicalModel = (LogicalModel) item;
         List<LogicalModel> matchExtend = filterItems(logicalModel.getExtendModels(), filter);

         if(matchExtend != null && !matchExtend.isEmpty()) {
            ((LogicalModel) item).setExtendModels(matchExtend);

            return item;
         }
      }

      if(item instanceof PhysicalModel) {
         PhysicalModel physicalModel = (PhysicalModel) item;
         List<PhysicalModel> matchExtend = filterItems(physicalModel.getExtendViews(), filter);

         if(matchExtend != null && !matchExtend.isEmpty()) {
            ((PhysicalModel) item).setExtendViews(matchExtend);

            return item;
         }
      }

      return null;
   }

   public DataModelBrowserModel getBrowserModel(String database, boolean root, Principal principal)
      throws Exception
   {
      List<DataModelFolder> folders = getDataModelFolders(database, root, principal);

      return DataModelBrowserModel.builder()
         .addAllDataModelList(folders)
         .addAllCurrentFolder(getCurrentFolders(root))
         .root(root)
         .build();
   }

   private List<DataModelFolder> getCurrentFolders(boolean root) {
      List<DataModelFolder> result = new ArrayList<>();

      if(!root) {
         DataModelFolder folder = new DataModelFolder();
         folder.setName("");
         folder.setPath("/");
         result.add(folder);
      }

      return result;
   }

   private List<DataModelFolder> getDataModelFolders(String database, boolean listRoot,
                                                     Principal principal)
      throws Exception
   {
      List<DataModelFolder> result = new ArrayList<>();
      XDataModel dataModel = dataSourceService.getDataModel(database);

      if(dataModel == null) {
         return result;
      }

      if(listRoot) {
         DataModelFolder folderModel = new DataModelFolder();
         folderModel.setName("");
         folderModel.setPath("/");
         result.add(folderModel);
      }
      else {
         if(!dataSourceService.checkPermission(database, ResourceAction.READ, principal)) {
            return result;
         }

         String[] folders = dataModel.getFolders();

         for(int i = 0; folders != null && i < folders.length; i++) {
            String folder = folders[i];
            String path = database + "/" + folder;

            // Redmine #82578: check as the de-tagged caller; the engine approves every wiz principal
            if(!WizUtil.checkPermission(securityEngine, principal, ResourceType.DATA_MODEL_FOLDER,
                                        path, ResourceAction.READ))
            {
               continue;
            }

            boolean editable = WizUtil.checkPermission(securityEngine, principal,
               ResourceType.DATA_MODEL_FOLDER, path, ResourceAction.WRITE);
            boolean deletable = WizUtil.checkPermission(securityEngine, principal,
               ResourceType.DATA_MODEL_FOLDER, path, ResourceAction.DELETE);

            DataModelFolder folderModel = new DataModelFolder();
            folderModel.setName(folder);
            folderModel.setPath(folder);
            folderModel.setEditable(editable);
            folderModel.setDeletable(deletable);
            folderModel.setDatabaseName(database);
            setFolderCreatedInfo(folderModel, dataModel, folder);
            result.add(folderModel);
         }
      }

      return result;
   }

   /**
    * Populate the created-by/created-date fields on a data model folder bean.
    */
   private void setFolderCreatedInfo(DataModelFolder folderModel, XDataModel dataModel,
                                     String folder)
   {
      String createdByKey = dataModel.getFolderCreatedBy(folder);

      if(createdByKey != null) {
         SecurityProvider provider = securityEngine.getSecurityProvider();
         IdentityID createdUserID = IdentityID.getIdentityIDFromKey(createdByKey);
         User user = provider.getUser(createdUserID);

         if(user != null) {
            folderModel.setCreatedBy(user.getAlias() == null ? user.getName() : user.getAlias());
         }
         else {
            folderModel.setCreatedBy(SUtil.getUserAlias(createdUserID));
         }
      }

      long createdDate = dataModel.getFolderCreatedDate(folder);
      String dateLabel = "";

      if(createdDate > 0) {
         LocalDateTime cdate = new Date(createdDate).toInstant()
            .atZone(ZoneId.systemDefault()).toLocalDateTime();
         String fmt = SreeEnv.getProperty("format.date.time");
         DateTimeFormatter df = DateTimeFormatter.ofPattern(fmt);
         dateLabel = df.format(cdate);
      }

      folderModel.setCreatedDate(createdDate > 0 ? createdDate : -1);
      folderModel.setCreatedDateLabel(dateLabel);
   }

   public void moveDataModels(String database, List<AssetItem> items, String folder,
                              Principal principal)
      throws Exception
   {
      XDataModel dataModel = this.dataSourceService.getDataModel(database);

      if(database == null || items == null || items.size() == 0 || folder == null) {
         return;
      }

      if(dataSourceService.isRootDataModelFolder(folder)) {
         if(!dataSourceService.checkPermission(database, ResourceAction.WRITE, principal)) {
            throw new SecurityException(String.format("Unauthorized access to resource \"%s\" by %s",
               database, principal));
         }
      }
      else {
         String folderPath = database + "/" + folder;

         if(!securityEngine.checkPermission(principal,
            ResourceType.DATA_MODEL_FOLDER, folderPath, ResourceAction.WRITE))
         {
            throw new SecurityException(String.format("Unauthorized access to resource \"%s\" by %s",
               folderPath, principal));
         }
      }

      String[] folders = dataModel.getFolders();
      boolean isRoot = "/".equals(folder) || "".equals(folder);

      if(!isRoot && !ArrayUtils.contains(folders, folder)) {
         throw new FileExistsException(database + "/" + folder);
      }

      RenameDependencyInfo dinfo = new RenameDependencyInfo();

      for(AssetItem item : items) {
         if(item instanceof LogicalModel &&
            StringUtils.isEmpty(((LogicalModel) item).getParentModel()))
         {
            changeModelFolder(dataModel, item.getName(), folder, principal);
         }
         else if(item instanceof PhysicalModel &&
            StringUtils.isEmpty(((PhysicalModel) item).getParentView()))
         {
            changeViewFolder(dataModel, item.getName(), folder, principal);
         }
      }
   }

   private void changeModelFolder(XDataModel dataModel, String name, String folder,
                                  Principal principal)
      throws Exception
   {
      XLogicalModel logicalModel = dataModel.getLogicalModel(name);

      if(logicalModel == null) {
         return;
      }

      String database = dataModel.getDataSource();
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      String oldFolder = logicalModel.getFolder();
      boolean isRoot = folder == null || "/".equals(folder) || "".equals(folder);
      String oldPath = database + XUtil.DATAMODEL_FOLDER_SPLITER + (oldFolder == null ? name :
         oldFolder + XUtil.DATAMODEL_PATH_SPLITER + name);
      String newPath = database + XUtil.DATAMODEL_FOLDER_SPLITER + (isRoot ? name :
         folder + XUtil.DATAMODEL_PATH_SPLITER + name);
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal),
         ActionRecord.ACTION_NAME_MOVE, oldPath, ActionRecord.OBJECT_TYPE_LOGICAL_MODEL,
         null, ActionRecord.ACTION_STATUS_SUCCESS,
         "Target Entry: " + newPath);

      try {
         for(ResourceAction action : EnumSet.of(ResourceAction.WRITE, ResourceAction.DELETE)) {
            if(!modelService.checkPermission(database, logicalModel.getFolder(), name, null,
                                             action, principal))
            {
               throw new SecurityException(
                  String.format("Unauthorized access to resource \"%s\" by %s",
                                database + "/" + name, principal));
            }
         }

         if(Tool.equals(logicalModel.getFolder(), oldFolder)) {
            logicalModel.setFolder(isRoot ? null : folder);
            dataModel.addLogicalModel(logicalModel);
         }

         RenameInfo rinfo = new RenameInfo(oldFolder, folder,RenameInfo.LOGIC_MODEL | RenameInfo.FOLDER);
         rinfo.setOldPath(oldPath);
         rinfo.setNewPath(newPath);
         AssetEntry oentry = new AssetEntry(AssetRepository.QUERY_SCOPE,
            AssetEntry.Type.LOGIC_MODEL,logicalModel.getDataSource() + "/" + name,null);
         List<AssetObject> entries = DependencyTransformer.getDependencies(oentry.toIdentifier());

         if(entries == null) {
            return;
         }

         for(AssetObject obj : entries) {
            dinfo.addRenameInfo(obj, rinfo);
         }

         renameDataModelPermission(database, oldFolder, isRoot ? null : folder, name);

         DependencyTransformer.createExtendModelDepInfoForFolderChanged(dinfo, logicalModel,
            oldFolder, folder);
         renameTransformHandler.addTransformTask(dinfo);
      }
      catch(Exception ex) {
         actionRecord.setActionError(ex.getMessage() + ", Target Entry: " + newPath);
         throw ex;
      }
      finally {
         if(actionRecord != null) {
            Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
            actionRecord.setActionTimestamp(actionTimestamp);
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }
   }

   /**
    * Moves the QUERY permission of a logical model from its old folder to its new folder. The
    * resources are built from the folder names, as the permission is stored, rather than parsed
    * from a model path, which can't tell a folder from a model with the same leading name.
    */
   private void renameDataModelPermission(String database, String oldFolder, String newFolder,
                                          String name)
   {
      String resourcePathFrom = XUtil.getLogicalModelResourceName(database, oldFolder, name);
      String resourcePathTo = XUtil.getLogicalModelResourceName(database, newFolder, name);

      if(resourcePathFrom.equals(resourcePathTo)) {
         return;
      }

      Permission permission = securityEngine.getPermission(ResourceType.QUERY, resourcePathFrom);

      // Bug #78217, the model is already moved, a failed permission write must not stop the
      // dependency transform or the move of the other models
      if(permission != null) {
         AbstractAssetEngine.movePermissionBestEffort(securityEngine, ResourceType.QUERY,
                                                      resourcePathFrom, resourcePathTo, permission);
      }
   }

   private void changeViewFolder(XDataModel dataModel, String name, String folder,
                                 Principal principal)
      throws Exception
   {
      XPartition partition = dataModel.getPartition(name);

      if(partition == null) {
         return;
      }

      boolean isRoot = folder == null || "/".equals(folder) || "".equals(folder);
      String database = dataModel.getDataSource();
      String oldPath = partition.getFolder() == null ?
         Tool.buildString(database, XUtil.DATAMODEL_PATH_SPLITER, name) :
         Tool.buildString(database, XUtil.DATAMODEL_FOLDER_SPLITER, partition.getFolder(),
         XUtil.DATAMODEL_PATH_SPLITER, name);
      String newPath = isRoot ? Tool.buildString(database, XUtil.DATAMODEL_PATH_SPLITER, name) :
         Tool.buildString(database, XUtil.DATAMODEL_FOLDER_SPLITER, folder,
         XUtil.DATAMODEL_PATH_SPLITER, name);
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal),
          ActionRecord.ACTION_NAME_MOVE, oldPath,ActionRecord.OBJECT_TYPE_PHYSICAL_VIEW,
         null, ActionRecord.ACTION_STATUS_SUCCESS,
         "Target Entry: " + newPath);

      try {
         if(partition.getFolder() == null &&
            !dataSourceService.checkPermission(database, ResourceAction.WRITE, principal) ||
            partition.getFolder() != null &&
            !dataSourceService.checkDataModelFolderPermission(
               database + "/" + partition.getFolder(), ResourceAction.WRITE, principal))
         {
            throw new SecurityException(
               String.format("Unauthorized access to resource \"%s\" by %s",
                  oldPath, principal.getName()));
         }

         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         RenameInfo rinfo = new RenameInfo(partition.getFolder(), folder,
            RenameInfo.PARTITION | RenameInfo.FOLDER);
         rinfo.setOldPath(oldPath);
         rinfo.setNewPath(newPath);
         AssetEntry oentry = new AssetEntry(AssetRepository.QUERY_SCOPE,
            AssetEntry.Type.PARTITION,database + "/" + name,null);
         List<AssetObject> entries = DependencyTransformer.getDependencies(oentry.toIdentifier());

         if(entries == null) {
            return;
         }

         for(AssetObject obj : entries) {
            dinfo.addRenameInfo(obj, rinfo);
         }

         DependencyTransformer.createExtendViewDepInfoForFolderChanged(
            dinfo, partition, oldPath, newPath, rinfo, oentry.getPath());
         renameTransformHandler.addTransformTask(dinfo);

         partition.setFolder(isRoot ? null : folder);
         dataModel.addPartition(partition);
      }
      catch(Exception ex) {
         actionRecord.setActionError(ex.getMessage() + ", Target Entry: " + newPath);
         throw ex;
      }
      finally {
         if(actionRecord != null) {
            Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
            actionRecord.setActionTimestamp(actionTimestamp);
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }
   }

   public boolean deleteDataModels(String database, List<AssetItem> items, Principal principal)
      throws Exception
   {
      XDataModel dataModel = dataSourceService.getDataModel(database);

      if(dataModel == null) {
         throw new FileExistsException(database);
      }

      List<LogicalModel> logicalModels = new ArrayList<>();
      List<PhysicalModel> physicalViews = new ArrayList<>();
      List<DataModelFolder> folders = new ArrayList<>();

      for(AssetItem item : items) {
         if(item instanceof LogicalModel) {
            logicalModels.add((LogicalModel) item);
         }
         else if(item instanceof PhysicalModel) {
            physicalViews.add((PhysicalModel) item);
         }
         else if(item instanceof DataModelFolder) {
            folders.add((DataModelFolder) item);
         }
      }

      boolean allItemDeleted = true;

      for(DataModelFolder folder : folders) {
         allItemDeleted = allItemDeleted &&
            folderManagerService.deleteDataModelFolder(database, folder.getName(), principal);
      }

      for(LogicalModel logicalModel : logicalModels) {
         if(!StringUtils.isEmpty(logicalModel.getParentModel())) {
            boolean containsBase = logicalModels.stream()
               .anyMatch(model -> Tool.equals(model.getName(), logicalModel.getParentModel()));

            if(containsBase) {
               continue;
            }

            XLogicalModel parentModel = dataModel.getLogicalModel(logicalModel.getParentModel());

            if(parentModel != null) {
               modelService.removeModel(database, parentModel.getFolder(), logicalModel.getName(),
                  logicalModel.getParentModel(), principal);
            }
         }
         else {
            XLogicalModel model = dataModel.getLogicalModel(logicalModel.getName());

            if(model == null) {
               continue;
            }

            modelService.removeModel(database, model.getFolder(), logicalModel.getName(),
               null, principal );
         }
      }

      for(PhysicalModel physicalView : physicalViews) {
         if(!StringUtils.isEmpty(physicalView.getParentView())) {
            boolean containsBase = physicalViews.stream()
               .anyMatch(model -> Tool.equals(model.getName(), physicalView.getParentView()));

            if(containsBase) {
               continue;
            }

            XPartition parentPartition = dataModel.getPartition(physicalView.getParentView());

            if(parentPartition != null) {
               allItemDeleted = allItemDeleted &&
                  physicalModelManagerService.removeModel(database, parentPartition.getFolder(),
                     physicalView.getName(), physicalView.getParentView(), principal);
            }
         }
         else {
            XPartition partition = dataModel.getPartition(physicalView.getName());

            if(partition != null) {
               allItemDeleted = allItemDeleted &&
                  physicalModelManagerService.removeModel(database, partition.getFolder(),
                     physicalView.getName(), physicalView.getParentView(), principal);
            }
         }
      }

      return allItemDeleted;
   }

   public boolean dataModelFolderDuplicateCheck(String databasePath, String folderName)
      throws Exception
   {
      XDataModel dataModel = dataSourceService.getDataModel(databasePath);

      if(dataModel == null || dataModel.getFolders() == null) {
         return false;
      }

      return ArrayUtils.contains(dataModel.getFolders(), folderName);
   }

   /**
    * Rename a data model folder.
    * @param databasePath data base path.
    * @param folderName new folder name.
    * @param oldName old folder name.
    * @param principal
    * @throws Exception
    */
   public void renameDataModelFolder(String databasePath,
                                     String folderName,
                                     String oldName,
                                     Principal principal)
      throws Exception
   {
      renameDataModelFolder(databasePath, folderName, oldName, principal, false);
   }

   /**
    * Rename a data model folder like {@link #renameDataModelFolder}, but a failure of the rename
    * itself (or a data source without a folder list) is thrown instead of logged and swallowed.
    * The failure is still recorded in the audit record. For callers that must not report success
    * for a rename that did not happen.
    */
   public void renameDataModelFolderStrict(String databasePath,
                                           String folderName,
                                           String oldName,
                                           Principal principal)
      throws Exception
   {
      renameDataModelFolder(databasePath, folderName, oldName, principal, true);
   }

   private void renameDataModelFolder(String databasePath, String folderName, String oldName,
                                      Principal principal, boolean rethrow)
      throws Exception
   {
      XDataModel dataModel = dataSourceService.getDataModel(databasePath);

      if(dataModel == null || dataModel.getFolders() == null) {
         if(rethrow) {
            throw new FileNotFoundException(databasePath + "/" + oldName);
         }

         return;
      }

      if(!ArrayUtils.contains(dataModel.getFolders(), oldName)) {
         throw new FileNotFoundException(databasePath + "/" + oldName);
      }

      // the data model browser offers rename only on a folder that is editable and deletable,
      // and the rename moves the folder's permission to the new path, as creating it would
      checkFolderPermission(databasePath, oldName, ResourceAction.WRITE, principal);
      checkFolderPermission(databasePath, oldName, ResourceAction.DELETE, principal);
      checkFolderPermission(databasePath, folderName, ResourceAction.WRITE, principal);

      ActionRecord actionRecord = null;
      String auditOldPath = databasePath + "/" + oldName;
      String auditPath = databasePath + "/" + folderName;

      try {
         String actionName = ActionRecord.ACTION_NAME_RENAME;
         String objectType = ActionRecord.OBJECT_TYPE_FOLDER;
         actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, auditOldPath,
             objectType, null, ActionRecord.ACTION_STATUS_SUCCESS,
            "Target Entry: " + auditPath);
      }
      catch(Exception ignore) {
      }

      try {
         String[] partitions = dataModel.getPartitionNames();

         if(partitions != null) {
            for(String partitionName : partitions) {
               XPartition partition = dataModel.getPartition(partitionName);

               if(partition == null) {
                  continue;
               }

               if(Tool.equals(partition.getFolder(), oldName)) {
                  partition.setFolder(folderName);
                  dataModel.addPartition(partition);
               }
            }
         }

         RenameDependencyInfo dinfo = new RenameDependencyInfo();
         String ds = dataModel.getDataSource();
         List<String> movedModels = new ArrayList<>();

         for(String logicalModelName : dataModel.getLogicalModelNames()) {
            XLogicalModel logicalModel = dataModel.getLogicalModel(logicalModelName);

            if(logicalModel == null) {
               continue;
            }

            if(Tool.equals(logicalModel.getFolder(), oldName)) {
               logicalModel.setFolder(folderName);
               dataModel.addLogicalModel(logicalModel);
               movedModels.add(logicalModelName);
            }

            String opath = ds + XUtil.DATAMODEL_FOLDER_SPLITER + oldName + "^" + logicalModelName;
            String npath = ds + XUtil.DATAMODEL_FOLDER_SPLITER + folderName + "^" + logicalModelName;
            RenameInfo rinfo = new RenameInfo(oldName, folderName,RenameInfo.LOGIC_MODEL | RenameInfo.FOLDER);
            rinfo.setOldPath(opath);
            rinfo.setNewPath(npath);
            AssetEntry oentry = new AssetEntry(AssetRepository.QUERY_SCOPE,
               AssetEntry.Type.LOGIC_MODEL,logicalModel.getDataSource() + "/" + logicalModelName,null);
            List<AssetObject> entries = DependencyTransformer.getDependencies(oentry.toIdentifier());

            if(entries == null) {
               DependencyTransformer.createExtendModelDepInfoForFolderChanged(dinfo, logicalModel,
                  oldName, folderName);
               continue;
            }

            for(AssetObject obj : entries) {
               dinfo.addRenameInfo(obj, rinfo);
            }

            DependencyTransformer.createExtendModelDepInfoForFolderChanged(dinfo, logicalModel,
               oldName, folderName);
         }

         for(String partitionName : dataModel.getPartitionNames()) {
            XPartition partitionModel = dataModel.getPartition(partitionName);

            if(partitionModel == null) {
               continue;
            }

            if(Tool.equals(partitionModel.getFolder(), oldName)) {
               partitionModel.setFolder(folderName);
               dataModel.addPartition(partitionModel);
            }

            String opath = ds + XUtil.DATAMODEL_FOLDER_SPLITER + oldName + "^" + partitionName;
            String npath = ds + XUtil.DATAMODEL_FOLDER_SPLITER + folderName + "^" + partitionName;
            RenameInfo rinfo = new RenameInfo(oldName, folderName,RenameInfo.PARTITION | RenameInfo.FOLDER);

            rinfo.setOldPath(opath);
            rinfo.setNewPath(npath);
            AssetEntry oentry = new AssetEntry(AssetRepository.QUERY_SCOPE,
               AssetEntry.Type.PARTITION,dataModel.getDataSource() + "/" + partitionName,null);
            List<AssetObject> entries = DependencyTransformer.getDependencies(oentry.toIdentifier());

            if(entries == null) {
               DependencyTransformer.createExtendViewDepInfoForFolderChanged(dinfo,
                  partitionModel, opath, npath, rinfo, oentry.getPath());
               continue;
            }

            for(AssetObject obj : entries) {
               dinfo.addRenameInfo(obj, rinfo);
            }

            DependencyTransformer.createExtendViewDepInfoForFolderChanged(dinfo,
               partitionModel, opath, npath, rinfo, oentry.getPath());
         }

         Permission permission = securityEngine.getPermission(
            ResourceType.DATA_MODEL_FOLDER, databasePath + "/" + oldName);
         dataModel.renameFolder(oldName, folderName);
         repository.updateDataModel(dataModel);
         renameTransformHandler.addTransformTask(dinfo);

         // Bug #78217, the folder is already renamed. The permission is written at the new name
         // before it is removed from the old one, so a failed write doesn't delete the only copy
         // of it or stop the permission moves of the models below
         if(permission != null) {
            AbstractAssetEngine.movePermissionBestEffort(securityEngine,
               ResourceType.DATA_MODEL_FOLDER, databasePath + "/" + oldName,
               databasePath + "/" + folderName, permission);
         }

         // the permission of each model in the folder is stored under the folder name
         for(String logicalModelName : movedModels) {
            renameDataModelPermission(ds, oldName, folderName, logicalModelName);
         }
      }
      catch(Exception ex) {
         if(actionRecord != null) {
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
            actionRecord.setActionError(ex.getMessage() + ", Target Entry: " + auditPath);
         }

         LOG.error("Failed to rename " + auditOldPath + " to " + auditPath, ex);

         if(rethrow) {
            throw ex;
         }
      }
      finally {
         if(actionRecord != null) {
            Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
            actionRecord.setActionTimestamp(actionTimestamp);
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }
   }

   private void checkFolderPermission(String databasePath, String folderName,
                                      ResourceAction action, Principal principal)
      throws SecurityException
   {
      String path = databasePath + "/" + folderName;

      if(!securityEngine.checkPermission(principal, ResourceType.DATA_MODEL_FOLDER, path, action)) {
         throw new SecurityException(
            "Unauthorized access to resource \"" + path + "\" by user " + principal);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(DatabaseModelBrowserService.class);
   private final DataSourceService dataSourceService;
   private final XRepository repository;
   private final PhysicalModelManagerService physicalModelManagerService;
   private final LogicalModelService modelService;
   private final SecurityEngine securityEngine;
   private final DataModelFolderManagerService folderManagerService;
   private final RenameTransformHandler renameTransformHandler;
}
