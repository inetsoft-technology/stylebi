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
package inetsoft.mv;

import inetsoft.analytic.composition.event.CheckMissingMVEvent;
import inetsoft.mv.data.MV;
import inetsoft.mv.data.MVStorage;
import inetsoft.mv.fs.*;
import inetsoft.mv.fs.internal.AbstractFileSystem;
import inetsoft.mv.fs.internal.ClusterUtil;
import inetsoft.mv.trans.UserInfo;
import inetsoft.mv.util.MVRule;
import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.Util;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.NoSuchFileException;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Stream;

/**
 * MVManager, manages mvs.
 *
 * @author InetSoft Technology
 * @version 10.2
 */
public final class MVManager implements MessageListener {
   /**
    * Change event, per-transaction event, which should be fired after the
    * change process is over. It's useful for listeners like to be notified
    * but not care how when mv manager changes.
    */
   public static final String MV_CHANGE_EVENT = "mv_change";

   /**
    * Get the mv manager.
    */
   public static MVManager getManager() {
      return ConfigurationContext.getContext().getSpringBean(MVManager.class);
   }

   /**
    * Create an instance of MVManager.
    */
   public MVManager(Cluster cluster) {
      this.cluster = cluster;
      cluster.addMessageListener(this);
   }

   @Override
   public void messageReceived(MessageEvent event) {
      if(event.getMessage() instanceof MVChangedMessage message) {
         handleEvent(message.getSrc(), message.getName(), message.getOldValue(), message.getNewValue());
      }
   }

   /**
    * Get the MVDef by providing mv name.
    */
   public MVDef get(String name) {
      return get(name, null);
   }

   /**
    * Get the MVDef by providing mv name.
    */
   public MVDef get(String name, String orgId) {
      if(name == null) {
         return null;
      }

      if(orgId == null) {
         orgId = SUtil.getOrgIDFromMVPath(name.toString()) ;
      }

      if(!mvs.containsKey(name, orgId)) {
         return null;
      }

      return mvs.get(name, orgId);
   }

   /**
    * Check if MV is required and if throw an exception if it is.
    */
   public RuntimeMV findRuntimeMV(final AssetEntry entry, final Viewsheet vs,
                                  String vassembly, final String tname,
                                  final XPrincipal user,
                                  final ViewsheetSandbox vbox, boolean runtime)
   {
      return findRuntimeMV(entry, vs, vassembly, tname, user, vbox, runtime, false);
   }

   /**
    * Check if MV is required and if throw an exception if it is.
    * Create MV if MV is missing and on-demand is true.
    */
   public RuntimeMV findRuntimeMV(
      final AssetEntry entry, final Viewsheet vs, String vassembly,
      final String tname, final XPrincipal user, final ViewsheetSandbox vbox,
      boolean runtime, boolean findOnly)
   {
      if(entry == null) {
         return null;
      }

      if(entry.isWorksheet()) {
         MVDef mv = findMV(entry, tname, user, null);

         // an mv that is not created (yet) has no data to query
         if(mv != null && mv.isSuccess()) {
            return new RuntimeMV(entry, null, null, tname, mv.getName(),
                                 false, mv.getLastUpdateTime(), null);
         }
         else {
            return null;
         }
      }

      MVDef mv = findMV(entry, tname, user, null, vbox.getParentVsIds());
      RuntimeMV rmv = null;

      if(mv != null && vs != null && !isCalcFieldsValid(mv, vs)) {
         remove(mv, entry.getPath());
         mv = null;
      }

      // the data of an expression column was computed by the expression at build time, don't
      // use the mv once the expression is edited, or the table is otherwise edited (filter,
      // join, aggregate, ...). the mv is replaced (re-analysis or on-demand creation), it's
      // not removed here as this is on the query path.
      if(mv != null && vs != null && mv.isStale(vs.getBaseWorksheet())) {
         mv = null;
      }

      MVDef smv = mv != null ? null : getSubMV(entry, tname, user, vbox.getParentVsIds());

      // same for the sub mv, or the association mv
      if(smv != null && vs != null && smv.isStale(vs.getBaseWorksheet())) {
         smv = null;
      }

      if(mv != null && !mv.isSuccess()) {
         mv = null;
      }

      if(smv != null && !smv.isSuccess()) {
         smv = null;
      }

      if(mv != null) {
         rmv = new RuntimeMV(entry, vs, vassembly, tname, mv.getName(), false,
            mv.getLastUpdateTime(), mv.getParentVsIds());
      }
      // contains mv? mark this table as mv table
      else if(smv != null) {
         // Bug #62332, return a physical mv for association mv
         rmv = new RuntimeMV(entry, vs, vassembly, tname,
                             smv.isAssociationMV() ? smv.getName() : null, false,
                             smv.getLastUpdateTime(), smv.getParentVsIds());
      }

      // fix bug1366967696412, do not create mv for new viewsheet
      if(entry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         return rmv;
      }

      if("true".equals(entry.getProperty("mv_ignored")) || findOnly) {
         return rmv;
      }

      boolean failed = "true".equals(entry.getProperty("mv_creation_failed"));

      // if this is from a recreateMVOnDemand, and the mv will not be
      // created, we need to trigger a refresh so the data could be
      // fetched from a real-time query
      if(rmv == null && tname.equals("__anyt__") && failed && vs != null) {
         processMissingMV(vs, null, runtime);
         // if no exception is thrown, refresh with realtime query data
         entry.setProperty("mv_ignored", "true");
         throwCheckMV(entry);
      }

      final String key = entry + ":" + user;
      long mvTS = rmv != null ? rmv.getMVLastUpdateTime() : 0;
      boolean expiredRemoved = false;
      final long expiredTS = mvTS;

      // an mv past mv.maxAge is removed when it is looked up (what the periodic cleanup would
      // do) and then handled as a missing mv. if a rebuild is already pending, it is not deleted
      // again, the viewer just waits as for a missing mv.
      if(rmv != null && runtime && MVRule.isExpired(mvTS)) {
         MVDef expiredDef = mv != null ? mv : smv;

         if(!pending.containsKey(key) && expiredDef != null) {
            MVRule.removeIfExpired(this, expiredDef);
         }

         rmv = null;
         expiredRemoved = true;
      }

      final boolean expiredRemovedFinal = expiredRemoved;
      final boolean stale = rmv != null && runtime && MVRule.isStale(mvTS) &&
         !pending.containsKey(key);
      final boolean columnMissing = "true".equals(entry.getProperty("mv_column_missing"));
      final boolean mvMissing = rmv == null;
      boolean needsRebuild = columnMissing || stale;

      if((mvMissing || needsRebuild) && vs != null) {
         entry.setProperty("mv_column_missing", "false");
         boolean ondemand = !SUtil.isSharedDefaultOrgDashboard(entry) && (vs.getViewsheetInfo().isMVOnDemand() &&
            "true".equals(SreeEnv.getProperty("mv.ondemand")) ||
            runtime && mvMissing && MVRule.isAuto() ||
            stale) && !failed;

         if(ondemand) {
            // bug #82941: the MV of this table is not used because its numeric data is
            // inexact, and a rebuild would store it the same way, so don't build it again.
            // only this table is affected, the entry's other tables are still built
            if(mvMissing && hasInexactMV(entry, tname)) {
               LOG.debug("Materialized view is not created on demand, a measure has values " +
                            "a double can't hold exactly: asset={}, table={}", entry, tname);
               return null;
            }

            SecurityProvider provider = SecurityEngine.getSecurity().getSecurityProvider();

            // check for permission
            if(provider != null && !provider.checkPermission(user, ResourceType.MATERIALIZATION,
                                                             "*", ResourceAction.ACCESS))
            {
               // the permission only gates the rebuild; an existing (stale) mv is still used
               return columnMissing ? null : rmv;
            }

            // prevent create too many thread for one key
            // this also not perfect, but can prevent most case
            boolean contains;

            synchronized(pending) {
               contains = pending.containsKey(key);

               if(!contains) {
                  pending.put(key, NULL_CREATOR);
               }
            }

            if(!contains) {
               if(expiredRemovedFinal) {
                  LOG.info("Recreating MV as it exceeds max age: {} updated at {}",
                           entry, new Date(expiredTS));
               }
               else if(stale) {
                  LOG.info("Recreating MV as it exceeds freshness: {} updated at {}",
                           entry, new Date(mvTS));
               }

               String orgID = OrganizationManager.getInstance().getCurrentOrgID();

               (new GroupedThread(ThreadContext.getContextPrincipal()) {
                  @Override
                  protected void doRun() {
                     try {
                        OrganizationContextHolder.setCurrentOrgId(orgID);
                        // don't ues stale cache data if updating stale mv. in this case
                        // the stale mv is used and the update in background should get the
                        // most up-to-date data
                        ThreadContext.setSessionInfo("data.cache.no.stale",
                                                      (stale || expiredRemovedFinal) + "");
                        // make sure runtime refs are populated
                        vbox.setMVDisabled(columnMissing || mvMissing);

                        // the mv eanble status may be changed in other thread,
                        // here simply catch the exception and do nothing
                        try {
                           vbox.updateAssemblies();
                        }
                        catch(Exception ex) {
                           // ignore it
                        }
                        finally {
                           vbox.setMVDisabled(false);
                        }

                        createMV(entry, vs, tname, user, vbox);

                        // if called from recreateMVOnDemand, the mv has
                        // already failed so if it fails again, we shouldn't
                        // try again
                        if(tname.equals("__anyt__")) {
                           entry.setProperty("mv_creation_failed", "true");
                        }
                        // MV not created and there is no error,
                        // maybe embedded table or mv is not possible,
                        // don't try again or it will be an infinite loop
                        else if(findMV(entry, tname, user, null) == null &&
                                !containsSubMV(entry, tname, user))
                        {
                           entry.setProperty("mv_ignored", "true");
                        }
                     }
                     catch(Exception ex) {
                        entry.setProperty("mv_creation_failed", "true");
                        LOG.warn("On-demand creation of " +
                           "materialized view failed: asset=" + entry +
                           ", table=" + tname + ", user=" + user, ex);
                     }
                     finally {
                        if(MVRule.isAuto()) {
                           long now = System.currentTimeMillis();

                           if(now > lastCleanup + 60 * 60000) {
                              lastCleanup = now;
                              MVRule.cleanup();
                           }
                        }

                        pending.remove(key);
                        OrganizationContextHolder.clear();
                     }
                  }
               }).start();
            }

            // if data is cached, don't wait for MV, proceed and use the cached data.
            // and build the MV in background
            if(mvMissing && !Drivers.getInstance().isDataCached()) {
               // thread exception if waiting for MV, and the viewer will refresh
               // and wait for MV to complete
               throwCheckMV(entry);
            }
         }
         //bug1397630133880, mv is not ondemand, do not process miss.
//         else {
//            processMissingMV(vs, entry, runtime);
//         }
      }

      return rmv;
   }

