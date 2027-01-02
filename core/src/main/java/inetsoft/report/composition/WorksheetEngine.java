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
package inetsoft.report.composition;

import inetsoft.analytic.composition.SheetLibraryEngine;
import inetsoft.report.composition.execution.BoundTableHelper;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.security.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import inetsoft.web.ServiceProxyContext;
import jakarta.annotation.PreDestroy;
import org.apache.commons.lang3.StringUtils;
import org.apache.ignite.cache.affinity.AffinityKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.rmi.RemoteException;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/**
 * The default worksheet service implementation, implements all the methods
 * of <tt>WorksheetService</tt> to provide common functions. If necessary,
 * we may chain sub <tt>WorksheetService</tt>s to serve advanced purposes.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public abstract class WorksheetEngine extends SheetLibraryEngine implements WorksheetService, SheetDirectAccessor {
   /**
    * Constructor.
    * throws RemoteException
    */
   public WorksheetEngine(AssetRepository engine, Cluster cluster) throws RemoteException {
      this.cluster = cluster;
      cluster.registerSpringProxyPartitionedCache(CACHE_NAME);
      cluster.registerSpringProxyPartitionedCache(RuntimeSheetCache.ACCESS_TIME_MAP_NAME);
      cluster.getCache(RuntimeSheetCache.ACCESS_TIME_MAP_NAME);
      amap = new RuntimeSheetCache(cluster, CACHE_NAME);
      emap = new ConcurrentHashMap<>();
      executionMap = new ExecutionMap();
      renameInfoMap = new HashMap<>();
      nextId = cluster.getLong(NEXT_ID_NAME);
      debouncer = new DefaultDebouncer<>(false);

      singlePreviewEnabled = "true".equals(SreeEnv.getProperty("single.preview.enabled"));
      setAssetRepository(engine);
      affinityExecutor = Executors.newFixedThreadPool(
         Runtime.getRuntime().availableProcessors(),
         r -> new GroupedThread(r, "WorksheetEngine"));
      lockLookup = new SheetLockLookup(cluster, CACHE_NAME);

      // register the recycle sweep and the max sheet count (Bug #81350, removed by #3763)
      setServer(true);
   }

   /**
    * Unregister the recycle sweep when the engine bean is destroyed. TimedQueue is JVM-static
    * and would otherwise keep a task that references this engine and its closed cache.
    */
   @PreDestroy
   private void removeRecycleTask() {
      TimedQueue.remove(recycleTask);
   }

   /**
    * Get the asset repository.
    * @return the associated asset repository.
    */
   @Override
   public AssetRepository getAssetRepository() {
      return engine;
   }

   /**
    * Set the asset repository.
    * @param engine the specified asset repository.
    */
   @Override
   public void setAssetRepository(AssetRepository engine) {
      this.engine = engine;
   }

   public void putRuntimeSheet(String id, RuntimeSheet rs) {
      try {
         amap.putSheet(id, rs).get(10, TimeUnit.SECONDS);
      }
      catch(Exception e) {
         LOG.warn("Failed to persist sheet {} to distributed cache", id, e);
      }
   }

   /**
    * Get thread definitions of executing event according the id.
    */
   @Override
   public Vector<?> getExecutingThreads(String id) {
      Vector<?> threads = emap == null ? null : emap.get(id);
      return threads != null ? threads : new Vector<>();
   }

   /**
    * Check if the specified entry is duplicated.
    * @param engine the specified engine.
    * @param entry the specified entry.
    * @return <tt>true</tt> if duplicated, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isDuplicatedEntry(AssetRepository engine, AssetEntry entry)
      throws Exception
   {
      return AssetUtil.isDuplicatedEntry(engine, entry);
   }

   /**
    * Localize the specified asset entry.
    */
   @Override
   public String localizeAssetEntry(String path, Principal principal,
                                    boolean isReplet, AssetEntry entry,
                                    boolean isUserScope)
   {
      if(isUserScope) {
         path = Tool.MY_DASHBOARD + "/" + path;
      }

      String newPath = AssetUtil.localize(path, principal, entry);
      return isUserScope ?
         newPath.substring(newPath.indexOf('/') + 1) : newPath;
   }

   /**
    * Get the cached propery by providing the specified key.
    */
   @Override
   public Object getCachedProperty(Principal user, String key) {
      // do not cache property
      return null;
   }

   /**
    * Set the cached property by providing the specified key-value pair.
    */
   @Override
   public void setCachedProperty(Principal user, String key, Object val) {
      // do not cache property
   }

   /**
    * Dispose the worksheet service.
    */
   @Override
   public void dispose() {
      try {
         debouncer.close();
      }
      catch(Exception e) {
         LOG.warn("Failed to close debouncer", e);
      }

      affinityExecutor.shutdownNow();
      lockLookup.close();
      engine.dispose();

      try {
         amap.close();
      }
      catch(Exception e) {
         LOG.warn("Failed to close runtime sheet cache", e);
      }
   }

   /**
    * Open a temporary worksheet.
    * @param user the specified user.
    * @param aentry the specified AssetEntry.
    * @return the worksheet id.
    */
   @Override
   public String openTemporaryWorksheet(Principal user, AssetEntry aentry) {
      AssetEntry entry = aentry != null ? aentry :
         getTemporaryAssetEntry(user, AssetEntry.Type.WORKSHEET);
      return OpenTemporaryWorksheetTask.openTemporaryWorksheet(
         this, entry, user, getNextID(entry, user));
   }

   protected void setTemporarySheetId(String id, RuntimeSheet sheet) {
      sheet.setID(id);

      try {
         amap.putSheet(id, sheet).get(20L, TimeUnit.SECONDS);
      }
      catch(Exception e) {
         LOG.error("Failed to create the temporary sheet:{}", id, e);
      }
   }

   /**
    * Open a preview worksheet.
    * @param id the specified worksheet id.
    * @param name the specified table assembly name.
    * @param user the specified user.
    */
   @Override
   public String openPreviewWorksheet(String id, String name, Principal user)
      throws Exception
   {
      RuntimeWorksheet orws = getWorksheet(id, user);

      if(singlePreviewEnabled && orws.getProperty("__preview_target__") != null) {
         throw new RuntimeException("There is already a preview open!");
      }

      AssetEntry entry = orws.getEntry();
      Worksheet ws = orws.getWorksheet();

      String previewID = openPreviewWorksheet(id, ws, entry, name, user);

      if(singlePreviewEnabled) {
         RuntimeWorksheet previewWS = getWorksheet(previewID, user);

         if (previewWS != null) {
            previewWS.setProperty("__preview_source__", id);
         }

         orws.setProperty("__preview_target__", previewID);
      }

      return previewID;
   }

   /**
    * Create a preview worksheet.
    */
   protected String openPreviewWorksheet(String originalId, Worksheet ws, AssetEntry oentry,
                                         String name, Principal user) {
      ws = (Worksheet) ws.clone();
      Assembly[] assemblies = ws.getAssemblies();

      for(Assembly assembly : assemblies) {
         if(assembly.getName().equals(name)) {
            TableAssembly table = (TableAssembly) assembly;
            int count = 30;

            table.setVisible(true);
            table.setPixelOffset(new Point(0, 0));
            table.setRuntime(true);
            table.setIconized(false);
            String pageCountStr =
               SreeEnv.getProperty("asset.preview.pageCount");

            try {
               count = Integer.parseInt(pageCountStr);
            }
            catch(Exception ex) {
               LOG.warn("Invalid value for the maximum preview " +
                     "page count (asset.preview.pageCount): " + pageCountStr, ex);
            }

            Dimension size = table.getPixelSize();
            table.setPixelSize(new Dimension(Math.max(size.width, 5 * AssetUtil.defw), (count + 2) * AssetUtil.defh));
         }
         else {
            ((WSAssembly) assembly).setVisible(false);
            assembly.setPixelOffset(new Point(AssetUtil.defw, AssetUtil.defh));
         }
      }

      ws.layout();

      AssetEntry entry = new AssetEntry(oentry.getScope(), oentry.getType(),
                                        oentry.getPath(), oentry.getUser());
      entry.copyProperties(oentry);
      entry.setProperty("preview", "true");

      if(oentry.getAlias() != null && !oentry.getAlias().isEmpty()) {
         entry.setAlias(oentry.getAlias());
      }

      RuntimeWorksheet rws = new RuntimeWorksheet(entry, ws, user, true);
      rws.setEditable(false);

      String id = getNextPreviewID(originalId, PREVIEW_WORKSHEET);
      rws.setID(id);
      // Preview worksheets are local-only and short-lived; fire-and-forget put() is
      // intentional here — no affinity guarantee is needed for transient preview sessions.
      amap.put(id, rws);
      return id;
   }

   /**
    * Create a runtime sheet.
    * @param entry the specified asset entry.
    * @param sheet the specified sheet.
    * @param user the specified user.
    */
   protected RuntimeSheet createRuntimeSheet(AssetEntry entry,
                                             AbstractSheet sheet,
                                             Principal user)
      throws Exception
   {
      if(entry.isWorksheet()) {
         return new RuntimeWorksheet(entry, (Worksheet) sheet, user, true);
      }

      return null;
   }

   /**
    * Open an exsitent worksheet.
    * @param entry the specified asset entry.
    * @param user the specified user.
    * @return the worksheet id.
    */
   @Override
   public String openWorksheet(AssetEntry entry, Principal user)
      throws Exception
   {
      return OpenWorksheetTask.openWorksheet(this, entry, user, getNextID(entry, user));
   }

   /**
    * Open an existing sheet. If the sheet is already open for the user,
    * return the id of the existing sheet.
    * @param entry the specified asset entry.
    * @param user the specified user.
    * @return the sheet id.
    */
   @SuppressWarnings("UnnecessaryContinue")
   protected final String openSheet(AssetEntry entry, Principal user, String sheetId)
      throws Exception
   {
      boolean permission = !"true".equals(entry.getProperty("isDashboard"));
      entry.setProperty("isDashboard", null); // clear the temp property
      AbstractSheet sheet = engine.getSheet(entry, user, permission,
                                            AssetContent.ALL);

      if(sheet == null) {
         throw new ViewsheetException(Catalog.getCatalog().getString(
            "common.sheetNotFound", entry.toString()));
      }

      // @by larryl, runtime should not be persistent, it's set at runtime.
      // bug1328565116718, it appears the preview view is saved as ws so
      // the primary is marked as runtime and others are hidden, not sure
      // how it got into this state but it should be safe to reset it
      // when opening a new ws
      // @by davyc, clear preview status, don't know why the status wrong,
      // need to reproduce and fix
      // fix bug1341215663394
      entry.setProperty("preview", null);

      String owner = getLockOwner(entry);
      String uname = user == null ? null : user.getName();
      int mode0 = getEntryMode(entry);

      if(isLockWarningNeeded(owner, uname, mode0)) {
         IdentityID ownerIdentity = IdentityID.getIdentityIDFromKey(owner);
         IdentityID userIdentity = IdentityID.getIdentityIDFromKey(uname);
         String ownerName = ownerIdentity.getName() != null ? ownerIdentity.getName() : "";
         String unameName =
            userIdentity != null && userIdentity.getName() != null ? userIdentity.getName() : "";
         Tool.addUserWarning(Catalog.getCatalog().getString("common.worksheetLocked.warning",
                                                            entry.getPath(), ownerName, unameName));
      }

      for(Assembly obj : sheet.getAssemblies()) {
         if(obj instanceof TableAssembly) {
            ((TableAssembly) obj).setRuntime(false);
         }

         if(obj instanceof WSAssembly && (!(obj instanceof BoundTableAssembly) ||
            !"true".equals(((BoundTableAssembly) obj).getProperty(BoundTableHelper.LOGICAL_BOUND_COPY))))
         {
            ((WSAssembly) obj).setVisible(true);
         }

         if(obj instanceof AbstractWSAssembly) {
            ((AbstractWSAssembly) obj).setOldName(obj.getName());

            if(obj instanceof AbstractTableAssembly) {
               DependencyTransformer.initTableColumnOldNames((AbstractTableAssembly) obj, true);
            }
         }
      }

      sheet = (AbstractSheet) sheet.clone();

      String lockedBy = null;
      // try if this is a request to sync a vs with another
      // (from fullscreen or editing)
      boolean sync = "true".equals(entry.getProperty("sync"));

      if(entry.getProperty("drillfrom") == null && sync) {
         for(String id : amap.keySet()) {
            RuntimeSheet rs2 = amap.get(id);

            if(rs2 == null) {
               continue;
            }

            AssetEntry entry2 = rs2.getEntry();
            Principal user2 = rs2.getUser();

            // ignore temporary sheet
            if(entry2.getScope() == AssetRepository.TEMPORARY_SCOPE) {
               continue;
            }

            if(entry2.getProperty("drillfrom") != null) {
               continue;
            }

            // ignore preview sheet
            if(id.startsWith(PREVIEW_PREFIX)) {
               continue;
            }

            // same sheet?
            if(entry2.equals(entry)) {
               // opened by self twice?
               if(Tool.equals(user2, user)) {
                  // only share runtime sheet when same mode, and the sheet has
                  // not been modified since
                  if(mode0 == rs2.getMode() &&
                     sheet.getLastModified(true) ==
                        rs2.getSheet().getLastModified(true)) {
                     return id;
                  }
                  else {
                     continue;
                  }
               }
               // opened by others?
               // a silent sheet does not hold the lock, as in findLocalLockHolder
               else if(rs2.isEditable() && rs2.isBeating(RuntimeSheet.LOCK_HEARTBEAT_TIMEOUT)) {
                  if(!rs2.isRuntime()) {
                     // keep the identity key; it is compared with getLockOwner(entry) and
                     // formatted for display where shown (Bug #76998)
                     lockedBy = user2 == null ? null : user2.getName();
                  }

                  continue;
               }
            }
         }
      }

      RuntimeSheet rs = createRuntimeSheet((AssetEntry) entry.clone(), sheet, user);
      SheetBaseline.record(rs, sheet);

      if(lockedBy != null) {
         rs.setEditable(false);
         rs.setLockOwner(lockedBy);

         if(!rs.isRuntime()) {
            List<Exception> exs = WorksheetService.ASSET_EXCEPTIONS.get();

            if(exs != null) {
               exs.add(new ConfirmException(
                          getLockOwnerMessage("common.AssetLockBy", "common.AssetLockBySelf",
                                              lockedBy, user),
                          ConfirmException.WARNING));
            }
         }
      }
      else {
         try {
           engine.checkAssetPermission(user, entry, ResourceAction.WRITE, true);
         }
         catch(Exception ex) {
            rs.setEditable(false);
         }
      }

      rs.setID(sheetId);

      // Use putSheet() and await the future rather than put() so the Ignite distributed
      // cache write completes before this method returns. Under concurrent load, Ignite
      // topology changes can cause an AffinityCallRequestTask to execute on a node that
      // no longer owns the affinity partition for this sheet (the routing decision and
      // the isPrimary check on the receiving node observe different topology versions).
      // When that happens the sheet lands in the wrong node's local map. By awaiting the
      // cache write, we guarantee the entry exists in the distributed cache before the
      // caller receives the sheet ID, so the correct partition-owning node can always
      // find the sheet via the cache on subsequent affinity-routed requests instead of
      // throwing ExpiredSheetException.
      try {
         amap.putSheet(sheetId, rs).get(10, TimeUnit.SECONDS);
      }
      catch(Exception e) {
         LOG.warn("Failed to persist sheet {} to distributed cache", sheetId, e);
      }

      if(LOG.isDebugEnabled()) {
         LOG.debug("Opened runtime sheet {} on {}", sheetId, cluster.getLocalMember());
      }

      return sheetId;
   }

   /**
    * Whether opening a sheet should warn that it is locked by another user. The warning says
    * changes cannot be saved, which only applies to a design mode open; a runtime mode open
    * (viewer, preview, snapshot) never saves the asset, so it is not warned. The save itself
    * is still rejected by {@link #setSheet} while the asset is locked.
    */
   static boolean isLockWarningNeeded(String owner, String uname, int mode) {
      return owner != null && !owner.equals(uname) &&
         mode == RuntimeViewsheet.VIEWSHEET_DESIGN_MODE;
   }

   /**
    * Get the mode the entry is for.
    */
   private int getEntryMode(AssetEntry entry) {
      boolean viewer = "true".equals(entry.getProperty("viewer"));
      boolean preview = "true".equals(entry.getProperty("preview"));
      return (viewer || preview || entry.isVSSnapshot())
         ? RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE
         : RuntimeViewsheet.VIEWSHEET_DESIGN_MODE;
   }

   /**
    * Get the runtime worksheet.
    * @param id the specified worksheet id.
    * @param user the specified user.
    * @return the runtime worksheet if any.
    */
   @Override
   public RuntimeWorksheet getWorksheet(String id, Principal user)
      throws Exception
   {
      return (RuntimeWorksheet) getSheet(id, user, false);
   }

   /**
    * Get the runtime sheet.
    * @param id the specified sheet id.
    * @param user the specified user.
    * @return the runtime sheet if any.
    */
   @Override
   public RuntimeSheet getSheet(String id, Principal user) {
      return getSheet(id, user, false);
   }

   /**
    * Get the runtime sheet.
    * @param id the specified sheet id.
    * @param user the specified user.
    * @param touch <code>true</code> to update the access time and heartbeat.
    * @return the runtime sheet if any.
    */
   /**
    * Whether a principal may act on a runtime sheet owned by a different session.
    *
    * <p>Two cases, both narrow and both opt-in on the principal itself:
    * {@code supportLogin} for a support-staff login, and a delegated session
    * ({@link PrincipalClassifier#isDelegatedSession}) that acts for another session of the same
    * user. A delegated session is only granted after confirming the runtime's owner is the same
    * logical user, so this widens access to another <em>session</em> of that user, never to
    * another user.
    *
    * <p>The delegated case is needed because a delegated-session lookup resolves the sheet
    * without the owner check, but then delegates to composer services that re-resolve through
    * this method with the delegated session's own principal — which can never be
    * {@code equals} to the browser session's.
    */
   private static boolean mayActForOwner(Principal user) {
      return user instanceof SRPrincipal p &&
         (Boolean.TRUE.toString().equals(p.getProperty("supportLogin")) ||
          PrincipalClassifier.get().isDelegatedSession(p));
   }

   /**
    * Whether a principal may act on a runtime sheet owned by a different session, given the
    * owner as well: the cases of {@link #mayActForOwner(Principal)}, plus the case that
    * {@link PrincipalClassifier#mayShareRuntimeWithOwner} recognizes, where the owner and the
    * requester are two credentials of the same logical user (a runtime opened with one
    * credential and referred to by a request authenticated with another). The classifier
    * decides, and the community default never allows it.
    */
   private static boolean mayActForOwner(Principal user, Principal owner) {
      return mayActForOwner(user) ||
         PrincipalClassifier.get().mayShareRuntimeWithOwner(owner, user);
   }

   public final RuntimeSheet getSheet(String id, Principal user, boolean touch) {
      if(!isLocal(id)) {
         LOG.error("Getting sheet from non-owner: {}", id, new Exception("Stack trace"));
      }

      RuntimeSheet rs = amap.get(id);
      Catalog catalog = Catalog.getCatalog();

      if(rs == null) {
         LOG.debug("Worksheet/viewsheet has expired: {}", id, new Exception("Stack trace"));
         throw new ExpiredSheetException(id, user);
      }

      if(rs.getUser() != null && user != null && !rs.matches(user)) {
         if(!mayActForOwner(user, rs.getUser())) {
            throw new InvalidUserException(
               catalog.getString("common.invalidUser", user, rs.getUser()),
               LogLevel.INFO, false, rs.getUser());
         }
      }

      if(user != null && ThreadContext.getContextPrincipal() == null) {
         ThreadContext.setContextPrincipal(user);
      }

      final Principal principal = ThreadContext.getContextPrincipal();

      // debounce and execute in a different thread the call to accessSheet as it
      // serializes the runtime sheet and saves it in the distributed cache
      debouncer.debounce("accessSheet_" + id, 1L, TimeUnit.SECONDS, () -> {
         try {
            ThreadContext.setContextPrincipal(principal);
            accessSheet(id, touch);
         }
         finally {
            ThreadContext.setContextPrincipal(null);
         }
      });

      return rs;
   }

   @Override
   public boolean sheetExists(String id) {
      return amap.containsKey(id);
   }

   /**
    * Direct runtime access for a delegated-session lookup. Bypasses the per-session matches()
    * check. The caller must have already authorized the access via a verified grant.
    * Returns null if the runtimeId is not in this node's cache.
    */
   public RuntimeSheet getSheetDirect(String runtimeId) {
      return amap.get(runtimeId);
   }

   @Override
   public RuntimeSheet getSheetLocal(String runtimeId) {
      return amap.getLocal(runtimeId);
   }

   /**
    * Save the worksheet.
    * @param ws the specified worksheet.
    * @param entry the specified asset entry.
    * @param user the specified user.
    * @param force <tt>true</tt> to set worksheet forcely without
    * checking.
    */
   @Override
   public void setWorksheet(Worksheet ws, AssetEntry entry,
                            Principal user, boolean force, boolean updateDependency)
      throws Exception
   {
      setSheet(ws, entry, user, force, updateDependency);
   }

   /**
    * Save the runtime sheet.
    * @param sheet the specified abstract sheet.
    * @param entry the specified asset entry.
    * @param user the specified user.
    * @param force <tt>true</tt> to set worksheet forcely without
    * @param updateDependency <tt>true</tt> to update dependency or not
    * checking.
    */
   protected final void setSheet(AbstractSheet sheet, AssetEntry entry,
                                 Principal user, boolean force, boolean updateDependency)
      throws Exception
   {
      String owner = getLockOwner(entry);
      String uname = user == null ? null : user.getName();

      if(owner != null && !owner.equals(uname)) {
         IdentityID ownerIdentity = IdentityID.getIdentityIDFromKey(owner);
         IdentityID userIdentity = IdentityID.getIdentityIDFromKey(uname);
         String ownerName = ownerIdentity.getName() != null ? ownerIdentity.getName() : "";
         String unameName =
            userIdentity != null && userIdentity.getName() != null ? userIdentity.getName() : "";
         throw new MessageException(Catalog.getCatalog().getString(
                                       "common.worksheetLocked", entry.getPath(),
                                       ownerName, unameName), LogLevel.WARN, false);
      }

      if(!(sheet instanceof Worksheet)) {
         ((AbstractAssetEngine) engine).setSheet(entry, sheet, user, force, true, updateDependency);
         return;
      }

      // write the snapshot data before the worksheet is stored, so that a failed write
      // fails the save instead of storing the worksheet without its data (bug #77986)
      Worksheet ws = (Worksheet) sheet;
      boolean saved = false;

      try {
         SnapshotEmbeddedTableAssembly.writeDataFilesForSave(ws);
         ((AbstractAssetEngine) engine).setSheet(entry, sheet, user, force, true, updateDependency);
         saved = true;
      }
      finally {
         SnapshotEmbeddedTableAssembly.finishSave(ws, saved, engine, entry);
      }
   }

   /**
    * Get the runtime sheets.
    * @return the runtime sheets.
    */
   @Override
   public RuntimeSheet[] getRuntimeSheets(Principal user) {
      List<RuntimeSheet> list = new ArrayList<>();

      for(String key : amap.keySet()) {
         RuntimeSheet rvs = amap.get(key);

         if(user == null || rvs != null && rvs.matches(user)) {
            list.add(rvs);
         }
      }

      return list.toArray(new RuntimeSheet[0]);
   }

   /**
    * Builds a message naming the lock owner for display. The lock owner is an identity key, so it
    * is shown by name; when it is the viewer's own identity (the same user in another session),
    * the self message is used instead, since the name alone would not tell the sessions apart.
    *
    * @param key       catalog key of the message, taking the owner name as {0}.
    * @param selfKey   catalog key of the message used when the owner is the viewer.
    * @param lockOwner the lock owner's identity key.
    * @param user      the viewer.
    */
   public static String getLockOwnerMessage(String key, String selfKey, String lockOwner,
                                            Principal user)
   {
      IdentityID owner = IdentityID.getIdentityIDFromKey(lockOwner);
      IdentityID viewer = user == null ? null : IdentityID.getIdentityIDFromKey(user.getName());
      Catalog catalog = Catalog.getCatalog();

      return owner.equals(viewer) ?
         catalog.getString(selfKey) : catalog.getString(key, owner.getName());
   }

   /**
    * Get the lock owner: the user of the editable runtime sheet of the entry that was opened
    * first, on any node of the cluster. A sheet without a heartbeat for
    * {@link RuntimeSheet#LOCK_HEARTBEAT_TIMEOUT} is skipped.
    * @param entry the specified asset entry.
    */
   @Override
   public String getLockOwner(AssetEntry entry) {
      // when the save viewsheet action is caused by save home bookmark
      // should check lock also
      boolean includeReadOnly = "true".equals(entry.getProperty("homeBookmarkSaved"));
      entry.setProperty("homeBookmarkSaved", null);

      // the runtime sheet of the other user is owned by a node that has nothing to do with the
      // node of this user, so the sheets of the other nodes have to be checked too (Bug #81431)
      SheetLockHolder holder = SheetLockHolder.earlier(
         findLocalLockHolder(entry, includeReadOnly),
         lockLookup.findRemote(entry, includeReadOnly));

      return holder == null ? null : holder.getUser();
   }

   /**
    * Find the lock holder of an entry among the runtime sheets of this node, the editable sheet
    * of the entry that was opened first and had a heartbeat within
    * {@link RuntimeSheet#LOCK_HEARTBEAT_TIMEOUT}.
    * @param entry           the specified asset entry.
    * @param includeReadOnly <tt>true</tt> to count the sheets that are not editable too.
    * @return the lock holder, or <tt>null</tt> if no sheet of this node holds the lock.
    */
   SheetLockHolder findLocalLockHolder(AssetEntry entry, boolean includeReadOnly) {
      SheetLockHolder holder = null;

      for(String key : amap.keySet()) {
         RuntimeSheet rs = amap.get(key);

         if(rs == null) {
            continue;
         }

         // the sheet of a dead browser or node stays until it is recycled, but must not keep
         // other users from saving for that long (Bug #82355)
         if(Tool.equals(rs.getEntry(), entry) && (rs.isEditable() || includeReadOnly) &&
            rs.isBeating(RuntimeSheet.LOCK_HEARTBEAT_TIMEOUT))
         {
            Principal user = rs.getUser();
            holder = SheetLockHolder.earlier(
               holder, new SheetLockHolder(user == null ? null : user.getName(), key));
         }
      }

      return holder;
   }

   @Override
   public void writeSheet(String id) {
      // Debounce writes to at most once per second per session. Captures state at fire time
      // so the write reflects all mutations that landed in the debounce window.
      debouncer.debounce("writeSheet_" + id, 1L, TimeUnit.SECONDS, () -> {
         RuntimeSheet rs = amap.get(id);

         if(rs != null) {
            CompletableFuture.runAsync(() -> {
               if(amap.containsKey(id)) {
                  amap.put(id, rs);
               }
            }, affinityExecutor)
               .exceptionally(e -> {
                  LOG.error("Failed to write sheet {} to distributed cache", id, e);
                  return null;
               });
         }
      });
   }

   private void accessSheet(String id, boolean touch) {
      RuntimeSheet rs = amap.get(id);

      if(rs == null) {
         return;
      }

      if(!touch) {
         // touch=false: refresh heartbeat in memory only — prevents isTimeout() from
         // evicting an actively-polled session at the 3-minute heartbeat check.
         // access(false) updates heartbeat but not accessed, so no Ignite write is needed.
         rs.access(false);
         return;
      }

      rs.access(true);
      amap.updateAccessTime(id, rs.getLastAccessed());
   }

   public RuntimeWorksheet[] getAllRuntimeWorksheetSheets() {
      return amap.values().stream()
         .filter(sheet -> sheet instanceof RuntimeWorksheet)
         .map(sheet -> (RuntimeWorksheet) sheet)
         .toArray(RuntimeWorksheet[]::new);
   }

   private RuntimeWorksheet getRuntimeWorksheet(String rid) {
      RuntimeSheet runtimeSheet = getRuntimeSheet(rid);

      if(runtimeSheet instanceof RuntimeWorksheet) {
         return (RuntimeWorksheet) runtimeSheet;
      }
      else {
         return null;
      }
   }

   private RuntimeSheet getRuntimeSheet(String rid) {
      return amap.get(rid);
   }

   /**
    * Close a worksheet.
    * @param id the specified worksheet id.
    */
   @Override
   public void closeWorksheet(String id, Principal user) {
      closeSheet(id, user);
   }

   /**
    * Close a sheet.
    * @param id the specified sheet id.
    */
   protected final void closeSheet(String id, Principal user) {
      RuntimeSheet rsheet = amap.get(id);

      if(rsheet != null && user != null &&
         rsheet.getUser() != null && !rsheet.matches(user))
      {
         // Allow closing scheduled viewsheets even if principal doesn't match exactly.
         // Scheduled tasks may have principal context changes during execution.
         boolean isSchedulerSheet = rsheet.getEntry() != null &&
            "true".equals(rsheet.getEntry().getProperty("_scheduler_"));

         if(!isSchedulerSheet && !mayActForOwner(user, rsheet.getUser())) {
            throw new InvalidUserException(Catalog.getCatalog().
               getString("common.invalidUser", user, rsheet.getUser()),
                                           rsheet.getUser());
         }
      }

      if(isValidExecutingObject(id)) {
         executionMap.setCompleted(id);
      }

      debouncer.cancel("writeSheet_" + id);
      amap.remove(id);
      emap.remove(id);
      clearPreviewTarget(rsheet, id);
      renameInfoMap.remove(id);

      if(rsheet != null) {
         rsheet.dispose();
      }
   }

   /**
    * Close sheets according to the specified user.
    * @param user the specified user.
    */
   public void closeSheets(Principal user) {
      List<String> ids = new ArrayList<>();

      for(String key : amap.keySet()) {
         RuntimeSheet rsheet = amap.get(key);

         if(rsheet != null && rsheet.matches(user)) {
            ids.add(key);
         }
      }

      for(String id : ids) {
         closeSheet(id, user);
      }
   }

   /**
    * Get the next sheet id.
    * @param entry the specified entry.
    * @return the next sheet id.
    */
   protected String getNextID(AssetEntry entry, Principal user) {
      return getNextID(entry.getPath());
   }

   /**
    * Get the next sheet id.
    * @param path the specified path.
    * @return the next sheet id.
    */
   protected String getNextID(String path) {
      nextId.compareAndSet(Long.MAX_VALUE, 0L);
      return path + "-" + nextId.getAndIncrement();
   }

   protected String getNextTemporaryID(String originalID) {
      nextId.compareAndSet(Long.MAX_VALUE, 0L);
      return RuntimeSheetCache.getOriginalId(originalID) + "-temp-"  + nextId.getAndIncrement();
   }

   protected String getNextPreviewID(String originalID, String prefix) {
      nextId.compareAndSet(Long.MAX_VALUE, 0L);
      return prefix + RuntimeSheetCache.getOriginalId(originalID) + "-temp-" + nextId.getAndIncrement();
   }

   /**
    * Set the server flag.
    * @param server <tt>true</tt> if server, <tt>false</tt> otherwise.
    */
   @Override
   public void setServer(boolean server) {
      this.server = server;
      this.amap.setApplyMaxCount(server);

      if(server) {
         recycleTask = new RecycleTask(3 * 60000);
         TimedQueue.addSingleton(recycleTask);
      }
      else {
         TimedQueue.remove(RecycleTask.class);
      }
   }

   /**
    * Check if server is turned on.
    * @return <tt>true</tt> if turned on, <tt>false</tt> turned off.
    */
   @Override
   public boolean isServer() {
      return server;
   }

   /**
    * Get the date ranges from root.
    */
   public static List<Assembly> getDateRanges(AssetRepository rep, Principal user) {
      String uname = user == null ? "null" : user.getName();
      List<Assembly> list = dranges.get(uname);

      if(list == null) {
         AssetEntry[] roots = {
            (user != null) ? AssetEntry.createUserRoot(user) : null,
            AssetEntry.createGlobalRoot()
         };

         list = new ArrayList<>();
         Set<AssetEntry> added = new HashSet<>();

         // add all date range assemblies from report, user, global scope
         for(AssetEntry root : roots) {
            if(root == null) {
               continue;
            }

            try {
               AssetEntry[] arr = AssetUtil.getEntries(
                  rep, root, user, AssetEntry.Type.WORKSHEET,
                  AbstractSheet.DATE_RANGE_ASSET, true);

               for(AssetEntry entry : arr) {
                  if(added.contains(entry)) {
                     continue;
                  }

                  Worksheet worksheet = (Worksheet) rep.getSheet(
                     entry, user, false, AssetContent.ALL);
                  added.add(entry);
                  Assembly assembly = worksheet.getPrimaryAssembly();

                  if(assembly instanceof MirrorAssembly) {
                     continue;
                  }

                  boolean contained = false;

                  for(Assembly assembly2 : list) {
                     String name = assembly.getName();

                     if(assembly2.getName().equals(name)) {
                        contained = true;
                        LOG.warn(
                           "Duplicate date range name found: " + name +
                              ", path: " + entry.getDescription(false));
                        break;
                     }
                  }

                  if(!contained) {
                     list.add(assembly);
                  }
               }
            }
            catch(Exception ex) {
               LOG.warn(ex.getMessage(), ex);
            }
         }

         dranges.put(uname, list);
      }

      return list;
   }

   @Override
   public boolean needRenameDep(String rid) {
      List<RenameDependencyInfo> renameDependencyInfos = renameInfoMap.get(rid);
      return renameDependencyInfos != null && !renameDependencyInfos.isEmpty();
   }

   @Override
   public void clearRenameDep(String rid) {
      renameInfoMap.remove(rid);
   }

   @Override
   public void rollbackRenameDep(String rid) {
      List<RenameDependencyInfo> renameDependencyInfos = renameInfoMap.get(rid);

      if(renameDependencyInfos == null) {
         return;
      }

      for(int i = renameDependencyInfos.size() - 1; i >= 0; i--) {
         RenameDependencyInfo info = renameDependencyInfos.get(i);
         RenameDependencyInfo causeRenameDepsInfo = new RenameDependencyInfo();

         AssetObject[] assetObjects = info.getAssetObjects();

         for(AssetObject assetObject : assetObjects) {
            if(!(assetObject instanceof AssetEntry) || !((AssetEntry) assetObject).isWorksheet()) {
               continue;
            }

            List<RenameInfo> infos = info.getRenameInfo(assetObject);
            List<RenameInfo> causeInfos = new ArrayList<>();

            for(int j = infos.size() - 1; j >= 0; j--) {
               RenameInfo renameInfo = infos.get(j);
               causeInfos.addAll(
                  createCauseWSColRenameInfos(renameInfo, (AssetEntry) assetObject, rid));
            }

            List<AssetObject> depAssets =
               DependencyTransformer.getDependencies(((AssetEntry) assetObject).toIdentifier());

            if(depAssets != null) {
               for(AssetObject depAsset : depAssets) {
                  causeRenameDepsInfo.setRenameInfo(depAsset, causeInfos);
               }

               return;
            }
         }

         if(causeRenameDepsInfo.getAssetObjects().length > 0) {
            RenameTransformHandler.getTransformHandler().addTransformTask(causeRenameDepsInfo);
         }
      }
   }

   @Override
   public void fixRenameDepEntry(String rid, AssetObject newEntry) {
      List<RenameDependencyInfo> renameDependencyInfos = renameInfoMap.get(rid);
      RuntimeSheet runtimeSheet = getRuntimeSheet(rid);

      if(renameDependencyInfos == null || runtimeSheet == null) {
         return;
      }

      AssetObject entry = runtimeSheet.getEntry();
      DependencyTransformer.fixRenameDepEntry(rid, entry, newEntry, renameInfoMap);
   }

   @Override
   public void flushRuntimeSheet(String rid) {
      amap.flush(rid);
   }

   private List<RenameInfo> createCauseWSColRenameInfos(RenameInfo renameInfo, AssetEntry entry ,
                                                        String rid)
   {
      RuntimeWorksheet runtimeWorksheet = getRuntimeWorksheet(rid);

      if(runtimeWorksheet == null || !renameInfo.isColumn()) {
         return new ArrayList<>();
      }

      Worksheet ws = runtimeWorksheet.getWorksheet();
      Assembly[] assemblies = ws.getAssemblies();
      List<RenameInfo> causeInfos = new ArrayList<>();

      for(Assembly assembly : assemblies) {
         if(!(assembly instanceof AbstractTableAssembly)) {
            continue;
         }

         createCauseWSColRenameInfosByTable(renameInfo, entry, (AbstractTableAssembly) assembly,
            causeInfos);
      }

      return causeInfos;
   }

   private void createCauseWSColRenameInfosByTable(RenameInfo renameInfo, AssetEntry entry,
                                                   AbstractTableAssembly tableAssembly,
                                                   List<RenameInfo> causeInfos)
   {
      String assemblyName = tableAssembly.getName();
      ColumnSelection cols = tableAssembly.getColumnSelection(false);

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         DataRef ref = cols.getAttribute(i);

         if(ref instanceof ColumnRef col) {
            if(!StringUtils.isEmpty(col.getAlias())) {
               continue;
            }

            String oldName = renameInfo.getOldName();
            String newName = renameInfo.getNewName();

            if(renameInfo.isLogicalModel()) {
               oldName = oldName.substring(oldName.indexOf(".") + 1);
               newName = newName.substring(newName.indexOf(".") + 1);
            }

            if(!Objects.equals(col.getOldName(), oldName)) {
               continue;
            }

            causeInfos.add(new RenameInfo(newName, oldName,
               RenameInfo.ASSET | RenameInfo.COLUMN,
               entry.toIdentifier(), assemblyName));
         }
      }
   }

   @Override
   public void renameDep(String rid) {
      List<RenameDependencyInfo> renameDependencyInfos = renameInfoMap.get(rid);

      if(renameDependencyInfos != null) {
         applyRenames(renameDependencyInfos);
         renameInfoMap.remove(rid);
      }
   }

   @Override
   public boolean applyDataSourceRenames(String rid) {
      List<RenameDependencyInfo> pending = renameInfoMap.get(rid);

      if(pending == null) {
         return false;
      }

      List<RenameDependencyInfo> dataSourceRenames = new ArrayList<>();

      for(RenameDependencyInfo dinfo : pending) {
         RenameDependencyInfo filtered = new RenameDependencyInfo();

         for(AssetObject asset : dinfo.getAssetObjects()) {
            List<RenameInfo> infos = dinfo.getRenameInfo(asset).stream()
               .filter(WorksheetEngine::isDataSourceRename)
               .toList();

            if(!infos.isEmpty()) {
               filtered.setRenameInfo(asset, new ArrayList<>(infos));
            }
         }

         if(filtered.getAssetObjects().length > 0) {
            dataSourceRenames.add(filtered);
         }
      }

      if(dataSourceRenames.isEmpty()) {
         return false;
      }

      applyRenames(dataSourceRenames);
      return true;
   }

   @Override
   public String getPendingDataSourceName(String rid, String dataSource, Assembly assembly) {
      String name = dataSource;

      for(RenameDependencyInfo dinfo : renameInfoMap.getOrDefault(rid, List.of())) {
         for(AssetObject asset : dinfo.getAssetObjects()) {
            for(RenameInfo info : dinfo.getRenameInfo(asset)) {
               // the rename of a logical model's source doesn't change the source in a SQL query
               if(isDataSourceRename(info) &&
                  !(info.isLogicalModel() && assembly instanceof SQLBoundTableAssembly) &&
                  name.equals(removeCubePrefix(info.getOldName())))
               {
                  name = removeCubePrefix(info.getNewName());
               }
            }
         }
      }

      return name;
   }

   // the rename of a cube data source names it with this prefix
   private static String removeCubePrefix(String name) {
      return name != null && name.startsWith(Assembly.CUBE_VS) ?
         name.substring(Assembly.CUBE_VS.length()) : name;
   }

   private static boolean isDataSourceRename(RenameInfo info) {
      return info.isDataSource() || info.isDataSourceFolder();
   }

   /**
    * Rewrites the stored copies of the assets named by pending renames and records their
    * dependencies again.
    */
   private void applyRenames(List<RenameDependencyInfo> renameDependencyInfos) {
      Set<AssetEntry> renamed = new LinkedHashSet<>();
      long start = System.currentTimeMillis();

      for(RenameDependencyInfo dinfo : renameDependencyInfos) {
         dinfo.setRecursive(false);

         // 1. Should not add task, we only rename dependency for current vs, only one case. And
         // we should refresh viewsheet after rename dependency. So we must do the refresh
         // after rename dependency.
         // 2. The place should only fix current vs, there is no need to update dependency key.
         // For the key is updated when the rename action. The rename action will call update
         // all dependency(no opened) to update and update key. The only action there should do
         // is to update current vs data.
         dinfo.setUpdateStorage(false);

         if(dinfo.getAssetObjects() != null && dinfo.getAssetObjects().length > 0 &&
            dinfo.getAssetObjects()[0] instanceof AssetEntry)
         {
            RenameTransformHandler.getTransformHandler().addTransformTask(dinfo, true);

            for(AssetObject asset : dinfo.getAssetObjects()) {
               if(asset instanceof AssetEntry assetEntry) {
                  renamed.add(assetEntry);
               }
            }
         }
      }

      // the transform task waits this long for a rewrite before leaving it in the background
      if(!renamed.isEmpty() && System.currentTimeMillis() - start >= 50_000L) {
         LOG.warn("The rename of {} may still be running, its dependency records may be " +
                     "incomplete until it is saved again", renamed);
      }

      renamed.forEach(this::recordDependencies);
   }

   /**
    * Records the dependencies of a stored sheet after its references were renamed. A save that
    * precedes the rename writes the old names, whose records can't be added because the old
    * source no longer exists, and the rewrite itself doesn't touch the records.
    */
   private void recordDependencies(AssetEntry entry) {
      if(!(entry.isWorksheet() || entry.isViewsheet()) ||
         entry.getScope() == AssetRepository.TEMPORARY_SCOPE)
      {
         return;
      }

      try {
         AssetRepository repository = getAssetRepository();
         repository.clearCache(entry);
         AbstractSheet sheet =
            repository.getSheet(entry, null, false, AssetContent.ALL, false);
         DependencyHandler.getInstance().updateSheetDependencies(sheet, null, entry);
      }
      catch(Exception e) {
         LOG.warn("Failed to record the dependencies of {} after a rename", entry, e);
      }
   }

   public void updateRenameInfos(Object rid, AssetObject assetEntry,
                                    List<RenameInfo> renameInfos)
   {
      DependencyTransformer.updateRenameInfos(rid, assetEntry, renameInfos, renameInfoMap);
   }

   /**
    * Thread definition in emap.
    */
   public static class ThreadDef {
      public void setStartTime(long time) {
         this.time = time;
      }

      public long getStartTime() {
         return time;
      }

      public void setThread(Thread thread) {
         this.thread = thread;
      }

      public Thread getThread() {
         return thread;
      }

      private long time;
      private Thread thread;
   }

   /**
    * Recycle thread.
    */
   private class RecycleTask extends TimedQueue.TimedRunnable {
      public RecycleTask(long time) {
         super(time);
      }

      @Override
      public boolean isRecurring() {
         return true;
      }

      /**
       * Run process.
       */
      @Override
      public void run() {
         try {
            List<String> keys = new ArrayList<>(amap.keySet());

            for(String id : keys) {
               RuntimeSheet rs = amap.get(id);
               boolean timedout;
               boolean scheduler = rs != null && rs.getEntry() != null &&
                  "true".equals(rs.getEntry().getProperty("_scheduler_"));

               timedout = rs == null ||
                  (rs.isTimeout() && !emap.containsKey(id) && !scheduler);

               if(timedout) {
                  if(isValidExecutingObject(id)) {
                     executionMap.setCompleted(id);
                  }

                  debouncer.cancel("writeSheet_" + id);
                  amap.remove(id);
                  emap.remove(id);
                  clearPreviewTarget(rs, id);
               }

               if(timedout && rs != null) {
                  rs.dispose();
                  onSheetExpired(id, rs);
               }
            }
         }
         catch(Exception ex) {
            LOG.error("An error occurred while cleaning up worksheets", ex);
         }
      }
   }

   /**
    * Called when a runtime sheet is removed by the timeout recycler.
    * Subclasses may override to perform additional cleanup (e.g. deleting temporary
    * repository assets created for the session).
    *
    * @param id the runtime sheet identifier.
    * @param rs the timed-out {@link RuntimeSheet}.
    */
   protected void onSheetExpired(String id, RuntimeSheet rs) {
   }

   private void clearPreviewTarget(RuntimeSheet runtimeSheet, String id) {
      if(singlePreviewEnabled && runtimeSheet != null && id != null && id.startsWith(PREVIEW_WORKSHEET))
      {
         String sourceWorksheetID = (String) runtimeSheet.getProperty("__preview_source__");

         if(sourceWorksheetID != null) {
            RuntimeSheet sourceWorksheet = amap.get(sourceWorksheetID);

            if(sourceWorksheet != null) {
               sourceWorksheet.setProperty("__preview_target__", null);
            }
         }
      }
   }

   /**
    * Get the viewsheet data changed timestamp.
    * @param entry - the viewsheet entry.
    */
   @Override
   public long getDataChangedTime(AssetEntry entry) {
      return 0;
   }

   /**
    * Get the worksheet service.
    */
   public static WorksheetService getWorksheetService() {
      return ConfigurationContext.getContext().getSpringBean(WorksheetService.class);
   }

   /**
    * Get the data paths named by every currently open runtime worksheet/viewsheet session,
    * cluster-wide. Used by the orphaned permanent snapshot file cleanup (bug #78035) as a
    * "referenced by a live session" signal, additive to its stored-content scan.
    *
    * <p>Deliberately narrower than exposing the backing {@link RuntimeSheetCache} itself: that
    * cache is a live, mutable {@code Map<String, RuntimeSheet>} view of every open session
    * cluster-wide, and handing it out widens what any caller reachable from a
    * {@code WorksheetEngine}/{@code ViewsheetService} reference can do (e.g. evict another
    * user's open session) well beyond what this cleanup, or anything else today, actually needs.
    */
   public Set<String> getOpenWorksheetDataPaths() {
      return amap.getOpenWorksheetDataPaths();
   }

   /**
    * Print the current status.
    */
   public void print() {
      System.err.println("---WorksheetEngine: " + this);
      print0();
   }

   /**
    * Print the current status internally.
    */
   protected void print0() {
      System.err.println("--amap size: " + amap.size() + "<>" + amap);
   }

   /**
    * apply runtime condition to the specified worksheet.
    */
   @Override
   public void applyRuntimeCondition(String vid, RuntimeWorksheet rws) {
      // do nothing
   }

   /**
    * Check the id is a valid executing object which will be add to the
    * execution map. Only the viewsheet id will be count.
    */
   protected boolean isValidExecutingObject(String id) {
      return false;
   }

   @Override
   public boolean isLocal(String id) {
      return amap.isLocal(id);
   }

   @Override
   public <T> T affinityCall(String rid, AffinityCallable<T> job) {
      AffinityKey<String> key = amap.getAffinityKey(rid);

      if(amap.isLocal(key)) {
         try {
            return job.call();
         }
         catch(RuntimeException re) {
            throw re;
         }
         catch(Exception e) {
            throw new RuntimeException(e);
         }
      }
      else {
         return cluster.affinityCall(CACHE_NAME, key, job);
      }
   }

   @Override
   public <T> Future<T> affinityCallAsync(String rid, AffinityCallable<T> job) {
      AffinityKey<String> key = amap.getAffinityKey(rid);

      if(amap.isLocal(key)) {
         return CompletableFuture.supplyAsync(() -> {
            try {
               return job.call();
            } catch (RuntimeException ex) {
               throw ex;
            } catch (Exception ex) {
               throw new RuntimeException(ex);
            }
         }, affinityExecutor);
      }
      else {
         return cluster.affinityCallAsync(CACHE_NAME, key, job);
      }
   }

   /**
    * Exception key.
    */
   public static final class ExceptionKey {
      public ExceptionKey(Throwable ex, String id) {
        this.ex = ex;
        this.id = id;
        this.ts = System.currentTimeMillis();
      }

      public int hashCode() {
         return getExceptionString().hashCode();
      }

      public boolean equals(Object obj) {
         if(!(obj instanceof ExceptionKey key2)) {
            return false;
         }

         return key2.getExceptionString().equals(getExceptionString()) &&
            Tool.equals(key2.id, id);
      }

      public boolean isTimeout() {
         return System.currentTimeMillis() - ts > 10000;
      }

      public String toString() {
         return getExceptionString() + "@" + id;
      }

      private String getExceptionString() {
         if(exString == null) {
            exString = ex.toString();
         }

         return exString;
      }

      private final Throwable ex;
      private final String id;
      private final long ts;
      private String exString; // cached string
   }

   private static class ViewsheetException extends MessageException {
      /**
       * Constructor.
       */
      public ViewsheetException(String message) {
         super(message, LogLevel.WARN, false);
      }
   }

   private static final class OpenWorksheetTask implements AffinityCallable<OpenSheetResult> {
      public OpenWorksheetTask(AssetEntry entry, Principal user, String id) {
         this.entry = entry;
         this.user = user;
         this.id = id;
      }

      @Override
      public OpenSheetResult call() throws Exception {
         WorksheetEngine engine = (WorksheetEngine) WorksheetEngine.getWorksheetService();
         proxyContext.preprocess();

         try {
            // postprocess() clears the user messages (e.g. the asset locked warning) of this
            // thread, and an affinity call returns only the value of the task, so return the
            // messages with the id for the request node to show
            return OpenSheetResult.collect(engine.openSheet(entry, user, id));
         }
         finally {
            proxyContext.postprocess();
         }
      }

      public static String openWorksheet(WorksheetEngine engine, AssetEntry entry, Principal user,
                                         String id) throws Exception
      {
         if(engine.isLocal(id)) {
            return engine.openSheet(entry, user, id);
         }
         else {
            OpenWorksheetTask task = new OpenWorksheetTask(entry, user, id);
            return engine.affinityCall(id, task).applyMessages();
         }
      }

      private final AssetEntry entry;
      private final Principal user;
      private final String id;
      private final ServiceProxyContext proxyContext = new ServiceProxyContext(false);
   }

   private static final class OpenTemporaryWorksheetTask implements AffinityCallable<String> {
      public OpenTemporaryWorksheetTask(AssetEntry entry, Principal user, String id) {
         this.entry = entry;
         this.user = user;
         this.id = id;
      }

      @Override
      public String call() {
         WorksheetEngine engine = (WorksheetEngine) WorksheetEngine.getWorksheetService();
         proxyContext.preprocess();

         try {
            return doOpenTemporaryWorksheet(engine, entry, user, id);
         }
         finally {
            proxyContext.postprocess();
         }
      }

      public static String openTemporaryWorksheet(WorksheetEngine engine, AssetEntry entry,
                                                  Principal user, String id)
      {
         if(engine.isLocal(id)) {
            return doOpenTemporaryWorksheet(engine, entry, user, id);
         }
         else {
            OpenTemporaryWorksheetTask task = new OpenTemporaryWorksheetTask(entry, user, id);
            return engine.affinityCall(id, task);
         }
      }

      private static String doOpenTemporaryWorksheet(WorksheetEngine engine, AssetEntry entry,
                                                     Principal user, String id)
      {
         Worksheet ws = new Worksheet();
         RuntimeWorksheet rws = new RuntimeWorksheet(entry, ws, user, true);
         rws.setEditable(false);
         engine.setTemporarySheetId(id, rws);
         return id;
      }

      private final AssetEntry entry;
      private final Principal user;
      private final String id;
      private final ServiceProxyContext proxyContext = new ServiceProxyContext(false);
   }

   public static final String INVALID_VIEWSHEET =
      "Viewsheet not exist, please check the name.";

   // cached global scope and user scope date ranges: user name->date ranges
   private static final DataCache<String, List<Assembly>> dranges =
      new DataCache<>(50, 1000 * 60 * 60);
   public static final WeakHashMap<Object, ExceptionKey> exceptionMap = new WeakHashMap<>();

   protected AssetRepository engine; // asset repository
   protected final Cluster cluster;
   protected final RuntimeSheetCache amap; // runtime asset map
   protected final Map<String,Vector<ThreadDef>> emap; // id -> event threads
   protected ExecutionMap executionMap; // the executing viewsheet
   protected int counter; // counter
   private final DistributedLong nextId;
   private final Debouncer<String> debouncer;
   private final ExecutorService affinityExecutor;
   private final SheetLockLookup lockLookup;

   private final boolean singlePreviewEnabled;
   private boolean server = false; // server flag
   private RecycleTask recycleTask;
   private final Map<Object, List<RenameDependencyInfo>> renameInfoMap;
   private static final Logger LOG = LoggerFactory.getLogger(WorksheetEngine.class);
   private static final String NEXT_ID_NAME = "inetsoft.report.composition.WorksheetEngine.nextId";
   public static final String CACHE_NAME = "inetsoft.report.composition.WorksheetEngine.cache";
}
