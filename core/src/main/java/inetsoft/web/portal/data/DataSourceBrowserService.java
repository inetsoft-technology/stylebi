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
package inetsoft.web.portal.data;

import inetsoft.report.internal.Util;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AbstractAssetEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.service.DataSourceRenameException;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.content.repository.FolderDeleteResult;
import inetsoft.web.admin.content.repository.RepositoryObjectService;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.composer.model.ws.*;
import inetsoft.web.portal.controller.SearchComparator;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.viewsheet.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.rmi.RemoteException;
import java.security.Principal;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class DataSourceBrowserService {
   @Autowired
   public DataSourceBrowserService(SecurityEngine securityEngine,
                                   RepositoryObjectService repositoryObjectService,
                                   XRepository repository,
                                   DataSourceService dataSourceService,
                                   DataSourceRegistry dataSourceRegistry,
                                   Config uqlConfig,
                                   RenameTransformHandler renameTransformHandler)
   {
      this.securityEngine = securityEngine;
      this.repository = repository;
      this.repositoryObjectService = repositoryObjectService;
      this.dataSourceService = dataSourceService;
      this.dataSourceRegistry = dataSourceRegistry;
      this.uqlConfig = uqlConfig;
      this.renameTransformHandler = renameTransformHandler;
   }

   public List<DataSourceInfo> getDataSources(String path, boolean root, String[] movingFolders,
                                              Principal principal)
      throws Exception
   {
      Locale locale = getLocale(principal);
      final DataSourceRegistry registry = dataSourceRegistry;
      List<DataSourceInfo> dataSources = new ArrayList<>();

      if(path == null && root) {
         DataSourceInfo info = getDSFolderInfo(getRootFolder(principal), movingFolders, principal);
         dataSources.add(info);

         return dataSources;
      }

      for(String name : getDataSources(path, false)) {
         if(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, name, ResourceAction.READ)) {
            dataSources.add(getDataSourceInfo(registry.getDataSource(name), principal, locale));
         }
      }

      List<String> folders = registry.getSubfolderNames(path);
      Collections.sort(folders);

      for(String folder: folders) {
         if(securityEngine.checkPermission(
               principal, ResourceType.DATA_SOURCE_FOLDER, folder, ResourceAction.READ)) {
            dataSources.add(getDSFolderInfo(
               registry.getDataSourceFolder(folder), movingFolders, principal));
         }
      }

      return dataSources.stream().filter(Objects::nonNull).collect(Collectors.toList());
   }

   /**
    * Adds the view, model and VPM counts to the database entries of the list. A database whose
    * count fails keeps null counts (unknown).
    *
    * @param infos the data source infos.
    * @param principal the user.
    *
    * @return the list, with the counts on its databases.
    */
   public List<DataSourceInfo> withModelCounts(List<DataSourceInfo> infos, Principal principal) {
      boolean vpmAvailable = LicenseManager.isEnterprise() &&
         !(principal instanceof SRPrincipal && ((SRPrincipal) principal).isSelfOrganization());
      List<DataSourceInfo> result = new ArrayList<>();

      for(DataSourceInfo info : infos) {
         if(info == null || !PortalDataType.DATABASE.name().equals(info.type().name())) {
            result.add(info);
            continue;
         }

         try {
            int[] counts = dataSourceService.countDataModels(info.path(), vpmAvailable, principal);
            result.add(ImmutableDataSourceInfo.copyOf(info).withViewCount(counts[0])
                          .withModelCount(counts[1]).withVpmCount(counts[2]));
         }
         catch(Exception e) {
            LOG.debug("Failed to count the data models of {}", info.path(), e);
            result.add(info);
         }
      }

      return result;
   }

   public DataSourceInfo getDataSourceFolder(String path, Principal principal) throws Exception {
      final DataSourceRegistry registry = dataSourceRegistry;
      DataSourceFolder folder = registry.getDataSourceFolder(path);

      // Feature #83800, the folder's name and creator are not given to a user who may not read it
      if(folder != null && !securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE_FOLDER, folder.getFullName(), ResourceAction.READ))
      {
         return null;
      }

      return getDSFolderInfo(folder, null, principal);
   }

   public List<DataSourceInfo> getSearchDataSources(String path, String query, Principal principal)
      throws Exception
   {
      List<DataSourceInfo> dataSourceInfos = getAllSubDataSources(path, principal);

      return dataSourceInfos.stream()
         .filter((dataSourceInfo) -> {
            return dataSourceInfo.name().toLowerCase().indexOf(query.toLowerCase()) != -1;
         })
         .sorted((a, b) -> new SearchComparator.StringComparator(query).compare(a.name(), b.name()))
         .collect(Collectors.toList());
   }

   /**
    * Retrieves all sub data sources under data source path folder.
    *
    * @param path parent folder path
    * @return a list of data sources.
    */
   public List<DataSourceInfo> getAllSubDataSources(String path, Principal principal)
      throws Exception
   {
      Locale locale = getLocale(principal);
      final DataSourceRegistry registry = dataSourceRegistry;
      List<DataSourceInfo> dataSources = new ArrayList<>();

      for(String name : getDataSources(path, true)) {
         if(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, name, ResourceAction.READ)) {
            XDataSource dataSource = registry.getDataSource(name);

            // Bug #82094, an entry that can't be loaded is left out, as in the listing
            if(dataSource == null) {
               LOG.warn("Data source {} is listed but can't be loaded, skipped", name);
               continue;
            }

            dataSources.add(getDataSourceInfo(dataSource, principal, locale));
         }
      }

      List<String> folders = registry.getSubfolderNames(path, true);
      Collections.sort(folders);

      for(String folder: folders) {
         if(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE_FOLDER, folder, ResourceAction.READ)) {
            DataSourceFolder dsFolder = registry.getDataSourceFolder(folder);

            // Bug #82094, a folder listed in the index whose object is missing is left out
            if(dsFolder == null) {
               LOG.warn("Data source folder {} is listed but can't be loaded, skipped", folder);
               continue;
            }

            dataSources.add(getDSFolderInfo(dsFolder, null, principal));
         }
      }

      return dataSources;
   }

   /**
    * Determines whether there are sub datasource folders.
    *
    * @param dsFolder the parent datasource folder.
    *
    * @param movingFolders the moving folders
    *
    * @return rure if has sub datasource folder
    */
   private boolean hasSubDataSourceFolder(DataSourceFolder dsFolder, String[] movingFolders) {
      final DataSourceRegistry registry = dataSourceRegistry;
      String folderName = "/".equals(dsFolder.getFullName()) ? null : dsFolder.getFullName();
      List<String> folders = registry.getSubfolderNames(folderName);

      if(folders == null || folders.size() == 0 || movingFolders == null) {
         return false;
      }

      return folders.stream().anyMatch(folder -> !Arrays.asList(movingFolders).contains(folder));
   }

   private DataSourceInfo getDSFolderInfo(DataSourceFolder dsFolder, Principal principal)
      throws Exception
   {
      return getDSFolderInfo(dsFolder, null, principal);
   }

   /**
    * get data source folder info.
    * @param dsFolder data source folder
    * @param principal principal
    */
   private DataSourceInfo getDSFolderInfo(DataSourceFolder dsFolder, String[] movingFolders,
                                          Principal principal)
      throws Exception
   {
      if(dsFolder == null) {
         return null;
      }

      String label = Catalog.getCatalog().getString("DATA SOURCE FOLDER");
      LocalDateTime cdate = dsFolder.getCreatedDate();
      long createDate = cdate == null ? 0 : Tool.getTimestampOfDateTime(cdate);
      String fmt = SreeEnv.getProperty("format.date.time");
      DateTimeFormatter df = DateTimeFormatter.ofPattern(fmt);
      String dateLabel = cdate == null ? "" : df.format(cdate);

      NameLabelTuple type = NameLabelTuple.builder()
            .name(PortalDataType.DATA_SOURCE_FOLDER.name())
            .label(label)
            .build();

      return DataSourceInfo.builder()
            .name(dsFolder.getName())
            .path(dsFolder.getFullName())
            .createdBy(SUtil.getUserAlias(new IdentityID(dsFolder.getCreatedUsername(),
                                                         OrganizationManager.getInstance().getCurrentOrgID())))
            .createdDate(createDate)
            .createdDateLabel(dateLabel)
            .dateFormat(Tool.getDateFormatPattern())
            .type(type)
            .editable(securityEngine.checkPermission(principal,
               ResourceType.DATA_SOURCE_FOLDER, dsFolder.getFullName(), ResourceAction.WRITE))
            .deletable(securityEngine.checkPermission(principal,
               ResourceType.DATA_SOURCE_FOLDER, dsFolder.getFullName(), ResourceAction.DELETE))
            .hasSubFolder(hasSubDataSourceFolder(dsFolder, movingFolders))
            .build();
   }

   public List<TabularDataSourceTypeModel> getTabularDataSources(Principal principal)
      throws Exception
   {
      List<TabularDataSourceTypeModel> models = new ArrayList<>();
      Catalog catalog = Catalog.getCatalog(principal);
      Set<String> existing = new HashSet<>();
      Locale locale;

      if(principal instanceof SRPrincipal && ((SRPrincipal) principal).getLocale() != null) {
         locale = ((SRPrincipal) principal).getLocale();
      }
      else {
         locale = Locale.getDefault();
      }

      for(String dataSourceName : repository.getDataSourceFullNames()) {
         if(checkDataSourcePermission(principal, dataSourceName)) {
            XDataSource dataSource = getDataSource(dataSourceName);

            if(dataSource instanceof TabularDataSource) {
               TabularDataSourceTypeModel model = new TabularDataSourceTypeModel();
               model.setName(dataSource.getType());
               model.setDataSource(dataSourceName);
               model.setLabel(catalog.getString(dataSource.getName()));
               model.setExists(true);
               models.add(model);
               existing.add(dataSource.getType());
            }
         }
      }

      for(String type : uqlConfig.getTabularDataSourceTypes()) {
         if(!existing.contains(type)) {
            TabularDataSourceTypeModel model = new TabularDataSourceTypeModel();
            model.setName(type);
            model.setDataSource(null);
            model.setLabel(uqlConfig.getDisplayLabel(type, locale));
            model.setExists(false);
            models.add(model);
         }
      }

      models.sort(
         Comparator.comparing(TabularDataSourceTypeModel::isExists).reversed()
            .thenComparing(TabularDataSourceTypeModel::getLabel));

      return models;
   }

   public DatabaseDataSources getDatabaseDataSources(Principal principal) throws Exception {
      Catalog catalog = Catalog.getCatalog(principal);
      List<DatabaseDataSource> list = Arrays.stream(repository.getDataSourceFullNames())
         .filter(ds -> checkDataSourcePermission(principal, ds))
         .map(this::getDataSource)
         .filter(ds -> ds instanceof JDBCDataSource)
         .map(ds -> DatabaseDataSource.builder()
         .name(ds.getFullName())
         .label(catalog.getString(ds.getName()))
         .build())
         .sorted(Comparator.comparing(DatabaseDataSource::label))
         .collect(Collectors.toList());
      return DatabaseDataSources.builder().dataSources(list).build();
   }

   private boolean checkDataSourcePermission(Principal principal, String name) {
      try {
         return securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, name, ResourceAction.READ);
      }
      catch(SecurityException e) {
         throw new RuntimeException("Failed to check data source permission", e);
      }
   }

   private XDataSource getDataSource(String name) {
      try {
         return repository.getDataSource(name);
      }
      catch(RemoteException e) {
         throw new RuntimeException("Failed to get data source", e);
      }
   }

   private DataSourceInfo getDataSourceInfo(XDataSource dataSource,
                                            Principal principal,
                                            Locale locale) throws Exception
   {
      boolean isJDBC = dataSource instanceof JDBCDataSource;
      String label = isJDBC ? Catalog.getCatalog().getString("Database") :
         uqlConfig.getDisplayLabel(dataSource.getType(), locale);
      String typeName;

      if(isJDBC) {
         typeName = PortalDataType.DATABASE.name();
      }
      else {
         typeName = dataSource instanceof XMLADataSource ? PortalDataType.XMLA_SOURCE.name() :
            PortalDataType.DATA_SOURCE.name();
      }

      NameLabelTuple type = NameLabelTuple.builder()
         .name(typeName)
         .label(Objects.requireNonNull(label))
         .build();

      long cdate = dataSource.getCreated();
      String fmt = SreeEnv.getProperty("format.date.time");
      String dateLabel = cdate == 0 ? "" : Tool.createGregorianDateFormat(fmt).format(cdate);

      return DataSourceInfo.builder()
         .name(dataSource.getName())
         .path(dataSource.getFullName())
         .type(type)
         .createdBy(SUtil.getUserAlias(
            new IdentityID(dataSource.getCreatedBy(), OrganizationManager.getInstance().getCurrentOrgID())))
         .createdDate(cdate)
         .createdDateLabel(dateLabel)
         .dateFormat(Tool.getDateFormatPattern())
         .editable(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, dataSource.getFullName(), ResourceAction.WRITE))
         .deletable(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, dataSource.getFullName(), ResourceAction.DELETE))
         .queryCreatable(isQueryCreatable(dataSource, principal))
         .childrenCreatable(isChildrenCreatable(dataSource.getFullName(), principal))
         .hasSubFolder(false)
         .build();
   }

   private boolean isQueryCreatable(XDataSource dataSource, Principal principal) throws SecurityException {
      if(!securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE, dataSource.getFullName(), ResourceAction.READ))
      {
         return false;
      }

      if(!(dataSource instanceof TabularDataSource)) {
         return securityEngine.checkPermission(
            principal, ResourceType.PHYSICAL_TABLE, "*", ResourceAction.ACCESS);
      }

      return true;
   }

   private boolean isChildrenCreatable(String name, Principal principal) throws SecurityException {
      return securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE, name, ResourceAction.WRITE);
   }

   /**
    * rename datasource folder.
    * @param path old folder path
    * @param newName new folder name
    * @param auditPath audit path(fullPath).
    * @param principal user
    * @return new folder path
    * @throws Exception rename failed.
    */
   @Audited(
      actionName = ActionRecord.ACTION_NAME_RENAME,
      objectType = ActionRecord.OBJECT_TYPE_FOLDER
   )
   public synchronized String renameFolder(
      String path, String newName, @SuppressWarnings("unused") @AuditObjectName String auditPath,
      @SuppressWarnings("unused") @AuditActionError("'Target Entry: ' + #this") String targetEntityPath,
      Principal principal) throws Exception
   {
      String newPath;

      // Bug #77840, a rename is a move within the parent: it needs WRITE and DELETE on the
      // folder, the same as the move and the Rename action of the portal
      if(!securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE_FOLDER, path, ResourceAction.WRITE))
      {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.writeAuthority", path));
      }

      if(!securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE_FOLDER, path, ResourceAction.DELETE))
      {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.deleteAuthority", path));
      }

      DataSourceFolder folder = repository.getDataSourceFolder(path, true);

      if(folder == null) {
         throw new RuntimeException("Data space folder does not exist: " + path);
      }

      // Bug #77733, a name with a slash would move the folder under another parent without the
      // checks of the move
      Tool.checkFolderNameSeparator(newName);

      // Bug #77926, an empty name would rename the folder to its parent path ("" for a root level
      // folder). The same rule as a new folder of the portal.
      String nameValid = XUtil.isNameValid(newName);

      if(!"Valid".equals(nameValid)) {
         throw new MessageException(nameValid);
      }

      String parent = DataSourceFolder.getParentName(path);

      if(parent == null) {
         newPath = newName;
      }
      else {
         newPath = parent + "/" + newName;
      }

      if(!Objects.requireNonNull(newPath).equals(path)) {
         // a name with a slash is refused above (Bug #77733), kept in case the path is built
         // otherwise: the folder must not be put into itself, with no parent left
         if(DataSourceRegistry.isSameOrDescendantPath(path, newPath)) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveIntoItself", path));
         }

         // renaming onto a path used by a data source or another folder would merge with it
         if(dataSourceRegistry.isDataSourcePathInUse(newPath)) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveTargetExists", newPath));
         }

         // a name with a slash is refused above (Bug #77733), kept in case the path is built
         // otherwise: the folder must not be put under a data source
         String dataSource = dataSourceRegistry.getDataSourceAncestor(newPath);

         if(dataSource != null) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveUnderDataSource", dataSource));
         }

         // Bug #77725, a data source at the path of the folder or of a subfolder
         dataSourceRegistry.checkDataSourceFolderPathClash(path);

         List<String> childrenSources = new ArrayList<>();
         DependencyTransformer.prepareChildrenSources(path, childrenSources, repository);
         RenameDependencyInfo dinfo = DependencyTransformer.createDependencyInfo(
            path, newPath, childrenSources);

         folder.setName(newPath);
         Permission permission =
               securityEngine.getPermission(ResourceType.DATA_SOURCE_FOLDER, path);
         // Bug #77704, added once the folder is moved. A failed move renames the dependencies of
         // each data source it moved, in updateDataSourceFolder.
         repository.updateDataSourceFolder(folder, path);
         renameTransformHandler.addTransformTask(dinfo);

         // Bug #78217, the folder is already renamed, a failed permission write is logged and
         // does not fail the rename
         if(permission != null) {
            AbstractAssetEngine.setPermissionBestEffort(securityEngine,
               ResourceType.DATA_SOURCE_FOLDER, newPath, permission);
         }
      }

      return newPath;
   }

   /**
    * Gets the browser view for a folder.
    *
    * @param path   the path to the folder.
    *
    * @return the browser view.
    *
    * @throws Exception if the browser view could not be loaded.
    */
   public List<DataSourceInfo> getBreadcrumbs(String path, boolean home, Principal principal)
         throws Exception
   {
      String[] paths;
      List<DataSourceInfo> folders = new ArrayList<>();

      if(!home) {
         DataSourceInfo info = getDSFolderInfo(getRootFolder(principal), principal);
         folders.add(info);
      }

      if(path == null) {
         return folders;
      }
      else {
         paths = path.split("/");
      }

      final DataSourceRegistry registry = dataSourceRegistry;

      for(int i = 0; i < paths.length; i++) {
         if(i > 0) {
            paths[i] = paths[i - 1] + "/" + paths[i];
         }

         if(registry.getDataSourceFolder(paths[i]) == null) {
            continue;
         }

         DataSourceFolder folder = registry.getDataSourceFolder(paths[i]);

         if(folder == null) {
            LOG.warn("Folder missing from bread crumbs: " + paths[i] + " in " + path);
            break;
         }

         DataSourceInfo info = getDSFolderInfo(registry.getDataSourceFolder(paths[i]), principal);

         if(info == null) {
            break;
         }

         folders.add(info);
      }

      return folders;
   }

   /**
    * delete datasource folder.
    * @param path folder path.
    * @param auditPath audit path(fullPath).
    * @param principal user
    */
   public ConnectionStatus deleteDataSourceFolder(String path, String auditPath, boolean force,
                                                  Principal principal)
   {
      return deleteDataSourceFolder(path, auditPath, force, false, principal);
   }

   /**
    * delete datasource folder.
    * @param path folder path.
    * @param auditPath audit path(fullPath).
    * @param withDataSource {@code true} to also delete a data source at the path of the folder
    *                       (older data, Bug #77691), see
    *                       {@link RepositoryObjectService#removeDataSourceFolder(String, boolean, Principal, boolean)}.
    * @param principal user
    */
   public ConnectionStatus deleteDataSourceFolder(String path, String auditPath, boolean force,
                                                  boolean withDataSource, Principal principal)
   {
      return deleteDataSourceFolderResult(path, auditPath, force, withDataSource, principal)
         .status();
   }

   /**
    * delete datasource folder, and report the data sources deleted with it, for callers that
    * clean up by what was deleted.
    * @param path folder path.
    * @param auditPath audit path(fullPath).
    * @param principal user
    */
   public FolderDeleteResult deleteDataSourceFolderResult(String path, String auditPath,
                                                          boolean force, Principal principal)
   {
      return deleteDataSourceFolderResult(path, auditPath, force, false, principal);
   }

   /**
    * delete datasource folder, and report the data sources deleted with it.
    * @param path folder path.
    * @param auditPath audit path(fullPath).
    * @param withDataSource see
    *                       {@link #deleteDataSourceFolder(String, String, boolean, boolean, Principal)}.
    * @param principal user
    */
   public FolderDeleteResult deleteDataSourceFolderResult(String path, String auditPath,
                                                          boolean force, boolean withDataSource,
                                                          Principal principal)
   {
      // Bug #77819, audited here, not with @Audited, as a returned status is a refusal or a
      // prompt to confirm the delete, not a success
      ActionRecord actionRecord = SUtil.getActionRecord(
         principal, ActionRecord.ACTION_NAME_DELETE, auditPath, ActionRecord.OBJECT_TYPE_FOLDER);
      // the data source at the path of the folder is deleted with it, so it is audited with the
      // outcome of the folder delete
      ActionRecord dataSourceRecord = withDataSource ? SUtil.getActionRecord(
         principal, ActionRecord.ACTION_NAME_DELETE,
         Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE, path, principal),
         ActionRecord.OBJECT_TYPE_DATASOURCE) : null;

      try {
         FolderDeleteResult result = repositoryObjectService.removeDataSourceFolderResult(
            path, force, principal, withDataSource);

         if(result.status() != null) {
            actionRecord = RepositoryObjectService.getDeleteStatusRecord(
               actionRecord, result.status());
         }

         return result;
      }
      catch(Exception ex) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(ex.getMessage());
         throw ex;
      }
      finally {
         if(actionRecord != null) {
            Audit.getInstance().auditAction(actionRecord, principal);

            if(dataSourceRecord != null) {
               dataSourceRecord.setActionStatus(actionRecord.getActionStatus());
               dataSourceRecord.setActionError(actionRecord.getActionError());
               Audit.getInstance().auditAction(dataSourceRecord, principal);
            }
         }
      }
   }

   private Locale getLocale(Principal principal) {
      Locale locale;

      if(principal instanceof SRPrincipal) {
         locale = ((SRPrincipal) principal).getLocale();
      }
      else {
         String locstr = SreeEnv.getProperty("em.locale");

         try {
            locale = Catalog.parseLocale(locstr);
         }
         catch(Exception e) {
            LOG.warn("Invalid em.locale property value: {}", locstr, e);
            locale = null;
         }
      }

      return locale == null ? Locale.getDefault() : locale;
   }

   /**
    * Retrieves all data sources under data source path folder.
    *
    * @param path parent folder path
    * @return a list of data sources.
    */
   private List<String> getDataSources(String path, boolean search) {
      final DataSourceRegistry registry = dataSourceRegistry;
      List<String> dsnames = registry.getSubDataSourceNames(path, search);
      Collections.sort(dsnames);
      List<String> dataSources = new ArrayList<>(dsnames);

      dataSources = dataSources.stream()
         .filter(dsName -> {
               try {
                  XDataSource dataSource = registry.getDataSource(dsName);

                  return dataSource instanceof JDBCDataSource ||
                     dataSource instanceof TabularDataSource ||
                     dataSource instanceof XMLADataSource;
               }
               catch(Throwable ex) {
                  return false;
               }
            })
         .collect(Collectors.toList());

      return dataSources;
   }

   /**
    * add datasource folder.
    * @param principal user
    * @throws Exception add folder failed.
    */
   @Audited(
      actionName = ActionRecord.ACTION_NAME_CREATE,
      objectType = ActionRecord.OBJECT_TYPE_FOLDER
   )
   public void addDatasourceFolder(String path,
                                   @SuppressWarnings("unused") @AuditObjectName String auditPath,
                                   Principal principal, boolean userScope)
      throws Exception
   {
      // a folder must not share its path with a data source or another folder, or be created
      // under a data source, its data sources would be taken for additional connections
      String nameValid = XUtil.isNameValid(path.substring(path.lastIndexOf('/') + 1));

      if(!"Valid".equals(nameValid)) {
         throw new MessageException(nameValid);
      }

      if(dataSourceRegistry.isDataSourcePathInUse(path)) {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.datasource.moveTargetExists", path));
      }

      String ancestor = dataSourceRegistry.getDataSourceAncestor(path);

      if(ancestor != null) {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.datasource.createUnderDataSource", path, ancestor));
      }

      LocalDateTime time = LocalDateTime.now();
      IdentityID user = IdentityID.getIdentityIDFromKey(principal.getName());
      String userName = user != null ? user.getName() : null;
      DataSourceFolder dsFolder = new DataSourceFolder(path, time, userName);

      if(userScope) {
         Set<String> users = Collections.singleton(userName);
         Permission permission = new Permission();
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();
         permission.setUserGrantsForOrg(ResourceAction.READ, users, orgId);
         permission.setUserGrantsForOrg(ResourceAction.WRITE, users, orgId);
         permission.setUserGrantsForOrg(ResourceAction.DELETE, users, orgId);

         securityEngine.setPermission(
            ResourceType.DATA_SOURCE_FOLDER, dsFolder.getFullName(), permission);
      }

      repository.updateDataSourceFolder(dsFolder, null);
   }

   /**
    * Check if datasource folder name is already present.
    * @param name folder name.
    * @return a result in the form of CheckDuplicateResponse.
    */
   @DatasourceIgnoreGlobalShare
   public CheckDuplicateResponse checkFolderDuplicate(String name) throws Exception {
      boolean folderExist = repository.getDataSourceFolder(name) != null;
      boolean dbExist = repository.getDataSource(name) != null;

      return new CheckDuplicateResponse(folderExist || dbExist);
   }

   @DatasourceIgnoreGlobalShare
   public CheckDuplicateResponse checkItemsDuplicate(DataSourceInfo[] items, String path) {
      final DataSourceRegistry registry = dataSourceRegistry;

      for(DataSourceInfo item : items) {
         String ipath = item.path();
         String iname = ipath.substring(ipath.lastIndexOf('/') + 1);
         ipath = (path == null || "/".equals(path)) ? iname : path + "/" + iname;

         if(registry.getDataSource(ipath) != null || registry.getDataSourceFolder(ipath) != null) {
            return new CheckDuplicateResponse(true);
         }
      }

      return new CheckDuplicateResponse(false);
   }

   public void moveDataSource(MoveCommand[] items, Principal principal) throws Exception {
      final DataSourceRegistry registry = dataSourceRegistry;

      // log action
      String objectName;
      String targetName = "";
      String actionName = ActionRecord.ACTION_NAME_MOVE;
      Timestamp actionTimestamp =  new Timestamp(System.currentTimeMillis());
      ActionRecord actionRecord = new ActionRecord(SUtil.getUserName(principal), actionName, null,
         null, actionTimestamp, ActionRecord.ACTION_STATUS_FAILURE,
         null);

      checkMoveTargets(items, principal);

      for(MoveCommand item : items) {
         try {
            if(!securityEngine.checkPermission(principal, ResourceType.DATA_SOURCE_FOLDER,
                  item.getPath(), ResourceAction.WRITE))
            {
               String path = item.getPath();
               String name = item.getName();

               if(path.endsWith("/" + item.getName())) {
                  int index = path.length() - name.length() - 1;
                  path = path.substring(0, index);
               }

               throw new MessageException(Catalog.getCatalog()
                  .getString("common.writeAuthority", path));
            }

            if(PortalDataType.DATA_SOURCE_FOLDER.name().equals(item.getType())) {
               String oname = item.getOldPath();
               String nname = item.getPath();

               if(!securityEngine.checkPermission(principal, ResourceType.DATA_SOURCE_FOLDER,
                  oname, ResourceAction.DELETE))
               {
                  throw new MessageException(Catalog.getCatalog(principal).getString(
                     "common.deleteAuthority", oname));
               }

               Map<String, RenameDependencyInfo> renameDependencyInfos =
                  DependencyTransformer.createDatasourceFolderDependencyInfoMap(getDSRegistry(),
                     oname, nname);

               // Bug #77704, a failed move renames the dependencies of the data sources it moved
               try {
                  registry.renameDataSourceFolder(oname, nname);
               }
               catch(DataSourceRenameException e) {
                  renameDependencyInfos.forEach((source, renameDependencyInfo) -> {
                     if(e.isMoved(source)) {
                        this.renameTransformHandler.addTransformTask(renameDependencyInfo);
                     }
                  });

                  throw e;
               }

               for(RenameDependencyInfo renameDependencyInfo : renameDependencyInfos.values()) {
                  this.renameTransformHandler.addTransformTask(renameDependencyInfo);
               }

               objectName = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER,
                  item.getOldPath(), principal);
               targetName = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER,
                  item.getPath(), principal);

               if(actionRecord != null) {
                  actionRecord.setObjectName(objectName);
                  actionRecord.setObjectType(ActionRecord.OBJECT_TYPE_FOLDER);
               }
            }
            else {
               String oname = item.getOldPath();
               String nname = item.getPath();

               // an additional connection belongs to its parent data source, moving it by its
               // path would turn it into a standalone data source
               if(registry.isAdditionalConnectionPath(oname)) {
                  throw new MessageException(Catalog.getCatalog(principal).getString(
                     "common.datasource.additionalConnectionMove"));
               }

               if(!securityEngine.checkPermission(principal, ResourceType.DATA_SOURCE,
                  oname, ResourceAction.DELETE))
               {
                  throw new MessageException(Catalog.getCatalog(principal).getString(
                     "common.deleteAuthority", oname));
               }

               XDataSource ds = repository.getDataSource(oname);

               // Bug #77727, it could be loaded when the items were checked
               if(ds == null) {
                  throw new MessageException(getUnloadableMoveMessage(oname, principal));
               }

               removeDefaultMetaDataProviderCache(ds);
               ds.setName(nname);

               RenameDependencyInfo dinfo = null;

               // Bug #60289, rename transform task is submitted in updateDataSource() for REST
               if(!((ds instanceof ListedDataSource) || ds instanceof TabularDataSource ||
                  ds.getType().startsWith(SourceInfo.REST_PREFIX)))
               {
                  if(ds instanceof XMLADataSource) {
                     dinfo = DependencyTransformer.createCubeDependencyInfo(
                        oname, ds.getFullName());
                  }
                  else {
                     dinfo = DependencyTransformer.createDependencyInfo(
                        oname, ds.getFullName());
                  }
               }

               // Bug #77704, the dependencies are renamed once the data source is moved
               try {
                  repository.updateDataSource(ds, oname, false);
               }
               catch(DataSourceRenameException e) {
                  if(dinfo != null && e.isMoved(oname)) {
                     renameTransformHandler.addTransformTask(dinfo);
                  }

                  throw e;
               }

               if(dinfo != null) {
                  renameTransformHandler.addTransformTask(dinfo);
               }

               objectName = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE,
                  item.getOldPath(), principal);
               targetName = Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE,
                  item.getPath(), principal);

               if(actionRecord != null) {
                  actionRecord.setObjectName(objectName);
                  actionRecord.setObjectType(ActionRecord.OBJECT_TYPE_DATASOURCE);
               }
            }

            if(actionRecord != null) {
               actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
               actionRecord.setActionError(
                  "Target Entry: " + targetName);
            }
         }
         catch(Exception ex) {
            if(ex instanceof ConfirmException) {
               actionRecord = null;
            }

            if(actionRecord != null) {
               actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
               actionRecord.setActionError(ex.getMessage() + ", Target Entry: " +
                  targetName);
            }

            throw ex;
         }
         finally {
            if(actionRecord != null) {
               Audit.getInstance().auditAction(actionRecord, principal);
            }
         }
      }
   }

   /**
    * Checks the targets of a data source move before any item is moved. A data source or data
    * source folder moved onto a path that is already used by a data source or a data source
    * folder would overwrite or merge with it.
    */
   private void checkMoveTargets(MoveCommand[] items, Principal principal) {
      final DataSourceRegistry registry = dataSourceRegistry;

      // an additional connection belongs to its parent data source, moving it by its path would
      // turn it into a standalone data source. Checked first so that this message is reported.
      for(MoveCommand item : items) {
         if(!PortalDataType.DATA_SOURCE_FOLDER.name().equals(item.getType()) &&
            registry.isAdditionalConnectionPath(item.getOldPath()))
         {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.additionalConnectionMove"));
         }
      }

      // Bug #77727, a data source that can't be loaded (its connector isn't installed or its
      // definition is damaged) is moved only with its folder
      for(MoveCommand item : items) {
         if(!PortalDataType.DATA_SOURCE_FOLDER.name().equals(item.getType()) &&
            registry.getDataSource(item.getOldPath()) == null)
         {
            throw new MessageException(getUnloadableMoveMessage(item.getOldPath(), principal));
         }
      }

      Set<String> targets = new HashSet<>();

      for(MoveCommand item : items) {
         String oname = item.getOldPath();
         String nname = item.getPath();

         if(Objects.equals(nname, oname)) {
            continue;
         }

         // a folder moved into itself or one of its subfolders would be left with no parent
         if(PortalDataType.DATA_SOURCE_FOLDER.name().equals(item.getType()) &&
            oname != null && nname != null && nname.startsWith(oname + "/"))
         {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveIntoItself", oname));
         }

         if(!targets.add(nname) || registry.isDataSourcePathInUse(nname)) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveTargetExists", nname));
         }

         // moved under a data source, it would become an additional connection of it
         String dataSource = registry.getDataSourceAncestor(nname);

         if(dataSource != null) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveUnderDataSource", dataSource));
         }
      }

      // Bug #77725, a data source or folder whose path is shared by the other one
      for(MoveCommand item : items) {
         if(Objects.equals(item.getPath(), item.getOldPath())) {
            continue;
         }

         if(PortalDataType.DATA_SOURCE_FOLDER.name().equals(item.getType())) {
            registry.checkDataSourceFolderPathClash(item.getOldPath());
         }
         else {
            // Bug #77820, before the first of the moved data sources is moved
            registry.checkDataSourceMovePathClash(item.getOldPath());
         }
      }
   }

   /**
    * Gets the message that refuses the move of a data source that can't be loaded on its own, or
    * that is no longer stored.
    */
   private String getUnloadableMoveMessage(String path, Principal principal) {
      if(!dataSourceRegistry.containObject(new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, path, null)))
      {
         return Catalog.getCatalog(principal).getString("data.datasources.findDataSourceError");
      }

      return Catalog.getCatalog(principal).getString("common.datasource.moveUnloadable", path);
   }

   private void removeDefaultMetaDataProviderCache(XDataSource ds) throws Exception {
      if(ds == null) {
         return;
      }

      dataSourceService.removeDefaultMetaDataProviderCache(ds);

      if(ds instanceof AdditionalConnectionDataSource) {
         AdditionalConnectionDataSource additionalDataSource = (AdditionalConnectionDataSource) ds;
         String[] dataSourceNames = additionalDataSource.getDataSourceNames();

         if(dataSourceNames == null) {
            return;
         }

         for(String dataSourceName : dataSourceNames) {
            XDataSource dataSource = additionalDataSource.getDataSource(dataSourceName);

            if(dataSource == null) {
               continue;
            }

            dataSourceService.removeDefaultMetaDataProviderCache(dataSource);
         }
      }
   }

   private DataSourceRegistry getDSRegistry() {
      return dataSourceRegistry;
   }

   private DataSourceFolder getRootFolder(Principal principal) {
      LocalDateTime time = LocalDateTime.now();
      IdentityID user = IdentityID.getIdentityIDFromKey(principal.getName());
      return new DataSourceFolder("/", time, user != null ? user.getName() : null);
   }

   private final SecurityEngine securityEngine;
   private final XRepository repository;
   private final RepositoryObjectService repositoryObjectService;
   private final DataSourceService dataSourceService;
   private final DataSourceRegistry dataSourceRegistry;
   private final Config uqlConfig;
   private final RenameTransformHandler renameTransformHandler;

   private static final Logger LOG = LoggerFactory.getLogger(DataSourceBrowserService.class);
}
