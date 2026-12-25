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
package inetsoft.web.admin.content.repository;

import inetsoft.mv.*;
import inetsoft.mv.fs.internal.ClusterUtil;
import inetsoft.mv.trans.UserInfo;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.Util;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.util.*;
import inetsoft.web.admin.schedule.ScheduleTaskIdentityChecker;
import jakarta.annotation.PreDestroy;
import org.awaitility.Awaitility;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.FileNotFoundException;
import java.io.Serializable;
import java.lang.SecurityException;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * Stateless class that provides support for managing materialized views.
 */
@Service
public class MVSupportService {
   public static MVSupportService getInstance() {
      return ConfigurationContext.getContext().getSpringBean(MVSupportService.class);
   }

   @Autowired
   public MVSupportService(MVManager mvManager, SecurityEngine securityEngine,
                           ScheduleManager scheduleManager, Cluster cluster)
   {
      this.mvManager = mvManager;
      this.securityEngine = securityEngine;
      this.scheduleManager = scheduleManager;
      this.cluster = cluster;
   }

   /**
    * Re-analyze a set of materialized views.
    *
    * @param mvs       the materialized view names.
    * @param principal the principal that identifies the current user.
    *
    * @return the results of the analysis.
    *
    * @throws Exception if the analysis failed.
    */
   public AnalysisResult analyze(String[] mvs, Principal principal) throws Exception {
      if(!checkMVPermission(principal)) {
         throw new inetsoft.sree.security.SecurityException(Catalog.getCatalog()
            .getString("mv.permission.missing.message"));
      }

      Map<MVCandidate, MVDef> vs2def = new HashMap<>();
      Map<MVCandidate, MVDef> ws2def = new HashMap<>();
      // derived from the principal rather than the thread context: callers may invoke this
      // from a pooled thread that carries no context principal
      String orgID = OrganizationManager.getInstance().getCurrentOrgID(principal);

      for(String mv : mvs) {
         // resolve within the caller's own organization; MVDefMap's default lookup
         // derives the organization from the MV name itself, which would allow a
         // caller to reach another organization's MV by naming it directly
         MVDef def = mvManager.get(mv, orgID);

         if(def != null) {
            String[] sheetIds = def.getMetaData().getRegisteredSheets();

            if(def.isWSMV()) {
               for(String id : sheetIds) {
                  ws2def.put(new MVCandidate(id), def);
               }
            }
            else {
               for(String id : sheetIds) {
                  vs2def.put(new MVCandidate(id, def.getParentVsIds()), def);
               }
            }
         }
      }

      List<MVCandidate> candidates = new ArrayList<>();
      boolean[] expanded = new boolean[vs2def.size() + ws2def.size()];
      boolean[] bypass = new boolean[vs2def.size() + ws2def.size()];
      boolean[] full = new boolean[vs2def.size() + ws2def.size()];
      int index = 0;

      for(MVCandidate candidate : vs2def.keySet()) {
         candidates.add(candidate);
         MVDef def = vs2def.get(candidate);
         expanded[index] = def.getMetaData().isGroupExpanded();
         bypass[index] = def.getMetaData().isBypassVPM();
         full[index] = def.getMetaData().isFullData();
         index++;
      }

      for(MVCandidate candidate : ws2def.keySet()) {
         candidates.add(candidate);
         MVDef def = ws2def.get(candidate);
         expanded[index] = def.getMetaData().isGroupExpanded();
         bypass[index] = def.getMetaData().isBypassVPM();
         full[index] = def.getMetaData().isFullData();
         index++;
      }

      List<UserInfo> exceptions = new ArrayList<>();
      Map<MVCandidate, StringBuffer> plans = new HashMap<>();

      String id = UUID.randomUUID().toString();
      analyzePool.submit(new AnalysisTask(
         id, candidates, exceptions, plans, expanded, bypass, full, true, principal, false,
         securityEngine, cluster));
      return new AnalysisResult(id);
   }

   /**
    * Perform the initial materialized view analysis on a viewsheet.
    *
    * @param identifiers  the viewsheet identifiers.
    * @param expandGroups <tt>true</tt> to expand groups to the member users.
    * @param bypassVpm    <tt>true</tt> to bypass any VPM conditions.
    * @param fullData     <tt>true</tt> to include all data.
    * @param principal    the principal that identifies the current user.
    *
    * @param portal
    * @return the results of the analysis.
    *
    * @throws Exception if the analysis failed.
    */
   public AnalysisResult analyze(List<String> identifiers,
                                 boolean expandGroups, boolean bypassVpm,
                                 boolean fullData, Principal principal, boolean portal,
                                 boolean applyParentVsParameters)
      throws Exception
   {
      if(!checkMVPermission(principal)) {
         throw new inetsoft.sree.security.SecurityException(Catalog.getCatalog()
            .getString("mv.permission.missing.message"));
      }

      List<UserInfo> exceptions = new ArrayList<>();
      Map<MVCandidate, StringBuffer> plans = new HashMap<>();

      // find nested viewsheets and add them to the lists
      Set<MVCandidate> candidateSet = new LinkedHashSet<>();

      for(String id : identifiers) {
         candidateSet.add(new MVCandidate(id));
         AssetEntry entry = getEntry(id);
         AbstractSheet sheet = getSheet(id, entry, principal);

         if(sheet instanceof Viewsheet) {
            if(applyParentVsParameters) {
               candidateSet.addAll(getNestedViewsheetsWithParentIds((Viewsheet) sheet, id));
            }
            else {
               for(AssetEntry childEntry : sheet.getOuterDependents()) {
                  if(childEntry.getType() == AssetEntry.Type.VIEWSHEET) {
                     candidateSet.add(new MVCandidate(childEntry.toIdentifier()));
                  }
               }
            }
         }
      }

      // check for asset permissions
      for(MVCandidate candidate : candidateSet) {
         AssetEntry candidateEntry = getEntry(candidate.id);

         if(candidateEntry != null) {
            checkAssetPermission(candidateEntry, principal);
         }
      }

      List<MVCandidate> candidates = new ArrayList<>(candidateSet);

      String id = UUID.randomUUID().toString();
      analyzePool.submit(new AnalysisTask(
         id, candidates, exceptions, plans, new boolean[] { expandGroups },
         new boolean[] { bypassVpm }, new boolean[] { fullData }, false,
         principal, portal, securityEngine, cluster));

      return new AnalysisResult(id);
   }

   /**
    * Re-creates a set of existing materialized views.
    *
    * @param names      the names of the materialized views.
    * @param background <tt>true</tt> to run the materialization in a background
    *                   thread.
    * @param principal  the principal that identifies the current user.
    *
    * @return any warning messages generated during the creation process.
    *
    * @throws Throwable if the materialized views could not be created.
    */
   public String recreateMV(String[] names, boolean background, Principal principal)
      throws Throwable
   {
      ArrayList<MVStatus> views = new ArrayList<>();
      // derived from the principal rather than the thread context: this runs on a pooled
      // executor thread for the public update API, which carries no context principal
      String orgID = OrganizationManager.getInstance().getCurrentOrgID(principal);

      for(String name : names) {
         // resolve within the caller's own organization; MVDefMap's default lookup
         // derives the organization from the MV name itself, which would allow a
         // caller to reach another organization's MV by naming it directly
         MVDef def = mvManager.get(name, orgID);

         if(def != null) {
            MVStatus status = new MVStatus(def, "");
            views.add(status);
         }
      }

      return createMV0(views, background, false, principal);
   }

   /**
    * Determines whether a materialized view with the given name exists within the specified
    * organization. Callers that accept a materialized view name from a remote user should use
    * this to confirm the view belongs to that user's own organization: the name embeds a
    * trailing organization id that the default {@code MVManager.get(String)} lookup trusts,
    * so an unchecked name can resolve to another organization's definition.
    *
    * @param name  the name of the materialized view.
    * @param orgID the id of the organization to look in.
    *
    * @return {@code true} if the materialized view exists in that organization.
    */
   public boolean existsInOrg(String name, String orgID) {
      return mvManager.get(name, orgID) != null;
   }

