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

package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.log.LogLevel;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.SaveSheetCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.wiz.service.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.Vector;

@Service
@ClusterProxy
public class SaveViewsheetDialogService {

   public SaveViewsheetDialogService(CoreLifecycleService coreLifecycleService,
                                     AssetRepository assetRepository,
                                     ViewsheetService viewsheetService,
                                     ViewsheetSettingsService viewsheetSettingsService,
                                     WizViewsheetServiceProxy wizViewsheetServiceProxy,
                                     QueryManagerService queryManagerService)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.viewsheetService = viewsheetService;
      this.viewsheetSettingsService = viewsheetSettingsService;
      this.assetRepository = assetRepository;
      this.wizViewsheetServiceProxy = wizViewsheetServiceProxy;
      this.queryManagerService = queryManagerService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public SaveViewsheetDialogModel getSaveViewsheetInfo(@ClusterProxyKey String runtimeId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      ViewsheetInfo info = viewsheet.getViewsheetInfo();
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());

      if(SUtil.isDefaultVSGloballyVisible() && rvs.getEntry() != null &&
         !Tool.equals(pId.orgID, rvs.getEntry().getOrgID())) {

         try {
            assetRepository.checkAssetPermission(principal, rvs.getEntry(), ResourceAction.WRITE);
         }
         catch(Exception e) {
            throw new MessageException(Catalog.getCatalog().getString("deny.access.write.globally.visible"));
         }
      }

      SaveViewsheetDialogModel model = new SaveViewsheetDialogModel();
      model.setName(viewsheet.getRuntimeEntry() == null ? "":
                       (viewsheet.getRuntimeEntry().getName() == null ? "": viewsheet.getRuntimeEntry().getName()));
      AssetEntry parent = viewsheet.getRuntimeEntry() == null ? null
         : viewsheet.getRuntimeEntry().getParent();

      if(parent != null) {
         // test drive creating vs with wsWizard=true has the parent scope as TEMPORARY_SCOPE,
         // and it would cause an invalid identifier when trying to save the vs without
         // selecting a parent folder.
         if(parent.getScope() == AssetRepository.TEMPORARY_SCOPE) {
            model.setParentId(AssetEntry.createGlobalRoot().toIdentifier());
         }
         else {
            model.setParentId(parent.toIdentifier());
         }
      }

      VSOptionsPaneModel vsOptionsPaneModel = new VSOptionsPaneModel();
      vsOptionsPaneModel.setUseMetaData(info.isMetadata());
      vsOptionsPaneModel.setPromptForParams(!info.isDisableParameterSheet());
      vsOptionsPaneModel.setSelectionAssociation(info.isAssociationEnabled());
      vsOptionsPaneModel.setMaxRowsWarning(info.isMaxRowsWarning());
      vsOptionsPaneModel.setHideNotifications(info.isHideNotifications());
      vsOptionsPaneModel.setCreateMv(info.isMVOnDemand());
      // the shared pane hides the whole Create MV On-demand checkbox on !onDemandMvEnabled, so
      // without this the createMv value populated above is unreachable from this dialog.
      vsOptionsPaneModel.setOnDemandMvEnabled(!SUtil.isSharedDefaultOrgDashboard(rvs.getEntry()) &&
                                                 "true".equals(SreeEnv.getProperty("mv.ondemand")));
      vsOptionsPaneModel.setAlias(viewsheet.getRuntimeEntry() == null ? null:
                                     viewsheet.getRuntimeEntry().getAlias());
      vsOptionsPaneModel.setDesc(info.getDescription());
      vsOptionsPaneModel.setServerSideUpdate(info.isUpdateEnabled());
      vsOptionsPaneModel.setTouchInterval(info.getTouchInterval());
      // mirrors ViewsheetPropertyDialogService.getViewsheetInfo(): viewsheet-options-pane is shared
      // by both dialogs and disables the Server-Side Update checkbox on !autoRefreshEnabled, so
      // leaving this unset would leave the checkbox permanently greyed out in the Save dialog.
      vsOptionsPaneModel.setAutoRefreshEnabled(
         !"false".equals(SreeEnv.getProperty("vs.auto.refresh.enabled")));
      // saveViewsheet() writes this back unconditionally, and VSOptionsPaneModel.snapGrid
      // defaults to 20, so leaving it unpopulated resets any other snap grid to 20 on save.
      vsOptionsPaneModel.setSnapGrid(info.getSnapGrid());
      vsOptionsPaneModel.setListOnPortalTree(info.isOnReport());

