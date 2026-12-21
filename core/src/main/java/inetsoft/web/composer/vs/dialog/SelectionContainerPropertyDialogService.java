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
import inetsoft.uql.viewsheet.CurrentSelectionVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CurrentSelectionVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSDensityDefaults;
import inetsoft.util.Tool;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.service.*;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;

@Service
@ClusterProxy
public class SelectionContainerPropertyDialogService {

   public SelectionContainerPropertyDialogService(VSObjectPropertyService vsObjectPropertyService,
                                                  VSDialogService dialogService,
                                                  ViewsheetService viewsheetService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.dialogService = dialogService;
      this.viewsheetService = viewsheetService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public SelectionContainerPropertyDialogModel getSelectionContainerPropertyModel(@ClusterProxyKey String runtimeId,
                                                                                   String objectId, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs;
      Viewsheet vs;
      CurrentSelectionVSAssembly selectionContainerAssembly;
      CurrentSelectionVSAssemblyInfo selectionContainerAssemblyInfo;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, principal);
         vs = rvs.getViewsheet();
         selectionContainerAssembly = (CurrentSelectionVSAssembly) vs.getAssembly(objectId);
         selectionContainerAssemblyInfo = (CurrentSelectionVSAssemblyInfo) selectionContainerAssembly.getVSAssemblyInfo();
      }
      catch(Exception e) {
         throw e;
      }

      SelectionContainerPropertyDialogModel result = new SelectionContainerPropertyDialogModel();
      SelectionContainerGeneralPaneModel selectionContainerGeneralPaneModel = result.getSelectionContainerGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = selectionContainerGeneralPaneModel.getTitlePropPaneModel();
      SizePositionPaneModel sizePositionPaneModel =
         selectionContainerGeneralPaneModel.getSizePositionPaneModel();
      GeneralPropPaneModel generalPropPaneModel = selectionContainerGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      VSAssemblyScriptPaneModel.Builder vsAssemblyScriptPaneModel = VSAssemblyScriptPaneModel.builder();

      selectionContainerGeneralPaneModel.setShowCurrentSelection(selectionContainerAssemblyInfo.getShowCurrentSelectionValue());
      selectionContainerGeneralPaneModel.setAdhocEnabled(selectionContainerAssemblyInfo.getAdhocEnabledValue());

      titlePropPaneModel.setVisible(selectionContainerAssemblyInfo.getTitleVisibleValue());
      titlePropPaneModel.setTitle(selectionContainerAssemblyInfo.getTitleValue());

      Point pos = dialogService.getAssemblyPosition(selectionContainerAssemblyInfo, vs);
      Dimension size = dialogService.getAssemblySize(selectionContainerAssemblyInfo, vs);

      sizePositionPaneModel.setPositions(pos, size);
      sizePositionPaneModel.setTitleHeight(
         VSDensityDefaults.titleHeight(selectionContainerAssemblyInfo, selectionContainerAssemblyInfo.getTitleHeightValue()));
      sizePositionPaneModel.setTitleHeightFollowsDensity(
         selectionContainerAssemblyInfo.getVizMark() == null ? null :
            !selectionContainerAssemblyInfo.isUserTitleHeight());
      sizePositionPaneModel.setContainer(selectionContainerAssembly.getContainer() != null);
      VSDialogService.readSizeFollowsDensity(selectionContainerAssemblyInfo, sizePositionPaneModel, true);

      generalPropPaneModel.setShowEnabledGroup(true);
      generalPropPaneModel.setEnabled(selectionContainerAssemblyInfo.getEnabledValue());

      basicGeneralPaneModel.setName(selectionContainerAssemblyInfo.getAbsoluteName());
      basicGeneralPaneModel.setPrimary(selectionContainerAssemblyInfo.isPrimary());
      basicGeneralPaneModel.setVisible(selectionContainerAssemblyInfo.getVisibleValue());
      basicGeneralPaneModel.setObjectNames(this.vsObjectPropertyService.getObjectNames(
         vs, selectionContainerAssemblyInfo.getAbsoluteName()));

      vsAssemblyScriptPaneModel.scriptEnabled(
         selectionContainerAssemblyInfo.isScriptEnabled());
      vsAssemblyScriptPaneModel.expression(
         selectionContainerAssemblyInfo.getScript() == null ?
            "" : selectionContainerAssemblyInfo.getScript());
      result.setVsAssemblyScriptPaneModel(vsAssemblyScriptPaneModel.build());
      result.setRevision(rvs.getWriteRevision());