   /**
    * Creates a set of new materialized views.
    *
    * @param names      the names of the materialized views to generate.
    * @param views      the definitions of the materialized views.
    * @param background a tag to check if schedule the mv creation. create mv
    *                   in back ground means schedule the mv creation. manager
    *                   mv back ground means run the mv creation in a
    *                   background thread
    * @param noData     <tt>true</tt> if no data should be generated for the
    *                   materialized views at this time.
    * @param principal  the principal that identifies the current user.
    *
    * @return any warning messages generated during the creation process.
    *
    * @throws Throwable if the materialized views could not be created.
    */
   public String createMV(List<String> names, List<MVStatus> views,
                          boolean background, boolean noData,
                          Principal principal)
      throws Throwable
   {
      List<MVStatus> createList = views.stream()
         .filter(mv -> names.contains(mv.getDefinition().getName()))
         .collect(Collectors.toList());
      return createMV0(createList, background, noData, principal);
   }

   /**
    * Creates a set of materialized views.
    *
    * @param views      the definitions of the materialized views.
    * @param background <tt>true</tt> to run the materialization in a background
    *                   thread.
    * @param noData     <tt>true</tt> if no data should be generated for the
    *                   materialized views at this time.
    * @param principal  the principal that identifies the current user.
    *
    * @return any warning messages generated during the creation process.
    *
    * @throws Throwable if the materialized views could not be created.
    */
   private String createMV0(final List<MVStatus> views, boolean background,
                            final boolean noData, final Principal principal)
      throws Throwable
   {
      if(!checkMVPermission(principal)) {
         throw new inetsoft.sree.security.SecurityException(Catalog.getCatalog()
            .getString("mv.permission.missing.message"));
      }

      String exception = null;
      // sort association MV after regular MV, since association MV uses
      // base MV to generate
      views.sort(new MVComparator());

      Map<String, String> statusMap = cluster.getMap("inetsoft.mv.status.map");

      for(MVStatus status : views) {
         statusMap.put(status.getDefinition().getName(), "Pending");
      }

      if(background) {
         try {
            if(cluster.isSchedulerRunning()) {
               createMVBackground(views, principal);
            }
            else {
               // Bug #80511, register the definitions before handing off to the pool so a caller
               // that reads back right after this method returns already sees them; otherwise
               // the registration races with that read when no scheduler is running
               for(MVStatus status : views) {
                  registerDefinition(status, noData);
               }

               remoteCreatePool.submit(() -> {
                  try {
                     createMVForeground(views, noData, principal);
                  }
                  catch(Throwable ex) {
                     LOG.error("Failed to create MVs: " + views, ex);
                  }
               });
            }
         }
         catch(Throwable ex) {
            // nothing was dispatched, so no action will run to remove the status
            for(MVStatus status : views) {
               statusMap.remove(status.getDefinition().getName());
            }

            throw ex;
         }
      }
      else {
         exception = createMVForeground(views, noData, principal);
      }

      return exception;
   }

   /**
    * Creates a set of materialized views.
    *
    * @param views     the materialized views being created.
    * @param noData    <tt>true</tt> if no data should be generated for the
    *                  materialized views at this time.</tt>
    * @param principal the principal that identifies the current user.
    *
    * @return any warning messages generated during the creation process.
    *
    */
   private String createMVForeground(List<MVStatus> views, boolean noData, Principal principal) {
      Principal oldPrincipal = ThreadContext.getContextPrincipal();

      try {
         ThreadContext.setContextPrincipal(principal);
         return createMVForeground0(views, noData, principal);
      }
      finally {
         ThreadContext.setContextPrincipal(oldPrincipal);
      }
   }

   /**
    * Registers the definition of a materialized view with the manager. When data is to be
    * generated the definition is marked unsuccessful until the generation completes.
    */
   private void registerDefinition(MVStatus status, boolean noData) {
      if(!noData) {
         status.getDefinition().setSuccess(false);
      }

      mvManager.add(status.getDefinition(), false);
   }

   /**
    * Creates a set of materialized views.
    *
    * @param views     the materialized views being created.
    * @param noData    <tt>true</tt> if no data should be generated for the
    *                  materialized views at this time.</tt>
    * @param principal the principal that identifies the current user.
    *
    * @return any warning messages generated during the creation process.
    *
    */
   private String createMVForeground0(List<MVStatus> views, boolean noData, Principal principal) {
      final String prefix = principal.getName() + ":";
      ScheduleTask task = new ScheduleTask(
         prefix + MV_TASK_PREFIX + UUID.randomUUID().toString(), ScheduleTask.Type.MV_TASK);

      for(MVStatus status : views) {
         if(!noData) {
            task.addAction(new MVAction(status.getDefinition()));
         }

         registerDefinition(status, noData);
      }

      try {
         task.run(principal);
         // Bug #85441, a build that built nothing (the source is gone, or it was cancelled)
         // does not throw, so it is found from the definition left unsuccessful
         return noData ? null : getNotBuiltMessage(views, principal);
      }
      catch(Throwable ex) {
         LOG.warn("Failed to process materialized view status: " + ex, ex);
         return ex.getMessage();
      }
      finally {
         mvManager.fireEvent("mvmanager_", MVManager.MV_CHANGE_EVENT, null, null);
      }
   }

   /**
    * Gets the message for the materialized views whose build finished without building them.
    * {@link #registerDefinition} leaves a definition unsuccessful until a build succeeds.
    *
    * @return the message, or <tt>null</tt> if every view was built.
    */
   private String getNotBuiltMessage(List<MVStatus> views, Principal principal) {
      String orgID = OrganizationManager.getInstance().getCurrentOrgID(principal);
      Catalog catalog = Catalog.getCatalog();
      List<String> messages = new ArrayList<>();

      for(MVStatus status : views) {
         String name = status.getDefinition().getName();
         MVDef def = mvManager.get(name, orgID);

         // null: deleted while it was generated
         if(def == null || def.isSuccess()) {
            continue;
         }

         boolean exists = true;

         try {
            exists = AssetUtil.getAssetRepository(false).containsEntry(def.getEntry());
         }
         catch(Exception ex) {
            LOG.debug("Failed to check the source of materialized view {}", name, ex);
         }

         messages.add(catalog.getString(
            exists ? "mv.create.notBuilt" : "mv.create.notBuilt.sourceGone", name));
      }

      return messages.isEmpty() ? null : String.join("\n", messages);
   }

   /**
    * Deletes the specified materialized views.
    *
    * @param mvs the names of the materialized views to delete.
    */
   public void dispose(List<String> mvs) {
      String orgID = OrganizationManager.getInstance().getCurrentOrgID();
      // names whose definition belongs to the caller's org, the analysis status map is shared
      // by all orgs, so only these names may be used to remove analysis entries
      List<String> removed = new ArrayList<>();

      for(String mv : mvs) {
         // must run before mvManager.remove(), it reads the XFile block list that remove deletes.
         // it only touches the current org's storage, so a foreign name is a no-op here
         ClusterUtil.deleteClusterMV(mv);
         MVDef def = mvManager.get(mv, orgID);

         if(def != null) {
            mvManager.remove(def, false, orgID);
            removed.add(mv);
         }
      }

      ClusterUtil.clearRemovedMVFiles();
      mvManager.fireEvent("mvmanager_", MVManager.MV_CHANGE_EVENT, null, null);
      removeAnalysisStatusEntries(removed);
   }