      //use worksheet data size if datasource is worksheet
      if(viewsheet.getBaseEntry() != null && viewsheet.getBaseEntry().isWorksheet()) {
         int datasize = viewsheet.getBaseWorksheet().getWorksheetInfo().getDesignMaxRows();
         vsOptionsPaneModel.setMaxRows(datasize);
      }
      else {
         vsOptionsPaneModel.setMaxRows(info.getDesignMaxRows());
      }

      model.setViewsheetOptionsPaneModel(vsOptionsPaneModel);
      vsOptionsPaneModel.setViewsheetParametersDialogModel(
         viewsheetSettingsService.getViewsheetParameterInfo(rvs));

      SelectDataSourceDialogModel newVSDialogModel = new SelectDataSourceDialogModel();
      newVSDialogModel.setDataSource(viewsheet.getBaseEntry());
      vsOptionsPaneModel.setWorksheet(viewsheet.getBaseEntry() != null &&
                                         viewsheet.getBaseEntry().isWorksheet());
      vsOptionsPaneModel.setSelectDataSourceDialogModel(newVSDialogModel);

      return model;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public SaveViewsheetDialogModelValidator validateSaveViewSheet(@ClusterProxyKey String runtimeId,
                                                                  SaveViewsheetDialogModel model,
                                                                  Principal principal) throws Exception
   {
      ViewsheetService vsService = viewsheetService;
      RuntimeViewsheet rvs = vsService.getViewsheet(runtimeId, principal);
      AssetEntry parent = AssetEntry.createAssetEntry(model.getParentId(), ((XPrincipal) principal).getOrgId());
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());

      if(parent == null) {
         parent = AssetEntry.createGlobalRoot();
      }

      String permissionDenied = "";

      try {
         assetRepository.checkAssetPermission(principal, parent, ResourceAction.WRITE);
      }
      catch(Exception ex) {
         permissionDenied = catalog.getString("security.nopermission.create",
                                              model.getName());
      }

      String nname = parent.isRoot() ? model.getName() : parent.getPath() +
         "/" + model.getName();
      AssetEntry entry = new AssetEntry(parent.getScope(), AssetEntry.Type.VIEWSHEET,
                                        nname, pId, parent.getOrgID());
      entry.copyProperties(parent);
      String msg;
      boolean allowOverwrite = false;
      SaveViewsheetDialogModelValidator validator;

      if(vsService.isDuplicatedEntry(vsService.getAssetRepository(), entry)) {
         // do not use itself as viewsheet assemblies
         AssetEntry[] entries = rvs.getViewsheet().getOuterDependents();
         Vector vec = Tool.toVector(entries);
         boolean containsSelf = vec.contains(entry);
         Catalog catalog = Catalog.getCatalog();

         if(vsService.getAssetRepository().containsEntry(entry) && !containsSelf) {
            msg = model.getName() + " " + catalog.getString("common.alreadyExists") +
               ", " + catalog.getString("common.overwriteIt") + "?";
            allowOverwrite = true;
         }
         else {
            msg = catalog.getString("replet.duplicated");
         }

         try {
            assetRepository.checkAssetPermission(principal, entry, ResourceAction.WRITE);
         }
         catch(Exception ex) {
            allowOverwrite = false;
         }

         validator = SaveViewsheetDialogModelValidator.builder()
            .alreadyExists(msg)
            .allowOverwrite(allowOverwrite)
            .permissionDenied(permissionDenied)
            .build();
      }
      else {
         validator = SaveViewsheetDialogModelValidator.builder()
            .permissionDenied(permissionDenied)
            .build();
      }

