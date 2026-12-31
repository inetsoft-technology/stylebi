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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.CheckMissingMVEvent;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.*;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.report.script.viewsheet.ScriptEvent;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.cluster.AffinityCallable;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.TitleScript;
import inetsoft.uql.viewsheet.internal.richtitle.TitleWriter;
import inetsoft.uql.viewsheet.vslayout.ViewsheetLayout;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.web.ServiceProxyContext;
import inetsoft.web.binding.command.SetGrayedOutFieldsCommand;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.BrowseDataController;
import inetsoft.web.composer.model.BrowseDataModel;
import inetsoft.web.composer.vs.controller.ModernCopyProvenance;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.messaging.MessageAttributes;
import inetsoft.web.messaging.MessageContextHolder;
import inetsoft.web.viewsheet.command.*;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.Serializable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Utility methods copied from VSEventUtil. The contents of this class should be moved to
 * appropriate controller methods and this class removed.
 *
 * @since 12.3
 */
@Service
public class CoreLifecycleService {
   @Autowired
   public CoreLifecycleService(
      VSObjectModelFactoryService objectModelService, ViewsheetService viewsheetService,
      VSLayoutService vsLayoutService, ParameterService parameterService,
      VSCompositionService vsCompositionService,
      DataRefModelFactoryService dataRefModelFactoryService,
      @Nullable RuntimeViewsheetRef runtimeViewsheetRef, ApplicationEventPublisher eventPublisher,
      LicenseManager licenseManager, SecurityEngine securityEngine, Cluster cluster,
      DataSourceRegistry dataSourceRegistry)
   {
      this.objectModelService = objectModelService;
      this.viewsheetService = viewsheetService;
      this.vsLayoutService = vsLayoutService;
      this.parameterService = parameterService;
      this.vsCompositionService = vsCompositionService;
      this.dataRefModelFactoryService = dataRefModelFactoryService;
      this.runtimeViewsheetRef = runtimeViewsheetRef;
      this.eventPublisher = eventPublisher;
      this.licenseManager = licenseManager;
      this.securityEngine = securityEngine;
      this.cluster = cluster;
      this.dataSourceRegistry = dataSourceRegistry;
   }

   public ProcessSheetResult openViewsheet(ViewsheetService engine,
                                           OpenViewsheetEvent event,
                                           Principal user, String uri, String eid, AssetEntry entry,
                                           CommandDispatcher dispatcher,
                                           RuntimeViewsheetRef runtimeViewsheetRef,
                                           RuntimeViewsheetManager runtimeViewsheetManager,
                                           boolean viewer, String drillFrom, VariableTable variables,
                                           String fullScreenId, String execSessionId)
      throws Exception
   {
      String id = Tool.byteDecode(fullScreenId);
      String bookmarkIndex =
         Tool.byteDecode(entry.getProperty("bookmarkIndex"));
      entry.setProperty("drillfrom", drillFrom);
      entry.setProperty("vsID", null);
      entry.setProperty("bookmarkIndex", null);
      String nid = null;
      ProcessSheetResult result;

      if(id != null && !id.isEmpty()) {
         if(runtimeViewsheetRef != null) {
            runtimeViewsheetRef.setRuntimeId(id);
         }

         if(runtimeViewsheetManager != null) {
            runtimeViewsheetManager.sheetOpened(user, id);
         }

         result = handleOpenedSheet(
            id, eid, execSessionId, null, bookmarkIndex, drillFrom, entry, viewer, uri, variables,
            event, dispatcher, user);
         id = result.getId();
      }
      else {
         id = engine.openViewsheet(entry, user, viewer);
         result = handleOpenedSheet(
            id, eid, execSessionId, null, bookmarkIndex, drillFrom, entry, viewer, uri, variables,
            event, dispatcher, user);

         if(result == null) {
            return result;
         }

         nid = result.getId();
      }

      result.setId(nid == null ? id : nid);

      if(runtimeViewsheetRef != null && result.getId() != null) {
         runtimeViewsheetRef.setRuntimeId(result.getId());
      }

      if(runtimeViewsheetManager != null && result.getId() != null) {
         runtimeViewsheetManager.sheetOpened(user, result.getId());
      }

      return result;
   }

   public boolean waitForMV(ConfirmException e, RuntimeViewsheet rvs,
                            CommandDispatcher commandDispatcher)
   {
      if(e.getLevel() != ConfirmException.PROGRESS ||
         !(e.getEvent() instanceof CheckMissingMVEvent event))
      {
         return false;
      }

      boolean checkMVHandled = commandDispatcher.stream()
         .filter(c -> c.getCommand() instanceof MessageCommand)
         .map(c -> (MessageCommand) c.getCommand())
         .flatMap(c -> c.getEvents().values().stream())
         .anyMatch(evt -> evt instanceof inetsoft.web.viewsheet.event.CheckMVEvent);

      if(!checkMVHandled) {
         AssetEntry entry = event.getEntry();

         MessageCommand cmd = new MessageCommand();
         cmd.setMessage(e.getMessage());
         cmd.setType(MessageCommand.Type.PROGRESS);

         inetsoft.web.viewsheet.event.CheckMVEvent checkEvent =
            new inetsoft.web.viewsheet.event.CheckMVEvent();
         checkEvent.setEntryId(entry.toIdentifier());
         checkEvent.setWaitFor(false);
         checkEvent.setBackground(event.isBackground());
         checkEvent.setConfirmed(false);
         checkEvent.setRefreshDirectly(event.isRefreshDirectly());

         cmd.addEvent("/events/composer/viewsheet/checkmv", checkEvent);
         commandDispatcher.sendCommand(cmd);

         if(rvs != null) {
            rvs.addCheckpoint(rvs.getSheet().prepareCheckpoint());
            UpdateUndoStateCommand pointCommand = new UpdateUndoStateCommand();
            pointCommand.setPoints(rvs.size());
            pointCommand.setCurrent(rvs.getCurrent());
            pointCommand.setSavePoint(rvs.getSavePoint());
            commandDispatcher.sendCommand(pointCommand);
         }
      }

      return true;
   }

   public ChangedAssemblyList createList(boolean breakable,
                                         OpenViewsheetEvent event,
                                         CommandDispatcher dispatcher,
                                         RuntimeViewsheet rvs, String uri)
   {
      ChangedAssemblyList clist = new ChangedAssemblyList(breakable);
      clist.setReadyListener(new ReadyListener(
         clist, event.getWidth(), event.getHeight(), dispatcher.detach(), rvs, uri));
      return clist;
   }

   public ChangedAssemblyList createList(boolean breakable,
                                         CommandDispatcher dispatcher,
                                         RuntimeViewsheet rvs, String uri)
   {
      ChangedAssemblyList clist = new ChangedAssemblyList(breakable);
      clist.setReadyListener(new ReadyListener(clist, dispatcher.detach(), rvs, uri));
      return clist;
   }

   public void setViewsheetInfo(RuntimeViewsheet rvs, String linkUri,
                                CommandDispatcher dispatcher)
   {
      dispatcher.sendCommand(buildViewsheetInfoCommand(rvs, linkUri));
   }

   /**
    * Builds the same fully-populated {@link SetViewsheetInfoCommand} {@link #setViewsheetInfo}
    * sends, without requiring a {@link CommandDispatcher} -- callers that need to deliver it
    * through a different mechanism (e.g. unsolicited pushes to a delegated client) can build it
    * here and send it themselves, rather than hand-rolling a partial copy of
    * this field set that drifts from this method over time.
    */
   public SetViewsheetInfoCommand buildViewsheetInfoCommand(RuntimeViewsheet rvs, String linkUri) {
      SetViewsheetInfoCommand command = new SetViewsheetInfoCommand();

      if(rvs.getViewsheet() != null) {
         Map<String, Object> info = new HashMap<>();
         info.put("name", rvs.getEntry().toView());

         Viewsheet vs = rvs.getViewsheet();
         ViewsheetInfo vsInfo = vs.getViewsheetInfo();
         // TODO populate info with values from vs.getViewsheetInfo() when it is
         // determined what is needed
         HashMap<String, Object> infoMap = new HashMap<>();
         infoMap.put("updateEnabled", vsInfo.isUpdateEnabled());
         infoMap.put("touchInterval", vsInfo.getTouchInterval());
         infoMap.put("scaleToScreen", vsInfo.isScaleToScreen());
         infoMap.put("fitToWidth", vsInfo.isFitToWidth());
         infoMap.put("balancePadding", vsInfo.isBalancePadding());
         infoMap.put("isMetadata", vsInfo.isMetadata());
         infoMap.put("snapGrid", vsInfo.getSnapGrid());

         TableDataPath dataPath = new TableDataPath(-1, TableDataPath.OBJECT);
         VSCompositeFormat format = vs.getFormatInfo().getFormat(dataPath);
         String color = VSCSSUtil.getBackgroundRGBA(format);

         if(!color.isEmpty()) {
            infoMap.put("viewsheetBackground", color);
         }
         else {
            infoMap.put("viewsheetBackground", Tool.getVSCSSBgColorHexString());
         }

         if(licenseManager.isElasticLicense() && licenseManager.getElasticRemainingHours() == 0) {
            infoMap.put("hasWatermark", true);
         }
         else if(licenseManager.isHostedLicense()) {
            Principal user = ThreadContext.getContextPrincipal();

            if(user instanceof SRPrincipal principal) {
               String orgId = principal.getOrgId();
               String username = principal.getName();

               if(licenseManager.getHostedRemainingHours(orgId, username) == 0) {
                  infoMap.put("hasWatermark", true);
               }
            }
         }

         infoMap.put("statusText", rvs.getEntry().getDescription() + " ");
         infoMap.put("lastModifiedTime", vs.getLastModified());
         infoMap.put("dateFormat", Tool.getDateFormatPattern());
         infoMap.put("templateWidth", vsInfo.getTemplateWidth());
         infoMap.put("templateHeight", vsInfo.getTemplateHeight());
         infoMap.put("templateEnabled", vsInfo.isTemplateEnabled());
         infoMap.put("metadata", vsInfo.isMetadata());

         boolean accessible =
            Boolean.parseBoolean((SreeEnv.getProperty("accessibility.enabled", "false")));

         infoMap.put("accessible", accessible);
         infoMap.put("messageLevels", vsInfo.getMessageLevels());
         infoMap.put("virtualScroll", "true".equals(SreeEnv.getProperty("viewsheet.virtual.scroll")));
         infoMap.put("modernVisualization",
                     SreeEnv.getBooleanProperty("viewsheet.modernVisualization", false, true));
         String vizDensity = SreeEnv.getProperty("viewsheet.density", false, true);
         infoMap.put("vizDensity",
                     vizDensity == null || vizDensity.isEmpty() ? "compact" : vizDensity);
         // a Follow dashboard sends the theme it is showing (the viewer's own appearance when it was
         // opened for a user, canonical light otherwise); any other dashboard keeps the org setting
         boolean orgDark = SreeEnv.getBooleanProperty("viewsheet.darkMode", false, true);
         infoMap.put("darkMode", FollowPortal.pageDark(vs, orgDark));
         // the portal and the composer shells set the page class from the org value themselves, so
         // a page showing a Follow dashboard needs to know both, to put the org value back
         infoMap.put("vizFollow", FollowPortal.isFollow(vs));
         infoMap.put("orgDarkMode", orgDark);
         // recomputed on every refresh, so the composer's Modernize affordance disappears when the
         // action completes and returns if the user undoes it
         infoMap.put("modernizable",
                     VSDensityDefaults.isModern() && VizModernizeUtil.hasUnmarked(vs));
         // no gate term, unlike modernizable: Revert is offered under both gate states on purpose,
         // so an author in a modern org can keep one dashboard classic
         infoMap.put("revertable", VizModernizeUtil.hasMarked(vs));
         infoMap.put("modernizeAvailable", VSDensityDefaults.isModern());
         // a new object takes the dashboard's own mark, whatever the org setting
         infoMap.put("newObjectsModern", vs.getVSAssemblyInfo().getVizMark() != null);
         String modernCopyOf = ModernCopyProvenance.displayPath(
            vsInfo.getModernCopyOf(), rvs.getAssetRepository(), rvs.getUser());

         if(modernCopyOf != null) {
            infoMap.put("modernCopyOf", modernCopyOf);
         }

         command.setInfo(infoMap);
         // TODO populate assemblyInfo with values from vs.getViewsheetInfo()
         // when it is determined what is needed
         command.setAssemblyInfo(info);
         command.setBaseEntry(vs.getBaseEntry());

         if(!UserEnv.supportedUser(rvs.getUser())) {
            command.setAnnotation(rvs.getViewsheet().getAnnotationsVisible());
         }
         else {
            command.setAnnotation(
               "true".equals(UserEnv.getProperty(rvs.getUser(), "annotation", "true")));
         }

         command.setAnnotated(AnnotationVSUtil.isAnnotated(vs));
         command.setFormTable(FormUtil.containsForm(vs, true));
         command.setHideNotifications(vsInfo.isHideNotifications());
         command.setHasScript(vsInfo.isScriptEnabled() &&
                                 (!StringUtils.isEmpty(vsInfo.getOnInit()) ||
                                    !StringUtils.isEmpty(vsInfo.getOnLoad())));

         List<String> layouts = vs.getLayoutInfo()
            .getViewsheetLayouts()
            .stream()
            .map(ViewsheetLayout::getName)
            .collect(Collectors.toList());
         layouts.addFirst(Catalog.getCatalog().getString("Master"));

         if(vs.getLayoutInfo().getPrintLayout() != null) {
            layouts.add(Catalog.getCatalog().getString("Print Layout"));
         }

         command.setLayouts(layouts);
         command.setLinkUri(linkUri);
      }

      command.getExtensionProperties().putAll(
         SheetExtensionSupport.get().getViewsheetInfoProperties(rvs.getViewsheet()));
      return command;
   }

   public void sendMessage(String message, MessageCommand.Type type,
                           CommandDispatcher dispatcher)
   {
      MessageCommand command = new MessageCommand();
      command.setMessage(message);
      command.setType(type);
      dispatcher.sendCommand(command);
   }