      return result;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void setSelectionContainerPropertyModel(@ClusterProxyKey String runtimeId, String objectId,
                                                  SelectionContainerPropertyDialogModel value,
                                                  String linkUri, Principal principal,
                                                  CommandDispatcher commandDispatcher) throws Exception
   {
      RuntimeViewsheet viewsheet;
      Viewsheet vs;
      CurrentSelectionVSAssembly selectionContainerAssembly;
      CurrentSelectionVSAssemblyInfo selectionContainerAssemblyInfo;

      try {
         viewsheet = viewsheetService.getViewsheet(runtimeId, principal);
         vs = viewsheet.getViewsheet();
         selectionContainerAssembly = (CurrentSelectionVSAssembly) viewsheet.getViewsheet()
            .getAssembly(objectId);
         selectionContainerAssemblyInfo = (CurrentSelectionVSAssemblyInfo) Tool.clone(selectionContainerAssembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         throw e;
      }

      SelectionContainerGeneralPaneModel selectionContainerGeneralPaneModel = value.getSelectionContainerGeneralPaneModel();
      TitlePropPaneModel titlePropPaneModel = selectionContainerGeneralPaneModel.getTitlePropPaneModel();
      SizePositionPaneModel sizePositionPaneModel = selectionContainerGeneralPaneModel.getSizePositionPaneModel();
      GeneralPropPaneModel generalPropPaneModel = selectionContainerGeneralPaneModel.getGeneralPropPaneModel();
      BasicGeneralPaneModel basicGeneralPaneModel = generalPropPaneModel.getBasicGeneralPaneModel();
      VSAssemblyScriptPaneModel vsAssemblyScriptPaneModel = value.getVsAssemblyScriptPaneModel();

      selectionContainerAssemblyInfo.setShowCurrentSelectionValue(selectionContainerGeneralPaneModel.isShowCurrentSelection());
      selectionContainerAssemblyInfo.setAdhocEnabledValue(selectionContainerGeneralPaneModel.isAdhocEnabled());

      selectionContainerAssemblyInfo.setTitleVisibleValue(titlePropPaneModel.isVisible());
      selectionContainerAssemblyInfo.setTitleValue(titlePropPaneModel.getTitle());

      //When moving selection container, also move  selection container children
      dialogService.setContainerPosition(selectionContainerAssemblyInfo, sizePositionPaneModel,
                                         selectionContainerAssembly.getAssemblies(), vs);
      Boolean followsDensity = sizePositionPaneModel.getTitleHeightFollowsDensity();

      if(followsDensity == null) {
         if(sizePositionPaneModel.getTitleHeight() != selectionContainerAssemblyInfo.getTitleHeightValue()) {
            selectionContainerAssemblyInfo.setUserTitleHeight(true);
            selectionContainerAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
         }
      }
      else if(followsDensity) {
         selectionContainerAssemblyInfo.setUserTitleHeight(false);
         selectionContainerAssemblyInfo.setTitleHeightValue(selectionContainerAssemblyInfo.getLegacyTitleHeight());
      }
      else {
         selectionContainerAssemblyInfo.setUserTitleHeight(true);
         selectionContainerAssemblyInfo.setTitleHeightValue(sizePositionPaneModel.getTitleHeight());
      }
      Dimension shownSize = new Dimension(dialogService.getAssemblySize(selectionContainerAssemblyInfo, vs));
      VSDialogService.applyDensitySize(selectionContainerAssemblyInfo, sizePositionPaneModel);
      //When resizing selection container, also resize selection container children
      dialogService.setContainerSize(selectionContainerAssemblyInfo, sizePositionPaneModel,
                                     selectionContainerAssembly.getAssemblies(), vs);
      VSDialogService.recordAuthorSize(selectionContainerAssemblyInfo, sizePositionPaneModel, shownSize);

      selectionContainerAssemblyInfo.setEnabledValue(generalPropPaneModel.getEnabled());

      selectionContainerAssemblyInfo.setPrimary(basicGeneralPaneModel.isPrimary());
      selectionContainerAssemblyInfo.setVisibleValue(basicGeneralPaneModel.getVisible());

      selectionContainerAssemblyInfo.setScriptEnabled(vsAssemblyScriptPaneModel.scriptEnabled());
      selectionContainerAssemblyInfo.setScript(vsAssemblyScriptPaneModel.expression());

      this.vsObjectPropertyService.editObjectProperty(
         viewsheet, selectionContainerAssemblyInfo, objectId, basicGeneralPaneModel.getName(),
         linkUri, principal, commandDispatcher, true, value.getRevision());

      return null;
   }


   private final VSObjectPropertyService vsObjectPropertyService;
   private final VSDialogService dialogService;
   private final ViewsheetService viewsheetService;
}
