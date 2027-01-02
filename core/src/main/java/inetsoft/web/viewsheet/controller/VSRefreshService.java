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

package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.ThreadContext;
import inetsoft.util.audit.Audit;
import inetsoft.util.audit.ExecutionRecord;
import inetsoft.util.log.LogUtil;
import inetsoft.web.binding.handler.VSChartDataHandler;
import inetsoft.web.composer.vs.VSObjectTreeNode;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.command.PopulateVSObjectTreeCommand;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.viewsheet.command.*;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import inetsoft.web.viewsheet.event.RefreshVSAssemblyEvent;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.security.Principal;
import java.sql.Date;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

@Service
@ClusterProxy
public class VSRefreshService {

   public VSRefreshService(CoreLifecycleService coreLifecycleService,
                           ViewsheetService viewsheetService,
                           VSObjectTreeService vsObjectTreeService,
                           VSBookmarkService vsBookmarkService,
                           ParameterService parameterService,
                           XSessionService sessionService)
   {
      this.coreLifecycleService = coreLifecycleService;
      this.viewsheetService = viewsheetService;
      this.vsObjectTreeService = vsObjectTreeService;
      this.vsBookmarkService = vsBookmarkService;
      this.parameterService = parameterService;
      this.sessionService = sessionService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshVsAssembly(@ClusterProxyKey String runtimeId, RefreshVSAssemblyEvent event, CommandDispatcher dispatcher,
                                 @LinkUri String linkUri, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);

      if(rvs == null) {
         return null;
      }

      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs.getAssembly(event.getAssemblyName());

      // In embed mode the client needs the linkUri from SetViewsheetInfoCommand to
      // construct chart image URLs (getAssemblyImage). Without it, the chart area
      // renders but image tiles cannot be loaded.
      if(event.getEmbed()) {
         coreLifecycleService.setViewsheetInfo(rvs, linkUri, dispatcher);
      }

      if(event.getAssemblySize() != null) {
         final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isPresent()) {
            box.get().lockWrite();

            try {
               // Tracked per assembly name, not as a single runtime-wide slot: a runtime can
               // have more than one assembly embedded on it at once (e.g. several chart/table
               // cards embedded from the same session, each a different assembly on the SAME
               // shared runtime), and each one's own WebSocket connection refreshes
               // independently. A type switch (which replaces the old assembly with a
               // differently-named one on the same runtime) simply gets its
               // own new entry here - the old assembly's entry is orphaned (harmless: it no
               // longer exists in the viewsheet, so applyEmbedChartSize() never looks it up
               // again), with no need to "re-point" a shared name field.
               EmbedAssemblyInfo embedAssemblyInfo = rvs.getEmbedAssemblyInfo(event.getAssemblyName());

               // Only create embed assembly metadata during the explicit embed refresh path.
               // Resize events may omit embed=true and should only update existing state.
               if(embedAssemblyInfo == null && event.getEmbed()) {
                  embedAssemblyInfo = new EmbedAssemblyInfo();
                  embedAssemblyInfo.setAssemblyName(event.getAssemblyName());
                  rvs.putEmbedAssemblyInfo(event.getAssemblyName(), embedAssemblyInfo);
               }

               if(embedAssemblyInfo != null) {
                  embedAssemblyInfo.setAssemblySize(event.getAssemblySize());
               }
            }
            finally {
               box.get().unlockWrite();
            }
         }
      }

      // reset the assembly and dependencies.
      if(assembly != null) {
         refreshAssemblyAndDependencies(rvs, assembly, linkUri, dispatcher);
         // the binding editor changes a copy of the sheet, so the charts that share this
         // chart's colors are only drawn again here, when the change reaches the real sheet
         coreLifecycleService.refreshSharingCharts(rvs, assembly, dispatcher);
      }

      updateUndoState(rvs, dispatcher);

