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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.AnalyticAssistant;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssemblyInfo;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.VSBookmark.DefaultBookmark;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.*;
import inetsoft.util.audit.AuditRecordUtils;
import inetsoft.util.audit.BookmarkRecord;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSBookmarkService;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;


import java.awt.Dimension;
import java.awt.event.ActionListener;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * RuntimeViewsheet represents a runtime viewsheet, contains the viewsheet and
 * other runtime information.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class RuntimeViewsheet extends RuntimeSheet {
   /**
    * Viewsheet design mode.
    */
   public static final int VIEWSHEET_DESIGN_MODE = Viewsheet.SHEET_DESIGN_MODE;
   /**
    * Viewsheet runtime mode.
    */
   public static final int VIEWSHEET_RUNTIME_MODE = Viewsheet.SHEET_RUNTIME_MODE;

   // true if setEntry() applied the default bookmark to the viewsheet
   private transient boolean defaultBookmarkApplied;

   /**
    * Create a runtime viewsheet for a viewsheet.
    */
   public RuntimeViewsheet() {
      super();
   }

   /**
    * Create a runtime viewsheet for a viewsheet.
    * @param entry the viewsheet repository entry.
    * @param vs viewsheet definition.
    * @param user the user who opens this viewsheet.
    * @param rep the specified asset repository.
    * @param bookmarksMap the specified viewsheet bookmark.
    * @param reset <tt>true</tt> to reset the viewsheet sandbox.
    */
   public RuntimeViewsheet(AssetEntry entry, Viewsheet vs, Principal user,
                           AssetRepository rep, WorksheetService engine,
                           Map<String, VSBookmark> bookmarksMap, boolean reset)
   {
      this();
      this.entry = entry;
      this.user = user;
      this.rep = rep;
      this.viewer = "true".equals(entry.getProperty("viewer"));
      this.preview = "true".equals(entry.getProperty("preview"));
      this.mode = viewer || preview || entry.isVSSnapshot() ?
         VIEWSHEET_RUNTIME_MODE : VIEWSHEET_DESIGN_MODE;
      // only design time is editable
      setEditable(mode == VIEWSHEET_DESIGN_MODE);
      this.bookmarksMap = bookmarksMap;

      if(this.bookmarksMap == null) {
         this.bookmarksMap = new HashMap<>();
      }

      Viewsheet ovs = this.vs;
      this.vs = vs;
      // Bug #84063: a runtime sheet is changed in place by interactions (a drill replaces the
      // chart's date field), so the opened state must be a snapshot taken before any of them;
      // an alias of the live viewsheet would follow every change. Design mode never reads it.
      // clone() returns null if it fails; keep the live viewsheet then, as before, rather than
      // leave originalVs null for saveState and the Home bookmark.
      Viewsheet snapshot = isRuntime() ? vs.clone() : null;
      this.originalVs = snapshot == null ? vs : snapshot;
      resetViewsheet(this.vs, ovs);

      this.dateCreated = System.currentTimeMillis();

      // Get the user environment property if annotations should be shown and set it on
      // the viewsheet so the assemblies can check it without having access to the
      // current user
      final boolean showAnnotation =
         "true".equals(UserEnv.getProperty(user, "annotation", "true"));
      this.vs.setAnnotationsVisible(showAnnotation && mode == VIEWSHEET_RUNTIME_MODE);

      // the flag is not bookmark state: the snapshot Home starts from must carry it too
      if(originalVs != this.vs) {
         originalVs.setAnnotationsVisible(this.vs.getAnnotationsVisible());
      }

      // maintain the inital viewsheet state
      if(isRuntime()) {
         ibookmark = new VSBookmark();
         ibookmark.addBookmark(VSBookmark.INITIAL_STATE, vs,
            VSBookmarkInfo.PRIVATE, false, true);
      }

      setEntry(entry);

      // use user defined default bookmark, unless setEntry() just applied it to this viewsheet
      // (applying the same bookmark states twice only parses them twice)
      if(isRuntime() && !defaultBookmarkApplied) {
         refresh();
      }

      this.engine = engine;
      initViewsheet(this.vs, true);
      this.box = new ViewsheetSandbox(this.vs, mode, user, reset, entry);
      this.box.setOpenedBookmark(getOpenedBookmark()); // set in the call to refresh()
      this.box.getAssetQuerySandbox().setMVProcessor(new MVProcessorImpl(this));
      // the cloned viewsheet is for undo/redo, and we should share the cloned
      // viewsheet in cached query and undo/redo
      addCheckpoint(this.vs.prepareCheckpoint());
   }

   RuntimeViewsheet(RuntimeViewsheetState state, ObjectMapper mapper) {
      super(state, mapper);
      bindingID = state.getBindingId();

      // Load originalVs first (it's the base for delta decoding)
      if(state.getOriginalVs() != null) {
         originalVs = loadXml(new Viewsheet(), state.getOriginalVs());
      }

      // Track vsXml for decoding point deltas later
      String vsXmlForDeltas = null;

      // Load vs: either directly, from delta, or use originalVs
      if(state.getVs() != null) {
         // Direct storage (backward compatibility or fallback)
         vsXmlForDeltas = state.getVs();
         vs = loadXml(new Viewsheet(), vsXmlForDeltas);
         vs.setMaxMode(state.isMaxMode());
      }
      else if(state.getVsDelta() != null && state.getOriginalVs() != null) {
         // VCDIFF delta decoding: decode vs using originalVs as dictionary
         byte[] originalBytes = state.getOriginalVs().getBytes(StandardCharsets.UTF_8);

         try {
            byte[] vsBytes = applyVcdiffDelta(originalBytes, state.getVsDelta());
            vsXmlForDeltas = new String(vsBytes, StandardCharsets.UTF_8);
            vs = loadXml(new Viewsheet(), vsXmlForDeltas);
            vs.setMaxMode(state.isMaxMode());
         }
         catch(IOException e) {
            LOG.error("Failed to apply VCDIFF delta for vs, cloning originalVs", e);
            vs = (Viewsheet) originalVs.clone();
            vs.setMaxMode(state.isMaxMode());
            // Use originalVs XML since vs is a clone of it
            vsXmlForDeltas = state.getOriginalVs();
         }
      }
      else if(originalVs != null) {
         // vs was identical to originalVs, clone it
         vs = (Viewsheet) originalVs.clone();
         vs.setMaxMode(state.isMaxMode());
         // vs equals originalVs, so use originalVs XML for delta decoding
         vsXmlForDeltas = state.getOriginalVs();
      }

      if(state.getVars() != null) {
         vars = loadJson(VariableTable.class, state.getVars(), mapper);
      }

      if(state.getHashImage() != null) {
         imageHashService = loadXml(new ImageHashService(), state.getHashImage());
      }

      viewer = state.isViewer();
      preview = state.isPreview();
      needRefresh = state.isNeedsRefresh();
      mode = state.getMode();

      // Bug #85409: an embed keeps what the host page decided, every other runtime of a Follow
      // dashboard shows its user's appearance as of now, not the one it was saved with. Before the
      // initial state and the sandbox are made from the sheets.
      embed = state.getEmbedTheme() != null;
      embedTheme = VizModernizeUtil.markForTheme(state.getEmbedTheme());

      // only a runtime that an interactive open stamped is stamped again (an export, a schedule or
      // a mail open is a viewer runtime too), in the user's own organization
      followMark = VizModernizeUtil.markForTheme(state.getFollowMark());

      if(!embed && followMark != null && user != null && FollowPortal.isFollow(vs)) {
         stampFollow(FollowPortal.effectiveMarkOfUser(user));
      }

      rep = AnalyticAssistant.getAnalyticAssistant().getAnalyticRepository().unwrap(AssetRepository.class);

      //need to recover worksheet before setting box
      vs.repopulateWorksheet(rep, user);

      if(state.getBoxRid() != null) {
         box = new ViewsheetSandbox(vs, mode, getUser(), false, entry, state.getBoxRid());
      }
      else {
         box = new ViewsheetSandbox(vs, mode, getUser(), false, entry);
      }

      // Restore the saved viewsheet variables (e.g. URL parameters applied by
      // CoreLifecycleService during open) into the newly-built sandbox. The new
      // ViewsheetSandbox/AssetQuerySandbox pair above starts with an empty variable
      // table; there is no constructor overload that takes one, so copy the restored
      // values onto it here, before the sandbox is used to build the view. (Bug #78233)
      if(vars != null) {
         try {
            box.getVariableTable().addAll(vars);
         }
         catch(Exception e) {
            LOG.warn("Failed to restore viewsheet variables after failover", e);
         }
      }

      box.setOriginalID(state.getOriginalId());
      execSessionID = state.getExecSessionId();
      touchts = state.getTouchts();
      tipviews = state.getTipviews();
      popcomponents = state.getPopcomponents();

      // bookmarksMap is loaded lazily from repository on demand via getUserBookmark()
      // which calls getVSBookmark(principalKey) -> rep.getVSBookmark() when key is missing
      bookmarksMap = new HashMap<>();

      // Recreate ibookmark from originalVs (the initial viewsheet state)
      if(originalVs != null && isRuntime()) {
         ibookmark = new VSBookmark();
         ibookmark.addBookmark(VSBookmark.INITIAL_STATE, originalVs,
            VSBookmarkInfo.PRIVATE, false, true);
      }

      if(state.getOpenedBookmark() != null) {
         openedBookmark = loadXml(new VSBookmarkInfo(), state.getOpenedBookmark());
      }

      lastReset = state.getLastReset();
      dateCreated = state.getDateCreated();
      engine = WorksheetEngine.getWorksheetService();
      notHitMVs = new HashSet<>();

      if(state.getRvsLayout() != null) {
         rvsLayout = loadXml(new ViewsheetLayout(), state.getRvsLayout());
      }

      if(state.getLayoutPoints() != null) {
         layoutPoints = new ArrayList<>();

         for(String xml : state.getLayoutPoints()) {
            layoutPoints.add(loadLayout(xml));
         }
      }

      layoutPointLock = new ReentrantLock();
      layoutPoint = state.getLayoutPoint();
      wizardViewsheet = state.isWizardViewsheet();

      if(state.getEmbedAssemblyInfo() != null) {
         for(EmbedAssemblyInfo info : loadEmbedAssemblyInfoList(state.getEmbedAssemblyInfo(), mapper)) {
            if(info.getAssemblyName() != null) {
               embedAssemblyInfos.put(info.getAssemblyName(), info);
            }
         }
      }

      // Decode undo/redo checkpoints from VCDIFF deltas
      decodePointDeltas(state.getPointDeltas(), vsXmlForDeltas, xml -> loadXml(new Viewsheet(), xml));

      boolean isUpdate = state.isUpdate();
      // setEntry() and resetRuntime() below replace it with what is stored now
      VSBookmarkInfo savedBookmark = openedBookmark;

      setEntry(entry, isUpdate);

      if(state.getTemporaryInfo() != null) {
         temporaryInfo = loadXml(new VSTemporaryInfo(), state.getTemporaryInfo());

         if(temporaryInfo.getTempChart() != null) {
            temporaryInfo.getTempChart().setViewsheet(vs);
         }
      }

      // load base worksheet and create asset query sandbox
      resetRuntime(true);
      keepHomeBaseline(savedBookmark);

      // Re-apply scale if it was previously applied before the state was saved.
      // The scaledPosition/scaledSize on assemblies are not persisted to XML,
      // so we need to re-apply them from the saved scale properties.
      // This is done after resetRuntime to ensure any resets are done first.
      reapplyScaleFromState();
   }

   /**
    * The (Home) state of a restored runtime is still the one the session had before, so keep the
    * time it had too. Otherwise a save of (Home) by another session is not detected (#85814).
    *
    * @param saved the opened bookmark of the saved runtime state.
    */
   private void keepHomeBaseline(VSBookmarkInfo saved) {
      VSBookmarkInfo current = getOpenedBookmark();

      if(saved != null && current != null && saved.getLastModified() > 0 &&
         VSBookmark.HOME_BOOKMARK.equals(saved.getName()) &&
         saved.getName().equals(current.getName()) &&
         Objects.equals(saved.getOwner(), current.getOwner()))
      {
         setOpenedBookmark(saved);
      }
   }

   /**
    * Rebuild the runtime item list (values, labels, formats) of the list inputs, which a saved
    * state and a checkpoint do not contain. The same execution fills the list on a normal
    * reset. It runs queries, so it is called outside the runtime sheet cache lock.
    */
   @Override
   void refillListInputs() {
      final ViewsheetSandbox box = this.box;

      if(vs == null || box == null) {
         return;
      }

      box.lockWrite();

      try {
         for(Assembly assembly : vs.getAssemblies(true)) {
            if(assembly instanceof ListInputVSAssembly) {
               try {
                  box.executeView(assembly.getAbsoluteName(), true);
               }
               catch(Exception e) {
                  LOG.warn("Failed to restore the list of {}", assembly.getAbsoluteName(), e);
               }
            }
         }
      }
      finally {
         box.unlockWrite();
      }
   }

   /**
    * Re-apply scale to screen from saved state properties.
    */
   private void reapplyScaleFromState() {
      Object appliedScale = getProperty("viewsheet.appliedScale");
      Object scaleRatioObj = getProperty("viewsheet.scaleRatio");

      if(appliedScale instanceof Dimension && scaleRatioObj instanceof Point2D.Double &&
         vs != null && vs.getViewsheetInfo() != null && vs.getViewsheetInfo().isScaleToScreen() &&
         box != null)
      {
         Dimension size = (Dimension) appliedScale;
         Point2D.Double scaleRatio = (Point2D.Double) scaleRatioObj;

         if(size.width > 0 && size.height > 0 && scaleRatio.x > 0 && scaleRatio.y > 0) {
            try {
               VSEventUtil.applyScale(vs, scaleRatio, false, null, size.width, size.height, box);
            }
            catch(Exception e) {
               LOG.error("Failed to re-apply scale after restoration", e);
            }
         }
      }
   }

   /**
    * Update bookmark.
    */
   public void updateVSBookmark() {
      updateVSBookmark(false);
   }

   /**
    * Update bookmark.
    */
   public void updateVSBookmark(boolean updateHome) {
      if(this.user == null) {
         return;
      }

      // guests and security-off users (principal anonymous~;~org) intentionally take the named-user path
      // open a viewsheet?
      if((entry.getScope() == AssetRepository.GLOBAL_SCOPE ||
          entry.getScope() == AssetRepository.USER_SCOPE) &&
         entry.getType() == AssetEntry.Type.VIEWSHEET && isRuntime())
      {
         if(entry.getScope() != AssetRepository.USER_SCOPE) {
            bookmarksMap.clear();
         }

         if(rep instanceof AbstractAssetEngine) {
            AbstractAssetEngine abstractAssetEngine = (AbstractAssetEngine) rep;
            abstractAssetEngine.clearCache(entry);
         }

         IdentityID pId = user == null ? null : IdentityID.getIdentityIDFromKey(getUserName());
         VSBookmark bookmark = getVSBookmark(getUserName());
         List<VSBookmarkInfo> visibleBookmarks = getUserVisibleBookmarks(pId);

         if(bookmark != null && !containsHomeBookmark(visibleBookmarks) && updateHome) {
            bookmark.addHomeBookmark(vs, true);
         }
         // fix Bug #24338, should update the home bookmark when preview the viewsheet.
         else if(updateHome) {
            try {
               updateBookmark(VSBookmark.HOME_BOOKMARK, pId, 0);
            }
            catch(Exception ex) {
               LOG.warn("Failed to update home bookmark", ex);
            }
         }
      }
      else if(entry.getScope() == AssetRepository.TEMPORARY_SCOPE &&
         entry.getType() == AssetEntry.Type.VIEWSHEET && isPreview())
      {
         IdentityID pId = IdentityID.getIdentityIDFromKey(this.user.getName());
         VSBookmark bookmark = new VSBookmark();
         bookmark.setUser(pId);
         bookmark.addHomeBookmark(vs, isRuntime());
         bookmarksMap.put(getUserName(), bookmark);
      }
   }

   /**
    * Get VSBookmark for principalKey.
    */
   private VSBookmark getVSBookmark(String principalKey) {
      VSBookmark bookmark = null;

      try {
         bookmark = rep.getVSBookmark(entry, new XPrincipal(IdentityID.getIdentityIDFromKey(principalKey)));
         bookmarksMap.put(principalKey, bookmark);
      }
      catch(Exception ex) {
         LOG.warn("Failed to get bookmark", ex);
      }

      return bookmark;
   }

   /**
    * Reload the bookmark from the storage so that it contains the most recent data
    * @param owner bookmark owner
    */
   public void reloadVSBookmark(IdentityID owner) {
      getVSBookmark(owner.convertToKey());
   }

   /**
    * Set the asset entry.
    * @param entry the specified asset entry.
    */
   @Override
   public void setEntry(AssetEntry entry) {
      setEntry(entry, false);
   }

   public void setEntry(AssetEntry entry, boolean isUpdate) {
      super.setEntry(entry);
      updateVSBookmark(isRuntime());

      // go to the default bookmark state for runtime only
      if(!isUpdate && isRuntime() && vs != null && user != null) {
         Viewsheet ovs = vs;
         vs = gotoDefaultBookmark(vs);
         resetViewsheet(vs, ovs);
         defaultBookmarkApplied = true;
      }

      // set runtime
      if(vs != null) {
         vs.setRuntimeEntry(entry);
      }
   }

   /**
    * Set the Execution Session ID for the RuntimeViewsheet.
    * @param eSessionID the specified sheet id.
    */
   public void setExecSessionID(String eSessionID) {
      execSessionID = eSessionID;
   }

   /**
    * Set the sheet id.
    * @param id the specified sheet id.
    */
   @Override
   public void setID(String id) {
      super.setID(id);

      // when create sheet, will goto the user defined bookmark, but in this
      // time, the sheet id is not set yet, the when set id, lock the user
      // defined bookmar
      if(isViewer()) {
         lockDefaultBookmark();
      }
   }

   /**
    * Goto the user defined bookmark.
    */
   private Viewsheet gotoDefaultBookmark(Viewsheet vs) {
      VSBookmark bookmark = getUserBookmark(user);
      DefaultBookmark defBookmark = bookmark == null ? null :
         bookmark.getDefaultBookmark();
      boolean userDefined = false;

      if(defBookmark != null && isViewer() && SecurityEngine.getSecurity().isSecurityEnabled()) {
         try {
            VSBookmark cbookmark = getDefaultContainer(defBookmark);

            if(cbookmark == null) {
               // the default bookmark had been removed
               setDefaultBookmark(null);
            }
            else if(isDefaultBookmarkVisible(defBookmark, cbookmark)) {
               vs = VSUtil.vsGotoBookmark(vs, cbookmark, defBookmark.getName(), rep, null);
               userDefined = true;
               VSBookmarkInfo dInfo = cbookmark.getBookmarkInfo(defBookmark.getName());
               setOpenedBookmark(dInfo);
            }
            else {
               // Bug #80642: the owner no longer shares the bookmark with this user. Open the
               // home state instead, but keep the stored default because the owner may share
               // the bookmark again (or the user may rejoin the owner's group).
               LOG.debug("Default bookmark {} of user {} is not visible to {}, ignored",
                         defBookmark.getName(), defBookmark.getOwner(), getUserName());
            }
         }
         catch(Exception ex) {
            LOG.error("Failed to open the default bookmark", ex);
         }
      }

      if(!userDefined) {
         if(ibookmark != null) {
            vs = ibookmark.getBookmark(VSBookmark.INITIAL_STATE, vs);
         }

         if(bookmark != null) {
            vs = bookmark.getHomeBookmark(vs);
            VSBookmarkInfo hInfo = bookmark.getBookmarkInfo(VSBookmark.HOME_BOOKMARK);

            if(hInfo == null) {
               //The owner of (Home) bookmark is admin
               bookmark = getUserBookmark(new IdentityID("admin", OrganizationManager.getInstance().getCurrentOrgID()));

               if(bookmark != null) {
                  vs = bookmark.getHomeBookmark(vs);
                  hInfo = bookmark.getBookmarkInfo(VSBookmark.HOME_BOOKMARK);
               }
            }

            setOpenedBookmark(hInfo);
         }
      }

      return vs;
   }

   /**
    * Get the viewsheet bookmark.
    * @return the viewsheet bookmark.
    */
   public Map<String, VSBookmark> getVSBookmark() {
      return bookmarksMap;
   }

   /**
    * Get the corresponding repository.
    */
   public AssetRepository getAssetRepository() {
      return rep;
   }

   @Override
   public int addCheckpoint(AbstractSheet sheet) {
      ((Viewsheet) sheet).prepareCheckpoint();
      return super.addCheckpoint(sheet);
   }

   /**
    * Get the asset query sandbox.
    * @return the asset query sandbox.
    */
   public Optional<ViewsheetSandbox> getViewsheetSandbox() {
      ViewsheetSandbox view = exportView.get();
      return Optional.ofNullable(view == null ? box : view);
   }

   /**
    * Reset the runtime states. This is called if the definition of the
    * viewsheet or worksheet may have changed from external event so the
    * states can be reinitialized to be in sync.
    */
   public void resetRuntime() {
      resetRuntime(false);
   }

   public void resetRuntime(boolean applyHomeBookmark) {
      final ViewsheetSandbox box = this.box;
      final Viewsheet vs = this.vs;

      if(vs != null && box != null) {
         box.lockWrite();

         try {
            vs.update(getAssetRepository(), null, getUser());
            box.resetRuntime();

            VSBookmarkInfo openedBookmark = getOpenedBookmark();

            if(openedBookmark != null &&
               !VSBookmark.HOME_BOOKMARK.equals(openedBookmark.getName()) &&
               !VSBookmark.INITIAL_STATE.equals(openedBookmark.getName()) &&
               containsEmbeddedVs(vs))
            {
               try {
                  gotoBookmark(openedBookmark.getName(), openedBookmark.getOwner(), null);
               }
               catch(Exception e) {
                  LOG.warn("Failed to go to bookmark after reset", e);
               }
            }
            else if(applyHomeBookmark && openedBookmark != null &&
               VSBookmark.HOME_BOOKMARK.equals(openedBookmark.getName()))
            {
               gotoDefaultBookmark(vs);
            }

            initViewsheet(vs, true);
            lastReset = System.currentTimeMillis();
         }
         finally {
            box.unlockWrite();
         }
      }
   }

   /**
    * Reload the base worksheets that were rewritten in storage, see
    * {@link ViewsheetSandbox#reloadBaseWorksheets}.
    *
    * @param affected tests whether a viewsheet's base worksheet was rewritten.
    */
   public void reloadBaseWorksheets(Predicate<Viewsheet> affected) throws Exception {
      ViewsheetSandbox box = this.box;
      Viewsheet vs = this.vs;
      Viewsheet originalVs = this.originalVs;

      // don't wait for the lock of a viewsheet that doesn't use a rewritten worksheet
      if(box != null && (anySheet(vs, affected) || anySheet(originalVs, affected))) {
         box.reloadBaseWorksheets(getAssetRepository(), affected, originalVs);
      }
   }

   private static boolean anySheet(Viewsheet sheet, Predicate<Viewsheet> test) {
      return sheet != null && (test.test(sheet) || Arrays.stream(sheet.getAssemblies())
         .anyMatch(a -> a instanceof Viewsheet child && anySheet(child, test)));
   }

   /**
    * Check if the viewsheet contains embedded viewsheet.
    * @param viewsheet
    * @return
    */
   private boolean containsEmbeddedVs(Viewsheet viewsheet) {
      if(viewsheet == null) {
         return false;
      }

      for(Assembly assembly : viewsheet.getAssemblies()) {
         if(assembly instanceof Viewsheet) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the timestamp of the last reset. This runtime is update to date as of
    * that time.
    */
   public long getLastReset() {
      return lastReset;
   }

   /**
    * Refresh the runtime viewsheet to go back to the initialize state.
    */
   public void refresh() {
      gotoDefaultBookmark(vs);
   }

   /**
    * Get the contained sheet.
    * @return the contained sheet.
    */
   @Override
   public AbstractSheet getSheet() {
      return getViewsheet();
   }

   /**
    * Get the viewsheet definition.
    */
   public Viewsheet getViewsheet() {
      ViewsheetSandbox view = exportView.get();
      return view == null ? vs : view.getViewsheet();
   }

   @Override
   public boolean isTimeout() {
      if(vs != null && vs.getViewsheetInfo() != null &&
         vs.getViewsheetInfo().isUpdateEnabled() &&
         "true".equals(SreeEnv.getProperty("wallboarding.enabled")))
      {
         return false;
      }

      return super.isTimeout();
   }

   @Override
   protected long getMaxIdleTime0() {
      if(mode == VIEWSHEET_DESIGN_MODE) {
         return super.getMaxIdleTime0() * 10;
      }

      return super.getMaxIdleTime0();
   }

   /**
    * Set the viewsheet object.
    * @param vs the specified viewsheet object.
    */
   public void setViewsheet(Viewsheet vs) {
      replaceViewsheet(vs, false);
   }

   /**
    * @param vs         the new viewsheet, or null to put back the one that an export's copy
    *                   replaced, if there still is one.
    * @param exportCopy true if vs is an export's copy of the current viewsheet.
    */
   private void replaceViewsheet(Viewsheet vs, boolean exportCopy) {
      if(isDisposed() || box == null) {
         return;
      }

      Viewsheet ovs;
      // the sheet being replaced is the user's own, not an export's copy of it
      synchronized(sheetLock) {
         vs = vs == null ? exportOriginal : vs;

         if(vs == null) {
            return;
         }

         ovs = this.vs;
         this.vs = vs;
         exportOriginal = exportCopy ? ovs : null;
      }

      vs.setRuntimeEntry(entry);
      resetViewsheet(this.vs, ovs);

      // Feature #85352: a sheet rebuilt from the original (bookmark, Home) lost the host's theme
      // stamp; apply it again. Marked assemblies only, idempotent, runtime copy only.
      VizMark theme = embedTheme;

      if(theme != null && !exportCopy) {
         VizModernizeUtil.applyMarkToMarked(vs, theme);
      }

      // Bug #85409: and the appearance an interactive open stamped, so that an undo or a redo to a
      // checkpoint of the other appearance shows the current one
      VizMark follow = followMark;

      if(follow != null && !embed && (viewer || preview) && !exportCopy) {
         FollowPortal.stamp(vs, follow);
      }

      //if worksheet entry exists but worksheet is unpopulated, reset runtime to repopulate
      if(vs.getBaseEntry() != null && vs.getBaseWorksheet() == null) {
         resetRuntime();
      }

      box.setViewsheet(this.vs, true);
      // vs changed, ignore the previous failed mv attempts and try again
      entry.resetMVOptions();
   }

   /**
    * The lock that serializes the exports and emails of a runtime viewsheet, which replace its
    * viewsheet, or the one of its sandbox, by a copy until they are done (#85033). Take it before
    * the monitor of the runtime viewsheet and before the sandbox lock, never while holding one of
    * them: a refresh holds the sandbox lock and waits for the monitor, so an export that held the
    * monitor instead of this lock would wait for the refresh forever.
    */
   public static Object getExportLock(RuntimeViewsheet rvs) {
      // a subclass proxy that never ran the constructor has no lock of its own
      return rvs.exportLock == null ? rvs : rvs.exportLock;
   }

   /**
    * Make an export's copy the viewsheet of this runtime until {@link #hideExportCopy()}. The
    * viewsheet it replaces is remembered, so that bookmarks, checkpoints and the saved state are
    * still made from that one, without waiting for the export. Call it under the export lock.
    */
   public void showExportCopy(Viewsheet copy) {
      replaceViewsheet(copy, true);
   }

   /**
    * Put back the viewsheet that {@link #showExportCopy(Viewsheet)} replaced, unless another one,
    * such as a bookmark's, was set in the meantime.
    */
   public void hideExportCopy() {
      replaceViewsheet(null, false);
   }

   /**
    * Run a task that sees a private viewsheet and sandbox instead of the ones of this runtime. Only
    * this thread does, and only until the task ends.
    */
   public void runWithExportView(ViewsheetSandbox view, Callable<Void> task) throws Exception {
      ViewsheetSandbox previous = exportView.get();
      exportView.set(view);

      try {
         task.call();
      }
      finally {
         if(previous == null) {
            exportView.remove();
         }
         else {
            exportView.set(previous);
         }
      }
   }

   /**
    * Get the viewsheet of this runtime, never the copy that an export shows. This doesn't wait for
    * the export, as a refresh gets here under the sandbox lock that the export may need.
    */
   private Viewsheet getOriginalSheet() {
      synchronized(sheetLock) {
         return exportOriginal == null ? vs : exportOriginal;
      }
   }

   /**
    * Check if the specified assmebly is a tip view.
    */
   public boolean isTipView(String fullname) {
      if(vs == null) { // disposed
         return false;
      }

      if(tipviews.containsKey(fullname)) {
         return true;
      }

      Assembly assembly = vs.getAssembly(fullname);

      if(assembly instanceof ContainerVSAssembly) {
         String[] names = ((ContainerVSAssembly) assembly).getAssemblies();

         if(names != null) {
            for(String name : names) {
               assembly = ((VSAssembly) assembly).getViewsheet().getAssembly(name);

               if(assembly != null && isTipView(assembly.getAbsoluteName())) {
                  return true;
               }
            }
         }
      }
      else {
         ContainerVSAssembly containerVSAssembly = getContainerVSAssembly(fullname);

         if(containerVSAssembly != null && tipviews.containsKey(containerVSAssembly.getName())) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if the specified assmebly is a pop component.
    */
   public boolean isPopComponent(String fullname) {
      if(vs == null) { // disposed
         return false;
      }

      if(popcomponents.contains(fullname)) {
         return true;
      }

      ContainerVSAssembly containerVSAssembly = getContainerVSAssembly(fullname);

      if(containerVSAssembly != null &&
         Arrays.stream(containerVSAssembly.getAssemblies()).anyMatch(n -> n.equals(fullname)) &&
         popcomponents.contains(containerVSAssembly.getName()))
      {
         return true;
      }

      Assembly assembly = vs.getAssembly(fullname);

      if(!(assembly instanceof ContainerVSAssembly)) {
         return false;
      }

      String[] names = ((ContainerVSAssembly) assembly).getAssemblies();

      if(names == null || names.length == 0) {
         return false;
      }

      for(String name : names) {
         assembly = ((VSAssembly) assembly).getViewsheet().getAssembly(name);

         if(assembly != null && isPopComponent(assembly.getAbsoluteName())) {
            return true;
         }
      }

      return false;
   }

   private ContainerVSAssembly getContainerVSAssembly(String name) {
      Assembly[] assemblies = vs.getAssemblies();

      for(Assembly assembly : assemblies) {
         if(!assembly.getName().equals(name) && assembly instanceof ContainerVSAssembly) {
            ContainerVSAssembly containerVSAssembly = (ContainerVSAssembly) assembly;
            boolean match = Arrays.stream(containerVSAssembly.getAssemblies()).anyMatch((n) -> n.equals(name));

            if(match) {
               return containerVSAssembly;
            }
         }
      }

      return null;
   }

   /**
    * Apply the saved state of this viewsheet onto the specified viewsheet. Used by (Home) in a
    * design-mode runtime, where no initial-state snapshot exists. Unsaved design edits that
    * have no stored state (e.g. newly added assemblies) are left as they are.
    *
    * @param target the viewsheet (a clone of the live one) to apply the saved state onto.
    */
   private Viewsheet applySavedStateTo(Viewsheet target, String action) throws Exception {
      if(entry == null || entry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         throw new MessageException(
            "Cannot " + action + " (Home): the viewsheet has not been saved yet, so there is no saved " +
            "state to return to. Save the viewsheet first.");
      }

      AbstractSheet stored = rep.getSheet(entry, getUser(), false, AssetContent.ALL);

      if(!(stored instanceof Viewsheet)) {
         throw new MessageException(
            "Cannot " + action + " (Home): the saved viewsheet '" + entry.toView() + "' was not found.");
      }

      VSBookmark initial = new VSBookmark();
      initial.addBookmark(VSBookmark.INITIAL_STATE, (Viewsheet) stored.clone(),
                          VSBookmarkInfo.PRIVATE, false, true);
      return initial.getBookmark(VSBookmark.INITIAL_STATE, target);
   }

   /**
    * Go to bookmark.
    * @param name the specified bookmark name.
    * @return <tt>true</tt> if go to bookmark successfully, <tt>false</tt>
    * otherwise.
    */
   public boolean gotoBookmark(String name, IdentityID user, Principal principal) throws Exception {
      boolean isHome = VSBookmark.HOME_BOOKMARK.equals(name);
      VSBookmark bookmark = null;

      if(bookmarkUpdated(name, user)) {
         bookmark = rep.getVSBookmark(entry, new XPrincipal(user));
         bookmarksMap.put(user.convertToKey(), bookmark);
      }
      else {
         bookmark = getUserBookmark(user);
      }

      Viewsheet processedViewsheet = null;

      // @by davidd bug1370989280980, If goto Home bookmark but it does not
      // exist in the user's bookmarks, then just set to initial state.
      if(isHome && ibookmark != null) {
         processedViewsheet = ibookmark.getBookmark(VSBookmark.INITIAL_STATE, originalVs.clone());
      }
      else if(isHome && !isRuntime()) {
         // A design-mode runtime (Composer) never captures an initial-state snapshot, so (Home)
         // must return to the saved state. (Bug #79947)
         processedViewsheet = applySavedStateTo(getOriginalSheet().clone(), "go to");
      }

      // Process the bookmark that was found
      if(bookmark != null) {
         if(!isHome && !bookmark.containsBookmark(name)) {
            LOG.warn("Bookmark doesn't exist: " + name + " in [" +
                        Arrays.toString(bookmark.getBookmarks()) + "]");
            return false;
         }

         // clear existing locks
         clearLock();
         lockBookmark(name, user);

         if(processedViewsheet == null) {
            processedViewsheet = getOriginalSheet().clone();
         }

         processedViewsheet = VSUtil.vsGotoBookmark(processedViewsheet, bookmark, name, rep, principal);
      }

      // Apply the updated viewsheet
      if(processedViewsheet != null) {
         if(rvsLayout != null) {
            processedViewsheet = rvsLayout.apply(processedViewsheet);
         }
         else {
            // Clear any stale layout state (layoutPosition/layoutSize/layoutVisible) that
            // CalcTableVSAssembly.parseStateContent() may have restored from the bookmark.
            // rvsLayout.apply() normally does this via clearLayoutState() before applying new
            // positions, but when no layout is active that call is skipped entirely, leaving
            // stale (0,0) layout coordinates from a prior layout application in the bookmark.
            processedViewsheet.clearLayoutState();
         }

         VSBookmarkInfo opened = bookmark == null ? null : bookmark.getBookmarkInfo(name);

         // a (Home) that was never saved still needs a time, so that a later save by another
         // session is detected (#85814)
         if(opened == null && isHome) {
            opened = new VSBookmarkInfo(name, VSBookmarkInfo.ALLSHARE, user, false,
                                        System.currentTimeMillis());
         }

         setOpenedBookmark(opened);

         getEntry().setProperty("bookmarkName", name);
         getEntry().setProperty("bookmarkUser", user.convertToKey());

         // Clear input assembly variables from the sandbox variable table before applying
         // the bookmark state. During refresh, applyParameterToInput() reads from this table
         // and would otherwise overwrite bookmark-restored assembly selections with stale
         // values left over from the previous execution cycle. Drill-down navigation does the
         // same clear (CoreLifecycleService) before injecting fresh hyperlink parameters.
         VariableTable sandboxVars = box.getVariableTable();

         if(sandboxVars != null) {
            for(Assembly assembly : processedViewsheet.getAssemblies()) {
               if(assembly instanceof InputVSAssembly inputAssembly) {
                  sandboxVars.remove(assembly.getName());
                  // For assemblies bound to a worksheet variable the variable table stores the
                  // value under the variable name rather than the assembly name. Clear that key
                  // too, otherwise applyParameterToInput() will find the stale variable value
                  // and overwrite the bookmark-restored selection. (Bug #74212)
                  String varKey = inputAssembly.getVariableTableKey();

                  if(varKey != null) {
                     sandboxVars.remove(varKey);
                  }
               }
            }
         }

         setViewsheet(processedViewsheet);
         // the caller may hold the sandbox lock, so don't wait for the monitor (Bug #85228)
         restartCheckpoints(processedViewsheet.prepareCheckpoint());

         return true;
      }

      return false;
   }

   /**
    * Refresh the current opened bookmark.
    */
   public void refreshCurrentBookmark(CommandDispatcher commandDispatcher, boolean confirmed)
      throws Exception
   {
      VSBookmarkInfo cinfo = getOpenedBookmark();

      if(cinfo == null || VSBookmark.HOME_BOOKMARK.equals(cinfo.getName()) && !confirmed) {
         return;
      }

      Assembly[] oldArr = vs.getAssemblies(true, false);
      boolean refreshed = refreshBookmark(cinfo.getName(), cinfo.getOwner(),
                                          cinfo.getLastModified(), confirmed);

      if(refreshed) {
         Assembly[] newArr = vs.getAssemblies(true, false);
         AnnotationVSUtil.removeUselessAssemblies(oldArr, newArr, commandDispatcher);
      }
   }

   /**
    * Refresh the specified bookmark.
    * @param name the specified bookmark name.
    * @param user the specified bookmark owner.
    * @param lastModified only refresh if the bookmark is newer
    */
   public boolean refreshBookmark(String name, IdentityID user, long lastModified)
      throws Exception
   {
      return refreshBookmark(name, user, lastModified, false);
   }

   /**
    * Refresh the specified bookmark.
    * @param name the specified bookmark name.
    * @param user the specified bookmark owner.
    * @param lastModified only refresh if the bookmark is newer
    */
   public boolean refreshBookmark(String name, IdentityID user, long lastModified, boolean confirmed)
         throws Exception
   {
      if(!updateBookmark(name, user, lastModified, confirmed)) {
         return false;
      }

      if(name.equals(VSBookmark.HOME_BOOKMARK)) {
         Viewsheet originalBookmark = getOriginalBookmark(VSBookmark.HOME_BOOKMARK);
         ibookmark = new VSBookmark();
         ibookmark.addBookmark(VSBookmark.INITIAL_STATE, originalBookmark,
                               VSBookmarkInfo.PRIVATE, false, true);
      }

      // goto the refreshed bookmark
      gotoBookmark(name, user, null);

      return true;
   }

   /**
    * Update the specified bookmark.
    * @param name the bookmark name.
    * @param owner the bookmark owner.
    */
   private boolean updateBookmark(String name, IdentityID owner, long lastModified)
      throws Exception
   {
      return updateBookmark(name, owner, lastModified, false);
   }

   /**
    * Update the specified bookmark.
    * @param name the bookmark name.
    * @param owner the bookmark owner.
    */
   private boolean updateBookmark(String name, IdentityID owner, long lastModified, boolean confirmed)
         throws Exception
   {
      VSBookmark nbookmark =
         rep.getVSBookmark(entry, new XPrincipal(owner));

      if(nbookmark == null) {
         return false;
      }

      Object data = nbookmark.getBookmarkData(name);
      VSBookmarkInfo ninfo = nbookmark.getBookmarkInfo(name);

      if(data == null || ninfo == null || ninfo.getLastModified() <= lastModified) {
         return false;
      }

      VSBookmark bm = getUserBookmark(owner);

      if(bm == null) {
         return false;
      }

      bm.setBookmarkData(name, data);
      bm.setBookmarkInfo(name, ninfo);

      if(name.equals(VSBookmark.HOME_BOOKMARK) && confirmed && ibookmark != null) {
         ibookmark.setBookmarkData(VSBookmark.INITIAL_STATE, data);
         ibookmark.setBookmarkInfo(VSBookmark.INITIAL_STATE, ninfo);
      }

      return true;
   }

   /**
    * Check if the specified bookmark exists.
    * @param name the specified bookmark name.
    * @param owner the specified bookmark owner.
    */
   public boolean checkBookmark(String name, IdentityID owner) throws Exception {
      VSBookmark nbookmark =
         rep.getVSBookmark(entry, new XPrincipal(owner));

      if(nbookmark == null) {
         return false;
      }

      if(VSBookmark.HOME_BOOKMARK.equals(name)) {
         return true;
      }

      return nbookmark.containsBookmark(name);
   }

   /**
    * Check if contains a bookmark.
    * @param name the name of the specified bookmark.
    * @return <tt>true</tt> if contains it, <tt>false</tt> otherwise.
    */
   public boolean containsBookmark(String name, IdentityID user) {
      VSBookmark bookmark = getVSBookmark(user.convertToKey());
      return bookmark != null && bookmark.containsBookmark(name);
   }

   /**
    * Get the bookmark.
    * @param name the specified bookmark name.
    * @return the viewsheet applied this bookmark.
    */
   public Viewsheet getBookmark(String name) {
      return user == null ? null : getBookmark(name, IdentityID.getIdentityIDFromKey(getUserName()));
   }

   /**
    * Get the bookmark.
    * @param name the specified bookmark name.
    * @return the viewsheet applied this bookmark.
    */
   public Viewsheet getBookmark(String name, IdentityID user) {
      VSBookmark bookmark = getUserBookmark(user);

      if(bookmark == null) {
         return null;
      }

      return VSUtil.vsGotoBookmark(getOriginalSheet().clone(), bookmark, name, rep, null);
   }

   /**
    * Get a copy of the viewsheet as it was opened, before any interaction. This is the authored
    * state, taken before the default bookmark and the initial state are applied, the same base
    * as the initial bookmark state.
    *
    * @return the authored viewsheet, or null if it is not available.
    */
   public Viewsheet getOriginalViewsheet() {
      return originalVs == null ? null : (Viewsheet) originalVs.clone();
   }

   /**
    * Get the original bookmark, the viewsheet's state is same as bookmark.
    * @param name the specified bookmark name.
    */
   public Viewsheet getOriginalBookmark(String name) {
      return getOriginalBookmark(name, null);
   }

   public Viewsheet getOriginalBookmark(String name, String orgID) {
      // fix bug1433297711278, if is shared bookmark, need to get the original
      // bookmark by name and owner.
      if(!VSBookmark.HOME_BOOKMARK.equals(name) && name.contains("(")) {
         int idx0 = name.lastIndexOf("(");
         int idx1 = name.lastIndexOf(")");

         if(idx1 > idx0) {
            String bname = name.substring(0, idx0);
            IdentityID user = IdentityID.getIdentityIDFromKey(name.substring(idx0 + 1, idx1));

            if(orgID != null) {
               user.setOrgID(orgID);
            }

            VSBookmark shared = getUserBookmark(user);
            return shared == null ? null :
               VSUtil.vsGotoBookmark(getOriginalSheet().clone(), shared, bname, rep, null);
         }
      }

      if(user == null) {
         return null;
      }

      VSBookmark bookmark = getUserBookmark(user);

      if(bookmark == null) {
         return null;
      }

      Viewsheet processedViewsheet = getOriginalSheet().clone();
      // @by stephenwebster, For bug1428907012145, retrieve the proper
      // viewsheet representing the initial state for the home bookmark.
      if(VSBookmark.HOME_BOOKMARK.equals(name) && ibookmark != null) {
         processedViewsheet = ibookmark.getBookmark(VSBookmark.INITIAL_STATE,
                                                    processedViewsheet);
      }
      else if(VSBookmark.HOME_BOOKMARK.equals(name) && !isRuntime()) {
         // A design-mode runtime (Composer) has no initial-state snapshot, so (Home) is the
         // saved state, not the live (possibly unsaved) one. (Bug #79993)
         try {
            processedViewsheet = applySavedStateTo(processedViewsheet, "export");
         }
         catch(MessageException ex) {
            throw ex;
         }
         catch(Exception ex) {
            throw new MessageException("Cannot export (Home): failed to load the saved " +
                                       "viewsheet state: " + ex.getMessage(), ex);
         }
      }

      return VSUtil.vsGotoBookmark(processedViewsheet, bookmark, name, rep, user);
   }

   /**
    * Add the bookmark.
    * @param name the specified bookmark name.
    * @param type the specified bookmark's type.
    */
   public void addBookmark(String name, int type, IdentityID user, boolean readOnly)
      throws Exception
   {
      VSBookmark userBookmark = bookmarksMap.get(user.convertToKey());

      // if current added bookmark is home, we shouldn't add home here.
      if((userBookmark == null ||
         !userBookmark.containsBookmark(VSBookmark.HOME_BOOKMARK))
         && !VSBookmark.HOME_BOOKMARK.equals(name))
      {
         updateVSBookmark();
      }

      String lockKey = VSBookmark.getLockKey(entry.toIdentifier(), user.convertToKey());
      Cluster cluster = Cluster.getInstance();
      cluster.lockKey(lockKey);

      try {
         VSBookmark bookmark = rep.getVSBookmark(entry, new XPrincipal(user), true);

         if(bookmark == null) {
            return;
         }

         if(VSBookmark.HOME_BOOKMARK.equals(name)) {
            ibookmark = new VSBookmark();
            ibookmark.addBookmark(VSBookmark.INITIAL_STATE, vs,
                                  VSBookmarkInfo.PRIVATE, false, true);
         }

         String callerKey = getUserName();

         if(callerKey != null && !user.convertToKey().equals(callerKey) &&
            !VSBookmark.HOME_BOOKMARK.equals(name))
         {
            // Overwriting another user's bookmark: decide from the freshly loaded storage, not
            // from the session cache, which may predate the owner's change (Bug #79737).
            // A bookmark that no longer exists was deleted by its owner and is being re-added,
            // so the values passed in are kept.
            VSBookmarkInfo stored = bookmark.getBookmarkInfo(name);

            if(stored != null) {
               IdentityID caller = IdentityID.getIdentityIDFromKey(callerKey);

               if(!VSBookmarkService.isBookmarkAccessAllowed(
                  caller, user, stored, () -> isSameGroup(user, caller),
                  VSBookmarkService.BookmarkAccess.WRITE))
               {
                  throw new BookmarkNotWritableException(name, user);
               }

               // the sharing type and read-only flag belong to the owner
               type = stored.getType();
               readOnly = stored.isReadOnly();
            }
         }

         bookmark.addBookmark(name, vs, type, readOnly, true);
         // update this RVS with the new bookmark
         bookmarksMap.put(user.convertToKey(), bookmark);
         AssetEntry entry = AssetEntry.createAssetEntry(bookmark.getIdentifier());
         rep.setVSBookmark(entry, bookmark, new XPrincipal(user));
         setOpenedBookmark(bookmark.getBookmarkInfo(name));
         // clear the old bookmark lock first
         clearLock();
         lockBookmark(name, user);
      }
      finally {
         cluster.unlockKey(lockKey);
      }
   }

   /**
    * Thrown when the owner of a bookmark no longer allows the current user to overwrite it.
    */
   public static class BookmarkNotWritableException extends Exception {
      public BookmarkNotWritableException(String name, IdentityID owner) {
         super("Bookmark '" + name + "' of user " + owner + " is not writable");
      }
   }

   /**
    * Get specified user bookmark.
    */
   private VSBookmark getUserBookmark(IdentityID user) {
      if(bookmarksMap == null) {
         return null;
      }

      if(!bookmarksMap.containsKey(user.convertToKey())) {
         getVSBookmark(user.convertToKey());
      }

      return bookmarksMap.get(user.convertToKey());
   }

   public void resetUserBookmark(String user) {
      if(bookmarksMap.containsKey(user)) {
         bookmarksMap.remove(user);
      }
   }

   /**
    * set specified user bookmark.
    */
   private void setUserBookmark(String userID, VSBookmark bookmark) {
      bookmarksMap.put(userID, bookmark);
   }

   /**
    * Get specified user bookmark.
    */
   private VSBookmark getUserBookmark(Principal user) {
      if(user == null) {
         return null;
      }

      return getUserBookmark(IdentityID.getIdentityIDFromKey(user.getName()));
   }

   /**
    * Remove a bookmark.
    * @param name the specified bookmark name.
    */
   public void removeBookmark(String name, IdentityID user) throws Exception {
      removeBookmark(name, user, true);
   }

   /**
    * Remove a bookmark.
    * @param name the specified bookmark name.
    * @param user the specified bookmark's owner.
    * @param checkLock if true, force to remove the bookmark, if false, when
    *                  the bookmark is locked, then return.
    */
   public void removeBookmark(String name, IdentityID user, boolean checkLock)
      throws Exception
   {
      String lockKey = VSBookmark.getLockKey(entry.toIdentifier(), user.convertToKey());
      Cluster cluster = Cluster.getInstance();
      cluster.lockKey(lockKey);

      try {
         VSBookmark bookmark = rep.getVSBookmark(entry, new XPrincipal(user), true);

         if(bookmark == null) {
            return;
         }

         if(checkLock) {
            boolean isDefaultOrg = OrganizationManager.getInstance().getCurrentOrgID()
               .equals( Organization.getDefaultOrganizationID());
            String lockedUser = getLockedBookmarkUser(name, user, isDefaultOrg);

            if(lockedUser != null) {
               Catalog catalog = Catalog.getCatalog();
               throw new MessageException(
                  catalog.getString("viewer.viewsheet.bookmark.otherUserLock",
                                    name, lockedUser));
            }
         }

         bookmark.removeBookmark(name);
         AssetEntry entry = AssetEntry.createAssetEntry(bookmark.getIdentifier());
         rep.setVSBookmark(entry, bookmark, new XPrincipal(user));
         updateVSBookmark();
         // delete the all locks of this bookmark
         unLockBookmark(name, user);
      }
      finally {
         cluster.unlockKey(lockKey);
      }
   }

   /**
    * Remove a bookmark.
    * @param names the bookmark names.
    * @param user the specified bookmark's owner.
    *
    */
   public void removeBookmarks(List<String> names, IdentityID user)
           throws Exception
   {
      removeBookmarks(names, user, true);
   }

   /**
    * Remove a bookmark.
    * @param names the bookmark names.
    * @param user the specified bookmark's owner.
    * @param checkLock if true, force to remove the bookmark, if false, when
    *                  the bookmark is locked, then return.
    */
   public void removeBookmarks(List<String> names, IdentityID user, boolean checkLock)
           throws Exception
   {
      updateVSBookmark();
      String lockKey = VSBookmark.getLockKey(entry.toIdentifier(), user.convertToKey());
      Cluster cluster = Cluster.getInstance();
      cluster.lockKey(lockKey);

      try {
         VSBookmark bookmark = rep.getVSBookmark(entry, new XPrincipal(user), true);

         if(bookmark == null) {
            return;
         }

         Map<String, String> lockedBKMap = new HashMap<>();
         boolean isDefaultOrg = OrganizationManager.getInstance().getCurrentOrgID()
            .equals( Organization.getDefaultOrganizationID());

         for(String name : names) {
            if(checkLock) {
               String lockedUser = getLockedBookmarkUser(name, user, isDefaultOrg);

               if(lockedUser != null) {
                  lockedBKMap.put(name, lockedUser);
                  continue;
               }
            }

            VSBookmarkInfo bookmarkInfo = getBookmarkInfo(name, user);
            bookmark.removeBookmark(name);
            AuditRecordUtils.executeBookmarkRecord(
               getViewsheet(), bookmarkInfo, BookmarkRecord.ACTION_TYPE_DELETE, null);
         }

         AssetEntry entry = AssetEntry.createAssetEntry(bookmark.getIdentifier());
         rep.setVSBookmark(entry, bookmark, new XPrincipal(user));

         if(!lockedBKMap.isEmpty()) {
            Catalog catalog = Catalog.getCatalog();
            StringBuilder message = new StringBuilder();

            lockedBKMap.forEach((bkName, lockedUser) -> {
               String msg = catalog.getString(
                  "viewer.viewsheet.bookmark.otherUserLock", bkName, lockedUser);
               message.append(msg).append("\n");
            });

            throw new MessageException(message.toString());
         }

         for(String name : names) {
            // delete the all locks of this bookmark
            unLockBookmark(name, user);
         }
      }
      finally {
         cluster.unlockKey(lockKey);
      }
   }

   /**
    * Edit a bookmark's properties.
    * @param nname the specified new bookmark name.
    * @param oname the specified old bookmark name.
    * @param type the specified bookmark new type.
    */
   public void editBookmark(String nname, String oname, int type,
      boolean readOnly) throws Exception
   {
      String userName = user == null ? null : user.getName();
      String lockKey = VSBookmark.getLockKey(entry.toIdentifier(), userName);
      Cluster cluster = Cluster.getInstance();
      cluster.lockKey(lockKey);
      VSBookmark bookmark;

      try {
         bookmark = rep.getVSBookmark(entry, user, true);

         if(bookmark == null) {
            return;
         }

         VSBookmarkInfo openedBookmark = getOpenedBookmark();
         VSBookmarkInfo stored = bookmark.getBookmarkInfo(oname);
         // whether another session saved the opened bookmark since this one loaded it. The time
         // is read before the edit, which changes it
         boolean unseen = openedBookmark != null && stored != null &&
            oname.equals(openedBookmark.getName()) &&
            Objects.equals(openedBookmark.getOwner(), stored.getOwner()) &&
            !stored.isModifyTimeUnknown() &&
            stored.getLastModified() > openedBookmark.getLastModified();

         bookmark.editBookmark(nname, oname, type, readOnly);

         if(bookmark.getDefaultBookmark() != null) {
            VSBookmark.DefaultBookmark dbookmark = bookmark.getDefaultBookmark();

            if(oname.equals(dbookmark.getName())) {
               dbookmark.setName(nname);
            }
         }

         // reset opened bookmark
         if(openedBookmark != null && oname.equals(openedBookmark.getName())) {
            VSBookmarkInfo renamed = bookmark.getBookmarkInfo(nname);

            // editing the properties doesn't load the other session's state, so keep the old
            // time and let the next save warn about it (#85814)
            if(unseen) {
               renamed = new VSBookmarkInfo(nname, renamed.getType(), renamed.getOwner(),
                  renamed.isReadOnly(), openedBookmark.getLastModified(),
                  renamed.getLastAccessed(), renamed.getCreateTime());
            }

            setOpenedBookmark(renamed);
         }

         AssetEntry entry = AssetEntry.createAssetEntry(bookmark.getIdentifier());
         rep.setVSBookmark(entry, bookmark, user);
         bookmarksMap.put(userName, bookmark);
      }
      finally {
         cluster.unlockKey(lockKey);
      }

      AssetEntry vsEntry = getEntry();

      if(vsEntry != null) {
         List<AssetObject> entries = DependencyTransformer.getDependencies(vsEntry.toIdentifier());

         if(entries == null || entries.size() == 0) {
            return;
         }

         RenameDependencyInfo dependencyInfo = new RenameDependencyInfo();
         RenameInfo rinfo = new RenameInfo(oname, nname, RenameInfo.BOOKMARK);
         rinfo.setBookmarkVS(vsEntry.toIdentifier());
         rinfo.setBookmarkUser(bookmark.getUser());

         for(AssetObject assetObject : entries) {
            dependencyInfo.addRenameInfo(assetObject, rinfo);
         }

         RenameTransformHandler.getTransformHandler().addTransformTask(dependencyInfo);
      }
   }

   /**
    * Check if the specified bookmark is updated by other user.
    * @param name the specified bookmark's name.
    * @param user the specified bookmark's user.
    * return <tt>true</tt> bookmark changed, <tt>false</tt> otherwise.
    */
   public boolean bookmarkUpdated(String name, IdentityID user) throws Exception{
      // compare with what this session loaded or saved. bookmarksMap is reloaded whenever
      // another session saves a bookmark, so it is only used for a bookmark that isn't open
      // (#85814)
      VSBookmarkInfo oinfo = openedBookmark;

      if(oinfo == null || oinfo.getLastModified() <= 0 || !name.equals(oinfo.getName()) ||
         !user.equals(oinfo.getOwner()))
      {
         oinfo = getUserBookmark(user).getBookmarkInfo(name);
      }

      // The Home bookmark may not exist, consider it never modified.
      if(oinfo == null) {
         return false;
      }

      long oldModifyTime = oinfo.getLastModified();

      // read the storage, the cached copy may hold another session's unsaved (Home)
      VSBookmark nbookmark =
         rep.getVSBookmark(entry, new XPrincipal(user), true);
      VSBookmarkInfo ninfo = nbookmark.getBookmarkInfo(name);

      // without a stored time it was parsed as now, but nobody has saved it
      if(ninfo == null || ninfo.isModifyTimeUnknown()) {
         return false;
      }

      long newModifyTime = ninfo.getLastModified();
      return oldModifyTime < newModifyTime;
   }

   /**
    * Check the specified bookmark if writable.
    * @param name the bookmark name.
    * @param owner the bookmark owner.
    */
   public boolean bookmarkWritable(String name, IdentityID owner) throws Exception {
      if(owner.convertToKey().equals(getUserName())) {
         return true;
      }

      // update the bookmark firstly
      if(!updateBookmark(name, owner, 0)) {
         return false;
      }

      VSBookmark bookmark = getUserBookmark(owner);

      if(bookmark == null) {
         return false;
      }

      VSBookmarkInfo info = bookmark.getBookmarkInfo(name);

      if(info != null) {
         return !info.isReadOnly();
      }

      return false;
   }

   /**
    * Lock the specified bookmark.
    * @param name the specified bookmark name.
    */
   private void lockBookmark(String name, IdentityID owner) throws Exception {
      BookmarkLockManager lockManager = BookmarkLockManager.getManager();
      lockManager.lock(getLockPath(name, owner), getUserName(), getID());
   }

   /**
    * Lock the user defined default bookmark.
    */
   private void lockDefaultBookmark() {
      VSBookmark bookmark = getUserBookmark(user);
      DefaultBookmark defBookmark = bookmark == null ? null :
         bookmark.getDefaultBookmark();

      if(defBookmark == null || isPreview()) {
         return;
      }

      VSBookmark container = getDefaultContainer(defBookmark);

      if(container != null && isDefaultBookmarkVisible(defBookmark, container)) {
         try {
            lockBookmark(defBookmark.getName(), defBookmark.getOwner());
         }
         catch(Exception ex) {
            LOG.error("Failed to lock the default bookmark", ex);
         }
      }
   }

   /**
    * Return the VSBookmark which contains the user defined bookmark.
    */
   private VSBookmark getDefaultContainer(DefaultBookmark def) {
      VSBookmark bookmark = getUserBookmark(user);
      IdentityID pId = user == null ? null : IdentityID.getIdentityIDFromKey(user.getName());

      if(bookmark == null) {
         return null;
      }

       // for BC
      if((def.getOwner() == null || "".equals(def.getOwner().name))) {
         def.setOwner(pId);
      }

      String defName = def.getName();
      IdentityID defOwner = def.getOwner();

      if(pId != null && pId.equals(defOwner) && bookmark.containsBookmark(defName))
      {
         return bookmark;
      }
      else {
         VSBookmark bm = getUserBookmark(defOwner);

         if(bm != null && bm.containsBookmark(defName)) {
            return bm;
         }
      }

      return null;
   }

   /**
    * Check if the user may still see the default bookmark found in the specified container.
    * The default only stores the bookmark name and owner, so the owner may have made another
    * user's default private, or moved it to a group the user is not in, since it was set
    * (Bug #80642). Uses the same rule as the bookmark list.
    *
    * @param def       the user defined default bookmark.
    * @param container the container returned by getDefaultContainer.
    */
   private boolean isDefaultBookmarkVisible(DefaultBookmark def, VSBookmark container) {
      IdentityID pId = user == null ? null : IdentityID.getIdentityIDFromKey(user.getName());
      IdentityID defOwner = def.getOwner();
      String defName = def.getName();

      // the user's own default is always visible, whatever its type
      if(pId != null && pId.equals(defOwner)) {
         return true;
      }

      // another user's bookmark is only listed on a global viewsheet, and never their (Home)
      if(entry == null || entry.getScope() != AssetRepository.GLOBAL_SCOPE ||
         VSBookmark.HOME_BOOKMARK.equals(defName))
      {
         return false;
      }

      return VSBookmarkService.isBookmarkAccessAllowed(
         pId, defOwner, container.getBookmarkInfo(defName), () -> isSameGroup(defOwner, pId),
         VSBookmarkService.BookmarkAccess.READ);
   }

   /**
    * Get the Execution Session ID associated with the RuntimeViewsheet.
    */
   public String getExecSessionID() {
      return execSessionID;
   }

   /**
    * Unlock the specified bookmark.
    * @param name the specified bookmark name.
    * @param owner the specified bookmark owner.
    */
   public void unLockBookmark(String name, IdentityID owner)
      throws Exception
   {
      BookmarkLockManager lockManager = BookmarkLockManager.getManager();
      lockManager.unlock(getLockPath(name, owner), getUserName(), getID());
   }

   /**
    * Bug #82336, re-assert the bookmark locks this sheet still holds on the node that loaded
    * it, so a lock written by a node that has since died keeps protecting the bookmark that is
    * being viewed. A lock the sheet released is not taken again.
    */
   @Override
   void restored() {
      try {
         BookmarkLockManager.getManager().relockAll(getUserName(), getID());
      }
      catch(Exception ex) {
         LOG.warn("Failed to re-assert bookmark locks of runtime viewsheet {}", getID(), ex);
      }
   }

   /**
    * clear the bookmark locks of this sheet.
    */
   private void clearLock() {
      BookmarkLockManager lockManager = BookmarkLockManager.getManager();
      lockManager.unlockAll(getUserName(), getID());
   }

   private String getLockedBookmarkUser(String name, IdentityID owner, boolean isDefaultOrg) {
      BookmarkLockManager lockManager = BookmarkLockManager.getManager();
      String lockUser = lockManager.getLockedBookmarkUser(getLockPath(name, owner), getUserName());

      if(lockUser == null) {
         return null;
      }

      IdentityID lockId = IdentityID.getIdentityIDFromKey(lockUser);

      if(isDefaultOrg) {
         boolean exposeDefaultProp = Boolean.parseBoolean(
            SreeEnv.getProperty("security.exposeDefaultOrgToAll", "false"));
         boolean exposeDefaultOrgProp = lockId.getOrgID() != null && Boolean.parseBoolean(
            SreeEnv.getProperty("security." + lockId.getOrgID() + ".exposeDefaultOrgToAll", "false"));

         return exposeDefaultProp || exposeDefaultOrgProp ? lockId.getLabel() : lockId.name;
      }

      return lockId.name;
   }

   private String getUserName() {
      return user != null ? user.getName() : null;
   }

   /**
    * Get the lock path with specified bookmark name.
    */
   private String getLockPath(String name, IdentityID owner) {
      String SEPERATOR = "%";
      String all = entry.getPath() + name + owner;
      String hashCode = Integer.toHexString((entry.getPath() + name + owner).hashCode());

      // avoid file name too long
      return endOf(entry.getPath(), 120) + SEPERATOR + endOf(name, 30) +
         "_" + endOf(owner.name, 20) + "_" + all.length() + "_" + hashCode;
   }

   // get the last len substring
   private static String endOf(String str, int len) {
      return str.substring(Math.max(0, str.length() - len));
   }

   /**
    * Get all user's bookmarks.
    * @return the current user visible bookmark.
    */
   public List<VSBookmarkInfo> getBookmarks() {
      if(this.user == null) {
         return new ArrayList<>();
      }

      return getBookmarks(IdentityID.getIdentityIDFromKey(getUserName()));
   }

   /**
    * Get visible bookmarks of the current user.
    * @param vsUser the viewsheet user.
    */
   public List<VSBookmarkInfo> getBookmarks(IdentityID vsUser) {
      List<VSBookmarkInfo> visibleBookmarks = getUserVisibleBookmarks(vsUser);

      // @by ChrisS 2014-5-22: bug1400577032157 fix#2b
      // moved the adding of a (Home) bookmark down to after the user loop
      if(!containsHomeBookmark(visibleBookmarks)) {
         // @by davidd bug1370989280980, Add the HOME bookmark to this user's
         // bookmark list.
         visibleBookmarks.add(
            new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK,
            VSBookmarkInfo.ALLSHARE, vsUser, false,
            new java.util.Date().getTime()));
      }

      return VSUtil.sortBookmark(visibleBookmarks, this.user);
   }

    /**
     * Get visible bookmarks of the current user.
     * @param vsUser the viewsheet user.
     */
   private List<VSBookmarkInfo> getUserVisibleBookmarks(IdentityID vsUser) {
       List<VSBookmarkInfo> visibleBookmarks = new ArrayList<>();

      if(bookmarksMap == null || vsUser == null || vsUser.name.length() == 0) {
         return visibleBookmarks;
      }

      prepareVSBookmarks();
      Set<String> keys = bookmarksMap.keySet();
      Iterator<String> it = keys.iterator();
      boolean isGlobalVS = entry.getScope() == AssetRepository.GLOBAL_SCOPE;
      boolean homeBookmarkExists = false;

      while(it.hasNext()) {
         IdentityID user = IdentityID.getIdentityIDFromKey(it.next());
         VSBookmark bookmark = getUserBookmark(user);

         if(bookmark == null) {
            continue;
         }

         String[] bookmarks = bookmark.getBookmarks();

         for(String bookmarkName : bookmarks) {
            VSBookmarkInfo info = bookmark.getBookmarkInfo(bookmarkName);
            int type = info.getType();

            if(!isGlobalVS || type == VSBookmarkInfo.PRIVATE) {
               if(!vsUser.equals(user)) {
                  continue;
               }
            }
            else if(type == VSBookmarkInfo.GROUPSHARE) {
               if(!isSameGroup(vsUser, user)) {
                  continue;
               }
            }

            info.setOwner(user);

            // @by stephenwebster, Fix bug1421333908729
            // In older versions the home bookmark was stored with the user's
            // bookmarks. As a result, it is possible to return multiple home
            // bookmarks, which does not appear to be the expectation.
            // This will force only the current user's home bookmark to be
            // added to the list if it exists.
            if(bookmarkName.equals(VSBookmark.HOME_BOOKMARK))
            {
               if(!homeBookmarkExists && vsUser.equals(user)) {
                  homeBookmarkExists = true;
                  visibleBookmarks.add(info);
               }
            }
            else {
               visibleBookmarks.add(info);
            }

         }
      }

      return visibleBookmarks;
   }

   /**
    * Check if the target bookmarks contains the home bookmark
    * @param allBookmarks the target bookmarks.
    */
   private boolean containsHomeBookmark(List<VSBookmarkInfo> allBookmarks) {
      // @by ChrisS 2014-5-22: bug1400577032157 fix#2b
      // Moved the adding of a (Home) bookmark down here, so it occurs *after*
      // all the bookmarks from the other users have been added to the list.
      // This was done because we only want to add a (Home) bookmark if there
      // is not already one in the list, from any other user.  Which
      // realistically can only occur if there is no admin user.
      boolean haveHome = false;

      for(VSBookmarkInfo info : allBookmarks) {
         if(info.getName().equals(VSBookmark.HOME_BOOKMARK)) {
            haveHome = true;
            break;
         }
      }

      return haveHome;
   }

   /**
    * Prepare VSBookmark for all users.
    */
   private void prepareVSBookmarks() {
      if(entry.getType() == AssetEntry.Type.VIEWSHEET) {
         IdentityID[] users = getBookmarkUsers();

         for(IdentityID user : users) {
            if(!bookmarksMap.containsKey(user.convertToKey())) {
               getVSBookmark(user.convertToKey());
            }
         }
      }
   }

   /**
     * Check the the two specified users are in same group.
     */
   public boolean isSameGroup(IdentityID user0, IdentityID user1) {
      if(user0.equals(user1)) {
         return true;
      }

      String[] groups0 = SUtil.getGroups(user0);
      List<String> list = Arrays.asList(groups0);
      String[] group1 = SUtil.getGroups(user1);

      for(String group : group1) {
         if(list.contains(group)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get user defined default bookmark.
    * @return user defined default bookmark if any.
    */
   public DefaultBookmark getDefaultBookmark() {
      VSBookmark bookmark = getUserBookmark(user);

      if(bookmark == null) {
         return null;
      }

      return bookmark.getDefaultBookmark();
   }

   /**
    * Set default user defined bookmark.
    * @param defBookmark the specified user defined bookmark.
    */
   public void setDefaultBookmark(DefaultBookmark defBookmark) throws Exception
   {
      String userName = user == null ? null : user.getName();
      String lockKey = VSBookmark.getLockKey(entry.toIdentifier(), userName);
      Cluster cluster = Cluster.getInstance();
      cluster.lockKey(lockKey);

      try {
         VSBookmark bookmark = rep.getVSBookmark(entry, user, true);
         if(bookmark == null) {
            return;
         }

         bookmark.setDefaultBookmark(defBookmark);
         setUserBookmark(user.getName(), bookmark);
         AssetEntry entry = AssetEntry.createAssetEntry(bookmark.getIdentifier());
         rep.setVSBookmark(entry, bookmark, user);
      }
      finally {
         cluster.unlockKey(lockKey);
      }
   }

   /**
    * Get the viewsheet mode.
    * @return the viewsheet mode.
    */
   @Override
   public int getMode() {
      return mode;
   }

   /**
    * Set the viewsheet variables.
    */
   public void setVariableTable(VariableTable vars) {
      this.vars = vars;
   }

   /**
    * Get the viewsheet variables.
    */
   public VariableTable getVariableTable() {
      return vars;
   }

   /**
    * Get the touch viewsheet timestamp.
    * @return touch viewsheet timestamp.
    */
   public long getTouchTimestamp() {
      return touchts;
   }

   /**
    * Set the touch viewsheet timestamp.
    * @param touchts viewsheet timestamp.
    */
   public void setTouchTimestamp(long touchts) {
      this.touchts = touchts;
   }

   /**
    * Reset the influenced assemblies.
    * @param arr the influenced assemblies.
    * @param clist the specified changed assembly list.
    */
   @SuppressWarnings("unused")
   private void reset(String[] arr, ChangedAssemblyList clist) {
      List<Assembly> list = new ArrayList<>();
      String vname = null;

      if(arr == null) {
         Assembly[] assemblies = vs.getAssemblies();
         Collections.addAll(list, assemblies);
      }
      else {
         for(String s : arr) {
            int index = s.lastIndexOf(".");

            if(index >= 0) {
               vname = s.substring(0, index);
            }

            Assembly assembly = vs.getAssembly(s);

            if(assembly == null) {
               continue;
            }

            list.add(assembly);

            if(!(assembly instanceof SelectionVSAssembly)) {
               continue;
            }

            SelectionVSAssembly sassembly = (SelectionVSAssembly) assembly;
            ViewsheetSandbox[] boxes = box.getSandboxes();

            for(ViewsheetSandbox box : boxes) {
               Viewsheet vs = box.getViewsheet();
               List<VSAssembly> tassemblies =
                  VSUtil.getSharedVSAssemblies(vs, sassembly);

               for(VSAssembly tassembly : tassemblies) {
                  box.reset(null, new Assembly[]{ tassembly }, clist,
                            false, false, null);
               }
            }
         }
      }

      Assembly[] assemblies = new Assembly[list.size()];
      list.toArray(assemblies);

      box.reset(vname, assemblies, clist, false, false, null);
   }

   /**
    * Dispose the runtime viewsheet.
    */
   @Override
   public void dispose() {
      try {
         clearLock();
      }
      catch(Exception ex) {
         // a lock-store failure must not leave the sandbox and viewsheet undisposed
         LOG.warn("Failed to clear bookmark locks of runtime viewsheet {}", getID(), ex);
      }

      super.dispose();

      resetViewsheet(null, vs);

      synchronized(sheetLock) {
         vs = null;
         exportOriginal = null;
      }

      if(vars != null) {
         vars = null;
      }

      if(box != null) {
         box.dispose();
         box = null;
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public synchronized boolean undo(ChangedAssemblyList clist) {
      return moveToCheckpoint(-1);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public synchronized boolean redo(ChangedAssemblyList clist) {
      return moveToCheckpoint(1);
   }

   /**
    * Restore the previous (-1) or next (1) checkpoint and make it the current one.
    */
   private boolean moveToCheckpoint(int offset) {
      if(!hasCheckpoint(getCheckpointState(), offset)) {
         return false;
      }

      final ViewsheetSandbox box = this.box;

      // a refresh can restart the history under this lock, so choose the checkpoint inside it
      if(box != null) {
         box.lockWrite();
      }

      try {
         final CheckpointState state = getCheckpointState();

         if(!hasCheckpoint(state, offset)) {
            return false;
         }

         final int target = state.point() + offset;
         restoreCheckpoint0((Viewsheet) state.points().get(target), false);
         // restoring can go to the open bookmark, which restarts the history; the current point
         // is then already right
         setCurrent(state.points(), target);
         return true;
      }
      finally {
         if(box != null) {
            box.unlockWrite();
         }
      }
   }

   private static boolean hasCheckpoint(CheckpointState state, int offset) {
      final int target = state.point() + offset;
      return state.points() != null && target >= 0 &&
         Math.max(state.point(), target) < state.points().size();
   }

   private void restoreCheckpoint0(Viewsheet vs, boolean requiresReset) {
      boolean reloadWS = vs.getBaseWorksheet() == null;

      if(reloadWS) {
         vs.update(getAssetRepository(), null, getUser());
      }

      updateLayoutInfo(vs);
      setViewsheet(vs.clone());

      // if viewsheet is swapped back from disk, need to initialize base worksheet
      if(requiresReset || reloadWS) {
         resetRuntime();
      }

      // After restoring from checkpoint, mark parameters as already applied so that
      // applyParameterToInput() in the subsequent reset(initing=true) does not overwrite
      // the restored input-assembly values with stale entries in the VariableTable.
      // Must be called after resetRuntime() since that resets the flag. Checkpoint
      // viewsheets always have ws=null (clone0(true) clears it), so reloadWS is always
      // true and resetRuntime() always runs on every undo/redo. (Bug #74220)
      if(box != null) {
         box.markParametersApplied();
      }
   }

   /**
    * Rollback last changes.
    */
   @Override
   public void rollback() {
      final XSwappableSheetList points = this.points;

      if(points.size() > 0) {
         restoreCheckpoint0((Viewsheet) points.get(points.size() - 1), false);

         // unlike undo/redo, nothing refreshes the sheet after a rollback, and the checkpoint
         // has no runtime item list of list inputs (Bug #82546)
         refillListInputs();
      }
   }

   /**
    * Restores the current checkpoint, i.e. the state undo/redo is positioned at. Unlike
    * {@link #rollback()} (newest checkpoint) this does not re-apply undone edits after an undo.
    * The list inputs are refilled, which runs their queries.
    *
    * @return true if a checkpoint was restored.
    */
   public boolean restoreCurrentCheckpoint() {
      final CheckpointState state = getCheckpointState();
      final int current = state.point();

      if(current >= 0 && current < state.points().size()) {
         Map<String, AssemblyInfo> loaded = loadedSelectionInfos();
         restoreCheckpoint0((Viewsheet) state.points().get(current), false);
         reattachSelectionData(loaded);

         // like rollback(), nothing refreshes the sheet afterwards, and the checkpoint has no
         // runtime item list of list inputs (Bug #82546, Bug #84670)
         refillListInputs();
         return true;
      }

      return false;
   }

   /**
    * The infos of the selection lists and trees of the live sheet that hold loaded data, by
    * assembly name. A checkpoint is stored without that data
    * ({@link Viewsheet#prepareCheckpoint()}), so restoring one leaves every selection list and
    * tree empty and unselected until something reloads them; a caller that undoes a refused
    * call must not take the user's filter data with it.
    */
   private Map<String, AssemblyInfo> loadedSelectionInfos() {
      Map<String, AssemblyInfo> loaded = new HashMap<>();
      Viewsheet vs = getViewsheet();

      if(vs == null) {
         return loaded;
      }

      for(Assembly assembly : vs.getAssemblies()) {
         AssemblyInfo info = assembly.getInfo();

         if(info instanceof SelectionListVSAssemblyInfo list && list.getSelectionList() != null ||
            info instanceof SelectionTreeVSAssemblyInfo tree &&
               tree.getCompositeSelectionValue() != null)
         {
            loaded.put(assembly.getName(), info);
         }
      }

      return loaded;
   }

   /**
    * Puts the loaded selection data taken before a restore back on the restored sheet's
    * assemblies, for each one whose binding the restore did not change. An assembly whose
    * binding differs (the refused call had already edited it) keeps no data, because the old data
    * belongs to the edit that was undone; it loads again from its restored binding.
    */
   private void reattachSelectionData(Map<String, AssemblyInfo> loaded) {
      Viewsheet vs = getViewsheet();

      if(vs == null || loaded.isEmpty()) {
         return;
      }

      for(Assembly assembly : vs.getAssemblies()) {
         AssemblyInfo before = loaded.get(assembly.getName());
         AssemblyInfo info = assembly.getInfo();

         if(before instanceof SelectionListVSAssemblyInfo oldList &&
            info instanceof SelectionListVSAssemblyInfo newList)
         {
            if(newList.getSelectionList() == null && sameSelectionBinding(oldList, newList)) {
               newList.setSelectionList(oldList.getSelectionList());
            }
         }
         else if(before instanceof SelectionTreeVSAssemblyInfo oldTree &&
            info instanceof SelectionTreeVSAssemblyInfo newTree)
         {
            if(newTree.getCompositeSelectionValue() == null &&
               sameSelectionBinding(oldTree, newTree) && oldTree.getMode() == newTree.getMode() &&
               Objects.equals(oldTree.getIDValue(), newTree.getIDValue()) &&
               Objects.equals(oldTree.getParentIDValue(), newTree.getParentIDValue()) &&
               Objects.equals(oldTree.getLabelValue(), newTree.getLabelValue()))
            {
               newTree.setCompositeSelectionValue(oldTree.getCompositeSelectionValue());
            }
         }
      }
   }

   private static boolean sameSelectionBinding(SelectionVSAssemblyInfo a,
                                               SelectionVSAssemblyInfo b)
   {
      return Objects.equals(a.getTableName(), b.getTableName()) &&
         Arrays.equals(a.getDataRefs(), b.getDataRefs());
   }

   /**
    * Undo in master pane will not influence all other layout pane.
    */
   public void updateLayoutInfo(Viewsheet vs) {
      LayoutInfo layoutInfo = this.vs.getLayoutInfo();
      vs.setLayoutInfo((LayoutInfo) layoutInfo.clone());
   }

   /**
    * Copy shared selection for a selection assembly.
    */
   private void copySharedFilters(RuntimeSheet[] rarr, VSAssembly tassembly) {
      if(!(tassembly instanceof SelectionVSAssembly || tassembly instanceof InputVSAssembly)) {
         return;
      }

      for(int i = 0; rarr != null && i < rarr.length; i++) {
         if(!(rarr[i] instanceof RuntimeViewsheet) || Tool.equals(entry, rarr[i].getEntry())) {
            continue;
         }

         RuntimeViewsheet rvs = (RuntimeViewsheet) rarr[i];
         Optional<ViewsheetSandbox> rboxOpt = rvs.getViewsheetSandbox();

         if(rboxOpt.isEmpty()) {
            continue;
         }

         ViewsheetSandbox rbox = rboxOpt.get();
         ViewsheetSandbox[] boxes = rbox.getSandboxes();

         for(ViewsheetSandbox box : boxes) {
            Viewsheet vs = box.getViewsheet();
            List<VSAssembly> fassemblies = VSUtil.getSharedVSAssemblies(vs, tassembly);

            // @by: ChrisSpagnoli bug1397460287828 #2 2014-8-19
            // Cannot pick just *one* "best" assembly to share from, as that fails
            // to consider fields which are not in that one assembly.
            // Instead have to share from all, to all.

            if(fassemblies != null && !fassemblies.isEmpty()) {
               for(VSAssembly fassembly : fassemblies) {
                  if(tassembly instanceof SelectionVSAssembly) {
                     ViewsheetSandbox.processSharedSelection(tassembly, fassembly);
                  }
                  else if(tassembly instanceof InputVSAssembly) {
                     VSUtil.copySelectedValues((InputVSAssembly) tassembly,
                                               (InputVSAssembly) fassembly);
                  }
               }
            }
         }
      }
   }

   /**
    * Check if is a runtime viewsheet.
    * @return <tt>true</tt> if a runtime viewsheet, <tt>false</tt>
    * otherwise.
    */
   @Override
   public boolean isRuntime() {
      return mode == VIEWSHEET_RUNTIME_MODE;
   }

   /**
    * Check if is a preview runtime viewsheet.
    * @return <tt>true</tt> if a preview runtime viewsheet, <tt>false</tt>
    * otherwise.
    */
   @Override
   public boolean isPreview() {
      return preview;
   }

   /**
    * Check if is viewer runtime viewsheet.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   public boolean isViewer() {
      return viewer;
   }

   /**
    * Get the original viewsheet id.
    * @return the original viewsheet id.
    */
   public String getOriginalID() {
      return box != null ? box.getOriginalID() : null;
   }

   /**
    * Set the original viewsheet id.
    * @param oid the specified original viewsheet id.
    */
   public void setOriginalID(String oid) {
      if(box != null) {
         box.setOriginalID(oid);
      }
   }

   /**
    * Check if need to refresh the rvs. like need refresh after form write back action.
    * @return
    */
   public boolean isNeedRefresh() {
      return needRefresh;
   }

   /**
    * Set if need to refresh the rvs.
    * @param refresh   next refresh event will force to refresh the rvs if true, else not.
    */
   public void setNeedRefresh(boolean refresh) {
      this.needRefresh = refresh;
   }

   /**
    * Get the current write revision. A Composer dialog captures this when it reads its model and
    * sends it back on commit; a commit whose revision no longer matches is stale and must be
    * refused rather than silently applied over whatever changed in between. See
    * {@code 2026-08-17-write-coordination-design.md} for why this exists and
    * {@code 2026-08-17-write-coordination-implementation.md} for why it is a dedicated counter
    * rather than the undo-checkpoint index.
    */
   public int getWriteRevision() {
      return writeRevision;
   }

   /**
    * Bump the write revision after a dialog-owning commit lands. Returns the new value so a caller
    * can report it in the same step.
    */
   public int bumpWriteRevision() {
      return ++writeRevision;
   }

   /**
    * For the binding editor's cloned runtime only: the base runtime's write revision at the
    * moment editing started. {@code finishEdit} compares this against the base runtime's
    * CURRENT revision before replacing its whole viewsheet, so a concurrent write elsewhere in
    * the base viewsheet during the binding session is not silently discarded. {@code null} on
    * every runtime that isn't a binding-editor clone.
    */
   public Integer getBaseWriteRevisionAtOpen() {
      return baseWriteRevisionAtOpen;
   }

   public void setBaseWriteRevisionAtOpen(Integer baseWriteRevisionAtOpen) {
      this.baseWriteRevisionAtOpen = baseWriteRevisionAtOpen;
   }

   /**
    * Get the base worksheet.
    */
   public RuntimeWorksheet getRuntimeWorksheet() {
      if(vs == null || box == null) {
         return null;
      }

      Worksheet ws = vs.getBaseWorksheet();

      // @by billh, for vs binds to logical model, we need to shrink worksheet,
      // so that table joins are properly maintained. This place might be the
      // best position to perform such a task for WorksheetEvent
      if(vs.isLMSource() && ws != null) {
         ws = new WorksheetWrapper(ws);
         VSUtil.shrinkTable(vs, ws);
      }

      return new RuntimeWorksheet(vs.getBaseEntry(), ws, box.getUser(),
                                  box.getAssetQuerySandbox(), false);
   }

   /**
    * Initialize viewsheet.
    * 1. hide all components used as tip views.
    * 2. modify worksheet to add a mirror to filter data for tip view.
    * 3. apply shared selection.
    */
   public void initViewsheet(Viewsheet vs, boolean root) {
      Assembly[] arr = vs.getAssemblies();
      RuntimeSheet[] rarr = engine.getRuntimeSheets(user);

      for(Assembly assembly : arr) {
         if(assembly instanceof VSAssembly) {
            copySharedFilters(rarr, (VSAssembly) assembly);
         }

         VSAssemblyInfo info0 = (VSAssemblyInfo) assembly.getInfo();

         if((assembly instanceof Viewsheet)) {
            initViewsheet((Viewsheet) assembly, false);
            continue;
         }
         else if((!(info0 instanceof TipVSAssemblyInfo) && !(info0 instanceof PopVSAssemblyInfo)) ||
            root && mode != VIEWSHEET_RUNTIME_MODE)
         {
            continue;
         }

         if(info0 instanceof TipVSAssemblyInfo) {
            refreshTipViewTable((TipVSAssemblyInfo) info0, vs);
         }
         else if(info0 instanceof PopVSAssemblyInfo) {
            int popOption = ((PopVSAssemblyInfo) info0).getPopOption();
            String popComponent = ((PopVSAssemblyInfo) info0).getPopComponent();
            VSAssembly obj = (VSAssembly) vs.getAssembly(popComponent);

            if(popOption != PopVSAssemblyInfo.POP_OPTION || obj == null ||
               obj.getContainer() != null) {
               continue;
            }

            initPopComponentTable(obj, vs);
         }
      }
   }

   /**
    * Refresh the tipviews of the runtime viewsheet by the info.
    * @param info the TipVSAssemblyInfo
    * @return <tt>true</tt> if it can refresh, <tt>false</tt> otherwise.
    */
   private void refreshTipViewTable(TipVSAssemblyInfo info, Viewsheet vs) {
      int tipOption = info.getTipOption();
      String tipview = info.getTipView();
      VSAssembly obj = (VSAssembly) vs.getAssembly(tipview);

      if(tipOption != TipVSAssemblyInfo.VIEWTIP_OPTION || obj == null ||
         obj.getContainer() != null)
      {
         return;
      }

      initTipViewTable(obj, vs);
   }

   /**
    * Refresh the tip views or pop components of the runtime viewsheet.
    */
   public void refreshAllTipViewOrPopComponentTable() {
      if(vs == null) {
         return;
      }

      Assembly[] arr = vs.getAssemblies();

      if(mode != VIEWSHEET_RUNTIME_MODE) {
         return;
      }

      for(Assembly assembly : arr) {
         if(assembly instanceof VSAssembly) {
            VSAssemblyInfo vsAssemblyInfo = ((VSAssembly) assembly).getVSAssemblyInfo();

            if(vsAssemblyInfo instanceof TipVSAssemblyInfo) {
               refreshTipViewTable((TipVSAssemblyInfo) assembly.getInfo(), vs);
            }
            else if(vsAssemblyInfo instanceof PopVSAssemblyInfo) {
               refreshPopComponentTable((PopVSAssemblyInfo) assembly.getInfo(), vs);
            }
         }
      }
   }

   public void refreshPopComponentTable(PopVSAssemblyInfo info, Viewsheet vs) {
      int popOption = info.getPopOption();
      String componentValue = info.getPopComponentValue();
      VSAssembly obj = (VSAssembly) vs.getAssembly(componentValue);

      if(popOption != PopVSAssemblyInfo.POP_OPTION || obj == null ||
         obj.getContainer() != null)
      {
         return;
      }

      initPopComponentTable(obj, vs);
   }

   /**
    * Restore the tip assemboy binding table.
    */
   public Viewsheet restoreViewsheet() {
      Viewsheet viewsheet = (Viewsheet) vs.clone();
      Assembly[] arr = viewsheet.getAssemblies();

      for(Assembly assembly : arr) {
         if(assembly instanceof Viewsheet) {
            continue;
         }

         VSAssemblyInfo info0 = (VSAssemblyInfo) assembly.getInfo();

         if(!(info0 instanceof TipVSAssemblyInfo) &&
            !(info0 instanceof PopVSAssemblyInfo)) {
            continue;
         }

         if(info0 instanceof TipVSAssemblyInfo) {
            int tipOption = ((TipVSAssemblyInfo) info0).getTipOption();
            String tipview = ((TipVSAssemblyInfo) info0).getTipView();
            VSAssembly obj = (VSAssembly) viewsheet.getAssembly(tipview);

            if(tipOption != TipVSAssemblyInfo.VIEWTIP_OPTION || obj == null ||
               obj.getContainer() instanceof TabVSAssembly) {
               continue;
            }

            restoreTipViewTable(obj);
         }
         else if(info0 instanceof PopVSAssemblyInfo) {
            int popOption = ((PopVSAssemblyInfo) info0).getPopOption();
            String popcomponent = ((PopVSAssemblyInfo) info0).getPopComponent();
            VSAssembly obj = (VSAssembly) viewsheet.getAssembly(popcomponent);

            if(popOption != PopVSAssemblyInfo.POP_OPTION || obj == null ||
               obj.getContainer() instanceof TabVSAssembly) {
               continue;
            }

            restorePopComponentTable(obj);
         }
      }

      return viewsheet;
   }

   /**
    * Create a new ws table for the tip view.
    */
   private void initTipViewTable(VSAssembly obj, Viewsheet vs) {
      VSAssemblyInfo info = obj.getVSAssemblyInfo();

      if(!VSUtil.isFlyOver(info.getAbsoluteName(), vs)) {
         info.setVisible(false);
      }

      if(obj instanceof BindableVSAssembly) {
         BindableVSAssembly bindable = (BindableVSAssembly) obj;
         vs.getBaseWorksheet();
         String tbl = tipviews.get(info.getAbsoluteName());

         if(tbl == null) {
            tbl = bindable.getTableName();
            // this method may be called from refresh, in that case we should
            // use the original binding name instead of the mirror created
            // in the previous call
            tipviews.put(info.getAbsoluteName(), tbl);
         }

         // @by billh, do not know why we need to create another table,
         // it will break several functions such as brush, zoom and mv
         /*
         if(tbl != null && ws != null) {
            TableAssembly tassembly = (TableAssembly) ws.getAssembly(tbl);
            String name = AssetUtil.getNextName(ws, "tipTable");
            MirrorTableAssembly mirror =
               new MirrorTableAssembly(ws, name, null, false, tassembly);

            mirror.setVisible(false);
            ws.addAssembly(mirror);
            bindable.setTableName(name);
         }
         */
      }
      else if(obj instanceof ShapeVSAssembly) {
         tipviews.putIfAbsent(info.getAbsoluteName(), "shape");
      }

      if(obj instanceof ContainerVSAssembly) {
         String[] children = ((ContainerVSAssembly) obj).getAssemblies();

         for(String child : children) {
            VSAssembly cobj = (VSAssembly) vs.getAssembly(child);
            initTipViewTable(cobj, vs);
         }
      }
   }

   /**
    * Create a new ws table for the pop component.
    */
   private void initPopComponentTable(VSAssembly obj, Viewsheet vs) {
      VSAssemblyInfo info = obj.getVSAssemblyInfo();

      info.setVisible(false);

      popcomponents.add(info.getAbsoluteName());

      if(obj instanceof ContainerVSAssembly) {
         String[] children = ((ContainerVSAssembly) obj).getAssemblies();

         for(String child : children) {
            VSAssembly cobj = (VSAssembly) vs.getAssembly(child);
            initPopComponentTable(cobj, vs);
         }
      }
   }

   /**
    * Restore the tip view table.
    */
   private void restoreTipViewTable(VSAssembly obj) {
      VSAssemblyInfo info = obj.getVSAssemblyInfo();
      info.setVisible(true);

      // @by billh, do not know why we need to create another table,
      // it will break several functions such as brush, zoom and mv
      /*
      if(obj instanceof BindableVSAssembly) {
         BindableVSAssembly bindable = (BindableVSAssembly) obj;
         String originaltable = (String) (tipviews.get(info.getAbsoluteName()));

         if(originaltable != null) {
            bindable.setTableName(originaltable);;
         }
      }
      */

      if(obj instanceof ContainerVSAssembly) {
         String[] children = ((ContainerVSAssembly) obj).getAssemblies();

         for(String child : children) {
            VSAssembly cobj = (VSAssembly) vs.getAssembly(child);
            restoreTipViewTable(cobj);
         }
      }
   }

   /**
    * Restore the pop component table.
    */
   private void restorePopComponentTable(VSAssembly obj) {
      VSAssemblyInfo info = obj.getVSAssemblyInfo();
      info.setVisible(true);

      if(obj instanceof ContainerVSAssembly) {
         String[] children = ((ContainerVSAssembly) obj).getAssemblies();

         for(String child : children) {
            VSAssembly cobj = (VSAssembly) vs.getAssembly(child);
            restorePopComponentTable(cobj);
         }
      }
   }

   /**
    * Get the created time of runtime viewsheet.
    */
   public long getDateCreated() {
      return dateCreated;
   }

   /**
    * Get the current opened bookmark info.
    */
   public VSBookmarkInfo getOpenedBookmark() {
      return openedBookmark;
   }

   /**
    * Set the current opened bookmark info.
    * @param bookmark the current opened bookmark info.
    */
   public void setOpenedBookmark(VSBookmarkInfo bookmark) {
      this.openedBookmark = bookmark;

      if(box != null) {
         box.setOpenedBookmark(bookmark);
      }
   }

   /**
    * Set a property of the sheet.
    * @param key the name of the property.
    * @param value the value of the property, <tt>null</tt> to remove the
    * property.
    */
   @Override
   public void setProperty(String key, Object value) {
      super.setProperty(key, value);

      if("isSafariOniOS".equals(key) && "true".equals(value)) {
         box.setSafariOniOS(true);
      }
   }

   private void resetViewsheet(Viewsheet nvs, Viewsheet ovs) {
      if(nvs != null) {
         nvs.removeActionListener(mvlistener);
         nvs.addActionListener(mvlistener);
      }

      if(ovs != null) {
         ovs.removeActionListener(mvlistener);
      }
   }

   /**
    * Get all users that may have bookmarks for this viewsheet.
    */
   public IdentityID[] getBookmarkUsers() {
      List<IdentityID> list = new ArrayList<>();

      try {
         SecurityEngine engine = SecurityEngine.getSecurity();
         List<IdentityID> userList = rep.getBookmarkUsers(entry);

         for(IdentityID user : userList) {
            XPrincipal principal = SUtil.getPrincipal(user, "localhost", false);

            // @by larryl, optimization, if a user has no permission to
            // create a bookmark, don't check for bookmark
            if(engine.checkPermission(
               principal, ResourceType.VIEWSHEET_ACTION, "Bookmark", ResourceAction.READ))
            {
               list.add(user);
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get bookmark users", e);
      }

      return list.toArray(new IdentityID[0]);
   }

   /**
    * Get bookmark info of the specified bookmark.
    * @param owner the specified bookmark's owner.
    * @param bookmarkName the specified bookmark name.
    * @return the bookmark info of the specified bookmark.
    */
   public VSBookmarkInfo getBookmarkInfo(String bookmarkName, IdentityID owner) {
      if(owner == null || Tool.isEmptyString(owner.name) || Tool.isEmptyString(bookmarkName) ||
         bookmarksMap.get(owner.convertToKey()) == null)
      {
         return null;
      }

      return bookmarksMap.get(owner.convertToKey()).getBookmarkInfo(bookmarkName);
   }

   /**
    * Reset mv options.
    */
   public void resetMVOptions() {
      if(entry != null) {
         entry.resetMVOptions();
      }
   }

   ActionListener mvlistener = e -> {
      int id = e.getID();

      if(id == Viewsheet.ADD_ASSEMBLY ||
         id == Viewsheet.REMOVE_ASSEMBLY ||
         id == Viewsheet.BINDING_CHANGED)
      {
         resetMVOptions();
      }
   };

   /**
    * Get the assemblies which cannot hit mv.
    */
   public Set<String> getNotHitMVAssemblies() {
      return notHitMVs;
   }

   /**
    * Clear not hit mv infomation.
    */
   public void clearNotHitMVInfo() {
      if(notHitMVs != null) {
         notHitMVs.clear();
      }
   }

   /**
    * Get the runtime viewsheet layout.
    */
   public ViewsheetLayout getRuntimeVSLayout() {
      return this.rvsLayout;
   }

   /**
   * Set the runtime viewsheet layout.
   */
   public void setRuntimeVSLayout(ViewsheetLayout layout) {
      this.rvsLayout = layout;
   }

   /**
    * Clear and initialize layout states list.
    */
   public void resetLayoutUndoRedo() {
      layoutPointLock.lock();

      try {
         layoutPoints = new LinkedList<>();
         layoutPoint = -1;
      }
      finally {
         layoutPointLock.unlock();
      }
   }

   /*
    * Undo the current layout.
    */
   public AbstractLayout layoutUndo() {
      layoutPointLock.lock();

      try {
         layoutPoint--;
         return (AbstractLayout) Tool.clone(layoutPoints.get(layoutPoint));
      }
      finally {
         layoutPointLock.unlock();
      }
   }

   /*
    * Redo the current layout.
    */
   public AbstractLayout layoutRedo() {
      layoutPointLock.lock();

      try {
         layoutPoint++;
         return (AbstractLayout) Tool.clone(layoutPoints.get(layoutPoint));
      }
      finally {
         layoutPointLock.unlock();
      }
   }

   /*
    * Add the layout undo redo check point.
    */
   public void addLayoutCheckPoint(AbstractLayout layout) {
      layoutPointLock.lock();

      try {
         if(layoutPoint != layoutPoints.size() - 1) {
            layoutPoints = layoutPoints.subList(0, layoutPoint + 1);
         }

         layoutPoints.add((AbstractLayout) Tool.clone(layout));
         layoutPoint = layoutPoints.size() - 1;
      }
      finally {
         layoutPointLock.unlock();
      }
   }

   /**
    * Claims the export of this runtime viewsheet for the calling thread. Only one export
    * (including print) of a runtime viewsheet may run at a time: concurrent exports each
    * reset and refresh the same sandbox and swap its viewsheet, and starve each other's
    * bounded sandbox lock restores (Bug #77227). While claimed, the
    * <tt>__EXPORTING__</tt> property is set so export/check and closeViewsheet() see the
    * export as in progress.
    *
    * @return <tt>true</tt> if the caller now owns the export and must call
    *         {@link #endExport()} when done, <tt>false</tt> if another export of this
    *         runtime viewsheet is already in progress.
    */
   public boolean beginExport() {
      if(!exporting.compareAndSet(false, true)) {
         return false;
      }

      // An export swaps a clone into this runtime and restores the original at the end, so an
      // programmatic write still in flight would land on the original or the clone unpredictably. The
      // write side increments before it checks the flag and this side sets the flag before it
      // checks the counter, so at least one of the two always sees the other.
      if(activeWrites.get() > 0) {
         exporting.set(false);
         return false;
      }

      setProperty("__EXPORTING__", "true");
      return true;
   }

   /**
    * Take the export gate, waiting for the export or refresh that holds it. The gate keeps a
    * refresh, which goes to the open bookmark and so replaces the viewsheet, out of an export,
    * which works on a clone in this runtime (Bug #85228). Take it before the monitor of this
    * sheet and before the sandbox lock, never while holding one of them. The caller must call
    * {@link #unlockExportGate()} when done, on the same thread.
    *
    * <p>{@link #beginExport()} is separate: it refuses a second export instead of waiting.
    */
   public void lockExportGate() {
      exportGate.lock();
   }

   /**
    * Take the export gate only if it is free, see {@link #lockExportGate()}.
    *
    * @return <tt>true</tt> if the caller now holds the gate.
    */
   public boolean tryLockExportGate() {
      return exportGate.tryLock();
   }

   /**
    * Release the export gate, see {@link #lockExportGate()}.
    */
   public void unlockExportGate() {
      exportGate.unlock();
   }

   /**
    * Whether an export of this runtime viewsheet is in progress. While it is, the runtime's
    * viewsheet is the export's working clone and an edit made to it is discarded when the
    * export restores the original.
    */
   public boolean isExporting() {
      return exporting.get();
   }

   /**
    * Registers a programmatic write to this runtime viewsheet unless an export is in progress.
    *
    * @return <tt>true</tt> if an export is in progress and the write must be refused (nothing is
    *         registered), <tt>false</tt> if the write may proceed and the caller must call
    *         {@link #endWrite()} when done.
    */
   public boolean rejectWriteDuringExport() {
      activeWrites.incrementAndGet();

      if(exporting.get()) {
         activeWrites.decrementAndGet();
         return true;
      }

      return false;
   }

   /**
    * Releases a write registered by {@link #rejectWriteDuringExport()}.
    */
   public void endWrite() {
      activeWrites.decrementAndGet();
   }

   /**
    * Releases the export claimed by a successful {@link #beginExport()}. Must only be
    * called by the owner of the export.
    */
   public void endExport() {
      // clear the flag before releasing so it cannot clobber the next owner's flag
      setProperty("__EXPORTING__", null);
      exporting.set(false);
   }

   /**
    * Current layout state index.
    */
   public int getLayoutPoint() {
      return layoutPoint;
   }

   /**
    * The size of previous layout states.
    */
   public int getLayoutPointsSize() {
      layoutPointLock.lock();

      try {
         return layoutPoints.size();
      }
      finally {
         layoutPointLock.unlock();
      }
   }

   /**
    * set vs wizard of the temporary info
    */
   public void setVSTemporaryInfo(VSTemporaryInfo info) {
      this.temporaryInfo = info;
   }

   /**
    * get vs wizard of the temporary info
    */
   public VSTemporaryInfo getVSTemporaryInfo() {
      return this.temporaryInfo;
   }

   /**
    * weather in viewsheet wizard
    */
   public boolean isWizardViewsheet() {
      return wizardViewsheet;
   }

   /**
    * set in viewshet wizard.
    */
   public void setWizardViewsheet(boolean wizardViewsheet) {
      this.wizardViewsheet = wizardViewsheet;
   }

   /**
    * Feature #85352: the host page's theme mark for this runtime (embedded open), or null. It is
    * applied again to marked assemblies whenever the sheet is replaced by one rebuilt from the
    * original (bookmark, Home). Not saved and not serialized.
    */
   public VizMark getEmbedTheme() {
      return embedTheme;
   }

   public void setEmbedTheme(VizMark embedTheme) {
      this.embedTheme = embedTheme;
   }

   /**
    * Whether this runtime was opened by the embed API. An embed is never stamped with its
    * viewer's appearance: the host page's theme attribute decides, and a Follow dashboard with no
    * valid attribute stays in the canonical light state. Saved with the runtime, so that a restore
    * keeps the rule.
    */
   public boolean isEmbed() {
      return embed;
   }

   public void setEmbed(boolean embed) {
      this.embed = embed;
   }

   /**
    * Show a Follow dashboard in the viewing user's appearance, for a runtime that is kept and
    * given back (a parked tab, a restore): the live sheet and the original sheet that Home and the
    * bookmarks are rebuilt from are moved to the mark, as the open of a new runtime does. Marked
    * assemblies only, and an assembly already in that mark is not touched, so author-set values,
    * sizes and positions stay. Does nothing for an embed, which the host decides, for a design
    * runtime, for a dashboard that is not Follow, or for no mark.
    *
    * @return how many infos moved.
    */
   public int stampFollow(VizMark mark) {
      if(mark == null || embed || !(viewer || preview)) {
         return 0;
      }

      followMark = mark;

      Viewsheet sheet = getOriginalSheet();
      int moved = FollowPortal.stamp(sheet, mark);

      if(originalVs != null && originalVs != sheet) {
         moved += FollowPortal.stamp(originalVs, mark);
      }

      if(moved > 0 && originalVs != null && ibookmark != null) {
         // the initial state that Home returns to carries the stamp as well
         ibookmark = new VSBookmark();
         ibookmark.addBookmark(VSBookmark.INITIAL_STATE, originalVs, VSBookmarkInfo.PRIVATE, false,
                               true);
      }

      return moved;
   }

   /**
    * The mark an interactive open stamped a Follow dashboard with, or null. Kept so that a sheet
    * that replaces this one (undo, redo) gets it again, and saved so that only such a runtime is
    * stamped again on a restore.
    */
   public VizMark getFollowMark() {
      return followMark;
   }

   public void setFollowMark(VizMark followMark) {
      this.followMark = followMark;
   }

   /**
    * The tracked embed info for one specific assembly. A runtime can have more than one
    * assembly embedded on it at once (e.g. several chart/table cards embedded from the same
    * session, each a different assembly on the SAME shared runtime) - each is tracked
    * independently so concurrent refreshes for different assemblies never clobber each other.
    */
   public EmbedAssemblyInfo getEmbedAssemblyInfo(String assemblyName) {
      return assemblyName == null ? null : embedAssemblyInfos.get(assemblyName);
   }

   /**
    * The single tracked embed assembly, for call sites that have no assembly name to key on
    * (e.g. the whole-viewsheet {@code VSRefreshEvent} path, which predates multi-assembly
    * embedding) and can only meaningfully apply to a runtime with exactly one. Returns null
    * rather than guessing when more than one assembly is currently embedded.
    */
   public EmbedAssemblyInfo getSoleEmbedAssemblyInfo() {
      return embedAssemblyInfos.size() == 1 ? embedAssemblyInfos.values().iterator().next() : null;
   }

   /**
    * Whether any assembly is currently embedded on this runtime (regardless of which). Distinct
    * from the pre-existing {@code Viewsheet#isEmbedded()}/{@code VSAssembly#isEmbedded()} (a sub-
    * viewsheet embedded inside a container viewsheet) - named accordingly so the two concepts,
    * which are used side by side in some of the same expressions, aren't confused for each other.
    */
   public boolean hasEmbeddedAssembly() {
      return !embedAssemblyInfos.isEmpty();
   }

   public void putEmbedAssemblyInfo(String assemblyName, EmbedAssemblyInfo embedAssemblyInfo) {
      pruneStaleEmbedAssemblyInfos();
      embedAssemblyInfos.put(assemblyName, embedAssemblyInfo);
   }

   /**
    * Drops tracked entries for assemblies that no longer exist on this runtime's viewsheet (e.g.
    * the old assembly a type switch replaced). Without this, a runtime whose visualization type
    * is switched repeatedly over a long-lived session (one runtime kept per conversation)
    * would accumulate an ever-growing number of orphaned entries for assemblies nothing looks up
    * anymore.
    */
   private void pruneStaleEmbedAssemblyInfos() {
      if(embedAssemblyInfos.isEmpty()) {
         return;
      }

      Viewsheet sheet = getViewsheet();

      if(sheet == null) {
         return;
      }

      embedAssemblyInfos.keySet().removeIf(name -> sheet.getAssembly(name) == null);
   }

   /**
    * MV processor, to handle viewsheet not hit mv.
    */
   private static class MVProcessorImpl implements
      AssetQuerySandbox.MVProcessor
   {
      public MVProcessorImpl(RuntimeViewsheet rvs) {
         this.rvs = rvs;
      }

      @Override
      public boolean needCheck() {
         return rvs != null && !"true".equals(rvs.getProperty("mvconfirmed")) &&
            rvs.getViewsheet() != null &&
            rvs.getViewsheet().getViewsheetInfo() != null &&
            rvs.getViewsheet().getViewsheetInfo().isWarningIfNotHitMV();
      }

      @Override
      public void notHitMV(String target) {
         if(rvs != null && rvs.notHitMVs != null) {
            rvs.notHitMVs.add(target);
         }
      }

      private transient RuntimeViewsheet rvs;
   }

   /**
    * Get the runtime ID of the binding pane opened from this runtime viewsheet
    */
   public String getBindingID() {
      return bindingID;
   }

   public void setBindingID(String bindingID) {
      this.bindingID = bindingID;
   }

   /**
    * Check if this is a viewsheet used in binding pane.
    */
   public boolean isBinding() {
      return box != null && box.isBinding();
   }

   public void setBinding(boolean binding) {
      if(box != null) {
         box.setBinding(binding);
      }
   }

   public ImageHashService getImageHashService() {
      return imageHashService;
   }

   /**
    * Gets an attribute that an extension keeps on this runtime viewsheet. The attributes are not
    * saved with the runtime state.
    *
    * @param key the key of the attribute.
    *
    * @return the attribute value or {@code null}.
    */
   public Object getExtensionAttribute(String key) {
      return extensionAttributes.get(key);
   }

   /**
    * Sets an attribute that an extension keeps on this runtime viewsheet.
    *
    * @param key   the key of the attribute.
    * @param value the attribute value, or {@code null} to remove it.
    */
   public void setExtensionAttribute(String key, Object value) {
      if(value == null) {
         extensionAttributes.remove(key);
      }
      else {
         extensionAttributes.put(key, value);
      }
   }

   @Override
   RuntimeViewsheetState saveState(ObjectMapper mapper) {
      RuntimeViewsheetState state = new RuntimeViewsheetState();
      super.saveState(state, mapper);
      state.setBindingId(bindingID);
      state.setHashImage(saveXml(imageHashService));
      state.setBoxRid(this.box == null ? null : this.box.getID());

      // the runtime item list of list inputs is rebuilt on restore, do not serialize it, it
      // can hold every distinct value of a bound column (Bug #82546)
      String originalVsXml = ListInputVSAssemblyInfo.skipRuntimeList(() -> saveXml(originalVs));
      // not the copy a running export shows (#85033)
      Viewsheet vs = getOriginalSheet();
      String vsXml = ListInputVSAssemblyInfo.skipRuntimeList(() -> saveXml(vs));

      state.setOriginalVs(originalVsXml);

      // Use VCDIFF delta encoding: store vs as a delta from originalVs
      if(Objects.equals(vsXml, originalVsXml)) {
         // vs is identical to originalVs, no need to store it
         state.setVs(null);
         state.setVsDelta(null);
      }
      else if(originalVsXml != null && vsXml != null) {
         // Encode vs as VCDIFF delta from originalVs
         byte[] originalBytes = originalVsXml.getBytes(StandardCharsets.UTF_8);
         byte[] vsBytes = vsXml.getBytes(StandardCharsets.UTF_8);

         try {
            byte[] delta = createVcdiffDelta(originalBytes, vsBytes);
            state.setVs(null);
            state.setVsDelta(delta);
         }
         catch(IOException e) {
            LOG.error("Failed to create VCDIFF delta for vs, storing full XML", e);
            state.setVs(vsXml);
            state.setVsDelta(null);
         }
      }
      else {
         // Fallback: store vs directly
         state.setVs(vsXml);
         state.setVsDelta(null);
      }

      // Save the live sandbox variable table (e.g. URL parameters CoreLifecycleService
      // applied via box.getAssetQuerySandbox().getVariableTable()), not the this.vars
      // field -- normal viewer open/reconnect never populates this.vars, so saving it
      // would silently drop every URL parameter on a cluster failover restore. Mirrors
      // RuntimeWorksheet.saveState(), which already saves its live box.getVariableTable().
      // (Bug #78233)
      if(box != null && box.getVariableTable() != null) {
         // Exclude context variables (__principal__, _USER_, _ROLES_, _GROUPS_): they are
         // derived from the current session/principal rather than being actual parameter
         // values, are lazily re-added the next time a script runs against the restored
         // sandbox (see ViewsheetScope), and are not guaranteed to be JSON-serializable --
         // __principal__ in particular holds a live SRPrincipal whose getCacheKey() getter
         // recurses on a freshly-copied ClientInfo under Jackson's default bean
         // serialization, which would otherwise make saveJson() below silently fail and
         // save nothing.
         VariableTable persistedVars = box.getVariableTable().clone();

         if(persistedVars != null) {
            List<String> contextKeys = new ArrayList<>();
            Enumeration<String> keys = persistedVars.keys();

            while(keys.hasMoreElements()) {
               String key = keys.nextElement();

               if(VariableTable.isContextVariable(key)) {
                  contextKeys.add(key);
               }
            }

            for(String key : contextKeys) {
               persistedVars.remove(key);
            }

            state.setVars(saveJson(persistedVars, mapper));
         }
      }

      state.setViewer(viewer);
      state.setPreview(preview);
      state.setNeedsRefresh(needRefresh);

      if(vs != null) {
         state.setMaxMode(vs.isMaxMode());
      }

      state.setMode(mode);
      state.setExecSessionId(execSessionID);
      state.setTouchts(touchts);
      state.setTipviews(tipviews);
      state.setPopcomponents(popcomponents);
      state.setOriginalId(getOriginalID());
      state.setOpenedBookmark(saveXml(openedBookmark));
      state.setLastReset(lastReset);
      state.setDateCreated(dateCreated);
      state.setRvsLayout(saveXml(rvsLayout));

      if(layoutPoints == null) {
         state.setLayoutPoints(null);
      }
      else {
         List<String> list = new ArrayList<>();

         for(AbstractLayout layout : layoutPoints) {
            StringBuilder xml = new StringBuilder("<layout class=\"")
               .append(layout.getClass().getName()).append("\">");
            xml.append(saveXml(layout));
            xml.append("</layout>");
            list.add(xml.toString());
         }

         state.setLayoutPoints(list);
      }

      state.setLayoutPoint(layoutPoint);
      state.setEmbedTheme(!embed ? null : embedTheme == null ? "" :
                             embedTheme == VizMark.MODERN_DARK ? "dark" : "light");
      state.setFollowMark(followMark == null ? null :
                             followMark == VizMark.MODERN_DARK ? "dark" : "light");
      state.setEmbedAssemblyInfo(embedAssemblyInfos.isEmpty() ? null :
         saveJson(new ArrayList<>(embedAssemblyInfos.values()), mapper));

      if(temporaryInfo != null) {
         state.setTemporaryInfo(saveXml(temporaryInfo));
      }

      // Encode undo/redo checkpoints as VCDIFF deltas
      encodePointDeltas(state, vsXml);

      return state;
   }

   private static AbstractLayout loadLayout(String xml) {
      try {
         Document document = Tool.parseXML(new StringReader(xml));
         Element root = document.getDocumentElement();
         String className = root.getAttribute("class");
         AbstractLayout layout =
            (AbstractLayout) Class.forName(className).getConstructor().newInstance();
         layout.parseXML(Tool.getFirstChildNode(root));
         return layout;
      }
      catch(Exception e) {
         LOG.error("Failed to load layout", e);
         return null;
      }
   }

   private String bindingID;
   private Viewsheet vs; // viewsheet
   // the viewsheet that vs is an export's copy of, null when vs is not a copy
   private transient Viewsheet exportOriginal;
   // guards vs with exportOriginal, no other lock is taken under it
   private final transient Object sheetLock = new Object();
   private final transient Object exportLock = new Object();
   // see runWithExportView
   private final transient ThreadLocal<ViewsheetSandbox> exportView = new ThreadLocal<>();
   private Viewsheet originalVs;
   // Feature #85352: the host page's theme for an embedded open, never saved or serialized
   private transient volatile VizMark embedTheme;
   private transient volatile VizMark followMark;
   // Bug #85409: an embed open, kept in the saved state (the theme above is rebuilt from it)
   private transient volatile boolean embed;
   private VariableTable vars; // viewsheet parameter values if any
   private boolean viewer; // viewer flag
   private boolean preview; // preview flag
   private boolean needRefresh = false; // force refresh
   private int mode; // viewsheet mode
   // Bumped by VSObjectPropertyService, VSConditionDialogService, ViewsheetPropertyDialogService,
   // VSBindingService, and the programmatic write seams (ViewsheetSessionService.mutate,
   // ScriptEditService) -- not literally every dialog-owning commit; a dialog service that
   // routes through a different path does not bump it. See getWriteRevision.
   private transient int writeRevision;
   private transient Integer baseWriteRevisionAtOpen; // binding-editor clones only; see accessor
   private ViewsheetSandbox box; // query sandbox
   private AssetRepository rep; // asset repository
   private String execSessionID; // Execution Session ID used for Auditing
   private long touchts = -1; // touch timestamp of data changes
   private Map<String, String> tipviews = new HashMap<>(); // full name of tip view -> data table
   private Set<String> popcomponents = new HashSet<>(); // full name of pop component
   private Map<String, VSBookmark> bookmarksMap; // user name -> vs bookmark
   private VSBookmark ibookmark; // inital bookmark
   private VSBookmarkInfo openedBookmark; // the current opened bookmark
   private long lastReset = System.currentTimeMillis();
   private long dateCreated;  // viewsheet created time
   private transient WorksheetService engine = null;
   private transient Set<String> notHitMVs = new HashSet<>();
   private ViewsheetLayout rvsLayout;
   private List<AbstractLayout> layoutPoints = new ArrayList<>();
   private transient ReentrantLock layoutPointLock = new ReentrantLock();
   // node-local, not part of the saved state: an export only runs on the node that owns
   // the runtime viewsheet, so a restored copy starts with no export in progress
   private final transient AtomicBoolean exporting = new AtomicBoolean();
   private final transient ReentrantLock exportGate = new ReentrantLock();
   private final transient java.util.concurrent.atomic.AtomicInteger activeWrites =
      new java.util.concurrent.atomic.AtomicInteger();
   private int layoutPoint = -1;
   private VSTemporaryInfo temporaryInfo;
   private boolean wizardViewsheet = false;
   private final Map<String, EmbedAssemblyInfo> embedAssemblyInfos = new ConcurrentHashMap<>();
   private ImageHashService imageHashService = new ImageHashService();
   private final Map<String, Object> extensionAttributes = new ConcurrentHashMap<>();

   /**
    * Parses the persisted embed-assembly-info blob. The current format is a JSON array (one
    * runtime can now track more than one embedded assembly). A {@code RuntimeViewsheetState} can
    * outlive a single process (e.g. cluster failover/rolling restarts via the Ignite-backed
    * runtime sheet cache), so a blob written by a not-yet-upgraded node may still be in the old
    * format (a single serialized object) - fall back to parsing that before giving up, so a
    * rolling upgrade doesn't silently drop an in-flight embed session's tracked size.
    */
   private static List<EmbedAssemblyInfo> loadEmbedAssemblyInfoList(String json, ObjectMapper mapper) {
      try {
         return mapper.readValue(json,
            mapper.getTypeFactory().constructCollectionType(List.class, EmbedAssemblyInfo.class));
      }
      catch(Exception arrayEx) {
         EmbedAssemblyInfo legacy = loadJson(EmbedAssemblyInfo.class, json, mapper);

         if(legacy != null) {
            return Collections.singletonList(legacy);
         }

         LOG.error("Failed to load value", arrayEx);
         return Collections.emptyList();
      }
   }

   private static final Logger LOG =
      LoggerFactory.getLogger(RuntimeViewsheet.class);
}