      return validator;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void saveViewsheet(@ClusterProxyKey String runtimeId, SaveViewsheetDialogModel model,
                             String linkUri, Principal principal, CommandDispatcher commandDispatcher) throws Exception
   {
      ViewsheetService vsService = viewsheetService;
      RuntimeViewsheet rvs = vsService.getViewsheet(runtimeId, principal);
      AssetEntry oentry = rvs.getEntry();
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      AssetEntry wentry = getBaseEntry(rvs.getViewsheet(), model, principal);

      if(oentry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         AutoSaveUtils.deleteAutoSaveFile(oentry, principal);
      }

      rvs.setEditable(true);
      Viewsheet viewsheet = rvs.getViewsheet();
      AssetEntry entry;
      AssetEntry parent = AssetEntry.createAssetEntry(model.getParentId(), ((XPrincipal) principal).getOrgId());

      if(parent == null) {
         parent = AssetEntry.createGlobalRoot();
      }

      String nname = parent.isRoot() ? model.getName() : parent.getPath() +
         "/" + model.getName();
      entry = new AssetEntry(parent.getScope(), AssetEntry.Type.VIEWSHEET,
                             nname, pId, parent.getOrgID());
      entry.copyProperties(parent);

      String desc = entry.getDescription();
      desc = desc.substring(0, desc.indexOf("/") + 1);
      desc += vsService.localizeAssetEntry(entry.getPath(), principal,
                                           true, entry, entry.getScope() == AssetRepository.USER_SCOPE);
      entry.setProperty("_description_", desc);
      // named from the new viewsheet entry, not the parent: the parent's type depends on the
      // default or tree selection the client sent, and a folder-typed root reads "Data Worksheet"
      String objectName = desc;

      if("true".equals(oentry.getProperty("isWizSheet"))) {
         entry.setProperty("isWizSheet", "true");
      }
      else if("true".equals(oentry.getProperty("isWizVisualization"))) {
         entry.setProperty("isWizVisualization", "true");
         entry.setProperty("visualizationSheet", oentry.getProperty("visualizationSheet"));

         String wizSheetRuntimeId = rvs.getWizSheetRuntimeId();

         if(wizSheetRuntimeId == null) {
            LOG.warn("Wiz sheet runtime id is missing for wiz visualization; skipping wiz copy entry creation.");
         }
         else if(oentry.getScope() == AssetRepository.TEMPORARY_SCOPE &&
            Tool.equals(model.getVisualizationScope(), WizUtil.VisualizationScope.PRIVATE.getValue()))
         {
            entry = WizUtil.createCopyEntryForWiz(entry, true);
         }
      }

      if(model.getVisualizationScope() != null) {
         entry.setProperty("visualizationScope", model.getVisualizationScope());
         ensureParentFolderExists(entry.getParent(), principal);
      }

      ActionRecord actionRecord = SUtil.getActionRecord(principal,
                                                        ActionRecord.ACTION_NAME_CREATE,
                                                        objectName,
                                                        AssetEventUtil.getObjectType(entry));

      try {
         boolean duplicate = vsService.invokeOnAll(new IsDuplicateTask(runtimeId, entry)).stream()
            .anyMatch(Boolean::booleanValue);

         if(duplicate) {
            throw new MessageException(catalog.getString(
               "common.overwriteForbidden"), LogLevel.DEBUG, false);
         }

         viewsheet.setBaseEntry(wentry);

         ViewsheetInfo info = viewsheet.getViewsheetInfo();

         VSOptionsPaneModel vsOptionsPaneModel = model.getViewsheetOptionsPaneModel();
         info.setMetadata(vsOptionsPaneModel.isUseMetaData());
         info.setDisableParameterSheet(!vsOptionsPaneModel.isPromptForParams());
         info.setDesignMaxRows(vsOptionsPaneModel.getMaxRows());
         info.setSnapGrid(vsOptionsPaneModel.getSnapGrid());
         info.setAssociationEnabled(vsOptionsPaneModel.isSelectionAssociation());
         info.setMaxRowsWarning(vsOptionsPaneModel.isMaxRowsWarning());
         info.setHideNotifications(vsOptionsPaneModel.isHideNotifications());
         info.setMVOnDemand(vsOptionsPaneModel.isCreateMv());
         info.setDescription(vsOptionsPaneModel.getDesc());
         info.setUpdateEnabled(vsOptionsPaneModel.isServerSideUpdate());
         info.setTouchInterval(vsOptionsPaneModel.getTouchInterval());
         info.setOnReport(vsOptionsPaneModel.isListOnPortalTree());
         entry.setAlias(vsOptionsPaneModel.getAlias());

         ViewsheetParametersDialogModel vsParametersDialogModel = model
            .getViewsheetOptionsPaneModel().getViewsheetParametersDialogModel();
         viewsheetSettingsService.setViewsheetParameterInfo(info, vsParametersDialogModel);
         final AssetEntry finalEntry = entry;
         WizUtil.saveWizSheet(rvs, principal, entry,
            () -> vsService.setViewsheet(viewsheet, finalEntry, principal, true, true));

         if(model.isUpdateDepend()) {
            vsService.fixRenameDepEntry(rvs.getID(), entry);
            vsService.renameDep(rvs.getID());
         }

         rvs.setSavePoint(rvs.getCurrent());
         rvs.setEntry(entry);
         rvs.setEditable(true);

         coreLifecycleService.setViewsheetInfo(rvs, linkUri, commandDispatcher);
         SaveSheetCommand command = SaveSheetCommand.builder()
            .savePoint(rvs.getSavePoint())
            .id(rvs.getEntry().toIdentifier())
            .build();
         commandDispatcher.sendCommand(command);

         if("true".equals(oentry.getProperty("isWizVisualization"))) {
            if(oentry.getScope() == AssetRepository.TEMPORARY_SCOPE && rvs.getWizSheetRuntimeId() != null) {
               wizViewsheetServiceProxy.updateWizSheetByCopyVisualization(rvs.getWizSheetRuntimeId(), entry.toIdentifier(), principal);
            }
         }
      }
      catch(Exception ex) {
         if(actionRecord != null) {
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
            actionRecord.setActionError(ex.getMessage());
         }

         throw ex;
      }
      finally {
         if(actionRecord != null) {
            Audit.getInstance().auditAction(actionRecord, principal);
         }
      }

      return null;
   }