   /**
    * Check if the calc fields in the MV contains the same expression
    * as the viewsheet.
    */
   private boolean isCalcFieldsValid(MVDef mv, Viewsheet vs) {
      CalculateRef[] vcalcs = vs.getCalcFields(mv.getBoundTable());

      if(vcalcs == null) {
         return true;
      }

      List<MVColumn> mcalcs = mv.getColumns();

      for(CalculateRef calc1 : vcalcs) {
         if(!calc1.isBaseOnDetail()) {
            continue;
         }

         boolean isValid = false;

         for(MVColumn mcol : mcalcs) {
            ColumnRef col = mcol.getColumn();

            if(col instanceof CalculateRef) {
               CalculateRef calc2 = (CalculateRef) col;
               ExpressionRef expr1 = (ExpressionRef) calc1.getDataRef();
               ExpressionRef expr2 = (ExpressionRef) calc2.getDataRef();

               if(Tool.equals(expr1.getExpression(), expr2.getExpression())) {
                  isValid = true;
                  break;
               }
            }
            // incremental (local) mv would lose the col type. CalculateRef would become
            // ColumnRef after update. we could fix it in MVColumn write/parse. but that
            // poses backward compatibility problem. this maybe an issue if the CalculateRef
            // expression is changed and the old mv would still match. but that doesn't seem
            // much different from regular column where cached data is used. should be ok
            // to require user to recreate mv
            else if(calc1.equals(col)) {
               isValid = true;
               break;
            }
         }

         if(!isValid) {
            return false;
         }
      }

      return true;
   }

   /**
    * Process the case when no MV is created on demand.
    */
   private void processMissingMV(Viewsheet vs, AssetEntry entry, boolean runtime) {
      boolean required = "true".equals(SreeEnv.getProperty("mv.required"));
      boolean metadata = "true".equals(SreeEnv.getProperty("mv.metadata"));

      if(required && runtime) {
         String msg = Catalog.getCatalog().getString("vs.mv.missing");
         throw new MessageException(msg, LogLevel.ERROR);
      }
      else if(metadata && !runtime) {
         vs.getViewsheetInfo().setMetadata(true);
         String msg = Catalog.getCatalog().getString("vs.mv.missing");

         if(entry != null) {
            ConfirmException confirm = new ConfirmException(
               msg, ConfirmException.INFO);
            CheckMissingMVEvent event = new CheckMissingMVEvent(entry);
            event.setRefreshDirectly(true);
            event.setBackground(true);
            confirm.setEvent(event);
            throw confirm;
         }
         else {
            throw new MessageException(msg, LogLevel.ERROR);
         }
      }
   }

   /**
    * Throw the CheckMVEvent.
    */
   private void throwCheckMV(AssetEntry entry) {
      LOG.debug("Check MV event being thrown", new Exception("Stack trace"));
      String msg = Catalog.getCatalog().getString("vs.mv.prepare");
      ConfirmException progress = new ConfirmException(
         msg, ConfirmException.PROGRESS);
      progress.setEvent(new CheckMissingMVEvent(entry));
      throw progress;
   }

   /**
    * Check if MV is being generated.
    */
   public boolean isPending(AssetEntry entry, XPrincipal user) {
      return pending.containsKey(entry + ":" + user);
   }

   /**
    * Cancel the pending MV.
    */
   public void cancelMV(AssetEntry entry, XPrincipal user) {
      synchronized(pending) {
         String key = entry + ":" + user;
         MVCreator job = pending.get(key);

         if(job != null) {
            job.cancel();
         }

         pending.remove(key);
      }
   }

