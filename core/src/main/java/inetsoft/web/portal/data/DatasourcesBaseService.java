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
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.DependencyTool;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.service.*;
import inetsoft.uql.tabular.*;
import inetsoft.uql.tabular.oauth.Tokens;
import inetsoft.uql.util.*;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.composer.model.ws.TabularOAuthParams;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import inetsoft.web.security.PermissionPath;
import inetsoft.web.viewsheet.AuditObjectName;
import inetsoft.web.viewsheet.Audited;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileNotFoundException;
import java.security.Principal;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public abstract class DatasourcesBaseService {
   public DatasourcesBaseService(XRepository repository,
                                 SecurityEngine securityEngine,
                                 DataSourceStatusService dataSourceStatusService,
                                 DataSourceRegistry dataSourceRegistry,
                                 Config uqlConfig)
   {
      this.repository = repository;
      this.securityEngine = securityEngine;
      this.dataSourceStatusService = dataSourceStatusService;
      this.dataSourceRegistry = dataSourceRegistry;
      this.uqlConfig = uqlConfig;
      this.secretIdAuthorizer = new SecretIdAuthorizer(securityEngine, dataSourceRegistry);
   }

   protected XRepository getRepository() {
      return repository;
   }

   protected Config getUqlConfig() {
      return uqlConfig;
   }

   public DataSourceDefinition getDataSourceDefinition(@PermissionPath String path,
                                                       Principal principal)
      throws Exception
   {
      XDataSource dataSource = repository.getDataSource(path);

      if(dataSource == null) {
         throw new FileNotFoundException("Data source not found: " + path);
      }

      return createDataSourceDefinition(dataSource, principal);
   }

   private DataSourceDefinition createDataSourceDefinition(XDataSource dataSource,
                                                           Principal principal)
      throws Exception
   {
      String path = dataSource.getFullName();
      DataSourceDefinition result = new DataSourceDefinition();

      if(path == null) {
         return null;
      }

      String name = path.substring(path.lastIndexOf("/") + 1);
      result.setName(name);
      result.setDescription(dataSource.getDescription());
      String parentPath = path.lastIndexOf("/") > 0 ? path.substring(0, path.lastIndexOf("/")) : "";
      result.setParentPath(parentPath);
      result.setType(dataSource.getType());
      result.setDeletable(securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE, path, ResourceAction.DELETE));

      LayoutCreator layoutCreator = new LayoutCreator();
      TabularView tabularView = layoutCreator.createLayout(dataSource);
      TabularUtil.refreshView(tabularView, dataSource);
      result.setTabularView(tabularView);

      if(dataSource instanceof AdditionalConnectionDataSource) {
         AdditionalConnectionDataSource<?> ads = (AdditionalConnectionDataSource<?>) dataSource;

         if(ads.getBaseDatasource() == null) {
            result.setAdditionalConnections(Arrays.stream(ads.getDataSourceNames())
               .map(ads::getDataSource)
               .map(child -> {
                  try {
                     return createDataSourceDefinition(child, principal);
                  }
                  catch(Exception e) {
                     throw new RuntimeException(e);
                  }
               })
               .collect(Collectors.toList()));
         }
         else {
            AdditionalConnectionDataSource<?> parent = ads.getBaseDatasource();
            path = parent.getFullName();
            result.setParentDataSource(path.substring(path.lastIndexOf("/") + 1));
            result.setParentPath(path.lastIndexOf("/") > 0 ? path.substring(0, path.lastIndexOf("/")) : "");
         }
      }

      return result;
   }

   public DataSourceDefinition refreshTabularView(DataSourceDefinition definition) {
      DraftDataSource draft = refreshDraftDataSource(definition);

      // the OAuth button can't be used until the secret id is resolved, tell the user why
      if(isAuthorizeBlocked(draft, definition)) {
         CoreTool.addUserMessage(getSecretIdWithheldMessage(draft.principal()));
      }

      return definition;
   }

   public TabularOAuthParams getOAuthParams(DataSourceOAuthParamsRequest request) {
      DraftDataSource draft = refreshDraftDataSource(request.dataSource());
      Object ds = draft.dataSource();
      String license = SreeEnv.getProperty("license.key");
      int index = license.indexOf(',');

      if(index >= 0) {
         license = license.substring(0, index);
      }

      TabularOAuthParams.Builder builder = TabularOAuthParams.builder()
         .license(license);

      if(!LicenseManager.isEnterprise() && (license == null || license.isEmpty())) {
         return builder.error(Catalog.getCatalog().getString("em.license.communityAPIKeyMissing"))
            .build();
      }

      if(isAuthorizeBlocked(draft, request.dataSource())) {
         return builder.error(getSecretIdWithheldMessage(draft.principal())).build();
      }

      if(ds != null) {
         Map<String, String> params = TabularUtil.getOAuthParameters(
            request.user(), request.password(), request.clientId(), request.clientSecret(),
            request.scope(), request.authorizationUri(), request.tokenUri(), request.flags(), ds);

         if(params != null) {
            builder
               .user(params.get("user"))
               .password(params.get("password"))
               .clientId(params.get("clientId"))
               .clientSecret(params.get("clientSecret"))
               .authorizationUri(params.get("authorizationUri"))
               .tokenUri(params.get("tokenUri"));

            String scope = params.get("scope");

            if(scope != null) {
               builder.addScope(scope.split(" "));
            }

            String flags = params.get("flags");

            if(flags != null) {
               builder.addFlags(flags.split(" "));
            }
         }
      }

      return builder.build();
   }

   public DataSourceDefinition setOAuthTokens(DataSourceOAuthTokens tokens) {
      Object ds = refreshDraftDataSource(tokens.dataSource()).dataSource();

      if(ds != null) {
         Tokens params = Tokens.builder()
            .accessToken(tokens.accessToken())
            .refreshToken(tokens.refreshToken())
            .issued(tokens.issued())
            .expiration(tokens.expiration())
            .scope(tokens.scope())
            .properties(tokens.properties())
            .build();
         TabularUtil.setOAuthTokens(
            params, ds, tokens.method(), tokens.dataSource().getTabularView());
      }

      return tokens.dataSource();
   }

   /**
    * Creates a data source from a definition that was supplied by the client and refreshes its
    * view. The definition may reference any secret id, so a secret is only resolved if the caller
    * can already see it through a saved data source.
    */
   private DraftDataSource refreshDraftDataSource(DataSourceDefinition definition) {
      Principal principal = ThreadContext.getContextPrincipal();
      Map<String, Boolean> authorized = new HashMap<>();
      Object ds = TabularDataSource.withCredentialFetchGate(
         secretId -> authorized.computeIfAbsent(
            secretId, id -> isSecretIdAuthorized(definition, id, principal)),
         () -> refreshAndGetDataSource(definition));
      // only the data source's own secret id counts, not those of its additional connections
      boolean withheld = ds instanceof TabularDataSource<?> tabular &&
         tabular.isUseCredentialId() && !Tool.isEmptyString(tabular.getCredentialId()) &&
         Boolean.FALSE.equals(authorized.get(tabular.getCredentialId()));
      return new DraftDataSource(ds, withheld, principal);
   }

   /**
    * Gets the message that explains why the secret id of a draft data source was not resolved.
    * Saving the data source resolves it only if the caller may introduce new secret ids.
    */
   private String getSecretIdWithheldMessage(Principal principal) {
      return Catalog.getCatalog().getString(
         secretIdAuthorizer.canIntroduceSecretIds(principal) ?
            "data.datasources.saveBeforeAuthorize" : "data.datasources.secretIdNotAllowed");
   }

   /**
    * Determines if the OAuth button of a draft data source can't be used because its secret id
    * was withheld. A button that uses a hosted OAuth service does not need the secret.
    */
   private static boolean isAuthorizeBlocked(DraftDataSource draft,
                                             DataSourceDefinition definition)
   {
      return draft.secretIdWithheld() && definition.getTabularView() != null &&
         hasVisibleClientOAuthButton(definition.getTabularView().getViews());
   }

   private static boolean hasVisibleClientOAuthButton(TabularView[] views) {
      if(views != null) {
         for(TabularView view : views) {
            TabularButton button = view.getButton();

            if(view.isVisible() && (button != null && button.getType() == ButtonType.OAUTH &&
               Tool.isEmptyString(button.getOauthServiceName()) ||
               hasVisibleClientOAuthButton(view.getViews())))
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Determines if a secret id referenced by a client-supplied definition may be resolved. Secret
    * ids are not scoped to a data source or organization, so an id may only be resolved if a saved
    * data source in the current organization that the caller can write, or one of its additional
    * connections, already references it. The caller can already see the secret by editing that
    * data source.
    */
   private boolean isSecretIdAuthorized(DataSourceDefinition definition, String secretId,
                                        Principal principal)
   {
      return secretIdAuthorizer.isStoredOnWritableDataSource(
         secretId, getSavedDataSourcePath(definition), principal);
   }

   private static String getSavedDataSourcePath(DataSourceDefinition definition) {
      return getSavedDataSourcePath(
         definition.getParentDataSource(), definition.getOldName(), definition.getName(),
         definition.getParentPath());
   }

   /**
    * Gets the path that a data source is saved under, or that the parent data source of an
    * additional connection is saved under.
    */
   private static String getSavedDataSourcePath(String parentDataSource, String oldName,
                                                String name, String parentPath)
   {
      name = parentDataSource != null ? parentDataSource : (oldName != null ? oldName : name);

      if(StringUtils.isEmpty(name)) {
         return null;
      }

      return StringUtils.isEmpty(parentPath) || "/".equals(parentPath) ?
         name : parentPath + "/" + name;
   }

   /**
    * Creates the data source that a client-supplied definition describes, and its additional
    * connections, so that they can be saved. Each secret id that the definition or one of its
    * additional connections references is only resolved if the caller may use it, and the
    * definition is rejected before anything is saved if the caller may not.
    *
    * @param definition the data source definition.
    * @param ds         the data source to update, or {@code null} to create a new one.
    * @param stored     the data source that is stored at the path being saved, if any.
    * @param principal  the caller.
    *
    * @return the data source and the additional connections to save with it.
    */
   private AuthorizedDataSource createAuthorizedDataSource(BaseDataSourceDefinition definition,
                                                           XDataSource ds, XDataSource stored,
                                                           Principal principal)
   {
      Predicate<String> check = secretIdAuthorizer.createCheck(stored, principal);

      return TabularDataSource.withCredentialFetchGate(check, () -> {
         XDataSource result = createDataSource(definition, ds);
         SecretIdAuthorizer.checkSecretId(SecretIdAuthorizer.getCloudSecretId(result), check);
         // Bug #64331, a server path, such as the root folder of a Text/Excel Directory data
         // source, must be under an allowed root unless it is unchanged
         ServerFilePathPolicy.create(securityEngine).checkDataSource(result, stored, principal);
         List<AdditionalConnectionDataSource<?>> additionals = null;

         // additional connections are added after the data source is saved, so create them now
         // and check the secret ids they reference. The same objects are saved later, so each
         // definition is only applied once.
         if(result instanceof AdditionalConnectionDataSource<?> parent &&
            definition instanceof DataSourceDefinition dsDefinition)
         {
            AdditionalConnectionDataSource<?> storedParent =
               stored instanceof AdditionalConnectionDataSource<?> sp ? sp : null;
            // read before the definitions are applied: an update may edit the stored object
            List<XDataSource> storedChildren = new ArrayList<>();

            if(storedParent != null && dsDefinition.getAdditionalConnections() != null) {
               for(DataSourceDefinition additional : dsDefinition.getAdditionalConnections()) {
                  XDataSource storedChild = storedParent.getDataSource(additional.getName());
                  storedChildren.add(storedChild == null ? null : (XDataSource) Tool.clone(storedChild));
               }
            }

            additionals = createAdditionalConnections(dsDefinition, parent,
               storedParent != null ? storedParent : parent);
            ServerFilePathPolicy policy = ServerFilePathPolicy.create(securityEngine);

            for(int i = 0; i < additionals.size(); i++) {
               AdditionalConnectionDataSource<?> child = additionals.get(i);
               SecretIdAuthorizer.checkSecretId(
                  SecretIdAuthorizer.getCloudSecretId(child), check);
               // an additional connection is a data source of the same connector type, so its
               // server path (the Portal and the service API both save it with the parent) is held
               // to the same rule as the parent's, against the stored connection of that name
               policy.checkDataSource(child, i < storedChildren.size() ? storedChildren.get(i) : null,
                                      principal);
            }
         }

         return new AuthorizedDataSource(result, additionals);
      });
   }

   private Object refreshAndGetDataSource(DataSourceDefinition definition) {
      String dsClass = uqlConfig.getDataSourceClass(definition.getType());
      Object ds = null;

      try {
         ds = uqlConfig.getClass(definition.getType(), dsClass).getConstructor().newInstance();
      }
      catch(Exception e) {
         LOG.error("Failed to create class: " + dsClass, e);
      }

      if(ds != null) {
         if(definition.getTabularView() == null) {
            LayoutCreator layoutCreator = new LayoutCreator();
            definition.setTabularView(layoutCreator.createLayout(ds));
         }

         TabularUtil.refreshView(definition.getTabularView(), ds);
      }

      if(definition.getAdditionalConnections() != null) {
         for(DataSourceDefinition additional : definition.getAdditionalConnections()) {
            refreshAndGetDataSource(additional);
         }
      }

      return ds;
   }

   public void clearDatasourceMetaData(String path) {
      JDBCUtil.clearTableMeta();

      if(repository instanceof XEngine) {
         ((XEngine) repository).removeMetaData(path);
      }
   }

   /**
    * Deletes a data source.
    *
    * @param path the path of the data source being deleted.
    */
   @Audited(
      actionName = ActionRecord.ACTION_NAME_DELETE,
      objectType = ActionRecord.OBJECT_TYPE_DATASOURCE
   )
   public ConnectionStatus deleteDataSource(
      String path, @SuppressWarnings("unused") @AuditObjectName String objectName, boolean force)
      throws Exception
   {
      repository.removeDataSource(path, force);
      JDBCUtil.removeConnectionTestQuery(path);
      SreeEnv.save();
      // Bug #78217, the registry removes the permission of the data source best-effort, and only
      // when there is a data source at the path (Bug #77700)
      return null;
   }

   public void checkDataSourceFolderOuterDependencies(String fname, Principal principal)
      throws Exception
   {
      // the data sources at any depth, which the folder delete deletes (Bug #77731)
      List<String> sources = dataSourceRegistry.getFolderTreeDataSourceNames(fname);

      for(String source : sources) {
         // the folder delete refuses a source the user can't delete, so don't report its
         // dependencies
         // a service-tagged principal is checked as the real user (Redmine #82431)
         if(securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, source, ResourceAction.DELETE))
         {
            checkDataSourceOuterDependencies(source);
         }
      }
   }

   /**
    * Checks the DELETE permission on every data source and subfolder of a data source folder at
    * any depth, which the folder delete deletes. The permission on the folder itself is not
    * checked here.
    *
    * @throws SecurityException if the user may not delete one of them.
    */
   public void checkDataSourceFolderTreeDelete(String fname, Principal principal)
      throws SecurityException
   {
      for(String source : dataSourceRegistry.getFolderTreeDataSourceNames(fname)) {
         checkDelete(ResourceType.DATA_SOURCE, source, principal);
      }

      for(String folder : dataSourceRegistry.getFolderTreeSubfolderNames(fname)) {
         checkDelete(ResourceType.DATA_SOURCE_FOLDER, folder, principal);
      }
   }

   /**
    * Checks that a data source or a data source folder may be deleted, if a data source and a
    * data source folder share its path (Bug #77725).
    *
    * @param path   the path of the data source or folder.
    * @param folder {@code true} if it is a folder.
    *
    * @throws MessageException if the delete would delete the other one's entries.
    */
   public void checkDeletePathClash(String path, boolean folder) {
      if(folder) {
         dataSourceRegistry.checkDataSourceFolderDeletePathClash(path);
      }
      else {
         dataSourceRegistry.checkDataSourcePathClash(path);
      }
   }

   private void checkDelete(ResourceType type, String path, Principal principal)
      throws SecurityException
   {
      if(!securityEngine.checkPermission(principal, type, path, ResourceAction.DELETE)) {
         throw new SecurityException(
            "Unauthorized access to resource \"" + path + "\" by user " + principal);
      }
   }

   /**
    * Checks every user of a data source, so that the delete warning names all of them in one
    * answer (Bug #83802): the users of each of its logical models, and the sheets that use the
    * data source itself (a physical table, a cube, a SQL or tabular query). The data source's own
    * children (physical models, VPMs) are deleted with it and are not users.
    *
    * @throws ConfirmException if there are users, the message lists all of them and asks once
    *                          whether to proceed.
    */
   public void checkDataSourceOuterDependencies(String dxname) throws Exception {
      List<DependencyException> found = new ArrayList<>();
      DependencyException own = getDataSourceOwnDependencies(dxname);

      if(own != null) {
         found.add(own);
      }

      XDataModel model = repository.getDataModel(dxname);

      if(model != null) {
         for(String name : model.getLogicalModelNames()) {
            DependencyException ex = getModelOuterDependencies(model.getLogicalModel(name));

            if(ex != null) {
               found.add(ex);
            }
         }
      }

      if(found.isEmpty()) {
         return;
      }

      // one "Proceed?" for the whole answer, as DataModelFolderManagerService does
      StringBuilder message = new StringBuilder();

      for(DependencyException ex : found) {
         if(message.length() != 0) {
            message.append("\n");
         }

         message.append(ex.getMessage(false));
      }

      message.append(' ').append(Catalog.getCatalog().getString("Proceed")).append('?');
      throw new ConfirmException(message.toString());
   }

   /**
    * Gets the sheets that use the data source itself, from the outer dependencies kept on the
    * data source and from the dependency storage, which also records the SQL, tabular and VPM
    * users. Only existing sheets count: the entries of the data source's own physical models,
    * VPMs and the like are not users.
    */
   private DependencyException getDataSourceOwnDependencies(String dxname) throws Exception {
      Set<Object> entries = new LinkedHashSet<>();
      XDataSource xds = repository.getDataSource(dxname);

      if(xds != null) {
         entries.addAll(Arrays.asList(xds.getOuterDependencies()));
      }

      entries.addAll(DependencyTool.getDependencies(
         DependencyHandler.getAssetId(dxname, AssetEntry.Type.DATA_SOURCE)));
      List<Object> sheets = new ArrayList<>();

      for(Object entry : entries) {
         if(entry instanceof AssetEntry && ((AssetEntry) entry).isSheet()) {
            sheets.add(entry);
         }
      }

      // Bug #78430, don't report sheets that were renamed, moved or deleted
      Object[] existing = DependencyException.getExistingDependencies(sheets.toArray());

      if(existing == null || existing.length == 0) {
         return null;
      }

      DependencyException ex = new DependencyException(dxname);
      ex.addDependencies(existing);
      return ex;
   }

   public void checkModelOuterDependencies(XLogicalModel model) {
      DependencyException ex = getModelOuterDependencies(model);

      if(ex != null) {
         throw ex;
      }
   }

   private DependencyException getModelOuterDependencies(XLogicalModel model) {
      // Bug #78430, don't report sheets that were renamed, moved or deleted
      Object[] entries = DependencyException.getExistingDependencies(model.getOuterDependencies());

      if(entries != null && entries.length != 0) {
         DependencyException ex = new DependencyException(model);
         ex.addDependencies(entries);

         if(!ex.isEmpty()) {
            return ex;
         }
      }

      return null;
   }

   /**
    * Check if a data source with the given name is already present.
    * @param name the name to check
    * @return  true if a data source with that name is present
    * @throws Exception if failed to check the data sources
    */
   public boolean checkDuplicate(String name) throws Exception {
      DataSourceRegistry.IGNORE_GLOBAL_SHARE.set(true);

      try {
         return repository.getDataSource(name) != null;
      }
      finally {
         DataSourceRegistry.IGNORE_GLOBAL_SHARE.remove();
      }
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_CREATE,
      objectType = ActionRecord.OBJECT_TYPE_DATASOURCE
   )
   public void createNewDataSource(@AuditObjectName("getName()") BaseDataSourceDefinition definition, boolean isXmla,
                                   Principal principal)
      throws Exception
   {
      boolean folderPermission =
         checkCreateDataSourcePermission(definition.getParentPath(), principal);

      AuthorizedDataSource authorized =
         createAuthorizedDataSource(definition, null, null, principal);
      XDataSource ds = authorized.dataSource();

      if(ds != null) {
         String name = ds.getName();
         IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
         ds.setCreatedBy(pId.getName());
         ds.setLastModifiedBy(pId.getName());
         ds.setCreated(System.currentTimeMillis());
         ds.setLastModified(System.currentTimeMillis());

         dataSourceStatusService.updateStatus(ds);
         repository.updateDataSource(ds, null, false);
         afterUpdateSourceCallback(definition, ds, true);

         boolean isSelfUser = Tool.equals(Organization.getSelfOrganizationID(),
                                          OrganizationManager.getInstance().getCurrentOrgID(principal));
         // some kind private datasource of the current user, created through the create data
         // source permission when the caller can't write the folder
         boolean grant = isSelfUser || !folderPermission;
         // the failure of a step after the data source is saved, which a failed permission write
         // doesn't replace
         Throwable saveFailure = null;

         try {
            AssetEntry entry = new AssetEntry(
               AssetRepository.QUERY_SCOPE, isXmla ? AssetEntry.Type.DOMAIN : AssetEntry.Type.DATA_SOURCE, name, null);
            entry = getDataSourceAssetEntry(entry);

            if(entry != null) {
               entry.setCreatedUsername(principal.getName());
               entry.setCreatedDate(new Date());
               updateDataSourceAssetEntry(entry);
            }

            if(authorized.additionalConnections() != null) {
               saveAdditionalConnections((DataSourceDefinition) definition,
                  (AdditionalConnectionDataSource<?>) ds, authorized.additionalConnections(), null);
            }
         }
         catch(Throwable e) {
            saveFailure = e;
            throw e;
         }
         finally {
            // the grant is written last, so a failed permission write doesn't skip the asset entry
            // or the additional connections of the saved data source, and written even if one of
            // them fails, since the data source is saved by then
            if(grant) {
               String userWithoutOrg = principal.getName() != null ?
                  IdentityID.getIdentityIDFromKey(principal.getName()).getName() : null;
               Set<String> users = Collections.singleton(userWithoutOrg);
               Permission permission = new Permission();
               String orgId = OrganizationManager.getInstance().getCurrentOrgID();
               permission.setUserGrantsForOrg(ResourceAction.READ, users, orgId);
               permission.setUserGrantsForOrg(ResourceAction.WRITE, users, orgId);
               permission.setUserGrantsForOrg(ResourceAction.DELETE, users, orgId);
               permission.updateGrantAllByOrg(orgId, true);

               try {
                  securityEngine.setPermission(
                     ResourceType.DATA_SOURCE, ds.getFullName(), permission);
               }
               catch(RuntimeException e) {
                  if(saveFailure == null) {
                     throw e;
                  }

                  saveFailure.addSuppressed(e);
               }
            }
         }
      }
   }

   /**
    * Checks that the caller may create a data source in a folder.
    *
    * @param folder    the folder of the new data source, empty or "/" for the root folder.
    * @param principal the caller.
    *
    * @return {@code true} if the caller can write the folder, or {@code false} if the caller may
    *         only create a data source in the root folder through the create data source
    *         permission.
    *
    * @throws SecurityException if the caller may not create a data source in the folder.
    */
   protected boolean checkCreateDataSourcePermission(String folder, Principal principal)
      throws Exception
   {
      boolean newSourcePermission = false;
      boolean folderPermission;

      if(!StringUtils.isEmpty(folder) && !"/".equals(folder) &&
         dataSourceRegistry.getDataSourceFolder(folder) == null)
      {
         throw new MessageException(
            Catalog.getCatalog().getString("data.datasources.invalidParentFolder"));
      }

      if(StringUtils.isEmpty(folder) || "/".equals(folder)) {
         folderPermission = securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE_FOLDER, "/", ResourceAction.WRITE);

         if(!folderPermission) {
            newSourcePermission = securityEngine.checkPermission(
               principal, ResourceType.CREATE_DATA_SOURCE, "*", ResourceAction.ACCESS);
         }
      }
      else {
         folderPermission = securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE_FOLDER, folder, ResourceAction.WRITE);
      }

      if(!folderPermission && !newSourcePermission) {
         String parentFullPath =
            Util.getObjectFullPath(RepositoryEntry.DATA_SOURCE_FOLDER, folder, principal);

         throw new SecurityException(
            "Unauthorized access to resource \"" + parentFullPath + "\" by user " +
               principal);
      }

      return folderPermission;
   }

   /**
    * Checks that the caller may save the data source that an OAuth password grant is requested
    * for. The grant posts the credentials to a token URI that the client chooses, so only a caller
    * who may save that data source, and so may already point it at any URL, may request it
    * (Bug #78243). Whether the data source is new is decided by the stored data sources, never by
    * the request. A new data source needs the permission to create it in its folder, and a saved
    * one, or the parent of an additional connection, needs write permission on it.
    *
    * @param request   the password grant request, which names the data source.
    * @param principal the caller.
    *
    * @throws SecurityException if the caller may not save the data source.
    */
   public void checkPasswordGrantPermission(TabularOAuthParams request, Principal principal)
      throws Exception
   {
      String path = getSavedDataSourcePath(
         request.parentDataSource(), request.dataSourceOldName(), request.dataSourceName(),
         request.dataSourceParentPath());
      XDataSource stored = path == null ? null : repository.getDataSource(path);

      if(stored == null) {
         checkCreateDataSourcePermission(request.dataSourceParentPath(), principal);
      }
      else if(!securityEngine.checkPermission(
         principal, ResourceType.DATA_SOURCE, stored.getFullName(), ResourceAction.WRITE))
      {
         throw new SecurityException(
            "Unauthorized access to resource \"" + stored.getFullName() + "\" by user " +
               principal);
      }
   }

   protected void afterUpdateSourceCallback(BaseDataSourceDefinition definition, XDataSource ds,
                                            boolean create)
   {
   }

   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectType = ActionRecord.OBJECT_TYPE_DATASOURCE
   )
   public void updateDataSource(@AuditObjectName String name, BaseDataSourceDefinition definition,
                                Principal principal)
      throws Exception
   {
      String parentPath = "".equals(definition.getParentPath()) ? "" : definition.getParentPath() + "/";
      String oldName = parentPath + name;
      String nName = parentPath + definition.getName();

      // an additional connection is saved through its parent data source, saving it by its path
      // would turn it into a standalone data source
      if(dataSourceRegistry.isAdditionalConnectionPath(oldName)) {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.datasource.additionalConnectionMove"));
      }

      // the name is the name of the data source in the folder of the definition. A folder in it
      // would make this update move the data source to an ancestor folder without the checks of
      // a move, and replace a data source of the same name there (Bug #77836)
      if(Tool.containsPathSeparator(name)) {
         throw new MessageException(Catalog.getCatalog(principal).getString(
            "common.datasource.slashNotAllowed"));
      }

      // Bug #77725, Bug #77820, a rename that XEngine refuses, checked before anything is written
      if(!Tool.equals(oldName, nName)) {
         dataSourceRegistry.checkDataSourceMovePathClash(oldName);
      }

      XDataSource oldSrc = repository.getDataSource(oldName);
      checkUpdateDatasourcePermission(nName, oldSrc, principal);
      AuthorizedDataSource authorized = createAuthorizedDataSource(
         definition, (XDataSource) Tool.clone(oldSrc), oldSrc, principal);
      XDataSource newSrc = authorized.dataSource();

      if(newSrc != null) {
         if(oldSrc == null) {
            throw new MessageException(Catalog.getCatalog().getString(
               "data.datasources.saveDataSourceLost"));
         }

         // an update that changes the path never replaces another data source or a folder
         // (Bug #77836)
         if(!Tool.equals(oldSrc.getFullName(), nName) &&
            dataSourceRegistry.isDataSourcePathInUse(nName))
         {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "common.datasource.moveTargetExists", nName));
         }

         // Bug #77843, the parent is renamed first. The rename moves every additional connection
         // still under the old name, with its permission, to the new name, so they are saved and
         // removed under the new name only after it. Saved before the rename, they would be
         // overwritten by the stored ones that it moves, and a renamed or removed one would be
         // moved back.
         updateDatasource(oldName, newSrc, definition);

         if(authorized.additionalConnections() != null) {
            saveAdditionalConnections((DataSourceDefinition) definition,
               (AdditionalConnectionDataSource<?>) newSrc, authorized.additionalConnections(),
               newSrc.getFullName());
         }
      }
   }

   protected void checkUpdateDatasourcePermission(String nName, XDataSource oldSrc,
                                                  Principal principal)
      throws Exception
   {
      String oldName = null;

      if(oldSrc != null) {
         oldName = oldSrc.getFullName();
      }

      if(oldSrc != null && !Tool.equals(oldName, nName)) {
         boolean hasPermission = securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, oldName, ResourceAction.DELETE);

         if(!hasPermission) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "Permission denied to delete datasource folder"));
         }
      }
      else if(oldSrc != null) {
         boolean hasPermission = securityEngine.checkPermission(
            principal, ResourceType.DATA_SOURCE, oldName, ResourceAction.WRITE);

         if(!hasPermission) {
            throw new MessageException(Catalog.getCatalog(principal).getString(
               "Permission denied to write datasource folder"));
         }
      }
   }

   public void updateDatasource(String oldName, XDataSource newSrc,
                                BaseDataSourceDefinition definition)
      throws Exception
   {
      if(newSrc != null) {
         String newName = newSrc.getName();
         AssetEntry entry = new AssetEntry(
            AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, oldName, null);
         entry = getDataSourceAssetEntry(entry);
         String user = null;
         Date date = null;

         if(entry != null) {
            user = entry.getCreatedUsername();
            date = entry.getCreatedDate();
         }

         newSrc.setLastModified(System.currentTimeMillis());
         dataSourceStatusService.updateStatus(newSrc);
         repository.updateDataSource(newSrc, oldName, false);
         afterUpdateSourceCallback(definition, newSrc, true);
         entry = new AssetEntry(
            AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, newName, null);
         entry = getDataSourceAssetEntry(entry);

         if(entry != null) {
            entry.setCreatedUsername(user != null ? user : entry.getCreatedUsername());
            entry.setCreatedDate(date != null ? date : entry.getCreatedDate());
            updateDataSourceAssetEntry(entry);
         }
      }
   }

   /**
    * Creates the additional connections that a definition describes, without adding them to the
    * parent data source.
    *
    * @param stored the data source whose stored additional connections are updated, which is the
    *               stored parent before this save. It differs from {@code parent} by name if the
    *               save renames the parent (Bug #77843).
    */
   private List<AdditionalConnectionDataSource<?>> createAdditionalConnections(
      DataSourceDefinition definition, AdditionalConnectionDataSource<?> parent,
      AdditionalConnectionDataSource<?> stored)
   {
      List<AdditionalConnectionDataSource<?>> additionals = new ArrayList<>();

      if(definition.getAdditionalConnections() != null) {
         for(DataSourceDefinition additional : definition.getAdditionalConnections()) {
            additional.setParentPath(definition.getParentPath());
            additional.setParentDataSource(definition.getName());

            AdditionalConnectionDataSource<?> child = stored.getDataSource(additional.getName());

            if(child == null) {
               child = (AdditionalConnectionDataSource<?>) createDataSource(additional, null);
            }
            else {
               child = (AdditionalConnectionDataSource<?>) createDataSource(additional, child);
            }

            additionals.add(child);
         }
      }

      return additionals;
   }

   /**
    * Saves the additional connections created by
    * {@link #createAdditionalConnections(DataSourceDefinition, AdditionalConnectionDataSource,
    * AdditionalConnectionDataSource)}
    * and removes the ones that the definition no longer contains.
    *
    * @param oldParent the full name that the stored additional connections and their permissions
    *                  are under when this method is called, or {@code null} if the parent is
    *                  created by this save. A renamed parent is renamed before this method is
    *                  called, so this is its new name (Bug #77843).
    */
   private void saveAdditionalConnections(DataSourceDefinition definition,
                                          AdditionalConnectionDataSource<?> parent,
                                          List<AdditionalConnectionDataSource<?>> additionals,
                                          String oldParent)
   {
      Set<String> updated = new HashSet<>();
      Set<String> removed = new HashSet<>();
      // the new names of the renamed additional connections, by old name
      Map<String, String> renames = new LinkedHashMap<>();
      // the additional connections under the old parent name that this save doesn't keep. A kept
      // one is sent without its old name, a renamed one with it
      Set<String> oldRemoved = getAdditionalConnectionNames(oldParent);

      if(definition.getAdditionalConnections() != null) {
         for(DataSourceDefinition additional : definition.getAdditionalConnections()) {
            String oldName = additional.getOldName();
            oldRemoved.remove(oldName != null ? oldName : additional.getName());

            if(oldName != null && !Tool.equals(oldName, additional.getName())) {
               renames.put(oldName, additional.getName());
            }
         }
      }

      // read before the old names are removed below
      Map<String, Permission> renamedPermissions = getAdditionalPermissions(oldParent, renames);

      if(definition.getAdditionalConnections() != null) {
         for(int i = 0; i < additionals.size(); i++) {
            DataSourceDefinition additional = definition.getAdditionalConnections().get(i);
            updated.add(additional.getName());
            parent.addDatasource(additionals.get(i));
         }
      }

      for(String child : parent.getDataSourceNames()) {
         if(!updated.contains(child)) {
            parent.removeDatasource(child);
            removed.add(child);
         }
      }

      updateAdditionalPermissions(oldParent, parent.getFullName(), oldRemoved, removed, renames,
                                  renamedPermissions);
   }

   /**
    * Gets the names of the additional connections of a data source, read before they are saved.
    */
   private Set<String> getAdditionalConnectionNames(String path) {
      Set<String> names = new HashSet<>();

      if(path != null &&
         dataSourceRegistry.getDataSource(path) instanceof AdditionalConnectionDataSource<?> ads)
      {
         String[] children = ads.getDataSourceNames();

         if(children != null) {
            names.addAll(Arrays.asList(children));
         }
      }

      return names;
   }

   /**
    * Gets the permissions of the additional connections that are renamed, by old name.
    */
   private Map<String, Permission> getAdditionalPermissions(String oldParent,
                                                            Map<String, String> renames)
   {
      Map<String, Permission> permissions = new HashMap<>();

      if(oldParent == null || renames.isEmpty() || !hasPermissionStore()) {
         return permissions;
      }

      for(String oldName : renames.keySet()) {
         permissions.put(oldName, securityEngine.getPermission(ResourceType.DATA_SOURCE,
            oldParent + XUtil.ADDITIONAL_DS_CONNECTOR + oldName));
      }

      return permissions;
   }

   /**
    * Updates the permissions of the additional connections of a data source after they are
    * removed or renamed. The names that are removed or renamed are removed from the old parent
    * name, the removed ones also from the new parent name, and a renamed additional connection
    * gets its permission under the new parent name. A renamed parent is renamed before its
    * additional connections are saved, which moves their permissions, so both names are its new
    * name then (Bug #77843).
    *
    * @param oldParent   the full name that the permissions of the stored additional connections
    *                    are under, or {@code null} if the parent is created by this save.
    * @param newParent   the full name of the parent after this save.
    * @param oldRemoved  the names of the additional connections under the old parent name that
    *                    this save doesn't keep.
    * @param removed     the names of the additional connections removed from the new parent name.
    * @param renames     the new names of the renamed additional connections, by old name.
    * @param permissions the permissions of the renamed additional connections, by old name, read
    *                    before any of them was removed.
    */
   private void updateAdditionalPermissions(String oldParent, String newParent,
                                            Set<String> oldRemoved, Set<String> removed,
                                            Map<String, String> renames,
                                            Map<String, Permission> permissions)
   {
      if(oldParent == null || oldRemoved.isEmpty() && removed.isEmpty() && renames.isEmpty() ||
         !hasPermissionStore())
      {
         return;
      }

      // Bug #78217, the connections are already saved, so the writes are best-effort. The new
      // names are written first and only then the old ones are removed, except the ones that are
      // also a new name (swapped or chained names), so a failed write doesn't delete the only
      // copy of a permission
      Set<String> newResources = new HashSet<>();
      Set<String> keptResources = new HashSet<>();

      for(Map.Entry<String, String> rename : renames.entrySet()) {
         Permission permission = permissions.get(rename.getKey());
         String newResource = newParent + XUtil.ADDITIONAL_DS_CONNECTOR + rename.getValue();
         newResources.add(newResource);

         if(permission != null) {
            if(!AbstractAssetEngine.setPermissionBestEffort(
               securityEngine, ResourceType.DATA_SOURCE, newResource, permission))
            {
               keptResources.add(oldParent + XUtil.ADDITIONAL_DS_CONNECTOR + rename.getKey());
            }
         }
         // a kept additional connection is sent without its old name, so the new name of a
         // renamed one may be that of one removed in this save, and must not keep its permission
         else {
            AbstractAssetEngine.removePermissionBestEffort(
               securityEngine, ResourceType.DATA_SOURCE, newResource);
         }
      }

      Set<String> oldResources = new LinkedHashSet<>();

      for(String name : oldRemoved) {
         oldResources.add(oldParent + XUtil.ADDITIONAL_DS_CONNECTOR + name);
      }

      for(String name : removed) {
         oldResources.add(newParent + XUtil.ADDITIONAL_DS_CONNECTOR + name);
      }

      for(String oldName : renames.keySet()) {
         oldResources.add(oldParent + XUtil.ADDITIONAL_DS_CONNECTOR + oldName);
      }

      for(String resource : oldResources) {
         if(newResources.contains(resource)) {
            continue;
         }

         if(keptResources.contains(resource)) {
            AbstractAssetEngine.reportPermissionMayRemain(
               securityEngine, ResourceType.DATA_SOURCE, resource);
            continue;
         }

         AbstractAssetEngine.removePermissionBestEffort(
            securityEngine, ResourceType.DATA_SOURCE, resource);
      }

      // Bug #78203, and the folder grants of the removed connections' extended models
      // Bug #78223, not the renamed ones, which the stored additional connections list under
      // their old names, since their folder grants are moved below
      Set<String> goneOld = new HashSet<>(oldRemoved);
      goneOld.removeAll(renames.keySet());
      Set<String> goneNew = new HashSet<>(removed);
      goneNew.removeAll(renames.keySet());
      dataSourceRegistry.removeAdditionalConnectionFolderPermissions(oldParent, goneOld);
      dataSourceRegistry.removeAdditionalConnectionFolderPermissions(newParent, goneNew);
      // the folder grants of the renamed connections' extended models, after the removal, as a
      // connection renamed to the name of a removed one gets the grants it had
      dataSourceRegistry.moveAdditionalConnectionFolderPermissions(oldParent, newParent, renames);
   }

   /**
    * Checks if the security provider stores permissions of its own, i.e. it is not virtual.
    */
   private boolean hasPermissionStore() {
      SecurityProvider provider = securityEngine.getSecurityProvider();
      return provider == null || !provider.isVirtual();
   }

   /**
    * Retrieves AssetEntry of a data source from the registry.
    *
    * @param oldEntry the asset entry we are trying to find.
    *
    * @return the asset entry from the repository.
    */
   public AssetEntry getDataSourceAssetEntry(AssetEntry oldEntry) {
      DataSourceRegistry registry = dataSourceRegistry;
      AssetEntry[] entries = registry.getEntries(oldEntry.getPath(), AssetEntry.Type.DATA_SOURCE);

      for(AssetEntry newEntry : entries) {
         if(newEntry.toIdentifier().equals(oldEntry.toIdentifier())) {
            return newEntry;
         }
      }

      return null;
   }

   /**
    * Updates the created time/date of a data source entry.
    *
    * @param entry the updated asset entry
    */
   private void updateDataSourceAssetEntry(AssetEntry entry) {
      try {
         DataSourceRegistry registry = dataSourceRegistry;
         registry.setObject(entry, registry.getObject(entry, true));
      }
      catch(Exception e) {
         LoggerFactory.getLogger(DataSourceBrowserService.class).debug(
            "Failed to keep created time/date of updated data source: " + entry.getName());
      }
   }

   protected void checkDatasourceNameValid(String oldName, String newName, String parentPath) {
      if(oldName == null || !oldName.equals(newName)) {
         final String dataSourceNameValid = XUtil.isDataSourceNameValid(
            repository, newName, parentPath);

         if(!"Valid".equals(dataSourceNameValid)) {
            throw new MessageException(dataSourceNameValid);
         }
      }
   }

   /**
    * Checks the name of a data source that is created or renamed, and that its path is not used
    * by another data source or a data source folder (Bug #77691). The data sources in a folder
    * with the path of a data source would be taken for its additional connections.
    *
    * @param oldName    the name of the existing data source, or null if it is created.
    * @param definition the definition of the data source or additional connection.
    */
   protected void checkDatasourceNameValid(String oldName, BaseDataSourceDefinition definition) {
      String newName = definition.getName();
      checkDatasourceNameValid(oldName, newName, definition.getParentPath());

      if(oldName != null && oldName.equals(newName)) {
         return;
      }

      // build the path as the data source is named, see DatasourcesService.createDataSource
      String parentPath = definition.getParentPath();
      String folder = parentPath == null || parentPath.isEmpty() || "/".equals(parentPath) ?
         "" : parentPath + "/";
      String parentDataSource = definition instanceof DataSourceDefinition ds ?
         ds.getParentDataSource() : null;
      boolean additional = parentDataSource != null && !parentDataSource.isEmpty();
      String path = additional ?
         folder + parentDataSource + "/" + newName : folder + newName;
      Catalog catalog = Catalog.getCatalog();

      if(dataSourceRegistry.isDataSourcePathInUse(path)) {
         throw new MessageException(catalog.getString("common.datasource.moveTargetExists", path));
      }

      String ancestor = additional ? null : dataSourceRegistry.getDataSourceAncestor(path);

      if(ancestor != null) {
         throw new MessageException(
            catalog.getString("common.datasource.createUnderDataSource", path, ancestor));
      }
   }

   /**
    * Create a new data source connection.
    *
    * @param definition new data source definition.
    * @param ds existing data source if updating (not new).
    * @return data source object for the new connection
    */
   public abstract XDataSource createDataSource(BaseDataSourceDefinition definition, XDataSource ds);

   public DataSourceDefinition getDataSourceFromListing(String listingName) throws Exception {
      DataSourceListing listing = DataSourceListingService.getDataSourceListing(listingName);
      XDataSource dataSource = null;

      if(listing != null) {
         dataSource = listing.createDataSource();
      }

      if(dataSource == null) {
         throw new FileNotFoundException();
      }

      DataSourceDefinition result = new DataSourceDefinition();
      result.setName(dataSource.getName());
      result.setDescription(dataSource.getDescription());
      result.setType(dataSource.getType());
      result.setDeletable(true);

      LayoutCreator layoutCreator = new LayoutCreator();
      TabularView tabularView = layoutCreator.createLayout(dataSource);
      TabularUtil.refreshView(tabularView, dataSource);
      result.setTabularView(tabularView);
      return result;
   }

   private final XRepository repository;
   private final SecurityEngine securityEngine;
   private final DataSourceStatusService dataSourceStatusService;
   private final DataSourceRegistry dataSourceRegistry;
   private final Config uqlConfig;
   private final SecretIdAuthorizer secretIdAuthorizer;

   /**
    * A data source created from a client-supplied definition.
    *
    * @param dataSource       the data source, or {@code null} if it could not be created.
    * @param secretIdWithheld {@code true} if the secret id of the data source was not resolved
    *                         because the caller may not use it yet.
    * @param principal        the caller.
    */
   private record DraftDataSource(Object dataSource, boolean secretIdWithheld,
                                  Principal principal)
   {
   }

   private record AuthorizedDataSource(XDataSource dataSource,
                                       List<AdditionalConnectionDataSource<?>> additionalConnections)
   {
   }
   private static final Logger LOG = LoggerFactory.getLogger(DatasourcesBaseService.class);
}