   private void ensureParentFolderExists(AssetEntry folder, Principal principal) {
      try {
         if(!assetRepository.containsEntry(folder)) {
            assetRepository.addFolder(folder, principal);
         }
      }
      catch(Exception ex) {
         LOG.warn("Failed to ensure visualization folder exists: {}", folder, ex);
      }
   }

   /**
    * Gets the base entry to save the viewsheet with. The client's entry is only equal to the
    * current base entry by path, type and scope, not by the properties the base worksheet is
    * built from, so an unchanged base keeps the server's entry. A changed base is newly bound
    * and must be readable (Bug #77400).
    */
   private AssetEntry getBaseEntry(Viewsheet viewsheet, SaveViewsheetDialogModel model,
                                   Principal principal)
      throws Exception
   {
      AssetEntry wentry = model.getViewsheetOptionsPaneModel()
         .getSelectDataSourceDialogModel().getDataSource();
      AssetEntry baseEntry = viewsheet.getBaseEntry();

      if(wentry != null && wentry.equals(baseEntry)) {
         return baseEntry;
      }

      queryManagerService.checkViewsheetBaseEntryPermission(wentry, assetRepository, principal);
      return wentry;
   }

   private static final class IsDuplicateTask implements ViewsheetService.Task<Boolean> {
      public IsDuplicateTask(String runtimeId, AssetEntry entry) {
         this.runtimeId = runtimeId;
         this.entry = entry;
      }

      @Override
      public Boolean apply(ViewsheetService service) throws Exception {
         AssetRepository assetRepository = service.getAssetRepository();

         if(service.isDuplicatedEntry(assetRepository, entry)) {
            RuntimeViewsheet[] openSheets = service.getRuntimeViewsheets(null);

            for(int i = 0; openSheets != null && i < openSheets.length; i++) {
               AssetEntry tentry = openSheets[i].getEntry();

               if(!assetRepository.containsEntry(tentry)) {
                  continue;
               }

               if(openSheets[i].getMode() == Viewsheet.SHEET_DESIGN_MODE &&
                  !Tool.equals(runtimeId, openSheets[i].getID()) &&
                  Tool.equals(entry, tentry))
               {
                  return true;
               }
            }
         }

         return false;
      }

      private final String runtimeId;
      private final AssetEntry entry;
   }

   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService viewsheetService;
   private final ViewsheetSettingsService viewsheetSettingsService;
   private final Catalog catalog = Catalog.getCatalog();
   private final AssetRepository assetRepository;
   private final WizViewsheetServiceProxy wizViewsheetServiceProxy;
   private final QueryManagerService queryManagerService;
   private static final Logger LOG = LoggerFactory.getLogger(SaveViewsheetDialogService.class);
}