   /**
    * Create the on-demand MV for a viewsheet.
    */
   private void createMV(AssetEntry entry, Viewsheet vs, String tname,
                         XPrincipal user, ViewsheetSandbox vbox)
      throws Exception
   {
      // guests are scoped to their own identity too, so the MV is built with the guest's
      // VPM instead of being shared org-wide without VPM
      Identity id = user == null ? null :
         new DefaultIdentity(IdentityID.getIdentityIDFromKey(user.getName()), Identity.USER);
      VSMVAnalyzer analyzer = new VSMVAnalyzer(entry.toIdentifier(), vs, id, vbox, false,
                                               null);
      String key = entry + ":" + user;
      boolean full = vs.getViewsheetInfo().isFullData();

      try {
         // always create full data when on-demand
         vs.getViewsheetInfo().setFullData(true);
         MVDef[] defs = analyzer.analyze();

         for(MVDef mv : defs) {
            if(mv.getCycle() == null) {
               mv.setCycle(dcycle);
            }
         }

         List<MVDef> list = Arrays.asList(defs);
         List<UserInfo> hints = new ArrayList<>();
         list = SharedMVUtil.shareAnalyzedMV(list, hints);
         defs = list.toArray(new MVDef[0]);
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();

         // mv is not available for this table? don't recreate all
         if("__anyt__".equals(tname) ||
            findMV0(defs, entry, tname, user, null, null) != null ||
            containsSubMV0(defs, entry, tname, user))
         {
            for(MVDef mv : defs) {
               // MVDef may be modified but the changes shouldn't persist. This would be
               // consistent with MVAction where MVDef is cloned/serialized.
               MVDef mv0 = (MVDef) mv.clone();
               MVCreator job = MVTool.newMVCreator(mv0);

               // if it's not in pending, it's canceled
               if(!pending.containsKey(key)) {
                  break;
               }

               pending.put(key, job);

               try {
                  // Bug #79854, the incremental update stores its read start in the MV file
                  long previous = mv.getLastUpdateTime();

                  if(job.create()) {
                     getOrgLock(orgId).writeLock().lock();

                     try {
                        // refresh() stamped the cloned def in the manager, not mv, so
                        // take the current stamp from the manager entry
                        MVDef existing = get(mv.getName());
                        long current = existing == null ? previous : existing.getLastUpdateTime();
                        mv.updateLastUpdateTimeAfterCreate(previous, current); // set update ts
                        // the build succeeded on the clone, a reused stored def may be unsuccessful
                        mv.setSuccess(true);
                        add(mv);
                        SharedMVUtil.shareCreatedMV(mv);
                     }
                     finally {
                        getOrgLock(orgId).writeLock().unlock();
                     }
                  }
               }
               finally {
                  job.removeMessageListener();
               }
            }
         }
      }
      finally {
         vs.getViewsheetInfo().setFullData(full);
      }
   }

   /**
    * Get the MVDef by providing viewsheet entry and table name.
    * @param entry the viewsheet entry.
    * @param tname the worksheet data table name.
    * @param ptname the parent table name if this is a sub-table.
    */
   public MVDef findMV(AssetEntry entry, final String tname, XPrincipal user, String ptname) {
      return findMV(entry, tname, user, ptname, null);
   }

   /**
    * Get the MVDef by providing viewsheet entry and table name.
    * @param entry the viewsheet entry.
    * @param tname the worksheet data table name.
    * @param ptname the parent table name if this is a sub-table.
    */
   public MVDef findMV(AssetEntry entry, final String tname, XPrincipal user, String ptname,
                       List<String> parentVsIds)
   {
      return findMV0(list(false), entry, tname, user, ptname, parentVsIds);
   }

   /**
    * List all avaliable mvs which approach the filter.
    */
   private MVDef[] list(MVDef[] defs, MVFilter filter) {
      List<MVDef> list = new ArrayList<>();

      for(MVDef def : defs) {
         if(filter.accept(def)) {
            list.add(def);
         }
      }

      // sorts the mv list so that the VS MVs come first and WS MVs come last
      // make sure that viewsheets with parent ids come first
      list.sort((mvDef1, mvDef2) -> {
         boolean isVs1 = mvDef1.getVsId() != null;
         boolean isVs2 = mvDef2.getVsId() != null;

         // Viewsheet MVs come before Worksheet MVs
         if(isVs1 && !isVs2) {
            return -1;
         }

         if(!isVs1 && isVs2) {
            return 1;
         }

         // Among Viewsheet MVs, those with parents come first
         if(isVs1 && isVs2) {
            boolean hasParents1 = mvDef1.getParentVsIds() != null;
            boolean hasParents2 = mvDef2.getParentVsIds() != null;

            if(hasParents1 && !hasParents2) {
               return -1;
            }

            if(!hasParents1 && hasParents2) {
               return 1;
            }
         }

         return 0;
      });

      MVDef[] arr = new MVDef[list.size()];
      list.toArray(arr);
      return arr;
   }

   /**
    * Find the specified mv.
    */
   private MVDef findMV0(MVDef[] defs, AssetEntry entry, final String tname,
                         final XPrincipal user, final String ptname,
                         List<String> parentVsIds)
   {
      if(entry == null) {
         return null;
      }

      final String sheetId = entry.toIdentifier();
      boolean wsMV = entry.isWorksheet();
      MVFilter match = def -> {
         if(def.isWSMV() != wsMV) {
            return false;
         }

         if(wsMV) {
            if(!def.getMetaData().isRegistered(sheetId, tname)) {
               return false;
            }
         }
         else {
            boolean sub = ptname != null;

            if(def.isSub() != sub) {
               return false;
            }

            if(!def.getMetaData().isRegistered(sheetId)) {
               return false;
            }

            if(!Tool.equals(tname, def.getBoundTable())) {
               return false;
            }

            if(sub && !ptname.equals(def.getMVTable())) {
               return false;
            }

            if(def.getParentVsIds() != null) {
               return def.getParentVsIds().equals(parentVsIds);
            }
         }

         if(!def.isValidMV()) {
            LOG.warn("Materialized view is not compatible and must be recreated: " +
                        "asset={}, table={}, user={}", sheetId, tname, user);
            return false;
         }

         return true;
      };
      MVFilter filter = def -> match.accept(def) && isExactMV(def, sheetId, tname);

      MVDef[] marr = list(defs, filter);

      // 1. try hitting mv for user directly
      Identity id = user == null ? null : new DefaultIdentity(IdentityID.getIdentityIDFromKey(user.getName()), Identity.USER);
      Identity systemAdmin = new DefaultIdentity(IdentityID.getIdentityIDFromKey(XPrincipal.SYSTEM), Identity.USER);

      // an mv built for the user itself comes first. an mv built for another identity is
      // only used if the VPM gives the user the same data (Bug #78390)
      for(MVDef def : marr) {
         if(isUserMV(def, id)) {
            return def;
         }
      }

      if(marr.length > 0 && SUtil.isDefaultVSGloballyVisible(user) &&
         !Tool.equals(user.getOrgId(), entry.getOrgID()) &&
         Tool.equals(entry.getOrgID(), Organization.getDefaultOrganizationID()))
      {
         for(MVDef def : marr) {
            if(isVPMCompatible(def, user)) {
               return def;
            }
         }

         return null;
      }

      for(MVDef def : marr) {
         if((def.containsUser(id) || def.containsUser(systemAdmin)) &&
            isVPMCompatible(def, user))
         {
            return def;
         }
      }

      // 2. try hitting mv for group
      String[] groups = user == null ? null : XUtil.getUserGroups(user, true);

      for(int i = 0; groups != null && i < groups.length; i++) {
         id = new DefaultIdentity(groups[i], Identity.GROUP);

         for(MVDef def : marr) {
            if(def.containsUser(id) && isVPMCompatible(def, user)) {
               return def;
            }
         }
      }

      // 3. try hitting mv for role
      IdentityID[] roles = user == null ? null : XUtil.getUserRoles(user, true);

      for(int i = 0; roles != null && i < roles.length; i++) {
         id = new DefaultIdentity(roles[i], Identity.ROLE);

         for(MVDef def : marr) {
            if(def.containsUser(id) && isVPMCompatible(def, user)) {
               return def;
            }
         }
      }

      return null;
   }

