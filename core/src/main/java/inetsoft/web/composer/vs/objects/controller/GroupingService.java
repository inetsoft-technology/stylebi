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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.viewsheet.command.RemoveVSObjectCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.viewsheet.service.VSCompositionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;

import java.awt.*;
import java.util.*;
import java.util.List;

import static inetsoft.uql.asset.internal.AssetUtil.defh;

/**
 * A service for grouping objects together into tab or selection container.
 */
@Controller
public class GroupingService {
   /**
    * Creates a new instance of <tt>GroupingService</tt>.
    *
    * @param coreLifecycleService service for general viewsheet actions.
    * @param vsCompositionService service that sends the updated z-indexes to the client.
    */
   @Autowired
   public GroupingService(CoreLifecycleService coreLifecycleService,
                          VSLayoutService vsLayoutService,
                          VSCompositionService vsCompositionService)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.vsLayoutService = vsLayoutService;
      this.vsCompositionService = vsCompositionService;
   }

   public void groupComponents(RuntimeViewsheet rvs, VSAssembly target, VSAssembly object,
                               boolean selection, String linkUri, CommandDispatcher dispatcher)
      throws Exception
   {
      groupComponents(rvs, target, object, selection, linkUri, dispatcher, false);
   }

   public void groupComponents(RuntimeViewsheet rvs, VSAssembly target, VSAssembly object,
                               boolean selection, String linkUri, CommandDispatcher dispatcher,
                               boolean adhocFilter)
      throws Exception
   {
      Viewsheet viewsheet = rvs.getViewsheet();
      VSAssembly objectContainer = object != null ? object.getContainer(): null;
      VSAssembly targetContainer = target != null ? target.getContainer(): null;

      if(selection) {
         assert target instanceof CurrentSelectionVSAssembly
            || targetContainer instanceof CurrentSelectionVSAssembly;

         boolean ovisible = target.isVisible();
         AbstractContainerVSAssembly container = adhocFilter || targetContainer == null ||
            (target instanceof CurrentSelectionVSAssembly && targetContainer instanceof TabVSAssembly) ?
            (AbstractContainerVSAssembly) target : (AbstractContainerVSAssembly) targetContainer;

         if(object instanceof CurrentSelectionVSAssembly) {
            AbstractContainerVSAssembly additions = (AbstractContainerVSAssembly) object;

            combineContainers(additions, container, viewsheet);

            RemoveVSObjectCommand command = new RemoveVSObjectCommand();
            command.setName(additions.getAbsoluteName());

            dispatcher.sendCommand(command);

            coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                         VSAssembly.VIEW_CHANGED, dispatcher);
         }
         else {
            if(target instanceof CurrentSelectionVSAssembly && object != null) {
               CurrentSelectionVSAssemblyInfo.setChildBorder(object.getVSAssemblyInfo());
            }

            RemoveVSObjectCommand command = new RemoveVSObjectCommand();
            command.setName(object.getAbsoluteName());

            // remove assembly from viewsheet pane, it will be part of new containers children
            if(objectContainer instanceof CurrentSelectionVSAssembly) {
               // If assembly is in selection container, send event to selection
               // container to remove child object
               dispatcher.sendCommand(container.getAbsoluteName(), command);
            }
            else if(object.isEmbedded()) {
               dispatcher.sendCommand(object.getViewsheet().getAbsoluteName(), command);
            }
            else {
               dispatcher.sendCommand(command);
            }

            String[] assemblies = container.getAssemblies();
            List<String> list = new ArrayList<>(Arrays.asList(assemblies));
            list.add(object.getName());
            container.setAssemblies(list.toArray(new String[list.size()]));
            // the container is the card now
            object.getVSAssemblyInfo().seedCardSurface(VizContext.of(object.getVSAssemblyInfo()));

            if(objectContainer instanceof CurrentSelectionVSAssembly) {
               ((CurrentSelectionVSAssembly) objectContainer)
                  .removeAssembly(object.getAbsoluteName());

               coreLifecycleService.execute(rvs, objectContainer.getAbsoluteName(), linkUri,
                                            VSAssembly.VIEW_CHANGED, dispatcher);
            }

            VSAssemblyInfo containerInfo = (VSAssemblyInfo) container.getInfo();
            VSAssemblyInfo objectInfo = (VSAssemblyInfo) object.getInfo();

            Point pos = containerInfo.getLayoutPosition() != null ?
               containerInfo.getLayoutPosition() : viewsheet.getPixelPosition(containerInfo);
            Dimension size = containerInfo.getLayoutSize() != null ?
               containerInfo.getLayoutSize() : viewsheet.getPixelSize(containerInfo);
            Dimension objSize = objectInfo.getLayoutSize() != null ?
               objectInfo.getLayoutSize() : viewsheet.getPixelSize(objectInfo);

            if(objectInfo instanceof SelectionBaseVSAssemblyInfo) {
               SelectionBaseVSAssemblyInfo sinfo = ((SelectionBaseVSAssemblyInfo) objectInfo);
               sinfo.setShowTypeValue(container instanceof CurrentSelectionVSAssembly
                  ? SelectionBaseVSAssemblyInfo.DROPDOWN_SHOW_TYPE : sinfo.getShowTypeValue());
               objSize.height = sinfo.getContainedListHeight();
            }

            Point objectPos = new Point(pos.x, pos.y + size.height);
            objectInfo.setPixelOffset(objectPos);

            if(objectInfo instanceof TimeSliderVSAssemblyInfo && ((TimeSliderVSAssemblyInfo) objectInfo).isHidden()) {
               objectInfo.setPixelSize(new Dimension(size.width,
                  ((TimeSliderVSAssemblyInfo) objectInfo).getTitleHeight()));
            }
            else if(objectInfo instanceof TimeSliderVSAssemblyInfo &&
               objectInfo.getVizMark() != null)
            {
               objSize.height = ((TimeSliderVSAssemblyInfo) objectInfo).getSliderBodyHeight();
               objectInfo.setPixelSize(new Dimension(size.width, objSize.height));
            }
            else {
               objectInfo.setPixelSize(new Dimension(size.width, objSize.height));
            }

            objectInfo.setZIndex(container.getZIndex());

            if(containerInfo.getLayoutSize() != null && objectInfo.getLayoutSize() == null) {
               objectInfo.setLayoutSize(new Dimension(size.width, objSize.height));
            }

            coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                         VSAssembly.VIEW_CHANGED, dispatcher);
         }

         // visibility of container changed in tab, need to refresh tab and its children. (62228)
         if(targetContainer instanceof TabVSAssembly && !ovisible && target.isVisible()) {
            coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), linkUri, dispatcher, false,
                                                  false, false, new ChangedAssemblyList());
         }
      }
      else {
         // set when a container (e.g. a group) moved into a tab got a new z-index
         boolean renumbered = false;

         if(target instanceof TabVSAssembly || targetContainer instanceof TabVSAssembly) {
            TabVSAssembly container = targetContainer == null ? (TabVSAssembly) target :
               (TabVSAssembly) targetContainer;

            if(object instanceof TabVSAssembly) {
               TabVSAssembly add = (TabVSAssembly) object;

               renumbered = combineContainers(add, container, viewsheet);

               String[] assemblies = container.getAssemblies();
               container.setSelectedValue(assemblies[assemblies.length - 1]);

               RemoveVSObjectCommand command = new RemoveVSObjectCommand();
               command.setName(add.getAbsoluteName());

               dispatcher.sendCommand(command);

               coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                            VSAssembly.VIEW_CHANGED, dispatcher);
            }
            else {
               String[] assemblies = container.getAssemblies();
               List<String> list = new ArrayList<>(Arrays.asList(assemblies));
               list.add(object.getAbsoluteName());
               container.setAssemblies(list.toArray(new String[list.size()]));
               container.setSelectedValue(object.getAbsoluteName());

               if(objectContainer instanceof TabVSAssembly) {
                  ((TabVSAssembly) objectContainer).removeAssembly(object.getAbsoluteName());

                  coreLifecycleService.execute(rvs, objectContainer.getAbsoluteName(), linkUri,
                                               VSAssembly.VIEW_CHANGED, dispatcher);
               }

               VSAssemblyInfo info = (VSAssemblyInfo) container.getInfo();

               Point pos = info.getLayoutPosition() != null ?
                  info.getLayoutPosition() : viewsheet.getPixelPosition(info);
               Dimension size = info.getLayoutSize() != null ?
                  info.getLayoutSize() : viewsheet.getPixelSize(info);

               VSAssemblyInfo objectInfo = (VSAssemblyInfo) object.getInfo();

               Dimension objectSize = objectInfo.getLayoutSize() != null ?
                  objectInfo.getLayoutSize() : object.getPixelSize();

               int width = size.width > objectSize.width ? size.width: objectSize.width;

               Dimension updatedSize = new Dimension(width, size.height);

               info.setPixelSize(updatedSize);
               boolean bottomTabs = ((TabVSAssemblyInfo) info).getBottomTabsValue();
               int childHeight = TabVSAssemblyInfo.getBottomTabChildHeight(objectInfo, objectSize);
               int y = bottomTabs
                  ? pos.y - childHeight
                  : pos.y + size.height;
               Point objectPos = new Point(pos.x, y);
               object.setPixelOffset(objectPos);
               objectInfo.setZIndex(container.getZIndex());
               renumbered = renumberChildren(object);

               coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                            VSAssembly.VIEW_CHANGED, dispatcher);
            }
         }
         else if(object instanceof TabVSAssembly) {
            TabVSAssembly container = (TabVSAssembly) object;

            String[] assemblies = container.getAssemblies();
            List<String> list = new ArrayList<>(Arrays.asList(assemblies));
            list.add(target.getAbsoluteName());
            container.setAssemblies(list.toArray(new String[list.size()]));
            container.setSelectedValue(object.getAbsoluteName());

            VSAssemblyInfo info = (VSAssemblyInfo) container.getInfo();

            Point pos = info.getLayoutPosition() != null ?
               info.getLayoutPosition() : viewsheet.getPixelPosition(info);
            Dimension size = info.getLayoutSize() != null ?
               info.getLayoutSize() : viewsheet.getPixelSize(info);

            VSAssemblyInfo targetInfo = (VSAssemblyInfo) target.getInfo();

            Dimension targetSize = targetInfo.getLayoutSize() != null ?
               targetInfo.getLayoutSize() : target.getPixelSize();

            int width = size.width > targetSize.width ? size.width: targetSize.width;

            Dimension updatedSize = new Dimension(width, size.height);

            info.setPixelSize(updatedSize);
            boolean bottomTabs = ((TabVSAssemblyInfo) info).getBottomTabsValue();
            int childHeight = TabVSAssemblyInfo.getBottomTabChildHeight(targetInfo, targetSize);
            int targetY = bottomTabs
               ? pos.y - childHeight
               : pos.y + size.height;
            Point targetPos = new Point(pos.x, targetY);
            target.setPixelOffset(targetPos);
            targetInfo.setZIndex(container.getZIndex());
            renumbered = renumberChildren(target);

            coreLifecycleService.execute(rvs, container.getAbsoluteName(), linkUri,
                                         VSAssembly.VIEW_CHANGED, dispatcher);
         }
         else {
            VSAssemblyInfo info = (VSAssemblyInfo) target.getInfo();
            String tabName = AssetUtil.getNextName(viewsheet, AbstractSheet.TAB_ASSET);
            TabVSAssembly targetTab = new TabVSAssembly(viewsheet, tabName);
            VSAssemblyInfo targetTabInfo = (VSAssemblyInfo) targetTab.getInfo();
            targetTab.initDefaultFormat();
            viewsheet.addAssembly(targetTab);

            Point pos = info.getLayoutPosition() != null ?
               info.getLayoutPosition() : viewsheet.getPixelPosition(info);
            Dimension size = targetTabInfo.getLayoutSize() != null ?
               targetTabInfo.getLayoutSize() : viewsheet.getPixelSize(targetTabInfo);

            String[] tabs = {target.getAbsoluteName(), object.getAbsoluteName()};
            targetTab.setAssemblies(tabs);
            targetTab.setSelectedValue(tabs[1]);

            targetTab.setPixelOffset(pos);
            targetTab.initDefaultFormat();

            VSAssemblyInfo objectInfo = (VSAssemblyInfo) object.getInfo();
            VSAssemblyInfo targetInfo = (VSAssemblyInfo) target.getInfo();

            Dimension objectSize = objectInfo.getLayoutSize() != null ?
               objectInfo.getLayoutSize() : object.getPixelSize();

            Dimension targetSize = targetInfo.getLayoutSize() != null ?
               targetInfo.getLayoutSize() : target.getPixelSize();

            int width = objectSize.width > targetSize.width ?
               objectSize.width: targetSize.width;

            Dimension updatedSize = new Dimension(width, targetTab.getPixelSize().height);
            targetTab.setPixelSize(updatedSize);

            Point objectPos = new Point(pos.x, pos.y + size.height);
            objectInfo.setPixelOffset(objectPos);
            adjustTabZIndex(targetTabInfo, objectInfo, targetInfo);
            renumbered = renumberChildren(object) | renumberChildren(target);

            if(objectInfo.getLayoutPosition() != null) {
               objectInfo.setLayoutPosition(objectPos);
            }

            Point targetPos = new Point(pos.x, pos.y + size.height);
            targetInfo.setPixelOffset(targetPos);

            if(targetInfo.getLayoutPosition() != null) {
               targetInfo.setLayoutPosition(objectPos);
            }

            coreLifecycleService.addDeleteVSObject(rvs, targetTab, dispatcher);
            coreLifecycleService.execute(rvs, targetTab.getAbsoluteName(), linkUri,
                                         VSAssembly.VIEW_CHANGED, dispatcher);
         }

         if(renumbered) {
            vsCompositionService.addLayerCommand(viewsheet, dispatcher);
         }
      }

      vsLayoutService.updateVSLayouts(rvs);
   }

   /**
    * A container moved into a tab takes the tab's z-index, but its own children keep their old
    * values, which can now be below the container. The client paints every assembly as a flat
    * sibling with its own z-index, so the container would cover its children until the next
    * renumbering (Bug #81981). Renumber the children from the container's new z-index.
    *
    * @return true if the assembly is a container whose children were renumbered.
    */
   private static boolean renumberChildren(VSAssembly assembly) {
      if(!(assembly instanceof ContainerVSAssembly)) {
         return false;
      }

      ContainerVSAssembly container = (ContainerVSAssembly) assembly;
      container.calcChildZIndex(container.getZIndex());
      return true;
   }

   private void adjustTabZIndex(VSAssemblyInfo targetTabInfo,  VSAssemblyInfo objectInfo,
                                VSAssemblyInfo targetInfo)
   {
      int targetZIndex = targetInfo.getZIndex();
      int objectZIndex = objectInfo.getZIndex();
      int zIndex = targetZIndex > objectZIndex ? objectZIndex : targetZIndex;
      zIndex = zIndex <= 0 ? zIndex + 1 : zIndex;
      objectInfo.setZIndex(zIndex);
      targetInfo.setZIndex(zIndex);
      targetTabInfo.setZIndex(zIndex-1);
   }

   /**
    * Move the children of one container into another.
    *
    * @return true if a moved child is a container whose children were renumbered.
    */
   private boolean combineContainers(AbstractContainerVSAssembly object,
                                     AbstractContainerVSAssembly target, Viewsheet viewsheet)
   {
      boolean renumbered = false;
      String[] assemblies = target.getAssemblies();
      String[] addAssemblies = object.getAssemblies();

      List<String> targetAssemblies = new ArrayList<>(Arrays.asList(assemblies));
      List<String> objectAssemblies = new ArrayList<>(Arrays.asList(addAssemblies));

      VSAssemblyInfo objectInfo = (VSAssemblyInfo) object.getInfo();
      VSAssemblyInfo targetInfo = (VSAssemblyInfo) target.getInfo();

      Point pos = targetInfo.getLayoutPosition() != null ?
         targetInfo.getLayoutPosition() : viewsheet.getPixelPosition(targetInfo);
      Dimension size = targetInfo.getLayoutSize() != null ?
         targetInfo.getLayoutSize() : viewsheet.getPixelSize(targetInfo);


      Dimension objectSize = objectInfo.getLayoutSize() != null ?
         objectInfo.getLayoutSize() : object.getPixelSize();

      Dimension targetSize = targetInfo.getLayoutSize() != null ?
         targetInfo.getLayoutSize() : target.getPixelSize();

      int width = objectSize.width > targetSize.width ? objectSize.width: targetSize.width;

      Dimension updatedSize = new Dimension(width, defh);
      target.setPixelSize(updatedSize);

      boolean bottomTabs = targetInfo instanceof TabVSAssemblyInfo &&
         ((TabVSAssemblyInfo) targetInfo).getBottomTabsValue();

      for(String name: objectAssemblies) {
         VSAssembly assembly = (VSAssembly) viewsheet.getAssembly(name);

         VSAssemblyInfo info = (VSAssemblyInfo) assembly.getInfo();
         Dimension childSize = info.getLayoutSize() != null ?
            info.getLayoutSize() : assembly.getPixelSize();
         int childHeight = TabVSAssemblyInfo.getBottomTabChildHeight(info, childSize);
         int y = bottomTabs
            ? pos.y - childHeight
            : pos.y + size.height;
         Point objectPos = new Point(pos.x, y);
         info.setPixelOffset(objectPos);
         info.setZIndex(target.getZIndex());
         renumbered |= renumberChildren(assembly);

         targetAssemblies.add(name);
      }

      target.setAssemblies(targetAssemblies.toArray(new String[targetAssemblies.size()]));

      viewsheet.removeAssembly(object.getName());
      return renumbered;
   }

   private final CoreLifecycleService coreLifecycleService;
   private final VSLayoutService vsLayoutService;
   private final VSCompositionService vsCompositionService;
}