      return null;
   }

   // @ClusterWriteMethod required: when userRefresh=true this calls replaceCheckpoint(), which
   // updates the undo stack with the current viewsheet state — persistent session state that
   // must be visible to other cluster nodes.
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshViewsheet(@ClusterProxyKey String id, VSRefreshEvent event, Principal principal,
                                CommandDispatcher commandDispatcher, String linkUri) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(id, principal);

      if(!canGoToBookmark(rvs, event)) {
         return refreshViewsheet(id, rvs, event, principal, commandDispatcher, linkUri, false);
      }

      // Bug #85228: this refresh can go to the open bookmark, which replaces the viewsheet a
      // running export works on. The gate must be taken before the sandbox lock.
      boolean waited = !rvs.tryLockExportGate();

      if(waited) {
         // an automatic refresh is repeated by the next update tick, and a refresh of a sheet
         // that is being refreshed is dropped, as below
         if(event.autoRefresh() || pending.containsKey(id)) {
            return null;
         }

         event = waitForExportGate(id, rvs, event, principal, commandDispatcher, linkUri);

         if(event == null) {
            return null;
         }
      }

      try {
         return refreshViewsheet(id, rvs, event, principal, commandDispatcher, linkUri, waited);
      }
      finally {
         rvs.unlockExportGate();
      }
   }

   /**
    * Check if a refresh can go to the open bookmark, see {@link RuntimeViewsheet#resetRuntime()}
    * and {@link RuntimeViewsheet#refreshCurrentBookmark}, which goes to (Home) if the user
    * confirmed it.
    */
   private static boolean canGoToBookmark(RuntimeViewsheet rvs, VSRefreshEvent event) {
      VSBookmarkInfo bookmark = rvs.getOpenedBookmark();

      if(bookmark == null || VSBookmark.INITIAL_STATE.equals(bookmark.getName())) {
         return false;
      }

      return event.confirmed() || !VSBookmark.HOME_BOOKMARK.equals(bookmark.getName());
   }

   /**
    * Wait for the export gate of a sheet. Refreshes run on a small thread pool shared by all
    * sheets, so only one refresh of a client waits. The later ones are added to it.
    *
    * @return the refresh to run while holding the gate, or <tt>null</tt> if this one was added
    *         to a waiting one and the gate was not taken.
    */
   private VSRefreshEvent waitForExportGate(String id, RuntimeViewsheet rvs, VSRefreshEvent event,
                                            Principal principal, CommandDispatcher dispatcher,
                                            String linkUri)
   {
      // the commands of a combined refresh only go to the client of the waiting one
      RefreshClient client = new RefreshClient(
         id, dispatcher.getSessionId(), dispatcher.getClientId(),
         principal == null ? null : principal.getName(), linkUri);

      // not from a browser: the caller reads the commands of its own refresh
      if(client.sessionId() == null) {
         rvs.lockExportGate();
         return event;
      }

      if(waiting.merge(client, event, VSRefreshService::combine) != event) {
         return null;
      }

      try {
         rvs.lockExportGate();
      }
      finally {
         event = waiting.remove(client);
      }

      return event;
   }

   /**
    * Combine two refreshes of a sheet into one that does the work of both.
    */
   private static VSRefreshEvent combine(VSRefreshEvent first, VSRefreshEvent second) {
      VSRefreshEvent.Builder builder = VSRefreshEvent.builder().from(first).from(second)
         // these limit what a refresh does
         .tableMetaData(first.tableMetaData() && second.tableMetaData())
         .checkShareFilter(first.checkShareFilter() && second.checkShareFilter())
         .resizing(first.resizing() && second.resizing())
         // and these add to it
         .userRefresh(first.userRefresh() || second.userRefresh())
         .initing(first.initing() || second.initing())
         .confirmed(first.confirmed() || second.confirmed());

      if(second.width() <= 0 || second.height() <= 0) {
         builder.width(first.width()).height(first.height());
      }

      // the builder refuses a name that both have
      if(first.parameters() != null && second.parameters() != null) {
         Map<String, String[]> parameters = new HashMap<>(first.parameters());
         parameters.putAll(second.parameters());
         builder.parameters(parameters);
      }

      return builder.build();
   }

   private Void refreshViewsheet(String id, RuntimeViewsheet rvs, VSRefreshEvent event,
                                 Principal principal, CommandDispatcher commandDispatcher,
                                 String linkUri, boolean waited) throws Exception
   {
      String bookmarkName = event.bookmarkName();
      IdentityID bookmarkUser = event.bookmarkUser();
      boolean initing = event.initing();
      boolean checkShareFilter = event.checkShareFilter();
      boolean tableMetaData = event.tableMetaData();
      boolean confirmed = event.confirmed();
      boolean userRefresh = event.userRefresh();
      boolean resizing = event.resizing();
      int width = event.width();
      int height = event.height();
      VariableTable variables = null;
      final Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(event.parameters() != null) {
         variables = parameterService.readParameters(event.parameters());
      }

      coreLifecycleService.setExportType(rvs, commandDispatcher);

      // don't pile up refresh, but don't drop one that waited for an export either: (Home) can be
      // refreshed without waiting
      if(!waited && pending.containsKey(id)) {
         return null;
      }

      if(box.isEmpty()) {
         return null;
      }

      box.get().lockWrite();
      pending.put(id, true);
      LOG.debug("BUG76488-76485-TRACE VSRefreshService.refreshViewsheet write-lock ACQUIRED " +
         "id={} thread={} userRefresh={}", id, Thread.currentThread().getName(), userRefresh);

      if(event.embedAssemblySize() != null) {
         // This event carries no assembly name (it's a whole-viewsheet refresh, not a
         // per-assembly one) - only meaningful when exactly one assembly is embedded on this
         // runtime, which holds for the fresh single-asset embed-open path that sends it.
         EmbedAssemblyInfo embedAssemblyInfo = rvs.getSoleEmbedAssemblyInfo();

         if(embedAssemblyInfo != null) {
            embedAssemblyInfo.setAssemblySize(event.embedAssemblySize());
         }
      }

      AssetEntry entry = rvs.getEntry();
      String userSessionId = principal == null ?
         sessionService.createSessionID(XSessionService.USER, null) :
         ((XPrincipal) principal).getSessionID();
      String objectName = entry != null ? entry.getDescription() : null;
      LogUtil.PerformanceLogEntry logEntry = new LogUtil.PerformanceLogEntry(objectName);
      String execSessionId =
         sessionService.createSessionID(XSessionService.EXPORE_VIEW,
                                         entry != null ? entry.getName() : null);
      String objectType = ExecutionRecord.OBJECT_TYPE_VIEW;
      String execType = ExecutionRecord.EXEC_TYPE_START;
      Date execTimestamp = new Date(System.currentTimeMillis());
      logEntry.setStartTime(execTimestamp.getTime());

      ExecutionRecord executionRecord = new ExecutionRecord(
         execSessionId, userSessionId, objectName, objectType, execType, execTimestamp,
         ExecutionRecord.EXEC_STATUS_SUCCESS, null);

      if(entry != null && executionRecord != null) {
         Audit.getInstance().auditExecution(executionRecord, principal);
         executionRecord = new ExecutionRecord(
            execSessionId, userSessionId, objectName, objectType, ExecutionRecord.EXEC_TYPE_FINISH,
            execTimestamp, ExecutionRecord.EXEC_STATUS_SUCCESS, null);
      }

      // Bug #83602: ViewsheetSandbox.reset() swallows the missing-MV ConfirmException thrown for
      // a selection list and only records it in this thread-local; nothing drains it on the
      // refresh path. Install a list for the duration of the refresh and deliver only the MV
      // wait from it (other recorded messages are deliberately not shown, as before).
      List<Exception> oldAssetExceptions = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.set(new ArrayList<>());
      // the undo checkpoint is replaced after the write lock is released, see the finally
      // block (83835)
      AtomicReference<Viewsheet> pendingCheckpoint = new AtomicReference<>();
      Exception failure = null;

      try {
         try {
            refreshViewsheet(rvs, bookmarkName, bookmarkUser, initing, checkShareFilter,
                             tableMetaData, confirmed, userRefresh, resizing, width, height,
                             variables, principal, commandDispatcher, linkUri,
                             event.maxModeSize(), pendingCheckpoint);
         }
         catch(ConfirmException e) {
            // Bug #83602: the MV is expired/missing and is being created on demand. This method
            // runs on an async proxy thread whose future is never awaited, so the exception
            // would be dropped silently and the client would get neither the "Preparing data
            // cache" dialog nor the data. Ask the client to wait for the MV and re-refresh,
            // as the open path does. This is a normal wait, not a failed execution. A null
            // runtime viewsheet is passed because a refresh does not modify the sheet, so no
            // undo checkpoint should be added.
            if(!coreLifecycleService.waitForMV(e, null, commandDispatcher)) {
               throw e;
            }
         }

         // the list can be replaced while the sheet is reset, so read it here
         waitForSwallowedMV(WorksheetService.ASSET_EXCEPTIONS.get(), commandDispatcher);

         execTimestamp = new Date(System.currentTimeMillis());
         executionRecord.setExecTimestamp(execTimestamp);
         executionRecord.setExecStatus(ExecutionRecord.EXEC_STATUS_SUCCESS);
      }
      catch(Exception e) {
         failure = e;

         if(entry != null) {
            execTimestamp = new Date(System.currentTimeMillis());
            executionRecord.setExecTimestamp(execTimestamp);
            executionRecord.setExecStatus(ExecutionRecord.EXEC_STATUS_FAILURE);
            executionRecord.setExecError(e.getMessage());
         }

         throw e;
      }
      finally {
         // the list can be replaced while the sheet is reset, so read the live one
         List<Exception> refreshExceptions = WorksheetService.ASSET_EXCEPTIONS.get();

         if(oldAssetExceptions == null) {
            WorksheetService.ASSET_EXCEPTIONS.remove();
         }
         else {
            WorksheetService.ASSET_EXCEPTIONS.set(oldAssetExceptions);

            // Bug #84671: a caller that scoped its own list (the wiz refresh, which reports
            // assembly script failures as warnings) must still receive what the refresh
            // recorded; only the missing-MV wait was consumed above, and a private list that is
            // dropped here would hide every script failure from it.
            if(refreshExceptions != null && refreshExceptions != oldAssetExceptions) {
               oldAssetExceptions.addAll(refreshExceptions);
            }
         }

         pending.remove(id);
         box.get().unlockWrite();
         LOG.debug("BUG76488-76485-TRACE VSRefreshService.refreshViewsheet write-lock " +
            "RELEASED id={} thread={}", id, Thread.currentThread().getName());

         // replaceCheckpoint() is synchronized on the runtime viewsheet, which an export holds
         // while it waits for the sandbox lock, so it must not be called under the write lock
         if(pendingCheckpoint.get() != null) {
            try {
               rvs.replaceCheckpoint(pendingCheckpoint.get());
            }
            catch(Exception ex) {
               if(failure == null) {
                  throw ex;
               }

               failure.addSuppressed(ex);
            }
         }

         if(entry != null && executionRecord != null) {
            Audit.getInstance().auditExecution(executionRecord, principal);
         }

         if(entry != null && executionRecord != null && executionRecord.getExecTimestamp() != null)
         {
            logEntry.setFinishTime(executionRecord.getExecTimestamp().getTime());
            LogUtil.logPerformance(logEntry);
         }
      }

      return null;
   }

   /**
    * Ask the client to wait for the MV when a missing-MV wait was recorded (and swallowed) while
    * the sheet was reset. Other recorded exceptions are ignored. waitForMV sends the dialog at
    * most once per dispatcher.
    */
   private void waitForSwallowedMV(List<Exception> exceptions, CommandDispatcher dispatcher) {
      if(exceptions == null) {
         return;
      }

      for(Exception ex : new ArrayList<>(exceptions)) {
         if(ex instanceof ConfirmException ce &&
            coreLifecycleService.waitForMV(ce, null, dispatcher))
         {
            break;
         }
      }
   }

   private void refreshViewsheet(RuntimeViewsheet rvs, String bookmarkName, IdentityID bookmarkUser,
                                 boolean initing, boolean checkShareFilter, boolean tableMetaData,
                                 boolean confirmed, boolean userRefresh, boolean resizing,
                                 int width, int height, VariableTable variables,
                                 Principal principal, CommandDispatcher commandDispatcher,
                                 String linkUri, Dimension requestedMaxModeSize,
                                 AtomicReference<Viewsheet> pendingCheckpoint)
      throws Exception
   {
      vsBookmarkService.processBookmark(rvs.getID(), rvs, linkUri, principal, bookmarkName,
                                        bookmarkUser, null, commandDispatcher);
      ChangedAssemblyList clist = coreLifecycleService.createList(true, commandDispatcher,
                                                                  rvs, linkUri);
      ChangedAssemblyList.ReadyListener rlistener = clist.getReadyListener();

      if(principal instanceof SRPrincipal) {
         ThreadContext.setLocale(((SRPrincipal) principal).getLocale());
      }

      if(rlistener != null && initing) {
         rlistener.setInitingGrid(true);
         rlistener.setID(rvs.getID());
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      if(!rvs.isNeedRefresh() && checkShareFilter &&
         !isShareFilterNeedRefresh(rvs) && !isEmbeddedVSNeedRefresh(rvs))
      {
         return;
      }

      if(rvs.isNeedRefresh()) {
         rvs.setNeedRefresh(false);
      }

      try {
         AssetQuerySandbox wbox = box.get().getAssetQuerySandbox();

         if(variables != null && wbox != null) {
            wbox.refreshVariableTable(variables);
         }

         // @by stephenwebster, For Bug #1432
         // When a refresh occurs, viewsheets based on models get their
         // worksheets created dynamically.  There is a unique case where if
         // the viewsheet is refreshing at the same time it is being opened
         // (Due to scale to screen/window resize), this refresh event can wipe
         // out the worksheet causing other events to fail
         // (like GetChartAreaEvent), and displays an error.
         // The error that occurs due to the refresh action is unnecessary.
         // Here we will hint to the ViewsheetSandbox that the viewsheet is
         // being refreshed so we can prevent these errors from being
         // propogated to the end users.
         box.get().setRefreshing(true);

         if(requestedMaxModeSize != null) {
            SheetExtensionSupport.get().prepareMaxMode(box.get().getViewsheet(),
                                                       requestedMaxModeSize);
         }

         String maxModeChart = null;
         Dimension maxModeSize = null;
         int maxModeLead = 0;

         if(resizing) {
            for(Assembly assembly : box.get().getViewsheet().getAssemblies(true)) {
               if(assembly instanceof ChartVSAssembly) {
                  maxModeSize = ((ChartVSAssemblyInfo) assembly.getInfo()).getMaxSize();

                  if(maxModeSize != null) {
                     maxModeChart = assembly.getAbsoluteName();
                     maxModeLead = ((ChartVSAssemblyInfo) assembly.getInfo()).getMaxModeLead();
                     break;
                  }
               }
            }
         }
         // for table metadata, do not reset runtime.
         // if just reizing, don't force the data cache to be cleared. (55009)
         else if(!tableMetaData) {
            rvs.resetRuntime();
            LOG.debug("BUG76488-76485-TRACE VSRefreshService: rvs.resetRuntime() called " +
               "id={} thread={}", rvs.getID(), Thread.currentThread().getName());
            rvs.setTouchTimestamp(System.currentTimeMillis());
            box.get().setTouchTimestamp(rvs.getTouchTimestamp());
         }

         if(maxModeChart != null) {
            ChartVSAssemblyInfo maxModeInfo = (ChartVSAssemblyInfo)
               box.get().getViewsheet().getAssembly(maxModeChart).getInfo();
            maxModeInfo.setMaxSize(maxModeSize);
            maxModeInfo.setMaxModeLead(maxModeLead);
         }

         // refresh the current bookmark info when other user changed the current
         // opened bookmark
         rvs.refreshCurrentBookmark(commandDispatcher, confirmed);
         final boolean mobile = "true".equals(rvs.getEntry().getProperty("_device_mobile"));
         // refreshViewsheet invokes onLoad, and should be called before reset(),
         // which execute the element scripts
         coreLifecycleService.refreshViewsheet(
            rvs, rvs.getID(), linkUri, width, height, mobile, null, commandDispatcher,
            false, false, true, clist);

         Viewsheet vs = rvs.getViewsheet();

         // replace viewsheet to keep the viewsheet for redo being uptodate
         // if this refresh event is call from other events, don't modify the
         // undo queue since it's managed by the top event
         if(vs != null && userRefresh) {
            pendingCheckpoint.set(vs.prepareCheckpoint());
         }

         if(!rvs.isViewer() && !rvs.isPreview()) {
            VSObjectTreeNode tree = vsObjectTreeService.getObjectTree(rvs);
            PopulateVSObjectTreeCommand treeCommand = new PopulateVSObjectTreeCommand(tree);
            commandDispatcher.sendCommand(treeCommand);
         }

      }
      finally {
         box.get().setRefreshing(false);
      }
   }


   /**
    * Check if need refresh.
    *
    * @return <tt>true</tt> if Refresh/unRefresh.
    */
   private boolean isShareFilterNeedRefresh(RuntimeViewsheet rvs) {
      Assembly[] assemblies = rvs.getViewsheet().getAssemblies();
      RuntimeSheet[] rarr = viewsheetService.getRuntimeSheets(rvs.getUser());

      if(assemblies == null || rarr == null) {
         return false;
      }

      for(Assembly assembly : assemblies) {
         for(RuntimeSheet runtimeSheet : rarr) {
            if(!(runtimeSheet instanceof RuntimeViewsheet)) {
               return false;
            }

            RuntimeViewsheet rv = (RuntimeViewsheet) runtimeSheet;
            Optional<ViewsheetSandbox> rbox = rv.getViewsheetSandbox();

            if(rbox.isEmpty()) {
               continue;
            }

            ViewsheetSandbox[] boxes = rbox.get().getSandboxes();

            for(ViewsheetSandbox box : boxes) {
               Viewsheet vs = box.getViewsheet();

               List<VSAssembly> list = VSUtil.getSharedVSAssemblies(vs, (VSAssembly) assembly);

               if(!list.isEmpty()) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * Check if Embedded VS need refresh.
    *
    * @param rvs runtime viewsheet
    *
    * @return <tt>true</tt> if Refresh/unRefresh.
    */
   private boolean isEmbeddedVSNeedRefresh(RuntimeViewsheet rvs) throws Exception {
      Assembly[] assemblies = rvs.getViewsheet().getAssemblies();

      //check whether embedded viewsheet needs to update
      for(Assembly assembly : assemblies) {
         if(!(assembly instanceof Viewsheet)) {
            continue;
         }

         Viewsheet embeddedVS = (Viewsheet) assembly;
         AssetEntry enrty = embeddedVS.getEntry();
         Viewsheet parentVS = enrty == null ? null :
            (Viewsheet) rvs.getAssetRepository().getSheet(
               enrty, null, false, AssetContent.ALL);

         if(parentVS != null && embeddedVS.getLastModified() < parentVS.getLastModified()) {
            return true;
         }
      }

      return false;
   }

   /**
    * Refresh the assembly and reset dependencies.
    *
    * @param rvs        runtime viewsheet.
    * @param assembly   vs assembly.
    * @param linkUri
    * @param dispatcher
    *
    * @throws Exception
    */
   private void refreshAssemblyAndDependencies(RuntimeViewsheet rvs, VSAssembly assembly,
                                               String linkUri, CommandDispatcher dispatcher)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      AssemblyEntry assemblyEntry = assembly.getAssemblyEntry();
      final Worksheet ws = vs.getBaseWorksheet();
      final AssemblyRef[] refs = vs.getDependings(assemblyEntry);
      final List<Assembly> rlist = new ArrayList<>();
      ChangedAssemblyList clist = new ChangedAssemblyList();

      for(int i = 0; i < refs.length; i++) {
         AssemblyEntry entry = refs[i].getEntry();
         Assembly tassembly = null;

         if(entry.isWSAssembly()) {
            tassembly = ws != null ? ws.getAssembly(entry) : null;

            if(tassembly instanceof TableAssembly &&
               !(assembly instanceof EmbeddedTableVSAssembly))
            {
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
         else if(!assembly.getAbsoluteName().equals(entry.getName())) {
            tassembly = vs.getAssembly(entry);
         }

         if(tassembly != null) {
            rlist.add(tassembly);
         }
      }

      if(!rlist.contains(assembly)) {
         rlist.add(assembly);
      }

      Assembly[] rarr = new Assembly[rlist.size()];
      rlist.toArray(rarr);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      box.ifPresent(
         b -> b.reset(null, rarr, clist, false, false, null));
      coreLifecycleService.execute(rvs, assembly.getAbsoluteName(), linkUri, clist, dispatcher,
                                   false);

      // refresh new table data.
      if(assembly instanceof TableDataVSAssembly) {
         try {
            dispatcher.sendCommand(assembly.getAbsoluteName(), new AssemblyLoadingCommand());

            BaseTableService.loadTableData(
               rvs, assembly.getAbsoluteName(), 0, 0, 100, linkUri, dispatcher);
         }
         finally {
            dispatcher.sendCommand(assembly.getAbsoluteName(), new ClearAssemblyLoadingCommand());
         }
      }
   }

   /**
    * Update the undo state.
    *
    * @param rvs
    * @param dispatcher
    */
   private void updateUndoState(RuntimeViewsheet rvs, CommandDispatcher dispatcher) {
      UpdateUndoStateCommand pointCommand = new UpdateUndoStateCommand();
      pointCommand.setPoints(rvs.size());
      pointCommand.setCurrent(rvs.getCurrent());
      pointCommand.setSavePoint(rvs.getSavePoint());
      dispatcher.sendCommand(pointCommand);
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public Void refreshVsAssemblyView(@ClusterProxyKey String runtimeId, String assemblyName,
                                     CommandDispatcher dispatcher, String linkUri,
                                     Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);

      if(rvs == null) {
         return null;
      }

      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs.getAssembly(assemblyName);

      if(assembly != null) {
         try {
            coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher);

            if(assembly instanceof TableDataVSAssembly) {
               int rows = Math.max(assembly.getPixelSize().height / 16, 100);
               BaseTableService.loadTableData(
                  rvs, assembly.getAbsoluteName(), 0, 0, rows, linkUri, dispatcher);
            }
         }
         catch(ExpiredSheetException e) {
            LOG.warn("Viewsheet [{}] is expired.", runtimeId);
         }
      }

      return null;
   }

   /**
    * The client that a refresh of a sheet answers.
    */
   private record RefreshClient(String id, String sessionId, String clientId, String user,
                                String linkUri)
   {
   }

   private final CoreLifecycleService coreLifecycleService;
   private final ViewsheetService viewsheetService;
   private final VSObjectTreeService vsObjectTreeService;
   private final VSBookmarkService vsBookmarkService;
   private final ParameterService parameterService;
   private final XSessionService sessionService;
   private final ConcurrentMap<String, Boolean> pending = new ConcurrentHashMap<>();
   // the refreshes that wait for an export to end
   private final ConcurrentMap<RefreshClient, VSRefreshEvent> waiting = new ConcurrentHashMap<>();

   private static final Logger LOG = LoggerFactory.getLogger(VSRefreshService.class);
}
