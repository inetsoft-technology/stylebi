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
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.composer.vs.command.AddLayoutObjectCommand;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.composer.vs.objects.event.ChangeCardModeEvent;
import inetsoft.web.composer.vs.objects.event.ChangeVSObjectTextEvent;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.Optional;

@Service
@ClusterProxy
public class VSTextService {
   public VSTextService(
      VSObjectPropertyService vsObjectPropertyService,
      ViewsheetService viewsheetService,
      VSObjectModelFactoryService objectModelService,
      VSLayoutService vsLayoutService,
      CoreLifecycleService coreLifecycleService)
   {
      this.vsObjectPropertyService = vsObjectPropertyService;
      this.viewsheetService = viewsheetService;
      this.objectModelService = objectModelService;
      this.vsLayoutService = vsLayoutService;
      this.coreLifecycleService = coreLifecycleService;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void changeText(@ClusterProxyKey String runtimeId, ChangeVSObjectTextEvent event,
                          String linkUri, Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(
         runtimeId, principal);
      Viewsheet viewsheet = rvs.getViewsheet();
      TextVSAssembly assembly = (TextVSAssembly) viewsheet.getAssembly(event.getName());

      if(assembly == null) {
         return null;
      }

      TextVSAssemblyInfo assemblyInfo = (TextVSAssemblyInfo) Tool.clone(assembly.getVSAssemblyInfo());

      // the text would be the flattened card, and the binding would be lost
      if(assemblyInfo.isCard()) {
         coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
         return null;
      }

      assemblyInfo.setTextValue(event.getText());
      // should change to static text and clear binding
      assemblyInfo.setScalarBindingInfo(null);
      this.vsObjectPropertyService.editObjectProperty(
         rvs, assemblyInfo, event.getName(), event.getName(), linkUri, principal, dispatcher);
      return null;
   }

   /**
    * Turns a text into a KPI card or a card into plain text. A text that can't be turned is
    * only refreshed, so the browser shows what is stored. The author is told why when the menu
    * can't know it: the text only shows a parameter, or an expression as its words.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void changeCardMode(@ClusterProxyKey String runtimeId, ChangeCardModeEvent event,
                              String linkUri, Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);

      if(!(rvs.getViewsheet().getAssembly(event.getName()) instanceof TextVSAssembly assembly)) {
         return null;
      }

      TextVSAssemblyInfo info = (TextVSAssemblyInfo) Tool.clone(assembly.getVSAssemblyInfo());

      // an embedded dashboard is edited in its own window
      if(assembly.isEmbedded() || !KpiCardService.changeMode(info, event.isCard())) {
         String reason = !event.isCard() || assembly.isEmbedded() ? null :
            KpiCardService.isParameterText(info) ? "composer.vs.kpiCard.parameterText" :
            KpiCardService.isExpressionText(info) ? "composer.vs.kpiCard.expressionText" : null;

         if(reason != null) {
            coreLifecycleService.sendMessage(Catalog.getCatalog().getString(reason),
                                             MessageCommand.Type.ERROR, dispatcher);
         }

         coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);
         return null;
      }

      vsObjectPropertyService.editObjectProperty(
         rvs, info, event.getName(), event.getName(), linkUri, principal, dispatcher);
      return null;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Boolean changeText(@ClusterProxyKey String runtimeId, String focusedLayoutName,
                             int region, ChangeVSObjectTextEvent event, String linkUri,
                          Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(
         runtimeId, principal);
      RuntimeViewsheet parentRvs =
         viewsheetService.getViewsheet(rvs.getOriginalID(), principal);
      Viewsheet viewsheet = parentRvs.getViewsheet();
      PrintLayout layout = viewsheet.getLayoutInfo().getPrintLayout();

      Optional<VSAssemblyLayout> layoutOptional = vsLayoutService
         .findAssemblyLayout(layout, event.getName(), region);
      layoutOptional.ifPresent(l -> {
            TextVSAssemblyInfo textAssemblyInfo =
               (TextVSAssemblyInfo) ((VSEditableAssemblyLayout) l).getInfo();

            String text = event.getText();
            textAssemblyInfo.setTextValue(text);

            AddLayoutObjectCommand command = new AddLayoutObjectCommand();
            command.setObject(vsLayoutService.createObjectModel(parentRvs, l,
                                                                objectModelService));
            command.setRegion(region);
            dispatcher.sendCommand(command);
            vsLayoutService.makeUndoable(parentRvs, dispatcher, focusedLayoutName);
         });
      return layoutOptional.isPresent();
   }


   private final VSObjectPropertyService vsObjectPropertyService;
   private final ViewsheetService viewsheetService;
   private final VSLayoutService vsLayoutService;
   private final VSObjectModelFactoryService objectModelService;
   private final CoreLifecycleService coreLifecycleService;
}