   /**
    * Check if an MV holds its numeric data exactly. An MV whose long or decimal measure reaches
    * 2^53 is not used, the table is queried live instead (bug #82941).
    */
   private static boolean isExactMV(MVDef def, String sheetId, String tname) {
      if(def.hasInexactNumericData()) {
         // logged once per MV, the lookup runs on every query of the table
         if(INEXACT_MV_LOGGED.add(def.getName())) {
            LOG.info("Materialized view {} is not used, it holds numeric values of 2^53 or " +
                        "more (e.g. 64-bit ids) that it can't store exactly, the table is " +
                        "queried live: asset={}, table={}", def.getName(), sheetId, tname);
         }
         else {
            LOG.debug("Materialized view {} is not used, a measure has values a double " +
                         "can't hold exactly: asset={}, table={}", def.getName(), sheetId, tname);
         }

         return false;
      }

      return true;
   }

   /**
    * Check if an MV of a viewsheet table is not used because its numeric data is inexact
    * (bug #82941). Building it again would not change that.
    */
   private boolean hasInexactMV(AssetEntry entry, String tname) {
      final String vsId = entry.toIdentifier();

      return list(false, def -> !def.isWSMV() && def.getMetaData() != null &&
         def.getMetaData().isRegistered(vsId) && Tool.equals(tname, def.getBoundTable()) &&
         def.hasInexactNumericData()).length > 0;
   }

   /**
    * Check if sub MVDef exists by providing viewsheet entry and table name.
    */
   public boolean containsSubMV(AssetEntry entry, final String tname, XPrincipal user) {
      return containsSubMV0(list(false), entry, tname, user);
   }

   /**
    * Check if contains sub mv for the specified table.
    */
   private boolean containsSubMV0(MVDef[] defs, AssetEntry entry,
                                  final String tname, XPrincipal user)
   {
      return getSubMV0(defs, entry, tname, user, null) != null;
   }

   public MVDef getSubMV(AssetEntry entry, String tname, XPrincipal user, List<String> parentVsIds)
   {
      return getSubMV0(list(false), entry, tname, user, parentVsIds);
   }

   private MVDef getSubMV0(MVDef[] defs, AssetEntry entry, final String tname, XPrincipal user,
                           List<String> parentVsIds)
   {
      if(entry == null) {
         return null;
      }

      final String vsId = entry.toIdentifier();

      MVFilter match = def -> {
         // only check sub mv
         if(!def.isSub()) {
            return false;
         }

         // only check vs mv
         if(def.isWSMV()) {
            return false;
         }

         if(!def.getMetaData().isRegistered(vsId)) {
            return false;
         }

         if(!Tool.equals(tname, def.getBoundTable())) {
            return false;
         }

         if(def.getParentVsIds() != null) {
            return def.getParentVsIds().equals(parentVsIds);
         }

         return true;
      };
      MVFilter filter = def -> match.accept(def) && isExactMV(def, vsId, tname);

      MVDef[] marr = list(defs, filter);

      // 1. try hitting mv for user directly
      Identity id = user == null ? null : new DefaultIdentity(IdentityID.getIdentityIDFromKey(user.getName()), Identity.USER);
      Identity systemAdmin = new DefaultIdentity(IdentityID.getIdentityIDFromKey(XPrincipal.SYSTEM), Identity.USER);

      // same as findMV0 (Bug #78390)
      for(MVDef def : marr) {
         if(isUserMV(def, id)) {
            return def;
         }
      }

      for(MVDef def : marr) {
         if((def.containsUser(id) || def.containsUser(systemAdmin)) &&
            isVPMCompatible(def, user))
         {
            return def;
         }
      }

      // 2. try hitting mv for group
      String[] groups = user == null ? null : XUtil.getUserGroups(user, true);

      for(int i = 0; groups != null && i < groups.length; i++) {
         id = new DefaultIdentity(groups[i], Identity.GROUP);

         for(MVDef def : marr) {
            if(def.containsUser(id) && isVPMCompatible(def, user)) {
               return def;
            }
         }
      }

      // 3. try hitting mv for role
      IdentityID[] roles = user == null ? null : XUtil.getUserRoles(user, true);

      for(int i = 0; roles != null && i < roles.length; i++) {
         id = new DefaultIdentity(roles[i], Identity.ROLE);

         for(MVDef def : marr) {
            if(def.containsUser(id) && isVPMCompatible(def, user)) {
               return def;
            }
         }
      }

      return null;
   }