   public boolean layoutViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                  CommandDispatcher dispatcher) throws Exception
   {
      return layoutViewsheet(
         rvs, id, uri, dispatcher, new String[0], new ChangedAssemblyList());
   }

   public boolean layoutViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                  CommandDispatcher dispatcher, String name,
                                  ChangedAssemblyList clist) throws Exception
   {
      String[] names = name == null ? new String[0] : new String[] {name};
      return layoutViewsheet(rvs, id, uri, dispatcher, names, clist);
   }

   public boolean layoutViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                  CommandDispatcher dispatcher, String[] names,
                                  ChangedAssemblyList clist) throws Exception
   {
      // fix assembly size
      List<?> rlist = VSEventUtil.fixAssemblySize(rvs);
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return false;
      }

      java.awt.Dimension osize = vs.getLastSize();
      Assembly[] assemblies = vs.layout(names);
      java.awt.Dimension nsize = vs.getPixelSize();

      if(nsize.width > osize.width || nsize.height > osize.height) {
         refreshViewsheet(rvs, id, uri, dispatcher, false, false, false, clist);
         return true;
      }

      // resized assembly
      for(Object item : rlist) {
         VSAssembly assembly = (VSAssembly) item;
         refreshVSAssembly(rvs, assembly, dispatcher);
      }

      // manually moved assembly
      List<String> list = Arrays.asList(names);

      for(String name : list) {
         VSAssembly assembly = vs.getAssembly(name);

         if(!rlist.contains(assembly)) {
            refreshVSAssembly(rvs, assembly, dispatcher);
         }
      }

      // automatically moved assembly
      for(Assembly assembly : assemblies) {
         if(rlist.contains(assembly)) {
            continue;
         }

         String name = assembly.getName();

         if(!list.contains(name)) {
            refreshVSAssembly(rvs, (VSAssembly) assembly, dispatcher);
         }
      }

      return false;
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                CommandDispatcher dispatcher, boolean initing,
                                boolean component, boolean reset,
                                ChangedAssemblyList clist) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, 0, 0, false, null, dispatcher, initing, component, reset, clist);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                CommandDispatcher dispatcher, boolean initing,
                                boolean component, boolean reset,
                                ChangedAssemblyList clist,
                                boolean resetRuntime) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, 0, 0, false, null, dispatcher, initing, component, reset,
         clist, false, resetRuntime);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                int width, int height, boolean mobile,
                                String userAgent, CommandDispatcher dispatcher,
                                boolean initing, boolean component, boolean reset,
                                ChangedAssemblyList clist) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, width, height, mobile, userAgent, false, dispatcher, initing,
         component, reset, clist, null, null, false, false);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                int width, int height, boolean mobile, String userAgent,
                                CommandDispatcher dispatcher, boolean initing, boolean component,
                                boolean reset, ChangedAssemblyList clist, boolean manualRefresh,
                                boolean resetRuntime) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, width, height, mobile, userAgent, false, dispatcher,
         initing, component, reset, clist, null, null, manualRefresh, resetRuntime);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri,
                                int width, int height, boolean mobile, String userAgent,
                                boolean disableParameterSheet, CommandDispatcher dispatcher,
                                boolean initing, boolean component, boolean reset,
                                ChangedAssemblyList clist, Set<String> copiedSelections, VariableTable initvars,
                                boolean manualRefresh, boolean resetRuntime) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, width, height, mobile, userAgent, false, dispatcher,
         initing, component, reset, clist, copiedSelections, initvars, manualRefresh,
         resetRuntime, false);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri, int width,
                                int height, boolean mobile, String userAgent,
                                boolean disableParameterSheet, CommandDispatcher dispatcher,
                                boolean initing, boolean component, boolean reset,
                                ChangedAssemblyList clist, Set<String> copiedSelections, VariableTable initvars,
                                boolean manualRefresh, boolean resetRuntime, boolean isOpenVS) throws Exception
   {
      refreshViewsheet(
         rvs, id, uri, width, height, mobile, userAgent, disableParameterSheet, dispatcher,
         initing, component, reset, clist, copiedSelections, initvars, manualRefresh,
         resetRuntime, isOpenVS, false);
   }

   public void refreshViewsheet(RuntimeViewsheet rvs, String id, String uri, int width,
                                int height, boolean mobile, String userAgent,
                                boolean disableParameterSheet, CommandDispatcher dispatcher,
                                boolean initing, boolean component, boolean reset,
                                ChangedAssemblyList clist, Set<String> copiedSelections, VariableTable initvars,
                                boolean manualRefresh, boolean resetRuntime,
                                boolean isOpenVS, boolean toggleMaxMode) throws Exception
   {
      Viewsheet sheet = rvs.getViewsheet();
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      boolean ignoreRefreshTempAssembly = WizardRecommenderUtil.ignoreRefreshTempAssembly();
      boolean loadTablesInLock = Boolean.TRUE.equals(VSUtil.OPEN_VIEWSHEET.get());

      if(box.isEmpty() || sheet == null) {
         return;
      }

      boolean inited = false;

      if(!disableParameterSheet) {
         disableParameterSheet = sheet.getViewsheetInfo().isDisableParameterSheet();
      }

      for(CommandDispatcher.Command command : dispatcher) {
         if("InitGridCommand".equals(command.getType())) {
            inited = true;
            break;
         }
      }

      long ts = System.currentTimeMillis();
      ViewsheetInfo vsinfo = sheet.getViewsheetInfo();

      if(vsinfo != null && vsinfo.isScaleToScreen() && rvs.isRuntime() && height != 0 && width != 0)
      {
         // if scaling is to be applied, clear any previous scaling prior to calculating the view
         // size
         VSEventUtil.clearScale(sheet);
      }

      if(!"true".equals(rvs.getProperty("__EXPORTING__"))) {
         sheet.updateCSSFormat(null, null);
      }

      updateAssembliesTittleDefaultFormat(sheet);

      // Include invisible assemblies when calculating the view size because
      // they may be made visible at a later time, e.g. with a script.
      // Assemblies that are not included in the layout have already been
      // explicitly positioned and sized to zero so that they don't affect
      // anything else.
      Dimension viewSize = sheet.getPreferredSize(true, false);
      Assembly[] assemblies;
      // the refresh an export runs on the live sheet before copying it must not change what
      // the user sees: keep the script-set runtime values and don't rerun onLoad without the
      // input event. the export reruns onLoad on its copy in prepareForExport(). (78877)
      boolean exportRefresh = Boolean.TRUE.equals(ViewsheetSandbox.exportRefresh.get());
      // a nested restoreLocks() that fails leaves this thread without the write lock taken
      // here while the frames below catch the error, checked after the unlock (77153)
      long lostLocks = box.get().getLockLostCount();
      Throwable failure = null;
      // taken under the write lock, stored after it is released: replaceCheckpoint() is
      // synchronized on the runtime viewsheet, which an export holds while it waits for
      // the sandbox lock, so calling it under the write lock can deadlock (83835)
      Viewsheet pendingCheckpoint = null;
      box.get().lockWrite();

      try {
         viewsheetService.addExecution(id);
         // reset the runtime values before onLoad/onInit, so we don't
         // clear out values set in onLoad/onInit
         // @by stephenwebster, For Bug #7758, I moved resetRuntimeValues before
         // scale to screen operations so scaled column widths would not get reset.
         // the refresh after a programmatic script run keeps the runtime values that script or the
         // input event wrote, otherwise the rerun onLoad (without the event) cannot restore them
         // (79395)
         if(!exportRefresh && !Boolean.TRUE.equals(ViewsheetSandbox.keepRuntimeValuesRefresh.get()))
         {
            VSUtil.resetRuntimeValues(sheet, false);
         }

         // don't scale viewsheet in design mode or if height or width is set to 0
         if(vsinfo != null && vsinfo.isScaleToScreen() && rvs.isRuntime() &&
            (height != 0 || vsinfo.isFitToWidth()) && width != 0 &&
            !rvs.hasEmbeddedAssembly())
         {
            // if not initializing a viewsheet then always apply scale
            boolean applyScale = !initing || vsinfo.isDisableParameterSheet();

            if(!applyScale) {
               // Bug #69536, delay scaling until parameters are submitted and prevent
               // an early execution of the viewsheet.
               List<UserVariable> vars = parameterService.getPromptParameters(sheet, box.get(), initvars);
               applyScale = vars.isEmpty();
            }

            if(applyScale) {
               // applyScale may trigger execution, which in turn may depend on variables
               // set in onInit. since viewsheetsandbox tracks whether onInit needs to be executed
               // again, calling it here should be safe
               box.get().processOnInit();
               // variables in onLoad should also be accessible by assembly scripts. (56119)
               box.get().processOnLoadIf();
               Assembly[] allAssemblies = sheet.getAssemblies();

               if(allAssemblies != null) {
                  // execute script, because it maybe set the pop component by script.
                  for(Assembly assembly : allAssemblies) {
                     try {
                        box.get().executeScript((VSAssembly) assembly);
                     }
                     catch(MessageException ex) {
                        // During script execution, exception may be thrown because of permission control
                        // of chart type, so catch it to make sure that other assemblies display correct.
                        if(!"INVALID_CHART_TYPE".equals(ex.getKeywords())) {
                           throw ex;
                        }
                     }
                     catch(ScriptException ex) {
                        // a failing component script must not abort the refresh (82107)
                        VSEventUtil.tolerateScriptError(ex);
                     }
                  }
               }

               viewSize = sheet.getPreferredSize(true, false);
               Point2D.Double scaleRatio = VSEventUtil.calcScalingRatio(
                  sheet, viewSize, width, height, mobile);
               VSEventUtil.applyScale(sheet, scaleRatio, mobile, userAgent, width, height, box.get());

               // remember the current bounds
               rvs.setProperty("viewsheet.init.bounds", sheet.getPreferredBounds());
               rvs.setProperty("viewsheet.appliedScale", new Dimension(width, height));
               rvs.setProperty("viewsheet.scaleRatio", new Point2D.Double(scaleRatio.x, scaleRatio.y));
            }
         }

         if(!component && !inited) {
            sheet.setLastSize(sheet.getPixelSize());
            VSEventUtil.setToolbar(sheet);
         }

         try {
            box.get().setRefreshing(true);

            if(resetRuntime || manualRefresh) {
               rvs.resetRuntime();
               rvs.setTouchTimestamp(System.currentTimeMillis());
               box.get().setTouchTimestamp(rvs.getTouchTimestamp());
            }

            if(manualRefresh) {
               List<UserVariable> vars = new ArrayList<>();
               VSEventUtil.refreshParameters(viewsheetService, box.get(), sheet, true, initvars, vars);

               if(!vars.isEmpty() && !disableParameterSheet) {
                  setViewsheetInfo(rvs, uri, dispatcher);

                  UserVariable[] vtable = vars.toArray(new UserVariable[0]);
                  parameterService.collectParameters(rvs.getViewsheet(), vtable,
                                                     disableParameterSheet, dispatcher);

                  return;
               }
            }

            if(isOpenVS) {
               refreshInputValues(box.get());
            }

            // viewsheetsandbox tracks whether onInit needs to be executed
            box.get().processOnInit();

            if(!component && !inited) {
               // send init after onInit/onLoad so changes in toolbar visibility is picked up
               InitGridCommand command = new InitGridCommand();
               command.setViewsheetId(id);
               command.setEntry(rvs.getEntry());
               long modified = sheet.getLastModified();
               Date date = new Date(modified);
               command.setIniting(initing);
               command.setViewSize(viewSize);
               command.setEditable(rvs.isEditable());
               command.setLockOwner(rvs.getLockOwner());
               command.setEmbeddedId(rvs.getEmbeddedID());
               command.setToolbarVisible(
                  sheet.getVSAssemblyInfo().isActionVisible("Toolbar") &&
                     !Boolean.parseBoolean(SreeEnv.getProperty("Viewsheet Toolbar Hidden")));

               if(initing) {
                  command.setLastModified(date);
               }

               command.setScope(rvs.getEntry().getScope());
               command.setRuntimeFontScale(sheet.getRScaleFont());
               command.setHasSharedFilters(vsinfo != null && !vsinfo.getFilterIDs().isEmpty());
               dispatcher.sendCommand(command);
            }

            if(initing) {
               // set infos so the isScaleToScreen() is correct when vsobject
               // is refreshed
               setViewsheetInfo(rvs, uri, dispatcher);

               // make sure containers are created before the children
               // so the check for whether a component is in container is correct
               refreshContainer(rvs);

               // Bug #71955, don't add embedded assemblies until the parameters are entered
               if(parameterService.getPromptParameters(sheet, box.get(), initvars).isEmpty()) {
                  // make sure embedded viewsheet is created before the children so
                  // the position is available in VSObject.getPixelPosition
                  refreshEmbeddedViewsheet(rvs, rvs.getViewsheet(), uri, dispatcher,
                                           manualRefresh, manualRefresh && !resetRuntime);
               }

               // @by mikec, collect parameters before reset the sandbox seems
               // more reasonable, otherwise if during reset box the code need
               // parameters to access database, error will be thrown.
               // @see bug1234937851455
               List<UserVariable> vars = parameterService.getPromptParameters(sheet, box.get(), initvars);

               if(!vars.isEmpty() && !disableParameterSheet) {
                  setViewsheetInfo(rvs, uri, dispatcher);
                  UserVariable[] vtable = vars.toArray(new UserVariable[0]);

                  parameterService.collectParameters(rvs.getViewsheet(), vtable,
                                                     disableParameterSheet, dispatcher, isOpenVS);

                  return;
               }

               assemblies = sheet.getAssemblies(false, true);
               Arrays.sort(assemblies, new TabAnnotationComparator());

               // make the assemblies paint before the data is fetched so the
               // user could see the vs without a long wait
               for(Assembly assembly : assemblies) {
                  if(box.get().isCancelled(ts)) {
                     return;
                  }

                  VSAssembly vsassembly = (VSAssembly) assembly;

                  // child assemblies created by container
                  if(vsassembly.getContainer() != null) {
                     continue;
                  }

                  // bug1390407468587, avoid triggering a query (e.g. chart)
                  // before condition is set (in box.reset later in this method)
                  if(vsassembly instanceof DataVSAssembly ||
                     vsassembly instanceof OutputVSAssembly ||
                     vsassembly instanceof ContainerVSAssembly ||
                     vsassembly instanceof Viewsheet ||
                     !VSEventUtil.isVisibleInTab(vsassembly.getVSAssemblyInfo()))
                  {
                     //bug1395797472256, chart need update for onload script.
                     if(vsassembly instanceof ChartVSAssembly) {
                        try {
                           box.get().updateAssembly(vsassembly.getAbsoluteName());
                        }
                        catch(ScriptException scriptException) {
                           // ScriptException should be logged at appropriate level when created
                        }
                        catch(LockRestoreException ex) {
                           // the write lock taken above was lost, stop the refresh (77153)
                           throw ex;
                        }
                        catch(Exception ex) {
                           LOG.warn("Failed to update chart assembly during initialization", ex);
                        }
                     }

                     continue;
                  }

                  VSAssemblyInfo info = (VSAssemblyInfo) vsassembly.getInfo();
                  boolean enabled = info.isEnabled();

                  info.setEnabled(false);
                  addDeleteVSObject(rvs, vsassembly, dispatcher);
                  info.setEnabled(enabled);

                  if (info instanceof TextInputVSAssemblyInfo) {
                     if(((TextInputVSAssemblyInfo) info).getValue() == null || "".equals(((TextInputVSAssemblyInfo) info).getValue())) {
                        ((TextInputVSAssemblyInfo) info).setValue(((TextInputVSAssemblyInfo) info).getDefaultText());
                     }
                  }
               }
            }

            Assembly[] sheetAssemblies =
               sheet.getAssemblies(false, false, !ignoreRefreshTempAssembly, false);

            // need process onload every time when refresh the viewsheet, since
            // onload script will effect without delay
            if(box.get().isCancelled(ts)) {
               return;
            }
            else if(reset) {
               box.get().reset(null, sheetAssemblies, clist, true, !exportRefresh, null,
                               toggleMaxMode);
               rvs.refreshAllTipViewOrPopComponentTable();
            }
            else if(initing) {
               box.get().reset(null, sheetAssemblies, clist, true, true, copiedSelections);
               rvs.refreshAllTipViewOrPopComponentTable();
            }

            if(!box.get().getDelayedVisibilityAssemblies().isEmpty()) {
               for(Map.Entry<Integer, Set<String>> e :
                  box.get().getDelayedVisibilityAssemblies().entrySet())
               {
                  DelayVisibilityCommand cmd =
                     new DelayVisibilityCommand(e.getKey(), new ArrayList<>(e.getValue()));
                  dispatcher.sendCommand(cmd);
               }
            }

            if(initing) {
               sheet = rvs.getViewsheet();

               if(sheet == null) {
                  return;
               }

               pendingCheckpoint = sheet.prepareCheckpoint();
               // visibility may be changed in reset
               sheet.layout();
            }
            // @by davyc, InitGridCommand may removed all objects, so here
            // should refresh container to make sure the child get container is
            // correct in client side, see bug1239603135453
            else if(inited) {
               Viewsheet vs = rvs.getViewsheet();

               if(vs == null) {
                  return;
               }

               Assembly[] assemblies0 = vs.getAssemblies(false, true, false, !ignoreRefreshTempAssembly);

               for(Assembly assembly : assemblies0) {
                  if(box.get().isCancelled(ts)) {
                     return;
                  }

                  VSAssembly vsassembly = (VSAssembly) assembly;

                  if(vsassembly instanceof ContainerVSAssembly &&
                     !(vsassembly instanceof TabVSAssembly) ||
                     vsassembly instanceof SelectionVSAssembly)
                  {
                     refreshVSAssembly(rvs, vsassembly.getAbsoluteName(), dispatcher);
                  }
               }
            }

            Viewsheet vs = rvs.getViewsheet();

            if(vs == null) {
               return;
            }

            // recalculate the z-index of assemblies after the calls to Viewsheet.udpate() are
            // made which update embedded vs assemblies and reset the z-index to base
            vsCompositionService.shrinkZIndex(vs);

            assemblies = vs.getAssemblies(false, true, !ignoreRefreshTempAssembly, false);
            Arrays.sort(assemblies, new TabAnnotationComparator());

            for(Assembly assembly : assemblies) {
               if(box.get().isCancelled(ts)) {
                  return;
               }

               VSAssembly vsassembly = (VSAssembly) assembly;

               // already processed? ignore it
               if(clist.getProcessedList().contains(vsassembly.getAssemblyEntry())) {
                  continue;
               }

               if(vsassembly instanceof Viewsheet) {
                  VSEventUtil.setLinkURI(uri,
                                         ((Viewsheet) vsassembly).getAssemblies(true, false));
               }
               else if(vsassembly instanceof OutputVSAssembly) {
                  VSEventUtil.setLinkURI(uri, vsassembly);
               }

               addDeleteVSObject(rvs, vsassembly, dispatcher);
            }

            // Bug #70029, prevent race conditions between CollectParametersOverEvent and bookmark
            // being processed on viewsheet open. Load tables in lock so that they don't cause
            // issues for each other such as clearing column widths.
            if(loadTablesInLock) {
               initTables(rvs, dispatcher, uri, assemblies);
            }
         }
         finally {
            box.get().setRefreshing(false);
         }
      }
      catch(Throwable ex) {
         failure = ex;
         throw ex;
      }
      finally {
         box.get().clearDelayedVisibilityAssemblies();
         box.get().unlockWrite();
         viewsheetService.removeExecution(id);

         // runs on every exit that took the checkpoint, now that the write lock is released
         if(pendingCheckpoint != null) {
            try {
               rvs.replaceCheckpoint(pendingCheckpoint);
            }
            catch(Throwable ex) {
               if(failure == null) {
                  throw ex;
               }

               failure.addSuppressed(ex);
            }
         }

         // after the cleanup, and only if no other exception is on its way out, so it
         // replaces neither (the early returns above are covered too)
         if(failure == null) {
            box.get().checkLockNotLostSince(lostLocks);
         }
      }

      // loading table can take a long time, move it out of the locked block
      if(!loadTablesInLock) {
         initTables(rvs, dispatcher, uri, assemblies);
      }

      List<?> errors = (List<?>) AssetRepository.ASSET_ERRORS.get();

      if(errors != null && !errors.isEmpty()) {
         StringBuilder sb = new StringBuilder();
         AssetEntry entry = rvs.getEntry();

         for(int i = 0; i < errors.size(); i++) {
            if(i > 0) {
               sb.append(", ");
            }

            sb.append(errors.get(i));
         }

         sb.append("(").append(entry.getDescription()).append(")");
         errors.clear();

         String msg = Catalog.getCatalog().getString(
            "common.mirrorAssemblies.updateFailed", sb.toString());
         sendMessage(msg, MessageCommand.Type.WARNING, dispatcher);
      }

      // Bug #78254: initTables() above may have re-executed a table query that raised a
      // script/calc-field UserMessage (e.g. CoreTool.addUserWarning from AssetQuery). This
      // method is reached via the always-async VSRefreshServiceProxy.refreshViewsheetAsync
      // call, so ServiceProxyContext.apply()'s !async guard (Bug #77135) would otherwise
      // discard the message before any caller thread could retrieve it. Forward it directly
      // through the thread-independent CommandDispatcher here, the same way execute() does.
      forwardReraisedUserMessage(dispatcher);

      // set info after script is executed
      setViewsheetInfo(rvs, uri, dispatcher);

      UpdateUndoStateCommand pointCommand = new UpdateUndoStateCommand();
      pointCommand.setPoints(rvs.size());
      pointCommand.setCurrent(rvs.getCurrent());
      pointCommand.setSavePoint(rvs.getSavePoint());
      dispatcher.sendCommand(pointCommand);
   }

   /**
    * Bug #78254: forward a user message raised on the current thread (e.g. a script/calc-field
    * error re-raised by {@code CoreTool.addUserWarning} during table execution) directly to the
    * browser via the thread-independent {@link CommandDispatcher}, bypassing the generic
    * {@code ServiceProxyContext}/{@code Tool} thread-local relay that {@code apply()}'s
    * {@code !async} guard (Bug #77135) discards for an always-async {@code @ClusterProxy} entry
    * point such as {@code VSRefreshController}. Mirrors the pattern already used by
    * {@link #execute}.
    */
   void forwardReraisedUserMessage(CommandDispatcher dispatcher) {
      final UserMessage reraisedMessage = Tool.getUserMessage();

      if(reraisedMessage != null) {
         dispatcher.sendCommand(MessageCommand.fromUserMessage(reraisedMessage));
      }
   }

   /**
    * Update the assembly tittle default font.
    */
   private void updateAssembliesTittleDefaultFormat(Viewsheet vs) {
      if(vs == null) {
         return;
      }

      Assembly[] allAssemblies = vs.getAssemblies();

      if(allAssemblies == null) {
         return;
      }

      for(Assembly assembly : allAssemblies) {
         if(!(assembly instanceof VSAssembly vSAssembly)) {
            continue;
         }

         if(vSAssembly.getVSAssemblyInfo() instanceof TitledVSAssemblyInfo) {
            vSAssembly.getVSAssemblyInfo().updateTitleDefaultFontSize();
         }
      }
   }

   // if opening a new vs, we should load the value from worksheet if it
   // is bound to a cell in an embedded table. (44162)
   private void refreshInputValues(ViewsheetSandbox box) throws Exception {
      Viewsheet vs = box.getViewsheet();
      Assembly[] assemblies = vs.getAssemblies(false, true);
      long ts = System.currentTimeMillis();

      // make the assemblies paint before the data is fetched so the
      // user could see the vs without a long wait
      for(Assembly assembly : assemblies) {
         if(box.isCancelled(ts)) {
            return;
         }

         VSAssembly vsassembly = (VSAssembly) assembly;

         // child assemblies created by container
         if(vsassembly.getContainer() != null || !(vsassembly instanceof SingleInputVSAssembly)) {
            continue;
         }

         InputVSAssembly input = (InputVSAssembly) vsassembly;

         if(input.getRow() >= 0 && input.getColumn() != null) {
            // read the bound cell (not getData(), which returns the item list for list inputs
            // and would reset a ComboBox/RadioButton to its first item)
            Object value = new InputVSAQuery(box, assembly.getAbsoluteName()).getCellValue();

            if(value != null) {
               ((SingleInputVSAssembly) vsassembly).setSelectedObject(value);
            }
         }
      }
   }

   private void initTables(RuntimeViewsheet rvs, CommandDispatcher dispatcher,
                           String uri, Assembly[] assemblies) throws Exception
   {
      for(Assembly assembly : assemblies) {
         if(assembly instanceof Viewsheet) {
            initTable(rvs, dispatcher, uri, ((Viewsheet) assembly).getAssemblies(true, false));
         }
         else {
            initTable(rvs, dispatcher, uri, assembly);
         }
      }
   }

   public void initTable(RuntimeViewsheet rvs, CommandDispatcher dispatcher,
                         String uri, Assembly... vsobjs) throws Exception
   {
      for(Assembly obj : vsobjs) {
         VSAssembly assembly = (VSAssembly) obj;
         boolean refreshed = false;

         if(assembly instanceof TableDataVSAssembly &&
            ((VSEventUtil.isVisible(rvs, assembly) &&
               VSEventUtil.isVisibleTabVS(assembly, rvs.isRuntime())) ||
               rvs.isRuntime() &&
                  (rvs.isTipView(assembly.getAbsoluteName()) ||
                     rvs.isPopComponent(assembly.getAbsoluteName()))))
         {
            int nrows = Math.max(assembly.getPixelSize().height / 16, 100);

            try {
               BaseTableService.loadTableData(rvs, assembly.getAbsoluteName(), 0, 0, nrows,
                                              uri, dispatcher);
            }
            catch(ChangeCancelledException e) {
               // only newer changes or queries kept cancelling it, skip it but go on with the
               // other tables, like loadTableLens(). Any other cancel stops the request (#78244)
               LOG.debug("Loading {} skipped, cancelled by a newer request",
                         assembly.getAbsoluteName(), e);
               continue;
            }

            // Bug #17514 Initing a table can cause the info to have changes, like its
            // script being executed. 12.2 LoadTableLensEvent was called here which
            // not only loads data but also sends an updated assembly info to front end.
            // Refresh assembly here so info is correct.
            refreshVSAssembly(rvs, assembly, dispatcher);
            refreshed = true;
         }

         // @by billh, performance optimization for metlife
         // no need to refresh again if it was refreshed above
         if(!refreshed &&
            VSEventUtil.isVisibleTabVS(assembly) && (assembly instanceof CubeVSAssembly))
         {
            refreshVSAssembly(rvs, assembly, dispatcher);
         }
      }
   }

   public void refreshEmbeddedViewsheet(RuntimeViewsheet rvs,
                                        String uri,
                                        CommandDispatcher dispatcher)
      throws Exception
   {
      refreshEmbeddedViewsheet(rvs, rvs.getViewsheet(), uri, dispatcher, false);
   }

   private void refreshEmbeddedViewsheet(RuntimeViewsheet rvs, Viewsheet sheet, String uri,
                                         CommandDispatcher dispatcher, boolean manualRefresh)
      throws Exception
   {
      refreshEmbeddedViewsheet(rvs, sheet, uri, dispatcher, manualRefresh, true);
   }

   private void refreshEmbeddedViewsheet(RuntimeViewsheet rvs, Viewsheet sheet, String uri,
                                         CommandDispatcher dispatcher, boolean manualRefresh,
                                         boolean refreshParent)
      throws Exception
   {
      if(sheet == null || !sheet.isPrimary()) {
         return;
      }

      if(manualRefresh && refreshParent) {
         // make sure that any embedded viewsheets have their contents updated
         sheet.update(rvs.getAssetRepository(), null, rvs.getUser());
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
         box.ifPresent(ViewsheetSandbox::disposeSandbox);
      }

      Assembly[] assemblies = sheet.getAssemblies(false, true);

      for(Assembly assembly : assemblies) {
         VSAssembly vsassembly = (VSAssembly) assembly;

         if(vsassembly instanceof Viewsheet) {
            addDeleteVSObject(rvs, vsassembly, dispatcher, false);
            refreshEmbeddedViewsheet(
               rvs, (Viewsheet) vsassembly, uri, dispatcher, manualRefresh);
         }
      }
   }

   private void refreshContainer(RuntimeViewsheet rvs) {
      refreshContainer(rvs.getViewsheet());
   }

   private void refreshContainer(Viewsheet vs) {
      if(vs == null) {
         return;
      }

      Assembly[] assemblies = vs.getAssemblies(false, true);
      List<VSAssembly> containers = new ArrayList<>();

      for(Assembly assembly : assemblies) {
         VSAssembly vsassembly = (VSAssembly) assembly;

         if(vsassembly instanceof ContainerVSAssembly) {
            // @by stephenwebster, fix bug1395088797566
            // By calling updateZIndex here, we ensure that elements
            // within the container have a ZIndex of at least the ZIndex
            // of its container at runtime.  Otherwise, elements in the
            // container may have a ZIndex as the first level of the
            // viewsheet. This causes tabbed elements to show below a
            // shape object, for example, even though the tabbed element
            // has a higher ZIndex.  This is only a runtime modification.
            // The design time ZIndex is controlled by
            // VSUtil.calcChildZIndex.
            VSEventUtil.updateZIndex(vs, assembly);
            containers.add(vsassembly);
         }
      }

      containers.sort(new Comparator<>() {
         @Override
         public int compare(VSAssembly v1, VSAssembly v2) {
            if(v1 == null || v2 == null) {
               return 0;
            }

            // v1 contains v2?
            if(contains(v1, v2)) {
               return -1;
            }

            // v2 contains v1?
            if(contains(v2, v1)) {
               return 1;
            }

            return 0;
         }

         private boolean contains(VSAssembly v1, VSAssembly v2) {
            VSAssembly p = v2.getContainer();

            while(p != null) {
               if(p == v1) {
                  return true;
               }

               p = p.getContainer();
            }

            return false;
         }
      });

      for(VSAssembly vsAssembly : containers) {
         ContainerVSAssembly container = (ContainerVSAssembly) vsAssembly;
         String[] children = container.getAbsoluteAssemblies();

         if(children != null) {
            for(String child : children) {
               if(vs.getAssembly(child) == null) {
                  container.removeAssembly(child);
               }
            }
         }

         if(container instanceof CurrentSelectionVSAssembly) {
            continue;
         }

         children = container.getAbsoluteAssemblies();

         if(children.length <= 1) {
            vs.removeAssembly(container);

            if(children.length > 0) {
               VSAssembly comp = vs.getAssembly(children[0]);
               comp.setZIndex(container.getZIndex());
            }

            continue;
         }

         if(container instanceof Viewsheet) {
            refreshContainer((Viewsheet) container);
         }
      }
   }

   public void refreshVSAssembly(RuntimeViewsheet rvs, String aname,
                                 CommandDispatcher dispatcher)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return;
      }

      refreshVSAssembly(rvs, vs.getAssembly(aname), dispatcher);
   }

   public void refreshVSAssembly(RuntimeViewsheet rvs, VSAssembly assembly,
                                 CommandDispatcher dispatcher)
      throws Exception
   {
      refreshVSAssembly(rvs, assembly, dispatcher, true);
   }

   /**
    * Refresh an assembly on the client.
    *
    * @param sendRefresh false to skip building and sending the RefreshVSObjectCommand of the
    *                    assembly itself, when the caller sends an AddVSObjectCommand for the
    *                    same assembly right after. All other effects of the refresh (visibility
    *                    check, assembly info, annotations, embedded parent refresh) are kept.
    */
   public void refreshVSAssembly(RuntimeViewsheet rvs, VSAssembly assembly,
                                 CommandDispatcher dispatcher, boolean sendRefresh)
      throws Exception
   {
      String shared = dispatcher.getSharedHint();

      if(assembly == null || (!VSEventUtil.isVisible(rvs, assembly) &&
         !AnnotationVSUtil.isAnnotation(assembly) &&
         !rvs.isTipView(assembly.getAbsoluteName()) &&
         !rvs.isPopComponent(assembly.getAbsoluteName())))
      {
         return;
      }

      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      if(assembly instanceof Viewsheet) {
         ViewsheetVSAssemblyInfo info =
            (ViewsheetVSAssemblyInfo) VSEventUtil.getAssemblyInfo(rvs, assembly);
         assembly.setVSAssemblyInfo(info);

         refreshVSObject(assembly, rvs, shared, box.get(), dispatcher);
         addDeleteVSObject(rvs, assembly, dispatcher);
         initTable(rvs, dispatcher, "", ((Viewsheet) assembly).getAssemblies(false, false));
      }
      else {
         if(assembly.isEmbedded()) {
            Viewsheet vs2 = assembly.getViewsheet();

            if(vs2 == null) {
               return;
            }

            String name2 = vs2.getAbsoluteName();

            // visible embedded viewsheet?
            if(!name2.contains(".")) {
               VSAssemblyInfo info2 = VSEventUtil.getAssemblyInfo(rvs, vs2);
               vs2.setVSAssemblyInfo(info2);
               refreshVSObject(vs2, rvs, shared, box.get(), dispatcher);
            }
         }

         applyEmbedChartSize(rvs, assembly);

         // a nested restoreLocks() that fails (e.g. while initializing a chart for its
         // annotations) leaves this thread without the write lock taken here while the frames
         // below catch the error, checked after the unlock as in refreshViewsheet() (77227)
         long lostLocks = box.get().getLockLostCount();
         Throwable failure = null;
         box.get().lockWrite();

         try {
            VSAssemblyInfo info = VSEventUtil.getAssemblyInfo(rvs, assembly);
            assembly.setVSAssemblyInfo(info);

            if(rvs.isRuntime() && AnnotationVSUtil.needRefreshAnnotation(info, dispatcher)) {
               AnnotationVSUtil.refreshAllAnnotations(rvs, assembly, dispatcher, this);
            }

            if(sendRefresh) {
               refreshVSObject(assembly, rvs, shared, box.get(), dispatcher);
            }

            if((info instanceof SelectionListVSAssemblyInfo) &&
               ((SelectionListVSAssemblyInfo) info).isAdhocFilter())
            {
               FormatInfo fmtInfo = info.getFormatInfo();
               VSCompositeFormat ofmt = info.getFormat();
               VSCompositeFormat tfmt =
                  fmtInfo.getFormat(VSAssemblyInfo.TITLEPATH);
               ofmt.getDefaultFormat().setBackgroundValue(Color.WHITE.getRGB() + "");
               tfmt.getDefaultFormat().setBackgroundValue(Color.WHITE.getRGB() + "");
            }

            // when a group container's visibility is changed at runtime (e.g. in a script),
            // the children have not been added in the client. need to call addDeleteVSObject
            // to make sure they are added to the client app if necessary.
            if(info instanceof GroupContainerVSAssemblyInfo ||
               info instanceof TabVSAssemblyInfo)
            {
               Object linkUri = box.get().getVariableTable().get("__LINK_URI__");
               addContainerVSObject(rvs, assembly, linkUri == null ? "" : linkUri.toString(),
                                    dispatcher, new ArrayList<>());
            }
         }
         catch(Throwable ex) {
            failure = ex;
            throw ex;
         }
         finally {
            box.get().unlockWrite();

            // only if no other exception is on its way out, so it doesn't replace it
            if(failure == null) {
               box.get().checkLockNotLostSince(lostLocks);
            }
         }
      }
   }

   /**
    * Draw again the other charts that share their colors with a chart whose shared colors were
    * just applied. The shared colors are saved with the sheet, so a chart that is not drawn again
    * keeps showing the old ones until something else refreshes it.
    *
    * @param rvs        the runtime viewsheet the charts are in.
    * @param chart      the chart whose colors were applied.
    * @param dispatcher the command dispatcher.
    */
   public void refreshSharingCharts(RuntimeViewsheet rvs, VSAssembly chart,
                                    CommandDispatcher dispatcher)
      throws Exception
   {
      final Viewsheet vs = rvs.getViewsheet();
      final String field = chart instanceof ChartVSAssembly ?
         getSharedColorField((ChartVSAssembly) chart) : null;

      if(vs == null || field == null) {
         return;
      }

      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      for(Assembly other : vs.getAssemblies(true)) {
         if(other != chart && other instanceof ChartVSAssembly &&
            field.equals(getSharedColorField((ChartVSAssembly) other)))
         {
            // the chart keeps its drawn graph until it is cleared, so a refresh alone shows the
            // old colors
            box.ifPresent(b -> b.clearGraph(other.getAbsoluteName()));
            // sending the chart's model makes the client ask for its chart areas, which draws
            // the graph again
            refreshVSAssembly(rvs, (VSAssembly) other, dispatcher);
         }
      }
   }

   /**
    * @return the name of the field a chart colors by if its colors are shared, otherwise null.
    */
   private static String getSharedColorField(ChartVSAssembly chart) {
      final inetsoft.uql.viewsheet.graph.VSChartInfo info = chart.getVSChartInfo();
      final inetsoft.uql.viewsheet.graph.AestheticRef ref =
         info == null ? null : info.getColorField();

      if(ref != null && ref.getVisualFrame() instanceof inetsoft.graph.aesthetic.CategoricalColorFrame &&
         ((inetsoft.graph.aesthetic.CategoricalColorFrame) ref.getVisualFrame()).isShareColors())
      {
         return ref.getFullName();
      }

      return null;
   }

   public void refreshVSAssembly(RuntimeViewsheet rvs, String name,
                                 CommandDispatcher dispatcher, boolean recursive)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(name);

      if(assembly == null) {
         return;
      }

      if(recursive && assembly instanceof ContainerVSAssembly cassembly) {
         // use absolute name
         String[] names = cassembly.getAbsoluteAssemblies();

         for(String assemblyName : names) {
            refreshVSAssembly(rvs, assemblyName, dispatcher);
         }
      }

      refreshVSAssembly(rvs, assembly, dispatcher);
   }

   public void refreshVSObject(VSAssembly assembly, RuntimeViewsheet rvs, String sharedHint,
                               ViewsheetSandbox box, CommandDispatcher dispatcher)
   {
      prepareOutputAssemblyForRefresh(assembly, rvs, box);

      RefreshVSObjectCommand command = new RefreshVSObjectCommand();

      try {
         command.setInfo(objectModelService.createModel(assembly, rvs));
         command.setShared(sharedHint);
         command.setWizardTemporary(assembly.isWizardTemporary());
      }
      catch(MessageException ex) {
         MessageCommand msgCom = new MessageCommand();
         msgCom.setMessage(ex.getMessage());
         msgCom.setType(MessageCommand.Type.ERROR);
         dispatcher.sendCommand(msgCom);
      }

      if(assembly.getContainer() instanceof CurrentSelectionVSAssembly) {
         // If assembly is in selection container, send event to selection container to
         // refresh child object
         dispatcher.sendCommand(assembly.getContainer().getAbsoluteName(), command);
      }
      else if(assembly.isEmbedded()) {
         dispatcher.sendCommand(assembly.getViewsheet().getAbsoluteName(), command);
      }
      else {
         dispatcher.sendCommand(command);
      }

      sendDataFreshness(rvs, dispatcher);
   }

   /**
    * Tell the viewer when the data on screen was fetched, if that changed (bug #83868).
    */
   public static void sendDataFreshness(RuntimeViewsheet rvs, CommandDispatcher dispatcher) {
      Optional<ViewsheetSandbox> root = rvs == null ? Optional.empty() :
         rvs.getViewsheetSandbox();
      sendDataFreshness(root.orElse(null), dispatcher);
   }

   /**
    * Tell the viewer when the data on screen was fetched, if that changed. Called wherever the
    * data of an assembly was just read, since tables and charts read it after the open.
    */
   public static void sendDataFreshness(ViewsheetSandbox box, CommandDispatcher dispatcher) {
      try {
         SetDataFreshnessCommand freshness = box == null ? null : box.getDataFreshnessCommand();

         if(freshness != null && dispatcher != null) {
            dispatcher.sendCommand(freshness);
         }
      }
      catch(Exception ex) {
         LOG.debug("Failed to send the data freshness", ex);
      }
   }

   /**
    * Brings an output assembly's runtime state up to date before its object model is built: the
    * link variables and selections it resolves, and the display text computed from them (the
    * runtime-mode model of a text reads the display text, which is empty until this has run).
    * Does nothing for other assembly types.
    */
   public void prepareOutputAssemblyForRefresh(VSAssembly assembly, RuntimeViewsheet rvs,
                                               ViewsheetSandbox box)
   {
      if(assembly instanceof OutputVSAssembly && box != null) {
         OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) assembly.getVSAssemblyInfo();
         box = getSandbox(box, info.getAbsoluteName());
         info.setLinkVarTable(box.getAllVariables());
         info.setLinkSelections(box.getSelections());
         parameterService.refreshTextParameters(rvs, assembly);
      }
   }

   public ViewsheetSandbox getSandbox(ViewsheetSandbox box, String name) {
      return box == null ? null : box.getSandboxForAssembly(name);
   }

   public void addDeleteVSObject(RuntimeViewsheet rvs, VSAssembly assembly,
                                 CommandDispatcher dispatcher) throws Exception
   {
      String assemblyName = assembly != null ? assembly.getAbsoluteName() : null;

      try {
         if(assemblyName != null) {
            dispatcher.sendCommand(assemblyName, new AssemblyLoadingCommand());
         }

         addDeleteVSObject(rvs, assembly, dispatcher, true);
      }
      finally {
         if(assemblyName != null) {
            dispatcher.sendCommand(assemblyName, new ClearAssemblyLoadingCommand());
         }
      }
   }

   public void addDeleteVSObject(RuntimeViewsheet rvs, VSAssembly assembly,
                                 CommandDispatcher dispatcher, boolean sub)
      throws Exception
   {
      if(assembly == null) {
         throw new ConfirmException();
      }

      String name = assembly.getAbsoluteName();
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return;
      }

      ViewsheetSandbox box = boxOpt.get();

      if(rvs.hasEmbeddedAssembly() && name != null && rvs.getEmbedAssemblyInfo(name) == null) {
         return;
      }

      applyEmbedChartSize(rvs, assembly);

      // @by yanie: bug1422049637079
      // The runtime dynamic values might be reset, so herein execute them to
      // make sure the assembly's visibility state is correct
      if(assembly instanceof SelectionVSAssembly) {
         try {
            box.executeDynamicValues(name, assembly.getViewDynamicValues(true));
         }
         catch(ScriptException ex) {
            Tool.addUserMessage(ex.getMessage(), ConfirmException.ERROR);
         }
      }

      if(assembly instanceof SelectionTreeVSAssembly) {
         try {
            VSAQuery query = VSAQuery.createVSAQuery(getSandbox(box, name), assembly, DataMap.NORMAL);
            ((SelectionVSAQuery) query).refreshViewSelectionValue();
         }
         catch(ScriptException ex) {
            // a failing component script must not abort the refresh (82107)
            VSEventUtil.tolerateScriptError(ex);
         }
      }

      // VSEventUtil.getAssemblyInfo returns a cloned info. Since we create the object model
      // by passing in the assembly, we need to make sure the assembly has the correct info.
      // So clone assembly here, fix the info, and use cloned assembly to build models.
      VSAssembly vsAssembly = (VSAssembly) assembly.clone();

      box.lockWrite();

      try {
         vsAssembly.setVSAssemblyInfo(assembly.getVSAssemblyInfo().clone(true));
      }
      finally {
         box.unlockWrite();
      }

      VSAssemblyInfo info = vsAssembly.getVSAssemblyInfo();
      VSEventUtil.fixAssemblyInfo(info, assembly, rvs);

      if(!VSEventUtil.isVisible(rvs, assembly) && !rvs.isTipView(name) &&
         !rvs.isPopComponent(name) && !VSEventUtil.isInTab(assembly) &&
         !info.isControlByScript() && !AnnotationVSUtil.isAnnotation(assembly))
      {
         RemoveVSObjectCommand command = new RemoveVSObjectCommand();
         command.setName(name);

         if(assembly.isEmbedded() && assembly.getViewsheet().isEmbedded()) {
            dispatcher.sendCommand(assembly.getViewsheet().getAbsoluteName(), command);
         }
         else if(assembly.getContainer() instanceof CurrentSelectionVSAssembly) {
            // If assembly is in selection container, send event to selection container
            // to refresh child object
            dispatcher.sendCommand(assembly.getContainer().getAbsoluteName(), command);
         }
         else {
            dispatcher.sendCommand(command);
         }

         deleteEmbeddedViewsheetChildren(assembly, dispatcher);

         return;
      }

      AddVSObjectCommand.Mode mode = AddVSObjectCommand.Mode.DESIGN_MODE;

      if(AnnotationVSUtil.isAnnotation(assembly) &&
         (!rvs.isRuntime() || name != null && name.contains(".")))
      {
         return;
      }

      try {
         box.updateAssembly(assembly.getAbsoluteName());
      }
      catch(ConfirmException | ScriptException ex) {
         // ScriptException should be logged at appropriate level when created
      }
      catch(LockRestoreException ex) {
         // the caller's sandbox lock was lost, don't go on as if it were held (77153)
         throw ex;
      }
      catch(Exception ex) {
         LOG.warn("Failed to update a viewsheet assembly after deleting children", ex);
      }

      if(assembly instanceof Viewsheet) {
         ViewsheetVSAssemblyInfo vinfo = (ViewsheetVSAssemblyInfo) info;
         AddVSObjectCommand command = new AddVSObjectCommand();
         command.setName(assembly.getAbsoluteName());
         command.setMode(mode);
         // use cloned vsAssembly because it contains correct updated info
         command.setModel(objectModelService.createModel(vsAssembly, rvs));
         command.setWizardTemporary(assembly.isWizardTemporary());

         if(assembly.isEmbedded() && assembly.getViewsheet().isEmbedded()) {
            dispatcher.sendCommand(assembly.getViewsheet().getAbsoluteName(), command);
         }
         else {
            dispatcher.sendCommand(command);
         }

         if(sub) {
            List<?> objList = vinfo.getChildAssemblies();

            dispatcher.sendCommand(info.getAbsoluteName(), new RefreshEmbeddedVSCommand(objList));

            for(Object assemblyObj : objList) {
               VSAssembly sassembly = (VSAssembly) assemblyObj;
               VSAssemblyInfo cinfo = VSEventUtil.getAssemblyInfo(rvs, sassembly);

               if(VSEventUtil.isVisible(rvs, sassembly) ||
                  rvs.isRuntime() && (rvs.isTipView(cinfo.getAbsoluteName()) ||
                     rvs.isPopComponent(cinfo.getAbsoluteName())))
               {
                  addDeleteVSObject(rvs, sassembly, dispatcher);
               }
            }
         }
      }
      else {
         if(info instanceof OutputVSAssemblyInfo outputInfo && info.isEnabled()) {
            Object data = null;

            try {
               data = box.getData(assembly.getName());
               refreshCard(box, assembly, outputInfo);
            }
            catch(CancelledException e) {
               // a newer request sends the card
               if(isCard(assembly) && e instanceof ChangeCancelledException) {
                  LOG.debug("The card {} is not sent, its query was cancelled", name, e);
                  return;
               }

               LOG.warn("Failed to get data", e);
               clearCancelledCard(box, assembly, outputInfo);
            }
            catch(ScriptException e) {
               // ScriptException should be logged at appropriate level when created
            }
            catch(Exception e) {
               LOG.warn("Failed to get data", e);
            }

            if(data == null) {
               if(assembly instanceof OutputVSAssembly) {
                  data = ((OutputVSAssembly) assembly).getValue();
               }
            }
            // set the newest value again in case the newly calculated result has changed
            // due to sequencing (e.g. input assembly value applied in parameter after the
            // previous execution of output value). (68371)
            else {
               outputInfo.setValue(data);
               outputInfo.updateHighlight(box.getAllVariables(),
                                          box.getConditionAssetQuerySandbox(assembly.getViewsheet()));
            }

            BindingInfo binding = outputInfo.getBindingInfo();
            // it is not reasonable to disable text, this will cause
            // format problem, fix bug1343748782524
            outputInfo.setOutputEnabled(data != null || !box.isRuntime() ||
                                           binding == null || binding.isEmpty() ||
                                           outputInfo instanceof TextVSAssemblyInfo);
         }

         // first refresh, draw with mask
         if(!info.isEnabled()) {
            info = info.clone();
         }

         if(info instanceof OutputVSAssemblyInfo) {
            box = getSandbox(box, info.getAbsoluteName());
            ((OutputVSAssemblyInfo) info).setLinkVarTable(box.getAllVariables());
            ((OutputVSAssemblyInfo) info).setLinkSelections(box.getSelections());
            parameterService.refreshTextParameters(rvs, vsAssembly);
         }

         if(rvs.isRuntime() && AnnotationVSUtil.needRefreshAnnotation(info, dispatcher)) {
            AnnotationVSUtil.refreshAllAnnotations(rvs, assembly, dispatcher, this);
         }

         if(rvs.getViewsheetSandbox().isEmpty()) {
            return;
         }

         AddVSObjectCommand command = new AddVSObjectCommand();
         command.setName(assembly.getAbsoluteName());
         command.setMode(mode);
         command.setWizardTemporary(assembly.isWizardTemporary());

         try {
            // use cloned vsAssembly because it contains correct updated info
            command.setModel(objectModelService.createModel(vsAssembly, rvs));
         }
         catch(MessageException ex) {
            MessageCommand msgCom = new MessageCommand();
            msgCom.setMessage(ex.getMessage());
            msgCom.setType(MessageCommand.Type.ERROR);
            dispatcher.sendCommand(msgCom);
         }

         Assembly container = assembly.getContainer();

         // if assembly is in selection container, send event to selection container
         // to add child object
         if(container instanceof CurrentSelectionVSAssembly) {
            dispatcher.sendCommand(container.getAbsoluteName(), command);
         }
         else if(assembly.isEmbedded()) {
            dispatcher.sendCommand(assembly.getViewsheet().getAbsoluteName(), command);
         }
         else {
            dispatcher.sendCommand(command);
         }
      }
   }

   private static boolean isCard(VSAssembly assembly) {
      return assembly != null && assembly.getVSAssemblyInfo() instanceof TextVSAssemblyInfo info &&
         info.isCard();
   }

   /**
    * Show a KPI card without numbers, as a text whose query was cancelled.
    */
   private static void clearCancelledCard(ViewsheetSandbox box, VSAssembly assembly,
                                          OutputVSAssemblyInfo copy) throws Exception
   {
      if(isCard(assembly) && copy instanceof TextVSAssemblyInfo shown) {
         box.executeCancelledCardView(assembly.getName());
         shown.copyCardState((TextVSAssemblyInfo) assembly.getVSAssemblyInfo());

         // unless another request has read them meanwhile
         if(shown.getCardData() == null) {
            shown.setValue(null);
         }
      }
   }

   /**
    * Run the pieces of a KPI card again if its data is newer than what its copy shows.
    */
   private static void refreshCard(ViewsheetSandbox box, VSAssembly assembly,
                                   OutputVSAssemblyInfo copy) throws Exception
   {
      if(isCard(assembly) && copy instanceof TextVSAssemblyInfo shown) {
         TextVSAssemblyInfo card = (TextVSAssemblyInfo) assembly.getVSAssemblyInfo();

         if(card.getCardData() != shown.getCardData()) {
            box.executeView(assembly.getName(), true);
            shown.copyCardState(card);
         }
      }
   }

   /**
    * Feature #85352: stamp the host page's theme onto the runtime copy of the dashboard, on the
    * marked assemblies only (a classic assembly is never modernized by a host attribute). Nothing
    * is stamped without an embed open, without an attribute, or for a value that is not light or
    * dark. The stamp is never saved: the runtime holds its own copy of the sheet.
    *
    * @return true when a valid theme was asked for but no assembly carries a mark, so nothing
    *         changed and the client should say the dashboard has no modern look.
    */
   boolean applyEmbedTheme(RuntimeViewsheet rvs, OpenViewsheetEvent event) {
      if(!event.isEmbed()) {
         return false;
      }

      // Bug #85409: the host decides the look of this runtime for good, so no later re-stamp for
      // the viewing user (a parked return, a restore) moves it
      rvs.setEmbed(true);
      VizMark mark = VizModernizeUtil.markForTheme(event.getEmbedTheme());
      Viewsheet vs = rvs.getViewsheet();

      if(mark == null || vs == null) {
         return false;
      }

      if(!VizModernizeUtil.hasMarked(vs)) {
         return true;
      }

      // remembered so that a rebuild from the original sheet (bookmark, Home) stamps it again
      rvs.setEmbedTheme(mark);
      VizModernizeUtil.applyMarkToMarked(vs, mark);
      return false;
   }

   // Applies to embedded charts and table-data assemblies (table/crosstab/calc-table); other
   // assembly types intentionally remain unchanged.
   private void applyEmbedChartSize(RuntimeViewsheet rvs, VSAssembly assembly) {
      String name = assembly == null ? null : assembly.getAbsoluteName();

      if(name == null) {
         return;
      }

      // Keyed by this assembly's own name, so concurrently-embedded sibling assemblies (e.g.
      // multiple chart/table cards sharing one runtime) can never clobber each other's
      // tracked size - see RuntimeViewsheet#getEmbedAssemblyInfo(String).
      EmbedAssemblyInfo embedAssemblyInfo = rvs.getEmbedAssemblyInfo(name);
      AssemblyInfo info = assembly.getInfo();

      // The design value, as the viewer's "Hide Title" action sets it, because the runtime value
      // is reset by resetRuntimeValues(). Applied here, before the model is built, so the plot is
      // laid out without the title strip. Never saved: this is the runtime copy.
      if(embedAssemblyInfo != null && embedAssemblyInfo.isHideChartTitle()) {
         if(info instanceof ChartVSAssemblyInfo) {
            ((ChartVSAssemblyInfo) info).setTitleVisibleValue(false);
         }
         else if(info instanceof TableDataVSAssemblyInfo) {
            ((TableDataVSAssemblyInfo) info).setTitleVisibleValue(false);
         }
      }

      Dimension assemblySize = embedAssemblyInfo == null ? null : embedAssemblyInfo.getAssemblySize();

      if(assemblySize == null) {
         return;
      }

      if(info instanceof ChartVSAssemblyInfo) {
         // Apply the embed container size before building the runtime chart model.
         ((ChartVSAssemblyInfo) info).setMaxSize(assemblySize);
         info.setPixelSize(assemblySize);
      }
      else if(info instanceof TableDataVSAssemblyInfo) {
         // Without this, a programmatically-created table/crosstab (no composer-authored
         // layout) keeps its own default pixel size instead of the embed container's actual
         // size, leaving blank space in the container around the smaller-than-container table.
         ((TableDataVSAssemblyInfo) info).setMaxSize(assemblySize);
         info.setPixelSize(assemblySize);
      }
   }

   public void removeVSAssembly(RuntimeViewsheet rvs, String uri,
                                VSAssembly assembly, CommandDispatcher dispatcher,
                                boolean replace, boolean layout) throws Exception
   {
      removeVSAssemblies(rvs, uri, dispatcher, replace, layout, true, assembly);
   }

   public void removeVSAssemblies(RuntimeViewsheet rvs, String uri, CommandDispatcher dispatcher,
                                  boolean replace, boolean layout, boolean fireEvent,
                                  VSAssembly ...assemblies)
      throws Exception
   {
      removeVSAssemblies(rvs, uri, dispatcher, replace, layout, fireEvent, true, assemblies);
   }

   public void removeVSAssemblies(RuntimeViewsheet rvs, String uri, CommandDispatcher dispatcher,
                                  boolean replace, boolean layout, boolean fireEvent,
                                  boolean refreshData, VSAssembly ...assemblies)
      throws Exception
   {
      final String id = rvs.getID();
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(vs == null || boxOpt.isEmpty() || assemblies.length == 0) {
         return;
      }

      ViewsheetSandbox box = boxOpt.get();
      final Viewsheet gvs = vs; // global viewsheet
      String name0 = assemblies[0].getAbsoluteName();
      final int dot = name0.lastIndexOf('.');

      if(dot >= 0) {
         String bname = name0.substring(0, dot);
         Assembly vsc = vs.getAssembly(bname);
         ViewsheetSandbox box2 = box.getSandbox(bname);

         if(vsc instanceof Viewsheet && box2 != null) {
            vs = (Viewsheet) vsc;
            box = box2;
         }
      }

      final List<String> names = Arrays.stream(assemblies).map(Assembly::getName)
         .collect(Collectors.toList());
      final List<String> fnames = Arrays.stream(assemblies).map(Assembly::getAbsoluteName)
         .toList();

      // remove assembly in layouts
      Viewsheet finalVs = vs;
      names.forEach(name -> vsLayoutService.removeLayoutAssembly(finalVs, name));

      final Worksheet ws = vs.getBaseWorksheet();
      final List<AssemblyEntry> assemblyEntries = Arrays.stream(assemblies)
         .map(Assembly::getAssemblyEntry).toList();
      final Set<AssemblyRef> refs = new HashSet<>();
      final Set<String> containsDepNames = new HashSet<>();

      for(AssemblyEntry entry : assemblyEntries) {
         if(entry == null) {
            continue;
         }

         Set<AssemblyRef> depSet = Arrays.stream(finalVs.getDependings(entry))
            .filter(ref -> !assemblyEntries.contains(ref.getEntry()))
            .collect(Collectors.toSet());

         if(!depSet.isEmpty()) {
            containsDepNames.add(entry.getName());
         }

         refs.addAll(depSet);
      }

      final List<Assembly> rlist = new ArrayList<>();
      final Set<SelectionVSAssembly> relatedSelections = new HashSet<>();
      final Set<String> refreshAssemblies = new HashSet<>();
      boolean needRefresh = false;

      if(!replace) {
         for(Assembly assembly : assemblies) {
            if(assembly instanceof SelectionVSAssembly sassembly) {
               final List<String> tableNames = sassembly.getTableNames();

               for(String tname : tableNames) {
                  final SelectionVSAssembly[] sarr = box.getSelectionVSAssemblies(tname);

                  final Optional<SelectionVSAssembly> relatedSelection = Arrays.stream(sarr)
                     .filter(item -> item != assembly)
                     .findFirst();

                  // one selection is sufficient because other related selections will be updated
                  // during processing in ViewsheetSandbox.
                  relatedSelection.ifPresent(relatedSelections::add);
               }
            }
            else if(assembly instanceof EmbeddedTableVSAssembly) {
               new EmbeddedTableVSAQuery(box, assembly.getName(), false).resetEmbeddedData();
            }
            else if(assembly instanceof InputVSAssembly vassembly) {
               new InputVSAQuery(box, assembly.getName()).resetEmbeddedData(false);

               if(vassembly.isVariable()) {
                  String tname = vassembly.getTableName();

                  if(tname != null && tname.startsWith("$(")) {
                     tname = tname.substring(2, tname.length() - 1);
                  }

                  VariableAssembly vass = (VariableAssembly) ws.getAssembly(tname);
                  Object dvalue = null;

                  if(vass != null) {
                     dvalue = vass.getVariable().getValueNode() == null ?
                        null : vass.getVariable().getValueNode().getValue();
                  }

                  VSAssemblyInfo info = vassembly.getVSAssemblyInfo();

                  if(dvalue != null) {
                     if(info instanceof SliderVSAssemblyInfo) {
                        ((SliderVSAssemblyInfo) info).setSelectedObject(dvalue);
                     }
                     else if(info instanceof SpinnerVSAssemblyInfo) {
                        ((SpinnerVSAssemblyInfo) info).setSelectedObject(dvalue);
                     }
                     else if(info instanceof CheckBoxVSAssemblyInfo) {
                        Object[] objs = new Object[]{ dvalue };
                        ((CheckBoxVSAssemblyInfo) info).setSelectedObjects(objs);
                     }
                     else if(info instanceof RadioButtonVSAssemblyInfo) {
                        ((RadioButtonVSAssemblyInfo) info).setSelectedObject(dvalue);
                     }
                     else if(info instanceof ComboBoxVSAssemblyInfo) {
                        ((ComboBoxVSAssemblyInfo) info).setSelectedObject(dvalue);
                     }
                  }
                  else {
                     if(vassembly instanceof NumericRangeVSAssembly) {
                        ((NumericRangeVSAssembly) vassembly).clearSelectedObject();
                     }
                     else if(vassembly instanceof ListInputVSAssembly) {
                        ((ListInputVSAssembly) vassembly).clearSelectedObjects();
                     }
                  }

                  needRefresh = true;
               }
            }
            else if(assembly instanceof AnnotationVSAssembly) {
               Assembly base = AnnotationVSUtil.getBaseAssembly(gvs, assembly.getAbsoluteName());

               if(base != null && base.getInfo() instanceof BaseAnnotationVSAssemblyInfo baseInfo) {
                  baseInfo.removeAnnotation(assembly.getAbsoluteName());

                  if(!assemblyEntries.contains(base.getAssemblyEntry())) {
                     refreshAssemblies.add(base.getAbsoluteName());
                  }
               }
            }
         }

         for(AssemblyRef ref : refs) {
            AssemblyEntry entry = ref.getEntry();
            Assembly tassembly;

            if(entry.isWSAssembly()) {
               tassembly = ws != null ? ws.getAssembly(entry) : null;

               // reexecute runtime condition list
               if(tassembly instanceof TableAssembly) {
                  //!(assembly instanceof EmbeddedTableVSAssembly))
                  ((TableAssembly) tassembly).setPreRuntimeConditionList(null);
                  ((TableAssembly) tassembly).setPostRuntimeConditionList(null);
                  AssemblyRef[] refs2 = vs.getDependeds(entry);

                  for(int j = 0; refs2 != null && j < refs2.length; j++) {
                     Assembly assembly2 = vs.getAssembly(refs2[j].getEntry());

                     if(assembly2 instanceof SelectionVSAssembly) {
                        rlist.add(assembly2);
                     }
                  }
               }
            }
            else {
               tassembly = vs.getAssembly(entry);
            }

            if(tassembly != null) {
               rlist.add(tassembly);
            }
         }
      }

      Assembly[] rarr = new Assembly[rlist.size()];
      rlist.toArray(rarr);
      ArrayList<AssemblyRef> vrefs = new ArrayList<>(
         assemblyEntries.stream()
            .map(e -> new HashSet<>(Arrays.asList(finalVs.getViewDependings(e))))
            .reduce(new HashSet<>(), (set, a) -> {
               set.addAll(a);
               return set;
            }));
      Set<String> removed = new HashSet<>();

      for(int i = 0; i < names.size(); i++) {
         String name = names.get(i);
         String fname = fnames.get(i);
         VSAssembly assembly = assemblies[i];

         // there may be duplicates when grouped container is involved
         if(removed.contains(fname)) {
            continue;
         }

         removed.add(fname);

         if(vs.removeAssembly(name, fireEvent)) {
            ViewsheetInfo vinfo = vs.getViewsheetInfo();
            vinfo.setFilterID(assembly.getAbsoluteName(), null);
            vinfo.removeLocalID(name, true);

            RemoveVSObjectCommand command = new RemoveVSObjectCommand();
            command.setName(fname);

            if(assembly.getContainer() instanceof CurrentSelectionVSAssembly) {
               //If assembly is in selection container, send event to selection container
               // to refresh child object
               dispatcher.sendCommand(assembly.getContainer().getAbsoluteName(), command);
            }
            // remove in embedded vs
            else if(!fname.equals(name)) {
               dispatcher.sendCommand(fname.substring(0, fname.length() - name.length() - 1),
                                      command);
            }
            else {
               dispatcher.sendCommand(command);
            }

            // reexecute depending assemblies
            // if there are related selections, an execution will be triggered later.
            // dont run reset/execute here otherwise the selection condition will be missing
            // and the assemblies will be run twice.
            if(rarr.length > 0 && relatedSelections.isEmpty() && containsDepNames.contains(name)) {
               ChangedAssemblyList clist = new ChangedAssemblyList();
               box.reset(null, rarr, clist, false, false, null);
               execute(rvs, fname, uri, clist, dispatcher, false, true, names);
            }

            if(!replace) {
               // current selection supports remove child
               // when in embedded viewsheet
               if(assembly.getContainer() instanceof CurrentSelectionVSAssembly cass) {
                  // do not use absolute name
                  if(cass.removeAssembly(assembly.getName())) {
                     refreshAssemblies.add(cass.getAbsoluteName());
                  }
               }
               else {
                  for(Assembly assemblyItem : vs.getAssemblies()) {
                     if(!(assemblyItem instanceof ContainerVSAssembly container)) {
                        continue;
                     }

                     if(!container.removeAssembly(name)) {
                        continue;
                     }

                     refreshAssemblies.add(container.getAbsoluteName());

                     if(assembly instanceof ContainerVSAssembly removedContainer) {
                        if(removedContainer.getAssemblies().length > 0) {
                           String firstChildName = removedContainer.getAssemblies()[0];
                           List<String> children = new ArrayList<>();

                           Collections.addAll(children, container.getAssemblies());

                           children.add(firstChildName);
                           container.setAssemblies(children.toArray(new String[0]));
                        }
                     }

                     if(!(assemblyItem instanceof TabVSAssembly tab)) {
                        continue;
                     }

                     String[] tabAssemblies = tab.getAssemblies();

                     // for viewsheet performance, we don't refresh the assembly
                     // which is not the selected tab in tab assembly,
                     // so if we remove the selected assembly in tab, we should
                     // refresh the next selected assembly.
                     // see bug1302191571448
                     tab.setSelectedValue(tabAssemblies[0]);
                     loadTableLens(rvs, tabAssemblies[0], uri, dispatcher);

                     if(tabAssemblies.length <= 1) {
                        removeVSAssembly(rvs, uri, tab, dispatcher, false, true);

                        VSAssembly comp = tab.getViewsheet().getAssembly(tabAssemblies[0]);
                        comp.setZIndex(tab.getZIndex());
                        refreshAssemblies.add(comp.getAbsoluteName());
                     }
                     else {
                        refreshAssemblies.add(tab.getAbsoluteName());
                        VSAssembly comp = tab.getViewsheet().getAssembly(tabAssemblies[0]);
                        refreshAssemblies.add(comp.getAbsoluteName());
                     }
                  }
               }
            }

            if(assembly instanceof Viewsheet) {
               List<Assembly> objList = new ArrayList<>();
               VSEventUtil.appendEmbeddedChild((Viewsheet) assembly, objList, true, rvs);

               for(Assembly obj : objList) {
                  VSAssembly childAssembly = (VSAssembly) obj;
                  command = new RemoveVSObjectCommand();
                  command.setName(childAssembly.getAbsoluteName());
                  dispatcher.sendCommand(command);
               }
            }
            else if(assembly instanceof TabVSAssembly tab && layout) {
               layoutViewsheet(rvs, id, uri, dispatcher);
               String[] tabAssemblies = tab.getAssemblies();

               // move floatable children apart since layout would not move them
               for(int k = 0; k < tabAssemblies.length; k++) {
                  VSAssembly comp = tab.getViewsheet().getAssembly(tabAssemblies[k]);

                  if(comp instanceof FloatableVSAssembly) {
                     Point pos = comp.getPixelOffset();
                     comp.setPixelOffset(new Point(pos.x + (k * AssetUtil.defw), pos.y));
                  }

                  refreshAssemblies.add(tabAssemblies[k]);
                  loadTableLens(rvs, tabAssemblies[k], uri, dispatcher);
               }
            }
            else if(assembly instanceof GroupContainerVSAssembly && layout) {
               String[] children = ((GroupContainerVSAssembly) assembly).getAssemblies();
               Collections.addAll(refreshAssemblies, children);
            }
            else if(assembly instanceof DrillFilterVSAssembly && !replace) {
               needRefresh = true;
            }
         }
         else {
            MessageCommand command = new MessageCommand();
            command.setMessage(
               Catalog.getCatalog().getString("common.removeAssemblyFailed"));
            command.setType(MessageCommand.Type.WARNING);
            dispatcher.sendCommand(command);
         }
      }

      // reprocess associated assemblies
      if(refreshData && !relatedSelections.isEmpty()) {
         try {
            int hint = VSAssembly.OUTPUT_DATA_CHANGED;

            for(SelectionVSAssembly relatedSelection : relatedSelections) {
               execute(rvs, relatedSelection.getAbsoluteName(), uri, hint, dispatcher);
            }
         }
         catch(ConfirmDataException ex) {
            // do nothing, it doesn't need the confirm data exception
            // when remove assembly
         }
         catch(ScriptException ex) {
            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(exs != null) {
               exs.add(ex);
            }
         }
      }

      // refresh views dependings
      if(!replace) {
         for(AssemblyRef vref : vrefs) {
            AssemblyEntry entry = vref.getEntry();

            if(entry.isVSAssembly()) {
               try {
                  box.executeView(entry.getName(), true);
               }
               catch(ConfirmDataException ex) {
                  // do nothing, it doesn't need the confirm data exception
                  // when remove assembly
               }
               catch(ScriptException ex) {
                  List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

                  if(exs != null) {
                     exs.add(ex);
                  }
               }

               refreshAssemblies.add(entry.getAbsoluteName());
            }
         }
      }

      if(needRefresh) {
         AssetQuerySandbox wbox = box.getAssetQuerySandbox();
         wbox.setIgnoreFiltering(false);
         ChangedAssemblyList clist = createList(true, dispatcher, rvs, uri);
         refreshEmbeddedViewsheet(rvs, uri, dispatcher);
         box.resetRuntime();
         refreshViewsheet(rvs, id, uri, dispatcher, false, true, true, clist);
      }
      else {
         for(String name : refreshAssemblies) {
            refreshVSAssembly(rvs, name, dispatcher, true);
            VSAssembly assembly = vs.getAssembly(name);

            if(assembly != null && !assembly.isVisible() && assembly.getContainer() instanceof TabVSAssembly) {
               refreshVSAssembly(rvs, assembly.getContainer(), dispatcher);

               for(String child : ((TabVSAssembly) assembly.getContainer()).getAbsoluteAssemblies()) {
                  VSAssembly childAssembly = vs.getAssembly(child);

                  if(assembly.isEmbedded() && childAssembly != null) {
                     addDeleteVSObject(rvs, childAssembly, dispatcher);
                  }
                  else {
                     refreshVSAssembly(rvs, child, dispatcher);
                  }
               }
            }
         }
      }
   }

   public void execute(RuntimeViewsheet rvs, String name, String uri, int hint,
                       CommandDispatcher dispatcher)
      throws Exception
   {
      execute(rvs, name, uri, hint, true, dispatcher);
   }

   public void execute(RuntimeViewsheet rvs, String name, String uri, int hint,
                       boolean refreshData, CommandDispatcher dispatcher)
      throws Exception
   {
      execute(rvs, name, uri, null, hint, refreshData, dispatcher);
   }

   /**
    * Process the change of several assemblies at once, then execute what they changed. For an
    * event that knows every assembly it changed, so the rest of the viewsheet is left alone.
    *
    * @param names the top-level assemblies the event changed, including <tt>name</tt>.
    */
   public void execute(RuntimeViewsheet rvs, String name, String uri, Collection<String> names,
                       int hint, CommandDispatcher dispatcher)
      throws Exception
   {
      execute(rvs, name, uri, names, hint, true, dispatcher);
   }

   private void execute(RuntimeViewsheet rvs, String name, String uri, Collection<String> names,
                        int hint, boolean refreshData, CommandDispatcher dispatcher)
      throws Exception
   {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      ChangedAssemblyList clist = new ChangedAssemblyList();

      try {
         if(names == null) {
            box.get().processChange(name, hint, clist);
         }
         else {
            box.get().processChange(names, hint, clist);
         }
      }
      catch(ConfirmException e) {
         if(!waitForMV(e, rvs, dispatcher)) {
            throw e;
         }
      }

      try {
         execute(rvs, name, uri, clist, dispatcher, true, refreshData);
      }
      catch(ConfirmException e) {
         if(!waitForMV(e, rvs, dispatcher)) {
            throw e;
         }
      }
   }

   /**
    * Execute the changed assemblies and refresh them if necessary.
    */
   public void execute(RuntimeViewsheet rvs, String name, String uri,
                       ChangedAssemblyList clist, CommandDispatcher dispatcher,
                       boolean included) throws Exception
   {
      execute(rvs, name, uri, clist, dispatcher, included, true);
   }

   public void execute(RuntimeViewsheet rvs, String name, String uri,
                       ChangedAssemblyList clist, CommandDispatcher dispatcher,
                       boolean included, boolean refreshData) throws Exception
   {
      execute(rvs, name, uri, clist, dispatcher, included, refreshData, null);
   }

   // Telling charts to drop their old pictures first only pays off on a page with many charts.
   // The browser lays the whole page out for every chart that swaps its picture, so the cost
   // grows with (charts re-sent) x (charts on the page). Measured on a 28-chart dashboard: 16
   // (4 charts) took under a second either way, 64 (8 charts) took 7 s without it and 1 s with
   // it. A chart that keeps its old picture looks smoother, so a small update keeps it.
   static final int CHART_RELOAD_MIN_CHARTS = 2;
   static final int CHART_RELOAD_MIN_COST = 40;

   /**
    * Whether re-sending <tt>reloading</tt> of the <tt>total</tt> charts of a viewsheet is costly
    * enough that they should drop their old pictures before the new ones arrive.
    */
   static boolean isChartReloadCostly(int reloading, int total) {
      return reloading >= CHART_RELOAD_MIN_CHARTS &&
         (long) reloading * total >= CHART_RELOAD_MIN_COST;
   }

   /**
    * The charts that {@link #execute} is about to send again. These are the ones its loops send
    * through addDeleteVSObject, so every chart named here is followed by a new model.
    */
   static Set<String> getReloadingCharts(Viewsheet vs, String name, ChangedAssemblyList clist,
                                         boolean included, List<String> removed)
   {
      Set<String> names = new LinkedHashSet<>();

      for(List<AssemblyEntry> entries : List.of(clist.getDataList(), clist.getViewList())) {
         for(AssemblyEntry entry : entries) {
            String vname = entry.getAbsoluteName();

            if(clist.getProcessedList().contains(entry) ||
               removed != null && removed.contains(vname) ||
               !included && vname.equals(name))
            {
               continue;
            }

            VSAssembly assembly = vs.getAssembly(vname);

            if(assembly instanceof ChartVSAssembly && !AnnotationVSUtil.isAnnotation(assembly)) {
               names.add(vname);
            }
         }
      }

      return names;
   }

   /**
    * Tell every chart of the viewsheet that a refresh of the whole viewsheet is about to send it
    * again. Some events change a chart in one pass and then refresh the viewsheet in another, and
    * that second pass sends every chart, whether the first one named it or not.
    */
   public void sendChartReloading(RuntimeViewsheet rvs, CommandDispatcher dispatcher) {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null || rvs.hasEmbeddedAssembly()) {
         return;
      }

      Set<String> reloading = new LinkedHashSet<>();

      for(Assembly assembly : vs.getAssemblies(false)) {
         if(assembly instanceof ChartVSAssembly chart && !AnnotationVSUtil.isAnnotation(chart)) {
            reloading.add(chart.getAbsoluteName());
         }
      }

      if(isChartReloadCostly(reloading.size(), getChartCount(vs))) {
         for(String chart : reloading) {
            dispatcher.sendCommand(chart, new ChartReloadingCommand());
         }
      }
   }

   private static int getChartCount(Viewsheet vs) {
      int total = 0;

      for(Assembly assembly : vs.getAssemblies(true)) {
         if(assembly instanceof ChartVSAssembly) {
            total++;
         }
      }

      return total;
   }

   private void sendChartReloading(Viewsheet vs, String name, ChangedAssemblyList clist,
                                   boolean included, List<String> removed,
                                   CommandDispatcher dispatcher)
   {
      Set<String> reloading = getReloadingCharts(vs, name, clist, included, removed);

      if(reloading.isEmpty()) {
         return;
      }

      if(isChartReloadCostly(reloading.size(), getChartCount(vs))) {
         for(String chart : reloading) {
            dispatcher.sendCommand(chart, new ChartReloadingCommand());
         }
      }
   }

   /**
    * Execute the changed assemblies and refresh them if necessary.
    */
   public void execute(RuntimeViewsheet rvs, String name, String uri,
                       ChangedAssemblyList clist, CommandDispatcher dispatcher,
                       boolean included, boolean refreshData, List<String> removed)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(vs == null || box.isEmpty()) {
         return;
      }

      List<Object> processed = new ArrayList<>();
      // refreshData before executeView so the highlight uses the correct value
      List<AssemblyEntry> dataList = clist.getDataList();
      List<AssemblyEntry> viewList = clist.getViewList();
      Set<String> tableDataAssemblies = new HashSet<>();

      if(refreshData && !rvs.hasEmbeddedAssembly()) {
         sendChartReloading(vs, name, clist, included, removed, dispatcher);
      }

      for(AssemblyEntry entry : dataList) {
         String vname = entry.getAbsoluteName();
         VSAssembly assembly = vs.getAssembly(vname);

         // already processed? ignore it
         // if the assembly will be removed, do not fix its relation data.
         if(clist.getProcessedList().contains(entry) ||
            AnnotationVSUtil.isAnnotation(assembly) ||
            removed != null && removed.contains(vname))
         {
            continue;
         }

         if(refreshData) {
            // a list input is always sent in full by the AddVSObjectCommand that follows
            // (below or in the view loop), so don't also build and send a Refresh of it. The
            // Refresh would be flushed alone while executeView runs, sending the list twice.
            boolean addFollows = assembly instanceof ListInputVSAssembly &&
               (included || !vname.equals(name)) &&
               (viewList.contains(entry) || !processed.contains(vname)) &&
               !rvs.hasEmbeddedAssembly();
            refreshData(rvs, dispatcher, entry, uri, !addFollows);
         }

         if(assembly == null) {
            continue;
         }

         if((included || !vname.equals(name)) && !processed.contains(vname)) {
            // if it will be refreshed in the view loop, don't refresh it twice
            if(!viewList.contains(entry)) {
               addDeleteVSObject(rvs, assembly, dispatcher);
            }

            tableDataAssemblies.add(vname);
            processed.add(vname);
         }
      }

      Tool.mergeSort(viewList, new DependencyComparator(vs, true));

      for(AssemblyEntry entry : viewList) {
         // already processed? ignore it
         if(clist.getProcessedList().contains(entry) ||
            removed != null && removed.contains(entry.getAbsoluteName()))
         {
            continue;
         }

         String vname = entry.getAbsoluteName();
         VSAssembly assembly = vs.getAssembly(vname);

         if(assembly == null || AnnotationVSUtil.isAnnotation(assembly)) {
            continue;
         }

         // Fix Bug #22513. Because the call to refreshData() in the previous loop calls
         // refreshVSAssembly() and causes a VGraphPair to be created, we need to clear the cached
         // VGraphPair before calling executeView() so that a VGraphPair with the dynamic values
         // will be placed in the cache. If we can perform the refreshData() without generating a
         // VGraphPair, we should be able to remove this.
         box.get().clearGraph(entry.getAbsoluteName());

         box.get().executeView(entry.getAbsoluteName(), false);

         if(included || !vname.equals(name)) {
            if(refreshData) {
               addDeleteVSObject(rvs, assembly, dispatcher);
            }

            // @by davyc, for view, should also refresh children,
            // to make sure in client the enable is correct
            if(assembly instanceof ContainerVSAssembly) {
               addContainerVSObject(rvs, assembly, uri, dispatcher, processed);
            }
            else if(assembly instanceof Viewsheet) {
               Assembly[] assems = ((Viewsheet) assembly).getAssemblies(true);

               for(Assembly assem : assems) {
                  if(assem != null) {
                     addDeleteVSObject(rvs, (VSAssembly) assem, dispatcher);

                     if(!processed.contains(assem.getAbsoluteName())) {
                        tableDataAssemblies.add(assem.getAbsoluteName());
                        processed.add(assem.getAbsoluteName());
                     }
                  }
               }
            }

            if(!processed.contains(vname)) {
               tableDataAssemblies.add(vname);
               processed.add(vname);
            }
         }
      }

      // load table data after execute() so the dynamic values would be
      // updated already
      for(String vname : tableDataAssemblies) {
         if(!WizardRecommenderUtil.isWizardTempBindingAssembly(vname)) {
            // Bug 19946, dynamic format properties not applied on cached table
            // need to clear and re-create VSTableLens
            box.get().resetDataMap(vname);
            loadTableLens(rvs, vname, uri, dispatcher, refreshData);
         }
      }

      // the setActionVisible may be called in script so we refresh the info.
      // in the future, we may consider adding the dependency to clist to
      // refresh only necessary
      setPermission(rvs, rvs.getUser(), dispatcher);

      final UserMessage msg = Tool.getUserMessage();

      if(msg != null) {
         dispatcher.sendCommand(MessageCommand.fromUserMessage(msg));
      }
   }

   public void executeInfluencedHyperlinkAssemblies(Viewsheet vs,
                                                    CommandDispatcher dispatcher,
                                                    RuntimeViewsheet rvs,
                                                    String uri, List<String> group)
      throws Exception
   {
      Assembly[] assemblies = vs.getAssemblies();
      ChangedAssemblyList clist = createList(true, dispatcher, rvs, uri);

      // Iterate over all assemblies and for add to view list if they have
      // hyperlinks that "send selection parameters"
      for(Assembly ass : assemblies) {
         VSAssembly vass = (VSAssembly) ass;
         VSAssemblyInfo info = vass.getVSAssemblyInfo();
         Hyperlink[] links = VSUtil.getAllLinks(info, true);

         for(Hyperlink link : links) {
            if(link != null && link.isSendSelectionParameters()) {
               // bindable table exist in the processed selections?
               // ignore it, because the selection will handle it
               if(group != null && vass instanceof BindableVSAssembly) {
                  String tname = vass.getTableName();

                  if(tname != null && group.contains(tname)) {
                     break;
                  }
               }

               AssemblyEntry vref = vass.getAssemblyEntry();

               // clear the graph, because it is invalid(cancelled)
               if(vass instanceof ChartVSAssembly) {
                  rvs.getViewsheetSandbox().ifPresent(
                     b -> b.clearGraph(info.getAbsoluteName()));
               }

               if(!clist.getViewList().contains(vref)) {
                  clist.getViewList().add(vref);
               }

               break;
            }
         }
      }

      if(!clist.getViewList().isEmpty()) {
         execute(rvs, null, uri, clist, dispatcher, true);
      }
   }

   private void addContainerVSObject(RuntimeViewsheet rvs, VSAssembly assembly,
                                     String uri, CommandDispatcher dispatcher,
                                     List<Object> processed) throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         return;
      }

      List<Assembly> list = new ArrayList<>();
      Set<String> vsNames = new HashSet<>();
      VSEventUtil.getAssembliesInContainer(vs, assembly, list);

      for(Assembly assemblyItem : list) {
         VSAssembly child = (VSAssembly) assemblyItem;

         // Ensure that parent viewsheet assemblies are added before their children
         addContainerObjectParent(child, list, processed, vsNames, rvs, uri, dispatcher);
         addDeleteVSObject(rvs, child, dispatcher);

         if(!processed.contains(child.getAbsoluteName())) {
            loadTableLens(rvs, child.getAbsoluteName(), uri, dispatcher);
            processed.add(child);
         }
      }
   }

   private void addContainerObjectParent(VSAssembly child, List<Assembly> list,
                                         List<Object> processed, Set<String> vsNames,
                                         RuntimeViewsheet rvs, String uri,
                                         CommandDispatcher dispatcher) throws Exception
   {
      String vsName = child.getViewsheet().getVSAssemblyInfo().getAbsoluteName();

      if(vsName != null && !vsNames.contains(vsName)) {
         vsNames.add(vsName);

         for(Assembly assemblyItem : list) {
            VSAssembly assemblyItem0 = (VSAssembly) assemblyItem;

            if(assemblyItem0.getName().equals(vsName)) {
               addContainerObjectParent(assemblyItem0, list, processed, vsNames, rvs, uri, dispatcher);
               addDeleteVSObject(rvs, assemblyItem0, dispatcher);

               if(!processed.contains(assemblyItem0.getAbsoluteName())) {
                  loadTableLens(rvs, assemblyItem0.getAbsoluteName(), uri, dispatcher);
                  processed.add(assemblyItem0);
               }

               break;
            }
         }
      }

      if(child instanceof Viewsheet) {
         vsNames.add(child.getAbsoluteName());
      }
   }

   /**
    * Check the removed assemblies of new viewsheet and
    * update client side components for consistency.
    *
    * @param ovs old viewsheet
    * @param nvs new viewsheet
    * @param dispatcher command dispatcher
    */
   public void checkAndRemoveAssemblies(Viewsheet ovs,
                                        Viewsheet nvs,
                                        CommandDispatcher dispatcher)
   {
      final List<Assembly> newAssemblies = Arrays.asList(nvs.getAssemblies());
      final Assembly[] oldAssemblies = ovs.getAssemblies();

      for(Assembly oassembly : oldAssemblies) {
         final VSAssembly oldAssembly = (VSAssembly) oassembly;
         final VSAssembly newAssembly = nvs.getAssembly(oassembly.getName());
         final VSAssembly oldAssemblyContainer = oldAssembly.getContainer();

         if(newAssembly == null ||
            !newAssemblies.contains(oassembly) ||
            !Objects.equals(oldAssemblyContainer, newAssembly.getContainer()))
         {
            final RemoveVSObjectCommand command = new RemoveVSObjectCommand();
            command.setName(oldAssembly.getName());

            if(oldAssemblyContainer instanceof CurrentSelectionVSAssembly) {
               dispatcher.sendCommand(oldAssemblyContainer.getAbsoluteName(), command);
            }
            else {
               dispatcher.sendCommand(command);
            }

            // this probably isn't necessary since the embedded viewsheet itself will be removed
            // so nothing is listening to the remove commands.
            deleteEmbeddedViewsheetChildren(oldAssembly, dispatcher);
         }
      }
   }

   private void deleteEmbeddedViewsheetChildren(VSAssembly assembly,
                                                CommandDispatcher dispatcher)
   {
      if(!assembly.isEmbedded() || !(assembly instanceof Viewsheet)) {
         return;
      }

      List<Assembly> assemblies = new ArrayList<>();
      VSEventUtil.listEmbeddedAssemblies((Viewsheet) assembly, assemblies);

      for(Assembly embeddedAssembly : assemblies) {
         String name = embeddedAssembly.getAbsoluteName();
         RemoveVSObjectCommand command = new RemoveVSObjectCommand();
         command.setName(name);
         dispatcher.sendCommand(command);
      }
   }

   public void setPermission(RuntimeViewsheet rvs, Principal user,
                             CommandDispatcher dispatcher) throws Exception
   {
      SetPermissionsCommand command = new SetPermissionsCommand();
      command.setPermissions(getPermissions(rvs, user));
      dispatcher.sendCommand(command);
   }

   public Set<String> getPermissions(RuntimeViewsheet rvs, Principal user) throws Exception {
      Set<String> permissions = new HashSet<>();

      if(rvs.isRuntime()) {
         if(Boolean.parseBoolean(SreeEnv.getProperty("Viewsheet Toolbar Hidden"))) {
            permissions.add("Toolbar");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "AddBookmark", ResourceAction.READ)) {
            permissions.add("AddBookmark");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "BrowserBookmark", ResourceAction.READ)) {
            permissions.add("BrowserBookmark");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Print", ResourceAction.READ)) {
            permissions.add("PrintVS");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "SaveSnapshot", ResourceAction.READ)) {
            permissions.add("SaveSnapshot");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "HOME", ResourceAction.READ)) {
            permissions.add("Home");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "PageNavigation", ResourceAction.READ)) {
            permissions.add("PageNavigation");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Edit", ResourceAction.READ) ||
            !securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS))
         {
            permissions.add("Edit");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Export", ResourceAction.READ)) {
            permissions.add("ExportVS");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Import", ResourceAction.READ) ||
            !FormUtil.containsForm(rvs.getViewsheet(), true))
         {
            permissions.add("ImportXLS");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Zoom In", ResourceAction.READ)) {
            permissions.add("Zoom In");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Zoom Out", ResourceAction.READ)) {
            permissions.add("Zoom Out");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Email", ResourceAction.READ)) {
            permissions.add("Email");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Schedule", ResourceAction.READ) ||
            !securityEngine.checkPermission(user, ResourceType.SCHEDULER, "*", ResourceAction.ACCESS) ||
            !securityEngine.checkPermission(user, ResourceType.SCHEDULE_TASK_FOLDER, "/", ResourceAction.READ) ||
            VSUtil.hideActionsForHostAssets(rvs.getEntry(), user))
         {
            permissions.add("Schedule");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Refresh", ResourceAction.READ)) {
            permissions.add("Refresh");
         }

         String entryPath = rvs.getEntry().getScope() == AssetRepository.USER_SCOPE ?
            Tool.MY_DASHBOARD + "/" + rvs.getEntry().getPath() : rvs.getEntry().getPath();

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Social Sharing", ResourceAction.READ) ||
            !(securityEngine.checkPermission(user, ResourceType.REPORT, entryPath, ResourceAction.SHARE) ||
               VSUtil.isDefaultVSGloballyViewsheet(rvs.getEntry(), user)))
         {
            permissions.add("Social Sharing");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_ACTION, "Bookmark", ResourceAction.READ)) {
            permissions.add("AllBookmark");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_ACTION, "OpenBookmark", ResourceAction.READ)) {
            permissions.add("OpenBookmark");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_ACTION, "ShareBookmark", ResourceAction.READ)) {
            permissions.add("ShareBookmark");
         }

         if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET_ACTION, "ShareToAll", ResourceAction.READ)) {
            permissions.add("ShareToAll");
         }

         if(!securityEngine.checkPermission(user, ResourceType.PORTAL_TAB, "Report", ResourceAction.READ)) {
            permissions.add("PortalRepository");
         }

         if(securityEngine.checkPermission(user, ResourceType.REPORT, rvs.getEntry().getPath(),
                                   ResourceAction.WRITE))
         {
            permissions.add("Viewsheet_Write");
         }

         boolean profiling = user instanceof XPrincipal xUser && xUser.isProfiling() &&
            securityEngine.checkPermission(user, ResourceType.PROFILE, "*", ResourceAction.ACCESS);

         if(profiling) {
            permissions.add("Profiling");
         }

         final Viewsheet vs = rvs.getViewsheet();

         if(vs != null) {
            final VSAssemblyInfo vsAssemblyInfo = vs.getVSAssemblyInfo();
            permissions.addAll(vsAssemblyInfo.getActionNames());
         }
      }

      return permissions;
   }

   public void setExportType(RuntimeViewsheet rvs, CommandDispatcher dispatcher) {
      Viewsheet vs = rvs.getViewsheet();
      VSAssemblyInfo vsAssemblyInfo = vs.getVSAssemblyInfo();
      String[] allOptions = VSUtil.getExportOptions();
      ArrayList<String> options = new ArrayList<>();

      for(String eoption : allOptions) {
         if(vsAssemblyInfo.isActionVisible(eoption)) {
            options.add(eoption);
         }
      }

      SetExportTypesCommand command = new SetExportTypesCommand();
      command.setExportTypes(options.toArray(new String[0]));
      dispatcher.sendCommand(command);
   }

   public void setComposedDashboard(RuntimeViewsheet rvs, CommandDispatcher dispatcher) {
      Viewsheet vs = rvs.getViewsheet();

      if(vs.getViewsheetInfo().isComposedDashboard()) {
         dispatcher.sendCommand(new SetComposedDashboardCommand());
      }
   }

   private void refreshData(RuntimeViewsheet rvs, CommandDispatcher dispatcher,
                            AssemblyEntry entry, String uri, boolean sendRefresh)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(vs == null || box.isEmpty()) {
         return;
      }

      VSAssembly assembly = vs.getAssembly(entry.getAbsoluteName());

      if(assembly instanceof OutputVSAssembly) {
         // set link uri to output assembly info
         OutputVSAssemblyInfo oinfo = (OutputVSAssemblyInfo) assembly.getInfo();
         oinfo.setLinkURI(uri);

         try {
            box.get().executeOutput(entry);
         }
         catch(CancelledException e) {
            if(!isCard(assembly)) {
               throw e;
            }

            LOG.debug("The query of the card {} was cancelled", entry.getAbsoluteName(), e);

            // a newer request sends the card
            if(e instanceof ChangeCancelledException) {
               return;
            }

            // sent without numbers, as a text whose query was cancelled
            getSandbox(box.get(), entry.getAbsoluteName())
               .executeCancelledCardView(assembly.getName());
         }

         Object data = oinfo.getValue();

         if(data != null) {
            ((OutputVSAssembly) assembly).updateHighlight(
               box.get().getAllVariables(),
               box.get().getConditionAssetQuerySandbox(assembly.getViewsheet()));
         }
      }

      refreshVSAssembly(rvs, vs.getAssembly(entry.getAbsoluteName()), dispatcher, sendRefresh);
   }

   public void loadTableLens(RuntimeViewsheet rvs, String name, String uri,
                             CommandDispatcher dispatcher)
   {
      loadTableLens(rvs, name, uri, dispatcher, true);
   }

   private void loadTableLens(RuntimeViewsheet rvs, String name, String uri,
                              CommandDispatcher dispatcher, boolean refreshData)
   {
      try {
         Viewsheet vs = rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : vs.getAssembly(name);

         if(!(assembly instanceof TableDataVSAssembly)) {
            return;
         }

         VSAssemblyInfo info = assembly.getVSAssemblyInfo();

         if(!VSEventUtil.isVisible(rvs, assembly) && !info.isControlByScript() &&
            !(rvs.isRuntime() && (rvs.isTipView(name) ||
               rvs.isPopComponent(name))))
         {
            return;
         }

         int mode = 0;
         int num = 100;
         int start = ((TableDataVSAssembly) assembly).getLastStartRow();
         BaseTableService.loadTableData(rvs, name, mode, start, num, uri, dispatcher, refreshData);
      }
      catch(ChangeCancelledException e) {
         // only newer changes or queries cancelled its query and one of them loads it, skip it
         // but go on with the request's other tables. Any other cancel stops the request (#78024)
         LOG.debug("Loading {} skipped, cancelled by a newer request", name, e);
      }
      catch(ExpiredSheetException | CancelledException | ConfirmException | MessageException |
            ColumnNotFoundException e)
      {
         throw e;
      }
      catch(ScriptException e) {
         List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

         if(exs != null) {
            exs.add(e);
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to load the table data", ex);
         sendMessage(ex.getMessage(), MessageCommand.Type.ERROR, dispatcher);
      }
   }

   private void updateExternalUrl(RuntimeViewsheet rvs, CommandDispatcher dispatcher,
                                  AssemblyEntry entry, String linkUri)
   {
      List<TextVSAssembly> targets = Arrays.stream(rvs.getViewsheet().getAssemblies(true))
         .filter(TextVSAssembly.class::isInstance)
         .map(TextVSAssembly.class::cast)
         .filter(a -> ((TextVSAssemblyInfo) a.getVSAssemblyInfo()).isUrl())
         .toList();

      if(!targets.isEmpty()) {
         try {
            UpdateExternalUrlCommand command = new UpdateExternalUrlCommand();
            command.setName(entry.getAbsoluteName());
            command.setUrl(
               linkUri + "api/vs/external?vs=" + URLEncoder.encode(rvs.getID(), StandardCharsets.UTF_8) +
                  "&assembly=" + URLEncoder.encode(entry.getAbsoluteName(), StandardCharsets.UTF_8));

            for(TextVSAssembly target : targets) {
               dispatcher.sendCommand(target.getAbsoluteName(), command);
            }
         }
         catch(Exception e) {
            LOG.error("Failed to send update external URL command", e);
         }
      }
   }

   /**
    * Dispatch event to trigger ViewsheetScope script execution.
    * @param event event provide event source, type and other properties.
    */
   public void dispatchEvent(ScriptEvent event, CommandDispatcher dispatcher, RuntimeViewsheet rvs) {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      Viewsheet vs = box.get().getViewsheet();
      ViewsheetScope vsscope = box.get().getScope();
      vsscope.addVariable("event" , event);
      String onload = vs.getViewsheetInfo().getOnLoad();

      if(vs.getViewsheetInfo().isScriptEnabled() &&
         onload != null && !onload.trim().isEmpty())
      {
         TitleScript titleScript = box.get().beginTitleScript(TitleWriter.Kind.ON_LOAD);

         try {
            vsscope.execute(onload, ViewsheetScope.VIEWSHEET_SCRIPTABLE);
         }
         catch(Exception ex) {
            if(LOG.isDebugEnabled()) {
               LOG.debug("Failed to execute viewsheet script", ex);
            }
            else {
               LOG.warn("Failed to execute viewsheet script: {}", ex.getMessage());
            }

            CoreTool.addUserMessage(ex.getMessage());
         }
         finally {
            box.get().endTitleScript(titleScript);
         }

         Set<AssemblyRef> refs = new HashSet<>();
         VSUtil.getReferencedAssets(onload, refs, vs, null);

         // refresh modified components
         for(AssemblyRef ref : refs) {
            String name = ref.getEntry().getName();
            boolean contained = vs.containsAssembly(name);

            if(contained) {
               VSAssembly assembly = vs.getAssembly(name);

               try {
                  parameterService.refreshTextParameters(rvs, assembly);
                  RefreshVSObjectCommand command = new RefreshVSObjectCommand();
                  command.setInfo(objectModelService.createModel(assembly, rvs));
                  command.setWizardTemporary(assembly.isWizardTemporary());
                  dispatcher.sendCommand(command);
               }
               catch(Exception exception) {
                  LOG.warn(
                     "Unable to to trigger script execution", exception);
               }
            }
         }
      }

      vsscope.removeVariable("event");
   }

   private boolean shouldApplyTheSelection(boolean canApplySelectFirst, VSAssembly assembly) {
      boolean openVS = Boolean.TRUE.equals(VSUtil.OPEN_VIEWSHEET.get());

      if(assembly == null || !canApplySelectFirst || !openVS) {
         return false;
      }

      if(assembly.getVSAssemblyInfo() instanceof SelectionVSAssemblyInfo) {
         if(!((SelectionVSAssemblyInfo) assembly.getVSAssemblyInfo()).isSelectFirstItem()) {
            return false;
         }
      }

      if(assembly instanceof SelectionListVSAssembly selectionList) {
         SelectionListVSAssemblyInfo selectionListInfo = selectionList.getSelectionListInfo();

         return (selectionList.getStateSelectionList() == null ||
            selectionList.getStateSelectionList().getSelectionValueCount() == 0) &&
            selectionListInfo.getSelectionList() != null &&
            selectionListInfo.getSelectionList().getSelectionValueCount() > 0;
      }
      else if(assembly instanceof SelectionTreeVSAssembly selectionTree) {
         SelectionTreeVSAssemblyInfo selectionTreeInfo = selectionTree.getSelectionTreeInfo();

         return (selectionTree.getStateSelectionList() == null ||
            selectionTree.getStateSelectionList().getSelectionValueCount() == 0) &&
            selectionTreeInfo.getCompositeSelectionValue() != null &&
            selectionTreeInfo.getCompositeSelectionValue().getSelectionList() != null &&
            selectionTreeInfo.getCompositeSelectionValue().getSelectionList().getSelectionValueCount() > 0;
      }

      return false;
   }

   private ProcessSheetResult handleOpenedSheet(String id, String eid, String execSessionId,
                                                String vsID, String bookmarkIndex, String drillFrom,
                                                AssetEntry entry, boolean viewer, String uri,
                                                VariableTable variables, OpenViewsheetEvent event,
                                                CommandDispatcher dispatcher, Principal user)
      throws Exception
   {
      Cluster cluster = this.cluster;

      if(viewsheetService.isLocal(id)) {
         return doHandleOpenedSheet(
            id, eid, execSessionId, vsID, bookmarkIndex, drillFrom, entry, viewer, uri, variables,
            event, dispatcher, user);
      }
      else {
         ProcessSheetResult result = viewsheetService.affinityCall(id, new HandleOpenSheetTask(
            id, eid, execSessionId, vsID, bookmarkIndex, drillFrom, entry, viewer, uri, variables,
            event, user));

         // Bug #77188: re-publish on this (caller's) thread any UserMessage that was raised on
         // the remote node that actually ran HandleOpenSheetTask.call(), so that
         // EventAspect.sendUserMessage() -- which reads Tool.getUserMessages(type) on this same
         // thread after the whole @MessageMapping handler returns -- finds it instead of nothing.
         republishUserMessages(result == null ? null : result.getUserMessages());

         return result;
      }
   }

   /**
    * Bug #77188: re-publish, on the calling thread, a list of {@link UserMessage}s that were
    * harvested on a different thread (typically a remote Ignite-affinity node, via
    * {@link HandleOpenSheetTask#harvestUserMessages()}). Must run before the enclosing
    * {@code @MessageMapping} handler returns, since {@code EventAspect.sendUserMessage()} reads
    * {@code Tool.getUserMessages(type)} on this same thread immediately afterward.
    */
   static void republishUserMessages(List<UserMessage> messages) {
      if(messages != null) {
         for(UserMessage message : messages) {
            Tool.addUserMessage(message);
         }
      }
   }

   private ProcessSheetResult doHandleOpenedSheet(String id, String eid, String execSessionId,
                                                  String vsID, String bookmarkIndex,
                                                  String drillFrom, AssetEntry entry,
                                                  boolean viewer, String uri,
                                                  VariableTable variables, OpenViewsheetEvent event,
                                                  CommandDispatcher dispatcher, Principal user)
      throws Exception
   {
      RuntimeViewsheet rvs2 = null;
      RuntimeViewsheet rvs;

      try {
         rvs = viewsheetService.getViewsheet(id, user); //race condition? hits as expires
      }
      catch(Exception e) {
         LoggerFactory.getLogger(getClass()).warn("Missing viewsheet {}", id, new Exception("Stack trace"));
         id = viewsheetService.openViewsheet(entry, user, viewer);
         rvs = viewsheetService.getViewsheet(id, user);
      }

      //runtime viewsheet has already been disposed
      if(rvs.getViewsheet() == null) {
         return null;
      }

      //manually add to header inside proxy
      final MessageAttributes messageAttributes = MessageContextHolder.getMessageAttributes();
      final StompHeaderAccessor headerAccessor = messageAttributes.getHeaderAccessor();

      if(headerAccessor.getNativeHeader("sheetRuntimeId") == null) {
         headerAccessor.setNativeHeader("sheetRuntimeId", id);
      }

      if(runtimeViewsheetRef != null) {
         runtimeViewsheetRef.setRuntimeId(id);
      }

      if(vsID != null) {
         rvs2 = viewsheetService.getViewsheet(vsID, user);
      }

      ChangedAssemblyList clist = createList(true, event, dispatcher, null, uri);

      String fullScreenId = event.getFullScreenId();

      if(fullScreenId != null && fullScreenId.length() > 0) {
         rvs.getEntry().setProperty("bookmarkIndex", bookmarkIndex);
         // optimization, this shouldn't be needed for new vs since the
         // RuntimeViewsheet cstr calls updateVSBookmark through setEntry
         rvs.updateVSBookmark();
         // @by davyc, if full screen viewsheet, keep its variables
         // fix bug1366833082660
         VariableTable temp = rvs.getViewsheetSandbox()
            .map(ViewsheetSandbox::getVariableTable).orElse(null);

         if(temp != null) {
            temp.addAll(variables);
         }

         variables = temp;
      }

      VSEventUtil.syncEmbeddedTableVSAssembly(rvs.getViewsheet());
      rvs.setEmbeddedID(eid);
      rvs.setExecSessionID(execSessionId);

      // if opened for editing from a viewer vs, copy the current viewer vs so
      // editing starts from the same state as the viewer
      if(rvs2 != null) {
         Viewsheet sheet = rvs2.restoreViewsheet();
         //if opened for editing from viewer vs, clear layout position and size
         sheet.clearLayoutState();
         rvs.setViewsheet(sheet);
      }

      // @by changhongyang 2017-10-12, when opening the autosaved copy, set the save point so that
      // the viewsheet is indicated to be modified
      if(event.isOpenAutoSaved() || event.isConfirmed()) {
         rvs.setSavePoint(-1);
      }

      ChangedAssemblyList.ReadyListener rlistener = clist.getReadyListener();
      rvs.setSocketSessionId(dispatcher.getSessionId());
      rvs.setSocketUserName(dispatcher.getUserName());
      SetRuntimeIdCommand runtimeIdCommand = new SetRuntimeIdCommand(id, getPermissions(rvs, user));
      // Feature #85352: the host's theme goes onto this runtime's copy before the first refresh
      runtimeIdCommand.setThemeIgnoredClassic(applyEmbedTheme(rvs, event));
      dispatcher.sendCommand(null, runtimeIdCommand);
      setExportType(rvs, dispatcher);
      setComposedDashboard(rvs, dispatcher);

      // embed web component
      if(event.getEmbedAssemblyName() != null) {
         Viewsheet vs = rvs.getViewsheet();

         if(vs != null && !vs.containsAssembly(event.getEmbedAssemblyName())) {
            throw new RuntimeException("Assembly does not exist: " + event.getEmbedAssemblyName());
         }

         EmbedAssemblyInfo embedAssemblyInfo = new EmbedAssemblyInfo();
         embedAssemblyInfo.setAssemblyName(event.getEmbedAssemblyName());
         embedAssemblyInfo.setAssemblySize(event.getEmbedAssemblySize());
         embedAssemblyInfo.setHideChartTitle(event.isEmbedHideChartTitle());
         rvs.putEmbedAssemblyInfo(event.getEmbedAssemblyName(), embedAssemblyInfo);
      }

      if(event.isEmbed()) {
         boolean scaleToScreen = "true".equals(variables.get("__scaleToScreen__"));

         if(scaleToScreen) {
            Viewsheet vs = rvs.getViewsheet();
            ViewsheetInfo info = vs.getViewsheetInfo();
            info.setScaleToScreen(true);
            info.setFitToWidth(false);
         }
      }

      if(rlistener != null) {
         rlistener.setRuntimeSheet(rvs);
         rlistener.setID(id);
      }

      Set<String> scopied = new HashSet<>();
      Optional<ViewsheetSandbox> vbox = rvs.getViewsheetSandbox();
      Optional<AssetQuerySandbox> box = vbox.map(ViewsheetSandbox::getAssetQuerySandbox);

      if(vbox.isPresent()) {
         executeVariablesQuery(rvs, vbox.get());
      }

      // drilldown vs inherit selections from source
      if(drillFrom != null) {
         RuntimeViewsheet ovs = viewsheetService.getViewsheet(drillFrom, user);

         if(ovs != null) {
            Optional<ViewsheetSandbox> ovbox = ovs.getViewsheetSandbox();
            VSEventUtil.copySelections(ovs.getViewsheet(), rvs.getViewsheet(), scopied);

            if(!scopied.isEmpty()) {
               // in case calendar changed from single to double
               rvs.getViewsheet().layout();
            }

            if(box.isPresent() && ovbox.isPresent()) {
               vbox.ifPresent(b -> b.setPViewsheet(ovbox.get().getScope()));
            }
         }

         if(box.isPresent()) {
            // replace all drilldown variables so they don't accumulate
            variables.remove("drillfrom");
         }
      }

      if(variables != null && box.isPresent()) {
         Enumeration<String> iter = variables.keys();

         while(iter.hasMoreElements()) {
            String key = iter.nextElement();
            Object val = variables.get(key);
            box.get().getVariableTable().put(key, val);
         }

         vbox.ifPresent(ViewsheetSandbox::resetRuntime);
      }

      List<String> ids = null;

      if(eid != null) {
         RuntimeViewsheet prvs = viewsheetService.getViewsheet(eid, user);

         if(prvs != null) {
            Viewsheet parent = prvs.getViewsheet();
            parent.addChildId(id);

            ids = parent.getChildrenIds();

            // use parent viewsheet to refresh viewsheet
            RuntimeViewsheet crvs = viewsheetService.getViewsheet(id, user);
            Viewsheet embed = VSEventUtil.getViewsheet(parent,
                                                       crvs.getEntry());
            updateViewsheet(embed, crvs, dispatcher);
         }
      }

      SheetExtensionSupport.get().onRefresh(rvs, event.getExtensionAttributes(),
                                            event.getMaxModeSize());

      try {
         refreshViewsheet(rvs, id, uri, event.getWidth(), event.getHeight(),
                          event.isMobile(),
                          event.getUserAgent(), event.isDisableParameterSheet(), dispatcher,
                          true, false, false, clist, scopied, variables, event.isManualRefresh(),
                          false, true);
      }
      catch(ConfirmException e) {
         if(!waitForMV(e, rvs, dispatcher)) {
            throw e;
         }
      }

      if(ids != null) {
         SetVSEmbedCommand command = new SetVSEmbedCommand();
         command.setIds(ids);
         dispatcher.sendCommand(command);
      }

      boolean auditFinish = true;

      if(id != null) {
         auditFinish = processSheet(rvs, event, uri, dispatcher, rvs.getAssetRepository(), user);
      }

      return new ProcessSheetResult(id, auditFinish);
   }

   private boolean processSheet(RuntimeViewsheet rvs, OpenViewsheetEvent event, String linkUri,
                                CommandDispatcher dispatcher, AssetRepository assetRepository,
                                Principal principal) throws Exception {
      boolean auditFinish = true;

      if(rvs.getViewsheet() == null) {
         LOG.warn(Catalog.getCatalog().getString("portal.viewsheetClosedAfterOpening", rvs.getID()));
         return false;
      }

      setExportType(rvs, dispatcher);
      setPermission(rvs, principal, dispatcher);

      if(event.getBookmarkName() != null && event.getBookmarkUser() != null) {
         IdentityID bookmarkUser = IdentityID.getIdentityIDFromKey(event.getBookmarkUser());
         VSBookmarkInfo openedBookmark = rvs.getOpenedBookmark();

         // Bug #66887, only open bookmark if it's different from the currently opened bookmark
         // prevents the default bookmark from loading twice
         if(openedBookmark == null ||
            !(Tool.equals(openedBookmark.getName(), event.getBookmarkName()) &&
               Tool.equals(openedBookmark.getOwner(), bookmarkUser)))
         {
            // need to use an event to invoke VSBookmarkService.processBookmark() to break circular
            // dependency between CoreLifecycleService and VSBookmarkService
            ProcessBookmarkEvent bookmarkEvent = new ProcessBookmarkEvent(
               this, rvs.getID(), rvs, linkUri, principal, event.getBookmarkName(),
               bookmarkUser, event, dispatcher);
            eventPublisher.publishEvent(bookmarkEvent);
         }
      }

      if(rvs != null) {
         auditFinish = rvs.getViewsheetSandbox().map(this::shouldAuditFinish).orElse(false);

         if(event.getPreviousUrl() != null) {
            rvs.setPreviousURL(event.getPreviousUrl());
         }
         // drill from exist? it is the previous viewsheet
         else if(event.getDrillFrom() != null) {
            RuntimeViewsheet drvs =
               viewsheetService.getViewsheet(event.getDrillFrom(), principal);
            AssetEntry dentry = drvs.getEntry();
            String didentifier = dentry.toIdentifier();
            String purl = linkUri + "app/viewer/view/" + didentifier +
               "?rvid=" + event.getDrillFrom();
            rvs.setPreviousURL(purl);
         }

         String url = rvs.getPreviousURL();

         if(url != null) {
            SetPreviousUrlCommand command = new SetPreviousUrlCommand();
            command.setPreviousUrl(url);
            dispatcher.sendCommand(command);
         }

         VSModelTrapContext context = new VSModelTrapContext(rvs, dataSourceRegistry, true);

         if(context.isCheckTrap()) {
            context.checkTrap(null, null);
            DataRef[] refs = context.getGrayedFields();

            if(refs.length > 0) {
               DataRefModel[] refsModel = new DataRefModel[refs.length];

               for(int i = 0; i < refs.length; i++) {
                  refsModel[i] = dataRefModelFactoryService.createDataRefModel(refs[i]);
               }

               SetGrayedOutFieldsCommand command = new SetGrayedOutFieldsCommand(refsModel);
               dispatcher.sendCommand(command);
            }
         }

         Viewsheet vs = rvs.getViewsheet();
         Assembly[] assemblies = vs.getAssemblies();

         // fix bug1309250160380, fix AggregateInfo for CrosstabVSAssembly
         for(Assembly assembly : assemblies) {
            if(assembly instanceof CrosstabVSAssembly) {
               VSEventUtil.fixAggregateInfo(
                  (CrosstabVSAssembly) assembly, rvs, assetRepository, principal);
            }
         }

         // fix z-index. flash may use a different z-index structure so we should eliminate
         // duplicate values (which may happen for group containers).
         vsCompositionService.shrinkZIndex(vs, dispatcher);
      }

      return auditFinish;
   }

   private boolean shouldAuditFinish(ViewsheetSandbox viewsheetSandbox) {
      try {
         Viewsheet vs = viewsheetSandbox.getViewsheet();
         ViewsheetInfo vsInfo = vs == null ? null : vs.getViewsheetInfo();

         if(vsInfo != null && vsInfo.isDisableParameterSheet()) {
            return true;
         }

         return shouldAuditFinish0(viewsheetSandbox);
      }
      catch(Exception e) {
         // In case there are any issues/errors in checking the Variables for
         // this Viewsheet, just swallow the exception and continue on with the
         // previous logic. There is no reason to display this error to the end-user.
      }

      return true;
   }

   private boolean shouldAuditFinish0(ViewsheetSandbox viewsheetSandbox) {
      VariableTable vars = new VariableTable();
      AssetQuerySandbox abox = viewsheetSandbox.getAssetQuerySandbox();
      UserVariable[] params = abox.getAllVariables(vars);

      if(params != null && params.length > 0) {
         return false;
      }

      ViewsheetSandbox[] sandboxes = viewsheetSandbox.getSandboxes();

      if(sandboxes != null) {
         for(ViewsheetSandbox sandbox : sandboxes) {
            if(viewsheetSandbox == sandbox) {
               continue;
            }

            if(!shouldAuditFinish0(sandbox)) {
               return false;
            }
         }
      }

      return true;
   }

   private void executeVariablesQuery(RuntimeViewsheet rvs, ViewsheetSandbox vbox)
      throws Exception
   {
      Viewsheet vs = vbox.getViewsheet();
      List<DataVSAssembly> dataObjs = getDataVSAssemblies(vs);

      for(DataVSAssembly dassembly : dataObjs) {
         String tName = dassembly.getTableName();
         UserVariable[] vars = dassembly.getAllVariables();

         if(tName == null) {
            continue;
         }

         RuntimeWorksheet rws = dassembly.isEmbedded() ?
            VSUtil.getRuntimeWorksheet(dassembly.getViewsheet(), vbox) :
            rvs.getRuntimeWorksheet();

         if(rws == null) {
            continue;
         }

         for(UserVariable uuvar : vars) {
            if(uuvar.getChoiceQuery() == null) {
               continue;
            }

            String cname = uuvar.getChoiceQuery();
            String[] pair = Tool.split(uuvar.getChoiceQuery(), "]:[", false);

            if(pair != null && pair.length > 1) {
               tName = pair[0];
               cname = pair[pair.length - 1];
            }

            ColumnRef dataRef;

            // for calc table, map cell name to column name
            if(dassembly instanceof CalcTableVSAssembly) {
               dataRef = new ColumnRef(new AttributeRef(
                  VSUtil.getCalcTableColumnNameFromCellName(cname, (CalcTableVSAssembly) dassembly)));
            }
            else {
               dataRef = new ColumnRef(new AttributeRef(cname));
            }

            BrowseDataController browseDataCtrl = new BrowseDataController();
            browseDataCtrl.setColumn(dataRef);
            browseDataCtrl.setName(tName);

            final BrowseDataModel data = browseDataCtrl.process(rws.getAssetQuerySandbox());
            uuvar.setValues(data.values());
            uuvar.setChoices(data.values());
            uuvar.setDataTruncated(data.dataTruncated());
            uuvar.setExecuted(true);
         }
      }
   }

   private void updateViewsheet(Viewsheet source, RuntimeViewsheet rtarget,
                                CommandDispatcher dispatcher) throws Exception
   {
      Viewsheet target = rtarget.getViewsheet();

      if(target == null) {
         return;
      }

      Assembly[] assemblies = target.getAssemblies();
      // sort assemblies, first copy container, then copy child, so
      // the container's selection and child visible will be correct
      // fix bug1257130820064
      Arrays.sort(assemblies, new Comparator<>() {
         @Override
         public int compare(Assembly obj1, Assembly obj2) {
            if(!(obj1 instanceof VSAssembly ass1) || !(obj2 instanceof VSAssembly ass2)) {
               return 0;
            }

            if(isParent(ass1, ass2)) {
               return 1;
            }
            else if(isParent(ass2, ass1)) {
               return -1;
            }

            return 0;
         }

         private boolean isParent(VSAssembly child, VSAssembly parent) {
            VSAssembly p = child.getContainer();

            while(p != null) {
               if(p == parent) {
                  return true;
               }

               p = p.getContainer();
            }

            return false;
         }
      });

      for(Assembly assemblyObj : assemblies) {
         VSAssembly assembly = (VSAssembly) assemblyObj;
         String name = assembly.getName();
         VSAssembly nassembly = source == null ? null : source.getAssembly(name);

         target.removeAssembly(assembly.getAbsoluteName(), false, true);

         if(nassembly != null) {
            VSAssembly cassembly = (VSAssembly) nassembly.clone();

            // @by cehnw, fix bug1258511736132.
            // Embedd viewsheet's assemblies visible property is runtime's.
            // When the embedd viewsheet is drilled, the opened viewsheet's
            // component is cloned from the parent, it could be wrong.
            // I fixed visible property according to the original viewsheet.
            VSAssemblyInfo info = assembly.getVSAssemblyInfo();

            if((info.getVisibleValue().equals("" + VSAssembly.ALWAYS_SHOW) ||
               "show".equals(info.getVisibleValue())) && info.isVisible()) {
               cassembly.getVSAssemblyInfo().setVisible(true);
            }

            target.addAssembly(cassembly, false, false);

            if(!assembly.getVSAssemblyInfo().equals(
               cassembly.getVSAssemblyInfo())) {
               refreshVSAssembly(rtarget, cassembly, dispatcher);
            }
         }
      }
   }

   private List<DataVSAssembly> getDataVSAssemblies(Viewsheet vs) {
      List<DataVSAssembly> dataObjs = new ArrayList<>();

      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly instanceof Viewsheet) {
            dataObjs.addAll(getDataVSAssemblies((Viewsheet) assembly));
         }

         if(assembly instanceof DataVSAssembly) {
            dataObjs.add((DataVSAssembly) assembly);
         }
      }

      return dataObjs;
   }

   private final VSObjectModelFactoryService objectModelService;
   private final ViewsheetService viewsheetService;
   private final VSLayoutService vsLayoutService;
   private final ParameterService parameterService;

   private final VSCompositionService vsCompositionService;
   private final DataRefModelFactoryService dataRefModelFactoryService;
   @Nullable
   private final RuntimeViewsheetRef runtimeViewsheetRef;
   private final ApplicationEventPublisher eventPublisher;
   private final LicenseManager licenseManager;
   private final SecurityEngine securityEngine;
   private final Cluster cluster;
   private final DataSourceRegistry dataSourceRegistry;
   private static final Logger LOG = LoggerFactory.getLogger(CoreLifecycleService.class);

   /**
    * Comparator for sorting tabs before other assemblies but after annotations
    */
   protected static final class TabAnnotationComparator extends AnnotationComparator {
      TabAnnotationComparator() {
         super(true);
         this.asc = true;
      }

      @Override
      public int compare(Assembly a, Assembly b) {
         int comp = super.compare(a, b);

         if(comp == 0 && a != null && b != null) {
            AssemblyInfo ainfo = a.getInfo();
            AssemblyInfo binfo = b.getInfo();

            if(ainfo instanceof TabVSAssemblyInfo) {
               comp = asc ? -1 : 1;
            }
            else if(binfo instanceof TabVSAssemblyInfo) {
               comp = asc ? 1 : -1;
            }
         }

         return comp;
      }

      private final boolean asc;
   }

   private class ReadyListener
      implements ChangedAssemblyList.ReadyListener, Serializable
   {
      ReadyListener(ChangedAssemblyList clist, CommandDispatcher dispatcher,
                    RuntimeViewsheet rvs, String uri)
      {
         this(clist, 0, 0, dispatcher, rvs, uri);
      }
      /**
       * Create a ready listener.
       */
      ReadyListener(ChangedAssemblyList clist, int width, int height,
                    CommandDispatcher dispatcher, RuntimeViewsheet rvs, String uri)
      {
         super();
         this.clist = clist;
         this.width = width;
         this.height = height;
         this.dispatcher = dispatcher;
         this.rvs = rvs;
         this.uri = uri;
      }

      /**
       * Get the changed assembly list.
       * @return the changed assembly list.
       */
      public ChangedAssemblyList getList() {
         return clist;
      }

      /**
       * Get the asset command.
       * @return the asset command.
       */
      public CommandDispatcher getDispatcher() {
         return dispatcher;
      }

      /**
       * Set the runtime sheet.
       * @param rs the specified runtime sheet.
       */
      @Override
      public void setRuntimeSheet(RuntimeSheet rs) {
         this.rvs = (RuntimeViewsheet) rs;
      }

      /**
       * Get the runtime sheet.
       * @return the runtime sheet if any, <tt>null</tt> otherwise.
       */
      @Override
      public RuntimeSheet getRuntimeSheet() {
         return this.rvs;
      }

      /**
       * Set whether to initialize grid.
       * @param grid <tt>true</tt> to initialize grid, <tt>false</tt> otherwise.
       */
      @Override
      public void setInitingGrid(boolean grid) {
         this.grid = grid;
      }

      /**
       * Check if should initing grid.
       * @return <tt>true</tt> if should initing grid, <tt>false</tt> otherwise.
       */
      @Override
      public boolean isInitingGrid() {
         return grid;
      }

      /**
       * Get the viewsheet id.
       * @return the viewsheet id of the list.
       */
      @Override
      public String getID() {
         return id;
      }

      /**
       * Set the viewsheet id to the list.
       * @param id the specified viewsheet id.
       */
      @Override
      public void setID(String id) {
         this.id = id;
      }

      /**
       * Triggered when more assembly gets ready.
       */
      @Override
      public void onReady() throws Exception {
         try {
            onReady0();
         }
         catch(Exception ex) {
            // ignore if the runtime viewsheet has been disposed
            if(rvs != null && rvs.getViewsheet() != null) {
               throw ex;
            }
            else {
               LOG.debug("Runtime viewsheet disposed", ex);
            }
         }
      }

      private void onReady0() throws Exception {
         if(!inited) {
            Viewsheet sheet = rvs.getViewsheet();

            if(grid && sheet != null) {
               sheet.setLastSize(sheet.getPixelSize());
               InitGridCommand command = new InitGridCommand();
               command.setViewsheetId(id);
               command.setEntry(rvs.getEntry());
               command.setIniting(false);
               command.setEditable(rvs.isEditable());
               command.setLockOwner(rvs.getLockOwner());
               command.setViewSize(new Dimension(width, height));
               command.setHasSharedFilters(!sheet.getViewsheetInfo().getFilterIDs().isEmpty());
               dispatcher.sendCommand(command);
            }

            inited = true;
         }

         List<AssemblyEntry> ready = clist.getReadyList();
         List<AssemblyEntry> processed = clist.getProcessedList();
         List<AssemblyEntry> pending = clist.getPendingList();

         while(!ready.isEmpty()) {
            AssemblyEntry entry = ready.removeFirst();
            process(entry);

            if(!processed.contains(entry)) {
               processed.add(entry);
            }

            pending.remove(entry);
         }

         while(!pending.isEmpty()) {
            AssemblyEntry entry = pending.removeFirst();
            String vname = entry.getAbsoluteName();
            Viewsheet vs = rvs.getViewsheet();
            VSAssembly assembly = vs.getAssembly(vname);
            // @by: ChrisSpagnoli bug1412261632374 #2 2014-10-10
            // It is possible for client to send VSLayoutEvent with an assembly
            // which has since been deleted.  So, check for null before proceeding.
            if(assembly != null) {
               addDeleteVSObject(rvs, assembly, dispatcher);
            }
         }
      }

      /**
       * Process an assembly.
       * @param entry the specified assembly.
       */
      private void process(AssemblyEntry entry) throws Exception {
         if(rvs == null || rvs.isDisposed()) {
            return;
         }

         Viewsheet vs = rvs.getViewsheet();
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isEmpty()) {
            return;
         }

         String vname = entry.getAbsoluteName();

         box.get().lockRead();

         try {
            VSAssembly assembly = vs.getAssembly(vname);

            if(assembly == null) {
               return;
            }

            boolean canApplySelectFirst = false;

            if(assembly.getVSAssemblyInfo() instanceof SelectionVSAssemblyInfo) {
               if(!((SelectionVSAssemblyInfo) assembly.getVSAssemblyInfo()).isSelectFirstItem()) {
                  canApplySelectFirst = true;
               }
            }

            box.get().executeView(entry.getAbsoluteName(), false);

            // execute view will execute the selection script,
            // process selected states change after set select the first item.
            if(shouldApplyTheSelection(canApplySelectFirst, assembly)) {
               ChangedAssemblyList list = createList(true, dispatcher, rvs, uri);
               box.get().processChange(assembly.getAbsoluteName(), VSAssembly.OUTPUT_DATA_CHANGED, list);
               execute(rvs, assembly.getName(), uri, list, dispatcher, false);
            }

            // @by billh, performance optimization, make sure that
            // AddVSObjectCommand and RefreshVSObjectCommand are bundled
            // together, so that RefreshVSObjectCommand could be removed
            // when compacting this AssetCommand to reduce traffic load
            // the Add below carries the full list input, no need for a Refresh of it
            refreshData(rvs, dispatcher, entry, uri,
                        !(assembly instanceof ListInputVSAssembly) ||
                           rvs.hasEmbeddedAssembly());
            addDeleteVSObject(rvs, assembly, dispatcher);
            loadTableLens(rvs, vname, uri, dispatcher);
            updateExternalUrl(rvs, dispatcher, entry, uri);
         }
         finally {
            box.get().unlockRead();
         }
      }

      private final ChangedAssemblyList clist;
      private final CommandDispatcher dispatcher;
      private RuntimeViewsheet rvs;
      private boolean grid;
      private boolean inited;
      private String id;
      private final String uri;
      private final int width;
      private final int height;
   }

   public static final class ProcessSheetResult implements Serializable {
      private String id;
      private boolean auditFinish;
      // Bug #77188: user messages (e.g. a script/expression failure) raised while this result
      // was built on a remote Ignite-affinity node. Tool's UserMessage thread-local never
      // crosses the affinityCall() RPC boundary on its own, so HandleOpenSheetTask.call()
      // harvests it here and handleOpenedSheet() re-publishes it on the caller's own thread
      // after the RPC returns, before EventAspect.sendUserMessage() reads it.
      private List<UserMessage> userMessages;

      public ProcessSheetResult(String id, boolean auditFinish) {
         this.id = id;
         this.auditFinish = auditFinish;
      }

      public String getId() {
         return id;
      }

      public void setId(String id) {
         this.id = id;
      }

      public boolean getAuditFinish() {
         return auditFinish;
      }

      public void setAuditFinish(boolean auditFinish) {
         this.auditFinish = auditFinish;
      }

      public List<UserMessage> getUserMessages() {
         return userMessages;
      }

      public void setUserMessages(List<UserMessage> userMessages) {
         this.userMessages = userMessages;
      }
   }

   public static final class HandleOpenSheetTask implements AffinityCallable<ProcessSheetResult> {
      public HandleOpenSheetTask(String id, String eid, String execSessionId, String vsID,
                                 String bookmarkIndex, String drillFrom, AssetEntry entry,
                                 boolean viewer, String uri, VariableTable variables,
                                 OpenViewsheetEvent event, Principal user)
      {
         this.id = id;
         this.eid = eid;
         this.execSessionId = execSessionId;
         this.vsID = vsID;
         this.bookmarkIndex = bookmarkIndex;
         this.drillFrom = drillFrom;
         this.entry = entry;
         this.viewer = viewer;
         this.uri = uri;
         this.variables = variables;
         this.event = event;
         this.user = user;
      }

      @Override
      public ProcessSheetResult call() throws Exception {
         ConfigurationContext configContext = ConfigurationContext.getContext();
         proxyContext.preprocess();

         try {
            ProcessSheetResult result =
               configContext.getSpringBean(CoreLifecycleService.class).doHandleOpenedSheet(
                  id, eid, execSessionId, vsID, bookmarkIndex, drillFrom, entry, viewer, uri,
                  variables, event, proxyContext.createCommandDispatcher(), user);

            // Bug #77188: doHandleOpenedSheet() may have raised a UserMessage (e.g. a
            // script/expression failure during the initial table load) on this thread via
            // Tool.addUserMessage()/addUserWarning(). When this call() runs on a remote
            // Ignite-affinity node (the caller dispatched via cluster.affinityCall()), that
            // thread-local never crosses the RPC boundary on its own, so harvest it here and
            // carry it back on the result -- handleOpenedSheet() re-publishes it on the
            // caller's own thread once affinityCall() returns.
            if(result != null) {
               result.setUserMessages(harvestUserMessages());
            }

            return result;
         }
         finally {
            proxyContext.postprocess();
         }
      }

      // Package-private (not private) so CoreLifecycleServiceUserMessageForwardingTest, in the
      // same package, can exercise the real harvest logic directly.
      static List<UserMessage> harvestUserMessages() {
         List<UserMessage> messages = new ArrayList<>();

         for(MessageCommand.Type type : MessageCommand.Type.values()) {
            messages.addAll(Tool.getUserMessages(type));
         }

         return messages;
      }

      private final String id;
      private final String eid;
      private final String execSessionId;
      private final String vsID;
      private final String bookmarkIndex;
      private final String drillFrom;
      private final AssetEntry entry;
      private final boolean viewer;
      private final String uri;
      private final VariableTable variables;
      private final OpenViewsheetEvent event;
      private final Principal user;
      private final ServiceProxyContext proxyContext = new ServiceProxyContext(false);
   }
}