   private void removeAnalysisStatusEntries(List<String> mvNames) {
      Set<String> nameSet = new HashSet<>(mvNames);
      Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);
      map.entrySet().stream()
         .filter(e -> {
            List<MVStatus> results = e.getValue().getResults();
            return results != null && results.stream()
               .anyMatch(s -> nameSet.contains(s.getDefinition().getMVName()));
         })
         .map(Map.Entry::getKey)
         .toList()
         .forEach(key -> removeAnalysisEntry(map, key));
   }

   /**
    * Removes an analysis status from the map and deletes the persisted worksheets of its
    * definitions that never became a registered MV.
    */
   private void removeAnalysisEntry(Map<String, AnalysisStatus> map, String key) {
      AnalysisStatus status = map.remove(key);

      if(status == null) {
         return;
      }

      try {
         List<MVStatus> results = status.getResults();

         if(results == null) {
            return;
         }

         String orgId = status.getOrgId() != null ? status.getOrgId() :
            OrganizationManager.getInstance().getCurrentOrgID();

         for(MVStatus result : results) {
            MVDef def = result.getDefinition();

            // checked right before the delete, a registered MV owns its worksheet
            if(def != null && mvManager.get(def.getName(), orgId) == null) {
               def.removeWorksheet(orgId);
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to remove worksheets of expired MV analysis {}", key, e);
      }
   }

   /**
    * Sets the data cycle for the specified materialized views.
    *
    * @param mvs       the names of the materialized views.
    * @param dataCycle the name of the data cycle.
    */
   public void setDataCycle(String[] mvs, String dataCycle) {
      setDataCycle(mvs, dataCycle, OrganizationManager.getInstance().getCurrentOrgID());
   }

   /**
    * Sets the data cycle for the specified materialized views, resolving them within an
    * explicitly supplied organization.
    * <p>
    * Callers running off the request thread (for example on a pooled executor thread) must use
    * this overload: {@code ThreadContext}'s principal is a plain, non-inheritable
    * {@code ThreadLocal}, so {@code OrganizationManager.getCurrentOrgID()} would resolve to the
    * default organization there rather than the caller's.
    *
    * @param mvs       the names of the materialized views.
    * @param dataCycle the name of the data cycle.
    * @param orgID     the id of the organization the views must belong to.
    */
   public void setDataCycle(String[] mvs, String dataCycle, String orgID) {
      boolean event = mvs.length > 0;

      for(String mv : mvs) {
         // resolve within the caller's own organization; MVDefMap's default lookup
         // derives the organization from the MV name itself, which would allow a
         // caller to reach another organization's MV by naming it directly
         MVDef def = mvManager.get(mv, orgID);

         if(def == null) {
            continue;
         }

         def.setCycle(getCycle(dataCycle));
         def.setChanged(true);
         mvManager.add(def, false, orgID);
      }

      if(event) {
         mvManager.fireEvent("mvmanager_", MVManager.MV_CHANGE_EVENT, null, null, orgID);
      }
   }

   /**
    * Sets the data cycle for materialized views that have not been created yet.
    *
    * @param mvs       the names of the materialized views.
    * @param dataCycle the name of the data cycle.
    */
   public void setDataCycle(List<String> mvs, AnalysisResult result, String dataCycle) {
      setDataCycle(mvs, result, dataCycle, OrganizationManager.getInstance().getCurrentOrgID());
   }

   /**
    * Sets the data cycle for materialized views that have not been created yet, resolving them
    * within an explicitly supplied organization. See
    * {@link #setDataCycle(String[], String, String)} for why callers off the request thread must
    * use this overload.
    *
    * @param mvs       the names of the materialized views.
    * @param result    the analysis result holding the pending definitions.
    * @param dataCycle the name of the data cycle.
    * @param orgID     the id of the organization the views must belong to.
    */
   public void setDataCycle(List<String> mvs, AnalysisResult result, String dataCycle,
                            String orgID)
   {
      for(String name : mvs) {
         for(MVStatus status : result.getStatus()) {
            if(status.getDefinition().getName().equals(name)) {
               status.getDefinition().setCycle(getCycle(dataCycle));
               status.getDefinition().setChanged(true);

               // resolve within the caller's own organization; see recreateMV()
               MVDef odef = mvManager.get(name, orgID);

               if(odef != null) {
                  status.getDefinition().setSuccess(odef.isSuccess());
               }

               // this is called when analyzing MV, don't trigger event
               // until it's actually created later to avoid creating
               // schedule task
               mvManager.add(status.getDefinition(), false, orgID);
            }
         }
      }

      // update the analysis status in the distributed map after setting the data cycle
      Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);
      // copy the owner stamp through, otherwise the owner is locked out of the analysis
      AnalysisStatus old = map.get(result.getId());
      AnalysisStatus status = new AnalysisStatus(result.getCandidates(), result.getExceptions(),
                                                 result.getPlans(), result.getStatus(),
                                                 result.getError(), old);
      map.put(result.getId(), status);
      mvManager.fireEvent("mvmanager_", MVManager.MV_CHANGE_EVENT, null, null, orgID);
   }

   /**
    * Schedules the data for a materialized view to be generated.
    *
    * @param statuses  the statuses of the materialized views.
    * @param principal the principal the principal that identifies the current user.
    *
    * @throws Exception if the data generation could not be scheduled.
    */
   private void createMVBackground(List<MVStatus> statuses, Principal principal) throws Exception {
      Principal oldPrincipal = ThreadContext.getContextPrincipal();

      try {
         ThreadContext.setContextPrincipal(principal);
         createMVBackground0(statuses, principal);
      }
      finally {
         ThreadContext.setContextPrincipal(oldPrincipal);
      }
   }

   private void createMVBackground0(List<MVStatus> statuses, Principal principal)
      throws Exception
   {
      long time = System.currentTimeMillis() + 6000 * 2;
      TimeCondition condition = TimeCondition.at(new Date(time));
      ScheduleTask task = new ScheduleTask(MV_TASK_PREFIX + UUID.randomUUID(), ScheduleTask.Type.MV_TASK);
      IdentityID user = IdentityID.getIdentityIDFromKey(principal.getName());
      String currentOrgId = OrganizationManager.getInstance().getCurrentOrgID(principal);

      // When a site admin manages another org's resources, principal.getName() encodes the
      // admin's own org (e.g. host-org) rather than the org being managed (e.g. org-sara).
      // setScheduleTask() stores the task under getCurrentOrgID(principal) = the managed org,
      // but the task name would embed the admin's own org as the owner prefix.
      // The CloudRunner later extracts the org from the task name to look up the task, causing
      // a mismatch (looks in host-org, task is stored in org-sara) → "Running Schedule Task: null".
      // Fix: ensure the owner's orgID matches the org under which the task will be stored.
      if(!Tool.equals(user.getOrgID(), currentOrgId)) {
         user = new IdentityID(user.name, currentOrgId);
      }

      IdentityID owner = SUtil.getOwnerForNewTask(user);

      // Bug #77309, the task runs as its owner, with elevated roles (the org admin roles of its
      // org since Bug #77452) when the owner doesn't exist and has the name of a site admin
      if(!new ScheduleTaskIdentityChecker(securityEngine)
         .isNewTaskOwnerAllowed(owner, principal))
      {
         throw new inetsoft.sree.security.SecurityException(String.format(
            "Unauthorized creation of a materialized view task owned by \"%s\" by %s, the " +
            "owner doesn't exist and has the name of a site admin", owner, principal));
      }

      task.setOwner(owner);
      // Bug #74338: set path to "/" so the task is treated as a root-level task in
      // getScheduleTasks(); without it path is null which produces "null/<taskId>" and
      // the task is treated as residing in a non-existent folder, failing the permission
      // check and causing the task to be excluded from the Schedule->Tasks list.
      task.setPath("/");
      ScheduleTask task2 = new ScheduleTask(MV_TASK_STAGE_PREFIX + UUID.randomUUID(), ScheduleTask.Type.MV_TASK);
      task2.setOwner(owner);
      task.setDeleteIfNoMoreRun(true);
      task.setEditable(false);
      task.setDurable(true);
      task.addCondition(condition);
      task2.setDeleteIfNoMoreRun(true);
      task2.setEditable(false);
      task2.setDurable(true);
      task2.addCondition(new CompletionCondition(task.getTaskId()));

      for(MVStatus status : statuses) {
         if(status.getDefinition().isAssociationMV()) {
            task2.addAction(new MVAction(status.getDefinition()));
         }
         else {
            task.addAction(new MVAction(status.getDefinition()));
         }

         status.setScheduled(true);
         status.setExists(true);
         // the scheduler works on its own copy of the def and writes it back only on success
         // (MVAction.postCreate), so a failed build must not leave the registered def successful
         status.getDefinition().setSuccess(false);
         mvManager.add(status.getDefinition(), false);
      }

      scheduleManager.setScheduleTask(task.getTaskId(), task, principal);

      if(task2.getActionCount() > 0) {
         scheduleManager.setScheduleTask(task2.getTaskId(), task2, principal);
      }

      mvManager.fireEvent("mvmanager_", MVManager.MV_CHANGE_EVENT, null, null);
   }

   /**
    * Shuts down the thread pools that serve background processing of
    * materialization tasks.
    */
   @PreDestroy
   public void shutdown() {
      analyzePool.shutdownNow();
      remoteCreatePool.shutdownNow();
   }

   /**
    * Check MV permission for specific user.
    * @param principal the user will be checked.
    *
    * @return true if user have MV permission else false.
    */
   private boolean checkMVPermission(Principal principal) {
      SecurityProvider provider;

      try {
         provider = securityEngine.getSecurityProvider();
      }
      catch(Exception ex) {
         LOG.error("Failed to get security provider", ex);

         return true;
      }

      if(provider == null) {
         return true;
      }

      return provider.checkPermission(
         principal, ResourceType.MATERIALIZATION, "*", ResourceAction.ACCESS);
   }

   /**
    * Do not apply "" cycle.
    */
   private static String getCycle(String cycle) {
      if("".equals(cycle)) {
         return null;
      }

      return cycle;
   }

   /**
    * Get an asset entry for the identifier.
    */
   static AssetEntry getEntry(String identifier) {
      return AssetEntry.createAssetEntry(identifier);
   }

   /**
    * Get the sheet. The identifier may be client-supplied, and its org segment selects the
    * storage that is read, so the caller's access is checked before the sheet is loaded. A
    * sheet the caller may not analyze and a sheet that does not exist are refused with the same
    * exception, so the refusal does not reveal whether the sheet exists.
    * @param identifier the specified identifier.
    * @param entry the specified entry.
    */
   private static AbstractSheet getSheet(String identifier,
                                         AssetEntry entry, Principal user) throws Exception
   {
      entry = entry == null ? getEntry(identifier) : entry;

      if(entry == null) {
         return null;
      }

      AssetRepository repository = AssetUtil.getAssetRepository(false);

      if(!canAnalyzeSheet(repository, entry, user)) {
         throw sheetUnavailable(entry);
      }

      // the caller's access was checked above; READ with checkUserAsset=true would refuse the
      // admin of the owning user, who may analyze that user's private viewsheets
      AbstractSheet sheet = repository.getSheet(entry, user, false, AssetContent.ALL);

      if(sheet == null) {
         throw sheetUnavailable(entry);
      }

      return sheet;
   }

   /**
    * Checks whether the user may open the sheet for MV analysis: READ as the caller, and the
    * sheet must be in the caller's own organization unless the caller is a site admin. The
    * explicit organization check is needed because READ alone admits host-org viewsheets when
    * they are globally visible, and that read-only share does not extend to MV analysis.
    */
   private static boolean canAnalyzeSheet(AssetRepository repository, AssetEntry entry,
                                          Principal user) throws Exception
   {
      // AbstractAssetEngine.checkAssetPermission() grants everything to a null user
      if(!(user instanceof XPrincipal)) {
         return false;
      }

      String userOrg = ((XPrincipal) user).getOrgId();
      // an entry without an organization is read from the caller's organization
      String entryOrg = entry.getOrgID() == null ? userOrg : entry.getOrgID();

      if(!OrganizationManager.getInstance().isSiteAdmin(user) &&
         (userOrg == null || !userOrg.equalsIgnoreCase(entryOrg)))
      {
         return false;
      }

      // the user-scope permission check dereferences the owner, fail closed without one
      if(entry.getScope() == AssetRepository.USER_SCOPE && entry.getUser() == null) {
         return false;
      }

      try {
         repository.checkAssetPermission(user, entry, ResourceAction.READ);
         return true;
      }
      catch(MessageException ex) {
         return false;
      }
   }

   private static MessageException sheetUnavailable(AssetEntry entry) {
      return new MessageException(Catalog.getCatalog().getString(
         "em.common.security.no.permission", entry.getPath()));
   }

   private static void saveViewsheet(String identifier, Principal user) {
      try {
         AssetEntry entry = getEntry(identifier);

         if(!entry.isViewsheet()) {
            return;
         }

         Viewsheet vs = (Viewsheet) getSheet(identifier, null, user);

         if(vs == null) {
            return;
         }

         ViewsheetInfo vinfo = vs.getViewsheetInfo();

         if(!vinfo.isWarningIfNotHitMV()) {
            return;
         }

         vinfo.setWarningIfNotHitMV(false);
         AssetRepository repository = AssetUtil.getAssetRepository(false);
         repository.setSheet(entry, vs, user, true);
      }
      catch(Exception ex) {
         LOG.warn("Failed to save viewsheet " + identifier + " for user " + user, ex);
      }
   }

   private static Permission findPermission(String orgId, ResourceType type, String path,
                                            SecurityEngine securityEngine)
   {
      if(orgId == null) {
         orgId = OrganizationManager.getInstance().getCurrentOrgID();
      }

      Permission perm = securityEngine.getPermission(type, path);

      if((perm == null || perm.isBlank() && !perm.hasOrgEditedGrantAll(orgId)) &&
         type.isHierarchical())
      {
         Resource resource = new Resource(type, path);
         Resource parent = type.getParent(path);

         if(parent != null && !Objects.equals(resource, parent)) {
            return findPermission(orgId, parent.getType(), parent.getPath(), securityEngine);
         }
      }

      return perm;
   }

   /**
    * Returns a map of nested viewsheets with a list of parent id paths
    * @param vs root viewsheet
    * @return set
    */
   private static Set<MVCandidate> getNestedViewsheetsWithParentIds(Viewsheet vs, String vsId) {
      Set<MVCandidate> result = new LinkedHashSet<>();
      Deque<String> currentPath = new ArrayDeque<>();
      collectNestedViewsheets(vs, vsId, currentPath, result);
      return result;
   }

   private static void collectNestedViewsheets(Viewsheet vs, String vsId,
                                               Deque<String> currentPath,
                                               Set<MVCandidate> result)
   {
      currentPath.addLast(vsId);

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof Viewsheet)) {
            continue;
         }

         Viewsheet nested = (Viewsheet) assembly;
         AssetEntry nestedEntry = nested.getEntry();

         if(nestedEntry != null) {
            String nestedId = nestedEntry.toIdentifier();
            List<String> parentIds = new ArrayList<>(currentPath);
            result.add(new MVCandidate(nestedId, parentIds));
            collectNestedViewsheets(nested, nestedId, currentPath, result);
         }
      }

      currentPath.removeLast();
   }

   /**
    * Gets the result of an analysis started by the specified user. The analysis status map is
    * shared by all organizations and keyed only by the analysis id, so every lookup by a
    * client-supplied id must go through this method, which refuses the id unless the caller is
    * the user (in the same organization) that started the analysis.
    *
    * @param analysisId the analysis identifier.
    * @param principal  the principal that identifies the current user.
    *
    * @return the analysis result.
    *
    * @throws IllegalStateException if the analysis does not exist or was not started by the
    *                               caller.
    */
   public AnalysisResult getAnalysisResult(String analysisId, Principal principal) {
      Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);
      AnalysisStatus status = analysisId == null ? null : map.get(analysisId);

      // report a foreign analysis exactly like a missing one so that the response does not
      // reveal whether the id exists
      if(status == null || !status.isOwnedBy(principal)) {
         if(status != null) {
            LOG.warn("Refused access to MV analysis {} by {}", analysisId,
                     principal == null ? null : principal.getName());
         }

         throw new IllegalStateException("The analysis job is not valid");
      }

      return new AnalysisResult(analysisId);
   }

   public List<MVStatus> getMVStatusList(String analysisId, Principal principal) {
      return getAnalysisResult(analysisId, principal).getStatus();
   }

   @Scheduled(initialDelay = ANALYSIS_STATUS_MAP_CLEANUP_INTERVAL, fixedDelay = ANALYSIS_STATUS_MAP_CLEANUP_INTERVAL)
   public void removeExpiredAnalysis() {
      Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);

      long limit = System.currentTimeMillis() - ANALYSIS_STATUS_MAP_CLEANUP_INTERVAL;
      map.entrySet().stream()
         .filter(e -> e.getValue().createdTime < limit)
         .map(Map.Entry::getKey)
         .toList() // copy to temp list before removing
         .forEach(key -> removeAnalysisEntry(map, key));

      try {
         sweepOrphanWorksheets();
      }
      catch(Exception e) {
         LOG.warn("Failed to sweep orphan MV worksheets", e);
      }
   }

   /**
    * Deletes the persisted worksheets that no registered MV and no live analysis references,
    * e.g. those left by analyses discarded before they were cleaned up, or lost with the
    * analysis map. Aborts without deleting anything if the set of references cannot be built.
    */
   void sweepOrphanWorksheets() {
      Set<String> orgIDs;
      Set<String> referenced = new HashSet<>();

      try {
         orgIDs = new HashSet<>(Arrays.asList(securityEngine.getOrganizations()));

         // analysis map first, then registered MVs: a create registers an MV while its
         // analysis entry is still in the map
         Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);

         for(AnalysisStatus status : new ArrayList<>(map.values())) {
            List<MVStatus> results = status.getResults();

            if(results != null) {
               for(MVStatus result : results) {
                  if(result.getDefinition() != null) {
                     referenced.add(result.getDefinition().getWorksheetPath());
                  }
               }
            }
         }

         // references are unioned over all organizations, the storage organization of a
         // worksheet is not necessarily the organization of its registration key
         for(String orgID : orgIDs) {
            for(String key : mvManager.getRegisteredNames(orgID)) {
               referenced.add(MVDef.getWorksheetPath(key));

               try {
                  MVDef def = mvManager.get(key, orgID);

                  if(def != null) {
                     referenced.add(def.getWorksheetPath());
                  }
               }
               catch(Exception e) {
                  LOG.debug("Failed to read MV definition {}, keeping its name based worksheet",
                            key, e);
               }
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Skipped the orphan MV worksheet sweep, failed to collect references", e);
         return;
      }

      Instant limit = Instant.now().minusMillis(ORPHAN_WORKSHEET_GRACE_PERIOD);
      MVWorksheetStorage storage = MVWorksheetStorage.getInstance();

      for(String orgID : orgIDs) {
         Map<String, Instant> files;

         try {
            files = storage.listWorksheets(orgID);
         }
         catch(Exception e) {
            LOG.warn("Failed to list MV worksheets of organization {}", orgID, e);
            continue;
         }

         for(Map.Entry<String, Instant> file : files.entrySet()) {
            String path = file.getKey();

            if(referenced.contains(path) || !file.getValue().isBefore(limit)) {
               continue;
            }

            try {
               // checked right before the delete, a registered MV owns its worksheet
               if(isRegisteredWorksheet(orgIDs, path)) {
                  continue;
               }

               storage.removeWorksheet(path, orgID);
               LOG.info("Removed orphan MV worksheet {} of organization {}", path, orgID);
            }
            catch(FileNotFoundException ignore) {
               // already removed
            }
            catch(Exception e) {
               LOG.warn("Failed to remove orphan MV worksheet {}", path, e);
            }
         }
      }
   }

   private boolean isRegisteredWorksheet(Set<String> orgIDs, String path) {
      for(String orgID : orgIDs) {
         for(String key : mvManager.getRegisteredNames(orgID)) {
            if(MVDef.getWorksheetPath(key).equals(path)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Class that encapsulates the status of a materialized view.
    */
   public static final class MVStatus implements Comparable<MVStatus>, Serializable {
      /**
       * Creates a new instance of <tt>MVStatus</tt>.
       *
       * @param mvDef    the materialized view.
       * @param assembly the assembly name.
       */
      private MVStatus(MVDef mvDef, String assembly) {
         this.mvDef = mvDef;
         this.assembly = assembly;
      }

      /**
       * Gets the materialized view definition.
       *
       * @return the definition.
       */
      public MVDef getDefinition() {
         return mvDef;
      }

      /**
       * Sets the materialized view definition.
       *
       * @param definition the definition.
       */
      private void setDefinition(MVDef definition) {
         this.mvDef = definition;
      }

      /**
       * Gets the viewsheet assembly to which the materialized view applies.
       *
       * @return the assembly name.
       */
      public String getAssembly() {
         return assembly;
      }

      /**
       * Gets the flag that indicates if the materialized view has been created.
       *
       * @return <tt>true</tt> if the MV exists; <tt>false</tt> otherwise.
       */
      public boolean isExists() {
         return exists;
      }

      /**
       * Sets the flag that indicates if the materialized view has been created.
       *
       * @param exists <tt>true</tt> if the MV exists; <tt>false</tt> otherwise.
       */
      private void setExists(boolean exists) {
         this.exists = exists;
      }

      /**
       * Gets the flag that indicates if the data for the materialized view has
       * been generated.
       *
       * @return <tt>true</tt> if the data exists; <tt>false</tt> otherwise.
       */
      public boolean isDataPresent() {
         return dataPresent;
      }

      /**
       * Sets the flag that indicates if the data for the materialized view has
       * been generated.
       *
       * @param dataPresent <tt>true</tt> if the data exists; <tt>false</tt>
       *                    otherwise.
       */
      private void setDataPresent(boolean dataPresent) {
         this.dataPresent = dataPresent;
      }

      /**
       * Gets the flag that indicates if the data for the materialized view is
       * scheduled for generation.
       *
       * @return <tt>true</tt> if scheduled; <tt>false</tt> otherwise.
       */
      public boolean isScheduled() {
         return scheduled;
      }

      /**
       * Gets the flag that indicates if the data for the materialized view is
       * scheduled for generation.
       *
       * @param scheduled <tt>true</tt> if scheduled; <tt>false</tt> otherwise.
       */
      private void setScheduled(boolean scheduled) {
         this.scheduled = scheduled;
      }

      /**
       * Get the viewsheet that is sharing this MV.
       */
      public String[] getRegisteredSheets() {
         return mvDef.getMetaData().getRegisteredSheets();
      }

      /**
       * Update the exist/hasData status.
       */
      public void updateStatus() {
         setExists(MVManager.getManager().get(mvDef.getName()) != null);
         setDataPresent(mvDef.hasData());
      }

      @Override
      public boolean equals(Object obj) {
         if(!(obj instanceof MVStatus)) {
            return false;
         }

         MVStatus mvStatus = (MVStatus) obj;
         return mvDef.getName().equals(mvStatus.mvDef.getName());
      }

      @Override
      public int hashCode() {
         return mvDef.getName().hashCode();
      }

      @Override
      public int compareTo(MVStatus status2) {
         return mvDef.getName().compareTo(status2.mvDef.getName());
      }

      @Override
      public String toString() {
         return "MVStatus{" +
            "mvDef=" + (mvDef == null ? null : mvDef.getName()) +
            ", assembly='" + assembly + '\'' +
            ", exists=" + exists +
            ", dataPresent=" + dataPresent +
            ", scheduled=" + scheduled +
            ", sharedBy=" + Arrays.toString(getRegisteredSheets()) +
            '}';
      }

      private MVDef mvDef;
      private String assembly;
      private boolean exists;
      private boolean dataPresent;
      private boolean scheduled;
   }

   public static final class AnalysisStatus {
      public AnalysisStatus(List<MVCandidate> candidates, List<UserInfo> exceptions,
                            Map<MVCandidate, StringBuffer> plans, List<MVStatus> results,
                            Exception error)
      {
         this.candidates = candidates;
         this.exceptions = exceptions;
         this.plans = plans;
         this.results = results;
         this.error = error;
         this.createdTime = System.currentTimeMillis();
         this.stamped = false;
         this.orgId = null;
         this.owner = null;
      }

      /**
       * Creates a status stamped with the user and organization that started the analysis.
       *
       * @param orgId the organization of the user that started the analysis.
       * @param owner the name of the principal that started the analysis, or <tt>null</tt> if
       *              there was no principal.
       */
      public AnalysisStatus(List<MVCandidate> candidates, List<UserInfo> exceptions,
                            Map<MVCandidate, StringBuffer> plans, List<MVStatus> results,
                            Exception error, String orgId, String owner)
      {
         this.candidates = candidates;
         this.exceptions = exceptions;
         this.plans = plans;
         this.results = results;
         this.error = error;
         this.createdTime = System.currentTimeMillis();
         this.stamped = true;
         this.orgId = orgId;
         this.owner = owner;
      }

      /**
       * Creates a status that keeps the owner stamp of a previous status of the same analysis.
       */
      AnalysisStatus(List<MVCandidate> candidates, List<UserInfo> exceptions,
                     Map<MVCandidate, StringBuffer> plans, List<MVStatus> results,
                     Exception error, AnalysisStatus previous)
      {
         this.candidates = candidates;
         this.exceptions = exceptions;
         this.plans = plans;
         this.results = results;
         this.error = error;
         this.createdTime = System.currentTimeMillis();
         this.stamped = previous != null && previous.stamped;
         this.orgId = previous == null ? null : previous.orgId;
         this.owner = previous == null ? null : previous.owner;
      }

      public String getOrgId() {
         return orgId;
      }

      public String getOwner() {
         return owner;
      }

      /**
       * Determines if the specified principal is the user, in the same organization, that
       * started the analysis. A status without an owner stamp is never owned by anyone.
       */
      boolean isOwnedBy(Principal principal) {
         if(!stamped) {
            return false;
         }

         String callerName = principal == null ? null : principal.getName();
         String callerOrg = OrganizationManager.getInstance().getCurrentOrgID(principal);
         return Objects.equals(owner, callerName) &&
            (orgId == null ? callerOrg == null : orgId.equalsIgnoreCase(callerOrg));
      }

      public List<MVCandidate> getCandidates() {
         return candidates;
      }

      public List<UserInfo> getExceptions() {
         return exceptions;
      }

      public Map<MVCandidate, StringBuffer> getPlans() {
         return plans;
      }

      public List<MVStatus> getResults() {
         return results;
      }

      public Exception getError() {
         return error;
      }

      private final List<MVCandidate> candidates;
      private final List<UserInfo> exceptions;
      private final Map<MVCandidate, StringBuffer> plans;
      private final List<MVStatus> results;
      private final Exception error;
      private final long createdTime;
      private final boolean stamped;
      private final String orgId;
      private final String owner;
   }

   /**
    * Class that encapsulates the asynchronous result of an MV analysis.
    */
   public static final class AnalysisResult implements Serializable {
      /**
       * Creates a new instance of <tt>AnalysisResult</tt>.
       *
       * @param id the identifier of the analysis task.
       */
      public AnalysisResult(String id) {
         this.id = id;
      }

      public String getId() {
         return id;
      }

      /**
       * Gets the MV candidates being analyzed.
       *
       * @return the identifiers.
       */
      public List<MVCandidate> getCandidates() {
         return getAnalysisStatus().map(AnalysisStatus::getCandidates).orElseThrow(
            () -> new IllegalStateException("The analysis job is not valid"));
      }

      /**
       * Gets the users for whom the viewsheets could not be materialized.
       *
       * @return the exception users.
       */
      public List<UserInfo> getExceptions() {
         return getAnalysisStatus().map(AnalysisStatus::getExceptions).orElseThrow(
            () -> new IllegalStateException("The analysis job is not valid"));
      }

      /**
       * Gets the result of the materialized view analysis. This value is not
       * available until {@link #isCompleted()} returns <tt>true</tt>.
       *
       * @return the result status.
       */
      public List<MVStatus> getStatus() {
         return getAnalysisStatus().map(AnalysisStatus::getResults).orElseThrow(
            () -> new IllegalStateException("The analysis job is not valid"));
      }

      /**
       * Gets the plans for the materialized views.
       *
       * @return the plans.
       */
      public Map<MVCandidate, StringBuffer> getPlans() {
         return getAnalysisStatus().map(AnalysisStatus::getPlans).orElseThrow(
            () -> new IllegalStateException("The analysis job is not valid"));
      }

      /**
       * Gets the error
       *
       * @return the error.
       */
      public Exception getError() {
         AnalysisStatus status = getAnalysisStatus()
            .orElseThrow(() -> new IllegalStateException("The analysis job is not valid"));
         return status.getError();
      }

      /**
       * Determines if the background analysis task has been completed.
       *
       * @return <tt>true</tt> if completed; <tt>false</tt> otherwise.
       */
      public synchronized boolean isCompleted() {
         AnalysisStatus analysisStatus = getAnalysisStatus().orElseThrow(
            () -> new IllegalStateException("The analysis job is not valid"));
         return analysisStatus.getResults() != null || analysisStatus.getError() != null;
      }

      /**
       * Waits for the background analysis task to complete.
       */
      public synchronized void waitFor() {
         Awaitility.await()
            .pollInterval(500, TimeUnit.MILLISECONDS)
            .until(this::isCompleted);
      }

      private synchronized Optional<AnalysisStatus> getAnalysisStatus() {
         if(completed != null) {
            return Optional.of(completed);
         }

         Map<String, AnalysisStatus> map = ConfigurationContext.getContext().getSpringBean(Cluster.class).getMap(ANALYSIS_STATUS_MAP);
         AnalysisStatus status = map.get(id);

         if(status == null) {
            return Optional.empty();
         }

         if(status.getResults() != null || status.getError() != null) {
            completed = status;
            return Optional.of(status);
         }

         return Optional.of(status);
      }

      private final String id;
      private AnalysisStatus completed;
   }

   private static final class AnalysisTask implements Runnable {
      public AnalysisTask(String id, List<MVCandidate> candidates,
                          List<UserInfo> exceptions, Map<MVCandidate, StringBuffer> plans,
                          boolean[] expanded, boolean[] bypass, boolean[] full, boolean reanalyze,
                          Principal principal, boolean portal, SecurityEngine securityEngine,
                          Cluster cluster)
         throws Exception
      {
         this.id = id;
         // stamp the owner before the first status write below, which is what the first
         // check-analysis poll reads
         this.orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
         this.owner = principal == null ? null : principal.getName();
         this.candidates = candidates;
         this.exceptions = exceptions;
         this.plans = plans;
         this.reanalyze = reanalyze;
         this.portal = portal;
         this.principal = principal;
         this.cluster = cluster;

         jobs = new AnalysisJob[candidates.size()];

         for(int i = 0; i < candidates.size(); i++) {
            int mod = i % expanded.length;
            jobs[i] = new AnalysisJob(candidates.get(i), expanded[mod],
                                      bypass[mod], full[mod], principal, securityEngine);
         }

         updateStatus(null, null);
      }

      @Override
      public void run() {
         List<MVStatus> results = null;
         Exception error = null;

         try {
            results = call();
         }
         catch(Exception e) {
            error = e;
         }

         // Set the principal so persistAndClearWorksheet() reads embedded table
         // data from the correct org rather than the host org.
         Principal oldPrincipal = ThreadContext.getContextPrincipal();
         ThreadContext.setContextPrincipal(principal);

         try {
            updateStatus(results, error);
         }
         finally {
            ThreadContext.setContextPrincipal(oldPrincipal);
         }
      }

      public List<MVStatus> call() {
         Principal oldPrincipal = ThreadContext.getContextPrincipal();
         ThreadContext.setContextPrincipal(principal);

         try {
            MVDef.REJECT_VPM.set(portal);
            return _call();
         }
         catch(Exception | Error e) {
            LOG.warn("Analysis job failed: " + e, e);
            throw e;
         }
         finally {
            MVDef.REJECT_VPM.remove();
            ThreadContext.setContextPrincipal(oldPrincipal);
         }
      }

      private List<MVStatus> _call() {
         for(AnalysisJob job : jobs) {
            job.run();
            List<UserInfo> infos = job.exceptions;

            for(UserInfo info : infos) {
               if(!exceptions.contains(info)) {
                  exceptions.add(info);
                  updateStatus(null, null);
               }
            }

            List<String> descs = job.descs;
            StringBuffer plan = new StringBuffer();

            for(String desc : descs) {
               plan.append(desc);
            }

            plans.put(job.candidate, plan);
            updateStatus(null, null);
         }

         List<MVDef> mvs = new ArrayList<>();

         for(AnalysisJob job : jobs) {
            mvs.addAll(job.defs);
         }

         List<UserInfo> hints = new ArrayList<>();
         mvs = reanalyze
            ? SharedMVUtil.checkMVValid(mvs)
            : SharedMVUtil.shareAnalyzedMV(mvs, hints);

         for(UserInfo info : hints) {
            if(!exceptions.contains(info)) {
               exceptions.add(info);
               updateStatus(null, null);
            }
         }

         List<MVStatus> result = new ArrayList<>();

         for(MVDef def : mvs) {
            MVStatus status = new MVStatus(def, "");
            status.exists = def.exist;
            status.dataPresent = def.hasData();
            result.add(status);
         }

         return result;
      }

      private void updateStatus(List<MVStatus> results, Exception error) {
         // Persist worksheets to storage and clear from memory before distributing
         // across the cluster. Each MVDef.container.ws (Worksheet) can be tens of MBs,
         // causing severe GC pressure and node failure on the scheduler node.
         // The worksheet is reloaded from storage by the scheduler node when needed.
         if(results != null) {
            for(MVStatus s : results) {
               s.getDefinition().persistAndClearWorksheet();
            }
         }

         Map<String, AnalysisStatus> map = cluster.getMap(ANALYSIS_STATUS_MAP);
         AnalysisStatus status =
            new AnalysisStatus(candidates, exceptions, plans, results, error, orgId, owner);
         map.put(id, status);
      }

      private final String id;
      private final String orgId;
      private final String owner;
      private final List<MVCandidate> candidates;
      private final boolean reanalyze;
      private final AnalysisJob[] jobs;
      private final List<UserInfo> exceptions;
      private final Map<MVCandidate, StringBuffer> plans;
      private final boolean portal;
      private final Principal principal;
      private final Cluster cluster;
   }

   private static final class AnalysisJob {
      public AnalysisJob(MVCandidate candidate, boolean expanded, boolean bypass,
                         boolean full, Principal principal, SecurityEngine securityEngine)
         throws Exception
      {
         this.candidate = candidate;
         this.entry = getEntry(candidate.id);
         this.sheet = getSheet(candidate.id, entry, principal);
         Objects.requireNonNull(sheet, "Sheet " + candidate.id + " is null");
         this.expanded = expanded;
         this.bypass = bypass;
         this.full = full;
         this.principal = principal;
         this.securityEngine = securityEngine;

         if(sheet instanceof Viewsheet) {
            ViewsheetInfo vinfo = ((Viewsheet) sheet).getViewsheetInfo();
            vinfo.setGroupExpanded(expanded);
            vinfo.setBypassVPM(bypass);
            vinfo.setFullData(full);
         }
      }

      public void run() {
         try {
            createIdentities();
            createMVDef();
         }
         catch(Throwable ex) {
            LOG.error("Failed to analyze materialized view", ex);
            UserInfo info = new UserInfo(entry.getPath(), "", ex.toString());
            exceptions.add(info);
         }
      }

      /**
       * Get identities.
       */
      private void createIdentities() {
         SecurityProvider securityProvider = securityEngine.getSecurityProvider();

         if(entry.getScope() == AssetRepository.USER_SCOPE) {
            identities.add(new DefaultIdentity(entry.getUser().name, entry.getOrgID(), Identity.USER));
         }
         else if(!bypass) {
            Resource resource = AssetUtil.getSecurityResource(entry);
            String orgID = Optional.ofNullable(entry.getOrgID()).orElse(Organization.getDefaultOrganizationID());
            Permission permission = findPermission(orgID, resource.getType(), resource.getPath(),
                                                   securityEngine);

            if(permission != null) {
               for(Permission.PermissionIdentity pident : permission.getGroupGrants(ResourceAction.READ)) {
                  if(expanded) {
                     SRIdentityFinder finder = (SRIdentityFinder) XUtil.getXIdentityFinder();

                     for(IdentityID usr : securityEngine.getOrgUsers(pident.getOrganizationID())) {
                        Identity user = new DefaultIdentity(usr.name, pident.getOrganizationID(), Identity.USER);

                        if(finder.isParentGroup(user, pident.getName())) {
                           identities.add(user);
                        }
                     }
                  }
                  else {
                     identities.add(new DefaultIdentity(pident.getName(), pident.getOrganizationID(), Identity.GROUP));
                  }
               }

               if(!expanded) {
                  for(Permission.PermissionIdentity pident : permission.getRoleGrants(ResourceAction.READ)) {
                     identities.add(new DefaultIdentity(
                        pident.getName(), pident.getOrganizationID(), Identity.ROLE));
                  }
               }

               for(Permission.PermissionIdentity pident : permission.getUserGrants(ResourceAction.READ)) {
                  identities.add(new DefaultIdentity(
                     pident.getName(), pident.getOrganizationID(), Identity.USER));
               }
            }

            // user enable security, but without any permission, default to administrator
            if(!securityEngine.getSecurityProvider().isVirtual() &&
               identities.isEmpty())
            {
               List<IdentityID> orgAdminUsers = OrganizationManager.getInstance().orgAdminUsers(orgID);

               if(!orgID.equals(Organization.getDefaultOrganizationID()) &&
                  !orgAdminUsers.isEmpty())
               {
                  //assign org admin role instead of printing all org admins
                  if(orgAdminUsers.size() > 1) {
                     SecurityProvider provider = securityEngine.getSecurityProvider();

                     for(IdentityID roleID : provider.getRoles()) {
                        if(roleID != null && (roleID.orgID == null || Tool.equals(roleID.orgID, orgID)) && provider.isOrgAdministratorRole(roleID)) {
                           identities.add(new DefaultIdentity(roleID.name, orgID, Identity.ROLE));
                        }
                     }
                  }
                  else {
                     identities.add(new DefaultIdentity(orgAdminUsers.get(0).name, orgID, Identity.USER));
                  }
               }
               else {
                  identities.add(new DefaultIdentity(XPrincipal.SYSTEM, orgID, Identity.USER));
               }
            }

            if(this.shouldAddCurrentUser()) {
               identities.add(new DefaultIdentity(((XPrincipal) this.principal).getIdentityID().getName(), orgID, Identity.USER));
            }
         }

         if(identities.isEmpty()) {
            identities.add(null);
         }
      }

      private boolean containsIdentity(List<Identity> identities, String name) {
         if(identities == null || name == null) {
            return false;
         }

         for(Identity identity : identities) {
            if(identity != null && name.equals(identity.getName())) {
               return true;
            }
         }

         return false;
      }

      private boolean shouldAddCurrentUser() {
         if(this.principal == null || !MVDef.REJECT_VPM.get()) {
            return false;
         }

         if(!identities.isEmpty()) {
            boolean isOrgAdmin = OrganizationManager.getInstance().isOrgAdmin(this.principal);
            boolean isSiteAdmin = OrganizationManager.getInstance().isSiteAdmin(this.principal);

            if(!isOrgAdmin && !isSiteAdmin) {
               return false;
            }

            if(containsIdentity(identities, ((XPrincipal)this.principal).getIdentityID().getName()) ||
               containsIdentity(identities, XPrincipal.SYSTEM)) {
               return false;
            }
         }

         String[] groups = ((XPrincipal)this.principal).getGroups();
         IdentityID[] roles = ((XPrincipal)this.principal).getRoles();

         if(groups != null && groups.length > 0) {
            boolean exists =  Arrays.stream(groups)
               .anyMatch(group -> containsIdentity(identities, group));

            if(exists) {
               return false;
            }
         }

         if(roles != null && roles.length > 0) {
            boolean exists = Arrays.stream(roles)
               .anyMatch(role -> containsIdentity(identities, role.getName()));

            if(exists) {
               return false;
            }
         }

         return true;
      }

      /**
       * Create mv defs.
       */
      private void createMVDef() throws Exception {
         boolean isWarned = false;

         // Bug #4705 - Store ColumnSelection of all TableAssembly in Worksheet,
         // as the ColumnSelections in Worksheet can be modified (by user),
         // in AssetQuerySandbox.refreshColumnSelection().
         Assembly[] wsAssemblies = sheet instanceof Viewsheet ?
            ((Viewsheet) sheet).getBaseWorksheet().getAssemblies(true) :
            ((Worksheet) sheet).getAssemblies(true);
         ColumnSelection[] columnsPub = new ColumnSelection[wsAssemblies.length];
         ColumnSelection[] columnsPrivate = new ColumnSelection[wsAssemblies.length];

         for(int i = 0; i < wsAssemblies.length; i++) {
            if(wsAssemblies[i] instanceof TableAssembly) {
               TableAssembly table = (TableAssembly) wsAssemblies[i];
               columnsPub[i] = table.getColumnSelection(true);
               columnsPrivate[i] = table.getColumnSelection(false);
            }
         }

         // from last user start create
         for(Identity identity : identities) {
            SRPrincipal user = SUtil.getPrincipal(identity, null, true);

            // Bug #77609: dispose this identity's design-mode sandbox on every exit,
            // including the continue after a failed analyze().
            ViewsheetSandbox box = null;

            try {
               if(sheet instanceof Worksheet) {
                  analyzer = new WSMVAnalyzer(entry.toIdentifier(), (Worksheet) sheet, identity,
                                              bypass);
               }
               else {
                  box = new ViewsheetSandbox(
                     (Viewsheet) sheet, Viewsheet.SHEET_DESIGN_MODE, user, false, entry);

                  // @by ChrisSpagnoli, for Bug #6297
                  // prepareMVCreation() needed to set up any script-set vars,
                  // so they can be referenced during MV creation
                  box.prepareMVCreation();
                  box.setMVDisabled(true);
                  box.updateAssemblies();
                  analyzer = new VSMVAnalyzer(entry.toIdentifier(), (Viewsheet) sheet, identity,
                                              box, bypass, candidate.getParentIds());
               }

               MVDef[] mvs;

               try {
                  mvs = analyzer.analyze();

                  for(MVDef def : mvs) {
                     def.getMetaData().setGroupExpanded(expanded);
                     def.getMetaData().setFullData(full);
                  }

                  isWarned = isWarned || analyzer.isNotHitMVWarned();
               }
               // thrown for vpm, should terminate immediately
               catch(SecurityException ex) {
                  throw ex;
               }
               // for one identity included in permission, it may not be suitable
               // for creating mv, and exception might occur (e.g.multitenant) when
               // preparing mv. For this case, we should ignore the identity and
               // continue to prepare mv for the other identities
               catch(Exception ex) {
                  LOG.warn("Failed to analyze materialized views", ex);
                  UserInfo info = new UserInfo(entry.getPath(), "", ex.toString());
                  exceptions.add(info);
                  continue;
               }

               // the optimize plan for each user are the same, so only show once
               if(descs.isEmpty()) {
                  descs.add(analyzer.getInfo(mvs));
                  exceptions.addAll(analyzer.getDescriptor().getUserInfo());
               }

               LOOP:
               for(MVDef def : mvs) {
                  for(MVDef def2 : defs) {
                     if(def.equalsContent(def2)) {
                        Identity[] src = def2.getUsers();
                        src = src == null ? new Identity[0] : src;
                        Identity[] src2 = def.getUsers();
                        src2 = src2 == null ? new Identity[0] : src2;

                        if(src2.length > 0 &&
                           !Arrays.asList(src).contains(src2[0])) {
                           Identity[] dest = new Identity[src.length + 1];
                           System.arraycopy(src, 0, dest, 0, src.length);
                           dest[src.length] = src2[0];
                           def2.setUsers(dest);
                        }

                        continue LOOP;
                     }
                  }

                  def.sortUsers();
                  defs.add(def);
               }

               // Bug #4705 - Restore ColumnSelection to all TableAssembly in Worksheet
               for(int i = 0; i < wsAssemblies.length; i++) {
                  if(wsAssemblies[i] instanceof TableAssembly) {
                     TableAssembly table = (TableAssembly) wsAssemblies[i];

                     for(MVDef def : mvs) {
                        if(Tool.equals(table.getName(), def.getBoundTable())) {
                           ColumnSelection origColumns = columnsPub[i];
                           ColumnSelection columns = table.getColumnSelection(true);

                           if(origColumns.getAttributeCount() == columns.getAttributeCount()) {
                              break;
                           }

                           for(int c = 0; c < origColumns.getAttributeCount(); c++) {
                              DataRef ref = origColumns.getAttribute(c);

                              if(ref instanceof ColumnRef && columns.indexOfAttribute(ref) < 0) {
                                 def.addRemovedColumn((ColumnRef) ref);
                              }
                           }
                        }
                     }

                     table.setColumnSelection(columnsPub[i], true);
                     table.setColumnSelection(columnsPrivate[i], false);
                  }
               }
            }
            finally {
               if(box != null) {
                  box.dispose();
               }
            }
         }

         if(isWarned && sheet instanceof Viewsheet) {
            saveViewsheet(candidate.getId(), principal);
         }
      }

      private Principal principal;
      private MVCandidate candidate;
      private AssetEntry entry;
      private AbstractSheet sheet;
      private boolean expanded;
      private boolean bypass;
      private boolean full;
      private SecurityEngine securityEngine;

      private MVAnalyzer analyzer;
      private List<MVDef> defs = new ArrayList<>();
      private List<Identity> identities = new ArrayList<>();
      private List<UserInfo> exceptions = new ArrayList<>();
      private List<String> descs = new ArrayList<>();
   }

   // sort MV to place association MV after non-association MV
   private static class MVComparator implements Comparator<MVStatus> {
      @Override
      public int compare(MVStatus mv1, MVStatus mv2) {
         return Boolean.compare(mv1.getDefinition().isAssociationMV(),
                                mv2.getDefinition().isAssociationMV());
      }
   }

   private void checkAssetPermission(AssetEntry entry, Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      boolean hasPermission;

      if(entry.getScope() == AssetRepository.USER_SCOPE) {
         hasPermission = hasUserScopePermission(entry, principal);
      }
      else {
         ResourceType resourceType = entry.isWorksheet() ?
            ResourceType.ASSET : ResourceType.REPORT;
         hasPermission = securityEngine.checkPermission(
            principal, resourceType, entry.getPath(), ResourceAction.WRITE);
      }

      if(!hasPermission) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.common.security.no.permission", entry.getPath()));
      }
   }

   private boolean hasUserScopePermission(AssetEntry entry, Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      IdentityID entryUser = entry.getUser();

      // Intentionally fail-closed: deny access when the owning user is unknown.
      // AbstractAssetEngine.checkAssetPermission() returns true in this case, but
      // MV analysis must not proceed without a verifiable owner.
      if(entryUser == null || principal == null) {
         return false;
      }

      boolean isSameUser = principal.getName().equals(entryUser.convertToKey());
      boolean isAdmin = !isSameUser && securityEngine.checkPermission(
         principal, ResourceType.SECURITY_USER, entryUser, ResourceAction.ADMIN);

      return (isSameUser || isAdmin) &&
         securityEngine.checkPermission(
            principal, ResourceType.MY_DASHBOARDS, "*", ResourceAction.READ);
   }

   private final MVManager mvManager;
   private final SecurityEngine securityEngine;
   private final ScheduleManager scheduleManager;
   private final Cluster cluster;

   private final ExecutorService analyzePool =
      Executors.newFixedThreadPool(4, new GroupedThreadFactory());
   private final ExecutorService remoteCreatePool =
      Executors.newCachedThreadPool(new GroupedThreadFactory());
   public static final String MV_TASK_PREFIX = Util.MV_TASK_PREFIX;
   public static final String MV_TASK_STAGE_PREFIX = Util.MV_TASK_STAGE_PREFIX;
   private static final String ANALYSIS_STATUS_MAP =
      MVSupportService.class.getName() + ".analysisStatusMap";
   private static final long ANALYSIS_STATUS_MAP_CLEANUP_INTERVAL = 1200000L; // 20 min
   // covers the window between persisting an analysis worksheet and publishing its status
   private static final long ORPHAN_WORKSHEET_GRACE_PERIOD = 2400000L; // 40 min

   private static final Logger LOG = LoggerFactory.getLogger(MVSupportService.class);

   private static final class GroupedThreadFactory implements ThreadFactory {
      @Override
      public Thread newThread(Runnable r) {
         GroupedThread thread = new GroupedThread(r);
         thread.setDaemon(true);
         return thread;
      }
   }

   public static final class MVCandidate implements Serializable {
      public MVCandidate(String id) {
         this.id = id;
      }

      public MVCandidate(String id, List<String> parentIds) {
         this.id = id;
         this.parentIds = parentIds;
      }

      public String getId() {
         return id;
      }

      public List<String> getParentIds() {
         return parentIds;
      }

      @Override
      public boolean equals(Object o) {
         if(this == o) {
            return true;
         }

         if(o == null || getClass() != o.getClass()) {
            return false;
         }

         MVCandidate that = (MVCandidate) o;
         return Objects.equals(id, that.id) && Objects.equals(parentIds, that.parentIds);
      }

      @Override
      public int hashCode() {
         return Objects.hash(id, parentIds);
      }

      private String id;
      private List<String> parentIds;
   }
}