   /**
    * Check if the mv is built for the specified user identity itself.
    */
   private static boolean isUserMV(MVDef def, Identity id) {
      Identity[] users = def.getUsers();

      if(id == null || users == null) {
         return false;
      }

      for(Identity user1 : users) {
         if(user1.equals(id)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if an mv that is not built for the user itself (system user, no user, group,
    * role, or a default org mv seen from another org) can be used by the user. The mv data
    * is filtered by the VPM of the identity it's built for, so the VPM must give the user
    * the same query as that identity (Bug #78390). The result is cached until the mv, a data
    * source or a data model (including its VPMs) changes, the user's roles or groups change,
    * or it expires.
    */
   private static boolean isVPMCompatible(MVDef def, XPrincipal user) {
      MVMetaData data = def.getMetaData();

      // the mv data is not filtered by VPM
      if(data != null && data.isBypassVPM()) {
         return true;
      }

      // the build plan depends on the org the data sources and models are read from
      String mvKey = def.getName() + "\n" + def.getLastUpdateTime() + "\n" +
         Arrays.toString(def.getUsers()) + "\n" +
         OrganizationManager.getInstance().getCurrentOrgID();
      String key = mvKey + "\n" + getVPMUserKey(user);
      VPMCheck check = VPM_CHECKS.get(key);

      if(check != null && check.isValid()) {
         return check.compatible;
      }

      long generation = VPM_GENERATION.get();
      boolean cacheable = listenDataSourceRegistry();
      String buildPlan = getBuildPlan(def, mvKey, cacheable);
      boolean compatible = def.isPlanEqual(user, buildPlan);

      // expected for every VPM-restricted user, so not logged at info level
      if(!compatible) {
         LOG.debug("Materialized view {} is not used for user {}, the VPM gives the user " +
                     "a different query than the identity the view is built for",
                  def.getName(), user == null ? null : user.getName());
      }

      // don't cache a result computed while a data source or data model changed
      if(cacheable && generation == VPM_GENERATION.get()) {
         VPM_CHECKS.put(key, new VPMCheck(compatible));
      }

      return compatible;
   }

   /**
    * Get the plan of the identity the mv is built for, computed once per mv until the
    * cached VPM checks are cleared or it expires.
    *
    * @return the plan or <tt>null</tt> if it can't be created.
    */
   private static String getBuildPlan(MVDef def, String mvKey, boolean cacheable) {
      BuildPlan plan = BUILD_PLANS.get(mvKey);

      if(plan != null && plan.isValid()) {
         return plan.plan;
      }

      long generation = VPM_GENERATION.get();
      String plan0;

      try {
         plan0 = def.getBuildPlan();
      }
      catch(Throwable ex) {
         // the failure isn't cached, so only report it once per view until the next change
         if(BUILD_PLAN_FAILURES.put(mvKey, Boolean.TRUE) == null) {
            LOG.info("Materialized view {} is not used for any other identity than it is " +
                        "built for, failed to create its sql plan: {}", def.getName(),
                     ex.toString());
         }

         LOG.debug("Failed to create sql plan for materialized view {}", def.getName(), ex);
         return null;
      }

      if(cacheable && generation == VPM_GENERATION.get()) {
         BUILD_PLANS.put(mvKey, new BuildPlan(plan0));
      }

      return plan0;
   }

   /**
    * Get the key of what a VPM sees of the user.
    */
   private static String getVPMUserKey(XPrincipal user) {
      if(user == null) {
         return "";
      }

      return user.getName() + "\n" + user.getOrgId() + "\n" +
         OrganizationManager.getInstance().getCurrentOrgID() + "\n" +
         Arrays.toString(XUtil.getUserRoles(user, true)) + "\n" +
         Arrays.toString(XUtil.getUserGroups(user, true));
   }

   /**
    * Make sure the cached VPM checks are cleared when a data source or data model
    * (including its VPMs) changes on this node or another node.
    *
    * @return <tt>true</tt> if the checks can be cached.
    */
   private static boolean listenDataSourceRegistry() {
      try {
         DataSourceRegistry registry = DataSourceRegistry.getRegistry();

         if(registry == null) {
            return false;
         }

         synchronized(VPM_CHECKS) {
            if(registry != vpmRegistry) {
               if(vpmRegistry != null) {
                  vpmRegistry.removeRefreshedListener(VPM_CHECK_CLEANER);
                  vpmRegistry.removeModifiedListener(VPM_CHECK_CLEANER);
               }

               registry.addRefreshedListener(VPM_CHECK_CLEANER);
               registry.addModifiedListener(VPM_CHECK_CLEANER);
               vpmRegistry = registry;
               clearVPMChecks();
               return false;
            }
         }

         return true;
      }
      catch(Exception ex) {
         LOG.debug("Failed to listen to data source changes, VPM checks are not cached", ex);
         return false;
      }
   }

   private static void clearVPMChecks() {
      VPM_GENERATION.incrementAndGet();
      VPM_CHECKS.clear();
      BUILD_PLANS.clear();
      BUILD_PLAN_FAILURES.clear();
   }

   /**
    * A cached result of isVPMCompatible.
    */
   private static final class VPMCheck {
      VPMCheck(boolean compatible) {
         this.compatible = compatible;
         this.time = System.currentTimeMillis();
      }

      boolean isValid() {
         return System.currentTimeMillis() - time < VPM_CHECK_TIMEOUT;
      }

      private final boolean compatible;
      private final long time;
   }

   /**
    * A cached plan of the identity an mv is built for.
    */
   private static final class BuildPlan {
      BuildPlan(String plan) {
         this.plan = plan;
         this.time = System.currentTimeMillis();
      }

      boolean isValid() {
         return System.currentTimeMillis() - time < VPM_CHECK_TIMEOUT;
      }

      private final String plan;
      private final long time;
   }

   /**
    * Add one mv.
    */
   public void add(MVDef mv) {
      add(mv, true);
   }

   /**
    * Add one mv.
    */
   public void add(MVDef mv, boolean event) {
      add(mv, event, OrganizationManager.getInstance().getCurrentOrgID());
   }

   /**
    * Add one mv to an explicitly supplied organization. Callers that run off the request thread
    * have no context principal, so the current organization would fall back to the host
    * organization.
    */
   public void add(MVDef mv, boolean event, String orgID) {
      if(mv == null) {
         return;
      }

      final String org =
         orgID == null ? OrganizationManager.getInstance().getCurrentOrgID() : orgID;

      try {
         OrganizationManager.runInOrgScope(org, () -> mvs.put(mv.getName(), mv, org));

         if(event) {
            fireEvent("mvmanager_" + mv.getName(), MV_CHANGE_EVENT, null, null, org);
         }
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to save MV definition", e);
      }
   }

   /**
    * Check if contains one mv.
    */
   public boolean containsMV(MVDef mv) {
      return mv != null && mvs.containsKey(mv.getName());
   }

   /**
    * Check if contains mv for the specified mv entry.
    */
   public boolean containsMV(AssetEntry ventry) {
      if(ventry == null) {
         return false;
      }

      final String identifier = ventry.toIdentifier();
      MVDef[] list = list(false, def -> identifier.equals(def.getVsId()));

      return list.length > 0;
   }

   /**
    * Find all sheets based on the worksheet entry.
    */
   public String[] findSheets(AssetEntry wentry, boolean ws) {
      if(wentry == null) {
         return new String[0];
      }

      final String wsId = wentry.toIdentifier();

      MVDef[] list = list(false, def -> {
         if(def.isWSMV() != ws) {
            return false;
         }

         if(ws) {
            for(String sheet : def.getMetaData().getRegisteredSheets()) {
               if(Tool.equals(wsId, sheet)) {
                  return true;
               }
            }
         }
         else {
            return Tool.equals(wsId, def.getWsId());
         }

         return false;
      });

      Set<String> sheetNames = new LinkedHashSet<>();

      for(MVDef mvDef : list) {
         if(mvDef.getMetaData() == null) {
            continue;
         }

         String[] sheets = mvDef.getMetaData().getRegisteredSheets();

         for(String sheet : sheets) {
            AssetEntry assetEntry = AssetEntry.createAssetEntry(sheet);
            sheetNames.add(assetEntry.getName());
         }
      }

      return sheetNames.toArray(new String[0]);
   }

   /**
    * Remove a registered sheet from mv.
    */
   public boolean remove(MVDef def, String sheetName) {
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();

      try {
         boolean changed = def.getMetaData().unregister(sheetName);

         if(def.getMetaData().getRegisteredSheets().length <= 0) {
            changed = remove(def) || changed;

            if(LOG.isDebugEnabled()) {
               LOG.debug("MV is no longer used after deleting " + sheetName +
                            ": " + def.getName());
            }

            ClusterUtil.deleteClusterMV(def.getName());
         }

         return changed;
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   /**
    * Remove one mv.
    * @return removed successful.
    */
   public boolean remove(MVDef mv) {
      return remove(mv, true);
   }

   /**
    * Remove one mv.
    * @param event true to fire a change event.
    * @return removed successful.
    */
   public boolean remove(MVDef mv, boolean event) {
      return remove(mv, event, OrganizationManager.getInstance().getCurrentOrgID());
   }

   public boolean remove(MVDef mv, boolean event, String orgID) {
      if(mv == null) {
         return false;
      }

      orgID = orgID == null ? OrganizationManager.getInstance().getCurrentOrgID() : orgID;

      mv.container = mv.getContainer();
      boolean success = mvs.remove(mv.getName(), orgID) != null;

      if(success) {
         mv.dispose();
      }

      if(event) {
         fireEvent("mvmanager_" + mv.getName(), MV_CHANGE_EVENT, null, null);
      }

      return success;
   }

   /**
    * List all MVs.
    */
   public MVDef[] list(boolean sort) {
      return list(sort, null);
   }

   public MVDef[] list(boolean sort, MVFilter filter) {
      return list(sort, filter, null);
   }

   /**
    * List all MVs.
    */
   public MVDef[] list(boolean sort, MVFilter filter, Principal principal) {
      String orgId = null;

      if(principal instanceof SRPrincipal) {
         orgId = ((SRPrincipal) principal).getCurrentOrgId();
         orgId = orgId == null ? Organization.getDefaultOrganizationID() : orgId;
      }

      if(orgId == null) {
         orgId = OrganizationManager.getInstance().getCurrentOrgID();
      }

      String[] orgIDs = new String[1];
      orgIDs[0] = orgId;

      List<MVDef> defs = list(orgIDs);
      Stream<MVDef> stream = defs.stream().filter(def -> def != null);

      if(filter != null) {
         stream = stream.filter(filter::accept);
      }

      if(sort) {
         stream = stream.sorted();
      }

      return stream.toArray(MVDef[]::new);
   }

   /**
    * Gets the names of the registered MVs of an organization without parsing the definitions.
    */
   public Set<String> getRegisteredNames(String orgID) {
      getOrgLock(orgID).readLock().lock();

      try {
         return new HashSet<>(mvs.keySet(orgID));
      }
      finally {
         getOrgLock(orgID).readLock().unlock();
      }
   }

   public List<MVDef> list(String[] orgIDs) {
      List<MVDef> defs = new ArrayList<>();

      for(String orgID : orgIDs) {
         getOrgLock(orgID).readLock().lock();

         try {
            for(String key : mvs.keySet(orgID)) {
               try {
                  MVDef mvDef = mvs.get(key, orgID);

                  if(mvDef != null) {
                     defs.add(mvDef);
                  }
                  else {
                     LOG.warn("Can not find the MV definition: " + key + " " + orgID);
                  }
               }
               catch(Exception e) {
                  LOG.error("Failed to read MV definition: " + key + " " + orgID, e);
               }
            }
         }
         finally {
            getOrgLock(orgID).readLock().unlock();
         }
      }

      return defs;
   }

   /**
    * Triggered when viewsheet is renamed.
    */
   public void renameDependencies(AssetEntry oentry, AssetEntry nentry) {
      // it's not easy to rename mv files, so here we just remove them
      // from file system, then users need to re-create mv
      boolean renamed = !Tool.equals(oentry + "", nentry + "");

      if(renamed) {
         LOG.warn(
            "Materialized view for {} will be removed because the asset is being renamed to {}",
            oentry, nentry);
      }
      else if(nentry != null) {
         AssetEntry pentry = nentry.getParent();
         final String folder = pentry != null ?
            pentry.getDescription(false) : nentry.getParentPath();
         LOG.warn(
            "Materialized view for {} will be removed because the asset is being moved to folder {}",
            oentry, folder);
      }

      removeDependencies(oentry);
   }

   /**
    * Triggered when viewsheet is renamed.
    */
   public void removeDependencies(AssetEntry entry) {
      String orgId = entry == null ? null : entry.getOrgID();
      orgId = orgId == null ? OrganizationManager.getInstance().getCurrentOrgID() : orgId;
      getOrgLock(orgId).writeLock().lock();

      try {
         MVDef[] arr = list(false);
         boolean changed = false;

         for(final MVDef mvDef : arr) {
            if(mvDef.matches(entry)) {
               changed = remove(mvDef) || changed;

               if(LOG.isDebugEnabled()) {
                  LOG.debug("Deleting MV from dependency: " + entry);
               }
            }
         }
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   /**
    * Migrate the private ws and vs to new user.
    * @param oldUser old user.
    * @param newUser new use.
    */
   public void migrateUserAssetsMV(IdentityID oldUser, IdentityID newUser) {
      if(oldUser == null || newUser == null || Tool.equals(oldUser, newUser)) {
         return;
      }

      MVManager manager = MVManager.getManager();
      MVDef[] defs = manager.list(false);

      for(MVDef def : defs) {
         AssetEntry entry = def.getEntry();

         if(entry == null || entry.getScope() != AssetRepository.USER_SCOPE ||
            !Tool.equals(entry.getUser(), oldUser))
         {
            continue;
         }

         AssetEntry newAssetEntry = entry.cloneAssetEntry(oldUser, newUser);

         def.setEntry(newAssetEntry);
         def.setChanged(true);
         manager.add(def);
      }
   }

   public void updateMVUser(IdentityID oldUser, IdentityID newUser) {
      if(oldUser == null || newUser == null || Tool.equals(oldUser, newUser)) {
         return;
      }

      MVManager manager = MVManager.getManager();
      DefaultIdentity oldIdentity = new DefaultIdentity(oldUser, Identity.USER);
      DefaultIdentity newIdentity = new DefaultIdentity(newUser, Identity.USER);

      for(MVDef def : manager.list(false)) {
         if(!def.containsUser(oldIdentity)) {
            continue;
         }

         Identity[] users = def.getUsers();

         if(users == null) {
            continue;
         }

         boolean modified = false;

         for(int i = 0; i < users.length; i++) {
            if(Tool.equals(users[i], oldIdentity)) {
               users[i] = newIdentity;
               modified = true;
            }
         }

         if(modified) {
            def.setChanged(true);
            def.setUsers(users);
            manager.add(def);
         }
      }
   }

   public void copyStorageData(Organization oorg, Organization norg) throws Exception {
      migrateStorageData(oorg, norg, true);
   }

   public void migrateStorageData(Organization oorg, Organization norg, boolean copy)
      throws Exception
   {
      migrateStorageData(oorg, norg, copy, false);
   }

   /**
    * Moves or copies the materialized views of an organization to another one.
    *
    * @param copy   true to keep the materialized views of the source organization.
    * @param resume true if an interrupted id change is resumed (Bug #85358). A materialized view
    *               file that is gone is then skipped, and one that the interrupted run already
    *               moved is accepted.
    */
   public void migrateStorageData(Organization oorg, Organization norg, boolean copy,
                                  boolean resume)
      throws Exception
   {
      mvs.initRoot(norg.getOrganizationID());

      if(mvs.isEmpty()) {
         return;
      }

      String oorgId = oorg.getId();
      String norgId = norg.getId();
      Set<String> keySet = mvs.keySet(oorgId);
      // only for a resume: the file of each definition and the file that it is moved to
      Map<String, String> resumedFiles = resume ? new HashMap<>() : null;

      for(String key : keySet) {
         MVDef mvDef = mvs.get(key, oorgId);
         String oldName = resume && mvDef != null ? mvDef.getName() : null;
         final MVDef newMVDef = mvDef != null && copy ? mvDef.deepClone() : mvDef;

         if(!copy) {
            mvs.remove(key, norgId);
         }

         final String newKey = key.substring(0, key.lastIndexOf("_") + 1) + norgId;
         updateMVDef(newMVDef, oorg, norg);

         if(oldName != null) {
            resumedFiles.put(MVStorage.getFile(oldName), MVStorage.getFile(newMVDef.getName()));
         }

         if(newMVDef != null) {
            int attempts = 0;

            //storage might be initializing, check and retry should prevent race condition with future moves
            while(attempts <= 3) {
               try {
                  OrganizationManager.runInOrgScope(norgId, () -> mvs.put(newKey, newMVDef, norgId));
                  break;
               }
               catch(IOException ex) {
                  attempts ++;

                  if(attempts >= 3) {
                     throw ex;
                  }
                  else {
                     Thread.sleep(500);
                  }
               }
            }
         }
      }

      migrateMVStorage(oorg, norg, copy, resumedFiles);
   }

   /**
    * @param resumedFiles the new file of each old materialized view file if an interrupted id
    *                     change is resumed, null if it is not resumed.
    */
   private void migrateMVStorage(Organization oorg, Organization norg, boolean copy,
                                 Map<String, String> resumedFiles)
      throws Exception
   {
      String oorgId = oorg.getId();
      String norgId = norg.getId();
      boolean idChanged = !Tool.equals(oorgId, norgId);
      String storeId = idChanged ? norgId : oorgId;

      MVStorage mvStorage = MVStorage.getInstance();
      List<String> listFiles = mvStorage.listFiles(oorgId);
      XServerNode server = FSService.getServer(norgId);
      XFileSystem fsys = server.getFSystem();
      XBlockSystem bsys = FSService.getDataNode(oorgId).getBSystem();
      fsys.refresh(bsys, true);
      boolean reloaded = false;
      List<String> missing = new ArrayList<>();

      for(String file : listFiles) {
         String defName = null;
         cluster.lockKey("mv.fs.update");

         try {
            MV source;

            try {
               source = mvStorage.get(file, oorgId);
            }
            catch(NoSuchFileException | FileNotFoundException e) {
               if(resumedFiles == null) {
                  throw e;
               }

               logLostMVFile(mvStorage, file, resumedFiles.get(file), oorgId, storeId, e);
               continue;
            }

            MV mv = (MV) source.clone(oorgId);
            MVDef def = mv.getDef();
            def = def != null && copy ? def.deepClone() : def;
            String oldDefName = def.getName();

            // the new org's file system map can be stale (e.g. a reused org id), reload it from
            // the renamed <new>/fs.xml once, then refresh against the block system
            if(fsys.get(oldDefName) == null && !reloaded && fsys instanceof AbstractFileSystem) {
               reloaded = true;
               ((AbstractFileSystem) fsys).reloadFromDataSpace();
               fsys.refresh(bsys, true);
            }

            boolean found = fsys.get(oldDefName) != null;

            if(!found && resumedFiles == null) {
               missing.add(oldDefName);
               continue;
            }

            updateMVDef(def, oorg, norg);
            defName = def.getName();

            // the interrupted run may have renamed the data already and not removed the old file
            if(!found && fsys.get(defName) == null) {
               missing.add(oldDefName);
               continue;
            }

            mv.setDef(def);
            mv.save(MVStorage.getFile(def.getName()), storeId, false);

            if(found) {
               fsys.rename(oldDefName, oorgId, defName, norgId);
            }
         }
         catch(IOException e) {
            throw new RuntimeException(e);
         }
         finally {
            cluster.unlockKey("mv.fs.update");
         }
      }

      if(!missing.isEmpty()) {
         throw new RuntimeException("MV files missing from the distributed file system of " +
                                       "organization " + norgId + ": " + missing);
      }

      if(!copy && idChanged) {
         mvStorage.getStorage(oorgId).deleteBlobStorage();
      }
   }

   private void logLostMVFile(MVStorage mvStorage, String file, String newFile, String oorgId,
                              String storeId, IOException e)
   {
      if(newFile != null && mvStorage.getStorage(storeId).exists(newFile)) {
         LOG.warn("The materialized view file {} of organization {} is gone, the copy in the " +
                  "new organization is kept", file, oorgId, e);
      }
      else {
         LOG.error("The materialized view file {} of organization {} is gone and there is no " +
                   "copy of it in the new organization, the view must be generated again",
                   file, oorgId, e);
      }
   }

   private void updateMVDef(MVDef mvDef, Organization oorg, Organization norg) {
      if(mvDef == null) {
         return;
      }

      boolean idChanged = !Tool.equals(oorg.getId(), norg.getId());

      if(idChanged) {
         String mvName = mvDef.getMVName();
         mvName = mvName.substring(0, mvName.lastIndexOf("_") + 1) + norg.getId();
         mvDef.setMVName(mvName);
      }

      String vsId = mvDef.getVsId();
      vsId = AssetEntry.createAssetEntry(vsId).cloneAssetEntry(norg).toIdentifier(true);
      mvDef.setVsId(vsId);
      String wsId = mvDef.getWsId();
      String nwsId = null;

      if(wsId != null) {
         nwsId = AssetEntry.createAssetEntry(wsId).cloneAssetEntry(norg).toIdentifier(true);
         mvDef.setWsId(nwsId);
      }

      List<String> parentVsIds = mvDef.getParentVsIds();

      if(parentVsIds != null && !parentVsIds.isEmpty()) {
         List<String> newParentVsIds = new ArrayList<>();

         for(String parentVsId : parentVsIds) {
            String nParentVsId = AssetEntry.createAssetEntry(parentVsId)
               .cloneAssetEntry(norg).toIdentifier(true);
            newParentVsIds.add(nParentVsId);
         }

         mvDef.setParentVsIds(newParentVsIds);
      }

      Identity[] users = mvDef.getUsers();

      if(idChanged && users != null && users.length > 0) {
         for(Identity user : users) {
            DefaultIdentity identity = (DefaultIdentity) user;
            identity.setOrganization(norg.getId());
         }
      }

      MVMetaData metaData = mvDef.getMetaData();

      if(metaData != null) {
         String metaWsId = metaData.getWsId();

         if(metaWsId != null) {
            String nMetaWsId = AssetEntry.createAssetEntry(metaWsId).cloneAssetEntry(norg)
               .toIdentifier(true);
            metaData.setWsId(nMetaWsId);
            metaData.updatePlan(metaWsId, nMetaWsId);
         }

         String[] registeredSheets = metaData.getRegisteredSheets();

         for(String registeredSheet : registeredSheets) {
            String newSheetId = AssetEntry.createAssetEntry(registeredSheet)
               .cloneAssetEntry(norg).toIdentifier(true);

            if(!Tool.equals(registeredSheet, newSheetId)) {
               metaData.renameRegistered(registeredSheet, newSheetId);
            }
         }
      }

      MVDef.MVContainer container = mvDef.getContainer();

      if(container == null || container.ws == null) {
         return;
      }

      updateMVWorksheet(container.ws, norg);
   }

   private void updateMVWorksheet(Worksheet worksheet, Organization norg) {
      WorksheetWrapper worksheetWrapper = (WorksheetWrapper) worksheet;
      Worksheet inner = worksheetWrapper.getWorksheet();

      if(inner == null) {
         return;
      }

      AssetEntry[] outerDependents = inner.getOuterDependencies();
      inner.removeOuterDependencies();

      Arrays.stream(outerDependents)
         .map(entry -> entry.cloneAssetEntry(norg))
         .forEach(entry -> inner.addOuterDependency(entry));
   }

   /**
    * Add property change listener.
    */
   public void addPropertyChangeListener(PropertyChangeListener listener) {
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();

      try {
         for(WeakReference<PropertyChangeListener> ref : listeners) {
            PropertyChangeListener obj = ref.get();

            if(listener.equals(obj)) {
               return;
            }
         }

         WeakReference<PropertyChangeListener> ref = new WeakReference<>(listener);
         listeners.add(ref);
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   /**
    * Remove property change listener.
    */
   public void removePropertyChangeListener(PropertyChangeListener listener) {
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();

      try {
         for(int i = listeners.size() - 1; i >= 0; i--) {
            WeakReference<PropertyChangeListener> ref = listeners.get(i);
            PropertyChangeListener obj = ref.get();

            if(listener.equals(obj)) {
               listeners.remove(i);
               return;
            }
         }
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   /**
    * Fire property change event.
    */
   public void fireEvent(String src, String name, Object oval, Object nval) {
      fireEvent(src, name, oval, nval, OrganizationManager.getInstance().getCurrentOrgID());
   }

   public void fireEvent(String src, String name, Object oval, Object nval, String orgId) {
      try {
         cluster.sendMessage(
            new MVChangedMessage(Util.getOrgEventSourceID(src, orgId), name, oval, nval));
      }
      catch(Exception e) {
         LOG.warn("Failed to send MV changed message", e);
      }
   }

   private void handleEvent(String src, String name, Object oval, Object nval) {
      Vector<WeakReference<PropertyChangeListener>> listenersClone = new Vector<>(this.listeners);
      PropertyChangeEvent evt = new PropertyChangeEvent(src, name, oval, nval);

      for(int i = listenersClone.size() - 1; i >= 0; i--) {
         WeakReference<PropertyChangeListener> ref = listenersClone.get(i);
         PropertyChangeListener listener = ref.get();

         if(listener == null) {
            listenersClone.remove(i);
            continue;
         }

         try {
            listener.propertyChange(evt);
         }
         catch(Exception ex) {
            LOG.warn("Failed to process property change event for property " + name +
               ", old=" + oval + ", new=" + nval, ex);
         }
      }
   }

   /**
    * Refresh mvs.
    */
   public void refresh() {
   }

   public MVDef getShareMV(MVDef mv) {
      return getShareMV(mv, true);
   }

   public MVDef getShareMV(MVDef mv, boolean recordVS) {
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();

      try {
         MVDef[] arr = list(false);

         for(MVDef mv0 : arr) {
            if(mv0.isSharedBy(mv)) {
               if(recordVS && mv0.getMetaData() != null && mv.getMetaData() != null) {
                  mv0.shareMV(mv);
               }

               return mv0;
            }
         }

         return null;
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   public MVDef[] getContainsMVs(MVDef mv) {
      MVDef[] arr = list(false);
      List<MVDef> list = new ArrayList<>();

      for(MVDef mv0 : arr) {
         if(mv.isSharedBy(mv0)) {
            list.add(mv0);
         }
      }

      return list.toArray(new MVDef[0]);
   }

   public MVDef[] checkShareBySelf(MVDef[] mvs) {
      return checkShareBySelf(mvs, true);
   }

   public MVDef[] checkShareBySelf(MVDef[] mvs, boolean recordVS) {
      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();
      List<MVDef> mvs0 = new ArrayList<>();

      try {
         for(int i = 0; i < mvs.length; i++) {
            boolean contains = false;

            for(int j = i + 1; j < mvs.length; j++) {
               contains = mvs[j].isSharedBy(mvs[i]);

               if(contains) {
                  if(recordVS && mvs[j].getMetaData() != null &&
                     mvs[i].getMetaData() != null)
                  {
                     mvs[j].shareMV(mvs[i]);
                  }

                  mvs0.add(mvs[j]);
               }
            }

            if(!contains && !mvs0.contains(mvs[i])) {
               mvs0.add(mvs[i]);
            }
         }

         return mvs0.toArray(new MVDef[0]);
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   /**
    * Set the default cycle.
    */
   public void setDefaultCycle(String dcycle) {
      this.dcycle = dcycle;
   }

   /**
    * Get the default cycle.
    */
   public String getDefaultCycle() {
      return dcycle;
   }

   /**
    * Fill MVDef with more data.
    */
   public void fill(MVDef def) {
      if(def == null) {
         return;
      }

      String orgId = OrganizationManager.getInstance().getCurrentOrgID();
      getOrgLock(orgId).writeLock().lock();

      try {
         String name = def.getName();

         // def2 will be gc-ed when exit
         MVDef def2 = mvs.get(name);

         if(def2 != null) {
            def.copyContainer(def2);
         }
         else {
            LOG.warn("Materialized view {} not found", name);
         }
      }
      finally {
         getOrgLock(orgId).writeLock().unlock();
      }
   }

   public boolean isMaterialized(String id, boolean ws) {
      return isMaterialized(id, ws, null);
   }

   public boolean isMaterialized(String id, boolean ws, Principal user) {
      MVDef[] defs = list(true, getIsMaterializedFilter(id, ws, user), user);
      return Arrays.stream(defs)
         .anyMatch(def -> def.isSuccess() && def.isUsedBy(id));
   }

   private MVFilter getIsMaterializedFilter(String assetIdentifier, boolean ws, Principal user) {
      return def -> {
         if(def.isWSMV() != ws) {
            return false;
         }

         if(user == null) {
            return true;
         }

         Identity id = user == null ? null : new DefaultIdentity(IdentityID.getIdentityIDFromKey(user.getName()), Identity.USER);
         AssetEntry entry = AssetEntry.createAssetEntry(assetIdentifier);
         String userOrgId = user instanceof XPrincipal ? ((XPrincipal) user).getOrgId() : OrganizationManager.getInstance().getCurrentOrgID();
         Identity systemAdmin = new DefaultIdentity(IdentityID.getIdentityIDFromKey(XPrincipal.SYSTEM), Identity.USER);

         // don't need to show Materialized icon for global shared dashbaord.
         if(SUtil.isDefaultVSGloballyVisible(user) &&
            !Tool.equals(userOrgId, entry.getOrgID()) &&
            Tool.equals(entry.getOrgID(), Organization.getDefaultOrganizationID()))
         {
            return false;
         }

         if(def.containsUser(id) || def.containsUser(systemAdmin)) {
            return true;
         }

         // try hitting mv for group
         String[] groups = user == null ? null : XUtil.getUserGroups(user, true);

         for(int i = 0; groups != null && i < groups.length; i++) {
            id = new DefaultIdentity(groups[i], Identity.GROUP);

            if(def.containsUser(id)) {
               return true;
            }
         }

         // try hitting mv for role
         IdentityID[] roles = user == null ? null : XUtil.getUserRoles(user, true);

         for(int i = 0; roles != null && i < roles.length; i++) {
            id = new DefaultIdentity(roles[i], Identity.ROLE);

            if(def.containsUser(id)) {
               return true;
            }
         }

         return false;
      };
   }

   public void initMVDefMap() {
      mvs.initLastModified();
   }

   /**
    * MVFilter filters one MV.
    */
   public interface MVFilter {
      boolean accept(MVDef def);
   }

   private static final MVCreator NULL_CREATOR = new MVCreator() {
      @Override
      public void cancel() {
         // no-op
      }

      @Override
      public boolean create() {
         return true;
      }

      @Override
      public void removeMessageListener() {
         // no-op
      }
   };

   private ReentrantReadWriteLock getOrgLock(String orgId) {
      orgId = orgId == null ? "" : orgId;

      return lockMap.computeIfAbsent(orgId, k -> new ReentrantReadWriteLock());
   }

   private static final Logger LOG = LoggerFactory.getLogger(MVManager.class);
   // the MVs whose skip (bug #82941) has been logged at info
   private static final Set<String> INEXACT_MV_LOGGED = ConcurrentHashMap.newKeySet();
   private static final long VPM_CHECK_TIMEOUT = 300000L;
   private static final int VPM_CHECK_MAX = 10000;
   private static final int BUILD_PLAN_MAX = 1000;
   private static final Map<String, VPMCheck> VPM_CHECKS = Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, true) {
         @Override
         protected boolean removeEldestEntry(Map.Entry<String, VPMCheck> eldest) {
            return size() > VPM_CHECK_MAX;
         }
      });
   private static final Map<String, BuildPlan> BUILD_PLANS = Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, true) {
         @Override
         protected boolean removeEldestEntry(Map.Entry<String, BuildPlan> eldest) {
            return size() > BUILD_PLAN_MAX;
         }
      });
   private static final Map<String, Boolean> BUILD_PLAN_FAILURES = Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, true) {
         @Override
         protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > BUILD_PLAN_MAX;
         }
      });
   private static final AtomicLong VPM_GENERATION = new AtomicLong();
   private static final PropertyChangeListener VPM_CHECK_CLEANER = evt -> clearVPMChecks();
   private static DataSourceRegistry vpmRegistry;

   private final Cluster cluster;
   private final MVDefMap mvs = new MVDefMap();
   private final Map<Object, MVCreator> pending = new ConcurrentHashMap<>();
   private final Vector<WeakReference<PropertyChangeListener>> listeners = new Vector<>();
   private final ConcurrentHashMap<String, ReentrantReadWriteLock> lockMap = new ConcurrentHashMap<>();
   private long lastCleanup;
   private String dcycle;
}
