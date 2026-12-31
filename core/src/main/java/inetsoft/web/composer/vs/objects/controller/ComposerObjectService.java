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

package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.cluster.*;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLocalization;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleText;
import inetsoft.util.Catalog;
import inetsoft.util.script.ScriptException;
import inetsoft.web.composer.vs.richtitle.RichTitleDialogService;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleEvaluation;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendRef;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbols;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeNode;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.command.PopulateVSObjectTreeCommand;
import inetsoft.web.composer.vs.event.CopyVSObjectsEvent;
import inetsoft.web.composer.vs.objects.command.ChangeVSSelectionTitleCommand;
import inetsoft.web.composer.vs.objects.command.ForceEditModeCommand;
import inetsoft.web.composer.vs.objects.event.*;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.controller.chart.VSChartLegendsVisibilityService;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

import static inetsoft.uql.asset.internal.AssetUtil.defh;
import static inetsoft.uql.viewsheet.internal.SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE;
import static inetsoft.uql.viewsheet.internal.VSAssemblyInfo.TITLEPATH;

@Service
@ClusterProxy
public class ComposerObjectService {

   public ComposerObjectService(VSObjectTreeService vsObjectTreeService,
                                CoreLifecycleService coreLifecycleService,
                                ViewsheetService engine,
                                VSAssemblyInfoHandler assemblyHandler,
                                VSObjectModelFactoryService objectModelService,
                                VSObjectService vsObjectService,
                                VSCompositionService vsCompositionService)
   {
      this.vsObjectTreeService = vsObjectTreeService;
      this.coreLifecycleService = coreLifecycleService;
      this.engine = engine;
      this.assemblyHandler = assemblyHandler;
      this.objectModelService = objectModelService;
      this.vsObjectService = vsObjectService;
      this.vsCompositionService = vsCompositionService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public String addNewObject(@ClusterProxyKey String vsId, AddNewVSObjectEvent event, Principal principal,
                            CommandDispatcher dispatcher, String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      Point position = new Point(event.getxOffset(), event.getyOffset());

      if(event.getType() == AbstractSheet.VIEWSHEET_ASSET) {
         addEmbeddedViewsheet(event.getEntry(), rvs, position, principal, dispatcher, linkUri);
         return null;
      }

      VSAssembly assembly = event.isKpiCard() ? KpiCardService.createCard(rvs, event.getType()) :
         VSEventUtil.createVSAssembly(rvs, event.getType());

      // new objects of a classic dashboard can't be cards
      if(assembly == null && event.isKpiCard()) {
         return null;
      }

      assert assembly != null;

      assembly.getVSAssemblyInfo().setPixelOffset(position);
      viewsheet.addAssembly(assembly);

      this.coreLifecycleService.addDeleteVSObject(rvs, assembly, dispatcher);
      BaseTableService.loadTableData(rvs, assembly.getAbsoluteName(), 0, 0, 100,
                                        linkUri, dispatcher);

      AssemblyRef[] vrefs = viewsheet.getViewDependings(assembly.getAssemblyEntry());

      for(AssemblyRef aref: vrefs) {
         coreLifecycleService.refreshVSAssembly(rvs, aref.getEntry().getAbsoluteName(), dispatcher);
      }

      VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);

      if(event.isForceEditMode()) {
         ForceEditModeCommand forceEditModeCommand = ForceEditModeCommand
            .builder()
            .select(true)
            .editMode(true)
            .build();
         dispatcher.sendCommand(assembly.getAbsoluteName(), forceEditModeCommand);
      }

      return assembly.getAbsoluteName();
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void resizeObject(@ClusterProxyKey String vsId, ResizeVSObjectEvent event,
                            Principal principal, CommandDispatcher dispatcher,
                            String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      Assembly assembly = viewsheet.getAssembly(event.getName());
      Dimension size = new Dimension(event.getWidth(), event.getHeight());
      Point position = new Point(Math.max(0, event.getxOffset()), Math.max(0, event.getyOffset()));

      if(assembly instanceof VSAssembly) {
         VSAssemblyInfo info = ((VSAssembly) assembly).getVSAssemblyInfo();
         Dimension originalSize = new Dimension(info.getLayoutSize() != null ?
                                                   info.getLayoutSize() : viewsheet.getPixelSize(info));

         // a Date field is never resized below its closed field height or the minimum width
         // (Bug #85437); a size that is already smaller is only refused when it is changed
         if(info instanceof CalendarVSAssemblyInfo calendarInfo && calendarInfo.isDateField()) {
            if(size.height != originalSize.height) {
               size.height = Math.max(size.height, VSDensityDefaults.dateFieldHeight(info));
            }

            if(size.width != originalSize.width) {
               size.width = Math.max(size.width, CalendarVSAssemblyInfo.DATE_FIELD_MIN_WIDTH);
            }
         }

         TextVSAssemblyInfo cardBefore = KpiCardService.beforeEdit((VSAssembly) assembly);

         if(info.getLayoutSize() != null) {
            info.setLayoutSize(size);
         }

         info.setPixelSize(size);

         // an author change; Align and Distribute resend sizes unchanged
         if(info.takesDensitySize() && info.isAuthorSizeChange(originalSize, size)) {
            info.setUserSize(true);
         }

         // a new width can wrap the card's texts
         if(KpiCardService.afterEdit((VSAssembly) assembly, cardBefore)) {
            size = new Dimension(info.getPixelSize());
         }

         if(assembly instanceof LineVSAssembly) {
            LineVSAssembly line = (LineVSAssembly) assembly;

            // horizontal
            if(size.height <= 1) {
               line.setStartPos(new Point(size.width, 0));
            }
            // vertical
            else if(size.width <= 1) {
               line.setStartPos(new Point(0, size.height));
            }
            else {
               line.setStartPos(new Point(size.width, size.height));
            }
         }

         if(assembly instanceof CurrentSelectionVSAssembly) {
            String[] children = ((CurrentSelectionVSAssembly) assembly).getAssemblies();

            for(String child : children) {
               Assembly childAssembly = viewsheet.getAssembly(child);

               if(childAssembly == null) {
                  continue;
               }

               VSAssemblyInfo childInfo = ((VSAssembly) childAssembly).getVSAssemblyInfo();
               Dimension childSize = childInfo.getLayoutSize() != null ?
                  childInfo.getLayoutSize() : viewsheet.getPixelSize(childInfo);
               Dimension newSize = new Dimension(size.width, childSize.height);

               if(childInfo.getLayoutSize() != null) {
                  childInfo.setLayoutSize(newSize);
               }

               childInfo.setPixelSize(newSize);
            }
         }

         if(assembly instanceof SelectionListVSAssembly) {
            SelectionListVSAssembly selectionList = (SelectionListVSAssembly) assembly;
            SelectionListVSAssemblyInfo selectionListInfo =
               (SelectionListVSAssemblyInfo) selectionList.getInfo();

            if(selectionListInfo.getVizMark() != null) {
               // only a new height changes the rows; Align and a width drag resend it unchanged
               if(size.height != originalSize.height) {
                  selectionListInfo.fitListHeightToBox();
               }
            }
            else if(event.getHeight() > selectionListInfo.getTitleHeight()) {
               selectionListInfo.setListHeight((event.getHeight() -
                  selectionListInfo.getTitleHeight()) / defh);
            }
         }

         //Fixed bug #19625 that reset vs-table border, should be setExplicitTableWidthValue
         if(assembly instanceof TableVSAssembly) {
            TableDataVSAssembly table = (TableDataVSAssembly) assembly;
            TableDataVSAssemblyInfo dataInfo = (TableDataVSAssemblyInfo) table.getInfo();
            dataInfo.setExplicitTableWidthValue(true);
         }

         if(assembly instanceof TabVSAssembly) {
            TabVSAssembly tab = (TabVSAssembly) assembly;
            TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
            int ychange = event.getHeight() - originalSize.height;

            if(ychange != 0 && !tabInfo.getBottomTabsValue()) {
               this.updateContainerChildrenYChange(tab, viewsheet, ychange);
            }
         }

         move(viewsheet, position, (VSAssembly) assembly);

         // After any resize of a child inside a bottom-tabs TabVSAssembly, re-anchor the
         // tab bar to the child's new bottom edge and realign all siblings so every child's
         // bottom edge stays flush with the tab bar top.
         if(((VSAssembly) assembly).getContainer() instanceof TabVSAssembly tabParent) {
            TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tabParent.getVSAssemblyInfo();

            if(tabInfo.getBottomTabsValue()) {
               VSAssemblyInfo info2 = ((VSAssembly) assembly).getVSAssemblyInfo();
               int childH = TabVSAssemblyInfo.getBottomTabChildHeight(info2, size);
               reanchorBottomTabSiblings(tabInfo, tabParent, viewsheet, position.y + size.height);
            }
         }

         if(assembly instanceof ContainerVSAssembly || (viewsheet.getViewsheetInfo() != null &&
            viewsheet.getViewsheetInfo().isScaleToScreen()))
         {
            ChangedAssemblyList clist = this.coreLifecycleService.createList(false, dispatcher, rvs,
                                                                             linkUri);
            this.coreLifecycleService.layoutViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
                                                      info.getAbsoluteName(), clist);
         }

         this.coreLifecycleService.refreshVSAssembly(rvs, assembly.getAbsoluteName(), dispatcher);
         this.coreLifecycleService.loadTableLens(rvs, assembly.getAbsoluteName(), linkUri, dispatcher);
      }

      return null;
   }

   /**
    * After any resize of a child inside a bottom-tabs tab assembly, corrects the tab bar
    * position and re-aligns every sibling so each child's bottom edge equals the tab bar top.
    *
    * @param tabInfo        the tab assembly info to update in place
    * @param tabParent      the tab assembly (used to iterate children)
    * @param viewsheet      the active viewsheet
    * @param newChildBottom the new bottom Y coordinate of the resized child
    */
   private void reanchorBottomTabSiblings(TabVSAssemblyInfo tabInfo,
                                          TabVSAssembly tabParent,
                                          Viewsheet viewsheet,
                                          int newChildBottom)
   {
      Point tabPos = tabInfo.getPixelOffset();

      if(tabPos == null) {
         return;
      }

      int dy = newChildBottom - tabPos.y;

      if(dy != 0) {
         // Write directly to tabInfo instead of calling tabParent.setPixelOffset(),
         // because TabVSAssembly.setPixelOffset() cascades the delta to all children.
         // Child positions are managed explicitly in the sibling loop below.
         tabInfo.setPixelOffset(new Point(tabPos.x, tabPos.y + dy));

         if(tabInfo.getLayoutPosition() != null) {
            tabInfo.getLayoutPosition().translate(0, dy);
         }
      }

      // Reposition every child so its bottom aligns with the (possibly updated) tab bar top.
      // Runs outside the dy != 0 guard intentionally: siblings may be misaligned even when
      // the tab bar itself did not move.
      for(String childName : tabParent.getAssemblies()) {
         VSAssembly childAssembly = viewsheet.getAssembly(childName);

         if(childAssembly == null) {
            continue;
         }

         VSAssemblyInfo childInfo = childAssembly.getVSAssemblyInfo();
         int childH = TabVSAssemblyInfo.getBottomTabChildHeight(childInfo, childAssembly.getPixelSize());

         if(childH == 0) {
            continue; // no valid size yet; skip
         }

         int targetY = Math.max(0, newChildBottom - childH);
         Point childPos = childInfo.getPixelOffset();

         if(childPos == null) {
            continue;
         }

         int childDy = targetY - childPos.y;

         if(childDy != 0) {
            childInfo.setPixelOffset(new Point(childPos.x, targetY));

            if(childInfo.getLayoutPosition() != null) {
               childInfo.getLayoutPosition().translate(0, childDy);
            }

            if(childAssembly instanceof GroupContainerVSAssembly groupChild) {
               updateContainerChildrenYChange(groupChild, viewsheet, childDy);
            }
         }
      }
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void moveObjects(@ClusterProxyKey String vsId, MultiMoveVsObjectEvent multiEvent,
                           Principal principal, CommandDispatcher dispatcher,String linkUri)
      throws Exception
   {

      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      List<String> assemblies = Arrays.stream(multiEvent.getEvents())
         .map(MoveVSObjectEvent::getName)
         .collect(Collectors.toList());

      assemblyHandler.updateAnchoredLines(rvs, assemblies, dispatcher);

      return null;
   }


   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void moveObject(@ClusterProxyKey String vsId, MoveVSObjectEvent event,
                          Principal principal, CommandDispatcher dispatcher,
                          String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = (VSAssembly) viewsheet.getAssembly(event.getName());
      Point position = new Point(event.getxOffset(), event.getyOffset());

      if(assembly instanceof LineVSAssembly) {
         LineVSAssemblyInfo lineInfo = (LineVSAssemblyInfo) assembly.getInfo();
         lineInfo.setStartAnchorID(null);
         lineInfo.setEndAnchorID(null);
      }

      if(assembly instanceof VSAssembly) {
         move(viewsheet, position, assembly);

         if(assembly instanceof SelectionListVSAssembly) {
            int type = ((SelectionListVSAssembly) assembly).getShowType();

            if(type == DROPDOWN_SHOW_TYPE) {
               Dimension size = assembly.getPixelSize();
               SelectionListVSAssemblyInfo listInfo =
                  ((SelectionListVSAssembly) assembly).getSelectionListInfo();
               // a marked top-level dropdown is a form field; unmarked keeps the legacy height
               int height = listInfo.getVizMark() != null ?
                  listInfo.getDropdownTitleHeight() : defh;
               assembly.setPixelSize(new Dimension(size.width, height));
            }
         }

         // if container assembly, re-layout viewsheet to refresh children
         if(assembly instanceof ContainerVSAssembly) {
            ChangedAssemblyList clist = this.coreLifecycleService.createList(
               false, dispatcher, rvs, linkUri);
            this.coreLifecycleService.layoutViewsheet(rvs, rvs.getID(), linkUri, dispatcher,
                                                      assembly.getAbsoluteName(), clist);
         }

         if(assembly.getContainer() != null) {
            if(assembly.getContainer() instanceof GroupContainerVSAssembly) {
               ((GroupContainerVSAssembly) assembly.getContainer()).updateGridSize();
            }

            this.coreLifecycleService.refreshVSAssembly(
               rvs, assembly.getContainer().getAbsoluteName(), dispatcher);
         }
      }

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void copyObject(@ClusterProxyKey String vsId, CopyVSObjectsEvent event,
                          Principal principal, CommandDispatcher dispatcher, String linkUri) throws Exception
   {
      //Logic to copy object.
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();

      List<Assembly> assemblies = new ArrayList<>();

      for(String assemblyName: event.getObjects()) {
         Assembly assembly = viewsheet.getAssembly(assemblyName);
         if(assembly != null && assembly instanceof VSAssembly) {
            VSAssembly vsAssembly = (VSAssembly) assembly;
            //Avoid duplicate if both container and children are selected in copy.
            boolean containerInvolved = false;

            if(vsAssembly.getContainer() != null) {
               containerInvolved = Arrays.stream(event.getObjects()).anyMatch(name -> name.equals(vsAssembly.getContainer().getName()));
            }

            if(!containerInvolved) {
               assemblies.add(vsAssembly);
            }

            addChildren(viewsheet, assemblies, vsAssembly);
         }
      }

      // Logic to paste object.
      if(assemblies == null) {
         return null;
      }

      List<Assembly> nassemblies = new ArrayList<>();

      for(Assembly assembly: assemblies) {
         nassemblies.add((Assembly) assembly.clone());
      }

      pasteAssemblies(vsId, event, principal, dispatcher, assemblies);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void resizeObjectTitle(@ClusterProxyKey String vsId, ResizeVSObjectTitleEvent event,
                                 Principal principal, CommandDispatcher dispatcher,
                                 String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      Assembly assembly = viewsheet.getAssembly(event.getName());
      int titleHeight = event.getTitleHeight();

      if(assembly instanceof TitledVSAssembly) {
         TitledVSAssemblyInfo titledInfo = (TitledVSAssemblyInfo) assembly.getInfo();
         titledInfo.setTitleHeightValue(titleHeight);
         titledInfo.setUserTitleHeight(true);
      }

      resizeObject(vsId, event, principal, dispatcher, linkUri);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void removeSelectedObjects(@ClusterProxyKey String vsId, RemoveVSObjectsEvent event,
                                     String linkUri, Principal principal,
                                     CommandDispatcher dispatcher) throws Exception
   {
      final RuntimeViewsheet rvs =
         this.engine.getViewsheet(vsId, principal);
      final Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(vs == null || box.isEmpty()) {
         return null;
      }

      if(event.objectNames().length == 1 && event.objectNames()[0] != null) {
         removeObject(vsId, event.objectNames()[0], linkUri, principal, dispatcher);
         return null;
      }

      box.get().lockWrite();

      try {
         boolean getGrayedOutFields = false;
         List<VSAssembly> assemblies = new ArrayList<>();

         for(String objectName : event.objectNames()) {
            final VSAssembly assembly = (VSAssembly) vs.getAssembly(objectName);

            if(assembly == null) {
               continue;
            }

            assemblies.add(assembly);

            if(assembly instanceof CurrentSelectionVSAssembly ||
               assembly instanceof GroupContainerVSAssembly)
            {
               final ContainerVSAssembly container = (ContainerVSAssembly) assembly;

               for(final String childName : container.getAssemblies()) {
                  final VSAssembly child = (VSAssembly) vs.getAssembly(childName);

                  if(child != null) {
                     assemblies.add(child);
                  }
               }
            }
            else if(assembly instanceof TableVSAssembly || assembly instanceof ChartVSAssembly ||
               assembly instanceof SelectionVSAssembly || assembly instanceof ListInputVSAssembly)
            {
               getGrayedOutFields = true;
            }
         }

         this.coreLifecycleService.removeVSAssemblies(rvs, linkUri, dispatcher, false, true, true,
                                                      assemblies.toArray(new VSAssembly[0]));

         if(getGrayedOutFields) {
            assemblyHandler.getGrayedOutFields(rvs, dispatcher);
         }
      }
      finally {
         box.get().unlockWrite();
      }

      final VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      final PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void removeObject(@ClusterProxyKey String vsId, String objectName, String linkUri, Principal principal,
                            CommandDispatcher dispatcher) throws Exception
   {
      final RuntimeViewsheet rvs =
         this.engine.getViewsheet(vsId, principal);
      final Viewsheet vs = rvs.getViewsheet();
      final VSAssembly assembly = (VSAssembly) vs.getAssembly(objectName);

      if(assembly == null) {
         return null;
      }

      // First remove assembly
      coreLifecycleService.removeVSAssembly(rvs, linkUri, assembly, dispatcher, false, true);

      // Next if the assembly is a Selection or Group Container remove its children
      if(assembly instanceof CurrentSelectionVSAssembly ||
         assembly instanceof GroupContainerVSAssembly)
      {
         final ContainerVSAssembly container = (ContainerVSAssembly) assembly;

         for(final String childName : container.getAssemblies()) {
            final VSAssembly child = (VSAssembly) vs.getAssembly(childName);

            if(child != null) {
               coreLifecycleService.removeVSAssembly(rvs, linkUri, child, dispatcher, false, true);
            }
         }
      }

      if(assembly instanceof TableVSAssembly || assembly instanceof ChartVSAssembly ||
         assembly instanceof SelectionVSAssembly ||
         assembly instanceof ListInputVSAssembly)
      {
         assemblyHandler.getGrayedOutFields(rvs, dispatcher);
      }

      final VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      final PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ComposerObjectController.DependentAssemblies checkAssemblyInUse(@ClusterProxyKey String runtimeId,
                                                                          String[] objectNames,
                                                                          Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = this.engine.getViewsheet(runtimeId, principal);
      final Viewsheet vs = rvs.getViewsheet();
      Map<String, String> dependentAssembliesMap = new HashMap<>();

      for(String objectName : objectNames) {
         Assembly assembly = vs.getAssembly(objectName);
         String dependingObjects = null;

         if(assembly instanceof GroupContainerVSAssembly) {
            GroupContainerVSAssembly group = (GroupContainerVSAssembly) assembly;

            for(String child : group.getAssemblies()) {
               dependingObjects = getDependingObjects(vs, vs.getAssembly(child),
                                                      objectNames);
            }
         }
         else {
            dependingObjects = getDependingObjects(vs, assembly, objectNames);
         }

         if(dependingObjects != null) {
            dependentAssembliesMap.put(objectName, dependingObjects);
         }
      }

      return new ComposerObjectController.DependentAssemblies(dependentAssembliesMap);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void changeZIndex(@ClusterProxyKey String vsId, ChangeVSObjectLayerEvent event, Principal principal,
                            CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = (VSAssembly) viewsheet.getAssembly(event.getName());
      VSAssembly switchAssembly = (VSAssembly) viewsheet.getAssembly(event.getSwitchWithObject());

      if(switchAssembly != null && assembly != null) {
         final int zIndex = assembly.getZIndex();
         assembly.setZIndex(switchAssembly.getZIndex());
         switchAssembly.setZIndex(zIndex);
      }
      else if(assembly != null) {
         assembly.setZIndex(event.getzIndex());
      }

      this.vsCompositionService.shrinkZIndex(viewsheet, dispatcher);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void changeTitle(@ClusterProxyKey String vsId, ChangeVSObjectTextEvent event, Principal principal,
                           CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      TitledVSAssembly assembly = (TitledVSAssembly) viewsheet.getAssembly(event.getName());
      VSAssemblyInfo assemblyInfo = assembly != null
         ? ((VSAssembly) assembly).getVSAssemblyInfo() : null;
      TitledVSAssemblyInfo titledInfo = (TitledVSAssemblyInfo) assemblyInfo;

      // for a adhoc filter (range slider), change title without commit, then drag the slider
      // to clear the range. it will cause the range slider to be removed AND the title
      // changed to be committed at the same time, and cause the assembly not found. (50559)
      if(assemblyInfo == null) {
         return null;
      }

      // the plain text is not shown while a rich title is stored, so the browser gets the
      // title back
      if(assemblyInfo instanceof RichTitleAssemblyInfo richInfo && richInfo.getRichTitle() != null) {
         this.coreLifecycleService.refreshVSAssembly(rvs, (VSAssembly) assembly, dispatcher);
         return null;
      }

      String oldTitle = assembly.getTitleValue();
      assembly.setTitleValue(event.getText());

      if(WizardRecommenderUtil.isTempAssembly(((VSAssembly) assembly).getName())) {
         VSTemporaryInfo vsTemporaryInfo = rvs.getVSTemporaryInfo();
         vsTemporaryInfo.setDescription(event.getText());
      }

      // clear out message format (51057)
      VSCompositeFormat titleFmt = assemblyInfo.getFormatInfo().getFormat(TITLEPATH);

      if(titleFmt != null) {
         titleFmt.getUserDefinedFormat().setFormatValue(null);
      }

      // force to set title visible to true when edit title in viewsheet wizard.
      if(((VSAssembly) assembly).isWizardTemporary()) {
         titledInfo.setTitleVisibleValue(true);
      }

      if(assembly instanceof SelectionListVSAssembly ||
         assembly instanceof SelectionTreeVSAssembly)
      {
         ChangeVSSelectionTitleCommand command =
            new ChangeVSSelectionTitleCommand(oldTitle, event.getText());
         dispatcher.sendCommand(command);
      }
      else {
         TableDataPath titlepath = new TableDataPath(-1, TableDataPath.TITLE);
         FormatInfo fmtInfo = assemblyInfo.getFormatInfo();
         VSCompositeFormat titleFormat = fmtInfo.getFormat(titlepath, false);

         // if format is defined for title, need to apply format to the new value
         if(titleFormat.getFormat() != null) {
            this.coreLifecycleService.refreshVSAssembly(rvs, (VSAssembly) assembly, dispatcher);
         }
      }

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void changeRichTitle(@ClusterProxyKey String vsId, ChangeRichTitleEvent event,
                               Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = viewsheet.getAssembly(event.getName());

      RichTitleAssemblyInfo info = RichTitleAssemblyInfo.of(assembly);

      TitledVSAssemblyInfo titled = info instanceof TitledVSAssemblyInfo t ? t : null;
      TextVSAssemblyInfo card = info instanceof TextVSAssemblyInfo t ? t : null;

      if(titled == null && card == null || !info.getRichTitleContext().modern) {
         return null;
      }

      TextVSAssemblyInfo cardBefore = KpiCardService.beforeEdit(assembly);

      // only a chart has legends and a plot
      ChartVSAssemblyInfo chart = info instanceof ChartVSAssemblyInfo c ? c : null;

      RichTitle stored = info.getRichTitle();
      RichTitleDraft draft = event.getDraft();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

      if(event.isToPlain()) {
         // a card has no plain title
         if(stored == null || titled == null) {
            return null;
         }

         VSCompositeFormat titleFormat = info.getRichTitleFormat();
         // the dialog's unsaved draft wins over the stored title
         String plain = draft == null ? RichTitleText.plainValue(stored, titleFormat) :
            RichTitleEvaluation.plainValue(box, assembly, RichTitleDrafts.toRichTitle(draft),
                                           titleFormat);
         titled.setTitleValue(plain);
         info.setRichTitle(null);
         RichTitleLocalization.prune(info.getViewsheet(), info.getName(), null);
      }
      else if(draft == null) {
         return null;
      }
      else {
         // read first: the plot draws the old title and legends
         List<RichTitleLegendRef> colorLegends = chart != null && event.isHideColorLegend() ?
            RichTitleDialogService.colorLegendRefs(box, assembly.getAbsoluteName(), chart) :
            List.of();
         info.setRichTitle(RichTitleDrafts.toRichTitle(draft));
         RichTitleLocalization.prune(info.getViewsheet(), info.getName(), info.getRichTitle());

         if(stored != null) {
            info.getRichTitle().takeOverrides(stored);
         }
         else if(titled != null) {
            titled.setUserTitleHeight(false);
            titled.setTitleHeightValue(titled.getLegacyTitleHeight());
         }

         if(card != null) {
            KpiCardLayouts.readBack(card.getKpiCard(), info.getRichTitle());
            KpiCardService.afterEdit(assembly, cardBefore);
         }

         if(chart != null && event.isHideColorLegend()) {
            VSChartLegendsVisibilityService.hideColorLegends(chart, colorLegends);
         }

         if(chart != null && info.getRichTitle().hasKey()) {
            RichTitleLegendSymbols.apply(chart, event.getLegendSymbols());
         }
      }

      // the cached plot was drawn with the old title and legends
      if(box != null && chart != null) {
         box.clearGraph(assembly.getAbsoluteName());
      }

      // the new values have no runtime value until run, nor the runs a match
      Map<DynamicValue, String> failures = new IdentityHashMap<>();
      RichTitleEvaluation.evaluate(box, assembly, info.getTitleDynamicValues(),
                                   info.getRichTitle(), failures);

      if(box != null && info.getRichTitle() != null) {
         runTitleScript(box, assembly, info.getRichTitle(), dispatcher);
      }

      // fetch again when a value fails (it fails the plot only in a fetch) or a failed fetch
      // left no data; a working chart keeps its cached data. A title of the view values never
      // fails the data
      if(box != null && info.isTitleEvaluatedWithData() && (!failures.isEmpty() ||
         box.getData(assembly.getAbsoluteName(), false, DataMap.NORMAL) == null))
      {
         // a script that reads the graph had a plot drawn from the cached data
         box.clearGraph(assembly.getAbsoluteName());
         box.resetDataMap(assembly.getAbsoluteName());
      }

      coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void changeChartFooter(@ClusterProxyKey String vsId, ChangeChartFooterEvent event,
                                 Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      VSAssembly assembly = rvs.getViewsheet().getAssembly(event.getName());

      if(!(RichTitleAssemblyInfo.of(assembly) instanceof ChartVSAssemblyInfo info) ||
         !info.getRichTitleContext().modern)
      {
         return null;
      }

      RichTitle footer = RichTitleDrafts.toFooter(event.getDraft());

      if(footer == null && info.getFooter() == null) {
         return null;
      }

      info.setFooter(footer);
      RichTitleLocalization.pruneFooter(info.getViewsheet(), info.getName(), footer);
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

      // the cached plot was drawn with the old footer's height
      if(box != null) {
         box.clearGraph(assembly.getAbsoluteName());
      }

      // the new values have no runtime value until run, nor the runs a match
      RichTitleEvaluation.evaluate(box, assembly, info.getFooterDynamicValues(), footer);
      coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
      return null;
   }

   // the assembly's script writes to the new title before it is sent
   private void runTitleScript(ViewsheetSandbox box, VSAssembly assembly, RichTitle title,
                               CommandDispatcher dispatcher)
      throws Exception
   {
      try {
         box.executeScript(assembly);
      }
      catch(ScriptException ex) {
         // what it wrote before the error is kept
         VSEventUtil.tolerateScriptError(ex);
         // reported as when a property of the assembly is edited
         coreLifecycleService.sendMessage(
            Catalog.getCatalog().getString("Script failed") + ex.getMessage(),
            MessageCommand.Type.ERROR, dispatcher);
      }

      if(title.hasOverrides()) {
         box.updateRichTitlePresence(assembly, title);
      }
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void changeLockState(@ClusterProxyKey String vsId, LockVSObjectEvent event,
                               Principal principal, CommandDispatcher dispatcher) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly assembly = (VSAssembly)viewsheet.getAssembly(event.getName());

      assert assembly != null;

      if(assembly instanceof ImageVSAssembly) {
         ((ImageVSAssembly) assembly).setLocked(event.isLocked());
      }
      else if(assembly instanceof ShapeVSAssembly) {
         ((ShapeVSAssembly) assembly).setLocked(event.isLocked());
      }

      this.coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);

      VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);

      return null;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   @ClusterWriteMethod
   public Void moveFromContainer(@ClusterProxyKey String runtimeId, MoveVSObjectEvent event, Principal principal,
                                 CommandDispatcher dispatcher, String linkUri) throws Exception
   {
      final RuntimeViewsheet rvs = engine.getViewsheet(runtimeId, principal);
      final Viewsheet viewsheet = rvs.getViewsheet();
      final String name = event.getName();
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return null;
      }

      box.get().lockWrite();

      try {
         final VSAssembly assembly = viewsheet.getAssembly(name);
         final Point position = new Point(event.getxOffset(), event.getyOffset());
         final ContainerVSAssembly container = (ContainerVSAssembly) assembly.getContainer();

         if(container == null) {
            return null;
         }

         //check if moved inside group or selection container
         if(!(container instanceof TabVSAssembly)) {
            final ContainerVSAssemblyInfo containerInfo =
               (ContainerVSAssemblyInfo) container.getVSAssemblyInfo();
            final Point containerPosition = vsObjectService.getPosition(containerInfo);
            final Dimension containerSize = vsObjectService.getSize(containerInfo);
            final Rectangle containerBounds = new Rectangle(containerPosition, containerSize);

            if(containerBounds.contains(position)) {
               //if moved inside group then move object to new position
               if(container instanceof GroupContainerVSAssembly) {
                  moveObject(runtimeId, event, principal, dispatcher, linkUri);
               }
               else {
                  //if moved inside selection container then refresh object to reset position
                  RefreshVSObjectCommand refresh = new RefreshVSObjectCommand();
                  refresh.setInfo(objectModelService.createModel(assembly, rvs));
                  dispatcher.sendCommand(container.getAbsoluteName(), refresh);
               }

               return null;
            }
         }

         //remove assembly from container and move to new location
         container.removeAssembly(name);
         moveObject(runtimeId, event, principal, dispatcher, linkUri);

         if(container instanceof CurrentSelectionVSAssembly) {
            assembly.initDefaultFormat();
         }

         //Bug #15998 should refresh the moved assembly
         RefreshVSObjectCommand refreshMovedAssembly = new RefreshVSObjectCommand();
         refreshMovedAssembly.setInfo(objectModelService.createModel(assembly, rvs));
         dispatcher.sendCommand(refreshMovedAssembly);

         if(container instanceof TabVSAssembly || container instanceof GroupContainerVSAssembly) {
            //if only 1 assembly left in container, remove container and refresh last assembly
            if(container.getAssemblies().length == 1) {
               String lastAssemblyName = container.getAssemblies()[0];
               VSAssembly lastAssembly = viewsheet.getAssembly(lastAssemblyName);
               coreLifecycleService.removeVSAssembly(rvs, linkUri, container, dispatcher, false, true);

               // If the last assembly is a group container, refresh it's children to fix visibility
               if(lastAssembly instanceof GroupContainerVSAssembly) {
                  VSAssembly childAssembly = null;

                  for(String childName : ((GroupContainerVSAssembly) lastAssembly).getAssemblies()) {
                     childAssembly = viewsheet.getAssembly(childName);
                     RefreshVSObjectCommand refreshChild = new RefreshVSObjectCommand();
                     refreshChild.setInfo(objectModelService.createModel(childAssembly, rvs));
                     dispatcher.sendCommand(refreshChild);
                  }
               }

               VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
               PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
               dispatcher.sendCommand(treeCommand);
               return null;
            }
            //if tab assembly with more children, set new selected tab and refresh vs
            else if(container instanceof TabVSAssembly) {
               ((TabVSAssemblyInfo) container.getVSAssemblyInfo())
                  .setSelectedValue(container.getAssemblies()[0]);
               coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                            VSAssembly.VIEW_CHANGED, dispatcher);
               return null;
            }
            else if(container instanceof GroupContainerVSAssembly) {
               ((GroupContainerVSAssembly) container).updateGridSize();
            }
         }
         else if(container instanceof CurrentSelectionVSAssembly &&
            ((CurrentSelectionVSAssembly) container).getShowCurrentSelectionValue()) {
            ((CurrentSelectionVSAssembly) container).updateOutSelection();
         }

         // refresh container so it has correct children
         RefreshVSObjectCommand refresh = new RefreshVSObjectCommand();
         refresh.setInfo(objectModelService.createModel(container, rvs));
         dispatcher.sendCommand(refresh);
         dispatcher.flush();
      }
      finally {
         box.get().unlockWrite();
      }

      return null;
   }

   /**
    * Get the depending objects. From GetDependingVSAssemblyEvent.java
    */
   private String getDependingObjects(Viewsheet vs, Assembly assembly,
                                      String[] deleteNames)
   {
      boolean isSelectionTree = assembly instanceof SelectionTreeVSAssembly;

      if(!(assembly instanceof InputVSAssembly || isSelectionTree)) {
         return null;
      }

      HashSet<String> set = new HashSet<>();
      String name = assembly.getAssemblyEntry().getAbsoluteName();
      AssemblyRef[] refs = vs.getDependings(assembly.getAssemblyEntry(), true);
      AssemblyRef[] vrefs = vs.getViewDependings(
         assembly.getAssemblyEntry(), true);

      if(!isSelectionTree) {
         set.addAll(getRefNames(vs, refs, name, deleteNames));
      }

      set.addAll(getRefNames(vs, vrefs, name, deleteNames));

      if(!set.isEmpty()) {
         StringBuilder builder = new StringBuilder();

         set.forEach(dependentName -> {
            if(builder.length() != 0) {
               builder.append(", ");
            }

            builder.append(dependentName);
         });

         return builder.toString();
      }

      return null;
   }

   /**
    * Get the AssemblyRef names. From GetDependingVSAssemblyEvent.java
    */
   private ArrayList<String> getRefNames(Viewsheet vs, AssemblyRef[] refs,
                                         String self, String[] deleteNames) {
      ArrayList<String> names = new ArrayList<>();
      String name;

      for(AssemblyRef ref : refs) {
         name = ref.getEntry().getAbsoluteName();

         if(name != null && !name.equals(self) && !inDelete(deleteNames, name) &&
            !isChildAssembly(vs, name, self))
         {
            if(name.endsWith("_O")) {
               name = VSUtil.stripOuter(name);
            }

            names.add(name);
         }
      }

      return names;
   }

   /**
    * Check if the name is part of the deleted objects.
    */
   private boolean inDelete(String[] deletedNames, String name) {
      for(String deletedName : deletedNames) {
         if(name.equals(deletedName)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check whether current assembly is in a container assembly.
    */
   private boolean isChildAssembly(Viewsheet vs, String name, String self) {
      Assembly assembly = vs.getAssembly(name);

      if(!(assembly instanceof ContainerVSAssembly)) {
         return false;
      }

      ContainerVSAssembly container = (ContainerVSAssembly) assembly;
      boolean child = false;

      for(String childName : container.getAssemblies()) {
         if(childName.equals(self)) {
            child = true;
            break;
         }
      }

      if(!child) {
         return false;
      }

      if(container instanceof GroupContainerVSAssembly) {
         return true;
      }

      // one at a time for tab
      if(container instanceof TabVSAssembly) {
         // if tab only have 2 elements, after this element removed,
         // the tab will be removed, so no need to check it
         return container.getAssemblies().length <= 2;
      }

      return false;
   }

   /**
    * Get the upperLeft point of a list of assemblies.
    * @return the upperLeft position.
    */
   private Point getUpperLeftPosition(List<Assembly> assemblies) {
      Point upperLeft = null;

      if(assemblies != null) {
         for(int i = 0; i < assemblies.size(); i++) {
            Assembly assembly = assemblies.get(i);

            if(assembly instanceof VSAssembly) {
               VSAssemblyInfo info = ((VSAssembly) assembly).getVSAssemblyInfo();
               Point pos = info.getPixelOffset();
               Dimension size = info.getPixelSize();

               if(upperLeft == null) {
                  upperLeft = (Point) pos.clone();
               }
               else {
                  upperLeft.x = Math.min(upperLeft.x, pos.x);
                  upperLeft.y = Math.min(upperLeft.y, pos.y);
               }
            }
         }
      }

      if(upperLeft == null) {
         upperLeft = new Point(0, 0);
      }

      return upperLeft;
   }

   /**
    * Upload image from the source viewsheet to target viewsheet.
    */
   private void uploadImg(ImageVSAssembly image, Viewsheet vs, Viewsheet srcvs) {
      String img = image.getImage();

      if(img != null && img.startsWith(ImageVSAssemblyInfo.UPLOADED_IMAGE)) {
         img = img.substring(ImageVSAssemblyInfo.UPLOADED_IMAGE.length());
         byte[] buf = srcvs.getUploadedImageBytes(img);

         // the uploaded image may have been deleted, don't copy a missing image
         if(buf != null) {
            vs.addUploadedImage(img, buf);
         }
      }
   }

   private void pasteAssemblies(String vsId, CopyVSObjectsEvent event, Principal principal,
                                CommandDispatcher dispatcher, List<Assembly> assemblies) throws Exception
   {
      RuntimeViewsheet rvs = engine.getViewsheet(vsId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      int dx = event.getxOffset();
      int dy = event.getyOffset();
      Point upperLeft = getUpperLeftPosition(assemblies);
      Point moveOffset = null;

      if(event.isRelative() && !assemblies.isEmpty()) {
         Point opos = assemblies.get(0).getInfo().getPixelOffset();
         moveOffset = new Point(dx - opos.x, dy - opos.y);
      }

      for(int i = 0; i < assemblies.size(); ) {
         Assembly assembly = assemblies.get(i);
         i += pasteAssembly(assemblies, viewsheet, dx, dy, moveOffset, i, assembly);
      }

      for(int i = 0; i < assemblies.size(); i++) {
         Assembly vsAssembly = assemblies.get(i);
         this.coreLifecycleService.addDeleteVSObject(rvs, (VSAssembly) vsAssembly, dispatcher);
         this.coreLifecycleService.refreshVSAssembly(rvs, (VSAssembly) vsAssembly, dispatcher);
         this.coreLifecycleService.loadTableLens(rvs, vsAssembly.getAbsoluteName(), null,
                                                 dispatcher);
      }

      VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);
   }

   private int pasteAssembly(List<Assembly> assemblies, Viewsheet viewsheet, int dx, int dy,
                             Point moveOffset, int i, Assembly assembly)
   {
      int n = 1;

      if(assembly instanceof VSAssembly) {
         VSAssembly vsAssembly = (VSAssembly) assembly.clone();
         Point position = new Point(dx, dy);

         if(vsAssembly.getAssemblyType() == Viewsheet.IMAGE_ASSET) {
            ImageVSAssembly image = (ImageVSAssembly) vsAssembly;
            uploadImg(image, viewsheet, vsAssembly.getViewsheet());
         }

         if(vsAssembly.getContainer() != null &&
            assemblies.stream().anyMatch(a -> a.getName().equals(vsAssembly.getContainer().getName()))) {
            return n;
         }

         if(moveOffset != null) {
            Point opos = vsAssembly.getVSAssemblyInfo().getPixelOffset();
            position = new Point(opos.x + moveOffset.x, opos.y + moveOffset.y);
         }

         String name = AssetUtil.getNextName(viewsheet, vsAssembly.getAssemblyType());
         vsAssembly.getVSAssemblyInfo().setName(name);
         vsAssembly.getVSAssemblyInfo().setPixelOffset(position);
         viewsheet.addAssembly(vsAssembly);
         assemblies.set(i, vsAssembly);

         n += pastChildren(assemblies, viewsheet, moveOffset != null ? moveOffset.x : dx,
                           moveOffset != null ? moveOffset.y : dy, i, vsAssembly);
      }

      return n;
   }

   private static int pastChildren(List<Assembly> assemblies, Viewsheet viewsheet, int dx, int dy,
                                   int i, VSAssembly vsAssembly)
   {
      if(vsAssembly instanceof ContainerVSAssembly) {
         ContainerVSAssembly container = (ContainerVSAssembly) vsAssembly;
         String[] children = container.getAbsoluteAssemblies();
         String[] newChildren = new String[children.length];
         int selected = -1;
         int nested = 0;

         for(int j = 0; j < children.length; j++) {
            VSAssembly childAssembly = (VSAssembly) assemblies.get(i + j + nested + 1).clone();

            if(container instanceof TabVSAssembly &&
               ((TabVSAssembly) container).getSelectedValue()
                  .equals(childAssembly.getAbsoluteName()))
            {
               selected = j;
            }

            String newName = AssetUtil.getNextName(viewsheet, childAssembly.getAssemblyType());
            childAssembly.getVSAssemblyInfo().setName(newName);
            childAssembly.getPixelOffset().translate(dx, dy);
            viewsheet.addAssembly(childAssembly);
            newChildren[j] = childAssembly.getAbsoluteName();
            assemblies.set(i + j + nested + 1, childAssembly);

            int n = pastChildren(assemblies, viewsheet, dx, dy, i + j + nested + 1, childAssembly);
            nested += n;
         }

         container.setAssemblies(newChildren);

         if(container instanceof TabVSAssembly) {
            ((TabVSAssembly) container).setSelectedValue(newChildren[selected]);
         }

         return children.length + nested;
      }

      return 0;
   }


   private void move(Viewsheet viewsheet, Point position, VSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Point originalPosition = info.getLayoutPosition() != null ?
         info.getLayoutPosition() : viewsheet.getPixelPosition(info);
      ContainerVSAssembly container = (ContainerVSAssembly) assembly.getContainer();

      if(assembly instanceof AbstractContainerVSAssembly ||
         // if an assembly inside a container is moved, just move the position within
         // the container instead of the entire container. this allows a user to
         // adjust component position within a container without first ungroup, move,
         // and then group again.
         container != null && !(container instanceof GroupContainerVSAssembly))
      {
         int xchange = position.x - originalPosition.x;
         int ychange = position.y - originalPosition.y;
         boolean moveParent= container != null && !(container instanceof GroupContainerVSAssembly);


         TabVSAssembly bottomTab = null;

         if(container instanceof TabVSAssembly) {
            bottomTab = (TabVSAssembly) container;
         }
         else if(assembly instanceof TabVSAssembly) {
            bottomTab = (TabVSAssembly) assembly;
         }

         if(bottomTab != null) {
            ychange = clampYChangeForBottomTabs(viewsheet, bottomTab, ychange);
         }

         if(container instanceof TabVSAssembly) {
            ContainerVSAssemblyInfo containerInfo =
               (ContainerVSAssemblyInfo) container.getVSAssemblyInfo();

            if(containerInfo.getLayoutPosition() != null) {
               containerInfo.getLayoutPosition().translate(xchange, ychange);
            }

            Point containerPos = containerInfo.getPixelOffset();

            if(containerPos != null) {
               containerPos.translate(xchange, ychange);
            }
         }
         else if(!moveParent) {
            Point clampedPos = new Point(
               originalPosition.x + xchange, originalPosition.y + ychange);

            if(info.getLayoutPosition() != null) {
               info.setLayoutPosition(clampedPos);
            }

            info.setPixelOffset(clampedPos);
         }

         moveContainer(viewsheet, moveParent ? container : (ContainerVSAssembly) assembly,
                       xchange, ychange);
      }
      else {
         if(info.getLayoutPosition() != null) {
            info.setLayoutPosition(position);
         }

         info.setPixelOffset(position);
      }
   }

   private int clampYChangeForBottomTabs(Viewsheet viewsheet, TabVSAssembly tab,
                                         int ychange)
   {
      if(ychange >= 0) {
         return ychange;
      }

      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();

      if(!tabInfo.getBottomTabsValue()) {
         return ychange;
      }

      String[] children = tab.getAssemblies();

      if(children == null || children.length == 0) {
         return ychange;
      }

      int minChildY = Integer.MAX_VALUE;

      for(String childName : children) {
         VSAssembly child = viewsheet.getAssembly(childName);

         if(child == null) {
            continue;
         }

         VSAssemblyInfo childInfo = child.getVSAssemblyInfo();
         Point childPos = childInfo.getLayoutPosition() != null
            ? childInfo.getLayoutPosition()
            : childInfo.getPixelOffset();

         if(childPos != null) {
            minChildY = Math.min(minChildY, childPos.y);
         }
      }

      if(minChildY == Integer.MAX_VALUE) {
         return ychange;
      }

      // minChildY + ychange >= 0  →  ychange >= -minChildY
      return Math.max(ychange, -minChildY);
   }

   private void moveContainer(Viewsheet viewsheet, ContainerVSAssembly container,
                              int xchange, int ychange)
   {
      String[] children = container.getAssemblies();

      for(String child : children) {
         VSAssembly childAssembly = viewsheet.getAssembly(child);

         if(childAssembly == null) {
            continue;
         }

         VSAssemblyInfo childInfo = childAssembly.getVSAssemblyInfo();

         if(childInfo.getLayoutPosition() != null) {
            childInfo.getLayoutPosition().translate(xchange, ychange);
         }

         Point childPos = childInfo.getPixelOffset();

         if(childPos != null) {
            childPos.translate(xchange, ychange);
         }

         if(childAssembly instanceof ContainerVSAssembly) {
            moveContainer(viewsheet, (ContainerVSAssembly) childAssembly, xchange, ychange);
         }
      }
   }




   private static void addChildren(Viewsheet viewsheet, List<Assembly> assemblies, VSAssembly vsAssembly) {
      if(vsAssembly instanceof ContainerVSAssembly) {
         ContainerVSAssembly container = (ContainerVSAssembly) vsAssembly;
         String[] names = container.getAbsoluteAssemblies();

         Arrays.stream(names).forEach((name) -> {
            Assembly child = viewsheet.getAssembly(name);
            assemblies.add(child);

            addChildren(viewsheet, assemblies, (VSAssembly) child);
         });
      }
   }


   private void updateContainerChildrenYChange(AbstractContainerVSAssembly containerVSAssembly, Viewsheet viewsheet,
                                               int ychange)
   {
      String[] assemblies = containerVSAssembly.getAssemblies();

      if(assemblies == null) {
         return;
      }

      for(String child : assemblies) {
         Assembly childAssembly = viewsheet.getAssembly(child);

         if(childAssembly == null) {
            continue;
         }

         VSAssemblyInfo childInfo = ((VSAssembly) childAssembly).getVSAssemblyInfo();

         if(childInfo.getLayoutPosition() != null) {
            childInfo.getLayoutPosition().translate(0, ychange);
         }

         Point childPos = childInfo.getPixelOffset();

         if(childPos != null) {
            childPos.translate(0, ychange);
         }

         if(childAssembly instanceof GroupContainerVSAssembly) {
            this.updateContainerChildrenYChange((GroupContainerVSAssembly) childAssembly, viewsheet, ychange);
         }
      }
   }

   /**
    * Add new embedded viewsheet in composer.
    */
   private void addEmbeddedViewsheet(AssetEntry entry, RuntimeViewsheet rvs, Point position,
                                    Principal principal, CommandDispatcher dispatcher,
                                    String linkUri)
      throws Exception
   {
      Viewsheet viewsheet = rvs.getViewsheet();

      assert entry.isViewsheet() && !entry.isVSSnapshot();

      AssetRepository engine = this.engine.getAssetRepository();
      Viewsheet assembly = (Viewsheet)
         engine.getSheet(entry, principal, true, AssetContent.ALL);
      VSEventUtil.syncEmbeddedTableVSAssembly(assembly);
      String name = AssetUtil.getNextName(viewsheet, assembly.getAssemblyType());
      assembly = assembly.createVSAssembly(name);
      assembly.getVSAssemblyInfo().setPixelOffset(position);
      assembly.setEntry(entry);
      assembly.initDefaultFormat();
      viewsheet.addAssembly(assembly);
      // compute the embedded viewsheet's pixel size from its child assemblies.
      // addAssembly sets the parent (isEmbedded=true) but doesn't trigger layout,
      // so info.getPixelSize() stays null and the model falls back to (100, 20).
      assembly.layout();

      rvs.initViewsheet(assembly, false);

      coreLifecycleService.refreshEmbeddedViewsheet(rvs, linkUri, dispatcher);
      coreLifecycleService.addDeleteVSObject(rvs, assembly, dispatcher);
      coreLifecycleService.initTable(rvs, dispatcher, linkUri, assembly.getAssemblies(true, false));
      coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
      vsCompositionService.shrinkZIndex(assembly, dispatcher);

      VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
      PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
      dispatcher.sendCommand(treeCommand);
   }

   private final VSObjectTreeService vsObjectTreeService;
   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService engine;
   private final VSAssemblyInfoHandler assemblyHandler;
   private final VSObjectModelFactoryService objectModelService;
   private final VSObjectService vsObjectService;
   private final VSCompositionService vsCompositionService;
}
